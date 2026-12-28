package com.MessTech.common.machine.tardis;

import static blockrenderer6343.integration.nei.GuiMultiblockHandler.MB_PLACE_POS;
import static com.MessTech.common.machine.tardis.TardisBlueprint.CONTROLLER;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.util.ForgeDirection;

import org.joml.Vector3f;

import com.MessTech.client.render.MTTardisRenderer;
import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;

import blockrenderer6343.client.renderer.ImmediateWorldSceneRenderer;
import blockrenderer6343.client.world.TrackedDummyWorld;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import gregtech.api.GregTechAPI;
import it.unimi.dsi.fastutil.longs.LongCollection;

/** NEI-only scene. StructureLib owns the six live tiles, the immutable blueprint supplies every other block. */
@SideOnly(Side.CLIENT)
public final class TardisPreview extends ImmediateWorldSceneRenderer {

    private final TardisBlueprint plan;
    private final PreviewWorld preview;
    private final long[] samples = new long[CONTROLLER];
    private TardisPreviewMesh mesh;
    private TardisPreviewSurface surface;

    public TardisPreview(MTTardisBox box) {
        super(new PreviewWorld());
        plan = box.plan;
        preview = (PreviewWorld) world;
        preview.layout = TardisLayout.at(plan, MB_PLACE_POS.x, MB_PLACE_POS.y, MB_PLACE_POS.z, 0, 1);
    }

    public boolean matches(MTTardisBox box) {
        return plan == box.plan;
    }

    @Override
    public void setRenderAllBlocks() {
        super.setRenderAllBlocks();
        select(-1);
    }

    @Override
    public void setRenderYLayer(int layer) {
        super.setRenderYLayer(layer);
        select(layer);
    }

    private void select(int layer) {
        TardisLayout layout = preview.layout;
        int x = layout.centerX() - plan.radius;
        int z = layout.centerZ() - plan.radius;
        world.getMinPos()
            .set(x, layout.floor(), z);
        world.getMaxPos()
            .set(x + plan.width - 1, layout.floor() + plan.height - 1, z + plan.width - 1);
        if (mesh == null || mesh.layer != layer) {
            mesh = new TardisPreviewMesh(plan, layer);
            surface = null;
        }
        // Let BR's ingredient, hover and search handlers see one real coordinate per material, including buried ones.
        // Its blockMap only contains the six tiles, so the ordinary renderer won't draw duplicate casings.
        for (int id = 1; id < CONTROLLER; id++) {
            if (mesh.counts[id] == 0) continue;
            int p = mesh.samples[id];
            samples[id] = CoordinatePacker.pack(x + (p & 2047), layout.floor() + (p >>> 22), z + (p >> 11 & 2047));
            renderedBlocks.add(samples[id]);
        }
    }

    public void countCasings(List<ItemStack> ingredients) {
        if (mesh == null) return;
        for (int id = 1; id < CONTROLLER; id++) {
            if (mesh.counts[id] == 0 || !renderedBlocks.contains(samples[id])) continue;
            ItemStack casing = TardisMaterial.get(id)
                .stack();
            ingredients.removeIf(casing::isItemEqual);
            casing.stackSize = mesh.counts[id];
            ingredients.add(casing);
        }
    }

    @Override
    public void setCameraLookAt(Vector3f center, double radius, double pitch, double yaw) {
        // BR's default sqrt(width) zoom starts inside a mega structure. Keep the full slider range usable.
        double initial = 3.5 * Math.sqrt(plan.width) * (1 + Math.log10(plan.width)) / 1.5;
        super.setCameraLookAt(center, radius * (1.22 * plan.width / initial), pitch, yaw);
    }

    @Override
    public void renderBlocks(Tessellator tessellator, LongCollection blocks, boolean transparent) {
        if (mesh != null && !blocks.isEmpty()) {
            if (surface == null) surface = new TardisPreviewSurface(mesh);
            surface.draw(preview.layout, samples, blocks, transparent);
        }
        super.renderBlocks(tessellator, blocks, transparent);
        if (!transparent && mesh != null && mesh.layer == -1 && renderTranslucentBlocks.isEmpty()) {
            TardisLayout layout = preview.layout;
            MTTardisRenderer.drawSigns(
                layout.centerX(),
                layout.floor() + plan.eyeY,
                layout.centerZ(),
                ForgeDirection.SOUTH,
                plan.controllerZ == 41);
        }
    }

    @Override
    public MovingObjectPosition rayTrace(Vector3f direction) {
        // BR's regular 100-block picking ray cannot reach the structure from the overview camera.
        Vector3f eye = getEyePos();
        Vec3 start = Vec3.createVectorHelper(eye.x, eye.y, eye.z);
        double length = eye.distance(getLookAt()) + plan.width * 2;
        Vec3 end = start.addVector(direction.x * length, direction.y * length, direction.z * length);
        int x = (int) Math.floor(eye.x), y = (int) Math.floor(eye.y), z = (int) Math.floor(eye.z);
        int sx = direction.x > 0 ? 1 : -1, sy = direction.y > 0 ? 1 : -1, sz = direction.z > 0 ? 1 : -1;
        double dx = Math.abs(1D / direction.x), dy = Math.abs(1D / direction.y), dz = Math.abs(1D / direction.z);
        double tx = boundary(x, eye.x, sx, dx), ty = boundary(y, eye.y, sy, dy), tz = boundary(z, eye.z, sz, dz);
        for (double t = 0; t < length;) {
            if (mesh.layer < 0 || y == preview.layout.floor() + mesh.layer) {
                int id = preview.material(x, y, z);
                if (id != 0
                    && renderedBlocks.contains(id < CONTROLLER ? samples[id] : CoordinatePacker.pack(x, y, z))) {
                    return world.getBlock(x, y, z)
                        .collisionRayTrace(world, x, y, z, start, end);
                }
            }
            if (tx <= ty && tx <= tz) {
                x += sx;
                t = tx;
                tx += dx;
            } else if (ty <= tz) {
                y += sy;
                t = ty;
                ty += dy;
            } else {
                z += sz;
                t = tz;
                tz += dz;
            }
        }
        return null;
    }

    private static double boundary(int cell, float origin, int sign, double step) {
        return Double.isInfinite(step) ? step : Math.abs(cell + (sign > 0 ? 1 : 0) - origin) * step;
    }

    private static final class PreviewWorld extends TrackedDummyWorld {

        static {
            GregTechAPI.addDummyWorld(PreviewWorld.class);
        }

        private TardisLayout layout;

        private int material(int x, int y, int z) {
            if (layout == null) return 0;
            return layout.plan()
                .material(x - layout.centerX(), y - layout.floor(), z - layout.centerZ());
        }

        @Override
        public Block getBlock(int x, int y, int z) {
            int id = material(x, y, z);
            return id > 0 && id < CONTROLLER ? TardisMaterial.get(id)
                .block() : super.getBlock(x, y, z);
        }

        @Override
        public int getBlockMetadata(int x, int y, int z) {
            int id = material(x, y, z);
            return id > 0 && id < CONTROLLER ? TardisMaterial.get(id)
                .meta() : super.getBlockMetadata(x, y, z);
        }
    }
}
