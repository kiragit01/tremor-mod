package tremor.core.shape;

/**
 * Mock looks of the hill that swallows a player (the user, 2026-11-12, alternatives to the plain hill whose copies close
 * over the view), as heights of the ground around the swallowed player; the copies move, never the player or the camera.
 * Chosen on the server ({@code /tremor swallow look <name>}) and sent with the Awakening. Plain Java; every number
 * provisional.
 */
public final class SwallowShape {
    /** The plain hill; the walls that rise round the player with a ragged hole over them closing like an iris; fingers
     * of blocks rising round and closing in; a wall of blocks coming from one side and breaking over them; the plain
     * hill breathing and squeezing in pulses (with a heartbeat on the client). */
    public static final int PLAIN = 0, WINDOW = 1, FIST = 2, WAVE = 3, FLESH = 4;
    public static final String[] NAMES = {"plain", "window", "fist", "wave", "flesh"};
    /** The looks rise at most this many times the plain hill's whole height. */
    public static final double TALL = 1.8;

    private SwallowShape() {
    }

    /**
     * The height of the ground {@code dx, dz} from the swallowed player's feet in {@code look}, the plain hill being
     * {@code peak} high now of {@code full} at its end (it grows as the square of the time, so the swallowing is
     * {@code sqrt(peak / full)} of the way through), {@code seed} (0..1) telling this swallowing from another. Only for
     * {@link #WINDOW}, {@link #FIST} and {@link #WAVE}.
     */
    public static double height(int look, double peak, double full, double dx, double dz, double seed) {
        double p = Math.sqrt(Math.max(0, Math.min(1, peak / full)));
        double d = Math.hypot(dx, dz), a = Math.atan2(dz, dx);
        switch (look) {
            case WINDOW -> {
                double hole = (1 - smooth(0.35, 0.95, p)) * (2.2 + 0.9 * ragged(a, seed, 11));
                double wall = full * 1.6 * smooth(0, 0.45, p) * Math.exp(-sq(Math.max(0, d - hole) / 2.8));
                return wall * Math.max(smooth(hole, hole + 0.9, d), smooth(0.9, 1, p));
            }
            case FIST -> {
                double r = 2.8 * (1 - 0.8 * smooth(0.3, 1, p));
                double fingers = 0;
                for (int k = 0; k < 7; k++) {
                    double ak = seed * 7 + k * 2 * Math.PI / 7 + 0.35 * ragged(k, seed, 7);
                    double arc = Math.abs(Math.IEEEremainder(a - ak, 2 * Math.PI)) * Math.max(d, 0.6);
                    fingers = Math.max(fingers, Math.exp(-sq(arc / 0.6) - sq((d - r) / 0.85)));
                }
                double palm = smooth(0.82, 1, p) * Math.exp(-sq(d / 1.8));
                return full * 1.8 * smooth(0, 0.55, p) * Math.max(fingers, palm);
            }
            case WAVE -> {
                double dir = seed * 2 * Math.PI;
                double s = dx * Math.cos(dir) + dz * Math.sin(dir), side = -dx * Math.sin(dir) + dz * Math.cos(dir);
                double front = -6.5 + 8 * smooth(0, 0.85, p);
                double wall = Math.exp(-sq((s - front) / 1.4) - sq(side / 5)) * (1 - 0.45 * smooth(0.75, 1, p));
                double rubble = smooth(0.6, 1, p) * Math.exp(-sq(d / 2.3));
                return full * 1.7 * Math.max(wall, rubble);
            }
            default -> {
                return 0; // the plain hill and its breathing are the field's own (AwakeningField)
            }
        }
    }

    /** A ragged wobble in -1..1 by sectors of the angle {@code a} ({@code n} to the round), the same for a seed. */
    static double ragged(double a, double seed, int n) {
        int sector = (int) Math.floor((a / (2 * Math.PI) + 0.5) * n);
        long h = (long) (seed * 1_000_003) * 31 + sector * 0x9E3779B97F4A7C15L;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return ((h >>> 11) / (double) (1L << 53)) * 2 - 1;
    }

    private static double smooth(double from, double to, double x) {
        double t = Math.max(0, Math.min(1, (x - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    private static double sq(double v) {
        return v * v;
    }
}
