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
    void morePlayersMoreSmallOnesInAWaveOfAboutTheSameLength() {
        for (int k = 1; k <= 4; k++) {
            assertEquals(RaidRules.minis(k), RaidRules.minis(k, 1), "alone as ever, wave " + k);
            assertEquals(RaidRules.minis(k), RaidRules.minis(k, 0));
            for (long into = -5; into < 400; into++) {
                assertEquals(RaidRules.release(into, k), RaidRules.release(into, k, 1));
                assertEquals(RaidRules.over(into, k), RaidRules.over(into, k, 1));
            }
            long alone = end(k, 1);
            for (int players = 2; players <= 6; players++) {
                assertTrue(RaidRules.minis(k, players) >= RaidRules.minis(k, players - 1), "never fewer");
                long end = end(k, players);
                assertTrue(Math.abs(end - alone) <= RaidRules.RELEASE_GAP, "about as long, wave " + k + ", " + players);
            }
            assertTrue(RaidRules.minis(k, 2) > RaidRules.minis(k, 1));
            assertEquals(RaidRules.minis(k, RaidRules.CROWD), RaidRules.minis(k, 9), "counted up to CROWD players");
        }
        // Half again for each player more: 3, 5, 6, 8 in the first wave; 6, 9, 12, 15 in the fourth.
        assertEquals(5, RaidRules.minis(1, 2));
        assertEquals(6, RaidRules.minis(1, 3));
        assertEquals(12, RaidRules.minis(4, 3));
        assertEquals(RaidRules.MAX_ALIVE, RaidRules.maxAlive(1));
        assertTrue(RaidRules.maxAlive(3) >= RaidRules.minis(1, 3) && RaidRules.maxAlive(3) > RaidRules.maxAlive(2));
    }

    /** Lets wave {@code k} of {@code players} run: each small one once, in order; the tick its crack opens. */
    private static long end(int k, int players) {
        int out = 0;
        long into = 0;
        for (; !RaidRules.over(into, k, players); into++) {
            int i = RaidRules.release(into, k, players);
            if (i >= 0) {
                assertEquals(out++, i, "in order");
            }
            assertTrue(into < 1000, "it ends");
        }
        assertEquals(RaidRules.minis(k, players), out, "all of them out, wave " + k + ", " + players + " players");
        return into;
    }

    @Test
    void theRunnersPartPassesToWhoeverIsLeftNearestTheHeart() {
        // Alone: in it, they go on; gone, dead or far, the raid fails, as ever.
        assertEquals(0, RaidRules.runner(0, new boolean[]{true}, new double[]{30}));
        assertEquals(-1, RaidRules.runner(0, new boolean[]{false}, new double[]{3}));
        assertEquals(-1, RaidRules.runner(-1, new boolean[]{}, new double[]{}));
        // The runner keeps it while in it, nearer ones or not.
        assertEquals(1, RaidRules.runner(1, new boolean[]{true, true, true}, new double[]{2, 20, 5}));
        // The runner dead: the one in it nearest the heart takes it on, not one gone or far.
        assertEquals(2, RaidRules.runner(1, new boolean[]{true, false, true}, new double[]{9, 1, 4}));
        assertEquals(0, RaidRules.runner(1, new boolean[]{true, false, false}, new double[]{9, 1, 4}));
        // The runner out of the game (not among them): the same.
        assertEquals(1, RaidRules.runner(-1, new boolean[]{true, true}, new double[]{6, 5}));
        // Nobody left: it fails.
        assertEquals(-1, RaidRules.runner(0, new boolean[]{false, false}, new double[]{1, 2}));
    }

    @Test
    void eachFailedRaidMakesTheLairsWavesBiggerAndItsGripAFingerMoreUpToACap() {
        // Never failed: as ever, for any number of players.
        for (int k = 1; k <= 4; k++) {
            for (int players = 1; players <= 4; players++) {
                assertEquals(RaidRules.minis(k, players), RaidRules.minis(k, players, 0));
                assertEquals(RaidRules.maxAlive(players), RaidRules.maxAlive(players, 0));
                for (long into = 0; into < 300; into++) {
                    assertEquals(RaidRules.release(into, k, players), RaidRules.release(into, k, players, 0));
                    assertEquals(RaidRules.over(into, k, players), RaidRules.over(into, k, players, 0));
                }
            }
        }
        assertEquals(0, RaidRules.moreFingers(0));
        // A quarter more a failure: alone, wave 1 of 3 small ones is 4 after one, 5 after two (3.75 and 4.5 rounded).
        assertEquals(4, RaidRules.minis(1, 1, 1));
        assertEquals(5, RaidRules.minis(1, 1, 2));
        assertEquals(6, RaidRules.minis(1, 1, RaidRules.FAILED_MOST));
        assertEquals(RaidRules.minis(1, 1, RaidRules.FAILED_MOST), RaidRules.minis(1, 1, 99), "counted up to FAILED_MOST");
        for (int failed = 1; failed <= 6; failed++) {
            assertTrue(RaidRules.minis(3, 2, failed) >= RaidRules.minis(3, 2, failed - 1), "never fewer");
            assertTrue(RaidRules.maxAlive(1, failed) >= RaidRules.minis(4, 1, failed) - 1, "room for its waves");
            assertTrue(RaidRules.moreFingers(failed) >= RaidRules.moreFingers(failed - 1));
        }
        assertEquals(1, RaidRules.moreFingers(1));
        assertEquals(RaidRules.MORE_FINGERS, RaidRules.moreFingers(99), "a finger a failure up to MORE_FINGERS");
        // Let out as much the quicker: a wave of a lair failed twice ends about when a fresh one's does.
        long fresh = end(1, 1), failed = 0;
        for (long into = 0; !RaidRules.over(into, 1, 1, 2); into++) {
            failed = into + 1;
        }
        assertTrue(Math.abs(failed - fresh) <= RaidRules.RELEASE_GAP, "about as long");
    }

    @Test
    void aMendLetsOneMoreOutAloneAndMoreWithMorePlayers() {
        assertEquals(1, RaidRules.surge(1));
        assertEquals(1, RaidRules.surge(0));
        assertEquals(2, RaidRules.surge(2));
        for (int players = 2; players <= 6; players++) {
            assertTrue(RaidRules.surge(players) >= RaidRules.surge(players - 1));
        }
        assertEquals(RaidRules.surge(RaidRules.CROWD), RaidRules.surge(9));
    }

    @Test
    void theWayOutsSmallOnesFollowTheWavesRuleForPlayers() {
        assertEquals(RaidRules.AMBUSH_MOST, RaidRules.ambushMost(1));
        assertEquals(RaidRules.AMBUSH_EVERY, RaidRules.ambushEvery(1));
        for (int players = 2; players <= 6; players++) {
            assertTrue(RaidRules.ambushMost(players) >= RaidRules.ambushMost(players - 1), "more of them");
            assertTrue(RaidRules.ambushEvery(players) <= RaidRules.ambushEvery(players - 1), "and sooner");
        }
        assertTrue(RaidRules.ambushMost(2) > RaidRules.ambushMost(1));
        assertEquals(RaidRules.ambushMost(RaidRules.CROWD), RaidRules.ambushMost(9));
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
