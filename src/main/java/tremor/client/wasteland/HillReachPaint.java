package tremor.client.wasteland;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import tremor.Tremor;
import tremor.client.render.DeformationRenderer;
import tremor.core.shape.HillReach;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.WaveHills;

/**
 * The stain of each sleeping hill's reach on the wasteland's ground, and of the spot a woken one strikes, as it strikes
 * ({@link HillReach}; how much of each lies there from {@link WaveHills.Frame#ring} and {@link WaveHills.Frame#spot}):
 * texels of the oil's own texture and of the soaked ground's two, on the top faces of the plain and the faces of its
 * steps, just off them as the belly's stain is drawn ({@link BellyStainPaint}), riding the copies that lift the ground
 * there (the wave's carpet, a hill's foot) and left off where a hill's body stands. What of each face stays the same is
 * worked out once a stain, off the render thread (the spot's, small, at once), and its runs of texels again only when
 * its share has changed. Render thread but for the working out.
 */
public final class HillReachPaint {
    /** The tones' textures: the oil, the soaked ground, the soaked ground drying ({@link HillReach#OIL} and on). */
    private static final ResourceLocation[] TONES = {
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/oil_still"),
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/wasteland_ground_soaked"),
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/wasteland_ground_soaked_dry")};
    /** A stain farther than this from the camera is not drawn (blocks): the hills ahead read from well off. */
    private static final double FAR = 96;
    /** Ground a copy lifts higher than this is a hill's body, its own look: the stain is left off it (blocks). */
    private static final double CLIMB = 0.9;
    /** How far a run lies out of its face (blocks), more far off, as the belly's stain. */
    private static final float LIFT = 0.0015f, LIFT_DISTANCE = 16;
    /** A stain's spreading is drawn in this many steps (its faces' runs worked out again at each). */
    private static final int STEPS = 64;
    /** The ground is looked for this far over and under the plain's top (blocks): its dunes. */
    private static final int UP = 5, DOWN = 3;

    /** A face of the ground a stain lies on: which, how high its top is, the rows it has, its texels, its runs. */
    private static final class Face {
        final int x, y, z, side, topY, v0, v1;
        final float height;
        final byte[] tone = new byte[256];
        final float[] at = new float[256];
        int step = -1;
        final int[][] rects = new int[3][];
        final int[] count = new int[3];

        Face(int x, int y, int z, int side, int topY, float height, int v0, int v1) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            this.topY = topY;
            this.height = height;
            this.v0 = v0;
            this.v1 = v1;
        }
    }

    /** Which stain: a hill's reach (kind 0) or the spot it strikes (1), and its middle. */
    private record Key(int kind, int hill, double cx, double cz) {
    }

    private static final class Stain {
        final ClientLevel level;
        CompletableFuture<List<Face>> working;
        List<Face> faces;
        int seen;

        Stain(ClientLevel level) {
            this.level = level;
        }
    }

    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Map<Key, Stain> STAINS = new HashMap<>();
    private static final int[] rows = new int[16], out = new int[4 * 256];
    private static final float[] shade = new float[6];
    private static int frame;
    private static long logNanos, logMost, logQuads, logFrames;

    private HillReachPaint() {
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        // After the copies are worked out for this frame (DeformationRenderer, registered first): the stain rides them.
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        WaveHills.Frame now = WastelandGround.hillsNow();
        WaveHills placed = WastelandGround.placed();
        if (now == null || placed == null || mc.level == null) {
            STAINS.clear();
            return;
        }
        long began = System.nanoTime();
        frame++;
        TextureAtlas atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite[] sprites = new TextureAtlasSprite[TONES.length];
        for (int t = 0; t < TONES.length; t++) {
            sprites[t] = atlas.getSprite(TONES[t]);
        }
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = mc.level.getShade(d, true);
        }
        Vec3 cam = event.getCamera().getPosition();
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity();
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands (as the belly's stain).
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer to = buffers.getBuffer(RenderType.solid());
        long seed = WastelandGround.state().seed();
        int quads = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < placed.count(); i++) {
            double ring = now.ring(i), spot = now.spot(i);
            if (ring > 0) {
                Stain s = stain(mc.level, new Key(0, i, placed.x(i), placed.z(i)), placed.strikeReach(i),
                        seed ^ i * 0x9E3779B97F4A7C15L, false, pos);
                quads += draw(to, event, s, ring, placed.x(i), placed.z(i), placed.strikeReach(i), cam, sprites, pos);
            }
            if (spot > 0) {
                Stain s = stain(mc.level, new Key(1, i, now.aimX(i), now.aimZ(i)), placed.bite(i),
                        seed ^ i * 0xC2B2AE3D27D4EB4FL, true, pos);
                quads += draw(to, event, s, spot, now.aimX(i), now.aimZ(i), placed.bite(i), cam, sprites, pos);
            }
        }
        // The copies' own depth bias (DeformationRenderer's polygon offset): on a copy far off, the lift alone lost to it.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
        STAINS.values().removeIf(s -> frame - s.seen > 200 || s.level != mc.level);
        long spent = System.nanoTime() - began;
        if (quads > 0) {
            logNanos += spent;
            logMost = Math.max(logMost, spent);
            logQuads += quads;
            if (++logFrames == 300) {
                Tremor.LOGGER.info("Hill reach paint: {} ms a frame on average, {} ms at most, {} quads a frame",
                        String.format(java.util.Locale.ROOT, "%.3f", logNanos / 300e6),
                        String.format(java.util.Locale.ROOT, "%.3f", logMost / 1e6), logQuads / 300);
                logNanos = logMost = logQuads = logFrames = 0;
            }
        }
    }

    /**
     * The stain kept for {@code key}, made when first wanted: its faces found on the ground as it stands, their texels
     * worked out off the render thread ({@code now}: at once, the spot's being small and wanted within the strike).
     * Null until the ground under it is loaded.
     */
    private static Stain stain(ClientLevel level, Key key, double reach, long seed, boolean now,
                               BlockPos.MutableBlockPos pos) {
        Stain s = STAINS.get(key);
        if (s != null) {
            s.seen = frame;
            return s;
        }
        double far = reach + HillReach.EDGE + 1;
        for (int c = 0; c < 4; c++) {
            int x = (int) Math.floor(key.cx + (c % 2 == 0 ? -far : far)), z = (int) Math.floor(key.cz + (c < 2 ? -far : far));
            if (!level.hasChunk(x >> 4, z >> 4)) {
                return null; // looked for again next frame
            }
        }
        List<Face> faces = lay(level, key.cx, key.cz, far, pos);
        s = new Stain(level);
        s.seen = frame;
        if (now) {
            s.faces = work(faces, key.cx, key.cz, reach, seed);
        } else {
            s.working = CompletableFuture.supplyAsync(() -> work(faces, key.cx, key.cz, reach, seed), Util.backgroundExecutor());
        }
        STAINS.put(key, s);
        return s;
    }

    /**
     * The faces of the ground within {@code far} of (cx, cz): the top of each column (a layer's at its height) and the
     * sides down to a lower neighbour (the plain's dunes step by layers), their texels not yet worked out.
     */
    private static List<Face> lay(ClientLevel level, double cx, double cz, double far, BlockPos.MutableBlockPos pos) {
        int r = (int) Math.ceil(far) + 1, bx = (int) Math.floor(cx), bz = (int) Math.floor(cz);
        int y0 = (int) Math.floor(WastelandGround.state().holeY()); // the plain's top
        int span = 2 * r + 1;
        double[] tops = new double[span * span];
        for (int i = 0; i < span; i++) {
            for (int j = 0; j < span; j++) {
                tops[i * span + j] = top(level, bx - r + i, y0, bz - r + j, pos);
            }
        }
        List<Face> faces = new ArrayList<>();
        for (int i = 1; i < span - 1; i++) {
            for (int j = 1; j < span - 1; j++) {
                int x = bx - r + i, z = bz - r + j;
                double top = tops[i * span + j];
                if (Double.isNaN(top) || Math.hypot(x + 0.5 - cx, z + 0.5 - cz) > far) {
                    continue;
                }
                int y = (int) Math.ceil(top) - 1;
                faces.add(new Face(x, y, z, Direction.UP.ordinal(), y, (float) (top - y), 0, 16));
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    double low = tops[(i + d.getStepX()) * span + j + d.getStepZ()];
                    low = Double.isNaN(low) ? top - 1 : low;
                    for (int vy = y; vy >= Math.floor(low) && low < top - 1e-3; vy--) {
                        int v0 = (int) Math.round(Math.max(0, low - vy) * 16), v1 = (int) Math.round(Math.min(1, top - vy) * 16);
                        if (v1 > v0) {
                            faces.add(new Face(x, vy, z, d.ordinal(), y, 1, v0, v1));
                        }
                    }
                }
            }
        }
        return faces;
    }

    /** The faces of {@code laid} the stain lies on, their texels worked out (any thread). */
    private static List<Face> work(List<Face> laid, double cx, double cz, double reach, long seed) {
        List<Face> on = new ArrayList<>();
        for (Face f : laid) {
            if (!HillReach.face(f.x, f.y, f.z, f.side, cx, cz, reach, seed, f.tone, f.at)) {
                continue;
            }
            for (int c = 0; c < 256; c++) {
                if (c >> 4 < f.v0 || c >> 4 >= f.v1) {
                    f.tone[c] = HillReach.NONE; // a side's rows under the neighbour's ground stay bare
                }
            }
            on.add(f);
        }
        return on;
    }

    /** Draws {@code share} of a stain of (cx, cz) out to {@code reach} where it is seen; quads drawn. */
    private static int draw(VertexConsumer to, RenderLevelStageEvent event, Stain s, double share, double cx, double cz,
                            double reach, Vec3 cam, TextureAtlasSprite[] sprites, BlockPos.MutableBlockPos pos) {
        if (s == null || s.faces == null && (s.working == null || (s.faces = s.working.getNow(null)) == null)) {
            return 0; // its ground not loaded, or still being worked out
        }
        double far = reach + HillReach.EDGE + 1;
        double nx = Math.max(0, Math.abs(cam.x - cx) - far), nz = Math.max(0, Math.abs(cam.z - cz) - far);
        if (nx * nx + nz * nz > FAR * FAR || !event.getFrustum().isVisible(new AABB(cx - far, cam.y - 64, cz - far,
                cx + far, cam.y + 64, cz + far))) {
            return 0;
        }
        int step = (int) Math.ceil(Math.min(1, share) * STEPS), quads = 0;
        Matrix4f m = event.getModelViewMatrix();
        for (Face f : s.faces) {
            if (f.step != step) {
                f.step = step;
                for (int t = 0; t < 3; t++) {
                    HillReach.rows(f.tone, f.at, step / (double) STEPS, (byte) t, rows, 0);
                    f.count[t] = SwallowBlots.rects(rows, 0, out);
                    f.rects[t] = java.util.Arrays.copyOf(out, 4 * f.count[t]);
                }
            }
            if (f.count[0] + f.count[1] + f.count[2] == 0) {
                continue;
            }
            DeformationRenderer.Copy copy = DeformationRenderer.copy(f.x, f.topY, f.z);
            if (copy != null && copy.h() > CLIMB) {
                continue; // a hill's body stands here: its own look
            }
            quads += emit(to, m, s.level, f, cam, sprites, copy, pos);
        }
        return quads;
    }

    /**
     * The runs of {@code f} where its block is seen: on its copy if the ground lifts it ({@code copy}; null: on the
     * block), moved and grown as the copy is, in each tone's texture at the texels' own places; quads drawn.
     */
    private static int emit(VertexConsumer to, Matrix4f m, ClientLevel level, Face f, Vec3 cam,
                            TextureAtlasSprite[] sprites, DeformationRenderer.Copy copy, BlockPos.MutableBlockPos pos) {
        int side = f.side;
        Direction d = DIRECTIONS[side];
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        int light = LevelRenderer.getLightColor(level, pos.set(f.x + d.getStepX(), f.y + d.getStepY(), f.z + d.getStepZ()));
        float ox = (float) (f.x - cam.x), oy = (float) (f.y - cam.y), oz = (float) (f.z - cam.z);
        float lift = LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / LIFT_DISTANCE);
        float grown = 1, drop = side == Direction.UP.ordinal() ? 1 - f.height : 0;
        if (copy != null) {
            ox += (float) copy.dx();
            oy += (float) copy.dy();
            oz += (float) copy.dz();
            grown = 1 + 2 * copy.grow();
        }
        // Out past the face's edges as far as it lies off the face, so neighbouring faces meet at their corners.
        float spread = 1 + 2 * lift;
        int g = Math.min(255, Math.round(255 * shade[side]));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        int quads = 0;
        for (int t = 0; t < 3; t++) {
            int[] r = f.rects[t];
            TextureAtlasSprite sprite = sprites[t];
            for (int k = 0; k < f.count[t]; k++) {
                int u0 = r[4 * k], v0 = r[4 * k + 1], u1 = r[4 * k + 2], v1 = r[4 * k + 3];
                for (int j = 0; j < 4; j++) {
                    // Counter-clockwise seen from outside, as the belly's stain.
                    float ca = (j == 1 || j == 2 ? u1 : u0) / 16f, cb = (j >= 2 ? v1 : v0) / 16f;
                    float sa = 0.5f + (ca - 0.5f) * spread, sb = 0.5f + (cb - 0.5f) * spread;
                    float px = 0.5f + (o[0] + a[0] * sa + b[0] * sb - 0.5f) * grown + nx * lift;
                    float py = 0.5f + (o[1] + a[1] * sa + b[1] * sb - drop - 0.5f) * grown + ny * lift;
                    float pz = 0.5f + (o[2] + a[2] * sa + b[2] * sb - 0.5f) * grown + nz * lift;
                    to.addVertex(m, px + ox, py + oy, pz + oz).setColor(colour)
                            .setUv(sprite.getU(ca), sprite.getV(1 - cb)).setOverlay(OverlayTexture.NO_OVERLAY)
                            .setLight(light).setNormal(nx, ny, nz);
                }
                quads++;
            }
        }
        return quads;
    }

    /**
     * The height of the plain's surface at column (x, z), looked for from {@link #UP} over {@code y0} down to
     * {@link #DOWN} under it: the top of the first block with a shape (a layer, the oil's bed, a whole block; not a
     * light), or NaN.
     */
    private static double top(ClientLevel level, int x, int y0, int z, BlockPos.MutableBlockPos pos) {
        for (int y = y0 + UP; y >= y0 - DOWN; y--) {
            BlockState state = level.getBlockState(pos.set(x, y, z));
            var shape = state.isAir() ? null : state.getShape(level, pos);
            if (shape != null && !shape.isEmpty()) {
                return y + shape.max(Direction.Axis.Y);
            }
        }
        return Double.NaN;
    }
}
