package tremor.client.hollow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PathMapTest {
    /**
     * A U-shaped passage in solid rock, z = 0..10 wide open at x = 0 and x = 4, joined at z = 10: the node at the foot
     * of one arm, so the foot of the other is near in a straight line but far along the passage.
     */
    @Test
    void distanceRunsAlongThePassageNotThroughTheRock() {
        PathMap.Cells cells = (x, y, z) -> y == 1 && (x == 0 || x == 4 || z == 10) && x >= 0 && x <= 4;
        PathMap map = PathMap.walk(cells, -1, 0, -1, 5, 2, 11, 0, 1, -1);
        assertEquals(1, map.at(0.5, 1.5, 0.5), 1e-9);
        double far = map.at(4.5, 1.5, 0.5);
        assertTrue(far > 20, "the other arm is reached round the bend: " + far);
        assertTrue(map.at(4.5, 1.5, 5.5) < far, "walking against the distance leads to the node");
        assertEquals(map.at(0.5, 1.5, 5.5) + 1, map.at(0.5, 0.5, 5.5), 1e-9); // the floor moves with the air on it
        assertTrue(Double.isNaN(map.at(2.5, 1.5, 5.5)), "rock between the arms touches no air");
        assertTrue(Double.isNaN(map.at(40, 1, 1)), "outside the box");
    }

    @Test
    void anOpenRoomIsNearRoundNotADiamond() {
        PathMap map = PathMap.walk((x, y, z) -> y == 0, -20, 0, -20, 20, 0, 20, 0, 0, 0);
        assertEquals(10, map.at(10.5, 0.5, 0.5), 1e-9);
        assertEquals(7 * 7 / 5.0, map.at(7.5, 0.5, 7.5), 1e-9); // 9.8 blocks for 9.9 straight
    }
}
