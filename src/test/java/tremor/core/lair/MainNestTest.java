package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;
import tremor.core.shape.NestStrand;

class MainNestTest {
    @Test
    void noBlockGoesIntoANestsOwnCellButRightBesideItItMay() {
        for (long seed = 1; seed <= 10; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            int nests = 0;
            for (int c = 0; c < shape.chambers.size(); c++) {
                int[] at = MainNest.at(shape, c);
                if (at == null) {
                    continue; // the heart's cave has none
                }
                nests++;
                assertTrue(MainNest.standsIn(shape, at[0], at[1], at[2]), "seed " + seed + " cave " + c);
                for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {1, 0, 1}}) {
                    assertTrue(!MainNest.standsIn(shape, at[0] + d[0], at[1] + d[1], at[2] + d[2]), "beside it: seed " + seed);
                }
            }
            assertTrue(nests > 0, "seed " + seed);
        }
    }

    @Test
    void aStrandCutOffGivesAVineForEveryThreeAndAHalfBlocksOfIt() {
        assertEquals(0, MainNest.vine(0.3));
        assertEquals(1, MainNest.vine(0.5));
        assertEquals(1, MainNest.vine(3.5));
        assertEquals(2, MainNest.vine(7));
        assertEquals(3, MainNest.vine(10));
        assertEquals(6, MainNest.vine(MainNest.LONGEST));
    }

    @Test
    void aSneakingStepUpCloseIsHeardOnTheInBreathAloneAndNoneFartherThanTwoAndAHalfBlocks() {
        assertTrue(MainNest.heard(1.5, 0.2), "up close, the petals clenched: heard");
        assertTrue(MainNest.heard(MainNest.SNEAK, 0.49), "at the edge, the in-breath's last moment");
        assertTrue(!MainNest.heard(1.5, 0.5), "the out-breath begun: not heard");
        assertTrue(!MainNest.heard(1.2, 0.8), "up against it on the out-breath: not heard");
        assertTrue(!MainNest.heard(2.6, 0.2), "beyond 2.5 blocks never, whatever the breath");
    }

    @Test
    void itsAngerHoldsAFiveSecondQuietThenFallsToCalmInSomeHalfAMinute() {
        assertEquals(0.8, MainNest.anger(0.8, 1000, 1000 + MainNest.QUIET), 1e-12, "held through the quiet");
        assertEquals(0.8 - 100 * MainNest.CALMS, MainNest.anger(0.8, 1000, 1000 + MainNest.QUIET + 100), 1e-12);
        assertEquals(0, MainNest.anger(1, 0, MainNest.QUIET + 1 / MainNest.CALMS + 1), 1e-12, "calm from full in some 33 s more");
    }

    @Test
    void aCutStrandGrowsBackAVineALengthAMinuteAndReachesNoFartherTillThen() {
        assertEquals(MainNest.LONGEST, MainNest.grown(-1, 0, 0), 1e-9, "never cut");
        assertEquals(2, MainNest.grown(2, 100, 100), 1e-9, "just cut 2 blocks out");
        assertEquals(2 + MainNest.VINE_EVERY, MainNest.grown(2, 100, 1300), 1e-9, "a minute later");
        assertEquals(MainNest.LONGEST, MainNest.grown(0, 0, 6 * 1200), 1e-9, "full in six minutes from the root");
        PathMap.Cells open = (x, y, z) -> y >= 100;
        NestStrand.Way short5 = MainNest.way(open, new int[]{0, 100, 0}, new int[]{12, 100, 0, 0, 50, 0}, 99);
        assertTrue(short5.length() <= 5.01, "grown 5 blocks back, it stops there: " + short5.length());
        NestStrand.Way full = MainNest.way(open, new int[]{0, 100, 0}, new int[]{12, 100, 0, 0, 200, 0}, 99);
        assertTrue(full.length() > 10, "grown back, it gets there: " + full.length());
    }


    @Test
    void calmItFeelsItsWayStoppingAndGoingOnAngryItGoesSteadierAndFaster() {
        assertEquals(3, 20 * MainNest.outSpeed(0), 1e-9, "blocks a second calm");
        assertEquals(8, 20 * MainNest.outSpeed(1), 1e-9, "at full anger");
        for (long seed : new long[]{1, 77, 12345}) {
            int stops = 0, angryStops = 0;
            for (int t = 0; t < 4000; t++) {
                stops += MainNest.crept(seed, t, t + 1, 1) < 0.05 ? 1 : 0;
                angryStops += MainNest.crept(seed, t, t + 1, MainNest.feels(1)) < 0.05 ? 1 : 0;
            }
            assertTrue(stops > 20, "calm, it stops now and then: " + stops);
            assertTrue(angryStops * 20 < stops, "angry, it hardly ever stops: " + angryStops + " of " + stops);
            assertEquals(1, MainNest.crept(seed, 0, 4000, 1) / 4000, 0.2, "about its pace on the whole");
            assertEquals(1, MainNest.crept(seed, 0, 4000, MainNest.feels(1)) / 4000, 0.1);
            assertEquals(MainNest.crept(seed, 10, 30, 1), MainNest.crept(seed, 10, 20, 1) + MainNest.crept(seed, 20, 30, 1), 1e-9,
                    "a tick's worth the same on the server, a tick at a time, and its clients");
        }
    }

    @Test
    void aSoundNearAStrandOutSendsItOnAFarOneAnotherWhileFewerThanThreeAreOut() {
        int r = MainNest.REST, out = MainNest.OUT, lie = MainNest.LIE, back = MainNest.BACK, hold = MainNest.HOLD,
                cling = MainNest.CLING;
        double[] whole = {MainNest.LONGEST, MainNest.LONGEST, MainNest.LONGEST};
        double far = Double.MAX_VALUE;
        assertEquals(0, MainNest.sent(new double[]{far, far, far}, new int[]{r, r, r}, whole), "the first at rest");
        assertEquals(0, MainNest.sent(new double[]{4.9, far, far}, new int[]{lie, r, r}, whole), "near: sent on");
        assertEquals(1, MainNest.sent(new double[]{5.1, far, far}, new int[]{lie, r, r}, whole), "far: another");
        assertEquals(1, MainNest.sent(new double[]{9, 2, far}, new int[]{out, back, r}, whole), "the nearer of two near");
        assertEquals(0, MainNest.sent(new double[]{7, 9, 8}, new int[]{lie, out, back}, whole), "all out: the nearest on");
        assertEquals(1, MainNest.sent(new double[]{1, 9, 3}, new int[]{hold, out, cling}, whole), "one holding goes nowhere");
        assertEquals(-1, MainNest.sent(new double[]{1, 1, 1}, new int[]{hold, cling, hold}, whole));
        assertEquals(2, MainNest.sent(new double[]{far, far, far}, new int[]{r, r, r}, new double[]{0.5, 3, 20}),
                "the one grown back farthest: a cut one rests while the others go");
    }

    @Test
    void aNestsStrandsToTwoSoundsSideBySideNeverLieOnEachOtherNorOnThemselves() {
        PathMap.Cells open = (x, y, z) -> y >= 100 && y <= 103 && Math.abs(x) <= 8 && Math.abs(z) <= 8;
        int[] at = {0, 100, 0};
        int[] legsA = {6, 100, 1, 0, 200, 0}, legsB = {6, 100, -1, 0, 200, 0};
        NestStrand.Way a = MainNest.way(open, at, legsA, MainNest.seed(5, 0, 0));
        NestStrand.Way b = MainNest.way(open, at, legsB, MainNest.seed(5, 0, 1), MainNest.avoid(at, java.util.List.of(a)));
        java.util.Set<Long> on = a.cells(at, MainNest.FREE, 0);
        on.retainAll(b.cells(at, MainNest.FREE, 0));
        assertTrue(on.isEmpty(), "on each other's cells: " + on.size());
        assertTrue(b.length() > 4, "the second still makes its way: " + b.length());
        // Sent on back past where it came, it keeps off its own cells.
        int[] on2 = {legsA[0], legsA[1], legsA[2], legsA[3], legsA[4], legsA[5], -6, 100, 1, a.index(a.length()), 200, 0};
        java.util.Set<Long> mine = a.cells(at, MainNest.FREE, MainNest.OWN_TIP);
        NestStrand.Way back = MainNest.leg(a, open, at, on2, 1, MainNest.seed(5, 0, 0), MainNest.avoid(at, java.util.List.of(b)));
        java.util.Set<Long> later = back.cells(at, MainNest.FREE, 0);
        int before = mine.size();
        later.removeAll(a.cells(at, 0, 0));
        mine.retainAll(later);
        assertTrue(mine.isEmpty() && before > 0, "on itself: " + mine.size());
    }

    @Test
    void itsWayIsTheSameWorkedOutTwiceAsOnTheServerAndItsClients() {
        PathMap.Cells open = (x, y, z) -> y >= 100 && !(x == 3 && y <= 101 && Math.abs(z) <= 3);
        int[] legs = {8, 100, 0, 0, 200, 0, 0, 100, 7, 120, 200, 0};
        NestStrand.Way a = MainNest.way(open, new int[]{0, 100, 0}, legs, 99), b = MainNest.way(open, new int[]{0, 100, 0}, legs, 99);
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) {
            assertEquals(java.util.Arrays.toString(a.face(i)), java.util.Arrays.toString(b.face(i)));
        }
    }

    @Test
    void theFloorUnderEachMainNestIsTheTopBlockWithinTwoOfItsMiddleNotTheAirNorTheRockBelowNorTheHeartsCave() {
        for (long seed : new long[]{3, 41, 977}) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            int found = 0;
            for (int c = 0; c < shape.chambers.size(); c++) {
                int[] at = MainNest.at(shape, c);
                if (at == null) {
                    continue;
                }
                int x = at[0], y = at[1] - 1, z = at[2];
                if (shape.air(x, y, z) || !shape.air(x, y + 1, z)) {
                    continue; // the way cut its middle; the next one tells
                }
                found++;
                assertTrue(MainNest.under(shape, x, y, z), "its middle's floor, cave " + c + " seed " + seed);
                assertTrue(!MainNest.under(shape, x, y + 1, z), "the air over it");
                assertTrue(!MainNest.under(shape, x, y - 1, z), "the rock below it");
                assertTrue(!MainNest.under(shape, x + MainNest.UNDER + 1, y, z) || nearAnother(shape, c, x + MainNest.UNDER + 1, z),
                        "three across");
            }
            assertTrue(found > 0, "some main nest's middle on its floor, seed " + seed);
        }
    }

    private static boolean nearAnother(LairShape shape, int cave, int x, int z) {
        for (int c = 0; c < shape.chambers.size(); c++) {
            int[] at = c == cave ? null : MainNest.at(shape, c);
            if (at != null && Math.abs(x - at[0]) <= MainNest.UNDER && Math.abs(z - at[2]) <= MainNest.UNDER) {
                return true;
            }
        }
        return false;
    }
}
