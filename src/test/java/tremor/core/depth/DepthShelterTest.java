package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class DepthShelterTest {
    @Test
    void thePocketIsWalledAndRoofedSoTheWaterStaysOutAndTheWayInIsFromBelow() {
        for (long seed = 0; seed < 40; seed++) {
            for (int index = 1; index <= DepthRoute.SHELTERS; index++) {
                Map<String, Integer> at = new HashMap<>();
                for (int[] c : DepthShelter.cells(seed, index)) {
                    at.put(c[0] + " " + c[1] + " " + c[2], c[3]);
                }
                int air = 0, light = 0;
                for (Map.Entry<String, Integer> c : at.entrySet()) {
                    air += c.getValue() == DepthShelter.AIR ? 1 : 0;
                    if (c.getValue() == DepthShelter.LIGHT) {
                        light++;
                        // In a niche over the pocket, out of a rising head's way, walled round and capped.
                        String[] p = c.getKey().split(" ");
                        int x = Integer.parseInt(p[0]), y = Integer.parseInt(p[1]), z = Integer.parseInt(p[2]);
                        assertEquals(2, y);
                        int[][] round = {{x - 1, y, z}, {x + 1, y, z}, {x, y, z - 1}, {x, y, z + 1}, {x, y + 1, z}};
                        for (int[] n : round) {
                            Integer kind = at.get(n[0] + " " + n[1] + " " + n[2]);
                            assertTrue(kind != null && kind < DepthShelter.AIR, "the niche is open at " + n[0] + " " + n[1] + " " + n[2]);
                        }
                    }
                }
                assertEquals(8, air);
                assertEquals(1, light);
                for (int x = 0; x <= 1; x++) {
                    for (int z = 0; z <= 1; z++) {
                        for (int y = 0; y <= 1; y++) {
                            int[][] near = {{x - 1, y, z}, {x + 1, y, z}, {x, y, z - 1}, {x, y, z + 1}, {x, y + 1, z}};
                            for (int[] n : near) {
                                Integer kind = at.get(n[0] + " " + n[1] + " " + n[2]);
                                assertTrue(kind != null, "open beside the pocket at " + n[0] + " " + n[1] + " " + n[2]);
                            }
                        }
                        for (int y = -6; y < 0; y++) {
                            assertTrue(!at.containsKey(x + " " + y + " " + z), "the way in is blocked at " + y);
                        }
                    }
                }
                assertTrue(at.size() > 40 && at.size() < 260, "" + at.size());
            }
        }
    }

    @Test
    void eachShelterIsALittleDifferent() {
        assertNotEquals(shape(DepthShelter.cells(7, 1)), shape(DepthShelter.cells(7, 2)));
        assertNotEquals(shape(DepthShelter.cells(7, 1)), shape(DepthShelter.cells(8, 1)));
    }

    private static java.util.Set<String> shape(List<int[]> cells) {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (int[] c : cells) {
            out.add(c[0] + " " + c[1] + " " + c[2]);
        }
        return out;
    }
}
