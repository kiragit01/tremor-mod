package tremor.lair;

import tremor.network.TremorNetwork;
import net.minecraftforge.event.TickEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import tremor.Tremor;
import tremor.block.LairGripBlock;
import tremor.block.LairHeartBlock;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.config.TremorConfig;
import tremor.config.WorldLairConfig;
import tremor.core.behavior.TrapRules;
import tremor.core.lair.Grip;
import tremor.core.lair.LairShape;
import tremor.core.lair.RaidRules;
import tremor.core.math.SeedMix;
import tremor.lair.WorldLairData.Lair;
import tremor.network.TremorLairPayload;

/**
 * Lairs as places in the world (2.0; the owner's design of 2026-11-15/17/20). Now and then, near a player in the
 * overworld (old worlds too, not only new chunks), a lair forms under the ground ({@link #placeNear}), carved once, a
 * little a tick ({@link Forming}), nothing of it growing afterwards: a torn mouth in the ground, a long ragged
 * descent, and a string of caves joined by winding passages, the oil thicker on their walls the deeper they lie
 * ({@link TremorBlocks#OILED_STONE}), dark. Tremors sleep under the caves' floors ({@link SleeperEntity}: the floor
 * breathes over each; one that hears a player lets a small one out); in the last cave, the deepest and the largest,
 * its heart on a ragged socket, held there by a grip of the creature's flesh ({@link Grip}: no blocks, its clients draw
 * it and feel it), the one light of the place ({@link LairHeartBlock}), veins running from it through every passage to
 * every sleeper, a pulse running out along them on each beat (drawn by the client,
 * {@code tremor.client.lair.LairVeins}); in a few dead-end pockets off the passages, rubble with what the creature
 * swallowed. Touching the heart starts the raid there: waves of small ones, and after each a crack down a finger of the
 * grip that the player breaks away point by point with a pickaxe while the small ones mend it; the last finger gone,
 * the node falls out, and once it is taken the lair closes behind whoever carries it, from its deepest part outward.
 * Its shape follows from its seed and sizes ({@link LairShape}); what is kept is in {@link WorldLairData}; the black
 * stain round its mouth is the lairs' pool painter's ({@link TremorLairPayload}, {@link TremorLairPayload#WORLD}).
 * Server thread only; registered by {@link #register}.
 */
public final class WorldLairs {
    /** A lair is awake (its heart beats, the clients are told of it) while a player is this near any of it (blocks). */
    static final double ACTIVE = 64;
    /** Its shape is worked out on a worker once a player is this much nearer than ACTIVE, and let go farther (blocks). */
    static final double COMING = 32;
    /** A sleeper is out while a player is within this of its place, and goes once none is within that (blocks). */
    static final double SLEEPER_NEAR = 48, SLEEPER_FAR = 64;
    /** A lair's mouth forms this far from the player looked at (blocks across), and this many places are tried. */
    static final double NEAR_LEAST = 48, NEAR_MOST = 96;
    static final int TRIES = 8;
    /** The stain round the mouth: its reach (blocks), told this often to the players this near the lair (blocks). */
    static final float STAIN = 7.5F;
    static final int STAIN_EVERY = 40;
    static final double STAIN_TRACK = 192;
    /** Written without neighbour updates: nothing round a carved cell drops or flows. */
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /**
     * Carving: so many blocks a tick at most, and no longer than this of a tick (nanoseconds); a lair whose chunks
     * have not come in this long after it was begun (ticks) is given up.
     */
    static final int CARVE_BLOCKS = 700, CARVE_WAIT = 1200;
    static final long CARVE_NANOS = 3_000_000;
    /** What the caches in a lair's pockets hold: the pack one the creature swallowed carried (the belly's old loot). */
    static final ResourceLocation CACHE_LOOT = new ResourceLocation(Tremor.MODID, "chests/belly_cache");
    /** The damage type of a small one's bite ({@code data/tremor/damage_type/mini_bite.json}). */
    public static final ResourceKey<DamageType> BITE = ResourceKey.create(Registries.DAMAGE_TYPE,
            new ResourceLocation(Tremor.MODID, "mini_bite"));

    /** Asleep; the raid's waves and the grip; the node lying loose; the way out; the tunnel shutting; over. */
    enum Phase { ASLEEP, RAID, LOOSE, ESCAPE, CLOSING, SPENT }

    /** A lair while a player is near it: what is not kept. */
    static final class Live {
        final ResourceKey<Level> level;
        final int id;
        LairShape shape;
        /** The black round its mouth as its clients draw it, for what withers in it. */
        tremor.core.lair.LairStain stain;
        Phase phase = Phase.ASLEEP;
        /** The sleepers round the heart (the raid's), and those of the other caves by their place in the shape's list. */
        final List<SleeperEntity> sleepers = new ArrayList<>();
        final Map<Integer, SleeperEntity> sentries = new HashMap<>();
        final List<MiniTremor> minis = new ArrayList<>();
        /** Where each sleeper lies as a knot of the web, by its place in the shape's list. */
        tremor.core.lair.Knot[] knots;
        /** The knots' lumps as their clients lay them, by sleeper, worked out once a block is put near one ({@link #flesh}). */
        final Map<Integer, tremor.client.lair.KnotMesh> crowns = new HashMap<>();
        /** When the heart beats next, and how fast (its stage), as the clients are told. */
        long nextBeat;
        int stage;
        // ---- the raid ----
        UUID runner;
        long start;
        /**
         * The sleepers let out of in turn; the wave on (from 1) and when it began or begins; the finger whose crack is
         * open (-1: none), and when one mended shut opens again.
         */
        int round, wave, side = -1;
        long waveAt, reopenAt;
        /** When a small one may come out next while a crack stands open ({@link RaidRules#TRICKLE_EVERY}). */
        long trickleAt;
        /** The raid's bar on its players' screens ({@link #bar}), and till when it is kept once the raid is over. */
        net.minecraft.server.level.ServerBossEvent bar;
        long barUntil;
        /** The finger broken away last (the node drops out through its gap). */
        int lastGone = -1;
        /** How many players were in the raid as the wave on began ({@link RaidRules#crowd}), and when that wave began. */
        int crowd = 1;
        long crowdAt = Long.MIN_VALUE;
        /** When the next small one may come up on the way out ahead of its runner ({@link #ambush}). */
        long ambushAt;
        // ---- the node and the way out ----
        ItemEntity node;
        /** The light block of ours where the node lies, the cave's one light by it now. */
        BlockPos glow;
        long looseAt, escapeAt, overAt;
        /** The cells the closing takes, in its order: {cell, the point of the way it closes at (sixteenths), y, 1 if it pushes out slowly}. */
        List<long[]> closeOrder;
        int closed;
        /** Every cell the closing takes and the point of the way it closes at ({@link #closeOrder}). */
        Map<Long, Double> levels = Map.of();
        /**
         * The close order being worked out, none of it in one tick (once all of it in the node's take, 60 ms on the test
         * bed): its flood's starts, from its shape alone, on a worker since the raid began; the flood through the
         * world's blocks, a part a tick from the take; its order, on a worker. All of it is wanted only once the
         * closing sets out, {@link tremor.core.lair.Closing#SET_OUT} after the take ({@link #order}).
         */
        java.util.concurrent.CompletableFuture<Starts> starts;
        Flooding flooding;
        java.util.concurrent.CompletableFuture<List<long[]>> ordering;
        /** The closing's longest tick so far (ns) and the most of its cells sliding or waiting at once. */
        long worst;
        int most;
        /** Its cells so far: slid in where a player saw them, laid where nobody did, laid in sight past SLIDES_MOST. */
        final int[] laid = new int[3];
        /** The node's carrier is out with it, or was taken, while others were still in the lair. */
        boolean carrierOut, carrierTaken;
        /** Its node went back into the ground (the belly, or with whoever the trial took); if it never did, someone has it. */
        boolean back;
        /** A script's test players in the lair as it closes: each a point of the way where one stands still. */
        final List<Double> ghosts = new ArrayList<>();
        /** How far along the way out the closing has come (points of the shape's route). */
        double front;
        /** The front as its players were last told of it ({@link #front}; 0: not closing). */
        double told;
        /** Blocks a player put into the lair's air, and when: eaten once the raid is on. */
        final Map<BlockPos, Long> placed = new HashMap<>();
        /** The grip on its heart: its fingers and each one's crack, and when each lit point was last struck. */
        List<Grip.Finger> fingers;
        Grip.Crack[] cracks;
        long[] struckAt;
        /** The grip as its players were last told of it ({@link Grip#pack}); its cells set to it since it came near. */
        long gripTold = -1;
        boolean gripSet;
        /** The main nests of its caves and their strands, while it sleeps ({@link MainNests}). */
        MainNests.Nest[] nests;

        Live(ResourceKey<Level> level, int id) {
            this.level = level;
            this.id = id;
        }

        /** Its shape, and its grip as it stands when nothing has broken it ({@code more} fingers besides its own). */
        void shape(LairShape shape, long seed, int more) {
            this.shape = shape;
            knots = new tremor.core.lair.Knot[shape.sleepers.size()];
            for (int i = 0; i < knots.length; i++) {
                knots[i] = tremor.core.lair.Knot.of(shape, seed, i); // on a floor, a wall or the roof (the owner, 2026-11-21)
            }
            fingers = Grip.fingers(shape, seed, more);
            cracks = new Grip.Crack[fingers.size()];
            struckAt = new long[fingers.size()];
            for (int f = 0; f < cracks.length; f++) {
                cracks[f] = new Grip.Crack(fingers.get(f).points().size());
            }
        }
    }

    /** A lair being carved: its chunks held, its cells in the order they go, so many a tick. */
    private static final class Forming {
        final ServerLevel level;
        final Lair lair;
        final boolean force;
        /** The chunks it reaches, each held loaded by a ticket of its own ({@link #HOLD}). */
        final List<net.minecraft.world.level.ChunkPos> chunks = new ArrayList<>();
        /**
         * Its cells once its chunks are in: its seal, its walls, then the air from the heart's cave outward, the mouth
         * last ({@link tremor.core.lair.LairCells}); and for each the part of the lair it stands by (as
         * {@link LairShape#air} names it).
         */
        long[] cells;
        int[] zones;
        int seal, walls, at, waited, carved, ticks;
        long nanos, worst;

        Forming(ServerLevel level, Lair lair, boolean force) {
            this.level = level;
            this.lair = lair;
            this.force = force;
        }
    }

    private static final List<Forming> FORMING = new ArrayList<>();
    /**
     * What holds a forming lair's chunks loaded: a ticket as forced chunks have (the same level), but not saved with the
     * world, and loading them in the background. Forced chunks were saved: a lair half carved when the server stopped
     * left its chunks forced for good (begun again, it found them forced already and never let them go), and forcing
     * loaded each chunk there and then, in the tick, generated if it was new.
     */
    private static final net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> HOLD =
            net.minecraft.server.level.TicketType.create("tremor_lair",
                    java.util.Comparator.comparingLong(net.minecraft.world.level.ChunkPos::toLong));
    private static final Map<ResourceKey<Level>, Map<Integer, Live>> LIVE = new HashMap<>();
    /** When each player is next looked at for a lair to form near them (game time). */
    private static final Map<UUID, Long> NEXT_LOOK = new HashMap<>();

    private WorldLairs() {
    }

    public static void register(IEventBus game) {
        game.addListener(WorldLairs::onServerTick);
        game.addListener(WorldLairs::onFinalizeSpawn);
        // The whole tick, from the first thing in it to the last ({@code worldlair cost}): vanilla's own count of a
        // tick (tick query) ends before ServerTickEvent.Post, so it never sees the lairs.
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGHEST, false, TickEvent.ServerTickEvent.class,
                event -> {
                    if (event.phase == TickEvent.Phase.START) {
                        tickBegan = System.nanoTime();
                    }
                });
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, false, TickEvent.ServerTickEvent.class, event -> {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            long took = System.nanoTime() - tickBegan;
            tickSum += took;
            tickMost = Math.max(tickMost, took);
            ticksCounted++;
        });
        game.addListener(WorldLairs::onServerStopped);
        game.addListener((net.minecraftforge.event.level.LevelEvent.Unload event) -> WAITING.removeIf(
                w -> w.level == event.getLevel()));
        game.addListener(WorldLairs::onRightClickBlock);
        game.addListener(WorldLairs::onLeftClickBlock);
        game.addListener(WorldLairs::onLoggedOut);
        game.addListener(WorldLairs::onDrops);
        LairMend.register(game);
        MainNests.register(game);
        game.addListener(WorldLairs::onPlace);
        // Lowest priority: a placing is the player's once everyone else let it be.
        game.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, false, BlockEvent.EntityPlaceEvent.class,
                WorldLairs::onPlaced);
    }

    /** The heart is touched by a hand (with or without a thing in it, sneaking or not): nothing else is done with it. */
    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().getBlockState(event.getPos()).is(TremorBlocks.LAIR_HEART.get())) {
            return;
        }
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof ServerPlayer player
                && event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND) {
            touch(level, event.getPos(), player);
        }
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
    }

    /**
     * Struck at, the heart is touched as well (it cannot be broken); the grip's lit point bursts under a pickaxe. The
     * grip has no blocks: its player's client tells where it struck a finger it draws as a hit at that finger's cell
     * ({@code tremor.client.lair.GripTouch}), within the reach a block has.
     */
    /**
     * As 1.21.1's {@code canInteractWithBlock(pos, 1.0)}: the eye within the block reach and one block more of the
     * block's box (Forge's {@code canReach} measures to the block's middle).
     */
    private static boolean reaches(ServerPlayer player, BlockPos pos) {
        double reach = player.getBlockReach() + 1.0;
        return new net.minecraft.world.phys.AABB(pos).distanceToSqr(player.getEyePosition()) < reach * reach;
    }

    private static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START
                || !(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        BlockState state = level.getBlockState(event.getPos());
        if (state.is(TremorBlocks.LAIR_HEART.get())) {
            tremor.item.ToolWear.strike(player); // the heart and the grip wear what strikes them as a mob does
            touch(level, event.getPos(), player);
        } else if (state.is(TremorBlocks.LAIR_GRIP.get()) || gripCell(level, event.getPos())) {
            if (reaches(player, event.getPos())) {
                tremor.item.ToolWear.strike(player);
            }
            if (reaches(player, event.getPos()) && !strike(level, event.getPos(), player)) {
                crumbleAt(level, event.getPos(), player);
            }
            event.setCanceled(true); // never broken as a block (a creative hand would)
        }
    }

    /**
     * Whether lair {@code lair} is alive: asleep, its raid, its way out or its closing; not spent. (A lair's own Live
     * says so while a player is near: its closing comes after it is marked spent.)
     */
    static boolean alive(ServerLevel level, Lair lair) {
        Live live = LIVE.getOrDefault(level.dimension(), Map.of()).get(lair.id);
        return live != null ? live.phase != Phase.SPENT : !lair.spent;
    }

    /** {@code player} strikes with a pickaxe at a stone claw of a spent lair, at its cell {@code pos}: it crumbles. */
    static void crumbleAt(ServerLevel level, BlockPos pos, ServerPlayer player) {
        if (!player.getMainHandItem().is(net.minecraft.tags.ItemTags.PICKAXES)) {
            return;
        }
        for (Live live : LIVE.getOrDefault(level.dimension(), Map.of()).values()) {
            Lair lair = live.phase == Phase.SPENT ? lair(level, live.id) : null;
            for (int f = 0; lair != null && f < live.fingers.size(); f++) {
                for (int[] c : live.fingers.get(f).cells()) {
                    if (at(lair, c[0], c[1], c[2]).equals(pos)) {
                        crumble(level, lair, live, f, player.getGameProfile().getName() + " struck it with a pickaxe");
                        return;
                    }
                }
            }
        }
    }

    /** Whether {@code pos} is a cell of a finger of the grip of a lair a player is near (a point or a root). */
    static boolean gripCell(ServerLevel level, BlockPos pos) {
        for (Live live : LIVE.getOrDefault(level.dimension(), Map.of()).values()) {
            Lair lair = live.fingers == null ? null : lair(level, live.id);
            for (int f = 0; lair != null && f < live.fingers.size(); f++) {
                for (int[] c : live.fingers.get(f).cells()) {
                    if (at(lair, c[0], c[1], c[2]).equals(pos)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ---- no blocks into the flesh ----

    /**
     * A player puts no block into the creature's flesh where its clients draw it standing up from the rock (the owner,
     * 2026-12-13: «предметы чтобы нельзя было ставить на гнезда и вот там где щупальца, а то странно выглядит»): a block
     * of a placing that would go there ({@link #flesh}) is refused, and the item stays with the player; right beside it
     * goes. The vine is put down as ever (a carpet). The client holds back the same ({@code tremor.client.lair.FleshHold}).
     */
    private static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)
                || LIVE.getOrDefault(level.dimension(), Map.of()).isEmpty()) {
            return;
        }
        List<net.minecraftforge.common.util.BlockSnapshot> placed = event instanceof BlockEvent.EntityMultiPlaceEvent multi
                ? multi.getReplacedBlockSnapshots() : List.of(event.getBlockSnapshot());
        for (net.minecraftforge.common.util.BlockSnapshot snapshot : placed) {
            if (!level.getBlockState(snapshot.getPos()).is(TremorBlocks.LAIR_VINE.get()) && flesh(level, snapshot.getPos())) {
                event.setCanceled(true);
                player.containerMenu.sendAllDataToRemote();
                Tremor.LOGGER.info("World lair: {} put {} into the flesh at {} {} {}: refused", player.getGameProfile().getName(),
                        event.getPlacedBlock().getBlock(), snapshot.getPos().getX(), snapshot.getPos().getY(), snapshot.getPos().getZ());
                return;
            }
        }
    }

    /**
     * Whether the creature's flesh stands in cell {@code pos} of a lair a player is near: a cave's main nest
     * ({@link tremor.core.lair.MainNest#standsIn}), a tentacle of the grip on the heart or a root of it, a stone claw
     * till it crumbles ({@link Grip#standsIn}), the knot of a sleeper lying there now (the cells its lumps stand in,
     * {@code KnotMesh#cells}). The web, the oil and the vine lie flat on the rock: a block goes onto them as onto a carpet.
     */
    static boolean flesh(ServerLevel level, BlockPos pos) {
        for (Live live : LIVE.getOrDefault(level.dimension(), Map.of()).values()) {
            Lair lair = live.shape == null ? null : lair(level, live.id);
            LairShape shape = live.shape;
            int x = pos.getX() - (lair == null ? 0 : lair.x), y = pos.getY() - (lair == null ? 0 : lair.y);
            int z = pos.getZ() - (lair == null ? 0 : lair.z);
            if (lair == null || x < shape.min[0] || y < shape.min[1] || z < shape.min[2] || x > shape.max[0]
                    || y > shape.max[1] || z > shape.max[2]) {
                continue;
            }
            if (tremor.core.lair.MainNest.standsIn(shape, x, y, z)
                    || Grip.standsIn(live.fingers, f -> (lair.crumbled >> f & 1) != 0, x, y, z)) {
                return true;
            }
            List<SleeperEntity> all = new ArrayList<>(live.sleepers);
            all.addAll(live.sentries.values());
            for (SleeperEntity s : all) {
                tremor.core.lair.Knot k = s.isRemoved() || s.mass() <= 0 || s.index < 0 ? null : live.knots[s.index];
                if (k != null && Math.abs(x + 0.5 - k.mx) < 3 && Math.abs(y + 0.5 - k.my) < 3 && Math.abs(z + 0.5 - k.mz) < 3
                        && live.crowns.computeIfAbsent(s.index, i -> tremor.client.lair.KnotMesh.build(shape, i, lair.seed))
                        .cells().contains(LairShape.key(x, y, z))) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- the shape in the world ----

    /**
     * The shape of {@code lair}, from its seed and sizes: worked out now if it is not at hand (waited for if a worker is
     * at it), kept while it is wanted ({@link #release}). A world's lairs each held theirs for good, all worked out in
     * the first tick after loading (60 lairs: 549 ms, a megabyte or so each).
     */
    static LairShape shape(Lair lair) {
        if (lair.shape == null) {
            lair.shape = lair.building != null ? lair.building.join()
                    : new LairShape(lair.seed, lair.chambers, lair.sleepers, lair.sentries, lair.caches);
            lair.building = null;
            if (lair.outline == null) {
                lair.outline = outline(lair.shape);
                lair.outlined = true;
            }
        }
        return lair.shape;
    }

    /** Whether {@code lair}'s shape is at hand without a wait. */
    static boolean shaped(Lair lair) {
        return lair.shape != null || lair.building != null && lair.building.isDone();
    }

    /** {@code lair}'s shape is worked out on a worker, unless it is at hand or being worked out. */
    static void prepare(Lair lair) {
        if (lair.shape == null && lair.building == null) {
            long seed = lair.seed;
            int chambers = lair.chambers, sleepers = lair.sleepers, sentries = lair.sentries, caches = lair.caches;
            lair.building = java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> new LairShape(seed, chambers, sleepers, sentries, caches), net.minecraft.Util.backgroundExecutor());
        }
    }

    /** Nobody wants {@code lair}'s shape now (nobody near, not forming): it goes, worked out again when wanted. */
    static void release(Lair lair) {
        if (lair.building != null && lair.building.isDone()) {
            shape(lair); // its outline taken, if it had none
        }
        lair.shape = null;
        lair.building = null;
        lair.socket = null;
    }

    /** The numbers of a lair's outline ({@link Lair#outline}). */
    static final int OUTLINE = 11;

    /** {@code shape}'s outline ({@link Lair#outline}). */
    static int[] outline(LairShape shape) {
        return new int[]{shape.min[0], shape.min[1], shape.min[2], shape.max[0], shape.max[1], shape.max[2],
                shape.heartAt[0], shape.heartAt[1], shape.heartAt[2], shape.heart.x, shape.heart.z};
    }

    /**
     * {@code lair}'s outline, or null while it is being worked out (one kept before outlines were: a moment after
     * loading, off the server's thread).
     */
    static int[] outline(Lair lair) {
        if (lair.outline == null) {
            if (shaped(lair)) {
                shape(lair);
            } else {
                prepare(lair);
            }
        }
        return lair.outline;
    }

    /** {@code lair}'s outline, worked out now if it is not known yet (for a rule that must hold this tick). */
    static int[] outlineNow(Lair lair) {
        if (lair.outline == null) {
            shape(lair);
        }
        return lair.outline;
    }

    static BlockPos at(Lair lair, int x, int y, int z) {
        return new BlockPos(lair.x + x, lair.y + y, lair.z + z);
    }

    static BlockPos heart(Lair lair) {
        int[] o = outlineNow(lair);
        return at(lair, o[6], o[7], o[8]);
    }

    /** The middle of the heart's cave {x, z}. */
    static double[] middle(Lair lair) {
        int[] o = outlineNow(lair);
        return new double[]{lair.x + o[9] + 0.5, lair.z + o[10] + 0.5};
    }

    /** Where {@code x, y, z} (feet) is in {@code lair}: {@link LairShape#level} of it, the way within {@code reach}. */
    static int level(Lair lair, LairShape shape, double x, double y, double z, double reach) {
        return shape.level(x - lair.x, y - lair.y, z - lair.z, reach);
    }

    /** Whether a player (one looking on counts) is within {@code reach} blocks of {@code x, y, z}. */
    static boolean playerWithin(ServerLevel level, double x, double y, double z, double reach) {
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(x, y, z) <= reach * reach) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code x, z} lies within {@code reach} blocks of the box the lair's air fills (across); not while its
     * outline is being worked out (a moment after loading one kept before outlines were).
     */
    static boolean about(Lair lair, double x, double z, double reach) {
        int[] o = outline(lair);
        return o != null && x >= lair.x + o[0] - reach && x <= lair.x + o[3] + 1 + reach
                && z >= lair.z + o[2] - reach && z <= lair.z + o[5] + 1 + reach;
    }

    /** What a lair may carve or blacken: the ground's own stuff, never a thing built, held or flowing. */
    static boolean natural(BlockState state) {
        if (state.hasBlockEntity() || !state.getFluidState().isEmpty()) {
            return false;
        }
        return state.isAir() || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.DIRT)
                || state.is(Tags.Blocks.ORES) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL)
                || state.is(Blocks.CLAY) || state.is(Blocks.CALCITE) || state.is(Blocks.SMOOTH_BASALT)
                || state.is(Blocks.DRIPSTONE_BLOCK) || state.is(Blocks.POINTED_DRIPSTONE)
                || state.is(Blocks.AMETHYST_BLOCK) || state.is(Blocks.BUDDING_AMETHYST)
                || state.is(BlockTags.CAVE_VINES) || state.is(Blocks.GLOW_LICHEN) || state.is(Blocks.MOSS_CARPET)
                || state.is(Blocks.HANGING_ROOTS) || state.is(Blocks.COBWEB) || state.is(BlockTags.REPLACEABLE)
                || state.is(BlockTags.FLOWERS) || state.is(BlockTags.SAPLINGS) || state.is(BlockTags.LEAVES)
                || state.is(BlockTags.LOGS) || state.is(Blocks.SNOW_BLOCK) || state.is(BlockTags.ICE)
                || state.is(TremorBlocks.OILED_STONE.get());
    }

    /**
     * Begins a lair whose mouth is at column {@code x, z}, the first air over the ground there at {@code y}: kept at
     * once, carved over the ticks to come ({@link #forming}; {@code force}: whatever is there, but the unbreakable
     * and the mod's own blocks; else only if the ground suits, which shows once its chunks are in). Null if no lair
     * fits there (too near the bottom of the world).
     */
    static Lair make(ServerLevel level, int x, int y, int z, long seed, boolean force) {
        WorldLairConfig config = TremorConfig.COMMON.worldLair;
        int chambers = config.chambers.get(), sleepers = config.sleepers.get(), sentries = config.sentries.get(),
                caches = config.caches.get();
        LairShape shape = new LairShape(seed, chambers, sleepers, sentries, caches);
        for (int t = 0; t < 8 && !shape.passable(); t++) {
            shape = new LairShape(++seed, chambers, sleepers, sentries, caches); // one seed in a thousand: the next
        }
        if (!shape.passable() || y + shape.min[1] < level.getMinBuildHeight() + 6
                || y + LairShape.MOUTH_CLEAR >= level.getMaxBuildHeight()) {
            return null;
        }
        Lair lair = WorldLairData.get(level).add(x, y, z, seed, shape, chambers, sleepers, sentries, caches,
                level.getGameTime());
        lair.natural = !force;
        begin(level, lair, force);
        return lair;
    }

    /** The carving of {@code lair} begins: its chunks are held loaded until it is done. */
    private static void begin(ServerLevel level, Lair lair, boolean force) {
        LairShape shape = shape(lair);
        Forming f = new Forming(level, lair, force);
        for (int cx = (lair.x + shape.min[0] - 2) >> 4; cx <= (lair.x + shape.max[0] + 2) >> 4; cx++) {
            for (int cz = (lair.z + shape.min[2] - 2) >> 4; cz <= (lair.z + shape.max[2] + 2) >> 4; cz++) {
                net.minecraft.world.level.ChunkPos chunk = new net.minecraft.world.level.ChunkPos(cx, cz);
                f.chunks.add(chunk);
                level.getChunkSource().addRegionTicket(HOLD, chunk, 2, chunk);
            }
        }
        FORMING.add(f);
        Tremor.LOGGER.info("World lair #{} begun at {} {} {} (seed {}, {} caves, {} across, way {} blocks, {} chunks)",
                lair.id, lair.x, lair.y, lair.z, lair.seed, shape.chambers.size(), Math.max(shape.max[0] - shape.min[0],
                        shape.max[2] - shape.min[2]), shape.route.size(), f.chunks.size());
    }

    /** The lairs being carved, each a part a tick: no tick is long for it. */
    private static void forming() {
        FORMING.removeIf(f -> {
            if (f.cells == null) {
                for (net.minecraft.world.level.ChunkPos chunk : f.chunks) {
                    // Loaded whole (hasChunk only says its ticket is there: reading it then would load it in the tick).
                    if (f.level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) {
                        if (++f.waited > CARVE_WAIT) {
                            drop(f, "its chunks did not come in");
                            return true;
                        }
                        return false;
                    }
                }
                String wrong = plan(f);
                if (wrong != null) {
                    drop(f, wrong);
                    return true;
                }
            }
            long begun = System.nanoTime();
            int n = 0;
            while (f.at < f.cells.length && n < CARVE_BLOCKS && ((n & 31) != 0 || System.nanoTime() - begun < CARVE_NANOS)) {
                carve(f, f.at++);
                n++;
            }
            long took = System.nanoTime() - begun;
            f.nanos += took;
            f.worst = Math.max(f.worst, took);
            f.ticks++;
            if (f.at < f.cells.length) {
                return false;
            }
            finish(f);
            return true;
        });
    }

    /**
     * The cells of a lair whose chunks are in, in the order they are carved; returns what is wrong with the ground
     * there (a lair not forced takes only the ground's own stuff, nothing built or held, and hardly any water), or
     * null.
     */
    private static String plan(Forming f) {
        LairShape shape = shape(f.lair);
        tremor.core.lair.LairCells cells = new tremor.core.lair.LairCells(shape);
        f.cells = java.util.Arrays.copyOf(cells.cells, cells.cells.length);
        f.zones = java.util.Arrays.copyOf(cells.zones, cells.zones.length);
        f.seal = cells.seal;
        f.walls = cells.walls;
        List<Map.Entry<Long, Integer>> air = new ArrayList<>(shape.air.entrySet());
        air.sort(Map.Entry.comparingByValue());
        for (int i = 0; i < air.size(); i++) {
            f.cells[f.walls + i] = air.get(i).getKey();
            f.zones[f.walls + i] = air.get(i).getValue();
        }
        if (f.force) {
            return null;
        }
        int wet = 0, open = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < f.cells.length; i++) {
            int[] c = LairShape.cell(f.cells[i]);
            pos.set(f.lair.x + c[0], f.lair.y + c[1], f.lair.z + c[2]);
            if (f.level.isOutsideBuildHeight(pos) || !f.level.getWorldBorder().isWithinBounds(pos)) {
                return "it would reach out of the world";
            }
            BlockState state = f.level.getBlockState(pos);
            if (i < f.walls && c[1] < 0 && state.isAir()) {
                open++; // the world's own cave or ravine where its rock would be
            }
            if (i < f.seal) {
                continue; // the seal is built up whatever was there; only how much of it is open counts
            }
            if (!state.getFluidState().isEmpty() && !state.hasBlockEntity()) {
                if (c[1] > -8) {
                    return "water at its mouth";
                }
                wet++;
            } else if (!natural(state) || state.getDestroySpeed(f.level, pos) < 0) {
                return "something built or unbreakable is in its way ("
                        + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()) + ")";
            }
        }
        if (open > OPEN_MOST) {
            return "a ravine or a big cave of the world cuts it (" + open + " cells open where its rock would be)";
        }
        return wet > f.cells.length / 40 ? "too much water in the ground there" : null;
    }

    /**
     * A lair is not formed where more of its rock than this (its seal and walls under the mouth's level, cells) is the
     * world's open air: a ravine or a big cave cuts it there (the owner, 2026-11-21); a small cave across a passage is
     * built up as it forms ({@link #seal}).
     */
    static final int OPEN_MOST = 450;

    /** One cell of a lair is carved: air where its air is; of its walls and seal, what must hold and what the oil has taken. */
    private static void carve(Forming f, int i) {
        int[] c = LairShape.cell(f.cells[i]);
        BlockPos pos = at(f.lair, c[0], c[1], c[2]);
        BlockState was = f.level.getBlockState(pos);
        if (!carvable(f.level, pos, was)) {
            return;
        }
        if (i >= f.walls) {
            if (!was.isAir()) {
                f.level.setBlock(pos, (c[1] < 0 ? Blocks.CAVE_AIR : Blocks.AIR).defaultBlockState(), FLAGS);
                f.carved++;
            }
            return;
        }
        BlockState now = seal(f.level, pos, was, shape(f.lair), f.lair.seed, c, f.zones[i], i >= f.seal, false);
        if (now != null) {
            f.level.setBlock(pos, now, FLAGS);
            f.carved++;
        }
    }

    /**
     * The oil as blots painted over the world's own rock, not as oiled stone (the owner, 2026-11-26: the black blocks
     * looked like a new block, "one keeps wanting to mine it, and it is plain stone", wrong sounds; he liked the dark
     * zones, so the oil in blots instead): the carving leaves a lair's rock the world's own and seals and the closing
     * fills with the ground's own rock, the clients paint the oil's zones over it ({@code tremor.client.lair.LairBlots}).
     * Off ({@code probe blots-off}, a dev switch for his look side by side): oiled stone as before. Lairs made before
     * keep the stone they have either way. Set on the client's thread in a game of one, read on the server's.
     */
    public static volatile boolean blots = true;

    /** The ground's own rock beside {@code pos} to seal or fill it with, or the oiled stone with {@link #blots} off. */
    static BlockState sealing(net.minecraft.world.level.LevelReader level, BlockPos pos) {
        return blots ? ground(level, pos) : TremorBlocks.OILED_STONE.get().defaultBlockState();
    }

    /**
     * What a cell of a lair's walls ({@code wall}) or of its seal round them becomes as it forms, or null: it stays as
     * it is. Under the mouth's level its rock is whole and its own (the owner, 2026-11-21): the world's cave or ravine
     * air there, water or lava, and what of the world is not a whole block (a plant, pointed dripstone, moss, lichen, a
     * vine, a cobweb: left in its walls they stood stuck in them) is built up with the ground's own block beside it; of
     * the walls themselves, what would flow or fall in and the floor under its air are sealed with oiled stone, and the
     * rest is the ground as it was, black where the oil has soaked it. With {@link #blots} on, no oiled stone: what is
     * sealed is the ground's own rock, the soaked rock stays as it was, and the clients paint the oil over it. Never what
     * the player made, nor a thing that holds things (not {@link #natural}). {@code LairStructure} carves by the same rule,
     * {@code built} (at the world's generation, where nothing is a player's yet): what else the generation put there (a
     * mineshaft's rails and fences, a structure's corridor) counts as the ground's, so its openings are shut too.
     */
    static BlockState seal(net.minecraft.world.level.LevelReader level, BlockPos pos, BlockState was, LairShape shape,
                           long seed, int[] c, int zone, boolean wall, boolean built) {
        boolean wet = !was.getFluidState().isEmpty();
        boolean loose = !wet && !was.isCollisionShapeFullBlock(level, pos); // air, or a thing not a whole block
        boolean falling = was.getBlock() instanceof net.minecraft.world.level.block.FallingBlock;
        boolean under = c[1] < 0;
        BlockState oiled = TremorBlocks.OILED_STONE.get().defaultBlockState();
        if (!built && !wet && !was.isAir() && !natural(was) && !(loose && plant(was))) {
            return null;
        }
        if (!wall) {
            return under && (wet || loose) ? ground(level, pos) : null;
        }
        boolean floor = shape.air(c[0], c[1] + 1, c[2]);
        if (wet || falling || under && loose && floor) {
            return sealing(level, pos);
        }
        boolean soaked = !blots && !was.is(TremorBlocks.OILED_STONE.get())
                && oiled(shape, seed, c[0], c[1], c[2], zone, floor);
        if (under && loose) {
            return soaked ? oiled : ground(level, pos);
        }
        return soaked && !loose ? oiled : null;
    }

    /** A plant of the world's own, not a whole block (a small dripleaf, an azalea, a spore blossom...). */
    private static boolean plant(BlockState state) {
        return state.getBlock() instanceof net.minecraft.world.level.block.BushBlock || state.is(Blocks.BIG_DRIPLEAF)
                || state.is(Blocks.BIG_DRIPLEAF_STEM) || state.is(Blocks.SPORE_BLOSSOM);
    }

    /**
     * The ground's own stone or earth beside {@code pos} (dirt for grass; never an ore, nor anything that falls), or the
     * stone of its depth.
     */
    static BlockState ground(net.minecraft.world.level.LevelReader level, BlockPos pos) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            if (!level.hasChunkAt(pos.relative(d))) {
                continue; // a chunk not loaded whole beside a lair's chunk shut as it loads (LairStructure.Piece#shut)
            }
            BlockState there = level.getBlockState(pos.relative(d));
            if (there.is(BlockTags.BASE_STONE_OVERWORLD)) {
                return there;
            }
            if (there.is(BlockTags.DIRT) && there.isCollisionShapeFullBlock(level, pos.relative(d))) {
                return Blocks.DIRT.defaultBlockState();
            }
        }
        return (pos.getY() < 0 ? Blocks.DEEPSLATE : Blocks.STONE).defaultBlockState();
    }

    /**
     * Whether the oil has soaked the wall cell {@code x, y, z} (of the lair's own grid) black: in ragged patches a few
     * blocks across, the more of them the deeper along the way the cell lies ({@code zone}: the part of the lair it
     * stands by), most of all on the heart's dome; fewer on the floors, so that what happens on them is seen; none
     * at the mouth (its stain is the painter's).
     */
    static boolean oiled(LairShape shape, long seed, int x, int y, int z, int zone, boolean floor) {
        // Read in the heart's light: its floor is the ground's own stuff with the oil in ragged stains on it (all black,
        // it showed nothing however bright the heart). The rule is the core's: the clients paint its zones as blots.
        return tremor.core.lair.LairOil.oiled(shape, seed, x, y, z, zone, floor);
    }

    /** A number 0..1 of its own for the cell {@code x, y, z}. */
    private static double unit(long seed, int x, int y, int z) {
        return (SeedMix.of(seed, LairShape.key(x, y, z)) >>> 11) * 0x1.0p-53;
    }

    /** Smooth noise 0..1 (about a half): the numbers of the whole cells round {@code x, y, z} eased into each other. */
    private static double noise(long seed, double x, double y, double z) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), z0 = (int) Math.floor(z);
        double fx = ease(x - x0), fy = ease(y - y0), fz = ease(z - z0), sum = 0;
        for (int c = 0; c < 8; c++) {
            int dx = c & 1, dy = c >> 1 & 1, dz = c >> 2;
            sum += unit(seed ^ 0x51ED, x0 + dx, y0 + dy, z0 + dz) * (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy)
                    * (dz == 0 ? 1 - fz : fz);
        }
        return sum;
    }

    private static double ease(double t) {
        return t * t * (3 - 2 * t);
    }

    /** A lair is carved: its socket and heart are set, its caches laid, the signs over it left; its chunks let go. */
    private static void finish(Forming f) {
        ServerLevel level = f.level;
        Lair lair = f.lair;
        LairShape shape = shape(lair);
        Random random = new Random(SeedMix.of(lair.seed, 0xCA7E));
        socket(level, lair, shape, random);
        caches(level, lair, shape, random);
        signs(level, lair, shape, random);
        letGo(f);
        lair.formed = true;
        WorldLairData.get(level).setDirty();
        status(level, "worldlair: FORMED");
        Tremor.LOGGER.info("World lair #{} formed at {} {} {}: {} blocks over {} ticks, {} ms in all, {} ms the longest tick",
                lair.id, lair.x, lair.y, lair.z, f.carved, f.ticks, String.format(Locale.ROOT, "%.1f", f.nanos / 1e6),
                String.format(Locale.ROOT, "%.2f", f.worst / 1e6));
    }

    /** The socket and the heart on it, as they are before a raid (the grip on it has no blocks: {@link #show}). */
    private static void socket(ServerLevel level, Lair lair, LairShape shape, Random random) {
        BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
        java.util.Set<Long> blocks = Grip.socket(shape, lair.seed);
        for (int i = 0; i < shape.socket.size(); i++) {
            int[] s = shape.socket.get(i);
            // The stalk under the heart is the creature's flesh; of the mound, one block in three, the rest the ground's
            // own rock with the oil painted on it as on the walls (the owner, 2026-11-26: no more oiled stone); none by
            // a finger.
            boolean fleshy = i < 2 || random.nextInt(3) == 0;
            if (blocks.contains(LairShape.key(s[0], s[1], s[2]))) {
                BlockPos pos = at(lair, s[0], s[1], s[2]);
                level.setBlock(pos, fleshy ? flesh : sealing(level, pos), FLAGS);
            }
        }
        level.setBlock(heart(lair), TremorBlocks.LAIR_HEART.get().defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    /**
     * A cache at the end of each pocket: rubble heaped against the wall, and in it a block that spills, when it is
     * dug out, the pack of one the creature swallowed (the belly's old loot; invented, never a real player's things).
     */
    private static void caches(ServerLevel level, Lair lair, LairShape shape, Random random) {
        var table = level.getServer().getLootData().getLootTable(CACHE_LOOT);
        int laid = 0, things = 0;
        for (int i = 0; i < shape.caches.size(); i++) {
            int[] c = shape.caches.get(i);
            BlockPos pos = at(lair, c[0], c[1], c[2]);
            if (!level.getBlockState(pos).isAir() || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(),
                    net.minecraft.core.Direction.UP)) {
                continue;
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos by = pos.offset(dx, 0, dz);
                    if ((dx != 0 || dz != 0) && random.nextDouble() < 0.6 && level.getBlockState(by).isAir()
                            && level.getBlockState(by.below()).isFaceSturdy(level, by.below(), net.minecraft.core.Direction.UP)) {
                        level.setBlock(by, rubble(random), FLAGS);
                        if (random.nextDouble() < 0.3 && level.getBlockState(by.above()).isAir()) {
                            level.setBlock(by.above(), rubble(random), FLAGS);
                        }
                    }
                }
            }
            level.setBlock(pos, TremorBlocks.RUBBLE_CACHE.get().defaultBlockState(), Block.UPDATE_CLIENTS);
            if (random.nextBoolean() && level.getBlockState(pos.above()).isAir()) {
                level.setBlock(pos.above(), rubble(random), FLAGS); // half buried
            }
            if (level.getBlockEntity(pos) instanceof tremor.block.RubbleCacheBlockEntity cache) {
                cache.add(table.getRandomItems(new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
                        .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN,
                                net.minecraft.world.phys.Vec3.atCenterOf(pos))
                        .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.CHEST),
                        SeedMix.of(lair.seed, 0xCAC0 + i)));
                laid++;
                things += cache.stacks().size();
            }
        }
        Tremor.LOGGER.info("World lair #{}: {} of {} caches laid in its pockets, {} stacks in them", lair.id, laid,
                shape.caches.size(), things);
    }

    /**
     * A lair won: by its seed, one in four times one of its caches still standing gets one shard
     * ({@link tremor.core.lair.CacheShard}). Only these caches, the lair's own, and only on its win.
     */
    private static void shardInCache(ServerLevel level, Lair lair, LairShape shape) {
        java.util.List<tremor.block.RubbleCacheBlockEntity> standing = new ArrayList<>();
        for (int[] c : shape.caches) {
            if (level.getBlockEntity(at(lair, c[0], c[1], c[2])) instanceof tremor.block.RubbleCacheBlockEntity cache) {
                standing.add(cache);
            }
        }
        int i = tremor.core.lair.CacheShard.pick(lair.seed, standing.size());
        if (i >= 0) {
            standing.get(i).add(List.of(new net.minecraft.world.item.ItemStack(tremor.item.TremorItems.SHARD.get())));
            Tremor.LOGGER.info("Lair #{}: won, a shard in its cache at {}", lair.id, standing.get(i).getBlockPos());
        } else {
            Tremor.LOGGER.info("Lair #{}: won, no shard in its caches ({} standing)", lair.id, standing.size());
        }
    }

    /** A block of a cache's rubble: mostly gravel, some cobbled deepslate and tuff (as on a crater's bottom). */
    private static BlockState rubble(Random random) {
        int roll = random.nextInt(20);
        return (roll < 3 ? Blocks.TUFF : roll < 8 ? Blocks.COBBLED_DEEPSLATE : Blocks.GRAVEL).defaultBlockState();
    }

    /** A lair that cannot be carved after all ({@code why}) is forgotten, its chunks let go. */
    private static void drop(Forming f, String why) {
        letGo(f);
        WorldLairData data = WorldLairData.get(f.level);
        data.lairs().remove(f.lair);
        data.setDirty();
        Tremor.LOGGER.info("World lair #{} at {} {} {} is given up: {}", f.lair.id, f.lair.x, f.lair.y, f.lair.z, why);
        status(f.level, "worldlair: GIVEN UP");
    }

    private static void letGo(Forming f) {
        for (net.minecraft.world.level.ChunkPos chunk : f.chunks) {
            f.level.getChunkSource().removeRegionTicket(HOLD, chunk, 2, chunk);
        }
        f.chunks.clear();
    }

    /** Whether a lair may take this block: not the unbreakable, not the mod's own (but its own oiled stone). */
    private static boolean carvable(ServerLevel level, BlockPos pos, BlockState state) {
        return state.getDestroySpeed(level, pos) >= 0 && !state.hasBlockEntity()
                && (state.is(TremorBlocks.OILED_STONE.get()) || !Tremor.MODID.equals(
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace()));
    }

    /**
     * A lair is begun near {@code player}, its mouth on dry, open ground some way off; null if no place round them
     * would do. Whether the ground under it suits shows once its chunks are in ({@link #plan}); {@code force}: any
     * ground, and no heed to the lairs already there.
     */
    static Lair placeNear(ServerLevel level, ServerPlayer player, boolean force) {
        Random random = new Random(level.random.nextLong());
        WorldLairData data = WorldLairData.get(level);
        int spacing = TremorConfig.COMMON.worldLair.spacing.get();
        for (int i = 0; i < (force ? 8 * TRIES : TRIES); i++) {
            double a = random.nextDouble() * 2 * Math.PI, d = NEAR_LEAST + random.nextDouble() * (NEAR_MOST - NEAR_LEAST);
            int x = (int) Math.floor(player.getX() + d * Math.cos(a)), z = (int) Math.floor(player.getZ() + d * Math.sin(a));
            if (!level.hasChunk(x >> 4, z >> 4) || data.lairs().stream().anyMatch(l -> l.distance(x, z) < spacing)
                    && !force) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos top = new BlockPos(x, y - 1, z);
            // A mouth opens in the ground itself: not in water, not through a tree's trunk or anything built.
            BlockState ground = level.getBlockState(top);
            if (!level.getFluidState(top).isEmpty() || !level.getFluidState(top.above()).isEmpty() || !natural(ground)
                    || ground.is(BlockTags.LOGS) || ground.is(BlockTags.LEAVES) || ground.isAir()) {
                continue;
            }
            Lair lair = make(level, x, y, z, random.nextLong(), force);
            if (lair != null) {
                return lair;
            }
        }
        return null;
    }

    // ---- the tick ----

    /** The server's whole ticks and the lairs' own part of them since last asked ({@code /tremor worldlair cost}). */
    private static long tickBegan, tickSum, tickMost, lairSum, lairMost;
    private static int ticksCounted;

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        long began = System.nanoTime();
        tickLairs(event);
        long took = System.nanoTime() - began;
        lairSum += took;
        lairMost = Math.max(lairMost, took);
    }

    private static void tickLairs(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        slides();
        forming();
        if (event.getServer().getTickCount() % 20 == 0) {
            reward(event.getServer());
        }
        for (ServerLevel level : event.getServer().getAllLevels()) {
            WorldLairData data = WorldLairData.get(level);
            long now = level.getGameTime();
            if (now % 20 == 0 && (data.lairs().stream().anyMatch(l -> l.spent && now < l.cleansedUntil)
                    || LIVE.getOrDefault(level.dimension(), Map.of()).values().stream().anyMatch(WorldLairs::raids))) {
                cleanse(level);
            }
            if (level.dimension() == Level.OVERWORLD && now % 20 == 0) {
                look(level, data, now);
            }
            if (data.lairs().isEmpty()) {
                continue;
            }
            Map<Integer, Live> lives = LIVE.computeIfAbsent(level.dimension(), k -> new HashMap<>());
            for (Lair lair : List.copyOf(data.lairs())) {
                if (!lair.formed) {
                    if (FORMING.stream().noneMatch(f -> f.lair == lair)) {
                        // A restart cut its carving short: again from the start, its ground checked as the first time
                        // (review-lair: a natural one was carved into whatever was there).
                        begin(level, lair, !lair.natural);
                    }
                    continue;
                }
                if (outline(lair) == null) {
                    continue; // one kept before outlines were: its shape being worked out on a worker, a moment
                }
                if (lair.outlined) {
                    lair.outlined = false;
                    data.setDirty(); // its outline kept from now on
                }
                boolean near = false, coming = false;
                for (ServerPlayer player : level.players()) {
                    near |= about(lair, player.getX(), player.getZ(), ACTIVE);
                    coming |= about(lair, player.getX(), player.getZ(), ACTIVE + COMING);
                }
                Live live = lives.get(lair.id);
                near |= live != null && !live.ghosts.isEmpty(); // a script's test players keep it awake as players do
                if (live == null && (near || coming)) {
                    prepare(lair); // its shape worked out on a worker before anyone is near enough to wake it
                }
                if (near && live == null) {
                    if (!shaped(lair)) {
                        continue; // its shape a tick or two more on its worker (one come straight in by a teleport)
                    }
                    live = new Live(level.dimension(), lair.id);
                    live.shape(shape(lair), lair.seed, RaidRules.moreFingers(lair.failed));
                    live.phase = lair.spent ? Phase.SPENT : Phase.ASLEEP;
                    kept(level, lair, live);
                    lives.put(lair.id, live);
                    clearAir(level, lair, live, "someone came near");
                }
                if (live == null) {
                    if (lair.spent && now >= lair.cleansedUntil && now % 20 == lair.id % 20 && !won(level, lair)
                            && !trialData(level.getServer()).claims.awaits(lair.id) && loaded(level, lair)) {
                        revive(level, lair);
                    }
                    if (!coming && (lair.shape != null || lair.building != null)) {
                        release(lair); // nobody near: worked out again when someone comes
                    }
                    continue;
                }
                LairShape shape = live.shape;
                if (!near) {
                    if (live.phase == Phase.LOOSE || live.phase == Phase.ESCAPE) {
                        // Everyone gone with its heart torn off and the lair not yet closing: it is spent (asleep
                        // again with no heart to touch, it could never be raided nor closed). It stays open. Gone with
                        // the node in hand (a teleport), they have not carried it out: it is the creature's.
                        ServerPlayer gone = live.runner == null ? null
                                : level.getServer().getPlayerList().getPlayer(live.runner);
                        int kept = (gone == null ? 0 : swallowNodes(level, gone, lair.id, false))
                                + sweepNodes(level, lair, shape);
                        live.back |= kept > 0;
                        lair.spent = true;
                        lair.won = lair.ajar = !live.back; // nowhere to be found: somebody has it
                        lair.wonKnown = true;
                        lair.cleansedUntil = now + (long) (TremorConfig.COMMON.worldLair.cleansedDays.get() * 24000);
                        data.setDirty();
                        unglow(level, live);
                        Tremor.LOGGER.info("Lair #{}: nobody near any more after its heart was torn off; spent, {} node(s) "
                                + "of it go into the belly{}", lair.id, kept, lair.won ? ": it stays shut" : "");
                    } else if (live.phase == Phase.RAID) {
                        failed(level, lair, "everyone went far from it"); // stronger for its next raid
                    }
                    unwait(level, lair, live); // nobody near to see them slide
                    forget(level, live);
                    lives.remove(lair.id);
                    continue;
                }
                if (lair.ajar && live.phase == Phase.SPENT && party(level, lair, live).isEmpty()) {
                    live.runner = null; // whoever that was, what is in their ender chest by now is theirs
                    over(level, lair, live, now, "its node is somebody's, and nobody is in it", true);
                }
                tick(level, lair, live, now);
                if (now % 20 == 0 && !lair.spent) {
                    // Whoever is in its ways has found it: the raid's hint opens, before its heart is touched.
                    for (ServerPlayer player : level.players()) {
                        if (about(lair, player.getX(), player.getZ(), 2)
                                && level(lair, shape, player.getX(), player.getY(), player.getZ(), 2) != Integer.MIN_VALUE) {
                            tremor.advancement.TremorTriggers.fire(tremor.advancement.TremorTriggers.LAIR, player);
                        }
                    }
                }
                if (now % 10 == 0 && lair.formed && !lair.spent) {
                    // What grows in the black round its mouth withers, as on the home lair's (the owner, 2026-11-22).
                    if (live.stain == null) {
                        live.stain = new tremor.core.lair.LairStain(lair.x + 0.5, lair.z + 0.5, lair.seed); // as its clients draw it
                    }
                    Lairs.wither(level, lair.x + 0.5, lair.y, lair.z + 0.5, STAIN + 2, live.stain); // the home lair's rule spares the outer 2 blocks of a growing black; this one does not grow
                }
                // While it closes behind its runner, its front is told every tick (and once more as it stops); its grip
                // whenever it changes.
                if (now % STAIN_EVERY == lair.id % STAIN_EVERY || live.told > 0 || front(live, now) > 0
                        || Grip.pack(live.cracks, lair.crumbled) != live.gripTold) {
                    tell(level, lair, live, now);
                }
            }
        }
    }

    /** Each player in the overworld is looked at now and then: by chance a lair forms near them. */
    private static void look(ServerLevel level, WorldLairData data, long now) {
        WorldLairConfig config = TremorConfig.COMMON.worldLair;
        if (!config.enabled.get() || tremor.TremorSwitch.off(level)) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            long next = NEXT_LOOK.computeIfAbsent(player.getUUID(), id -> now + (long) (config.checkMinutes.get() * 1200));
            if (now < next || player.isSpectator()) {
                continue;
            }
            NEXT_LOOK.put(player.getUUID(), now + (long) (config.checkMinutes.get() * 1200));
            if (level.random.nextDouble() < config.chance.get()) {
                Lair lair = placeNear(level, player, false);
                Tremor.LOGGER.info("World lairs: {} looked at, {}", player.getGameProfile().getName(),
                        lair == null ? "no place suited" : "lair #" + lair.id + " formed");
            }
        }
    }

    private static void tick(ServerLevel level, Lair lair, Live live, long now) {
        if (!live.gripSet && level.isLoaded(heart(lair))) {
            for (int f = 0; f < live.fingers.size(); f++) {
                show(level, lair, live, f); // an old lair's grip blocks go; the crack's light as it stands
            }
            live.gripSet = true;
        }
        if (live.phase == Phase.SPENT && live.gripSet) {
            undermined(level, lair, live);
        }
        runCracks(level, lair, live, now);
        veinStep(level, lair, live, now);
        switch (live.phase) {
            case ASLEEP -> {
                sleepers(level, lair, live);
                live.minis.removeIf(MiniTremor::isRemoved);
                MainNests.tick(level, lair, live, now);
                if (now >= live.nextBeat) {
                    beat(level, lair, live, 0, false);
                    live.nextBeat = now + TrapRules.beatTicks(0);
                    if (live.stage != 0) {
                        live.stage = 0;
                        tell(level, lair, live, now);
                    }
                }
            }
            case RAID -> {
                if (tremor.TremorSwitch.peaceful(level)) {
                    fail(level, lair, live, now, "peaceful difficulty"); // not counted against the player (failed)
                    break;
                }
                raid(level, lair, live, now);
                eat(level, lair, live, now);
                MainNests.hands(level, lair, live, now);
            }
            case LOOSE, ESCAPE -> {
                finale(level, lair, live, now);
                eat(level, lair, live, now);
                MainNests.tick(level, lair, live, now); // its living nests' strands cling in the avalanche
            }
            case CLOSING -> {
                closing(level, lair, live, now);
                MainNests.tick(level, lair, live, now);
            }
            default -> {
            }
        }
        bar(level, lair, live, now);
    }

    /** The raid's bar is kept this long after the raid (ticks): the last finger dies out on it, then it fades away. */
    static final int BAR_AFTER = 60;

    /**
     * The raid's bar over the screens of those in it (the owner, 2026-11-22: a progress bar for the lair once touched,
     * showing well what is mended or fed back): a boss bar each client draws as the grip itself
     * ({@code tremor.client.lair.LairBar}), its progress the fingers still standing. Kept a moment after the raid, the
     * node out or the raid failed, its progress 0, for the clients to fade it out up the screen.
     */
    private static void bar(ServerLevel level, Lair lair, Live live, long now) {
        if (live.phase == Phase.RAID && live.cracks != null) {
            if (live.bar == null) {
                live.bar = new net.minecraft.server.level.ServerBossEvent(Component.translatable("tremor.lair.bar"),
                        net.minecraft.world.BossEvent.BossBarColor.RED, net.minecraft.world.BossEvent.BossBarOverlay.PROGRESS);
            }
            List<ServerPlayer> in = party(level, lair, live);
            for (ServerPlayer p : List.copyOf(live.bar.getPlayers())) {
                if (!in.contains(p)) {
                    live.bar.removePlayer(p);
                }
            }
            in.forEach(live.bar::addPlayer);
            live.bar.setProgress(1 - broken(live) / (float) Math.max(1, live.cracks.length));
            live.barUntil = now + BAR_AFTER;
        } else if (live.bar != null) {
            live.bar.setProgress(0); // over (the node out, or the raid failed): the clients fade it out up the screen
            if (now >= live.barUntil) {
                live.bar.removeAllPlayers();
                live.bar = null;
            }
        }
    }

    /**
     * The sleepers out under the floors: those round the heart while a player is near its cave, each of the other
     * caves' while one is near its own place (none were there to see them come); those nobody is near any more go.
     */
    private static void sleepers(ServerLevel level, Lair lair, Live live) {
        LairShape shape = live.shape;
        int heart = shape.chambers.size() - 1;
        double[] mid = middle(lair);
        live.sleepers.removeIf(SleeperEntity::isRemoved);
        live.sentries.values().removeIf(SleeperEntity::isRemoved);
        boolean round = live.sleepers.isEmpty() && playerWithin(level, mid[0], lair.y + shape.heart.y, mid[1], SLEEPER_NEAR);
        for (int i = 0; i < shape.sleepers.size(); i++) {
            int[] s = shape.sleepers.get(i);
            // Where it sleeps under the floor, heard from there as ever; its knot may lie on a wall or the roof above.
            double x = lair.x + s[0] + 0.5, y = lair.y + s[1], z = lair.z + s[2] + 0.5;
            if (s[3] == heart ? !round : live.sentries.containsKey(i) || !playerWithin(level, x, y, z, SLEEPER_NEAR)) {
                continue;
            }
            SleeperEntity sleeper = LairEntities.SLEEPER.get().create(level);
            if (sleeper == null) {
                return;
            }
            sleeper.lair = lair.id;
            sleeper.index = i;
            sleeper.homeX = x;
            sleeper.homeY = y;
            sleeper.homeZ = z;
            sleeper.moveTo(x, y, z);
            level.addFreshEntity(sleeper);
            if (s[3] == heart) {
                live.sleepers.add(sleeper);
            } else {
                live.sentries.put(i, sleeper);
            }
        }
        live.sentries.values().removeIf(s -> {
            if (playerWithin(level, s.homeX, s.homeY, s.homeZ, SLEEPER_FAR)) {
                return false;
            }
            s.discard();
            return true;
        });
        if (!live.sleepers.isEmpty() && !playerWithin(level, mid[0], lair.y + shape.heart.y, mid[1], SLEEPER_FAR)) {
            live.sleepers.forEach(SleeperEntity::discard);
            live.sleepers.clear();
        }
    }

    /**
     * A beat of the heart: heard (a heartbeat asleep, a thump in the raid), the flesh of its socket flashing with
     * it, crumbs off the socket. The pulse it sends out along the veins is the clients' to draw: they know when it
     * beats ({@link #tell}).
     */
    static void beat(ServerLevel level, Lair lair, Live live, int stage, boolean raid) {
        BlockPos heart = heart(lair);
        if (!level.getBlockState(heart).is(TremorBlocks.LAIR_HEART.get())) {
            return;
        }
        if (raid) {
            level.playSound(null, heart, tremor.sound.TremorSounds.THUMP.get(), SoundSource.HOSTILE,
                    1.2F + 0.35F * stage, 0.55F + 0.05F * stage);
        } else {
            level.playSound(null, heart, tremor.sound.TremorSounds.LAIR_HEART_BEAT.get(), SoundSource.HOSTILE, 0.8F,
                    0.55F);
        }
        for (int[] s : live.shape.socket) {
            LairVeinBlock.pulse(level, at(lair, s[0], s[1], s[2]));
        }
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, TremorBlocks.OILED_STONE.get().defaultBlockState()),
                heart.getX() + 0.5, heart.getY() + 0.05, heart.getZ() + 0.5, raid ? 6 : 2, 0.9, 0.05, 0.9, 0.05);
    }

    /**
     * What the clients near a lair are told of it (they keep it; told again now and then, and at once when its heart
     * changes its beat): the black stain round its mouth, and the lair itself, by which they draw its veins and heart.
     */
    static void tell(ServerLevel level, Lair lair, Live live, long now) {
        live.told = front(live, now);
        live.gripTold = Grip.pack(live.cracks, lair.crumbled);
        // Spent, the stain draws back over five seconds from the end of the raid (nothing left of it once that is long past).
        float r0 = lair.spent ? live.overAt > 0 ? STAIN : 0 : STAIN, r1 = lair.spent ? 0 : STAIN;
        long t0 = lair.spent && live.overAt > 0 ? live.overAt : now - 1, t1 = lair.spent && live.overAt > 0
                ? live.overAt + 100 : now;
        int id = -1_000_000 - lair.id;
        TremorLairPayload stain = new TremorLairPayload(TremorLairPayload.STATE, id, lair.x + 0.5, lair.y - 1,
                lair.z + 0.5, lair.seed, r0, t0, r1, t1, 0, 0, TremorLairPayload.WORLD);
        boolean beats = level.getBlockState(heart(lair)).is(TremorBlocks.LAIR_HEART.get());
        TremorLairPayload heart = TremorLairPayload.heart(id, lair.x, lair.y, lair.z, lair.seed, lair.chambers,
                lair.sleepers, lair.sentries, lair.caches, beats ? live.stage : -1, live.nextBeat,
                beats ? TrapRules.beatTicks(live.stage) : 0, (float) live.told, live.gripTold,
                RaidRules.moreFingers(lair.failed), lair.spent && lair.won ? lair.wonAt : Long.MIN_VALUE);
        // A won one's: which faces of its web the shears took off (VineScrape), however few.
        tremor.network.TremorVinePayload scraped = lair.spent && lair.won ? VineScrape.told(lair) : null;
        for (ServerPlayer player : level.players()) {
            if (about(lair, player.getX(), player.getZ(), STAIN_TRACK)) {
                TremorNetwork.sendToPlayer(player, stain);
                TremorNetwork.sendToPlayer(player, heart);
                if (scraped != null) {
                    TremorNetwork.sendToPlayer(player, scraped);
                }
            }
        }
        if (live.told <= 0 || now % STAIN_EVERY == lair.id % STAIN_EVERY) {
            // Its main nests' hearts, for whoever came near since: now and then, not with every tick's word of the closing's
            // front (each changed heart is told by MainNests as it changes).
            MainNests.tellHearts(level, lair, live, now);
        }
    }

    /** No player near any more: its sleepers go (nobody sees), what it was doing is dropped. */
    private static void forget(ServerLevel level, Live live) {
        MainNests.drop(level, live); // whoever a strand held let go
        if (live.bar != null) {
            live.bar.removeAllPlayers();
            live.bar = null;
        }
        for (SleeperEntity sleeper : live.sleepers) {
            sleeper.discard();
        }
        live.sleepers.clear();
        for (SleeperEntity sleeper : live.sentries.values()) {
            sleeper.discard();
        }
        live.sentries.clear();
        for (MiniTremor mini : live.minis) {
            mini.discard();
        }
        live.minis.clear();
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        LIVE.clear();
        NEXT_LOOK.clear();
        STEPS.clear(); // their waits are in this world's game time: another world opened next would wait on them
        STAND_INS.clear();
        SLIDES.clear(); // those still waiting for their turn hold the old level
        WAITING.clear();
        FORMING.clear(); // what was held loaded for them is not kept; a lair half carved is carved again next time
    }

    // ---- the raid ----

    /** The player of a raid farther than this from the middle (blocks), and not in the tunnel, has left it: it fails. */
    static final double LEASH = 40;
    /**
     * A sleeper that heard someone stirs and lets one out no sooner again than this (ticks); so no more than
     * ASLEEP_MINIS out within {@link #ASLEEP_NEAR} blocks of whoever woke it, and ASLEEP_MOST in the whole lair (the
     * owner, 2026-11-27: the nests woke far too seldom, two out anywhere in the lair held every other one back).
     */
    static final int STIR_AGAIN = 120, ASLEEP_MINIS = 3, ASLEEP_MOST = 8;
    static final double ASLEEP_NEAR = 24;

    /** Whether a sleeping lair may let one more small one out at {@code player} ({@link #ASLEEP_MINIS}). */
    static boolean roomFor(Live live, ServerPlayer player) {
        live.minis.removeIf(MiniTremor::isRemoved);
        long near = live.minis.stream().filter(m -> m.distanceToSqr(player) < ASLEEP_NEAR * ASLEEP_NEAR).count();
        return near < ASLEEP_MINIS && live.minis.size() < ASLEEP_MOST;
    }

    /** Someone touched the heart at {@code pos}: if it is a sleeping lair's, its raid begins with {@code player}'s. */
    public static boolean touch(ServerLevel level, BlockPos pos, ServerPlayer player) {
        for (Lair lair : WorldLairData.get(level).lairs()) {
            if (!lair.formed || !heart(lair).equals(pos)) {
                continue;
            }
            Live live = LIVE.getOrDefault(level.dimension(), Map.of()).get(lair.id);
            if (live == null || live.phase != Phase.ASLEEP || player.isSpectator()) {
                return true;
            }
            start(level, lair, live, player, level.getGameTime());
            return true;
        }
        return false;
    }

    private static void start(ServerLevel level, Lair lair, Live live, ServerPlayer player, long now) {
        if (tremor.TremorSwitch.peaceful(level)) {
            return; // no raid begins on peaceful
        }
        MainNests.drop(level, live); // its nests' strands let go and lie still (they belong to its sleep)
        live.phase = Phase.RAID;
        live.runner = player.getUUID();
        live.start = now;
        live.round = 0;
        live.wave = 1;
        live.waveAt = now + RaidRules.LEAD_TICKS;
        live.side = -1;
        live.nextBeat = now;
        live.stage = RaidRules.stage(0);
        LairShape shape = live.shape;
        long seed = lair.seed;
        live.starts = java.util.concurrent.CompletableFuture.supplyAsync(() -> Starts.of(shape, seed),
                net.minecraft.Util.backgroundExecutor()); // where its closing's flood starts, ready long before the take
        regrip(level, lair, live); // whole, whatever an earlier raid left of it
        tell(level, lair, live, now);
        BlockPos heart = heart(lair);
        level.playSound(null, heart, tremor.sound.TremorSounds.THUMP.get(), SoundSource.HOSTILE, 3.0F, 0.45F);
        level.playSound(null, heart, tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 2.0F, 0.6F);
        for (SleeperEntity sleeper : live.sleepers) {
            sleeper.stir(now);
        }
        // Whatever was put into its air before anyone was near enough for it to know (nothing of its own, no fluid);
        // and what of the world stands in its way (a geode, dripstone, a tree's crown that the chunks generated after its
        // carving grew into it: the owner found its way shut so) is gone, its way open again.
        int[] dried = dry(level, lair, live.shape);
        java.util.Set<Long> socket = new java.util.HashSet<>();
        live.shape.socket.forEach(k -> socket.add(LairShape.key(k[0], k[1], k[2])));
        int cleared = 0;
        for (long key : live.shape.air.keySet()) {
            int[] c = LairShape.cell(key);
            BlockPos pos = at(lair, c[0], c[1], c[2]);
            BlockState state = level.getBlockState(pos);
            boolean pocket = live.shape.caches.stream().anyMatch(k -> Math.abs(k[0] - c[0]) <= 2
                    && Math.abs(k[1] - c[1]) <= 2 && Math.abs(k[2] - c[2]) <= 2); // its caches' own rubble
            if (pocket || state.isAir() || !state.getFluidState().isEmpty() || live.placed.containsKey(pos)
                    || net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace()
                    .equals(Tremor.MODID) && !state.is(TremorBlocks.OILED_STONE.get())) {
                continue;
            }
            if (!natural(state)) {
                live.placed.put(pos, now);
            } else if (!socket.contains(key) && carvable(level, pos, state)) {
                level.setBlock(pos, (c[1] < 0 ? Blocks.CAVE_AIR : Blocks.AIR).defaultBlockState(), FLAGS);
                cleared++;
            }
        }
        Tremor.LOGGER.info("Lair #{}: {} touched its heart; the raid begins ({} fingers of the grip, a wave each; {} things "
                + "put in it to eat; {} blocks of the world's in its way gone; {} cells of its air wet with the world's water"
                + " or lava dried, {} sources of it gone, {} of its walls it poured in by sealed)", lair.id,
                player.getGameProfile().getName(), live.fingers.size(), live.placed.size(), cleared, dried[0], dried[1],
                dried[2]);
        List<ServerPlayer> in = party(level, lair, live);
        in.add(player); // whoever touched it, from wherever
        in.forEach(p -> tremor.advancement.TremorTriggers.fire(tremor.advancement.TremorTriggers.RAID, p));
        status(level, "worldlair: RAID");
    }

    /**
     * The world's water or lava that came into a formed lair's air since it formed (down its open mouth, or from ground
     * generated after its carving: the owner, 2026-11-23, found a lake of lava in one) goes as it wakes, someone come
     * near, as it does as its raid begins ({@link #dry}); only where its ground is loaded.
     */
    private static void clearAir(ServerLevel level, Lair lair, Live live, String why) {
        if (!lair.formed || lair.spent) {
            return;
        }
        int[] dried = dry(level, lair, live.shape);
        if (dried[0] > 0) {
            Tremor.LOGGER.info("Lair #{}: {} cells of the world's water or lava gone from its air ({}), {} sources of it "
                    + "gone, {} of its walls it poured in by sealed", lair.id, dried[0], why, dried[1], dried[2]);
        }
    }

    /** Of the world's water or lava in a lair's air, so many cells at most are followed back to what feeds it. */
    static final int FEED_MOST = 4096;

    /**
     * The world's water or lava in a lair's air is gone as its raid begins, and so are the sources that fed it and their
     * stream outside when they are few (a spring, a pool); a lake or a sea is not drained, its
     * water stopped instead where it pours in, its walls there sealed as a forming seals wet walls ({@link #seal}).
     * 20261004's lair B: a spring 17 blocks up the hill over its mouth poured down its whole way into its last cave, and
     * wading up against the stream no runner keeps ahead of the closing. Returns {wet cells of its air, sources gone,
     * walls sealed}.
     */
    private static int[] dry(ServerLevel level, Lair lair, LairShape shape) {
        java.util.ArrayDeque<BlockPos> open = new java.util.ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        List<BlockPos> wet = new ArrayList<>(), sources = new ArrayList<>(), inlets = new ArrayList<>();
        for (long key : shape.air.keySet()) {
            int[] c = LairShape.cell(key);
            BlockPos pos = at(lair, c[0], c[1], c[2]);
            if (level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) {
                wet.add(pos);
                seen.add(pos);
                open.add(pos);
            }
        }
        while (!open.isEmpty() && seen.size() < FEED_MOST) {
            BlockPos pos = open.poll();
            boolean inside = shape.air.containsKey(LairShape.key(pos.getX() - lair.x, pos.getY() - lair.y, pos.getZ() - lair.z));
            for (net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
                BlockPos n = pos.relative(side);
                if (seen.contains(n) || !level.isLoaded(n)
                        || !(level.getBlockState(n).getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) {
                    continue;
                }
                seen.add(n);
                open.add(n);
                if (!shape.air.containsKey(LairShape.key(n.getX() - lair.x, n.getY() - lair.y, n.getZ() - lair.z))) {
                    if (inside) {
                        inlets.add(n); // a wall cell of its, the water coming in by it
                    }
                    if (level.getFluidState(n).isSource()) {
                        sources.add(n);
                    }
                }
            }
        }
        boolean few = open.isEmpty();
        for (BlockPos pos : few ? List.<BlockPos>of() : inlets) {
            level.setBlock(pos, sealing(level, pos), Block.UPDATE_ALL);
        }
        // A small body goes whole, its stream outside too: left to recede, a stream of 100 blocks still ran down the way
        // 45 s on (20261004 B again).
        for (BlockPos pos : few ? seen : wet) {
            level.setBlock(pos, (pos.getY() < lair.y ? Blocks.CAVE_AIR : Blocks.AIR).defaultBlockState(), Block.UPDATE_ALL);
        }
        return new int[]{wet.size(), few ? sources.size() : 0, few ? 0 : inlets.size()};
    }

    /** The raid's player while they are still in it: alive, here, by the heart's cave or anywhere in the lair; else null. */
    static ServerPlayer runner(ServerLevel level, Lair lair, Live live) {
        ServerPlayer player = live.runner == null ? null : level.getServer().getPlayerList().getPlayer(live.runner);
        return in(level, lair, live, player) ? player : null;
    }

    /** Whether {@code player} is in the raid of {@code lair}: alive, here, by the heart's cave or anywhere in the lair. */
    static boolean in(ServerLevel level, Lair lair, Live live, ServerPlayer player) {
        if (player == null || !player.isAlive() || player.level() != level || player.isSpectator()) {
            return false;
        }
        double[] mid = middle(lair);
        // With the heart torn off, anywhere in the lair's reach is in it: a shaft of their own, or out of one.
        boolean escape = live.phase == Phase.LOOSE || live.phase == Phase.ESCAPE;
        return Math.hypot(player.getX() - mid[0], player.getZ() - mid[1]) <= LEASH
                || level(lair, live.shape, player.getX(), player.getY(), player.getZ(), 8) != Integer.MIN_VALUE
                || escape && reach(lair, live.shape, 16, 48).contains(player.position());
    }

    /** The players of {@code level}, stand-ins of a test among them ({@link #STAND_INS}). */
    static List<ServerPlayer> players(ServerLevel level) {
        List<ServerPlayer> all = new ArrayList<>(level.players());
        all.addAll(STAND_INS.values());
        return all;
    }

    /** The players in the raid of {@code lair} now ({@link #in}). */
    static List<ServerPlayer> party(ServerLevel level, Lair lair, Live live) {
        List<ServerPlayer> all = players(level);
        all.removeIf(p -> !in(level, lair, live, p));
        return all;
    }

    /** The player in the raid of {@code lair} nearest {@code at}; null if nobody is in it. */
    static ServerPlayer nearest(ServerLevel level, Lair lair, Live live, net.minecraft.world.phys.Vec3 at) {
        return party(level, lair, live).stream().min(java.util.Comparator.comparingDouble(p -> p.distanceToSqr(at)))
                .orElse(null);
    }

    /**
     * Who goes on with the raid ({@link RaidRules#runner}): its runner while in it, else whoever is left in it nearest
     * the heart, who takes the runner's part (said); null when nobody is left in it.
     */
    static ServerPlayer goesOn(ServerLevel level, Lair lair, Live live) {
        List<ServerPlayer> all = players(level);
        boolean[] in = new boolean[all.size()];
        double[] toHeart = new double[all.size()];
        int runner = -1;
        net.minecraft.world.phys.Vec3 heart = net.minecraft.world.phys.Vec3.atCenterOf(heart(lair));
        for (int i = 0; i < all.size(); i++) {
            in[i] = in(level, lair, live, all.get(i));
            toHeart[i] = all.get(i).position().distanceTo(heart);
            runner = runner < 0 && all.get(i).getUUID().equals(live.runner) ? i : runner;
        }
        int i = RaidRules.runner(runner, in, toHeart);
        if (i >= 0 && i != runner) {
            ServerPlayer next = all.get(i);
            live.runner = next.getUUID();
            Tremor.LOGGER.info("Lair #{}: its player is gone, dead or far; {} goes on with the raid", lair.id,
                    next.getGameProfile().getName());
            status(level, "worldlair: RUNNER " + next.getGameProfile().getName());
        }
        return i < 0 ? null : all.get(i);
    }

    /**
     * A small one whose own player is gone (dead, away, looking on) goes for whoever is left in its lair's raid or way
     * out, the nearest; null if nobody is (it goes down, as ever).
     */
    static ServerPlayer prey(ServerLevel level, MiniTremor mini) {
        Live live = LIVE.getOrDefault(level.dimension(), Map.of()).get(mini.lair);
        Lair lair = live == null ? null : lair(level, live.id);
        return lair == null || live.phase != Phase.RAID && live.phase != Phase.ESCAPE ? null
                : nearest(level, lair, live, mini.position());
    }

    /** Each small one goes for whoever of the raid is nearest it, looked at again every second. */
    static void hunt(ServerLevel level, Lair lair, Live live, long now) {
        if (now % 20 != 0) {
            return;
        }
        for (MiniTremor mini : live.minis) {
            ServerPlayer near = nearest(level, lair, live, mini.position());
            if (near != null) {
                mini.target = near.getUUID();
            }
        }
    }

    /**
     * The way out is not empty (the owner, 2026-11-21): while the closing comes on behind {@code player}, who carries
     * the node, now and then a small one comes up out of the floor of the way some points ahead of them (its bump
     * swells out of the ground there, as the raid's out of their sleepers), goes for whoever is nearest and bites as in
     * the raid; struck, or got round and left behind, it is buried by the closing once that reaches it. None while
     * they are still in the heart's cave, none near the mouth; more players, more of them ({@link RaidRules#AMBUSH_EVERY}).
     */
    static void ambush(ServerLevel level, Lair lair, Live live, ServerPlayer player, long now) {
        live.minis.removeIf(MiniTremor::isRemoved);
        for (MiniTremor mini : live.minis) {
            // Reached: the closing's front past its point, or its cell of the lair's air shut (not rock it goes through).
            BlockPos c = mini.blockPosition();
            int at = level(lair, live.shape, mini.getX(), mini.getY(), mini.getZ(), 4);
            boolean reached = at != Integer.MIN_VALUE && at != LairShape.HEART && at <= live.front
                    || live.shape.air(c.getX() - lair.x, c.getY() - lair.y, c.getZ() - lair.z)
                    && !level.getBlockState(c).getCollisionShape(level, c).isEmpty();
            if (reached && mini.state() == MiniTremor.UNDER) {
                mini.sinkAway();
                Tremor.LOGGER.info("Lair #{}: the closing buries a small one on the way at point {}", lair.id, at);
            }
        }
        hunt(level, lair, live, now);
        int players = party(level, lair, live).size();
        LairShape shape = live.shape;
        int at = shape.chased(player.getX() - lair.x, player.getY() - lair.y, player.getZ() - lair.z, 6);
        int ahead = at + RaidRules.AMBUSH_AHEAD + level.random.nextInt(RaidRules.AMBUSH_SPREAD + 1);
        if (now < live.ambushAt || live.minis.size() >= RaidRules.ambushMost(players) || at == LairShape.HEART
                || at < shape.foot || ahead >= shape.route.size() - RaidRules.AMBUSH_CLEAR || ahead <= live.front) {
            return;
        }
        // Somewhere across the way there, not on its middle line; where that has no floor, on its middle line.
        double[] p = shape.route.get(ahead), q = shape.route.get(ahead + 1);
        double dx = q[0] - p[0], dz = q[2] - p[2], d = Math.max(1e-3, Math.hypot(dx, dz));
        double side = (level.random.nextDouble() * 2 - 1) * 1.5;
        double x = lair.x + p[0] + 0.5 - dz / d * side, z = lair.z + p[2] + 0.5 + dx / d * side;
        Double y = MiniTremor.floor(level, x, lair.y + Math.round(p[1]), z);
        if (y == null) {
            x = lair.x + p[0] + 0.5;
            z = lair.z + p[2] + 0.5;
            y = MiniTremor.floor(level, x, lair.y + Math.round(p[1]), z);
        }
        ServerPlayer prey = y == null ? null : nearest(level, lair, live, new net.minecraft.world.phys.Vec3(x, y, z));
        MiniTremor mini = prey == null || playerWithin(level, x, y, z, 5) || tremor.TremorSwitch.peaceful(level) ? null
                : LairEntities.MINI_TREMOR.get().create(level);
        if (mini == null) {
            live.ambushAt = now + 10; // no floor there, or someone on it: a little later, further on
            return;
        }
        mini.lair = lair.id;
        mini.wave = Math.max(1, live.wave);
        mini.target = prey.getUUID();
        mini.moveTo(x, y, z);
        level.addFreshEntity(mini);
        live.minis.add(mini);
        level.playSound(null, x, y, z, tremor.sound.TremorSounds.PULL.get(), SoundSource.HOSTILE, 1.0F, 0.75F);
        live.ambushAt = now + RaidRules.ambushEvery(players) + level.random.nextInt(RaidRules.AMBUSH_MORE + 1);
        Tremor.LOGGER.info("Lair #{}: a small one comes up out of the way at {} {} {} (point {}), {} points ahead of {} ({} "
                + "in the lair, the next in {} ticks or so)", lair.id, (int) Math.floor(x), (int) Math.floor(y),
                (int) Math.floor(z), ahead, ahead - at, player.getGameProfile().getName(), players, live.ambushAt - now);
        status(level, "worldlair: AMBUSH");
    }

    /**
     * Out under the open sky: nothing over the player's head and the ground round them no higher than a step or two
     * (not the foot of a shaft open to the sky).
     */
    static boolean open(ServerLevel level, ServerPlayer player) {
        BlockPos eye = BlockPos.containing(player.getEyePosition());
        if (!level.canSeeSky(eye)) {
            return false;
        }
        int low = Integer.MAX_VALUE;
        for (int[] d : new int[][]{{8, 0}, {-8, 0}, {0, 8}, {0, -8}}) {
            low = Math.min(low, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, eye.getX() + d[0], eye.getZ() + d[1]));
        }
        return player.getY() >= low - 3;
    }

    /**
     * The raid, the waves and the grip in turn: a wave lets its small ones out of the sleepers and ends a while after
     * its last; then a crack opens down the finger of the grip nearest the player, and stays until the player has
     * broken that finger away (a small one may mend it meanwhile; mended shut, it opens again once none is at it); then
     * the next wave; the last finger gone, the node falls out. The heart beats faster with each finger gone. Nothing
     * goes on by itself while the player waits but a small one now and then while a crack stands open.
     */
    private static void raid(ServerLevel level, Lair lair, Live live, long now) {
        ServerPlayer player = goesOn(level, lair, live); // the runner, or whoever is left in it takes their part
        if (player == null) {
            failed(level, lair, "nobody is left at its heart"); // before it grows back: with a finger more
            fail(level, lair, live, now, "its player is gone, dead or far");
            return;
        }
        int stage = RaidRules.stage(broken(live));
        heartBeat(level, lair, stage);
        if (stage != live.stage) {
            live.stage = stage;
            live.nextBeat = Math.min(live.nextBeat, now + TrapRules.beatTicks(stage));
            tell(level, lair, live, now);
        }
        if (now >= live.nextBeat) {
            beat(level, lair, live, stage, true);
            live.nextBeat = now + TrapRules.beatTicks(stage);
        }
        live.minis.removeIf(MiniTremor::isRemoved);
        hunt(level, lair, live, now);
        if (live.side < 0 && broken(live) == live.cracks.length) {
            loose(level, lair, live, now); // the last one standing was one fed back, broken again between waves
            return;
        }
        if (live.side < 0) {
            live.trickleAt = now + RaidRules.TRICKLE_EVERY; // the first one between waves that long after the crack opens
            long into = now - live.waveAt;
            if (into >= 0 && live.crowdAt != live.waveAt) {
                // Counted as it begins: more players in the raid, more small ones (RaidRules.crowd).
                live.crowdAt = live.waveAt;
                live.crowd = party(level, lair, live).size();
                Tremor.LOGGER.info("Lair #{}: wave {} of {}: {} small ones ({} in the raid{})", lair.id, live.wave,
                        live.fingers.size(), RaidRules.minis(live.wave, live.crowd, lair.failed),
                        live.crowd == 1 ? "1 player" : live.crowd + " players",
                        lair.failed > 0 ? ", the lair failed " + lair.failed + " time(s) before" : "");
                status(level, "worldlair: WAVE " + live.wave);
            }
            if (RaidRules.release(into, live.wave, live.crowd, lair.failed) >= 0) {
                release(level, lair, live, player, now);
            }
            int f = RaidRules.over(into, live.wave, live.crowd, lair.failed) ? nearestFinger(lair, live, player) : -1;
            if (f >= 0) {
                live.side = f;
                split(level, lair, live, f);
                status(level, "worldlair: CRACK " + live.wave);
            } else if (RaidRules.over(into, live.wave, live.crowd, lair.failed)) {
                // None standing whole: the wave is on a finger fed back, its crack open already.
                for (int g = 0; g < live.cracks.length && live.side < 0; g++) {
                    if (live.cracks[g].open() && !live.cracks[g].gone()) {
                        live.side = g;
                        status(level, "worldlair: CRACK " + live.wave);
                    }
                }
            }
        } else {
            Grip.Crack crack = live.cracks[live.side];
            if (crack.gone()) {
                live.side = -1;
                if (broken(live) == live.cracks.length) {
                    loose(level, lair, live, now);
                    return;
                }
                live.wave++;
                live.waveAt = now + RaidRules.NEXT_TICKS;
            } else if (!crack.open() && now >= live.reopenAt) {
                split(level, lair, live, live.side);
            }
            if (live.side >= 0 && now >= live.trickleAt) {
                if (live.minis.size() < RaidRules.surge(live.crowd)) {
                    MiniTremor mini = release(level, lair, live, player, now);
                    if (mini != null) {
                        mini.mender = false; // it comes for whoever stands idle
                        Tremor.LOGGER.info("Lair #{}: a small one comes out between waves", lair.id);
                    }
                }
                live.trickleAt = now + RaidRules.TRICKLE_EVERY + level.random.nextInt(RaidRules.TRICKLE_MORE + 1);
            }
        }
        mending(level, lair, live, now);
        if (now % 20 == 0 && (live.side >= 0 || now >= live.waveAt)) {
            // Said again every second (a script waiting for it may have started a moment late).
            status(level, (live.side >= 0 ? "worldlair: CRACK " : "worldlair: WAVE ") + live.wave);
        }
    }

    /** How many fingers of the grip are gone. */
    static int broken(Live live) {
        int n = 0;
        for (Grip.Crack crack : live.cracks) {
            n += crack.gone() ? 1 : 0;
        }
        return n;
    }

    /** The heart beats as fast as the raid has come: its look follows. */
    static void heartBeat(ServerLevel level, Lair lair, int stage) {
        BlockPos heart = heart(lair);
        BlockState state = level.getBlockState(heart);
        if (state.is(TremorBlocks.LAIR_HEART.get()) && state.getValue(LairHeartBlock.BEAT) != stage) {
            level.setBlock(heart, state.setValue(LairHeartBlock.BEAT, stage), Block.UPDATE_CLIENTS);
        }
    }

    /**
     * One of the sleepers, in turn, stirs and lets a small one out, which goes for the raid's player (every other one
     * goes to mend the grip once a crack is open).
     */
    private static MiniTremor release(ServerLevel level, Lair lair, Live live, ServerPlayer player, long now) {
        List<SleeperEntity> awake = live.sleepers.stream().filter(s -> !s.isRemoved()).toList();
        if (awake.isEmpty() || live.minis.size() >= RaidRules.maxAlive(live.crowd, lair.failed)) {
            return null;
        }
        SleeperEntity from = awake.get(live.round++ % awake.size());
        from.stir(now);
        ServerPlayer near = nearest(level, lair, live, from.position()); // it goes for whoever of the raid is nearest
        MiniTremor mini = mini(level, lair, live, from, near != null ? near : player, live.wave);
        if (mini != null) {
            mini.mender = live.round % 2 == 0;
        }
        return mini;
    }

    /**
     * A small one out of {@code from}, going for {@code player}: on the floor where it comes down out of its knot (the
     * knot's own place on a floor; under it off a wall or the roof, where it does not come up before it is down).
     */
    static MiniTremor mini(ServerLevel level, Lair lair, Live live, SleeperEntity from, ServerPlayer player, int wave) {
        MiniTremor mini = tremor.TremorSwitch.peaceful(level) ? null : LairEntities.MINI_TREMOR.get().create(level);
        if (mini == null) {
            return null;
        }
        mini.lair = lair.id;
        mini.wave = Math.max(1, wave);
        mini.target = player.getUUID();
        tremor.core.lair.Knot knot = from.index >= 0 ? live.knots[from.index] : null;
        double[] out = {from.getX(), from.getY(), from.getZ()};
        if (knot == null) {
            mini.moveTo(from.getX(), from.getY(), from.getZ());
        } else {
            mini.moveTo(lair.x + knot.lx, lair.y + knot.ly, lair.z + knot.lz);
            mini.rest = knot.lands(); // seen pushing out of the knot and dropping meanwhile
            double[] start = knot.start();
            out = new double[]{lair.x + start[0], lair.y + start[1], lair.z + start[2]};
        }
        level.addFreshEntity(mini);
        live.minis.add(mini);
        level.playSound(null, out[0], out[1], out[2], tremor.sound.TremorSounds.PULL.get(), SoundSource.HOSTILE, 1.0F, 0.75F);
        return mini;
    }

    /**
     * A raid on {@code lair} failed, nobody left at its heart ({@code why}): it grows stronger for its next one (the
     * owner, 2026-11-21: a death in the raid is no free retry): bigger waves ({@link RaidRules#strength}) and a finger
     * more on its grip ({@link RaidRules#moreFingers}), kept with it until its heart is taken.
     */
    static void failed(ServerLevel level, Lair lair, String why) {
        lair.failed++;
        WorldLairData.get(level).setDirty();
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Lair #%d: a raid on it failed (%s): %d time(s) since its heart was "
                        + "last taken; its waves now %.2fx, its grip %d finger(s) more", lair.id, why, lair.failed,
                RaidRules.strength(lair.failed), RaidRules.moreFingers(lair.failed)));
    }

    /**
     * The raid failed ({@code why}): the small ones go back under, the grip and the heart are as they were (nobody of
     * the raid is by to see it grow back), asleep again.
     */
    static void fail(ServerLevel level, Lair lair, Live live, long now, String why) {
        for (MiniTremor mini : live.minis) {
            mini.sinkAway();
        }
        live.minis.clear();
        regrip(level, lair, live);
        heartBeat(level, lair, 0);
        live.phase = Phase.ASLEEP;
        live.runner = null;
        live.wave = 0;
        live.side = -1;
        live.stage = 0;
        live.nextBeat = now + TrapRules.beatTicks(0);
        tell(level, lair, live, now);
        Tremor.LOGGER.info("Lair #{}: the raid fails ({}); it sleeps again", lair.id, why);
        status(level, "worldlair: ASLEEP");
    }

    static void status(ServerLevel level, String text) {
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            tremor.command.ScriptStatus.bar(player, text);
        }
    }

    // ---- the grip on the heart ----

    /** A crack runs a point further down its finger this often as it opens (ticks). */
    static final int CRACK_RUNS = 4;
    /** A crack opens down finger {@code f} of the grip: it runs down from the top ({@link #runCracks}). */
    static void split(ServerLevel level, Lair lair, Live live, int f) {
        live.cracks[f].split();
        int[] top = live.fingers.get(f).points().get(0);
        BlockPos pos = at(lair, top[0], top[1], top[2]);
        level.playSound(null, pos, tremor.sound.TremorSounds.CRACK.get(), SoundSource.HOSTILE, 1.2F, 0.75F);
        Tremor.LOGGER.info("Lair #{}: a crack opens down finger {} of the grip ({} points)", lair.id, f + 1,
                live.cracks[f].points);
    }

    /**
     * Each opening crack runs a point further down now and then, the cell it reaches splitting with crumbs; a lit point
     * nobody has struck for {@link RaidRules#EASE_TICKS} eases back an iron stroke's worth of its cracking.
     */
    static void runCracks(ServerLevel level, Lair lair, Live live, long now) {
        if (live.cracks == null || now % CRACK_RUNS != 0) {
            return;
        }
        for (int f = 0; f < live.cracks.length; f++) {
            Grip.Crack crack = live.cracks[f];
            if (crack.cracked() > 0 && now - live.struckAt[f] >= RaidRules.EASE_TICKS && crack.ease()) {
                live.struckAt[f] = now;
            }
            if (crack.run()) {
                show(level, lair, live, f);
                int i = crack.shown() - 1;
                int[] p = live.fingers.get(f).points().get(i);
                BlockPos pos = at(lair, p[0], p[1], p[2]);
                crumbs(level, pos, looks(crack.look(i)), 5);
                level.playSound(null, pos, tremor.sound.TremorSounds.GRIP_SPLIT.get(), SoundSource.HOSTILE, 0.8F,
                        0.9F + 0.2F * level.random.nextFloat());
            }
        }
    }

    /**
     * The cells of finger {@code f} as its crack has them now. The grip has no blocks (the clients draw it and keep
     * their players off it, told of it with the heart: {@link #tell}); its cells hold only the heart's light through
     * the crack ({@link Grip#light}: a light block of the game's where a point waits or is the one to strike). An old
     * lair's grip blocks go. Nothing else in the cells is touched (a player's block, the node's own light).
     */
    static void show(ServerLevel level, Lair lair, Live live, int f) {
        List<int[]> cells = live.fingers.get(f).cells();
        int points = live.fingers.get(f).points().size();
        for (int i = 0; i < cells.size(); i++) {
            int[] c = cells.get(i);
            BlockPos pos = at(lair, c[0], c[1], c[2]);
            BlockState here = level.getBlockState(pos);
            int light = i < points ? Grip.light(live.cracks[f].look(i)) : 0;
            BlockState want = light > 0 ? Blocks.LIGHT.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.LightBlock.LEVEL, light) : Blocks.CAVE_AIR.defaultBlockState();
            boolean ours = here.isAir() || here.is(TremorBlocks.LAIR_GRIP.get())
                    || here.is(Blocks.LIGHT) && here.getValue(net.minecraft.world.level.block.LightBlock.LEVEL) <= GRIP_LIGHT;
            if (ours && here != want && !(light == 0 && here.isAir())) {
                level.setBlock(pos, want, Block.UPDATE_CLIENTS);
            }
        }
    }

    /** The brightest light the crack puts in a cell of the grip ({@link Grip#light}); the node's own is more. */
    static final int GRIP_LIGHT = 6;

    /** The grip's own look {@code look} (its model, its crumbs and its wet break: there is no block of it in the world). */
    static BlockState looks(int look) {
        return TremorBlocks.LAIR_GRIP.get().defaultBlockState().setValue(LairGripBlock.CRACK, look);
    }

    /**
     * {@code player} strikes at the grip's cell {@code pos}: the lit point of an open crack cracks further under an iron
     * pickaxe or a better one (the game's own hit of its flesh and crumbs of it; the clients lay the game's cracking on
     * it) and cracked through ({@link #strokes}) bursts (its crumbs, its wet crunch) and the next lights below it; the
     * bottom one burst, the finger breaks away. A weaker pickaxe glances off it (a dull knock, a puff of dust, nothing
     * cracked); anything else, or with anything but a pickaxe, does nothing. Whether {@code pos} was a lit point.
     */
    static boolean strike(ServerLevel level, BlockPos pos, ServerPlayer player) {
        for (Live live : LIVE.getOrDefault(level.dimension(), Map.of()).values()) {
            Lair lair = live.cracks == null ? null : lair(level, live.id);
            for (int f = 0; lair != null && f < live.cracks.length; f++) {
                Grip.Crack crack = live.cracks[f];
                int[] p = crack.ready() ? live.fingers.get(f).points().get(crack.burst()) : null;
                if (p == null || !at(lair, p[0], p[1], p[2]).equals(pos)) {
                    continue;
                }
                int strokes = strokes(player.getMainHandItem());
                if (strokes < 0) {
                    Tremor.LOGGER.info("Lair #{}: {} strikes the lit point of finger {} with {}: only a pickaxe bursts it",
                            lair.id, player.getGameProfile().getName(), f + 1,
                            net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()));
                    return true;
                }
                int was = crack.burst();
                int[] h = live.shape.heartAt;
                double[] at = live.fingers.get(f).side(live.fingers.get(f).pointT(was), new int[]{lair.x + h[0],
                        lair.y + h[1], lair.z + h[2]}, 0);
                if (strokes == 0) {
                    // Glances off: a dull knock, a puff of dust off it, not a crack.
                    level.playSound(null, at[0], at[1], at[2], net.minecraft.sounds.SoundEvents.SHIELD_BLOCK,
                            SoundSource.HOSTILE, 0.8F, 0.5F + 0.1F * level.random.nextFloat());
                    level.sendParticles(tremor.particle.TremorParticles.DUST_PLUME.get(), at[0], at[1], at[2], 5, 0.06,
                            0.06, 0.06, 0.02);
                    Tremor.LOGGER.info("Lair #{}: {} strikes point {} of {} of finger {} with {}: it glances off (iron at "
                                    + "least cracks it)", lair.id, player.getGameProfile().getName(), was + 1, crack.points,
                            f + 1, net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()));
                    return true;
                }
                boolean gone = crack.strike(strokes);
                live.struckAt[f] = level.getGameTime();
                BlockState lit = looks(Grip.LIT);
                if (crack.burst() == was && !gone) {
                    // Cracked further: struck flesh heard as a block being mined is, its crumbs off where it was hit.
                    level.playSound(null, at[0], at[1], at[2], lit.getSoundType().getHitSound(), SoundSource.HOSTILE,
                            0.9F, 0.7F + 0.05F * crack.cracked());
                    level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                            net.minecraft.core.particles.ParticleTypes.BLOCK, lit), at[0], at[1], at[2], 6, 0.08, 0.08, 0.08, 0.05);
                    Tremor.LOGGER.info("Lair #{}: {} strikes point {} of {} of finger {}: cracked {} of {}", lair.id,
                            player.getGameProfile().getName(), was + 1, crack.points, f + 1, crack.cracked(),
                            RaidRules.CRACKED);
                    return true;
                }
                // Its own crumbs and its wet break, where it is drawn.
                level.playSound(null, at[0], at[1], at[2], lit.getSoundType().getBreakSound(), SoundSource.HOSTILE, 1.0F,
                        0.8F);
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, lit), at[0], at[1], at[2], 18, 0.15, 0.15, 0.15, 0.08);
                level.playSound(null, pos, tremor.sound.TremorSounds.GRIP_BURST.get(), SoundSource.HOSTILE, 1.0F,
                        0.9F + 0.2F * level.random.nextFloat());
                Tremor.LOGGER.info("Lair #{}: {} strikes point {} of {} of finger {} open", lair.id,
                        player.getGameProfile().getName(), crack.burst(), crack.points, f + 1);
                if (gone) {
                    show(level, lair, live, f); // burst, then it tears off: never with its point still lit
                    tear(level, lair, live, f, level.getGameTime());
                } else {
                    show(level, lair, live, f);
                    int[] next = live.fingers.get(f).points().get(crack.burst());
                    level.playSound(null, at(lair, next[0], next[1], next[2]),
                            tremor.sound.TremorSounds.GRIP_SPLIT.get(), SoundSource.HOSTILE, 0.6F, 1.2F);
                }
                return true;
            }
        }
        return false;
    }

    /**
     * The strokes a lit point takes to burst under {@code held} (the owner, 2026-11-21: iron at least): an iron pickaxe
     * {@link RaidRules#HITS}, a diamond or netherite one {@link RaidRules#HITS_HARD} (told by the game's own rule of what
     * each mines rightly: diamond ore wants iron, obsidian diamond, so another mod's pickaxes go by their make too); 0, a
     * weaker pickaxe (wood, stone, gold): it glances off; -1, no pickaxe.
     */
    static int strokes(net.minecraft.world.item.ItemStack held) {
        if (!held.is(net.minecraft.tags.ItemTags.PICKAXES)) {
            return -1;
        }
        return held.isCorrectToolForDrops(Blocks.OBSIDIAN.defaultBlockState()) ? RaidRules.HITS_HARD
                : held.isCorrectToolForDrops(Blocks.DIAMOND_ORE.defaultBlockState()) ? RaidRules.HITS : 0;
    }

    /**
     * Finger {@code f} breaks away (the clients draw its end, dying into stone where it stands: {@code LairGrip}; the
     * stone claw kept with the lair, {@link Lair#gone}), torn flesh and grinding rock heard, crumbs of it where it
     * stood.
     */
    static void tear(ServerLevel level, Lair lair, Live live, int f, long now) {
        Grip.Finger finger = live.fingers.get(f);
        live.lastGone = f;
        for (int[] c : finger.cells()) {
            crumbs(level, at(lair, c[0], c[1], c[2]), looks(Grip.BURST), 4);
        }
        lair.gone |= 1 << f;
        WorldLairData.get(level).setDirty();
        show(level, lair, live, f);
        int[] last = finger.points().get(finger.points().size() - 1);
        BlockPos foot = at(lair, last[0], last[1], last[2]);
        level.playSound(null, foot, tremor.sound.TremorSounds.GRIP_TEAR.get(), SoundSource.HOSTILE, 1.6F, 0.8F);
        level.playSound(null, foot, tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 1.0F, 0.7F);
        Tremor.LOGGER.info("Lair #{}: finger {} of the grip breaks away from the heart", lair.id, f + 1);
        // The escape's hint opens before the node falls out.
        party(level, lair, live).forEach(p -> tremor.advancement.TremorTriggers.fire(
                tremor.advancement.TremorTriggers.TENTACLE, p));
    }

    /**
     * Stone claw {@code f} of a spent lair crumbles ({@code why}: struck with a pickaxe, or the floor dug from under it):
     * nothing of a dead lair is past breaking, nor left hanging. The clients draw its lumps falling, into the hole under
     * it if there is one, and breaking apart as stone does ({@code LairGrip}); some of its stone drops; its own stone's
     * break heard. Kept with the lair.
     */
    static void crumble(ServerLevel level, Lair lair, Live live, int f, String why) {
        if ((lair.crumbled >> f & 1) != 0 || !live.cracks[f].gone()) {
            return;
        }
        lair.crumbled |= 1 << f;
        WorldLairData.get(level).setDirty();
        Grip.Finger finger = live.fingers.get(f);
        int[] low = finger.points().get(finger.points().size() - 1), mid = finger.points().get(finger.points().size() / 2);
        BlockPos foot = at(lair, low[0], low[1], low[2]);
        // Its look, as the clients draw it: the oil's black stone, dried (the owner, 2026-11-28: «вернуть щупальцам
        // промасленным вид»); its break heard, its crumbs dropped (cobbled deepslate).
        BlockState stone = TremorBlocks.OILED_STONE.get().defaultBlockState();
        level.playSound(null, foot, stone.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.0F, 0.7F);
        for (BlockPos at : List.of(foot, at(lair, mid[0], mid[1], mid[2]))) {
            Block.dropResources(stone, level, at);
        }
        Tremor.LOGGER.info("Lair #{}: the stone claw of finger {} crumbles ({})", lair.id, f + 1, why);
    }

    /** A spent lair's stone claws whose floor is gone from under their foot or a root crumble into the hole. */
    static void undermined(ServerLevel level, Lair lair, Live live) {
        for (int f = 0; f < live.fingers.size(); f++) {
            if ((lair.crumbled >> f & 1) != 0 || !live.cracks[f].gone()) {
                continue;
            }
            Grip.Finger finger = live.fingers.get(f);
            List<int[]> standing = new ArrayList<>(finger.roots());
            standing.add(finger.points().get(finger.points().size() - 1));
            for (int[] c : standing) {
                BlockPos under = at(lair, c[0], c[1] - 1, c[2]);
                if (level.isLoaded(under) && level.getBlockState(under).getCollisionShape(level, under).isEmpty()) {
                    crumble(level, lair, live, f, "the floor under it is gone at " + under.toShortString());
                    break;
                }
            }
        }
    }

    /** Crumbs of {@code state} burst off the block at {@code pos}. */
    static void crumbs(ServerLevel level, BlockPos pos, BlockState state, int n) {
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, state),
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, n, 0.35, 0.35, 0.35, 0.05);
    }

    // ---- the node and the way out ----

    /**
     * The closing's full pace along the way out (points a tick: 4.6 blocks a second; the owner, 2026-11-27: at least a
     * walk's, a little above, so a player runs as fast as they can), slower up the descent where the runner climbs. On
     * the test bed a walk along the way made 3.1 to 3.4 points a second and is taken in about 15 s; a sprint that jumps
     * its steps made 5 to 5.3 and keeps ahead of it; one that bumps into every step (4.2) is taken too. How it sets
     * out, gathers speed, surges and keeps behind its runner is {@link tremor.core.lair.Closing}'s.
     */
    static final double CLOSE_SPEED = 0.23, CLIMB_SPEED = 0.19;
    /** No more cells than this close in a tick (in a cave the closing slows to what that allows). */
    static final int CLOSE_CELLS = 28;
    /**
     * A closing cell is shown sliding shut only where a player would see it come: within SLIDE_NEAR blocks of one's eyes
     * whatever way they look, or before them (within the cone of this cosine round where they look, the screen and some
     * to turn in) no farther than SLIDE_SEEN (a display is drawn no farther: its view range at the default entity
     * distance). Elsewhere it is simply there, and never takes a display from one in sight (the owner, 2026-11-27: some
     * blocks right by him came too suddenly; past SLIDES_MOST they were laid outright wherever they were).
     */
    static final double SLIDE_SEEN = 64, SLIDE_NEAR = 6, SLIDE_VIEW = Math.cos(Math.toRadians(70));
    /**
     * A block closing the tunnel begins to slide in out of the wall within SLIDE_SPREAD ticks of its cell's turn, and
     * slides over SLIDE_LEAST ticks and up to SLIDE_MORE more: each cell its own, patches of the wall out of step (never
     * a whole stretch shut in a blink). The closing's front and its catching do not wait for them.
     */
    static final int SLIDE_SPREAD = 12, SLIDE_LEAST = 10, SLIDE_MORE = 10;
    /**
     * No more closing blocks than this slide at once (their displays are entities the clients draw); past it a cell far
     * off in sight is simply laid, one within SLIDE_NEAR of a player still slides. The heart's cave squeezing in brings
     * the most.
     */
    static final int SLIDES_MOST = 320;
    /** Its display stays this long over the block laid under it: a client draws the block once its section is built. */
    static final int SLIDE_HOLD = 6;
    /** A sleeper the closing has reached sinks into the ground over this long, and is gone (ticks). */
    static final int COVERED_TICKS = 110;
    /** The sleepers clench this long after the node is taken (their stir), then sink back into the ground (ticks). */
    static final int CLENCH_TICKS = 16;
    /** The node lying lights the cave this much (a light block where it is), flashing brighter as it drops out. */
    static final int GLOW = 13, FLASH = 15, FLASH_TICKS = 6;
    /** What marks the node a lair let go: the lair's id, in the item's custom data. */
    static final String NODE_TAG = "tremor_lair";

    /** Who a lair is putting into the trial this moment ({@link #taking}). */
    private static final Set<UUID> TAKING = new HashSet<>();

    /**
     * Whether a lair in the world is putting {@code player} into the trial now: no pool of the old kind stays where
     * it took them ({@code Lairs.taken}); the lair is the place.
     */
    public static boolean taking(ServerPlayer player) {
        return TAKING.contains(player.getUUID());
    }

    /**
     * Who a lair put into the trial, and who won theirs and is owed its node once home: kept with the world, in the
     * overworld's lair data ({@link WorldLairData#caught}, {@link WorldLairData#owed}).
     */
    private static WorldLairData trialData(net.minecraft.server.MinecraftServer server) {
        return WorldLairData.get(server.overworld());
    }

    /**
     * A block sliding in to close the tunnel: its display joins at {@code at} in its place in the wall ({@code start}:
     * its offset, size, turning axis and angle) and slides in over {@code ticks}.
     */
    private record Slide(ServerLevel level, BlockPos pos, BlockState state, Display.BlockDisplay shown, long at,
                         int ticks, float[] start) {
    }

    private static final List<Slide> SLIDES = new ArrayList<>();

    /**
     * The last finger gone, the heart lets go: its clump bursts apart (drawn by the clients), its stalk stays lit (the
     * wound's own light), and the node drops out of it toward where the last finger stood, onto the floor at the
     * socket's foot, flashing as it comes and lit where it lies; the small ones go down. Nothing flies off. It lies
     * there to be taken by hand, and nothing happens until it is.
     */
    static void loose(ServerLevel level, Lair lair, Live live, long now) {
        for (MiniTremor mini : live.minis) {
            mini.sinkAway();
        }
        live.minis.clear();
        for (int[] s : live.shape.socket.subList(0, 2)) {
            BlockPos pos = at(lair, s[0], s[1], s[2]);
            if (level.getBlockState(pos).is(TremorBlocks.LAIR_VEIN.get())) {
                level.setBlock(pos, level.getBlockState(pos).setValue(LairVeinBlock.PULSE, LairVeinBlock.TORN),
                        Block.UPDATE_CLIENTS);
            }
        }
        BlockPos heart = heart(lair);
        crumble(level, heart);
        int[] out = live.fingers.get(Math.max(0, live.lastGone)).out();
        ItemEntity node = new ItemEntity(level, heart.getX() + 0.5, heart.getY() + 0.35, heart.getZ() + 0.5, node(lair));
        node.setDeltaMovement(out[0] * 0.07, 0.12, out[1] * 0.07); // out through the gap the last finger left
        node.setPickUpDelay(20);
        node.setUnlimitedLifetime();
        level.addFreshEntity(node);
        live.node = node;
        level.playSound(null, heart, tremor.sound.TremorSounds.THUMP.get(), SoundSource.HOSTILE, 2.6F, 0.45F);
        level.playSound(null, heart, tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 1.2F, 0.7F);
        live.phase = Phase.LOOSE;
        live.looseAt = now;
        live.side = -1;
        tell(level, lair, live, now);
        Tremor.LOGGER.info("Lair #{}: the last finger is gone; the heart lets go and the node falls out at the socket's "
                + "foot", lair.id);
        status(level, "worldlair: LOOSE");
    }

    /** The node lying, the cave's one light by it: a light block of ours where it is, bright as it drops out. */
    static void glow(ServerLevel level, Live live, long now) {
        BlockPos at = live.node == null || !live.node.isAlive() ? null : live.node.blockPosition();
        if (at != null && !at.equals(live.glow)) {
            unglow(level, live);
            if (level.getBlockState(at).isAir()) {
                live.glow = at;
            }
        }
        if (live.glow != null) {
            int light = at == null ? 0 : now - live.looseAt < FLASH_TICKS ? FLASH : GLOW;
            BlockState state = light == 0 ? Blocks.CAVE_AIR.defaultBlockState()
                    : Blocks.LIGHT.defaultBlockState().setValue(net.minecraft.world.level.block.LightBlock.LEVEL, light);
            if (level.getBlockState(live.glow) != state) {
                level.setBlock(live.glow, state, Block.UPDATE_CLIENTS);
            }
            if (light == 0) {
                live.glow = null;
            }
        }
    }

    /** The node's light is gone from where it lay (taken, or the lair given up). */
    static void unglow(ServerLevel level, Live live) {
        if (live.glow != null && level.getBlockState(live.glow).is(Blocks.LIGHT)) {
            level.setBlock(live.glow, Blocks.CAVE_AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        live.glow = null;
    }

    /**
     * The node is taken: the lair's body flinches at its wound. Its sleepers clench and sink back into the floor and
     * walls, a pulse flashes out of the socket along every strand and the cave's walls and roof heave once (the
     * clients, told the front from now on), deep rock is heard; and the closing sets out from the heart's cave a little
     * later ({@link tremor.core.lair.Closing#SET_OUT}), slow at first.
     */
    static void escape(ServerLevel level, Lair lair, Live live, ServerPlayer player, long now) {
        live.phase = Phase.ESCAPE;
        live.escapeAt = now;
        long begun = System.nanoTime();
        flood(lair, live); // its order worked out over the next ticks, before it sets out (finale)
        floodOn(level, lair, live);
        live.worst = System.nanoTime() - begun; // its flood's first part, at the take
        live.most = 0;
        java.util.Arrays.fill(live.laid, 0);
        live.carrierOut = live.carrierTaken = live.back = false;
        live.front = live.shape.foot - tremor.core.lair.Closing.RUN_UP;
        unglow(level, live);
        List<SleeperEntity> all = new ArrayList<>(live.sleepers);
        all.addAll(live.sentries.values());
        for (SleeperEntity s : all) {
            s.stir(now);
            s.sunkAt = now + CLENCH_TICKS;
        }
        BlockPos heart = heart(lair);
        level.playSound(null, heart, tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 3.0F, 0.5F);
        level.playSound(null, heart, tremor.sound.TremorSounds.CRACK.get(), SoundSource.HOSTILE, 2.0F, 0.55F);
        level.playSound(null, heart, tremor.sound.TremorSounds.THUMP.get(), SoundSource.HOSTILE, 2.2F, 0.4F);
        tell(level, lair, live, now);
        Tremor.LOGGER.info("Lair #{}: {} takes the node; the lair flinches (its {} sleepers clench and sink), its closing "
                + "sets out in {} s", lair.id, player.getGameProfile().getName(), all.size(),
                tremor.core.lair.Closing.SET_OUT / 20.0);
        tremor.advancement.TremorTriggers.fire(tremor.advancement.TremorTriggers.ESCAPE, player);
        status(level, "worldlair: ESCAPE");
    }

    /** The sleepers clenched at the node's taking sink back into the ground (their bumps go down), and are gone. */
    static void sinking(Live live, long now) {
        java.util.function.Predicate<SleeperEntity> sunk = s -> {
            if (s.sunkAt >= 0 && now >= s.sunkAt && s.mass() > 0) {
                s.setMass(0);
            }
            if (s.sunkAt >= 0 && now - s.sunkAt >= COVERED_TICKS) {
                s.discard();
            }
            return s.isRemoved();
        };
        live.sleepers.removeIf(sunk);
        live.sentries.values().removeIf(sunk);
    }

    /**
     * Who of the small ones goes to mend the open crack, and where: up out of the finger's own foot (where no player can
     * stand), to climb onto it and cling at the point it mends (the lowest the crack has, the lowest burst one when the
     * waiting ones are gone, the lit top one last): one small one at a time (the owner: never a heap of them on one
     * crack), of the menders (every other one let out): the one at it, else the one already on its way, else the one
     * nearest the finger's foot; the others go for the player. While one is at it, a crack it shut stays shut.
     */
    static void mending(ServerLevel level, Lair lair, Live live, long now) {
        int[] h = live.shape.heartAt;
        int[] heart = {lair.x + h[0], lair.y + h[1], lair.z + h[2]};
        boolean nobody = nobodyAtGrip(level, lair, live);
        java.util.Set<MiniTremor> busy = new java.util.HashSet<>();
        for (int f = 0; f < live.fingers.size(); f++) {
            Grip.Crack crack = live.cracks[f];
            boolean feed = crack.gone() && nobody;
            if (!feed && (crack.gone() || !crack.open())) {
                continue;
            }
            Grip.Finger finger = live.fingers.get(f);
            int[] low = finger.points().get(crack.points - 1);
            int k = crack.shown() > crack.burst() + 1 ? crack.shown() - 1 : Math.max(0, crack.burst() - 1);
            double t = feed ? 0.45 : finger.pointT(k); // feeding, it clings to the stone claw's middle
            double[] side = finger.side(t, heart, 0.5), on = finger.at(t, heart);
            BlockPos foot = at(lair, low[0], low[1], low[2]);
            int side_ = f;
            MiniTremor one = live.minis.stream().filter(m -> m.mender && m.mendFor == side_ && !busy.contains(m))
                    .findFirst().orElse(live.minis.stream().filter(m -> m.mender && m.mendFor < 0 && !busy.contains(m))
                            .min(java.util.Comparator.comparingDouble(m -> m.distanceToSqr(foot.getX() + 0.5, foot.getY(),
                                    foot.getZ() + 0.5))).orElse(null));
            if (one == null) {
                continue;
            }
            busy.add(one);
            one.mendFor = f;
            one.feeds = feed;
            one.mendAt = foot;
            one.latch = new net.minecraft.world.phys.Vec3(side[0], side[1] - 0.3, side[2]);
            one.face = new net.minecraft.world.phys.Vec3(on[0], on[1], on[2]);
            if (one.state() == MiniTremor.MEND && f == live.side && !crack.open()) {
                live.reopenAt = now + RaidRules.REOPEN_TICKS; // while one is at it, a crack it shut stays shut
            }
        }
        for (MiniTremor mini : live.minis) {
            if (!busy.contains(mini)) {
                mini.mendFor = -1;
                mini.feeds = false;
                mini.mendAt = null;
                mini.latch = null;
                mini.face = null;
            }
        }
    }

    /** Whether no player is at the grip: none of them near the heart across, on its cave's floor. */
    static boolean nobodyAtGrip(ServerLevel level, Lair lair, Live live) {
        int[] h = live.shape.heartAt;
        double floor = lair.y + live.shape.heart.y;
        for (ServerPlayer p : level.players()) {
            if (!p.isSpectator() && p.isAlive() && Math.hypot(p.getX() - lair.x - h[0] - 0.5, p.getZ() - lair.z - h[2] - 0.5)
                    <= RaidRules.AWAY && p.getY() - floor <= RaidRules.SURFACE_HEIGHT && p.getY() > floor - 2) {
                return false;
            }
        }
        return true;
    }

    /**
     * A small one has fed finger {@code mini.mendFor}, broken away, back (nobody came to the grip meanwhile): it stands
     * again at its last stage, one point from broken (its points burst but the bottom one, lit), its stone gone back
     * to flesh on the clients; heard, the flesh knitting low and the heart's thump. Left alone it is mended on.
     */
    static void fed(ServerLevel level, MiniTremor mini) {
        Live live = LIVE.getOrDefault(level.dimension(), Map.of()).get(mini.lair);
        Lair lair = live == null ? null : lair(level, live.id);
        int f = mini.mendFor;
        if (lair == null || live.phase != Phase.RAID || f < 0 || !nobodyAtGrip(level, lair, live)
                || !live.cracks[f].revive()) {
            return;
        }
        Grip.Finger finger = live.fingers.get(f);
        lair.gone &= ~(1 << f);
        WorldLairData.get(level).setDirty();
        show(level, lair, live, f);
        int[] low = finger.points().get(finger.points().size() - 1);
        BlockPos foot = at(lair, low[0], low[1], low[2]);
        level.playSound(null, foot, tremor.sound.TremorSounds.GRIP_MEND.get(), SoundSource.HOSTILE, 1.8F, 0.7F);
        level.playSound(null, heart(lair), tremor.sound.TremorSounds.THUMP.get(), SoundSource.HOSTILE, 1.2F, 0.6F);
        Tremor.LOGGER.info("Lair #{}: a small one feeds finger {} of the grip back: it stands again, one point from broken",
                lair.id, f + 1);
        status(level, "worldlair: FED " + (f + 1));
        gains(level, lair, live);
    }

    /**
     * A small one has mended at the grip: the open crack goes back a step, seen and heard: its lowest burst point
     * swells shut and is the lit one again (the one lit under it goes back to waiting), or, none burst, the whole
     * crack swells shut from its foot up.
     */
    static void mended(ServerLevel level, MiniTremor mini) {
        Live live = LIVE.getOrDefault(level.dimension(), Map.of()).get(mini.lair);
        Lair lair = live == null ? null : lair(level, live.id);
        if (lair == null || live.phase != Phase.RAID || mini.mendFor < 0) {
            return;
        }
        int f = mini.mendFor;
        Grip.Crack crack = live.cracks[f];
        if (!crack.mend()) {
            return;
        }
        long now = level.getGameTime();
        List<int[]> points = live.fingers.get(f).points();
        show(level, lair, live, f); // the clients have drawn the small one closing it: now it is so
        if (!crack.open() && f == live.side) {
            live.reopenAt = now + RaidRules.REOPEN_TICKS;
        }
        int[] foot = points.get(points.size() - 1);
        level.playSound(null, at(lair, foot[0], foot[1], foot[2]), tremor.sound.TremorSounds.GRIP_MEND.get(),
                SoundSource.HOSTILE, 1.4F, 0.9F + 0.2F * level.random.nextFloat());
        Tremor.LOGGER.info("Lair #{}: a small one mends finger {} of the grip: {}", lair.id, f + 1, crack.open()
                ? "its crack down to point " + crack.shown() + " of " + crack.points + ", " + crack.burst() + " burst"
                : "its crack swells shut");
        gains(level, lair, live);
    }

    /**
     * A small one has mended a point of the grip back, or fed a finger back: the heart gains strength (the owner,
     * 2026-11-21). It beats at once, out of turn and harder than the rest (deeper and louder, more of its oil thrown
     * up), and more small ones come out of its sleepers for it, as a wave's do (one alone, more with more players by
     * the waves' rule: {@link RaidRules#surge}), no more about than a wave may have. The wave is not undone; the
     * menders keep their pace.
     */
    static void gains(ServerLevel level, Lair lair, Live live) {
        long now = level.getGameTime();
        BlockPos heart = heart(lair);
        live.nextBeat = now; // the raid beats it this tick (its thump, the socket's pulse); the clients beat it with it
        tell(level, lair, live, now);
        level.playSound(null, heart, tremor.sound.TremorSounds.THUMP.get(), SoundSource.HOSTILE, 3.0F, 0.42F);
        level.playSound(null, heart, tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 1.6F, 0.55F);
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, TremorBlocks.OILED_STONE.get().defaultBlockState()),
                heart.getX() + 0.5, heart.getY() + 0.05, heart.getZ() + 0.5, 18, 1.2, 0.05, 1.2, 0.08);
        List<ServerPlayer> party = party(level, lair, live);
        ServerPlayer near = nearest(level, lair, live, net.minecraft.world.phys.Vec3.atCenterOf(heart));
        int was = live.minis.size();
        for (int i = 0; near != null && i < RaidRules.surge(party.size()); i++) {
            release(level, lair, live, near, now);
        }
        Tremor.LOGGER.info("Lair #{}: the heart gains strength from it: a harder beat, {} more small one(s) out ({} in "
                + "the raid)", lair.id, live.minis.size() - was, party.size());
        status(level, "worldlair: STRONGER");
    }

    /** The grip whole again, every finger standing with no crack (a raid begun, or one that failed); its cracks forgotten. */
    static void regrip(ServerLevel level, Lair lair, Live live) {
        live.shape(live.shape, lair.seed, RaidRules.moreFingers(lair.failed));
        live.side = -1;
        lair.gone = 0;
        lair.crumbled = 0;
        WorldLairData.get(level).setDirty();
        for (int f = 0; f < live.fingers.size(); f++) {
            show(level, lair, live, f);
        }
    }

    /**
     * The grip of a lair come near as it was kept ({@link Lair#gone}: its stone claws); a lair kept before its grip had
     * no blocks reads it once off them, loading their chunk (a finger with none of its blocks standing was broken away,
     * as its client drew it), and its blocks go ({@link #show}, once the heart's chunk is in).
     */
    static void kept(ServerLevel level, Lair lair, Live live) {
        if (!lair.gripRead) {
            for (int f = 0; f < live.fingers.size(); f++) {
                boolean standing = false;
                for (int[] p : live.fingers.get(f).points()) {
                    standing |= level.getBlockState(at(lair, p[0], p[1], p[2])).is(TremorBlocks.LAIR_GRIP.get());
                }
                lair.gone |= standing ? 0 : 1 << f;
            }
            lair.gripRead = true;
            WorldLairData.get(level).setDirty();
            Tremor.LOGGER.info("Lair #{}: its grip read off its old blocks: fingers broken away {}", lair.id,
                    Integer.toBinaryString(lair.gone));
        }
        for (int f = 0; f < live.cracks.length; f++) {
            if ((lair.gone >> f & 1) != 0) {
                live.cracks[f].lost();
            }
        }
    }

    /** A block breaks apart where it stands, as a block a player breaks (its crumbs and its sound), and is gone. */
    static void crumble(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.isAir()) {
            level.levelEvent(2001, pos, Block.getId(state));
            level.setBlock(pos, Blocks.CAVE_AIR.defaultBlockState(), FLAGS);
        }
    }

    /** The node a lair lets go: an empty trap node, marked as the lair's. */
    static ItemStack node(Lair lair) {
        ItemStack stack = tremor.block.NodeBlock.item(0);
        stack.getOrCreateTag().putInt(NODE_TAG, lair.id);
        return stack;
    }

    static boolean isNode(ItemStack stack, int id) {
        CompoundTag data = stack.getTag();
        return stack.is(TremorBlocks.NODE_ITEM.get()) && data != null && data.getInt(NODE_TAG) == id;
    }

    /** Whether {@code player} carries the node of lair {@code id}. */
    static boolean holds(ServerPlayer player, int id) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            if (isNode(player.getInventory().getItem(i), id)) {
                return true;
            }
        }
        return isNode(player.containerMenu.getCarried(), id);
    }

    /** The node of lair {@code id} out of {@code player}'s hands (or their ender chest), back into the ground; whether they had it. */
    static boolean takeNode(ServerPlayer player, int id) {
        for (net.minecraft.world.Container held : List.of(player.getInventory(), player.getEnderChestInventory())) {
            for (int i = 0; i < held.getContainerSize(); i++) {
                ItemStack stack = held.getItem(i);
                if (isNode(stack, id)) {
                    stack.shrink(1);
                    held.setChanged();
                    return true;
                }
            }
        }
        if (isNode(player.containerMenu.getCarried(), id)) {
            player.containerMenu.getCarried().shrink(1);
            return true;
        }
        return false;
    }

    /**
     * The node is the creature's until it is carried out: every node of lair {@code id} {@code player} has goes into
     * the belly, from their ender chest and, unless {@code carried} (they are out with it in hand), from their hands;
     * how many.
     */
    static int swallowNodes(ServerLevel level, ServerPlayer player, int id, boolean carried) {
        int n = 0;
        for (net.minecraft.world.Container held : carried ? List.of(player.getEnderChestInventory())
                : List.of(player.getInventory(), player.getEnderChestInventory())) {
            for (int i = 0; i < held.getContainerSize(); i++) {
                ItemStack stack = held.getItem(i);
                if (isNode(stack, id)) {
                    tremor.entity.Belly.keep(level, stack.copy(), null);
                    n += stack.getCount();
                    held.setItem(i, ItemStack.EMPTY);
                }
            }
        }
        if (!carried && isNode(player.containerMenu.getCarried(), id)) {
            tremor.entity.Belly.keep(level, player.containerMenu.getCarried().copy(), null);
            n += player.containerMenu.getCarried().getCount();
            player.containerMenu.setCarried(ItemStack.EMPTY);
        }
        return n;
    }

    /** The lair's reach: its box and {@code margin} round it, up to {@code up} over its mouth. */
    static net.minecraft.world.phys.AABB reach(Lair lair, LairShape shape, double margin, double up) {
        return new net.minecraft.world.phys.AABB(lair.x + shape.min[0] - margin, lair.y + shape.min[1] - margin,
                lair.z + shape.min[2] - margin, lair.x + shape.max[0] + 1 + margin, lair.y + up,
                lair.z + shape.max[2] + 1 + margin);
    }

    /** The nodes of {@code lair} lying anywhere in its reach (left, thrown, dropped by the dead) go into the belly; how many. */
    static int sweepNodes(ServerLevel level, Lair lair, LairShape shape) {
        int n = 0;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, reach(lair, shape, 16, 48),
                e -> isNode(e.getItem(), lair.id))) {
            tremor.entity.Belly.keep(level, item.getItem().copy(), null);
            n += item.getItem().getCount();
            item.discard();
        }
        return n;
    }

    /** The lair whose heart is torn off with {@code player} its runner, and its level in {@code where[0]}; or null. */
    private static Live heldBy(ServerLevel[] where, ServerPlayer player) {
        for (ServerLevel level : player.server.getAllLevels()) {
            for (Live live : LIVE.getOrDefault(level.dimension(), Map.of()).values()) {
                if ((live.phase == Phase.LOOSE || live.phase == Phase.ESCAPE) && player.getUUID().equals(live.runner)
                        && lair(level, live.id) != null) {
                    where[0] = level;
                    return live;
                }
            }
        }
        return null;
    }

    /**
     * A runner who logs out with the heart torn off: the node stays the creature's (this comes before the player is
     * saved), and the run is over there and then (a server stopping with them is a logout too).
     */
    private static void onLoggedOut(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ServerLevel[] level = new ServerLevel[1];
            Live live = heldBy(level, player);
            if (live != null) {
                Lair lair = lair(level[0], live.id);
                int kept = swallowNodes(level[0], player, lair.id, false);
                live.back |= kept > 0;
                Tremor.LOGGER.info("Lair #{}: {} logs out with its heart torn off: {} node(s) go into the belly", lair.id,
                        player.getGameProfile().getName(), kept);
                over(level[0], lair, live, level[0].getGameTime(), "its player logged out", false);
            }
        }
    }

    /**
     * A runner who dies in the lair with its heart torn off, or anyone who dies in it while its raid is on (the owner,
     * 2026-11-21: a death in the raid is no free retry): all they carried is swallowed whole, into the belly (as their
     * things), nothing left lying for a run back. With keepInventory nothing is dropped, so nothing is taken.
     */
    private static void onDrops(net.minecraftforge.event.entity.living.LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getDrops().isEmpty()) {
            return;
        }
        ServerLevel[] level = new ServerLevel[1];
        Live live = heldBy(level, player);
        if (live == null) {
            // The raid they died in: of two raids on at once, the first found was taken, and a death in the other's
            // lair kept its things.
            level[0] = player.serverLevel();
            live = LIVE.getOrDefault(level[0].dimension(), Map.of()).values().stream().filter(l -> {
                Lair at = l.phase == Phase.RAID ? lair(level[0], l.id) : null;
                return at != null && reach(at, shape(at), 16, 8).contains(player.getX(), player.getY(), player.getZ());
            }).findFirst().orElse(null);
        }
        Lair lair = live == null ? null : lair(level[0], live.id);
        if (lair == null || player.level() != level[0]
                || !reach(lair, shape(lair), 16, 8).contains(player.getX(), player.getY(), player.getZ())) {
            return;
        }
        List<ItemStack> things = new ArrayList<>();
        for (ItemEntity drop : event.getDrops()) {
            things.add(drop.getItem());
            live.back |= isNode(drop.getItem(), lair.id);
        }
        tremor.entity.Belly.keepThings(player.server, player.getUUID(), things);
        event.setCanceled(true);
        Tremor.LOGGER.info("Lair #{}: {} dies in it {}: {} stacks go into the belly", lair.id,
                player.getGameProfile().getName(), live.phase == Phase.RAID ? "in its raid" : "with its heart torn off",
                things.size());
    }

    /**
     * The node loose and the way out: lying, it lights the cave where it is and nothing happens until it is taken;
     * taken, the lair flinches and its closing comes on behind the runner from the heart's cave out ({@link
     * tremor.core.lair.Closing}: late, slow, then at their heels in surges), at their heels all the way through the
     * caves and up the descent; caught, the trial takes them; out at the top, they have it.
     */
    private static void finale(ServerLevel level, Lair lair, Live live, long now) {
        if (live.phase == Phase.ESCAPE && live.flooding != null) {
            long begun = System.nanoTime();
            floodOn(level, lair, live); // nobody is caught meanwhile: the front stands still till it sets out
            live.worst = Math.max(live.worst, System.nanoTime() - begun);
        }
        if (live.phase == Phase.ESCAPE && (live.carrierOut || live.carrierTaken)) {
            others(level, lair, live, now, null);
            return;
        }
        // The owner, 2026-11-22: they all run, the main runner is whoever has the node. Loose, anyone in the lair takes it;
        // taken, whoever holds it now is its carrier; its runner gone, whoever is left in the lair goes on, as in the raid.
        ServerPlayer had = runner(level, lair, live);
        if (had == null || !holds(had, lair.id)) {
            for (ServerPlayer p : party(level, lair, live)) {
                if (holds(p, lair.id)) {
                    live.runner = p.getUUID();
                    Tremor.LOGGER.info("Lair #{}: {} has the node now", lair.id, p.getGameProfile().getName());
                    break;
                }
            }
        }
        ServerPlayer player = goesOn(level, lair, live);
        if (player == null) {
            // Dead or gone (far, another dimension, a spectator) with the node loose or in hand, and nobody left in it:
            // the creature keeps it.
            ServerPlayer gone = live.runner == null ? null : level.getServer().getPlayerList().getPlayer(live.runner);
            int kept = (gone == null ? 0 : swallowNodes(level, gone, lair.id, false)) + sweepNodes(level, lair, live.shape);
            live.back |= kept > 0;
            over(level, lair, live, now, "its player is gone, dead or far; " + kept + " node(s) go back into the ground",
                    false);
            return;
        }
        if (live.phase == Phase.LOOSE) {
            glow(level, live, now);
            if (holds(player, lair.id)) {
                escape(level, lair, live, player, now);
            } else if (now % 20 == 0) {
                status(level, "worldlair: LOOSE");
            }
            return;
        }
        sinking(live, now);
        ambush(level, lair, live, player, now); // small ones come up on the way ahead of them
        LairShape shape = live.shape;
        int way = level(lair, shape, player.getX(), player.getY(), player.getZ(), 6);
        // Where the closing takes them: the point the cell they stand in closes at, wherever its flood reaches (the way,
        // the heart's cave, a pocket, a cave of the world's or a tunnel of their own joined to it). In a place it does
        // not reach (a shaft dug since), the nearest point of the way, never short of the heart cave's door, as before.
        int chased = shape.chased(player.getX() - lair.x, player.getY() - lair.y, player.getZ() - lair.z, 6);
        Double mine = closesAt(lair, live, player);
        int at = mine != null ? (int) Math.floor(mine) : chased;
        long t = now - live.escapeAt - tremor.core.lair.Closing.SET_OUT;
        // Several in it (the owner, 2026-11-21): its pace follows the one furthest behind, not the node's carrier.
        int pace = Math.min(at, behind(level, lair, live, player));
        if (t >= 0) {
            live.front = tremor.core.lair.Closing.step(live.front, pace, t, live.front >= shape.descent ? CLIMB_SPEED
                    : CLOSE_SPEED, (lair.seed & 0xFFFF) / 65536.0 * 2 * Math.PI);
            // The heart's cave squeezes in over its run-up: its thousands of cells as fast as the front crosses it.
            long begun = System.nanoTime();
            close(level, lair, live, now, live.front < shape.foot ? 3 * CLOSE_CELLS : CLOSE_CELLS);
            live.worst = Math.max(live.worst, System.nanoTime() - begun);
            live.most = Math.max(live.most, SLIDES.size() + WAITING.size());
            if (t % 20 == 0) {
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Lair #%d: the closing %d s on (its longest tick %.2f ms, "
                        + "%d sliding or waiting at most): its front at point %.1f, %s at %s", lair.id, t / 20,
                        live.worst / 1e6, live.most, live.front, player.getGameProfile().getName(), chased == LairShape.HEART
                        ? String.format(Locale.ROOT, "the heart's cave, %.1f ahead", (mine == null ? shape.foot : mine) - live.front)
                        : String.format(Locale.ROOT, "point %d, %.1f ahead", at, (mine == null ? at : mine) - live.front))
                        + (pace < at ? String.format(Locale.ROOT, "; its pace by one behind at point %d", pace) : ""));
            }
        }
        others(level, lair, live, now, player);
        boolean bowl = inBowl(lair, player);
        if (!bowl && (mine != null ? live.front >= mine + 0.6 : tremor.core.lair.Closing.caught(live.front, at, shape.foot))) {
            if (behind(level, lair, live, player) < Integer.MAX_VALUE) {
                // Others are still in it: the trial takes the carrier and the node goes back, but it goes on closing,
                // its task done, slowly, so they can get out on foot (with nothing).
                live.carrierTaken = true;
                caught(level, lair, live, player, now, "the lair closed on them, the node's carrier", false);
                Tremor.LOGGER.info("Lair #{}: the node's carrier is taken with others still in it: it closes on slowly,"
                        + " {} points a second", lair.id, SLOWED * 20);
                return;
            }
            caught(level, lair, live, player, now, chased == LairShape.HEART ? String.format(Locale.ROOT,
                    "its heart's cave squeezed in on them at %.0f %.0f %.0f", player.getX(), player.getY(), player.getZ())
                    : way == Integer.MIN_VALUE || way < shape.foot ? String.format(Locale.ROOT,
                    "the lair closed on them off its way, at %.0f %.0f %.0f", player.getX(), player.getY(), player.getZ())
                    : "the lair closed on them", true);
        } else if (bowl || way >= shape.route.size() - 4 || open(level, player)) {
            // Out means out: up out of the tunnel into the mouth's bowl (the owner, 2026-11-22: its edge must not take
            // them, nor the bowl wall them in), at the mouth, or under the open sky (out of a shaft of their own).
            Tremor.LOGGER.info("Lair #{}: {} is out with {} ({}), {} s after taking it", lair.id,
                    player.getGameProfile().getName(), holds(player, lair.id) ? "the node" : "nothing",
                    bowl ? "in the mouth's bowl" : way >= shape.route.size() - 4 ? "at the mouth" : String.format(Locale.ROOT, "under the sky at %.0f %.0f %.0f",
                            player.getX(), player.getY(), player.getZ()), (now - live.escapeAt) / 20);
            if (holds(player, lair.id)) {
                tremor.advancement.TremorTriggers.fire(tremor.advancement.TremorTriggers.OUT, player);
            }
            status(level, "worldlair: OUT");
            // Out before the closing's flood is through (it floods for some ten ticks after the take): through now, or
            // nobody else would be found in it, and it would shut with them inside.
            order(level, lair, live);
            if (behind(level, lair, live, player) < Integer.MAX_VALUE) {
                // The owner, 2026-11-21: by the last one out of it; the faster closing to the mouth once nobody is in it.
                live.carrierOut = true;
                Tremor.LOGGER.info("Lair #{}: the node is out, others still in it: it closes on by them", lair.id);
                return;
            }
            over(level, lair, live, now, "out", true);
        }
    }

    /** The closing's pace once the node's carrier is taken, its task done (points a tick): a walk outruns it. */
    static final double SLOWED = 0.04;

    /**
     * The point of the way of the one furthest behind of the others in the lair (players whose cell the closing takes,
     * and a script's test players, {@link Live#ghosts}), {@code carrier} apart; MAX_VALUE if there is none.
     */
    static int behind(ServerLevel level, Lair lair, Live live, ServerPlayer carrier) {
        int least = Integer.MAX_VALUE;
        for (ServerPlayer p : level.players()) {
            boolean gone = p == carrier || p.isSpectator() || !p.isAlive() || p.getUUID().equals(live.runner)
                    && (live.carrierTaken || live.carrierOut) || tremor.depth.TrialRuns.of(p) != null || inBowl(lair, p);
            Double at = gone ? null : closesAt(lair, live, p);
            if (at != null) {
                least = Math.min(least, (int) Math.floor(at));
            }
        }
        for (double ghost : live.ghosts) {
            least = Math.min(least, (int) Math.floor(ghost));
        }
        return least;
    }

    /**
     * The others in the lair while it closes: each taken by the trial as the closing reaches the cell they stand in (with
     * nothing: no node waits for them after it), a test player as it reaches its point; once the carrier is out or
     * taken ({@code carrier} null), its front goes on by the one furthest behind (slowly if the carrier was taken),
     * and when nobody is left in it the run is over: the rest closes to the mouth, the faster way, if the node is out.
     */
    private static void others(ServerLevel level, Lair lair, Live live, long now, ServerPlayer carrier) {
        if (carrier == null) {
            int pace = behind(level, lair, live, null);
            if (pace == Integer.MAX_VALUE) {
                over(level, lair, live, now, live.carrierOut ? "out, and nobody left in it" : "its carrier taken, and"
                        + " nobody left in it", live.carrierOut);
                return;
            }
            long t = now - live.escapeAt - tremor.core.lair.Closing.SET_OUT;
            live.front = live.carrierTaken ? live.front + SLOWED : tremor.core.lair.Closing.step(live.front, pace, t,
                    live.front >= live.shape.descent ? CLIMB_SPEED : CLOSE_SPEED, (lair.seed & 0xFFFF) / 65536.0 * 2 * Math.PI);
            close(level, lair, live, now, CLOSE_CELLS);
            if (t % 20 == 0) {
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Lair #%d: the closing %d s on, its carrier %s: its front at"
                        + " point %.1f, by the one behind at point %d", lair.id, t / 20, live.carrierOut ? "out" : "taken",
                        live.front, pace));
            }
        }
        for (ServerPlayer p : List.copyOf(level.players())) {
            boolean gone = p == carrier || p.isSpectator() || !p.isAlive() || p.getUUID().equals(live.runner)
                    && (live.carrierTaken || live.carrierOut) || tremor.depth.TrialRuns.of(p) != null // out, or the trial has them
                    || inBowl(lair, p);
            Double at = gone ? null : closesAt(lair, live, p);
            if (at != null && live.front >= at + 0.6) {
                TAKING.add(p.getUUID());
                boolean taken = tremor.wasteland.Wasteland.enter(p, null, true);
                TAKING.remove(p.getUUID());
                Tremor.LOGGER.info("Lair #{}: {}, with it but not the node's, is caught (the lair closed on them at point"
                        + " {}){}", lair.id, p.getGameProfile().getName(), String.format(Locale.ROOT, "%.1f", at),
                        taken ? "; the trial takes them" : ", but the trial cannot take them now");
            }
        }
        live.ghosts.removeIf(ghost -> {
            boolean reached = live.front >= ghost + 0.6;
            if (reached) {
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Lair #%d: its test player at point %.1f is caught, its front "
                        + "at %.1f", lair.id, ghost, live.front));
            }
            return reached;
        });
    }

    /**
     * The point of the way the closing takes the cell {@code player} stands in at (their feet's, or the one over it), or
     * null if its flood does not reach there; they are never shut into a block (a cell waits while someone is in it),
     * they are taken as the front passes their cell.
     */
    static Double closesAt(Lair lair, Live live, ServerPlayer player) {
        int x = (int) Math.floor(player.getX() - lair.x), y = (int) Math.floor(player.getY() + 0.1 - lair.y),
                z = (int) Math.floor(player.getZ() - lair.z);
        for (int up = 0; up <= 1; up++) {
            Double point = live.levels.get(LairShape.key(x, y + up, z));
            if (point != null) {
                return point;
            }
        }
        return null;
    }

    /**
     * The cells under the meadow at the lair's mouth in the order the closing takes them (each at a point of the way,
     * in sixteenths, the lowest first at each): its heart's cave squeezing in on its door
     * ({@link tremor.core.lair.Closing#squeeze}), the way's own cells at their points, and every open place joined to
     * them flooded from them a block a point; the points also kept by cell ({@link Live#levels}): a player is taken as
     * the front passes the cell they stand in. Beyond the heart's cave the cells by the walls come before their points,
     * the walls squeezing in ahead of the front ({@link tremor.core.lair.Closing#layers}). What the mouth cut out of the
     * air over the ground stays air. Worked out over the ticks from the node's take ({@link Live#flooding}); whatever
     * of it is not through yet is done now.
     */
    static List<long[]> order(ServerLevel level, Lair lair, Live live) {
        if (live.closeOrder == null && live.flooding == null && live.ordering == null) {
            flood(lair, live);
        }
        Flooding flooding = live.flooding;
        if (flooding != null) {
            flooding.run(level, lair, live.shape, Long.MAX_VALUE);
            flooded(lair, live, flooding);
        }
        if (live.ordering != null) {
            live.closeOrder = live.ordering.join();
            live.ordering = null;
        }
        return live.closeOrder;
    }

    /** The closing's flood begins from its starts (worked out since the raid began, or now). */
    private static void flood(Lair lair, Live live) {
        Starts starts = live.starts != null ? live.starts.join() : Starts.of(live.shape, lair.seed);
        live.starts = null; // its queue is the flood's now
        live.flooding = new Flooding(lair, live.shape, starts);
        live.levels = Map.of(); // not an earlier closing's (a lair lost and come alive again) while this one floods
    }

    /** The flood goes on a part a tick ({@link #FLOOD_NANOS}) till it is through; then its order is worked out on a worker. */
    private static void floodOn(ServerLevel level, Lair lair, Live live) {
        Flooding flooding = live.flooding;
        if (flooding != null && flooding.run(level, lair, live.shape, FLOOD_NANOS)) {
            flooded(lair, live, flooding);
        }
    }

    /** The closing's flood is given so long a tick (ns): through in some ten ticks, well before the closing sets out. */
    static final long FLOOD_NANOS = 2_000_000;

    /**
     * The flood is through: the points kept by cell (a cell of its own it did not reach, shut off by something in the
     * way, at its own point), and the order worked out from them on a worker, its shape alone.
     */
    private static void flooded(Lair lair, Live live, Flooding flooding) {
        LairShape shape = live.shape;
        for (Map.Entry<Long, Integer> e : shape.air.entrySet()) {
            if (LairShape.cell(e.getKey())[1] < 0 && e.getValue() >= 0) {
                flooding.done.putIfAbsent(e.getKey(), (double) e.getValue());
            }
        }
        live.levels = flooding.done; // a player is caught as the front passes their cell's point, as before
        live.flooding = null;
        live.ordering = java.util.concurrent.CompletableFuture.supplyAsync(() -> order(lair, shape, flooding),
                net.minecraft.Util.backgroundExecutor());
    }

    /**
     * The order of the cells the flood came to (no blocks read: off the server's thread). The walls squeeze in on the
     * way (the owner, 2026-11-24/26: «Стены чтобы сжимались а не лавина»): the cells by them close before the front,
     * its middle as it passes, a big hall's deep middle as the avalanche; a wall here is whatever it does not take open
     * (rock, and the edge of what it takes: a big cave's plug, the sky over a shaft).
     */
    private static List<long[]> order(Lair lair, LairShape shape, Flooding flooding) {
        Map<Long, Double> done = flooding.done, closes = new HashMap<>(done);
        long begun = System.nanoTime();
        java.util.Set<Long> slow = tremor.core.lair.Closing.layers(closes, flooding.open, flooding.squeeze.keySet(),
                lair.seed);
        double took = (System.nanoTime() - begun) / 1e6;
        List<long[]> order = new ArrayList<>(done.size());
        int layered = 0;
        for (Map.Entry<Long, Double> e : closes.entrySet()) {
            order.add(new long[]{e.getKey(), (long) Math.floor(e.getValue() * SUB), LairShape.cell(e.getKey())[1],
                    slow.contains(e.getKey()) ? 1 : 0});
            layered += e.getValue() < done.get(e.getKey()) ? 1 : 0;
        }
        order.sort((a, b) -> a[1] != b[1] ? Long.compare(a[1], b[1]) : Long.compare(a[2], b[2]));
        Tremor.LOGGER.info("Lair #{}: its closing takes {} cells, {} of them not its own (its pockets' and bowl's are its "
                + "own), {} of its heart's cave; {} squeeze in from the walls ahead of its front, {} of them pushing out "
                + "early and slowly (the squeeze worked out in {} ms)", lair.id, order.size(), order.size()
                - shape.air.keySet().stream().filter(done::containsKey).count(), flooding.squeeze.size(), layered,
                slow.size(), String.format(Locale.ROOT, "%.1f", took));
        return order;
    }

    /**
     * Where the closing's flood starts, from the lair's shape alone: where each cell closes (a point of the way), the
     * heart's cave squeezing in ({@code squeeze}), the way's own cells at their points; in its queue.
     */
    record Starts(Map<Long, Double> squeeze, java.util.PriorityQueue<Flood> flood) {
        static Starts of(LairShape shape, long seed) {
            Map<Long, Double> squeeze = tremor.core.lair.Closing.squeeze(shape, seed), at = new HashMap<>(squeeze);
            java.util.PriorityQueue<Flood> flood = new java.util.PriorityQueue<>((a, b) -> Double.compare(a.at, b.at));
            for (Map.Entry<Long, Double> e : at.entrySet()) {
                flood.add(new Flood(e.getValue(), e.getKey()));
            }
            for (Map.Entry<Long, Integer> e : shape.air.entrySet()) {
                int[] c = LairShape.cell(e.getKey());
                int i = e.getValue();
                if (i >= 0 && c[1] < 0 && (near(shape, i, c) || near(shape, i + 1, c))) {
                    flood.add(new Flood(i, e.getKey()));
                }
            }
            return new Starts(squeeze, flood);
        }
    }

    /**
     * The closing's flood from its starts through everything else open that joins them, a block a point: the lair's
     * pockets and nooks, its bowl, the world's caves it cut into, what the player dug (the owner, 2026-11-21: it builds
     * up every place it is in). Within its box and MARGIN round it, under the mouth's level, never out under the sky: a
     * big cave beyond is plugged off there, as thick as the margin. Each cell's point as it comes to it, the open ones
     * kept apart (the layers squeeze those in).
     */
    static final class Flooding {
        final Map<Long, Double> squeeze, done = new HashMap<>();
        final java.util.Set<Long> open = new java.util.HashSet<>();
        final java.util.PriorityQueue<Flood> flood;
        final int x0, x1, y0, z0, z1;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        Flooding(Lair lair, LairShape shape, Starts starts) {
            squeeze = starts.squeeze();
            flood = starts.flood();
            x0 = lair.x + shape.min[0] - MARGIN + 4;
            x1 = lair.x + shape.max[0] + MARGIN - 4;
            y0 = lair.y + shape.min[1] - MARGIN + 4;
            z0 = lair.z + shape.min[2] - MARGIN + 4;
            z1 = lair.z + shape.max[2] + MARGIN - 4; // MARGIN - 4 plus a column's own 0 to 7: ragged about MARGIN
        }

        /** Floods on for about {@code nanos} at most; whether it is through. */
        boolean run(ServerLevel level, Lair lair, LairShape shape, long nanos) {
            long began = System.nanoTime();
            for (int n = 1; !flood.isEmpty(); n++) {
                if ((n & 63) == 0 && System.nanoTime() - began > nanos) {
                    return false;
                }
                Flood head = flood.poll();
                long key = head.cell;
                if (done.containsKey(key)) {
                    continue;
                }
                done.put(key, head.at);
                int[] c = LairShape.cell(key);
                if (!fillable(level.getBlockState(pos.set(lair.x + c[0], lair.y + c[1], lair.z + c[2])))) {
                    continue; // laid already, or blocked: the flood goes on round it
                }
                open.add(key);
                for (int[] d : SIDES) {
                    int nx = c[0] + d[0], ny = c[1] + d[1], nz = c[2] + d[2];
                    long next = LairShape.key(nx, ny, nz);
                    if (done.containsKey(next) || ny >= 0) {
                        continue;
                    }
                    pos.set(lair.x + nx, lair.y + ny, lair.z + nz);
                    boolean own = shape.air.containsKey(next);
                    // The world's own air only, never its water or lava (a lake under the sky was walled flat to its
                    // surface), and plugged off at a ragged reach, not a box's plane (the owner, 2026-11-24).
                    int rag = (int) (LairShape.key(nx, 0, nz) * 0x9E3779B97F4A7C15L >>> 61); // 0..7, a column's own
                    if (own || pos.getX() >= x0 - rag && pos.getX() <= x1 + rag && pos.getY() >= y0 - rag
                            && pos.getZ() >= z0 - rag && pos.getZ() <= z1 + rag && level.isLoaded(pos)
                            && level.getBlockState(pos).isAir() && !level.canSeeSky(pos)) {
                        flood.add(new Flood(head.at + 1, next));
                    }
                }
            }
            return true;
        }

        private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    }

    /** A cell the closing's flood has come to (packed as {@link LairShape#key}), and the point it closes at. */
    private record Flood(double at, long cell) {
    }

    /** The flood spreads this far (blocks) round the lair's box into the world's open places joined to it. */
    static final int MARGIN = 8;

    /** Whether the cell {@code c} lies by point {@code i} of the way, across (within the way's width). */
    private static boolean near(LairShape shape, int i, int[] c) {
        if (i >= shape.route.size()) {
            return false;
        }
        double[] p = shape.route.get(i);
        return (p[0] - c[0]) * (p[0] - c[0]) + (p[2] - c[2]) * (p[2] - c[2]) <= 3.2 * 3.2;
    }

    /** The close order's points are kept in sixteenths: the heart cave's squeeze lies between whole points. */
    static final long SUB = 16;

    /**
     * The lair closes up to its front: each of its cells before that slides shut, but where someone is; no more than
     * {@code most} in a tick (the front waits for them: in a cave it comes on slower).
     */
    static void close(ServerLevel level, Lair lair, Live live, long now, int most) {
        order(level, lair, live); // through by now, as a rule
        int n = 0;
        while (live.closed < live.closeOrder.size() && live.closeOrder.get(live.closed)[1] < live.front * SUB) {
            if (n >= most) {
                live.front = live.closeOrder.get(live.closed)[1] / (double) SUB;
                break;
            }
            long[] next = live.closeOrder.get(live.closed++);
            int[] c = LairShape.cell(next[0]);
            BlockPos pos = at(lair, c[0], c[1], c[2]);
            if (bowlCell(c)) {
                // The mouth's bowl stays open (the owner, 2026-11-22: its ground came back too suddenly, out of
                // nothing): a cave's mouth the closing has filled below; nobody is walled in there.
                continue;
            }
            if (!fillable(level.getBlockState(pos)) || !level.getEntitiesOfClass(net.minecraft.world.entity.player.Player.class,
                    new net.minecraft.world.phys.AABB(pos)).isEmpty()) {
                continue;
            }
            live.laid[slide(level, pos, now, false, c[1] == -1, 0.9 - Math.hypot(c[0], c[2]) / 4, next[3] != 0)]++;
            n++;
        }
    }

    /** Whether the lair's cell {@code c} is of the mouth's bowl (the top of the tunnel under it too: {@link #inBowl}), left open. */
    static boolean bowlCell(int[] c) {
        return c[1] >= -BOWL_HEALS - 1 && c[0] * c[0] + c[2] * c[2] < 400;
    }

    /** Whether {@code p} is down in the mouth's bowl (under the meadow, about the mouth): out of the lair. */
    static boolean inBowl(Lair lair, ServerPlayer p) {
        double dx = p.getX() - lair.x, dz = p.getZ() - lair.z;
        return !p.isSpectator() && p.getY() < lair.y && p.getY() >= lair.y - BOWL_HEALS - 1 && dx * dx + dz * dz < 400;
    }


    /** What the closing fills: air, and water or lava poured in (a flooded part closes all the same). */
    static boolean fillable(BlockState state) {
        return state.isAir() || state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock;
    }

    /** The mouth's bowl closes with the meadow's own ground down to this far under it (blocks); below, with the oil's. */
    static final int BOWL_HEALS = 6;

    /**
     * One cell of the lair slides shut: the wall beside it swells into it (a display of the block), then is real.
     * {@code heals}: of the mouth's bowl, which closes with the ground's own blocks from its sides (the meadow's dirt
     * on {@code top}, its grass growing back over it, a ragged black scar of the oil left in it: each block of the top
     * black by the chance {@code scarred}, the most in the middle); elsewhere whatever wall is beside it. {@code slow}:
     * one pushing out ahead of the squeeze, {@link tremor.core.lair.Closing#SLOW} times as slowly. Returns 0 if it
     * slides (or waits to), 1 if it is laid where nobody sees it, 2 if laid in sight past {@link #SLIDES_MOST}.
     */
    static int slide(ServerLevel level, BlockPos pos, long now, boolean heals, boolean top, double scarred, boolean slow) {
        net.minecraft.core.Direction from = null;
        BlockState state = sealing(level, pos); // with no whole block beside it, the rock of its depth (or oiled stone)
        boolean scar = !heals || (top ? level.random.nextDouble() < scarred : level.random.nextInt(4) == 0);
        if (heals && top) {
            // The top grows over from the rim, whatever closed under it: the nearest of the ground's own blocks
            // level with it (taking the block beside or under it, the bowl's middle came up one neat black slab).
            int first = level.random.nextInt(4);
            for (int reach = 1; reach <= 8 && from == null; reach++) {
                for (int i = 0; i < 4 && from == null; i++) {
                    net.minecraft.core.Direction d = net.minecraft.core.Direction.from2DDataValue((first + i) % 4);
                    BlockPos n = pos.relative(d, reach);
                    BlockState there = level.getBlockState(n);
                    if (there.isCollisionShapeFullBlock(level, n) && natural(there) && !there.isAir()
                            && !there.is(TremorBlocks.OILED_STONE.get())) {
                        from = d;
                        state = scar ? state : there.is(Blocks.GRASS_BLOCK) ? Blocks.DIRT.defaultBlockState() : there;
                    }
                }
            }
        }
        for (int pass = scar ? 1 : 0; pass < 2 && from == null; pass++) {
            for (net.minecraft.core.Direction d : new net.minecraft.core.Direction[]{net.minecraft.core.Direction.NORTH,
                    net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST,
                    net.minecraft.core.Direction.DOWN, net.minecraft.core.Direction.UP}) {
                BlockPos n = pos.relative(d);
                BlockState there = level.getBlockState(n);
                // Never the oiled stone while the oil is painted (blots): copied off the socket's mound, it came back.
                if (there.isCollisionShapeFullBlock(level, n) && !there.hasBlockEntity() && natural(there) && !there.isAir()
                        && (pass == 1 && !blots || !there.is(TremorBlocks.OILED_STONE.get()))) {
                    from = d;
                    // Dirt, not grass: a display draws grass in the default green, not the place's, and it would change
                    // colour as the real block comes; the meadow's grass grows back over the dirt by itself.
                    state = there.is(Blocks.GRASS_BLOCK) ? Blocks.DIRT.defaultBlockState() : there;
                    break;
                }
            }
        }
        int seen = seen(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (seen == 0 || seen == 1 && SLIDES.size() >= SLIDES_MOST) {
            level.setBlock(pos, state, FLAGS); // where nobody sees it slide, or far off in sight with so many sliding
            return seen == 0 ? 1 : 2;
        }
        // It comes out of a whole block beside it, there now (the one it takes after, if that is beside it): out of one
        // still closing, or open, its start would be seen (the owner, 2026-11-21). With none yet it waits, unseen,
        // till one of its neighbours is laid ({@link #slides}): the closing grows out of the walls and what has closed.
        net.minecraft.core.Direction side = solidSide(level, pos, from);
        if (side == null) {
            WAITING.add(new Waiting(level, pos.immutable(), state, slow));
            return 0;
        }
        start(level, pos, state, side, now, slow);
        return 0;
    }

    /**
     * Whether a player would see a closing block at {@code x, y, z} come: 2 within {@link #SLIDE_NEAR} of one's eyes,
     * 1 before them (within {@link #SLIDE_VIEW} of where they look) no farther than {@link #SLIDE_SEEN}, 0 neither.
     */
    static int seen(ServerLevel level, double x, double y, double z) {
        int seen = 0;
        for (ServerPlayer player : level.players()) {
            double dx = x - player.getX(), dy = y - player.getEyeY(), dz = z - player.getZ();
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d <= SLIDE_NEAR) {
                return 2;
            }
            net.minecraft.world.phys.Vec3 look = player.getLookAngle();
            if (d <= SLIDE_SEEN && look.x * dx + look.y * dy + look.z * dz >= SLIDE_VIEW * d) {
                seen = 1;
            }
        }
        return seen;
    }

    /** What of {@code lair}'s closing still waits for a block beside it is laid as it is (nobody is near to see it). */
    private static void unwait(ServerLevel level, Lair lair, Live live) {
        net.minecraft.world.phys.AABB box = reach(lair, live.shape, 2, 2);
        WAITING.removeIf(w -> {
            boolean mine = w.level == level && box.contains(w.pos.getX() + 0.5, w.pos.getY() + 0.5, w.pos.getZ() + 0.5);
            if (mine && fillable(level.getBlockState(w.pos))) {
                level.setBlock(w.pos, w.state, FLAGS);
            }
            return mine;
        });
    }

    /** A closing cell with no whole block beside it yet, and the block it will be: it waits for one. */
    private record Waiting(ServerLevel level, BlockPos pos, BlockState state, boolean slow) {
    }

    private static final List<Waiting> WAITING = new ArrayList<>();

    /** A side of {@code pos} with a whole block on it now, {@code first} if that one has; null if none has. */
    private static net.minecraft.core.Direction solidSide(ServerLevel level, BlockPos pos, net.minecraft.core.Direction first) {
        if (first != null && level.getBlockState(pos.relative(first)).isCollisionShapeFullBlock(level, pos.relative(first))) {
            return first;
        }
        for (net.minecraft.core.Direction d : new net.minecraft.core.Direction[]{net.minecraft.core.Direction.NORTH,
                net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST,
                net.minecraft.core.Direction.DOWN, net.minecraft.core.Direction.UP}) {
            if (level.getBlockState(pos.relative(d)).isCollisionShapeFullBlock(level, pos.relative(d))) {
                return d;
            }
        }
        return null;
    }

    /**
     * A closing cell's display joins, whole inside the block on its side {@code from}, a little turned: nothing of it
     * shows at once. Each cell its own start and pace: patches of the wall swell in out of step; a {@code slow} one
     * pushing out ahead of the squeeze the slower.
     */
    private static void start(ServerLevel level, BlockPos pos, BlockState state, net.minecraft.core.Direction from, long now,
                              boolean slow) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        float size = 0.7F, out = 0.6F + size / 2;
        double axis = 2 * Math.PI * unit(SLIDE_SALT + 1, x, y, z);
        float[] start = {from.getStepX() * out, from.getStepY() * out, from.getStepZ() * out, size,
                (float) Math.cos(axis), (float) Math.sin(axis), (float) (0.24 * unit(SLIDE_SALT + 2, x, y, z) - 0.12)};
        int delay = (int) Math.round(SLIDE_SPREAD * (0.65 * noise(SLIDE_SALT, x * 0.35, y * 0.35, z * 0.35)
                + 0.35 * unit(SLIDE_SALT, x, y, z)));
        int ticks = (int) ((SLIDE_LEAST + SLIDE_MORE * unit(SLIDE_SALT + 3, x, y, z)) * (slow ? tremor.core.lair.Closing.SLOW : 1));
        Display.BlockDisplay shown = tremor.entity.PerchBuild.made(level, state, pos, 0, 0, 0);
        tremor.entity.PerchBuild.move(shown, start[0], start[1], start[2], start[4], start[5], start[6], size, 0);
        // In the cell's light as it is now: once its block is laid under it, the cell's own light is the block's, none.
        CompoundTag tag = shown.saveWithoutId(new CompoundTag()), lit = new CompoundTag();
        lit.putInt("block", level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos));
        lit.putInt("sky", level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos));
        tag.put("brightness", lit);
        if (tint) {
            tag.putBoolean("Glowing", true);
            tag.putInt("glow_color_override", slow ? 0xFF3030 : 0xFFD040);
        }
        shown.load(tag);
        SLIDES.add(new Slide(level, pos, state, shown, now + delay, ticks, start)); // it joins when its turn comes
    }

    /** For films that look into the closing ({@code /tremor worldlair tint}): its sliding blocks outlined, the slow ones red. */
    private static boolean tint;

    /**
     * The closing's front while it comes on (behind its runner, or up to the mouth once the raid is over), for the
     * clients' avalanche (the rumble, the dust, the shake: {@code tremor.client.lair.AvalancheClient}); 0 otherwise.
     */
    static double front(Live live, long now) {
        boolean on = live.phase == Phase.ESCAPE // from the moment the node is taken: the lair flinches, then closes
                || live.phase == Phase.CLOSING && live.closeOrder != null && live.closed < live.closeOrder.size();
        return on ? Math.max(0.5, live.front) : 0;
    }

    /** What sets the closing cells' own starts, paces and turns apart from the lair's other numbers. */
    private static final long SLIDE_SALT = 0x5C1DE0L;

    /**
     * The closing blocks swell into place out of their walls (smoothly on the clients: most of the way fast, then
     * settling) and are real once there, their displays kept over them a little; one whose place is taken by then
     * goes back into its wall.
     */
    private static void slides() {
        WAITING.removeIf(w -> {
            if (!fillable(w.level.getBlockState(w.pos))) {
                return true; // its place taken meanwhile
            }
            net.minecraft.core.Direction side = solidSide(w.level, w.pos, null);
            if (side != null) {
                start(w.level, w.pos, w.state, side, w.level.getGameTime(), w.slow);
            }
            return side != null;
        });
        SLIDES.removeIf(s -> {
            if (s.shown.isRemoved()) {
                return true;
            }
            long t = s.level.getGameTime() - s.at;
            int fast = s.ticks * 3 / 5;
            float[] f = s.start;
            if (t == 0) {
                tremor.entity.PerchBuild.join(s.shown); // (one tagged before it joined was turned away: never seen)
                if (s.level.random.nextInt(4) == 0) {
                    s.level.playSound(null, s.pos, s.state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8F, 0.6F);
                }
            } else if (t == 1) {
                tremor.entity.PerchBuild.move(s.shown, f[0] * 0.15F, f[1] * 0.15F, f[2] * 0.15F, f[4], f[5], f[6] * 0.15F,
                        f[3] + (1.004F - f[3]) * 0.85F, fast);
            } else if (t == 1 + fast) {
                // A little bigger than its block, so the block laid under it does not show through.
                tremor.entity.PerchBuild.move(s.shown, 0, 0, 0, f[4], f[5], 0, 1.004F, s.ticks - fast);
            } else if (t == 1 + s.ticks) {
                if (fillable(s.level.getBlockState(s.pos)) && s.level.getEntitiesOfClass(
                        net.minecraft.world.entity.player.Player.class, new net.minecraft.world.phys.AABB(s.pos)).isEmpty()) {
                    s.level.setBlock(s.pos, s.state, FLAGS);
                } else {
                    tremor.entity.PerchBuild.move(s.shown, f[0], f[1], f[2], f[4], f[5], f[6], f[3], SLIDE_HOLD);
                }
            } else if (t >= 1 + s.ticks + SLIDE_HOLD) {
                s.shown.discard();
                return true;
            }
            return false;
        });
    }

    /**
     * Caught ({@code why}): the node goes back into the ground with them, and the trial takes them, the whole of it
     * (the wasteland, on into the Depth), as a lair's pool and the shards' ritual do; a win there still gives them the
     * node. If the trial cannot take them now, they keep it and are let go.
     */
    static void caught(ServerLevel level, Lair lair, Live live, ServerPlayer player, long now, String why, boolean ends) {
        boolean had = takeNode(player, lair.id);
        TAKING.add(player.getUUID());
        boolean taken = tremor.wasteland.Wasteland.enter(player, null, true);
        TAKING.remove(player.getUUID());
        if (taken) {
            // Only the one who carried the node gets it on a win (the owner, 2026-11-28: «Только нёсшему»).
            WorldLairData data = trialData(level.getServer());
            data.claims.caught(player.getUUID(), lair.id, had);
            data.setDirty();
            live.back |= had; // till they win it back (trialOver)
            Tremor.LOGGER.info("Lair #{}: {} is caught ({}){}; the trial takes them", lair.id,
                    player.getGameProfile().getName(), why, had ? " with the node" : ", the node not on them");
            status(level, "worldlair: CAUGHT");
        } else {
            if (had) {
                player.getInventory().placeItemBackInInventory(node(lair));
            }
            Tremor.LOGGER.info("Lair #{}: {} is caught ({}), but the trial cannot take them now: let go", lair.id,
                    player.getGameProfile().getName(), why);
        }
        if (ends) {
            over(level, lair, live, now, why, false);
        }
    }

    /**
     * The raid is over ({@code why}): the lair closes all the way up, the big one sinks away, the stain draws back;
     * the place is spent and cleansed of tremors for a long while. {@code shut}, or with its node not back in the ground
     * (a friend outside has it, or a chest; or it was won back in the trial with others still in the lair), it stays
     * shut for good: one lair gives one node (the owner, 2026-12-25: «фарма узлом быть не должно»).
     */
    static void over(ServerLevel level, Lair lair, Live live, long now, String why, boolean shut) {
        int swept = sweepNodes(level, lair, live.shape); // a node left lying, thrown or dropped was not carried out
        live.back |= swept > 0;
        boolean won = shut || !live.back || lair.won;
        shut |= won && party(level, lair, live).isEmpty(); // never on anyone let go in it: once they are out (ajar)
        boolean taken = live.closeOrder != null || live.flooding != null || live.ordering != null;
        order(level, lair, live); // the rest of it now, if the node was taken a moment ago; all of it, if never
        if (!taken) {
            live.front = live.shape.foot;
        }
        if (!shut) {
            // Whoever the trial took comes back where they were taken: what is still open of the lair stays open.
            live.closeOrder = new ArrayList<>(live.closeOrder.subList(0, live.closed));
            net.minecraft.world.phys.AABB box = reach(lair, live.shape, 2, 2);
            WAITING.removeIf(w -> w.level == level && box.contains(w.pos.getX() + 0.5, w.pos.getY() + 0.5, w.pos.getZ() + 0.5));
        }
        live.phase = Phase.CLOSING;
        live.overAt = now;
        live.ghosts.clear();
        unglow(level, live);
        ServerPlayer runner = live.runner == null ? null : level.getServer().getPlayerList().getPlayer(live.runner);
        if (runner != null && shut) {
            swept += swallowNodes(level, runner, lair.id, true); // out with it in hand they keep it; not in an ender chest
        }
        if (swept > 0) {
            Tremor.LOGGER.info("Lair #{}: {} node(s) not carried out go into the belly", lair.id, swept);
        }
        for (MiniTremor mini : live.minis) {
            mini.sinkAway();
        }
        lair.spent = true;
        lair.won = won; // its node somebody's: shut for good; else it comes alive again once its days are over
        lair.wonKnown = true;
        lair.ajar = won && !shut;
        lair.wonAt = now; // a won one's web dries away round its mouth from now on (its clients told below)
        if (shut) {
            shardInCache(level, lair, live.shape);
        }
        lair.cleansedUntil = now + (long) (TremorConfig.COMMON.worldLair.cleansedDays.get() * 24000);
        WorldLairData.get(level).setDirty();
        tell(level, lair, live, now);
        Tremor.LOGGER.info("Lair #{}: the raid is over ({}, {}); cleansed for {} days", lair.id, why,
                won ? "won: it stays shut" : "lost: it comes alive again after them",
                TremorConfig.COMMON.worldLair.cleansedDays.get());
        if (live.closeOrder != null) {
            Tremor.LOGGER.info("Lair #{}: its closing slid {} blocks in where a player would see them, laid {} where nobody"
                    + " would and {} in sight past {} at once ({} sliding or waiting at most)", lair.id, live.laid[0],
                    live.laid[1], live.laid[2], SLIDES_MOST, live.most);
        }
    }

    /** After the raid: the lair closes on up to the mouth, faster. */
    private static void closing(ServerLevel level, Lair lair, Live live, long now) {
        live.front += 3 * CLOSE_SPEED;
        close(level, lair, live, now, 3 * CLOSE_CELLS);
        if (live.closed >= live.closeOrder.size()) {
            live.phase = Phase.SPENT;
            for (int[] stalk : live.shape.socket.subList(0, 2)) {
                BlockPos pos = at(lair, stalk[0], stalk[1], stalk[2]);
                if (level.getBlockState(pos).is(TremorBlocks.LAIR_VEIN.get())) {
                    level.setBlock(pos, TremorBlocks.LAIR_VEIN.get().defaultBlockState(), Block.UPDATE_CLIENTS); // it has died down
                }
            }
            unwait(level, lair, live);
            forget(level, live);
            Tremor.LOGGER.info("Lair #{}: shut and spent", lair.id);
        }
    }

    /**
     * Where {@code player}, whom the trial took at {@code pos} of {@code level}, comes home: there, but for a place in a
     * lair shut for good since (its runner out with the node: all of it closed under its mouth's level, the world's
     * caves its flood reached too, and they would come back sealed in its rock), which sends them to its mouth on the
     * meadow instead, where {@code /tremor worldlair go mouth} stands (the owner, 2026-11-28: «возвращать к входу»).
     */
    public static net.minecraft.world.phys.Vec3 home(ServerPlayer player, ServerLevel level, net.minecraft.world.phys.Vec3 pos) {
        for (Lair lair : WorldLairData.get(level).lairs()) {
            int[] o = lair.won && pos.y < lair.y ? outlineNow(lair) : null;
            if (o == null || !new net.minecraft.world.phys.AABB(lair.x + o[0], lair.y + o[1], lair.z + o[2], lair.x + o[3] + 1,
                    lair.y + o[4] + 1, lair.z + o[5] + 1).inflate(MARGIN).contains(pos)) {
                continue;
            }
            double[] at = beforeMouth(lair, shape(lair), 9);
            BlockPos column = BlockPos.containing(at[0], 0, at[1]);
            level.getChunkAt(column); // the heightmap of a chunk not loaded says the bottom of the world
            double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Lair #%d: %s, taken in it, comes home at its mouth, %.1f %.1f %.1f:"
                    + " it is shut for good", lair.id, player.getGameProfile().getName(), at[0], y, at[1]));
            return new net.minecraft.world.phys.Vec3(at[0], y, at[1]);
        }
        return pos;
    }

    /**
     * The run of {@code player} in the trial is over: taken there by a lair of {@code home} carrying its node and
     * {@code won}, a node waits for them ({@link tremor.core.lair.LairClaims}), and that lair stays shut for good.
     */
    public static void trialOver(ServerPlayer player, boolean won, ServerLevel home) {
        WorldLairData data = trialData(player.server);
        tremor.core.lair.LairClaims.Claim claim = data.claims.over(player.getUUID(), won);
        if (claim != null) {
            data.setDirty();
        }
        Lair lair = claim != null && won && claim.carried() && home != null ? lair(home, claim.lair()) : null;
        if (lair != null) {
            lair.won = lair.wonKnown = lair.ajar = true;
            WorldLairData.get(home).setDirty();
        }
        if (claim != null && won) {
            Tremor.LOGGER.info(claim.carried() ? "Lair #{}: {} won the trial it took them into: the node is theirs"
                    : "Lair #{}: {} won the trial it took them into, but did not carry its node: nothing owed",
                    claim.lair(), player.getGameProfile().getName());
        }
    }

    /**
     * Each winner, once home (out of the trial, alive), gets the node. One a lair put into the trial who is home again
     * with no win told (their run ended otherwise: a death, a logout, a restart, none of which tells the run's end) is
     * no longer owed anything: kept with the world, such a claim would have given the node at the end of some later
     * trial of theirs.
     */
    private static void reward(net.minecraft.server.MinecraftServer server) {
        WorldLairData data = trialData(server);
        boolean changed = data.claims.owed().removeIf(id -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || inTrial(player)) {
                return false;
            }
            player.getInventory().placeItemBackInInventory(tremor.block.NodeBlock.item(0));
            Tremor.LOGGER.info("World lairs: {} is home and has the node", player.getGameProfile().getName());
            return true;
        });
        changed |= data.claims.claims().entrySet().removeIf(e -> {
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null || inTrial(player) || tremor.depth.TrialRuns.of(player) != null) {
                return false;
            }
            Tremor.LOGGER.info("Lair #{}: {} is home with no win of the trial it took them into: nothing owed",
                    e.getValue().lair(), player.getGameProfile().getName());
            return true;
        });
        if (changed) {
            data.setDirty();
        }
    }

    /** Whether {@code player} is in the trial's places (the wasteland, the belly's shore, the Depth). */
    private static boolean inTrial(ServerPlayer player) {
        return tremor.wasteland.Wasteland.is(player.level()) || tremor.depth.Depth.is(player.level());
    }

    /**
     * Natural tremors come into a cleansed place: they sink away, as at a lair a win cleansed (not those let out of a
     * trap's node there: the player's own doing). While a lair's raid is
     * on, every tremor by it goes down under the ground, whatever it was doing (the raid is the strength of them all),
     * and an Awakening on a player there is called off.
     */
    private static void cleanse(ServerLevel level) {
        for (tremor.entity.TremorRuntime runtime : tremor.entity.TremorManager.runtimes(level)) {
            tremor.entity.TremorEntity entity = runtime.entity();
            if (entity == null || entity.leaving() || entity.absorbed()) {
                continue;
            }
            tremor.core.math.Vec3 at = entity.crawler().position();
            boolean raid = raiding(level, at.x(), at.z()) || inLair(level, at.x(), at.y(), at.z());
            if (!raid && (entity.frenzy() || entity.released() || !entity.aiEnabled() || !entity.natural()
                    || mayRise(level, at.x(), at.z()))) {
                continue;
            }
            entity.setLeaving(true);
            runtime.stop();
            Tremor.LOGGER.info(raid ? "Tremor #{} is by a lair whose raid is on: it goes down under the ground"
                    : "Tremor #{} came into a lair or a place its raid cleansed: it sinks away", entity.instance());
        }
        for (ServerPlayer player : level.players()) {
            if ((raiding(level, player.getX(), player.getZ()) || inLair(level, player.getX(), player.getY(), player.getZ()))
                    && tremor.awakening.AwakeningManager.callOff(player, "a lair's raid is on round them, or they are in one")) {
                Tremor.LOGGER.info("World lairs: the Awakening on {} is called off, a lair's raid is on round them",
                        player.getGameProfile().getName());
            }
        }
    }

    /** From the heart's touch until the way out is over: no other tremor rises or stays within RAID_CALM of the lair. */
    static boolean raids(Live live) {
        return live.phase.ordinal() >= Phase.RAID.ordinal() && live.phase.ordinal() <= Phase.ESCAPE.ordinal();
    }

    /**
     * Whether {@code x, y, z} is in a lair's ways, within 8 blocks of them, of any lair a player is near: the creatures'
     * own nest, which no tremor digs into (the owner, 2026-11-22: one caught him in a lair and its crater broke the
     * floor), raid or not; there the danger is the lair's own sleepers and small ones.
     */
    static boolean inLair(ServerLevel level, double x, double y, double z) {
        for (Live live : LIVE.getOrDefault(level.dimension(), Map.of()).values()) {
            Lair lair = lair(level, live.id);
            if (lair != null && lair.formed && level(lair, live.shape, x, y, z, 8) != Integer.MIN_VALUE) {
                return true;
            }
        }
        return false;
    }

    /**
     * No mob of the game's own comes to be in a lair ({@link #inLair}) by the world's spawning, a spawner or a zombie's
     * call for help: the owner, 2026-12-08: «в логове пусть мобы не будут спавниться, это вообще пиздец когда уже обычные
     * мобы мешают». The mod's own creatures and what a player summons, breeds or hatches come as ever. Main thread only:
     * the spawns of a chunk being generated are let be.
     */
    private static void onFinalizeSpawn(net.minecraftforge.event.entity.living.MobSpawnEvent.FinalizeSpawn event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getSpawnType() == null
                || Tremor.MODID.equals(net.minecraft.world.entity.EntityType.getKey(event.getEntity().getType()).getNamespace())) {
            return;
        }
        switch (event.getSpawnType()) {
            case NATURAL, SPAWNER, STRUCTURE, PATROL, REINFORCEMENT, JOCKEY -> { // 1.20.1 has no trial spawner
                if (inLair(level, event.getX(), event.getY(), event.getZ())) {
                    event.setSpawnCancelled(true);
                }
            }
            default -> {
            }
        }
    }

    /** How far round a raiding lair's box the other tremors yield (blocks across). */
    static final double RAID_CALM = 48;

    /** Whether {@code x, z} is within {@link #RAID_CALM} of a lair whose raid or way out is on. */
    public static boolean raiding(ServerLevel level, double x, double z) {
        return raiding(level, x, z, RAID_CALM);
    }

    /** Whether {@code x, z} is within {@code reach} of the box of a lair whose raid or way out is on. */
    static boolean raiding(ServerLevel level, double x, double z, double reach) {
        for (Live live : LIVE.getOrDefault(level.dimension(), Map.of()).values()) {
            Lair lair = raids(live) ? lair(level, live.id) : null;
            if (lair != null && about(lair, x, z, reach)) {
                return true;
            }
        }
        return false;
    }

    /** {@link #inLair} for the one lair whose mouth is at {@code mx, my, mz} (false if it is not live, nobody near). */
    static boolean inLair(ServerLevel level, int mx, int my, int mz, double x, double y, double z) {
        for (Live live : LIVE.getOrDefault(level.dimension(), Map.of()).values()) {
            Lair lair = lair(level, live.id);
            if (lair != null && lair.formed && lair.x == mx && lair.y == my && lair.z == mz) {
                return level(lair, live.shape, x, y, z, 8) != Integer.MIN_VALUE;
            }
        }
        return false;
    }

    // ---- the signs over it ----

    /** Patches of withered grass over the cave, and sags in the ground: this many each, at most. */
    static final int PATCHES = 10, SAGS = 4;
    /** The oil seeps into the caves round a lair: this many streaks at most, looked for this many times. */
    static final int SEEPS = 14, SEEP_TRIES = 6000;

    /**
     * What shows over a new lair: here and there over its caves the grass withers (coarse dirt and podzol where it
     * was, a dead bush in place of a plant), the ground sags a block in a few ragged hollows, and in the caves of the
     * world round its own the oil seeps out in black streaks down their walls. All of the ground's own stuff,
     * nothing built touched.
     */
    static void signs(ServerLevel level, Lair lair, LairShape shape, Random random) {
        int patches = 0, sags = 0;
        for (int i = 0; i < 80 && (patches < PATCHES || sags < SAGS); i++) {
            LairShape.Chamber cave = shape.chambers.get(random.nextInt(shape.chambers.size()));
            double a = random.nextDouble() * 2 * Math.PI, d = random.nextDouble() * (cave.radius + 6);
            int x = lair.x + cave.x + (int) Math.round(d * Math.cos(a)), z = lair.z + cave.z + (int) Math.round(d * Math.sin(a));
            if (!level.hasChunk(x >> 4, z >> 4)) {
                continue;
            }
            if (patches < PATCHES) {
                patches += wither(level, x, z, 1.5 + random.nextDouble() * 1.8, random) ? 1 : 0;
            } else if (sag(level, x, z, random)) {
                sags++;
            }
        }
        int seeps = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // No seeps while the oil is painted (blots): they were the same oiled stone, and the clients do not know where
        // in the world's caves they would lie to paint them.
        for (int i = 0; !blots && i < SEEP_TRIES && seeps < SEEPS; i++) {
            LairShape.Chamber cave = shape.chambers.get(random.nextInt(shape.chambers.size()));
            int box = cave.radius + 24;
            int dx = cave.x + random.nextInt(2 * box + 1) - box, dz = cave.z + random.nextInt(2 * box + 1) - box,
                    dy = cave.y + random.nextInt(32) - 16;
            pos.set(lair.x + dx, lair.y + dy, lair.z + dz);
            if (shape.air(dx, dy, dz) || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
                    || !level.getBlockState(pos).isAir() || level.canSeeSky(pos)) {
                continue;
            }
            // A cave of its own: a wall beside this air, the oil runs down it.
            for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos wall = pos.relative(side);
                if (level.getBlockState(wall).is(BlockTags.BASE_STONE_OVERWORLD)) {
                    int length = 2 + random.nextInt(4);
                    for (int k = 0; k < length; k++) {
                        BlockPos at = wall.above(2 - k);
                        if (level.getBlockState(at).is(BlockTags.BASE_STONE_OVERWORLD)
                                && level.getBlockState(at.relative(side.getOpposite())).isAir()) {
                            level.setBlock(at, TremorBlocks.OILED_STONE.get().defaultBlockState(), FLAGS);
                        }
                    }
                    seeps++;
                    break;
                }
            }
        }
        Tremor.LOGGER.info("World lair #{}: {} withered patches, {} sags over it, {} seeps in the caves round it", lair.id,
                patches, sags, seeps);
    }

    /** A ragged patch of withered grass round {@code x, z}; whether there was grass to wither. */
    private static boolean wither(ServerLevel level, int x, int z, double radius, Random random) {
        boolean any = false;
        int r = (int) Math.ceil(radius);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (Math.hypot(dx, dz) > radius * (0.7 + 0.3 * random.nextDouble())) {
                    continue;
                }
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz) - 1;
                BlockPos top = new BlockPos(x + dx, y, z + dz);
                BlockState state = level.getBlockState(top);
                BlockPos over = top.above();
                BlockState plant = level.getBlockState(over);
                if (state.is(Blocks.GRASS_BLOCK)) {
                    level.setBlock(top, random.nextInt(3) == 0 ? Blocks.PODZOL.defaultBlockState()
                            : Blocks.COARSE_DIRT.defaultBlockState(), FLAGS);
                    any = true;
                }
                if (!plant.isAir() && (plant.is(BlockTags.REPLACEABLE) || plant.is(BlockTags.FLOWERS))
                        && plant.getFluidState().isEmpty() && !plant.is(Blocks.SNOW)) {
                    boolean dead = random.nextInt(3) == 0 && Blocks.DEAD_BUSH.defaultBlockState().canSurvive(level, over);
                    level.setBlock(over, dead ? Blocks.DEAD_BUSH.defaultBlockState() : Blocks.AIR.defaultBlockState(),
                            FLAGS);
                    // a tall plant's upper half goes with it
                    if (level.getBlockState(over.above()).is(plant.getBlock())) {
                        level.setBlock(over.above(), Blocks.AIR.defaultBlockState(), FLAGS);
                    }
                }
            }
        }
        return any;
    }

    /** The ground sags a block in a small ragged hollow round {@code x, z}; whether it did. */
    private static boolean sag(ServerLevel level, int x, int z, Random random) {
        int n = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (Math.abs(dx) + Math.abs(dz) == 2 && random.nextBoolean() || random.nextInt(5) == 0 && (dx != 0 || dz != 0)) {
                    continue;
                }
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz) - 1;
                BlockPos top = new BlockPos(x + dx, y, z + dz), under = top.below();
                BlockState state = level.getBlockState(top), below = level.getBlockState(under);
                if (!(state.is(BlockTags.DIRT) || state.is(Blocks.SAND) || state.is(Blocks.GRAVEL)) || !natural(below)
                        || below.isAir() || !level.getBlockState(top.above()).isAir() && !level.getBlockState(top.above())
                        .is(BlockTags.REPLACEABLE)) {
                    continue;
                }
                if (level.getBlockState(top.above(2)).is(level.getBlockState(top.above()).getBlock())) {
                    level.setBlock(top.above(2), Blocks.AIR.defaultBlockState(), FLAGS); // a tall plant's upper half
                }
                level.setBlock(top.above(), Blocks.AIR.defaultBlockState(), FLAGS);
                level.setBlock(under, state, FLAGS);
                level.setBlock(top, Blocks.AIR.defaultBlockState(), FLAGS);
                n++;
            }
        }
        return n > 0;
    }

    // ---- the player's blocks inside ----

    /** A block put into the lair is eaten this long after the raid began or it was put, whichever is later (ticks)... */
    static final int EAT_WAIT = 60;
    /** ...cracking over this long whatever it is, obsidian too (ticks). */
    static final int EAT_TICKS = 100;
    /** The breaker ids of the blocks being eaten, out of the way of the entities' and the socket's. */
    static final int EATER = 0x5B000000;

    /**
     * A player puts a block anywhere in a lair's reach under its mouth (its air, or a shaft or nook of their own): the
     * lair will eat it once its raid is on.
     */
    private static void onPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer)) {
            return;
        }
        Map<Integer, Live> lives = LIVE.get(level.dimension());
        if (lives == null) {
            return;
        }
        BlockPos pos = event.getPos();
        for (Live live : lives.values()) {
            Lair lair = lair(level, live.id);
            if (lair != null && live.phase != Phase.SPENT && live.phase != Phase.CLOSING
                    && reach(lair, live.shape, 2, 0).contains(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) {
                live.placed.put(pos.immutable(), level.getGameTime());
                return;
            }
        }
    }

    /**
     * The blocks a player put into the lair are eaten while its raid is on, whatever they are: each cracks (vanilla's
     * cracks) over {@link #EAT_TICKS} and goes, with what it held, into the creature's belly, crumbs and its breaking
     * sound where it stood.
     */
    static void eat(ServerLevel level, Lair lair, Live live, long now) {
        if (live.placed.isEmpty() || now % 5 != 0) {
            return;
        }
        live.placed.entrySet().removeIf(e -> {
            BlockPos pos = e.getKey();
            BlockState state = level.getBlockState(pos);
            int id = EATER + (int) (pos.asLong() & 0xFFFFFF);
            if (state.isAir() || state.getDestroySpeed(level, pos) < 0 || state.is(TremorBlocks.LAIR_HEART.get())) {
                level.destroyBlockProgress(id, pos, -1);
                return true;
            }
            long age = now - Math.max(e.getValue(), live.start) - EAT_WAIT;
            if (age < 0) {
                return false;
            }
            if (age < EAT_TICKS) {
                level.destroyBlockProgress(id, pos, (int) (age * 10 / EAT_TICKS));
                return false;
            }
            level.destroyBlockProgress(id, pos, -1);
            if (level.getBlockEntity(pos) instanceof net.minecraft.world.Container held) {
                for (int i = 0; i < held.getContainerSize(); i++) {
                    tremor.entity.Belly.keep(level, held.getItem(i), null);
                }
                held.clearContent(); // not spilled as well when it goes
            }
            tremor.entity.Belly.keep(level, new ItemStack(state.getBlock().asItem()), null);
            level.levelEvent(2001, pos, Block.getId(state));
            if (state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF)) {
                BlockPos other = state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties
                        .DOUBLE_BLOCK_HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER
                        ? pos.above() : pos.below();
                if (level.getBlockState(other).is(state.getBlock())) {
                    level.setBlock(other, Blocks.CAVE_AIR.defaultBlockState(), FLAGS);
                }
            }
            level.setBlock(pos, Blocks.CAVE_AIR.defaultBlockState(), FLAGS);
            Tremor.LOGGER.info("Lair #{}: eats {} at {} {} {}", lair.id,
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()), pos.getX(), pos.getY(),
                    pos.getZ());
            return true;
        });
    }

    // ---- hearing: a sleeper hears who comes ----

    /** Whether any lair of {@code level} lies asleep with sleepers out, listening. */
    public static boolean listens(ServerLevel level) {
        Map<Integer, Live> lives = LIVE.get(level.dimension());
        return lives != null && lives.values().stream().anyMatch(l -> l.phase == Phase.ASLEEP
                && !(l.sleepers.isEmpty() && l.sentries.isEmpty()) || MainNests.listens(l));
    }

    /** Whether a sound at {@code pos} is near enough a listening lair. */
    public static boolean wants(ServerLevel level, net.minecraft.world.phys.Vec3 pos) {
        Map<Integer, Live> lives = LIVE.get(level.dimension());
        if (lives == null) {
            return false;
        }
        for (Live live : lives.values()) {
            Lair lair = lair(level, live.id);
            if (lair != null && (live.phase == Phase.ASLEEP && !(live.sleepers.isEmpty() && live.sentries.isEmpty())
                    || MainNests.listens(live)) && about(lair, pos.x, pos.z, 16) && pos.y <= lair.y + 16) {
                return true;
            }
        }
        return false;
    }

    /**
     * A sound in {@code level}: a sleeper that hears a player's, as a tremor would (sneaking, wool and carpet muffle),
     * stirs and lets a small one out at them; the raid does not begin, but the lair knows them.
     */
    public static void vibration(ServerLevel level, tremor.hearing.Vibration vibration, ServerPlayer player) {
        Map<Integer, Live> lives = LIVE.get(level.dimension());
        if (lives == null || vibration.mob() || player != null && (player.isSpectator() || player.isCreative()
                || MainNests.holds(level, player))) {
            return;
        }
        long now = level.getGameTime();
        tremor.core.hearing.HearingParams params = TremorConfig.COMMON.hearingParams();
        tremor.world.LevelVoxelView view = null;
        for (Live live : lives.values()) {
            Lair lair = lair(level, live.id);
            if (lair == null || live.phase != Phase.ASLEEP && !MainNests.closing(live)) {
                continue;
            }
            // Its main nests hear whatever made it, a thing thrown or an arrow too, not the player's own sounds alone.
            if (about(lair, vibration.source().x(), vibration.source().z(), MainNests.HEARS)) {
                if (view == null) {
                    view = new tremor.world.LevelVoxelView(level);
                }
                MainNests.heard(level, lair, live, vibration, view, params, now, player);
            }
            if (player == null || live.phase != Phase.ASLEEP) {
                continue; // a sleeper answers a player's sounds alone, and only while the lair sleeps
            }
            List<SleeperEntity> asleep = new ArrayList<>(live.sleepers);
            asleep.addAll(live.sentries.values());
            for (SleeperEntity s : asleep) {
                if (s.isRemoved() || now - s.stirredAt < STIR_AGAIN
                        || s.distanceToSqr(vibration.source().x(), vibration.source().y(), vibration.source().z()) > 32 * 32) {
                    continue;
                }
                if (view == null) {
                    view = new tremor.world.LevelVoxelView(level);
                }
                double heard = tremor.core.hearing.Hearing.perceived(view, vibration.source(),
                        new tremor.core.math.Vec3(s.getX(), s.getY() + 0.5, s.getZ()), vibration.loudness(),
                        vibration.footing(), vibration.foliage(view), params);
                if (heard >= params.threshold()) {
                    s.stir(now);
                    if (roomFor(live, player)) {
                        mini(level, lair, live, s, player, 1);
                    }
                    Tremor.LOGGER.info("Lair #{}: a sleeper hears {} ({}, {} heard): it stirs", lair.id,
                            player.getGameProfile().getName(), vibration.event(),
                            String.format(Locale.ROOT, "%.2f", heard));
                }
            }
        }
    }

    // ---- digging into a sleeper's knot ----

    /**
     * The sleeper out whose knot lies on {@code pos}: the block of the floor, wall or roof under its middle, those round
     * it on that face's plane and the layer behind them ({@link tremor.core.lair.Knot#covers}); null if none
     * ({@code tremor.client.lair.LairKnots} draws the knots).
     */
    static SleeperEntity knot(ServerLevel level, BlockPos pos) {
        Map<Integer, Live> lives = LIVE.get(level.dimension());
        if (lives == null) {
            return null;
        }
        for (Live live : lives.values()) {
            List<SleeperEntity> all = new ArrayList<>(live.sleepers);
            all.addAll(live.sentries.values());
            Lair lair = lair(level, live.id);
            for (SleeperEntity s : all) {
                if (lair != null && !s.isRemoved() && s.mass() > 0 && s.index >= 0 && live.knots[s.index].covers(
                        pos.getX() - lair.x, pos.getY() - lair.y, pos.getZ() - lair.z)) {
                    return s;
                }
            }
        }
        return null;
    }

    /**
     * {@code player} dug into {@code sleeper}'s knot (the block comes back, {@code LairMend}): it wakes as when it hears
     * someone, before anything else hears the digging: it stirs and lets a small one out at them (no sooner again than
     * {@link #STIR_AGAIN}, no more than {@link #ASLEEP_MINIS} out so, only while the lair sleeps).
     */
    static void dug(ServerLevel level, SleeperEntity sleeper, ServerPlayer player) {
        long now = level.getGameTime();
        if (player.isCreative() || now - sleeper.stirredAt < STIR_AGAIN) {
            return;
        }
        Map<Integer, Live> lives = LIVE.getOrDefault(level.dimension(), Map.of());
        Live live = lives.get(sleeper.lair);
        Lair lair = live == null ? null : lair(level, live.id);
        if (lair == null || live.phase != Phase.ASLEEP) {
            return;
        }
        sleeper.stir(now);
        if (roomFor(live, player)) {
            mini(level, lair, live, sleeper, player, 1);
        }
        Tremor.LOGGER.info("Lair #{}: {} digs into a sleeper's knot at {} {} {}: it stirs", lair.id,
                player.getGameProfile().getName(), (int) Math.floor(sleeper.homeX), (int) Math.round(sleeper.homeY),
                (int) Math.floor(sleeper.homeZ));
    }

    // ---- a step on a nest or on the web ----

    /** The web carries a player's step to a nest no sooner again than this, and up to this much later at random (ticks). */
    static final int VEIN_AGAIN = 160, VEIN_MORE = 100;
    /** The web carries a step to the nearest sleeper within this (blocks): as far as one hears a sound. */
    static final double VEIN_REACH = 32;
    /** Each player's last step on a lair's floor (its texel, packed) and when the web may carry a step of theirs again. */
    private static final Map<UUID, long[]> STEPS = new HashMap<>();

    /**
     * A sleeper disturbed by feet, not by a sound (the owner, 2026-11-27: «я думал что это будет с эффектом будто тварь
     * просто звук услышала и заспавнила мелкое создание. типа ты ведь буквально её потревожил, но не звуком а ногами»;
     * by «жила» the day before he meant the nests, the sleepers' knots). A player whose feet are on a sleeper's knot
     * ({@link tremor.core.lair.Knot#covers}), or come down on a texel of a strand of the web on the floor
     * ({@link tremor.core.lair.LairWeb}), which carries the step to the nearest sleeper (his word to that: «да норм
     * думаю»), is answered as a sound is ({@link #vibration}): the sleeper stirs and lets a small one out at them, no
     * sooner again than {@link #STIR_AGAIN}, no more than {@link #ASLEEP_MINIS} out, only while the lair sleeps.
     * Sneaking steps over the web with care and it carries nothing (the owner, 2026-11-27: «на шифте пусть от лозы
     * спасает.. ты типа перешагиваешь аккуратно»); a knot stood on answers all the same. The web carries one player's
     * step no sooner again than {@link #VEIN_AGAIN} (a step onto another texel, not standing on one). A body a main nest
     * drags or hangs is carried to them only while another player is in the lair ({@link MainNests#company}).
     */
    private static void veinStep(ServerLevel level, Lair lair, Live live, long now) {
        if (live.phase != Phase.ASLEEP) {
            return;
        }
        List<SleeperEntity> asleep = new ArrayList<>(live.sleepers);
        asleep.addAll(live.sentries.values());
        asleep.removeIf(s -> s.isRemoved() || s.mass() <= 0);
        if (asleep.isEmpty()) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            double x = player.getX() - lair.x, y = player.getY() - lair.y, z = player.getZ() - lair.z;
            int fx = (int) Math.floor(x), fy = (int) Math.floor(y + 0.1), fz = (int) Math.floor(z);
            if (player.isSpectator() || player.isCreative() || !player.onGround() || !live.shape.air(fx, fy, fz)
                    || MainNests.holds(level, player) && !MainNests.company(level, lair, live, player)) {
                continue; // a body a nest drags or hangs, alone in the lair, wakes nothing: its tentacles and snakes deal with it
            }
            SleeperEntity nearest = null;
            double least = VEIN_REACH * VEIN_REACH;
            for (SleeperEntity s : asleep) {
                if (s.index >= 0 && now - s.stirredAt >= STIR_AGAIN && live.knots[s.index].covers(fx, fy - 1, fz)) {
                    disturbed(level, lair, live, s, player, now, "steps on a sleeper's knot", "worldlair: NEST");
                }
                double d = s.distanceToSqr(player);
                if (d < least) {
                    least = d;
                    nearest = s;
                }
            }
            long[] step = STEPS.computeIfAbsent(player.getUUID(), id -> new long[]{Long.MIN_VALUE, Long.MIN_VALUE});
            long texel = BlockPos.asLong((int) Math.floor(x * 16), fy, (int) Math.floor(z * 16));
            if (texel == step[1]) {
                continue;
            }
            step[1] = texel;
            BlockPos under = at(lair, fx, fy - 1, fz);
            if (now < step[0] || nearest == null || now - nearest.stirredAt < STIR_AGAIN
                    || player.isSteppingCarefully() // sneaking steps over the strands with care (the owner, 2026-11-27)
                    || !level.getBlockState(under).isSolidRender(level, under) // no web is drawn on it
                    || !tremor.core.lair.LairWeb.on(tremor.core.lair.LairWeb.under(live.shape, fx, fy, fz), x, z)) {
                continue;
            }
            disturbed(level, lair, live, nearest, player, now, "steps on the web", "worldlair: VEIN");
            step[0] = now + VEIN_AGAIN + level.random.nextInt(VEIN_MORE + 1);
        }
    }

    /** {@code sleeper} answers {@code player}'s feet as it answers a sound: it stirs and lets a small one out at them. */
    private static void disturbed(ServerLevel level, Lair lair, Live live, SleeperEntity sleeper, ServerPlayer player,
                                  long now, String how, String status) {
        sleeper.stir(now);
        if (roomFor(live, player)) {
            mini(level, lair, live, sleeper, player, 1);
        }
        Tremor.LOGGER.info("Lair #{}: {} {} at {} {} {}: the sleeper at {} {} {} stirs", lair.id,
                player.getGameProfile().getName(), how, (int) Math.floor(player.getX()),
                (int) Math.floor(player.getY() + 0.1), (int) Math.floor(player.getZ()), (int) Math.floor(sleeper.homeX),
                (int) Math.round(sleeper.homeY), (int) Math.floor(sleeper.homeZ));
        status(level, status);
    }

    /** The lairs of {@code level} a player is near. */
    static java.util.Collection<Live> lives(ServerLevel level) {
        return LIVE.getOrDefault(level.dimension(), Map.of()).values();
    }

    static Lair lair(ServerLevel level, int id) {
        for (Lair lair : WorldLairData.get(level).lairs()) {
            if (lair.id == id) {
                return lair;
            }
        }
        return null;
    }

    // ---- what the rest of the mod asks ----

    /** The mouths of the living lairs known round {@code x, z}, within about {@code reach} blocks ({@link FarBeat#living}). */
    public static List<BlockPos> livingMouths(ServerLevel level, double x, double z, int reach) {
        return FarBeat.living(level, x, z, reach).stream().map(FarBeat.Found::mouth).toList();
    }

    /** Whether a tremor may rise by itself at {@code x, z}: not at a lair's mouth or heart, nor near one its raid cleansed. */
    public static boolean mayRise(ServerLevel level, double x, double z) {
        if (raiding(level, x, z)) {
            return false;
        }
        long now = level.getGameTime();
        int cleansed = TremorConfig.COMMON.worldLair.cleansedDistance.get();
        for (Lair lair : WorldLairData.get(level).lairs()) {
            double[] mid = middle(lair);
            double d = Math.min(lair.distance(x, z), Math.hypot(x - mid[0], z - mid[1]));
            if (!lair.spent && d < 24 || lair.spent && now < lair.cleansedUntil && d < cleansed) {
                return false;
            }
        }
        return true;
    }

    // ---- commands ----

    /**
     * {@code /tremor worldlair make [natural | pos [seed]] | go [...] | raid | skip | reset | tint | standin <name> [die] |
     * standin clear | list | clear}, for films and tests.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("worldlair")
                .then(Commands.literal("make").executes(ctx -> makeNear(ctx, true))
                        .then(Commands.literal("natural").executes(ctx -> makeNear(ctx, false)))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> makeAt(ctx, null))
                                .then(Commands.argument("seed", LongArgumentType.longArg())
                                        .executes(ctx -> makeAt(ctx, LongArgumentType.getLong(ctx, "seed"))))))
                .then(Commands.literal("go").executes(ctx -> go(ctx, "heart", 0))
                        .then(Commands.literal("entrance").executes(ctx -> go(ctx, "entrance", 0)))
                        .then(Commands.literal("mouth").executes(ctx -> go(ctx, "mouth", 0)))
                        .then(Commands.literal("sleeper").executes(ctx -> go(ctx, "sleeper", 0)))
                        .then(Commands.literal("far").executes(ctx -> go(ctx, "far", 0)))
                        .then(Commands.literal("cave").then(Commands.argument("n", IntegerArgumentType.integer(1, 8))
                                .executes(ctx -> go(ctx, "cave", IntegerArgumentType.getInteger(ctx, "n")))))
                        .then(Commands.literal("nest").then(Commands.argument("n", IntegerArgumentType.integer(1, 8))
                                .executes(ctx -> go(ctx, "nest", IntegerArgumentType.getInteger(ctx, "n")))
                                .then(Commands.argument("far", IntegerArgumentType.integer(2, 12)) // blocks before it
                                        .executes(ctx -> go(ctx, "nest", IntegerArgumentType.getInteger(ctx, "n")
                                                + 100 * IntegerArgumentType.getInteger(ctx, "far"))))))
                        .then(Commands.literal("cache").then(Commands.argument("n", IntegerArgumentType.integer(1, 8))
                                .executes(ctx -> go(ctx, "cache", IntegerArgumentType.getInteger(ctx, "n")))))
                        .then(Commands.literal("knot").then(Commands.argument("n", IntegerArgumentType.integer(1, 64))
                                .executes(ctx -> go(ctx, "knot", IntegerArgumentType.getInteger(ctx, "n")))))
                        .then(Commands.literal("way").then(Commands.argument("point", IntegerArgumentType.integer(0, 2000))
                                .executes(ctx -> go(ctx, "way", IntegerArgumentType.getInteger(ctx, "point")))
                                .then(Commands.literal("in").executes(ctx -> go(ctx, "way in",
                                        IntegerArgumentType.getInteger(ctx, "point")))))))
                .then(Commands.literal("nest").then(Commands.argument("n", IntegerArgumentType.integer(1, 8))
                        // For tests: cave n's main nest at so much of its full anger, its catch let go, its strand at rest.
                        .then(Commands.literal("anger").then(Commands.argument("percent", IntegerArgumentType.integer(0, 100))
                                .executes(WorldLairs::nestAnger)))
                        // For tests: cave n's main nest's heart at so much of its whole life (0: it dies).
                        .then(Commands.literal("heart").then(Commands.argument("percent", IntegerArgumentType.integer(0, 100))
                                .executes(WorldLairs::nestHeart)))
                        // For tests: cave n's main nest deaf for so many ticks, its strands as they are (a filmed player by
                        // its cup is not taken while its snakes are filmed).
                        .then(Commands.literal("deaf").then(Commands.argument("ticks", IntegerArgumentType.integer(0, 72000))
                                .executes(WorldLairs::nestDeaf)))
                        // For tests: cave n's killed main nest grows back so many ticks from now.
                        .then(Commands.literal("back").then(Commands.argument("ticks", IntegerArgumentType.integer(0, 72000))
                                .executes(WorldLairs::nestBack)))))
                .then(Commands.literal("raid").executes(WorldLairs::raidCommand))
                .then(Commands.literal("crack").executes(WorldLairs::crackCommand))
                .then(Commands.literal("skip").executes(ctx -> skip(ctx, 1))
                        .then(Commands.argument("steps", IntegerArgumentType.integer(0, 3600))
                                .executes(ctx -> skip(ctx, IntegerArgumentType.getInteger(ctx, "steps")))))
                .then(Commands.literal("ghost").then(Commands.argument("point", com.mojang.brigadier.arguments
                        .DoubleArgumentType.doubleArg(0, 2000)).executes(WorldLairs::ghost)))
                .then(Commands.literal("reset").executes(WorldLairs::reset))
                .then(Commands.literal("tint").executes(ctx -> {
                    tint = !tint;
                    ctx.getSource().sendSuccess(() -> Component.literal("The closing's slides " + (tint ? "outlined" : "plain")), false);
                    return 1;
                }))
                .then(Commands.literal("standin")
                        .then(Commands.literal("clear").executes(ctx -> {
                            int n = STAND_INS.size();
                            STAND_INS.clear();
                            return n;
                        }))
                        .then(Commands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .executes(ctx -> standIn(ctx, true))
                                .then(Commands.literal("die").executes(ctx -> standIn(ctx, false)))))
                .then(Commands.literal("list").executes(WorldLairs::list))
                .then(Commands.literal("cost").executes(WorldLairs::cost))
                .then(Commands.literal("heap").executes(WorldLairs::heap))
                .then(Commands.literal("fake").then(Commands.argument("n", IntegerArgumentType.integer(1, 500))
                        .executes(ctx -> fake(ctx, IntegerArgumentType.getInteger(ctx, "n"), false))
                        .then(Commands.literal("old").executes(ctx -> fake(ctx, IntegerArgumentType.getInteger(ctx, "n"), true)))))
                .then(Commands.literal("trialover")
                        // For tests: the trial the player is in ends now as won or lost, as the Depth tells it.
                        .then(Commands.literal("won").executes(ctx -> trialOverCommand(ctx, true)))
                        .then(Commands.literal("lost").executes(ctx -> trialOverCommand(ctx, false))))
                .then(Commands.literal("clear").executes(WorldLairs::clear));
    }

    /** {@code worldlair trialover won|lost}: the lairs told the player's trial is over, as the Depth tells them; what is owed. */
    private static int trialOverCommand(CommandContext<CommandSourceStack> ctx, boolean won)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        trialOver(player, won, player.server.overworld());
        WorldLairData data = trialData(player.server);
        String text = "Trial over (" + (won ? "won" : "lost") + "): " + data.claims.claims().size() + " caught by lairs, "
                + data.claims.owed().size() + " owed a node" + (data.claims.owes(player.getUUID()) ? ", "
                + player.getGameProfile().getName() + " among them" : "");
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    /** {@code worldlair heap}, for measurements: the heap in use after a collection, and the lairs' shapes held. */
    private static int heap(CommandContext<CommandSourceStack> ctx) {
        for (int i = 0; i < 3; i++) {
            System.gc();
        }
        Runtime runtime = Runtime.getRuntime();
        int lairs = 0, shapes = 0;
        for (ServerLevel level : ctx.getSource().getServer().getAllLevels()) {
            for (Lair lair : WorldLairData.get(level).lairs()) {
                lairs++;
                shapes += lair.shape != null ? 1 : 0;
            }
        }
        String text = String.format(Locale.ROOT, "Heap %.1f MB in use after a collection; %d lairs, %d shapes held",
                (runtime.totalMemory() - runtime.freeMemory()) / 1048576.0, lairs, shapes);
        Tremor.LOGGER.info(text);
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return shapes;
    }

    /**
     * {@code worldlair fake <n> [old]}, for measurements: n lairs kept as formed far out east (a thousand blocks apart
     * from x 20000, nothing carved), each of its own seed, as a world with many adopted lairs keeps them; {@code old}:
     * kept without their outlines, as before outlines were.
     */
    private static int fake(CommandContext<CommandSourceStack> ctx, int n, boolean old) {
        ServerLevel level = ctx.getSource().getLevel();
        WorldLairData data = WorldLairData.get(level);
        WorldLairConfig config = TremorConfig.COMMON.worldLair;
        for (int i = 0; i < n; i++) {
            long seed = SeedMix.of(0xFA4E, i);
            LairShape shape = new LairShape(seed, config.chambers.get(), config.sleepers.get(), config.sentries.get(),
                    config.caches.get());
            Lair lair = data.add(20000 + 1000 * i, 100, 20000, seed, shape, config.chambers.get(), config.sleepers.get(),
                    config.sentries.get(), config.caches.get(), level.getGameTime());
            lair.formed = true;
            lair.shape = null; // as one loaded from the world: nothing worked out yet
            if (old) {
                lair.outline = null; // as one kept before outlines were
            }
        }
        data.setDirty();
        ctx.getSource().sendSuccess(() -> Component.literal("Kept " + n + " lairs far out east"), false);
        return n;
    }

    /** The server's whole ticks and the lairs' part of them since last asked, for measurements; counted anew. */
    private static int cost(CommandContext<CommandSourceStack> ctx) {
        int n = Math.max(1, ticksCounted);
        String text = String.format(Locale.ROOT, "Server ticks %d: whole %.2f ms mean, %.2f ms longest; the lairs' part "
                + "%.2f ms mean, %.2f ms longest; the home lairs' part %.3f ms mean, %.2f ms longest", ticksCounted,
                tickSum / 1e6 / n, tickMost / 1e6, lairSum / 1e6 / n, lairMost / 1e6, Lairs.costSum / 1e6 / n,
                Lairs.costMost / 1e6);
        tickSum = tickMost = lairSum = lairMost = 0;
        Lairs.costSum = Lairs.costMost = 0;
        ticksCounted = 0;
        Tremor.LOGGER.info(text);
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    /** A lair near the player: forced into whatever ground is there, or ({@code natural}) only as one forms by itself. */
    private static int makeNear(CommandContext<CommandSourceStack> ctx, boolean force) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Lair lair = placeNear(player.serverLevel(), player, force);
        if (lair == null) {
            ctx.getSource().sendFailure(Component.literal("No place round you suits a lair's mouth"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "Lair #%d is being carved, its mouth at %d %d %d", lair.id, lair.x, lair.y, lair.z)), true);
        return 1;
    }

    /** A lair whose mouth is at {@code pos} (the first air over the ground there), whatever the ground is. */
    private static int makeAt(CommandContext<CommandSourceStack> ctx, Long seed) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
        ServerLevel level = ctx.getSource().getLevel();
        Lair lair = make(level, pos.getX(), pos.getY(), pos.getZ(), seed != null ? seed : level.random.nextLong(), true);
        if (lair == null) {
            ctx.getSource().sendFailure(Component.literal("No lair fits under there (too near the bottom of the world)"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "Lair #%d is being carved, its mouth at %d %d %d", lair.id, lair.x, lair.y, lair.z)), true);
        return 1;
    }

    /** The column {@code far} blocks before {@code lair}'s mouth, out along the last stretch of its way: {x, z}. */
    static double[] beforeMouth(Lair lair, LairShape shape, double far) {
        double[] out = shape.route.get(shape.route.size() - 1), in = shape.route.get(shape.route.size() - 6);
        double ax = out[0] - in[0], az = out[2] - in[2], d = Math.max(1e-3, Math.hypot(ax, az));
        return new double[]{lair.x + out[0] + 0.5 + ax / d * far, lair.z + out[2] + 0.5 + az / d * far};
    }

    /**
     * To the nearest lair: by its heart (on the floor a few blocks from it, facing it); over the meadow by its mouth,
     * looking down into it ({@code entrance}), or on the meadow before it ({@code mouth}); low beside the first
     * sleeper; a few blocks off sleeper {@code n}'s knot, facing it; into cave {@code n} (from the mouth inward), by
     * cache {@code n}, or onto point {@code n} of the way
     * (counted from the heart), facing out along it or, {@code way in}, inward.
     */
    private static int go(CommandContext<CommandSourceStack> ctx, String where, int n) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        Lair lair = WorldLairData.get(level).lairs().stream()
                .min((a, b) -> Double.compare(a.distance(player.getX(), player.getZ()), b.distance(player.getX(), player.getZ())))
                .orElse(null);
        if (lair == null) {
            ctx.getSource().sendFailure(Component.literal("No lair in this level"));
            return 0;
        }
        LairShape shape = shape(lair);
        double[] mid = middle(lair);
        double x, y, z, lx, ly, lz; // where to stand, what to look at
        float pitch = Float.NaN;
        switch (where) {
            case "entrance", "mouth" -> {
                double[] before = beforeMouth(lair, shape, where.equals("mouth") ? 9 : 5);
                x = before[0];
                z = before[1];
                y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z))
                        + (where.equals("mouth") ? 0 : 5);
                lx = lair.x + 0.5;
                ly = lair.y - 2;
                lz = lair.z + 0.5;
            }
            case "sleeper" -> {
                // Beyond the first sleeper, looking back over it along its vein at the heart.
                int[] s = shape.sleepers.get(0);
                double dx = s[0] - shape.heart.x, dz = s[2] - shape.heart.z, d = Math.max(1e-3, Math.hypot(dx, dz));
                int bx = s[0], bz = s[2];
                for (double far = 3.5; far > 0; far -= 0.5) {
                    bx = (int) Math.round(s[0] + dx / d * far);
                    bz = (int) Math.round(s[2] + dz / d * far);
                    if (shape.heart.ceilingAt(bx, bz) - shape.heart.floorAt(bx, bz) >= 2) {
                        break;
                    }
                }
                x = lair.x + bx + 0.5;
                z = lair.z + bz + 0.5;
                y = lair.y + shape.floorNear(bx, shape.heart.floorAt(bx, bz), bz);
                lx = mid[0];
                ly = lair.y + shape.heart.y + 0.3;
                lz = mid[1];
            }
            case "knot" -> {
                // On the floor a few blocks off sleeper n's knot (before a wall's, off to one side of the roof's, far
                // enough to see it and the floor under it), facing it.
                tremor.core.lair.Knot k = tremor.core.lair.Knot.of(shape, lair.seed, Math.min(n, shape.sleepers.size()) - 1);
                int below = (int) Math.round(k.ly);
                double[] spot = null;
                double[] farness = k.kind == tremor.core.lair.Knot.ROOF ? new double[]{5.5, 5, 6, 4.5, 4, 3.5}
                        : new double[]{3, 3.5, 2.5, 4, 4.5};
                for (int pass = 0; pass < 2 && spot == null; pass++) {
                    for (double far : farness) {
                        for (int a = 0; a < 16 && spot == null; a++) {
                            double ax = Math.cos(a * Math.PI / 8), az = Math.sin(a * Math.PI / 8);
                            if (pass == 0 && k.kind == tremor.core.lair.Knot.WALL
                                    && ax * tremor.core.lair.Knot.DX[k.side] + az * tremor.core.lair.Knot.DZ[k.side] < 0.5) {
                                continue; // before a wall's knot first
                            }
                            int bx = (int) Math.floor(k.lx + ax * far), bz = (int) Math.floor(k.lz + az * far);
                            int floor = shape.floorNear(bx, below, bz);
                            if (floor != Integer.MIN_VALUE && Math.abs(floor - below) <= 2 && shape.air(bx, floor + 1, bz)
                                    && seen(shape, bx + 0.5, floor + 1.62, bz + 0.5, k.mx, k.my, k.mz)) {
                                spot = new double[]{bx + 0.5, floor, bz + 0.5};
                            }
                        }
                        if (spot != null) {
                            break;
                        }
                    }
                }
                if (spot == null) {
                    spot = new double[]{k.lx, k.ly, k.lz};
                }
                x = lair.x + spot[0];
                y = lair.y + spot[1];
                z = lair.z + spot[2];
                lx = lair.x + k.mx;
                ly = lair.y + k.my;
                lz = lair.z + k.mz;
            }
            case "cave" -> {
                LairShape.Chamber cave = shape.chambers.get(Math.min(n, shape.chambers.size()) - 1);
                double[] p = shape.route.get(cave.last);
                x = lair.x + p[0] + 0.5;
                y = lair.y + Math.round(p[1]);
                z = lair.z + p[2] + 0.5;
                lx = lair.x + cave.x + 0.5;
                ly = lair.y + cave.y + 1;
                lz = lair.z + cave.z + 0.5;
            }
            case "nest" -> {
                // On the way into cave n, the point of it nearest 3 blocks (or far: n's hundreds) before its main nest,
                // facing the nest.
                int far = n >= 100 ? n / 100 : 3;
                n %= 100;
                LairShape.Chamber cave = shape.chambers.get(Math.min(n, shape.chambers.size()) - 1);
                int[] nest = tremor.core.lair.MainNest.at(shape, Math.min(n, shape.chambers.size()) - 1);
                if (nest == null) {
                    ctx.getSource().sendFailure(Component.literal("The heart's cave has no main nest"));
                    return 0;
                }
                double[] p = shape.route.get(cave.first);
                for (int i = cave.first; i <= cave.last; i++) {
                    double[] q = shape.route.get(i);
                    if (Math.abs(Math.hypot(q[0] - nest[0], q[2] - nest[2]) - far) < Math.abs(Math.hypot(p[0] - nest[0], p[2] - nest[2]) - far)) {
                        p = q;
                    }
                    if (Math.hypot(q[0] - nest[0], q[2] - nest[2]) < 1.5) {
                        break; // the near side only
                    }
                }
                int bx = (int) Math.floor(p[0] + 0.5), bz = (int) Math.floor(p[2] + 0.5);
                int floor = shape.floorNear(bx, (int) Math.round(p[1]), bz);
                x = lair.x + bx + 0.5;
                y = lair.y + (floor == Integer.MIN_VALUE ? Math.round(p[1]) : floor);
                z = lair.z + bz + 0.5;
                lx = lair.x + nest[0] + 0.5;
                ly = lair.y + nest[1] + 0.4;
                lz = lair.z + nest[2] + 0.5;
                Tremor.LOGGER.info("Lair #{}: the main nest of cave {} at {} {} {}, the player put at {} {} {}", lair.id, n,
                        lair.x + nest[0], lair.y + nest[1], lair.z + nest[2], x, y, z);
            }
            case "cache" -> {
                if (shape.caches.isEmpty()) {
                    ctx.getSource().sendFailure(Component.literal("That lair has no cache"));
                    return 0;
                }
                int[] c = shape.caches.get(Math.min(n, shape.caches.size()) - 1);
                double[] near = shape.nearestRoute(c[0], c[1], c[2]);
                double[] p = shape.route.get((int) near[0]);
                // In its pocket: a couple of blocks from it on the side the way lies, on the pocket's floor.
                double dx = p[0] - c[0], dz = p[2] - c[2], d = Math.max(1e-3, Math.hypot(dx, dz));
                int bx = c[0] + (int) Math.round(dx / d * 2.4), bz = c[2] + (int) Math.round(dz / d * 2.4);
                int floor = shape.floorNear(bx, c[1], bz);
                x = lair.x + bx + 0.5;
                y = lair.y + (floor == Integer.MIN_VALUE ? c[1] : floor);
                z = lair.z + bz + 0.5;
                lx = lair.x + c[0] + 0.5;
                ly = lair.y + c[1] + 0.5;
                lz = lair.z + c[2] + 0.5;
            }
            case "far" -> {
                // The study's trick: three blocks into the rock beyond the heart cave's far wall, in a pocket dug there.
                double[] door = shape.route.get(shape.foot);
                double dx = shape.heart.x - door[0], dz = shape.heart.z - door[2], d = Math.max(1e-3, Math.hypot(dx, dz));
                double last = 0;
                int floor = shape.heart.y;
                for (double r = 0; r < 60; r += 0.5) {
                    int cx = (int) Math.floor(shape.heart.x + 0.5 + dx / d * r), cz = (int) Math.floor(shape.heart.z + 0.5 + dz / d * r);
                    if (!shape.heart.over(cx, cz) || !shape.air(cx, shape.heart.floorAt(cx, cz) + 1, cz)) {
                        break;
                    }
                    last = r;
                    floor = shape.heart.floorAt(cx, cz);
                }
                int bx = 0, bz = 0;
                for (double r = last + 0.5; r <= last + 4; r += 0.5) {
                    bx = (int) Math.floor(shape.heart.x + 0.5 + dx / d * r);
                    bz = (int) Math.floor(shape.heart.z + 0.5 + dz / d * r);
                    for (int up = 0; up < 2; up++) {
                        level.setBlock(at(lair, bx, floor + up, bz), Blocks.CAVE_AIR.defaultBlockState(), FLAGS);
                    }
                }
                x = lair.x + bx + 0.5;
                y = lair.y + floor;
                z = lair.z + bz + 0.5;
                lx = mid[0];
                ly = lair.y + shape.heartAt[1] + 0.5;
                lz = mid[1];
            }
            case "way", "way in" -> {
                int i = Math.min(n, shape.route.size() - 1), to = Math.max(0, Math.min(shape.route.size() - 1,
                        i + (where.equals("way") ? 3 : -3)));
                double[] p = shape.route.get(i), q = shape.route.get(to);
                x = lair.x + p[0] + 0.5;
                y = lair.y + Math.round(p[1]) + 0.05;
                z = lair.z + p[2] + 0.5;
                lx = lair.x + q[0] + 0.5;
                ly = lair.y + q[1] + 1.4;
                lz = lair.z + q[2] + 0.5;
            }
            default -> {
                int[] s = shape.sleepers.get(0);
                double d = Math.hypot(s[0] - shape.heart.x, s[2] - shape.heart.z), along = Math.min(5.5, d - 1.5);
                int dx = shape.heart.x + (int) Math.round((s[0] - shape.heart.x) / d * along),
                        dz = shape.heart.z + (int) Math.round((s[2] - shape.heart.z) / d * along);
                x = lair.x + dx + 0.5;
                z = lair.z + dz + 0.5;
                y = lair.y + shape.heart.floorAt(dx, dz);
                lx = mid[0];
                ly = lair.y + shape.heartAt[1] + 0.5;
                lz = mid[1];
            }
        }
        double ex = lx - x, ey = ly - (y + 1.62), ez = lz - z;
        float yaw = (float) Math.toDegrees(Math.atan2(-ex, ez));
        pitch = (float) Math.toDegrees(-Math.atan2(ey, Math.hypot(ex, ez)));
        player.teleportTo(level, x, y, z, yaw, pitch);
        return 1;
    }

    /** Whether the lair's air lets the eye at {@code (x, y, z)} see the point {@code (tx, ty, tz)} (the lair's blocks). */
    private static boolean seen(LairShape shape, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dy = ty - y, dz = tz - z, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        for (double t = 0.3; t < d - 0.6; t += 0.25) {
            if (!shape.air((int) Math.floor(x + dx * t / d), (int) Math.floor(y + dy * t / d), (int) Math.floor(z + dz * t / d))) {
                return false;
            }
        }
        return true;
    }

    /** The nearest lair of the player's level and what it is now, or a failure told. */
    private static Live nearestLive(CommandContext<CommandSourceStack> ctx, ServerPlayer player, Lair[] found) {
        ServerLevel level = player.serverLevel();
        Lair lair = WorldLairData.get(level).lairs().stream()
                .min((a, b) -> Double.compare(a.distance(player.getX(), player.getZ()), b.distance(player.getX(), player.getZ())))
                .orElse(null);
        Live live = lair == null ? null : LIVE.getOrDefault(level.dimension(), Map.of()).get(lair.id);
        if (live == null) {
            ctx.getSource().sendFailure(Component.literal("No lair near enough to be awake"));
        }
        found[0] = lair;
        return live;
    }

    /** For tests: the main nest of cave n of the nearest lair at so much of its full anger (MainNests#anger). */
    private static int nestAnger(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Lair[] lair = new Lair[1];
        Live live = nearestLive(ctx, player, lair);
        if (live == null) {
            return 0;
        }
        int n = IntegerArgumentType.getInteger(ctx, "n"), percent = IntegerArgumentType.getInteger(ctx, "percent");
        if (!MainNests.anger(player.serverLevel(), lair[0], live, n - 1, percent)) {
            ctx.getSource().sendFailure(Component.literal("No main nest in cave " + n));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Cave " + n + "'s main nest at anger " + percent), false);
        return 1;
    }

    /** For tests: the heart of the main nest of cave n of the nearest lair at so much of its whole life (MainNests#heartTo). */
    private static int nestHeart(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Lair[] lair = new Lair[1];
        Live live = nearestLive(ctx, player, lair);
        if (live == null) {
            return 0;
        }
        int n = IntegerArgumentType.getInteger(ctx, "n"), percent = IntegerArgumentType.getInteger(ctx, "percent");
        if (!MainNests.heartTo(player.serverLevel(), lair[0], live, n - 1, percent)) {
            ctx.getSource().sendFailure(Component.literal("No main nest in cave " + n));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Cave " + n + "'s main nest's heart at " + percent + "%"), false);
        return 1;
    }

    /** For tests: the main nest of cave n of the nearest lair deaf for so many ticks (MainNests#deaf). */
    private static int nestDeaf(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Lair[] lair = new Lair[1];
        Live live = nearestLive(ctx, player, lair);
        if (live == null) {
            return 0;
        }
        int n = IntegerArgumentType.getInteger(ctx, "n"), ticks = IntegerArgumentType.getInteger(ctx, "ticks");
        if (!MainNests.deaf(player.serverLevel(), lair[0], live, n - 1, ticks)) {
            ctx.getSource().sendFailure(Component.literal("No main nest in cave " + n));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Cave " + n + "'s main nest deaf for " + ticks + " ticks"), false);
        return 1;
    }

    /** For tests: the killed main nest of cave n of the nearest lair grows back so many ticks from now (MainNests#back). */
    private static int nestBack(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Lair[] lair = new Lair[1];
        Live live = nearestLive(ctx, player, lair);
        if (live == null) {
            return 0;
        }
        int n = IntegerArgumentType.getInteger(ctx, "n"), ticks = IntegerArgumentType.getInteger(ctx, "ticks");
        if (!MainNests.back(player.serverLevel(), lair[0], live, n - 1, ticks)) {
            ctx.getSource().sendFailure(Component.literal("No killed main nest in cave " + n));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Cave " + n + "'s main nest grows back in " + ticks + " ticks"), false);
        return 1;
    }

    /** The raid of the nearest lair begins with the player's, as their touch would begin it. */
    private static int raidCommand(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (tremor.TremorSwitch.peaceful(player.serverLevel())) {
            ctx.getSource().sendFailure(Component.literal("No raid on peaceful difficulty (spawn.allowPeaceful)"));
            return 0;
        }
        Lair[] lair = new Lair[1];
        Live live = nearestLive(ctx, player, lair);
        if (live == null || live.phase != Phase.ASLEEP) {
            if (live != null) {
                ctx.getSource().sendFailure(Component.literal("That lair is " + live.phase.name().toLowerCase(Locale.ROOT)));
            }
            return 0;
        }
        start(player.serverLevel(), lair[0], live, player, player.serverLevel().getGameTime());
        return 1;
    }

    /** A crack opens down the finger of the nearest lair's grip nearest the player that has none. */
    private static int crackCommand(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Lair[] lair = new Lair[1];
        Live live = nearestLive(ctx, player, lair);
        int f = live == null ? -1 : nearestFinger(lair[0], live, player);
        if (f < 0) {
            return 0;
        }
        split(player.serverLevel(), lair[0], live, f);
        return 1;
    }

    /** The finger of the grip, of those standing with no crack open, nearest {@code player}; -1 if none. */
    static int nearestFinger(Lair lair, Live live, ServerPlayer player) {
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int f = 0; f < live.fingers.size(); f++) {
            int[] foot = live.fingers.get(f).points().get(live.fingers.get(f).points().size() - 1);
            double d = player.distanceToSqr(lair.x + foot[0] + 0.5, lair.y + foot[1], lair.z + foot[2] + 0.5);
            if (!live.cracks[f].open() && !live.cracks[f].gone() && d < bestD) {
                best = f;
                bestD = d;
            }
        }
        return best;
    }

    /**
     * The nearest lair's raid goes on by {@code steps}, at once (for films and tests): a wave ends and its crack opens
     * (all the way down), or the lit point of the open crack bursts (the finger breaking away with its last, the next
     * wave coming at once, the node falling out after the last finger).
     */
    private static int skip(CommandContext<CommandSourceStack> ctx, int steps) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Lair[] lair = new Lair[1];
        Live live = nearestLive(ctx, player, lair);
        ServerLevel level = player.serverLevel();
        int done = 0;
        for (; live != null && live.phase == Phase.RAID && done < steps; done++) {
            long now = level.getGameTime();
            if (live.side < 0 || !live.cracks[live.side].open()) {
                int f = live.side >= 0 ? live.side : nearestFinger(lair[0], live, player);
                if (f < 0) { // none standing whole: one fed back, its crack open already, is struck on
                    for (int g = 0; g < live.cracks.length && f < 0; g++) {
                        f = live.cracks[g].open() && !live.cracks[g].gone() ? g : -1;
                    }
                    if (f < 0) {
                        break;
                    }
                    live.side = f;
                    continue;
                }
                live.side = f;
                split(level, lair[0], live, f);
                while (live.cracks[f].run()) {
                    show(level, lair[0], live, f);
                }
                continue;
            }
            Grip.Crack crack = live.cracks[live.side];
            while (crack.run()) {
                show(level, lair[0], live, live.side);
            }
            int[] p = live.fingers.get(live.side).points().get(crack.burst());
            BlockPos pos = at(lair[0], p[0], p[1], p[2]);
            level.levelEvent(2001, pos, Block.getId(looks(Grip.LIT)));
            boolean gone = false;
            for (int was = crack.burst(); crack.ready() && crack.burst() == was && !gone; ) {
                gone = crack.strike(RaidRules.HITS); // its strokes all at once
            }
            if (gone) {
                show(level, lair[0], live, live.side);
                tear(level, lair[0], live, live.side, now);
                if (broken(live) == live.cracks.length) {
                    done++;
                    break; // the raid's next tick lets the node fall out (a script's waitfor hears it)
                }
                live.side = -1;
                live.wave++;
                live.waveAt = now;
            } else {
                show(level, lair[0], live, live.side);
            }
        }
        int n = done;
        ctx.getSource().sendSuccess(() -> Component.literal("The raid went on " + n + " steps"), true);
        return n;
    }

    /**
     * {@code /tremor worldlair ghost <point>}: a test player stands still at that point of the nearest lair's way while
     * it closes (for the closing with several players in it); it goes when the closing reaches it or the run is over.
     */
    private static int ghost(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Lair[] lair = new Lair[1];
        Live live = nearestLive(ctx, player, lair);
        if (live == null) {
            return 0;
        }
        double point = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "point");
        live.ghosts.add(point);
        ctx.getSource().sendSuccess(() -> Component.literal("A test player at point " + point + " of lair #" + lair[0].id), true);
        return 1;
    }

    /**
     * Stand-ins for more players in a raid, for tests with one client ({@code /tremor worldlair standin}): fake players
     * standing where they were put, in a raid as players are ({@link #in}), bitten to no harm. Empty in play: only that
     * command puts any here.
     */
    static final Map<String, ServerPlayer> STAND_INS = new HashMap<>();

    /** Stand-in {@code name} alive where the command runs from (anew, if it was dead), or ({@code alive} false) dead there. */
    private static int standIn(CommandContext<CommandSourceStack> ctx, boolean alive) {
        String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "name");
        ServerLevel level = ctx.getSource().getLevel();
        ServerPlayer s = net.minecraftforge.common.util.FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(
                UUID.nameUUIDFromBytes(("tremor-standin:" + name).getBytes(java.nio.charset.StandardCharsets.UTF_8)), name));
        STAND_INS.put(name, s);
        if (alive) {
            net.minecraft.world.phys.Vec3 at = ctx.getSource().getPosition();
            s.moveTo(at.x, at.y, at.z, 0, 0);
            s.setHealth(s.getMaxHealth());
        } else {
            s.setHealth(0);
        }
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Stand-in %s %s at %.1f %.1f %.1f",
                name, alive ? "stands" : "is dead", s.getX(), s.getY(), s.getZ())), true);
        return 1;
    }

    /** The nearest lair's raid fails at once: asleep again. */
    private static int reset(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Lair[] lair = new Lair[1];
        Live live = nearestLive(ctx, player, lair);
        if (live == null) {
            return 0;
        }
        if (live.phase == Phase.SPENT || live.phase == Phase.CLOSING) {
            restore(player.serverLevel(), lair[0], live);
        } else if (live.phase != Phase.ASLEEP) {
            fail(player.serverLevel(), lair[0], live, player.serverLevel().getGameTime(), "a command");
        }
        lair[0].hearts = 0;
        return 1;
    }

    /**
     * A spent lair as it was (a lost one come alive again, or the test command): its way open again, its heart cave's
     * ground whole again, its socket and heart back, asleep, no longer cleansed; its sleepers come back once anyone is
     * near.
     */
    static void restore(ServerLevel level, Lair lair, Live live) {
        net.minecraft.world.phys.AABB box = reach(lair, live.shape, 2, LairShape.MOUTH_CLEAR + 2);
        SLIDES.removeIf(slide -> {
            if (!box.contains(net.minecraft.world.phys.Vec3.atCenterOf(slide.pos()))) {
                return false; // another lair's closing
            }
            slide.shown().discard();
            return true;
        });
        // Its own cells only: clearing them all left another lair closing meanwhile with holes in its closing.
        WAITING.removeIf(w -> w.level == level && box.contains(net.minecraft.world.phys.Vec3.atCenterOf(w.pos)));
        int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (Map.Entry<Long, Integer> e : live.shape.air.entrySet()) {
            int[] c = LairShape.cell(e.getKey());
            BlockPos pos = at(lair, c[0], c[1], c[2]);
            // The heart's cave too: the closing squeezes it in now (its socket and grip are laid again below).
            if (!level.getBlockState(pos).isAir() && carvable(level, pos, level.getBlockState(pos))) {
                level.setBlock(pos, Blocks.CAVE_AIR.defaultBlockState(), FLAGS);
            }
            for (int[] d : e.getValue() == LairShape.HEART ? sides : new int[0][]) {
                // Its heart cave's own ground dug away while it lay spent comes back: no finger stands over a hole.
                BlockPos ground = pos.offset(d[0], d[1], d[2]);
                if (live.shape.heartGround(c[0] + d[0], c[1] + d[1], c[2] + d[2]) && level.getBlockState(ground).isAir()) {
                    level.setBlock(ground, beside(level, ground), FLAGS);
                }
            }
        }
        socket(level, lair, live.shape, new Random(SeedMix.of(lair.seed, 0xCA7E)));
        forget(level, live);
        unglow(level, live);
        lair.failed = 0; // alive again: the strength its failed raids gave it went with its heart (and its claws now)
        regrip(level, lair, live); // every finger standing again
        live.wave = 0;
        live.node = null;
        live.closeOrder = null;
        live.starts = null;
        live.flooding = null;
        live.ordering = null; // one still being worked out is let be
        live.closed = 0;
        live.overAt = 0;
        live.stage = 0;
        live.back = false;
        live.phase = Phase.ASLEEP;
        lair.spent = lair.won = lair.ajar = false;
        lair.cleansedUntil = 0;
        lair.scraped.clear(); // its web whole again
        WorldLairData.get(level).setDirty();
        tell(level, lair, live, level.getGameTime());
        Tremor.LOGGER.info("Lair #{} restored by command", lair.id);
    }

    /** The ground's own block beside {@code pos} to fill it with (whole, of the lair's ground), else {@link #sealing}. */
    static BlockState beside(ServerLevel level, BlockPos pos) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            BlockState there = level.getBlockState(pos.relative(d));
            if (!there.isAir() && natural(there) && there.isCollisionShapeFullBlock(level, pos.relative(d))
                    && !(blots && there.is(TremorBlocks.OILED_STONE.get()))) {
                return there;
            }
        }
        return sealing(level, pos);
    }

    /**
     * A lair spent by a loss comes alive again once its cleansed days are over, while nobody is near to see it (the
     * owner, 2026-11-21): put back as it was ({@link #restore}: its way and caves open again, its socket, heart and grip
     * back, asleep; its sleepers come back as anyone comes near), and raidable again.
     */
    static void revive(ServerLevel level, Lair lair) {
        Live live = new Live(level.dimension(), lair.id);
        live.shape(shape(lair), lair.seed, RaidRules.moreFingers(lair.failed));
        restore(level, lair, live);
        Tremor.LOGGER.info("Lair #{}: spent by a loss, its cleansed days over, nobody near: it comes alive again", lair.id);
    }

    /**
     * Whether a spent lair was won (it stays shut). One spent before it was kept is judged once by its mouth, once its
     * chunk is in: the closing after a win shut the way out all the way up (a loss leaves it open where the closing never
     * came; when nobody was near after the heart was torn off, nothing of it closed).
     */
    static boolean won(ServerLevel level, Lair lair) {
        if (!lair.wonKnown) {
            LairShape shape = shape(lair);
            for (int i = shape.route.size() - 1; i >= 0; i--) {
                double[] p = shape.route.get(i);
                if (Math.round(p[1]) > -2) {
                    continue;
                }
                BlockPos cell = at(lair, (int) Math.round(p[0]), (int) Math.round(p[1]), (int) Math.round(p[2]));
                if (!level.isLoaded(cell)) {
                    return true; // judged once its chunk is in; till then it waits
                }
                lair.won = !level.getBlockState(cell).isAir();
                lair.wonKnown = true;
                WorldLairData.get(level).setDirty();
                Tremor.LOGGER.info("Lair #{}: spent before its outcome was kept; its mouth {}: taken as {}", lair.id,
                        lair.won ? "shut" : "open", lair.won ? "won" : "lost");
                break;
            }
        }
        return lair.won;
    }

    /** Whether every chunk of the lair is in (a lair is put back only whole, all at once). */
    static boolean loaded(ServerLevel level, Lair lair) {
        int[] o = outlineNow(lair);
        for (int cx = (lair.x + o[0] - 2) >> 4; cx <= (lair.x + o[3] + 2) >> 4; cx++) {
            for (int cz = (lair.z + o[2] - 2) >> 4; cz <= (lair.z + o[5] + 2) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        List<Lair> lairs = WorldLairData.get(level).lairs();
        if (lairs.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("No lairs"), false);
        }
        for (Lair lair : lairs) {
            Live live = LIVE.getOrDefault(level.dimension(), Map.of()).get(lair.id);
            ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                    "Lair #%d, mouth at %d %d %d, heart at %s: %s, %d + %d sleepers out (masses %s), %d small ones%s%s", lair.id,
                    lair.x, lair.y, lair.z, heart(lair).toShortString(),
                    !lair.formed ? "being carved" : live != null ? live.phase.name().toLowerCase(Locale.ROOT)
                            : lair.spent ? "spent" : "asleep",
                    live == null ? 0 : live.sleepers.size(), live == null ? 0 : live.sentries.size(),
                    live == null ? "-" : live.sleepers.stream().map(s -> String.valueOf(s.mass()))
                            .collect(java.util.stream.Collectors.joining(",")),
                    live == null ? 0 : live.minis.size(),
                    (lair.spent && level.getGameTime() < lair.cleansedUntil ? String.format(Locale.ROOT,
                            ", cleansed %.1f days more", (lair.cleansedUntil - level.getGameTime()) / 24000.0) : "")
                            + (lair.spent ? lair.won ? ", won: shut for good" : ", lost: it comes alive again" : ""),
                    lair.failed > 0 ? String.format(Locale.ROOT, ", %d raid(s) on it failed: waves %.2fx, %d finger(s) "
                            + "more", lair.failed, RaidRules.strength(lair.failed), RaidRules.moreFingers(lair.failed))
                            : "")), false);
        }
        return lairs.size();
    }

    /** Forgets every lair of the level (the blocks stay as they are). */
    private static int clear(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        Map<Integer, Live> lives = LIVE.remove(level.dimension());
        if (lives != null) {
            lives.values().forEach(live -> forget(level, live));
        }
        WAITING.removeIf(w -> w.level == level);
        FORMING.removeIf(f -> {
            if (f.level == level) {
                letGo(f);
            }
            return f.level == level;
        });
        WorldLairData data = WorldLairData.get(level);
        int n = data.lairs().size();
        for (Lair lair : data.lairs()) {
            // The clients forget it too: one made again in the same place is not drawn twice (its grip is told, not
            // read off blocks any more).
            TremorNetwork.sendToPlayersInDimension(level,
                    TremorLairPayload.of(TremorLairPayload.GONE, -1_000_000 - lair.id));
        }
        data.lairs().clear();
        data.setDirty();
        ctx.getSource().sendSuccess(() -> Component.literal("Forgot " + n + " lairs"), true);
        return n;
    }
}
