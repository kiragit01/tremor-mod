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
 * The creature's flesh grown into a lair's stone ({@code tremor.lair.WorldLairs}): the stalk and lumps of the socket
 * the heart stands on. On each beat of the heart it flashes ({@link #pulse}): lit ({@link #PULSE} 1) for a moment,
 * dimming (2), dark again; its own faint light goes with it. The stalk the heart stood on, once the heart is torn
 * off it at the raid's end, stays lit and bright ({@link #TORN}): the wound glows, and the cave is not left dark the
 * moment the big one rises. (The veins that run from the heart through the lair are not blocks: the client draws them
 * over the stone, {@code tremor.client.lair.LairVeins}, in this block's textures.)
 */
public final class LairVeinBlock extends Block {
    public static final MapCodec<LairVeinBlock> CODEC = simpleCodec(LairVeinBlock::new);
    /** 0 dark, 1 lit by the beat, 2 dimming after it, 3 the stalk the heart was torn off. */
    public static final IntegerProperty PULSE = IntegerProperty.create("pulse", 0, 3);
    public static final int TORN = 3;
    /** Ticks it stays lit, and then dim. */
    static final int LIT = 2, DIM = 3;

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

    /** Its light by its pulse: lit 4, dimming 2, dark none; torn, 12. */
    static int light(BlockState state) {
        return switch (state.getValue(PULSE)) {
            case 1 -> 4;
            case 2 -> 2;
            case TORN -> 12;
            default -> 0;
        };
    }

    /** The beat comes into the flesh at {@code pos}, if it is there and dark. */
    public static void pulse(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof LairVeinBlock vein && state.getValue(PULSE) == 0) {
            level.setBlock(pos, state.setValue(PULSE, 1), Block.UPDATE_CLIENTS);
            level.scheduleTick(pos, vein, LIT);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        int pulse = state.getValue(PULSE);
        if (pulse == 1) {
            level.setBlock(pos, state.setValue(PULSE, 2), Block.UPDATE_CLIENTS);
            level.scheduleTick(pos, this, DIM);
        } else if (pulse == 2) {
            level.setBlock(pos, state.setValue(PULSE, 0), Block.UPDATE_CLIENTS);
        }
    }
}
