package tremor.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Layers of the wasteland's ground, two pixels each, 1 to 7 of them (a whole block is a full ground block), for the
 * soft relief of the plain. Unlike vanilla's snow layer, the player collides with exactly what is drawn.
 */
public class WastelandLayerBlock extends Block {
    public static final int MAX = 7;
    public static final IntegerProperty LAYERS = IntegerProperty.create("layers", 1, MAX);
    private static final VoxelShape[] SHAPES = new VoxelShape[MAX + 1];

    static {
        for (int i = 1; i <= MAX; i++) {
            SHAPES[i] = Block.box(0, 0, 0, 16, 2 * i, 16);
        }
    }

    public WastelandLayerBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LAYERS, 1));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LAYERS);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(LAYERS)];
    }

    /** Light passes over the layer as over a slab, not through a whole block. */
    @Override
    protected boolean useShapeForLightOcclusion(BlockState state) {
        return true;
    }
}
