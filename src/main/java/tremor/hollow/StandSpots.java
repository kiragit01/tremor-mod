package tremor.hollow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Where a player moved back out of the hollow is put if the stored place is taken (SPEC 9: back at the place of the
 * swallowing, which somebody may have built over, or lava flowed into, since) or has no ground under it (a crater dug
 * there since): the offsets from that place tried in turn, the place itself first, then the nearest ones, a block up
 * before a block aside or down. Plain Java.
 */
public final class StandSpots {
    /**
     * Blocks tried around the place horizontally: from anywhere in a crater of the default radius (12, its rim at most
     * 15 out) out past its rim. Those within 2 come first, as they did when that was all.
     */
    public static final int RADIUS = 16;
    /** Blocks tried below the place. */
    public static final int DOWN = 1;
    /** Blocks tried above the place. */
    public static final int UP = 3;
    /** A way out this near the swallow point of a defeat (blocks either way, its crater's bottom too) is over its crater. */
    static final double OWN = 2;

    private static final List<Offset> OFFSETS = build();

    private StandSpots() {
    }

    /** An offset in blocks from the stored place. */
    public record Offset(int dx, int dy, int dz) {
    }

    /**
     * Whether a way out at {@code x, z} lies over the player's own crater: their latest event was a defeat
     * ({@code defeat}) and its swallow point, where its crater is dug, is at {@code ox, oz}. A player who lost and lived
     * comes out on its bottom, not beside it (the owner, 2026-11-28: «если игрок проиграл но выжил, то он на дне кратера
     * типа появляется по базе»); beside a drop is for another's crater or any other.
     */
    public static boolean ownCrater(boolean defeat, double ox, double oz, double x, double z) {
        return defeat && Math.abs(x - ox) <= OWN && Math.abs(z - oz) <= OWN;
    }

    /** All offsets, in the order they are tried. */
    public static List<Offset> offsets() {
        return OFFSETS;
    }

    /** The offsets on the place's own level at most {@code reach} blocks off either way, in the same order. */
    public static List<Offset> around(int reach) {
        return OFFSETS.stream().filter(o -> o.dy() == 0 && Math.abs(o.dx()) <= reach && Math.abs(o.dz()) <= reach)
                .toList();
    }

    /** How far an offset is: a block aside counts as four up, a block down as two up. */
    static int cost(Offset offset) {
        return 4 * (offset.dx() * offset.dx() + offset.dz() * offset.dz())
                + (offset.dy() >= 0 ? offset.dy() : -2 * offset.dy());
    }

    private static List<Offset> build() {
        List<Offset> offsets = new ArrayList<>();
        for (int step = 0; step <= UP + DOWN; step++) {
            int dy = step <= UP ? step : UP - step;
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                    offsets.add(new Offset(dx, dy, dz));
                }
            }
        }
        // Stable: equally far offsets keep the order above (up before down).
        offsets.sort(Comparator.comparingInt(StandSpots::cost));
        return List.copyOf(offsets);
    }
}
