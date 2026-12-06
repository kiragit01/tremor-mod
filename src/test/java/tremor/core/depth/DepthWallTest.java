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
        }
        // Past its broken mouth (two cells: theMouthIsABrokenOpening...) the hole is one block wide, walled all round.
        for (int k = 2; k < DepthWall.TUNNEL - 1; k++) {
            for (String side : new String[]{"1 0 ", "-1 0 ", "0 1 ", "0 -1 "}) {
                assertTrue(at.get(side + k) != null && at.get(side + k) < DepthWall.LIGHT, "open beside the tunnel at " + side + k);
            }
        }
        assertEquals(DepthWall.LIGHT, at.get("0 0 " + (DepthWall.TUNNEL - 1)));
        assertTrue(at.get("0 0 " + DepthWall.TUNNEL) < DepthWall.LIGHT, "closed at its end");
        // Everywhere out to twice the sight (where a shader pack's thinner fog hides its rim) at least two blocks thick.
        for (int a = -106; a <= 106; a++) {
            for (int b = -106; b <= 106; b++) {
                if (Math.hypot(a, b) <= 106 && !(a == 0 && b == 0)) {
                    assertTrue(columns.getOrDefault(a + " " + b, 0) >= 2, a + " " + b);
                }
            }
        }
    }

    /** The wall's cells near the hole by "a b k": {kind, data}. */
    private static Map<String, int[]> near(long seed) {
        Map<String, int[]> at = new HashMap<>();
        for (int[] c : DepthWall.cells(seed, 48)) {
            if (Math.abs(c[0]) <= 3 && Math.abs(c[1]) <= 3 && c[2] <= 2) {
                at.put(c[0] + " " + c[1] + " " + c[2], new int[]{c[3], c[4]});
            }
        }
        return at;
    }

    private static boolean whole(int[] cell) {
        return cell != null && (cell[0] < DepthWall.LIGHT || cell[0] == DepthWall.COBBLE);
    }

    @Test
    void theMouthIsABrokenOpeningRoundTheHoleItsBottomTheHolesAndRaggedItsOwnWayForEachPlace() {
        java.util.Set<String> shapes = new java.util.HashSet<>();
        for (long seed = 1; seed <= 40; seed++) {
            Map<String, int[]> at = near(seed);
            // The hole's way in is clear through the face and on (water, nothing standing in it).
            for (int k = -1; k <= 2; k++) {
                assertFalse(at.containsKey("0 0 " + k), "seed " + seed + ": something in the hole's way at " + k);
            }
            // At the face three across and two up at the least, the wall's stone broken out (water or a broken piece).
            int open = 0;
            for (int a = -2; a <= 2; a++) {
                for (int b = -2; b <= 2; b++) { // past it the face's own lumps
                    open += whole(at.get(a + " " + b + " 0")) ? 0 : 1;
                }
            }
            for (int a = -1; a <= 1; a++) {
                for (int b = 0; b <= 1; b++) {
                    assertFalse(whole(at.get(a + " " + b + " 0")), "seed " + seed + ": whole stone in the opening at " + a + " " + b);
                }
            }
            assertTrue(open >= 7 && open <= 9, "seed " + seed + ": " + open + " cells broken at the face");
            String shape = shape(at);
            // Its bottom is the hole's: the row under the hole is whole stone, at the face and in front of it nothing
            // lower than the hole's floor is opened.
            for (int a = -2; a <= 2; a++) {
                assertTrue(whole(at.get(a + " -1 0")), "seed " + seed + ": the bottom broken under the hole at " + a);
                assertTrue(whole(at.get(a + " -2 0")), "seed " + seed + ": the bottom broken under the hole at " + a);
            }
            // It narrows to the hole: past the face at most the hole's cell and its broken pieces.
            for (int a = -2; a <= 2; a++) {
                for (int b = -2; b <= 2; b++) {
                    int[] c = at.get(a + " " + b + " 1");
                    if (!(a == 0 && b == 0) && Math.abs(a) + Math.abs(b) > 1) {
                        assertTrue(whole(c), "seed " + seed + ": open past the face at " + a + " " + b);
                    }
                }
            }
            // The lantern's stone whole, nothing standing out where it hangs.
            assertTrue(whole(at.get(DepthWall.LANTERN + " 0 0")), "seed " + seed + ": the lantern's stone broken");
            for (int b = -1; b <= 1; b++) {
                assertFalse(at.containsKey(DepthWall.LANTERN + " " + b + " -1"), "seed " + seed + ": something before the lantern");
            }
            // Styled: broken stone round it, broken pieces, and lichen or vine.
            int cobbled = 0, pieces = 0, carpets = 0;
            for (int[] c : at.values()) {
                cobbled += c[0] == DepthWall.COBBLE ? 1 : 0;
                pieces += c[0] == DepthWall.SLAB || c[0] == DepthWall.STAIR ? 1 : 0;
                carpets += c[0] == DepthWall.LICHEN || c[0] == DepthWall.VINE ? 1 : 0;
            }
            assertTrue(cobbled >= 4 && pieces >= 2 && carpets >= 1, "seed " + seed + ": " + cobbled + " broken, " + pieces
                    + " pieces, " + carpets + " lichen or vine");
            // The same for the same place.
            assertEquals(shape, shape(near(seed)), "seed " + seed);
            shapes.add(shape);
        }
        assertTrue(shapes.size() >= 30, shapes.size() + " shapes of 40");
    }

    private static String shape(Map<String, int[]> at) {
        StringBuilder shape = new StringBuilder();
        for (int a = -2; a <= 2; a++) {
            for (int b = -2; b <= 2; b++) {
                int[] c = at.get(a + " " + b + " 0");
                shape.append(!whole(c) ? c == null ? 'o' : (char) ('a' + c[0]) : '#');
            }
        }
        return shape.toString();
    }

    @Test
    void theTunnelsRockLeavesTheOpeningBeButNotItsWholeStone() {
        java.util.Set<Long> opened = DepthWall.opened(7);
        assertTrue(opened.contains(DepthTunnels.key(1, 0, 0)));
        assertTrue(opened.contains(DepthTunnels.key(-1, 1, 0)));
        assertFalse(opened.contains(DepthTunnels.key(0, -1, 0)));
        DepthWall.mouth(7).forEach((key, c) -> assertEquals(c[0] != DepthWall.COBBLE, opened.contains(key)));
    }

    @Test
    void theRingOutToTwiceTheSightIsLaidAfterTheDiscWithinItSoThatDiscIsAsItAlwaysWas() {
        boolean ring = false;
        for (int[] c : DepthWall.cells(5, 48)) {
            boolean out = Math.hypot(c[0], c[1]) > 58;
            assertFalse(ring && !out, "a cell within sight after the ring began: " + c[0] + " " + c[1]);
            ring |= out;
        }
        assertTrue(ring);
    }
}
