package tremor.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import tremor.Tremor;
import tremor.core.behavior.Mass;
import tremor.core.graph.SurfaceGraph;
import tremor.core.math.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Tremors joining into one bigger tremor (a prototype for 1.5.0: several tremors are one being with a mass,
 * {@link Mass}). Two that join go to each other, the rules that keep tremors apart ({@link TremorManager}) waived for
 * that pair, and once their centres are within {@link Mass#CONTACT_SIDES} side lengths of the bigger hill they flow
 * together over {@link Mass#FLOW_TICKS}: the heavier (the older if they weigh the same) grows to the size of both
 * masses while the other crawls into it and shrinks to nothing, and is then removed. They join by themselves when
 * {@link Mass#joinsByItself} says so, or by {@code /tremor merge}. A heavy tremor divides again once it has been calm
 * for a while ({@link #divide}), or by {@code /tremor split}. Nothing of a join is saved: one under way when the world
 * is saved is lost (and one saved mid-flow comes back as both tremors). Server thread only.
 */
public final class Joining {
    /** Game ticks between two new aims of tremors going to each other: the one they go to moves on meanwhile. */
    static final int AIM_TICKS = 10;
    /** Two tremors that have not met after this long (game ticks) stop going to each other: something is between them. */
    static final int GIVE_UP_TICKS = 60 * 20;
    /** The one flowing in is removed once its hill is this low (blocks), when nobody can tell it from the ground. */
    static final double GONE_HEIGHT = 0.02;
    /** ...or at the latest this long (game ticks) after its hill reached the size of nothing. */
    static final int GONE_TICKS = 40;
    /** Game ticks between two looks for tremors that join by themselves. */
    static final int LOOK_TICKS = 20;
    /** Game ticks the half that divides off crawls away before its hill begins to grow out of the ground. */
    static final int SPLIT_LAG_TICKS = 16;
    /** The one flowing in crawls at least this fast (blocks a second), so that it does arrive. */
    static final double MIN_FLOW_SPEED = 0.5;

    /** Two tremors joining: going to each other, then ({@link #keeper} set) flowing together since {@link #since}. */
    private static final class Join {
        final TremorRuntime a, b;
        final Group group;
        /**
         * A police ({@code a}) flowing back into the huge one that emitted it ({@code b}, {@link Police}): only it goes,
         * and no mass passes (it took none when it came out).
         */
        final boolean back;
        long since;
        TremorRuntime keeper, giver;

        Join(TremorRuntime a, TremorRuntime b, Group group, long now) {
            this(a, b, group, now, false);
        }

        Join(TremorRuntime a, TremorRuntime b, Group group, long now, boolean back) {
            this.a = a;
            this.b = b;
            this.group = group;
            this.since = now;
            this.back = back;
        }

        boolean has(TremorRuntime r) {
            return r == a || r == b;
        }
    }

    /** The tremors of one {@code /tremor merge}, joining pair by pair into one; who asked is told when it is done. */
    private static final class Group {
        final List<TremorRuntime> members;
        final UUID requester;

        Group(List<TremorRuntime> members, UUID requester) {
            this.members = members;
            this.requester = requester;
        }
    }

    private static final Map<ResourceKey<Level>, List<Join>> JOINS = new HashMap<>();
    private static final Map<ResourceKey<Level>, List<Group>> GROUPS = new HashMap<>();

    private Joining() {
    }

    /**
     * {@code /tremor merge}: every tremor within {@code radius} of {@code at} that is free (not leaving, not taken by
     * an Awakening, not joining already) joins the others, pair by pair, into one. Returns how many there are; nothing
     * happens for fewer than two.
     */
    public static int merge(ServerLevel level, Vec3 at, double radius, UUID requester) {
        List<TremorRuntime> members = new ArrayList<>();
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (free(runtime) && entity.crawler().position().distance(at) <= radius) {
                members.add(runtime);
            }
        }
        if (members.size() >= 2) {
            GROUPS.computeIfAbsent(level.dimension(), key -> new ArrayList<>()).add(new Group(members, requester));
        }
        return members.size();
    }

    /**
     * Whether two tremors may stay near each other however near they are ({@link TremorManager}'s crowding): they are
     * joining, they are of the same {@code /tremor merge}, or they would join by themselves once near enough.
     */
    static boolean together(TremorRuntime a, TremorRuntime b) {
        for (Join join : joins(a.level())) {
            if (join.has(a) && join.has(b)) {
                return true;
            }
        }
        for (Group group : groups(a.level())) {
            if (group.members.contains(a) && group.members.contains(b)) {
                return true;
            }
        }
        TremorEntity x = a.entity(), y = b.entity();
        return x != null && y != null && (x.brood() != 0 && x.brood() == y.brood() || Mass.wouldJoin(x.stage(), a.quarry(), x.mass(), y.stage(), b.quarry(),
                y.mass()));
    }

    /**
     * Divides the runtime's tremor (of mass above 1; the caller checked it is {@link #free}): it shrinks over
     * {@link Mass#FLOW_TICKS} to the size of the half it keeps while a new tremor of the other half grows out of it
     * from nothing and crawls away to one side ({@link Mass#away}), the reverse of joining. The new one is as the old
     * one was (natural or not, its anger, its brain on or off, its parameters); the two share a brood and do not keep
     * apart. Returns the new tremor, or null if there was no room for one.
     */
    public static TremorEntity divide(TremorRuntime parent) {
        return divide(parent, Mass.halves(parent.entity().mass())[0], parent.entity().anger());
    }

    /**
     * {@link #divide(TremorRuntime)}, the old one keeping {@code keep} of its mass (1 to its mass less 1), the new one
     * of the rest at {@code anger} (a catch spending part of a pack, {@link Packs#spend}: the rest hunts on).
     */
    static TremorEntity divide(TremorRuntime parent, int keep, double anger) {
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
        child.setAnger(anger);
        if (anger == p.anger() && c.stage() != p.stage()) {
            child.forceStage(p.stage()); // the anger alone may fall short of a stage held since it was reached
        }
        child.setAi(p.aiEnabled());
        child.holdAnger(parent.angerHeld());
        int brood = p.brood() != 0 ? p.brood() : p.instance();
        p.setBrood(brood);
        c.setBrood(brood);
        int[] halves = {keep, p.mass() - keep};
        Tremor.LOGGER.info("Tremor #{} of mass {} divides: it keeps {}, tremor #{} of mass {} grows out of it",
                p.instance(), p.mass(), halves[0], c.instance(), halves[1]);
        double side = p.shape().sigmaSide();
        p.setMass(halves[0]);
        p.easeMass(p.shownMass(), halves[0], now);
        c.setMass(halves[1]);
        // It begins to grow a little after it set off: grown in the middle of the one it leaves, the two hills drawn
        // one on top of the other rose into a tower (the film).
        c.easeMass(0, halves[1], now + SPLIT_LAG_TICKS);
        p.calmSince = -1;
        Vec3 forward = p.crawler().forward();
        double[] to = Mass.away(at.x(), at.z(), forward.x(), forward.z(), side, level.random.nextDouble(),
                level.random.nextDouble(), level.random.nextDouble());
        long goal = child.snap(BlockPos.containing(to[0], at.y() + 1, to[1]));
        if (goal != SurfaceGraph.NO_NODE) {
            child.moveTo(goal, null);
        }
        return c;
    }

    /**
     * A tremor heavier than it was born that has been calm (DORMANT and free, not in a frenzy) for
     * {@link Mass#CALM_TICKS} divides ({@link #divide}), keeping no less than it was born with; each half begins to
     * count again.
     */
    private static void calm(ServerLevel level, long now) {
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (entity == null) {
                continue;
            }
            if (entity.stage() != tremor.core.behavior.Stage.DORMANT || entity.frenzy() || !free(runtime)) {
                entity.calmSince = -1;
            } else if (entity.calmSince < 0) {
                entity.calmSince = now;
            } else if (entity.mass() > entity.born() && now - entity.calmSince >= Mass.CALM_TICKS && !entity.massEasing(now)
                    && !tremor.lair.Lairs.keepsWhole(level, entity)) { // the big one of a lair stays whole there
                divide(runtime, Math.max(entity.born(), Mass.halves(entity.mass())[0]), entity.anger());
            }
        }
    }

    /** After the level's tremors have moved: joins go on, new ones start, the groups of commands go on pairing. */
    static void tick(ServerLevel level) {
        long now = level.getGameTime();
        List<Join> joins = joins(level);
        for (Join join : List.copyOf(joins)) {
            if (step(join, now)) {
                joins.remove(join);
                for (TremorRuntime runtime : List.of(join.a, join.b)) {
                    if (runtime.entity() != null) {
                        runtime.entity().speedCap = Double.POSITIVE_INFINITY; // free to crawl as fast as it likes
                    }
                }
            }
        }
        for (Group group : List.copyOf(groups(level))) {
            pair(level, group, now);
        }
        if (now % LOOK_TICKS == 0) {
            look(level, now);
        }
        calm(level, now);
    }

    /** Forgets every join (the server stops). */
    static void clear() {
        JOINS.clear();
        GROUPS.clear();
    }

    /** Forgets the joins of a level (it unloads). */
    static void forget(ServerLevel level) {
        JOINS.remove(level.dimension());
        GROUPS.remove(level.dimension());
    }

    /**
     * Whether the runtime's tremor may start joining: there, not leaving, not taken by an Awakening, not busy, not pulled
     * into a node ({@link Traps}), nobody's police (a police only flows back into its own huge one, {@link #flowBack}).
     */
    public static boolean free(TremorRuntime runtime) {
        TremorEntity entity = runtime.entity();
        if (entity == null || entity.leaving() || entity.absorbed() || runtime.absorbed() || Traps.pulled(runtime)
                || entity.parent() != 0 || Summons.answering(runtime)) {
            return false;
        }
        for (Join join : joins(runtime.level())) {
            if (join.has(runtime)) {
                return false;
            }
        }
        for (Group group : groups(runtime.level())) {
            if (group.members.contains(runtime)) {
                return false;
            }
        }
        return true;
    }

    /** Whether the runtime's tremor can go on joining: there, not leaving, not taken by an Awakening. */
    private static boolean present(TremorRuntime runtime) {
        TremorEntity entity = runtime.entity();
        return entity != null && !entity.leaving() && !entity.absorbed() && !runtime.absorbed();
    }

    /**
     * Pairs of free tremors that join by themselves ({@link Mass#joinsByItself}) start going to each other; not two of
     * a pack each after a player of its own ({@link Packs#apart}).
     */
    private static void look(ServerLevel level, long now) {
        List<TremorRuntime> free = new ArrayList<>();
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            if (free(runtime) && !runtime.entity().frenzy()) {
                free.add(runtime);
            }
        }
        for (int i = 0; i < free.size(); i++) {
            for (int j = i + 1; j < free.size(); j++) {
                TremorRuntime a = free.get(i), b = free.get(j);
                TremorEntity x = a.entity(), y = b.entity();
                // The pair's own rule first, then whether both are still free (one may have begun a join in this loop):
                // asked of every pair the other way round, 200 calm tremors made 40 000 such asks a second, one tick.
                if (x != null && y != null && Mass.joinsByItself(x.stage(), a.quarry(), x.mass(), y.stage(), b.quarry(),
                        y.mass(), horizontal(x, y)) && free(a) && free(b) && !Packs.apart(a, b)) {
                    start(level, new Join(a, b, null, now), "both after the same player");
                }
            }
        }
    }

    /** A group of a command with no join under way joins its nearest two; done, it tells who asked. */
    private static void pair(ServerLevel level, Group group, long now) {
        group.members.removeIf(runtime -> !present(runtime));
        for (Join join : joins(level)) {
            if (join.group == group) {
                return;
            }
        }
        if (group.members.size() < 2) {
            groups(level).remove(group);
            TremorEntity last = group.members.isEmpty() ? null : group.members.get(0).entity();
            tell(level, group.requester, last == null ? "The tremors to join are gone"
                    : "Tremors joined into tremor #" + last.instance() + ", mass " + last.mass());
            return;
        }
        double[][] xz = new double[group.members.size()][];
        for (int i = 0; i < xz.length; i++) {
            Vec3 at = group.members.get(i).entity().crawler().position();
            xz[i] = new double[]{at.x(), at.z()};
        }
        int[] nearest = Mass.nearestPair(xz);
        start(level, new Join(group.members.get(nearest[0]), group.members.get(nearest[1]), group, now), "a command");
    }

    /**
     * Two free tremors ({@link #free}) start going to each other to join, as two that join by themselves do; for the
     * shards' ritual ({@link Ritual}), which picks the pairs. Unlike joining by itself, no mass limit.
     */
    static void join(TremorRuntime a, TremorRuntime b, String why) {
        start(a.level(), new Join(a, b, null, a.level().getGameTime()), why);
    }

    /**
     * A police ({@code police}) flows back into the huge one that emitted it ({@code parent}, {@link Police}): it crawls
     * to it, slowing as it nears as two joining do, and flows into it as a join does, but the huge one does not go to
     * meet it, and no mass passes. The caller checked both are there and the huge one is {@link #free}.
     */
    static void flowBack(TremorRuntime police, TremorRuntime parent) {
        ServerLevel level = police.level();
        Join join = new Join(police, parent, null, level.getGameTime(), true);
        joins(level).add(join);
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Police #%d goes back to tremor #%d, %.0f blocks away",
                police.entity().instance(), parent.entity().instance(), horizontal(police.entity(), parent.entity())));
        aim(join);
    }

    /** Whether the runtime's tremor is flowing back into its huge one ({@link #flowBack}), coming or flowing in. */
    static boolean flowingBack(TremorRuntime police) {
        for (Join join : joins(police.level())) {
            if (join.back && join.a == police) {
                return true;
            }
        }
        return false;
    }

    /** Whether the runtime's tremor is flowing into its huge one now, past the coming: too late to call it off. */
    static boolean flowingIn(TremorRuntime police) {
        for (Join join : joins(police.level())) {
            if (join.back && join.a == police && join.keeper != null) {
                return true;
            }
        }
        return false;
    }

    /** A police coming back is called off before it flows in ({@link Police}: it heard something); false if too late. */
    static boolean callOff(TremorRuntime police) {
        for (Join join : joins(police.level())) {
            if (join.back && join.a == police && join.keeper == null) {
                joins(police.level()).remove(join);
                stop(police);
                if (police.entity() != null) {
                    police.entity().speedCap = Double.POSITIVE_INFINITY;
                }
                return true;
            }
        }
        return false;
    }

    private static void start(ServerLevel level, Join join, String why) {
        joins(level).add(join);
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Tremor #%d and tremor #%d go to each other to join (%s), %.0f "
                        + "blocks apart", join.a.entity().instance(), join.b.entity().instance(), why,
                horizontal(join.a.entity(), join.b.entity())));
        aim(join);
    }

    /** One tick of a join; true once it is over (done, or given up). */
    private static boolean step(Join join, long now) {
        if (join.keeper == null) {
            if (!present(join.a) || !present(join.b) || now - join.since > GIVE_UP_TICKS) {
                stop(join.a);
                stop(join.b);
                if (join.group != null && present(join.a) && present(join.b)) {
                    // They cannot meet: the command gives up rather than send the same two again and again.
                    groups(join.a.level()).remove(join.group);
                    tell(join.a.level(), join.group.requester, "The tremors to join could not reach each other");
                }
                Tremor.LOGGER.info("Two tremors going to each other to join no longer do");
                return true;
            }
            TremorEntity x = join.a.entity(), y = join.b.entity();
            boolean aKeeps = !join.back && Mass.firstKeeps(x.mass(), x.instance(), y.mass(), y.instance());
            double contact = Mass.CONTACT_SIDES * (aKeeps ? x : y).shape().sigmaSide(), distance = horizontal(x, y);
            x.speedCap = Mass.meetingSpeed(distance, contact);
            if (!join.back) {
                y.speedCap = x.speedCap; // the huge one a police comes back to goes its own way meanwhile
            }
            if (distance <= contact) {
                flow(join, aKeeps ? join.a : join.b, aKeeps ? join.b : join.a, now);
            } else if ((now - join.since) % AIM_TICKS == 0) {
                aim(join);
            }
            return false;
        }
        TremorEntity keeper = join.keeper.entity(), giver = join.giver.entity();
        if (giver == null) {
            return true; // removed meanwhile: the keeper grows on to its new size all the same
        }
        if (keeper == null || keeper.leaving() || keeper.absorbed()) {
            // Nothing left to flow into: the one flowing in grows back to its own size.
            giver.easeMass(giver.shownMass(), giver.mass(), now);
            stop(join.giver);
            return true;
        }
        if (!giver.massEasing(now) && (giver.crawler().amplitude() < GONE_HEIGHT
                || now - join.since > Mass.FLOW_TICKS + GONE_TICKS)) {
            Tremor.LOGGER.info("Tremor #{} has flowed into tremor #{}, which is now of mass {}", giver.instance(),
                    keeper.instance(), keeper.mass());
            TremorManager.despawn(join.giver);
            if (join.group != null) {
                join.group.members.remove(join.giver);
            }
            return true;
        }
        if ((now - join.since) % AIM_TICKS == 0) {
            goTo(join.giver, keeper);
        }
        return false;
    }

    /**
     * They flow together: the keeper stops and grows to the size of both masses while the giver crawls into it and
     * shrinks to nothing, both over {@link Mass#FLOW_TICKS}. The keeper has the whole mass from now on.
     */
    private static void flow(Join join, TremorRuntime keeper, TremorRuntime giver, long now) {
        join.keeper = keeper;
        join.giver = giver;
        join.since = now;
        TremorEntity k = keeper.entity(), g = giver.entity();
        if (join.back) {
            Tremor.LOGGER.info("Police #{} flows back into tremor #{}, which stays of mass {}", g.instance(),
                    k.instance(), k.mass());
        } else {
            int mass = k.mass() + g.mass();
            Tremor.LOGGER.info("Tremor #{} flows into tremor #{}: mass {} and {} make {}", g.instance(), k.instance(),
                    g.mass(), k.mass(), mass);
            k.setMass(mass);
            k.easeMass(k.shownMass(), mass, now);
        }
        g.easeMass(g.shownMass(), 0, now);
        // Coming back into a huge one that goes on its way, it keeps up with it too.
        g.speedCap = Math.max(MIN_FLOW_SPEED, horizontal(k, g) / (Mass.FLOW_TICKS / 20.0))
                + (join.back ? k.crawler().speed() : 0);
        if (!join.back) {
            k.speedCap = 0; // it brakes where it is, slow by now (Mass.meetingSpeed): the other comes into it
            keeper.stop();
        } // a huge one goes on with what it does (a run-over, a hunt) while its police flows back into it
        goTo(giver, k);
    }

    /** Each goes for where the other is now; a police coming back alone. */
    private static void aim(Join join) {
        TremorEntity x = join.a.entity(), y = join.b.entity();
        goTo(join.a, y);
        if (!join.back) {
            goTo(join.b, x);
        }
    }

    /** The runtime's tremor heads for where {@code other} is (a {@code goto}, which sounds do not override). */
    private static void goTo(TremorRuntime runtime, TremorEntity other) {
        Vec3 at = other.crawler().position();
        long goal = runtime.snap(BlockPos.containing(at.x(), at.y(), at.z()));
        if (goal != SurfaceGraph.NO_NODE) {
            runtime.moveTo(goal, null);
        }
    }

    /** Drops the goto a join gave it, if it is still there. */
    private static void stop(TremorRuntime runtime) {
        TremorEntity entity = runtime.entity();
        if (entity != null && entity.targetKind() == TremorEntity.TargetKind.MANUAL) {
            runtime.stop();
        }
    }

    private static void tell(ServerLevel level, UUID player, String message) {
        ServerPlayer receiver = player == null ? null : level.getServer().getPlayerList().getPlayer(player);
        if (receiver != null) {
            receiver.sendSystemMessage(Component.literal(message));
        }
        Tremor.LOGGER.info(message);
    }

    private static double horizontal(TremorEntity a, TremorEntity b) {
        Vec3 p = a.crawler().position();
        return TremorManager.horizontal(b, p.x(), p.z());
    }

    private static List<Join> joins(ServerLevel level) {
        return JOINS.computeIfAbsent(level.dimension(), key -> new ArrayList<>());
    }

    private static List<Group> groups(ServerLevel level) {
        return GROUPS.computeIfAbsent(level.dimension(), key -> new ArrayList<>());
    }
}
