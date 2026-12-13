package tremor.core.shape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tremor.core.noise.PerlinNoise;
import tremor.core.path.PathMap;

/**
 * The strands of a carpet of the lair's vine set down anywhere (the owner, 2026-12-01: «я думал чтобы оно именно как
 * тентакли расползалось от своего источника на ближайшие блоки»): from where it was set, on each face it lies on, strands
 * crawl out like tentacles, wandering, branching, now and then a short twig off them; thin as the lair's own vine and
 * many, long, with no thick knot where they start (2026-12-01: «хотел бы чтоб всё же не было такое очень плотное в цетре
 * лоза, типа наверное более тонкую но чтоб распростронялась да длинно так. то просто сильно отличается от лозы в логове»;
 * «типа можно тоньне но например больше жгутиков чтоб шло»): each starts a little out from the middle, its own way, two
 * texels across or so and thinning to one; over the faces as they lie: on along a floor, up a wall they meet, over an edge and down its side, never through
 * a block; up a low block's side as high as it is and over its top, up a stair's steps as it stands (the owner,
 * 2026-12-13: «текстура растянута у боковых граней, и тот же баг с лестницами»). Each strand {@link #reach} blocks
 * long at most (the client's {@code effects.vineReach}). Inked texel by texel
 * on each face's 16-texel grid as {@link SwallowBlots} lays it, ragged by each texel's own number. For each texel, how
 * far along its strand it lies from the source ({@code arc}, blocks), so it grows in and the beat runs along the strand,
 * never face by face. Where another carpet lies near (2026-12-01: «а может вообще как редстоун сделать так чтоб если лоза
 * замечала другую лозу в ближайшем радиусе то было там более крепкое сплетение грубо говоря»), a braid runs from its
 * source to the other's: two strands twisted round each other, thick, steered over the faces toward it ({@link #braid};
 * which carpets braid, {@link #braids}). Plain Java ({@code tremor.client.lair.VineCarpets} draws it).
 */
public final class VineTendrils {
    /** A strand's step over a face (blocks): half a texel, so no texel is stepped over. */
    static final double STEP = 1 / 32.0;
    /** A strand's width (texels across) at the source, and at its tip: as the lair's vine's. */
    static final double ROOT = 2.2, TIP = 1;
    /** How far a texel's own number moves a strand's edge in or out (texels). */
    private static final double RAG = 0.7;
    /** How much a strand turns as it wanders (radians a block, at most about). */
    private static final double WANDER = 3.5;
    /** A strand from the source swells from a hair to its width over this much of its way past its bare start (blocks). */
    private static final double SWELL = 0.2;
    /** The signal's points along the strands, one every this much of way (blocks). */
    public static final double EVERY = 0.5;
    /** Carpets braid with each other this near at most (blocks between their sources, straight; and no farther than their reach). */
    public static final double BRAID = 3;
    /** How far off a face its blocks are looked at, behind it and before it (blocks): well within a texel. */
    private static final double PROBE = 1 / 64.0;
    /** A block known only by its full sides (a cauldron's) is solid this deep behind each of them (blocks). */
    private static final double SHELL = 1 / 32.0;
    /** A braid's strands' twist: a whole turn every this long (blocks), each this far off its middle at most (blocks). */
    private static final double BRAID_PITCH = 1, BRAID_WIDE = 2.4 / 16;
    /** How sharply a braid turns toward the carpet it goes to (radians a block, at most). */
    private static final double BRAID_TURN = 6;

    /**
     * A face the strands lie on: the block, its side (Direction ordinal) looking into the open cell, and for each of its
     * texels (packed as {@link WebTexels} packs them): its {@code arc} (blocks along its strand from the source), its
     * strand's {@code base} (the arc where its branch leaves the strand from the source; on that strand itself, its own
     * arc), which strand from the source ({@code root}), and how far it lies from the strand's middle ({@code edge}, 0
     * the middle, 1 the edge).
     */
    public static final class Face {
        public final int x, y, z, side;
        public final int[] texels;
        public final float[] arc, base, edge;
        public final byte[] root;
        /**
         * How far inside its block's cell the face lies from the cell's side (blocks): the top of a low block or of a
         * stair's lower step, a stair's riser, the face of a door's panel or a fence's post ({@link #climb}); else 0.
         */
        public float inset;
        /** Of each texel (16 v + u), whether the face is there: on a block not whole, a low block's side; null: all of it. */
        public boolean[] there;

        Face(int x, int y, int z, int side, int[] texels, float[] arc, float[] base, float[] edge, byte[] root) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            this.texels = texels;
            this.arc = arc;
            this.base = base;
            this.edge = edge;
            this.root = root;
        }
    }

    /** A point on a strand every {@link #EVERY}: where it is, its arc, its base and its root (as a {@link Face}'s). */
    public record Point(double x, double y, double z, float arc, float base, int root) {
    }

    /** A carpet's strands: the faces they lie on, and points along them. */
    public record Strands(List<Face> faces, List<Point> points) {
    }

    private VineTendrils() {
    }

    /**
     * The strands of the carpet in the open cell {@code x, y, z} lying on each face of it in {@code sides} (Direction
     * ordinals from the cell: the block that way, its face looking back), out to {@code reach} blocks at most (0: they
     * stay on its own faces); and a braid to each of {@code braids} (the other carpets' {@link #source}s).
     */
    public static Strands grow(PathMap.Cells open, int x, int y, int z, int[] sides, int reach, List<double[]> braids) {
        Ink ink = new Ink(open);
        List<Point> points = new ArrayList<>();
        int root = 0;
        for (int f = 0; f < sides.length; f++) {
            int d = sides[f];
            Walker at = Walker.source(x + WebTexels.DX[d], y + WebTexels.DY[d], z + WebTexels.DZ[d], d ^ 1,
                    WebTexels.hash(x, y, z, 70 + d) - 0.5, WebTexels.hash(x, y, z, 80 + d) - 0.5);
            points.add(new Point(at.px, at.py, at.pz, 0, 0, root));
            int mains = f == 0 ? 8 + (int) (5 * WebTexels.hash(x, y, z, 90 + d)) : 5;
            double turn = 2 * Math.PI * WebTexels.hash(x, y, z, 100 + d);
            for (int i = 0; i < mains && root < 127; i++, root++) {
                double r = WebTexels.hash(x, y, z, 200 + 16 * d + i), q = WebTexels.hash(x, y, z, 300 + 16 * d + i);
                double length = reach <= 0 ? 0.3 + 0.14 * r : reach * (0.8 + 0.2 * r);
                Walker w = at.copy();
                w.turn(turn + i * 2 * Math.PI / mains + (q - 0.5) * 2.5 / mains);
                // Each starts its own way a hair out from the middle and a hair thin there, swelling as it goes: the
                // middle filled with thin strands meeting, no bare patch ringed by blunt ends (the owner, 2026-12-10,
                // «да» to filling it so) and no knot (2026-12-01: «не было такое очень плотное в цетре»).
                double bare = reach <= 0 ? 0.05 : 0.02 + 0.06 * WebTexels.hash(x, y, z, 400 + 16 * d + i);
                walk(open, ink, points, w, 0, length, ROOT * (0.85 + 0.3 * q), bare, reach <= 0 ? 0 : SWELL, root, -1,
                        0, reach <= 0 ? 0 : 1, x * 7919L + y * 31L + z * 104729L + root * 15485863L);
            }
        }
        for (int k = 0; k < braids.size() && sides.length > 0 && root < 127; k++, root++) {
            double[] to = braids.get(k);
            int d = sides[0];
            Walker from = Walker.source(x + WebTexels.DX[d], y + WebTexels.DY[d], z + WebTexels.DZ[d], d ^ 1,
                    WebTexels.hash(x, y, z, 70 + d) - 0.5, WebTexels.hash(x, y, z, 80 + d) - 0.5);
            double gx = to[0] - from.px, gy = to[1] - from.py, gz = to[2] - from.pz;
            braid(open, ink, points, from, to[0], to[1], to[2], 2.5 * Math.sqrt(gx * gx + gy * gy + gz * gz) + 1, root,
                    x * 31L + y * 7919L + z * 15485863L + k);
        }
        return new Strands(ink.faces(), points);
    }

    /**
     * Strands climbing onto a door's, a trapdoor's or a fence's block ({@link PathMap#THIN} in {@code cells}; to the
     * carpet's own strands they are air) from where one of those reached its hinge or its post (the owner, 2026-12-07:
     * «лоза может заходить только с петель, а вне них она проходить будто там пустое пространство»): {@code mains} of
     * them from the point p on the face {@code side} of the block {@code bx, by, bz}, heading about along h, over that
     * block's {@code box} (its panel shut or its post, {x0, y0, z0, x1, y1, z1} within the block) and the boxes of such
     * blocks above and below it (a door's other half, a fence two high), round every edge, so over a panel's thin edges
     * onto its other side and round a post («плюс на боковых гранях тоже пусто»), {@code length} blocks each at most;
     * inked on the block's own grid, as big as its own pixels. Their arcs go on from {@code arc}, root strand
     * {@code root}.
     */
    public static List<Face> climb(PathMap.Cells cells, int bx, int by, int bz, int side, double px, double py,
                                   double pz, double hx, double hy, double hz, int mains, double length, float arc,
                                   int root, long seed, double[] box) {
        // Only its own column is solid: the next post of a fence or the other door of a pair stands apart, so a strand
        // goes round this one's edge, not on to it.
        PathMap.Cells cubes = new PathMap.Cells() {
            @Override
            public boolean open(int x, int y, int z) {
                return x != bx || z != bz || (cells.shape(x, y, z) & PathMap.THIN) == 0;
            }
        };
        Ink ink = new Ink(null);
        List<Point> points = new ArrayList<>();
        java.util.Random random = new java.util.Random(seed);
        for (int i = 0; i < mains; i++) {
            Walker w = new Walker();
            w.box = box;
            w.bx = bx;
            w.by = by;
            w.bz = bz;
            w.side = side;
            w.px = px;
            w.py = py;
            w.pz = pz;
            double nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side], in = hx * nx + hy * ny + hz * nz;
            w.hx = hx - in * nx;
            w.hy = hy - in * ny;
            w.hz = hz - in * nz;
            double h = Math.sqrt(w.hx * w.hx + w.hy * w.hy + w.hz * w.hz);
            if (h < 1e-6) {
                w.hx = SwallowBlots.AXIS_U[side][0];
                w.hy = SwallowBlots.AXIS_U[side][1];
                w.hz = SwallowBlots.AXIS_U[side][2];
            } else {
                w.hx /= h;
                w.hy /= h;
                w.hz /= h;
            }
            w.turn((random.nextDouble() - 0.5) * 2.2);
            walk(cubes, ink, points, w, arc, length * (0.6 + 0.4 * random.nextDouble()), ROOT * 0.8, 0, 0, root, -1,
                    0, 1, random.nextLong());
        }
        List<Face> faces = ink.faces();
        for (Face f : faces) {
            int k = WebTexels.DX[f.side] != 0 ? 0 : WebTexels.DY[f.side] != 0 ? 1 : 2;
            f.inset = (float) (f.side % 2 == 1 ? 1 - box[k + 3] : box[k]); // up, south, east look along +
        }
        return faces;
    }

    /** Where the strands of the carpet in {@code x, y, z} lying on {@code sides} come from: {x, y, z}, or null (none). */
    public static double[] source(int x, int y, int z, int[] sides) {
        if (sides.length == 0) {
            return null;
        }
        int d = sides[0];
        Walker at = Walker.source(x + WebTexels.DX[d], y + WebTexels.DY[d], z + WebTexels.DZ[d], d ^ 1,
                WebTexels.hash(x, y, z, 70 + d) - 0.5, WebTexels.hash(x, y, z, 80 + d) - 0.5);
        return new double[]{at.px, at.py, at.pz};
    }

    /**
     * Which of the carpets (their {@link #source}s) braid with which, {@code reach} their strands' length: those this
     * near each other ({@link #BRAID}, and no farther than the reach), as few as tie them all that can be tied, the
     * nearest first (a braid between each two side by side, not one from each to every other near it). Pairs of
     * indices, the lower first.
     */
    public static List<int[]> braids(List<double[]> sources, int reach) {
        double most = Math.min(BRAID, reach);
        List<double[]> pairs = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            for (int j = i + 1; j < sources.size(); j++) {
                double[] a = sources.get(i), b = sources.get(j);
                double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2], d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d <= most) {
                    pairs.add(new double[]{d, i, j});
                }
            }
        }
        pairs.sort((p, q) -> Double.compare(p[0], q[0]));
        int[] group = new int[sources.size()];
        for (int i = 0; i < group.length; i++) {
            group[i] = i;
        }
        List<int[]> out = new ArrayList<>();
        for (double[] p : pairs) {
            int a = top(group, (int) p[1]), b = top(group, (int) p[2]);
            if (a != b) {
                group[a] = b;
                out.add(new int[]{(int) p[1], (int) p[2]});
            }
        }
        return out;
    }

    private static int top(int[] group, int i) {
        while (group[i] != i) {
            group[i] = group[group[i]];
            i = group[i];
        }
        return i;
    }

    /**
     * A braid from {@code from} (its heading anywhere) to the point {@code tx, ty, tz} on the faces: two strands
     * twisted round each other, each turn over and under, thick, steered over the faces as they lie toward it; none if
     * it cannot get there in {@code most} blocks of way. Root strand {@code root}.
     */
    private static boolean braid(PathMap.Cells open, Ink ink, List<Point> points, Walker from, double tx, double ty,
                                 double tz, double most, int root, long seed) {
        java.util.Random random = new java.util.Random(seed);
        // Walked once to find its way (a dry run), then inked along it.
        List<double[]> way = new ArrayList<>();
        List<Walker> at = new ArrayList<>();
        Walker w = from.copy();
        double phase = random.nextDouble() * 100;
        for (double s = 0; s < most; s += STEP) {
            double dx = tx - w.px, dy = ty - w.py, dz = tz - w.pz;
            if (dx * dx + dy * dy + dz * dz < 0.1 * 0.1) {
                break;
            }
            at.add(w.copy());
            w.steer(dx, dy, dz, BRAID_TURN * STEP);
            w.turn(0.8 * STEP * PerlinNoise.noise(s * 1.3 + phase, phase * 0.3, 9.1));
            w.move(open, STEP);
            if (w.dead) {
                return false;
            }
        }
        double dx = tx - w.px, dy = ty - w.py, dz = tz - w.pz;
        if (dx * dx + dy * dy + dz * dz >= 0.1 * 0.1) {
            return false;
        }
        int n = at.size();
        double length = n * STEP, twist = random.nextDouble() * 2 * Math.PI;
        for (int k = 0; k < n; k++) {
            Walker c = at.get(k);
            double s = k * STEP, end = Math.min(1, Math.min(s, length - s) / 0.35), env = end * end * (3 - 2 * end);
            double nx = WebTexels.DX[c.side], ny = WebTexels.DY[c.side], nz = WebTexels.DZ[c.side];
            double mx = ny * c.hz - nz * c.hy, my = nz * c.hx - nx * c.hz, mz = nx * c.hy - ny * c.hx; // across it
            for (int j = 0; j < 2; j++) {
                double turn = 2 * Math.PI * s / BRAID_PITCH + twist + j * Math.PI;
                double off = BRAID_WIDE * env * Math.sin(turn);
                // The strand coming over the other bright and on top where they cross, the one going under it dark.
                boolean over = Math.cos(turn) > 0;
                ink.at(c, c.px + mx * off, c.py + my * off, c.pz + mz * off, 1 + 0.3 * env, (float) s, (float) s,
                        root, over ? 1 : 0.3, over ? 0 : 0.6);
            }
            if (k % (int) (EVERY / STEP) == 0 || k == n - 1) {
                points.add(new Point(c.px, c.py, c.pz, (float) s, (float) s, root));
            }
        }
        return true;
    }


    /**
     * One strand from {@code w} (its heading set), from {@code arc} on, {@code length} blocks, {@code width} texels
     * across at its start thinning to {@link #TIP}, nothing drawn of its first {@code bare} blocks and swelling from
     * {@link #TIP} to its width over the next {@code swell} (0: none); {@code base} its branch's base (-1: it is the
     * root strand itself).
     * {@code depth} 0 a strand from the source, 1 a branch, 2 a twig; it puts off branches ({@code branches} at most)
     * and twigs.
     */
    private static void walk(PathMap.Cells open, Ink ink, List<Point> points, Walker w, double arc, double length,
                             double width, double bare, double swell, int root, double base, int depth, int branches,
                             long seed) {
        java.util.Random random = new java.util.Random(seed);
        double[] forks = new double[branches];
        for (int i = 0; i < branches; i++) {
            forks[i] = Math.max(bare, length * (0.22 + 0.6 * random.nextDouble()));
        }
        Arrays.sort(forks);
        int fork = random.nextInt(branches + 1); // how many of them it puts off
        double twig = depth < 2 ? 0.3 + 0.5 * random.nextDouble() : Double.MAX_VALUE;
        double phase = random.nextDouble() * 100, nextPoint = EVERY;
        int nf = 0;
        for (double s = 0; s < length; s += STEP) {
            double share = s / length, across = TIP + (width - TIP) * Math.pow(1 - share, 0.9)
                    * (swell > 0 ? Math.min(1, Math.max(0, s - bare) / swell) : 1);
            double tone = 0.4 + 0.6 * Math.min(1, (across - TIP) / (ROOT - TIP));
            double on = arc + s;
            if (s >= bare) {
                ink.at(w, w.px, w.py, w.pz, across / 2, (float) on, (float) (base < 0 ? on : base), root, tone);
            }
            if (depth < 2 && s >= nextPoint && s >= bare) {
                points.add(new Point(w.px, w.py, w.pz, (float) on, (float) (base < 0 ? on : base), root));
                nextPoint += EVERY;
            }
            if (nf < fork && s >= forks[nf]) {
                nf++;
                Walker b = w.copy();
                b.turn((random.nextBoolean() ? 1 : -1) * (0.45 + 0.6 * random.nextDouble()));
                walk(open, ink, points, b, on, (length - s) * (0.4 + 0.4 * random.nextDouble()) + 0.15,
                        Math.max(TIP, 0.8 * across), 0, 0, root, base < 0 ? on : base, 1, 0, random.nextLong());
            }
            if (s >= twig && s >= bare) {
                twig += 0.35 + 0.6 * random.nextDouble();
                if (random.nextDouble() < 0.3 && length - s > 0.2) {
                    Walker t = w.copy();
                    t.turn((random.nextBoolean() ? 1 : -1) * (0.7 + 0.7 * random.nextDouble()));
                    walk(open, ink, points, t, on, 0.1 + 0.15 * random.nextDouble(), TIP, 0, 0, root,
                            base < 0 ? on : base, 2, 0, random.nextLong());
                }
            }
            w.turn(WANDER * STEP * PerlinNoise.noise(s * 0.8 + phase, phase * 0.37, depth * 5.3));
            w.move(open, STEP);
            if (w.dead) {
                break; // no face of a block goes on there (the edge of a slab's top in the air, a stair's step)
            }
        }
    }

    /** Where a strand is: on the face of block {@code bx, by, bz} looking along {@code side}, at p, heading along h. */
    static final class Walker {
        int bx, by, bz, side;
        double px, py, pz, hx, hy, hz;
        /** Come to an edge with no face beyond it that a block really has: it goes no farther. */
        boolean dead;
        /** The box within each block it walks on ({@link #climb}: {x0, y0, z0, x1, y1, z1}); null, the whole cube. */
        double[] box;
        /**
         * The face it last looked at ({@link #key}), how far inside its cell (sixteenths), its block's shape and the
         * shape before it ({@link PathMap.Cells#shape}), and whether all of it is there ({@link #whole}).
         */
        private long looked = Long.MIN_VALUE;
        private int depth, shape, front;
        private boolean whole;

        /** Where along the face's axis {@code a} (a {@link SwallowBlots} axis) its box starts, from the face's origin... */
        double lo(int[] a) {
            int k = a[0] != 0 ? 0 : a[1] != 0 ? 1 : 2;
            return box == null ? 0 : a[k] > 0 ? box[k] : 1 - box[k + 3];
        }

        /** ...and where it ends. */
        double hi(int[] a) {
            int k = a[0] != 0 ? 0 : a[1] != 0 ? 1 : 2;
            return box == null ? 1 : a[k] > 0 ? box[k + 3] : 1 - box[k];
        }

        /** At the middle of the face, moved by {@code ju, jv} (a share of the face, about), heading along its u axis. */
        static Walker source(int bx, int by, int bz, int side, double ju, double jv) {
            Walker w = new Walker();
            w.bx = bx;
            w.by = by;
            w.bz = bz;
            w.side = side;
            int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
            double fu = 0.5 + 0.3 * ju, fv = 0.5 + 0.3 * jv;
            w.px = bx + o[0] + a[0] * fu + b[0] * fv;
            w.py = by + o[1] + a[1] * fu + b[1] * fv;
            w.pz = bz + o[2] + a[2] * fu + b[2] * fv;
            w.hx = a[0];
            w.hy = a[1];
            w.hz = a[2];
            return w;
        }

        Walker copy() {
            Walker w = new Walker();
            w.box = box;
            w.bx = bx;
            w.by = by;
            w.bz = bz;
            w.side = side;
            w.px = px;
            w.py = py;
            w.pz = pz;
            w.hx = hx;
            w.hy = hy;
            w.hz = hz;
            w.looked = looked;
            w.depth = depth;
            w.shape = shape;
            w.front = front;
            w.whole = whole;
            return w;
        }

        /** How far inside its block's cell its face lies from the cell's side (sixteenths). */
        int inset() {
            int k = WebTexels.DX[side] != 0 ? 0 : WebTexels.DY[side] != 0 ? 1 : 2;
            double c = k == 0 ? px - bx : k == 1 ? py - by : pz - bz;
            return (int) Math.round(16 * (side % 2 == 1 ? 1 - c : c));
        }

        /** Its block's shape and the shape before its face, read again once it is on another face. */
        private void look(PathMap.Cells open) {
            int in = inset();
            long key = key(bx, by, bz, side, in);
            if (key != looked) {
                looked = key;
                depth = in;
                shape = open.shape(bx, by, bz);
                front = in != 0 ? shape
                        : open.shape(bx + WebTexels.DX[side], by + WebTexels.DY[side], bz + WebTexels.DZ[side]);
                whole = whole(shape, front, side, in);
            }
        }

        /** Whether texel {@code iu, iv} of its face is on a block, not under one before it. */
        private boolean texel(int iu, int iv) {
            return iu >= 0 && iu < 16 && iv >= 0 && iv < 16 && on(shape, front, side, depth, iu, iv);
        }

        /** Its heading turned by {@code angle} (radians) over its face, about the face's outward normal. */
        void turn(double angle) {
            double nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side];
            double cx = ny * hz - nz * hy, cy = nz * hx - nx * hz, cz = nx * hy - ny * hx, c = Math.cos(angle);
            double s = Math.sin(angle);
            hx = hx * c + cx * s;
            hy = hy * c + cy * s;
            hz = hz * c + cz * s;
        }

        /**
         * On by {@code step} over the faces as they lie: past an edge of its face onto the face beyond on the same level,
         * up the block standing there (the wall it meets), or round the edge down its block's side when nothing is
         * beyond; never into a block. A block not whole is walked over as it stands, texel by texel ({@link #solid}):
         * up a low block's side only as high as it is and over its top, up a stair's lower step, its riser and its upper
         * step (the owner, 2026-12-13: «текстура растянута у боковых граней, и тот же баг с лестницами»). On a
         * {@link #box}, its edges within the block are always gone round.
         */
        void move(PathMap.Cells open, double step) {
            px += hx * step;
            py += hy * step;
            pz += hz * step;
            for (int k = 0; k < 3; k++) {
                int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
                double rx = px - bx - o[0], ry = py - by - o[1], rz = pz - bz - o[2];
                double fu = rx * a[0] + ry * a[1] + rz * a[2], fv = rx * b[0] + ry * b[1] + rz * b[2];
                double u0 = lo(a), u1 = hi(a), v0 = lo(b), v1 = hi(b);
                int tx, ty, tz;
                double over;
                boolean edge; // the face's edge there is its block's
                if (fu >= u1 || fu < u0) {
                    int sign = fu >= u1 ? 1 : -1;
                    tx = sign * a[0];
                    ty = sign * a[1];
                    tz = sign * a[2];
                    over = fu >= u1 ? fu - u1 : u0 - fu;
                    edge = fu >= u1 ? u1 >= 1 : u0 <= 0;
                } else if (fv >= v1 || fv < v0) {
                    int sign = fv >= v1 ? 1 : -1;
                    tx = sign * b[0];
                    ty = sign * b[1];
                    tz = sign * b[2];
                    over = fv >= v1 ? fv - v1 : v0 - fv;
                    edge = fv >= v1 ? v1 >= 1 : v0 <= 0;
                } else if (box == null && !(wholeFace(open) || texel((int) (fu * 16), (int) (fv * 16)))) {
                    // Off its face within its block (past a low block's top or a step, onto a wall a low block before
                    // it covers): across the edge of the texel it came from.
                    int iu = (int) (fu * 16), iv = (int) (fv * 16);
                    int su = (int) Math.signum(hx * a[0] + hy * a[1] + hz * a[2]);
                    int sv = (int) Math.signum(hx * b[0] + hy * b[1] + hz * b[2]);
                    boolean alongU = su != 0 && (sv == 0 || texel(iu - su, iv) || !texel(iu, iv - sv));
                    int sign = alongU ? su : sv, i = alongU ? iu : iv;
                    if (sign == 0) {
                        dead = true;
                        return;
                    }
                    int[] axis = alongU ? a : b;
                    over = Math.abs((alongU ? fu : fv) - (sign > 0 ? i : i + 1) / 16.0);
                    tx = sign * axis[0];
                    ty = sign * axis[1];
                    tz = sign * axis[2];
                    edge = false;
                } else {
                    return;
                }
                int nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side];
                px -= tx * over; // back onto the edge
                py -= ty * over;
                pz -= tz * over;
                double along = hx * tx + hy * ty + hz * tz, e = PROBE;
                boolean up, flat, round;
                if (box != null) {
                    up = edge && face(open, bx + nx + tx, by + ny + ty, bz + nz + tz, side(-tx, -ty, -tz));
                    flat = !up && edge && face(open, bx + tx, by + ty, bz + tz, side);
                    round = !up && !flat && face(open, bx, by, bz, side(tx, ty, tz));
                } else {
                    up = surface(open, px + nx * e, py + ny * e, pz + nz * e, side(-tx, -ty, -tz));
                    flat = !up && surface(open, px + tx * e, py + ty * e, pz + tz * e, side);
                    round = !up && !flat && surface(open, px - nx * e, py - ny * e, pz - nz * e, side(tx, ty, tz));
                }
                if (up) {
                    // A block stands beyond: up its face looking back at it.
                    at(px + (nx + tx) * e, py + (ny + ty) * e, pz + (nz + tz) * e);
                    side = side(-tx, -ty, -tz);
                    px += nx * over;
                    py += ny * over;
                    pz += nz * over;
                    hx += (nx - tx) * along;
                    hy += (ny - ty) * along;
                    hz += (nz - tz) * along;
                } else if (flat) {
                    // The face beyond on the same level.
                    at(px + (tx - nx) * e, py + (ty - ny) * e, pz + (tz - nz) * e);
                    px += tx * over;
                    py += ty * over;
                    pz += tz * over;
                } else if (round) {
                    // Nothing beyond: round the edge, down its block's side.
                    at(px - (nx + tx) * e, py - (ny + ty) * e, pz - (nz + tz) * e);
                    side = side(tx, ty, tz);
                    px -= nx * over;
                    py -= ny * over;
                    pz -= nz * over;
                    hx -= (nx + tx) * along;
                    hy -= (ny + ty) * along;
                    hz -= (nz + tz) * along;
                } else {
                    dead = true;
                    return;
                }
                double h = Math.sqrt(hx * hx + hy * hy + hz * hz);
                hx /= h;
                hy /= h;
                hz /= h;
            }
        }

        /** Its heading turned toward the way {@code dx, dy, dz} as it lies over its face, by {@code most} radians at most. */
        void steer(double dx, double dy, double dz, double most) {
            double nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side];
            double in = dx * nx + dy * ny + dz * nz;
            dx -= in * nx;
            dy -= in * ny;
            dz -= in * nz;
            if (dx * dx + dy * dy + dz * dz < 1e-9) {
                return; // straight off its face: on as it goes
            }
            double cross = nx * (hy * dz - hz * dy) + ny * (hz * dx - hx * dz) + nz * (hx * dy - hy * dx);
            double angle = Math.atan2(cross, hx * dx + hy * dy + hz * dz);
            turn(Math.max(-most, Math.min(most, angle)));
        }

        /**
         * Whether the block at {@code x, y, z} has a face looking along {@code side} that strands can lie on: full on
         * that side ({@link PathMap.Cells#shape}) and not under the block before it. For the boxes of {@link #climb}.
         */
        static boolean face(PathMap.Cells cells, int x, int y, int z, int side) {
            int front = cells.shape(x + WebTexels.DX[side], y + WebTexels.DY[side], z + WebTexels.DZ[side]);
            return (cells.shape(x, y, z) >> side & 1) != 0 && (front >> (side ^ 1) & 1) == 0;
        }

        /** Its face looked at ({@link #look}): whether all of it is there, as on a whole block with air before it. */
        private boolean wholeFace(PathMap.Cells open) {
            look(open);
            return whole;
        }

        /** Onto the block holding the point {@code x, y, z} (blocks). */
        private void at(double x, double y, double z) {
            bx = (int) Math.floor(x);
            by = (int) Math.floor(y);
            bz = (int) Math.floor(z);
        }

        static int side(int dx, int dy, int dz) {
            for (int k = 0; k < 6; k++) {
                if (WebTexels.DX[k] == dx && WebTexels.DY[k] == dy && WebTexels.DZ[k] == dz) {
                    return k;
                }
            }
            throw new IllegalArgumentException(dx + " " + dy + " " + dz);
        }
    }

    /**
     * Whether a block of {@code shape} ({@link PathMap.Cells#shape}) fills the point {@code x, y, z} of its cell (0..1
     * each), looked at through its face along {@code side}: a whole block everywhere; a low block up to its height (a
     * plate a texel in from the sides), a stair's step over its quarters, a top half; a block known only by its full
     * sides (a cauldron) just behind each of them, so the strands lie on those sides alone, as before.
     */
    static boolean solid(int shape, double x, double y, double z, int side) {
        if ((shape & PathMap.FULL) == PathMap.FULL) {
            return true;
        }
        boolean step = (shape >> PathMap.STAIR + (x < 0.5 ? 0 : 1) + (z < 0.5 ? 0 : 2) & 1) != 0;
        boolean low = y < (shape >> PathMap.LOW & 15) / 16.0
                && ((shape & PathMap.RIM) == 0 || Math.min(Math.min(x, z), Math.min(1 - x, 1 - z)) >= 1 / 16.0);
        if (step || ((shape & PathMap.HANG) != 0 ? y >= 0.5 : low)) {
            return true;
        }
        double behind = side == 0 ? y : side == 1 ? 1 - y : side == 2 ? z : side == 3 ? 1 - z : side == 4 ? x : 1 - x;
        return (shape >> side & 1) != 0 && behind < SHELL;
    }

    /** {@link #solid(int, double, double, double, int)} at the point {@code x, y, z} in the world (blocks). */
    static boolean solid(PathMap.Cells cells, double x, double y, double z, int side) {
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y), cz = (int) Math.floor(z);
        return solid(cells.shape(cx, cy, cz), x - cx, y - cy, z - cz, side);
    }

    /** Whether the point {@code x, y, z} lies on a face looking along {@code side}: a block just behind, none before. */
    static boolean surface(PathMap.Cells cells, double x, double y, double z, int side) {
        double dx = WebTexels.DX[side] * PROBE, dy = WebTexels.DY[side] * PROBE, dz = WebTexels.DZ[side] * PROBE;
        return solid(cells, x - dx, y - dy, z - dz, side) && !solid(cells, x + dx, y + dy, z + dz, side ^ 1);
    }

    /**
     * Whether texel {@code iu, iv} of a face looking along {@code side}, {@code depth} sixteenths inside its block's
     * cell, lies on that block ({@code behind}, its shape) and not under what is before it ({@code front}: the shape
     * of the cell before it, or of the block's own cell where the face lies inside it).
     */
    static boolean on(int behind, int front, int side, int depth, int iu, int iv) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        int nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side];
        double fu = (iu + 0.5) / 16, fv = (iv + 0.5) / 16, d = depth / 16.0, e = PROBE;
        double x = o[0] + a[0] * fu + b[0] * fv - nx * d, y = o[1] + a[1] * fu + b[1] * fv - ny * d;
        double z = o[2] + a[2] * fu + b[2] * fv - nz * d;
        if (!solid(behind, x - nx * e, y - ny * e, z - nz * e, side)) {
            return false;
        }
        int out = depth == 0 ? 1 : 0; // before a face on its cell's side lies the next cell
        return !solid(depth == 0 ? front : behind, x + nx * (e - out), y + ny * (e - out), z + nz * (e - out), side ^ 1);
    }

    /**
     * Whether all of a face is there ({@link #on} for each texel): on its cell's side, its block full on that side,
     * nothing before it that could cover any of it.
     */
    static boolean whole(int behind, int front, int side, int depth) {
        int covers = 15 << PathMap.LOW | 15 << PathMap.STAIR | PathMap.HANG | 1 << (side ^ 1);
        return depth == 0 && (behind >> side & 1) != 0 && (front & covers) == 0;
    }

    /**
     * The texels inked so far, by face: for each, the least arc that reached it (and that strand's base and root), and
     * the nearest it lay to a strand's middle (and how strong that strand was there).
     */
    static final class Ink {
        private static final class Buf {
            final int x, y, z, side, depth;
            final float[] arc = new float[256], base = new float[256], edge = new float[256], tone = new float[256];
            final int[] n = new int[256];
            final byte[] root = new byte[256];
            /** Of each texel, whether the face is there ({@link #on}); null: all of it. */
            boolean[] on;

            Buf(int x, int y, int z, int side, int depth) {
                this.x = x;
                this.y = y;
                this.z = z;
                this.side = side;
                this.depth = depth;
                Arrays.fill(arc, Float.POSITIVE_INFINITY);
                Arrays.fill(edge, Float.POSITIVE_INFINITY);
            }
        }

        private final Map<Long, Buf> faces = new HashMap<>();
        /**
         * The blocks, so no texel is inked where a face is not (off a low block's top into the air, under the block
         * before it); null: every face whole (a box's, {@link #climb}).
         */
        private final PathMap.Cells cells;

        Ink(PathMap.Cells cells) {
            this.cells = cells;
        }

        Ink() {
            this(null);
        }

        private Buf buf(Walker w, int depth) {
            Buf face = new Buf(w.bx, w.by, w.bz, w.side, depth);
            if (cells != null && w.box == null) {
                int behind = cells.shape(w.bx, w.by, w.bz), front = depth != 0 ? behind
                        : cells.shape(w.bx + WebTexels.DX[w.side], w.by + WebTexels.DY[w.side], w.bz + WebTexels.DZ[w.side]);
                if (!whole(behind, front, w.side, depth)) {
                    face.on = new boolean[256];
                    for (int i = 0; i < 256; i++) {
                        face.on[i] = on(behind, front, w.side, depth, i & 15, i >> 4);
                    }
                }
            }
            return face;
        }

        /**
         * Each texel of {@code w}'s face within {@code radius} (texels, ragged by its own number) of the point p on it,
         * on a strand heading as {@code w} does, at {@code arc} along root strand {@code root} with its {@code base};
         * {@code tone} how strong the strand is there (1 at the source): its middle bright, its edge dark, a weak
         * strand darker. Its arc is the strand's where the texel lies across it.
         */
        void at(Walker w, double px, double py, double pz, double radius, float arc, float base, int root, double tone) {
            at(w, px, py, pz, radius, arc, base, root, tone, 0);
        }

        /** As above, its texels {@code sink} farther from its middle than they are: under another strand's crossing it. */
        void at(Walker w, double px, double py, double pz, double radius, float arc, float base, int root, double tone,
                double sink) {
            int side = w.side;
            int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
            double ox = w.bx + o[0], oy = w.by + o[1], oz = w.bz + o[2], rx = px - ox, ry = py - oy, rz = pz - oz;
            double cu = 16 * (rx * a[0] + ry * a[1] + rz * a[2]), cv = 16 * (rx * b[0] + ry * b[1] + rz * b[2]);
            double hu = w.hx * a[0] + w.hy * a[1] + w.hz * a[2], hv = w.hx * b[0] + w.hy * b[1] + w.hz * b[2];
            double reach = radius + RAG / 2;
            // Within its face, or the face of its box.
            int u0 = Math.max((int) Math.round(16 * w.lo(a)), (int) Math.floor(cu - reach));
            int u1 = Math.min((int) Math.round(16 * w.hi(a)) - 1, (int) Math.floor(cu + reach));
            int v0 = Math.max((int) Math.round(16 * w.lo(b)), (int) Math.floor(cv - reach));
            int v1 = Math.min((int) Math.round(16 * w.hi(b)) - 1, (int) Math.floor(cv + reach));
            if (u0 > u1 || v0 > v1) {
                return;
            }
            int depth = w.inset();
            Buf face = faces.computeIfAbsent(key(w.bx, w.by, w.bz, side, depth), k -> buf(w, depth));
            for (int v = v0; v <= v1; v++) {
                for (int u = u0; u <= u1; u++) {
                    double du = u + 0.5 - cu, dv = v + 0.5 - cv, d = Math.sqrt(du * du + dv * dv);
                    if (d > reach || face.on != null && !face.on[16 * v + u]) {
                        continue;
                    }
                    double fu = (u + 0.5) / 16, fv = (v + 0.5) / 16;
                    int tx = (int) Math.floor(16 * (ox + a[0] * fu + b[0] * fv));
                    int ty = (int) Math.floor(16 * (oy + a[1] * fu + b[1] * fv));
                    int tz = (int) Math.floor(16 * (oz + a[2] * fu + b[2] * fv));
                    double r = Math.max(0.45, radius + RAG * (WebTexels.hash(tx, ty, tz, 11) - 0.5));
                    if (d > r) {
                        continue;
                    }
                    int i = 16 * v + u;
                    float on = (float) Math.max(0, arc + (du * hu + dv * hv) / 16);
                    if (on < face.arc[i]) {
                        face.arc[i] = on;
                        face.base[i] = Math.min(base, on);
                        face.root[i] = (byte) root;
                        face.n[i] = (int) (WebTexels.hash(tx, ty, tz, 1) * 256);
                    }
                    float edge = (float) Math.min(1, Math.abs(du * hv - dv * hu) / r + sink);
                    if (edge < face.edge[i]) {
                        face.edge[i] = edge;
                        face.tone[i] = (float) tone;
                    }
                }
            }
        }

        List<Face> faces() {
            List<Face> out = new ArrayList<>();
            for (Buf f : faces.values()) {
                int count = 0;
                for (int i = 0; i < 256; i++) {
                    count += f.arc[i] < Float.POSITIVE_INFINITY ? 1 : 0;
                }
                if (count == 0) {
                    continue; // all its texels off the face
                }
                int[] texels = new int[count];
                float[] arc = new float[count], base = new float[count], edge = new float[count];
                byte[] root = new byte[count];
                int k = 0;
                for (int i = 0; i < 256; i++) {
                    if (f.arc[i] < Float.POSITIVE_INFINITY) {
                        arc[k] = f.arc[i];
                        base[k] = f.base[i];
                        edge[k] = f.edge[i];
                        root[k] = f.root[i];
                        double n = (f.n[i] + 0.5) / 256, q = 0.35 * n + 0.55 * (1 - f.edge[i]) + 0.25 * f.tone[i] - 0.15;
                        texels[k++] = WebTexels.pack(i & 15, i >> 4, q < 0.12 ? 0 : q < 0.5 ? 1 : q < 0.85 ? 2 : 3, 1, n, 0);
                    }
                }
                Face face = new Face(f.x, f.y, f.z, f.side, texels, arc, base, edge, root);
                face.inset = f.depth / 16f;
                face.there = f.on;
                out.add(face);
            }
            return out;
        }
    }

    /**
     * A face's key: its block, its side and how far inside its block's cell it lies (sixteenths: a stair's riser and its
     * front are two faces looking one way). Tells apart the faces round one carpet: x and z wrap every 2^22 blocks.
     */
    public static long key(int x, int y, int z, int side, int depth) {
        return ((long) x & 0x3FFFFF) << 41 | ((long) z & 0x3FFFFF) << 19 | (long) (y & 0xFFF) << 7 | (depth & 15) << 3
                | side;
    }

    /** {@link #key} of {@code face}. */
    public static long key(Face face) {
        return key(face.x, face.y, face.z, face.side, Math.round(16 * face.inset));
    }
}
