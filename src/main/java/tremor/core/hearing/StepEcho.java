package tremor.core.hearing;

import java.util.ArrayDeque;
import java.util.random.RandomGenerator;

/**
 * The echo of the hollow (offered to the owner 2026-11-15, «за спиной повторяются твои же шаги»; his yes 2026-12-25): now and
 * then a player's own steps are heard again behind them, a second late, each where it was taken. When they stop, it
 * comes up to their back, stops as well, and a moment later takes one step more than they did. One player's, plain
 * Java, one tick at a time; {@code S} is the sound of a step.
 */
public final class StepEcho<S> {
    /** So late a step is heard again (ticks): a player walking is some five blocks on by then. */
    public static final int LATE = 22;
    /** It begins so long after the hollow does, and comes again so long after it ended (ticks: 25 to 65 s). */
    static final int GAP_MIN = 500, GAP_MAX = 1300;
    /** So many steps it repeats, and only of somebody walking: so many taken within {@link #LATE}. */
    static final int STEPS_MIN = 10, STEPS_MAX = 18, WALKING = 2;
    /** Its one step more, so long after the last (ticks). */
    static final int PAUSE = 20;

    /** A step, where and when it was taken. */
    public record Step<S>(S sound, double x, double y, double z, long at) {
    }

    private final RandomGenerator random;
    private final ArrayDeque<Step<S>> taken = new ArrayDeque<>();
    private long begins;
    /** Steps it has still to repeat; 0: it is quiet. */
    private int left;
    /** The last it was heard take, and when. */
    private Step<S> last;
    private long lastAt;

    public StepEcho(RandomGenerator random, long now) {
        this.random = random;
        quiet(now);
    }

    /** The player took a step at {@code x, y, z}. */
    public void took(S sound, double x, double y, double z, long now) {
        taken.addLast(new Step<>(sound, x, y, z, now));
    }

    /** The step heard in this tick; null: none. */
    public Step<S> tick(long now) {
        while (!taken.isEmpty() && now - taken.peekFirst().at() > LATE) {
            taken.removeFirst();
        }
        if (left == 0) {
            if (now < begins || taken.size() < WALKING) {
                return null;
            }
            left = STEPS_MIN + random.nextInt(STEPS_MAX - STEPS_MIN + 1);
        }
        Step<S> first = taken.peekFirst();
        if (first != null && now - first.at() == LATE) {
            taken.removeFirst();
            last = first;
            lastAt = now;
            if (--left == 0) { // it breaks off while the player walks on
                quiet(now);
            }
            return first;
        }
        if (first != null || last == null || now - lastAt < PAUSE) {
            return null;
        }
        Step<S> more = last;
        quiet(now);
        return more;
    }

    private void quiet(long now) {
        left = 0;
        last = null;
        begins = now + GAP_MIN + random.nextInt(GAP_MAX - GAP_MIN + 1);
    }
}
