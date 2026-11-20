package tremor.client.hollow;

/** How the beat's light on the floor lights a texel ({@link HollowPulseFloor}). Plain Java, no game classes. */
final class PulseShade {
    private PulseShade() {
    }

    /**
     * The colour a texel takes at {@code t} along a band's tail (0 its front, 1 its end), by its own number {@code n}
     * (0..1) and the band's strength: 0 unlit, else 1 + the index into {@code HollowPulseFloor}'s colours (two to
     * each part, darkest first). A dense, bright head, a sparser middle, a sparse dark tail; a wall's foot a little
     * sparser than the floor.
     */
    static int shade(double t, double n, double strength, boolean wall) {
        return shade(t, n, strength, wall, odd(n));
    }

    /** As above, with the texel's {@link #odd} worked out ahead (it is fixed for the texel, and costly). */
    static int shade(double t, double n, double strength, boolean wall, boolean odd) {
        if (!(t >= 0 && t < 1)) {
            return 0;
        }
        if (n * strength < threshold(t, wall)) {
            return 0;
        }
        int pair = t < 0.15 ? 2 : t < 0.45 ? 1 : 0;
        return 1 + 2 * pair + (odd ? 1 : 0);
    }

    /**
     * What a texel's number times the band's strength must reach to light at {@code t} along the tail; it never
     * falls along the tail, so a texel short of it at some {@code t} is short of it farther on too.
     */
    static double threshold(double t, boolean wall) {
        double threshold = t < 0.15 ? 0.04 : t < 0.45 ? 0.3 + (t - 0.15) * 0.8 : 0.55 + (t - 0.45) * 0.8;
        return wall ? threshold + 0.1 : threshold;
    }

    /** Which of a pair of shades a texel with its own number {@code n} takes: the brighter if true. */
    static boolean odd(double n) {
        return n * 7 % 1 >= 0.5;
    }

    /** A texel's own number, 0..1, by its place on the world's texel grid and a salt. */
    static double hash(int x, int y, int z, int salt) {
        int h = x * 0x27d4eb2d ^ y * 0x165667b1 ^ z * 0x9e3779b1 ^ salt * 0x85ebca6b;
        h ^= h >>> 15;
        h *= 0x2c1b3c6d;
        h ^= h >>> 12;
        h *= 0x297a2d39;
        h ^= h >>> 15;
        return (h >>> 8) / (double) (1 << 24);
    }
}
