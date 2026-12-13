package tremor.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class TrialSlotsTest {

    @Test
    void theFirstSlotIsTodaysPlaces() {
        assertEquals(0, TrialSlots.dx(0));
        assertEquals(0, TrialSlots.dz(0));
        // The wasteland's ending pool stays where the scripts and films know it.
        assertEquals(-1600, TrialSlots.POOL_X + TrialSlots.dx(0));
        assertEquals(1600, TrialSlots.POOL_Z + TrialSlots.dz(0));
    }

    /** A hundred players or more each in a trial of their own at once, all inside the game's default world border. */
    @Test
    void aHundredRunsFitInsideTheDefaultBorder() {
        assertTrue(TrialSlots.MAX_SLOTS >= 100);
        double border = 29_999_984 / 2.0;
        for (int s = 0; s < TrialSlots.MAX_SLOTS; s++) {
            for (double edge : TrialSlots.box(s)) {
                assertTrue(Math.abs(edge) < border, "slot " + s);
            }
        }
    }

    @Test
    void slotsAreWholeChunksApartAndNeverRepeat() {
        Set<Long> seen = new HashSet<>();
        for (int s = 0; s < TrialSlots.MAX_SLOTS; s++) {
            assertEquals(0, TrialSlots.dx(s) & 15, "slot " + s);
            assertEquals(0, TrialSlots.dz(s) & 15, "slot " + s);
            assertTrue(seen.add(((long) TrialSlots.dx(s) << 32) ^ (TrialSlots.dz(s) & 0xffffffffL)), "slot " + s);
        }
    }

    /**
     * No place of one run is in sight of a player of another: between any two places of two slots (the chase and the
     * Depth round the middle, the ending's pool), more than both reaches and the farthest view.
     */
    @Test
    void neighboursAreOutOfSightOfEachOther() {
        double least = Double.MAX_VALUE;
        for (int a = 0; a < TrialSlots.MAX_SLOTS; a++) {
            for (int b = a + 1; b < TrialSlots.MAX_SLOTS; b++) {
                double[][] pa = places(a), pb = places(b);
                for (double[] p : pa) {
                    for (double[] q : pb) {
                        double d = Math.hypot(p[0] - q[0], p[1] - q[1]);
                        least = Math.min(least, d - p[2] - q[2] - TrialSlots.VIEW);
                    }
                }
            }
        }
        assertTrue(least > 0, "a place of one run in sight of another's, by " + least);
    }

    @Test
    void theBoxHoldsEveryPlace() {
        for (int s = 0; s < 9; s++) {
            double[] box = TrialSlots.box(s);
            for (double[] p : places(s)) {
                assertTrue(p[0] - p[2] >= box[0] && p[0] + p[2] <= box[2], "slot " + s);
                assertTrue(p[1] - p[2] >= box[1] && p[1] + p[2] <= box[3], "slot " + s);
            }
        }
    }

    private static double[][] places(int s) {
        return new double[][]{{TrialSlots.dx(s), TrialSlots.dz(s), TrialSlots.REACH},
                {TrialSlots.dx(s) + TrialSlots.POOL_X, TrialSlots.dz(s) + TrialSlots.POOL_Z, TrialSlots.POOL_REACH}};
    }
}
