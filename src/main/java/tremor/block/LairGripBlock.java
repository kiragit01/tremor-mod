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
 * The cells of the grip of the creature's flesh that clasps a world lair's heart on its socket
 * ({@code tremor.lair.WorldLairs}, {@link Grip}): its points and its roots. The block itself is not drawn: the fingers
 * are the client's ({@code tremor.client.lair.LairGrip}), curving up from the floor and over onto the heart, each cell
 * the stretch of a finger in it and the point of its crack there ({@link #CRACK}: waiting, lit from within by the
 * heart's light, the one to strike lit brightest, burst). Not broken as blocks are: struck with a pickaxe, its lit
 * point bursts. It lets the heart's light through as air does.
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

    /** Every cell of {@code finger} as it stands whole: {x, y, z} of the lair's own cells and the state there. */
    public static void whole(Grip.Finger finger, java.util.function.BiConsumer<int[], BlockState> set) {
        BlockState grip = TremorBlocks.LAIR_GRIP.get().defaultBlockState();
        for (int i = 0; i < finger.points().size(); i++) {
            set.accept(finger.points().get(i), grip.setValue(KIND, finger.kind(i)));
        }
        for (int[] root : finger.roots()) {
            set.accept(root, grip.setValue(KIND, Grip.ROOT));
        }
    }

    /** Its light: the heart's through the crack, faint where it waits, more at the point to strike. */
    static int light(BlockState state) {
        return switch (state.getValue(CRACK)) {
            case Grip.MARKED -> 2;
            case Grip.LIT -> 6;
            default -> 0;
        };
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
