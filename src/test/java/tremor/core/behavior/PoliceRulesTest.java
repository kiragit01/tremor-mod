package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.SplittableRandom;

import org.junit.jupiter.api.Test;

class PoliceRulesTest {
    @Test
    void sleuthsAreScatteredAtRandomApartOnTheGround() {
        tremor.core.testing.ArrayVoxelGrid g = tremor.core.testing.ArrayVoxelGrid.flatFloor(0);
        g.fill(5, 1, -20, 20, 1, 20, true); // a step up on one side
        SplittableRandom random = new SplittableRandom(11);
        for (int run = 0; run < 20; run++) {
            java.util.List<int[]> placed = PoliceRules.scatter(g, 0.5, 1.2, 0.5, 20, 10, 3, random, 200);
            assertTrue(placed.size() >= 6, "placed " + placed.size());
            double sum = 0, sumSq = 0;
            for (int i = 0; i < placed.size(); i++) {
                int[] p = placed.get(i);
                assertTrue((PoliceRules.faces(g, p[0], p[1], p[2]) >> p[3] & 1) != 0, "on a face it may be on: "
                        + java.util.Arrays.toString(p));
                assertTrue(p[3] == PoliceRules.UP && p[1] == (p[0] >= 5 ? 1 : 0)
                        || p[3] == PoliceRules.WEST && p[0] == 5 && p[1] == 1, "the floor or the step's side: "
                        + java.util.Arrays.toString(p));
                double r = Math.hypot(p[0] + 0.5 - 0.5, p[2] + 0.5 - 0.5);
                assertTrue(r <= 21.5, "within the radius: " + r);
                sum += r;
                sumSq += r * r;
                for (int j = i + 1; j < placed.size(); j++) {
                    int[] q = placed.get(j);
                    double d = Math.sqrt(Math.pow(p[0] - q[0], 2) + Math.pow(p[1] - q[1], 2) + Math.pow(p[2] - q[2], 2));
                    assertTrue(d >= 3, "apart: " + d);
                }
            }
            double mean = sum / placed.size(), spread = Math.sqrt(Math.max(0, sumSq / placed.size() - mean * mean));
            assertTrue(spread > 2, "no ring: their distances from the middle spread " + spread);
        }
    }

    @Test
    void inACaveTheyAreOnTheWallsAndTheRoofTooNotOnlyTheFloor() {
        tremor.core.testing.ArrayVoxelGrid g = tremor.core.testing.ArrayVoxelGrid.cave(0, 5); // floor top 0, roof 5
        g.fill(-20, 1, 3, 20, 4, 20, true); // rock south of a tunnel...
        g.fill(-20, 1, -20, 20, 4, -3, true); // ...and north of it: a tunnel five wide along x
        int[] by = new int[6];
        SplittableRandom random = new SplittableRandom(5);
        for (int run = 0; run < 20; run++) {
            for (int[] p : PoliceRules.scatter(g, 0.5, 2, 0.5, 20, 40, 3, random, 600)) {
                assertTrue((PoliceRules.faces(g, p[0], p[1], p[2]) >> p[3] & 1) != 0, java.util.Arrays.toString(p));
                by[p[3]]++;
            }
        }
        int walls = by[PoliceRules.NORTH] + by[PoliceRules.SOUTH];
        assertTrue(by[PoliceRules.UP] > 0 && by[PoliceRules.DOWN] > 0 && walls > 0, java.util.Arrays.toString(by));
        assertTrue(by[PoliceRules.DOWN] + walls > by[PoliceRules.UP] / 2, "not mostly floors: "
                + java.util.Arrays.toString(by));
    }

    @Test
    void whereBothAreNearTheFloorIsTakenThreeTimesAsOftenAsTheRoof() {
        tremor.core.testing.ArrayVoxelGrid g = tremor.core.testing.ArrayVoxelGrid.cave(0, 5); // floor top 0, roof 5
        SplittableRandom random = new SplittableRandom(9);
        int floors = 0, roofs = 0;
        for (int i = 0; i < 4000; i++) {
            int[] at = PoliceRules.surface(g, 0, 2, 0, 10, random);
            floors += at[3] == PoliceRules.UP && at[1] == 0 ? 1 : 0;
            roofs += at[3] == PoliceRules.DOWN && at[1] == 5 ? 1 : 0;
        }
        assertTrue(floors + roofs == 4000, floors + " floors, " + roofs + " roofs");
        assertTrue(Math.abs(floors / 4000.0 - 0.75) < 0.03, "the floor 3 in 4 (the owner: the floor nearly clear): "
                + floors + " floors, " + roofs + " roofs");
    }

    @Test
    void aSleuthPutRightUnderAPlayerLiesOnTheirFloor() {
        tremor.core.testing.ArrayVoxelGrid g = tremor.core.testing.ArrayVoxelGrid.flatFloor(0);
        java.util.List<int[]> placed = PoliceRules.scatter(g, 3.5, 1.0, -2.5, 0, 1, 0, new SplittableRandom(1), 10);
        assertTrue(placed.size() == 1 && placed.get(0)[0] == 3 && placed.get(0)[1] == 0 && placed.get(0)[2] == -3
                        && placed.get(0)[3] == PoliceRules.UP,
                "at the feet: " + (placed.isEmpty() ? "none" : java.util.Arrays.toString(placed.get(0))));
        PoliceRules.Dust dust = new PoliceRules.Dust(3, 0, -3, 0, 1);
        assertTrue(dust.y() == 1 && dust.face() == PoliceRules.UP, "on the top of its floor block");
        assertTrue(PoliceRules.underFeet(dust.x(), dust.by(), dust.z(), 3.5, 1.0, -2.5), "under the feet at once");
    }

    @Test
    void aSleuthCrawlsAboutItsAreaOverTheGroundUpWallsAndOverSteps() {
        tremor.core.testing.ArrayVoxelGrid g = tremor.core.testing.ArrayVoxelGrid.flatFloor(0);
        g.fill(2, 1, -20, 20, 1, 20, true); // a step up a block
        g.fill(-20, 1, -3, -2, 3, -3, true); // a wall three high
        SplittableRandom random = new SplittableRandom(3);
        PoliceRules.Dust dust = new PoliceRules.Dust(0, 0, 0, 0, 1);
        double travelled = 0, lastX = dust.x(), lastY = dust.y(), lastZ = dust.z();
        boolean stepTop = false, side = false;
        for (int i = 0; i < 6000; i++) {
            dust.step(g, 0.05, random);
            double step = Math.sqrt(Math.pow(dust.x() - lastX, 2) + Math.pow(dust.y() - lastY, 2)
                    + Math.pow(dust.z() - lastZ, 2));
            assertTrue(step <= PoliceRules.CRAWL_SPEED * PoliceRules.PACE_MAX * 0.05 + 1e-9, "never faster: " + step);
            travelled += step;
            lastX = dust.x();
            lastY = dust.y();
            lastZ = dust.z();
            int[] n = PoliceRules.NORMAL[dust.face()];
            assertTrue(g.isSolid(dust.bx(), dust.by(), dust.bz())
                    && !g.isSolid(dust.bx() + n[0], dust.by() + n[1], dust.bz() + n[2]), "on an open face of the ground");
            double[] p = {dust.x(), dust.y(), dust.z()};
            int[] b = {dust.bx(), dust.by(), dust.bz()};
            for (int axis = 0; axis < 3; axis++) {
                double plane = b[axis] + (n[axis] > 0 ? 1 : 0);
                assertTrue(n[axis] != 0 ? Math.abs(p[axis] - plane) < 1e-9 : p[axis] >= b[axis] - 1e-9
                        && p[axis] <= b[axis] + 1 + 1e-9, "its point on its face: " + java.util.Arrays.toString(p)
                        + " on " + java.util.Arrays.toString(b) + " face " + dust.face());
            }
            stepTop |= dust.face() == PoliceRules.UP && dust.by() == 1;
            side |= dust.face() != PoliceRules.UP;
            assertTrue(dust.fromHome() <= PoliceRules.CRAWL_AREA + 0.1, "within its area: " + dust.fromHome());
        }
        assertTrue(travelled > 6000 * 0.05 * 0.5, "it keeps crawling: " + travelled);
        assertTrue(stepTop && side, "up the step's side onto its top: " + stepTop + " " + side);
    }

    @Test
    void offAFloorIntoAWallItGoesOnUpTheWallAndOverAnEdgeDownItsSide() {
        tremor.core.testing.ArrayVoxelGrid g = tremor.core.testing.ArrayVoxelGrid.flatFloor(0);
        g.fill(3, 1, -5, 3, 4, 5, true); // a wall facing west at x 3
        PoliceRules.Dust dust = new PoliceRules.Dust(0, 0, 0, 0, 1); // heading +x, straight at the wall
        SplittableRandom still = new SplittableRandom(1);
        int i = 0;
        while (dust.face() == PoliceRules.UP && i++ < 200) {
            dust.step(g, 0.05, still);
        }
        assertTrue(dust.face() == PoliceRules.WEST && dust.bx() == 3, "on the wall: face " + dust.face());
        double y0 = dust.y();
        dust.step(g, 0.05, still);
        assertTrue(dust.y() > y0 - 1e-9, "on up the wall, not back down: " + y0 + " then " + dust.y());

        tremor.core.testing.ArrayVoxelGrid ledge = tremor.core.testing.ArrayVoxelGrid.flatFloor(0);
        ledge.fill(3, -10, -10, 20, 0, 10, false); // the floor ends at x 3: a drop
        PoliceRules.Dust off = new PoliceRules.Dust(0, 0, 0, 0, 1);
        i = 0;
        while (off.face() == PoliceRules.UP && i++ < 200) {
            off.step(ledge, 0.05, still);
        }
        assertTrue(off.face() == PoliceRules.EAST && off.bx() == 2, "over the edge, down the side: face " + off.face());
        double top = off.y();
        off.step(ledge, 0.05, still);
        assertTrue(off.y() < top + 1e-9, "on down the side: " + top + " then " + off.y());
    }

    @Test
    void oneOnAWallGoesOffAsAPlayerBrushesPast() {
        assertTrue(PoliceRules.touches(10.0, 65.2, 3.5, 10.4, 64, 3.5, 0.6, 1.8), "against the wall beside them");
        assertTrue(PoliceRules.touches(10.5, 65.8, 3.5, 10.5, 64, 3.5, 0.6, 1.8), "the roof over a jumping head");
        assertTrue(!PoliceRules.touches(9.4, 65, 3.5, 10.5, 64, 3.5, 0.6, 1.8), "a step away from the wall");
        assertTrue(!PoliceRules.touches(10.5, 66.5, 3.5, 10.5, 64, 3.5, 0.6, 1.8), "the roof well over the head");
    }

    @Test
    void policeCombNearTheHugeOneEachItsOwnWay() {
        SplittableRandom random = new SplittableRandom(7);
        for (int squad = 0; squad < 50; squad++) {
            double base = random.nextDouble() * Math.PI * 2;
            double[] angles = new double[PoliceRules.MAX_OUT];
            for (int i = 0; i < PoliceRules.MAX_OUT; i++) {
                double[] p = PoliceRules.combPoint(100, -40, i, base, random.nextDouble(), random.nextDouble());
                double d = Math.hypot(p[0] - 100, p[1] + 40);
                assertTrue(d >= PoliceRules.COMB_MIN - 1e-9 && d <= PoliceRules.COMB_MAX + 1e-9, "distance " + d);
                angles[i] = Math.atan2(p[1] + 40, p[0] - 100);
            }
            for (int i = 0; i < angles.length; i++) {
                for (int j = i + 1; j < angles.length; j++) {
                    double apart = Math.abs(Math.IEEEremainder(angles[i] - angles[j], Math.PI * 2));
                    assertTrue(apart > Math.toRadians(40), "police " + i + " and " + j + " " + Math.toDegrees(apart));
                }
            }
        }
    }

    @Test
    void drawnAFewTriesAtATimeTheyLieAsDrawnInOneGo() {
        tremor.core.testing.ArrayVoxelGrid g = tremor.core.testing.ArrayVoxelGrid.cave(0, 5);
        g.fill(-20, 1, 3, 20, 4, 20, true);
        java.util.List<int[]> once = PoliceRules.scatter(g, 0.5, 2, 0.5, 20, 60, 2, new SplittableRandom(3), 600);
        java.util.List<int[]> sliced = new java.util.ArrayList<>();
        SplittableRandom random = new SplittableRandom(3);
        for (int tries = 0; tries < 600; tries += 50) {
            PoliceRules.scatter(g, 0.5, 2, 0.5, 20, 60, 2, random, 50, sliced);
        }
        assertTrue(once.size() > 20, "placed " + once.size());
        assertTrue(once.size() == sliced.size(), once.size() + " against " + sliced.size());
        for (int i = 0; i < once.size(); i++) {
            assertTrue(java.util.Arrays.equals(once.get(i), sliced.get(i)), "the same faces in the same order");
        }
    }
}
