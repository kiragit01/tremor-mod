package tremor.core.clot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NineWavesTest {
    private static final NineWaves.Scene SCENE = new NineWaves.Scene(100, 64, -40, 150, 12, 77, 0, false);

    /** The highest ground of the field at {@code t}, the viewer far off. */
    private static double highest(double t) {
        NineWaves waves = new NineWaves(SCENE, t, 1000, 1000);
        double most = 0;
        for (int x = 36; x < 164; x++) {
            for (int z = -104; z < 24; z++) {
                most = Math.max(most, waves.at(x + 0.5, 64.5, z + 0.5));
            }
        }
        return most;
    }

    @Test
    void stillBeforeTheFirstBeatAndAfterTheLast() {
        assertEquals(0, highest(NineWaves.beat(0) - 0.05), 1e-6);
        assertEquals(0, highest(NineWaves.STILL), 0.02);
    }

    @Test
    void theNinthIsAWall() {
        assertTrue(highest(NineWaves.beat(0) + 0.6) < 4);
        double wall = highest(NineWaves.NINTH + 1);
        assertTrue(wall > 7 && wall < new NineWaves(SCENE, 9, 0, 0).maxHeight() + 1e-6, "" + wall);
    }

    /** What the renderer looks at ({@link NineWaves#mayRaise}) is all that rises, or patches of the wave would be missing. */
    @Test
    void nothingRisesUnseen() {
        for (double t = 1.4; t < NineWaves.STILL; t += 0.13) {
            NineWaves waves = new NineWaves(SCENE, t, 80, -40);
            for (int cx = 32; cx < 176; cx += 8) {
                for (int cz = -112; cz < 32; cz += 8) {
                    if (waves.mayRaise(cx + 0.5, cz + 0.5, cx + 7.5, cz + 7.5)) {
                        continue;
                    }
                    for (int i = 0; i < 64; i++) {
                        double h = waves.at(cx + i % 8 + 0.5, 64, cz + i / 8 + 0.5);
                        assertTrue(h < 0.05, "at " + t + " s: " + h);
                    }
                }
            }
        }
    }

    /** The wave parts round whoever looks: it never stands in their eyes. */
    @Test
    void partsRoundTheViewer() {
        for (double t = 0; t < NineWaves.STILL; t += 0.05) {
            NineWaves waves = new NineWaves(SCENE, t, 78.5, -39.5);
            assertTrue(waves.at(78.5, 64, -39.5) <= 0.25);
            assertTrue(waves.at(80.5, 64, -39.5) <= 0.25);
        }
    }

    @Test
    void theSunOnlyGoesDown() {
        double last = 0;
        for (double t = 0; t < 14; t += 0.02) {
            double now = NineWaves.pulled(t);
            assertTrue(now >= last - 1e-9);
            last = now;
        }
        assertEquals(9, last, 1e-6);
    }

    /** The sky is lit all over before the land is; the light is drawn away after the creature, which is in it to the last. */
    @Test
    void theLightComesAtOnceAndGoesAfterTheCreature() {
        assertEquals(0, NineWaves.lit(NineWaves.FLASH - 0.13), 1e-9);
        assertTrue(NineWaves.lit(NineWaves.FLASH) > 115);
        assertEquals(1, NineWaves.bright(NineWaves.FLASH + 0.1), 1e-9);
        for (double s = Visit.DROPS; s < Visit.GONE; s += 0.02) {
            double wide = Math.toDegrees(Math.asin(Math.min(1, 12 / Visit.rings(s))));
            assertTrue(NineWaves.lit(NineWaves.FLASH + s) > wide + 25, "out of the light at " + s);
        }
        assertEquals(0, NineWaves.lit(NineWaves.FAILS + NineWaves.LIGHT_GOES), 1e-9);
    }
}
