/* SPDX-License-Identifier: MIT */

package li.cil.oc2.filecard;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.rpc.RpcContext;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.RpcEventSource;
import li.cil.oc2.rpc.RpcMethod;

/**
 * OC2's file_import_export HLAPI. The VM only sees guest names and bytes. A pending transfer is scoped
 * to one card and one mount, and is never serialized into a world or resumed on another player.
 */
public final class FileCard implements RpcEventSource {

    private static final String ITEM = "file_import_export_card";
    private static final int READ_SIZE = 4 * 1024;
    public static final int MAX_SIZE = 512 * 1024;

    private enum State {
        IDLE,
        EXPORTING,
        REQUESTED,
        RECEIVED,
        IMPORTING,
        CANCELED
    }

    final MachineHost host;
    private final int slot;
    private State state = State.IDLE;
    private String name;
    private ByteArrayOutputStream exported;
    private byte[] imported;
    private int position;

    FileCard(MachineHost host, int slot) {
        this.host = host;
        this.slot = slot;
    }

    public static void initialize() {
        Transfers.initialize();
    }

    public static void shutdown() {
        Transfers.shutdown();
    }

    public static void addDevices(MachineHost host, List<RpcDevice> out) {
        for (int i = 0; i < host.hardware()
            .getSizeInventory(); i++) {
            if (ITEM.equals(
                Content.id(
                    host.hardware()
                        .getStackInSlot(i)))) {
                out.add(new RpcDevice(host.machineId() + ":file:" + i, "file_import_export", new FileCard(host, i)));
            }
        }
    }

    boolean installed() {
        return ITEM.equals(
            Content.id(
                host.hardware()
                    .getStackInSlot(slot)));
    }

    @Override
    public void mountRpc(RpcContext context) {}

    @Override
    public void unmountRpc(RpcContext context) {
        reset();
    }

    @RpcMethod(parameters = { "name" })
    public void beginExportFile(String name) {
        require(State.IDLE);
        // export.lua passes a path inside the guest, e.g. /home/scripts/test.lua.
        String base = TransferPacket.basename(name);
        Transfers.reserve(this);
        this.name = base;
        exported = new ByteArrayOutputStream();
        state = State.EXPORTING;
    }

    @RpcMethod(parameters = { "data" })
    public void writeExportFile(byte[] data) {
        require(State.EXPORTING);
        if (data == null) throw new IllegalArgumentException("data is required");
        if (data.length > MAX_SIZE - exported.size()) {
            reset();
            throw new IllegalArgumentException("exported file too large");
        }
        exported.write(data, 0, data.length);
        Transfers.touch(this);
    }

    @RpcMethod
    public void finishExportFile() {
        require(State.EXPORTING);
        try {
            Transfers.offer(this, name, exported.toByteArray());
        } finally {
            // Each viewer who accepts can still retrieve their own copy.
            clear();
        }
    }

    @RpcMethod
    public boolean requestImportFile() {
        require(State.IDLE);
        Transfers.reserve(this);
        state = State.REQUESTED;
        if (Transfers.offer(this, "", null)) return true;
        clear();
        return false;
    }

    void received(String name, byte[] bytes) {
        require(State.REQUESTED);
        this.name = name;
        imported = bytes;
        state = State.RECEIVED;
        Transfers.touch(this);
    }

    @RpcMethod
    public Map<String, Object> beginImportFile() {
        if (state == State.REQUESTED) return null;
        requireImport(State.RECEIVED);
        state = State.IMPORTING;
        Transfers.touch(this);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("size", imported.length);
        return result;
    }

    @RpcMethod
    public byte[] readImportFile() {
        requireImport(State.IMPORTING);
        if (position == imported.length) {
            clear();
            return null;
        }
        int start = position;
        position = Math.min(start + READ_SIZE, imported.length);
        Transfers.touch(this);
        return Arrays.copyOfRange(imported, start, position);
    }

    @RpcMethod
    public void reset() {
        clear();
        Transfers.cancel(this);
    }

    void expire() {
        boolean importing = state == State.REQUESTED || state == State.RECEIVED || state == State.IMPORTING;
        reset();
        if (importing) state = State.CANCELED;
    }

    private void clear() {
        Transfers.release(this);
        state = State.IDLE;
        position = 0;
        name = null;
        exported = null;
        imported = null;
    }

    private void requireImport(State expected) {
        if (state == State.CANCELED) {
            clear();
            // import.lua uses this exact suffix to distinguish a user cancellation.
            throw new IllegalStateException("import was canceled");
        }
        require(expected);
    }

    private void require(State expected) {
        if (state != expected) throw new IllegalStateException("invalid state");
    }
}
