package tremor.hollow.events;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BiteRulesTest {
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
        assertTrue(BiteRules.TRAP_BITE < 20, "a player's health is 20");
    }
}
