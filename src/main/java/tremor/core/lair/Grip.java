package tremor.core.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import tremor.core.math.SeedMix;

/**
 * The grip that holds a lair's heart on its socket (the owner, 2026-11-21: the node held by something that must be
 * broken away point by point with a pickaxe, a side at a time), plain Java: three or four fingers of the creature's
 * flesh standing at the corners round the heart, each a column from the floor up past the heart's side (now and then
 * over its shoulder), with roots spread on the floor beside it; and how a finger's crack goes. A crack opens down one
 * finger and runs to its foot: its cells are its points, the top one lit; struck with a pickaxe the lit one bursts and
 * the next lights below; the bottom one burst, the finger breaks away. A small one at the grip mends an open crack a
 * point at a time from the bottom up and at last shuts it. The world's side is {@code tremor.lair.WorldLairs}.
 */
public final class Grip {
    /** How a point looks: no crack in it; on the crack, waiting; lit, the one to strike; burst. */
    public static final int WHOLE = 0, MARKED = 1, LIT = 2, BURST = 3;
    /** What part of a finger a cell is: a root on the floor, its foot, a knuckle, its tip against the heart. */
    public static final int ROOT = 0, FOOT = 1, KNUCKLE = 2, TIP = 3;
    /** The corners round the heart a finger stands at {dx, dz}. */
    static final int[][] CORNERS = {{1, 1}, {1, -1}, {-1, -1}, {-1, 1}};

    private Grip() {
    }

    /**
     * One finger: the corner it stands at (an index of {@link #CORNERS}), its points from the top down {x, y, z}
     * (the cells a crack runs through) and its roots on the floor, in the lair's own cells.
     */
    public record Finger(int corner, List<int[]> points, List<int[]> roots) {
        /** Every cell of it, its points first. */
        public List<int[]> cells() {
            List<int[]> all = new ArrayList<>(points);
            all.addAll(roots);
            return all;
        }

        /** The way out from the heart it stands {dx, dz} (not of unit length). */
        public int[] out() {
            return CORNERS[corner];
        }

        /** What part of it point {@code i} (from the top) is: its tip, a knuckle, its foot. */
        public int kind(int i) {
            return i == 0 ? TIP : i == points.size() - 1 ? FOOT : KNUCKLE;
        }

        /**
         * Where along it {@code t} lies (0 its foot on the floor, 1 its tip on the heart), from the heart's own cell
         * {@code heart} ({@link LairShape#heartAt}): blocks with fractions, in the lair's cells. A curve up its corner of
         * the socket, beside the heart and over onto its shoulder (higher for a finger of four points): it clasps it.
         */
        public double[] at(double t, int[] heart) {
            int sx = CORNERS[corner][0], sz = CORNERS[corner][1];
            double over = points.size() > 3 ? 1 : 0, u = 1 - t;
            double[] y = {-2, -0.9, 0.55 + 0.55 * over, 1.0 + 0.3 * over};
            double[] r = {0.95, 0.95, 0.95, 0.3}; // how far out from the heart's middle, on its diagonal
            double a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, d = t * t * t;
            double out = a * r[0] + b * r[1] + c * r[2] + d * r[3];
            return new double[]{heart[0] + 0.5 + sx * out, heart[1] + a * y[0] + b * y[1] + c * y[2] + d * y[3],
                    heart[2] + 0.5 + sz * out};
        }

        /** Where point {@code i} (from the top) lies along it: the middle of its stretch of the curve. */
        public double pointT(int i) {
            return (points.size() - i - 0.5) / points.size();
        }

        /**
         * Its outer side at {@code t}, {@code lift} off it: away from the heart (outward up its column, outward and up
         * over the heart's shoulder), where its crack runs and a small one mending it clings.
         */
        public double[] side(double t, int[] heart, double lift) {
            double[] p = at(t, heart);
            int sx = CORNERS[corner][0], sz = CORNERS[corner][1];
            double up = 0.85 * t * t, len = Math.sqrt(1 + up * up), r = thickness(t) / 2 + lift;
            return new double[]{p[0] + sx / Math.sqrt(2) * r / len, p[1] + up * r / len, p[2] + sz / Math.sqrt(2) * r / len};
        }
    }

    /** How thick a finger is at {@code t} along it (blocks): thickest at its foot, thinnest at its tip. */
    public static double thickness(double t) {
        return 0.6 + (0.27 - 0.6) * t;
    }

    /** The light of the heart through a point of the crack that looks {@code look}: faint where it waits, more at the one to strike. */
    public static int light(int look) {
        return look == MARKED ? 2 : look == LIT ? 6 : 0;
    }

    /** Bits a finger has in {@link #pack}. */
    private static final int PACKED = 12;

    /**
     * The grip as the clients are told of it (the world has no blocks of it): twelve bits a finger, from the first: its
     * own bit, set once it is broken away; two for the strokes its lit point has taken; one set once its stone claw has
     * crumbled away ({@code crumbled}: a bit a finger); then two for each of its points from the top, their looks.
     */
    public static long pack(Crack[] cracks, int crumbled) {
        long bits = 0;
        for (int f = 0; f < Math.min(CORNERS.length, cracks.length); f++) {
            long one = (cracks[f].gone() ? 1 : 0) | (long) Math.min(3, cracks[f].hits()) << 1 | (long) (crumbled >> f & 1) << 3;
            for (int i = 0; i < Math.min(4, cracks[f].points); i++) {
                one |= (long) cracks[f].look(i) << (4 + 2 * i);
            }
            bits |= one << (PACKED * f);
        }
        return bits;
    }

    /** Of {@link #pack}: whether finger {@code f} is broken away. */
    public static boolean gone(long bits, int f) {
        return (bits >>> (PACKED * f) & 1) != 0;
    }

    /** Of {@link #pack}: whether the stone claw of finger {@code f} has crumbled away. */
    public static boolean crumbled(long bits, int f) {
        return (bits >>> (PACKED * f + 3) & 1) != 0;
    }

    /** Of {@link #pack}: the strokes the lit point of finger {@code f} has taken. */
    public static int hits(long bits, int f) {
        return (int) (bits >>> (PACKED * f + 1) & 3);
    }

    /** Of {@link #pack}: how point {@code i} (from the top) of finger {@code f} looks. */
    public static int look(long bits, int f, int i) {
        return (int) (bits >>> (PACKED * f + 4 + 2 * i) & 3);
    }

    /**
     * The fingers of the grip of the lair of {@code shape} and {@code seed}: at three or four of the corners round the
     * heart's stalk, each from the floor up past the heart's side (three points) or over its shoulder (four), its
     * roots wandering out over the floor from its foot, one to three cells; each of its own height and roots.
     */
    public static List<Finger> fingers(LairShape shape, long seed) {
        Random random = new Random(SeedMix.of(seed, 0x6219));
        int hx = shape.heartAt[0], hz = shape.heartAt[2], floor = shape.heart.y;
        int skip = random.nextDouble() < 0.5 ? random.nextInt(CORNERS.length) : -1;
        List<Finger> fingers = new ArrayList<>();
        for (int c = 0; c < CORNERS.length; c++) {
            boolean over = random.nextDouble() < 0.4;
            int roots = 1 + random.nextInt(3);
            if (c == skip) {
                continue;
            }
            int sx = CORNERS[c][0], sz = CORNERS[c][1], x = hx + sx, z = hz + sz;
            List<int[]> points = new ArrayList<>();
            for (int y = floor + (over ? 3 : 2); y >= floor; y--) {
                points.add(new int[]{x, y, z});
            }
            List<int[]> spread = new ArrayList<>();
            for (int i = 0; i < roots; i++) {
                boolean alongX = random.nextBoolean();
                int nx = x + (alongX ? sx : 0), nz = z + (alongX ? 0 : sz);
                if (!shape.air(nx, floor, nz) || shape.air(nx, floor - 1, nz)) {
                    break; // the floor rises there, or falls away
                }
                spread.add(new int[]{nx, floor, nz});
                x = nx;
                z = nz;
            }
            fingers.add(new Finger(c, points, spread));
        }
        return fingers;
    }

    /**
     * A finger's crack as the raid goes: shut, or open down to so many of its points (it runs down a point at a time
     * as it splits) with so many burst from the top, the next lit, those under it marked. Struck, the lit point cracks
     * further, and at the {@link RaidRules#HITS}th stroke it bursts and the crack splits on down (its cracking eases back
     * a stroke at a time while nobody strikes it); mended, it goes back from the bottom up: the marked points go out,
     * then the burst ones grow back (the lowest lit again, its cracking gone), and last the lit top one: shut.
     */
    public static final class Crack {
        public final int points;
        private boolean open, gone, opening;
        private int burst, shown, hits;

        public Crack(int points) {
            this.points = points;
        }

        public boolean open() {
            return open;
        }

        /** Whether the finger has broken away (its bottom point burst). */
        public boolean gone() {
            return gone;
        }

        public int burst() {
            return burst;
        }

        /** How many of its points the crack has run down to, from the top. */
        public int shown() {
            return shown;
        }

        /** The strokes its lit point has taken (it bursts at {@link RaidRules#HITS}). */
        public int hits() {
            return hits;
        }

        /** Whether its lit point shows: it can be struck. */
        public boolean ready() {
            return open && !gone && burst < shown;
        }

        /** A crack opens down the finger, from its top: nothing of it burst. */
        public void split() {
            if (!gone) {
                open = true;
                opening = true;
                burst = 0;
                shown = 0;
                hits = 0;
            }
        }

        /** It runs a point further down while it splits; whether it did. */
        public boolean run() {
            if (!open || gone || !opening || shown >= points) {
                opening = false;
                return false;
            }
            shown++;
            opening = shown < points;
            return true;
        }

        /**
         * The lit point is struck: it cracks further, and at the {@link RaidRules#HITS}th stroke it bursts and the crack
         * splits on down; whether the finger breaks away (its bottom point burst).
         */
        public boolean strike() {
            if (!ready()) {
                return false;
            }
            if (++hits < RaidRules.HITS) {
                return false;
            }
            hits = 0;
            burst++;
            gone = burst >= points;
            opening = !gone;
            return gone;
        }

        /** Its lit point's cracking goes back a stroke (nobody struck it a while); whether it had any. */
        public boolean ease() {
            if (hits <= 0) {
                return false;
            }
            hits--;
            return true;
        }

        /** The finger was broken away already (as its lair was kept). */
        public void lost() {
            open = true;
            opening = false;
            gone = true;
            burst = points;
            shown = points;
            hits = 0;
        }

        /** A finger broken away fed back: it stands again but for its last point, the bottom one lit. Whether it was gone. */
        public boolean revive() {
            if (!gone) {
                return false;
            }
            gone = false;
            open = true;
            opening = false;
            shown = points;
            burst = points - 1;
            hits = 0;
            return true;
        }

        /**
         * A small one mends it a step from the bottom up: its lowest marked point goes out; none marked, its lowest
         * burst point grows back and is the lit one (the lit one under it goes out, its cracking with it); only the lit
         * top one left, the crack swells shut. Whether anything was mended.
         */
        public boolean mend() {
            if (!open || gone) {
                return false;
            }
            opening = false;
            if (shown > burst + 1) {
                shown--;
            } else if (burst > 0) {
                burst--;
                shown = burst + 1;
                hits = 0;
            } else {
                open = false;
                shown = 0;
                hits = 0;
            }
            return true;
        }

        /** How point {@code i} (from the top) looks now. */
        public int look(int i) {
            if (gone) {
                return BURST;
            }
            if (!open || i >= shown) {
                return WHOLE;
            }
            return i < burst ? BURST : i == burst ? LIT : MARKED;
        }
    }
}
