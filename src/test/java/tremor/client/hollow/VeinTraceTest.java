package tremor.client.hollow;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;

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
        VeinTrace.Drawing step = VeinTrace.draw(vein.get(VeinTrace.key(15, 1, 0)), cells);
        boolean riser = false, walls = false, ceiling = false;
        for (int i = 0; i < step.count; i++) {
            int[] f = java.util.Arrays.copyOfRange(step.faces, 4 * step.face[i], 4 * step.face[i] + 4);
            riser |= f[0] == 16 && f[1] == 1 && f[3] == 4; // the west face of the step's block
        }
        assertTrue(riser, "the vein runs up the riser");
        // Near the heart a plexus over the walls and the ceiling, more strands than far off.
        VeinTrace.Drawing near = VeinTrace.draw(vein.get(VeinTrace.key(28, 2, 0)), cells);
        for (int i = 0; i < near.count; i++) {
            int dir = near.faces[4 * near.face[i] + 3];
            walls |= dir == 2 || dir == 3;
            ceiling |= dir == 0;
        }
        assertTrue(walls && ceiling, "the strands near the heart lie on the walls and the ceiling too");
        int strandsNear = 0, strandsFar = 0;
        for (int i = 0; i < near.count; i++) {
            strandsNear = Math.max(strandsNear, near.strand[i] + 1);
        }
        VeinTrace.Drawing far = VeinTrace.draw(vein.get(VeinTrace.key(1, 1, 0)), cells);
        for (int i = 0; i < far.count; i++) {
            strandsFar = Math.max(strandsFar, far.strand[i] + 1);
        }
        assertTrue(strandsNear >= 5 && strandsFar <= 2, strandsNear + " strands near, " + strandsFar + " far");
        VeinTrace.Drawing twig = VeinTrace.draw(vein.get(VeinTrace.key(8, 1, -3)), cells);
        for (int i = 0; i < twig.count; i++) {
            assertEquals(1, twig.faces[4 * twig.face[i] + 3], "a twig lies on the floor only");
            assertEquals(0, twig.strand[i], "a single strand");
        }
        java.util.Set<Integer> across = new java.util.HashSet<>();
        for (int x = 0; x <= 30; x++) {
            VeinTrace.Drawing d = VeinTrace.draw(vein.get(VeinTrace.key(x, x >= 16 ? 2 : 1, 0)), cells);
            for (int i = 0; i < d.count; i++) {
                if (d.face[i] == 0) {
                    across.add(d.u[i]); // the floor's u runs along z: where across the way the texel lies
                }
            }
        }
        assertTrue(across.size() >= 6, "it wanders across the way: " + across);
        assertTrue(far.count > 0, "the far end drawn too");
    }
}
