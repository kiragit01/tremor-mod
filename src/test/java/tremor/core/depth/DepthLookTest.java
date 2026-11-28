package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthLookTest {
    @Test
    void aCellsNormalSurvivesItsPacking() {
        double[] n = new double[3];
        for (int[] c : new int[][]{{150, 0, -142}, {30, 60, -90}, {300, 100, 90}, {5, 0, -20}}) {
            double[] g = DepthBody.normal(c[0] + 0.5, c[1] + 0.5, c[2] + 0.5);
            double l = Math.sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]);
            DepthBody.normal(DepthBody.packNormal(g), n);
            for (int a = 0; a < 3; a++) {
                assertEquals(g[a] / l, n[a], 2e-3, "component " + a + " at " + java.util.Arrays.toString(c));
            }
        }
    }

    @Test
    void theFunnelSteepensToADeepThroatWithALip() {
        assertEquals(0, DepthLook.funnelDepth(3, 0, 1.5), 1e-9);
        assertEquals(DepthLook.FUNNEL_DEEP, DepthLook.funnelDepth(1, 1, 1.5), 1e-9);
        double last = DepthLook.FUNNEL_DEEP;
        for (double r = 1.6; r < DepthLook.FUNNEL_R; r += 0.25) {
            double d = DepthLook.funnelDepth(r, 1, 1.5);
            assertTrue(d <= last && d >= 0, "the bowl only rises toward the rim at " + r);
            last = d;
        }
        assertTrue(DepthLook.funnelDepth(DepthLook.FUNNEL_R + 1.2, 1, 1.5) < 0, "a lip round the rim");
        assertEquals(0, DepthLook.funnelDepth(DepthLook.FUNNEL_R + 5, 1, 1.5), 1e-9);
    }

    @Test
    void theSkinBreathesAboutHalfABlockAndSmoothly() {
        double most = 0, step = 0;
        for (double u = 100; u < 200; u += 0.5) {
            double b = DepthLook.breath(u, 30, 4.2);
            most = Math.max(most, Math.abs(b));
            step = Math.max(step, Math.abs(b - DepthLook.breath(u + 1, 30, 4.2)));
        }
        assertTrue(most > 0.15 && most < 0.45, "swell " + most);
        assertTrue(step < 0.15, "neighbours differ by little: " + step);
    }

    @Test
    void theBreathNeverGoesPastItsMost() {
        // The renderer leaves out a cell of the hide out of view by how far its blocks can move: the breath's part.
        for (int n = 0; n < 50_000; n++) {
            double b = DepthLook.breath(n * 0.37, n * 0.61 - 400, n * 0.013);
            assertTrue(Math.abs(b) <= DepthLook.BREATH_MOST, "breath " + b);
        }
    }

    @Test
    void theOilsStainRunsInThinVeinsAndGoesBlackPatchByPatchInDabs() {
        int veins = 0, cells = 0;
        double least = 9, most = 0;
        for (int x = 0; x < 40; x++) {
            for (int z = 0; z < 40; z++) {
                cells++;
                veins += DepthLook.vein(x, 0, z, 7) ? 1 : 0;
                double d = DepthLook.stainDelay(x, 0, z, 7);
                least = Math.min(least, d);
                most = Math.max(most, d);
                double lead = DepthLook.veinLead(x, 0, z, 7);
                assertTrue(lead >= 2 && lead <= 5);
            }
        }
        assertTrue(veins > cells / 30 && veins < cells / 4, "veins " + veins + " of " + cells);
        assertTrue(least < 0.5 && most > 1.5, "patches and islands: " + least + ".." + most);
        // By its turn every texel of every face of a block is under its blots, so the black block put in its place pops
        // nothing; before, part of it is still rock.
        java.util.Random random = new java.util.Random(3);
        for (int block = 0; block < 200; block++) {
            int x = random.nextInt(200) - 100, y = random.nextInt(100), z = random.nextInt(200) - 100;
            double hx = x + random.nextGaussian() * 4, hy = y + random.nextGaussian() * 4, hz = z + random.nextGaussian() * 4;
            java.util.List<DepthLook.Blot> blots = new java.util.ArrayList<>(), half = new java.util.ArrayList<>();
            DepthLook.blots(x, y, z, 1, hx, hy, hz, blots);
            DepthLook.blots(x, y, z, 0.35, hx, hy, hz, half);
            int bare = 0;
            for (int f = 0; f < 6; f++) {
                for (int u = 0; u < 16; u++) {
                    for (int v = 0; v < 16; v++) {
                        double a = (u + 0.5) / 16, b = (v + 0.5) / 16, side = f % 2;
                        double[] q = f < 2 ? new double[]{x + side, y + a, z + b} : f < 4 ? new double[]{x + a, y + side, z + b}
                                : new double[]{x + a, y + b, z + side};
                        double rag = DepthLook.rag((int) Math.floor(q[0] * 16), (int) Math.floor(q[1] * 16), (int) Math.floor(q[2] * 16));
                        assertTrue(blots.stream().anyMatch(o -> o.covers(q[0], q[1], q[2], rag)), "bare at its turn: block " + block);
                        bare += half.stream().anyMatch(o -> o.covers(q[0], q[1], q[2], rag)) ? 0 : 1;
                    }
                }
            }
            assertTrue(bare > 0, "a third of the way, some of block " + block + " is still rock");
        }
    }

    @Test
    void theVoidsEdgeIsRaggedAndShifts() {
        double low = 9, high = 0, moved = 0;
        for (int a = 0; a < 360; a += 5) {
            double e = DepthLook.voidEdge(Math.toRadians(a), 0);
            low = Math.min(low, e);
            high = Math.max(high, e);
            moved = Math.max(moved, Math.abs(DepthLook.voidEdge(Math.toRadians(a), 20) - e));
        }
        assertTrue(high - low > 0.1 && low > 0.6 && high < 1.3, "edge " + low + ".." + high);
        assertTrue(moved > 0.05, "it shifts: " + moved);
    }
}
