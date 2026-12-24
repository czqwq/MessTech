/* SPDX-License-Identifier: MIT */

package li.cil.oc2.robot;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.lang.reflect.Proxy;
import java.util.Map;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

import org.junit.Test;

import gregtech.api.interfaces.IDamagableItem;
import ic2.api.item.IElectricItemManager;
import ic2.api.item.ISpecialElectricItem;

public class ToolDurabilityTest {

    @Test
    public void noToolAndUndamageableItemHaveDifferentOcReasons() {
        assertEquals(Map.of("reason", "no tool equipped"), ToolDurability.read(null, null, id -> false));
        ItemStack pick = new ItemStack(new Item().setMaxDamage(200), 1, 150);
        assertEquals(Map.of("durability", 0.25), ToolDurability.read(null, pick, id -> false));
        assertEquals(
            Map.of("reason", "tool cannot be damaged"),
            ToolDurability.read(new ItemStack(new Item()), pick, id -> false));
        assertEquals(Map.of("durability", 0.25), ToolDurability.read(pick, null, "OpenComputers"::equals));
        pick.setItemDamage(200);
        assertEquals(Map.of("durability", 0d), ToolDurability.read(pick, null, id -> false));
        pick.setItemDamage(201);
        assertEquals(Map.of("durability", 0d), ToolDurability.read(pick, null, id -> false));
        pick.setTagCompound(new NBTTagCompound());
        pick.getTagCompound()
            .setBoolean("Unbreakable", true);
        assertEquals(Map.of("reason", "tool cannot be damaged"), ToolDurability.read(pick, null, id -> false));
    }

    @Test
    public void gregTechReadsLongToolDamageInsteadOfItemMetadataWithoutOc() {
        ItemStack tool = new ItemStack(new GregTechTool(), 1, 173);
        NBTTagCompound stats = new NBTTagCompound();
        stats.setLong("MaxDamage", 12_000_000_000L);
        stats.setLong("Damage", 3_000_000_000L);
        tool.setTagCompound(new NBTTagCompound());
        tool.getTagCompound()
            .setTag("GT.ToolStats", stats);
        assertEquals(Map.of("durability", 0.75), ToolDurability.read(tool, null, "gregtech"::equals));
        stats.setLong("MaxDamage", 0);
        assertEquals(Map.of("reason", "tool cannot be damaged"), ToolDurability.read(tool, null, "gregtech"::equals));
    }

    @Test
    public void specialElectricManagerUsesChargeAndCannotModifyTheRealTool() {
        ElectricTool item = new ElectricTool();
        ItemStack tool = new ItemStack(item);
        item.charge = 20;
        assertEquals(Map.of("durability", 0.125), ToolDurability.read(tool, null, "IC2"::equals));
        assertFalse(tool.hasTagCompound());
        item.charge = 0;
        assertEquals(Map.of("durability", 0d), ToolDurability.read(tool, null, "IC2"::equals));
        item.charge = Double.POSITIVE_INFINITY;
        assertEquals(Map.of("reason", "tool cannot be damaged"), ToolDurability.read(tool, null, "IC2"::equals));
        item.hasManager = false;
        assertEquals(Map.of("reason", "tool cannot be damaged"), ToolDurability.read(tool, null, "IC2"::equals));
    }

    private static final class GregTechTool extends Item implements IDamagableItem {

        @Override
        public boolean doDamageToItem(ItemStack tool, int damage) {
            throw new AssertionError("durability is read-only");
        }
    }

    private static final class ElectricTool extends Item implements ISpecialElectricItem {

        private double charge;
        private boolean hasManager = true;

        @Override
        public IElectricItemManager getManager(ItemStack stack) {
            if (!hasManager) return null;
            return (IElectricItemManager) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] { IElectricItemManager.class },
                (proxy, method, args) -> {
                    if (!"getCharge".equals(method.getName())) throw new AssertionError(method);
                    ((ItemStack) args[0]).setTagCompound(new NBTTagCompound());
                    return charge;
                });
        }

        @Override
        public boolean canProvideEnergy(ItemStack stack) {
            return false;
        }

        @Override
        public Item getChargedItem(ItemStack stack) {
            return this;
        }

        @Override
        public Item getEmptyItem(ItemStack stack) {
            return this;
        }

        @Override
        public double getMaxCharge(ItemStack stack) {
            return 160;
        }

        @Override
        public int getTier(ItemStack stack) {
            return 1;
        }

        @Override
        public double getTransferLimit(ItemStack stack) {
            return 32;
        }
    }
}
