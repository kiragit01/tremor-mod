package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;

class AvalancheTest {
    @Test
    void theShakeComesOnlyWhenTheFrontReallyClosesIn() {
        assertEquals(0, Avalanche.shake(Avalanche.SHAKE_FROM));
        assertEquals(0, Avalanche.shake(Closing.NEAR + 1)); // a runner holding their lead feels nothing
        assertTrue(Avalanche.shake(Closing.NEAR) < 0.15, "a surge's nearest: a faint tremble");
        assertTrue(Avalanche.shake(3) > 0.5, "a slip: plainly");
        assertEquals(1, Avalanche.shake(Avalanche.SHAKE_FULL));
        assertEquals(1, Avalanche.shake(0));
        for (double d = 0; d < 20; d += 0.25) {
            assertTrue(Avalanche.shake(d + 0.25) <= Avalanche.shake(d), "nearer, never weaker: " + d);
        }
    }

    @Test
    void theNodeTakenThePlaceShuddersOnceAndCalms() {
        assertEquals(0, Avalanche.quake(0));
        assertTrue(Avalanche.quake(0.5) > 0.7 * Avalanche.QUAKE, "at once");
        assertEquals(0, Avalanche.quake(Avalanche.QUAKE_SECONDS), 1e-9);
        assertEquals(0, Avalanche.quake(10), 1e-9);
        for (double t = 0.5; t < 4; t += 0.05) {
            assertTrue(Avalanche.quake(t + 0.05) <= Avalanche.quake(t) + 1e-9, "dying away evenly: " + t);
        }
    }

    @Test
    void theRumbleIsLouderTheNearerAndHeardOnlyWithinItsReach() {
        assertEquals(1, Avalanche.loudness(0));
        assertEquals(0, Avalanche.loudness(Avalanche.HEARD_FROM));
        assertEquals(0, Avalanche.loudness(100));
        double atSprint = Avalanche.loudness(13);
        assertTrue(atSprint > 0.4 && atSprint < 0.6, "the front at a sprint's distance is plainly heard: " + atSprint);
        for (double d = 0; d < 40; d += 0.5) {
            assertTrue(Avalanche.loudness(d + 0.5) <= Avalanche.loudness(d));
        }
    }

    @Test
    void itSwellsInAndDiesAwayEvenlyNeverAtOnce() {
        double tick = 0.05, shown = 0;
        int ticks = 0;
        while (shown < 1) {
            double next = Avalanche.ease(shown, 1, tick);
            assertTrue(next - shown <= tick / Avalanche.EASE_IN + 1e-9, "no jump in");
            shown = next;
            ticks++;
        }
        assertTrue(Math.abs(ticks - Avalanche.EASE_IN / tick) <= 1, "in over EASE_IN: " + ticks);
        ticks = 0;
        while (shown > 0) {
            double next = Avalanche.ease(shown, 0, tick);
            assertTrue(shown - next <= tick / Avalanche.EASE_OUT + 1e-9, "no cut out");
            shown = next;
            ticks++;
        }
        assertTrue(Math.abs(ticks - Avalanche.EASE_OUT / tick) <= 1, "out over EASE_OUT: " + ticks);
        assertEquals(0.5, Avalanche.ease(0.4, 0.5, 1)); // never past its aim
        assertEquals(0.5, Avalanche.ease(0.9, 0.5, 10));
        // Taken through smooth, it starts and ends flat.
        assertTrue(Avalanche.smooth(0.05) < 0.01 && Avalanche.smooth(0.95) > 0.99);
    }

    @Test
    void dustFallsBetweenTheFrontAndTheRunnerThickestAtTheFront() {
        Random random = new Random(7);
        int near = 0, n = 10_000;
        for (int i = 0; i < n; i++) {
            double p = Avalanche.dust(40, 52, random.nextDouble());
            assertTrue(p >= 40 && p <= 52);
            near += p < 44 ? 1 : 0;
        }
        assertTrue(near > n / 2, "more than half in the third nearest the front: " + near);
        assertEquals(40, Avalanche.dust(40, 38, 0.7)); // the runner not ahead of it: at the front
    }

    @Test
    void theLayersComeAtUnevenGapsAndLowPitches() {
        for (Avalanche.Layer layer : Avalanche.Layer.values()) {
            assertEquals(layer.least, layer.gap(0));
            assertTrue(layer.gap(0.999) > layer.least + layer.more / 2, "uneven: " + layer);
            assertTrue(layer.pitch(0) >= 0.5F && layer.pitch(1) < 1, "low, and no lower than the game plays: " + layer);
            assertTrue(layer.volume > 0 && layer.volume <= 1);
        }
    }
}
