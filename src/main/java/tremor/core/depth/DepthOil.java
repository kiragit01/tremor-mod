package tremor.core.depth;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * The creature of black oil in the tunnels ({@link DepthTunnels}): a body some {@value #BODY} cells long whose head
 * goes the quickest way to the player through the tunnels' cells at {@value #SPEED} blocks a second, its body the last
 * cells the head passed through. (The brief's 3.3 took a sprint-swim for 3.9, as in open water; through these winding
 * tunnels, corners and all, a real sprint-swim makes some 3.3, so the creature goes at 2.8, the same share of it.) Rock in its way it takes if it must: a wall one block thick between two open cells
 * costs it {@value #ROCK_1} of a second (the block goes black, then turns to oil and it flows through), two blocks
 * {@code ROCK_1 + ROCK_2} (one after the other), three or more it cannot take. Its way is always the quickest counting
 * these costs, so at the tunnels' loops it comes through the rock. Rock it has once turned to oil stays open.
 * <p>
 * While the ultraviolet lantern's beam is on its head it draws back the way it came, for as long as it is lit and no
 * further than the beam reaches ({@link Recoil}).
 * Times are seconds.
 */
public final class DepthOil {
    public static final double SPEED = 2.8, ROCK_1 = 0.5, ROCK_2 = 2.0, RETREAT = 2;
    public static final int BODY = 20;
    /** Whoever its head comes within this many blocks of is caught. */
    public static final double CATCH = 1.2;

    private final Map<Long, Integer> cells;
    /** Every cell the head has passed through, in order; its body is the last {@link #BODY} of them. */
    private final List<Long> trail = new ArrayList<>();
    /** Rock cells it has turned to oil: open to it from then on. */
    private final Set<Long> opened = new HashSet<>();
    /** The cell it is moving into (or {@code NONE}), how far into it the head is (0..1, blocks), how long it still
     * waits at rock before going into it, and how many rock cells in a row the head is in now. */
    private long next = NONE;
    private double into, dwell;
    private int inRock, nextRock;
    public static final long NONE = Long.MIN_VALUE;

    /** A creature at the start of {@code tunnels}' way, its body one cell long. */
    public DepthOil(DepthTunnels tunnels) {
        this.cells = tunnels.cells();
        int[] start = tunnels.way().get(0);
        trail.add(DepthTunnels.key(start[0], start[1], start[2]));
    }

    /** Whether the creature can pass through a cell as it is: the tunnels' water and air, and rock it has opened. */
    private boolean passable(long c) {
        int kind = cells.getOrDefault(c, -1);
        return kind == DepthTunnels.WATER || kind == DepthTunnels.POCKET_AIR || kind == DepthTunnels.POCKET_LIGHT
                || kind == DepthTunnels.ROOM_AIR || opened.contains(c);
    }

    /** Rock, or a niche in the tunnel's wall, which it counts as the rock it was. */
    private boolean rock(long c) {
        int kind = cells.getOrDefault(c, -1);
        return (kind == DepthTunnels.ROCK || kind == DepthTunnels.NICHE) && !opened.contains(c);
    }

    /**
     * How the oil answers the ultraviolet (the owner: "shine on it even a drop and it is scared off a little, but also
     * just a drop; however long you shine, that much it is driven off"): the instant the beam is on it, it draws back,
     * and goes on drawing back for exactly as long as it is lit, at a steady pace, until it is at the edge of the beam's
     * reach, where it holds as far as the light can push it. The moment the light leaves it stops, wavers
     * {@value #WAVER} of a second and comes on again. Nothing else makes it retreat. The pursuer and the oil that bars
     * a crossing ({@code DepthBar}) answer alike.
     */
    public static final class Recoil {
        /** Seconds it wavers once the light has left it. */
        public static final double WAVER = 0.5;
        private final double waver;
        private double wavering;
        private boolean lit;

        public Recoil() {
            this(WAVER);
        }

        /** With a waver of its own, seconds. */
        public Recoil(double waver) {
            this.waver = waver;
        }

        /**
         * One step: {@code lit} whether the beam is on it now, {@code push} whether the light can push it further
         * (it is still inside the beam's reach). Returns -1 to draw back, 0 to keep still, +1 to come on.
         */
        public int step(double dt, boolean lit, boolean push) {
            if (lit) {
                this.lit = true;
                wavering = waver;
                return push ? -1 : 0;
            }
            if (this.lit) {
                this.lit = false;
            }
            if (wavering > 0) {
                wavering = Math.max(0, wavering - dt);
                return 0;
            }
            return 1;
        }

        /** Whether the beam is on it now. */
        public boolean lit() {
            return lit;
        }
    }

    private final Recoil recoil = new Recoil();
    /** How fast it draws back while lit, blocks a second (by difficulty, {@code DepthAct}). */
    private double retreat = RETREAT;

    public void retreat(double blocksPerSecond) {
        retreat = blocksPerSecond;
    }

    /** Whether the light holds it now (lit; drawing back or at the edge of the beam's reach). */
    public boolean lit() {
        return recoil.lit();
    }

    /**
     * Goes on for {@code dt} seconds toward the cell {@code target} (where the player is) at {@link #SPEED}, or answers
     * the light ({@link Recoil}): {@code lit} the beam on its head, {@code push} its head still inside the beam's reach.
     * A target it cannot reach leaves it where it is.
     */
    public void step(double dt, long target, boolean lit, boolean push) {
        step(dt, target, lit, push, SPEED);
    }

    /** {@link #step(double, long, boolean, boolean)} at {@code speed} blocks a second. */
    public void step(double dt, long target, boolean lit, boolean push, double speed) {
        int way = recoil.step(dt, lit, push);
        if (way < 0) {
            drawBack(dt);
            return;
        }
        if (way == 0) {
            return;
        }
        double left = dt;
        while (left > 1e-9) {
            if (next == NONE) {
                plan(target);
                if (next == NONE) {
                    return;
                }
            }
            if (dwell > 0) {
                double use = Math.min(dwell, left);
                dwell -= use;
                left -= use;
                continue;
            }
            double need = (1 - into) / speed;
            if (left >= need) {
                left -= need;
                if (rock(next)) {
                    opened.add(next);
                }
                trail.add(next);
                inRock = nextRock;
                next = NONE;
                into = 0;
            } else {
                into += left * speed;
                left = 0;
            }
        }
    }

    /** Back the way it came, at its {@link #retreat} pace. */
    private void drawBack(double dt) {
        double move = dt * retreat;
        if (dwell > 0 || next != NONE && into <= 0) {
            // It was about to take the rock (or a cell) ahead: it gives that up; what went black stays black.
            dwell = 0;
            next = NONE;
            into = 0;
        }
        while (move > 1e-9) {
            if (into <= 0) {
                if (trail.size() <= 1) {
                    return;
                }
                next = trail.remove(trail.size() - 1);
                into = 1;
                inRock = 0;
            }
            double d = Math.min(into, move);
            into -= d;
            move -= d;
            if (into <= 0) {
                next = NONE;
            }
        }
    }

    /**
     * The first step of the quickest way from the head's cell to {@code target} ({@link #route}).
     */
    private void plan(long target) {
        List<Long> way = route(target);
        if (way.isEmpty()) {
            return;
        }
        long s = way.get(0);
        next = cell(s);
        nextRock = run(s);
        into = 0;
        dwell = rock(next) ? (inRock == 0 ? ROCK_1 : ROCK_2) : 0;
    }

    /**
     * The quickest way from the head's cell to {@code target}, its states (cell and rock run) from the first step on,
     * empty if there is none or it is there: a Dijkstra over the cells, each step {@code 1 / SPEED} and a step into
     * rock dearer by {@link #ROCK_1} for the first in a row and {@link #ROCK_2} for the second, a third in a row not
     * allowed.
     */
    private List<Long> route(long target) {
        long from = head();
        List<Long> out = new ArrayList<>();
        if (target == NONE || target == from) {
            return out;
        }
        Map<Long, Double> best = new HashMap<>();
        Map<Long, Long> came = new HashMap<>();
        PriorityQueue<Node> queue = new PriorityQueue<>((x, y) -> Double.compare(x.t, y.t));
        long start = state(from, inRock);
        best.put(start, 0.0);
        queue.add(new Node(0, start));
        long found = NONE;
        while (!queue.isEmpty()) {
            Node top = queue.poll();
            long s = top.s;
            if (top.t > best.getOrDefault(s, Double.MAX_VALUE)) {
                continue;
            }
            long c = cell(s);
            int run = run(s);
            if (c == target) {
                found = s;
                break;
            }
            if (top.t > 120) {
                break;
            }
            for (int[] d : DepthTunnels.NEIGHBOURS) {
                long n = DepthTunnels.key(DepthTunnels.a(c) + d[0], DepthTunnels.b(c) + d[1], DepthTunnels.k(c) + d[2]);
                double cost = 1 / SPEED;
                int nRun;
                if (passable(n)) {
                    nRun = 0;
                } else if (rock(n) && run < 2) {
                    cost += run == 0 ? ROCK_1 : ROCK_2;
                    nRun = run + 1;
                } else {
                    continue;
                }
                long ns = state(n, nRun);
                double t = top.t + cost;
                if (t < best.getOrDefault(ns, Double.MAX_VALUE)) {
                    best.put(ns, t);
                    came.put(ns, s);
                    queue.add(new Node(t, ns));
                }
            }
        }
        if (found == NONE) {
            return out;
        }
        for (long s = found; s != start; s = came.get(s)) {
            out.add(0, s);
        }
        return out;
    }

    /** The cells of its quickest way on to {@code target}, the first step first (empty if none). */
    public List<Long> ahead(long target) {
        List<Long> out = new ArrayList<>();
        for (long s : route(target)) {
            out.add(cell(s));
        }
        return out;
    }

    /**
     * How far behind {@code target} its head is, blocks along its own quickest way (rock and all): what its pace is
     * reckoned by ({@link tremor.core.chase.ChasePace}). {@code Double.MAX_VALUE} if it cannot get there.
     */
    public double behind(long target) {
        if (target == head()) {
            return 0;
        }
        List<Long> way = route(target);
        if (way.isEmpty()) {
            return Double.MAX_VALUE;
        }
        // Partway into the first step already, or drawing back out of it.
        double in = next != NONE && cell(way.get(0)) == next && dwell <= 0 ? into : 0;
        return way.size() - in;
    }

    /** A cell and how many rock cells in a row lead into it, as one key. */
    private static long state(long cell, int run) {
        return cell << 2 | run;
    }

    private static long cell(long state) {
        return state >>> 2;
    }

    private static int run(long state) {
        return (int) (state & 3);
    }

    private record Node(double t, long s) {
    }

    // ---- what it is now ----

    /** The cell the head is in (the last of its body). */
    public long head() {
        return trail.get(trail.size() - 1);
    }

    /**
     * How far it has come along its own trail, blocks: the cells passed through and the share of the next it is in
     * (going on) or still holds (drawing back).
     */
    public double trailLength() {
        return trail.size() - 1 + (next == NONE ? 0 : dwell > 0 ? 0 : into);
    }

    /** The cells its body fills now, the head's last: real oil in the world. */
    public List<Long> body() {
        return List.copyOf(trail.subList(Math.max(0, trail.size() - BODY), trail.size()));
    }

    /** The rock cell it is turning black to go through, or {@link #NONE}. */
    public long blackening() {
        return dwell > 0 && next != NONE ? next : NONE;
    }

    /** Whether the head is inside what was rock (its eyes are not seen there). */
    public boolean inRock() {
        return cells.getOrDefault(head(), -1) == DepthTunnels.ROCK && (next == NONE || into < 0.5)
                || next != NONE && into >= 0.5 && cells.getOrDefault(next, -1) == DepthTunnels.ROCK;
    }

    /**
     * Where the head is, in cells (the middle of a cell at {@code +0.5}): between the cell it is in and the next at
     * the fraction it has gone, and while it waits at rock pressed a little against it.
     */
    public double[] headPosition() {
        long h = head();
        double[] p = {DepthTunnels.a(h) + 0.5, DepthTunnels.b(h) + 0.5, DepthTunnels.k(h) + 0.5};
        if (next != NONE) {
            double f = dwell > 0 ? 0.25 : into;
            p[0] += (DepthTunnels.a(next) - DepthTunnels.a(h)) * f;
            p[1] += (DepthTunnels.b(next) - DepthTunnels.b(h)) * f;
            p[2] += (DepthTunnels.k(next) - DepthTunnels.k(h)) * f;
        }
        return p;
    }

    /** Whether a point (cells, fractional) is within {@link #CATCH} of its head. */
    public boolean catches(double a, double b, double k) {
        double[] p = headPosition();
        double da = a - p[0], db = b - p[1], dk = k - p[2];
        return da * da + db * db + dk * dk < CATCH * CATCH;
    }

    // ---- the stain landing loose: splats on the texel grid ----

    /** A piece of the stain's ink in the world, blind to blocks: a blot ({@link DepthLook.Blot}) or a splat's oblong. */
    public interface Ink {
        /**
         * Whether the point, on a face square to {@code axis} (0 x, 1 y, 2 z), lies in it, its edge pushed in or out by
         * {@code rag} where it has a ragged edge.
         */
        boolean covers(double px, double py, double pz, int axis, double rag);

        double x();

        double y();

        double z();

        /** How far from its middle any of it can reach (blocks). */
        double reach();
    }

    /** How deep (blocks, from its middle) an oblong reaches into the faces square to it: through a block and onto its rim. */
    public static final double DEPTH = 0.75;

    /**
     * An oblong of a splat: on any face it is the rectangle {@code lo..hi} along the face's two axes (edges on the
     * world's texel grid, so it is sharp and runs on over an edge) wherever the face lies within {@link #DEPTH} of its
     * middle; a hard edge, no rag.
     */
    public record Oblong(double[] lo, double[] hi) implements Ink {
        @Override
        public boolean covers(double px, double py, double pz, int axis, double rag) {
            double[] p = {px, py, pz};
            for (int i = 0; i < 3; i++) {
                if (i == axis ? Math.abs(p[i] - (lo[i] + hi[i]) / 2) > DEPTH : p[i] < lo[i] || p[i] >= hi[i]) {
                    return false;
                }
            }
            return true;
        }

        public double x() {
            return (lo[0] + hi[0]) / 2;
        }

        public double y() {
            return (lo[1] + hi[1]) / 2;
        }

        public double z() {
            return (lo[2] + hi[2]) / 2;
        }

        public double reach() {
            double s = 0;
            for (int i = 0; i < 3; i++) {
                double e = Math.max(DEPTH, (hi[i] - lo[i]) / 2);
                s += e * e;
            }
            return Math.sqrt(s);
        }
    }

    /**
     * The stain landing loose over block {@code (x, y, z)} at {@code p} (0 when it was first told of, 1 its turn, over
     * {@code span} ticks), the oil coming from {@code (hx, hy, hz)}: a big splat landing at a moment of its own (any
     * time from early on to well before its turn, so zones far off may be hit before nearer ones), whole within a tick,
     * 12 to 30 texels across, a ragged union of squares and oblongs; sometimes a smaller one landing at another moment;
     * and round each a few drops flung out. By its turn about three quarters of the block is under its own ink (more
     * with its neighbours'); what is left goes with the turn. Added to {@code out}.
     */
    public static void splats(int x, int y, int z, double p, double span, double hx, double hy, double hz,
                              java.util.List<? super Ink> out) {
        double dx = hx - x - 0.5, dy = hy - y - 0.5, dz = hz - z - 0.5, l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double[] to = l < 1e-9 ? new double[]{0, 1, 0} : new double[]{dx / l, dy / l, dz / l};
        for (int s = 0; s < 2; s++) {
            if (s == 1 && DepthLook.unit(x, y, z, 120) > 0.4) {
                continue;
            }
            double land = s == 0 ? 0.1 + 0.65 * DepthLook.unit(x, y, z, 121) : 0.05 + 0.85 * DepthLook.unit(x, y, z, 122);
            double since = (p - land) * span;
            if (since < 0) {
                continue;
            }
            // Half its size the moment it lands, all of it a tick later.
            double grow = Math.min(1, 0.55 + 0.45 * since);
            // Every number its own hash (salt and index apart), so neighbouring blocks share nothing.
            int salt = 1000 + 500 * s;
            double size = (s == 0 ? 12 + 18 * Math.pow(DepthLook.unit(x, y, z, salt), 1.2)
                    : 5 + 8 * DepthLook.unit(x, y, z, salt)) / 16;
            double[] c = new double[3];
            for (int i = 0; i < 3; i++) {
                c[i] = new int[]{x, y, z}[i] + 0.5 + 0.2 * to[i] + 0.5 * (DepthLook.unit(x, y, z, salt + 1 + i) - 0.5);
            }
            // Many oblongs scattered round its middle, each of its own width and height: a ragged lump, never one square.
            int boxes = 6 + (int) (6 * DepthLook.unit(x, y, z, salt + 4));
            for (int n = 0; n < boxes; n++) {
                double[] lo = new double[3], hi = new double[3];
                for (int i = 0; i < 3; i++) {
                    double mid = c[i] + size * 0.45 * (DepthLook.unit(x, y, z, salt + 10 + 3 * n + i) - 0.5) * 2;
                    double half = size / 2 * (0.25 + 0.45 * DepthLook.unit(x, y, z, salt + 50 + 3 * n + i)) * grow;
                    lo[i] = Math.floor((mid - half) * 16) / 16;
                    hi[i] = lo[i] + Math.max(1, Math.round(2 * half * 16)) / 16.0;
                }
                out.add(new Oblong(lo, hi));
            }
            // Drops flung round it, landing with it: one to three texels, a little way out from its edge.
            int drops = 3 + (int) (5 * DepthLook.unit(x, y, z, salt + 7));
            for (int n = 0; n < drops; n++) {
                double[] lo = new double[3], hi = new double[3];
                double ux = DepthLook.unit(x, y, z, salt + 100 + 3 * n) - 0.5, uy = DepthLook.unit(x, y, z, salt + 101 + 3 * n) - 0.5,
                        uz = DepthLook.unit(x, y, z, salt + 102 + 3 * n) - 0.5, ul = Math.max(1e-9, Math.sqrt(ux * ux + uy * uy + uz * uz));
                double out01 = (size * 0.55 + (2 + 8 * DepthLook.unit(x, y, z, salt + 150 + n)) / 16) * grow;
                double[] u = {ux / ul, uy / ul, uz / ul};
                for (int i = 0; i < 3; i++) {
                    int texels = 1 + (int) (3 * DepthLook.unit(x, y, z, salt + 200 + 3 * n + i));
                    lo[i] = Math.floor((c[i] + u[i] * out01) * 16) / 16;
                    hi[i] = lo[i] + texels / 16.0;
                }
                out.add(new Oblong(lo, hi));
            }
        }
    }

    // ---- the pace, for the tests and the report ----

    /**
     * How long the creature takes from the hole's mouth to every open cell of {@code tunnels} by its quickest way
     * (counting the rock it would come through): for each cell's key.
     */
    public static Map<Long, Double> times(DepthTunnels tunnels) {
        Map<Long, Integer> cells = tunnels.cells();
        Map<Long, Double> best = new HashMap<>();
        PriorityQueue<Node> queue = new PriorityQueue<>((x, y) -> Double.compare(x.t, y.t));
        int[] s0 = tunnels.way().get(0);
        long start = state(DepthTunnels.key(s0[0], s0[1], s0[2]), 0);
        best.put(start, 0.0);
        queue.add(new Node(0, start));
        Map<Long, Double> out = new HashMap<>();
        while (!queue.isEmpty()) {
            Node top = queue.poll();
            long s = top.s;
            if (top.t > best.getOrDefault(s, Double.MAX_VALUE)) {
                continue;
            }
            long c = cell(s);
            int run = run(s);
            int kind = cells.getOrDefault(c, -1);
            if (DepthTunnels.open(kind) && kind != DepthTunnels.NICHE) {
                out.merge(c, top.t, Math::min);
            }
            for (int[] d : DepthTunnels.NEIGHBOURS) {
                long n = DepthTunnels.key(DepthTunnels.a(c) + d[0], DepthTunnels.b(c) + d[1], DepthTunnels.k(c) + d[2]);
                int nk = cells.getOrDefault(n, -1);
                double cost = 1 / SPEED;
                int nRun;
                if (nk == DepthTunnels.WATER || nk == DepthTunnels.POCKET_AIR || nk == DepthTunnels.POCKET_LIGHT
                        || nk == DepthTunnels.ROOM_AIR) {
                    nRun = 0;
                } else if ((nk == DepthTunnels.ROCK || nk == DepthTunnels.NICHE) && run < 2) {
                    cost += run == 0 ? ROCK_1 : ROCK_2;
                    nRun = run + 1;
                } else {
                    continue;
                }
                long ns = state(n, nRun);
                if (top.t + cost < best.getOrDefault(ns, Double.MAX_VALUE)) {
                    best.put(ns, top.t + cost);
                    queue.add(new Node(top.t + cost, ns));
                }
            }
        }
        return out;
    }
}
