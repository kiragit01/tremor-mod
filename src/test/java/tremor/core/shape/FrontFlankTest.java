package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import tremor.core.chase.ChasePace;
import tremor.core.math.Vec3;

/**
 * There is no going round the wasteland's wave: whoever runs off to a side of its line is caught, by the server's own
 * rules (the pace of {@link FrontTrajectory} after the player's distance from the front, the ground a knee high under
 * them). It used to end 110 blocks either side of its axis, and one who ran off at 45 degrees got past the end.
 */
class FrontFlankTest {
    /** The ground this high under the player catches them ({@code Wasteland.CATCH_HEIGHT}). */
    private static final double CATCH = 1.5;

    /**
     * When the wave catches one who runs at {@code speed} blocks a second, {@code angle} degrees off the way it goes,
     * from 200 blocks ahead of where it begins (seconds), or NaN if it has not within two minutes. The pace is told
     * the runner's speed the way the server measures it, or only its part along the wave's line.
     */
    private static double caughtAfter(long seed, double angle, double speed, ChasePace.Tuning tuning, boolean alongOnly) {
        double px = 0.5, pz = 0.5;
        double vx = Math.sin(Math.toRadians(angle)) * speed, vz = -Math.cos(Math.toRadians(angle)) * speed;
        FrontTrajectory trajectory = new FrontTrajectory();
        for (int tick = 0; tick < 20 * 120; tick++) {
            double age = tick / 20.0;
            px += vx / 20;
            pz += vz / 20;
            Vec3 here = new Vec3(px, 64, pz);
            double ahead = field(seed, trajectory.travelled(), age, here).ahead(px, pz);
            trajectory.step(0.05, ahead, 1, alongOnly ? Math.max(0, -vz) : speed, tuning);
            if (field(seed, trajectory.travelled(), age, here).at(px, 64, pz) >= CATCH) {
                return age;
            }
        }
        return Double.NaN;
    }

    /** The wave as the server builds it round the player: begun 200 blocks behind them, going toward -z. */
    private static FrontField field(long seed, double travelled, double age, Vec3 player) {
        return new FrontField(0.5, 200.5, 0, -1, travelled, seed, age, Double.NaN, Double.NaN, false, player, player,
                FrontField.MAX_SCAN_RADIUS);
    }

    @Test
    void whoeverRunsOffToASideIsCaught() {
        // A walk, a sprint, a sprint with jumps (measured on the wasteland's ground: 7.0 on average, 7.3 at most).
        double[] speeds = {4.3, 5.6, 7.3};
        for (long seed : new long[]{7, 0x5EEDL, -3}) {
            for (int difficulty = 1; difficulty <= 3; difficulty++) {
                for (double speed : speeds) {
                    for (double angle : new double[]{-90, -60, -45, 30, 45, 60, 90, 120}) {
                        for (boolean alongOnly : new boolean[]{false, true}) {
                            double caught = caughtAfter(seed, angle, speed, FrontTrajectory.tuning(difficulty), alongOnly);
                            assertTrue(caught < 40, "seed " + seed + " difficulty " + difficulty + " speed " + speed
                                    + " at " + angle + " degrees: " + caught);
                        }
                    }
                }
            }
        }
    }
}
