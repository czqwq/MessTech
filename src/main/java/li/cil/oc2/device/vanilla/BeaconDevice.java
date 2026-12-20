/* SPDX-License-Identifier: MIT */

package li.cil.oc2.device.vanilla;

import java.io.IOException;

import net.minecraft.potion.Potion;
import net.minecraft.tileentity.TileEntityBeacon;
import net.minecraftforge.common.util.ForgeDirection;

import li.cil.oc2.MachineHost;
import li.cil.oc2.io.IOCallback;
import li.cil.oc2.io.IODeviceDescription;
import li.cil.oc2.io.IOOutputStream;
import li.cil.oc2.rpc.RpcMethod;

@IODeviceDescription(name = "BEACON")
public final class BeaconDevice extends VanillaDevice<TileEntityBeacon> {

    BeaconDevice(MachineHost host, TileEntityBeacon beacon, ForgeDirection side) {
        super(host, beacon, side);
    }

    @RpcMethod
    public int getLevels() {
        // Vanilla uses -1 until the first pyramid scan.
        return Math.max(0, tile().getLevels());
    }

    @RpcMethod
    public String getPrimaryEffect() {
        return effectName(tile().getPrimaryEffect());
    }

    @RpcMethod
    public String getSecondaryEffect() {
        return effectName(tile().getSecondaryEffect());
    }

    // OC1's beacon driver reports Potion names. Keep the OC2 callbacks above namespaced.
    @RpcMethod
    public String getPrimaryEffectName() {
        return legacyEffectName(tile().getPrimaryEffect());
    }

    @RpcMethod
    public String getSecondaryEffectName() {
        return legacyEffectName(tile().getSecondaryEffect());
    }

    @IOCallback(1)
    public void getLevels(IOOutputStream out) throws IOException {
        out.writeU8(getLevels());
    }

    @IOCallback(2)
    public void getPrimaryEffect(IOOutputStream out) throws IOException {
        writeText(out, getPrimaryEffect());
    }

    @IOCallback(3)
    public void getSecondaryEffect(IOOutputStream out) throws IOException {
        writeText(out, getSecondaryEffect());
    }

    private static String legacyEffectName(int effect) {
        if (effect < 0 || effect >= Potion.potionTypes.length || Potion.potionTypes[effect] == null) return null;
        return Potion.potionTypes[effect].getName();
    }

    private static String effectName(int effect) {
        if (effect == Potion.moveSpeed.id) return "minecraft:speed";
        if (effect == Potion.digSpeed.id) return "minecraft:haste";
        if (effect == Potion.resistance.id) return "minecraft:resistance";
        if (effect == Potion.jump.id) return "minecraft:jump_boost";
        if (effect == Potion.damageBoost.id) return "minecraft:strength";
        if (effect == Potion.regeneration.id) return "minecraft:regeneration";
        return null;
    }
}
