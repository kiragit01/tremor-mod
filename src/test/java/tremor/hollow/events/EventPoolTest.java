package tremor.hollow.events;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventPoolTest {
    /** Every event there is (the pool itself may leave some out). */
    private static final List<EventKind> ALL = List.of(EventKind.values());

    @Test
    void asManyAsTheMarksGivePlusOneForEachHeartOverTheFirst() {
        assertEquals(0, EventPool.count(0, 1));
        assertEquals(1, EventPool.count(1, 1));
        assertEquals(3, EventPool.count(3, 1));
        assertEquals(EventPool.MOST_BY_MARKS, EventPool.count(40, 1));
        assertEquals(2 + 3, EventPool.count(2, 4));
        assertEquals(1, EventPool.count(0, 2), "marks off: the extra heart's one");
    }

    @Test
    void aNightmareTakesTheHardestFirst() {
        for (long seed = 0; seed < 50; seed++) {
            List<EventKind> order = EventPool.order(ALL, true, true, seed);
            for (int i = 1; i < order.size(); i++) {
                assertTrue(order.get(i - 1).hardness >= order.get(i).hardness, "seed " + seed + ": " + order);
            }
            assertEquals(EventKind.TWINS, order.get(0));
        }
    }

    @Test
    void outsideANightmareTheOrderIsAShuffleOfTheWholePool() {
        EnumSet<EventKind> firsts = EnumSet.noneOf(EventKind.class);
        for (long seed = 0; seed < 200; seed++) {
            List<EventKind> order = EventPool.order(ALL, false, true, seed);
            assertEquals(EnumSet.copyOf(ALL), EnumSet.copyOf(order));
            assertEquals(ALL.size(), order.size(), "each at most once");
            firsts.add(order.get(0));
            assertEquals(order, EventPool.order(ALL, false, true, seed), "the same seed, the same order");
        }
        assertEquals(EnumSet.copyOf(ALL), firsts, "any of them may come first");
    }

    @Test
    void theEventNeedingAThingNeverComesUpForOneWhoCarriesNothing() {
        for (long seed = 0; seed < 50; seed++) {
            assertFalse(EventPool.order(ALL, false, false, seed).contains(EventKind.PLATE));
            assertFalse(EventPool.order(ALL, true, false, seed).contains(EventKind.PLATE));
            assertTrue(EventPool.order(ALL, false, true, seed).contains(EventKind.PLATE));
        }
    }

    @Test
    void oneWithNoPlaceGivesWayToTheNext() {
        List<EventKind> order = List.of(EventKind.OVERGROWN, EventKind.SEAM, EventKind.THROAT, EventKind.KNOT);
        List<EventKind> tried = new ArrayList<>();
        List<EventKind> laid = EventPool.pick(2, order, kind -> {
            tried.add(kind);
            return kind != EventKind.SEAM; // no room for a short way here
        });
        assertEquals(List.of(EventKind.OVERGROWN, EventKind.THROAT), laid);
        assertEquals(List.of(EventKind.OVERGROWN, EventKind.SEAM, EventKind.THROAT), tried, "no more tried once laid");
    }

    @Test
    void noPlaceAnywhereLaysNoneAndBlocksNothing() {
        assertEquals(List.of(), EventPool.pick(3, EventPool.order(ALL, false, true, 7), kind -> false));
        assertEquals(List.of(), EventPool.pick(0, ALL, kind -> true));
    }

    @Test
    void thePoolNamesEachEventOnce() {
        assertEquals(EventPool.POOL.size(), EnumSet.copyOf(EventPool.POOL).size());
    }

    @Test
    void anEventLeftOutOfThePoolNeverComesUp() {
        List<EventKind> pool = new ArrayList<>(ALL);
        pool.remove(EventKind.TWINS);
        for (long seed = 0; seed < 50; seed++) {
            assertFalse(EventPool.order(pool, true, true, seed).contains(EventKind.TWINS));
        }
    }
}
