/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;

import cofh.api.energy.IEnergyContainerItem;
import cofh.api.energy.IEnergyReceiver;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.ModAPIManager;
import gregtech.api.GregTechAPI;
import ic2.api.energy.event.EnergyTileLoadEvent;
import ic2.api.energy.event.EnergyTileUnloadEvent;
import ic2.api.energy.tile.IEnergyTile;
import ic2.api.item.ElectricItem;
import ic2.api.item.IElectricItem;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.MachineHost;
import li.cil.oc2.robot.RobotEntity;

/** Keep optional API types out of the call sites loaded without the respective mod. */
final class PowerAdapters {

    static final String RF_API = "CoFHAPI|energy";
    static final String IC2_MOD = "IC2";
    static final boolean HAS_IC2 = Loader.isModLoaded(IC2_MOD);
    static final boolean HAS_OC = Loader.isModLoaded("OpenComputers");
    private static final boolean HAS_RF = ModAPIManager.INSTANCE.hasAPI(RF_API) || Loader.isModLoaded(RF_API);
    private static final boolean HAS_GT = Loader.isModLoaded("gregtech");

    private PowerAdapters() {}

    static int euToRf() {
        return HAS_GT ? GregTechRates.euToRf() : 360;
    }

    static int receive(Object target, ForgeDirection side, int amount) {
        if (amount <= 0) return 0;
        if (target instanceof EnergyTile tile) return tile.receiveEnergy(side, amount, false);
        if (target instanceof MachineHost host) return host.receiveEnergy(amount, false);
        if (HAS_OC && OpenComputersPower.supports(target)) return OpenComputersPower.receive(target, amount);
        return HAS_RF ? Flux.receive(target, side, amount) : 0;
    }

    static int charge(ItemStack stack, int amount) {
        if (stack == null || stack.stackSize != 1 || amount <= 0) return 0;
        if (stack.getItem() == Content.item("robot")) {
            return Config.robotsUseEnergy() ? RobotEntity.chargeItem(stack, amount, false) : 0;
        }
        if (HAS_OC && OpenComputersPower.supports(stack)) return OpenComputersPower.receive(stack, amount);
        if (HAS_RF && Flux.supports(stack)) return Flux.charge(stack, amount);
        return HAS_IC2 ? Industrial.charge(stack, amount) : 0;
    }

    private static final class GregTechRates {

        static int euToRf() {
            return GregTechAPI.mEUtoRF;
        }

        static int rfToEu() {
            return GregTechAPI.mRFtoEU;
        }
    }

    private static final class Flux {

        static int receive(Object target, ForgeDirection side, int amount) {
            if (target instanceof IEnergyReceiver receiver && receiver.canConnectEnergy(side)) {
                return receiver.receiveEnergy(side, amount, false);
            }
            return 0;
        }

        static boolean supports(ItemStack stack) {
            return stack.getItem() instanceof IEnergyContainerItem;
        }

        static int charge(ItemStack stack, int amount) {
            return ((IEnergyContainerItem) stack.getItem()).receiveEnergy(stack, amount, false);
        }
    }

    static final class Industrial {

        static void load(TileEntity tile) {
            MinecraftForge.EVENT_BUS.post(new EnergyTileLoadEvent((IEnergyTile) tile));
        }

        static void unload(TileEntity tile) {
            MinecraftForge.EVENT_BUS.post(new EnergyTileUnloadEvent((IEnergyTile) tile));
        }

        static int charge(ItemStack stack, int amount) {
            if (!(stack.getItem() instanceof IElectricItem) || ElectricItem.manager == null) return 0;
            int ratio = HAS_GT ? GregTechRates.rfToEu() : 20;
            if (ratio <= 0) return 0;
            double offered = (double) amount * ratio / 100.0;
            double charged = ElectricItem.manager.charge(stack, offered, Integer.MAX_VALUE, false, false);
            return EnergyMath.chargeCost(charged, ratio, amount);
        }
    }
}
