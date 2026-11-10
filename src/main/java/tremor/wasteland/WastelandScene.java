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
import tremor.block.TremorBlocks;
import tremor.block.WastelandLayerBlock;
import tremor.fluid.TremorFluids;
import tremor.core.noise.PerlinNoise;
import tremor.core.shape.PoolEdge;

/**
 * The wasteland's ground: the plain with its patches and dunes (painted into new chunks), and the way out that forms
 * in front of the player when the wave appears ({@link Forming}): an abyss flush with the pool (a ragged shaft going
 * down almost to the bottom of the world; the pillar of light over it is the client's,
 * {@code tremor.client.wasteland.AbyssLight}), and around it a wide shallow pool of black oil ({@code oil_bed}, sunk a
 * little into the plain) spreading out from the shaft's edge and running over it down the walls, whose inner part
 * lies over a deep basin of the oil. {@link #restore} puts the plain back where the last one formed.
 */
public final class WastelandScene {
    /** The plain's top block. */
    static final int TOP = 63;
    static final double SHAFT_RADIUS = 3;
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
    /** Everything the scene can touch lies within this radius and these heights. */
    /** How wide the shore round the pool is, where the ground comes down to the oil (blocks). */
    static final double SHORE = 12;
    private static final int AREA = (int) (POOL_OUTER + POOL_RAGGED + 1.5 + SHORE + 2);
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
    static boolean pale(int x, int z) {
        double n = PerlinNoise.noise(x / PATCH_PERIOD + 0.37, z / PATCH_PERIOD + 0.61, 13.7);
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        double dither = ((h >>> 11) * 0x1.0p-53 - 0.5) * 2 * FRAY;
        return n + dither > 0;
    }

    static BlockState groundAt(int x, int z) {
        return (pale(x, z) ? TremorBlocks.WASTELAND_GROUND_PALE : TremorBlocks.WASTELAND_GROUND).get()
                .defaultBlockState();
    }

    /**
     * The plain's relief at a column, in eighths of a block over the flat top: broad low dunes (up to about
     * {@value #RELIEF_MAX} blocks, some 70 blocks from crest to crest) with a little finer variation, gentle enough
     * that neighbouring columns differ by a layer or two. The pool levels its own ground as it spreads.
     */
    static int relief(int x, int z) {
        double n = 0.5 + 0.6 * PerlinNoise.noise(x / 70.0 + 0.13, z / 70.0 + 0.71, 41.3)
                + 0.15 * PerlinNoise.noise(x / 21.0 + 0.57, z / 21.0 + 0.29, 77.9);
        double h = RELIEF_MAX * Math.max(0, Math.min(1, n));
        return (int) Math.round(h * 8);
    }

    /** The plain at a block above the flat top ({@code y > TOP}): ground and a layer up to the relief, else air. */
    static BlockState above(int x, int y, int z) {
        int eighths = relief(x, z);
        int over = y - TOP - 1;
        if (over < eighths / 8) {
            return groundAt(x, z);
        }
        if (over == eighths / 8 && eighths % 8 != 0) {
            return (pale(x, z) ? TremorBlocks.WASTELAND_LAYER_PALE : TremorBlocks.WASTELAND_LAYER).get()
                    .defaultBlockState().setValue(WastelandLayerBlock.LAYERS, eighths % 8);
        }
        return Blocks.AIR.defaultBlockState();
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
        for (int y = TOP - GROUND_LAYERS + 1; y <= TOP + RELIEF_MAX + 1; y++) {
            net.minecraft.world.level.chunk.LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    BlockState state = y <= TOP ? groundAt(baseX + x, baseZ + z) : above(baseX + x, y, baseZ + z);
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

    /** Puts the plain back over everything a way out formed around (cx, cz) could have touched. */
    static void restore(ServerLevel level, int cx, int cz) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -AREA; dx <= AREA; dx++) {
            for (int dz = -AREA; dz <= AREA; dz++) {
                if (Math.hypot(dx, dz) > AREA) {
                    continue;
                }
                int x = cx + dx, z = cz + dz;
                // Only the shaft and its walls go deeper than the basin.
                int from = Math.hypot(dx, dz) <= SHAFT_RADIUS + 2.5 ? SHAFT_FLOOR - 1 : LOW;
                for (int y = from; y <= HIGH; y++) {
                    put(level, pos.set(x, y, z), plain(x, y, z));
                }
            }
        }
    }

    /** The plain as it was generated, at a block. */
    private static BlockState plain(int x, int y, int z) {
        if (y > TOP) {
            return above(x, y, z);
        }
        return y > TOP - GROUND_LAYERS ? groundAt(x, z) : Blocks.DEEPSLATE.defaultBlockState();
    }

    /**
     * A way out forming around the hole at (hx, hz), over ticks on the server: what nobody sees is put in place at once
     * (the walls of the shaft in ground, the basin of oil under the inner part of the pool, under a lid of ground);
     * then the shaft opens from the top down over {@value #SHAFT_TICKS} ticks; from tick
     * {@value #SPREAD_START} the oil spreads outward from the shaft's edge, running over it, at {@value #SPREAD_SPEED} blocks a second, its edge
     * fraying (noise on the radius and a per-block hash, so single cells turn a moment before or after their
     * neighbours), with a few black drops along it. Ahead of the stain the ground settles toward the oil's level one
     * layer at a time, each column at its own moment: under the pool it sinks flat before the oil takes it, and round
     * the pool a shore forms ({@link #SHORE} blocks wide), the dunes coming gently down to a frayed beach of layers at
     * the oil's own level, mixed with ground on its outer side.
     */
    static final class Forming {
        final int hx, hz;
        /** The oil over the deep basin, packed at the plain's top: the cells the drop may open. */
        final Set<Long> lid = new HashSet<>();
        private final double phase;
        /** The shaft's columns (packed x, z) and the lowest height each is open down to. */
        private final long[] shaft;
        private final int[] shaftOpen;
        /** The pool's columns, packed at the plain's top, sorted by the tick each turns at. */
        private final long[] pool;
        private final int[] poolTick;
        /**
         * The columns that settle (the pool's and the shore's), sorted by the tick each starts at: packed x/z, its
         * height now and to come in eighths of a block over the bottom of the plain's top block (8 = the flat plain,
         * 7 = a layer block at the oil's level), and how many ticks apart it loses its layers.
         */
        private final long[] settle;
        private final int[] height, target, start, every;
        private final List<Integer> settling = new ArrayList<>();
        private int next, nextSettle, ticks;

        Forming(ServerLevel level, int hx, int hz, long seed) {
            this.hx = hx;
            this.hz = hz;
            this.phase = PoolEdge.phase(seed);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            BlockState deep = TremorBlocks.OIL.get().defaultBlockState();
            List<long[]> shaftCols = new ArrayList<>();
            List<long[]> poolCols = new ArrayList<>();
            List<int[]> settleCols = new ArrayList<>();
            for (int dx = -AREA; dx <= AREA; dx++) {
                for (int dz = -AREA; dz <= AREA; dz++) {
                    double r = Math.hypot(dx, dz);
                    if (r > AREA) {
                        continue;
                    }
                    int x = hx + dx, z = hz + dz;
                    if (shaft(dx, dz)) {
                        shaftCols.add(new long[]{x, z});
                        continue;
                    }
                    // The shaft's walls: ground all the way down, so the basin never pours into it; on top of them the
                    // oil's bed, whose oil runs over the edge.
                    boolean wall = shaft(dx + 1, dz) || shaft(dx - 1, dz) || shaft(dx, dz + 1) || shaft(dx, dz - 1);
                    if (wall) {
                        for (int y = SHAFT_FLOOR; y < TOP; y++) {
                            put(level, pos.set(x, y, z), groundAt(x, z));
                        }
                    }
                    double angle = Math.atan2(dz, dx);
                    // The final edge wanders with the angle and frays cell by cell, so no run of it is straight.
                    double outer = PoolEdge.outer(angle, phase) + (hash(x * 5, z * 11) - 0.5) * 1.6;
                    int now = 8 + relief(x, z);
                    if (r > outer) {
                        double beyond = r - outer;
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
                            to = 8 + (int) Math.round((now - 8) * s * s * (3 - 2 * s));
                        }
                        if (to < now) {
                            int edge = turnTick(outer, angle, x, z);
                            settleCols.add(new int[]{x, z, now, to, edge - (now - to) * 2 - 10});
                        }
                        continue;
                    }
                    if (r <= BASIN_OUTER + BASIN_RAGGED * ragged(angle, phase + 5, 1.7)) {
                        lid.add(BlockPos.asLong(x, TOP, z));
                        for (int y = TOP - BASIN_DEPTH; !wall && y < TOP; y++) {
                            put(level, pos.set(x, y, z), deep);
                        }
                    }
                    int tick = turnTick(r, angle, x, z);
                    poolCols.add(new long[]{BlockPos.asLong(x, TOP, z), tick});
                    if (now > 8) {
                        settleCols.add(new int[]{x, z, now, 8, tick - (now - 8) * 2 - 4});
                    }
                }
            }
            shaft = new long[shaftCols.size()];
            shaftOpen = new int[shaftCols.size()];
            for (int i = 0; i < shaft.length; i++) {
                shaft[i] = BlockPos.asLong((int) shaftCols.get(i)[0], 0, (int) shaftCols.get(i)[1]);
                shaftOpen[i] = HIGH + 1;
            }
            poolCols.sort(Comparator.comparingLong(c -> c[1]));
            pool = new long[poolCols.size()];
            poolTick = new int[poolCols.size()];
            for (int i = 0; i < pool.length; i++) {
                pool[i] = poolCols.get(i)[0];
                poolTick[i] = (int) poolCols.get(i)[1];
            }
            settleCols.sort(Comparator.comparingInt(c -> c[4]));
            int n = settleCols.size();
            settle = new long[n];
            height = new int[n];
            target = new int[n];
            start = new int[n];
            every = new int[n];
            for (int i = 0; i < n; i++) {
                int[] c = settleCols.get(i);
                settle[i] = BlockPos.asLong(c[0], TOP, c[1]);
                height[i] = c[2];
                target[i] = c[3];
                start[i] = c[4];
                // Neighbours lose their layers out of step: one a tick, or one every other tick.
                every[i] = hash(c[0] * 3, c[1] * 7) < 0.5 ? 1 : 2;
            }
        }

        /** The tick the stain reaches a cell this far from the hole at this angle. */
        private int turnTick(double r, double angle, int x, int z) {
            double reach = r - SHAFT_RADIUS + 3 * ragged(angle, phase + 31, 4.7);
            return (int) Math.max(SPREAD_START, SPREAD_START + Math.round(Math.max(0, reach) / SPREAD_SPEED * 20
                    + (hash(x, z) - 0.5) * 8));
        }

        /** One tick of the forming; false once it is all formed. */
        boolean tick(ServerLevel level) {
            ticks++;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int i = 0; i < shaft.length; i++) {
                int x = BlockPos.getX(shaft[i]), z = BlockPos.getZ(shaft[i]);
                // Each column opens a little behind or ahead of the others, from the top down to the floor.
                double share = Math.min(1, Math.max(0, (ticks + (hash(x, z) - 0.5) * 6) / SHAFT_TICKS));
                int target = (int) Math.round(HIGH + 1 - share * (HIGH + 1 - SHAFT_FLOOR));
                for (int y = shaftOpen[i] - 1; y >= target; y--) {
                    // At the plain's top the neighbours hear of it: an oil bed beside it starts to run over the edge.
                    level.setBlock(pos.set(x, y, z), Blocks.AIR.defaultBlockState(),
                            y == TOP ? Block.UPDATE_ALL : Block.UPDATE_CLIENTS);
                }
                shaftOpen[i] = Math.min(shaftOpen[i], target);
            }
            while (nextSettle < settle.length && start[nextSettle] <= ticks) {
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
                if ((ticks - start[i]) % every[i] == 0 && height[i] > target[i]) {
                    height[i]--;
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

        private boolean shaft(int dx, int dz) {
            return Math.hypot(dx, dz) <= SHAFT_RADIUS + 0.7 * ragged(Math.atan2(dz, dx), phase, 1.3);
        }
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
                if (Math.hypot(x + 0.5 - px, z + 0.5 - pz) > SINK_RADIUS || Math.hypot(x - hx, z - hz) <= SHAFT_RADIUS + 2.5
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
     * Writes a column of the plain to a height in eighths of a block over the bottom of its top block: whole blocks of
     * ground, a layer block for the rest, air above.
     */
    private static void column(ServerLevel level, int x, int z, int eighths, BlockPos.MutableBlockPos pos) {
        for (int y = TOP; y <= HIGH; y++) {
            int fill = Math.max(0, Math.min(8, eighths - (y - TOP) * 8));
            BlockState state = fill == 8 ? groundAt(x, z) : fill == 0 ? Blocks.AIR.defaultBlockState()
                    : (pale(x, z) ? TremorBlocks.WASTELAND_LAYER_PALE : TremorBlocks.WASTELAND_LAYER).get()
                    .defaultBlockState().setValue(WastelandLayerBlock.LAYERS, fill);
            put(level, pos.set(x, y, z), state);
        }
    }

    /** A per-block hash, 0..1. */
    private static double hash(int x, int z) {
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ 0x5DEECE66DL;
        h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
        return ((h ^ (h >>> 32)) >>> 11) * 0x1.0p-53;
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
