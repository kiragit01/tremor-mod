package tremor.item;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import tremor.config.TremorConfig;
import tremor.core.math.Vec3;
import tremor.entity.TremorEntity;
import tremor.entity.TremorManager;
import tremor.entity.TremorRuntime;

/**
 * The geophone (SPEC 15, stage 5: the alarm for a base): a block that listens to the ground for the entity, not for
 * players. With the entity within {@code items.geophoneRange} blocks it gives a redstone signal, the stronger the
 * nearer ({@link Sensing#power}), and a comparator reads the entity's stage ({@link Sensing#stageSignal}). It is an
 * iron plate with a copper housing and a needle (models from {@code tools/traplook.py}): while it hears something the
 * needle sweeps from side to side, a small swing far off and a wide one near, the pips on its plate light by thirds of
 * the signal (light level 3) and it sheds dust. It checks every {@value #INTERVAL} ticks (a scheduled tick, kept with
 * the chunk).
 */
public class GeophoneBlock extends Block {
    public static final MapCodec<GeophoneBlock> CODEC = simpleCodec(GeophoneBlock::new);
    public static final IntegerProperty POWER = BlockStateProperties.POWER;
    /** The needle's side while it hears: flips at every check, so it sweeps. A look only, nothing reads it. */
    public static final BooleanProperty SWING = BooleanProperty.create("swing");
    /** Ticks between two checks. */
    static final int INTERVAL = 10;
    /** The plate and the housing (the needle and the pips pass through): one stands on it, a step up. */
    private static final VoxelShape SHAPE = Shapes.or(Block.box(1, 0, 1, 15, 2, 15), Block.box(5, 2, 5, 11, 6, 11));

    public GeophoneBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(POWER, 0).setValue(SWING, false));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(POWER, SWING);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!level.isClientSide && !old.is(this)) {
            level.scheduleTick(pos, this, INTERVAL);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        TremorEntity entity = heard(level, pos);
        int power = entity == null ? 0 : Sensing.power(distance(entity, pos), range());
        BlockState next = state.setValue(POWER, power).setValue(SWING, power > 0 && !state.getValue(SWING));
        if (power != state.getValue(POWER)) {
            level.setBlock(pos, next, Block.UPDATE_ALL);
        } else if (next != state) {
            level.setBlock(pos, next, Block.UPDATE_CLIENTS); // the needle's side only: nothing for the neighbours
        }
        level.updateNeighbourForOutputSignal(pos, this);
        level.scheduleTick(pos, this, INTERVAL);
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(POWER);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        if (state.getValue(POWER) == 0 || !(level instanceof ServerLevel server)) {
            return 0;
        }
        TremorEntity entity = heard(server, pos);
        return entity == null ? 0 : Sensing.stageSignal(entity.stage());
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        int power = state.getValue(POWER);
        if (power > 0 && random.nextInt(18 - power) < 2) {
            level.addParticle(new BlockParticleOption(ParticleTypes.FALLING_DUST, state), pos.getX() + random.nextDouble(),
                    pos.getY() + 1.02, pos.getZ() + random.nextDouble(), 0, 0, 0);
        }
    }

    /** The level's entity nearest to {@code pos}, if it is within range; null otherwise. */
    private static TremorEntity heard(ServerLevel level, BlockPos pos) {
        TremorRuntime runtime = TremorManager.nearest(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        TremorEntity entity = runtime == null ? null : runtime.entity();
        return entity != null && distance(entity, pos) < range() ? entity : null;
    }

    private static double distance(TremorEntity entity, BlockPos pos) {
        Vec3 at = entity.crawler().position();
        return at.distance(new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
    }

    private static double range() {
        return TremorConfig.COMMON.geophoneRange.getAsDouble();
    }
}
