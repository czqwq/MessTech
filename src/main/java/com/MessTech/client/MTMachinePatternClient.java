package com.MessTech.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;

import org.lwjgl.opengl.GL11;

import com.MessTech.common.pattern.MachinePatternMetadata;

import appeng.api.implementations.ICraftingPatternItem;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.recipe.RecipeMap;

/** Encoded-pattern recipe binding tooltip and short-lived Waila link previews. */
@SideOnly(Side.CLIENT)
public final class MTMachinePatternClient {

    private static NBTTagCompound link;
    private static long expires;

    public static void init() {
        MinecraftForge.EVENT_BUS.register(new MTMachinePatternClient());
    }

    public static void preview(NBTTagCompound data) {
        link = (NBTTagCompound) data.copy();
        expires = System.currentTimeMillis() + 250;
    }

    @SubscribeEvent
    public void tooltip(ItemTooltipEvent event) {
        if (!(event.itemStack.getItem() instanceof ICraftingPatternItem)) return;
        String name = MachinePatternMetadata.recipeMap(event.itemStack);
        var map = RecipeMap.ALL_RECIPE_MAPS.get(name);
        String localized = map == null ? StatCollector.translateToLocal("machine.pattern.unbound")
            : StatCollector.translateToLocal(map.unlocalizedName);
        event.toolTip.add(StatCollector.translateToLocalFormatted("machine.pattern.bound_map", localized));
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        var mc = Minecraft.getMinecraft();
        if (link == null || System.currentTimeMillis() > expires
            || mc.theWorld == null
            || mc.theWorld.provider.dimensionId != link.getInteger("dim")) return;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_LINE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glLineWidth(2);
        GL11.glPushMatrix();
        GL11.glTranslated(-RenderManager.renderPosX, -RenderManager.renderPosY, -RenderManager.renderPosZ);
        Tessellator tess = Tessellator.instance;
        tess.startDrawing(GL11.GL_LINES);
        tess.setColorRGBA_F(0.65f, 0.45f, 0.9f, 0.8f);
        tess.addVertex(link.getInteger("sx") + 0.5, link.getInteger("sy") + 0.5, link.getInteger("sz") + 0.5);
        tess.addVertex(link.getInteger("x") + 0.5, link.getInteger("y") + 0.5, link.getInteger("z") + 0.5);
        tess.draw();
        GL11.glPopMatrix();
        GL11.glPopAttrib();
    }
}
