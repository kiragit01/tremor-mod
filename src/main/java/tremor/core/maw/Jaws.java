package tremor.core.maw;

import tremor.core.lair.PetalFold;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalInt;
import java.util.Random;
import java.util.stream.IntStream;

/**
 * The huge one's maw (the owner, 2026-12-25: «когда полицейский схватил игрока и принес твари чтоб она не наезжала а
 * пастью съедала»; and of its first look: «какого хера оно так ровно», «резко выходит из ровной земли», «каждый лепесток
 * структурную и ровную форму»). It has dived under the player its police brought. The ground round them swells and
 * cracks into slabs; crooked jaws tear up through it one after another, the slabs thrown open round their feet, each jaw
 * of its own length and width, flesh within, clods of that ground stuck all over its back, a claw at its end; they lean
 * back, snap shut over the player's head and sink with them, and the slabs fall back into their places. Plain Java;
 * ticks and blocks, from the middle of the player's feet, in the world's axes.
 * <p>
 * The jaws and the lobes of flesh over the gaps between them are {@link Limb}s: each keeps to its own wedge once shut,
 * and the lobes, which alone close it, are always shut as far as any jaw or farther, so nothing cuts into anything. What
 * is stuck on their backs is thrown there at random, big ones first, and stays where it cuts into nothing, open or shut.
 */
public final class Jaws {
    /** The ground swells; they come up; they lean back; they snap; shut they stand; they sink. */
    public static final int STILL = 30, RISE = 26, GAPE = 12, SNAP = 4, STAND = 16, SINK = 44;
    /** What hills there were have sunk flat by then (ticks after it dived). */
    public static final int FLAT = 12;
    /** It is shut, and it is over (ticks after it dived). */
    public static final int SHUT = STILL + RISE + GAPE + SNAP, OVER = SHUT + STAND + SINK;
    /** So many jaws, and as many lobes of flesh between them. */
    public static final int JAWS = 5, POOLS = 17;
    /** Its curve's root is this far out; open it reaches so high; so deep it sinks. */
    public static final double ROOT = 3.2, HIGH = 6.6, DEEP = 8;
    /** The ground tears from here on out, as far as there. */
    public static final double ISLAND = 3.15, TORN = 7.3;

    /** What a piece is of: the ground round there, its flesh, a tooth, what grows on the ground. */
    public enum Stuff { GROUND, FLESH, TOOTH, PLANT }

    /** A block of the ground round it that lies open: its middle, and how high its top is. */
    public record Cell(double x, double top, double z) {
    }

    /**
     * One block, on what moves it, at (a, b, c) there (on a limb: up it, out from it, to its side), turned by {@code q};
     * {@code look}: for one of the ground how deep it was under its top; {@code cell}: which of the ground's it is, or less than 0.
     */
    public record Piece(Part part, Stuff stuff, double a, double b, double c, double size, double[] q, int look, int cell) {
    }

    /** The limbs' curve is this long; its lean shut, from its root on: {@code -BOWS * (its share of the way) ^ BENT}. */
    private static final double LONG = 6.9, BOWS = 1.62, BENT = 1.9, STEP = 0.05;
    /** Open, it leans out so far at its root, and so much more with every block up (radians). */
    private static final double WIDE = 0.12, WIDER = 0.085;
    /** The limbs stand a little off the middle of their wedges, the layers a little off each other. */
    private static final double ASTRAY = 0.03, OFF = 0.02;
    /** How thick a jaw's flesh is at most, and a lobe's; no tooth lower than this; so wide a jaw is at its end. */
    private static final double THICK = 0.8, LOBE = 0.68, TOOTHLESS = 1.2, POINT = 0.62;
    /** Blocks smaller than this are no part of it; shut, those of a limb may be pressed so far into each other, on its inner side. */
    private static final double LEAST = 0.26, PRESSED = 0.16;
    /** Instead of a cell: it goes out over the others' ends only as they shut. */
    private static final int OVER_ALL = -2;
    /** A tooth: a chain of blocks, {how far in from the flesh, how far up, size}. */
    private static final double[][] FANG = {{0.15, 0, 0.34}, {0.43, 0.03, 0.27}, {0.66, 0.09, 0.19}, {0.81, 0.15, 0.12}};
    /** Before it comes up it lies this much deeper: all of it under the ground. */
    private static final double UNDER = LONG + 3;
    /** Clods this big are thrown at a jaw's back, so many tries for each size. */
    private static final double[][] CLODS = {{1, 1.25, 60}, {0.72, 1, 160}, {0.45, 0.72, 320}, {0.28, 0.45, 300}};
    /** Clods may be so far into each other or into the flesh. */
    private static final double INTO = 0.03;
    /** They lie in so many heaps on each jaw, some on others from this far in (1: a heap's middle). */
    private static final int HEAPS = 8;
    private static final double PILED = 0.25;

    public final List<Piece> pieces;
    /** Its oil wells up round the jaws' feet in pools of all sizes: {x, z, how wide, when (ticks after it dived)}. */
    public final double[][] oil = new double[POOLS][];
    private final Part[] parts;

    /** {@code cells}: the ground round there, no farther out than {@link #TORN}. */
    public Jaws(long seed, List<Cell> cells) {
        Random r = new Random(seed * 31 + 7);
        List<Piece> made = new ArrayList<>();
        Limb[] limbs = limbs(r);
        for (Limb limb : limbs) {
            limb.flesh(r, made);
        }
        slabs(r, cells, limbs, made);
        clods(r, limbs, made);
        crumbs(r, limbs, made);
        pieces = List.copyOf(made);
        parts = made.stream().map(Piece::part).distinct().toArray(Part[]::new);
        for (int n = 0; n < oil.length; n++) {
            double way = 2 * Math.PI * (n + 0.7 * r.nextDouble()) / oil.length, far = ROOT + 0.1 + wild(r, 0.45), k = r.nextDouble();
            oil[n] = new double[]{far * Math.cos(way), far * Math.sin(way), 0.8 + 0.9 * k * k, Math.max(FLAT + 3, STILL + nearest(limbs, way).late - 3 - 12 * r.nextDouble())};
        }
    }

    /** The jaws, no two as wide or as long; and the lobes, each from the middle of a jaw to the middle of the next. */
    private static Limb[] limbs(Random r) {
        double[] width = new double[JAWS], turn = new double[JAWS + 1];
        double all = 0, at = r.nextDouble() * 2 * Math.PI;
        for (int p = 0; p < JAWS; p++) {
            width[p] = 0.7 + 0.6 * ((p * 2 + 0.99 * r.nextDouble()) % JAWS) / JAWS;
            all += width[p];
        }
        List<Double> late = new ArrayList<>(List.of(0.0, 1.5, 4.0, 5.5, 8.0));
        Collections.shuffle(late, r);
        Limb[] limbs = new Limb[2 * JAWS];
        int longest = r.nextInt(JAWS);
        for (int p = 0; p < JAWS; p++) {
            double half = Math.PI * width[p] / all;
            turn[p] = at + half;
            at += 2 * half;
            limbs[p] = new Limb(turn[p], half, THICK / 2 + OFF, p == longest, false, late.get(p) + r.nextDouble(), r);
        }
        turn[JAWS] = turn[0] + 2 * Math.PI;
        for (int p = 0; p < JAWS; p++) {
            limbs[JAWS + p] = new Limb((turn[p] + turn[p + 1]) / 2, (turn[p + 1] - turn[p]) / 2, THICK + LOBE / 2 + 3 * OFF, p == longest, true,
                    5 + 3 * r.nextDouble(), r);
        }
        return limbs;
    }

    /** What pieces are on: where it is at a time, and so where they are. */
    public abstract static class Part {
        abstract void move(double t);

        abstract void lay(Piece p, double[] out, int o);

        /** Whether it flies about by itself. */
        boolean loose() {
            return this instanceof Crumb;
        }
    }

    /** A jaw or a lobe: blocks along a curve, in a wedge of its own round the middle. */
    private static final class Limb extends Part {
        final double turn, half, in, late, lean, hook, sway, winds, own, snaps, ends, thick;
        final boolean lobe, longest;
        /** Its lean, shut, for every {@link #STEP} up it: on the inside of the bend it is the shorter. */
        final double[] shut;
        private double[] curve;
        private double shutting, swayed, winding, under, sunk;
        private final double[] m = new double[9];

        Limb(double turn, double half, double in, boolean longest, boolean lobe, double late, Random r) {
            this.turn = turn;
            this.half = half;
            this.in = in;
            this.late = late;
            this.lobe = lobe;
            this.longest = longest;
            thick = lobe ? LOBE : THICK;
            lean = lobe ? 0.3 + 0.3 * r.nextDouble() : 0.6 + 0.9 * r.nextDouble();
            hook = lobe ? 0.5 * r.nextDouble() : 0.25 + 0.55 * r.nextDouble();
            sway = wild(r, lobe ? 0.12 : 0.2);
            winds = (lobe ? 0.3 : 0.2) + 0.15 * r.nextDouble();
            own = 6 * r.nextDouble();
            // The longest jaw and lobe fill the hole between the others: that jaw is the last to snap.
            snaps = lobe ? 0 : longest ? 1.6 : 1.4 * r.nextDouble();
            List<Double> leans = new ArrayList<>();
            for (double s = 0; s < LONG; ) {
                leans.add(-BOWS * Math.pow(s / LONG, BENT));
                s += STEP / (1 - in * BOWS * BENT / LONG * Math.pow(s / LONG, BENT - 1));
            }
            shut = leans.stream().mapToDouble(l -> l).toArray();
            ends = shut.length * STEP * (longest || lobe ? 1 : 0.68 + 0.24 * r.nextDouble());
        }

        /** {r, y, lean} for every {@link #STEP} up it from the ground, {@code k} shut and leaning {@code open}. */
        double[] curve(double k, double open) {
            double[] c = new double[3 * shut.length];
            double r = ROOT - in, y = 0;
            for (int i = 0; i < shut.length; i++) {
                double s = i * STEP, end = Math.min(1, s / ends);
                double wide = open * lean * (WIDE + WIDER * s) * (1 - 0.15 * in) - hook * (0.4 + 0.6 * open) * end * end * end, now = wide + (shut[i] - wide) * k;
                c[3 * i] = r;
                c[3 * i + 1] = y;
                c[3 * i + 2] = now;
                r += Math.sin(now) * STEP;
                y += Math.cos(now) * STEP;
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
            double f = up / STEP - (int) at; // past its end straight on
            return new double[]{c[j] + (c[j + 3] - c[j]) * f, c[j + 1] + (c[j + 4] - c[j + 1]) * f, c[j + 2] + (c[j + 5] - c[j + 2]) * Math.min(1, f)};
        }

        /** So wide is its wedge {@code up} it once shut, before a block of this {@code size}. */
        private double room(double[] closed, double up, double size) {
            double[] at = on(closed, up);
            double wedge = 2 * Math.tan(half - ASTRAY) * (at[0] - size / 2 * (Math.cos(at[2]) + Math.abs(Math.sin(at[2])))) - 0.02;
            return lobe || longest ? wedge : Math.min(wedge, POINT + 1.1 * Math.max(0, ends - up)); // a jaw runs out to its claw
        }

        /** Its flesh, row upon row, no two alike, its teeth, and a jaw's claw. */
        void flesh(Random r, List<Piece> made) {
            double[] open = curve(0, 1), closed = curve(1, 0);
            double up = -thick, was = thick, wasUp = -2 * thick;
            for (int k = 0; ; k++) {
                double most = thick * (0.68 + 0.32 * r.nextDouble()) * (lobe ? 1 : 1 - 0.4 * Math.max(0, wasUp) / ends), size = 0;
                int abreast = 0;
                up = wasUp + 0.6 * was;
                do {
                    up += 0.01;
                    for (abreast = 1; abreast < 6; abreast++) {
                        size = most;
                        while (size > 0.1 && abreast * size > room(closed, up, size)) {
                            size -= 0.01;
                        }
                        if (size < most) {
                            break;
                        }
                    }
                } while (deep(open, wasUp, was, up, size) > 0.012 || deep(closed, wasUp, was, up, size) > PRESSED);
                if (up + size / 2 > ends || size < LEAST) {
                    break;
                }
                // A jaw's edges are ragged: now and then a block is missing there, and the row stands askew. The lobes close behind them.
                double aside = 0;
                if (!lobe && abreast > 2 && r.nextInt(5) < 2) {
                    abreast--;
                    aside = wild(r, size / 2);
                }
                for (int n = 0; n < abreast; n++) {
                    double side = (n - (abreast - 1) / 2.0) * size + aside;
                    // Side by side without a slit, their fronts not in one plane.
                    made.add(new Piece(this, Stuff.FLESH, up, n % 2 * 0.012, side, size * 1.01, STRAIGHT, r.nextInt(16), -1));
                    // Teeth: on a lobe's edges; on a jaw only down its middle, where no lobe comes before it.
                    if (up > TOOTHLESS && (lobe ? k % 2 == 0 && (n == 0 || n == abreast - 1) : n == abreast / 2) && r.nextInt(7) > 0) {
                        tooth(r, made, up, size, (lobe ? side : 0) + wild(r, Math.min(0.12, size / 6)), Math.min(1, size / 0.55) * (0.55 + 0.45 * r.nextDouble()));
                    }
                }
                was = size;
                wasUp = up;
            }
            if (longest) { // the hole left between all their tips
                double end = shut.length * STEP, size = 0.62;
                made.add(new Piece(this, Stuff.FLESH, end, 0, 0, size, STRAIGHT, 1 + r.nextInt(15), -1));
                if (lobe) {
                    tooth(r, made, end, size, 0, 1);
                    return;
                }
                wasUp = end;
                was = size;
            }
            if (!lobe) {
                double q = Math.max(0.4, Math.min(0.62, 1.15 * was)), at = wasUp + was / 2;
                for (int n = 0; n < 7; n++) {
                    double size = q * (1 - 0.14 * n), reach = at + size / 2;
                    if (longest || size < room(closed, reach, size)) {
                        made.add(new Piece(this, Stuff.TOOTH, reach, longest ? 0.6 + 0.06 * n : 0, wild(r, 0.03), size, turned(0, 0, wild(r, 0.3)), r.nextInt(4), longest ? OVER_ALL : -1));
                    }
                    at += 0.86 * size;
                }
            }
        }

        /** A tooth on the inner side of its flesh's block of this {@code size}, so far {@code up} and to its {@code side}. */
        private void tooth(Random r, List<Piece> made, double up, double size, double side, double thick) {
            for (double[] f : FANG) {
                made.add(new Piece(this, Stuff.TOOTH, up + f[1] * thick, -size / 2 - f[0] * thick, side, f[2] * thick, turned(0, 0, wild(r, 0.25)), r.nextInt(4), -1));
            }
        }

        private static double deep(double[] curve, double under, double wide, double over, double size) {
            return PetalFold.deep(side(on(curve, under), wide / 2), side(on(curve, over), size / 2));
        }

        /** A row's block, seen from the side, as {@link PetalFold#box}. */
        private static double[] side(double[] at, double h) {
            double sin = Math.sin(at[2]), cos = Math.cos(at[2]);
            return PetalFold.box(at[0], at[1], 0, h, h, h, new double[]{cos, -sin, 0}, new double[]{sin, cos, 0}, new double[]{0, 0, 1});
        }

        @Override
        void move(double t) {
            double k = Jaws.shut(t - snaps), open = Jaws.open(t);
            pose(k, open + 0.05 * open * (1 - k) * Math.sin(t * 0.6 + 7 * turn));
            under = (1 - risen(t)) * UNDER;
            sunk = Jaws.sunk(t);
        }

        void pose(double k, double open) {
            shutting = k;
            curve = curve(k, open);
            swayed = sway * open * (1 - k);
            winding = winds * 1.2 * (0.5 + 0.5 * open) * (1 - k);
            under = sunk = 0;
        }

        /** How far it has come up, 0..1: in two heaves. */
        private double risen(double t) {
            double k = clamp((t - STILL - late) / (RISE - 9));
            return smooth(k + 0.045 * Math.sin(4 * Math.PI * k));
        }

        /** A piece's own y axis points out of the limb, its x to the side, its z up the limb. */
        @Override
        void lay(Piece p, double[] out, int o) {
            double up = p.a - under, b = p.cell == OVER_ALL ? p.b * shutting : p.b;
            double[] at = on(curve, up);
            double sin = Math.sin(at[2]), cos = Math.cos(at[2]), ca = Math.cos(turn), sa = Math.sin(turn), s = Math.max(0, up);
            // Open it winds to and fro, and leans aside.
            double wave = winding * Math.sin(1.25 * s + own), k = s / LONG, off = LONG * k * k * swayed + k * wave;
            double slope = 2 * k * swayed + wave / LONG + k * winding * 1.25 * Math.cos(1.25 * s + own), l = 1 / Math.sqrt(1 + slope * slope);
            double tx = l * (sin * ca - slope * sa), ty = l * cos, tz = l * (sin * sa + slope * ca), nx = cos * ca, ny = -sin, nz = cos * sa;
            m[0] = ny * tz - nz * ty;
            m[3] = nz * tx - nx * tz;
            m[6] = nx * ty - ny * tx;
            m[1] = nx;
            m[4] = ny;
            m[7] = nz;
            m[2] = tx;
            m[5] = ty;
            m[8] = tz;
            put(out, o, at[0] * ca - off * sa + m[0] * p.c + nx * b, at[1] - sunk + m[3] * p.c + ny * b, at[0] * sa + off * ca + m[6] * p.c + nz * b, m, p.q);
        }
    }

    /** A slab of the ground's blocks: it lifts as the ground swells and is thrown open on its outer edge as a jaw comes through. */
    private static final class Slab extends Part {
        /** Open, its blocks are so much farther apart. */
        static final double CRACKS = 0.09;
        /** What it turns on: a place on the ground, the way out from there. */
        final double x, y, z, ca, sa;
        final double starts, swells, bursts, opens, wide, falls, slides, lifts, own;
        private double f, dx, dy, dz;
        private final double[] m = new double[9], q = new double[9];

        /** {@code of} the {@code cells}, turning on its outermost edge that {@code way}; it lies open as it is made. */
        Slab(List<Integer> of, List<Cell> cells, double way, boolean inner, double bursts, Random r) {
            this.bursts = bursts;
            ca = Math.cos(way);
            sa = Math.sin(way);
            double far = 0, top = 0;
            for (int i : of) {
                Cell c = cells.get(i);
                double out = c.x * ca + c.z * sa + 0.5 * (Math.abs(ca) + Math.abs(sa));
                if (out > far) {
                    far = out;
                    top = c.top;
                }
            }
            x = far * ca;
            y = top;
            z = far * sa;
            starts = FLAT + 4 * r.nextDouble();
            swells = 0.1 + 0.18 * r.nextDouble();
            opens = inner ? 0.9 + 1.1 * r.nextDouble() : 0.2 + 0.55 * r.nextDouble();
            wide = inner ? Math.max(opens, 1.6) : opens;
            falls = SHUT + STAND + (inner ? 20 + 6 * r.nextDouble() : 8 + 14 * r.nextDouble());
            slides = inner ? 0.35 * r.nextDouble() : 0.3 + 0.35 * r.nextDouble();
            // Its underside stays in the ground, or it would hang over it.
            lifts = Math.min(0.1 + Math.max(0, Math.cos(opens)), inner ? 0.5 * r.nextDouble() : 0.05 + 0.15 * r.nextDouble());
            own = 6 * r.nextDouble();
            turn(opens);
        }

        /** The block of a cell on it. */
        Piece piece(Cell c, int of, double[] q) {
            return new Piece(this, Stuff.GROUND, c.x - x, c.top - 0.5 - y, c.z - z, 1, q, 0, of);
        }

        /** Those of its {@code blocks} that hang together as far as its edge on the ground: none stands in the air alone. */
        List<Piece> held(List<Piece> blocks) {
            List<Piece> held = new ArrayList<>();
            for (Piece p : blocks) {
                if (p.a * ca + p.c * sa + 0.5 * (Math.abs(ca) + Math.abs(sa)) > -0.5 && Math.abs(p.b + 0.5) < 0.3) {
                    held.add(p);
                }
            }
            for (int n = 0; n < held.size(); n++) {
                Piece by = held.get(n);
                for (Piece p : blocks) {
                    if (!held.contains(p) && Math.abs(p.a - by.a) + Math.abs(p.c - by.c) < 1.1 && Math.abs(p.b - by.b) < 0.3) {
                        held.add(p);
                    }
                }
            }
            return held;
        }

        /** How far it is open (radians): thrown wide while a jaw goes by, up or down, between it leans on the jaw's back. */
        private double open(double t) {
            double by = smooth((t - bursts) / 5) * (1 - smooth((t - bursts - 14) / 8)) + smooth((t - SHUT - STAND) / 8);
            double swell = swells * smooth((t - starts) / (STILL - starts)) + 0.014 * smooth((t - starts) / 8) * Math.sin(2.1 * t + own) * smooth((SHUT + STAND - t) / 10);
            double k = clamp((t - bursts) / 9) - 1, burst = 1 + 2.4 * k * k * k + 1.4 * k * k, shut = 1 - smooth((t - falls) / (OVER - 2 - falls));
            double jolt = 0.07 * Math.exp(-Math.abs(t - SHUT) / 3);
            return Math.max(0, (swell + (opens + (wide - opens) * by - swells) * burst - jolt) * shut);
        }

        @Override
        void move(double t) {
            turn(open(t));
        }

        private void turn(double open) {
            double sin = Math.sin(open), cos = Math.cos(open);
            f = Math.min(1, open / opens);
            for (int k = 0; k < 9; k += 2) {
                m[k] = 1;
            }
            double nx = ca * (cos - 1), nz = sa * (cos - 1);
            m[0] = 1 + nx * ca;
            m[3] = -ca * sin;
            m[6] = nx * sa;
            m[1] = sin * ca;
            m[4] = cos;
            m[7] = sin * sa;
            m[2] = nz * ca;
            m[5] = -sa * sin;
            m[8] = 1 + nz * sa;
            dx = x + f * slides * ca;
            dy = y + f * lifts;
            dz = z + f * slides * sa;
        }

        /** So far one of its blocks stands out of the slab, or in, once that is open. */
        static double juts(Piece p) {
            return 1.6 * p.q[1];
        }

        /** Its blocks lie straight at rest; the farther it opens the more they part and each hangs its own way. */
        @Override
        void lay(Piece p, double[] out, int o) {
            double[] own = p.q;
            double a = p.a * (1 + CRACKS * f), b = p.b, c = p.c * (1 + CRACKS * f);
            if (p.cell >= 0) {
                b += f * juts(p);
                for (int k = 0; k < 9; k++) {
                    q[k] = STRAIGHT[k] + (p.q[k] - STRAIGHT[k]) * f;
                }
                own = q;
            }
            put(out, o, dx + m[0] * a + m[1] * b + m[2] * c, dy + m[3] * a + m[4] * b + m[5] * c, dz + m[6] * a + m[7] * b + m[8] * c, m, own);
        }
    }

    /** What grows on the ground where the jaws come through: it sinks in before them and comes up again after. */
    private static final class Sunk extends Part {
        final double when;
        private double low;

        Sunk(double when) {
            this.when = when;
        }

        @Override
        void move(double t) {
            low = 2.2 * smooth((t - when + 7) / 6) * (1 - smooth((t - OVER + 16) / 14));
        }

        @Override
        void lay(Piece p, double[] out, int o) {
            put(out, o, p.a, p.b - low, p.c, STRAIGHT, STRAIGHT);
        }
    }

    /** A crumb flung up out of a crack, or fallen off a jaw. */
    private static final class Crumb extends Part {
        final double from, x, y, z, vx, vy, vz, ax, ay, az, spin;
        private double t;
        private final double[] m = new double[9];

        Crumb(double from, double x, double y, double z, double way, double out, double up, Random r) {
            this.from = from;
            this.x = x;
            this.y = y;
            this.z = z;
            vx = out * Math.cos(way);
            vy = up;
            vz = out * Math.sin(way);
            double a = 2 * Math.PI * r.nextDouble(), b = 2 * r.nextDouble() - 1, c = Math.sqrt(1 - b * b);
            ax = c * Math.cos(a);
            ay = b;
            az = c * Math.sin(a);
            spin = 0.08 + 0.3 * r.nextDouble();
        }

        @Override
        void move(double t) {
            this.t = t - from;
            double a = spin * this.t, c = Math.cos(a), s = Math.sin(a), v = 1 - c;
            m[0] = c + ax * ax * v;
            m[1] = ax * ay * v - az * s;
            m[2] = ax * az * v + ay * s;
            m[3] = ay * ax * v + az * s;
            m[4] = c + ay * ay * v;
            m[5] = ay * az * v - ax * s;
            m[6] = az * ax * v - ay * s;
            m[7] = az * ay * v + ax * s;
            m[8] = c + az * az * v;
        }

        @Override
        void lay(Piece p, double[] out, int o) {
            put(out, o, x + vx * t, t < 0 ? -50 : y + vy * t - 0.022 * t * t, z + vz * t, m, STRAIGHT);
        }
    }

    /** The ground falls apart into slabs: small ones where the jaws come through, that end on their backs, bigger ones outside. */
    private static void slabs(Random r, List<Cell> cells, Limb[] limbs, List<Piece> made) {
        List<List<Integer>> slabs = new ArrayList<>();
        double[] astray = {6 * r.nextDouble(), 6 * r.nextDouble()};
        List<double[]> sectors = new ArrayList<>(); // {from, to, which belt, how far out}
        for (int belt = 0; belt < 2; belt++) {
            double from = 2 * Math.PI * r.nextDouble();
            for (double gone = 0; gone < 2 * Math.PI - 1e-6; ) {
                double wide = belt == 0 ? 0.2 + 0.16 * r.nextDouble() : 0.26 + 0.34 * r.nextDouble();
                wide = 2 * Math.PI - gone - wide < 0.2 ? 2 * Math.PI - gone : wide;
                sectors.add(new double[]{from + gone, from + gone + wide, belt, belt == 0 ? 3.9 + 0.6 * r.nextDouble() : 5.2 + (TORN - 5.2) * r.nextDouble()});
                slabs.add(new ArrayList<>());
                gone += wide;
            }
        }
        for (int i = 0; i < cells.size(); i++) {
            Cell c = cells.get(i);
            double far = Math.hypot(c.x, c.z), a = Math.atan2(c.z, c.x) + 0.13 * Math.sin(2.3 * far + astray[0]);
            if (far < ISLAND) {
                if (far > 1.3) {
                    made.add(new Piece(new Sunk(STILL + nearest(limbs, a).late), Stuff.PLANT, c.x, c.top + 0.5, c.z, 1, STRAIGHT, 0, i));
                }
                continue;
            }
            int in = -1;
            for (int k = 0; k < sectors.size(); k++) {
                double[] s = sectors.get(k);
                if (((a - s[0]) % (2 * Math.PI) + 2 * Math.PI) % (2 * Math.PI) < s[1] - s[0] && (in < 0 ? far < s[3] : false)) {
                    in = k;
                }
            }
            if (in >= 0) {
                slabs.get(in).add(i);
            }
        }
        List<double[]> taken = new ArrayList<>();
        double[] at = new double[NUMBERS];
        for (int shut = 0; shut < 2; shut++) {
            for (Limb limb : limbs) {
                limb.pose(shut, 1 - shut);
            }
            for (Piece p : made) {
                if (p.part instanceof Limb) {
                    p.part.lay(p, at, 0);
                    taken.add(box(at, p.size));
                }
            }
        }
        for (int k = slabs.size() - 1; k >= 0; k--) { // the outer ones first
            List<Integer> of = slabs.get(k);
            if (of.isEmpty()) {
                continue;
            }
            boolean inner = sectors.get(k)[2] == 0;
            double mx = 0, mz = 0;
            for (int i : of) {
                mx += cells.get(i).x;
                mz += cells.get(i).z;
            }
            double way = Math.atan2(mz, mx), bursts = STILL + nearest(limbs, way).late - 1.5 + (inner ? 0 : 2 * r.nextDouble());
            Slab slab = null;
            List<Piece> blocks = List.of();
            for (int tries = 0; tries < 24 && blocks.size() < of.size(); tries++) {
                Slab one = new Slab(of, cells, way + wild(r, 0.35), inner, bursts, r);
                List<Piece> fit = new ArrayList<>(); // open, they cut into nothing
                for (int i : of) {
                    Piece block = one.piece(cells.get(i), i, turned(wild(r, 0.13), wild(r, 0.13), wild(r, 0.13)));
                    one.lay(block, at, 0);
                    double[] box = box(at, 1);
                    if (taken.stream().allMatch(other -> PetalFold.deep(other, box) < 0.06)) {
                        fit.add(block);
                    }
                }
                fit = one.held(fit);
                if (fit.size() > blocks.size()) { // the rest stays in the ground
                    slab = one;
                    blocks = fit;
                }
            }
            for (Piece block : blocks) {
                slab.lay(block, at, 0);
                taken.add(box(at, 1));
            }
            made.addAll(blocks);
            for (Piece block : blocks) {
                // Clods hang under it, so that it is no even plate: at rest they are in the ground.
                for (int tries = 0; tries < 3; tries++) {
                    double size = 0.35 + 0.45 * r.nextDouble();
                    double[] q = turned(wild(r, 0.6), wild(r, 0.6), wild(r, 0.8));
                    double x = block.a + wild(r, 0.3), y = block.b + Slab.juts(block) - 0.5 - extent(q, 3, size) + 0.02, z = block.c + wild(r, 0.3);
                    Piece clod = new Piece(slab, Stuff.GROUND, x, y, z, size, q, 1 + r.nextInt(2), -1);
                    slab.lay(clod, at, 0);
                    double[] box = box(at, size);
                    if (taken.stream().allMatch(other -> PetalFold.deep(other, box) < 0.06)) {
                        taken.add(box);
                        made.add(clod);
                        break;
                    }
                }
            }
        }
    }

    private static Limb nearest(Limb[] limbs, double way) {
        return Arrays.stream(limbs, 0, JAWS).min(Comparator.comparingDouble(l -> Math.abs(Math.IEEEremainder(way - l.turn, 2 * Math.PI)))).orElseThrow();
    }

    /**
     * Clods of the ground on the jaws' backs, in heaps with bare flesh between: thrown there, the big ones first; each sticks to the flesh
     * or, in a heap, to one no smaller that lies on it, else it flies past.
     */
    private static void clods(Random r, Limb[] limbs, List<Piece> made) {
        double[][] heaps = new double[JAWS * HEAPS][];
        for (int n = 0; n < heaps.length; n++) { // {how far up, how far aside, how wide}
            Limb limb = limbs[n % JAWS];
            double up = 0.8 + (limb.ends - 1.2) * r.nextDouble();
            limb.pose(1, 0);
            heaps[n] = new double[]{up, wild(r, limb.room(limb.curve, up, 0.5) / 2), 0.7 + 0.9 * r.nextDouble()};
        }
        List<Piece> there = new ArrayList<>(), lying = new ArrayList<>();
        List<double[][]> taken = new ArrayList<>(); // each as it is shut and open
        double[] at = new double[NUMBERS];
        for (Piece p : made) {
            if (p.stuff != Stuff.PLANT) {
                double[][] box = new double[2][];
                for (int open = 0; open < 2; open++) {
                    if (p.part instanceof Limb limb) {
                        limb.pose(1 - open, open);
                    } else {
                        p.part.move(SHUT - SNAP);
                    }
                    p.part.lay(p, at, 0);
                    box[open] = box(at, p.size);
                }
                there.add(p);
                taken.add(box);
            }
        }
        for (double[] sizes : CLODS) {
            for (int n = 0; n < JAWS * sizes[2]; n++) {
                Limb limb = limbs[n % JAWS];
                double size = sizes[0] + (sizes[1] - sizes[0]) * r.nextDouble(), up = 0.6 + (limb.ends - 0.6) * r.nextDouble(), kind = r.nextDouble();
                limb.pose(1, 0);
                double side = wild(r, Math.max(0.2, limb.room(limb.curve, up, 0.5) / 2)), heap = 0; // 1 in the middle of a heap, 0 from its edge on
                for (int i = n % JAWS; i < heaps.length; i += JAWS) {
                    heap = Math.max(heap, 1 - Math.hypot(up - heaps[i][0], side - heaps[i][1]) / heaps[i][2]);
                }
                if (size > 1.3 - 0.95 * Math.pow(up / limb.ends, 1.2) || heap == 0 && (size > 0.6 || r.nextDouble() < 0.85)) {
                    continue; // toward its end they are smaller, between the heaps few
                }
                // Its grass out, or up as it stood, or hidden; it lies on the flesh with a face, not on a corner.
                double[] m = turned(wild(r, 0.2), (kind < 0.45 ? 0 : kind < 0.85 ? 1 : 2 + r.nextInt(2)) * Math.PI / 2 + wild(r, 0.2), wild(r, 0.8));
                double[] q = {m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]};
                double high = extent(q, 3, size);
                int look = (int) Math.max(0, Math.min(3, 3.4 * (1 - up / limb.ends) + wild(r, 1)));
                Piece last = null;
                double[][] lies = null;
                int[] near = null; // what it can meet on its way
                double way = THICK / 2 + (heap > PILED ? 1.3 : 0) + 0.5 * r.nextDouble();
                for (double fallen = 0; fallen < way + 0.1; fallen += 0.07) {
                    Piece p = new Piece(limb, Stuff.GROUND, up, way + high - fallen, side, size, q, look, -1);
                    double[][] box = lie(limb, p, size);
                    if (near == null) {
                        near = IntStream.range(0, taken.size()).filter(i -> apart(taken.get(i)[0], box[0]) < size + 1 + way || apart(taken.get(i)[1], box[1]) < size + 1 + way).toArray();
                    }
                    OptionalInt hit = Arrays.stream(near).filter(i -> PetalFold.deep(taken.get(i)[0], box[0]) > INTO || PetalFold.deep(taken.get(i)[1], box[1]) > INTO).findFirst();
                    if (hit.isPresent()) {
                        Piece on = there.get(hit.getAsInt());
                        boolean flesh = on.part == limb && on.stuff == Stuff.FLESH;
                        double[][] wide = lie(limb, p, size + 0.2);
                        boolean[] held = new boolean[2]; // shut and open
                        for (int i : near) {
                            if (there.get(i).part == limb && (flesh ? there.get(i).stuff == Stuff.FLESH : there.get(i) == on)) {
                                held[0] |= PetalFold.deep(taken.get(i)[0], wide[0]) > 0;
                                held[1] |= PetalFold.deep(taken.get(i)[1], wide[1]) > 0;
                            }
                        }
                        if (last != null && held[0] && held[1]
                                && (flesh || heap > PILED && on.size >= size && Math.hypot(on.a - up, on.c - side) < 0.45 * on.size && lying.contains(on))) {
                            if (flesh) {
                                lying.add(last);
                            }
                            there.add(last);
                            taken.add(lies);
                            made.add(last);
                        }
                        break;
                    }
                    last = p;
                    lies = box;
                }
            }
        }
    }

    /** The boxes of a block of a limb as that is shut and open. */
    private static double[][] lie(Limb limb, Piece p, double size) {
        double[] at = new double[NUMBERS];
        double[][] box = new double[2][];
        for (int open = 0; open < 2; open++) {
            limb.pose(1 - open, open);
            limb.lay(p, at, 0);
            box[open] = box(at, size);
        }
        return box;
    }

    private static double apart(double[] p, double[] q) {
        return Math.sqrt((p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1]) + (p[2] - q[2]) * (p[2] - q[2]));
    }

    private static void crumbs(Random r, Limb[] limbs, List<Piece> made) {
        for (int n = 0; n < 44; n++) {
            Limb limb = limbs[n % JAWS];
            boolean falls = n >= 24;
            double way = limb.turn + wild(r, 0.9 * limb.half), size = falls ? 0.12 + 0.2 * r.nextDouble() : 0.14 + 0.34 * r.nextDouble(), far, high, from;
            if (falls) {
                limb.pose(0, 1);
                double[] at = Limb.on(limb.curve, limb.ends * (0.3 + 0.6 * r.nextDouble()));
                far = at[0] + 0.9;
                high = at[1];
                from = n < 34 ? STILL + RISE - 6 + 16 * r.nextDouble() : SHUT + 2 * r.nextDouble();
            } else {
                far = 3.6 + 1.2 * r.nextDouble();
                high = -0.6;
                from = STILL + limb.late - 1 + 6 * r.nextDouble();
            }
            made.add(new Piece(new Crumb(from, far * Math.cos(way), high, far * Math.sin(way), way + wild(r, 0.5), falls ? 0.02 + 0.05 * r.nextDouble() : 0.03 + 0.14 * r.nextDouble(),
                    falls ? 0.05 * r.nextDouble() : 0.28 + 0.3 * r.nextDouble(), r), Stuff.GROUND, 0, 0, 0, size, STRAIGHT, r.nextInt(3), -1));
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

    /** Numbers a piece in {@link #lay}: its middle, then where its own x, y, z axes point, by columns of a matrix row by row. */
    public static final int NUMBERS = 12;
    private static final double[] STRAIGHT = {1, 0, 0, 0, 1, 0, 0, 0, 1};

    /** Where every piece is {@code t} ticks after it dived, into {@code out}, {@link #NUMBERS} each. */
    public void lay(double t, double[] out) {
        for (Part part : parts) {
            part.move(t);
        }
        for (int i = 0; i < pieces.size(); i++) {
            Piece p = pieces.get(i);
            p.part.lay(p, out, NUMBERS * i);
        }
    }

    private static void put(double[] out, int o, double x, double y, double z, double[] m, double[] q) {
        out[o] = x;
        out[o + 1] = y;
        out[o + 2] = z;
        for (int row = 0; row < 9; row += 3) {
            for (int col = 0; col < 3; col++) {
                out[o + 3 + row + col] = m[row] * q[col] + m[row + 1] * q[3 + col] + m[row + 2] * q[6 + col];
            }
        }
    }

    /** A piece as laid, as {@link PetalFold#box}. */
    private static double[] box(double[] at, double size) {
        double h = size / 2;
        return new double[]{at[0], at[1], at[2], h, h, h, at[3], at[6], at[9], at[4], at[7], at[10], at[5], at[8], at[11]};
    }

    /** How far a block of this {@code size} turned by {@code q} reaches along the axis of this {@code row} (0, 3, 6). */
    private static double extent(double[] q, int row, double size) {
        return size / 2 * (Math.abs(q[row]) + Math.abs(q[row + 1]) + Math.abs(q[row + 2]));
    }

    /** The turning about the own x by {@code tilt}, then z by {@code yaw}, then y by {@code roll}. */
    private static double[] turned(double tilt, double yaw, double roll) {
        double cx = Math.cos(tilt), sx = Math.sin(tilt), cz = Math.cos(yaw), sz = Math.sin(yaw), cy = Math.cos(roll), sy = Math.sin(roll);
        return new double[]{cz * cy, -sz, cz * sy, cx * sz * cy + sx * sy, cx * cz, cx * sz * sy - sx * cy, sx * sz * cy - cx * sy, sx * cz, sx * sz * sy + cx * cy};
    }

    private static double clamp(double k) {
        return Math.max(0, Math.min(1, k));
    }

    private static double smooth(double k) {
        k = clamp(k);
        return k * k * (3 - 2 * k);
    }
}
