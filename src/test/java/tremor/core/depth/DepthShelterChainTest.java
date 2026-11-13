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
                for (int[] cell : DepthShelter.cells(seed, i)) {
                    assertTrue(!(cell[0] == c[0] && cell[2] == c[2] && cell[1] <= c[1]), "nothing under it");
                }
                double ox = c[0] - 0.5, oz = c[2] - 0.5;
                assertTrue(Math.abs(ox * ax + oz * az) / Math.hypot(ox, oz) < 0.75, "square to the way, not in it");
            }
        }
    }
}
