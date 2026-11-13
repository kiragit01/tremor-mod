package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthShelterChainTest {
    @Test
    void theChainHangsUnderTheShellBesideTheThroatOutOfTheWay() {
        for (long seed = 1; seed <= 20; seed++) {
            for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
                double a = seed * 0.7 + i;
                double ax = Math.cos(a), az = Math.sin(a);
                int[] c = DepthShelter.chain(seed, i, ax, az);
                boolean throat = c[0] >= 0 && c[0] <= 1 && c[2] >= 0 && c[2] <= 1;
                assertTrue(!throat && c[1] < 0, "beside the throat, under the shell");
                for (int[] cell : DepthShelter.cells(seed, i, ax, az)) {
                    assertTrue(!(cell[0] == c[0] && cell[2] == c[2] && cell[1] <= c[1]), "nothing under it");
                }
                double ox = c[0] - 0.5, oz = c[2] - 0.5;
                assertTrue(Math.abs(ox * ax + oz * az) / Math.hypot(ox, oz) < 0.75, "square to the way, not in it");
            }
        }
    }

    @Test
    void theFirstShelterHasSeveralLanternsAtDifferentLengthsHangingInOpenWater() {
        for (long seed = 1; seed <= 40; seed++) {
            double a = seed * 0.7 + 1, ax = Math.cos(a), az = Math.sin(a);
            java.util.List<int[]> lamps = DepthShelter.cluster(seed, 1, ax, az);
            assertTrue(lamps.size() == DepthShelter.CLUSTER, "seed " + seed + ": " + lamps.size());
            int[] own = DepthShelter.chain(seed, 1, ax, az), rope = DepthShelter.rope(seed, 1, ax, az);
            java.util.Set<Integer> lengths = new java.util.HashSet<>();
            for (int[] l : lamps) {
                assertTrue(!(l[0] >= 0 && l[0] <= 1 && l[2] >= 0 && l[2] <= 1), "not in the throat");
                assertTrue(lengths.add(l[3]) && l[3] >= 1 && l[3] <= DepthShelter.CLUSTER_LINKS, "each its own length");
                for (int[] o : new int[][]{own, rope}) {
                    assertTrue(Math.max(Math.abs(o[0] - l[0]), Math.abs(o[2] - l[2])) >= 1, "not on the other chains");
                }
                boolean under = false;
                for (int[] cell : DepthShelter.cells(seed, 1, ax, az)) {
                    boolean column = cell[0] == l[0] && cell[2] == l[2];
                    assertTrue(!(column && cell[1] <= l[1]), "the chain and the lantern in open water");
                    under |= column && cell[1] == l[1] + 1 && cell[3] < DepthShelter.AIR;
                }
                assertTrue(under, "hung from the shell");
            }
        }
    }
}
