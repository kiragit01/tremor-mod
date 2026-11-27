package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The stain of a sleeping hill's reach, on paper: the top faces of a flat plain round a hill at (0.5, 0.5). */
class HillReachTest {
    private static final double CX = 0.5, CZ = 0.5;
    private static final int UP = 1;

    /** For every stained texel of the plain round the hill out to {@code reach}: {x, z, tone, at}, by a callback. */
    private interface Texel {
        void at(double x, double z, byte tone, float at);
    }

    private static void each(double reach, long seed, Texel out) {
        byte[] tone = new byte[256];
        float[] at = new float[256];
        int r = (int) Math.ceil(reach + HillReach.EDGE) + 1;
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                if (!HillReach.face(x, 63, z, UP, CX, CZ, reach, seed, tone, at)) {
                    continue;
                }
                for (int c = 0; c < 256; c++) {
                    if (tone[c] != HillReach.NONE) {
                        // The top face: u along z, v along x (SwallowBlots).
                        out.at(x + ((c >> 4) + 0.5) / 16, z + ((c & 15) + 0.5) / 16, tone[c], at[c]);
                    }
                }
            }
        }
    }

    /**
     * Its edge lies past the reach, never inside it, and never more than {@link HillReach#EDGE} past: along every one
     * of 90 ways out the last stained texel stands within those, ragged (not the same everywhere).
     */
    @Test
    void theEdgeIsTheReachRaggedAndNeverInside() {
        for (double reach : new double[]{2.0, 9.9, 10.6}) {
            for (long seed = 1; seed <= 4; seed++) {
                double[] last = new double[90];
                each(reach, seed, (x, z, tone, at) -> {
                    double far = Math.hypot(x - CX, z - CZ);
                    assertTrue(far < reach + HillReach.EDGE, "stained " + far + " out, past its edge, reach " + reach);
                    int way = (int) Math.floor((Math.atan2(z - CZ, x - CX) + Math.PI) / (2 * Math.PI) * 90) % 90;
                    last[way] = Math.max(last[way], far);
                });
                double least = Double.MAX_VALUE, most = 0;
                for (double far : last) {
                    assertTrue(far >= reach - 0.1, "the edge drawn in to " + far + " of " + reach);
                    least = Math.min(least, far);
                    most = Math.max(most, far);
                }
                assertTrue(most - least > 0.2, "a neat circle at " + reach + ": " + least + " to " + most);
            }
        }
    }

    /**
     * Densest by the hill (almost all of it, mostly the oil), still most of the ground by the edge (the paler tones),
     * with holes; each texel coming at its share of the spreading, later the farther out.
     */
    @Test
    void densestByTheHillThinningToAClearEdgeAndSpreadingOut() {
        double reach = 10;
        int[] near = new int[2], edge = new int[2], oil = new int[1];
        double[] early = new double[2], late = new double[2];
        each(reach, 7, (x, z, tone, at) -> {
            double far = Math.hypot(x - CX, z - CZ) / reach;
            assertTrue(at > 0 && at <= 1, "at " + at);
            if (far < 0.45) {
                near[0]++;
                oil[0] += tone == HillReach.OIL ? 1 : 0;
                early[0] += at;
                early[1]++;
            } else if (far > 0.85 && far < 1) {
                edge[0]++;
                late[0] += at;
                late[1]++;
            }
        });
        // The ground's own texels in those bands, for the shares.
        double nearAll = Math.PI * 0.45 * 0.45 * reach * reach * 256, edgeAll = Math.PI * (1 - 0.85 * 0.85) * reach * reach * 256;
        assertTrue(near[0] > 0.9 * nearAll, "by the hill " + near[0] / nearAll);
        assertTrue(oil[0] > 0.8 * near[0], "oil by the hill " + oil[0] / (double) near[0]);
        assertTrue(edge[0] > 0.6 * edgeAll && edge[0] < 0.99 * edgeAll, "by the edge " + edge[0] / edgeAll);
        assertTrue(late[0] / late[1] > early[0] / early[1] + 0.4, "spreading out: " + early[0] / early[1] + " then "
                + late[0] / late[1]);
    }

    /** The rows a share of the spreading leaves: none at nothing, all of its stain at the whole. */
    @Test
    void rowsGrowWithTheShare() {
        byte[] tone = new byte[256];
        float[] at = new float[256];
        int[] rows = new int[16];
        assertTrue(HillReach.face(5, 63, 2, UP, CX, CZ, 10, 3, tone, at));
        int all = 0, before = -1;
        for (int c = 0; c < 256; c++) {
            all += tone[c] != HillReach.NONE ? 1 : 0;
        }
        for (double share = 0; share <= 1; share += 0.125) {
            int n = 0;
            for (byte t = 0; t < 3; t++) {
                n += HillReach.rows(tone, at, share, t, rows, 0);
            }
            assertTrue(n >= before, "fewer at " + share);
            before = n;
            if (share == 0) {
                assertTrue(n == 0, "at nothing " + n);
            }
        }
        assertTrue(before == all, "at the whole " + before + " of " + all);
    }
}
