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
     * A cord over {@code faces} along {@code line} ({@link SurfacePath#line}), from its root (arc 0) to what it holds,
     * smeared over the rock from its start to its end (the owner, 2026-11-28: «все сплетения не должны ложиться в один
     * блок, они все размазано идут из одной начальной к конечной точке может каким-то шумом»): a sinew twisted like a
     * rope wandering off the line and back, two thinner ones each wandering its own way beside it, crossing it and
     * parting from it, and flecks of flesh between and about them, the whole wider than a block in places and never a
     * straight band; all of it gathered at both ends. It lies on the faces of the line and, where {@code rock} is told,
     * on those round them. Each texel's {@link Tile#arc} is the blocks along the line from the root, {@link Tile#group}
     * its turn (0: an edge, a fleck).
     */
    public static List<Tile> cord(SurfacePath.Solid rock, long[] faces, double[] line, int family, long seed) {
        return cord(rock, faces, line, family, seed, 0.7);
    }

    /** As above, its width swelling and thinning by {@code swell} texels either way along it (a living thing's: more). */
    public static List<Tile> cord(SurfacePath.Solid rock, long[] faces, double[] line, int family, long seed, double swell) {
        Random random = new Random(seed ^ 0x42524149L);
        double turn = 4.2 + 1.2 * random.nextDouble(), phase = random.nextDouble() * 64;
        int salt = random.nextInt(1 << 20);
        double total = SurfacePath.length(line);
        Map<Long, Tile> tiles = new LinkedHashMap<>();
        List<double[]> runs = new ArrayList<>(); // each stretch of it on a face: where it starts, its way, how long, its arc
        List<Tile> runTiles = new ArrayList<>();
        double[] starts = new double[line.length / 3];
        for (int i = 0; i < faces.length; i++) {
            double ax = line[3 * i], ay = line[3 * i + 1], az = line[3 * i + 2];
            double bx = line[3 * i + 3], by = line[3 * i + 4], bz = line[3 * i + 5];
            double length = 16 * Math.sqrt(sq(bx - ax) + sq(by - ay) + sq(bz - az));
            starts[i + 1] = starts[i] + length / 16;
            Tile tile = tiles.computeIfAbsent(faces[i], Tile::on);
            if (length < 1e-4) {
                continue;
            }
            double[] a = tile.uv(ax, ay, az), b = tile.uv(bx, by, bz);
            runs.add(new double[]{a[0], a[1], (b[0] - a[0]) / length, (b[1] - a[1]) / length, length, starts[i]});
            runTiles.add(tile);
        }
        // The faces round the line's own, two faces out: what is smeared off the line lies on them.
        for (int ring = 0; rock != null && ring < 2; ring++) {
            for (long face : new ArrayList<>(tiles.keySet())) {
                for (int e = 0; e < 6; e++) {
                    long next = e >> 1 == SurfacePath.side(face) >> 1 ? face : SurfacePath.next(rock, face, e);
                    if (SurfacePath.open(rock, next)) {
                        tiles.computeIfAbsent(next, Tile::on);
                    }
                }
            }
        }
        double[] p = new double[3], near = new double[2];
        for (Tile tile : tiles.values()) {
            for (int c = 0; c < 256; c++) {
                int u = c & 15, v = c >> 4;
                tile.point(u + 0.5, v + 0.5, 0, p);
                nearest(line, starts, p[0], p[1], p[2], near);
                if (near[0] > 1.7) {
                    continue;
                }
                double s = near[1], gathered = Math.min(1, Math.min(s, total - s) / 0.9);
                // Three smooth numbers of the place: what pushes each sinew off the line its own way.
                double wx = push(p, salt);
                double wy = push(p, salt + 1);
                double wz = push(p, salt + 2);
                // Along its face only: pushed off the face, a sinew would leave it.
                wx = tile.side >> 1 == 2 ? 0 : wx;
                wy = tile.side >> 1 == 0 ? 0 : wy;
                wz = tile.side >> 1 == 1 ? 0 : wz;
                double off = gathered;
                // Flecks about it, as far off the line as it is smeared there, fewer farther off.
                nearest(line, starts, p[0] + 0.5 * off * wz, p[1] + 0.5 * off * wx, p[2] + 0.5 * off * wy, near);
                double reach = (6 + 5 * gathered + (2 + swell) * 1.6 * wobble(s * 0.8 + phase)) / 16;
                double fleck = noise(p[0] * 5.1, p[1] * 5.1, p[2] * 5.1, salt + 3);
                if (near[0] < reach && fleck > 0.3 + 0.4 * near[0] / reach) {
                    tile.set(u, v, 0, fleck > 0.62 ? Tile.BODY : fleck > 0.47 + 0.3 * near[0] / reach ? Tile.SHADE : Tile.RIM,
                            (float) s, 0);
                }
                // The two thinner sinews, each pushed its own way.
                for (int k = 0; k < 2; k++) {
                    double sx = k == 0 ? wx : -wy, sy = k == 0 ? wy : wz, sz = k == 0 ? wz : -wx;
                    nearest(line, starts, p[0] + 1.5 * off * sx, p[1] + 1.5 * off * sy, p[2] + 1.5 * off * sz, near);
                    double wide = (1.8 + 0.6 * wobble(s * 1.7 + phase + 31 * k)) / 16;
                    if (near[0] < wide) {
                        tile.set(u, v, 0, near[0] > wide - 0.7 / 16 ? Tile.RIM : fleck > 0.6 ? Tile.CREST
                                : Tile.BODY, (float) s, 0);
                    }
                }
                // The thick one, twisted like a rope: its turns slant across it with a dark groove between two.
                nearest(line, starts, p[0] + 0.5 * off * wy, p[1] + 0.5 * off * wz, p[2] + 0.5 * off * wx, near);
                double wide = (3.2 + swell * 0.5 * wobble(s * 1.4 + phase) + 1.1 * Math.max(0, 1 - s / 0.6)
                        + 0.7 * Math.max(0, 1 - (total - s) / 0.5)) / 16;
                if (near[0] < wide) {
                    double tube = Math.sqrt(Math.max(0, 1 - sq(near[0] / wide)));
                    double at = (16 * s + 16 * near[0] * (wx > 0 ? 1 : -1) + phase) / turn, within = at - Math.floor(at);
                    if (near[0] > wide - 1.0 / 16) {
                        tile.set(u, v, 0, Tile.RIM, (float) s, 0);
                        if (tile.n[c] > 0.6) {
                            tile.h[c] = Float.NaN; // a ragged edge
                        }
                    } else if (within < 0.24) {
                        tile.set(u, v, 0, Tile.RIM, (float) s, 0);
                    } else {
                        tile.set(u, v, 0, within > 0.34 && within < 0.52 && tube > 0.8 ? Tile.CREST : within < 0.66 ? Tile.BRIGHT
                                : Tile.BODY, (float) s, 1 + (int) Math.floorMod((long) Math.floor(at), 3L));
                    }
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
                            tile.set(u, v, 0, q > reach - 1.5 || d > wide / 2 - 0.2 && wide > 1.4 ? Tile.RIM
                                    : Tile.BODY, s, 0);
                        }
                    }
                }
            }
        }
        tiles.values().removeIf(tile -> !runTiles.contains(tile) && !java.util.stream.IntStream.range(0, 256).anyMatch(tile::has));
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

    /**
     * How far the point ({@code x, y, z}) lies from {@code line} ({@code into[0]}, blocks) and how far along the line
     * the nearest point of it is ({@code into[1]}; {@code starts}: where each of its stretches starts along it).
     */
    private static void nearest(double[] line, double[] starts, double x, double y, double z, double[] into) {
        double best = Double.MAX_VALUE, at = 0;
        for (int i = 0; i + 5 < line.length; i += 3) {
            double ax = line[i], ay = line[i + 1], az = line[i + 2];
            double dx = line[i + 3] - ax, dy = line[i + 4] - ay, dz = line[i + 5] - az, len = dx * dx + dy * dy + dz * dz;
            double t = len < 1e-9 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy + (z - az) * dz) / len));
            double d = sq(x - ax - t * dx) + sq(y - ay - t * dy) + sq(z - az - t * dz);
            if (d < best) {
                best = d;
                at = starts[i / 3] + t * Math.sqrt(len);
            }
        }
        into[0] = Math.sqrt(best);
        into[1] = at;
    }

    /** What pushes a sinew off its line at {@code p}, about -1 to 1: a slow wander and a quicker one over it. */
    private static double push(double[] p, int salt) {
        return 2 * (noise(p[0] * 0.5, p[1] * 0.5, p[2] * 0.5, salt) - 0.5) + 0.7 * (noise(p[0] * 1.3, p[1] * 1.3, p[2] * 1.3, salt + 9) - 0.5);
    }

    /** A smooth number of a place, 0 to 1, changing over about a block of ({@code x, y, z}). */
    static double noise(double x, double y, double z, int salt) {
        long a = (long) Math.floor(x), b = (long) Math.floor(y), c = (long) Math.floor(z);
        double fx = x - a, fy = y - b, fz = z - c;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        fz = fz * fz * (3 - 2 * fz);
        double sum = 0;
        for (int k = 0; k < 8; k++) {
            sum += Tile.unit(a + (k & 1) + 7919L * salt, b + (k >> 1 & 1), c + (k >> 2))
                    * ((k & 1) == 0 ? 1 - fx : fx) * ((k >> 1 & 1) == 0 ? 1 - fy : fy) * ((k >> 2) == 0 ? 1 - fz : fz);
        }
        return sum;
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
