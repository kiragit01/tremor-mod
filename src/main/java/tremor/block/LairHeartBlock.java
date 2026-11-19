package tremor.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * The heart of a lair in the world ({@code tremor.lair.WorldLairs}): the node set in its socket, the same flesh as the
 * trap's node (its textures, {@code node_0} to {@code node_4}), beating faster as the raid goes on ({@link #BEAT}). It
 * cannot be broken or carried off, only touched; at the raid's end it comes loose as a node. The lair beats it.
 */
public final class LairHeartBlock extends Block {
    public static final MapCodec<LairHeartBlock> CODEC = simpleCodec(LairHeartBlock::new);
    /** How fast it beats, as the node's look: 0 asleep, 4 at the raid's end. */
    public static final IntegerProperty BEAT = IntegerProperty.create("beat", 0, 4);

    public LairHeartBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BEAT, 0));
    }

    @Override
    protected MapCodec<LairHeartBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BEAT);
    }
}
