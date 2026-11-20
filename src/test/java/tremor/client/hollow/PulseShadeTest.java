package tremor.client.hollow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PulseShadeTest {
    /** Texels lit at {@code t} along the tail, of many with their own numbers. */
    private static int lit(double t, boolean wall) {
        int count = 0;
        for (int i = 0; i < 1000; i++) {
            if (PulseShade.shade(t, PulseShade.hash(i, 3, -i, 1), 1, wall) > 0) {
                count++;
            }
        }
        return count;
    }

    @Test
    void aBandIsDenseAndBrightAtItsHeadAndThinsAlongItsTail() {
        assertEquals(0, PulseShade.shade(-0.01, 0.9, 1, false), "nothing ahead of the front");
        assertEquals(0, PulseShade.shade(1, 0.9, 1, false), "nothing past the tail");
        assertTrue(PulseShade.shade(0.05, 0.5, 1, false) >= 5, "the head takes the brightest pair");
        assertTrue(PulseShade.shade(0.9, 0.99, 1, false) <= 2, "the tail the darkest");
        int head = lit(0.05, false), middle = lit(0.3, false), tail = lit(0.8, false);
        assertTrue(head > 900 && middle < head && tail < middle && tail > 0, head + " " + middle + " " + tail);
        assertTrue(lit(0.3, true) < middle, "a wall's foot sparser than the floor");
        assertTrue(PulseShade.shade(0.3, 0.5, 1, false) > 0 && PulseShade.shade(0.3, 0.5, 0.2, false) == 0,
                "a weak band lights fewer");
    }
}
