/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.render;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.client.IItemRenderer;
import net.minecraftforge.client.MinecraftForgeClient;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.client.registry.RenderingRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.Content;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.bus.BusCable;
import li.cil.oc2.robot.RobotEntity;

/** The chunk renderer emits atlas quads only. Animated content is drawn separately by DeviceRenderer. */
@SideOnly(Side.CLIENT)
public final class OC2Renderers implements ISimpleBlockRenderingHandler {

    private static final int ID = RenderingRegistry.getNextAvailableRenderId();
    private static final Map<String, BlockModel> MODELS = new ConcurrentHashMap<>();
    private static final int WHITE = 0xFFFFFF;

    private OC2Renderers() {}

    public static void initialize() {
        RenderingRegistry.registerBlockHandler(new OC2Renderers());
        ClientRegistry.bindTileEntitySpecialRenderer(DeviceTile.class, new DeviceRenderer());
        RobotRenderer robot = new RobotRenderer();
        RenderingRegistry.registerEntityRenderingHandler(RobotEntity.class, robot);
        ModelItemRenderer items = new ModelItemRenderer(robot);
        MinecraftForgeClient.registerItemRenderer(Content.item("robot"), items);
        MinecraftForgeClient.registerItemRenderer(Content.item("bus_interface"), items);
    }

    public static int renderId() {
        return ID;
    }

    public static IIcon registerIcons(IIconRegister register, String kind) {
        switch (kind) {
            case "bus_cable" -> {
                register(register, "cable_link");
                register(register, "cable_straight");
                register(register, "cable_plug");
                register(register, "cable_support");
                register(register, "cable_base");
            }
            case "network_connector" -> {
                register(register, kind);
                register(register, "network_connector_indicator");
            }
            case "transposer" -> {
                register(register, kind);
                register(register, "transposer_glow");
            }
            default -> register(register, kind);
        }
        // Breaking particles and other mods requesting getIcon should see the face, not the packed model UV atlas.
        return register.registerIcon("oc2:particle/" + kind);
    }

    private static void register(IIconRegister register, String name) {
        MODELS.put(name, new BlockModel(name, register.registerIcon("oc2:" + name)));
    }

    @Override
    public int getRenderId() {
        return ID;
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block, int modelId,
        RenderBlocks renderer) {
        String kind = Content.id(block);
        BlockModel.Draw draw = new BlockModel.Draw(world, x, y, z, renderer);
        if ("bus_cable".equals(kind)) {
            if (world.getTileEntity(x, y, z) instanceof DeviceTile cable) {
                renderCable(world, cable, draw);
            } else {
                MODELS.get("cable_base")
                    .render(draw, ForgeDirection.SOUTH, WHITE);
            }
            return true;
        }

        BlockModel model = MODELS.get(kind);
        if (model == null) return false;
        ForgeDirection facing = ForgeDirection.getOrientation(world.getBlockMetadata(x, y, z));
        if (facing == ForgeDirection.UNKNOWN) facing = ForgeDirection.NORTH;
        model.render(draw, facing, WHITE);
        if ("transposer".equals(kind)) {
            MODELS.get("transposer_glow")
                .render(draw, facing, WHITE);
        } else if ("network_connector".equals(kind) && world.getTileEntity(x, y, z) instanceof DeviceTile tile
            && tile.active()) {
                MODELS.get("network_connector_indicator")
                    .render(draw, facing, WHITE);
            }
        return true;
    }

    private static void renderCable(IBlockAccess world, DeviceTile cable, BlockModel.Draw draw) {
        ItemStack cover = BusCable.facade(cable);
        if (cover != null) {
            Block block = Block.getBlockFromItem(cover.getItem());
            if (block != null && block != Blocks.air) {
                draw.facade(
                    block,
                    cover.getItem()
                        .getMetadata(cover.getItemDamage()));
                return;
            }
        }

        int plugs = BusCable.interfaces(cable);
        int links = BusCable.connections(world, cable) & ~plugs;
        int color = BusCable.color(cable);
        if (BusCable.hasCable(cable)) {
            ForgeDirection axis = plugs == 0 ? straightAxis(links) : null;
            if (axis != null) {
                MODELS.get("cable_straight")
                    .render(draw, axis, color);
            } else {
                MODELS.get("cable_base")
                    .render(draw, ForgeDirection.SOUTH, color);
                ForgeDirection support = support(world, cable, links, plugs);
                if (support != null) MODELS.get("cable_support")
                    .render(draw, support, color);
            }
        }
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            int mask = 1 << side.ordinal();
            if ((plugs & mask) != 0) {
                MODELS.get("cable_plug")
                    .render(draw, side, color);
            } else if ((links & mask) != 0) {
                MODELS.get("cable_link")
                    .render(draw, side, color);
            }
        }
    }

    private static ForgeDirection straightAxis(int mask) {
        return switch (mask) {
            case 0x03 -> ForgeDirection.UP;
            case 0x0C -> ForgeDirection.SOUTH;
            case 0x30 -> ForgeDirection.WEST;
            default -> null;
        };
    }

    private static ForgeDirection support(IBlockAccess world, DeviceTile cable, int links, int plugs) {
        ForgeDirection support = null;
        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            int mask = 1 << side.ordinal();
            if ((links & mask) != 0) continue;
            int x = cable.xCoord + side.offsetX;
            int y = cable.yCoord + side.offsetY;
            int z = cable.zCoord + side.offsetZ;
            if (y < 0 || y >= 256 || world instanceof World level && !level.blockExists(x, y, z)) continue;
            if (world.isSideSolid(x, y, z, side.getOpposite(), false)) {
                if ((plugs & mask) != 0) return null;
                if (support == null) support = side;
            }
        }
        return support;
    }

    @Override
    public void renderInventoryBlock(Block block, int metadata, int modelId, RenderBlocks renderer) {
        String kind = Content.id(block);
        GL11.glPushMatrix();
        try {
            GL11.glRotatef(90, 0, 1, 0);
            GL11.glTranslatef(-0.5f, -0.5f, -0.5f);
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            if ("bus_cable".equals(kind)) {
                MODELS.get("cable_straight")
                    .inventory(ForgeDirection.SOUTH);
                MODELS.get("cable_link")
                    .inventory(ForgeDirection.NORTH);
                MODELS.get("cable_link")
                    .inventory(ForgeDirection.SOUTH);
            } else {
                MODELS.get(kind)
                    .inventory("network_connector".equals(kind) ? ForgeDirection.UP : ForgeDirection.SOUTH);
                if ("transposer".equals(kind)) MODELS.get("transposer_glow")
                    .inventory(ForgeDirection.SOUTH);
            }
            t.draw();
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static final class ModelItemRenderer implements IItemRenderer {

        private final RobotRenderer robot;

        ModelItemRenderer(RobotRenderer robot) {
            this.robot = robot;
        }

        @Override
        public boolean handleRenderType(ItemStack stack, ItemRenderType type) {
            return type != ItemRenderType.FIRST_PERSON_MAP;
        }

        @Override
        public boolean shouldUseRenderHelper(ItemRenderType type, ItemStack stack, ItemRendererHelper helper) {
            return true;
        }

        @Override
        public void renderItem(ItemRenderType type, ItemStack stack, Object... data) {
            GL11.glPushMatrix();
            GL11.glPushAttrib(GL11.GL_TEXTURE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_ENABLE_BIT);
            try {
                if (type == ItemRenderType.EQUIPPED || type == ItemRenderType.EQUIPPED_FIRST_PERSON) {
                    GL11.glTranslatef(0.5f, 0.5f, 0.5f);
                }
                if (type == ItemRenderType.INVENTORY) GL11.glRotatef(90, 0, 1, 0);
                if (stack.getItem() == Content.item("robot")) {
                    GL11.glTranslatef(0, -7 / 16f, 0);
                    robot.renderItem();
                } else {
                    Minecraft.getMinecraft()
                        .getTextureManager()
                        .bindTexture(TextureMap.locationBlocksTexture);
                    GL11.glScalef(1.5f, 1.5f, 1.5f);
                    GL11.glTranslatef(-0.5f, -0.5f, -13.5f / 16);
                    Tessellator.instance.startDrawingQuads();
                    MODELS.get("cable_plug")
                        .inventory(ForgeDirection.SOUTH);
                    Tessellator.instance.draw();
                }
            } finally {
                GL11.glPopAttrib();
                GL11.glPopMatrix();
            }
        }
    }
}
