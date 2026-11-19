package tremor.core.lair;

import tremor.core.shape.SwallowBlots;

/**
 * The black of a pool or a lair as one continuous stain on the world's pixel grid (16 texels to a block), at any size
 * from a pool a few blocks across to a lair's dozens: every texel has the radius the stain must have grown to before
 * it goes black (its {@link #need}), and the stain at a radius is every texel that needs no more. So it spreads and
 * draws back the same way, the texels that came last going first, and how fast is whoever grows the radius.
 * <p>
 * It is never a disc. How far it reaches differs by direction ({@link #lobe}: slow swells, a few tongues, a few bays,
 * all from the lair's seed); the front wavers over a few blocks by a slow noise and over a few texels by a fine one,
 * and pixel by pixel by each texel's chance; blots a block or three across come early, ahead of the front, which then
 * swallows them, and others hold out behind it as bare patches for a while; drops of a texel or two are flung ahead
 * of it all. Near the radius the black comes and goes slowly, a noise drifting in time against how deep inside the
 * texel lies ({@link #inked}), and the radius itself breathes ({@link #breath}). The distance is across only, so the
 * stain runs on down the faces of steps, slopes and a crater's walls. Plain Java; every number provisional.
 */
public final class LairStain {
    /** Directions the reach is kept for, round the middle. */
    private static final int LOBE_STEPS = 720;
    /**
     * The deepest bay: there the stain reaches this share of its radius, at its farthest tongue all of it, and
     * between them in proportion (about four fifths of it most of the way round).
     */
    static final double LOBE_LEAST = 0.7;
    /**
     * The front wavers this much either way (blocks) by a slow noise over {@code 1 / WAVER_SCALE} texels, only
     * {@link #FAR} blocks out and beyond in full (a pool keeps its size)...
     */
    static final double WAVER = 1.6, WAVER_SCALE = 1 / 96.0, FAR = 6;
    /** ...and this much by one over a couple of blocks (fingers and notches), and by a fine one over a few texels. */
    static final double FINGER = 1.0, FINGER_SCALE = 1 / 28.0;
    /**
     * Streaks: the front runs ahead or hangs back this much (blocks) in narrow strips that point out from the middle,
     * this many of them round it (and as many again of the finer kind), each changing slowly along its length.
     */
    static final double STREAK = 1.3, STREAK_FINE = 0.7;
    private static final int STREAKS = 37, STREAKS_FINE = 101;
    static final double FINE = 0.4, FINE_SCALE = 0.09, JITTER = 0.09;
    /**
     * Blots: one to a cell of this many texels at this chance, 10 to 30 texels in radius, coming up to
     * {@link #BLOT_MOST} blocks earlier (most of them) or later (a bare patch) at its middle than the ground round it.
     */
    private static final int BLOT_CELL = 56, BLOT_SMALL = 10, BLOT_BIG = 30;
    private static final double BLOT_CHANCE = 0.5, BLOT_EARLY = 0.6, BLOT_LEAST = 1.2, BLOT_MOST = 3.2;
    /** Spatters: small blots, one to a cell of this many texels at this chance, 3 to 9 texels in radius, only early. */
    private static final int SPATTER_CELL = 22, SPATTER_SMALL = 3, SPATTER_BIG = 9;
    private static final double SPATTER_CHANCE = 0.4, SPATTER_LEAST = 0.8, SPATTER_MOST = 2.4;
    /** Drops: one to a cell of this many texels at this chance, up to this many texels across, this far ahead (blocks). */
    private static final int DROP_CELL = 6;
    private static final double DROP_CHANCE = 0.18, DROP_SIZE = 1.8, DROP_LEAD = 1.1;
    /** Within this much (blocks) of the radius the black comes and goes, the noise drifting this fast (a second). */
    public static final double RIM = 1.1;
    private static final double RIM_SCALE = 0.13, RIM_RATE = 0.25;
    /** The radius breathes this much either way (blocks). */
    public static final double BREATH = 0.45;
    /** No texel needs less than this: the very middle comes first, never before the stain is there at all. */
    static final double FIRST = 0.05;

    private final double fx, fz;
    private final long seed;
    private final float[] lobes = new float[LOBE_STEPS + 1];

    /** The stain round {@code (fx, fz)} (blocks), its shape picked by {@code seed}. */
    public LairStain(double fx, double fz, long seed) {
        this.fx = fx;
        this.fz = fz;
        this.seed = seed;
        double[] raw = new double[LOBE_STEPS];
        double most = 0, least = Double.MAX_VALUE;
        for (int i = 0; i < LOBE_STEPS; i++) {
            double angle = 2 * Math.PI * i / LOBE_STEPS, v = 1;
            // Slow swells: a few waves round the middle, each weaker than the one before.
            for (int k = 1; k <= 7; k++) {
                v += 0.16 / Math.pow(k, 0.8) * (0.6 + 0.8 * chance(k, 1)) * Math.cos(k * angle + 2 * Math.PI * chance(k, 2));
            }
            // Tongues running out and bays cut in, narrow, at angles of their own.
            for (int k = 0; k < 6; k++) {
                if (k % 3 == 2 && chance(k, 3) < 0.5) {
                    continue; // the third tongue and the third bay only now and then
                }
                boolean tongue = k < 3;
                double c = Math.max(0, Math.cos(angle - 2 * Math.PI * chance(k, 4)));
                v += (tongue ? 0.25 + 0.25 * chance(k, 5) : -0.2 - 0.25 * chance(k, 5))
                        * Math.pow(c, 5 + 16 * chance(k, 6));
            }
            raw[i] = v;
            most = Math.max(most, v);
            least = Math.min(least, v);
        }
        for (int i = 0; i <= LOBE_STEPS; i++) {
            // The farthest tongue is the radius itself, so the stain never reaches past what it is given; the rest
            // is laid between it and the deepest bay (shares of the farthest alone left most of the rim at the
            // least: a disc with a tongue or two).
            lobes[i] = (float) (LOBE_LEAST + (1 - LOBE_LEAST) * (raw[i % LOBE_STEPS] - least) / (most - least));
        }
    }

    public double x() {
        return fx;
    }

    public double z() {
        return fz;
    }

    /** The share of its radius the stain reaches in the direction {@code angle} (radians): 1 at its farthest tongue. */
    public double lobe(double angle) {
        double at = (angle / (2 * Math.PI) % 1 + 1) % 1 * LOBE_STEPS;
        int i = (int) at;
        return lobes[i] + (lobes[i + 1] - lobes[i]) * (at - i);
    }

    /** No texel farther than this from the middle (blocks, across) is black at {@code radius}. */
    public static double reach(double radius) {
        return radius + BREATH + WAVER + FINGER + STREAK + STREAK_FINE + BLOT_MOST + SPATTER_MOST + FINE + DROP_LEAD;
    }

    /** The radius (blocks) the stain must have grown to before the texel {@code (tx, ty, tz)} of the grid is black. */
    public double need(int tx, int ty, int tz) {
        double x = (tx + 0.5) / 16, z = (tz + 0.5) / 16, dx = x - fx, dz = z - fz, d = Math.hypot(dx, dz);
        double far = Math.min(1, d / FAR), turn = Math.atan2(dz, dx) / (2 * Math.PI);
        double need = d / lobe(turn * 2 * Math.PI)
                + far * STREAK * (2 * ring(turn, STREAKS, d / 6, 41) - 1)
                + far * STREAK_FINE * (2 * ring(turn, STREAKS_FINE, d / 3.5, 42) - 1)
                + far * WAVER * (2 * noise(tx * WAVER_SCALE, 0.5, tz * WAVER_SCALE, 5) - 1)
                // Up and down as well as across: on the face of a wall, a step or a crater's side the front runs in
                // fingers too (across only, a wall's face, whose texels lie at one distance up its height, was cut
                // along one straight line).
                + far * FINGER * (2 * noise(tx * FINGER_SCALE, ty * FINGER_SCALE, tz * FINGER_SCALE, 9) - 1)
                + far * (blots(tx, tz, BLOT_CELL, BLOT_SMALL, BLOT_BIG, BLOT_CHANCE, BLOT_EARLY, BLOT_LEAST, BLOT_MOST, 31)
                + blots(tx, tz, SPATTER_CELL, SPATTER_SMALL, SPATTER_BIG, SPATTER_CHANCE, 1, SPATTER_LEAST, SPATTER_MOST, 51))
                + FINE * (2 * noise(tx * FINE_SCALE, ty * FINE_SCALE, tz * FINE_SCALE, 6) - 1)
                + JITTER * unit(tx, ty, tz, 7)
                - drop(tx, ty, tz);
        return Math.max(FIRST + JITTER * unit(tx, ty, tz, 8), need);
    }

    /**
     * Whether a texel that needs {@code need} is black at {@code radius}, {@code seconds} on the clock its rim drifts
     * by: all of it well inside, none of it beyond, and in between coming and going.
     */
    public boolean inked(double need, int tx, int ty, int tz, double radius, double seconds) {
        if (need >= radius) {
            return false;
        }
        return need < radius - RIM || (radius - need) / RIM
                > noise(tx * RIM_SCALE, ty * RIM_SCALE + seconds * RIM_RATE, tz * RIM_SCALE, 11);
    }

    /** {@link #inked(double, int, int, int, double, double)} of the texel's own {@link #need}. */
    public boolean inked(int tx, int ty, int tz, double radius, double seconds) {
        return inked(need(tx, ty, tz), tx, ty, tz, radius, seconds);
    }

    /**
     * How much the radius is out or in at {@code seconds} (blocks, within {@link #BREATH}): a slow breath in and out,
     * never quite the same twice (its depth and its hurry wander).
     */
    public double breath(double seconds) {
        double deep = 0.55 + 0.45 * noise(seconds / 9, 0.5, 0.5, 21);
        return BREATH * (0.7 * deep * Math.sin(2 * Math.PI * seconds / 6.5 + 6 * noise(seconds / 23, 0.5, 0.5, 22))
                + 0.3 * (2 * noise(seconds / 2.3, 0.5, 0.5, 23) - 1));
    }

    /** What of a face of a voxel stays the same while the stain lasts ({@link #face}). */
    public static final class Face {
        /** Its 256 texels' needs (u along, then rows), and the least and the greatest of them. */
        public final float[] need = new float[256];
        public float least = Float.POSITIVE_INFINITY, greatest;
        /** Where its texel (0, 0) lies in the grid, and its two axes, for the rim's noise. */
        final int[] base = new int[3];
        final int f;

        Face(int f) {
            this.f = f;
        }

        /** Whether every texel of it is black at {@code radius} whatever the rim does, or none is. */
        public boolean whole(double radius) {
            return greatest < radius - RIM;
        }

        public boolean bare(double radius) {
            return least >= radius;
        }
    }

    /** Face {@code f} (Direction ordinal) of the voxel {@code (x, y, z)}: worth keeping, it never changes. */
    public Face face(int x, int y, int z, int f) {
        int[] v = {x, y, z}, o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        Face face = new Face(f);
        for (int i = 0; i < 3; i++) {
            // The texel's place along each axis: counted from the corner, back from it along a negative axis, and on
            // the face's own plane along its normal (the voxel's side of it).
            face.base[i] = 16 * (v[i] + o[i]) - (a[i] < 0 || b[i] < 0 ? 1 : 0) - (a[i] == 0 && b[i] == 0 && o[i] == 1 ? 1 : 0);
        }
        for (int row = 0; row < 16; row++) {
            for (int u = 0; u < 16; u++) {
                float need = (float) need(face.base[0] + a[0] * u + b[0] * row, face.base[1] + a[1] * u + b[1] * row,
                        face.base[2] + a[2] * u + b[2] * row);
                face.need[row * 16 + u] = need;
                face.least = Math.min(face.least, need);
                face.greatest = Math.max(face.greatest, need);
            }
        }
        return face;
    }

    /**
     * Inks a kept face into {@code rows} from {@code at} on (16 rows along v of {@link SwallowBlots#AXIS_V}, bit u set
     * for a black texel) and returns how many are black.
     */
    public int mask(Face face, double radius, double seconds, int[] rows, int at) {
        int[] a = SwallowBlots.AXIS_U[face.f], b = SwallowBlots.AXIS_V[face.f];
        int count = 0;
        for (int row = 0; row < 16; row++) {
            int bits = 0;
            for (int u = 0; u < 16; u++) {
                float need = face.need[row * 16 + u];
                if (need < radius && (need < radius - RIM || inked(need, face.base[0] + a[0] * u + b[0] * row,
                        face.base[1] + a[1] * u + b[1] * row, face.base[2] + a[2] * u + b[2] * row, radius, seconds))) {
                    bits |= 1 << u;
                }
            }
            rows[at + row] = bits;
            count += Integer.bitCount(bits);
        }
        return count;
    }

    /**
     * How much later (or, negative, earlier) the blots over the texel's column make it come (blocks of radius): one to
     * a cell of {@code cell} texels at {@code chance}, {@code small} to {@code big} texels in radius, {@code early} of
     * them early, by {@code least} to {@code most} at its middle and less toward its edge.
     */
    private double blots(int tx, int tz, int cell, int small, int big, double chance, double early, double least,
                         double most, int salt) {
        double sum = 0;
        for (int cx = Math.floorDiv(tx - big, cell); cx <= Math.floorDiv(tx + big, cell); cx++) {
            for (int cz = Math.floorDiv(tz - big, cell); cz <= Math.floorDiv(tz + big, cell); cz++) {
                if (unit(cx, 0, cz, salt) >= chance) {
                    continue;
                }
                double px = (cx + unit(cx, 0, cz, salt + 1)) * cell, pz = (cz + unit(cx, 0, cz, salt + 2)) * cell;
                // Never a neat disc: oblong, lying its own way, its edge lumpy by a noise of a few texels.
                double r = (small + (big - small) * unit(cx, 0, cz, salt + 3))
                        * (0.6 + 0.8 * noise(tx / 3.0, salt, tz / 3.0, salt + 7));
                double lie = Math.PI * unit(cx, 0, cz, salt + 6), long_ = 1 + 1.4 * unit(cx, 0, cz, salt + 8);
                double ax = (tx + 0.5 - px) * Math.cos(lie) + (tz + 0.5 - pz) * Math.sin(lie);
                double az = -(tx + 0.5 - px) * Math.sin(lie) + (tz + 0.5 - pz) * Math.cos(lie);
                double q = (ax * ax / (long_ * long_) + az * az * long_ * long_ / 1.6) / (r * r);
                if (q < 1) {
                    double much = least + (most - least) * unit(cx, 0, cz, salt + 4);
                    sum += (unit(cx, 0, cz, salt + 5) < early ? -much : much) * (1 - q) * (1 - q);
                }
            }
        }
        return sum;
    }

    /** How much earlier a drop flung ahead makes the texel come (blocks of radius), 0 where there is none. */
    private double drop(int tx, int ty, int tz) {
        double lead = 0;
        int r = (int) Math.ceil(DROP_SIZE);
        for (int cx = Math.floorDiv(tx - r, DROP_CELL); cx <= Math.floorDiv(tx + r, DROP_CELL); cx++) {
            for (int cy = Math.floorDiv(ty - r, DROP_CELL); cy <= Math.floorDiv(ty + r, DROP_CELL); cy++) {
                for (int cz = Math.floorDiv(tz - r, DROP_CELL); cz <= Math.floorDiv(tz + r, DROP_CELL); cz++) {
                    if (unit(cx, cy, cz, 13) >= DROP_CHANCE) {
                        continue;
                    }
                    double dx = tx + 0.5 - (cx + unit(cx, cy, cz, 14)) * DROP_CELL;
                    double dy = ty + 0.5 - (cy + unit(cx, cy, cz, 15)) * DROP_CELL;
                    double dz = tz + 0.5 - (cz + unit(cx, cy, cz, 16)) * DROP_CELL;
                    double size = 0.6 + (DROP_SIZE - 0.6) * unit(cx, cy, cz, 17);
                    if (dx * dx + dy * dy + dz * dz < size * size) {
                        lead = Math.max(lead, DROP_LEAD * (0.4 + 0.6 * unit(cx, cy, cz, 18)));
                    }
                }
            }
        }
        return lead;
    }

    /** A chance 0..1 of the shape's own (the seed's), the {@code k}-th of kind {@code salt}. */
    private double chance(int k, int salt) {
        return unit(k, salt, 0, 40);
    }

    /** Smooth noise 0..1 round the middle, {@code turn} in whole turns with {@code count} points to a turn, and along {@code y}. */
    private double ring(double turn, int count, double y, int salt) {
        double x = (turn % 1 + 1) % 1 * count;
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double u = ease(x - x0), v = ease(y - y0);
        int x1 = (x0 + 1) % count;
        x0 %= count;
        return (1 - u) * (1 - v) * unit(x0, y0, 0, salt) + u * (1 - v) * unit(x1, y0, 0, salt)
                + (1 - u) * v * unit(x0, y0 + 1, 0, salt) + u * v * unit(x1, y0 + 1, 0, salt);
    }

    /** Smooth noise 0..1 over the grid (value noise, eased between whole points). */
    double noise(double x, double y, double z, int salt) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), z0 = (int) Math.floor(z);
        double u = ease(x - x0), v = ease(y - y0), w = ease(z - z0);
        double n = 0;
        for (int c = 0; c < 8; c++) {
            int dx = c & 1, dy = c >> 1 & 1, dz = c >> 2 & 1;
            n += (dx == 1 ? u : 1 - u) * (dy == 1 ? v : 1 - v) * (dz == 1 ? w : 1 - w)
                    * unit(x0 + dx, y0 + dy, z0 + dz, salt);
        }
        return n;
    }

    private static double ease(double t) {
        return t * t * (3 - 2 * t);
    }

    private double unit(int x, int y, int z, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L
                ^ salt * 0xD6E8FEB86659FD93L ^ seed * 0xA0761D6478BD642FL;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return ((h ^ (h >>> 31)) >>> 11) * 0x1.0p-53;
    }
}
