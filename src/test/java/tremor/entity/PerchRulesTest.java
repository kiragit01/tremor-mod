package tremor.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import tremor.core.math.VoxelPos;

class PerchRulesTest {
    @Test
    void aLegGoesOnToThePlayerAtWhateverAngleItsCellsHoldingTogether() {
        long from = VoxelPos.pack(0, 70, 0);
        // Across far beyond the old stride of 16, slanting up, down and across, straight up: one trunk to the place.
        for (long to : new long[]{VoxelPos.pack(30, 70, 0), VoxelPos.pack(5, 90, -3), VoxelPos.pack(-12, 60, 20),
                VoxelPos.pack(0, 85, 1), VoxelPos.pack(-3, 66, -3)}) {
            List<Long> cells = new ArrayList<>();
            PerchRules.leg(from, to, 42L, cells);
            assertEquals(to, cells.get(cells.size() - 1));
            long before = from;
            for (long c : cells) {
                long b = before;
                assertTrue(Math.abs(VoxelPos.x(c) - VoxelPos.x(b)) <= 1 && Math.abs(VoxelPos.y(c) - VoxelPos.y(b)) <= 1
                        && Math.abs(VoxelPos.z(c) - VoxelPos.z(b)) <= 1, () -> VoxelPos.toString(c) + " does not touch "
                        + VoxelPos.toString(b));
                before = c;
            }
        }
    }

    @Test
    void aCoreNotYetUpIsCutAtTheLayerItHasReached() {
        assertEquals(65, PerchRules.cutTop(60, 73, y -> y < 65)); // 61 to 64 whole: it ends at 65
        assertEquals(61, PerchRules.cutTop(60, 73, y -> false)); // nothing yet: its first layer
        assertEquals(73, PerchRules.cutTop(60, 73, y -> true));
    }
}
