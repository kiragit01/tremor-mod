package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import tremor.core.math.Vec3;

class FrontFieldTest {
    private static final double SPEED = 14;
    private static final long SEED = 0x5EEDL;

    /** A front starting at z = 216 and moving toward -z, as in the wasteland. */
    private static FrontField field(double age) {
        return new FrontField(0.5, 216.5, 0, -1, SPEED * age, SEED, age, new Vec3(0, 64, 100), null, 72);
    }

    /** Where along z the front line is at that age. */
    private static double frontZ(double age) {
        return 216.5 - SPEED * age;
    }

    @Test
    void nothingBeforeTheStartNorFarAhead() {
        assertEquals(0, field(0).at(0, 64, 216.5));
        FrontField f = field(10);
        for (double x = -60; x <= 60; x += 3) {
            assertEquals(0, f.at(x, 64, frontZ(10) - 45), "far ahead at x " + x);
        }
    }

    @Test
    void crestHeightOnceGrown() {
        FrontField f = field(10);
        // Within the full width of the front; it fades out toward its ends.
        for (double x = -50; x <= 50; x += 2) {
            double h = f.at(x, 64, frontZ(10));
            assertTrue(h >= FrontField.CREST_MIN - 1e-9 && h <= FrontField.CREST_MAX + 1e-9, "crest " + h + " at x " + x);
        }
    }

    @Test
    void crestMovesAtTheSpeed() {
        for (double x = -30; x <= 30; x += 10) {
            double a = crestZ(field(10), x), b = crestZ(field(12), x);
            assertEquals(SPEED * 2, a - b, 0.3, "at x " + x);
        }
    }

    /** z of the highest point along x within the ridge (behind the swarm). */
    private static double crestZ(FrontField f, double x) {
        double best = -1, bestZ = Double.NaN;
        // Moving toward -z, how far z = 0 lies ahead of the line is the line's own z.
        double z0 = f.ahead(x, 0);
        for (double z = z0 - 3; z <= z0 + 15; z += 0.01) {
            double h = f.at(x, 64, z);
            if (h > best) {
                best = h;
                bestZ = z;
            }
        }
        return bestZ;
    }

    @Test
    void fadesAwayFromTheViewer() {
        Vec3 viewer = new Vec3(0.5, 64, frontZ(10) - 20);
        FrontField f = new FrontField(0.5, 216.5, 0, -1, SPEED * 10, SEED, 10, viewer, viewer, 84);
        assertEquals(field(10).at(0.5, 64, frontZ(10)), f.at(0.5, 64, frontZ(10)), 1e-9);
        assertEquals(0, f.at(84 - FrontField.FOLLOW + 1, 64, frontZ(10)));
        assertEquals(0, field(10).at(FrontField.HALF_WIDTH + FrontField.SIDE_RAGGED + 1, 64, frontZ(10)));
    }

    @Test
    void withinBoundsAndSmooth() {
        withinBoundsAndSmooth(null);
        withinBoundsAndSmooth(new Vec3(3, 64, 120));
    }

    private static void withinBoundsAndSmooth(Vec3 viewer) {
        for (double age = 0; age <= 20; age += 0.37) {
            FrontField f = new FrontField(0.5, 216.5, 0, -1, SPEED * age, SEED, age, new Vec3(0, 64, 100), viewer, 72);
            FrontField g = new FrontField(0.5, 216.5, 0, -1, SPEED * (age + 0.05), SEED, age + 0.05, new Vec3(0, 64, 100), viewer, 72);
            double fz = frontZ(age);
            for (double x = -50; x <= 50; x += 1.3) {
                for (double z = fz - 55; z <= fz + 45; z += 0.9) {
                    double h = f.at(x, 64, z);
                    assertTrue(h >= 0 && h <= f.maxHeight() + 1e-9, "bounds " + h + " max " + f.maxHeight());
                    assertTrue(Math.abs(f.at(x + 0.05, 64, z) - h) < 0.25, "step in x at " + x + "," + z);
                    assertTrue(Math.abs(f.at(x, 64, z + 0.05) - h) < 0.25, "step in z at " + x + "," + z);
                    // The face (8 blocks, up to 22 high) passes at 14 blocks a second: up to ~1.7 a tick there.
                    assertTrue(Math.abs(g.at(x, 64, z) - h) < 2.0, "step in time at " + x + "," + z + " age " + age);
                }
            }
        }
    }
}
