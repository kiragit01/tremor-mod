package tremor.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import tremor.core.lair.Grip;

/**
 * The looks of the grip of the creature's flesh that clasps a world lair's heart on its socket
 * ({@code tremor.lair.WorldLairs}, {@link Grip}): its models are what the client draws the fingers with
 * ({@code tremor.client.lair.LairGrip}: {@link #CRACK} waiting, lit from within by the heart's light, the one to strike
 * lit brightest, burst). Never placed any more (the owner, 2026-11-21: its invisible blocks were seen, caught the hits
 * meant for a small one and could be stood on): the grip has no blocks, its clients keep their players off it as off
 * an entity. One left in an older world (a point or a root of a lair formed before) goes once its lair is near; till
 * then it is as it was.
 */
public final class LairGripBlock extends Block {
    public static final MapCodec<LairGripBlock> CODEC = simpleCodec(LairGripBlock::new);
    /** How this point of a finger looks: {@link Grip#WHOLE}, {@link Grip#MARKED}, {@link Grip#LIT}, {@link Grip#BURST}. */
    public static final IntegerProperty CRACK = IntegerProperty.create("crack", Grip.WHOLE, Grip.BURST);
    /** What part of the finger: {@link Grip#ROOT}, {@link Grip#FOOT}, {@link Grip#KNUCKLE}, {@link Grip#TIP}. */
    public static final IntegerProperty KIND = IntegerProperty.create("kind", Grip.ROOT, Grip.TIP);
    /** A root low on the floor; a point the finger's stretch up through its cell. */
    private static final VoxelShape ROOT = Block.box(1, 0, 1, 15, 6, 15), POINT = Block.box(3, 0, 3, 13, 16, 13);

    public LairGripBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(CRACK, Grip.WHOLE).setValue(KIND, Grip.KNUCKLE));
    }

    /** Its light: the heart's through the crack, faint where it waits, more at the point to strike. */
    static int light(BlockState state) {
        return Grip.light(state.getValue(CRACK));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(KIND) == Grip.ROOT ? ROOT : POINT;
    }

    @Override
    protected MapCodec<LairGripBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(CRACK, KIND);
    }
}
