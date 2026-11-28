package tremor.core.chase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ChasePaceTest {
    private static final double SWIM = 3.9;

    @Test
    void whoeverStandsStillIsCaught() {
        for (ChasePace.Tuning t : new ChasePace.Tuning[]{ChasePace.EASY, ChasePace.NORMAL, ChasePace.HARD}) {
            // at the wanted distance, and even much nearer, a pursuer of a standing player keeps coming
            assertTrue(ChasePace.speed(t, SWIM, ChasePace.wanted(t, SWIM), 0) >= t.floor() * SWIM - 1e-9);
            assertTrue(ChasePace.speed(t, SWIM, 0.5, 0) >= t.floor() * SWIM - 1e-9);
        }
    }

    @Test
    void atTheWantedDistanceItMatchesAFlawlessPlayer() {
        ChasePace.Tuning t = ChasePace.NORMAL;
        assertEquals(SWIM, ChasePace.speed(t, SWIM, ChasePace.wanted(t, SWIM), SWIM), 1e-9);
    }

    @Test
    void itGainsWhenTooFarAndSurgesWhenOutOfReach() {
        ChasePace.Tuning t = ChasePace.NORMAL;
        double wanted = ChasePace.wanted(t, SWIM);
        double within = ChasePace.speed(t, SWIM, wanted * 1.5, SWIM);
        assertTrue(within > SWIM);
        assertTrue(within <= t.ceiling() * SWIM + 1e-9);
        double far = ChasePace.speed(t, SWIM, wanted * 4, SWIM);
        assertTrue(far > t.ceiling() * SWIM);
        assertTrue(far <= t.surge() * SWIM + 1e-9);
    }

    @Test
    void itEasesWhenTooNearButNeverBelowItsFloor() {
        ChasePace.Tuning t = ChasePace.NORMAL;
        double near = ChasePace.speed(t, SWIM, ChasePace.wanted(t, SWIM) * 0.3, SWIM);
        assertTrue(near < SWIM);
        assertTrue(near >= t.floor() * SWIM - 1e-9);
    }

    @Test
    void neverSlowerForBeingFartherBehind() {
        ChasePace.Tuning t = ChasePace.HARD;
        double last = 0;
        for (double behind = 0; behind < 60; behind += 0.5) {
            double speed = ChasePace.speed(t, SWIM, behind, 2.0);
            assertTrue(speed >= last - 1e-9);
            last = speed;
        }
    }

    @Test
    void harderMeansNearerAndLessForgiving() {
        assertTrue(ChasePace.HARD.gap() < ChasePace.NORMAL.gap() && ChasePace.NORMAL.gap() < ChasePace.EASY.gap());
        assertTrue(ChasePace.HARD.floor() > ChasePace.NORMAL.floor() && ChasePace.NORMAL.floor() > ChasePace.EASY.floor());
        assertTrue(ChasePace.HARD.grace() < ChasePace.EASY.grace());
        assertEquals(ChasePace.EASY, ChasePace.of(0));
        assertEquals(ChasePace.EASY, ChasePace.of(1));
        assertEquals(ChasePace.NORMAL, ChasePace.of(2));
        assertEquals(ChasePace.HARD, ChasePace.of(3));
    }

    @Test
    void itLurksOnlyForItsGrace() {
        assertTrue(ChasePace.lurks(ChasePace.NORMAL, 1.0));
        assertFalse(ChasePace.lurks(ChasePace.NORMAL, ChasePace.NORMAL.grace()));
    }
}
