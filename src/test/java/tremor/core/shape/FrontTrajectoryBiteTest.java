package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.chase.ChasePace;

/**
 * The wasteland's run on paper: the wave set off {@code 200} behind a player who runs straight for an oil pool whose
 * edge is some 160 ahead. A sprint-jumper must never have the wave's farthest hills reach them on any difficulty; a plain
 * sprinter must on normal and hard, and a walker everywhere.
 */
class FrontTrajectoryBiteTest {
    /** Whether the wave's farthest hills reach a player running at {@code speed} before they are in the oil. */
    private static double gaps;
    private static int n;

    private static boolean reached(double speed, ChasePace.Tuning tuning) {
        gaps = 0;
        n = 0;
        FrontTrajectory wave = new FrontTrajectory();
        double player = 200, oil = 200 + 160;
        for (double t = 0; t < 120; t += 0.05) {
            player += speed * 0.05;
            double toOil = oil - player;
            wave.step(0.05, player - wave.travelled(), toOil, speed, tuning);
            if (toOil <= 0) {
                return false;
            }
            if (toOil < 60 && speed > 6) {
                gaps += player - wave.travelled() - FrontTrajectory.LEAD;
                n++;
            }
            if (player - wave.travelled() - FrontTrajectory.LEAD <= -1) {
                return true;
            }
        }
        return false;
    }

    @Test
    void sprintJumpersGetThroughEverywhereWhilePlainSprintersOnNormalAndHardAndWalkersAreRunDown() {
        for (int d = 1; d <= 3; d++) {
            assertFalse(reached(FrontTrajectory.PACE, FrontTrajectory.tuning(d)), "a sprint-jumper on difficulty " + d);
            System.out.println("wave behind a sprint-jumper on difficulty " + d + ": " + gaps / Math.max(1, n));
            assertTrue(reached(4.3, FrontTrajectory.tuning(d)), "a walker on difficulty " + d + " is run down");
        }
        assertTrue(reached(5.6, FrontTrajectory.tuning(2)), "a plain sprinter on normal is run down");
        assertTrue(reached(5.6, FrontTrajectory.tuning(3)), "a plain sprinter on hard is run down");
    }
}
