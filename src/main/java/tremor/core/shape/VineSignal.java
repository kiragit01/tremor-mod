package tremor.core.shape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

import tremor.core.lair.LairShape;

/**
 * The ways a mined node's signal takes along the carpets of the lair's vine (the owner, 2026-11-25: «если поставить эти
 * блоки возле блока узла который игрок добыл, то можно из этих блоков провети как редстоун сигнал себе куда-то (ну только
 * с хаотичным и разбросанным визуалом естественно, не будет ровной линии просто)»), by how their strands lie
 * (2026-12-01: «сигнал от узла или другой лозы принимала на расстоянии блока-двух смотря как визуально она располагается»):
 * a carpet takes the node's beat where one of its strands comes within {@link #NEAR} of the node, or another carpet's
 * where its strands come that near that carpet's strands ({@link VineTendrils.Point}s along them), each by its shortest
 * way from the nearest node: along the strands it came by, over the gap, on along its own. Worked out again only once a
 * carpet's strands or a node came or went ({@code tremor.client.lair.VineCarpets}). Plain Java; cells as
 * {@link LairShape#key} packs them.
 */
public final class VineSignal {
    /** How near a strand must come to a node, or to a carrying carpet's strand, to take its beat (blocks). */
    public static final double NEAR = 1.5;

    /**
     * A carpet's beat: the node it carries ({@link LairShape#key}), how far its way from the node is to where the beat
     * comes into the carpet's strands (blocks), and that point on them (its arc, base and root, as
     * {@link VineTendrils.Face} has them).
     */
    public record Way(long node, double way, float arc, float base, int root) {
        /** How far the beat runs from where it comes in to a texel at {@code arc} on {@code root} with its {@code base}. */
        public double to(float arc, float base, int root) {
            return root != this.root ? arc + this.arc
                    : arc - base + Math.abs(base - this.base) + this.arc - this.base;
        }
    }

    private VineSignal() {
    }

    /**
     * Each of {@code carpets} (by its cell's key, the points along its strands) that a node's signal reaches, with its
     * way; {@code nodes} the nodes' cells.
     */
    public static Map<Long, Way> ways(Map<Long, List<VineTendrils.Point>> carpets, List<Long> nodes) {
        int n = carpets.size(), i = 0;
        long[] keys = new long[n];
        List<List<VineTendrils.Point>> points = new ArrayList<>(n);
        for (Map.Entry<Long, List<VineTendrils.Point>> c : carpets.entrySet()) {
            keys[i++] = c.getKey();
            points.add(c.getValue());
        }
        Way[] best = new Way[n];
        boolean[] done = new boolean[n];
        PriorityQueue<Object[]> next = new PriorityQueue<>((a, b) -> Double.compare(((Way) a[1]).way(), ((Way) b[1]).way()));
        // The points by the NEAR-wide cell they are in, carpet by carpet: whose, which.
        Map<Long, List<int[]>> cells = new HashMap<>();
        for (int c = 0; c < n; c++) {
            List<VineTendrils.Point> on = points.get(c);
            for (int k = 0; k < on.size(); k++) {
                VineTendrils.Point p = on.get(k);
                cells.computeIfAbsent(cell(p.x(), p.y(), p.z()), key -> new ArrayList<>()).add(new int[]{c, k});
            }
            for (long node : nodes) {
                int[] at = LairShape.cell(node);
                for (VineTendrils.Point p : on) {
                    double dx = p.x() - Math.max(at[0], Math.min(at[0] + 1, p.x()));
                    double dy = p.y() - Math.max(at[1], Math.min(at[1] + 1, p.y()));
                    double dz = p.z() - Math.max(at[2], Math.min(at[2] + 1, p.z()));
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d <= NEAR) {
                        offer(best, next, c, new Way(node, d, p.arc(), p.base(), p.root()));
                    }
                }
            }
        }
        Map<Long, int[][]> grid = new HashMap<>(); // each cell's {carpets, points}, a carpet's run together
        for (Map.Entry<Long, List<int[]>> e : cells.entrySet()) {
            List<int[]> in = e.getValue();
            in.sort((a, b) -> Integer.compare(a[0], b[0]));
            int[][] runs = new int[2][in.size()];
            for (int k = 0; k < in.size(); k++) {
                runs[0][k] = in.get(k)[0];
                runs[1][k] = in.get(k)[1];
            }
            grid.put(e.getKey(), runs);
        }
        while (!next.isEmpty()) {
            Object[] head = next.poll();
            int c = (int) head[0];
            Way way = (Way) head[1];
            if (done[c] || best[c] != way) {
                continue; // reached sooner since
            }
            done[c] = true;
            for (VineTendrils.Point p : points.get(c)) {
                double at = way.way() + way.to(p.arc(), p.base(), p.root());
                int gx = (int) Math.floor(p.x() / NEAR), gy = (int) Math.floor(p.y() / NEAR);
                int gz = (int) Math.floor(p.z() / NEAR);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int[][] runs = grid.get(LairShape.key(gx + dx, gy + dy, gz + dz));
                            for (int k = 0; runs != null && k < runs[0].length; ) {
                                int o = runs[0][k];
                                if (done[o] || best[o] != null && best[o].way() <= at) {
                                    while (k < runs[0].length && runs[0][k] == o) {
                                        k++; // none of its points can be reached sooner from here
                                    }
                                    continue;
                                }
                                VineTendrils.Point q = points.get(o).get(runs[1][k++]);
                                double ex = q.x() - p.x(), ey = q.y() - p.y(), ez = q.z() - p.z();
                                double d = Math.sqrt(ex * ex + ey * ey + ez * ez);
                                if (d <= NEAR) {
                                    offer(best, next, o, new Way(way.node(), at + d, q.arc(), q.base(), q.root()));
                                }
                            }
                        }
                    }
                }
            }
        }
        Map<Long, Way> ways = new HashMap<>();
        for (int c = 0; c < n; c++) {
            if (best[c] != null) {
                ways.put(keys[c], best[c]);
            }
        }
        return ways;
    }

    /**
     * How bright a beat's band is {@code at} along it (0 its head, 1 its end; 0 to 1), its brightest {@code peak} of the
     * way along: easing up to there, easing away behind it.
     */
    public static double band(double at, double peak) {
        if (!(at >= 0 && at < 1)) {
            return 0;
        }
        double x = at < peak ? at / peak : (1 - at) / (1 - peak);
        return x * x * (3 - 2 * x);
    }

    /**
     * Where along a band ({@link #band}, brightest {@code peak} of the way) it is at least {@code least} bright
     * ({@code least} over naught): {from, to}, or from past to if it never is.
     */
    public static double[] bright(double least, double peak) {
        if (least > 1) {
            return new double[]{Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        }
        double x = 0.5 - Math.sin(Math.asin(1 - 2 * least) / 3); // the inverse of x x (3 - 2 x)
        return new double[]{peak * x, 1 - (1 - peak) * x};
    }

    private static long cell(double x, double y, double z) {
        return LairShape.key((int) Math.floor(x / NEAR), (int) Math.floor(y / NEAR), (int) Math.floor(z / NEAR));
    }

    private static void offer(Way[] best, PriorityQueue<Object[]> next, int carpet, Way way) {
        if (best[carpet] == null || way.way() < best[carpet].way()) {
            best[carpet] = way;
            next.add(new Object[]{carpet, way});
        }
    }
}
