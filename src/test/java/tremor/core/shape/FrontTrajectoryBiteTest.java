package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.chase.ChasePace;

/**
 * The wasteland's run on paper: the wave set off {@code 200} behind a player who runs straight for an oil pool whose
 * edge is some 160 ahead. A sprinter must never have the wave's farthest hills reach them on any difficulty; a walker
 * must on hard and must not on easy.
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
            if (toOil < 60 && speed > 5) {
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
    void sprintersGetThroughEverywhereAndWalkersOnlyOnEasy() {
        for (int d = 1; d <= 3; d++) {
            assertFalse(reached(FrontTrajectory.SPRINT, FrontTrajectory.tuning(d)), "a sprinter on difficulty " + d);
            System.out.println("wave behind a sprinter on difficulty " + d + ": " + gaps / Math.max(1, n));
        }
        assertTrue(reached(4.3, FrontTrajectory.tuning(2)), "a walker on normal is run down");
        assertTrue(reached(4.3, FrontTrajectory.tuning(3)), "a walker on hard is run down");
    }
}
