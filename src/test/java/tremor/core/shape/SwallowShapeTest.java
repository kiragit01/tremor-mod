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
    void theWaveComesFromOneSideAndBreaksOverThePlayer() {
        double seed = 0;
        assertTrue(SwallowShape.height(SwallowShape.WAVE, peak(0.15), FULL, -4.5, 0, seed) > 2, "early, off to one side");
        assertTrue(SwallowShape.height(SwallowShape.WAVE, peak(0.15), FULL, 0, 0, seed) < 0.5, "not over them yet");
        assertTrue(SwallowShape.height(SwallowShape.WAVE, peak(1), FULL, 0, 0, seed) > 2, "broken over them");
    }
}
