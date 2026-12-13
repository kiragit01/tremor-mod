package tremor.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import tremor.Tremor;
import tremor.config.Difficulty;
import tremor.config.TremorConfig;
import tremor.core.behavior.RitualRules;
import tremor.core.behavior.Stage;
import tremor.core.behavior.Summon;
import tremor.core.graph.SurfaceGraph;
import tremor.core.math.Vec3;
import tremor.sound.TremorSounds;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The call (the owner, 2026-11-20): a tremor that has stayed at HUNTING or above for {@code summon.afterSeconds} in a
 * row without taking anyone ({@link Summon.Clock}) stands still about a second, with a long low rumble, and one wide
 * slow ring runs out from it over the ground ({@link ResonanceArrows#callRing}). One more tremor answers: the nearest
 * free natural one within {@link Summon#ANSWER_RANGE} ({@link Summon#answerer}), or one risen the usual way some way
 * behind the player it hunts. It catches the caller up a third faster than it goes ({@link Summon#answerSpeed}), held at HUNTING and kept from
 * giving way to it ({@link #together}); the caller never slows or waits for it beyond the second of the call. On
 * contact it flows into the caller on the move as the ritual's multitude does ({@link Ritual#pour}), and the caller
 * goes on with its own anger and target, one mass heavier, even if it has calmed meanwhile. It calls again after as long,
 * until it is huge. Nothing is saved. Server thread only; ticked by {@link TremorManager}.
 */
public final class Summons {
    /** How far behind the player a new answer rises (blocks): out of their sight. */
    static final int RISE_DISTANCE = 40;
    /** The rumble of a call: heard up to 16 blocks times this away. */
    private static final float CALL_VOLUME = 4;

    private static final class Call {
        final TremorRuntime caller, answerer;
        final int callerId;
        final long called;
        final boolean heldBefore;
        final List<Ritual.Pour> pours = new ArrayList<>();
        boolean ringSent;

        Call(TremorRuntime caller, TremorRuntime answerer, long called) {
            this.caller = caller;
            this.answerer = answerer;
            this.callerId = caller.entity().instance();
            this.called = called;
            this.heldBefore = answerer.angerHeld();
        }
    }

    /** The clock of each tremor of the level, by instance. */
    private static final Map<ServerLevel, Map<Integer, Summon.Clock>> CLOCKS = new HashMap<>();
    private static final Map<ServerLevel, List<Call>> CALLS = new HashMap<>();
    /** The instances of each level whose clocks hold in silence now, for the log. */
    private static final Map<ServerLevel, java.util.Set<Integer>> HOLDING = new HashMap<>();

    private Summons() {
    }

    /** Whether two tremors are a caller and its answer: they do not keep apart ({@link TremorManager}'s crowding). */
    static boolean together(TremorRuntime a, TremorRuntime b) {
        for (Call call : calls(a.level())) {
            if (call.caller == a && call.answerer == b || call.caller == b && call.answerer == a) {
                return true;
            }
        }
        return false;
    }

    /** Whether the runtime's tremor answers a call now: it does not join anything else meanwhile ({@link Joining}). */
    static boolean answering(TremorRuntime runtime) {
        for (Call call : calls(runtime.level())) {
            if (call.answerer == runtime) {
                return true;
            }
        }
        return false;
    }

    /**
     * How fast the runtime's tremor crawls answering a call, its own speed being {@code own}
     * ({@link Summon#answerSpeed}); {@code own} if it answers none.
     */
    static double answerSpeed(TremorRuntime runtime, double own) {
        for (Call call : calls(runtime.level())) {
            if (call.answerer == runtime && call.caller != runtime && call.pours.isEmpty()) {
                TremorEntity c = call.caller.entity(), a = runtime.entity();
                if (c == null || a == null) {
                    return own;
                }
                Vec3 ca = c.crawler().position(), aa = a.crawler().position();
                return Summon.answerSpeed(c.crawler().speed(), own, Math.hypot(ca.x() - aa.x(), ca.z() - aa.z()),
                        contact(c, a));
            }
        }
        return own;
    }

    private static double contact(TremorEntity c, TremorEntity a) {
        return RitualRules.CONTACT_SIDES * Math.max(c.shape().sigmaSide(), a.shape().sigmaSide());
    }

    static boolean inCall(TremorRuntime runtime) {
        for (Call call : calls(runtime.level())) {
            if (call.caller == runtime || call.answerer == runtime) {
                return true;
            }
        }
        return false;
    }

    /** After the level's tremors have moved: the calls under way go on, the clocks run, a tremor whose clock is up calls. */
    static void tick(ServerLevel level) {
        long now = level.getGameTime();
        List<Call> calls = calls(level);
        for (Call call : List.copyOf(calls)) {
            if (step(level, call, now)) {
                calls.remove(call);
            }
        }
        Map<Integer, Summon.Clock> clocks = CLOCKS.computeIfAbsent(level, l -> new HashMap<>());
        boolean on = TremorConfig.COMMON.summon.enabled.get();
        double after = TremorConfig.COMMON.summon.afterSeconds.get();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        java.util.Set<Integer> holding = HOLDING.computeIfAbsent(level, l -> new java.util.HashSet<>());
        for (TremorRuntime runtime : List.copyOf(TremorManager.runtimes(level))) {
            TremorEntity entity = runtime.entity();
            if (entity == null || !on || entity.leaving() || !entity.aiEnabled() || entity.parent() != 0
                    || answering(runtime)) {
                continue; // no clock: answering, off, a police, leaving
            }
            seen.add(entity.instance());
            Summon.Clock clock = clocks.computeIfAbsent(entity.instance(), i -> new Summon.Clock());
            double before = clock.seconds();
            boolean took = entity.absorbed() || runtime.absorbed();
            boolean waiting = inCall(runtime) || entity.frenzy() || Ritual.holds(entity) || !Joining.free(runtime);
            TremorEntity.Heard heard = entity.lastHeard();
            boolean quiet = heard == null || (now - heard.gameTime()) * TremorRuntime.TICK_SECONDS
                    > TremorConfig.COMMON.summon.quietSeconds.get();
            boolean counting = !took && !quiet && entity.stage().ordinal() >= Stage.HUNTING.ordinal()
                    && !tremor.core.behavior.Mass.huge(entity.mass());
            if (quiet && clock.seconds() > 0 && !took && entity.stage().ordinal() >= Stage.HUNTING.ordinal()
                    && holding.add(entity.instance())) {
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Summon: tremor #%d's clock holds at %.1f s (nothing "
                        + "heard for %.0f s)", entity.instance(), clock.seconds(),
                        TremorConfig.COMMON.summon.quietSeconds.get()));
            } else if (counting && holding.remove(entity.instance())) {
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Summon: tremor #%d heard something: its clock runs on "
                        + "from %.1f s", entity.instance(), clock.seconds()));
            }
            double grown = tremor.core.behavior.Growth.callAfter(after, runtime.growth()); // grown, it calls sooner
            if (clock.tick(TremorRuntime.TICK_SECONDS, entity.stage(), took, entity.mass(), waiting, quiet, grown)) {
                call(level, runtime, grown, now);
            } else if ((int) (clock.seconds() / 10) > (int) (before / 10)) {
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Summon: tremor #%d's clock at %.0f s of %.0f",
                        entity.instance(), clock.seconds(), grown));
            } else if (before >= 5 && clock.seconds() == 0) {
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Summon: tremor #%d's clock starts again after %.0f s "
                        + "(%s)", entity.instance(), before, took ? "it took someone" : entity.stage().ordinal()
                        < Stage.HUNTING.ordinal() ? "it fell to " + entity.stage() : "it is huge"));
            }
        }
        clocks.keySet().retainAll(seen);
        holding.retainAll(seen);
    }

    /** {@code runtime}'s tremor calls: it stands, rumbles, its ring goes out a moment later; one more answers. */
    private static void call(ServerLevel level, TremorRuntime runtime, double after, long now) {
        TremorEntity caller = runtime.entity();
        Vec3 at = caller.crawler().position();
        List<TremorRuntime> others = new ArrayList<>();
        List<Summon.Candidate> candidates = new ArrayList<>();
        for (TremorRuntime r : TremorManager.runtimes(level)) {
            TremorEntity e = r.entity();
            if (r != runtime && e != null) {
                others.add(r);
                candidates.add(new Summon.Candidate(TremorManager.horizontal(e, at.x(), at.z()), Joining.free(r),
                        e.natural(), e.frenzy() || !e.aiEnabled() || inCall(r) || Ritual.holds(e)));
            }
        }
        int pick = Summon.answerer(candidates);
        TremorRuntime answerer = pick >= 0 ? others.get(pick) : null;
        ServerPlayer player = hunted(level, runtime, at);
        String from;
        if (answerer != null) {
            from = String.format(Locale.ROOT, "from %.0f blocks", candidates.get(pick).distance());
        } else if (player != null && TremorManager.runtimes(level).size()
                < Difficulty.current().maxTremors(TremorConfig.COMMON.spawn.maxEntities.get())) {
            TremorEntity risen = rise(level, player);
            answerer = risen == null ? null : TremorManager.byInstance(level, risen.instance());
            from = answerer == null ? "" : String.format(Locale.ROOT, "risen %d blocks behind %s, %.0f blocks off",
                    RISE_DISTANCE, player.getGameProfile().getName(),
                    TremorManager.horizontal(answerer.entity(), at.x(), at.z()));
        } else {
            from = "";
        }
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Summon: tremor #%d (mass %d, %s, anger %.0f) has hunted %.0f s "
                        + "without taking anyone: it calls", caller.instance(), caller.mass(), caller.stage(),
                caller.anger(), after));
        level.playSound(null, at.x(), at.y(), at.z(), TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, CALL_VOLUME, 0.5F);
        Call call;
        if (answerer == null) {
            Tremor.LOGGER.info("Summon: nobody answers tremor #{} (none free within {} blocks, and none may rise)",
                    caller.instance(), (int) Summon.ANSWER_RANGE);
            call = null;
        } else {
            call = new Call(runtime, answerer, now);
            TremorEntity a = answerer.entity();
            if (a.stage().ordinal() < Stage.HUNTING.ordinal()) {
                answerer.forceStage(Stage.HUNTING); // it comes fast
            }
            answerer.holdAnger(true); // ...and stays so, whatever it hears on the way
            CLOCKS.computeIfAbsent(level, l -> new HashMap<>()).remove(a.instance());
            calls(level).add(call);
            Tremor.LOGGER.info("Summon: tremor #{} (mass {}) answers tremor #{}'s call {}", a.instance(), a.mass(),
                    caller.instance(), from);
        }
        caller.speedCap = 0; // it stands: braking to a stand, its route kept for after
        if (call == null) {
            // Nobody comes, but the call is a call all the same: it still stands and its ring still goes out.
            Call alone = new Call(runtime, runtime, now);
            calls(level).add(alone);
        }
    }

    /**
     * {@code runtime}'s tremor calls by ear ({@link Packs}): it stands, rumbles and its ring goes out a moment later, as
     * at a call nobody answers; those it calls are the pack's to send.
     */
    static void callOut(ServerLevel level, TremorRuntime runtime) {
        Vec3 at = runtime.entity().crawler().position();
        level.playSound(null, at.x(), at.y(), at.z(), TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, CALL_VOLUME, 0.5F);
        runtime.entity().speedCap = 0;
        calls(level).add(new Call(runtime, runtime, level.getGameTime()));
    }

    /**
     * One tick of a call; true once it is over. The caller stands for {@link Summon#HOLD_TICKS}, then its ring goes out;
     * the answer goes for it all the while and, in contact, flows into it.
     */
    private static boolean step(ServerLevel level, Call call, long now) {
        TremorEntity c = call.caller.entity(), a = call.answerer.entity();
        boolean alone = call.answerer == call.caller;
        if (!call.pours.isEmpty()) {
            Ritual.flow(call.pours, now); // the caller goes on at its own speed meanwhile (the owner: it never waits)
            if (call.pours.isEmpty() && c != null) {
                Tremor.LOGGER.info("Summon: tremor #{} is now of mass {}", c.instance(), c.mass());
            }
            return call.pours.isEmpty();
        }
        if (c == null || c.instance() != call.callerId || c.leaving() || c.absorbed() || call.caller.absorbed()) {
            release(call, c == null || c.leaving() ? "its caller is gone" : "its caller took someone");
            return true;
        }
        long since = now - call.called;
        if (since < Summon.HOLD_TICKS) {
            c.speedCap = 0; // it stands: braking, not stopped dead
        } else if (!call.ringSent) {
            call.ringSent = true;
            Vec3 at = c.crawler().position();
            ResonanceArrows.callRing(level, at, tremor.core.shape.Ripple.ringNormal(c.crawler().normal()));
            level.playSound(null, at.x(), at.y(), at.z(), TremorSounds.RIPPLE.get(), SoundSource.HOSTILE,
                    CALL_VOLUME, 0.6F);
            c.speedCap = Double.POSITIVE_INFINITY;
            Tremor.LOGGER.info("Summon: tremor #{}'s ring goes out", c.instance());
        }
        if (alone) {
            return call.ringSent;
        }
        if (a == null || a.leaving() || a.absorbed() || call.answerer.absorbed()) {
            c.speedCap = Double.POSITIVE_INFINITY;
            Tremor.LOGGER.info("Summon: tremor #{}'s answer is gone before it came", c.instance());
            return true;
        }
        Vec3 ca = c.crawler().position(), aa = a.crawler().position();
        double distance = Math.hypot(ca.x() - aa.x(), ca.z() - aa.z());
        double contact = contact(c, a);
        if (distance <= contact) {
            boolean calm = c.stage().ordinal() < Stage.HUNTING.ordinal();
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Summon: tremor #%d reaches tremor #%d %.1f s after the "
                            + "call%s", a.instance(), c.instance(), since / 20.0, calm ? String.format(Locale.ROOT,
                            "; the caller has calmed (%s, anger %.0f), it flows in all the same: the creature has grown",
                            c.stage(), c.anger()) : String.format(Locale.ROOT, "; the caller goes on at %s, anger %.0f",
                            c.stage(), c.anger())));
            call.answerer.holdAnger(call.heldBefore);
            call.pours.add(Ritual.pour(call.answerer, call.caller, now, "Summon"));
            c.speedCap = Double.POSITIVE_INFINITY;
            return false;
        }
        if (since % 40 == 0) {
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Summon: tremor #%d is %.1f blocks behind tremor #%d (it at "
                    + "%.1f b/s, the caller at %.1f b/s)", a.instance(), distance, c.instance(), a.crawler().speed(),
                    c.crawler().speed()));
        }
        if (since > Summon.GIVE_UP_SECONDS * 20) {
            c.speedCap = Double.POSITIVE_INFINITY;
            release(call, String.format(Locale.ROOT, "it has not come in %.0f s, %.0f blocks off",
                    Summon.GIVE_UP_SECONDS, distance));
            return true;
        }
        if (since % Ritual.AIM_TICKS == 0) {
            // Aimed at where the caller is, it braked short of it each time and trailed six blocks behind a seeking
            // caller (the run): it goes for a point ahead of the caller instead, which it never reaches before contact.
            Vec3 ahead = c.crawler().forward();
            double h = Math.hypot(ahead.x(), ahead.z()), lead = c.crawler().speed() > 0.5 && h > 1e-6
                    ? Math.min(Summon.AIM_AHEAD, distance) / h : 0;
            long goal = call.answerer.snap(BlockPos.containing(ca.x() + ahead.x() * lead, ca.y(),
                    ca.z() + ahead.z() * lead));
            if (goal == SurfaceGraph.NO_NODE) {
                goal = call.answerer.snap(BlockPos.containing(ca.x(), ca.y(), ca.z()));
            }
            if (goal != SurfaceGraph.NO_NODE) {
                call.answerer.moveTo(goal, null);
            }
        }
        return false;
    }

    /** The answer of a call that is over without it is itself again. */
    private static void release(Call call, String why) {
        TremorEntity a = call.answerer.entity();
        if (call.answerer != call.caller && a != null) {
            call.answerer.holdAnger(call.heldBefore);
            if (a.targetKind() == TremorEntity.TargetKind.MANUAL) {
                call.answerer.stop();
            }
            Tremor.LOGGER.info("Summon: tremor #{} no longer answers tremor #{} ({})", a.instance(), call.callerId,
                    why);
        }
        TremorEntity c = call.caller.entity();
        if (c != null) {
            c.speedCap = Double.POSITIVE_INFINITY;
        }
    }

    /**
     * The player the caller hunts (the last it heard), else the nearest within 64 blocks; null if none. Never one in
     * creative or spectator mode, whom a tremor can neither strike nor take: no answer rises behind them.
     */
    private static ServerPlayer hunted(ServerLevel level, TremorRuntime runtime, Vec3 at) {
        UUID quarry = runtime.quarry();
        ServerPlayer player = quarry == null ? null : level.getServer().getPlayerList().getPlayer(quarry);
        if (player != null && player.level() == level && player.isAlive() && !player.isSpectator()
                && !player.isCreative()) {
            return player;
        }
        net.minecraft.world.entity.player.Player near = level.getNearestPlayer(at.x(), at.y(), at.z(), 64,
                net.minecraft.world.entity.EntitySelector.NO_CREATIVE_OR_SPECTATOR);
        return near instanceof ServerPlayer p ? p : null;
    }

    /**
     * A new natural tremor rises {@link #RISE_DISTANCE} blocks behind {@code player} (away from where they look, a
     * little to either side if there is no ground there). Null if there is no ground for one.
     */
    static TremorEntity rise(ServerLevel level, ServerPlayer player) {
        double back = Math.toRadians(player.getYRot()) - Math.PI / 2; // Minecraft's yaw 0 looks along +z: behind is -z
        for (int attempt = 0; attempt < 7; attempt++) {
            double a = back + (attempt + 1) / 2 * (attempt % 2 == 0 ? 1 : -1) * Math.PI / 8;
            BlockPos at = BlockPos.containing(player.getX() + RISE_DISTANCE * Math.cos(a), player.getY(),
                    player.getZ() + RISE_DISTANCE * Math.sin(a));
            TremorEntity entity = TremorManager.spawn(level, at, true, false);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    /** Forgets the calls and clocks of every level (the server stops). */
    static void clear() {
        CLOCKS.clear();
        CALLS.clear();
        HOLDING.clear();
    }

    /** Forgets the calls and clocks of a level (it unloads). */
    static void forget(ServerLevel level) {
        CLOCKS.remove(level);
        CALLS.remove(level);
        HOLDING.remove(level);
    }

    private static List<Call> calls(ServerLevel level) {
        return CALLS.computeIfAbsent(level, l -> new ArrayList<>());
    }
}
