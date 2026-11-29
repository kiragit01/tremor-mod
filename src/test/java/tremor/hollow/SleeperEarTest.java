package tremor.hollow;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SleeperEarTest {
    private static final SleeperEar.Answer NONE = SleeperEar.Answer.NONE, FLINCH = SleeperEar.Answer.FLINCH,
            WAKE = SleeperEar.Answer.WAKE;

    @Test
    void theOuterRingOnlyEverMakesItFlinch() {
        SleeperEar ear = new SleeperEar();
        for (long t = 100; t < 400; t += 8) { // a walker pacing up and down out there
            assertEquals(FLINCH, ear.hear(t, 5.5, false));
        }
        assertEquals(NONE, ear.hear(394, 5.5, false), "one act, one flinch");
        assertEquals(NONE, ear.hear(500, SleeperEar.OUTER + 0.1, false), "out of hearing");
        assertEquals(NONE, ear.hear(500, SleeperEar.OUTER + 0.1, true), "a loud act out of hearing too");
    }

    @Test
    void aStepInTheInnerRingWakesItAtOnceThenItIsSlackAndDeaf() {
        SleeperEar ear = new SleeperEar();
        assertEquals(FLINCH, ear.hear(100, 6, false));
        assertEquals(WAKE, ear.hear(108, 3.9, false));
        assertEquals(108, ear.wokeAt());
        assertEquals(NONE, ear.hear(130, 1.5, false), "swollen");
        long letGo = 108 + SleeperSwell.TOTAL;
        // The one shut out walks past it while it is slack.
        assertEquals(NONE, ear.hear(letGo + 5, 1.0, false));
        assertEquals(NONE, ear.hear(letGo + SleeperEar.DEAF - 1, 2.0, true), "deaf to a loud act too");
        assertEquals(WAKE, ear.hear(letGo + SleeperEar.DEAF, 2.0, false), "awake to steps again");
    }

    @Test
    void loudWakesItAnywhereItHears() {
        assertEquals(WAKE, new SleeperEar().hear(100, 6.5, true));
    }
}
