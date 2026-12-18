package com.MessTech.common.conduit;

import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraftforge.common.util.ForgeDirection;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import crazypants.enderio.conduit.ConnectionMode;
import crazypants.enderio.conduit.IConduit;
import crazypants.enderio.conduit.IConduitBundle;
import crazypants.enderio.conduit.geom.ConnectionModeGeometry;
import crazypants.enderio.conduit.geom.Offset;
import crazypants.enderio.conduit.render.ConduitBundleRenderer;
import crazypants.enderio.conduit.render.ConduitRenderer;
import crazypants.enderio.conduit.render.DefaultConduitRenderer;

/** Ender IO's native channel-colored connection arrows, at this conduit's own bundle offset. */
@SideOnly(Side.CLIENT)
public class MTEssentiaConduitRenderer extends DefaultConduitRenderer {

    public static final ThreadLocal<ConduitRenderer> INSTANCE = ThreadLocal.withInitial(MTEssentiaConduitRenderer::new);

    @Override
    public void renderEntity(ConduitBundleRenderer renderer, IConduitBundle bundle, IConduit conduit, double x,
        double y, double z, float partialTick, float worldLight, RenderBlocks blocks) {
        super.renderEntity(renderer, bundle, conduit, x, y, z, partialTick, worldLight, blocks);
        if (blocks.hasOverrideBlockTexture()) return;
        MTEnderEssentiaConduit pipe = (MTEnderEssentiaConduit) conduit;
        for (ForgeDirection dir : pipe.getExternalConnections()) {
            ConnectionMode mode = pipe.getConnectionMode(dir);
            if (!mode.acceptsInput() && !mode.acceptsOutput()) continue;
            MTEssentiaPortSettings port = pipe.port(dir);
            Offset offset = bundle.getOffset(MTEnderEssentiaConduit.class, dir);
            Tessellator.instance.setColorOpaque_F(1, 1, 1);
            ConnectionModeGeometry.renderModeConnector(dir, offset, MTEssentiaConduitClient.connector, true);
            if (mode.acceptsInput()) {
                IIcon icon = mode == ConnectionMode.IN_OUT ? MTEssentiaConduitClient.inOutInput
                    : MTEssentiaConduitClient.input;
                Tessellator.instance.setColorOpaque_I(port.inputColor.getColor());
                ConnectionModeGeometry.renderModeConnector(dir, offset, icon, false);
            }
            if (mode.acceptsOutput()) {
                IIcon icon = mode == ConnectionMode.IN_OUT ? MTEssentiaConduitClient.inOutOutput
                    : MTEssentiaConduitClient.output;
                Tessellator.instance.setColorOpaque_I(port.outputColor.getColor());
                ConnectionModeGeometry.renderModeConnector(dir, offset, icon, false);
            }
            Tessellator.instance.setColorOpaque_F(1, 1, 1);
        }
    }
}
