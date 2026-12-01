package tremor.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.MultifaceSpreader;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * {@code tremor:lair_vine}, the lair's vine set down anywhere (the owner, 2026-11-26: «думаю можно не блок прям а типа
 * как настил как светящийся лешайник она будет для игры, просто рендер для игрока будет особый получается»): a thin
 * carpet on any faces of the blocks round its cell, placed as glow lichen is (vanilla's {@link MultifaceBlock}: the item
 * on a face lays it there, on another face of the same cell adds that face), shears take it whole, a face a vine.
 * Its model draws nothing: its clients draw the lair's web on its faces ({@link VineCarpetBlockEntity},
 * {@code tremor.client.lair.VineCarpets}). It never spreads by itself and bone meal does nothing to it.
 */
public final class VineCarpetBlock extends MultifaceBlock implements EntityBlock {
    public static final MapCodec<VineCarpetBlock> CODEC = simpleCodec(VineCarpetBlock::new);
    private final MultifaceSpreader spreader = new MultifaceSpreader(this);

    public VineCarpetBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<VineCarpetBlock> codec() {
        return CODEC;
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
