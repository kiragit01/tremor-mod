package tremor.hollow.level;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

class LevelSleepersTest {
    private static List<Long> path(int[][] cells) {
        List<Long> path = new ArrayList<>();
        for (int[] c : cells) {
            path.add(CellKey.of(c[0], c[1], c[2]));
        }
        return path;
    }

    @Test
    void theFirstSleeperWantsAStraightStretchBeforeIt() {
        List<Long> straight = new ArrayList<>();
        for (int x = 0; x < 10; x++) {
            straight.add(CellKey.of(x, 0, x % 3 == 0 ? 1 : 0)); // a block off the line now and then: still straight
        }
        assertTrue(LevelSleepers.straight(straight, 9));
        assertFalse(LevelSleepers.straight(straight, LevelSleepers.STRAIGHT_CELLS - 1), "too short before it");
        List<Long> corner = path(new int[][] {{0, 0, 0}, {1, 0, 0}, {2, 0, 0}, {3, 0, 0}, {3, 0, 1}, {3, 0, 2},
                {3, 0, 3}, {3, 0, 4}, {3, 0, 5}});
        assertFalse(LevelSleepers.straight(corner, 8), "round a corner it is heard before it is seen");
        List<Long> stairs = path(new int[][] {{0, 0, 0}, {1, 0, 0}, {2, -1, 0}, {3, -1, 0}, {4, -2, 0}, {5, -2, 0},
                {6, -3, 0}, {7, -3, 0}});
        assertFalse(LevelSleepers.straight(stairs, 7), "down a slope the wall ahead hides it");
    }
}
