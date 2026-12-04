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
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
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
            new ResourceLocation(Tremor.MODID, "lair"));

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

    public static void register(net.minecraftforge.eventbus.api.IEventBus game) {
        game.addListener(FarBeat::onServerTick);
        game.addListener((ServerStoppedEvent event) -> {
            CELLS.clear();
            NEXT.clear();
        });
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 20 != 13) {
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
        List<Found> known = living(level, player.getX(), player.getZ(), reach);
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

    /**
     * The living lairs known round {@code x, z} (those of the grid cells within {@code reach} and some, answered so far;
     * the cells not asked yet are asked now): the adopted (and chance-made) that are not won, as they are now, and the
     * grid's not adopted yet, as the seed makes them.
     */
    static List<Found> living(ServerLevel level, double x, double z, int reach) {
        List<Found> known = new ArrayList<>();
        List<Lair> lairs = WorldLairData.get(level).lairs();
        for (Lair lair : lairs) {
            int[] o = lair.won ? null : WorldLairs.outline(lair); // null while worked out off the thread
            if (o != null) {
                known.add(new Found(new BlockPos(lair.x, lair.y, lair.z), WorldLairs.at(lair, o[6], o[7], o[8])));
            }
        }
        for (Found f : grid(level, x, z, reach)) {
            // An adopted one is known by its mouth: as it is now (won, or its heart) and not as the seed made it.
            if (lairs.stream().noneMatch(l -> l.x == f.mouth().getX() && l.y == f.mouth().getY() && l.z == f.mouth().getZ())) {
                known.add(f);
            }
        }
        return known;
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
}
