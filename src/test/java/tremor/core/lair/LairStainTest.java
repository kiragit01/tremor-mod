package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LairStainTest {
    private static final int UP = 1;

    /** How many texels of the ground's top faces within {@code reach} blocks are black at {@code radius}. */
    private static int count(LairStain stain, double radius, double seconds, int reach) {
        int[] rows = new int[16];
        int n = 0;
        for (int x = -reach; x < reach; x++) {
            for (int z = -reach; z < reach; z++) {
                n += stain.mask(stain.face(x, 64, z, UP), radius, seconds, rows, 0);
            }
        }
        return n;
    }

    @Test
    void itSpreadsFromTheMiddleAndDrawsBackTheSameWay() {
        LairStain stain = new LairStain(0.5, 0.5, 7);
        int[] rows = new int[16];
        assertEquals(0, stain.mask(stain.face(0, 64, 0, UP), 0, 0, rows, 0), "nothing at no radius");
        assertEquals(256, stain.mask(stain.face(0, 64, 0, UP), 6, 0, rows, 0), "the middle whole well inside");
        int before = 0;
        for (double r = 1; r <= 24; r += 1) {
            int now = count(stain, r, 3, 34);
            assertTrue(now > before, "more of it at radius " + r);
            before = now;
        }
        // A texel well inside stays black whatever the rim's clock says; one beyond the radius never is.
        for (int tx = -400; tx < 400; tx += 7) {
            double need = stain.need(tx, 1024, 13);
            for (double s = 0; s < 40; s += 4.3) {
                assertTrue(need >= 12 - LairStain.RIM || stain.inked(tx, 1024, 13, 12, s));
                assertTrue(need < 12 || !stain.inked(tx, 1024, 13, 12, s));
            }
        }
    }

    @Test
    void itNeverReachesPastItsReachAndItsFarthestTongueIsItsRadius() {
        for (long seed = 1; seed <= 6; seed++) {
            LairStain stain = new LairStain(100.5, -40.5, seed);
            double radius = 20, reach = LairStain.reach(radius), farthest = 0;
            for (int i = 0; i < 720; i++) {
                double lobe = stain.lobe(2 * Math.PI * i / 720);
                assertTrue(lobe <= 1 + 1e-6 && lobe >= LairStain.LOBE_LEAST - 1e-6, "lobe " + lobe);
                farthest = Math.max(farthest, lobe);
            }
            assertEquals(1, farthest, 1e-3, "the farthest tongue is the radius itself");
            for (int tx = -640; tx < 640; tx += 3) {
                for (int tz = -640; tz < 640; tz += 5) {
                    double d = Math.hypot((tx + 0.5) / 16, (tz + 0.5) / 16);
                    if (d > reach) {
                        assertFalse(stain.inked(tx + 1608, 1024, tz - 648, radius + LairStain.BREATH, 2),
                                "black " + d + " blocks out");
                    }
                }
            }
        }
    }

    @Test
    void itIsNeverADisc() {
        // The farthest black texel along each of many directions differs widely, and by seed.
        for (long seed = 1; seed <= 5; seed++) {
            LairStain stain = new LairStain(0.5, 0.5, seed);
            double least = Double.MAX_VALUE, most = 0;
            for (int i = 0; i < 48; i++) {
                double a = 2 * Math.PI * i / 48, edge = 0;
                for (double d = 0; d < 32; d += 1 / 16.0) {
                    int tx = (int) Math.floor((0.5 + Math.cos(a) * d) * 16), tz = (int) Math.floor((0.5 + Math.sin(a) * d) * 16);
                    if (stain.need(tx, 1024, tz) < 18) {
                        edge = d;
                    }
                }
                least = Math.min(least, edge);
                most = Math.max(most, edge);
            }
            assertTrue(most - least > 5, "seed " + seed + ": its edge from " + least + " to " + most);
            assertTrue(most <= LairStain.reach(18));
        }
        LairStain a = new LairStain(0.5, 0.5, 1), b = new LairStain(0.5, 0.5, 2);
        int differ = 0;
        for (int tx = -300; tx < 300; tx += 11) {
            differ += a.need(tx, 1024, 40) < 14 != b.need(tx, 1024, 40) < 14 ? 1 : 0;
        }
        assertTrue(differ > 2, "two seeds, two shapes");
    }

    @Test
    void theRimComesAndGoesAndTheRadiusBreathes() {
        LairStain stain = new LairStain(0.5, 0.5, 3);
        int changed = 0, steady = 0;
        for (int tx = -330; tx < 330; tx++) {
            double need = stain.need(tx, 1024, 5);
            boolean first = stain.inked(tx, 1024, 5, 14, 0), moved = false;
            for (double s = 1; s < 60; s += 1) {
                moved |= stain.inked(tx, 1024, 5, 14, s) != first;
            }
            if (need < 14 - LairStain.RIM || need >= 14) {
                assertFalse(moved, "only the rim moves");
                steady++;
            } else {
                changed += moved ? 1 : 0;
            }
        }
        assertTrue(changed > 4 && steady > 100, changed + " rim texels came or went");
        double low = 0, high = 0;
        for (double s = 0; s < 120; s += 0.1) {
            double b = stain.breath(s);
            assertTrue(Math.abs(b) <= LairStain.BREATH + 1e-9);
            assertTrue(Math.abs(b - stain.breath(s + 0.05)) < 0.03, "smooth");
            low = Math.min(low, b);
            high = Math.max(high, b);
        }
        assertTrue(high > 0.2 && low < -0.2, "it breathes out and in: " + low + " to " + high);
    }

    @Test
    void theBlackLiesWithinTheSoakedAndTheSoakedWithinTheStain() {
        // The three tones are cut from one face at three radii at the same moment: each must lie inside the next.
        LairStain stain = new LairStain(0.5, 0.5, 5);
        int[] black = new int[16], soaked = new int[16], all = new int[16];
        int some = 0;
        for (int x = -22; x <= 22; x++) {
            for (double s : new double[]{0, 3.3, 7.1}) {
                LairStain.Face face = stain.face(x, 64, 3, UP);
                stain.mask(face, LairRules.black(18), s, black, 0);
                stain.mask(face, LairRules.soaked(18), s, soaked, 0);
                stain.mask(face, 18, s, all, 0);
                for (int row = 0; row < 16; row++) {
                    assertEquals(0, black[row] & ~soaked[row], "black outside the soaked");
                    assertEquals(0, soaked[row] & ~all[row], "soaked outside the stain");
                    some += Integer.bitCount(all[row] & ~soaked[row]) > 0 && Integer.bitCount(soaked[row] & ~black[row]) > 0
                            ? 1 : 0;
                }
            }
        }
        assertTrue(some > 0, "and somewhere all three meet in a row");
    }

    @Test
    void aFaceKnowsWhenItIsWholeOrBareAndRunsOnDownASide() {
        LairStain stain = new LairStain(0.5, 0.5, 9);
        int[] rows = new int[16];
        for (int x = -24; x < 24; x += 3) {
            LairStain.Face face = stain.face(x, 70, 2, UP);
            for (double r : new double[]{4, 10, 16, 22}) {
                int n = stain.mask(face, r, 5, rows, 0);
                assertTrue(!face.whole(r) || n == 256);
                assertTrue(!face.bare(r) || n == 0);
            }
        }
        // The side of a step is black where the top next to it is: the distance is across only.
        LairStain.Face top = stain.face(3, 70, 0, UP), side = stain.face(3, 69, 0, 5);
        assertTrue(stain.mask(top, 12, 0, rows, 0) > 200 && stain.mask(side, 12, 0, rows, 0) > 200);
        assertEquals(0, stain.mask(stain.face(3, 30, 0, 5), 2, 0, rows, 0), "and bare where it has not come");
    }
}
