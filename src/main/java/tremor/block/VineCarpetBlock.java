package tremor.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.MultifaceSpreader;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * {@code tremor:lair_vine}, the lair's vine set down anywhere (the owner, 2026-11-26: «думаю можно не блок прям а типа
 * как настил как светящийся лешайник она будет для игры, просто рендер для игрока будет особый получается»): a thin
 * carpet on any faces of the blocks round its cell, placed as glow lichen is (vanilla's {@link MultifaceBlock}: the item
 * on a face lays it there, on another face of the same cell adds that face), shears take it whole, a face a vine.
 * Its model draws nothing: its clients draw the lair's web on its faces ({@link VineCarpetBlockEntity},
 * {@code tremor.client.lair.VineCarpets}). It never spreads by itself and bone meal does nothing to it. Water does not
 * wash it away (the owner, 2026-12-02: «думаю смывать водой не должно»): as glow lichen's, its cell holds water
 * (waterlogged; laid in water it is so), and water flowing onto it leaves it.
 */
public final class VineCarpetBlock extends MultifaceBlock implements EntityBlock, SimpleWaterloggedBlock {
    public static final MapCodec<VineCarpetBlock> CODEC = simpleCodec(VineCarpetBlock::new);
    private static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    private final MultifaceSpreader spreader = new MultifaceSpreader(this);

    public VineCarpetBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(WATERLOGGED, false));
    }

    @Override
    protected MapCodec<VineCarpetBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(WATERLOGGED);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState, LevelAccessor level,
                                     BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getFluidState().isEmpty();
    }

    @Override
    public MultifaceSpreader getSpreader() {
        return spreader;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new VineCarpetBlockEntity(pos, state);
    }
}
