package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tremor.core.lair.LairShape;

class VineSignalTest {
    @Test
    void theSignalGoesOnAlongTouchingCarpetsUpAStepAndNoFarther() {
        // A node at 0 0 0; carpets from beside it along x, a step up at x = 4, a gap at x = 7, one more past it.
        Set<Long> carpets = new HashSet<>();
        for (int x = 1; x <= 3; x++) {
            carpets.add(LairShape.key(x, 0, 0));
        }
        carpets.add(LairShape.key(4, 1, 0));
        carpets.add(LairShape.key(5, 1, 0));
        carpets.add(LairShape.key(6, 1, 0));
        carpets.add(LairShape.key(8, 1, 0));
        carpets.add(LairShape.key(1, 0, 5)); // touching nothing
        Map<Long, VineSignal.Way> ways = VineSignal.ways(carpets, (x, y, z) -> x == 0 && y == 0 && z == 0);
        VineSignal.Way first = ways.get(LairShape.key(1, 0, 0));
        assertEquals(0.5, first.way(), 1e-9, "from the node's face");
        assertEquals(1, first.dx(), 1e-6, "coming in from the node");
        assertEquals(LairShape.key(0, 0, 0), first.node());
        assertEquals(2.5, ways.get(LairShape.key(3, 0, 0)).way(), 1e-9);
        VineSignal.Way up = ways.get(LairShape.key(4, 1, 0));
        assertEquals(2.5 + Math.sqrt(2), up.way(), 1e-6, "a step up, as dust goes");
        assertEquals(up.dx(), up.dy(), 1e-6);
        assertEquals(4.5 + Math.sqrt(2), ways.get(LairShape.key(6, 1, 0)).way(), 1e-6);
        assertNull(ways.get(LairShape.key(8, 1, 0)), "past a gap: not carried");
        assertNull(ways.get(LairShape.key(1, 0, 5)), "touching no node and no carpet that carries");
        assertFalse(VineSignal.ways(carpets, (x, y, z) -> false).containsKey(LairShape.key(1, 0, 0)), "no node: nothing");
    }

    @Test
    void eachCarpetTakesTheNearestNodeByItsWay() {
        Set<Long> carpets = new HashSet<>();
        for (int x = 1; x <= 9; x++) {
            carpets.add(LairShape.key(x, 0, 0));
        }
        Map<Long, VineSignal.Way> ways = VineSignal.ways(carpets, (x, y, z) -> y == 0 && z == 0 && (x == 0 || x == 10));
        assertEquals(LairShape.key(0, 0, 0), ways.get(LairShape.key(3, 0, 0)).node());
        assertEquals(LairShape.key(10, 0, 0), ways.get(LairShape.key(8, 0, 0)).node());
        assertEquals(-1, ways.get(LairShape.key(8, 0, 0)).dx(), 1e-6, "coming in from the far node");
    }
}
