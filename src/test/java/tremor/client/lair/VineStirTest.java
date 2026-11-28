package tremor.client.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import tremor.client.hollow.VeinWeb;
import tremor.core.lair.LairShape;

class VineStirTest {
    private static final VeinMesh MESH = VeinMesh.build(new LairShape(21, 5, 5, 2, 3), 21);

    /** A grown end creeps on a texel at a time from a free end, onto nothing, and draws back to none. */
    @Test
    void anEndGrowsOnTexelByTexelAndDrawsBack() {
        Random r = new Random(1);
        int laid = 0, faces = 0;
        for (List<VeinMesh.Face> list : MESH.cells.values()) {
            for (VeinMesh.Face face : list) {
                if (faces++ > 3000) {
                    break;
                }
                int[][][] frames = VineStir.grow(face.texels, r);
                if (frames == null) {
                    continue;
                }
                laid++;
                boolean[] on = grid(face.texels);
                int[][] extras = frames[0];
                int n = extras.length / 2;
                assertTrue(n >= 2 && n <= 4, "2 to 4 texels: " + n);
                int[] full = extras[n - 1];
                for (int k = 0; k < extras.length; k++) {
                    assertEquals(k < n ? k + 1 : 2 * n - 1 - k, extras[k].length, "a texel a frame, on and back");
                    assertEquals(0, frames[1][k].length, "none of its own hidden");
                }
                for (int k = 0; k < n; k++) {
                    int u = VeinWeb.u(full[k]), v = VeinWeb.v(full[k]);
                    assertTrue(!on[v * 16 + u], "onto bare rock");
                    int pu = k == 0 ? -99 : VeinWeb.u(full[k - 1]), pv = k == 0 ? -99 : VeinWeb.v(full[k - 1]);
                    boolean next = k == 0 ? touches(on, u, v) : Math.abs(u - pu) <= 1 && Math.abs(v - pv) <= 1;
                    assertTrue(next, "each on from the last, the first from the strand's end");
                }
            }
        }
        assertTrue(laid > 100, "ends that can grow are found: " + laid);
    }

    /** A ripple moves a strand's texels a texel aside, onto nothing, and leaves it as it was. */
    @Test
    void aRippleRunsAlongAStrandAndSettles() {
        Random r = new Random(2);
        int laid = 0, faces = 0;
        for (List<VeinMesh.Face> list : MESH.cells.values()) {
            for (VeinMesh.Face face : list) {
                if (faces++ > 3000) {
                    break;
                }
                int[][][] frames = VineStir.ripple(face.texels, r);
                if (frames == null) {
                    continue;
                }
                laid++;
                boolean[] on = grid(face.texels);
                int last = frames[0].length - 1;
                assertEquals(0, frames[0][last].length + frames[1][last].length, "settled back at the end");
                for (int k = 0; k < last; k++) {
                    int[] e = frames[0][k], h = frames[1][k];
                    assertEquals(e.length, h.length);
                    assertTrue(e.length <= 2, "two texels aside at most");
                    for (int j = 0; j < e.length; j++) {
                        int t = face.texels[h[j]], u = VeinWeb.u(e[j]), v = VeinWeb.v(e[j]);
                        assertTrue(!on[v * 16 + u], "aside onto bare rock");
                        assertTrue(Math.abs(u - VeinWeb.u(t)) <= 1 && Math.abs(v - VeinWeb.v(t)) <= 1, "a texel aside");
                        assertEquals(VeinWeb.shade(t), VeinWeb.shade(e[j]), "the same shade");
                    }
                }
            }
        }
        assertTrue(laid > 100, "stretches that can stir are found: " + laid);
    }

    /** A face stirred draws its extra texels at rest and not its hidden ones, and is as it was once still again. */
    @Test
    void aStirredFaceDrawsItsStirAtRest() {
        VeinMesh.Face face = MESH.cells.values().iterator().next().get(0);
        int[] before = face.restMiddle.clone();
        int t = face.texels[0];
        face.stir(new int[0], new int[]{0});
        assertTrue(!face.shows(0));
        face.stir(new int[0], new int[0]);
        assertTrue(face.shows(0));
        assertTrue(java.util.Arrays.equals(before, face.restMiddle), "as it was, " + Integer.toHexString(t));
    }

    /** A grown texel lights with a beat as the free end it grew from (its own texel nearest it), and on no other. */
    @Test
    void aGrownTexelLightsAsTheEndItGrewFrom() {
        Random r = new Random(5);
        int checked = 0;
        for (List<VeinMesh.Face> list : MESH.cells.values()) {
            for (VeinMesh.Face face : list) {
                int[][][] frames = checked < 200 ? VineStir.grow(face.texels, r) : null;
                if (frames == null) {
                    continue;
                }
                int[] first = frames[0][0]; // one texel on from the end
                face.stir(first, new int[0]);
                int end = face.texels[face.extraOf[0]];
                assertTrue(Math.abs(VeinWeb.u(end) - VeinWeb.u(first[0])) <= 1
                        && Math.abs(VeinWeb.v(end) - VeinWeb.v(first[0])) <= 1, "lit as the end beside it");
                face.stir(new int[0], new int[0]);
                assertEquals(0, face.extraOf.length, "nothing extra once still");
                checked++;
            }
        }
        assertTrue(checked == 200, "ends that can grow: " + checked);
    }

    private static boolean[] grid(int[] texels) {
        boolean[] on = new boolean[256];
        for (int t : texels) {
            on[VeinWeb.v(t) * 16 + VeinWeb.u(t)] = true;
        }
        return on;
    }

    private static boolean touches(boolean[] on, int u, int v) {
        for (int du = -1; du <= 1; du++) {
            for (int dv = -1; dv <= 1; dv++) {
                int qu = u + du, qv = v + dv;
                if ((du != 0 || dv != 0) && qu >= 0 && qu < 16 && qv >= 0 && qv < 16 && on[qv * 16 + qu]) {
                    return true;
                }
            }
        }
        return false;
    }
}
