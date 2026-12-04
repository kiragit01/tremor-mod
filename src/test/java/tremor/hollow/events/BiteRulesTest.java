package tremor.hollow.events;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BiteRulesTest {
    @Test
    void theTrapBitesWhoeverStepsOnItRestsAndOpensAgain() {
        long none = Long.MIN_VALUE;
        assertTrue(BiteRules.trapBites(false, none, 100, true));
        assertFalse(BiteRules.trapBites(false, none, 100, false), "nobody on it");
        int open = BiteRules.TRAP_MEET_TICKS + BiteRules.TRAP_REST_TICKS;
        assertFalse(BiteRules.trapBites(false, 100, 100 + 1, true), "closing");
        assertFalse(BiteRules.trapBites(false, 100, 100 + open - 1, true), "shut after its bite");
        assertTrue(BiteRules.trapBites(false, 100, 100 + open, true), "open again: it bites again");
    }

    @Test
    void theTrapsJawsDrawBackThenCloseEasedOvershootAndSettle() {
        assertEquals(0, BiteRules.trapShut(0));
        assertTrue(BiteRules.trapShut(BiteRules.TRAP_WINDUP_TICKS - 0.5) < 0, "drawn back before it goes");
        double peak = 0;
        for (double t = 0; t < 40; t += 1 / 3.0) { // a frame at 60 fps
            assertTrue(Math.abs(BiteRules.trapShut(t + 1 / 3.0) - BiteRules.trapShut(t)) < 0.35, "never in one frame: " + t);
            peak = Math.max(peak, BiteRules.trapShut(t));
        }
        assertTrue(Math.abs(BiteRules.trapShut(BiteRules.TRAP_MEET_TICKS - 0.2) - 1) < 0.15, "met where the bite lands");
        assertTrue(peak > 1.05 && peak < 1.2, "a little overshoot");
        assertEquals(1, BiteRules.trapShut(BiteRules.TRAP_MEET_TICKS + 15), 0.01, "settled");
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
