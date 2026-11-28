package tremor.wasteland;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import tremor.Tremor;
import tremor.core.shape.DrainedBed;
import tremor.network.TremorMiragePayload;

/**
 * The wasteland's mirage, the server's part: pieces of the player's own world for their client to draw far off at the
 * sides of the run and beyond the lake once the avalanche has begun, glitching (the owner, 2026-11-26: "чанки из
 * обычного мира разные", "фейк блоками дешево рендерить", never where the player could get to). A few whole chunks round
 * the place the player is taken from, cut out of its surface with everything standing on it, down a ragged few blocks
 * under the ground, their outer columns frayed: read once as they are taken, while those chunks are still loaded (no
 * chunk is ever loaded for it); the client is told at every arrival ({@link Wasteland}).
 */
final class Mirage {
    /** Chunks cut at most, from within this many chunks of where the player was taken. */
    static final int PIECES = 6, REACH = 4;
    /** A piece is this high at most (blocks): what stands higher on it (a tall tree's crown) is left out. */
    static final int HIGH = 30;
    /** How far under its ground a column of a piece goes (blocks): at least, and up to this much more in its middle. */
    static final int UNDER = 1, UNDER_MORE = 6;

    private Mirage() {
    }

    /** Pieces cut round {@code home} in {@code level}; none in a level with a roof, whose top is no surface. */
    static TremorMiragePayload cut(ServerLevel level, Vec3 home, long seed) {
        if (level.dimensionType().hasCeiling()) {
            return TremorMiragePayload.NONE;
        }
        long started = System.nanoTime();
        int hx = (int) Math.floor(home.x) >> 4, hz = (int) Math.floor(home.z) >> 4;
        List<ChunkPos> near = new ArrayList<>();
        for (int dx = -REACH; dx <= REACH; dx++) {
            for (int dz = -REACH; dz <= REACH; dz++) {
                near.add(new ChunkPos(hx + dx, hz + dz));
            }
        }
        Collections.shuffle(near, new java.util.Random(seed ^ 0x31A6EL));
        List<TremorMiragePayload.Piece> pieces = new ArrayList<>();
        int bytes = 0;
        for (int i = 0; i < near.size() && pieces.size() < PIECES; i++) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(near.get(i).x, near.get(i).z);
            TremorMiragePayload.Piece piece = chunk == null ? null : cut(level, chunk);
            if (piece != null) {
                pieces.add(piece);
                bytes += piece.cells().length;
            }
        }
        Tremor.LOGGER.info("wasteland mirage: {} chunks cut round {} {} in {} ({} KB) in {} ms", pieces.size(),
                (int) home.x, (int) home.z, level.dimension().location(), bytes / 1024, (System.nanoTime() - started) / 1_000_000);
        return new TremorMiragePayload(pieces);
    }

    /** One chunk cut out of the surface, or null where it is much water, or too steep to cut out whole. */
    private static TremorMiragePayload.Piece cut(ServerLevel level, LevelChunk chunk) {
        int baseX = chunk.getPos().getMinBlockX(), baseZ = chunk.getPos().getMinBlockZ();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int[] ground = new int[256], top = new int[256];
        int wet = 0;
        for (int i = 0; i < 256; i++) {
            int x = i & 15, z = i >> 4;
            ground[i] = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            while (chunk.getBlockState(pos.set(baseX + x, ground[i], baseZ + z)).is(BlockTags.LOGS)) {
                ground[i]--; // down a trunk to the ground it stands on
            }
            top[i] = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            if (!chunk.getFluidState(pos.set(baseX + x, top[i], baseZ + z)).isEmpty()) {
                wet++;
            }
        }
        int[] sorted = ground.clone();
        Arrays.sort(sorted);
        int base = sorted[128];
        if (wet > 256 / 4 || sorted[235] - sorted[20] > 10) {
            return null;
        }
        int[] bottom = new int[256];
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int i = 0; i < 256; i++) {
            int x = i & 15, z = i >> 4;
            double edge = Math.max(Math.abs(x - 7.5), Math.abs(z - 7.5)) / 7.5; // 0.07 in the middle, 1 at the rim
            double h = DrainedBed.hash(baseX + x, baseZ + z), g = DrainedBed.hash((baseZ + z) * 7, (baseX + x) * 3);
            if (edge > 0.99 && h < 0.4 || edge > 0.85 && h < 0.12) {
                bottom[i] = Integer.MAX_VALUE; // frayed: the rim's columns left out a few at a time, one or two further in
                continue;
            }
            // Torn out of the ground: deepest in its middle, shallow at its rim, ragged column by column; where a wall
            // stands, from the ground round it.
            bottom[i] = Math.min(ground[i], base + 2) - UNDER - (int) Math.round((1 - edge * edge) * UNDER_MORE * (0.4 + 0.6 * g));
            low = Math.min(low, bottom[i]);
            high = Math.max(high, top[i]);
        }
        int height = Math.min(HIGH, high - low + 1);
        Map<BlockState, Integer> index = new HashMap<>();
        List<Integer> palette = new ArrayList<>();
        byte[] cells = new byte[256 * height];
        for (int i = 0; i < 256; i++) {
            int x = i & 15, z = i >> 4;
            for (int y = bottom[i]; y <= Math.min(top[i], low + height - 1); y++) {
                BlockState state = chunk.getBlockState(pos.set(baseX + x, y, baseZ + z));
                if (state.isAir() || state.getBlock() instanceof LiquidBlock) {
                    continue; // water and lava are drawn by the game's own way for them only: left out
                }
                Integer k = index.get(state);
                if (k == null) {
                    if (palette.size() == 255) {
                        continue; // a chunk this rich keeps its first 255 kinds
                    }
                    index.put(state, k = palette.size());
                    palette.add(Block.getId(state));
                }
                cells[((y - low) * 16 + z) * 16 + x] = (byte) (k + 1);
            }
        }
        BlockPos middle = new BlockPos(baseX + 8, base, baseZ + 8);
        Biome biome = level.getBiome(middle).value();
        return new TremorMiragePayload.Piece(height, base - low, biome.getGrassColor(middle.getX(), middle.getZ()),
                biome.getFoliageColor(), palette.stream().mapToInt(Integer::intValue).toArray(), cells);
    }
}
