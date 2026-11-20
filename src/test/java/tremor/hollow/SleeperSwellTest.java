package tremor.hollow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SleeperSwellTest {
    private static final double NEVER = 1e6;

    @Test
    void itSwellsHoldsAndSinksWithoutAJump() {
        assertEquals(0, SleeperSwell.share(0));
        assertEquals(0, SleeperSwell.share(SleeperSwell.TOTAL));
        double before = 0;
        double steepest = 0;
        for (double t = 0; t <= SleeperSwell.TOTAL; t += 0.5) {
            double share = SleeperSwell.share(t);
            assertTrue(share >= 0 && share <= 1);
            steepest = Math.max(steepest, Math.abs(share - before));
            before = share;
        }
        // Its rise is half a second, eased: steep enough to shut on a walker in time, never a jump.
        assertTrue(steepest < 0.08, "a jump of " + steepest + " in half a tick");
        // Shut (swollen past what a player squeezes by in a way 2 wide) some 4 seconds.
        int shut = 0;
        for (int t = 0; t < SleeperSwell.TOTAL; t++) {
            shut += (2 + 0.3) * SleeperSwell.share(t) > 2 - 0.6 ? 1 : 0;
        }
        assertTrue(shut >= 75 && shut <= 100, shut + " ticks shut");
    }

    @Test
    void nothingPopsInAnyOfItsStates() {
        // A waking at 200, flinches at 50 and 420 (after its slack time), over a long stretch of game time.
        double before = Double.NaN;
        for (double t = 0; t < 700; t += 0.25) {
            double flinch = t >= 420 ? t - 420 : t >= 50 ? t - 50 : -1;
            double out = SleeperSwell.out(t, 7, t - 200, flinch, 2);
            assertTrue(out >= 0 && out <= 2.3 + 1e-9, out + " at " + t);
            if (!Double.isNaN(before)) {
                assertTrue(Math.abs(out - before) < 0.1, "a jump of " + (out - before) + " at " + t);
            }
            before = out;
        }
    }

    @Test
    void aFlinchJerksItOutAndBackWithinEightTicksThenItHoldsItsBreath() {
        double t0 = 1000;
        double rest = SleeperSwell.out(t0, 3, NEVER, NEVER, 1);
        double most = 0;
        for (double s = 0; s <= SleeperSwell.FLINCH; s += 0.5) {
            most = Math.max(most, SleeperSwell.jerk(s));
        }
        assertEquals(SleeperSwell.JERK, most, 0.01, "a few pixels out");
        assertEquals(0, SleeperSwell.jerk(SleeperSwell.FLINCH), 1e-12, "and back");
        // Holding its breath: it stands still a second after the flinch, wherever its breath was.
        double held = SleeperSwell.out(t0 + 12, 3, NEVER, 12, 1);
        assertEquals(held, SleeperSwell.out(t0 + 24, 3, NEVER, 24, 1), 1e-9);
        assertTrue(rest > 0);
    }

    @Test
    void slackItLiesFlushAndDoesNotBreatheThenTheBreathComesBack() {
        int sunk = SleeperSwell.TOTAL;
        for (int s = sunk; s < sunk + SleeperEar.DEAF - SleeperSwell.COME_BACK; s++) {
            assertEquals(0, SleeperSwell.out(s + 300, 5, s, NEVER, 2), 1e-9, "flush at " + s);
        }
        double back = SleeperSwell.out(sunk + SleeperEar.DEAF + 300, 5, sunk + SleeperEar.DEAF, NEVER, 2);
        assertTrue(back > 0.1, "breathing again: " + back);
    }
}
