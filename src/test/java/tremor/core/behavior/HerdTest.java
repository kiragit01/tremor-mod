package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HerdTest {
    @Test
    void anAnimalNearRunsForAWhileThenSettlesAndRunsAgainLater() {
        assertTrue(Herd.flees(Herd.SENSE, Long.MAX_VALUE)); // near, never ran: it runs
        assertFalse(Herd.flees(Herd.SENSE + 0.1, Long.MAX_VALUE)); // too far to sense it
        assertTrue(Herd.running(0));
        assertTrue(Herd.running(Herd.FLEE_TICKS - 1));
        assertFalse(Herd.running(Herd.FLEE_TICKS)); // settled
        assertFalse(Herd.flees(10, Herd.FLEE_TICKS)); // still near, but too soon to run again
        assertFalse(Herd.flees(10, 300)); // 15 s on: not yet (the owner: every 30 s, not 15)
        assertFalse(Herd.flees(10, Herd.AGAIN_TICKS - 1));
        assertTrue(Herd.flees(10, 600)); // 30 s on: runs again
        assertTrue(Herd.flees(10, -5)); // the clock turned back: as if it never ran
        assertFalse(Herd.running(-5));
    }
}
