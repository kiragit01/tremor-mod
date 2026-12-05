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
    /** Struck at up to its feelers' tips (they are cut: {@code tremor.hollow.events.Ear#cut}); stepped over as low as ever. */
    private static final VoxelShape STRUCK = Block.box(2, 0, 2, 14, 15, 14);

    /** A whole block (the veil between twin hearts, {@code TremorBlocks#HOLLOW_VEIL}), not the ear's low one. */
    private final boolean whole;

    public HollowEarBlock(Properties properties, boolean whole) {
        super(properties);
        this.whole = whole;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return whole ? net.minecraft.world.phys.shapes.Shapes.block() : STRUCK;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return whole ? net.minecraft.world.phys.shapes.Shapes.block() : SHAPE;
    }
}
