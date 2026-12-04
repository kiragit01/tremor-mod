package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tremor.core.lair.LairShape;

class VineSignalTest {
    /** A carpet's strand as points every quarter block from {@code x0} to {@code x1} along x at y 100.0, z 0.5. */
    private static List<VineTendrils.Point> strand(double x0, double x1) {
        List<VineTendrils.Point> points = new ArrayList<>();
        for (double x = x0; x <= x1 + 1e-9; x += VineTendrils.EVERY) {
            float arc = (float) Math.abs(x - x0);
            points.add(new VineTendrils.Point(x, 100, 0.5, arc, arc, 0));
        }
        return points;
    }

    @Test
    void aCarpetTakesTheBeatWhereItsStrandsComeNearNotOnlyWhereTheBlocksTouch() {
        // A node at 0 99 0 (its top at y 100); carpet A's strand from x 1.5 to 4; B's from x 7 back to 5.25, its tip
        // 1.25 off A's; C's from 10 to 8, 3 off B's: too far.
        Map<Long, List<VineTendrils.Point>> carpets = new HashMap<>();
        long a = LairShape.key(1, 100, 0), b = LairShape.key(7, 100, 0), c = LairShape.key(11, 100, 0);
        carpets.put(a, strand(1.5, 4));
        List<VineTendrils.Point> bs = new ArrayList<>();
        for (VineTendrils.Point p : strand(5.25, 7)) {
            bs.add(new VineTendrils.Point(p.x(), p.y(), p.z(), (float) (7 - p.x()), (float) (7 - p.x()), 0));
        }
        carpets.put(b, bs);
        List<VineTendrils.Point> cs = new ArrayList<>();
        for (VineTendrils.Point p : strand(10, 11)) {
            cs.add(new VineTendrils.Point(p.x(), p.y(), p.z(), (float) (p.x() - 10), (float) (p.x() - 10), 0));
        }
        carpets.put(c, cs);
        Map<Long, VineSignal.Way> ways = VineSignal.ways(carpets, List.of(LairShape.key(0, 99, 0)));
        VineSignal.Way wa = ways.get(a), wb = ways.get(b);
        assertEquals(LairShape.key(0, 99, 0), wa.node());
        assertEquals(0.5, wa.way(), 1e-6, "A's source half a block off the node's corner");
        assertEquals(0, wa.arc(), 1e-6, "into A at its source");
        assertEquals(1.75, wb.arc(), 1e-6, "into B at its strand's tip, nearest A's");
        assertEquals(0.5 + 2.5 + 1.25, wb.way(), 1e-6, "along A's strand, over the gap");
        assertEquals(0.5 + 2.5 + 1.25 + 1.75, wb.way() + wb.to(0, 0, 0), 1e-6, "on back along B's to its source");
        assertNull(ways.get(c), "three blocks off: not carried");
    }

    @Test
    void theBeatRunsOnAlongTheStrandItCameByAndOutAlongTheOthers() {
        VineSignal.Way in = new VineSignal.Way(0, 2, 1.5f, 1.5f, 3);
        assertEquals(0.5, in.to(2, 2, 3), 1e-6, "on out along its strand");
        assertEquals(1.5, in.to(0, 0, 3), 1e-6, "back to the source");
        assertEquals(1.5 + 0.7, in.to(0.7f, 0.7f, 1), 1e-6, "out along another from the source");
        assertEquals(0.5 + 0.4, in.to(1.4f, 1f, 3), 1e-6, "up a branch off it");
    }

    @Test
    void whereABandIsAtLeastSoBrightIsWhereItsCurveIs() {
        // The band's three looks are drawn by how far behind a band's head each texel lies (VineCarpets.holds): the
        // same texels as the curve itself gives, at each strength and each texel's own share.
        for (double least = 0.02; least <= 1.2; least += 0.013) {
            double[] at = VineSignal.bright(least, 0.25);
            for (double x = 0; x < 1; x += 0.0007) {
                double b = VineSignal.band(x, 0.25);
                if (Math.abs(b - least) > 1e-9) {
                    assertEquals(b >= least, x >= at[0] && x <= at[1], "least " + least + " at " + x);
                }
            }
        }
    }
}
