package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ProcessionTest {
    @Test
    void atDuskOnceInSomeDays() {
        assertFalse(Procession.dusk(6000)); // noon
        assertTrue(Procession.dusk(12000));
        assertTrue(Procession.dusk(12699));
        assertFalse(Procession.dusk(13000)); // night
        assertFalse(Procession.due(1, 0)); // the day after the last: never
        assertTrue(Procession.due(Procession.DAYS_APART, 0));
        assertFalse(Procession.due(Procession.DAYS_APART, Procession.CHANCE)); // not this time
        assertTrue(Procession.due(Long.MAX_VALUE, 0.1)); // never yet
    }

    @Test
    void theWayPassesThePlayerWithinSightNotOverThem() {
        // The player at the origin, the lair 100 blocks north.
        assertEquals(30, Procession.passes(0, 0, 30, 60, 30, -100), 1e-9); // a way straight north, 30 to the east
        assertEquals(5, Procession.passes(0, 0, 3, 4, 30, 40), 1e-9); // its nearest point is where it rises
        assertTrue(Procession.suits(0, 0, 50, 50, -10, -100)); // rises 71 blocks off, passes 28 blocks off
        assertFalse(Procession.suits(0, 0, 10, 50, -10, -100)); // rises within earshot
        assertFalse(Procession.suits(0, 0, 70, 30, 60, -10)); // its way too short
        assertFalse(Procession.suits(0, 0, 70, 0, -70, 0)); // straight over the player
        assertFalse(Procession.suits(0, 0, 90, 30, 90, -100)); // never comes within sight
    }
}
