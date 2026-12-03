package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;

class NestStrandTest {
    /**
     * A floor at y 100, a step a block up from x 6 on, and a wall two high across x = 3 from z -3 to 3 (too high to
     * step up): the nest at 0 100 0, a sound beyond the wall up on the step.
     */
    private static final PathMap.Cells YARD = (x, y, z) -> y >= 100 && !(x >= 6 && y == 100)
            && !(x == 3 && y <= 101 && Math.abs(z) <= 3);
    private static final int[] NEST = {0, 100, 0}, SOUND = {9, 101, 1};

    @Test
    void itCreepsRoundTheWallUpTheStepToTheSoundOverRealFacesNeverThroughABlock() {
        NestStrand.Way way = NestStrand.out(YARD, NEST, SOUND, 20, 7);
        boolean round = false;
        for (int i = 0; i < way.size(); i++) {
            int[] f = way.face(i);
            assertFalse(YARD.open(f[0], f[1], f[2]), "on air: sample " + i);
            assertTrue(YARD.open(f[0] + WebTexels.DX[f[3]], f[1] + WebTexels.DY[f[3]], f[2] + WebTexels.DZ[f[3]]),
                    "facing into a block: sample " + i);
            round |= Math.abs(way.point(i * NestStrand.STEP)[2]) > 3;
            if (i > 0) {
                double[] a = way.point((i - 1) * NestStrand.STEP), b = way.point(i * NestStrand.STEP);
                assertTrue(Math.hypot(Math.hypot(a[0] - b[0], a[1] - b[1]), a[2] - b[2]) < 0.2, "a jump at sample " + i);
            }
        }
        assertTrue(round, "round the wall's end");
        double[] end = way.point(way.length());
        assertTrue(Math.hypot(end[0] - (SOUND[0] + 0.5), end[2] - (SOUND[2] + 0.5)) < 0.8 && Math.abs(end[1] - SOUND[1]) < 0.6,
                "at the sound: " + end[0] + " " + end[1] + " " + end[2]);
        assertTrue(way.length() <= 20 && way.length() > 9, "its length " + way.length());
    }

    @Test
    void itStopsWhereItGetsToIfTheSoundIsFartherThanItReaches() {
        NestStrand.Way way = NestStrand.out(YARD, NEST, SOUND, 4, 7);
        assertTrue(way.length() <= 4 + NestStrand.STEP, "its length " + way.length());
    }

    @Test
    void aNewSoundSendsItOnFromItsTipItsWaySoFarKept() {
        NestStrand.Way way = NestStrand.out(YARD, NEST, SOUND, 20, 7);
        int from = way.index(way.length() / 2);
        NestStrand.Way on = way.then(YARD, from, new int[]{0, 100, 6}, 20, 8);
        for (int i = 0; i <= from; i++) {
            assertEquals(java.util.Arrays.toString(way.face(i)), java.util.Arrays.toString(on.face(i)), "sample " + i);
            assertEquals(way.point(i * NestStrand.STEP)[0], on.point(i * NestStrand.STEP)[0]);
        }
        double[] end = on.point(on.length());
        assertTrue(Math.hypot(end[0] - 0.5, end[2] - 6.5) < 0.8, "at the new sound: " + end[0] + " " + end[2]);
    }

    @Test
    void aCutFindsTheFirstPlaceItLiesOnTheFaceNoFartherThanItsTip() {
        NestStrand.Way way = NestStrand.out(YARD, NEST, SOUND, 20, 7);
        int i = way.index(5);
        int[] f = way.face(i);
        double arc = way.on(f[0], f[1], f[2], f[3], way.length());
        assertTrue(arc <= 5 + NestStrand.STEP / 2, "where it first lies there: " + arc);
        assertTrue(Double.isNaN(way.on(f[0], f[1], f[2], f[3], arc - 1)), "not out there yet");
        assertTrue(Double.isNaN(way.on(0, 50, 0, 1, way.length())), "where it does not lie");
    }

    @Test
    void itsCurlsAtRestLieOnTheFloorRoundTheNest() {
        java.util.List<VineTendrils.Face> curls = NestStrand.curls(YARD, NEST, 11);
        assertFalse(curls.isEmpty());
        for (VineTendrils.Face f : curls) {
            assertFalse(YARD.open(f.x, f.y, f.z));
            assertTrue(Math.abs(f.x) <= 5 && Math.abs(f.z) <= 5, "far from the nest: " + f.x + " " + f.z);
        }
    }
}
