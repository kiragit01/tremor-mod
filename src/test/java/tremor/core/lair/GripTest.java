package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class GripTest {
    @Test
    void threeOrFourFingersAtTheCornersFromTheFloorUpPastTheHeartsSide() {
        int threes = 0;
        for (long seed = 1; seed <= 40; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            List<Grip.Finger> fingers = Grip.fingers(shape, seed);
            assertTrue(fingers.size() == 3 || fingers.size() == 4, "seed " + seed);
            threes += fingers.size() == 3 ? 1 : 0;
            int[] h = shape.heartAt;
            for (Grip.Finger finger : fingers) {
                List<int[]> points = finger.points();
                assertTrue(points.size() == 3 || points.size() == 4, "seed " + seed);
                int[] top = points.get(0), foot = points.get(points.size() - 1);
                assertTrue(top[1] >= h[1], "up past the heart's side, seed " + seed);
                assertEquals(shape.heart.y, foot[1], "on the floor, seed " + seed);
                assertFalse(shape.air(foot[0], foot[1] - 1, foot[2]), "the floor under it, seed " + seed);
                assertEquals(1, Math.abs(top[0] - h[0]), "at a corner, seed " + seed);
                assertEquals(1, Math.abs(top[2] - h[2]), "at a corner, seed " + seed);
                for (int i = 0; i < points.size(); i++) {
                    int[] p = points.get(i);
                    assertTrue(p[0] == top[0] && p[2] == top[2] && p[1] == top[1] - i, "one column, seed " + seed);
                }
                int[] last = foot;
                for (int[] r : finger.roots()) {
                    assertEquals(1, Math.abs(r[0] - last[0]) + Math.abs(r[2] - last[2]), "roots in one piece");
                    assertEquals(foot[1], r[1]);
                    assertFalse(shape.air(r[0], r[1] - 1, r[2]), "on the floor, seed " + seed);
                    last = r;
                }
                for (int[] c : finger.cells()) {
                    assertTrue(shape.air(c[0], c[1], c[2]), "in the heart cave's air, seed " + seed);
                    assertFalse(c[0] == h[0] && c[2] == h[2], "never on the stalk or the heart, seed " + seed);
                }
            }
        }
        assertTrue(threes > 5 && threes < 35, "three now and then, four as often: " + threes);
    }

    @Test
    void aStrongerLairsGripHasMoreFingersTheFirstOnesItsOwn() {
        int added = 0;
        for (long seed = 1; seed <= 40; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            List<Grip.Finger> own = Grip.fingers(shape, seed), more = Grip.fingers(shape, seed, 2);
            assertTrue(more.size() >= own.size() && more.size() <= own.size() + 2, "seed " + seed);
            added += more.size() - own.size();
            for (int f = 0; f < own.size(); f++) {
                assertEquals(own.get(f).corner(), more.get(f).corner(), "its own fingers first, seed " + seed);
                assertEquals(own.get(f).points().size(), more.get(f).points().size());
                assertEquals(own.get(f).roots().size(), more.get(f).roots().size());
            }
            int[] h = shape.heartAt;
            java.util.Set<Long> cells = new java.util.HashSet<>();
            for (Grip.Finger finger : more) {
                int[] foot = finger.points().get(finger.points().size() - 1);
                assertEquals(shape.heart.y, foot[1], "on the floor, seed " + seed);
                assertFalse(shape.air(foot[0], foot[1] - 1, foot[2]), "the floor under it, seed " + seed);
                for (int[] c : finger.cells()) {
                    assertTrue(shape.air(c[0], c[1], c[2]), "in the heart cave's air, seed " + seed);
                    assertFalse(c[0] == h[0] && c[2] == h[2], "never on the stalk, seed " + seed);
                }
                for (int[] p : finger.points()) {
                    assertTrue(cells.add(LairShape.key(p[0], p[1], p[2])), "no two fingers in one cell, seed " + seed);
                }
                for (int i = 0; i < finger.points().size(); i++) {
                    double[] p = finger.at(finger.pointT(i), h);
                    int[] cell = finger.points().get(i);
                    assertEquals(cell[0], (int) Math.floor(p[0]), "point " + i + " in its cell, seed " + seed);
                    assertEquals(cell[2], (int) Math.floor(p[2]), "point " + i + " in its cell, seed " + seed);
                }
            }
            assertEquals(own.size(), Grip.fingers(shape, seed, 0).size());
        }
        assertTrue(added >= 60, "two more where there is room, nearly always: " + added + " of 80");
    }

    @Test
    void eachFingerCurvesUpThroughItsPointsCellsAndOverOntoTheHeart() {
        for (long seed = 1; seed <= 40; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            int[] h = shape.heartAt;
            for (Grip.Finger finger : Grip.fingers(shape, seed)) {
                double[] foot = finger.at(0, h), tip = finger.at(1, h);
                int[] low = finger.points().get(finger.points().size() - 1);
                assertEquals(low[1], foot[1], 1e-9, "its foot on the floor");
                assertTrue(Math.abs(tip[0] - h[0] - 0.5) < 0.5 && Math.abs(tip[2] - h[2] - 0.5) < 0.5
                        && tip[1] > h[1] + 0.9, "its tip over the heart: it clasps it, seed " + seed);
                for (int i = 0; i < finger.points().size(); i++) {
                    double[] p = finger.at(finger.pointT(i), h);
                    int[] cell = finger.points().get(i);
                    assertEquals(cell[0], (int) Math.floor(p[0]), "point " + i + " in its cell, seed " + seed);
                    assertEquals(cell[1], (int) Math.floor(p[1]), "point " + i + " in its cell, seed " + seed);
                    assertEquals(cell[2], (int) Math.floor(p[2]), "point " + i + " in its cell, seed " + seed);
                }
                double[] side = finger.side(0.5, h, 0), mid = finger.at(0.5, h);
                int[] out = finger.out();
                assertTrue((side[0] - mid[0]) * out[0] > 0 && (side[2] - mid[2]) * out[1] > 0, "its outer side: away from the heart");
            }
        }
    }

    @Test
    void aCrackRunsDownBurstsFromTheTopAndIsMendedFromTheBottomUp() {
        Grip.Crack crack = new Grip.Crack(3);
        assertFalse(crack.strike(), "nothing to strike while shut");
        crack.split();
        assertEquals(Grip.WHOLE, crack.look(0), "not run down yet");
        assertFalse(crack.ready());
        while (crack.run()) {
            assertEquals(Grip.LIT, crack.look(0));
        }
        assertEquals(3, crack.shown());
        assertEquals(Grip.MARKED, crack.look(2));
        assertFalse(crack.strike());
        assertEquals(Grip.BURST, crack.look(0));
        assertEquals(Grip.LIT, crack.look(1));
        // Mended from the bottom up: the marked point goes out first, then the burst one grows back lit, then shut.
        assertTrue(crack.mend());
        assertEquals(Grip.WHOLE, crack.look(2));
        assertEquals(Grip.LIT, crack.look(1));
        assertTrue(crack.mend());
        assertEquals(0, crack.burst());
        assertEquals(Grip.LIT, crack.look(0));
        assertEquals(Grip.WHOLE, crack.look(1));
        assertTrue(crack.ready(), "the lit point can still be struck while it is mended");
        assertFalse(crack.strike());
        assertEquals(Grip.WHOLE, crack.look(1), "struck, the crack splits on down: not at once");
        assertTrue(crack.run());
        assertEquals(Grip.LIT, crack.look(1));
        assertTrue(crack.mend());
        assertTrue(crack.mend(), "only the lit top one left: it swells shut");
        assertFalse(crack.open());
        for (int i = 0; i < 3; i++) {
            assertEquals(Grip.WHOLE, crack.look(i));
        }
        crack.split();
        while (crack.run()) {
            assertEquals(Grip.LIT, crack.look(0));
        }
        assertFalse(crack.strike());
        crack.run();
        assertFalse(crack.strike());
        crack.run();
        assertTrue(crack.strike(), "the bottom one: it breaks away");
        assertTrue(crack.gone());
        assertFalse(crack.mend(), "gone is not mended");
        assertFalse(crack.strike());
        // Fed back, it stands one point from broken: the top ones burst, the bottom one lit; struck there, gone again.
        assertTrue(crack.revive());
        assertFalse(crack.revive(), "only what is gone comes back");
        assertEquals(Grip.BURST, crack.look(0));
        assertEquals(Grip.LIT, crack.look(2));
        assertTrue(crack.ready());
        assertTrue(crack.mend(), "left alone it is mended on like any crack, from the bottom up");
        assertEquals(Grip.LIT, crack.look(1));
        assertEquals(Grip.WHOLE, crack.look(2));
        crack.split();
        while (crack.run()) {
            assertTrue(crack.open());
        }
        while (!crack.strike()) {
            crack.run();
        }
        assertTrue(crack.gone());
        assertTrue(crack.revive());
        assertTrue(crack.strike(), "fed back, one stroke breaks it away again");
    }
}
