package com.MessTech.common.render;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerUseItemEvent;

import org.lwjgl.opengl.GL11;

import com.MessTech.common.items.MTItemVoidstarBow;
import com.MessTech.common.items.MTItems;
import com.MessTech.init.Config;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/** The Voidstar Piercer's charge effect. All animation is relative to the start of the local player's draw. */
@SideOnly(Side.CLIENT)
public final class MTMagicCircleRenderer {

    private static final ResourceLocation ATLAS = new ResourceLocation("messtech", "textures/misc/voidstarCircle.png");
    private static final int FULL_BRIGHT = 0xF000F0;
    private static final double SIXTH_TURN = Math.PI / 3.0;
    private static final double STAR_TIP = 170.0 / 256.0;
    private static final double RIM_DEPTH = 0.11;
    private static final double WAVE_SECONDS = 0.65;
    private static final double FADE_SECONDS = 0.25;

    private final List<Release> releases = new ArrayList<>();

    private MTMagicCircleRenderer() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.register(new MTMagicCircleRenderer());
    }

    private static int fullDrawTicks() {
        return Math.max(1, Config.voidstarbow.VOIDSTAR_BOW_DRAW_TICKS);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onStopUsing(PlayerUseItemEvent.Stop event) {
        EntityPlayer player = event.entityPlayer;
        if (!player.worldObj.isRemote || event.item.getItem() != MTItems.voidstarBow) return;
        if (player != Minecraft.getMinecraft().thePlayer) return;

        // Stop runs before clearItemInUse. A release can cross full draw between two rendered frames.
        int drawn = event.item.getMaxItemUseDuration() - event.duration;
        if (drawn > 0) releases.add(new Release(player, drawn, MTItemVoidstarBow.getMode(event.item)));
    }

    /** Keep the last pose in world space without retaining a disconnected player's world. */
    private static final class Release {

        final WeakReference<EntityPlayer> owner;
        final Vec3 eye;
        final float yaw, pitch;
        final int tick;
        final boolean de;
        final double seconds, charge, held;

        Release(EntityPlayer player, int drawn, int mode) {
            owner = new WeakReference<>(player);
            eye = player.getPosition(1);
            yaw = player.rotationYaw;
            pitch = player.rotationPitch;
            // Minecraft.runTick handles mouse release before updating the player's tick counter.
            tick = player.ticksExisted + 1;
            de = mode == MTItemVoidstarBow.MODE_DE;
            int fullDraw = fullDrawTicks();
            seconds = drawn / 20.0;
            charge = Math.min(1.0, (double) drawn / fullDraw);
            held = Math.max(0, drawn - fullDraw) / 20.0;
        }
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        Minecraft minecraft = Minecraft.getMinecraft();
        EntityPlayer player = minecraft.thePlayer;
        if (player == null || player.worldObj == null || !player.isEntityAlive()) {
            releases.clear();
            return;
        }
        float partial = event.partialTicks;
        for (int i = releases.size() - 1; i >= 0; i--) {
            Release release = releases.get(i);
            double age = Math.max(0, player.ticksExisted - release.tick + (double) partial) / 20.0;
            double held = release.charge == 1 ? release.held + age : 0;
            boolean waveActive = held > 0 && held < WAVE_SECONDS;
            if (release.owner.get() != player || (age >= FADE_SECONDS && !waveActive)) {
                releases.remove(i);
                continue;
            }
            render(
                release.eye,
                release.yaw,
                release.pitch,
                release.seconds + age,
                release.charge,
                held,
                release.de,
                1 - smooth(0, FADE_SECONDS, age));
        }
        ItemStack using = player.getItemInUse();
        if (using == null || using.getItem() != MTItems.voidstarBow) return;

        double ticks = player.getItemInUseDuration() + (double) partial;
        if (ticks <= 0.0) return;
        int fullDraw = fullDrawTicks();
        boolean de = MTItemVoidstarBow.getMode(using) == MTItemVoidstarBow.MODE_DE;

        // Use the camera's yaw even at vertical pitch so the pattern never flips at the poles.
        Vec3 eye = player.getPosition(partial);
        float yaw = player.prevRotationYaw + (player.rotationYaw - player.prevRotationYaw) * partial;
        float pitch = player.prevRotationPitch + (player.rotationPitch - player.prevRotationPitch) * partial;
        render(
            eye,
            yaw,
            pitch,
            ticks / 20.0,
            Math.min(1.0, ticks / fullDraw),
            Math.max(0, ticks - fullDraw) / 20.0,
            de,
            1);
    }

    private static void render(Vec3 eye, float yaw, float pitch, double seconds, double charge, double held, boolean de,
        double opacity) {
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_TEXTURE_BIT
                | GL11.GL_CURRENT_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(
                eye.xCoord - RenderManager.renderPosX,
                eye.yCoord - RenderManager.renderPosY,
                eye.zCoord - RenderManager.renderPosZ);
            GL11.glRotatef(-yaw, 0, 1, 0);
            GL11.glRotatef(pitch, 1, 0, 0);
            GL11.glTranslated(0, 0, 1.9);
            GL11.glScalef(-1, 1, 1);

            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            Minecraft.getMinecraft()
                .getTextureManager()
                .bindTexture(ATLAS);
            renderCircle(seconds, charge, held, de, opacity);
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    /** Charge controls the unfolding. Spin, breathing and the one-shot wave run in seconds at any draw duration. */
    private static void renderCircle(double seconds, double charge, double held, boolean de, double opacity) {
        int rim = de ? 0xFF6583 : 0xC091FF;
        int star = de ? 0xFFBB77 : 0x90EDFF;
        int accent = de ? 0xFFED9A : 0xFFCEFF;
        double iris = smooth(0, 0.24, charge);
        double unfold = smooth(0.08, 0.52, charge);
        double ring = smooth(0.24, 0.77, charge);
        double ready = smooth(0.78, 1, charge);
        double light = opacity * (0.83 + ready * (0.10 + 0.06 * Math.cos(held * 4)));
        double angle = Math.PI / 2 + 0.31 * seconds - 1.05 * (1 - unfold);
        double spin = -0.22 * seconds + 1.45 * (1 - ring);
        double radius = 0.56 + 0.44 * unfold;

        Tessellator tess = Tessellator.instance;
        if (opacity > 0) {
            // Alpha-blend the inscriptions from back to front so they remain legible against the sky.
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            tess.startDrawingQuads();
            tess.setBrightness(FULL_BRIGHT);
            Sprite.RUNES.draw(0, 0, RIM_DEPTH, 0.65 + 0.405 * ring, spin, rim, ring * light);
            Sprite.STAR.draw(0, 0, 0, radius, angle, star, unfold * light);
            for (int i = 0; i < 6; i++) {
                double start = 0.43 + i * 0.071;
                double seal = smooth(start, start + 0.20, charge);
                if (seal <= 0) continue;
                double a = angle + i * SIXTH_TURN;
                double distance = radius * (STAR_TIP + 0.47 * (1 - seal));
                Sprite.MOON.draw(
                    distance * Math.cos(a),
                    distance * Math.sin(a),
                    0,
                    0.111 * seal,
                    a - 1.1 * (1 - seal),
                    accent,
                    seal * opacity);
            }
            Sprite.IRIS.draw(
                0,
                0,
                -RIM_DEPTH,
                0.19 + 0.175 * iris - 0.032 * ready,
                0.73 * seconds - 1.4 * (1 - iris),
                accent,
                smooth(0, 0.08, charge) * light);
            tess.draw();
        }

        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        tess.startDrawingQuads();
        tess.setBrightness(FULL_BRIGHT);
        addWave(angle, star, held);
        if (opacity == 0) {
            tess.draw();
            return;
        }
        if (ready > 0) {
            double pulse = smooth(0, 0.09, held) * (1 - smooth(0.09, 0.5, held));
            double size = 0.115 + 0.082 * ready + 0.10 * pulse;
            for (int i = 0; i < 6; i++) {
                double a = spin + i * SIXTH_TURN;
                double base = ready * (0.68 + 0.22 * Math.cos(held * 4 + i));
                double alpha = opacity * (base + (1 - base) * pulse);
                Sprite.FLARE
                    .draw(0.94 * Math.cos(a), 0.94 * Math.sin(a), RIM_DEPTH, size, -0.47 * seconds, star, alpha);
            }
        }

        // Stagger the motes along spirals. Fade at both ends to hide the wrap and leave the sight line clear.
        for (int i = 0; i < 36; i++) {
            double phase = (seconds * (0.47 + 0.05 * (i % 5)) + i * 0.618034) % 1;
            double a = i * 2.4 + 0.56 * seconds + phase * phase;
            double distance = 0.29 + (1 - phase) * (0.44 + 0.5 * ring);
            Sprite mote = i % 4 == 0 ? Sprite.FLARE : Sprite.MOTE;
            mote.draw(
                distance * Math.cos(a),
                distance * Math.sin(a),
                0.24 - 0.41 * phase,
                0.039 + 0.012 * (i % 3),
                a,
                i % 2 == 0 ? star : rim,
                opacity * iris * Math.sin(phase * Math.PI) * 0.9);
        }
        tess.draw();
    }

    private static void addWave(double angle, int star, double held) {
        if (held <= 0 || held >= WAVE_SECONDS) return;
        double remaining = 1 - held / WAVE_SECONDS;
        double wave = 0.37 + 1.24 * (1 - remaining * remaining);
        Sprite.WAVE.draw(0, 0, 0, wave, angle, star, 0.8 * (1 - smooth(0.12, WAVE_SECONDS, held)));
    }

    private static double smooth(double start, double end, double value) {
        double t = (value - start) / (end - start);
        if (t < 0) t = 0;
        else if (t > 1) t = 1;
        return t * t * (3 - 2 * t);
    }

    /** PNG coordinates start at the top left. Inset to texel centres so filtering never samples another tile. */
    private enum Sprite {

        RUNES(0, 0, 512),
        STAR(512, 0, 512),
        IRIS(0, 512, 256),
        MOON(256, 512, 128),
        FLARE(384, 512, 128),
        WAVE(512, 768, 256),
        MOTE(256, 640, 128);

        private final double u0, v0, u1, v1;

        Sprite(int x, int y, int size) {
            u0 = (x + 0.5) / 1024.0;
            v0 = (y + 0.5) / 1024.0;
            u1 = (x + size - 0.5) / 1024.0;
            v1 = (y + size - 0.5) / 1024.0;
        }

        void draw(double x, double y, double z, double radius, double angle, int color, double alpha) {
            if (alpha < 1.0 / 255) return;
            double c = radius * Math.cos(angle);
            double s = radius * Math.sin(angle);
            Tessellator tess = Tessellator.instance;
            tess.setColorRGBA_I(color, (int) (255 * Math.min(1, alpha)));
            tess.addVertexWithUV(x - c + s, y - s - c, z, u0, v1);
            tess.addVertexWithUV(x - c - s, y - s + c, z, u0, v0);
            tess.addVertexWithUV(x + c - s, y + s + c, z, u1, v0);
            tess.addVertexWithUV(x + c + s, y + s - c, z, u1, v1);
        }
    }
}
