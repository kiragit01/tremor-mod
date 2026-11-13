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
