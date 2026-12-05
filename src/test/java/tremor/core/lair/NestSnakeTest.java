package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NestSnakeTest {
    @Test
    void itStrikesAlittleLessThanATickBitesAndHalfAgainAtFullAnger() {
        assertEquals(2, NestSnake.damage(2, 0), 1e-6, "normal, calm: a heart");
        assertEquals(3, NestSnake.damage(2, 1), 1e-6, "full anger: half again");
        assertTrue(NestSnake.damage(2, 0) < RaidRules.bite(2), "less than a tick's bite");
        assertEquals(0, NestSnake.damage(0, 1), 1e-6, "peaceful");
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
