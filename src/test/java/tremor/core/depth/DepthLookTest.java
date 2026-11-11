package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthLookTest {
    @Test
    void scarsAreAFewPercentOfTheSkinInRaggedClumps() {
        int cells = 0, scars = 0, nextToScar = 0, crying = 0;
        for (int i = 100; i < 400; i++) {
            for (int a = 0; a < 360; a++) {
                double theta = Math.toRadians(a);
                int j = (int) Math.floor(140 * Math.sin(theta)), k = (int) Math.floor(140 * Math.cos(theta));
                cells++;
                int s = DepthLook.scar(i, j, k);
                if (s >= 0) {
                    scars++;
                    crying += s == 4 ? 1 : 0;
                    if (DepthLook.scar(i + 1, j, k) >= 0) {
                        nextToScar++;
                    }
                }
            }
        }
        double share = (double) scars / cells;
        assertTrue(share > 0.01 && share < 0.07, "scar share " + share);
        assertTrue(nextToScar > scars / 2, "clumped: " + nextToScar + " of " + scars);
        assertTrue(crying > 0 && crying < scars * 0.15, "crying obsidian sparingly: " + crying + " of " + scars);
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
}
