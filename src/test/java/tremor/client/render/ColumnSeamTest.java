package tremor.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;


/** The seam of a ledge's corner ({@link Column#seamLength}): nothing of it comes or goes in the open. */
class ColumnSeamTest {
    /** The copies of a seam, as the renderer lays them: {along the axis, out the other way} each. */
    private static List<double[]> copies(double h, double reach, boolean bare) {
        List<double[]> copies = new ArrayList<>();
        int stack = (int) Math.ceil(h);
        for (int k = 1; k <= stack; k++) {
            double off = Column.seamOff(h, k, bare);
            double length = Column.seamLength(reach, h, off);
            for (int s = 0; length - s > Column.SEAM_MIN; s++) {
                copies.add(new double[]{off, length - s});
            }
        }
        return copies;
    }

    @Test
    void reachesOutAtTheFootAndNotAtAllAtTheTop() {
        assertEquals(2.5, Column.seamLength(2.5, 3, 0), 1e-12);
        assertEquals(0, Column.seamLength(2.5, 3, 3), 1e-12);
        assertEquals(0, Column.seamLength(2.5, 0, 0), 1e-12, "a column not risen has no seam");
        double before = Double.MAX_VALUE;
        for (double off = 0; off <= 3; off += 0.05) {
            double length = Column.seamLength(2.5, 3, off);
            assertTrue(length <= before + 1e-12, "shorter the higher up");
            before = length;
        }
    }

    /**
     * As a hill rises and settles, every copy of the seam is, a moment before, either right where it is (it moved a
     * little), or all but inside the stack it slides out of, or (a whole block under its own) in the place of the face
     * behind it, which is out at least as far: none appears a block out in the open, as the steps of the stair it was
     * did at every whole block of height.
     */
    @Test
    void noCopyComesOrGoesInTheOpen() {
        double step = 1e-3, near = 0.05;
        for (boolean bare : new boolean[]{true, false}) {
            for (double share : new double[]{1, 0.6, 0.25}) { // the face behind it as far out, or less
                for (double h = step; h < 6; h += step) {
                    List<double[]> now = copies(h, share * h, bare), next = copies(h + step, share * (h + step), bare);
                    for (double[] c : next) {
                        assertTrue(c[1] <= Column.SEAM_MIN + near || c[0] <= near - 1 || close(c, now, near),
                                "a copy appears in the open at height " + (h + step) + ": " + c[0] + " up, " + c[1] + " out");
                    }
                    for (double[] c : now) {
                        assertTrue(c[1] <= Column.SEAM_MIN + near || c[0] <= near - 1 || close(c, next, near),
                                "a copy vanishes in the open at height " + h + ": " + c[0] + " up, " + c[1] + " out");
                    }
                }
            }
        }
    }

    /**
     * Over a whole block the lowest row goes down into its place (its look is that block's): at the column's own place
     * it covered an edge that had barely risen with the earth under it. Over a cave it stays at the column's own.
     */
    @Test
    void theLowestRowStandsWhereItsLookLies() {
        assertEquals(-0.96, Column.seamOff(0.04, 1, false), 1e-12);
        assertEquals(0, Column.seamOff(0.04, 1, true), 1e-12);
        assertEquals(1.5, Column.seamLength(1.5, 2.5, Column.seamOff(2.5, 3, false)), 1e-12, "as far out as the face under it");
    }

    private static boolean close(double[] copy, List<double[]> others, double near) {
        for (double[] o : others) {
            if (Math.abs(o[0] - copy[0]) <= near && Math.abs(o[1] - copy[1]) <= near) {
                return true;
            }
        }
        return false;
    }
}
