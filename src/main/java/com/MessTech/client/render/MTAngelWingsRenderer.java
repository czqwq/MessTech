package com.MessTech.client.render;

import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.model.ModelFormatException;
import net.minecraftforge.client.model.obj.WavefrontObject;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import com.MessTech.common.items.MTItems;
import com.MessTech.init.MessTech;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

public final class MTAngelWingsRenderer implements IResourceManagerReloadListener {

    private static final ResourceLocation MODEL = new ResourceLocation("messtech", "models/ema_wings.obj");
    private static final ResourceLocation TEXTURE = new ResourceLocation("messtech", "textures/models/ema_wings.png");
    static final float EMA_SCALE = 0.7F;
    private static final float SIZE_MULTIPLIER = 1.15F;
    private static final float UP_OFFSET = 0.0625F;
    private static final float BACK_OFFSET = 0.125F;
    private static final float SIDE_OFFSET = 0.085F;
    private static final MTAngelWingsRenderer INSTANCE = new MTAngelWingsRenderer();
    private final Map<EntityPlayer, Pose> poses = new WeakHashMap<>();
    private int wingLists;
    private boolean modelLoadFailed;

    public static void init() {
        MinecraftForge.EVENT_BUS.register(INSTANCE);
        ((IReloadableResourceManager) Minecraft.getMinecraft()
            .getResourceManager()).registerReloadListener(INSTANCE);
    }

    public static void setRemoteFlight(EntityPlayer player, boolean flying) {
        INSTANCE.poses.computeIfAbsent(player, ignored -> new Pose()).flying = flying;
    }

    static boolean shouldRender(EntityPlayer player) {
        return !player.isInvisible() && MTItems.angelWings.hasEmaWings(player);
    }

    @SubscribeEvent
    public void onPlayerRender(RenderPlayerEvent.Specials.Post event) {
        EntityPlayer player = event.entityPlayer;
        if (!shouldRender(player)) return;

        GL11.glPushMatrix();
        try {
            event.renderer.modelBipedMain.bipedBody.postRender(1F / 16F);
            float back = player.getCurrentArmor(2) == null ? 0.145F : 0.19F;
            GL11.glTranslatef(0, 0.19F, back);
            // ModelBiped uses the opposite X and Y axes from the exported YSMU mesh.
            GL11.glScalef(-1F, -1F, 1F);
            draw(player, event.partialRenderTick, EMA_SCALE);
        } finally {
            GL11.glPopMatrix();
        }
    }

    static void draw(EntityPlayer player, float partialTick, float scale) {
        INSTANCE.renderWings(player, partialTick, scale);
    }

    private void renderWings(EntityPlayer player, float partialTick, float scale) {
        Minecraft minecraft = Minecraft.getMinecraft();
        Pose pose = poses.computeIfAbsent(player, ignored -> new Pose());
        float age = player.ticksExisted + partialTick;
        boolean flying = player == minecraft.thePlayer ? player.capabilities.isFlying : pose.flying;
        float flight = pose.blend(age, flying);

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        GL11.glPushMatrix();
        try {
            if (!prepareModel()) return;
            minecraft.renderEngine.bindTexture(TEXTURE);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL12.GL_RESCALE_NORMAL);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1F);
            GL11.glColor4f(1F, 1F, 1F, 1F);
            GL11.glTranslatef(0F, UP_OFFSET, BACK_OFFSET);
            float wingScale = scale * SIZE_MULTIPLIER;
            GL11.glScalef(wingScale, wingScale, wingScale);
            for (WingPart part : WingPart.PARTS) {
                part.render(age, flight, wingLists + part.ordinal());
            }
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private boolean prepareModel() {
        if (wingLists != 0) return true;
        if (modelLoadFailed) return false;
        try {
            WavefrontObject model = new WavefrontObject(MODEL);
            wingLists = GLAllocation.generateDisplayLists(WingPart.PARTS.length);
            for (WingPart part : WingPart.PARTS) {
                GL11.glNewList(wingLists + part.ordinal(), GL11.GL_COMPILE);
                try {
                    model.renderOnly(part.group);
                } finally {
                    GL11.glEndList();
                }
            }
            return true;
        } catch (ModelFormatException e) {
            modelLoadFailed = true;
            MessTech.LOG.error("Could not load the EMA wings model", e);
            return false;
        }
    }

    @Override
    public void onResourceManagerReload(IResourceManager manager) {
        if (wingLists != 0) {
            GLAllocation.deleteDisplayLists(wingLists);
            wingLists = 0;
        }
        modelLoadFailed = false;
    }

    private enum WingPart {

        LEFT_UPPER("leftshangyi", 1, 0, -0.186504F, 0.299696F, -0.006259F),
        LEFT_MIDDLE("leftzhongyi", 1, 1, -0.257076F, -0.108611F, 0.007047F),
        LEFT_LOWER("leftxiayi", 1, 2, -0.252825F, -0.578622F, 0.009570F),
        RIGHT_UPPER("rightshangyi", -1, 0, 0.186504F, 0.299696F, -0.006259F),
        RIGHT_MIDDLE("rightzhongyi", -1, 1, 0.257076F, -0.108611F, 0.007047F),
        RIGHT_LOWER("rightxiayi", -1, 2, 0.252825F, -0.578622F, 0.009570F);

        private static final WingPart[] PARTS = values();
        private final String group;
        private final int side;
        private final int segment;
        private final float x;
        private final float y;
        private final float z;

        WingPart(String group, int side, int segment, float x, float y, float z) {
            this.group = group;
            this.side = side;
            this.segment = segment;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        private void render(float age, float flight, int list) {
            // The pack's pre_parallel2 sway and bone rest rotations. MoLang sine takes degrees.
            float seconds = age / 20F;
            float yaw;
            float roll;
            switch (segment) {
                case 0 -> {
                    yaw = side * (15F - 7F * sine(seconds * 42F + 30F));
                    roll = side * 10F * sine(seconds * 30F + 30F);
                }
                case 1 -> {
                    yaw = side * 7F - 7F * sine(seconds * 42F + 30F);
                    roll = -side * 10F * sine(seconds * 30F);
                }
                default -> {
                    yaw = 0;
                    roll = side * (5F - 3F * sine(seconds * 20F));
                }
            }
            float beat = age * 24F - 28F * segment; // One 0.75 s stroke with a delay down the wing.
            yaw += side * flight * (13F + 22F * sine(beat));
            roll += side * flight * 8F * sine(beat + 90F);

            GL11.glPushMatrix();
            try {
                GL11.glTranslatef(x - side * SIDE_OFFSET, y, z);
                GL11.glRotatef(roll, 0, 0, 1);
                GL11.glRotatef(yaw, 0, 1, 0);
                GL11.glCallList(list);
            } finally {
                GL11.glPopMatrix();
            }
        }

        private static float sine(float degrees) {
            return MathHelper.sin(degrees * ((float) Math.PI / 180F));
        }
    }

    private static final class Pose {

        private boolean flying;
        private float age = -1;
        private float weight;

        private float blend(float now, boolean inFlight) {
            float target = inFlight ? 1F : 0F;
            if (age < 0 || now < age - 1F) {
                weight = target;
            } else {
                float step = Math.max(0, now - age) / 6F;
                weight += MathHelper.clamp_float(target - weight, -step, step);
            }
            age = now;
            return weight;
        }
    }
}
