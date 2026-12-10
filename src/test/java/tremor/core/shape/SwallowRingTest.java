package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SwallowRingTest {
    private static final double CX = 4150.3, CZ = 4155.7, EDGE = 8.5;

    @Test
    void aRaggedBandJustInsideTheEdgeAllRoundOnceItHasRun() {
        double nearest = Double.MAX_VALUE, farthest = 0;
        int[] perDegree = new int[360];
        int r = (int) Math.ceil((EDGE + 1) * 16);
        int cx = (int) Math.floor(CX * 16), cz = (int) Math.floor(CZ * 16);
        for (int tx = cx - r; tx <= cx + r; tx++) {
            for (int tz = cz - r; tz <= cz + r; tz++) {
                double time = SwallowRing.time(tx, tz, CX, CZ, EDGE);
                if (Double.isInfinite(time)) {
                    continue;
                }
                double x = (tx + 0.5) / 16 - CX, z = (tz + 0.5) / 16 - CZ, d = Math.hypot(x, z);
                nearest = Math.min(nearest, d);
                farthest = Math.max(farthest, d);
                assertTrue(time >= 0 && time <= SwallowRing.LAST, "within its span: " + time);
                assertTrue(SwallowRing.inked(time, SwallowRing.LAST, 1), "all black once it has run round");
                assertTrue(!SwallowRing.inked(time, SwallowRing.LAST, 0), "none once drawn back");
                perDegree[(int) Math.floorMod(Math.round(Math.toDegrees(Math.atan2(z, x))), 360)]++;
            }
        }
        assertTrue(farthest <= EDGE + SwallowRing.OUT_MOST + 1e-9 && farthest > EDGE - 0.4, "out to the edge: " + farthest);
        assertTrue(nearest >= EDGE - SwallowRing.IN_MOST - 1e-9 && nearest < EDGE - 0.8, "in a block or so: " + nearest);
        for (int a = 0; a < 360; a++) {
            assertTrue(perDegree[a] > 0, "no gap round the ring at " + a + " degrees");
        }
    }

    @Test
    void itRunsRoundFromOnePlaceAndDrawsBackTheWayItCame() {
        int lit = 0, early = 0, late = 0, total = 0;
        int r = (int) Math.ceil((EDGE + 1) * 16);
        int cx = (int) Math.floor(CX * 16), cz = (int) Math.floor(CZ * 16);
        for (int tx = cx - r; tx <= cx + r; tx += 3) {
            for (int tz = cz - r; tz <= cz + r; tz += 3) {
                double time = SwallowRing.time(tx, tz, CX, CZ, EDGE);
                if (Double.isInfinite(time)) {
                    continue;
                }
                total++;
                lit += SwallowRing.inked(time, SwallowRing.LAST / 2, 1) ? 1 : 0;
                early += SwallowRing.inked(time, SwallowRing.LAST, 0.5) && time < SwallowRing.LAST / 2 ? 1 : 0;
                late += SwallowRing.inked(time, SwallowRing.LAST, 0.5) && time > SwallowRing.LAST / 2 ? 1 : 0;
            }
        }
        double half = lit / (double) total;
        assertTrue(half > 0.35 && half < 0.65, "half way round at half its time: " + half);
        assertEquals(0, late, "drawing back, the last to come go first");
        assertTrue(early > 0, "the first stay longest");
    }
}
