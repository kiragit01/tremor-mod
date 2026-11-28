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
        return new Walk(node, home, limit, memo).on(graph, Integer.MAX_VALUE);
    }

    /**
     * The walk of {@link #open} a few nodes at a time, so that a long one on ground not read yet can be spread over
     * several ticks (the sleuths' scatter, the owner, 2026-11-28: the server stalled as it went at once).
     */
    public static final class Walk {
        private final long home;
        private final int limit;
        private final Map<Long, Boolean> memo;
        private final Set<Long> seen = new HashSet<>();
        private final ArrayDeque<Long> queue = new ArrayDeque<>();
        private Boolean open;

        public Walk(long node, long home, int limit, Map<Long, Boolean> memo) {
            this.home = home;
            this.limit = limit;
            this.memo = memo;
            open = memo.get(node);
            if (open == null) {
                seen.add(node);
                queue.add(node);
            }
        }

        /** Walks on over at most {@code steps} more nodes: the answer of {@link #open} once it is known, else null. */
        public Boolean on(Graph graph, int steps) {
            for (; open == null && steps > 0; steps--) {
                Long at = queue.poll();
                if (at == null) {
                    end(false);
                    break;
                }
                Boolean answer = memo.get(at);
                if (at == home || answer != null && answer || seen.size() > limit) {
                    end(true);
                    break;
                }
                graph.forEachEdge(at, (to, length, dive) -> {
                    if (seen.add(to)) {
                        queue.add(to);
                    }
                });
            }
            return open;
        }

        private void end(boolean answer) {
            open = answer;
            for (Long n : seen) {
                memo.put(n, answer);
            }
        }
    }
}
