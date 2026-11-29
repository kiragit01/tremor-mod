package tremor.core.math;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

class SeedMixTest {
    /** The bite the owner once had: neighbouring indexes giving nearly the same first numbers. */
    @Test
    void neighbouringIndexesStartApart() {
        for (long seed : new long[]{0, 1, 5, -1, 0x123456789ABCDEFL}) {
            int close = 0, same = 0;
            for (int i = 0; i < 200; i++) {
                Random a = new Random(SeedMix.of(seed, i)), b = new Random(SeedMix.of(seed, i + 1));
                if (Math.abs(a.nextDouble() - b.nextDouble()) < 0.01) {
                    close++;
                }
                if (a.nextInt(8) == b.nextInt(8)) {
                    same++;
                }
            }
            // By chance: about 4 of 200 within 0.01, about 25 of 200 the same of eight.
            assertTrue(close < 15, "seed " + seed + ": " + close + " first doubles within 0.01");
            assertTrue(same < 50, "seed " + seed + ": " + same + " first picks of eight alike");
        }
    }

    /** What the old way did, to show the test catches it. */
    @Test
    void oldWayWasAlike() {
        int close = 0;
        for (int i = 0; i < 200; i++) {
            if (Math.abs(new Random(5 * 31 + i).nextDouble() - new Random(5 * 31 + i + 1).nextDouble()) < 0.01) {
                close++;
            }
        }
        assertTrue(close > 150, close + " of 200");
    }
}
