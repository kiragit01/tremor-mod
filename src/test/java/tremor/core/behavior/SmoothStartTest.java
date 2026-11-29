package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SmoothStartTest {
    private static final int OVERWORLD = -64, NETHER = 0;

    @Test
    void startsNearTheBottomOfTheWorld() {
        assertEquals(-48, SmoothStart.ceiling(0, OVERWORLD), 1e-9);
        assertEquals(16, SmoothStart.ceiling(0, NETHER), 1e-9);
        assertEquals(-48, SmoothStart.ceiling(-3, OVERWORLD), 1e-9); // never lower than on day 0
    }

    @Test
    void risesSmoothlyDayByDay() {
        assertEquals(-40, SmoothStart.ceiling(0.5, OVERWORLD), 1e-9);
        assertEquals(-32, SmoothStart.ceiling(1, OVERWORLD), 1e-9);
        assertEquals(0, SmoothStart.ceiling(3, OVERWORLD), 1e-9);
        assertEquals(48, SmoothStart.ceiling(6, OVERWORLD), 1e-9);
        double lastBefore = SmoothStart.ceiling(6.999, OVERWORLD);
        assertTrue(lastBefore > 63 && lastBefore < 64, "about the sea just before it is grown: " + lastBefore);
    }

    @Test
    void grownFromDaySevenOn() {
        assertEquals(Double.POSITIVE_INFINITY, SmoothStart.ceiling(7, OVERWORLD));
        assertEquals(Double.POSITIVE_INFINITY, SmoothStart.ceiling(250, NETHER));
    }

    @Test
    void aSignsRumbleComesFromWhereItHasRisenToWithinBounds() {
        assertEquals(40, SmoothStart.signDepth(70, -48), 1e-9); // far down: from the deepest
        assertEquals(20, SmoothStart.signDepth(70, 50), 1e-9);
        assertEquals(8, SmoothStart.signDepth(52, 50), 1e-9); // just below: no nearer than the nearest
    }

    @Test
    void theGroundTremblesOnlyOnceItIsNear() {
        assertFalse(SmoothStart.trembles(70, -48));
        assertFalse(SmoothStart.trembles(70, 29.9));
        assertTrue(SmoothStart.trembles(70, 30));
        assertTrue(SmoothStart.trembles(70, 69));
    }
}
