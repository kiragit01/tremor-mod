package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LairShapeTest {
    private static LairShape shape(long seed) {
        return new LairShape(seed, 5, 5, 2, 3);
    }

    @Test
    void theHeartStandsOnItsSocketsStalkOpenAboveAndAllRound() {
        for (long seed = 1; seed <= 20; seed++) {
            LairShape shape = shape(seed);
            int[] h = shape.heartAt;
            assertEquals(shape.heart.y + 2, h[1]);
            assertTrue(shape.air(h[0], h[1], h[2]) && shape.air(h[0], h[1] + 3, h[2]), "seed " + seed);
            assertFalse(shape.air(h[0], shape.heart.y - 1, h[2]), "the floor under it");
            int beside = 0;
            for (int[] s : shape.socket) {
                assertFalse(s[0] == h[0] && s[2] == h[2] && s[1] >= h[1], "nothing on or over the heart, seed " + seed);
                beside += s[1] == h[1] ? 1 : 0;
            }
            assertEquals(0, beside, "seen from all round, seed " + seed);
            assertTrue(shape.heart.heart && shape.heart == shape.chambers.get(shape.chambers.size() - 1));
            for (LairShape.Chamber c : shape.chambers) {
                assertTrue(c == shape.heart || c.y > shape.heart.y && c.radius < shape.heart.radius,
                        "the heart's cave the deepest and the largest, seed " + seed);
            }
        }
    }

    @Test
    void eachSleeperLiesOnAFloorWithAVeinComingToIt() {
        for (long seed = 1; seed <= 20; seed++) {
            LairShape shape = shape(seed);
            assertEquals(5 + 2 * 4, shape.sleepers.size(), "five round the heart, two in each other cave");
            for (int[] s : shape.sleepers) {
                assertTrue(shape.air(s[0], s[1], s[2]) && !shape.air(s[0], s[1] - 1, s[2]), "seed " + seed);
                assertTrue(shape.chambers.get(s[3]).over(s[0], s[2]), "in its cave");
                boolean veined = shape.veins.stream().anyMatch(v -> !v.dome && v.points.stream()
                        .anyMatch(p -> Math.abs(p[0] - s[0]) <= 1.2 && Math.abs(p[2] - s[2]) <= 1.2));
                assertTrue(veined, "seed " + seed + ": a vein reaches the sleeper at " + s[0] + " " + s[2]);
            }
            for (int[] s : shape.sleepers.subList(0, 5)) {
                assertTrue(Math.hypot(s[0] - shape.heart.x, s[2] - shape.heart.z) >= 4, "clear of the socket");
            }
        }
    }

    @Test
    void theWayRunsFromTheHeartThroughEveryCaveUpToTheMeadowAndIsWalkedBothWays() {
        for (long seed = 1; seed <= 40; seed++) {
            LairShape shape = shape(seed);
            assertTrue(shape.passable(), "seed " + seed);
            double[] first = shape.route.get(0), last = shape.route.get(shape.route.size() - 1);
            assertTrue(shape.heart.has((int) first[0], (int) first[1], (int) first[2]), "it starts in the heart's cave");
            assertEquals(0, last[1], 1e-9, "out on the meadow");
            for (int i = 1; i < shape.route.size(); i++) {
                assertTrue(Math.abs(shape.route.get(i)[1] - shape.route.get(i - 1)[1]) <= 1.0, "steps one can climb");
            }
            assertTrue(shape.foot > 0 && shape.foot < shape.descent && shape.descent < shape.route.size() - 20,
                    "a long descent, seed " + seed);
            for (LairShape.Chamber c : shape.chambers) {
                assertTrue(c.first >= 0 && c.last >= c.first, "the way passes through every cave, seed " + seed);
            }
            // A big place: some hundred blocks from the mouth to the heart, as the crow flies or more across.
            double across = Math.max(shape.max[0] - shape.min[0], shape.max[2] - shape.min[2]);
            assertTrue(across >= 90 && across <= 240, "seed " + seed + ": " + across + " across");
            assertTrue(shape.route.size() >= 180, "a way of some length, seed " + seed);
        }
    }

    @Test
    void theHeartsCaveNeverClosesAndEverythingElseClosesWithAPointOfTheWay() {
        LairShape shape = shape(7);
        int heart = 0;
        for (var e : shape.air.entrySet()) {
            int[] c = LairShape.cell(e.getKey());
            if (shape.heart.has(c[0], c[1], c[2])) {
                assertEquals(LairShape.HEART, e.getValue());
                heart++;
            } else {
                assertTrue(e.getValue() == LairShape.HEART || e.getValue() >= shape.foot && e.getValue() < shape.route.size());
            }
        }
        assertTrue(heart > 2000, "a cave with room for the raid");
        assertEquals(LairShape.HEART, shape.level(shape.heart.x + 3.5, shape.heart.y, shape.heart.z + 0.5, 4));
        double[] far = shape.route.get(shape.descent + 10);
        int level = shape.level(far[0] + 0.5, far[1], far[2] + 0.5, 4);
        assertTrue(Math.abs(level - (shape.descent + 10)) <= 4, "a place in the descent closes with the way there");
        assertEquals(Integer.MIN_VALUE, shape.level(500, 0, 500, 4), "not in the lair");
    }

    @Test
    void theCachesLieInPocketsOffTheWay() {
        for (long seed = 1; seed <= 20; seed++) {
            LairShape shape = shape(seed);
            assertTrue(shape.caches.size() >= 1 && shape.caches.size() <= 3, "seed " + seed);
            for (int[] c : shape.caches) {
                assertTrue(shape.air(c[0], c[1], c[2]) && !shape.air(c[0], c[1] - 1, c[2]), "on a floor, seed " + seed);
                for (LairShape.Chamber chamber : shape.chambers) {
                    assertFalse(chamber.has(c[0], c[1], c[2]), "not in a cave");
                }
                assertTrue(shape.nearestRoute(c[0], c[1], c[2])[1] >= 4, "aside from the way, seed " + seed);
            }
        }
    }

    @Test
    void theSameSeedTheSameLair() {
        LairShape a = shape(42), b = shape(42);
        assertEquals(a.air, b.air);
        assertEquals(a.veins.size(), b.veins.size());
        assertEquals(a.sleepers.get(7)[0], b.sleepers.get(7)[0]);
        assertEquals(a.route.size(), b.route.size());
        int[] cell = LairShape.cell(LairShape.key(-7, -30, 12));
        assertEquals(-7, cell[0]);
        assertEquals(-30, cell[1]);
        assertEquals(12, cell[2]);
    }
}
