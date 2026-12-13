package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NestBreathTest {
    @Test
    void itBreathesInHalfTheBreathAndOutTheOtherHalf() {
        double from = NestBreath.start(12345);
        int in = 0;
        for (int t = 0; t < NestBreath.BREATH; t++) {
            double b = NestBreath.breath(from, 0, 0, 1000 + t);
            assertTrue(b >= 0 && b < 1);
            in += b < 0.5 ? 1 : 0;
        }
        assertEquals(NestBreath.BREATH / 2, in, 1, "the in-breath half of it");
        assertEquals(NestBreath.breath(from, 0, 0, 1000), NestBreath.breath(from, 0, 0, 1000 + NestBreath.BREATH), 1e-9, "once in 4.8 s");
        assertEquals(NestBreath.breath(from, 0, 0, 0), from - Math.floor(from), 1e-12, "its own by the seed");
    }

    /** How many ticks one whole breath takes from {@code at}, angered to {@code anger} then (counted tick by tick). */
    private static int breathTicks(double anger) {
        double was = 0;
        for (int t = 1; t < 400; t++) {
            double b = NestBreath.breath(0, 0, anger, t);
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
        assertEquals(48, NestBreath.BREATH / 2, 1e-9);
        assertEquals(28.2, NestBreath.BREATH / 2 / (1 + NestBreath.QUICKER), 0.1);
    }

    @Test
    void itsBreathGoesOnFromWhereItStoodWhenAngeredAndCalmsAsTheAngerFalls() {
        double from = 0.3, anger = 0.8;
        long at = 5000;
        // Summed tick by tick with the anger as it falls, it comes to the same as the closed form.
        double b = from;
        for (long t = at; t < at + 1200; t++) {
            b += (1 + NestBreath.QUICKER * MainNest.anger(anger, at, t + 0.5)) / NestBreath.BREATH;
        }
        assertEquals(b - Math.floor(b), NestBreath.breath(from, at, anger, at + 1200), 2e-3, "the anger summed as it falls");
        // Calm again (some 33 s after the quiet), it breathes as a calm one does.
        long calm = at + MainNest.QUIET + (long) Math.ceil(anger / MainNest.CALMS) + 10;
        double step = NestBreath.breath(from, at, anger, calm + 1) - NestBreath.breath(from, at, anger, calm);
        assertEquals(1 / NestBreath.BREATH, step - Math.floor(step), 1e-9, "calm again");
        // Angered anew from where it stood: nothing jumps.
        double there = NestBreath.breath(from, at, anger, at + 300);
        assertEquals(there, NestBreath.breath(there, at + 300, 1, at + 300), 1e-12, "on from where it stood");
        double before = NestBreath.breath(from, at, anger, at + 299.9), after = NestBreath.breath(there, at + 300, 1, at + 300.1);
        assertTrue(Math.abs(after - before) < 0.01, "smoothly: " + before + " then " + after);
        // A client a little behind the time it was angered at reads it on as it went.
        double behind = NestBreath.breath(there, at + 300, 1, at + 299);
        assertEquals(there - (1 + NestBreath.QUICKER) / NestBreath.BREATH, behind, 1e-9);
    }

}
