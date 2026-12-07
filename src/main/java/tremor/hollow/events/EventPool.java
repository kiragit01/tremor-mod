package tremor.hollow.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

/**
 * The draw of a hollow's events (the draft the owner liked, 2026-11-27): as many as the marks give, plus one for each
 * heart over the first; a nightmare takes the hardest first, else the order is a shuffle; an event marked as needing a
 * thing of the player's ({@link EventKind#needsItems}: none now, the plate comes up for empty pockets too) is left out
 * for one who carries nothing; one that finds no place gives way to the next. Each event at most once. Plain Java.
 */
public final class EventPool {
    /**
     * The events the draw picks from, one line each: an event taken out of this list never comes up (the owner may
     * drop some or leave them for later, 2026-11-27).
     */
    public static final List<EventKind> POOL = List.of(
            EventKind.OVERGROWN,
            EventKind.SEAM,
            EventKind.SEAM_ACROSS,
            EventKind.PLATE,
            EventKind.THROAT,
            EventKind.KNOT,
            EventKind.TEETH,
            EventKind.GRIP,
            EventKind.TWINS,
            EventKind.TRAP,
            EventKind.TENTACLES);
    /** The marks give an event each, up to this many. */
    public static final int MOST_BY_MARKS = 5;

    private EventPool() {
    }

    /** How many events a hollow of {@code hearts} has for a player of {@code marks}. */
    public static int count(int marks, int hearts) {
        return Math.min(MOST_BY_MARKS, Math.max(0, marks)) + Math.max(0, hearts - 1);
    }

    /**
     * The order the events of {@code pool} are tried in: in a {@code nightmare} the hardest first (ties as shuffled),
     * else shuffled by {@code seed}; those needing a thing of the player's left out unless the player {@code carries}
     * something.
     */
    public static List<EventKind> order(List<EventKind> pool, boolean nightmare, boolean carries, long seed) {
        List<EventKind> order = new ArrayList<>();
        for (EventKind kind : pool) {
            if ((carries || !kind.needsItems) && !order.contains(kind)) {
                order.add(kind);
            }
        }
        // Mixed first: the game's Random gives near seeds near first draws, and some event would never come first.
        Collections.shuffle(order, new Random(seed * 0x9E3779B97F4A7C15L + 0x632BE59BD9B4E019L));
        if (nightmare) {
            order.sort(Comparator.comparingInt((EventKind kind) -> -kind.hardness)); // stable: ties stay shuffled
        }
        return order;
    }

    /**
     * Lays the events of {@code order} until {@code count} are laid: each is tried once ({@code place} lays it and says
     * whether it found a place), and one with no place gives way to the next. The ones laid, in order.
     */
    public static List<EventKind> pick(int count, List<EventKind> order, Predicate<EventKind> place) {
        List<EventKind> laid = new ArrayList<>();
        for (EventKind kind : order) {
            if (laid.size() >= count) {
                break;
            }
            if (place.test(kind)) {
                laid.add(kind);
            }
        }
        return laid;
    }
}
