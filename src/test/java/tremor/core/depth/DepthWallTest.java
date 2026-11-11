package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class DepthWallTest {
    @Test
    void theHoleIsATunnelOneBlockWideWalledAllRoundClosedAtItsEndAndLitThere() {
        Map<String, Integer> at = new HashMap<>();
        Map<String, Integer> columns = new HashMap<>();
        for (int[] c : DepthWall.cells(5, 48)) {
            at.put(c[0] + " " + c[1] + " " + c[2], c[3]);
            columns.merge(c[0] + " " + c[1], 1, Integer::sum);
        }
        for (int k = 0; k < DepthWall.TUNNEL - 1; k++) {
            assertFalse(at.containsKey("0 0 " + k), "the tunnel is blocked at " + k);
            for (String side : new String[]{"1 0 ", "-1 0 ", "0 1 ", "0 -1 "}) {
                assertTrue(at.get(side + k) != null && at.get(side + k) < DepthWall.LIGHT, "open beside the tunnel at " + side + k);
            }
        }
        assertEquals(DepthWall.LIGHT, at.get("0 0 " + (DepthWall.TUNNEL - 1)));
        assertTrue(at.get("0 0 " + DepthWall.TUNNEL) < DepthWall.LIGHT, "closed at its end");
        // Everywhere within sight it is at least two blocks thick.
        for (int a = -58; a <= 58; a++) {
            for (int b = -58; b <= 58; b++) {
                if (Math.hypot(a, b) <= 58 && !(a == 0 && b == 0)) {
                    assertTrue(columns.getOrDefault(a + " " + b, 0) >= 2, a + " " + b);
                }
            }
        }
    }
}
