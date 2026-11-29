package tremor.hollow.events;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThroatRulesTest {
    @Test
    void aSneakingStepIsNeverHeardAWalkingOneNearIs() {
        assertFalse(ThroatRules.hears(0, 1), "a sneaking step makes no noise into the ground");
        assertTrue(ThroatRules.hears(3, 1));
        assertTrue(ThroatRules.hears(3, ThroatRules.HEAR));
        assertFalse(ThroatRules.hears(9, ThroatRules.HEAR + 0.1), "too far off, however loud");
    }

    @Test
    void aShutThroatOpensOnlyAfterAQuietWhileAndANoisePutsItOff() {
        long shutAt = 1000;
        assertFalse(ThroatRules.opens(true, shutAt, shutAt + ThroatRules.QUIET_TICKS - 1));
        assertTrue(ThroatRules.opens(true, shutAt, shutAt + ThroatRules.QUIET_TICKS));
        long heardAgain = shutAt + 60;
        assertFalse(ThroatRules.opens(true, heardAgain, shutAt + ThroatRules.QUIET_TICKS), "a step heard meanwhile");
        assertTrue(ThroatRules.opens(true, heardAgain, heardAgain + ThroatRules.QUIET_TICKS));
        assertFalse(ThroatRules.opens(false, shutAt, shutAt + 10 * ThroatRules.QUIET_TICKS), "open: nothing to open");
    }
}
