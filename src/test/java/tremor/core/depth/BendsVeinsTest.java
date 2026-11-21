package tremor.core.depth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BendsVeinsTest {
    private static final int W = BendsVeins.W, H = BendsVeins.H;

    @Test
    void growsInFromTheEdgesTexelByTexelAndKeepsTheMiddleClear() {
        BendsVeins veins = new BendsVeins(7);
        int middle = H / 2 * W + W / 2;
        assertEquals(0, veins.argb(0, 0) >>> 24, "well: nothing");
        assertTrue((veins.argb(0, 1) >>> 24) > 60, "whole: the corner is red");
        assertEquals(0, veins.argb(middle, 1) >>> 24, "the middle stays clear");
        int most = (int) Math.ceil(255 * 0.01 / BendsVeins.BAND * (BendsVeins.EDGE_ALPHA + BendsVeins.VEIN_ALPHA)) + 1;
        int reachIn = 0;
        for (int i = 0; i < W * H; i++) {
            int last = 0;
            for (int k = 0; k <= 100; k++) {
                int a = veins.argb(i, k / 100.0) >>> 24;
                assertTrue(a >= last, "only grows as the sickness rises");
                assertTrue(a - last <= most, "never comes in at once");
                last = a;
            }
            double ex = (i % W + 0.5) / W * 2 - 1, ey = (i / W + 0.5) / H * 2 - 1;
            if (last > 0 && Math.hypot(ex, ey) < 0.72) { // well inside the red edge: only veins
                reachIn++;
            }
        }
        assertTrue(reachIn >= 10, "veins reach in past the red edge: " + reachIn);
    }
}
