package tremor.hollow.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The caches' bookkeeping, played against a belly that reserves held entries as {@code tremor.entity.Belly} does
 * (held: still stored, left out of what it gives) and a world of caches and ground: every swallowed stack is counted
 * exactly once, free in the belly, held by a cache, or on the ground and gone from the belly.
 */
class CacheLedgerTest {
    /** A belly: what it stores, and which of those a cache holds. */
    private final List<String> stored = new ArrayList<>(List.of("sword", "bread", "torch", "dirt", "map", "bow", "egg"));
    private final Set<String> held = new HashSet<>();
    /** The world: what lies in each cache, and on the ground. */
    private final Map<Integer, List<String>> caches = new java.util.HashMap<>();
    private final List<String> ground = new ArrayList<>();
    private final CacheLedger<Integer, String> ledger = new CacheLedger<>();

    private List<String> free() {
        return stored.stream().filter(s -> !held.contains(s)).toList();
    }

    private void lay() {
        ledger.lay(List.of(1, 2), free(), 3).forEach((spot, take) -> {
            held.addAll(take);
            caches.put(spot, new ArrayList<>(take));
        });
    }

    private void breakOpen(int spot) {
        ground.addAll(caches.remove(spot));
        for (String gone : ledger.spilled(spot)) {
            held.remove(gone);
            stored.remove(gone);
        }
    }

    private void end() {
        caches.clear();
        ledger.clear().forEach(held::remove);
    }

    /** Every stack once: free in the belly, in a cache (held), or on the ground. */
    private void eachOnce(int all) {
        List<String> seen = new ArrayList<>(free());
        caches.values().forEach(seen::addAll);
        seen.addAll(ground);
        assertEquals(all, seen.size(), seen.toString());
        assertEquals(all, new HashSet<>(seen).size(), seen.toString());
        caches.values().forEach(in -> assertTrue(held.containsAll(in)));
    }

    @Test
    void aStackTakenOutLeavesTheBellyAndTheRestComesBack() {
        lay();
        assertEquals(List.of("sword", "bread", "torch"), caches.get(1));
        assertEquals(List.of("dirt", "map", "bow"), caches.get(2));
        assertEquals(List.of("egg"), free()); // a second cache, the next hollow, the ending: not these
        eachOnce(7);
        breakOpen(1);
        eachOnce(7);
        breakOpenIfAny(1); // broken again (nothing there): nothing more leaves
        end();
        eachOnce(7);
        assertEquals(List.of("dirt", "map", "bow", "egg"), free());
        assertEquals(List.of("sword", "bread", "torch"), ground);
        breakOpenIfAny(2); // after the end the caches are empty and nothing is ours
        eachOnce(7);
    }

    private void breakOpenIfAny(int spot) {
        List<String> in = caches.remove(spot);
        if (in != null) {
            ground.addAll(in);
        }
        ledger.spilled(spot).forEach(gone -> {
            held.remove(gone);
            stored.remove(gone);
        });
    }

    @Test
    void anUntouchedCacheGivesEverythingBack() {
        lay();
        end();
        assertTrue(ground.isEmpty());
        assertTrue(held.isEmpty());
        assertEquals(7, free().size());
        breakOpenIfAny(1);
        assertTrue(ground.isEmpty());
        eachOnce(7);
    }

    @Test
    void anEmptyBellyLaysNothing() {
        stored.clear();
        lay();
        assertTrue(caches.isEmpty());
        assertTrue(ledger.spots().isEmpty());
    }
}
