package tremor.lair;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.shapes.VoxelShape;
import tremor.core.lair.LairShape;
import tremor.core.path.PathMap;

/**
 * The ground a main nest's strands lie on and creep over ({@code tremor.core.shape.NestStrand}): the blocks really there,
 * what a player broke or put there too, alike on the server ({@link MainNests}) and on each client
 * ({@code tremor.client.lair.LairNests}). A cell is open where nothing stands in it to lie on: no block, or one no
 * higher than a carpet ({@link #LOW}), lain over as the floor under it; where its chunk is not loaded, the lair as it was
 * carved stands for it.
 */
public final class NestGround {
    /** A block no higher than this (blocks: a carpet, a thin layer) is lain over as the floor under it. */
    static final double LOW = 3 / 16.0;

    private NestGround() {
    }

    /** The ground round the lair of {@code shape} whose mouth is at {@code ox, oy, oz}, cells from the mouth, each looked up once. */
    public static PathMap.Cells of(Level level, LairShape shape, int ox, int oy, int oz) {
        java.util.Map<Long, Boolean> seen = new java.util.HashMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return (x, y, z) -> seen.computeIfAbsent(LairShape.key(x, y, z), k -> {
            pos.set(ox + x, oy + y, oz + z);
            return level.isLoaded(pos) ? open(level, pos) : shape.air(x, y, z);
        });
    }

    /** Whether nothing stands at {@code pos} for a strand to lie on (it lies on the block under it). */
    public static boolean open(Level level, BlockPos pos) {
        VoxelShape c = level.getBlockState(pos).getCollisionShape(level, pos);
        return c.isEmpty() || c.max(Direction.Axis.Y) <= LOW;
    }
}
