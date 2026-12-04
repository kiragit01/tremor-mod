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
    void itsWoundsAreTheGamesCracksDeeperTheLessLifeItHas() {
        assertEquals(-1, NestHeart.cracks(40, 40), "whole");
        assertEquals(0, NestHeart.cracks(39, 40));
        assertEquals(5, NestHeart.cracks(18, 40));
        assertEquals(9, NestHeart.cracks(1, 40));
        assertEquals(9, NestHeart.cracks(0, 40));
    }
}
