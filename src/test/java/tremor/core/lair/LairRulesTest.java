package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LairRulesTest {
    @Test
    void theStainGrowsEvenlyFromThePoolToItsGreatest() {
        assertEquals(LairRules.POOL_RADIUS, LairRules.radius(0, 4, 22), 1e-9);
        assertEquals(22, LairRules.radius(4, 4, 22), 1e-9);
        assertEquals(22, LairRules.radius(9, 4, 22), 1e-9, "never past the greatest");
        for (int s = 1; s <= 4; s++) {
            assertEquals((22 - LairRules.POOL_RADIUS) / 4, LairRules.radius(s, 4, 22) - LairRules.radius(s - 1, 4, 22), 1e-9);
        }
        assertEquals(LairRules.POOL_RADIUS, LairRules.radius(3, 4, 1), 1e-9, "a greatest under the pool's keeps the pool");
        assertEquals(22, LairRules.radius(1, 1, 22), 1e-9, "one stage: all of it");
    }

    @Test
    void theRadiusRunsEvenlyBetweenItsTwoMoments() {
        assertEquals(4, LairRules.radiusAt(4, 100, 10, 200, 50), 1e-9);
        assertEquals(7, LairRules.radiusAt(4, 100, 10, 200, 150), 1e-9);
        assertEquals(10, LairRules.radiusAt(4, 100, 10, 200, 999), 1e-9);
        assertEquals(0, LairRules.radiusAt(10, 100, 0, 100, 100), 1e-9, "gone at once");
        assertEquals(5, LairRules.radiusAt(10, 0, 0, 40, 20), 1e-9, "drawing back");
    }

    @Test
    void theCraterAndTheTremorsComeFromTheSecondStage() {
        assertEquals(0, LairRules.craterRadius(0, 4, 9));
        assertEquals(0, LairRules.craterRadius(1, 4, 9), "the first stage only spreads");
        assertEquals(3, LairRules.craterRadius(2, 4, 9));
        assertEquals(6, LairRules.craterRadius(3, 4, 9));
        assertEquals(9, LairRules.craterRadius(4, 4, 9));
        assertEquals(0, LairRules.craterDepth(1, 4, 8));
        assertEquals(3, LairRules.craterDepth(2, 4, 8));
        assertEquals(5, LairRules.craterDepth(3, 4, 8));
        assertEquals(8, LairRules.craterDepth(4, 4, 8));
        assertEquals(2, LairRules.craterDepth(2, 4, 2), "never deeper than its greatest");
        assertEquals(9, LairRules.craterRadius(1, 1, 9), "one stage: the whole crater at once");
        assertEquals(0, LairRules.tremors(1, 4, 3));
        assertEquals(1, LairRules.tremors(2, 4, 3));
        assertEquals(2, LairRules.tremors(3, 4, 3));
        assertEquals(3, LairRules.tremors(4, 4, 3));
        assertEquals(0, LairRules.tremors(4, 4, 0));
        assertFalse(LairRules.big(3, 4));
        assertTrue(LairRules.big(4, 4));
        assertEquals(0, LairRules.mounds(1, 4, 3), 1e-9, "no heaps before there is a crater");
        assertEquals(3, LairRules.mounds(4, 4, 3), 1e-9);
        assertTrue(LairRules.mounds(2, 4, 3) > 1 && LairRules.mounds(2, 4, 3) < LairRules.mounds(3, 4, 3));
        assertEquals(0, LairRules.mounds(4, 4, 0), 1e-9);
    }

    @Test
    void aDeathPastTheLimit() {
        assertEquals(LairRules.Fate.LAIR, LairRules.death(true, 2, 3, LairRules.Past.NO_NEW));
        assertEquals(LairRules.Fate.GONE, LairRules.death(true, 3, 3, LairRules.Past.NO_NEW));
        assertEquals(LairRules.Fate.LAIR_FOR_OLDEST, LairRules.death(true, 3, 3, LairRules.Past.REPLACE_OLDEST));
        assertEquals(LairRules.Fate.GONE, LairRules.death(false, 0, 3, LairRules.Past.REPLACE_OLDEST));
        assertEquals(LairRules.Fate.GONE, LairRules.death(true, 0, 0, LairRules.Past.REPLACE_OLDEST));
        // The default since 2026-12-11: a hundred at once, the 101st death leaves none.
        assertEquals(LairRules.Fate.LAIR, LairRules.death(true, 99, 100, LairRules.Past.NO_NEW));
        assertEquals(LairRules.Fate.GONE, LairRules.death(true, 100, 100, LairRules.Past.NO_NEW));
    }

    @Test
    void aRunIsOverOnceItsPlayerIsOutOfTheTrial() {
        assertFalse(LairRules.over(true, false, 10), "the screen is still going black");
        assertFalse(LairRules.over(true, true, 5000));
        assertTrue(LairRules.over(true, false, LairRules.TAKING_TICKS));
        assertTrue(LairRules.over(false, false, 5000), "logged out");
        assertTrue(LairRules.over(false, true, 5000));
    }

    @Test
    void aPlaceIsAtALairAllOverItsStain() {
        double full = LairRules.radius(4, 4, 28);
        assertTrue(LairRules.at(20, full), "a win coming home 20 blocks out on a full-grown lair's stain is its");
        assertTrue(LairRules.at(full, full));
        assertFalse(LairRules.at(full + 0.5, full), "off its stain");
        assertTrue(LairRules.at(LairRules.POOL_RADIUS, 0), "a pool still spreading reaches its own reach");
        assertFalse(LairRules.at(LairRules.POOL_RADIUS + 0.5, 0));
    }

    @Test
    void oneTakenOnALivingLairsGroundGrownIsTakenThroughIt() {
        double grown = LairRules.radius(4, 4, 28);
        assertTrue(LairRules.onGround(grown + LairRules.GROUND_MORE, grown), "out to its grown stain's spatters");
        assertFalse(LairRules.onGround(grown + LairRules.GROUND_MORE + 0.5, grown), "a pool of their own past them");
        assertTrue(LairRules.onGround(30, grown), "a pool's ground is the lair it grows into, not its stain now");
        assertTrue(LairRules.onGround(LairRules.POOL_RADIUS + LairRules.GROUND_MORE, 2), "a stain set smaller than a pool's");
    }

    @Test
    void aPoolIsAllBlackAndALairsBlackIsItsHeart() {
        assertEquals(2, LairRules.black(2), 1e-9, "a pool spreading is black to its edge");
        assertEquals(LairRules.POOL_RADIUS, LairRules.black(LairRules.POOL_RADIUS), 1e-9);
        assertEquals(LairRules.POOL_RADIUS, LairRules.soaked(LairRules.POOL_RADIUS), 1e-9);
        for (double r = LairRules.POOL_RADIUS + 0.5; r <= 40; r += 0.5) {
            assertTrue(LairRules.black(r) < LairRules.soaked(r) && LairRules.soaked(r) < r, "three zones at " + r);
            assertTrue(LairRules.black(r) >= LairRules.black(r - 0.5) && LairRules.soaked(r) >= LairRules.soaked(r - 0.5));
        }
        assertTrue(LairRules.black(22) < 8, "the black of a full-grown lair keeps to its middle");
    }

    @Test
    void theRestOfTheNumbers() {
        assertTrue(LairRules.recedeTicks(LairRules.POOL_RADIUS) >= 60);
        assertTrue(LairRules.recedeTicks(22) > LairRules.recedeTicks(8));
        assertTrue(LairRules.core(9) > LairRules.core(0));
        assertTrue(LairRules.cleansed(10, 10, 0, 0, 20, 5, 100));
        assertFalse(LairRules.cleansed(10, 10, 0, 0, 20, 100, 100), "its time is over");
        assertFalse(LairRules.cleansed(30, 10, 0, 0, 20, 5, 100));
    }

    @Test
    void theDeepColumnsAreDeepEnoughToSinkThatFar() {
        assertEquals(0, LairRules.columnDeep(0, 3), "the shore stays a bed");
        assertEquals(2, LairRules.columnDeep(2, 2));
        assertEquals(3, LairRules.columnDeep(3, 2), "the middle a block deeper");
        assertEquals(3, LairRules.columnDeep(2, 3));
        assertEquals(4, LairRules.columnDeep(3, 3));
        assertEquals(3, LairRules.columnDeep(2, 2.5), "two and a half wants three");
        assertEquals(2, LairRules.columnDeep(2, 1), "never shallower than it was");
    }

    @Test
    void oneIsTakenOnceSunkThatFarUnderTheSurface() {
        // The topmost oil block at 63: its surface at 64.
        assertTrue(LairRules.sunk(63, 62.0, 2), "feet on the bottom of a two-deep column");
        assertFalse(LairRules.sunk(63, 62.3, 2), "still sinking");
        assertFalse(LairRules.sunk(63, 63.0, 2), "wading at the top");
        assertTrue(LairRules.sunk(63, 61.0, 3));
        assertFalse(LairRules.sunk(63, 62.0, 3));
    }

    @Test
    void anOpenSideIsCrustedAndAKeptBlockBesideIsGivenWayTo() {
        assertEquals(LairRules.Side.CLOSED, LairRules.side(true, false));
        assertEquals(LairRules.Side.CLOSED, LairRules.side(true, true), "a whole kept block closes it as it is");
        assertEquals(LairRules.Side.CRUST, LairRules.side(false, false), "a cave, a hole");
        assertEquals(LairRules.Side.GIVE_WAY, LairRules.side(false, true), "a chest beside or under the oil");
    }

    @Test
    void thePoolAnswersWhatIsDoneToIt() {
        assertEquals(LairRules.Answer.NONE, LairRules.answer(true, false, false, false, false));
        assertEquals(LairRules.Answer.WELL, LairRules.answer(false, false, true, false, false), "scooped or emptied");
        assertEquals(LairRules.Answer.SWALLOW, LairRules.answer(false, false, false, true, false),
                "a block put in, a barrel holding things or bedrock alike: into the belly, or gone with no item form");
        assertEquals(LairRules.Answer.SWALLOW, LairRules.answer(false, false, false, false, false),
                "a chest, a bed or a sign set on its surface");
        assertEquals(LairRules.Answer.NONE, LairRules.answer(false, false, false, true, true),
                "a block a piston is pushing in is left until it has come to rest");
        assertEquals(LairRules.Answer.NONE, LairRules.answer(false, true, false, true, false),
                "a crust's place closed by a whole block all the same");
        assertEquals(LairRules.Answer.WELL, LairRules.answer(false, true, true, false, false), "a crust blown away");
        assertEquals(LairRules.Answer.SWALLOW, LairRules.answer(false, true, false, false, false),
                "a slab or a chest where the crust was does not close it");
        assertEquals(LairRules.Side.GIVE_WAY, LairRules.side(false, true),
                "a chest that stood beside or under it before it came is none of its places: left alone");
    }

    @Test
    void theGroundHeavesUpRoundANewLairUnlessHeapsAreOff() {
        assertEquals(3.5, LairRules.heave(5), 1e-9);
        assertEquals(2.5, LairRules.heave(1), 1e-9, "never lower than two and a half: over tall grass");
        assertEquals(0, LairRules.heave(0), 1e-9, "heaps off: none");
        assertTrue(LairMounds.height(7, LairRules.HEAVE_RADIUS, LairRules.heave(5), 0, 0) == 0, "never on the oil");
    }
}
