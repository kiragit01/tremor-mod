package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ClosingTest {
    /** A way like the filmed lair's: the heart cave's door at 13, the descent from 169, out at 228. */
    private static final int FOOT = 13, DESCENT = 169, OUT = 228;

    /**
     * A runner 5 s from the heart cave's door at a run when the node is taken (round the socket, as in the filmed lair),
     * setting off {@code wait} ticks later at {@code speed} points a tick (0.2 up the descent), standing still from
     * {@code stop} for {@code still} ticks;
     * returns {tick caught (-1 if out), the least gap after the closing's pace is full, the longest stretch at a gap of
     * 11 or more (ticks)}.
     */
    private static double[] run(int wait, double speed, int stop, int still, double phase) {
        double pos = -100 * speed, front = FOOT - Closing.RUN_UP, least = Double.MAX_VALUE;
        int flat = 0, flattest = 0;
        for (int tick = 0; tick < 4000; tick++) {
            boolean moving = tick >= wait && (tick < stop || tick >= stop + still);
            if (moving) {
                pos += FOOT + pos >= DESCENT ? Math.min(speed, 0.2) : speed;
            }
            int at = pos < 0 ? LairShape.HEART : (int) (FOOT + pos);
            if (tick >= Closing.SET_OUT) {
                front = Closing.step(front, at, tick - Closing.SET_OUT, front >= DESCENT ? 0.14 : 0.17, phase);
            }
            if (Closing.caught(front, at, FOOT)) {
                return new double[]{tick, least, flattest};
            }
            if (at >= OUT) {
                return new double[]{-1, least, flattest};
            }
            if (at >= 0 && tick >= Closing.SET_OUT + Closing.CROSS + Closing.RAMP + 60) {
                least = Math.min(least, at - front);
                flat = at - front >= 11 ? flat + 1 : 0;
                flattest = Math.max(flattest, flat);
            }
        }
        return new double[]{-2, least, flattest};
    }

    @Test
    void oneWhoRunsAtOnceIsNeverReachedButFeelsItSurgeAllTheWay() {
        for (double phase = 0; phase < 6.3; phase += 0.5) {
            double[] r = run(10, 0.25, Integer.MAX_VALUE, 0, phase);
            assertEquals(-1, r[0], "out, phase " + phase);
            assertTrue(r[1] >= Closing.NEAR - 0.5, "never nearer than its surges' gap: " + r[1]);
            assertTrue(r[2] <= 5 * 20, "never long at its farthest: " + r[2] + " ticks");
            assertEquals(-1, run(10, 0.2, Integer.MAX_VALUE, 0, phase)[0], "a steady walk gets out too");
        }
    }

    @Test
    void oneWhoDawdlesOrStandsIsTaken() {
        for (double phase = 0; phase < 6.3; phase += 0.5) {
            double[] dawdled = run(80, 0.25, Integer.MAX_VALUE, 0, phase);
            assertTrue(dawdled[0] > 0 && dawdled[0] < 10 * 20, "four seconds standing by the node: shut in, phase " + phase);
            assertEquals(-1, run(40, 0.25, Integer.MAX_VALUE, 0, phase)[0], "two seconds: out");
            for (int stop : new int[]{400, 500, 600, 700}) {
                assertTrue(run(10, 0.25, stop, 80, phase)[0] > 0, "four seconds still on the way: caught");
            }
        }
    }

    @Test
    void itSetsOutLateCrossesTheHeartCaveAndStartsSlowAtItsDoor() {
        double front = FOOT - Closing.RUN_UP;
        int t = 0;
        for (; t < Closing.CROSS; t++) {
            front = Closing.step(front, LairShape.HEART, t, 0.17, 1);
        }
        assertEquals(FOOT, front, 1e-6, "at the door once it has crossed the heart cave's floor");
        for (; t < Closing.CROSS + 20; t++) {
            front = Closing.step(front, LairShape.HEART, t, 0.17, 1);
        }
        double first = front - FOOT;
        assertTrue(first < 0.7, "its first second at the door: a crawl, " + first);
        double before = front;
        for (; t < Closing.CROSS + Closing.RAMP; t++) {
            front = Closing.step(front, LairShape.HEART, t, 0.17, 1);
        }
        assertTrue(Closing.step(front, LairShape.HEART, t, 0.17, 1) - front > 0.16, "full pace after the ramp");
        assertTrue(front - before > 4 * first, "it gathers speed");
        assertTrue(Closing.SET_OUT >= 40 && Closing.SET_OUT <= 60, "two or three seconds after the node is taken");
    }

    @Test
    void theHeartsCaveSqueezesInOnItsDoorAndOneWhoRunsAtOnceIsNeverReached() {
        for (long seed = 1; seed <= 20; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            java.util.Map<Long, Double> at = Closing.squeeze(shape, seed);
            assertTrue(at.size() > 1000, "the whole cave, seed " + seed);
            double[] door = shape.route.get(shape.foot);
            double nearDoor = Double.MAX_VALUE, far = Double.MAX_VALUE;
            for (java.util.Map.Entry<Long, Double> e : at.entrySet()) {
                int[] c = LairShape.cell(e.getKey());
                assertTrue(e.getValue() >= shape.foot - Closing.RUN_UP - 1e-9 && e.getValue() <= shape.foot + 1e-9);
                double d = Math.hypot(c[0] - door[0], c[2] - door[2]);
                if (d > 2 * shape.heart.radius - 3) {
                    far = Math.min(far, -e.getValue()); // the farthest cells' latest
                }
                if (d < 2.5 && c[1] - shape.heart.floorAt(c[0], c[2]) < 2) {
                    nearDoor = Math.min(nearDoor, e.getValue()); // the door's floor, its earliest
                }
            }
            assertTrue(nearDoor > -far, "the door last, seed " + seed + ": " + nearDoor + " against " + -far);
            // A runner from beside the heart straight to the door at a sprint (0.28 a tick), off at once: never in a
            // cell the front has passed, the front crossing the cave as Closing.step crosses it.
            double front = shape.foot - Closing.RUN_UP;
            double x = shape.heart.x + 0.5 + 2.5 * (shape.heart.x - door[0]) / Math.max(1, Math.hypot(shape.heart.x - door[0], shape.heart.z - door[2]));
            double z = shape.heart.z + 0.5 + 2.5 * (shape.heart.z - door[2]) / Math.max(1, Math.hypot(shape.heart.x - door[0], shape.heart.z - door[2]));
            for (int tick = 0; tick < Closing.SET_OUT + Closing.CROSS; tick++) {
                if (tick >= Closing.SET_OUT) {
                    front = Closing.step(front, LairShape.HEART, tick - Closing.SET_OUT, 0.17, 1);
                }
                double dx = door[0] + 0.5 - x, dz = door[2] + 0.5 - z, d = Math.hypot(dx, dz);
                if (d < 0.5) {
                    break;
                }
                x += dx / d * Math.min(d, 0.28);
                z += dz / d * Math.min(d, 0.28);
                int cx = (int) Math.floor(x), cz = (int) Math.floor(z);
                Double mine = at.get(LairShape.key(cx, shape.floorNear(cx, shape.heart.y + 1, cz), cz));
                assertTrue(mine == null || front < mine + 0.6, "seed " + seed + ": reached at tick " + tick);
            }
        }
    }
}
