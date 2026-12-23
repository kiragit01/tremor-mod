package tremor.core.clot;

import tremor.core.math.Vec3;
import tremor.core.noise.PerlinNoise;
import tremor.core.shape.AwakeningField;
import tremor.core.shape.GroundField;

import java.util.ArrayList;
import java.util.List;

/**
 * A mock (the owner, 2026-12-22: «Делай макет»), how an overfull node bursts: it falls silent, then beats nine times. Every
 * beat sends a wave out over the ground, ragged and higher than the one before, with a hill riding on it (one of the caught
 * let go), and pulls the sun a step down; the ninth stands up as a wall, and behind it the ground is torn into the rift. The
 * wave parts round whoever looks. Times are in seconds from the catch that was one too many. Pure math, one frame of it.
 */
public final class NineWaves implements GroundField {
    /**
     * The node's place and the rift it leaves; {@code from}: the game time of the catch; {@code below}: the first way it
     * ended, the sky seen at the rift's bottom, else the big creature comes down from the sky ({@link Visit}).
     */
    public record Scene(int x, int y, int z, int length, float yaw, long seed, long from, boolean below) {
    }

    public static volatile Scene scene;

    public static final int WAVES = 9;
    private static final double[] BEATS = {1.5, 2.45, 3.35, 4.2, 5.0, 5.75, 6.45, 7.1, 8.5};
    /** The ninth beat: the wall stands up and the ground is torn. */
    public static final double NINTH = BEATS[WAVES - 1];
    private static final double[] HIGH = {0.7, 0.95, 1.2, 1.5, 1.8, 2.15, 2.6, 3.2, 9};
    private static final double SPEED = 11, WALL_SPEED = 15, WALL_FADES = 34, WALL_REACH = 58;
    /** Round the viewer the ground rises no higher than HELD, and SLOPE more with each block beyond NEAR. */
    private static final double HELD = 0.25, NEAR = 2.4, SLOPE = 2;
    /** The hill on a wave: how wide, and how much higher than the wave. */
    private static final double HILL_WIDE = 2.6, HILL_OVER = 1.7;
    private static final double SCAN = 64;
    /**
     * Seconds after the ninth beat: the wheels come in the sky at the rift's bottom, their eyes open, find the viewer; the
     * bottom shuts, is shut, falls in; the day comes back, over so long.
     */
    public static final double COMES = 3.2, WAKES = 5.6, FINDS = 8.4, SHUTS = 11.4, SHUT = 14.8, FALLS = 15.2, DAY = 15.6, DAY_TAKES = 3.4;
    /**
     * The other way it ends (the owner, 2026-12-22: «когда вот небо темнело, потом оно резко становилось ярким»), seconds
     * after the ninth beat: the whole sky is alight at once; the big creature drops out of it to the viewer and is gone
     * ({@link Visit}), drawing the light after it into the middle of the sky, over so long.
     */
    public static final double FLASH = 6, RISES = 1.5, FAILS = FLASH + Visit.GONE - 1.2, LIGHT_GOES = 1.6;
    /** So wide is the soft edge of that light (degrees). */
    public static final double EDGE = 70;
    /** After this nothing of it moves any more. */
    public static final double STILL = NINTH + 6;

    private final Scene s;
    private final double t, viewX, viewZ, mound;
    private final int[] on;
    private final double[] front, high, hillX, hillZ, hillHigh;

    public NineWaves(Scene s, double t, double viewX, double viewZ) {
        this.s = s;
        this.t = t;
        this.viewX = viewX;
        this.viewZ = viewZ;
        this.mound = mound(t);
        int[] running = new int[WAVES];
        int n = 0;
        front = new double[WAVES];
        high = new double[WAVES];
        hillX = new double[WAVES];
        hillZ = new double[WAVES];
        hillHigh = new double[WAVES];
        for (int k = 0; k < WAVES; k++) {
            double since = t - BEATS[k];
            if (since < 0) {
                break;
            }
            front[k] = front(k, since);
            boolean wall = k == WAVES - 1;
            double reach = reach(k);
            high[k] = HIGH[k] * smooth(since / (wall ? 0.4 : 0.15))
                    * (1 - smooth(wall ? (front[k] - WALL_FADES) / (WALL_REACH - WALL_FADES) : front[k] / reach * 1.25 - 0.25));
            if (!wall) {
                // It runs with the wave, goes on a little by itself, and is down in the ground again.
                double ends = 0.8 * reach / SPEED, out = Math.min(since, ends) * SPEED
                        + (since > ends ? 7 * (1 - Math.exp(-(since - ends) / 0.8)) : 0);
                double a = 2.39996 * k + 6.28 * unit(k, 1);
                hillX[k] = Math.cos(a) * out;
                hillZ[k] = Math.sin(a) * out;
                hillHigh[k] = (HILL_OVER + 0.12 * k) * smooth(since / 0.5) * (1 - smooth((since - ends - 0.3) / 1.4));
            }
            if (high[k] > 0.005 || hillHigh[k] > 0.005) {
                running[n++] = k;
            }
        }
        on = java.util.Arrays.copyOf(running, n);
    }

    /**
     * How far round from the middle of the sky its light reaches, with its soft {@link #EDGE} (degrees): it wells up there
     * and runs over the whole sky («небо резко белым по моему становиться, а не плавно»), and is drawn back.
     */
    public static double lit(double after) {
        return (180 + EDGE) * (smooth((after - FLASH) / RISES) - smooth((after - FAILS) / LIGHT_GOES));
    }

    /** How far the land is out of the dark, 0 to 1: a little after the sky over it. */
    public static double risen(double after) {
        return smooth((after - FLASH - 0.25) / (RISES - 0.2));
    }

    /** How much of that light lies on the land, 0 to 1. */
    public static double bright(double after) {
        return risen(after) - smooth((after - FAILS) / LIGHT_GOES);
    }

    public static double beat(int k) {
        return BEATS[k];
    }

    /** How far out the wave of beat {@code k} is {@code since} seconds after it: the wall gets under way slowly. */
    private static double front(int k, double since) {
        return k < WAVES - 1 ? SPEED * since : 2 + WALL_SPEED * (since - 0.4 * (1 - Math.exp(-since / 0.4)));
    }

    private static double reach(int k) {
        return k < WAVES - 1 ? 32 + 2 * k : WALL_REACH;
    }

    /** The ground over the node: it jumps with each beat, and before the ninth it swells like a blister. */
    private static double mound(double t) {
        double h = 0;
        for (int k = 0; k < WAVES - 1; k++) {
            h += (0.18 + 0.09 * k) * pulse(t - BEATS[k]);
        }
        return h + 3.6 * smooth((t - BEATS[WAVES - 2] - 0.3) / (NINTH - BEATS[WAVES - 2] - 0.3)) * (1 - smooth((t - NINTH) / 0.3));
    }

    /** A beat's stroke: up at once, down slower. */
    public static double pulse(double since) {
        return since <= 0 ? 0 : since < 0.1 ? smooth(since / 0.1) : Math.exp(-(since - 0.1) / 0.22);
    }

    /**
     * How many steps down the sun has been pulled, 0 to 9: a jerk with each beat, on the horizon with the eighth; the
     * last light goes while the ninth wave, black against the red sky, comes on and passes.
     */
    public static double pulled(double t) {
        double down = 0;
        for (double b : BEATS) {
            double k = clamp((t - b) / 0.55);
            down += b == NINTH ? smooth((t - b - 0.7) / 2.3) : 1 - (1 - k) * (1 - k) * (1 - k);
        }
        return down;
    }

    public static double smooth(double k) {
        double c = clamp(k);
        return c * c * (3 - 2 * c);
    }

    private static double clamp(double k) {
        return Math.max(0, Math.min(1, k));
    }

    private double unit(int n, int salt) {
        long h = s.seed ^ n * 0x9E3779B97F4A7C15L ^ salt * 0xC2B2AE3D27D4EB4FL;
        h = (h ^ h >>> 33) * 0xFF51AFD7ED558CCDL;
        return ((h ^ h >>> 33) & 0xFFFFFF) / (double) 0x1000000;
    }

    /** Noise brought out to about -1..1. */
    private static double noise(double x, double y, double z) {
        return Math.max(-1, Math.min(1, 2.2 * PerlinNoise.noise(x, y, z)));
    }

    @Override
    public double at(double x, double y, double z) {
        double dx = x - s.x - 0.5, dz = z - s.z - 0.5, d = Math.hypot(dx, dz);
        if (d > SCAN) {
            return 0;
        }
        double h = mound * Math.exp(-d * d / 20), cx = d > 0 ? dx / d : 1, cz = d > 0 ? dz / d : 0;
        for (int k : on) {
            boolean wall = k == WAVES - 1;
            double ahead = wall ? 2.2 : 1.3, behind = wall ? 5 : 2.6;
            double off = front[k] - d;
            if (off > -2.4 * ahead - 0.2 * front[k] && off < 2.4 * behind + 0.2 * front[k]) {
                // Tongues and bays along it, high heads and low saddles, and a torn crest.
                off += front[k] * 0.13 * noise(1.5 * cx + 31.7 * k, 1.5 * cz, 0.37);
                double lift = 1 + 0.28 * noise(2.1 * cx + 17.3 * k, 2.1 * cz, 5.4) + 0.16 * noise(0.17 * x, 0.17 * z, 3.1 * k + 0.6)
                        + (wall ? 0.22 : 0.1) * noise(0.43 * x, 0.43 * z, 8.7 + k);
                double w = off < 0 ? ahead : behind;
                h = Math.max(h, high[k] * lift * Math.exp(-off * off / (w * w)));
            }
            if (hillHigh[k] > 0) {
                double hx = dx - hillX[k], hz = dz - hillZ[k], q = hx * hx + hz * hz;
                if (q < 9 * HILL_WIDE * HILL_WIDE) {
                    h = Math.max(h, hillHigh[k] * (1 + 0.25 * noise(0.5 * x, 0.5 * z, k + 0.4)) * Math.exp(-q / (HILL_WIDE * HILL_WIDE)));
                }
            }
        }
        return Math.min(h, HELD + SLOPE * Math.max(0, Math.hypot(x - viewX, z - viewZ) - NEAR));
    }

    @Override
    public boolean mayRaise(double minX, double minZ, double maxX, double maxZ) {
        double nx = Math.max(0, Math.max(minX - s.x - 0.5, s.x + 0.5 - maxX)), nz = Math.max(0, Math.max(minZ - s.z - 0.5, s.z + 0.5 - maxZ));
        double near = Math.hypot(nx, nz), far = Math.hypot(Math.max(Math.abs(minX - s.x - 0.5), Math.abs(maxX - s.x - 0.5)),
                Math.max(Math.abs(minZ - s.z - 0.5), Math.abs(maxZ - s.z - 0.5)));
        if (near < 9) {
            return true;
        }
        for (int k : on) {
            double w = k == WAVES - 1 ? 14 : 6;
            if (near < front[k] * 1.18 + w && far > front[k] * 0.82 - w) {
                return true;
            }
            double hx = s.x + 0.5 + hillX[k], hz = s.z + 0.5 + hillZ[k];
            if (hillHigh[k] > 0 && hx > minX - 7 && hx < maxX + 7 && hz > minZ - 7 && hz < maxZ + 7) {
                return true;
            }
        }
        return false;
    }

    @Override
    public double maxHeight() {
        return 1.7 * HIGH[WAVES - 1];
    }

    @Override
    public double ahead(double x, double y, double z) {
        return Math.hypot(x - s.x - 0.5, z - s.z - 0.5) < SCAN ? 1 : 0;
    }

    @Override
    public Vec3 scanCenter() {
        return new Vec3(s.x + 0.5, s.y + 0.5, s.z + 0.5);
    }

    @Override
    public double scanRadius() {
        return SCAN;
    }

    @Override
    public int scanHeight() {
        return 12;
    }

    @Override
    public boolean scanFollows() {
        return false;
    }

    @Override
    public List<AwakeningField.Ring> rings() {
        return List.of();
    }

    @Override
    public double ringShare(double x, double y, double z) {
        return 0;
    }

    /** Dust along the fronts of the higher waves. */
    @Override
    public List<Heave> heaves() {
        List<Heave> all = new ArrayList<>();
        for (int k : on) {
            int n = k == WAVES - 1 ? 16 : k > 3 ? 7 : 0;
            for (int i = 0; i < n && high[k] > 0.2; i++) {
                double a = 2 * Math.PI * (i + unit(k * 40 + i, (int) (t * 20))) / n;
                all.add(new Heave(new Vec3(s.x + 0.5 + Math.cos(a) * front[k], s.y + 0.5, s.z + 0.5 + Math.sin(a) * front[k]),
                        k == WAVES - 1 ? 5 : 3, k == WAVES - 1 ? 7 : 2));
            }
        }
        return all;
    }
}
