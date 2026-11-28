package tremor.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.SplittableRandom;

import org.junit.jupiter.api.Test;

class CompactTest {
    @Test
    void aPointComesBackWithinHalfAStepOnTheFacePlaneExactly() {
        SplittableRandom random = new SplittableRandom(7);
        for (int from : new int[]{0, 2030, -3141, 29_999_000, -29_999_000}) {
            for (int i = 0; i < 10_000; i++) {
                double v = from + (random.nextDouble() * 2 - 1) * 1024; // as far as the farthest sync range
                double back = Compact.point(Compact.steps(v, from), from);
                assertTrue(Math.abs(back - v) <= 0.5 / Compact.STEPS + 1e-9, v + " came back " + back);
            }
            assertEquals(from + 40.0, Compact.point(Compact.steps(from + 40.0, from), from)); // a face's plane
            assertEquals(from - 0.5, Compact.point(Compact.steps(from - 0.5, from), from));
        }
    }

    @Test
    void zigzagKeepsSmallNumbersSmallAndComesBack() {
        assertEquals(0, Compact.zig(0));
        assertEquals(1, Compact.zig(-1));
        assertEquals(2, Compact.zig(1));
        assertEquals(127, Compact.zig(-64)); // a byte as a varint
        for (int v : new int[]{0, 1, -1, 63, -64, 8191, -8192, 1_000_000_000, -1_000_000_000, Integer.MAX_VALUE,
                Integer.MIN_VALUE}) {
            assertEquals(v, Compact.unzig(Compact.zig(v)));
        }
    }
}
