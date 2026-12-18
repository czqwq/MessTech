package com.appliedbotania.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.entity.Entity;
import net.minecraft.network.INetHandler;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import com.appliedbotania.BotaniaApplie;
import com.appliedbotania.ae2.WirelessManaUpdate;
import com.appliedbotania.channel.EntityChannelSpark;
import com.appliedbotania.pool.TileFluixManaPool;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.client.registry.RenderingRegistry;

public final class ClientProxy extends BotaniaApplie.Proxy {

    @Override
    public void syncMana(WirelessManaUpdate update, INetHandler connection) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.func_152344_a(() -> { if (mc.getNetHandler() == connection) update.apply(mc.thePlayer); });
    }

    @Override
    public void init() {
        BotaniaApplie.pool.renderId = RenderingRegistry.getNextAvailableRenderId();
        PoolRenderer renderer = new PoolRenderer();
        RenderingRegistry.registerBlockHandler(renderer);
        ClientRegistry.bindTileEntitySpecialRenderer(TileFluixManaPool.class, renderer);
        RenderingRegistry.registerEntityRenderingHandler(EntityChannelSpark.class, new SparkRenderer());
    }

    private static final class SparkRenderer extends Render {

        protected ResourceLocation getEntityTexture(Entity entity) {
            return TextureMap.locationItemsTexture;
        }

        @Override
        public void doRender(Entity entity, double x, double y, double z, float yaw, float partial) {
            IIcon icon = (((EntityChannelSpark) entity).isMain() ? BotaniaApplie.mainSpark : BotaniaApplie.spark)
                .getIconFromDamage(0);
            GL11.glPushAttrib(
                GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
            GL11.glPushMatrix();
            bindEntityTexture(entity);
            GL11.glTranslated(x, y + .06 * Math.sin((entity.ticksExisted + partial) * .1), z);
            GL11.glRotatef(180 - renderManager.playerViewY, 0, 1, 0);
            GL11.glRotatef(-renderManager.playerViewX, 1, 0, 0);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1, 1, 1, 1);
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            t.setBrightness(0xf000f0);
            t.addVertexWithUV(-.3, -.3, 0, icon.getMinU(), icon.getMaxV());
            t.addVertexWithUV(.3, -.3, 0, icon.getMaxU(), icon.getMaxV());
            t.addVertexWithUV(.3, .3, 0, icon.getMaxU(), icon.getMinV());
            t.addVertexWithUV(-.3, .3, 0, icon.getMinU(), icon.getMinV());
            t.draw();
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }
}
