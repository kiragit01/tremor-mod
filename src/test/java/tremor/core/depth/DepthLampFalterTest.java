package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthLampFalterTest {
    @Test
    void itFaltersOnlyAsTheOilComesNearAndMoreTheNearer() {
        assertEquals(0, DepthLampFalter.strength(Double.NaN));
        assertEquals(0, DepthLampFalter.strength(DepthLampFalter.FAR));
        assertEquals(1, DepthLampFalter.strength(DepthLampFalter.NEAR));
        assertEquals(1, DepthLampFalter.strength(0));
        for (double b = 0; b < DepthLampFalter.FAR; b += 0.5) {
            assertTrue(DepthLampFalter.strength(b) >= DepthLampFalter.strength(b + 0.5), "at " + b);
        }
        for (long tick = 0; tick < 200; tick++) {
            assertEquals(0, DepthLampFalter.dim(0, tick, 7));
            assertEquals(15, DepthLampFalter.level(15, DepthLampFalter.dim(0, tick, 7)));
        }
    }

    @Test
    void itFlickersAndDimsButNeverGoesOut() {
        double nearSum = 0, halfSum = 0, least = 1, most = 0;
        int n = 2000;
        for (long tick = 0; tick < n; tick++) {
            double near = DepthLampFalter.dim(1, tick, 3);
            nearSum += near;
            halfSum += DepthLampFalter.dim(0.5, tick, 3);
            least = Math.min(least, near);
            most = Math.max(most, near);
            assertTrue(near <= DepthLampFalter.MOST, "dimmed by " + near);
            assertTrue(DepthLampFalter.level(15, near) >= 2 && DepthLampFalter.level(12, near) >= 2, "out at " + tick);
        }
        assertTrue(least > 0.15 && most >= DepthLampFalter.MOST - 1e-9, "flickers: " + least + ".." + most);
        assertTrue(halfSum < nearSum * 0.7, "dimmer the nearer");
    }
}
