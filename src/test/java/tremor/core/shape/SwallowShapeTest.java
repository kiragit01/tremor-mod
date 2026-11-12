package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SwallowShapeTest {
    private static final double FULL = 3;

    /** The plain hill's peak {@code share} of the way through the swallowing (it grows as the square of the time). */
    private static double peak(double share) {
        return FULL * share * share;
    }

    @Test
    void theWindowLeavesAHoleOverThePlayerThatClosesAtTheEnd() {
        double seed = 0.37;
        double middle = SwallowShape.height(SwallowShape.WINDOW, peak(0.5), FULL, 0, 0, seed);
        double wall = SwallowShape.height(SwallowShape.WINDOW, peak(0.5), FULL, 3.5, 0, seed);
        assertTrue(middle < 0.05 && wall > 2, "half way: a hole " + middle + " in walls " + wall);
        assertTrue(SwallowShape.height(SwallowShape.WINDOW, peak(1), FULL, 0, 0, seed) > 2, "closed at the end");
    }

    @Test
    void theFistsFingersStandApartThenCloseOverThePlayer() {
        double seed = 0.61;
        double lo = Double.MAX_VALUE, hi = 0;
        for (int i = 0; i < 72; i++) {
            double a = i * Math.PI / 36;
            double h = SwallowShape.height(SwallowShape.FIST, peak(0.55), FULL, Math.cos(a) * 2.4, Math.sin(a) * 2.4,
                    seed);
            lo = Math.min(lo, h);
            hi = Math.max(hi, h);
        }
        assertTrue(hi > 2 && lo < hi / 2, "fingers with gaps between: " + lo + " .. " + hi);
        assertTrue(SwallowShape.height(SwallowShape.FIST, peak(1), FULL, 0, 0, seed) > 2, "the palm over the player");
    }

    @Test
    void theGroundOpensUnderThePlayerInLipsThatRiseOverTheEyesFoldOutwardAndCloseOverThem() {
        double seed = 0.42;
        assertTrue(SwallowShape.height(SwallowShape.OPENS, peak(0.3), FULL, 0, 0, seed) < 0.2, "a hole under them");
        double lowest = Double.MAX_VALUE;
        for (int i = 0; i < 72; i++) {
            double a = i * Math.PI / 36, lip = 0;
            for (double d = 0; d < 7; d += 0.1) {
                lip = Math.max(lip, SwallowShape.height(SwallowShape.OPENS, peak(0.6), FULL, Math.cos(a) * d,
                        Math.sin(a) * d, seed));
            }
            lowest = Math.min(lowest, lip);
        }
        assertTrue(lowest > 2, "the lips all round over the eyes half way: " + lowest);
        assertTrue(SwallowShape.height(SwallowShape.OPENS, peak(0.6), FULL, 0, 0, seed) < 0.2, "the hole still open");
        assertTrue(SwallowShape.height(SwallowShape.OPENS, peak(1), FULL, 0, 0, seed) > 2, "closed over them");
        assertTrue(share(0.7, 4.4, seed) > share(0.3, 4.4, seed) + 0.1,
                "the lips fold outward as they rise: " + share(0.3, 4.4, seed) + " then " + share(0.7, 4.4, seed));
        assertTrue(SwallowShape.floor(0, 0, seed) && !SwallowShape.floor(4, 0, seed), "the floor is the hole");
        for (int i = 0; i < 72; i++) {
            double a = i * Math.PI / 36;
            assertTrue(SwallowShape.height(SwallowShape.OPENS, peak(0.25), FULL, Math.cos(a) * 1.7, Math.sin(a) * 1.7,
                    seed) < 0.2, "the floor seen ahead from the eyes, every way round");
        }
    }

    /** The height {@code d} out (along x) {@code share} of the way through the opening, of the highest along x. */
    private static double share(double share, double d, double seed) {
        double top = 0;
        for (double x = 0; x < 8; x += 0.05) {
            top = Math.max(top, SwallowShape.height(SwallowShape.OPENS, peak(share), FULL, x, 0, seed));
        }
        return SwallowShape.height(SwallowShape.OPENS, peak(share), FULL, d, 0, seed) / top;
    }

    @Test
    void theWaveComesFromOneSideAndBreaksOverThePlayer() {
        double seed = 0;
        assertTrue(SwallowShape.height(SwallowShape.WAVE, peak(0.15), FULL, -4.5, 0, seed) > 2, "early, off to one side");
        assertTrue(SwallowShape.height(SwallowShape.WAVE, peak(0.15), FULL, 0, 0, seed) < 0.5, "not over them yet");
        assertTrue(SwallowShape.height(SwallowShape.WAVE, peak(1), FULL, 0, 0, seed) > 2, "broken over them");
    }

    @Test
    void theBogSpreadsRaggedFromTheFeetAndItsRimNeverRests() {
        // Black at the feet first, a block or two out later, never as a ring: faces as far out differ by chance.
        assertTrue(SwallowShape.bog(0.4, 0.3, 0.2, 0.5) > 0, "at the feet early");
        assertTrue(SwallowShape.bog(0.4, 2.5, 0.2, 0.5) == 0, "farther out not yet");
        assertTrue(SwallowShape.bog(0.6, 1.5, 0.0, 0.5) > SwallowShape.bog(0.6, 1.5, 0.9, 0.5), "ragged by chance");
        assertTrue(SwallowShape.bog(3, 1.5, 0.7, 0.5) == 1, "covered within");
        assertTrue(SwallowShape.bog(3, 4.0, 0.7, 0.0) == 0, "nothing past a column's reach");
        assertTrue(SwallowShape.bog(3, 4.0, 0.7, 1.0) > 0, "another column reaches farther: a ragged rim");
        double least = 1, most = 0;
        for (double t = 2; t < 6; t += 0.1) {
            double p = SwallowShape.bog(t, 3.0, 0.3, 0.5);
            least = Math.min(least, p);
            most = Math.max(most, p);
        }
        assertTrue(most < 1 && most - least > 0.2, "the rim comes and goes, never covered: " + least + " " + most);
    }
}
