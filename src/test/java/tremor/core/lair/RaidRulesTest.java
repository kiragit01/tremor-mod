package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RaidRulesTest {
    @Test
    void eachWaveLetsOutItsSmallOnesInTurnAndEndsAWhileAfterItsLast() {
        for (int k = 1; k <= 4; k++) {
            int out = 0;
            long last = -1;
            for (long into = 0; !RaidRules.over(into, k); into++) {
                int i = RaidRules.release(into, k);
                if (i >= 0) {
                    assertEquals(out, i, "in order, wave " + k);
                    out++;
                    last = into;
                }
                assertTrue(into < 1000, "it ends");
            }
            assertEquals(RaidRules.minis(k), out, "wave " + k);
            assertTrue(RaidRules.over(last + RaidRules.WAVE_REST, k));
            assertFalse(RaidRules.over(last + RaidRules.WAVE_REST - 1, k), "a rest after its last");
            assertEquals(-1, RaidRules.release(-1, k));
        }
        assertTrue(RaidRules.minis(2) > RaidRules.minis(1));
    }

    @Test
    void theHeartBeatsFasterAsTheGripGoes() {
        assertEquals(1, RaidRules.stage(0));
        for (int broken = 1; broken <= 4; broken++) {
            assertTrue(RaidRules.stage(broken) >= RaidRules.stage(broken - 1));
        }
        assertEquals(RaidRules.STAGES, RaidRules.stage(3));
        assertEquals(RaidRules.STAGES, RaidRules.stage(9));
    }

    @Test
    void theBiteGrowsWithDifficultyAndTheSmallOnesQuicken() {
        assertEquals(0, RaidRules.bite(0));
        assertTrue(RaidRules.bite(1) < RaidRules.bite(2) && RaidRules.bite(2) < RaidRules.bite(3));
        assertTrue(RaidRules.miniSpeed(4) > RaidRules.miniSpeed(1));
    }
}
