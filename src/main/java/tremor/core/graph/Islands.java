package tremor.core.graph;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Whether a node lies on the open ground of a graph or on a small island cut off from it, as the floor inside a sealed
 * room is (the QA's B2: a tremor left a listener on the floor of a closed house it could not get into). A walk over
 * the edges from the node that runs dry within {@code limit} nodes, never meeting {@code home}, is a closed island;
 * one that goes on, or meets {@code home}, is open. Not thread-safe; the memo is the caller's, for one moment of the
 * terrain.
 */
public final class Islands {
    private Islands() {
    }

    /**
     * @param home  a node known to be open (where the tremor is), or {@link SurfaceGraph#NO_NODE}
     * @param memo  answers of earlier calls, filled with this one's for every node it walked
     */
    public static boolean open(Graph graph, long node, long home, int limit, Map<Long, Boolean> memo) {
        Boolean known = memo.get(node);
        if (known != null) {
            return known;
        }
        Set<Long> seen = new HashSet<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        seen.add(node);
        queue.add(node);
        boolean open = false;
        while (!queue.isEmpty() && !open) {
            long at = queue.poll();
            Boolean answer = memo.get(at);
            if (at == home || answer != null && answer || seen.size() > limit) {
                open = true;
                break;
            }
            graph.forEachEdge(at, (to, length, dive) -> {
                if (seen.add(to)) {
                    queue.add(to);
                }
            });
        }
        for (Long n : seen) {
            memo.put(n, open);
        }
        return open;
    }
}
