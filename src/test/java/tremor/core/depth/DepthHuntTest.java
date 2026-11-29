package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.chase.ChasePace;

class DepthHuntTest {
    private static final double PACE = DepthRoute.SWIM, DT = 0.05;

    @Test
    void aPlayerFleeingAtFullPaceKeepsItABreathBehindOnEveryDifficulty() {
        for (ChasePace.Tuning t : new ChasePace.Tuning[]{ChasePace.EASY, ChasePace.NORMAL, ChasePace.HARD}) {
            DepthHunt h = DepthHunt.behind(0, 100, 0, 0, 1, 48, 0);
            double pz = 0, least = Double.MAX_VALUE;
            for (int n = 0; n < 20 * 120; n++) {
                pz -= PACE * DT;
                h.step(DT, t, PACE, 0, 100, pz, 0, 0, -PACE, null);
                if (n > 20 * 40) {
                    least = Math.min(least, h.behind(0, 100, pz));
                }
            }
            double wanted = ChasePace.wanted(t, PACE);
            assertTrue(least > 0, "never caught");
            assertEquals(wanted, h.behind(0, 100, pz), 0.25 * wanted, "near its wanted gap");
        }
    }

    @Test
    void aPlayerThatStopsIsCaughtAndOneThatHidesIsWaitedFor() {
        DepthHunt h = DepthHunt.behind(0, 100, 0, 1, 0, 48, 0);
        for (int n = 0; n < 20 * 40; n++) {
            h.step(DT, ChasePace.NORMAL, PACE, 0, 100, 0, 0, 0, 0, DepthHunt.holdPoint(0, 100, 0, 1, 0, ChasePace.NORMAL, PACE));
        }
        double wanted = ChasePace.wanted(ChasePace.NORMAL, PACE);
        assertEquals(wanted + DepthHunt.LURK_BACK, h.behind(0, 100, 0), 1.5, "holds off a little beyond its wanted distance");
        int n = 0;
        while (h.behind(0, 100, 0) > 0 && n < 20 * 30) {
            h.step(DT, ChasePace.NORMAL, PACE, 0, 100, 0, 0, 0, 0, null);
            n++;
        }
        assertTrue(n < 20 * 10, "then comes on and catches within seconds: " + n);
    }

    @Test
    void holdingOffItSwaysAndRisesAndFallsAndNeverComesIn() {
        DepthHunt h = DepthHunt.behind(0, 100, 0, 1, 0, 48, 0);
        double[] hold = DepthHunt.holdPoint(0, 100, 0, 1, 0, ChasePace.NORMAL, PACE);
        double least = Double.MAX_VALUE, lowZ = 1e9, highZ = -1e9, lowY = 1e9, highY = -1e9;
        for (int n = 0; n < 20 * 60; n++) {
            h.step(DT, ChasePace.NORMAL, PACE, 0, 100, 0, 0, 0, 0, hold);
            if (n > 20 * 20) {
                least = Math.min(least, h.behind(0, 100, 0));
                lowZ = Math.min(lowZ, h.z());
                highZ = Math.max(highZ, h.z());
                lowY = Math.min(lowY, h.y());
                highY = Math.max(highY, h.y());
            }
        }
        assertTrue(highZ - lowZ > 6, "sways across the view: " + (highZ - lowZ));
        assertTrue(highY - lowY > 2, "rises and falls: " + (highY - lowY));
        assertTrue(least > ChasePace.wanted(ChasePace.NORMAL, PACE), "never comes in: " + least);
    }

    @Test
    void aStepAsideIsFollowedWithWeight() {
        // Far off, facing the player, who steps aside some seven degrees.
        DepthHunt h = new DepthHunt(200, 100, 0, new double[]{-1, 0, 0});
        double[] before = h.heading();
        for (int n = 0; n < 10; n++) {
            h.step(DT, ChasePace.NORMAL, PACE, 0, 100, 25, 0, 0, 0, null);
        }
        double[] now = h.heading();
        double turned = Math.acos(Math.min(1, before[0] * now[0] + before[1] * now[1] + before[2] * now[2]));
        assertTrue(turned < DepthHunt.TURN * 0.5 / 3, "slow to start: " + Math.toDegrees(turned));
        for (int n = 0; n < 20 * 6; n++) {
            h.step(DT, ChasePace.NORMAL, PACE, 0, 100, 25, 0, 0, 0, null);
        }
        double[] f = h.heading(), to = {-h.x(), 0, 25 - h.z()};
        double off = Math.acos(Math.min(1, (f[0] * to[0] + f[2] * to[2]) / Math.hypot(to[0], to[2])));
        assertTrue(off < Math.toRadians(1.5), "then faces them: " + Math.toDegrees(off));
    }

    @Test
    void itHoldsOffForThreeQuartersOfTheGraceButNeverLessThanABreath() {
        assertTrue(DepthHunt.lurks(ChasePace.NORMAL, 4.4) && !DepthHunt.lurks(ChasePace.NORMAL, 4.6));
        assertTrue(DepthHunt.lurks(ChasePace.EASY, 5.9) && !DepthHunt.lurks(ChasePace.EASY, 6.1));
        assertTrue(DepthHunt.lurks(ChasePace.HARD, 3.9) && !DepthHunt.lurks(ChasePace.HARD, 4.1));
    }

    @Test
    void itNeverTurnsFasterThanItsRate() {
        DepthHunt h = new DepthHunt(0, 100, 0, new double[]{1, 0, 0});
        double[] before = h.heading();
        for (int n = 0; n < 200; n++) {
            h.step(DT, ChasePace.HARD, PACE, -50, 100, 3, 0, 0, 0, null);
            double[] now = h.heading();
            double cos = before[0] * now[0] + before[1] * now[1] + before[2] * now[2];
            assertTrue(Math.acos(Math.min(1, cos)) <= DepthHunt.TURN * DT + 1e-9);
            before = now;
        }
    }
}
