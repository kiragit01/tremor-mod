package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HeartRulesTest {
    /** The game's blow at strength s: 0.2 + 0.8 s² of the full one. */
    private static double blow(double full, double s) {
        return full * (0.2 + 0.8 * s * s);
    }

    @Test
    void theHeartIsOpenOnlyRoundTheBite() {
        assertTrue(HeartRules.open(RaidRules.BITE_AT));
        assertTrue(HeartRules.open(HeartRules.OPEN_FROM));
        assertTrue(HeartRules.open(HeartRules.OPEN_UNTIL));
        assertFalse(HeartRules.open(HeartRules.OPEN_FROM - 1));
        assertFalse(HeartRules.open(HeartRules.OPEN_UNTIL + 1));
        assertFalse(HeartRules.open(RaidRules.HIT_UNTIL)); // still up, still struck at: it glances off
        assertEquals(9, HeartRules.OPEN_UNTIL - HeartRules.OPEN_FROM + 1);
    }

    @Test
    void aFullBlowCountsAHastyOneDoesNot() {
        for (double full : new double[]{1, 2, 6, 10}) { // a fist, a wooden pickaxe, an iron sword, an axe
            assertTrue(HeartRules.fullStrength(blow(full, 1), full));
            assertTrue(HeartRules.fullStrength(blow(full, 0.9), full));
            assertFalse(HeartRules.fullStrength(blow(full, 0.8), full));
            assertFalse(HeartRules.fullStrength(blow(full, 0.2), full)); // spammed
            assertTrue(HeartRules.fullStrength(blow(full, 1) * 1.5, full)); // a critical one
        }
        assertTrue(HeartRules.fullStrength(0.1, 0)); // no hand to measure: whole
    }

    @Test
    void theDrawnHeartOpensByTheMomentAndShutsAfter() {
        assertEquals(0, HeartRules.drawnOpen(HeartRules.OPEN_FROM - 2), 1e-9);
        assertEquals(1, HeartRules.drawnOpen(HeartRules.OPEN_FROM), 1e-9);
        assertEquals(1, HeartRules.drawnOpen(HeartRules.OPEN_UNTIL), 1e-9);
        assertEquals(0, HeartRules.drawnOpen(HeartRules.OPEN_UNTIL + 2), 1e-9);
        double last = 0;
        for (double age = HeartRules.OPEN_FROM - 2; age <= HeartRules.OPEN_FROM; age += 0.25) {
            assertTrue(HeartRules.drawnOpen(age) >= last); // eased open, never a jump
            last = HeartRules.drawnOpen(age);
        }
    }
}
