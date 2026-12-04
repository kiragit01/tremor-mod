package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;
import tremor.core.shape.NestStrand;

class NestDragTest {
    @Test
    void theFeetGoFromTheGrabToTheHangEasedInAndOutNeverFasterThanThePace() {
        for (double[] c : new double[][]{{9, 1.4}, {3.4, 1.4}, {1.9, 1.4}, {1.4, 1.4}}) {
            NestDrag d = new NestDrag(c[0], c[1]);
            assertEquals(c[0], d.arc(0), 1e-9);
            assertEquals(c[0], d.arc(NestDrag.COIL), 1e-9, "still while it coils");
            assertEquals(c[1], d.arc(d.end()), 1e-9, "at the nest when the drag ends");
            assertEquals(c[1], d.arc(d.hang() + 500), 1e-9);
            double before = d.arc(NestDrag.COIL);
            for (double t = NestDrag.COIL + 0.25; t <= d.end() + 1; t += 0.25) {
                double now = d.arc(t), speed = (before - now) / 0.25;
                assertTrue(speed >= -1e-9 && speed <= NestDrag.PACE + 1e-9, "speed " + speed + " at " + t + " of " + c[0]);
                before = now;
            }
            // Eased: its first and last tick barely move it.
            assertTrue(d.from - d.arc(NestDrag.COIL + 1) <= NestDrag.PACE / 4 + 1e-9);
            assertTrue(d.arc(d.end() - 1) - d.to <= NestDrag.PACE / 4 + 1e-9);
        }
        NestDrag long9 = new NestDrag(9, 1.4);
        assertEquals((int) Math.ceil(7.6 / NestDrag.PACE + NestDrag.EASE), long9.drag, "7.6 blocks at 2.5 a second");
        assertEquals(0, new NestDrag(1.0, 1.4).drag, "grabbed nearer than the hang: no drag");
    }

    @Test
    void itEndsTheFirstPointOfTheWayFarEnoughFromTheNest() {
        PathMap.Cells open = (x, y, z) -> y >= 100;
        int[] at = {0, 100, 0};
        NestStrand.Way way = NestStrand.out(open, at, new int[]{8, 100, 0}, 20, 3);
        double arc = NestDrag.hangArc(way, at, way.length());
        double[] p = way.point(arc);
        assertTrue(Math.hypot(p[0] - 0.5, p[2] - 0.5) >= NestDrag.HANG_OFF);
        assertTrue(Math.hypot(way.point(arc - NestStrand.STEP)[0] - 0.5, way.point(arc - NestStrand.STEP)[2] - 0.5)
                < NestDrag.HANG_OFF, "the first such");
        assertEquals(0.8, NestDrag.hangArc(way, at, 0.8), 1e-9, "not out so far: where its tip is");
    }

    @Test
    void shearsASwordOrAnAxeCutFreeInTimeABareHandHardly() {
        int tool = 0, bare = 0, toolStrikes = 0, bareStrikes = 0;
        while (!NestDrag.free(tool)) {
            int k = 0;
            while (NestDrag.hits(tool, k) >= NestDrag.THROUGH) {
                k++;
            }
            tool = NestDrag.hits(tool, k, NestDrag.strike(NestDrag.hits(tool, k), true));
            toolStrikes++;
        }
        while (!NestDrag.free(bare)) {
            int k = 0;
            while (NestDrag.hits(bare, k) >= NestDrag.THROUGH) {
                k++;
            }
            bare = NestDrag.hits(bare, k, NestDrag.strike(NestDrag.hits(bare, k), false));
            bareStrikes++;
        }
        assertEquals(9, toolStrikes, "three each");
        assertEquals(24, bareStrikes, "eight each");
        // Struck as fast as they count: shears in under half the time, a bare hand only just, never with a miss.
        int toolTicks = (toolStrikes - 1) * NestDrag.GAP, bareTicks = (bareStrikes - 1) * NestDrag.GAP;
        assertTrue(toolTicks <= NestDrag.WAKE / 2, toolTicks + " ticks");
        assertTrue(bareTicks > NestDrag.WAKE - 2 * NestDrag.GAP && bareTicks + 10 > NestDrag.WAKE, bareTicks + " ticks");
        assertFalse(NestDrag.free(NestDrag.hits(0, 0, NestDrag.THROUGH)), "one through of three");
    }

    @Test
    void theOwnViewTurnsUpsideDownOnlyHungInTheEyesNeverInOneFrame() {
        assertEquals(0, NestDrag.roll(0, 1), 1e-9, "standing");
        assertEquals(0, NestDrag.roll(90, 1), 1e-9, "dragged on the back");
        assertEquals(0, NestDrag.roll(180, 0), 1e-9, "hung, the film's camera aside");
        assertEquals(180, NestDrag.roll(180, 1), 1e-9, "hung, in the eyes");
        assertEquals(90, NestDrag.roll(180, 0.5), 1e-9, "the camera halfway into the eyes");
        double last = 0;
        for (double tilt = 90; tilt <= 180; tilt += 1) {
            double roll = NestDrag.roll(tilt, 1);
            assertTrue(roll >= last && roll - last < 4, "a degree of the lift rolls it by " + (roll - last));
            last = roll;
        }
    }

    @Test
    void droppedTheFeetGoBackAsFarAsTheHeadSwingsOutSoItLandsWhereItHungClearOfTheNest() {
        assertEquals(0, NestDrag.back(0), 1e-9, "cut free: where they hung");
        assertEquals(NestDrag.DROP_BACK, NestDrag.back(NestDrag.DROP_FALL), 1e-9, "on the back");
        assertEquals(NestDrag.DROP_BACK, NestDrag.back(NestDrag.DROP), 1e-9, "lying and standing up there");
        double last = 0;
        for (double u = 0; u <= NestDrag.DROP_FALL; u += 0.25) {
            double back = NestDrag.back(u), k = u / NestDrag.DROP_FALL, eased = k * k * (3 - 2 * k);
            assertEquals(NestDrag.DROP_BACK * Math.sin(Math.toRadians(180 - 90 * eased)), back, 1e-9, "the head over where it hung");
            assertTrue(back >= last && back - last < 0.35, "a quarter tick moves the feet " + (back - last));
            last = back;
        }
        assertTrue(NestDrag.HANG_OFF - 0.25 > 1.2, "the head lands off the clump (some 1.2 blocks out)");
    }

    @Test
    void lyingTheBodyStaysOnAStepTillItsMiddlePassesTheEdgeThenTipsOntoItsFeetNeverIntoTheStep() {
        PathMap.Cells open = (x, y, z) -> y >= (x >= 5 ? 101 : 100); // a step up a block, 5 out from the nest
        int[] at = {0, 100, 0};
        NestStrand.Way way = NestStrand.out(open, at, new int[]{11, 101, 0}, 30, 3);
        double[] flat = NestDrag.lying(way, 1.0);
        assertEquals(0, flat[0], 1e-9, "flat ground, the step far behind");
        assertEquals(0, flat[1], 1e-9);
        double most = 0;
        double[] last = NestDrag.lying(way, 0.5);
        for (double arc = 0.5; arc < way.length() - 3; arc += 0.05) {
            double[] l = NestDrag.lying(way, arc), f = way.along(arc);
            assertTrue(l[0] >= -NestDrag.DIP && l[0] <= NestDrag.RISE && l[1] >= 0, l[0] + ", " + l[1] + " at " + arc);
            assertTrue(Math.abs(l[0] - last[0]) < 6 && Math.abs(l[1] - last[1]) < 0.1,
                    "a twentieth of a block jerks it at " + arc + ": " + last[0] + ", " + last[1] + " to " + l[0] + ", " + l[1]);
            double tan = Math.tan(Math.toRadians(l[0]));
            for (double s = 0.05; s < 4; s += 0.05) { // on the ground, never in it (but the very top of the head)
                double[] p = way.along(arc + s);
                double h = Math.hypot(p[0] - f[0], p[2] - f[2]);
                if (h > (NestDrag.LYING - 0.4) * Math.cos(Math.toRadians(l[0]))) {
                    break;
                }
                assertTrue(p[1] - f[1] - l[1] - h * tan < 0.1, "into the step by " + (p[1] - f[1] - l[1] - h * tan) + " at " + arc);
            }
            if (f[1] < 100.5) {
                most = Math.max(most, l[0]); // the feet on the lower floor, the step behind them
            }
            last = l;
        }
        assertTrue(most > 25 && most < 55, "tipped onto its feet over the step, never standing: " + most);
        double[] tipped = NestDrag.lying(way, 3.2), onTop = NestDrag.lying(way, 5.2);
        assertTrue(tipped[0] > 25 && tipped[1] < 0.05, "feet on the floor, head on the step: " + tipped[0] + ", " + tipped[1]);
        assertTrue(Math.abs(onTop[0]) < 10 && onTop[1] > 0.3, "feet sliding down the step's face, lying on top: " + onTop[0] + ", " + onTop[1]);
    }
}
