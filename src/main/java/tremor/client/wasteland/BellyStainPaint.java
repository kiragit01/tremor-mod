package tremor.client.wasteland;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import com.mojang.blaze3d.vertex.PoseStack;
import tremor.Tremor;
import tremor.core.shape.SwallowBlots;
import tremor.client.render.DeformationRenderer;
import tremor.core.shape.StainRun;
import tremor.core.shape.SwallowStain;
import tremor.network.TremorBellyStainPayload;

/**
 * The belly's oil on the ground as one continuous stain on the world's pixel grid ({@link SwallowStain}, the same
 * stain as the swallow's bog): every texel of the top faces round its middle, and of the side faces down a step, goes
 * black at its own time, drawn with the oil's own texture as runs of texels just off the real faces; it draws back the
 * way it came. It lies on the ground at its own height (the floor of a pit, a trench or a tunnel the player stands
 * in, not the ground over it), and a wall rising from that ground it climbs only a little way, to a ragged edge
 * ({@link SwallowStain#climbs}). Nothing of the world changes for it. What of each face stays the same is worked out
 * once per stain and kept. Plants standing on it are drawn again over themselves, darkened with it (as the swallow's
 * paint does). Render thread only.
 */
public final class BellyStainPaint {
    private static final ResourceLocation OIL = new ResourceLocation(Tremor.MODID, "block/oil_still");
    /** How far round its middle the stain is looked for (blocks: it reaches 6.3 at most, a tongue), and up and down. */
    private static final int REACH = 7, UP = 3, DOWN = 4;
    /**
     * Ground up to a block over the stain's own is its ground too (a step); higher ground is a wall round it, whose
     * top it leaves alone and whose face it climbs only a little: taken over the top and two blocks down every side,
     * the walls of a pit or a trench the player was held in went black from top to bottom (the frames of the escapes).
     */
    private static final double STEP = 1 + 1e-6;
    /** How far a run lies out of its face (blocks), more far off, as the swallow's paint does. */
    private static final float LIFT = 0.0015f, LIFT_DISTANCE = 16;
    /** How far a plant's dark copy is drawn toward the camera (blocks). */
    private static final double PLANT_PULL = 0.01;
    /** A plant's dark copy comes in as the eye rises this far over the top of its block (blocks). */
    private static final double EYE_CLEAR = 0.5;
    /** Whether a lifted stained top runs off down the sides it bares ({@link StainRun}); a dev switch (probe runoff-off). */
    public static boolean runOff = true;
    /** Whether the stain rides the copies that lift its ground; a dev switch (probe ride-off: the old look, for stills). */
    public static boolean ride = true;

    /** The copy the block at (x, y, z) rides in this frame ({@link DeformationRenderer#copy}), or null. */
    private static DeformationRenderer.Copy copyOf(int x, int y, int z) {
        return ride ? DeformationRenderer.copy(x, y, z) : null;
    }

    /**
     * A stain told, its faces' kept texels (by {@link #key}), whether it has been drawn whole, and the faces being worked
     * out off the render thread before it first is ({@link #ready}), or null.
     */
    private static final class Stain {
        final TremorBellyStainPayload p;
        final ClientLevel level;
        final Long2ObjectOpenHashMap<float[]> faces;
        boolean shown;
        CompletableFuture<Long2ObjectOpenHashMap<float[]>> building;

        Stain(TremorBellyStainPayload p, ClientLevel level, Long2ObjectOpenHashMap<float[]> faces) {
            this.p = p;
            this.level = level;
            this.faces = faces;
        }
    }

    /**
     * Faces a stain may still have to work out the frame it is first drawn; with more (a cache's stain, laid on the
     * shore already spread: some two hundred, 0.1 ms each, six such stains at once a frame of 100 ms) it waits for them
     * to be worked out off the render thread, a few frames.
     */
    private static final int AT_ONCE = 16;

    private static final Map<Integer, Stain> STAINS = new HashMap<>();
    private static final int[] rows = new int[16], rects = new int[4 * 256], topRows = new int[16];
    private static final float[] shade = new float[6];

    private BellyStainPaint() {
    }

    public static void accept(TremorBellyStainPayload payload) {
        Stain old = STAINS.get(payload.id());
        boolean same = old != null && old.p.x() == payload.x() && old.p.z() == payload.z();
        Stain s = new Stain(payload, Minecraft.getInstance().level, same ? old.faces : new Long2ObjectOpenHashMap<>());
        if (same) { // told again (opened, drawing back): drawn on as it was
            s.shown = old.shown;
            s.building = old.building;
        }
        STAINS.put(payload.id(), s);
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        STAINS.clear();
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        // After the hills' copies are worked out for this frame (DeformationRenderer, registered first): the stain
        // rides them where they lift its ground (DeformationRenderer#copy).
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || STAINS.isEmpty() || mc.level == null) {
            return;
        }
        double now = mc.level.getGameTime() + event.getPartialTick();
        STAINS.values().removeIf(s -> s.level != mc.level || s.p.recede() >= 0 && now >= s.p.recede() + s.p.recedeTicks());
        if (STAINS.isEmpty()) {
            return;
        }
        TextureAtlasSprite sprite = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(OIL);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = mc.level.getShade(d, true);
        }
        Vec3 cam = event.getCamera().getPosition();
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.setIdentity();
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands (as the lair's stain: put into the game's
        // own, with Iris among the mods the stain was drawn later in the frame, turned by the camera a second time).
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        for (Stain s : STAINS.values()) {
            double seconds = (now - s.p.start()) / 20.0;
            double share = s.p.recede() < 0 ? 1 : Math.max(0, 1 - (now - s.p.recede()) / Math.max(1, s.p.recedeTicks()));
            if (s.p.hold() > 0) {
                // Held small (the blot under a mob taken): its clock stops, and runs back as it draws back.
                seconds = Math.min(seconds, s.p.hold()) * share;
                share = 1;
            }
            if (seconds > 0 && ready(s, seconds, share, cam, sprite)) {
                draw(out, buffers, event.getPoseStack().last().pose(), mc.level, s, seconds, share, cam, sprite, null);
            }
        }
        // The copies' own depth bias (DeformationRenderer's polygon offset): on a copy far off, the stain's lift alone
        // lost to it.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        for (RenderType layer : RenderType.chunkBufferLayers()) {
            buffers.endBatch(layer); // each layer has a buffer of its own there: a plant's dark copy may be of any
        }
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popPose();
        RenderSystem.applyModelViewMatrix();
    }

    /**
     * Whether the stain can be drawn whole this frame. Once it has been, always (a face it grows onto is worked out as
     * it is drawn); before, only once at most {@link #AT_ONCE} of the faces it would draw now are still to be worked
     * out, the rest being worked out off the render thread first.
     */
    private static boolean ready(Stain s, double seconds, double share, Vec3 cam, TextureAtlasSprite sprite) {
        if (s.shown) {
            return true;
        }
        if (s.building != null) {
            if (!s.building.isDone()) {
                return false;
            }
            s.faces.putAll(s.building.join());
            s.building = null;
        }
        java.util.List<int[]> missing = new java.util.ArrayList<>();
        draw(null, null, null, s.level, s, seconds, share, cam, sprite, missing);
        if (missing.size() <= AT_ONCE) {
            s.shown = true;
            return true;
        }
        double fx = s.p.x(), fz = s.p.z();
        s.building = CompletableFuture.supplyAsync(() -> {
            Long2ObjectOpenHashMap<float[]> worked = new Long2ObjectOpenHashMap<>();
            for (int[] f : missing) {
                worked.put(key(f[0], f[1], f[2], f[3]), SwallowStain.face(f[0], f[1], f[2], f[3], fx, fz));
            }
            return worked;
        }, net.minecraft.Util.backgroundExecutor());
        return false;
    }

    /** A face's key among a stain's kept faces: its voxel and its side. */
    private static long key(int x, int y, int z, int f) {
        return BlockPos.asLong(x, y, z) ^ (long) f << 61;
    }

    /**
     * Draws the stain {@code seconds} into it, {@code share} of it left; or, with {@code missing} given, draws nothing
     * and gathers the faces it would draw whose texels are not worked out yet (voxel and side).
     */
    private static void draw(VertexConsumer out, MultiBufferSource.BufferSource buffers, Matrix4f m, ClientLevel level,
                             Stain s, double seconds, double share,
                             Vec3 cam, TextureAtlasSprite sprite, java.util.List<int[]> missing) {
        double fx = s.p.x(), fz = s.p.z(), ground = s.p.y();
        int bx = net.minecraft.util.Mth.floor(fx), by = net.minecraft.util.Mth.floor(s.p.y() - 1e-3);
        int bz = net.minecraft.util.Mth.floor(fz);
        // Only as far out as it can be black by now (a cache's stain, held small, reaches a few blocks of the seven):
        // the columns farther off, every face of them bare, were looked at every frame for nothing.
        double reachNow = SwallowStain.reach(seconds, share) + 0.1; // a wall's face lies a texel into its own block
        int r = Math.min(REACH, (int) Math.ceil(reachNow) + 2);
        int span = 2 * r + 3;
        double[] surface = new double[span * span];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < span; i++) {
            for (int j = 0; j < span; j++) {
                surface[i * span + j] = surface(level, bx - r - 1 + i, by, bz - r - 1 + j, ground, pos);
            }
        }
        for (int i = 1; i < span - 1; i++) {
            for (int j = 1; j < span - 1; j++) {
                int x = bx - r - 1 + i, z = bz - r - 1 + j;
                double top = surface[i * span + j];
                if (Double.isNaN(top) || top - ground > STEP || Math.hypot(x + 0.5 - fx, z + 0.5 - fz) > REACH
                        || Math.hypot(Math.max(0, Math.max(x - fx, fx - x - 1)), Math.max(0, Math.max(z - fz, fz - z - 1)))
                        > reachNow) {
                    continue; // nothing to lie on, the top of a wall round its ground, or out of its reach
                }
                int y = (int) Math.ceil(top) - 1;
                int covered = face(out, m, level, s, x, y, z, Direction.UP, top - y, 0, 16, seconds, share, cam,
                        sprite, pos, Double.NaN, missing);
                if (covered > 0) {
                    DeformationRenderer.Copy copy = copyOf(x, y, z);
                    if (runOff && copy != null && copy.axis() == Direction.UP && top - y > 1 - 1e-6) {
                        // The top lifted: the oil runs off it down the sides it bares, a few texels, ragged.
                        for (Direction d : Direction.Plane.HORIZONTAL) {
                            if (StainRun.side(topRows, 0, d.ordinal(), x, y, z, copy.h(), rows, 0) > 0) {
                                emit(out, m, level, x, y, z, d, 1, cam, sprite, pos, copy);
                            }
                        }
                    }
                    for (int up = 1; up <= 2; up++) {
                        plant(buffers, m, level, pos.set(x, y + up, z), cam, covered / 256.0, copy);
                    }
                    out = buffers.getBuffer(RenderType.solid()); // a plant's layer may have closed the batch
                }
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    double low = surface[(i + d.getStepX()) * span + j + d.getStepZ()];
                    int nx = x + d.getStepX(), nz = z + d.getStepZ();
                    if (!(low - ground <= STEP) && solid(level, pos.set(nx, (int) Math.floor(top), nz))) {
                        // A wall rising from this ground: up its face from the foot, a little way.
                        for (int vy = (int) Math.floor(top); vy < top + SwallowStain.CREEP_MOST
                                && solid(level, pos.set(nx, vy, nz)); vy++) {
                            int v0 = (int) Math.round(Math.max(0, top - vy) * 16);
                            int v1 = (int) Math.round(Math.min(1, top + SwallowStain.CREEP_MOST - vy) * 16);
                            if (v1 > v0) {
                                face(out, m, level, s, nx, vy, nz, d.getOpposite(), 1, v0, v1, seconds, share, cam,
                                        sprite, pos, top, missing);
                            }
                        }
                        continue;
                    }
                    // The side down to the neighbour's ground: a step, a slope, a layer lower.
                    low = Double.isNaN(low) ? top - 2 : Math.max(top - 2, low);
                    for (int vy = y; vy >= Math.floor(low) && low < top; vy--) {
                        int v0 = (int) Math.round(Math.max(0, low - vy) * 16);
                        int v1 = (int) Math.round(Math.min(1, top - vy) * 16);
                        if (v1 > v0) {
                            face(out, m, level, s, x, vy, z, d, 1, v0, v1, seconds, share, cam, sprite, pos,
                                    Double.NaN, missing);
                        }
                    }
                }
            }
        }
    }

    /**
     * The stained texels of face {@code d} of voxel (x, y, z), rows {@code v0..v1} only; the top face lowered to
     * {@code height} of the block (a layer, the oil's bed). The face of a wall rising from ground at {@code climb}
     * (NaN: not a wall) only as far up as the stain climbs it ({@link SwallowStain#climbs}).
     */
    private static int face(VertexConsumer out, Matrix4f m, ClientLevel level, Stain s, int x, int y, int z,
                             Direction d, double height, int v0, int v1, double seconds, double share, Vec3 cam,
                             TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos, double climb,
                             java.util.List<int[]> missing) {
        int f = d.ordinal();
        long key = key(x, y, z, f);
        float[] kept = s.faces.get(key);
        if (missing != null) {
            if (kept == null) {
                missing.add(new int[]{x, y, z, f});
            }
            return 0; // only gathering what is still to be worked out
        }
        if (kept == null) {
            kept = SwallowStain.face(x, y, z, f, s.p.x(), s.p.z());
            s.faces.put(key, kept);
        }
        int inked = SwallowStain.mask(kept, seconds, share, rows, 0);
        if (inked == 0) {
            return 0;
        }
        for (int r = 0; r < 16; r++) {
            if (r < v0 || r >= v1) {
                rows[r] = 0;
            }
        }
        int[] o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        if (!Double.isNaN(climb)) {
            for (int r = v0; r < v1; r++) {
                double rise = y + (r + 0.5) / 16 - climb; // a wall's rows run up (AXIS_V)
                for (int u = 0; u < 16; u++) {
                    int tx = (int) Math.floor(16 * (x + o[0]) + a[0] * (u + 0.5));
                    int tz = (int) Math.floor(16 * (z + o[2]) + a[2] * (u + 0.5));
                    if ((rows[r] >> u & 1) != 0
                            && !SwallowStain.climbs(tx, tz, rise, kept[5 * (r * 16 + u)], seconds)) {
                        rows[r] &= ~(1 << u);
                    }
                }
            }
        }
        System.arraycopy(rows, 0, topRows, 0, 16); // the ink as it is, for the run-off: emit clears the rows
        emit(out, m, level, x, y, z, d, height, cam, sprite, pos, copyOf(x, y, z));
        return inked;
    }

    /**
     * Draws {@link #rows} on face {@code d} of voxel (x, y, z) (the top lowered to {@code height}) where the block is
     * seen: on its copy if the ground lifts it ({@code copy}; null: on the block), moved and grown as the copy is, so
     * its texels lie on the copy's face as they lay on the block's.
     */
    private static void emit(VertexConsumer out, Matrix4f m, ClientLevel level, int x, int y, int z, Direction d,
                             double height, Vec3 cam, TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos,
                             DeformationRenderer.Copy copy) {
        int f = d.ordinal();
        int[] o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        int light = LevelRenderer.getLightColor(level, pos.set(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ()));
        float ox = (float) (x - cam.x), oy = (float) (y - cam.y), oz = (float) (z - cam.z);
        float lift = LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / LIFT_DISTANCE);
        float s = 1, drop = d == Direction.UP ? (float) (1 - height) : 0;
        if (copy != null) {
            ox += (float) copy.dx();
            oy += (float) copy.dy();
            oz += (float) copy.dz();
            s = 1 + 2 * copy.grow();
        }
        // Out past the face's edges as far as it lies off the face, so that a top and the run-off under it meet at
        // the corner: else the copy's own corner showed between them, a bright one-pixel line round a lifted block.
        float spread = 1 + 2 * lift;
        int g = Math.min(255, Math.round(255 * shade[f]));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        int count = SwallowBlots.rects(rows, 0, rects);
        for (int k = 0; k < count; k++) {
            int u0 = rects[4 * k], r0 = rects[4 * k + 1], u1 = rects[4 * k + 2], r1 = rects[4 * k + 3];
            for (int j = 0; j < 4; j++) {
                // Counter-clockwise seen from outside, as the swallow's paint.
                float ca = (j == 1 || j == 2 ? u1 : u0) / 16f, cb = (j >= 2 ? r1 : r0) / 16f;
                float sa = 0.5f + (ca - 0.5f) * spread, sb = 0.5f + (cb - 0.5f) * spread;
                // Grown about the block's middle as the copy's mesh is (s = 1 on the still block).
                float px = 0.5f + (o[0] + a[0] * sa + b[0] * sb - 0.5f) * s + nx * lift;
                float py = 0.5f + (o[1] + a[1] * sa + b[1] * sb - drop - 0.5f) * s + ny * lift;
                float pz = 0.5f + (o[2] + a[2] * sa + b[2] * sb - 0.5f) * s + nz * lift;
                out.vertex(m, px + ox, py + oy, pz + oz).color(colour)
                        .uv(sprite.getU(ca * 16), sprite.getV((1 - cb) * 16)).overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light).normal(nx, ny, nz).endVertex();
            }
        }
    }

    /**
     * A plant standing on the stain goes black with it, as on the swallow's bog: drawn again over itself, its colour
     * taken down by the share of the face under it that is black ({@code covered}).
     */
    private static void plant(MultiBufferSource.BufferSource buffers, Matrix4f m, ClientLevel level, BlockPos pos,
                              Vec3 cam, double covered, DeformationRenderer.Copy copy) {
        // An eye down among the plants (rising out of the oil at home) sees vanilla's own plants there as whole flat
        // quads for a moment (the same with no stain at all); a dark copy would turn them into black rectangles, so it
        // comes in only as the eye clears the plant's block, over EYE_CLEAR.
        double clear = Math.min(1, (cam.y - pos.getY() - 1) / EYE_CLEAR);
        if (!(clear > 0)) {
            return;
        }
        covered *= clear;
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.isSolidRender(level, pos) || !state.getFluidState().isEmpty()
                || state.getRenderShape() != net.minecraft.world.level.block.RenderShape.MODEL) {
            return;
        }
        com.mojang.blaze3d.vertex.PoseStack pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.mulPoseMatrix(m);
        pose.last().normal().mul(new org.joml.Matrix3f(m)); // 1.21.1's mulPose turns the normals by m (a turn) too
        // Drawn after the plants themselves (the stage), a hair toward the camera so the dark copy wins over them.
        double dx = pos.getX() + 0.5 - cam.x, dy = pos.getY() + 0.5 - cam.y, dz = pos.getZ() + 0.5 - cam.z;
        if (copy != null) { // lifted with the block it stands on, as the copy's own plant is
            dx += copy.dx();
            dy += copy.dy();
            dz += copy.dz();
        }
        double pull = PLANT_PULL / Math.max(1e-3, Math.sqrt(dx * dx + dy * dy + dz * dz));
        pose.translate(dx - 0.5 - dx * pull, dy - 0.5 - dy * pull, dz - 0.5 - dz * pull);
        RenderType type = net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(state);
        VertexConsumer dark = new Dimmed(buffers.getBuffer(type), (float) (1 - covered));
        Minecraft.getInstance().getBlockRenderer().renderBatched(state, pos, level, pose, dark, false,
                net.minecraft.util.RandomSource.create(state.getSeed(pos)),
                net.minecraftforge.client.model.data.ModelData.EMPTY, type);
    }

    /** Passes vertices on with their colour taken down by a factor (a plant going black with the stain). */
    private record Dimmed(VertexConsumer to, float dim) implements VertexConsumer {
        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            to.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            to.color(Math.round(r * dim), Math.round(g * dim), Math.round(b * dim), a);
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            to.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            to.overlayCoords(u, v);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            to.uv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            to.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            to.endVertex();
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            to.defaultColor(Math.round(r * dim), Math.round(g * dim), Math.round(b * dim), a);
        }

        @Override
        public void unsetDefaultColor() {
            to.unsetDefaultColor();
        }
    }

    /**
     * The height of the ground's surface at column (x, z) nearest to {@code near}, from a few blocks above y to a few
     * below: the top of a block that has a shape (a layer, the oil's bed, a full block) with none over it, or NaN. The
     * nearest, not the highest: in a tunnel the floor the stain spreads on, not the ground over its roof.
     */
    private static double surface(ClientLevel level, int x, int y, int z, double near, BlockPos.MutableBlockPos pos) {
        double best = Double.NaN;
        boolean open = Double.isNaN(top(level, x, y + UP + 1, z, pos));
        for (int at = y + UP; at >= y - DOWN; at--) {
            double top = top(level, x, at, z, pos);
            if (open && !Double.isNaN(top) && (Double.isNaN(best) || Math.abs(top - near) < Math.abs(best - near))) {
                best = top;
            }
            open = Double.isNaN(top);
        }
        return best;
    }

    /** The top of the block at (x, at, z) if it has a shape the stain lies on (a layer, the oil's bed, a full block), else NaN. */
    private static double top(ClientLevel level, int x, int at, int z, BlockPos.MutableBlockPos pos) {
        BlockState state = level.getBlockState(pos.set(x, at, z));
        if (state.isAir() || !state.getFluidState().isEmpty() && !state.is(tremor.block.TremorBlocks.OIL_BED.get())) {
            return Double.NaN;
        }
        if (state.is(tremor.block.TremorBlocks.QUICKSAND.get())) {
            return at + 1; // a bog's mud is drawn as the whole block it was, however far it has given way
        }
        // At the height it is seen (as the lair's: mud and soul sand look whole, a single layer of snow is there).
        var shape = state.getCollisionShape(level, pos).isEmpty()
                && !(state.getBlock() instanceof net.minecraft.world.level.block.SnowLayerBlock)
                ? net.minecraft.world.phys.shapes.Shapes.empty() : state.getShape(level, pos);
        if (!shape.isEmpty() && state.isSolidRender(level, pos) || !shape.isEmpty() && shape.max(Direction.Axis.Y) < 1) {
            return at + shape.max(Direction.Axis.Y);
        }
        return Double.NaN;
    }

    /** Whether the block at {@code pos} is whole and opaque: a wall's face the stain may climb. */
    private static boolean solid(ClientLevel level, BlockPos pos) {
        return level.getBlockState(pos).isSolidRender(level, pos);
    }
}
