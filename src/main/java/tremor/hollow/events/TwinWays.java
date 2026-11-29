package tremor.hollow.events;

import java.util.ArrayList;
import java.util.List;

/**
 * How a twin heart stands off its heart ({@link Twins}), what is dug for it and the count it gives. Round an obstacle:
 * on the floor at the end of a tunnel one wide and two high whose mouth a block of rock stops, seen over that block;
 * the way into the tunnel goes round the block through a passage beside it (the owner, 2026-11-28: «можно типа именно
 * препятствие в один блок и типа там дальше тоже туннель 1 на 2 блока чтоб чел мог пройти и на полу сломать»). The
 * only way now: the twin in the way's wall, the one behind a veil of flesh and the one down a straight tunnel are gone
 * (the owner, 2026-11-29: «сердце которое просто в стене убрать»; «оставить который нужно обходить»). Plain Java.
 */
public final class TwinWays {
    /** The way round's own tunnel, past its block (cells), and the steps of the way round. */
    public static final int ROUND_TUNNEL = 4, ROUND_STEPS = 7 + ROUND_TUNNEL;
    /**
     * The count: the run between them at a walk ({@value #PACE} blocks a second; a sprint is 5.6, a step up costs a
     * jump), a heart broken by hand ({@value #BREAK} s: its strength 2.5, one and a half times that), and
     * {@value #SLACK} s to see where the cord leads and turn.
     */
    public static final double PACE = 4.3, BREAK = 3.75, SLACK = 2.5;
    /**
     * The way round takes this much more (seconds): its turns in a passage a block wide, off the way, aside, on, back
     * in and on again, half a second or so each, and the look down to the twin on its floor (its film, 2026-11-28: the
     * walk round did not reach the twin before the count ran out). It was 3; now that every twin stands round an
     * obstacle, a little more (the owner, 2026-11-29: «но тогда наверное чуть доп времени надо давать»).
     */
    public static final double TURNS = 6;

    private TwinWays() {
    }

    /** The count for twins {@code steps} of walking apart, before the way round's {@link #TURNS} (seconds): 7 steps 8 s, 13 steps 10 s. */
    public static int seconds(int steps) {
        return (int) Math.ceil(steps / PACE + BREAK + SLACK);
    }

    /**
     * What the way round is, in the frame of its mouth (a cell of the heart's way): {forward, aside, up} of each cell.
     * {@code dug}: made air; {@code twin}: where the twin stands; {@code box}: the rock that must be whole for it,
     * forward 1 to {@code box[0]}, aside {@code box[1]} to {@code box[2]}; {@code steps}: the walk from the mouth to
     * where the twin is struck; {@code walk}: the cells of that walk past the mouth, in order.
     */
    public record Plan(List<int[]> dug, int[] twin, int[] box, int steps, List<int[]> walk) {
    }

    /** The way round. Plain. */
    public static Plan plan() {
        List<int[]> dug = new ArrayList<>();
        // In one cell; the block at the second, open over it at the height of the eyes; past it the tunnel, two high,
        // to the twin on its floor. Round the block: aside two from the first cell, on three, back in.
        int end = 4 + ROUND_TUNNEL;
        dug.add(new int[]{2, 0, 1});
        for (int up = 0; up <= 1; up++) {
            dug.add(new int[]{1, 0, up});
            dug.add(new int[]{1, 1, up});
            for (int f = 1; f <= 4; f++) {
                dug.add(new int[]{f, 2, up});
            }
            dug.add(new int[]{4, 1, up});
            for (int f = 3; f < end; f++) {
                dug.add(new int[]{f, 0, up});
            }
        }
        List<int[]> walk = new ArrayList<>(List.of(new int[]{1, 0, 0}, new int[]{1, 1, 0}, new int[]{1, 2, 0},
                new int[]{2, 2, 0}, new int[]{3, 2, 0}, new int[]{4, 2, 0}, new int[]{4, 1, 0}));
        for (int f = 4; f < end; f++) {
            walk.add(new int[]{f, 0, 0});
        }
        return new Plan(dug, new int[]{end, 0, 0}, new int[]{end + 1, -1, 3}, ROUND_STEPS, walk);
    }
}
