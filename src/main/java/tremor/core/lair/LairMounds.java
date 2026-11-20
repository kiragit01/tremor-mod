package tremor.core.lair;

/**
 * The earth dug out of a lair's crater, heaped round its rim: what makes a lair seen from far off on level ground,
 * where a crater and a stain are not. Not a rampart: a few lumps of different sizes at places of their own round
 * the rim, with gaps between them to walk in by, each a low uneven heap, and a stray block here and there. Plain
 * Java; every number provisional.
 */
public final class LairMounds {
    /** A lump to about every this many blocks of the rim; one in a few of those places is left empty (a gap). */
    private static final double SPACING = 7.5, PRESENT = 0.78;
    /** A lump is this many blocks in radius, and more by chance; the lowest is this share of the highest. */
    private static final double LUMP = 2.0, LUMP_MORE = 2.2, LOWEST = 0.45;
    /** Its top is uneven by this much (blocks) either way, over a block or two. */
    private static final double UNEVEN = 0.45;
    /** A stray block lies on this share of the columns within STRAY blocks past the rim. */
    private static final double STRAYS = 0.045;
    private static final int STRAY = 6;

    private LairMounds() {
    }

    /** No heap lies farther than this from the lair's middle (blocks), round a crater of {@code radius}. */
    public static int reach(int radius) {
        return (int) Math.ceil(radius * 1.24 + 1 + 1.3 * (LUMP + LUMP_MORE)) + 1;
    }

    /**
     * How many blocks of earth lie on the column {@code (dx, dz)} from the lair's middle round a crater of
     * {@code radius} blocks, the highest lump about {@code high} blocks (0: none anywhere). The same for the same
     * seed. Where the crater itself is, is not this class's to know: nothing is heaped into it.
     */
    public static int height(long seed, int radius, double high, int dx, int dz) {
        if (radius < 1 || high <= 0) {
            return 0;
        }
        double d = Math.hypot(dx, dz);
        if (d > reach(radius) || d < radius * 0.7) {
            return 0;
        }
        int lumps = Math.max(3, (int) Math.round(2 * Math.PI * (radius + 2) / SPACING));
        double best = 0;
        for (int i = 0; i < lumps; i++) {
            if (unit(seed, i, 1, 0) >= PRESENT) {
                continue;
            }
            double angle = 2 * Math.PI * (i + 0.15 + 0.7 * unit(seed, i, 2, 0)) / lumps;
            double size = (LUMP + LUMP_MORE * unit(seed, i, 3, 0)) * Math.min(1, 0.55 + radius / 14.0);
            double out = radius * (1.02 + 0.22 * unit(seed, i, 4, 0)) + 1 + 0.3 * size;
            double q = (Math.pow(dx - Math.cos(angle) * out, 2) + Math.pow(dz - Math.sin(angle) * out, 2)) / (size * size);
            if (q < 1) {
                best = Math.max(best, high * (LOWEST + (1 - LOWEST) * unit(seed, i, 5, 0)) * (1 - q));
            }
        }
        if (best > 0.2) {
            best += UNEVEN * (2 * noise(seed, dx * 0.7, dz * 0.7) - 1);
            return (int) Math.max(0, Math.min(Math.ceil(high) + 1, Math.round(best)));
        }
        return d >= radius && d <= radius * 1.25 + STRAY && unit(seed, dx, 6, dz) < STRAYS ? 1 : 0;
    }

    /** A heap comes up out of the ground: its columns begin within this many ticks, each rising this long and more. */
    public static final int RISE_SPREAD = 40, RISE_LEAST = 30, RISE_MORE = 26;

    /**
     * Ticks after a heap is begun that its column {@code (dx, dz)} begins to rise: a slow swell over the rim, each
     * column a little out of step with its neighbours, never one even lift.
     */
    public static int riseDelay(long seed, int dx, int dz) {
        return (int) Math.round(RISE_SPREAD * (0.65 * noise(seed ^ 0x5EEDL, dx * 0.3, dz * 0.3)
                + 0.35 * unit(seed, dx, 8, dz)));
    }

    /** How many ticks the column {@code (dx, dz)} takes to rise (all of its blocks together, as the ground swells). */
    public static int riseTicks(long seed, int dx, int dz) {
        return RISE_LEAST + (int) (RISE_MORE * unit(seed, dx, 9, dz));
    }

    private static double noise(long seed, double x, double z) {
        int x0 = (int) Math.floor(x), z0 = (int) Math.floor(z);
        double u = x - x0, v = z - z0;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        return (1 - u) * (1 - v) * unit(seed, x0, 7, z0) + u * (1 - v) * unit(seed, x0 + 1, 7, z0)
                + (1 - u) * v * unit(seed, x0, 7, z0 + 1) + u * v * unit(seed, x0 + 1, 7, z0 + 1);
    }

    private static double unit(long seed, int x, int salt, int z) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0x165667B19E3779F9L ^ salt * 0xD6E8FEB86659FD93L
                ^ seed * 0xA0761D6478BD642FL;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return ((h ^ (h >>> 31)) >>> 11) * 0x1.0p-53;
    }
}
