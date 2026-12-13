package tremor.core.depth;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tremor.core.chase.ChasePace;

/**
 * The second act's hunt as rules, the same on the server and in the tests' simulated runs: the pursuer
 * ({@link DepthOil}) paced by the mod's shared rule ({@link ChasePace}) so that it stays a breath behind whoever it
 * hunts, lurking under an air pocket, and the oils that bar crossings ({@link DepthBar}). The world (blocks, the beam's
 * geometry) is the caller's: each tick it says where the player is and what the ultraviolet falls on (for a bar, the
 * cells it fills or the crossing it shuts, {@link DepthSight#lights}).
 * <p>
 * The pace: the distance is counted along the pursuer's own quickest way to the player, the hunted's fastest pace is
 * the tunnels' real sprint-swim ({@link DepthAct#SWIM}), and how fast the player is getting away is how fast their
 * distance to the cave (along the open cells) shrinks, eased over half a second. While the player's head is in a
 * pocket's air the pursuer lurks: it comes up to {@value #LURK} cells from the foot of the neck and waits there for the
 * tuning's grace, counted only while it waits there (a quick swimmer sees it arrive and lurk) and in total for that
 * pocket, so that dipping the head out and back cannot renew it; after that it comes regardless. From a pocket the light does not drive it (in the pocket one hardly
 * sees it: one drives it off while swimming). When the player leaves a pocket it was lurking under, it wavers
 * {@value #STIR} of a second before it comes on.
 */
public final class DepthOilHunt {
    /** How near (cells along its way) it lurks to the foot of a pocket's neck. */
    public static final double LURK = 3;
    /** Seconds it wavers when the player it lurked for leaves the pocket. */
    public static final double STIR = 1.5;

    private final DepthTunnels tunnels;
    private final DepthAct act;
    private final ChasePace.Tuning tuning;
    private final Map<Long, Integer> toEnd = new HashMap<>();
    private final List<DepthBar> bars = new ArrayList<>();
    private DepthOil oil;
    private double sheltered, stir, fleeing = Double.NaN, lastToEnd = Double.NaN;
    private boolean lurking, lurked;
    /** The pocket whose grace {@code sheltered} counts, or -1. */
    private int graceOf = -1;
    /** The distance behind, for the report: the least, and the sum and count for the mean, while it hunts. */
    private double least = Double.MAX_VALUE, sum;
    private int count;
    private double behind = Double.NaN;

    public DepthOilHunt(DepthTunnels tunnels, DepthAct act, ChasePace.Tuning tuning) {
        this.tunnels = tunnels;
        this.act = act;
        this.tuning = tuning;
        List<int[]> way = tunnels.way();
        int[] top = way.get(way.size() - 1);
        long start = DepthTunnels.key(top[0], top[1], top[2]);
        ArrayDeque<Long> queue = new ArrayDeque<>();
        toEnd.put(start, 0);
        queue.add(start);
        Map<Long, Integer> cells = tunnels.cells();
        while (!queue.isEmpty()) {
            long c = queue.poll();
            for (int[] d : DepthTunnels.NEIGHBOURS) {
                long n = DepthTunnels.key(DepthTunnels.a(c) + d[0], DepthTunnels.b(c) + d[1], DepthTunnels.k(c) + d[2]);
                int kind = cells.getOrDefault(n, -1);
                if (DepthTunnels.open(kind) && kind != DepthTunnels.NICHE && !toEnd.containsKey(n)) {
                    toEnd.put(n, toEnd.get(c) + 1);
                    queue.add(n);
                }
            }
        }
        for (DepthTunnels.Crossing c : tunnels.barred(act)) {
            bars.add(new DepthBar(tunnels, c));
        }
    }

    public DepthAct act() {
        return act;
    }

    /**
     * Seconds after the player came through the hole that the pursuer sets off after them: so that, coming at its
     * least pace, its head is at the lamp room's far end two seconds and a half after the room's dark has spread there.
     */
    public double setOffAt() {
        return Math.max(1, act.room() + 2.5 - DepthTunnels.ROOM_END / (tuning.floor() * DepthAct.SWIM));
    }

    /**
     * Whether the pursuer sets off now, {@code t} seconds after the player came through the hole, the player at index
     * {@code along} of the way: at {@link #setOffAt}, or at once when the player leaves the lamp room, so that the
     * room's time is never free time in the tunnels beyond it.
     */
    public boolean setsOff(double t, int along) {
        return t >= setOffAt() || along > DepthTunnels.ROOM_END;
    }

    /** The pursuer sets off from the hole's mouth. */
    public void setOff() {
        if (oil == null) {
            oil = new DepthOil(tunnels);
            oil.retreat(act.retreat());
        }
    }

    /** The pursuer, or null before it has set off. */
    public DepthOil oil() {
        return oil;
    }

    public List<DepthBar> bars() {
        return bars;
    }

    /** What the player does and where the light falls, this tick. */
    public record Input(long target, double[] centre, int along, int pocket, boolean oilLit, boolean oilPush,
                        boolean[] barLit, boolean[] barPush) {
    }

    /** What caught the player this tick, if anything. */
    public enum Caught { NONE, PURSUER, BAR }

    /**
     * One tick of {@code dt} seconds. {@code target} the cell the pursuer goes for, {@code centre} the player's middle
     * in cells, {@code along} the nearest index of the way, {@code pocket} the pocket whose air their head is in (or
     * -1); the light on the pursuer's head ({@code oilLit}, {@code oilPush} still inside the beam's reach) and on each
     * bar.
     */
    public Caught tick(double dt, Input in) {
        return tick(dt, 1, in);
    }

    /**
     * {@link #tick(double, Input)} with the run's time going at {@code pace} (1 as ever, 0 stood still: the first
     * meeting): the pursuer, the barring oils and the grace go by {@code dt * pace}, but a barring oil the light is on by
     * the whole of {@code dt} (the ultraviolet works at once, at its full pace, as time comes back); how fast the player
     * gets away is reckoned by the real {@code dt}.
     */
    public Caught tick(double dt, double pace, Input in) {
        Integer found = toEnd.get(cellOf(in.centre));
        double here = found != null ? found : lastToEnd;
        if (!Double.isNaN(lastToEnd) && !Double.isNaN(here)) {
            double now = (lastToEnd - here) / dt;
            fleeing = Double.isNaN(fleeing) ? now : fleeing + (now - fleeing) * Math.min(1, dt / 0.5);
        }
        lastToEnd = here;
        if (in.pocket >= 0 && in.pocket != graceOf) {
            // A new pocket, a fresh grace; the same pocket again keeps what is spent of it.
            graceOf = in.pocket;
            sheltered = 0;
        }
        if (in.pocket < 0) {
            if (lurked) {
                stir = STIR;
            }
            lurked = false;
        }
        double run = dt * pace;
        for (int n = 0; n < bars.size(); n++) {
            DepthBar bar = bars.get(n);
            bar.step(in.barLit[n] ? dt : run, Math.abs(in.along - bar.crossing().at()), in.centre, in.barLit[n],
                    in.barPush[n], act.retreat());
            if (bar.touches(in.centre[0], in.centre[1], in.centre[2])) {
                return Caught.BAR;
            }
        }
        if (oil == null) {
            return Caught.NONE;
        }
        boolean lurk = in.pocket >= 0 && ChasePace.lurks(tuning, sheltered);
        long goal = in.target;
        double speed;
        behind = oil.behind(in.target);
        if (lurk) {
            int[] foot = tunnels.way().get(tunnels.pockets()[in.pocket]);
            goal = DepthTunnels.key(foot[0], foot[1], foot[2]);
            double toFoot = oil.behind(goal);
            lurking = toFoot <= LURK;
            lurked |= lurking;
            if (lurking) {
                sheltered += run;
            }
            speed = lurking ? 0 : ChasePace.speed(tuning, DepthAct.SWIM, toFoot, 0);
        } else {
            lurking = false;
            speed = ChasePace.speed(tuning, DepthAct.SWIM, behind, Math.max(0, Double.isNaN(fleeing) ? 0 : fleeing));
        }
        if (stir > 0) {
            stir = Math.max(0, stir - run);
            speed = 0;
        }
        boolean lit = in.oilLit && in.pocket < 0;
        oil.step(run, goal, lit, lit && in.oilPush, speed);
        if (behind < Double.MAX_VALUE / 2) {
            least = Math.min(least, behind);
            sum += behind;
            count++;
        }
        return oil.catches(in.centre[0], in.centre[1], in.centre[2]) ? Caught.PURSUER : Caught.NONE;
    }

    /** Whether the pursuer lurks now, waiting under a pocket. */
    public boolean lurking() {
        return lurking;
    }

    /** Seconds of the grace spent in the pocket the player is in (or was last in): the pursuer lurking under it. */
    public double sheltered() {
        return sheltered;
    }

    /** How far behind the player the pursuer was this tick (blocks along its way), NaN before it set off. */
    public double behind() {
        return behind;
    }

    /** The least distance behind so far, and the mean, blocks; NaN if it has not hunted yet. */
    public double least() {
        return count == 0 ? Double.NaN : least;
    }

    public double mean() {
        return count == 0 ? Double.NaN : sum / count;
    }

    /** Cells along the open cells from the cell to the shaft's top, or -1 if it is not an open cell. */
    public int toEnd(long cell) {
        return toEnd.getOrDefault(cell, -1);
    }

    private static long cellOf(double[] c) {
        return DepthTunnels.key((int) Math.floor(c[0]), (int) Math.floor(c[1]), (int) Math.floor(c[2]));
    }
}
