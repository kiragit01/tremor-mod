package tremor.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.core.behavior.TrapRules;
import tremor.core.math.Vec3;
import tremor.network.TremorStepRipplePayload;
import tremor.sound.TremorSounds;

import java.util.List;

/**
 * {@code tremor:thumper}, the striking half of the trap ({@link TrapRules}): while it has a redstone signal it strikes
 * the ground every {@value #STRIKE_TICKS} ticks. Each stroke its collar lifts on the rod with a ratchet's clicks, hangs
 * and falls on the block under it ({@link TrapRules#collar}, drawn by the clients from {@link ThumperBlockEntity}); a
 * stroke once begun is finished. Each blow is loud in the tremors' hearing, so it calls them from around, and throws
 * up the ground's chips round the column's foot and a small ring wave of the ground. Over a {@link NodeBlock} the
 * strike passes into the node through a tremor pressed against it ({@code tremor.entity.Traps}); otherwise it just goes
 * into the ground. One scheduled tick at a time carries the strokes on.
 */
public final class ThumperBlock extends Block implements EntityBlock {
    public static final MapCodec<ThumperBlock> CODEC = simpleCodec(ThumperBlock::new);
    /** Where its stroke is: 0 it just struck (the collar settles and lies), 1 under way (lift, hang, fall), 2 ready. */
    public static final IntegerProperty HAMMER = IntegerProperty.create("hammer", 0, 2);
    /** Ticks from a strike to the next while the signal lasts. */
    static final int STRIKE_TICKS = 40;
    /** The step ripple's event id that means a blow's ground ring instead ({@code client.awakening.ThumpRing}). */
    public static final int THUMP_RING = -1;
    /** Spots round the column's foot a blow throws the ground's chips from; players this near (blocks) see its ring. */
    private static final int CHIPS = 20, RING_REACH = 64;

    public ThumperBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(HAMMER, 2));
    }

    @Override
    protected MapCodec<ThumperBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HAMMER);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ThumperBlockEntity(pos, state);
    }

    /** The clients click the ratchet themselves, in step with the collar they draw. */
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                  BlockEntityType<T> type) {
        return level.isClientSide ? (l, pos, s, thumper) -> ((ThumperBlockEntity) thumper).click() : null;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!level.isClientSide && !old.is(this) && level.hasNeighborSignal(pos)) {
            level.scheduleTick(pos, this, 2);
        }
    }

    /** A signal coming on starts the strokes (a tick already waiting carries them on by itself). */
    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from,
                                   boolean moved) {
        if (!level.isClientSide && state.getValue(HAMMER) == 2 && level.hasNeighborSignal(pos)) {
            level.scheduleTick(pos, this, 2);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        int hammer = state.getValue(HAMMER);
        if (hammer == 1) {
            level.setBlock(pos, state.setValue(HAMMER, 0), Block.UPDATE_CLIENTS);
            strike(level, pos, random);
            level.scheduleTick(pos, this, STRIKE_TICKS - TrapRules.BLOW);
        } else if (level.hasNeighborSignal(pos)) {
            level.setBlock(pos, state.setValue(HAMMER, 1), Block.UPDATE_CLIENTS);
            if (level.getBlockEntity(pos) instanceof ThumperBlockEntity thumper) {
                thumper.begin(level.getGameTime());
            }
            level.scheduleTick(pos, this, TrapRules.BLOW);
        } else if (hammer == 0) {
            level.setBlock(pos, state.setValue(HAMMER, 2), Block.UPDATE_CLIENTS);
        }
    }

    /**
     * The collar hits the block under it: the blow heard, crumbs of that block, a low puff of the ground's own chips
     * round the column's foot, the ground's own ring wave on the clients near, and the tremors told.
     */
    private static void strike(ServerLevel level, BlockPos pos, RandomSource random) {
        BlockPos under = pos.below();
        BlockState ground = level.getBlockState(under);
        float pitch = 0.8f + random.nextFloat() * 0.15f;
        level.playSound(null, pos, SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.BLOCKS, 1.4f, pitch * 0.7f);
        level.playSound(null, pos, TremorSounds.THUMP.get(), SoundSource.BLOCKS, 2.5f, pitch);
        if (!ground.isAir()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), pos.getX() + 0.5, pos.getY() + 0.05,
                    pos.getZ() + 0.5, 6 + random.nextInt(6), 0.45, 0.02, 0.45, 0.12);
        }
        for (int k = 0; k < CHIPS; k++) {
            double a = (k + random.nextDouble() * 0.7) * Math.PI * 2 / CHIPS, r = 0.5 + random.nextDouble() * 0.25;
            double x = pos.getX() + 0.5 + Math.cos(a) * r, z = pos.getZ() + 0.5 + Math.sin(a) * r;
            BlockPos top = BlockPos.containing(x, pos.getY() + 1, z);
            for (int dy = 0; dy < 4 && level.getBlockState(top).isAir(); dy++) {
                top = top.below();
            }
            BlockState s = level.getBlockState(top);
            if (s.isAir() || s.is(TremorBlocks.NODE.get()) || !s.isCollisionShapeFullBlock(level, top)) {
                continue; // no ground there, or the column's own
            }
            // The game's breaking specks of that ground: each flies its own way, under a block high, and falls back.
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), x, top.getY() + 1.02, z,
                    1 + random.nextInt(2), 0, 0, 0, 0);
        }
        Vec3 foot = new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        PacketDistributor.sendToPlayersNear(level, null, foot.x(), foot.y(), foot.z(), RING_REACH,
                new TremorStepRipplePayload(THUMP_RING, foot, level.getGameTime(), 1));
        tremor.entity.Traps.struck(level, pos);
        if (level.getBlockEntity(pos) instanceof ThumperBlockEntity thumper && thumper.calls(level.getGameTime())) {
            call(level, pos, random);
        }
    }

    /**
     * Beating on for long, it calls a tremor up out of the ground {@link TrapRules#CALL_LEAST} to
     * {@link TrapRules#CALL_MOST} blocks off, which then hears it as any other does; none past the level's most.
     */
    private static void call(ServerLevel level, BlockPos pos, RandomSource random) {
        if (tremor.entity.TremorManager.runtimes(level).size() >= tremor.config.Difficulty.current()
                .maxTremors(tremor.config.TremorConfig.COMMON.spawn.maxEntities.get())) {
            return;
        }
        for (int tries = 0; tries < 8; tries++) {
            double a = random.nextDouble() * Math.PI * 2;
            double d = TrapRules.CALL_LEAST + random.nextDouble() * (TrapRules.CALL_MOST - TrapRules.CALL_LEAST);
            BlockPos at = BlockPos.containing(pos.getX() + 0.5 + Math.cos(a) * d, pos.getY(),
                    pos.getZ() + 0.5 + Math.sin(a) * d);
            tremor.entity.TremorEntity risen = tremor.entity.TremorManager.spawn(level, at, true, false);
            if (risen != null) {
                tremor.Tremor.LOGGER.info("Thumper at {} has beaten on for {} s: it calls tremor #{} up {} blocks off",
                        pos.toShortString(), TrapRules.CALL_AFTER / 20, risen.instance(), Math.round(d));
                return;
            }
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines,
                                TooltipFlag flag) {
        lines.add(Component.translatable("block.tremor.thumper.strikes").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("block.tremor.thumper.node").withStyle(ChatFormatting.GRAY));
    }
}
