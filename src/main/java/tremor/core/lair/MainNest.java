package tremor.core.lair;

import tremor.core.math.SeedMix;
import tremor.core.path.PathMap;
import tremor.core.shape.NestStrand;

/**
 * The main nest of a lair's cave (the owner, 2026-12-03: «в самый центр каждой вот это комнаты ставить по какому-то
 * "главному гнезду" в которого будет свой органически живой визуал, от которого будет отходить лоза»): one in the
 * middle of each cave on the way, none in the heart's (it keeps its heart). Its strands hear, and one creeps toward a
 * sound ({@code tremor.core.shape.NestStrand}); cut with shears, the part from the cut to its tip gives vine
 * ({@link #vine}). Plain Java: the server rules it ({@code tremor.lair.MainNests}), the clients draw it
 * ({@code tremor.client.lair.LairNests}).
 */
public final class MainNest {
    /** A strand cut off gives one vine for every this many blocks of it, and one at least if it is this long. */
    public static final double VINE_EVERY = 1.5, VINE_LEAST = 0.5;
    /** What its strand does: lies curled at rest, creeps out to a sound, lies there listening, draws back, holds a player. */
    public static final int REST = 0, OUT = 1, LIE = 2, BACK = 3, HOLD = 4;
    /** The strand creeps out this fast and draws back this fast (blocks a tick): a block a second out, half that back. */
    public static final double OUT_SPEED = 0.05, BACK_SPEED = 0.025;
    /** It is this long at most (blocks of way from the nest), and is sent on to so many sounds at most before it is back. */
    public static final double LONGEST = 20;
    public static final int LEGS = 12;

    private MainNest() {
    }

    /**
     * Where the main nest of cave {@code cave} sits {x, y, z} (from the lair's mouth): the cave's middle column, y the
     * first air over its floor there; null for the heart's cave.
     */
    public static int[] at(LairShape shape, int cave) {
        LairShape.Chamber c = shape.chambers.get(cave);
        if (c.heart) {
            return null;
        }
        int y = shape.floorNear(c.x, c.floorAt(c.x, c.z), c.z); // the way may have cut the floor a step lower there
        return new int[]{c.x, y == Integer.MIN_VALUE ? c.y : y, c.z};
    }

    /** The seed of the main nest of cave {@code cave} of the lair seeded {@code seed}: its look and its strands'. */
    public static long seed(long seed, int cave) {
        return SeedMix.of(seed, 0x4E57 + cave);
    }

    /**
     * The way of the strand of the nest at {@code at} (open cell over its floor) of seed {@code seed} over the lair's
     * {@code cells}, sent to the sounds {@code legs} in turn, each {x, y, z, the sample of the way so far it sets out
     * from} (the first from the nest's middle): as the server has it and its clients draw it.
     */
    public static NestStrand.Way way(PathMap.Cells cells, int[] at, int[] legs, long seed) {
        NestStrand.Way way = null;
        for (int k = 0; k + 3 < legs.length; k += 4) {
            int[] to = {legs[k], legs[k + 1], legs[k + 2]};
            long s = SeedMix.of(seed, 0x1E6 + k);
            way = way == null ? NestStrand.out(cells, at, to, LONGEST, s) : way.then(cells, legs[k + 3], to, LONGEST, s);
        }
        return way;
    }

    /** How many vine a strand cut off {@code length} blocks long gives: one every {@link #VINE_EVERY}, none if shorter than {@link #VINE_LEAST}. */
    public static int vine(double length) {
        return length < VINE_LEAST ? 0 : Math.max(1, (int) Math.floor(length / VINE_EVERY + 0.5));
    }
}
