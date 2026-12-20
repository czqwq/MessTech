/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.redstone;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.io.IOBusContext;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOEventSource;
import li.cil.oc2.io.IOInputStream;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcDevice;
import li.cil.oc2.rpc.RpcMethod;
import li.cil.oc2.rpc.RpcSide;

/** OC2's high-level redstone interface and binary REDSTN protocol share one local-face snapshot. */
@IODeviceDescription(name = "REDSTN")
public final class RedstoneDevice implements IOEventSource {

    final DeviceTile tile;
    private final int slot;
    private final Set<IOBusContext> contexts = new HashSet<>();

    // The VM worker can read an entire six-face snapshot without touching the world or NBT.
    private volatile int input;
    private volatile int output;

    RedstoneDevice(DeviceTile tile, int slot) {
        this.tile = tile;
        this.slot = slot;
        input = RedstoneDevices.readInputs(tile);
        output = RedstoneDevices.load(tile, slot);
    }

    @RpcMethod(parameters = { "side" })
    public int getRedstoneInput(RpcSide side) {
        return RedstoneSignals.level(input, localIndex(side));
    }

    @RpcMethod(parameters = { "side" })
    public int getRedstoneOutput(RpcSide side) {
        return RedstoneSignals.level(output, localIndex(side));
    }

    @RpcMethod(parameters = { "side", "value" })
    public void setRedstoneOutput(RpcSide side, int value) {
        int next = RedstoneSignals.withLevel(output, localIndex(side), value);
        publish(next);
    }

    /** OC1 table operations must see one snapshot and cause at most one neighbour update per side. */
    @RpcMethod
    public int getRedstoneInputs() {
        RedstoneDevices.validate(tile, slot);
        return input;
    }

    @RpcMethod
    public int getRedstoneOutputs() {
        RedstoneDevices.validate(tile, slot);
        return output;
    }

    @RpcMethod(parameters = { "sidesMask", "packed" })
    public int exchangeOutputs(int sidesMask, int packed) {
        RedstoneDevices.validate(tile, slot);
        int previous = output;
        publish(RedstoneSignals.merge(previous, sidesMask, packed));
        return previous;
    }

    private void publish(int next) {
        if (next != output) {
            output = next;
            RedstoneDevices.write(tile, slot, next);
        }
    }

    /** OpenComputers' getComparatorInput queries an adjacent block's override, not its weak power. */
    @RpcMethod(parameters = { "side" })
    public int getComparatorInput(RpcSide side) {
        ForgeDirection direction = RpcSide.byIndex(localIndex(side))
            .toGlobal(tile.facing());
        int x = tile.xCoord + direction.offsetX;
        int y = tile.yCoord + direction.offsetY;
        int z = tile.zCoord + direction.offsetZ;
        World world = tile.getWorldObj();
        if (!world.blockExists(x, y, z)) return 0;
        Block block = world.getBlock(x, y, z);
        return block
            .hasComparatorInputOverride()
                ? block.getComparatorInputOverride(
                    world,
                    x,
                    y,
                    z,
                    direction.getOpposite()
                        .ordinal())
                : 0;
    }

    @IOCallback(value = 1, synchronize = false)
    public void getRedstoneInput(IOInputStream arguments, IOOutputStream results) throws IOException {
        results.writeU8(RedstoneSignals.level(input, readSide(arguments)));
    }

    @IOCallback(value = 2, synchronize = false)
    public void getRedstoneOutput(IOInputStream arguments, IOOutputStream results) throws IOException {
        results.writeU8(RedstoneSignals.level(output, readSide(arguments)));
    }

    @IOCallback(3)
    public void setRedstoneOutput(IOInputStream arguments) throws IOException {
        setRedstoneOutput(RpcSide.byIndex(arguments.readU8()), arguments.readU8());
    }

    @Override
    public void mountIO(IOBusContext context) {
        contexts.add(context);
    }

    @Override
    public void unmountIO(IOBusContext context) {
        contexts.remove(context);
    }

    void updateInputs(RpcDevice device, int levels) {
        int previous = input;
        if (previous == levels) return;
        input = levels;
        for (int index = 0; index < RedstoneSignals.FACES; index++) {
            int oldValue = RedstoneSignals.level(previous, index);
            int value = RedstoneSignals.level(levels, index);
            if (value == oldValue) continue;
            device.sendEvent("redstoneChanged", eventData(index, oldValue, value));
            for (IOBusContext context : contexts) {
                context.sendEvent(1, index | (value << 8));
            }
        }
    }

    static Map<String, Object> eventData(int index, int oldValue, int value) {
        Map<String, Object> data = new HashMap<>(4);
        data.put(
            "side",
            RpcSide.byIndex(index)
                .name()
                .toLowerCase(Locale.ROOT));
        data.put("value", value);
        // OC1's redstone_changed signal includes the prior value even for very short pulses.
        data.put("oldValue", oldValue);
        return data;
    }

    private int localIndex(RpcSide side) {
        if (side == null) throw new IllegalArgumentException("missing side");
        RedstoneDevices.validate(tile, slot);
        return side.toLocalIndex(tile.facing());
    }

    private static int readSide(IOInputStream arguments) throws IOException {
        int index = arguments.readU8();
        if (index >= RedstoneSignals.FACES) throw new IllegalArgumentException("invalid side");
        return index;
    }
}
