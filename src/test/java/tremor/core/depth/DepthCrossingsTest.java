package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class DepthCrossingsTest {
    @Test
    void threeToFiveCrossingsSomeDeadEndsSomeLoopsNeverTwoBetweenTheSamePockets() {
        int loops = 0, dead = 0;
        for (long seed = 0; seed < 60; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            List<DepthTunnels.Crossing> cs = t.crossings();
            assertTrue(cs.size() >= 3 && cs.size() <= 5, "seed " + seed + ": " + cs.size() + " crossings");
            for (int n = 0; n < cs.size(); n++) {
                DepthTunnels.Crossing c = cs.get(n);
                loops += c.loop() ? 1 : 0;
                dead += c.loop() ? 0 : 1;
                // The side way opens from the junction.
                int[] j = t.way().get(c.at()), s = c.side().get(0);
                assertEquals(1, Math.abs(j[0] - s[0]) + Math.abs(j[1] - s[1]) + Math.abs(j[2] - s[2]), "seed " + seed);
                for (int[] cell : c.side()) {
                    assertEquals(DepthTunnels.WATER, t.kind(cell[0], cell[1], cell[2]), "seed " + seed);
                }
                if (n > 0) {
                    assertTrue(pocketBetween(t, cs.get(n - 1).at(), c.at()), "seed " + seed + ": two crossings with no pocket between");
                }
            }
        }
        assertTrue(loops > 30 && dead > 30, loops + " loops, " + dead + " dead ends");
    }

    /**
     * The fairness rule: on every difficulty, at every barred crossing, a player who swims straight on with a charged lamp
     * passes it whichever way its side way leaves the junction (the light only where they can see the oil), within the
     * charge; and none comes before the player has had a pocket to crank in since the last.
     */
    @Test
    void everyBarredCrossingCanBeOpenedWithAFullChargeAndAPocketComesBetween() {
        for (DepthAct act : new DepthAct[]{DepthAct.EASY, DepthAct.NORMAL, DepthAct.HARD}) {
            for (long seed = 0; seed < 60; seed++) {
                DepthTunnels t = DepthTunnels.of(seed);
                List<DepthTunnels.Crossing> barred = t.barred(act.barred());
                assertEquals(Math.min(act.barred(), t.crossings().size()), barred.size());
                for (int n = 1; n < barred.size(); n++) {
                    assertTrue(pocketBetween(t, barred.get(n - 1).at(), barred.get(n).at()));
                }
                for (DepthTunnels.Crossing c : barred) {
                    // The eye as it is in the game: at the cell's middle height (logged 0.45 to 0.51 of it in the
                    // proof), but anywhere across the cell as the swimmer drifts (0.0 to 0.99 logged).
                    // And at the brisk swim or a little under it, as the pilot swims in the game (corners, steps).
                    for (double[] off : EYES) for (double swim : new double[]{DepthAct.SWIM, DepthBar.PASS + 0.1}) {
                        double used = passStraight(t, c, act.retreat(), swim, off);
                        assertTrue(used >= 0, "seed " + seed + ": crossing at " + c.at() + " not passed, eye off by "
                                + java.util.Arrays.toString(off));
                        // Within the charge at the brisk swim (a slower one keeps the light on longer).
                        assertTrue(swim < DepthAct.SWIM || used <= act.charge(), "seed " + seed + ": " + used
                                + " s of light against " + act.charge());
                    }
                }
            }
        }
    }

    @Test
    void itWellsOutWhenThePlayerComesNearAndTouchingItCatches() {
        DepthTunnels t = DepthTunnels.of(5);
        DepthTunnels.Crossing c = t.crossings().get(0);
        DepthBar bar = new DepthBar(c, t.way());
        int[] j = t.way().get(c.at());
        assertFalse(bar.touches(j[0] + 0.5, j[1] + 0.5, j[2] + 0.5), "asleep in its side way");
        bar.step(0.05, 20, false, false, 2);
        assertFalse(bar.awake());
        for (int n = 0; n < 40; n++) {
            bar.step(0.05, 4, false, false, 2);
        }
        assertTrue(bar.awake() && !bar.open());
        assertTrue(bar.touches(j[0] + 0.5, j[1] + 0.5, j[2] + 0.5), "the crossing filled");
        // Lit, it draws back far enough to open the crossing, and holds; let go, it wells out again after a waver.
        for (int n = 0; n < 40; n++) {
            bar.step(0.05, 2, true, true, 2);
        }
        assertTrue(bar.open());
        assertEquals(DepthBar.BACK, bar.front(), 1e-9);
        assertFalse(bar.touches(j[0] + 0.5, j[1] + 0.5, j[2] + 0.5));
        // Driven back it keeps its side way's mouth: swimming into it is touching it, passing the junction is not.
        int[] mouth = c.side().get(0);
        assertTrue(bar.touches(mouth[0] + 0.5, mouth[1] + 0.5, mouth[2] + 0.5), "its side way's mouth filled");
        double[] by = {j[0] + 0.5 + 0.2 * (mouth[0] - j[0]), j[1] + 0.5 + 0.2 * (mouth[1] - j[1]),
                j[2] + 0.5 + 0.2 * (mouth[2] - j[2])};
        assertFalse(bar.touches(by[0], by[1], by[2]), "passing the junction a little toward it");
        for (int n = 0; n < 70; n++) {
            bar.step(0.05, 2, false, false, 2);
        }
        assertTrue(bar.open(), "wavering");
        for (int n = 0; n < 40; n++) {
            bar.step(0.05, 2, false, false, 2);
        }
        assertFalse(bar.open(), "out again behind");
    }

    /** For the films and the report: each seed's pockets and crossings, and which are barred on normal. */
    @org.junit.jupiter.api.Disabled("a tool for the films and the reports, not a test: prints twelve seeds' tunnels and"
            + " asserts nothing; run it by hand")
    @Test
    void printTheCrossings() {
        for (long seed = 1; seed <= 12; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            StringBuilder s = new StringBuilder("seed " + seed + " pockets " + java.util.Arrays.toString(t.pockets())
                    + " crossings");
            for (DepthTunnels.Crossing c : t.crossings()) {
                s.append(" ").append(c.at()).append(c.loop() ? "L" : "D");
            }
            s.append(" barred on hard");
            for (DepthTunnels.Crossing c : t.barred(DepthAct.HARD.barred())) {
                s.append(" ").append(c.at()).append(" ").append(kind(t, c)).append(String.format(java.util.Locale.ROOT,
                        " light %.2f/%.2f/%.2f s", passStraight(t, c, DepthAct.EASY.retreat(), DepthAct.SWIM),
                        passStraight(t, c, DepthAct.NORMAL.retreat(), DepthAct.SWIM),
                        passStraight(t, c, DepthAct.HARD.retreat(), DepthAct.SWIM)));
            }
            // Straight stretches of six cells looking back (for the films): the index at their far end and the yaw.
            int[] facing = DepthWall.facing(DepthRoute.of(seed, 0.5, 160, 0.5));
            s.append(" back-views");
            for (int i = DepthTunnels.ROOM_END + 8; i < t.way().size() - 2; i++) {
                int[] q = t.way().get(i), p6 = t.way().get(i - 6);
                if (Math.abs(q[0] - p6[0]) + Math.abs(q[1] - p6[1]) + Math.abs(q[2] - p6[2]) == 6 && q[1] == p6[1]) {
                    int[] d = DepthTunnels.toWorld(facing, p6[0] - q[0], 0, p6[2] - q[2]);
                    s.append(" ").append(i).append("@").append(Math.round(Math.toDegrees(Math.atan2(-d[0], d[2]))));
                    i += 8;
                }
            }
            int[] b = t.barrel();
            s.append(" barrel ").append(b[0]).append(",").append(b[1]).append(",").append(b[2]);
            System.out.println(s);
        }
    }

    private static boolean pocketBetween(DepthTunnels t, int from, int to) {
        for (int p : t.pockets()) {
            if (p > from && p < to) {
                return true;
            }
        }
        return false;
    }

    /** Where a player swimming along the way is at {@code pos} (cells along it, fractional): between the middles. */
    static double[] at(DepthTunnels t, double pos) {
        List<int[]> way = t.way();
        int i = (int) Math.max(0, Math.min(way.size() - 2, Math.floor(pos)));
        double f = Math.max(0, Math.min(1, pos - i));
        int[] p = way.get(i), q = way.get(i + 1);
        return new double[]{p[0] + 0.5 + (q[0] - p[0]) * f, p[1] + 0.5 + (q[1] - p[1]) * f, p[2] + 0.5 + (q[2] - p[2]) * f};
    }

    /** Where they look: along the way, at the point two cells ahead (as one does swimming a winding way). */
    static double[] look(DepthTunnels t, double pos) {
        double[] e = at(t, pos), a = at(t, pos + 2);
        double dx = a[0] - e[0], dy = a[1] - e[1], dz = a[2] - e[2], d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return d < 1e-6 ? new double[]{0, 0, 1} : new double[]{dx / d, dy / d, dz / d};
    }

    /** How a crossing's side way leaves the junction, seen from the way coming into it: up, down or aside, and
     * whether it turns off behind rock within its first two cells. */
    static String kind(DepthTunnels t, DepthTunnels.Crossing c) {
        int[] j = t.way().get(c.at()), s0 = c.side().get(0), s1 = c.side().get(Math.min(1, c.side().size() - 1));
        int[] d = {s0[0] - j[0], s0[1] - j[1], s0[2] - j[2]};
        String k = d[1] > 0 ? "up" : d[1] < 0 ? "down" : "aside";
        boolean bend = c.side().size() > 1 && (s1[0] - s0[0] != d[0] || s1[1] - s0[1] != d[1] || s1[2] - s0[2] != d[2]);
        return k + (bend ? "+bend" : "");
    }

    /**
     * A player swimming straight on at {@code swim} blocks a second toward a barred crossing and past it, never
     * stopping or turning aside, looking along the way with the ultraviolet on whenever the oil is in its beam (the
     * beam's cone and reach, a clear line from the eye, {@link DepthSight}): seconds of light used, or -1 if the oil
     * touched them. From twenty cells short (or the lamp room's far end) to three cells past the junction.
     */
    static double passStraight(DepthTunnels t, DepthTunnels.Crossing c, double retreat, double swim) {
        return passStraight(t, c, retreat, swim, new double[3]);
    }

    /** Where the eye may be off the cell's middle (cells): across the cell either way, a touch low. */
    static final double[][] EYES = {{0, 0, 0}, {0.4, -0.05, 0}, {-0.4, -0.05, 0}, {0, -0.05, 0.4}, {0, -0.05, -0.4},
            {0.4, -0.05, 0.4}, {-0.4, -0.05, -0.4}, {0.4, -0.05, -0.4}, {-0.4, -0.05, 0.4}};

    /** As above, with the eye {@code off} the middle of the way (cells; the part along the way is left out). */
    static double passStraight(DepthTunnels t, DepthTunnels.Crossing c, double retreat, double swim, double[] off) {
        DepthBar bar = new DepthBar(c, t.way());
        double pos = Math.max(DepthTunnels.ROOM_END, c.at() - 20), used = 0, dt = 0.05;
        for (int tick = 0; tick < 1200; tick++) {
            double[] look = look(t, pos), mid = at(t, pos);
            double along = off[0] * look[0] + off[1] * look[1] + off[2] * look[2];
            double[] eye = {mid[0] + off[0] - look[0] * along, mid[1] + off[1] - look[1] * along, mid[2] + off[2] - look[2] * along};
            boolean lit = DepthSight.lights(t.cells(), bar, eye, look);
            long front = bar.frontCell();
            boolean push = front != DepthOil.NONE && dist(eye, DepthSight.middle(front)) < DepthSight.REACH;
            bar.step(dt, (int) Math.abs(Math.round(pos) - c.at()), lit, push, retreat);
            used += lit ? dt : 0;
            pos += swim * dt;
            double[] p = at(t, pos);
            if (bar.touches(p[0], p[1], p[2])) {
                return -1;
            }
            if (pos > c.at() + 3) {
                return used;
            }
        }
        return -1;
    }

    private static double dist(double[] a, double[] b) {
        return Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
    }
}
