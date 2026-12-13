package tremor.core.shape;

/**
 * The edge of a grown tremor's swallow on the ground (the owner, 2026-12-07: «нужно как-то визуально чтоб радиус
 * поглощения был читаемый»): a ragged band of its oil on the world's pixel grid just inside the edge of the mud, so that
 * a player in it sees where the edge is and which way out is shortest. Both rims of the band waver along the ring by a
 * slow noise and fray texel by texel. It runs round the ring from one place both ways, texel by texel, and draws back
 * the way it came (the texels that came last going first). Plain Java; every number provisional.
 */
public final class SwallowRing {
    /**
     * The band's outer rim lies this far inside the edge (blocks), pushed out or in by a slow noise along the ring (over
     * this many texels) up to half this much either way; the band is this wide and up to this much wider by another
     * slow noise, so it never breaks; each rim is frayed by each texel's own chance up to this much.
     */
    static final double OUTER = 0.15, WAVER = 0.8, WAVER_SCALE = 0.05, WIDTH = 0.6, WIDTH_MORE = 0.6, GRAIN = 0.25;
    /** It runs all round in this long (s) from where it starts, both ways; each texel up to this much later by chance. */
    static final double SWEEP = 0.8, JITTER = 0.1;
    /** The latest a texel comes (s): the drawing back has the whole span. */
    public static final double LAST = SWEEP + JITTER;
    /** The band reaches no farther out than the edge plus this, nor farther in than the edge less this (blocks). */
    public static final double OUT_MOST = -OUTER + WAVER / 2, IN_MOST = OUTER + WAVER / 2 + WIDTH + WIDTH_MORE;

    private SwallowRing() {
    }

    /**
     * The time (s) the texel {@code (tx, tz)} of the grid goes black in the ring round {@code (cx, cz)} (blocks), the
     * edge of the mud {@code edge} blocks out; infinity if it is not in the band.
     */
    public static double time(int tx, int tz, double cx, double cz, double edge) {
        double x = (tx + 0.5) / 16, z = (tz + 0.5) / 16, d = Math.hypot(x - cx, z - cz);
        double rim = edge - OUTER + WAVER * (SwallowStain.noise(tx * WAVER_SCALE, 0, tz * WAVER_SCALE, 41) - 0.5);
        double out = rim - GRAIN * SwallowStain.unit(tx, 0, tz, 42);
        double in = rim - WIDTH - WIDTH_MORE * SwallowStain.noise(tx * WAVER_SCALE, 0, tz * WAVER_SCALE, 43)
                + GRAIN * SwallowStain.unit(tx, 0, tz, 44);
        if (d > out || d < in) {
            return Double.POSITIVE_INFINITY;
        }
        double start = 2 * Math.PI * SwallowStain.unit((int) Math.round(cx * 16), 0, (int) Math.round(cz * 16), 45);
        double angle = Math.abs(Math.IEEEremainder(Math.atan2(z - cz, x - cx) - start, 2 * Math.PI)); // 0..pi
        return SWEEP * angle / Math.PI + JITTER * SwallowStain.unit(tx, 0, tz, 46);
    }

    /** Whether a texel of time {@code time} is black {@code seconds} in, {@code share} of the band left (1 while it holds). */
    public static boolean inked(double time, double seconds, double share) {
        return seconds >= time && time <= LAST * share;
    }
}
