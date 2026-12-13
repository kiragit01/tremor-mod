package tremor.hollow.cut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MembraneTest {
    /** A sword's swing comes back in 12.5 ticks: a steady hand strikes every 14. */
    private static final float PACE = 14;

    /** The server takes a player's blows five ticks apart at the closest, as at the nests' parts: weak ones in a hurry never cut sooner. */
    @Test
    void blowsInAHurryAreIgnored() {
        assertFalse(Membrane.tooSoon(null, 100));
        assertTrue(Membrane.tooSoon(100L, 100));
        assertTrue(Membrane.tooSoon(100L, 104));
        assertFalse(Membrane.tooSoon(100L, 105));
    }

    /** A tunnel's section, all of it membrane. */
    private static Membrane membrane(int wide, int high, long seed) {
        return new Membrane(wide, high, (1L << wide * high) - 1, seed, 0);
    }

    private static int open(Membrane m, float now) {
        int count = 0;
        for (boolean o : m.field(now).open) {
            count += o ? 1 : 0;
        }
        return count;
    }

    /** Where a hand strikes to cut from edge {@code side}: by that edge, then a little ahead of where the cut has come to. */
    private static float[] aimFor(Membrane m, int side, float now) {
        float[] tip = m.tip(now);
        if (tip == null) {
            return new float[] {side == 0 ? 2 : side == 1 ? m.w - 3 : m.w / 2f + 0.3f,
                    side == 2 ? 2 : side == 3 ? m.h - 3 : m.h / 2f + 0.3f};
        }
        return new float[] {tip[0] + (side == 0 ? 6 : side == 1 ? -6 : 0), tip[1] + (side == 2 ? 6 : side == 3 ? -6 : 0)};
    }

    /** Full blows from edge {@code side} every {@code pace} ticks from {@code now} on: how many it took to tear (-1: not in {@code most}). */
    private static int cutAcross(Membrane m, int side, float now, int most, float pace) {
        return cutAcross(m, side, now, most, pace, 1);
    }

    /** As above, blows of {@code power} (a fist's: a sixth). */
    private static int cutAcross(Membrane m, int side, float now, int most, float pace, double power) {
        for (int blow = 1; blow <= most; blow++, now += pace) {
            float[] at = aimFor(m, side, now);
            assertEquals(Membrane.Did.CUT, m.hit(at[0], at[1], power, false, 1, now), "blow " + blow);
            if (blow == 1) {
                assertEquals(side, m.side());
            }
            for (int t = 0; t < pace; t++) {
                if (m.tick(now + t) == Membrane.Did.TORN) {
                    return blow;
                }
            }
        }
        return -1;
    }

    /** A fist's swing comes back in 5 ticks: a steady fist strikes every 6. */
    private static final float FIST_PACE = 6;

    @Test
    void aFistTearsItTooOnlyVeryWeakly() {
        for (long seed = 1; seed <= 12; seed++) {
            // A sword's two, three, four (fromAnyEdge...): a fist's sixth of a step a blow, a texel at the least.
            assertEquals(7, cutAcross(membrane(1, 2, seed), 0, 0, 40, FIST_PACE, 1 / 6.0), "seed " + seed + " one wide");
            assertEquals(13, cutAcross(membrane(2, 3, seed), 0, 0, 40, FIST_PACE, 1 / 6.0), "seed " + seed + " two wide");
            assertEquals(20, cutAcross(membrane(5, 2, seed), 1, 0, 40, FIST_PACE, 1 / 6.0), "seed " + seed + " five wide");
        }
    }

    @Test
    void aBladeBitesOnlyNearAnEdge() {
        Membrane m = membrane(2, 3, 5);
        assertEquals(Membrane.Did.DENT, m.hit(16, 24, 1, false, 1, 3));
        assertEquals(3, m.dentAt());
        assertEquals(0, m.cuts().length);
        // In the middle the blade finds nothing to bite on: the flesh gives, and that is all.
        assertEquals(Membrane.Did.DENT, m.hit(16, 24, 1, false, 1, 5));
        assertEquals(0, m.cuts().length);
        assertNull(m.tip(5));
        assertEquals(Membrane.Did.CUT, m.hit(3, 24, 1, false, 1, 7));
        assertEquals(0, m.side());
        assertTrue(m.cuts().length >= 8, m.cuts().length + " texels cut");
    }

    @Test
    void fromAnyEdgeTwoToFourBlowsAlongTheStripTearItOpenByItsWidth() {
        for (long seed = 1; seed <= 12; seed++) {
            // A way two wide and three high: across in three blows, up or down it in four.
            assertEquals(3, cutAcross(membrane(2, 3, seed), 0, 0, 6, PACE), "seed " + seed + " from the left");
            assertEquals(3, cutAcross(membrane(2, 3, seed), 1, 0, 6, PACE), "seed " + seed + " from the right");
            assertEquals(4, cutAcross(membrane(2, 3, seed), 2, 0, 6, PACE), "seed " + seed + " from the floor");
            assertEquals(4, cutAcross(membrane(2, 3, seed), 3, 0, 6, PACE), "seed " + seed + " from the top");
            // One wide: two blows; three, four, five wide: four, never more.
            assertEquals(2, cutAcross(membrane(1, 2, seed), 0, 0, 6, PACE), "seed " + seed + " one wide");
            assertEquals(4, cutAcross(membrane(3, 2, seed), 0, 0, 6, PACE), "seed " + seed + " three wide");
            assertEquals(4, cutAcross(membrane(5, 2, seed), 1, 0, 6, PACE), "seed " + seed + " five wide");
        }
        Membrane m = membrane(2, 3, 3);
        cutAcross(m, 0, 0, 6, PACE);
        assertEquals(3, m.blowsAcross());
        assertEquals(Membrane.Did.NOTHING, m.hit(10, 10, 1, false, 1, 200)); // torn: nothing more
    }

    @Test
    void aBlowOffTheStripOrUnchargedOnlyDents() {
        Membrane m = membrane(2, 3, 8);
        assertEquals(Membrane.Did.CUT, m.hit(2, 30, 1, false, 1, 0));
        float[] tip = m.tip(4);
        assertNotNull(tip);
        int cut = m.cuts().length;
        // Well above the strip, and behind where it began: the flesh gives, the cut goes nowhere.
        assertEquals(Membrane.Did.DENT, m.hit(tip[0] + 4, tip[1] + 16, 1, false, 1, 14));
        assertEquals(Membrane.Did.DENT, m.hit(tip[0] - 9, tip[1], 1, false, 1, 15));
        assertEquals(cut, m.cuts().length);
        // A blow whose swing has hardly come back only knocks; half come back, it carries the cut a short way.
        assertEquals(Membrane.Did.DENT, m.hit(tip[0] + 5, tip[1], 0.05, false, 1, 16));
        assertEquals(Membrane.Did.CUT, m.hit(tip[0] + 5, tip[1], 0.36, false, 1, 18));
        float[] on = m.tip(24);
        assertTrue(on[0] - tip[0] > 2 && on[0] - tip[0] < 6, "half a swing carried it " + (on[0] - tip[0]));
    }

    @Test
    void aPauseWeavesTheCutShutFromWhereItCameToBackAndALongOneLosesIt() {
        Membrane m = membrane(2, 3, 4);
        m.hit(2, 24, 1, false, 1, 0);
        float[] first = m.tip(14);
        m.hit(first[0] + 6, first[1], 1, false, 1, 14);
        float last = 14, start = last + Membrane.WEAVE_AFTER;
        float[] tip = m.tip(last + 6);
        assertTrue(tip[0] > 18, "two blows came to " + tip[0]);
        int weaves = 0;
        for (float t = last; t < start + 60; t++) {
            weaves += m.tick(t) == Membrane.Did.WEAVE ? 1 : 0;
        }
        assertEquals(1, weaves);
        Membrane again = membrane(2, 3, 4);
        again.hit(2, 24, 1, false, 1, 0);
        again.hit(first[0] + 6, first[1], 1, false, 1, 14);
        // Until the weaving begins nothing closes; then the end it came to first, the edge it began at last.
        assertEquals(tip[0], again.tip(start)[0], 0.01);
        float[] closing = again.tip(start + Membrane.KNIT + 6);
        assertTrue(closing[0] < tip[0] - 4 && closing[0] > 4, "woven back to " + closing[0]);
        Membrane.Field f = again.field(start + Membrane.KNIT + 6);
        boolean nearStartOpen = false, nearEndOpen = false;
        for (int v = 14; v < 34; v++) {
            nearStartOpen |= f.open[3 + v * again.w];
            nearEndOpen |= f.open[(int) tip[0] - 1 + v * again.w];
        }
        assertTrue(nearStartOpen && !nearEndOpen);
        // Strands grow across a gap before it shuts.
        boolean strands = false;
        for (float t = start; t < start + 40 && !strands; t++) {
            for (float k : again.field(t).knit) {
                strands |= k > 0;
            }
        }
        assertTrue(strands);
        // A long pause: all of it shut, and what is struck where it was is not carried on; it begins anew by an edge.
        float later = start + 60;
        assertNull(again.tip(later));
        assertEquals(0, open(again, later));
        assertEquals(Membrane.Did.DENT, again.hit(tip[0] - 4, tip[1], 1, false, 1, later));
        assertEquals(Membrane.Did.CUT, again.hit(again.w - 2, 20, 1, false, 1, later + 1));
        assertEquals(1, again.side());
    }

    @Test
    void aBlowWhileItWeavesCarriesOnFromWhereItHasClosedToAndStopsTheWeaving() {
        Membrane m = membrane(2, 3, 6);
        m.hit(2, 24, 1, false, 1, 0);
        float[] first = m.tip(14);
        m.hit(first[0] + 6, first[1], 1, false, 1, 14);
        float before = m.tip(20)[0], late = 14 + Membrane.WEAVE_AFTER + Membrane.KNIT + 5;
        float[] back = m.tip(late);
        assertTrue(back[0] < before - 3);
        int start = 1 + 24 * m.w;
        assertEquals(Membrane.Did.CUT, m.hit(back[0] + 6, back[1], 1, false, 1, late));
        assertTrue(m.healAt(start) >= late + Membrane.WEAVE_AFTER, "the weaving did not stop");
        assertTrue(m.tip(late + 6)[0] > back[0] + 8);
        boolean torn = false;
        for (float now = late + PACE; now < late + 5 * PACE && !torn; now += PACE) {
            float[] at = aimFor(m, 0, now);
            m.hit(at[0], at[1], 1, false, 1, now);
            for (int t = 0; t < PACE; t++) {
                torn |= m.tick(now + t) == Membrane.Did.TORN;
            }
        }
        assertTrue(torn);
    }

    @Test
    void aSlitIsAHairWhenCutGapesInItsMiddleLaterAndNothingPopsAsItWeavesShut() {
        Membrane m = membrane(2, 3, 4);
        m.hit(2, 24, 1, false, 1, 0);
        int cut = m.cuts().length;
        assertTrue(open(m, 3) <= cut + 2, "a fresh slit gapes already: " + open(m, 3) + " of " + cut);
        float[] first = m.tip(14);
        m.hit(first[0] + 6, first[1], 1, false, 1, 14);
        Membrane.Field later = m.field(30);
        int middle = 0, end = 0;
        for (int v = 0; v < m.h; v++) {
            middle += later.open[(int) first[0] + v * m.w] ? 1 : 0;
            end += later.open[(int) m.tip(30)[0] - 1 + v * m.w] ? 1 : 0;
        }
        assertTrue(middle >= 3 && middle > end, "middle " + middle + ", end " + end);
        // The edges swell and come together little by little, and it shuts a few texels a tick at most.
        float[] before = m.field(15).lip.clone();
        boolean[] was = m.field(15).open.clone();
        int wasOpen = open(m, 15);
        for (float t = 15.25f; t < 14 + Membrane.WEAVE_AFTER + 60; t += 0.25f) {
            Membrane.Field f = m.field(t);
            int now = 0;
            for (int i = 0; i < before.length; i++) {
                if (!f.open[i] && !was[i]) {
                    assertTrue(Math.abs(f.lip[i] - before[i]) <= 0.2f, "a lip jumped at " + t + ": " + before[i]
                            + " to " + f.lip[i]);
                }
                before[i] = f.lip[i];
                was[i] = f.open[i];
                now += f.open[i] ? 1 : 0;
            }
            assertTrue(wasOpen - now <= 8, (wasOpen - now) + " texels shut at once at " + t);
            wasOpen = now;
        }
    }

    @Test
    void theTearRunsOutFromTheCutAndLeavesRaggedRemainsRoundTheRim() {
        Membrane m = membrane(2, 3, 6);
        cutAcross(m, 0, 0, 6, PACE);
        assertTrue(m.torn());
        int n = m.w * m.h, atOnce = open(m, m.tornAt()), soon = open(m, m.tornAt() + 4);
        int late = open(m, m.tornAt() + 60);
        assertTrue(atOnce < soon && soon < late, atOnce + " " + soon + " " + late);
        assertTrue(soon < n / 2, "half of it gone in four ticks");
        int stay = n - late;
        assertTrue(stay > n / 12 && stay < n / 3, stay + " texels of remains");
        // The middle of the way is clear, shreds hang from the top.
        Membrane.Field field = m.field(m.tornAt() + 60);
        for (int v = 4; v < 30; v++) {
            for (int u = 8; u < 24; u++) {
                assertTrue(field.open[u + v * m.w], "flesh left in the way at " + u + " " + v);
            }
        }
        int hanging = 0;
        for (int u = 0; u < m.w; u++) {
            hanging += field.open[u + (m.h - 3) * m.w] ? 0 : 1;
        }
        assertTrue(hanging > m.w / 2);
    }

    @Test
    void whatTheTearLeavesHangsLongOnlyByTheWallsWhateverTheWay() {
        for (int[] size : new int[][] {{2, 3}, {2, 2}, {3, 3}, {1, 2}}) {
            for (long seed = 1; seed <= 12; seed++) {
                Membrane m = membrane(size[0], size[1], seed);
                cutAcross(m, 0, 0, 6, PACE);
                Membrane.Field field = m.field(m.tornAt() + 60);
                for (int u = 0; u < m.w; u++) {
                    int top = u + (m.h - 1) * m.w, hanging = 0;
                    while (hanging < m.h && !field.open[top - hanging * m.w]) {
                        hanging++;
                    }
                    int byWall = Math.min(m.toEdge(top, 0), m.toEdge(top, 1));
                    assertTrue(byWall < 5 // the stubs along the walls stand there from the floor up
                                    || hanging <= Membrane.FRINGE + Math.max(0, Membrane.HUG - byWall),
                            size[0] + " by " + size[1] + ", seed " + seed + ": " + hanging + " texels hang at " + u);
                }
            }
        }
    }

    @Test
    void theOtherLookLeavesTheFleshPartedLikeCurtainsWithAGapToStepThrough() {
        for (long seed = 1; seed <= 12; seed++) {
            Membrane m = new Membrane(2, 3, 0b111111, seed, 1);
            cutAcross(m, 3, 0, 6, PACE);
            Membrane.Field field = m.field(m.tornAt() + 60);
            for (int v = 0; v < 36; v++) { // the gap: a player's width at least, from the floor to over the head
                int gap = 0;
                for (int u = 0; u < m.w; u++) {
                    gap += field.open[u + v * m.w] ? 1 : 0;
                }
                assertTrue(gap >= 10, "seed " + seed + ": a gap of " + gap + " texels at " + v);
            }
            int high = 0, low = 0;
            for (int u = 0; u < m.w; u++) {
                high += field.open[u + 40 * m.w] ? 0 : 1;
                low += field.open[u + 3 * m.w] ? 0 : 1;
            }
            assertTrue(high > low && high >= 12, "seed " + seed + ": " + high + " texels of flesh up, " + low + " down");
            assertFalse(field.open[20 * m.w] && field.open[m.w - 1 + 20 * m.w], "seed " + seed + ": nothing at the sides");
        }
    }

    @Test
    void theOtherSidesCopyShowsTheSame() {
        Membrane m = membrane(2, 3, 7);
        m.hit(2, 24, 1, false, 1, 0);
        float[] first = m.tip(14);
        m.hit(first[0] + 6, first[1], 1, true, 1, 14);
        Membrane copy = membrane(2, 3, 7);
        int[] cuts = m.cuts();
        float[] cutAts = new float[cuts.length], healAts = new float[cuts.length];
        for (int k = 0; k < cuts.length; k++) {
            cutAts[k] = m.cutAt(cuts[k]);
            healAts[k] = m.healAt(cuts[k]);
        }
        copy.sync(cuts, cutAts, healAts, m.tornAt(), m.dentU(), m.dentV(), m.dentAt(), m.dentPush());
        for (float t : new float[] {16, 30, 14 + Membrane.WEAVE_AFTER + 12, 120}) {
            Membrane.Field a = m.field(t), b = copy.field(t);
            boolean[] open = a.open.clone();
            float[] knit = a.knit.clone();
            for (int i = 0; i < open.length; i++) {
                assertEquals(open[i], b.open[i], "texel " + i + " at " + t);
                assertEquals(knit[i], b.knit[i], "texel " + i + " at " + t);
            }
        }
    }

    @Test
    void aLookMeetsTheMembraneWhereItIsAimed() {
        double[] corner = {10, 64, -3};
        for (boolean alongX : new boolean[] {true, false}) {
            double[] at = alongX ? new double[] {10 + 20 / 16.0, 64 + 30 / 16.0, -2.5}
                    : new double[] {10.5, 64 + 30 / 16.0, -3 + 20 / 16.0};
            double[] eye = alongX ? new double[] {11, 65.6, -5.5} : new double[] {13, 65.6, -2.6};
            double[] look = {at[0] - eye[0], at[1] - eye[1], at[2] - eye[2]};
            float[] aim = Membrane.aim(corner, alongX, eye, look);
            assertNotNull(aim);
            assertEquals(20, aim[0], 1e-3);
            assertEquals(30, aim[1], 1e-3);
            assertNull(Membrane.aim(corner, alongX, eye, new double[] {-look[0], -look[1], -look[2]}));
        }
    }

    @Test
    void noBlockGoesIntoTheCellsAMembraneStandsAcross() {
        // Three wide, two high along x at z 5, from (10, 64, 5); the top right cell left out (rock there).
        long cells = 0b011_111;
        assertTrue(Membrane.covers(10, 64, 5, true, 3, 2, cells, 10, 64, 5));
        assertTrue(Membrane.covers(10, 64, 5, true, 3, 2, cells, 12, 64, 5));
        assertTrue(Membrane.covers(10, 64, 5, true, 3, 2, cells, 11, 65, 5));
        assertFalse(Membrane.covers(10, 64, 5, true, 3, 2, cells, 12, 65, 5), "a cell not of it");
        assertFalse(Membrane.covers(10, 64, 5, true, 3, 2, cells, 11, 64, 6), "beside it along the way");
        assertFalse(Membrane.covers(10, 64, 5, true, 3, 2, cells, 13, 64, 5), "past its side");
        assertFalse(Membrane.covers(10, 64, 5, true, 3, 2, cells, 11, 66, 5), "over it");
        // The same along z at x 7.
        assertTrue(Membrane.covers(7, 64, 3, false, 3, 2, cells, 7, 65, 4));
        assertFalse(Membrane.covers(7, 64, 3, false, 3, 2, cells, 8, 65, 4));
    }
}
