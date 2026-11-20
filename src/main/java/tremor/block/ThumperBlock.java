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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import tremor.sound.TremorSounds;

import java.util.List;

/**
 * {@code tremor:thumper}, the striking half of the trap ({@link tremor.core.behavior.TrapRules}): while it has a
 * redstone signal it strikes the ground every {@value #STRIKE_TICKS} ticks, its hammer dropping on the block under it
 * and rising again ({@link #HAMMER}), each strike loud in the tremors' hearing, so it calls them from around. Over a
 * {@link NodeBlock} the strike passes into the node through a tremor pressed against it ({@code tremor.entity.Traps});
 * otherwise it just goes into the ground. One scheduled tick at a time carries the hammer and the strikes on.
 */
public final class ThumperBlock extends Block {
    public static final MapCodec<ThumperBlock> CODEC = simpleCodec(ThumperBlock::new);
    /** Where its hammer is: 0 down (it just struck), 1 rising, 2 up and ready. */
    public static final IntegerProperty HAMMER = IntegerProperty.create("hammer", 0, 2);
    /** Ticks from a strike to the next while the signal lasts. */
    static final int STRIKE_TICKS = 40;
    /** The hammer lies this long after a strike, then rises this long. */
    private static final int LIE_TICKS = 6, RISE_TICKS = 10;
    /** The step ripple's event id that means a blow's ground ring instead ({@code client.awakening.ThumpRing}). */
    public static final int THUMP_RING = -1;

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
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!level.isClientSide && !old.is(this) && level.hasNeighborSignal(pos)) {
            level.scheduleTick(pos, this, 2);
        }
    }

    /** A signal coming on starts the strikes (a tick already waiting carries them on by itself). */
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
        if (hammer == 0) {
            level.setBlock(pos, state.setValue(HAMMER, 1), Block.UPDATE_CLIENTS);
            level.scheduleTick(pos, this, RISE_TICKS);
        } else if (hammer == 1) {
            level.setBlock(pos, state.setValue(HAMMER, 2), Block.UPDATE_CLIENTS);
            level.scheduleTick(pos, this, STRIKE_TICKS - LIE_TICKS - RISE_TICKS);
        } else if (level.hasNeighborSignal(pos)) {
            level.setBlock(pos, state.setValue(HAMMER, 0), Block.UPDATE_CLIENTS);
            strike(level, pos, random);
            level.scheduleTick(pos, this, LIE_TICKS);
        }
    }

    /** The hammer hits the block under it: the blow heard, crumbs of that block, and the tremors told. */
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
        tremor.entity.Traps.struck(level, pos);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines,
                                TooltipFlag flag) {
        lines.add(Component.translatable("block.tremor.thumper.strikes").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("block.tremor.thumper.node").withStyle(ChatFormatting.GRAY));
    }
}
