package tremor.client.hollow;

import tremor.core.path.PathMap;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.WebTexels;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The creature's web over the ways of the hollow ({@link HollowWeb}): which faces of rock carry it, and its texels on
 * each face's 16-texel grid, laid by {@link WebTexels} (plain Java in the core: the server lays a lair's too). And how
 * the light of a beat runs through it ({@link #strength}, {@link #border}, {@link #level}). Plain Java, no game classes.
 */
public final class VeinWeb {
    /** The step to each side, by Direction ordinal: down, up, north, south, west, east. */
    public static final int[] DX = WebTexels.DX, DY = WebTexels.DY, DZ = WebTexels.DZ;
    /** How far a strand's light runs ahead of or behind the others' (blocks, either way): nerves, not marquee lights. */
    static final double LAG_MOST = WebTexels.LAG_MOST;
    /** A beat's light at a heart is all of it, and falls over this many blocks of way to {@link #FAR_STRENGTH}... */
    private static final double FALL = 14, FAR_STRENGTH = 0.45;
    /** ...a beat weaker than this takes the darker shades of the light. */
    private static final double DIM = 0.5;
    /** A heart's light dies out over this many blocks of way toward where another heart's region begins. */
    static final double BORDER = 2.5;

    private VeinWeb() {
    }

    /** A face of rock the web lies on: where, the texels on it ({@link #texels}) and as rectangles by shade at rest. */
    public static final class Face {
        final long key;
        final int bx, by, bz, dir;
        public final int[] texels, rects;
        /** {@link HollowWeb}'s: game time it came, and went (NaN while it stays): it grows in and fades texel by texel. */
        double born = Double.NaN, gone = Double.NaN;
        /** How far above the face its web lies (blocks): on the top of a carpet over a floor ({@link #raise}). */
        float raise;
        /** {@link HollowWeb}'s: its open cell's {@link #ways} as of the maps' version {@link #waysVersion}. */
        public float[] ways;
        int waysVersion = Integer.MIN_VALUE;

        Face(long key, int[] texels) {
            this.key = key;
            bx = x(key);
            by = y(key);
            bz = z(key);
            dir = dir(key);
            this.texels = texels;
            rects = rects(texels);
        }

        int ax() {
            return bx + DX[dir];
        }

        int ay() {
            return by + DY[dir];
        }

        int az() {
            return bz + DZ[dir];
        }
    }

    /** What a new reading of the hollow's blocks changes: the faces gone, and those to make, nearest first. */
    record Change(long[] gone, long[] make) {
    }

    /** The face of the block at {@code x, y, z} looking along {@code dir}: x and z within 2^23, y within 2^11. */
    public static long key(int x, int y, int z, int dir) {
        return ((long) x & 0xFFFFFF) << 39 | ((long) z & 0xFFFFFF) << 15 | (long) (y & 0xFFF) << 3 | dir;
    }

    static int x(long key) {
        return (int) (key >> 39) << 8 >> 8;
    }

    static int z(long key) {
        return (int) (key >> 15 & 0xFFFFFF) << 8 >> 8;
    }

    static int y(long key) {
        return (int) (key >> 3 & 0xFFF) << 20 >> 20;
    }

    static int dir(long key) {
        return (int) (key & 7);
    }

    // ---- a texel, packed as WebTexels packs it ----

    public static int u(int t) {
        return WebTexels.u(t);
    }

    public static int v(int t) {
        return WebTexels.v(t);
    }

    public static int shade(int t) {
        return WebTexels.shade(t);
    }

    /** The texel's own number, 0..1. */
    public static float n(int t) {
        return WebTexels.n(t);
    }

    /** Blocks the texel's light runs behind its heart's front (ahead if negative). */
    public static float lag(int t) {
        return WebTexels.lag(t);
    }

    /**
     * The faces of rock the web lies on now, compared with the faces {@code had} (made over the cells {@code before},
     * or null): those gone (no longer rock looking into a cell some heart's way reaches, open or a heart's or a
     * cache's own) and those to make (new,
     * or whose creases changed), nearest {@code px, py, pz} first. {@code box}: the cells' x, y, z and sizes along
     * them; {@code bare}: blocks ({@link VeinTrace#key}) no web lies on (the hearts, the caches).
     */
    static Change change(PathMap.Cells cells, int[] box, PathMap.Cells before, Set<Long> had, List<PathMap> maps,
                         Set<Long> bare, double px, double py, double pz) {
        long[] make = new long[4096];
        int count = 0;
        Set<Long> seen = new HashSet<>();
        int x0 = box[0], y0 = box[1], z0 = box[2], x1 = x0 + box[3], y1 = y0 + box[4], z1 = z0 + box[5];
        for (int y = y0; y < y1; y++) {
            for (int z = z0; z < z1; z++) {
                for (int x = x0; x < x1; x++) {
                    // Air, or a block not full every way (a bamboo stalk, a carpet): the faces round it may show.
                    int shape = cells.shape(x, y, z);
                    if ((shape & PathMap.FULL) == PathMap.FULL) {
                        // A heart's or a cache's own cell too: the rock it touches carries the web under it, so that no
                        // clean outline of the block is left where it stood once it is broken or taken (the owner,
                        // 2026-11-28).
                        if (!bare.contains(VeinTrace.key(x, y, z))) {
                            continue;
                        }
                        shape = 0;
                    }
                    if (!reached(maps, x, y, z)) {
                        continue;
                    }
                    for (int k = 0; k < 6; k++) {
                        int nx = x + DX[k], ny = y + DY[k], nz = z + DZ[k];
                        if (nx < x0 || ny < y0 || nz < z0 || nx >= x1 || ny >= y1 || nz >= z1
                                || cells.open(nx, ny, nz) || bare.contains(VeinTrace.key(nx, ny, nz))) {
                            continue; // air, beyond what was read, or a heart or a cache
                        }
                        // Only a face the block really has there (none on a bamboo stalk's or a fence's sides in the
                        // air: the owner, 2026-12-06, «с бамбуком ведет себя косячно»), or a stair's top over its
                        // step's quarters (see face), and not under this cell's block, but for the floor under a low
                        // one: on that one's top (raised, see face), «не ложиться на настилы».
                        int beside = cells.shape(nx, ny, nz);
                        if ((beside >> (k ^ 1) & 1) == 0 && (k != 0 || steps(beside) == 0)
                                || (shape >> k & 1) != 0 && (k != 0 || (shape >> PathMap.LOW & 15) == 0)) {
                            continue;
                        }
                        long key = key(nx, ny, nz, k ^ 1);
                        seen.add(key);
                        if (had.contains(key) && (before == null || !creasesChanged(before, cells, key))) {
                            continue;
                        }
                        if (count == make.length) {
                            make = Arrays.copyOf(make, count * 2);
                        }
                        make[count++] = key;
                    }
                }
            }
        }
        long[] gone = had.stream().filter(k -> !seen.contains(k)).mapToLong(Long::longValue).toArray();
        long[] near = new long[count];
        for (int i = 0; i < count; i++) {
            double dx = x(make[i]) - px, dy = y(make[i]) - py, dz = z(make[i]) - pz;
            near[i] = (long) Math.min(Integer.MAX_VALUE, (dx * dx + dy * dy + dz * dz) * 16) << 32 | i;
        }
        Arrays.sort(near);
        long[] sorted = new long[count];
        for (int i = 0; i < count; i++) {
            sorted[i] = make[(int) near[i]];
        }
        return new Change(gone, sorted);
    }

    private static boolean reached(List<PathMap> maps, int x, int y, int z) {
        for (PathMap m : maps) {
            if (m != null && !Double.isNaN(m.at(x + 0.5, y + 0.5, z + 0.5))) {
                return true;
            }
        }
        return false;
    }

    /** Whether any cell beside the face's open cell across its edges is rock in one of the readings and not the other. */
    private static boolean creasesChanged(PathMap.Cells before, PathMap.Cells now, long key) {
        int dir = dir(key), ax = x(key) + DX[dir], ay = y(key) + DY[dir], az = z(key) + DZ[dir];
        int[] a = SwallowBlots.AXIS_U[dir], b = SwallowBlots.AXIS_V[dir];
        if (before.shape(ax, ay, az) != now.shape(ax, ay, az)) {
            return true; // a carpet laid on it or taken off: the web up or down
        }
        for (int e = 0; e < 4; e++) {
            int[] axis = e < 2 ? a : b;
            int sign = e % 2 == 0 ? 1 : -1;
            int cx = ax + sign * axis[0], cy = ay + sign * axis[1], cz = az + sign * axis[2];
            if (before.open(cx, cy, cz) != now.open(cx, cy, cz) || before.shape(cx, cy, cz) != now.shape(cx, cy, cz)) {
                return true;
            }
        }
        return false;
    }

    /** The face of {@code key} with its web, as near a heart as its open cell's floor is by way on {@code maps}. */
    public static Face face(PathMap.Cells cells, long key, List<PathMap> maps) {
        return face(cells, key, maps, 1);
    }

    /** As above, a heart thickening it by {@code share} of what it does in the hollow. */
    public static Face face(PathMap.Cells cells, long key, List<PathMap> maps, double share) {
        return face(cells, key, maps, share, 0);
    }

    /** As above, thickened at least as much as {@code least} of a heart's own place does, however far from one. */
    public static Face face(PathMap.Cells cells, long key, List<PathMap> maps, double share, double least) {
        int[] texels = WebTexels.texels(cells, x(key), y(key), z(key), dir(key), maps, share, least);
        if (dir(key) == 1) {
            // A stair read as it stands (the owner, 2026-12-13: «тот же баг с лестницами»): on its top over its
            // step's quarters, and on the floor under it (raised onto its lower step) off them.
            int own = steps(cells.shape(x(key), y(key), z(key))), over = steps(cells.shape(x(key), y(key) + 1, z(key)));
            int keep = own != 0 ? own : over != 0 ? ~over & 15 : 15;
            if (keep != 15) {
                // On a floor's face u runs along z, v along x: the quarter of a texel is x + 2 z by the cell's halves.
                texels = Arrays.stream(texels).filter(t -> (keep >> (v(t) >> 3 | u(t) >> 3 << 1) & 1) != 0).toArray();
            }
        }
        Face f = new Face(key, texels);
        f.raise = raise(cells, key);
        return f;
    }

    /** The quarters of a stair's step standing up to its cell's top ({@link PathMap#STAIR}; 0: none, or upside down). */
    private static int steps(int shape) {
        return (shape & PathMap.HANG) != 0 ? 0 : shape >> PathMap.STAIR & 15;
    }

    /** How far above its block's top a floor face's web lies: on the top of the low block over it (blocks), else 0. */
    static float raise(PathMap.Cells cells, long key) {
        return dir(key) != 1 ? 0 : (cells.shape(x(key), y(key) + 1, z(key)) >> PathMap.LOW & 15) / 16f;
    }

    /** 0..1: how near a heart a place this many blocks of way from it is, for the web's thickening. */
    static double heart(double s) {
        return WebTexels.heart(s);
    }

    /** {@link WebTexels#texels(PathMap.Cells, int, int, int, int, double)}. */
    static int[] texels(PathMap.Cells cells, int bx, int by, int bz, int dir, double heart) {
        return WebTexels.texels(cells, bx, by, bz, dir, heart);
    }

    /**
     * The texels at rest as few rectangles, each shade apart, packed: u0, v0, u1 - 1, v1 - 1 (4 bits each), the shade
     * (2 bits).
     */
    static int[] rects(int[] texels) {
        int[] rows = new int[64], tmp = new int[4 * 256], out = new int[texels.length];
        for (int t : texels) {
            rows[shade(t) * 16 + v(t)] |= 1 << u(t);
        }
        int n = 0;
        for (int s = 0; s < 4; s++) {
            int c = SwallowBlots.rects(rows, s * 16, tmp);
            for (int k = 0; k < c; k++) {
                out[n++] = tmp[4 * k] | tmp[4 * k + 1] << 4 | (tmp[4 * k + 2] - 1) << 8 | (tmp[4 * k + 3] - 1) << 12
                        | s << 16;
            }
        }
        return Arrays.copyOf(out, n);
    }

    /**
     * The open cell's way from each heart of {@code maps} (a null map: none) taken at its floor, so the floor, the
     * walls and the ceiling of a passage light together, and how it changes along x and along z: three floats a heart.
     */
    public static float[] ways(PathMap.Cells cells, List<PathMap> maps, int ax, int ay, int az) {
        int[] f = WebTexels.floor(cells, ax, ay, az);
        float[] w = new float[3 * maps.size()];
        for (int h = 0; h < maps.size(); h++) {
            PathMap m = maps.get(h);
            double c = m == null ? Double.NaN : m.at(f[0] + 0.5, f[1] + 0.5, f[2] + 0.5);
            w[3 * h] = (float) c;
            w[3 * h + 1] = (float) slope(c, column(cells, m, f, 1, 0), column(cells, m, f, -1, 0));
            w[3 * h + 2] = (float) slope(c, column(cells, m, f, 0, 1), column(cells, m, f, 0, -1));
        }
        return w;
    }

    /** The way at the floor of the column beside the floor cell {@code f} (one step up at most), or NaN. */
    private static double column(PathMap.Cells cells, PathMap m, int[] f, int dx, int dz) {
        int x = f[0] + dx, z = f[2] + dz;
        if (m == null) {
            return Double.NaN;
        }
        if (cells.open(x, f[1], z)) {
            int[] g = WebTexels.floor(cells, x, f[1], z);
            return m.at(g[0] + 0.5, g[1] + 0.5, g[2] + 0.5);
        }
        return cells.open(x, f[1] + 1, z) ? m.at(x + 0.5, f[1] + 1.5, z + 0.5) : Double.NaN;
    }

    private static double slope(double c, double plus, double minus) {
        boolean p = !Double.isNaN(plus), m = !Double.isNaN(minus);
        double g = p && m ? (plus - minus) / 2 : p ? plus - c : m ? c - minus : 0;
        return Double.isNaN(g) ? 0 : Math.max(-1.5, Math.min(1.5, g));
    }

    /**
     * The way from heart {@code h} at texel {@code t} of the face (from its {@link Face#ways}, along the slope at the
     * texel's place in the cell), its own lag added.
     */
    public static double way(Face f, int h, int t) {
        float[] w = f.ways;
        int[] o = SwallowBlots.ORIGIN[f.dir], a = SwallowBlots.AXIS_U[f.dir], b = SwallowBlots.AXIS_V[f.dir];
        double fu = (u(t) + 0.5) / 16, fv = (v(t) + 0.5) / 16;
        double dx = o[0] + a[0] * fu + b[0] * fv - DX[f.dir] - 0.5, dz = o[2] + a[2] * fu + b[2] * fv - DZ[f.dir] - 0.5;
        return w[3 * h] + w[3 * h + 1] * dx + w[3 * h + 2] * dz + lag(t);
    }

    /** How bright a heart's beat is this far along the way from it (blocks): all of it at the heart, dimmer out. */
    public static double strength(double s) {
        return FAR_STRENGTH + (1 - FAR_STRENGTH) * Math.exp(-Math.max(0, s) / FALL);
    }

    /**
     * How much of a heart's light is left this far along its way ({@code own}) where another heart that counts is
     * {@code other} blocks of way off (NaN: none): none where the two ways are equal, all of it {@link #BORDER} in.
     */
    static double border(double own, double other) {
        if (Double.isNaN(other)) {
            return 1;
        }
        double x = (other - own) / BORDER;
        return !(x > 0) ? 0 : x >= 1 ? 1 : x * x * (3 - 2 * x);
    }

    /**
     * Whether the beats of hearts {@code h} and {@code g} run the same way through the place whose {@link #ways} are
     * {@code w}: their ways there slope alike (within some 45 degrees), as down a way that leads to both, a twin off
     * its heart's way. Their regions do not meet there, so no {@link #border}: the nearer alone lights it. With the
     * border, where the two ways were about as long it put out both, and the web stayed dark all the way from where the
     * twin's way came off (the owner, 2026-11-29: «лоза просто не светит дальше»).
     */
    static boolean together(float[] w, int h, int g) {
        double dot = w[3 * h + 1] * w[3 * g + 1] + w[3 * h + 2] * w[3 * g + 2];
        double hh = w[3 * h + 1] * w[3 * h + 1] + w[3 * h + 2] * w[3 * h + 2];
        double gg = w[3 * g + 1] * w[3 * g + 1] + w[3 * g + 2] * w[3 * g + 2];
        return dot > 0 && dot * dot > 0.5 * hh * gg;
    }

    /**
     * The light level (0 unlit, else 1..6 as {@link PulseShade#shade} gives) of a texel with its own number {@code n}
     * at {@code t} along a band's tail, the band this strong: a weak band lights fewer texels, in darker shades.
     */
    public static int level(double t, double n, double strength) {
        int level = PulseShade.shade(t, n, strength, false);
        return level > 2 && strength < DIM ? level - 2 : level;
    }

    /** As {@link #level(double, double, double)} for {@code texel}'s own number, which of its pair it takes looked up. */
    public static int level(double t, int texel, double strength) {
        int level = PulseShade.shade(t, n(texel), strength, false, ODD[texel >> 12 & 255]);
        return level > 2 && strength < DIM ? level - 2 : level;
    }

    /** {@link PulseShade#odd} of each of the 256 own numbers a texel can have (costly worked out texel by texel). */
    private static final boolean[] ODD = new boolean[256];

    static {
        for (int k = 0; k < 256; k++) {
            ODD[k] = PulseShade.odd(n(k << 12));
        }
    }
}
