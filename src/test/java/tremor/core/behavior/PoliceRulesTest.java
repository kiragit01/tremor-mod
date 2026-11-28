package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.SplittableRandom;

import org.junit.jupiter.api.Test;

class PoliceRulesTest {
    @Test
    void sleuthsAreScatteredAtRandomApartOnFloors() {
        tremor.core.testing.ArrayVoxelGrid g = tremor.core.testing.ArrayVoxelGrid.flatFloor(0);
        g.fill(5, 1, -20, 20, 1, 20, true); // a step up on one side
        SplittableRandom random = new SplittableRandom(11);
        for (int run = 0; run < 20; run++) {
            java.util.List<int[]> placed = PoliceRules.scatter(g, 0.5, 1.2, 0.5, 20, 10, 3, random, 200);
            assertTrue(placed.size() >= 6, "placed " + placed.size());
            double sum = 0, sumSq = 0;
            for (int i = 0; i < placed.size(); i++) {
                int[] p = placed.get(i);
                assertTrue(p[1] == (p[0] >= 5 ? 1 : 0), "on the floor of its column: " + java.util.Arrays.toString(p));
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
    void aSleuthPutRightUnderAPlayerLiesOnTheirFloor() {
        tremor.core.testing.ArrayVoxelGrid g = tremor.core.testing.ArrayVoxelGrid.flatFloor(0);
        java.util.List<int[]> placed = PoliceRules.scatter(g, 3.5, 1.0, -2.5, 0, 1, 0, new SplittableRandom(1), 10);
        assertTrue(placed.size() == 1 && placed.get(0)[0] == 3 && placed.get(0)[1] == 0 && placed.get(0)[2] == -3,
                "at the feet: " + (placed.isEmpty() ? "none" : java.util.Arrays.toString(placed.get(0))));
        PoliceRules.Dust dust = new PoliceRules.Dust(3, 0, -3, 0, 1);
        assertTrue(PoliceRules.underFeet(dust.x(), dust.floor(), dust.z(), 3.5, 1.0, -2.5), "under the feet at once");
    }

    @Test
    void aSleuthCrawlsAboutItsAreaOverTheGround() {
        tremor.core.testing.ArrayVoxelGrid g = tremor.core.testing.ArrayVoxelGrid.flatFloor(0);
        g.fill(2, 1, -20, 20, 1, 20, true); // a step up a block, which it climbs
        g.fill(-20, 1, -3, -2, 3, -3, true); // a wall three high, which it turns from
        SplittableRandom random = new SplittableRandom(3);
        PoliceRules.Dust dust = new PoliceRules.Dust(0, 0, 0, 0, 1);
        double travelled = 0, lastX = dust.x(), lastZ = dust.z();
        boolean up = false;
        for (int i = 0; i < 4000; i++) {
            dust.step(g, 0.05, random);
            travelled += Math.hypot(dust.x() - lastX, dust.z() - lastZ);
            double step = Math.hypot(dust.x() - lastX, dust.z() - lastZ);
            assertTrue(step <= PoliceRules.CRAWL_SPEED * PoliceRules.PACE_MAX * 0.05 + 1e-9, "never faster: " + step);
            lastX = dust.x();
            lastZ = dust.z();
            int column = (int) Math.floor(dust.x()) >= 2 ? 1 : 0;
            if ((int) Math.floor(dust.z()) == -3 && (int) Math.floor(dust.x()) <= -2) {
                throw new AssertionError("crawled into the wall at " + dust.x() + " " + dust.z());
            }
            assertTrue(dust.floor() == column, "on its ground: " + dust.floor() + " at x " + dust.x());
            up |= dust.floor() == 1;
            assertTrue(dust.fromHome() <= PoliceRules.CRAWL_AREA + 0.1, "within its area: " + dust.fromHome());
        }
        assertTrue(travelled > 4000 * 0.05 * 0.5, "it keeps crawling: " + travelled);
        assertTrue(up, "it climbed the step");
    }

    @Test
    void aSleuthIsUnderFeetStandingOrCrouchingRightOverIt() {
        assertTrue(PoliceRules.underFeet(10.5, 64, 3.5, 10.6, 65, 3.4), "standing on it");
        assertTrue(PoliceRules.underFeet(10.5, 64, 3.5, 10.9, 65.4, 3.5), "a little off, a little up");
        assertTrue(!PoliceRules.underFeet(10.5, 64, 3.5, 11.2, 65, 3.5), "a step aside");
        assertTrue(!PoliceRules.underFeet(10.5, 64, 3.5, 10.5, 67, 3.5), "jumping over it");
        assertTrue(!PoliceRules.underFeet(10.5, 64, 3.5, 10.5, 64, 3.5), "a block lower");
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
}
