package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.shape.BumpParams;

class MassTest {
    @Test
    void oneOfMassOneIsAsConfigured() {
        BumpParams base = BumpParams.defaults();
        BumpParams shape = Mass.shape(base, 1);
        assertEquals(base.amplitude(), shape.amplitude(), 1e-9);
        assertEquals(base.sigmaSide(), shape.sigmaSide(), 1e-9);
        assertEquals(base.trailLag(), shape.trailLag(), 1e-9);
        assertEquals(1, Mass.speedScale(1), 1e-9);
    }

    @Test
    void heightBySquareRootLengthsByCubeRootSpeedByFourthRoot() {
        assertEquals(2 * 2, Mass.height(2, 4), 1e-9);
        assertEquals(2, Mass.lengthScale(8), 1e-9);
        assertEquals(0.5, Mass.speedScale(16), 1e-9);
        assertEquals(0.5, Mass.heavyScale(16), 1e-9);
        assertEquals(1 / Math.sqrt(Math.sqrt(2)), Mass.heavyScale(2), 1e-9);
        BumpParams nine = Mass.shape(BumpParams.defaults(), 9);
        assertEquals(6, nine.amplitude(), 1e-9);
        assertEquals(2.2 * Math.cbrt(9), nine.sigmaSide(), 1e-9);
        assertEquals(BumpParams.defaults().trailDepth(), nine.trailDepth(), 1e-9, "relative factors kept");
    }

    @Test
    void belowHugeAMergedOneCrawlsAsFastAsOne() {
        assertEquals(1, Mass.speedScale(2), 1e-9);
        assertEquals(1, Mass.speedScale(3), 1e-9);
        assertEquals(1, Mass.speedScale(3.9), 1e-9, "while it grows to huge");
        assertEquals(1 / Math.sqrt(2), Mass.speedScale(Mass.HUGE), 1e-9, "the huge one as before");
    }

    @Test
    void neverHigherThanEightBlocks() {
        assertEquals(Mass.MAX_HEIGHT, Mass.height(2, 100), 1e-9);
        assertEquals(Mass.MAX_HEIGHT, Mass.height(3, 9), 1e-9);
    }

    @Test
    void shrinkingToNothingTheHeightGoesAndAShapeStays() {
        BumpParams none = Mass.shape(BumpParams.defaults(), 0);
        assertEquals(0, none.amplitude(), 1e-9);
        assertTrue(none.sigmaFront() > 0 && none.sigmaSide() > 0);
        assertEquals(1, Mass.speedScale(0.2), 1e-9, "a hill still growing crawls no faster than one of mass 1");
    }

    @Test
    void twoHuntingTheSamePlayerNearEachOtherJoin() {
        String p = "player", q = "other";
        assertTrue(Mass.joinsByItself(Stage.HUNTING, p, 1, Stage.AWAKENING, p, 1, 16));
        assertFalse(Mass.joinsByItself(Stage.HUNTING, p, 1, Stage.HUNTING, p, 1, 16.5), "too far");
        assertFalse(Mass.joinsByItself(Stage.ALERT, p, 1, Stage.HUNTING, p, 1, 5), "one only alert");
        assertFalse(Mass.joinsByItself(Stage.HUNTING, p, 1, Stage.HUNTING, q, 1, 5), "after different players");
        assertFalse(Mass.joinsByItself(Stage.HUNTING, null, 1, Stage.HUNTING, null, 1, 5), "after nobody");
        assertTrue(Mass.joinsByItself(Stage.HUNTING, p, 4, Stage.HUNTING, p, 5, 5));
        assertFalse(Mass.joinsByItself(Stage.HUNTING, p, 5, Stage.HUNTING, p, 5, 5), "heavier than nine");
        assertTrue(Mass.wouldJoin(Stage.HUNTING, p, 1, Stage.HUNTING, p, 1), "however far");
    }

    @Test
    void twoGoingToEachOtherSlowDownAsTheyNear() {
        assertEquals(Mass.MEET_SPEED, Mass.meetingSpeed(6, 6.6), 1e-9);
        assertEquals(Mass.MEET_SPEED, Mass.meetingSpeed(6.6, 6.6), 1e-9);
        assertTrue(Mass.meetingSpeed(10, 6.6) < Mass.meetingSpeed(16, 6.6));
        assertTrue(Mass.meetingSpeed(30, 6.6) > 10, "from far off the speed of its stage is the limit");
    }

    @Test
    void theHeavierKeepsThenTheOlder() {
        assertTrue(Mass.firstKeeps(3, 9, 1, 2));
        assertFalse(Mass.firstKeeps(1, 2, 3, 9));
        assertTrue(Mass.firstKeeps(2, 4, 2, 7));
        assertFalse(Mass.firstKeeps(2, 7, 2, 4));
    }

    @Test
    void theNearestTwoJoinFirst() {
        assertArrayEquals(new int[]{1, 2}, Mass.nearestPair(new double[][]{{0, 0}, {20, 0}, {24, 3}, {-15, 0}}));
        assertNull(Mass.nearestPair(new double[][]{{0, 0}}));
    }

    @Test
    void aTremorDividesIntoHalvesKeepingTheBigger() {
        assertArrayEquals(new int[]{5, 4}, Mass.halves(9));
        assertArrayEquals(new int[]{1, 1}, Mass.halves(2));
        assertArrayEquals(new int[]{2, 1}, Mass.halves(3));
    }

    @Test
    void theHalfCrawlsAwayToASideNeverStraightOn() {
        // Heading +x: its sides are -z (left) and +z (right).
        double[] left = Mass.away(10, 20, 1, 0, 2, 0.2, 0, 0.5);
        assertEquals(10, left[0], 1e-9);
        assertEquals(20 - Mass.AWAY_SIDES * 2, left[1], 1e-9);
        double[] right = Mass.away(10, 20, 1, 0, 2, 0.8, 1, 0.5);
        assertEquals(20 + Mass.AWAY_SIDES * 2 + Mass.AWAY_MORE, right[1], 1e-9);
        for (double turn = 0; turn <= 1; turn += 0.25) {
            double[] to = Mass.away(0, 0, 1, 0, 2, 0.9, 0.5, turn);
            double sideways = Math.abs(to[1]) / Math.hypot(to[0], to[1]);
            assertTrue(sideways >= Math.cos(Mass.AWAY_TURN) - 1e-9, "more to the side than ahead or behind");
        }
    }

    @Test
    void oneTremorIsSmoothEveryJoinedHeapTorn() {
        BumpParams base = BumpParams.defaults();
        assertEquals(0, Mass.shape(base, 0.5).ragged(), 0);
        assertEquals(0, Mass.shape(base, 1).ragged(), 0);
        assertEquals(0, Mass.shape(base, Mass.SMOOTH_MASS).ragged(), 0);
        assertEquals(1, Mass.shape(base, 2).ragged(), 0, "torn from the first joining");
        assertEquals(1, Mass.shape(base, Mass.TORN_MASS).ragged(), 0);
        assertEquals(1, Mass.shape(base, 20).ragged(), 0);
        double before = 0;
        for (double mass = 0; mass <= 20; mass += 0.05) {
            double ragged = Mass.ragged(mass);
            // Never at once: the mass itself eases over a second or two, and the tearing with it.
            assertTrue(ragged >= before && ragged - before < 0.08, "it tears as it grows, at mass " + mass);
            before = ragged;
        }
    }

    @Test
    void easedStartsAndEndsGentlyAndStaysInside() {

        assertEquals(1, Mass.eased(1, 3, -1), 1e-9);
        assertEquals(1, Mass.eased(1, 3, 0), 1e-9);
        assertEquals(2, Mass.eased(1, 3, 0.5), 1e-9);
        assertEquals(3, Mass.eased(1, 3, 1), 1e-9);
        assertEquals(3, Mass.eased(1, 3, 2), 1e-9);
        double first = Mass.eased(0, 1, 0.025), middle = Mass.eased(0, 1, 0.5) - Mass.eased(0, 1, 0.475);
        assertTrue(first < middle / 10, "the first step is far smaller than one in the middle");
        double previous = 1;
        for (int i = 0; i <= 40; i++) {
            double m = Mass.eased(1, 0, i / 40.0);
            assertTrue(m <= previous + 1e-12 && m >= 0);
            previous = m;
        }
    }
}
