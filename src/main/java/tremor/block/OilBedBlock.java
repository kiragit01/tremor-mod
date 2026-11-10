package tremor.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import tremor.fluid.TremorFluids;

/**
 * The bed of the black oil: a block 13/16 high that always holds a source of the oil ({@link TremorFluids}), so the oil
 * stands about a pixel over it and about two pixels below the top of the ground around, a shallow pool sunk into the
 * plain. The oil moves bodies as water does, so it is slow to wade and quick to cross hopping (its depth is below the
 * swim threshold, so a jump from the bed is an ordinary jump). It is never dry, so it needs no waterlogged property;
 * the fluid tick is scheduled the way vanilla's waterlogged blocks do.
 */
public class OilBedBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 13, 16);

    public OilBedBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        level.scheduleTick(pos, TremorFluids.OIL.get(), TremorFluids.OIL.get().getTickDelay(level));
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return TremorFluids.OIL.get().getSource(false);
    }
}
