package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NestRootsTest {
    @Test
    void aTulipHasFourOrFiveRootsGoingIntoTheFloorOneAndAHalfToTwoBlocksOut() {
        for (long seed = 1; seed < 400; seed++) {
            TulipShape shape = new TulipShape(seed * 0x9E3779B97F4A7C15L);
            int n = NestRoots.count(shape);
            assertTrue(n == 4 || n == 5, "roots: " + n);
            assertTrue(n <= NestRoots.MOST);
            for (int i = 0; i < n; i++) {
                TulipShape.Lump tip = shape.roots.get(i * NestRoots.LUMPS + NestRoots.LUMPS - 1);
                double out = Math.hypot(tip.x(), tip.z());
                assertTrue(out > 1.4 && out < 2.1, "its tip " + out + " out");
                assertTrue(tip.y() < 0, "under the floor");
            }
            assertEquals(shape.roots.size(), new TulipShape(seed * 0x9E3779B97F4A7C15L).roots.size(), "its own by the seed");
        }
    }

    @Test
    void itBreathesInHalfTheBreathAndOutTheOtherHalf() {
        long seed = 12345;
        int in = 0;
        for (int t = 0; t < NestRoots.BREATH; t++) {
            double b = NestRoots.breath(seed, 1000 + t);
            assertTrue(b >= 0 && b < 1);
            in += b < 0.5 ? 1 : 0;
        }
        assertEquals(NestRoots.BREATH / 2, in, 1, "the in-breath half of it");
        assertEquals(NestRoots.breath(seed, 1000), NestRoots.breath(seed, 1000 + NestRoots.BREATH), 1e-9, "once in 4.8 s");
        // In step with its petals: they swell (sin rising) on the in-breath.
        double own = (seed & 1023) / 1023.0;
        for (int t = 0; t < NestRoots.BREATH; t += 7) {
            double now = 1000 + t, rising = Math.cos(2 * Math.PI * (now / NestRoots.BREATH + own));
            if (Math.abs(rising) > 0.05) {
                assertEquals(rising > 0, NestRoots.breath(seed, now) < 0.5, "at " + t);
            }
        }
    }
}
