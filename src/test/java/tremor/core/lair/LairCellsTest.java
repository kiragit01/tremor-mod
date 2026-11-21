package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class LairCellsTest {
    @Test
    void theChunksOfTheWorldCarveEachCellOnceWallsBeforeAir() {
        for (long seed : new long[]{21, 7, 1234}) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            LairCells cells = new LairCells(shape);
            assertEquals(shape.air.size(), cells.cells.length - cells.walls);
            for (int i = 0; i < cells.walls; i++) {
                assertFalse(shape.air.containsKey(cells.cells[i]), "a wall is no air, seed " + seed);
            }
            // The mouth anywhere in its chunk: the chunks' boxes, in the lair's own grid, tile the plane.
            int mouthX = 1000 + (int) (seed % 16), mouthZ = -333;
            Set<Long> seen = new HashSet<>();
            int[] count = {0};
            // The piece's box round its seal (LairStructure.Piece): every chunk it touches carves its part.
            for (int cx = (mouthX + shape.min[0] - LairCells.SEAL) >> 4; cx <= (mouthX + shape.max[0] + LairCells.SEAL) >> 4; cx++) {
                for (int cz = (mouthZ + shape.min[2] - LairCells.SEAL) >> 4; cz <= (mouthZ + shape.max[2] + LairCells.SEAL) >> 4; cz++) {
                    int minX = (cx << 4) - mouthX, minZ = (cz << 4) - mouthZ;
                    boolean[] air = {false};
                    cells.in(minX, minZ, minX + 15, minZ + 15, i -> {
                        int[] c = LairShape.cell(cells.cells[i]);
                        assertTrue(c[0] >= minX && c[0] <= minX + 15 && c[2] >= minZ && c[2] <= minZ + 15);
                        assertTrue(seen.add(cells.cells[i]), "once");
                        assertFalse(air[0] && i < cells.walls, "walls before air within a chunk");
                        air[0] |= i >= cells.walls;
                        count[0]++;
                    });
                }
            }
            assertEquals(cells.cells.length, count[0], "every cell in some chunk, seed " + seed);
        }
    }
}
