package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MimicryTest {
    @Test
    void itPlaysBackOnlyWhileItSearchesLongAfterThePlayerAndTheOneBefore() {
        assertTrue(Mimicry.due(true, Mimicry.QUIET_TICKS, 400, 400));
        assertFalse(Mimicry.due(false, Long.MAX_VALUE, Long.MAX_VALUE, 0)); // not searching
        assertFalse(Mimicry.due(true, Mimicry.QUIET_TICKS - 1, 400, 400)); // heard a player a moment ago
        assertFalse(Mimicry.due(true, Mimicry.QUIET_TICKS, 399, 400)); // too soon after the one before
        assertEquals(Mimicry.GAP_MIN, Mimicry.gap(0));
        assertTrue(Mimicry.gap(0.999) < Mimicry.GAP_MAX);
    }

    @Test
    void aSoundIsPlayedBackNotAtOnceAndNotTooLongAfter() {
        assertFalse(Mimicry.playable(Mimicry.AGED - 1));
        assertTrue(Mimicry.playable(Mimicry.AGED));
        assertTrue(Mimicry.playable(Mimicry.REMEMBERED));
        assertFalse(Mimicry.playable(Mimicry.REMEMBERED + 1));
        assertFalse(Mimicry.playable(-1)); // the clock turned back
    }

    @Test
    void aQuietStepComesBackLouderADoorAsLoudAsItWas() {
        assertEquals(0.6f, Mimicry.volume(0.15f), 1e-6); // a player's step
        assertEquals(0.5f, Mimicry.volume(0.05f), 1e-6);
        assertEquals(1f, Mimicry.volume(1f), 1e-6); // a door
    }
}
