package tremor.core.shape;

import tremor.core.math.SeedMix;
import tremor.core.noise.PerlinNoise;

/**
 * The ground round a sleeping hill of the wasteland's run, out to the reach of its strike
 * ({@link WaveHills#strikeReach}), seeping with the creature's oil (the owner, 2026-11-27, who could not tell how far
 * to run round them: «вокруг спящего холма в пределах его удара земля другая, потрескавшаяся или в мазуте, с рваным
 * краем. Видно, куда не соваться»); and the same, small, on the spot a woken one strikes as it strikes. On the world's
 * pixel grid, as the hollow's flesh is smeared on its rock ({@link WallSmear}) and the belly's oil spreads
 * ({@link SwallowStain}): the oil all but whole by the hill, the soaked ground's two tones mottling it further out, holes
 * of bare ground in it, and a rim of the darker tone along its ragged edge, which lies past the reach by up to
 * {@link #EDGE} and never inside it (whoever stands off it is out of reach) and wanders with a slow noise, never a
 * circle. Each texel comes at its own share of the spreading, out from the middle, so the stain seeps out pixel by pixel
 * and draws back the way it came. Plain Java, the same for the same place and seed: drawing it is the caller's.
 */
public final class HillReach {
    /** A texel's tone: bare, the oil, the soaked ground, the soaked ground drying (paler). */
    public static final byte NONE = -1, OIL = 0, SOAKED = 1, DRY = 2;
    /**
     * The edge lies past the reach by this much at the most (blocks), by a slow noise in lobes some seven blocks apart
     * along it and each texel's chance: within 0.7 the rings stood as round discs seen from above.
     */
    public static final double EDGE = 1.2;
    /** The rim of the darker tone inside the edge (blocks), give or take a third by each texel. */
    static final double RIM = 0.3;
    /** The axes of its noise, turned off the world's grid, on which the faces lie (as {@link WallSmear}'s). */
    private static final double[] TURN = {0.6161, -0.3188, 0.7202, 0.6733, 0.6877, -0.2715, -0.4088, 0.6522, 0.6384};

    private HillReach() {
    }

    /**
     * The stain on face {@code side} (a Direction's ordinal) of block (x, y, z), round (cx, cz) out to {@code reach}:
     * for each texel ({@code v * 16 + u}, u along {@link SwallowBlots#AXIS_U}, v along {@link SwallowBlots#AXIS_V},
     * from the face's corner {@link SwallowBlots#ORIGIN}) its tone into {@code tone} ({@link #NONE} where bare) and the
     * share of the spreading it comes at into {@code at} (above 0, at most 1; past 1 where bare); whether any texel of
     * it is stained.
     */
    public static boolean face(int x, int y, int z, int side, double cx, double cz, double reach, long seed, byte[] tone,
                               float[] at) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        double off = Math.floorMod(seed, 4096) * 0.0613;
        double[] p = new double[3];
        boolean any = false;
        for (int c = 0; c < 256; c++) {
            double u = (c & 15) + 0.5, v = (c >> 4) + 0.5;
            p[0] = x + o[0] + (a[0] * u + b[0] * v) / 16;
            p[1] = y + o[1] + (a[1] * u + b[1] * v) / 16;
            p[2] = z + o[2] + (a[2] * u + b[2] * v) / 16;
            long tx = (long) Math.floor(p[0] * 16), ty = (long) Math.floor(p[1] * 16), tz = (long) Math.floor(p[2] * 16);
            double far = Math.hypot(p[0] - cx, p[2] - cz);
            // The edge: past the reach by a slow noise over a few blocks and a little by the texel's own chance.
            double edge = reach + EDGE * Math.max(0, Math.min(1, 0.5 + 2 * noise(p, 3.5, 1, off)
                    + 0.2 * (unit(seed, tx, ty, tz) - 0.5)));
            at[c] = 2;
            tone[c] = NONE;
            if (far >= edge) {
                continue;
            }
            double rel = far / reach;
            // Densest by the hill, thinning out (never to nothing: the edge must read), in blots, a grain, holes.
            double d = 1.5 - 0.8 * rel + 0.55 * noise(p, 0.9, 2, off) + 0.25 * noise(p, 0.25, 3, off)
                    + 0.1 * (unit(seed ^ 0x51ED, tx, ty, tz) - 0.5);
            if (edge - far < RIM * (0.7 + 0.6 * unit(seed ^ 0x2B1E, tx, ty, tz))) {
                d = Math.max(d, 0.75); // the rim, unbroken: the line must read
            } else if (rel > 0.3 && noise(p, 0.3, 4, off) < -0.36) {
                d = -1; // a hole of bare ground
            }
            if (d <= 0.25) {
                continue;
            }
            tone[c] = d > 1 ? OIL : d > 0.6 ? SOAKED : DRY;
            at[c] = (float) Math.max(0.01, Math.min(1, 0.03 + 0.9 * far / edge + 0.05 * noise(p, 0.6, 5, off)
                    + 0.02 * unit(seed ^ 0x7A11, tx, ty, tz)));
            any = true;
        }
        return any;
    }

    /**
     * The texels of {@code which} tone a kept face ({@link #face}) has stained at {@code share} of the spreading, into
     * {@code rows} (16 from {@code from}, bit u of row v set where stained); how many.
     */
    public static int rows(byte[] tone, float[] at, double share, byte which, int[] rows, int from) {
        int count = 0;
        for (int v = 0; v < 16; v++) {
            int bits = 0;
            for (int u = 0; u < 16; u++) {
                int c = v * 16 + u;
                if (tone[c] == which && at[c] <= share) {
                    bits |= 1 << u;
                }
            }
            rows[from + v] = bits;
            count += Integer.bitCount(bits);
        }
        return count;
    }

    /** Gradient noise, -1 to 1 (mostly within a fifth of it), at {@code p} in features about {@code size} blocks across. */
    private static double noise(double[] p, double size, int salt, double off) {
        double x = p[0] / size, y = p[1] / size, z = p[2] / size;
        return PerlinNoise.noise(TURN[0] * x + TURN[1] * y + TURN[2] * z + salt * 31.7 + off,
                TURN[3] * x + TURN[4] * y + TURN[5] * z + salt * 17.3 + off, TURN[6] * x + TURN[7] * y + TURN[8] * z + salt * 9.1);
    }

    /** A number 0..1 of its own for the texel (x, y, z) of the world's grid under {@code seed}. */
    private static double unit(long seed, long x, long y, long z) {
        return (SeedMix.of(seed, x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L) >>> 11) * 0x1.0p-53;
    }
}
