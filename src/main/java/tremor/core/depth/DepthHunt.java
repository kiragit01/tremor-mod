package tremor.core.depth;

import tremor.core.chase.ChasePace;

/**
 * The creature of the Depth hunting the player in person, after the first frame: its head steers toward the player
 * (never along a fixed way), turning no faster than {@link #TURN}, so it comes on evenly and relentlessly and never
 * snaps round; its speed comes from {@link ChasePace} with the sprint-swim's pace, so it stays a breath behind whoever
 * it hunts, the fastest and the slowest alike. While the player breathes in a shelter it holds off a little beyond
 * its wanted distance, beside the way out, facing them (the caller says when, by {@link ChasePace#lurks}); then it
 * comes regardless.
 * <p>
 * Kept by the server and stepped every tick; the client is sent where its head is and which way it faces.
 */
public final class DepthHunt {
    /** The most its heading turns in a second: its front is hundreds of blocks across, so even this sweeps it fast. */
    public static final double TURN = Math.toRadians(9);
    /** How fast its speed may change (blocks a second, each second): nothing in it starts or stops at once. */
    public static final double ACCEL = 2.5;
    /** How much farther than its wanted distance it holds off while the player breathes in a shelter (blocks). */
    public static final double LURK_BACK = 2;
    /** It sets off this far beyond the visibility from the player: never seen arriving. */
    public static final double SPAWN_BEYOND = 15;
    /** Its heading never pitches steeper than this (the sine): its pose needs an up. */
    private static final double MAX_PITCH = 0.85;

    private double x, y, z, time;
    private final double[] f, v = new double[3];

    /** Its head's tip at {@code (x, y, z)}, facing {@code f}. */
    public DepthHunt(double x, double y, double z, double[] f) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.f = f.clone();
        level(this.f);
    }

    /**
     * Where it sets off when the chase begins: {@link #SPAWN_BEYOND} past the visibility from the player at
     * {@code (px, py, pz)}, on the side {@code (bx, bz)} it comes from (level, need not be unit), facing them.
     */
    public static DepthHunt behind(double px, double py, double pz, double bx, double bz, double visibility,
                                   double nearer) {
        double l = Math.max(1e-9, Math.hypot(bx, bz)), d = Math.max(4, visibility + SPAWN_BEYOND - nearer);
        return new DepthHunt(px + bx / l * d, py, pz + bz / l * d, new double[]{-bx / l, 0, -bz / l});
    }

    /**
     * One step of {@code dt} seconds after the player whose middle is at {@code (px, py, pz)}, moving at
     * {@code (vx, vy, vz)} blocks a second. With a {@code hold} point (the player is at a shelter and the grace lasts)
     * it lurks: it still turns to face them, maw on them, but drifts to that point and waits there instead of coming
     * on ({@link #holdPoint}).
     */
    public void step(double dt, ChasePace.Tuning tuning, double pace, double px, double py, double pz, double vx,
                     double vy, double vz, double[] hold) {
        time += dt;
        turn(px - x, py - y, pz - z, TURN * dt);
        double[] want;
        if (hold != null) {
            // To the hold point, surging if it is far, easing to a stop on it.
            double hx = hold[0] - x, hy = hold[1] - y, hz = hold[2] - z, d = Math.sqrt(hx * hx + hy * hy + hz * hz);
            double s = Math.min(ChasePace.speed(tuning, pace, d + ChasePace.wanted(tuning, pace), 0), d / 2);
            want = d < 1e-6 ? new double[3] : new double[]{hx / d * s, hy / d * s, hz / d * s};
        } else {
            double behind = behind(px, py, pz), fleeing = vx * f[0] + vy * f[1] + vz * f[2];
            // Never faster than it could still slow to the player's own pace within the distance left: a body this
            // vast cannot stop at once, and coming in from afar it would otherwise overrun its gap.
            double s = Math.min(ChasePace.speed(tuning, pace, behind, fleeing),
                    Math.max(0, fleeing) + Math.sqrt(2 * ACCEL * behind));
            want = new double[]{f[0] * s, f[1] * s, f[2] * s};
        }
        // Its motion changes by no more than ACCEL a second, whichever way.
        double dx = want[0] - v[0], dy = want[1] - v[1], dz = want[2] - v[2], dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double k = dl > ACCEL * dt ? ACCEL * dt / dl : 1;
        v[0] += dx * k;
        v[1] += dy * k;
        v[2] += dz * k;
        x += v[0] * dt;
        y += v[1] * dt;
        z += v[2] * dt;
    }

    /**
     * Where it holds off from a player breathing in a shelter: level with the throat's foot {@code (ux, uy, uz)} (the
     * way out of the shelter is down, then on), on the side it came from {@code (bx, bz)} (level, need not be unit),
     * {@link #LURK_BACK} beyond its wanted distance: so that dropping out of the shelter is not swimming into its maw.
     */
    public static double[] holdPoint(double ux, double uy, double uz, double bx, double bz, ChasePace.Tuning tuning,
                                     double pace) {
        double l = Math.max(1e-9, Math.hypot(bx, bz)), d = ChasePace.wanted(tuning, pace) + LURK_BACK + DepthChase.CATCH;
        return new double[]{ux + bx / l * d, uy, uz + bz / l * d};
    }

    /** Turns the heading toward {@code (dx, dy, dz)} by at most {@code most} radians. */
    private void turn(double dx, double dy, double dz, double most) {
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (l < 1e-6) {
            return;
        }
        dx /= l;
        dy /= l;
        dz /= l;
        double cos = Math.max(-1, Math.min(1, f[0] * dx + f[1] * dy + f[2] * dz)), angle = Math.acos(cos);
        if (angle < 1e-9) {
            return;
        }
        // The part of the wanted way square to the heading; straight behind, it turns level to its side.
        double qx = dx - f[0] * cos, qy = dy - f[1] * cos, qz = dz - f[2] * cos, ql = Math.sqrt(qx * qx + qy * qy + qz * qz);
        if (ql < 1e-6) {
            qx = -f[2];
            qy = 0;
            qz = f[0];
            ql = Math.max(1e-9, Math.hypot(qx, qz));
        }
        double a = Math.min(angle, most), c = Math.cos(a), s = Math.sin(a) / ql;
        f[0] = f[0] * c + qx * s;
        f[1] = f[1] * c + qy * s;
        f[2] = f[2] * c + qz * s;
        level(f);
    }

    /** Normalises a heading, its pitch kept within {@link #MAX_PITCH}. */
    private static void level(double[] f) {
        double l = Math.sqrt(f[0] * f[0] + f[1] * f[1] + f[2] * f[2]);
        f[0] /= l;
        f[1] /= l;
        f[2] /= l;
        if (Math.abs(f[1]) > MAX_PITCH) {
            double flat = Math.hypot(f[0], f[2]), keep = Math.sqrt(1 - MAX_PITCH * MAX_PITCH) / Math.max(1e-9, flat);
            f[0] = flat < 1e-9 ? keep : f[0] * keep;
            f[2] *= keep;
            f[1] = Math.signum(f[1]) * MAX_PITCH;
        }
    }

    /** Where its body lies now: its head's tip rising and falling a little as it comes. */
    public DepthChase.Pose pose() {
        return DepthChase.Pose.facing(x, y + 0.8 * Math.sin(2 * Math.PI * time / 11), z, f);
    }

    /**
     * How far the player at {@code (px, py, pz)} is from being caught (blocks): ahead of the head, from its blunt front
     * less {@link DepthChase#CATCH}; beside it, from its skin. Never below nothing.
     */
    public double behind(double px, double py, double pz) {
        double[] b = pose().body(px, py, pz);
        double front = front(Math.hypot(b[1], b[2]));
        double d = b[0] < front ? front - b[0] : DepthBody.outside(b[0], b[1], b[2]);
        return Math.max(0, d - DepthChase.CATCH);
    }

    /** Whether a point is within {@code margin} of its front or its skin: a shelter there is eaten. */
    public boolean touches(double px, double py, double pz, double margin) {
        double[] b = pose().body(px, py, pz);
        double front = front(Math.hypot(b[1], b[2]));
        if (b[0] < front) {
            return front - b[0] < margin;
        }
        return b[0] < DepthBody.LENGTH && DepthBody.outside(b[0], b[1], b[2]) < margin;
    }

    /**
     * Whether a player's middle at {@code (px, py, pz)} is at the shelter whose pocket's middle is {@code (sx, sy, sz)}:
     * in its pocket or its throat, or just under it on the way in or out. It holds off from them there while the
     * grace lasts (the grace itself runs only while they breathe), so that the climb in and the drop out are not a
     * slow player's straight swim to it.
     */
    public static boolean underShelter(double px, double py, double pz, double sx, double sy, double sz) {
        return Math.hypot(px - sx, pz - sz) < 2.5 && py < sy + 1.5 && py > sy - 9;
    }

    /** How far back from the tip the head's blunt front lies at {@code r} from its axis. */
    private static double front(double r) {
        double a = Math.min(1, r / DepthBody.RADIUS);
        return DepthBody.HEAD * (1 - Math.sqrt(1 - a * a));
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public double[] heading() {
        return f.clone();
    }

    public double speed() {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }
}
