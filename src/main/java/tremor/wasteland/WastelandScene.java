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
import tremor.core.noise.PerlinNoise;

/**
 * The wasteland's ground: the plain with its patches and dunes (painted into new chunks), and the way out that forms
 * in front of the player when the wave appears ({@link Forming}): the lit hole (a ragged shaft with a beacon on the
 * bottom, its beam seen from afar), a rim of ground round it, and around that a wide shallow pool of black oil
 * ({@code oil_bed}, sunk a little into the plain) spreading out from the rim, whose inner part lies over a deep basin of
 * the oil. {@link #restore} puts the plain back where the last one formed.
 */
public final class WastelandScene {
    /** The plain's top block. */
    static final int TOP = 63;
    static final double SHAFT_RADIUS = 2.4;
    static final int SHAFT_DEPTH = 24;
    /** The pool of oil reaches this far from the hole, its edge wandering in and out by up to POOL_RAGGED (blocks). */
    static final double POOL_OUTER = 48;
    static final double POOL_RAGGED = 4;
    /** The deep basin under the pool reaches this far, wandering by up to BASIN_RAGGED. */
    static final double BASIN_OUTER = 34;
    static final double BASIN_RAGGED = 1.5;
    static final int BASIN_DEPTH = 14;
    /** Ticks the shaft takes to open from the top down; the oil starts spreading at SPREAD_START, at SPREAD_SPEED. */
    static final int SHAFT_TICKS = 30, SPREAD_START = 20;
    static final double SPREAD_SPEED = 4;
    /** Everything the scene can touch lies within this radius and these heights. */
    private static final int AREA = (int) (POOL_OUTER + POOL_RAGGED + 3);
    private static final int LOW = TOP - SHAFT_DEPTH - 2;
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
                for (int y = LOW; y <= HIGH; y++) {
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
     * (the beacon on its base deep down, the basin of oil under the inner part of the pool, under a lid of ground);
     * then the shaft opens from the top down over {@value #SHAFT_TICKS} ticks and the light comes up; from tick
     * {@value #SPREAD_START} the oil spreads outward from the rim at {@value #SPREAD_SPEED} blocks a second, its edge
     * fraying (noise on the radius and a per-block hash, so single cells turn a moment before or after their
     * neighbours), levelling whatever stands over the pool's level and leaving a few black drops along its edge.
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
        private int next, ticks;

        Forming(ServerLevel level, int hx, int hz, long seed) {
            this.hx = hx;
            this.hz = hz;
            this.phase = (seed & 0xFFFF) / 97.0;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            BlockState deep = TremorBlocks.OIL.get().defaultBlockState();
            List<long[]> shaftCols = new ArrayList<>();
            List<long[]> poolCols = new ArrayList<>();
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
                    // A rim of ground one block wide: no oil beside the shaft, or it would pour into it.
                    boolean rim = shaft(dx + 1, dz) || shaft(dx - 1, dz) || shaft(dx, dz + 1) || shaft(dx, dz - 1);
                    double angle = Math.atan2(dz, dx);
                    double outer = POOL_OUTER + POOL_RAGGED * ragged(angle, phase + 11, 2.1)
                            + 1.5 * ragged(angle, phase + 23, 6.3);
                    if (rim || r > outer) {
                        continue;
                    }
                    if (r <= BASIN_OUTER + BASIN_RAGGED * ragged(angle, phase + 5, 1.7)) {
                        lid.add(BlockPos.asLong(x, TOP, z));
                        for (int y = TOP - BASIN_DEPTH; y < TOP; y++) {
                            put(level, pos.set(x, y, z), deep);
                        }
                    }
                    // The spreading edge frays: the radius wanders with the angle, and each cell has its own moment.
                    double reach = r - SHAFT_RADIUS - 1 + 3 * ragged(angle, phase + 31, 4.7);
                    long tick = SPREAD_START + Math.round(Math.max(0, reach) / SPREAD_SPEED * 20
                            + (hash(x, z) - 0.5) * 8);
                    poolCols.add(new long[]{BlockPos.asLong(x, TOP, z), Math.max(SPREAD_START, tick)});
                }
            }
            int bottom = TOP - SHAFT_DEPTH + 1;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    put(level, pos.set(hx + dx, bottom - 1, hz + dz), Blocks.IRON_BLOCK.defaultBlockState());
                }
            }
            put(level, pos.set(hx, bottom, hz), Blocks.BEACON.defaultBlockState());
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
        }

        /** One tick of the forming; false once it is all formed. */
        boolean tick(ServerLevel level) {
            ticks++;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int bottom = TOP - SHAFT_DEPTH + 1;
            for (int i = 0; i < shaft.length; i++) {
                int x = BlockPos.getX(shaft[i]), z = BlockPos.getZ(shaft[i]);
                // Each column opens a little behind or ahead of the others, from the top down to the beacon.
                double share = Math.min(1, Math.max(0, (ticks + (hash(x, z) - 0.5) * 6) / SHAFT_TICKS));
                int target = (int) Math.round(HIGH + 1 - share * (HIGH - bottom));
                for (int y = shaftOpen[i] - 1; y >= target; y--) {
                    put(level, pos.set(x, y, z), Blocks.AIR.defaultBlockState());
                }
                shaftOpen[i] = Math.min(shaftOpen[i], target);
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
                if (turned++ % 6 == 0) {
                    level.sendParticles(ParticleTypes.SQUID_INK, x + 0.5, TOP + 1.0, z + 0.5, 2, 0.3, 0.05, 0.3, 0.02);
                }
            }
            return next < pool.length || ticks < SHAFT_TICKS + 4;
        }

        /** How far from the hole the forming oil has spread on the whole by now (blocks). */
        double spread() {
            return Math.max(0, (ticks - SPREAD_START) / 20.0 * SPREAD_SPEED);
        }

        private boolean shaft(int dx, int dz) {
            return Math.hypot(dx, dz) <= SHAFT_RADIUS + 0.7 * ragged(Math.atan2(dz, dx), phase, 1.3);
        }
    }

    /** A per-block hash, 0..1. */
    private static double hash(int x, int z) {
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ 0x5DEECE66DL;
        h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
        return ((h ^ (h >>> 32)) >>> 11) * 0x1.0p-53;
    }

    /** A ragged edge: noise around the circle, -1..1, closed (the same at -pi and pi). */
    private static double ragged(double angle, double phase, double scale) {
        return Math.max(-1, Math.min(1, 1.4 * PerlinNoise.noise(Math.cos(angle) * scale + phase,
                Math.sin(angle) * scale + phase * 0.7, phase * 0.3)));
    }

    private static void put(ServerLevel level, BlockPos pos, BlockState state) {
        if (level.getBlockState(pos) != state) {
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
        }
    }
}
