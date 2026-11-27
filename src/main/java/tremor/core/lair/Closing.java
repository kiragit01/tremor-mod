package tremor.core.lair;

/**
 * How the lair in the world closes behind whoever takes its node (the owner, 2026-11-21: its start seen and gradual,
 * then a steady pressure all the way that keeps the runner pushing, surging and easing, never dull, never unfair),
 * plain Java. The node taken, it sets out {@link #SET_OUT} later and crosses the heart's cave at an even pace in
 * {@link #CROSS}, the cave squeezing in on its door meanwhile ({@link #squeeze}); at the door its own pace grows from
 * a crawl to the full over {@link #RAMP}, so the first cells of the tunnel are seen closing slowly; behind a runner on
 * the way it comes up to a gap between {@link #FAR} and {@link #NEAR} points and keeps it, the gap shrinking in surges
 * now and then and easing back, so a runner who keeps going is never reached and one who stops a few seconds is; one
 * still in the heart's cave is taken as the squeeze reaches them. Everywhere else the walls squeeze in on the way over
 * the few points before the front ({@link #layers}). The front is counted in points of the lair's way
 * ({@link LairShape#route}, about a block apart); the closing itself is {@code tremor.lair.WorldLairs}'. Every number
 * provisional.
 */
public final class Closing {
    /** It sets out this long after the node is taken (ticks), from this many points short of the heart cave's door. */
    public static final int SET_OUT = 50;
    public static final double RUN_UP = 6;
    /** It crosses those points of the heart cave's floor in this long (ticks), at an even pace: at the door it is so long after it set out. */
    public static final int CROSS = 84;
    /** Over this long from the door (ticks) its own pace grows from LEAST of the way's full pace to all of it. */
    public static final int RAMP = 80;
    public static final double LEAST = 0.12;
    /** The gap it keeps behind a runner on the way (points): this far easing, this near at a surge's height. */
    public static final double FAR = 12, NEAR = 6;
    /** Coming up to its gap it takes this share of what is left a tick, never faster than CHASE (points a tick). */
    public static final double CATCH = 0.3, CHASE = 0.42;
    /** Its pace once full, it is never farther behind its runner than this (points): one gone far by a shaft of their own is followed all the same. */
    public static final double MOST = 16;
    /** One still in the heart's cave is shut in once it is this far past the door (points). */
    public static final double SHUT_IN = 2;
    /** Its surges: two slow swells out of step, of these periods (ticks). */
    static final double SWELL = 140, SWELL2 = 223;

    private Closing() {
    }

    /** How far it is surging {@code t} ticks after it reached the door, 0 easing to 1 at its nearest; each lair its own {@code phase}. */
    public static double surge(double t, double phase) {
        double s = 0.6 * Math.sin(2 * Math.PI * t / SWELL + phase) + 0.4 * Math.sin(2 * Math.PI * t / SWELL2 + 2.3 * phase);
        return smooth(s + 0.2);
    }

    /** The gap it keeps behind a runner on the way then (points). */
    public static double gap(double t, double phase) {
        return FAR - (FAR - NEAR) * surge(t, phase);
    }

    /**
     * Its front a tick on from {@code front}: {@code t} ticks after it set out, its runner at point {@code at} of the
     * way ({@link LairShape#HEART}: still in the heart's cave), the way's own full pace there {@code pace} (points a
     * tick: slower up the descent).
     */
    public static double step(double front, int at, double t, double pace, double phase) {
        if (t < CROSS) {
            return front + RUN_UP / CROSS; // across the heart's cave, squeezing it in toward its door
        }
        t -= CROSS;
        double ramp = smooth(t / RAMP);
        double v = pace * (LEAST + (1 - LEAST) * ramp);
        if (at >= 0) {
            v = Math.max(v, Math.min(CHASE * ramp, (at - gap(t, phase) - front) * CATCH));
        }
        double next = front + v;
        return at >= 0 && ramp >= 1 ? Math.max(next, at - MOST) : next;
    }

    /**
     * Whether a front at {@code front} has a runner at point {@code at} ({@link LairShape#HEART}: in the heart's cave,
     * whose door is {@code foot}: there the squeeze takes them first, as it reaches the cell they stand in).
     */
    public static boolean caught(double front, int at, int foot) {
        return at >= 0 ? front >= at + 0.6 : front >= foot + SHUT_IN;
    }

    static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /** The heart cave's squeeze: its sides close this much before the line from its door to its middle, its dome before its floor (per block), ragged by patches of this many blocks. */
    static final double SIDES = 0.6, DOME = 0.35, PATCHES = 4.5, SPECKS = 1.2;

    /**
     * The heart's cave closes in the closing's run-up, squeezing in toward its door (the owner, 2026-11-21: from its
     * own walls, not only from the start of its tunnel, so a player sees where to run): each of its cells of air under
     * the mouth's level (keyed as {@link LairShape#key}) closes when the front passes a point of the way between
     * {@code foot - RUN_UP} (the cells farthest from the door, off to the sides and up in the dome) and {@code foot}
     * (the door's own), the edge between shut and open ragged in patches and specks. The front crosses that in
     * {@link #CROSS}, as before; a player still in the cave is caught once it is past the point of the cell they stand in.
     */
    public static java.util.Map<Long, Double> squeeze(LairShape shape, long seed) {
        double[] door = shape.route.get(shape.foot);
        double ax = shape.heart.x - door[0], az = shape.heart.z - door[2], along = Math.max(1e-6, Math.hypot(ax, az));
        java.util.Map<Long, Double> at = new java.util.HashMap<>();
        double most = 1e-6;
        for (java.util.Map.Entry<Long, Integer> e : shape.air.entrySet()) {
            int[] c = LairShape.cell(e.getKey());
            if (e.getValue() != LairShape.HEART || c[1] >= 0) {
                continue;
            }
            double dx = c[0] - door[0], dz = c[2] - door[2];
            double s = Math.hypot(dx, dz) + SIDES * Math.abs(dx * az - dz * ax) / along
                    + DOME * Math.max(0, c[1] - shape.heart.floorAt(c[0], c[2]))
                    + PATCHES * (patch(seed, c[0] / PATCHES, c[1] / PATCHES, c[2] / PATCHES) - 0.5)
                    + SPECKS * (unit(seed, c[0], c[1], c[2]) - 0.5);
            at.put(e.getKey(), Math.max(0, s));
            most = Math.max(most, s);
        }
        for (java.util.Map.Entry<Long, Double> e : at.entrySet()) {
            e.setValue(shape.foot - RUN_UP * e.getValue() / most);
        }
        return at;
    }

    /**
     * The layers: a cell by a wall or the roof closes this many points before the front's point for it, give or take
     * JAG in ragged patches; one deeper in its passage the less, its middle on the front's own point.
     * LEAD + JAG stays under the gap at a surge's height ({@link #NEAR}): a runner who keeps going is never reached by it.
     */
    public static final double LEAD = 3.5, JAG = 1.5;
    /** A cell this deep or more (blocks from any wall, the one beside it 1) is of a big hall: it closes as the avalanche. */
    public static final int DEEP = 6;
    /**
     * This share of the blocks of walls and roofs pushes out AHEAD points sooner still and up to AHEAD_MORE more, each
     * its own (the owner, 2026-11-27: «можно даже дальше чуть выдвигать некоторые блоки»), SLOW times as slowly.
     */
    public static final double AHEAD_SHARE = 1 / 20.0, AHEAD = 5, AHEAD_MORE = 4, SLOW = 2.5;

    /**
     * Everywhere but the heart's cave the closing squeezes in from the walls (the owner, 2026-11-24/26: «Стены чтобы
     * сжимались а не лавина», the cave trying to squeeze in from all sides and the squeezing catching up with the
     * runner): the cells by its walls and roof (the floor by the walls) close {@link #LEAD} points before the front
     * reaches their point, those deeper in the passage later, its middle and the middle of its floor as the front
     * passes (where a runner is caught, as before), the edge ragged in patches and specks; so the layers come on from
     * the walls inward over the few points behind the runner, and the way on stays open till the front. A cell
     * {@link #DEEP} or more from any wall (a big hall, where a squeeze would be huge: his words, there the avalanche
     * switches on) keeps its point, the front's wall of blocks; the hall's walls squeeze in round it and the two meet
     * by themselves. Now and then a block of a wall or the roof, or of the floor by a wall (never in the
     * middle of the passage, his words), pushes out {@link #AHEAD} to {@link #AHEAD} + {@link #AHEAD_MORE} points
     * sooner still and slowly: a runner too near the front sees blocks begin to come out ahead of them too. None where
     * the passage has no middle (under three blocks across or high), so they never shut anyone in. Wherever one stands
     * not by a wall, the floor's cell and the two over it (the room to stand and to jump up a step) close only as the
     * front passes: a roof coming down over a step, or the floor by its riser rising, never shuts in one still ahead of
     * the front.
     *
     * @param at   every cell the closing takes (keyed as {@link LairShape#key}) and its point, moved earlier here
     * @param open those of them open now, the ones it layers; whatever is not open counts as a wall
     * @param keep those that keep their points (the heart's cave squeezing in on its door: {@link #squeeze})
     * @return the cells that push out early and slowly
     */
    public static java.util.Set<Long> layers(java.util.Map<Long, Double> at, java.util.Set<Long> open,
            java.util.Set<Long> keep, long seed) {
        java.util.Set<Long> slow = new java.util.HashSet<>();
        if (open.isEmpty()) {
            return slow;
        }
        // On a grid over the cells' box and a cell round it (thousands of cells worked out in the tick the node is taken).
        int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE}, hi = {Integer.MIN_VALUE, Integer.MIN_VALUE,
                Integer.MIN_VALUE};
        for (long k : open) {
            int[] c = LairShape.cell(k);
            for (int i = 0; i < 3; i++) {
                lo[i] = Math.min(lo[i], c[i]);
                hi[i] = Math.max(hi[i], c[i]);
            }
        }
        int sy = hi[1] - lo[1] + 3, sz = hi[2] - lo[2] + 3;
        Grid g = new Grid(lo[0] - 1, lo[1] - 1, lo[2] - 1, sy, sz);
        byte[] depth = new byte[(hi[0] - lo[0] + 3) * sy * sz]; // 0: not open; -1: open, not reached yet
        for (long k : open) {
            depth[g.index(k)] = -1;
        }
        // How deep each open cell lies: 1 by a side wall or the roof, a block more each block in, up to a hall's DEEP
        // (beyond, never reached, a hall's middle); in that order. Not from the floor: its middle is the way a runner
        // goes on by, open till the front (his words: never in the middle of the passage), so a squeeze never shuts in
        // one still ahead of it; the floor by the walls rises.
        int[] sides = {sy * sz, -sy * sz, 1, -1, sz, -sz}; // round it, then up, then down
        int[] queue = new int[open.size()];
        int tail = 0;
        for (long k : open) {
            int i = g.index(k);
            for (int s = 0; s < 5 && depth[i] == -1; s++) {
                if (depth[i + sides[s]] == 0) {
                    depth[i] = 1;
                    queue[tail++] = i;
                }
            }
        }
        for (int head = 0; head < tail; head++) {
            int i = queue[head];
            for (int s = 0; s < 6 && depth[i] < DEEP; s++) {
                if (depth[i + sides[s]] == -1) {
                    depth[i + sides[s]] = (byte) (depth[i] + 1);
                    queue[tail++] = i + sides[s];
                }
            }
        }
        // ...and how deep its passage is there: the deepest cell up from it (the passage's middle, or a hall's), corners
        // and edges too (their sides are no deeper than they are: they look across the diagonals).
        byte[] middle = depth.clone();
        for (int head = tail - 1; head >= 0 && depth[queue[head]] > 1; head--) {
            int i = queue[head];
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int n = i + dx * sy * sz + dy * sz + dz;
                        if (depth[n] > 0 && depth[n] < depth[i] && middle[n] < middle[i]) {
                            middle[n] = middle[i];
                        }
                    }
                }
            }
        }
        // The way's air: over the floor, as high as one needs to stand on it and to jump up a step from it (the floor's
        // cell and the two over it), wherever the cell one stands in is not by a wall (a step's riser is no wall to it).
        // It closes only as the front passes: a roof coming down over a step, or the floor by its riser rising, never
        // shuts in one still ahead of the front (the owner: «так чтоб игрок мог убежать»).
        boolean[] way = new boolean[depth.length];
        for (long k : open) {
            int f = g.index(k);
            if (depth[f - sz] != 0 || depth[f + sz] == 0 || depth[f + sz] == 1) {
                continue; // not a floor, no room over it, or by a wall (it rises with the wall)
            }
            for (int u = f; u <= f + 2 * sz && depth[u] != 0; u += sz) {
                way[u] = true;
            }
        }
        for (int head = 0; head < tail; head++) {
            int i = queue[head], d = depth[i], m = Math.min(middle[i], DEEP);
            long k = g.key(i);
            Double point = d >= m || way[i] ? null : at.get(k);
            if (point == null || keep.contains(k)) {
                continue; // the passage's middle, the way's air, deep in a hall: as the front passes; the heart's cave its own
            }
            int[] c = LairShape.cell(k);
            double rag = 0.65 * patch(seed ^ 0x5A0E, c[0] / 3.5, c[1] / 3.5, c[2] / 3.5) + 0.35 * unit(seed ^ 0x5A0E, c[0], c[1], c[2]);
            double lead = (m - d) / (m - 1.0) * (LEAD + JAG * (2 * rag - 1));
            double pick = unit(seed ^ 0xA4EAD, c[0], c[1], c[2]);
            if (d == 1 && pick < AHEAD_SHARE) {
                lead += AHEAD + AHEAD_MORE * pick / AHEAD_SHARE; // by a side wall or the roof (the floor only beside a wall)
                slow.add(k);
            }
            at.put(k, point - lead);
        }
        return slow;
    }

    /** A box of cells as a plain array: {@code x0, y0, z0} its least corner, {@code sy, sz} its height and depth. */
    private record Grid(int x0, int y0, int z0, int sy, int sz) {
        int index(long key) {
            int[] c = LairShape.cell(key);
            return ((c[0] - x0) * sy + c[1] - y0) * sz + c[2] - z0;
        }

        long key(int index) {
            return LairShape.key(index / (sy * sz) + x0, index / sz % sy + y0, index % sz + z0);
        }
    }

    /** A number 0..1 of the cell's own. */
    private static double unit(long seed, int x, int y, int z) {
        return (tremor.core.math.SeedMix.of(seed ^ 0x5E2E, LairShape.key(x, y, z)) >>> 11) * 0x1.0p-53;
    }

    /** Smooth noise 0..1: the whole cells' numbers round {@code (x, y, z)} eased into each other. */
    private static double patch(long seed, double x, double y, double z) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), z0 = (int) Math.floor(z);
        double fx = smooth(x - x0), fy = smooth(y - y0), fz = smooth(z - z0), sum = 0;
        for (int c = 0; c < 8; c++) {
            int dx = c & 1, dy = c >> 1 & 1, dz = c >> 2;
            sum += unit(seed ^ 0x9A7C, x0 + dx, y0 + dy, z0 + dz) * (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy)
                    * (dz == 0 ? 1 - fz : fz);
        }
        return sum;
    }
}
