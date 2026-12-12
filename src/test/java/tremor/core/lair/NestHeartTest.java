package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NestHeartTest {
    @Test
    void itsClientsReckonItsHealingFromTheLastWordUpToItsWholeLifeNow() {
        assertEquals(0.5, NestHeart.share(20, 0.1, 0, 40), 1e-9);
        assertEquals(0.75, NestHeart.share(20, 0.1, 100, 40), 1e-9, "healed 10 since");
        assertEquals(1, NestHeart.share(20, 0.1, 1000, 40), 1e-9, "no more than whole");
        assertEquals(1, NestHeart.share(48, 0, 50, 45), 1e-9, "its whole life shrunk under it as its anger fell");
        assertEquals(0.5, NestHeart.share(20, 0.1, -5, 40), 1e-9, "told ahead of the client's own time: as told");
        // Its anger falling from the full after a fight (MainNest.CALMS a tick), healing from a quarter: a word now and
        // then keeps its clients within a quarter of a percent of the server's own (MainNests.HEART_DRIFT).
        double life = 10, lifeTold = life, healsTold = NestHeart.heals(1);
        long toldAt = 0;
        int told = 1;
        for (long t = 1; t < 700; t++) {
            double anger = Math.max(0, 1 - MainNest.CALMS * t), most = NestHeart.most(anger), heals = NestHeart.heals(anger);
            life = Math.min(most, life + heals);
            if (Math.abs(NestHeart.share(lifeTold, healsTold, t - toldAt, most) - life / most) > 0.0025) {
                lifeTold = life;
                healsTold = heals;
                toldAt = t;
                told++;
            }
        }
        assertTrue(told < 30, "told " + told + " times in 700 ticks, not 700");
    }

    @Test
    void itsHeartLiesLowInTheShutCupAndComesUpSmoothlyAsTheCupOpens() {
        assertEquals(TulipShape.HEART_UP, TulipShape.heartUp(0), 1e-9, "shut: at the bottom, the stealth kill's");
        assertEquals(TulipShape.HEART_OPEN_UP, TulipShape.heartUp(1), 1e-9, "a cup: as high as before the cup");
        assertEquals(TulipShape.HEART_UP, TulipShape.heartUp(-0.5), 1e-9);
        assertEquals(TulipShape.HEART_OPEN_UP, TulipShape.heartUp(1.5), 1e-9);
        for (double k = 0; k < 1; k += 0.01) { // no jump anywhere on the way
            double step = TulipShape.heartUp(k + 0.01) - TulipShape.heartUp(k);
            assertTrue(step > 0 && step < 0.01, "at " + k);
        }
    }

    @Test
    void aStrikeTakesTheWeaponsAttackAsFarAsTheSwingHasComeBackHalfAgainCritical() {
        assertEquals(1, NestHeart.damage(1, 1, false), 1e-9, "a bare hand");
        assertEquals(6, NestHeart.damage(6, 1, false), 1e-9, "an iron sword, the swing back");
        assertEquals(9, NestHeart.damage(6, 1, true), 1e-9, "critical");
        assertEquals(1.2, NestHeart.damage(6, 0, false), 1e-9, "struck again at once: a fifth");
        assertEquals(6 * (0.2 + 0.8 * 0.25), NestHeart.damage(6, 0.5, false), 1e-9);
        assertEquals(7, Math.ceil(NestHeart.LIFE / NestHeart.damage(6, 1, false)), 1e-9, "an iron sword: 7 full strikes calm");
        assertEquals(5, Math.ceil(NestHeart.LIFE / NestHeart.damage(6, 1, true)), 1e-9, "5 critical");
    }

    @Test
    void angryItHasALittleMoreLifeAndHealsALittleFasterShutFullInAboutAMinute() {
        assertEquals(40, NestHeart.most(0), 1e-9);
        assertEquals(50, NestHeart.most(1), 1e-9);
        assertEquals(1200, NestHeart.most(0) / NestHeart.heals(0), 1e-6, "a minute calm");
        double angry = NestHeart.most(1) / NestHeart.heals(1);
        assertTrue(angry < 1200 && angry > 850, "a little faster angry: " + angry);
    }

    @Test
    void killedItGrowsBackAGameDayLaterFillingOutOverTheLastMinute() {
        long died = 100_000;
        assertEquals(24000, NestHeart.REGROWS, "a game day");
        assertEquals(0, NestHeart.back(died, died + 60), 1e-9, "fallen");
        assertEquals(0, NestHeart.back(died, died + NestHeart.REGROWS - NestHeart.REGROW_OVER), 1e-9, "still dead a minute before");
        double half = NestHeart.back(died, died + NestHeart.REGROWS - NestHeart.REGROW_OVER / 2);
        assertTrue(half > 0.4 && half < 0.6, "filling out over the last minute: " + half);
        assertEquals(1, NestHeart.back(died, died + NestHeart.REGROWS), 1e-9, "whole again");
        assertTrue(1 - NestHeart.back(died, died + NestHeart.REGROWS - 20) < 0.01, "nothing pops: eased in at its end");
        assertTrue(NestHeart.back(died, died + NestHeart.REGROWS - NestHeart.REGROW_OVER + 20) < 0.01, "and at its start");
    }

    @Test
    void aStrokeDownItsMouthOnACalmOutBreathWithSomethingInHandKillsItAtOnce() {
        assertTrue(NestHeart.kills(0.5, 0, true, false), "the out-breath's first moment");
        assertTrue(NestHeart.kills(0.99, 0, true, false), "its last");
        assertTrue(!NestHeart.kills(0.49, 0, true, false), "the in-breath: its mouth shut");
        assertTrue(!NestHeart.kills(0.0, 0, true, false), "the in-breath's first moment");
        assertTrue(!NestHeart.kills(0.75, NestHeart.NARROW, true, false), "angered so far its mouth stays shut");
        assertTrue(!NestHeart.kills(0.75, 0, false, false), "a bare hand: no");
        assertTrue(!NestHeart.kills(0.75, 0, true, true), "holding someone: no");
    }

    @Test
    void angeredItsMouthOpensLessOneHeardStepCostsABreathOrTwoAWalkInTheWaitTillItIsCalm() {
        assertEquals(1, NestHeart.calm(0), 1e-9, "calm: wide");
        assertEquals(0, NestHeart.calm(NestHeart.NARROW), 1e-9, "shut from there up");
        assertEquals(0, NestHeart.calm(1), 1e-9);
        assertTrue(NestHeart.calm(0.03) > 0.4 && NestHeart.calm(0.03) < 0.6, "smoothly between");
        // Wide enough to see down (four fifths of it) only once its anger has fallen so far.
        double wide = 0.2 * NestHeart.NARROW * 1.45;
        assertTrue(NestHeart.calm(wide) >= 0.79, "four fifths open at " + wide);
        // One heard sneaking step (0.04): its anger holds 5 s, then falls: wide again some 6 s on, a breath or two.
        int step = untilWide(0.04, wide);
        assertTrue(step > 1.0 * NestBreath.BREATH && step < 2.0 * NestBreath.BREATH, "a breath or two: " + step);
        // A walk in, four steps heard twice as loud (0.32): some 15 s.
        int walk = untilWide(0.32, wide);
        assertTrue(walk > 250 && walk < 350, "till it is calm: " + walk);
    }

    /** Ticks from being angered to {@code anger} till its anger is down to {@code wide}. */
    private static int untilWide(double anger, double wide) {
        for (int t = 0; t < 2000; t++) {
            if (MainNest.anger(anger, 0, t) <= wide) {
                return t;
            }
        }
        return -1;
    }

    @Test
    void itsWoundsAreTheGamesCracksDeeperTheLessLifeItHas() {
        assertEquals(-1, NestHeart.cracks(40, 40), "whole");
        assertEquals(0, NestHeart.cracks(39, 40));
        assertEquals(5, NestHeart.cracks(18, 40));
        assertEquals(9, NestHeart.cracks(1, 40));
        assertEquals(9, NestHeart.cracks(0, 40));
    }
}
