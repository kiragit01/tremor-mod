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
        Map<Long, Way> ways = new HashMap<>();
        PriorityQueue<Object[]> next = new PriorityQueue<>((a, b) -> Double.compare(((Way) a[1]).way(), ((Way) b[1]).way()));
        // The points by the NEAR-wide cell they are in: whose, which.
        Map<Long, List<long[]>> grid = new HashMap<>();
        for (Map.Entry<Long, List<VineTendrils.Point>> c : carpets.entrySet()) {
            List<VineTendrils.Point> points = c.getValue();
            for (int i = 0; i < points.size(); i++) {
                VineTendrils.Point p = points.get(i);
                grid.computeIfAbsent(cell(p.x(), p.y(), p.z()), k -> new ArrayList<>()).add(new long[]{c.getKey(), i});
            }
            for (long node : nodes) {
                int[] n = LairShape.cell(node);
                for (VineTendrils.Point p : points) {
                    double dx = p.x() - Math.max(n[0], Math.min(n[0] + 1, p.x()));
                    double dy = p.y() - Math.max(n[1], Math.min(n[1] + 1, p.y()));
                    double dz = p.z() - Math.max(n[2], Math.min(n[2] + 1, p.z()));
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d <= NEAR) {
                        offer(ways, next, c.getKey(), new Way(node, d, p.arc(), p.base(), p.root()));
                    }
                }
            }
        }
        while (!next.isEmpty()) {
            Object[] head = next.poll();
            long carpet = (long) head[0];
            Way way = (Way) head[1];
            if (ways.get(carpet) != way) {
                continue; // reached sooner since
            }
            for (VineTendrils.Point p : carpets.get(carpet)) {
                double at = way.way() + way.to(p.arc(), p.base(), p.root());
                int gx = (int) Math.floor(p.x() / NEAR), gy = (int) Math.floor(p.y() / NEAR);
                int gz = (int) Math.floor(p.z() / NEAR);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            for (long[] q : grid.getOrDefault(LairShape.key(gx + dx, gy + dy, gz + dz), List.of())) {
                                if (q[0] == carpet) {
                                    continue;
                                }
                                VineTendrils.Point o = carpets.get(q[0]).get((int) q[1]);
                                double ex = o.x() - p.x(), ey = o.y() - p.y(), ez = o.z() - p.z();
                                double d = Math.sqrt(ex * ex + ey * ey + ez * ez);
                                if (d <= NEAR) {
                                    offer(ways, next, q[0], new Way(way.node(), at + d, o.arc(), o.base(), o.root()));
                                }
                            }
                        }
                    }
                }
            }
        }
        return ways;
    }

    private static long cell(double x, double y, double z) {
        return LairShape.key((int) Math.floor(x / NEAR), (int) Math.floor(y / NEAR), (int) Math.floor(z / NEAR));
    }

    private static void offer(Map<Long, Way> ways, PriorityQueue<Object[]> next, long carpet, Way way) {
        Way had = ways.get(carpet);
        if (had == null || way.way() < had.way()) {
            ways.put(carpet, way);
            next.add(new Object[]{carpet, way});
        }
    }
}
