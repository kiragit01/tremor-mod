package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthBendsTest {
    /** Ticks swum from {@code y} at {@code perSecond} blocks a second up (negative: down), the route's top at 128. */
    private static double swim(DepthBends b, double y, double perSecond, int ticks) {
        for (int i = 0; i < ticks; i++) {
            y += perSecond / 20;
            b.step(y, 128);
        }
        return y;
    }

    @Test
    void followingTheRouteNeverSickens() {
        // The steepest leg: 10 blocks up over 39, at a sprint-swim's 3.92 a second.
        DepthBends b = new DepthBends();
        b.step(110, 128);
        double up = 3.92 * 10 / 39;
        swim(b, 110, up, (int) (39 / 3.92 * 20));
        assertEquals(0, b.sickness(), 1e-9);
    }

    @Test
    void risingFastSickensThenHurtsAndGoingDownEasesIt() {
        DepthBends b = new DepthBends();
        b.step(110, 128);
        double y = swim(b, 110, 3.92, 40);
        assertTrue(b.sickness() > 0 && b.sickness() < 1, "after two seconds straight up: " + b.sickness());
        y = swim(b, y, 3.92, 70);
        assertEquals(1, b.sickness(), 1e-9, "five seconds straight up hurts");
        swim(b, y, -3.92, 80);
        assertEquals(0, b.sickness(), 1e-9, "four seconds down: well again");
    }

    @Test
    void tooHighSickensHoweverSlowAndStayingThereDoesNotWearOff() {
        DepthBends b = new DepthBends();
        b.step(110, 128);
        double y = swim(b, 110, 0.5, (int) ((128 + DepthBends.SAFE_ABOVE + DepthBends.FULL + 2 - 110) / 0.5 * 20));
        assertEquals(1, b.sickness(), 1e-9, "slowly up past the route by " + (y - 128));
        swim(b, y, 0, 400);
        assertEquals(1, b.sickness(), 1e-9, "hanging there");
        DepthBends low = new DepthBends();
        low.step(110, 128);
        swim(low, 110, 0.5, 200);
        assertFalse(low.sickness() > 0, "slowly up within the route's reach");
    }

    @Test
    void theCreatureComesForThoseFarOverTheRoute() {
        DepthRoute r = DepthRoute.of(7, 0.5, 110, 0.5);
        double top = DepthBends.top(r);
        assertFalse(DepthLunge.out(r.x(3), top + DepthLunge.CEILING - 1, r.z(3), r, 0, 0));
        assertTrue(DepthLunge.out(r.x(3), top + DepthLunge.CEILING + 1, r.z(3), r, 0, 0));
        // Over the depth the sickness is whole at, so it has hurt a while first.
        assertTrue(DepthLunge.CEILING > DepthBends.SAFE_ABOVE + DepthBends.FULL);
    }

    @Test
    void risingIntoAShelterToBreatheIsAtPeace() {
        // Straight up from 15 under shelter 3's pocket into its air at a sprint-swim's pace: no sickness at all.
        DepthRoute r = DepthRoute.of(7, 0.5, 110, 0.5);
        double px = Math.floor(r.x(3)) + DepthShelter.POCKET_X, py = Math.floor(r.y(3)) + DepthShelter.POCKET_Y;
        double pz = Math.floor(r.z(3)) + DepthShelter.POCKET_Z, top = DepthBends.top(r);
        DepthBends b = new DepthBends();
        double y = py - 15;
        b.step(y, top, DepthBends.sheltered(r, px + 1, y, pz));
        double most = 0;
        for (int t = 0; t < 15 / 3.92 * 20; t++) {
            y += 3.92 / 20;
            b.step(y, top, DepthBends.sheltered(r, px + 1, y, pz));
            most = Math.max(most, b.sickness());
        }
        assertEquals(0, most, 1e-9);
        // The same rise in open water away from any shelter does sicken.
        DepthBends open = new DepthBends();
        open.step(py - 15, top);
        swimOpen(open, py - 15, top);
        assertTrue(open.sickness() > 0);
    }

    private static void swimOpen(DepthBends b, double y, double top) {
        for (int t = 0; t < 15 / 3.92 * 20; t++) {
            y += 3.92 / 20;
            b.step(y, top);
        }
    }
}
