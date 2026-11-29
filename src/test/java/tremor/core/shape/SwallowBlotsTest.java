package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SwallowBlotsTest {
    @Test
    void theRectanglesAreTheInkedTexelsEachOnceAndTheRowsAreCleared() {
        java.util.Random random = new java.util.Random(7);
        int[] out = new int[4 * 256];
        for (int trial = 0; trial < 200; trial++) {
            int[] rows = new int[20];
            double density = random.nextDouble();
            for (int v = 0; v < 16; v++) {
                for (int u = 0; u < 16; u++) {
                    rows[2 + v] |= random.nextDouble() < density ? 1 << u : 0;
                }
            }
            int[] copy = rows.clone(), drawn = new int[16];
            int n = SwallowBlots.rects(rows, 2, out);
            for (int i = 0; i < n; i++) {
                int u0 = out[4 * i], v0 = out[4 * i + 1], u1 = out[4 * i + 2], v1 = out[4 * i + 3];
                assertTrue(u0 < u1 && v0 < v1 && u1 <= 16 && v1 <= 16, "a rectangle within the face");
                for (int v = v0; v < v1; v++) {
                    assertEquals(0, drawn[v] & ((1 << u1) - (1 << u0)), "no texel drawn twice");
                    drawn[v] |= (1 << u1) - (1 << u0);
                }
            }
            assertTrue(java.util.Arrays.equals(java.util.Arrays.copyOfRange(copy, 2, 18), drawn),
                    "the rectangles are the ink");
            assertTrue(java.util.Arrays.stream(rows).allMatch(r -> r == 0), "the rows cleared");
        }
    }

    @Test
    void aWholeFaceIsOneRectangle() {
        int[] rows = new int[16], out = new int[4 * 256];
        java.util.Arrays.fill(rows, 0xFFFF);
        assertEquals(1, SwallowBlots.rects(rows, 0, out));
        assertEquals(java.util.List.of(0, 0, 16, 16), java.util.List.of(out[0], out[1], out[2], out[3]));
    }
}
