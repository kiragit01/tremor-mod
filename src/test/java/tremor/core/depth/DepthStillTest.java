package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.chase.ChasePace;

/** The first meeting's stop of time: its pace, the view's cone, and the hunt standing still with it. */
class DepthStillTest {
    @Test
    void timeEasesToAStopAndBackSoftlyAtBothEnds() {
        assertEquals(1, DepthStill.pace(0), 1e-12);
        assertEquals(0, DepthStill.pace(1), 1e-12);
        assertTrue(DepthStill.pace(0.05) > 0.99 && DepthStill.pace(0.95) < 0.01, "soft at both ends");
        for (int n = 0; n < 100; n++) {
            assertTrue(DepthStill.pace((n + 1) / 100.0) <= DepthStill.pace(n / 100.0), "never back the wrong way");
        }
    }

    @Test
    void theViewTurnsFreelyInsideTheConeAndBrakesSoftlyTowardItsEdge() {
        double cone = 14;
        assertEquals(1, DepthStill.brake(0, 0, 1, 0, cone)[0], 0.01, "the first degree is all but turned");
        double[] off = {0, 0};
        double last = 0;
        for (int n = 0; n < 300; n++) {
            off = DepthStill.brake(off[0], off[1], 1, 0.5, cone);
            double r = Math.hypot(off[0], off[1]);
            assertTrue(r < cone, "never past the edge");
            assertTrue(r >= last, "it keeps turning the way it is turned");
            if (n == 13) {
                assertTrue(r < 0.8 * 15.65, "slower and slower toward the edge: " + r);
            }
            last = r;
        }
        assertTrue(last > cone - 0.1, "all but at the edge");
        double[] back = DepthStill.brake(off[0], off[1], -5, 0, cone);
        assertEquals(off[0] - 5, back[0], 1e-9, "back toward the middle freely");
        assertArrayEquals(off, DepthStill.brake(off[0], off[1], 0, 0, cone), 1e-12, "left alone it stays");
    }

    @Test
    void theRunStandsStillButTheLampWorksOnTheOilAtOnce() {
        DepthTunnels t = DepthTunnels.of(5);
        DepthOilHunt hunt = new DepthOilHunt(t, DepthAct.NORMAL, ChasePace.NORMAL);
        hunt.setOff();
        DepthBar bar = hunt.bars().get(0);
        int at = bar.crossing().at() - 8;
        tick(hunt, t, at, 1, false, 80);
        assertTrue(bar.shut(), "out at the player, the way shut");
        long head = hunt.oil().head();
        double front = bar.front(), trail = hunt.oil().trailLength();
        tick(hunt, t, at, 0, false, 200);
        assertEquals(head, hunt.oil().head(), "the pursuer stands");
        assertEquals(trail, hunt.oil().trailLength(), 1e-12);
        assertEquals(front, bar.front(), 1e-12, "the oil in front stands");
        tick(hunt, t, at, 0, true, 80);
        assertTrue(bar.open(), "lit, it draws back with time still standing");
        assertEquals(head, hunt.oil().head(), "the pursuer still stands");
    }

    /** {@code ticks} ticks of the hunt, the player still at cell {@code along}, the light on the bars or not. */
    private static void tick(DepthOilHunt hunt, DepthTunnels t, int along, double pace, boolean lit, int ticks) {
        double[] centre = DepthCrossingsTest.at(t, along);
        long target = DepthTunnels.key((int) Math.floor(centre[0]), (int) Math.floor(centre[1]),
                (int) Math.floor(centre[2]));
        boolean[] barLit = new boolean[hunt.bars().size()];
        java.util.Arrays.fill(barLit, lit);
        for (int n = 0; n < ticks; n++) {
            var in = new DepthOilHunt.Input(target, centre, along, -1, false, false, barLit, barLit);
            assertEquals(DepthOilHunt.Caught.NONE, hunt.tick(0.05, pace, in));
        }
    }
}
