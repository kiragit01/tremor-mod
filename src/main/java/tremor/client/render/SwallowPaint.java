package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;
import tremor.client.awakening.AwakeningGround;
import tremor.core.math.Vec3;
import tremor.core.shape.AwakeningField;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.SwallowInside;
import tremor.core.shape.SwallowShape;
import tremor.core.shape.SwallowStain;

import java.util.List;

/**
 * The inside of a hill swallowing a player ({@link SwallowInside}): the faces of its copies near the player are painted
 * over in dabs, with black ({@link SwallowInside#EATEN}) or with the creature's hide ({@link SwallowInside#FLESH}, the
 * texture {@code tremor:block/swallow_hide}), until each face is wholly painted and drawn as the paint alone; seen
 * from inside a copy (the player's eyes under the hill) the same, turned inside out as the copy is
 * ({@link VertexList#emitInside}). Only whole opaque blocks get dabs; another block (a path, a slab) only darkens when
 * eaten, and the plants on the ground darken with the face they stand on. The paint heals the way it came as the hill
 * settles ({@link AwakeningGround#insideShare}). The dabs are cut face by face (by default), or are free blots on one
 * grid over the whole hill ({@link SwallowBlots}), crossing the copies' edges.
 * <p>
 * The look {@link SwallowShape#OPENS} paints too, whatever the inside: the floor of its hole goes black in dabs as it
 * opens, and every copy under it when it closes over the player; the lips show the layers under the ground in the
 * copies of their stacks, the ground's own block in the top two, deepslate in the next two and black below, a copy more
 * or less here and there. The inside's dabs come over those as over any copy.
 * For {@link DeformationRenderer#draw}; render thread only.
 */
final class SwallowPaint {
    /** What a face is painted with: black, the creature's hide, deepslate; and none (the copy's own block). */
    private static final int BLACK = 0, HIDE = 1, DEEPSLATE = 2, BOG = 3, NONE = -1;
    private static final ResourceLocation[] SPRITES = {
            new ResourceLocation(Tremor.MODID, "block/swallow_hide"),
            new ResourceLocation(Tremor.MODID, "block/swallow_hide"),
            new ResourceLocation("block/deepslate"),
            new ResourceLocation(Tremor.MODID, "block/swallow_bog")};
    /** The layers a column's paint goes into: the first of these its block has. */
    private static final List<RenderType> LAYERS = List.of(RenderType.solid(), RenderType.cutoutMipped(),
            RenderType.cutout(), RenderType.translucent(), RenderType.tripwire());
    /**
     * A column the hill raises less than this (blocks) is painted no further than its share of it, so ground the hill
     * is only reaching gets a few specks and no more, and the paint grows and heals with the hill.
     */
    private static final double FULL_HILL = 0.4;
    /** How far a dab lies out of its face (blocks), and how much farther in than the face a dab seen from inside. */
    private static final float DAB_LIFT = 0.0015f, DAB_INSET = 0.006f;
    /**
     * {@link SwallowShape#OPENS}: the floor of its hole goes black as the hole's edge passes it, half way when the
     * edge is over the column's middle and wholly this much (blocks) further on; and not before its copy has risen out
     * of the ground (from this share of the swallowing on, a little later by chance, over this share of it).
     */
    private static final double FLOOR_EDGE = 0.15, FLOOR_FROM = 0.06, FLOOR_OVER = 0.15;
    /** A face's corner and its two axes, the first crossed with the second its outward normal, by Direction ordinal. */
    private static final float[][] ORIGIN = {{0, 0, 0}, {0, 1, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, 0}, {1, 0, 1}};
    private static final float[][] AXIS_A = {{1, 0, 0}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final float[][] AXIS_B = {{0, 0, 1}, {1, 0, 0}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0}};

    private static int inside = SwallowInside.PLAIN, blots = SwallowBlots.BLOCKS;
    private static boolean opens;
    private static double seconds, share, focusX, focusZ, seed, progressNow;
    /** Each paint's sprite corners: u0, v0, u1, v1. */
    private static final float[][] uv = new float[SPRITES.length][4];
    /** The level's shade of each face, by Direction ordinal. */
    private static final float[] shade = new float[6];
    /** This copy's paint over its base on each face, how far it is, and each face's key. */
    private static final int[] over = new int[6];
    private static final double[] progress = new double[6];
    private static final long[] keys = new long[6];
    private static final int[] dabs = new int[4 * SwallowInside.MAX_DABS];
    /** The free blots' ink of each face of this copy, 16 rows of 16 bits a face. */
    private static final int[] rows = new int[6 * SwallowInside.GRID];
    /** The blots that can touch each face of the grid, kept: they are the grid's, the same every frame. */
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<SwallowBlots.Face> FACES =
            new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    private static final int MAX_FACES = 1 << 16;
    /** The bog's stain on each face, what of it stays the same while it lasts ({@link SwallowStain#face}), and its focus. */
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<float[]> STAINS =
            new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    private static double stainX = Double.NaN, stainZ = Double.NaN;

    private SwallowPaint() {
    }

    /** Sets the frame up for the hill {@code field} swallowing a player (null if none); whether anything is painted. */
    static boolean frame(AwakeningField field, ClientLevel level) {
        inside = field == null ? SwallowInside.PLAIN : AwakeningGround.inside();
        opens = field != null && AwakeningGround.look() == SwallowShape.OPENS;
        if (inside == SwallowInside.PLAIN && !opens || !(AwakeningGround.insideShare() > 0)) {
            inside = SwallowInside.PLAIN;
            opens = false;
            return false;
        }
        blots = AwakeningGround.blots();
        seconds = AwakeningGround.insideSeconds();
        share = AwakeningGround.insideShare();
        progressNow = AwakeningGround.insideProgress();
        Vec3 focus = field.swellCenter();
        focusX = focus.x();
        focusZ = focus.z();
        seed = SwallowShape.seed(focusX, focusZ);
        sprites(level);
        return true;
    }

    /** The paints' corners in the block atlas and the level's shade of each face, for {@link #quad}. */
    private static void sprites(ClientLevel level) {
        TextureAtlas atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        for (int i = 0; i < SPRITES.length; i++) {
            TextureAtlasSprite sprite = atlas.getSprite(SPRITES[i]);
            uv[i][0] = sprite.getU0();
            uv[i][1] = sprite.getV0();
            uv[i][2] = sprite.getU1();
            uv[i][3] = sprite.getV1();
        }
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
    }

    /** {@link SwallowShape#BOG}: the bog reaches no farther than this (blocks from the feet), looked for this far up or down. */
    private static final int BOG_REACH = 7, BOG_UP = 3, BOG_DOWN = 4;

    /**
     * {@link SwallowShape#BOG}: no hill, the ground round the swallowed player goes to a black bog where it lies, slopes
     * and steps too ({@link SwallowShape#bog}), in dabs on the faces of the real blocks, with the bog's own near-black
     * texture; the player sinks into it (the quicksand: real blocks drawn as they were). It heals in dabs as the
     * swallowing settles. {@code cam*} the camera; returns the vertices emitted. Render thread only.
     */
    static int bog(MultiBufferSource.BufferSource out, ClientLevel level, double camX, double camY, double camZ) {
        if (level == null) {
            return 0;
        }
        int n = 0;
        if (SwallowShape.isBog(AwakeningGround.look()) && AwakeningGround.insideShare() > 0) {
            n += bog(out, level, camX, camY, camZ, AwakeningGround.insideFocus(), AwakeningGround.insideSeconds(),
                    AwakeningGround.insideShare(), AwakeningGround.look() == SwallowShape.BOG);
        }
        // The puddles a player taken by the bog comes back out of after another outcome than a victory.
        double now = level.getGameTime() + Minecraft.getInstance().getPartialTick();
        for (tremor.network.TremorPuddlePayload puddle : tremor.client.awakening.ClientPuddles.all()) {
            double share = tremor.client.awakening.ClientPuddles.share(puddle, now);
            if (share > 0) {
                n += bog(out, level, camX, camY, camZ, new Vec3(puddle.x(), puddle.y(), puddle.z()),
                        (now - puddle.start()) / 20, share, true);
            }
        }
        return n;
    }

    /** One bog: {@code focus} the feet it spreads from, {@code stain} one stain or else dabs face by face. */
    private static int bog(MultiBufferSource.BufferSource out, ClientLevel level, double camX, double camY,
                           double camZ, Vec3 focus, double secondsNow, double shareNow, boolean stain) {
        sprites(level);
        VertexConsumer solid = out.getBuffer(RenderType.solid());
        int fx = net.minecraft.util.Mth.floor(focus.x()), fy = net.minecraft.util.Mth.floor(focus.y() - 1e-3);
        int fz = net.minecraft.util.Mth.floor(focus.z());
        int span = 2 * BOG_REACH + 3;
        int[] tops = new int[span * span];
        net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int i = 0; i < span; i++) {
            for (int j = 0; j < span; j++) {
                tops[i * span + j] = top(level, fx - BOG_REACH - 1 + i, fy, fz - BOG_REACH - 1 + j, pos);
            }
        }
        int n = 0;
        for (int i = 1; i < span - 1; i++) {
            for (int j = 1; j < span - 1; j++) {
                int x = fx - BOG_REACH - 1 + i, z = fz - BOG_REACH - 1 + j, top = tops[i * span + j];
                double distance = Math.hypot(x + 0.5 - focus.x(), z + 0.5 - focus.z());
                if (top == Integer.MIN_VALUE || distance > BOG_REACH) {
                    continue;
                }
                double column = SwallowInside.chance(SwallowInside.key(x, 0, z, 0, 7));
                double covered = 0;
                for (Direction d : Direction.values()) {
                    if (d == Direction.DOWN) {
                        continue;
                    }
                    // The top face, and the side faces down to the neighbour's ground (a step, a slope).
                    int low = top;
                    if (d != Direction.UP) {
                        int next = tops[(i + d.getStepX()) * span + j + d.getStepZ()];
                        low = next == Integer.MIN_VALUE ? top - 2 : Math.max(top - 2, next + 1);
                    }
                    for (int y = top; y >= low; y--) {
                        int f = d.ordinal();
                        long key = SwallowInside.key(x, y, z, 0, f);
                        int inked = 0;
                        double p;
                        if (stain) {
                            if (STAINS.size() > MAX_FACES || stainX != focus.x() || stainZ != focus.z()) {
                                STAINS.clear();
                                stainX = focus.x();
                                stainZ = focus.z();
                            }
                            int fx2 = x, fy2 = y, fz2 = z, face = f;
                            float[] kept = STAINS.computeIfAbsent(key, k -> SwallowStain.face(fx2, fy2, fz2, face,
                                    focus.x(), focus.z()));
                            inked = SwallowStain.mask(kept, secondsNow, shareNow, rows, 0);
                            p = inked == 256 ? 1 : inked > 0 ? 0.5 : 0;
                        } else {
                            p = Math.min(shareNow, SwallowShape.bog(secondsNow, distance, SwallowInside.chance(key),
                                    column));
                        }
                        if (d == Direction.UP) {
                            covered = stain ? inked / 256.0 : Math.max(0, p);
                        }
                        if (!(p > 0)) {
                            continue;
                        }
                        int light = net.minecraft.client.renderer.LevelRenderer.getLightColor(level,
                                pos.set(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ()));
                        float bx = (float) (x - camX), by = (float) (y - camY), bz = (float) (z - camZ);
                        float lift = DAB_LIFT * Math.max(1f, (float) Math.sqrt(bx * bx + by * by + bz * bz)
                                / DeformationRenderer.GROW_DISTANCE);
                        if (stain && p < 1) {
                            int count = SwallowBlots.rects(rows, 0, dabs);
                            for (int k = 0; k < count; k++) {
                                int o = 4 * k;
                                n += quad(solid, BOG, f, dabs[o], dabs[o + 1], dabs[o + 2], dabs[o + 3], bx, by, bz, 1,
                                        0, lift, light, false, 0, shade, key);
                            }
                            continue;
                        }
                        if (p >= 1) {
                            n += quad(solid, BOG, f, 0, 0, 16, 16, bx, by, bz, 1, 0, lift, light, false, 0, shade, key);
                            continue;
                        }
                        int count = SwallowInside.dabs(key, p, f >= 2, dabs);
                        for (int k = 0; k < count; k++) {
                            int o = 4 * k;
                            n += quad(solid, BOG, f, dabs[o], dabs[o + 1], dabs[o + 2], dabs[o + 3], bx, by, bz, 1, 0,
                                    lift, light, false, 0, shade, key);
                        }
                    }
                }
                if (covered > 0) {
                    n += plant(out, level, pos.set(x, top + 1, z), camX, camY, camZ, covered);
                }
            }
        }
        return n;
    }

    /**
     * A plant standing on the bog goes black with it: drawn again over itself, its colour taken down by the share of
     * the face under it that is black ({@code covered}). Returns the vertices emitted (a rough count).
     */
    private static int plant(MultiBufferSource.BufferSource out, ClientLevel level,
                             net.minecraft.core.BlockPos pos, double camX, double camY, double camZ, double covered) {
        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.isSolidRender(level, pos) || !state.getFluidState().isEmpty()
                || state.getRenderShape() != net.minecraft.world.level.block.RenderShape.MODEL) {
            return 0;
        }
        com.mojang.blaze3d.vertex.PoseStack pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(pos.getX() - camX, pos.getY() - camY, pos.getZ() - camZ);
        RenderType type = net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(state);
        float dim = (float) (1 - covered);
        VertexConsumer dark = new Dimmed(out.getBuffer(type), dim);
        Minecraft.getInstance().getBlockRenderer().renderBatched(state, pos, level, pose, dark, false,
                net.minecraft.util.RandomSource.create(state.getSeed(pos)),
                net.minecraftforge.client.model.data.ModelData.EMPTY, type);
        return 4;
    }

    /** Passes vertices on with their colour taken down by a factor (a plant going black with the bog). */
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
            to.defaultColor(r, g, b, a);
        }

        @Override
        public void unsetDefaultColor() {
            to.unsetDefaultColor();
        }
    }

    /**
     * The top block of the ground of column {@code x, z} near {@code nearY}: the first solid one from a few above down
     * to a few below (the quicksand counts: it is drawn as the block it was); or {@link Integer#MIN_VALUE}.
     */
    private static int top(ClientLevel level, int x, int nearY, int z, net.minecraft.core.BlockPos.MutableBlockPos pos) {
        for (int y = nearY + BOG_UP; y >= nearY - BOG_DOWN; y--) {
            net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos.set(x, y, z));
            if (state.isSolidRender(level, pos) || state.is(tremor.block.TremorBlocks.QUICKSAND.get())) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** Whether the copies of {@code col}, a column of the swallowing hill, are painted this frame. */
    static boolean paints(Column col) {
        return !col.fill && (opens || inside != SwallowInside.PLAIN
                && Math.hypot(col.cx - focusX, col.cz - focusZ) <= SwallowInside.REACH);
    }

    /**
     * Emits copy {@code k} of the stack of {@code col} at {@code (x, y, z)} from the camera, grown by {@code grow}, its
     * {@code layer}'s mesh painted as far as it is now, and inside out as well if the camera is in it
     * ({@code cameraIn}, with the shading of {@link VertexList#emitInside}); {@code hill} is how high the hill alone
     * raises the column. Returns the vertices emitted.
     */
    static int emit(VertexConsumer out, RenderType layer, VertexList mesh, Column col, int k, float x, float y, float z,
                    float grow, float[] insideShade, boolean cameraIn, double hill) {
        double dx = col.cx - focusX, dz = col.cz - focusZ, distance = Math.hypot(dx, dz);
        double cap = Math.min(1, hill / FULL_HILL) * share;
        boolean floor = opens && SwallowShape.floor(dx, dz, seed);
        peak(col, hill);
        int base = base(col, k, floor);
        int full = 0;
        double most = 0;
        for (int f = 0; f < 6; f++) {
            long key = SwallowInside.key(col.x, col.y, col.z, k, f);
            keys[f] = key;
            double chance = SwallowInside.chance(key);
            int paint = inside == SwallowInside.FLESH ? HIDE : BLACK;
            double p = Math.min(cap, painted(col, distance, chance));
            if (floor && k == 0) {
                // The hole's floor parting: black as the hole's edge passes it.
                double parting = parting(dx, dz, distance, chance);
                if (parting >= p) {
                    paint = BLACK;
                    p = parting;
                }
            }
            over[f] = paint;
            progress[f] = p;
            most = Math.max(most, p);
            if (p >= 1) {
                full |= 1 << f;
            }
        }
        if (base == NONE && !col.cube) {
            // Not a whole block: its faces are not the voxel's, so no dabs; eaten, it darkens as a whole.
            float dim = inside == SwallowInside.EATEN || floor ? (float) (1 - most) : 1;
            mesh.emit(out, x, y, z, grow, dim);
            int n = mesh.size();
            if (cameraIn) {
                n += mesh.emitInside(out, x, y, z, insideShade, 0);
            }
            return n;
        }
        // Free blots: the copy paints as the voxel k below its column, so the grid runs on over the hill's surface.
        boolean free = blots == SwallowBlots.FREE && inside != SwallowInside.PLAIN && !(floor && k == 0);
        if (free) {
            int lx = col.x - col.axis.getStepX() * k, ly = col.y - col.axis.getStepY() * k;
            int lz = col.z - col.axis.getStepZ() * k;
            if (FACES.size() > MAX_FACES) {
                FACES.clear();
            }
            full = 0;
            for (int f = 0; f < 6; f++) {
                final int face = f;
                SwallowBlots.Face blotted = FACES.computeIfAbsent(SwallowInside.key(lx, ly, lz, 0, f),
                        key -> SwallowBlots.face(lx, ly, lz, face));
                int inked = SwallowBlots.mask(blotted, inside, seconds, focusX, focusZ, col.paintPeak, cap, rows,
                        SwallowInside.GRID * f);
                progress[f] = inked == SwallowInside.GRID * SwallowInside.GRID ? 1 : inked > 0 ? 0.5 : 0;
                full |= progress[f] >= 1 ? 1 << f : 0;
            }
        }
        int n = 0;
        if (base == NONE) {
            n += mesh.emitCulled(out, x, y, z, full, grow);
            if (cameraIn) {
                n += mesh.emitInside(out, x, y, z, insideShade, full);
            }
        }
        if (layer != layer(col)) {
            return n; // the paint goes once, with the first layer of the block
        }
        float s = 1 + 2 * grow, c = 0.5f - 0.5f * s;
        int light = mesh.light();
        float lift = DAB_LIFT * Math.max(1f, (float) Math.sqrt(x * x + y * y + z * z)
                / DeformationRenderer.GROW_DISTANCE);
        float pull = 2 * VertexList.INSET_HALF;
        int grid = SwallowInside.GRID;
        for (int f = 0; f < 6; f++) {
            double p = progress[f];
            int face = p >= 1 ? over[f] : base;
            if (face != NONE) {
                n += quad(out, face, f, 0, 0, grid, grid, x, y, z, s, c, 0, light, false, 0, insideShade, keys[f]);
                if (cameraIn) {
                    n += quad(out, face, f, 0, 0, grid, grid, x, y, z, s, c, 0, light, true, pull, insideShade,
                            keys[f]);
                }
            }
            if (p > 0 && p < 1) {
                int count = free ? SwallowBlots.rects(rows, SwallowInside.GRID * f, dabs)
                        : SwallowInside.dabs(keys[f], p, f >= 2, dabs);
                for (int i = 0; i < count; i++) {
                    int o = 4 * i;
                    n += quad(out, over[f], f, dabs[o], dabs[o + 1], dabs[o + 2], dabs[o + 3], x, y, z, s, c, lift,
                            light, false, 0, insideShade, keys[f]);
                    if (cameraIn) {
                        n += quad(out, over[f], f, dabs[o], dabs[o + 1], dabs[o + 2], dabs[o + 3], x, y, z, s, c, 0,
                                light, true, pull + DAB_INSET, insideShade, keys[f]);
                    }
                }
            }
        }
        return n;
    }

    /**
     * What copy {@code k} of {@code col} is drawn as before any dabs: its own block ({@link #NONE}), or for the look
     * {@link SwallowShape#OPENS} the layer under the ground it shows (on the {@code floor} of its hole, black once it
     * fills up; its top copy goes black in dabs as the hole opens).
     */
    private static int base(Column col, int k, boolean floor) {
        if (!opens || k == 0) {
            return NONE;
        }
        if (floor && progressNow >= SwallowShape.CLOSE) {
            return BLACK; // the hole filling up over the player; before, a lip not yet fallen back shows its layers
        }
        double chance = SwallowInside.chance(SwallowInside.key(col.x, col.y, col.z, 0, 7));
        int deepslate = chance < 0.25 ? 3 : 2, black = chance > 0.7 ? 3 : 4;
        return k < deepslate ? NONE : k < black ? DEEPSLATE : BLACK;
    }

    /**
     * How bright the plants on top of {@code col} are drawn (riding on its highest copy): eaten, they go black with the
     * face they stand on; on the hide, dark; on the floor of the hole of {@link SwallowShape#OPENS}, black.
     */
    static float decoShade(Column col, double hill) {
        double dx = col.cx - focusX, dz = col.cz - focusZ;
        long key = SwallowInside.key(col.x, col.y, col.z, 0, Direction.UP.ordinal());
        double chance = SwallowInside.chance(key);
        peak(col, hill);
        double p = Math.min(Math.min(1, hill / FULL_HILL) * share, painted(col, Math.hypot(dx, dz), chance));
        if (opens && SwallowShape.floor(dx, dz, seed)) {
            return (float) (1 - Math.max(p, parting(dx, dz, Math.hypot(dx, dz), chance)));
        }
        return (float) (1 - p * (inside == SwallowInside.EATEN ? 1 : 0.65));
    }

    /**
     * How far the floor of the hole of {@link SwallowShape#OPENS} has gone black at {@code dx, dz} from the player's
     * feet ({@code distance} across, {@code chance} the face's own): as far as the hole's edge has passed it, and not
     * before its copy is out of the ground.
     */
    private static double parting(double dx, double dz, double distance, double chance) {
        double edge = 0.5 + 0.5 * (SwallowShape.hole(progressNow, Math.atan2(dz, dx), seed) - distance) / FLOOR_EDGE;
        double time = (progressNow - FLOOR_FROM - 0.4 * FLOOR_OVER * chance) / FLOOR_OVER;
        return Math.max(0, Math.min(1, Math.min(edge, time))) * share;
    }

    /** Notes the highest the hill has raised {@code col} in this swallowing ({@link Column#paintPeak}). */
    private static void peak(Column col, double hill) {
        int event = AwakeningGround.insideEvent();
        if (col.paintEvent != event) {
            col.paintEvent = event;
            col.paintPeak = 0;
        }
        col.paintPeak = Math.max(col.paintPeak, hill);
    }

    /**
     * How far a face of {@code col} ({@code distance} from the player across, {@code chance} its own) is painted by the
     * inside: by the time, or by how high the hill has raised its column, whichever is further.
     */
    private static double painted(Column col, double distance, double chance) {
        return Math.max(SwallowInside.progress(inside, seconds, distance, chance),
                SwallowInside.raised(inside, col.paintPeak, distance, chance));
    }

    /** The layer {@code col}'s paint goes into: the first of {@link #LAYERS} its block is drawn in. */
    private static RenderType layer(Column col) {
        for (RenderType type : LAYERS) {
            if (col.meshes.containsKey(type)) {
                return type;
            }
        }
        return null;
    }

    /**
     * One rectangle of {@code paint}, {@code [a0, a1] x [b0, b1]} in texels on face {@code f} of the voxel at
     * {@code (x, y, z)} from the camera: grown as the copy is ({@code s}, {@code c}) and lifted {@code lift} out of the
     * face, or seen from inside ({@code in}: turned the other way, pulled {@code pull} toward the middle as
     * {@link VertexList#emitInside} pulls a face, shaded as it shades one). Black; or the texels of the hide or of
     * deepslate there, shaded as a face of a block that way is, the hide turned and mirrored by the face's {@code key}
     * (it wraps round), so the faces side by side do not repeat one picture.
     */
    private static int quad(VertexConsumer out, int paint, int f, int a0, int b0, int a1, int b1, float x, float y,
                            float z, float s, float c, float lift, int light, boolean in, float pull,
                            float[] insideShade, long key) {
        float[] o = ORIGIN[f], a = AXIS_A[f], b = AXIS_B[f];
        Direction dir = Direction.from3DDataValue(f);
        float nx = dir.getStepX(), ny = dir.getStepY(), nz = dir.getStepZ();
        int colour;
        if (paint == BLACK) {
            colour = 0xFF000000;
        } else {
            int g = Math.min(255, Math.round(255 * shade[f] * (in ? insideShade[f] : 1)));
            colour = 0xFF000000 | g << 16 | g << 8 | g;
        }
        int turn = paint == HIDE || paint == BOG ? (int) (key >>> 20 & 7) : 0;
        float[] t = uv[paint];
        for (int j = 0; j < 4; j++) {
            // Counter-clockwise seen from outside; the other way round from inside.
            int corner = in ? 3 - j : j;
            float ca = (corner == 1 || corner == 2 ? a1 : a0) / (float) SwallowInside.GRID;
            float cb = (corner >= 2 ? b1 : b0) / (float) SwallowInside.GRID;
            float px = o[0] + a[0] * ca + b[0] * cb, py = o[1] + a[1] * ca + b[1] * cb;
            float pz = o[2] + a[2] * ca + b[2] * cb;
            if (in) {
                px += (0.5f - px) * pull;
                py += (0.5f - py) * pull;
                pz += (0.5f - pz) * pull;
            } else {
                px = px * s + c + nx * lift;
                py = py * s + c + ny * lift;
                pz = pz * s + c + nz * lift;
            }
            float tu = (turn & 1) == 0 ? ca : 1 - cb, tv = (turn & 1) == 0 ? 1 - cb : ca;
            tu = (turn & 2) == 0 ? tu : 1 - tu;
            tv = (turn & 4) == 0 ? tv : 1 - tv;
            VertexList.put(out, px + x, py + y, pz + z, colour, t[0] + (t[2] - t[0]) * tu, t[1] + (t[3] - t[1]) * tv,
                    light, in ? -nx : nx, in ? -ny : ny, in ? -nz : nz);
        }
        return 4;
    }
}
