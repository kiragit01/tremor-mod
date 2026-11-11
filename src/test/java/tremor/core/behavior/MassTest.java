package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.shape.BumpParams;

class MassTest {
    @Test
    void oneOfMassOneIsAsConfigured() {
        BumpParams base = BumpParams.defaults();
        BumpParams shape = Mass.shape(base, 1);
        assertEquals(base.amplitude(), shape.amplitude(), 1e-9);
        assertEquals(base.sigmaSide(), shape.sigmaSide(), 1e-9);
        assertEquals(base.trailLag(), shape.trailLag(), 1e-9);
        assertEquals(1, Mass.speedScale(1), 1e-9);
    }

    @Test
    void heightBySquareRootLengthsByCubeRootSpeedByFourthRoot() {
        assertEquals(2 * 2, Mass.height(2, 4), 1e-9);
        assertEquals(2, Mass.lengthScale(8), 1e-9);
        assertEquals(0.5, Mass.speedScale(16), 1e-9);
        BumpParams nine = Mass.shape(BumpParams.defaults(), 9);
        assertEquals(6, nine.amplitude(), 1e-9);
        assertEquals(2.2 * Math.cbrt(9), nine.sigmaSide(), 1e-9);
        assertEquals(BumpParams.defaults().trailDepth(), nine.trailDepth(), 1e-9, "relative factors kept");
    }

    @Test
    void neverHigherThanEightBlocks() {
        assertEquals(Mass.MAX_HEIGHT, Mass.height(2, 100), 1e-9);
        assertEquals(Mass.MAX_HEIGHT, Mass.height(3, 9), 1e-9);
    }

    @Test
    void shrinkingToNothingTheHeightGoesAndAShapeStays() {
        BumpParams none = Mass.shape(BumpParams.defaults(), 0);
        assertEquals(0, none.amplitude(), 1e-9);
        assertTrue(none.sigmaFront() > 0 && none.sigmaSide() > 0);
        assertEquals(1, Mass.speedScale(0.2), 1e-9, "a hill still growing crawls no faster than one of mass 1");
    }

    @Test
    void easedStartsAndEndsGentlyAndStaysInside() {
        assertEquals(1, Mass.eased(1, 3, -1), 1e-9);
        assertEquals(1, Mass.eased(1, 3, 0), 1e-9);
        assertEquals(2, Mass.eased(1, 3, 0.5), 1e-9);
        assertEquals(3, Mass.eased(1, 3, 1), 1e-9);
        assertEquals(3, Mass.eased(1, 3, 2), 1e-9);
        double first = Mass.eased(0, 1, 0.025), middle = Mass.eased(0, 1, 0.5) - Mass.eased(0, 1, 0.475);
        assertTrue(first < middle / 10, "the first step is far smaller than one in the middle");
        double previous = 1;
        for (int i = 0; i <= 40; i++) {
            double m = Mass.eased(1, 0, i / 40.0);
            assertTrue(m <= previous + 1e-12 && m >= 0);
            previous = m;
        }
    }
}
