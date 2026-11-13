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
     * The fairness rule: on every difficulty, at every barred crossing, a player with a full charge can open it and pass,
     * and none comes before the player has had a pocket to crank in since the last.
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
                    double used = passWithLight(t, c, act.retreat());
                    assertTrue(used >= 0, "seed " + seed + ": crossing at " + c.at() + " not passed");
                    assertTrue(used <= act.charge(), "seed " + seed + ": " + used + " s of light against " + act.charge());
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
        for (int n = 0; n < 23; n++) {
            bar.step(0.05, 2, false, false, 2);
        }
        assertTrue(bar.open(), "wavering");
        for (int n = 0; n < 30; n++) {
            bar.step(0.05, 2, false, false, 2);
        }
        assertFalse(bar.open(), "out again behind");
    }

    /** For the films and the report: each seed's pockets and crossings, and which are barred on normal. */
    @Test
    void printTheCrossings() {
        for (long seed = 1; seed <= 12; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            StringBuilder s = new StringBuilder("seed " + seed + " pockets " + java.util.Arrays.toString(t.pockets())
                    + " crossings");
            for (DepthTunnels.Crossing c : t.crossings()) {
                s.append(" ").append(c.at()).append(c.loop() ? "L" : "D");
            }
            s.append(" barred on normal");
            for (DepthTunnels.Crossing c : t.barred(DepthAct.NORMAL.barred())) {
                s.append(" ").append(c.at());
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

    /**
     * A player swimming at the tunnels' pace toward a barred crossing, lighting it from the moment it is within the
     * beam's reach until they are past the cell beyond the junction, and stopping short whenever it is not yet open:
     * seconds of light used, or -1 if they could not pass in a minute.
     */
    static double passWithLight(DepthTunnels t, DepthTunnels.Crossing c, double retreat) {
        DepthBar bar = new DepthBar(c, t.way());
        double pos = c.at() - 14, used = 0;
        for (int tick = 0; tick < 1200; tick++) {
            double toJunction = c.at() - pos;
            boolean lit = toJunction <= 9 && bar.awake();
            bar.step(0.05, (int) Math.ceil(Math.abs(toJunction)), lit, toJunction > -1 && toJunction < 10, retreat);
            used += lit ? 0.05 : 0;
            double step = DepthAct.SWIM * 0.05;
            // Never into it: stop a cell and a half short of the junction until it is open.
            if (bar.open() || toJunction - step > 2.4) {
                pos += step;
            }
            int i = (int) Math.floor(pos);
            if (i >= 0 && i < t.way().size()) {
                int[] w = t.way().get(i);
                if (bar.touches(w[0] + 0.5, w[1] + 0.5, w[2] + 0.5)) {
                    return -1;
                }
            }
            if (pos > c.at() + 2.5) {
                return used;
            }
        }
        return -1;
    }
}
