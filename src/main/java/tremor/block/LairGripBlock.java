package tremor.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import tremor.core.lair.Grip;

/**
 * The creature's flesh that grips a world lair's heart on its socket ({@code tremor.lair.WorldLairs}, {@link Grip}):
 * fingers of it at the corners round the heart, knuckled lumps leaning in to it, rooted on the floor ({@link #KIND},
 * {@link #TURN}). Not broken as blocks are: a crack opens down a finger ({@link #CRACK}), its points waiting, lit from
 * within by the heart's light through it, the one to strike lit brightest; struck with a pickaxe the lit one bursts.
 * It lets the heart's light through as air does.
 */
public final class LairGripBlock extends Block {
    public static final MapCodec<LairGripBlock> CODEC = simpleCodec(LairGripBlock::new);
    /** How this cell of a finger looks: {@link Grip#WHOLE}, {@link Grip#MARKED}, {@link Grip#LIT}, {@link Grip#BURST}. */
    public static final IntegerProperty CRACK = IntegerProperty.create("crack", Grip.WHOLE, Grip.BURST);
    /** What part of the finger: {@link Grip#ROOT}, {@link Grip#FOOT}, {@link Grip#KNUCKLE}, {@link Grip#TIP}. */
    public static final IntegerProperty KIND = IntegerProperty.create("kind", Grip.ROOT, Grip.TIP);
    /** Quarter turns clockwise seen from above ({@link Grip.Finger#turn}): 0 leans to the north-west. */
    public static final IntegerProperty TURN = IntegerProperty.create("turn", 0, 3);
    /** Each kind's lumps (as its model's, pixels) leaning to the north-west, for hitting and standing on. */
    private static final int[][][] LUMPS = {
            {{1, 0, 1, 15, 5, 14}, {4, 0, 0, 11, 7, 7}},
            {{2, 0, 2, 15, 6, 15}, {1, 6, 1, 12, 16, 12}},
            {{1, 0, 1, 11, 16, 11}, {0, 5, 0, 12, 11, 12}},
            {{1, 0, 1, 11, 10, 11}, {0, 4, 0, 7, 10, 7}},
    };
    private static final VoxelShape[][] SHAPES = new VoxelShape[4][4];

    static {
        for (int kind = 0; kind < 4; kind++) {
            for (int turn = 0; turn < 4; turn++) {
                VoxelShape shape = net.minecraft.world.phys.shapes.Shapes.empty();
                for (int[] b : LUMPS[kind]) {
                    int x1 = b[0], z1 = b[2], x2 = b[3], z2 = b[5];
                    for (int t = 0; t < turn; t++) { // a quarter turn clockwise: (x, z) to (16 - z, x)
                        int nx1 = 16 - z2, nx2 = 16 - z1;
                        z1 = x1;
                        z2 = x2;
                        x1 = nx1;
                        x2 = nx2;
                    }
                    shape = net.minecraft.world.phys.shapes.Shapes.or(shape, Block.box(x1, b[1], z1, x2, b[4], z2));
                }
                SHAPES[kind][turn] = shape;
            }
        }
    }

    public LairGripBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(CRACK, Grip.WHOLE).setValue(KIND, Grip.KNUCKLE)
                .setValue(TURN, 0));
    }

    /** Every cell of {@code finger} as it stands whole: {x, y, z} of the lair's own cells and the state there. */
    public static void whole(Grip.Finger finger, java.util.function.BiConsumer<int[], BlockState> set) {
        BlockState grip = TremorBlocks.LAIR_GRIP.get().defaultBlockState().setValue(TURN, finger.turn());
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

    /** Whether it glows of itself (drawn at full light): its crack while lit from within. */
    static boolean glows(BlockState state) {
        int crack = state.getValue(CRACK);
        return crack == Grip.MARKED || crack == Grip.LIT;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(KIND)][state.getValue(TURN)];
    }

    @Override
    protected MapCodec<LairGripBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(CRACK, KIND, TURN);
    }
}
