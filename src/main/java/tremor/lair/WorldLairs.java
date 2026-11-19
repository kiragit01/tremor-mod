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

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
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
import tremor.core.lair.RaidRules;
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

    /** Asleep; the raid's waves; the finale's gathering; the node loose; the way out; the tunnel shutting; over. */
    enum Phase { ASLEEP, RAID, FINALE, LOOSE, ESCAPE, CLOSING, SPENT }

    /** A lair while a player is near it: what is not kept. */
    static final class Live {
        final ResourceKey<Level> level;
        final int id;
        LairShape shape;
        Phase phase = Phase.ASLEEP;
        final List<SleeperEntity> sleepers = new ArrayList<>();
        final List<MiniTremor> minis = new ArrayList<>();
        long nextBeat;
        // ---- the raid ----
        UUID runner;
        long start, skip;
        int round, crack = -2, wave;
        // ---- the finale ----
        SleeperEntity big;
        ItemEntity node;
        long looseAt, escapeAt, overAt;
        List<long[]> closeOrder;
        int closed, top;
        /** Blocks a player put into the lair's air, and when: eaten once the raid is on. */
        final Map<BlockPos, Long> placed = new HashMap<>();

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
        game.addListener(WorldLairs::onRightClickBlock);
        game.addListener(WorldLairs::onLeftClickBlock);
        // Lowest priority: a placing is the player's once everyone else let it be.
        game.addListener(net.neoforged.bus.api.EventPriority.LOWEST, BlockEvent.EntityPlaceEvent.class,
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

    /** Struck at, the heart is touched as well (it cannot be broken). */
    private static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START
                && event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof ServerPlayer player
                && level.getBlockState(event.getPos()).is(TremorBlocks.LAIR_HEART.get())) {
            touch(level, event.getPos(), player);
        }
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
        signs(level, lair, shape, air, random);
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
        slides();
        if (event.getServer().getTickCount() % 20 == 0) {
            reward(event.getServer());
        }
        for (ServerLevel level : event.getServer().getAllLevels()) {
            WorldLairData data = WorldLairData.get(level);
            long now = level.getGameTime();
            if (now % 20 == 0 && data.lairs().stream().anyMatch(l -> l.spent && now < l.cleansedUntil)) {
                cleanse(level);
            }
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
        switch (live.phase) {
            case ASLEEP -> {
                sleepers(level, lair, live);
                creep(level, lair, live, 0, CREEP); // back to their places after a raid that failed
                merge(level, lair, live, now);
                live.minis.removeIf(MiniTremor::isRemoved);
                if (now >= live.nextBeat) {
                    beat(level, lair, live, 0, false);
                    live.nextBeat = now + TrapRules.beatTicks(0);
                }
            }
            case RAID, FINALE -> {
                raid(level, lair, live, now);
                eat(level, lair, live, now);
            }
            case LOOSE, ESCAPE -> {
                finale(level, lair, live, now);
                eat(level, lair, live, now);
            }
            case CLOSING -> closing(level, lair, live, now);
            default -> {
            }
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
        // Spent, it draws back over five seconds from the end of the raid (nothing left of it once that is long past).
        float r0 = lair.spent ? live.overAt > 0 ? STAIN : 0 : STAIN, r1 = lair.spent ? 0 : STAIN;
        long t0 = lair.spent && live.overAt > 0 ? live.overAt : now - 1, t1 = lair.spent && live.overAt > 0
                ? live.overAt + 100 : now;
        PacketDistributor.sendToPlayersNear(level, null, rim[0] + 0.5, rim[1], rim[2] + 0.5, STAIN_TRACK,
                new TremorLairPayload(TremorLairPayload.STATE, -1_000_000 - lair.id, rim[0] + 0.5, rim[1] - 1,
                        rim[2] + 0.5, lair.seed, r0, t0, r1, t1, 0, 0, TremorLairPayload.WORLD));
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
        for (MiniTremor mini : live.minis) {
            mini.discard();
        }
        live.minis.clear();
        if (live.big != null) {
            live.big.discard();
        }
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

    // ---- the raid ----

    /** The player of a raid farther than this from the middle (blocks), and not in the tunnel, has left it: it fails. */
    static final double LEASH = 40;
    /** The sleepers creep after a wave this fast, and go in at the finale this fast (blocks a tick). */
    static final double CREEP = 0.025, GATHER = 0.06;
    /** One flowing into another is gone this long after it began to (ticks): its bump has sunk into the other's. */
    static final int GIVE_TICKS = 70;
    /** A sleeper that heard someone stirs and lets one out no sooner again than this (ticks); this many out at most so. */
    static final int STIR_AGAIN = 200, ASLEEP_MINIS = 2;
    /** The cracks of the socket are told again this often (the game forgets them after a while). */
    static final int CRACK_EVERY = 40;
    /** The breaker ids of a socket's cracks: one per socket block, out of the way of the entities'. */
    static final int BREAKER = 0x5A000000;

    /** Someone touched the heart at {@code pos}: if it is a sleeping lair's, its raid begins with {@code player}'s. */
    public static boolean touch(ServerLevel level, BlockPos pos, ServerPlayer player) {
        for (Lair lair : WorldLairData.get(level).lairs()) {
            if (!heart(lair).equals(pos)) {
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
        live.phase = Phase.RAID;
        live.runner = player.getUUID();
        live.start = now;
        live.skip = 0;
        live.round = 0;
        live.crack = -2;
        live.nextBeat = now;
        BlockPos heart = heart(lair);
        level.playSound(null, heart, tremor.sound.TremorSounds.THUMP.get(), SoundSource.HOSTILE, 3.0F, 0.45F);
        level.playSound(null, heart, tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 2.0F, 0.6F);
        for (SleeperEntity sleeper : live.sleepers) {
            sleeper.stir(now);
        }
        Tremor.LOGGER.info("Lair #{}: {} touched its heart; the raid begins ({} s, {} waves)", lair.id,
                player.getGameProfile().getName(), TremorConfig.COMMON.worldLair.raidSeconds.get(),
                TremorConfig.COMMON.worldLair.waves.get());
        status(level, "worldlair: RAID");
    }

    /** Ticks of the raid so far, with what a command skipped. */
    static long raidTicks(Live live, long now) {
        return now - live.start + live.skip;
    }

    /** The raid's player while they are still in it: alive, here, near enough (or in the tunnel); else null. */
    static ServerPlayer runner(ServerLevel level, Lair lair, Live live) {
        ServerPlayer player = live.runner == null ? null : level.getServer().getPlayerList().getPlayer(live.runner);
        if (player == null || !player.isAlive() || player.level() != level || player.isSpectator()) {
            return null;
        }
        double d = Math.hypot(player.getX() - lair.x - 0.5, player.getZ() - lair.z - 0.5);
        return d <= LEASH || tunnel(lair, live, player)[1] <= 3.5 ? player : null;
    }

    /** The point of the tunnel nearest {@code player} and how far it is: {index, distance}. */
    static double[] tunnel(Lair lair, Live live, ServerPlayer player) {
        return live.shape.nearestTunnel(player.getX() - lair.x - 0.5, player.getY() - lair.y, player.getZ() - lair.z - 0.5);
    }

    private static void raid(ServerLevel level, Lair lair, Live live, long now) {
        ServerPlayer player = runner(level, lair, live);
        if (player == null) {
            fail(level, lair, live, now, "its player is gone, dead or far");
            return;
        }
        WorldLairConfig config = TremorConfig.COMMON.worldLair;
        long length = config.raidSeconds.get() * 20L;
        int waves = config.waves.get();
        long t = raidTicks(live, now);
        int stage = RaidRules.stage(t, waves, length);
        heartBeat(level, lair, stage);
        if (now >= live.nextBeat) {
            beat(level, lair, live, stage, true);
            live.nextBeat = now + TrapRules.beatTicks(stage);
        }
        int crack = RaidRules.crack(t, waves, length);
        if (crack != live.crack || now % CRACK_EVERY == 0) {
            cracks(level, lair, live, crack);
            live.crack = crack;
        }
        live.minis.removeIf(MiniTremor::isRemoved);
        if (live.phase == Phase.RAID) {
            int wave = RaidRules.wave(t, waves, length);
            if (wave != live.wave) {
                live.wave = wave;
                Tremor.LOGGER.info("Lair #{}: wave {} of {} at {} s, the sleepers drawn {} of the way in", lair.id,
                        wave, waves, t / 20, String.format(Locale.ROOT, "%.2f", RaidRules.drawn(t, waves, length)));
                status(level, "worldlair: WAVE " + wave);
            }
            if (RaidRules.release(t, waves, length) >= 0) {
                release(level, lair, live, player, wave, now);
            }
            if (t >= RaidRules.finaleStart(length)) {
                live.phase = Phase.FINALE;
                Tremor.LOGGER.info("Lair #{}: the finale: the sleepers go in to the middle", lair.id);
                status(level, "worldlair: FINALE");
            }
        }
        creep(level, lair, live, RaidRules.drawn(t, waves, length), live.phase == Phase.FINALE ? GATHER : CREEP);
        merge(level, lair, live, now);
        if (live.phase == Phase.FINALE && (gathered(lair, live) || t >= length + 200)) {
            rise(level, lair, live, now);
        }
    }

    /** The heart beats as fast as the raid has come: its look follows. */
    static void heartBeat(ServerLevel level, Lair lair, int stage) {
        BlockPos heart = heart(lair);
        BlockState state = level.getBlockState(heart);
        if (state.is(TremorBlocks.LAIR_HEART.get()) && state.getValue(LairHeartBlock.BEAT) != stage) {
            level.setBlock(heart, state.setValue(LairHeartBlock.BEAT, stage), Block.UPDATE_CLIENTS);
        }
    }

    /** The socket cracked so far ({@code crack}: vanilla's breaking stage, -1 whole). */
    static void cracks(ServerLevel level, Lair lair, Live live, int crack) {
        List<int[]> socket = live.shape.socket;
        for (int i = 0; i < socket.size(); i++) {
            int[] s = socket.get(i);
            BlockPos pos = at(lair, s[0], s[1], s[2]);
            if (!level.getBlockState(pos).isAir() || crack < 0) {
                level.destroyBlockProgress(BREAKER + lair.id * 64 + i, pos, crack);
            }
        }
    }

    /** One of the sleepers, in turn, stirs and lets a small one out, which goes for the raid's player. */
    private static void release(ServerLevel level, Lair lair, Live live, ServerPlayer player, int wave, long now) {
        List<SleeperEntity> awake = live.sleepers.stream().filter(s -> !s.isRemoved() && s.keeper == null).toList();
        if (awake.isEmpty() || live.minis.size() >= RaidRules.MAX_ALIVE) {
            return;
        }
        SleeperEntity from = awake.get(live.round++ % awake.size());
        from.stir(now);
        mini(level, lair, live, from, player, wave);
    }

    /** A small one out of {@code from}, going for {@code player}. */
    static void mini(ServerLevel level, Lair lair, Live live, SleeperEntity from, ServerPlayer player, int wave) {
        MiniTremor mini = LairEntities.MINI_TREMOR.get().create(level);
        if (mini == null) {
            return;
        }
        mini.lair = lair.id;
        mini.wave = Math.max(1, wave);
        mini.target = player.getUUID();
        mini.moveTo(from.getX(), from.getY(), from.getZ());
        level.addFreshEntity(mini);
        live.minis.add(mini);
        level.playSound(null, from.getX(), from.getY(), from.getZ(), tremor.sound.TremorSounds.PULL.get(),
                SoundSource.HOSTILE, 1.0F, 0.75F);
    }

    /**
     * The sleepers crawl under the floor: each toward its place {@code drawn} of the way from its home to the middle,
     * at {@code speed}; one flowing into another after it.
     */
    static void creep(ServerLevel level, Lair lair, Live live, double drawn, double speed) {
        double mx = lair.x + 0.5, mz = lair.z + 0.5;
        for (SleeperEntity s : live.sleepers) {
            if (s.isRemoved()) {
                continue;
            }
            if (s.keeper != null) {
                move(lair, live, s, s.keeper.getX(), s.keeper.getZ(), GATHER * 1.5);
            } else if (s != live.big) { // the risen one goes its own way
                move(lair, live, s, s.homeX + (mx - s.homeX) * drawn, s.homeZ + (mz - s.homeZ) * drawn, speed);
            }
        }
    }

    /** A sleeper a step toward {@code gx, gz}, on the cave's floor (its height eased: the floor is stepped). */
    static void move(Lair lair, Live live, SleeperEntity s, double gx, double gz, double speed) {
        double dx = gx - s.getX(), dz = gz - s.getZ(), d = Math.hypot(dx, dz);
        double nx = s.getX(), nz = s.getZ();
        if (d > 0.05) {
            double step = Math.min(d, speed);
            nx += dx / d * step;
            nz += dz / d * step;
        }
        int cx = (int) Math.floor(nx) - lair.x, cz = (int) Math.floor(nz) - lair.z;
        if (live.shape.ceilingAt(cx, cz) <= live.shape.floorAt(cx, cz)) {
            return; // never out of the cave's floor
        }
        double y = lair.y + live.shape.floorAt(cx, cz);
        s.setPos(nx, s.getY() + (y - s.getY()) * 0.2, nz);
    }

    /** Two sleepers come near enough flow together, the lighter into the heavier; one flowed in is gone after a while. */
    static void merge(ServerLevel level, Lair lair, Live live, long now) {
        live.sleepers.removeIf(s -> {
            if (s.keeper != null && now - s.givingSince >= GIVE_TICKS) {
                s.discard();
                return true;
            }
            return s.isRemoved();
        });
        List<SleeperEntity> free = live.sleepers.stream().filter(s -> s.keeper == null).toList();
        for (int i = 0; i < free.size(); i++) {
            for (int j = i + 1; j < free.size(); j++) {
                SleeperEntity a = free.get(i), b = free.get(j);
                if (Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()) < RaidRules.contact(a.mass(), b.mass())) {
                    boolean aKeeps = RaidRules.firstKeeps(a.mass(), a.getId(), b.mass(), b.getId());
                    flow(level, lair, aKeeps ? b : a, aKeeps ? a : b, now);
                    return; // one joining a tick
                }
            }
        }
    }

    /** {@code giver} flows into {@code keeper}: the keeper has both masses now, the giver sinks into it. */
    static void flow(ServerLevel level, Lair lair, SleeperEntity giver, SleeperEntity keeper, long now) {
        keeper.setMass(keeper.mass() + giver.mass());
        giver.setMass(0);
        giver.keeper = keeper;
        giver.givingSince = now;
        keeper.stir(now);
        level.playSound(null, keeper.getX(), keeper.getY(), keeper.getZ(), tremor.sound.TremorSounds.PULL.get(),
                SoundSource.HOSTILE, 1.4F, 0.55F);
        level.playSound(null, keeper.getX(), keeper.getY(), keeper.getZ(), tremor.sound.TremorSounds.RUMBLE.get(),
                SoundSource.HOSTILE, 1.2F, 0.7F);
        Tremor.LOGGER.info("Lair #{}: two sleepers flow together: mass {}", lair.id, keeper.mass());
    }

    /** Whether all the sleepers have flowed into one, in the middle. */
    static boolean gathered(Lair lair, Live live) {
        List<SleeperEntity> free = live.sleepers.stream().filter(s -> s.keeper == null && !s.isRemoved()).toList();
        return free.size() <= 1 && (free.isEmpty()
                || Math.hypot(free.get(0).getX() - lair.x - 0.5, free.get(0).getZ() - lair.z - 0.5) < 1.5);
    }

    /**
     * The raid failed ({@code why}): the small ones go back under, the socket and the heart are as they were, and the
     * sleepers creep back to their places, asleep (those that flowed together stay one until nobody is near).
     */
    static void fail(ServerLevel level, Lair lair, Live live, long now, String why) {
        for (MiniTremor mini : live.minis) {
            mini.sinkAway();
        }
        live.minis.clear();
        cracks(level, lair, live, -1);
        heartBeat(level, lair, 0);
        live.phase = Phase.ASLEEP;
        live.runner = null;
        live.wave = 0;
        Tremor.LOGGER.info("Lair #{}: the raid fails ({}); it sleeps again", lair.id, why);
        status(level, "worldlair: ASLEEP");
    }

    private static void status(ServerLevel level, String text) {
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            tremor.command.ScriptStatus.bar(player, text);
        }
    }

    // ---- the finale ----

    /** The big one goes after the raid's player in the cave this fast (blocks a tick, slower the heavier)... */
    static final double BIG_SPEED = 0.1;
    /** ...once it has risen, this long after the node came loose (ticks). */
    static final int RISE_TICKS = 60;
    /** The tunnel closes from below this fast (its points a tick), this long after the node is taken (ticks). */
    static final double CLOSE_SPEED = 0.12;
    static final int CLOSE_GRACE = 40;
    /** A block closing the tunnel slides in out of the wall over this many ticks. */
    static final int SLIDE_TICKS = 5;
    /** The node left lying this long, the tunnel begins to close all the same (ticks). */
    static final int LOOSE_WAIT = 30 * 20;
    /** The big one sinks away over this many ticks once it is all over. */
    static final int SINK_TICKS = 80;
    /** What marks the node a lair let go: the lair's id, in the item's custom data. */
    static final String NODE_TAG = "tremor_lair";

    /** Who was taken into the trial by a lair, and which (a win there still gives them the node). */
    private static final Map<UUID, Integer> CAUGHT = new HashMap<>();
    /** Who a lair is putting into the trial this moment ({@link #taking}). */
    private static final Set<UUID> TAKING = new HashSet<>();

    /**
     * Whether a lair in the world is putting {@code player} into the trial now: no pool of the old kind stays where
     * it took them ({@code Lairs.taken}); the lair is the place.
     */
    public static boolean taking(ServerPlayer player) {
        return TAKING.contains(player.getUUID());
    }

    /** Who won the trial they were taken into by a lair: a node waits for them once they are home. */
    private static final Set<UUID> REWARDED = new HashSet<>();

    /** A block sliding in to close the tunnel. */
    private record Slide(ServerLevel level, BlockPos pos, BlockState state, Display.BlockDisplay shown, long at) {
    }

    private static final List<Slide> SLIDES = new ArrayList<>();

    /**
     * The sleepers are one: it rises, the big one. The small ones go back into it; the socket breaks apart and the
     * node comes loose, jumping out onto the floor.
     */
    static void rise(ServerLevel level, Lair lair, Live live, long now) {
        SleeperEntity big = null;
        for (SleeperEntity s : live.sleepers) {
            if (!s.isRemoved() && s.keeper == null && (big == null || s.mass() > big.mass())) {
                big = s;
            }
        }
        if (big == null) {
            fail(level, lair, live, now, "no sleeper left to rise");
            return;
        }
        for (SleeperEntity s : live.sleepers) {
            if (s != big && !s.isRemoved() && s.keeper == null) {
                flow(level, lair, s, big, now); // whatever had not come in yet comes in at once
            }
        }
        big.setLook(SleeperEntity.RISEN);
        live.big = big;
        for (MiniTremor mini : live.minis) {
            mini.sinkAway();
        }
        live.minis.clear();
        cracks(level, lair, live, -1);
        for (int[] s : live.shape.socket) {
            crumble(level, at(lair, s[0], s[1], s[2]));
        }
        BlockPos heart = heart(lair);
        crumble(level, heart);
        ItemEntity node = new ItemEntity(level, heart.getX() + 0.5, heart.getY() + 0.3, heart.getZ() + 0.5, node(lair));
        ServerPlayer runner = live.runner == null ? null : level.getServer().getPlayerList().getPlayer(live.runner);
        double tx = runner == null ? 0 : runner.getX() - heart.getX() - 0.5, tz = runner == null ? 0
                : runner.getZ() - heart.getZ() - 0.5, td = Math.max(1e-3, Math.hypot(tx, tz));
        node.setDeltaMovement(tx / td * 0.22, 0.34, tz / td * 0.22); // out of the socket, toward its player
        node.setPickUpDelay(10);
        node.setUnlimitedLifetime();
        level.addFreshEntity(node);
        live.node = node;
        level.playSound(null, big.getX(), big.getY(), big.getZ(), tremor.sound.TremorSounds.RAGE.get(),
                SoundSource.HOSTILE, 3.0F, 0.5F);
        level.playSound(null, heart, tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 2.5F, 0.5F);
        live.phase = Phase.LOOSE;
        live.looseAt = now;
        Tremor.LOGGER.info("Lair #{}: the sleepers are one (mass {}) and it rises; the node comes loose", lair.id,
                big.mass());
        status(level, "worldlair: LOOSE");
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
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(NODE_TAG, lair.id));
        return stack;
    }

    static boolean isNode(ItemStack stack, int id) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return stack.is(TremorBlocks.NODE_ITEM.get()) && data != null && data.copyTag().getInt(NODE_TAG) == id;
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

    /** The node of lair {@code id} out of {@code player}'s hands, back into the ground; whether they had it. */
    static boolean takeNode(ServerPlayer player, int id) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (isNode(stack, id)) {
                stack.shrink(1);
                return true;
            }
        }
        if (isNode(player.containerMenu.getCarried(), id)) {
            player.containerMenu.getCarried().shrink(1);
            return true;
        }
        return false;
    }

    /**
     * After the rise: the big one goes for the player in the cave; once they hold the node (or it has lain long
     * enough), the tunnel closes from below behind them; caught by either, the Depth takes them; out at the top, they
     * have it.
     */
    private static void finale(ServerLevel level, Lair lair, Live live, long now) {
        ServerPlayer player = runner(level, lair, live);
        if (player == null) {
            // Dead or gone with the node loose or in hand: the creature keeps it.
            if (live.node != null && !live.node.isRemoved()) {
                tremor.entity.Belly.keep(level, live.node.getItem().copy(), null);
                live.node.discard();
            }
            over(level, lair, live, now, "its player is gone, dead or far; the node goes back into the ground", false);
            return;
        }
        if (now % 40 == 0 && live.big != null) {
            level.playSound(null, live.big.getX(), live.big.getY(), live.big.getZ(),
                    tremor.sound.TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 1.5F, 0.5F);
        }
        double[] in = tunnel(lair, live, player);
        boolean cave = inCave(lair, live, player);
        if (chase(level, lair, live, player, cave)) {
            caught(level, lair, live, player, now, "the big one has them in the cave");
            return;
        }
        if (live.phase == Phase.LOOSE && (holds(player, lair.id) || now - live.looseAt >= LOOSE_WAIT)) {
            live.phase = Phase.ESCAPE;
            live.escapeAt = now;
            live.closeOrder = closeOrder(level, lair, live);
            Tremor.LOGGER.info("Lair #{}: {} has the node; the tunnel closes behind them", lair.id,
                    player.getGameProfile().getName());
            status(level, "worldlair: ESCAPE");
        }
        if (live.phase != Phase.ESCAPE) {
            return;
        }
        double front = Math.max(0, now - live.escapeAt - CLOSE_GRACE) * CLOSE_SPEED;
        close(level, lair, live, front, now);
        if (!cave && in[1] <= 3.5 && front >= in[0] + 0.6) {
            caught(level, lair, live, player, now, "the tunnel closed on them");
        } else if (!cave && (in[0] >= live.shape.tunnel.size() - 2 && in[1] <= 3.5
                || in[1] > 3.5 && player.getY() > lair.y + live.shape.height + 3)) {
            Tremor.LOGGER.info("Lair #{}: {} is out with {}", lair.id, player.getGameProfile().getName(),
                    holds(player, lair.id) ? "the node" : "nothing");
            over(level, lair, live, now, "out", true);
            status(level, "worldlair: OUT");
        }
    }

    /** Whether {@code player} stands in the cave (not the tunnel, not outside it). */
    static boolean inCave(Lair lair, Live live, ServerPlayer player) {
        int cx = (int) Math.floor(player.getX()) - lair.x, cz = (int) Math.floor(player.getZ()) - lair.z;
        int y = (int) Math.floor(player.getY() + 0.1) - lair.y;
        return live.shape.cave(cx, y, cz) || live.shape.cave(cx, y + 1, cz);
    }

    /**
     * The big one a step after {@code player}: in the cave toward them, and with them in the tunnel to its foot;
     * returns whether it has them.
     */
    static boolean chase(ServerLevel level, Lair lair, Live live, ServerPlayer player, boolean cave) {
        SleeperEntity big = live.big;
        if (big == null || big.isRemoved() || big.look() != SleeperEntity.RISEN) {
            return false;
        }
        double gx, gz;
        if (cave) {
            gx = player.getX();
            gz = player.getZ();
        } else {
            double[] foot = live.shape.tunnel.get(0);
            gx = lair.x + foot[0] + 0.5;
            gz = lair.z + foot[2] + 0.5;
        }
        if (big.level().getGameTime() - live.looseAt < RISE_TICKS) {
            return false; // still rising
        }
        move(lair, live, big, gx, gz, BIG_SPEED * tremor.core.behavior.Mass.speedScale(big.mass()));
        double reach = 1.0 + 0.4 * Math.sqrt(big.mass());
        return cave && Math.hypot(big.getX() - player.getX(), big.getZ() - player.getZ()) <= reach
                && Math.abs(player.getY() - big.getY()) <= 4;
    }

    /**
     * The tunnel's own cells (not the cave's) under the meadow round its hole, in the order the closing takes them:
     * from below, each point's lowest first. What the tunnel's top cut out of the air over the ground stays air.
     */
    static List<long[]> closeOrder(ServerLevel level, Lair lair, Live live) {
        LairShape shape = live.shape;
        live.top = rim(level, lair, shape)[1];
        List<long[]> order = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : shape.tunnelAir.entrySet()) {
            int[] c = LairShape.cell(e.getKey());
            if (!shape.cave(c[0], c[1], c[2]) && lair.y + c[1] < live.top) {
                order.add(new long[]{e.getKey(), e.getValue(), c[1]});
            }
        }
        order.sort((a, b) -> a[1] != b[1] ? Long.compare(a[1], b[1]) : Long.compare(a[2], b[2]));
        return order;
    }

    /** The tunnel closes up to point {@code front}: each of its cells below that slides shut, but where someone is. */
    static void close(ServerLevel level, Lair lair, Live live, double front, long now) {
        while (live.closed < live.closeOrder.size() && live.closeOrder.get(live.closed)[1] < front) {
            int[] c = LairShape.cell(live.closeOrder.get(live.closed++)[0]);
            BlockPos pos = at(lair, c[0], c[1], c[2]);
            if (!level.getBlockState(pos).isAir() || !level.getEntitiesOfClass(net.minecraft.world.entity.player.Player.class,
                    new net.minecraft.world.phys.AABB(pos)).isEmpty()) {
                continue;
            }
            slide(level, pos, now, pos.getY() == live.top - 1);
        }
    }

    /** One cell of the tunnel slides shut: the wall beside it swells into it (a display of the block), then is real. */
    static void slide(ServerLevel level, BlockPos pos, long now, boolean surface) {
        net.minecraft.core.Direction from = null;
        BlockState state = TremorBlocks.OILED_STONE.get().defaultBlockState();
        for (net.minecraft.core.Direction d : new net.minecraft.core.Direction[]{net.minecraft.core.Direction.NORTH,
                net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST,
                net.minecraft.core.Direction.DOWN, net.minecraft.core.Direction.UP}) {
            BlockPos n = pos.relative(d);
            BlockState there = level.getBlockState(n);
            if (there.isCollisionShapeFullBlock(level, n) && !there.hasBlockEntity() && natural(there) && !there.isAir()) {
                from = d;
                // Grass grows only on the top: under it the ground is dirt.
                state = there.is(Blocks.GRASS_BLOCK) && !surface ? Blocks.DIRT.defaultBlockState() : there;
                break;
            }
        }
        Display.BlockDisplay shown = new Display.BlockDisplay(EntityType.BLOCK_DISPLAY, level);
        shown.setPos(pos.getX(), pos.getY(), pos.getZ());
        CompoundTag tag = shown.saveWithoutId(new CompoundTag());
        tag.put("block_state", NbtUtils.writeBlockState(state));
        float ox = from == null ? 0 : from.getStepX() * 0.75F, oy = from == null ? -0.75F : from.getStepY() * 0.75F,
                oz = from == null ? 0 : from.getStepZ() * 0.75F;
        tag.put("transformation", transformation(0.5F + ox - 0.35F, 0.5F + oy - 0.35F, 0.5F + oz - 0.35F, 0.7F));
        shown.load(tag);
        shown.addTag(tremor.entity.Devour.TAG); // saved mid-way, it does not come back
        level.addFreshEntity(shown);
        SLIDES.add(new Slide(level, pos, state, shown, now));
        if (level.random.nextInt(4) == 0) {
            level.playSound(null, pos, state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8F, 0.6F);
        }
    }

    /** The closing blocks slide into place (smoothly on the clients) and are real once there. */
    private static void slides() {
        SLIDES.removeIf(s -> {
            if (s.shown.isRemoved()) {
                return true;
            }
            long now = s.level.getGameTime();
            if (now == s.at + 1) {
                CompoundTag tag = s.shown.saveWithoutId(new CompoundTag());
                tag.put("transformation", transformation(0, 0, 0, 1));
                tag.putInt("interpolation_duration", SLIDE_TICKS);
                tag.putInt("start_interpolation", 0);
                s.shown.load(tag);
            }
            if (now >= s.at + 1 + SLIDE_TICKS) {
                s.shown.discard();
                if (s.level.getBlockState(s.pos).isAir() && s.level.getEntitiesOfClass(
                        net.minecraft.world.entity.player.Player.class, new net.minecraft.world.phys.AABB(s.pos)).isEmpty()) {
                    s.level.setBlock(s.pos, s.state, FLAGS);
                }
                return true;
            }
            return false;
        });
    }

    /** A display's transformation: its block moved by {@code x, y, z} and scaled by {@code scale}. */
    private static CompoundTag transformation(float x, float y, float z, float scale) {
        CompoundTag t = new CompoundTag();
        t.put("translation", floats(x, y, z));
        t.put("left_rotation", floats(0, 0, 0, 1));
        t.put("right_rotation", floats(0, 0, 0, 1));
        t.put("scale", floats(scale, scale, scale));
        return t;
    }

    private static net.minecraft.nbt.ListTag floats(float... values) {
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (float v : values) {
            list.add(net.minecraft.nbt.FloatTag.valueOf(v));
        }
        return list;
    }

    /**
     * Caught ({@code why}): the node goes back into the ground with them, and the trial takes them, the whole of it
     * (the wasteland, on into the Depth), as a lair's pool and the shards' ritual do; a win there still gives them the
     * node. If the trial cannot take them now, they keep it and are let go.
     */
    static void caught(ServerLevel level, Lair lair, Live live, ServerPlayer player, long now, String why) {
        boolean had = takeNode(player, lair.id);
        TAKING.add(player.getUUID());
        boolean taken = tremor.wasteland.Wasteland.enter(player, null, true);
        TAKING.remove(player.getUUID());
        if (taken) {
            CAUGHT.put(player.getUUID(), lair.id);
            Tremor.LOGGER.info("Lair #{}: {} is caught ({}); the trial takes them", lair.id,
                    player.getGameProfile().getName(), why);
            status(level, "worldlair: CAUGHT");
        } else {
            if (had) {
                player.getInventory().placeItemBackInInventory(node(lair));
            }
            Tremor.LOGGER.info("Lair #{}: {} is caught ({}), but the trial cannot take them now: let go", lair.id,
                    player.getGameProfile().getName(), why);
        }
        over(level, lair, live, now, why, false);
    }

    /**
     * The raid is over ({@code why}): the tunnel closes all the way up, the big one sinks away, the stain draws back;
     * the place is spent and cleansed of tremors for a long while.
     */
    static void over(ServerLevel level, Lair lair, Live live, long now, String why, boolean shut) {
        if (live.closeOrder == null) {
            live.closeOrder = closeOrder(level, lair, live);
            live.escapeAt = now - CLOSE_GRACE;
        }
        if (!shut) {
            // Whoever the trial took comes back where they were taken: what is still open of the tunnel stays open.
            live.closeOrder = new ArrayList<>(live.closeOrder.subList(0, live.closed));
        }
        live.phase = Phase.CLOSING;
        live.overAt = now;
        if (live.big != null && !live.big.isRemoved()) {
            live.big.setLook(SleeperEntity.SINKING);
        }
        for (MiniTremor mini : live.minis) {
            mini.sinkAway();
        }
        lair.spent = true;
        lair.cleansedUntil = now + (long) (TremorConfig.COMMON.worldLair.cleansedDays.get() * 24000);
        WorldLairData.get(level).setDirty();
        Tremor.LOGGER.info("Lair #{}: the raid is over ({}); cleansed for {} days", lair.id, why,
                TremorConfig.COMMON.worldLair.cleansedDays.get());
    }

    /** After the raid: the tunnel closes on up to the top, faster; the big one is gone once sunk. */
    private static void closing(ServerLevel level, Lair lair, Live live, long now) {
        double front = (now - live.overAt) * CLOSE_SPEED * 2 + Math.max(0, live.overAt - live.escapeAt - CLOSE_GRACE)
                * CLOSE_SPEED;
        close(level, lair, live, front, now);
        if (live.big != null && now - live.overAt >= SINK_TICKS) {
            live.big.discard();
            live.big = null;
        }
        if (live.closed >= live.closeOrder.size() && live.big == null) {
            live.phase = Phase.SPENT;
            for (SleeperEntity s : live.sleepers) {
                s.discard();
            }
            live.sleepers.clear();
            Tremor.LOGGER.info("Lair #{}: shut and spent", lair.id);
        }
    }

    /** The run of {@code player} in the trial is over: taken there by a lair and {@code won}, a node waits for them. */
    public static void trialOver(ServerPlayer player, boolean won) {
        Integer id = CAUGHT.remove(player.getUUID());
        if (id != null && won) {
            REWARDED.add(player.getUUID());
            Tremor.LOGGER.info("Lair #{}: {} won the trial it took them into: the node is theirs", id,
                    player.getGameProfile().getName());
        }
    }

    /** Each winner, once home (out of the trial, alive), gets the node. */
    private static void reward(net.minecraft.server.MinecraftServer server) {
        REWARDED.removeIf(id -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || tremor.wasteland.Wasteland.is(player.level())
                    || tremor.depth.Depth.is(player.level())) {
                return false;
            }
            player.getInventory().placeItemBackInInventory(tremor.block.NodeBlock.item(0));
            Tremor.LOGGER.info("World lairs: {} is home and has the node", player.getGameProfile().getName());
            return true;
        });
    }

    /** Natural tremors come into a cleansed place: they sink away, as at a lair a win cleansed. */
    private static void cleanse(ServerLevel level) {
        for (tremor.entity.TremorRuntime runtime : tremor.entity.TremorManager.runtimes(level)) {
            tremor.entity.TremorEntity entity = runtime.entity();
            if (entity == null || entity.leaving() || entity.absorbed() || entity.frenzy() || !entity.aiEnabled()
                    || !entity.natural()) {
                continue;
            }
            tremor.core.math.Vec3 at = entity.crawler().position();
            if (!mayRise(level, at.x(), at.z())) {
                entity.setLeaving(true);
                runtime.stop();
                Tremor.LOGGER.info("Tremor #{} came into a lair or a place its raid cleansed: it sinks away",
                        entity.instance());
            }
        }
    }

    // ---- the signs over it ----

    /** Patches of withered grass over the cave, and sags in the ground: this many each, at most. */
    static final int PATCHES = 6, SAGS = 3;
    /** The oil seeps into the caves round a lair: this many streaks at most, looked for this many times. */
    static final int SEEPS = 8, SEEP_TRIES = 4000;

    /**
     * What shows over a new lair: here and there over the cave the grass withers (coarse dirt and podzol where it
     * was, a dead bush in place of a plant), the ground sags a block in a few ragged hollows, and in the caves round it
     * the oil seeps out in black streaks down their walls. All of the ground's own stuff, nothing built touched.
     */
    static void signs(ServerLevel level, Lair lair, LairShape shape, Set<Long> air, Random random) {
        int reach = shape.radius + 6;
        int patches = 0, sags = 0;
        for (int i = 0; i < 40 && (patches < PATCHES || sags < SAGS); i++) {
            double a = random.nextDouble() * 2 * Math.PI, d = random.nextDouble() * reach;
            int x = lair.x + (int) Math.round(d * Math.cos(a)), z = lair.z + (int) Math.round(d * Math.sin(a));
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
        int box = shape.radius + 24;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < SEEP_TRIES && seeps < SEEPS; i++) {
            int dx = random.nextInt(2 * box + 1) - box, dz = random.nextInt(2 * box + 1) - box,
                    dy = random.nextInt(32) - 16;
            pos.set(lair.x + dx, lair.y + dy, lair.z + dz);
            if (air.contains(LairShape.key(dx, dy, dz)) || !level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)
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

    /** A player puts a block into a lair's air (its cave or its tunnel): the lair will eat it once its raid is on. */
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
                    && live.shape.air(pos.getX() - lair.x, pos.getY() - lair.y, pos.getZ() - lair.z)) {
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

    /** Whether any lair of {@code level} lies asleep with its sleepers out, listening. */
    public static boolean listens(ServerLevel level) {
        Map<Integer, Live> lives = LIVE.get(level.dimension());
        return lives != null && lives.values().stream().anyMatch(l -> l.phase == Phase.ASLEEP && !l.sleepers.isEmpty());
    }

    /** Whether a sound at {@code pos} is near enough a listening lair. */
    public static boolean wants(ServerLevel level, net.minecraft.world.phys.Vec3 pos) {
        Map<Integer, Live> lives = LIVE.get(level.dimension());
        if (lives == null) {
            return false;
        }
        for (Live live : lives.values()) {
            Lair lair = lair(level, live.id);
            if (lair != null && live.phase == Phase.ASLEEP && !live.sleepers.isEmpty()
                    && pos.distanceTo(new net.minecraft.world.phys.Vec3(lair.x + 0.5, lair.y + 2, lair.z + 0.5))
                    <= live.shape.reach + 16) {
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
        if (lives == null || player == null || vibration.mob() || player.isSpectator() || player.isCreative()) {
            return;
        }
        long now = level.getGameTime();
        tremor.core.hearing.HearingParams params = TremorConfig.COMMON.hearingParams();
        tremor.world.LevelVoxelView view = null;
        for (Live live : lives.values()) {
            Lair lair = lair(level, live.id);
            if (lair == null || live.phase != Phase.ASLEEP) {
                continue;
            }
            for (SleeperEntity s : live.sleepers) {
                if (s.isRemoved() || s.keeper != null || now - s.stirredAt < STIR_AGAIN) {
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
                    live.minis.removeIf(MiniTremor::isRemoved);
                    if (live.minis.size() < ASLEEP_MINIS) {
                        mini(level, lair, live, s, player, 1);
                    }
                    Tremor.LOGGER.info("Lair #{}: a sleeper hears {} ({}, {} heard): it stirs", lair.id,
                            player.getGameProfile().getName(), vibration.event(),
                            String.format(Locale.ROOT, "%.2f", heard));
                }
            }
        }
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
                        .then(Commands.literal("sleeper").executes(ctx -> go(ctx, "sleeper")))
                        .then(Commands.literal("tunnel").then(Commands.argument("point", IntegerArgumentType.integer(0, 400))
                                .executes(ctx -> goTunnel(ctx, IntegerArgumentType.getInteger(ctx, "point"))))))
                .then(Commands.literal("raid").executes(WorldLairs::raidCommand))
                .then(Commands.literal("skip").then(Commands.argument("seconds", IntegerArgumentType.integer(0, 3600))
                        .executes(ctx -> skip(ctx, IntegerArgumentType.getInteger(ctx, "seconds")))))
                .then(Commands.literal("reset").executes(WorldLairs::reset))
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
            // Over the meadow past the hole, looking back down into it.
            double[] out = shape.tunnel.get(Math.max(0, shape.tunnel.size() - 2)), in = shape.tunnel.get(
                    Math.max(0, shape.tunnel.size() - 6));
            double hx = lair.x + out[0] + 0.5, hz = lair.z + out[2] + 0.5, ax = out[0] - in[0], az = out[2] - in[2],
                    d = Math.max(1e-3, Math.hypot(ax, az));
            x = hx + ax / d * 6;
            z = hz + az / d * 6;
            y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z)) + 5;
            float yaw = (float) Math.toDegrees(Math.atan2(-(hx - x), hz - z));
            player.teleportTo(level, x, y, z, yaw, 42);
            return 1;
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

    /** The raid of the nearest lair begins with the player's, as their touch would begin it. */
    private static int raidCommand(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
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

    /** The raid's clock of the nearest lair runs on by {@code seconds}. */
    private static int skip(CommandContext<CommandSourceStack> ctx, int seconds) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Live live = nearestLive(ctx, player, new Lair[1]);
        if (live == null || live.phase != Phase.RAID && live.phase != Phase.FINALE) {
            return 0;
        }
        live.skip += seconds * 20L;
        ctx.getSource().sendSuccess(() -> Component.literal("The raid at " + raidTicks(live,
                player.serverLevel().getGameTime()) / 20 + " s"), true);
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
        return 1;
    }

    /**
     * A spent lair as it was (for tests): its tunnel open again, its socket and heart back, asleep, no longer cleansed;
     * its sleepers come back once nobody is near.
     */
    static void restore(ServerLevel level, Lair lair, Live live) {
        SLIDES.removeIf(slide -> {
            slide.shown().discard();
            return true;
        });
        for (long k : live.shape.tunnelAir.keySet()) {
            int[] c = LairShape.cell(k);
            BlockPos pos = at(lair, c[0], c[1], c[2]);
            if (!level.getBlockState(pos).isAir() && carvable(level, pos, level.getBlockState(pos))) {
                level.setBlock(pos, Blocks.CAVE_AIR.defaultBlockState(), FLAGS);
            }
        }
        Random random = new Random(SeedMix.of(lair.seed, 0xCA7E));
        for (int[] s : live.shape.socket) {
            level.setBlock(at(lair, s[0], s[1], s[2]), random.nextInt(3) == 0 ? TremorBlocks.LAIR_VEIN.get()
                    .defaultBlockState() : TremorBlocks.OILED_STONE.get().defaultBlockState(), FLAGS);
        }
        level.setBlock(heart(lair), TremorBlocks.LAIR_HEART.get().defaultBlockState(), FLAGS);
        forget(live);
        live.big = null;
        live.node = null;
        live.closeOrder = null;
        live.closed = 0;
        live.overAt = 0;
        live.phase = Phase.ASLEEP;
        lair.spent = false;
        lair.cleansedUntil = 0;
        WorldLairData.get(level).setDirty();
        Tremor.LOGGER.info("Lair #{} restored by command", lair.id);
    }

    /** To point {@code point} of the nearest lair's tunnel (counted from the cave), facing up it: a run up by steps. */
    private static int goTunnel(CommandContext<CommandSourceStack> ctx, int point) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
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
        int i = Math.min(point, shape.tunnel.size() - 1);
        double[] p = shape.tunnel.get(i), n = shape.tunnel.get(Math.min(i + 1, shape.tunnel.size() - 1));
        float yaw = (float) Math.toDegrees(Math.atan2(-(n[0] - p[0]), n[2] - p[2]));
        player.teleportTo(level, lair.x + p[0] + 0.5, lair.y + Math.floor(p[1]) + 0.1, lair.z + p[2] + 0.5,
                i + 1 < shape.tunnel.size() ? yaw : player.getYRot(), 10);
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
                    "Lair #%d at %d %d %d: %s, %d sleepers out (masses %s), %d small ones%s", lair.id, lair.x,
                    lair.y, lair.z,
                    live != null ? live.phase.name().toLowerCase(Locale.ROOT) : lair.spent ? "spent" : "asleep",
                    live == null ? 0 : live.sleepers.size(), live == null ? "-" : live.sleepers.stream()
                            .filter(s -> s.keeper == null).map(s -> String.valueOf(s.mass()))
                            .collect(java.util.stream.Collectors.joining(",")),
                    live == null ? 0 : live.minis.size(),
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
