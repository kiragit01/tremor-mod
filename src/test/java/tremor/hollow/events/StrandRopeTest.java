package tremor.hollow.events;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StrandRopeTest {
    @Test
    void noBlockGoesIntoTheCellsAStrandHangsThroughButBesideItItMay() {
        // Across a way four blocks wide at z 0, its ends in the rock on either side, sagging under its own weight.
        StrandRope rope = new StrandRope(new double[]{-0.42, 2.6, 0.5}, new double[]{4.42, 2.6, 0.5}, 4.84 * 1.03);
        int low = 0;
        for (int i = 0; i < rope.n; i++) {
            low = rope.y[i] < rope.y[low] ? i : low;
            assertTrue(rope.passes((int) Math.floor(rope.x[i]), (int) Math.floor(rope.y[i]), (int) Math.floor(rope.z[i])));
        }
        assertTrue(rope.y[low] < 2.4, "it sags: " + rope.y[low]);
        int x = (int) Math.floor(rope.x[low]), y = (int) Math.floor(rope.y[low]);
        assertTrue(rope.passes(x, y, 0), "where it hangs lowest");
        assertFalse(rope.passes(x, y, 1), "beside it along the way");
        assertFalse(rope.passes(x, y, -1));
        assertFalse(rope.passes(x, y - 1, 0), "under it");
        assertFalse(rope.passes(x, y + 2, 0), "over it");
    }
}
