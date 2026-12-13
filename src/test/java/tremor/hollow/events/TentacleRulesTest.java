package tremor.hollow.events;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    void tornByTheBlowsDamageAnIronSwordAtOneSwingAWoodenAtTwoAHandAtFive() {
        assertEquals(1, TentacleRules.blows(6), "an iron sword, shears");
        assertEquals(1, TentacleRules.blows(5), "a stone sword");
        assertEquals(2, TentacleRules.blows(4), "a wooden or a golden sword");
        assertEquals(1, TentacleRules.blows(9), "an iron axe");
        assertEquals(5, TentacleRules.blows(1), "a bare hand");
        assertEquals(3, TentacleRules.blows(tremor.core.lair.NestDrag.blow(6, 0, 0.44, false)), "a sword clicked at four a second");
    }

    @Test
    void strokesNearOnePlaceAddUpAndOneElsewhereOpensAWoundOfItsOwn() {
        int[] w = TentacleRules.wound(new int[0], 0.3, 2, 10, 2.5); // a sword's blows, the swing not come back
        w = TentacleRules.wound(w, 0.35, 2, 20, 2.5); // an eighth of a block off: the same wound
        assertEquals(3, w.length);
        assertEquals(20, w[2]);
        assertEquals(-1, TentacleRules.torn(w), 1e-9);
        w = TentacleRules.wound(w, 0.8, 2, 30, 2.5); // over a block off: its own
        assertEquals(6, w.length);
        w = TentacleRules.wound(w, 0.8, 2, 40, 2.5);
        assertEquals(-1, TentacleRules.torn(w), 1e-9, "two blows at each of two places: not torn");
        w = TentacleRules.wound(w, 0.31, 2, 50, 2.5);
        assertEquals(0.3, TentacleRules.torn(w), 1e-9, "the third blow at the first place tears it there");
        int[] hand = new int[0];
        for (int k = 0; k < 4; k++) {
            hand = TentacleRules.wound(hand, 0.5, 1, k, 2.5);
        }
        assertEquals(-1, TentacleRules.torn(hand), 1e-9);
        assertEquals(0.5, TentacleRules.torn(TentacleRules.wound(hand, 0.5, 1, 8, 2.5)), 1e-9);
        // No more than so many wounds: one more stroke deepens the nearest.
        int[] many = new int[0];
        for (int k = 0; k <= TentacleRules.WOUNDS; k++) {
            many = TentacleRules.wound(many, k / (double) TentacleRules.WOUNDS, 1, k, 20);
        }
        assertEquals(3 * TentacleRules.WOUNDS, many.length);
    }

    @Test
    void aRopeSagsIsPulledTautByWhatComesIntoItAndTornItsHalvesHangFromTheirEnds() {
        double[] a = {0, 2, 0}, b = {2.4, 2.6, 0.3};
        StrandRope rope = new StrandRope(a, b, 2.6);
        int mid = rope.n / 2;
        double chordY = 2 + 0.6 * mid / (rope.n - 1.0);
        assertTrue(rope.y[mid] < chordY - 0.1, "it sags: " + (chordY - rope.y[mid]));
        assertTrue(chordY - rope.y[mid] < 0.45, "no deeper than its slack lets it: " + (chordY - rope.y[mid]));
        assertEquals(0, rope.x[0], 0);
        assertEquals(2.4, rope.x[rope.n - 1], 0);
        double restY = rope.y[mid];
        for (int tick = 0; tick < 40; tick++) {
            rope.step(null);
        }
        assertEquals(restY, rope.y[mid], 1e-3, "it hangs still");
        // A wall coming along z pushes whatever of it lies short of it before it.
        double[] wall = {0};
        StrandRope.Keep keep = (r, i, last) -> r.z[i] = Math.max(r.z[i], wall[0] + (r.x[i] > 0.9 && r.x[i] < 1.5 ? 0 : -9));
        double before = -1, slackTill = 0, half = 0;
        for (int tick = 0; tick < 60; tick++) {
            wall[0] = 0.3 + 0.02 * tick;
            rope.step(keep);
            int from = 0, to = 0;
            for (int i = 1; i < rope.n - 1; i++) {
                if (rope.z[i] <= wall[0] + 1e-9 && rope.x[i] > 0.9 && rope.x[i] < 1.5) {
                    from = from == 0 ? i : from;
                    to = i;
                }
            }
            double taut = from == 0 ? -1 : rope.taut(from, to);
            slackTill = taut <= 0 ? wall[0] : slackTill;
            before = taut;
            half = tick == 45 ? taut : half;
        }
        assertTrue(before > half && half > 0, "the farther, the tauter: " + half + ", then " + before);
        assertTrue(slackTill > 0, "slack at first: it gives a little before it holds (till " + slackTill + ")");
        assertTrue(before > TentacleRules.STRETCH, "pushed a block and a half out it is pulled past what it gives: " + before);
        for (int tick = 0; tick < 80; tick++) {
            rope.step(null);
        }
        assertEquals(restY, rope.y[mid], 0.02, "let go, it hangs as before");
        rope.tear(mid);
        for (int tick = 0; tick < 200; tick++) {
            rope.step(null);
        }
        assertTrue(rope.y[mid] < 2 - 0.9 && rope.y[mid + 1] < 2.6 - 0.9, "each half hangs down from its end");
        assertTrue(Math.abs(rope.x[mid] - 0) < 0.3 && Math.abs(rope.x[mid + 1] - 2.4) < 0.3, "under its own end");
    }

    /** Hung over many seeds in a section: all whole nobody passes; tearing the fewest opens it; fewer never do. */
    private static int check(boolean[][] open, int lo, int bottom, String what) {
        int laid = 0;
        for (long seed = 0; seed < 120; seed++) {
            TentacleRules.Thicket t = TentacleRules.layout(open, lo, bottom, seed, 0);
            if (t == null) {
                continue;
            }
            laid++;
            List<TentacleRules.Strand> strands = t.strands();
            int n = strands.size(), all = (1 << n) - 1;
            String at = what + ", seed " + seed;
            assertTrue(n >= TentacleRules.FEWEST && n <= TentacleRules.MOST, at + ": " + n + " strands");
            assertTrue(TentacleRules.stops(open, lo, bottom, strands, all), at + ": all whole, nobody passes");
            assertEquals(t.fewest(), Integer.bitCount(t.cuts()), at);
            assertTrue(t.fewest() >= TentacleRules.CUTS_FEWEST && t.fewest() <= TentacleRules.CUTS_MOST,
                    at + ": " + t.fewest() + " to tear");
            assertTrue(TentacleRules.passes(open, lo, bottom, strands, all & ~t.cuts()), at + ": the fewest torn open it");
            for (int mask = 0; mask <= all; mask++) {
                if (Integer.bitCount(mask) < t.fewest()) {
                    assertTrue(TentacleRules.stops(open, lo, bottom, strands, all & ~mask), at + ": fewer torn (" + mask
                            + ") still stop a player");
                }
            }
            // Held on both walls, slanting both ways, some from the floor or the roof: never all from one side.
            int low = 0, high = 0, ground = 0, rising = 0;
            for (TentacleRules.Strand s : strands) {
                for (int from : new int[]{s.fromA(), s.fromB()}) {
                    low += from == TentacleRules.LOW ? 1 : 0;
                    high += from == TentacleRules.HIGH ? 1 : 0;
                    ground += from == TentacleRules.FLOOR || from == TentacleRules.ROOF ? 1 : 0;
                }
                rising += (s.b()[0] - s.a()[0]) * (s.b()[1] - s.a()[1]) > 0 ? 1 : 0;
            }
            assertTrue(low >= 2 && high >= 2, at + ": held on both walls (" + low + " ends on one, " + high + " on the other)");
            assertTrue(rising >= 2 && n - rising >= 2, at + ": " + rising + " slant down to one side, " + (n - rising) + " to the other");
            assertTrue(ground > 0, at + ": some from the floor or the roof");
            for (TentacleRules.Strand s : strands) {
                double du = Math.abs(s.b()[0] - s.a()[0]), dv = Math.abs(s.b()[1] - s.a()[1]);
                assertTrue(du >= 0.3 && dv >= 0.3, at + ": aslant, neither level nor upright");
                assertTrue(s.fromA() != s.fromB(), at + ": from one face of the rock to another");
                double chord = Math.sqrt(du * du + dv * dv + (s.b()[2] - s.a()[2]) * (s.b()[2] - s.a()[2]));
                assertTrue(s.length() > chord * 1.004 && s.length() < chord * 1.045, at + ": a little longer than its way: it sags");
                assertTrue(s.give() > 0.1 && s.give() < 1.3, at + ": it gives " + s.give());
                double t0 = TentacleRules.clear(strands, strands.indexOf(s), 0);
                assertTrue(t0 >= 0.2 && t0 <= 0.8, at);
            }
            // The same seed, the same strands.
            TentacleRules.Thicket again = TentacleRules.layout(open, lo, bottom, seed, 0);
            assertEquals(n, again.strands().size(), at);
            for (int k = 0; k < n; k++) {
                assertArrayEquals(strands.get(k).line(), again.strands().get(k).line(), at);
            }
        }
        System.out.println("strands: " + what + ": hung at " + laid + " of 120 seeds");
        return laid;
    }

    @Test
    void theWaysOwnTunnelsTwoWideAndOneWideThreeHigh() {
        assertTrue(check(tunnel(2, 3), 0, 64, "2 by 3") >= 100, "hung at nearly every seed");
        assertTrue(check(tunnel(2, 3), -1, 10, "2 by 3 the other way") >= 100);
        assertTrue(check(tunnel(1, 3), 0, 64, "1 by 3") >= 80);
    }

    @Test
    void otherSections() {
        assertTrue(check(tunnel(1, 2), 0, 64, "1 by 2") >= 60);
        assertTrue(check(tunnel(2, 2), 0, 64, "2 by 2") >= 60);
        assertTrue(check(tunnel(3, 3), -1, 64, "3 by 3") >= 60);
        assertTrue(check(tunnel(2, 4), 0, 64, "2 by 4") >= 10);
        boolean[][] step = tunnel(2, 4);
        step[1][0] = false; // the second column's floor a block up
        assertTrue(check(step, 0, 63, "2 wide, a step in the floor") >= 30);
    }

    @Test
    void aTestMayAskHowManyMustBeTorn() {
        for (int only = TentacleRules.CUTS_FEWEST; only <= 3; only++) {
            int laid = 0;
            for (long seed = 0; seed < 60; seed++) {
                TentacleRules.Thicket t = TentacleRules.layout(tunnel(2, 3), 0, 64, seed, only);
                if (t != null) {
                    laid++;
                    assertEquals(only, t.fewest(), "seed " + seed);
                }
            }
            assertTrue(laid >= (only == 2 ? 40 : 3), only + " to tear: hung " + laid + " of 60");
        }
    }

    @Test
    void noStrandsWhereNoPlayerFitsOrTheTunnelIsNoTunnel() {
        assertNull(TentacleRules.layout(tunnel(1, 1), 0, 64, 1, 0), "a crawl hole");
        boolean[][] two = tunnel(1, 5);
        two[0][2] = false; // open below and above a shelf
        assertNull(TentacleRules.layout(two, 0, 64, 1, 0));
        assertNull(TentacleRules.layout(tunnel(5, 3), -2, 64, 1, 0), "too wide for eight");
    }

    @Test
    void nothingHangingANarrowPassStillLetsThrough() {
        assertTrue(TentacleRules.passes(tunnel(1, 2), 0, 64, List.of(), 0));
        assertFalse(TentacleRules.stops(tunnel(1, 2), 0, 64, List.of(), 0));
    }
}
