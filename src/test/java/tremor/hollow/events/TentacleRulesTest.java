package tremor.hollow.events;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TentacleRulesTest {
    /** A plain tunnel {@code wide} columns across, {@code high} rows up. */
    private static boolean[][] tunnel(int wide, int high) {
        boolean[][] open = new boolean[wide][high];
        for (boolean[] column : open) {
            Arrays.fill(column, true);
        }
        return open;
    }

    @Test
    void throughInThreeStrikesWithABladeOrShearsAndEightWithAnythingElse() {
        assertEquals(3, TentacleRules.strikes(true));
        assertEquals(8, TentacleRules.strikes(false));
    }

    /** Laid over many seeds in a section: all standing nobody passes; cutting the fewest opens it; fewer never do. */
    private static int check(boolean[][] open, int lo, int bottom, String what) {
        int laid = 0;
        for (long seed = 0; seed < 120; seed++) {
            TentacleRules.Thicket t = TentacleRules.layout(open, lo, bottom, seed, 0);
            if (t == null) {
                continue;
            }
            laid++;
            List<TentacleRules.Stand> stands = t.stands();
            int n = stands.size(), all = (1 << n) - 1;
            String at = what + ", seed " + seed;
            assertTrue(n >= TentacleRules.FEWEST && n <= TentacleRules.MOST, at + ": " + n + " tentacles");
            assertTrue(TentacleRules.stops(open, lo, bottom, stands, all), at + ": all standing, nobody passes");
            assertEquals(t.fewest(), Integer.bitCount(t.cuts()), at);
            assertTrue(t.fewest() >= TentacleRules.CUTS_FEWEST && t.fewest() <= TentacleRules.CUTS_MOST,
                    at + ": " + t.fewest() + " to cut");
            assertTrue(TentacleRules.passes(open, lo, bottom, stands, all & ~t.cuts()), at + ": the fewest cut open it");
            for (int mask = 0; mask <= all; mask++) {
                if (Integer.bitCount(mask) < t.fewest()) {
                    assertTrue(TentacleRules.stops(open, lo, bottom, stands, all & ~mask), at + ": fewer cut (" + mask
                            + ") still stop a player");
                }
            }
            for (TentacleRules.Stand s : stands) {
                assertTrue(s.cut() > 0.1 && s.cut() < 0.5, at + ": a short stump, " + s.cut());
                assertTrue(s.root() > s.tip(), at + ": thinner to the tip");
            }
            // The same seed, the same tentacles.
            TentacleRules.Thicket again = TentacleRules.layout(open, lo, bottom, seed, 0);
            assertEquals(n, again.stands().size(), at);
            for (int k = 0; k < n; k++) {
                assertArrayEquals(stands.get(k).curve(), again.stands().get(k).curve(), at);
            }
        }
        return laid;
    }

    @Test
    void theWaysOwnTunnelsTwoWideAndOneWideThreeHigh() {
        assertTrue(check(tunnel(2, 3), 0, 64, "2 by 3") >= 100, "laid at nearly every seed");
        assertTrue(check(tunnel(2, 3), -1, 10, "2 by 3 the other way") >= 100);
        assertTrue(check(tunnel(1, 3), 0, 64, "1 by 3") >= 100);
    }

    @Test
    void otherSections() {
        assertTrue(check(tunnel(1, 2), 0, 64, "1 by 2") >= 60);
        assertTrue(check(tunnel(2, 2), 0, 64, "2 by 2") >= 60);
        assertTrue(check(tunnel(3, 3), -1, 64, "3 by 3") >= 60);
        assertTrue(check(tunnel(2, 4), 0, 64, "2 by 4") >= 60);
        boolean[][] step = tunnel(2, 4);
        step[1][0] = false; // the second column's floor a block up
        assertTrue(check(step, 0, 63, "2 wide, a step in the floor") >= 30);
    }

    @Test
    void aTestMayAskHowManyMustBeCut() {
        for (int only = TentacleRules.CUTS_FEWEST; only <= 3; only++) {
            int laid = 0;
            for (long seed = 0; seed < 60; seed++) {
                TentacleRules.Thicket t = TentacleRules.layout(tunnel(2, 3), 0, 64, seed, only);
                if (t != null) {
                    laid++;
                    assertEquals(only, t.fewest(), "seed " + seed);
                }
            }
            assertTrue(laid >= 40, only + " to cut: laid " + laid + " of 60");
        }
    }

    @Test
    void noThicketWhereNoPlayerFitsOrTheTunnelIsNoTunnel() {
        assertNull(TentacleRules.layout(tunnel(1, 1), 0, 64, 1, 0), "a crawl hole");
        boolean[][] two = tunnel(1, 5);
        two[0][2] = false; // open below and above a shelf
        assertNull(TentacleRules.layout(two, 0, 64, 1, 0));
        assertNull(TentacleRules.layout(tunnel(5, 3), -2, 64, 1, 0), "too wide for seven");
    }

    @Test
    void nothingStandingANarrowPassStillLetsThrough() {
        assertTrue(TentacleRules.passes(tunnel(1, 2), 0, 64, List.of(), 0));
        assertFalse(TentacleRules.stops(tunnel(1, 2), 0, 64, List.of(), 0));
        // One post in the middle of a one-wide way: some 0.2 either side of it is not enough.
        TentacleRules.Stand post = TentacleRules.stand(TentacleRules.FLOOR,
                new double[]{0, 64, 0, 0, 64.6, 0, 0, 65.2, 0, 0, 65.8, 0}, TentacleRules.ROOT, TentacleRules.TIP, 0.35);
        assertTrue(TentacleRules.stops(tunnel(1, 2), 0, 64, List.of(post), 1));
        assertFalse(TentacleRules.passes(tunnel(1, 2), 0, 64, List.of(post), 1));
        assertNotNull(post);
    }
}
