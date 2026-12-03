package tremor.core.shape;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import tremor.core.noise.PerlinNoise;
import tremor.core.path.PathMap;

/**
 * The strands of a lair cave's main nest ({@code tremor.core.lair.MainNest}): the lair's own vine, thin ragged pixel
 * strands lying on the faces of the rock as the placed vine's do ({@link VineTendrils}, inked texel by texel on each
 * face's grid), thick by the nest and thinning out. At rest a few curl round it on the floor ({@link #curls}). One creeps
 * toward a sound ({@link Way}): over the floor, up and over steps, round corners, down off ledges, never through a
 * block, along the cells a walker would take there (a search over the floor's cells, {@link #cells}) but wandering off
 * them as a living thing does. Its way is worked out the same on the server (where it is, what a cut takes) and on the
 * clients (what they draw), from the lair's shape alone. Plain Java.
 */
public final class NestStrand {
    /** A strand's step over the faces (blocks): half a texel, as the placed vine's. */
    public static final double STEP = VineTendrils.STEP;
    /** The creeping strand's width (texels across) at the nest, far from it, and how fast it thins (blocks). */
    static final double ROOT = 4, TIP = 1.6, THIN = 7;
    /** How sharply it turns toward the next cell of its way, and how much it wanders (radians a block). */
    static final double STEER = 5, WANDER = 2.6;
    /** Its way is searched this far from where it sets out at most (blocks either way), over so many cells. */
    static final int REACH = 26, CELLS = 6000;
    /** A cell of its way is passed once the strand is this near it (blocks, across). */
    static final double PASSED = 0.7;

    private NestStrand() {
    }

    /**
     * The way of a strand over the faces: where it lies every {@link #STEP} of it from where it set out (the nest's
     * middle), each sample a point on a face of a block.
     */
    public static final class Way {
        final List<VineTendrils.Walker> at;
        /** The cells it was walked over (its twigs turn round edges as it does). */
        private final PathMap.Cells open;

        Way(List<VineTendrils.Walker> at, PathMap.Cells open) {
            this.at = at;
            this.open = open;
        }

        public int size() {
            return at.size();
        }

        /** Blocks of way from the nest to its end. */
        public double length() {
            return (at.size() - 1) * STEP;
        }

        /** The sample at {@code arc} blocks along it (clamped to it). */
        public int index(double arc) {
            return (int) Math.max(0, Math.min(at.size() - 1, Math.round(arc / STEP)));
        }

        /** Where it lies {@code arc} blocks along: {x, y, z} on its face (from the lair's mouth). */
        public double[] point(double arc) {
            VineTendrils.Walker w = at.get(index(arc));
            return new double[]{w.px, w.py, w.pz};
        }

        /** Where it lies {@code arc} blocks along, between its samples (a thing drawn along it moves smoothly). */
        public double[] along(double arc) {
            double i = Math.max(0, Math.min(at.size() - 1, arc / STEP));
            VineTendrils.Walker a = at.get((int) Math.floor(i)), b = at.get((int) Math.ceil(i));
            double k = i - Math.floor(i);
            return new double[]{a.px + (b.px - a.px) * k, a.py + (b.py - a.py) * k, a.pz + (b.pz - a.pz) * k};
        }

        /** The face sample {@code i} lies on: {x, y, z, side}. */
        public int[] face(int i) {
            VineTendrils.Walker w = at.get(i);
            return new int[]{w.bx, w.by, w.bz, w.side};
        }

        /**
         * The least arc, no farther along than {@code upTo}, of the strand where it lies on the face of block
         * {@code x, y, z} looking along {@code side}; NaN if it does not lie there.
         */
        public double on(int x, int y, int z, int side, double upTo) {
            int n = Math.min(at.size() - 1, (int) Math.floor(upTo / STEP));
            for (int i = 0; i <= n; i++) {
                VineTendrils.Walker w = at.get(i);
                if (w.bx == x && w.by == y && w.bz == z && w.side == side) {
                    return i * STEP;
                }
            }
            return Double.NaN;
        }

        /**
         * This way up to sample {@code from}, and from there on to the cell {@code to} (the open cell over a floor), at
         * most {@code most} blocks long in all: a new sound heard while the strand is out sends it on from where its tip is.
         */
        public Way then(PathMap.Cells open, int from, int[] to, double most, long seed) {
            List<VineTendrils.Walker> kept = new ArrayList<>(at.subList(0, Math.max(1, Math.min(at.size(), from + 1))));
            creep(open, kept, to, most, seed);
            return new Way(kept, open);
        }

        /**
         * The strand's texels on the faces it lies on, each with its arc (blocks from the nest) and how far it lies
         * from the strand's middle: thick by the nest, thinning out, a short twig off it now and then.
         */
        public List<VineTendrils.Face> ink(long seed) {
            VineTendrils.Ink ink = new VineTendrils.Ink();
            Random random = new Random(seed);
            double twig = 0.8 + random.nextDouble();
            for (int i = 0; i < at.size(); i++) {
                VineTendrils.Walker w = at.get(i);
                double arc = i * STEP, across = width(arc);
                ink.at(w, w.px, w.py, w.pz, across / 2, (float) arc, (float) arc, 0,
                        0.4 + 0.6 * Math.min(1, (across - TIP) / (ROOT - TIP)));
                if (arc >= twig) {
                    twig += 0.9 + 1.6 * random.nextDouble();
                    if (random.nextDouble() < 0.6) {
                        VineTendrils.Walker t = w.copy();
                        t.turn((random.nextBoolean() ? 1 : -1) * (0.7 + 0.7 * random.nextDouble()));
                        double length = 0.15 + 0.3 * random.nextDouble(), phase = random.nextDouble() * 50;
                        for (double s = 0; s < length; s += STEP) {
                            ink.at(t, t.px, t.py, t.pz, 0.5, (float) (arc + s), (float) arc, 0, 0.4);
                            t.turn(3 * STEP * PerlinNoise.noise(s * 2 + phase, phase, 3.3));
                            t.move(open, STEP);
                        }
                    }
                }
            }
            return ink.faces();
        }
    }

    /** How wide the creeping strand is {@code arc} blocks from the nest (texels across). */
    static double width(double arc) {
        return TIP + (ROOT - TIP) * Math.exp(-arc / THIN);
    }

    /**
     * A strand out of the nest whose middle is the open cell {@code nest} (over its floor), toward the open cell
     * {@code to}, at most {@code most} blocks long: from the nest's middle over its floor, then along the way a walker
     * would take, wandering; it stops where it gets to if it cannot get there in that.
     */
    public static Way out(PathMap.Cells open, int[] nest, int[] to, double most, long seed) {
        VineTendrils.Walker w = VineTendrils.Walker.source(nest[0], nest[1] - 1, nest[2], 1, 0, 0);
        List<VineTendrils.Walker> at = new ArrayList<>();
        at.add(w);
        creep(open, at, to, most, seed);
        return new Way(at, open);
    }

    /** {@code at} walked on from its last sample toward {@code to} until it gets there or is {@code most} long. */
    private static void creep(PathMap.Cells open, List<VineTendrils.Walker> at, int[] to, double most, long seed) {
        VineTendrils.Walker w = at.get(at.size() - 1).copy();
        int[] from = stand(open, w.bx + WebTexels.DX[w.side], w.by + WebTexels.DY[w.side], w.bz + WebTexels.DZ[w.side]);
        List<int[]> cells = cells(open, from, to);
        if (cells.size() < 2) {
            return;
        }
        Random random = new Random(seed);
        double phase = random.nextDouble() * 100;
        int k = 1, last = cells.size() - 1;
        double s = (at.size() - 1) * STEP;
        while (s < most) {
            int[] c = cells.get(k);
            double cx = c[0] + 0.5, cy = c[1], cz = c[2] + 0.5;
            while (k < last && Math.hypot(cx - w.px, cz - w.pz) < PASSED && Math.abs(cy - w.py) < 1.2) {
                c = cells.get(++k);
                cx = c[0] + 0.5;
                cy = c[1];
                cz = c[2] + 0.5;
            }
            double dx = cx - w.px, dy = cy - w.py, dz = cz - w.pz;
            if (k == last && dx * dx + dy * dy + dz * dz < 0.25 * 0.25) {
                break; // there
            }
            w.steer(dx, dy, dz, STEER * STEP);
            w.turn(WANDER * STEP * PerlinNoise.noise(s * 0.9 + phase, phase * 0.29, 7.7));
            w.move(open, STEP);
            s += STEP;
            at.add(w.copy());
        }
    }

    /** The open cell a strand lying by the open cell {@code x, y, z} stands in: down onto the floor under it (4 at most). */
    static int[] stand(PathMap.Cells open, int x, int y, int z) {
        for (int i = 0; i < 4 && open.open(x, y - 1, z); i++) {
            y--;
        }
        return new int[]{x, y, z};
    }

    /**
     * The cells over the floor from {@code from} to {@code to} (both open cells over a floor) as a walker goes: to a
     * side, a block up or down to 3 down off a ledge; the nearest it can get to {@code to} if it cannot get there.
     * {@code from} first.
     */
    public static List<int[]> cells(PathMap.Cells open, int[] from, int[] to) {
        to = stand(open, to[0], to[1], to[2]);
        Map<Long, long[]> came = new HashMap<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(from);
        came.put(key(from), new long[]{Long.MIN_VALUE});
        int[] best = from;
        double bestD = far(from, to);
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty() && came.size() < CELLS) {
            int[] c = queue.poll();
            double d = far(c, to);
            if (d < bestD) {
                best = c;
                bestD = d;
            }
            if (d == 0) {
                break;
            }
            for (int[] s : sides) {
                int x = c[0] + s[0], z = c[2] + s[1], y;
                if (Math.abs(x - from[0]) > REACH || Math.abs(z - from[2]) > REACH) {
                    continue;
                }
                if (open.open(x, c[1] + 1, z) && !open.open(x, c[1], z) && open.open(c[0], c[1] + 1, c[2])) {
                    y = c[1] + 1; // a step up
                } else if (open.open(x, c[1], z)) {
                    y = c[1];
                    for (int i = 0; i < 3 && open.open(x, y - 1, z); i++) {
                        y--; // down off a ledge
                    }
                    if (open.open(x, y - 1, z)) {
                        continue; // deeper than that: not by this way
                    }
                } else {
                    continue; // a wall
                }
                int[] n = {x, y, z};
                if (came.putIfAbsent(key(n), new long[]{key(c)}) == null) {
                    queue.add(n);
                }
            }
        }
        List<int[]> way = new ArrayList<>();
        for (long k = key(best); k != Long.MIN_VALUE; k = came.get(k)[0]) {
            way.add(0, unkey(k));
        }
        return way;
    }

    private static double far(int[] a, int[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return dx * dx + 2 * dy * dy + dz * dz;
    }

    private static long key(int[] c) {
        return ((long) c[0] & 0xFFFFF) << 40 | ((long) c[1] & 0xFFFFF) << 20 | (long) c[2] & 0xFFFFF;
    }

    private static int[] unkey(long k) {
        return new int[]{(int) (k << 4 >> 44), (int) (k << 24 >> 44), (int) (k << 44 >> 44)};
    }

    /**
     * The strands curled round the nest at rest (the open cell {@code nest} its middle): a few out from under it over
     * the floor, each its own way, curling round as they go, thick by the nest and thinning, a couple of blocks long.
     */
    public static List<VineTendrils.Face> curls(PathMap.Cells open, int[] nest, long seed) {
        Random random = new Random(seed);
        VineTendrils.Ink ink = new VineTendrils.Ink();
        int n = 5 + random.nextInt(3);
        double turn = random.nextDouble() * 2 * Math.PI;
        for (int i = 0; i < n; i++) {
            VineTendrils.Walker w = VineTendrils.Walker.source(nest[0], nest[1] - 1, nest[2], 1, 0, 0);
            w.turn(turn + 2 * Math.PI * (i + 0.6 * random.nextDouble()) / n);
            double under = 0.45 + 0.3 * random.nextDouble(); // out from under the clump, unseen there
            for (double s = 0; s < under; s += STEP) {
                w.move(open, STEP);
            }
            // Bending round it, never closing into a ring (the owner, 2026-11-22, on the web's closed circles).
            double sign = random.nextBoolean() ? 1 : -1, curl = 0.45 + 0.6 * random.nextDouble();
            double length = 1.6 + 2.2 * random.nextDouble(), root = 2.4 + 1.2 * random.nextDouble();
            double phase = random.nextDouble() * 100;
            w.turn(sign * (0.5 + 0.5 * random.nextDouble()));
            for (double s = 0; s < length; s += STEP) {
                double share = s / length, across = 1 + (root - 1) * Math.pow(1 - share, 0.8);
                ink.at(w, w.px, w.py, w.pz, across / 2, (float) s, (float) s, i, 0.4 + 0.6 * (1 - share));
                // Curling tighter toward its tip, as a tendril does.
                w.turn(sign * curl * (0.4 + share) * STEP + 2.5 * STEP * PerlinNoise.noise(s * 1.1 + phase, phase, 1.9));
                w.move(open, STEP);
            }
        }
        return ink.faces();
    }
}
