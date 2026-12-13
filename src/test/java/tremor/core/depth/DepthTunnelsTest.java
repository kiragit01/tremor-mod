package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class DepthTunnelsTest {
    @Test
    void theSameSeedMakesTheSameTunnelsAndAnotherOthers() {
        assertEquals(DepthTunnels.of(3).cells(), DepthTunnels.of(3).cells());
        assertTrue(!DepthTunnels.of(3).cells().equals(DepthTunnels.of(4).cells()));
    }

    @Test
    void theWayGoesOnFromTheHoleOneCellAtATimeAndIsWalledAllRound() {
        for (long seed = 0; seed < 60; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            List<int[]> way = t.way();
            assertEquals(DepthTunnels.LENGTH + DepthTunnels.SHAFT, way.size());
            for (int k = 0; k < DepthWall.TUNNEL; k++) {
                assertEquals(0, way.get(k)[0]);
                assertEquals(0, way.get(k)[1]);
                assertEquals(k, way.get(k)[2]);
            }
            for (int i = 1; i < way.size(); i++) {
                int[] p = way.get(i - 1), q = way.get(i);
                assertEquals(1, Math.abs(p[0] - q[0]) + Math.abs(p[1] - q[1]) + Math.abs(p[2] - q[2]), "seed " + seed);
                assertTrue(q[1] >= DepthTunnels.DOWN && q[1] <= DepthTunnels.UP + DepthTunnels.SHAFT, "seed " + seed);
            }
            // Every open cell is walled: its neighbours are open or rock (or, at the hole's mouth, the open water).
            for (Map.Entry<Long, Integer> e : t.cells().entrySet()) {
                if (!DepthTunnels.open(e.getValue())) {
                    continue;
                }
                long c = e.getKey();
                for (int[] d : DepthTunnels.NEIGHBOURS) {
                    int k = DepthTunnels.k(c) + d[2];
                    if (k < 0) {
                        continue;
                    }
                    int kind = t.kind(DepthTunnels.a(c) + d[0], DepthTunnels.b(c) + d[1], k);
                    assertTrue(kind >= 0, "seed " + seed + ": an open cell beside nothing built");
                }
            }
        }
    }

    @Test
    void aFirstTrialMeetsItsFirstOilOnTheSameStretchEveryTime() {
        assertNull(DepthTunnels.of(3).meeting(), "not a first trial's tunnels: no meeting");
        for (long seed = 0; seed < 30; seed++) {
            DepthTunnels t = DepthTunnels.of(seed, true);
            DepthTunnels.Crossing m = t.meeting();
            assertEquals(DepthTunnels.MEET, m.at(), "seed " + seed);
            assertEquals(1, m.side().size());
            assertArrayEquals(new int[]{1, -1, DepthTunnels.MEET - 1}, m.side().get(0), "its notch a cell aside");
            // Out of the lamp room's hole straight and level, one cell high, no dent in its walls, on past the fork.
            for (int i = DepthTunnels.ROOM_END; i <= DepthTunnels.MEET + 4; i++) {
                assertArrayEquals(new int[]{0, -1, i - 1}, t.way().get(i), "seed " + seed + ", cell " + i);
            }
            for (int i = DepthTunnels.ROOM_END + 1; i <= DepthTunnels.MEET + 3; i++) {
                int k = i - 1;
                assertEquals(DepthTunnels.ROCK, t.kind(0, 0, k), "seed " + seed + ": the roof over cell " + i);
                assertEquals(DepthTunnels.ROCK, t.kind(0, -2, k), "seed " + seed + ": the floor under cell " + i);
                assertEquals(DepthTunnels.ROCK, t.kind(-1, -1, k), "seed " + seed + ": a wall of cell " + i);
                assertEquals(i == DepthTunnels.MEET ? DepthTunnels.WATER : DepthTunnels.ROCK, t.kind(1, -1, k),
                        "seed " + seed + ": the other wall of cell " + i);
            }
            // Its oil the first barred, on every difficulty, and as many barred as ever; its plug three cells long.
            for (DepthAct act : new DepthAct[]{DepthAct.EASY, DepthAct.NORMAL, DepthAct.HARD}) {
                List<DepthTunnels.Crossing> barred = t.barred(act);
                assertSame(m, barred.get(0), "seed " + seed);
                assertTrue(barred.size() <= act.barred());
            }
            assertEquals(DepthTunnels.key(0, -1, DepthTunnels.MEET - 4), new DepthBar(t, m).faceCell());
        }
    }

    @Test
    void pocketsForksAndLoopsAreWhereTheyShouldBe() {
        for (long seed = 0; seed < 60; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            int[] pockets = t.pockets();
            assertTrue(pockets[0] >= DepthTunnels.ROOM_END + 18 && pockets[0] <= DepthTunnels.ROOM_END + 22,
                    "the first pocket some way past the lamp room");
            for (int n = 1; n < pockets.length; n++) {
                int gap = pockets[n] - pockets[n - 1];
                assertTrue(gap >= 26 && gap <= 40, "seed " + seed + ": pockets " + gap + " apart");
            }
            assertTrue(DepthTunnels.LENGTH + DepthTunnels.SHAFT - pockets[pockets.length - 1] <= 40, "seed " + seed);
            for (int p : pockets) {
                int[] c = t.way().get(p);
                assertEquals(DepthTunnels.WATER, t.kind(c[0], c[1] + 1, c[2]), "the neck");
                int air = t.kind(c[0], c[1] + 2, c[2]);
                assertTrue(air == DepthTunnels.POCKET_AIR || air == DepthTunnels.POCKET_LIGHT, "the air over the neck");
            }
            assertTrue(t.forks().length >= 2 && t.forks().length <= 3, "seed " + seed);
            for (List<int[]> dead : t.deadEnds()) {
                assertEquals(DepthTunnels.NOTCH, dead.size(), "a fork's notch, no dead end to swim into");
                int[] end = dead.get(dead.size() - 1);
                int open = 0;
                for (int[] d : DepthTunnels.NEIGHBOURS) {
                    open += DepthTunnels.open(t.kind(end[0] + d[0], end[1] + d[1], end[2] + d[2])) ? 1 : 0;
                }
                assertEquals(1, open, "a dead end ends");
            }
            int loops = t.loops().size();
            assertTrue(loops >= 2 && loops <= 3, "seed " + seed);
        }
    }

    @Test
    void theCreatureIsSlowerThroughTheTunnelsButCutsThroughAtTheLoops() {
        for (long seed = 0; seed < 60; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            Map<Long, Double> times = DepthOil.times(t);
            List<int[]> way = t.way();
            int[] end = way.get(DepthTunnels.LENGTH - 1);
            double along = (DepthTunnels.LENGTH - 1) / DepthOil.SPEED;
            double quickest = times.get(DepthTunnels.key(end[0], end[1], end[2]));
            // Each loop saves it a few seconds, rock and all.
            assertTrue(quickest < along - 0.5 * t.loops().size(), "seed " + seed + ": " + quickest + " against " + along);
            assertTrue(quickest > along - 3 * t.loops().size(), "seed " + seed);
        }
    }

    @Test
    void theCreatureFollowsThePlayerAndTakesTheRockAtALoop() {
        DepthTunnels t = DepthTunnels.of(11);
        int[] loop = t.loops().get(0);
        int[] goal = t.way().get(loop[1]);
        long target = DepthTunnels.key(goal[0], goal[1], goal[2]);
        DepthOil oil = new DepthOil(t);
        Set<Long> seen = new HashSet<>();
        boolean blackened = false;
        for (int n = 0; n < 20 * 120 && oil.head() != target; n++) {
            oil.step(0.05, target, false, false);
            seen.add(oil.head());
            blackened |= oil.blackening() != DepthOil.NONE;
            assertTrue(oil.body().size() <= DepthOil.BODY);
        }
        assertEquals(target, oil.head());
        assertTrue(blackened, "it came through rock");
        boolean rock = false;
        for (long c : seen) {
            rock |= t.cells().get(c) == DepthTunnels.ROCK;
        }
        assertTrue(rock);
        // Lit, it draws back the way it came at a steady pace for exactly as long as it is lit: a flick a flinch, a
        // long light a long retreat; at the beam's edge (no push) it holds; unlit it wavers, then comes on.
        double before = progress(oil);
        oil.step(0.05, target, true, true);
        oil.step(0.05, target, true, true);
        assertEquals(before - 0.1 * DepthOil.RETREAT, progress(oil), 1e-6, "a flick");
        for (int n = 0; n < 20; n++) {
            oil.step(0.05, target, true, true);
        }
        double back = progress(oil);
        assertEquals(before - 1.1 * DepthOil.RETREAT, back, 1e-6, "a second more");
        for (int n = 0; n < 20; n++) {
            oil.step(0.05, target, true, false);
        }
        assertEquals(back, progress(oil), 1e-9, "held at the edge of the reach");
        for (int n = 0; n < 9; n++) {
            oil.step(0.05, target, false, false);
        }
        assertEquals(back, progress(oil), 1e-9, "wavering");
        for (int n = 0; n < 6; n++) {
            oil.step(0.05, target, false, false);
        }
        assertTrue(progress(oil) > back + 0.1, "on again");
        assertTrue(oil.body().size() >= 1);
    }

    /** How far along its trail the head is (cells passed through, and the fraction into the next). */
    private static double progress(DepthOil oil) {
        return oil.trailLength();
    }

    @Test
    void theCaveHasAPoolUnderItsAirAndTheShaftComesUpThroughIt() {
        for (long seed = 0; seed < 30; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            int[] top = t.way().get(t.way().size() - 1);
            assertEquals(DepthTunnels.CAVE_WATER, t.kind(top[0], top[1] + 1, top[2]));
            double[] air = t.caveAir();
            assertTrue(t.inCaveAir(top[0] + 0.5, top[1] + 3.5, top[2] + 0.5), "seed " + seed);
            int count = 0;
            for (int kind : t.cells().values()) {
                count += kind == DepthTunnels.CAVE_AIR || kind == DepthTunnels.CAVE_LIGHT ? 1 : 0;
            }
            assertTrue(count > 150, "seed " + seed + ": a cave some ten blocks across, " + count);
            assertTrue(air[1] > top[1]);
            // Everything open hangs together.
            Set<Long> open = t.openCells();
            Set<Long> reached = new HashSet<>();
            ArrayDeque<Long> queue = new ArrayDeque<>();
            long start = DepthTunnels.key(0, 0, 0);
            reached.add(start);
            queue.add(start);
            while (!queue.isEmpty()) {
                long c = queue.poll();
                for (int[] d : DepthTunnels.NEIGHBOURS) {
                    long n = DepthTunnels.key(DepthTunnels.a(c) + d[0], DepthTunnels.b(c) + d[1], DepthTunnels.k(c) + d[2]);
                    if (open.contains(n) && reached.add(n)) {
                        queue.add(n);
                    }
                }
            }
            assertEquals(open.size(), reached.size());
        }
    }

    @Test
    void theCavesWayOutClimbsOnRockStepsToWhereThePlayerIsOut() {
        int whole = 0;
        for (long seed = 0; seed < 60; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            List<int[]> climb = t.climb();
            int[] top = t.way().get(t.way().size() - 1);
            Set<Long> keys = new HashSet<>();
            for (int[] c : climb) {
                keys.add(DepthTunnels.key(c[0], c[1], c[2]));
            }
            for (int[] c : climb) {
                int kind = t.kind(c[0], c[1], c[2]);
                assertTrue(kind == DepthTunnels.CAVE_AIR || kind == DepthTunnels.CAVE_LIGHT, "seed " + seed);
                // Steps, each on rock: under it only rock, more of the stair, or the cave's own floor's air.
                int under = t.kind(c[0], c[1] - 1, c[2]);
                assertTrue(under == DepthTunnels.ROCK || keys.contains(DepthTunnels.key(c[0], c[1] - 1, c[2]))
                        || c[1] - 1 == top[1] + 3, "seed " + seed + ": a step over a hole at " + c[0] + " " + c[1] + " " + c[2]);
            }
            if (climb.isEmpty()) {
                continue;
            }
            whole += climb.size() >= 3 * (DepthTunnels.CLIMB + 2) ? 1 : 0;
            double[] air = t.caveAir();
            assertTrue(!t.climbedOut(air[0], air[1], air[2]), "seed " + seed + ": out in the middle of the cave");
            int[] last = climb.get(climb.size() - 1);
            int floor = last[1];
            for (int[] c : climb) {
                if (c[0] == last[0] && c[2] == last[2]) {
                    floor = Math.min(floor, c[1]);
                }
            }
            assertTrue(t.climbedOut(last[0] + 0.5, floor + 0.1, last[2] + 0.5), "seed " + seed + ": not out at its top");
        }
        assertTrue(whole >= 50, "the way out climbs all the way on " + whole + " of 60 seeds");
    }

    /**
     * The way out is found by its light: from the pool's edge (standing at the cave's floor round the shaft's top, the
     * eye a block and a half up) some cell of its stair is in plain sight, rock never between, on most seeds.
     */
    @Test
    void theWayOutIsSeenFromThePool() {
        int seen = 0, ways = 0;
        StringBuilder hidden = new StringBuilder();
        for (long seed = 0; seed < 60; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            List<int[]> climb = t.climb();
            if (climb.isEmpty()) {
                continue;
            }
            ways++;
            int[] top = t.way().get(t.way().size() - 1);
            int floor = top[1] + 3;
            boolean any = false;
            // The eye anywhere on the pool's rim: the cave's floor cells next to the shaft's column, within three.
            for (int da = -3; da <= 3 && !any; da++) {
                for (int dk = -3; dk <= 3 && !any; dk++) {
                    int ka = t.kind(top[0] + da, floor, top[2] + dk);
                    if (ka != DepthTunnels.CAVE_AIR && ka != DepthTunnels.CAVE_LIGHT) {
                        continue;
                    }
                    double[] eye = {top[0] + da + 0.5, floor + 1.6, top[2] + dk + 0.5};
                    for (int[] c : climb) {
                        if (clear(t, eye, new double[]{c[0] + 0.5, c[1] + 0.5, c[2] + 0.5})) {
                            any = true;
                            break;
                        }
                    }
                }
            }
            seen += any ? 1 : 0;
            if (!any) {
                hidden.append(' ').append(seed);
            }
        }
        System.out.println("the way out seen from the pool's rim on " + seen + " of " + ways + " seeds with one; hidden:" + hidden);
        assertTrue(seen >= ways * 9 / 10, "seen on " + seen + " of " + ways + "; hidden:" + hidden);
    }

    private static boolean clear(DepthTunnels t, double[] from, double[] to) {
        double d = Math.sqrt(Math.pow(to[0] - from[0], 2) + Math.pow(to[1] - from[1], 2) + Math.pow(to[2] - from[2], 2));
        for (double s = 0; s < d - 0.5; s += 0.1) {
            double f = s / d;
            int kind = t.kind((int) Math.floor(from[0] + (to[0] - from[0]) * f), (int) Math.floor(from[1] + (to[1] - from[1]) * f),
                    (int) Math.floor(from[2] + (to[2] - from[2]) * f));
            if (kind == DepthTunnels.ROCK) {
                return false;
            }
        }
        return true;
    }

    @Test
    void cellsAndTheWorldTurnIntoEachOther() {
        for (int[] f : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int[] o = DepthTunnels.toWorld(f, 3, -2, 7);
            double[] w = DepthTunnels.worldPoint(f, 3.5, -1.5, 7.5);
            assertEquals(o[0] + 0.5, w[0], 1e-9);
            assertEquals(o[1] + 0.5, w[1], 1e-9);
            assertEquals(o[2] + 0.5, w[2], 1e-9);
            double[] c = DepthTunnels.cellPoint(f, w[0] + 0.2, w[1], w[2] - 0.1);
            double[] back = DepthTunnels.worldPoint(f, c[0], c[1], c[2]);
            assertEquals(w[0] + 0.2, back[0], 1e-9);
            assertEquals(w[2] - 0.1, back[2], 1e-9);
            // Into the hole is along the wall's facing.
            int[] in = DepthTunnels.toWorld(f, 0, 0, 1);
            assertEquals(f[0], in[0]);
            assertEquals(f[1], in[2]);
        }
    }

    @Test
    void nichesDentTheWallsButNeverOpenAWayNorChangeTheCreaturesWay() {
        int total = 0;
        for (long seed = 0; seed < 30; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            int niches = 0;
            for (Map.Entry<Long, Integer> e : t.cells().entrySet()) {
                if (e.getValue() != DepthTunnels.NICHE) {
                    continue;
                }
                niches++;
                long c = e.getKey();
                int open = 0;
                for (int[] d : DepthTunnels.NEIGHBOURS) {
                    int kind = t.kind(DepthTunnels.a(c) + d[0], DepthTunnels.b(c) + d[1], DepthTunnels.k(c) + d[2]);
                    open += DepthTunnels.open(kind) ? 1 : 0;
                    assertTrue(kind >= 0, "a niche walled all round");
                }
                assertEquals(1, open, "seed " + seed + ": a niche opens from one cell only");
            }
            total += niches;
            assertEquals(DepthOil.times(t.withoutNiches()), DepthOil.times(t), "seed " + seed);
        }
        assertTrue(total > 30 * 50, "about one face in six along the way: " + total);
    }

    /** The ink climbs a pocket's walls out of the water: the floor first, head height through the grace, above after it. */
    @Test
    void aPocketsBubblesRiseFromTheFloorAndTheRockUnderItsNeck() {
        for (long seed = 0; seed < 30; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            for (int i = 0; i < t.pockets().length; i++) {
                int[] c = t.way().get(t.pockets()[i]);
                List<double[]> springs = t.springs(i, seed);
                assertTrue(springs.size() >= 2 && springs.size() <= 3, "seed " + seed + " pocket " + i);
                for (double[] s : springs) {
                    assertTrue(Math.floor(s[0]) == c[0] && Math.floor(s[1]) == c[1] && Math.floor(s[2]) == c[2],
                            "under the neck, seed " + seed);
                    double fa = s[0] - c[0], fk = s[2] - c[2];
                    boolean floor = s[1] - c[1] < 0.1;
                    boolean wall = fa < 0.1 && !DepthTunnels.open(t.kind(c[0] - 1, c[1], c[2]))
                            || fa > 0.9 && !DepthTunnels.open(t.kind(c[0] + 1, c[1], c[2]))
                            || fk < 0.1 && !DepthTunnels.open(t.kind(c[0], c[1], c[2] - 1))
                            || fk > 0.9 && !DepthTunnels.open(t.kind(c[0], c[1], c[2] + 1));
                    assertTrue(floor || wall, "on the floor or against the rock, seed " + seed + " pocket " + i);
                }
                assertEquals(springs.get(0)[0], t.springs(i, seed).get(0)[0], "the same every tick");
            }
        }
    }

    @Test
    void aPocketsInkClimbsFromTheWaterToTheRoof() {
        for (long seed = 0; seed < 30; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            for (int i = 0; i < t.pockets().length; i++) {
                int water = t.way().get(t.pockets()[i])[1] + 1;
                double head = 0;
                int above = 0;
                for (var w : t.pocketWalls(i).entrySet()) {
                    long c = w.getKey();
                    int b = DepthTunnels.b(c);
                    double share = w.getValue();
                    assertTrue(!DepthTunnels.open(t.kind(DepthTunnels.a(c), b, DepthTunnels.k(c))), "rock, seed " + seed);
                    assertTrue(b == water ? share < 0.25 : b == water + 1 ? share >= 0.25 && share <= 1 : share > 1,
                            "seed " + seed + " pocket " + i + ": " + share + " at " + (b - water) + " over the water");
                    head = b == water + 1 ? Math.max(head, share) : head;
                    above += b > water + 1 ? 1 : 0;
                }
                assertTrue(Math.abs(head - 1) < 1e-9 && above > 0,"seed " + seed + " pocket " + i + ": head " + head + ", above " + above);
            }
        }
    }
}
