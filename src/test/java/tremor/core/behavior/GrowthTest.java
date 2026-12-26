package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.random.RandomGenerator;

import org.junit.jupiter.api.Test;
import tremor.core.math.Vec3;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.core.shape.BumpShape;

class GrowthTest {
    private static final long DAY = Growth.DAY_TICKS;

    @Test
    void theLevelGoesByThePlayedDays() {
        assertEquals(0, Growth.level(0, false));
        assertEquals(0, Growth.level(4 * DAY - 1, false));
        assertEquals(1, Growth.level(4 * DAY, false), "day 4: 1 h 20 min of play");
        assertEquals(1, Growth.level(10 * DAY - 1, false));
        assertEquals(2, Growth.level(10 * DAY, false));
        assertEquals(3, Growth.level(20 * DAY, false));
        assertEquals(4, Growth.level(35 * DAY, false));
        assertEquals(4, Growth.level(1000 * DAY, false), "4 is the top");
    }

    @Test
    void onTheCalmDifficultyItStopsAtTwo() {
        assertEquals(1, Growth.level(4 * DAY, true));
        assertEquals(2, Growth.level(35 * DAY, true));
        assertEquals(2, Growth.capped(4, true));
        assertEquals(4, Growth.capped(9, false));
        assertEquals(0, Growth.capped(-1, false));
    }

    @Test
    void aGrownOneIsSometimesBornBigNeverHuge() {
        for (int level = 0; level <= Growth.MAX; level++) {
            int[] born = new int[Mass.HUGE + 1];
            for (double roll = 0.0005; roll < 1; roll += 0.001) {
                for (double size : new double[]{0, 0.25, 0.5, 0.75, 0.999999}) {
                    born[Growth.bornMass(level, roll, size)]++;
                }
            }
            int all = 0, big = 0;
            for (int mass = 0; mass < born.length; mass++) {
                all += born[mass];
                big += mass > 1 ? born[mass] : 0;
            }
            assertEquals(Growth.BORN_BIG[level], (double) big / all, 0.002, "level " + level);
            assertEquals(0, born[0] + born[Mass.HUGE], "never huge");
            for (int mass = 2; mass <= Growth.BORN_MOST[level]; mass++) {
                assertTrue(born[mass] > 0, "level " + level + " mass " + mass);
            }
        }
        assertEquals(1, Growth.bornMass(0, 0, 0.99), "a newcomer meets the creature as it always was");
    }

    @Test
    void levelZeroIsTheCreatureAsItAlwaysWas() {
        BehaviorParams p = BehaviorParams.defaults();
        assertSame(p, Growth.behavior(p, 0));
        assertEquals(35, Growth.seekSeconds(35, 0));
        assertEquals(45, Growth.callAfter(45, 0), 1e-9);
        assertEquals(0.35, Growth.ambushChance(0.35, 0), 1e-9);
        assertEquals(90, Growth.ambushPause(90, 0));
        assertEquals(3, Growth.listeners(3, 0));
        assertEquals(3, Growth.reach(3, 1, 0), 1e-9);
        assertEquals(1, Growth.decoyWeight(0, 2));
    }

    @Test
    void theDefaultsGrowAsTheTableSays() {
        BehaviorParams p = BehaviorParams.defaults();
        double[] quiet = {20, 30, 30, 40, 40}, radius = {8, 10, 10, 10, 10}, search = {20, 30, 30, 30, 30};
        double[] ear = {0.35, 0.35, 0.30, 0.30, 0.25};
        int[] seek = {35, 35, 35, 45, 45}, pause = {90, 90, 75, 75, 60}, listeners = {3, 3, 4, 4, 5};
        double[] call = {45, 45, 40, 35, 35}, ambush = {0.35, 0.35, 0.40, 0.40, 0.45}, reach = {3, 3.75, 4.25, 4.75, 5};
        for (int l = 0; l <= Growth.MAX; l++) {
            BehaviorParams g = Growth.behavior(p, l);
            assertEquals(quiet[l], g.quietAfterSeconds(), 1e-9);
            assertEquals(radius[l], g.huntSearchRadius(), 1e-9);
            assertEquals(search[l], g.huntSearchSeconds(), 1e-9);
            assertEquals(ear[l], g.dormantReactLoudness(), 1e-9);
            assertEquals(p.seekSearchRadius(), g.seekSearchRadius(), "the quiet getaway's search stays");
            assertEquals(p.decayPerSecond(), g.decayPerSecond());
            assertEquals(seek[l], Growth.seekSeconds(35, l));
            assertEquals(call[l], Growth.callAfter(45, l), 1e-9);
            assertEquals(ambush[l], Growth.ambushChance(0.35, l), 1e-9);
            assertEquals(pause[l], Growth.ambushPause(90, l));
            assertEquals(listeners[l], Growth.listeners(3, l));
            assertEquals(reach[l], Growth.reach(3, 1, l), 1e-9);
        }
    }

    @Test
    void aHandTunedConfigGrowsByTheSameRatio() {
        assertEquals(10, Growth.reach(6, 1, 4), 1e-9, "6 * 5/3");
        assertEquals(1, Growth.ambushChance(0.9, 4), "a chance stays a chance");
        assertEquals(0, Growth.listeners(0, 4), "no listeners stays none");
        assertEquals(8, Growth.listeners(8, 4), "never past the config's top");
        assertEquals(8, Growth.listeners(7, 4));
    }

    @Test
    void theCrawlersAndItsOtherSkillsGrowByTheTable() {
        double[] ear = {24, 27.6, 31.2, 36, 42}, hit = {6, 6, 7, 8, 9};
        int[] first = {1, 1, 2, 2, 3}, most = {5, 5, 6, 6, 7}, smash = {1, 1, 1, 2, 2};
        int[] crown = {80, 72, 64, 56, 48};
        long[] gnaw = {40, 36, 32, 26, 20};
        for (int l = 0; l <= Growth.MAX; l++) {
            assertEquals(ear[l], Growth.crawlerRange(24, l), 1e-9);
            assertEquals(hit[l], Growth.crawlerDamage(6, l), 1e-9);
            assertEquals(first[l], Growth.crawlerDrop(l, 0), "the first drop at level " + l);
            assertEquals(Math.min(most[l], first[l] + 2), Growth.crawlerDrop(l, 2), "one more each time");
            assertEquals(most[l], Growth.crawlerDrop(l, 20), "at most");
            assertEquals(smash[l], Growth.crawlerSmash(l));
            assertEquals(crown[l], Growth.crownTicks(80, l));
            assertEquals(gnaw[l], Growth.gnawTicks(40, l));
        }
        assertEquals(42, Growth.crawlerRangeMost(24), 1e-9);
        assertEquals(1.75, Growth.buildSpeed(4), 1e-9);
        assertEquals(1, Growth.buildSpeed(0), 1e-9);
        for (int a = 0; a < 8; a++) {
            assertEquals(Math.min(5, a + 1), Growth.crawlerDrop(0, a), "level 0 drops as today");
        }
    }

    @Test
    void itDivesTwoBlocksAtFirstTheConfigsFourAtLevelThreeAndATunedOneByTheSameShare() {
        int[] dive = {2, 2, 3, 4, 5}, tuned = {4, 4, 6, 8, 10};
        for (int l = 0; l <= Growth.MAX; l++) {
            assertEquals(dive[l], Growth.diveDepth(4, l, 31), "the default config at level " + l);
            assertEquals(tuned[l], Growth.diveDepth(8, l, 31), "a config of 8 at level " + l);
            assertEquals(0, Growth.diveDepth(0, l, 31), "no dives configured: none grown either");
        }
        assertEquals(20, Growth.diveDepth(16, 4, 31), "the config's most, grown");
        assertEquals(15, Growth.diveDepth(16, 4, 15), "never past what its graph holds");
        assertEquals(2, Growth.diveDepth(4, -3, 31));
        assertEquals(5, Growth.diveDepth(4, 9, 31));
    }

    @Test
    void itSwallowsFromLevelThreeAndAWalkerGetsOutASneakerDoesNot() {
        double[] radius = {0, 0, 0, 8, 12};
        for (int l = 0; l <= Growth.MAX; l++) {
            assertEquals(radius[l], Growth.swallowRadius(l), 1e-9);
            assertEquals(l >= 3, Growth.swallows(l, true, 1), "after a player, at level " + l);
        }
        assertTrue(!Growth.swallows(3, false, 2) && Growth.swallows(3, false, 3), "else after the third mob");
        assertEquals(2400, Growth.swallowCooldownTicks(4));
        assertEquals(12000, Growth.swallowWindowTicks(3));
        // A tremor forgets the mobs it took past the top level's window as it takes them (TremorMind.ate): no level
        // may count further back, or a swallow there would miss mobs already forgotten.
        for (int l = 0; l <= Growth.MAX; l++) {
            assertTrue(Growth.swallowWindowTicks(l) <= Growth.swallowWindowTicks(Growth.MAX), "window at level " + l);
        }
        for (int l = 3; l <= Growth.MAX; l++) {
            double mud = Growth.swallowRadius(l) + 0.5; // the quicksand reaches half a block past the radius
            double walker = Growth.swallowSeconds(l) - mud / 4.3, sneaker = Growth.swallowSeconds(l) - mud / 1.3;
            assertTrue(walker > 1, "a walker from the middle has a second to spare at level " + l + ": " + walker);
            assertTrue(sneaker < 0, "a sneaker from the middle does not get out at level " + l);
        }
    }

    @Test
    void itsCircleStaysOpenWhileSomebodyIsPulledAndTwoSecondsAfterNobodyIs() {
        for (int l = 3; l <= Growth.MAX; l++) {
            assertTrue(Growth.swallowOpen(l, -1, 100_000), "somebody in it: open, however long");
            assertTrue(Growth.swallowOpen(l, 1000, 1000), "nobody in it from now: open for a moment");
            assertTrue(Growth.swallowOpen(l, 1000, 1039), "39 ticks on: open");
            assertTrue(!Growth.swallowOpen(l, 1000, 1040), "2 s with nobody in it: it closes at level " + l);
        }
        for (int l = 3; l <= Growth.MAX; l++) {
            assertTrue(Growth.SWALLOW_EMPTY[l] < Growth.SWALLOW_SECONDS[l],
                    "empty, it closes sooner than one taken in it may walk out, at level " + l);
        }
    }

    @Test
    void mobsAreHeardAsEverTheCalmEarOpensForAll() {
        double[] mob = {1, 1, 1, 1, 1}; // undone: she swallows the mobs round her instead
        BehaviorParams p = BehaviorParams.defaults();
        for (int l = 0; l <= Growth.MAX; l++) {
            assertEquals(mob[l], Growth.mobEar(l), 1e-9);
        }
        // A calm one goes for a sound heard at least this loud: how much louder than today it must be made.
        double calm0 = p.dormantReactLoudness(), calm4 = Growth.behavior(p, 4).dormantReactLoudness();
        assertEquals(0.71, calm4 / Growth.mobEar(4) / calm0, 0.01, "a mob as a player: the calm ear only");
        assertEquals(0.71, calm4 / calm0, 0.01, "a player: some 1.4 times easier");
    }

    @Test
    void grownTheZoneClosesSoonerButNeverUnderASecond() {
        int[] normal = {140, 126, 112, 84, 56}; // 7, 6.3, 5.6, 4.2, 2.8 s
        int[] calm = {238, 214, 190, 143, 95}; // 11.9, 10.7, 9.5, 7.15, 4.75 s: by the real level, not held at 2
        for (int l = 0; l <= Growth.MAX; l++) {
            assertEquals(normal[l], Growth.buildupTicks(140, l));
            assertEquals(calm[l], Growth.buildupTicks(238, l));
        }
        assertEquals(39, Growth.buildupTicks(98, 4), "Hard: 4.9 s * 0.4 = 1.95 s");
        assertEquals(31, Growth.buildupTicks(77, 4), "Nightmare: 3.85 s * 0.4 = 1.55 s");
        assertEquals(20, Growth.buildupTicks(25, 4), "never under a second");
        assertEquals(10, Growth.buildupTicks(10, 4), "a shorter one set by hand stays as it is");
    }

    @Test
    void grownAResonanceArrowDrawsItLess() {
        double[] draw = {1.0, 0.85, 0.7, 0.55, 0.4};
        for (int l = 0; l <= Growth.MAX; l++) {
            assertEquals(draw[l], Growth.resonanceDraw(l), 1e-9);
        }
    }

    @Test
    void aRingingPlayerIsHeardAsLoudAsEverAndSendsItToTheTop() {
        for (int l = 0; l <= Growth.MAX; l++) {
            assertTrue(Growth.ringingLoud(l) >= 1, "never quieter than today");
            assertTrue(Growth.ringingPeak(l));
            assertTrue(Growth.ringingMobPeak(l), "a ringing mob too");
        }
    }

    @Test
    void itHuntsAndSeeksFasterButHuntsNeverPastNineTenthsOfItsPeak() {
        double[] hunt = {4.8, 5.4, 6.0, 6.5, 7.0}, peak = {7.5, 7.7, 7.9, 8.2, 8.5};
        for (int l = 0; l <= Growth.MAX; l++) {
            assertEquals(hunt[l], 4.8 * Growth.speed(Stage.HUNTING, l, 1.6, 2.5), 1e-9, "the default stages");
            assertEquals(peak[l], 7.5 * Growth.speed(Stage.AWAKENING, l, 1.6, 2.5), 1e-9);
            assertEquals(1, Growth.speed(Stage.ALERT, l, 1.6, 2.5));
        }
        // A hunting stage tuned by hand near the peak: held at 0.9 of the peak, never slower than today.
        assertEquals(0.9 * 2.5 * 8.5 / 7.5 / 2.2, Growth.speed(Stage.HUNTING, 4, 2.2, 2.5), 1e-9);
        assertEquals(1, Growth.speed(Stage.HUNTING, 4, 2.6, 2.5), 1e-9);
    }

    @Test
    void aMergedOneReachesNoFartherThanTwiceTheCatchDistance() {
        double two = Mass.lengthScale(2), nine = Mass.lengthScale(9);
        assertEquals(3 * two * 1.25, Growth.reach(3, two, 1), 1e-9);
        assertEquals(6, Growth.reach(3, two, 4), 1e-9, "3.78 * 5/3 = 6.3, held at 6");
        assertEquals(3 * nine, Growth.reach(3, nine, 4), 1e-9, "one of nine (6.24) keeps its own");
    }

    @Test
    void aSecondThrownThingWeighsHalfAThirdAQuarterFromLevelTwo() {
        for (int l = 0; l < 2; l++) {
            assertEquals(1, Growth.decoyWeight(l, 1));
            assertEquals(1, Growth.decoyWeight(l, 2));
        }
        for (int l = 2; l <= Growth.MAX; l++) {
            assertEquals(1, Growth.decoyWeight(l, 0), "the first fools it");
            assertEquals(0.5, Growth.decoyWeight(l, 1));
            assertEquals(0.25, Growth.decoyWeight(l, 2));
        }
        assertTrue(Growth.decoy("item_land") && Growth.decoy("projectile_land"));
        assertTrue(!Growth.decoy("step") && !Growth.decoy("hit_ground"));
    }

    @Test
    void theHillIsDrawnOutAsThePreyComesWithinTwiceItsReach() {
        assertEquals(1, Growth.stretch(3, 3, 1), "level 0: never");
        assertEquals(1, Growth.stretch(5, 3, 10));
        assertEquals(1, Growth.stretch(5, 3, 12));
        assertEquals(5 / 3.0, Growth.stretch(5, 3, 5), 1e-9, "whole at the reach");
        assertEquals(5 / 3.0, Growth.stretch(5, 3, 2), 1e-9);
        double half = Growth.stretch(5, 3, 7.5);
        assertTrue(half > 1 && half < 5 / 3.0);
        assertEquals(1 + 1 / 3.0, half, 1e-9, "eased: halfway at halfway");
        double s = 1;
        for (int tick = 0; tick < 5; tick++) {
            double next = Growth.ease(s, 5 / 3.0, 0.05);
            assertTrue(next - s <= 0.1 + 1e-12, "no jump");
            s = next;
        }
        assertEquals(1.5, s, 1e-9);
        assertEquals(5 / 3.0, Growth.ease(1.6, 5 / 3.0, 0.05), 1e-9);
        assertEquals(1.5, Growth.ease(5 / 3.0, 1, 1 / 12.0), 1e-9, "back as gently");
    }

    @Test
    void aMobsSoundDrawsItOffAPlayersAsEverAtFirstAndTwoAndAHalfTimesHarderAtTheTop() {
        assertEquals(1, Growth.mobPick(0), 1e-12, "level 0: as now");
        assertEquals(1 / 1.25, Growth.mobPick(1), 1e-12);
        assertEquals(0.4, Growth.mobPick(4), 1e-12);
        for (int level = 1; level <= Growth.MAX; level++) {
            assertTrue(Growth.mobPick(level) < Growth.mobPick(level - 1), "the player first the more as it grows");
        }
        assertEquals(0.4, Growth.mobPick(9), 1e-12);
        assertEquals(1, Growth.mobPick(-1), 1e-12);
    }

    @Test
    void grownItStaysOnAPlayersSoundAMobsWouldDrawItOffAndAloneWithMobsGoesForThemAsLoudAsEver() {
        BrainWorld world = new BrainWorld() {
            @Override
            public Vec3 wanderTarget(Vec3 from, double minDistanceToPlayer, RandomGenerator random) {
                return null;
            }

            @Override
            public Vec3 searchTarget(Vec3 center, double radius, RandomGenerator random) {
                return null;
            }
        };
        Vec3 at = new Vec3(0, 64, 0), player = new Vec3(0, 64, 20), mob = new Vec3(20, 64, 0);
        for (int level : new int[] {0, 4}) {
            Brain brain = new Brain(BehaviorParams.defaults(), 1);
            brain.hear(player, 1, 10); // a player's steps, angering it by 10
            brain.tick(0.05, Stage.HUNTING, at, true, world);
            for (int tick = 0; tick < 40; tick++) {
                brain.tick(0.05, Stage.HUNTING, at, false, world);
            }
            // 2 s on that weighs some 7; a mob's angering it by 8, weighed as its level says (TremorMind#heard).
            brain.hear(mob, 2, 8 * Growth.mobPick(level));
            brain.tick(0.05, Stage.HUNTING, at, false, world);
            assertEquals(level == 0 ? mob : player, brain.lastHeard(), "level " + level);
        }
        Brain alone = new Brain(BehaviorParams.defaults(), 1);
        alone.hear(mob, 2, 8 * Growth.mobPick(4));
        alone.tick(0.05, Stage.HUNTING, at, true, world);
        assertEquals(mob, alone.lastHeard(), "nobody else heard: at the top too it goes for the mob");
        assertEquals(2, alone.lastHeardLoudness(), 1e-12, "heard as loud as ever");
    }

    @Test
    void drawnOutItsEdgeLiesAtTheReachWhereLevelZerosLiesAtThree() {
        BumpParams hill = BumpParams.defaults().withAmplitude(2.8);
        BumpFrame frame = new BumpFrame(Vec3.ZERO, Vec3.UNIT_Y, Vec3.UNIT_X);
        double k = 5 / 3.0;
        // The prey off to its side: the side toward it drawn out, the other untouched, the field's grain the same.
        BumpParams reaching = hill.withReach(new Vec3(0, 0.3, k - 1)); // what lies along the normal does not count
        double atThree = BumpShape.height(hill, frame, 0, 0, 3);
        assertEquals(atThree, BumpShape.height(reaching, frame, 0, 0, 5), 1e-9);
        assertEquals(BumpShape.height(hill, frame, 0, 0, -3), BumpShape.height(reaching, frame, 0, 0, -3), 1e-12);
        assertEquals(BumpShape.height(hill, frame, 1, 0, 0), BumpShape.height(reaching, frame, 1, 0, 0), 1e-12);
        assertTrue(BumpShape.height(reaching, frame, 0, 0, 4) > BumpShape.height(hill, frame, 0, 0, 4));
        assertTrue(reaching.influenceRadius() >= 3 * hill.sigmaBack() * k, "its widest part is looked for as far");
        assertEquals(reaching.reach(), reaching.withAmplitude(1).reach(), "kept as it is drawn lower");
        assertEquals(null, hill.withReach(Vec3.ZERO).reach(), "none is none");
    }
}
