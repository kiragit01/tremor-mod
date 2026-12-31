package tremor.entity;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import tremor.Tremor;
import tremor.TremorSwitch;
import tremor.awakening.AwakeningManager;
import tremor.config.TremorConfig;
import tremor.core.behavior.NightEvent;
import tremor.core.behavior.Stage;
import tremor.core.behavior.Trait;
import tremor.core.graph.SurfaceGraph;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;
import tremor.lair.WorldLairs;
import tremor.spawn.NaturalSpawner;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The nights of horror mode ({@code spawn.horror}, {@link NightEvent}): every night in the overworld, at a moment between
 * dusk and midnight, one of the game's rare situations comes to each player, those within {@value #SHARED} blocks of
 * them share it. The situations are the game's own, only begun here:
 * <ul>
 *   <li>storm: a thunderstorm, a calm tremor 40 to 80 blocks off ({@link NaturalSpawner#spawnNow}) and a strike on
 *   open ground {@value #STRIKE_LEAST} to {@value #STRIKE_MOST} blocks from the player, which draws it there (the bolt
 *   is for show: heard as any, it lights no fire and hurts nobody); another one if the storm's own strikes drew it away
 *   meanwhile;</li>
 *   <li>procession: {@link Processions#start};</li>
 *   <li>mimic, patient: a hunting one with that trait, risen as the storm's, that goes from place to place
 *   {@value #LOOKS_LEAST} to {@value #LOOKS_MOST} blocks from the player, on its own side of them, until it hears them;
 *   it goes there and does as any.</li>
 * </ul>
 * What cannot begin here gives way to another of the player's round. One counts as seen once it came about near a player
 * ({@link #came}): lightning struck and the creature came there, a hill of the chain passes, a sound is played back, the
 * patient one lies in wait. The night of the last one and what was seen of the round are kept with the player
 * ({@link #KEY}, over a death too); those under way in memory. Off, nothing runs. Server thread only,
 * {@link #onLevelTick}; {@code /tremor night}.
 */
public final class NightEvents {
    /** Ticks between two looks at what is under way, and between two tries to begin tonight's. */
    private static final int EVERY = 20, TRY_EVERY = 200;
    /** Players this near the one it comes to (blocks) share it: a tremor hears no farther. */
    static final double SHARED = 96;
    /** What has not come about after this long (ticks: 4 min) came to nothing: it stays in the round. */
    private static final int GIVEN_UP = 4800;
    /** The storm lasts this long (ticks: 3 to 5 min); it strikes once the sky is dark, this long after, and again. */
    private static final int STORM_LEAST = 3600, STORM_MOST = 6000, STRIKE_SOONEST = 160, STRIKE_LATEST = 300;
    private static final int STRIKE_AGAIN = 600;
    /** The strike this far from the player, this far from the creature that is to hear it, and there it is this near. */
    private static final int STRIKE_LEAST = 16, STRIKE_MOST = 32, DRAWN_LEAST = 16, DRAWN_MOST = 90, DRAWN = 12;
    /** No storm for a player with more than this over their head up to the surface (blocks). */
    private static final int DEEP = 16;
    /** How far from the player the mimic and the patient one are sent to look (blocks), and how near is there. */
    private static final int LOOKS_LEAST = 10, LOOKS_MOST = 16, THERE = 4;
    /** It stays at such a place this long on average (seconds) if it hears nobody. */
    private static final int STAYS = 8;
    /** They come hunting: this much over its threshold. */
    private static final double ANGER = 10;
    /** Places tried for a strike, or to look at, in one go. */
    private static final int TRIES = 32;

    /** The player's persistent data: the day of the last one, and what they saw of their round. */
    private static final String KEY = "tremor_night", DAY = "day", SEEN = "seen";
    /** The day time at the last look: back by more than {@value #BACK} since ({@code /time set}), it is a new night. */
    private static long clock;
    private static final int BACK = 100;

    private static final class Night {
        final NightEvent event;
        final UUID player;
        final List<TremorEntity> creatures;
        final long day, since;
        /** When lightning strikes near the player next. */
        long strikeAt;
        /** Where lightning struck, or where the one that looks for the player is sent; null: not yet. */
        Vec3 place;
        /** Since when it looks for the player; and it is where it heard them: from there on it goes on as any. */
        long looks;
        boolean there;

        Night(NightEvent event, UUID player, List<TremorEntity> creatures, long day, long since, long strikeAt) {
            this.event = event;
            this.player = player;
            this.creatures = new ArrayList<>(creatures);
            this.day = day;
            this.since = since;
            this.looks = since;
            this.strikeAt = strikeAt;
        }
    }

    private static final List<Night> NIGHTS = new ArrayList<>();

    private NightEvents() {
    }

    public static void onLevelTick(LevelTickEvent.Post event) {
        boolean horror = TremorConfig.COMMON.spawn.horror.get();
        if (!horror && NIGHTS.isEmpty() || !(event.getLevel() instanceof ServerLevel level)
                || level.dimension() != Level.OVERWORLD || level.getGameTime() % EVERY != 0
                || !level.tickRateManager().runsNormally()) {
            return;
        }
        NIGHTS.removeIf(night -> over(level, night));
        long time = level.getDayTime();
        if (time < clock - BACK) {
            level.getServer().getPlayerList().getPlayers().forEach(p ->
                    p.getPersistentData().getCompound(KEY).remove(DAY));
        }
        clock = time;
        if (!horror || level.getGameTime() % TRY_EVERY != 0
                || !NightEvent.due(Math.floorMod(time, 24000L), NightEvent.moment(level.getSeed(), day(level)))) {
            return;
        }
        for (ServerPlayer player : List.copyOf(level.players())) {
            if (last(player) != day(level) && comesTo(level, player)) {
                start(level, player);
            }
        }
    }

    /** Whether one comes by itself to {@code player}: where a tremor would. */
    private static boolean comesTo(ServerLevel level, ServerPlayer player) {
        return TremorConfig.COMMON.spawn.enabled.get() && player.isAlive() && !player.isSleeping()
                && NaturalSpawner.crawlerMayCome(level, player) && player.getY() <= NaturalSpawner.youngCeiling(level);
    }

    /** Tonight's for {@code player} and whoever is near, now: what it is, or null if none of them can happen here. */
    static String start(ServerLevel level, ServerPlayer player) {
        List<List<NightEvent>> seen = near(level, vec(player), SHARED).stream().map(NightEvents::seen).toList();
        for (NightEvent event : NightEvent.order(seen, new Random(level.random.nextLong()))) {
            String what = start(level, player, event);
            if (what != null) {
                return what;
            }
        }
        return null;
    }

    /** {@code event} for {@code player} and whoever is near, now: what it is, or null if it cannot happen here. */
    static String start(ServerLevel level, ServerPlayer player, NightEvent event) {
        if (level.dimension() != Level.OVERWORLD || TremorSwitch.off(level) || TremorSwitch.peaceful(level)
                || WorldLairs.raiding(level, player.getX(), player.getZ())
                || AwakeningManager.runsNear(level, player.getX(), player.getZ(), SHARED)) {
            return null;
        }
        List<TremorEntity> creatures = switch (event) {
            case STORM -> storm(level, player);
            case PROCESSION -> Processions.start(level, player) == null ? List.of() : Processions.walkers();
            case MIMIC -> looking(level, player, Trait.MIMIC);
            case PATIENT -> TremorConfig.COMMON.ambush.enabled.get() ? looking(level, player, Trait.PATIENT) : List.of();
        };
        if (creatures.isEmpty()) {
            return null;
        }
        long now = level.getGameTime();
        NIGHTS.add(new Night(event, player.getUUID(), creatures, day(level), now,
                now + STRIKE_SOONEST + level.random.nextInt(STRIKE_LATEST - STRIKE_SOONEST)));
        List<ServerPlayer> sharing = near(level, vec(player), SHARED);
        sharing.forEach(p -> save(p, day(level), seen(p)));
        String what = String.format(Locale.ROOT, "%s for %s: %s", event.id(), names(sharing), creatures.stream()
                .map(c -> String.format(Locale.ROOT, "tremor #%d %.0f blocks off", c.instance(),
                        TremorManager.horizontal(c, player.getX(), player.getZ()))).collect(Collectors.joining(", ")));
        Tremor.LOGGER.info("A night's event: {}", what);
        return what;
    }

    /** A thunderstorm, and a calm tremor for its strike to draw; none where the weather stands still or deep down. */
    private static List<TremorEntity> storm(ServerLevel level, ServerPlayer player) {
        int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, player.getBlockX(), player.getBlockZ());
        if (!level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE) || surface - player.getY() > DEEP) {
            return List.of();
        }
        TremorEntity creature = NaturalSpawner.spawnNow(player).entity();
        if (creature == null) {
            return List.of();
        }
        level.setWeatherParameters(0, STORM_LEAST + level.random.nextInt(STORM_MOST - STORM_LEAST), true, true);
        return List.of(creature);
    }

    /** One with {@code trait}, hunting, to look for the player ({@link #look}). */
    private static List<TremorEntity> looking(ServerLevel level, ServerPlayer player, Trait trait) {
        TremorEntity creature = NaturalSpawner.spawnNow(player).entity();
        if (creature == null) {
            return List.of();
        }
        creature.setTrait(trait);
        TremorManager.byInstance(level, creature.instance()).setAnger(TremorConfig.COMMON.huntAt.get() + ANGER);
        return List.of(creature);
    }

    /** One under way goes on; whether it is over: come about near somebody, or come to nothing. */
    private static boolean over(ServerLevel level, Night night) {
        night.creatures.removeIf(c -> {
            TremorRuntime runtime = TremorManager.byInstance(level, c.instance());
            return runtime == null || runtime.entity() != c || c.leaving() || c.absorbed();
        });
        if (night.creatures.isEmpty() || level.getGameTime() - night.since > GIVEN_UP) {
            Tremor.LOGGER.info("A night's event, {}, came to nothing", night.event.id());
            return true;
        }
        if (level.getServer().getPlayerList().getPlayer(night.player) instanceof ServerPlayer player
                && player.level() == level) {
            switch (night.event) {
                case STORM -> strike(level, night, player);
                case MIMIC, PATIENT -> look(level, night, player);
                case PROCESSION -> {
                }
            }
        }
        for (TremorEntity creature : night.creatures) {
            List<ServerPlayer> who = came(level, night, creature)
                    ? near(level, creature.crawler().position(), night.event.near) : List.of();
            if (!who.isEmpty()) {
                who.forEach(p -> save(p, night.day, NightEvent.after(seen(p), night.event)));
                Tremor.LOGGER.info("A night's event, {}, came about near {}", night.event.id(), who.stream().map(p ->
                        p.getScoreboardName() + String.format(Locale.ROOT, " (%.0f blocks; seen of the round: %s)",
                                TremorManager.horizontal(creature, p.getX(), p.getZ()), NightEvent.write(seen(p))))
                        .collect(Collectors.joining(", ")));
                return true;
            }
        }
        return false;
    }

    /** Whether it has come about where {@code creature} is. */
    private static boolean came(ServerLevel level, Night night, TremorEntity creature) {
        TremorRuntime runtime = TremorManager.byInstance(level, creature.instance());
        return switch (night.event) {
            case STORM -> within(creature, night.place, DRAWN);
            case PROCESSION -> true; // wherever a hill of it goes by
            case MIMIC -> Mimic.played(creature);
            case PATIENT -> runtime.waitsPatiently();
        };
    }

    /** The storm's strike when it is time: on open ground near the player, of the places tried the creature's nearest. */
    private static void strike(ServerLevel level, Night night, ServerPlayer player) {
        if (level.getGameTime() < night.strikeAt || !level.isThundering()) {
            return;
        }
        BlockPos place = null;
        double nearest = DRAWN_MOST;
        for (int i = 0; i < TRIES; i++) {
            double angle = level.random.nextDouble() * 2 * Math.PI;
            double r = STRIKE_LEAST + level.random.nextDouble() * (STRIKE_MOST - STRIKE_LEAST);
            BlockPos at = Processions.open(level, player.getX() + Math.cos(angle) * r,
                    player.getZ() + Math.sin(angle) * r);
            double off = at == null ? 0
                    : TremorManager.horizontal(night.creatures.get(0), at.getX() + 0.5, at.getZ() + 0.5);
            if (off >= DRAWN_LEAST && off < nearest) {
                place = at;
                nearest = off;
            }
        }
        LightningBolt bolt = place == null ? null : EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(place));
            bolt.setVisualOnly(true); // heard as any other; no fire near what they built, nobody struck
            level.addFreshEntity(bolt);
            night.place = new Vec3(bolt.getX(), bolt.getY(), bolt.getZ());
            night.strikeAt = level.getGameTime() + STRIKE_AGAIN;
            Tremor.LOGGER.info(String.format(Locale.ROOT, "A night's event, storm: lightning strikes at %s, %.0f blocks "
                    + "from tremor #%d", place.toShortString(), nearest, night.creatures.get(0).instance()));
        }
    }

    /**
     * Sends the one that looks for the player on, a hunter all the way: to a place near them, and after a while to
     * another, never across them, until it has heard them; then to where it heard them. From there on it is as any that
     * lost somebody; calmed down with nothing come of it, it looks again.
     */
    private static void look(ServerLevel level, Night night, ServerPlayer player) {
        TremorEntity creature = night.creatures.get(0);
        TremorRuntime runtime = TremorManager.byInstance(level, creature.instance());
        if (night.there) {
            if (creature.stage() != Stage.DORMANT) {
                return;
            }
            night.there = false;
            night.place = null;
            night.looks = level.getGameTime();
        }
        double hunting = TremorConfig.COMMON.huntAt.get() + ANGER;
        if (creature.anger() < hunting) {
            runtime.setAnger(hunting); // with nobody heard it would calm down on the way
        }
        Vec3 feet = vec(player), body = creature.crawler().position();
        if (runtime.heardPlayerAt() >= night.looks) {
            night.place = runtime.aim();
            night.there = within(creature, night.place, THERE);
        } else if (night.place == null || !between(night.place.distance(feet))
                || within(creature, night.place, THERE) && level.random.nextInt(STAYS) == 0) {
            night.place = null;
            double side = Math.atan2(body.z() - feet.z(), body.x() - feet.x());
            for (int i = 0; i < TRIES && night.place == null; i++) {
                double angle = side + (level.random.nextDouble() * 2 - 1) * Math.PI / 3;
                double r = LOOKS_LEAST + level.random.nextDouble() * (LOOKS_MOST - LOOKS_LEAST);
                long node = runtime.snap(BlockPos.containing(feet.x() + Math.cos(angle) * r, feet.y(),
                        feet.z() + Math.sin(angle) * r));
                Vec3 place = node == SurfaceGraph.NO_NODE ? null : VoxelPos.center(node);
                night.place = place != null && between(place.distance(feet)) ? place : null;
            }
        }
        if (night.place != null && !night.there) {
            runtime.huntAt(night.place, (UUID) null, 0);
        }
    }

    /** Whether {@code creature} is within {@code blocks} of {@code place} (across); not where there is none. */
    private static boolean within(TremorEntity creature, Vec3 place, double blocks) {
        return place != null && TremorManager.horizontal(creature, place.x(), place.z()) <= blocks;
    }

    /** Whether a place {@code blocks} from the player is still one to look at, give or take a few steps of theirs. */
    private static boolean between(double blocks) {
        return blocks >= LOOKS_LEAST - 2 && blocks <= LOOKS_MOST + 6;
    }

    // ---- what a player has seen ----

    private static long day(ServerLevel level) {
        return Math.floorDiv(level.getDayTime(), 24000L);
    }

    /** The day of the last one {@code player} had; the least number if none. */
    private static long last(Player player) {
        CompoundTag data = player.getPersistentData().getCompound(KEY);
        return data.contains(DAY) ? data.getLong(DAY) : Long.MIN_VALUE;
    }

    /** What {@code player} has seen of their round, the first seen first. */
    private static List<NightEvent> seen(Player player) {
        return NightEvent.read(player.getPersistentData().getCompound(KEY).getString(SEEN));
    }

    private static void save(Player player, long day, List<NightEvent> seen) {
        CompoundTag data = new CompoundTag();
        data.putLong(DAY, day);
        data.putString(SEEN, NightEvent.write(seen));
        player.getPersistentData().put(KEY, data);
    }

    /** It goes with the player over a death (a new player entity). */
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag data = event.getOriginal().getPersistentData();
        if (data.contains(KEY)) {
            event.getEntity().getPersistentData().put(KEY, data.getCompound(KEY).copy());
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        NIGHTS.clear();
        clock = 0;
    }

    /** The players (not spectators) within {@code blocks} of {@code at}. */
    private static List<ServerPlayer> near(ServerLevel level, Vec3 at, double blocks) {
        return level.getPlayers(p -> !p.isSpectator() && p.distanceToSqr(at.x(), at.y(), at.z()) <= blocks * blocks);
    }

    private static String names(List<ServerPlayer> players) {
        return players.stream().map(ServerPlayer::getScoreboardName).collect(Collectors.joining(", "));
    }

    private static Vec3 vec(Player player) {
        return new Vec3(player.getX(), player.getY(), player.getZ());
    }

    // ---- the command ----

    /** {@code /tremor night [storm|procession|mimic|patient]}: tonight's now, or that one, at any hour. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal("night").executes(ctx -> run(ctx, null));
        for (NightEvent event : NightEvent.values()) {
            node.then(Commands.literal(event.id()).executes(ctx -> run(ctx, event)));
        }
        return node;
    }

    private static int run(CommandContext<CommandSourceStack> ctx, NightEvent event) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String what = event == null ? start(player.serverLevel(), player) : start(player.serverLevel(), player, event);
        if (what == null) {
            ctx.getSource().sendFailure(Component.literal("Nothing of the night can happen here now: it wants the "
                    + "overworld, not on peaceful, no raid or Awakening near, and ground for a creature 40 to 80 blocks "
                    + "off; the storm the weather running (doWeatherCycle) and you not deep in a cave; the procession "
                    + "the open sky over you and a living lair 40 to 160 blocks off"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Now " + what), false);
        return 1;
    }
}
