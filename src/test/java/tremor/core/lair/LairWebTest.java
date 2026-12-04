package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.WebTexels;

class LairWebTest {
    /**
     * Under every foot in the lair's air lies the web its clients draw there: they walk the heart's ways over all of it
     * and lay the web on each face a way reaches ({@code tremor.client.lair.VeinMesh}); the server walks round the heart
     * alone, and only near it.
     */
    @Test
    void theFloorUnderFootIsWebbedAsItsClientsDrawIt() {
        try {
            // The default (thickest by the heart, falling off), as before 23.11, since 23.11, the thicker ones.
            for (int floor : new int[]{5, 0, 1, 2, 3, 4}) {
                LairWeb.floor = floor;
                floorsAsDrawn(floor == 5 ? new long[]{21, 2, 7} : new long[]{21});
            }
        } finally {
            LairWeb.floor = 5;
        }
    }

    private static void floorsAsDrawn(long[] seeds) {
        for (long seed : seeds) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            LairWeb.walked(shape); // the server walks the heart's ways on a worker, answering nothing near it till then
            PathMap.Cells air = shape::air;
            int[] h = shape.heartAt;
            PathMap heart = PathMap.walk(air, shape.min[0] - 1, shape.min[1] - 1, shape.min[2] - 1, shape.max[0] + 1,
                    shape.max[1] + 1, shape.max[2] + 1, h[0], h[1], h[2]);
            int floors = 0, webbed = 0, byHeart = 0;
            for (long key : shape.air.keySet()) {
                int[] c = LairShape.cell(key);
                if (shape.air(c[0], c[1] - 1, c[2])) {
                    assertEquals(0, LairWeb.under(shape, c[0], c[1], c[2]).length, "no floor under air");
                    continue;
                }
                double way = heart.at(c[0] + 0.5, c[1] + 0.5, c[2] + 0.5);
                if (Double.isNaN(way)) {
                    // No way reaches it, so its clients draw nothing there: only bubbles a block big, shut in the rock.
                    assertFalse(shape.air(c[0] + 1, c[1], c[2]) || shape.air(c[0] - 1, c[1], c[2])
                            || shape.air(c[0], c[1] + 1, c[2]) || shape.air(c[0], c[1], c[2] + 1)
                            || shape.air(c[0], c[1], c[2] - 1), "seed " + seed + ": shut in at " + c[0] + " " + c[1] + " " + c[2]);
                    continue;
                }
                int[] drawn = WebTexels.texels(air, c[0], c[1] - 1, c[2], 1, List.of(heart), LairWeb.floorShare(),
                        LairWeb.floorLeast());
                assertArrayEquals(drawn, LairWeb.under(shape, c[0], c[1], c[2]),
                        "seed " + seed + ", the floor under " + c[0] + " " + c[1] + " " + c[2]);
                floors++;
                webbed += drawn.length > 0 ? 1 : 0;
                byHeart += way < 4 ? 1 : 0;
            }
            assertTrue(webbed > 0.6 * floors, "seed " + seed + ": webbed " + webbed + " of " + floors + " floors");
            assertTrue(byHeart > 0, "seed " + seed + ": the heart's own thickened floor looked at too");
        }
    }

    /**
     * The shears take a won lair's vine off a face just where its clients draw some of it ({@code VeinMesh}, dried back
     * as many days after the win): never refused where they do, and nowhere they never laid it.
     */
    @Test
    void aWonLairsVineIsScrapedWhereItsClientsDrawIt() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        LairWeb.walked(shape);
        tremor.client.lair.VeinMesh mesh = tremor.client.lair.VeinMesh.build(shape, 21);
        for (double days : new double[]{0, 1.5, 3, 12, 100}) {
            int drawn = 0, more = 0;
            for (long key : shape.air.keySet()) {
                int[] c = LairShape.cell(key);
                for (int k = 0; k < 6; k++) {
                    int x = c[0] + WebTexels.DX[k], y = c[1] + WebTexels.DY[k], z = c[2] + WebTexels.DZ[k];
                    if (shape.air(x, y, z)) {
                        continue;
                    }
                    tremor.client.lair.VeinMesh.Face face = mesh.at(x, y, z, k ^ 1);
                    boolean shows = false;
                    if (face != null) {
                        face.dry(days == 0 ? Float.POSITIVE_INFINITY : (float) (mesh.far - LairWeb.DRY_PACE * days));
                        for (int i = 0; i < face.texels.length && !shows; i++) {
                            shows = face.shows(i);
                        }
                    }
                    Boolean scraped = LairWeb.shows(shape, x, y, z, k ^ 1, days);
                    String at = days + " days, " + x + " " + y + " " + z + " side " + (k ^ 1);
                    if (shows) {
                        assertEquals(Boolean.TRUE, scraped, "drawn, so it must be taken: " + at);
                        drawn++;
                    } else if (days == 0 || face == null) {
                        assertEquals(Boolean.FALSE, scraped, "never laid there: " + at);
                    } else {
                        more += scraped ? 1 : 0; // dried bare by its clients, a shade later by the server
                    }
                }
            }
            assertTrue(days < 100 ? drawn > 100 : drawn == 0 && more == 0, days + " days: " + drawn + " faces drawn");
            assertTrue(more <= drawn / 4 + 20, days + " days: " + more + " bare faces still taken, " + drawn + " drawn");
        }
        assertFalse(LairWeb.shows(shape, shape.max[0] + 5, 0, 0, 1, 0), "not of the lair");
    }

    @Test
    void aFootIsOnTheWebOnlyWhereATexelOfItLies() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        LairWeb.walked(shape);
        assertEquals(0, LairWeb.under(shape, shape.max[0] + 5, 0, 0).length, "not in the lair: no floor of it");
        int checked = 0;
        for (long key : shape.air.keySet()) {
            int[] c = LairShape.cell(key);
            int[] web = checked == 40 ? new int[0] : LairWeb.under(shape, c[0], c[1], c[2]);
            if (web.length == 0 || web.length == 256) {
                continue;
            }
            checked++;
            boolean[] on = new boolean[256];
            for (int t : web) {
                on[WebTexels.v(t) * 16 + WebTexels.u(t)] = true;
            }
            // Each texel's middle where its clients draw it on the block's top (SwallowBlots' grid), the lair anywhere.
            int[] o = SwallowBlots.ORIGIN[1], a = SwallowBlots.AXIS_U[1], b = SwallowBlots.AXIS_V[1];
            for (int lair : new int[]{0, -1000}) {
                for (int u = 0; u < 16; u++) {
                    for (int v = 0; v < 16; v++) {
                        double fu = (u + 0.5) / 16, fv = (v + 0.5) / 16;
                        double x = lair + c[0] + o[0] + a[0] * fu + b[0] * fv, z = lair + c[2] + o[2] + a[2] * fu + b[2] * fv;
                        assertEquals(on[v * 16 + u], LairWeb.on(web, x, z), "texel " + u + " " + v);
                    }
                }
            }
        }
        assertEquals(40, checked, "floors partly webbed");
        assertFalse(LairWeb.on(new int[0], 3.5, 3.5), "no web, never on it");
    }
}
