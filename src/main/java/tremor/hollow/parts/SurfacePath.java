package tremor.hollow.parts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;

import tremor.core.shape.SwallowBlots;

/**
 * The way a cord of the hollow's parts takes over the rock (a mock of the look, {@link HollowParts}): from one face of
 * a block to another over the faces between them, as the creature's web lies (on over the next block, up the face
 * before it at a hollow corner, round the block's own edge at an outer one), along the walls about a block over the
 * floor and never along the floor if a wall will do: the floor carries the thin vein and the web, and a cord is not to
 * be taken for them. Then the line it runs: from its first point across each face to a point of the edge it leaves it
 * by, wandering a little, to its last point. Plain Java; the same on the server (which finds it and times what runs
 * along it) and on every client (which draws it).
 */
public final class SurfacePath {
    /** The step to each side, by Direction ordinal: down, up, north, south, west, east. */
    public static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};
    /** Faces looked at before the search gives up. */
    private static final int MOST = 40_000;
    /** What a floor's face, a roof's, and a wall's face off the band a block over the floor cost more than a step. */
    private static final double FLOOR = 8, ROOF = 3, LOW = 2.5, HIGH = 0.7, HIGHER = 2.2, NO_FLOOR = 4;

    /** Which cells are rock. */
    public interface Solid {
        boolean solid(int x, int y, int z);
    }

    private SurfacePath() {
    }

    /** The face of block (x, y, z) looking along {@code side}, packed. */
    public static long face(int x, int y, int z, int side) {
        return (long) (x & 0x3FFFFFF) << 38 | (long) (z & 0x3FFFFFF) << 12 | (long) (y + 64 & 0x1FF) << 3 | side;
    }

    public static int x(long face) {
        return (int) (face >> 38);
    }

    public static int z(long face) {
        return (int) (face << 26 >> 38);
    }

    public static int y(long face) {
        return (int) (face >> 3 & 0x1FF) - 64;
    }

    public static int side(long face) {
        return (int) (face & 7);
    }

    /** The side that looks along (dx, dy, dz). */
    public static int side(int dx, int dy, int dz) {
        for (int s = 0; s < 6; s++) {
            if (DX[s] == dx && DY[s] == dy && DZ[s] == dz) {
                return s;
            }
        }
        throw new IllegalArgumentException(dx + " " + dy + " " + dz);
    }

    /** Whether {@code face} is a face of rock open to the air. */
    public static boolean open(Solid rock, long face) {
        int x = x(face), y = y(face), z = z(face), s = side(face);
        return rock.solid(x, y, z) && !rock.solid(x + DX[s], y + DY[s], z + DZ[s]);
    }

    /**
     * The face next to {@code face} over its edge toward side {@code e} (a side across its own): up the face before it
     * at a hollow corner, on over the next block, or round the block's own edge.
     */
    public static long next(Solid rock, long face, int e) {
        int x = x(face), y = y(face), z = z(face), s = side(face);
        int nx = DX[s], ny = DY[s], nz = DZ[s], ex = DX[e], ey = DY[e], ez = DZ[e];
        if (rock.solid(x + nx + ex, y + ny + ey, z + nz + ez)) {
            return face(x + nx + ex, y + ny + ey, z + nz + ez, e ^ 1);
        }
        if (rock.solid(x + ex, y + ey, z + ez)) {
            return face(x + ex, y + ey, z + ez, s);
        }
        return face(x, y, z, e);
    }

    /**
     * The faces from {@code from} to {@code to}, both among them, each next to the one before; null if none is found
     * within {@code reach} blocks of {@code from}.
     */
    public static long[] find(Solid rock, long from, long to, int reach) {
        return find(rock, from, to, reach, face -> 0);
    }

    /**
     * As above, {@code extra} added to what lying on each face costs (more, or a little less: a step always costs more
     * than nothing): a cord of its own wandering way.
     */
    public static long[] find(Solid rock, long from, long to, int reach, java.util.function.LongToDoubleFunction extra) {
        if (!open(rock, from) || !open(rock, to)) {
            return null;
        }
        Map<Long, Double> cost = new HashMap<>();
        Map<Long, Long> parent = new HashMap<>();
        PriorityQueue<double[]> queue = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        List<Long> keys = new ArrayList<>();
        cost.put(from, 0.0);
        keys.add(from);
        queue.add(new double[]{0, 0});
        int fx = x(from), fy = y(from), fz = z(from);
        while (!queue.isEmpty() && keys.size() < MOST) {
            double[] head = queue.poll();
            long at = keys.get((int) head[1]);
            if (head[0] > cost.get(at)) {
                continue;
            }
            if (at == to) {
                List<Long> path = new ArrayList<>();
                for (Long k = to; k != null; k = parent.get(k)) {
                    path.add(0, k);
                }
                return path.stream().mapToLong(Long::longValue).toArray();
            }
            int s = side(at);
            for (int e = 0; e < 6; e++) {
                if (e >> 1 == s >> 1) {
                    continue;
                }
                long to2 = next(rock, at, e);
                if (Math.abs(x(to2) - fx) > reach || Math.abs(y(to2) - fy) > reach || Math.abs(z(to2) - fz) > reach) {
                    continue;
                }
                double c = head[0] + Math.max(0.2, 1 + weight(rock, to2) + extra.applyAsDouble(to2));
                Double old = cost.get(to2);
                if (old == null || c < old - 1e-9) {
                    cost.put(to2, c);
                    parent.put(to2, at);
                    keys.add(to2);
                    queue.add(new double[]{c, keys.size() - 1});
                }
            }
        }
        return null;
    }

    /** What lying on {@code face} costs a cord more than a step: nothing on a wall a block over the floor. */
    static double weight(Solid rock, long face) {
        int s = side(face);
        if (s == 1) {
            return FLOOR;
        }
        if (s == 0) {
            return ROOF;
        }
        int ax = x(face) + DX[s], ay = y(face), az = z(face) + DZ[s];
        for (int down = 0; down <= 4; down++) {
            if (rock.solid(ax, ay - down - 1, az)) {
                return down == 1 ? 0 : down == 0 ? LOW : down == 2 ? HIGH : HIGHER;
            }
        }
        return NO_FLOOR;
    }

    /** The point at texel (u, v) of {@code face}, on its grid as the web lays it ({@link SwallowBlots}). */
    public static double[] point(long face, double u, double v) {
        int s = side(face);
        int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
        return new double[]{x(face) + o[0] + (a[0] * u + b[0] * v) / 16, y(face) + o[1] + (a[1] * u + b[1] * v) / 16,
                z(face) + o[2] + (a[2] * u + b[2] * v) / 16};
    }

    /** The middle of {@code face}. */
    public static double[] middle(long face) {
        int s = side(face);
        return new double[]{x(face) + 0.5 + 0.5 * DX[s], y(face) + 0.5 + 0.5 * DY[s], z(face) + 0.5 + 0.5 * DZ[s]};
    }

    /** The side toward which face {@code a} meets face {@code b} next to it ({@link #next}). */
    public static int edge(long a, long b) {
        if (side(a) == side(b)) {
            return side(x(b) - x(a), y(b) - y(a), z(b) - z(a));
        }
        return x(a) == x(b) && y(a) == y(b) && z(a) == z(b) ? side(b) : side(b) ^ 1;
    }

    /**
     * The line a cord runs over {@code faces}: {@code x, y, z} of each point, from {@code start} (on the first face)
     * to {@code end} (on the last), between them one on each edge it crosses, as near the height it came at as the
     * edge allows and wandering a little by {@code seed}. Segment {@code i} (from point {@code i} to the next) lies on
     * face {@code i}.
     */
    public static double[] line(long[] faces, double[] start, double[] end, long seed) {
        Random random = new Random(seed ^ 0x434F5244L);
        double[] line = new double[3 * (faces.length + 1)];
        System.arraycopy(start, 0, line, 0, 3);
        for (int i = 0; i + 1 < faces.length; i++) {
            long face = faces[i];
            int s = side(face), e = edge(face, faces[i + 1]);
            // The edge's middle, and along it: as near where the line came from as it goes, a little off at random.
            double[] m = middle(face);
            m[0] += 0.5 * DX[e];
            m[1] += 0.5 * DY[e];
            m[2] += 0.5 * DZ[e];
            int pair = 3 - (s >> 1) - (e >> 1); // the edge runs along the third axis: the pair 0 is y, 1 z, 2 x
            int a = pair == 0 ? 1 : pair == 1 ? 2 : 0;
            double t = line[3 * i + a] - m[a] + (random.nextDouble() - 0.5) * 0.3;
            m[a] += Math.max(-0.3, Math.min(0.3, t));
            System.arraycopy(m, 0, line, 3 * (i + 1), 3);
        }
        System.arraycopy(end, 0, line, 3 * faces.length, 3);
        return line;
    }

    /** How long {@code line} is (blocks). */
    public static double length(double[] line) {
        double length = 0;
        for (int i = 3; i < line.length; i += 3) {
            length += Math.sqrt(sq(line[i] - line[i - 3]) + sq(line[i + 1] - line[i - 2]) + sq(line[i + 2] - line[i - 1]));
        }
        return length;
    }

    private static double sq(double d) {
        return d * d;
    }
}
