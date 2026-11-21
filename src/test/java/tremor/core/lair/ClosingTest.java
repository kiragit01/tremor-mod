package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ClosingTest {
    /** A way like the filmed lair's: the heart cave's door at 13, the descent from 169, out at 228. */
    private static final int FOOT = 13, DESCENT = 169, OUT = 228;

    /**
     * A runner 15 blocks inside the heart's cave when the node is taken, setting off {@code wait} ticks later at
     * {@code speed} points a tick (0.2 up the descent), standing still from {@code stop} for {@code still} ticks;
     * returns {tick caught (-1 if out), the least gap after the closing's pace is full, the longest stretch at a gap of
     * 11 or more (ticks)}.
     */
    private static double[] run(int wait, double speed, int stop, int still, double phase) {
        double pos = -15, front = FOOT - Closing.RUN_UP, least = Double.MAX_VALUE;
        int flat = 0, flattest = 0;
        for (int tick = 0; tick < 4000; tick++) {
            boolean moving = tick >= wait && (tick < stop || tick >= stop + still);
            if (moving) {
                pos += FOOT + pos >= DESCENT ? Math.min(speed, 0.2) : speed;
            }
            int at = pos < 0 ? LairShape.HEART : (int) (FOOT + pos);
            if (tick >= Closing.SET_OUT) {
                front = Closing.step(front, at, tick - Closing.SET_OUT, front >= DESCENT ? 0.155 : 0.19, phase);
            }
            if (Closing.caught(front, at, FOOT)) {
                return new double[]{tick, least, flattest};
            }
            if (at >= OUT) {
                return new double[]{-1, least, flattest};
            }
            if (at >= 0 && tick >= Closing.SET_OUT + Closing.RAMP + 60) {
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
    void itSetsOutLateAndSlowAndGathersSpeed() {
        double front = FOOT - Closing.RUN_UP, first = 0;
        for (int t = 0; t < 20; t++) {
            front = Closing.step(front, LairShape.HEART, t, 0.19, 1);
        }
        first = front - (FOOT - Closing.RUN_UP);
        assertTrue(first < 0.7, "its first second: a crawl, " + first);
        double before = front;
        for (int t = 20; t < Closing.RAMP; t++) {
            front = Closing.step(front, LairShape.HEART, t, 0.19, 1);
        }
        assertTrue(Closing.step(front, LairShape.HEART, Closing.RAMP, 0.19, 1) - front > 0.18, "full pace after the ramp");
        assertTrue(front - before > 5 * first, "it gathers speed");
        assertTrue(Closing.SET_OUT >= 40 && Closing.SET_OUT <= 60, "two or three seconds after the node is taken");
    }
}
