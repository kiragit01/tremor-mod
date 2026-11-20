package tremor.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * The heart of a lair in the world ({@code tremor.lair.WorldLairs}): a clump of the creature's flesh on its socket,
 * the node inside it, beating, faster as the raid goes on ({@link #BEAT}). The one light of its cave ({@link #light}):
 * faint asleep, enough to read the middle of the cave by; brighter with every stage of the raid, which is fought in
 * its light. It cannot be broken or carried off, only touched; at the raid's end it comes loose as a node. The block
 * itself is not drawn: the clump that beats is the client's ({@code tremor.client.lair.LairVeins}), which knows when.
 */
public final class LairHeartBlock extends Block {
    public static final MapCodec<LairHeartBlock> CODEC = simpleCodec(LairHeartBlock::new);
    /** How fast it beats, as the node's look: 0 asleep, 4 at the raid's end. */
    public static final IntegerProperty BEAT = IntegerProperty.create("beat", 0, 4);
    private static final int[] LIGHT = {12, 14, 14, 15, 15};

    public LairHeartBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BEAT, 0));
    }

    /** The light it gives by how fast it beats. */
    public static int light(BlockState state) {
        return LIGHT[state.getValue(BEAT)];
    }

    @Override
    protected MapCodec<LairHeartBlock> codec() {
        return CODEC;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BEAT);
    }
}
