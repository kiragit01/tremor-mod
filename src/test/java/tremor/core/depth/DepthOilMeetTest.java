package tremor.core.depth;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import tremor.core.chase.ChasePace;

/**
 * How the oil meets the player in the tunnels, measured over many seeded runs of the simulated player
 * ({@link DepthActSimTest}) with the real rules: for each oil that comes against them in front (the oils barring
 * crossings, {@link DepthBar}), whether it shuts the way ahead when they first see it or lies only in its side way,
 * the walls round it black and the way open; how much light it takes to pass and how far they then swim with the way
 * open and no light on it; how many of those oils lie at a turn; and how often the pursuer comes at them from in front.
 */
class DepthOilMeetTest {
    /** How far a player sees the oil along a clear line in the tunnels: as far as the lamp's beam lights it (blocks). */
    static final double SIGHT = DepthSight.REACH + DepthSight.EDGE;

    /** What one difficulty's runs showed. */
    static final class Count {
        int runs, out, bars, shut, open, openLit, turn, turnFork, flash, pursuerAhead, pursuerAheadShut, inked, inkedTurn;
        double light, mostLight, freeSwim, mostFree;

        String line(String name) {
            return String.format(Locale.ROOT, "%-6s runs %d (out %d) | oils in front %d: the way ahead shut when first in"
                            + " sight %d, open %d (%d of them lit already, by its side way's oil) | at a turn %d (a fork"
                            + " turning aside %d) | light to pass %.2f s mean, %.2f most, under a second %d | swum on to the"
                            + " junction and through it with the oil back in its side way and no light on it %.1f cells mean,"
                            + " %.1f most | the pursuer ahead %d times, shutting the way %d | black mouths of side ways without"
                            + " oil passed %d (at a turn %d)",
                    name, runs, out, bars, shut, open, openLit, turn, turnFork, bars == 0 ? 0 : light / bars, mostLight,
                    flash, bars == 0 ? 0 : freeSwim / bars, mostFree, pursuerAhead, pursuerAheadShut, inked, inkedTurn);
        }
    }

    /** One bar's meeting with the player in one run. */
    private static final class Meet {
        boolean seen, passed, litEver;
        double light, free;
    }

    /**
     * Whether the oil at a crossing whose junction is way index {@code j} lies on a straight stretch: the way in one line
     * from three cells before the junction to three past it ({@link DepthTunnels#straight}); else it lies at a turn.
     */
    static boolean onStraight(DepthTunnels t, int j) {
        return t.straight(j - DepthTunnels.STRAIGHT, j + DepthTunnels.STRAIGHT);
    }

    /** Whether the way turns aside at the junction itself (a fork whose wrong way goes straight on). */
    static boolean turnsAt(DepthTunnels t, int j) {
        return !t.straight(j - 1, j + 1);
    }

    /** The index of the way's cell nearest a point (cells). */
    static int along(DepthTunnels t, double[] p) {
        List<int[]> way = t.way();
        int best = 0;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < way.size(); i++) {
            int[] w = way.get(i);
            double d = Math.pow(w[0] + 0.5 - p[0], 2) + Math.pow(w[1] + 0.5 - p[1], 2) + Math.pow(w[2] + 0.5 - p[2], 2);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    static Count measure(DepthAct act, ChasePace.Tuning tuning, long from, long to) {
        Count count = new Count();
        for (long seed = from; seed <= to; seed++) {
            DepthTunnels tunnels = DepthTunnels.of(seed);
            List<DepthTunnels.Crossing> barred = tunnels.barred(act);
            Meet[] meets = new Meet[barred.size()];
            for (int n = 0; n < meets.length; n++) {
                meets[n] = new Meet();
            }
            boolean[] ahead = {false};
            double[] last = {0};
            DepthActSimTest.Result r = DepthActSimTest.run(seed, act, tuning, false, (t, time, pos, centre, mode, hunt,
                                                                                      lightBar, lightOil) -> {
                double dt = time - last[0];
                last[0] = time;
                double[] eye = DepthCrossingsTest.at(t, pos);
                for (int n = 0; n < meets.length; n++) {
                    DepthBar bar = hunt.bars().get(n);
                    Meet m = meets[n];
                    int j = bar.crossing().at();
                    int[] w = t.way().get(j);
                    double[] mid = DepthSight.middle(DepthTunnels.key(w[0], w[1], w[2]));
                    double d = Math.sqrt(Math.pow(mid[0] - eye[0], 2) + Math.pow(mid[1] - eye[1], 2) + Math.pow(mid[2] - eye[2], 2));
                    boolean lit = lightBar && bar.lit();
                    if (m.passed) {
                        continue;
                    }
                    if (lit) {
                        m.light += dt;
                        m.litEver = true;
                        m.free = 0; // counted from the last light on
                    } else if (m.litEver && bar.open() && "swim".equals(mode)) {
                        m.free += DepthAct.SWIM * dt;
                    }
                    if (!m.seen && pos < j && d <= SIGHT && DepthSight.clear(t.cells(), eye, mid)) {
                        m.seen = true;
                        count.bars++;
                        if (bar.open()) {
                            count.open++;
                            count.openLit += m.litEver ? 1 : 0;
                        } else {
                            count.shut++;
                        }
                        if (!onStraight(t, j)) {
                            count.turn++;
                        }
                        if (!bar.crossing().loop() && turnsAt(t, j)) {
                            count.turnFork++;
                        }
                    }
                    if (m.seen && pos > j + 0.5) {
                        m.passed = true;
                        count.light += m.light;
                        count.mostLight = Math.max(count.mostLight, m.light);
                        count.flash += m.light < 1 ? 1 : 0;
                        count.freeSwim += m.free;
                        count.mostFree = Math.max(count.mostFree, m.free);
                    }
                }
                // The pursuer's head ahead of the player along the way, in sight.
                DepthOil oil = hunt.oil();
                boolean now = false, shut = false;
                if (oil != null) {
                    double[] head = oil.headPosition();
                    int hi = along(t, head);
                    double d = Math.sqrt(Math.pow(head[0] - eye[0], 2) + Math.pow(head[1] - eye[1], 2) + Math.pow(head[2] - eye[2], 2));
                    now = hi > pos + 1 && d <= SIGHT && DepthSight.clear(t.cells(), eye, head);
                    if (now) {
                        for (long c : oil.body()) {
                            int ci = along(t, DepthSight.middle(c));
                            int[] w = t.way().get(ci);
                            shut |= ci > pos && DepthTunnels.key(w[0], w[1], w[2]) == c;
                        }
                    }
                }
                if (now && !ahead[0]) {
                    count.pursuerAhead++;
                    count.pursuerAheadShut += shut ? 1 : 0;
                }
                ahead[0] = now;
            });
            count.runs++;
            count.out += r.out() ? 1 : 0;
            // The forks whose wrong way holds no oil: their mouths black from the start, passed by the player.
            for (DepthTunnels.Crossing c : tunnels.crossings()) {
                if (!c.loop() && !barred.contains(c) && r.where() > c.at()) {
                    count.inked++;
                    count.inkedTurn += turnsAt(tunnels, c.at()) ? 1 : 0;
                }
            }
        }
        return count;
    }

    /**
     * A player who swims straight at a barred crossing and never lights it: whether it lets them by (a gap) or takes
     * them (it shuts the way), over every barred crossing of the seeds.
     */
    static int[] unlit(DepthAct act, long from, long to) {
        int passed = 0, taken = 0;
        for (long seed = from; seed <= to; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            for (DepthTunnels.Crossing c : t.barred(act)) {
                DepthBar bar = new DepthBar(t, c);
                double pos = Math.max(DepthTunnels.ROOM_END, c.at() - 20);
                boolean caught = false;
                for (int tick = 0; tick < 1200 && pos <= c.at() + 3; tick++) {
                    bar.step(0.05, (int) Math.abs(Math.round(pos) - c.at()), DepthCrossingsTest.at(t, pos), false, false,
                            act.retreat());
                    pos += DepthAct.SWIM * 0.05;
                    double[] p = DepthCrossingsTest.at(t, pos);
                    if (bar.touches(p[0], p[1], p[2])) {
                        caught = true;
                        break;
                    }
                }
                if (caught) {
                    taken++;
                } else {
                    passed++;
                }
            }
        }
        return new int[]{passed, taken};
    }

    static String table(long from, long to) {
        StringBuilder s = new StringBuilder();
        int all = 0, turns = 0, fewStraight = 0;
        for (long seed = from; seed <= to; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            int straight = 0;
            for (DepthTunnels.Crossing c : t.crossings()) {
                all++;
                boolean turn = !onStraight(t, c.at());
                turns += turn ? 1 : 0;
                straight += turn ? 0 : 1;
            }
            fewStraight += straight < 2 ? 1 : 0;
        }
        s.append(String.format(Locale.ROOT, "crossings %d (%d seeds): at a turn %d, on a straight stretch %d; seeds with"
                + " fewer than two on a straight stretch %d%n", all, to - from + 1, turns, all - turns, fewStraight));
        DepthAct[] acts = {DepthAct.EASY, DepthAct.NORMAL, DepthAct.HARD};
        String[] names = {"easy", "normal", "hard"};
        for (int d = 0; d < 3; d++) {
            s.append(measure(acts[d], DepthAct.pace(d + 1), from, to).line(names[d])).append('\n');
            int[] u = unlit(acts[d], from, to);
            s.append(String.format(Locale.ROOT, "%-6s swimming straight at every barred crossing unlit: let by %d, taken %d%n",
                    names[d], u[0], u[1]));
        }
        return s.toString();
    }

    @org.junit.jupiter.api.Disabled("a tool for the report, not a test: prints how the oil meets the player over seeds"
            + " 1 to 200 and asserts nothing; run it by hand")
    @Test
    void printTheMeetings() {
        System.out.print(table(1, 200));
    }
}
