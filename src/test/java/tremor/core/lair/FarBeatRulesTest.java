package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FarBeatRulesTest {
    @Test
    void heardUndergroundAnyHourOnTheSurfaceOnlyAtNight() {
        assertTrue(FarBeatRules.hears(true, false, true, false));
        assertTrue(FarBeatRules.hears(true, false, false, true));
        assertFalse(FarBeatRules.hears(true, false, false, false)); // the surface by day
        assertFalse(FarBeatRules.hears(true, true, true, true)); // a spectator
        assertFalse(FarBeatRules.hears(false, false, true, true)); // the Nether
    }

    @Test
    void theReach() {
        assertTrue(FarBeatRules.within(300, 300));
        assertFalse(FarBeatRules.within(301, 300));
        assertFalse(FarBeatRules.within(10, 0)); // off
    }

    @Test
    void theGapsShrinkTowardTheLairAreUnevenAndNeverUnder30s() {
        assertEquals(120, FarBeatRules.meanGap(300, 300), 1e-9);
        assertEquals(45, FarBeatRules.meanGap(100, 300), 1e-9);
        assertEquals(45, FarBeatRules.meanGap(20, 300), 1e-9);
        double far = 0, near = 0;
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (long seed = 0; seed < 2000; seed++) {
            long f = FarBeatRules.gapTicks(300, 300, seed), n = FarBeatRules.gapTicks(50, 300, seed);
            assertTrue(n >= 30 * 20 && f >= 30 * 20);
            assertTrue(f <= 120 * 1.4 * 20 + 1 && n <= 45 * 1.4 * 20 + 1);
            far += f;
            near += n;
            seen.add(f);
        }
        assertEquals(120, far / 2000 / 20, 4); // about every 120 s at 300 blocks
        assertEquals(46, near / 2000 / 20, 3); // about every 45 s near (a few floored up to 30 s)
        assertTrue(seen.size() > 500); // uneven
        assertEquals(FarBeatRules.gapTicks(200, 300, 42), FarBeatRules.gapTicks(200, 300, 42)); // seeded
    }

    @Test
    void fainterTheFarther() {
        assertTrue(FarBeatRules.volume(300, 300) < FarBeatRules.volume(200, 300));
        assertTrue(FarBeatRules.volume(200, 300) < FarBeatRules.volume(100, 300));
        assertEquals(FarBeatRules.volume(100, 300), FarBeatRules.volume(10, 300), 1e-6);
        // a variable-range sound 12 blocks off: gain = min(v, 1) * (1 - 12 / (16 * max(v, 1)))
        assertTrue(gain(FarBeatRules.volume(300, 300)) < 0.15);
        assertTrue(gain(FarBeatRules.volume(100, 300)) > 0.45 && gain(FarBeatRules.volume(100, 300)) < 0.7);
    }

    private static double gain(float v) {
        return Math.min(v, 1) * (1 - FarBeatRules.LEAD / (16 * Math.max(v, 1)));
    }

    @Test
    void theSideADozenBlocksOffDownTheLine() {
        double[] at = FarBeatRules.source(0, 64, 0, 0, -36, 100); // 100 down, 100 south
        assertEquals(12, Math.sqrt(at[0] * at[0] + (at[1] - 64) * (at[1] - 64) + at[2] * at[2]), 1e-9);
        assertTrue(at[1] < 64 && at[2] > 0);
        assertEquals(at[2], 64 - at[1], 1e-9); // along the line: as far down as across
        assertEquals("south", FarBeatRules.compass(0, 10));
        assertEquals("east", FarBeatRules.compass(10, 0));
        assertEquals("north-west", FarBeatRules.compass(-10, -10));
        assertEquals("ahead", FarBeatRules.relative(0, 10, 0)); // facing south, the lair south
        assertEquals("right", FarBeatRules.relative(-10, 0, 0)); // facing south, west is to the right
        assertEquals("left", FarBeatRules.relative(10, 0, 0));
        assertEquals("behind", FarBeatRules.relative(0, -10, 0));
        assertEquals("ahead", FarBeatRules.relative(10, 0, -90)); // facing east
    }

    @Test
    void quietInsideTheLairAndNearItsHeart() {
        assertTrue(FarBeatRules.leads(120, false));
        assertFalse(FarBeatRules.leads(120, true)); // in its mouth or its ways
        assertFalse(FarBeatRules.leads(48, false));
        assertTrue(FarBeatRules.leads(49, false));
    }

    @Test
    void silencedByACreatureOrARaid() {
        assertFalse(FarBeatRules.silenced(false, false));
        assertTrue(FarBeatRules.silenced(true, false));
        assertTrue(FarBeatRules.silenced(false, true)); // a raid on within the beat's reach
    }
}
