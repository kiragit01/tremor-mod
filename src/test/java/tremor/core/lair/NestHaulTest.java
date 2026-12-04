package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;
import tremor.core.shape.NestStrand;

class NestHaulTest {
    /** A corridor three wide and three high up from the nest at 0 100 0 along z, turning along x at z 9 to 11. */
    private static final PathMap.Cells BEND = (x, y, z) -> y >= 100 && y <= 102
            && (x >= -1 && x <= 1 && z >= -1 && z <= 11 || x >= -1 && x <= 13 && z >= 9 && z <= 11);
    private static final int[] NEST = {0, 100, 0};

    @Test
    void hauledRoundABendTheBodyLagsSwingsOffTheRailsNeverIntoAWallAndGetsThere() {
        NestStrand.Way way = NestStrand.out(BEND, NEST, new int[]{12, 100, 10}, 20, 5);
        NestDrag d = new NestDrag(way.length(), NestDrag.hangArc(way, NEST, way.length()));
        NestHaul.Weight w = new NestHaul.Weight(way, BEND, d, 77);
        double most = 0;
        for (double t = 0; t <= d.end() + NestDrag.GROW + NestDrag.LIFT; t += 0.5) {
            double[] f = w.at(t);
            for (double[] o : new double[][]{{0.29, 0}, {-0.29, 0}, {0, 0.29}, {0, -0.29}}) {
                assertTrue(BEND.open((int) Math.floor(f[0] + o[0]), (int) Math.floor(f[1]), (int) Math.floor(f[2] + o[1])),
                        "in a wall at " + t + ": " + f[0] + " " + f[2]);
            }
            assertEquals(100, f[1], 1e-9, "on the floor");
            if (t > NestDrag.COIL && t < d.end()) {
                double[] rail = way.along(d.arc(t));
                most = Math.max(most, Math.hypot(f[0] - rail[0], f[2] - rail[2]));
            }
            if (t > 0) {
                double[] was = w.at(t - 0.5);
                assertTrue(Math.hypot(f[0] - was[0], f[2] - was[2]) < 0.2, "a jump at " + t);
                assertTrue(Math.abs(NestHaul.wrap(f[3] - was[3])) < 8, "a jerk of its yaw at " + t);
            }
        }
        assertTrue(most > 0.4 && most < 2.0, "off the rails, but held: " + most);
        assertTrue(w.settled(way, d), "at the end of the drag");
        double[] again = new NestHaul.Weight(way, BEND, d, 77).at(40);
        assertEquals(w.at(40)[0], again[0], "the same on every client");
        assertEquals(w.at(40)[3], again[3]);
    }

    @Test
    void theRopeIsTautStraightBetweenTheCornersItBendsRoundNeverThroughABlock() {
        NestStrand.Way way = NestStrand.out(BEND, NEST, new int[]{12, 100, 10}, 20, 5);
        List<double[]> path = new ArrayList<>();
        for (double arc = way.length(); arc > 0; arc -= 0.25) {
            double[] p = way.along(arc);
            path.add(new double[]{p[0], p[1] + 0.06, p[2]});
        }
        path.add(new double[]{0.5, 100.06, 0.5});
        List<double[]> taut = NestHaul.taut(BEND, path, 0.06);
        assertTrue(taut.size() >= 3 && taut.size() < 8, "round the bend in a few straight runs: " + taut.size());
        double whole = 0, pulled = 0;
        for (int i = 1; i < path.size(); i++) {
            whole += Math.hypot(path.get(i)[0] - path.get(i - 1)[0], path.get(i)[2] - path.get(i - 1)[2]);
        }
        for (int i = 1; i < taut.size(); i++) {
            assertTrue(NestHaul.clear(BEND, taut.get(i - 1), taut.get(i), 0.06), "through a block on run " + i);
            pulled += Math.hypot(taut.get(i)[0] - taut.get(i - 1)[0], taut.get(i)[2] - taut.get(i - 1)[2]);
        }
        assertTrue(pulled < whole - 0.3, "shorter than the way it lay along: " + pulled + " of " + whole);
        assertEquals(path.get(0)[0], taut.get(0)[0]);
        assertEquals(0.5, taut.get(taut.size() - 1)[0], "at the nest");
        // In the open, from a step down: straight off the step's edge down to the lower floor, off the floor there.
        PathMap.Cells step = (x, y, z) -> y >= (x < 3 ? 101 : 100) && y <= 104;
        List<double[]> down = new ArrayList<>(); // as a strand's way lies: the lower floor, up the step's face, the top
        for (double x = 6; x > 3.1; x -= 0.25) {
            down.add(new double[]{x, 100.06, 0.5});
        }
        for (double y = 100.06; y < 101; y += 0.25) {
            down.add(new double[]{3.05, y, 0.5});
        }
        for (double x = 2.95; x >= 0; x -= 0.25) {
            down.add(new double[]{x, 101.06, 0.5});
        }
        List<double[]> t = NestHaul.taut(step, down, 0.06);
        assertTrue(t.size() >= 3 && t.size() <= 4, "the floor below, the step's edge, the top: " + t.size());
        for (int i = 1; i < t.size() - 1; i++) {
            assertEquals(3, t.get(i)[0], 0.3, "bent over the edge");
        }
        for (int i = 1; i < t.size(); i++) {
            assertTrue(NestHaul.clear(step, t.get(i - 1), t.get(i), 0.06), "through the step");
        }
    }
}
