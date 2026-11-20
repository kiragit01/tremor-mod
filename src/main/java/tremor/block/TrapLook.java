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
    /**
     * proto/thumper2, the demo only (no items): the frames of the thumpers D (the instrument), P (the log) and F (the
     * mast, its model two blocks tall), and the rams shown on them by a moving block display (F's is D's).
     */
    public static final DeferredBlock<Block> THUMPER_D = part("thumper_d"), THUMPER_D_RAM = part("thumper_d_ram"),
            THUMPER_P = part("thumper_p"), THUMPER_P_RAM = part("thumper_p_ram"), THUMPER_F = part("thumper_f");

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

    private static DeferredBlock<Block> part(String name) {
        return BLOCKS.registerSimpleBlock(name, BlockBehaviour.Properties.of().mapColor(MapColor.DEEPSLATE)
                .strength(3.5F, 6.0F).noOcclusion().sound(SoundType.HEAVY_CORE));
    }

    /**
     * {@code /tremor trap look}: four trap columns in a row six blocks ahead of the player, four blocks apart, from the
     * left: the present blocks, then A, B and C (the thumper and geophone of one letter). Each a node in the ground
     * under the player's feet level, a thumper on it, a geophone on top; anything there is replaced. {@code look demo}:
     * the present column and the thumpers D, P and F of the second round ({@link #buildDemo}) on flattened ground,
     * labelled and animated by hand ({@link #onServerTick}), looks only; {@code look stop} ends it.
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
            level.getEntitiesOfClass(Display.class, player.getBoundingBox().inflate(REACH),
                    e -> e.getTags().contains(LABEL_TAG)).forEach(Entity::discard); // labels, rams left by a crash
            demo = buildDemo(player, 5, 7);
            ctx.getSource().sendSuccess(() -> Component.literal("Trap looks demo, left to right: present, D, P, F."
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
    private static final String[] LABELS = {"сейчас\nударник · геофон", "D\nприбор", "P\nчурбак", "F\nвышка"};
    /** One geophone state each {@code SWEEP_STEP} ticks: silent, the small swing both ways, the wide one, back. */
    private static final int[] SWEEP = {0, 0, 0, 0, 3, 2, 3, 2, 3, 2, 13, 12, 13, 12, 13, 12, 13, 12, 3, 2, 3, 2, 0, 0};
    private static final int SWEEP_STEP = 10, STROKE = 80, LIFE = 20 * 60 * 10, REACH = 64;
    /**
     * The new rams' stroke, in ticks after the blow ({@code since}): settle from 2 px under the rest back to it in
     * {@code SETTLE}, lie, lift at one speed over {@code LIFT}, hang {@code HANG}, drop in {@code DROP} to 2 px under the
     * rest at the next blow; a ratchet click every {@code CLICK} ticks of the lift.
     */
    private static final int SETTLE = 2, LIFT = 26, HANG = 4, DROP = 2, LIFT_AT = STROKE - DROP - HANG - LIFT,
            CLICK = 5;
    /** How far each column's ram lifts (model pixels): the present (none), D, P, F. */
    private static final int[] TRAVEL = {0, 8, 11, 24};
    /** Pillars of dust round a blow. */
    private static final int PILLARS = 20;
    /** The step ripple's event id that means a demo blow's ring instead ({@code client.awakening.ThumpRing}). */
    public static final int THUMP_RING = -1;
    /** The running demo (one at a time), or null; the demo's last tick done (a frozen game repeats no step). */
    private static Demo demo;
    private static long demoTick = -1;

    /**
     * {@code /tremor trap look demo}: where its columns' thumpers stand, their geophones, their rams (null for the
     * present one), its labels, since when.
     */
    private record Demo(ServerLevel level, UUID player, BlockPos[] columns, BlockPos[] phones,
                        Display.BlockDisplay[] rams, List<Entity> labels, long start) {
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
        return List.of(d.phones).contains(pos);
    }

    /**
     * The demo's row {@code apart} blocks apart, {@code ahead} before the player, left to right: the present thumper
     * and geophone, then D (geophone A on its plate), P (on the ground beside it, to the right) and F (on its cap, two
     * blocks up), each on a node; the rams at rest and a label over each.
     */
    private static Demo buildDemo(ServerPlayer player, int apart, int ahead) {
        ServerLevel level = player.serverLevel();
        Direction front = player.getDirection(), right = front.getClockWise();
        BlockPos feet = player.blockPosition();
        Block[] frames = {TremorBlocks.THUMPER.get(), THUMPER_D.get(), THUMPER_P.get(), THUMPER_F.get()};
        Block[] rams = {null, THUMPER_D_RAM.get(), THUMPER_P_RAM.get(), THUMPER_D_RAM.get()};
        Block[] phones = {TremorItems.GEOPHONE.get(), GEOPHONE_A.get(), GEOPHONE_A.get(), GEOPHONE_A.get()};
        int n = frames.length;
        BlockPos[] at = new BlockPos[n], phone = new BlockPos[n];
        Display.BlockDisplay[] shown = new Display.BlockDisplay[n];
        List<Entity> labels = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            at[i] = feet.relative(front, ahead).relative(right, i * apart - apart * 3 / 2);
            phone[i] = i == 2 ? at[i].relative(right) : at[i].above(i == 3 ? 2 : 1);
            level.setBlock(at[i].below(), TremorBlocks.NODE.get().defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(at[i], frames[i].defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(phone[i], phones[i].defaultBlockState(), Block.UPDATE_ALL);
            if (rams[i] != null) {
                shown[i] = tremor.entity.PerchBuild.display(level, rams[i].defaultBlockState(), at[i], 0, 0, 0);
                shown[i].removeTag(tremor.entity.Devour.TAG); // the demo's own: discarded with its labels
                shown[i].addTag(LABEL_TAG);
            }
            labels.add(label(level, phone[i].getY() > at[i].getY() + 1 ? phone[i].above() : at[i].above(2), LABELS[i]));
        }
        return new Demo(level, player.getUUID(), at, phone, shown, labels, level.getGameTime());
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
        if (t == demoTick) {
            return; // the game's ticks are frozen: this tick's steps were done
        }
        demoTick = t;
        int sweep = SWEEP[(int) (t / SWEEP_STEP % SWEEP.length)];
        for (int i = 0; i < d.columns.length; i++) {
            BlockPos at = d.columns[i];
            if (!d.level.isLoaded(at)) {
                continue;
            }
            int since = (int) ((t - i * STROKE / 4 + STROKE) % STROKE); // one after another along the row
            set(d.level, at, ThumperBlock.HAMMER, since < 6 ? 0 : since < 16 ? 1 : 2); // ThumperBlock's lie, rise
            set(d.level, d.phones[i], GeophoneBlock.POWER, sweep);
            Display.BlockDisplay ram = d.rams[i];
            if (ram != null) {
                // The clients glide the ram to each mark over the ticks given (the display's interpolation).
                if (since == 0) {
                    tremor.entity.PerchBuild.move(ram, 0, 0, 0, 1, 0, 0, 1, SETTLE);
                } else if (since == LIFT_AT) {
                    tremor.entity.PerchBuild.move(ram, 0, TRAVEL[i] / 16f, 0, 1, 0, 0, 1, LIFT);
                } else if (since == STROKE - DROP) {
                    tremor.entity.PerchBuild.move(ram, 0, -2 / 16f, 0, 1, 0, 0, 1, DROP);
                }
                if (since >= LIFT_AT && since < LIFT_AT + LIFT && (since - LIFT_AT) % CLICK == 0) {
                    // The ratchet: a quiet click, low, a little higher each tooth.
                    d.level.playSound(null, at, net.minecraft.sounds.SoundEvents.COMPARATOR_CLICK,
                            SoundSource.BLOCKS, 0.25f, 0.5f + 0.4f * (since - LIFT_AT) / LIFT);
                }
            }
            if (since == 0 && (ram != null || d.level.getBlockState(at).getBlock() instanceof ThumperBlock)) {
                blow(d.level, at);
            }
        }
    }

    /**
     * The blow's answer: the thump and the crumbs of the ground under it, a ring of dust pillars round the column each
     * of its own ground (as the mace's smash raises them), and the ground's own ring wave on the clients near.
     */
    private static void blow(ServerLevel level, BlockPos at) {
        BlockState ground = level.getBlockState(at.below());
        level.playSound(null, at, TremorSounds.THUMP.get(), SoundSource.BLOCKS, 1.2f, 0.85f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), at.getX() + 0.5,
                at.getY() + 0.05, at.getZ() + 0.5, 8, 0.45, 0.02, 0.45, 0.12);
        var random = level.getRandom();
        for (int k = 0; k < PILLARS; k++) {
            double a = (k + random.nextDouble() * 0.7) * Math.PI * 2 / PILLARS, r = 1.2 + random.nextDouble() * 1.2;
            double x = at.getX() + 0.5 + Math.cos(a) * r, z = at.getZ() + 0.5 + Math.sin(a) * r;
            BlockPos top = BlockPos.containing(x, at.getY() + 1, z);
            for (int dy = 0; dy < 4 && level.getBlockState(top).isAir(); dy++) {
                top = top.below();
            }
            BlockState s = level.getBlockState(top);
            if (s.isAir() || s.is(TremorBlocks.NODE.get()) || !s.isCollisionShapeFullBlock(level, top)) {
                continue; // no ground there, or the column's own
            }
            for (int m = random.nextInt(2); m >= 0; m--) {
                // Count 0: the numbers are the speed; the pillar's particle adds its own spread, as the smash's do.
                level.sendParticles(new BlockParticleOption(ParticleTypes.DUST_PILLAR, s), x, top.getY() + 1.02, z,
                        0, 0, 0.05, 0, 1);
            }
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayersNear(level, null, at.getX() + 0.5, at.getY(),
                at.getZ() + 0.5, REACH, new tremor.network.TremorStepRipplePayload(THUMP_RING,
                        new tremor.core.math.Vec3(at.getX() + 0.5, at.getY(), at.getZ() + 0.5), level.getGameTime(), 1));
    }

    /** The property set for the eye only: no neighbour is told (no strike started, no signal passed on). */
    private static void set(ServerLevel level, BlockPos pos, IntegerProperty property, int value) {
        BlockState state = level.getBlockState(pos);
        if (state.hasProperty(property) && state.getValue(property) != value) {
            level.setBlock(pos, state.setValue(property, value), Block.UPDATE_CLIENTS);
        }
    }

    /** Labels and rams gone, the blocks left at rest; a geophone's own tick, kept waiting, then hears again. */
    private static void stopDemo() {
        Demo d = demo;
        demo = null;
        demoTick = -1;
        if (d == null) {
            return;
        }
        d.labels.forEach(Entity::discard);
        for (Display.BlockDisplay ram : d.rams) {
            if (ram != null) {
                ram.discard();
            }
        }
        for (int i = 0; i < d.columns.length; i++) {
            if (d.level.isLoaded(d.columns[i])) {
                set(d.level, d.columns[i], ThumperBlock.HAMMER, 2);
                set(d.level, d.phones[i], GeophoneBlock.POWER, 0);
            }
        }
    }
}
