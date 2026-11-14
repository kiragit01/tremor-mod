package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthUnseenTest {
    /** Each face by its bit: the axis it is square to, and whether it is the cube's far side along it. */
    private static final int[][] FACES = {{1, 0}, {1, 1}, {2, 0}, {2, 1}, {0, 0}, {0, 1}};

    @Test
    void aFaceTheCameraCanSeeIsNeverLeftOut() {
        java.util.Random random = new java.util.Random(7);
        for (int n = 0; n < 200_000; n++) {
            double[] corner = {random.nextDouble() * 12 - 6, random.nextDouble() * 12 - 6, random.nextDouble() * 12 - 6};
            int away = DepthUnseen.away(corner[0], corner[1], corner[2]);
            for (int face = 0; face < 6; face++) {
                int axis = FACES[face][0];
                // How far the camera (at the origin) stands in front of the face's plane, along its outward normal.
                double front = FACES[face][1] == 1 ? -(corner[axis] + 1) : corner[axis];
                if (front > 0) {
                    assertEquals(0, away >> face & 1, "a face turned to the camera is drawn");
                }
                if (front < -DepthUnseen.BEHIND) {
                    assertEquals(1, away >> face & 1, "a face turned away is left out");
                }
            }
        }
    }

    @Test
    void aCubeInFrontShowsThreeFacesAtMost() {
        // Off to one side of the camera along all three axes: only the three faces turned to it can be seen.
        assertEquals(2 | 8 | 32, DepthUnseen.away(3, 4, 5));
        // The camera inside it sees none of its outer faces.
        assertEquals(63, DepthUnseen.away(-0.5, -0.5, -0.5));
    }

    @Test
    void onlyWhatLiesWhollyOutsideASideOfTheViewIsOut() {
        // A view along +x, 45 degrees to each side: its four sides run through the camera.
        double h = Math.sqrt(0.5);
        double[] sides = {h, 0, h, 0, h, 0, -h, 0, h, h, 0, 0, h, -h, 0, 0};
        assertFalse(DepthUnseen.outside(sides, 10, 0, 0, DepthUnseen.OUT));
        assertFalse(DepthUnseen.outside(sides, 10, 9.9, -9.9, DepthUnseen.OUT));
        // Just outside a side, but nearer than its own reach: kept.
        assertFalse(DepthUnseen.outside(sides, 10, 0, 11, DepthUnseen.OUT));
        assertTrue(DepthUnseen.outside(sides, 10, 0, 12.1, DepthUnseen.OUT));
        assertTrue(DepthUnseen.outside(sides, -5, 0, 0, DepthUnseen.OUT), "behind the camera");
        assertFalse(DepthUnseen.outside(sides, -0.5, 0, 0, DepthUnseen.OUT), "the camera's own place");
    }

    @Test
    void aViewTurnedIntoTheBodysAxesCutsTheSamePoints() {
        java.util.Random random = new java.util.Random(11);
        for (int n = 0; n < 2000; n++) {
            // A body facing any way, up or down too (as on the route's slopes and coming up from below).
            double yaw = random.nextDouble() * 2 * Math.PI, pitch = (random.nextDouble() - 0.5) * 3;
            DepthChase.Pose pose = DepthChase.Pose.facing(0, 0, 0, new double[]{Math.cos(pitch) * Math.cos(yaw),
                    Math.sin(pitch), Math.cos(pitch) * Math.sin(yaw)});
            double[] world = new double[16], body = new double[16];
            for (int k = 0; k < 16; k++) {
                world[k] = random.nextDouble() * 2 - 1;
            }
            DepthUnseen.turned(world, pose.f(), pose.up(), pose.side(), body);
            double x = random.nextDouble() * 80 - 40, y = random.nextDouble() * 80 - 40, z = random.nextDouble() * 80 - 40;
            // The same point in the world: so far along each of the body's axes.
            double wx = x * pose.f()[0] + y * pose.up()[0] + z * pose.side()[0], wy = x * pose.f()[1] + y * pose.up()[1]
                    + z * pose.side()[1], wz = x * pose.f()[2] + y * pose.up()[2] + z * pose.side()[2];
            for (int k = 0; k < 16; k += 4) {
                assertEquals(world[k] * wx + world[k + 1] * wy + world[k + 2] * wz + world[k + 3],
                        body[k] * x + body[k + 1] * y + body[k + 2] * z + body[k + 3], 1e-9);
            }
        }
    }
}
