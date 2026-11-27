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
    void aSprinterReachesTheOilWithTheWaveABreathAndTheMarginBehindOnEveryDifficulty() {
        for (ChasePace.Tuning tuning : new ChasePace.Tuning[]{ChasePace.EASY, ChasePace.NORMAL, ChasePace.HARD}) {
            double[] r = run(200, 122, t -> FrontTrajectory.PACE, tuning);
            assertEquals(1, r[0]);
            double wanted = ChasePace.wanted(tuning, FrontTrajectory.PACE) + FrontTrajectory.MARGIN;
            assertEquals(wanted, r[1], 0.3 * wanted);
        }
    }

    /**
     * The owner, 2026-11-26, on the sleeping hills: a second or two lost must not doom a runner who keeps going, and
     * the avalanche must never look like a brake. A sprint-jumper who stops dead for two seconds anywhere on the way
     * (2.5 on easy) still gets into the oil, and once its crest is within 54 blocks of them it never goes slower than
     * its pace behind a sprint-jumper: what they lost stays lost, it is not given back by a wave easing off to their
     * pace or its floor. (A stop while it is still easing from its far pace lets the rest of that easing come nearer.)
     */
    @Test
    void aLostSecondOrTwoDoesNotDoomARunnerWhoKeepsGoingAndTheWaveNeverEasesBack() {
        double chase = FrontTrajectory.PACE * (1 + FrontTrajectory.CLOSING);
        for (int difficulty = 1; difficulty <= 3; difficulty++) {
            double lost = difficulty == 1 ? 2.5 : 2;
            for (double at = 2; at <= 15; at += 0.5) {
                double from = at;
                FrontTrajectory w = new FrontTrajectory();
                double player = 200, toOil = 122;
                for (double t = 0; toOil > 0; t += DT) {
                    double gap = player - w.travelled() - FrontTrajectory.LEAD;
                    assertTrue(gap > 0, "caught on " + difficulty + " after " + lost + " s lost at " + from + " s, "
                            + toOil + " from the oil");
                    if (gap < 30) {
                        assertTrue(w.speed() >= chase - 0.05, "eased off near the runner on " + difficulty + " to "
                                + w.speed() + " at gap " + gap + ", " + lost + " s lost at " + from + " s");
                    }
                    double v = t >= from && t < from + lost ? 0 : FrontTrajectory.PACE;
                    w.step(DT, player - w.travelled(), toOil, v, FrontTrajectory.tuning(difficulty));
                    player += v * DT;
                    toOil -= v * DT;
                }
            }
        }
    }

    /**
     * The owner, 2026-11-27: a sleeping hill's touch does not eat at once, the wave behind gains. A sprint-jumper
     * touched once anywhere on the way (slowed a second to a walk, thrown three blocks back) still gets into the oil on
     * every difficulty; touched twice by the hills on the way, it runs them down before the oil.
     */
    @Test
    void oneTouchIsSurvivedAndTheSecondIsTheWaves() {
        for (int difficulty = 1; difficulty <= 3; difficulty++) {
            for (double at = 3; at <= 16; at += 1) {
                assertEquals(1, touched(difficulty, at, Double.NaN), "one touch at " + at + " s on " + difficulty);
            }
            // The hills on the way are met some 5, 8 and 11 seconds in.
            for (double[] two : new double[][]{{5, 8}, {5, 10}, {8, 10}, {10, 12}}) {
                assertEquals(0, touched(difficulty, two[0], two[1]), "touched at " + two[0] + " and " + two[1]
                        + " s on " + difficulty);
            }
        }
    }

    /** 1 if a sprint-jumper 122 blocks from the oil, touched at {@code first} and {@code second} s (NaN: not), gets in. */
    private static int touched(int difficulty, double first, double second) {
        FrontTrajectory w = new FrontTrajectory();
        double player = 200, toOil = 122, slowUntil = -1;
        for (double t = 0; toOil > 0; t += DT) {
            if (player - w.travelled() - FrontTrajectory.LEAD <= 0) {
                return 0;
            }
            if (Math.abs(t - first) < DT / 2 || Math.abs(t - second) < DT / 2) {
                w.touched();
                slowUntil = t + 1;
                player -= 3;
                toOil += 3;
            }
            double v = t < slowUntil ? 2.5 : FrontTrajectory.PACE;
            w.step(DT, player - w.travelled(), toOil, v, FrontTrajectory.tuning(difficulty));
            player += v * DT;
            toOil -= v * DT;
        }
        return 1;
    }

    /**
     * The owner, 2026-11-17: behind a fast runner no block round them changes until the shore (its carpet reaches
     * {@code FrontField.CARPET_REACH} ahead of the crest), and it is never seen slowing: once its crest is within 54
     * blocks of them its speed only ever rises.
     */
    @Test
    void aSprintJumperKeepsTheCarpetOffUntilTheShoreAndNeverSeesTheWaveSlow() {
        for (int difficulty = 1; difficulty <= 3; difficulty++) {
            FrontTrajectory w = new FrontTrajectory();
            double player = 200, toOil = 122, last = w.speed();
            while (toOil > 0) {
                double gap = player - w.travelled() - FrontTrajectory.LEAD;
                if (toOil > 22) {
                    assertTrue(gap > FrontField.CARPET_REACH - FrontTrajectory.LEAD,
                            "carpet under the runner " + toOil + " from the oil on " + difficulty + ": gap " + gap);
                }
                if (gap < 30) {
                    assertTrue(w.speed() >= last - 1e-9, "slowing near the runner on " + difficulty + " at gap " + gap);
                }
                assertTrue(gap > 0, "caught on " + difficulty);
                last = w.speed();
                w.step(DT, player - w.travelled(), toOil, FrontTrajectory.PACE, FrontTrajectory.tuning(difficulty));
                player += FrontTrajectory.PACE * DT;
                toOil -= FrontTrajectory.PACE * DT;
            }
        }
    }

    @Test
    void whoeverStopsIsRunDownAndAWalkerOnHardIsGainedOn() {
        double[] stop = run(200, 122, t -> t < 16 ? FrontTrajectory.PACE : 0);
        assertEquals(0, stop[0]);
        assertTrue(stop[2] < 16 + 8, "caught after " + stop[2]);
        // A walker on hard is gained on (its floor is faster than a walk) but not by much within the usual run.
        double[] walk = run(200, 122, t -> 4.3, ChasePace.HARD);
        assertTrue(walk[0] == 0 || walk[1] < ChasePace.wanted(ChasePace.HARD, FrontTrajectory.PACE), "walker " + walk[1]);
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
