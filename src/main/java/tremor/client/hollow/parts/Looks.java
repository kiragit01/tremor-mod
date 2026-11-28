package tremor.client.hollow.parts;

import java.util.ArrayDeque;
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
    /** A free plug's two skins stand this far either side of its middle (texels). */
    public static final float PLUG_HALF = 3;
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

    // ---- the plug ----

    /**
     * The plug across a way: {@code cells} ({@code x, y, z} of each) are the open cells of the way's section it
     * shuts, all in one plane across {@code way} (the side the way runs toward, from where it is come at). Two skins,
     * one facing each way, {@link #PLUG_HALF} texels either side of the cells' middle. {@link #FLESH}: lobes of flesh
     * pressed together round a small hole, seams between them, a rim round it all; {@link #WEB}: strands of the web
     * grown across from the walls into a knot, with the dark of the way showing between them. A texel's
     * {@link Tile#arc} is its texels from the plug's middle (it opens from the middle out), {@link Tile#group} its
     * lobe or strand.
     */
    public static List<Tile> plug(int[] cells, int way, int family, long seed) {
        Random random = new Random(seed ^ 0x504C5547L);
        boolean alongX = SurfacePath.DX[way] != 0;
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE, low = Integer.MAX_VALUE, top = Integer.MIN_VALUE;
        for (int i = 0; i < cells.length; i += 3) {
            int a = alongX ? cells[i + 2] : cells[i];
            min = Math.min(min, a);
            max = Math.max(max, a);
            low = Math.min(low, cells[i + 1]);
            top = Math.max(top, cells[i + 1]);
        }
        int w = 16 * (max - min + 1), h = 16 * (top - low + 1);
        boolean[][] open = new boolean[w][h];
        for (int i = 0; i < cells.length; i += 3) {
            int a = (alongX ? cells[i + 2] : cells[i]) - min, b = cells[i + 1] - low;
            for (int p = 0; p < 256; p++) {
                open[16 * a + (p & 15)][16 * b + (p >> 4)] = true;
            }
        }
        float[][] high = new float[w][h], arc = new float[w][h];
        byte[][] role = new byte[w][h], group = new byte[w][h];
        for (float[] row : high) {
            Arrays.fill(row, Float.NaN);
        }
        double ci = 0, cj = 0;
        int count = 0;
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                if (open[i][j]) {
                    ci += i + 0.5;
                    cj += j + 0.5;
                    count++;
                }
            }
        }
        ci /= count;
        cj /= count;
        int[][] wall = distance(open, w, h, null);
        if (family != WEB) {
            lobes(open, wall, w, h, ci, cj, random, high, role, arc, group);
        } else {
            strands(open, wall, w, h, ci + 4 * (random.nextDouble() - 0.5), cj + 5 * (random.nextDouble() - 0.5),
                    random, high, role, arc, group);
        }
        // Onto the two skins of each cell.
        List<Tile> tiles = new ArrayList<>();
        int front = way ^ 1;
        Map<Long, Tile[]> byCell = new LinkedHashMap<>();
        double[] p = new double[3];
        for (int i = 0; i < cells.length; i += 3) {
            int x = cells[i], y = cells[i + 1], z = cells[i + 2];
            Tile[] pair = new Tile[2];
            for (int k = 0; k < 2; k++) {
                int side = k == 0 ? front : way;
                // The skin's plane: PLUG_HALF texels off the cell's middle toward where it faces.
                double plane = 0.5 + (SurfacePath.DX[side] + SurfacePath.DZ[side]) * PLUG_HALF / 16;
                double shift = plane - (SurfacePath.DX[side] + SurfacePath.DZ[side] > 0 ? 1 : 0);
                Tile tile = new Tile(x + (alongX ? shift : 0), y, z + (alongX ? 0 : shift), side, true);
                tile.floor = family != WEB ? -PLUG_HALF : 0;
                tile.twoSided = family != FLESH;
                pair[k] = tile;
                if (family != WEB || k == 0) {
                    tiles.add(tile);
                }
            }
            byCell.put((long) x << 40 ^ (long) (y & 0xFFF) << 28 ^ z & 0xFFFFFFFL, pair);
            int a = (alongX ? z : x) - min, b = y - low;
            for (int q = 0; q < 256; q++) {
                int gi = 16 * a + (q & 15), gj = 16 * b + (q >> 4);
                if (Float.isNaN(high[gi][gj])) {
                    continue;
                }
                for (int k = 0; k < 2; k++) {
                    Tile tile = pair[k];
                    double wx = alongX ? x : min + (gi + 0.5) / 16, wz = alongX ? min + (gi + 0.5) / 16 : z;
                    double[] uv = tile.uv(wx, low + (gj + 0.5) / 16, wz);
                    int u = (int) Math.floor(uv[0]), v = (int) Math.floor(uv[1]);
                    tile.set(u, v, high[gi][gj], role[gi][gj], arc[gi][gj], group[gi][gj]);
                }
            }
        }
        // Each skin's neighbours, so that no wall is drawn between two cells of one skin.
        for (int i = 0; i < cells.length; i += 3) {
            Tile[] pair = byCell.get((long) cells[i] << 40 ^ (long) (cells[i + 1] & 0xFFF) << 28 ^ cells[i + 2] & 0xFFFFFFFL);
            for (int k = 0; k < 2; k++) {
                Tile tile = pair[k];
                for (int e = 0; e < 4; e++) {
                    tile.point(e == 0 ? -8 : e == 1 ? 24 : 8, e == 2 ? -8 : e == 3 ? 24 : 8, 0, p);
                    Tile[] beside = byCell.get((long) Math.floor(alongX ? cells[i] : p[0]) << 40
                            ^ ((long) Math.floor(p[1]) & 0xFFF) << 28 ^ (long) Math.floor(alongX ? p[2] : cells[i + 2]) & 0xFFFFFFFL);
                    tile.next[e] = beside == null ? null : beside[k];
                }
            }
        }
        return tiles;
    }

    /**
     * {@link #FLESH}: blades of flesh wound shut round the middle as an iris is, each standing high at its leading
     * edge and sloping down to where it tucks under the next (a dark seam at that step's foot), all of them curling
     * one way and higher toward the middle; a small hole in the very middle; a twisted rim against the rock. Lighter
     * on its crests and darker at its feet, so that it bulges from in front too.
     */
    private static void lobes(boolean[][] open, int[][] wall, int w, int h, double ci, double cj, Random random,
                              float[][] high, byte[][] role, float[][] arc, byte[][] group) {
        int blades = 6 + random.nextInt(2);
        double[] seam = new double[blades];
        double base = random.nextDouble() * 6.283, curl = (random.nextBoolean() ? 1 : -1) * (0.045 + 0.02 * random.nextDouble());
        double turn = 4.4 + random.nextDouble();
        for (int m = 0; m < blades; m++) {
            seam[m] = base + 6.283 * (m + 0.35 * (random.nextDouble() - 0.5)) / blades;
        }
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                if (!open[i][j]) {
                    continue;
                }
                double di = i + 0.5 - ci, dj = j + 0.5 - cj, r = Math.hypot(di, dj), th = Math.atan2(dj, di);
                arc[i][j] = (float) r;
                int thick = (int) Math.max(1, Math.min(3, Math.round(2 + 1.3 * wobble(th * 4.5 + turn))));
                if (wall[i][j] <= thick) {
                    // The rim it is drawn tight by: a texel to three of it against the rock, ragged, standing out,
                    // twisted as the cord; its inner edge a crest, here and there.
                    double at = (th * 0.5 * Math.max(w, h) / 3.14 + wall[i][j] + 0.8 * wobble(th * 3)) / turn;
                    high[i][j] = 1 + thick;
                    role[i][j] = at - Math.floor(at) < 0.26 ? Tile.RIM : wall[i][j] == thick && thick > 1 ? Tile.CREST : Tile.BODY;
                    group[i][j] = RIM_GROUP;
                    continue;
                }
                if (r < 1.2) {
                    continue; // the hole in the very middle
                }
                // Its blade: the one whose leading seam lies nearest behind it, the seams curling with the distance.
                double unwound = th - curl * r, past = 9;
                int blade = 0;
                for (int m = 0; m < blades; m++) {
                    double off = unwound - seam[m] - 6.283 * Math.floor((unwound - seam[m]) / 6.283);
                    if (off < past) {
                        past = off;
                        blade = m;
                    }
                }
                double next = seam[(blade + 1) % blades] - seam[blade];
                double span = next - 6.283 * Math.floor(next / 6.283), across = past / span;
                double lip = Math.max(0, Math.min(1, (11 - r) / 8));
                int tall = (int) Math.round(1 + (1 - across) * (2.2 + 1.8 * lip));
                high[i][j] = tall;
                boolean foot = (span - past) * r < 1.1;
                role[i][j] = foot ? Tile.RIM : past * r < 1.05 ? Tile.CREST : past * r < 2.2 || tall >= 4 ? Tile.BRIGHT
                        : tall >= 2 ? Tile.BODY : Tile.SHADE;
                group[i][j] = (byte) (blade + 1);
            }
        }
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

    /** {@link #WEB}: strands from the rock all round into a knot, sagging, a few threads between them. */
    private static void strands(boolean[][] open, int[][] wall, int w, int h, double ci, double cj, Random random,
                                float[][] high, byte[][] role, float[][] arc, byte[][] group) {
        List<int[]> rim = new ArrayList<>();
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                if (open[i][j] && wall[i][j] == 1) {
                    rim.add(new int[]{i, j});
                }
            }
        }
        int count = 10 + random.nextInt(3);
        double turn = random.nextDouble() * 6.283;
        double[][] ends = new double[count][];
        for (int s = 0; s < count; s++) {
            // The rim's texel nearest its own bearing from the knot: all round, none two the same way.
            double bearing = turn + 6.283 * (s + 0.5 * (random.nextDouble() - 0.5)) / count, best = 9;
            int[] at = rim.get(0);
            for (int[] q : rim) {
                double off = Math.abs(Math.IEEEremainder(Math.atan2(q[1] + 0.5 - cj, q[0] + 0.5 - ci) - bearing, 6.283));
                if (off < best) {
                    best = off;
                    at = q;
                }
            }
            ends[s] = new double[]{at[0] + 0.5, at[1] + 0.5};
            double length = Math.hypot(ends[s][0] - ci, ends[s][1] - cj), sag = 0.12 * length * random.nextDouble();
            for (double t = 0; t <= 1; t += 0.2 / Math.max(1, length)) {
                double x = ci + (ends[s][0] - ci) * t, y = cj + (ends[s][1] - cj) * t - sag * 4 * t * (1 - t);
                double wide = 1.7 + 2.2 * sq(1 - t) + 1.6 * sq(sq(t));
                dab(open, wall, w, h, x, y, wide, high, role, arc, group, s + 1, ci, cj);
            }
        }
        for (int k = 0; k < 2 * count; k++) {
            // A thread between two strands next to each other, nearer the knot and farther out.
            int a = k % count, b = (k + 1) % count;
            double from = k < count ? 0.25 : 0.55, ta = from + 0.25 * random.nextDouble(), tb = from + 0.25 * random.nextDouble();
            double ax = ci + (ends[a][0] - ci) * ta, ay = cj + (ends[a][1] - cj) * ta;
            double bx = ci + (ends[b][0] - ci) * tb, by = cj + (ends[b][1] - cj) * tb;
            if (random.nextDouble() < 0.75) {
                double length = Math.hypot(bx - ax, by - ay);
                for (double t = 0; t <= 1; t += 0.3 / Math.max(1, length)) {
                    dab(open, wall, w, h, ax + (bx - ax) * t, ay + (by - ay) * t - 0.08 * length * 4 * t * (1 - t), 1.1, high,
                            role, arc, group, count + 1, ci, cj);
                }
            }
        }
        double knot = 5 + 1.5 * random.nextDouble();
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                double r = Math.hypot(i + 0.5 - ci, j + 0.5 - cj);
                if (open[i][j] && r < knot * (1 + 0.15 * Math.sin(3 * Math.atan2(j - cj, i - ci) + turn))) {
                    high[i][j] = 0;
                    role[i][j] = r > knot - 1.2 ? Tile.RIM : Tile.unit(i, j, 3) > 0.6 ? Tile.BRIGHT : Tile.BODY;
                    arc[i][j] = (float) r;
                    group[i][j] = 0;
                }
            }
        }
    }

    /** A dab of a strand {@code wide} texels across at (x, y): bright in its middle, dark at its edge. */
    private static void dab(boolean[][] open, int[][] wall, int w, int h, double x, double y, double wide, float[][] high,
                            byte[][] role, float[][] arc, byte[][] group, int strand, double ci, double cj) {
        int reach = (int) Math.ceil(wide / 2 + 1);
        for (int i = (int) x - reach; i <= (int) x + reach; i++) {
            for (int j = (int) y - reach; j <= (int) y + reach; j++) {
                if (i < 0 || j < 0 || i >= w || j >= h || !open[i][j]) {
                    continue;
                }
                double d = Math.hypot(i + 0.5 - x, j + 0.5 - y);
                if (d > wide / 2 + 0.2) {
                    continue;
                }
                byte kind = d < 0.55 ? Tile.CREST : d < wide / 2 - 0.45 ? Tile.BODY : Tile.RIM;
                if (Float.isNaN(high[i][j]) || kind > role[i][j]) {
                    high[i][j] = 0;
                    role[i][j] = kind;
                    arc[i][j] = (float) Math.hypot(i + 0.5 - ci, j + 0.5 - cj);
                    group[i][j] = (byte) (wall[i][j] <= 3 ? RIM_GROUP : strand);
                }
            }
        }
    }

    /** Each texel of {@code in}'s steps to the nearest texel out of it (the grid's edge is out). */
    private static int[][] distance(boolean[][] in, int w, int h, int[][] into) {
        int[][] steps = into == null ? new int[w][h] : into;
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                boolean edge = in[i][j] && (i == 0 || j == 0 || i == w - 1 || j == h - 1 || !in[i - 1][j] || !in[i + 1][j]
                        || !in[i][j - 1] || !in[i][j + 1]);
                steps[i][j] = !in[i][j] ? 0 : edge ? 1 : Integer.MAX_VALUE;
                if (edge) {
                    queue.add(new int[]{i, j});
                }
            }
        }
        int[] di = {1, -1, 0, 0}, dj = {0, 0, 1, -1};
        while (!queue.isEmpty()) {
            int[] at = queue.poll();
            for (int k = 0; k < 4; k++) {
                int i = at[0] + di[k], j = at[1] + dj[k];
                if (i >= 0 && j >= 0 && i < w && j < h && steps[i][j] == Integer.MAX_VALUE) {
                    steps[i][j] = steps[at[0]][at[1]] + 1;
                    queue.add(new int[]{i, j});
                }
            }
        }
        return steps;
    }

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
