package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;

class VineFaceTest {
    /** A floor at y 100; the carpet on it at 0 100 0. */
    private static final PathMap.Cells YARD = (x, y, z) -> y >= 100;

    /** The faces of the strands of a carpet on the floor at 0 100 0 in {@code cells}, reach 4. */
    private static List<VineFace> faces(PathMap.Cells cells) {
        List<VineFace> faces = new ArrayList<>();
        for (VineTendrils.Face f : VineTendrils.grow(cells, 0, 100, 0, new int[]{0}, 4, List.of()).faces()) {
            faces.add(new VineFace(f));
        }
        return faces;
    }

    /** How many texels of {@code faces} show at {@code now}, and their arcs summed. */
    private static double[] showing(List<VineFace> faces, double front, double now) {
        double n = 0, arcs = 0;
        for (VineFace f : faces) {
            for (int i = 0; i < f.web.texels.length; i++) {
                if (f.shows(i, front, now)) {
                    n++;
                    arcs += f.web.arc[i];
                }
            }
        }
        return new double[]{n, arcs};
    }

    @Test
    void brokenItDiesFromTheTipsBackToItsSourceOverAMomentNeverAllAtOnce() {
        List<VineFace> faces = faces(YARD);
        double front = 1e9;
        long at = 1000;
        double all = showing(faces, front, at - 1)[0];
        float far = 0;
        for (VineFace f : faces) {
            far = Math.max(far, f.die(new float[f.web.texels.length], at, front));
        }
        for (VineFace f : faces) {
            f.dieFar = far;
        }
        double[] was = showing(faces, front, at);
        assertEquals(all, was[0], "all of it shows as it is broken");
        for (int t = 1; t <= VineFace.DIE; t++) {
            double[] now = showing(faces, front, at + t);
            assertTrue(now[0] <= was[0], "nothing comes back as it dies");
            assertTrue(was[0] - now[0] <= 0.2 * all, "a fifth at most gone in a tick: " + (was[0] - now[0]) + " of " + all);
            if (now[0] > 0 && t > 3) {
                assertTrue(now[1] / now[0] <= was[1] / was[0] + 0.05, "what is left lies nearer its source as it goes");
            }
            was = now;
        }
        assertEquals(0, was[0], "gone after " + VineFace.DIE + " ticks");
        assertTrue(faces.stream().allMatch(f -> f.dead(at + VineFace.DIE + 1)));
    }

    private static float far(List<VineFace> faces) {
        float far = 0;
        for (VineFace f : faces) {
            far = Math.max(far, f.far);
        }
        return far;
    }

    @Test
    void workedOutAnewTheSameNothingChanges() {
        List<VineFace> fresh = faces(YARD);
        List<VineFace> dying = VineFace.shift(faces(YARD), List.of(), fresh, 5000, 1e9, far(fresh));
        assertTrue(dying.isEmpty(), "none dying");
        assertTrue(fresh.stream().allMatch(f -> f.from == null), "none growing in");
    }

    @Test
    void aBlockSetByItChangesOnlyTheRunsOfTheStrandsThatTouchedItTheOldDyingTheNewGrowingIn() {
        List<VineFace> old = faces(YARD);
        // A stone set on the floor beside its middle: the strands heading that way climb it now.
        List<VineFace> fresh = faces((x, y, z) -> y >= 100 && !(x == 1 && y == 100 && z == 0));
        long now = 5000;
        List<VineFace> dying = VineFace.shift(old, List.of(), fresh, now, 1e9, far(fresh));
        java.util.Set<Integer> roots = new java.util.HashSet<>(), changed = new java.util.HashSet<>();
        int growing = 0, dead = 0;
        for (VineFace f : fresh) {
            for (int j = 0; j < f.web.texels.length; j++) {
                roots.add((int) f.web.root[j]);
                if (f.from != null && f.from[j] >= 0) {
                    growing++;
                    changed.add((int) f.web.root[j]);
                    assertTrue(f.from[j] <= f.web.arc[j], "grows in from where its run changed, out");
                    assertTrue(f.from[j] > 0, "not from its very source");
                }
            }
        }
        for (VineFace f : dying) {
            for (int i = 0; i < f.web.texels.length; i++) {
                if (f.dies[i] >= 0) {
                    dead++;
                    changed.add((int) f.web.root[i]);
                    assertTrue(f.dies[i] <= f.web.arc[i], "dies back to where its run changed");
                }
            }
        }
        assertTrue(growing > 0 && dead > 0, "a new run grows in, an old one dies: " + growing + " " + dead);
        assertTrue(changed.size() < roots.size(), "the strands that did not touch it stay: " + changed + " of " + roots);
        // At first none of the new runs shows (they grow in from where they changed), the old ones all do; a moment
        // on the old are gone; in a minute the new have grown in whole.
        double front = 1e9;
        int newNow = 0, newLater = 0, oldNow = 0, oldLater = 0;
        for (VineFace f : fresh) {
            for (int j = 0; j < f.web.texels.length; j++) {
                if (f.from != null && f.from[j] >= 0) {
                    newNow += f.shows(j, front, now) && f.web.arc[j] - f.from[j] > 0.2 ? 1 : 0;
                    newLater += f.shows(j, front, now + VineFace.GROW) ? 1 : 0;
                }
            }
        }
        for (VineFace f : dying) {
            for (int i = 0; i < f.web.texels.length; i++) {
                if (f.dies[i] >= 0) {
                    oldNow += f.shows(i, front, now) ? 1 : 0;
                    oldLater += f.shows(i, front, now + VineFace.DIE + 1) ? 1 : 0;
                }
            }
        }
        assertEquals(0, newNow, "the new runs grow in from where they changed");
        assertEquals(growing, newLater, "grown in whole in a minute");
        assertEquals(dead, oldNow, "the old runs all there as they begin to die");
        assertEquals(0, oldLater, "and gone a moment on");
        assertTrue(fresh.stream().allMatch(f -> f.settled(now + VineFace.GROW + 1)), "settled once grown");
        // Changed again before it settled (the stone taken away): what was growing in and stays grows on as it was.
        List<VineFace> again = faces(YARD);
        VineFace.shift(fresh, dying, again, now + 40, 1e9, far(again));
        for (VineFace f : again) {
            for (int j = 0; f.from != null && j < f.from.length; j++) {
                assertTrue(f.from[j] < 0 || f.since[j] == now || f.since[j] == now + 40);
            }
        }
    }

    @Test
    void brokenWhileGrowingItDiesFromWhereItHadGrownNotFromItsFullLength() {
        List<VineFace> faces = faces(YARD);
        double front = 1.2; // a few seconds after it was laid
        long at = 1000;
        float far = 0;
        for (VineFace f : faces) {
            far = Math.max(far, f.die(new float[f.web.texels.length], at, front));
        }
        assertTrue(far <= front, "dies back from as far as it had grown: " + far);
    }
}
