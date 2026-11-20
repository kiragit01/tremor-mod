package tremor.block;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import tremor.Tremor;
import tremor.item.GeophoneBlock;
import tremor.item.TremorItems;

import java.util.List;

/**
 * Prototype only (proto/traplook): the geophone's and the thumper's looks to choose from, set side by side in the game.
 * Each variant is the real block's class with the real block's properties, only its model differs (and a geophone's
 * outline, which follows its lower model), so a trap built of variants works as the real one. {@code /tremor trap
 * look} builds a row of columns in front of the player. Delete this class, its two calls and the variants' assets once
 * a look is chosen.
 */
public final class TrapLook {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Tremor.MODID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Tremor.MODID);

    public static final DeferredBlock<GeophoneBlock> GEOPHONE_A = geophone("a", Shapes.or(
            Block.box(1, 0, 1, 15, 2, 15), Block.box(5, 2, 5, 11, 6, 11)));
    public static final DeferredBlock<GeophoneBlock> GEOPHONE_B = geophone("b", Shapes.or(
            Block.box(2, 0, 2, 14, 13, 14), Block.box(3, 13, 6, 13, 16, 10)));
    public static final DeferredBlock<GeophoneBlock> GEOPHONE_C = geophone("c", Shapes.or(
            Block.box(2, 0, 2, 14, 2, 14), Block.box(4, 2, 4, 12, 6, 12), Block.box(6, 6, 6, 10, 11, 10)));
    public static final DeferredBlock<ThumperBlock> THUMPER_A = thumper("a");
    public static final DeferredBlock<ThumperBlock> THUMPER_B = thumper("b");
    public static final DeferredBlock<ThumperBlock> THUMPER_C = thumper("c");
    private static final List<DeferredItem<BlockItem>> ITEM_LIST = List.of(
            ITEMS.registerSimpleBlockItem(GEOPHONE_A), ITEMS.registerSimpleBlockItem(GEOPHONE_B),
            ITEMS.registerSimpleBlockItem(GEOPHONE_C), ITEMS.registerSimpleBlockItem(THUMPER_A),
            ITEMS.registerSimpleBlockItem(THUMPER_B), ITEMS.registerSimpleBlockItem(THUMPER_C));

    private TrapLook() {
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS) {
                ITEM_LIST.forEach(event::accept);
            }
        });
    }

    /** The real geophone's properties ({@code TremorItems.GEOPHONE}), not a full cube: neighbours keep their faces. */
    private static DeferredBlock<GeophoneBlock> geophone(String variant, VoxelShape shape) {
        return BLOCKS.registerBlock("geophone_" + variant, p -> new GeophoneBlock(p) {
            @Override
            protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
                return shape;
            }
        }, BlockBehaviour.Properties.of()
                .mapColor(MapColor.DEEPSLATE)
                .strength(3.0F, 6.0F)
                .requiresCorrectToolForDrops()
                .lightLevel(state -> state.getValue(GeophoneBlock.POWER) > 0 ? 3 : 0)
                .noOcclusion()
                .sound(SoundType.DEEPSLATE));
    }

    /** The real thumper's properties ({@code TremorBlocks.THUMPER}). */
    private static DeferredBlock<ThumperBlock> thumper(String variant) {
        return BLOCKS.registerBlock("thumper_" + variant, ThumperBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.DEEPSLATE)
                .strength(3.5F, 6.0F)
                .requiresCorrectToolForDrops()
                .noOcclusion()
                .sound(SoundType.HEAVY_CORE));
    }

    /**
     * {@code /tremor trap look}: four trap columns in a row six blocks ahead of the player, four blocks apart, from the
     * left: the present blocks, then A, B and C (the thumper and geophone of one letter). Each a node in the ground
     * under the player's feet level, a thumper on it, a geophone on top; anything there is replaced.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("look").executes(ctx -> {
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            ServerLevel level = ctx.getSource().getLevel();
            Direction ahead = player.getDirection(), right = ahead.getClockWise();
            BlockPos feet = player.blockPosition();
            Block[][] columns = {
                    {TremorBlocks.THUMPER.get(), TremorItems.GEOPHONE.get()},
                    {THUMPER_A.get(), GEOPHONE_A.get()},
                    {THUMPER_B.get(), GEOPHONE_B.get()},
                    {THUMPER_C.get(), GEOPHONE_C.get()}};
            for (int i = 0; i < columns.length; i++) {
                BlockPos at = feet.relative(ahead, 6).relative(right, i * 4 - 6);
                level.setBlock(at.below(), TremorBlocks.NODE.get().defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(at, columns[i][0].defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(at.above(), columns[i][1].defaultBlockState(), Block.UPDATE_ALL);
            }
            ctx.getSource().sendSuccess(() -> Component.literal("Trap columns, left to right: present, A, B, C"), true);
            return 1;
        });
    }
}
