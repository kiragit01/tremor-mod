package tremor.core.shape;

/**
 * The pixel sleuth's bump (the user, 2026-11-12: the mini blocks push out and sink back in exactly as the tremor's
 * block copies do, only small): a smooth small bump at the sleuth, like {@link BumpShape} scaled down, travelling over
 * a fixed grid of mini columns on the floor, each column a whole number of texels across ({@code unit}), never sliding.
 * A column's height, in units of its own width, follows the bump continuously, so every column eases up and down;
 * a little ragged by a wobble that belongs to the world's grid. Plain Java; every number provisional.
 */
public final class PixelMound {
    /** The bump's peak (units) and lengths (units: ahead, behind, to the side). */
    static final double PEAK = 1.6, FRONT = 1.0, BACK = 1.45, SIDE = 0.95;
    /** Columns farther than this from the middle (units) are always down. */
    public static final double REACH = 4.5;
    /** How much a column of the world's grid is higher or lower than the smooth bump, as a share of it. */
    static final double WOBBLE = 0.22;

    private PixelMound() {
    }

    /**
     * The height in units of the column {@code dx, dz} units from the bump's middle (column centre minus middle), the
     * sleuth heading {@code heading} (radians), {@code cell} a hash of the column's place on the world's grid,
     * {@code scale} 0..1 how far it has grown (or sunk).
     */
    public static double height(double dx, double dz, double heading, long cell, double scale) {
        if (dx * dx + dz * dz > REACH * REACH || scale <= 0) {
            return 0;
        }
        double c = Math.cos(heading), s = Math.sin(heading);
        double a = dx * c + dz * s, b = -dx * s + dz * c;
        double along = a >= 0 ? FRONT : BACK;
        double h = PEAK * Math.exp(-(a * a / (along * along) + b * b / (SIDE * SIDE)));
        return h * scale * (1 + (unit(cell, 3) * 2 - 1) * WOBBLE);
    }

    /** A hash of the column {@code cx, cz} of the world's grid. */
    public static long cell(long cx, long cz) {
        return mix(cx * 0x9E3779B97F4A7C15L ^ cz * 0xC2B2AE3D27D4EB4FL);
    }

    /** A number in 0..1 from {@code seed} and {@code salt}. */
    static double unit(long seed, int salt) {
        return (mix(seed + salt * 0x632BE59BD9B4E019L) >>> 11) / (double) (1L << 53);
    }

    private static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }
}
