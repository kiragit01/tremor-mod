package tremor.client.hollow.parts;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import tremor.core.shape.WallSmear;
import tremor.hollow.parts.SurfacePath;

/**
 * The shapes of the hollow's parts in each family of the look (a mock, {@code tremor.hollow.parts.HollowParts}), as
 * {@link Tile}s of texels: the cord (a braid of three strands in a dark sheath, thick against the web's one-texel
 * strands), the boil at a cord's end (a dome with a hot gash down its middle and short roots), the plug across a way.
 * {@link #WEB}: painted flat on the rock, as the web is; {@link #FLESH}: raised out of it a texel or a few, in steps.
 * Ragged by a seed; the same seed, the same shape. Plain Java.
 */
public final class Looks {
    /** The families, in the order of {@code tremor.hollow.parts.HollowParts#FAMILIES}; {@link #SKIN} is shaped as {@link #FLESH}. */
    public static final int WEB = 0, FLESH = 1, SKIN = 2;

    /** The {@link Tile#group} of a plug's rim against the rock, which stays in shreds once the plug is open. */
    public static final int RIM_GROUP = 100;

    private Looks() {
    }

    /** How far from its middle a part's texels lie at most (texels; a plug's rim aside): how far it tears or opens. */
    public static double reach(List<Tile> tiles) {
        double reach = 0;
        for (Tile tile : tiles) {
            for (int c = 0; c < 256; c++) {
                reach = tile.has(c) && tile.group[c] < RIM_GROUP ? Math.max(reach, tile.arc[c]) : reach;
            }
        }
        return reach;
    }

    // ---- the cord ----

    /**
     * A cord over {@code faces} along {@code line} ({@link SurfacePath#line}), from its root (arc 0) to what it holds:
     * a sinew twisted like a rope, its turns slanting across it with a dark groove between two, dark and ragged along
     * its edges, a little thicker and thinner as it goes and thicker at both ends. Each texel's {@link Tile#arc} is the
     * blocks along it from the root, {@link Tile#group} its turn (0 the edge).
     */
    public static List<Tile> cord(long[] faces, double[] line, int family, long seed) {
        return cord(faces, line, family, seed, 0.7);
    }

    /** As above, its width swelling and thinning by {@code swell} texels either way along it (a living thing's: more). */
    public static List<Tile> cord(long[] faces, double[] line, int family, long seed, double swell) {
        Random random = new Random(seed ^ 0x42524149L);
        double turn = 4.2 + 1.2 * random.nextDouble(), phase = random.nextDouble() * 64;
        double total = SurfacePath.length(line);
        Map<Long, Tile> tiles = new LinkedHashMap<>();
        Map<Long, float[][]> nearest = new LinkedHashMap<>();
        List<double[]> runs = new ArrayList<>(); // each stretch of it on a face: where it starts, its way, how long, its arc
        List<Tile> runTiles = new ArrayList<>();
        double from = 0;
        for (int i = 0; i < faces.length; i++) {
            double ax = line[3 * i], ay = line[3 * i + 1], az = line[3 * i + 2];
            double bx = line[3 * i + 3], by = line[3 * i + 4], bz = line[3 * i + 5];
            double length = 16 * Math.sqrt(sq(bx - ax) + sq(by - ay) + sq(bz - az));
            if (length < 1e-4) {
                continue;
            }
            Tile tile = tiles.computeIfAbsent(faces[i], Tile::on);
            float[][] near = nearest.computeIfAbsent(faces[i], k -> {
                float[][] f = new float[3][256];
                Arrays.fill(f[0], Float.MAX_VALUE);
                return f;
            });
            double[] a = tile.uv(ax, ay, az), b = tile.uv(bx, by, bz);
            double tu = (b[0] - a[0]) / length, tv = (b[1] - a[1]) / length;
            runs.add(new double[]{a[0], a[1], tu, tv, length, from});
            runTiles.add(tile);
            // Which way across it is up, on a wall: its turns are lit on that side.
            int[] fu = tremor.core.shape.SwallowBlots.AXIS_U[tile.side], fv = tremor.core.shape.SwallowBlots.AXIS_V[tile.side];
            double up = Math.signum(-tv * fu[1] + tu * fv[1]);
            for (int c = 0; c < 256; c++) {
                double ru = (c & 15) + 0.5 - a[0], rv = (c >> 4) + 0.5 - a[1];
                double along = ru * tu + rv * tv, d = rv * tu - ru * tv; // across: the face's normal times the way
                if (along < 0) {
                    d = Math.copySign(Math.hypot(ru, rv), d);
                    along = 0;
                } else if (along > length) {
                    d = Math.copySign(Math.hypot(ru - (b[0] - a[0]), rv - (b[1] - a[1])), d);
                    along = length;
                }
                if (near[0][c] == Float.MAX_VALUE || Math.abs(d) < Math.abs(near[0][c])) {
                    near[0][c] = (float) d;
                    near[1][c] = (float) (from + along / 16);
                    near[2][c] = (float) (up == 0 ? 1 : up);
                }
            }
            from += length / 16;
        }
        for (Map.Entry<Long, Tile> e : tiles.entrySet()) {
            Tile tile = e.getValue();
            float[][] near = nearest.get(e.getKey());
            for (int c = 0; c < 256; c++) {
                double d = near[0][c], s = near[1][c];
                double wide = 3.8 + swell * wobble(s * 1.4 + phase) + 1.1 * Math.max(0, 1 - s / 0.6)
                        + 0.7 * Math.max(0, 1 - (total - s) / 0.5);
                if (Math.abs(d) > wide) {
                    continue;
                }
                int u = c & 15, v = c >> 4;
                double tube = Math.sqrt(Math.max(0, 1 - sq(d / wide))), at = (16 * s + d + phase) / turn;
                double within = at - Math.floor(at);
                if (Math.abs(d) > wide - 1) {
                    tile.set(u, v, family != WEB ? 1 : 0, Tile.RIM, (float) s, 0);
                    if (tile.n[c] > 0.6) {
                        tile.h[c] = Float.NaN; // a ragged edge
                    }
                } else if (within < 0.24) {
                    tile.set(u, v, family != WEB ? 1 + Math.round(tube) : 0, Tile.RIM, (float) s, 0);
                } else {
                    boolean lit = within < 0.66 && d * near[2][c] > -0.2 * wide, crest = within > 0.34 && within < 0.52 && tube > 0.86;
                    tile.set(u, v, family != WEB ? 1 + Math.round(2 * tube) : 0, crest ? Tile.CREST : lit ? Tile.BRIGHT : Tile.BODY,
                            (float) s, 1 + (int) Math.floorMod((long) Math.floor(at), 3L));
                }
            }
        }
        // Twigs: here and there a short one forks off it over the rock, bending, thinning to a texel, a new weave by
        // every seed (the owner, 2026-11-28: every cord alive, branching, never the same twice). Flat as the web even on
        // a raised cord's rock; it takes the arc of where it forks, so a signal lights it and the slack kills it there.
        for (int k = 0; k < runs.size(); k++) {
            double[] r = runs.get(k);
            Tile tile = runTiles.get(k);
            for (int twigs = random.nextInt(3); twigs > 0; twigs--) {
                double along = r[4] * (0.15 + 0.7 * random.nextDouble());
                double turned = (random.nextBoolean() ? 1 : -1) * (0.55 + 0.8 * random.nextDouble());
                double du = r[2] * Math.cos(turned) - r[3] * Math.sin(turned), dv = r[2] * Math.sin(turned) + r[3] * Math.cos(turned);
                double pu = r[0] + r[2] * along, pv = r[1] + r[3] * along, reach = 5 + 7 * random.nextDouble();
                double bend = (random.nextDouble() - 0.5) * 0.16;
                float s = (float) (r[5] + along / 16);
                for (double q = 0; q < reach; q += 0.5) {
                    double nu = du * Math.cos(bend) - dv * Math.sin(bend);
                    dv = du * Math.sin(bend) + dv * Math.cos(bend);
                    du = nu;
                    pu += 0.5 * du;
                    pv += 0.5 * dv;
                    double wide = 0.7 + 1.4 * (1 - q / reach);
                    for (int u = (int) Math.floor(pu - 1); u <= pu + 1; u++) {
                        for (int v = (int) Math.floor(pv - 1); v <= pv + 1; v++) {
                            double d = Math.hypot(u + 0.5 - pu, v + 0.5 - pv);
                            if (u < 0 || v < 0 || u > 15 || v > 15 || tile.has(v * 16 + u) || d > wide / 2 + 0.25) {
                                continue;
                            }
                            tile.set(u, v, family != WEB ? 1 : 0, q > reach - 1.5 || d > wide / 2 - 0.2 && wide > 1.4 ? Tile.RIM
                                    : Tile.BODY, s, 0);
                        }
                    }
                }
            }
        }
        return new ArrayList<>(tiles.values());
    }

    // ---- the events' flat pieces (the owner's look rule, 2026-11-28: pixels only as flat overlays on faces) ----

    /**
     * A dark hole painted flat on {@code face}, its middle at texel ({@code cu}, {@code cv}): the mouth of an events'
     * knot (a burrow) or plate, whose lips are real blocks over it ({@link EventLooks}). {@code radius} texels along
     * its length, {@code squash} of that across, its length turned {@code turn} on the face's grid; ragged, with gum and
     * short roots of flesh round it. {@link Tile#group} 1 the hole, 2 the flesh round it; {@link Tile#arc} its texels
     * from the middle.
     */
    public static Tile pit(long face, double cu, double cv, long seed, double radius, double squash, double turn) {
        Random random = new Random(seed ^ 0x504954L);
        Tile tile = Tile.on(face);
        double p1 = random.nextDouble() * 6.283, p2 = random.nextDouble() * 6.283;
        for (int c = 0; c < 256; c++) {
            int u = c & 15, v = c >> 4;
            double du = u + 0.5 - cu, dv = v + 0.5 - cv;
            double a = du * Math.cos(turn) + dv * Math.sin(turn), b = (-du * Math.sin(turn) + dv * Math.cos(turn)) / squash;
            double r = Math.hypot(a, b), th = Math.atan2(b, a);
            double edge = radius * (1 + 0.12 * Math.sin(3 * th + p1) + 0.08 * Math.sin(5 * th + p2));
            if (r <= edge) {
                tile.set(u, v, 0, r > edge - 1 ? Tile.RIM : Tile.SHADE, (float) r, 1);
            } else if (r < edge + 1.6 && Tile.unit(u, v, seed) > 0.35
                    || Math.abs(Math.IEEEremainder(th * 5 + p1 + 0.4 * Math.sin(r), 6.283)) < 0.6 && r < edge + 2 + 3 * random.nextDouble()) {
                tile.set(u, v, 0, r > edge + 1.2 ? Tile.RIM : Tile.unit(v, u, seed) > 0.7 ? Tile.CREST : Tile.BODY, (float) r, 2);
            }
        }
        return tile;
    }

    /**
     * The web wound over a held heart (the events' grip, the owner's pick, 2026-11-28): flat threads running
     * diagonally over every open face of the block at ({@code x, y, z}), two ways crossing, each thread its own width
     * and wavering, one thread going on round the block's edges. {@link Tile#group} is one more than the boil a
     * thread hangs on (of {@code holds}): it tears when that many have burst.
     */
    public static List<Tile> wrap(int x, int y, int z, int holds, long seed) {
        Random random = new Random(seed ^ 0x57524150L);
        double[] gap = {5.6 + 2 * random.nextDouble(), 5.6 + 2 * random.nextDouble()};
        double[] phase = {random.nextDouble() * 8, random.nextDouble() * 8};
        List<Tile> tiles = new ArrayList<>();
        double[] p = new double[3];
        for (int side = 1; side < 6; side++) {
            Tile tile = new Tile(x, y, z, side, true);
            for (int c = 0; c < 256; c++) {
                tile.point((c & 15) + 0.5, (c >> 4) + 0.5, 0, p);
                for (int k = 0; k < 2; k++) {
                    double zed = k == 0 ? p[2] : -p[2];
                    double across = (p[0] + p[1] + zed) * 16 / 1.732, along = (p[0] - p[1]) * 16 / 1.414;
                    double at = (across + 1.1 * wobble(along * 0.21 + 9 * k + phase[k])) / gap[k] + phase[k];
                    long thread = (long) Math.floor(at);
                    double within = (at - thread) * gap[k], wide = 2.1 + 1.3 * Tile.unit(thread, k, seed);
                    if (within >= wide) {
                        continue;
                    }
                    boolean crossing = tile.has(c);
                    int owner = (int) (Tile.unit(thread, k + 2, seed) * Math.max(1, holds));
                    tile.set(c & 15, c >> 4, 0, crossing ? Tile.CREST : within < 0.75 || within > wide - 0.75 ? Tile.RIM
                            : Tile.BRIGHT, 0, 1 + owner); // dark-edged, to stand off the heart's own red
                }
            }
            tiles.add(tile);
        }
        return tiles;
    }

    /**
     * The twins' one skin (the events' twin hearts, the owner's pick, 2026-11-28): flesh painted flat on the floor
     * between the hearts at {@code a} and {@code b} ({@code x, y, z} each), a ragged band wider and narrower as it goes,
     * with holes and darker and brighter patches. A texel's {@link Tile#arc} is its blocks from {@code a} along the way
     * to {@code b}: the beat and the count run over it by that.
     */
    public static List<Tile> skin(SurfacePath.Solid rock, int[] a, int[] b, long seed) {
        double dx = b[0] - a[0], dz = b[2] - a[2], len = Math.max(1e-6, Math.hypot(dx, dz));
        dx /= len;
        dz /= len;
        double own = Math.floorMod(seed, 64);
        List<Tile> tiles = new ArrayList<>();
        double[] p = new double[3];
        for (int x = Math.min(a[0], b[0]) - 2; x <= Math.max(a[0], b[0]) + 2; x++) {
            for (int z = Math.min(a[2], b[2]) - 2; z <= Math.max(a[2], b[2]) + 2; z++) {
                for (int y = Math.min(a[1], b[1]) - 2; y <= Math.max(a[1], b[1]); y++) {
                    if (!rock.solid(x, y, z) || rock.solid(x, y + 1, z)) {
                        continue;
                    }
                    Tile tile = Tile.on(SurfacePath.face(x, y, z, 1));
                    boolean any = false;
                    for (int c = 0; c < 256; c++) {
                        tile.point((c & 15) + 0.5, (c >> 4) + 0.5, 0, p);
                        double rx = p[0] - a[0] - 0.5, rz = p[2] - a[2] - 0.5, t = rx * dx + rz * dz;
                        double d = t < 0 ? Math.hypot(rx, rz) : t > len ? Math.hypot(rx - len * dx, rz - len * dz)
                                : Math.abs(rx * dz - rz * dx);
                        t = Math.max(0, Math.min(len, t));
                        double edge = 1.15 + 0.5 * wobble(t * 1.7 + own) + 0.3 * wobble((p[0] - p[2]) * 2.3 + own);
                        if (d > edge) {
                            continue;
                        }
                        double patch = wobble(p[0] * 2.9 + own) * wobble(p[2] * 2.9 + 7 + own);
                        tile.set(c & 15, c >> 4, 0, d > edge - 0.13 ? Tile.RIM : patch > 0.2 ? Tile.BRIGHT : patch < -0.25
                                ? Tile.SHADE : Tile.BODY, (float) t, 0);
                        if (tile.n[c] > (tile.role[c] == Tile.RIM ? 0.55 : 0.92)) {
                            tile.h[c] = Float.NaN; // a ragged edge, a hole
                        } else {
                            any = true;
                        }
                    }
                    if (any) {
                        tiles.add(tile);
                    }
                }
            }
        }
        return tiles;
    }

    /**
     * The top of an ear's membrane (the events' drum) in the block at ({@code x, y, z}), {@code top} blocks over its
     * floor: where the rings run when it hears. A texel's {@link Tile#arc} is its texels from the middle.
     */
    public static Tile drum(int x, int y, int z, double top) {
        Tile tile = new Tile(x, y + top - tremor.core.shape.SwallowBlots.ORIGIN[1][1], z, 1, true);
        for (int c = 0; c < 256; c++) {
            int u = c & 15, v = c >> 4;
            if (u >= 3 && u <= 12 && v >= 3 && v <= 12) {
                tile.set(u, v, 0, Tile.BODY, (float) Math.hypot(u - 7.5, v - 7.5), 0);
            }
        }
        return tile;
    }

    // ---- the boil ----

    /**
     * The boil at a cord's end on {@code face}, its middle at texel ({@code cu}, {@code cv}): a dome, a jagged gash
     * down its middle, short roots running out of it. A texel's {@link Tile#arc} is its texels from the middle;
     * {@link Tile#group} 0 the dome, 1 and up a root.
     */
    public static Tile bud(long face, double cu, double cv, int family, long seed) {
        return bud(face, cu, cv, family, seed, 1);
    }

    /** As above, {@code size} times as big (its dome, its gash and its roots). */
    public static Tile bud(long face, double cu, double cv, int family, long seed, double size) {
        Random random = new Random(seed ^ 0x424F494CL);
        Tile tile = Tile.on(face);
        double radius = (family != WEB ? 5.6 : 5.2) * size, high = (family != WEB ? 5 : 2) * Math.max(0.6, size);
        double p1 = random.nextDouble() * 6.283, p2 = random.nextDouble() * 6.283;
        int roots = 4 + random.nextInt(2);
        double[] bearing = new double[roots], reach = new double[roots];
        for (int j = 0; j < roots; j++) {
            bearing[j] = p1 + 6.283 * (j + 0.6 * (random.nextDouble() - 0.5)) / roots;
            reach[j] = (3.2 + 3.4 * random.nextDouble()) * size;
        }
        for (int c = 0; c < 256; c++) {
            int u = c & 15, v = c >> 4;
            double du = u + 0.5 - cu, dv = v + 0.5 - cv, r = Math.hypot(du, dv), th = Math.atan2(dv, du);
            double edge = radius * (1 + 0.10 * Math.sin(3 * th + p1) + 0.07 * Math.sin(5 * th + p2));
            if (r <= edge) {
                double dome = high * Math.sqrt(Math.max(0, 1 - sq(r / edge)));
                double jag = Math.round(0.8 * Math.sin(v * 1.9 + p2));
                byte role = r > edge - 1.15 ? Tile.RIM : Math.abs(du + jag) <= 1.1 && Math.abs(dv) <= 3 * size ? Tile.CORE
                        : Math.abs(du + jag) <= 2.3 * size && Math.abs(dv) <= 4.2 * size ? Tile.HALO : Tile.BODY;
                tile.set(u, v, (family != WEB ? 1 : 0) + Math.round(dome), role, (float) r, 0);
                if (role == Tile.BODY && dome > 0.7 * high && tile.n[c] > 0.45) {
                    tile.role[c] = Tile.BRIGHT;
                }
                continue;
            }
            for (int j = 0; j < roots; j++) {
                double off = Math.IEEEremainder(th - bearing[j] - 0.25 * Math.sin(r * 0.9 + j), 6.283);
                double out = r - edge, wide = 2.2 - 1.3 * out / reach[j];
                if (out < reach[j] && Math.abs(off) * r < wide / 2 + 0.25) {
                    tile.set(u, v, family != WEB ? 1 : 0, out > reach[j] - 1.3 ? Tile.RIM : Tile.BODY, (float) r, 1 + j);
                }
            }
        }
        return tile;
    }

    // ---- the smear round a plug ----

    /**
     * One face of the flesh smeared over the rock round a plug, as if a density of it gathered there and formed the
     * plug ({@link WallSmear}): hard texels painted flat in every family (raised where it was densest, seen in the game
     * on 2026-11-27, it hid the plug). A texel's {@link Tile#arc} is its blocks from the plug's nearest cell.
     */
    public static Tile smear(WallSmear.Face face) {
        Tile tile = new Tile(face.x(), face.y(), face.z(), face.side(), false);
        for (int c = 0; c < 256; c++) {
            if (face.tone()[c] != WallSmear.NONE) {
                tile.set(c & 15, c >> 4, 0, SMEAR_ROLE[face.tone()[c]], face.from()[c], 0);
            }
        }
        return tile;
    }

    /** What a texel of the smear is, by its tone ({@link WallSmear#DARK}, {@link WallSmear#FLESH}, {@link WallSmear#LIGHT}). */
    private static final byte[] SMEAR_ROLE = {Tile.SHADE, Tile.BODY, Tile.BRIGHT};

    /** A smooth wobble, -1 to 1, along {@code t}. */
    static double wobble(double t) {
        long a = (long) Math.floor(t);
        double f = t - a, e = f * f * (3 - 2 * f);
        return 2 * (Tile.unit(a, 11, 5) * (1 - e) + Tile.unit(a + 1, 11, 5) * e) - 1;
    }

    private static double sq(double d) {
        return d * d;
    }
}
