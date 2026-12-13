package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class PackTest {
    private static final double NEVER = Double.POSITIVE_INFINITY;

    /** A player heard {@code ago} seconds ago at {@code x, z}, running {@code loudAgo} seconds ago, this noisy. */
    private static Pack.Heard heard(String player, double x, double z, double ago, double loudAgo, double noise) {
        return new Pack.Heard(player, x, 64, z, ago, loudAgo, noise);
    }

    private static Pack.Heard running(String player, double x, double z) {
        return heard(player, x, z, 0.5, 0.5, 150);
    }

    @Test
    void twoPlayersRunningFarApartCallOneScoutForTheOneNobodyIsAfter() {
        List<Pack.Place> places = Pack.scouts(List.of(running("A", 0, 0), running("B", 48, 0)), Set.of("A"));
        assertEquals(1, places.size());
        assertEquals("B", places.get(0).player());
        assertEquals(48, places.get(0).x(), 1e-9);
        assertEquals(1, Pack.scouts(List.of(running("A", 0, 0), running("B", 0, 30)), Set.of("B")).size());
        assertEquals(2, Pack.scouts(List.of(running("A", 0, 0), running("B", 48, 0)), Set.of()).size(),
                "after neither: one for each");
    }

    @Test
    void onePlayerOrPlayersTogetherCallNobody() {
        assertTrue(Pack.scouts(List.of(running("A", 0, 0)), Set.of()).isEmpty(), "single player: nothing changes");
        assertTrue(Pack.scouts(List.of(running("A", 0, 0), running("B", 20, 10)), Set.of("A")).isEmpty(),
                "22 blocks apart: one place");
        assertTrue(Pack.scouts(List.of(running("A", 0, 0), running("B", 48, 0)), Set.of("A", "B")).isEmpty(),
                "both have one after them");
    }

    @Test
    void onlyRunningOrJumpingLatelyCounts() {
        assertTrue(Pack.scouts(List.of(running("A", 0, 0), heard("B", 48, 0, 0.5, NEVER, 45)), Set.of("A")).isEmpty(),
                "B only walked");
        assertTrue(Pack.scouts(List.of(running("A", 0, 0), heard("B", 48, 0, 11, 11, 20)), Set.of("A")).isEmpty(),
                "B ran 11 s ago");
        assertEquals(1, Pack.scouts(List.of(running("A", 0, 0), heard("B", 48, 0, 2, 9, 60)), Set.of("A")).size(),
                "B ran 9 s ago, walked since");
    }

    @Test
    void threePlacesCallTwoAndPlayersTogetherShareOneScout() {
        List<Pack.Place> places = Pack.scouts(List.of(running("A", 0, 0), running("B", 48, 0),
                running("C", 0, 48)), Set.of("A"));
        assertEquals(2, places.size());
        assertEquals(Set.of("B", "C"), Set.of(places.get(0).player(), places.get(1).player()));
        places = Pack.scouts(List.of(running("A", 0, 0), heard("B", 48, 0, 1, 1, 150), heard("C", 52, 6, 0.2, 0.2,
                150)), Set.of("A"));
        assertEquals(1, places.size(), "B and C together: one place");
        assertEquals("C", places.get(0).player(), "where the latest heard of them was");
    }

    @Test
    void thePackClosesOnOnePlayerWhoAloneMakesMuchNoise() {
        assertNull(Pack.loud(List.of(heard("A", 0, 0, 0, 0, 400)), null), "one player: nothing changes");
        assertNull(Pack.loud(List.of(heard("A", 0, 0, 0, 0, 150), heard("B", 48, 0, 0, 0, 140)), null),
                "both running: each its own");
        assertEquals("A", Pack.loud(List.of(heard("A", 0, 0, 0, 0, 150), heard("B", 48, 0, 0, NEVER, 45)), null),
                "running where the other walks");
        assertEquals("B", Pack.loud(List.of(heard("A", 0, 0, 20, NEVER, 0), heard("B", 48, 0, 0, 0, 120)), null),
                "running where the other is silent");
        assertNull(Pack.loud(List.of(heard("A", 0, 0, 0, NEVER, 45), heard("B", 48, 0, 0, NEVER, 10)), null),
                "walking is not much noise");
    }

    @Test
    void itStaysOnTheLoudOneUntilHisNoiseFallsUnderHalf() {
        List<Pack.Heard> fading = List.of(heard("A", 0, 0, 0, 0, 80), heard("B", 48, 0, 0, NEVER, 45));
        assertEquals("A", Pack.loud(fading, "A"));
        assertNull(Pack.loud(fading, null), "not enough to start on him");
        assertNull(Pack.loud(List.of(heard("A", 0, 0, 0, 0, 45), heard("B", 48, 0, 0, NEVER, 40)), "A"));
    }

    @Test
    void aloneOrALoneOneTakesAllOfItAsEver() {
        for (int mass = 1; mass <= Mass.MAX_JOINED; mass++) {
            Pack.Catch whole = Pack.spend(mass, 0, false);
            assertEquals(mass, whole.spent(), "alone: all of it");
            assertEquals(mass >= Mass.HUGE, whole.trial(), "from four into the trial, as now");
        }
        assertEquals(new Pack.Catch(1, false), Pack.spend(1, 2, true), "a lone one eats and goes");
    }

    @Test
    void withOthersAboutItSpendsPartAndAtLeastOneStays() {
        assertEquals(new Pack.Catch(1, false), Pack.spend(2, 1, true), "one of two, one heart");
        assertEquals(new Pack.Catch(2, false), Pack.spend(3, 1, false));
        assertEquals(new Pack.Catch(3, false), Pack.spend(4, 1, false), "four: the hollow, three even if 2 would do");
        assertEquals(new Pack.Catch(2, false), Pack.spend(4, 2, true), "one kept for each other player");
        assertEquals(new Pack.Catch(2, false), Pack.spend(4, 3, true), "never less than two into the hollow");
        assertEquals(new Pack.Catch(4, true), Pack.spend(5, 1, false), "five, hearing nobody now: four to the trial");
        assertEquals(new Pack.Catch(3, false), Pack.spend(5, 1, true), "five, hearing another now: the hollow");
        assertEquals(new Pack.Catch(4, true), Pack.spend(9, 2, false));
        for (int mass = 2; mass <= Mass.MAX_JOINED; mass++) {
            for (int others = 1; others <= 4; others++) {
                for (boolean now : new boolean[]{false, true}) {
                    Pack.Catch c = Pack.spend(mass, others, now);
                    assertTrue(c.spent() >= 1 && c.spent() < mass, "at least one stays: " + mass + " " + c);
                    assertEquals(Mass.huge(c.spent()), c.trial());
                    assertTrue(c.trial() || c.spent() <= Pack.HOLLOW_MAX);
                }
            }
        }
    }

    @Test
    void runningIsASprintOrAMountsStepALandingOrAFall() {
        assertTrue(Pack.running("step", "sprinting"));
        assertTrue(Pack.running("step", "sprinting, muffled"));
        assertTrue(Pack.running("step", "mount"));
        assertTrue(Pack.running("hit_ground", "1.3 blocks"));
        assertTrue(Pack.running("fall", null));
        assertFalse(Pack.running("step", null), "a walk");
        assertFalse(Pack.running("step", "sneaking"));
        assertFalse(Pack.running("voice", null));
        assertFalse(Pack.running("block_destroy", null));
    }

    @Test
    void noiseHalvesOverItsHalfLife() {
        assertEquals(50, Pack.noise(100, Pack.NOISE_HALF_LIFE), 1e-9);
        assertEquals(100, Pack.noise(100, 0), 1e-9);
    }
}
