package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

/** The stain landing loose ({@link DepthOil#splats}): big sharp splats on the texel grid, most of a block by its turn. */
class DepthOilInkTest {
    /** How much of the front face (z = block's z, facing -z) of block (x, y, z) the ink covers, 0..1. */
    private static double covered(List<DepthOil.Ink> ink, int x, int y, int z) {
        int n = 0;
        for (int u = 0; u < 16; u++) {
            for (int v = 0; v < 16; v++) {
                double px = x + (u + 0.5) / 16, py = y + (v + 0.5) / 16;
                n += ink.stream().anyMatch(i -> i.covers(px, py, z, 2, 1)) ? 1 : 0;
            }
        }
        return n / 256.0;
    }

    @Test
    void splatsCoverMostOfABlockByItsTurn() {
        Random random = new Random(5);
        int blocks = 300, nearlyBare = 0, whole = 0;
        double own = 0, withNeighbours = 0, early = 0;
        List<Double> each = new ArrayList<>();
        for (int b = 0; b < blocks; b++) {
            int x = random.nextInt(400) - 200, y = random.nextInt(100), z = random.nextInt(400) - 200;
            double hx = x - 6, hy = y + 0.5, hz = z - 1;
            List<DepthOil.Ink> ink = new ArrayList<>(), all = new ArrayList<>(), start = new ArrayList<>();
            DepthOil.splats(x, y, z, 1, 24, hx, hy, hz, ink);
            for (DepthOil.Ink i : ink) {
                DepthOil.Oblong o = (DepthOil.Oblong) i;
                for (int k = 0; k < 3; k++) {
                    assertEquals(Math.rint(o.lo()[k] * 16), o.lo()[k] * 16, 1e-9, "on the texel grid");
                    assertEquals(Math.rint(o.hi()[k] * 16), o.hi()[k] * 16, 1e-9, "on the texel grid");
                }
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    DepthOil.splats(x + dx, y + dy, z, 1, 24, hx, hy, hz, all);
                }
            }
            DepthOil.splats(x, y, z, 0.05, 24, hx, hy, hz, start);
            double c = covered(ink, x, y, z);
            each.add(c);
            own += c / blocks;
            withNeighbours += covered(all, x, y, z) / blocks;
            early += covered(start, x, y, z) / blocks;
            nearlyBare += c < 0.3 ? 1 : 0;
            whole += c > 0.999 ? 1 : 0;
        }
        each.sort(null);
        System.out.printf("own %.2f (10%% %.2f, 50%% %.2f, 90%% %.2f), with neighbours %.2f, early %.3f, bare %d, whole %d%n",
                own, each.get(blocks / 10), each.get(blocks / 2), each.get(blocks * 9 / 10), withNeighbours, early,
                nearlyBare, whole);
        assertTrue(own > 0.6 && own < 0.9, "about three quarters of a block under its own ink by its turn: " + own);
        assertTrue(withNeighbours > own, "its neighbours' splats spill onto it");
        assertTrue(nearlyBare < blocks / 10, "few blocks turn mostly bare: " + nearlyBare);
        assertTrue(whole < blocks / 2, "loose: not every pixel filled: " + whole);
        assertTrue(early < 0.05, "nothing yet at the very start: " + early);
    }
}
