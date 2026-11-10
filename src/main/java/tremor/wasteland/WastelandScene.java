package tremor.wasteland;

import java.util.HashSet;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import tremor.block.TremorBlocks;
import tremor.block.WastelandLayerBlock;
import tremor.core.noise.PerlinNoise;

/**
 * Builds the wasteland's scene around its centre with plain block writes: the lit hole (a ragged shaft with a beacon
 * on the bottom, its beam seen from afar), a rim of ground round it, and around that a wide shallow pool of black oil
 * (waterlogged {@code oil_bed}, sunk a little into the plain) whose inner part lies over a deep basin of black water.
 * Every build first puts the plain back over the whole area it can touch, so nothing of the last run is left.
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
    static final double BASIN_OUTER = 14;
    static final double BASIN_RAGGED = 1.5;
    static final int BASIN_DEPTH = 14;
    /** The shape of the hole and the pool is the same on every visit for now (the wave and the drop vary). */
    private static final double SHAPE_PHASE = 3.17;
    /** Everything the scene can touch lies within this radius and these heights. */
    private static final int AREA = (int) (POOL_OUTER + POOL_RAGGED + 3);
    private static final int LOW = TOP - SHAFT_DEPTH - 2;
    private static final int HIGH = TOP + 4;

    /** The relief of the plain: its highest (blocks), and where it fades in round the hole. */
    static final int RELIEF_MAX = 3;
    static final double RELIEF_NONE = 54, RELIEF_FULL = 70;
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
     * that neighbouring columns differ by a layer or two; none round the hole, so the pool stays level (full beyond
     * {@value #RELIEF_FULL} blocks from it, none within {@value #RELIEF_NONE}).
     */
    static int relief(int x, int z) {
        double r = Math.hypot(x + 0.5, z + 0.5);
        if (r <= RELIEF_NONE) {
            return 0;
        }
        double f = Math.min(1, (r - RELIEF_NONE) / (RELIEF_FULL - RELIEF_NONE));
        f = f * f * (3 - 2 * f);
        double n = 0.5 + 0.6 * PerlinNoise.noise(x / 70.0 + 0.13, z / 70.0 + 0.71, 41.3)
                + 0.15 * PerlinNoise.noise(x / 21.0 + 0.57, z / 21.0 + 0.29, 77.9);
        double h = RELIEF_MAX * Math.max(0, Math.min(1, n)) * f;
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

    /**
     * Builds the scene with its centre at (cx, TOP + 1, cz) and returns the lid's cells (packed as
     * {@link BlockPos#asLong}, at the plain's top): the oil over the deep basin, which the drop may open.
     */
    static Set<Long> build(ServerLevel level, int cx, int cz) {
        double phase = SHAPE_PHASE;
        Set<Long> lid = new HashSet<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState oil = TremorBlocks.OIL_BED.get().defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int dx = -AREA; dx <= AREA; dx++) {
            for (int dz = -AREA; dz <= AREA; dz++) {
                double r = Math.hypot(dx, dz);
                if (r > AREA) {
                    continue;
                }
                double angle = Math.atan2(dz, dx);
                boolean inShaft = shaft(dx, dz, phase);
                // A rim of ground one block wide: no oil beside the shaft, or it would pour into it.
                boolean rim = !inShaft && (shaft(dx + 1, dz, phase) || shaft(dx - 1, dz, phase)
                        || shaft(dx, dz + 1, phase) || shaft(dx, dz - 1, phase));
                double outer = POOL_OUTER + POOL_RAGGED * ragged(angle, phase + 11, 2.1)
                        + 1.5 * ragged(angle, phase + 23, 6.3);
                double basinOuter = BASIN_OUTER + BASIN_RAGGED * ragged(angle, phase + 5, 1.7);
                boolean inPool = !inShaft && !rim && r <= outer;
                boolean inBasin = inPool && r <= basinOuter;
                if (inBasin) {
                    lid.add(BlockPos.asLong(cx + dx, TOP, cz + dz));
                }
                for (int y = LOW; y <= HIGH; y++) {
                    BlockState state;
                    if (y > TOP) {
                        state = inShaft || inPool ? air : above(cx + dx, y, cz + dz);
                    } else if (inShaft && y > TOP - SHAFT_DEPTH) {
                        state = air;
                    } else if (y == TOP && inPool) {
                        state = oil;
                    } else if (inBasin && y >= TOP - BASIN_DEPTH) {
                        state = water;
                    } else {
                        state = y > TOP - GROUND_LAYERS ? groundAt(cx + dx, cz + dz) : Blocks.DEEPSLATE.defaultBlockState();
                    }
                    put(level, pos.set(cx + dx, y, cz + dz), state);
                }
            }
        }
        // The beam: a beacon on the bottom of the shaft on its base of iron, the sky open above it.
        int bottom = TOP - SHAFT_DEPTH + 1;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                put(level, pos.set(cx + dx, bottom - 1, cz + dz), Blocks.IRON_BLOCK.defaultBlockState());
            }
        }
        put(level, pos.set(cx, bottom, cz), Blocks.BEACON.defaultBlockState());
        return lid;
    }

    /** How far from the hole the pool's edge lies on its +z side, the way the player comes in. */
    static double poolEdgeOnTheWayIn() {
        double angle = Math.PI / 2;
        return POOL_OUTER + POOL_RAGGED * ragged(angle, SHAPE_PHASE + 11, 2.1) + 1.5 * ragged(angle, SHAPE_PHASE + 23, 6.3);
    }

    /** Whether the column lies in the shaft: about SHAFT_RADIUS round the centre, ragged. */
    private static boolean shaft(int dx, int dz, double phase) {
        return Math.hypot(dx, dz) <= SHAFT_RADIUS + 0.7 * ragged(Math.atan2(dz, dx), phase, 1.3);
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
