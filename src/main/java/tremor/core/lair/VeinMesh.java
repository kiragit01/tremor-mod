package tremor.core.lair;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import tremor.core.math.SeedMix;
import tremor.core.shape.SwallowBlots;

/**
 * The veins of a lair in the world as texels on the faces of its blocks, plain Java: every strand of
 * {@link LairShape#veins} laid out on the world's pixel grid over the lair's floors, the faces of its steps, its
 * walls and domes, unbroken from the heart's socket to each strand's end, with how far along the veins from the heart
 * every texel lies (by which the client lights the pulse as it passes, {@code tremor.client.lair.LairVeins}). Worked
 * out once a lair; in the lair's own blocks (relative to its mouth).
 */
public final class VeinMesh {
    /** A face of a block with texels of a vein on it. */
    public static final class Face {
        /** The block and which of its faces (0 down, 1 up, 2 north, 3 south, 4 west, 5 east). */
        public final int x, y, z, side;
        /** The texels: u | v << 4 | (middle of the strand ? 256 : 0), and how far along the veins from the heart each lies. */
        public short[] cells = new short[8];
        public float[] arcs = new float[8];
        public int count;
        private final int[] taken = new int[16];
        public float least = Float.MAX_VALUE, most = -Float.MAX_VALUE;
        /** The same as few rectangles, the strand's middle and its rim, for when no pulse is on the face. */
        public int[] middle, rim;
        /** The painter's: the light on it, the frame it was last looked at, whether its block is there and open. */
        public int light, looked = -100000;
        public boolean shown;

        Face(int x, int y, int z, int side) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
        }

        void add(int u, int v, boolean middle, float arc) {
            if ((taken[v] & 1 << u) != 0) {
                return; // it has this texel already (two neighbours of a step lead to the same face)
            }
            taken[v] |= 1 << u;
            if (count == cells.length) {
                cells = java.util.Arrays.copyOf(cells, 2 * count);
                arcs = java.util.Arrays.copyOf(arcs, 2 * count);
            }
            cells[count] = (short) (u | v << 4 | (middle ? 256 : 0));
            arcs[count++] = arc;
            least = Math.min(least, arc);
            most = Math.max(most, arc);
        }
    }

    /** The faces by the 16-block cell of the lair they are in ({@link LairShape#key} of the cell). */
    public final Map<Long, List<Face>> cells = new HashMap<>();
    public int faces, texels;
    private static final int[] rows = new int[16], rects = new int[4 * 128];

    private VeinMesh() {
    }

    /** A texel of a strand seen from above: how far along the veins, how near the strand's line, the height thereabout. */
    private static final class Texel {
        float arc, off;
        boolean middle;
        int hint;
    }

    /**
     * The texels of every strand of {@code shape}, by face. In the lair's own blocks (relative to its mouth): the
     * painter adds where the lair lies.
     */
    public static synchronized VeinMesh build(LairShape shape, long seed) {
        VeinMesh mesh = new VeinMesh();
        Map<Long, Face> faces = new HashMap<>();
        float[][] arcs = new float[shape.veins.size()][], aside = new float[shape.veins.size()][];
        Random random = new Random(SeedMix.of(seed, 0x7E1A));
        for (int n = 0; n < shape.veins.size(); n++) {
            LairShape.Strand strand = shape.veins.get(n);
            float from = strand.parent < 0 ? 1.7f : arcs[strand.parent][Math.min(strand.at, arcs[strand.parent].length - 1)];
            arcs[n] = new float[strand.points.size()];
            aside[n] = new float[2 * strand.points.size()];
            // It grows out of its parent where the parent's line really runs there (swayed a texel or so aside).
            float startX = 0, startZ = 0;
            if (strand.parent >= 0 && !strand.dome && aside[strand.parent] != null) {
                int at = Math.min(strand.at, arcs[strand.parent].length - 1);
                startX = aside[strand.parent][2 * at];
                startZ = aside[strand.parent][2 * at + 1];
            }
            if (strand.dome) {
                // Up the wall first, from the floor where its parent ended to the dome there.
                from = wall(shape, faces, shape.veins.get(strand.parent), from, strand.from);
                if (Float.isNaN(from)) {
                    continue; // no wall where its parent ended (a passage opens there): it would hang in the air
                }
            }
            strand(shape, faces, strand, from, arcs[n], aside[n], startX, startZ, random);
        }
        for (Face face : faces.values()) {
            face.middle = rects(face, true);
            face.rim = rects(face, false);
            mesh.cells.computeIfAbsent(LairShape.key(face.x >> 4, face.y >> 4, face.z >> 4), k -> new ArrayList<>()).add(face);
            mesh.faces++;
            mesh.texels += face.count;
        }
        return mesh;
    }

    private static int[] rects(Face face, boolean middle) {
        java.util.Arrays.fill(rows, 0);
        for (int i = 0; i < face.count; i++) {
            if ((face.cells[i] & 256) != 0 == middle) {
                rows[face.cells[i] >> 4 & 15] |= 1 << (face.cells[i] & 15);
            }
        }
        int n = SwallowBlots.rects(rows, 0, rects);
        return java.util.Arrays.copyOf(rects, 4 * n);
    }

    /**
     * One strand: its line walked a texel at a time, a dab of its width at each step (a texel belongs to the step
     * that passes nearest it), a twig off it now and then; then every texel put on the top of the floor under it
     * (the underside of the dome over it), and where two neighbours lie on floors of different heights, the face of
     * the step between them, so the strand runs unbroken over every step. {@code arcs} is filled with how far along
     * the veins each of its points lies, starting at {@code from}, and {@code aside} with how far aside of each point
     * (texels along x, z) its line really runs; it starts {@code startX, startZ} aside itself (its parent's line).
     */
    private static void strand(LairShape shape, Map<Long, Face> faces, LairShape.Strand strand, float from, float[] arcs,
                               float[] aside, float startX, float startZ, Random random) {
        Map<Long, Texel> texels = new HashMap<>();
        List<double[]> points = strand.points;
        double length = 0;
        for (int i = 1; i < points.size(); i++) {
            length += Math.hypot(points.get(i)[0] - points.get(i - 1)[0], points.get(i)[2] - points.get(i - 1)[2]);
        }
        double arc = from, along = 0, sway = 0, thick = 1;
        int last = Integer.MIN_VALUE;
        arcs[0] = from;
        for (int i = 1; i < points.size(); i++) {
            double[] a = points.get(i - 1), b = points.get(i);
            double span = Math.hypot(b[0] - a[0], b[2] - a[2]);
            int steps = Math.max(1, (int) Math.ceil(span * 16));
            for (int k = 1; k <= steps; k++) {
                // Never a ruled line: it sways a texel or so aside as it goes, and swells and thins a little.
                sway = Math.max(-1.3, Math.min(1.3, sway + (random.nextDouble() - 0.5) * 0.45));
                thick = Math.max(0.75, Math.min(1.3, thick + (random.nextDouble() - 0.5) * 0.12));
                // (Not at its end, where a wall's strip or nothing takes it up; and from where its parent runs.)
                double ease = Math.min(1, (length - along) * 16 / 10), begun = Math.max(0, 1 - along / 0.75);
                double ax = -(b[2] - a[2]) / span * sway * ease + startX * begun, az = (b[0] - a[0]) / span * sway * ease
                        + startZ * begun;
                double t = k / (double) steps, x = (a[0] + (b[0] - a[0]) * t + 0.5) * 16 + ax,
                        z = (a[2] + (b[2] - a[2]) * t + 0.5) * 16 + az;
                if (k == steps) {
                    aside[2 * i] = (float) ax;
                    aside[2 * i + 1] = (float) az;
                }
                // The floor (the dome) under it is looked for from the one it was on a texel ago: where a passage runs
                // over a cave's low rim there are two, and by the strand's own height alone it took the wrong one.
                int hint = last != Integer.MIN_VALUE ? last : (int) Math.round(a[1] + (b[1] - a[1]) * t);
                int level = surface(shape, strand.dome, (int) Math.floor(x / 16), hint, (int) Math.floor(z / 16));
                if (level != Integer.MIN_VALUE && last != Integer.MIN_VALUE) {
                    arc += Math.abs(level - last); // up or down a step: that much farther along
                }
                last = level != Integer.MIN_VALUE ? level : last;
                hint = last != Integer.MIN_VALUE ? last : hint;
                arc += span / steps;
                along += span / steps;
                // Thinning from its first width to its last, and to a point over its last block.
                double width = (strand.from + (strand.to - strand.from) * along / Math.max(1e-6, length)) * thick
                        * Math.min(1, 0.35 + (length - along) / 1.5);
                dab(texels, x, z, width, (float) arc, hint);
                if (random.nextDouble() < 0.018 && along > 1 && length - along > 1) {
                    twig(texels, random, x, z, Math.atan2(b[2] - a[2], b[0] - a[0]), (float) arc, hint,
                            width > 2.4 ? 10 + random.nextInt(28) : 4 + random.nextInt(16));
                }
            }
            arcs[i] = (float) arc;
        }
        lay(shape, faces, texels, strand.dome);
    }

    /** A twig: a thread a texel wide off the strand at {@code x, z} (texels), wandering aside for a block or so. */
    private static void twig(Map<Long, Texel> texels, Random random, double x, double z, double heading, float arc, int hint,
                             int length) {
        double a = heading + (random.nextBoolean() ? 1 : -1) * (0.6 + 0.7 * random.nextDouble());
        for (int i = 0; i < length; i++) {
            x += Math.cos(a);
            z += Math.sin(a);
            a += (random.nextDouble() - 0.5) * 0.7;
            arc += 1 / 16f;
            dab(texels, x, z, 1, arc, hint);
            if (length > 14 && i == length / 2 && random.nextBoolean()) {
                twig(texels, random, x, z, a, arc, hint, length / 3); // a long one forks
            }
        }
    }

    /** A dab of a strand {@code width} texels wide at {@code x, z} (texels), {@code arc} along the veins. */
    private static void dab(Map<Long, Texel> texels, double x, double z, double width, float arc, int hint) {
        double r = Math.max(0.5, width / 2);
        for (int tx = (int) Math.floor(x - r); tx <= (int) Math.floor(x + r); tx++) {
            for (int tz = (int) Math.floor(z - r); tz <= (int) Math.floor(z + r); tz++) {
                double off = Math.hypot(tx + 0.5 - x, tz + 0.5 - z);
                if (off > r + 0.2) {
                    continue;
                }
                Texel texel = texels.computeIfAbsent((long) tx << 32 | tz & 0xFFFFFFFFL, k -> {
                    Texel made = new Texel();
                    made.off = Float.MAX_VALUE;
                    return made;
                });
                if (off < texel.off) {
                    texel.off = (float) off;
                    texel.arc = arc;
                    texel.hint = hint;
                    texel.middle = width < 2.2 || off <= r - 0.9;
                }
            }
        }
    }

    /** The first air over the floor (the first solid over the air, for a dome's strand) of a column of the lair. */
    private static int surface(LairShape shape, boolean dome, int x, int hint, int z) {
        if (!dome) {
            return shape.floorNear(x, hint, z);
        }
        // A dome steps by several blocks from one column to the next: the roof is looked for well under the height
        // the strand has come at, and a little over it.
        for (int y = hint + 3; y >= hint - 12; y--) {
            if (!shape.air(x, y, z) && shape.air(x, y - 1, z)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** The texels of a strand onto the faces under (over) them, and onto the faces of the steps between them. */
    private static void lay(LairShape shape, Map<Long, Face> faces, Map<Long, Texel> texels, boolean dome) {
        Map<Long, Integer> levels = new HashMap<>();
        for (Map.Entry<Long, Texel> e : texels.entrySet()) {
            int tx = (int) (e.getKey() >> 32), tz = (int) (long) e.getKey();
            Texel texel = e.getValue();
            int level = level(shape, levels, dome, tx >> 4, texel.hint, tz >> 4);
            if (level == Integer.MIN_VALUE) {
                continue;
            }
            // On the floor's top, or the dome's underside.
            face(faces, tx >> 4, dome ? level : level - 1, tz >> 4, dome ? 0 : 1).add(tx & 15, tz & 15, texel.middle, texel.arc);
            // And down (up) the step to each neighbour that lies lower (higher): the neighbours by a side, and those
            // by a corner too (a thread a texel wide runs corner to corner; without them it broke at every step).
            for (int n = 0; n < 8; n++) {
                int ox = n < 2 ? (n == 0 ? 1 : -1) : n < 4 ? 0 : (n & 1) == 0 ? 1 : -1;
                int oz = n < 2 ? 0 : n < 4 ? (n == 2 ? 1 : -1) : n < 6 ? 1 : -1;
                int nx = tx + ox, nz = tz + oz;
                Texel other = texels.get((long) nx << 32 | nz & 0xFFFFFFFFL);
                boolean overX = nx >> 4 != tx >> 4, overZ = nz >> 4 != tz >> 4;
                if (other == null || overX == overZ) {
                    continue; // in the same column, or across a column's corner
                }
                int there = level(shape, levels, dome, nx >> 4, other.hint, nz >> 4);
                if (there == Integer.MIN_VALUE || (dome ? there <= level : there >= level)) {
                    continue;
                }
                // The step's face is this column's side toward the neighbour: x east 5, west 4, z south 3, north 2.
                int d = overX ? (ox > 0 ? 0 : 1) : (oz > 0 ? 2 : 3);
                int side = d == 0 ? 5 : d == 1 ? 4 : d == 2 ? 3 : 2, low = Math.min(level, there), high = Math.max(level, there);
                for (int row = 16 * low; row < 16 * high; row++) {
                    float share = (row - 16 * low + 0.5f) / (16 * (high - low));
                    // Along the veins: from the lower floor's texel up to the higher one's (a dome's: the other way).
                    float arc = dome ? texel.arc + (other.arc - texel.arc) * share : other.arc + (texel.arc - other.arc) * share;
                    face(faces, tx >> 4, row >> 4, tz >> 4, side).add(d < 2 ? tz & 15 : tx & 15, row & 15,
                            texel.middle && other.middle, arc);
                }
            }
        }
    }

    private static int level(LairShape shape, Map<Long, Integer> levels, boolean dome, int x, int hint, int z) {
        return levels.computeIfAbsent(LairShape.key(x, hint, z), k -> surface(shape, dome, x, hint, z));
    }

    private static Face face(Map<Long, Face> faces, int x, int y, int z, int side) {
        return faces.computeIfAbsent(LairShape.key(x, y, z) | (long) side << 60, k -> new Face(x, y, z, side));
    }

    /**
     * The way of a vein up the wall where the floor strand {@code floor} ends: on past its end the way it was going,
     * to the wall, and up the wall's face from the floor to the dome. Returns how far along the veins its top lies, or
     * NaN if no wall stands within a block of the strand's end.
     */
    private static float wall(LairShape shape, Map<Long, Face> faces, LairShape.Strand floor, float arc, double width) {
        List<double[]> points = floor.points;
        double[] end = points.get(points.size() - 1), before = points.get(Math.max(0, points.size() - 3));
        double heading = Math.atan2(end[2] - before[2], end[0] - before[0]);
        double x = (end[0] + 0.5) * 16, z = (end[2] + 0.5) * 16;
        int hint = (int) Math.round(end[1]);
        Map<Long, Texel> texels = new HashMap<>(), over = new HashMap<>();
        for (int i = 0; i < 14; i++) {
            int cx = (int) Math.floor(x / 16), cz = (int) Math.floor(z / 16);
            double nx = x + Math.cos(heading), nz = z + Math.sin(heading);
            int wx = (int) Math.floor(nx / 16), wz = (int) Math.floor(nz / 16);
            int ground = shape.floorNear(cx, hint, cz);
            if (ground == Integer.MIN_VALUE) {
                break;
            }
            if ((wx != cx || wz != cz) && shape.floorNear(wx, hint, wz) == Integer.MIN_VALUE) {
                // The wall: its face toward this column, from the floor up to the dome, the strand's width across.
                boolean alongX = wx != cx;
                int side = alongX ? (wx > cx ? 4 : 5) : (wz > cz ? 2 : 3), roof = shape.roofNear(cx, hint, cz);
                double across = alongX ? z : x;
                for (int row = 16 * ground; row < 16 * roof; row++) {
                    for (int t = (int) Math.floor(across - width / 2); t <= (int) Math.floor(across + width / 2 - 0.01); t++) {
                        int bx = alongX ? wx : t >> 4, bz = alongX ? t >> 4 : wz;
                        if (shape.floorNear(bx, hint, bz) == Integer.MIN_VALUE) {
                            face(faces, bx, row >> 4, bz, side).add(t & 15, row & 15, true, arc + (row - 16 * ground) / 16f);
                        }
                    }
                }
                lay(shape, faces, texels, false);
                // And back from the wall's top over the dome to where the dome's own strand begins.
                arc += roof - ground;
                for (int k = 0; k <= i; k++) {
                    dab(over, x - k * Math.cos(heading), z - k * Math.sin(heading), width, arc, roof);
                    arc += 1 / 16f;
                }
                lay(shape, faces, over, true);
                return arc;
            }
            x = nx;
            z = nz;
            arc += 1 / 16f;
            dab(texels, x, z, width, arc, hint);
        }
        return Float.NaN;
    }
}
