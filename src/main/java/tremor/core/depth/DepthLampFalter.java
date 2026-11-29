package tremor.core.depth;

import tremor.core.math.SeedMix;

/**
 * The plain lamp faltering as the oil closes in behind the player in the tunnels: the owner could not tell when to
 * turn and shine the ultraviolet back. Its light flickers and dims, more the nearer the oil is, as if the creature drew
 * the light out of it, trying to go out and never quite going out. The server dims the beam's lights by it; the client
 * flickers the lamp's lens and plays its sputter by the same number, sent with the oil.
 */
public final class DepthLampFalter {
    /**
     * Blocks behind the player along the oil's way where the faltering begins, and where it is at its worst: only as
     * the oil closes in to take them, nearer than the breath behind it keeps (about 5.5 blocks on easy, 3.9 on normal,
     * 2.9 on hard), so it says "turn and shine now" (the owner, 2026-11-14: at 26 it flickered all the time; from 2.5).
     */
    public static final double FAR = 2.5, NEAR = 1.2;
    /** The most the light is ever dimmed by, a share of it: it never goes out. */
    public static final double MOST = 0.82;

    private DepthLampFalter() {
    }

    /** How strongly the lamp falters with the oil this far behind (blocks along its way; NaN before it sets off), 0..1. */
    public static double strength(double behind) {
        if (!(behind < FAR)) {
            return 0;
        }
        double s = Math.min(1, (FAR - behind) / (FAR - NEAR));
        return s * s * (3 - 2 * s);
    }

    /**
     * How much the light is dimmed this tick, 0..{@value #MOST}: a ragged sag wandering over a few ticks that deepens
     * with the strength, and sudden drops nearly to nothing, more often the nearer, each caught again a tick later.
     */
    public static double dim(double strength, long tick, long seed) {
        if (strength <= 0) {
            return 0;
        }
        long step = Math.floorDiv(tick, 4);
        double f = (tick - step * 4) / 4.0;
        double sag = unit(seed, step) * (1 - f) + unit(seed, step + 1) * f;
        boolean drop = unit(seed ^ 0xD80BL, tick) < 0.04 + 0.26 * strength;
        return Math.min(MOST, strength * (drop ? 0.95 : 0.22 + 0.36 * sag));
    }

    /** A light of level {@code full} dimmed by {@code dim}: never below 2, so it is never quite out. */
    public static int level(int full, double dim) {
        return Math.max(Math.min(full, 2), (int) Math.round(full * (1 - dim)));
    }

    private static double unit(long seed, long i) {
        return (SeedMix.of(seed, i) >>> 11) * 0x1.0p-53;
    }
}
