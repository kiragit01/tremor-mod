package tremor.core.math;

/**
 * One seed for each part of a run (a shelter, a stroke of the blow, a layer of a lair) out of the run's seed and the
 * part's index or salt. {@code java.util.Random} gives nearly the same first numbers for seeds a small step apart
 * ({@code seed ^ i * k}, {@code seed * 31 + tick}, {@code seed ^ 0x3A11}), so neighbouring parts came out alike; every
 * bit of the result here depends on every bit of both inputs.
 */
public final class SeedMix {
    private SeedMix() {
    }

    /** A seed for part {@code index} of the run seeded {@code seed}: the SplitMix64 finaliser over both. */
    public static long of(long seed, long index) {
        return fmix(fmix(seed) + 0x9E3779B97F4A7C15L * (index + 1));
    }

    private static long fmix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
}
