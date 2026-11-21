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
         * How far its blocks are turned (quarter turns clockwise seen from above) so that they lean in to the heart:
         * 0 where the heart lies to the north-west of it.
         */
        public int turn() {
            int sx = CORNERS[corner][0], sz = CORNERS[corner][1];
            return sx > 0 ? sz > 0 ? 0 : 3 : sz > 0 ? 1 : 2;
        }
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
     * A finger's crack as the raid goes: shut, or open with so many of its points burst from the top (the next lit,
     * those under it marked); it runs down the finger a point at a time as it opens ({@link #run}).
     */
    public static final class Crack {
        public final int points;
        /** Whether it is open; how many of its points have burst (from the top); how far down it has run yet. */
        private boolean open, gone;
        private int burst, shown;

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

        /** How many of its points the crack has run down to yet, from the top. */
        public int shown() {
            return shown;
        }

        /** Whether it is open and has run all the way down: its lit point can be struck. */
        public boolean ready() {
            return open && !gone && shown >= points;
        }

        /** A crack opens down the finger, from its top: nothing of it burst. */
        public void split() {
            if (!gone) {
                open = true;
                burst = 0;
                shown = 0;
            }
        }

        /** It runs a point further down as it opens; whether it did. */
        public boolean run() {
            if (!open || gone || shown >= points) {
                return false;
            }
            shown++;
            return true;
        }

        /** The lit point is struck: it bursts; whether the finger breaks away with it (that was its bottom point). */
        public boolean strike() {
            if (!ready()) {
                return false;
            }
            burst++;
            gone = burst >= points;
            return gone;
        }

        /**
         * A small one mends it a step: the lowest burst point grows shut and is the lit one again (the one lit
         * under it goes back to waiting), or, none burst, the crack shuts; whether anything was mended.
         */
        public boolean mend() {
            if (!open || gone) {
                return false;
            }
            if (burst > 0) {
                burst--;
            } else {
                open = false;
                shown = 0;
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
