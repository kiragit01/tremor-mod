package tremor.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The ear of the hollow's events ({@code tremor.hollow.events.Ear}) as a block: what is stepped over and broken to
 * kill it. Nothing of it is drawn by the game: the clients draw the drum that stands in it
 * ({@code tremor.client.hollow.parts.EventLooks}). Low, as the sculk sensor it stood in for.
 */
public final class HollowEarBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(2, 0, 2, 14, 7, 14);

    public HollowEarBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
