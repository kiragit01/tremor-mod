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
 * It is three layers of blocks, each along a curve of its own ({@link Layer}), so that its rows stand close together
 * open and shut: the jaws' ground, inside it their flesh, and inside that the lobes, half a jaw round, over the gaps
 * between the jaws. In a layer every part keeps to its own wedge, narrowest when shut, and the lobes are always shut as
 * far as any jaw or farther, so nothing cuts into anything.
 */
public final class Jaws {
    /** The ground lies still; they come up; they lean back; they snap; shut they stand; they sink. */
    public static final int STILL = 14, RISE = 26, GAPE = 12, SNAP = 4, STAND = 16, SINK = 44;
    /** It is shut, and it is over (ticks after it dived). */
    public static final int SHUT = STILL + RISE + GAPE + SNAP, OVER = SHUT + STAND + SINK;
    /** So many jaws, and as many lobes of flesh between them. */
    public static final int JAWS = 5;
    /** Its curve's root is this far out; open it reaches so far out at the top, and so high; so deep it sinks. */
    public static final double ROOT = 3.2, REACH = 7, HIGH = 6.6, DEEP = 8;

    /** What a piece is of: the ground round there, its flesh, a tooth. */
    public enum Stuff { GROUND, FLESH, TOOTH }

    /**
     * One block of {@code part} (a jaw, from {@link #JAWS} on a lobe, from twice that on a lump of its gums): so far
     * {@code up} its layer, out from the layer's middle ({@code out}, inward less than 0) and to its {@code side};
     * turned from the part's own way by {@code tilt}, {@code yaw}, {@code roll}.
     */
    public record Piece(int part, Stuff stuff, double up, double out, double side, double size, double tilt, double yaw,
                        double roll, int look) {
    }

    /** The curve the layers follow is this long; its lean shut, from its root on: {@code -BOWS * (its share of the way) ^ BENT}. */
    private static final double LONG = 5.9, BOWS = 1.62, BENT = 1.45, STEP = 0.05;
    /** Open, it leans out so far at its root, and so much more with every block up (radians). */
    private static final double WIDE = 0.1, WIDER = 0.075;
    /** The parts stand a little off the middle of their wedges, the layers a little off each other. */
    private static final double ASTRAY = 0.03, OFF = 0.02;
    /** How thick its flesh is, and its lobes; no tooth lower than this. */
    private static final double THICK = 0.74, LOBE = 0.64, TOOTHLESS = 1.2;
    /** Blocks smaller than this are no part of it; shut, those of a layer may be pressed so far into each other, on its inner side. */
    private static final double LEAST = 0.26, PRESSED = 0.16;
    /** A tooth: a chain of blocks, {how far in from the flesh, how far up, size}. */
    private static final double[][] FANG = {{0.15, 0, 0.34}, {0.43, 0.03, 0.27}, {0.66, 0.09, 0.19}, {0.81, 0.15, 0.12}};
    /** The gums: so many lumps, so far out, so big, this much of them over the ground; every other one has a tooth. */
    private static final int LUMPS = 12;
    private static final double GUMS = 1.42, LUMP = 0.56, STICKS = 0.3;

    /** Blocks no bigger than {@code most} along a curve that lies {@code in} from the jaws' own, side by side with it once shut. */
    private static final class Layer {
        final double in;
        /** Its lean, shut, for every {@link #STEP} up it: on the inside of the bend it is the shorter. */
        final double[] shut;
        /** From the root up: {how far up, how big, how many abreast}. */
        final List<double[]> rows = new ArrayList<>();
        /** {how far up, how big}: the block that fills the hole left between all their tips, one part's alone. */
        final double[] plug;

        Layer(double in, double most) {
            this.in = in;
            List<Double> leans = new ArrayList<>();
            for (double s = 0; s < LONG; ) {
                leans.add(-BOWS * Math.pow(s / LONG, BENT));
                s += STEP / (1 - in * BOWS * BENT / LONG * Math.pow(s / LONG, BENT - 1));
            }
            shut = leans.stream().mapToDouble(l -> l).toArray();
            double[] open = curve(0, 1.3), closed = curve(1, 0), last = {-1.5 * most, most, 3};
            while (last[0] + last[1] / 2 < shut.length * STEP && last[1] >= LEAST) {
                rows.add(last);
                double[] under = last;
                double next = under[0] + 0.7 * under[1];
                do {
                    next += 0.01;
                    last = fit(on(closed, next), next, most);
                } while (deep(open, under, last) > 0.012 || deep(closed, under, last) > PRESSED);
            }
            double[] tip = rows.get(rows.size() - 1);
            double hole = on(closed, tip[0])[0] - tip[1] / 2, turned = 2 * Math.PI / JAWS;
            plug = new double[]{shut.length * STEP, 2 * hole / (Math.cos(turned) + Math.sin(turned))};
        }

        /** The row that fills its wedge at {@code up}, {@code at} there once shut: as few abreast as can, at most three. */
        private static double[] fit(double[] at, double up, double most) {
            for (int abreast = 1; ; abreast++) {
                double size = most;
                while (size > 0.1 && abreast * size > 2 * Math.tan(Math.PI / JAWS - ASTRAY)
                        * (at[0] - size / 2 * (Math.cos(at[2]) + Math.abs(Math.sin(at[2])))) - 0.02) {
                    size -= 0.01;
                }
                if (size < most || abreast == 3) {
                    return new double[]{up, size, abreast};
                }
            }
        }

        private static double deep(double[] curve, double[] under, double[] over) {
            return PetalFold.deep(box(on(curve, under[0]), under[1] / 2), box(on(curve, over[0]), over[1] / 2));
        }

        /** A row's block, seen from the side, as {@link PetalFold#box}. */
        private static double[] box(double[] at, double h) {
            double sin = Math.sin(at[2]), cos = Math.cos(at[2]);
            return PetalFold.box(at[0], at[1], 0, h, h, h, new double[]{cos, -sin, 0}, new double[]{sin, cos, 0}, new double[]{0, 0, 1});
        }

        /** {r, y, lean} for every {@link #STEP} up it from the ground, {@code k} shut and leaning {@code open}: the outer layers the farther. */
        double[] curve(double k, double open) {
            double[] c = new double[3 * shut.length];
            double r = ROOT - in, y = 0;
            for (int i = 0; i < shut.length; i++) {
                double wide = open * (WIDE + WIDER * i * STEP) * (1 - 0.15 * in), lean = wide + (shut[i] - wide) * k;
                c[3 * i] = r;
                c[3 * i + 1] = y;
                c[3 * i + 2] = lean;
                r += Math.sin(lean) * STEP;
                y += Math.cos(lean) * STEP;
            }
            return c;
        }

        /** {r, y, lean} so far {@code up} a curve; under the ground straight down. */
        static double[] on(double[] c, double up) {
            if (up <= 0) {
                return new double[]{c[0], up, 0};
            }
            double at = Math.min(up / STEP, c.length / 3 - 1.001);
            int j = 3 * (int) at;
            double f = at - (int) at;
            return new double[]{c[j] + (c[j + 3] - c[j]) * f, c[j + 1] + (c[j + 4] - c[j + 1]) * f, c[j + 2] + (c[j + 5] - c[j + 2]) * f};
        }
    }

    private static final Layer GROUND = new Layer(-0.5 - OFF, 1), FLESH = new Layer(THICK / 2 + OFF, THICK),
            LOBES = new Layer(THICK + LOBE / 2 + 3 * OFF, LOBE);
    /** Before it comes up it lies this much deeper: all of it under the ground. */
    private static final double UNDER = GROUND.shut.length * STEP + 1;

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
            late[p] = lobe ? 4 + 2 * r.nextDouble() : 6 * r.nextDouble();
            leans[p] = lobe ? 0.35 + 0.25 * r.nextDouble() : 0.7 + 0.5 * r.nextDouble();
            // The longest jaw and lobe fill the hole between the others: that jaw is the last to snap.
            boolean longest = p % JAWS == 0;
            snaps[p] = lobe ? 0 : longest ? 1.6 : 1.4 * r.nextDouble();
            // The others are not all as long: shrunk toward its root it still keeps to its wedge (and shut they still meet).
            double grown = longest ? 1 : 0.96 + 0.04 * r.nextDouble();
            for (Layer layer : !longest ? List.<Layer>of() : lobe ? List.of(LOBES) : List.of(GROUND, FLESH)) {
                made.add(new Piece(p, layer == GROUND ? Stuff.GROUND : Stuff.FLESH, layer.plug[0], 0, 0, layer.plug[1], 0, 0, 0, 1 + r.nextInt(15)));
                if (layer != GROUND) {
                    tooth(made, r, p, layer.plug[0], layer.plug[1], 0, layer.plug[1] / 0.55);
                }
            }
            for (double[] row : lobe ? List.<double[]>of() : GROUND.rows) {
                for (int n = 0; n < row[2]; n++) {
                    double size = row[1] * grown * (0.94 + 0.06 * r.nextDouble());
                    made.add(new Piece(p, Stuff.GROUND, row[0] * grown, 0.12 * r.nextDouble(), (n - (row[2] - 1) / 2) * row[1] * grown,
                            size, wild(r, 0.03), wild(r, 0.03), wild(r, 0.03), r.nextInt(16)));
                }
            }
            List<double[]> rows = (lobe ? LOBES : FLESH).rows;
            for (int k = 0; k < rows.size(); k++) {
                double[] row = rows.get(k);
                for (int n = 0; n < row[2]; n++) {
                    double size = row[1] * grown, side = (n - (row[2] - 1) / 2) * size;
                    // Side by side without a slit, their fronts not in one plane.
                    made.add(new Piece(p, Stuff.FLESH, row[0] * grown, n % 2 * 0.012, side, size * 1.01, 0, 0, 0, r.nextInt(16)));
                    // Teeth: on a lobe's edges; on a jaw only down its middle, where no lobe comes before it.
                    if (row[0] > TOOTHLESS && (lobe ? k % 2 == 0 && (n == 0 || n == row[2] - 1) : n == 0) && r.nextInt(7) > 0) {
                        tooth(made, r, p, row[0] * grown, size, (lobe ? side : 0) + wild(r, Math.min(0.12, size / 6)),
                                Math.min(1, size / 0.55) * (0.55 + 0.45 * r.nextDouble()));
                    }
                }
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

    /** A tooth on the inner side of its flesh's block of this {@code size}, so far {@code up} and to its {@code side}. */
    private static void tooth(List<Piece> made, Random r, int p, double up, double size, double side, double thick) {
        for (double[] f : FANG) {
            made.add(new Piece(p, Stuff.TOOTH, up + f[1] * thick, -size / 2 - f[0] * thick, side, f[2] * thick, 0, 0, wild(r, 0.25), r.nextInt(4)));
        }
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

    /** Numbers a piece in {@link #lay}: its middle, then where its own x, y, z axes point, by columns of a matrix row by row. */
    public static final int NUMBERS = 12;

    /**
     * Where every piece is {@code t} ticks after it dived, into {@code out}, {@link #NUMBERS} each: a piece's own y axis
     * points out of the jaw (the ground's upper side outside), its x to the side, its z up the jaw.
     */
    public void lay(double t, double[] out) {
        double[][] curves = new double[3 * JAWS][]; // the jaws' flesh, the lobes, the jaws' ground
        double sunk = sunk(t), open = open(t);
        double[] m = new double[9], q = new double[9];
        for (int i = 0; i < pieces.size(); i++) {
            Piece piece = pieces.get(i);
            int p = piece.part(), c = piece.stuff() == Stuff.GROUND ? 2 * JAWS + p : p;
            double[] at = {GUMS, piece.up() - (1 - risen(p, t)) * 1.8, 0};
            if (p < 2 * JAWS) {
                if (curves[c] == null) {
                    double k = shut(t - snaps[p]);
                    curves[c] = (c < JAWS ? FLESH : c < 2 * JAWS ? LOBES : GROUND)
                            .curve(k, open * leans[p] + 0.05 * open * (1 - k) * Math.sin(t * 0.6 + 2 * p));
                }
                at = Layer.on(curves[c], piece.up() - (1 - risen(p, t)) * UNDER);
            }
            double sin = Math.sin(at[2]), cos = Math.cos(at[2]), a = turn[p], ca = Math.cos(a), sa = Math.sin(a);
            double r = at[0] + piece.out() * cos;
            int o = NUMBERS * i;
            out[o] = ca * r - sa * piece.side();
            out[o + 1] = at[1] - piece.out() * sin - sunk;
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
