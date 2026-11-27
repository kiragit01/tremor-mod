package tremor.hollow.cut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MembraneTest {
    /** A tunnel's section: two wide, three high, all of it membrane. */
    private static Membrane membrane(Membrane.Way way, long seed) {
        return new Membrane(2, 3, 0b111111, seed, way, 0);
    }

    private static int open(Membrane m, float now) {
        int count = 0;
        for (boolean o : m.field(now).open) {
            count += o ? 1 : 0;
        }
        return count;
    }

    @Test
    void aFistOnlyDentsAndABladeOutsideHackingCutsNothingByABlow() {
        Membrane hack = membrane(Membrane.Way.HACK, 5);
        assertEquals(Membrane.Did.DENT, hack.hit(16, 24, false, false, 1, 3));
        assertEquals(3, hack.dentAt());
        assertEquals(0, hack.cuts().length);
        // A blade put to a membrane that is not hacked goes in, it does not knock; a fist dents that one too.
        Membrane sweep = membrane(Membrane.Way.SWEEP, 5);
        assertEquals(Membrane.Did.NOTHING, sweep.hit(16, 24, true, false, 1, 3));
        assertEquals(Membrane.Did.DENT, sweep.hit(16, 24, false, false, 1, 3));
        assertEquals(0, sweep.cuts().length);
    }

    @Test
    void aGashGrowsOverTicksAndGashesThatMeetFromEdgeToEdgeTearItOpen() {
        for (long seed = 1; seed <= 20; seed++) {
            Membrane one = membrane(Membrane.Way.HACK, seed);
            assertEquals(Membrane.Did.CUT, one.hit(16, 24, true, false, 1, 0));
            int total = one.cuts().length;
            assertTrue(total >= 10 && total <= 28, "a gash of " + total + " texels");
            // Not all at once: a texel or so on the tick of the blow, the whole of it a few ticks on.
            assertTrue(open(one, 0) <= 2, "seed " + seed + ": " + open(one, 0) + " open at once");
            assertTrue(open(one, 1) > open(one, 0) && open(one, 1) < total);
            assertTrue(open(one, 6) >= total);
            Membrane m = membrane(Membrane.Way.HACK, seed);
            m.hit(1, 24, true, false, 1, 0);
            float now = 0;
            boolean torn = false;
            for (float u : new float[] {9, 17, 25, 31}) {
                assertFalse(torn && u < 25, "seed " + seed + ": torn before the gashes crossed");
                now += 6;
                m.hit(u, 24, true, false, 1, now);
                for (int t = 0; t < 6; t++) {
                    torn |= m.tick(now + t) == Membrane.Did.TORN;
                }
            }
            assertTrue(torn && m.torn(), "seed " + seed + ": gashes from edge to edge did not tear it");
            assertEquals(Membrane.Did.NOTHING, m.hit(10, 10, true, false, 1, now + 20));
        }
    }

    @Test
    void gashesThatDoNotMeetTearNothing() {
        Membrane m = membrane(Membrane.Way.HACK, 3);
        m.hit(4, 40, true, true, 1, 0);
        m.hit(26, 8, true, true, 1, 2);
        for (int t = 0; t < 40; t++) {
            assertEquals(Membrane.Did.NOTHING, m.tick(t));
        }
        assertFalse(m.torn());
    }

    @Test
    void theVeinRunsFromEdgeToEdgeWithoutGapsAndIsRagged() {
        for (long seed = 1; seed <= 30; seed++) {
            Membrane m = membrane(Membrane.Way.VEIN, seed);
            int[] vein = m.veinTexels();
            assertTrue(vein.length >= m.w - 1, "seed " + seed + ": " + vein.length);
            int turns = 0;
            for (int k = 1; k < vein.length; k++) {
                int du = vein[k] % m.w - vein[k - 1] % m.w, dv = vein[k] / m.w - vein[k - 1] / m.w;
                assertTrue(Math.max(Math.abs(du), Math.abs(dv)) == 1, "seed " + seed + ": a gap at " + k);
                if (k > 1) {
                    int pu = vein[k - 1] % m.w - vein[k - 2] % m.w, pv = vein[k - 1] / m.w - vein[k - 2] / m.w;
                    turns += pu != du || pv != dv ? 1 : 0;
                }
            }
            assertTrue(turns >= 6, "seed " + seed + ": not ragged, " + turns + " turns");
            int a = vein[0], b = vein[vein.length - 1];
            boolean sides = a % m.w == 0 && b % m.w == m.w - 1, ends = a / m.w == m.h - 1 && b / m.w == 0;
            assertTrue(sides || ends, "seed " + seed + ": not from edge to edge");
            assertEquals(vein.length, membrane(Membrane.Way.VEIN, seed).veinTexels().length); // the same on both sides
        }
    }

    /** Leads the blade along the vein from {@code now} on, aiming two texels ahead of the cut, until it tears. */
    private static float lead(Membrane m, float now, boolean fromEnd) {
        int[] vein = m.veinTexels();
        for (int t = 0; t < 400 && !m.torn(); t++, now++) {
            int k = Math.min(vein.length - 1, Math.max(0, (int) m.head()) + 2);
            int i = vein[fromEnd ? vein.length - 1 - k : k];
            m.drag(i % m.w + 0.5f, i / m.w + 0.5f, now);
        }
        return now;
    }

    @Test
    void theBladeLedAlongTheVeinFromEitherEndCutsItNoFasterThanItCutsAndTearsItOpenAtTheEnd() {
        for (boolean fromEnd : new boolean[] {false, true}) {
            Membrane m = membrane(Membrane.Way.VEIN, 7);
            int n = m.veinTexels().length;
            // Aimed at its middle the blade does not go in.
            int mid = m.veinTexels()[n / 2];
            assertEquals(Membrane.Did.NOTHING, m.drag(mid % m.w + 0.5f, mid / m.w + 0.5f, 0));
            assertEquals(-1, m.head());
            float done = lead(m, 1, fromEnd);
            assertTrue(m.torn());
            assertEquals(fromEnd, m.fromEnd());
            assertTrue(done - 1 >= n / Membrane.LEAD - 2, "cut " + n + " texels in " + (done - 1) + " ticks");
        }
    }

    @Test
    void offTheVeinTheBladeSticksAndTheLastOfTheSlitClosesUp() {
        Membrane m = membrane(Membrane.Way.VEIN, 7);
        int[] vein = m.veinTexels();
        float now = 0;
        while (m.head() < 24) {
            int i = vein[Math.max(0, (int) m.head()) + 2];
            m.drag(i % m.w + 0.5f, i / m.w + 0.5f, now++);
        }
        float before = m.head();
        int cut = open(m, now);
        // Off it for a moment only: nothing lost.
        for (int t = 0; t < Membrane.OFF; t++) {
            assertEquals(Membrane.Did.NOTHING, m.drag(-20, -20, now++));
        }
        int i = vein[(int) m.head() + 1];
        assertEquals(Membrane.Did.CUT, m.drag(i % m.w + 0.5f, i / m.w + 0.5f, now++));
        // Off it for longer: a slip.
        Membrane.Did did = Membrane.Did.NOTHING;
        for (int t = 0; t <= Membrane.OFF && did != Membrane.Did.SLIP; t++) {
            did = m.drag(-20, -20, now++);
        }
        assertEquals(Membrane.Did.SLIP, did);
        assertEquals(now - 1, m.slipAt());
        assertTrue(m.head() <= before - 8, "the head went back from " + before + " to " + m.head());
        // The blade is held a moment, on the vein or not; the closed part is flesh again, shut one texel after another.
        int i2 = vein[(int) m.head() + 1];
        assertEquals(Membrane.Did.NOTHING, m.drag(i2 % m.w + 0.5f, i2 / m.w + 0.5f, now));
        int closing = 0;
        for (int k = (int) m.head(); k < (int) before; k++) {
            closing += m.healAt(vein[k]) > now + 1 ? 1 : 0;
        }
        assertTrue(closing >= 5, "the slit shut at once");
        assertTrue(open(m, now + 20) < cut);
        assertFalse(m.field(now + 20).open[vein[(int) m.head() + 3]]);
        // And it is cut again from where it closed to.
        lead(m, m.stuckUntil(), false);
        assertTrue(m.torn());
    }

    @Test
    void aSweepAcrossInOneGoTearsItOpenAndASlowOneHealsBehindTheBlade() {
        Membrane quick = membrane(Membrane.Way.SWEEP, 9);
        float now = 0;
        Membrane.Did did = Membrane.Did.NOTHING;
        for (float u = -2; u <= 36 && did != Membrane.Did.TORN; u += 1.5f, now++) {
            quick.drag(u, 24, now);
            did = quick.tick(now);
        }
        assertEquals(Membrane.Did.TORN, did);
        assertTrue(now <= Membrane.HEAL, "torn after " + now + " ticks");

        Membrane slow = membrane(Membrane.Way.SWEEP, 9);
        now = 0;
        for (float u = -2; u <= 36; u += 0.5f, now++) {
            slow.drag(u, 24, now);
            assertEquals(Membrane.Did.NOTHING, slow.tick(now));
        }
        assertFalse(slow.torn());
        Membrane.Field field = slow.field(now);
        boolean startShut = true, endOpen = false;
        for (int v = 0; v < slow.h; v++) {
            startShut &= !field.open[2 + v * slow.w];
            endOpen |= field.open[slow.w - 2 + v * slow.w];
        }
        assertTrue(startShut && endOpen, "the slit heals from its start");
        // The blade no faster than it rips: a flick across leaves it behind.
        Membrane flick = membrane(Membrane.Way.SWEEP, 9);
        flick.drag(1, 24, 0);
        flick.drag(31, 24, 1);
        boolean far = false;
        for (int v = 0; v < flick.h; v++) {
            far |= flick.cutAt(10 + v * flick.w) != Membrane.NEVER;
        }
        assertFalse(far);
    }

    @Test
    void aSlitIsAHairWhenCutGapesInItsMiddleLaterAndNothingPops() {
        Membrane m = membrane(Membrane.Way.SWEEP, 4);
        float now = 0;
        for (float u = 3; u <= 29; u += 1.5f, now++) {
            m.drag(u, 24, now);
            if (now == 4) {
                int cut = m.cuts().length;
                assertTrue(open(m, now) <= cut + 2, "a fresh slit gapes already: " + open(m, now) + " of " + cut);
            }
        }
        Membrane.Field later = m.field(now + 12);
        int middle = 0, end = 0;
        for (int v = 0; v < m.h; v++) {
            middle += later.open[16 + v * m.w] ? 1 : 0;
            end += later.open[4 + v * m.w] ? 1 : 0;
        }
        assertTrue(middle >= 3 && middle > end, "middle " + middle + ", end " + end);
        // The edges swell little by little: no lip jumps between two frames.
        float[] before = m.field(now).lip.clone();
        boolean[] was = m.field(now).open.clone();
        for (float t = now + 0.25f; t < now + 30; t += 0.25f) {
            Membrane.Field f = m.field(t);
            for (int i = 0; i < before.length; i++) {
                if (!f.open[i] && !was[i]) {
                    assertTrue(Math.abs(f.lip[i] - before[i]) <= 0.2f, "a lip jumped at " + t + ": " + before[i]
                            + " to " + f.lip[i]);
                }
                before[i] = f.lip[i];
                was[i] = f.open[i];
            }
        }
    }

    @Test
    void theTearRunsOutFromTheCutAndLeavesRaggedRemainsRoundTheRim() {
        Membrane m = membrane(Membrane.Way.SWEEP, 6);
        float now = 0;
        while (!m.torn()) {
            m.drag(-2 + now * 1.5f, 24, now);
            m.tick(now++);
        }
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
    void theOtherLookLeavesTheFleshPartedLikeCurtainsWithAGapToStepThrough() {
        for (long seed = 1; seed <= 12; seed++) {
            Membrane m = new Membrane(2, 3, 0b111111, seed, Membrane.Way.SWEEP, 1);
            float now = 0;
            while (!m.torn()) {
                m.drag(-2 + now * 1.5f, 24, now);
                m.tick(now++);
            }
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
        Membrane m = membrane(Membrane.Way.VEIN, 7);
        float now = lead(m, 0, false);
        Membrane copy = membrane(Membrane.Way.VEIN, 7);
        int[] cuts = m.cuts();
        float[] cutAts = new float[cuts.length], healAts = new float[cuts.length];
        for (int k = 0; k < cuts.length; k++) {
            cutAts[k] = m.cutAt(cuts[k]);
            healAts[k] = m.healAt(cuts[k]);
        }
        copy.sync(cuts, cutAts, healAts, m.tornAt(), m.head(), m.fromEnd(), m.slipAt(), m.stuckUntil(), m.dentU(),
                m.dentV(), m.dentAt(), m.dentPush());
        for (float t : new float[] {now, now + 3, now + 40}) {
            boolean[] a = m.field(t).open.clone();
            boolean[] b = copy.field(t).open;
            for (int i = 0; i < a.length; i++) {
                assertEquals(a[i], b[i], "texel " + i + " at " + t);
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
}
