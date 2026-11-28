package tremor.hollow.events;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BiteRulesTest {
    @Test
    void thePlateBitesOneWhoStoodOnItThreeSecondsAndOnlyOnce() {
        int stood = 0;
        for (int tick = 1; tick < BiteRules.PLATE_STAND_TICKS; tick++) {
            stood = BiteRules.stood(stood, true);
            assertFalse(BiteRules.plateBites(stood, false, false), "tick " + tick);
        }
        stood = BiteRules.stood(stood, true);
        assertTrue(BiteRules.plateBites(stood, false, false));
        assertFalse(BiteRules.plateBites(stood, true, false), "it has bitten: it lets them through");
        assertFalse(BiteRules.plateBites(stood, false, true), "it is swallowing a thing given to it");
    }

    @Test
    void steppingOffThePlateStartsTheCountOver() {
        int stood = 0;
        for (int tick = 0; tick < 40; tick++) {
            stood = BiteRules.stood(stood, true);
        }
        stood = BiteRules.stood(stood, false);
        assertEquals(0, stood);
        for (int tick = 0; tick < 40; tick++) {
            stood = BiteRules.stood(stood, true);
        }
        assertFalse(BiteRules.plateBites(stood, false, false));
    }

    @Test
    void theTrapBitesWhoeverStepsOnItRestsAndOpensAgain() {
        long none = Long.MIN_VALUE;
        assertTrue(BiteRules.trapBites(false, none, 100, true));
        assertFalse(BiteRules.trapBites(false, none, 100, false), "nobody on it");
        assertFalse(BiteRules.trapBites(false, 100, 100 + BiteRules.TRAP_REST_TICKS - 1, true), "shut after its bite");
        assertTrue(BiteRules.trapBites(false, 100, 100 + BiteRules.TRAP_REST_TICKS, true), "open again: it bites again");
    }

    @Test
    void theTrapSprungOnAThingIsSafeForGood() {
        assertFalse(BiteRules.trapBites(true, Long.MIN_VALUE, 100, true));
        assertFalse(BiteRules.trapBites(true, 100, 100_000, true));
    }

    @Test
    void theTrapBitesHarderThanThePlateAndNeitherKillsAWholePlayer() {
        assertTrue(BiteRules.TRAP_BITE > BiteRules.PLATE_BITE);
        assertTrue(BiteRules.TRAP_BITE < 20, "a player's health is 20");
    }
}
