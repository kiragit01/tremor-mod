package tremor.client.hollow;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HollowArrivalTest {
    @Test
    void allInIsDrawnAtOnce() {
        assertTrue(HollowArrival.drawn(1, false, true, true, 9));
    }

    @Test
    void missingChunksAlwaysHoldIt() {
        assertFalse(HollowArrival.drawn(1000, false, true, true, 8));
    }

    @Test
    void aHungLoadingScreenOrBusyMesherHoldsItOnlyAWhile() {
        assertFalse(HollowArrival.drawn(HollowArrival.EASE_TICKS - 1, true, true, true, 9));
        assertFalse(HollowArrival.drawn(HollowArrival.EASE_TICKS - 1, false, true, false, 9));
        assertTrue(HollowArrival.drawn(HollowArrival.EASE_TICKS, true, true, false, 9));
    }

    @Test
    void anUnmeshedOwnSectionHoldsItLongest() {
        assertFalse(HollowArrival.drawn(HollowArrival.LAST_TICKS - 1, false, false, true, 9));
        assertTrue(HollowArrival.drawn(HollowArrival.LAST_TICKS, true, false, false, 9));
    }
}
