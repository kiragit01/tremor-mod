package tremor.core.shape;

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
 * toward a sound ({@link Way}): over the floor, up and over steps, up walls and pillars, round corners, down off ledges
 * and into holes, never through a block nor over air, along the cells a walker would take there (a search over the
 * floor's cells, {@link #cells}) but wandering off them as a living thing does. Its way is worked out the same on the
 * server (where it is, what a cut takes) and on the clients (what they draw), over the blocks really there (what a
 * player broke or put there too), and laid anew when a block it lies on or by changes ({@link Way#holds}). The owner,
 * 2026-12-05, on a strand floating over a hole dug under it: «а не прогибается под окружение?», «а ползти по нему не
 * может?» (over a player's blocks): «да». Plain Java.
 */
public final class NestStrand {
    /** A strand's step over the faces (blocks): half a texel, as the placed vine's. */
    public static final double STEP = VineTendrils.STEP;
    /** The creeping strand's width (texels across) at the nest, far from it, and how fast it thins (blocks). */
    static final double ROOT = 4, TIP = 1.6, THIN = 7;
    /**
     * How sharply it turns toward where it heads (radians a block: softly, so it takes a turn wide, past and back), how
     * much it wanders (radians a block); it heads for the farthest cell of the walker's way it sees over the floor, at
     * most this far (blocks), swung to the side as much as this (blocks) as the floor there leaves room; up or down a
     * step's face it turns straight up or down it this sharply (radians a block), to its edge, as a walker climbs. The
     * owner, 2026-12-04: «Щупальца чтоб не так шаблоно по блокам передвигались когда куда-то тянутся, можно ли сделать
     * тоже хаотичность или чёт такое».
     */
    static final double STEER = 2.8, WANDER = 2.6, AHEAD = 3.0, SWING = 0.7, CLIMB = 12;
    /** Its way is searched this far from where it sets out at most (blocks either way), over so many cells. */
    static final int REACH = 26, CELLS = 6000;
    /** A cell of its way is passed once the strand is this near it (blocks, across). */
    static final double PASSED = 0.7;
    /**
     * Up a wall it climbs this high at most (blocks: a pillar a player stands on, the far side of a hole dug in its way),
     * and down one this deep; a step of one block up and of three down are a walker's, the rest {@link #CLIMB_COST} more
     * a block, so it keeps to the floor where that is not much farther.
     */
    static final int CLIMB_MOST = 8, DROP_MOST = 8;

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

        /**
         * Whether the ground it was laid on is as it was: every face it lies on still a block's, the room over each still
         * open. A block broken under it or put on it since (by {@code open} as the ground is now): it is to be laid anew.
         */
        public boolean holds(PathMap.Cells open) {
            VineTendrils.Walker last = null;
            for (VineTendrils.Walker w : at) {
                if (last != null && w.bx == last.bx && w.by == last.by && w.bz == last.bz && w.side == last.side) {
                    continue; // the face just looked at
                }
                last = w;
                if (open.open(w.bx, w.by, w.bz) || !open.open(w.bx + WebTexels.DX[w.side], w.by + WebTexels.DY[w.side],
                        w.bz + WebTexels.DZ[w.side])) {
                    return false;
                }
            }
            return true;
        }

        /** Blocks of way from the nest to its end. */
        public double length() {
            return (at.size() - 1) * STEP;
        }

        /**
         * How far (blocks) ways {@code a} and {@code b} lie the same from the nest: where a way laid anew over changed
         * ground parts from the one it was ({@link #holds}).
         */
        public static double same(Way a, Way b) {
            int n = Math.min(a.at.size(), b.at.size()), i = 0;
            for (; i < n; i++) {
                VineTendrils.Walker v = a.at.get(i), w = b.at.get(i);
                if (v.bx != w.bx || v.by != w.by || v.bz != w.bz || v.side != w.side || Math.abs(v.px - w.px) > 1e-6
                        || Math.abs(v.py - w.py) > 1e-6 || Math.abs(v.pz - w.pz) > 1e-6) {
                    break;
                }
            }
            return Math.max(0, i - 1) * STEP;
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
        public Way then(PathMap.Cells open, int from, int[] to, double most, long seed, double feels) {
            return then(open, from, to, most, seed, feels, java.util.Set.of());
        }

        /** The same, never onto the cells {@code avoid} ({@link #cells}: those other strands lie by). */
        public Way then(PathMap.Cells open, int from, int[] to, double most, long seed, double feels, java.util.Set<Long> avoid) {
            List<VineTendrils.Walker> kept = new ArrayList<>(at.subList(0, Math.max(1, Math.min(at.size(), from + 1))));
            creep(open, kept, to, most, seed, feels, avoid);
            return new Way(kept, open);
        }

        /**
         * The open cells it lies by (over the faces of its samples: {@link #key}), but those within {@code free} blocks of
         * the nest's middle {@code nest} (where every strand comes out of the clump) and its last {@code tip} blocks.
         */
        public java.util.Set<Long> cells(int[] nest, double free, double tip) {
            return cells(nest, free, tip, at.size() - 1);
        }

        /** The same, of its samples up to {@code last} alone (as it is kept when sent on from there), but its last {@code tip} blocks before it. */
        public java.util.Set<Long> cells(int[] nest, double free, double tip, int last) {
            java.util.Set<Long> out = new java.util.HashSet<>();
            int upTo = (int) Math.floor((Math.min(last, at.size() - 1)) - tip / STEP);
            for (int i = 0; i <= upTo && i < at.size(); i++) {
                VineTendrils.Walker w = at.get(i);
                if (Math.hypot(w.px - nest[0] - 0.5, w.pz - nest[2] - 0.5) > free) {
                    out.add(key(w.bx + WebTexels.DX[w.side], w.by + WebTexels.DY[w.side], w.bz + WebTexels.DZ[w.side]));
                }
            }
            return out;
        }

        public Way then(PathMap.Cells open, int from, int[] to, double most, long seed) {
            return then(open, from, to, most, seed, 1);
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
    public static Way out(PathMap.Cells open, int[] nest, int[] to, double most, long seed, double feels) {
        return out(open, nest, to, most, seed, feels, java.util.Set.of());
    }

    /** The same, never onto the cells {@code avoid} (those the nest's other strands lie by, {@link Way#cells}). */
    public static Way out(PathMap.Cells open, int[] nest, int[] to, double most, long seed, double feels, java.util.Set<Long> avoid) {
        VineTendrils.Walker w = VineTendrils.Walker.source(nest[0], nest[1] - 1, nest[2], 1, 0, 0);
        List<VineTendrils.Walker> at = new ArrayList<>();
        at.add(w);
        creep(open, at, to, most, seed, feels, avoid);
        return new Way(at, open);
    }

    public static Way out(PathMap.Cells open, int[] nest, int[] to, double most, long seed) {
        return out(open, nest, to, most, seed, 1);
    }

    /** {@code at} walked on from its last sample toward {@code to} until it gets there or is {@code most} long. */
    private static void creep(PathMap.Cells open, List<VineTendrils.Walker> at, int[] to, double most, long seed, double feels,
                              java.util.Set<Long> avoid) {
        VineTendrils.Walker w = at.get(at.size() - 1).copy();
        int[] from = stand(open, w.bx + WebTexels.DX[w.side], w.by + WebTexels.DY[w.side], w.bz + WebTexels.DZ[w.side]);
        List<int[]> cells = cells(open, from, to, avoid);
        if (cells.size() < 2) {
            return;
        }
        Random random = new Random(seed);
        double phase = random.nextDouble() * 100;
        int k = 1, last = cells.size() - 1, aimAt = 1;
        double s = (at.size() - 1) * STEP, begun = s;
        while (s < most && s - begun < 4 * most) {
            // On past each cell once it is passed, or once the next is no farther (heading on, it may pass by a cell).
            while (k < last && (near(cells.get(k), w, PASSED) || nearer(cells.get(k), cells.get(k + 1), w))) {
                k++;
            }
            int[] c = cells.get(k);
            double cx = c[0] + 0.5, cy = c[1], cz = c[2] + 0.5;
            if (k == last && Math.hypot(cx - w.px, cz - w.pz) < 0.25 && Math.abs(cy - w.py) < 0.6) {
                break; // there
            }
            // Heading for the farthest cell on that it sees over the floor (not from block to block), swung to the side as
            // the floor there leaves room; it steers softly, so it takes a turn wide, past and back.
            aimAt = Math.max(aimAt, k);
            while (aimAt < last && far(cells.get(aimAt + 1), w) <= AHEAD && seen(open, w, cells.get(aimAt + 1), avoid)) {
                aimAt++;
            }
            while (aimAt > k && !seen(open, w, cells.get(aimAt), avoid)) {
                aimAt--;
            }
            if (w.side != 1) {
                aimAt = k; // up a step's face, or down one: over its edge to the cell beyond, as a walker climbs
            }
            double[] aim = aimAt == last || w.side != 1 ? new double[]{cells.get(aimAt)[0] + 0.5, cells.get(aimAt)[1], cells.get(aimAt)[2] + 0.5}
                    : aside(open, cells.get(aimAt), w, avoid, feels * SWING * Math.max(-1, Math.min(1,
                    1.6 * PerlinNoise.noise(s * 0.3 + phase, phase * 0.53, 2.9))));
            VineTendrils.Walker was = avoid.isEmpty() ? null : w.copy();
            if (w.side > 1 && Math.abs(c[1] - w.py) > 0.02) {
                w.steer(0, c[1] > w.py ? 1 : -1, 0, CLIMB * STEP); // up or down a step's face to its edge, as a walker climbs
            } else {
                w.steer(aim[0] - w.px, aim[1] - w.py, aim[2] - w.pz, STEER * (2 - feels) * STEP); // angrier, straighter
                w.turn(feels * WANDER * STEP * PerlinNoise.noise(s * 0.9 + phase, phase * 0.29, 7.7));
            }
            w.move(open, STEP);
            for (int tries = 0; was != null && tries < 3 && avoid.contains(key(w.bx + WebTexels.DX[w.side],
                    w.by + WebTexels.DY[w.side], w.bz + WebTexels.DZ[w.side])); tries++) {
                w = was.copy(); // onto another strand's cell: straight at the free cell it heads for instead, harder each try
                w.steer(cx - w.px, cy - w.py, cz - w.pz, (4 + 4 * tries) * STEER * STEP);
                w.move(open, STEP);
            }
            s += STEP;
            at.add(w.copy());
        }
    }

    /** Whether the walker is this near the middle of the floor of cell {@code c} across, and on about its level. */
    private static boolean near(int[] c, VineTendrils.Walker w, double far) {
        return far(c, w) < far && level(c, w);
    }

    /** Whether the walker is about on cell {@code c}'s level: a cell under it only once down at it (a dip is gone into, never stepped over). */
    private static boolean level(int[] c, VineTendrils.Walker w) {
        return w.side == 1 && Math.abs(c[1] - w.py) < 0.05;
    }

    /** How far the walker is from the middle of the floor of cell {@code c} across. */
    private static double far(int[] c, VineTendrils.Walker w) {
        return Math.hypot(c[0] + 0.5 - w.px, c[2] + 0.5 - w.pz);
    }

    /** Whether cell {@code b} is no farther from the walker than cell {@code a} (the one before it), on about its level. */
    private static boolean nearer(int[] a, int[] b, VineTendrils.Walker w) {
        return far(b, w) <= far(a, w) && level(b, w);
    }

    /**
     * Whether the walker sees the floor of cell {@code c} over the floor: on its level, the cells straight between open
     * some 0.3 blocks either side of the line.
     */
    private static boolean seen(PathMap.Cells open, VineTendrils.Walker w, int[] c, java.util.Set<Long> avoid) {
        if (Math.abs(c[1] - w.py) > 0.6) {
            return false; // a step up or down: on to it cell by cell
        }
        double dx = c[0] + 0.5 - w.px, dz = c[2] + 0.5 - w.pz, d = Math.hypot(dx, dz);
        if (d < 1e-6) {
            return true;
        }
        double ux = dx / d, uz = dz / d;
        for (double s = 0.2; s < d; s += 0.4) {
            double x = w.px + ux * s, z = w.pz + uz * s;
            if (!open.open((int) Math.floor(x), c[1], (int) Math.floor(z))
                    || !open.open((int) Math.floor(x - uz * 0.3), c[1], (int) Math.floor(z + ux * 0.3))
                    || !open.open((int) Math.floor(x + uz * 0.3), c[1], (int) Math.floor(z - ux * 0.3))
                    || open.open((int) Math.floor(x), c[1] - 1, (int) Math.floor(z))
                    || avoid.contains(key((int) Math.floor(x), c[1], (int) Math.floor(z)))) {
                return false;
            }
        }
        return true;
    }

    /** The middle of cell {@code c}'s floor swung {@code side} blocks to the left of the walker's way to it, as far as the floor there leaves room. */
    private static double[] aside(PathMap.Cells open, int[] c, VineTendrils.Walker w, java.util.Set<Long> avoid, double side) {
        double tx = c[0] + 0.5, tz = c[2] + 0.5, dx = tx - w.px, dz = tz - w.pz, d = Math.max(1e-6, Math.hypot(dx, dz));
        for (double s = side; Math.abs(s) > 0.05; s *= 0.5) {
            double sx = tx - dz / d * s, sz = tz + dx / d * s, gx = tx - dz / d * (s + 0.3 * Math.signum(s)), gz = tz + dx / d * (s + 0.3 * Math.signum(s));
            if (open.open((int) Math.floor(sx), c[1], (int) Math.floor(sz)) && !open.open((int) Math.floor(sx), c[1] - 1, (int) Math.floor(sz))
                    && !avoid.contains(key((int) Math.floor(sx), c[1], (int) Math.floor(sz)))
                    && open.open((int) Math.floor(gx), c[1], (int) Math.floor(gz))) {
                return new double[]{sx, c[1], sz};
            }
        }
        return new double[]{tx, c[1], tz};
    }

    /** The open cell a strand lying by the open cell {@code x, y, z} stands in: down onto the floor under it ({@link #DROP_MOST} at most). */
    static int[] stand(PathMap.Cells open, int x, int y, int z) {
        for (int i = 0; i < DROP_MOST && open.open(x, y - 1, z); i++) {
            y--;
        }
        return new int[]{x, y, z};
    }

    /**
     * The cells over the floor from {@code from} to {@code to} (both open cells over a floor) as a strand creeps: to a
     * side, up a wall to its top ({@link #CLIMB_MOST} at most, room over it) or down off a ledge ({@link #DROP_MOST} at
     * most); the nearest it can get to {@code to} if it cannot get there. {@code from} first.
     */
    public static List<int[]> cells(PathMap.Cells open, int[] from, int[] to) {
        return cells(open, from, to, java.util.Set.of());
    }

    /** The same, never through the cells {@code avoid}: the nearest it can get to {@code to} past them. */
    public static List<int[]> cells(PathMap.Cells open, int[] from, int[] to, java.util.Set<Long> avoid) {
        to = stand(open, to[0], to[1], to[2]);
        Map<Long, long[]> came = new HashMap<>(); // {the cell it was come to from, the cost to it}
        java.util.PriorityQueue<long[]> queue = new java.util.PriorityQueue<>((p, q) -> p[1] != q[1] ? Long.compare(p[1], q[1])
                : Long.compare(p[2], q[2]));
        long order = 0;
        queue.add(new long[]{key(from), 0, order++});
        came.put(key(from), new long[]{Long.MIN_VALUE, 0});
        int[] best = from;
        double bestD = far(from, to);
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int done = 0;
        while (!queue.isEmpty() && done < CELLS) {
            long[] head = queue.poll();
            if (head[1] > came.get(head[0])[1]) {
                continue; // reached more cheaply since
            }
            done++;
            int[] c = unkey(head[0]);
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
                if (!open.open(x, c[1], z)) { // a step or a wall: up its face to its top, the room before it open all the way
                    int h = 1;
                    while (h <= CLIMB_MOST && !open.open(x, c[1] + h, z) && open.open(c[0], c[1] + h, c[2])) {
                        h++;
                    }
                    if (h > CLIMB_MOST || !open.open(x, c[1] + h, z) || !open.open(c[0], c[1] + h, c[2])) {
                        continue; // too high, or no room to come over its top
                    }
                    y = c[1] + h;
                } else {
                    y = c[1];
                    for (int i = 0; i < DROP_MOST && open.open(x, y - 1, z); i++) {
                        y--; // down off a ledge
                    }
                    if (open.open(x, y - 1, z)) {
                        continue; // deeper than that: not by this way
                    }
                }
                int[] n = {x, y, z};
                if (avoid.contains(key(n))) {
                    continue; // another strand lies there
                }
                int dy = Math.abs(y - c[1]), easy = y > c[1] ? 1 : 3; // a walker's step up, and down off a ledge
                long cost = head[1] + LEVEL + STEP_COST * dy + CLIMB_COST * Math.max(0, dy - easy);
                long[] was = came.get(key(n));
                if (was == null || cost < was[1]) {
                    came.put(key(n), new long[]{head[0], cost});
                    queue.add(new long[]{key(n), cost, order++});
                }
            }
        }
        List<int[]> way = new ArrayList<>();
        for (long k = key(best); k != Long.MIN_VALUE; k = came.get(k)[0]) {
            way.add(0, unkey(k));
        }
        return way;
    }

    /**
     * A step to a side costs so much on the walker's way, and so much more for each block up or down: it keeps to level
     * floor; each block of a climb past a walker's step (or a drop past three) so much more again.
     */
    static final long LEVEL = 2, STEP_COST = 1, CLIMB_COST = 2;

    private static double far(int[] a, int[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return dx * dx + 2 * dy * dy + dz * dz;
    }

    /** A cell as one number (the cells a way lies by, {@link Way#cells}). */
    public static long key(int x, int y, int z) {
        return key(new int[]{x, y, z});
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
