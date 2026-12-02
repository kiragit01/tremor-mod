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
