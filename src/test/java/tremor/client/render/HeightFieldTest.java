package tremor.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;

import tremor.core.math.Vec3;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.core.shape.BumpShape;
import tremor.core.shape.Ripple;
import tremor.core.shape.RippleParams;

class HeightFieldTest {
    private static final BumpParams BUMP = BumpParams.defaults();
    private static final RippleParams RIPPLE = RippleParams.defaults();
    private static final BumpFrame FLOOR = BumpFrame.of(new Vec3(10.25, 64, -7.5), Vec3.UNIT_Y, Vec3.UNIT_X);

    @Test
    void withoutRippleItIsExactlyTheBump() {
        Random random = new Random(31);
        HeightField plain = new HeightField(BUMP, FLOOR, 3.7, false, null, 0.4);
        HeightField jittered = new HeightField(BUMP, FLOOR, 3.7, true, null, 0.4);
        for (int i = 0; i < 2000; i++) {
            double x = 10.25 + random.nextGaussian() * 5, y = 64 + random.nextGaussian(), z = -7.5
                    + random.nextGaussian() * 5;
            assertEquals(BumpShape.height(BUMP, FLOOR, x, y, z), plain.at(x, y, z));
            assertEquals(BumpShape.height(BUMP, FLOOR, x, y, z, 3.7), jittered.at(x, y, z));
        }
    }

    @Test
    void rippleRingsDependOnTheDistanceFromWhereTheyWentOut() {
        double age = 0.8;
        HeightField field = new HeightField(BUMP, FLOOR, 0, false, RIPPLE, age);
        Random random = new Random(32);
        boolean raised = false;
        for (int i = 0; i < 2000; i++) {
            double r = random.nextDouble() * 8, angle = random.nextDouble() * 2 * Math.PI;
            double x = 10.25 + r * Math.cos(angle), z = -7.5 + r * Math.sin(angle);
            double dy = (random.nextDouble() * 2 - 1) * 2.5, y = 64 + dy;
            double ripple = field.at(x, y, z) - BumpShape.height(BUMP, FLOOR, x, y, z);
            assertEquals(Ripple.height(RIPPLE, Math.sqrt(r * r + dy * dy), age), ripple, 1e-9, "at r=" + r + " y=" + y);
            raised |= ripple > BumpShape.RENDER_THRESHOLD;
        }
        assertTrue(raised, "the ripple should rise above the threshold somewhere at this age");
    }

    @Test
    void ringsSpreadThroughSpaceOverEverySurfaceTheyReach() {
        // From the ground up a wall in an arc: a point up the wall as far from the strike as one across the floor.
        BumpFrame floor = BumpFrame.of(new Vec3(0, 64, 0), Vec3.UNIT_Y, Vec3.UNIT_Z);
        assertEquals(5, HeightField.ringDistance(floor, 3, 64, 4), 1e-12);
        assertEquals(5, HeightField.ringDistance(floor, 0, 67, 4), 1e-12);
        assertTrue(HeightField.ringDistance(floor, 0, 68, 4) > HeightField.ringDistance(floor, 0, 65, 4),
                "higher up the wall, later");
        // From a wall down onto the floor in a half ring, not stripes straight out from the wall (the user).
        BumpFrame wall = BumpFrame.of(new Vec3(0, 70, 0), Vec3.UNIT_X, Vec3.UNIT_Y);
        assertEquals(5, HeightField.ringDistance(wall, 0, 73, 4), 1e-12);
        assertEquals(5, HeightField.ringDistance(wall, 3, 66, 0), 1e-12);
        assertTrue(HeightField.ringDistance(wall, 4, 68, 1) > HeightField.ringDistance(wall, 1, 68, 1),
                "out on the floor, farther from the wall is farther");
        BumpFrame slope = BumpFrame.of(Vec3.ZERO, new Vec3(1, 1, 0), Vec3.UNIT_Z);
        Vec3 p = slope.side().scale(3).add(slope.forward().scale(-4));
        assertEquals(5, HeightField.ringDistance(slope, p.x(), p.y(), p.z()), 1e-12);
    }

    /**
     * Ground that is the bump's own farther off its plane than a bump usually reaches: as high as on the plane
     * within that, and fading beyond it just as it fades beyond the usual reach.
     */
    @Test
    void ownGroundOffThePlaneIsAsOnIt() {
        BumpParams params = BumpParams.defaults().withAmplitude(6);
        BumpFrame frame = BumpFrame.of(new Vec3(0, 64, 0), Vec3.UNIT_Y, Vec3.UNIT_X);
        HeightField field = new HeightField(params, frame, 0, false, null, 0);
        double on = field.at(1, 64, 2);
        assertTrue(field.at(1, 68, 2) < 0.1 * on, "four blocks off its plane a bump is all but gone");
        assertEquals(on, field.at(1, 68, 2, 6), 1e-12, "but not on ground that is its own six blocks off");
        assertEquals(on, field.at(1, 60, 2, 6), 1e-12, "under the plane as over it");
        assertEquals(field.at(1, 64 + BumpShape.PLANE + 1.5, 2), field.at(1, 64 + 6 + 1.5, 2, 6), 1e-12,
                "beyond it, it fades as ever");
        assertEquals(field.at(1, 68, 2), field.at(1, 68, 2, BumpShape.PLANE), 0, "the usual reach changes nothing");
    }

    /**
     * A torn hill whose middle sinks into a hollow (the pond, the trench of the ritual's escapes) keeps its own ground
     * as it was: the grit and the hollows are those of the place itself. Looked up where the point was moved onto the
     * sinking plane, every block's grit was drawn anew, row after row, and the ground jumped.
     */
    @Test
    void aTornHillKeepsItsOwnGroundAsItsMiddleSinks() {
        BumpParams torn = tremor.core.behavior.Mass.shape(BumpParams.defaults(), 20);
        double free = 9;
        double[][] first = new double[13][13];
        for (double sunk = 0; sunk <= 4; sunk += 0.29) {
            BumpFrame frame = BumpFrame.of(new Vec3(300.5, 200.5 - sunk, -880.5), Vec3.UNIT_Y, Vec3.UNIT_X);
            HeightField field = new HeightField(torn, frame, 7.1, true, null, 0);
            for (int x = -6; x <= 6; x++) {
                for (int z = -6; z <= 6; z++) {
                    double h = field.at(300.5 + x, 200.5, -880.5 + z, free);
                    if (sunk == 0) {
                        first[x + 6][z + 6] = h;
                    } else {
                        assertEquals(first[x + 6][z + 6], h, 1e-9, "at " + x + " " + z + ", sunk " + sunk);
                    }
                }
            }
        }
    }
}
