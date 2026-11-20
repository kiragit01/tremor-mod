package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The drained lake's terraces and the last of its draining ({@link DrainedBed.tide}, {@link WastelandScene.Draining}). */
class DrainedBedTest {
    @Test
    void terracesStepUpFromTheOilToTheOldShore() {
        for (long seed = 1; seed <= 20; seed++) {
            double phase = PoolEdge.phase(seed);
            for (int a = 0; a < 72; a++) {
                double angle = a * Math.PI / 36;
                double inner = DrainedBed.outer(angle, phase), outer = PoolEdge.outer(angle, phase);
                int x = (int) (Math.cos(angle) * 40), z = (int) (Math.sin(angle) * 40);
                assertEquals(0, (int) DrainedBed.tide(inner - 1.5, angle, x, z, phase));
                assertEquals(3, (int) DrainedBed.tide(outer - 0.5, angle, x, z, phase));
                assertEquals(3, (int) DrainedBed.tide(outer + 6, angle, x, z, phase));
                boolean middle = false;
                for (double r = inner - 2; r < outer; r += 0.25) {
                    double t = DrainedBed.tide(r, angle, x, z, phase);
                    assertTrue(t >= 0 && t < 4, "tide " + t);
                    middle |= (int) t == 2;
                }
                assertTrue(middle, "a middle terrace at seed " + seed + " angle " + a);
            }
        }
    }

    @Test
    void theOilSinksFromUnderTheUpperTerraceToUnderItsBed() {
        int lake = 59; // the plain's top, 63, four blocks down
        double before = Double.MAX_VALUE;
        for (int t = 0; t <= DrainedBed.HOLD + DrainedBed.SINK_TICKS; t++) {
            double level = DrainedBed.level(t, lake);
            assertTrue(level <= before, "never rises");
            assertTrue(level < lake + 3, "under the upper terrace, where the player comes up");
            before = level;
        }
        assertTrue(DrainedBed.level(DrainedBed.HOLD, lake) > lake + 2.5, "over the middle terrace");
        assertTrue(before < lake + 1, "gone off the bed at the end");
    }
}
