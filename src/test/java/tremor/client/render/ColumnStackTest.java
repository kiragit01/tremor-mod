package tremor.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

/** How far down the copies of a stack go ({@link Column#wraps}; the owner, 2026-12-25: the block itself moves out). */
class ColumnStackTest {
    private static final int EAST = 1 << 5, ROUND = 0b111100;

    private static int wraps(int solid, int moving, int... open) {
        return Column.wraps(solid, i -> i < open.length ? open[i] : 0, i -> i == moving);
    }

    @Test
    void theOpenSidesOfWhatItRisesOutOfAreCovered() {
        assertEquals(0, wraps(9, -1, 0), "in a flat field nothing of its block is seen");
        assertEquals(1, wraps(9, -1, EAST), "a step a block high");
        assertEquals(3, wraps(9, -1, ROUND, ROUND, ROUND), "a post three high rises whole");
        assertEquals(1, wraps(9, 1, EAST, EAST), "a step two high whose face goes out its own way");
        assertEquals(0, wraps(0, -1, ROUND), "a bridge a block thick: a copy more would hang under it");
        assertEquals(1, wraps(1, -1, ROUND, ROUND), "two blocks with nothing under them");
        assertEquals(Column.WRAP, wraps(99, -1, ROUND, ROUND, ROUND, ROUND, ROUND, ROUND));
    }

    /** From its foot to its top a risen post shows copies only, each on the next, whatever the height. */
    @Test
    void noStillBlockIsSeenUnderACopy() {
        for (int post = 1; post <= 3; post++) {
            int[] open = new int[post];
            Arrays.fill(open, ROUND);
            for (double h = 0.01; h < 4; h += 0.01) {
                int copies = (int) Math.ceil(h) + wraps(9, -1, open);
                double lowest = h - (copies - 1);
                assertTrue(lowest <= 1 - post && lowest > -post, "the lowest copy starts in the ground, not under it: " + h);
            }
        }
    }
}
