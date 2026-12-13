package tremor.client.awakening;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import com.mojang.blaze3d.vertex.PoseStack;
import tremor.Tremor;
import tremor.client.render.DeformationRenderer;
import tremor.client.render.OilRide;
import tremor.client.wasteland.BellyStainPaint;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.SwallowRing;
import tremor.network.TremorSwallowRingPayload;

/**
 * Draws the edge of a grown tremor's swallow ({@link SwallowRing}): the band of its oil on the top faces of the ground
 * just inside the edge of the mud, as runs of texels just off the faces, in the oil's own texture (as the belly's stain
 * and the lair's oil). Nothing of the world changes for it. The texels' times are worked out once off the render
 * thread as the ring is told (it is drawn from the frame they are ready), the ground's height of each column once as it
 * is first drawn. Render thread, but for the times.
 */
public final class SwallowRingPaint {
    private static final ResourceLocation OIL = new ResourceLocation(Tremor.MODID, "block/oil_still");
    /** How far a run lies out of its face (blocks), more far off, as the belly's stain. */
    private static final float LIFT = 0.0015f, LIFT_DISTANCE = 16;
    /** It draws back over this long (game ticks). */
    private static final int RECEDE_TICKS = 20;
    private static final int UP = Direction.UP.ordinal();

    /** A ring told: the times of the texels of each column of its band (by column), and each column's ground. */
    private static final class Ring {
        final TremorSwallowRingPayload p;
        final ClientLevel level;
        final CompletableFuture<Long2ObjectOpenHashMap<float[]>> times;
        final Long2DoubleOpenHashMap tops;

        Ring(TremorSwallowRingPayload p, ClientLevel level, CompletableFuture<Long2ObjectOpenHashMap<float[]>> times,
             Long2DoubleOpenHashMap tops) {
            this.p = p;
            this.level = level;
            this.times = times;
            this.tops = tops;
        }
    }

    private static final Map<Integer, Ring> RINGS = new HashMap<>();
    private static final int[] rows = new int[16], rects = new int[4 * 256];

    private SwallowRingPaint() {
    }

    public static void accept(TremorSwallowRingPayload payload) {
        Ring old = RINGS.get(payload.id());
        if (old != null) { // told again (drawing back): drawn on as it was
            RINGS.put(payload.id(), new Ring(payload, old.level, old.times, old.tops));
            return;
        }
        double cx = payload.x(), cz = payload.z(), edge = payload.edge();
        CompletableFuture<Long2ObjectOpenHashMap<float[]>> times = CompletableFuture.supplyAsync(() -> {
            Long2ObjectOpenHashMap<float[]> columns = new Long2ObjectOpenHashMap<>();
            int r = (int) Math.ceil(edge + SwallowRing.OUT_MOST) + 1;
            for (int x = Mth.floor(cx) - r; x <= Mth.floor(cx) + r; x++) {
                for (int z = Mth.floor(cz) - r; z <= Mth.floor(cz) + r; z++) {
                    // The nearest and the farthest point of the column from the middle: only those the band can touch.
                    double near = Math.hypot(Math.max(0, Math.max(x - cx, cx - x - 1)),
                            Math.max(0, Math.max(z - cz, cz - z - 1)));
                    double far = Math.hypot(Math.max(Math.abs(x - cx), Math.abs(x + 1 - cx)),
                            Math.max(Math.abs(z - cz), Math.abs(z + 1 - cz)));
                    if (near > edge + SwallowRing.OUT_MOST || far < edge - SwallowRing.IN_MOST) {
                        continue;
                    }
                    float[] column = new float[256];
                    boolean any = false;
                    for (int row = 0; row < 16; row++) { // the top face: rows along x, u along z (SwallowBlots)
                        for (int u = 0; u < 16; u++) {
                            double t = SwallowRing.time(16 * x + row, 16 * z + u, cx, cz, edge);
                            column[row * 16 + u] = (float) t;
                            any |= !Double.isInfinite(t);
                        }
                    }
                    if (any) {
                        columns.put(BlockPos.asLong(x, 0, z), column);
                    }
                }
            }
            return columns;
        }, net.minecraft.Util.backgroundExecutor());
        RINGS.put(payload.id(), new Ring(payload, Minecraft.getInstance().level, times, new Long2DoubleOpenHashMap()));
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        RINGS.clear();
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || RINGS.isEmpty() || mc.level == null) {
            return;
        }
        double now = mc.level.getGameTime() + event.getPartialTick();
        RINGS.values().removeIf(r -> r.level != mc.level || r.p.recede() >= 0 && now >= r.p.recede() + RECEDE_TICKS);
        if (RINGS.isEmpty()) {
            return;
        }
        TextureAtlasSprite sprite = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(OIL);
        int g = Math.min(255, Math.round(255 * mc.level.getShade(Direction.UP, true)));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        Vec3 cam = event.getCamera().getPosition();
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.setIdentity();
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands (as the belly's stain).
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        Matrix4f m = event.getPoseStack().last().pose(); // 1.20.1: the camera's rotation is in the event's pose
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Ring ring : RINGS.values()) {
            double seconds = (now - ring.p.start()) / 20.0;
            double share = ring.p.recede() < 0 ? 1 : Math.max(0, 1 - (now - ring.p.recede()) / RECEDE_TICKS);
            if (seconds <= 0 || !ring.times.isDone()) {
                continue;
            }
            int by = Mth.floor(ring.p.y() - 1e-3);
            for (Long2ObjectOpenHashMap.Entry<float[]> e : ring.times.join().long2ObjectEntrySet()) {
                long key = e.getLongKey();
                int x = BlockPos.getX(key), z = BlockPos.getZ(key);
                if (!ring.tops.containsKey(key)) {
                    ring.tops.put(key, BellyStainPaint.surface(ring.level, x, by, z, ring.p.y(), pos));
                }
                double top = ring.tops.get(key);
                float[] times = e.getValue();
                int inked = 0;
                for (int row = 0; row < 16; row++) {
                    int bits = 0;
                    for (int u = 0; u < 16; u++) {
                        if (SwallowRing.inked(times[row * 16 + u], seconds, share)) {
                            bits |= 1 << u;
                        }
                    }
                    rows[row] = bits;
                    inked |= bits;
                }
                if (inked != 0 && !Double.isNaN(top)) {
                    emit(out, m, ring.level, x, (int) Math.ceil(top) - 1, z, top, cam, sprite, colour, pos);
                }
            }
        }
        // The copies' own depth bias, as the belly's stain draws it.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popPose();
        RenderSystem.applyModelViewMatrix();
    }

    /**
     * Draws {@link #rows} on the top face of voxel (x, y, z), lowered to {@code top} (a layer), where the block is seen:
     * on its copy if a hill lifts it, with the runs down the sides the copy bares ({@link OilRide}). Clears the rows.
     */
    private static void emit(VertexConsumer out, Matrix4f m, ClientLevel level, int x, int y, int z, double top,
                             Vec3 cam, TextureAtlasSprite sprite, int colour, BlockPos.MutableBlockPos pos) {
        int[] o = SwallowBlots.ORIGIN[UP], a = SwallowBlots.AXIS_U[UP], b = SwallowBlots.AXIS_V[UP];
        int light = LevelRenderer.getLightColor(level, pos.set(x, y + 1, z));
        float ox = (float) (x - cam.x), oy = (float) (y - cam.y), oz = (float) (z - cam.z);
        float lift = LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / LIFT_DISTANCE);
        float drop = (float) (y + 1 - top), grown = 1;
        DeformationRenderer.Copy copy = OilRide.copy(x, y, z);
        if (copy != null) {
            if (drop < 1e-6) {
                OilRide.runs(out, m, rows, 0, x, y, z, UP, copy, ox, oy, oz, lift, 255, sprite, light);
            }
            ox += (float) copy.dx();
            oy += (float) copy.dy();
            oz += (float) copy.dz();
            grown = OilRide.grown(copy);
        }
        // Out past the face's edges as far as it lies off the face, so the top and the runs under it meet at the corner.
        float spread = 1 + 2 * lift;
        int count = SwallowBlots.rects(rows, 0, rects);
        for (int k = 0; k < count; k++) {
            int u0 = rects[4 * k], r0 = rects[4 * k + 1], u1 = rects[4 * k + 2], r1 = rects[4 * k + 3];
            for (int j = 0; j < 4; j++) {
                // Counter-clockwise seen from above, as the belly's stain; grown about the block's middle as a copy is.
                float ca = (j == 1 || j == 2 ? u1 : u0) / 16f, cb = (j >= 2 ? r1 : r0) / 16f;
                float sa = copy == null ? ca : 0.5f + (ca - 0.5f) * spread, sb = copy == null ? cb : 0.5f + (cb - 0.5f) * spread;
                float px = 0.5f + (o[0] + a[0] * sa + b[0] * sb - 0.5f) * grown;
                float py = 0.5f + (o[1] + a[1] * sa + b[1] * sb - drop - 0.5f) * grown + lift;
                float pz = 0.5f + (o[2] + a[2] * sa + b[2] * sb - 0.5f) * grown;
                out.vertex(m, px + ox, py + oy, pz + oz).color(colour)
                        .uv(sprite.getU(ca * 16), sprite.getV((1 - cb) * 16)).overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light).normal(0, 1, 0).endVertex();
            }
        }
    }
}
