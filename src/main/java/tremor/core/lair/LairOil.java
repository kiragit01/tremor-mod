package tremor.core.lair;

import tremor.core.math.SeedMix;
import tremor.core.shape.SwallowBlots;

/**
 * The creature's oil on a world lair's rock: where it lies, in ragged zones a few blocks across, the more of them the
 * deeper along the way, most of all round the heart, fewer on the floors, none by the mouth ({@link #share}). Once whole
 * blocks of oiled stone ({@link #oiled}); the owner, 2026-11-26: he took them for "a black ash or concrete block", a new
 * block one keeps wanting to mine, "and it is plain stone", the sounds wrong, the texture misleading; he liked the dark
 * zones, so: "our base oil thrown on in blots instead of those blocks". So the rock stays the world's own and the clients
 * paint the oil over the same zones ({@link #face}): texel by texel on the world's pixel grid (16 to a block), one field
 * across every face so the blots run on over the blocks' edges, their edges ragged in lobes and frays, drops flung off
 * them and bare holes in them, black, and round the black the oil's wet tones as the stain round the mouth has them
 * (soaked, damp). Plain Java; every number provisional.
 */
public final class LairOil {
    /** A face's tones, in this order in the rows {@link #face} fills: black, soaked, damp (as the mouth's stain). */
    public static final int BLACK = 0, SOAK = 1, WET = 2;
    /** The zones' noise: patches about this many blocks across (and this high), as the oiled stone's. */
    static final double ZONE_XZ = 3.3, ZONE_Y = 2.6;
    /** Lobes on a blot's edge: a noise over this many texels moving it this much (of the zones' noise, 0..1). */
    static final double LOBE = 14, LOBE_MUCH = 0.13;
    /** Frays: a noise over a few texels, and each texel's own jitter (kept small: more, and the edge went to dust). */
    static final double FRAY = 4, FRAY_MUCH = 0.045, JITTER = 0.006;
    /** Spots over this many texels: where their noise is past {@link #SPOT_EDGE} a drop flung off, where under it a hole. */
    static final double SPOT = 3.5, SPOT_EDGE = 0.8, DROP = 0.16, HOLE = 0.06;
    /** How far outside the black the soaked and the damp reach (of the zones' noise: two or three texels each). */
    static final double SOAKED = 0.02, DAMP = 0.04;
    /** No oil this many points of the way from its end (the mouth: its stain is the painter's), thinning out over as many. */
    static final int MOUTH = 12, MOUTH_FADE = 6;
    /** Whether a face could have oil on it: the most the frays, spots and lobes ever move its edge (with some to spare). */
    private static final double REACH = LOBE_MUCH / 2 + FRAY_MUCH / 2 + JITTER / 2 + DROP + DAMP + 0.02,
            INSIDE = LOBE_MUCH / 2 + FRAY_MUCH / 2 + JITTER / 2 + HOLE + 0.02;
    private static final int SALT_LOBE = 0x10BE, SALT_FRAY = 0xF4A7, SALT_SPOT = 0x5B07, SALT_JITTER = 0x7177;

    /** Where the oil lies ({@link #depths}): the open cells its faces look into, and its level on a face of the rock. */
    public interface Field {
        boolean open(int x, int y, int z);

        /** The level (as {@link #level}'s) on face {@code side} of the rock cell (x, y, z) at its point (px, py, pz). */
        double level(int x, int y, int z, int side, double px, double py, double pz);

        /** How much the zones' noise counts: 1 as the lairs' patches; less, and the oil lies more as the level has it. */
        default double zones() {
            return 1;
        }
    }

    private LairOil() {
    }

    /**
     * How much of the rock round the lair's cell (x, y, z) of its own grid the oil takes (0 none, 1 all): of a wall
     * standing by the part {@code zone} of the lair ({@link LairShape#air}'s numbers: {@link LairShape#HEART} or a point
     * of its way), a {@code floor} or not. In the heart's cave, read in the heart's light: its floor the ground's own
     * stuff with the oil in ragged stains on it, black only about the mound's foot; its walls darker, the dome over them
     * black. Elsewhere the more the deeper, fewer on the floors so what happens on them is seen, none at the mouth.
     */
    public static double share(LairShape shape, int x, int y, int z, int zone, boolean floor) {
        if (zone == LairShape.HEART) {
            int over = y - shape.heart.floorAt(x, z);
            return floor ? Math.hypot(x - shape.heart.x, z - shape.heart.z) < 2.2 ? 1 : 0.34 : over <= 2 ? 0.62 : 0.92;
        }
        double deep = 1 - zone / (double) shape.route.size(); // 1 by the heart, 0 at the mouth
        return zone >= shape.route.size() - MOUTH ? 0 : floor ? 0.08 + 0.3 * deep : 0.15 + 0.6 * deep;
    }

    /**
     * Whether the oil soaked the wall cell (x, y, z) of the lair's own grid black, as whole blocks of oiled stone
     * ({@link #share}; its cell's {@code zone}, a {@code floor} if the lair's air is over it): in patches a few blocks
     * across, their edges ragged cell by cell.
     */
    public static boolean oiled(LairShape shape, long seed, int x, int y, int z, int zone, boolean floor) {
        double share = share(shape, x, y, z, zone, floor);
        if (share <= 0 || share >= 1) {
            return share >= 1;
        }
        double n = noise(seed ^ 0x51ED, x / ZONE_XZ, y / ZONE_Y, z / ZONE_XZ) + (unit(seed, x, y, z) - 0.5) * 0.14;
        return n < 0.5 + (share - 0.5) * 0.8;
    }

    /**
     * The oil on face {@code side} (a Direction's ordinal) of the wall cell (x, y, z) of {@code shape} (its own grid),
     * the cell standing by the part {@code zone} of the lair ({@link LairShape#air}'s numbers, the least of its air's
     * round it): its texels of each tone into {@code rows} (3 times 16 rows along {@link SwallowBlots#AXIS_V}, bit u of
     * row v set; black, then soaked, then damp); whether there is any. The zones as the oiled stone's ({@link #oiled}'s
     * noise, the share eased between its steps so no straight line shows where one ends), the same field across every
     * face, so a blot runs on over a block's edge and round its corners. The {@code socket}'s blocks ({@link Grip#socket})
     * are rock to it, as the walls: the heart's mound, the ground's own rock, is painted as they are.
     */
    public static boolean face(LairShape shape, long seed, java.util.Set<Long> socket, int x, int y, int z, int side,
                               int zone, int[] rows) {
        return face(shape, seed, socket, x, y, z, side, zone, rows, Long.MIN_VALUE);
    }

    /**
     * As {@link #face}, with the cell of key {@code open} ({@link LairShape#key}) open too, as the lair's air: a block of
     * its rock broken and held while it comes back (the owner, 2026-11-28: the oil lies on in the hole «будто там нет
     * прозрачного блока»); a rock cell standing by it alone stands by {@code zone}.
     */
    public static boolean face(LairShape shape, long seed, java.util.Set<Long> socket, int x, int y, int z, int side,
                               int zone, int[] rows, long open) {
        Field lair = new Field() {
            @Override
            public boolean open(int cx, int cy, int cz) {
                long key = LairShape.key(cx, cy, cz);
                return key == open || shape.air(cx, cy, cz) && !socket.contains(key);
            }

            @Override
            public double level(int rx, int ry, int rz, int s, double px, double py, double pz) {
                int by = rx == x && ry == y && rz == z ? zone : zone(shape, rx, ry, rz);
                return LairOil.level(shape, px, py, pz, by == Integer.MAX_VALUE ? zone : by, s == 1);
            }
        };
        return paint(lair, seed, x, y, z, side, rows);
    }

    /** The oil on the walls of a hole this many steps into the rock past the first thins by this much (of the level). */
    static final double HOLE_FADE = 0.3;

    /**
     * As {@link #face}, with {@code holes} open too: blocks of the lair's rock broken out and left open (the owner,
     * 2026-11-29 night, after its closing: «если блоки ломать, то срез резкий получается»), each {depth, zone, floor}
     * by its {@link LairShape#key}: 1 by the lair's air, one more each block on into the rock, the part of the lair it
     * stands by, and 1 if it was dug down from a floor. A rock cell by them alone stands by the least of their zones. A
     * face looking into a hole takes the oil of the face the hole was dug from (a floor's, a wall's: its walls as
     * black as the floor round its rim, not a wall's thinner oil), less {@link #HOLE_FADE} a step past the first, so it
     * lies on into the hole and thins out a block or two in, never ending at a cut.
     */
    public static boolean face(LairShape shape, long seed, java.util.Set<Long> socket, int x, int y, int z, int side,
                               java.util.Map<Long, int[]> holes, int[] rows) {
        Field lair = new Field() {
            @Override
            public boolean open(int cx, int cy, int cz) {
                long key = LairShape.key(cx, cy, cz);
                return holes.containsKey(key) || shape.air(cx, cy, cz) && !socket.contains(key);
            }

            @Override
            public double level(int rx, int ry, int rz, int s, double px, double py, double pz) {
                int by = zone(shape, rx, ry, rz);
                boolean alone = by == Integer.MAX_VALUE; // by holes alone: the least of their zones
                for (int j = 0; alone && j < 6; j++) {
                    int[] hole = holes.get(LairShape.key(rx + DX[j], ry + DY[j], rz + DZ[j]));
                    by = hole == null ? by : Math.min(by, hole[1]);
                }
                int[] into = holes.get(LairShape.key(rx + DX[s], ry + DY[s], rz + DZ[s]));
                if (into != null) {
                    double fade = HOLE_FADE * Math.max(0, into[0] - 1);
                    if (into[2] != 1) {
                        return LairOil.level(shape, px, py, pz, into[1], false) - fade;
                    }
                    // Dug down from a floor: the oil of the floor right over the point, its zones' noise as there
                    // (owned by the point's own height, it left the walls bare under a black stain: the owner,
                    // 2026-12-01, «мазут не адаптивен и до лавины»).
                    double over = ry + DY[s] + into[0];
                    return LairOil.level(shape, px, over, pz, into[1], true) - fade
                            + noise(seed ^ 0x51ED, (px - 0.5) / ZONE_XZ, (py - 0.5) / ZONE_Y, (pz - 0.5) / ZONE_XZ)
                            - noise(seed ^ 0x51ED, (px - 0.5) / ZONE_XZ, (over - 0.5) / ZONE_Y, (pz - 0.5) / ZONE_XZ);
                }
                return by == Integer.MAX_VALUE ? -1 : LairOil.level(shape, px, py, pz, by, s == 1);
            }
        };
        return paint(lair, seed, x, y, z, side, rows);
    }

    /** The oil of {@code field} on face {@code side} of the rock cell (x, y, z) into {@code rows} ({@link #face}'s). */
    private static boolean paint(Field field, long seed, int x, int y, int z, int side, int[] rows) {
        java.util.Arrays.fill(rows, 0, 48, 0);
        double[] d = new double[256];
        if (!depths(field, seed, x, y, z, side, 0, d)) {
            return false;
        }
        boolean any = false;
        for (int i = 0; i < 256; i++) {
            int tone = tone(d[i]);
            if (tone >= 0) {
                rows[16 * tone + (i >> 4)] |= 1 << (i & 15);
                any = true;
            }
        }
        return any;
    }

    /** A texel's tone by how deep in the oil it lies ({@link #depths}): {@link #BLACK}, {@link #SOAK}, {@link #WET}, or -1 bare. */
    public static int tone(double d) {
        return d > 0 ? BLACK : d > -SOAKED ? SOAK : d > -DAMP ? WET : -1;
    }

    /**
     * The oil on face {@code side} (a Direction's ordinal) of the rock cell (x, y, z) of {@code field}: how deep in it
     * each texel lies, into {@code d} (row v along {@link SwallowBlots#AXIS_V}, texel u: {@code d[16 v + u]}; its tone
     * by {@link #tone}); false if none reaches the face even moved {@code more} deeper (as a caller may move it). The
     * zones' noise held under the field's level, its edges ragged in lobes and frays, drops flung off it and holes in
     * it, the same field across every face, so a blot runs on over a block's edge and round its corners.
     */
    public static boolean depths(Field field, long seed, int x, int y, int z, int side, double more, double[] d) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        // The zones' noise and how much the oil takes, at the face's corners, edges' middles and middle (eased in
        // between): the share in the heart's cave goes by where on the face, not by the cell. On its edges the share is
        // that of every face meeting there, not its own: decided by which way a face looks, a ledge's riser came out
        // black to its very edge and its tread clean, the oil cut off in a dead straight line along it (the owner,
        // 2026-11-27: "резкие обрывы без грани"); so it runs on over the edge and thins out on the next face.
        double[] edge = new double[9];
        double most = -1, least = 1;
        for (int j = 0; j < 3; j++) {
            for (int i = 0; i < 3; i++) {
                double px = x + o[0] + (a[0] * 8 * i + b[0] * 8 * j) / 16.0;
                double py = y + o[1] + (a[1] * 8 * i + b[1] * 8 * j) / 16.0;
                double pz = z + o[2] + (a[2] * 8 * i + b[2] * 8 * j) / 16.0;
                double shared = i == 1 && j == 1 ? Double.NaN : shared(field, px, py, pz);
                double e = (Double.isNaN(shared) ? field.level(x, y, z, side, px, py, pz) : shared) - (field.zones()
                        * noise(seed ^ 0x51ED, (px - 0.5) / ZONE_XZ, (py - 0.5) / ZONE_Y, (pz - 0.5) / ZONE_XZ)
                        + (1 - field.zones()) * 0.5);
                edge[3 * j + i] = e;
                most = Math.max(most, e);
                least = Math.min(least, e);
            }
        }
        if (most < -REACH - more) {
            return false; // bare however its edge frays
        }
        if (least > INSIDE + more) {
            java.util.Arrays.fill(d, 1); // black however its edge frays
            return true;
        }
        // The lobes, at every fourth texel's corner of the face (eased in between).
        double[] lobe = new double[25];
        for (int j = 0; j < 5; j++) {
            for (int i = 0; i < 5; i++) {
                double tx = 16 * (x + o[0]) + a[0] * 4 * i + b[0] * 4 * j, ty = 16 * (y + o[1]) + a[1] * 4 * i + b[1] * 4 * j;
                double tz = 16 * (z + o[2]) + a[2] * 4 * i + b[2] * 4 * j;
                lobe[5 * j + i] = noise(seed ^ SALT_LOBE, tx / LOBE, ty / LOBE, tz / LOBE);
            }
        }
        // Each texel's place on the grid: counted from the face's corner, back from it along a negative axis, and on
        // the face's own plane on the voxel's side of it (as the stain's, LairStain#face): two faces meeting at an edge
        // share the texels along it.
        int[] base = new int[3], v = {x, y, z};
        for (int i = 0; i < 3; i++) {
            base[i] = 16 * (v[i] + o[i]) - (a[i] < 0 || b[i] < 0 ? 1 : 0) - (a[i] == 0 && b[i] == 0 && o[i] == 1 ? 1 : 0);
        }
        for (int row = 0; row < 16; row++) {
            for (int u = 0; u < 16; u++) {
                int tx = base[0] + a[0] * u + b[0] * row, ty = base[1] + a[1] * u + b[1] * row;
                int tz = base[2] + a[2] * u + b[2] * row;
                double t = between(edge, 3, (u + 0.5) / 8, (row + 0.5) / 8)
                        - LOBE_MUCH * (between(lobe, 5, (u + 0.5) / 4, (row + 0.5) / 4) - 0.5)
                        - FRAY_MUCH * (noise(seed ^ SALT_FRAY, (tx + 0.5) / FRAY, (ty + 0.5) / FRAY, (tz + 0.5) / FRAY) - 0.5)
                        - JITTER * (unit(seed ^ SALT_JITTER, tx, ty, tz) - 0.5);
                double spot = noise(seed ^ SALT_SPOT, (tx + 0.5) / SPOT, (ty + 0.5) / SPOT, (tz + 0.5) / SPOT);
                d[16 * row + u] = t + (spot > SPOT_EDGE ? DROP * (spot - SPOT_EDGE) / (1 - SPOT_EDGE)
                        : spot < 1 - SPOT_EDGE ? -HOLE * (1 - SPOT_EDGE - spot) / (1 - SPOT_EDGE) : 0);
            }
        }
        return true;
    }

    /**
     * How low the zones' noise is where the oil lies at the point (x, y, z) of a face (blocks, the lair's grid) of a wall
     * by {@code zone}, from its {@link #share} as the oiled stone's rule has it, the share's steps eased over a block or
     * two (the heart's disc of black at the mound's foot, its walls' dark band low down, the mouth's end) so a blot's
     * edge never runs along one of them.
     */
    static double level(LairShape shape, double x, double y, double z, int zone, boolean floor) {
        double share, fade = 1;
        if (zone == LairShape.HEART && floor) {
            double from = Math.hypot(x - 0.5 - shape.heart.x, z - 0.5 - shape.heart.z);
            share = 1 - 0.66 * ease(Math.max(0, Math.min(1, (from - 1.5) / 1.6)));
        } else if (zone == LairShape.HEART) {
            double over = y - 0.5 - shape.heart.floorAt((int) Math.floor(x), (int) Math.floor(z));
            share = 0.62 + 0.3 * ease(Math.max(0, Math.min(1, (over - 1.5) / 2)));
        } else {
            int size = shape.route.size();
            double deep = 1 - zone / (double) size;
            share = floor ? 0.08 + 0.3 * deep : 0.15 + 0.6 * deep;
            fade = Math.max(0, Math.min(1, (size - MOUTH - zone) / (double) MOUTH_FADE));
        }
        // Toward the mouth the level sinks under anything the noise reaches: none there at all.
        return 0.5 + (share - 0.5) * 0.8 - 0.6 * (1 - fade);
    }

    /**
     * The level at a point on the edge of faces (blocks, the field's grid; its coordinates whole or halves): the mean
     * of the levels of every face of the field's rock that touches it, whichever way each looks, so that faces meeting
     * there have the one level there; NaN if none does.
     */
    static double shared(Field field, double x, double y, double z) {
        // The cells touching the point: on a whole coordinate the two either side of it, on a half the one it is in.
        int x0 = (int) Math.floor(x - 0.25), x1 = (int) Math.floor(x + 0.25), y0 = (int) Math.floor(y - 0.25);
        int y1 = (int) Math.floor(y + 0.25), z0 = (int) Math.floor(z - 0.25), z1 = (int) Math.floor(z + 0.25);
        double sum = 0;
        int n = 0;
        for (int cx = x0; cx <= x1; cx++) {
            for (int cy = y0; cy <= y1; cy++) {
                for (int cz = z0; cz <= z1; cz++) {
                    // Each pair of them side by side, rock and air: the rock's face toward the air touches the point.
                    for (int k = 1; k < 6; k += 2) {
                        int nx = cx + DX[k], ny = cy + DY[k], nz = cz + DZ[k];
                        if (nx > x1 || ny > y1 || nz > z1) {
                            continue;
                        }
                        boolean here = field.open(cx, cy, cz), there = field.open(nx, ny, nz);
                        if (here != there) {
                            // The rock's face toward the air: the way k from the lower cell, back from the upper.
                            int rx = here ? nx : cx, ry = here ? ny : cy, rz = here ? nz : cz;
                            sum += field.level(rx, ry, rz, here ? k ^ 1 : k, x, y, z);
                            n++;
                        }
                    }
                }
            }
        }
        return n == 0 ? Double.NaN : sum / n;
    }

    /** The part of the lair a wall cell stands by: the least of the zones of its air round it ({@code LairCells}' rule). */
    public static int zone(LairShape shape, int x, int y, int z) {
        int zone = Integer.MAX_VALUE;
        for (int k = 0; k < 6; k++) {
            Integer of = shape.air.get(LairShape.key(x + DX[k], y + DY[k], z + DZ[k]));
            zone = of == null ? zone : Math.min(zone, of);
        }
        return zone;
    }

    /** The six ways out of a cell, as a Direction's ordinal: down, up, north, south, west, east. */
    private static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};

    /** The values of a grid {@code n} a side (row by row) eased between at (s, t) of it. */
    private static double between(double[] grid, int n, double s, double t) {
        int i = Math.min(n - 2, (int) s), j = Math.min(n - 2, (int) t);
        double fs = s - i, ft = t - j;
        return (grid[n * j + i] * (1 - fs) + grid[n * j + i + 1] * fs) * (1 - ft)
                + (grid[n * (j + 1) + i] * (1 - fs) + grid[n * (j + 1) + i + 1] * fs) * ft;
    }

    /** A number 0..1 of its own for the cell (x, y, z) under {@code seed}. */
    static double unit(long seed, int x, int y, int z) {
        return (SeedMix.of(seed, LairShape.key(x, y, z)) >>> 11) * 0x1.0p-53;
    }

    /** Smooth noise 0..1 (about a half): the numbers of the whole cells round (x, y, z) eased into each other. */
    static double noise(long seed, double x, double y, double z) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), z0 = (int) Math.floor(z);
        double fx = ease(x - x0), fy = ease(y - y0), fz = ease(z - z0), sum = 0;
        for (int c = 0; c < 8; c++) {
            int dx = c & 1, dy = c >> 1 & 1, dz = c >> 2;
            sum += unit(seed, x0 + dx, y0 + dy, z0 + dz) * (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy)
                    * (dz == 0 ? 1 - fz : fz);
        }
        return sum;
    }

    private static double ease(double t) {
        return t * t * (3 - 2 * t);
    }
}
