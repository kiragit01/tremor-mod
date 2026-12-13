package tremor.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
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
        assertEquals(12 * (1 - GnawRules.SPREAD), GnawRules.blockSeconds(2, 1, false, 0), EPS);
        assertEquals(12 * (1 + GnawRules.SPREAD), GnawRules.blockSeconds(2, 1, false, 1), 1e-6);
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
    void itDigsDownToAPlayerItFoundNoWayToAsDeepAsItSeeksAcross() {
        assertEquals(GnawRules.HEIGHT, GnawRules.depth(false), EPS, "a way found: as far down as an Awakening reaches");
        assertEquals(GnawRules.SEEK, GnawRules.depth(true), EPS, "no way to their sound: 16 blocks down");
        assertTrue(GnawRules.depth(true) >= 6, "a level-1 one digs to a player six blocks under it");
    }

    @Test
    void aLoudMobIsAPreyOnceNoPlayerWasHeardForHalfAMinuteAndOnceAtItItGoesOnHoweverQuiet() {
        assertTrue(GnawRules.loudMob(0.1));
        assertFalse(GnawRules.loudMob(0.09), "a mob heard faintly is nothing it digs to");
        assertFalse(GnawRules.digsToMob(599, 0, false), "a player heard just under 30 s ago: not yet");
        assertTrue(GnawRules.digsToMob(600, 0, false));
        assertTrue(GnawRules.digsToMob(600, 200, false), "the mob loud 10 s ago");
        assertFalse(GnawRules.digsToMob(600, 201, false), "quiet since: they are not noisy now");
        assertTrue(GnawRules.digsToMob(600, 5000, true), "gnawing or going in for it, it goes on");
        assertFalse(GnawRules.digsToMob(0, 0, true), "a player heard: their sound first, even at the mob");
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
        assertTrue(GnawRules.eatable(false, 2, false, false, false, true)); // cobblestone
        assertTrue(GnawRules.eatable(false, 0, false, false, false, true)); // a block that breaks at once
        assertFalse(GnawRules.eatable(false, -1, false, false, false, true)); // bedrock, a barrier, an end portal frame
        assertFalse(GnawRules.eatable(false, 50, true, false, false, true)); // #tremor:protected: reinforced deepslate
        assertFalse(GnawRules.eatable(false, 2, false, true, false, true)); // the mod's own: a lair's node
        assertFalse(GnawRules.eatable(true, 0, false, false, false, true)); // air
    }

    @Test
    void aServerKeepsWhatHoldsThingsOutOfIt() {
        assertTrue(GnawRules.eatable(false, 2.5, false, false, true, true)); // a chest: into the belly
        assertFalse(GnawRules.eatable(false, 2.5, false, false, true, false)); // containers off: it stands as bedrock
        assertTrue(GnawRules.eatable(false, 2, false, false, false, false)); // the cobblestone round it is still eaten
    }

    @Test
    void itBitesSeveralBlocksAtOnceABigTremorMoreAFrenzyMost() {
        Random random = new Random(7);
        int[] min = {99, 99, 99}, max = {0, 0, 0};
        for (int i = 0; i < 1000; i++) {
            int[] n = {GnawRules.biteSize(1, false, random), GnawRules.biteSize(3, false, random),
                    GnawRules.biteSize(1, true, random)};
            for (int k = 0; k < 3; k++) {
                min[k] = Math.min(min[k], n[k]);
                max[k] = Math.max(max[k], n[k]);
            }
        }
        assertEquals(2, min[0]);
        assertEquals(3, max[0]);
        assertEquals(3, min[1]);
        assertEquals(5, max[1]);
        assertEquals(4, min[2]);
        assertEquals(7, max[2]);
        assertTrue(GnawRules.range(true) > GnawRules.range(false) && GnawRules.height(true) > GnawRules.height(false));
    }

    @Test
    void aBiteIsRaggedAroundTheFirstBlockPressingTowardThePreyNeverUnderItButInAFrenzy() {
        long first = VoxelPos.pack(2, 1, 0);
        Vec3 prey = new Vec3(0.5, 1.9, 0.5); // inside, toward -x
        int toward = 0, away = 0;
        for (int seed = 0; seed < 400; seed++) {
            List<Long> bite = GnawRules.bite(first, prey, 3, false, new Random(seed), v -> true);
            assertEquals(3, bite.size());
            assertEquals(first, bite.get(0));
            for (long v : bite.subList(1, 3)) {
                assertTrue(VoxelPos.y(v) >= 1, "one tremor never bites under the block in its way");
                assertTrue(Math.abs(VoxelPos.x(v) - 2) <= 1 && Math.abs(VoxelPos.z(v)) <= 1);
                toward += VoxelPos.x(v) < 2 ? 1 : 0;
                away += VoxelPos.x(v) > 2 ? 1 : 0;
            }
        }
        assertTrue(toward > 2 * away, "it presses toward the prey: " + toward + " toward, " + away + " away");
        boolean under = false;
        for (int seed = 0; seed < 200 && !under; seed++) {
            for (long v : GnawRules.bite(first, new Vec3(2.5, -3, 0.5), 7, true, new Random(seed), v -> true)) {
                under |= VoxelPos.y(v) < 1;
            }
        }
        assertTrue(under, "a frenzy bites under it too, toward a prey below");
        // Only what it may eat: nothing around but the first.
        assertEquals(List.of(first), GnawRules.bite(first, prey, 5, false, new Random(1), v -> false));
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

    /** Eaten from under, a player comes down only if what they stand on falls: sand, gravel (the owner). */
    @Test
    void eatingUnderAPlayerBringsThemDownOnlyThroughBlocksThatFall() {
        // The block under the feet at 10: eating it brings them down, whatever it is.
        assertTrue(GnawRules.bringsDown(10, 10, y -> false));
        // Sand from 4 up to the feet: eating at 3 (any block) or at 6 brings it all down.
        assertTrue(GnawRules.bringsDown(3, 10, y -> y >= 4));
        assertTrue(GnawRules.bringsDown(6, 10, y -> y >= 4));
        // One block of cobblestone over it holds the rest: the pillar would just hang there.
        assertFalse(GnawRules.bringsDown(3, 10, y -> y != 7));
        assertFalse(GnawRules.bringsDown(3, 10, y -> false));
        // Over the feet is nothing that holds them up.
        assertFalse(GnawRules.bringsDown(11, 10, y -> true));
    }
}
