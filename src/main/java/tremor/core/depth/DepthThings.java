package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the barrels with a player's own things stand in the lamp room ({@link DepthTunnels}): what they carried when
 * the trial last killed them waits there on their next run. Set into the room's wall at head height, across the pool
 * from the lamp's shelf and from the room's near end on, where the dark comes first: the lamp is one way, the things
 * the other, and every stack taken out is time the dark gains. A few at most ({@link #MOST}); what does not fit stays
 * in the store.
 */
public final class DepthThings {
    /** Barrels at most, and the stacks one holds. */
    public static final int MOST = 3, SLOTS = 27;

    private DepthThings() {
    }

    /** How many barrels {@code stacks} stacks take. */
    public static int barrels(int stacks) {
        return Math.min(MOST, (stacks + SLOTS - 1) / SLOTS);
    }

    /**
     * The cells of {@code count} barrels (at most {@link #MOST}), each {@code {a, b, k, side}}: the first rock out from
     * the way on the side away from the lamp's shelf, {@code side} the way along {@code a} its face looks into the room.
     */
    public static List<int[]> cells(DepthTunnels t, int count) {
        int away = t.barrel()[0] > 0 ? -1 : 1;
        List<int[]> out = new ArrayList<>();
        for (int k = DepthTunnels.ROOM_START + 1; out.size() < Math.min(count, MOST) && k < DepthTunnels.ROOM_END - 1; k++) {
            int a = away;
            while (t.kind(a, 1, k) == DepthTunnels.ROOM_AIR) {
                a += away;
            }
            out.add(new int[]{a, 1, k, -away});
        }
        return out;
    }
}
