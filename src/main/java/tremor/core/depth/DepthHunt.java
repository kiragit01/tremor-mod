package tremor.core.depth;

import tremor.core.chase.ChasePace;

/**
 * The creature of the Depth hunting the player in person, after the first frame: it aims its maw at the player (never
 * along a fixed way), the harder the farther they are from its middle ({@link #AIM_FULL}), turning no faster than
 * {@link #TURN}, so it comes on evenly and relentlessly and never snaps round; its turning builds up and dies away with
 * the weight of its size ({@link #SPIN_UP}). It comes on at one pace the
 * whole way ({@link #pace}), slower than a sprint-swim and faster than a plain swim, and it never stops: where it gives
 * a breath at a shelter it slows early, while the player still swims there, so as to come to the shelter's mouth
 * ({@link #STOP}) only as a sprint-swimmer's breath there runs out ({@link #due}), never under {@link #LEAST} of its
 * pace; one who stays longer is reached and eaten.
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
     * hard (the proof: 4 of 10 reached the wall). Now a quarter of that (it was 6 degrees a second, each second): it
     * does not turn after a swimmer near its middle ({@link #AIM_FREE}), so it swings past nobody.
     */
    public static final double SPIN_UP = Math.toRadians(1.5);
    /**
     * It aims its maw at the player and holds them in its middle (the owner, 2026-12-18: «тварь должна ориентироваться
     * на игрока и держать его примерно в центре своей пасти ... чем сильно дальше игрок от центра пасти, тем сильнее
     * тварь старается вернуть это положение, и тогда простые там движения игрока вниз вверх не должны приводить к тому
     * что тварь за игроком легко так дергается ... плавно и мягко ... тогда будет норм даже если чел решит уплыть в
     * другую сторону от маршрута»; at each shelter it swung to line up along the route on and came at it across the way,
     * its flank breaking the pocket the player breathed in, and within its maw's reach it did not turn after them at
     * all): within AIM_FREE blocks of its axis they move it not at all, so bobbing and small dodges never jerk it; past
     * that it pulls toward them the harder the farther off they are, easing in to all of its pull at AIM_FULL blocks
     * (half its maw's rim), its turning and its shifting ({@link #SLIDE}) building up and dying away with its weight;
     * it turns toward the point as far off its axis AIM_AHEAD blocks before its head while they are nearer than that.
     * Pulled as the square of the distance off over its whole rim, a swimmer near it stayed 12 blocks off its middle on
     * average (on paper; in the game a pocket off to the side stayed 13 off through the breath); now 6.
     */
    public static final double AIM_FREE = 4, AIM_FULL = 12, AIM_AHEAD = 40;
    /**
     * As hard as it turns ({@link #AIM_FULL}) it also shifts its whole body sideways toward them, up to SLIDE blocks a
     * second, as a vast body moves over in the water («будто большая тварь реально сдвигается в воде»): turning alone,
     * at most {@link #TURN}, it was slow to bring a near swimmer back to its middle.
     */
    public static final double SLIDE = 2;
    /**
     * Its pace on calm, normal and hard, a share of the sprint-swim: one pace the whole way (the owner, 2026-12-06: «я
     * думал чтоб тварь в целом просто всю дорогу за тобой гналась относительно с одной и той же скоростью, чтоб пока ты
     * стоял в воздушном кармане ты видел как она тебя догоняет уже»; it kept a breath behind, slowing while the player
     * breathed and holding off at the shelters, gliding there): 2.9, 2.94 and 2.98 blocks a second. A flawless
     * sprint-swimmer outswims it on every difficulty; one who swims without the sprint (half the pace) does not (the
     * owner: «если медленный пловец это который плывет без ускорения то он и не должен выживать»): on calm, its legs
     * short and its shelters many, less than this let a few of them through (on paper 3 of 200 at 0.7).
     */
    public static final double CALM_PACE = 0.74, NORMAL_PACE = 0.75, HARD_PACE = 0.76;
    /**
     * Where it gives a breath it comes to this short of the shelter (blocks from the pocket and its throat), its mouth,
     * only as the breath runs out, so the longer one breathes there, the nearer it is when they leave.
     */
    public static final double STOP = 2.5;
    /**
     * The least it slows to where it gives a breath, a share of its pace: it never stops nor waits, it always swims on,
     * and one breathing in a pocket sees it coming along its teeth (the owner, 2026-12-06: «никаких блять остановок,
     * она должна всегда плыть и ты должен это ощущать, тварь может замедляться преждевременно НО ПЛЫТЬ ВСЕГДА»; it
     * came to rest at the shelter's mouth while the grace lasted).
     */
    public static final double LEAST = 0.4;
    /** How fast it may ease off (blocks a second, each second): over seconds, as a body this vast would. */
    public static final double EASE = 0.4;
    /**
     * The share of the difficulty's grace ({@link ChasePace.Tuning#grace}) it gives a sprint-swimmer to breathe at each
     * shelter ({@link #breath}) (the owner, 2026-11-29: «надо чуть меньше времени давать там сидеть»; it was the whole
     * grace, 8, 6 and 4 seconds on easy, normal and hard), never under LEAST_GRACE seconds: the game fills the air back
     * in 3.75, and with less on hard a flawless player was caught (the proof: 9 of 10 reached the wall). So now 6, 4.5
     * and 4.
     */
    public static final double GRACE = 0.75, LEAST_GRACE = 4;
    /** How fast its speed may change (blocks a second, each second): nothing in it starts or stops at once. */
    public static final double ACCEL = 2.5;
    /**
     * It is never let fall farther behind than a breath's sprint-swim ({@link #breath} seconds of it: 23.5, 17.6 and
     * 15.7 blocks from being caught on calm, normal and hard): beyond that it closes in faster, up to CATCH_UP of the
     * sprint-swim LEASH_RAMP blocks past it, and keeps its own pace within it (the owner, 2026-12-18: «я всё ещё могу
     * плыть спокойно не переживая что она меня догонит и иногда стою смотрю на неё. либо ей всё таки дать лимит
     * дальности дистанции типа который бы учитывал вот несколько секунд на воздушный карман но как расстояние до
     * игрока»; a flawless swimmer had it some 50 blocks behind on the way, at the edge of sight, and 22 at its nearest).
     */
    public static final double CATCH_UP = 1.25, LEASH_RAMP = 10;
    /** It sets off this far beyond the visibility from the player: never seen arriving. */
    public static final double SPAWN_BEYOND = 15;
    /** Its heading never pitches steeper than this (the sine): its pose needs an up. */
    private static final double MAX_PITCH = 0.85;

    private double x, y, z, time;
    /** The speed it last wanted (blocks a second): it eases off from it no faster than {@link #EASE}. */
    private double wanted;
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
     * One step of {@code dt} seconds after the player whose middle is at {@code (px, py, pz)}, where the sprint-swim is
     * {@code pace} blocks a second. With an {@code ahead} ({@link #ahead}: the shelter the player makes for or is at,
     * and the seconds left before it may come to its mouth) it slows, never under {@link #LEAST} of its pace, so as to
     * come to that mouth no sooner.
     */
    public void step(double dt, ChasePace.Tuning tuning, double pace, double px, double py, double pz, double[] ahead) {
        time += dt;
        DepthChase.Pose now = pose();
        double[] b = now.body(px, py, pz);
        boolean giving = ahead != null && ahead[3] > 0;
        double[] up = now.up(), side = now.side();
        double a = Math.max(AIM_AHEAD, -b[0]), r = Math.hypot(b[1], b[2]), off = smooth((r - AIM_FREE) / (AIM_FULL - AIM_FREE));
        double[] aside = {up[0] * b[1] + side[0] * b[2], up[1] * b[1] + side[1] * b[2], up[2] * b[1] + side[2] * b[2]};
        turn(f[0] * a + aside[0], f[1] * a + aside[1], f[2] * a + aside[2], dt, off);
        double full = pace(tuning) * pace, s = full;
        // Fallen farther behind than a breath's sprint-swim, it closes in faster, up to CATCH_UP of the sprint-swim.
        double over = DepthChase.toCatch(b) - breath(tuning) * pace;
        if (over > 0) {
            s = full + (CATCH_UP * pace - full) * smooth(over / LEASH_RAMP);
        }
        if (giving) {
            // It never stops: it slows early, while they still swim to the shelter, to come to its mouth only as the
            // breath there runs out (a speed it then keeps, slowing no more), and swims on all the while.
            s = Math.max(LEAST * full, Math.min(s, Math.max(0, toShelter(ahead[0], ahead[1], ahead[2]) - STOP) / ahead[3]));
        }
        s = Math.max(s, wanted - EASE * dt);
        wanted = s;
        double slide = SLIDE * off / Math.max(1e-9, r);
        double[] want = {f[0] * s + aside[0] * slide, f[1] * s + aside[1] * slide, f[2] * s + aside[2] * slide};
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
     * What {@link #step} takes for the shelter the player makes for or is at: the middle of its pocket
     * {@code (sx, sy, sz)} and the seconds {@code left} before it may come to its mouth (from {@link #due}; none left:
     * it comes on regardless).
     */
    public static double[] ahead(double sx, double sy, double sz, double left) {
        return new double[]{sx, sy, sz, left};
    }

    /**
     * Seconds from now before it may come to the mouth of the shelter whose pocket's middle is {@code (sx, sy, sz)}, for
     * a player at {@code (px, py, pz)} who now makes for it: a sprint-swim there (by its throat's foot seven blocks
     * under it, unless they are at it already) and a {@link #breath}. Fixed when they set out for it: a slower swimmer
     * has the less breath, and one who stays past it is reached.
     */
    public static double due(ChasePace.Tuning tuning, double px, double py, double pz, double sx, double sy, double sz) {
        double way = underShelter(px, py, pz, sx, sy, sz) ? Math.sqrt((px - sx) * (px - sx) + (py - sy) * (py - sy) + (pz - sz) * (pz - sz))
                : Math.sqrt((px - sx) * (px - sx) + (py - sy + 7) * (py - sy + 7) + (pz - sz) * (pz - sz)) + 7;
        return way / DepthRoute.SWIM + breath(tuning);
    }

    /** Seconds of breath it gives a sprint-swimmer at each shelter ({@link #GRACE}): 6, 4.5 and 4. */
    public static double breath(ChasePace.Tuning tuning) {
        return Math.min(tuning.grace(), Math.max(LEAST_GRACE, tuning.grace() * GRACE));
    }

    /** Its pace on the difficulty of {@code tuning}, a share of the sprint-swim ({@link #CALM_PACE}). */
    public static double pace(ChasePace.Tuning tuning) {
        return tuning == ChasePace.HARD ? HARD_PACE : tuning == ChasePace.NORMAL ? NORMAL_PACE : CALM_PACE;
    }

    /**
     * How far its front is from the shelter whose pocket's middle is {@code (sx, sy, sz)}: the nearest of the pocket, its
     * throat and the throat's foot seven blocks under it, along its axis; nothing once any lies beside its head.
     */
    public double toShelter(double sx, double sy, double sz) {
        DepthChase.Pose p = pose();
        double least = Double.MAX_VALUE;
        for (int k = 0; k <= 2; k++) {
            double[] b = p.body(sx, sy - 3.5 * k, sz);
            double front = DepthChase.front(Math.hypot(b[1], b[2]));
            least = Math.min(least, Math.max(0, front - b[0]));
        }
        return least;
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /**
     * Swings the heading toward {@code (dx, dy, dz)} over {@code dt} seconds: its turning eases up by {@link #SPIN_UP}
     * to at most {@link #TURN} ({@code keen} of it) and eases off in time to come to rest facing that way.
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
     * How far the player at {@code (px, py, pz)} is from being caught (blocks; {@link DepthChase#toCatch}): within its
     * maw, from a little past its teeth; before its brow, from the brow; beside it, from its skin. Never below nothing.
     */
    public double behind(double px, double py, double pz) {
        return Math.max(0, DepthChase.toCatch(pose().body(px, py, pz)));
    }

    /** Whether a point is within {@code margin} of its front or its skin: a shelter there is eaten. */
    public boolean touches(double px, double py, double pz, double margin) {
        double[] b = pose().body(px, py, pz);
        double front = DepthChase.front(Math.hypot(b[1], b[2]));
        if (b[0] < front) {
            return front - b[0] < margin;
        }
        return b[0] < DepthBody.LENGTH && DepthBody.outside(b[0], b[1], b[2]) < margin;
    }

    /**
     * Whether a player's middle at {@code (px, py, pz)} is at the shelter whose pocket's middle is {@code (sx, sy, sz)}:
     * in its pocket or its throat, or just under it on the way in or out.
     */
    public static boolean underShelter(double px, double py, double pz, double sx, double sy, double sz) {
        return Math.hypot(px - sx, pz - sz) < 2.5 && py < sy + 1.5 && py > sy - 9;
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
