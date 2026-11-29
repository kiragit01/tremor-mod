package tremor.client.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.DoubleUnaryOperator;

import org.junit.jupiter.api.Test;

class TrialToneTest {
    /** A law of nearness: between 0 and 1 everywhere, never rising as the thing goes away, never a step. */
    private static void fallsAway(String name, DoubleUnaryOperator law, double to, double mostAStep) {
        double before = law.applyAsDouble(0);
        for (double d = 0; d <= to; d += 0.25) {
            double now = law.applyAsDouble(d);
            assertTrue(now >= 0 && now <= 1, name + " at " + d + ": " + now);
            assertTrue(now <= before + 1e-12, name + " grows going away at " + d);
            assertTrue(before - now <= mostAStep, name + " jumps at " + d + ": " + before + " to " + now);
            before = now;
        }
    }

    @Test
    void theBodysPassingIsAlwaysAtItsLoudestOnceItSwelled() {
        for (double s = TrialTone.PASS_LOUD_FROM; s < 120; s += 0.05) {
            assertTrue(TrialTone.passLoud(s) >= 1, "no take at its loudest " + s + " s in");
        }
        assertEquals(0, TrialTone.passLoud(1), "the first swells in");
    }

    @Test
    void theWaveIsHeardByItsNearness() {
        assertEquals(0, TrialTone.waveFar(TrialTone.WAVE_HEARD));
        assertEquals(0, TrialTone.waveFar(400));
        assertEquals(1, TrialTone.waveFar(TrialTone.WAVE_FAR_FULL), 1e-12);
        assertEquals(TrialTone.WAVE_FAR_UNDER, TrialTone.waveFar(TrialTone.WAVE_FAR_UNDER_AT), 1e-12);
        assertEquals(TrialTone.WAVE_FAR_UNDER, TrialTone.waveFar(0), 1e-12);
        assertEquals(0, TrialTone.waveNear(TrialTone.WAVE_NEAR_FROM));
        assertEquals(1, TrialTone.waveNear(TrialTone.WAVE_NEAR_FULL), 1e-12);
        assertEquals(1, TrialTone.waveNear(0));
        fallsAway("the near sound", TrialTone::waveNear, 300, 0.01);
        fallsAway("the carpet", TrialTone::carpet, 100, 0.03);
        // The far sound comes in, then gives way to the near one: never a step either way.
        for (double a = 0; a < 300; a += 0.25) {
            assertTrue(Math.abs(TrialTone.waveFar(a) - TrialTone.waveFar(a + 0.25)) < 0.01, "the far sound jumps at " + a);
        }
        // Passed, it is heard going away as it was heard coming.
        assertEquals(TrialTone.waveNear(40), TrialTone.waveNear(-40));
        assertEquals(TrialTone.waveFar(150), TrialTone.waveFar(-150));
        // Nothing of it is heard where it is not: before it starts the distance is without end.
        assertEquals(0, TrialTone.waveFar(Double.POSITIVE_INFINITY));
        assertEquals(0, TrialTone.waveNear(Double.POSITIVE_INFINITY));
        assertEquals(0, TrialTone.carpet(Double.POSITIVE_INFINITY));
    }

    @Test
    void theCarpetLiesWhereItIsDrawn() {
        assertEquals(0, TrialTone.carpet(TrialTone.CARPET_FROM));
        assertEquals(1, TrialTone.carpet(TrialTone.CARPET_FULL), 1e-12);
    }

    @Test
    void theCalmGivesWayToTheWave() {
        assertEquals(1, TrialTone.calmUnder(0));
        assertEquals(TrialTone.CALM_UNDER, TrialTone.calmUnder(1), 1e-12);
        assertEquals(TrialTone.CALM_UNDER, TrialTone.calmUnder(7), 1e-12);
    }

    @Test
    void theLightIsHeardFromWhereTheWaveBegins() {
        assertEquals(1, TrialTone.light(0), 1e-12);
        assertEquals(1, TrialTone.light(TrialTone.LIGHT_NEAR), 1e-12);
        assertEquals(TrialTone.LIGHT_FAR_SHARE, TrialTone.light(TrialTone.LIGHT_FAR), 1e-12);
        assertEquals(TrialTone.LIGHT_FAR_SHARE, TrialTone.light(1000), 1e-12);
        fallsAway("the light", TrialTone::light, 400, 0.01);
    }

    @Test
    void theHuntIsHeardThroughTheWholeChase() {
        fallsAway("the hunt", TrialTone::hunt, 300, 0.02);
        // Heard from where it sets off, some seventy blocks behind, and whole from the twenty or so it keeps.
        assertTrue(TrialTone.hunt(70) > 0.6, "heard as it sets off: " + TrialTone.hunt(70));
        assertEquals(1, TrialTone.hunt(TrialTone.HUNT_FULL), 1e-12);
        assertEquals(1, TrialTone.hunt(5), 1e-12);
        assertEquals(0, TrialTone.hunt(TrialTone.HUNT_HEARD));
    }

    @Test
    void theCreaturesSwellAsTheyClose() {
        assertEquals(0, TrialTone.creature(TrialTone.CREATURE_HEARD));
        assertEquals(1, TrialTone.creature(TrialTone.CREATURE_FULL), 1e-12);
        fallsAway("the creature", TrialTone::creature, 200, 0.02);
        // At the distance it keeps behind a swimmer it is well under half; a few blocks off, all but whole.
        assertTrue(TrialTone.creature(36) < 0.5, "quiet where it keeps: " + TrialTone.creature(36));
        assertTrue(TrialTone.creature(14) > 0.9, "loud as it closes: " + TrialTone.creature(14));
        assertEquals(0, TrialTone.oil(TrialTone.OIL_HEARD));
        assertEquals(1, TrialTone.oil(TrialTone.OIL_FULL), 1e-12);
        fallsAway("the oil", TrialTone::oil, 100, 0.03);
        assertTrue(TrialTone.oil(11) < 0.75 && TrialTone.oil(11) > 0.4, "present where it keeps: " + TrialTone.oil(11));
        assertTrue(TrialTone.oil(20) < 0.2, "faint when it is well behind: " + TrialTone.oil(20));
        assertEquals(TrialTone.GULP_FAR, TrialTone.gulpTicks(0));
        assertEquals(TrialTone.GULP_NEAR, TrialTone.gulpTicks(1));
        assertTrue(TrialTone.gulpTicks(0.5) < TrialTone.GULP_FAR && TrialTone.gulpTicks(0.5) > TrialTone.GULP_NEAR);
    }

    @Test
    void aLairBreathesAndGrows() {
        // Whole anywhere on its black, gone a set way beyond it.
        assertEquals(TrialTone.lair(0, 20, 4, 0), TrialTone.lair(20, 20, 4, 0), 1e-12);
        assertEquals(0, TrialTone.lair(20 + TrialTone.LAIR_BEYOND, 20, 4, 0));
        fallsAway("a lair", d -> TrialTone.lair(d, 12, 4, 1), 100, 0.02);
        // Louder let out than drawn in, never silent between; louder and lower the further grown.
        assertTrue(TrialTone.lair(5, 20, 2, 1) > TrialTone.lair(5, 20, 2, -1));
        assertTrue(TrialTone.lair(5, 20, 2, -1) > 0.3);
        assertTrue(TrialTone.lair(5, 20, 4, 0) > TrialTone.lair(5, 20, 1, 0));
        assertTrue(TrialTone.lair(5, 20, 9, 1) <= 1);
        assertTrue(TrialTone.lairPitch(4, 0) < TrialTone.lairPitch(1, 0));
        assertTrue(TrialTone.lairPitch(4, -1) >= 0.5 && TrialTone.lairPitch(1, 1) <= 2);
    }

    @Test
    void aLairInTheWorldIsHeardSlightlyOverItsReach() {
        // Whole inside it, gone as far out as the game's music is off by it, never a step between.
        assertEquals(TrialTone.WORLD_LAIR_SHARE * TrialTone.lair(0, 0, 0, 0), TrialTone.worldLair(0, 0, 0), 1e-12);
        assertEquals(0, TrialTone.worldLair(TrialTone.WORLD_LAIR_REACH, 0, 0));
        fallsAway("a lair in the world", d -> TrialTone.worldLair(d, 4, 1), 40, 0.02);
        // Quieter than the home lair; heard asleep, louder in its raid, never silent drawn in.
        assertTrue(TrialTone.worldLair(0, 4, 1) < TrialTone.lair(0, 0, 4, 1));
        assertTrue(TrialTone.worldLair(3, 2, 0) > TrialTone.worldLair(3, 0, 0));
        assertTrue(TrialTone.worldLair(3, 0, -1) > 0.05);
    }

    @Test
    void theBodyTellsOfTheAir() {
        assertEquals(TrialTone.HEART_SLOW, TrialTone.heartTicks(TrialTone.HEART_FROM));
        assertEquals(TrialTone.HEART_FAST, TrialTone.heartTicks(0));
        assertTrue(TrialTone.heart(0) > TrialTone.heart(TrialTone.HEART_FROM));
        assertEquals(1, TrialTone.heart(0), 1e-12);
    }

    @Test
    void theInkIsHeardByHowMuchOfItGoes() {
        assertEquals(0, TrialTone.ink(0));
        assertEquals(1, TrialTone.ink(TrialTone.INK_FULL));
        assertEquals(1, TrialTone.ink(500));
    }
}
