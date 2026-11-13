package tremor.core.shape;

/**
 * The bog's black as one continuous stain (the owner, 2026-11-13: the block borders were felt, though the dabs were
 * scattered): every texel of the world's one pixel grid (16 to a block) has its own time to go black, so nothing starts
 * or finishes block by block. The time grows with the distance across from the swallowed player's feet, pushed back
 * and forth by a slow noise over the grid (the front wavers, ragged) and a little by each texel's own chance (it fills
 * pixel by pixel at the front); drops flung ahead of it (small blots on a grid of their own, a little earlier than the
 * ground round them) are swallowed as it comes. It reaches out to a ragged rim (its reach wanders with a slow noise
 * round the feet); near it the black comes and goes slowly, a noise that drifts in time against the share of the rim.
 * It draws back the way it came, the texels that came last going first. The distance is across only, so the stain runs
 * on down the faces of steps and slopes. The same stain is the puddle a player taken by the bog rises out of. Plain
 * Java; every number provisional.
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
    /** The latest a texel can come (seconds), so the drawing back has the whole stain's span. */
    private static final double LAST = START + OUT * (REACH + REACH_MORE) + WAVER + JITTER;

    private SwallowStain() {
    }

    /**
     * Whether the texel {@code (tx, ty, tz)} of the grid is black {@code seconds} into the stain spreading from
     * {@code (fx, fz)} (blocks), {@code share} of it left as it draws back (1 while it holds).
     */
    public static boolean inked(int tx, int ty, int tz, double seconds, double fx, double fz, double share) {
        double x = (tx + 0.5) / 16, z = (tz + 0.5) / 16, d = Math.hypot(x - fx, z - fz);
        double reach = REACH + REACH_MORE * noise(tx * REACH_SCALE, 0, tz * REACH_SCALE, 3);
        if (d >= reach) {
            return false;
        }
        double time = START + OUT * d + WAVER * (2 * noise(tx * WAVER_SCALE, ty * WAVER_SCALE, tz * WAVER_SCALE, 5) - 1)
                + JITTER * unit(tx, ty, tz, 7);
        // Never before the start, however the front wavers near the feet.
        time = Math.max(START + JITTER * unit(tx, ty, tz, 8), Math.min(time, drop(tx, ty, tz, fx, fz)));
        if (seconds < time || time > LAST * share) {
            return false;
        }
        double rim = (reach - d) / RIM;
        return rim >= 1 || rim > noise(tx * RIM_SCALE, ty * RIM_SCALE + seconds * RIM_RATE, tz * RIM_SCALE, 11);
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
        int[] v = {x, y, z}, o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        int[] base = new int[3], t = new int[3];
        for (int i = 0; i < 3; i++) {
            // The texel's place along each axis: counted from the corner, back from it along a negative axis, and on
            // the face's own plane along its normal (the voxel's side of it).
            base[i] = 16 * (v[i] + o[i]) - (a[i] < 0 || b[i] < 0 ? 1 : 0) - (a[i] == 0 && b[i] == 0 && o[i] == 1 ? 1 : 0);
        }
        int count = 0;
        for (int row = 0; row < 16; row++) {
            int bits = 0;
            for (int u = 0; u < 16; u++) {
                for (int i = 0; i < 3; i++) {
                    t[i] = base[i] + a[i] * u + b[i] * row;
                }
                if (inked(t[0], t[1], t[2], seconds, fx, fz, share)) {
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
