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
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import tremor.sound.TremorSounds;
import java.util.ArrayList;
import java.util.UUID;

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
        NeoForge.EVENT_BUS.addListener(TrapLook::onServerTick);
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> stopDemo()); // labels are not saved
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
     * under the player's feet level, a thumper on it, a geophone on top; anything there is replaced. {@code look demo}:
     * the same row a little wider on flattened ground, labelled and animated by hand ({@link #onServerTick}), looks
     * only; {@code look stop} ends it.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("look").executes(ctx -> {
            build(ctx.getSource().getPlayerOrException(), 4, 6);
            ctx.getSource().sendSuccess(() -> Component.literal("Trap columns, left to right: present, A, B, C"), true);
            return 1;
        }).then(Commands.literal("demo").executes(ctx -> {
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            stopDemo();
            ServerLevel level = player.serverLevel();
            Direction ahead = player.getDirection(), right = ahead.getClockWise();
            BlockPos feet = player.blockPosition();
            BlockPos a = feet.relative(ahead, 3).relative(right, -11), b = feet.relative(ahead, 10).relative(right, 11);
            for (BlockPos p : BlockPos.betweenClosed(a.below(), b.above(4))) {
                level.setBlock(p, p.getY() < feet.getY() ? Blocks.GRASS_BLOCK.defaultBlockState()
                        : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
            level.getEntitiesOfClass(Display.TextDisplay.class, player.getBoundingBox().inflate(REACH),
                    e -> e.getTags().contains(LABEL_TAG)).forEach(Entity::discard); // any left by a crash
            BlockPos[] columns = build(player, 5, 7);
            List<Entity> labels = new ArrayList<>();
            for (int i = 0; i < columns.length; i++) {
                labels.add(label(level, columns[i].above(2), LABELS[i]));
            }
            demo = new Demo(level, player.getUUID(), columns, labels, level.getGameTime());
            ctx.getSource().sendSuccess(() -> Component.literal("Trap looks demo, left to right: present, A, B, C."
                    + " The thumpers strike in turn, the geophones swing silent, small, wide and back; looks only, no"
                    + " tremor hears it. Stops in 10 min, 64 blocks away, or /tremor trap look stop"), true);
            return 1;
        })).then(Commands.literal("stop").executes(ctx -> {
            boolean was = demo != null;
            stopDemo();
            ctx.getSource().sendSuccess(() -> Component.literal(was ? "Trap looks demo stopped"
                    : "No trap looks demo running"), false);
            return 1;
        }));
    }

    /** The four columns {@code apart} blocks apart, {@code ahead} blocks before the player; the thumpers' places. */
    private static BlockPos[] build(ServerPlayer player, int apart, int ahead) {
        ServerLevel level = player.serverLevel();
        Direction front = player.getDirection(), right = front.getClockWise();
        BlockPos feet = player.blockPosition();
        Block[][] columns = {
                {TremorBlocks.THUMPER.get(), TremorItems.GEOPHONE.get()},
                {THUMPER_A.get(), GEOPHONE_A.get()},
                {THUMPER_B.get(), GEOPHONE_B.get()},
                {THUMPER_C.get(), GEOPHONE_C.get()}};
        BlockPos[] at = new BlockPos[columns.length];
        for (int i = 0; i < columns.length; i++) {
            at[i] = feet.relative(front, ahead).relative(right, i * apart - apart * 3 / 2);
            level.setBlock(at[i].below(), TremorBlocks.NODE.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(at[i], columns[i][0].defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(at[i].above(), columns[i][1].defaultBlockState(), Block.UPDATE_ALL);
        }
        return at;
    }

    private static final String LABEL_TAG = "tremor_trap_look";
    private static final String[] LABELS = {"сейчас\nударник · геофон", "A\nкопёр · ухо к земле",
            "B\nштамп · сейсмометр", "C\nмолот · слуховая труба"};
    /** One geophone state each {@code SWEEP_STEP} ticks: silent, the small swing both ways, the wide one, back. */
    private static final int[] SWEEP = {0, 0, 0, 0, 3, 2, 3, 2, 3, 2, 13, 12, 13, 12, 13, 12, 13, 12, 3, 2, 3, 2, 0, 0};
    private static final int SWEEP_STEP = 10, STROKE = 80, LIFE = 20 * 60 * 10, REACH = 64;
    /** The running demo (one at a time), or null. */
    private static Demo demo;

    /** {@code /tremor trap look demo}: where its columns' thumpers stand, its labels, since when. */
    private record Demo(ServerLevel level, UUID player, BlockPos[] columns, List<Entity> labels, long start) {
    }

    /** A demo column's block: its own scheduled ticks do nothing (no strike, no hearing) while the demo runs. */
    public static boolean demoing(Level level, BlockPos pos) {
        Demo d = demo;
        if (d == null || d.level != level) {
            return false;
        }
        for (BlockPos c : d.columns) {
            if (pos.getX() == c.getX() && pos.getZ() == c.getZ() && Math.abs(pos.getY() - c.getY()) <= 1) {
                return true;
            }
        }
        return false;
    }

    private static Entity label(ServerLevel level, BlockPos over, String text) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:text_display");
        tag.putString("text", Component.Serializer.toJson(Component.literal(text), level.registryAccess()));
        tag.putString("billboard", "center");
        tag.putString("alignment", "center"); // read even when absent: the game logs an error without it
        CompoundTag t = new CompoundTag();
        t.put("left_rotation", floats(0, 0, 0, 1));
        t.put("right_rotation", floats(0, 0, 0, 1));
        t.put("translation", floats(0, 0, 0));
        t.put("scale", floats(1.6f, 1.6f, 1.6f));
        tag.put("transformation", t);
        Entity e = EntityType.loadEntityRecursive(tag, level, x -> {
            x.moveTo(over.getX() + 0.5, over.getY() + 0.2, over.getZ() + 0.5);
            return x;
        });
        e.addTag(LABEL_TAG);
        level.addFreshEntity(e);
        return e;
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float v : values) {
            list.add(FloatTag.valueOf(v));
        }
        return list;
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        Demo d = demo;
        if (d == null) {
            return;
        }
        long t = d.level.getGameTime() - d.start;
        ServerPlayer player = event.getServer().getPlayerList().getPlayer(d.player);
        if (t > LIFE || player == null || player.level() != d.level
                || player.distanceToSqr(d.columns[1].getCenter()) > REACH * REACH) {
            stopDemo();
            return;
        }
        int sweep = SWEEP[(int) (t / SWEEP_STEP % SWEEP.length)];
        for (int i = 0; i < d.columns.length; i++) {
            BlockPos at = d.columns[i];
            if (!d.level.isLoaded(at)) {
                continue;
            }
            int since = (int) ((t - i * STROKE / 4 + STROKE) % STROKE); // one after another along the row
            set(d.level, at, ThumperBlock.HAMMER, since < 6 ? 0 : since < 16 ? 1 : 2); // ThumperBlock's lie, rise
            set(d.level, at.above(), GeophoneBlock.POWER, sweep);
            if (since == 0 && d.level.getBlockState(at).getBlock() instanceof ThumperBlock) {
                BlockState ground = d.level.getBlockState(at.below());
                d.level.playSound(null, at, TremorSounds.THUMP.get(), SoundSource.BLOCKS, 1.2f, 0.85f);
                d.level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), at.getX() + 0.5,
                        at.getY() + 0.05, at.getZ() + 0.5, 8, 0.45, 0.02, 0.45, 0.12);
            }
        }
    }

    /** The property set for the eye only: no neighbour is told (no strike started, no signal passed on). */
    private static void set(ServerLevel level, BlockPos pos, IntegerProperty property, int value) {
        BlockState state = level.getBlockState(pos);
        if (state.hasProperty(property) && state.getValue(property) != value) {
            level.setBlock(pos, state.setValue(property, value), Block.UPDATE_CLIENTS);
        }
    }

    /** Labels gone, the blocks left at rest; a geophone's own tick, kept waiting, then hears again. */
    private static void stopDemo() {
        Demo d = demo;
        demo = null;
        if (d == null) {
            return;
        }
        d.labels.forEach(Entity::discard);
        for (BlockPos at : d.columns) {
            if (d.level.isLoaded(at)) {
                set(d.level, at, ThumperBlock.HAMMER, 2);
                set(d.level, at.above(), GeophoneBlock.POWER, 0);
            }
        }
    }
}
