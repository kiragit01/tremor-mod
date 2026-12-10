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
        double from = NestRoots.start(12345);
        int in = 0;
        for (int t = 0; t < NestRoots.BREATH; t++) {
            double b = NestRoots.breath(from, 0, 0, 1000 + t);
            assertTrue(b >= 0 && b < 1);
            in += b < 0.5 ? 1 : 0;
        }
        assertEquals(NestRoots.BREATH / 2, in, 1, "the in-breath half of it");
        assertEquals(NestRoots.breath(from, 0, 0, 1000), NestRoots.breath(from, 0, 0, 1000 + NestRoots.BREATH), 1e-9, "once in 4.8 s");
        assertEquals(NestRoots.breath(from, 0, 0, 0), from - Math.floor(from), 1e-12, "its own by the seed");
    }

    /** How many ticks one whole breath takes from {@code at}, angered to {@code anger} then (counted tick by tick). */
    private static int breathTicks(double anger) {
        double was = 0;
        for (int t = 1; t < 400; t++) {
            double b = NestRoots.breath(0, 0, anger, t);
            if (b < was) {
                return t;
            }
            was = b;
        }
        return -1;
    }

    @Test
    void angryItBreathesFasterTheOutBreathOneAndAHalfSecondsAtFullAnger() {
        assertEquals(96, breathTicks(0), 1, "4.8 s calm");
        int full = breathTicks(1);
        assertEquals(57, full, 1, "some 2.8 s at full anger (it stays so a while before it calms)");
        assertTrue(breathTicks(0.3) < 96 && breathTicks(0.3) > full, "between, as angry as it is");
        // The out-breath, half the breath: 48 ticks calm, some 28 at full anger.
        assertEquals(48, NestRoots.BREATH / 2, 1e-9);
        assertEquals(28.2, NestRoots.BREATH / 2 / (1 + NestRoots.QUICKER), 0.1);
    }

    @Test
    void itsBreathGoesOnFromWhereItStoodWhenAngeredAndCalmsAsTheAngerFalls() {
        double from = 0.3, anger = 0.8;
        long at = 5000;
        // Summed tick by tick with the anger as it falls, it comes to the same as the closed form.
        double b = from;
        for (long t = at; t < at + 1200; t++) {
            b += (1 + NestRoots.QUICKER * MainNest.anger(anger, at, t + 0.5)) / NestRoots.BREATH;
        }
        assertEquals(b - Math.floor(b), NestRoots.breath(from, at, anger, at + 1200), 2e-3, "the anger summed as it falls");
        // Calm again (some 33 s after the quiet), it breathes as a calm one does.
        long calm = at + MainNest.QUIET + (long) Math.ceil(anger / MainNest.CALMS) + 10;
        double step = NestRoots.breath(from, at, anger, calm + 1) - NestRoots.breath(from, at, anger, calm);
        assertEquals(1 / NestRoots.BREATH, step - Math.floor(step), 1e-9, "calm again");
        // Angered anew from where it stood: nothing jumps.
        double there = NestRoots.breath(from, at, anger, at + 300);
        assertEquals(there, NestRoots.breath(there, at + 300, 1, at + 300), 1e-12, "on from where it stood");
        double before = NestRoots.breath(from, at, anger, at + 299.9), after = NestRoots.breath(there, at + 300, 1, at + 300.1);
        assertTrue(Math.abs(after - before) < 0.01, "smoothly: " + before + " then " + after);
        // A client a little behind the time it was angered at reads it on as it went.
        double behind = NestRoots.breath(there, at + 300, 1, at + 299);
        assertEquals(there - (1 + NestRoots.QUICKER) / NestRoots.BREATH, behind, 1e-9);
    }

    @Test
    void aTulipDrinksOnItsInBreathAlone() {
        assertEquals(0, NestRoots.drinking(0), 1e-9);
        assertEquals(24, NestRoots.drinking(0.25), 1e-9, "a quarter of a calm breath in");
        assertEquals(-1, NestRoots.drinking(0.5), 1e-9, "the out-breath");
        assertEquals(-1, NestRoots.drinking(0.9), 1e-9);
    }
}
