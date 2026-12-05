package tremor.core.lair;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CacheShardTest {
    @Test
    void aQuarterOfWonLairsOneCacheEach() {
        int with = 0;
        int[] at = new int[3];
        for (long seed = 0; seed < 20_000; seed++) {
            int i = CacheShard.pick(seed, 3);
            assertEquals(i, CacheShard.pick(seed, 3), "the same seed, the same cache");
            if (i >= 0) {
                with++;
                at[i]++;
            }
        }
        assertTrue(Math.abs(with / 20_000.0 - CacheShard.CHANCE) < 0.015, "about one in four: " + with);
        for (int n : at) {
            assertTrue(n > with / 4, "each cache may get it");
        }
        assertEquals(-1, CacheShard.pick(5, 0), "no cache left, no shard");
    }
}
