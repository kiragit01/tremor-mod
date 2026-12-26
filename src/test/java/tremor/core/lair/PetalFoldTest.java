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
                double k = PetalFold.closed(p, PetalFold.FIST_PHI, PetalFold.FIST_CURL, 1, on, arm);
                petals++;
                cut += PetalFold.cuts(p, PetalFold.FIST_PHI, PetalFold.FIST_CURL, on, k, 1, arm) ? 1 : 0;
                touching += k < 1 && PetalFold.cuts(p, PetalFold.FIST_PHI, PetalFold.FIST_CURL, on, k + 0.03, 1, arm) ? 1 : 0;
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
                    forearm += PetalFold.closed(p, PetalFold.FIST_PHI, PetalFold.FIST_CURL, 1, on(arm[0]), arm);
                    middle += PetalFold.closed(p, PetalFold.FIST_PHI, PetalFold.FIST_CURL, 1, MIDDLE, arm);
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

    /** A point of the body's own frame (pixels, {@link NestLean}) standing {@code off} east of the nest's middle, facing it. */
    private static double[] at(double off, double x, double y, double z) {
        return new double[]{off + z / 17, (24 - y) / 17, x / 17};
    }

    /** A part of that body: a box from {@code a} to {@code b}, {@code across} and {@code deep} thick (pixels). */
    private static double[] part(double off, double[] a, double[] b, double across, double deep) {
        double[] p = at(off, a[0], a[1], a[2]), q = at(off, b[0], b[1], b[2]), v = {q[0] - p[0], q[1] - p[1], q[2] - p[2]};
        double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        double[] along = {v[0] / l, v[1] / l, v[2] / l};
        double flat = Math.hypot(along[0], along[1]);
        double[] front = {along[1] / flat, -along[0] / flat, 0}; // square to it, in the plane the body bends in
        double[] side = {along[1] * front[2] - along[2] * front[1], along[2] * front[0] - along[0] * front[2], along[0] * front[1] - along[1] * front[0]};
        return PetalFold.box((p[0] + q[0]) / 2, (p[1] + q[1]) / 2, (p[2] + q[2]) / 2, l / 2, across / 34, deep / 34, along, side, front);
    }

    @Test
    void betweenAnArmAndTheBodyBentOverThemPetalsCutIntoNeither() {
        int petals = 0, cut = 0;
        double size = 0;
        for (long seed = 1; seed <= 60; seed++) {
            double off = 0.62 + 0.004 * seed;
            double[] heart = {0, 24 - 0.17 * 17, -off * 17}, end = heart;
            NestLean.Bow bow = null;
            for (int i = 0; i < 4; i++) { // the hand's end on the heart's face toward the shoulder
                bow = NestLean.bow(end[0], end[1], end[2], 1, 1);
                double[] s = bow.shoulder(), up = {s[0] - heart[0], s[1] - heart[1], s[2] - heart[2]};
                double k = 0.173 * 17 / Math.sqrt(up[0] * up[0] + up[1] * up[1] + up[2] * up[2]);
                end = new double[]{heart[0] + up[0] * k, heart[1] + up[1] * k, heart[2] + up[2] * k};
            }
            double y = bow.neckY(), z = bow.neckZ();
            double[][] arm = {part(off, bow.shoulder(), end, 4.5, 4.5)}, body = {
                    part(off, new double[]{0, y, z}, new double[]{0, 12, bow.back()}, 8, 4), // trunk, legs, the head nodding down
                    part(off, new double[]{0, 12, bow.back()}, new double[]{0, 24, 0}, 8, 4),
                    part(off, new double[]{0, y, z}, new double[]{0, y - 4, z - 7}, 8, 8)};
            for (Petal p : new TulipShape(seed).petals) {
                double[] mouth = p.mouth(), at = new double[21];
                double[] fits = PetalFold.fit(p, mouth[0], mouth[1], MIDDLE, arm, body);
                PetalFold.chain(p, mouth[0], mouth[1], fits[1], 0, MIDDLE, fits[0], at);
                double deep = 0;
                for (int o = 0; o < at.length; o += TulipShape.CHAIN) {
                    double[] lump = PetalFold.cube(at[o], at[o + 1], at[o + 2], at[o + 3], at[o + 4], at[o + 5], at[o + 6]);
                    for (double[] part : body) {
                        deep = Math.max(deep, PetalFold.deep(lump, part));
                    }
                    deep = o > 0 ? Math.max(deep, PetalFold.deep(lump, arm[0])) : deep;
                }
                petals++;
                cut += deep > 0.03 ? 1 : 0;
                size += fits[1];
            }
        }
        assertTrue(cut <= petals * 0.02, cut + " of " + petals + " petals cut in");
        assertTrue(size > petals * 0.8, "squeezed to " + size / petals + " of their size");
        Petal p = new TulipShape(5).petals.get(2);
        assertArrayEquals(new double[]{1, 1}, PetalFold.fit(p, p.mouth()[0], p.mouth()[1], MIDDLE, new double[0][], new double[0][]), 1e-9);
    }

    @Test
    void withNothingInTheCupAPetalStandsAsItIsMeantTo() {
        Petal p = new TulipShape(5).petals.get(2);
        assertEquals(1, PetalFold.closed(p, p.shut()[0], p.shut()[1], 1, MIDDLE, new double[0][]), 1e-9);
        double[] meant = new double[21], stands = new double[21];
        TulipShape.chain(p, p.shut()[0], p.shut()[1], 1, 0, 0, 0, 0, meant);
        PetalFold.chain(p, p.shut()[0], p.shut()[1], 1, 0, MIDDLE, 1, stands);
        assertArrayEquals(meant, stands, 1e-9);
    }
}
