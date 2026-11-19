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
     * hill breathing and squeezing in pulses (with a heartbeat on the client); the ground parting under the player in
     * lips that fold outward over deeper layers, the player sinking between them, until they close over; no hill at all, the
     * ground round the player going to a black bog that draws them down (the owner, 2026-11-13: odd that the oil, a
     * liquid, rises as a hill), meant for the inside {@link SwallowInside#EATEN} ({@link #bog}). */
    public static final int PLAIN = 0, WINDOW = 1, FIST = 2, WAVE = 3, FLESH = 4, OPENS = 5, BOG = 6, BOG_BLOCKS = 7;
    public static final String[] NAMES = {"plain", "window", "fist", "wave", "flesh", "opens", "bog", "bogblocks"};

    /**
     * Whether the look is a bog: {@link #BOG}, its black one continuous stain ({@link SwallowStain}), or
     * {@link #BOG_BLOCKS}, the same bog in the dabs face by face ({@link #bog}), kept for a before and after.
     */
    public static boolean isBog(int look) {
        return look == BOG || look == BOG_BLOCKS;
    }
    /**
     * {@link #BOG}: the black starts at the feet this long into the swallowing (seconds), this much later for every
     * block out, and up to this much later by chance; a face takes this long from its first dab to covered. It reaches
     * this far (blocks from the feet), up to this much farther by the column's chance; within this much of its reach
     * the rim never covers, its dabs coming and going slowly (this often a second).
     */
    private static final double BOG_START = 0.05, BOG_OUT = 0.22, BOG_CHANCE = 0.5, BOG_WINDOW = 0.5,
            BOG_REACH = 3.0, BOG_REACH_CHANCE = 1.2, BOG_RIM = 1.2, BOG_RIM_RATE = 0.35;
    /** The looks rise at most this many times the plain hill's whole height. */
    public static final double TALL = 1.8;
    /**
     * {@link #OPENS}: how high the floor of its hole rises (blocks), just enough to be drawn as a copy and painted
     * black; how wide the hole opens at first (blocks from the feet, before its ragged edge: the eyes looking ahead
     * see its floor from 1.62 on), how much wider it gets as the lips fold outward, and how ragged its edge is (a
     * share of its width either way).
     */
    public static final double FLOOR = 0.12, HOLE = 2.2, WIDEN = 0.6, RAGGED = 0.2;
    /** {@link #OPENS}: from this share of the swallowing on its hole fills up to the lips, over the player. */
    public static final double CLOSE = 0.72;

    private SwallowShape() {
    }

    /**
     * {@link #BOG}: how far a face of the ground {@code distance} from the swallowed player's feet (blocks, across) is
     * painted {@code seconds} into the swallowing, {@code chance} the face's own and {@code column} its column's (each
     * 0..1). From the feet outward, a little by chance, so it spreads ragged; never past the column's reach, so the rim
     * is ragged too; near it the face is painted less and breathes, its dabs coming and going.
     */
    public static double bog(double seconds, double distance, double chance, double column) {
        double reach = BOG_REACH + BOG_REACH_CHANCE * column;
        if (distance >= reach) {
            return 0;
        }
        double p = Math.max(0, Math.min(1, (seconds - BOG_START - BOG_OUT * distance - BOG_CHANCE * chance)
                / BOG_WINDOW));
        double rim = (reach - distance) / BOG_RIM;
        if (rim < 1) {
            double breath = 0.5 + 0.5 * Math.sin(2 * Math.PI * (BOG_RIM_RATE * seconds + chance));
            p = Math.min(p, rim * (0.45 + 0.5 * breath));
        }
        return p;
    }

    /**
     * The height of the ground {@code dx, dz} from the swallowed player's feet in {@code look}, the plain hill being
     * {@code peak} high now of {@code full} at its end (it grows as the square of the time, so the swallowing is
     * {@code sqrt(peak / full)} of the way through), {@code seed} (0..1) telling this swallowing from another. Only for
     * {@link #WINDOW}, {@link #FIST}, {@link #WAVE} and {@link #OPENS}.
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
            case OPENS -> {
                // A ragged hole opens under the player first, its floor black (the client paints it); then its rim
                // rises in lips that fold outward as they rise (their inner face, steep, and their crest both move
                // out), so the player seems to sink between them past the layers it shows (SwallowPaint).
                double hole = hole(p, a, seed);
                double crest = hole + 0.45 + 0.6 * smooth(0.15, 0.8, p) * (1 + 0.35 * ragged(a, seed + 0.37, 7));
                double lip = full * 1.7 * smooth(0.1, 0.85, p) * (1 + 0.12 * ragged(a, seed + 0.71, 11));
                double outer = d <= crest ? 1 : Math.exp(-sq((d - crest) / (0.8 + 0.6 * p)));
                double inner = smooth(hole, hole + 0.45, d);
                double open = Math.max(FLOOR * smooth(0, 0.15, p) * (1 - inner), lip * inner * outer);
                // Closing over them: the hole fills up to the lips, its floor rising through the player.
                return open + (lip * outer - open) * smooth(CLOSE, 1, p);
            }
            default -> {
                return 0; // the plain hill and its breathing are the field's own (AwakeningField)
            }
        }
    }

    /**
     * {@link #OPENS}: whether the column {@code dx, dz} from the swallowed player's feet lies in its hole at its widest:
     * its floor, painted black, all its copies black when it closes over the player.
     */
    public static boolean floor(double dx, double dz, double seed) {
        return Math.hypot(dx, dz) < hole(1, Math.atan2(dz, dx), seed);
    }

    /**
     * {@link #OPENS}: how far from the swallowed player's feet its hole reaches at the angle {@code a} (radians,
     * {@code atan2(dz, dx)}) {@code p} of the way through the swallowing: it opens fast at first, then widens slowly as
     * the lips fold outward; it never narrows (it closes by filling up).
     */
    public static double hole(double p, double a, double seed) {
        return (0.9 + (HOLE - 0.9) * smooth(0, 0.15, p) + WIDEN * smooth(0.15, 0.7, p))
                * (1 + RAGGED * ragged(a, seed, 9));
    }

    /** The seed of the swallowing whose player stood at {@code x, z} (0..1), as every client works it out alike. */
    public static double seed(double x, double z) {
        double s = Math.sin(x * 12.9898 + z * 78.233) * 43758.5453;
        return s - Math.floor(s);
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
