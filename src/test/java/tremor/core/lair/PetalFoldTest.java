package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.lair.TulipShape.Petal;

/** A nest's petals folding against an arm down their cup ({@link PetalFold}): they lie against it and cut into nothing. */
class PetalFoldTest {
    private static final double[] X = {1, 0, 0}, Y = {0, 1, 0}, Z = {0, 0, 1}, MIDDLE = {0, 0};

    /** An arm {@code half} thick each way from the heart up and out over the rim toward {@code bearing}, slanting 43 degrees. */
    private static double[][] arm(double bearing, double half) {
        double slant = Math.toRadians(43), c = Math.cos(bearing), s = Math.sin(bearing);
        double[] along = {Math.sin(slant) * c, Math.cos(slant), Math.sin(slant) * s}, side = {-s, 0, c};
        double[] up = {along[1] * side[2] - along[2] * side[1], along[2] * side[0] - along[0] * side[2], along[0] * side[1] - along[1] * side[0]};
        double long2 = 0.6;
        return new double[][]{PetalFold.box(0.09 * c + along[0] * long2, 0.4 + along[1] * long2, 0.09 * s + along[2] * long2,
                half, long2, half, side, along, up)};
    }

    /** The point on that arm's forearm petals shut round it close on. */
    private static double[] on(double[] arm) {
        return PetalFold.on(arm[9], arm[10], arm[11], 1);
    }

    @Test
    void boxesApartDoNotMeetAndBoxesInOneAnotherDo() {
        double[] a = PetalFold.box(0, 0, 0, 0.5, 0.5, 0.5, X, Y, Z);
        assertFalse(PetalFold.meet(a, PetalFold.box(1.01, 0, 0, 0.5, 0.5, 0.5, X, Y, Z)));
        assertTrue(PetalFold.meet(a, PetalFold.box(0.99, 0, 0, 0.5, 0.5, 0.5, X, Y, Z)));
        // Edge across edge: no side of either shows the gap, only the way square to both edges.
        double[] turned = PetalFold.cube(0, 0, 0, 1, 0, Math.PI / 4, 0);
        assertTrue(PetalFold.meet(turned, PetalFold.cube(0, Math.sqrt(2) - 0.01, 0, 1, Math.PI / 2, Math.PI / 4, 0)));
        assertFalse(PetalFold.meet(turned, PetalFold.cube(0, Math.sqrt(2) + 0.01, 0, 1, Math.PI / 2, Math.PI / 4, 0)));
    }

    @Test
    void aCubesSidesAreAsTheClientTurnsIt() {
        // Turned about y, then tilted about x, then spun about y, as the tulip's lumps are drawn (NestTulip#cube).
        double[] c = PetalFold.cube(0, 0, 0, 2, 0.7, 0.4, 1.1);
        for (int i = 0; i < 3; i++) {
            double[] v = {i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0};
            v = about(v, 1.1);
            v = new double[]{v[0], Math.cos(0.4) * v[1] - Math.sin(0.4) * v[2], Math.sin(0.4) * v[1] + Math.cos(0.4) * v[2]};
            v = about(v, 0.7);
            assertArrayEquals(v, new double[]{c[6 + 3 * i], c[7 + 3 * i], c[8 + 3 * i]}, 1e-9);
        }
    }

    private static double[] about(double[] v, double a) {
        return new double[]{Math.cos(a) * v[0] + Math.sin(a) * v[2], v[1], -Math.sin(a) * v[0] + Math.cos(a) * v[2]};
    }

    @Test
    void closingRoundAnArmNoPetalCutsIntoItAndMostLieAgainstIt() {
        int petals = 0, cut = 0, touching = 0;
        for (long seed = 1; seed <= 60; seed++) {
            for (Petal p : new TulipShape(seed).petals) {
                double[][] arm = arm(seed * 0.77, 0.13);
                double[] on = on(arm[0]);
                double k = PetalFold.closed(p, PetalFold.FIST_PHI, PetalFold.FIST_CURL, 1, 0, on, arm);
                petals++;
                cut += PetalFold.cuts(p, PetalFold.FIST_PHI, PetalFold.FIST_CURL, 0, on, k, 1, arm) ? 1 : 0;
                touching += k < 1 && PetalFold.cuts(p, PetalFold.FIST_PHI, PetalFold.FIST_CURL, 0, on, k + 0.03, 1, arm) ? 1 : 0;
            }
        }
        assertTrue(cut <= petals * 0.03, cut + " of " + petals + " petals cut into the arm");
        assertTrue(touching > petals * 0.6, touching + " of " + petals + " petals lie against the arm");
    }

    @Test
    void closingOnTheForearmThoseBesideItStandUpAgainstIt() {
        double forearm = 0, middle = 0;
        int beside = 0;
        for (long seed = 1; seed <= 60; seed++) {
            double bearing = seed * 0.77;
            double[][] arm = arm(bearing, 0.13);
            for (Petal p : new TulipShape(seed).petals) {
                double off = Math.toDegrees(Math.abs(Math.IEEEremainder(p.a() - bearing, 2 * Math.PI)));
                if (off > 30 && off < 60) {
                    beside++;
                    forearm += PetalFold.closed(p, PetalFold.FIST_PHI, PetalFold.FIST_CURL, 1, 0, on(arm[0]), arm);
                    middle += PetalFold.closed(p, PetalFold.FIST_PHI, PetalFold.FIST_CURL, 1, 0, MIDDLE, arm);
                }
            }
        }
        assertTrue(forearm > middle + 0.05 * beside, "closed " + forearm / beside + " of the way, on the middle " + middle / beside);
    }

    @Test
    void thePointTheyCloseOnIsOnTheArmShortOfAPetalsFoot() {
        for (int slant = 5; slant <= 90; slant += 5) {
            double y = Math.sin(Math.toRadians(slant)), out = Math.cos(Math.toRadians(slant));
            double[] on = PetalFold.on(-out, y, 0, 1);
            assertTrue(on[0] <= 1e-9 && -on[0] <= 0.28 + 1e-9 && -on[0] * y <= 0.28 * out + 1e-9, slant + ": " + on[0]);
        }
        assertArrayEquals(MIDDLE, PetalFold.on(0.8, 0.6, 0, 0), 1e-9);
    }

    @Test
    void withNothingInTheCupAPetalStandsAsItIsMeantTo() {
        Petal p = new TulipShape(5).petals.get(2);
        assertEquals(1, PetalFold.closed(p, p.shut()[0], p.shut()[1], 1, 0, MIDDLE, new double[0][]), 1e-9);
        double[] meant = new double[21], stands = new double[21];
        TulipShape.chain(p, p.shut()[0], p.shut()[1], 1, 0, 0, 0, 0, meant);
        PetalFold.chain(p, p.shut()[0], p.shut()[1], 1, 0, 0.5, MIDDLE, 1, stands);
        assertArrayEquals(meant, stands, 1e-9);
    }
}
