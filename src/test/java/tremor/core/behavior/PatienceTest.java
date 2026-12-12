package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PatienceTest {
    @Test
    void aPlayersSoundNearSpringsItAMobsDoesNot() {
        assertTrue(Patience.springs(false, 0));
        assertTrue(Patience.springs(false, Patience.NEAR));
        assertFalse(Patience.springs(false, Patience.NEAR + 0.1)); // too far: it keeps still
        assertFalse(Patience.springs(true, 1)); // a cow stepping by
    }

    @Test
    void itWaitsSomeMinutes() {
        assertFalse(Patience.over(0));
        assertFalse(Patience.over(Patience.WAIT_TICKS - 1));
        assertTrue(Patience.over(Patience.WAIT_TICKS));
    }
}
