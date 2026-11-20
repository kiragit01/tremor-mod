package tremor.hollow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SleeperSwellTest {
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
        assertTrue(steepest < 0.05, "a jump of " + steepest + " in half a tick");
        // Shut (swollen past what a player squeezes by in a way 2 wide) some 4 to 5 seconds.
        int shut = 0;
        for (int t = 0; t < SleeperSwell.TOTAL; t++) {
            shut += (2 + 0.3) * SleeperSwell.share(t) > 2 - 0.6 ? 1 : 0;
        }
        assertTrue(shut >= 80 && shut <= 100, shut + " ticks shut");
    }

    @Test
    void itRestsBeforeItCanBeWokenAgain() {
        assertTrue(SleeperSwell.wakeable(-100_000));
        assertFalse(SleeperSwell.wakeable(5));
        assertFalse(SleeperSwell.wakeable(SleeperSwell.TOTAL + SleeperSwell.REST - 1));
        assertTrue(SleeperSwell.wakeable(SleeperSwell.TOTAL + SleeperSwell.REST));
    }
}
