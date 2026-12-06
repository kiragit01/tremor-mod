package tremor.core.depth;

import tremor.core.chase.ChasePace;

/**
 * The creature of the Depth hunting the player in person, after the first frame: its head steers toward the player
 * (never along a fixed way), turning no faster than {@link #TURN}, so it comes on evenly and relentlessly and never
 * snaps round; its turning builds up and dies away with the weight of its size ({@link #SPIN_UP}), and once the player
 * is inside its maw's reach it does not turn after them at all ({@link #MAW_REACH}); its speed comes
 * from {@link ChasePace} with the sprint-swim's pace, so it stays a breath behind whoever it hunts, the fastest and the
 * slowest alike. While the player breathes in a shelter it holds off a little beyond its wanted distance, beside the way
 * out, lying along the way on with the shelter before its maw, never still there ({@link #SWAY}; the caller says when,
 * by {@link #lurks}); then it comes regardless.
 * <p>
 * Kept by the server and stepped every tick; the client is sent where its head is and which way it faces.
 */
public final class DepthHunt {
    /**
     * The most its heading turns in a second: its front is hundreds of blocks across, so even this sweeps it far (the
     * owner, 2026-12-06: «ну типа ГРОМАДИНА а крутиться как будто юркая такая, а должно быть ощущение что это ты в
     * сложной ситуации а не она под тебя подстраивается так легко»; it was 9 degrees).
     */
    public static final double TURN = Math.toRadians(3);
    /**
     * How fast its turning may build up or die away (radians a second, each second): it swings round with the weight of
     * its size, slow to start and slow to stop, so a step of the player aside is not followed at once (the owner,
     * 2026-11-29: «чуть правее левее и огромная тварь будто под меня ровняется моментально»; it turned at its whole
     * rate at once). Not much less: at half this it swung past the player and its flank caught flawless swimmers on
     * hard (the proof: 4 of 10 reached the wall). Now a quarter of that (it was 6 degrees a second, each second): it no
     * longer turns after a swimmer inside its maw's reach, and holding off it lies before the shelter along its own
     * heading, so it swings past nobody (on paper every flawless swimmer still reaches the wall on every difficulty).
     */
    public static final double SPIN_UP = Math.toRadians(1.5);
    /**
     * Within this far of its axis (blocks), and nearer its front than its maw opens at ({@link DepthChase#MAW_NEAR}),
     * the swimmer is inside its maw's reach (the rim of its maw, twice the first one's 12): there it keeps on straight,
     * never tilting its axis after their dodges up, down, left or right, at most drifting a little up or down
     * ({@link #DRIFT}) (the owner, 2026-12-06: «та если игрок попадает в область рта то она может просто дальше плыть
     * прямо, или чуть просто вверх вниз двигаться без конкретного скоса по оси. ну опять же, это должно ощущаться как
     * то что громадная тварь хочет тебя съесть»). Its turning comes back over {@link #REACH_EDGE} blocks past either.
     */
    public static final double MAW_REACH = 24, REACH_EDGE = 8;
    /**
     * Inside its maw's reach it drifts along its own up toward the swimmer at most this fast (blocks a second), easing
     * over DRIFT_TIME seconds: up or down a little, its axis as it was.
     */
    public static final double DRIFT = 0.8, DRIFT_TIME = 3;
    /**
     * Holding off, it is never still (the owner, 2026-11-29: «тварь в глубине не должна просто стоять на месте пока чел
     * в воздушном кармане»; it stopped dead on its hold point): it glides across the player's view this far either way
     * (blocks) over SWAY_PERIOD seconds, drifting back as far as twice SWING at the middle of every other pass, and
     * heaves up and down RISE over RISE_PERIOD, going along with that motion rather than easing in on a point (the
     * owner, 2026-12-06: «до сих пор ощущается как тварь иногда просто стоит и смотрит на тебя»: easing in on its
     * swaying point it went under a block a second for up to five seconds at every shelter, turning to face the
     * player). So it never goes much under a block a second there but where it turns about, as it only ever slides,
     * drifts and heaves.
     */
    public static final double SWAY = 8, SWAY_PERIOD = 18, SWING = 3, RISE = 3, RISE_PERIOD = 13;
    /**
     * The share of the difficulty's grace ({@link ChasePace.Tuning#grace}) it holds off a player breathing in a shelter
     * for (the owner, 2026-11-29: «надо чуть меньше времени давать там сидеть»; it was the whole grace, 8, 6 and 4
     * seconds on easy, normal and hard), never under LEAST_GRACE seconds: the game fills the air back in 3.75, and with
     * less on hard a flawless player was caught (the proof: 9 of 10 reached the wall). So now 6, 4.5 and 4.
     */
    public static final double GRACE = 0.75, LEAST_GRACE = 4;
    /** How fast its speed may change (blocks a second, each second): nothing in it starts or stops at once. */
    public static final double ACCEL = 2.5;
    /** How much farther than its wanted distance it holds off while the player breathes in a shelter (blocks). */
    public static final double LURK_BACK = 2;
    /** It sets off this far beyond the visibility from the player: never seen arriving. */
    public static final double SPAWN_BEYOND = 15;
    /** Its heading never pitches steeper than this (the sine): its pose needs an up. */
    private static final double MAX_PITCH = 0.85;

    private double x, y, z, time;
    /** Its heading, its motion (blocks a second) and its turning (about this axis, as long as its radians a second). */
    private final double[] f, v = new double[3], spin = new double[3];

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
     * it lurks instead of coming on: it turns, heavily as ever, to lie along the way on, and holds off on the shelter's
     * far side of it, level with that point, as far off as it is, but always straight back along its own heading, so
     * the shelter lies before its maw while it turns (its front is hundreds of blocks across: facing past the shelter,
     * its brow lay against the pocket and took the one breathing there), gliding across their view, drifting back and
     * heaving up and down about that place, never settling ({@link #holdPoint}, {@link #SWAY}).
     */
    public void step(double dt, ChasePace.Tuning tuning, double pace, double px, double py, double pz, double vx,
                     double vy, double vz, double[] hold) {
        time += dt;
        DepthChase.Pose now = pose();
        double[] b = now.body(px, py, pz);
        double keen = keen(b);
        if (hold != null) {
            turn(hold[3], 0, hold[4], dt, 1); // along the way on, level: not after the player
        } else {
            turn(px - x, py - y, pz - z, dt, keen);
        }
        double[] want;
        if (hold != null) {
            // To where it holds off (the shelter straight ahead along its heading at the hold point's distance), surging
            // if it is far, and along with that place's own drift: across its heading and back, back a little and in,
            // up and down, so it goes on and never settles on it.
            double off = hold[5], fl = Math.max(1e-9, Math.hypot(f[0], f[2])), fx = f[0] / fl, fz = f[2] / fl;
            double sx = hold[0] + hold[3] * off, sz = hold[2] + hold[4] * off, w = 2 * Math.PI / SWAY_PERIOD;
            double wr = 2 * Math.PI / RISE_PERIOD, side = SWAY * Math.sin(w * time), back = off + SWING * (1 - Math.cos(w * time));
            double hx = sx - fx * back - fz * side - x, hy = hold[1] + RISE * Math.sin(wr * time) - y,
                    hz = sz - fz * back + fx * side - z;
            double d = Math.sqrt(hx * hx + hy * hy + hz * hz);
            double s = d < 1e-6 ? 0 : Math.min(ChasePace.speed(tuning, pace, d + ChasePace.wanted(tuning, pace), 0), d / 2) / d;
            double across = SWAY * w * Math.cos(w * time), away = SWING * w * Math.sin(w * time);
            want = new double[]{hx * s - fz * across - fx * away, hy * s + RISE * wr * Math.cos(wr * time),
                    hz * s + fx * across - fz * away};
        } else {
            double behind = behind(px, py, pz), fleeing = vx * f[0] + vy * f[1] + vz * f[2];
            // Never faster than it could still slow to the player's own pace within the distance left: a body this
            // vast cannot stop at once, and coming in from afar it would otherwise overrun its gap.
            double s = Math.min(ChasePace.speed(tuning, pace, behind, fleeing),
                    Math.max(0, fleeing) + Math.sqrt(2 * ACCEL * behind));
            // Inside its maw's reach, where it does not turn after them, it drifts a little up or down toward them along
            // its own up instead, its axis as it was.
            double drift = Math.max(-DRIFT, Math.min(DRIFT, b[1] / DRIFT_TIME)) * (1 - keen);
            double[] up = now.up();
            want = new double[]{f[0] * s + up[0] * drift, f[1] * s + up[1] * drift, f[2] * s + up[2] * drift};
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
     * Then the way from there to the shelter (level, unit) and that distance, which it holds off by along its heading.
     */
    public static double[] holdPoint(double ux, double uy, double uz, double bx, double bz, ChasePace.Tuning tuning,
                                     double pace) {
        double l = Math.max(1e-9, Math.hypot(bx, bz)), d = ChasePace.wanted(tuning, pace) + LURK_BACK + DepthChase.CATCH;
        return new double[]{ux + bx / l * d, uy, uz + bz / l * d, -bx / l, -bz / l, d};
    }

    /** Whether it still holds off a player who has breathed {@code sheltered} seconds in a shelter ({@link #GRACE}). */
    public static boolean lurks(ChasePace.Tuning tuning, double sheltered) {
        return sheltered < Math.min(tuning.grace(), Math.max(LEAST_GRACE, tuning.grace() * GRACE));
    }

    /**
     * How freely it turns after a swimmer at {@code b} in its body's axes: 0 inside its maw's reach ({@link #MAW_REACH}),
     * 1 beyond it by {@link #REACH_EDGE}, or farther ahead than its maw opens at by as much, or beside its head.
     */
    static double keen(double[] b) {
        double r = Math.hypot(b[1], b[2]), ahead = front(r) - b[0];
        if (ahead < 0) {
            return 1;
        }
        return Math.max(smooth((r - MAW_REACH) / REACH_EDGE), smooth((ahead - DepthChase.MAW_NEAR) / REACH_EDGE));
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /**
     * Swings the heading toward {@code (dx, dy, dz)} over {@code dt} seconds: its turning eases up by {@link #SPIN_UP}
     * to at most {@link #TURN} ({@code keen} of it: none inside its maw's reach) and eases off in time to come to rest
     * facing that way.
     */
    private void turn(double dx, double dy, double dz, double dt, double keen) {
        double[] want = new double[3];
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (l > 1e-6) {
            dx /= l;
            dy /= l;
            dz /= l;
            double angle = Math.acos(Math.max(-1, Math.min(1, f[0] * dx + f[1] * dy + f[2] * dz)));
            // About the axis square to the heading and the wanted way; straight behind, level to its side.
            double ax = f[1] * dz - f[2] * dy, ay = f[2] * dx - f[0] * dz, az = f[0] * dy - f[1] * dx;
            double al = Math.sqrt(ax * ax + ay * ay + az * az);
            if (al < 1e-6 && angle > 1) {
                ax = 0;
                ay = 1;
                az = 0;
                al = 1;
            }
            if (al >= 1e-6) {
                double rate = keen * Math.min(TURN, Math.sqrt(2 * SPIN_UP * angle)) / al;
                want = new double[]{ax * rate, ay * rate, az * rate};
            }
        }
        double ex = want[0] - spin[0], ey = want[1] - spin[1], ez = want[2] - spin[2];
        double el = Math.sqrt(ex * ex + ey * ey + ez * ez), k = el > SPIN_UP * dt ? SPIN_UP * dt / el : 1;
        spin[0] += ex * k;
        spin[1] += ey * k;
        spin[2] += ez * k;
        double rate = Math.sqrt(spin[0] * spin[0] + spin[1] * spin[1] + spin[2] * spin[2]);
        if (rate < 1e-12) {
            return;
        }
        // The heading turned by rate * dt about the turning's axis (Rodrigues).
        double ux = spin[0] / rate, uy = spin[1] / rate, uz = spin[2] / rate, c = Math.cos(rate * dt);
        double s = Math.sin(rate * dt), dot = ux * f[0] + uy * f[1] + uz * f[2];
        double cx = uy * f[2] - uz * f[1], cy = uz * f[0] - ux * f[2], cz = ux * f[1] - uy * f[0];
        f[0] = f[0] * c + cx * s + ux * dot * (1 - c);
        f[1] = f[1] * c + cy * s + uy * dot * (1 - c);
        f[2] = f[2] * c + cz * s + uz * dot * (1 - c);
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
