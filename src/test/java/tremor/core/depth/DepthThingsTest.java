package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class DepthThingsTest {
    @Test
    void asManyBarrelsAsTheStacksTakeAFewAtMost() {
        assertEquals(0, DepthThings.barrels(0));
        assertEquals(1, DepthThings.barrels(1));
        assertEquals(1, DepthThings.barrels(27));
        assertEquals(2, DepthThings.barrels(41));
        assertEquals(3, DepthThings.barrels(500));
    }

    /** Each barrel replaces rock of the room's wall, opens onto the room's air, and is across from the lamp's. */
    @Test
    void theBarrelsStandInTheWallAcrossFromTheLamp() {
        for (long seed = 0; seed < 40; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            List<int[]> cells = DepthThings.cells(t, DepthThings.MOST);
            assertEquals(DepthThings.MOST, cells.size(), "seed " + seed);
            for (int[] c : cells) {
                assertEquals(DepthTunnels.ROCK, t.kind(c[0], c[1], c[2]), "seed " + seed + ": set into rock");
                assertEquals(DepthTunnels.ROOM_AIR, t.kind(c[0] + c[3], c[1], c[2]), "seed " + seed + ": opens onto the room");
                assertTrue(c[0] * t.barrel()[0] < 0, "seed " + seed + ": across from the lamp's shelf");
                assertTrue(c[2] > DepthTunnels.ROOM_START && c[2] < DepthTunnels.ROOM_END, "seed " + seed + ": in the room");
            }
            assertTrue(DepthThings.cells(t, 1).size() == 1 && DepthThings.cells(t, 0).isEmpty());
        }
    }
}
