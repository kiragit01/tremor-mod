package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class SummonTest {
    /** Ticks the clock for {@code seconds} at one-second steps; returns the second it called at, or -1. */
    private static int run(Summon.Clock clock, int seconds, Stage stage, int mass, boolean answering) {
        for (int s = 1; s <= seconds; s++) {
            if (clock.tick(1, stage, false, mass, answering, false, 45)) {
                return s;
            }
        }
        return -1;
    }

    @Test
    void itCallsAfterTheTimeAtHuntingAndAgainAfterAsLong() {
        Summon.Clock clock = new Summon.Clock();
        assertEquals(45, run(clock, 60, Stage.HUNTING, 1, false));
        assertEquals(45, run(clock, 60, Stage.AWAKENING, 2, false), "AWAKENING counts too");
    }

    @Test
    void fallingBelowHuntingOrTakingSomeoneStartsItAgain() {
        Summon.Clock clock = new Summon.Clock();
        assertEquals(-1, run(clock, 40, Stage.HUNTING, 1, false));
        clock.tick(1, Stage.ALERT, false, 1, false, false, 45);
        assertEquals(0, clock.seconds());
        assertEquals(-1, run(clock, 40, Stage.HUNTING, 1, false), "counts from naught again");
        assertFalse(clock.tick(10, Stage.HUNTING, true, 1, false, false, 45), "took someone");
        assertEquals(0, clock.seconds());
    }

    @Test
    void aHugeOneNeverCallsAndOneCallAtATime() {
        assertEquals(-1, run(new Summon.Clock(), 200, Stage.HUNTING, Mass.HUGE, false));
        Summon.Clock clock = new Summon.Clock();
        assertEquals(-1, run(clock, 100, Stage.HUNTING, 2, true), "its last call still answered");
        assertTrue(clock.tick(1, Stage.HUNTING, false, 2, false, false, 45), "it calls as soon as that is over");
    }

    @Test
    void inSilenceItHoldsAndRunsOnWhenItHearsAgain() {
        Summon.Clock clock = new Summon.Clock();
        assertEquals(-1, run(clock, 20, Stage.HUNTING, 1, false));
        for (int s = 0; s < 300; s++) {
            assertFalse(clock.tick(1, Stage.HUNTING, false, 1, false, true, 45), "quiet: no call");
        }
        assertEquals(20, clock.seconds(), 1e-9, "held, not lost");
        assertEquals(25, run(clock, 60, Stage.HUNTING, 1, false), "runs on: 20 + 25 counted");
        // Pulsing: 5 s of noise, 30 of silence, again and again, still calls after 45 counted seconds.
        int counted = 0;
        boolean called = false;
        for (int round = 0; round < 20 && !called; round++) {
            for (int s = 0; s < 5 && !called; s++) {
                counted++;
                called = clock.tick(1, Stage.HUNTING, false, 1, false, false, 45);
            }
            for (int s = 0; s < 30; s++) {
                clock.tick(1, Stage.HUNTING, false, 1, false, true, 45);
            }
        }
        assertTrue(called);
        assertEquals(45, counted);
        assertEquals(-1, run(clock, 30, Stage.HUNTING, 1, false));
        clock.tick(1, Stage.ALERT, false, 1, false, true, 45);
        assertEquals(0, clock.seconds(), 1e-9, "falling below hunting still resets, quiet or not");
    }

    @Test
    void theAnswerIsAThirdFasterThanItsCallerUntilTheLastBlocks() {
        assertEquals(10, Summon.answerSpeed(7.5, 4.8, 40, 5), 1e-9, "a third faster than a seeking caller");
        assertEquals(4.8, Summon.answerSpeed(2, 4.8, 40, 5), 1e-9, "never below its own speed");
        assertEquals(7.5 + Mass.meetingSpeed(6, 5), Summon.answerSpeed(7.5, 4.8, 6, 5), 1e-9, "closing gently");
        assertTrue(Summon.answerSpeed(7.5, 4.8, 6, 5) < Summon.answerSpeed(7.5, 4.8, 40, 5));
    }

    @Test
    void theNearestFreeNaturalOneWithinRangeAnswers() {
        List<Summon.Candidate> all = List.of(
                new Summon.Candidate(30, true, false, false), // a command's
                new Summon.Candidate(40, true, true, true), // busy
                new Summon.Candidate(50, false, true, false), // not free
                new Summon.Candidate(90, true, true, false),
                new Summon.Candidate(70, true, true, false),
                new Summon.Candidate(Summon.ANSWER_RANGE + 1, true, true, false));
        assertEquals(4, Summon.answerer(all));
        assertEquals(-1, Summon.answerer(all.subList(0, 3)), "none may: one rises");
        assertEquals(-1, Summon.answerer(all.subList(5, 6)), "too far");
    }
}
