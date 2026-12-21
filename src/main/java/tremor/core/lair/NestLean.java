package tremor.core.lair;

/**
 * A player's body bent over a main nest's rim with one arm down its cup ({@link NestHand}), as everyone but they see it:
 * its hips go back a little over standing feet, its trunk leans over from them and turns the reaching shoulder forward,
 * just as far as the arm needs to end at the heart. In the body model's own frame and pixels: x to its left, y down (its
 * neck at 0, hips at 12, feet at 24), z back. Plain Java.
 */
public final class NestLean {
    /** The hips back over the feet, the arm's reach from its shoulder and how far it is drawn out of it (pixels). */
    public static final double BACK = 2.9, ARM = 10, DRAWN = 1.6;
    /** The trunk's turn to the reaching side, and the farthest it leans (radians). */
    public static final double TURN = 0.44, MOST = 1.35;
    /** The middle of a shoulder: to its side of the neck, down from it. */
    private static final double SIDE = 6, DOWN = 2;

    /** How it stands: its trunk's lean and turn (radians), its hips back, its neck, the middle of its reaching shoulder. */
    public record Bow(double lean, double turn, double back, double neckY, double neckZ, double[] shoulder) {
        /** How far the arm is drawn out of its shoulder to end at {@code x, y, z} (0 .. {@link NestLean#DRAWN}). */
        public double drawn(double x, double y, double z) {
            return Math.max(0, Math.min(DRAWN, dist(shoulder, x, y, z) - ARM));
        }
    }

    private NestLean() {
    }

    /**
     * The body bent {@code in} of the way (0 upright .. 1) to where its arm on {@code side} (1 its right, -1 its left)
     * ends at {@code x, y, z}: bent as far as it goes if even that is too near for it.
     */
    public static Bow bow(double x, double y, double z, int side, double in) {
        double lo = 0, hi = MOST, hips = BACK;
        for (int i = 0; i < 24; i++) { // the farther it leans, the nearer its shoulder comes to what lies down before it
            double mid = (lo + hi) / 2;
            if (dist(shoulder(mid, TURN, BACK, side), x, y, z) > ARM + DRAWN) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        for (; hips > -BACK && dist(shoulder(hi, TURN, hips, side), x, y, z) > ARM + DRAWN; hips -= 0.05) {
            // standing a step off, it cannot reach so: its hips come forward over its feet
        }
        double lean = in * hi, turn = in * TURN, back = in * hips;
        return new Bow(lean, turn, back, 12 - 12 * Math.cos(lean), back - 12 * Math.sin(lean), shoulder(lean, turn, back, side));
    }

    private static double[] shoulder(double lean, double turn, double back, int side) {
        double y = DOWN - 12, z = -SIDE * Math.sin(turn);
        return new double[]{-side * SIDE * Math.cos(turn), 12 + y * Math.cos(lean) - z * Math.sin(lean),
                back + y * Math.sin(lean) + z * Math.cos(lean)};
    }

    private static double dist(double[] a, double x, double y, double z) {
        return Math.sqrt((a[0] - x) * (a[0] - x) + (a[1] - y) * (a[1] - y) + (a[2] - z) * (a[2] - z));
    }
}
