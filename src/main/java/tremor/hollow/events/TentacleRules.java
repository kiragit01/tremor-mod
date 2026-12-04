package tremor.hollow.events;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import tremor.core.lair.NestDrag;

/**
 * Event 10, tentacles standing across the way (the owner, 2026-12-04: «в изнанке надо будет разрубать кучу щупалец
 * которые по пути к узлу будут стоять типа просто несколько щупалец которые стоят на пути к узлу и не дают пройти как и
 * все остальные элементы»): where its four to seven tentacles stand in the way's section, and whether a player gets
 * through between them. The section is seen across the way at the step it stands on: {@code u} across (blocks, 0 the
 * middle of the way's own cell, toward its clockwise side), {@code v} up (world y), {@code s} along (0 the cell's
 * middle, toward the heart). Each tentacle stops a player with a box there, the same through a slab of the way
 * {@link #SLAB} either side of the cell's middle, so a gap is a gap across the section. Struck as the vine's grab's
 * tentacles are ({@link NestDrag#strike}). Plain Java: the server lays them, the clients draw them from the same numbers.
 */
public final class TentacleRules {
    /** Four to seven of them. */
    public static final int FEWEST = 4, MOST = 7;
    /** Where one grows from: the floor, the roof, the wall on the side of less {@code u}, the wall on the side of more. */
    public static final int FLOOR = 0, ROOF = 1, LOW = 2, HIGH = 3;
    /**
     * Through a gap this wide and this high (blocks) a player passes crouching, with a little room; one narrower or lower
     * than this stops them for sure (a player is 0.6 wide, 1.5 high crouching).
     */
    public static final double PASS_W = 0.7, PASS_H = 1.6, STOP_W = 0.55, STOP_H = 1.45;
    /** So many at the fewest and the most must be cut through for a gap: never one alone, never most of them. */
    public static final int CUTS_FEWEST = 2, CUTS_MOST = 4;
    /**
     * Its lumps (the grab's: real blocks in free poses): so big at its root and at its tip (blocks), a wall's this share of
     * that, each this much bigger or smaller at random, this far off its line at most; it sways this far at its tip.
     */
    public static final double ROOT = 0.22, TIP = 0.14, WALL = 0.85, SPREAD = 0.12, JITTER = 0.02, SWAY = 0.07;
    /** Its box stands through the way this far either side of its cell's middle (blocks). */
    public static final double SLAB = 0.35;
    /** The gaps are looked for on a grid of this many squares a block. */
    private static final int PER_BLOCK = 20;
    /** So many ways of standing are tried at a place before it is given up. */
    private static final int TRIES = 48;
    /** A test's count of tentacles to cut for the next ones laid (2 to 4), or null: as found ({@code /tremor hollow events tentacles}). */
    static Integer forcedCuts;

    private TentacleRules() {
    }

    /**
     * One tentacle: where it grows from ({@link #FLOOR}...), its line (a Bezier of four points {@code u, v, s}, root to
     * tip), its lumps' size at the root and at the tip, how far from the root along it it is cut through (blocks: what is
     * left is its stump), and the box it stops a player with across the way ({@code u0..u1}, {@code v0..v1}).
     */
    public record Stand(int from, double[] curve, double root, double tip, double cut, double u0, double v0, double u1,
                        double v1) {
    }

    /**
     * Tentacles laid across a section: they, the fewest of them that cut through let a player pass ({@code cuts}: a
     * mask of their indices, {@code fewest} of them) and the gap they leave ({@code gapU} its middle across, {@code gapV}
     * its floor).
     */
    public record Thicket(List<Stand> stands, int fewest, int cuts, double gapU, double gapV) {
    }

    /** The strikes a tentacle takes to be through: 3 with shears, a sword or an axe, 8 with anything else. */
    public static int strikes(boolean tool) {
        int hits = 0, strikes = 0;
        while (hits < NestDrag.THROUGH) {
            hits = NestDrag.strike(hits, tool);
            strikes++;
        }
        return strikes;
    }

    /**
     * The tentacles of a section whose open cells are {@code open[a][y]} (column {@code lo + a} across, row
     * {@code bottom + y} up): posts across it, one to every half block to a block, each from the floor or the roof and
     * reaching near the other side, leaning and bowed its own way, then more out of the walls, hanging from the roof or
     * rising partway from the floor, four to seven in all; ragged, each its own by {@code seed}. Laid only if, all standing, no gap lets a player through, and some {@value #CUTS_FEWEST} to
     * {@value #CUTS_MOST} of them cut through open one ({@link #fewest}; exactly {@code only} if that is not 0: a test's);
     * null if no way of standing so is found, or the section is no plain tunnel (a column open in two runs) or has no
     * room for a player.
     */
    public static Thicket layout(boolean[][] open, int lo, int bottom, long seed, int only) {
        int width = open.length, height = open[0].length;
        int[] floor = new int[width], roof = new int[width];
        for (int a = 0; a < width; a++) {
            int y = 0;
            while (y < height && !open[a][y]) {
                y++;
            }
            if (y == height) {
                return null;
            }
            floor[a] = y;
            while (y < height && open[a][y]) {
                y++;
            }
            roof[a] = y;
            for (; y < height; y++) {
                if (open[a][y]) {
                    return null; // open again higher up: no plain tunnel
                }
            }
        }
        Grid grid = new Grid(open, lo, bottom);
        grid.fill(List.of(), 0);
        if (grid.pass() == null) {
            return null; // no room for a player even with nothing in the way
        }
        Random r = new Random(seed * 0x9E3779B97F4A7C15L + 0x2545F4914F6CDD1DL);
        if (width > MOST / 2) {
            return null; // too wide a way for so few
        }
        for (int attempt = 0; attempt < TRIES; attempt++) {
            // A post to every half block to a block across, each in its own share of the width, off its middle.
            int fewestPosts = width, mostPosts = Math.min(MOST, 2 * width + 1);
            int posts = fewestPosts + r.nextInt(mostPosts - fewestPosts + 1), total = Math.max(posts,
                    FEWEST + r.nextInt(MOST - FEWEST + 1));
            double share = width / (double) posts;
            List<Stand> stands = new ArrayList<>();
            for (int k = 0; k < posts; k++) {
                double u = lo - 0.5 + share * (k + 0.5) + Math.min(0.3, 0.45 * share) * (r.nextDouble() - 0.5);
                stands.add(post(r, u, r.nextBoolean(), lo, bottom, floor, roof));
            }
            for (int tries = 0; stands.size() < total && tries < 12; tries++) {
                double pick = r.nextDouble();
                Stand more = pick < 0.5 ? wall(r, r.nextBoolean(), open, lo, bottom)
                        : pick < 0.8 ? hanger(r, lo, bottom, floor, roof) : riser(r, lo, bottom, floor, roof);
                if (more != null) {
                    stands.add(more);
                }
            }
            if (stands.size() < FEWEST) {
                continue;
            }
            Cut cut = fewest(grid, stands);
            // Two or three to cut first; four only if no such way of standing is found.
            if (cut != null && (only > 0 ? cut.fewest == only
                    : cut.fewest >= CUTS_FEWEST && cut.fewest <= (attempt < TRIES / 2 ? 3 : CUTS_MOST))) {
                return new Thicket(List.copyOf(stands), cut.fewest, cut.mask, cut.u, cut.v);
            }
        }
        return null;
    }

    /** A post at {@code u} across from the floor (or the roof) up (down) to near the roof (the floor), leaning its own way. */
    private static Stand post(Random r, double u, boolean fromFloor, int lo, int bottom, int[] floor, int[] roof) {
        int a = Math.max(0, Math.min(floor.length - 1, (int) Math.floor(u + 0.5) - lo));
        double low = lo + a - 0.5 + 0.12, high = lo + a + 0.5 - 0.12; // kept off the rock of the next column
        u = Math.max(low, Math.min(high, u));
        double f = bottom + floor[a], c = bottom + roof[a], gap = 0.12 + 0.28 * r.nextDouble();
        double tu = Math.max(low, Math.min(high, u + 0.5 * (r.nextDouble() - 0.5)));
        double rs = 0.24 * (r.nextDouble() - 0.5), ts = Math.max(-0.18, Math.min(0.18, rs + 0.3 * (r.nextDouble() - 0.5)));
        double rv = fromFloor ? f : c, tv = fromFloor ? c - gap : f + gap, dir = fromFloor ? 1 : -1, len = Math.abs(tv - rv);
        double[] curve = {
                u, rv, rs,
                u + 0.5 * (r.nextDouble() - 0.5), rv + dir * (0.3 + 0.15 * r.nextDouble()) * len, rs + 0.3 * (r.nextDouble() - 0.5),
                tu + 0.9 * (r.nextDouble() - 0.5), tv - dir * (0.25 + 0.15 * r.nextDouble()) * len, ts + 0.4 * (r.nextDouble() - 0.5),
                tu, tv, ts}; // out of its rock aslant, bowed, its tip its own way
        double cut = Math.min(0.4 * len, fromFloor ? 0.3 + 0.15 * r.nextDouble() : 0.18 + 0.1 * r.nextDouble());
        return stand(fromFloor ? FLOOR : ROOF, curve, ROOT * (0.9 + 0.2 * r.nextDouble()), TIP * (0.9 + 0.2 * r.nextDouble()), cut);
    }

    /** One out of a wall at some height, reaching across the way and drooping a little; null if it finds no room. */
    private static Stand wall(Random r, boolean fromLow, boolean[][] open, int lo, int bottom) {
        int width = open.length, height = open[0].length, y = r.nextInt(height), a = -1;
        for (int k = 0; k < width; k++) {
            int at = fromLow ? k : width - 1 - k;
            if (open[at][y]) {
                a = at;
                break;
            }
        }
        if (a < 0) {
            return null;
        }
        double side = fromLow ? 1 : -1, ru = lo + a - 0.5 * side, rv = bottom + y + 0.3 + 0.4 * r.nextDouble();
        double reach = Math.max(0.5, (0.35 + 0.45 * r.nextDouble()) * width), droop = 0.1 * r.nextDouble() - 0.3 * r.nextDouble();
        for (int shorter = 0; shorter < 3; shorter++, reach *= 0.7) {
            boolean clear = true;
            for (int k = 1; k <= 8 && clear; k++) { // its line through open cells only
                double u = ru + side * reach * k / 8, v = rv + droop * k / 8;
                int ca = (int) Math.floor(u + 0.5) - lo, cy = (int) Math.floor(v) - bottom;
                clear = ca >= 0 && ca < width && cy >= 0 && cy < height && open[ca][cy];
            }
            if (!clear) {
                continue;
            }
            double rs = 0.24 * (r.nextDouble() - 0.5), ts = Math.max(-0.15, Math.min(0.15, rs + 0.2 * (r.nextDouble() - 0.5)));
            double tu = ru + side * reach, tv = rv + droop;
            double[] curve = {
                    ru, rv, rs,
                    ru + side * (0.3 + 0.15 * r.nextDouble()) * reach, rv + 0.06 * (r.nextDouble() - 0.5), rs,
                    tu - side * (0.25 + 0.15 * r.nextDouble()) * reach, tv + 0.2 * (r.nextDouble() - 0.3), ts,
                    tu, tv, ts};
            return stand(fromLow ? LOW : HIGH, curve, ROOT * WALL * (0.9 + 0.2 * r.nextDouble()),
                    TIP * WALL * (0.9 + 0.2 * r.nextDouble()), Math.min(0.4 * reach, 0.22 + 0.1 * r.nextDouble()));
        }
        return null;
    }

    /** One rising partway from the floor, somewhere across the way, its tip in the air. */
    private static Stand riser(Random r, int lo, int bottom, int[] floor, int[] roof) {
        int a = r.nextInt(floor.length);
        double low = lo + a - 0.5 + 0.12, high = lo + a + 0.5 - 0.12, u = low + (high - low) * r.nextDouble();
        double f = bottom + floor[a], c = bottom + roof[a], len = 0.7 + Math.max(0, c - f - 1.5) * r.nextDouble();
        double tu = Math.max(low, Math.min(high, u + 0.5 * (r.nextDouble() - 0.5))), tv = f + len;
        double rs = 0.24 * (r.nextDouble() - 0.5), ts = Math.max(-0.18, Math.min(0.18, rs + 0.3 * (r.nextDouble() - 0.5)));
        double[] curve = {
                u, f, rs,
                u + 0.2 * (r.nextDouble() - 0.5), f + (0.3 + 0.15 * r.nextDouble()) * len, rs,
                tu + 0.5 * (r.nextDouble() - 0.5), tv - (0.2 + 0.15 * r.nextDouble()) * len, ts + 0.3 * (r.nextDouble() - 0.5),
                tu, tv, ts};
        return stand(FLOOR, curve, ROOT * (0.85 + 0.2 * r.nextDouble()), TIP * (0.85 + 0.2 * r.nextDouble()),
                Math.min(0.4 * len, 0.3 + 0.15 * r.nextDouble()));
    }

    /** One hanging from the roof partway down, somewhere across the way. */
    private static Stand hanger(Random r, int lo, int bottom, int[] floor, int[] roof) {
        int a = r.nextInt(floor.length);
        double low = lo + a - 0.5 + 0.12, high = lo + a + 0.5 - 0.12, u = low + (high - low) * r.nextDouble();
        double f = bottom + floor[a], c = bottom + roof[a], len = 0.6 + Math.max(0, c - f - 1.6) * r.nextDouble();
        double tu = Math.max(low, Math.min(high, u + 0.5 * (r.nextDouble() - 0.5))), tv = c - len;
        double rs = 0.24 * (r.nextDouble() - 0.5), ts = Math.max(-0.18, Math.min(0.18, rs + 0.3 * (r.nextDouble() - 0.5)));
        double[] curve = {
                u, c, rs,
                u + 0.2 * (r.nextDouble() - 0.5), c - (0.3 + 0.15 * r.nextDouble()) * len, rs,
                tu + 0.5 * (r.nextDouble() - 0.5), tv + (0.25 + 0.15 * r.nextDouble()) * len, ts + 0.3 * (r.nextDouble() - 0.5),
                tu, tv, ts};
        return stand(ROOF, curve, ROOT * (0.85 + 0.2 * r.nextDouble()), TIP * (0.85 + 0.2 * r.nextDouble()),
                Math.min(0.4 * len, 0.18 + 0.1 * r.nextDouble()));
    }

    /** The tentacle of this line and lumps, its box round its line as far as its lumps and its sway reach. */
    static Stand stand(int from, double[] curve, double root, double tip, double cut) {
        double reach = reach(root, tip), u0 = Double.MAX_VALUE, u1 = -Double.MAX_VALUE, v0 = Double.MAX_VALUE,
                v1 = -Double.MAX_VALUE;
        double[] p = new double[3];
        for (int i = 0; i <= 24; i++) {
            point(curve, i / 24.0, p);
            u0 = Math.min(u0, p[0]);
            u1 = Math.max(u1, p[0]);
            v0 = Math.min(v0, p[1]);
            v1 = Math.max(v1, p[1]);
        }
        return new Stand(from, curve, root, tip, cut, u0 - reach, v0 - reach, u1 + reach, v1 + reach);
    }

    /**
     * How far from its line a tentacle's lumps reach at the most (blocks): a cube {@code size} across turned any way
     * reaches 0.87 of it from its middle, the biggest a {@link #SPREAD} over; off the line by {@link #JITTER}; at the
     * tip, swaying by {@link #SWAY} more.
     */
    public static double reach(double root, double tip) {
        double cube = 0.87 * (1 + SPREAD);
        return Math.max(cube * root, cube * tip + SWAY) + JITTER;
    }

    /** The fewest of {@code stands} cut through that leave a gap: how many, which (a mask), the gap's middle and floor. */
    private record Cut(int fewest, int mask, double u, double v) {
    }

    /**
     * The fewest of {@code stands} that cut through let a player pass ({@link #PASS_W} by {@link #PASS_H} at the
     * floor), none of fewer leaving a gap they might or might not squeeze through (every one of fewer must stop them:
     * nothing narrower than {@link #STOP_W} by {@link #STOP_H} anywhere); null if there is none within
     * {@link #CUTS_MOST}. None cut: {@code fewest} 0 if the way is open anyway.
     */
    static Cut fewest(Grid grid, List<Stand> stands) {
        int n = stands.size(), all = (1 << n) - 1;
        for (int k = 0; k <= Math.min(CUTS_MOST, n); k++) {
            Cut found = null;
            boolean unclear = false;
            for (int mask = 0; mask <= all && found == null; mask++) {
                if (Integer.bitCount(mask) != k) {
                    continue;
                }
                grid.fill(stands, all & ~mask);
                double[] gap = grid.pass();
                if (gap != null) {
                    found = new Cut(k, mask, gap[0], gap[1]);
                } else if (!grid.stops()) {
                    unclear = true;
                }
            }
            if (found != null) {
                return found;
            }
            if (unclear) {
                return null;
            }
        }
        return null;
    }

    /**
     * Whether a player passes the section {@code open} ({@link #layout}'s) with those of {@code stands} standing whose
     * bits are set in {@code standing}: a gap {@link #PASS_W} by {@link #PASS_H} at the floor.
     */
    public static boolean passes(boolean[][] open, int lo, int bottom, List<Stand> stands, int standing) {
        Grid grid = new Grid(open, lo, bottom);
        grid.fill(stands, standing);
        return grid.pass() != null;
    }

    /**
     * Whether nothing of a player's size gets through the section {@code open} with those of {@code stands} standing
     * whose bits are set in {@code standing}: no gap {@link #STOP_W} by {@link #STOP_H} anywhere, at any height.
     */
    public static boolean stops(boolean[][] open, int lo, int bottom, List<Stand> stands, int standing) {
        Grid grid = new Grid(open, lo, bottom);
        grid.fill(stands, standing);
        return grid.stops();
    }

    /**
     * The section on a grid of {@value #PER_BLOCK} squares a block: which squares are rock, and with some tentacles
     * standing which are shut (rock, or touched by a tentacle's box at all: a gap found on it is there for sure), summed
     * up from a corner so that any rectangle's shut squares are counted at once.
     */
    static final class Grid {
        final int nu, nv;
        final double u0, v0;
        private final boolean[] rock, shut;
        private final int[] sum, floorRow;

        Grid(boolean[][] open, int lo, int bottom) {
            nu = open.length * PER_BLOCK;
            nv = open[0].length * PER_BLOCK;
            u0 = lo - 0.5;
            v0 = bottom;
            rock = new boolean[nu * nv];
            shut = new boolean[nu * nv];
            sum = new int[(nu + 1) * (nv + 1)];
            floorRow = new int[nu];
            for (int i = 0; i < nu; i++) {
                for (int j = 0; j < nv; j++) {
                    rock[i * nv + j] = !open[i / PER_BLOCK][j / PER_BLOCK];
                }
                int j = 0;
                while (j < nv && rock[i * nv + j]) {
                    j++;
                }
                floorRow[i] = j;
            }
        }

        /** Those of {@code stands} whose bits are set in {@code standing} stand. */
        void fill(List<Stand> stands, int standing) {
            System.arraycopy(rock, 0, shut, 0, rock.length);
            for (int k = 0; k < stands.size(); k++) {
                if ((standing >> k & 1) == 0) {
                    continue;
                }
                Stand s = stands.get(k);
                int i0 = Math.max(0, (int) Math.floor((s.u0() - u0) * PER_BLOCK + 1e-9));
                int i1 = Math.min(nu, (int) Math.ceil((s.u1() - u0) * PER_BLOCK - 1e-9));
                int j0 = Math.max(0, (int) Math.floor((s.v0() - v0) * PER_BLOCK + 1e-9));
                int j1 = Math.min(nv, (int) Math.ceil((s.v1() - v0) * PER_BLOCK - 1e-9));
                for (int i = i0; i < i1; i++) {
                    for (int j = j0; j < j1; j++) {
                        shut[i * nv + j] = true;
                    }
                }
            }
            for (int i = 0; i < nu; i++) {
                for (int j = 0; j < nv; j++) {
                    sum[(i + 1) * (nv + 1) + j + 1] = (shut[i * nv + j] ? 1 : 0) + sum[i * (nv + 1) + j + 1]
                            + sum[(i + 1) * (nv + 1) + j] - sum[i * (nv + 1) + j];
                }
            }
        }

        /** Whether the {@code w} by {@code h} squares from square {@code i, j} up are all open. */
        private boolean free(int i, int j, int w, int h) {
            if (i + w > nu || j + h > nv) {
                return false;
            }
            return sum[(i + w) * (nv + 1) + j + h] - sum[i * (nv + 1) + j + h] - sum[(i + w) * (nv + 1) + j]
                    + sum[i * (nv + 1) + j] == 0;
        }

        /** No gap a player might get through anywhere ({@link #STOP_W} by {@link #STOP_H}: squares wholly in it). */
        boolean stops() {
            int w = (int) Math.round(STOP_W * PER_BLOCK), h = (int) Math.round(STOP_H * PER_BLOCK);
            for (int i = 0; i + w <= nu; i++) {
                for (int j = 0; j + h <= nv; j++) {
                    if (free(i, j, w, h)) {
                        return false;
                    }
                }
            }
            return true;
        }

        /** A gap a player passes through standing on the floor: its middle across and its floor; null if none. */
        double[] pass() {
            int w = (int) Math.round(PASS_W * PER_BLOCK), h = (int) Math.round(PASS_H * PER_BLOCK);
            for (int i = 0; i + w <= nu; i++) {
                int j = 0;
                for (int k = i; k < i + w; k++) {
                    j = Math.max(j, floorRow[k]); // on the highest floor under it
                }
                if (free(i, j, w, h)) {
                    return new double[]{u0 + (i + w / 2.0) / PER_BLOCK, v0 + j / (double) PER_BLOCK};
                }
            }
            return null;
        }
    }

    // ---- its line ----

    /** The point of {@code curve} (four points of three, root to tip) at {@code t} (0..1), into {@code out}. */
    public static void point(double[] curve, double t, double[] out) {
        double v = 1 - t, a = v * v * v, b = 3 * v * v * t, c = 3 * v * t * t, d = t * t * t;
        for (int j = 0; j < 3; j++) {
            out[j] = a * curve[j] + b * curve[3 + j] + c * curve[6 + j] + d * curve[9 + j];
        }
    }

    /** How far along {@code curve} each of its {@code bits} + 1 points evenly spaced in {@code t} lies from its root. */
    public static double[] lengths(double[] curve, int bits) {
        double[] along = new double[bits + 1], p = new double[3], q = new double[3];
        point(curve, 0, p);
        for (int i = 1; i <= bits; i++) {
            point(curve, i / (double) bits, q);
            along[i] = along[i - 1] + Math.sqrt(sq(q[0] - p[0]) + sq(q[1] - p[1]) + sq(q[2] - p[2]));
            double[] swap = p;
            p = q;
            q = swap;
        }
        return along;
    }

    /** The {@code t} of the point {@code length} along {@code curve} from its root, by {@code along} ({@link #lengths}). */
    public static double at(double[] along, double length) {
        int bits = along.length - 1;
        if (length <= 0) {
            return 0;
        }
        for (int i = 1; i <= bits; i++) {
            if (along[i] >= length) {
                double piece = along[i] - along[i - 1];
                return (i - 1 + (piece <= 0 ? 0 : (length - along[i - 1]) / piece)) / bits;
            }
        }
        return 1;
    }

    private static double sq(double x) {
        return x * x;
    }
}
