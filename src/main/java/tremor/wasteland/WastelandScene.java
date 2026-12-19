package tremor.wasteland;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.ticks.TickPriority;
import tremor.block.TremorBlocks;
import tremor.block.WastelandLayerBlock;
import tremor.fluid.TremorFluids;
import tremor.core.noise.PerlinNoise;
import tremor.core.shape.AbyssFunnel;
import tremor.core.shape.DrainedBed;
import tremor.core.shape.PoolEdge;

/**
 * The wasteland's ground: the plain with its patches and dunes (painted into new chunks), and the way out that forms
 * in front of the player when the wave appears ({@link Forming}): an abyss flush with the pool (a ragged funnel,
 * {@link AbyssFunnel}, its throat going down almost to the bottom of the world; the pillar of light over it is the client's,
 * {@code tremor.client.wasteland.AbyssLight}), and around it a wide shallow pool of black oil ({@code oil_bed}, sunk a
 * little into the plain) spreading out from the shaft's edge and running over it down the walls, whose inner part
 * lies over a deep basin of the oil. {@link #restoreRows} puts the plain back where the last one formed.
 */
public final class WastelandScene {
    /** The plain's top block. */
    public static final int TOP = 63;
    /** The shaft's floor: almost the bottom of the world, never seen. */
    static final int SHAFT_FLOOR = 2;
    /** The pool of oil reaches this far from the hole, its edge wandering in and out by up to POOL_RAGGED (blocks). */
    static final double POOL_OUTER = PoolEdge.OUTER;
    static final double POOL_RAGGED = PoolEdge.RAGGED;
    /** The deep basin under the pool reaches this far, wandering by up to BASIN_RAGGED. */
    static final double BASIN_OUTER = 34;
    static final double BASIN_RAGGED = 1.5;
    static final int BASIN_DEPTH = 14;
    /** Ticks the shaft takes to open from the top down; the oil starts spreading at SPREAD_START, at SPREAD_SPEED. */
    static final int SHAFT_TICKS = 30, SPREAD_START = 20;
    static final double SPREAD_SPEED = 4;
    /** The stain's spreading is timed from this far from the hole (blocks): where the shaft's edge was, before the funnel. */
    static final double SPREAD_FROM = 3;
    /** How wide the shore round the pool is, where the ground comes down to the oil (blocks). */
    static final double SHORE = 26;
    /**
     * Ground settles toward the oil at this many layers a tick: the stain spreads at {@value #SPREAD_SPEED} blocks a
     * second, so the settling front is a slope of 1.25 layers a block.
     */
    static final double SETTLE_RATE = 0.25;
    /** Nothing the way out forms or settles lies further than this from its hole (blocks). */
    public static final int AREA = (int) (POOL_OUTER + POOL_RAGGED + 1.5 + SHORE + 2);
    /** Within it, the heights everything the scene can touch lies between (the shaft and its walls aside: deeper). */
    private static final int LOW = TOP - BASIN_DEPTH - 1;
    private static final int HIGH = TOP + 4;

    /** The relief of the plain: its highest (blocks). */
    static final int RELIEF_MAX = 3;
    /** The layers of ground over the deepslate, as the dimension's generator lays them. */
    static final int GROUND_LAYERS = 5;
    /** Period of the patches of pale and pink ground (blocks). */
    private static final double PATCH_PERIOD = 50;
    /** Half the band, in noise units, over which one patch frays into the other: about 4 blocks across. */
    private static final double FRAY = 0.08;

    private WastelandScene() {
    }

    /**
     * The ground of the plain at a column: broad soft patches of pink and pale, like half-biomes, the border between
     * them dithered block by block over a band of a few blocks, so one patch frays into the other. Fixed, the same on
     * every visit.
     */
    public static boolean pale(int x, int z) {
        double n = PerlinNoise.noise(x / PATCH_PERIOD + 0.37, z / PATCH_PERIOD + 0.61, 13.7);
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        double dither = ((h >>> 11) * 0x1.0p-53 - 0.5) * 2 * FRAY;
        return n + dither > 0;
    }

    static BlockState groundAt(int x, int z) {
        return ground(pale(x, z));
    }

    private static BlockState ground(boolean pale) {
        return (pale ? TremorBlocks.WASTELAND_GROUND_PALE : TremorBlocks.WASTELAND_GROUND).get().defaultBlockState();
    }

    /** A layer block of the plain's ground, {@code layers} eighths high. */
    private static BlockState layer(boolean pale, int layers) {
        return (pale ? TremorBlocks.WASTELAND_LAYER_PALE : TremorBlocks.WASTELAND_LAYER).get().defaultBlockState()
                .setValue(WastelandLayerBlock.LAYERS, layers);
    }

    /**
     * The plain's relief at a column, in eighths of a block over the flat top: broad low dunes (up to about
     * {@value #RELIEF_MAX} blocks, some 70 blocks from crest to crest) with a little finer variation, gentle enough
     * that neighbouring columns differ by a layer or two. The pool levels its own ground as it spreads.
     */
    public static int relief(int x, int z) {
        double n = 0.5 + 0.6 * PerlinNoise.noise(x / 70.0 + 0.13, z / 70.0 + 0.71, 41.3)
                + 0.15 * PerlinNoise.noise(x / 21.0 + 0.57, z / 21.0 + 0.29, 77.9);
        double h = RELIEF_MAX * Math.max(0, Math.min(1, n));
        return (int) Math.round(h * 8);
    }

    /**
     * The plain as it was generated at height {@code y} of a column whose ground is pale or not and whose relief is
     * {@code eighths} ({@link #pale}, {@link #relief}: asked once a column, their noise being most of the cost):
     * deepslate, the ground's layers, then over the flat top ground and a layer up to the relief, else air.
     */
    private static BlockState plain(int y, boolean pale, int eighths) {
        if (y <= TOP) {
            return y > TOP - GROUND_LAYERS ? ground(pale) : Blocks.DEEPSLATE.defaultBlockState();
        }
        int over = y - TOP - 1;
        if (over < eighths / 8) {
            return ground(pale);
        }
        if (over == eighths / 8 && eighths % 8 != 0) {
            return layer(pale, eighths % 8);
        }
        return Blocks.AIR.defaultBlockState();
    }

    /** Puts the plain back in column (x, z) from {@code y0} up to {@code y1}. */
    private static void plainColumn(ServerLevel level, int x, int z, int y0, int y1, BlockPos.MutableBlockPos pos) {
        boolean pale = pale(x, z);
        int eighths = y1 > TOP ? relief(x, z) : 0;
        for (int y = y0; y <= y1; y++) {
            put(level, pos.set(x, y, z), plain(y, pale, eighths));
        }
    }

    /** Where a player stands on the plain at a column. */
    static double surface(int x, int z) {
        return TOP + 1 + relief(x, z) / 8.0;
    }

    /**
     * Paints the patches and the relief into a chunk of the wasteland as it is first generated (the flat generator
     * lays one block only): straight into its sections, no neighbour updates, then the heightmaps are primed again.
     * The relief only adds ground over sky-lit air, so the light stays right.
     */
    public static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
        if (!event.isNewChunk() || !(event.getLevel() instanceof ServerLevel level) || level.dimension() != Wasteland.KEY
                || !(event.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk chunk)) {
            return;
        }
        int baseX = chunk.getPos().getMinBlockX(), baseZ = chunk.getPos().getMinBlockZ();
        BlockState pink = TremorBlocks.WASTELAND_GROUND.get().defaultBlockState();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                boolean pale = pale(baseX + x, baseZ + z);
                int eighths = relief(baseX + x, baseZ + z);
                for (int y = TOP - GROUND_LAYERS + 1; y <= TOP + RELIEF_MAX + 1; y++) {
                    net.minecraft.world.level.chunk.LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
                    BlockState state = plain(y, pale, eighths);
                    BlockState old = section.getBlockState(x, y & 15, z);
                    if (state != old && (y > TOP ? old.isAir() : old == pink)) {
                        section.setBlockState(x, y & 15, z, state, false);
                    }
                }
            }
        }
        net.minecraft.world.level.levelgen.Heightmap.primeHeightmaps(chunk,
                java.util.EnumSet.allOf(net.minecraft.world.level.levelgen.Heightmap.Types.class));
        chunk.setUnsaved(true);
    }

    /**
     * Chunks of the wasteland loaded from disk this session but not yet checked against the plain: the dimension's
     * chunks are saved by the game, so a chunk may still hold an earlier run's pool, or a plain painted by an earlier
     * version of these rules, which met the plain painted now in a step of a whole block. Each is put back to the plain
     * once per session, a few a tick, through ordinary block writes (light and clients follow).
     */
    private static final java.util.ArrayDeque<Long> stale = new java.util.ArrayDeque<>();
    private static final Set<Long> checked = new HashSet<>();

    /** A chunk of the wasteland loaded from disk: to be checked against the plain ({@link #repaint}). */
    public static void onChunkLoadOld(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
        if (!event.isNewChunk() && event.getLevel() instanceof ServerLevel level && level.dimension() == Wasteland.KEY
                && checked.add(event.getChunk().getPos().toLong())) {
            stale.add(event.getChunk().getPos().toLong());
        }
    }

    public static void onServerStopped() {
        stale.clear();
        checked.clear();
    }

    /**
     * Puts a few stale chunks back to the plain, but not within the reach of any of the {@code spared} places {x, z,
     * reach}: the ways out forming and the ending pools of every live run, which are their scenes' own.
     */
    static void repaint(ServerLevel level, List<int[]> spared) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < 2 && !stale.isEmpty(); n++) {
            long chunk = stale.poll();
            int bx = net.minecraft.world.level.ChunkPos.getX(chunk) * 16, bz = net.minecraft.world.level.ChunkPos.getZ(chunk) * 16;
            if (!level.hasChunk(bx >> 4, bz >> 4)) {
                checked.remove(chunk); // checked when it loads again
                continue;
            }
            for (int x = bx; x < bx + 16; x++) {
                for (int z = bz; z < bz + 16; z++) {
                    if (spared(spared, x, z)) { // inside: put back as the way out began
                        continue;
                    }
                    plainColumn(level, x, z, SHAFT_FLOOR - 1, HIGH, pos);
                }
            }
        }
    }

    private static boolean spared(List<int[]> spared, int x, int z) {
        for (int[] at : spared) {
            if (Math.hypot(x - at[0], z - at[1]) <= at[2]) {
                return true;
            }
        }
        return false;
    }

    /**
     * The height of the surface at a column in eighths of a block over the bottom of the plain's top block (the oil's
     * bed counts 13/16), or NaN where it is the abyss or the oil running into it.
     */
    static double surfaceEighths(ServerLevel level, int x, int z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Down to the drained pool's terraces and oil ({@link Drain}); a crack in them is a hole, NaN.
        for (int y = HIGH; y >= TOP - DRAIN_DROP; y--) {
            BlockState state = level.getBlockState(pos.set(x, y, z));
            if (state.isAir() || state.is(Blocks.LIGHT)) {
                continue;
            }
            if (state.getBlock() instanceof WastelandLayerBlock) {
                return (y - TOP) * 8 + state.getValue(WastelandLayerBlock.LAYERS);
            }
            if (state.is(TremorBlocks.OIL_BED.get())) {
                return (y - TOP) * 8 + 6.5;
            }
            if (!state.getFluidState().isEmpty()) {
                return Double.NaN;
            }
            return (y - TOP) * 8 + 8;
        }
        return Double.NaN;
    }

    /**
     * Neighbouring columns within {@code radius} of (cx, cz) whose surfaces differ by more than {@code limit} eighths
     * (the abyss left out): how many pairs, and the worst few as text.
     */
    static String check(ServerLevel level, int cx, int cz, int radius, double limit) {
        int pairs = 0, bad = 0;
        List<double[]> worst = new ArrayList<>();
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int z = cz - radius; z <= cz + radius; z++) {
                if (Math.hypot(x - cx, z - cz) > radius || !level.hasChunk(x >> 4, z >> 4)) {
                    continue;
                }
                double h = surfaceEighths(level, x, z);
                for (int[] d : new int[][]{{1, 0}, {0, 1}}) {
                    if (!level.hasChunk((x + d[0]) >> 4, (z + d[1]) >> 4)) {
                        continue;
                    }
                    double g = surfaceEighths(level, x + d[0], z + d[1]);
                    if (Double.isNaN(h) || Double.isNaN(g)) {
                        continue;
                    }
                    pairs++;
                    if (Math.abs(h - g) > limit) {
                        bad++;
                        worst.add(new double[]{Math.abs(h - g), x, z, x + d[0], z + d[1]});
                    }
                }
            }
        }
        worst.sort((a, b) -> Double.compare(b[0], a[0]));
        StringBuilder text = new StringBuilder(String.format(java.util.Locale.ROOT,
                "%d of %d neighbouring pairs within %d of %d %d differ by more than %.0f eighths", bad, pairs, radius,
                cx, cz, limit));
        for (int i = 0; i < Math.min(5, worst.size()); i++) {
            double[] w = worst.get(i);
            text.append(String.format(java.util.Locale.ROOT, "; %.1f at %d %d / %d %d", w[0], (int) w[1], (int) w[2],
                    (int) w[3], (int) w[4]));
        }
        return text.toString();
    }

    /**
     * Puts the plain back over everything a way out formed around (cx, cz) could have touched, a row at a time from row
     * {@code from} (dx from the hole, {@code -AREA} to begin) while {@code budget} has time (all of it with none);
     * returns the next row, past {@link #AREA} once done.
     */
    static int restoreRows(ServerLevel level, int cx, int cz, int from, tremor.hollow.TickBudget budget) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int dx = from;
        for (; dx <= AREA && (budget == null || dx == from || budget.hasTime()); dx++) {
            for (int dz = -AREA; dz <= AREA; dz++) {
                if (Math.hypot(dx, dz) > AREA) {
                    continue;
                }
                int x = cx + dx, z = cz + dz;
                // Only the shaft and its walls go deeper than the basin.
                plainColumn(level, x, z, Math.hypot(dx, dz) <= AbyssFunnel.REACH + 2 ? SHAFT_FLOOR - 1 : LOW, HIGH, pos);
            }
        }
        return dx;
    }

    /**
     * A way out forming around the hole at (hx, hz), over ticks on the server: what nobody sees is put in place first,
     * a few rows a tick ({@link #layOut}: the walls of the shaft in ground, the basin of oil under the inner part of the
     * pool, under a lid of ground);
     * then the shaft opens from the top down over {@value #SHAFT_TICKS} ticks; from tick
     * {@value #SPREAD_START} the oil spreads outward from the shaft's edge, running over it, at {@value #SPREAD_SPEED} blocks a second, its edge
     * fraying (noise on the radius and a per-block hash, so single cells turn a moment before or after their
     * neighbours), with a few black drops along it. Ahead of the stain the ground settles toward the oil's level as
     * a gentle slope running outward with it ({@link #SETTLE_RATE}), never a step between neighbours: under the pool it sinks flat before the oil takes it, and round
     * the pool a shore forms ({@link #SHORE} blocks wide), the dunes coming gently down to a frayed beach of layers at
     * the oil's own level, mixed with ground on its outer side.
     */
    static final class Forming {
        /** The funnel opens nothing farther than this from the hole (blocks): its reach and a block more. */
        private static final double FUNNEL_OUT = AbyssFunnel.REACH + 1;
        final int hx, hz;
        /** The oil over the deep basin, packed at the plain's top: the cells the drop may open. */
        final Set<Long> lid = new HashSet<>();
        private final double phase;
        private final boolean basin;
        /**
         * While it is laid out ({@link #layOut}): the next row (dx from the hole), and the columns gathered so far, the
         * funnel's, the pool's and those that settle, in the order the rows came; null once laid out.
         */
        private int row = -AREA;
        private List<long[]> shaftCols = new ArrayList<>(), poolCols = new ArrayList<>();
        private List<int[]> settleCols = new ArrayList<>();
        /** The funnel's columns (packed x, z), the lowest height each is open down to now, and at the last. */
        private long[] shaft;
        private int[] shaftOpen, shaftFloor;
        /** The pool's columns, packed at the plain's top, sorted by the tick each turns at. */
        private long[] pool;
        private int[] poolTick;
        /**
         * The columns that settle (the pool's and the shore's), sorted by the tick each starts at: packed x/z, its
         * height now and to come in eighths of a block over the bottom of the plain's top block (8 = the flat plain,
         * 7 = a layer block at the oil's level), and the tick by which it has settled.
         */
        private long[] settle;
        private int[] height, target, start;
        private final List<Integer> settling = new ArrayList<>();
        private int next, nextSettle, ticks;

        /**
         * With {@code basin} false, no deep oil under the pool (the belly's ending drains it at once: none is wanted).
         * Nothing is laid till {@link #layOut}.
         */
        Forming(int hx, int hz, long seed, boolean basin) {
            this.hx = hx;
            this.hz = hz;
            this.phase = PoolEdge.phase(seed);
            this.basin = basin;
        }

        /**
         * Lays out what nobody sees, a row at a time while {@code budget} has time (all of it with none): the walls of
         * the shaft and the basin written, the funnel's, the pool's and the shore's columns gathered. True once it is
         * all laid out and the forming may {@link #tick}.
         */
        boolean layOut(ServerLevel level, tremor.hollow.TickBudget budget) {
            if (shaft != null) {
                return true;
            }
            int from = row;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (; row <= AREA && (budget == null || row == from || budget.hasTime()); row++) {
                layRow(level, row, pos);
            }
            if (basin) {
                // Each block of oil laid asks for a fluid tick of its own (the game's liquids do as they are placed),
                // six ticks on: some fifty thousand in all, for a basin where no oil can flow. These rows' are dropped.
                level.getFluidTicks().clearArea(new net.minecraft.world.level.levelgen.structure.BoundingBox(hx + from,
                        TOP - BASIN_DEPTH, hz - AREA, hx + row - 1, TOP - 1, hz + AREA));
            }
            if (row <= AREA) {
                return false;
            }
            finish();
            return true;
        }

        /** Lays out the row {@code dx} from the hole ({@link #layOut}). */
        private void layRow(ServerLevel level, int dx, BlockPos.MutableBlockPos pos) {
            BlockState deep = TremorBlocks.OIL.get().defaultBlockState();
            for (int dz = -AREA; dz <= AREA; dz++) {
                double r = Math.hypot(dx, dz);
                if (r > AREA) {
                    continue;
                }
                int x = hx + dx, z = hz + dz;
                int open = funnel(dx, dz);
                if (open > 0) {
                    shaftCols.add(new long[]{x, z, TOP + 1 - open});
                    continue;
                }
                // The funnel's walls: ground all the way down, so the basin never pours into it; on top of them the
                // oil's bed, whose oil runs over the edge.
                boolean wall = funnel(dx + 1, dz) > 0 || funnel(dx - 1, dz) > 0 || funnel(dx, dz + 1) > 0
                        || funnel(dx, dz - 1) > 0;
                if (wall) {
                    BlockState ground = groundAt(x, z);
                    for (int y = SHAFT_FLOOR; y < TOP; y++) {
                        put(level, pos.set(x, y, z), ground);
                    }
                }
                double angle = Math.atan2(dz, dx), edge = PoolEdge.outer(angle, phase);
                // The final edge wanders with the angle and frays cell by cell, so no run of it is straight.
                double outer = edge + (hash(x * 5, z * 11) - 0.5) * 1.6;
                int now = 8 + relief(x, z);
                if (r > outer) {
                    // From the smooth outline: the per-cell fraying of the edge would make the shore's slope jitter.
                    double beyond = r - edge;
                    if (beyond > SHORE) {
                        continue;
                    }
                    // The shore: a frayed beach one to two cells wide at the oil's level, mixed with ground on
                    // its outer side, then the dunes coming down to it.
                    int to;
                    if (beyond <= 1 + 0.6 * hash(x, z)) {
                        to = 7;
                    } else if (beyond <= 2.2) {
                        to = hash(z, x) < 0.5 ? 7 : 8;
                    } else {
                        double s = Math.min(1, (beyond - 2) / (SHORE - 2));
                        // Linear: an even slope of at most 24 layers over the shore's width, no steeper anywhere.
                        to = 8 + (int) Math.round((now - 8) * s);
                    }
                    if (to < now) {
                        // Done by the time the stain reaches the edge here: a gentle slope running outward with it.
                        settleCols.add(new int[]{x, z, now, to, settleTick(outer, angle)});
                    }
                    continue;
                }
                if (r <= BASIN_OUTER + BASIN_RAGGED * ragged(angle, phase + 5, 1.7)) {
                    lid.add(BlockPos.asLong(x, TOP, z));
                    for (int y = TOP - BASIN_DEPTH; basin && !wall && y < TOP; y++) {
                        // Shut in on every side, out of sight: nothing round it needs to hear of it.
                        if (level.getBlockState(pos.set(x, y, z)) != deep) {
                            level.setBlock(pos, deep, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                        }
                    }
                }
                int tick = turnTick(r, angle, x, z);
                poolCols.add(new long[]{BlockPos.asLong(x, TOP, z), tick});
                if (now > 8) {
                    settleCols.add(new int[]{x, z, now, 8, settleTick(r, angle)});
                }
            }
        }

        /** The columns gathered, in the order they go in ({@link #layOut}'s last step). */
        private void finish() {
            shaft = new long[shaftCols.size()];
            shaftOpen = new int[shaftCols.size()];
            shaftFloor = new int[shaftCols.size()];
            for (int i = 0; i < shaft.length; i++) {
                shaft[i] = BlockPos.asLong((int) shaftCols.get(i)[0], 0, (int) shaftCols.get(i)[1]);
                shaftOpen[i] = HIGH + 1;
                shaftFloor[i] = (int) shaftCols.get(i)[2];
            }
            poolCols.sort(Comparator.comparingLong(c -> c[1]));
            pool = new long[poolCols.size()];
            poolTick = new int[poolCols.size()];
            for (int i = 0; i < pool.length; i++) {
                pool[i] = poolCols.get(i)[0];
                poolTick[i] = (int) poolCols.get(i)[1];
            }
            settleCols.sort(Comparator.comparingDouble(c -> c[4] - (c[2] - c[3]) / SETTLE_RATE));
            int n = settleCols.size();
            settle = new long[n];
            height = new int[n];
            target = new int[n];
            start = new int[n];
            for (int i = 0; i < n; i++) {
                int[] c = settleCols.get(i);
                settle[i] = BlockPos.asLong(c[0], TOP, c[1]);
                height[i] = c[2];
                target[i] = c[3];
                start[i] = c[4];
            }
            shaftCols = poolCols = null;
            settleCols = null;
        }

        /**
         * The tick by which the ground this far from the hole at this angle has settled: a little before the stain
         * reaches it, smooth in space (no per-cell hash), so that neighbouring columns settle nearly together.
         */
        private int settleTick(double r, double angle) {
            double reach = r - SPREAD_FROM + 3 * ragged(angle, phase + 31, 4.7);
            return (int) Math.round(SPREAD_START + Math.max(0, reach) / SPREAD_SPEED * 20 - 8);
        }

        /** The tick the stain reaches a cell this far from the hole at this angle. */
        private int turnTick(double r, double angle, int x, int z) {
            double reach = r - SPREAD_FROM + 3 * ragged(angle, phase + 31, 4.7);
            return (int) Math.max(SPREAD_START, SPREAD_START + Math.round(Math.max(0, reach) / SPREAD_SPEED * 20
                    + (hash(x, z) - 0.5) * 8));
        }

        /** One tick of the forming; false once it is all formed. */
        boolean tick(ServerLevel level) {
            ticks++;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int i = 0; i < shaft.length; i++) {
                int x = BlockPos.getX(shaft[i]), z = BlockPos.getZ(shaft[i]);
                // Each column opens a little behind or ahead of the others, from the top down to its own floor.
                double share = Math.min(1, Math.max(0, (ticks + (hash(x, z) - 0.5) * 6) / SHAFT_TICKS));
                int target = Math.max(shaftFloor[i], (int) Math.round(HIGH + 1 - share * (HIGH + 1 - SHAFT_FLOOR)));
                for (int y = shaftOpen[i] - 1; y >= target; y--) {
                    // At the plain's top the neighbours hear of it: an oil bed beside it starts to run over the edge.
                    level.setBlock(pos.set(x, y, z), Blocks.AIR.defaultBlockState(),
                            y == TOP ? Block.UPDATE_ALL : Block.UPDATE_CLIENTS);
                }
                shaftOpen[i] = Math.min(shaftOpen[i], target);
            }
            while (nextSettle < settle.length
                    && start[nextSettle] - (height[nextSettle] - target[nextSettle]) / SETTLE_RATE <= ticks) {
                settling.add(nextSettle++);
            }
            for (int k = settling.size() - 1; k >= 0; k--) {
                int i = settling.get(k);
                // A cell the oil has already taken settles no further (a high dune by the shaft is taken early).
                if (level.getBlockState(pos.set(BlockPos.getX(settle[i]), TOP, BlockPos.getZ(settle[i])))
                        .is(TremorBlocks.OIL_BED.get())) {
                    settling.remove(k);
                    continue;
                }
                // A steady slope of SETTLE_SLOPE layers a block running outward with the stain: SETTLE_RATE a tick.
                int aim = Math.max(target[i], Math.min(height[i],
                        target[i] + (int) Math.floor((start[i] - ticks) * SETTLE_RATE)));
                if (aim < height[i]) {
                    height[i] = aim;
                    column(level, BlockPos.getX(settle[i]), BlockPos.getZ(settle[i]), height[i], pos);
                }
                if (height[i] <= target[i]) {
                    settling.remove(k);
                }
            }
            BlockState bed = TremorBlocks.OIL_BED.get().defaultBlockState();
            int turned = 0;
            while (next < pool.length && poolTick[next] <= ticks) {
                long cell = pool[next++];
                int x = BlockPos.getX(cell), z = BlockPos.getZ(cell);
                for (int y = HIGH; y > TOP; y--) {
                    put(level, pos.set(x, y, z), Blocks.AIR.defaultBlockState());
                }
                level.setBlock(pos.set(x, TOP, z), bed, Block.UPDATE_CLIENTS);
                // A bed at the open edge starts its oil running down the shaft.
                for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    if (level.getBlockState(pos.set(x, TOP, z).move(side)).isAir()) {
                        level.scheduleTick(pos.set(x, TOP, z), TremorFluids.OIL.get(),
                                TremorFluids.OIL.get().getTickDelay(level));
                        break;
                    }
                }
                if (turned++ % 6 == 0) {
                    level.sendParticles(ParticleTypes.SQUID_INK, x + 0.5, TOP + 1.0, z + 0.5, 2, 0.3, 0.05, 0.3, 0.02);
                }
            }
            return next < pool.length || nextSettle < settle.length || !settling.isEmpty() || ticks < SHAFT_TICKS + 4;
        }

        /** How many cells down from the plain's top the funnel opens the column {@code dx, dz} from the hole (0: none). */
        private int funnel(int dx, int dz) {
            if (dx * dx + dz * dz > FUNNEL_OUT * FUNNEL_OUT) {
                return 0; // past the widest tear of its rim nothing is open (AbyssFunnel.REACH): no noise asked
            }
            return AbyssFunnel.depth(dx, dz, phase, hash((hx + dx) * 3, (hz + dz) * 7), TOP + 1 - SHAFT_FLOOR);
        }
    }

    /**
     * The drained pool's oil reaches a share of its old reach ({@link #drainedOuter}) and lies this many blocks lower: the ring it left steps down to it in three terraces a block each, the old
     * shore a bank of nearly two blocks over them, stained up to where the oil stood.
     */
    static final int DRAIN_DROP = 4;
    /** Pools of oil left in the hollows of the upper terraces: at least this many, at most twice as many. */
    static final int DRAIN_POOLS = 5;
    /** Streaks of oil left in the ring, running down it into cracks: at least this many, at most twice as many. */
    static final int DRAIN_STREAKS = 14;

    /** How far the drained pool's oil reaches from the hole at this angle ({@link DrainedBed#outer}). */
    public static double drainedOuter(double angle, double phase) {
        return DrainedBed.outer(angle, phase);
    }

    /** The drained lake's terrace at a cell and how far across it ({@link DrainedBed#tide}). */
    static double tide(double r, double angle, int x, int z, double phase) {
        return DrainedBed.tide(r, angle, x, z, phase);
    }

    /**
     * The pool {@link Forming} made round the hole at (hx, hz) with {@code seed}, drained down into the tunnels under
     * it (the oil that chased the player there), out of sight (under the black, or while the player is still in the
     * Depth's cave): its oil lies {@value #DRAIN_DROP} blocks lower and only out to {@link #drainedOuter}; the ring it
     * left is soaked ground in three ragged terraces stepping down to it, the old shore a step above them; streaks of
     * oil left in the ring run down into cracks, where it pours away; pools of it lie left in hollows of the terraces;
     * the terraces' tops lie in tide bands ({@link #tideBands}), wet and black by the oil, drying toward the old shore, a
     * broken dark line at the foot of each step; the funnel in the middle stays open, the oil running over its rim. No
     * oil is left under the ring (the basin's there is earth now), so no crack lets any in. {@link #restoreRows} puts all
     * of it back. The bed lies still: nothing of the oil moves on it once the player is there.
     * <p>
     * Done a few rows a tick ({@link #step}: done at once it was a server tick of 60 to 90 ms): the funnel's rim
     * lowered, the bed measured row by row, the old shore beside it, the heights made gentle (one step), the bed placed
     * row by row (each cell its own column, whatever the order), then the cracks and the pools. The pool's fluid ticks
     * are held back meanwhile ({@link #hold}): done at once, every tick its changes asked for came due on the drained
     * bed; over ticks the old bed and basin beside a drained row would pour their oil out over it.
     */
    static final class Drain {
        private static final int RIM = 0, MEASURE = 1, SHORE_ROWS = 2, RELAX = 3, PLACE = 4, CRACKS = 5, DONE = 6;
        private final int hx, hz;
        private final long seed;
        private final double phase;
        private final int size = 2 * AREA + 1, lake = TOP - DRAIN_DROP;
        /**
         * The bed's surface at each cell in eighths over the lake floor block's bottom ({@link DrainedBed#height}), made
         * as gentle as the plain round it ({@link DrainedBed#relax}): the oil and the old shore hold it.
         */
        private final int[] height = new int[size * size];
        private final double[] tides = new double[height.length];
        private final boolean[] fixed = new boolean[height.length];
        private final List<BlockPos> running = new ArrayList<>();
        /** The step it is at, the next row of it; each step's time so far (ns), the ticks in all, the longest. */
        private int step = RIM, row;
        private final long[] nanos = new long[DONE];
        private int ticks;
        private long longest;
        /** The pool's fluid ticks held back while it drains ({@link #hold}), in their order. */
        private final List<Held> held = new ArrayList<>();

        private record Held(BlockPos pos, Fluid fluid, int delay, TickPriority priority) {
        }

        /** Begun in the tick the pool formed, as it was done at once: the pool's fluid ticks held from here. */
        Drain(ServerLevel level, int hx, int hz, long seed) {
            this.hx = hx;
            this.hz = hz;
            this.seed = seed;
            this.phase = PoolEdge.phase(seed);
            java.util.Arrays.fill(height, Integer.MIN_VALUE);
            hold(level);
        }

        /**
         * Drains on while {@code budget} has time (all of it with none), the relax (one step of 10 to 18 ms) only as a
         * tick's first, so it never ends a tick already spent; true once drained.
         */
        boolean step(ServerLevel level, tremor.hollow.TickBudget budget) {
            long began = System.nanoTime();
            ticks++;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (boolean first = true; step < DONE && (budget == null || first || step != RELAX && budget.hasTime());
                    first = false) {
                int at = step;
                long t0 = System.nanoTime();
                switch (step) {
                    case RIM -> {
                        rim(level, pos);
                        step = MEASURE;
                    }
                    case MEASURE -> measure(level, row - AREA, pos);
                    case SHORE_ROWS -> shore(level, row);
                    case RELAX -> {
                        DrainedBed.relax(height, fixed, size, DrainedBed.STEP);
                        step = PLACE;
                    }
                    case PLACE -> place(level, row - AREA, pos);
                    default -> {
                        cracksAndPools(level, pos);
                        step = DONE;
                    }
                }
                if (at == MEASURE || at == SHORE_ROWS || at == PLACE) {
                    if (++row == size) {
                        row = 0;
                        step = at + 1;
                    }
                }
                nanos[at] += System.nanoTime() - t0;
            }
            hold(level);
            if (step == DONE) {
                // Asked for again, each with what was left of its delay (one meeting air or ground would do nothing).
                for (Held h : held) {
                    if (level.getFluidState(h.pos()).is(h.fluid())) {
                        level.scheduleTick(h.pos(), h.fluid(), h.delay(), h.priority());
                    }
                }
                held.clear();
            }
            longest = Math.max(longest, System.nanoTime() - began);
            if (step < DONE) {
                return false;
            }
            tremor.Tremor.LOGGER.info("drained bed: measured in {} ms, relaxed in {} ms, placed in {} ms, cracks and"
                            + " pools {} ms, over {} ticks, the longest {} ms",
                    (nanos[RIM] + nanos[MEASURE] + nanos[SHORE_ROWS]) / 1_000_000, nanos[RELAX] / 1_000_000,
                    nanos[PLACE] / 1_000_000, nanos[CRACKS] / 1_000_000, ticks, longest / 1_000_000);
            return true;
        }

        /**
         * Takes the fluid ticks round the pool out of the level's, kept in their order with what is left of their
         * delays, so none comes due while it drains (the oil beside a drained row would run out over it).
         */
        private void hold(ServerLevel level) {
            BoundingBox box = new BoundingBox(hx - AREA, LOW, hz - AREA, hx + AREA, HIGH, hz + AREA);
            List<ScheduledTick<Fluid>> due = new ArrayList<>();
            for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
                for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                    ((LevelChunkTicks<Fluid>) level.getChunk(cx, cz).getFluidTicks()).getAll()
                            .filter(t -> box.isInside(t.pos())).forEach(due::add);
                }
            }
            due.sort(ScheduledTick.DRAIN_ORDER);
            long now = level.getGameTime();
            for (ScheduledTick<Fluid> t : due) {
                held.add(new Held(t.pos(), t.type(), (int) Math.max(1, t.triggerTick() - now), t.priority()));
            }
            level.getFluidTicks().clearArea(box);
        }

        /** The funnel's rim goes down with the oil: its upper steps, under the oil before, would stand out of it now. */
        private void rim(ServerLevel level, BlockPos.MutableBlockPos pos) {
            int reach = (int) Math.ceil(AbyssFunnel.REACH) + 1;
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    int x = hx + dx, z = hz + dz;
                    BlockState at = level.getBlockState(pos.set(x, TOP, z));
                    if (!at.isAir() && (at.getFluidState().isEmpty() || at.is(TremorBlocks.OIL_BED.get()))) {
                        continue; // not the funnel
                    }
                    // Its oil running down from the old rim goes too; below, what still runs dries up by itself.
                    for (int y = TOP; y >= lake - 1; y--) {
                        put(level, pos.set(x, y, z), Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }

        /** The bed's terrace and height at each cell of the row {@code dx} from the hole. */
        private void measure(ServerLevel level, int dx, BlockPos.MutableBlockPos pos) {
            for (int dz = -AREA; dz <= AREA; dz++) {
                int x = hx + dx, z = hz + dz, i = (dz + AREA) * size + dx + AREA;
                if (Math.hypot(dx, dz) > AREA || !level.getBlockState(pos.set(x, TOP, z)).is(TremorBlocks.OIL_BED.get())) {
                    continue;
                }
                tides[i] = tide(Math.hypot(dx, dz), Math.atan2(dz, dx), x, z, phase);
                fixed[i] = tides[i] < 1;
                height[i] = fixed[i] ? 6 : (int) Math.round(DrainedBed.height(tides[i]));
            }
        }

        /**
         * The old shore beside the bed, the row {@code z} of the grid: its height holds the bed's edge. In order, cell by
         * cell: one taken in holds a later neighbour's chance to be.
         */
        private void shore(ServerLevel level, int z) {
            for (int i = z * size, last = i + size; i < last; i++) {
                int x = i % size;
                if (height[i] != Integer.MIN_VALUE || x == 0 || z == 0 || x == size - 1 || z == size - 1
                        || height[i - 1] == Integer.MIN_VALUE && height[i + 1] == Integer.MIN_VALUE
                        && height[i - size] == Integer.MIN_VALUE && height[i + size] == Integer.MIN_VALUE) {
                    continue;
                }
                double shore = surfaceEighths(level, hx + x - AREA, hz + z - AREA); // the old shore beside the bed
                if (!Double.isNaN(shore)) {
                    height[i] = (int) Math.round(shore) + 8 * DRAIN_DROP;
                    fixed[i] = true;
                }
            }
        }

        /** The drained bed placed in the row {@code dx} from the hole: each cell's column and the old shore's bank by it. */
        private void place(ServerLevel level, int dx, BlockPos.MutableBlockPos pos) {
            BlockState bed = TremorBlocks.OIL_BED.get().defaultBlockState();
            BlockState soaked = TremorBlocks.WASTELAND_GROUND_SOAKED.get().defaultBlockState();
            for (int dz = -AREA; dz <= AREA; dz++) {
                int x = hx + dx, z = hz + dz, i = (dz + AREA) * size + dx + AREA;
                if (height[i] == Integer.MIN_VALUE || !level.getBlockState(pos.set(x, TOP, z)).is(TremorBlocks.OIL_BED.get())) {
                    continue;
                }
                double tide = tides[i];
                int kind = (int) tide;
                int eighths = Math.min(8 * DRAIN_DROP + 15, height[i]);
                // The top block: whole ground under a layer of the rest, or a whole block where it comes out even.
                int floor = kind == 0 ? lake : lake + (eighths - 1) / 8;
                for (int y = TOP; y > floor; y--) {
                    put(level, pos.set(x, y, z), Blocks.AIR.defaultBlockState());
                }
                if (floor > lake) {
                    // The block under the top, whose side can show a sliver over a lower neighbour; deeper never shows.
                    put(level, pos.set(x, floor - 1, z), soaked);
                }
                int rest = eighths - (floor - lake) * 8;
                put(level, pos.set(x, floor, z), kind == 0 ? bed : rest >= 8 ? soaked
                        : TremorBlocks.WASTELAND_LAYER_SOAKED.get().defaultBlockState().setValue(WastelandLayerBlock.LAYERS, rest));
                if (kind == 0) {
                    if (open(level, x, floor, z, pos)) {
                        running.add(new BlockPos(x, floor, z)); // over the funnel's rim
                    }
                    continue;
                }
                for (int y = floor - 1; y >= TOP - BASIN_DEPTH; y--) {
                    if (!level.getFluidState(pos.set(x, y, z)).isEmpty()) {
                        put(level, pos, groundAt(x, z));
                    }
                }
                // The old shore's bank beside it, stained up to the oil's old level (under the beach's top, kept).
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    BlockState top = level.getBlockState(pos.set(x, TOP, z).move(d));
                    if (top.isAir() || !top.getFluidState().isEmpty()) {
                        continue; // the drained pool itself, or its oil
                    }
                    for (int y = floor + 1; y < TOP; y++) {
                        put(level, pos.set(x + d.getStepX(), y, z + d.getStepZ()), soaked);
                    }
                }
            }
        }

        /** The cracks with the streaks running down into them, the pools left in hollows, and the oil set running. */
        private void cracksAndPools(ServerLevel level, BlockPos.MutableBlockPos pos) {
            java.util.Random random = new java.util.Random(seed ^ 0x5EEB5L);
            int streaks = DRAIN_STREAKS + random.nextInt(DRAIN_STREAKS + 1);
            for (int s = 0; s < streaks; s++) {
                double angle = random.nextDouble() * 2 * Math.PI;
                double inner = drainedOuter(angle, phase), outer = PoolEdge.outer(angle, phase);
                // The crack, somewhere in the ring, a few cells across the slope, each two to four deep.
                double r = inner + 2.5 + Math.max(0, outer - inner - 4.5) * random.nextDouble();
                int across = 2 + random.nextInt(3);
                for (int c = 0; c < across; c++) {
                    double side = (c - (across - 1) / 2.0) * 0.9 + (random.nextDouble() - 0.5) * 0.7;
                    crack(level, (int) Math.floor(hx + 0.5 + Math.cos(angle) * r - Math.sin(angle) * side),
                            (int) Math.floor(hz + 0.5 + Math.sin(angle) * r + Math.cos(angle) * side), 2 + random.nextInt(3),
                            pos);
                }
                // The streak, from the crack up the slope, wandering aside now and then as it goes.
                int length = 3 + random.nextInt(7);
                double side = 0;
                for (int n = 1; n <= length; n++) {
                    side = Math.max(-2, Math.min(2, side + (random.nextDouble() < 0.4 ? random.nextBoolean() ? 1 : -1 : 0)));
                    int x = (int) Math.floor(hx + 0.5 + Math.cos(angle) * (r + n) - Math.sin(angle) * side * 0.9);
                    int z = (int) Math.floor(hz + 0.5 + Math.sin(angle) * (r + n) + Math.cos(angle) * side * 0.9);
                    int y = oilAt(level, x, z, pos);
                    if (y != Integer.MIN_VALUE && held(level, x, y, z, pos)) {
                        layOil(level, x, y, z, pos);
                        running.add(new BlockPos(x, y, z));
                    }
                }
            }
            // Pools left in the hollows of the middle and upper terraces: ragged blots of the oil sunk into the top.
            int pools = DRAIN_POOLS + random.nextInt(DRAIN_POOLS + 1);
            for (int s = 0; s < pools; s++) {
                double angle = random.nextDouble() * 2 * Math.PI;
                double inner = drainedOuter(angle, phase), outer = PoolEdge.outer(angle, phase);
                double r = inner + (outer - inner) * (0.36 + 0.5 * random.nextDouble());
                int x0 = (int) Math.floor(hx + 0.5 + Math.cos(angle) * r), z0 = (int) Math.floor(hz + 0.5 + Math.sin(angle) * r);
                int y0 = oilAt(level, x0, z0, pos);
                if (y0 == Integer.MIN_VALUE) {
                    continue;
                }
                List<int[]> blot = new ArrayList<>();
                blot.add(new int[]{x0, z0});
                for (int n = 2 + random.nextInt(9); n > 0; n--) {
                    int[] from = blot.get(random.nextInt(blot.size()));
                    int side = random.nextInt(4);
                    int x = from[0] + (side == 0 ? 1 : side == 1 ? -1 : 0), z = from[1] + (side == 2 ? 1 : side == 3 ? -1 : 0);
                    if (oilAt(level, x, z, pos) == y0) {
                        blot.add(new int[]{x, z});
                    }
                }
                for (int[] c : blot) {
                    if (oilAt(level, c[0], c[1], pos) == y0 && held(level, c[0], y0, c[1], pos)) {
                        layOil(level, c[0], y0, c[1], pos);
                    }
                }
            }
            for (BlockPos p : running) {
                level.scheduleTick(p, TremorFluids.OIL.get(), TremorFluids.OIL.get().getTickDelay(level));
            }
        }
    }

    /** The drained lake's tide bands ({@link Drain}): laid a tick after it, to spread the work. */
    static void tideBands(ServerLevel level, int hx, int hz, double phase) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState soaked = TremorBlocks.WASTELAND_GROUND_SOAKED.get().defaultBlockState();
        // The tide bands on the terraces' tops: wet by the oil, soaked, drying toward the old shore, frayed into each
        // other; a broken line one darker at the foot of each step, where the oil stood a while, and one more across
        // the upper terrace.
        BlockState wet = TremorBlocks.WASTELAND_GROUND_SOAKED_WET.get().defaultBlockState();
        BlockState dry = TremorBlocks.WASTELAND_GROUND_SOAKED_DRY.get().defaultBlockState();
        BlockState[] bands = {wet, wet, soaked, dry};
        Block[] layers = {TremorBlocks.WASTELAND_LAYER_SOAKED_WET.get(), TremorBlocks.WASTELAND_LAYER_SOAKED_WET.get(),
                TremorBlocks.WASTELAND_LAYER_SOAKED.get(), TremorBlocks.WASTELAND_LAYER_SOAKED_DRY.get()};
        for (int dx = -AREA; dx <= AREA; dx++) {
            for (int dz = -AREA; dz <= AREA; dz++) {
                int x = hx + dx, z = hz + dz;
                double r = Math.hypot(dx, dz), angle = Math.atan2(dz, dx);
                if (r > PoolEdge.outer(angle, phase) + PoolEdge.RAGGED) {
                    continue;
                }
                int y = soakedTop(level, x, z, pos);
                BlockState at = y == Integer.MIN_VALUE ? null : level.getBlockState(pos.set(x, y, z));
                boolean layer = at != null && at.is(TremorBlocks.WASTELAND_LAYER_SOAKED.get());
                if (at == null || !at.is(soaked.getBlock()) && !layer || !level.getBlockState(pos.set(x, y + 1, z)).isAir()) {
                    continue;
                }
                double tide = tide(r, angle, x, z, phase);
                int kind = (int) tide;
                if (kind == 0) {
                    continue;
                }
                double v = tide - kind, grain = hash(x * 13, z * 17);
                int band = kind;
                if (grain < 0.1) {
                    band = Math.min(3, band + 1); // frayed: a speck of the drier band
                } else if (grain > 0.92) {
                    band = Math.max(1, band - 1);
                }
                boolean line = v > 0.84 + 0.1 * ragged(angle, phase + 89 + kind, 6.7) && hash(z * 19, x * 5) > 0.22
                        || kind == 3 && Math.abs(v - 0.45 - 0.15 * ragged(angle, phase + 97, 2.9)) < 0.07
                        && hash(x * 23, z * 3) > 0.3;
                if (line) {
                    band = Math.max(1, band - 1);
                }
                if (layer) { // the layer and the whole block under it, whose side shows over a lower neighbour
                    put(level, pos.set(x, y, z), layers[band].defaultBlockState()
                            .setValue(WastelandLayerBlock.LAYERS, at.getValue(WastelandLayerBlock.LAYERS)));
                    if (level.getBlockState(pos.set(x, y - 1, z)).is(soaked.getBlock())) {
                        put(level, pos, bands[band]);
                    }
                } else {
                    put(level, pos.set(x, y, z), bands[band]);
                }
            }
        }
    }

    /** Whether a side of the block at (x, y, z) is open air. */
    private static boolean open(ServerLevel level, int x, int y, int z, BlockPos.MutableBlockPos pos) {
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(pos.set(x, y, z).move(side)).isAir()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether oil laid at (x, y, z) in the ring stays there or runs only down a crack: no side of it opens over a
     * terrace's step (air with ground under it), where it would spill out over the terrace below.
     */
    private static boolean held(ServerLevel level, int x, int y, int z, BlockPos.MutableBlockPos pos) {
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(pos.set(x, y, z).move(side)).isAir() && !level.getBlockState(pos.move(0, -1, 0)).isAir()) {
                return false;
            }
        }
        return true;
    }

    /** Whether a block is the drained ring's ground, in any of its tide bands. */
    static boolean soaked(BlockState state) {
        return state.is(TremorBlocks.WASTELAND_GROUND_SOAKED.get()) || state.is(TremorBlocks.WASTELAND_GROUND_SOAKED_WET.get())
                || state.is(TremorBlocks.WASTELAND_GROUND_SOAKED_DRY.get()) || state.is(TremorBlocks.WASTELAND_LAYER_SOAKED.get())
                || state.is(TremorBlocks.WASTELAND_LAYER_SOAKED_WET.get()) || state.is(TremorBlocks.WASTELAND_LAYER_SOAKED_DRY.get());
    }

    /**
     * Where oil left in the ring at column (x, z) lies: on its top whole block, the layer over it taken away, so it
     * lies a little under the ground round it; MIN_VALUE where the column is not the ring's ground.
     */
    private static int oilAt(ServerLevel level, int x, int z, BlockPos.MutableBlockPos pos) {
        int y = soakedTop(level, x, z, pos);
        return y != Integer.MIN_VALUE && level.getBlockState(pos.set(x, y, z)).getBlock() instanceof WastelandLayerBlock
                ? y - 1 : y;
    }

    /** Lays the oil's bed at (x, y, z) of the ring ({@link #oilAt}), clearing a layer over it. */
    private static void layOil(ServerLevel level, int x, int y, int z, BlockPos.MutableBlockPos pos) {
        if (level.getBlockState(pos.set(x, y + 1, z)).getBlock() instanceof WastelandLayerBlock) {
            put(level, pos, Blocks.AIR.defaultBlockState());
        }
        put(level, pos.set(x, y, z), TremorBlocks.OIL_BED.get().defaultBlockState());
    }

    /** The y of the top of the drained ring's ground at a column, or MIN_VALUE where it is something else there. */
    static int ringTop(ServerLevel level, int x, int z) {
        return soakedTop(level, x, z, new BlockPos.MutableBlockPos());
    }

    /** The y of the soaked ground on top of column (x, z) of the drained ring, or MIN_VALUE if it is something else. */
    private static int soakedTop(ServerLevel level, int x, int z, BlockPos.MutableBlockPos pos) {
        for (int y = TOP; y >= TOP - DRAIN_DROP; y--) {
            BlockState state = level.getBlockState(pos.set(x, y, z));
            if (!state.isAir()) {
                return soaked(state) ? y : Integer.MIN_VALUE;
            }
        }
        return Integer.MIN_VALUE;
    }

    /**
     * A crack in the drained ring at column (x, z), opened {@code deep} blocks down from its soaked top, its walls and
     * floor soaked (the oil went down it); nothing where the column is not the ring's soaked ground. False if none.
     */
    static boolean crack(ServerLevel level, int x, int z, int deep, BlockPos.MutableBlockPos pos) {
        int top = soakedTop(level, x, z, pos);
        if (top == Integer.MIN_VALUE) {
            return false;
        }
        for (int y = top; y > top - deep; y--) {
            dig(level, x, y, z, pos);
        }
        put(level, pos.set(x, top - deep, z), TremorBlocks.WASTELAND_GROUND_SOAKED.get().defaultBlockState());
        return true;
    }

    /** Opens the block at (x, y, z) of a crack, the ground on its sides soaked (the oil went down there). */
    private static void dig(ServerLevel level, int x, int y, int z, BlockPos.MutableBlockPos pos) {
        put(level, pos.set(x, y, z), Blocks.AIR.defaultBlockState());
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockState wall = level.getBlockState(pos.set(x, y, z).move(side));
            if (!wall.isAir() && wall.getFluidState().isEmpty() && !(wall.getBlock() instanceof WastelandLayerBlock)) {
                put(level, pos, TremorBlocks.WASTELAND_GROUND_SOAKED.get().defaultBlockState());
            }
        }
    }

    /** How many steps the shaft the player comes up in climbs to the ground, and the step they come up on. */
    static final int FAR_STEPS = 9, FAR_ARRIVE = 3;

    /**
     * The shaft the player comes up in on the shore ({@link #climbOut}): the step they come up on (the middle of its
     * floor, where one stands), the way it climbs (a unit step along x or z, toward the lake), the box round all of
     * it, its walls too, where the creature swallows any digging (null where there is no shaft), and its open cells
     * ({@code BlockPos.asLong}), whose rock the client paints the oil on.
     */
    record FarStair(double x, double y, double z, int dx, int dz, net.minecraft.world.level.levelgen.structure.BoundingBox box,
                    long[] open) {
    }

    /**
     * The shaft the player comes up in on the shore, the cave's way out come up under the drained lake: its mouth at
     * column (x, z) on the ring ({@code angle} the way out from the hole), a stair like the cave's, a cell up and a cell
     * on toward the lake, three cells high and here and there a cell wider, {@value #FAR_STEPS} steps from under the
     * ground up to it, where it opens to the sky in a slot; under its first step it goes on down a step and turns
     * aside, out of sight. Its walls, roof and steps are the cave's rock ({@link tremor.depth.Depth#rock}), the oil
     * painted on them by the client as on the cave's way out, and out over the ground round the slot (the owner,
     * 2026-11-27: plain steps in our oil's blots and puddles, not a block of running oil). The player comes up on step
     * {@value #FAR_ARRIVE}, the slot's daylight ahead. Null where the column is not the ring's ground.
     */
    static FarStair climbOut(ServerLevel level, int x, int z, double angle, long seed) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int top = soakedTop(level, x, z, pos);
        if (top == Integer.MIN_VALUE) {
            return null;
        }
        int ground = top + 1;
        // Toward the lake (in, against the angle out), by the nearer axis; across it.
        boolean alongX = Math.abs(Math.cos(angle)) >= Math.abs(Math.sin(angle));
        int fx = alongX ? -(int) Math.signum(Math.cos(angle)) : 0, fz = alongX ? 0 : -(int) Math.signum(Math.sin(angle));
        int px = -fz, pz = fx;
        java.util.Random random = new java.util.Random(seed ^ 0xC1B0L);
        Set<Long> open = new HashSet<>();
        for (int back = 0; back < FAR_STEPS; back++) {
            int cx = x - back * fx, cz = z - back * fz, feet = ground - back;
            for (int y = feet; y <= feet + 2; y++) {
                open.add(BlockPos.asLong(cx, y, cz));
            }
            if (random.nextDouble() < 0.4) { // a cell wider here, to one side or the other
                int side = random.nextBoolean() ? 1 : -1;
                for (int y = feet; y <= feet + 1; y++) {
                    open.add(BlockPos.asLong(cx + px * side, y, cz + pz * side));
                }
            }
        }
        // Under its first step a step on down, then aside, out of sight.
        int bx = x - FAR_STEPS * fx, bz = z - FAR_STEPS * fz, feet = ground - FAR_STEPS, turn = random.nextBoolean() ? 1 : -1;
        for (int n = 0; n <= 2; n++) {
            for (int y = feet; y <= feet + 2; y++) {
                open.add(BlockPos.asLong(bx + n * px * turn, y, bz + n * pz * turn));
            }
        }
        List<BlockPos> all = new ArrayList<>();
        for (long cell : open) {
            BlockPos at = BlockPos.of(cell);
            put(level, pos.set(at), Blocks.AIR.defaultBlockState());
            all.add(at);
            if (!open.contains(BlockPos.asLong(at.getX(), at.getY() + 1, at.getZ()))
                    && level.getBlockState(pos.set(at.getX(), at.getY() + 1, at.getZ())).getBlock() instanceof WastelandLayerBlock) {
                put(level, pos, Blocks.AIR.defaultBlockState()); // a layer of the bed left over the slot would hang there
            }
        }
        for (long cell : open) {
            int cx = BlockPos.getX(cell), cy = BlockPos.getY(cell), cz = BlockPos.getZ(cell);
            for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}, {0, 1, 0}}) {
                long w = BlockPos.asLong(cx + d[0], cy + d[1], cz + d[2]);
                BlockState there = level.getBlockState(pos.set(w));
                if (open.contains(w) || there.getBlock() instanceof WastelandLayerBlock || soaked(there) || there.isAir()) {
                    continue; // the bed's own soaked top stays as it lies, round the slot too; open over it: the slot
                }
                put(level, pos, tremor.depth.Depth.rock(pos));
                all.add(pos.immutable());
            }
        }
        int ax = x - (FAR_STEPS - 1 - FAR_ARRIVE) * fx, az = z - (FAR_STEPS - 1 - FAR_ARRIVE) * fz;
        return new FarStair(ax + 0.5, ground - (FAR_STEPS - 1 - FAR_ARRIVE), az + 0.5, fx, fz,
                net.minecraft.world.level.levelgen.structure.BoundingBox.encapsulatingPositions(all).orElseThrow().inflatedBy(1),
                open.stream().mapToLong(Long::longValue).toArray());
    }

    /** How far round a player who stood still in the oil the deep oil is made under the bed (blocks). */
    static final double SINK_RADIUS = 4.5;

    /**
     * The deep oil made at once under the bed round a player who stood still in the shallow oil, where there was none
     * (out of sight, so no basin has to lie ready under the whole pool); its cells join the lid the drop opens. Not by
     * the shaft, whose walls would let it run in.
     */
    static void sinkUnder(ServerLevel level, Set<Long> lid, double px, double pz, int hx, int hz) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState deep = TremorBlocks.OIL.get().defaultBlockState();
        int r = (int) Math.ceil(SINK_RADIUS);
        for (int x = (int) Math.floor(px) - r; x <= (int) Math.floor(px) + r; x++) {
            for (int z = (int) Math.floor(pz) - r; z <= (int) Math.floor(pz) + r; z++) {
                if (Math.hypot(x + 0.5 - px, z + 0.5 - pz) > SINK_RADIUS || Math.hypot(x - hx, z - hz) <= AbyssFunnel.REACH + 1.5
                        || !level.getBlockState(pos.set(x, TOP, z)).is(TremorBlocks.OIL_BED.get())) {
                    continue;
                }
                for (int y = TOP - BASIN_DEPTH; y < TOP; y++) {
                    put(level, pos.set(x, y, z), deep);
                }
                lid.add(BlockPos.asLong(x, TOP, z));
            }
        }
    }

    /**
     * The oil that comes for whoever is outside the ring once it has closed ({@code Wasteland}): a stain spreading on
     * the plain from under them and crawling after them along the ground, faster after one who flies, so it gets under
     * a flyer and takes them there ({@link Crawl#under}); the ending's shore has the same beyond its own reach.
     * The ground it takes settles into it a few layers a tick, each cell at a pace of its own inside a frayed edge, and
     * lies as the oil's bed at the plain's top, left behind as it crawls on. Once they stand in it the deep oil is made
     * under them and the bed gives way, as in the lake ({@link #sinkUnder}). Every column it touched is put back to the
     * plain at the next entry ({@link #restore(ServerLevel)}).
     */
    static final class Crawl {
        /** Its reach round its middle (blocks), grown to at GROW blocks a tick from nothing. */
        static final double RADIUS = 4.5, GROW = 0.25;
        /** How far it crawls a tick after the player (blocks): 9 a second, over a sprint-jump's 7. */
        static final double SPEED = 0.45;
        /**
         * Faster after one who goes faster (wings, rockets): a quarter over their own pace, up to this (blocks a tick,
         * 50 a second, over an elytra's 33 with rockets); a pearl's one-tick jump moves it no further than this.
         */
        static final double RUSH = 2.5;
        private double cx, cz, radius, lastX, lastZ;
        /** The columns still settling (packed at the plain's top) and their height now in eighths ({@link #column}). */
        private final java.util.Map<Long, Integer> settling = new java.util.HashMap<>();
        private final Set<Long> touched = new HashSet<>();
        private int turned;

        Crawl(double x, double z) {
            cx = lastX = x;
            cz = lastZ = z;
        }

        /**
         * Whether it is under (px, pz) now, grown whole: one who is not on the ground over it (gliding, jumping,
         * hanging on rockets) is the oil's as surely as one standing in it, as the wave takes one at any height.
         */
        boolean under(double px, double pz) {
            return radius >= RADIUS && Math.hypot(px - cx, pz - cz) < RADIUS * 0.7;
        }

        /** One tick: it crawls toward the player at (px, pz), grows, and the ground it covers settles into it. */
        void tick(ServerLevel level, double px, double pz) {
            double speed = Math.max(SPEED, Math.min(RUSH, 1.25 * Math.hypot(px - lastX, pz - lastZ)));
            lastX = px;
            lastZ = pz;
            double dx = px - cx, dz = pz - cz, d = Math.hypot(dx, dz);
            cx = d > speed ? cx + dx / d * speed : px;
            cz = d > speed ? cz + dz / d * speed : pz;
            radius = Math.min(RADIUS, radius + GROW);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            BlockState bed = TremorBlocks.OIL_BED.get().defaultBlockState();
            int r = (int) Math.ceil(radius) + 1;
            for (int x = (int) Math.floor(cx) - r; x <= (int) Math.floor(cx) + r; x++) {
                for (int z = (int) Math.floor(cz) - r; z <= (int) Math.floor(cz) + r; z++) {
                    // Each cell has a reach of its own, so no run of the edge is round.
                    if (Math.hypot(x + 0.5 - cx, z + 0.5 - cz) > radius * (0.7 + 0.45 * hash(x * 7, z * 13))) {
                        continue;
                    }
                    long cell = BlockPos.asLong(x, TOP, z);
                    Integer now = settling.get(cell);
                    if (now == null) {
                        double h = surfaceEighths(level, x, z);
                        if (touched.contains(cell) || Double.isNaN(h)
                                || level.getBlockState(pos.set(x, TOP, z)).is(TremorBlocks.OIL_BED.get())) {
                            continue; // its own bed already, the lake's oil, or the abyss
                        }
                        touched.add(cell);
                        now = (int) Math.round(h);
                    }
                    // One to three layers a tick by the cell, down to the layer at the oil's level, then the bed.
                    now -= 1 + (int) (3 * hash(z * 5 + turned, x * 3));
                    if (now > 7) {
                        settling.put(cell, now);
                        column(level, x, z, now, pos);
                        continue;
                    }
                    settling.remove(cell);
                    for (int y = HIGH; y > TOP; y--) {
                        put(level, pos.set(x, y, z), Blocks.AIR.defaultBlockState());
                    }
                    level.setBlock(pos.set(x, TOP, z), bed, Block.UPDATE_CLIENTS);
                    if (turned++ % 4 == 0) {
                        level.sendParticles(ParticleTypes.SQUID_INK, x + 0.5, TOP + 1.0, z + 0.5, 2, 0.3, 0.05, 0.3, 0.02);
                    }
                }
            }
        }

        /** Puts the plain back wherever it went, the deep oil made under it included. */
        void restore(ServerLevel level) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (long cell : touched) {
                plainColumn(level, BlockPos.getX(cell), BlockPos.getZ(cell), LOW, HIGH, pos);
            }
        }
    }

    /**
     * Writes a column of the plain to a height in eighths of a block over the bottom of its top block: whole blocks of
     * ground, a layer block for the rest, air above.
     */
    static void column(ServerLevel level, int x, int z, int eighths, BlockPos.MutableBlockPos pos) {
        boolean pale = pale(x, z);
        for (int y = TOP; y <= HIGH; y++) {
            int fill = Math.max(0, Math.min(8, eighths - (y - TOP) * 8));
            put(level, pos.set(x, y, z), fill == 8 ? ground(pale) : fill == 0 ? Blocks.AIR.defaultBlockState()
                    : layer(pale, fill));
        }
    }

    /** A per-block hash, 0..1. */
    private static double hash(int x, int z) {
        return DrainedBed.hash(x, z);
    }

    private static double ragged(double angle, double phase, double scale) {
        return PoolEdge.ragged(angle, phase, scale);
    }

    private static void put(ServerLevel level, BlockPos pos, BlockState state) {
        if (level.getBlockState(pos) != state) {
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
        }
    }
}
