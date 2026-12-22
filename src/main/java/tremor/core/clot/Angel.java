package tremor.core.clot;

import tremor.core.depth.DepthLook;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/**
 * A mock (the owner, 2026-12-22: «чтоб у большой твари также были кольца будто как у архангела ... чтоб оно наверно не так
 * близко к земле было, не люблю когда текстуры наслаиваются ... более психоделическая форма или пульсирующая или рванная»):
 * the big creature as it is in its own place. It hangs in the air: a dense clot of blocks, layer in layer, each turning
 * its own way; a heart that burrows about in it, resting here and there and never where it was («пространство типа плотного
 * сгустка где сердце могло бы перемещаться, а то так оно чисто в центре куда и надо стрелять»); a torn shell round it, and
 * round that three wheels, one inside another, set with eyes that look at whoever is there. Every beat runs outward from
 * where the heart is through all of it as one wave. Each block is drawn to its place by a spring of its own and lies clear
 * of every other: nothing in it is laid over anything else. Plain Java; blocks and seconds, from its middle at rest.
 */
public final class Angel {
    /** The scene asked for (mock: the integrated server's command leaves it, the client of the same game reads it). */
    public static volatile Scene scene;

    /** It hangs over (x, y, z) from game time {@code from} on. */
    public record Scene(int x, int y, int z, long from, long seed) {
    }

    /** What a piece is of: the clot, the torn shell, a wheel, an eye of a wheel. */
    public static final byte CLOT = 0, SHELL = 1, WHEEL = 3, EYE = 6;
    /** The clot: a kernel of blocks side by side in one lattice, and round it so many layers, this far from its middle. */
    private static final double LATTICE = 1.06, FIRST = 3.2, LAYER = 1.1;
    public static final int LAYERS = 4;
    private static final double SHELL_AT = 11.6;
    private static final double[] WHEELS = {15.9, 20.1, 24.3};
    private static final double[] SPIN = {0.2, -0.2, 0.17, -0.15, 0.12, -0.24}, ROLL = {0.42, -0.31, 0.23};
    /** The heart and what flies round it reach this far (blocks); it keeps this far within the clot. */
    public static final double HEART = 2.3;
    private static final double ROAM = 4.5, STAY = 2.7;
    /** Its blocks lie this far apart, middle to middle: in courses round a shell, and along a wheel three abreast. */
    private static final double APART = 1.13, LINK = 1.16;
    private static final int[] EYES = {5, 6, 7};
    /** An eye's size, and how far along its wheel nothing else lies by it (blocks): it turns every way. */
    private static final double LOOK = 1.9, CLEAR = 2.4;
    /** The heart beats this often (seconds), and its wave runs out this fast (blocks a second). */
    public static final double BEAT = 2.1, WAVE = 17;
    /** Its blocks come up out of the deep under it, this far down, over this long. */
    private static final double DEEP = 58, COMES = 9;

    public final int count;
    public final double[] x, y, z, qw, qx, qy, qz;
    public final float[] size;
    /** As big as it is now: less right by the heart, which lies in a hollow of its own. */
    public final float[] shown;
    public final byte[] part;
    /** Whether it has come yet (it is drawn from then on). */
    public final boolean[] here;
    /** Its place in its part: on a shell the way out (x, y, z) in the shell's own axes; on a wheel its angle. */
    private final double[] ax, ay, az, far;
    /** Which of a wheel's three rows it is of: -1, 0, 1; of the clot, which layer (0 its kernel). */
    public final byte[] row;
    /** How near a torn edge it lies: 1 well inside, 0 on the edge. */
    private final float[] whole;
    private final double[] vx, vy, vz, wx, wy, wz, comes;
    private final float[] stiff;
    /** The own axes of each layer of the clot, of the shell and of each wheel: where its x, y and z point. */
    private final double[][] axes = new double[LAYERS + 2 + 3][9];
    private final double[] roll = new double[3];
    private final int seed;
    private double now = Double.NaN;
    /**
     * Hung on a band ({@link Visit}): how far it is drawn out, 0 to 1, its heart going to the lower end; and whether it
     * hangs at all: its wheels then lean no farther from the level than {@link #LEAN}, clear of the body as it slides
     * through them and of the ground.
     */
    public double drawn;
    public boolean hung;
    private static final double DOWN = 0.4, UP = 0.25, END = 8.4;
    private static final double[] LEAN = {0.32, 0.5, 0.58};
    public double cx, cy, cz;
    /** Where its heart is. */
    public double hx, hy, hz;
    /** Where its eyes look (blocks from its middle at rest), eased. */
    private double lx, ly, lz = -40, tox, toy, toz = -40;
    private final List<Gap> gaps = new ArrayList<>();

    private static final class Gap {
        final int id;
        double ax, ay, az, dx, dy, dz, at, speed;

        Gap(int id) {
            this.id = id;
        }
    }

    public Angel(long seed) {
        this.seed = (int) (seed ^ seed >>> 32) & 0xFFFF;
        SplittableRandom random = new SplittableRandom(seed);
        List<double[]> made = new ArrayList<>(); // {part, x, y, z, size, whole, row, how far out}
        for (int n = 0; n < 125; n++) {
            int i = n % 5 - 2, j = n / 5 % 5 - 2, k = n / 25 - 2, d2 = i * i + j * j + k * k;
            if (d2 <= 4) {
                double d = Math.max(1e-9, Math.sqrt(d2));
                made.add(new double[]{CLOT, i / d, j / d, k / d, 0.88, 1, 0, d2 == 0 ? 0 : d * LATTICE});
            }
        }
        for (int k = 1; k <= LAYERS; k++) {
            ball(made, random, CLOT, FIRST + (k - 1) * LAYER, k, 0.88, APART, k == LAYERS ? 0.46 : k == LAYERS - 1 ? 0.34 : 0);
        }
        ball(made, random, SHELL, SHELL_AT, 0, 0.95, 1.18, 0.5);
        for (int w = 0; w < 3; w++) {
            int n = (int) (2 * Math.PI * WHEELS[w] / LINK);
            for (int i = 0; i < EYES[w]; i++) {
                made.add(new double[]{EYE + w, 2 * Math.PI * i / EYES[w], 0, 0, LOOK, 1, 0, WHEELS[w]});
            }
            for (int i = 0; i < n; i++) {
                double a = 2 * Math.PI * i / n, near = Math.IEEEremainder(a, 2 * Math.PI / EYES[w]) * WHEELS[w];
                for (int row = -1; row <= 1; row++) {
                    // Room for an eye to turn in; and its sides worn away in long bites, its middle here and there.
                    double bite = DepthLook.noise3(i / 3.7, row + 5 * w, 3, this.seed + 2);
                    if (Math.abs(near) > CLEAR && (row == 0 ? random.nextDouble() > 0.03 : bite > 0.42)) {
                        made.add(new double[]{WHEEL + w, a, 0, 0, row == 0 ? 1 : 0.86 + 0.1 * random.nextDouble(), 1, row, WHEELS[w]});
                    }
                }
            }
        }
        count = made.size();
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
        ax = new double[count];
        ay = new double[count];
        az = new double[count];
        far = new double[count];
        comes = new double[count];
        size = new float[count];
        shown = new float[count];
        whole = new float[count];
        stiff = new float[count];
        part = new byte[count];
        row = new byte[count];
        here = new boolean[count];
        for (int j = 0; j < count; j++) {
            double[] m = made.get(j);
            part[j] = (byte) m[0];
            ax[j] = m[1];
            ay[j] = m[2];
            az[j] = m[3];
            size[j] = shown[j] = (float) m[4];
            whole[j] = (float) m[5];
            row[j] = (byte) m[6];
            far[j] = m[7];
            // All but alike: blocks side by side on a turning wheel that lagged each its own way would ride into one another.
            stiff[j] = (float) (13 + 0.4 * random.nextDouble());
            // The clot first, layer on layer, then the shell and the wheels, each running round as it comes.
            int p = part[j] % 3;
            comes[j] = part[j] == CLOT ? 0.2 + 0.32 * row[j] + 0.9 * random.nextDouble() : part[j] == SHELL ? 2 + 1.2 * random.nextDouble()
                    : 2.6 + 0.8 * p + 1.5 * (ax[j] / (2 * Math.PI)) + 0.15 * random.nextDouble();
            double way = random.nextDouble() * 2 * Math.PI, out = 3 + 7 * random.nextDouble();
            x[j] = out * Math.cos(way);
            z[j] = out * Math.sin(way);
            y[j] = -DEEP - 6 * random.nextDouble();
            double[] q = {random.nextDouble() - 0.5, random.nextDouble() - 0.5, random.nextDouble() - 0.5, random.nextDouble() - 0.5};
            double l = 1 / Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3] + 1e-9);
            qw[j] = q[0] * l;
            qx[j] = q[1] * l;
            qy[j] = q[2] * l;
            qz[j] = q[3] * l;
        }
        for (int k = 0; k < axes.length; k++) {
            axes[k] = new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
            about(axes[k], random.nextDouble() - 0.5, random.nextDouble() - 0.5, random.nextDouble() - 0.5, 3 * random.nextDouble());
        }
    }

    /**
     * A ball of blocks {@code r} from the middle, in courses {@code apart} from one another about its axis with one block
     * at each end, side by side and none in another (the fewer round the ends, where they stand askew to each other);
     * those where a noise lies under {@code torn} are gone, in ragged tongues.
     */
    private void ball(List<double[]> made, SplittableRandom random, int part, double r, int row, double size, double apart,
                      double torn) {
        int courses = (int) (Math.PI * r / apart);
        for (int c = 0; c <= courses; c++) {
            double down = Math.PI * c / courses, h = Math.cos(down), round = Math.sin(down);
            int n = c == 0 || c == courses ? 1
                    : (int) (Math.PI / Math.asin(Math.min(1, (size * 1.28 + 0.14 / (r * round)) / (2 * r * round))));
            double turn = 2 * Math.PI * random.nextDouble();
            for (int i = 0; i < n; i++) {
                double a = turn + 2 * Math.PI * i / n, px = round * Math.cos(a), pz = round * Math.sin(a), k = 1.4 + 0.05 * r;
                double there = 0.72 * DepthLook.noise3(px * k + 40 * part, h * k + 7 * row, pz * k, seed)
                        + 0.28 * DepthLook.noise3(px * k * 3.1, h * k * 3.1 + 40 * part, pz * k * 3.1 + 7 * row, seed + 1);
                double in = torn == 0 ? 1 : (there - torn) / 0.09;
                if (in > 0) {
                    made.add(new double[]{part, px, h, pz, size * (0.76 + 0.24 * Math.min(1, in)), Math.min(1, in), row, r});
                }
            }
        }
    }

    /** Where its heart will be {@code in} seconds from now, from its middle at rest (what an arrow let fly now is aimed at). */
    public double[] heartIn(double in) {
        double[] to = new double[3];
        heart(now + in, to);
        return new double[]{cx + to[0], cy + to[1], cz + to[2]};
    }

    /** Where its heart is at {@code t} from the clot's middle: at rest a while, then burrowing over to another place. */
    private void heart(double t, double[] to) {
        int n = (int) Math.floor(t / STAY);
        double k = Clot.smooth((t / STAY - n - 0.52) / 0.48);
        double[] a = rest(n), b = rest(n + 1);
        for (int i = 0; i < 3; i++) {
            to[i] = a[i] + (b[i] - a[i]) * k + 0.25 * (2 * DepthLook.noise3(t * 0.8, i, 9, 83) - 1);
        }
    }

    /** Drawn out: its heart goes from where it is to the lower end; and all heights over its middle grow. */
    private void toEnd(double[] to) {
        to[0] *= 1 - drawn;
        to[1] += (-END - to[1]) * drawn;
        to[2] *= 1 - drawn;
    }

    private double stretched(double up) {
        return up * (1 + (up < 0 ? DOWN : UP) * drawn);
    }

    /** Turns a wheel whose axis leans farther than {@code most} from the upright back toward that. */
    private static void level(double[] m, double most, double dt) {
        double way = m[4] < 0 ? -1 : 1, ax = -way * m[7], az = way * m[1], lean = Math.atan2(Math.hypot(ax, az), way * m[4]);
        if (lean > most) {
            about(m, ax, 0, az, Math.min(lean - most, 1.6 * dt * (lean - most + 0.1)));
        }
    }

    /** Its {@code n}th resting place: anywhere in the clot but by its middle, and well away from the one before. */
    private double[] rest(int n) {
        double a = 2 * Math.PI * (0.382 * n + 0.3 * DepthLook.unit(n, seed, 1, 84)), h = 1.7 * (DepthLook.unit(n, seed, 2, 84) - 0.5);
        double r = ROAM * (0.55 + 0.45 * DepthLook.unit(n, seed, 3, 84)), q = Math.sqrt(1 - h * h);
        return new double[]{r * q * Math.cos(a), r * h, r * q * Math.sin(a)};
    }

    /** Its eyes turn to (px, py, pz), from its middle at rest. */
    public void looks(double px, double py, double pz) {
        tox = px;
        toy = py;
        toz = pz;
    }

    /** As {@link Clot#arrow}: the blocks on an arrow's way draw aside before it and close behind it; the eyes follow it. */
    public void arrow(int id, double px, double py, double pz, double mx, double my, double mz) {
        double speed = Math.sqrt(mx * mx + my * my + mz * mz);
        if (speed < 4) {
            return;
        }
        double ox = cx - px, oy = cy - py, oz = cz - pz, s = (ox * mx + oy * my + oz * mz) / speed;
        if (s > -14) {
            looks(px, py, pz); // until it is well through: then back to whoever let it fly
        }
        Gap gap = null;
        for (Gap g : gaps) {
            gap = g.id == id ? g : gap;
        }
        if (gap == null) {
            if (s < 0 || s / speed > 1.5 || ox * ox + oy * oy + oz * oz - s * s > 23 * 23) {
                return;
            }
            gap = new Gap(id);
            gaps.add(gap);
        } else if (s < 0) {
            return;
        }
        gap.dx = mx / speed;
        gap.dy = my / speed;
        gap.dz = mz / speed;
        gap.ax = px + gap.dx * s - cx;
        gap.ay = py + gap.dy * s - cy;
        gap.az = pz + gap.dz * s - cz;
        gap.speed = speed;
        gap.at = now + s / speed;
    }

    /** How far the wave of the last beat but {@code back} has run (blocks from the middle), at {@code t}. */
    public static double front(double t, int back) {
        return (t - Math.floor(t / BEAT) * BEAT + back * BEAT) * WAVE;
    }

    /** The heart's stroke now, 0..1: hard, and slow to let go. */
    public static double stroke(double t) {
        double s = t - Math.floor(t / BEAT) * BEAT;
        return Clot.smooth(s / 0.09) * Math.exp(-3.2 * Math.max(0, s - 0.09)) + 0.45 * Clot.smooth((s - 0.42) / 0.09) * Math.exp(-5 * Math.max(0, s - 0.51));
    }

    /** What the wave of a beat does {@code d} blocks out, -0.2..1: a swell as it passes, a little drawn back after it. */
    private static double swell(double t, double d) {
        double s = t - d / WAVE, u = s - Math.floor(s / BEAT) * BEAT;
        return Clot.smooth(u / 0.16) * (Math.exp(-3.4 * u) * 1.25 - 0.25 * Math.exp(-1.4 * u));
    }

    public void advance(double t) {
        if (t < 0) {
            return;
        }
        if (Double.isNaN(now) || t < now) {
            now = t;
            return;
        }
        // Over a hitch it loses time; not in flight, where its shell must be open at one moment.
        double dt = Math.min(hung ? 3 : 0.25, t - now), from = t - dt;
        int n = Math.max(1, (int) Math.ceil(dt / 0.02));
        for (int k = 1; k <= n; k++) {
            step(from + dt * k / n, dt / n);
        }
        now = t;
    }

    private void step(double t, double dt) {
        now = t;
        double wasX = cx, wasY = cy, wasZ = cz;
        cx = 1.6 * (2 * DepthLook.noise3(t * 0.13, seed, 1, 81) - 1);
        cy = 1.5 * Math.sin(t * 0.55) + 0.8 * (2 * DepthLook.noise3(t * 0.17, seed, 2, 81) - 1);
        cz = 1.6 * (2 * DepthLook.noise3(t * 0.12, seed, 3, 81) - 1);
        double bx = 0.8 * (cx - wasX), by = 0.8 * (cy - wasY), bz = 0.8 * (cz - wasZ);
        double k = Math.min(1, 5 * dt);
        lx += (tox - lx) * k;
        ly += (toy - ly) * k;
        lz += (toz - lz) * k;
        double[] to = new double[3];
        heart(t + 0.09, to); // the blocks are always a little behind: they make way for where it will be
        toEnd(to);
        double wayX = cx + to[0], wayY = cy + to[1], wayZ = cz + to[2];
        heart(t, to);
        toEnd(to);
        hx = cx + to[0];
        hy = cy + stretched(to[1]);
        hz = cz + to[2];
        // Every layer and wheel turns about an axis that wanders, by fits: near still, then a good part of a turn.
        for (int i = 0; i < axes.length; i++) {
            double w = (i < axes.length - 3 ? SPIN[i] : ROLL[i - axes.length + 3] * 0.8) * (0.35 + 1.3 * Clot.smooth(DepthLook.noise3(t * 0.31, i, 4, 82) * 1.6 - 0.3));
            about(axes[i], DepthLook.noise3(t * 0.09, i, 5, 82) - 0.5, 0.35 + 0.4 * DepthLook.noise3(t * 0.08, i, 6, 82),
                    DepthLook.noise3(t * 0.1, i, 7, 82) - 0.5, w * dt);
            if (hung && i >= axes.length - 3) {
                level(axes[i], LEAN[i - axes.length + 3], dt);
            }
            if (i < 3) {
                roll[i] += ROLL[i] * dt * (0.6 + 0.8 * DepthLook.noise3(t * 0.23, i, 8, 82));
            }
        }
        gaps.removeIf(g -> t > g.at + 4);
        double drag = 1 / (1 + 0.4 * dt);
        double[] h = new double[9];
        for (int j = 0; j < count; j++) {
            if (!here[j]) {
                if (t < comes[j]) {
                    continue;
                }
                here[j] = true;
            }
            home(j, t, h, wayX, wayY, wayZ);
            double age = t - comes[j], up = Clot.smooth(age / 3.1);
            if (up < 1) {
                // Up out of the deep in one turning stream, that opens to where each has its place.
                double a = 1.9 * t + 6 * (j % 3) * 0.349, r = 3.5 + 3 * Math.sin(j * 1.7), rise = -DEEP + (DEEP + h[1]) * Clot.smooth(age / 2.8);
                h[0] = h[0] * up + r * Math.cos(a) * (1 - up);
                h[1] = rise * (1 - up) + h[1] * up;
                h[2] = h[2] * up + r * Math.sin(a) * (1 - up);
            }
            double flinch = 0;
            for (Gap g : gaps) {
                double px = h[0] - cx - g.ax, py = h[1] - cy - g.ay, pz = h[2] - cz - g.az, s = px * g.dx + py * g.dy + pz * g.dz;
                px -= s * g.dx;
                py -= s * g.dy;
                pz -= s * g.dz;
                double off = Math.sqrt(px * px + py * py + pz * pz);
                // All of it by nearly as much, the outer ones giving way first and coming back last, so that none is pressed
                // into another.
                double u = t - g.at - s / g.speed, w = 2.1 * Math.max(0, 1 - off / 22) * Clot.smooth((u + 0.32 + off / 60) / 0.28)
                        * (1 - Clot.smooth((u - 0.75 - off / 40) / 1.1));
                if (w > 0.01) {
                    double e = w / Math.max(0.05, off);
                    h[0] += px * e;
                    h[1] += py * e;
                    h[2] += pz * e;
                    flinch = Math.max(flinch, Math.min(1, w / 1.4));
                }
            }
            double w = stiff[j] * (0.3 + 0.7 * up) + 12 * flinch, a = w * w * dt, c = 1 / (1 + 1.25 * w * dt + a * dt);
            vx[j] = (vx[j] + a * (h[0] - x[j])) * c;
            vy[j] = (vy[j] + a * (h[1] - y[j])) * c;
            vz[j] = (vz[j] + a * (h[2] - z[j])) * c;
            x[j] += vx[j] * dt + bx * up;
            y[j] += vy[j] * dt + by * up;
            z[j] += vz[j] * dt + bz * up;
            // Its faces: one out from the middle; an eye's to what it looks at.
            boolean eye = part[j] >= EYE;
            double ex = h[3], ey = h[4], ez = h[5];
            if (eye) {
                ex = lx - x[j];
                ey = ly - y[j];
                ez = lz - z[j];
                double l = 1 / Math.max(1e-6, Math.sqrt(ex * ex + ey * ey + ez * ez));
                ex *= l;
                ey *= l;
                ez *= l;
            }
            wx[j] *= drag;
            wy[j] *= drag;
            wz[j] *= drag;
            if (part[j] == CLOT) {
                // Whatever of it would reach into the heart's hollow is that much smaller while the heart is there.
                double qx1 = x[j] - hx, qy1 = y[j] - hy, qz1 = z[j] - hz;
                shown[j] = (float) Math.max(0, Math.min(size[j], (Math.sqrt(qx1 * qx1 + qy1 * qy1 + qz1 * qz1) - HEART) / 0.87));
            }
            settle(j, ex, ey, ez, h[6], h[7], h[8], eye, dt, eye ? 9 : (3.5 + 5 * whole[j]) * (0.1 + 0.9 * up));
            turn(j, dt);
        }
    }

    /** How far the swell of the last beat has thrown out what lies {@code d} blocks from the heart. */
    private double swell(double t, double px, double py, double pz) {
        double ox = px - hx, oy = py - hy, oz = pz - hz;
        return swell(t, Math.sqrt(ox * ox + oy * oy + oz * oz));
    }

    /**
     * Into {@code h}: where piece {@code j} belongs at {@code t} (from the middle at rest), the way out there and the axis
     * of its course; the heart making its way by (wx, wy, wz).
     */
    private void home(int j, double t, double[] h, double wx, double wy, double wz) {
        int p = part[j] % 3;
        double[] m = axes[part[j] == CLOT ? row[j] : part[j] == SHELL ? LAYERS + 1 : LAYERS + 2 + p];
        if (part[j] < WHEEL) {
            double nx = m[0] * ax[j] + m[1] * ay[j] + m[2] * az[j], ny = m[3] * ax[j] + m[4] * ay[j] + m[5] * az[j],
                    nz = m[6] * ax[j] + m[7] * ay[j] + m[8] * az[j];
            h[3] = nx;
            h[4] = ny;
            h[5] = nz;
            h[6] = m[1];
            h[7] = m[4];
            h[8] = m[7];
            if (part[j] == CLOT) {
                double r = far[j] * (1.02 + 0.02 * Math.sin(t * 1.15));
                if (row[j] == 0) {
                    // The kernel's all lie one way, side by side.
                    h[3] = m[0];
                    h[4] = m[3];
                    h[5] = m[6];
                }
                h[0] = cx + nx * r;
                h[1] = cy + ny * r;
                h[2] = cz + nz * r;
                // Out of the heart's way, each straight from it and nearly as far as the next, and thrown out as it beats.
                double ox = h[0] - wx, oy = h[1] - wy, oz = h[2] - wz, d = Math.max(0.05, Math.sqrt(ox * ox + oy * oy + oz * oz));
                double out = (1.4 * Math.max(0, 1 - 0.045 * d) + 0.2 * swell(t, d)) / d;
                h[0] += ox * out;
                h[1] = cy + stretched(h[1] + oy * out - cy);
                h[2] += oz * out;
                return;
            }
            double round = Math.atan2(az[j], ax[j]), down = Math.acos(Math.max(-1, Math.min(1, ay[j])));
            // It breathes, it swells with each beat, and a flower of five petals opens and folds on it.
            double r = SHELL_AT * (1 + 0.03 * Math.sin(t * 1.15)), loose = 1 - whole[j];
            r += 0.9 * swell(t, cx + nx * r, cy + ny * r, cz + nz * r) + 0.3 * Math.sin(5 * round + 1.7 * t) * Math.sin(3 * down - 1.3 * t) * Math.sin(down)
                    + 0.3 * loose;
            h[0] = cx + nx * r;
            h[1] = cy + stretched(ny * r);
            h[2] = cz + nz * r;
            return;
        }
        double a = ax[j] + roll[p], ca = Math.cos(a), sa = Math.sin(a);
        double r = WHEELS[p] + 0.28 * Math.sin(6 * ax[j] - 2.1 * t);
        double out = 0.38 * Math.sin(4 * ax[j] + 1.6 * t + 2 * p) + 1.1 * row[j];
        for (int i = 0; i < 3; i++) {
            h[3 + i] = m[3 * i] * ca + m[3 * i + 2] * sa;
            h[6 + i] = m[3 * i + 1];
        }
        r += 0.8 * swell(t, cx + h[3] * r, cy + h[4] * r, cz + h[5] * r);
        h[0] = cx + h[3] * r + m[1] * out;
        h[1] = cy + h[4] * r + m[4] * out;
        h[2] = cz + h[5] * r + m[7] * out;
    }

    /** Turns {@code m} by {@code angle} about (ax, ay, az) in the world. */
    private static void about(double[] m, double ax, double ay, double az, double angle) {
        double l = 1 / Math.max(1e-9, Math.sqrt(ax * ax + ay * ay + az * az)), c = Math.cos(angle), s = Math.sin(angle), k = 1 - c;
        ax *= l;
        ay *= l;
        az *= l;
        double[] r = {c + ax * ax * k, ax * ay * k - az * s, ax * az * k + ay * s, ay * ax * k + az * s, c + ay * ay * k,
                ay * az * k - ax * s, az * ax * k - ay * s, az * ay * k + ax * s, c + az * az * k};
        double[] n = new double[9];
        for (int i = 0; i < 9; i++) {
            int row = i / 3 * 3, col = i % 3;
            n[i] = r[row] * m[col] + r[row + 1] * m[3 + col] + r[row + 2] * m[6 + col];
        }
        // Kept square: the second column off the first, the third their cross.
        double d = 1 / Math.sqrt(n[0] * n[0] + n[3] * n[3] + n[6] * n[6]);
        n[0] *= d;
        n[3] *= d;
        n[6] *= d;
        double e = n[0] * n[1] + n[3] * n[4] + n[6] * n[7];
        n[1] -= e * n[0];
        n[4] -= e * n[3];
        n[7] -= e * n[6];
        d = 1 / Math.sqrt(n[1] * n[1] + n[4] * n[4] + n[7] * n[7]);
        n[1] *= d;
        n[4] *= d;
        n[7] *= d;
        n[2] = n[3] * n[7] - n[6] * n[4];
        n[5] = n[6] * n[1] - n[0] * n[7];
        n[8] = n[0] * n[4] - n[3] * n[1];
        System.arraycopy(n, 0, m, 0, 9);
    }

    /**
     * Turns the piece's spin toward laying a face along the unit way (ex, ey, ez): whichever is nearest it, an eye's own
     * one ({@code own}: its south); and another face along (sx, sy, sz) as far as that lets it, so that neighbours lie
     * side by side and never corner into face.
     */
    private void settle(int j, double ex, double ey, double ez, double sx, double sy, double sz, boolean own, double dt, double w) {
        double a = qw[j], b = qx[j], c = qy[j], d = qz[j];
        double[] m = {1 - 2 * (c * c + d * d), 2 * (b * c + a * d), 2 * (b * d - a * c), 2 * (b * c - a * d),
                1 - 2 * (b * b + d * d), 2 * (c * d + a * b), 2 * (b * d + a * c), 2 * (c * d - a * b), 1 - 2 * (b * b + c * c)};
        double best = 0, fx = m[6], fy = m[7], fz = m[8];
        int out = 2;
        for (int k = 0; k < 3 && !own; k++) {
            double dot = m[3 * k] * ex + m[3 * k + 1] * ey + m[3 * k + 2] * ez;
            if (Math.abs(dot) > Math.abs(best)) {
                best = dot;
                out = k;
                double s = Math.signum(dot);
                fx = s * m[3 * k];
                fy = s * m[3 * k + 1];
                fz = s * m[3 * k + 2];
            }
        }
        double tx = fy * ez - fz * ey, ty = fz * ex - fx * ez, tz = fx * ey - fy * ex;
        if (!own) {
            double dot = sx * ex + sy * ey + sz * ez, ux = sx - dot * ex, uy = sy - dot * ey, uz = sz - dot * ez;
            double l = Math.sqrt(ux * ux + uy * uy + uz * uz);
            if (l > 0.05) {
                best = 0;
                double gx = 0, gy = 0, gz = 0;
                for (int k = 0; k < 3; k++) {
                    if (k == out) {
                        continue; // one face pulled both ways would hang between them, the block askew for good
                    }
                    double d2 = (m[3 * k] * ux + m[3 * k + 1] * uy + m[3 * k + 2] * uz) / l;
                    if (Math.abs(d2) > Math.abs(best)) {
                        best = d2;
                        double q = Math.signum(d2) / l;
                        gx = q * m[3 * k];
                        gy = q * m[3 * k + 1];
                        gz = q * m[3 * k + 2];
                    }
                }
                double k = Math.min(1, l * 2);
                tx += k * (gy * uz - gz * uy);
                ty += k * (gz * ux - gx * uz);
                tz += k * (gx * uy - gy * ux);
            }
        } else {
            // And upright: its top kept toward the sky as far as its look lets it.
            double dot = ey, ux = -ex * dot, uy = 1 - ey * dot, uz = -ez * dot;
            tx += 0.5 * (m[4] * uz - m[5] * uy);
            ty += 0.5 * (m[5] * ux - m[3] * uz);
            tz += 0.5 * (m[3] * uy - m[4] * ux);
        }
        double k = w * w * dt, damped = 1 / (1 + 1.5 * w * dt + k * dt);
        wx[j] = (wx[j] + k * tx) * damped;
        wy[j] = (wy[j] + k * ty) * damped;
        wz[j] = (wz[j] + k * tz) * damped;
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

    /** Whether it is all there. */
    public boolean whole() {
        return now > COMES;
    }

    double now() {
        return now;
    }
}
