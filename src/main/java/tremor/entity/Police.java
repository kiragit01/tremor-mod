package tremor.entity;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import tremor.Tremor;
import tremor.config.TremorConfig;
import tremor.core.behavior.Mass;
import tremor.core.behavior.PoliceRules;
import tremor.core.behavior.Stage;
import tremor.core.behavior.SurfacePicker;
import tremor.core.math.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * The police of the huge tremors (a prototype for 1.5.0; the user, 2026-11-12): a huge tremor ({@link Mass#HUGE}) cannot
 * get into places much narrower than its hill ({@link tremor.core.surface.Room}), so it emits small tremors of mass 1,
 * its police. They come out when it lost the player (with its sleuths), when what it hunts is in a place closed to it,
 * and by {@code /tremor police}; at most {@link PoliceRules#MAX_OUT} at a time, one every 0.75 s, without taking any of
 * its mass: each grows from nothing in the big hill and crawls out of it, as the half that divides off does in
 * {@link Joining}. First they comb the ground near it, each its own way ({@link PoliceRules#combPoint}), hunting with
 * its anger and searching there as a hunt does; they hear and hunt the player like any tremor. A sleuth that goes off
 * is answered by the nearest police that is free, or a new one comes out if none is ({@link #answer}). Calm (its search
 * run out with nothing found, or asleep), a police crawls back and flows into the huge one ({@link Joining#flowBack}, no
 * mass added); one that hears something on the way turns back to hunt. If the huge one is gone its police become
 * ordinary tremors. Whose police a tremor is, is saved ({@link TremorEntity#parent}); the rest is not. Server thread
 * only; every number here is provisional.
 */
public final class Police {
    /** A police comes out at least this much over the anger of a hunt, at most just under the top. */
    static final double HUNT_MARGIN = 5;
    /** How far around its combing point a police's first leg may end (blocks): the point is snapped to the ground. */
    static final double COMB_SNAP = 3;

    /** A place a new police is to go to when it comes out, with the one it is after and the anger it adds. */
    private record Mark(Vec3 at, ServerPlayer player, double bonus) {
    }

    /** What a huge tremor still has to send out, and when it may send the next. */
    private static final class Squad {
        /** Police still to come out to comb. */
        int pending;
        /** Places new police are to go to when they come out (a sleuth went off there). */
        final Deque<Mark> marks = new ArrayDeque<>();
        long nextAt;
        /** The way the first police went (radians); each next one goes round by the golden angle. */
        final double base;
        int sent;

        Squad(double base) {
            this.base = base;
        }
    }

    private static final Map<ResourceKey<Level>, Map<Integer, Squad>> SQUADS = new HashMap<>();
    /** Police whose search ran out with nothing found: they go back as soon as they can. */
    private static final Set<TremorRuntime> DONE = new HashSet<>();
    /** Police going back, since when: anything they hear after that turns them back to hunt. */
    private static final Map<TremorRuntime, Long> GOING_BACK = new HashMap<>();

    private Police() {
    }

    /**
     * {@code parent} (huge) sends up to {@code count} police out to comb the ground near it, as many as fit under
     * {@link PoliceRules#MAX_OUT} with those out and on their way; returns how many will come.
     */
    public static int send(TremorRuntime parent, int count, String why) {
        if (!emits(parent)) {
            return 0;
        }
        Squad squad = squad(parent);
        int n = Math.max(0, Math.min(count, room(parent, squad)));
        squad.pending += n;
        if (n > 0) {
            Tremor.LOGGER.info("Tremor #{} sends {} police out ({})", parent.entity().instance(), n, why);
        }
        return n;
    }

    /**
     * Something went off at {@code at} for the huge {@code parent} (a sleuth stepped on, or it cannot get where it
     * hunts): the nearest of its police that is free (not flowing into it already) goes there, {@code bonus} more anger;
     * with none free a new one comes out to go there, if fewer than {@link PoliceRules#MAX_OUT} are out. Returns what
     * happened, for the log.
     */
    public static String answer(TremorRuntime parent, Vec3 at, ServerPlayer player, double bonus, String why) {
        if (!emits(parent)) {
            return "nobody: tremor #" + (parent.entity() == null ? 0 : parent.entity().instance())
                    + " sends no police now";
        }
        TremorRuntime nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (TremorRuntime police : police(parent)) {
            double d = police.entity().crawler().position().distance(at);
            if (!Joining.flowingIn(police) && d < best) {
                best = d;
                nearest = police;
            }
        }
        if (nearest == null) {
            Squad squad = squad(parent);
            if (room(parent, squad) <= 0) {
                return "nobody: all its police are out and busy";
            }
            squad.marks.add(new Mark(at, player, bonus));
            return "a new police comes out to go there (" + why + ")";
        }
        go(nearest, at, player, bonus);
        return String.format(Locale.ROOT, "police #%d goes there, %.0f blocks off (%s)", nearest.entity().instance(),
                best, why);
    }

    /**
     * The huge {@code runtime} lost the one it hunted around {@code where}: it scatters its sleuths there
     * ({@link Sleuths}) and its police come out to comb the ground near it.
     */
    static void lost(TremorRuntime runtime, Vec3 where) {
        Sleuths.scatter(runtime, where, "it lost the player");
        send(runtime, PoliceRules.MAX_OUT, "it lost the player");
    }

    /**
     * {@code /tremor carry}: a police of the huge {@code parent} comes out now, whatever the wait between two; null if
     * it sends none now.
     */
    public static TremorRuntime sendNow(TremorRuntime parent) {
        if (!emits(parent)) {
            return null;
        }
        TremorEntity c = bud(parent, squad(parent), null);
        return c == null ? null : TremorManager.byInstance(parent.level(), c.instance());
    }

    /** A police's search ran out with nothing found ({@link TremorMind}): it goes back once it can. */
    static void searchedOut(TremorRuntime police) {
        DONE.add(police);
    }

    /** The police of {@code parent} out now (coming back included). */
    static List<TremorRuntime> police(TremorRuntime parent) {
        List<TremorRuntime> police = new ArrayList<>();
        TremorEntity p = parent.entity();
        if (p == null) {
            return police;
        }
        for (TremorRuntime runtime : TremorManager.runtimes(parent.level())) {
            TremorEntity e = runtime.entity();
            if (e != null && e.parent() == p.instance()) {
                police.add(runtime);
            }
        }
        return police;
    }

    /** The huge tremor whose police {@code runtime} is, or null (it is nobody's, or that one is gone). */
    public static TremorRuntime parent(TremorRuntime runtime) {
        TremorEntity e = runtime.entity();
        return e == null || e.parent() == 0 ? null : TremorManager.byInstance(runtime.level(), e.parent());
    }

    /** After the tremors moved: police come out, go back, or are let go when their huge one is gone. */
    static void tick(ServerLevel level) {
        long now = level.getGameTime();
        Map<Integer, Squad> squads = SQUADS.get(level.dimension());
        if (squads != null) {
            for (Map.Entry<Integer, Squad> entry : List.copyOf(squads.entrySet())) {
                TremorRuntime parent = TremorManager.byInstance(level, entry.getKey());
                Squad squad = entry.getValue();
                if (parent == null) {
                    squads.remove(entry.getKey());
                } else if (!emits(parent)) {
                    squad.pending = 0; // taken by an Awakening, leaving, no longer huge: no more come out
                    squad.marks.clear();
                } else if ((squad.pending > 0 || !squad.marks.isEmpty()) && now >= squad.nextAt
                        && police(parent).size() < PoliceRules.MAX_OUT) {
                    Mark mark = squad.marks.poll();
                    if (mark == null) {
                        squad.pending--;
                    }
                    if (bud(parent, squad, mark) != null) {
                        squad.nextAt = now + PoliceRules.INTERVAL_TICKS;
                    }
                }
            }
        }
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity e = runtime.entity();
            if (e == null || e.parent() == 0) {
                continue;
            }
            TremorRuntime parent = parent(runtime);
            if (parent == null) {
                e.setParent(0);
                DONE.remove(runtime);
                GOING_BACK.remove(runtime);
                Tremor.LOGGER.info("Police #{}: its huge tremor is gone, it is an ordinary tremor now", e.instance());
                continue;
            }
            Long since = GOING_BACK.get(runtime);
            if (since != null) {
                if (!Joining.flowingBack(runtime)) {
                    GOING_BACK.remove(runtime); // flowed in, or could not get there: it may try again
                } else if (e.stage() != Stage.DORMANT && e.lastHeard() != null && e.lastHeard().gameTime() > since
                        && Joining.callOff(runtime)) {
                    // still asleep, what it heard did not stir it: called off it was calm again a tick later and
                    // sent back, called off and sent back every 2 s (qa-base, 22 times in 10 s for three police)
                    GOING_BACK.remove(runtime);
                    Tremor.LOGGER.info("Police #{} heard something ({}) on its way back: it hunts again",
                            e.instance(), e.lastHeard().event());
                }
                continue;
            }
            boolean calm = DONE.contains(runtime) || e.stage() == Stage.DORMANT;
            if (calm && present(parent) && !e.leaving() && !e.absorbed()) {
                DONE.remove(runtime);
                GOING_BACK.put(runtime, now);
                Joining.flowBack(runtime, parent);
            }
        }
        DONE.removeIf(runtime -> runtime.entity() == null);
        GOING_BACK.keySet().removeIf(runtime -> runtime.entity() == null);
    }

    /** Forgets everything (the server stops). */
    static void clear() {
        SQUADS.clear();
        DONE.clear();
        GOING_BACK.clear();
    }

    /** Forgets what the huge tremors of a level were to send (it unloads). */
    static void forget(ServerLevel level) {
        SQUADS.remove(level.dimension());
        DONE.removeIf(runtime -> runtime.level() == level);
        GOING_BACK.keySet().removeIf(runtime -> runtime.level() == level);
    }

    /** For {@code /tremor info}: whose police it is, or the police it has out and still to send; null if neither. */
    public static String describe(TremorRuntime runtime) {
        TremorEntity e = runtime.entity();
        if (e == null) {
            return null;
        }
        TremorRuntime parent = parent(runtime);
        if (parent != null) {
            return String.format(Locale.ROOT, "Police of tremor #%d%s", e.parent(), Joining.flowingIn(runtime)
                    ? ", flowing back into it" : GOING_BACK.containsKey(runtime) ? ", going back to it"
                    : DONE.contains(runtime) ? ", searched out" : "");
        }
        if (!Mass.huge(e.mass())) {
            return null;
        }
        StringBuilder text = new StringBuilder("Huge: police out");
        List<TremorRuntime> police = police(runtime);
        if (police.isEmpty()) {
            text.append(" none");
        }
        for (TremorRuntime p : police) {
            Vec3 at = p.entity().crawler().position();
            text.append(String.format(Locale.ROOT, " #%d (%s, %.0f blocks off)", p.entity().instance(),
                    p.entity().stage().name().toLowerCase(Locale.ROOT), at.distance(e.crawler().position())));
        }
        Map<Integer, Squad> squads = SQUADS.get(runtime.level().dimension());
        Squad squad = squads == null ? null : squads.get(e.instance());
        if (squad != null && squad.pending + squad.marks.size() > 0) {
            text.append(String.format(Locale.ROOT, "; %d more to come out", squad.pending + squad.marks.size()));
        }
        text.append(String.format(Locale.ROOT, "; %d sleuths crawling", Sleuths.count(runtime)));
        return text.toString();
    }

    /** {@code /tremor police [n]}: the huge tremor the command goes to sends n police out (3 by default). */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("police")
                .executes(ctx -> send(ctx, PoliceRules.MAX_OUT))
                .then(Commands.argument("count", IntegerArgumentType.integer(1, PoliceRules.MAX_OUT))
                        .executes(ctx -> send(ctx, IntegerArgumentType.getInteger(ctx, "count"))));
    }

    private static int send(CommandContext<CommandSourceStack> ctx, int count) {
        CommandSourceStack source = ctx.getSource();
        TremorRuntime runtime = target(source);
        if (runtime == null) {
            return 0;
        }
        int sent = send(runtime, count, "a command");
        if (sent == 0) {
            source.sendFailure(Component.literal("Tremor #" + runtime.entity().instance() + " has "
                    + police(runtime).size() + " police out already, or sends none now"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Tremor #%d sends %d police out",
                runtime.entity().instance(), sent)), false);
        return sent;
    }

    /** The huge tremor a command goes to ({@code /tremor probe select}, else the nearest); null, told, if none. */
    static TremorRuntime target(CommandSourceStack source) {
        TremorRuntime runtime = tremor.debug.DebugProbe.tremor(source.getLevel(), source.getPlayer(),
                source.getPosition().x, source.getPosition().y, source.getPosition().z);
        if (runtime == null || runtime.entity() == null) {
            source.sendFailure(Component.literal("No tremor here"));
            return null;
        }
        TremorRuntime parent = parent(runtime);
        if (parent != null) {
            return parent; // a police: its huge one
        }
        if (!Mass.huge(runtime.entity().mass())) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT, "Tremor #%d is not huge (mass %d, huge "
                    + "from %d: /tremor mass %d)", runtime.entity().instance(), runtime.entity().mass(), Mass.HUGE,
                    Mass.HUGE)));
            return null;
        }
        return runtime;
    }

    // ---- inside ----

    /** Whether {@code parent} is there and huge, and sends police: not taken by an Awakening, not leaving. */
    private static boolean emits(TremorRuntime parent) {
        TremorEntity p = parent.entity();
        return p != null && Mass.huge(p.mass()) && present(parent);
    }

    private static boolean present(TremorRuntime parent) {
        TremorEntity p = parent.entity();
        return p != null && !p.leaving() && !p.absorbed() && !parent.absorbed();
    }

    /** How many more police {@code parent} may send: the most out, less those out and those still to come. */
    private static int room(TremorRuntime parent, Squad squad) {
        return PoliceRules.MAX_OUT - police(parent).size() - squad.pending - squad.marks.size();
    }

    private static Squad squad(TremorRuntime parent) {
        ServerLevel level = parent.level();
        return SQUADS.computeIfAbsent(level.dimension(), key -> new HashMap<>()).computeIfAbsent(
                parent.entity().instance(), key -> new Squad(level.getRandom().nextDouble() * Math.PI * 2));
    }

    /** The police goes to {@code at}, called off on its way back if it was going back. */
    private static void go(TremorRuntime police, Vec3 at, ServerPlayer player, double bonus) {
        Joining.callOff(police);
        GOING_BACK.remove(police);
        DONE.remove(police);
        police.huntAt(at, player, bonus);
    }

    /**
     * A police comes out of {@code parent}: a tremor of mass 1 on its node, its hill growing from nothing a little after
     * it set off (as the half that divides off does, {@link Joining#divide}), hunting with the huge one's anger (at
     * least a hunt's, short of the top) and its last heard sound, its brain on; it goes to {@code mark}, or combs the
     * ground its own way round the huge one. Null if there was no room for it.
     */
    private static TremorEntity bud(TremorRuntime parent, Squad squad, Mark mark) {
        ServerLevel level = parent.level();
        long now = level.getGameTime();
        TremorEntity p = parent.entity();
        Vec3 at = p.crawler().position();
        TremorEntity c = TremorManager.spawn(level, BlockPos.containing(at.x(), at.y(), at.z()), p.natural(), false);
        TremorRuntime child = c == null ? null : TremorManager.byInstance(level, c.instance());
        if (child == null) {
            return null;
        }
        for (Param param : Param.values()) {
            if (p.params().isOverridden(param)) {
                c.params().set(param, p.params().get(param));
            }
        }
        int brood = p.brood() != 0 ? p.brood() : p.instance();
        p.setBrood(brood); // one being: they do not keep apart
        c.setBrood(brood);
        c.setParent(p.instance());
        c.setMass(1);
        c.easeMass(0, 1, now + Joining.SPLIT_LAG_TICKS);
        c.setLastHeard(p.lastHeard());
        double hunt = TremorConfig.COMMON.huntAt.get(), top = TremorConfig.COMMON.awakenAt.get();
        child.setAnger(Math.max(hunt + HUNT_MARGIN, Math.min(top - 1, p.anger())));
        Vec3 aim = mark == null ? null : mark.at();
        if (aim == null) {
            double[] xz = PoliceRules.combPoint(at.x(), at.z(), squad.sent, squad.base, level.getRandom().nextDouble(),
                    level.getRandom().nextDouble());
            Vec3 point = new Vec3(xz[0], at.y(), xz[1]);
            Vec3 ground = SurfacePicker.searchTarget(child.graph(), point, COMB_SNAP,
                    new SplittableRandom(level.getRandom().nextLong()), 24);
            aim = ground != null ? ground : point;
        }
        squad.sent++;
        child.huntAt(aim, mark == null ? null : mark.player(), mark == null ? 0 : mark.bonus());
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Police #%d comes out of tremor #%d and goes to %.0f %.0f %.0f "
                        + "(%s)", c.instance(), p.instance(), aim.x(), aim.y(), aim.z(), mark != null ? "to answer a mark"
                : "to comb the ground"));
        return c;
    }
}
