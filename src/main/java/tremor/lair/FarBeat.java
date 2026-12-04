package tremor.lair;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import tremor.Tremor;
import tremor.config.TremorConfig;
import tremor.core.lair.FarBeatRules;
import tremor.core.math.SeedMix;
import tremor.lair.WorldLairData.Lair;

/**
 * The far beat underground: a player within {@code worldLair.beatReach} blocks of a living lair's heart hears now and
 * then one far heartbeat from its side ({@link FarBeatRules}), so that a lair can be walked toward from afar.
 * <p>
 * The lairs around a player are the structure set's few candidates (one a grid cell of 44x44 chunks), worked out from
 * the seed by the placement's formula; whether a lair really stands at one is asked once a cell, off the server's
 * thread, then remembered: the start chunk's saved data if it was generated (a chunk made before the mod has none),
 * else the structure's own test of that chunk, as the world's generation will run it (no terrain is generated or
 * loaded: it reads the noise). Lairs of {@link WorldLairData} (adopted, or formed by chance) are known as they are: a
 * won one is silent.
 */
public final class FarBeat {
    private static final ResourceKey<StructureSet> SET = ResourceKey.create(Registries.STRUCTURE_SET,
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "lair"));

    /** A lair a cell answered: its mouth and its heart; NONE when no lair stands there. */
    record Found(BlockPos mouth, BlockPos heart) {
    }

    private static final Found NONE = new Found(BlockPos.ZERO, BlockPos.ZERO);
    /** The grid cells asked (key: the cell's x, z), each once since the server started. */
    private static final Map<Long, CompletableFuture<Found>> CELLS = new HashMap<>();
    /** When each player's next beat is due (game time), and how many they have heard (for the seed). */
    private static final Map<UUID, long[]> NEXT = new HashMap<>();
    /** The worst time one cell's answer took (ns), for the note and the command. */
    static final AtomicLong WORST = new AtomicLong();

    private FarBeat() {
    }

    public static void register(net.neoforged.bus.api.IEventBus game) {
        game.addListener(FarBeat::onServerTick);
        game.addListener((ServerStoppedEvent event) -> {
            CELLS.clear();
            NEXT.clear();
        });
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 13) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(Level.OVERWORLD);
        int reach = TremorConfig.COMMON.worldLair.beatReach.get();
        if (level == null || reach <= 0) {
            return;
        }
        long now = level.getGameTime();
        for (ServerPlayer player : level.players()) {
            Found lair = nearest(level, player, reach);
            long[] next = NEXT.computeIfAbsent(player.getUUID(), k -> new long[2]);
            if (lair == null) {
                next[0] = 0; // the first beat comes a gap after one is in reach
                continue;
            }
            double distance = distance(player, lair);
            if (next[0] == 0) {
                next[0] = now + gap(level, player, next, distance, reach);
            }
            if (now >= next[0] && hears(level, player) && !silenced(level, player, reach)) {
                play(player, lair, distance, reach);
                next[0] = now + gap(level, player, next, distance, reach);
            }
        }
    }

    private static long gap(ServerLevel level, ServerPlayer player, long[] next, double distance, int reach) {
        return FarBeatRules.gapTicks(distance, reach, SeedMix.of(level.getSeed() ^ player.getUUID().getLeastSignificantBits(),
                next[1]++));
    }

    /** Under the ground (the creature's own test of a cave) at any hour, on the surface at night; never a spectator. */
    static boolean hears(ServerLevel level, ServerPlayer player) {
        return FarBeatRules.hears(level.dimension() == Level.OVERWORLD, player.isSpectator(),
                tremor.spawn.NaturalSpawner.underground(level, BlockPos.containing(player.getEyePosition())), level.isNight());
    }

    /**
     * A creature awake within {@code server.syncRange} blocks (160): as far as its own sounds reach the player, so they
     * are not confused with the beat; or an Awakening running as near.
     */
    static boolean creatureNear(ServerLevel level, ServerPlayer player) {
        double range = TremorConfig.COMMON.syncRange.get();
        for (tremor.entity.TremorRuntime runtime : tremor.entity.TremorManager.runtimes(level)) {
            var entity = runtime.entity();
            if (entity != null) {
                var at = entity.crawler().position();
                if (player.distanceToSqr(at.x(), at.y(), at.z()) <= range * range) {
                    return true;
                }
            }
        }
        return tremor.awakening.AwakeningManager.runsNear(level, player.getX(), player.getZ(), range);
    }

    /** A creature awake near ({@link #creatureNear}), or a raid on in a lair within {@code reach} (its waves, ticks, closing). */
    static boolean silenced(ServerLevel level, ServerPlayer player, int reach) {
        return FarBeatRules.silenced(creatureNear(level, player), WorldLairs.raiding(level, player.getX(), player.getZ(), reach));
    }

    private static double distance(ServerPlayer player, Found lair) {
        return Math.sqrt(player.distanceToSqr(Vec3.atCenterOf(lair.heart())));
    }

    /** One beat to {@code player} alone, a dozen blocks off along the line to the heart. */
    static void play(ServerPlayer player, Found lair, double distance, int reach) {
        Vec3 eye = player.getEyePosition(), heart = Vec3.atCenterOf(lair.heart());
        double[] at = FarBeatRules.source(eye.x, eye.y, eye.z, heart.x, heart.y, heart.z);
        float volume = FarBeatRules.volume(distance, reach);
        player.connection.send(new ClientboundSoundPacket(Holder.direct(tremor.sound.TremorSounds.FAR_BEAT.get()),
                SoundSource.HOSTILE, at[0], at[1], at[2], volume, 1.0F, player.getRandom().nextLong()));
        Tremor.LOGGER.info("Far beat to {}: the heart at {} is {} blocks off, {} ({}), volume {}", player.getGameProfile()
                .getName(), lair.heart().toShortString(), Math.round(distance), FarBeatRules.compass(heart.x - eye.x,
                heart.z - eye.z), FarBeatRules.relative(heart.x - eye.x, heart.z - eye.z, player.getYRot()), volume);
    }

    /**
     * The living lair whose heart is nearest {@code player} within {@code reach}, as far as it is known yet (a cell
     * still being asked counts once answered, a second or so later); null if none.
     */
    static Found nearest(ServerLevel level, ServerPlayer player, int reach) {
        List<Found> known = new ArrayList<>();
        List<Lair> lairs = WorldLairData.get(level).lairs();
        for (Lair lair : lairs) {
            int[] o = lair.won ? null : WorldLairs.outline(lair); // null while worked out off the thread
            if (o != null) {
                known.add(new Found(new BlockPos(lair.x, lair.y, lair.z), WorldLairs.at(lair, o[6], o[7], o[8])));
            }
        }
        for (Found f : grid(level, player.getX(), player.getZ(), reach)) {
            // An adopted one is known by its mouth: as it is now (won, or its heart) and not as the seed made it.
            if (lairs.stream().noneMatch(l -> l.x == f.mouth().getX() && l.y == f.mouth().getY() && l.z == f.mouth().getZ())) {
                known.add(f);
            }
        }
        Found best = null;
        double bestDistance = reach;
        for (Found f : known) {
            double d = distance(player, f);
            // Inside that lair (its ways, within 8 blocks: WorldLairs.inLair) or within 48 of its heart, it leads no more.
            if (FarBeatRules.within(d, reach) && d <= bestDistance && FarBeatRules.leads(d, WorldLairs.inLair(level,
                    f.mouth().getX(), f.mouth().getY(), f.mouth().getZ(), player.getX(), player.getY(), player.getZ()))) {
                best = f;
                bestDistance = d;
            }
        }
        return best;
    }

    /** The lairs of the grid cells near {@code x, z} answered so far; the cells not asked yet are asked now. */
    private static List<Found> grid(ServerLevel level, double x, double z, int reach) {
        List<Found> found = new ArrayList<>();
        var sets = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET);
        StructureSet set = sets.get(SET);
        if (set == null || set.structures().isEmpty()
                || !(set.placement() instanceof RandomSpreadStructurePlacement placement)) {
            return found; // taken out or changed by a datapack
        }
        Structure structure = set.structures().get(0).structure().value();
        long seed = level.getChunkSource().getGeneratorState().getLevelSeed();
        // A heart lies within some 9 chunks of its start (LairStructure.CHUNKS and its seal): a margin of 12.
        int margin = reach / 16 + 12, cx = Math.floorDiv((int) Math.floor(x), 16), cz = Math.floorDiv((int) Math.floor(z), 16);
        int s = placement.spacing();
        for (int i = Math.floorDiv(cx - margin, s); i <= Math.floorDiv(cx + margin, s); i++) {
            for (int j = Math.floorDiv(cz - margin, s); j <= Math.floorDiv(cz + margin, s); j++) {
                ChunkPos start = placement.getPotentialStructureChunk(seed, i * s, j * s);
                if (Math.abs(start.x - cx) > margin || Math.abs(start.z - cz) > margin) {
                    continue; // too far to matter; not asked
                }
                CompletableFuture<Found> answer = CELLS.computeIfAbsent(((long) i << 32) | (j & 0xFFFFFFFFL),
                        k -> ask(level, structure, placement, start));
                Found f = answer.getNow(null);
                if (f != null && f != NONE) {
                    found.add(f);
                }
            }
        }
        return found;
    }

    /** Whether a lair stands at {@code start}, asked off the server's thread: its saved chunk, else the structure's test. */
    private static CompletableFuture<Found> ask(ServerLevel level, Structure structure,
                                                RandomSpreadStructurePlacement placement, ChunkPos start) {
        var state = level.getChunkSource().getGeneratorState();
        if (!placement.isStructureChunk(state, start.x, start.z)) {
            return CompletableFuture.completedFuture(NONE); // a village too near: never one here
        }
        long begun = System.nanoTime();
        return level.getChunkSource().chunkMap.read(start).thenApplyAsync(saved -> {
            long working = System.nanoTime();
            Found f;
            CompoundTag tag = saved.orElse(null);
            boolean read = tag != null && ChunkStatus.byName(tag.getString("Status")).isOrAfter(ChunkStatus.STRUCTURE_STARTS);
            if (read) {
                CompoundTag lair = tag.getCompound("structures").getCompound("starts").getCompound(Tremor.MODID + ":lair");
                var children = lair.getList("Children", Tag.TAG_COMPOUND);
                f = children.isEmpty() ? NONE : found(new LairStructure.Piece(children.getCompound(0)));
            } else {
                var gen = level.getChunkSource().getGenerator();
                StructureStart made = structure.generate(level.registryAccess(), gen, gen.getBiomeSource(),
                        level.getChunkSource().randomState(), level.getStructureManager(), state.getLevelSeed(), start, 0,
                        level, structure.biomes()::contains);
                f = made.isValid() && made.getPieces().get(0) instanceof LairStructure.Piece p ? found(p) : NONE;
            }
            long took = System.nanoTime() - working;
            WORST.accumulateAndGet(took, Math::max);
            Tremor.LOGGER.info("Far beat: grid cell of chunk {} answered in {} ms of work, {} ms after it was asked ({}): {}",
                    start, took / 1_000_000, (System.nanoTime() - begun) / 1_000_000,
                    read ? "saved chunk" : "the structure's test", f == NONE ? "no lair" : "a lair, heart at "
                            + f.heart().toShortString());
            return f;
        }, net.minecraft.Util.backgroundExecutor()).exceptionally(e -> {
            Tremor.LOGGER.warn("Far beat: grid cell of chunk {} could not be answered", start, e);
            return NONE;
        });
    }

    private static Found found(LairStructure.Piece p) {
        int[] h = p.plan().shape().heartAt;
        return new Found(new BlockPos(p.x, p.y, p.z), new BlockPos(p.x + h[0], p.y + h[1], p.z + h[2]));
    }

    /** {@code /tremor lair beat}: the next beat now, for the caller, whatever the hour; where the lair is, in chat. */
    static int command(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        int reach = TremorConfig.COMMON.worldLair.beatReach.get();
        Found lair = level.dimension() == Level.OVERWORLD ? nearest(level, player, Math.max(reach, 1)) : null;
        if (lair == null) {
            ctx.getSource().sendFailure(Component.literal(reach <= 0 ? "The far beat is off (worldLair.beatReach 0)"
                    : "No living lair's heart known within " + reach + " blocks, past 48 of it and outside it (a cell just asked answers in a moment)"));
            return 0;
        }
        double distance = distance(player, lair);
        play(player, lair, distance, Math.max(reach, 1));
        long[] next = NEXT.computeIfAbsent(player.getUUID(), k -> new long[2]);
        next[0] = level.getGameTime() + gap(level, player, next, distance, Math.max(reach, 1)); // it counts as the beat
        Vec3 eye = player.getEyePosition();
        double dx = lair.heart().getX() + 0.5 - eye.x, dz = lair.heart().getZ() + 0.5 - eye.z;
        String text = String.format(java.util.Locale.ROOT,
                "Far beat: the heart is %d blocks off, %s (%s), %d blocks %s; heard on its own now: %s; worst cell answer %d ms of work",
                Math.round(distance), FarBeatRules.compass(dx, dz), FarBeatRules.relative(dx, dz, player.getYRot()),
                Math.abs(Math.round(lair.heart().getY() + 0.5 - eye.y)), lair.heart().getY() + 0.5 < eye.y ? "down" : "up",
                !hears(level, player) ? "no (on the surface by day)" : silenced(level, player, Math.max(reach, 1))
                        ? "no (a creature awake near, or a raid on)" : "yes", WORST.get() / 1_000_000);
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    /**
     * MOCK ONLY (part 2): the oil drops' look and cell for the client's {@code OilDrops} (single player: read across
     * from the integrated server): heart x, y, z, a seed of the lair's place, look (1 A, 2 B, 3 C), cell (blocks); null off.
     */
    public static volatile double[] mockDrops;

    /** {@code /tremor lair drops <off|a|b|c> [cell]}: the mock's marks round the nearest living lair. */
    static int drops(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx, int cell)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String look = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "look").toLowerCase(java.util.Locale.ROOT);
        int kind = "abc".indexOf(look) + 1;
        if (look.length() != 1 || kind == 0) {
            mockDrops = null;
            ctx.getSource().sendSuccess(() -> Component.literal("Oil drops off"), false);
            return 1;
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Found lair = nearest(player.serverLevel(), player, 1000);
        if (lair == null) {
            ctx.getSource().sendFailure(Component.literal("No living lair's heart known within 1000 blocks"));
            return 0;
        }
        double far = mockDrops != null ? mockDrops[6] : 48;
        mockDrops = new double[]{lair.heart().getX() + 0.5, lair.heart().getY(), lair.heart().getZ() + 0.5,
                SeedMix.of(lair.mouth().asLong(), 0xD209), kind, cell, far};
        ctx.getSource().sendSuccess(() -> Component.literal("Oil drops, look " + look.toUpperCase(java.util.Locale.ROOT)
                + ", one at most in " + cell + "x" + cell + " blocks, round the heart at " + lair.heart().toShortString()), false);
        return 1;
    }

    /** MOCK: 0..1 of {@code id}'s {@code k}th draw. */
    public static double unit(long id, long k) {
        return (SeedMix.of(id, k) >>> 11) * 0x1.0p-53;
    }

    /**
     * MOCK: the mark of grid cell {@code cx, cz} (cells of {@code cell} blocks) round a heart at {@code hx, hz}, or null:
     * {x, z, its angle toward the heart (a little off), its id as the raw bits of a double}. One at most a cell, within
     * 300 blocks of the heart, thicker toward it (most cells near it, about half at the edge). The same for everyone.
     */
    public static double[] mockMark(long seed, int cell, int cx, int cz, double hx, double hz) {
        long id = SeedMix.of(SeedMix.of(seed ^ cell, cx), cz);
        double x = (cx + unit(id, 1)) * cell, z = (cz + unit(id, 2)) * cell, toHeart = Math.hypot(hx - x, hz - z);
        if (toHeart > 300 || unit(id, 3) > 0.5 + 0.9 * (1 - toHeart / 300)) {
            return null;
        }
        return new double[]{x, z, Math.atan2(hz - z, hx - x) + (unit(id, 4) - 0.5) * 0.35, Double.longBitsToDouble(id)};
    }

    /** MOCK: {@code /tremor lair dropsfar <blocks>}: how far from the camera the marks are drawn (48; more from high up). */
    static int dropsFar(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx, int far) {
        double[] m = mockDrops;
        if (m != null) {
            double[] n = m.clone();
            n[6] = far;
            mockDrops = n;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Oil drops drawn within " + far + " blocks"), false);
        return 1;
    }

    /**
     * MOCK: {@code /tremor lair dropsgo <surface|cave|above|walk>}: to the nearest mark: three blocks beside it on the
     * ground, looking at it (its lean across the view); beside one on a cave floor; straight over one, 6 blocks up,
     * looking down with the lair to the screen's right; or high over a walk of 100 blocks from here toward the lair,
     * looking down, the walk left to right (the marks met within 8 blocks of it counted at both densities).
     */
    static int dropsGo(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx, String where)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        double[] m = mockDrops;
        if (m == null) {
            ctx.getSource().sendFailure(Component.literal("Oil drops off: /tremor lair drops a|b|c first"));
            return 0;
        }
        long seed = (long) m[3];
        int cell = (int) m[5];
        double hx = m[0], hz = m[2];
        if (where.equals("walk")) {
            double dx = hx - player.getX(), dz = hz - player.getZ(), d = Math.hypot(dx, dz);
            double ux = dx / d, uz = dz / d;
            // From 200 blocks off the heart, on the side the player is on, 100 blocks toward it.
            player.teleportTo(hx - ux * 200, player.getY(), hz - uz * 200);
            d = 200;
            double mx = player.getX() + ux * 50, mz = player.getZ() + uz * 50;
            StringBuilder met = new StringBuilder();
            for (int c : new int[]{48, 24}) {
                int count = 0;
                for (int cx = Math.floorDiv((int) mx - 70, c); cx <= Math.floorDiv((int) mx + 70, c); cx++) {
                    for (int cz = Math.floorDiv((int) mz - 70, c); cz <= Math.floorDiv((int) mz + 70, c); cz++) {
                        double[] k = mockMark(seed, c, cx, cz, hx, hz);
                        if (k == null) {
                            continue;
                        }
                        double along = (k[0] - player.getX()) * ux + (k[1] - player.getZ()) * uz;
                        double side = -(k[0] - player.getX()) * uz + (k[1] - player.getZ()) * ux;
                        if (along >= 0 && along <= 100 && Math.abs(side) <= 8) {
                            count++;
                        }
                        if (along >= -10 && along <= 110 && Math.abs(side) <= 25) { // for the plan of the walk
                            Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "Oil drops plan %d: %.1f %.1f %.3f",
                                    c, along, side, k[2] - Math.atan2(uz, ux)));
                        }
                    }
                }
                met.append(c).append("x").append(c).append(": ").append(count).append(" marks within 8 blocks; ");
            }
            float yaw = (float) Math.toDegrees(Math.atan2(-ux, uz)) - 90; // the lair to the screen's right
            int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    (int) Math.floor(mx), (int) Math.floor(mz));
            player.teleportTo(level, mx, ground + 52, mz, java.util.Set.of(), yaw, 90);
            String text = String.format(java.util.Locale.ROOT, "Over a walk of 100 blocks from %.0f to %.0f blocks off "
                    + "the heart, the lair to the right: %s", d, d - 100, met);
            Tremor.LOGGER.info("Oil drops: {}", text);
            ctx.getSource().sendSuccess(() -> Component.literal(text), false);
            return 1;
        }
        double best = Double.MAX_VALUE;
        double[] stand = null;
        for (int pass = 0; pass < 2 && stand == null; pass++) { // bare ground first (no grass over the mark), then any
        boolean bare = pass == 0;
        int r = 160 / cell + 1, pcx = Math.floorDiv((int) player.getX(), cell), pcz = Math.floorDiv((int) player.getZ(), cell);
        for (int cx = pcx - r; cx <= pcx + r; cx++) {
            for (int cz = pcz - r; cz <= pcz + r; cz++) {
                double[] k = mockMark(seed, cell, cx, cz, hx, hz);
                double d = k == null ? 0 : Math.hypot(k[0] - player.getX(), k[1] - player.getZ());
                if (k == null || d >= best || !level.isLoaded(BlockPos.containing(k[0], 0, k[1]))) {
                    continue;
                }
                double[] s = standBy(level, k, where, bare);
                if (s != null) {
                    best = d;
                    stand = s;
                }
            }
        }
        }
        if (stand == null) {
            ctx.getSource().sendFailure(Component.literal("No mark with a place to stand for " + where + " near"));
            return 0;
        }
        player.teleportTo(level, stand[0], stand[1], stand[2], java.util.Set.of(), (float) stand[3], (float) stand[4]);
        double[] s = stand;
        String text = String.format(java.util.Locale.ROOT, "By a mark (%s) at %.1f %.1f %.1f, %.0f blocks from the heart; "
                + "the lair lies %s", where, s[5], s[6], s[7], Math.hypot(hx - s[5], hz - s[7]),
                FarBeatRules.compass(hx - s[5], hz - s[7]));
        Tremor.LOGGER.info("Oil drops: {}", text);
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    /** Where to stand for a look at mark {@code k}: {x, y, z, yaw, pitch, the mark's x, y, z}, or null. */
    private static double[] standBy(ServerLevel level, double[] k, String where, boolean bare) {
        int x = (int) Math.floor(k[0]), z = (int) Math.floor(k[1]);
        int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int floor = Integer.MIN_VALUE;
        if (where.equals("cave")) {
            for (int y = top - 8; y > level.getMinBuildHeight() + 8 && floor == Integer.MIN_VALUE; y--) {
                BlockPos p = new BlockPos(x, y, z);
                if (open(level, p) && open(level, p.above()) && open(level, p.above(2))
                        && level.getBrightness(net.minecraft.world.level.LightLayer.SKY, p) == 0
                        && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP)
                        && flat(level, x, y, z, true, false)) {
                    floor = y;
                }
            }
        } else if (level.getBlockState(new BlockPos(x, top - 1, z)).isFaceSturdy(level, new BlockPos(x, top - 1, z),
                net.minecraft.core.Direction.UP) && level.getFluidState(new BlockPos(x, top, z)).isEmpty()) {
            floor = top;
        }
        if (floor == Integer.MIN_VALUE || !flat(level, x, floor, z, where.equals("cave"), bare)) {
            return null;
        }
        if (where.equals("above")) {
            // Looking straight down: the screen's top is where one faces; north up.
            return new double[]{k[0], floor + 6, k[1], 180, 90, k[0], floor, k[1]};
        }
        for (int i = 0; i < 8; i++) {
            // Beside it across its lean first, so the lean runs across the view.
            double a = k[2] + Math.PI / 2 + (i % 2 == 0 ? 1 : -1) * (i / 2) * Math.PI / 4 + (i % 2) * Math.PI;
            double sx = k[0] + 3 * Math.cos(a), sz = k[1] + 3 * Math.sin(a);
            for (int dy = 2; dy >= -2; dy--) {
                BlockPos feet = BlockPos.containing(sx, floor + dy, sz);
                if (open(level, feet) && open(level, feet.above()) && !open(level, feet.below())) {
                    double ex = k[0] - sx, ey = floor - (feet.getY() + 1.62), ez = k[1] - sz;
                    float yaw = (float) Math.toDegrees(Math.atan2(-ex, ez));
                    float pitch = (float) -Math.toDegrees(Math.atan2(ey, Math.hypot(ex, ez)));
                    return new double[]{sx, feet.getY(), sz, yaw, pitch, k[0], floor, k[1]};
                }
            }
        }
        return null;
    }

    /** Level ground round {@code x, z} (5 by 5 blocks, a step at most; under a roof, 3 by 3 of the same floor), for a clear picture. */
    private static boolean flat(ServerLevel level, int x, int floor, int z, boolean cave, boolean bare) {
        int r = cave ? 1 : 2;
        for (int i = -r; i <= r; i++) {
            for (int j = -r; j <= r; j++) {
                if (cave) {
                    BlockPos p = new BlockPos(x + i, floor, z + j);
                    if (!open(level, p) || !open(level, p.above()) || open(level, p.below())) {
                        return false;
                    }
                } else if (Math.abs(level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                        x + i, z + j) - floor) > 1 || bare && Math.abs(i) <= 1 && Math.abs(j) <= 1
                        && !level.getBlockState(new BlockPos(x + i, floor, z + j)).isAir()) {
                    return false; // leaves or a step; tall grass over it (it hides a mark: told in the note)
                }
            }
        }
        return true;
    }

    private static boolean open(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty() && level.getFluidState(p).isEmpty();
    }
}
