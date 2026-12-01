package tremor.core.shape;

import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import tremor.core.lair.LairShape;

/**
 * The ways a mined node's signal takes along the carpets of the lair's vine (the owner, 2026-11-25: «если поставить эти
 * блоки возле блока узла который игрок добыл, то можно из этих блоков провети как редстоун сигнал себе куда-то (ну только
 * с хаотичным и разбросанным визуалом естественно, не будет ровной линии просто)»): from each carpet touching a node
 * (beside it, any side) on through the carpets touching each other, as redstone dust goes on through dust (a step up or
 * down, round a corner: any of the 26 cells round one), each carpet by its shortest way from the nearest node. Worked out
 * again only once a carpet or a node came or went ({@code tremor.client.lair.VineCarpets}). Plain Java; cells as
 * {@link LairShape#key} packs them.
 */
public final class VineSignal {
    /**
     * A carpet's way: the node it carries ({@link LairShape#key}), how far along the carpets from it (blocks, from the
     * node's face), and the way the signal comes into it (a unit step, from the carpet before or the node).
     */
    public record Way(long node, double way, float dx, float dy, float dz) {
    }

    /** Whether a node stands in the cell. */
    public interface Nodes {
        boolean at(int x, int y, int z);
    }

    private VineSignal() {
    }

    /** Each of {@code carpets} that a node's signal reaches, with its way. */
    public static Map<Long, Way> ways(Set<Long> carpets, Nodes nodes) {
        Map<Long, Way> ways = new HashMap<>();
        PriorityQueue<Object[]> next = new PriorityQueue<>((a, b) -> Double.compare(((Way) a[1]).way(), ((Way) b[1]).way()));
        for (long carpet : carpets) {
            int[] c = LairShape.cell(carpet);
            for (int k = 0; k < 6; k++) {
                int nx = c[0] + WebTexels.DX[k], ny = c[1] + WebTexels.DY[k], nz = c[2] + WebTexels.DZ[k];
                if (nodes.at(nx, ny, nz)) {
                    offer(ways, next, carpet, new Way(LairShape.key(nx, ny, nz), 0.5, -WebTexels.DX[k], -WebTexels.DY[k],
                            -WebTexels.DZ[k]));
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
            int[] c = LairShape.cell(carpet);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long on = LairShape.key(c[0] + dx, c[1] + dy, c[2] + dz);
                        if ((dx | dy | dz) != 0 && carpets.contains(on)) {
                            float step = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                            offer(ways, next, on, new Way(way.node(), way.way() + step, dx / step, dy / step, dz / step));
                        }
                    }
                }
            }
        }
        return ways;
    }

    private static void offer(Map<Long, Way> ways, PriorityQueue<Object[]> next, long carpet, Way way) {
        Way had = ways.get(carpet);
        if (had == null || way.way() < had.way()) {
            ways.put(carpet, way);
            next.add(new Object[]{carpet, way});
        }
    }
}
