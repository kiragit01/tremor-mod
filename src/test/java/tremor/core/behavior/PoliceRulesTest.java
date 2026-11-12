package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.SplittableRandom;

import org.junit.jupiter.api.Test;

class PoliceRulesTest {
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
