package tremor.client.hollow;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VeinTraceTest {
    /**
     * A one-wide way along x = 0..30 at floor y = 1 (the open cells y = 1, 2), stepping up a block at x = 16; the heart
     * in the rock at x = 31, a dead-end branch north at x = 8 with a cache at its end, an empty branch south at x = 20.
     */
    private static boolean open(int x, int y, int z) {
        int floor = x >= 16 ? 2 : 1;
        if (z == 0 && x >= 0 && x <= 30) {
            return y >= floor && y <= floor + 1;
        }
        if (x == 8 && z < 0 && z >= -5 || x == 20 && z > 0 && z <= 5) {
            int f = x >= 16 ? 2 : 1;
            return y >= f && y <= f + 1;
        }
        return false;
    }

    @Test
    void theTrunkRunsFromTheArrivalToTheHeartAndATwigToTheCacheOnly() {
        PathMap.Cells cells = VeinTraceTest::open;
        PathMap map = PathMap.walk(cells, -2, -1, -8, 33, 6, 8, 31, 2, 0);
        Map<Long, VeinTrace.Cell> vein = VeinTrace.trace(cells, List.of(map), List.of(new int[]{31, 2, 0}), 0, 1, 0,
                List.of(new int[]{8, 1, -6}));
        for (int x = 0; x <= 30; x++) {
            VeinTrace.Cell c = vein.get(VeinTrace.key(x, x >= 16 ? 2 : 1, 0));
            assertNotNull(c, "the trunk lies on the floor at x " + x);
            assertTrue(c.width[0] > 0, "and goes on east at x " + x);
        }
        assertEquals(3, vein.get(VeinTrace.key(29, 2, 0)).width[0], "wide near the heart");
        assertEquals(1, vein.get(VeinTrace.key(1, 1, 0)).width[0], "thin far from it");
        assertEquals(1, vein.get(VeinTrace.key(15, 1, 0)).dy[0], "the step up is known");
        for (int z = -1; z >= -5; z--) {
            VeinTrace.Cell c = vein.get(VeinTrace.key(8, 1, z));
            assertNotNull(c, "the twig runs up the cache's branch at z " + z);
            assertTrue((c.twigs & (1 << 1)) != 0, "a twig, joined toward the trunk");
        }
        assertTrue((vein.get(VeinTrace.key(8, 1, 0)).twigs & (1 << 3)) != 0, "the trunk cell holds the twig's end");
        for (int z = 1; z <= 5; z++) {
            assertFalse(vein.containsKey(VeinTrace.key(20, 2, z)), "no vein down a way with nothing at its end");
        }
        // Drawn: texels on the floor and up the riser, never a straight centre line all along.
        VeinTrace.Drawing step = VeinTrace.draw(vein.get(VeinTrace.key(15, 1, 0)));
        assertEquals(2, step.faces.length / 4, "the floor and the riser's face");
        boolean riser = false;
        for (int i = 0; i < step.count; i++) {
            riser |= step.face[i] == 1;
        }
        assertTrue(riser, "the vein runs up the riser");
        java.util.Set<Integer> across = new java.util.HashSet<>();
        for (int x = 0; x <= 30; x++) {
            VeinTrace.Drawing d = VeinTrace.draw(vein.get(VeinTrace.key(x, x >= 16 ? 2 : 1, 0)));
            for (int i = 0; i < d.count; i++) {
                if (d.face[i] == 0) {
                    across.add(d.u[i]); // the floor's u runs along z: where across the way the texel lies
                }
            }
        }
        assertTrue(across.size() >= 6, "it wanders across the way: " + across);
    }
}
