package tremor.core.clot;

import java.util.function.IntBinaryOperator;

/**
 * A mock (the owner, 2026-12-22: «вот прям с центра неба он опускается относительно быстро, потом плавно будто резинка
 * натянулась впритык игрока и потом обратно в небо ушло ... без ожидания на одной точке долго»): how the big creature
 * ({@link Angel}) drops out of the middle of the sky onto a player, as if it hung on a rubber band: fast, then ever softer,
 * till its heart is before their very eyes and the band is drawn out; which then snaps it back up. Plain Java; blocks,
 * and seconds from the moment the sky lights up.
 */
public final class Visit {
    /** It starts down out of the light; it is at its lowest; the band snaps it up; it is gone. */
    public static final double DROPS = 0.4, LOW = 3.2, SNAPS = 3.6, GONE = 5.7;
    /**
     * How fast it falls and is pulled up near by (blocks a second), how long the band takes to turn it (seconds), and how
     * much faster it is the farther off (a cube's share): it comes from where it is but a dot, and goes there.
     */
    private static final double FALLS = 230, SOFT = 1.9, FAR = 60, FLIES = 300, HARD = 1.3, AWAY = 90;
    /** Its wheels, lighter than its body, follow it so late (seconds), at most so far off, and hang so high when it is drawn out. */
    private static final double LATE = 0.14, OFF = 7, LIFT = 6;
    /** So many beats of its heart it is old at its lowest: then its shell, ever turning, opens right under its heart for a moment. */
    public static final int BEATS = 8;
    /** Its middle comes so near over the eyes (they are inside its shell then, its heart five blocks before them). */
    static final double NEAR = 16.6;
    /** Drawn out, it reaches this far down from its middle and this far to the sides. */
    static final double BODY = 17.7, WIDE = 13.5;
    /** Its wheels' reach to the sides, and how far under its middle they can be then. */
    static final double WHEELS = 26.5, UNDER = 11;

    private Visit() {
    }

    /** How high over its lowest place its middle is. */
    public static double over(double s) {
        double t = Math.abs(s < LOW ? LOW - s : Math.max(0, s - SNAPS));
        return s < LOW ? FALLS * (Math.hypot(t, SOFT) - SOFT) + FAR * t * t * t : FLIES * (Math.hypot(t, HARD) - HARD) + AWAY * t * t * t;
    }

    /** How much of its size it has, 0 to 1: up there it comes out of nothing and is gone into it. */
    public static double size(double s) {
        return Clot.smooth((s - DROPS) / 0.4) * Clot.smooth((GONE - s) / 0.4);
    }

    /** How far it is drawn out, 0 to 1: the more the slower it falls, most as the band lets go; then it quivers. */
    public static double drawn(double s) {
        double since = s - SNAPS;
        return since < 0 ? Clot.smooth((s - LOW + 1) / (SNAPS - LOW + 1)) : Math.exp(-2.6 * since) * (0.5 + 0.5 * Math.cos(9 * since));
    }

    /** How far over its body's middle its wheels' is. */
    public static double wheels(double s) {
        double behind = over(s - LATE) - over(s);
        return OFF * Math.tanh(behind / OFF) + LIFT * drawn(s);
    }

    /**
     * The least height of its middle over (x, z), drawn out, at which it is right before eyes at {@code eyes} and nothing
     * of it touches what stands there ({@code tops}: the height of the topmost thing at a column).
     */
    public static double lowest(double x, double z, double eyes, IntBinaryOperator tops) {
        double low = eyes + NEAR;
        for (int cx = (int) Math.floor(x - WHEELS); cx <= x + WHEELS; cx++) {
            for (int cz = (int) Math.floor(z - WHEELS); cz <= z + WHEELS; cz++) {
                double dx = Math.max(0, Math.max(cx - x, x - cx - 1)), dz = Math.max(0, Math.max(cz - z, z - cz - 1)), q = Math.hypot(dx, dz);
                if (q < WHEELS) {
                    low = Math.max(low, tops.applyAsInt(cx, cz) + 0.5 + (q < WIDE ? BODY * Math.sqrt(1 - q * q / (WIDE * WIDE)) : 0));
                    low = Math.max(low, q > 11 ? tops.applyAsInt(cx, cz) + 0.5 + UNDER : low);
                }
            }
        }
        return low;
    }
}
