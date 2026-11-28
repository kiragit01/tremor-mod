package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TrapRulesTest {
    @Test
    void hugeBreaksMergedTornOneTremorPulledWhole() {
        assertEquals(TrapRules.Strike.PULL, TrapRules.strike(1));
        assertEquals(TrapRules.Strike.TEAR, TrapRules.strike(2));
        assertEquals(TrapRules.Strike.TEAR, TrapRules.strike(3));
        assertEquals(TrapRules.Strike.BREAK, TrapRules.strike(TrapRules.HUGE));
        assertEquals(TrapRules.Strike.BREAK, TrapRules.strike(9));
    }

    @Test
    void capacityCountsMassAndOverfullBursts() {
        // A merged tremor of three takes three places, a strike each: into a node of 8 holding 6 the second piece bursts it.
        assertEquals(TrapRules.Catch.HELD, TrapRules.afterCatch(5, 8, 0.99));
        assertEquals(TrapRules.Catch.BURST, TrapRules.afterCatch(9, 8, 0.99));
        assertEquals(TrapRules.Catch.BURST, TrapRules.afterCatch(9, 8, 0));
    }

    @Test
    void nearlyFullSpillsSometimesSoItCanStillOverfill() {
        assertFalse(TrapRules.nearlyFull(5, 8));
        assertTrue(TrapRules.nearlyFull(6, 8));
        assertTrue(TrapRules.nearlyFull(8, 8));
        assertFalse(TrapRules.nearlyFull(0, 1));
        assertEquals(TrapRules.Catch.HELD, TrapRules.afterCatch(4, 8, 0));
        assertEquals(TrapRules.Catch.SPILL, TrapRules.afterCatch(6, 8, 0.1));
        assertEquals(TrapRules.Catch.HELD, TrapRules.afterCatch(6, 8, 0.9));
        assertEquals(TrapRules.Catch.SPILL, TrapRules.afterCatch(8, 8, 0.1));
    }

    @Test
    void burstAsStrongAsWhatIsInside() {
        assertEquals(0, TrapRules.craterRadius(0, 8));
        assertEquals(0, TrapRules.craterRadius(2, 8), "a nearly empty one lets out a couple, no crater");
        assertEquals(2, TrapRules.craterRadius(4, 8));
        assertEquals(6, TrapRules.craterRadius(8, 8));
        assertEquals(7, TrapRules.craterRadius(9, 8));
        assertEquals(7, TrapRules.craterRadius(40, 8), "never wider than that");
    }

    @Test
    void onlyAnOverfullOneBurstsIntoARift() {
        assertEquals(0, TrapRules.riftLength(7, 8), "a lesser burst keeps its crater");
        assertEquals(0, TrapRules.riftLength(8, 8), "full, not over");
        assertEquals(150, TrapRules.riftLength(9, 8), "one over a node of 8: the longest");
        assertEquals(119, TrapRules.riftLength(7, 6), "a smaller node, a shorter rift: 17 blocks a tremor held");
        assertEquals(110, TrapRules.riftLength(3, 2), "never shorter than that");
        assertEquals(150, TrapRules.riftLength(64, 8), "nor longer");
    }

    @Test
    void comparatorAsByAComposter() {
        assertEquals(0, TrapRules.comparator(0, 8));
        assertEquals(2, TrapRules.comparator(1, 8));
        assertEquals(8, TrapRules.comparator(4, 8));
        assertEquals(15, TrapRules.comparator(8, 8));
        assertEquals(1, TrapRules.comparator(1, 64), "one held always shows");
        assertEquals(15, TrapRules.comparator(9, 8));
    }

    @Test
    void stagesByQuartersFasterBeatFuller() {
        assertEquals(0, TrapRules.stage(0, 8));
        assertEquals(1, TrapRules.stage(1, 8));
        assertEquals(1, TrapRules.stage(2, 8));
        assertEquals(2, TrapRules.stage(3, 8));
        assertEquals(4, TrapRules.stage(8, 8));
        assertEquals(4, TrapRules.stage(9, 8));
        assertEquals(1, TrapRules.stage(1, 64));
        for (int s = 1; s <= TrapRules.STAGES; s++) {
            assertTrue(TrapRules.beatTicks(s) < TrapRules.beatTicks(s - 1));
        }
    }

    @Test
    void oilAndCracksSpreadAsItFills() {
        assertEquals(0, TrapRules.poolRadius(0, 8));
        assertTrue(TrapRules.poolRadius(8, 8) > TrapRules.poolRadius(2, 8));
        assertEquals(-1, TrapRules.crack(0, 1, 0), "an empty node cracks nothing");
        assertEquals(-1, TrapRules.crack(1, 6, 0), "out of reach");
        assertTrue(TrapRules.crack(1, 1, 0.5) > TrapRules.crack(0.5, 1, 0.5), "deeper fuller");
        assertTrue(TrapRules.crack(1, 1, 0) >= TrapRules.crack(1, 3, 0), "deeper nearer");
        assertTrue(TrapRules.crack(1, 1, 0) <= 9);
    }

    @Test
    void aStrokeLiftsHangsFallsOnTheBlowAndSettlesWithoutAJump() {
        assertEquals(0, TrapRules.collar(-3));
        assertEquals(0, TrapRules.collar(0));
        assertEquals(TrapRules.TRAVEL, TrapRules.collar(TrapRules.LIFT), 1e-9);
        assertEquals(TrapRules.TRAVEL, TrapRules.collar(TrapRules.BLOW - TrapRules.FALL), 1e-9, "hangs to the fall");
        assertEquals(-TrapRules.SINK, TrapRules.collar(TrapRules.BLOW), 1e-9, "the blow drives it under its rest");
        assertEquals(0, TrapRules.collar(TrapRules.BLOW + TrapRules.SETTLE));
        assertTrue(TrapRules.BLOW + TrapRules.SETTLE <= 40, "the stroke fits a strike (ThumperBlock.STRIKE_TICKS)");
        double step = 0.01, fastest = 2 * (TrapRules.TRAVEL + TrapRules.SINK) / TrapRules.FALL; // the fall's end
        for (double t = -1; t < TrapRules.BLOW + TrapRules.SETTLE + 1; t += step) {
            assertTrue(Math.abs(TrapRules.collar(t + step) - TrapRules.collar(t)) <= fastest * step + 1e-9,
                    "no jump at " + t);
        }
    }

    @Test
    void onlyANearlyFullCarriedNodeHums() {
        assertEquals(0, TrapRules.humLoudness(3, 8));
        assertTrue(TrapRules.humLoudness(8, 8) > TrapRules.humLoudness(6, 8));
    }
}
