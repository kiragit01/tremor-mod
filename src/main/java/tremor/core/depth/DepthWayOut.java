package tremor.core.depth;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.LongPredicate;

/**
 * The way a player in the Depth's cave can still go to the foot of its way out while the cave closes: a block aside at
 * a time, up a block onto a step (a jump), off an edge down, swimming up, down and aside in its pool, never between two
 * blocks touching at a corner, always two cells high. The closing keeps every cell of it open, so the way of one tick
 * is still open in the next and the player's own step keeps beside it: standing aslant, staying under water or stepping
 * to and fro in the far corner never shuts the way out (the owner, 2026-11-29: «игрока может застроить если наискосок
 * встать или под водой»). Cells are the tunnels' ({@link DepthTunnels#key}, the second coordinate up). Plain Java.
 */
public final class DepthWayOut {
    /** What the cells hold now. */
    public interface Cells {
        /** Whether a player can be in the cell: air or water, nothing closing into it. */
        boolean open(int a, int b, int k);

        /** Whether it holds water: one swims there, up and down as well. */
        boolean water(int a, int b, int k);
    }

    /** What a cell of the way costs on top of its step where it would not be kept open anyway. */
    static final int DEAR = 2;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private DepthWayOut() {
    }

    /**
     * The cells to keep open so that a player whose feet are in {@code start} can reach a cell of {@code goal} (their
     * feet or their head in it): the cheapest way, each of its cells costing {@link #DEAR} more where {@code kept} does
     * not keep it open already, so it keeps to what stays open anyway. Empty if there is none within {@code most} cells
     * looked at.
     */
    public static Set<Long> keep(int[] start, Set<Long> goal, Cells cells, LongPredicate kept, int most) {
        long first = DepthTunnels.key(start[0], start[1], start[2]);
        Map<Long, Long> best = new HashMap<>(), parent = new HashMap<>();
        PriorityQueue<long[]> queue = new PriorityQueue<>((x, y) -> x[0] != y[0] ? Long.compare(x[0], y[0])
                : Long.compare(x[1], y[1]));
        best.put(first, 0L);
        queue.add(new long[]{0, first});
        for (int looked = 0; !queue.isEmpty() && looked < most; looked++) {
            long[] q = queue.poll();
            long p = q[1];
            if (q[0] > best.get(p)) {
                looked--;
                continue;
            }
            int a = DepthTunnels.a(p), b = DepthTunnels.b(p), k = DepthTunnels.k(p);
            if (goal.contains(p) || goal.contains(DepthTunnels.key(a, b + 1, k))) {
                return cells(p, parent);
            }
            boolean water = cells.water(a, b, k);
            if (!water && cells.open(a, b - 1, k)) {
                visit(q[0], p, a, b - 1, k, kept, best, parent, queue); // nothing under the feet: down
                continue;
            }
            if (water && cells.open(a, b + 1, k) && cells.open(a, b + 2, k)) {
                visit(q[0], p, a, b + 1, k, kept, best, parent, queue);
            }
            if (water && cells.water(a, b - 1, k)) {
                visit(q[0], p, a, b - 1, k, kept, best, parent, queue);
            }
            for (int[] d : SIDES) {
                int na = a + d[0], nk = k + d[1];
                if (cells.open(na, b, nk) && cells.open(na, b + 1, nk)) {
                    visit(q[0], p, na, b, nk, kept, best, parent, queue);
                } else if (!cells.open(na, b, nk) && cells.open(na, b + 1, nk) && cells.open(na, b + 2, nk)
                        && cells.open(a, b + 2, k)) {
                    visit(q[0], p, na, b + 1, nk, kept, best, parent, queue); // up onto it, room over the head to jump
                }
            }
        }
        return Set.of();
    }

    private static void visit(long at, long from, int a, int b, int k, LongPredicate kept, Map<Long, Long> best,
                              Map<Long, Long> parent, PriorityQueue<long[]> queue) {
        long n = DepthTunnels.key(a, b, k);
        long cost = at + 1 + (kept.test(n) ? 0 : DEAR) + (kept.test(DepthTunnels.key(a, b + 1, k)) ? 0 : DEAR);
        if (cost < best.getOrDefault(n, Long.MAX_VALUE)) {
            best.put(n, cost);
            parent.put(n, from);
            queue.add(new long[]{cost, n});
        }
    }

    /** The cells of the way ending at {@code end}: each place's feet and head, and the room to jump at a step up. */
    private static Set<Long> cells(long end, Map<Long, Long> parent) {
        Set<Long> out = new HashSet<>();
        for (Long p = end; p != null; p = parent.get(p)) {
            int a = DepthTunnels.a(p), b = DepthTunnels.b(p), k = DepthTunnels.k(p);
            out.add(p);
            out.add(DepthTunnels.key(a, b + 1, k));
            Long before = parent.get(p);
            if (before != null && DepthTunnels.b(before) == b - 1
                    && (DepthTunnels.a(before) != a || DepthTunnels.k(before) != k)) {
                out.add(DepthTunnels.key(DepthTunnels.a(before), b + 1, DepthTunnels.k(before)));
            }
        }
        return out;
    }
}
