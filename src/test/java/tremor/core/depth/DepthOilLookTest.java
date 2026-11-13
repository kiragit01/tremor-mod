package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class DepthOilLookTest {
    private static final double DT = 1 / 60.0;

    @Test
    void bothLooksTravelInOneByte() {
        for (int eyes = 0; eyes < DepthOilLook.EYES.length; eyes++) {
            for (int glint = 0; glint < DepthOilLook.GLINTS.length; glint++) {
                byte look = DepthOilLook.pack(eyes, glint);
                assertEquals(eyes, DepthOilLook.eyes(look));
                assertEquals(glint, DepthOilLook.glint(look));
            }
        }
    }

    @Test
    void theEyesBlinkTogetherNowAndThenAndNeverAtOnce() {
        int blinks = 0;
        double open = 0, before = DepthOilLook.lids(0);
        boolean shut = false;
        for (double t = 0; t < 600; t += 1 / 240.0) {
            double lids = DepthOilLook.lids(t);
            assertTrue(lids >= 0 && lids <= 1);
            // A lid takes at least a twentieth of a second over its way: no frame in which the eyes are simply gone.
            assertTrue(Math.abs(lids - before) < 0.1, "the lids jump at " + t);
            open += lids > 0.999 ? 1 / 240.0 : 0;
            if (lids == 0 && !shut) {
                blinks++;
            }
            shut = lids == 0;
            before = lids;
        }
        assertTrue(open > 0.93 * 600, "open " + open + " s of 600");
        assertTrue(blinks > 90 && blinks < 130, blinks + " blinks in ten minutes");
    }

    /** Runs the fingers for {@code seconds} from {@code from}, and tells the longest any of them was meanwhile. */
    private static double run(DepthOilLook.Reach reach, double from, double seconds, boolean lit, boolean seared, double room) {
        double longest = 0;
        for (double t = from; t < from + seconds; t += DT) {
            double[] before = lengths(reach);
            reach.step(DT, t, lit, seared, room);
            for (int k = 0; k < DepthOilLook.Reach.FINGERS; k++) {
                double now = reach.length(k);
                // Never beyond the room it has, but for what is still easing back after the room shrank.
                assertTrue(now >= 0 && now <= Math.max(room, before[k]) + 1e-9, "finger " + k + " is " + now + " long with room " + room);
                // It eases back: a frame never takes more than a quarter of what was out.
                assertTrue(now >= before[k] * 0.75 - 0.011, "finger " + k + " gone at once: " + before[k] + " to " + now);
                longest = Math.max(longest, now);
            }
        }
        return longest;
    }

    private static double[] lengths(DepthOilLook.Reach reach) {
        double[] out = new double[DepthOilLook.Reach.FINGERS];
        for (int k = 0; k < out.length; k++) {
            out[k] = reach.length(k);
        }
        return out;
    }

    @Test
    void itReachesInTheDarkAndSnatchesBackFromTheLight() {
        DepthOilLook.Reach reach = new DepthOilLook.Reach();
        run(reach, 0, 6, false, false, 9);
        for (int k = 0; k < DepthOilLook.Reach.FINGERS; k++) {
            assertTrue(reach.length(k) > 1.4, "finger " + k + " only " + reach.length(k) + " out after six seconds of dark");
        }
        // The light finds it: for a moment it has not noticed, then everything goes back and stays in a while.
        double[] out = lengths(reach);
        run(reach, 6, DepthOilLook.Reach.NOTICE - 2 * DT, true, false, 9);
        for (int k = 0; k < DepthOilLook.Reach.FINGERS; k++) {
            assertEquals(out[k], reach.length(k), 1e-9);
        }
        run(reach, 6.15, 0.5, true, false, 9);
        for (int k = 0; k < DepthOilLook.Reach.FINGERS; k++) {
            assertEquals(0, reach.length(k), 1e-9);
        }
        // While the light stays it only tries it, a little way, and not all of them at once all the time.
        double longest = run(reach, 6.65, 40, true, false, 9);
        assertTrue(longest > 0.4 && longest <= DepthOilLook.Reach.PROBE + 1e-9, "it tried the light as far as " + longest);
        // The light gone, it reaches again, and from other places.
        int[] episode = new int[DepthOilLook.Reach.FINGERS];
        for (int k = 0; k < episode.length; k++) {
            episode[k] = reach.episode(k);
        }
        run(reach, 46.65, 6, false, false, 9);
        int moved = 0;
        for (int k = 0; k < DepthOilLook.Reach.FINGERS; k++) {
            assertTrue(reach.length(k) > 1.4);
            moved += reach.episode(k) > 0 ? 1 : 0;
        }
        assertTrue(moved >= 3, "only " + moved + " fingers have been in and out");
    }

    @Test
    void theUltravioletKeepsEveryFingerIn() {
        DepthOilLook.Reach reach = new DepthOilLook.Reach();
        run(reach, 0, 6, false, false, 9);
        run(reach, 6, 0.5, true, true, 9);
        assertEquals(0, run(reach, 6.5, 20, true, true, 9), 1e-9);
    }

    @Test
    void theFingersStayShortOfThePlayer() {
        DepthOilLook.Reach reach = new DepthOilLook.Reach();
        assertTrue(run(reach, 0, 8, false, false, 0.7) <= 0.7 + 1e-9);
        // The player comes nearer: they draw in, eased.
        run(reach, 8, 1, false, false, 0.2);
        for (int k = 0; k < DepthOilLook.Reach.FINGERS; k++) {
            assertTrue(reach.length(k) <= 0.2 + 1e-9);
        }
    }

    @Test
    void aFingerLiesAgainstTheRockThinAtItsTip() {
        for (int k = 0; k < DepthOilLook.Reach.FINGERS; k++) {
            for (int episode = 0; episode < 40; episode++) {
                assertTrue(DepthOilLook.finger(k, episode, 0, 3).isEmpty());
                List<double[]> cubes = DepthOilLook.finger(k, episode, 3.2, 3);
                assertTrue(cubes.size() > 8);
                double along = 0, size = 1;
                for (double[] c : cubes) {
                    assertTrue(c[0] > along && c[0] <= DepthOilLook.BASE + 3.2, "along " + c[0]);
                    assertTrue(c[3] >= DepthOilLook.TIP - 1e-9 && c[3] <= size + 1e-9, "size " + c[3] + " after " + size);
                    // Inside the way: no cube pokes into the rock by more than its waver.
                    assertTrue(Math.abs(c[1]) <= DepthOilLook.HALF - c[3] / 2 + 1e-9 && Math.abs(c[2]) <= DepthOilLook.HALF - c[3] / 2 + 1e-9);
                    along = c[0];
                    size = c[3];
                }
                assertEquals(DepthOilLook.ROOT, cubes.get(0)[3], 1e-9);
                assertTrue(cubes.get(cubes.size() - 1)[3] < DepthOilLook.TIP + 0.02);
            }
        }
        // Not the same place every time: over its episodes a finger lies in each of its three places.
        java.util.Set<Long> places = new java.util.HashSet<>();
        for (int episode = 0; episode < 40; episode++) {
            double[] root = DepthOilLook.finger(0, episode, 2, 0).get(0);
            places.add(Math.round(root[1] * 8) * 100 + Math.round(root[2] * 8));
        }
        assertNotEquals(1, places.size());
    }

    @Test
    void theWetnessCreepsWithTheOilOrDownNeverAcrossItsWay() {
        // A side face of a part going south (+z): along with it.
        assertEquals(5, DepthOilLook.creep(1, 0, 0, 0, 0, 1, 0.3));
        assertEquals(4, DepthOilLook.creep(0, 1, 0, 0.2, 0, -0.9, 0.3));
        // Its front, and any upright face of oil that stands: down.
        assertEquals(2, DepthOilLook.creep(0, 0, 1, 0, 0, 1, 0.3));
        assertEquals(2, DepthOilLook.creep(-1, 0, 0, 0, 0, 0, 0.9));
        // A level face of oil that stands: one of the four level ways.
        for (double hash = 0; hash < 1; hash += 0.05) {
            int way = DepthOilLook.creep(0, -1, 0, 0, 0, 0, hash);
            assertTrue(way == 0 || way == 1 || way == 4 || way == 5);
        }
        // Going up a shaft: up its sides.
        assertEquals(3, DepthOilLook.creep(0, 0, -1, 0, 1, 0, 0.5));
    }
}
