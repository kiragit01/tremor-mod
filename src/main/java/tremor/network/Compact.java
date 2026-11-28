package tremor.network;

/**
 * Compact numbers for the words to the clients, plain Java: a point told in {@value #STEPS}ths of a block from a block
 * near it, and zigzag, so that small numbers either side of 0 take a byte or two as varints (the sleuths' word, the
 * owner, 2026-11-28: they sent each player near too much).
 */
public final class Compact {
    /** Steps of a point a block: far finer than a texel (16 a block). */
    public static final int STEPS = 128;

    private Compact() {
    }

    /** {@code v} (blocks) in steps from block {@code from}. */
    public static int steps(double v, int from) {
        return (int) Math.round((v - from) * STEPS);
    }

    /** Back: the point {@code steps} from block {@code from}. */
    public static double point(int steps, int from) {
        return from + steps / (double) STEPS;
    }

    /** 0, -1, 1, -2, 2... as 0, 1, 2, 3, 4...: a small number either way stays small for a varint. */
    public static int zig(int v) {
        return v << 1 ^ v >> 31;
    }

    public static int unzig(int v) {
        return v >>> 1 ^ -(v & 1);
    }
}
