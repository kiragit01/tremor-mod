package tremor.core.deform;

import java.util.ArrayList;
import java.util.List;

import tremor.core.VoxelView;
import tremor.core.math.Vec3;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.core.shape.BumpShape;
import tremor.core.surface.NormalField;

/** Finds the surface voxels a bump deforms. */
public final class SurfaceCollector {
    /**
     * Selection limits around the bump centre.
     *
     * @param radius       maximum distance of a voxel centre from the bump centre
     * @param normalBand   maximum distance of a voxel centre from the bump's tangent plane
     * @param minNormalDot minimum dot product of the voxel's smoothed normal with the bump normal
     */
    public record Options(double radius, double normalBand, double minNormalDot) {
        /** @throws IllegalArgumentException if {@code radius} is not finite and {@code >= 0}, or a value is NaN */
        public Options {
            if (!(radius >= 0) || !Double.isFinite(radius)) {
                throw new IllegalArgumentException("radius must be finite and >= 0: " + radius);
            }
            if (!(normalBand >= 0)) {
                throw new IllegalArgumentException("normalBand must be >= 0: " + normalBand);
            }
            if (Double.isNaN(minNormalDot)) {
                throw new IllegalArgumentException("minNormalDot must not be NaN");
            }
        }

        /** {@code radius = params.influenceRadius()}, {@code normalBand = 2.5}, {@code minNormalDot = -0.2}. */
        public static Options forParams(BumpParams params) {
            return new Options(params.influenceRadius(), BumpShape.BAND, -0.2);
        }
    }

    private SurfaceCollector() {
    }

    /**
     * Whether the voxel's neighbour along the axis nearest to its normal is open. Its copies are drawn out along that
     * axis, so they rise out of the ground rather than through the voxel beyond: not so a voxel under a top one block
     * wide, whose open sides cancel and leave it the normal of the top.
     */
    public static boolean pushable(VoxelView view, int x, int y, int z, Vec3 normal) {
        int[] axis = ThinSwell.axisStep(normal);
        return view.isOpen(x + axis[0], y + axis[1], z + axis[2]);
    }

    /** A voxel open above whose normal rises at least this much (the cosine with up) has its copies go up. */
    static final double UP_BIAS = 0.3;
    private static final Vec3 UP = new Vec3(0, 1, 0);
    /** A voxel faces an open side at least this much (the cosine) for its copies to go out that way instead. */
    static final double MIN_SIDE_DOT = 0.2;
    private static final int[][] AXES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    /** The open space on a bump's own side is looked for this far beyond its radius (blocks, {@link #collect}). */
    static final double FLOOD_BEYOND = 2;

    /**
     * The normal the copies of a surface voxel go out along: straight up if it is open above and faces up by
     * {@value #UP_BIAS} at least; else its own if {@link #pushable}; else the open axis it faces
     * most (the face of a ledge under its top: the top is over it, the drop ahead), so it moves with the hill instead
     * of standing still in it; null if it faces no open side by {@value #MIN_SIDE_DOT} (a voxel under a top one block
     * wide, whose open sides cancel).
     */
    public static Vec3 pushNormal(VoxelView view, int x, int y, int z, Vec3 normal) {
        if (ThinSwell.axisStep(normal)[1] != 1 && normal.y() >= UP_BIAS && view.isOpen(x, y + 1, z)) {
            return UP; // a slope of steps rises as one (the user's terraces: the copies of neighbours went up and aside)
        }
        if (pushable(view, x, y, z, normal)) {
            return normal;
        }
        Vec3 best = null;
        double bestDot = MIN_SIDE_DOT;
        for (int[] d : AXES) {
            double dot = normal.x() * d[0] + normal.y() * d[1] + normal.z() * d[2];
            if (dot > bestDot && view.isOpen(x + d[0], y + d[1], z + d[2])) {
                bestDot = dot;
                best = new Vec3(d[0], d[1], d[2]);
            }
        }
        return best;
    }

    private static final Vec3 DOWN = new Vec3(0, -1, 0);

    /**
     * The way a surface voxel moves whose smoothed normal cancels or faces no open side (a floor one block thick over a
     * cave, a lip over a drop, a block among pits: the user saw them stand still as the ground rose and breathed):
     * straight up if it is open above, else straight down if open below (a ceiling as thin); null otherwise.
     */
    public static Vec3 openWay(VoxelView view, int x, int y, int z) {
        return openWay(view, x, y, z, null);
    }

    /**
     * {@link #openWay}, but along {@code prefer} (an axis) first if it is open that way: a wall one block thick has no
     * normal of its own, and a ring running over its face moves it out of that face.
     */
    public static Vec3 openWay(VoxelView view, int x, int y, int z, Vec3 prefer) {
        if (prefer != null) {
            int[] a = ThinSwell.axisStep(prefer);
            if (view.isOpen(x + a[0], y + a[1], z + a[2])) {
                return new Vec3(a[0], a[1], a[2]);
            }
        }
        return view.isOpen(x, y + 1, z) ? UP : view.isOpen(x, y - 1, z) ? DOWN : null;
    }

    /**
     * Whether the surface voxel {@code (x, y, z)}, off the plane of a bump through {@code center} with
     * {@code normal}, is still ground that plane runs through: raised ground, solid all the way back to the plane,
     * or sunken ground, open all the way out to it. The top of a ledge the bump stands at the foot of is, and the
     * floor at the foot of one it stands on; the floor of a cave under its roof is not, nor the crown of a tree over
     * the ground. Looked at a block at a time along the normal: back from the voxel's centre for raised ground, out
     * from the cell before its open side {@code (ax, ay, az)} for sunken ground (so that a wall, whose open side is
     * not the normal's, is not hidden by the wall over it, whichever way the normal leans).
     */
    public static boolean seesPlane(VoxelView view, int x, int y, int z, int ax, int ay, int az, Vec3 center,
                                    Vec3 normal) {
        double px = x + 0.5, py = y + 0.5, pz = z + 0.5;
        double along = (px - center.x()) * normal.x() + (py - center.y()) * normal.y()
                + (pz - center.z()) * normal.z();
        int steps = (int) Math.abs(along);
        if (along > 0) {
            for (int k = 1; k <= steps; k++) {
                if (!view.isSolid((int) Math.floor(px - k * normal.x()), (int) Math.floor(py - k * normal.y()),
                        (int) Math.floor(pz - k * normal.z()))) {
                    return false;
                }
            }
            return true;
        }
        for (int k = 0; k < steps; k++) {
            if (view.isSolid((int) Math.floor(px + ax + k * normal.x()), (int) Math.floor(py + ay + k * normal.y()),
                    (int) Math.floor(pz + az + k * normal.z()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * The step the wall voxel {@code (x, y, z)}, open toward {@code (ax, ay, az)}, is the side of, as a bump standing
     * the way {@code (ux, uy, uz)} sees it: the voxel that wall ends in going that way (the step's top) and the one
     * under the cell before the wall going the other way (its foot). Null if either is more than {@code reach}
     * voxels off: then it is a wall, not a step.
     *
     * @return the centres of the top voxel and of the foot voxel: {@code {x, y, z, x, y, z}}
     */
    public static double[] step(VoxelView view, int x, int y, int z, int ax, int ay, int az, int ux, int uy, int uz,
                                int reach) {
        int t = 0;
        while (t <= reach && view.isSolid(x + ux * (t + 1), y + uy * (t + 1), z + uz * (t + 1))) {
            t++;
        }
        int fx = x + ax, fy = y + ay, fz = z + az;
        if (t > reach || view.isSolid(fx, fy, fz)) {
            return null;
        }
        int s = 1;
        while (s <= reach + 1 && !view.isSolid(fx - ux * s, fy - uy * s, fz - uz * s)) {
            s++;
        }
        if (s > reach + 1) {
            return null;
        }
        return new double[]{x + ux * t + 0.5, y + uy * t + 0.5, z + uz * t + 0.5,
                fx - ux * s + 0.5, fy - uy * s + 0.5, fz - uz * s + 0.5};
    }

    /**
     * All surface voxels whose centre {@code p} satisfies {@code |p - c| <= radius}, {@code |(p - c)·n| <= normalBand}
     * and {@code smoothNormal(p)·n >= minNormalDot} ({@code c}, {@code n} from the frame). The band and normal filters
     * keep e.g. a cave ceiling right above a floor bump from bulging too. A voxel whose smoothed normal cancels to zero
     * or faces no open side takes {@link #openWay} instead (skipped if it has none), so every returned normal is a
     * unit vector. Only ground on the bump's own side: the open cell its copies go out into must be one the open space
     * in front of the bump reaches across faces within {@value #FLOOD_BEYOND} blocks more than the radius (the owner:
     * a tremor gnawing at a box a player walled themselves into raised the floor inside before it got in; through the
     * breach the hill swells in). A bump with no open voxel in front of it (buried) holds nothing back.
     *
     * @return a new mutable list, sorted by y, then z, then x
     */
    public static List<SurfacePoint> collect(VoxelView view, BumpFrame frame, Options options) {
        Scan scan = new Scan(view, frame, options);
        scan.advance(Integer.MAX_VALUE);
        return scan.points();
    }

    /**
     * {@link #collect} a little at a time: the same points in the same order, over as many {@link #advance} calls as
     * the caller likes, so that the collection of a giant bump (tens of thousands of surface voxels) can be spread over
     * frames. Each row of the box along x is first cut down to where the sphere and the band can hold a voxel centre,
     * so the scan costs about the band's volume rather than the box's (most of a giant's box is far off its band).
     * Not thread-safe; the view must not change during the scan.
     */
    public static final class Scan {
        /** Slack for rounding when a whole row is cut away: far above it, far below a voxel. */
        private static final double ROUNDING = 1e-6;
        /** A box bigger than this (voxels) is not flooded: nothing held back (no hill comes near it). */
        private static final long MAX_FLOOD = 1L << 26;
        private final VoxelView view;
        private final NormalField field;
        private final Vec3 n;
        private final double cx, cy, cz, nx, ny, nz, r, r2, band, minDot;
        private final int minX, maxX, minY, maxY, minZ, maxZ;
        /** The row being scanned, the voxel looked at next in it and the last one of it worth a look. */
        private int y, z, x, rowEnd;
        private boolean done;
        private final List<SurfacePoint> points = new ArrayList<>();
        /**
         * The open voxels on the bump's own side, a bit each ({@link #reached}), flooded before the rows are scanned;
         * null if none is held back. The flood's box, its sphere, and the voxels still to spread from (indices).
         */
        private long[] reached;
        private int floodX, floodY, floodZ, sizeX, sizeY, sizeZ;
        private double flood2;
        private int[] stack;
        private int stacked;

        public Scan(VoxelView view, BumpFrame frame, Options options) {
            this.view = view;
            this.field = new NormalField(view);
            Vec3 c = frame.center();
            n = frame.normal();
            cx = c.x();
            cy = c.y();
            cz = c.z();
            nx = n.x();
            ny = n.y();
            nz = n.z();
            r = options.radius();
            r2 = r * r;
            band = options.normalBand();
            minDot = options.minNormalDot();
            // Voxel x is inside the box if its centre x + 0.5 lies in [cx - r, cx + r].
            minX = (int) Math.ceil(cx - r - 0.5);
            maxX = (int) Math.floor(cx + r - 0.5);
            minY = (int) Math.ceil(cy - r - 0.5);
            maxY = (int) Math.floor(cy + r - 0.5);
            minZ = (int) Math.ceil(cz - r - 0.5);
            maxZ = (int) Math.floor(cz + r - 0.5);
            done = minX > maxX || minY > maxY || minZ > maxZ;
            y = minY;
            z = minZ - 1; // the first advance steps into the first row
            x = 1;
            rowEnd = 0;
            if (!done) {
                startFlood();
            }
        }

        /**
         * Looks at up to {@code maxVoxels} more voxels: first those the flood spreads from, then those of the box (a row
         * cut away whole counts as one).
         *
         * @return true once the scan is complete (then {@link #points} is final)
         */
        public boolean advance(int maxVoxels) {
            int left = maxVoxels;
            for (; left > 0 && stacked > 0; left--) {
                int i = stack[--stacked];
                int fx = floodX + i % sizeX, rest = i / sizeX, fz = floodZ + rest % sizeZ, fy = floodY + rest / sizeZ;
                for (int[] d : AXES) {
                    spread(fx + d[0], fy + d[1], fz + d[2]);
                }
            }
            for (; left > 0 && !done; left--) {
                if (x > rowEnd) {
                    nextRow();
                } else {
                    look(x++);
                }
            }
            return done;
        }

        /**
         * The flood starts at the first open voxel in front of the centre along the normal (as a ring's scan does,
         * {@link ZoneScan}), out to {@value #FLOOD_BEYOND} blocks beyond the radius; none there, nothing is held back.
         */
        private void startFlood() {
            double fr = r + FLOOD_BEYOND;
            floodX = (int) Math.ceil(cx - fr - 0.5);
            floodY = (int) Math.ceil(cy - fr - 0.5);
            floodZ = (int) Math.ceil(cz - fr - 0.5);
            sizeX = (int) Math.floor(cx + fr - 0.5) - floodX + 1;
            sizeY = (int) Math.floor(cy + fr - 0.5) - floodY + 1;
            sizeZ = (int) Math.floor(cz + fr - 0.5) - floodZ + 1;
            long volume = (long) sizeX * sizeY * sizeZ;
            if (volume > MAX_FLOOD) {
                return;
            }
            flood2 = fr * fr;
            reached = new long[(int) ((volume + 63) >>> 6)];
            stack = new int[64];
            for (double t = 0.6; t < 3.2 && stacked == 0; t += 0.5) {
                spread((int) Math.floor(cx + nx * t), (int) Math.floor(cy + ny * t), (int) Math.floor(cz + nz * t));
            }
            if (stacked == 0) {
                reached = null; // buried: no open side to hold it to
                stack = null;
            }
        }

        /**
         * The flood takes the voxel if it is open, no barrier (a closed door, a chest: the hill stops at it as the
         * creature does), in its sphere and new to it.
         */
        private void spread(int vx, int vy, int vz) {
            double dx = vx + 0.5 - cx, dy = vy + 0.5 - cy, dz = vz + 0.5 - cz;
            int i = index(vx, vy, vz);
            if (i < 0 || dx * dx + dy * dy + dz * dz > flood2 || (reached[i >>> 6] & 1L << i) != 0
                    || !view.isOpen(vx, vy, vz) || view.isBarrier(vx, vy, vz, true)
                    || view.isBarrier(vx, vy, vz, false)) {
                return;
            }
            reached[i >>> 6] |= 1L << i;
            if (stacked == stack.length) {
                stack = java.util.Arrays.copyOf(stack, stack.length * 2);
            }
            stack[stacked++] = i;
        }

        /** The voxel's bit in the flood's box, or -1 outside it. */
        private int index(int vx, int vy, int vz) {
            int lx = vx - floodX, ly = vy - floodY, lz = vz - floodZ;
            return lx < 0 || lx >= sizeX || ly < 0 || ly >= sizeY || lz < 0 || lz >= sizeZ ? -1
                    : (ly * sizeZ + lz) * sizeX + lx; // under MAX_FLOOD: fits
        }

        private boolean reached(int vx, int vy, int vz) {
            int i = index(vx, vy, vz);
            return i >= 0 && (reached[i >>> 6] & 1L << i) != 0;
        }

        /**
         * Whether the copies of the surface voxel go out into the bump's own side: the open cell along the way they go
         * (as the renderer takes it: {@link #pushNormal}, else the normal), or, with that one shut, any open cell beside it.
         */
        private boolean ownSide(int vx, int vy, int vz, Vec3 normal) {
            Vec3 push = pushNormal(view, vx, vy, vz, normal);
            int[] a = ThinSwell.axisStep(push == null ? normal : push);
            if (view.isOpen(vx + a[0], vy + a[1], vz + a[2])) {
                return reached(vx + a[0], vy + a[1], vz + a[2]);
            }
            for (int[] d : AXES) {
                if (reached(vx + d[0], vy + d[1], vz + d[2])) {
                    return true;
                }
            }
            return false;
        }

        public boolean done() {
            return done;
        }

        /** Surface points found so far, sorted by y, then z, then x; a live view, final once {@link #done}. */
        public List<SurfacePoint> points() {
            return points;
        }

        /**
         * Steps to the next row and cuts it to the voxels whose centres can lie in the sphere and in the band, with a
         * voxel to spare at each end for rounding: every one of them still goes through the exact tests in
         * {@link #look}, so the cut changes nothing but the cost.
         */
        private void nextRow() {
            if (++z > maxZ) {
                z = minZ;
                if (++y > maxY) {
                    done = true;
                    return;
                }
            }
            double dy = y + 0.5 - cy, dz = z + 0.5 - cz;
            double s = Math.sqrt(Math.max(0, r2 - dy * dy - dz * dz)); // |dx| at most, in the sphere
            double lo = cx - s - 0.5, hi = cx + s - 0.5;
            double k = dy * ny + dz * nz; // the row's offset from the tangent plane, but for dx·nx
            if (Math.abs(nx) * r >= 1e-9) {
                double a = (-band - k) / nx, b = (band - k) / nx; // where dx·nx + k leaves the band
                lo = Math.max(lo, Math.min(a, b) + cx - 0.5);
                hi = Math.min(hi, Math.max(a, b) + cx - 0.5);
            } else if (Math.abs(k) > band + ROUNDING) {
                x = 1; // dx·nx is next to nothing here: the whole row is off the band
                rowEnd = 0;
                return;
            }
            x = (int) Math.max(minX, Math.ceil(lo) - 1);
            rowEnd = (int) Math.min(maxX, Math.floor(hi) + 1);
        }

        private void look(int x) {
            double dx = x + 0.5 - cx, dy = y + 0.5 - cy, dz = z + 0.5 - cz;
            if (dx * dx + dy * dy + dz * dz > r2) {
                return;
            }
            if (Math.abs(dx * nx + dy * ny + dz * nz) > band) {
                return;
            }
            if (!field.isSurface(x, y, z)) {
                return;
            }
            Vec3 normal = field.smooth(x, y, z);
            if (normal.isNearZero() || pushNormal(view, x, y, z, normal) == null) {
                normal = openWay(view, x, y, z);
            }
            if (normal == null || normal.dot(n) < minDot || reached != null && !ownSide(x, y, z, normal)) {
                return;
            }
            points.add(new SurfacePoint(x, y, z, normal));
        }
    }
}
