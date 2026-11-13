package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.chase.ChasePace;

class FrontTrajectoryTest {
    private static final double DT = 0.05;

    /** A player starting {@code behind} blocks ahead of the crest and {@code toOil} from the oil, at {@code speed}. */
    private static double[] run(double behind, double toOil, java.util.function.DoubleUnaryOperator speed) {
        return run(behind, toOil, speed, ChasePace.NORMAL);
    }

    private static double[] run(double behind, double toOil, java.util.function.DoubleUnaryOperator speed,
                                ChasePace.Tuning tuning) {
        FrontTrajectory w = new FrontTrajectory();
        double player = behind, start = behind;
        for (double t = 0; t < 60; t += DT) {
            double before = w.travelled(), v = w.speed();
            double gap = player - w.travelled() - FrontTrajectory.LEAD, left = toOil - (player - start);
            if (left <= 0) {
                return new double[]{1, gap, w.speed()};
            }
            if (gap <= 0) {
                return new double[]{0, left, t};
            }
            w.step(DT, player - w.travelled(), left, speed.applyAsDouble(t), tuning);
            // Never backward, never further than the speed allows, the speed changing smoothly.
            assertTrue(w.travelled() >= before, "backward at " + t);
            assertTrue(w.travelled() - before <= Math.max(v, w.speed()) * DT + 1e-9, "step at " + t);
            assertTrue(Math.abs(w.speed() - v) <= FrontTrajectory.ACCEL * DT + 1e-9, "speed jump at " + t);
            player += speed.applyAsDouble(t) * DT;
        }
        return new double[]{-1, 0, 0};
    }

    @Test
    void aSprinterReachesTheOilWithTheWaveABreathBehindOnEveryDifficulty() {
        for (ChasePace.Tuning tuning : new ChasePace.Tuning[]{ChasePace.EASY, ChasePace.NORMAL, ChasePace.HARD}) {
            double[] r = run(200, 122, t -> FrontTrajectory.SPRINT, tuning);
            assertEquals(1, r[0]);
            double wanted = ChasePace.wanted(tuning, FrontTrajectory.SPRINT);
            assertEquals(wanted, r[1], 0.3 * wanted);
        }
    }

    @Test
    void whoeverStopsIsRunDownAndAWalkerOnHardIsGainedOn() {
        double[] stop = run(200, 122, t -> t < 16 ? FrontTrajectory.SPRINT : 0);
        assertEquals(0, stop[0]);
        assertTrue(stop[2] < 16 + 8, "caught after " + stop[2]);
        // A walker on hard is gained on (its floor is faster than a walk) but not by much within the usual run.
        double[] walk = run(200, 122, t -> 4.3, ChasePace.HARD);
        assertTrue(walk[0] == 0 || walk[1] < ChasePace.wanted(ChasePace.HARD, FrontTrajectory.SPRINT), "walker " + walk[1]);
    }

    @Test
    void followerNeverGoesBackAndKeepsUp() {
        FrontTrajectory w = new FrontTrajectory();
        FrontTrajectory.Follower f = new FrontTrajectory.Follower();
        double last = Double.NEGATIVE_INFINITY, time = 0;
        for (int tick = 0; tick < 600; tick++) {
            w.step(DT, 1000, 100, tick < 300 ? 5.6 : 0, ChasePace.NORMAL);
            if (tick % 5 == 0) {
                f.report(w.travelled(), w.speed(), (tick + 1) * DT);
            }
            // Frames at an uneven rate between the ticks.
            for (int k = 0; k < 3; k++) {
                time += DT / 3 * (k == 1 ? 1.4 : 0.8);
                double at = f.at(time);
                assertTrue(at >= last, "back at " + time);
                assertTrue(last == Double.NEGATIVE_INFINITY || at - last <= FrontTrajectory.FAR_SPEED * 1.6 * DT, "step at " + time + ": " + (at - last));
                last = at;
            }
        }
        assertEquals(w.travelled(), last, 2);
    }
}
