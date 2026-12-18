package com.colossalchest2;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.stats.Achievement;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.common.AchievementPage;

import com.colossalchest2.ColossalChests.Part;
import com.colossalchest2.ColossalChests.Tier;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Forge 1.7.10 counterpart of the chest advancement tab. */
public final class ChestAchievements {

    private static final List<Achievement> page = new ArrayList<>();
    private static final Achievement[] formed = new Achievement[Tier.BUILT_IN.size()];
    private static final Achievement[] largest = new Achievement[Tier.BUILT_IN.size()];
    private static Achievement root, mini, changed;

    private static Achievement add(String suffix, int x, int y, ItemStack icon, Achievement parent) {
        String key = ColossalChests.ID + "." + suffix;
        Achievement achievement = new Achievement("achievement." + key, key, x, y, icon, parent);
        page.add(achievement.registerStat());
        return achievement;
    }

    static void register() {
        root = add("root", 0, 0, new ItemStack(Blocks.chest), null);
        mini = add("uncolossal", -2, 0, new ItemStack(Part.MINI.block), root);
        changed = add("material_changed", 2, 0, new ItemStack(ColossalChests.tool), root);
        for (Tier tier : Tier.BUILT_IN) {
            int i = Tier.BUILT_IN.indexOf(tier);
            formed[i] = add("formed." + tier.key(), 2 * i - 6, 2, new ItemStack(tier.core), root);
            largest[i] = add("largest." + tier.key(), 2 * i - 6, 4, new ItemStack(tier.wall), formed[i]).setSpecial();
        }
        AchievementPage
            .registerAchievementPage(new AchievementPage("Colossal Chests 2", page.toArray(new Achievement[0])));
        FMLCommonHandler.instance()
            .bus()
            .register(new ChestAchievements());
    }

    private static void grant(EntityPlayer player, Achievement achievement) {
        if (!(player instanceof EntityPlayerMP server) || server.func_147099_x() == null
            || server.func_147099_x()
                .hasAchievementUnlocked(achievement))
            return;
        if (achievement.parentAchievement != null) grant(player, achievement.parentAchievement);
        server.triggerAchievement(achievement);
    }

    static void formed(CoreTile core) {
        Shape shape = core.shape;
        Tier tier = core.block().tier;
        if (!Tier.BUILT_IN.contains(tier)) return;
        AxisAlignedBB area = AxisAlignedBB
            .getBoundingBox(
                shape.x(),
                shape.y(),
                shape.z(),
                shape.x() + shape.size(),
                shape.y() + shape.size(),
                shape.z() + shape.size())
            .expand(16, 16, 16);
        for (EntityPlayerMP player : core.getWorldObj()
            .getEntitiesWithinAABB(EntityPlayerMP.class, area)) {
            grant(player, formed[Tier.BUILT_IN.indexOf(tier)]);
            if (shape.size() == tier.maxSize) grant(player, largest[Tier.BUILT_IN.indexOf(tier)]);
        }
    }

    static void changed(EntityPlayer player) {
        grant(player, changed);
    }

    @SubscribeEvent
    public void inventory(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof EntityPlayerMP player)
            || player.ticksExisted % 20 != 0
            || player.func_147099_x() == null) return;
        if (player.func_147099_x()
            .hasAchievementUnlocked(mini)) return;
        if (player.inventory.hasItem(Item.getItemFromBlock(Part.MINI.block))) grant(player, mini);
        else if (!player.func_147099_x()
            .hasAchievementUnlocked(root) && player.inventory.hasItem(Item.getItemFromBlock(Blocks.chest)))
            grant(player, root);
    }
}
