package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RaidRulesTest {
    private static final long LENGTH = 300 * 20;
    private static final int WAVES = 5;

    @Test
    void wavesComeOneAfterAnotherAndTheLastRunsToTheEnd() {
        assertEquals(0, RaidRules.wave(0, WAVES, LENGTH));
        assertEquals(0, RaidRules.wave(RaidRules.LEAD_TICKS - 1, WAVES, LENGTH));
        assertEquals(1, RaidRules.wave(RaidRules.LEAD_TICKS, WAVES, LENGTH));
        for (int k = 1; k <= WAVES; k++) {
            assertEquals(k, RaidRules.wave(RaidRules.waveStart(k, WAVES, LENGTH), WAVES, LENGTH));
        }
        assertEquals(WAVES, RaidRules.wave(LENGTH - 1, WAVES, LENGTH));
        assertEquals(WAVES, RaidRules.wave(LENGTH * 3, WAVES, LENGTH));
    }

    @Test
    void eachWaveLetsOutItsMiniTremorsBeforeTheNextAndNoneInTheFinale() {
        int[] out = new int[WAVES + 1];
        for (long t = 0; t < LENGTH; t++) {
            int i = RaidRules.release(t, WAVES, LENGTH);
            if (i >= 0) {
                int k = RaidRules.wave(t, WAVES, LENGTH);
                assertEquals(out[k], i, "in order within the wave");
                out[k]++;
                assertTrue(t < RaidRules.finaleStart(LENGTH));
            }
        }
        for (int k = 1; k <= WAVES; k++) {
            assertEquals(RaidRules.minis(k), out[k], "wave " + k);
            long done = RaidRules.waveStart(k, WAVES, LENGTH) + (long) RaidRules.minis(k) * RaidRules.RELEASE_GAP;
            assertTrue(done <= (k < WAVES ? RaidRules.waveStart(k + 1, WAVES, LENGTH) : RaidRules.finaleStart(LENGTH)));
        }
    }

    @Test
    void theClockOnlyGoesForward() {
        double drawn = 0;
        int stage = 0, crack = -2;
        for (long t = 0; t <= LENGTH; t += 5) {
            double d = RaidRules.drawn(t, WAVES, LENGTH);
            int s = RaidRules.stage(t, WAVES, LENGTH), c = RaidRules.crack(t, WAVES, LENGTH);
            assertTrue(d >= drawn && s >= stage && c >= crack, "at " + t);
            drawn = d;
            stage = s;
            crack = c;
        }
        assertEquals(1, RaidRules.stage(RaidRules.LEAD_TICKS, WAVES, LENGTH));
        assertEquals(RaidRules.STAGES, RaidRules.stage(RaidRules.waveStart(WAVES, WAVES, LENGTH), WAVES, LENGTH));
        assertEquals(RaidRules.CRACKS, RaidRules.crack(LENGTH, WAVES, LENGTH));
        assertEquals(1.0, RaidRules.drawn(RaidRules.finaleStart(LENGTH), WAVES, LENGTH));
        long lastDone = RaidRules.waveStart(WAVES, WAVES, LENGTH) + (long) RaidRules.minis(WAVES) * RaidRules.RELEASE_GAP;
        assertEquals(RaidRules.MAX_DRAWN, RaidRules.drawn(lastDone, WAVES, LENGTH), 1e-9);
        assertEquals(0.0, RaidRules.drawn(RaidRules.waveStart(1, WAVES, LENGTH), WAVES, LENGTH));
    }

    @Test
    void sleepersOnARingMeetOnlyInTheLaterWaves() {
        // Five sleepers seven blocks round the heart: apart after the first wave, flowing together by the last.
        double ring = 7, apart = 2 * Math.sin(Math.PI / 5);
        long firstDone = RaidRules.waveStart(1, WAVES, LENGTH) + (long) RaidRules.minis(1) * RaidRules.RELEASE_GAP;
        double early = ring * (1 - RaidRules.drawn(firstDone, WAVES, LENGTH)) * apart;
        double late = ring * (1 - RaidRules.MAX_DRAWN) * apart;
        assertTrue(early > RaidRules.contact(1, 1), "apart after the first wave: " + early);
        assertTrue(late < RaidRules.contact(1, 1), "together after the last: " + late);
    }

    @Test
    void theHeavierKeepsAndTheBiteGrowsWithDifficulty() {
        assertTrue(RaidRules.firstKeeps(3, 9, 1, 2));
        assertTrue(RaidRules.firstKeeps(2, 1, 2, 4));
        assertFalse(RaidRules.firstKeeps(1, 1, 2, 4));
        assertEquals(0, RaidRules.bite(0));
        assertTrue(RaidRules.bite(1) < RaidRules.bite(2) && RaidRules.bite(2) < RaidRules.bite(3));
        assertTrue(RaidRules.miniSpeed(5) > RaidRules.miniSpeed(1));
    }
}
