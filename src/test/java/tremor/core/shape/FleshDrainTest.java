package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FleshDrainTest {
    private static final double REACH = 21;

    private static double mean(int x, int style, byte[] tone, byte[] at) {
        FleshDrain.face(x, 63, 0, 1, 16, 0.5, 65.6, 0.5, REACH, 7L, style, tone, at);
        double sum = 0;
        for (byte b : at) {
            sum += b;
        }
        return sum / 256;
    }

    @Test
    void everyTexelIsFleshFirstAndGoneByTheLastStep() {
        byte[] tone = new byte[256], at = new byte[256];
        int[] rows = new int[16];
        for (int style = 0; style < 2; style++) {
            for (int x = -20; x <= 20; x += 5) {
                int span = FleshDrain.face(x, 63, 3, 1, 16, 0.5, 65.6, 0.5, REACH, 7L, style, tone, at);
                assertTrue(span >> 8 >= 1 && (span & 255) < FleshDrain.STEPS && span >> 8 <= (span & 255));
                int whole = 0, left = 0;
                for (byte t = 0; t < 3; t++) {
                    whole += FleshDrain.rows(tone, at, -1, t, rows);
                    left += FleshDrain.rows(tone, at, span & 255, t, rows);
                }
                assertEquals(256, whole);
                assertEquals(0, left);
            }
        }
    }

    @Test
    void theFrontRunsOutFromThePlayerAndIsNeverEven() {
        byte[] tone = new byte[256], at = new byte[256];
        for (int style = 0; style < 2; style++) {
            assertTrue(mean(0, style, tone, at) + 8 < mean(10, style, tone, at));
            assertTrue(mean(10, style, tone, at) + 8 < mean(20, style, tone, at));
            int least = 99, most = 0;
            for (byte b : at) { // the face 20 blocks off: its texels go at steps well apart
                least = Math.min(least, b);
                most = Math.max(most, b);
            }
            assertTrue(most - least >= 4);
        }
    }

    @Test
    void aLowBlocksSideHasOnlyItsRowsAndTheSameSeedGivesTheSame() {
        byte[] tone = new byte[256], at = new byte[256], tone2 = new byte[256], at2 = new byte[256];
        FleshDrain.face(4, 64, 2, 3, 8, 0.5, 65.6, 0.5, REACH, 7L, 0, tone, at);
        FleshDrain.face(4, 64, 2, 3, 8, 0.5, 65.6, 0.5, REACH, 7L, 0, tone2, at2);
        assertArrayEquals(tone, tone2);
        assertArrayEquals(at, at2);
        int[] rows = new int[16];
        int n = 0;
        for (byte t = 0; t < 3; t++) {
            n += FleshDrain.rows(tone, at, -1, t, rows);
        }
        assertEquals(128, n);
        assertEquals(FleshDrain.NONE, tone[8 * 16]);
    }
}
