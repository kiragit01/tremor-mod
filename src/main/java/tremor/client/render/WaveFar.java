package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import tremor.client.wasteland.WastelandGround;
import tremor.core.shape.FrontField;
import tremor.wasteland.WastelandScene;

/**
 * The wasteland's wave beyond the terrain the client has loaded (the owner, 2026-12-19: «я попробовал поиграть с
 * меньшей прорисовкой чанков, и понял что в пустоши эта лавина вообще нормально не рисуется и не понятно от чего
 * убегать пока она совсем близко не подойдет»). The wave is drawn by lifting copies of the ground's own blocks, so only
 * as far as the ground is loaded: at a short render distance it rose out of the plain some 80 blocks off. There the
 * copies stand whole up to their edge ({@link WastelandGround#farFrom}) and from it out to as far as the wave is drawn
 * with the terrain loaded, this draws it: the plain's own ground blocks, pink and pale where the plain is (its patches
 * and its relief are fixed, {@link WastelandScene}), stacked as high as the wave lifts each column, whole blocks gliding
 * up and down with it as the copies do, in full daylight; in the wave's chaos look (its own) each block the one the
 * copy there would show ({@link DeformationRenderer#chaosBlock}). Only the faces that show: the top, and the sides over a lower
 * neighbour, toward the camera. Nothing with the terrain loaded as far as the wave goes.
 */
public final class WaveFar {
    /** The columns are looked at in tiles this wide (blocks): a tile the wave cannot lift is passed at once. */
    static final int TILE = 16;
    /** A column lifted less than this (blocks) is not drawn: the plain beyond the terrain is not there either. */
    static final double LEAST = 0.05;
    /**
     * The wave's height is worked out every this many blocks and eased between (bilinear): some 0.25 microseconds a
     * column, and with every column's own (and the plain's noise worked out each frame, and the blocks inside the wall
     * gone through) it cost some 6 ms a frame at 8 chunks; out here a head is a dozen blocks across. Now some 2.7 ms
     * with the wave in full view (the copies draw the same wave at 32 chunks for some 7.5 ms).
     */
    static final int SAMPLE = 2;
    static final int SAMPLES = (TILE + 4) / SAMPLE + 1;
    /** The plain at each column met (its relief in eighths, and 256 if pale): fixed, so worked out once. */
    private static final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap PLAIN = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private static VertexList pink, pale;
    private static net.minecraft.client.multiplayer.ClientLevel bakedFor;
    private static final Matrix4f clip = new Matrix4f();
    private static final FrustumIntersection view = new FrustumIntersection();

    private WaveFar() {
    }

    /**
     * Lets go of the level its blocks were baked for and of the plain met, as the copies' renderer lets go of its own
     * ({@link DeformationRenderer#reset}, {@link DeformationRenderer#invalidate}): a level left or a logout (the
     * wasteland's whole client level was kept until the wave was next drawn from afar), and a change of resource packs
     * or of the faces' shading (a shader pack on or off), after which its blocks are baked anew as the copies are.
     */
    static void reset() {
        bakedFor = null;
        pink = pale = null;
        PLAIN.clear();
        PLAIN.trim();
        Lattice.at = new double[0];
        Lattice.wave = null;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES && WastelandGround.far() != null) {
            // On 1.20.1 the camera's turn is in the event's pose stack.
            DeformationRenderer.withCamera(event, WaveFar::render);
        }
    }

    private static void render(RenderLevelStageEvent event) {
        FrontField far = WastelandGround.far();
        Minecraft mc = Minecraft.getInstance();
        if (far == null || mc.level == null || mc.player == null) {
            return;
        }
        if (bakedFor != mc.level || pink == null) {
            bakedFor = mc.level;
            PLAIN.clear();
            pink = DeformationRenderer.bakeSolid(mc.level, tremor.block.TremorBlocks.WASTELAND_GROUND.get().defaultBlockState());
            pale = DeformationRenderer.bakeSolid(mc.level, tremor.block.TremorBlocks.WASTELAND_GROUND_PALE.get().defaultBlockState());
        }
        Vec3 cam = event.getCamera().getPosition();
        Vec3 me = mc.player.getPosition(event.getPartialTick());
        view.set(clip.set(event.getProjectionMatrix()).mul(event.getPoseStack().last().pose()));
        double from = WastelandGround.farFrom(), to = far.viewFar();
        double high = WastelandScene.TOP + 1 + far.maxHeight() + 4;
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        int x0 = (int) Math.floor((me.x - to) / TILE) * TILE, z0 = (int) Math.floor((me.z - to) / TILE) * TILE;
        Lattice.ready((x, z) -> far.at(x, WastelandScene.TOP, z), x0, z0,
                Math.max((int) Math.ceil((me.x + to - x0) / TILE), (int) Math.ceil((me.z + to - z0) / TILE)));
        // Whether the wave is drawn in its chaos look: the same for every column this frame.
        boolean chaos = DeformationRenderer.chaosBlock(0, 0, 0, 1) != null;
        double[] top = new double[(TILE + 2) * (TILE + 2)], sampled = new double[SAMPLES * SAMPLES];
        int[] plains = new int[top.length];
        for (int tx = x0; tx < me.x + to; tx += TILE) {
            for (int tz = z0; tz < me.z + to; tz += TILE) {
                // The tile's nearest and farthest from the player: wholly within the copies' reach or past the wave's.
                double nx = Math.max(tx, Math.min(me.x, tx + TILE)) - me.x, nz = Math.max(tz, Math.min(me.z, tz + TILE)) - me.z;
                double fx = Math.max(Math.abs(tx - me.x), Math.abs(tx + TILE - me.x));
                double fz = Math.max(Math.abs(tz - me.z), Math.abs(tz + TILE - me.z));
                if (nx * nx + nz * nz >= to * to || fx * fx + fz * fz < from * from
                        || !far.mayRaise(tx, tz, tx + TILE, tz + TILE)
                        || !view.testAab((float) (tx - cam.x), (float) (WastelandScene.TOP - cam.y), (float) (tz - cam.z),
                        (float) (tx + TILE - cam.x), (float) (high - cam.y), (float) (tz + TILE - cam.z))) {
                    continue;
                }
                tile(out, far, tx, tz, top, plains, sampled, me, cam, from, to, chaos);
            }
        }
        buffers.endBatch(RenderType.solid());
    }

    /**
     * The columns of one tile: where each one's top stands, with a ring of neighbours round it, and the plain under it
     * ({@code plains}), then their faces.
     */
    private static void tile(VertexConsumer out, FrontField far, int tx, int tz, double[] top, int[] plains,
                             double[] sampled, Vec3 me, Vec3 cam, double from, double to, boolean chaos) {
        Lattice.sample(tx, tz, sampled);
        int sx = tx - 2, sz = tz - 2;
        int side = TILE + 2;
        for (int i = 0; i < side; i++) {
            for (int k = 0; k < side; k++) {
                int x = tx + i - 1, z = tz + k - 1;
                double fa = (x + 0.5 - sx) / SAMPLE, fb = (z + 0.5 - sz) / SAMPLE;
                int a = (int) fa, b = (int) fb;
                double u = fa - a, v = fb - b;
                double h = (sampled[a * SAMPLES + b] * (1 - v) + sampled[a * SAMPLES + b + 1] * v) * (1 - u)
                        + (sampled[(a + 1) * SAMPLES + b] * (1 - v) + sampled[(a + 1) * SAMPLES + b + 1] * v) * u;
                if (h < LEAST) {
                    top[i * side + k] = Double.NaN;
                } else {
                    int p = plain(x, z);
                    plains[i * side + k] = p;
                    top[i * side + k] = ground(p) + h;
                }
            }
        }
        // A sleeping hill changes the chaos look's pace only where it may stand (FrontField#churn): 1 elsewhere.
        boolean hills = chaos && far.hills() != null && far.hills().mayRaise(tx, tz, tx + TILE, tz + TILE);
        for (int i = 1; i <= TILE; i++) {
            for (int k = 1; k <= TILE; k++) {
                double t = top[i * side + k];
                int x = tx + i - 1, z = tz + k - 1;
                double dx = x + 0.5 - me.x, dz = z + 0.5 - me.z, d2 = dx * dx + dz * dz;
                if (Double.isNaN(t) || d2 < from * from || d2 >= to * to) {
                    continue;
                }
                column(out, far, x, z, t, plains[i * side + k], top[(i - 1) * side + k], top[(i + 1) * side + k],
                        top[i * side + k - 1], top[i * side + k + 1], cam, chaos, hills);
            }
        }
    }

    /**
     * The wave this frame on the lattice of every {@link #SAMPLE} blocks, shared by the tiles: a tile's samples reach two
     * blocks into its neighbours', and nearly half of them were worked out again for each.
     */
    static final class Lattice {
        /** From ({@link #x}, {@link #z}) in rows of {@link #side}, NaN until worked out this frame. */
        static double[] at = new double[0];
        private static int x, z, side;
        /** The wave's height at a column this frame. */
        static java.util.function.DoubleBinaryOperator wave;

        private Lattice() {
        }

        /** Readies it for the {@code wave} and {@code tiles} tiles either way from {@code (x0, z0)}, nothing worked out. */
        static void ready(java.util.function.DoubleBinaryOperator wave, int x0, int z0, int tiles) {
            Lattice.wave = wave;
            // From two blocks before the first tile to two past the last.
            x = x0 - 2;
            z = z0 - 2;
            side = (tiles - 1) * (TILE / SAMPLE) + SAMPLES;
            int cells = side * side;
            if (at.length < cells) {
                at = new double[cells];
            }
            java.util.Arrays.fill(at, 0, cells, Double.NaN);
        }

        /**
         * The wave every {@link #SAMPLE} blocks from two blocks before the tile at {@code (tx, tz)} to two past it, into
         * {@code sampled}: each point worked out the first time a tile asks for it this frame.
         */
        static void sample(int tx, int tz, double[] sampled) {
            int sx = tx - 2, sz = tz - 2, la = (sx - x) / SAMPLE, lb = (sz - z) / SAMPLE;
            for (int a = 0; a < SAMPLES; a++) {
                for (int b = 0; b < SAMPLES; b++) {
                    int i = (la + a) * side + lb + b;
                    double h = at[i];
                    if (Double.isNaN(h)) {
                        h = at[i] = wave.applyAsDouble(sx + a * SAMPLE, sz + b * SAMPLE);
                    }
                    sampled[a * SAMPLES + b] = h;
                }
            }
        }
    }

    /** The plain's packed ({@link #PLAIN}) at a column. */
    private static int plain(int x, int z) {
        long key = (long) x << 32 | (z & 0xFFFFFFFFL);
        int p = PLAIN.getOrDefault(key, -1);
        if (p < 0) {
            p = WastelandScene.relief(x, z) | (WastelandScene.pale(x, z) ? 256 : 0);
            PLAIN.put(key, p);
        }
        return p;
    }

    /** Where the plain's ground stands at a column whose plain is {@code p} ({@link #plain}): its relief over the top. */
    private static double ground(int p) {
        return WastelandScene.TOP + 1 + (p & 255) / 8.0;
    }

    /**
     * One column: whole blocks from its top down to where its sides stop showing (the lowest neighbour on the camera's
     * side, or the plain), each showing its top if it is the topmost and the camera is above it, and each side toward
     * the camera where the neighbour that way stands lower than the block's top.
     */
    private static void column(VertexConsumer out, FrontField far, int x, int z, double t, int plain, double west,
                               double east, double north, double south, Vec3 cam, boolean chaos, boolean hills) {
        VertexList ground = (plain & 256) != 0 ? pale : pink;
        double base = ground(plain), churn = hills ? far.churn(x + 0.5, z + 0.5) : 1;
        // Below the lowest neighbour the camera can see past, every side is covered.
        double shows = Double.POSITIVE_INFINITY;
        shows = Math.min(shows, cam.z < z ? low(north, base) : shows);
        shows = Math.min(shows, cam.z > z + 1 ? low(south, base) : shows);
        shows = Math.min(shows, cam.x < x ? low(west, base) : shows);
        shows = Math.min(shows, cam.x > x + 1 ? low(east, base) : shows);
        double floor = Math.max(base, Math.min(shows, t - 1));
        float bx = (float) (x - cam.x), bz = (float) (z - cam.z);
        int k = 0;
        for (double y = t - 1; y + 1 > floor; y -= 1, k++) {
            VertexList block = chaos ? DeformationRenderer.chaosBlock(x, z, k, churn) : ground;
            int hidden = 1; // DOWN
            if (k > 0 || cam.y < y + 1) {
                hidden |= 1 << 1; // UP
            }
            hidden |= covered(north, y, cam.z > z) << 2;
            hidden |= covered(south, y, cam.z < z + 1) << 3;
            hidden |= covered(west, y, cam.x > x) << 4;
            hidden |= covered(east, y, cam.x < x + 1) << 5;
            if (hidden != 0b111111) {
                block.emitCulled(out, bx, (float) (y - cam.y), bz, hidden, 0);
            }
        }
    }

    /** Where a neighbour's side stops covering: its top, or the plain if it is not lifted. */
    private static double low(double neighbour, double base) {
        return Double.isNaN(neighbour) ? base : neighbour;
    }

    /** 1 if a side of a block from {@code y} up is hidden: turned away from the camera, or the neighbour stands as high. */
    private static int covered(double neighbour, double y, boolean away) {
        return away || !Double.isNaN(neighbour) && neighbour >= y + 1 ? 1 : 0;
    }
}
