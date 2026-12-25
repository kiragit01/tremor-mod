package tremor.core.maw;

import tremor.core.lair.PetalFold;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The huge one's maw (the owner, 2026-12-25: «когда полицейский схватил игрока и принес твари чтоб она не наезжала а
 * пастью съедала»). It has dived under the player its police brought; for a moment the ground is still; then jaws of
 * that ground come up all round them, flesh and teeth on the inside, lobes of flesh between them and a low ring of gums
 * before them; they lean back, snap shut over the player's head and sink with them. Plain Java; ticks and blocks, from
 * the middle of the player's feet, in the world's axes.
 * <p>
 * A jaw is layers of blocks along one curve: its ground outside of it, its flesh inside; the lobes, another layer farther
 * in, turned half a jaw round. In a layer every jaw keeps to its own wedge, narrowest when shut, and the lobes are always
 * shut as far as any jaw or farther, so nothing ever cuts into anything; each block is as big as finds room ({@link #rows}).
 */
public final class Jaws {
    /** The ground lies still; they come up; they lean back; they snap; shut they stand; they sink. */
    public static final int STILL = 14, RISE = 26, GAPE = 12, SNAP = 4, STAND = 16, SINK = 44;
    /** It is shut, and it is over (ticks after it dived). */
    public static final int SHUT = STILL + RISE + GAPE + SNAP, OVER = SHUT + STAND + SINK;
    /** So many jaws, and as many lobes of flesh between them. */
    public static final int JAWS = 5;
    /** Their roots stand this far out, nothing of it farther than that; so high does it stand, so deep it sinks. */
    public static final double ROOT = 3.2, REACH = 8, HIGH = 6.5, DEEP = 8;

    /** What a piece is of: the ground round there, its flesh, a tooth. */
    public enum Stuff { GROUND, FLESH, TOOTH }

    /**
     * One block of {@code part} (a jaw, from {@link #JAWS} on a lobe, from twice that on a lump of its gums): so far
     * {@code up} its curve, out from it ({@code out}, inward less than 0) and to its {@code side}; turned from the
     * part's own way by {@code tilt}, {@code yaw}, {@code roll}.
     */
    public record Piece(int part, Stuff stuff, double up, double out, double side, double size, double tilt, double yaw,
                        double roll, int look) {
    }

    /** A jaw is this long; its lean shut, from its root on: {@code -BOWS * (its share of the way) ^ BENT}. */
    private static final double LONG = 5.9, BOWS = 1.62, BENT = 1.45, STEP = 0.05;
    /** They stand a little off the middle of their wedges, the layers a little off each other. */
    private static final double ASTRAY = 0.03, OFF = 0.02;
    /** How thick its flesh is, and its lobes, which are only so long, their backs shorter; no tooth lower than this up a jaw. */
    private static final double THICK = 0.74, LOBE = 0.64, SHORT = 3.7, BACK = 2.4, TOOTHLESS = 1.3;
    /** Blocks smaller than this are no part of it; flesh may be pressed so far into flesh where it bends most, shut. */
    private static final double LEAST = 0.26, PRESSED = 0.16;
    /** A tooth: a chain of blocks, {how far in from the flesh, how far up, size}. */
    private static final double[][] FANG = {{0.15, 0, 0.34}, {0.43, 0.03, 0.27}, {0.66, 0.09, 0.19}, {0.81, 0.15, 0.12}};
    /** The gums: so many lumps, so far out, so big, this much of them over the ground; every other one has a tooth. */
    private static final int LUMPS = 12;
    private static final double GUMS = 1.42, LUMP = 0.56, STICKS = 0.3;

    /** The layers' rows: {how far up, how big, how many abreast}. */
    private static final double[][] GROUND = rows(OFF, 1, 1, LONG), FLESH = rows(-OFF, -1, THICK, LONG),
            LOBES = rows(-THICK - 3 * OFF, -1, LOBE, SHORT), BACKS = rows(-OFF, -1, THICK * 0.94, BACK);

    public final List<Piece> pieces;
    private final double[] turn = new double[2 * JAWS + LUMPS], late = new double[2 * JAWS + LUMPS], leans = new double[2 * JAWS],
            snaps = new double[2 * JAWS];

    public Jaws(long seed) {
        Random r = new Random(seed * 31 + 7);
        double from = r.nextDouble() * 2 * Math.PI;
        List<Piece> made = new ArrayList<>();
        for (int p = 0; p < 2 * JAWS; p++) {
            boolean lobe = p >= JAWS;
            turn[p] = from + 2 * Math.PI * (p + (lobe ? 0.5 : 0)) / JAWS + wild(r, ASTRAY);
            late[p] = lobe ? 5 + 2 * r.nextDouble() : 6 * r.nextDouble();
            leans[p] = lobe ? 0.35 + 0.25 * r.nextDouble() : 0.7 + 0.5 * r.nextDouble();
            snaps[p] = lobe ? 0 : 1.6 * r.nextDouble();
            // Not all as long: shrunk toward its root it still keeps to its wedge (and shut they still meet).
            double grown = (lobe ? 0.9 : 0.97) + (lobe ? 0.1 : 0.03) * r.nextDouble();
            for (int k = 0; !lobe && k < GROUND.length; k++) {
                double[] row = GROUND[k];
                for (int n = 0; n < row[2]; n++) {
                    double size = row[1] * grown * (0.94 + 0.06 * r.nextDouble());
                    made.add(new Piece(p, Stuff.GROUND, row[0] * grown, size / 2 + OFF + 0.16 * r.nextDouble(), (n - (row[2] - 1) / 2) * row[1] * grown,
                            size, wild(r, 0.03), wild(r, 0.03), wild(r, 0.03), r.nextInt(16)));
                }
            }
            double in = lobe ? THICK + 3 * OFF : OFF;
            double[][] rows = lobe ? LOBES : FLESH;
            for (int k = 0; k < rows.length; k++) {
                double[] row = rows[k];
                for (int n = 0; n < row[2]; n++) {
                    double size = row[1] * grown, side = (n - (row[2] - 1) / 2) * size;
                    made.add(new Piece(p, Stuff.FLESH, row[0] * grown, -in - size / 2, side, size * 0.98, 0, 0, 0, r.nextInt(16)));
                    // Teeth: on a lobe's edges; on a jaw only down its middle, where no lobe comes before it.
                    if (row[0] > TOOTHLESS && (lobe ? k % 2 == 0 && (n == 0 || n == row[2] - 1) : n == 0) && r.nextInt(7) > 0) {
                        double thick = Math.min(1, size / 0.55) * (0.55 + 0.45 * r.nextDouble()), off = wild(r, Math.min(0.12, size / 6));
                        for (double[] f : FANG) {
                            made.add(new Piece(p, Stuff.TOOTH, row[0] * grown + f[1] * thick, -in - size - f[0] * thick, (lobe ? side : 0) + off,
                                    f[2] * thick, 0, 0, wild(r, 0.25), r.nextInt(4)));
                        }
                    }
                }
            }
        }
        for (int p = JAWS; p < 2 * JAWS; p++) {
            for (double[] row : BACKS) { // a lobe's back, in the gap between two jaws
                made.add(new Piece(p, Stuff.FLESH, row[0], -OFF - row[1] / 2, 0, row[1], 0, 0, 0, r.nextInt(16)));
            }
        }
        for (int l = 0; l < LUMPS; l++) {
            int p = 2 * JAWS + l;
            turn[p] = from + 2 * Math.PI * (l + 0.5) / LUMPS + wild(r, 0.03);
            late[p] = 0.85 * RISE + 5 * r.nextDouble(); // the last: the teeth of the lobes have gone by
            double size = LUMP * (0.85 + 0.15 * r.nextDouble()), up = STICKS * (0.7 + 0.6 * r.nextDouble()) - size / 2;
            made.add(new Piece(p, Stuff.FLESH, up, 0, 0, size, wild(r, 0.1), wild(r, 0.1), wild(r, 0.2), r.nextInt(16)));
            if (l % 2 == 0) {
                double thick = 0.7 + 0.2 * r.nextDouble();
                for (double[] f : FANG) {
                    made.add(new Piece(p, Stuff.TOOTH, up + size / 2 + 0.03 + f[0] * thick, -f[1] * thick, 0, f[2] * thick, 0, 0,
                            wild(r, 0.25), r.nextInt(4)));
                }
            }
        }
        pieces = List.copyOf(made);
    }

    /**
     * The rows of one layer, beginning {@code from} its curve (out more than 0) and going {@code way} (1 out, -1 in), {how
     * far up, how big, how many abreast}: from the root up, each as big as its wedge lets it be shut, at most {@code most},
     * up to three abreast, {@code until} so far up, and as near the one under it as it can stand both shut and leaning
     * right back.
     */
    static double[][] rows(double from, int way, double most, double until) {
        double[][] poses = {curve(1, 0), curve(0, 1.3)};
        List<double[]> rows = new ArrayList<>();
        double[] last = {-most * 1.5, most, 3};
        while (last[0] + last[1] / 2 < until && last[1] >= LEAST) {
            rows.add(last);
            double[] under = last;
            double next = under[0] + under[1] * 0.6;
            do {
                next += 0.02;
                last = fit(poses[0], next, from, way, most);
            } while (next < LONG && !clear(poses, under, last, from, way));
        }
        return rows.toArray(double[][]::new);
    }

    /** The row that fills its wedge at {@code up}: as few abreast as can, at most three. */
    private static double[] fit(double[] shut, double up, double from, int way, double most) {
        double[] at = on(shut, up);
        for (int abreast = 1; ; abreast++) {
            double size = most;
            while (size > 0.1 && abreast * size > 2 * (at[0] + (from + (way < 0 ? -size : 0)) * Math.cos(at[2])
                    - Math.abs(Math.sin(at[2])) * size / 2) * Math.tan(Math.PI / JAWS - ASTRAY) - 0.02) {
                size -= 0.01;
            }
            if (size < most || abreast == 3) {
                return new double[]{up, size, abreast};
            }
        }
    }

    private static boolean clear(double[][] poses, double[] under, double[] over, double from, int way) {
        return PetalFold.deep(box(poses[0], under, from, way), box(poses[0], over, from, way)) <= (way < 0 ? PRESSED : 0.012)
                && PetalFold.deep(box(poses[1], under, from, way), box(poses[1], over, from, way)) <= 0.012;
    }

    /** A row's block on a curve, seen from the side, as {@link PetalFold#box}. */
    private static double[] box(double[] curve, double[] row, double from, int way) {
        double[] at = on(curve, row[0]);
        double sin = Math.sin(at[2]), cos = Math.cos(at[2]), out = from + way * row[1] / 2, h = row[1] / 2;
        return PetalFold.box(at[0] + out * cos, at[1] - out * sin, 0, h, h, h, new double[]{cos, -sin, 0}, new double[]{sin, cos, 0},
                new double[]{0, 0, 1});
    }

    private static double wild(Random r, double most) {
        return most * (2 * r.nextDouble() - 1);
    }

    /** How far its jaws are shut, 0..1, {@code t} ticks after it dived. */
    public static double shut(double t) {
        double k = clamp((t - SHUT + SNAP) / SNAP);
        return k * k;
    }

    /** How far they lean open, 0..1: as they come up, right back before they snap. */
    public static double open(double t) {
        return smooth((t - STILL - 0.4 * RISE) / (0.6 * RISE + 0.7 * GAPE));
    }

    /** How far it has sunk under the ground, shut (blocks). */
    public static double sunk(double t) {
        double k = clamp((t - SHUT - STAND) / SINK);
        return DEEP * k * k * (3 - 2 * k);
    }

    /** How far a part has come up, 0..1. */
    private double risen(int p, double t) {
        return smooth((t - STILL - late[p]) / (RISE - 6));
    }

    /** A jaw's curve, {@code shut} so far and leaning {@code open}: {r, y, lean} for every {@link #STEP} up it from the ground. */
    private static double[] curve(double shut, double open) {
        int n = (int) (LONG / STEP) + 2;
        double[] c = new double[3 * n];
        double r = ROOT, y = 0;
        for (int i = 0; i < n; i++) {
            double s = i * STEP, wide = open * (0.1 + 0.1 * s), closed = -BOWS * Math.pow(s / LONG, BENT);
            double lean = wide + (closed - wide) * shut;
            c[3 * i] = r;
            c[3 * i + 1] = y;
            c[3 * i + 2] = lean;
            r += Math.sin(lean) * STEP;
            y += Math.cos(lean) * STEP;
        }
        return c;
    }

    /** {r, y, lean} so far {@code up} a curve; under the ground straight down. */
    private static double[] on(double[] c, double up) {
        if (up <= 0) {
            return new double[]{ROOT, up, 0};
        }
        double at = Math.min(up / STEP, c.length / 3 - 1.001);
        int j = 3 * (int) at;
        double f = at - (int) at;
        return new double[]{c[j] + (c[j + 3] - c[j]) * f, c[j + 1] + (c[j + 4] - c[j + 1]) * f, c[j + 2] + (c[j + 5] - c[j + 2]) * f};
    }

    /** Numbers a piece in {@link #lay}: its middle, then where its own x, y, z axes point, by columns of a matrix row by row. */
    public static final int NUMBERS = 12;

    /**
     * Where every piece is {@code t} ticks after it dived, into {@code out}, {@link #NUMBERS} each: a piece's own y axis
     * points out of the jaw (the ground's upper side outside), its x to the side, its z up the jaw.
     */
    public void lay(double t, double[] out) {
        double[][] curves = new double[2 * JAWS][];
        double sunk = sunk(t), open = open(t);
        double[] m = new double[9], q = new double[9];
        for (int i = 0; i < pieces.size(); i++) {
            Piece piece = pieces.get(i);
            int p = piece.part();
            double r, y, lean;
            if (p < 2 * JAWS) {
                if (curves[p] == null) {
                    double k = shut(t - snaps[p]);
                    curves[p] = curve(k, open * leans[p] + 0.05 * open * (1 - k) * Math.sin(t * 0.6 + 2 * p));
                }
                double[] at = on(curves[p], piece.up() - (1 - risen(p, t)) * (LONG + 1));
                r = at[0];
                y = at[1];
                lean = at[2];
            } else {
                r = GUMS;
                y = piece.up() - (1 - risen(p, t)) * 1.8;
                lean = 0;
            }
            double sin = Math.sin(lean), cos = Math.cos(lean), a = turn[p], ca = Math.cos(a), sa = Math.sin(a);
            r += piece.out() * cos;
            y -= piece.out() * sin;
            int o = NUMBERS * i;
            out[o] = ca * r - sa * piece.side();
            out[o + 1] = y - sunk;
            out[o + 2] = sa * r + ca * piece.side();
            // Its own way: x to the side, y out of the jaw, z up it.
            m[0] = -sa;
            m[3] = 0;
            m[6] = ca;
            m[1] = ca * cos;
            m[4] = -sin;
            m[7] = sa * cos;
            m[2] = ca * sin;
            m[5] = cos;
            m[8] = sa * sin;
            turned(piece.tilt(), piece.yaw(), piece.roll(), q);
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 3; col++) {
                    out[o + 3 + 3 * row + col] = m[3 * row] * q[col] + m[3 * row + 1] * q[3 + col] + m[3 * row + 2] * q[6 + col];
                }
            }
        }
    }

    /** The turning about the own x by {@code tilt}, then z by {@code yaw}, then y by {@code roll}. */
    private static void turned(double tilt, double yaw, double roll, double[] q) {
        double cx = Math.cos(tilt), sx = Math.sin(tilt), cz = Math.cos(yaw), sz = Math.sin(yaw), cy = Math.cos(roll), sy = Math.sin(roll);
        q[0] = cz * cy;
        q[1] = -sz;
        q[2] = cz * sy;
        q[3] = cx * sz * cy + sx * sy;
        q[4] = cx * cz;
        q[5] = cx * sz * sy - sx * cy;
        q[6] = sx * sz * cy - cx * sy;
        q[7] = sx * cz;
        q[8] = sx * sz * sy + cx * cy;
    }

    private static double clamp(double k) {
        return Math.max(0, Math.min(1, k));
    }

    private static double smooth(double k) {
        k = clamp(k);
        return k * k * (3 - 2 * k);
    }
}
