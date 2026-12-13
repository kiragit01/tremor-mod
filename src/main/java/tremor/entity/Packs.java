package tremor.entity;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import tremor.Tremor;
import tremor.config.Difficulty;
import tremor.config.TremorConfig;
import tremor.core.behavior.Pack;
import tremor.core.behavior.Stage;
import tremor.core.behavior.Summon;
import tremor.core.hearing.Hearing;
import tremor.core.hearing.HearingParams;
import tremor.core.math.Vec3;
import tremor.hearing.Vibration;
import tremor.world.LevelVoxelView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The pack (the owner, 2026-12-10; its rules are {@link Pack}): the tremors of one brood ({@link TremorEntity#brood})
 * are one being, a lone tremor a pack of one. Each remembers the players it heard: where, when, whether running or
 * jumping, how much noise ({@link #heard}); a pack knows what any of it heard. Every half second each pack that knows
 * two players or more (with one, nothing here happens):
 * <ul>
 *   <li>calls by ear: at HUNTING or the peak, hearing players run or jump at places far apart ({@link Pack#scouts}),
 *   one of it stands and rings as at a call ({@link Summons#callOut}), and for each place none of it is after the
 *   nearest free natural tremor there (or one risen near it) joins the pack and goes to hunt there, after the player
 *   heard there; the old call by time ({@link Summons}) is as it was;</li>
 *   <li>closes on one player who alone makes much noise ({@link Pack#loud}), once its scouts have scouted
 *   ({@link Pack#SCOUT_SECONDS}): each of it is told where he was heard and hunts him, hearing nobody else, and those
 *   that come near each other join as two after the same player do ({@link Joining}).</li>
 * </ul>
 * One of a pack hunting a player does not hear another player one of its pack hunts ({@link #ignores}): it looks for
 * its own. A catch with other players about spends only part of the creature, the rest hunting on ({@link #spend}).
 * Packs do not keep apart ({@link Joining#together}: one brood). Nothing is saved. Server thread only.
 */
public final class Packs {
    /** Game ticks between two thoughts of the packs. */
    static final int THINK_TICKS = 10;
    /** Told where the loud one is, a member is told again once he was heard this far (blocks) from there. */
    static final double RETELL = 8;
    /** A scout or what a catch leaves hunts this much over a hunt's anger at least, short of the top. */
    static final double HUNT_MARGIN = 10;
    /** Ticks of server cost kept for {@code /tremor pack}. */
    static final int COST_WINDOW = 200;

    /** What one tremor heard of one player. */
    private static final class Track {
        Vec3 at;
        long when, noiseAt;
        long loudAt = Long.MIN_VALUE / 2;
        double noise;
    }

    private static final class State {
        /** What each tremor heard, by its instance. */
        final Map<Integer, Map<UUID, Track>> ears = new HashMap<>();
        /** The players' names, for the log. */
        final Map<UUID, String> names = new HashMap<>();
        /** The level's packs as last thought over, by pack (the brood, or a lone one's instance). */
        Map<Integer, List<TremorRuntime>> packs = Map.of();
        /** Game time each pack last called by ear. */
        final Map<Integer, Long> calledAt = new HashMap<>();
        /** The player each pack closes on. */
        final Map<Integer, UUID> loud = new HashMap<>();
        /** Where each tremor was last told the loud one was, by its instance. */
        final Map<Integer, Vec3> told = new HashMap<>();
        /** Server time spent (ns) per tick, the last {@link #COST_WINDOW} ticks, and that of this tick so far. */
        final long[] costs = new long[COST_WINDOW];
        int costIndex, costCount;
        long pending;
    }

    private static final Map<ServerLevel, State> STATES = new HashMap<>();
    /** Pack events in the chat too ({@code /tremor pack watch}), for the scripted checks. */
    private static boolean watch;

    private Packs() {
    }

    // ---- what it hears ----

    /** {@code runtime}'s tremor heard {@code vibration} of {@code player}: it remembers where, when, how loud. */
    public static void heard(TremorRuntime runtime, Player player, Vibration vibration) {
        TremorEntity entity = runtime.entity();
        if (entity == null) {
            return;
        }
        long start = System.nanoTime();
        State state = state(runtime.level());
        remember(state, entity, runtime.level().getGameTime(), player, vibration);
        state.pending += System.nanoTime() - start;
    }

    private static void remember(State state, TremorEntity entity, long now, Player player, Vibration vibration) {
        Track track = state.ears.computeIfAbsent(entity.instance(), i -> new HashMap<>())
                .computeIfAbsent(player.getUUID(), u -> new Track());
        track.at = vibration.source();
        track.when = now;
        if (Pack.running(vibration.event(), vibration.note())) {
            track.loudAt = now;
        }
        track.noise = Pack.noise(track.noise, (now - track.noiseAt) / 20.0) + vibration.loudness() * vibration.footing();
        track.noiseAt = now;
        state.names.put(player.getUUID(), player.getGameProfile().getName());
    }

    /**
     * Whether {@code runtime}'s tremor lets {@code vibration} of {@code player} be: one of a pack closing on another
     * player, or one hunting a player while another of its pack hunts this one (the owner: «одна тварь может быть в
     * курсе что одна гонится за другим и что она может искать другого»). It does not go for it nor grow angrier, but
     * if it reaches it the pack still knows where that player is ({@link #remember}). Never a lone one, never with one
     * player about.
     */
    public static boolean ignores(TremorRuntime runtime, Player player, Vibration vibration) {
        TremorEntity entity = runtime.entity();
        State state = STATES.get(runtime.level());
        if (entity == null || entity.brood() == 0 || state == null || !member(runtime)) {
            return false;
        }
        long start = System.nanoTime();
        UUID id = player.getUUID();
        UUID loud = state.loud.get(entity.brood());
        long now = runtime.level().getGameTime();
        boolean ignores = loud != null && !loud.equals(id);
        if (loud == null) {
            List<TremorRuntime> members = state.packs.getOrDefault(entity.brood(), List.of());
            UUID mine = after(state, runtime, members, now);
            for (TremorRuntime other : mine == null || mine.equals(id) ? List.<TremorRuntime>of() : members) {
                ignores |= other != runtime && member(other) && id.equals(after(state, other, members, now));
            }
        }
        if (ignores) {
            HearingParams params = TremorConfig.COMMON.hearingParams();
            Vec3 listener = entity.crawler().position();
            if (vibration.source().distance(listener) <= params.maxDistance()) {
                LevelVoxelView view = new LevelVoxelView(runtime.level());
                if (Hearing.perceived(view, vibration.source(), listener, vibration.loudness(), vibration.footing(),
                        vibration.foliage(view), params) >= params.threshold()) {
                    remember(state, entity, now, player, vibration);
                }
            }
        }
        state.pending += System.nanoTime() - start;
        return ignores;
    }

    /**
     * Whether two of one pack are after two different players ({@link #after}): they do not join by themselves
     * ({@link Joining}), each keeps its own aim. Never with one player about.
     */
    static boolean apart(TremorRuntime a, TremorRuntime b) {
        TremorEntity x = a.entity(), y = b.entity();
        State state = STATES.get(a.level());
        if (state == null || x == null || y == null || x.brood() == 0 || x.brood() != y.brood()) {
            return false;
        }
        List<TremorRuntime> members = state.packs.getOrDefault(x.brood(), List.of());
        long now = a.level().getGameTime();
        UUID p = after(state, a, members, now), q = after(state, b, members, now);
        return p != null && q != null && !p.equals(q);
    }

    // ---- the thought ----

    /** Every game tick, after the tremors moved; the packs think every {@link #THINK_TICKS}. */
    static void tick(ServerLevel level) {
        long start = System.nanoTime();
        State state = state(level);
        long now = level.getGameTime();
        if (now % THINK_TICKS == 0) {
            think(level, state, now);
        }
        state.costs[state.costIndex] = state.pending + System.nanoTime() - start;
        state.costIndex = (state.costIndex + 1) % COST_WINDOW;
        state.costCount = Math.min(COST_WINDOW, state.costCount + 1);
        state.pending = 0;
    }

    private static void think(ServerLevel level, State state, long now) {
        Map<Integer, List<TremorRuntime>> packs = new LinkedHashMap<>();
        Set<Integer> present = new HashSet<>();
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (entity != null) {
                present.add(entity.instance());
            }
            if (member(runtime)) {
                packs.computeIfAbsent(pack(entity), k -> new ArrayList<>()).add(runtime);
            }
        }
        state.ears.keySet().retainAll(present);
        state.told.keySet().retainAll(present);
        for (Map<UUID, Track> ears : state.ears.values()) {
            ears.values().removeIf(track -> (now - track.when) / 20.0 > Pack.ABOUT);
        }
        // A call older than both its waits is read by nothing (it grew by one for every pack that ever called).
        state.calledAt.values().removeIf(t -> now - t >= Math.max(Pack.CALL_AGAIN, Pack.SCOUT_SECONDS) * 20);
        state.packs = packs;
        for (Map.Entry<Integer, List<TremorRuntime>> pack : packs.entrySet()) {
            List<Pack.Heard> known = known(state, level, pack.getValue(), now);
            closeOn(level, state, pack.getKey(), pack.getValue(), known, now);
            if (known.size() >= 2) {
                callByEar(level, state, pack.getKey(), pack.getValue(), known, now);
            }
        }
        state.loud.keySet().retainAll(packs.keySet());
    }

    /**
     * Closes on the loud one ({@link Pack#loud}), once the scouts of its last call have scouted: a pack of two or more
     * that knows two players or more. Each member not after him, or told where he was some way back, is told again.
     */
    private static void closeOn(ServerLevel level, State state, int pack, List<TremorRuntime> members,
                                List<Pack.Heard> known, long now) {
        UUID was = state.loud.get(pack);
        Long called = state.calledAt.get(pack);
        boolean scouting = called != null && now - called < Pack.SCOUT_SECONDS * 20;
        UUID loud = members.size() < 2 || scouting ? null : (UUID) Pack.loud(known, was);
        if (!Objects.equals(loud, was)) {
            if (loud == null) {
                state.loud.remove(pack);
                say(level, String.format(Locale.ROOT, "Pack %d no longer closes on %s", pack, name(state, was)));
            } else {
                state.loud.put(pack, loud);
                say(level, String.format(Locale.ROOT, "Pack %d (%d of it) closes on %s, who alone makes much noise "
                        + "(%s)", pack, members.size(), name(state, loud), noises(state, known)));
            }
        }
        if (loud == null) {
            return;
        }
        Pack.Heard him = known.stream().filter(h -> loud.equals(h.player())).findFirst().orElse(null);
        if (him == null) {
            return;
        }
        Vec3 at = new Vec3(him.x(), him.y(), him.z());
        for (TremorRuntime runtime : members) {
            int instance = runtime.entity().instance();
            Vec3 told = state.told.get(instance);
            if (!loud.equals(runtime.quarry()) || told == null || told.distance(at) > RETELL) {
                runtime.huntAt(at, loud, bonus(runtime.entity()));
                state.told.put(instance, at);
            }
        }
    }

    /**
     * The call by ear: one of the pack at HUNTING or the peak, free to call, hearing players run or jump at places far
     * apart, calls; each place none of it is after gets one scout ({@link #scout}). Not again for
     * {@link Pack#CALL_AGAIN}.
     */
    private static void callByEar(ServerLevel level, State state, int pack, List<TremorRuntime> members,
                                  List<Pack.Heard> known, long now) {
        Long called = state.calledAt.get(pack);
        if (called != null && now - called < Pack.CALL_AGAIN * 20) {
            return;
        }
        Set<UUID> after = new HashSet<>();
        TremorRuntime caller = null;
        for (TremorRuntime runtime : members) {
            UUID quarry = after(state, runtime, members, now);
            if (quarry != null) {
                after.add(quarry);
            }
            if (caller == null && hunting(runtime.entity()) && mayCall(runtime)) {
                caller = runtime;
            }
        }
        if (caller == null) {
            return;
        }
        List<Pack.Place> places = Pack.scouts(known, after);
        if (places.isEmpty()) {
            return;
        }
        state.calledAt.put(pack, now);
        TremorEntity c = caller.entity();
        int brood = c.brood() != 0 ? c.brood() : c.instance();
        c.setBrood(brood);
        Summons.callOut(level, caller);
        StringBuilder heardWho = new StringBuilder();
        for (Pack.Heard h : known) {
            if (h.loudSecondsAgo() <= Pack.CALL_WINDOW) {
                heardWho.append(heardWho.isEmpty() ? "" : ", ").append(name(state, (UUID) h.player()));
            }
        }
        say(level, String.format(Locale.ROOT, "Pack %d: tremor #%d (mass %d, %s, after %s) hears %s running or "
                        + "jumping at places far apart: it calls %d", brood, c.instance(), c.mass(), c.stage(),
                name(state, after(state, caller, members, now)), heardWho, places.size()));
        for (Pack.Place place : places) {
            scout(level, state, caller, brood, members, place);
        }
    }

    /**
     * One scout for {@code place}: the nearest free natural tremor within {@link Summon#ANSWER_RANGE} of it that hunts
     * nobody else, or one risen near it while the dimension is under its cap; it joins the pack and goes to hunt there,
     * after the player heard there.
     */
    private static void scout(ServerLevel level, State state, TremorRuntime caller, int brood,
                              List<TremorRuntime> members, Pack.Place place) {
        UUID player = (UUID) place.player();
        List<TremorRuntime> others = new ArrayList<>();
        List<Summon.Candidate> candidates = new ArrayList<>();
        for (TremorRuntime r : TremorManager.runtimes(level)) {
            TremorEntity e = r.entity();
            if (r == caller || e == null) {
                continue;
            }
            UUID hunts = after(state, r, members, level.getGameTime());
            boolean huntsAnother = hunts != null && !hunts.equals(player);
            others.add(r);
            candidates.add(new Summon.Candidate(TremorManager.horizontal(e, place.x(), place.z()), Joining.free(r),
                    e.natural(), e.frenzy() || !e.aiEnabled() || Summons.inCall(r) || Ritual.holds(e)
                    || huntsAnother));
        }
        int pick = Summon.answerer(candidates);
        TremorRuntime scout = pick >= 0 ? others.get(pick) : null;
        String from;
        if (scout != null) {
            from = String.format(Locale.ROOT, "from %.0f blocks", candidates.get(pick).distance());
        } else if (TremorManager.runtimes(level).size()
                < Difficulty.current().maxTremors(TremorConfig.COMMON.spawn.maxEntities.get())) {
            TremorEntity risen = rise(level, place, caller.entity().crawler().position());
            scout = risen == null ? null : TremorManager.byInstance(level, risen.instance());
            from = scout == null ? "" : String.format(Locale.ROOT, "risen %.0f blocks off",
                    TremorManager.horizontal(risen, place.x(), place.z()));
        } else {
            from = "";
        }
        if (scout == null) {
            say(level, String.format(Locale.ROOT, "Pack %d: nobody answers to scout where %s was (none free, and none "
                    + "may rise)", brood, name(state, player)));
            return;
        }
        scout.entity().setBrood(brood);
        scout.huntAt(new Vec3(place.x(), place.y(), place.z()), player, bonus(scout.entity()));
        if (!members.contains(scout)) {
            members.add(scout); // one of the pack from its first step: it lets the others' players be at once
        }
        say(level, String.format(Locale.ROOT, "Pack %d: tremor #%d (mass %d, %s) scouts where %s was, %s", brood,
                scout.entity().instance(), scout.entity().mass(), scout.entity().stage(), name(state, player), from));
    }

    /**
     * A scout rises near {@code place}: behind the player heard there if they are in the game (out of their sight, as
     * an answer to a call rises), else {@link Summons#RISE_DISTANCE} blocks from it on the pack's side.
     */
    private static TremorEntity rise(ServerLevel level, Pack.Place place, Vec3 pack) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayer((UUID) place.player());
        if (player != null && player.level() == level) {
            return Summons.rise(level, player);
        }
        double toward = Math.atan2(pack.z() - place.z(), pack.x() - place.x());
        for (int attempt = 0; attempt < 7; attempt++) {
            double a = toward + (attempt + 1) / 2 * (attempt % 2 == 0 ? 1 : -1) * Math.PI / 8;
            TremorEntity entity = TremorManager.spawn(level, BlockPos.containing(
                    place.x() + Summons.RISE_DISTANCE * Math.cos(a), place.y(),
                    place.z() + Summons.RISE_DISTANCE * Math.sin(a)), true, false);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    // ---- the catch ----

    /**
     * A catch by {@code runtime}'s tremor of {@code targets} starts ({@code tremor.awakening.AwakeningManager}: it
     * reached one at the peak, its police brought one, its ambush or its swallow took some), before the Awakening takes
     * it. With other players about ({@link Pack#spend}) it divides: what goes with them is the part it spends (the
     * hollow has as many hearts, the trial from {@link tremor.core.behavior.Mass#HUGE}), the rest grows out of it and
     * hunts on, hunting first where it last heard the nearest of the others. Alone, or of mass 1, nothing changes.
     */
    public static void spend(TremorRuntime runtime, List<ServerPlayer> targets) {
        TremorEntity entity = runtime.entity();
        if (entity == null || entity.absorbed() || entity.parent() != 0) {
            return;
        }
        ServerLevel level = runtime.level();
        long now = level.getGameTime();
        State state = STATES.get(level);
        List<TremorRuntime> members = new ArrayList<>(state == null ? List.of()
                : state.packs.getOrDefault(pack(entity), List.of()));
        if (!members.contains(runtime)) {
            members.add(runtime);
        }
        Set<UUID> taken = new HashSet<>();
        for (ServerPlayer target : targets) {
            taken.add(target.getUUID());
        }
        int others = 0;
        boolean othersNow = false;
        Pack.Heard nearest = null;
        Vec3 at = entity.crawler().position();
        for (Pack.Heard h : state == null ? List.<Pack.Heard>of() : known(state, level, members, now)) {
            if (!taken.contains(h.player())) {
                others++;
                othersNow |= h.secondsAgo() <= Pack.NOW;
                if (nearest == null || Math.hypot(h.x() - at.x(), h.z() - at.z())
                        < Math.hypot(nearest.x() - at.x(), nearest.z() - at.z())) {
                    nearest = h;
                }
            }
        }
        int mass = entity.mass();
        Pack.Catch spent = Pack.spend(mass, others, othersNow);
        String who = targets.isEmpty() ? "nobody" : targets.get(0).getGameProfile().getName()
                + (targets.size() > 1 ? " and " + (targets.size() - 1) + " more" : "");
        if (spent.spent() >= mass) {
            if (others > 0) {
                say(level, String.format(Locale.ROOT, "Pack: tremor #%d (mass %d) takes %s whole: alone of its kind, "
                        + "it eats and goes (%d other(s) about)", entity.instance(), mass, who, others));
            }
            return;
        }
        double hunt = TremorConfig.COMMON.huntAt.get(), top = TremorConfig.COMMON.awakenAt.get();
        TremorEntity rest = Joining.free(runtime) && !tremor.lair.Lairs.keepsWhole(level, entity)
                ? Joining.divide(runtime, spent.spent(), Math.min(top - 1, hunt + HUNT_MARGIN)) : null;
        if (rest == null) {
            say(level, String.format(Locale.ROOT, "Pack: tremor #%d (mass %d) would spend %d on %s but cannot divide "
                    + "here: it takes them whole", entity.instance(), entity.mass(), spent.spent(), who));
            return;
        }
        TremorRuntime hunter = TremorManager.byInstance(level, rest.instance());
        if (hunter != null && nearest != null) {
            hunter.stop(); // not aside first, as a calm one divides: straight off toward the others (what it took sinks)
            hunter.huntAt(new Vec3(nearest.x(), nearest.y(), nearest.z()), (UUID) nearest.player(), 0);
        }
        say(level, String.format(Locale.ROOT, "Pack: tremor #%d (mass %d) takes %s: it spends %d on %s (%d other "
                        + "player(s) about, %s), tremor #%d of mass %d hunts on%s", entity.instance(),
                mass, who, spent.spent(), spent.trial() ? "the trial" : "a hollow of " + spent.spent()
                        + " heart(s)", others, othersNow ? "one heard now" : "none heard now", rest.instance(),
                rest.mass(), nearest == null ? "" : ", first where it heard " + name(state, (UUID) nearest.player())));
    }

    // ---- inside ----

    /** Whether the runtime's tremor counts in a pack now: there, not leaving, not taken, nobody's police. */
    private static boolean member(TremorRuntime runtime) {
        TremorEntity entity = runtime.entity();
        return entity != null && !entity.leaving() && !entity.absorbed() && !runtime.absorbed()
                && entity.parent() == 0;
    }

    /** The pack of a tremor: its brood, a lone one its own instance. */
    private static int pack(TremorEntity entity) {
        return entity.brood() != 0 ? entity.brood() : entity.instance();
    }

    private static boolean hunting(TremorEntity entity) {
        return entity.stage().ordinal() >= Stage.HUNTING.ordinal();
    }

    /** Whether it may call now: its brain on, not in a frenzy, a ritual, a call or a join. */
    private static boolean mayCall(TremorRuntime runtime) {
        TremorEntity entity = runtime.entity();
        return entity.aiEnabled() && !entity.frenzy() && Joining.free(runtime) && !Summons.inCall(runtime)
                && !Ritual.holds(entity);
    }

    /** The anger to add so that it hunts {@link #HUNT_MARGIN} over a hunt's anger at least. */
    private static double bonus(TremorEntity entity) {
        return Math.max(0, TremorConfig.COMMON.huntAt.get() + HUNT_MARGIN - entity.anger());
    }

    /**
     * The player {@code runtime}'s tremor is after while it hunts (or seeks): of those its pack heard within
     * {@link Pack#ABOUT}, the one last heard nearest to where its brain is going ({@link TremorRuntime#aim}), within
     * {@link Pack#FAR}; else null. (Not the last player it heard: that one flips with every far step it hears.)
     */
    private static UUID after(State state, TremorRuntime runtime, List<TremorRuntime> members, long now) {
        TremorEntity entity = runtime.entity();
        Vec3 aim = runtime.aim();
        if (entity == null || aim == null || !hunting(entity)) {
            return null;
        }
        UUID after = null;
        double best = Pack.FAR;
        for (TremorRuntime member : members.contains(runtime) ? members : List.of(runtime)) {
            Map<UUID, Track> ears = member.entity() == null ? null : state.ears.get(member.entity().instance());
            for (Map.Entry<UUID, Track> e : ears == null ? Map.<UUID, Track>of().entrySet() : ears.entrySet()) {
                double d = Math.hypot(e.getValue().at.x() - aim.x(), e.getValue().at.z() - aim.z());
                if ((now - e.getValue().when) / 20.0 <= Pack.ABOUT && d <= best) {
                    best = d;
                    after = e.getKey();
                }
            }
        }
        return after;
    }

    /**
     * What the {@code members} know of each player, heard within {@link Pack#ABOUT}: the latest place and time heard,
     * the latest running or jumping, the most noise any heard. Players taken by an Awakening, dead or gone to another
     * dimension are left out.
     */
    private static List<Pack.Heard> known(State state, ServerLevel level, List<TremorRuntime> members, long now) {
        Map<UUID, Pack.Heard> known = new LinkedHashMap<>();
        for (TremorRuntime runtime : members) {
            Map<UUID, Track> ears = runtime.entity() == null ? null : state.ears.get(runtime.entity().instance());
            if (ears == null) {
                continue;
            }
            for (Map.Entry<UUID, Track> e : ears.entrySet()) {
                Track t = e.getValue();
                double ago = (now - t.when) / 20.0;
                if (ago > Pack.ABOUT || gone(level, e.getKey())) {
                    continue;
                }
                double loudAgo = (now - t.loudAt) / 20.0;
                double noise = Pack.noise(t.noise, (now - t.noiseAt) / 20.0);
                Pack.Heard was = known.get(e.getKey());
                boolean later = was == null || ago < was.secondsAgo();
                known.put(e.getKey(), new Pack.Heard(e.getKey(), later ? t.at.x() : was.x(), later ? t.at.y() : was.y(),
                        later ? t.at.z() : was.z(), later ? ago : was.secondsAgo(),
                        was == null ? loudAgo : Math.min(loudAgo, was.loudSecondsAgo()),
                        was == null ? noise : Math.max(noise, was.noise())));
            }
        }
        return new ArrayList<>(known.values());
    }

    /**
     * Whether the player is not one to hunt now: logged out, taken by an Awakening, dead, in another dimension, or in
     * creative mode (heard, but never taken: no scout goes for them, no catch spares itself for them). A test's runner
     * ({@link tremor.debug.Runners}) is in no player list and counts as there.
     */
    private static boolean gone(ServerLevel level, UUID id) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
        if (player == null) {
            return !tremor.debug.Runners.runs(level, id);
        }
        return player.level() != level || !player.isAlive() || player.isCreative()
                || tremor.awakening.AwakeningManager.taken(player);
    }

    private static String name(State state, UUID id) {
        return id == null ? "nobody" : state == null ? id.toString() : state.names.getOrDefault(id, id.toString());
    }

    private static String noises(State state, List<Pack.Heard> known) {
        StringBuilder text = new StringBuilder();
        for (Pack.Heard h : known) {
            text.append(text.isEmpty() ? "" : ", ").append(String.format(Locale.ROOT, "%s %.0f",
                    name(state, (UUID) h.player()), h.noise()));
        }
        return text.toString();
    }

    /** A pack event: logged, and told in the chat while {@code /tremor pack watch} is on. */
    private static void say(ServerLevel level, String text) {
        Tremor.LOGGER.info(text);
        if (watch) {
            for (ServerPlayer player : level.players()) {
                player.sendSystemMessage(Component.literal(text));
            }
        }
    }

    private static State state(ServerLevel level) {
        return STATES.computeIfAbsent(level, l -> new State());
    }

    /** Forgets the packs of every level (the server stops). */
    static void clear() {
        STATES.clear();
    }

    /** Forgets the packs of a level (it unloads). */
    static void forget(ServerLevel level) {
        STATES.remove(level);
    }

    // ---- the command ----

    /** {@code /tremor pack [watch on|off]}: the packs here, what each knows, and what they cost the server. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("pack").executes(Packs::describe)
                .then(Commands.literal("watch")
                        .then(Commands.literal("on").executes(ctx -> watch(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> watch(ctx, false))));
    }

    private static int watch(CommandContext<CommandSourceStack> ctx, boolean on) {
        watch = on;
        ctx.getSource().sendSuccess(() -> Component.literal(on ? "Pack events in the chat" : "Pack events in the log "
                + "only"), false);
        return 1;
    }

    private static int describe(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        State state = STATES.get(level);
        long now = level.getGameTime();
        List<String> lines = new ArrayList<>();
        if (state != null) {
            for (Map.Entry<Integer, List<TremorRuntime>> pack : state.packs.entrySet()) {
                StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "Pack %d:", pack.getKey()));
                for (TremorRuntime r : pack.getValue()) {
                    TremorEntity e = r.entity();
                    if (e != null) {
                        line.append(String.format(Locale.ROOT, " #%d (mass %d, %s, after %s)", e.instance(), e.mass(),
                                e.stage(), name(state, after(state, r, pack.getValue(), now))));
                    }
                }
                List<Pack.Heard> known = known(state, level, pack.getValue(), now);
                for (Pack.Heard h : known) {
                    line.append(String.format(Locale.ROOT, "; %s at %.0f %.0f %.0f %.0f s ago%s, noise %.0f",
                            name(state, (UUID) h.player()), h.x(), h.y(), h.z(), h.secondsAgo(),
                            h.loudSecondsAgo() <= Pack.CALL_WINDOW ? String.format(Locale.ROOT, ", ran %.0f s ago",
                                    h.loudSecondsAgo()) : "", h.noise()));
                }
                UUID loud = state.loud.get(pack.getKey());
                if (loud != null) {
                    line.append("; closes on ").append(name(state, loud));
                }
                lines.add(line.toString());
            }
            long sum = 0, max = 0;
            for (int i = 0; i < state.costCount; i++) {
                sum += state.costs[i];
                max = Math.max(max, state.costs[i]);
            }
            if (state.costCount > 0) {
                lines.add(String.format(Locale.ROOT, "Packs cost the server %.4f ms a tick on average, %.3f ms at most, "
                        + "over the last %d ticks", sum / 1e6 / state.costCount, max / 1e6, state.costCount));
            }
        }
        String text = lines.isEmpty() ? "No pack here" : String.join("\n", lines);
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        Tremor.LOGGER.info(text);
        return lines.size();
    }
}
