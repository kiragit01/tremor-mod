package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthAnchorTest {
    /** A player who stays where they arrived has the scene exactly where it always was. */
    @Test
    void staysWithAPlayerWhoStays() {
        DepthAnchor a = new DepthAnchor(0.5, 110, 0.5);
        for (int tick = 0; tick < 2000; tick++) {
            a.step(0.5, 110, 0.5, 1, 0, tick > 700);
        }
        assertEquals(0.5, a.x(1), 1e-9);
        assertEquals(110, a.y(1), 1e-9);
        assertEquals(0.5, a.z(1), 1e-9);
    }

    /** Swimming off level, up or down at a sprint-swim, the scene keeps within a few blocks of the player. */
    @Test
    void keepsToAPlayerWhoSwimsOffAnyWay() {
        double[][] ways = {{1, 0, 0}, {0, 0, -1}, {0.6, 0, 0.8}, {0, 1, 0}, {0, -1, 0}, {0.5, 0.7, -0.5}};
        for (double[] w : ways) {
            DepthAnchor a = new DepthAnchor(0.5, 110, 0.5);
            double px = 0.5, py = 110, pz = 0.5, worst = 0;
            for (int tick = 0; tick < DepthMotion.END * 20; tick++) {
                px += w[0] * DepthRoute.SWIM / 20;
                py += w[1] * DepthRoute.SWIM / 20;
                pz += w[2] * DepthRoute.SWIM / 20;
                a.step(px, py, pz, 1, 0, false);
                worst = Math.max(worst, Math.sqrt(sq(px - a.x(1)) + sq(py - a.y(1)) + sq(pz - a.z(1))));
            }
            assertTrue(worst < DepthRoute.SWIM * DepthAnchor.EASE * Math.sqrt(1.5) + 0.5, "it fell " + worst + " behind");
            assertTrue(worst > 1, "it is eased, not glued: " + worst);
        }
    }

    /** It never jumps: a tick moves it a small share of the way to the player, however far they went at once. */
    @Test
    void nothingJumps() {
        DepthAnchor a = new DepthAnchor(0, 100, 0);
        a.step(40, 100, 0, 1, 0, false);
        assertTrue(a.x(1) < 2, "a teleport of 40 blocks moved it " + a.x(1) + " in a tick");
        assertEquals(0, a.x(0), 1e-9);
        assertEquals(a.x(1) / 2, a.x(0.5), 1e-9);
    }

    /**
     * Once the creature has come (going +x, its flank toward +z), swimming at the flank does not push it back, swimming
     * away from it brings it after the player, and along it and up and down it follows as before.
     */
    @Test
    void theFlankHoldsItsGroundButComesAfter() {
        DepthAnchor a = new DepthAnchor(0, 100, 0);
        for (int tick = 0; tick < 200; tick++) {
            a.step(30, 120, 9, 1, 0, true); // 9 blocks toward the flank, 30 along it, 20 up
        }
        assertEquals(0, a.z(1), 1e-9, "the flank gave way");
        assertEquals(30, a.x(1), 0.1);
        assertEquals(120, a.y(1), 0.1);
        for (int tick = 0; tick < 200; tick++) {
            a.step(30, 120, -9, 1, 0, true); // and 9 blocks away from it
        }
        assertEquals(-9, a.z(1), 0.1, "the flank did not come after them");
        // Slanted ways too: the flank of a way (wx, wz) lies toward (-wz, wx).
        DepthAnchor b = new DepthAnchor(0, 100, 0);
        double wx = Math.cos(1.1), wz = Math.sin(1.1);
        for (int tick = 0; tick < 200; tick++) {
            b.step(-wz * 7, 100, wx * 7, wx, wz, true);
        }
        assertEquals(0, Math.hypot(b.x(1), b.z(1)), 1e-9);
    }

    /**
     * The whole first frame round a player who sprint-swims off from the moment of arrival and never stops, any way
     * (level along the creature's way, against it, away from its flank, up, down): while its eye is open on them
     * (51 to 56.5 s) its hide is within the lantern's reach of twenty blocks or so, as it is for one who stayed, and
     * it was beyond sight when its way was chosen. One who swims toward the flank comes up against it (in the game
     * the hide pushes them off; here they pass into it), since it does not back away.
     */
    @Test
    void theEyeOpensBesideAPlayerWhoNeverStoppedSwimming() {
        double wx = 0.5, wz = -Math.sqrt(0.75); // the way chosen for a player facing +z
        double[][] swims = {{0, 0, 0}, {0, 0, 1}, {0, 0, -1}, {wx, 0, wz}, {-wx, 0, -wz}, {wz, 0, -wx}, {0, 1, 0}, {0, -1, 0},
                {0.6, 0.5, 0.62}};
        for (double[] w : swims) {
            DepthAnchor a = new DepthAnchor(0.5, 110, 0.5);
            double px = 0.5, py = 110.9, pz = 0.5;
            for (int tick = 0; tick < DepthMotion.END * 20; tick++) {
                double t = tick / 20.0;
                px += w[0] * DepthRoute.SWIM / 20;
                py += w[1] * DepthRoute.SWIM / 20;
                pz += w[2] * DepthRoute.SWIM / 20;
                boolean flank = t >= DepthMotion.WAY_AT;
                a.step(px, py, pz, flank ? wx : 1, flank ? wz : 0, flank);
                DepthChase.Pose pose = DepthChase.scene(t, a.x(1), a.y(1), a.z(1), 48, true, flank ? wx : 1, flank ? wz : 0);
                double[] b = pose.body(px, py, pz);
                double out = DepthBody.outside(b[0], b[1], b[2]);
                String swim = "swimming " + java.util.Arrays.toString(w) + " at " + t + " s: the hide " + out + " off";
                if (Math.abs(t - DepthMotion.WAY_AT) < 0.03) {
                    assertTrue(out > 48 + 4, swim + ", in sight as its way is chosen");
                }
                if (t >= DepthMotion.OPEN_AT && t < DepthMotion.LEAVE_AT) {
                    boolean atTheFlank = w[0] * -wz + w[2] * wx > 1e-6;
                    assertTrue(out < 20 && (atTheFlank || out > 2), swim);
                }
            }
        }
    }

    private static double sq(double v) {
        return v * v;
    }
}
