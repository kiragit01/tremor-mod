package tremor.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * MOCK ({@code tremor.hollow.cut.Membranes}): a cell of a membrane of the creature's flesh across a tunnel. It only
 * stands in the way and takes the crosshair, a thin sheet across the middle of its cell; the flesh and the cut in it
 * are drawn by the client ({@code tremor.client.hollow.cut.MembraneClient}). Nothing breaks it by hand, in creative
 * mode neither (a blade cuts the membrane, and the server takes its cells away once it is torn open); it drops nothing.
 * A cell no membrane owns (left by a crash) takes itself away.
 */
public final class MembraneBlock extends Block {
    public static final MapCodec<MembraneBlock> CODEC = simpleCodec(MembraneBlock::new);
    /** The way through it: the tunnel's. */
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    private static final VoxelShape ACROSS_X = Block.box(7, 0, 0, 9, 16, 16), ACROSS_Z = Block.box(0, 0, 7, 16, 16, 9);
    /** How often a cell looks whether a membrane still owns it (ticks). */
    private static final int LOOK_EVERY = 100;

    public MembraneBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.Z));
    }

    @Override
    protected MapCodec<MembraneBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(AXIS) == Direction.Axis.X ? ACROSS_X : ACROSS_Z;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean movedByPiston) {
        level.scheduleTick(pos, this, LOOK_EVERY);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (tremor.hollow.cut.Membranes.owns(level, pos)) {
            level.scheduleTick(pos, this, LOOK_EVERY);
        } else {
            level.removeBlock(pos, false);
        }
    }

    /** Not even in creative mode: it stays (the client gets it back). */
    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player, boolean willHarvest,
                                       FluidState fluid) {
        return false;
    }
}
