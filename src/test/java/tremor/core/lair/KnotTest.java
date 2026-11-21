package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class KnotTest {
    @Test
    void knotsLieOnFloorsWallsAndRoofsOpenToTheLairWithAPlaceToComeDown() {
        int[] kinds = new int[3];
        for (long seed = 1; seed <= 12; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            for (int i = 0; i < shape.sleepers.size(); i++) {
                Knot k = Knot.of(shape, seed, i);
                kinds[k.kind]++;
                assertTrue(!shape.air(k.x, k.y, k.z), "on rock");
                assertTrue(shape.air(k.x + Knot.DX[k.side], k.y + Knot.DY[k.side], k.z + Knot.DZ[k.side]), "open to the lair");
                assertEquals(k.kind == Knot.FLOOR ? 1 : k.kind == Knot.ROOF ? 0 : k.side, k.side);
                assertTrue(k.kind != Knot.WALL || k.side >= 2, "a wall's face looks sideways");
                // Its middle lies on its face.
                assertTrue(k.mx >= k.x && k.mx <= k.x + 1 && k.my >= k.y && k.my <= k.y + 1 && k.mz >= k.z && k.mz <= k.z + 1);
                // A small one comes down on a floor: air there, rock under it, under the knot or in front of it.
                int lx = (int) Math.floor(k.lx), ly = (int) Math.round(k.ly), lz = (int) Math.floor(k.lz);
                assertTrue(shape.air(lx, ly, lz) && !shape.air(lx, ly - 1, lz), "lands on a floor");
                assertTrue(k.drop() >= 0 && k.drop() <= Knot.ROOF_REACH + 1);
                double[] at = k.start();
                assertTrue(shape.air((int) Math.floor(at[0]), (int) Math.floor(at[1] + (k.kind == Knot.FLOOR ? 0.01 : 0)),
                        (int) Math.floor(at[2])), "a small one comes out into the air");
                assertTrue(k.covers(k.x, k.y, k.z) && !k.covers(k.x + 3 * Knot.DX[k.side] + 2, k.y + 3, k.z + 2));
                // The same lair, the same knot.
                Knot again = Knot.of(new LairShape(seed, 5, 5, 2, 3), seed, i);
                assertEquals(k.mx, again.mx);
                assertEquals(k.side, again.side);
            }
        }
        assertTrue(kinds[Knot.FLOOR] > 0 && kinds[Knot.WALL] > 10 && kinds[Knot.ROOF] > 5,
                "anywhere the web runs: " + java.util.Arrays.toString(kinds));
    }
}
