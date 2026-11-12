package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PixelMoundTest {
    @Test
    void aSmallBumpTallestInTheMiddle() {
        double middle = PixelMound.height(0, 0, 0, PixelMound.cell(0, 0), 1);
        assertTrue(middle > 1.1 && middle < 2.1, "one or two units in the middle: " + middle);
        assertTrue(PixelMound.height(3, 0, 0, PixelMound.cell(3, 0), 1) < 0.05, "down ahead");
        assertTrue(PixelMound.height(0, 3, 0, PixelMound.cell(0, 3), 1) < 0.05, "down to the side");
        assertTrue(PixelMound.height(-1.5, 0, 0, PixelMound.cell(-2, 0), 1)
                > PixelMound.height(1.5, 0, 0, PixelMound.cell(1, 0), 1) * 0.6, "a longer slope behind it");
    }

    @Test
    void theColumnsEaseUpAndDownAsItPasses() {
        // A column fixed on the grid while the bump moves over it a fiftieth of a unit at a time: no jump.
        for (int cx = -2; cx <= 2; cx++) {
            double before = 0;
            for (int step = 0; step <= 500; step++) {
                double mx = -5 + step * 0.02;
                double h = PixelMound.height(cx + 0.5 - mx, 0.3, 0, PixelMound.cell(cx, 0), 1);
                assertTrue(Math.abs(h - before) < 0.1, "column " + cx + " eases: " + before + " -> " + h);
                before = h;
            }
        }
    }
}
