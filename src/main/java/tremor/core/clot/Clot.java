package tremor.core.clot;

import tremor.core.depth.DepthLook;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * A mock (the owner, 2026-12-22: «Делай макет»; his boss of 2026-11-15, a clot of blocks that parts them where an arrow
 * flies and hides a heart): the nine tremors of a burst node gather into one body over the rift it tore. Its body is nine
 * lobes, one a tremor, that come in one after another and go on stirring inside; its skin is the very blocks torn out of
 * the rift, each a body of its own: its place on the skin is a mark it is drawn to by a spring of its own weight, late and
 * a little past it, so nothing in it moves in step. Under the skin a lining of flesh, and in the hollow of it the heart
 * with its ring. It stands as a wave about to break, the ninth: broad along the rift, bent over toward whoever it faces,
 * its skin rolling up its front and over its crest. Plain Java; blocks and seconds, from the burst node's place: y 0 is
 * the top of the ground.
 */
public final class Clot {
    /** The scene asked for (mock: the integrated server's command leaves it, the client of the same game reads it). */
    public static volatile Scene scene;

    /** A burst at the node's block (x, y, z), its rift's length and yaw, at game time {@code burst}; ends at {@code end}. */
    public record Scene(int x, int y, int z, int length, double yaw, long seed, long burst, long end) {
    }

    public static final int LOBES = 9;
    /** When each tremor goes over the edge and its lobe heaves up (seconds after the burst): slowly at first, then in a rush. */
    private static final double[] JOIN = {4.6, 5.9, 6.8, 7.6, 8.2, 8.7, 9.15, 9.5, 9.8};
    /** Its middle before anything of it is up, and standing. */
    private static final double DEEP = -15, STAND = 6.2;
    /** Its shape over a ball: along the rift, toward whoever it faces, up. */
    private static final double BROAD = 1.22, THICK = 0.88, TALL = 1.17;
    /** It bends over from this far under its middle to so many blocks higher, by this much at most (radians); it looms at. */
    private static final double FOOT = 7, SPINE = 18, BEND = 1.35, LOOMS = 11.3;
    /** A block fallen this deep into the rift is out of sight: it waits there for its lobe. */
    private static final double PIT = -21;
    /** The rift's walls at the lip, from its middle line: what comes up keeps between them until it is over the lip. */
    private static final double LIP = 3.6;
    private static final double GRAVITY = 22;

    /** What a piece is: still in the ground, falling into the rift, down there, of the body, shaken off. */
    public static final byte GROUND = 0, FALLING = 1, DOWN = 2, BODY = 3, SHED = 4;

    /** The top of the ground at (x, z), or NaN over the open rift. */
    public interface Floor {
        double at(double x, double z);
    }

    /** How many pieces; the first {@link #skin} are the skin's, the rest the lining's. */
    public final int count, skin;
    public final double[] x, y, z;
    /** Its turning, a unit quaternion (w, x, y, z). */
    public final double[] qw, qx, qy, qz;
    public final float[] size;
    /** How much of the open light reaches it, 0..1: all of it outside, little under the skin and on the belly. */
    public final float[] open;
    public final byte[] state;
    private final double[] vx, vy, vz, wx, wy, wz, dx, dy, dz, tx, ty, tz, since, rest;
    private final float[] under, stiff, damp;
    private final byte[] lobe;

    /** Its middle, where its heart is. */
    public double cx, cy = DEEP, cz;
    /** The middle of its body before it is bent, the way it faces (radians, as Minecraft's yaw) and how far it is bent. */
    private double mx, my = DEEP, mz, face, wantFace, bend, bendV;
    private double cvy, sheds;
    /** Along its spine every {@link #SPINE} / 24 blocks from its foot: how far forward, how far up, its lean's sine and cosine. */
    private final double[][] spine = new double[25][4];
    /** Each lobe's middle from the body's, and its radius now. */
    private final double[] lx = new double[LOBES], ly = new double[LOBES], lz = new double[LOBES], lr = new double[LOBES];
    private final double[] rx = new double[LOBES], ry = new double[LOBES], rz = new double[LOBES], full = new double[LOBES];
    private final double ux, uz;
    private final int seed;
    private final SplittableRandom random;
    private double now = Double.NaN;
    /** When it was told to go (seconds), or infinity. */
    private double leaves = Double.POSITIVE_INFINITY;
    private final List<Gap> gaps = new ArrayList<>();

    /** An arrow's way through it: a point of its line, its way, when it is at that point and how fast it goes. */
    private static final class Gap {
        final int id;
        double ax, ay, az, dx, dy, dz, at, speed;

        Gap(int id) {
            this.id = id;
        }
    }

    /** A clot of {@code skin} torn blocks and {@code lining} lumps over a rift running along {@code yaw} (as Minecraft's). */
    public Clot(int skin, int lining, double yaw, long seed) {
        this.skin = skin;
        this.seed = (int) (seed ^ seed >>> 32);
        count = skin + lining;
        random = new SplittableRandom(seed);
        ux = -Math.sin(Math.toRadians(yaw));
        uz = Math.cos(Math.toRadians(yaw));
        face = wantFace = Math.toRadians(yaw + 90);
        x = new double[count];
        y = new double[count];
        z = new double[count];
        qw = new double[count];
        qx = new double[count];
        qy = new double[count];
        qz = new double[count];
        vx = new double[count];
        vy = new double[count];
        vz = new double[count];
        wx = new double[count];
        wy = new double[count];
        wz = new double[count];
        dx = new double[count];
        dy = new double[count];
        dz = new double[count];
        tx = new double[count];
        ty = new double[count];
        tz = new double[count];
        since = new double[count];
        rest = new double[count];
        size = new float[count];
        open = new float[count];
        under = new float[count];
        stiff = new float[count];
        damp = new float[count];
        state = new byte[count];
        lobe = new byte[count];
        for (int i = 0; i < LOBES; i++) {
            // Spread round it, none straight below; the first is the belly's, the last the crown's.
            double h = -0.55 + 1.45 * (i + 0.5) / LOBES, a = i * 2.39996 + random.nextDouble() * 0.7, r = Math.sqrt(1 - Math.min(1, h * h));
            rx[i] = r * Math.cos(a);
            ry[i] = h;
            rz[i] = r * Math.sin(a);
            full[i] = 4.1 + 1.5 * random.nextDouble();
        }
        for (int j = 0; j < count; j++) {
            boolean inner = j >= skin;
            int n = inner ? j - skin : j, of = inner ? lining : skin;
            // Evenly over the ball, each a little off its even place.
            double h = 1 - 2 * (n + 0.5) / of + (random.nextDouble() - 0.5) * 0.05, a = n * 2.39996323 + (random.nextDouble() - 0.5) * 0.12;
            h = Math.max(-1, Math.min(1, h));
            double r = Math.sqrt(1 - h * h);
            dx[j] = r * Math.cos(a);
            dy[j] = h;
            dz[j] = r * Math.sin(a);
            qw[j] = 1;
            size[j] = inner ? 1.05f + 0.45f * (float) random.nextDouble() : 1;
            under[j] = inner ? 1.7f + 0.6f * (float) random.nextDouble() : 1.25f * (float) Math.pow(random.nextDouble(), 1.4) - 0.2f;
            // The heavy ones slow and late, the light ones quick and springy.
            double weight = random.nextDouble();
            stiff[j] = (float) (12 - 6.5 * weight);
            damp[j] = (float) (0.42 + 0.35 * weight);
            tx[j] = (random.nextDouble() - 0.5) * 1.1;
            ty[j] = (random.nextDouble() - 0.5) * 1.1;
            tz[j] = (random.nextDouble() - 0.5) * 1.1;
            // Its lobe: the one it lies nearest to on the ball.
            double best = -9;
            for (int i = 0; i < LOBES; i++) {
                double d = dx[j] * rx[i] + dy[j] * ry[i] + dz[j] * rz[i] + 0.25 * random.nextDouble();
                if (d > best) {
                    best = d;
                    lobe[j] = (byte) i;
                }
            }
            open[j] = 1;
            if (inner) {
                state[j] = DOWN;
                down(j);
            }
        }
    }

    /** When tremor {@code i} goes over the edge (seconds after the burst). */
    public static double join(int i) {
        return JOIN[i];
    }

    /** The piece's place in the ground: the middle of the block it is (the skin's only). */
    public void ground(int j, double px, double py, double pz) {
        x[j] = px;
        y[j] = py;
        z[j] = pz;
        state[j] = GROUND;
    }

    /**
     * Its block is dug out: from now on it falls, from just where the block was. Where the ground bursts, at the node and
     * then along the line as it runs out both ways, the upper ones are thrown up first, the highest at the node.
     */
    public void dug(int j) {
        if (state[j] == GROUND) {
            state[j] = FALLING;
            since[j] = now;
            rest[j] = Double.NaN;
            double from = Math.hypot(x[j], z[j]), thrown = Math.max(0.3, 1 - from / 24) * Math.min(1, Math.max(0, 1 + y[j] / 5));
            if (now < 4 && random.nextDouble() < 0.75 * thrown + 0.1) {
                state[j] = SHED;
                vy[j] = (8 + 14 * random.nextDouble()) * Math.sqrt(thrown);
                double out = (0.3 + 1.6 * random.nextDouble()) / Math.max(2, from), side = 2.4 * (random.nextDouble() - 0.5);
                vx[j] = x[j] * out + side * uz;
                vz[j] = z[j] * out - side * ux;
            }
            double spin = 0.6 + 2.6 * random.nextDouble();
            wx[j] = (random.nextDouble() - 0.5) * spin;
            wy[j] = (random.nextDouble() - 0.5) * spin;
            wz[j] = (random.nextDouble() - 0.5) * spin;
        }
    }

    /** It goes: its blocks let go of each other and fall back into the rift. */
    public void leave() {
        if (leaves == Double.POSITIVE_INFINITY) {
            leaves = now;
        }
    }

    /** It turns, heavily, to face (px, pz). */
    public void faces(double px, double pz) {
        wantFace = Math.atan2(-(px - mx), pz - mz);
    }

    /** Whether it has gone, all of it out of sight. */
    public boolean gone() {
        return now > leaves + 6;
    }

    /** Puts a piece out of sight down in the rift, somewhere under the body. */
    private void down(int j) {
        double along = (random.nextDouble() - 0.5) * 7, across = (random.nextDouble() - 0.5) * 3;
        x[j] = along * ux + across * uz;
        z[j] = along * uz - across * ux;
        y[j] = PIT - 3 * random.nextDouble();
        vx[j] = vy[j] = vz[j] = 0;
        state[j] = DOWN;
        rest[j] = JOIN[lobe[j]] + 0.95 * Math.pow(random.nextDouble(), 0.8) + (j >= skin ? 0 : 0.12);
        double spin = 9;
        wx[j] = (random.nextDouble() - 0.5) * spin;
        wy[j] = (random.nextDouble() - 0.5) * spin;
        wz[j] = (random.nextDouble() - 0.5) * spin;
    }

    /**
     * An arrow {@code id} is coming: at (px, py, pz) now, moving (mx, my, mz) blocks a second. The blocks on its way draw
     * aside before it and close behind it. Told again as it flies, its line follows.
     */
    public void arrow(int id, double px, double py, double pz, double mx, double my, double mz) {
        double speed = Math.sqrt(mx * mx + my * my + mz * mz);
        if (speed < 4) {
            return;
        }
        double ox = cx - px, oy = cy - py, oz = cz - pz, s = (ox * mx + oy * my + oz * mz) / speed;
        double off = Math.sqrt(Math.max(0, ox * ox + oy * oy + oz * oz - s * s));
        Gap gap = null;
        for (Gap g : gaps) {
            gap = g.id == id ? g : gap;
        }
        if (gap == null) {
            if (off > 12 || s < 0 || s / speed > 1.5 || now < JOIN[4]) {
                return; // past it, going away, too far off yet, or it is not there to part
            }
            gap = new Gap(id);
            gaps.add(gap);
            bendV -= 0.9; // it starts back
        } else if (s < 0) {
            return; // through its middle: the way it opened stays
        }
        gap.dx = mx / speed;
        gap.dy = my / speed;
        gap.dz = mz / speed;
        // Its line's point nearest the middle, which its place goes on being counted from as the body sways.
        gap.ax = px + gap.dx * s - cx;
        gap.ay = py + gap.dy * s - cy;
        gap.az = pz + gap.dz * s - cz;
        gap.speed = speed;
        gap.at = now + s / speed;
    }

    /** How wide the gap is now {@code s} blocks along the arrow's way from the body's middle. */
    private double width(Gap g, double s) {
        double t = now - g.at - s / g.speed; // since the arrow was there
        if (s > 2.5) {
            // Past the heart it is let out through less, that shuts at once: the heart lies against the dark.
            double k = smooth((s - 2.5) / 2);
            return width(t, s, g.id, 0) * (1 - k) + 1.25 * smooth((t + 0.3) / 0.27) * (1 - smooth((t - 0.12) / 0.5)) * k;
        }
        return width(t, s, g.id, smooth((-s - 3) / 6));
    }

    /** The way in to the heart, {@code t} seconds after the arrow was there; wider toward the skin ({@code outer} 1). */
    private static double width(double t, double s, int id, double outer) {
        double opens = smooth((t + 0.34) / 0.3), shuts = smooth((t - 1.35 - 0.2 * DepthLook.noise3(s, id, 3, 61)) / 1.1);
        return (2.3 + 0.7 * outer) * opens * (1 - shuts);
    }

    /** Its heart's beat now, 0..1: a hard stroke and a soft one after it, quicker while something flies through. */
    public double beat() {
        double period = 1.15, t = now / period - Math.floor(now / period);
        return Math.max(Math.exp(-Math.pow((t - 0.12) / 0.07, 2)), 0.6 * Math.exp(-Math.pow((t - 0.36) / 0.09, 2)));
    }

    /** How much of it is up, 0..1. */
    public double up() {
        double sum = 0;
        for (int i = 0; i < LOBES; i++) {
            sum += smooth((now - JOIN[i]) / 1.2);
        }
        return sum / LOBES * (1 - smooth((now - leaves) / 3.5));
    }

    /** Moves everything on to {@code t} (seconds after the burst). */
    public void advance(double t, Floor floor) {
        if (Double.isNaN(now) || t < now) {
            now = t;
            return;
        }
        double dt = Math.min(0.25, t - now);
        int n = Math.max(1, (int) Math.ceil(dt / 0.02));
        double from = t - dt;
        for (int k = 1; k <= n; k++) {
            step(from + dt * k / n, dt / n, floor);
        }
        now = t;
    }

    private void step(double t, double dt, Floor floor) {
        now = t;
        // The body as a whole: a great weight on a slow spring, thrown up a little by every lobe that comes in.
        double share = up(), wantY = DEEP + (STAND - DEEP) * Math.pow(share, 0.5) + 0.4 * Math.sin(t * 0.83) * share;
        double was = my, wasX = mx, wasZ = mz;
        cvy = (cvy + 9.5 * dt * (wantY - my)) / (1 + 2.9 * dt + 9.5 * dt * dt);
        my += cvy * dt;
        mx = share * 1.1 * (2 * DepthLook.noise3(t * 0.21, seed, 1, 62) - 1);
        mz = share * 1.1 * (2 * DepthLook.noise3(t * 0.19, seed, 2, 62) - 1);
        double bx = 0.7 * (mx - wasX), by = 0.7 * (my - was), bz = 0.7 * (mz - wasZ);
        // It rears back while it grows; whole, it leans over whoever it faces, and sways there.
        double looms = smooth((t - LOOMS) / 0.7), wantBend = share * (-0.22 * (1 - looms) + looms * BEND * (0.8 + 0.2 * Math.sin(t * 0.62)));
        bendV = (bendV + 4.2 * dt * (wantBend - bend)) / (1 + 1.9 * dt + 4.2 * dt * dt);
        bend += bendV * dt;
        double off = Math.IEEEremainder(wantFace - face, 2 * Math.PI);
        face += Math.max(-0.5, Math.min(0.5, off)) * Math.min(1, 1.1 * dt);
        for (int i = 0; i < spine.length; i++) {
            double lean = bend * smooth(i / 24.0 * 1.05), h = SPINE / 24;
            spine[i][2] = Math.sin(lean);
            spine[i][3] = Math.cos(lean);
            spine[i][0] = i == 0 ? 0 : spine[i - 1][0] + h * (spine[i - 1][2] + spine[i][2]) / 2;
            spine[i][1] = i == 0 ? 0 : spine[i - 1][1] + h * (spine[i - 1][3] + spine[i][3]) / 2;
        }
        double[] heart = new double[3];
        bent(0, 0.5, 0, heart);
        cx = heart[0];
        cy = heart[1];
        cz = heart[2];
        for (int i = 0; i < LOBES; i++) {
            double s = t - JOIN[i];
            // It swells in with a kick past its size, and comes from below to its place.
            double g = s <= 0 ? 0 : 1 - Math.exp(-3.2 * s) * (Math.cos(4.6 * s) + 0.6 * Math.sin(4.6 * s));
            double far = 3.9 + 0.9 * (2 * DepthLook.noise3(t * 0.33, i, 5, 63) - 1), turn = 0.5 * Math.sin(t * (0.21 + 0.03 * i) + i);
            double c = Math.cos(turn), sn = Math.sin(turn), low = 4 * Math.exp(-2.2 * Math.max(0, s));
            lx[i] = far * (rx[i] * c - rz[i] * sn);
            ly[i] = far * ry[i] - low;
            lz[i] = far * (rx[i] * sn + rz[i] * c);
            lr[i] = full[i] * Math.cbrt(Math.max(0, g)) * (1 + 0.06 * Math.sin(t * 1.9 + i * 1.7));
        }
        gaps.removeIf(g -> t > g.at + 5);
        shed(t, dt, share);
        // The skin creeps: it rolls up its front and over the crest, a breaking wave's way, and slower turnings about axes
        // that wander, each quicker in some belts than in others, keep that from being a wheel's.
        double[][] axis = new double[4][];
        axis[3] = new double[]{Math.cos(face), 0, Math.sin(face)};
        for (int k = 0; k < 3; k++) {
            double a = 2.1 * k + 0.11 * t, h = Math.sin(0.07 * t + 2 * k), r = Math.sqrt(1 - h * h);
            axis[k] = new double[]{r * Math.cos(a), h, r * Math.sin(a)};
        }
        double drag = 1 / (1 + 0.35 * dt);
        for (int j = 0; j < count; j++) {
            switch (state[j]) {
                case FALLING, SHED -> fall(j, t, dt, floor);
                case DOWN -> {
                    if (t >= rest[j] && t < leaves) {
                        state[j] = BODY;
                        since[j] = t;
                        open[j] = 0.3f;
                    }
                }
                case BODY -> body(j, t, dt, axis, bx, by, bz);
                default -> {
                    continue;
                }
            }
            if (state[j] != DOWN) {
                wx[j] *= drag;
                wy[j] *= drag;
                wz[j] *= drag;
                turn(j, dt);
            }
        }
    }

    /** A block loosened now and then, more of them while the body heaves; all of them once it goes. */
    private void shed(double t, double dt, double share) {
        if (t >= leaves) {
            for (int j = 0; j < count; j++) {
                if (state[j] == BODY && t - leaves > 1.6 * unit(j, 71)) {
                    state[j] = FALLING;
                    since[j] = t;
                }
            }
            return;
        }
        sheds += dt * share * (0.8 + 1.6 * Math.min(6, Math.abs(cvy)));
        while (sheds >= 1) {
            sheds -= 1;
            int j = random.nextInt(skin);
            if (state[j] == BODY && t - since[j] > 2 && y[j] > 1 && random.nextDouble() < 0.35 + 0.65 * dy[j]) {
                state[j] = SHED;
                since[j] = t;
                rest[j] = Double.NaN;
                vx[j] += dx[j] * 1.5 - 2.5 * Math.sin(face) * Math.max(0, bend);
                vz[j] += dz[j] * 1.5 + 2.5 * Math.cos(face) * Math.max(0, bend);
            }
        }
    }

    private void fall(int j, double t, double dt, Floor floor) {
        if (!Double.isNaN(rest[j]) && state[j] == SHED) {
            // On the ground a while, and then the ground takes it.
            double s = t - rest[j];
            if (s > 0.9) {
                y[j] -= 1.1 * smooth((s - 0.9) / 0.8) * dt;
            }
            wx[j] = wy[j] = wz[j] = 0;
            double top = floor.at(x[j], z[j]);
            if (y[j] < (Double.isNaN(top) ? 0 : top) - 1.1) {
                down(j);
                rest[j] = t + 1 + 2 * random.nextDouble();
            }
            return;
        }
        double before = y[j];
        vy[j] -= GRAVITY * dt;
        x[j] += vx[j] * dt;
        y[j] += vy[j] * dt;
        z[j] += vz[j] * dt;
        open[j] += (float) ((1 - open[j]) * Math.min(1, 3 * dt));
        if (state[j] == SHED && y[j] < 1.6) {
            double top = floor.at(x[j], z[j]);
            if (!Double.isNaN(top) && y[j] < top + 0.5 && before >= top + 0.499) {
                y[j] = top + 0.5;
                if (vy[j] < -5) {
                    vy[j] *= -0.26;
                    vx[j] *= 0.6;
                    vz[j] *= 0.6;
                } else {
                    vx[j] = vy[j] = vz[j] = 0;
                    rest[j] = t;
                }
            }
        }
        if (y[j] < PIT) {
            down(j);
            if (t > rest[j]) {
                rest[j] = t + 0.5 + 2 * random.nextDouble();
            }
        }
    }

    private void body(int j, double t, double dt, double[][] axis, double bx, double by, double bz) {
        double nx = dx[j], ny = dy[j], nz = dz[j], ox = 0, oy = 0, oz = 0;
        for (int k = 0; k < 3; k++) {
            double[] a = axis[k];
            double w = 0.075 * Math.sin(2.6 * (nx * a[0] + ny * a[1] + nz * a[2]) + k * 2 + 0.13 * t);
            ox += w * a[0];
            oy += w * a[1];
            oz += w * a[2];
        }
        double roll = -0.13 * (0.75 + 0.5 * DepthLook.noise3(t * 0.4, j & 7, 1, 67));
        ox += roll * axis[3][0];
        oz += roll * axis[3][2];
        nx += (oy * dz[j] - oz * dy[j]) * dt;
        ny += (oz * dx[j] - ox * dz[j]) * dt;
        nz += (ox * dy[j] - oy * dx[j]) * dt;
        double l = 1 / Math.sqrt(nx * nx + ny * ny + nz * nz);
        dx[j] = nx *= l;
        dy[j] = ny *= l;
        dz[j] = nz *= l;

        // How far out the skin is that way: the lobes' far sides melted together, a slow swell and a breath over it.
        double r = 2.6, crease = 0;
        for (int i = 0; i < LOBES; i++) {
            if (lr[i] > 0.05) {
                double d = lx[i] * nx + ly[i] * ny + lz[i] * nz;
                double q = lr[i] * lr[i] - (lx[i] * lx[i] + ly[i] * ly[i] + lz[i] * lz[i] - d * d);
                double e = q > 0 ? d + Math.sqrt(q) : d - 2 * Math.sqrt(-q);
                double m = Math.max(0, 1.2 - Math.abs(e - r)) / 1.2;
                r = Math.max(r, e) + m * m * 0.3;
                crease = Math.max(crease * (e > r - 1.2 ? 1 : 0.6), m);
            }
        }
        r *= 1 + 0.035 * Math.sin(t * 1.75 - 1.3 * ny) + 0.012 * beat();
        r += 0.9 * (DepthLook.noise3(nx * 2.1 + 9, ny * 2.1 + t * 0.3, nz * 2.1, 64) - 0.5) - under[j];
        double[] h = HOME;
        double fx = -Math.sin(face), fz = Math.cos(face), forth = nx * fx + nz * fz, wide = nx * fz - nz * fx;
        // Its foot spreads over the lips of the rift.
        double foot = 1 + 0.5 * smooth((-ny - 0.12) / 0.6);
        double cosine = bent(forth * r * THICK * foot, ny * r * TALL, wide * r * BROAD * (0.4 + 0.6 * foot), h);
        double hx = h[0], hy = h[1], hz = h[2];
        // Out of the skin there, bent with it.
        double sine = h[3], outF = forth / THICK, outU = ny / TALL, outW = wide / BROAD;
        double nf = outF * cosine + outU * sine, nu = outU * cosine - outF * sine, nl = 1 / Math.sqrt(nf * nf + nu * nu + outW * outW);
        nf *= nl;
        nu *= nl;
        outW *= nl;
        nx = nf * fx + outW * fz;
        ny = nu;
        nz = nf * fz - outW * fx;

        // Aside from an arrow's way: whatever lies within the gap's width of its line is let round it, nothing crossing.
        double flinch = 0;
        double lean = 0, lxn = 0, lyn = 0, lzn = 0;
        for (Gap g : gaps) {
            double ax = hx - cx - g.ax, ay = hy - cy - g.ay, az = hz - cz - g.az;
            double s = ax * g.dx + ay * g.dy + az * g.dz, w = width(g, s);
            if (w > 0.01) {
                ax -= s * g.dx;
                ay -= s * g.dy;
                az -= s * g.dz;
                double off = Math.sqrt(ax * ax + ay * ay + az * az), k = Math.sqrt(off * off + w * w) / Math.max(0.05, off) - 1;
                hx += ax * k;
                hy += ay * k;
                hz += az * k;
                double near = w / (w + off);
                flinch = Math.max(flinch, near);
                lean = near;
                lxn += ax / Math.max(0.05, off) * near;
                lyn += ay / Math.max(0.05, off) * near;
                lzn += az / Math.max(0.05, off) * near;
            }
        }
        // Coming up it keeps between the rift's walls until it is over the lip.
        if (y[j] < 1 && hy > y[j]) {
            double across = hx * uz - hz * ux, held = Math.max(-LIP, Math.min(LIP, across)), free = smooth(y[j]);
            double off = (held - across) * (1 - free);
            hx += off * uz;
            hz -= off * ux;
        }

        double age = t - since[j], w = stiff[j] * (0.22 + 0.78 * smooth(age / 1.7)) + 13 * flinch;
        double a = w * w * dt, c = 1 / (1 + 2 * damp[j] * w * dt + a * dt);
        double ovx = vx[j], ovy = vy[j], ovz = vz[j];
        vx[j] = (vx[j] + a * (hx - x[j])) * c;
        vy[j] = (vy[j] + a * (hy - y[j])) * c;
        vz[j] = (vz[j] + a * (hz - z[j])) * c;
        double v = Math.sqrt(vx[j] * vx[j] + vy[j] * vy[j] + vz[j] * vz[j]);
        if (v > 34) {
            vx[j] *= 34 / v;
            vy[j] *= 34 / v;
            vz[j] *= 34 / v;
        }
        double carried = smooth(age / 1.2);
        x[j] += vx[j] * dt + bx * carried;
        y[j] += vy[j] * dt + by * carried;
        z[j] += vz[j] * dt + bz * carried;

        // It rolls as it is thrown about, and settles with one of its faces out along the skin, a little askew.
        double jx = vx[j] - ovx, jy = vy[j] - ovy, jz = vz[j] - ovz;
        wx[j] += 0.35 * (ny * jz - nz * jy);
        wy[j] += 0.35 * (nz * jx - nx * jz);
        wz[j] += 0.35 * (nx * jy - ny * jx);
        double ex = nx + tx[j] + 0.9 * lxn, ey = ny + ty[j] + 0.9 * lyn, ez = nz + tz[j] + 0.9 * lzn;
        l = 1 / Math.sqrt(ex * ex + ey * ey + ez * ez);
        settle(j, ex * l, ey * l, ez * l, dt, (0.55 + 0.45 * lean) * w);

        // Under the skin and on the belly it is dark.
        double deep = Math.max(0, under[j] - 0.5), lit = (1 - 0.44 * smooth(deep / 1.3)) * (0.86 + 0.14 * ny) * (1 - 0.25 * crease);
        open[j] += (float) ((lit - open[j]) * Math.min(1, 2.5 * dt));
    }

    private static final double[] HOME = new double[4];

    /**
     * Into {@code out} the place of the point {@code f} toward whoever it faces, {@code u} up and {@code w} aside of its
     * middle once it is bent over, and the lean's sine there; returns its cosine.
     */
    private double bent(double f, double u, double w, double[] out) {
        double at = Math.max(0, Math.min(23.999, (u + FOOT) * 24 / SPINE)), k = at - (int) at;
        double[] a = spine[(int) at], b = spine[(int) at + 1];
        double sine = a[2] + (b[2] - a[2]) * k, cosine = a[3] + (b[3] - a[3]) * k;
        // Past either end of the spine straight on.
        double past = u + FOOT < 0 ? u + FOOT : Math.max(0, u + FOOT - SPINE);
        double forth = a[0] + (b[0] - a[0]) * k + past * sine + f * cosine, high = a[1] + (b[1] - a[1]) * k + past * cosine - f * sine;
        double fx = -Math.sin(face), fz = Math.cos(face);
        out[0] = mx + forth * fx + w * fz;
        out[1] = my - FOOT + high;
        out[2] = mz + forth * fz - w * fx;
        if (out.length > 3) {
            out[3] = sine;
        }
        return cosine;
    }

    /** Turns the piece's spin toward laying whichever of its faces is nearest it along the unit way (ex, ey, ez). */
    private void settle(int j, double ex, double ey, double ez, double dt, double w) {
        double a = qw[j], b = qx[j], c = qy[j], d = qz[j];
        double[] m = {1 - 2 * (c * c + d * d), 2 * (b * c + a * d), 2 * (b * d - a * c), 2 * (b * c - a * d),
                1 - 2 * (b * b + d * d), 2 * (c * d + a * b), 2 * (b * d + a * c), 2 * (c * d - a * b), 1 - 2 * (b * b + c * c)};
        double best = 0, fx = 0, fy = 0, fz = 0;
        for (int k = 0; k < 3; k++) {
            double dot = m[3 * k] * ex + m[3 * k + 1] * ey + m[3 * k + 2] * ez;
            if (Math.abs(dot) > Math.abs(best)) {
                best = dot;
                double s = Math.signum(dot);
                fx = s * m[3 * k];
                fy = s * m[3 * k + 1];
                fz = s * m[3 * k + 2];
            }
        }
        double k = w * w * dt, damped = 1 / (1 + 1.1 * w * dt + k * dt);
        wx[j] = (wx[j] + k * (fy * ez - fz * ey)) * damped;
        wy[j] = (wy[j] + k * (fz * ex - fx * ez)) * damped;
        wz[j] = (wz[j] + k * (fx * ey - fy * ex)) * damped;
    }

    private void turn(int j, double dt) {
        double hx = 0.5 * dt * wx[j], hy = 0.5 * dt * wy[j], hz = 0.5 * dt * wz[j];
        double a = qw[j], b = qx[j], c = qy[j], d = qz[j];
        double na = a - hx * b - hy * c - hz * d, nb = b + hx * a + hy * d - hz * c, nc = c + hy * a + hz * b - hx * d,
                nd = d + hz * a + hx * c - hy * b;
        double l = 1 / Math.sqrt(na * na + nb * nb + nc * nc + nd * nd);
        qw[j] = na * l;
        qx[j] = nb * l;
        qy[j] = nc * l;
        qz[j] = nd * l;
    }

    /** How fast a piece goes now (blocks a second). */
    double speed(int j) {
        return Math.sqrt(vx[j] * vx[j] + vy[j] * vy[j] + vz[j] * vz[j]);
    }

    static double unit(int n, int salt) {
        return DepthLook.unit(n, salt, 0, 65);
    }

    public static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }
}
