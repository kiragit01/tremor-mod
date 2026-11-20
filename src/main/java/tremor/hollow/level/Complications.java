package tremor.hollow.level;

import java.util.EnumMap;
import java.util.Map;

import tremor.hollow.Marks;

/**
 * The hollow's answers to the marks ({@link Marks}), unlocked one at a time in a fixed order so that a player learns
 * them one by one: caches with the swallowed ({@link Marks#CACHES_FROM}), sleepers in the walls
 * ({@link Marks#SLEEPERS_FROM}), the dark answering noise ({@link Marks#DARKNESS_FROM}). Each can be forced on or off
 * for testing ({@code /tremor hollow complication}), in memory only. Plain Java.
 */
public final class Complications {
    public enum Kind {
        CACHES(Marks.CACHES_FROM), SLEEPERS(Marks.SLEEPERS_FROM), DARKNESS(Marks.DARKNESS_FROM);

        final int from;

        Kind(int from) {
            this.from = from;
        }
    }

    /** Forced on (true) or off (false); absent: by the marks. */
    private static final Map<Kind, Boolean> FORCED = new EnumMap<>(Kind.class);
    /** How a cache is opened: broken (plain, the default) or pulled out carefully (the mock). */
    private static boolean careful;

    private Complications() {
    }

    /** Forces {@code kind} on or off, or (null) back to the marks. */
    public static void force(Kind kind, Boolean on) {
        if (on == null) {
            FORCED.remove(kind);
        } else {
            FORCED.put(kind, on);
        }
    }

    public static Boolean forced(Kind kind) {
        return FORCED.get(kind);
    }

    public static boolean careful() {
        return careful;
    }

    public static void careful(boolean on) {
        careful = on;
    }

    /** The marks {@code kind} is played at: the player's, or at least its own first mark when forced on; 0 when off. */
    static int marksFor(Kind kind, int marks, boolean marksEnabled) {
        Boolean forced = FORCED.get(kind);
        if (forced != null) {
            return forced ? Math.max(marks, kind.from) : 0;
        }
        return marksEnabled && marks >= kind.from ? marks : 0;
    }

    /** Side pockets with a cache: none before the first mark, one, two from the third. */
    static int caches(int marks) {
        return marks < Marks.CACHES_FROM ? 0 : marks >= 3 ? 2 : 1;
    }

    /** Sleepers in the walls: none before the second mark, then one, two from the fourth, three from the sixth. */
    static int sleepers(int marks) {
        return marks < Marks.SLEEPERS_FROM ? 0 : Math.max(1, Math.min(3, marks / 2));
    }
}
