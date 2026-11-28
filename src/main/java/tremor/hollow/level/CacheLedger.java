package tremor.hollow.level;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which of the belly's entries each cache of a level holds ({@link LevelCaches}), so that every swallowed stack is in
 * exactly one place: free in the belly, held by one cache (reserved: left out of every other use of the belly), or,
 * once broken out, in the world and gone from the belly. Plain Java, over any spot and entry type.
 */
final class CacheLedger<P, E> {
    private final Map<P, List<E>> held = new LinkedHashMap<>();

    /**
     * Shares {@code pool} (the belly's free entries, in the order they are to be given) among {@code spots}, at most
     * {@code per} each, in order, while it lasts: what each spot is to hold (spots left without any are absent). The
     * caller reserves them in the belly.
     */
    Map<P, List<E>> lay(List<P> spots, List<E> pool, int per) {
        Map<P, List<E>> laid = new LinkedHashMap<>();
        int next = 0;
        for (int i = 0; i < spots.size() && next < pool.size(); i++) {
            List<E> take = List.copyOf(pool.subList(next, Math.min(pool.size(), next + per)));
            next += take.size();
            held.put(spots.get(i), take);
            laid.put(spots.get(i), take);
        }
        return laid;
    }

    /** The spot is broken open: what it held, to be taken out of the belly for good (empty if not a spot of ours). */
    List<E> spilled(P spot) {
        List<E> entries = held.remove(spot);
        return entries == null ? List.of() : entries;
    }

    /** The level ends: what the caches still hold, to be given back to the belly (free again); none held after. */
    List<E> clear() {
        List<E> back = new ArrayList<>();
        held.values().forEach(back::addAll);
        held.clear();
        return back;
    }

    boolean holds(P spot) {
        return held.containsKey(spot);
    }

    List<P> spots() {
        return List.copyOf(held.keySet());
    }
}
