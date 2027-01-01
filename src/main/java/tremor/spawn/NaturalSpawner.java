package tremor.spawn;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.TickEvent;
import tremor.Tremor;
import tremor.awakening.AwakeningManager;
import tremor.config.TremorConfig;
import tremor.core.behavior.SmoothStart;
import tremor.core.behavior.SpawnRules;
import tremor.core.behavior.SurfacePicker;
import tremor.core.graph.SurfaceGraph;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;
import tremor.entity.ResonanceArrows;
import tremor.entity.TremorEntity;
import tremor.entity.TremorManager;
import tremor.entity.TremorRuntime;
import tremor.entity.TremorSavedData;
import tremor.sound.TremorSounds;
import tremor.world.LevelVoxelView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * Natural spawn of the entity (SPEC 11). Event handlers are registered on the game bus by {@link tremor.Tremor};
 * server thread only.
 * <p>
 * In each level of the configured dimensions every player gets a spawn check every {@code checkIntervalSeconds},
 * the players spread over that time, the first check {@code graceSeconds} after the player entered the level
 * ({@link CheckSchedule}). A check rolls only for a living player in survival or adventure mode, outside peaceful
 * difficulty (unless allowed), with no entity within {@code spawn.distanceBetween} (horizontally; the level may have several,
 * one for each part of the world where players are), fewer than {@code spawn.tremorsAtOnce} in the level, no Awakening
 * running within the spacing ({@link AwakeningManager#runsNear}: it would take a new entity at once), and past the
 * pauses around the player ({@link #pauseLeft}): the cooldown after a natural one left within the spacing and the long
 * pause after an Awakening ended within it. With the
 * probability {@link SpawnRules#chance} for the player's {@link #conditions} it spawns a natural entity on a surface
 * point {@code minDistance}..{@link #maxDistance} away that the player sees or will pass
 * ({@link SurfacePicker#spawnPoint}, the player's way from {@link Heading}), outside the {@link #protection} zones.
 * A point the player only sees must lie in the player's view distance: the server keeps chunks loaded beyond it,
 * which the client does not draw. The point search runs only after a successful roll; it reads only loaded chunks,
 * through a fresh {@link SurfaceGraph} that is dropped afterwards.
 * <p>
 * With {@code spawn.smoothStart} the entity is young in a young world ({@link SmoothStart}): no spawn point lies above
 * the height it has risen to ({@link #youngCeiling}), a player above it gets a {@link #sign} in place of a roll's
 * spawn, and one that comes up is {@link TremorEntity#young young}: reluctant to climb above that height
 * ({@link #reluctance}).
 * <p>
 * Spawns are logged at INFO, failed checks (and why) at DEBUG, a too narrow distance band ({@link #maxDistance}) as a
 * warning.
 */
public final class NaturalSpawner {
    /** Light level below which the player is in the dark (SPEC 11 "темнота"). */
    private static final int DARK_LIGHT = 7;
    /** Height below which the player is deep (SPEC 11 "глубина"). */
    private static final int DEEP_BELOW_Y = 0;

    /**
     * Least width of the distance band, blocks: the candidates are voxel centres, so a band much narrower than a voxel
     * holds hardly any.
     */
    private static final double MIN_DISTANCE_BAND = 1;

    private static final int TICKS_PER_SECOND = SharedConstants.TICKS_PER_SECOND;

    private static final Map<ResourceKey<Level>, LevelChecks> LEVELS = new HashMap<>();
    /** The configured dimension list parsed last, and its ids. */
    private static List<? extends String> dimensionList;
    private static Set<ResourceLocation> dimensionIds = Set.of();
    /** The configured distances last warned about as a too narrow band, so that each such setting is logged once. */
    private static double warnedMin = Double.NaN, warnedMax = Double.NaN;

    /** The check schedule of a level, kept with the level so that it never outlives that instance. */
    private record LevelChecks(ServerLevel level, CheckSchedule schedule) {
    }

    /**
     * What a point search found (pick null if nothing), the way ahead, protection and view distance (chunks; 0 while
     * the player has no chunks) it used, how long it took.
     */
    private record Search(SurfacePicker.SpawnPick pick, Heading heading, SpawnProtection protection, int viewDistance,
                          double millis) {
    }

    /**
     * The result of {@link #spawnNow}.
     *
     * @param entity  the spawned entity, or null if none was
     * @param message what happened, for the player
     */
    public record Outcome(TremorEntity entity, String message) {
    }

    private NaturalSpawner() {
    }

    /** Not while the game is frozen ({@code /tick freeze}): the schedules wait. */
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.level instanceof ServerLevel level) || tremor.TremorSwitch.off(level)) {
            return;
        }
        TremorConfig.Spawn config = TremorConfig.COMMON.spawn;
        List<ServerPlayer> players = level.players();
        if (!config.enabled.get() || players.isEmpty() || !allowed(level)) {
            // Forgets the players: whoever comes (back) gets a grace.
            LEVELS.remove(level.dimension());
            return;
        }
        LevelChecks checks = LEVELS.get(level.dimension());
        if (checks == null || checks.level() != level) {
            checks = new LevelChecks(level, new CheckSchedule());
            LEVELS.put(level.dimension(), checks);
        }
        CheckSchedule schedule = checks.schedule();
        long now = level.getGameTime();
        int interval = config.checkIntervalSeconds.get() * TICKS_PER_SECOND;
        int grace = config.graceSeconds.get() * TICKS_PER_SECOND;
        for (ServerPlayer player : players) {
            if (schedule.due(player.getUUID(), now, interval, grace)) {
                Vec3 feet = feet(player);
                check(level, player, feet, schedule.swapPosition(player.getUUID(), feet), now);
            }
        }
        if (schedule.size() > players.size()) {
            Set<UUID> present = new HashSet<>();
            for (ServerPlayer player : players) {
                present.add(player.getUUID());
            }
            schedule.retain(present);
        }
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            LevelChecks checks = LEVELS.get(level.dimension());
            if (checks != null && checks.level() == level) {
                LEVELS.remove(level.dimension());
            }
        }
    }

    /**
     * {@code /tremor spawn natural}: the spawn point search for the player at once and, if it finds one, a natural
     * entity there. Ignores the chance, the pauses, the game mode, the difficulty, the dimension list, the number of
     * entities and one within {@code spawn.distanceBetween} of the point (it is replaced, as by {@code /tremor spawn}); the
     * distances, the protection zones and the view distance apply, and so does the smooth start: a player above the
     * height the young entity has risen to gets its {@link #sign} instead.
     */
    public static Outcome spawnNow(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        double ceiling = youngCeiling(level);
        if (player.getY() > ceiling) {
            return new Outcome(null, String.format(Locale.ROOT, "The tremor is young (day %.1f): it comes up only to "
                    + "y %.0f yet, so %s gets a sign instead: %s", days(level), ceiling, player.getScoreboardName(),
                    sign(level, player, ceiling)));
        }
        Vec3 feet = feet(player);
        LevelChecks checks = LEVELS.get(level.dimension());
        Vec3 previous = checks != null && checks.level() == level
                ? checks.schedule().lastPosition(player.getUUID()) : null;
        Search search = search(level, player, feet, previous == null ? null : feet.sub(previous));
        SpawnRules.Conditions conditions = conditions(level, player);
        String chance = String.format(Locale.ROOT, "chance per check here %.3f (%s)", chance(conditions),
                names(conditions));
        SurfacePicker.SpawnPick pick = search.pick();
        if (pick == null) {
            TremorConfig.Spawn config = TremorConfig.COMMON.spawn;
            return new Outcome(null, String.format(Locale.ROOT,
                    "No spawn point: none of %d candidates %.0f-%.0f blocks away is a surface you see%s "
                            + "(view distance %d chunks; way from %s; %d protected zones of %.0f blocks); %s; "
                            + "search %.2f ms",
                    config.attempts.get(), config.minDistance.get(), maxDistance(),
                    search.heading().direction() != null ? " or will pass" : "", search.viewDistance(),
                    search.heading().source().id(), search.protection().size(), search.protection().radius(), chance,
                    search.millis()));
        }
        BlockPos pos = blockPos(pick.node());
        TremorEntity entity = TremorManager.spawn(level, pos, true);
        if (entity == null) {
            return new Outcome(null, "Found " + pos.toShortString() + ", but it is no surface node any more");
        }
        entity.setYoung(Double.isFinite(ceiling));
        entity.setBorn(bornMass(player));
        return new Outcome(entity, String.format(Locale.ROOT,
                "Tremor #%d%s spawned naturally at %s, %.1f blocks away (%s; way from %s); %s; search %.2f ms%s",
                entity.instance(), big(entity), pos.toShortString(), pick.position().distance(feet), seen(pick),
                search.heading().source().id(), chance, search.millis(), young(ceiling)));
    }

    /**
     * Ticks left at {@code x, z} of the natural spawn pause of {@code kind} ({@link SpawnPauses}): after a natural
     * entity left within {@link TremorManager#REGION} ({@code spawn.cooldownSeconds}), or after an Awakening ended within it
     * (SPEC 9: the entity went deep, a long cooldown; {@code awakening.cooldownSeconds}); 0 if there is none.
     */
    public static long pauseLeft(ServerLevel level, double x, double z, SpawnPauses.Kind kind) {
        return TremorSavedData.get(level).pauses().left(kind, x, z, TremorManager.REGION,
                level.getGameTime(), pauseTicks(kind));
    }

    /** How long a pause of {@code kind} lasts (ticks); a third of it in horror mode. */
    private static long pauseTicks(SpawnPauses.Kind kind) {
        return (long) (kind == SpawnPauses.Kind.LEFT ? TremorConfig.COMMON.spawn.cooldownSeconds.get()
                : TremorConfig.COMMON.awakening.cooldownSeconds.get()) * TICKS_PER_SECOND / horror();
    }

    /**
     * How many times as often the entity comes: {@link #HORROR} in horror mode (spawn.horror, the owner, 2026-11-25/26:
     * a mode for content makers, not for long survival, just the entity coming more often), else 1. Its nights bring
     * more ({@link tremor.entity.NightEvents}).
     */
    static int horror() {
        return TremorConfig.COMMON.spawn.horror.get() ? HORROR : 1;
    }

    static final int HORROR = 3;

    /**
     * For the debug probe ({@code tremor.debug.DebugProbe}): whether the natural spawn checks of {@code player} roll
     * now and at what chance, or why not.
     */
    public static String describe(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!allowed(level)) {
            return "Natural spawn: off in this dimension";
        }
        String skipped = skipReason(level, player, level.getGameTime());
        if (skipped != null) {
            return "Natural spawn: none (" + skipped + ")";
        }
        SpawnRules.Conditions conditions = conditions(level, player);
        double ceiling = youngCeiling(level);
        return String.format(Locale.ROOT, "Natural spawn: chance %.3f every %d s (%s)%s%s", chance(conditions),
                TremorConfig.COMMON.spawn.checkIntervalSeconds.get(), names(conditions), young(ceiling),
                player.getY() > ceiling ? ", only signs here" : "");
    }

    /** One due check of a player at {@code now}; {@code previous} is where it was at the last one (or null). */
    private static void check(ServerLevel level, ServerPlayer player, Vec3 feet, Vec3 previous, long now) {
        String skipped = skipReason(level, player, now);
        if (skipped != null) {
            debug(level, player, skipped);
            return;
        }
        SpawnRules.Conditions conditions = conditions(level, player);
        double chance = chance(conditions);
        double roll = ThreadLocalRandom.current().nextDouble();
        if (roll >= chance) {
            debug(level, player, String.format(Locale.ROOT, "rolled %.3f, chance %.3f (%s)", roll, chance,
                    names(conditions)));
            return;
        }
        double ceiling = youngCeiling(level);
        if (player.getY() > ceiling) {
            Tremor.LOGGER.info(String.format(Locale.ROOT, "The young tremor in %s (day %.1f, up to y %.0f) gives %s a "
                    + "sign: %s", level.dimension().location(), days(level), ceiling, player.getScoreboardName(),
                    sign(level, player, ceiling)));
            return;
        }
        Search search = search(level, player, feet, previous == null ? null : feet.sub(previous));
        SurfacePicker.SpawnPick pick = search.pick();
        if (pick == null) {
            debug(level, player, String.format(Locale.ROOT,
                    "no spawn point (chance %.3f; view distance %d chunks; way from %s; %d protected zones), "
                            + "search %.2f ms", chance, search.viewDistance(), search.heading().source().id(),
                    search.protection().size(), search.millis()));
            return;
        }
        BlockPos pos = blockPos(pick.node());
        TremorEntity entity = TremorManager.spawn(level, pos, true, false);
        if (entity == null) {
            debug(level, player, "spawn point " + pos.toShortString() + " is no surface node any more");
            return;
        }
        entity.setYoung(Double.isFinite(ceiling));
        entity.setBorn(bornMass(player));
        Tremor.LOGGER.info(String.format(Locale.ROOT,
                "Tremor #%d%s spawned naturally in %s at %s, %.1f blocks from %s (%s; way from %s); chance %.3f (%s), "
                        + "search %.2f ms%s", entity.instance(), big(entity), level.dimension().location(), pos.toShortString(),
                pick.position().distance(feet), player.getScoreboardName(), seen(pick),
                search.heading().source().id(), chance, names(conditions), search.millis(), young(ceiling)));
    }

    /** How heavy the one coming for {@code player} is ({@link tremor.core.behavior.Growth#bornMass}). */
    private static int bornMass(ServerPlayer player) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return tremor.core.behavior.Growth.bornMass(tremor.entity.GrowthLevels.of(player), random.nextDouble(),
                random.nextDouble());
    }

    /** {@code  of mass <n>}, or nothing for one of mass 1. */
    private static String big(TremorEntity entity) {
        return entity.mass() > 1 ? " of mass " + entity.mass() : "";
    }

    /**
     * The smooth start ({@code spawn.smoothStart}, {@link SmoothStart}): the highest y the entity comes up at by itself
     * in {@code level} now, by the world's day; +infinity while the option is off or the entity is grown.
     */
    public static double youngCeiling(Level level) {
        return TremorConfig.COMMON.spawn.smoothStart.get()
                ? SmoothStart.ceiling(days(level), level.getMinBuildHeight()) : Double.POSITIVE_INFINITY;
    }

    /**
     * How much of a sound from height {@code y} reaches {@code entity}: one that came up young
     * ({@link TremorEntity#young}) hears what is above the height the entity has risen to at
     * {@link SmoothStart#RELUCTANCE} of its loudness; nothing else holds it there.
     */
    public static double reluctance(Level level, TremorEntity entity, double y) {
        return entity.young() && y > youngCeiling(level) ? SmoothStart.RELUCTANCE : 1;
    }

    /** The world's day with its fraction, as F3 counts days (the Nether and the End share the overworld's time). */
    private static double days(Level level) {
        return (double) level.getDayTime() / Level.TICKS_PER_DAY;
    }

    /** {@code ; young, up to y <ceiling>}, or nothing while the entity is grown. */
    private static String young(double ceiling) {
        return Double.isFinite(ceiling) ? String.format(Locale.ROOT, "; young, up to y %.0f", ceiling) : "";
    }

    /**
     * A sign of the young entity in place of its coming, for {@code player} above the height {@code ceiling} it has
     * risen to (the lead: "сначала давать только признаки (гул, дрожь под ногами, звуки снизу)"): a low rumble from
     * straight below ({@link SmoothStart#signDepth}), heard by whoever is near; and once that height is near
     * ({@link SmoothStart#trembles}), the ground trembles under the player if they stand on it: the small ring of a
     * pulse runs out from the block under their feet. Then natural spawns around pause as after one left. Returns
     * what it was, for the log.
     */
    private static String sign(ServerLevel level, ServerPlayer player, double ceiling) {
        double depth = SmoothStart.signDepth(player.getY(), ceiling);
        level.playSound(null, player.getX(), player.getY() - depth, player.getZ(), TremorSounds.RUMBLE.get(),
                SoundSource.HOSTILE, SmoothStart.SIGN_VOLUME, SmoothStart.SIGN_PITCH);
        boolean trembles = SmoothStart.trembles(player.getY(), ceiling) && player.onGround();
        if (trembles) {
            BlockPos under = player.getOnPos();
            ResonanceArrows.pulse(level, new Vec3(under.getX() + 0.5, under.getY() + 0.5, under.getZ() + 0.5),
                    Vec3.UNIT_Y);
        }
        TremorSavedData.get(level).signGiven(player.getX(), player.getZ(), level.getGameTime());
        return String.format(Locale.ROOT, "a rumble %.0f blocks below%s", depth,
                trembles ? ", the ground trembling" : "");
    }

    /** Why the player's check does not roll, or null if it does. */
    private static String skipReason(ServerLevel level, ServerPlayer player, long now) {
        if (!player.isAlive()) {
            return "dead";
        }
        if (player.isSpectator()) {
            return "spectator";
        }
        if (player.isCreative()) {
            return "creative mode";
        }
        TremorConfig.Spawn config = TremorConfig.COMMON.spawn;
        if (level.getDifficulty() == Difficulty.PEACEFUL && !config.allowPeaceful.get()) {
            return "peaceful difficulty";
        }
        double spacing = config.distanceBetween.get();
        List<TremorRuntime> runtimes = TremorManager.runtimes(level);
        for (TremorRuntime runtime : runtimes) {
            TremorEntity entity = runtime.entity();
            double away = entity == null ? Double.POSITIVE_INFINITY
                    : TremorManager.horizontal(entity, player.getX(), player.getZ());
            if (away < spacing) {
                return String.format(Locale.ROOT, "tremor #%d is %.0f blocks away (spawn.distanceBetween %.0f)",
                        entity.instance(), away, spacing);
            }
        }
        int most = tremor.config.Difficulty.current().maxTremors(config.maxEntities.get());
        if (runtimes.size() >= most) {
            return String.format(Locale.ROOT, "%d tremors in the dimension (at most %d: spawn.tremorsAtOnce %d and the "
                    + "difficulty)", runtimes.size(), most, config.maxEntities.get());
        }
        if (AwakeningManager.runsNear(level, player.getX(), player.getZ(), spacing)) {
            return String.format(Locale.ROOT, "an Awakening runs within %.0f blocks", spacing);
        }
        int minY = config.minY.get(), maxY = config.maxY.get(), reach = config.verticalRange.get();
        if (player.getY() + reach < minY || player.getY() - reach > maxY) {
            return String.format(Locale.ROOT, "no spawn point between y %d and %d within %d blocks of the player "
                    + "(spawn.minY, spawn.maxY)", minY, maxY, reach);
        }
        TremorSavedData.get(level).forgetPausesOver(now, pauseTicks(SpawnPauses.Kind.LEFT),
                pauseTicks(SpawnPauses.Kind.AWAKENING));
        long left = pauseLeft(level, player.getX(), player.getZ(), SpawnPauses.Kind.LEFT);
        if (left > 0) {
            return String.format(Locale.ROOT, "cooldown after a tremor left or gave a sign within %.0f blocks, %.0f s "
                    + "left", spacing, (double) left / TICKS_PER_SECOND);
        }
        long deep = pauseLeft(level, player.getX(), player.getZ(), SpawnPauses.Kind.AWAKENING);
        if (deep > 0) {
            return String.format(Locale.ROOT, "gone deep after an Awakening within %.0f blocks, %.0f s left",
                    spacing, (double) deep / TICKS_PER_SECOND);
        }
        return null;
    }

    /**
     * What holds for the player (SPEC 11: "Предпочтения: пещеры, темнота, глубина, ночь"), at the block of the eyes:
     * <ul>
     *   <li>cave: no sky visible ({@code canSeeSky}: full sky light) and below both the
     *   {@link Heightmap.Types#MOTION_BLOCKING_NO_LEAVES} surface (no leaves) and the
     *   {@link Heightmap.Types#OCEAN_FLOOR} (no fluids). Sky light alone counts a tree crown (leaves dim it) or water
     *   as a roof; the height maps alone a glass roof.</li>
     *   <li>dark: the light (block light or sky light, the sky darkened by time and weather) below
     *   {@value #DARK_LIGHT}, as for monster spawning;</li>
     *   <li>deep: feet below y = {@value #DEEP_BELOW_Y};</li>
     *   <li>night: {@link Level#isNight()} (a thunderstorm darkens the sky enough to count, as for beds), only out of
     *   a cave: under the ground night means nothing (the user: deep in a dark cave at night it was 60% a roll).</li>
     * </ul>
     */
    private static SpawnRules.Conditions conditions(ServerLevel level, ServerPlayer player) {
        BlockPos eye = BlockPos.containing(player.getEyePosition());
        boolean cave = underground(level, eye);
        boolean dark = level.getMaxLocalRawBrightness(eye) < DARK_LIGHT;
        boolean deep = player.getY() < DEEP_BELOW_Y;
        return new SpawnRules.Conditions(cave, dark, deep, !cave && level.isNight());
    }

    /** Whether {@code pos} is under the ground, as the cave condition says ({@link #conditions}). */
    public static boolean underground(ServerLevel level, BlockPos pos) {
        int roof = Math.min(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()),
                level.getHeight(Heightmap.Types.OCEAN_FLOOR, pos.getX(), pos.getZ()));
        return !level.canSeeSky(pos) && pos.getY() < roof;
    }

    /**
     * Whether a spawn point at {@code pos} is in a cave: under the ground, where no light of the sky reaches (the light
     * of the sky leaks in sideways under an overhang or a tree, whatever the time; the user saw a tremor appear there
     * at night when darkness was the test).
     */
    private static boolean inCave(ServerLevel level, BlockPos pos) {
        return level.getBrightness(LightLayer.SKY, pos) == 0 && underground(level, pos);
    }

    private static double chance(SpawnRules.Conditions conditions) {
        TremorConfig.Spawn config = TremorConfig.COMMON.spawn;
        return SpawnRules.chance(tremor.config.Difficulty.current().spawnChance(config.baseChance.get() * horror()), conditions,
                new SpawnRules.Multipliers(
                config.caveMultiplier.get(), config.darkMultiplier.get(), config.deepMultiplier.get(),
                config.nightMultiplier.get()));
    }

    /**
     * The spawn point search for the player at {@code feet} ({@link SurfacePicker#spawnPoint}), over a fresh graph
     * of the loaded terrain. The way ahead is the {@link Heading} from the motion of the last move packet, the
     * {@code displacement} since the last check (null if unknown) and the direction the player faces. Besides the
     * protection zones, a candidate outside the player's view distance ({@link #inView}) is allowed only if the
     * player {@link Heading#passes} it, and then it does not count as visible even if the server's line of sight
     * reaches it.
     */
    private static Search search(ServerLevel level, ServerPlayer player, Vec3 feet, Vec3 displacement) {
        long start = System.nanoTime();
        TremorConfig.Spawn config = TremorConfig.COMMON.spawn;
        // The server knows a player's motion only from its positions: the last tick's move.
        Heading heading = Heading.of(vec(player.position().subtract(player.xo, player.yo, player.zo)), displacement,
                vec(net.minecraft.world.phys.Vec3.directionFromRotation(0, player.getYRot())));
        SpawnProtection protection = protection(level);
        View view = View.of(player);
        double halfWidth = config.routeHalfWidth.get();
        boolean sky = level.dimensionType().hasSkyLight(); // the Nether, the End: neither applies
        boolean cavesOnly = sky && config.undergroundOnly.get(), darkOnly = sky && config.darkOnly.get();
        int minY = config.minY.get();
        double maxY = Math.min(config.maxY.get(), youngCeiling(level)); // young: not above the height it has risen to
        Predicate<Vec3> allowed = p -> p.y() >= minY && p.y() <= maxY && protection.test(p)
                && tremor.lair.Lairs.mayRise(level, p.x(), p.z()) // not in a place a win cleansed
                && tremor.lair.WorldLairs.mayRise(level, p.x(), p.z()) // nor in a lair, nor where its raid cleansed
                && (inView(view, p) || heading.passes(feet, p, halfWidth))
                && (!cavesOnly || inCave(level, BlockPos.containing(p.x(), p.y() + 0.5, p.z())))
                && (!darkOnly || Monster.isDarkEnoughToSpawn(level, BlockPos.containing(p.x(), p.y() + 0.5, p.z()),
                level.getRandom()));
        SurfaceGraph graph = new SurfaceGraph(new LevelVoxelView(level), TremorConfig.COMMON.maxDiveDepth.get(),
                TremorConfig.COMMON.minGroundWidth.get(), TremorConfig.COMMON.cavesOnly(level));
        SurfacePicker.SpawnPick pick = SurfacePicker.spawnPoint(graph, feet, vec(player.getEyePosition()),
                heading.direction(), config.minDistance.get(), maxDistance(), halfWidth, config.verticalRange.get(),
                allowed, ThreadLocalRandom.current(), config.attempts.get());
        if (pick != null && pick.visible() && !inView(view, pick.position())) {
            pick = new SurfacePicker.SpawnPick(pick.node(), pick.position(), false, pick.nearRoute());
        }
        int viewDistance = view.distance();
        return new Search(pick, heading, protection, viewDistance, (System.nanoTime() - start) / 1e6);
    }

    /**
     * Whether {@code p} is in a chunk the player's client draws: within the view distance the server sends chunks to
     * it for (the client's render distance, at most the server's view distance), as the client's
     * {@link View#contains} test. The server keeps chunks loaded beyond it.
     */
    private static boolean inView(View view, Vec3 p) {
        return view.contains(SectionPos.blockToSectionCoord(p.x()), SectionPos.blockToSectionCoord(p.z()));
    }

    /**
     * The chunks a player's client draws (1.20.1 has no {@code ChunkTrackingView}): around the section the server last
     * sent chunks for, within the distance it sends them in (the server's view distance, plus one as {@code ChunkMap}
     * keeps it).
     */
    private record View(int x, int z, int distance) {
        static View of(ServerPlayer player) {
            SectionPos at = player.getLastSectionPos();
            return new View(at.x(), at.z(), Mth.clamp(player.server.getPlayerList().getViewDistance() + 1, 3, 33));
        }

        /** As {@code ChunkMap.isChunkInRange} of 1.20.1. */
        boolean contains(int chunkX, int chunkZ) {
            long dx = Math.max(0, Math.abs(chunkX - x) - 1);
            long dz = Math.max(0, Math.abs(chunkZ - z) - 1);
            long far = Math.max(0, Math.max(dx, dz) - 1);
            long near = Math.min(dx, dz);
            long limit = distance - 1;
            return near * near + far * far <= limit * limit;
        }
    }

    /**
     * The configured maximum distance, at least {@value #MIN_DISTANCE_BAND} more than the minimum; a smaller one is
     * logged as a warning, once per setting.
     */
    private static double maxDistance() {
        TremorConfig.Spawn config = TremorConfig.COMMON.spawn;
        double min = config.minDistance.get(), max = config.maxDistance.get();
        if (max >= min + MIN_DISTANCE_BAND) {
            return max;
        }
        if (min != warnedMin || max != warnedMax) {
            warnedMin = min;
            warnedMax = max;
            Tremor.LOGGER.warn("Config spawn.maxDistance {} is less than spawn.minDistance {} + {}: {} is used", max,
                    min, MIN_DISTANCE_BAND, min + MIN_DISTANCE_BAND);
        }
        return min + MIN_DISTANCE_BAND;
    }

    /**
     * The zones no natural spawn point may lie in (SPEC 11): around the world spawn point in the overworld (where a
     * player without a bed respawns), and around the respawn point (bed, respawn anchor) in this dimension of every
     * player online.
     */
    private static SpawnProtection protection(ServerLevel level) {
        SpawnProtection protection = new SpawnProtection(TremorConfig.COMMON.spawn.protectionRadius.get());
        if (protection.radius() > 0) {
            if (level.dimension().equals(Level.OVERWORLD)) {
                protect(protection, level.getSharedSpawnPos());
            }
            for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
                BlockPos respawn = player.getRespawnPosition();
                if (respawn != null && level.dimension().equals(player.getRespawnDimension())) {
                    protect(protection, respawn);
                }
            }
        }
        return protection;
    }

    private static void protect(SpawnProtection protection, BlockPos pos) {
        protection.add(pos.getX() + 0.5, pos.getZ() + 0.5);
    }

    /**
     * Whether a stalactite crawler may come naturally near {@code player}: on the tremor's own terms (the dimension
     * list, not on peaceful unless allowed, not to a player in creative or spectator mode).
     */
    public static boolean crawlerMayCome(ServerLevel level, ServerPlayer player) {
        return allowed(level) && !player.isSpectator() && !player.isCreative()
                && (level.getDifficulty() != Difficulty.PEACEFUL || TremorConfig.COMMON.spawn.allowPeaceful.get());
    }

    /** Whether {@code pos} lies out of the zones kept free of natural spawns ({@link #protection}). */
    public static boolean unprotected(ServerLevel level, BlockPos pos) {
        return protection(level).test(new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5));
    }

    /** Whether natural spawn is on in the level's dimension (the config list, parsed again when it changes). */
    private static boolean allowed(ServerLevel level) {
        List<? extends String> list = TremorConfig.COMMON.spawn.dimensions.get();
        if (list != dimensionList) {
            Set<ResourceLocation> ids = new HashSet<>();
            for (String id : list) {
                ResourceLocation location = ResourceLocation.tryParse(id);
                if (location != null) {
                    ids.add(location);
                }
            }
            dimensionIds = ids;
            dimensionList = list;
        }
        return dimensionIds.contains(level.dimension().location());
    }

    private static void debug(ServerLevel level, ServerPlayer player, String message) {
        if (Tremor.LOGGER.isDebugEnabled()) {
            Tremor.LOGGER.debug("No natural tremor spawn for {} in {}: {}", player.getScoreboardName(),
                    level.dimension().location(), message);
        }
    }

    /** {@code visible}, {@code near the way ahead}, or both. */
    private static String seen(SurfacePicker.SpawnPick pick) {
        return pick.visible() && pick.nearRoute() ? "visible, near the way ahead"
                : pick.visible() ? "visible" : "near the way ahead";
    }

    /** The conditions that hold, like {@code cave, dark}, or {@code none}. */
    private static String names(SpawnRules.Conditions c) {
        List<String> names = new ArrayList<>(4);
        if (c.cave()) {
            names.add("cave");
        }
        if (c.dark()) {
            names.add("dark");
        }
        if (c.deep()) {
            names.add("deep");
        }
        if (c.night()) {
            names.add("night");
        }
        return names.isEmpty() ? "none" : String.join(", ", names);
    }

    private static Vec3 feet(ServerPlayer player) {
        return vec(player.position());
    }

    private static Vec3 vec(net.minecraft.world.phys.Vec3 v) {
        return new Vec3(v.x, v.y, v.z);
    }

    private static BlockPos blockPos(long node) {
        return new BlockPos(VoxelPos.x(node), VoxelPos.y(node), VoxelPos.z(node));
    }
}
