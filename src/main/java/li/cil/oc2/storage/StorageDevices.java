/* SPDX-License-Identifier: MIT */

package li.cil.oc2.storage;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;

import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.OC2;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.RpcMethod;
import li.cil.oc2.sound.MachineSounds;
import li.cil.oc2.vm.MountContext;
import li.cil.sedna.api.device.BlockDevice;
import li.cil.sedna.device.block.ByteBufferBlockDevice;
import li.cil.sedna.device.disk.WD1793;
import li.cil.sedna.device.virtio.VirtIOBlockDevice;

/** OC2 internal disks, boot flash and bus-connected hot-swappable drives. All coordination is on the server thread. */
public final class StorageDevices {

    private static final Map<DeviceTile, Drive> MOUNTED = new IdentityHashMap<>();
    private static final int VIRTIO_BLOCK_QUEUE_SIZE = 32;

    private StorageDevices() {}

    public static void mount(MountContext context) throws IOException {
        MachineHost host = context.host();
        Path root = WorldBlob.root(host.world());
        IInventory hardware = host.hardware();
        for (int slot = 0; slot < hardware.getSizeInventory(); ++slot) {
            ItemStack stack = hardware.getStackInSlot(slot);
            String kind = Content.id(stack);
            boolean flash = "flash_memory".equals(kind);
            boolean floppy = "floppy".equals(kind);
            if (!flash && !floppy && (context.z80() || !kind.startsWith("hard_drive_"))) continue;

            Medium medium = Medium.open(root, kind, Content.image(stack), stack, context::reserve, host::changed);
            context.onClose(medium);
            context.identity("slot/" + slot + "/" + kind);
            context.identity(medium::identity);
            context.onSave(medium::save);
            if (flash) {
                boot(context, medium);
            } else {
                mountDrive(context, slot, medium);
                context.onTick(() -> { if (medium.takeAccess()) MachineSounds.access(host, null, floppy); });
            }
        }

        // Stable, internal-first mapping keeps the first installed HDD at /dev/vda.
        List<DeviceTile> devices = new ArrayList<>(host.peripherals());
        devices.sort(
            Comparator.comparingInt((DeviceTile tile) -> tile.xCoord)
                .thenComparingInt(tile -> tile.yCoord)
                .thenComparingInt(tile -> tile.zCoord));
        List<Drive> drives = new ArrayList<>();
        for (DeviceTile tile : devices) {
            if (!isDrive(tile)) continue;
            if (MOUNTED.containsKey(tile)) throw new MountContext.Failure("storage_inconsistent");
            Drive drive = new Drive(context, root, tile);
            context.onClose(drive);
            MOUNTED.put(tile, drive);
            drive.insert(false);
            drives.add(drive);
        }
        if (!drives.isEmpty()) {
            context.onTick(() -> refresh(drives));
            context.onSave(() -> {
                refresh(drives);
                for (Drive drive : drives) {
                    if (drive.disk != null) drive.disk.save();
                }
            });
        }
    }

    /** Mount a fixed, already-open disk. A port-mapped WD1793 backs CP/M, VirtIO backs RISC-V. */
    public static void mountDrive(MountContext context, int slot, BlockDevice disk) throws IOException {
        Controller controller = new Controller(context, slot);
        context.onClose(controller);
        controller.media(disk, false);
    }

    private static void boot(MountContext context, Medium medium) throws IOException {
        // An erased flash module may be in the machine while another drive supplies the firmware.
        for (byte value : medium.firmware()) {
            if (value != 0) {
                context.firmware(medium.firmware());
                return;
            }
        }
    }

    private static boolean isDrive(DeviceTile drive) {
        return "disk_drive".equals(drive.kind()) || "flash_drive".equals(drive.kind());
    }

    /** A remote drive can serialize before its controller in the same tick that a fresh disk is inserted. */
    public static void beforeSave(DeviceTile tile) {
        if (tile.getWorldObj() == null || tile.getWorldObj().isRemote) return;
        Drive drive = MOUNTED.get(tile);
        if (drive == null || drive.disk != null || drive.current() == null) return;
        drive.context.host()
            .machine()
            .join();
        if (MOUNTED.get(tile) != drive || drive.disk != null) return;
        try {
            // Assign the UUID and revision before writing the item. The next controller save will see the same disk.
            drive.insert(true);
        } catch (IOException e) {
            // Preserve the item in the chunk even if the disk is unavailable. The VM retries on its normal tick.
            OC2.LOG.warn("Could not mount OC2 removable medium before saving its drive", e);
        }
    }

    /** Called before the item is removed, allowing another machine to accept it during this very tick. */
    public static void eject(DeviceTile tile) {
        if (tile.getWorldObj() == null || tile.getWorldObj().isRemote) return;
        Drive drive = MOUNTED.get(tile);
        if (drive == null || drive.disk == null) return;
        MachineHost host = drive.context.host();
        host.machine()
            .join();
        if (MOUNTED.get(tile) != drive) return;
        try {
            drive.detach();
        } catch (IOException e) {
            OC2.LOG.error("Could not save OC2 removable medium on ejection", e);
            host.machine()
                .stop();
        }
    }

    // Some automation swaps two stacks directly. Detach all changed drives before acquiring any new leases.
    private static void refresh(List<Drive> drives) throws IOException {
        for (Drive drive : drives) {
            if (drive.disk != null) {
                if (drive.floppy && drive.disk.takeAccess())
                    MachineSounds.access(drive.context.host(), drive.tile, true);
                if (drive.stack != drive.current()) drive.detach();
            }
        }
        for (Drive drive : drives) {
            if (drive.disk == null) drive.insert(true);
        }
    }

    private static final class Drive implements AutoCloseable {

        private final MountContext context;
        private final Path root;
        private final DeviceTile tile;
        private final boolean floppy;
        private final Controller controller;
        private ItemStack stack;
        private Medium disk;
        private int reserved;

        private Drive(MountContext context, Path root, DeviceTile tile) throws IOException {
            this.context = context;
            this.root = root;
            this.tile = tile;
            floppy = "disk_drive".equals(tile.kind());
            controller = !context.z80() || floppy ? new Controller(context, -1) : null;
            context.identity(tile.kind() + "/" + tile.deviceId());
            context.identity(() -> disk == null ? "empty" : disk.identity());
        }

        private ItemStack current() {
            if (tile.isInvalid()) return null;
            ItemStack item = tile.getStackInSlot(0);
            if (item == null || item.stackSize <= 0) return null;
            return (floppy ? "floppy" : "flash_memory").equals(Content.id(item)) ? item : null;
        }

        private void insert(boolean notify) throws IOException {
            stack = current();
            if (stack == null) return;
            disk = Medium.open(root, Content.id(stack), Content.image(stack), stack, this::reserve, tile::markDirty);
            if (controller != null) controller.media(disk, notify);
            if (!floppy && !notify) boot(context, disk);
        }

        private void reserve(int bytes) throws IOException {
            if (bytes > reserved) {
                context.reserve(bytes - reserved);
                reserved = bytes;
            }
        }

        private void detach() throws IOException {
            if (disk == null) return;
            Medium old = disk;
            disk = null;
            stack = null;
            if (controller != null) {
                controller.media(null, true);
            } else {
                old.close();
            }
        }

        @Override
        public void close() throws IOException {
            MOUNTED.remove(tile);
            try {
                if (controller != null) controller.close();
            } finally {
                if (disk != null) disk.close();
            }
        }
    }

    private static final class Controller implements AutoCloseable {

        private final WD1793 floppy;
        private final VirtIOBlockDevice virtio;

        private Controller(MountContext context, int slot) throws IOException {
            if (context.z80()) {
                floppy = new WD1793();
                virtio = null;
                floppy.setUnitCount(1);
                context.add(slot, floppy, null);
                context.state(floppy);
            } else {
                floppy = null;
                virtio = new VirtIOBlockDevice(context.memory(), false, VIRTIO_BLOCK_QUEUE_SIZE);
                context.add(slot, virtio, virtio.getInterrupt());
                context.state(virtio);
            }
        }

        private void media(BlockDevice medium, boolean notify) throws IOException {
            // Both controllers close the old disk and cancel requests made for the previous medium.
            if (virtio != null) {
                virtio.setBlock(medium != null ? medium : ByteBufferBlockDevice.create(0, false), notify);
            } else if (medium == null) {
                floppy.removeDisk();
            } else {
                // sedna-cpm 0.4.0 generated/geometry.properties: single-sided, 128 tracks, 32 sectors of 128 bytes.
                floppy.setDisk(medium, 1, 128, 32, 128);
            }
        }

        @Override
        public void close() throws IOException {
            if (virtio != null) virtio.close();
            else floppy.removeDisk();
        }
    }

    /** Optional status API for removable drives. Actual I/O remains on the guest's block controller. */
    public static void addDevices(MachineHost host, DeviceTile tile, List<RpcDevice> out) {
        if (!isDrive(tile)) return;
        out.add(new RpcDevice(host.machineId() + "/drive/" + tile.deviceId(), tile.kind(), new Status(tile)));
    }

    @IODeviceDescription(name = "DRIVE")
    public static final class Status {

        private final DeviceTile drive;

        private Status(DeviceTile drive) {
            this.drive = drive;
        }

        @RpcMethod
        public boolean hasMedia() {
            return !drive.isInvalid() && drive.getStackInSlot(0) != null;
        }

        @RpcMethod
        public int getCapacity() {
            return hasMedia() ? Content.capacity(drive.getStackInSlot(0)) : 0;
        }

        @RpcMethod
        public boolean isFloppyDrive() {
            return "disk_drive".equals(drive.kind());
        }

        @IOCallback(1)
        public void status(IOOutputStream out) throws IOException {
            out.writeU8(hasMedia() ? 1 : 0);
            out.writeU8(isFloppyDrive() ? 1 : 0);
            out.writeU32(getCapacity());
        }
    }
}
