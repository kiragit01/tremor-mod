package tremor.hollow.events;

/**
 * The throat of event 3, passed by sneaking (the owner, 2026-11-28: «лучше именно что сделать, чтобы игрок на шифте эту
 * дверь проходил», in place of the root's boil that opened it): what it hears and when it opens again. Plain Java.
 */
public final class ThroatRules {
    /** A shut throat opens again after this long of quiet (ticks: 5 s), counted from the last noise heard or its shutting. */
    public static final int QUIET_TICKS = 100;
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
