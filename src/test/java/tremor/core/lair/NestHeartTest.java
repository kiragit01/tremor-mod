package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NestHeartTest {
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
    void aQuietStrokeThroughTheAjarTulipTakesThreeTimesAsMuchThenItsStrandsHurryBack() {
        double quiet = NestHeart.damage(6, 1, false) * NestHeart.QUIET;
        assertEquals(18, quiet, 1e-9, "an iron sword, sneaking and unnoticed");
        assertEquals(4, Math.ceil((NestHeart.LIFE - quiet) / NestHeart.damage(6, 1, false)), 1e-9, "then 4 full strokes");
        assertTrue(NestHeart.ajarUp() > NestHeart.UP_SHUT && NestHeart.ajarUp() < NestHeart.UP, "risen into the gap");
        assertEquals(50, 10 / MainNest.HURRY, 1e-9, "a strand 10 blocks out hurries back in 2.5 s");
        assertEquals(400, 10 / MainNest.BACK_SPEED, 1e-9, "calm, it draws back in 20 s");
        assertTrue(NestHeart.GAP < Math.PI / 2, "the gap is the parted petals' side only");
    }

    @Test
    void aSneakingStrokeWithSomethingInHandOnTheOutBreathKillsItAtOnceAnyOtherDoesWhatItDid() {
        assertTrue(NestHeart.kills(0.5, true, true, false), "the out-breath's first moment");
        assertTrue(NestHeart.kills(0.99, true, true, false), "its last");
        assertTrue(!NestHeart.kills(0.49, true, true, false), "the in-breath: no");
        assertTrue(!NestHeart.kills(0.0, true, true, false), "the in-breath's first moment: no");
        assertTrue(!NestHeart.kills(0.75, false, true, false), "not sneaking: no");
        assertTrue(!NestHeart.kills(0.75, true, false, false), "a bare hand: no (the lead's default)");
        assertTrue(!NestHeart.kills(0.75, true, true, true), "holding someone, or flared open by a horn or a bell: no");
    }

    @Test
    void aHornOrABellStunsItNoOftenerThanOnceInTenSecondsWithTheArrowAndTheFlinch() {
        assertTrue(NestHeart.stuns(Long.MIN_VALUE, 1000), "never stunned");
        assertTrue(!NestHeart.stuns(1000, 1000 + NestHeart.FLARE), "flared open still: no");
        assertTrue(!NestHeart.stuns(1000, 1000 + NestHeart.STUN_AGAIN - 1), "within 10 s of the last: no");
        assertTrue(NestHeart.stuns(1000, 1000 + NestHeart.STUN_AGAIN), "10 s on");
        assertEquals(60, NestHeart.FLARE, "flared open 3 s");
        assertTrue(NestHeart.FLARE < NestHeart.STUN_AGAIN, "never held open: 3 s of every 10 at most");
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
