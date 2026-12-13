package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ClockTest {
    private static final long PEAK = 700;

    @Test
    void aBlockThatSoundedByItselfThroughThePeakNearItIsBroken() {
        assertTrue(Clock.breaks(2, 5, Long.MAX_VALUE, PEAK));
        assertTrue(Clock.breaks(Clock.CAME, PEAK, Long.MAX_VALUE, PEAK)); // sounded as the peak began
        assertFalse(Clock.breaks(Clock.CAME + 0.1, 5, Long.MAX_VALUE, PEAK)); // too far from it
        assertFalse(Clock.breaks(2, PEAK + 1, Long.MAX_VALUE, PEAK)); // silent all through the peak
        assertFalse(Clock.breaks(2, -1, Long.MAX_VALUE, PEAK)); // the clock turned back
    }

    @Test
    void aBlockAPlayerOrAVillagerWorkedIsSparedForAWhile() {
        assertFalse(Clock.breaks(2, 5, 0, PEAK));
        assertFalse(Clock.breaks(2, 5, Clock.WORKED_TICKS - 1, PEAK));
        assertTrue(Clock.breaks(2, 5, Clock.WORKED_TICKS, PEAK)); // long ago
        assertFalse(Clock.breaks(2, 5, -1, PEAK)); // the clock turned back: spared
    }
}
