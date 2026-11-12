package tremor.client.render;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthForm;
import tremor.core.depth.DepthModel;

/**
 * The Depth's creature as a model at full size or half ({@code /tremor depth model 1}), by levels of detail: one-block
 * cells near the camera, farther off cells of 2, 4 and 8 blocks, each a cube carrying its block's texture repeated at
 * the game's grain ({@link TiledType}), so the texels stay the world's size. The two coarse levels are the whole form,
 * made once; the two fine ones only a box round the camera, made again away from the render thread as it moves on.
 * Where one level hands over to the next, over a band of {@link #BAND} blocks, the finer one rises out of the coarser
 * from below its surface as the coarser sinks under it, each block along its own axis, so no block ever comes or goes
 * where it can be seen ({@link #pops} counts any that does). Each cube reaches down into the body, so neighbours at
 * different heights never open a slit. Drawn with it to give its size: a figure the size of a player before the maw and
 * a small boat on the water's surface (y 200 of the Depth) above the head.
 */
final class DepthModelLod {
    /** The levels: a cell's side in model blocks, and how far from the camera each hands over to the next. */
    private static final int[] SIDE = {1, 2, 4, 8};
    private static final double[] HANDOVER = {22, 46, 100};
    private static final double BAND = 10;
    /** The fine levels' boxes: half their side (model blocks), and how far the camera may go before one is made anew. */
    private static final double[] BOX = {38, 76}, MOVE = {9, 20};
    private static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};
    /** Vanilla's face shades (down, up, north, south, west, east as the open bits; x against u). */
    private static final float[] FACE_SHADE = {0.5f, 1, 0.8f, 0.8f, 0.6f, 0.6f};

    private static int formIndex = -1, skinFamily = -1;
    private static double scale;
    private static final Level[] levels = new Level[4];
    private static long frames;
    /**
     * Blocks come into sight at once, all told since the model was shown: a cell newly drawn less than half sunk under
     * the next level (the hand-overs mean it never is), counted in frames where the camera moved smoothly (a jump of a
     * teleport between film shots brings whole bands at once and is no pop); 0 when every hand-over is hidden.
     */
    static long pops;
    /**
     * Cells come in at once in the first 180 frames (about a second) after a jump: the near levels' boxes round the
     * new place are still being made and come in whole when they are (as a fresh model does), apart from the pops.
     */
    static long settling;
    private static long lastJump;
    private static double lastX = Double.NaN, lastY, lastZ;
    private static boolean steady;

    /** The boxes queued this frame: corners (model-local, before the camera), faces left out, grey, texture. */
    private static float[] boxes = new float[0];
    private static int[] boxMeta = new int[0];
    private static int boxCount;
    private static RenderType[] types = new RenderType[0];
    private static final java.util.Map<RenderType, Integer> typeIds = new java.util.HashMap<>();

    private DepthModelLod() {
    }

    private static final class Level {
        final int side;
        DepthModel model, previous;
        CompletableFuture<DepthModel> building;
        double cu, cv, cw;
        /** Per skin cell: its texture and its own shade, worked out when the model came. */
        int[] tex;
        float[] dim;
        LongOpenHashSet seen = new LongOpenHashSet(), now = new LongOpenHashSet();
        boolean fresh;

        Level(int side) {
            this.side = side;
        }
    }

    /** Whether a model at 1:{@code scale} is drawn by levels of detail: at full size and half. */
    static boolean wanted(double scale) {
        return scale <= 2;
    }

    /** The coarsest level, once made: the model the rest of the renderer reads the form and eye from; null until. */
    static DepthModel base(double modelScale, int form, int family) {
        if (form != formIndex || modelScale != scale || family != skinFamily) {
            if (formIndex >= 0) {
                tremor.Tremor.LOGGER.info("depth model levels of detail: {} 1:{} done with {} pops ({} settling)",
                        DepthForm.NAMES[formIndex], scale, pops, settling);
            }
            formIndex = form;
            scale = modelScale;
            skinFamily = family;
            pops = 0;
            settling = 0;
            frames = 0;
            lastJump = 0;
            for (int l = 0; l < 4; l++) {
                levels[l] = new Level(SIDE[l]);
            }
            DepthForm f = DepthForm.of(form);
            for (int l = 2; l < 4; l++) {
                double cell = SIDE[l] * modelScale;
                levels[l].building = CompletableFuture.supplyAsync(() -> new DepthModel(f, cell));
            }
        }
        return levels[3].model != null ? levels[3].model : (levels[3].model = levels[3].building.getNow(null));
    }

    /**
     * Queues and draws this frame's cells of every level, the pieces, the figure and the boat. {@code (lx, ly, lz)} is
     * the camera in the model's local blocks, {@code look} its way in them. Returns the copies and vertices drawn.
     */
    static int[] draw(MultiBufferSource.BufferSource buffers, Turned turned, double[] f, double[] side, float lx,
                      float ly, float lz, double[] look, double t, DepthForm form, List<double[]> pieces,
                      double surfaceY) {
        frames++;
        boxCount = 0;
        steady = Math.abs(lx - lastX) + Math.abs(ly - lastY) + Math.abs(lz - lastZ) < 3;
        if (!steady) {
            lastJump = frames;
        }
        lastX = lx;
        lastY = ly;
        lastZ = lz;
        double camU = -lx * scale, camV = ly * scale, camW = lz * scale;
        for (int l = 0; l < 4; l++) {
            Level level = levels[l];
            if (l < 2) {
                rebox(level, l, form, camU, camV, camW);
            } else if (level.model == null && level.building != null) {
                level.model = level.building.getNow(null);
            }
            if (level.model != null && level.tex == null) {
                // A level there for the first time comes in whole (a fresh model is shown at once, as before).
                level.fresh = level.previous == null;
                prepare(level, form);
            }
        }
        // Until a finer level is there, the next coarser one reaches in over its place.
        double[] near = new double[4], far = new double[4];
        near[0] = -1e9;
        for (int l = 0; l < 4; l++) {
            far[l] = l < 3 ? HANDOVER[l] : 1e9;
        }
        for (int l = 0; l < 3; l++) {
            if (levels[l].model == null) {
                far[l] = -1e9;
            }
        }
        for (int l = 1; l < 4; l++) {
            near[l] = far[l - 1] < -1e8 ? -1e9 : far[l - 1];
        }
        for (int l = 0; l < 4; l++) {
            if (levels[l].model != null && far[l] > -1e8) {
                queueLevel(levels[l], near[l], far[l], lx, ly, lz, look, t, form);
            }
        }
        queuePieces(pieces, form);
        queueFigure(form, surfaceY);
        int[] made = flush(buffers, turned, f, side, lx, ly, lz);
        if (frames % 200 == 0) {
            tremor.Tremor.LOGGER.info("depth model levels of detail: {} pops so far ({} settling), {} boxes, {} vertices",
                    pops, settling, made[0], made[1]);
        }
        return made;
    }

    /** Makes a fine level's box anew round the camera when it has gone far enough from the old one's middle. */
    private static void rebox(Level level, int l, DepthForm form, double camU, double camV, double camW) {
        if (level.building != null && level.building.isDone()) {
            DepthModel made = level.building.getNow(null);
            level.building = null;
            level.model = made;
            level.tex = null;
        }
        double moved = Math.max(Math.abs(camU - level.cu), Math.max(Math.abs(camV - level.cv), Math.abs(camW - level.cw)))
                / scale;
        if (level.building == null && (level.model == null || moved > MOVE[l])) {
            double h = BOX[l] * scale, cell = level.side * scale;
            level.cu = camU;
            level.cv = camV;
            level.cw = camW;
            double[] box = {camU - h, camU + h, camV - h, camV + h, camW - h, camW + h};
            level.building = CompletableFuture.supplyAsync(() -> new DepthModel(form, cell, false, box));
        }
    }

    /** Each skin cell's texture and shade, as the 1:8 model's copies pick theirs, for the real place it stands for. */
    private static void prepare(Level level, DepthForm form) {
        DepthModel m = level.model;
        double s = m.scale;
        int n = m.i.length;
        level.tex = new int[n];
        level.dim = new float[n];
        for (int c = 0; c < n; c++) {
            double u = (m.i[c] + 0.5) * s, v = (m.j[c] + 0.5) * s, w = (m.k[c] + 0.5) * s;
            int material = form.material(u, v, w);
            VertexList mesh = DepthModelRenderer.cellMesh(material, (int) Math.floor(u), (int) Math.floor(v),
                    (int) Math.floor(w));
            level.tex[c] = typeId(DepthModelRenderer.sprite(mesh));
            level.dim[c] = (float) (DepthModelRenderer.look(material, u, v / s, w / s) * form.shade(u, v, w));
        }
    }

    private static int typeId(TextureAtlasSprite sprite) {
        RenderType type = TiledType.of(sprite);
        Integer id = typeIds.get(type);
        if (id == null) {
            id = types.length;
            types = Arrays.copyOf(types, id + 1);
            types[id] = type;
            typeIds.put(type, id);
        }
        return id;
    }

    private static double smooth(double x) {
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }

    /**
     * A level's cells from {@code near} to {@code far} of the camera, each sunk under its surface by as much as it is
     * still handing over: at the band's outer edge a level's cells lie fully under the next one's and only then start
     * or stop being drawn.
     */
    private static void queueLevel(Level level, double near, double far, float lx, float ly, float lz, double[] look,
                                   double t, DepthForm form) {
        DepthModel m = level.model;
        int c = level.side;
        double s = m.scale;
        // Deep enough to lie under the other level wherever the two differ: a coarse cell's side and more.
        double sinkNear = 2.5 * c, sinkFar = 5.0 * c;
        double cosView = 0.42;
        boolean living = form.living();
        LongOpenHashSet now = level.now;
        now.clear();
        for (int n = 0; n < m.i.length; n++) {
            int sm = m.smooth[n];
            double cx = -(m.i[n] + 0.5) * c - lx, cy = (m.j[n] + 0.5) * c - ly, cz = (m.k[n] + 0.5) * c - lz;
            double d = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (d < near - BAND / 2 || d > far + BAND / 2) {
                continue;
            }
            double sink = Math.max(sinkFar * (1 - smooth((far + BAND / 2 - d) / BAND)),
                    sinkNear * (1 - smooth((d - (near - BAND / 2)) / BAND)));
            double full = d > far - BAND / 2 ? sinkFar : sinkNear;
            long key = (long) (m.i[n] + 4096) << 40 | (long) (m.j[n] + 4096) << 20 | (m.k[n] + 4096);
            now.add(key);
            if (sink < 0.5 * full && !level.fresh && !level.seen.contains(key)) {
                if (frames - lastJump > 180) {
                    pops++;
                } else {
                    settling++;
                }
            }
            if (d > 2.0 * c && cx * look[0] + cy * look[1] + cz * look[2] < d * cosView - 1.8 * c) {
                continue; // behind or beside the view
            }
            double dent = DepthModelRenderer.dent(m.i[n] + 0.5, m.j[n] + 0.5, m.k[n] + 0.5, s) * c;
            double move = living ? form.move((m.i[n] + 0.5) * s, (m.j[n] + 0.5) * s, (m.k[n] + 0.5) * s, t) / scale : 0;
            boolean drawn = DepthBody.drawn(sm);
            int face = DepthBody.face(sm);
            double out = (drawn ? DepthBody.shift(sm) * c : 0) + move - dent - sink;
            int hidden;
            double down;
            if (!drawn) {
                hidden = ~m.open[n] & 63;
                down = 0;
            } else {
                boolean still = sink == 0 && dent == 0 && !living && DepthBody.lowerSides(sm) == 0;
                hidden = still ? DepthBody.hidden(sm) | 1 << (face ^ 1) : 1 << (face ^ 1);
                down = c * (1 + DepthBody.drop(sm)) + sink + Math.abs(move) + Math.max(0, dent);
            }
            float g = level.dim[n] * (dent * scale > 4 ? (float) Math.max(0, 1 - (dent * scale - 4) / 14) : 1);
            int[] e = STEP[face];
            // The cell in model-local blocks (x against u), moved out along its axis and reaching down by `down`.
            double x0 = -(m.i[n] + 1) * c, y0 = m.j[n] * c, z0 = m.k[n] * c;
            double ox = -e[0] * out, oy = e[1] * out, oz = e[2] * out;
            double ax0 = x0 + ox, ax1 = x0 + c + ox, ay0 = y0 + oy, ay1 = y0 + c + oy, az0 = z0 + oz, az1 = z0 + c + oz;
            if (e[0] > 0) {
                ax1 += down;
            } else if (e[0] < 0) {
                ax0 -= down;
            } else if (e[1] > 0) {
                ay0 -= down;
            } else if (e[1] < 0) {
                ay1 += down;
            } else if (e[2] > 0) {
                az0 -= down;
            } else {
                az1 += down;
            }
            queue(ax0, ay0, az0, ax1, ay1, az1, hidden, g, level.tex[n]);
        }
        LongOpenHashSet was = level.seen;
        level.seen = now;
        level.now = was;
        level.previous = m;
        level.fresh = false;
    }

    /** The form's loose pieces as cubes of their real size, tiled. */
    private static void queuePieces(List<double[]> pieces, DepthForm form) {
        int seed = 0;
        for (double[] p : pieces) {
            int material = (int) p[4];
            VertexList mesh = material == DepthForm.TOOTH ? DepthModelRenderer.toothMesh(seed)
                    : DepthModelRenderer.cellMesh(material, seed, 7, 11);
            double h = p[3] / scale / 2, x = -p[0] / scale, y = p[1] / scale, z = p[2] / scale;
            queue(x - h, y - h, z - h, x + h, y + h, z + h, 0, 1, typeId(DepthModelRenderer.sprite(mesh)));
            seed++;
        }
    }

    private static TextureAtlasSprite blockSprite(Block block) {
        return Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(block.defaultBlockState());
    }

    /**
     * A figure the size of a player (two blocks, in the creature's real blocks) a few blocks before the maw, facing
     * it; and a small oak boat on the water's surface above the head on the eye's side.
     */
    private static void queueFigure(DepthForm form, double surfaceY) {
        double[] maw = form.maw();
        double px = 1 / 16.0 / scale;
        double fx = -(maw[0] - 6) / scale, fy = (maw[1] - 16) / scale, fz = maw[2] / scale;
        int skin = typeId(blockSprite(Blocks.TERRACOTTA)), shirt = typeId(blockSprite(Blocks.CYAN_WOOL)),
                pants = typeId(blockSprite(Blocks.BLUE_WOOL)), hair = typeId(blockSprite(Blocks.BROWN_WOOL)),
                planks = typeId(blockSprite(Blocks.OAK_PLANKS));
        // Steve's proportions in pixels: legs 12, body 12, head 8; across x along the creature, facing -x (the maw).
        double[][] parts = {
                {-2, 0, -4, 2, 12, 0, pants}, {-2, 0, 0, 2, 12, 4, pants},
                {-2, 12, -4, 2, 24, 4, shirt}, {-2, 12, -8, 2, 24, -4, shirt}, {-2, 12, 4, 2, 24, 8, shirt},
                {-4, 24, -4, 4, 32, 4, skin}, {-4, 31, -4, 4, 33, 4, hair}};
        for (double[] p : parts) {
            queue(fx + p[0] * px, fy + p[1] * px, fz + p[2] * px, fx + p[3] * px, fy + p[4] * px, fz + p[5] * px, 0,
                    1, (int) p[6]);
        }
        // The boat: a hull of planks some 1.4 wide and 2.6 long, its floor a little under the surface.
        double[] at = DepthForm.surface(form::outside, 60, 0, 0, 0, 0, -1);
        double bx = -60 / scale, bz = (at[2] - 30) / scale, by = surfaceY - 0.3;
        double[][] hull = {{-1.3, 0, -0.7, 1.3, 0.15, 0.7}, {-1.3, 0.15, -0.7, 1.3, 0.55, -0.58},
                {-1.3, 0.15, 0.58, 1.3, 0.55, 0.7}, {-1.3, 0.15, -0.58, -1.18, 0.55, 0.58},
                {1.18, 0.15, -0.58, 1.3, 0.55, 0.58}, {-0.2, 0.15, -0.58, 0.2, 0.3, 0.58}};
        for (double[] p : hull) {
            queue(bx + p[0], by + p[1], bz + p[2], bx + p[3], by + p[4], bz + p[5], 0, 1, planks);
        }
    }

    private static void queue(double x0, double y0, double z0, double x1, double y1, double z1, int hidden, float g,
                              int tex) {
        if (boxCount * 6 + 6 > boxes.length) {
            boxes = Arrays.copyOf(boxes, Math.max(6 * 4096, boxes.length * 2));
            boxMeta = Arrays.copyOf(boxMeta, boxes.length / 6 * 3);
        }
        int o = boxCount * 6;
        boxes[o] = (float) x0;
        boxes[o + 1] = (float) y0;
        boxes[o + 2] = (float) z0;
        boxes[o + 3] = (float) x1;
        boxes[o + 4] = (float) y1;
        boxes[o + 5] = (float) z1;
        boxMeta[boxCount * 3] = hidden;
        boxMeta[boxCount * 3 + 1] = Float.floatToRawIntBits(g);
        boxMeta[boxCount * 3 + 2] = tex;
        boxCount++;
    }

    /** Draws the queued boxes a texture at a time (each type's buffer once). Returns boxes and vertices. */
    private static int[] flush(MultiBufferSource.BufferSource buffers, Turned turned, double[] f, double[] side,
                               float lx, float ly, float lz) {
        int[] count = new int[types.length + 1];
        for (int b = 0; b < boxCount; b++) {
            count[boxMeta[b * 3 + 2] + 1]++;
        }
        for (int t = 0; t < types.length; t++) {
            count[t + 1] += count[t];
        }
        int[] order = new int[boxCount], next = Arrays.copyOf(count, types.length);
        for (int b = 0; b < boxCount; b++) {
            order[next[boxMeta[b * 3 + 2]]++] = b;
        }
        int vertices = 0;
        double[] up = {0, 1, 0};
        for (int t = 0; t < types.length; t++) {
            if (count[t] == count[t + 1]) {
                continue;
            }
            VertexConsumer out = turned.set(buffers.getBuffer(types[t]), f, up, side);
            for (int q = count[t]; q < count[t + 1]; q++) {
                vertices += box(out, order[q], lx, ly, lz);
            }
            buffers.endBatch(types[t]);
        }
        return new int[]{boxCount, vertices};
    }

    /** One box's faces not left out, its texture in blocks by its own model-local place, so it tiles at the grain. */
    private static int box(VertexConsumer out, int b, float lx, float ly, float lz) {
        int o = b * 6, hidden = boxMeta[b * 3];
        float g = Float.intBitsToFloat(boxMeta[b * 3 + 1]);
        float x0 = boxes[o], y0 = boxes[o + 1], z0 = boxes[o + 2], x1 = boxes[o + 3], y1 = boxes[o + 4], z1 = boxes[o + 5];
        int vertices = 0;
        for (int face = 0; face < 6; face++) {
            if ((hidden >> face & 1) != 0) {
                continue;
            }
            int grey = Math.min(255, (int) (255 * g * FACE_SHADE[face]));
            int colour = 0xFF000000 | grey << 16 | grey << 8 | grey;
            // The open bits' faces in model-local axes: 4 (west, +u) is -x, 5 (east, -u) is +x.
            switch (face) {
                case 0 -> quad(out, colour, 0, -1, 0, lx, ly, lz, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
                case 1 -> quad(out, colour, 0, 1, 0, lx, ly, lz, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0);
                case 2 -> quad(out, colour, 0, 0, -1, lx, ly, lz, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0);
                case 3 -> quad(out, colour, 0, 0, 1, lx, ly, lz, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1);
                case 4 -> quad(out, colour, -1, 0, 0, lx, ly, lz, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1);
                default -> quad(out, colour, 1, 0, 0, lx, ly, lz, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0);
            }
            vertices += 4;
        }
        return vertices;
    }

    /**
     * A quad by its corners, counter-clockwise seen from outside, its texture in blocks by where each corner lies in
     * the face's plane (v down the sides), so the repeated texture runs on across neighbours.
     */
    private static void quad(VertexConsumer out, int colour, float nx, float ny, float nz, float lx, float ly, float lz,
                             float... p) {
        int light = LightTexture.FULL_BRIGHT, overlay = OverlayTexture.NO_OVERLAY;
        for (int c = 0; c < 12; c += 3) {
            float u = nx != 0 ? p[c + 2] : p[c], v = ny != 0 ? p[c + 2] : -p[c + 1];
            out.addVertex(p[c] - lx, p[c + 1] - ly, p[c + 2] - lz, colour, u, v, overlay, light, nx, ny, nz);
        }
    }
}
