package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;

class WebTexelsTest {
    /** A room 48 blocks square and 4 high: its floor open, no crease but at its rim. */
    private static final PathMap.Cells ROOM = (x, y, z) -> y >= 1 && y <= 4 && x >= 0 && x < 48 && z >= 0 && z < 48;

    /**
     * The owner's variants (WebTexels.strands) lay no strand's texel alone inside a face, where today's thin strands
     * break up into texels here and there, and about as many texels as today.
     */
    @Test
    void theVariantsLayNoLoneTexelAndAboutAsMany() {
        try {
            int[] lone = new int[3], all = new int[3];
            for (int variant = 0; variant < 3; variant++) {
                WebTexels.strands = variant;
                for (int x = 1; x < 47; x++) {
                    for (int z = 1; z < 47; z++) {
                        int[] texels = WebTexels.texels(ROOM, x, 0, z, 1, 0.25);
                        all[variant] += texels.length;
                        lone[variant] += lone(texels);
                    }
                }
            }
            assertTrue(lone[0] > 300, "today's thin strands break up: " + lone[0]);
            assertTrue(lone[1] == 0 && lone[2] == 0, "none alone in the variants: " + lone[1] + ", " + lone[2]);
            for (int variant = 1; variant < 3; variant++) {
                assertTrue(all[variant] > 0.75 * all[0] && all[variant] < 1.15 * all[0],
                        "variant " + variant + ": " + all[variant] + " texels against today's " + all[0]);
            }
        } finally {
            WebTexels.strands = 0;
        }
    }

    /** A face's strand texels with no other round them, off its rim. */
    private static int lone(int[] texels) {
        boolean[] on = new boolean[256];
        for (int t : texels) {
            on[WebTexels.v(t) * 16 + WebTexels.u(t)] = true;
        }
        int lone = 0;
        for (int t : texels) {
            int u = WebTexels.u(t), v = WebTexels.v(t), next = 0;
            if (u == 0 || u == 15 || v == 0 || v == 15) {
                continue;
            }
            for (int dv = -1; dv <= 1; dv++) {
                for (int du = -1; du <= 1; du++) {
                    next += (du != 0 || dv != 0) && on[(v + dv) * 16 + u + du] ? 1 : 0;
                }
            }
            lone += next == 0 ? 1 : 0;
        }
        return lone;
    }
}
