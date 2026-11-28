package tremor.core.depth;

import java.util.Random;

/**
 * What decompression sickness ({@link DepthBends}) shows over the view: the edges going red and thin veins branching in
 * from them. A picture of {@value #W} by {@value #H} texels stretched over the screen, as vanilla stretches its powder
 * snow and pumpkin pictures, so each texel is a hard pixel at the game's grain, each in a red of its own. Every texel
 * has its colour, how opaque it is once whole, and the sickness it comes in at: the edges' first, a vein texel by texel
 * from the edge inward, so the picture grows in from the edges as the sickness rises and draws back as it falls, each
 * texel over a share {@link #BAND} of the sickness, never at once. Red, to be seen in the Depth's dark (the owner,
 * 2026-11-21: the black edges were hardly seen there; slightly red, light veins, the vanilla way). Plain Java.
 */
public final class BendsVeins {
    public static final int W = 256, H = 144;
    /** The share of the sickness over which a texel comes in from nothing to whole. */
    static final double BAND = 0.1;
    /** The red edge begins at this elliptical distance from the middle (1 at each edge's middle), whole at the other. */
    private static final double EDGE_FROM = 0.68, EDGE_FULL = 1.3;
    /** How opaque the edge and the veins are at most. */
    static final double EDGE_ALPHA = 0.5, VEIN_ALPHA = 0.8;
    /** The sickness a vein's root comes in at, and how much more for each texel along it. */
    private static final double VEIN_FROM = 0.06, VEIN_STEP = 0.016;
    private static final int[] EDGE = {0x4F0808, 0x5C0B0B, 0x6B0E0E, 0x780F0F};
    private static final int[] VEIN = {0x7E1313, 0x8E1616, 0x9E1B1B, 0xAC2020};

    private final int[] edgeRgb = new int[W * H], veinRgb = new int[W * H];
    private final float[] edgeAlpha = new float[W * H], edgeFrom = new float[W * H];
    private final float[] veinAlpha = new float[W * H], veinFrom = new float[W * H];

    public BendsVeins(long seed) {
        Random random = new Random(seed);
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                double ex = (x + 0.5) / W * 2 - 1, ey = (y + 0.5) / H * 2 - 1;
                double edge = (Math.sqrt(ex * ex + ey * ey) - EDGE_FROM) / (EDGE_FULL - EDGE_FROM);
                // Stepped in four, each texel a little off its step: a ragged edge of hard pixels, not a smooth shade.
                double step = Math.floor(Math.min(1, edge + (random.nextDouble() - 0.5) * 0.16) * 4) / 4;
                int i = y * W + x;
                edgeRgb[i] = EDGE[random.nextInt(EDGE.length)];
                edgeAlpha[i] = (float) (Math.max(0, step) * EDGE_ALPHA);
                edgeFrom[i] = (float) (Math.max(0, 1 - edge) * 0.55 + random.nextDouble() * 0.05);
                veinFrom[i] = 2;
            }
        }
        // Roots along the four edges a ragged way apart, each vein growing inward.
        for (double along = random.nextDouble() * 12; along < 2 * (W + H); along += 10 + random.nextDouble() * 16) {
            double x, y;
            if (along < W) {
                x = along;
                y = 0.01;
            } else if (along < W + H) {
                x = W - 0.01;
                y = along - W;
            } else if (along < 2 * W + H) {
                x = 2 * W + H - along;
                y = H - 0.01;
            } else {
                x = 0.01;
                y = 2 * (W + H) - along;
            }
            double toward = Math.atan2(H / 2.0 - y, W / 2.0 - x);
            vein(random, x, y, toward + (random.nextDouble() - 0.5) * 0.9, toward, 0,
                    8 + 46 * random.nextDouble() * random.nextDouble());
        }
    }

    /**
     * A vein from {@code x, y}, {@code at} texels along from its root, heading about {@code toward}, wandering, to
     * {@code length} along; now and then a branch goes off it.
     */
    private void vein(Random random, double x, double y, double heading, double toward, double at, double length) {
        for (; at < length; at += 0.5) {
            mark((int) x, (int) y, at, length, random);
            if (at < 3) {
                // The root a texel thicker.
                mark((int) (x - Math.sin(heading)), (int) (y + Math.cos(heading)), at, length, random);
            }
            if (at > 3 && random.nextDouble() < 0.035) {
                double turn = (0.45 + 0.5 * random.nextDouble()) * (random.nextBoolean() ? 1 : -1);
                vein(random, x, y, heading + turn, toward, at, at + (length - at) * (0.35 + 0.4 * random.nextDouble()));
            }
            double off = Math.atan2(Math.sin(toward - heading), Math.cos(toward - heading));
            heading += random.nextGaussian() * 0.16 + 0.04 * off;
            x += 0.5 * Math.cos(heading);
            y += 0.5 * Math.sin(heading);
        }
    }

    private void mark(int x, int y, double at, double length, Random random) {
        if (x < 0 || y < 0 || x >= W || y >= H) {
            return;
        }
        int i = y * W + x;
        float from = (float) (VEIN_FROM + VEIN_STEP * at);
        if (from < veinFrom[i]) {
            veinFrom[i] = from;
            veinAlpha[i] = (float) (VEIN_ALPHA * (1 - 0.55 * at / length));
            veinRgb[i] = VEIN[random.nextInt(VEIN.length)];
        }
    }

    /** Texel {@code i} (row by row from the top left) as ARGB at sickness {@code sick} (0..1). */
    public int argb(int i, double sick) {
        double e = edgeAlpha[i] * ramp(sick - edgeFrom[i]), v = veinAlpha[i] * ramp(sick - veinFrom[i]);
        double a = v + e * (1 - v);
        if (a <= 0) {
            return 0;
        }
        double w = v / a;
        int rgb = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            double c = (veinRgb[i] >> shift & 0xFF) * w + (edgeRgb[i] >> shift & 0xFF) * (1 - w);
            rgb |= (int) Math.round(c) << shift;
        }
        return (int) Math.round(a * 255) << 24 | rgb;
    }

    private static double ramp(double over) {
        return Math.max(0, Math.min(1, over / BAND));
    }
}
