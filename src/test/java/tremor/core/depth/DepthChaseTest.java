package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthChaseTest {
    private final DepthRoute route = DepthRoute.of(7, 0.5, 160, 0.5);

    @Test
    void itComesEvenlyFromBeyondSightBehindTheFirstShelterAndStopsAtTheWall() {
        assertEquals(route.s(1) - DepthChase.BEHIND, DepthChase.head(route, 0), 1e-9);
        assertEquals(DepthChase.SPEED * 10, DepthChase.head(route, 12) - DepthChase.head(route, 2), 1e-9);
        assertEquals(route.length(), DepthChase.head(route, 1e4), 1e-9);
        // Slower than a sprint-swim, by the brief's 4.6 to 5.6.
        assertEquals(4.6 / 5.6, DepthChase.SPEED / DepthRoute.SWIM, 0.01);
        assertTrue(DepthChase.BEHIND >= 3 * 48 / 4, "far in the fog at the usual visibility when it sets off");
    }

    @Test
    void itEatsEachShelterInTurnOverASecond() {
        for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
            double at = DepthChase.reaches(route, i);
            assertEquals(route.s(i), DepthChase.head(route, at), 1e-9);
            assertEquals(1, DepthChase.left(route, i, at - 0.01), 1e-9);
            assertEquals(0.5, DepthChase.left(route, i, at + DepthChase.BREAK / 2), 1e-9);
            assertEquals(0, DepthChase.left(route, i, at + DepthChase.BREAK), 1e-9);
        }
        assertEquals(0, DepthChase.maw(0), 1e-9);
        assertEquals(1, DepthChase.maw(DepthChase.MAW_SECONDS), 1e-9);
    }

    @Test
    void theFirstFramesPoseIsTheBodyAlongTheWorldsX() {
        DepthChase.Pose p = DepthChase.scene(40, 0.5, 160, 0.5, 48);
        double hx = DepthMotion.headX(40, 0.5), ay = DepthMotion.axisY(40, 160), az = DepthMotion.axisZ(40, 0.5, 48);
        assertArrayEquals(new double[]{hx - 3, 7 - ay, 9 - az}, p.body(3, 7, 9), 1e-9);
    }

    @Test
    void aPoseIsTurnedButNeverRolledAndCatchesOnlyALittlePastItsTeeth() {
        DepthChase.Pose p = DepthChase.pose(route, 20);
        double[][] axes = {p.f(), p.up(), p.side()};
        for (int a = 0; a < 3; a++) {
            for (int b = 0; b < 3; b++) {
                double dot = axes[a][0] * axes[b][0] + axes[a][1] * axes[b][1] + axes[a][2] * axes[b][2];
                assertEquals(a == b ? 1 : 0, dot, 1e-9);
            }
        }
        assertEquals(0, p.side()[1], 1e-9);
        double[] f = p.f();
        // Its teeth stand on its blunt front at its maw's rim, a block back from the tip: a swimmer on its axis may get
        // eight blocks past them before its maw snaps shut on them.
        double teeth = DepthChase.front(DepthChase.MAW_RIM);
        assertEquals(1, teeth, 0.05);
        assertFalse(p.catches(p.x() + f[0] * 2.5, p.y() + f[1] * 2.5, p.z() + f[2] * 2.5), "before its teeth");
        assertFalse(p.catches(p.x() - f[0] * (teeth + 7.9), p.y() - f[1] * (teeth + 7.9), p.z() - f[2] * (teeth + 7.9)),
                "well past them");
        assertTrue(p.catches(p.x() - f[0] * (teeth + 8.1), p.y() - f[1] * (teeth + 8.1), p.z() - f[2] * (teeth + 8.1)),
                "past them by more");
        // Beyond the rim its brow, a little further back off its axis, takes a swimmer only right at it.
        double[] side = p.side();
        double brow = DepthChase.front(30);
        assertFalse(p.catches(p.x() + side[0] * 30 + f[0], p.y() + side[1] * 30 + f[1], p.z() + side[2] * 30 + f[2]));
        assertTrue(p.catches(p.x() + side[0] * 30 - f[0] * (brow - 0.9), p.y() + side[1] * 30 - f[1] * (brow - 0.9),
                p.z() + side[2] * 30 - f[2] * (brow - 0.9)));
    }

    @Test
    void aPlayerWhoSwimsOnAtOnceAndBreathesOnlyWhatTheNextLegNeedsStaysAhead() {
        for (long seed = 0; seed < 200; seed++) {
            DepthRoute r = DepthRoute.of(seed, 0.5, 160, 0.5);
            double t = 0; // seconds since the chase began: the player is at shelter 1
            for (int i = 1; i < r.hole(); i++) {
                double leg = (r.s(i + 1) - r.s(i)) / DepthRoute.SWIM;
                // Vanilla: air comes back 4 a tick (300 in 3.75 s) and goes 1 a tick (15 s); arriving with
                // 300 - 20 * leg before, so breathing the 20 * leg the next leg takes.
                t += leg * 20 / 4 / 20;
                assertTrue(DepthChase.head(r, t) < r.s(i) - DepthChase.CATCH, "caught at shelter " + i + ", seed " + seed);
                t += leg;
            }
            assertTrue(DepthChase.head(r, t) < r.length() - DepthChase.CATCH, "caught at the wall, seed " + seed);
        }
    }
}
