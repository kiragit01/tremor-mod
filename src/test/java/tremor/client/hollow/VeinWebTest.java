package tremor.client.hollow;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VeinWebTest {
    /** A way along x at z = 0, two high (y 1, 2), x 0..199 (rock round it). */
    private static final PathMap.Cells WAY = (x, y, z) -> y >= 1 && y <= 2 && z == 0 && x >= 0 && x < 200;

    private static boolean[] web(int[] texels) {
        boolean[] on = new boolean[256];
        for (int t : texels) {
            on[VeinWeb.v(t) * 16 + VeinWeb.u(t)] = true;
        }
        return on;
    }

    @Test
    void keysAndTexelsPackAndUnpack() {
        long key = VeinWeb.key(-123456, -60, 7654321, 5);
        assertEquals(-123456, VeinWeb.x(key));
        assertEquals(-60, VeinWeb.y(key));
        assertEquals(7654321, VeinWeb.z(key));
        assertEquals(5, VeinWeb.dir(key));
        for (int t : VeinWeb.texels(WAY, 3, 0, 0, 1, 1)) {
            assertTrue(VeinWeb.n(t) > 0 && VeinWeb.n(t) < 1);
            assertTrue(Math.abs(VeinWeb.lag(t)) <= VeinWeb.LAG_MOST + 0.01);
        }
    }

    @Test
    void theWebRunsOnOverTheCreaseFromTheFloorUpTheWall() {
        // The floor's row against the north wall and the wall's row against the floor lie a 32nd of a block apart:
        // where one has the web the other mostly has it too; the wall's row halfway up agrees only by chance.
        int same = 0, chance = 0, rows = 0;
        for (int x = 0; x < 200; x++) {
            boolean[] floor = web(VeinWeb.texels(WAY, x, 0, 0, 1, 0)); // u along z: u 0 at the wall (z 0)
            boolean[] wall = web(VeinWeb.texels(WAY, x, 1, -1, 3, 0)); // u along x, v up: v 0 at the floor
            for (int i = 0; i < 16; i++) {
                boolean f = floor[i * 16], w = wall[i];
                if (f || w) {
                    rows++;
                    same += f == w ? 1 : 0;
                    chance += f == wall[8 * 16 + i] ? 1 : 0;
                }
            }
        }
        assertTrue(rows > 300, "the crease is webbed along much of the way: " + rows);
        assertTrue(same > 0.6 * rows, "the web runs on over the crease: " + same + " of " + rows);
        assertTrue(same > chance + 0.15 * rows, "more than by chance: " + same + " against " + chance);
    }

    @Test
    void theWebIsThickestInTheCreasesAndNearAHeart() {
        int crease = 0, creaseAll = 0, middle = 0, middleAll = 0, far = 0, near = 0;
        for (int x = 0; x < 200; x++) {
            int[] texels = VeinWeb.texels(WAY, x, 0, 0, 1, 0);
            far += texels.length;
            near += VeinWeb.texels(WAY, x, 0, 0, 1, VeinWeb.heart(1)).length;
            boolean[] on = web(texels);
            for (int v = 0; v < 16; v++) {
                for (int u = 0; u < 16; u++) {
                    if (u < 2 || u > 13) {
                        creaseAll++;
                        crease += on[v * 16 + u] ? 1 : 0;
                    } else if (u >= 6 && u <= 9) {
                        middleAll++;
                        middle += on[v * 16 + u] ? 1 : 0;
                    }
                }
            }
        }
        double c = crease / (double) creaseAll, m = middle / (double) middleAll;
        assertTrue(c > 1.8 * m, "the creases " + c + " against the middle of the floor " + m);
        assertTrue(m > 0.02, "the middle is not bare: " + m);
        assertTrue(near > 1.5 * far, "a heart a block off thickens it: " + near + " against " + far);
    }

    @Test
    void theWebLiesOnEveryFaceAWayReachesNotOnAHeartNorInAPocketNoWayReaches() {
        // A heart in the floor at x 0; a pocket at z 5 no way reaches.
        PathMap.Cells cells = (x, y, z) -> y >= 1 && y <= 2 && (z == 0 && x >= 0 && x < 10 || z == 5 && x == 3);
        int[] box = {-2, -1, -2, 14, 5, 10};
        PathMap heart = PathMap.walk(cells, -2, -1, -2, 11, 3, 7, 0, 0, 0);
        Set<Long> bare = Set.of(VeinTrace.key(0, 0, 0));
        VeinWeb.Change first = VeinWeb.change(cells, box, null, Set.of(), List.of(heart), bare, 9, 1, 0);
        Set<Long> made = new HashSet<>();
        for (long k : first.make()) {
            made.add(k);
        }
        assertTrue(made.contains(VeinWeb.key(5, 0, 0, 1)), "the floor");
        assertTrue(made.contains(VeinWeb.key(5, 3, 0, 0)), "the ceiling");
        assertTrue(made.contains(VeinWeb.key(5, 1, -1, 3)) && made.contains(VeinWeb.key(5, 2, 1, 2)), "the walls");
        assertTrue(made.contains(VeinWeb.key(10, 1, 0, 4)), "the end of the way");
        assertFalse(made.contains(VeinWeb.key(0, 0, 0, 1)), "not over the heart");
        assertFalse(made.contains(VeinWeb.key(3, 0, 5, 1)), "not in the pocket");
        long nearest = first.make()[0], farthest = first.make()[first.make().length - 1];
        assertTrue(Math.abs(VeinWeb.x(nearest) - 9) <= 1 && Math.abs(VeinWeb.x(farthest) - 9) >= 8, "nearest first");
        assertEquals(0, first.gone().length);
        // A block put at x 7: the faces it covers are gone, its own are made, those beside it whose crease came are
        // made again, the rest stay.
        PathMap.Cells after = (x, y, z) -> cells.open(x, y, z) && !(x == 7 && y == 1 && z == 0);
        VeinWeb.Change second = VeinWeb.change(after, box, cells, made, List.of(heart), bare, 9, 1, 0);
        Set<Long> gone = new HashSet<>(), again = new HashSet<>();
        for (long k : second.gone()) {
            gone.add(k);
        }
        for (long k : second.make()) {
            again.add(k);
        }
        assertTrue(gone.contains(VeinWeb.key(7, 0, 0, 1)), "the floor under the block");
        assertTrue(again.contains(VeinWeb.key(7, 1, 0, 1)) && again.contains(VeinWeb.key(7, 1, 0, 4)), "its faces");
        assertTrue(again.contains(VeinWeb.key(6, 0, 0, 1)), "the floor beside it, whose crease came");
        assertTrue(gone.contains(VeinWeb.key(7, 1, -1, 3)), "the wall it covers");
        assertFalse(again.contains(VeinWeb.key(3, 0, 0, 1)), "the floor far off stays as it is");
    }

    @Test
    void noWebOnABambooStalksSidesInTheAirAndOnACarpetsTopNotUnderIt() {
        // The way of the test above; a bamboo stalk at x 3 (no side full), a carpet at x 6 (full only below, 1/16 high).
        PathMap.Cells cells = new PathMap.Cells() {
            @Override
            public boolean open(int x, int y, int z) {
                return y >= 1 && y <= 2 && z == 0 && x >= 0 && x < 10 && !(x == 3 && y <= 2 || x == 6 && y == 1);
            }

            @Override
            public int shape(int x, int y, int z) {
                return x == 3 && z == 0 && y >= 1 && y <= 2 ? 0 : x == 6 && y == 1 && z == 0 ? 1 | 1 << PathMap.LOW
                        : open(x, y, z) ? 0 : PathMap.FULL;
            }
        };
        int[] box = {-2, -1, -2, 14, 5, 5};
        PathMap heart = PathMap.walk(cells, -2, -1, -2, 11, 3, 2, 9, 1, 0);
        Set<Long> made = new HashSet<>();
        for (long k : VeinWeb.change(cells, box, null, Set.of(), List.of(heart), Set.of(), 9, 1, 0).make()) {
            made.add(k);
        }
        assertFalse(made.contains(VeinWeb.key(3, 1, 0, 5)) || made.contains(VeinWeb.key(3, 2, 0, 5)),
                "none on the stalk's sides");
        assertTrue(made.contains(VeinWeb.key(3, 0, 0, 1)) && made.contains(VeinWeb.key(3, 1, -1, 3)),
                "the rock under and beside the stalk keeps it");
        assertFalse(made.contains(VeinWeb.key(6, 1, 0, 1)), "none at a block's height over the carpet");
        assertTrue(made.contains(VeinWeb.key(6, 0, 0, 1)), "the floor's own, lifted onto the carpet");
        assertEquals(1 / 16f, VeinWeb.face(cells, VeinWeb.key(6, 0, 0, 1), List.of(heart)).raise);
        assertEquals(0f, VeinWeb.face(cells, VeinWeb.key(5, 0, 0, 1), List.of(heart)).raise);
        assertTrue(made.contains(VeinWeb.key(6, 1, -1, 3)), "the wall beside the carpet keeps it");
    }

    @Test
    void aBeatIsBrightestAtItsHeartAndDiesOutWhereTwoRegionsMeet() {
        assertEquals(1, VeinWeb.strength(0), 1e-9);
        assertTrue(VeinWeb.strength(12) < VeinWeb.strength(4) && VeinWeb.strength(60) > 0.35, "falls, still seen");
        assertEquals(0, VeinWeb.border(20, 20), 1e-9);
        assertEquals(0, VeinWeb.border(22, 20), 1e-9);
        assertEquals(1, VeinWeb.border(10, 10 + VeinWeb.BORDER), 1e-9);
        assertEquals(1, VeinWeb.border(10, Double.NaN), 1e-9);
        double half = VeinWeb.border(10, 10 + VeinWeb.BORDER / 2);
        assertTrue(half > 0.3 && half < 0.7);
        assertTrue(VeinWeb.level(0.05, 0.9, 0.4) > 0 && VeinWeb.level(0.05, 0.9, 0.4) < VeinWeb.level(0.05, 0.9, 1),
                "a weak head lights, darker");
        assertEquals(0, VeinWeb.level(0.8, 0.5, 0.4), "a weak tail does not");
    }

    /**
     * A way leading to a heart and its twin, about as far (the owner, 2026-11-29: the web lit only by the heart): the
     * border put out both all along it, so there their beats run together and the nearer lights it. Two beats meeting
     * head-on, or a place with no slope known (a shaft), keep the border.
     */
    @Test
    void twoHeartsDownOneWayDoNotPutEachOtherOut() {
        assertTrue(VeinWeb.border(20, 20.2) < 0.05 && VeinWeb.border(20.2, 20) == 0, "the border alone: dark");
        assertTrue(VeinWeb.together(new float[]{20f, 1f, 0f, 20.2f, 1f, 0.1f}, 0, 1));
        assertTrue(VeinWeb.together(new float[]{20f, 0.7f, 0.7f, 20.2f, 1f, 0.2f}, 1, 0));
        assertFalse(VeinWeb.together(new float[]{20f, 1f, 0f, 20.2f, -1f, 0f}, 0, 1), "head-on");
        assertFalse(VeinWeb.together(new float[]{20f, 1f, 0f, 20.2f, 0f, 1f}, 0, 1), "across");
        assertFalse(VeinWeb.together(new float[]{5f, 0f, 0f, 5f, 0f, 0f}, 0, 1), "a shaft");
    }

    @Test
    void aTexelsLightLevelIsTheSameWithItsPairLookedUp() {
        for (int own = 0; own < 256; own++) {
            int texel = own << 12 | 5 << 4 | 3 | 0x7F << 20; // a texel's place and lag do not count
            for (double t = -0.05; t < 1.05; t += 0.0137) {
                for (double strength = 0.4; strength <= 1; strength += 0.07) {
                    assertEquals(VeinWeb.level(t, VeinWeb.n(texel), strength), VeinWeb.level(t, texel, strength));
                }
            }
        }
    }

    @Test
    void theWayAtATexelFollowsTheSlopeAcrossTheCell() {
        PathMap heart = PathMap.walk(WAY, -2, -1, -2, 30, 4, 2, -1, 1, 0); // a heart in the rock at the way's end
        VeinWeb.Face floor = new VeinWeb.Face(VeinWeb.key(10, 0, 0, 1), VeinWeb.texels(WAY, 10, 0, 0, 1, 1));
        floor.ways = VeinWeb.ways(WAY, List.of(heart), 10, 1, 0);
        assertEquals(heart.at(10.5, 1.5, 0.5), floor.ways[0], 1e-6);
        assertEquals(1, floor.ways[1], 1e-6); // farther along +x
        for (int t : floor.texels) {
            double expected = floor.ways[0] + (VeinWeb.v(t) + 0.5) / 16 - 0.5 + VeinWeb.lag(t); // v runs along x
            assertEquals(expected, VeinWeb.way(floor, 0, t), 1e-5);
        }
    }
}
