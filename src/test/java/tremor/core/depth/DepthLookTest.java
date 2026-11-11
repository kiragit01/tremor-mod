package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthLookTest {
    @Test
    void scarsAreAFewPercentOfTheSkinInRaggedClumps() {
        int cells = 0, scars = 0, nextToScar = 0;
        for (int i = 100; i < 400; i++) {
            for (int a = 0; a < 360; a++) {
                double theta = Math.toRadians(a);
                int j = (int) Math.floor(140 * Math.sin(theta)), k = (int) Math.floor(140 * Math.cos(theta));
                cells++;
                int s = DepthLook.scar(i, j, k, 5);
                if (s >= 0) {
                    scars++;
                    if (DepthLook.scar(i + 1, j, k, 5) >= 0) {
                        nextToScar++;
                    }
                }
            }
        }
        double share = (double) scars / cells;
        assertTrue(share > 0.01 && share < 0.07, "scar share " + share);
        assertTrue(nextToScar > scars / 2, "clumped: " + nextToScar + " of " + scars);
    }

    @Test
    void theGlintRisesInTwoStepsWhereTheNormalTurnsToTheLanternAndNeverPastTop() {
        assertEquals(DepthLook.TOP, DepthLook.glint(1, 2, 3, 0, 0, -1, 0, 0, -1));
        double off = Math.toRadians(10);
        assertEquals(DepthLook.BASE, DepthLook.glint(1, 2, 3, 0, 0, -1, Math.sin(off), 0, -Math.cos(off)));
        double mid = Math.toRadians(5.5);
        assertEquals(DepthLook.MID, DepthLook.glint(1, 2, 3, 0, 0, -1, Math.sin(mid), 0, -Math.cos(mid)));
    }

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
    void theFunnelSteepensToADeepThroatWithALipAndFollowsTheFlank() {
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
        assertTrue(DepthLook.funnelDepth(1, 1, DepthLook.THROAT_TIGHT) < DepthLook.FUNNEL_DEEP, "the tight throat is narrower");
        assertEquals(0, DepthLook.funnelOpen(DepthMotion.OPEN_AT - 0.1), 1e-9);
        assertEquals(1, DepthLook.funnelOpen(DepthMotion.OPEN_AT + 0.2), 1e-9);
        assertEquals(0, DepthLook.funnelOpen(DepthMotion.LEAVE_AT + 1), 1e-9);
        double[] at = DepthLook.funnelTarget(150, 0, -200);
        assertEquals(150, at[0], 1e-9);
        assertEquals(Math.PI, Math.abs(at[1]), 1e-9);
        assertTrue(DepthLook.funnelTarget(10, 0, -200)[0] > DepthBody.HEAD, "kept off the head's rounding");
        assertEquals(DepthLook.DEEP_DEEP, DepthLook.funnelDepth(0.5, 1, DepthLook.DEEP_THROAT, DepthLook.DEEP_DEEP), 1e-9);
        assertTrue(DepthLook.funnelDepth(4, 1, DepthLook.DEEP_THROAT, DepthLook.DEEP_DEEP) < 6, "the deep one's bowl is shallow");
        // The lens: about 4 by 5, drawn in to a slit about one wide.
        double wide = 0, slit = 0;
        for (double[] c : DepthLook.lens(0)) {
            wide = Math.max(wide, Math.abs(c[0]) + 0.5);
        }
        for (double[] c : DepthLook.lens(1)) {
            slit = Math.max(slit, Math.abs(c[0]) + 0.5);
        }
        assertEquals(2, wide, 0.01);
        assertTrue(slit <= 0.6, "slit " + slit);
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
}
