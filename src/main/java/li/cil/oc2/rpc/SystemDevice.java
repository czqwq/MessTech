/* SPDX-License-Identifier: MIT */

package li.cil.oc2.rpc;

import java.io.IOException;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.util.RegistryNamespaced;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;

import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;

/**
 * OC2's SYSTEM device is first on the mid-level bus. Registry ids are world-local and little endian.
 * The high-level methods also supply the guest's OpenComputers compatibility library with machine data.
 */
@IODeviceDescription(name = "SYSTEM")
public final class SystemDevice {

    private static final UUID ID = new UUID(Long.MIN_VALUE, Long.MIN_VALUE);
    private final MachineHost host;

    private SystemDevice(MachineHost host) {
        this.host = host;
    }

    public static RpcDevice create(MachineHost host) {
        return new RpcDevice(ID, "system", new SystemDevice(host));
    }

    @RpcMethod
    public String address() {
        return host.machineId()
            .toString();
    }

    @RpcMethod
    public boolean isRobot() {
        return host.robot();
    }

    /** One-based column and row for guest terminal libraries, without injecting a DSR response into stdin. */
    @RpcMethod
    public int[] getCursor() {
        return new int[] { host.terminal()
            .getCursorX() + 1,
            host.terminal()
                .getCursorY() + 1 };
    }

    @RpcMethod
    public int energy() {
        return host.energy();
    }

    @RpcMethod
    public int maxEnergy() {
        return host.energyCapacity();
    }

    @RpcMethod
    public long totalMemory() {
        long bytes = 0;
        for (int slot = 1; slot <= 4; slot++) {
            bytes += Content.capacity(
                host.hardware()
                    .getStackInSlot(slot));
        }
        return bytes;
    }

    @RpcMethod
    public long instructions() {
        return host.machine()
            .instructions();
    }

    @RpcMethod
    public boolean isRunning() {
        return host.machine()
            .isRunning();
    }

    @RpcMethod
    public String getItemName(int id) {
        return resolveName(Item.itemRegistry, id);
    }

    @RpcMethod
    public int getItemId(String name) {
        return resolveId(Item.itemRegistry, name);
    }

    @RpcMethod
    public String getFluidName(int id) {
        return fluidName(FluidRegistry.getFluid(checkedId(id)));
    }

    public static String fluidName(Fluid fluid) {
        if (fluid == null) throw new IllegalArgumentException("unknown fluid id");
        if (fluid == FluidRegistry.WATER || fluid == FluidRegistry.LAVA) return "minecraft:" + fluid.getName();
        return FluidRegistry.getDefaultFluidName(fluid);
    }

    @RpcMethod
    public int getFluidId(String name) {
        if (name == null) throw new IllegalArgumentException("missing fluid name");
        // Forge 1.7.10 registers unqualified names. Accept them as well as a matching qualified name.
        Fluid fluid = FluidRegistry.getFluid(name);
        if (fluid == null && name.contains(":")) {
            fluid = FluidRegistry.getFluid(name.substring(name.indexOf(':') + 1));
            if (fluid != null && !name.equals(fluidName(fluid))) fluid = null;
        }
        if (fluid == null) throw new IllegalArgumentException("unknown fluid name");
        return checkedId(FluidRegistry.getFluidID(fluid));
    }

    @RpcMethod
    public String getBlockName(int id) {
        return resolveName(Block.blockRegistry, id);
    }

    @RpcMethod
    public int getBlockId(String name) {
        return resolveId(Block.blockRegistry, name);
    }

    @IOCallback(1)
    public void getItemName(IOInputStream arguments, IOOutputStream results) throws IOException {
        results.writeString(getItemName(arguments.readU16()));
    }

    @IOCallback(2)
    public void getItemId(IOInputStream arguments, IOOutputStream results) throws IOException {
        results.writeU16(getItemId(arguments.readString()));
    }

    @IOCallback(3)
    public void getFluidName(IOInputStream arguments, IOOutputStream results) throws IOException {
        results.writeString(getFluidName(arguments.readU16()));
    }

    @IOCallback(4)
    public void getFluidId(IOInputStream arguments, IOOutputStream results) throws IOException {
        results.writeU16(getFluidId(arguments.readString()));
    }

    @IOCallback(5)
    public void getBlockName(IOInputStream arguments, IOOutputStream results) throws IOException {
        results.writeString(getBlockName(arguments.readU16()));
    }

    @IOCallback(6)
    public void getBlockId(IOInputStream arguments, IOOutputStream results) throws IOException {
        results.writeU16(getBlockId(arguments.readString()));
    }

    private static String resolveName(RegistryNamespaced registry, int id) {
        // FML's block registry silently substitutes air for missing objects.
        if (!registry.containsId(checkedId(id))) throw new IllegalArgumentException("unknown registry id");
        return registry.getNameForObject(registry.getObjectById(id));
    }

    private static int resolveId(RegistryNamespaced registry, String name) {
        if (name == null || !registry.containsKey(name)) throw new IllegalArgumentException("unknown registry name");
        return checkedId(registry.getIDForObject(registry.getObject(name)));
    }

    private static int checkedId(int id) {
        if (id < 0 || id > 0xFFFF) throw new IllegalArgumentException("id outside the 16-bit guest range");
        return id;
    }
}
