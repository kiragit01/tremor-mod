package tremor.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import tremor.config.TremorConfig;
import tremor.core.behavior.TrapRules;

import java.util.List;

/**
 * {@code tremor:node}, the holding half of the trap ({@link TrapRules}): a node of the copy of space (the same as the
 * hollow's, its lore) set in the ground, opened only from outside, by a {@link ThumperBlock}'s strike through a tremor
 * pressed against it ({@code tremor.entity.Traps}). What it holds ({@link NodeBlockEntity}) shows: the fuller, the
 * faster it beats ({@link #FILL}: its texture and the beat of its scheduled tick), oil and cracks creep over the ground
 * round it, things stir under it, and a comparator reads it as a composter. Broken it bursts as strongly as what it
 * holds; dug out with Silk Touch it keeps its tremors (the item carries them).
 */
public final class NodeBlock extends Block implements EntityBlock {
    public static final MapCodec<NodeBlock> CODEC = simpleCodec(NodeBlock::new);
    /** How full it is, as {@link TrapRules#stage}: 0 empty to 4. */
    public static final IntegerProperty FILL = IntegerProperty.create("fill", 0, TrapRules.STAGES);

    public NodeBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FILL, 0));
    }

    @Override
    protected MapCodec<NodeBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FILL);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new NodeBlockEntity(pos, state);
    }

    /** The places of every node ({@code items.nodeCapacity}). */
    public static int capacity() {
        return TremorConfig.COMMON.nodeCapacity.get();
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!level.isClientSide && !old.is(this)) {
            level.scheduleTick(pos, this, TrapRules.beatTicks(state.getValue(FILL)));
        }
    }

    /** A node set down from an item has its tremors by now ({@code BlockItem} loads them first): its look follows. */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof NodeBlockEntity node) {
            node.changed();
        }
    }

    /** A beat: the next one comes sooner the fuller it is. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof NodeBlockEntity node) {
            node.beat(level, random);
        }
        level.scheduleTick(pos, this, TrapRules.beatTicks(state.getValue(FILL)));
    }

    /** Once it is bursting nobody digs it out. */
    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof NodeBlockEntity node && node.bursting() ? 0
                : super.getDestroyProgress(state, player, level, pos);
    }

    /** Dug out with Silk Touch it is carried off whole; anything else that takes it bursts it ({@link #onRemove}). */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (level.getBlockEntity(pos) instanceof NodeBlockEntity node && player.hasCorrectToolForDrops(state, level, pos)
                && EnchantmentHelper.getItemEnchantmentLevel(level.registryAccess().registryOrThrow(
                        Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.SILK_TOUCH), player.getMainHandItem()) > 0) {
            node.carried = true;
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    /** Its only drop: itself with what it holds, to Silk Touch on the right tool (it has no loot table). */
    @Override
    public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state, BlockEntity entity,
                              ItemStack tool) {
        super.playerDestroy(level, player, pos, state, entity, tool);
        if (entity instanceof NodeBlockEntity node && node.carried) {
            popResource(level, pos, item(node.held()));
        }
    }

    /** Gone any way but carried off (broken, blown up, torn by a tremor): it bursts with what it holds. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!level.isClientSide && !state.is(newState.getBlock()) && level instanceof ServerLevel server
                && level.getBlockEntity(pos) instanceof NodeBlockEntity node) {
            node.gone(server, !node.carried);
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof NodeBlockEntity node ? TrapRules.comparator(node.held(), capacity()) : 0;
    }

    /** Things stir under it, more often the fuller it is: a squelch, a low rumble, crumbs off the ground over it. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        int fill = state.getValue(FILL);
        if (fill == 0 || random.nextInt(TrapRules.STAGES + 2) >= fill) {
            return;
        }
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        level.playLocalSound(x, y, z, random.nextInt(3) == 0 ? tremor.sound.TremorSounds.RUMBLE.get()
                        : tremor.sound.TremorSounds.PULL.get(), net.minecraft.sounds.SoundSource.BLOCKS,
                0.15f + 0.1f * fill, 0.55f + random.nextFloat() * 0.25f, false);
    }

    /** What it does, and what it holds if anything. */
    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines,
                                TooltipFlag flag) {
        lines.add(Component.translatable("block.tremor.node.opens").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("block.tremor.node.bursts").withStyle(ChatFormatting.GRAY));
        int held = held(stack);
        if (held > 0) {
            lines.add(Component.translatable("block.tremor.node.holds", held, capacity())
                    .withStyle(ChatFormatting.DARK_RED));
        }
    }

    /** A node's item holding {@code held} tremors. */
    public static ItemStack item(int held) {
        ItemStack stack = new ItemStack(TremorBlocks.NODE_ITEM.get());
        if (held > 0) {
            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            tag.putInt(NodeBlockEntity.HELD, held);
            net.minecraft.world.item.BlockItem.setBlockEntityData(stack, TremorBlocks.NODE_ENTITY.get(), tag);
        }
        return stack;
    }

    /** How many tremors a node's item holds. */
    public static int held(ItemStack stack) {
        CustomData data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
        return data == null ? 0 : data.copyTag().getInt(NodeBlockEntity.HELD);
    }
}
