package tremor.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * A vein of a lair's heart ({@code tremor.lair.WorldLairs}): dark flesh grown through the oiled stone, from the heart
 * across the floor to each sleeper and up the walls. On each beat of the heart a pulse runs along it ({@link #pulse}):
 * a vein lit by it ({@link #PULSE} 1) lights its dark neighbours a moment later and dims (2), then goes dark; the dim
 * one does not light again at once, so the pulse runs outward only, as a wave along every branch. Its own faint light
 * goes with the pulse.
 */
public final class LairVeinBlock extends Block {
    public static final MapCodec<LairVeinBlock> CODEC = simpleCodec(LairVeinBlock::new);
    /** 0 dark, 1 lit by the pulse, 2 dimming after it. */
    public static final IntegerProperty PULSE = IntegerProperty.create("pulse", 0, 2);
    /** Ticks the pulse takes to the next block, and a dimming block takes to go dark. */
    static final int STEP = 2, DIM = 3;

    public LairVeinBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(PULSE, 0));
    }

    @Override
    protected MapCodec<LairVeinBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PULSE);
    }

    /** Its light by its pulse: lit 4, dimming 2, dark none. */
    static int light(BlockState state) {
        return switch (state.getValue(PULSE)) {
            case 1 -> 4;
            case 2 -> 2;
            default -> 0;
        };
    }

    /** A pulse comes into the vein at {@code pos}, if it is a dark one. */
    public static void pulse(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof LairVeinBlock vein && state.getValue(PULSE) == 0) {
            level.setBlock(pos, state.setValue(PULSE, 1), Block.UPDATE_CLIENTS);
            level.scheduleTick(pos, vein, STEP);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        int pulse = state.getValue(PULSE);
        if (pulse == 1) {
            level.setBlock(pos, state.setValue(PULSE, 2), Block.UPDATE_CLIENTS);
            level.scheduleTick(pos, this, DIM);
            for (BlockPos next : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
                if (!next.equals(pos)) {
                    pulse(level, next.immutable());
                }
            }
        } else if (pulse == 2) {
            level.setBlock(pos, state.setValue(PULSE, 0), Block.UPDATE_CLIENTS);
        }
    }
}
