package tremor.core.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class IslandsTest {
    /** Nodes 0..9 a closed room (a line), 100.. an endless field (a line on and on). */
    private static final Graph GRAPH = new Graph() {
        @Override
        public boolean isNode(long node) {
            return node >= 0;
        }

        @Override
        public void forEachEdge(long node, EdgeConsumer consumer) {
            if (node > 0 && node != 100) {
                consumer.accept(node - 1, 1, false);
            }
            if (node != 9) {
                consumer.accept(node + 1, 1, false);
            }
        }
    };

    @Test
    void aSmallIslandIsClosedTheFieldOpen() {
        Map<Long, Boolean> memo = new HashMap<>();
        assertFalse(Islands.open(GRAPH, 4, SurfaceGraph.NO_NODE, 50, memo));
        assertEquals(10, memo.size()); // the whole room walked, remembered closed
        assertTrue(Islands.open(GRAPH, 150, SurfaceGraph.NO_NODE, 50, memo));
        assertFalse(Islands.open(GRAPH, 0, SurfaceGraph.NO_NODE, 50, memo)); // from the memo
        // A room larger than the limit counts as open (a hall); the tremor's own node is open whatever the limit.
        assertTrue(Islands.open(GRAPH, 4, SurfaceGraph.NO_NODE, 5, new HashMap<>()));
        assertTrue(Islands.open(GRAPH, 4, 7, 50, new HashMap<>()));
    }

    @Test
    void aWalkANodeAtATimeEndsAsOneWalkAtOnce() {
        Map<Long, Boolean> memo = new HashMap<>();
        Islands.Walk room = new Islands.Walk(4, SurfaceGraph.NO_NODE, 50, memo);
        int calls = 0;
        Boolean answer;
        while ((answer = room.on(GRAPH, 1)) == null) {
            calls++;
            assertTrue(memo.isEmpty(), "nothing remembered until it ends");
        }
        assertFalse(answer);
        assertEquals(10, calls); // a node a call: the room's ten
        assertEquals(10, memo.size());
        assertFalse(room.on(GRAPH, 1)); // asked again, the same
        Islands.Walk field = new Islands.Walk(150, SurfaceGraph.NO_NODE, 50, memo);
        while ((answer = field.on(GRAPH, 3)) == null) {
            assertEquals(10, memo.size());
        }
        assertTrue(answer);
        assertFalse(new Islands.Walk(0, SurfaceGraph.NO_NODE, 50, memo).on(GRAPH, 0)); // from the memo, no step
    }
}
