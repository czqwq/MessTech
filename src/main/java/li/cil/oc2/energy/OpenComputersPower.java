/* SPDX-License-Identifier: MIT */

package li.cil.oc2.energy;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;

import li.cil.oc.Settings;
import li.cil.oc.api.IMC;
import li.cil.oc.api.Nanomachines;
import li.cil.oc.api.driver.item.Chargeable;
import li.cil.oc.api.internal.Agent;
import li.cil.oc.api.machine.Machine;
import li.cil.oc.api.nanomachines.Controller;
import li.cil.oc.api.network.Connector;
import li.cil.oc2.Config;
import li.cil.oc2.Content;
import li.cil.oc2.robot.RobotEntity;

/** Loaded only with OpenComputers. The two public callbacks are resolved by its IMC charge registry. */
public final class OpenComputersPower {

    private OpenComputersPower() {}

    static void initialize() {
        String path = OpenComputersPower.class.getName() + ".";
        IMC.registerItemCharge("oc2:robot", path + "canCharge", path + "charge");
    }

    private static double ratio() {
        if (!Config.useEnergy || Settings.get()
            .ignorePower()) return 0;
        double ratio = Settings.get()
            .ratioRedstoneFlux();
        return ratio > 0 && Double.isFinite(ratio) ? ratio : 0;
    }

    /** OC1 charger to an OC2 robot in item form. */
    public static boolean canCharge(ItemStack stack) {
        return stack != null && stack.stackSize == 1
            && stack.getItem() == Content.item("robot")
            && Config.robotsUseEnergy()
            && ratio() > 0;
    }

    /** The OC callback returns the unused OC energy, even when simulating. Never discharge a robot. */
    public static double charge(ItemStack stack, double amount, boolean simulate) {
        if (!(amount > 0) || !Double.isFinite(amount) || !canCharge(stack)) return amount;
        double ratio = ratio();
        if (ratio < Math.ulp(amount)) return amount;
        int accepted = RobotEntity.chargeItem(stack, (int) (amount / ratio), simulate);
        return Math.max(0, amount - accepted * ratio);
    }

    static boolean supports(Object target) {
        return target instanceof Agent || target instanceof EntityPlayer player && Nanomachines.hasController(player);
    }

    /** The robot proxy is a component, while the actual robot and drone batteries live on the machine node. */
    static int receive(Object target, int amount) {
        double ratio = ratio();
        double offered = amount * ratio;
        if (!(offered > 0) || !Double.isFinite(offered)) return 0;
        if (target instanceof EntityPlayer player) {
            Controller controller = Nanomachines.getController(player);
            return controller == null ? 0 : EnergyMath.fromSurplus(amount, ratio, controller.changeBuffer(offered));
        }
        Machine machine = ((Agent) target).machine();
        if (machine == null || !(machine.node() instanceof Connector connector)) return 0;
        return EnergyMath.fromSurplus(amount, ratio, connector.changeBuffer(offered));
    }

    static boolean supports(ItemStack stack) {
        return stack.getItem() instanceof Chargeable item && item.canCharge(stack);
    }

    static int receive(ItemStack stack, int amount) {
        double ratio = ratio();
        double offered = amount * ratio;
        if (!(offered > 0) || !Double.isFinite(offered)) return 0;
        Chargeable item = (Chargeable) stack.getItem();
        if (!(item.charge(stack, offered, true) < offered)) return 0;
        return EnergyMath.fromSurplus(amount, ratio, item.charge(stack, offered, false));
    }
}
