package tremor.core.graph;

import java.util.HashMap;
import java.util.Map;

import tremor.core.VoxelView;
import tremor.core.math.VoxelPos;
import tremor.core.surface.Room;

/**
 * A graph as a huge tremor may go over it ({@link Room}): a node without the room it needs is no node, and no edge leads
 * to one, so its path search neither goes through a narrow passage nor ends in one (a goal in a narrow place gives a
 * partial path to the nearest place with room). The start is always a node, so that one standing in a narrow place can
 * still get out of it. Answers are kept for the life of the object: one path search, during which the terrain does not
 * change. Plain Java.
 */
public final class RoomyGraph implements Graph {
    private final Graph graph;
    private final VoxelView view;
    private final long start;
    private final int min;
    private final Map<Long, Boolean> roomy = new HashMap<>();

    /** {@code graph} over {@code view}, a search from {@code start}, nodes needing {@code min} blocks of room. */
    public RoomyGraph(Graph graph, VoxelView view, long start, int min) {
        this.graph = graph;
        this.view = view;
        this.start = start;
        this.min = min;
    }

    @Override
    public boolean isNode(long node) {
        return graph.isNode(node) && roomy(node);
    }

    @Override
    public void forEachEdge(long node, EdgeConsumer consumer) {
        graph.forEachEdge(node, (to, length, dive) -> {
            if (roomy(to)) {
                consumer.accept(to, length, dive);
            }
        });
    }

    private boolean roomy(long node) {
        return node == start || roomy.computeIfAbsent(node,
                n -> Room.roomy(view, VoxelPos.x(n), VoxelPos.y(n), VoxelPos.z(n), min));
    }
}
