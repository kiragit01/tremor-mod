package tremor.lair;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.block.LairHeartBlock;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.config.TremorConfig;
import tremor.config.WorldLairConfig;
import tremor.core.behavior.TrapRules;
import tremor.core.lair.LairShape;
import tremor.core.math.SeedMix;
import tremor.lair.WorldLairData.Lair;
import tremor.network.TremorLairPayload;

/**
 * Lairs as places in the world (2.0; the owner's design of 2026-11-15/17). Now and then, near a player in the overworld
 * (old worlds too, not only new chunks), a lair forms deep under the ground ({@link #placeNear}): a big cave whose
 * walls are black with the creature's oil ({@link TremorBlocks#OILED_STONE}), dark; tremors sleep under its floor
 * ({@link SleeperEntity}: the floor breathes over each); in the middle its heart, the node in a ragged socket, beating
 * with its own faint light ({@link LairHeartBlock}), veins running from it across the floor to every sleeper and up
 * the walls, a pulse running along them on each beat ({@link LairVeinBlock}); and a ragged tunnel from the cave up
 * to a black stain with a hole on the surface (the lairs' pool painter, {@link TremorLairPayload} of kind
 * {@link TremorLairPayload#WORLD}). Its shape follows from its seed ({@link LairShape}); what is kept is in
 * {@link WorldLairData}. Server thread only; registered by {@link #register}.
 */
public final class WorldLairs {
    /** A lair's sleepers are out and its heart beats while a player is this near its middle (blocks). */
    static final double ACTIVE = 80;
    /** The middle's floor lies this far under the surface over it. */
    static final int DEPTH = 28;
    /** A lair forms this far from the player looked at (blocks across), and tries this many places. */
    static final double NEAR_LEAST = 48, NEAR_MOST = 96;
    static final int TRIES = 8;
    /** The stain round the hole: its reach (blocks), sent this often to the players this near (blocks). */
    static final float STAIN = 4.2F;
    static final int STAIN_EVERY = 40;
    static final double STAIN_TRACK = 192;
    /** Written without neighbour updates: nothing round a carved cell drops or flows. */
    static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** The damage type of a small one's bite ({@code data/tremor/damage_type/mini_bite.json}). */
    public static final ResourceKey<DamageType> BITE = ResourceKey.create(Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "mini_bite"));

    enum Phase { ASLEEP, SPENT }

    /** A lair while a player is near it: what is not kept. */
    static final class Live {
        final ResourceKey<Level> level;
        final int id;
        LairShape shape;
        Phase phase = Phase.ASLEEP;
        final List<SleeperEntity> sleepers = new ArrayList<>();
        long nextBeat;

        Live(ResourceKey<Level> level, int id) {
            this.level = level;
            this.id = id;
        }
    }

    private static final Map<ResourceKey<Level>, Map<Integer, Live>> LIVE = new HashMap<>();
    /** When each player is next looked at for a lair to form near them (game time). */
    private static final Map<UUID, Long> NEXT_LOOK = new HashMap<>();

    private WorldLairs() {
    }

    public static void register(IEventBus game) {
        game.addListener(WorldLairs::onServerTick);
        game.addListener(WorldLairs::onServerStopped);
    }

    // ---- the shape in the world ----

    /** The shape of {@code lair}, built again from its seed and its tunnel's length. */
    static LairShape shape(Lair lair) {
        int[] looks = {0};
        return new LairShape(lair.seed, lair.sleepers, (dx, dz) -> ++looks[0] >= lair.steps ? Integer.MIN_VALUE
                : Integer.MAX_VALUE);
    }

    static BlockPos at(Lair lair, int dx, int y, int dz) {
        return new BlockPos(lair.x + dx, lair.y + y, lair.z + dz);
    }

    static BlockPos heart(Lair lair) {
        return new BlockPos(lair.x, lair.y, lair.z);
    }

    /** Every cell of the cave's and the tunnel's air, packed ({@link LairShape#key}). */
    static Set<Long> air(LairShape shape) {
        Set<Long> air = new HashSet<>(shape.tunnelAir.keySet());
        for (int dx = -shape.reach; dx <= shape.reach; dx++) {
            for (int dz = -shape.reach; dz <= shape.reach; dz++) {
                for (int y = shape.floorAt(dx, dz); y < shape.ceilingAt(dx, dz); y++) {
                    air.add(LairShape.key(dx, y, dz));
                }
            }
        }
        return air;
    }

    /**
     * The walls round the air: every cell next to it, and a ragged second layer here and there; the tunnel's walls
     * black less often the higher up it they are (the oil seeps up from the cave). Packed cells.
     */
    static Set<Long> walls(LairShape shape, Set<Long> air, Random random) {
        Set<Long> walls = new HashSet<>();
        int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (long k : air) {
            int[] c = LairShape.cell(k);
            Integer step = shape.cave(c[0], c[1], c[2]) ? null : shape.tunnelAir.get(k);
            double black = step == null ? 1 : 0.85 - 0.65 * step / (double) Math.max(1, shape.tunnel.size());
            for (int[] s : sides) {
                long n = LairShape.key(c[0] + s[0], c[1] + s[1], c[2] + s[2]);
                if (!air.contains(n) && random.nextDouble() < black) {
                    walls.add(n);
                    if (step == null && random.nextDouble() < 0.3) {
                        long m = LairShape.key(c[0] + 2 * s[0], c[1] + 2 * s[1], c[2] + 2 * s[2]);
                        if (!air.contains(m)) {
                            walls.add(m);
                        }
                    }
                }
            }
        }
        return walls;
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

    /** Whether every cell the lair would take is loaded and of the ground's own stuff. */
    private static boolean suits(ServerLevel level, int x, int y, int z, Set<Long> cells) {
        Set<Long> chunks = new HashSet<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (long k : cells) {
            int[] c = LairShape.cell(k);
            pos.set(x + c[0], y + c[1], z + c[2]);
            long chunk = net.minecraft.world.level.ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunks.add(chunk) && !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
                return false;
            }
            if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
                return false;
            }
            BlockState state = level.getBlockState(pos);
            if (!natural(state) || state.getDestroySpeed(level, pos) < 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Makes a lair whose middle column is {@code x, z}, its floor at {@code y}: carved into the ground there if it
     * suits ({@code force}: whatever is there, but the unbreakable and the mod's own blocks), kept, and returned;
     * null if not.
     */
    static Lair make(ServerLevel level, int x, int y, int z, long seed, boolean force) {
        int sleepers = TremorConfig.COMMON.worldLair.sleepers.get();
        int[] looks = {0};
        boolean[] unloaded = {false};
        LairShape shape = new LairShape(seed, sleepers, (dx, dz) -> {
            looks[0]++;
            if (!level.hasChunk((x + dx) >> 4, (z + dz) >> 4)) {
                unloaded[0] = true;
                return Integer.MIN_VALUE; // stop here: nothing is carved into a chunk not loaded
            }
            return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz) - y;
        });
        if (!shape.open || unloaded[0]) {
            return null;
        }
        Random random = new Random(SeedMix.of(seed, 0xCA7E));
        Set<Long> air = air(shape);
        Set<Long> walls = walls(shape, air, random);
        Set<Long> all = new HashSet<>(air);
        all.addAll(walls);
        if (!force && !suits(level, x, y, z, all)) {
            return null;
        }
        long started = System.nanoTime();
        BlockState oiled = TremorBlocks.OILED_STONE.get().defaultBlockState();
        BlockState vein = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int carved = 0;
        for (long k : walls) {
            int[] c = LairShape.cell(k);
            pos.set(x + c[0], y + c[1], z + c[2]);
            BlockState was = level.getBlockState(pos);
            if (!was.isAir() && carvable(level, pos, was)) {
                level.setBlock(pos, oiled, FLAGS);
                carved++;
            }
        }
        for (long k : air) {
            int[] c = LairShape.cell(k);
            pos.set(x + c[0], y + c[1], z + c[2]);
            BlockState was = level.getBlockState(pos);
            if (!was.isAir() && carvable(level, pos, was)) {
                level.setBlock(pos, Blocks.CAVE_AIR.defaultBlockState(), FLAGS);
                carved++;
            }
        }
        for (int[] v : shape.veins) {
            pos.set(x + v[0], y + v[1], z + v[2]);
            if (!air.contains(LairShape.key(v[0], v[1], v[2])) && carvable(level, pos, level.getBlockState(pos))) {
                level.setBlock(pos, vein, FLAGS);
            }
        }
        for (int[] s : shape.socket) {
            level.setBlock(pos.set(x + s[0], y + s[1], z + s[2]), random.nextInt(3) == 0 ? vein : oiled, FLAGS);
        }
        level.setBlock(new BlockPos(x, y, z), TremorBlocks.LAIR_HEART.get().defaultBlockState(), FLAGS);
        WorldLairData data = WorldLairData.get(level);
        Lair lair = data.add(x, y, z, seed, sleepers, looks[0], level.getGameTime());
        Tremor.LOGGER.info("World lair #{} formed at {} {} {} (radius {}, {} sleepers, tunnel {} steps): {} blocks in {} ms",
                lair.id, x, y, z, shape.radius, sleepers, shape.tunnel.size(), carved,
                (System.nanoTime() - started) / 1_000_000);
        return lair;
    }

    /** Whether a lair may take this block: not the unbreakable, not the mod's own (but its own oiled stone). */
    private static boolean carvable(ServerLevel level, BlockPos pos, BlockState state) {
        return state.getDestroySpeed(level, pos) >= 0 && !state.hasBlockEntity()
                && (state.is(TremorBlocks.OILED_STONE.get()) || !Tremor.MODID.equals(
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace()));
    }

    /** A lair forms near {@code player}, if a place round them suits; null if none did. */
    static Lair placeNear(ServerLevel level, ServerPlayer player, boolean force) {
        Random random = new Random(level.random.nextLong());
        WorldLairData data = WorldLairData.get(level);
        int spacing = TremorConfig.COMMON.worldLair.spacing.get();
        for (int i = 0; i < TRIES; i++) {
            double a = random.nextDouble() * 2 * Math.PI, d = NEAR_LEAST + random.nextDouble() * (NEAR_MOST - NEAR_LEAST);
            int x = (int) Math.floor(player.getX() + d * Math.cos(a)), z = (int) Math.floor(player.getZ() + d * Math.sin(a));
            if (!level.hasChunk(x >> 4, z >> 4) || data.lairs().stream().anyMatch(l -> l.distance(x, z) < spacing)
                    && !force) {
                continue;
            }
            int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            int y = surface - DEPTH;
            if (y < level.getMinBuildHeight() + 6) {
                continue;
            }
            Lair lair = make(level, x, y, z, random.nextLong(), false);
            if (lair != null) {
                return lair;
            }
        }
        return null;
    }

    // ---- the tick ----

    private static void onServerTick(ServerTickEvent.Post event) {
        for (ServerLevel level : event.getServer().getAllLevels()) {
            WorldLairData data = WorldLairData.get(level);
            long now = level.getGameTime();
            if (level.dimension() == Level.OVERWORLD && now % 20 == 0) {
                look(level, data, now);
            }
            if (data.lairs().isEmpty()) {
                continue;
            }
            Map<Integer, Live> lives = LIVE.computeIfAbsent(level.dimension(), k -> new HashMap<>());
            for (Lair lair : data.lairs()) {
                boolean near = nearest(level, lair, ACTIVE) != null;
                Live live = lives.get(lair.id);
                if (near && live == null) {
                    live = new Live(level.dimension(), lair.id);
                    live.shape = shape(lair);
                    live.phase = lair.spent ? Phase.SPENT : Phase.ASLEEP;
                    lives.put(lair.id, live);
                }
                if (live == null) {
                    continue;
                }
                if (!near) {
                    forget(live);
                    lives.remove(lair.id);
                    continue;
                }
                tick(level, lair, live, now);
                if (now % STAIN_EVERY == lair.id % STAIN_EVERY) {
                    stain(level, lair, live, now);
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
        if (live.phase == Phase.SPENT) {
            return;
        }
        sleepers(level, lair, live);
        breathe(level, lair, live, now);
        if (now >= live.nextBeat) {
            beat(level, lair, live, 0, false);
            live.nextBeat = now + TrapRules.beatTicks(0);
        }
    }

    /** The sleepers out under the floor at their places, one for each that is missing (none were there to see it). */
    private static void sleepers(ServerLevel level, Lair lair, Live live) {
        live.sleepers.removeIf(SleeperEntity::isRemoved);
        if (!live.sleepers.isEmpty()) {
            return;
        }
        for (int[] s : live.shape.sleepers) {
            SleeperEntity sleeper = LairEntities.SLEEPER.get().create(level);
            if (sleeper == null) {
                return;
            }
            sleeper.lair = lair.id;
            sleeper.homeX = lair.x + s[0] + 0.5;
            sleeper.homeY = lair.y + s[1];
            sleeper.homeZ = lair.z + s[2] + 0.5;
            sleeper.moveTo(sleeper.homeX, sleeper.homeY, sleeper.homeZ);
            level.addFreshEntity(sleeper);
            live.sleepers.add(sleeper);
        }
    }

    /** Asleep, each lies where it lies; nothing to do but keep it on the floor. */
    private static void breathe(ServerLevel level, Lair lair, Live live, long now) {
        // shortcut: asleep they never move; the raid moves them.
    }

    /**
     * A beat of the heart: heard (a heartbeat asleep, a thump in the raid), crumbs off the socket, and a pulse into
     * every vein that touches the socket, which runs along them to the sleepers and up the walls.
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
            level.playSound(null, heart, SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 0.8F, 0.55F);
        }
        for (BlockPos pos : BlockPos.betweenClosed(heart.offset(-3, -2, -3), heart.offset(3, 2, 3))) {
            if (level.getBlockState(pos).is(TremorBlocks.LAIR_VEIN.get()) && pos.distSqr(heart) <= 7) {
                LairVeinBlock.pulse(level, pos.immutable());
            }
        }
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, TremorBlocks.OILED_STONE.get().defaultBlockState()),
                heart.getX() + 0.5, heart.getY() + 1.05, heart.getZ() + 0.5, raid ? 6 : 2, 0.6, 0.05, 0.6, 0.05);
    }

    /** The black stain round the tunnel's hole, sent to every player near (they keep it; it is sent again now and then). */
    private static void stain(ServerLevel level, Lair lair, Live live, long now) {
        int[] rim = rim(level, lair, live.shape);
        float r = lair.spent ? 0 : STAIN;
        PacketDistributor.sendToPlayersNear(level, null, rim[0] + 0.5, rim[1], rim[2] + 0.5, STAIN_TRACK,
                new TremorLairPayload(TremorLairPayload.STATE, -1_000_000 - lair.id, rim[0] + 0.5, rim[1] - 1,
                        rim[2] + 0.5, lair.seed, r, now - 1, r, now, 0, 0, TremorLairPayload.WORLD));
    }

    /**
     * The ground at the rim of the tunnel's hole {x, y, z}, y the first air over it: of the columns round where the
     * tunnel comes out, the one standing highest (the meadow, not the hole); the stain spreads from there over the
     * ground and down into the hole.
     */
    static int[] rim(ServerLevel level, Lair lair, LairShape shape) {
        double[] out = shape.tunnel.get(Math.max(0, shape.tunnel.size() - 2));
        int cx = lair.x + (int) Math.round(out[0]), cz = lair.z + (int) Math.round(out[2]);
        int[] best = {cx, Integer.MIN_VALUE, cz};
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx + dx, cz + dz);
                if (y > best[1] || y == best[1] && Math.abs(dx) + Math.abs(dz) < Math.abs(best[0] - cx) + Math.abs(best[2] - cz)) {
                    best = new int[]{cx + dx, y, cz + dz};
                }
            }
        }
        return best;
    }

    /** No player near any more: its sleepers go (nobody sees), what it was doing is dropped. */
    private static void forget(Live live) {
        for (SleeperEntity sleeper : live.sleepers) {
            sleeper.discard();
        }
        live.sleepers.clear();
    }

    /** The player nearest the middle of {@code lair} within {@code reach} blocks (one looking on counts), or null. */
    static ServerPlayer nearest(ServerLevel level, Lair lair, double reach) {
        ServerPlayer best = null;
        double bestD = reach * reach;
        for (ServerPlayer player : level.players()) {
            double d = player.distanceToSqr(lair.x + 0.5, lair.y + 2, lair.z + 0.5);
            if (d <= bestD) {
                bestD = d;
                best = player;
            }
        }
        return best;
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        LIVE.clear();
        NEXT_LOOK.clear();
    }

    // ---- what the rest of the mod asks ----

    /** Whether a tremor may rise by itself at {@code x, z}: not in a lair, nor near one its raid cleansed. */
    public static boolean mayRise(ServerLevel level, double x, double z) {
        long now = level.getGameTime();
        int cleansed = TremorConfig.COMMON.worldLair.cleansedDistance.get();
        for (Lair lair : WorldLairData.get(level).lairs()) {
            double d = lair.distance(x, z);
            if (!lair.spent && d < 24 || lair.spent && now < lair.cleansedUntil && d < cleansed) {
                return false;
            }
        }
        return true;
    }

    // ---- commands ----

    /** {@code /tremor worldlair make [pos] [seed] | go [entrance] | list | clear}, for films and tests. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("worldlair")
                .then(Commands.literal("make").executes(WorldLairs::makeNear)
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> makeAt(ctx, null))
                                .then(Commands.argument("seed", LongArgumentType.longArg())
                                        .executes(ctx -> makeAt(ctx, LongArgumentType.getLong(ctx, "seed"))))))
                .then(Commands.literal("go").executes(ctx -> go(ctx, "heart"))
                        .then(Commands.literal("entrance").executes(ctx -> go(ctx, "entrance")))
                        .then(Commands.literal("sleeper").executes(ctx -> go(ctx, "sleeper"))))
                .then(Commands.literal("list").executes(WorldLairs::list))
                .then(Commands.literal("clear").executes(WorldLairs::clear));
    }

    private static int makeNear(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Lair lair = placeNear(player.serverLevel(), player, true);
        if (lair == null) {
            ctx.getSource().sendFailure(Component.literal("No place round you suits a lair"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Lair #%d at %d %d %d",
                lair.id, lair.x, lair.y, lair.z)), true);
        return 1;
    }

    private static int makeAt(CommandContext<CommandSourceStack> ctx, Long seed) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
        ServerLevel level = ctx.getSource().getLevel();
        Lair lair = make(level, pos.getX(), pos.getY(), pos.getZ(), seed != null ? seed : level.random.nextLong(), true);
        if (lair == null) {
            ctx.getSource().sendFailure(Component.literal("The tunnel from there finds no surface in loaded chunks"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Lair #%d at %d %d %d",
                lair.id, lair.x, lair.y, lair.z)), true);
        return 1;
    }

    /**
     * To the nearest lair: inside, on its floor a few blocks from the heart, facing it; to its hole; or low beside its
     * first sleeper, facing it across the floor.
     */
    private static int go(CommandContext<CommandSourceStack> ctx, String where) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        boolean entrance = where.equals("entrance");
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
        double x, y, z;
        if (entrance) {
            double[] top = shape.tunnel.get(shape.tunnel.size() - 1);
            x = lair.x + top[0] + 0.5;
            z = lair.z + top[2] + 0.5;
            y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
        } else if (where.equals("sleeper")) {
            int[] s = shape.sleepers.get(0);
            double d = Math.hypot(s[0], s[2]), side = Math.atan2(s[2], s[0]) + Math.PI / 2;
            int dx = (int) Math.round(s[0] + 4 * Math.cos(side)), dz = (int) Math.round(s[2] + 4 * Math.sin(side));
            x = lair.x + dx + 0.5;
            z = lair.z + dz + 0.5;
            y = lair.y + Math.max(shape.floorAt(dx, dz), s[1]) + 0.2;
            float yaw = (float) Math.toDegrees(Math.atan2(-(lair.x + s[0] + 0.5 - x), lair.z + s[2] + 0.5 - z));
            player.teleportTo(level, x, y, z, yaw, 25);
            return 1;
        } else {
            int[] s = shape.sleepers.get(0);
            double d = Math.hypot(s[0], s[2]), along = Math.min(4.5, d - 1.5);
            int dx = (int) Math.round(s[0] / d * along), dz = (int) Math.round(s[2] / d * along);
            x = lair.x + dx + 0.5;
            z = lair.z + dz + 0.5;
            y = lair.y + shape.floorAt(dx, dz);
        }
        float yaw = (float) Math.toDegrees(Math.atan2(-(lair.x + 0.5 - x), lair.z + 0.5 - z));
        player.teleportTo(level, x, y, z, entrance ? player.getYRot() : yaw, entrance ? player.getXRot() : 20);
        return 1;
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
                    "Lair #%d at %d %d %d: %s, %d sleepers out%s", lair.id, lair.x, lair.y, lair.z,
                    live != null ? live.phase.name().toLowerCase(Locale.ROOT) : lair.spent ? "spent" : "asleep",
                    live == null ? 0 : live.sleepers.size(),
                    lair.spent && level.getGameTime() < lair.cleansedUntil ? String.format(Locale.ROOT,
                            ", cleansed %.1f days more", (lair.cleansedUntil - level.getGameTime()) / 24000.0) : "")),
                    false);
        }
        return lairs.size();
    }

    /** Forgets every lair of the level (the blocks stay as they are). */
    private static int clear(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        Map<Integer, Live> lives = LIVE.remove(level.dimension());
        if (lives != null) {
            lives.values().forEach(WorldLairs::forget);
        }
        WorldLairData data = WorldLairData.get(level);
        int n = data.lairs().size();
        data.lairs().clear();
        data.setDirty();
        ctx.getSource().sendSuccess(() -> Component.literal("Forgot " + n + " lairs"), true);
        return n;
    }
}
