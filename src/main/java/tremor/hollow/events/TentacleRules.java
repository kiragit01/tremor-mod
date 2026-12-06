package tremor.hollow.events;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import tremor.core.lair.NestDrag;

/**
 * Event 10, the strands across the way (the owner, 2026-12-05, of the first take, tentacles standing in a row: «я думал
 * чтоб эти жгуты прям наискосок и может свисали слегка и чел бы их рубил и он типа на стенах бы свисали регдолом»):
 * where its four to eight strands hang in the way's section, and whether a player gets through between them. The
 * section is seen across the way at the step it lies on: {@code u} across (blocks, 0 the middle of the way's own cell,
 * toward its clockwise side), {@code v} up (world y), {@code s} along (0 the cell's middle, toward the heart). Each
 * strand is a rope ({@link StrandRope}) from one face of the rock to another (a wall, the floor, the roof), aslant, a
 * little longer than the way between its ends, so it sags. A body that a strand's line crosses, seen along the way, is
 * caught by it; a gap is a place where no strand left whole crosses a body. Struck by the blows' damage
 * ({@link NestDrag#strike(int, double, double)}), anywhere along it ({@link #wound}). Plain Java: the server lays them,
 * the clients hang them from the same numbers.
 */
public final class TentacleRules {
    /** Four to eight of them. */
    public static final int FEWEST = 4, MOST = 8;
    /** Where an end is held: the floor, the roof, the wall on the side of less {@code u}, the wall on the side of more. */
    public static final int FLOOR = 0, ROOF = 1, LOW = 2, HIGH = 3;
    /**
     * Through a gap this wide and this high (blocks) a player passes crouching, with a little room; one narrower or lower
     * than this stops them for sure (a player is 0.6 wide, 1.5 high crouching).
     */
    public static final double PASS_W = 0.7, PASS_H = 1.6, STOP_W = 0.55, STOP_H = 1.45;
    /** So many at the fewest and the most must be torn for a gap: never one alone, never most of them. */
    public static final int CUTS_FEWEST = 2, CUTS_MOST = 4;
    /**
     * A strand's lumps (the grab's: real blocks in free poses) are so big, each this much bigger or smaller at random;
     * it is longer than the way between its ends by so much (its slack: it sags), its ends within this far of the
     * section's middle along the way (so the strands slant along the way too and cross one another unevenly).
     */
    public static final double THIN = 0.09, THICK = 0.15, SPREAD = 0.12, SLACK_LEAST = 0.012, SLACK_MOST = 0.04, DEPTH = 0.42;
    /**
     * A strand pulled this much longer than itself lets a body no further ({@code TentacleLooks} pushes its own player
     * back harder the nearer to it); let go, it stays up to this much longer than it was (it sags a little more).
     */
    public static final double STRETCH = 0.035, LOOSEN = 0.012;
    /**
     * A strand is wounded where a stroke lands; a stroke within this far of a wound along the strand (blocks) deepens
     * it, one farther off opens a wound of its own, so many at the most; wounded through, the strand there is this much
     * longer than it was (it stretches at the wound).
     */
    public static final double NEAR = 0.3, GASH_MORE = 0.35;
    public static final int WOUNDS = 8;
    /** The gaps are looked for on a grid of this many squares a block. */
    private static final int PER_BLOCK = 20;
    /** So many ways of hanging are tried at a place before it is given up. */
    private static final int TRIES = 48;
    /** A test's count of strands to tear for the next ones laid (2 to 4), or null: as found ({@code /tremor hollow events tentacles}). */
    static Integer forcedCuts;
    /** A test's fewest strands to hang for the next ones laid (4 to 8), or null: four to six, as drawn ({@code events tentacles strands}). */
    static Integer forcedLeast;

    private TentacleRules() {
    }

    /**
     * One strand: its ends ({@code u, v, s} each, the faces they are held in), how long it is, how big its lumps are,
     * and how it hangs at rest (its rope's points, {@code u, v, s} each).
     */
    public record Strand(double[] a, int fromA, double[] b, int fromB, double length, double size, double[] line) {
        /** 1: it slants down toward less {@code u} (up toward more), -1: down toward more {@code u}. */
        public int lean() {
            return (b[0] - a[0]) * (b[1] - a[1]) > 0 ? 1 : -1;
        }

        /** Its lumps reach this far from its line (blocks). */
        public double reach() {
            return 0.5 * size + 0.02;
        }

        /** How far its middle can be pulled off its place at rest before it lets no further (blocks). */
        public double give() {
            double chord = Math.sqrt(sq(b[0] - a[0]) + sq(b[1] - a[1]) + sq(b[2] - a[2]));
            double most = length * (1 + STRETCH + LOOSEN) + 0.3; // and what two deep wounds give
            return Math.sqrt(Math.max(0, most * most - chord * chord)) / 2;
        }
    }

    /**
     * Strands hung across a section: they, the fewest of them that torn let a player pass ({@code cuts}: a mask of their
     * indices, {@code fewest} of them) and the gap they leave ({@code gapU} its middle across, {@code gapV} its floor).
     */
    public record Thicket(List<Strand> strands, int fewest, int cuts, double gapU, double gapV) {
    }

    /**
     * A strand is torn at one place once the blows there have taken this much of it ({@link NestDrag#blow}): one full
     * swing of an iron sword (6), of shears (as an iron sword) or of any axe, two of a wooden or a golden sword (4), five
     * of a bare hand (1). The owner, 2026-12-06 (a hand tore one on the 8th blow, shears and an iron axe on the 3rd):
     * «давай с 1-2 удара мечом/ножницами/топором и с 4-5 рукой».
     */
    public static final double LIFE = 5;

    /** The full blows of {@code damage} each at one place that a strand takes to be torn there. */
    public static int blows(double damage) {
        return NestDrag.blows(damage, LIFE);
    }

    // ---- its wounds ----

    /**
     * A strand's wounds ({@code where} along it in thousandths of its length, how deep of {@link NestDrag#THROUGH}, the
     * game time of its last stroke: three numbers each) after a stroke {@code at} (0..1 along it) at {@code now} of
     * {@code damage} ({@link NestDrag#blow}), the strand {@code length} long: the wound within {@link #NEAR} of the
     * stroke is deepened (the nearest), else a new one opens there ({@link #WOUNDS} at the most: then the nearest is
     * deepened wherever it is).
     */
    public static int[] wound(int[] wounds, double at, double damage, int now, double length) {
        int where = (int) Math.round(1000 * Math.max(0, Math.min(1, at))), best = -1;
        for (int w = 0; w + 2 < wounds.length; w += 3) {
            if (best < 0 || Math.abs(wounds[w] - where) < Math.abs(wounds[best] - where)) {
                best = w;
            }
        }
        boolean near = best >= 0 && Math.abs(wounds[best] - where) * length / 1000 <= NEAR;
        if (!near && wounds.length < 3 * WOUNDS) {
            int[] out = java.util.Arrays.copyOf(wounds, wounds.length + 3);
            out[wounds.length] = where;
            out[wounds.length + 1] = NestDrag.strike(0, damage, LIFE);
            out[wounds.length + 2] = now;
            return out;
        }
        int[] out = wounds.clone();
        out[best + 1] = NestDrag.strike(out[best + 1], damage, LIFE);
        out[best + 2] = now;
        return out;
    }

    /** Where (0..1 along it) a strand of these wounds is torn through, or -1: it holds yet. */
    public static double torn(int[] wounds) {
        for (int w = 0; w + 2 < wounds.length; w += 3) {
            if (wounds[w + 1] >= NestDrag.THROUGH) {
                return wounds[w] / 1000.0;
            }
        }
        return -1;
    }

    // ---- laying ----

    /**
     * The strands of a section whose open cells are {@code open[a][y]} (column {@code lo + a} across, row
     * {@code bottom + y} up): each from a place on one face of its rock to a place on another, aslant, sagging by its
     * own slack, as thick as it happens, hung one after another across whatever hole is still left a body's size, four
     * to eight in all; ragged, each its own by {@code seed}. Laid only if they are held on both walls and slant both
     * ways ({@link #mixed}), all whole no gap lets a player through, and some {@value #CUTS_FEWEST} to
     * {@value #CUTS_MOST} of them torn open one ({@link #fewest}; exactly {@code only} if that is not 0: a test's); null
     * if no way of hanging so is found, or the section is no plain tunnel (a column open in two runs), too wide, or has
     * no room for a player.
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
        if (grid.pass() == null || width > 3) {
            return null; // no room for a player even with nothing in the way; too wide a way for so few
        }
        Random r = new Random(seed * 0x9E3779B97F4A7C15L + 0x2545F4914F6CDD1DL);
        for (int attempt = 0; attempt < TRIES; attempt++) {
            List<Strand> strands = new ArrayList<>();
            int least = forcedLeast != null ? forcedLeast : FEWEST + r.nextInt(3);
            for (int tries = 0; tries < 90 && strands.size() < MOST; tries++) {
                double[] hole = null;
                if (strands.size() >= 2) {
                    grid.fill(strands, (1 << strands.size()) - 1);
                    hole = grid.hole();
                    if (hole == null && strands.size() >= least) {
                        break; // barred, and enough of them
                    }
                }
                Strand next = strand(r, open, lo, bottom, floor, roof, strands, hole);
                if (next != null) {
                    strands.add(next);
                }
            }
            if (strands.size() < FEWEST || !mixed(strands)) {
                continue;
            }
            Cut cut = fewest(grid, strands);
            // Two or three to tear first; four only if no such way of hanging is found.
            if (cut != null && (only > 0 ? cut.fewest == only
                    : cut.fewest >= CUTS_FEWEST && cut.fewest <= (attempt < TRIES / 2 ? 3 : CUTS_MOST))) {
                return new Thicket(List.copyOf(strands), cut.fewest, cut.mask, cut.u, cut.v);
            }
        }
        return null;
    }

    /**
     * Whether {@code strands} are held on both walls and slant both ways, at least two down each way, some from the
     * floor or the roof (the owner, 2026-12-05: «там все с одной стороны висят, типа только к одной стене прикреплены,
     * а можно типа рандома чтоб что-то в одну сторону что-то в другую сторону висело?»).
     */
    static boolean mixed(List<Strand> strands) {
        int low = 0, high = 0, ground = 0, up = 0;
        for (Strand s : strands) {
            for (int from : new int[]{s.fromA, s.fromB}) {
                low += from == LOW ? 1 : 0;
                high += from == HIGH ? 1 : 0;
                ground += from == FLOOR || from == ROOF ? 1 : 0;
            }
            up += s.lean() > 0 ? 1 : 0;
        }
        return Math.min(low, high) >= 2 && ground > 0 && Math.min(up, strands.size() - up) >= 2;
    }

    /** A place on the rock of the section on side {@code from}: {@code u, v, s}; null if that side has none there. */
    private static double[] end(Random r, int from, boolean[][] open, int lo, int bottom, int[] floor, int[] roof) {
        int width = open.length, height = open[0].length;
        double s = DEPTH * (2 * r.nextDouble() - 1);
        if (from == FLOOR || from == ROOF) {
            int a = r.nextInt(width);
            return new double[]{lo + a - 0.5 + 0.08 + 0.84 * r.nextDouble(), bottom + (from == FLOOR ? floor[a] : roof[a]), s};
        }
        int y = r.nextInt(height);
        for (int k = 0; k < width; k++) {
            int a = from == LOW ? k : width - 1 - k;
            if (open[a][y]) {
                return new double[]{lo + a + (from == LOW ? -0.5 : 0.5), bottom + y + 0.08 + 0.84 * r.nextDouble(), s};
            }
        }
        return null;
    }

    /**
     * One more strand for a section that has {@code strands}: between two faces, aslant (never level, never upright),
     * not slanting the way more of them do already, its line through the open cells only, not beside one hanging
     * nearly the same way, across {@code hole} (a hole a body's size still left: {@code u0, v0, u1, v1}; null:
     * anywhere); null if this draw finds none.
     */
    private static Strand strand(Random r, boolean[][] open, int lo, int bottom, int[] floor, int[] roof, List<Strand> strands,
                                 double[] hole) {
        int fromA = r.nextInt(4), fromB = (fromA + 1 + r.nextInt(3)) % 4;
        double[] a = end(r, fromA, open, lo, bottom, floor, roof), b = end(r, fromB, open, lo, bottom, floor, roof);
        if (a == null || b == null) {
            return null;
        }
        double du = b[0] - a[0], dv = b[1] - a[1], across = Math.hypot(du, dv);
        if (across < 1.2 || Math.abs(du) < 0.3 || Math.abs(dv) < 0.3) {
            return null; // too short, or too near level or upright
        }
        int leaning = 0;
        for (Strand other : strands) {
            leaning += other.lean();
        }
        if (leaning * (du * dv > 0 ? 1 : -1) > 0) {
            return null; // slanting the way more of them do already: the other way first
        }
        boolean crosses = hole == null;
        for (int k = 1; k < 24; k++) {
            double u = a[0] + du * k / 24, v = a[1] + dv * k / 24;
            if (!open(open, lo, bottom, u, v)) {
                return null;
            }
            crosses |= hole != null && u > hole[0] + 0.05 && u < hole[2] - 0.05 && v > hole[1] + 0.05 && v < hole[3] - 0.05;
        }
        if (!crosses) {
            return null;
        }
        for (Strand other : strands) { // none beside another hanging nearly the same way: no rows
            double ou = other.b[0] - other.a[0], ov = other.b[1] - other.a[1];
            double turn = Math.abs(du * ov - dv * ou) / (across * Math.hypot(ou, ov));
            double apart = Math.hypot((a[0] + b[0] - other.a[0] - other.b[0]) / 2, (a[1] + b[1] - other.a[1] - other.b[1]) / 2);
            if (turn < 0.25 && apart < 0.6) {
                return null;
            }
        }
        double size = THIN + (THICK - THIN) * r.nextDouble(), slack = SLACK_LEAST + (SLACK_MOST - SLACK_LEAST) * r.nextDouble();
        for (int shorter = 0; shorter < 2; shorter++, slack /= 3) {
            double length = Math.sqrt(du * du + dv * dv + sq(b[2] - a[2])) * (1 + slack);
            StrandRope rope = new StrandRope(a, b, length);
            double[] line = new double[3 * rope.n];
            boolean clear = true;
            for (int i = 0; i < rope.n; i++) {
                line[3 * i] = rope.x[i];
                line[3 * i + 1] = rope.y[i];
                line[3 * i + 2] = rope.z[i];
                // Hanging, it lies on no floor and in no rock (but by its ends, which are in theirs).
                clear &= i < 3 || i >= rope.n - 3 || open(open, lo, bottom, rope.x[i], rope.y[i] - 0.5 * size);
            }
            if (clear) {
                return new Strand(a, fromA, b, fromB, length, size, line);
            }
        }
        return null;
    }

    private static boolean open(boolean[][] open, int lo, int bottom, double u, double v) {
        int a = (int) Math.floor(u + 0.5) - lo, y = (int) Math.floor(v) - bottom;
        return a >= 0 && a < open.length && y >= 0 && y < open[0].length && open[a][y];
    }

    /** The fewest of the strands torn that leave a gap: how many, which (a mask), the gap's middle and floor. */
    private record Cut(int fewest, int mask, double u, double v) {
    }

    /**
     * The fewest of {@code strands} that torn let a player pass ({@link #PASS_W} by {@link #PASS_H} at the floor), none
     * of fewer leaving a gap they might or might not squeeze through (every one of fewer must stop them: nothing
     * narrower than {@link #STOP_W} by {@link #STOP_H} anywhere); null if there is none within {@link #CUTS_MOST}. None
     * torn: {@code fewest} 0 if the way is open anyway.
     */
    static Cut fewest(Grid grid, List<Strand> strands) {
        int n = strands.size(), all = (1 << n) - 1;
        for (int k = 0; k <= Math.min(CUTS_MOST, n); k++) {
            Cut found = null;
            boolean unclear = false;
            for (int mask = 0; mask <= all && found == null; mask++) {
                if (Integer.bitCount(mask) != k) {
                    continue;
                }
                grid.fill(strands, all & ~mask);
                double[] gap = grid.pass();
                if (gap != null) {
                    found = new Cut(k, mask, gap[0], gap[1]);
                } else if (grid.hole() != null) {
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
     * Whether a player passes the section {@code open} ({@link #layout}'s) with those of {@code strands} whole whose
     * bits are set in {@code whole}: a gap {@link #PASS_W} by {@link #PASS_H} at the floor.
     */
    public static boolean passes(boolean[][] open, int lo, int bottom, List<Strand> strands, int whole) {
        Grid grid = new Grid(open, lo, bottom);
        grid.fill(strands, whole);
        return grid.pass() != null;
    }

    /**
     * Whether nothing of a player's size gets through the section {@code open} with those of {@code strands} whole
     * whose bits are set in {@code whole}: no gap {@link #STOP_W} by {@link #STOP_H} anywhere, at any height.
     */
    public static boolean stops(boolean[][] open, int lo, int bottom, List<Strand> strands, int whole) {
        Grid grid = new Grid(open, lo, bottom);
        grid.fill(strands, whole);
        return grid.hole() == null;
    }

    /**
     * Where along strand {@code k} of {@code strands} (0..1) a stroke from before them lands on it and on no other: the
     * place nearest its middle that no other strand whole (all but those in {@code torn}, a mask) crosses within a
     * lump or two, seen along the way.
     */
    public static double clear(List<Strand> strands, int k, int torn) {
        Strand own = strands.get(k);
        int n = own.line.length / 3;
        for (double t : new double[]{0.5, 0.42, 0.58, 0.35, 0.65, 0.28, 0.72, 0.2, 0.8}) {
            int i = (int) Math.round(t * (n - 1));
            boolean covered = false;
            for (int o = 0; o < strands.size() && !covered; o++) {
                double[] line = strands.get(o).line;
                for (int j = 0; o != k && (torn >> o & 1) == 0 && j < line.length && !covered; j += 3) {
                    covered = Math.hypot(line[j] - own.line[3 * i], line[j + 1] - own.line[3 * i + 1]) < 0.3;
                }
            }
            if (!covered) {
                return t;
            }
        }
        return 0.5;
    }

    /**
     * The section on a grid of {@value #PER_BLOCK} squares a block: which squares are rock, and with some strands whole
     * which are shut (rock, or within a strand's lumps of its line as it hangs), summed up from a corner so that any
     * rectangle's shut squares are counted at once.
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

        /** Those of {@code strands} whose bits are set in {@code whole} hang whole. */
        void fill(List<Strand> strands, int whole) {
            System.arraycopy(rock, 0, shut, 0, rock.length);
            for (int k = 0; k < strands.size(); k++) {
                if ((whole >> k & 1) == 0) {
                    continue;
                }
                Strand s = strands.get(k);
                double reach = s.reach();
                for (int p = 0; p + 5 < s.line.length; p += 3) {
                    for (int part = 0; part < 3; part++) { // along each stretch of its line
                        double u = s.line[p] + (s.line[p + 3] - s.line[p]) * part / 3;
                        double v = s.line[p + 1] + (s.line[p + 4] - s.line[p + 1]) * part / 3;
                        int i0 = Math.max(0, (int) Math.floor((u - reach - u0) * PER_BLOCK));
                        int i1 = Math.min(nu - 1, (int) Math.floor((u + reach - u0) * PER_BLOCK));
                        int j0 = Math.max(0, (int) Math.floor((v - reach - v0) * PER_BLOCK));
                        int j1 = Math.min(nv - 1, (int) Math.floor((v + reach - v0) * PER_BLOCK));
                        for (int i = i0; i <= i1; i++) {
                            for (int j = j0; j <= j1; j++) {
                                shut[i * nv + j] = true;
                            }
                        }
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

        /**
         * A gap a player might get through somewhere ({@link #STOP_W} by {@link #STOP_H}: squares wholly in it), at any
         * height: {@code u0, v0, u1, v1}; null if there is none (nobody passes).
         */
        double[] hole() {
            int w = (int) Math.round(STOP_W * PER_BLOCK), h = (int) Math.round(STOP_H * PER_BLOCK);
            for (int i = 0; i + w <= nu; i++) {
                for (int j = 0; j + h <= nv; j++) {
                    if (free(i, j, w, h)) {
                        return new double[]{u0 + i / (double) PER_BLOCK, v0 + j / (double) PER_BLOCK,
                                u0 + (i + w) / (double) PER_BLOCK, v0 + (j + h) / (double) PER_BLOCK};
                    }
                }
            }
            return null;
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

    private static double sq(double x) {
        return x * x;
    }
}
