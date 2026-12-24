/* SPDX-License-Identifier: MIT */

package li.cil.oc2.client.projector;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import li.cil.oc2.block.DeviceOrientation;
import li.cil.oc2.block.DeviceTile;
import li.cil.oc2.projector.Framebuffer;
import li.cil.oc2.projector.ProjectorNetwork;
import li.cil.oc2.projector.ProjectorStreams;

/** Client-only TESR extension. Texture allocation, uploads and deletion stay on the render thread. */
@SideOnly(Side.CLIENT)
public final class ProjectorRenderer {

    private static final Map<DeviceTile, Surface> SURFACES = new IdentityHashMap<>();
    private static final Map<DeviceTile, Long> EMPTY_UNTIL = new IdentityHashMap<>();
    private static final int SCAN_INTERVAL = 8;
    private static final ByteBuffer BLACK = BufferUtils.createByteBuffer(Framebuffer.SIZE);
    private static final ByteBuffer TRANSFER = BufferUtils.createByteBuffer(Framebuffer.BAND_SIZE);
    private static long tick;

    private ProjectorRenderer() {}

    public static void initialize() {
        ProjectorNetwork.onFrame(ProjectorRenderer::receive);
        FMLCommonHandler.instance()
            .bus()
            .register(new ProjectorRenderer());
    }

    private static void receive(int dimension, int x, int y, int z, long session, int band, int revision,
        byte[] payload, boolean framed, int[] commit) {
        World world = Minecraft.getMinecraft().theWorld;
        if (world == null || world.provider.dimensionId != dimension || !world.blockExists(x, y, z)) return;
        if (!(world.getTileEntity(x, y, z) instanceof DeviceTile tile)) return;
        Surface surface = SURFACES.get(tile);
        if (surface == null || session != surface.session || ProjectorStreams.session(tile) != session) return;
        surface.frame.accept(band, revision, payload, framed, commit, tick);
    }

    @SubscribeEvent
    public void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        tick++;
        World world = Minecraft.getMinecraft().theWorld;
        EMPTY_UNTIL.entrySet()
            .removeIf(
                entry -> tick >= entry.getValue() || entry.getKey()
                    .getWorldObj() != world);
        Iterator<Map.Entry<DeviceTile, Surface>> iterator = SURFACES.entrySet()
            .iterator();
        while (iterator.hasNext()) {
            Map.Entry<DeviceTile, Surface> entry = iterator.next();
            DeviceTile tile = entry.getKey();
            Surface surface = entry.getValue();
            if (world == null || tile.getWorldObj() != world
                || tile.isInvalid()
                || ProjectorStreams.session(tile) != surface.session
                || tick - surface.lastRender > 60) {
                surface.close();
                iterator.remove();
            }
        }
    }

    public static void render(DeviceTile tile, double x, double y, double z, float partialTicks) {
        long session = ProjectorStreams.session(tile);
        if (session == 0) return;
        int orientation = tile.getBlockMetadata();
        ForgeDirection facing = DeviceOrientation.facing("projector", orientation);
        World world = tile.getWorldObj();
        int frontX = tile.xCoord + facing.offsetX;
        int frontY = tile.yCoord + facing.offsetY;
        int frontZ = tile.zCoord + facing.offsetZ;
        if (facing == ForgeDirection.UNKNOWN || world == null
            || !world.blockExists(frontX, frontY, frontZ)
            || world.getBlock(frontX, frontY, frontZ)
                .isOpaqueCube())
            return;

        float lastX = OpenGlHelper.lastBrightnessX;
        float lastY = OpenGlHelper.lastBrightnessY;
        GL11.glPushAttrib(
            GL11.GL_ENABLE_BIT | GL11.GL_LIGHTING_BIT
                | GL11.GL_CURRENT_BIT
                | GL11.GL_TEXTURE_BIT
                | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_POLYGON_BIT
                | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(x + 0.5, y + 0.5, z + 0.5);
            GL11.glRotatef(-DeviceOrientation.rotationY("projector", orientation), 0, 1, 0);
            GL11.glRotatef(-DeviceOrientation.rotationX("projector", orientation), 1, 0, 0);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glDepthMask(false);
            renderLight(session > 0);
            if (session > 0 && !EMPTY_UNTIL.containsKey(tile)) {
                Surface surface = SURFACES.get(tile);
                if (surface == null || session != surface.session) {
                    if (surface != null) surface.close();
                    else if (SURFACES.size() >= 16) return;
                    surface = new Surface(session);
                    SURFACES.put(tile, surface);
                }
                surface.render(tile, orientation);
                // Projectors pointing into the sky must not occupy all 16 display slots.
                if (surface.mesh.faces.isEmpty()) {
                    surface.close();
                    SURFACES.remove(tile);
                    EMPTY_UNTIL.put(tile, tick + SCAN_INTERVAL);
                }
            }
        } finally {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lastX, lastY);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private static void renderLight(boolean powered) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glShadeModel(GL11.GL_SMOOTH);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        if (powered) t.setColorRGBA(235, 248, 255, 190);
        else t.setColorRGBA(255, 46, 46, 218);
        quad(t, -0.25, -0.25, 0.25, 0.25, -ProjectionMesh.LENS);
        t.setColorRGBA(86, 154, 255, 194);
        quad(t, -0.0625, -0.3125, 0.0625, -0.25, -0.455);
        if (powered) {
            beam(t, -0.25, 0.25, 0.25, 0.25, -0.75, 1, 0.75, 1);
            beam(t, -0.25, -0.25, 0.25, -0.25, -0.75, -0.4375, 0.75, -0.4375);
            beam(t, -0.25, -0.25, -0.25, 0.25, -0.75, -0.4375, -0.75, 1);
            beam(t, 0.25, -0.25, 0.25, 0.25, 0.75, -0.4375, 0.75, 1);
        }
        t.draw();
    }

    private static void quad(Tessellator t, double left, double bottom, double right, double top, double z) {
        t.addVertex(left, bottom, z);
        t.addVertex(right, bottom, z);
        t.addVertex(right, top, z);
        t.addVertex(left, top, z);
    }

    private static void beam(Tessellator t, double ax, double ay, double bx, double by, double cx, double cy, double dx,
        double dy) {
        t.setColorRGBA(213, 233, 255, 34);
        t.addVertex(ax, ay, -0.5);
        t.addVertex(bx, by, -0.5);
        t.setColorRGBA(213, 233, 255, 0);
        t.addVertex(dx, dy, -1.5);
        t.addVertex(cx, cy, -1.5);
    }

    private static final class Surface {

        private final long session;
        private final ProjectionFrame frame = new ProjectionFrame();
        private final ProjectionMesh mesh = new ProjectionMesh();
        private int texture;
        private long lastRender;
        private long nextRequest;
        private long nextScan;
        private int orientation = -1;

        private Surface(long session) {
            this.session = session;
        }

        private void render(DeviceTile tile, int metadata) {
            lastRender = tick;
            if (orientation != metadata || tick >= nextScan) {
                orientation = metadata;
                nextScan = tick + SCAN_INTERVAL;
                scan(tile);
            }
            if (mesh.faces.isEmpty()) return;
            if (tick >= nextRequest) {
                int[] seen = frame.acknowledgement(tick);
                ProjectorNetwork.watch(tile, session, seen, true);
                // Older WIP servers ignore the extended watch. New ones keep the first request.
                if (nextRequest != 0 && !frame.framed()) ProjectorNetwork.watch(tile, session, seen);
                nextRequest = tick + 20;
            }
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            if (!upload()) return;
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(-1, -1);
            // Projected light adds to the wall and to other projectors. Black emits no light.
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            Tessellator t = Tessellator.instance;
            t.startDrawingQuads();
            for (ProjectionMesh.Face face : mesh.faces) {
                t.setColorRGBA(255, 255, 255, face.alpha);
                t.addVertexWithUV(face.left, face.bottom, -face.distance, face.u0, face.v1);
                t.addVertexWithUV(face.right, face.bottom, -face.distance, face.u1, face.v1);
                t.addVertexWithUV(face.right, face.top, -face.distance, face.u1, face.v0);
                t.addVertexWithUV(face.left, face.top, -face.distance, face.u0, face.v0);
            }
            t.draw();
        }

        private void scan(DeviceTile tile) {
            World world = tile.getWorldObj();
            mesh.update(orientation, (dx, dy, dz) -> {
                int x = tile.xCoord + dx;
                int y = tile.yCoord + dy;
                int z = tile.zCoord + dz;
                return world.blockExists(x, y, z) && world.getBlock(x, y, z)
                    .isOpaqueCube();
            });
        }

        private boolean upload() {
            if (texture != 0) GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            byte[][] pending = frame.pending;
            int first = 0;
            while (first < pending.length && pending[first] == null) first++;
            if (first == pending.length) return texture != 0;
            GL11.glPushClientAttrib(GL11.GL_CLIENT_PIXEL_STORE_BIT);
            try {
                GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
                GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
                GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
                GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
                GL11.glPixelStorei(GL11.GL_UNPACK_SWAP_BYTES, ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN ? 1 : 0);
                if (texture == 0) {
                    texture = GL11.glGenTextures();
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                    GL11.glTexImage2D(
                        GL11.GL_TEXTURE_2D,
                        0,
                        GL11.GL_RGB8,
                        Framebuffer.WIDTH,
                        Framebuffer.HEIGHT,
                        0,
                        GL11.GL_RGB,
                        GL12.GL_UNSIGNED_SHORT_5_6_5,
                        BLACK);
                }
                for (int i = first; i < pending.length; i++) {
                    if (pending[i] == null) continue;
                    TRANSFER.clear();
                    TRANSFER.put(pending[i]);
                    TRANSFER.flip();
                    GL11.glTexSubImage2D(
                        GL11.GL_TEXTURE_2D,
                        0,
                        0,
                        i * Framebuffer.BAND_HEIGHT,
                        Framebuffer.WIDTH,
                        Framebuffer.BAND_HEIGHT,
                        GL11.GL_RGB,
                        GL12.GL_UNSIGNED_SHORT_5_6_5,
                        TRANSFER);
                    pending[i] = null;
                }
                return true;
            } finally {
                GL11.glPopClientAttrib();
            }
        }

        private void close() {
            if (texture != 0) GL11.glDeleteTextures(texture);
            texture = 0;
        }
    }
}
