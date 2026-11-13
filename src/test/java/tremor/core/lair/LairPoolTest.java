package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class LairPoolTest {
    /** Flat ground, the stain needing a column's distance from the middle; {@code hole} columns are open air. */
    private static LairPool.Ground ground(Set<Long> hole, Set<Long> kept) {
        return new LairPool.Ground() {
            @Override
            public boolean plain(int x, int z) {
                return !hole.contains(key(x, z)) && !kept.contains(key(x, z));
            }

            @Override
            public boolean solid(int x, int z) {
                return !hole.contains(key(x, z));
            }

            @Override
            public double need(int x, int z) {
                return Math.hypot(x, z);
            }
        };
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    @Test
    void onFlatGroundItIsDeepInTheMiddleAndABedAtItsShore() {
        List<LairPool.Cell> cells = LairPool.cells(0, 0, 3.2, ground(Set.of(), Set.of()));
        assertEquals(0, cells.get(0).x());
        assertEquals(0, cells.get(0).z());
        assertEquals(3, cells.get(0).deep(), "the middle the deepest");
        int deep = 0, bed = 0;
        for (LairPool.Cell c : cells) {
            assertTrue(Math.hypot(c.x(), c.z()) < 3.2);
            assertEquals(Math.hypot(c.x(), c.z()) >= 3.2 * LairRules.CORE_DEEP, c.deep() == 0, c.toString());
            deep += c.deep() > 0 ? 1 : 0;
            bed += c.deep() == 0 ? 1 : 0;
        }
        assertEquals(37, cells.size(), "every column within its reach");
        assertTrue(deep >= 9 && bed >= 8, deep + " deep, " + bed + " of bed");
    }

    @Test
    void itNeverOpensToTheAir() {
        // A drop two columns east of the middle: every column the oil could run out of there stays ground, and so do
        // those that would then be open in their turn.
        Set<Long> hole = new HashSet<>();
        for (int z = -9; z <= 9; z++) {
            for (int x = 2; x <= 9; x++) {
                hole.add(key(x, z));
            }
        }
        LairPool.Ground ground = ground(hole, Set.of());
        List<LairPool.Cell> cells = LairPool.cells(0, 0, 3.2, ground);
        Set<Long> pool = new HashSet<>();
        for (LairPool.Cell c : cells) {
            pool.add(key(c.x(), c.z()));
        }
        assertFalse(pool.isEmpty());
        for (LairPool.Cell c : cells) {
            assertTrue(c.x() <= 0, "nothing beside the drop: " + c);
            for (int[] side : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int x = c.x() + side[0], z = c.z() + side[1];
                assertTrue(pool.contains(key(x, z)) || ground.solid(x, z), "open at " + x + " " + z);
            }
        }
    }

    @Test
    void whatMayNotBeTakenStaysAndStillClosesIt() {
        // A kept block (a chest, bedrock) in the middle: no oil there, the rest round it as it would be.
        List<LairPool.Cell> cells = LairPool.cells(0, 0, 3.2, ground(Set.of(), Set.of(key(0, 0))));
        assertEquals(36, cells.size());
        for (LairPool.Cell c : cells) {
            assertFalse(c.x() == 0 && c.z() == 0);
        }
        assertTrue(LairPool.cells(0, 0, 3.2, new LairPool.Ground() {
            @Override
            public boolean plain(int x, int z) {
                return false;
            }

            @Override
            public boolean solid(int x, int z) {
                return true;
            }

            @Override
            public double need(int x, int z) {
                return 0;
            }
        }).isEmpty(), "none on ground that may not be taken");
    }
}
