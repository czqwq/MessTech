package com.MessTech.client.render;

import static com.MessTech.common.network.OmegaFieldPacket.ACCELERATING;
import static com.MessTech.common.network.OmegaFieldPacket.AUTO_RETURN;
import static com.MessTech.common.network.OmegaFieldPacket.COLLIDING;
import static com.MessTech.common.network.OmegaFieldPacket.CRAFTING;
import static com.MessTech.common.network.OmegaFieldPacket.RUNNING;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.world.WorldEvent;

import org.lwjgl.opengl.GL11;

import com.MessTech.common.machine.MTOmegaHadronCollider;
import com.MessTech.common.network.OmegaFieldPacket;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.enums.SoundResource;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.util.GTUtility;

/**
 * The collider extends 258 blocks behind its controller. Draw in the world pass so the controller's TESR distance
 * cannot clip a nearby arc. All positions below use the controller's Y and the intersection of the four beam axes.
 */
@SideOnly(Side.CLIENT)
public final class MTOmegaColliderRenderer {

    private static final ResourceLocation GLOW = new ResourceLocation("messtech", "textures/misc/omegaField.png");
    private static final int RING = ACCELERATING | COLLIDING;
    private static final int BLUE = 0x37BAFF, AMBER = 0xFF8A28, CYAN = 0x61F2FF, WHITE = 0xDBFFFF;
    private static final int SEGMENTS = 384;
    private static final double TAU = 2 * Math.PI;
    private static final double[] COS = new double[SEGMENTS + 1], SIN = new double[SEGMENTS + 1];

    // Both sources use the same controller coordinates. Never retain GT tiles or worlds across a chunk unload.
    private static final Map<ChunkCoordinates, Activity> ACTIVE = new HashMap<>();

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            COS[i] = Math.cos(TAU * i / SEGMENTS);
            SIN[i] = Math.sin(TAU * i / SEGMENTS);
        }
    }

    private MTOmegaColliderRenderer() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.register(new MTOmegaColliderRenderer());
    }

    /** Called only by the client MTE, with the flags received from the server via GT's custom data byte. */
    public static void track(MTOmegaHadronCollider controller, int flags) {
        IGregTechTileEntity tile = controller.getBaseMetaTileEntity();
        WorldClient world = Minecraft.getMinecraft().theWorld;
        if (tile == null || world == null || tile.getWorld() != world) return;
        if (ACTIVE.isEmpty() && (flags & RUNNING) == 0) return;
        ForgeDirection back = controller.getExtendedFacing()
            .getRelativeBackInWorld();
        ChunkCoordinates pos = tile.getCoords();
        if ((flags & RUNNING) == 0) {
            // A newly loaded local tile can still be waiting for its GT data byte. Keep the separately received
            // eight-lane packet until GT catches up or the server clears the field.
            Activity active = ACTIVE.get(pos);
            if (active == null || tile.getTimer() <= 20 || world.getTotalWorldTime() - active.received <= 4) return;
        }
        Activity state = update(world, pos, back, flags, -1);
        if (state == null) return;
        // A GT tile joining an already-running field is not a new startup.
        boolean running = (flags & RING) != 0;
        if (running && !state.localRunning && tile.getTimer() > 20 && !tile.isMuffled()) {
            GTUtility.doSoundAtClient(
                SoundResource.GT_MACHINES_LHC_SPIN_UP,
                200,
                1F,
                tile.getXCoord() + 0.5,
                tile.getYCoord() + 0.5,
                tile.getZCoord() + 0.5);
        }
        state.localRunning = running;
    }

    /** A distant viewer needs no GT tile or chunk lookup. Packets never trigger local sound. */
    public static void receive(WorldClient world, int x, int y, int z, ForgeDirection back, int flags, int lanes) {
        update(world, new ChunkCoordinates(x, y, z), back, flags, lanes);
    }

    private static Activity update(WorldClient world, ChunkCoordinates pos, ForgeDirection back, int flags, int lanes) {
        if ((flags & RUNNING) == 0) {
            ACTIVE.remove(pos);
            return null;
        }
        if (back == ForgeDirection.UNKNOWN || back.offsetY != 0) return null;
        Activity state = ACTIVE.get(pos);
        if (state == null) {
            state = new Activity();
            // GT's getCoords() returns a reusable mutable object.
            ACTIVE.put(new ChunkCoordinates(pos), state);
        }
        state.x = pos.posX + 0.5 + OmegaFieldPacket.OFFSET * back.offsetX;
        state.y = pos.posY + 0.5;
        state.z = pos.posZ + 0.5 + OmegaFieldPacket.OFFSET * back.offsetZ;
        state.back = back;
        long now = world.getTotalWorldTime();
        if ((flags & RING) != 0 && (state.flags & RING) == 0) state.started = now;
        state.flags = flags;
        state.seen = now;
        if (lanes >= 0) {
            state.received = now;
            state.lanes = lanes;
        }
        return state;
    }

    @SubscribeEvent
    public void unload(WorldEvent.Unload event) {
        if (event.world instanceof WorldClient) ACTIVE.clear();
    }

    @SubscribeEvent
    public void render(RenderWorldLastEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        WorldClient world = mc.theWorld;
        if (world == null || ACTIVE.isEmpty()) return;
        long ticks = world.getTotalWorldTime();
        ACTIVE.values()
            .removeIf(
                state -> ticks < state.seen
                    || (ticks - state.seen > 4 && ticks - state.received > OmegaFieldPacket.INTERVAL * 2));
        if (ACTIVE.isEmpty()) return;

        Frustrum camera = new Frustrum();
        camera.setPosition(RenderManager.renderPosX, RenderManager.renderPosY, RenderManager.renderPosZ);
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_DEPTH_BUFFER_BIT
                | GL11.GL_TEXTURE_BIT
                | GL11.GL_TRANSFORM_BIT
                | GL11.GL_CURRENT_BIT);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT);
        try {
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            OpenGlHelper.setClientActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            mc.getTextureManager()
                .bindTexture(GLOW);
            for (Activity state : ACTIVE.values()) {
                if (!camera.isBoxInFrustum(
                    state.x - 132,
                    state.y - 8,
                    state.z - 132,
                    state.x + 132,
                    state.y + 42,
                    state.z + 132)) continue;
                GL11.glPushMatrix();
                try {
                    GL11.glTranslated(
                        state.x - RenderManager.renderPosX,
                        state.y - RenderManager.renderPosY,
                        state.z - RenderManager.renderPosZ);
                    state.draw(world, camera, ticks, event.partialTicks, mc.gameSettings.particleSetting);
                } finally {
                    GL11.glPopMatrix();
                }
            }
        } finally {
            GL11.glPopClientAttrib();
            GL11.glPopAttrib();
        }
    }

    private static final class Activity {

        double x, y, z;
        long started, seen, received = -2 * OmegaFieldPacket.INTERVAL;
        boolean localRunning;
        int flags, lanes;
        ForgeDirection back;

        void draw(WorldClient world, Frustrum camera, long tick, float partial, int detail) {
            double time = tick + (double) partial;
            boolean colliding = (flags & COLLIDING) != 0;
            boolean returning = colliding && (flags & AUTO_RETURN) != 0
                && lanes != 0
                && tick - received <= OmegaFieldPacket.INTERVAL * 2;
            boolean crafting = (flags & CRAFTING) != 0;
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            t.setBrightness(0xF000F0);
            if ((flags & RING) != 0) {
                // Integrate a ramp instead of changing the phase multiplier, keeping packet positions continuous.
                double elapsed = time - started;
                double travel = elapsed < 100 ? elapsed * elapsed / 200 : elapsed - 50;
                ring(world, camera, t, 120, 1, travel / 160, BLUE, colliding ? 0.48 : 1, detail);
                if (colliding) {
                    ring(world, camera, t, 106, -2, -travel / 110, AMBER, 1, detail);
                    // Same radial axes and tangent order as OmegaShape.place, rotated with the controller.
                    int bx = back.offsetX;
                    int bz = back.offsetZ;
                    int mask = returning ? lanes : 0;
                    detector(world, t, bx, bz, time, mask & 3, detail);
                    detector(world, t, -bx, -bz, time + 10, (mask >> 2) & 3, detail);
                    detector(world, t, bz, -bx, time + 15, (mask >> 4) & 3, detail);
                    detector(world, t, -bz, bx, time + 5, (mask >> 6) & 3, detail);
                }
            }
            if ((returning || crafting) && loaded(world, 0, 0)
                && camera.isBoxInFrustum(x - 15, y + 17, z - 15, x + 15, y + 41, z + 15)) {
                chamber(t, time, crafting, detail);
            }
            t.draw();
        }

        // WorldClient.chunkExists always returns true. Its provider returns a blank chunk for missing columns.
        boolean loaded(WorldClient world, double localX, double localZ) {
            return !world.getChunkFromChunkCoords((int) Math.floor(x + localX) >> 4, (int) Math.floor(z + localZ) >> 4)
                .isEmpty();
        }

        /** Each magnet ribbon rides the top of the casing and has a second face visible from ground level. */
        void ring(WorldClient world, Frustrum camera, Tessellator t, int radius, int height, double turns, int color,
            double strength, int detail) {
            int step = detail == 2 ? 2 : 1;
            double flank = radius + (radius == 120 ? 4.65 : -4.65);
            for (int sector = 0; sector < SEGMENTS; sector += 4) {
                double sx = radius * COS[sector + 2], sz = radius * SIN[sector + 2];
                if (!camera.isBoxInFrustum(x + sx - 11, y - 6, z + sz - 11, x + sx + 11, y + 8, z + sz + 11)
                    || !loaded(world, sx, sz)) continue;
                for (int i = sector; i < sector + 4; i += step) {
                    int j = i + step;
                    double a = intensity(i, turns) * strength, b = intensity(j, turns) * strength;
                    double top = height + 3.64;
                    edge(t, COS[i] * radius, top, SIN[i] * radius, COS[i] * 2.4, 0, SIN[i] * 2.4, color, a);
                    end(t, COS[j] * radius, top, SIN[j] * radius, COS[j] * 2.4, 0, SIN[j] * 2.4, color, b);
                    edge(t, COS[i] * flank, height, SIN[i] * flank, 0, 2.3, 0, color, a);
                    end(t, COS[j] * flank, height, SIN[j] * flank, 0, 2.3, 0, color, b);
                }
            }
        }

        /** Staggered flashes are visual timing, not additional particle rolls. */
        void detector(WorldClient world, Tessellator t, int dx, int dz, double time, int mask, int detail) {
            double phase = time % 20 / 20;
            double pulse = (1 - phase) * (1 - phase);
            if (loaded(world, 113 * dx, 113 * dz)) {
                glow(t, 113 * dx, 15.7, 113 * dz, 11, AMBER, pulse);
                glow(t, 113 * dx, 15.9, 113 * dz, 4, WHITE, pulse);
            }
            for (int lane = -5; lane <= 5; lane += 10) {
                double startX = dx * 96.45 + dz * lane, startZ = dz * 96.45 - dx * lane;
                if (loaded(world, startX, startZ)) glow(t, startX, 0, startZ, 4, AMBER, 0.25 + 0.75 * pulse);
                if ((mask & (lane > 0 ? 2 : 1)) == 0) continue;
                // Thin crossed ribbons remain visible both overhead and from the side. Never draw the untracked
                // portion of a return path across the void at a client's chunk boundary.
                for (int n = 0; n < 16; n++) {
                    double a = 81.9 * n / 16, b = 81.9 * (n + 1) / 16;
                    double ax = startX - dx * a, az = startZ - dz * a;
                    double bx = startX - dx * b, bz = startZ - dz * b;
                    if (!loaded(world, (ax + bx) / 2, (az + bz) / 2)) continue;
                    edge(t, ax, 0, az, 0, 0.9, 0, CYAN, 0.32);
                    end(t, bx, 0, bz, 0, 0.9, 0, CYAN, 0.32);
                    edge(t, ax, 0, az, dz, 0, -dx, BLUE, 0.38);
                    end(t, bx, 0, bz, dz, 0, -dx, BLUE, 0.38);
                }
                for (int j = 0; j < (detail == 2 ? 1 : 7); j++) {
                    double progress = (phase + (lane > 0 ? 0.5 : 0) + 1 - j * 0.015) % 1;
                    double px = startX - dx * progress * 81.9, pz = startZ - dz * progress * 81.9;
                    if (loaded(world, px, pz)) glow(t, px, 0, pz, 2.8 - j * 0.32, j == 0 ? WHITE : CYAN, 1 - j * 0.13);
                }
            }
        }
    }

    private static double intensity(int index, double turns) {
        double wave = (turns - (double) index / SEGMENTS) * (turns >= 0 ? 8 : -8);
        double pulse = Math.max(0, 1 - (wave - Math.floor(wave)) * 2.5);
        return 0.19 + 0.81 * pulse * pulse;
    }

    /** The aperture over the roof is shared by the independent crafting threads and the automatic return field. */
    private static void chamber(Tessellator t, double time, boolean crafting, int detail) {
        double center = 28.5 + 0.3 * Math.sin(time / 10);
        int color = crafting ? AMBER : CYAN;
        glow(t, 0, center, 0, 13, BLUE, 0.80);
        glow(t, 0, center, 0, 7, color, 0.96);
        glow(t, 0, center, 0, 3.8, WHITE, 1);
        for (int k = 0; k < 2; k++) {
            edge(t, 0, 22.5, 0, k * 2, 0, (1 - k) * 2, CYAN, 0.48);
            end(t, 0, center, 0, k, 0, 1 - k, WHITE, 0.94);
        }
        // Three inclined orbits precess around the lens, each with a moving bunch of particles.
        for (int k = 0; k < 3; k++) {
            double angle = time / 93 + TAU * k / 3;
            double u = Math.cos(angle), v = Math.sin(angle);
            int tint = k == 1 ? color : CYAN;
            int step = detail == 2 ? 16 : 8;
            for (int j = 0; j <= SEGMENTS; j += step) {
                double rx = 6.8 * COS[j] * u - 3.9 * SIN[j] * v;
                double rz = 6.8 * COS[j] * v + 3.9 * SIN[j] * u;
                double ry = center + 4.9 * SIN[j];
                double w = (0.46 + 0.26 * Math.cos(TAU * j / SEGMENTS - time / 9)) / 6.8;
                if (j > 0) end(t, rx, ry, rz, w * rx, w * (ry - center), w * rz, tint, 0.66);
                if (j < SEGMENTS) edge(t, rx, ry, rz, w * rx, w * (ry - center), w * rz, tint, 0.66);
            }
            double a = Math.cos(time / 9), b = Math.sin(time / 9);
            glow(t, 6.8 * a * u - 3.9 * b * v, center + 4.9 * b, 6.8 * a * v + 3.9 * b * u, 2, tint, 0.95);
        }
    }

    /** A pair of these edges forms a quad sampling a radial light profile through the texture centre. */
    private static void edge(Tessellator t, double x, double y, double z, double dx, double dy, double dz, int rgb,
        double alpha) {
        t.setColorRGBA_I(rgb, (int) (alpha * 255));
        t.addVertexWithUV(x - dx, y - dy, z - dz, 0, 0.5);
        t.addVertexWithUV(x + dx, y + dy, z + dz, 1, 0.5);
    }

    private static void end(Tessellator t, double x, double y, double z, double dx, double dy, double dz, int rgb,
        double alpha) {
        t.setColorRGBA_I(rgb, (int) (alpha * 255));
        t.addVertexWithUV(x + dx, y + dy, z + dz, 1, 0.5);
        t.addVertexWithUV(x - dx, y - dy, z - dz, 0, 0.5);
    }

    private static void glow(Tessellator t, double x, double y, double z, double radius, int rgb, double alpha) {
        double ux = ActiveRenderInfo.rotationX * radius, uz = ActiveRenderInfo.rotationZ * radius;
        double vx = ActiveRenderInfo.rotationYZ * radius, vy = ActiveRenderInfo.rotationXZ * radius;
        double vz = ActiveRenderInfo.rotationXY * radius;
        t.setColorRGBA_I(rgb, (int) (alpha * 255));
        t.addVertexWithUV(x - ux - vx, y - vy, z - uz - vz, 0, 0);
        t.addVertexWithUV(x - ux + vx, y + vy, z - uz + vz, 0, 1);
        t.addVertexWithUV(x + ux + vx, y + vy, z + uz + vz, 1, 1);
        t.addVertexWithUV(x + ux - vx, y - vy, z + uz - vz, 1, 0);
    }
}
