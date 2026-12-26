package tremor.awakening;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import tremor.Tremor;
import tremor.config.Difficulty;
import tremor.config.TremorConfig;
import tremor.core.behavior.Ambush;
import tremor.core.behavior.Stage;
import tremor.core.math.Vec3;
import tremor.entity.TremorEntity;
import tremor.entity.TremorManager;
import tremor.entity.TremorRuntime;
import tremor.hearing.Perception;
import tremor.hearing.Vibration;
import tremor.hollow.HollowDimension;
import tremor.hollow.HollowEvent;
import tremor.hollow.HollowManager;
import tremor.network.TremorAwakeningPayload;
import tremor.spawn.NaturalSpawner;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Runs the Awakenings (SPEC 9; stage 4b: the real-world part), each an {@link Awakening}: any number at once in a
 * level, one for each player taken (by a tremor that reached them, a police's carry, a frenzy, a command), and an
 * ambush for every player an entity lying in wait has caught ({@link #ambush}); each taken player goes into a hollow
 * of their own (the owner, 2026-12-10: «я вообще рассчитывал что нет никаких ограничений ни по испытанию, ни по
 * изнанке»). Each catch has its own zone around its own player, as a lone one has; zones near each other may overlap
 * (a step there rings out in each of them). Event handlers are registered by {@link tremor.Tremor}; server thread only.
 * <ul>
 *   <li><b>Start by itself</b> (SPEC 8 AWAKENING, 9 phase 1): in AWAKENING an entity seeks a player (it goes
 *   for the sounds it hears, faster than hunting, {@link tremor.core.behavior.Seeking}). Each tick after its move,
 *   while it seeks (not leaving, not taken, not in the hollow), the Awakening starts once its bump has
 *   reached a player ({@link AwakeningRules#reaches}: within {@code awakening.catchDistance}, a merged one's and a grown one's
 *   farther ({@code TremorRuntime#reach}), horizontally and
 *   {@link AwakeningRules#REACH_HEIGHT} vertically of the feet) who can be taken: alive, in survival mode (not
 *   adventure: the level in the hollow cannot be won without breaking blocks) and in no event of the hollow. Of
 *   several, the one it heard last ({@link #vibration}) if reached, else the nearest
 *   ({@link AwakeningRules#chooseTarget}); the zone is around where that player stands. Reaching nobody within
 *   {@code awakening.seekSeconds}, the entity calms down to HUNTING by itself (its mind); hiding quietly at the peak
 *   lets it pass (it searches only {@code awakening.searchRadius} around the last sound, and its roam keeps away from
 *   every player it could take, {@link #takeable}).</li>
 *   <li><b>By command</b> ({@link #start(ServerPlayer)}, {@code /tremor awaken [player]}, SPEC 14.1): for any living
 *   player who is not a spectator (also in adventure mode), with or without an entity; {@code /tremor awaken stop
 *   [targets]} ({@link #stop}) calls it off and gets a swallowed target out of the hollow again (a defeat decided there
 *   takes nobody then, {@link Outcomes}).</li>
 *   <li><b>The entity</b>: a level may have several (one for each part of the world where players are, and a pack's),
 *   each Awakening its own: another entity that reaches another player meanwhile takes that one. An Awakening
 *   takes its own entity ({@link TremorRuntime#absorb}): the one that reached the target, or for a command's the
 *   nearest within {@link TremorManager#REGION} of the target, also one that comes there meanwhile (a command's spawn;
 *   natural spawns wait near it, {@link #runsNear}): it is the whole area now, not a bump. Every end makes it go deep
 *   ({@link TremorManager#goDeep}): removed, natural spawns within the spacing paused for
 *   {@code awakening.cooldownSeconds}. Awakenings are not saved: an entity loaded as taken by one goes deep at once
 *   ({@link TremorManager#onLevelLoad}).</li>
 *   <li><b>The hollow</b>: a swallowed target's Awakening ends by the outcome of the level in there
 *   ({@link Outcomes}: a victory makes it EMERGING first, once the hill is due, {@link Awakening#won}, and SETTLING
 *   when the victor's event in the hollow ends; a defeat ends it once carried out) or with the target's event in the
 *   hollow ({@link #onHollowEnded}, registered with {@link HollowManager#addEndListener}). The victor moved out into
 *   the hill is rooted there as it arrives ({@link #onPlayerChangedDimension}).</li>
 *   <li><b>Players</b>: one who logs out, changes dimension or respawns has dropped the state on the client; it is
 *   sent again once the player is near. A target who logs out before being swallowed ends it at once (before the
 *   player is saved, without the Darkness); once swallowed, the hollow ends its event, and that ends it. A target who
 *   dies before being in the hollow ends it on the next tick ({@link #onLivingDeath}), also after an immediate
 *   respawn. A player who logs in with an Awakening's Darkness left over (a crash) loses it
 *   ({@link #onPlayerLoggedIn}). A rooted target (and the vehicle it is kept on) takes no fall damage
 *   ({@link #onLivingFall}).</li>
 * </ul>
 * What a catch does is a setting ({@code awakening.onCatch}, {@link AwakeningRules.OnCatch}): with SWALLOW or KILL a
 * natural catch, a frenzy's and a command's are run-overs ({@link Awakening#runOver(boolean)}: no zone, no build-up,
 * the tremor taken only once it is over the held player), and with KILL every swallow, an ambush's and a carry's too,
 * ends in the player's death in the ground ({@code Awakening#kill}) rather than in the hollow or the trial.
 * <p>
 * Not while the game is frozen ({@code /tick freeze}): the phases are timed in game time, which stands still then.
 */
public final class AwakeningManager {
    /** Vibrations up to this far (blocks, horizontally) beyond the zone may come from a player in it. */
    private static final double VIBRATION_MARGIN = 3;

    private static final Map<ResourceKey<Level>, LevelState> LEVELS = new HashMap<>();
    /** Id of the next Awakening; ids are never reused while the server runs. */
    private static int nextId = 1;

    /** What is kept for a level: its Awakenings and whom each of its entities heard last. */
    private static final class LevelState {
        final ServerLevel level;
        /** The running Awakenings, oldest first: one for each player taken. */
        final List<Awakening> awakenings = new ArrayList<>();
        /** The player whose vibration each entity heard last, by its instance. */
        final Map<Integer, UUID> lastHeard = new HashMap<>();
        /** The swallows' circles still open. */
        final List<Circle> circles = new ArrayList<>();

        LevelState(ServerLevel level) {
            this.level = level;
        }
    }

    /**
     * A swallow's circle while it is open: whoever steps into it is taken by it too, their own time from then
     * ({@link #catchMore}); it closes once nobody in it has been pulled for a moment
     * ({@link tremor.core.behavior.Growth#swallowOpen}).
     */
    private static final class Circle {
        final Quicksand quicksand;
        final Vec3 center;
        final double radius;
        /** Its entity's instance, and the growth level it swallowed at. */
        final int entity, growth;
        /** Game time nobody in it was pulled any more, or -1 while somebody is. */
        long emptySince = -1;

        Circle(Quicksand quicksand, Vec3 center, double radius, int entity, int growth) {
            this.quicksand = quicksand;
            this.center = center;
            this.radius = radius;
            this.entity = entity;
            this.growth = growth;
        }
    }

    /** Why an Awakening could not start ({@link #start(ServerPlayer)}); the message is for the player. */
    static final class Refusal extends Exception {
        Refusal(String message) {
            super(message);
        }
    }

    private AwakeningManager() {
    }

    // ---- API ----

    /**
     * {@code /tremor awaken [player]}: starts an Awakening for {@code target} where the target stands, with or without
     * an entity in the level (one there is taken; one in a lower stage is raised to AWAKENING with its sound).
     *
     * @throws Refusal if the target is dead, a spectator, in the hollow or in an event of it, or taken already
     */
    static Awakening start(ServerPlayer target) throws Refusal {
        ServerLevel level = target.serverLevel();
        String name = target.getGameProfile().getName();
        if (tremor.TremorSwitch.off(level)) {
            throw new Refusal("Tremor is switched off (/tremor system on)");
        }
        if (tremor.TremorSwitch.peaceful(level)) {
            throw new Refusal("No tremors on peaceful difficulty (spawn.allowPeaceful)");
        }
        if (HollowDimension.is(level)) {
            throw new Refusal("No Awakening in the hollow");
        }
        if (!target.isAlive()) {
            throw new Refusal(name + " is dead");
        }
        if (target.isSpectator()) {
            throw new Refusal(name + " is a spectator");
        }
        if (HollowManager.event(target) != null) {
            throw new Refusal(name + " is in an event of the hollow");
        }
        Awakening taken = targetOf(target.getUUID());
        if (taken != null) {
            throw new Refusal(name + " is being taken by Awakening #" + taken.id + " already");
        }
        return start(level, target, false, nearest(level, target.getX(), target.getZ()));
    }

    /**
     * {@code /tremor awaken swallow [targets]}: the build-up of the {@code targets}' Awakenings ends at once (the next
     * tick swallows them); without targets, of the one {@code executor} is the target of, else of the one building up
     * nearest to them here. Returns those hurried.
     */
    static List<Awakening> hurry(ServerLevel level, ServerPlayer executor, Collection<ServerPlayer> targets) {
        List<Awakening> hurried = new ArrayList<>();
        for (Awakening awakening : chosen(level, executor, targets,
                a -> a.phase() == TremorAwakeningPayload.Phase.BUILDUP)) {
            if (awakening.hurry(awakening.level.getGameTime())) {
                hurried.add(awakening);
            }
        }
        return hurried;
    }

    /**
     * {@code /tremor awaken stop [targets]}: ends the {@code targets}' Awakenings ({@code @a}: all), without targets the
     * one {@code executor} is the target of (also run from inside the hollow), else the one nearest to them here, as
     * cancelled; a target being swallowed or in the hollow is brought back out ({@link #cancel}). Returns those stopped.
     *
     * @param executor the player running the command, or null
     */
    static List<Awakening> stop(ServerLevel level, ServerPlayer executor, Collection<ServerPlayer> targets) {
        List<Awakening> stopped = chosen(level, executor, targets, a -> true);
        for (Awakening awakening : stopped) {
            cancel(awakening, awakening.player(), "stopped by a command");
        }
        return stopped;
    }

    /**
     * The Awakenings a command acts on: those of the {@code targets} (null: none named) that {@code fits}; else the one
     * {@code executor} is the target of; else the one of {@code level} that {@code fits} nearest to the executor
     * (horizontally; the oldest for the console).
     */
    private static List<Awakening> chosen(ServerLevel level, ServerPlayer executor, Collection<ServerPlayer> targets,
                                          Predicate<Awakening> fits) {
        List<Awakening> chosen = new ArrayList<>();
        if (targets != null) {
            for (ServerPlayer target : targets) {
                Awakening awakening = targetOf(target.getUUID());
                if (awakening != null && fits.test(awakening)) {
                    chosen.add(awakening);
                }
            }
            return chosen;
        }
        Awakening own = executor == null ? null : targetOf(executor.getUUID());
        if (own != null) {
            return fits.test(own) ? List.of(own) : List.of();
        }
        Awakening nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (Awakening awakening : awakenings(level)) {
            double away = executor == null ? 0 : Math.hypot(awakening.center.x() - executor.getX(),
                    awakening.center.z() - executor.getZ());
            if (fits.test(awakening) && away < best) {
                best = away;
                nearest = awakening;
            }
        }
        return nearest == null ? List.of() : List.of(nearest);
    }

    /**
     * Calls off every Awakening of {@code level} ({@link #cancel}: whoever is being swallowed or is in the hollow
     * comes back out).
     */
    public static void cancelAll(ServerLevel level, String why) {
        for (Awakening awakening : awakenings(level)) {
            cancel(awakening, awakening.player(), why);
        }
    }

    /**
     * Whether an Awakening runs in the level within {@code reach} blocks (horizontally) of {@code x, z} (natural spawns
     * wait there meanwhile, see {@link NaturalSpawner}: it would take a new entity at once).
     */
    public static boolean runsNear(ServerLevel level, double x, double z, double reach) {
        for (Awakening awakening : awakenings(level)) {
            if (Math.hypot(awakening.center.x() - x, awakening.center.z() - z) <= reach) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code /tremor info} and the debug probe: the level's Awakening (phase, time left, target, zone) and the
     * natural spawn pause after one at {@code x, z}; null if there is neither.
     */
    public static String describe(ServerLevel level, double x, double z) {
        List<Awakening> awakenings = awakenings(level);
        long pause = NaturalSpawner.pauseLeft(level, x, z, tremor.spawn.SpawnPauses.Kind.AWAKENING);
        String carries = Carry.describe(level);
        if (awakenings.isEmpty() && pause == 0 && carries == null) {
            return null;
        }
        List<String> lines = new ArrayList<>(awakenings.size() + 2);
        for (Awakening awakening : awakenings) {
            lines.add(awakening.describe(level.getGameTime()));
        }
        if (carries != null) {
            lines.add(carries);
        }
        if (pause > 0) {
            lines.add(String.format(Locale.ROOT, "Gone deep after an Awakening near here: no natural spawn for %.0f s",
                    pause / 20.0));
        }
        return String.join("\n", lines);
    }

    /** Whether the level's Awakening takes vibrations now (until its target is in the hollow: step ripples). */
    public static boolean listens(ServerLevel level) {
        for (Awakening awakening : awakenings(level)) {
            if (awakening.rippling()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a vibration at {@code x, z} of the level may concern its Awakening: it takes vibrations, and the point
     * is horizontally within its zone and a margin (the vibration enters the ground at most a few blocks from the
     * player who made it).
     */
    public static boolean listens(ServerLevel level, double x, double z) {
        for (Awakening awakening : awakenings(level)) {
            if (awakening.rippling() && AwakeningRules.inZone(awakening.center, awakening.radius + VIBRATION_MARGIN,
                    new Vec3(x, awakening.center.y(), z))) {
                return true;
            }
        }
        return false;
    }

    /**
     * An entity of the level evaluated a vibration ({@link tremor.hearing.VibrationListener}): if it heard it, its
     * player is the one it heard last (the target an Awakening it starts by itself prefers).
     *
     * @param player     the player behind it, or null (a mob, an item, a projectile...)
     * @param perception what the entity made of it
     */
    public static void heard(ServerLevel level, TremorEntity entity, Player player, Perception perception) {
        if (player != null && perception.heard()) {
            state(level, true).lastHeard.put(entity.instance(), player.getUUID());
        }
    }

    /**
     * A vibration in the level: a running Awakening rings it out over the ground ({@link Awakening#vibration}).
     *
     * @param player the player behind it, or null (a mob, an item, a projectile...)
     */
    public static void vibration(ServerLevel level, Vibration vibration, Player player) {
        if (player == null) {
            return;
        }
        for (Awakening awakening : awakenings(level)) {
            awakening.vibration(vibration, player);
        }
    }

    // ---- events ----

    /** After the entity's tick (registered after {@link TremorManager#onLevelTick}): sees its stage of this tick. */
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) {
            return;
        }
        Quicksand.tick(level);
        Outcomes.leftDrops(level);
        forgetGone(level);
        Carry.tick(level); // before the Awakenings: one a carry starts now is ticked at once, no gap in the root
        for (Awakening awakening : awakenings(level)) {
            if (awakening.ended()) {
                continue; // ended by another's tick
            }
            TremorRuntime own = own(level, awakening);
            if (own != null && !awakening.running()) { // a run-over's is taken once it is over the player
                own.absorb();
            }
            awakening.tick(level.getGameTime());
        }
        catchMore(level);
        if (!HollowDimension.is(level)) {
            for (TremorRuntime runtime : TremorManager.runtimes(level)) {
                TremorEntity entity = runtime.entity();
                if (entity != null && entity.stage() == Stage.AWAKENING && !entity.leaving() && !entity.absorbed()
                        && !runsOver(level, entity.instance())) { // running over its player: it takes no other
                    if (tremor.entity.Police.parent(runtime) != null) {
                        grab(level, runtime);
                    } else {
                        awakenBy(level, runtime, entity);
                    }
                }
            }
        }
    }

    /**
     * The player part of an event of the hollow is over: an Awakening whose target it swallowed ends with it
     * ({@link AwakeningRules#afterHollow}), unless the hill of a victory is up: EMERGING goes SETTLING
     * ({@link Awakening#settle}: once the victor's screen has come back if the victor came out the normal way, at once
     * otherwise) and SETTLING ends by itself; a victory whose hill is not due yet goes EMERGING and SETTLING now if
     * the victor came out the normal way. An outcome decided in the hollow ends it as that (a victory whose victor is
     * gone before the hill rose, an escape through the edge, normally; also a defeat whose crater was still being dug,
     * the target having logged out meanwhile); else, before the move into the copy, it is a cancellation (the player
     * died, logged out or left the dimension while it got dark, or the move failed), and afterwards
     * {@link Awakening.End#HOLLOW_OVER}.
     */
    public static void onHollowEnded(HollowEvent event, HollowEvent.End why) {
        Awakening awakening = swallowedBy(event);
        if (awakening == null) {
            return;
        }
        long now = awakening.level.getGameTime();
        boolean left = why == HollowEvent.End.LEFT;
        if (awakening.victoryPending() && left && awakening.phase() == TremorAwakeningPayload.Phase.HOLLOW) {
            awakening.emerge(now);
        }
        // Out the normal way, the screen coming back; the hollow ends a logout on the way out as left too.
        ServerPlayer victor = awakening.player();
        boolean seen = left && victor != null && !victor.hasDisconnected() && victor.isAlive();
        switch (awakening.phase()) {
            case EMERGING -> awakening.settle(now, seen);
            case SETTLING -> {
                // Ends once the hill has settled.
            }
            default -> end(awakening, AwakeningRules.afterHollow(event.outcome(),
                    awakening.phase() == TremorAwakeningPayload.Phase.HOLLOW), "the event in the hollow ended ("
                    + why.id() + (event.outcome() == null ? "" : ", " + event.outcome().id()) + ")");
        }
    }

    /**
     * The target of the Awakening that swallowed the player of {@code event} destroyed the node ({@link Outcomes}):
     * it goes EMERGING at the swallow point once the hill is due ({@link Awakening#won}). A no-op for an event no
     * Awakening started ({@code /tremor hollow enter}).
     */
    static void victory(HollowEvent event) {
        Awakening awakening = swallowedBy(event);
        if (awakening != null) {
            Vec3 at = new Vec3(event.origin().position().x, event.origin().position().y,
                    event.origin().position().z);
            awakening.won(at, awakening.level.getGameTime());
        }
    }

    /**
     * A defeat was carried out on the player of {@code event} ({@link Outcomes}): the Awakening that swallowed the
     * player ends as {@link Awakening.End#DEFEAT}; a no-op if there is none (any more).
     */
    static void defeated(HollowEvent event, String detail) {
        Awakening awakening = swallowedBy(event);
        if (awakening != null) {
            end(awakening, Awakening.End.DEFEAT, detail);
        }
    }

    /**
     * Fired before the player is saved: a target not swallowed yet ends its Awakening now, so neither the Darkness
     * nor the root is saved with the player. A swallowed one is the hollow's (its logout ends its event, which ends
     * the Awakening).
     */
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        if (event.getEntity() instanceof ServerPlayer player) {
            Carry.loggedOut(player);
        }
        for (Awakening awakening : all()) {
            awakening.forget(id);
            if (awakening.target.equals(id) && awakening.hollowEvent() == null) {
                end(awakening, Awakening.End.CANCELLED, awakening.targetName + " logged out");
            }
        }
    }

    /**
     * The player's client dropped the state (sent again once near). A target moved out of the hollow into the level of
     * its Awakening after a victory is in the hill there: it is rooted at once ({@link Awakening#victorArrived}).
     */
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        forget(event.getEntity().getUUID());
        if (event.getEntity() instanceof ServerPlayer player) {
            Awakening awakening = targetOf(player.getUUID());
            if (awakening != null) {
                awakening.victorArrived(player);
            }
        }
    }

    /** Respawning may change the dimension without a PlayerChangedDimensionEvent. */
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        forget(event.getEntity().getUUID());
    }

    /**
     * A target who dies before being in the hollow ends its Awakening (cancelled; a copy for it stops) on the next tick
     * of its level ({@link Awakening#targetDied}), not here in the middle of whatever killed it. That is before the
     * player can respawn into the level: with {@code doImmediateRespawn} the client asks for that at once, between two
     * ticks. Registered at the lowest priority: a death another listener cancelled is none.
     */
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Awakening awakening = targetOf(player.getUUID());
            if (awakening != null && !awakening.swallowed()) {
                awakening.targetDied();
            }
        }
    }

    /** A rooted target, or the vehicle it is kept on, takes no fall damage: the fall does not happen. */
    public static void onLivingFall(LivingFallEvent event) {
        if (event.getEntity().level() instanceof ServerLevel level) {
            for (Awakening awakening : awakenings(level)) {
                if (awakening.holds(event.getEntity())) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
    }

    /**
     * A player saved in an Awakening's Darkness (the server crashed or was killed while it ran) loses that Darkness on
     * login ({@link Awakening#clearLeftoverDarkness}); Awakenings are not saved, so it is no target any more.
     */
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && targetOf(player.getUUID()) == null
                && Awakening.clearLeftoverDarkness(player)) {
            Tremor.LOGGER.info("Awakening: took away the Darkness {} was saved with (no Awakening runs for them)",
                    player.getGameProfile().getName());
        }
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            LevelState state = LEVELS.get(level.dimension());
            if (state != null && state.level == level) {
                LEVELS.remove(level.dimension());
            }
        }
    }

    /**
     * Ends every Awakening (cancelled) while the players are still there, before the entity's runtimes are dropped:
     * the targets lose the Darkness and the root before they are saved, and each entity goes deep in the saved data.
     */
    public static void onServerStopping(ServerStoppingEvent event) {
        for (Awakening awakening : all()) {
            end(awakening, Awakening.End.CANCELLED, "the server stops");
        }
        Quicksand.stopAll();
        Carry.clear();
        LEVELS.clear();
    }

    // ---- internals ----

    /** Ends a running Awakening ({@link Awakening#finish}); a no-op for one that is over already. */
    static void end(Awakening awakening, Awakening.End why, String detail) {
        LevelState state = LEVELS.get(awakening.level.dimension());
        if (state == null || !state.awakenings.remove(awakening)) {
            return;
        }
        boolean entityFree = true;
        for (Awakening other : state.awakenings) {
            entityFree &= awakening.entity == 0 || other.entity != awakening.entity;
        }
        awakening.finish(why, detail, entityFree);
    }

    /**
     * Ends a running Awakening as cancelled and gets its target out of the event of the hollow it started: a copy
     * being made stops, a target in the hollow is brought back out ({@link HollowManager#leave}).
     *
     * @param player the target if online (also respawned or in another dimension), else null
     */
    static void cancel(Awakening awakening, ServerPlayer player, String detail) {
        HollowEvent event = awakening.hollowEvent();
        // Ended first, so the end of the hollow event that follows is no longer its.
        end(awakening, Awakening.End.CANCELLED, detail);
        if (player != null && event != null && (event.phase() == HollowEvent.Phase.COPYING
                || event.phase() == HollowEvent.Phase.ENTERING || event.phase() == HollowEvent.Phase.INSIDE)) {
            try {
                HollowManager.leave(player, null);
            } catch (HollowManager.Refusal refusal) {
                Tremor.LOGGER.warn("Awakening #{}: could not get {} out of the hollow: {}", awakening.id,
                        awakening.targetName, refusal.getMessage());
            }
        }
    }

    /**
     * The entity of a running Awakening: its own, or while it has none (a command's with none near, or its own gone)
     * the nearest within {@link TremorManager#REGION} of its centre, which it takes from now on; null if there is none.
     */
    private static TremorRuntime own(ServerLevel level, Awakening awakening) {
        if (awakening.entity != 0) {
            TremorRuntime own = TremorManager.byInstance(level, awakening.entity);
            if (own != null) {
                return own;
            }
            awakening.entity = 0;
        }
        if (awakening.ambush) {
            return null; // its own is gone: an ambush takes no other
        }
        TremorRuntime near = nearest(level, awakening.center.x(), awakening.center.z());
        if (near != null) {
            awakening.entity = near.entity().instance();
        }
        return near;
    }

    /**
     * The entity of the part of the world around {@code x, z}: the nearest within {@link TremorManager#REGION}
     * (horizontally) that no Awakening has taken; null if there is none.
     */
    private static TremorRuntime nearest(ServerLevel level, double x, double z) {
        TremorRuntime nearest = null;
        double best = TremorManager.REGION;
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (entity != null && !entity.absorbed()) {
                double away = TremorManager.horizontal(entity, x, z);
                if (away <= best) {
                    best = away;
                    nearest = runtime;
                }
            }
        }
        return nearest;
    }

    /**
     * An entity seeks in AWAKENING: once its bump has reached a player who can be taken
     * ({@link AwakeningRules#chooseTarget}: one taken by another Awakening is not), the Awakening starts for that player
     * with it, whatever other Awakenings run in the level. Returns whether it did.
     */
    private static boolean awakenBy(ServerLevel level, TremorRuntime runtime, TremorEntity entity) {
        Vec3 bump = entity.crawler().position();
        // Its hill's reach: a merged one's as much farther as its hill is wider, a grown one's farther (its hill drawn
        // out toward the player meanwhile, so that it never catches from nowhere).
        double reach = runtime.reach();
        List<AwakeningRules.Candidate> candidates = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            Vec3 feet = new Vec3(player.getX(), player.getY(), player.getZ());
            if (AwakeningRules.reaches(bump, feet, reach) && runtime.sees(player)) { // walled in, it gnaws first
                candidates.add(new AwakeningRules.Candidate(player.getUUID(), feet, takeable(player)));
            }
        }
        if (candidates.isEmpty()) {
            return false;
        }
        LevelState state = state(level, false);
        UUID lastHeard = state == null ? null : state.lastHeard.get(entity.instance());
        UUID chosen = AwakeningRules.chooseTarget(lastHeard, bump, candidates, reach);
        ServerPlayer target = chosen == null ? null : level.getServer().getPlayerList().getPlayer(chosen);
        if (target != null) {
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Tremor #%d in %s has reached %s (%.1f blocks away) in "
                            + "AWAKENING", entity.instance(), level.dimension().location(),
                    target.getGameProfile().getName(), AwakeningRules.horizontalDistance(bump, new Vec3(target.getX(),
                            target.getY(), target.getZ()))));
            start(level, target, true, runtime);
            return true;
        }
        return false;
    }

    /**
     * A police seeks in AWAKENING: once its bump has come over a player who can be taken ({@link Carry#grabs}), it grabs
     * them and carries them to its huge tremor instead of an Awakening ({@link Carry}). Returns whether it did.
     */
    private static boolean grab(ServerLevel level, TremorRuntime police) {
        if (Carry.grabbing(police)) {
            return false;
        }
        Vec3 bump = police.entity().crawler().position();
        List<AwakeningRules.Candidate> candidates = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            Vec3 feet = new Vec3(player.getX(), player.getY(), player.getZ());
            if (Carry.grabs(bump, feet)) {
                candidates.add(new AwakeningRules.Candidate(player.getUUID(), feet, takeable(player)));
            }
        }
        LevelState state = state(level, false);
        UUID lastHeard = state == null ? null : state.lastHeard.get(police.entity().instance());
        UUID chosen = candidates.isEmpty() ? null
                : AwakeningRules.chooseTarget(lastHeard, bump, candidates, Carry.GRAB_REACH);
        ServerPlayer target = chosen == null ? null : level.getServer().getPlayerList().getPlayer(chosen);
        return target != null && Carry.start(level, target, police, tremor.entity.Police.parent(police));
    }

    /**
     * The carry brought {@code target} to the huge {@code entity}, which dived under them ({@link Carry}): an Awakening
     * starts with it, its build-up skipped: its maw closes round them ({@link Awakening#maw()}). Null (nothing starts)
     * if another has the target already.
     */
    static Awakening carried(ServerLevel level, ServerPlayer target, TremorRuntime entity) {
        if (targetOf(target.getUUID()) != null) {
            return null;
        }
        // As ever with every awakening.onCatch: the carry skips the build-up already; KILL only changes its ending.
        Awakening awakening = start(level, target, true, 1, entity, false, true);
        awakening.hurry(level.getGameTime());
        return awakening;
    }

    /**
     * The one door from a tremor's swallow into the trial: if {@code swallower} is huge ({@code Mass.HUGE} or more,
     * whether its police carried the player to it or it reached them itself), {@code player} is taken into the
     * wasteland and on into the Depth ({@code Wasteland.enter(player, null, true)}, as the ritual's huge one takes them):
     * a pool of oil where they stand that becomes a lair on a loss, home to it on a win. False (the ordinary hollow,
     * then) for a smaller one or none, or when the trial cannot take them ({@code tremor.depth.TrialRules#busy}: each
     * taken player runs a trial of their own, so only with no slot free).
     */
    public static boolean intoTrial(ServerPlayer player, TremorRuntime swallower) {
        return swallower != null && swallower.entity() != null
                && tremor.core.behavior.Mass.huge(swallower.entity().mass())
                && tremor.wasteland.Wasteland.enter(player, null, true);
    }

    /**
     * Whether an Awakening starting by itself may take the player: alive, in survival mode, not in the hollow. Not in
     * adventure mode: there the node cannot be broken nor the ground dug, so the level in the hollow cannot be won.
     * The roam of the seeking entity keeps away from these players (its mind, {@code tremor.entity.TremorMind}).
     */
    public static boolean takeable(ServerPlayer player) {
        if (TremorConfig.COMMON.cavesOnly(player.level()) && player.level().getBrightness(
                net.minecraft.world.level.LightLayer.SKY, net.minecraft.core.BlockPos.containing(player.getEyePosition())) > 0) {
            return false; // movement.cavesOnly: the surface is safe
        }
        return player.isAlive() && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                && HollowManager.event(player) == null && targetOf(player.getUUID()) == null
                && !Carry.carried(player.getUUID())
                && !tremor.lair.WorldLairs.raiding(player.serverLevel(), player.getX(), player.getZ()); // a lair's raid round them
    }

    /** The Awakening on {@code player} is called off ({@link #cancel}); whether there was one. */
    public static boolean callOff(ServerPlayer player, String why) {
        Awakening awakening = targetOf(player.getUUID());
        if (awakening == null) {
            return false;
        }
        cancel(awakening, player, why);
        return true;
    }

    /**
     * An entity lying in wait was sprung ({@code tremor.entity.TremorMind}): each of the {@code targets} who can be
     * taken ({@link #takeable}) is pulled under at once by an ambush of their own ({@link Awakening}: the quicksand,
     * {@code ambush.quicksandSeconds}, then a hollow of their own), around {@code center}. All of them take the entity
     * ({@link TremorRuntime#absorb}), which goes deep when the last of them ends. While one is still in the quicksand,
     * whoever else steps within {@code radius} of the centre is taken too ({@link #catchMore}). Returns how many
     * started.
     */
    public static int ambush(ServerLevel level, TremorRuntime runtime, Vec3 center, double radius,
                             List<ServerPlayer> targets) {
        return ambush(level, runtime, new Quicksand(level, center, radius), center, radius, targets);
    }

    /**
     * A grown entity swallows round it ({@code tremor.entity.TremorMind#swallow}) at its {@code growth} level: as an
     * ambush sprung at {@code center}, {@code radius} wide, but its mud does not hold a walker ({@link Quicksand#loose})
     * and the {@code targets} may walk out of it for {@code escapeSeconds}; one still in it then is held and taken as by
     * an ambush. Its circle opens, its band round it, with nobody in it too: whoever steps in while it is open is taken
     * as well ({@link #catchMore}). Returns how many it took now.
     */
    public static int swallow(ServerLevel level, TremorRuntime runtime, Vec3 center, double radius,
                              double escapeSeconds, int growth, List<ServerPlayer> targets) {
        TremorEntity entity = runtime.entity();
        if (HollowDimension.is(level) || entity == null || entity.absorbed()) {
            return 0;
        }
        Quicksand quicksand = new Quicksand(level, center, radius);
        quicksand.loose = true;
        quicksand.escapeSeconds = escapeSeconds;
        quicksand.open = true;
        quicksand.ring(level.getGameTime());
        state(level, true).circles.add(new Circle(quicksand, center, radius, entity.instance(), growth));
        return ambush(level, runtime, quicksand, center, radius, targets);
    }

    private static int ambush(ServerLevel level, TremorRuntime runtime, Quicksand quicksand, Vec3 center,
                              double radius, List<ServerPlayer> targets) {
        TremorEntity entity = runtime.entity();
        if (HollowDimension.is(level) || entity == null || entity.absorbed()) {
            return 0;
        }
        List<ServerPlayer> started = new ArrayList<>();
        for (ServerPlayer target : targets) {
            if (target.level() == level && takeable(target)) {
                startAmbush(level, target, center, radius, entity.instance(), quicksand);
                started.add(target);
            }
        }
        if (!started.isEmpty()) {
            tremor.entity.Packs.spend(runtime, started); // with others about, the rest of it hunts on
            runtime.absorb();
        }
        return started.size();
    }

    /** Whether the entity {@code instance} is running over a held player now ({@link Awakening#running}). */
    private static boolean runsOver(ServerLevel level, int instance) {
        for (Awakening awakening : awakenings(level)) {
            if (awakening.entity == instance && awakening.running()) {
                return true;
            }
        }
        return false;
    }

    /**
     * The one place for the things of a player killed by a catch ({@code awakening.onCatch} KILL, {@link
     * Awakening#kill}), by {@code awakening.killThings}: into the creature's belly (the default, as a death in the
     * hollow, {@link tremor.hollow.HollowRules#onLivingDrops}), laid where they went under, lying still (vanilla
     * flings a death's drops about, and these would fly out through the hill), or gone. What was in the crafting
     * grids and on the cursor goes with the rest. Whether anything drops at all is the game's ({@code keepInventory},
     * the curse of vanishing); the experience falls where they died, untouched here. Registered by
     * {@link tremor.Tremor}.
     */
    public static void onLivingDrops(net.neoforged.neoforge.event.entity.living.LivingDropsEvent event) {
        Awakening awakening = event.getEntity() instanceof ServerPlayer player ? targetOf(player.getUUID()) : null;
        if (awakening != null && awakening.killing()) {
            ServerPlayer player = (ServerPlayer) event.getEntity();
            Vec3 at = awakening.focus();
            net.minecraft.util.RandomSource random = awakening.level.getRandom();
            java.util.List<net.minecraft.world.item.ItemStack> loose = tremor.hollow.HollowRules.takeLoose(player);
            if (awakening.level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY)) {
                loose.forEach(player.getInventory()::placeItemBackInInventory);
                loose = java.util.List.of();
            }
            AwakeningRules.KillThings things = TremorConfig.COMMON.awakening.killThings.get();
            if (things != AwakeningRules.KillThings.DROP) {
                if (things == AwakeningRules.KillThings.BELLY) {
                    java.util.List<net.minecraft.world.item.ItemStack> all = new java.util.ArrayList<>(loose);
                    event.getDrops().forEach(drop -> all.add(drop.getItem()));
                    tremor.hollow.HollowRules.toBelly(player, all);
                }
                event.setCanceled(true);
                return;
            }
            for (net.minecraft.world.item.ItemStack stack : loose) {
                event.getDrops().add(new net.minecraft.world.entity.item.ItemEntity(awakening.level, at.x(), at.y(),
                        at.z(), stack));
            }
            for (net.minecraft.world.entity.item.ItemEntity drop : event.getDrops()) {
                // A ragged handful round the spot, not one neat pile.
                drop.setPos(at.x() + (random.nextDouble() - 0.5) * 0.9, at.y() + 0.1,
                        at.z() + (random.nextDouble() - 0.5) * 0.9);
                drop.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            }
        }
    }

    /** Whether an ambush that took the entity {@code instance} still pulls its target in. */
    public static boolean pullingWith(ServerLevel level, int instance) {
        for (Awakening awakening : awakenings(level)) {
            if (awakening.entity == instance && awakening.pulling()) {
                return true;
            }
        }
        return false;
    }

    private static void startAmbush(ServerLevel level, ServerPlayer target, Vec3 center, double radius,
                                    int entity, Quicksand quicksand) {
        // A swallow lets them walk out for longer; the pull after is as long as an ambush's.
        double seconds = TremorConfig.COMMON.ambush.quicksandSeconds.get() + quicksand.escapeSeconds()
                - TremorConfig.COMMON.ambush.escapeSeconds.get();
        int ticks = (int) Math.max(1, Math.round(seconds * 20));
        Awakening awakening = new Awakening(nextId++, level, target, center, radius, ticks, quicksand);
        awakening.entity = entity;
        state(level, true).awakenings.add(awakening);
        awakening.begin();
    }

    /**
     * While an ambush is still pulling its target in, whoever else steps onto the place or into its mud is taken too,
     * by an ambush of their own in the same quicksand.
     */
    private static void catchMore(ServerLevel level) {
        for (Awakening awakening : awakenings(level)) {
            if (!awakening.pulling()) {
                continue;
            }
            for (ServerPlayer player : level.players()) {
                // Its own mud only: another ambush's quicksand is no part of this one.
                boolean inMud = awakening.quicksand != null && awakening.quicksand.owns(
                        net.minecraft.core.BlockPos.containing(player.getX(), player.getY() - 0.2, player.getZ()));
                if (takeable(player) && (inMud || Ambush.steppedIn(awakening.center, new Vec3(player.getX(),
                        player.getY(), player.getZ()), awakening.radius))) {
                    startAmbush(level, player, awakening.center, awakening.radius, awakening.entity,
                            awakening.quicksand);
                }
            }
        }
        catchInCircles(level);
    }

    /**
     * A swallow's circle stays open while somebody in it is pulled, and a moment after nobody is (from the start, if
     * nobody was in it): whoever steps in meanwhile is taken by it too, their own time from then, and its entity goes
     * with them, lying low; then it closes, its band drawing back.
     */
    private static void catchInCircles(ServerLevel level) {
        LevelState state = state(level, false);
        if (state == null || state.circles.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        for (java.util.Iterator<Circle> it = state.circles.iterator(); it.hasNext(); ) {
            Circle circle = it.next();
            TremorRuntime runtime = TremorManager.byInstance(level, circle.entity);
            boolean there = runtime != null && runtime.entity() != null && !runtime.entity().leaving();
            boolean took = false;
            for (ServerPlayer player : there ? level.players() : List.<ServerPlayer>of()) {
                if (takeable(player) && Ambush.steppedIn(circle.center, new Vec3(player.getX(), player.getY(),
                        player.getZ()), circle.radius)) {
                    startAmbush(level, player, circle.center, circle.radius, circle.entity, circle.quicksand);
                    runtime.absorbLow();
                    took = true;
                    Tremor.LOGGER.info("Tremor #{}'s swallow takes {}, who stepped into it",
                            circle.entity, player.getGameProfile().getName());
                }
            }
            if (took || circle.quicksand.pulls()) {
                circle.emptySince = -1;
            } else if (circle.emptySince < 0) {
                circle.emptySince = now;
            }
            if (!there || !tremor.core.behavior.Growth.swallowOpen(circle.growth, circle.emptySince, now)) {
                it.remove();
                circle.quicksand.shut();
                Tremor.LOGGER.info("Tremor #{}'s swallow closes: {}", circle.entity, there ? "nobody in it"
                        : "it is gone");
            }
        }
    }

    /**
     * Starts an Awakening for the target with {@code entity} (null: none). It is taken (its stage change to
     * AWAKENING, if it was not there yet, sounds: a roar). The start sounds at the centre: the pull.
     */
    private static Awakening start(ServerLevel level, ServerPlayer target, boolean natural, TremorRuntime entity) {
        // Grown, it closes sooner: by the player's own level, on the calm difficulty too (GrowthLevels.real).
        return start(level, target, natural, tremor.core.behavior.Growth.buildupTicks(
                Difficulty.current().buildupTicks(TremorConfig.COMMON.awakening.buildupSeconds.get()),
                tremor.entity.GrowthLevels.real(target)), entity,
                TremorConfig.COMMON.awakening.onCatch.get().runsOver());
    }

    /**
     * The frenzy over a dropped shard reached the player who dropped it ({@code tremor.entity.Frenzy}): an Awakening
     * starts for them with a build-up of only {@code items.frenzyBuildupTicks}, there is no running from it. False if
     * it cannot start (the target dead, a spectator, in the hollow, taken already or in a lair's raid).
     */
    public static boolean frenzy(ServerPlayer target, TremorRuntime entity) {
        ServerLevel level = target.serverLevel();
        if (!target.isAlive() || target.isSpectator() || HollowManager.event(target) != null
                || HollowDimension.is(level) || targetOf(target.getUUID()) != null
                || tremor.lair.WorldLairs.raiding(level, target.getX(), target.getZ())) {
            return false;
        }
        tremor.hollow.Nightmare.mark(target.getUUID());
        start(level, target, false, Math.max(1, TremorConfig.COMMON.frenzyBuildupTicks.get()), entity,
                TremorConfig.COMMON.awakening.onCatch.get().runsOver()).frenzy = true;
        return true;
    }

    /**
     * @param runOver a run-over ({@link AwakeningRules.OnCatch#runsOver}): no zone and no build-up; {@code entity}, if
     *                near ({@link AwakeningRules#RUN_OVER_REACH}), is not taken yet but sent on over the held target
     *                at its peak, and taken once it is over them ({@link Awakening#runOver(boolean)})
     */
    private static Awakening start(ServerLevel level, ServerPlayer target, boolean natural, int buildupTicks,
                                   TremorRuntime entity, boolean runOver) {
        // A huge one runs over nobody: its maw closes round them, as round one its police bring it (the owner, 2026-12-25).
        boolean maw = runOver && entity != null && entity.entity() != null
                && tremor.core.behavior.Mass.huge(entity.entity().mass());
        return start(level, target, natural, buildupTicks, entity, runOver && !maw, maw);
    }

    /** The same; {@code maw}: the maw of {@code entity} closes round the target ({@link Awakening#maw()}). */
    private static Awakening start(ServerLevel level, ServerPlayer target, boolean natural, int buildupTicks,
                                   TremorRuntime entity, boolean runOver, boolean maw) {
        TremorConfig.Awakening config = TremorConfig.COMMON.awakening;
        Awakening awakening = new Awakening(nextId++, level, target, natural, config.radius.get(), buildupTicks);
        state(level, true).awakenings.add(awakening);
        boolean comes = false;
        if (entity != null && entity.entity() != null) {
            awakening.entity = entity.entity().instance();
            if (natural) {
                tremor.entity.Packs.spend(entity, List.of(target)); // with others about, the rest of it hunts on
            }
            comes = runOver && TremorManager.horizontal(entity.entity(), target.getX(), target.getZ())
                    <= AwakeningRules.RUN_OVER_REACH;
            if (comes) {
                if (entity.entity().stage() != Stage.AWAKENING) {
                    entity.forceStage(Stage.AWAKENING); // a command's: at its peak, with its roar, as when taken
                }
                Carry.aim(entity, target);
            } else {
                entity.absorb();
            }
        }
        if (runOver) {
            awakening.runOver(comes);
        }
        if (maw) {
            awakening.maw();
        }
        awakening.begin();
        return awakening;
    }

    /** The level's running Awakenings, oldest first (a copy). */
    private static List<Awakening> awakenings(ServerLevel level) {
        LevelState state = state(level, false);
        return state == null ? List.of() : List.copyOf(state.awakenings);
    }

    /** Every running Awakening, of every level (a copy). */
    private static List<Awakening> all() {
        List<Awakening> all = new ArrayList<>();
        for (LevelState state : LEVELS.values()) {
            all.addAll(state.awakenings);
        }
        return all;
    }

    /** The tremor that swallowed the player of {@code event}: its Awakening's entity; null if none (or gone). */
    static TremorRuntime swallower(HollowEvent event) {
        Awakening awakening = swallowedBy(event);
        return awakening == null || awakening.entity == 0 ? null
                : TremorManager.byInstance(awakening.level, awakening.entity);
    }

    /** The running Awakening that swallowed the player of {@code event} (the event is its), in any level, or null. */
    private static Awakening swallowedBy(HollowEvent event) {
        for (Awakening awakening : all()) {
            if (awakening.hollowEvent() == event) {
                return awakening;
            }
        }
        return null;
    }

    /**
     * Whether an Awakening has {@code player} for its target (its zone, its quicksand or its hollow), or a police carries
     * them ({@link Carry}): another one's prey, struck by no tremor.
     */
    public static boolean taken(net.minecraft.world.entity.player.Player player) {
        return targetOf(player.getUUID()) != null || Carry.carried(player.getUUID());
    }

    /** Once a minute: who the entities that are gone heard last is forgotten (their numbers never come back). */
    private static void forgetGone(ServerLevel level) {
        LevelState state = state(level, false);
        if (state != null && level.getGameTime() % 1200 == 0) {
            state.lastHeard.keySet().removeIf(instance -> TremorManager.byInstance(level, instance) == null);
        }
    }

    /** The running Awakening whose target the player is, in any level, or null. */
    private static Awakening targetOf(UUID player) {
        for (Awakening awakening : all()) {
            if (awakening.target.equals(player)) {
                return awakening;
            }
        }
        return null;
    }

    /** The player's client dropped its Awakening state: every Awakening sends it again when the player is near. */
    private static void forget(UUID player) {
        for (Awakening awakening : all()) {
            awakening.forget(player);
        }
    }

    /** The level's state (one of an earlier level instance is dropped); null if there is none, unless created. */
    private static LevelState state(ServerLevel level, boolean create) {
        LevelState state = LEVELS.get(level.dimension());
        if (state != null && state.level != level) {
            LEVELS.remove(level.dimension());
            state = null;
        }
        if (state == null && create) {
            state = new LevelState(level);
            LEVELS.put(level.dimension(), state);
        }
        return state;
    }
}
