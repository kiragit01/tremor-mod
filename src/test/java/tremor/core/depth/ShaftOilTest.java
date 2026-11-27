package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The oil on a shaft's rock ({@link ShaftOil}): the steps read through it, thinning out off the shaft, breathing down the walls. */
class ShaftOilTest {
    /** A stair up along x: six steps, each a cell on and a cell up, three cells of air over each, in rock. */
    static int[] stair() {
        int[] cells = new int[3 * 18];
        for (int s = 0, n = 0; s < 6; s++) {
            for (int h = 0; h < 3; h++, n += 3) {
                cells[n] = s;
                cells[n + 1] = s + h;
                cells[n + 2] = 0;
            }
        }
        return cells;
    }

    static ShaftOil oil(int[] cells) {
        Set<Long> open = new HashSet<>();
        for (int i = 0; i < cells.length; i += 3) {
            open.add(key(cells[i], cells[i + 1], cells[i + 2]));
        }
        return new ShaftOil(cells, (x, y, z) -> open.contains(key(x, y, z)));
    }

    static long key(int x, int y, int z) {
        return ((long) x & 0xFFFFF) << 40 | ((long) y & 0xFFFFF) << 20 | (long) z & 0xFFFFF;
    }

    /**
     * The roof and walls all but whole in the oil, the treads much less, the oil pooled at their backs and the middle of
     * their edges bare (rows 0 and 1 of an up face here: toward the step below; texels 4 to 11 across), on every seed.
     */
    @Test
    void theRoofAndWallsAreDarkerThanTheTreadsWhoseEdgesStayBare() {
        for (long seed = 1; seed <= 8; seed++) {
            List<ShaftOil.Face> faces = oil(stair()).faces(seed);
            double[] black = new double[5], all = new double[5]; // roof, walls, treads, their edges' middles, their backs
            for (ShaftOil.Face f : faces) {
                if (f.x() < 1 || f.x() > 5 || f.z() != 0 && f.side() < 2 || f.side() == 4) {
                    continue; // the stair's own roof, walls and treads (not the foot's floor, the rock past its top, fronts)
                }
                int kind = f.side() == 0 ? 0 : f.side() == 1 ? 2 : 1;
                for (int i = 0; i < 256; i++) {
                    int v = i >> 4, u = i & 15, part = kind != 2 ? -1 : v <= 1 && u >= 4 && u <= 11 ? 3 : v >= 14 ? 4 : -1;
                    double d = f.depth()[i];
                    black[kind] += d > 0 ? 1 : 0;
                    all[kind]++;
                    if (part > 0) {
                        black[part] += d > 0 ? 1 : 0;
                        all[part]++;
                    }
                }
            }
            double roof = black[0] / all[0], walls = black[1] / all[1], treads = black[2] / all[2];
            double edges = black[3] / all[3], backs = black[4] / all[4];
            String at = "seed " + seed + ": roof " + roof + ", walls " + walls + ", treads " + treads + ", their edges "
                    + edges + ", backs " + backs;
            assertTrue(roof > 0.85 && walls > 0.75, at);
            assertTrue(treads > 0.1 && treads < 0.7, at);
            assertTrue(edges < 0.15 && backs > edges + 0.25, at);
        }
    }

    @Test
    void itThinsOutOffTheShaftAndBreathesDownTheWalls() {
        int[] cells = stair();
        List<ShaftOil.Face> faces = oil(cells).faces(3);
        assertTrue(faces.size() > 20, "faces " + faces.size());
        for (ShaftOil.Face f : faces) {
            double near = Double.MAX_VALUE;
            for (int i = 0; i < cells.length; i += 3) {
                near = Math.min(near, Math.hypot(Math.hypot(f.x() - cells[i], f.y() - cells[i + 1]), f.z() - cells[i + 2]));
            }
            assertTrue(near <= ShaftOil.REACH + 1, "oil " + near + " blocks off the shaft");
            if (f.side() >= 2) { // up a wall the breath comes later: the swell runs down it
                for (int v = 0; v < 15; v++) {
                    assertEquals(1 / ShaftOil.LENGTH, f.phase()[16 * (v + 1) + 5] - f.phase()[16 * v + 5], 1e-9);
                }
            }
        }
        for (double t = 0; t < 12; t += 0.37) {
            assertTrue(Math.abs(ShaftOil.breath(t, 0.3)) <= ShaftOil.BREATH + 1e-12);
        }
    }
}
