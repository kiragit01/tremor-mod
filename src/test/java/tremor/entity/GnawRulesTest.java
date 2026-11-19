package tremor.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;
import tremor.core.testing.ArrayVoxelGrid;

class GnawRulesTest {
    private static final double EPS = 1e-9;

    @Test
    void aSingleTremorTakesSecondsOverEachBlockOfCobblestoneAHeavierOneLessAFrenzyLittle() {
        double single = GnawRules.blockSeconds(2, 1, false, 0.5); // cobblestone, no spread
        assertEquals(12, single, EPS);
        assertEquals(12 * 0.75, GnawRules.blockSeconds(2, 1, false, 0), EPS);
        assertEquals(12 * 1.25, GnawRules.blockSeconds(2, 1, false, 1), 1e-6);
        double merged = GnawRules.blockSeconds(2, 3, false, 0.5);
        double heavy = GnawRules.blockSeconds(2, 9, false, 0.5);
        double frenzy = GnawRules.blockSeconds(2, 1, true, 0.5);
        assertTrue(merged < single / 2 && merged > single / 3, "mass 3: " + merged);
        assertTrue(heavy < merged / 2, "mass 9: " + heavy);
        assertEquals(single / 3, frenzy, EPS);
        assertEquals(GnawRules.blockSeconds(2, 1, false, 0.5), GnawRules.blockSeconds(2, 0.4, false, 0.5), EPS,
                "a hill still growing eats as one of mass 1");
    }

    @Test
    void harderBlocksHoldLongerButNoneForEver() {
        double dirt = GnawRules.blockSeconds(0.5, 1, false, 0.5);
        double stone = GnawRules.blockSeconds(1.5, 1, false, 0.5);
        double obsidian = GnawRules.blockSeconds(50, 1, false, 0.5);
        assertTrue(dirt < stone && stone < obsidian);
        assertEquals(GnawRules.MAX_SECONDS, obsidian, EPS);
        assertEquals(GnawRules.BASE_SECONDS, GnawRules.blockSeconds(0, 1, false, 0.5), EPS);
    }

    @Test
    void itEatsWhatAPlayerCanBreakAndNothingElse() {
        assertTrue(GnawRules.eatable(false, 2, false, false)); // cobblestone
        assertTrue(GnawRules.eatable(false, 0, false, false)); // a block that breaks at once
        assertFalse(GnawRules.eatable(false, -1, false, false)); // bedrock, a barrier, an end portal frame
        assertFalse(GnawRules.eatable(false, 50, true, false)); // #tremor:protected: reinforced deepslate
        assertFalse(GnawRules.eatable(false, 2, false, true)); // the mod's own: a lair's node
        assertFalse(GnawRules.eatable(true, 0, false, false)); // air
    }

    @Test
    void aBigTremorTakesMoreAroundEachBlockAndAFrenzyMostAndDiagonally() {
        Random random = new Random(7);
        int single = 0, merged = 0, frenzy = 0, maxSingle = 0, maxMerged = 0, maxFrenzy = 0;
        for (int i = 0; i < 10_000; i++) {
            int s = GnawRules.extras(1, false, random), m = GnawRules.extras(3, false, random),
                    f = GnawRules.extras(1, true, random);
            single += s;
            merged += m;
            frenzy += f;
            maxSingle = Math.max(maxSingle, s);
            maxMerged = Math.max(maxMerged, m);
            maxFrenzy = Math.max(maxFrenzy, f);
        }
        assertEquals(GnawRules.EXTRA, maxSingle);
        assertEquals(GnawRules.HEAVY_EXTRA, maxMerged);
        assertEquals(GnawRules.FRENZY_EXTRA, maxFrenzy);
        assertEquals(0.35, single / 10_000.0, 0.02);
        assertTrue(single < merged && merged < frenzy);
        for (int[] d : GnawRules.around(false)) {
            assertTrue(d[1] >= 0 && Math.abs(d[0]) + Math.abs(d[1]) + Math.abs(d[2]) == 1,
                    "one tremor: over and beside, never under the floor it crawls in on");
        }
        assertEquals(26, GnawRules.around(true).length);
        assertTrue(GnawRules.range(true) > GnawRules.range(false) && GnawRules.height(true) > GnawRules.height(false));
    }

    @Test
    void theFirstBlockBetweenTheBumpAndAPlayerWalledInIsTheWallAtTheirFeet() {
        // Ground up to y 0; a cobblestone box, walls x -2..2 and z -2..2, y 1..3, roof y 4; the player inside at x 0.
        ArrayVoxelGrid g = ArrayVoxelGrid.flatFloor(0);
        g.fill(-2, 1, -2, 2, 4, 2, true).fill(-1, 1, -1, 1, 3, 1, false);
        Vec3 bump = Vec3.voxelCenter(3, 0, 0); // the ground just outside the east wall
        Vec3 from = bump.add(0, 0.75, 0);
        Vec3 body = new Vec3(0.5, 1.9, 0.5);
        long skip = VoxelPos.containing(bump);
        assertEquals(VoxelPos.pack(2, 1, 0), GnawRules.firstSolid(g, from, body, skip));
        g.set(2, 1, 0, false); // eaten: through
        assertEquals(GnawRules.NONE, GnawRules.firstSolid(g, from, body, skip));
        // A player below the bump: its own ground is never what it eats first.
        Vec3 low = Vec3.voxelCenter(3, 3, 0);
        g.fill(3, 1, 0, 3, 3, 0, true);
        long under = GnawRules.firstSolid(g, low.add(0, 0.75, 0), new Vec3(3.5, -1, 0.5), VoxelPos.containing(low));
        assertEquals(VoxelPos.pack(3, 2, 0), under);
    }
}
