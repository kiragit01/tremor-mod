package tremor.core.lair;

import java.util.ArrayList;
import java.util.List;

import tremor.core.math.SeedMix;

/**
 * Splashes of the creature's oil on the ground round a living lair, drawn out toward it (the owner, 2026-12-04: «более
 * хаотично каплями... прям сгустком размазаных капель, будто брызнули, не одной большой конкретно... свободно под любым
 * углом пусть могут спавниться в сторону логова. живые не надо»): where they lie, by a formula from the lair's place and
 * nothing saved, the same for everyone; and the texels of each, on the world's pixel grid (16 a block). Pure numbers;
 * the client draws them ({@code tremor.client.lair.OilSplashes}), the server keeps the spots broken clean
 * ({@code tremor.lair.OilSplashes}).
 */
public final class OilSplash {
    /** One splash at most in a cell of this many blocks, within {@link #REACH} blocks (across) of the heart. */
    public static final int CELL = 24, REACH = 300;
    /** A spot cleaned (its block broken) hides the drops of its column on a floor this many blocks under it, or at it. */
    public static final int CLEAN_DEPTH = 3;

    /** A splash: its start (blocks), the angle it is drawn out at (radians, x toward z: toward the heart), its seed. */
    public record Mark(double x, double z, double angle, long id) {
    }

    private OilSplash() {
    }

    /** 0..1 of {@code id}'s {@code k}th draw. */
    public static double unit(long id, long k) {
        return (SeedMix.of(id, k) >>> 11) * 0x1.0p-53;
    }

    /**
     * The splash of cell {@code cx, cz} round a heart at {@code hx, hz} (a lair seeded {@code seed}), or null: most
     * cells near the heart, about half at the reach's edge; drawn out along the true way to the heart, at any angle.
     */
    public static Mark mark(long seed, int cx, int cz, double hx, double hz) {
        long id = SeedMix.of(SeedMix.of(seed, cx), cz);
        double x = (cx + unit(id, 1)) * CELL, z = (cz + unit(id, 2)) * CELL, toHeart = Math.hypot(hx - x, hz - z);
        if (toHeart > REACH || toHeart < 4 || unit(id, 3) > 0.5 + 0.9 * (1 - toHeart / REACH)) {
            return null;
        }
        return new Mark(x, z, Math.atan2(hz - z, hx - x) + (unit(id, 4) - 0.5) * 0.16, id);
    }

    /** The splashes round a heart whose start lies within {@code x0..x1, z0..z1} (blocks). */
    public static List<Mark> marks(long seed, double hx, double hz, double x0, double z0, double x1, double z1) {
        List<Mark> found = new ArrayList<>();
        for (int cx = (int) Math.floor(x0 / CELL); cx <= (int) Math.floor(x1 / CELL); cx++) {
            for (int cz = (int) Math.floor(z0 / CELL); cz <= (int) Math.floor(z1 / CELL); cz++) {
                Mark m = mark(seed, cx, cz, hx, hz);
                if (m != null && m.x >= x0 && m.x <= x1 && m.z >= z0 && m.z <= z1) {
                    found.add(m);
                }
            }
        }
        return found;
    }

    /** How far a splash's texels reach from its start at most (blocks), for looking up which may cover a block. */
    public static final double SPAN = 4;

    /**
     * The splash's texels (world texel x, z packed as {@code x << 32 | z}), row by row (x), each along z: a clot of
     * smeared drops of many sizes at its start, thinner and smaller ones flung on toward the heart, none much bigger
     * than the rest; each drop stretched along the way it flew, each texel in or out by its own jitter (ragged).
     * Some 2.5 to 3.5 blocks long and one to one and a half across.
     */
    public static long[] texels(Mark m) {
        long id = m.id;
        double fx = Math.cos(m.angle), fz = Math.sin(m.angle);
        int count = 18 + (int) (unit(id, 10) * 14);
        double length = 36 + 16 * unit(id, 11), width = 8 + 3 * unit(id, 12);
        double[][] drops = new double[count][4]; // along, side, radius, stretch (texels)
        for (int i = 0; i < count; i++) {
            boolean clot = i < count * 2 / 5;
            double along = clot ? length * 0.35 * unit(id, 100 + i) : length * Math.pow(unit(id, 100 + i), 0.8);
            double t = along / length;
            double side = (unit(id, 200 + i) + unit(id, 300 + i) - 1) * width * (clot ? 0.7 : 1 - 0.55 * t);
            double r = (clot ? 1.4 + 1.4 * unit(id, 400 + i) : 0.7 + 1.6 * unit(id, 400 + i)) * (1 - 0.35 * t);
            drops[i] = new double[]{along, side, r, 1.2 + (0.6 + 1.2 * t) * unit(id, 500 + i)};
        }
        double reach = length + width + 4;
        int ox = (int) Math.floor(m.x * 16), oz = (int) Math.floor(m.z * 16), span = (int) Math.ceil(reach);
        long[] in = new long[64];
        int n = 0;
        for (int i = -span; i <= span; i++) {
            for (int j = -span; j <= span; j++) {
                int tx = ox + i, tz = oz + j;
                double px = tx + 0.5 - m.x * 16, pz = tz + 0.5 - m.z * 16;
                double along = px * fx + pz * fz, side = -px * fz + pz * fx;
                if (along < -6 || along > length + 6 || Math.abs(side) > width + 4) {
                    continue;
                }
                double jitter = (unit(SeedMix.of(tx, tz), id) - 0.5) * 0.8;
                for (double[] d : drops) {
                    double da = (along - d[0]) / d[3], ds = side - d[1], rr = d[2] + jitter;
                    if (rr > 0.4 && da * da + ds * ds < rr * rr) {
                        if (n == in.length) {
                            in = java.util.Arrays.copyOf(in, n * 2);
                        }
                        in[n++] = (long) tx << 32 | (tz & 0xFFFFFFFFL);
                        break;
                    }
                }
            }
        }
        return java.util.Arrays.copyOf(in, n);
    }

    /** Whether any of {@code texels} lies on block column {@code bx, bz}. */
    public static boolean covers(long[] texels, int bx, int bz) {
        for (long t : texels) {
            if (Math.floorDiv((int) (t >> 32), 16) == bx && Math.floorDiv((int) t, 16) == bz) {
                return true;
            }
        }
        return false;
    }

    /** Whether drops on a floor at {@code ground} are gone: a spot of their column cleaned at it or a few blocks over it. */
    public static boolean cleaned(int ground, int[] cleanedYs) {
        for (int y : cleanedYs) {
            if (y >= ground && y <= ground + CLEAN_DEPTH) {
                return true;
            }
        }
        return false;
    }
}
