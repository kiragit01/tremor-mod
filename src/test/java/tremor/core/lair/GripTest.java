package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class GripTest {
    @Test
    void noBlockGoesIntoATentacleOrItsRootsTillItsClawCrumbles() {
        for (long seed = 1; seed <= 20; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            List<Grip.Finger> fingers = Grip.fingers(shape, seed);
            for (int f = 0; f < fingers.size(); f++) {
                int crumbled = f;
                for (int[] c : fingers.get(f).cells()) {
                    assertTrue(Grip.standsIn(fingers, g -> false, c[0], c[1], c[2]), "seed " + seed + " finger " + f);
                    boolean other = false; // another finger may share no cell, but its roots may wander next to this one
                    for (int g = 0; g < fingers.size(); g++) {
                        for (int[] o : g == f ? List.<int[]>of() : fingers.get(g).cells()) {
                            other |= o[0] == c[0] && o[1] == c[1] && o[2] == c[2];
                        }
                    }
                    assertEquals(other, Grip.standsIn(fingers, g -> g == crumbled, c[0], c[1], c[2]), "crumbled away");
                }
            }
            // Over the heart there is none of it: a block may go on the heart's stalk's side, between the tentacles.
            int[] h = shape.heartAt;
            assertFalse(Grip.standsIn(fingers, g -> false, h[0], h[1] + 3, h[2]), "high over the heart: seed " + seed);
        }
    }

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
        assertFalse(crack.strike(RaidRules.HITS), "nothing to strike while shut");
        crack.split();
        assertEquals(Grip.WHOLE, crack.look(0), "not run down yet");
        assertFalse(crack.ready());
        while (crack.run()) {
            assertEquals(Grip.LIT, crack.look(0));
        }
        assertEquals(3, crack.shown());
        assertEquals(Grip.MARKED, crack.look(2));
        assertFalse(burst(crack));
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
        assertFalse(burst(crack));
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
        assertFalse(burst(crack));
        crack.run();
        assertFalse(burst(crack));
        crack.run();
        assertTrue(burst(crack), "the bottom one: it breaks away");
        assertTrue(crack.gone());
        assertFalse(crack.mend(), "gone is not mended");
        assertFalse(crack.strike(RaidRules.HITS));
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
        while (!crack.strike(RaidRules.HITS)) {
            crack.run();
        }
        assertTrue(crack.gone());
        assertTrue(crack.revive());
        assertTrue(burst(crack), "fed back, its one lit point burst breaks it away again");
    }
    @Test
    void theGripIsToldEachFingerWhetherItIsGoneOrCrumbledItsStrokesAndTheLooksOfItsPoints() {
        Grip.Crack[] cracks = {new Grip.Crack(3), new Grip.Crack(4), new Grip.Crack(4), new Grip.Crack(3)};
        cracks[1].split();
        while (cracks[1].run()) {
            continue;
        }
        burst(cracks[1]); // the top one burst, the next lit, the two under it waiting
        cracks[1].strike(RaidRules.HITS); // and struck once
        cracks[2].lost();
        long bits = Grip.pack(cracks, 1 << 2); // and the stone claw of the third crumbled away
        for (int f = 0; f < cracks.length; f++) {
            assertEquals(cracks[f].gone(), Grip.gone(bits, f), "finger " + f);
            for (int i = 0; i < cracks[f].points; i++) {
                assertEquals(cracks[f].look(i), Grip.look(bits, f, i), "finger " + f + " point " + i);
            }
        }
        assertEquals(Grip.BURST, Grip.look(bits, 1, 0));
        assertEquals(Grip.LIT, Grip.look(bits, 1, 1));
        assertEquals(Grip.MARKED, Grip.look(bits, 1, 3));
        assertEquals(2, Grip.cracked(bits, 1), "a third");
        assertEquals(0, Grip.cracked(bits, 0));
        assertTrue(Grip.gone(bits, 2) && !Grip.gone(bits, 3));
        assertTrue(Grip.crumbled(bits, 2) && !Grip.crumbled(bits, 1) && !Grip.crumbled(bits, 3));
    }

    @Test
    void aGripOfAnyNumberOfFingersUpToNineIsToldEachOnItsOwn() {
        assertEquals(9, Grip.TOLD, "seven bits a finger in the heart's one long");
        Grip.Crack[] cracks = new Grip.Crack[Grip.TOLD + 2];
        int crumbled = 0;
        for (int f = 0; f < cracks.length; f++) {
            cracks[f] = new Grip.Crack(3 + f % 2);
            cracks[f].split();
            for (int r = 0; r < f % 5; r++) {
                cracks[f].run();
            }
            if (f % 3 == 1) {
                cracks[f].strike(RaidRules.HITS_HARD);
            }
            if (f % 4 == 3) {
                cracks[f].lost();
                crumbled |= f % 8 == 7 ? 1 << f : 0;
            }
        }
        long bits = Grip.pack(cracks, crumbled);
        for (int f = 0; f < Grip.TOLD; f++) {
            assertEquals(cracks[f].gone(), Grip.gone(bits, f), "finger " + f);
            assertEquals((crumbled >> f & 1) != 0, Grip.crumbled(bits, f), "finger " + f);
            assertEquals(cracks[f].cracked(), Grip.cracked(bits, f), "finger " + f);
            for (int i = 0; i < cracks[f].points; i++) {
                assertEquals(cracks[f].look(i), Grip.look(bits, f, i), "finger " + f + " point " + i);
            }
        }
        assertTrue(Grip.gone(bits, 7) && Grip.crumbled(bits, 7) && Grip.gone(bits, 3) && !Grip.crumbled(bits, 3));
        for (int f = Grip.TOLD; f < cracks.length; f++) {
            assertFalse(Grip.gone(bits, f), "past the long: told standing whole, never another finger's bits");
            assertEquals(Grip.WHOLE, Grip.look(bits, f, 0));
        }
    }

    @Test
    void aFingerKeptBrokenAwayIsAStoneClawUntilItIsFedBack() {
        Grip.Crack crack = new Grip.Crack(4);
        crack.lost();
        assertTrue(crack.gone());
        assertFalse(crack.ready(), "nothing of it to strike");
        assertFalse(crack.mend(), "nothing of it to mend");
        for (int i = 0; i < 4; i++) {
            assertEquals(Grip.BURST, crack.look(i));
        }
        assertTrue(crack.revive());
        assertEquals(Grip.LIT, crack.look(3), "fed back: its last point lit");
        assertTrue(burst(crack), "and its one lit point burst breaks it away again");
    }

    @Test
    void theHeartsLightThroughTheCrackIsFaintWhereItWaitsAndMoreAtThePointToStrike() {
        assertEquals(0, Grip.light(Grip.WHOLE));
        assertEquals(2, Grip.light(Grip.MARKED));
        assertEquals(6, Grip.light(Grip.LIT));
        assertEquals(0, Grip.light(Grip.BURST));
    }
    @Test
    void aPointTakesThreeStrokesItsCrackingEasesBackAndGoesWithAPointGrownBack() {
        assertEquals(3, RaidRules.HITS, "the owner's three, of an iron pickaxe");
        Grip.Crack crack = new Grip.Crack(3);
        crack.split();
        while (crack.run()) {
            continue;
        }
        assertFalse(crack.strike(RaidRules.HITS));
        assertFalse(crack.strike(RaidRules.HITS));
        assertEquals(4, crack.cracked(), "two thirds");
        assertEquals(0, crack.burst(), "not burst before the third stroke");
        assertTrue(crack.ease(), "struck no more a while: it eases back a stroke");
        assertEquals(2, crack.cracked());
        crack.strike(RaidRules.HITS);
        crack.strike(RaidRules.HITS);
        assertEquals(1, crack.burst());
        assertEquals(0, crack.cracked(), "burst: the next point lit is whole");
        crack.strike(RaidRules.HITS);
        assertTrue(crack.mend(), "the marked bottom point goes out");
        assertEquals(2, crack.cracked(), "the lit one keeps its cracking");
        assertTrue(crack.mend(), "the burst one grows back, lit");
        assertEquals(0, crack.burst());
        assertEquals(0, crack.cracked(), "the cracking went with the point that went out");
        assertFalse(crack.ease(), "nothing to ease");
    }

    @Test
    void aDiamondPickaxeBurstsAPointInTwoStrokesAndStrokesOfEitherAddUp() {
        assertEquals(2, RaidRules.HITS_HARD, "two of diamond (the owner)");
        Grip.Crack crack = new Grip.Crack(4);
        crack.split();
        while (crack.run()) {
            continue;
        }
        assertFalse(crack.strike(RaidRules.HITS_HARD));
        assertEquals(3, crack.cracked(), "half way");
        assertFalse(crack.strike(RaidRules.HITS_HARD));
        assertEquals(1, crack.burst(), "burst at the second stroke");
        crack.strike(RaidRules.HITS);
        crack.strike(RaidRules.HITS_HARD);
        assertEquals(1, crack.burst(), "an iron stroke and a diamond one: five sixths, not through");
        assertEquals(5, crack.cracked());
        assertTrue(crack.ease());
        assertTrue(crack.ease());
        assertTrue(crack.ease());
        assertEquals(0, crack.cracked(), "eased back an iron stroke at a time, to nothing");
        crack.strike(RaidRules.HITS_HARD);
        crack.strike(RaidRules.HITS);
        crack.strike(RaidRules.HITS);
        assertEquals(2, crack.burst(), "half and two thirds: through");
    }

    @Test
    void everyStateACrackGoesThroughIsToldAsItLooks() {
        for (int points = 3; points <= 4; points++) {
            java.util.Random random = new java.util.Random(points);
            Grip.Crack crack = new Grip.Crack(points);
            for (int step = 0; step < 20000; step++) {
                switch (random.nextInt(9)) {
                    case 0 -> crack.split();
                    case 1, 2 -> crack.run();
                    case 3 -> crack.strike(RaidRules.HITS);
                    case 4 -> crack.strike(RaidRules.HITS_HARD);
                    case 5 -> crack.mend();
                    case 6 -> crack.ease();
                    case 7 -> crack.revive();
                    default -> {
                        if (random.nextInt(8) == 0) {
                            crack.lost();
                        }
                    }
                }
                boolean crumbled = crack.gone() && random.nextBoolean();
                long bits = Grip.pack(new Grip.Crack[]{new Grip.Crack(3), crack, new Grip.Crack(4)}, crumbled ? 2 : 0);
                String at = points + " points, step " + step;
                assertEquals(crack.gone(), Grip.gone(bits, 1), at);
                assertEquals(crumbled, Grip.crumbled(bits, 1), at);
                assertEquals(crack.gone() ? 0 : crack.cracked(), Grip.cracked(bits, 1), at);
                for (int i = 0; i < points; i++) {
                    assertEquals(crack.look(i), Grip.look(bits, 1, i), at + ", point " + i);
                }
                for (int f = 0; f <= 2; f += 2) {
                    assertFalse(Grip.gone(bits, f) || Grip.cracked(bits, f) > 0 || Grip.look(bits, f, 0) != Grip.WHOLE, at);
                }
            }
        }
    }

    /** Strikes the lit point until it bursts ({@link RaidRules#HITS} strokes of iron); whether the finger broke away. */
    private static boolean burst(Grip.Crack crack) {
        boolean gone = false;
        for (int i = 0; i < RaidRules.HITS; i++) {
            gone = crack.strike(RaidRules.HITS);
        }
        return gone;
    }
}
