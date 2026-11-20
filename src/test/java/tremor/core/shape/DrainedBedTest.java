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
            assertTrue(level < lake + DrainedBed.LEVELS[2] / 8.0, "under the upper terrace, where the player comes up");
            before = level;
        }
        assertTrue(DrainedBed.level(DrainedBed.HOLD, lake) > lake + 2.5, "over the middle terrace");
        assertTrue(before < lake + 1, "gone off the bed at the end");
    }

    @Test
    void theBedRisesSoftlyFromTheOilToTheOldShore() {
        assertEquals(DrainedBed.LEVELS[0], DrainedBed.height(1), 1e-9);
        assertEquals(DrainedBed.LEVELS[3], DrainedBed.height(3.999), 0.01);
        double before = 0;
        for (double t = 1; t < 4; t += 0.01) {
            double h = DrainedBed.height(t);
            assertTrue(h >= before, "never falls toward the shore");
            before = h;
        }
        // A ring of a bed between a fixed oil (6) and a fixed old shore (40), its cells set anyhow: after relax no
        // neighbour stands more than STEP over another, the oil's edge aside.
        int size = 41;
        int[] h = new int[size * size];
        boolean[] fixed = new boolean[h.length];
        java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < h.length; i++) {
            double r = Math.hypot(i % size - 20, i / size - 20);
            fixed[i] = r < 6 || r > 18;
            h[i] = r < 6 ? 6 : r > 18 ? 40 : 8 + random.nextInt(20);
        }
        DrainedBed.relax(h, fixed, size, DrainedBed.STEP);
        for (int i = 0; i < h.length; i++) {
            for (int j : new int[]{i + 1, i + size}) {
                if (j < h.length && (j != i + 1 || i % size < size - 1) && !fixed[i] && !fixed[j]) {
                    assertTrue(Math.abs(h[i] - h[j]) <= DrainedBed.STEP, "a step at " + i);
                }
            }
            if (!fixed[i]) {
                for (int j : new int[]{i - 1, i + 1, i - size, i + size}) {
                    assertTrue(h[j] - h[i] <= DrainedBed.STEP, "no shore over a cell by more than a step");
                }
            }
        }
    }
}
