package tremor.wasteland;

import java.util.HashSet;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import tremor.block.TremorBlocks;
import tremor.core.noise.PerlinNoise;

/**
 * Builds the wasteland's scene around its centre with plain block writes: the lit hole (a ragged shaft with a beacon
 * on the bottom, its beam seen from afar) and around it the black pond under a lid of ground with the oil film on it.
 * Every build first puts the plain back over the whole area it can touch, so nothing of the last run is left.
 */
public final class WastelandScene {
    /** The plain's top block. */
    static final int TOP = 63;
    static final double SHAFT_RADIUS = 2.4;
    static final int SHAFT_DEPTH = 24;
    static final int POND_INNER = 4;
    static final int POND_OUTER = 16;
    /** How far the pond's outer edge wanders in and out (blocks). */
    static final double POND_RAGGED = 3.5;
    static final int POND_DEPTH = 14;
    /** Everything the scene can touch lies within this radius and these heights. */
    private static final int AREA = POND_OUTER + 6;
    private static final int LOW = TOP - SHAFT_DEPTH - 2;
    private static final int HIGH = TOP + 4;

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
    static BlockState groundAt(int x, int z) {
        double n = PerlinNoise.noise(x / PATCH_PERIOD + 0.37, z / PATCH_PERIOD + 0.61, 13.7);
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        double dither = ((h >>> 11) * 0x1.0p-53 - 0.5) * 2 * FRAY;
        return (n + dither > 0 ? TremorBlocks.WASTELAND_GROUND_PALE : TremorBlocks.WASTELAND_GROUND).get()
                .defaultBlockState();
    }

    /**
     * Paints the patches into a chunk of the wasteland as it is first generated (the flat generator lays one block
     * only): straight into its sections, no neighbour updates; both blocks are full and opaque, so light and
     * heightmaps stay as they are.
     */
    public static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
        if (!event.isNewChunk() || !(event.getLevel() instanceof ServerLevel level) || level.dimension() != Wasteland.KEY
                || !(event.getChunk() instanceof net.minecraft.world.level.chunk.LevelChunk chunk)) {
            return;
        }
        int baseX = chunk.getPos().getMinBlockX(), baseZ = chunk.getPos().getMinBlockZ();
        BlockState pink = TremorBlocks.WASTELAND_GROUND.get().defaultBlockState();
        for (int y = TOP - GROUND_LAYERS + 1; y <= TOP; y++) {
            net.minecraft.world.level.chunk.LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    BlockState state = groundAt(baseX + x, baseZ + z);
                    if (state != pink && section.getBlockState(x, y & 15, z) == pink) {
                        section.setBlockState(x, y & 15, z, state, false);
                    }
                }
            }
        }
        chunk.setUnsaved(true);
    }

    /**
     * Builds the scene with its centre at (cx, TOP + 1, cz) and returns the lid's columns (packed as
     * {@link BlockPos#asLong} at the lid's height), the cells the drop may open.
     */
    static Set<Long> build(ServerLevel level, int cx, int cz, long seed) {
        double phase = (seed & 0xFFFF) / 97.0;
        Set<Long> lid = new HashSet<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState film = TremorBlocks.OIL_FILM.get().defaultBlockState();
        BlockState water = Blocks.WATER.defaultBlockState();
        for (int dx = -AREA; dx <= AREA; dx++) {
            for (int dz = -AREA; dz <= AREA; dz++) {
                double r = Math.hypot(dx, dz);
                if (r > AREA) {
                    continue;
                }
                double angle = Math.atan2(dz, dx);
                double shaft = SHAFT_RADIUS + 0.7 * ragged(angle, phase, 1.3);
                double inner = POND_INNER + 0.4 * ragged(angle, phase + 5, 1.7);
                double outer = POND_OUTER + POND_RAGGED * ragged(angle, phase + 11, 2.1);
                boolean inShaft = r <= shaft;
                boolean inPond = !inShaft && r >= inner && r <= outer;
                boolean filmed = !inShaft && r <= outer;
                if (inPond) {
                    lid.add(BlockPos.asLong(cx + dx, TOP, cz + dz));
                }
                for (int y = LOW; y <= HIGH; y++) {
                    BlockState state;
                    if (y > TOP) {
                        state = y == TOP + 1 && filmed ? film : Blocks.AIR.defaultBlockState();
                    } else if (inShaft && y > TOP - SHAFT_DEPTH) {
                        state = Blocks.AIR.defaultBlockState();
                    } else if (inPond && y < TOP && y >= TOP - POND_DEPTH) {
                        state = water;
                    } else {
                        state = y > TOP - GROUND_LAYERS ? groundAt(cx + dx, cz + dz)
                                : Blocks.DEEPSLATE.defaultBlockState();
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
