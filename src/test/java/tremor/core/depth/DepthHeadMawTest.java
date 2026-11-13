package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class DepthHeadMawTest {
    private static final DepthHeadMaw HEAD = new DepthHeadMaw();

    @Test
    void everyCellOfTheBodyLeftOutIsDrawnByTheMawOrCarved() {
        DepthModel m = HEAD.model;
        Set<Long> plates = new HashSet<>(), walls = new HashSet<>();
        for (int n = 0; n < m.plateI.length; n++) {
            plates.add(key(m.plateI[n], m.plateJ[n], m.plateK[n]));
        }
        for (int n : HEAD.walls) {
            walls.add(key(m.i[n], m.j[n], m.k[n]));
        }
        assertTrue(plates.size() > 300, plates.size() + " plate cells");
        assertTrue(walls.size() > 300, walls.size() + " wall cells");
        int taken = 0;
        for (int i = 0; i < 20; i++) {
            for (int j = -28; j < 28; j++) {
                for (int k = -28; k < 28; k++) {
                    if (!DepthBody.inside(i, j, k) || !HEAD.taken(i, j, k)) {
                        continue;
                    }
                    taken++;
                    long c = key(i, j, k);
                    // Left out of the body, so the maw draws it, or it is the throat's hollow.
                    assertTrue(plates.contains(c) || walls.contains(c) || !m.inside(i, j, k) || m.skinAt(i, j, k) < 0,
                            "a hole at " + i + " " + j + " " + k);
                }
            }
        }
        assertTrue(taken > 500, taken + " cells taken");
        // Shut, the head is whole along its axis: the first cell from in front is a plate's.
        int i = -8;
        while (!plates.contains(key(i, 0, 0)) && !m.inside(i, 0, 0) && i < 20) {
            i++;
        }
        assertTrue(plates.contains(key(i, 0, 0)), "the maw is not covered shut");
    }

    @Test
    void thePlatesFollowTheMawOpenAndShutEachAtItsOwnMoment() {
        DepthMaw maw = HEAD.maw;
        boolean uneven = false;
        for (int k = 0; k < maw.count; k++) {
            assertEquals(0, maw.at(k, 0), 1e-9);
            assertEquals(1, maw.at(k, 1), 1e-9);
            double last = 0;
            for (double o = 0; o <= 1; o += 0.01) {
                double a = maw.at(k, o);
                assertTrue(a >= last - 1e-9, "plate " + k + " goes back at " + o);
                last = a;
            }
            uneven |= Math.abs(maw.at(k, 0.4) - maw.at(0, 0.4)) > 0.05;
        }
        assertTrue(uneven, "every plate parts together");
    }

    private static long key(int i, int j, int k) {
        return ((long) i << 40) ^ ((long) (j + 512) << 20) ^ (k + 512);
    }
}
