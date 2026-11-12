package tremor.core.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import tremor.core.graph.RoomyGraph;
import tremor.core.graph.SurfaceGraph;
import tremor.core.math.VoxelPos;
import tremor.core.path.PathSearch;
import tremor.core.testing.ArrayVoxelGrid;

class RoomTest {
    /** Solid rock with a tunnel along z, {@code width} wide from x 0 and {@code height} high from y 1. */
    private static ArrayVoxelGrid tunnel(int width, int height) {
        ArrayVoxelGrid g = ArrayVoxelGrid.room(0, 1, -15, width - 1, height, 15);
        return g;
    }

    @Test
    void aTunnelOneWideAndTwoHighIsClosed() {
        ArrayVoxelGrid g = tunnel(1, 2);
        assertFalse(Room.roomy(g, 0, 0, 0, Room.HUGE), "its floor");
        assertFalse(Room.roomy(g, 1, 1, 0, Room.HUGE), "its wall");
        assertFalse(Room.roomy(g, 0, 3, 0, Room.HUGE), "its ceiling");
    }

    @Test
    void twoByTwoIsClosedAndThreeByThreeOpen() {
        ArrayVoxelGrid two = tunnel(2, 2);
        assertFalse(Room.roomy(two, 0, 0, 0, Room.HUGE));
        assertFalse(Room.roomy(two, 1, 0, 0, Room.HUGE));
        ArrayVoxelGrid low = tunnel(5, 2);
        assertFalse(Room.roomy(low, 2, 0, 0, Room.HUGE), "wide but two high");
        ArrayVoxelGrid three = tunnel(3, 3);
        for (int x = 0; x < 3; x++) {
            assertTrue(Room.roomy(three, x, 0, 0, Room.HUGE), "floor at x " + x);
        }
    }

    @Test
    void aTunnelFourByFourIsOpenEverywhere() {
        ArrayVoxelGrid g = tunnel(4, 4);
        for (int x = 0; x < 4; x++) {
            assertTrue(Room.roomy(g, x, 0, 0, Room.HUGE), "floor at x " + x);
            assertTrue(Room.roomy(g, x, 5, 0, Room.HUGE), "ceiling at x " + x);
        }
        for (int y = 1; y <= 4; y++) {
            assertTrue(Room.roomy(g, -1, y, 0, Room.HUGE), "wall at y " + y);
        }
    }

    @Test
    void aRoomIsOpenToItsCorners() {
        ArrayVoxelGrid g = ArrayVoxelGrid.room(-5, 1, -5, 5, 6, 5);
        assertTrue(Room.roomy(g, 0, 0, 0, Room.HUGE), "the middle of its floor");
        assertTrue(Room.roomy(g, -5, 0, -5, Room.HUGE), "a corner of its floor");
        assertTrue(Room.roomy(g, -6, 1, 0, Room.HUGE), "the foot of a wall");
        assertTrue(Room.roomy(ArrayVoxelGrid.flatFloor(0), 3, 0, -2, Room.HUGE), "open ground");
    }

    @Test
    void aHugeTremorsSearchDoesNotGoThroughANarrowTunnel() {
        // Two rooms joined by a tunnel one wide and two high; no dives, so the tunnel is the only way.
        ArrayVoxelGrid narrow = ArrayVoxelGrid.room(-14, 1, -4, -6, 5, 4);
        narrow.fill(6, 1, -4, 14, 5, 4, false);
        narrow.fill(-5, 1, 0, 5, 2, 0, false);
        long start = VoxelPos.pack(-10, 0, 0), goal = VoxelPos.pack(10, 0, 0);
        SurfaceGraph graph = new SurfaceGraph(narrow, 0);
        assertEquals(PathSearch.Status.FOUND, new PathSearch(graph, start, goal, 20000, 1).run(), "a small one");
        PathSearch huge = new PathSearch(new RoomyGraph(graph, narrow, start, Room.HUGE), start, goal, 20000, 1);
        assertNotEquals(PathSearch.Status.FOUND, huge.run(), "a huge one");
        if (huge.status() == PathSearch.Status.PARTIAL) {
            assertTrue(VoxelPos.x(huge.path().node(huge.path().size() - 1)) < -4, "it stops in its own room");
        }

        ArrayVoxelGrid wide = ArrayVoxelGrid.room(-14, 1, -4, -6, 5, 4);
        wide.fill(6, 1, -4, 14, 5, 4, false);
        wide.fill(-5, 1, -1, 5, 4, 2, false);
        SurfaceGraph wideGraph = new SurfaceGraph(wide, 0);
        assertEquals(PathSearch.Status.FOUND, new PathSearch(new RoomyGraph(wideGraph, wide, start, Room.HUGE), start,
                goal, 20000, 1).run(), "a huge one through a tunnel four by four");
    }
}
