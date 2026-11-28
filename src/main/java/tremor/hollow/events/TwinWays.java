package tremor.hollow.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The ways a twin heart stands off its heart ({@link Twins}), which of them a hollow takes, what is dug for each and
 * the count each gives. Plain Java.
 */
public final class TwinWays {
    /**
     * The ways a twin stands off its heart, each seen from where the way to it sets out.
     * {@link #APART}: in the wall of the heart's way {@value Twins#FEWEST} to {@value Twins#MOST} steps back, the wall cut away
     * either side of it so that it stands out into the way. {@link #WALL}: in a niche off the way's last steps, a
     * veil of flesh between, the twin seen through it: the veil is broken first. {@link #ROUND}: on the floor at the
     * end of a tunnel one wide and two high whose mouth a block of rock stops, seen over that block; the way into the
     * tunnel goes round the block through a passage beside it (the owner, 2026-11-28: «можно типа именно препятствие в
     * один блок и типа там дальше тоже туннель 1 на 2 блока чтоб чел мог пройти и на полу сломать»). {@link #TUNNEL}: at the end
     * of a straight tunnel off the way.
     */
    public enum Way { APART, WALL, ROUND, TUNNEL }

    /** A tunnel is this long (cells; fewest, most); the way round's own, past its block, and the steps of the way round. */
    public static final int TUNNEL_FEWEST = 5, TUNNEL_MOST = 7, ROUND_TUNNEL = 4, ROUND_STEPS = 7 + ROUND_TUNNEL;
    /**
     * The count: the run between them at a walk ({@value #PACE} blocks a second; a sprint is 5.6, a step up costs a
     * jump), a heart broken by hand ({@value #BREAK} s: its strength 2.5, one and a half times that), and
     * {@value #SLACK} s to see where the cord leads and turn; a veil in the way {@value #VEIL} s more (its strength
     * 0.6: 0.9 s by hand, and the stop before it).
     */
    public static final double PACE = 4.3, BREAK = 3.75, SLACK = 2.5, VEIL = 2;
    /**
     * The way round takes this much more (seconds): its turns in a passage a block wide, off the way, aside, on, back
     * in and on again, half a second or so each, and the look down to the twin on its floor (its film, 2026-11-28: the
     * walk round did not reach the twin before the count ran out).
     */
    public static final double TURNS = 3;


    private TwinWays() {
    }

    /** The count for twins {@code steps} of the way apart (seconds): 7 steps 8 s, 10 steps 9 s, 13 steps 10 s; in one chamber 7 s. */
    public static int seconds(int steps) {
        return (int) Math.ceil(steps / PACE + BREAK + SLACK);
    }

    /** The ways in the order they are tried in a hollow of {@code seed}: {@code forced} first if any, the rest shuffled. */
    public static List<Way> order(long seed, Way forced) {
        List<Way> order = new ArrayList<>(List.of(Way.values()));
        Collections.shuffle(order, new java.util.Random(seed * 0x9E3779B97F4A7C15L + 0x7F4A7C15L));
        if (forced != null) {
            order.remove(forced);
            order.add(0, forced);
        }
        return order;
    }

    /**
     * What a dug way is, in the frame of its mouth (a cell of the heart's way): {forward, aside, up} of each cell.
     * {@code dug}: made air; {@code veil}: the veil's blocks; {@code twin}: where the twin stands; {@code from}: the
     * side of the twin its cord comes to (0 back toward the mouth, 1 aside); {@code box}: the rock that must be whole
     * for it, forward 1 to {@code box[0]}, aside {@code box[1]} to {@code box[2]}; {@code steps}: the walk from the
     * mouth to where the twin is struck; {@code walk}: the cells of that walk past the mouth, in order.
     */
    public record Plan(List<int[]> dug, List<int[]> veil, int[] twin, int[] box, int steps, List<int[]> walk) {
    }

    /** The plan of {@code way} (not {@link Way#APART}), a tunnel {@code length} cells long. Plain. */
    public static Plan plan(Way way, int length) {
        List<int[]> dug = new ArrayList<>(), veil = new ArrayList<>();
        switch (way) {
            case WALL -> {
                veil.add(new int[]{1, 0, 0});
                veil.add(new int[]{1, 0, 1});
                return new Plan(dug, veil, new int[]{2, 0, 1}, new int[]{3, -1, 1}, 1, List.of());
            }
            case TUNNEL -> {
                for (int f = 1; f <= length; f++) {
                    dug.add(new int[]{f, 0, 0});
                    dug.add(new int[]{f, 0, 1});
                }
                List<int[]> walk = new ArrayList<>();
                for (int f = 1; f <= length; f++) {
                    walk.add(new int[]{f, 0, 0});
                }
                return new Plan(dug, veil, new int[]{length + 1, 0, 1}, new int[]{length + 2, -1, 1}, length, walk);
            }
            default -> {
                // In one cell; the block at the second, open over it at the height of the eyes; past it the tunnel,
                // two high, to the twin on its floor. Round the block: aside two from the first cell, on three, back in.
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
                return new Plan(dug, veil, new int[]{end, 0, 0}, new int[]{end + 1, -1, 3}, ROUND_STEPS, walk);
            }
        }
    }
}
