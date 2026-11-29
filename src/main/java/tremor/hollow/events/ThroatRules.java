package tremor.hollow.events;

/**
 * The throat of event 3, passed by sneaking (the owner, 2026-11-28: «лучше именно что сделать, чтобы игрок на шифте эту
 * дверь проходил», in place of the root's boil that opened it): what it hears and when it opens again. Plain Java.
 */
public final class ThroatRules {
    /**
     * A shut throat opens again after this long of quiet (ticks: 3 s; it was 5 s, and a player who ran up to it and
     * waited was being pulled in by the ground: the owner, 2026-11-29, «дверь которая ждет тишины наверное чтоб
     * побыстрее активировалась»), counted from the last noise heard or its shutting. Under the time standing still
     * takes to soften the ground ({@code hollow.level.standStillSeconds}, the nightmare's own).
     */
    public static final int QUIET_TICKS = 60;
    /** It hears a step this near (blocks from the noise to the ear's middle, or to the throat's own): the ear's reach. */
    public static final double HEAR = Ear.HEAR;

    private ThroatRules() {
    }

    /** Whether a noise {@code loudness} into the ground, {@code distance} blocks off, is heard: never a sneaking step. */
    public static boolean hears(double loudness, double distance) {
        return loudness > 0 && distance <= HEAR;
    }

    /** Whether a {@code shut} throat opens again at {@code now}: quiet since {@code quietSince} long enough. */
    public static boolean opens(boolean shut, long quietSince, long now) {
        return shut && now - quietSince >= QUIET_TICKS;
    }
}
