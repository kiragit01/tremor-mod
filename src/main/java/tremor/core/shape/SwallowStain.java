package tremor.core.shape;

/**
 * A black as one continuous stain, first the swallow's bog's (a look since removed), now the belly's oil stains (the
 * owner, 2026-11-13: the block borders were felt, though the dabs were
 * scattered): every texel of the world's one pixel grid (16 to a block) has its own time to go black, so nothing starts
 * or finishes block by block. The time grows with the distance across from the swallowed player's feet, pushed back
 * and forth by a slow noise over the grid (the front wavers, ragged) and a little by each texel's own chance (it fills
 * pixel by pixel at the front); drops flung ahead of it (small blots on a grid of their own, a little earlier than the
 * ground round them) are swallowed as it comes. It reaches out to a ragged rim (its reach wanders with a slow noise
 * round the feet); near it the black comes and goes slowly, a noise that drifts in time against the share of the rim.
 * It draws back the way it came, the texels that came last going first. The distance is across only, so the stain runs
 * on down the faces of steps and slopes. Plain Java; every number provisional.
 */
public final class SwallowStain {
    /**
     * The stain starts at the feet this long in (seconds) and comes this much later for every block out; the front
     * wavers this much either way by the slow noise (over this many texels) and this much by each texel's chance.
     */
    private static final double START = 0.05, OUT = 0.3, WAVER = 0.35, WAVER_SCALE = 0.09, JITTER = 0.08;
    /** It reaches this far (blocks) and up to this much farther by a slow noise round the feet (over this many texels). */
    private static final double REACH = 2.9, REACH_MORE = 1.4, REACH_SCALE = 0.025;
    /** Within this much (blocks) of its reach the black comes and goes, the noise drifting this fast (a second). */
    private static final double RIM = 1.1, RIM_SCALE = 0.13, RIM_RATE = 0.25;
    /** A drop to a cell of this many texels a side, at this chance, up to this many texels across, this much ahead (s). */
    private static final int DROP_CELL = 6;
    private static final double DROP_CHANCE = 0.18, DROP_SIZE = 1.8, DROP_LEAD = 0.55;
    /** {@link #lobes}: the farthest a tongue runs out and the deepest a bay cuts in (blocks). */
    private static final double TONGUE = 2.0, BAY = 1.3;

    /** The latest a texel can come (seconds), so the drawing back has the whole stain's span. */
    private static final double LAST = START + OUT * (REACH + REACH_MORE + TONGUE) + WAVER + JITTER;
    /**
     * A wall rising from the ground the stain lies on takes it up at least this far (blocks), up to this much farther
     * by a slow noise along it (over this many texels) and this much by each texel's own chance; it climbs there this
     * slowly (seconds a block) after the texel's own time. Taken up the whole wall, a pit or a trench the player was
     * held in went black from top to bottom and read as a hole of nothing (the frames of the escapes).
     */
    private static final double CREEP = 0.1, CREEP_MORE = 0.75, CREEP_SCALE = 0.12, CREEP_GRAIN = 0.15, CLIMB = 0.7;
    /** The farthest up a wall the stain climbs anywhere (blocks). */
    public static final double CREEP_MOST = CREEP + CREEP_MORE + CREEP_GRAIN;

    private SwallowStain() {
    }

    /**
     * The farthest from the feet (blocks, across) a texel can be black {@code seconds} into the stain, {@code share} of
     * it left: none comes sooner than {@link #START} and {@link #OUT} a block allow, less the most the front wavers
     * ({@link #WAVER}) or a drop is flung ahead of it ({@link #DROP_LEAD}, the drop's middle up to {@link #DROP_SIZE}
     * texels off). A painter need look no farther.
     */
    public static double reach(double seconds, double share) {
        double soonest = Math.max(WAVER, DROP_LEAD + OUT * DROP_SIZE / 16);
        return Math.max(0, (Math.min(seconds, LAST * share) - START + soonest) / OUT);
    }

    /**
     * Whether the texel {@code (tx, ty, tz)} of the grid is black {@code seconds} into the stain spreading from
     * {@code (fx, fz)} (blocks), {@code share} of it left as it draws back (1 while it holds).
     */
    public static boolean inked(int tx, int ty, int tz, double seconds, double fx, double fz, double share) {
        float[] p = new float[2];
        prepare(tx, ty, tz, fx, fz, p, 0);
        return inked(p[0], p[1], tx, ty, tz, seconds, share);
    }

    /**
     * What of a texel stays the same while the stain lasts, into {@code out} from {@code at}: its time (infinite past
     * the reach) and how far inside the rim it lies (1 or more: not on the rim).
     */
    private static void prepare(int tx, int ty, int tz, double fx, double fz, float[] out, int at) {
        double x = (tx + 0.5) / 16, z = (tz + 0.5) / 16, d = Math.hypot(x - fx, z - fz);
        double reach = REACH + REACH_MORE * noise(tx * REACH_SCALE, 0, tz * REACH_SCALE, 3)
                + lobes(Math.atan2(z - fz, x - fx), fx, fz);
        if (d >= reach) {
            out[at] = Float.POSITIVE_INFINITY;
            out[at + 1] = 0;
            return;
        }
        double time = START + OUT * d + WAVER * (2 * noise(tx * WAVER_SCALE, ty * WAVER_SCALE, tz * WAVER_SCALE, 5) - 1)
                + JITTER * unit(tx, ty, tz, 7);
        // Never before the start, however the front wavers near the feet.
        out[at] = (float) Math.max(START + JITTER * unit(tx, ty, tz, 8), Math.min(time, drop(tx, ty, tz, fx, fz)));
        out[at + 1] = (float) ((reach - d) / RIM);
    }

    private static boolean inked(float time, float rim, int tx, int ty, int tz, double seconds, double share) {
        if (seconds < time || time > LAST * share) {
            return false;
        }
        return rim >= 1 || rim > noise(tx * RIM_SCALE, ty * RIM_SCALE + seconds * RIM_RATE, tz * RIM_SCALE, 11);
    }

    /**
     * How much farther (or nearer) the stain reaches in the direction {@code angle} from the feet {@code (fx, fz)}: one
     * or two tongues running up to {@link #TONGUE} farther and one or two bays cut up to {@link #BAY} in, at angles and
     * widths hashed from the place, so no two swallows spread as the same disc; smooth in the angle, blind to blocks.
     */
    static double lobes(double angle, double fx, double fz) {
        int sx = (int) Math.round(fx * 16), sz = (int) Math.round(fz * 16);
        double more = 0;
        for (int k = 0; k < 4; k++) {
            boolean tongue = k < 2;
            if (k % 2 == 1 && unit(sx, sz, k, 21) < 0.5) {
                continue; // the second tongue and the second bay only now and then
            }
            double at = 2 * Math.PI * unit(sx, sz, k, 22), width = 4 + 10 * unit(sx, sz, k, 23);
            double c = Math.max(0, Math.cos(angle - at));
            double size = (0.5 + 0.5 * unit(sx, sz, k, 24)) * (tongue ? TONGUE : -BAY);
            more += size * Math.pow(c, width);
        }
        return more;
    }

    /**
     * The time of a drop flung ahead over the texel, or infinity: one to a cell of {@value #DROP_CELL} texels at
     * {@link #DROP_CHANCE}, a small round blot coming {@link #DROP_LEAD} at most before the ground round it.
     */
    private static double drop(int tx, int ty, int tz, double fx, double fz) {
        double best = Double.POSITIVE_INFINITY;
        int r = (int) Math.ceil(DROP_SIZE);
        for (int cx = Math.floorDiv(tx - r, DROP_CELL); cx <= Math.floorDiv(tx + r, DROP_CELL); cx++) {
            for (int cy = Math.floorDiv(ty - r, DROP_CELL); cy <= Math.floorDiv(ty + r, DROP_CELL); cy++) {
                for (int cz = Math.floorDiv(tz - r, DROP_CELL); cz <= Math.floorDiv(tz + r, DROP_CELL); cz++) {
                    if (unit(cx, cy, cz, 13) >= DROP_CHANCE) {
                        continue;
                    }
                    double px = cx * DROP_CELL + unit(cx, cy, cz, 14) * DROP_CELL;
                    double py = cy * DROP_CELL + unit(cx, cy, cz, 15) * DROP_CELL;
                    double pz = cz * DROP_CELL + unit(cx, cy, cz, 16) * DROP_CELL;
                    double size = 0.6 + (DROP_SIZE - 0.6) * unit(cx, cy, cz, 17);
                    double dx = tx + 0.5 - px, dy = ty + 0.5 - py, dz = tz + 0.5 - pz;
                    if (dx * dx + dy * dy + dz * dz < size * size) {
                        double d = Math.hypot(px / 16 - fx, pz / 16 - fz);
                        best = Math.min(best, Math.max(START + 0.1, START + OUT * d - DROP_LEAD * (0.4 + 0.6 * unit(cx, cy, cz, 18))));
                    }
                }
            }
        }
        return best;
    }

    /**
     * Inks face {@code f} (Direction ordinal) of the voxel {@code (x, y, z)} into {@code rows} from {@code at} on (16
     * rows along v of {@link SwallowBlots#AXIS_V}, bit u set for a black texel) and returns how many are black.
     */
    public static int mask(int x, int y, int z, int f, double seconds, double fx, double fz, double share, int[] rows,
                           int at) {
        return mask(face(x, y, z, f, fx, fz), seconds, share, rows, at);
    }

    /**
     * What of face {@code f} of the voxel {@code (x, y, z)} stays the same while a stain from {@code (fx, fz)} lasts,
     * worth keeping for {@link #mask(float[], double, double, int[], int)}: per texel (u along, then rows) its time,
     * its share of the rim and its place in the grid.
     */
    public static float[] face(int x, int y, int z, int f, double fx, double fz) {
        int[] v = {x, y, z}, o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        int[] base = new int[3], t = new int[3];
        for (int i = 0; i < 3; i++) {
            // The texel's place along each axis: counted from the corner, back from it along a negative axis, and on
            // the face's own plane along its normal (the voxel's side of it).
            base[i] = 16 * (v[i] + o[i]) - (a[i] < 0 || b[i] < 0 ? 1 : 0) - (a[i] == 0 && b[i] == 0 && o[i] == 1 ? 1 : 0);
        }
        float[] out = new float[5 * 256];
        for (int row = 0; row < 16; row++) {
            for (int u = 0; u < 16; u++) {
                for (int i = 0; i < 3; i++) {
                    t[i] = base[i] + a[i] * u + b[i] * row;
                }
                int k = 5 * (row * 16 + u);
                prepare(t[0], t[1], t[2], fx, fz, out, k);
                // The place's bits as they are, so it is exact however far out.
                out[k + 2] = Float.intBitsToFloat(t[0]);
                out[k + 3] = Float.intBitsToFloat(t[1]);
                out[k + 4] = Float.intBitsToFloat(t[2]);
            }
        }
        return out;
    }

    /**
     * Whether a texel of a wall rising from the stain's ground, {@code rise} blocks over that ground, at the column
     * {@code (tx, tz)} of the grid, is reached {@code seconds} into the stain, its own time being {@code time}: only a
     * little way up, to a ragged edge, and climbing there over a while.
     */
    public static boolean climbs(int tx, int tz, double rise, double time, double seconds) {
        return rise <= creep(tx, tz) && seconds >= time + CLIMB * Math.max(0, rise);
    }

    /** How far up a wall the stain climbs at the column {@code (tx, tz)} of the grid (blocks). */
    static double creep(int tx, int tz) {
        return CREEP + CREEP_MORE * noise(tx * CREEP_SCALE, 0, tz * CREEP_SCALE, 31) + CREEP_GRAIN * unit(tx, 0, tz, 32);
    }

    /** {@link #mask(int, int, int, int, double, double, double, double, int[], int)} of a kept {@link #face}. */
    public static int mask(float[] face, double seconds, double share, int[] rows, int at) {
        int count = 0;
        for (int row = 0; row < 16; row++) {
            int bits = 0;
            for (int u = 0; u < 16; u++) {
                int k = 5 * (row * 16 + u);
                if (inked(face[k], face[k + 1], Float.floatToRawIntBits(face[k + 2]),
                        Float.floatToRawIntBits(face[k + 3]), Float.floatToRawIntBits(face[k + 4]), seconds, share)) {
                    bits |= 1 << u;
                }
            }
            rows[at + row] = bits;
            count += Integer.bitCount(bits);
        }
        return count;
    }

    /** Smooth noise 0..1 over the grid (value noise, eased between whole points). */
    static double noise(double x, double y, double z, int salt) {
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

    private static double unit(int x, int y, int z, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L ^ salt * 0xD6E8FEB86659FD93L;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return ((h ^ (h >>> 31)) >>> 11) * 0x1.0p-53;
    }
}
