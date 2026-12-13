package tremor.hollow.events;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeelerRulesTest {
    @Test
    void anIronSwordTakesThreeFullSwingsANetheriteTwoShearsOneSnip() {
        int cut = 0;
        for (int stage = 1; stage <= 3; stage++) {
            cut = FeelerRules.strike(cut, 3, 6);
            assertEquals(stage, FeelerRules.stage(cut, 3), "notched, hanging by a thread, off");
        }
        assertEquals(FeelerRules.WHOLE, FeelerRules.stage(cut, 2), "the others whole");
        int netherite = FeelerRules.strike(0, 2, 8);
        assertEquals(FeelerRules.NOTCHED, FeelerRules.stage(netherite, 2));
        assertEquals(FeelerRules.OFF, FeelerRules.stage(FeelerRules.strike(netherite, 2, 8), 2));
        assertEquals(FeelerRules.NOTCHED, FeelerRules.stage(FeelerRules.strike(0, 1, 1), 1), "a hand's blow notches it");
        assertEquals(FeelerRules.OFF, FeelerRules.stage(FeelerRules.snip(0, 1), 1));
        assertEquals(0, FeelerRules.stage(FeelerRules.snip(0, 1), 0), "the others whole");
    }

    @Test
    void deafOnlyWithNoFeelerLeft() {
        int cut = 0;
        for (int f = 0; f < FeelerRules.FEELERS; f++) {
            assertFalse(FeelerRules.deaf(cut));
            cut = FeelerRules.snip(cut, f);
        }
        assertTrue(FeelerRules.deaf(cut));
        assertEquals(-1, FeelerRules.pick(cut, 0));
    }

    @Test
    void aBlowTakesTheFeelerBeingCutElseTheNearestWhole() {
        assertEquals(1, FeelerRules.pick(0, Math.PI / 2));
        assertEquals(0, FeelerRules.pick(0, -0.2));
        int notched = FeelerRules.strike(0, 3, 6);
        assertEquals(3, FeelerRules.pick(notched, Math.PI / 2), "the one being cut first");
        assertEquals(2, FeelerRules.pick(FeelerRules.snip(0, 1), Math.PI / 2 + 0.9), "off ones skipped");
    }

    @Test
    void anEarAndItsDoorHearOnlyWhileAliveWithAFeelerLeft() {
        int one = 0;
        for (int f = 0; f < 3; f++) {
            one = FeelerRules.snip(one, f);
        }
        assertTrue(FeelerRules.hears(true, one), "one feeler left: it hears");
        assertFalse(FeelerRules.hears(true, FeelerRules.snip(one, 3)), "none left: deaf, its door never shuts");
        assertFalse(FeelerRules.hears(false, 0), "broken");
    }
}
