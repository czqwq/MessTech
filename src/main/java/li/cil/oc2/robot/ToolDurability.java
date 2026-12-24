/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import java.util.Map;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import gregtech.api.interfaces.IDamagableItem;
import ic2.api.item.ElectricItem;
import ic2.api.item.IElectricItem;
import ic2.api.item.IElectricItemManager;
import ic2.api.item.ISpecialElectricItem;
import li.cil.oc.common.ToolDurabilityProviders;
import li.cil.oc2.Config;
import scala.Option;

/** OC1 reports a fraction, while the native OC2 block module reports remaining damage points. */
final class ToolDurability {

    private ToolDurability() {}

    static Map<String, Object> read(ItemStack equipped, ItemStack selected, Predicate<String> loaded) {
        ItemStack tool = equipped == null ? selected : equipped;
        if (tool == null || tool.getItem() == null || tool.stackSize <= 0) return Map.of("reason", "no tool equipped");
        double value = Double.NaN;
        // OC includes addon-provided tools registered through IMC. The direct adapters also work without OC.
        if (Config.allowOCComponents && loaded.test("OpenComputers")) value = query(tool, NativeOC::read);
        if (!Double.isFinite(value) && loaded.test("gregtech")) value = query(tool, GregTech::read);
        if (!Double.isFinite(value) && loaded.test("IC2")) value = query(tool, IndustrialCraft::read);
        if (!Double.isFinite(value)) value = query(tool, ToolDurability::vanilla);
        if (!Double.isFinite(value)) return Map.of("reason", "tool cannot be damaged");
        return Map.of("durability", Math.max(0, Math.min(1, value)));
    }

    private static double query(ItemStack tool, ToDoubleFunction<ItemStack> provider) {
        try {
            // Some addon managers normalize NBT while reading. They must never change the robot's actual tool.
            return provider.applyAsDouble(tool.copy());
        } catch (RuntimeException | LinkageError unavailable) {
            return Double.NaN;
        }
    }

    private static double vanilla(ItemStack tool) {
        return tool.isItemStackDamageable() ? remaining(tool.getItemDamage(), tool.getMaxDamage()) : Double.NaN;
    }

    static double remaining(long damage, long maximum) {
        return maximum > 0 ? 1 - (double) damage / maximum : Double.NaN;
    }

    private static final class NativeOC {

        static double read(ItemStack tool) {
            Option<Object> result = ToolDurabilityProviders.getDurability(tool);
            return result != null && result.isDefined() && result.get() instanceof Number value ? value.doubleValue()
                : Double.NaN;
        }
    }

    private static final class GregTech {

        static double read(ItemStack tool) {
            if (!(tool.getItem() instanceof IDamagableItem) || !tool.hasTagCompound()) return Double.NaN;
            // Same fields as GT5U MetaGeneratedTool.getToolDamage/getToolMaxDamage. Loading that concrete
            // class also links its Railcraft, BuildCraft and ProjectRed tool interfaces on minimal installs.
            NBTTagCompound stats = tool.getTagCompound()
                .getCompoundTag("GT.ToolStats");
            return remaining(stats.getLong("Damage"), stats.getLong("MaxDamage"));
        }
    }

    private static final class IndustrialCraft {

        static double read(ItemStack tool) {
            if (!(tool.getItem() instanceof IElectricItem item)) return Double.NaN;
            double maximum = item.getMaxCharge(tool);
            if (!(maximum > 0) || !Double.isFinite(maximum)) return Double.NaN;
            IElectricItemManager manager = item instanceof ISpecialElectricItem special ? special.getManager(tool)
                : ElectricItem.manager;
            return manager == null ? Double.NaN : manager.getCharge(tool) / maximum;
        }
    }
}
