package tremor.core.behavior;

import java.util.List;

/**
 * The call (the owner, 2026-11-20: a tremor under long aggression calls more tremors): one that has stayed at HUNTING
 * or above for {@code summon.afterSeconds} in a row without taking anyone calls, and one more tremor answers, comes and
 * flows into it ({@code tremor.entity.Summons}). This is the pure part: the clock, when to call, who may answer. All
 * numbers provisional. Plain Java.
 */
public final class Summon {
    /** A free natural tremor within this many blocks (horizontally) of the caller answers; else a new one rises. */
    public static final double ANSWER_RANGE = 128;
    /** The caller stands still this long (ticks) before its ring goes out. */
    public static final int HOLD_TICKS = 20;
    /** An answer that has not met its caller in this long (seconds) is given up. */
    public static final double GIVE_UP_SECONDS = 90;
    /**
     * The answer crawls this many times the caller's speed now while it is behind it (the owner: just give it a little
     * more speed when it catches up with another tremor); the caller never waits.
     */
    public static final double RUSH = 4.0 / 3;
    /** The answer goes for a point this many blocks ahead of a moving caller, so it does not brake short of it. */
    public static final double AIM_AHEAD = 6;
    /** For the last this many blocks before contact it closes at the meeting pace ({@link Mass#meetingSpeed}). */
    public static final double SLOW_NEAR = 2;

    private Summon() {
    }

    /** How long one tremor has been at HUNTING or above in a row without taking anyone. */
    public static final class Clock {
        private double seconds;

        public double seconds() {
            return seconds;
        }

        /**
         * One step of {@code dt} seconds. The clock starts again when the anger is below HUNTING, when it took someone,
         * or once it is huge (the huge one's own rules apply then). While it has heard nothing for a while
         * ({@code quiet}, {@code summon.quietSeconds}) it holds where it is and runs on once it hears again (the owner:
         * leaving the noisy place quietly stops the call; pulsing noise cannot dodge it, the time is held, not lost).
         * It does not call while its last call is still being answered ({@code answering}): it waits at the full time
         * and calls as soon as that is over.
         *
         * @return true when it calls now (the clock starts again)
         */
        public boolean tick(double dt, Stage stage, boolean took, int mass, boolean answering, boolean quiet,
                            double afterSeconds) {
            if (took || stage.ordinal() < Stage.HUNTING.ordinal() || Mass.huge(mass)) {
                seconds = 0;
                return false;
            }
            if (quiet) {
                return false;
            }
            seconds = Math.min(seconds + dt, afterSeconds);
            if (seconds >= afterSeconds && !answering) {
                seconds = 0;
                return true;
            }
            return false;
        }
    }

    /**
     * A tremor that might answer a call.
     *
     * @param distance horizontal blocks to the caller
     * @param free     there, not leaving, not taken, not joining, not pulled into a trap, nobody's police
     * @param busy     in a frenzy, its brain off, calling or answering already
     */
    public record Candidate(double distance, boolean free, boolean natural, boolean busy) {
    }

    /** Whether {@code c} may answer: a free natural tremor, not busy, within {@link #ANSWER_RANGE}. */
    public static boolean mayAnswer(Candidate c) {
        return c.free() && c.natural() && !c.busy() && c.distance() <= ANSWER_RANGE;
    }

    /**
     * How fast an answer crawls (blocks a second) {@code distance} from a caller crawling {@code callerSpeed}, which it
     * flows into at {@code contact}: a third faster than the caller and never slower than its own {@code ownSpeed}, and
     * for the last {@link #SLOW_NEAR} blocks the caller's speed plus the meeting pace, so the two close gently.
     */
    public static double answerSpeed(double callerSpeed, double ownSpeed, double distance, double contact) {
        if (distance - contact <= SLOW_NEAR) {
            return callerSpeed + Mass.meetingSpeed(distance, contact);
        }
        return Math.max(ownSpeed, callerSpeed * RUSH);
    }

    /** The index of the nearest of {@code candidates} that may answer, or -1 if none may (a new one rises). */
    public static int answerer(List<Candidate> candidates) {
        int best = -1;
        for (int i = 0; i < candidates.size(); i++) {
            Candidate c = candidates.get(i);
            if (mayAnswer(c) && (best < 0 || c.distance() < candidates.get(best).distance())) {
                best = i;
            }
        }
        return best;
    }
}
