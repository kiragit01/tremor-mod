package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NestSnakeTest {
    @Test
    void itStrikesAsHardAsATickBitesAndHalfAgainAtFullAnger() {
        assertEquals(3, NestSnake.damage(2, 0), 1e-6, "normal, calm: as a tick's bite");
        assertEquals(RaidRules.bite(2), NestSnake.damage(2, 0), 1e-6);
        assertEquals(4.5, NestSnake.damage(2, 1), 1e-6, "full anger: half again");
        assertEquals(RaidRules.bite(1), NestSnake.damage(1, 0), 1e-6, "calm difficulty");
        assertEquals(RaidRules.bite(3), NestSnake.damage(3, 0), 1e-6, "hard");
        assertEquals(0, NestSnake.damage(0, 1), 1e-6, "peaceful");
    }

    @Test
    void aStrokeAtItsLitHeadInItsTellParriesItThenItCannotDodgeForTwoSeconds() {
        long at = 1000;
        assertTrue(NestSnake.parries(at, at), "its tell begins");
        assertTrue(NestSnake.parries(at, at + NestSnake.TELL - 1), "its tell's end");
        assertTrue(NestSnake.parries(at, at + NestSnake.TELL + 1), "told a moment late");
        assertFalse(NestSnake.parries(at, at + NestSnake.TELL + NestSnake.LUNGE), "lunged: too late");
        assertFalse(NestSnake.parries(Long.MIN_VALUE, at), "not striking");
        assertFalse(NestSnake.steady(at, at + 39), "reeling: no dodge");
        assertTrue(NestSnake.steady(at, at + 40), "2 s on");
        assertTrue(NestSnake.steady(Long.MIN_VALUE, at));
    }

    @Test
    void aCutSnakeGrowsBackFromItsRootInTwentySeconds() {
        long cut = 5000;
        assertEquals(0, NestSnake.grown(cut, cut + NestSnake.REGROW_FROM), 1e-9, "its pieces falling first");
        assertTrue(NestSnake.grown(cut, cut + 200) > 0.3 && NestSnake.grown(cut, cut + 200) < 0.7, "halfway");
        assertEquals(1, NestSnake.grown(cut, cut + 400), 1e-9, "whole in 20 s");
        assertEquals(0, NestSnake.grown(Long.MIN_VALUE, cut), 1e-9);
    }

    @Test
    void itCannotDodgeWhileItRearsOrLungesOnlyBetweenStrikes() {
        long at = 1000;
        assertFalse(NestSnake.striking(Long.MIN_VALUE, at), "no strike");
        assertTrue(NestSnake.striking(at, at + NestSnake.TELL - 1), "rearing: the tell");
        assertTrue(NestSnake.striking(at, at + NestSnake.TELL + NestSnake.LUNGE - 1), "lunging");
        assertFalse(NestSnake.striking(at, at + NestSnake.TELL + NestSnake.LUNGE), "drawing back");
        assertFalse(NestSnake.idle(at, at + NestSnake.TELL + 2));
        assertTrue(NestSnake.idle(at, at + NestSnake.TELL + NestSnake.LUNGE + NestSnake.RECOIL));
        assertTrue(NestSnake.TELL >= 10, "a tell long enough to see and step away or raise a shield: " + NestSnake.TELL);
    }

    @Test
    void itsSnakesStandApartRoundTheCupEachNestItsOwn() {
        for (long seed : new long[]{1, 77, 12345}) {
            for (int i = 0; i < NestSnake.SNAKES; i++) {
                for (int j = i + 1; j < NestSnake.SNAKES; j++) {
                    double d = Math.abs(Math.IEEEremainder(NestSnake.bearing(seed, i) - NestSnake.bearing(seed, j), 2 * Math.PI));
                    assertTrue(d > Math.toRadians(60), "apart: " + Math.toDegrees(d));
                }
            }
        }
        assertTrue(Math.abs(NestSnake.bearing(1, 0) - NestSnake.bearing(2, 0)) > 1e-3, "each nest its own");
    }
}
