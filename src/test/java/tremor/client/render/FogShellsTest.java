package tremor.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FogShellsTest {
    /** Laid over one another, the shells up to each radius cover as much as the game's fog there; the last covers all. */
    private static void check(float start, float end) {
        float[] shells = FogShells.shells(start, end);
        assertTrue(shells.length >= 2);
        double left = 1;
        for (int i = 0; i < shells.length; i += 2) {
            assertTrue(shells[i] >= 0.15F, "no shell inside the hand's depth or the near plane");
            assertTrue(shells[i + 1] > 0 && shells[i + 1] <= 1);
            left *= 1 - shells[i + 1];
            assertEquals(FogShells.fog(shells[i], start, end), 1 - left, 1e-5);
        }
        assertEquals(end, shells[shells.length - 2], 1e-5);
        assertEquals(0, left, 1e-6);
    }

    @Test
    void depthWater() {
        check(2, 40);
    }

    @Test
    void depthWaterUnderAPackOnlyTowardItsEdge() {
        // PackFog's haze in the Depth (visibility 48): nothing over the near water, all of it before the edge.
        float clear = PackFog.WATER_CLEAR * 48, full = PackFog.WATER_FULL * 48;
        check(clear, full);
        assertTrue(FogShells.shells(clear, full)[0] > clear);
    }

    @Test
    void oilStartsBehindTheEyes() {
        // The oil's fog is already a third thick at the eyes: the first shell covers that much at once.
        float[] shells = FogShells.shells(-0.5F, 1.0F);
        assertEquals(FogShells.fog(0.15, -0.5, 1.0), shells[1], 1e-5);
        check(-0.5F, 1.0F);
    }

    @Test
    void stepsAreSmall() {
        float[] shells = FogShells.shells(2, 40);
        for (int i = 2; i < shells.length; i += 2) {
            double step = FogShells.fog(shells[i], 2, 40) - FogShells.fog(shells[i - 2], 2, 40);
            assertTrue(step < 0.03, "a step of the fog's rise between two shells: " + step);
        }
    }
}
