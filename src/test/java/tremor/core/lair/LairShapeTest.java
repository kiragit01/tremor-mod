package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LairShapeTest {
    @Test
    void theHeartStandsOnTheFloorWithRoomOverItAndItsTopOpen() {
        for (long seed = 1; seed <= 20; seed++) {
            LairShape shape = new LairShape(seed, 5, (x, z) -> 28);
            assertEquals(0, shape.floorAt(0, 0));
            assertTrue(shape.cave(0, 0, 0) && shape.cave(0, 4, 0), "seed " + seed);
            assertFalse(shape.cave(0, -1, 0));
            for (int[] s : shape.socket) {
                assertFalse(s[0] == 0 && s[2] == 0, "nothing on the heart, seed " + seed);
            }
        }
    }

    @Test
    void eachSleeperLiesOnTheFloorWithAVeinUnderOrBesideIt() {
        for (long seed = 1; seed <= 20; seed++) {
            LairShape shape = new LairShape(seed, 5, (x, z) -> 28);
            assertEquals(5, shape.sleepers.size());
            for (int[] s : shape.sleepers) {
                assertTrue(shape.cave(s[0], s[1], s[2]) && !shape.cave(s[0], s[1] - 1, s[2]), "seed " + seed);
                assertTrue(Math.hypot(s[0], s[2]) >= 3, "clear of the socket");
                boolean veined = shape.veins.stream().anyMatch(v -> Math.abs(v[0] - s[0]) <= 1
                        && Math.abs(v[2] - s[2]) <= 1);
                assertTrue(veined, "seed " + seed + ": a vein reaches the sleeper at " + s[0] + " " + s[2]);
            }
        }
    }

    @Test
    void theTunnelRunsFromTheCaveUpToTheSurface() {
        for (long seed = 1; seed <= 20; seed++) {
            LairShape shape = new LairShape(seed, 4, (x, z) -> 28);
            assertTrue(shape.open, "seed " + seed);
            double[] last = shape.tunnel.get(shape.tunnel.size() - 1);
            assertTrue(last[1] >= 28, "out at the top");
            double[] first = shape.tunnel.get(0);
            int fx = (int) Math.round(first[0]), fz = (int) Math.round(first[2]);
            assertTrue(shape.cave(fx, (int) Math.floor(first[1]), fz), "it starts in the cave, seed " + seed);
            for (int i = 1; i < shape.tunnel.size(); i++) {
                assertTrue(shape.tunnel.get(i)[1] >= shape.tunnel.get(i - 1)[1], "never down");
                assertTrue(shape.tunnel.get(i)[1] - shape.tunnel.get(i - 1)[1] <= 1.0, "steps one can climb");
            }
        }
        int[] cell = LairShape.cell(LairShape.key(-7, 30, 12));
        assertEquals(-7, cell[0]);
        assertEquals(30, cell[1]);
        assertEquals(12, cell[2]);
    }

    @Test
    void theSameSeedTheSameLair() {
        LairShape a = new LairShape(42, 5, (x, z) -> 30), b = new LairShape(42, 5, (x, z) -> 30);
        assertEquals(a.radius, b.radius);
        assertEquals(a.tunnelAir, b.tunnelAir);
        assertEquals(a.veins.size(), b.veins.size());
        assertEquals(a.sleepers.get(2)[0], b.sleepers.get(2)[0]);
    }
}
