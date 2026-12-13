package tremor.core.lair;

import tremor.core.path.PathMap;
import tremor.core.shape.NestStrand;

/**
 * A main nest's strand hauls the player it took as a rope under load (the owner, 2026-12-04: «Щупальца чтоб не так
 * шаблоно по блокам передвигались когда куда-то тянутся ... чтоб чела волочило более рандомно ... Ну короче чтоб было
 * реально ощущение что всё шупальце тащит тяжелого игрока, а не по рельсам он едет»; on its pace: «не надо рывками,
 * его должно быстро тянуть просто не ровно как по рельсам»). The strand reels in at a steady pace ({@link NestDrag#arc});
 * the body on its end is a weight ({@link Weight}): it lags the pull, swings wide on turns, yaws and rocks, is bumped
 * over steps, never in a wall; the rope from its legs to the nest is taut, straight between the corners it bends round
 * and off the floor there, never through a block ({@link #taut}). Of the strand's way, the lair's open cells and the
 * film's times alone, so every client works out the same. Plain Java.
 */
public final class NestHaul {
    /**
     * The weight's pull toward the strand's point at the legs, and its damping (a tick): it lags some 0.7 blocks behind
     * at the pace, a little past and back where the way turns; its yaw toward the rope's pull, and its damping.
     */
    static final double PULL = 0.06, DAMP = 0.2, TURN = 0.08, TURN_DAMP = 0.3;
    /** It drifts as much as this to the sides of the strand's way as it is hauled (blocks), slowly, never into a wall. */
    static final double DRIFT = 0.35;
    /** The body lying on its back is this wide from its middle (blocks): kept so far off a wall. */
    static final double WIDE = 0.3;
    /** The rope's pull is taken toward its point this far further along toward the nest (blocks). */
    static final double AHEAD = 1.2;

    private NestHaul() {
    }

    /**
     * The body hauled as a weight, a tick at a time from the grab to the end of the drag and a little after: where its
     * feet are on the floor (lair coordinates), which way it faces (degrees, as a body's yaw: its feet toward the pull),
     * how far it rocks about its length (radians) and how far a step bumped it up (blocks).
     */
    public static final class Weight {
        final double[] x, y, z, yaw, roll, bump;

        public Weight(NestStrand.Way way, PathMap.Cells cells, NestDrag d, long seed) {
            int n = d.end() + NestDrag.GROW + NestDrag.LIFT + 2;
            x = new double[n];
            y = new double[n];
            z = new double[n];
            yaw = new double[n];
            roll = new double[n];
            bump = new double[n];
            java.util.Random r = new java.util.Random(seed);
            double wobble = r.nextDouble() * 100, rock = r.nextDouble() * 100;
            double[] f = way.along(d.arc(0));
            double fx = f[0], fz = f[2], vx = 0, vz = 0, fy = floor(cells, fx, fz, f[1]);
            double psi = pull(way, d, 0, fx, fz, Double.NaN), w = 0, ro = 0, rv = 0, up = 0, uv = 0;
            for (int t = 0; t < n; t++) {
                x[t] = fx;
                y[t] = fy;
                z[t] = fz;
                yaw[t] = psi;
                roll[t] = ro;
                bump[t] = up;
                // Pulled toward the strand's point at the legs, drifting a little to the sides of it as a weight does.
                double arc = d.arc(t + 1);
                double[] rail = way.along(arc), on = way.along(Math.max(0, arc - 0.5));
                double ox = on[0] - rail[0], oz = on[2] - rail[2], on2 = Math.max(1e-6, Math.hypot(ox, oz));
                double drift = DRIFT * Math.max(-1, Math.min(1, 1.6 * tremor.core.noise.PerlinNoise.noise(t * 0.045 + wobble,
                        wobble * 0.7, 1.7))) * Math.min(1, Math.max(0, t - NestDrag.COIL) / 10.0)
                        * Math.min(1, Math.max(0, d.end() - 4 - t) / 12.0); // none as it gets to the end of the drag
                double tx = rail[0] - oz / on2 * drift, tz = rail[2] + ox / on2 * drift;
                double ax = PULL * (tx - fx) - DAMP * vx, az = PULL * (tz - fz) - DAMP * vz;
                vx += ax;
                vz += az;
                double nx = fx + vx, nz = fz + vz, ny = floor(cells, nx, nz, rail[1]);
                // Never into a wall: kept its width off it, its way into it lost (it slides along).
                double[] kept = keep(cells, fx, fz, nx, nz, ny);
                if (kept[0] != nx) {
                    vx = 0;
                }
                if (kept[1] != nz) {
                    vz = 0;
                }
                nx = kept[0];
                nz = kept[1];
                ny = floor(cells, nx, nz, rail[1]);
                if (Math.abs(ny - fy) > 0.3) {
                    uv += 0.05 + 0.03 * r.nextDouble(); // bumped over a step's edge
                }
                uv += -0.3 * up - 0.4 * uv;
                up = Math.max(0, up + uv);
                // Its yaw after the rope's pull, with weight, wavering a little; it rocks with the sideways pull.
                double want = pull(way, d, t + 1, nx, nz, psi) + 5 * Math.sin(0.11 * t + wobble) * Math.min(1, t / 20.0);
                double dw = TURN * wrap(want - psi) - TURN_DAMP * w;
                w += dw;
                psi += w;
                double h = Math.toRadians(psi), side = ax * Math.cos(h) + az * Math.sin(h); // across the body
                rv += -0.12 * ro - 0.3 * rv + 1.5 * side + 0.004 * Math.sin(0.23 * t + rock);
                ro = Math.max(-0.25, Math.min(0.25, ro + rv));
                fx = nx;
                fz = nz;
                fy = ny;
            }
        }

        /** At {@code t} ticks after the grab (between ticks): {x, y, z, yaw, roll, bump}. */
        public double[] at(double t) {
            double i = Math.max(0, Math.min(x.length - 1, t));
            int a = (int) Math.floor(i), b = Math.min(x.length - 1, a + 1);
            double k = i - a;
            return new double[]{x[a] + (x[b] - x[a]) * k, y[a] + (y[b] - y[a]) * k, z[a] + (z[b] - z[a]) * k,
                    yaw[a] + wrap(yaw[b] - yaw[a]) * k, roll[a] + (roll[b] - roll[a]) * k, bump[a] + (bump[b] - bump[a]) * k};
        }

        /** Whether it has got to the end of the drag: some 0.1 blocks from it at most, still. */
        public boolean settled(NestStrand.Way way, NestDrag d) {
            double[] e = way.along(d.to);
            int last = x.length - 1;
            return Math.hypot(x[last] - e[0], z[last] - e[2]) < 0.1;
        }
    }

    /** The yaw (degrees) of the rope's pull on feet at {@code x, z} at tick {@code t}: toward its point further on; {@code was} if right there. */
    private static double pull(NestStrand.Way way, NestDrag d, double t, double x, double z, double was) {
        double[] a = way.along(Math.max(0, d.arc(t) - AHEAD));
        double dx = a[0] - x, dz = a[2] - z;
        if (Math.hypot(dx, dz) < 0.05) {
            if (!Double.isNaN(was)) {
                return was;
            }
            double[] b = way.along(d.arc(t) + 0.5);
            dx = a[0] - b[0];
            dz = a[2] - b[2];
        }
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** The floor's top under {@code x, z} near the height {@code near}: the first open cell over a solid one, a block up to three down. */
    static double floor(PathMap.Cells cells, double x, double z, double near) {
        int cx = (int) Math.floor(x), cz = (int) Math.floor(z), top = (int) Math.floor(near + 0.5) + 1;
        for (int y = top; y >= top - 4; y--) {
            if (cells.open(cx, y, cz) && !cells.open(cx, y - 1, cz)) {
                return y;
            }
        }
        return near;
    }

    /** Feet moved from {@code x, z} to {@code nx, nz} on the floor at {@code y}: held {@link #WIDE} off any wall, each way on its own. */
    private static double[] keep(PathMap.Cells cells, double x, double z, double nx, double nz, double y) {
        int cy = (int) Math.floor(y + 0.5);
        if (!cells.open((int) Math.floor(nx + Math.signum(nx - x) * WIDE), cy, (int) Math.floor(z))) {
            nx = x;
        }
        if (!cells.open((int) Math.floor(nx), cy, (int) Math.floor(nz + Math.signum(nz - z) * WIDE))) {
            nz = z;
        }
        return new double[]{nx, nz};
    }

    static double wrap(double d) {
        d %= 360;
        return d >= 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    /**
     * The rope pulled taut along {@code path} (points {x, y, z, ...} from its end at the legs to the nest, lair
     * coordinates): straight between the corners it bends round, kept off the blocks by {@code r} (blocks), each corner
     * one of the path's points: from each corner on to the farthest point of the path seen from it through open cells.
     * Its points, from the legs on.
     */
    public static java.util.List<double[]> taut(PathMap.Cells cells, java.util.List<double[]> path, double r) {
        java.util.List<double[]> out = new java.util.ArrayList<>();
        int n = path.size();
        if (n == 0) {
            return out;
        }
        int i = 0;
        out.add(path.get(0));
        while (i < n - 1) {
            // The farthest seen from here: doubling, then halving back (along a cave's way it is seen up to a corner).
            int lo = i + 1, step = 1;
            while (lo + step < n && clear(cells, path.get(i), path.get(lo + step), r)) {
                lo += step;
                step *= 2;
            }
            int hi = Math.min(n - 1, lo + step);
            while (hi - lo > 1) {
                int mid = (lo + hi) >>> 1;
                if (clear(cells, path.get(i), path.get(mid), r)) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            }
            if (hi == n - 1 && clear(cells, path.get(i), path.get(hi), r)) {
                lo = hi;
            }
            out.add(path.get(lo));
            i = lo;
        }
        return out;
    }

    /** Whether the straight line from {@code a} to {@code b} goes through open cells only, {@code r} off the blocks across. */
    static boolean clear(PathMap.Cells cells, double[] a, double[] b, double r) {
        double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2], len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int steps = Math.max(1, (int) Math.ceil(len / 0.15));
        for (int s = 1; s < steps; s++) {
            double k = s / (double) steps, x = a[0] + dx * k, y = a[1] + dy * k, z = a[2] + dz * k;
            if (!cells.open((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z))
                    || !cells.open((int) Math.floor(x + r), (int) Math.floor(y), (int) Math.floor(z))
                    || !cells.open((int) Math.floor(x - r), (int) Math.floor(y), (int) Math.floor(z))
                    || !cells.open((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z + r))
                    || !cells.open((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z - r))
                    || !cells.open((int) Math.floor(x), (int) Math.floor(y - r), (int) Math.floor(z))) {
                return false;
            }
        }
        return true;
    }
}
