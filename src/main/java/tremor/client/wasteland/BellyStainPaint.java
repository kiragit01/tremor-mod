package tremor.client.wasteland;

import java.util.HashMap;
import java.util.Map;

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
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import tremor.Tremor;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.SwallowStain;
import tremor.network.TremorBellyStainPayload;

/**
 * The belly's oil on the ground as one continuous stain on the world's pixel grid ({@link SwallowStain}, the same
 * stain as the swallow's bog): every texel of the top faces round its middle, and of the side faces down a step, goes
 * black at its own time, drawn with the oil's own texture as runs of texels just off the real faces; it draws back the
 * way it came. Nothing of the world changes for it. What of each face stays the same is worked out once per stain and
 * kept. Plants standing on it are drawn again over themselves, darkened with it (as the swallow's paint does). Render
 * thread only.
 */
public final class BellyStainPaint {
    private static final ResourceLocation OIL = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/oil_still");
    /** How far round its middle the stain is looked for (blocks: it reaches 6.3 at most, a tongue), and up and down. */
    private static final int REACH = 7, UP = 3, DOWN = 4;
    /** How far a run lies out of its face (blocks), more far off, as the swallow's paint does. */
    private static final float LIFT = 0.0015f, LIFT_DISTANCE = 16;
    /** How far a plant's dark copy is drawn toward the camera (blocks). */
    private static final double PLANT_PULL = 0.01;
    /** A plant's dark copy comes in as the eye rises this far over the top of its block (blocks). */
    private static final double EYE_CLEAR = 0.5;

    private record Stain(TremorBellyStainPayload p, ClientLevel level, Long2ObjectOpenHashMap<float[]> faces) {
    }

    private static final Map<Integer, Stain> STAINS = new HashMap<>();
    private static final int[] rows = new int[16], rects = new int[4 * 256];
    private static final float[] shade = new float[6];

    private BellyStainPaint() {
    }

    public static void accept(TremorBellyStainPayload payload) {
        Stain old = STAINS.get(payload.id());
        boolean same = old != null && old.p.x() == payload.x() && old.p.z() == payload.z();
        STAINS.put(payload.id(), new Stain(payload, Minecraft.getInstance().level,
                same ? old.faces : new Long2ObjectOpenHashMap<>()));
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        STAINS.clear();
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS || STAINS.isEmpty() || mc.level == null) {
            return;
        }
        double now = mc.level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        STAINS.values().removeIf(s -> s.level != mc.level || s.p.recede() >= 0 && now >= s.p.recede() + s.p.recedeTicks());
        if (STAINS.isEmpty()) {
            return;
        }
        TextureAtlasSprite sprite = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(OIL);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = mc.level.getShade(d, true);
        }
        Vec3 cam = event.getCamera().getPosition();
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity();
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
            if (seconds > 0) {
                draw(out, buffers, event.getModelViewMatrix(), mc.level, s, seconds, share, cam, sprite);
            }
        }
        for (RenderType layer : RenderType.chunkBufferLayers()) {
            buffers.endBatch(layer); // each layer has a buffer of its own there: a plant's dark copy may be of any
        }
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }

    private static void draw(VertexConsumer out, MultiBufferSource.BufferSource buffers, Matrix4f m, ClientLevel level,
                             Stain s, double seconds, double share,
                             Vec3 cam, TextureAtlasSprite sprite) {
        double fx = s.p.x(), fz = s.p.z();
        int bx = net.minecraft.util.Mth.floor(fx), by = net.minecraft.util.Mth.floor(s.p.y() - 1e-3);
        int bz = net.minecraft.util.Mth.floor(fz);
        int span = 2 * REACH + 3;
        double[] surface = new double[span * span];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < span; i++) {
            for (int j = 0; j < span; j++) {
                surface[i * span + j] = surface(level, bx - REACH - 1 + i, by, bz - REACH - 1 + j, pos);
            }
        }
        for (int i = 1; i < span - 1; i++) {
            for (int j = 1; j < span - 1; j++) {
                int x = bx - REACH - 1 + i, z = bz - REACH - 1 + j;
                double top = surface[i * span + j];
                if (Double.isNaN(top) || Math.hypot(x + 0.5 - fx, z + 0.5 - fz) > REACH) {
                    continue;
                }
                int y = (int) Math.ceil(top) - 1;
                int covered = face(out, m, level, s, x, y, z, Direction.UP, top - y, 0, 16, seconds, share, cam,
                        sprite, pos);
                if (covered > 0) {
                    for (int up = 1; up <= 2; up++) {
                        plant(buffers, m, level, pos.set(x, y + up, z), cam, covered / 256.0);
                    }
                    out = buffers.getBuffer(RenderType.solid()); // a plant's layer may have closed the batch
                }
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    // The side down to the neighbour's ground: a step, a slope, a layer lower.
                    double low = surface[(i + d.getStepX()) * span + j + d.getStepZ()];
                    low = Double.isNaN(low) ? top - 2 : Math.max(top - 2, low);
                    for (int vy = y; vy >= Math.floor(low) && low < top; vy--) {
                        int v0 = (int) Math.round(Math.max(0, low - vy) * 16);
                        int v1 = (int) Math.round(Math.min(1, top - vy) * 16);
                        if (v1 > v0) {
                            face(out, m, level, s, x, vy, z, d, 1, v0, v1, seconds, share, cam, sprite, pos);
                        }
                    }
                }
            }
        }
    }

    /**
     * The stained texels of face {@code d} of voxel (x, y, z), rows {@code v0..v1} only; the top face lowered to
     * {@code height} of the block (a layer, the oil's bed).
     */
    private static int face(VertexConsumer out, Matrix4f m, ClientLevel level, Stain s, int x, int y, int z,
                             Direction d, double height, int v0, int v1, double seconds, double share, Vec3 cam,
                             TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos) {
        int f = d.ordinal();
        long key = BlockPos.asLong(x, y, z) ^ (long) f << 61;
        float[] kept = s.faces.get(key);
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
        int light = LevelRenderer.getLightColor(level, pos.set(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ()));
        float ox = (float) (x - cam.x), oy = (float) (y - cam.y - (d == Direction.UP ? 1 - height : 0)),
                oz = (float) (z - cam.z);
        float lift = LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / LIFT_DISTANCE);
        int g = Math.min(255, Math.round(255 * shade[f]));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        int[] o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        int count = SwallowBlots.rects(rows, 0, rects);
        for (int k = 0; k < count; k++) {
            int u0 = rects[4 * k], r0 = rects[4 * k + 1], u1 = rects[4 * k + 2], r1 = rects[4 * k + 3];
            for (int j = 0; j < 4; j++) {
                // Counter-clockwise seen from outside, as the swallow's paint.
                float ca = (j == 1 || j == 2 ? u1 : u0) / 16f, cb = (j >= 2 ? r1 : r0) / 16f;
                float px = o[0] + a[0] * ca + b[0] * cb + nx * lift, py = o[1] + a[1] * ca + b[1] * cb + ny * lift;
                float pz = o[2] + a[2] * ca + b[2] * cb + nz * lift;
                out.addVertex(m, px + ox, py + oy, pz + oz).setColor(colour)
                        .setUv(sprite.getU(ca), sprite.getV(1 - cb)).setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(light).setNormal(nx, ny, nz);
            }
        }
        return inked;
    }

    /**
     * A plant standing on the stain goes black with it, as on the swallow's bog: drawn again over itself, its colour
     * taken down by the share of the face under it that is black ({@code covered}).
     */
    private static void plant(MultiBufferSource.BufferSource buffers, Matrix4f m, ClientLevel level, BlockPos pos,
                              Vec3 cam, double covered) {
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
        pose.mulPose(m);
        // Drawn after the plants themselves (the stage), a hair toward the camera so the dark copy wins over them.
        double dx = pos.getX() + 0.5 - cam.x, dy = pos.getY() + 0.5 - cam.y, dz = pos.getZ() + 0.5 - cam.z;
        double pull = PLANT_PULL / Math.max(1e-3, Math.sqrt(dx * dx + dy * dy + dz * dz));
        pose.translate(pos.getX() - cam.x - dx * pull, pos.getY() - cam.y - dy * pull, pos.getZ() - cam.z - dz * pull);
        RenderType type = net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(state);
        VertexConsumer dark = new Dimmed(buffers.getBuffer(type), (float) (1 - covered));
        Minecraft.getInstance().getBlockRenderer().renderBatched(state, pos, level, pose, dark, false,
                net.minecraft.util.RandomSource.create(state.getSeed(pos)),
                net.neoforged.neoforge.client.model.data.ModelData.EMPTY, type);
    }

    /** Passes vertices on with their colour taken down by a factor (a plant going black with the stain). */
    private record Dimmed(VertexConsumer to, float dim) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(Math.round(r * dim), Math.round(g * dim), Math.round(b * dim), a);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }

    /**
     * The height of the ground's surface at column (x, z) near y: the top of the first block from a few above down
     * to a few below that has a shape (a layer, the oil's bed, a full block), or NaN.
     */
    private static double surface(ClientLevel level, int x, int y, int z, BlockPos.MutableBlockPos pos) {
        for (int at = y + UP; at >= y - DOWN; at--) {
            BlockState state = level.getBlockState(pos.set(x, at, z));
            if (state.isAir() || !state.getFluidState().isEmpty() && !state.is(tremor.block.TremorBlocks.OIL_BED.get())) {
                continue;
            }
            if (state.is(tremor.block.TremorBlocks.QUICKSAND.get())) {
                return at + 1; // a bog's mud is drawn as the whole block it was, however far it has given way
            }
            var shape = state.getCollisionShape(level, pos);
            if (!shape.isEmpty() && state.isSolidRender(level, pos) || !shape.isEmpty() && shape.max(Direction.Axis.Y) < 1) {
                return at + shape.max(Direction.Axis.Y);
            }
        }
        return Double.NaN;
    }
}
