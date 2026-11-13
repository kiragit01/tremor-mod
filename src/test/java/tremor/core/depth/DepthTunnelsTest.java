package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void pocketsForksAndLoopsAreWhereTheyShouldBe() {
        for (long seed = 0; seed < 60; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            int[] pockets = t.pockets();
            assertTrue(pockets[0] >= 12 && pockets[0] <= 17, "the first pocket soon after the hole");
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
                assertTrue(dead.size() >= 6 && dead.size() <= 10);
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
    void aPlayerWhoBreathesOnlyWhatIsNeededStaysAhead() {
        double worst = Double.MAX_VALUE;
        for (long seed = 0; seed < 200; seed++) {
            double[] margins = Pace.margins(DepthTunnels.of(seed), 300, true);
            for (double m : margins) {
                worst = Math.min(worst, m);
            }
        }
        assertTrue(worst > 0.5, "the closest call " + worst);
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
            assertTrue(count > 60, "seed " + seed + ": a cave some seven blocks across, " + count);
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

    /** The pace of a run, for the tests and for the report ({@code main}). */
    static final class Pace {
        /** A sprint-swim through the winding tunnels as measured (corners and all), blocks a second; air in ticks, used
         * one a tick, back four. */
        static final double SWIM = 3.3;

        /**
         * The margins (seconds) of a player who goes in with {@code air} ticks of air, sprint-swims the way and breathes
         * at a pocket only what the next stretch needs (and a second more): at each pocket, the time from their leaving
         * it to the creature reaching it, and at the end from their head coming out in the cave to the creature
         * reaching the shaft's top.
         */
        static double[] margins(DepthTunnels t, double air) {
            return margins(t, air, false);
        }

        /**
         * {@link #margins(DepthTunnels, double)}, and with {@code lantern} the player also turns the ultraviolet on it
         * from a pocket once it has come within its reach (ten blocks), for as long as they breathe there and the
         * charge lasts: it stands meanwhile and draws back up to six blocks, and the charge comes back while swimming.
         */
        static double[] margins(DepthTunnels t, double air, boolean lantern) {
            double lag = 0, charge = 5, chargedAt = 0;
            Map<Long, Double> times = DepthOil.times(t);
            List<int[]> way = t.way();
            int[] pockets = t.pockets();
            double[] out = new double[pockets.length + 1];
            double now = 0;
            int at = 0;
            for (int n = 0; n <= pockets.length; n++) {
                int to = n < pockets.length ? pockets[n] : way.size() - 1;
                double swim = (to - at) / SWIM;
                now += swim;
                air -= swim * 20;
                at = to;
                if (n == pockets.length) {
                    now += 2 / SWIM; // up into the pool, the head out
                    out[n] = DepthOil.DELAY + times.get(key(way.get(to))) + lag - now;
                    break;
                }
                int next = n + 1 < pockets.length ? pockets[n + 1] : way.size() - 1;
                double need = ((next - to) / SWIM + 1) * 20;
                if (air < need) {
                    double arrive = DepthOil.DELAY + times.get(key(way.get(to))) + lag;
                    double stopped = now;
                    // Stop under the neck, up into the air, breathe, down again and on: half a second of stopping
                    // and rising, half a second of sinking and setting off again.
                    now += 0.5;
                    air = Math.max(air - 10, 0);
                    now += (need + 10 - air) / 80;
                    air = need + 10;
                    now += 0.5;
                    air -= 10;
                    double near = arrive - 10 / DepthOil.SPEED;
                    if (lantern && now > near) {
                        charge = Math.min(5, charge + (Math.max(near, stopped) - chargedAt) / 2);
                        double held = Math.min(charge, now - Math.max(near, stopped));
                        lag += held + held * DepthOil.RETREAT / DepthOil.SPEED;
                        charge -= held;
                        chargedAt = now;
                    }
                }
                out[n] = DepthOil.DELAY + times.get(key(way.get(to))) + lag - now;
            }
            return out;
        }

        private static long key(int[] c) {
            return DepthTunnels.key(c[0], c[1], c[2]);
        }

        public static void main(String[] args) {
            for (long seed = 0; seed < 12; seed++) {
                DepthTunnels t = DepthTunnels.of(seed);
                StringBuilder s = new StringBuilder("seed " + seed + " loops " + t.loops().size() + " pockets "
                        + java.util.Arrays.toString(t.pockets()) + " full air:");
                for (double m : margins(t, 300)) {
                    s.append(String.format(java.util.Locale.ROOT, " %.1f", m));
                }
                s.append(" | with the lantern:");
                for (double m : margins(t, 300, true)) {
                    s.append(String.format(java.util.Locale.ROOT, " %.1f", m));
                }
                s.append(" | from the wall (80) with it:");
                for (double m : margins(t, 80, true)) {
                    s.append(String.format(java.util.Locale.ROOT, " %.1f", m));
                }
                System.out.println(s);
            }
        }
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

    @Test
    void printThePace() {
        Pace.main(new String[0]);
    }
}
