package tremor.client.render;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.vertex.VertexConsumer;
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
 * the game's grain ({@link TiledType}), so the texels stay the world's size. A coarse cube is made to look like the
 * cells it stands for: its shade runs across it from corner to corner as the hide's slow mottle does over the blocks
 * it covers (the same at every level, from the body's own coordinates), and where those blocks are of different
 * kinds (stone and dirt, not the skin's tiles, which are one texture turned) its outer face is drawn block by block,
 * each with its own block's texture. The levels hand over far from the
 * camera ({@link #HANDOVER}), where a block is a few pixels, a cell at a time; the finer reaches a coarse cell past the
 * coarser's start so no hole opens between them. The two coarse levels are the whole form, made once; the two fine
 * ones only a box round the camera, made again away from the render thread long before the camera nears its edge.
 * Each cube reaches down into the body, so neighbours at different heights never open a slit. Drawn with it to give
 * its size: a figure the size of a player before the maw and a small boat on the water's surface (y 200 of the Depth)
 * above the head.
 */
final class DepthModelLod {
    /** The levels: a cell's side in model blocks, and how far from the camera each hands over to the next. */
    private static final int[] SIDE = {1, 2, 4, 8};
    private static final double[] HANDOVER = {36, 84, 200};
    /** The fine levels' boxes: half their side (model blocks), and how far the camera may go before one is made anew. */
    private static final double[] BOX = {60, 132}, MOVE = {9, 20};
    private static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};
    /** Vanilla's face shades (down, up, north, south, west, east as the open bits; x against u). */
    private static final float[] FACE_SHADE = {0.5f, 1, 0.8f, 0.8f, 0.6f, 0.6f};
    /** The bed a plate lies on, bared as it goes, and a plate's seam blocks, as {@link DepthModelRenderer}'s. */
    private static final double BED = 0.45, SEAM = 0.62;
    /** Floats a queued box takes: its corners, the cube its shade is spread over (corner and side), 8 corner greys. */
    private static final int STRIDE = 18;

    private static int formIndex = -1, skinFamily = -1;
    private static boolean withPlates;
    private static double scale;
    private static final Level[] levels = new Level[4];
    private static long frames;

    private static float[] boxes = new float[0];
    private static int[] boxMeta = new int[0];
    private static int boxCount;
    private static RenderType[] types = new RenderType[0];
    private static final java.util.Map<RenderType, Integer> typeIds = new java.util.HashMap<>();

    private DepthModelLod() {
    }

    private static final class Level {
        final int side;
        DepthModel model;
        CompletableFuture<DepthModel> building;
        double cu, cv, cw;
        /** Per skin cell: its texture, its 8 corner greys, and where its outer face's blocks' textures start (or -1). */
        int[] tex, split;
        float[] grey;
        int[] splitTex;
        /** Per plate cell: its texture and corner greys. */
        int[] plateTex;
        float[] plateGrey;
        /** Per cell of the layer under the skin (the near levels of a form that holds still): texture, greys. */
        int[] underTex;
        float[] underGrey;

        Level(int side) {
            this.side = side;
        }
    }

    /**
     * Forgets the levels and the render types of their tiles (worked out from the meshes' textures), so they are made
     * anew from the meshes baked again after the game's models were ({@link tremor.client.depth.DepthClient#bakes}).
     * The tiles' own textures are {@link TiledType}'s.
     */
    static void forget() {
        formIndex = -1;
        types = new RenderType[0];
        typeIds.clear();
    }

    /** Whether a model at 1:{@code scale} is drawn by levels of detail: at full size and half. */
    static boolean wanted(double scale) {
        return scale <= 2;
    }

    /** The coarsest level, once made: the model the rest of the renderer reads the form and maw from; null until. */
    static DepthModel base(double modelScale, int form, int family, boolean plates) {
        if (form != formIndex || modelScale != scale || family != skinFamily || plates != withPlates) {
            formIndex = form;
            scale = modelScale;
            skinFamily = family;
            withPlates = plates;
            frames = 0;
            for (int l = 0; l < 4; l++) {
                levels[l] = new Level(SIDE[l]);
            }
            DepthForm f = DepthForm.of(form);
            for (int l = 2; l < 4; l++) {
                double cell = SIDE[l] * modelScale;
                levels[l].building = CompletableFuture.supplyAsync(() -> new DepthModel(f, cell, plates));
            }
        }
        return levels[3].model != null ? levels[3].model : (levels[3].model = levels[3].building.getNow(null));
    }

    /**
     * Queues and draws this frame's cells of every level, the plates gone as far as {@code plateOff} says (real
     * blocks, one per plate; null without plates), the pieces, the figure and the boat. {@code (lx, ly, lz)} is the
     * camera in the model's local blocks, {@code look} its way in them. Returns the copies and vertices drawn.
     */
    static int[] draw(MultiBufferSource.BufferSource buffers, Turned turned, double[] f, double[] side, float lx,
                      float ly, float lz, double[] look, double t, DepthForm form, List<double[]> pieces,
                      double surfaceY, double[][] plateOff, double swum, boolean swimming) {
        frames++;
        boxCount = 0;
        double camU = -lx * scale, camV = ly * scale, camW = lz * scale;
        for (int l = 0; l < 4; l++) {
            Level level = levels[l];
            if (l < 2) {
                rebox(level, l, form, camU, camV, camW);
            } else if (level.model == null && level.building != null) {
                level.model = level.building.getNow(null);
            }
            if (level.model != null && level.tex == null) {
                prepare(level, form);
            }
        }
        // Until a finer level is there, the next coarser one reaches in over its place.
        double[] near = new double[4], far = new double[4];
        for (int l = 0; l < 4; l++) {
            far[l] = l < 3 && levels[l].model != null ? HANDOVER[l] : l < 3 ? -1e9 : 1e9;
        }
        near[0] = -1e9;
        for (int l = 1; l < 4; l++) {
            near[l] = far[l - 1] < -1e8 ? (l > 1 ? near[l - 1] : -1e9) : far[l - 1];
        }
        for (int l = 0; l < 4; l++) {
            if (levels[l].model != null && far[l] > -1e8) {
                double reach = l < 3 ? SIDE[l + 1] * 1.8 : 0;
                queueLevel(levels[l], near[l], far[l] + reach, lx, ly, lz, look, t, form, plateOff);
            }
        }
        queuePieces(pieces, form, lx, ly, lz);
        queueFigure(form, surfaceY, swum, swimming);
        int[] made = flush(buffers, turned, f, side, lx, ly, lz);
        if (frames % 400 == 0) {
            tremor.Tremor.LOGGER.info("depth model levels of detail: {} boxes, {} vertices", made[0], made[1]);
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
            boolean plates = withPlates;
            level.cu = camU;
            level.cv = camV;
            level.cw = camW;
            double[] box = {camU - h, camU + h, camV - h, camV + h, camW - h, camW + h};
            level.building = CompletableFuture.supplyAsync(() -> new DepthModel(form, cell, plates, box));
        }
    }

    /** A cell's grey at real {@code (u, v, w)}: the look of what it is made of there and the form's shade. */
    private static float grey(DepthForm form, int material, double u, double v, double w) {
        return (float) (DepthModelRenderer.look(material, u, v, w) * form.shade(u, v, w));
    }

    /** The 8 corner greys of the cube at local {@code (x0, y0, z0)} of side {@code c}, into {@code into} at {@code at}. */
    private static void corners(DepthForm form, int material, double x0, double y0, double z0, double c, float factor,
                                float[] into, int at) {
        for (int b = 0; b < 8; b++) {
            double x = x0 + (b & 1) * c, y = y0 + (b >> 1 & 1) * c, z = z0 + (b >> 2 & 1) * c;
            into[at + b] = grey(form, material, -x * scale, y * scale, z * scale) * factor;
        }
    }

    /**
     * Each cell's texture and corner greys, as the 1:8 model's copies pick theirs for the real place it stands for;
     * and for a coarse cell whose outer layer holds blocks of more than one kind, each of those blocks' texture.
     */
    private static void prepare(Level level, DepthForm form) {
        DepthModel m = level.model;
        int c = level.side, n = m.i.length;
        level.tex = new int[n];
        level.split = new int[n];
        level.grey = new float[n * 8];
        int[] pool = new int[1024];
        int used = 0;
        for (int a = 0; a < n; a++) {
            double x0 = -(m.i[a] + 1) * c, y0 = m.j[a] * c, z0 = m.k[a] * c;
            double u = -(x0 + c / 2.0) * scale, v = (y0 + c / 2.0) * scale, w = (z0 + c / 2.0) * scale;
            int material = form.material(u, v, w);
            level.tex[a] = texOf(material, u, v, w);
            corners(form, material, x0, y0, z0, c, m.bed[a] ? (float) BED : 1, level.grey, a * 8);
            level.split[a] = -1;
            int sm = m.smooth[a];
            if (c == 1 || !DepthBody.drawn(sm)) {
                continue;
            }
            int face = DepthBody.face(sm), axis = face < 2 ? 1 : face < 4 ? 2 : 0;
            boolean plus = face == 1 || face == 3 || face == 5;
            int a1 = axis == 0 ? 1 : 0, a2 = axis == 2 ? 1 : 2;
            double[] lo = {x0, y0, z0};
            if (used + 1 + 5 * c * c > pool.length) {
                pool = Arrays.copyOf(pool, pool.length * 2 + 1 + 5 * c * c);
            }
            boolean mixed = false;
            for (int p = 0; p < c; p++) {
                for (int q = 0; q < c; q++) {
                    double[] at = lo.clone();
                    at[a1] += p + 0.5;
                    at[a2] += q + 0.5;
                    at[axis] += plus ? c - 0.5 : 0.5;
                    double bu = -at[0] * scale, bv = at[1] * scale, bw = at[2] * scale;
                    int what = form.material(bu, bv, bw);
                    // Each kind's one texture (the skin's tiles taken as one), so a kind's blocks merge into one quad.
                    pool[used + p * c + q] = texOf(what, 0, 0, 0);
                    // Only blocks of another kind split the face: the skin's tiles are one texture turned, and a
                    // face split for them would cost as much as the fine level itself.
                    mixed |= what != material;
                }
            }
            if (mixed) {
                level.split[a] = used;
                used = rectangles(pool, used, c);
            }
        }
        level.splitTex = Arrays.copyOf(pool, used);
        if (c <= 2 && !form.living()) {
            int under = m.underI.length;
            level.underTex = new int[under];
            level.underGrey = new float[under * 8];
            for (int a = 0; a < under; a++) {
                double x0 = -(m.underI[a] + 1) * c, y0 = m.underJ[a] * c, z0 = m.underK[a] * c;
                double u = -(x0 + c / 2.0) * scale, v = (y0 + c / 2.0) * scale, w = (z0 + c / 2.0) * scale;
                int material = form.material(u, v, w);
                level.underTex[a] = texOf(material, u, v, w);
                corners(form, material, x0, y0, z0, c, 1, level.underGrey, a * 8);
            }
        }
        int plates = m.plateI.length;
        level.plateTex = new int[plates];
        level.plateGrey = new float[plates * 8];
        for (int a = 0; a < plates; a++) {
            double x0 = -(m.plateI[a] + 1) * c, y0 = m.plateJ[a] * c, z0 = m.plateK[a] * c;
            double u = -(x0 + c / 2.0) * scale, v = (y0 + c / 2.0) * scale, w = (z0 + c / 2.0) * scale;
            int material = form.material(u, v, w);
            level.plateTex[a] = texOf(material, u, v, w);
            corners(form, material, x0, y0, z0, c, m.plateSeam[a] ? (float) SEAM : 1, level.plateGrey, a * 8);
        }
    }

    /**
     * The {@code c} by {@code c} textures at {@code pool[at]} merged greedily into rectangles of one texture each (the
     * texture runs on across a rectangle at the grain, so one quad shows them all), written over them as a count and
     * then {@code p, q, width, height, texture} for each. Returns where the next cell's start.
     */
    static int rectangles(int[] pool, int at, int c) {
        int[] grid = Arrays.copyOfRange(pool, at, at + c * c);
        boolean[] done = new boolean[c * c];
        int count = 0, out = at + 1;
        int[] rects = new int[5 * c * c];
        for (int p = 0; p < c; p++) {
            for (int q = 0; q < c; q++) {
                if (done[p * c + q]) {
                    continue;
                }
                int tex = grid[p * c + q], h = 1, w = 1;
                while (q + h < c && !done[p * c + q + h] && grid[p * c + q + h] == tex) {
                    h++;
                }
                grow:
                while (p + w < c) {
                    for (int k = q; k < q + h; k++) {
                        if (done[(p + w) * c + k] || grid[(p + w) * c + k] != tex) {
                            break grow;
                        }
                    }
                    w++;
                }
                for (int i = p; i < p + w; i++) {
                    for (int k = q; k < q + h; k++) {
                        done[i * c + k] = true;
                    }
                }
                System.arraycopy(new int[]{p, q, w, h, tex}, 0, rects, count * 5, 5);
                count++;
            }
        }
        pool[at] = count;
        System.arraycopy(rects, 0, pool, out, count * 5);
        return out + count * 5;
    }

    private static int texOf(int material, double u, double v, double w) {
        return typeId(DepthModelRenderer.sprite(DepthModelRenderer.cellMesh(material, (int) Math.floor(u),
                (int) Math.floor(v), (int) Math.floor(w))));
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

    /** A level's cells from {@code near} to {@code far} of the camera (by each cell's middle), and its plates. */
    private static void queueLevel(Level level, double near, double far, float lx, float ly, float lz, double[] look,
                                   double t, DepthForm form, double[][] plateOff) {
        DepthModel m = level.model;
        int c = level.side;
        double s = m.scale;
        double cosView = 0.42;
        boolean living = form.living();
        for (int n = 0; n < m.i.length; n++) {
            int sm = m.smooth[n];
            double cx = -(m.i[n] + 0.5) * c - lx, cy = (m.j[n] + 0.5) * c - ly, cz = (m.k[n] + 0.5) * c - lz;
            double d = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (d < near || d > far) {
                continue;
            }
            if (d > 2.0 * c && cx * look[0] + cy * look[1] + cz * look[2] < d * cosView - 1.8 * c) {
                continue; // behind or beside the view
            }
            double move = living ? form.move((m.i[n] + 0.5) * s, (m.j[n] + 0.5) * s, (m.k[n] + 0.5) * s, t) / scale : 0;
            boolean drawn = DepthBody.drawn(sm);
            int face = DepthBody.face(sm);
            double out = (drawn ? DepthBody.shift(sm) * c : 0) + move;
            int hidden;
            double down;
            if (!drawn) {
                hidden = ~m.open[n] & 63;
                down = 0;
            } else {
                boolean still = !living && DepthBody.lowerSides(sm) == 0;
                hidden = still ? DepthBody.hidden(sm) | 1 << (face ^ 1) : 1 << (face ^ 1);
                down = c * (1 + DepthBody.drop(sm)) + Math.abs(move);
            }
            int[] e = STEP[face];
            double x0 = -(m.i[n] + 1) * c, y0 = m.j[n] * c, z0 = m.k[n] * c;
            double ox = -e[0] * out, oy = e[1] * out, oz = e[2] * out;
            double[] lo = {x0 + ox, y0 + oy, z0 + oz}, hi = {x0 + c + ox, y0 + c + oy, z0 + c + oz};
            if (e[0] > 0) {
                hi[0] += down;
            } else if (e[0] < 0) {
                lo[0] -= down;
            } else if (e[1] > 0) {
                lo[1] -= down;
            } else if (e[1] < 0) {
                hi[1] += down;
            } else if (e[2] > 0) {
                lo[2] -= down;
            } else {
                hi[2] += down;
            }
            int split = drawn ? level.split[n] : -1;
            float cx0 = (float) (x0 + ox), cy0 = (float) (y0 + oy), cz0 = (float) (z0 + oz);
            queue(lo, hi, split >= 0 ? hidden | 1 << face : hidden, level.tex[n], cx0, cy0, cz0, c, level.grey, n * 8);
            if (split >= 0) {
                // The outer face block by block, each with its own block's texture, the shade still spread over the cell.
                int axis = face < 2 ? 1 : face < 4 ? 2 : 0, a1 = axis == 0 ? 1 : 0, a2 = axis == 2 ? 1 : 2;
                double[] slo = lo.clone(), shi = hi.clone();
                int[] r = level.splitTex;
                for (int k = 0, at = split + 1; k < r[split]; k++, at += 5) {
                    slo[a1] = lo[a1] + r[at];
                    shi[a1] = slo[a1] + r[at + 2];
                    slo[a2] = lo[a2] + r[at + 1];
                    shi[a2] = slo[a2] + r[at + 3];
                    queue(slo, shi, 63 & ~(1 << face), r[at + 4], cx0, cy0, cz0, c, level.grey, n * 8);
                }
            }
        }
        // The layer under the skin, as the 1:8 model has it: where the shell's shifted blocks leave a cell open, what
        // shows is the hide a block in, never the black inside.
        for (int n = 0; level.underTex != null && n < m.underI.length; n++) {
            double cx = -(m.underI[n] + 0.5) * c - lx, cy = (m.underJ[n] + 0.5) * c - ly, cz = (m.underK[n] + 0.5) * c - lz;
            double d = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (d < near || d > far || d > 2.0 * c && cx * look[0] + cy * look[1] + cz * look[2] < d * cosView - 1.8 * c) {
                continue;
            }
            float x0 = -(m.underI[n] + 1) * c, y0 = m.underJ[n] * c, z0 = m.underK[n] * c;
            queue(new double[]{x0, y0, z0}, new double[]{x0 + c, y0 + c, z0 + c}, ~m.underFaces[n] & 63,
                    level.underTex[n], x0, y0, z0, c, level.underGrey, n * 8);
        }
        if (plateOff == null) {
            return;
        }
        // The maw's plates: each a rigid lump of this level's cells, gone as far from its shut place as it has opened.
        for (int n = 0; n < m.plateI.length; n++) {
            double cx = -(m.plateI[n] + 0.5) * c - lx, cy = (m.plateJ[n] + 0.5) * c - ly, cz = (m.plateK[n] + 0.5) * c - lz;
            double d = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (d < near || d > far) {
                continue;
            }
            double[] o = plateOff[m.plateOf[n]];
            float x0 = (float) (-(m.plateI[n] + 1) * c - o[0] / scale), y0 = (float) (m.plateJ[n] * c + o[1] / scale),
                    z0 = (float) (m.plateK[n] * c + o[2] / scale);
            queue(new double[]{x0, y0, z0}, new double[]{x0 + c, y0 + c, z0 + c}, m.plateHidden[n], level.plateTex[n],
                    x0, y0, z0, c, level.plateGrey, n * 8);
        }
    }

    /** Each piece's lump at each level: its cells as (x, y, z, faces left out, what) in fours of ints, by key. */
    private static final java.util.Map<Long, int[]> LUMPS = new java.util.HashMap<>();
    private static final int STONE = 0, DIRT = 1, GRASS = 2, COAL = 3, IRON = 4, COPPER = 5, OWN = 6;

    /**
     * The form's loose pieces. A piece bigger than a block and a half is a ragged lump of cells, like a piece of
     * terrain torn out (stone in its lower part with an ore here and there, dirt above, moss on its top; a piece of
     * the hide is all hide), the cells a block near the camera and merged as the body's are farther off; a smaller one,
     * or one farther off than its own size's level, is one cube, tiled.
     */
    private static void queuePieces(List<double[]> pieces, DepthForm form, float lx, float ly, float lz) {
        int seed = 0;
        int[] kinds = {typeId(blockSprite(Blocks.STONE)), typeId(blockSprite(Blocks.DIRT)),
                typeId(blockSprite(Blocks.MOSS_BLOCK)), typeId(blockSprite(Blocks.COAL_ORE)),
                typeId(blockSprite(Blocks.IRON_ORE)), typeId(blockSprite(Blocks.COPPER_ORE))};
        for (double[] p : pieces) {
            int material = (int) p[4];
            if (material == DepthForm.TOOTH && withPlates) {
                seed++;
                continue; // the plates are the maw: no teeth
            }
            VertexList mesh = material == DepthForm.TOOTH ? DepthModelRenderer.toothMesh(seed)
                    : DepthModelRenderer.cellMesh(material, seed, 7, 11);
            int own = typeId(DepthModelRenderer.sprite(mesh));
            double size = p[3] / scale, x = -p[0] / scale, y = p[1] / scale, z = p[2] / scale;
            double d = Math.sqrt((x - lx) * (x - lx) + (y - ly) * (y - ly) + (z - lz) * (z - lz));
            int c = d < HANDOVER[0] ? 1 : d < HANDOVER[1] ? 2 : d < HANDOVER[2] ? 4 : 8;
            if (size < 1.5 || c * 2 > size) {
                double h = size / 2;
                queue(x - h, y - h, z - h, x + h, y + h, z + h, 0, 1, own);
                seed++;
                continue;
            }
            // The lump's own seed from its size, which stays with it while the list's order changes.
            long key = Double.doubleToLongBits(p[3]) * 31 + material * 7L + c;
            boolean terrain = material != DepthForm.SKIN && material != DepthForm.FLESH;
            int[] cells = LUMPS.computeIfAbsent(key, k -> lump(size, c, (int) (k ^ k >>> 32), terrain));
            for (int n = 0; n < cells.length; n += 5) {
                double x0 = x + cells[n] * c, y0 = y + cells[n + 1] * c, z0 = z + cells[n + 2] * c;
                int what = cells[n + 4];
                queue(x0, y0, z0, x0 + c, y0 + c, z0 + c, cells[n + 3], 1, what == OWN ? own : kinds[what]);
            }
            seed++;
        }
    }

    /**
     * A ragged lump of side about {@code size} in cells of {@code c}: the cells inside a ball whose radius wanders
     * by noise, each kept with the faces it shares with another of the lump left out (only those that show are kept),
     * and what each is made of.
     */
    private static int[] lump(double size, int c, int seed, boolean terrain) {
        double radius = size / 2;
        int reach = (int) Math.ceil(radius * 1.3 / c);
        int side = 2 * reach + 1;
        boolean[] in = new boolean[side * side * side];
        for (int a = -reach; a <= reach; a++) {
            for (int b = -reach; b <= reach; b++) {
                for (int e = -reach; e <= reach; e++) {
                    double px = (a + 0.5) * c, py = (b + 0.5) * c, pz = (e + 0.5) * c;
                    double r = radius * (0.7 + 0.6 * tremor.core.depth.DepthLook.noise3(px / 2.7 + seed % 97,
                            py / 2.7, pz / 2.7 + seed % 89, 140));
                    in[((a + reach) * side + b + reach) * side + e + reach] = px * px + py * py * 1.3 + pz * pz < r * r;
                }
            }
        }
        int[] out = new int[1024];
        int used = 0;
        for (int a = -reach; a <= reach; a++) {
            for (int b = -reach; b <= reach; b++) {
                for (int e = -reach; e <= reach; e++) {
                    if (!in[((a + reach) * side + b + reach) * side + e + reach]) {
                        continue;
                    }
                    int hidden = 0;
                    for (int f = 0; f < 6; f++) {
                        // The open bits' faces in model-local axes: 4 is -x, 5 is +x.
                        int na = a + (f == 4 ? -1 : f == 5 ? 1 : 0), nb = b + (f == 0 ? -1 : f == 1 ? 1 : 0),
                                ne = e + (f == 2 ? -1 : f == 3 ? 1 : 0);
                        boolean inside = Math.abs(na) <= reach && Math.abs(nb) <= reach && Math.abs(ne) <= reach
                                && in[((na + reach) * side + nb + reach) * side + ne + reach];
                        hidden |= inside ? 1 << f : 0;
                    }
                    if (hidden == 63) {
                        continue;
                    }
                    boolean top = (hidden & 2) == 0;
                    double h = tremor.core.depth.DepthLook.unit(a, b, e, seed);
                    int what = !terrain ? OWN : top && b >= 0 ? GRASS : b * c > -radius * 0.25 ? DIRT
                            : h < 0.04 ? COAL : h < 0.06 ? IRON : h < 0.08 ? COPPER : STONE;
                    if (used + 5 > out.length) {
                        out = Arrays.copyOf(out, out.length * 2);
                    }
                    out[used++] = a;
                    out[used++] = b;
                    out[used++] = e;
                    out[used++] = hidden;
                    out[used++] = what;
                }
            }
        }
        return Arrays.copyOf(out, used);
    }

    private static TextureAtlasSprite blockSprite(Block block) {
        return Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(block.defaultBlockState());
    }

    /**
     * A figure the size of a player (two blocks, in the creature's real blocks) a few blocks before the maw, facing
     * it; and a small oak boat on the water's surface above the head on the eye's side. Both stay where they are in
     * the water while the creature glides ({@code swum} model blocks so far); then the figure stands beside the flank,
     * out of the way of the head, where the creature first lay.
     */
    private static void queueFigure(DepthForm form, double surfaceY, double swum, boolean swimming) {
        double[] maw = form.maw();
        double px = 1 / 16.0 / scale;
        double fx = -(maw[0] - 6) / scale - swum, fy = (maw[1] - 16) / scale, fz = maw[2] / scale;
        if (swimming) {
            fx = -120 / scale - swum;
            fy = form.eye()[1] / scale - 1;
            fz = (flank(form) - 8) / scale;
        }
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
        double bx = -60 / scale - swum, bz = (at[2] - 30) / scale, by = surfaceY - 0.3;
        double[][] hull = {{-1.3, 0, -0.7, 1.3, 0.15, 0.7}, {-1.3, 0.15, -0.7, 1.3, 0.55, -0.58},
                {-1.3, 0.15, 0.58, 1.3, 0.55, 0.7}, {-1.3, 0.15, -0.58, -1.18, 0.55, 0.58},
                {1.18, 0.15, -0.58, 1.3, 0.55, 0.58}, {-0.2, 0.15, -0.58, 0.2, 0.3, 0.58}};
        for (double[] p : hull) {
            queue(bx + p[0], by + p[1], bz + p[2], bx + p[3], by + p[4], bz + p[5], 0, 1, planks);
        }
    }

    private static DepthForm flankFor;
    private static double flankW;

    /** The most outward the eye's side of the form comes at the eye's height (real w, negative). */
    private static double flank(DepthForm form) {
        if (flankFor != form) {
            flankFor = form;
            flankW = 0;
            double v = form.eye()[1];
            for (double u = form.maw()[0] + 10; u < form.bounds()[1]; u += 10) {
                flankW = Math.min(flankW, DepthForm.surface(form::outside, u, v, 0, 0, 0, -1)[2]);
            }
        }
        return flankW;
    }

    /** A box of one grey all over. */
    private static void queue(double x0, double y0, double z0, double x1, double y1, double z1, int hidden, float g,
                              int tex) {
        int o = reserve(hidden, tex);
        boxes[o] = (float) x0;
        boxes[o + 1] = (float) y0;
        boxes[o + 2] = (float) z0;
        boxes[o + 3] = (float) x1;
        boxes[o + 4] = (float) y1;
        boxes[o + 5] = (float) z1;
        boxes[o + 6] = (float) x0;
        boxes[o + 7] = (float) y0;
        boxes[o + 8] = (float) z0;
        boxes[o + 9] = 1;
        Arrays.fill(boxes, o + 10, o + 18, g);
    }

    /** A box whose greys are spread over the cube at {@code (cx, cy, cz)} of side {@code c} from its 8 corners. */
    private static void queue(double[] lo, double[] hi, int hidden, int tex, float cx, float cy, float cz, float c,
                              float[] greys, int at) {
        int o = reserve(hidden, tex);
        for (int a = 0; a < 3; a++) {
            boxes[o + a] = (float) lo[a];
            boxes[o + 3 + a] = (float) hi[a];
        }
        boxes[o + 6] = cx;
        boxes[o + 7] = cy;
        boxes[o + 8] = cz;
        boxes[o + 9] = c;
        System.arraycopy(greys, at, boxes, o + 10, 8);
    }

    private static int reserve(int hidden, int tex) {
        if ((boxCount + 1) * STRIDE > boxes.length) {
            boxes = Arrays.copyOf(boxes, Math.max(STRIDE * 8192, boxes.length * 2));
            boxMeta = Arrays.copyOf(boxMeta, boxes.length / STRIDE * 2);
        }
        boxMeta[boxCount * 2] = hidden;
        boxMeta[boxCount * 2 + 1] = tex;
        return boxCount++ * STRIDE;
    }

    /** Draws the queued boxes a texture at a time (each type's buffer once). Returns boxes and vertices. */
    private static int[] flush(MultiBufferSource.BufferSource buffers, Turned turned, double[] f, double[] side,
                               float lx, float ly, float lz) {
        int[] count = new int[types.length + 1];
        for (int b = 0; b < boxCount; b++) {
            count[boxMeta[b * 2 + 1] + 1]++;
        }
        for (int t = 0; t < types.length; t++) {
            count[t + 1] += count[t];
        }
        int[] order = new int[boxCount], next = Arrays.copyOf(count, types.length);
        for (int b = 0; b < boxCount; b++) {
            order[next[boxMeta[b * 2 + 1]]++] = b;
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
        int o = b * STRIDE, hidden = boxMeta[b * 2];
        float x0 = boxes[o], y0 = boxes[o + 1], z0 = boxes[o + 2], x1 = boxes[o + 3], y1 = boxes[o + 4], z1 = boxes[o + 5];
        int vertices = 0;
        for (int face = 0; face < 6; face++) {
            if ((hidden >> face & 1) != 0) {
                continue;
            }
            // The open bits' faces in model-local axes: 4 (west, +u) is -x, 5 (east, -u) is +x.
            switch (face) {
                case 0 -> quad(out, o, face, 0, -1, 0, lx, ly, lz, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
                case 1 -> quad(out, o, face, 0, 1, 0, lx, ly, lz, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0);
                case 2 -> quad(out, o, face, 0, 0, -1, lx, ly, lz, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0);
                case 3 -> quad(out, o, face, 0, 0, 1, lx, ly, lz, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1);
                case 4 -> quad(out, o, face, -1, 0, 0, lx, ly, lz, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1);
                default -> quad(out, o, face, 1, 0, 0, lx, ly, lz, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0);
            }
            vertices += 4;
        }
        return vertices;
    }

    /**
     * A quad by its corners, counter-clockwise seen from outside, its texture in blocks by where each corner lies in
     * the face's plane (v down the sides), so the repeated texture runs on across neighbours; each corner's grey
     * spread from the box's cube's 8 corners by where it lies in that cube.
     */
    private static void quad(VertexConsumer out, int o, int face, float nx, float ny, float nz, float lx, float ly,
                             float lz, float... p) {
        int light = LightTexture.FULL_BRIGHT, overlay = OverlayTexture.NO_OVERLAY;
        float cx = boxes[o + 6], cy = boxes[o + 7], cz = boxes[o + 8], side = boxes[o + 9];
        for (int c = 0; c < 12; c += 3) {
            float u = nx != 0 ? p[c + 2] : p[c], v = ny != 0 ? p[c + 2] : -p[c + 1];
            float fx = clamp((p[c] - cx) / side), fy = clamp((p[c + 1] - cy) / side), fz = clamp((p[c + 2] - cz) / side);
            float g00 = lerp(boxes[o + 10], boxes[o + 11], fx), g10 = lerp(boxes[o + 12], boxes[o + 13], fx),
                    g01 = lerp(boxes[o + 14], boxes[o + 15], fx), g11 = lerp(boxes[o + 16], boxes[o + 17], fx);
            float g = lerp(lerp(g00, g10, fy), lerp(g01, g11, fy), fz) * FACE_SHADE[face];
            int grey = Math.max(0, Math.min(255, (int) (255 * g)));
            out.addVertex(p[c] - lx, p[c + 1] - ly, p[c + 2] - lz, 0xFF000000 | grey << 16 | grey << 8 | grey, u, v,
                    overlay, light, nx, ny, nz);
        }
    }

    private static float clamp(float x) {
        return Math.max(0, Math.min(1, x));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
