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
        assertFalse(crack.mend(), "gone is gone");
        assertFalse(crack.strike());
    }
}
