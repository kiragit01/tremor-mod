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
        assertEquals((int) Math.ceil(7.6 / NestDrag.PACE + NestDrag.EASE), long9.drag, "7.6 blocks at 3.5 a second");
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
        assertEquals(arc, NestDrag.hangArc(way, at, way.length(), java.util.List.of()), 1e-9, "nobody else hung: the same");
        double[] other = {p[0], p[2] + 1}; // another body hung a block beside where it would hang
        double apart = NestDrag.hangArc(way, at, way.length(), java.util.List.<double[]>of(other));
        double[] q = way.point(apart);
        assertTrue(apart > arc && Math.hypot(q[0] - other[0], q[2] - other[1]) >= NestDrag.APART, "hung apart from it");
        assertTrue(Math.hypot(q[0] - 0.5, q[2] - 0.5) <= NestDrag.HANG_OFF + NestDrag.APART + 1e-9, "not far past");
    }

    @Test
    void aBlowTakesTheWeaponsDamageAsFarAsTheSwingHasComeBackItsSharpnessTooAndAtLeastAStep() {
        assertEquals(6, NestDrag.blow(6, 0, 1, false), 1e-9, "an iron sword's full swing");
        assertEquals(9, NestDrag.blow(6, 3, 1, false), 1e-9, "Sharpness V over it, as vanilla adds it");
        assertEquals(6 * 0.4 + 1.5, NestDrag.blow(6, 3, 0.5, false), 1e-9, "half back: a fifth and the curve, its Sharpness half");
        assertEquals(9, NestDrag.blow(6, 0, 1, true), 1e-9, "critical");
        assertEquals(1, NestDrag.blows(8, 6), "a netherite sword through a part of 6 at once");
        assertEquals(2, NestDrag.blows(4, 6), "a wooden one in two");
        assertEquals(6, NestDrag.blows(1, 6), "a bare hand in six");
        assertEquals(3, NestDrag.blows(6, 18));
        assertEquals(18, NestDrag.blows(1, 18), "a full swing of a hand is 1, however long the part");
        assertEquals(1, NestDrag.strike(0, 1e-6, 18), "the weakest blow a step at least");
    }

    @Test
    void aStrandASnakeABoilOrAFeelerTakesThreeFullSwingsOfAnIronSwordTwoOfANetheriteOne() {
        assertEquals(4, NestDrag.blows(4, NestDrag.STRAND_LIFE), "a wooden sword");
        assertEquals(4, NestDrag.blows(5, NestDrag.STRAND_LIFE), "a stone sword");
        assertEquals(3, NestDrag.blows(NestDrag.IRON, NestDrag.STRAND_LIFE), "an iron sword, shears");
        assertEquals(3, NestDrag.blows(7, NestDrag.STRAND_LIFE), "a diamond sword");
        assertEquals(2, NestDrag.blows(8, NestDrag.STRAND_LIFE), "a netherite sword");
        assertEquals(2, NestDrag.blows(9, NestDrag.STRAND_LIFE), "an iron axe");
        assertEquals(16, NestDrag.blows(1, NestDrag.STRAND_LIFE), "a bare hand");
        assertEquals(3, NestDrag.blows(NestDrag.IRON, NestDrag.BOIL_LIFE), "a boil: an iron sword");
        assertEquals(2, NestDrag.blows(7, NestDrag.BOIL_LIFE), "a boil: a diamond sword");
        assertEquals(2, NestDrag.blows(8, NestDrag.BOIL_LIFE), "a boil: a netherite sword");
        assertEquals(4, NestDrag.blows(4, NestDrag.BOIL_LIFE), "a boil: a wooden sword");
        assertEquals(3, NestDrag.blows(5, NestDrag.BOIL_LIFE), "a boil: a stone sword");
    }

    @Test
    void theHaulingAndTheClingingStrandTakeTheOwnersNumbers() {
        assertEquals(3, NestDrag.blows(NestDrag.IRON, NestDrag.HAUL_LIFE), "hauling: iron 3");
        assertEquals(2, NestDrag.blows(7, NestDrag.HAUL_LIFE), "diamond 2");
        assertEquals(2, NestDrag.blows(8, NestDrag.HAUL_LIFE), "netherite 2");
        assertEquals(4, NestDrag.blows(4, NestDrag.HAUL_LIFE), "wooden 4");
        assertEquals(3, NestDrag.blows(5, NestDrag.HAUL_LIFE), "stone 3");
        assertEquals(2, NestDrag.blows(NestDrag.IRON, NestDrag.CLING_LIFE), "clinging: iron 2");
        assertEquals(3, NestDrag.blows(4, NestDrag.CLING_LIFE), "wooden 3");
        assertEquals(3, NestDrag.blows(5, NestDrag.CLING_LIFE), "stone 3");
        // A hand's and shears' own counts (tremor.item.Blows#full: the life over the count) come out exact.
        for (int own : new int[]{1, 2, 4, 6, 7, 10}) {
            assertEquals(own, NestDrag.blows(NestDrag.HAUL_LIFE / own, NestDrag.HAUL_LIFE), "own " + own);
            assertEquals(own, NestDrag.blows(NestDrag.STRAND_LIFE / own, NestDrag.STRAND_LIFE), "own " + own);
        }
    }

    @Test
    void anIronSwordCutsATentacleInOneFullSwingAWoodenInTwoAHandInSix() {
        assertEquals(3, blowsToFree(6), "an iron sword, shears: one a tentacle");
        assertEquals(6, blowsToFree(4), "a wooden sword: two");
        assertEquals(3, blowsToFree(8), "a netherite sword: one");
        assertEquals(18, blowsToFree(1), "a bare hand: six");
        // Its full swings at their quickest (a hand's comes back in GAP ticks, a sword's in 12.5): free before the cave wakes.
        assertTrue((blowsToFree(1) - 1) * NestDrag.GAP < NestDrag.WAKE);
        assertTrue((blowsToFree(4) - 1) * 13 < NestDrag.WAKE);
        assertFalse(NestDrag.free(NestDrag.hits(0, 0, NestDrag.THROUGH)), "one through of three");
    }

    /** The blows of {@code damage} each that cut every tentacle holding someone, one after another. */
    private static int blowsToFree(double damage) {
        int hits = 0, blows = 0;
        while (!NestDrag.free(hits)) {
            int k = 0;
            while (NestDrag.hits(hits, k) >= NestDrag.THROUGH) {
                k++;
            }
            hits = NestDrag.hits(hits, k, NestDrag.strike(NestDrag.hits(hits, k), damage, NestDrag.TENTACLE_LIFE));
            blows++;
        }
        return blows;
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
    void upsideDownTheMouseStillMovesTheLookTheWayItGoesOnTheScreen() {
        double[] same = NestDrag.mouse(3, -2, 0);
        assertEquals(3, same[0], 1e-9, "upright: the mouse as always");
        assertEquals(-2, same[1], 1e-9, "upright: the mouse as always");
        double[] hung = NestDrag.mouse(3, -2, 180);
        assertEquals(-3, hung[0], 1e-9, "upside down: right on the mouse is right on the screen");
        assertEquals(2, hung[1], 1e-9, "upside down: down on the mouse is down on the screen");
        double[] half = NestDrag.mouse(4, 0, 90);
        assertEquals(0, half[0], 1e-9, "rolled a quarter: across on the mouse is a nod");
        assertEquals(4, Math.hypot(half[0], half[1]), 1e-9, "turned, never faster or slower");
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
        assertTrue(NestDrag.HANG_OFF - 0.3 > NestDrag.CUP + 0.1, "hung and dropped outside the tulip's open cup, a body's half width clear");
    }

    @Test
    void lyingDraggedOffAStepItsLegsHangFirstUpOneTheyRiseFirstAndNothingOfItEverInTheGround() {
        PathMap.Cells level = (x, y, z) -> y >= 100;
        NestStrand.Way flat = NestStrand.out(level, new int[]{0, 100, 0}, new int[]{11, 100, 0}, 30, 3);
        double[] lies = NestDrag.lying(flat, 3.0);
        assertEquals(0, lies[0], 1e-9, "flat ground: the trunk level");
        assertEquals(0, lies[1], 1e-9);
        assertEquals(0, lies[2], 1, "and the legs");
        // The floor from 5 out from the nest a block higher (dragged down a step), lower (up a step), and from 5 and 6
        // out a block higher each (down two steps in a row: a strand's way climbs a block at a time).
        for (int[] c : new int[][]{{100, 101}, {101, 100}, {100, 102}}) {
            int near = c[0], far = c[1], mid = near + (far - near) / 2 + (far - near) % 2;
            PathMap.Cells open = (x, y, z) -> y >= (x < 5 ? near : x < 6 ? mid : far);
            NestStrand.Way way = NestStrand.out(open, new int[]{0, near, 0}, new int[]{11, far, 0}, 30, 3);
            String what = far > near ? "down " + (far - near) : "up a step";
            assertEquals(far, way.along(way.length())[1], 0.25, what + ": the way gets there");
            double down = -90, up = 90;
            double[] last = null;
            for (double arc = 0.5; arc < way.length() - 3; arc += 0.05) {
                double[] l = NestDrag.lying(way, arc), h = way.along(arc + NestDrag.LEGS);
                assertTrue(l[0] >= -NestDrag.DIP - 1e-9 && l[0] <= NestDrag.RISE + 1e-9 && l[1] >= 0, what + ": " + l[0] + ", " + l[1]);
                if (last != null) {
                    assertTrue(Math.abs(l[0] - last[0]) < 8 && Math.abs(l[1] - last[1]) < 0.15 && Math.abs(l[2] - last[2]) < 30,
                            what + ", a twentieth of a block jerks it at " + arc + ": " + java.util.Arrays.toString(last) + " to "
                                    + java.util.Arrays.toString(l));
                }
                double tan = Math.tan(Math.toRadians(l[0]));
                for (double s = 0.05; s < 4; s += 0.05) { // the trunk on the ground behind the hips, never in it
                    double[] p = way.along(arc + NestDrag.LEGS + s);
                    double d = Math.hypot(p[0] - h[0], p[2] - h[2]);
                    if (d > (NestDrag.TRUNK - 0.4) * Math.cos(Math.toRadians(l[0]))) {
                        break;
                    }
                    assertTrue(p[1] - h[1] - l[1] - d * tan < 0.1, what + ", the trunk in the ground at " + arc);
                }
                double legs = Math.toRadians(l[0] + l[2]);
                for (double s = 0.05; s < NestDrag.LEGS + 0.6; s += 0.05) { // and the legs on what is ahead of the hips
                    double[] p = way.along(arc + NestDrag.LEGS - s);
                    double f = Math.hypot(p[0] - h[0], p[2] - h[2]);
                    if (f > NestDrag.LEGS * Math.cos(legs)) {
                        break;
                    }
                    assertTrue(f < 0.03 || p[1] - h[1] - l[1] + f * Math.tan(legs) < 0.1, what + ", the legs in the ground at " + arc);
                }
                down = Math.max(down, l[0] + l[2]);
                up = Math.min(up, l[0] + l[2]);
                last = l;
            }
            if (far > near) {
                assertTrue(down > 60, what + ": its legs hang down off the step, at most " + down);
            } else {
                assertTrue(up < -25, what + ": its legs rise onto the step first, at most " + up);
            }
        }
    }
    @Test
    void hungTheTentaclesTwistTheBodyHalfRoundInOneEasyMotionEitherWayPastAndBackThenItStaysSwayingALittle() {
        assertEquals(0, NestDrag.turned(7, 1000, 0));
        boolean left = false, right = false;
        for (long key = 1; key <= 40; key++) {
            double was = 0, end = NestDrag.turned(key, 1000, 60), most = 0;
            left |= end > 0;
            right |= end < 0;
            boolean turning = true;
            for (double s = 0.05; s <= 200; s += 0.05) {
                double now = NestDrag.turned(key, 1000, s);
                assertTrue(Math.abs(now - was) < 1.5, "key " + key + " at " + s + ": never a jerk, " + was + " to " + now);
                if (turning && Math.abs(now) < 170) {
                    // One motion: once under way it never stops till it is nearly round (no pulls with stops between).
                    assertTrue(s < 1 || Math.abs(now) - Math.abs(was) > 0.002, "key " + key + " at " + s + ": a stop at " + now);
                } else {
                    turning = false;
                }
                if (s >= 45) {
                    assertTrue(Math.abs(Math.abs(now) - 180) <= 6, "key " + key + " at " + s + ": facing them, " + now);
                }
                if (s < 45) {
                    most = Math.max(most, Math.abs(now));
                }
                was = now;
            }
            assertTrue(Math.abs(NestDrag.turned(key, 1000, NestDrag.TWIST)) > 150, "round within the twist's time or so");
            assertTrue(most > 181 && most < 190, "key " + key + ": a few degrees past, " + most);
            assertEquals(end, NestDrag.turned(key, 1000, 60), "the same on every client");
        }
        assertTrue(left && right, "either way round");
    }

    @Test
    void aHitSwingsTheHungBodyGentlyFromItsFeetDyingOutInAFewSecondsWithASlightTwist() {
        assertEquals(0, NestDrag.swing(0, NestDrag.KNOCK), 1e-9, "from rest");
        double most = 0, at = 0, late = 0;
        for (int s = 1; s <= 200; s++) {
            double a = NestDrag.swing(s, NestDrag.KNOCK);
            if (Math.abs(a) > most) {
                most = Math.abs(a);
                at = s;
            }
            if (s >= 50) {
                late = Math.max(late, Math.abs(a));
            }
        }
        assertEquals(NestDrag.SWING, most, 0.3, "a vanilla hit's swing out");
        assertTrue(at > 5 && at < 12, "out first a little before a quarter swing: " + at);
        assertTrue(late < 1.2, "under a degree or so some 2.5 s on: " + late);
        assertTrue(NestDrag.swing(at, 1.0) <= NestDrag.SWING_MOST + 0.3, "a harder hit no further than the most");
        assertTrue(NestDrag.swing(at, 0.2) < NestDrag.SWING / 2 + 0.3, "a softer one less");
        assertTrue(NestDrag.swing(NestDrag.SWING_PERIOD * 0.75, NestDrag.KNOCK) < 0, "and back past the middle");
        double twist = 0;
        for (int s = 1; s <= 100; s++) {
            twist = Math.max(twist, Math.abs(NestDrag.twist(s, NestDrag.KNOCK)));
        }
        assertTrue(twist > NestDrag.TWIST_HIT - 0.5 && twist <= NestDrag.TWIST_HIT + 0.3, "a slight twist: " + twist);
    }
}
