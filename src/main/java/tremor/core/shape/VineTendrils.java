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
 * a block. Each strand {@link #reach} blocks long at most (the client's {@code effects.vineReach}). Inked texel by texel
 * on each face's 16-texel grid as {@link SwallowBlots} lays it, ragged by each texel's own number. For each texel, how
 * far along its strand it lies from the source ({@code arc}, blocks), so it grows in and the beat runs along the strand,
 * never face by face. Plain Java ({@code tremor.client.lair.VineCarpets} draws it).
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
    /** The signal's points along the strands, one every this much of way (blocks). */
    public static final double EVERY = 0.25;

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
     * stay on its own faces).
     */
    public static Strands grow(PathMap.Cells open, int x, int y, int z, int[] sides, int reach) {
        Ink ink = new Ink();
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
                // Each starts its own way out from the middle: no knot of them all there.
                double bare = reach <= 0 ? 0.05 : 0.1 + 0.4 * WebTexels.hash(x, y, z, 400 + 16 * d + i);
                walk(open, ink, points, w, 0, length, ROOT * (0.85 + 0.3 * q), bare, root, -1, 0, reach <= 0 ? 0 : 1,
                        x * 7919L + y * 31L + z * 104729L + root * 15485863L);
            }
        }
        return new Strands(ink.faces(), points);
    }

    /**
     * One strand from {@code w} (its heading set), from {@code arc} on, {@code length} blocks, {@code width} texels
     * across at its start thinning to {@link #TIP}, nothing drawn of its first {@code bare} blocks; {@code base} its
     * branch's base (-1: it is the root strand itself).
     * {@code depth} 0 a strand from the source, 1 a branch, 2 a twig; it puts off branches ({@code branches} at most)
     * and twigs.
     */
    private static void walk(PathMap.Cells open, Ink ink, List<Point> points, Walker w, double arc, double length,
                             double width, double bare, int root, double base, int depth, int branches, long seed) {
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
            double share = s / length, across = TIP + (width - TIP) * Math.pow(1 - share, 0.9);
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
                        Math.max(TIP, 0.8 * across), 0, root, base < 0 ? on : base, 1, 0, random.nextLong());
            }
            if (s >= twig && s >= bare) {
                twig += 0.35 + 0.6 * random.nextDouble();
                if (random.nextDouble() < 0.3 && length - s > 0.2) {
                    Walker t = w.copy();
                    t.turn((random.nextBoolean() ? 1 : -1) * (0.7 + 0.7 * random.nextDouble()));
                    walk(open, ink, points, t, on, 0.1 + 0.15 * random.nextDouble(), TIP, 0, root,
                            base < 0 ? on : base, 2, 0, random.nextLong());
                }
            }
            w.turn(WANDER * STEP * PerlinNoise.noise(s * 0.8 + phase, phase * 0.37, depth * 5.3));
            w.move(open, STEP);
        }
    }

    /** Where a strand is: on the face of block {@code bx, by, bz} looking along {@code side}, at p, heading along h. */
    static final class Walker {
        int bx, by, bz, side;
        double px, py, pz, hx, hy, hz;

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
            return w;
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
         * beyond; never into a block.
         */
        void move(PathMap.Cells open, double step) {
            px += hx * step;
            py += hy * step;
            pz += hz * step;
            for (int k = 0; k < 3; k++) {
                int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
                double rx = px - bx - o[0], ry = py - by - o[1], rz = pz - bz - o[2];
                double fu = rx * a[0] + ry * a[1] + rz * a[2], fv = rx * b[0] + ry * b[1] + rz * b[2];
                int tx, ty, tz;
                double over;
                if (fu >= 1 || fu < 0) {
                    int sign = fu >= 1 ? 1 : -1;
                    tx = sign * a[0];
                    ty = sign * a[1];
                    tz = sign * a[2];
                    over = fu >= 1 ? fu - 1 : -fu;
                } else if (fv >= 1 || fv < 0) {
                    int sign = fv >= 1 ? 1 : -1;
                    tx = sign * b[0];
                    ty = sign * b[1];
                    tz = sign * b[2];
                    over = fv >= 1 ? fv - 1 : -fv;
                } else {
                    return;
                }
                int nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side];
                px -= tx * over; // back onto the edge
                py -= ty * over;
                pz -= tz * over;
                double along = hx * tx + hy * ty + hz * tz;
                if (!open.open(bx + nx + tx, by + ny + ty, bz + nz + tz)) {
                    // A block stands beyond: up its face looking back at it.
                    bx += nx + tx;
                    by += ny + ty;
                    bz += nz + tz;
                    side = side(-tx, -ty, -tz);
                    px += nx * over;
                    py += ny * over;
                    pz += nz * over;
                    hx += (nx - tx) * along;
                    hy += (ny - ty) * along;
                    hz += (nz - tz) * along;
                } else if (!open.open(bx + tx, by + ty, bz + tz)) {
                    // The face beyond on the same level.
                    bx += tx;
                    by += ty;
                    bz += tz;
                    px += tx * over;
                    py += ty * over;
                    pz += tz * over;
                } else {
                    // Nothing beyond: round the edge, down its block's side.
                    side = side(tx, ty, tz);
                    px -= nx * over;
                    py -= ny * over;
                    pz -= nz * over;
                    hx -= (nx + tx) * along;
                    hy -= (ny + ty) * along;
                    hz -= (nz + tz) * along;
                }
                double h = Math.sqrt(hx * hx + hy * hy + hz * hz);
                hx /= h;
                hy /= h;
                hz /= h;
            }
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
     * The texels inked so far, by face: for each, the least arc that reached it (and that strand's base and root), and
     * the nearest it lay to a strand's middle (and how strong that strand was there).
     */
    static final class Ink {
        private static final class Buf {
            final int x, y, z, side;
            final float[] arc = new float[256], base = new float[256], edge = new float[256], tone = new float[256];
            final int[] n = new int[256];
            final byte[] root = new byte[256];

            Buf(int x, int y, int z, int side) {
                this.x = x;
                this.y = y;
                this.z = z;
                this.side = side;
                Arrays.fill(arc, Float.POSITIVE_INFINITY);
                Arrays.fill(edge, Float.POSITIVE_INFINITY);
            }
        }

        private final Map<Long, Buf> faces = new HashMap<>();

        /**
         * Each texel of {@code w}'s face within {@code radius} (texels, ragged by its own number) of the point p on it,
         * on a strand heading as {@code w} does, at {@code arc} along root strand {@code root} with its {@code base};
         * {@code tone} how strong the strand is there (1 at the source): its middle bright, its edge dark, a weak
         * strand darker. Its arc is the strand's where the texel lies across it.
         */
        void at(Walker w, double px, double py, double pz, double radius, float arc, float base, int root, double tone) {
            int side = w.side;
            int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
            double ox = w.bx + o[0], oy = w.by + o[1], oz = w.bz + o[2], rx = px - ox, ry = py - oy, rz = pz - oz;
            double cu = 16 * (rx * a[0] + ry * a[1] + rz * a[2]), cv = 16 * (rx * b[0] + ry * b[1] + rz * b[2]);
            double hu = w.hx * a[0] + w.hy * a[1] + w.hz * a[2], hv = w.hx * b[0] + w.hy * b[1] + w.hz * b[2];
            double reach = radius + RAG / 2;
            int u0 = Math.max(0, (int) Math.floor(cu - reach)), u1 = Math.min(15, (int) Math.floor(cu + reach));
            int v0 = Math.max(0, (int) Math.floor(cv - reach)), v1 = Math.min(15, (int) Math.floor(cv + reach));
            if (u0 > u1 || v0 > v1) {
                return;
            }
            Buf face = faces.computeIfAbsent(key(w.bx, w.by, w.bz, side), k -> new Buf(w.bx, w.by, w.bz, side));
            for (int v = v0; v <= v1; v++) {
                for (int u = u0; u <= u1; u++) {
                    double du = u + 0.5 - cu, dv = v + 0.5 - cv, d = Math.sqrt(du * du + dv * dv);
                    if (d > reach) {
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
                    float edge = (float) Math.min(1, Math.abs(du * hv - dv * hu) / r);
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
                out.add(new Face(f.x, f.y, f.z, f.side, texels, arc, base, edge, root));
            }
            return out;
        }
    }

    /** A face's key: its block and side. */
    static long key(int x, int y, int z, int side) {
        return ((long) x & 0xFFFFFF) << 39 | ((long) z & 0xFFFFFF) << 15 | (long) (y & 0xFFF) << 3 | side;
    }
}
