package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthSpineTest {
    private static final int N = DepthBody.LENGTH;

    @Test
    void aStraightPathLeavesOnlyTheSwimmingWaveAndARigidHead() {
        DepthSpine spine = new DepthSpine();
        for (int s = 600; s >= 0; s--) {
            spine.record(s * 0.7, 50, 0);
        }
        DepthChase.Pose pose = DepthChase.Pose.facing(0, 50, 0, new double[]{1, 0, 0});
        double[] dv = new double[N], dw = new double[N];
        spine.offsets(pose, 17.3, dv, dw);
        for (int i = 0; i < N; i++) {
            if (i + 0.5 < DepthSpine.RIGID) {
                assertEquals(0, dv[i], 1e-9);
                assertEquals(0, dw[i], 1e-9);
            }
            assertTrue(Math.abs(dw[i]) < 14 && Math.abs(dv[i]) < 6, "the wave stays a wave at " + i);
        }
        assertTrue(Math.abs(dw[N - 60]) > 0.5 || Math.abs(dw[N - 120]) > 0.5, "the tail swims");
    }

    @Test
    void theBodyBendsThroughTheHeadsPastPath() {
        // The head came round a circle (turning left) no tighter than the body can follow to its tail with its
        // swimming wave on it, and is now at its top facing +x.
        DepthSpine spine = new DepthSpine();
        double r = 1400;
        for (int s = (int) (1.4 * r); s >= 0; s--) {
            double a = -s / r;
            spine.record(r * Math.sin(a), 50, r - r * Math.cos(a));
        }
        DepthChase.Pose pose = DepthChase.Pose.facing(0, 50, 0, new double[]{1, 0, 0});
        double[] dv = new double[N], dw = new double[N];
        double t = 3;
        spine.offsets(pose, t, dv, dw);
        for (int u = 220; u < N; u += 40) {
            double a = -(u + 0.5) / r;
            double[] want = pose.body(r * Math.sin(a), 50, r - r * Math.cos(a));
            assertEquals(want[2], dw[u] - DepthSpine.wave(DepthSpine.ACROSS, u + 0.5, t), 0.6, "slice " + u + " lies on the path");
        }
    }

    @Test
    void aTurnInPlaceNeverTearsIt() {
        // It came along +z and now faces +x without having moved: the path lies square to its head.
        DepthSpine spine = new DepthSpine();
        for (int s = 700; s >= 0; s--) {
            spine.record(0, 50, -s * 0.8);
        }
        DepthChase.Pose pose = DepthChase.Pose.facing(0, 50, 0, new double[]{1, 0, 0});
        double[] dv = new double[N], dw = new double[N];
        spine.offsets(pose, 0, dv, dw);
        for (int i = 1; i < N; i++) {
            assertTrue(Math.abs(dw[i] - dw[i - 1]) <= DepthSpine.MAX_SLOPE + 1e-9, "slope at " + i);
            assertTrue(Math.abs(dv[i] - dv[i - 1]) <= DepthSpine.MAX_SLOPE + 1e-9, "slope at " + i);
        }
        assertTrue(Math.abs(dw[N - 1]) > 40, "the far body still trails off the old way");
    }

    @Test
    void theWaveNeverRepeatsOnAnyOfItsOwnPeriods() {
        double[][] across = DepthSpine.ACROSS;
        for (double period : new double[]{5.3, 8.3, 13.1, 26.2, 41.5}) {
            double most = 0;
            for (double t = 0; t < 60; t += 0.25) {
                most = Math.max(most, Math.abs(DepthSpine.wave(across, 500, t) - DepthSpine.wave(across, 500, t + period)));
            }
            assertTrue(most > 1, "differs over " + period + " s");
        }
    }

    @Test
    void aJumpStartsThePathAfresh() {
        DepthSpine spine = new DepthSpine();
        for (int s = 0; s < 20; s++) {
            spine.record(s, 0, 0);
        }
        spine.record(500, 0, 0);
        assertEquals(1, spine.size());
        spine.record(500.2, 0, 0);
        assertEquals(1, spine.size(), "too near the last to be recorded");
    }
}
