package tremor.core.lair;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import tremor.core.math.SeedMix;

/**
 * The shape of a lair in the world ({@code tremor.lair.WorldLairs}), plain Java, the same for the same seed and sizes
 * on the server that carves it and on the client that draws its veins: a torn mouth in the ground, a long ragged
 * descent, and under it a string of caves joined by winding passages, each cave deeper than the one before, the last
 * the deepest and the largest: the heart's. Tremors sleep under the caves' floors; veins run from the heart through
 * every passage to every one of them; a few dead-end pockets off the passages hold what the creature swallowed.
 * Everything is in blocks relative to the mouth: {@code (0, 0, 0)} is the first air over the ground at its middle.
 */
public final class LairShape {
    /** The air over the mouth is cleared this far up (blocks): a bush or a ledge over it goes. */
    public static final int MOUTH_CLEAR = 5;
    /** The mouth's bowl is this deep where the descent comes up into it, about, and at most. */
    static final int BOWL = 4, BOWL_MOST = 6;
    /** Of the cells of {@link #air}: the heart's cave, which closes by its own order (it squeezes in on its door). */
    public static final int HEART = -1;

    /** One cave: a ragged round room, its floor rising toward the rim, the wall bending over into a low dome. */
    public static final class Chamber {
        /** Its middle column and the first air over the floor there. */
        public final int x, y, z;
        public final int radius, height;
        /** The heart's cave: the last, the deepest, the largest. */
        public final boolean heart;
        /** The points of {@link LairShape#route} that lie in it, the first and the last. */
        public int first = -1, last = -1;
        private final double[] amp = new double[4], phase = new double[4];
        private final int reach, span;
        private final int[] floor, ceiling;

        Chamber(long seed, int x, int y, int z, int radius, int height, boolean heart) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
            this.height = height;
            this.heart = heart;
            Random random = new Random(seed);
            for (int i = 0; i < amp.length; i++) {
                amp[i] = 0.4 + random.nextDouble();
                phase[i] = random.nextDouble() * 2 * Math.PI;
            }
            reach = radius + 1;
            span = 2 * reach + 1;
            floor = new int[span * span];
            ceiling = new int[span * span];
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    double r = Math.hypot(dx, dz), q = r / rim(Math.atan2(dz, dx));
                    double a = random.nextDouble(), b = random.nextDouble();
                    int i = (dx + reach) * span + dz + reach;
                    floor[i] = ceiling[i] = y;
                    if (q < 1) {
                        int f = r < 3.5 ? 0 : (int) Math.round(2.2 * q * q * q + (a - 0.5) * 0.9);
                        floor[i] = y + f;
                        ceiling[i] = y + Math.max(f + 1, (int) Math.round(height * Math.sqrt(1 - q * q) * (0.85 + 0.3 * b)));
                    }
                }
            }
            // No step of the floor more than a block over a neighbour's: all of it is walked from the middle.
            for (boolean changed = true; changed; ) {
                changed = false;
                for (int i = 0; i < floor.length; i++) {
                    if (ceiling[i] <= floor[i]) {
                        continue;
                    }
                    for (int n : new int[]{i - span, i + span, i - 1, i + 1}) {
                        if (n >= 0 && n < floor.length && ceiling[n] > floor[n] && floor[i] > floor[n] + 1) {
                            floor[i] = floor[n] + 1;
                            changed = true;
                        }
                    }
                }
            }
        }

        /** How far its rim lies from its middle the way of angle {@code a} (radians): ragged, by a few waves. */
        public double rim(double a) {
            double sum = 0, most = 0;
            for (int i = 0; i < amp.length; i++) {
                sum += amp[i] * Math.sin((i + 2) * a + phase[i]);
                most += amp[i];
            }
            return radius * (0.8 + 0.2 * (0.5 + 0.5 * sum / most));
        }

        private int index(int ax, int az) {
            int dx = ax - x, dz = az - z;
            return Math.abs(dx) <= reach && Math.abs(dz) <= reach ? (dx + reach) * span + dz + reach : -1;
        }

        /** The first air over the floor of column {@code (ax, az)}; its middle's where the cave has none. */
        public int floorAt(int ax, int az) {
            int i = index(ax, az);
            return i < 0 ? y : floor[i];
        }

        /** The first solid cell over the air of column {@code (ax, az)}: the dome; equal to the floor where there is no air. */
        public int ceilingAt(int ax, int az) {
            int i = index(ax, az);
            return i < 0 ? y : ceiling[i];
        }

        /** Whether the cell is of this cave's air. */
        public boolean has(int ax, int ay, int az) {
            int i = index(ax, az);
            return i >= 0 && ay >= floor[i] && ay < ceiling[i];
        }

        /** Whether column {@code (ax, az)} has air of this cave. */
        public boolean over(int ax, int az) {
            int i = index(ax, az);
            return i >= 0 && ceiling[i] > floor[i];
        }

        /** Whether {@code (ax, az)} lies within {@code share} of the way from its middle to its rim. */
        public boolean within(double ax, double az, double share) {
            double dx = ax - x, dz = az - z;
            return Math.hypot(dx, dz) < share * rim(Math.atan2(dz, dx));
        }
    }

    /**
     * A vein: a line wandering over the floor (or up over the dome) from the heart's side to a sleeper's, as its
     * points {@code {x, y, z}} half a block apart or so: x and z in blocks, y the floor's (the dome's) height thereabout.
     * It grows out of {@link #parent} at that strand's point {@link #at} (none: out of the heart's socket).
     */
    public static final class Strand {
        public final List<double[]> points = new ArrayList<>();
        public final boolean dome;
        public final int parent, at;
        /** How thick it is at its first point and at its last (texels). */
        public final double from, to;

        Strand(boolean dome, int parent, int at, double from, double to) {
            this.dome = dome;
            this.parent = parent;
            this.at = at;
            this.from = from;
            this.to = to;
        }

        void add(double x, double y, double z) {
            points.add(new double[]{x, y, z});
        }
    }

    /** The caves from the mouth inward; the last is the heart's. */
    public final List<Chamber> chambers = new ArrayList<>();
    public final Chamber heart;
    /** Where the heart stands {x, y, z}: two blocks over the floor in the middle of its cave, on its socket's stalk. */
    public final int[] heartAt;
    /** The sleepers' places {x, y, z, cave}: y the first air over the floor there, cave the index of {@link #chambers}. */
    public final List<int[]> sleepers = new ArrayList<>();
    /** The cells {x, y, z} of the socket the heart stands on: its stalk first (two cells, the lower first), then its mound. */
    public final List<int[]> socket = new ArrayList<>();
    /**
     * The way out {x, y, z}, a point a block: from the heart's cave through every passage and cave and up the descent
     * to the meadow by the mouth. The closing follows it.
     */
    public final List<double[]> route = new ArrayList<>();
    /** The first point of {@link #route} outside the heart's cave, and the first of the descent. */
    public final int foot, descent;
    /** The point of {@link #route} at the bottom of the mouth's bowl: the last of the tunnel. */
    private int bottom;
    /**
     * All the air of the lair, each cell (packed by {@link #key}) with the point of {@link #route} it closes with
     * ({@link #HEART}: of the heart's cave, which stays open).
     */
    public final Map<Long, Integer> air = new HashMap<>();
    /** The veins, each after the one it grows out of. */
    public final List<Strand> veins = new ArrayList<>();
    /** Where a cache lies {x, y, z}: on the floor at the far end of a dead-end pocket off a passage. */
    public final List<int[]> caches = new ArrayList<>();
    /** The least and the most of the air's cells either way: {x, y, z}. */
    public final int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE},
            max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};

    /**
     * @param chamberCount how many caves, the heart's among them (two at least)
     * @param sleeperCount how many sleep round the heart
     * @param sentryCount  how many sleep in each of the other caves
     * @param cacheCount   how many pockets with a cache
     */
    public LairShape(long seed, int chamberCount, int sleeperCount, int sentryCount, int cacheCount) {
        Random random = new Random(SeedMix.of(seed, 0x1A13));
        place(random, seed, Math.max(2, chamberCount));
        heart = chambers.get(chambers.size() - 1);
        heartAt = new int[]{heart.x, heart.y + 2, heart.z};
        route.add(new double[]{heart.x, heart.y, heart.z});
        int foot = 0, descent = 0;
        for (int i = chambers.size() - 1; i >= 0; i--) {
            int left = leg(random, chambers.get(i), i > 0 ? chambers.get(i - 1) : null);
            foot = i == chambers.size() - 1 ? left : foot;
            descent = left;
        }
        this.foot = foot;
        this.descent = descent;
        carve(random, seed);
        pockets(random, cacheCount);
        level();
        sleepers(random, sleeperCount, sentryCount);
        socket(random);
        veins(random);
        for (long k : air.keySet()) {
            int[] c = cell(k);
            for (int i = 0; i < 3; i++) {
                min[i] = Math.min(min[i], c[i]);
                max[i] = Math.max(max[i], c[i]);
            }
        }
    }

    // ---- where the caves lie ----

    /** The caves in a meandering string from the mouth: each some way on from the one before, turned aside, deeper. */
    private void place(Random random, long seed, int count) {
        double way = random.nextDouble() * 2 * Math.PI;
        int side = random.nextBoolean() ? 1 : -1;
        for (int i = 0; i < count; i++) {
            boolean last = i == count - 1;
            // The heart's cave far roomier (the owner, 2026-11-22): it was 13 to 15 across, 9 to 11 high.
            int radius = last ? 18 + random.nextInt(3) : 7 + random.nextInt(4);
            int height = last ? 12 + random.nextInt(3) : 5 + random.nextInt(3);
            Chamber prev = i == 0 ? null : chambers.get(i - 1);
            int px = prev == null ? 0 : prev.x, pz = prev == null ? 0 : prev.z;
            double d = prev == null ? radius + 38 + random.nextInt(6) : prev.radius + radius + 14 + random.nextInt(10);
            int y = prev == null ? -(27 + random.nextInt(5)) : prev.y - 3 - random.nextInt(4) - (last ? 4 : 0);
            double a = way;
            int x = 0, z = 0;
            for (int t = 0; t < 24; t++) {
                if (random.nextDouble() < 0.7) {
                    side = -side; // mostly the other way than the last turn: a meander, not a coil
                }
                a = way + (prev == null ? 0 : side * (0.6 + 0.75 * random.nextDouble()));
                x = px + (int) Math.round(d * Math.cos(a));
                z = pz + (int) Math.round(d * Math.sin(a));
                if (clear(x, z, radius, i)) {
                    break;
                }
            }
            way = a;
            chambers.add(new Chamber(SeedMix.of(seed, 0x6A1 + i), x, y, z, radius, height, last));
        }
    }

    /** Whether a cave of {@code radius} at {@code (x, z)} keeps off the caves before it and off the descent. */
    private boolean clear(int x, int z, int radius, int count) {
        for (int j = 0; j < count; j++) {
            Chamber c = chambers.get(j);
            if (Math.hypot(x - c.x, z - c.z) < c.radius + radius + 10) {
                return false;
            }
        }
        if (count > 0) {
            // The descent runs from the mouth to the first cave: off that line too.
            Chamber c = chambers.get(0);
            double t = Math.max(0, Math.min(1, (x * c.x + z * c.z) / (double) Math.max(1, c.x * c.x + c.z * c.z)));
            return Math.hypot(x - t * c.x, z - t * c.z) >= radius + 12;
        }
        return true;
    }

    // ---- the way ----

    /**
     * The way on from the middle of {@code from} (the route's last point) to the middle of {@code to}, or, with none,
     * up to the mouth: across the cave's floor, then a winding passage that climbs to the next cave's rim (the
     * descent: steeply, every step one a runner can jump). Returns its first point outside {@code from}.
     */
    private int leg(Random random, Chamber from, Chamber to) {
        double[] p = route.get(route.size() - 1);
        double x = p[0], y = p[1], z = p[2];
        double tx = to == null ? 0 : to.x, tz = to == null ? 0 : to.z;
        double phase = random.nextDouble() * 2 * Math.PI, wave = 13 + 8 * random.nextDouble();
        double wind = to == null ? 1.15 : 0.55 + 0.45 * random.nextDouble();
        double goal = to == null ? -BOWL : to.y + 2;
        int left = -1;
        if (from.first < 0) {
            from.first = route.size() - 1;
        }
        for (int k = 0; k < 400; k++) {
            double dist = Math.hypot(tx - x, tz - z);
            if (to != null ? to.within(x, z, 0.5) : dist < 1.2) {
                break;
            }
            double env = Math.max(0, Math.min(1, Math.min(k / 5.0, (dist - (to == null ? 3 : to.radius)) / 6)));
            double a = Math.atan2(tz - z, tx - x) + wind * env * Math.sin(2 * Math.PI * k / wave + phase);
            x += Math.cos(a);
            z += Math.sin(a);
            int cx = (int) Math.round(x), cz = (int) Math.round(z);
            // Over a cave's air the way keeps to its floor (a step at a time): climbing on its own there, it came
            // to hang a block or two over the floor beside it, and the way out was cut.
            if (from.over(cx, cz)) {
                y += Math.max(-1, Math.min(1, from.floorAt(cx, cz) - y));
                from.last = route.size();
            } else if (to != null && to.over(cx, cz)) {
                y += Math.max(-1, Math.min(1, to.floorAt(cx, cz) - y));
                to.first = to.first < 0 ? route.size() : to.first;
            } else {
                double steps = Math.max(1, (dist - (to == null ? 0 : to.radius * 0.9)) / (to == null ? 0.7 : 0.8));
                double dy = (goal - y) / steps;
                dy = to == null ? Math.max(0.3, Math.min(0.85, dy)) : Math.max(-0.5, Math.min(0.5, dy));
                y += dy + (random.nextDouble() - 0.5) * 0.25;
                if (to == null) {
                    y = Math.min(y, -2); // the bowl is two deep at the least
                }
                left = left < 0 ? route.size() : left;
            }
            route.add(new double[]{x, y, z});
        }
        if (to != null) {
            for (int k = 0; k < 40 && Math.hypot(to.x - x, to.z - z) > 0.9; k++) {
                double a = Math.atan2(to.z - z, to.x - x) + (random.nextDouble() - 0.5) * 0.4;
                x += Math.cos(a);
                z += Math.sin(a);
                y += Math.max(-1, Math.min(1, to.floorAt((int) Math.round(x), (int) Math.round(z)) - y));
                to.first = to.first < 0 ? route.size() : to.first;
                route.add(new double[]{x, y, z});
            }
            to.last = route.size() - 1;
        }
        if (to == null) {
            // The last of the way: up the bowl's side the way the tunnel ran, a block a step, and out on the meadow.
            bottom = route.size() - 1;
            double[] before = route.get(Math.max(0, bottom - 3));
            double tear = Math.atan2(z - before[2], x - before[0]);
            for (int i = 0; i < 12 && y < 0; i++) {
                x += Math.cos(tear);
                z += Math.sin(tear);
                y = Math.min(0, y + 1);
                tear += (random.nextDouble() - 0.5) * 0.7; // never a straight cut up the bowl's side
                route.add(new double[]{x, y, z});
            }
            route.add(new double[]{x + 2 * Math.cos(tear), 0, z + 2 * Math.sin(tear)});
        }
        return left < 0 ? route.size() - 1 : left;
    }

    // ---- the air ----

    private void carve(Random random, long seed) {
        for (Chamber c : chambers) {
            for (int ax = c.x - c.reach; ax <= c.x + c.reach; ax++) {
                for (int az = c.z - c.reach; az <= c.z + c.reach; az++) {
                    int level = c.heart ? HEART : nearest(ax, az, c.first, c.last);
                    for (int y = c.floorAt(ax, az); y < c.ceilingAt(ax, az); y++) {
                        air.put(key(ax, y, az), level);
                    }
                }
            }
        }
        double p1 = random.nextDouble() * 2 * Math.PI, p2 = random.nextDouble() * 2 * Math.PI;
        for (int i = 0; i < route.size() - 1; i++) { // but the last: it lies out on the meadow
            double[] p = route.get(i);
            if (deep(p[0], p[2])) {
                continue; // well inside a cave: its own floor and dome stand
            }
            // Never under a block and a half: narrower, the floors of two steps no longer meet and the way breaks.
            double radius = Math.max(1.5, (i >= descent ? 1.65 : 1.85) + 0.3 * Math.sin(i * 0.37 + p1)
                    + 0.2 * Math.sin(i * 0.13 + p2));
            // The way's own air before its foot is the heart's cave's (its doorway): it closes with the cave.
            int level = i < foot ? HEART : i;
            ball(level, p[0], p[1], p[2], radius + 0.25 * random.nextDouble(), i);
            if (i + 2 < route.size()) {
                double[] n = route.get(i + 1);
                ball(level, (p[0] + n[0]) / 2, (p[1] + n[1]) / 2, (p[2] + n[2]) / 2, radius + 0.25 * random.nextDouble(), i);
            }
        }
        bowl(new Random(SeedMix.of(seed, 0xB0)));
    }

    /**
     * No floor two or more over the floor beside it, where a runner can walk into it: where two stretches of the way
     * meet at a bend as it climbs, or a passage meets its cave's floor, each column's floor was its own nearest point's
     * and the step between came to be two (a runner going out ran into it and was stopped dead). The higher floor is
     * dug down a block at a time till the step is one, and so on round it; a step up from the low edge of a passage,
     * two high, gets the room to jump. The bowl's own ragged steps stand (and the stair up its side). A score of cells a lair, none taken away.
     */
    /** The bowl's reach about the mouth, across and down. */
    private static final int MOUTH = BOWL_MOST + 6;

    private void level() {
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (boolean dug = true; dug; ) {
            dug = false;
            for (long k : new ArrayList<>(air.keySet())) {
                int[] c = cell(k);
                int x = c[0], y = c[1], z = c[2];
                if (air(x, y - 1, z) || !air(x, y + 1, z) || y >= -BOWL_MOST && x * x + z * z < MOUTH * MOUTH) {
                    continue; // not a floor with room to stand, or in the mouth's bowl
                }
                int run = 2;
                while (air(x, y + run, z)) {
                    run++;
                }
                for (int[] d : sides) {
                    int nx = x + d[0], nz = z + d[1], up = 0;
                    while (up < run && !air(nx, y + up, nz)) {
                        up++;
                    }
                    if (up >= 2 && up < run) {
                        air.put(key(nx, y + up - 1, nz), air.get(key(nx, y + up, nz)));
                        dug = true;
                    } else if (up == 1 && run == 2 && air(nx, y + 2, nz) && !air(x, y + 3, z)) {
                        // A step up from a floor with no room to jump (the low edge of a passage): room over it.
                        air.put(key(x, y + 2, z), air.get(k));
                        dug = true;
                        break;
                    }
                }
            }
        }
    }

    private boolean deep(double x, double z) {
        for (Chamber c : chambers) {
            if (c.within(x, z, 0.75)) {
                return true;
            }
        }
        return false;
    }

    /** The point of the route from {@code first} to {@code last} nearest column {@code (ax, az)}. */
    private int nearest(int ax, int az, int first, int last) {
        int best = first;
        double bestD = Double.MAX_VALUE;
        for (int i = first; i <= last; i++) {
            double[] p = route.get(i);
            double d = (p[0] - ax) * (p[0] - ax) + (p[2] - az) * (p[2] - az);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /**
     * Air round the floor point {@code x, y, z}: a ball of its own size over it, a little higher than wide, cut off
     * flat at the floor. With {@code point} (not -1) the floor of each column is that of the way's point nearest it
     * among those round {@code point}, so the way is level across and climbs by whole steps of one block: cut at each
     * ball's own floor, a wide ball's low floor ran on under the narrower ones after it and left a step of two.
     */
    private void ball(int level, double x, double y, double z, double r, int point) {
        int own = (int) Math.round(y);
        double cy = own + 1.4;
        for (int dx = (int) Math.floor(x - r); dx <= (int) Math.ceil(x + r); dx++) {
            for (int dz = (int) Math.floor(z - r); dz <= (int) Math.ceil(z + r); dz++) {
                int floor = own;
                if (point >= 0) {
                    double least = Double.MAX_VALUE;
                    for (int k = Math.max(0, point - 3); k <= Math.min(route.size() - 1, point + 3); k++) {
                        double[] p = route.get(k);
                        double d = sq(p[0] - dx) + sq(p[2] - dz);
                        if (d < least) {
                            least = d;
                            floor = (int) Math.round(p[1]);
                        }
                    }
                }
                for (int dy = floor; dy <= (int) Math.ceil(cy + r + 1); dy++) {
                    double ex = dx - x, ey = Math.max(dy, own) + 0.5 - cy, ez = dz - z; // cell middles against the point
                    if (ex * ex + 0.8 * ey * ey + ez * ez <= r * r) {
                        air.putIfAbsent(key(dx, dy, dz), level);
                    }
                }
            }
        }
    }

    /**
     * The mouth: a torn bowl in the ground where the descent comes up, lobed and drawn out the way the tunnel runs,
     * its sides stepping down raggedly. (The last of the way, up its side and out, is the way's: its steps stand
     * in the bowl.)
     */
    private void bowl(Random random) {
        int top = bottom;
        double[] end = route.get(top), before = route.get(Math.max(0, top - 3));
        int depth = Math.max(3, Math.min(BOWL_MOST, (int) Math.round(-end[1])));
        double tear = Math.atan2(end[2] - before[2], end[0] - before[0]);
        double[] amp = new double[3], phase = new double[3];
        for (int i = 0; i < 3; i++) {
            amp[i] = 0.4 + random.nextDouble();
            phase[i] = random.nextDouble() * 2 * Math.PI;
        }
        int reach = depth + 6;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                double g = random.nextDouble(), q = Math.hypot(dx, dz) / lip(Math.atan2(dz, dx), depth, tear, amp, phase);
                if (q < 1) {
                    int low = -(int) Math.round(depth * Math.pow(1 - q, 0.85) + (g - 0.5) * 0.9);
                    // Never under the way out where it climbs the bowl: a pit beside a step would cut it.
                    for (int i = top; i < route.size() - 1; i++) {
                        double[] p = route.get(i);
                        if (sq(p[0] - dx) + sq(p[2] - dz) < 4.5) {
                            low = Math.max(low, (int) Math.round(p[1]));
                        }
                    }
                    for (int yy = low; yy <= MOUTH_CLEAR && low < 0; yy++) {
                        air.putIfAbsent(key(dx, yy, dz), top);
                    }
                }
            }
        }
    }

    /** How far the bowl's lip lies from the mouth's middle the way of angle {@code a}. */
    private static double lip(double a, int depth, double tear, double[] amp, double[] phase) {
        double sum = 0, most = 0;
        for (int i = 0; i < amp.length; i++) {
            sum += amp[i] * Math.sin((i + 2) * a + phase[i]);
            most += amp[i];
        }
        return (depth + 1.8) * (0.78 + 0.22 * sum / most) * (1 + 0.25 * Math.cos(2 * (a - tear)));
    }

    /**
     * Dead-end pockets off the passages between the caves: a short side tunnel to a small ragged room, a cache at its
     * far end. Each closes with the point of the way it opens off.
     */
    private void pockets(Random random, int count) {
        for (int n = 0, tries = 0; n < count && tries < 60; tries++) {
            int i = foot + random.nextInt(Math.max(1, descent - foot));
            double[] p = route.get(i), q = route.get(Math.min(route.size() - 1, i + 1));
            if (inCave(p[0], p[2], 1.25) || inCave(q[0], q[2], 1.25)) {
                continue;
            }
            double b = Math.atan2(q[2] - p[2], q[0] - p[0]) + (random.nextBoolean() ? 1 : -1) * (Math.PI / 2
                    + (random.nextDouble() - 0.5) * 0.7);
            int length = 5 + random.nextInt(4);
            double radius = 2.5 + 0.8 * random.nextDouble(), bend = (random.nextDouble() - 0.5) * 0.36;
            // It bends as it goes: walked out first, to know where its room comes to lie.
            double[][] steps = new double[length][];
            double x = p[0], y = p[1], z = p[2], a = b;
            for (int k = 0; k < length; k++) {
                x += Math.cos(a);
                z += Math.sin(a);
                y += (random.nextDouble() - 0.5) * 0.5;
                a += bend + (random.nextDouble() - 0.5) * 0.3;
                steps[k] = new double[]{x, y, z, 1.5 + 0.25 * random.nextDouble()};
            }
            double ex = x + radius * Math.cos(a), ez = z + radius * Math.sin(a);
            if (!lonely(ex, y, ez, radius + 4, i)) {
                continue;
            }
            for (double[] step : steps) {
                ball(i, step[0], step[1], step[2], step[3], -1);
            }
            b = a;
            int fy = (int) Math.round(y);
            for (int k = 0; k < 4; k++) { // the room: a few balls on one floor, each a little aside
                double ox = (random.nextDouble() - 0.5) * 1.6, oz = (random.nextDouble() - 0.5) * 1.6;
                ball(i, ex + ox, fy, ez + oz, radius * (0.75 + 0.25 * random.nextDouble()), -1);
            }
            int cx = (int) Math.round(ex + 0.5 * radius * Math.cos(b)), cz = (int) Math.round(ez + 0.5 * radius * Math.sin(b));
            int floor = floorNear(cx, fy + 1, cz);
            if (floor != Integer.MIN_VALUE) {
                caches.add(new int[]{cx, floor, cz});
                n++;
            }
        }
    }

    private boolean inCave(double x, double z, double share) {
        for (Chamber c : chambers) {
            if (c.within(x, z, share)) {
                return true;
            }
        }
        return false;
    }

    /** Whether nothing of the lair but the way near point {@code i} lies within {@code d} of {@code (x, y, z)}. */
    private boolean lonely(double x, double y, double z, double d, int i) {
        for (int j = 0; j < route.size(); j++) {
            double[] p = route.get(j);
            if (Math.abs(j - i) > 6 && sq(p[0] - x) + sq(p[1] - y) + sq(p[2] - z) < sq(d + 2)) {
                return false;
            }
        }
        for (Chamber c : chambers) {
            if (Math.hypot(c.x - x, c.z - z) < c.radius + d && Math.abs(c.y + c.height / 2.0 - y) < c.height + d) {
                return false;
            }
        }
        for (int[] c : caches) {
            if (sq(c[0] - x) + sq(c[1] - y) + sq(c[2] - z) < sq(2 * d)) {
                return false;
            }
        }
        return true;
    }

    // ---- who sleeps where ----

    private void sleepers(Random random, int round, int each) {
        // Round the heart, each at its own distance, never in a row.
        double turn = random.nextDouble() * 2 * Math.PI;
        int hi = chambers.size() - 1;
        for (int s = 0; s < round; s++) {
            double a = turn + 2 * Math.PI * s / round + (random.nextDouble() - 0.5) * 0.6;
            double d = Math.max(4.6, heart.rim(a) * (0.5 + 0.18 * random.nextDouble()));
            int x = heart.x + (int) Math.round(d * Math.cos(a)), z = heart.z + (int) Math.round(d * Math.sin(a));
            sleepers.add(new int[]{x, floorNear(x, heart.floorAt(x, z), z), z, hi});
        }
        // In the other caves: beside the way through, a few blocks off it, on either side in turn.
        for (int ci = 0; ci < hi; ci++) {
            Chamber c = chambers.get(ci);
            for (int s = 0; s < each; s++) {
                int i = c.first + (int) Math.round((c.last - c.first) * (s + 0.5 + (random.nextDouble() - 0.5) * 0.5) / each);
                i = Math.max(1, Math.min(route.size() - 2, i));
                double[] p = route.get(i), a = route.get(i - 1), b = route.get(i + 1);
                double tx = b[0] - a[0], tz = b[2] - a[2], t = Math.max(1e-3, Math.hypot(tx, tz));
                int x = c.x, z = c.z;
                for (double off = 2.5 + 2 * random.nextDouble(); off > 0; off -= 0.5) {
                    double o = (s % 2 == 0 ? off : -off);
                    x = (int) Math.round(p[0] - tz / t * o);
                    z = (int) Math.round(p[2] + tx / t * o);
                    if (c.within(x, z, 0.72) && c.ceilingAt(x, z) - c.floorAt(x, z) >= 2) {
                        break;
                    }
                }
                sleepers.add(new int[]{x, floorNear(x, c.floorAt(x, z), z), z, ci}); // the way may have cut the floor a step lower
            }
        }
    }

    /**
     * The socket: a low ragged mound of blocks on the floor in the middle of the heart's cave, a stalk of two blocks
     * up out of it (the first two cells, the lower first) with the heart on top, a few shoulders of the mound round
     * the stalk's upper block; nothing beside the heart or over it, so that it is seen from all round the cave.
     */
    private void socket(Random random) {
        int x = heart.x, y = heart.y, z = heart.z, shoulders = 0;
        socket.add(new int[]{x, y, z});
        socket.add(new int[]{x, y + 1, z});
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int ring = Math.max(Math.abs(dx), Math.abs(dz));
                boolean low = ring == 1 && random.nextDouble() < 0.85 || ring == 2 && random.nextDouble() < 0.22;
                if (low) {
                    socket.add(new int[]{x + dx, y, z + dz});
                }
                if (low && ring == 1 && shoulders < 4 && random.nextDouble() < 0.4) {
                    socket.add(new int[]{x + dx, y + 1, z + dz});
                    shoulders++;
                }
            }
        }
    }

    // ---- the veins ----

    private void veins(Random random) {
        // The trunk: out of the socket the way out goes, along it through every passage and cave, to die away a
        // little up the descent.
        Strand trunk = new Strand(false, -1, 0, 4.2, 1.6);
        double p1 = random.nextDouble() * 2 * Math.PI, p2 = random.nextDouble() * 2 * Math.PI;
        int end = Math.min(route.size() - 2, descent + 9);
        int[] trunkAt = new int[route.size()];
        for (int i = 2; i <= end; i++) {
            double[] p = route.get(i), a = route.get(i - 1), b = route.get(i + 1);
            double tx = b[0] - a[0], tz = b[2] - a[2], t = Math.max(1e-3, Math.hypot(tx, tz));
            double room = inCave(p[0], p[2], 0.8) ? 1.6 : 0.6;
            double w = room * (0.65 * Math.sin(i * 0.21 + p1) + 0.35 * Math.sin(i * 0.53 + p2)) * Math.min(1, (i - 2) / 3.0);
            trunkAt[i] = trunk.points.size();
            trunk.add(p[0] - tz / t * w, p[1], p[2] + tx / t * w);
        }
        // Eased in the caves: the way turns sharply in the middle of one; a vein does not. (Not in the passages: there
        // an eased line cuts the bends' corners into the wall.)
        for (int pass = 0; pass < 3; pass++) {
            double[][] was = new double[trunk.points.size()][];
            for (int i = 0; i < was.length; i++) {
                was[i] = trunk.points.get(i).clone();
            }
            for (int i = 2; i < was.length - 2; i++) {
                if (inCave(was[i][0], was[i][2], 0.9)) {
                    double[] q = trunk.points.get(i);
                    q[0] = (was[i - 2][0] + was[i - 1][0] + was[i][0] + was[i + 1][0] + was[i + 2][0]) / 5;
                    q[2] = (was[i - 2][2] + was[i - 1][2] + was[i][2] + was[i + 1][2] + was[i + 2][2]) / 5;
                }
            }
        }
        // And never off the floor: a point that has come to lie over the wall goes back toward the way.
        for (int i = 0; i < trunk.points.size(); i++) {
            double[] q = trunk.points.get(i), p = route.get(i + 2);
            for (int k = 0; k < 5 && floorNear((int) Math.floor(q[0] + 0.5), (int) Math.round(q[1]),
                    (int) Math.floor(q[2] + 0.5)) == Integer.MIN_VALUE; k++) {
                q[0] = (q[0] + p[0]) / 2;
                q[2] = (q[2] + p[2]) / 2;
            }
        }
        veins.add(trunk);
        int hi = chambers.size() - 1;
        List<int[]> ends = new ArrayList<>(sleepers);
        // A few veins more that go to no sleeper (marked -1): out of the socket the ways the widest gaps between the
        // sleepers' veins lie, to the wall and up it; and in each other cave two off the trunk to its wall.
        List<Double> bearings = new ArrayList<>();
        for (int[] s : sleepers) {
            if (s[3] == hi) {
                bearings.add(Math.atan2(s[2] - heart.z, s[0] - heart.x));
            }
        }
        double[] out = route.get(Math.min(route.size() - 1, 4));
        bearings.add(Math.atan2(out[2] - heart.z, out[0] - heart.x));
        for (int k = 0; k < 3; k++) {
            bearings.sort(null);
            int widest = 0;
            double gap = 0;
            for (int i = 0; i < bearings.size(); i++) {
                double g = (i + 1 < bearings.size() ? bearings.get(i + 1) : bearings.get(0) + 2 * Math.PI) - bearings.get(i);
                if (g > gap) {
                    gap = g;
                    widest = i;
                }
            }
            double a = bearings.get(widest) + gap * (0.4 + 0.2 * random.nextDouble());
            a = a > Math.PI ? a - 2 * Math.PI : a;
            bearings.add(a);
            double d = heart.rim(a) * (0.5 + 0.25 * random.nextDouble());
            ends.add(new int[]{heart.x + (int) Math.round(d * Math.cos(a)), 0, heart.z + (int) Math.round(d * Math.sin(a)), -1});
        }
        for (int ci = 0; ci < hi; ci++) {
            Chamber c = chambers.get(ci);
            for (int k = 0; k < 2; k++) {
                double a = random.nextDouble() * 2 * Math.PI, d = c.rim(a) * (0.7 + 0.2 * random.nextDouble());
                ends.add(new int[]{c.x + (int) Math.round(d * Math.cos(a)), 0, c.z + (int) Math.round(d * Math.sin(a)), -2 - ci});
            }
        }
        for (int[] s : ends) {
            if (s[3] == hi || s[3] == -1) {
                // Out of the socket to the sleeper, on past it to the wall, and up over the dome a way.
                double heading = Math.atan2(s[2] - heart.z, s[0] - heart.x);
                Strand floor = new Strand(false, -1, 0, s[3] < 0 ? 2.4 : 3.4, s[3] < 0 ? 1.4 : 1.8);
                double x = heart.x + 1.7 * Math.cos(heading), z = heart.z + 1.7 * Math.sin(heading);
                floor.add(x, heart.y, z);
                double[] at = wander(random, floor, heart, x, z, s[0], s[2], 0.5);
                double a = heading + (random.nextDouble() - 0.5) * 0.7;
                x = at[0];
                z = at[1];
                for (int guard = 0; guard < 60; guard++) {
                    double nx = x + 0.5 * Math.cos(a), nz = z + 0.5 * Math.sin(a);
                    int cx = (int) Math.round(nx), cz = (int) Math.round(nz);
                    if (heart.ceilingAt(cx, cz) <= heart.floorAt(cx, cz)) {
                        break; // past the rim: the wall
                    }
                    x = nx;
                    z = nz;
                    a += (random.nextDouble() - 0.5) * 0.3;
                    floor.add(x, heart.floorAt(cx, cz), z);
                }
                veins.add(floor);
                Strand dome = new Strand(true, veins.size() - 1, floor.points.size() - 1, 1.6, 1.0);
                double b = a + Math.PI + (random.nextBoolean() ? 0.5 : -0.5);
                dome.add(x, heart.ceilingAt((int) Math.round(x), (int) Math.round(z)), z);
                int up = 6 + random.nextInt(9);
                for (int i = 0; i < up; i++) {
                    double nx = x + 0.5 * Math.cos(b), nz = z + 0.5 * Math.sin(b);
                    int cx = (int) Math.round(nx), cz = (int) Math.round(nz);
                    if (heart.ceilingAt(cx, cz) <= heart.floorAt(cx, cz)) {
                        break;
                    }
                    x = nx;
                    z = nz;
                    b += (random.nextDouble() - 0.5) * 0.35;
                    dome.add(x, heart.ceilingAt(cx, cz), z);
                }
                if (dome.points.size() > 2) {
                    veins.add(dome);
                }
            } else {
                // Off the trunk where it passes nearest, across the cave's floor to the sleeper (or on to the wall).
                Chamber c = chambers.get(s[3] <= -2 ? -2 - s[3] : s[3]);
                int best = -1;
                double bestD = Double.MAX_VALUE;
                for (int i = Math.max(2, c.first); i <= Math.min(end, c.last); i++) {
                    double[] t = trunk.points.get(trunkAt[i]);
                    double d = sq(t[0] - s[0]) + sq(t[2] - s[2]);
                    if (d < bestD) {
                        bestD = d;
                        best = trunkAt[i];
                    }
                }
                if (best < 0) {
                    continue;
                }
                double[] t = trunk.points.get(best);
                Strand branch = new Strand(false, 0, best, s[3] < 0 ? 1.7 : 2.2, s[3] < 0 ? 1.0 : 1.3);
                branch.add(t[0], t[1], t[2]);
                wander(random, branch, c, t[0], t[2], s[0], s[2], 0.4);
                veins.add(branch);
            }
        }
    }

    /**
     * {@code strand} on from {@code (x, z)} across the floor of {@code c} to {@code (gx, gz)}, half a block a step,
     * swaying either way as it goes ({@code sway}: how far it may lean off the straight way, radians). Returns where
     * it ended {x, z}.
     */
    private static double[] wander(Random random, Strand strand, Chamber c, double x, double z, double gx, double gz,
                                   double sway) {
        double lean = 0;
        for (int guard = 0; guard < 120 && Math.hypot(gx - x, gz - z) > 0.6; guard++) {
            lean = Math.max(-sway, Math.min(sway, lean + (random.nextDouble() - 0.5) * 0.5));
            double a = Math.atan2(gz - z, gx - x) + lean * Math.min(1, Math.hypot(gx - x, gz - z) / 2);
            x += 0.5 * Math.cos(a);
            z += 0.5 * Math.sin(a);
            strand.add(x, c.floorAt((int) Math.round(x), (int) Math.round(z)), z);
        }
        return new double[]{x, z};
    }

    // ---- asked of it ----

    /** A cell packed into one long (each part within 2^19 either way). */
    public static long key(int x, int y, int z) {
        return ((long) (x & 0xFFFFF) << 40) | ((long) (y & 0xFFFFF) << 20) | (z & 0xFFFFF);
    }

    /** The cell of a {@link #key}: {x, y, z}. */
    public static int[] cell(long key) {
        return new int[]{(int) (key << 4 >> 44), (int) (key << 24 >> 44), (int) (key << 44 >> 44)};
    }

    /** Whether the cell is of the lair's air. */
    public boolean air(int x, int y, int z) {
        return air.containsKey(key(x, y, z));
    }

    /** Whether the cell is of the heart's cave's air (its doorway's too: {@link #HEART}). */
    public boolean heartAir(int x, int y, int z) {
        Integer zone = air.get(key(x, y, z));
        return zone != null && zone == HEART;
    }

    /**
     * Whether the cell is of the heart's cave's own ground: not of the lair's air, beside a cell of the heart's cave's
     * (its floor, walls and roof one block deep), which the world's side mends ({@code tremor.lair.LairMend}).
     */
    public boolean heartGround(int x, int y, int z) {
        return !air(x, y, z) && (heartAir(x + 1, y, z) || heartAir(x - 1, y, z) || heartAir(x, y + 1, z)
                || heartAir(x, y - 1, z) || heartAir(x, y, z + 1) || heartAir(x, y, z - 1));
    }

    /**
     * The first air over the floor of column {@code (x, z)} in the run of air that reaches nearest {@code y} (looked
     * for three blocks either way), or {@link Integer#MIN_VALUE} if the lair has no air there.
     */
    public int floorNear(int x, int y, int z) {
        for (int d = 0; d <= 6; d++) {
            int at = y + (d % 2 == 0 ? d / 2 : -(d + 1) / 2);
            if (air(x, at, z)) {
                while (air(x, at - 1, z)) {
                    at--;
                }
                return at;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** The first solid cell over the air of column {@code (x, z)} near {@code y}: its roof; or MIN_VALUE. */
    public int roofNear(int x, int y, int z) {
        int floor = floorNear(x, y, z);
        if (floor == Integer.MIN_VALUE) {
            return floor;
        }
        int at = floor;
        while (air(x, at, z)) {
            at++;
        }
        return at;
    }

    /** The point of the way nearest {@code (x, y, z)} (feet) and how far it is: {index, distance}. */
    public double[] nearestRoute(double x, double y, double z) {
        int best = 0;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < route.size(); i++) {
            double[] p = route.get(i);
            double d = sq(p[0] - x) + sq(p[1] - y) + sq(p[2] - z);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return new double[]{best, Math.sqrt(bestD)};
    }

    /**
     * How far along the way out {@code (x, y, z)} (feet, blocks, fractions) is: the point its cell closes with if it
     * is of the lair's air ({@link #HEART} in the heart's cave), else the nearest point of the way within
     * {@code reach}, else {@link Integer#MIN_VALUE}: not in the lair.
     */
    public int level(double x, double y, double z, double reach) {
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y + 0.1), cz = (int) Math.floor(z);
        for (int up = 0; up <= 1; up++) {
            Integer level = air.get(key(cx, cy + up, cz));
            if (level != null) {
                return level;
            }
        }
        double[] near = nearestRoute(x - 0.5, y, z - 0.5);
        return near[1] <= reach ? (int) near[0] : Integer.MIN_VALUE;
    }

    /**
     * Where the closing must come to to take someone at {@code (x, y, z)} (feet): {@link #level} on the way or within
     * {@code onWay} of it; else, off the way (in a shaft or a nook of their own), the nearest point of the way, never
     * short of its {@link #foot} (the heart's cave closes by its own order: the closing follows them from its door).
     */
    public int chased(double x, double y, double z, double onWay) {
        int at = level(x, y, z, onWay);
        if (at == HEART) {
            return HEART;
        }
        return Math.max(foot, at != Integer.MIN_VALUE ? at : (int) nearestRoute(x - 0.5, y, z - 0.5)[0]);
    }

    /**
     * Whether the lair is walked through: from the mouth to the heart, back out again (every step up one a runner
     * jumps), and to every cache. One seed in a thousand or so is not; the lair is not made of it.
     */
    public boolean passable() {
        double[] top = route.get(route.size() - 2);
        int[] mouth = {(int) Math.round(top[0]), 0, (int) Math.round(top[2])};
        int[] by = {heart.x + 3, heart.floorAt(heart.x + 3, heart.z), heart.z};
        if (!walks(mouth, by, 2) || !walks(by, mouth, 2)) {
            return false;
        }
        for (int[] cache : caches) {
            if (!walks(mouth, cache, 1)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether a walker gets from {@code from} to within {@code slack} blocks of {@code to} (cells {x, y, z}) through
     * the lair's air: a block up or three down a step, with room to stand and, stepping up, to jump.
     */
    boolean walks(int[] from, int[] to, int slack) {
        ArrayDeque<int[]> open = new ArrayDeque<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        open.add(from);
        seen.add(key(from[0], from[1], from[2]));
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!open.isEmpty()) {
            int[] c = open.poll();
            if (Math.abs(c[0] - to[0]) <= slack && Math.abs(c[2] - to[2]) <= slack && Math.abs(c[1] - to[1]) <= slack) {
                return true;
            }
            for (int[] s : sides) {
                for (int dy = 1; dy >= -3; dy--) {
                    int x = c[0] + s[0], y = c[1] + dy, z = c[2] + s[1];
                    boolean stands = air(x, y, z) && air(x, y + 1, z) && !air(x, y - 1, z);
                    boolean room = dy <= 0 ? air(x, c[1] + 1, z) : air(c[0], c[1] + 2, c[2]);
                    if (stands && room && seen.add(key(x, y, z))) {
                        open.add(new int[]{x, y, z});
                    }
                }
            }
        }
        return false;
    }

    private static double sq(double v) {
        return v * v;
    }
}
