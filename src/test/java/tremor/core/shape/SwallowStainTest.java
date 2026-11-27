package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SwallowStainTest {
    private static final double FX = 0.5, FZ = 0.5;

    private static int count(int x, int y, int z, int f, double s, double share) {
        return SwallowStain.mask(x, y, z, f, s, FX, FZ, share, new int[16], 0);
    }

    @Test
    void itSpreadsFromTheFeetCoversWithinItsRimAndDrawsBack() {
        assertEquals(0, count(0, 64, 0, 1, 0, 1), "nothing at first");
        assertTrue(count(0, 64, 0, 1, 0.3, 1) > 128, "the feet first");
        assertEquals(0, count(3, 64, 0, 1, 0.3, 1), "not yet farther out");
        for (int f = 1; f < 6; f++) {
            assertEquals(256, count(0, 64, 0, f, 5, 1), "covered at the feet, face " + f);
        }
        assertEquals(0, count(7, 64, 0, 1, 5, 1), "nothing past its reach");
        assertEquals(0, count(0, 64, 0, 1, 5, 0), "drawn back at the end");
        assertTrue(count(2, 64, 0, 1, 5, 0.3) < count(2, 64, 0, 1, 5, 1), "the outer part goes first");
    }

    /** No texel is black farther from the feet than {@link SwallowStain#reach} says, at any time, spreading or drawn back. */
    @Test
    void nothingIsBlackPastItsReachNow() {
        int black = 0;
        for (double[] feet : new double[][]{{FX, FZ}, {3.71, -8.23}, {-120.06, 41.9}}) {
            for (double s : new double[]{0, 0.05, 0.2, 0.44, 0.86, 1.5, 2.5, 6}) {
                for (double share : new double[]{1, 0.6, 0.2}) {
                    double reach = SwallowStain.reach(s, share);
                    for (int tx = (int) Math.floor(feet[0] * 16) - 140; tx <= feet[0] * 16 + 140; tx += 3) {
                        for (int tz = (int) Math.floor(feet[1] * 16) - 140; tz <= feet[1] * 16 + 140; tz += 3) {
                            if (SwallowStain.inked(tx, 1024 + (tx & 7), tz, s, feet[0], feet[1], share)) {
                                black++;
                                double d = Math.hypot((tx + 0.5) / 16 - feet[0], (tz + 0.5) / 16 - feet[1]);
                                assertTrue(d <= reach, "black at " + d + " past " + reach + " at " + s + " s");
                            }
                        }
                    }
                }
            }
        }
        assertTrue(black > 10000, "black texels " + black);
    }

    @Test
    void noBlockGridShowsAtTheFront() {
        // Half way out, the texels along a block edge agree with their neighbours across it as often as within a block.
        int across = 0, within = 0, n = 0;
        for (int z = -3; z <= 3; z++) {
            for (int x = 0; x <= 2; x++) {
                int[] a = new int[16], b = new int[16];
                SwallowStain.mask(x, 64, z, 1, 0.75, FX, FZ, 1, a, 0);
                SwallowStain.mask(x + 1, 64, z, 1, 0.75, FX, FZ, 1, b, 0);
                for (int u = 0; u < 16; u++) {
                    // UP: v runs along x, so row 15 meets row 0 of the next block.
                    across += ((a[15] ^ b[0]) >> u & 1) == 0 ? 1 : 0;
                    within += ((a[7] ^ a[8]) >> u & 1) == 0 ? 1 : 0;
                    n++;
                }
            }
        }
        assertTrue(Math.abs(across - within) < 0.08 * n, "across " + across + ", within " + within + " of " + n);
    }

    @Test
    void theRimComesAndGoes() {
        // Somewhere round the feet the rim's faces go and come back.
        int best = 0;
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                int least = 256, most = 0;
                for (double s = 3; s < 9; s += 0.25) {
                    int c = count(x, 64, z, 1, s, 1);
                    least = Math.min(least, c);
                    most = Math.max(most, c);
                }
                best = Math.max(best, most - least);
            }
        }
        assertTrue(best > 20, "the rim breathes: " + best);
    }

    @Test
    void itClimbsAWallOnlyALittleWayToARaggedEdge() {
        double least = 9, most = 0;
        int changes = 0;
        boolean before = false;
        for (int tx = -200; tx < 200; tx++) {
            double creep = SwallowStain.creep(tx, 37);
            least = Math.min(least, creep);
            most = Math.max(most, creep);
            assertTrue(creep > 0 && creep <= SwallowStain.CREEP_MOST, "a little way up: " + creep);
            boolean high = SwallowStain.climbs(tx, 37, 0.5, 0, 9);
            changes += tx > -200 && high != before ? 1 : 0;
            before = high;
            assertTrue(SwallowStain.climbs(tx, 37, 0, 0, 0.01), "at the foot of the wall with the ground");
            assertTrue(!SwallowStain.climbs(tx, 37, SwallowStain.CREEP_MOST + 0.01, 0, 99), "never higher");
        }
        assertTrue(most - least > 0.5, "ragged, not a level line: " + least + ".." + most);
        assertTrue(changes > 20, "its edge crosses half a block up again and again: " + changes);
        assertTrue(!SwallowStain.climbs(0, 0, 0.1, 2, 2), "it climbs after the ground at its foot went black");
    }

    @Test
    void notTwoSwallowsSpreadAsTheSameDisc() {
        // The reach in eight directions differs between places by more than the slow noise alone gives.
        double most = 0;
        for (int k = 0; k < 8; k++) {
            double spread = 0, min = 9, max = -9;
            for (int a = 0; a < 16; a++) {
                double v = SwallowStain.lobes(a * Math.PI / 8, k * 7.3, k * -3.1);
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            most = Math.max(most, max - min);
        }
        assertTrue(most > 1, "tongues and bays: " + most);
    }
}
