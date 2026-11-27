package tremor.core.shape;

import tremor.core.math.SeedMix;
import tremor.core.noise.PerlinNoise;

/**
 * Flesh smeared over the rock round a thing of flesh that gathers there and shuts a way, a plug or a membrane (the
 * owner, 2026-11-27, of the hollow's plug of flesh: the walls the closed passage abuts «размазаны хаотично плотью или
 * плоскими пикселями, типа там повышенная плотность которая образовала этот плотный переход»). Given the cells it
 * gathers round: the faces of rock open to the air near them ({@link #faces}), and on each such face the texels
 * smeared, on the face's 16-texel grid as {@link SwallowBlots} lays it ({@link #face}): all but whole by the cells,
 * thinning out into the bare rock one to three blocks off them, how far by a slow noise (far on one wall, near on the
 * next), in blots drawn out along the way, holes in it, drops and flecks flung past it; in three tones (darker at its
 * fringe, mottled lighter where it is dense) and as thick as a texel or two where it is densest, by the cells, for a
 * raised look (drawn flat, nothing else is lost). One field over every face, so that it runs on over their edges and
 * round their corners; never a ring or an even front. Plain Java, and the same for the same cells and seed: drawing it
 * is the caller's.
 */
public final class WallSmear {
    /** A texel's tone: bare, the darker flesh of the smear's fringe, the flesh, the lighter flesh. */
    public static final byte NONE = -1, DARK = 0, FLESH = 1, LIGHT = 2;
    /**
     * How far it spreads from the nearest of its cells, at least and up to this much more by a slow noise: half of
     * the rock is smeared a block off them where it spreads least, a block and a half where most; flecks fly a block
     * or so farther. (Twice as far, seen in the game on 2026-11-27, it filled a tunnel two wide from four blocks off
     * and the plug it gathers round was lost in it.)
     */
    static final double SPREAD = 0.45, SPREAD_MORE = 0.35;
    /** The step to each side, by Direction ordinal: down, up, north, south, west, east. */
    private static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};
    /** The axes of its noise, turned off the world's grid, on which the faces lie: unturned it went in squares. */
    private static final double[] TURN = {0.6161, -0.3188, 0.7202, 0.6733, 0.6877, -0.2715, -0.4088, 0.6522, 0.6384};

    /** Which cells are rock. */
    public interface Rock {
        boolean solid(int x, int y, int z);
    }

    private WallSmear() {
    }

    /**
     * The faces of rock open to the air round {@code cells} ({@code x, y, z} of each; open themselves, whatever
     * {@code rock} says): those of the open cells reached from them through open cells within {@code reach} blocks of
     * their bounds, each once: {@code x, y, z, side} of each (the block's, and which of its faces, a Direction's
     * ordinal).
     */
    public static int[] faces(Rock rock, int[] cells, int reach) {
        int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] hi = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (int i = 0; i + 2 < cells.length; i += 3) {
            for (int a = 0; a < 3; a++) {
                lo[a] = Math.min(lo[a], cells[i + a] - reach);
                hi[a] = Math.max(hi[a], cells[i + a] + reach);
            }
            if (seen.add(key(cells[i], cells[i + 1], cells[i + 2]))) {
                queue.add(new int[]{cells[i], cells[i + 1], cells[i + 2]});
            }
        }
        java.util.Set<Long> found = new java.util.LinkedHashSet<>();
        java.util.List<int[]> faces = new java.util.ArrayList<>();
        while (!queue.isEmpty() && seen.size() < 4_000) {
            int[] at = queue.poll();
            for (int s = 0; s < 6; s++) {
                int x = at[0] + DX[s], y = at[1] + DY[s], z = at[2] + DZ[s];
                if (rock.solid(x, y, z)) {
                    if (found.add(key(x, y, z) * 8 + (s ^ 1))) {
                        faces.add(new int[]{x, y, z, s ^ 1});
                    }
                } else if (x >= lo[0] && x <= hi[0] && y >= lo[1] && y <= hi[1] && z >= lo[2] && z <= hi[2]
                        && seen.add(key(x, y, z))) {
                    queue.add(new int[]{x, y, z});
                }
            }
        }
        int[] all = new int[4 * faces.size()];
        for (int i = 0; i < faces.size(); i++) {
            System.arraycopy(faces.get(i), 0, all, 4 * i, 4);
        }
        return all;
    }

    /**
     * The smear on face {@code side} (a Direction's ordinal) of block (x, y, z) round {@code cells} ({@code x, y, z} of
     * each): for each texel ({@code v * 16 + u}, u along {@link SwallowBlots#AXIS_U}, v along
     * {@link SwallowBlots#AXIS_V}, from the face's corner {@link SwallowBlots#ORIGIN}) its tone into {@code tone}
     * ({@link #NONE} where bare), how many texels thick it is there into {@code thick} (0, 1 or 2) and its blocks from
     * the nearest cell into {@code from}; whether any texel is smeared. {@code axis}: the way's (0 x, 2 z; -1 none),
     * along which its lobes are drawn out; {@code seed}: its own.
     */
    public static boolean face(int x, int y, int z, int side, int[] cells, int axis, long seed, byte[] tone, byte[] thick,
                               float[] from) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        double off = Math.floorMod(seed, 4096) * 0.0613;
        double[] p = new double[3];
        boolean any = false;
        for (int c = 0; c < 256; c++) {
            double u = (c & 15) + 0.5, v = (c >> 4) + 0.5;
            p[0] = x + o[0] + (a[0] * u + b[0] * v) / 16;
            p[1] = y + o[1] + (a[1] * u + b[1] * v) / 16;
            p[2] = z + o[2] + (a[2] * u + b[2] * v) / 16;
            double near = nearest(cells, p);
            // How dense it is here at the most, by how far from the cells and a slow noise: far on one wall, near on
            // the next. Then blots of it by a noise as strong, so that it thins out over blocks, not in a line.
            double spread = SPREAD + SPREAD_MORE * Math.max(0, Math.min(1, 0.5 + 1.6 * noise(p, axis, 2.4, 1.4, 1, off)));
            double base = 1.15 - 0.55 * near / spread;
            long tx = (long) Math.floor(p[0] * 16), ty = (long) Math.floor(p[1] * 16), tz = (long) Math.floor(p[2] * 16);
            double d = base + 1.6 * noise(p, axis, 7 / 16.0, 2.2, 2, off) + 0.5 * noise(p, axis, 2.5 / 16, 1, 3, off)
                    + 0.1 * (unit(seed, tx, ty, tz) - 0.5);
            double spot = noise(p, axis, 3.5 / 16, 1, 4, off);
            if (spot > 0.32 && base > -0.8) {
                d = Math.max(d, 0.02); // a drop past its edge
            } else if (spot < -0.34 && base < 1) {
                d = Math.min(d, -0.01); // a hole in it
            } else if (d <= 0 && base > -1 && unit(seed ^ 0x5BEC, tx, ty, tz) < 0.06 * (base + 1)) {
                d = 0.2; // a fleck flung farther
            }
            from[c] = (float) near;
            thick[c] = (byte) (d > 1.05 && near < 0.35 ? 2 : d > 0.8 && near < 0.8 ? 1 : 0);
            if (d <= 0) {
                tone[c] = NONE;
                continue;
            }
            double n = unit(seed ^ 0x5EA4, tx, ty, tz);
            tone[c] = d <= 0.15 ? DARK : d > 0.7 ? (n > 0.85 ? LIGHT : FLESH) : n < 0.2 ? DARK : FLESH;
            any = true;
        }
        return any;
    }

    /**
     * One face of rock with the smear on it: which ({@code x, y, z, side}, as {@link #faces} gives them) and each
     * texel's tone, thickness and blocks from the nearest cell ({@link #face}).
     */
    public record Face(int x, int y, int z, int side, byte[] tone, byte[] thick, float[] from) {
    }

    /**
     * The smear round {@code cells} kept in step with the rock as it stands: {@link #update} finds the faces again
     * ({@link #faces}), lays each new one's texels once ({@link #face}) and drops those gone, so that a block the
     * hollow's walls push out takes the smear where it stands, and the face it bared takes it too (the owner,
     * 2026-11-27: «когда стены вздуваются, то плоть на них не рендерится»: laid once, the smear stayed with faces the
     * blocks had left). Faces are looked for, not drawn: whatever draws them rides them on the ground's moving copies
     * itself. The caller's thread only.
     */
    public static final class Kept {
        private final int[] cells;
        private final int axis, reach, most;
        private final long seed;
        /** Whether faces found were left to lay at a later update (at most {@code most} are laid in one). */
        private boolean pending;
        /** Each face looked at, by its block and side; null where nothing of the smear lies on it. */
        private final java.util.Map<Long, Face> laid = new java.util.LinkedHashMap<>();

        /** {@code axis}, {@code seed}: as {@link #face}; {@code reach}: as {@link #faces}. */
        public Kept(int[] cells, int axis, int reach, long seed) {
            this(cells, axis, reach, seed, Integer.MAX_VALUE);
        }

        /**
         * As above, laying at most {@code most} new faces in one update and the rest at the next ones: the first
         * sight of a plug laid some 140 faces in one frame of 36 to 73 ms (runs of 2026-11-27).
         */
        public Kept(int[] cells, int axis, int reach, long seed, int most) {
            this.cells = cells.clone();
            this.axis = axis;
            this.reach = reach;
            this.seed = seed;
            this.most = most;
        }

        /** Whether faces found are still to be laid (the next update lays more). */
        public boolean pending() {
            return pending;
        }

        /** Finds the faces again as {@code rock} stands now; whether any came or went. */
        public boolean update(Rock rock) {
            int[] found = WallSmear.faces(rock, cells, reach);
            java.util.Set<Long> now = new java.util.HashSet<>();
            boolean changed = false;
            int left = most;
            pending = false;
            for (int i = 0; i + 3 < found.length; i += 4) {
                long id = key(found[i], found[i + 1], found[i + 2]) * 8 + found[i + 3];
                now.add(id);
                if (!laid.containsKey(id) && left-- <= 0) {
                    pending = true;
                } else if (!laid.containsKey(id)) {
                    byte[] tone = new byte[256], thick = new byte[256];
                    float[] from = new float[256];
                    laid.put(id, face(found[i], found[i + 1], found[i + 2], found[i + 3], cells, axis, seed, tone, thick, from)
                            ? new Face(found[i], found[i + 1], found[i + 2], found[i + 3], tone, thick, from) : null);
                    changed = true;
                }
            }
            return laid.keySet().retainAll(now) || changed;
        }

        /** The faces the smear lies on now. */
        public java.util.List<Face> faces() {
            java.util.List<Face> on = new java.util.ArrayList<>();
            for (Face face : laid.values()) {
                if (face != null) {
                    on.add(face);
                }
            }
            return on;
        }
    }

    /** How far the point {@code p} is from the nearest of {@code cells} (blocks; none inside one or on its face). */
    static double nearest(int[] cells, double[] p) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 2 < cells.length; i += 3) {
            double dx = Math.max(0, Math.max(cells[i] - p[0], p[0] - cells[i] - 1));
            double dy = Math.max(0, Math.max(cells[i + 1] - p[1], p[1] - cells[i + 1] - 1));
            double dz = Math.max(0, Math.max(cells[i + 2] - p[2], p[2] - cells[i + 2] - 1));
            best = Math.min(best, dx * dx + dy * dy + dz * dz);
        }
        return Math.sqrt(best);
    }

    /**
     * Gradient noise, -1 to 1 (mostly within a fifth of it), at {@code p} (blocks) in features about {@code size}
     * blocks across and {@code stretch} times that along {@code axis}; {@code salt} and {@code off} its own.
     */
    private static double noise(double[] p, int axis, double size, double stretch, int salt, double off) {
        double x = p[0] / (axis == 0 ? size * stretch : size), y = p[1] / size, z = p[2] / (axis == 2 ? size * stretch : size);
        return PerlinNoise.noise(TURN[0] * x + TURN[1] * y + TURN[2] * z + salt * 31.7 + off,
                TURN[3] * x + TURN[4] * y + TURN[5] * z + salt * 17.3 + off, TURN[6] * x + TURN[7] * y + TURN[8] * z + salt * 9.1);
    }

    /** A number 0..1 of its own for the texel (x, y, z) of the world's grid under {@code seed}. */
    private static double unit(long seed, long x, long y, long z) {
        return (SeedMix.of(seed, x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L) >>> 11) * 0x1.0p-53;
    }

    private static long key(int x, int y, int z) {
        return (long) x << 38 ^ (long) (y & 0xFFF) << 26 ^ z & 0x3FFFFFFL;
    }
}
