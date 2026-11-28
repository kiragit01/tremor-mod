package tremor.client.hollow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class PulseClockTest {
    /** Ticks at which the clock beats over {@code ticks} ticks of one tick each at the given pace. */
    private static List<Integer> beats(PulseClock clock, int ticks, int beatTicks) {
        List<Integer> at = new ArrayList<>();
        for (int t = 1; t <= ticks; t++) {
            int n = clock.advance(1, beatTicks);
            assertTrue(n <= 1);
            if (n == 1) {
                at.add(t);
            }
        }
        return at;
    }

    @Test
    void theFirstBeatComesSoonThenEvenly() {
        PulseClock clock = new PulseClock();
        clock.start(30);
        assertEquals(List.of(PulseClock.FIRST_BEAT_TICKS, PulseClock.FIRST_BEAT_TICKS + 30,
                PulseClock.FIRST_BEAT_TICKS + 60), beats(clock, 75, 30));
        // A beat shorter than the first wait: the first beat after a whole beat.
        clock.start(4);
        assertEquals(List.of(4, 8, 12), beats(clock, 12, 4));
    }

    @Test
    void aQuickerPaceBringsTheNextBeatNearerWithoutRestartingTheWait() {
        PulseClock clock = new PulseClock();
        clock.start(20);
        assertEquals(List.of(10), beats(clock, 10, 20));
        assertEquals(List.of(), beats(clock, 10, 20)); // half way to the next beat
        // At twice the pace the other half takes half as long.
        assertEquals(List.of(5, 15), beats(clock, 15, 10));
    }

    @Test
    void elapsedTimeCountsBeatsAndNothingForNoTime() {
        PulseClock clock = new PulseClock();
        clock.start(10);
        assertEquals(0, clock.advance(0, 10));
        assertEquals(0, clock.advance(-5, 10), "the clock went back");
        assertEquals(0, clock.phase(), 1e-12);
        assertEquals(3, clock.advance(30, 10));
        assertEquals(1, clock.advance(15, 10));
        assertEquals(0.5, clock.phase(), 1e-12);
        assertEquals(3, clock.advance(3, 0), "a pace below one tick counts as one");
        assertEquals(0.5, clock.phase(), 1e-12);
    }

    /**
     * Several hearts beat in turn, evenly through the period: as many beats to a period as hearts are left, each heart
     * once; a broken one drops out and the turn goes round the rest.
     */
    @Test
    void severalHeartsBeatInTurnAndABrokenOneDropsOut() {
        PulseClock clock = new PulseClock();
        int period = 30;
        int living = 3;
        clock.start(period / living);
        List<Integer> hearts = new ArrayList<>();
        List<Integer> at = new ArrayList<>();
        int count = 0;
        for (int t = 1; t <= 150; t++) {
            if (t == 61) {
                living = 2; // one broken
            }
            if (clock.advance(1, period / (double) living) > 0) {
                at.add(t);
                hearts.add(PulseClock.turn(count++, living));
            }
        }
        // Three hearts: a beat every 10 ticks, three to a period, in turn.
        assertEquals(List.of(10, 20, 30, 40, 50, 60), at.subList(0, 6));
        assertEquals(List.of(0, 1, 2, 0, 1, 2), hearts.subList(0, 6));
        // Two left: a beat every 15 ticks, two to a period, the two in turn.
        List<Integer> later = at.subList(7, at.size());
        for (int i = 1; i < later.size(); i++) {
            assertEquals(15, later.get(i) - later.get(i - 1));
        }
        List<Integer> turns = hearts.subList(7, hearts.size());
        for (int i = 1; i < turns.size(); i++) {
            assertTrue(turns.get(i) != turns.get(i - 1) && turns.get(i) < 2);
        }
    }
}
