package tremor.hollow.events;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeelerRulesTest {
    @Test
    void aBladeTakesThreeStrikesShearsOne() {
        int cut = 0;
        for (int stage = 1; stage <= 3; stage++) {
            cut = FeelerRules.cut(cut, 2, false);
            assertEquals(stage, FeelerRules.stage(cut, 2));
        }
        assertEquals(FeelerRules.OFF, FeelerRules.stage(FeelerRules.cut(0, 1, true), 1));
        assertEquals(0, FeelerRules.stage(FeelerRules.cut(0, 1, true), 0), "the others whole");
    }

    @Test
    void deafOnlyWithNoFeelerLeft() {
        int cut = 0;
        for (int f = 0; f < FeelerRules.FEELERS; f++) {
            assertFalse(FeelerRules.deaf(cut));
            cut = FeelerRules.cut(cut, f, true);
        }
        assertTrue(FeelerRules.deaf(cut));
        assertEquals(-1, FeelerRules.pick(cut, 0));
    }

    @Test
    void aBlowTakesTheFeelerBeingCutElseTheNearestWhole() {
        assertEquals(1, FeelerRules.pick(0, Math.PI / 2));
        assertEquals(0, FeelerRules.pick(0, -0.2));
        int notched = FeelerRules.cut(0, 3, false);
        assertEquals(3, FeelerRules.pick(notched, Math.PI / 2), "the one being cut first");
        assertEquals(2, FeelerRules.pick(FeelerRules.cut(0, 1, true), Math.PI / 2 + 0.9), "off ones skipped");
    }
}
