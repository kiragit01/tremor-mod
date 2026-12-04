package tremor.core.lair;

import tremor.core.shape.NestStrand;

/**
 * A main nest's strand takes a player as a film (the owner, 2026-12-03: «как игрока хватает лоза и тянет за ноги ...
 * к основному гнезду ... и в воздухе держит верх ногами, и ты должен ножницами или мечом/топором обрубить сверху
 * щупальца которые тебя держат»): its end coils round both legs ({@link #COIL}), the strand draws back toward its nest
 * along its own way pulling the player feet first over the floor ({@link #arc}), at the nest its tentacles rise and
 * lift them by the feet, head down ({@link #GROW}, {@link #LIFT}), and hold them there until the tentacles are struck
 * through ({@link #strike}); then they drop and stand up ({@link #DROP}). Ticks from the grab. Plain Java: the server
 * keeps the time and counts the strikes, every client draws from the same numbers.
 */
public final class NestDrag {
    /** The strand's end coils round the legs over this long (ticks), the player standing. */
    public static final int COIL = 12;
    /** Pulled off their feet onto their back over this long (ticks) as the drag sets off. */
    public static final int FALL = 10;
    /** The drag's pace (blocks a tick: 2.5 a second), reached and left over this long (ticks) at its two ends. */
    public static final double PACE = 0.125;
    public static final int EASE = 10;
    /** At the nest its tentacles grow up to the feet over this long (ticks), then lift the player over this long. */
    public static final int GROW = 12, LIFT = 18;
    /** Hung this long (ticks) and not free, the nest wakes its cave. */
    public static final int WAKE = 120;
    /** Cut free: they fall onto their back, lie, stand up (ticks each). */
    public static final int DROP_FALL = 8, DROP_LIE = 6, DROP_STAND = 14, DROP = DROP_FALL + DROP_LIE + DROP_STAND;
    /** So many tentacles hold the feet. */
    public static final int TENTACLES = 3;
    /**
     * A tentacle is through at {@link #THROUGH}; a strike with shears, a sword or an axe takes {@link #TOOL} of it (3
     * strikes), anything else or a bare hand {@link #BARE} (8); one player's strikes count {@link #GAP} ticks apart at
     * the closest (4 a second).
     */
    public static final int THROUGH = 24, TOOL = 8, BARE = 3, GAP = 5;
    /**
     * The player hangs this far from the nest's middle (blocks of the way), their feet this high over the floor; cut
     * free, their feet go back along the way as the body falls, at most this far (blocks), so the head lands where it
     * hung, clear of the nest, and they lie and stand up on the floor they were dragged over ({@link #back}). The owner,
     * 2026-12-03: «падает он пока плохо прям в само гнездо».
     */
    public static final double HANG_OFF = 1.9, FEET_UP = 3.24, DROP_BACK = 1.6;

    /** The feet's arc along the way at the grab and where the drag ends; how long it takes (ticks). */
    public final double from, to;
    public final int drag;
    /** The drag's speeding up (and slowing down) and its top pace (blocks a tick): a short one never reaches the pace. */
    private final double ramp, top;

    public NestDrag(double from, double to) {
        this.from = from;
        this.to = Math.min(from, to);
        double length = this.from - this.to;
        if (length >= PACE * EASE) {
            ramp = EASE;
            top = PACE;
            drag = (int) Math.ceil(length / PACE + EASE);
        } else {
            ramp = Math.sqrt(length * EASE / PACE); // the same speeding up, half the time each way
            top = PACE * ramp / EASE;
            drag = (int) Math.ceil(2 * ramp);
        }
    }

    /** When the drag sets off, ends, the player hangs (ticks from the grab). */
    public int off() {
        return COIL;
    }

    public int end() {
        return COIL + drag;
    }

    public int hang() {
        return COIL + drag + GROW + LIFT;
    }

    /** The feet's arc along the way {@code t} ticks after the grab: still, eased in, at the pace, eased out, still. */
    public double arc(double t) {
        double s = t - COIL, length = from - to;
        if (s <= 0 || length <= 0) {
            return from;
        }
        double whole = length / top + ramp; // speeding up and slowing down take half as long again as the pace would
        if (s >= whole) {
            return to;
        }
        double a = top / ramp, gone;
        if (s < ramp) {
            gone = a * s * s / 2;
        } else if (s <= whole - ramp) {
            gone = top * ramp / 2 + top * (s - ramp);
        } else {
            double left = whole - s;
            gone = length - a * left * left / 2;
        }
        return from - Math.min(length, gone);
    }

    /**
     * Where along {@code way} (its nest's middle cell {@code at}) the drag ends: the first point this far
     * ({@link #HANG_OFF}) from the nest's middle across; the tip {@code tip} if it is not out so far.
     */
    public static double hangArc(NestStrand.Way way, int[] at, double tip) {
        for (double arc = 0; arc < tip; arc += NestStrand.STEP) {
            double[] p = way.point(arc);
            if (Math.hypot(p[0] - at[0] - 0.5, p[2] - at[2] - 0.5) >= HANG_OFF) {
                return arc;
            }
        }
        return tip;
    }

    /**
     * The held player's own view rolled (degrees): upside down while their body hangs head down and the view is in their
     * eyes ({@code eyes}: how far, 0..1), eased in with the lift ({@code tilt}: degrees tipped back, head down at 180)
     * and out with the drop. The owner, 2026-12-03: «может тогда вместо инверсии попробовать перевернуть прям полностью
     * изображение?»
     */
    public static double roll(double tilt, double eyes) {
        double k = Math.max(0, Math.min(1, (tilt - 90) / 90));
        return 180 * k * k * (3 - 2 * k) * Math.max(0, Math.min(1, eyes));
    }

    /**
     * Lying on its back, a body is this long from its feet to its hands over its head (blocks) and rests on the edge
     * under its middle, about this far along it; its head dips at most this far (degrees) toward lower ground behind it,
     * and it rises at most this far over higher ground.
     */
    public static final double LYING = 2.0, MIDDLE = 0.9, DIP = 15, RISE = 60;

    /**
     * How a body lying on its back along {@code way} behind its feet at {@code arc} lies on the ground under it instead
     * of all at its feet's height: {slope (degrees, head up), raise (blocks, its feet off their floor)}. As a straight
     * plank would: on the highest ground under it, resting on the edge under its middle. Dragged feet first off a step,
     * it stays lying on top with its feet out over the edge until its middle passes the edge; then it tips, feet down
     * onto the floor, head and shoulders on the step, and flattens as it slides on; with lower ground behind its feet
     * its head dips a little. Taken about the middle and over half a block of the slide, so it tips over an edge, never
     * jerks; the very top of the head may touch a step's face as it slides off; all of the way's own heights, the same on
     * every client. The owner, 2026-12-03: «пока щупальца тащит к гнезду, то верхняя половину игрока может проваливаться
     * в блоки ... было бы круто если бы тело слегка адаптировалось под рельеф».
     */
    public static double[] lying(NestStrand.Way way, double arc) {
        double slope = 0, raise = 0;
        for (int j = -2; j <= 2; j++) {
            double[] l = lyingAt(way, arc + 0.12 * j);
            slope += l[0] / 5;
            raise += l[1] / 5;
        }
        return new double[]{slope, raise};
    }

    /** {@link #lying} as the body lies at {@code arc} alone. */
    private static double[] lyingAt(NestStrand.Way way, double arc) {
        double[] f = way.along(arc);
        double[] hs = new double[128], ys = new double[128];
        int n = 1; // the feet's own floor, at 0, 0
        for (double s = 0.05; s < LYING + 4 && n < hs.length; s += 0.05) {
            double[] p = way.along(arc + s);
            double h = Math.hypot(p[0] - f[0], p[2] - f[2]), dy = p[1] - f[1];
            if (h >= LYING) {
                break;
            }
            if (dy > 0) {
                dy *= 1 - smooth((h - LYING + 0.4) / 0.4); // the very top eased, so it slides off a step, never drops
            }
            int i = n++;
            for (; i > 1 && (hs[i - 1] > h || hs[i - 1] == h && ys[i - 1] > dy); i--) { // by distance: the way may wind
                hs[i] = hs[i - 1];
                ys[i] = ys[i - 1];
            }
            hs[i] = h;
            ys[i] = dy;
        }
        int m = 0; // the ground's upper hull, what a plank lying on it touches (in place: m <= i)
        for (int i = 0; i < n; i++) {
            while (m >= 2 && (hs[m - 1] - hs[m - 2]) * (ys[i] - ys[m - 2]) - (ys[m - 1] - ys[m - 2]) * (hs[i] - hs[m - 2]) >= 0) {
                m--;
            }
            hs[m] = hs[i];
            ys[m++] = ys[i];
        }
        if (m < 2) {
            return new double[]{0, 0};
        }
        double angle = 0;
        for (int c = 0; c < 9; c++) { // the hull's edges under its middle
            double at = MIDDLE - 0.4 + 0.1 * c;
            int k = 1;
            while (k < m - 1 && hs[k] < at) {
                k++;
            }
            angle += Math.toDegrees(Math.atan2(ys[k] - ys[k - 1], hs[k] - hs[k - 1])) / 9;
        }
        double slope = Math.max(-DIP, Math.min(RISE, angle)), tan = Math.tan(Math.toRadians(slope)), raise = 0;
        for (int i = 0; i < m; i++) {
            raise = Math.max(raise, ys[i] - hs[i] * tan); // on the ground under it, never in it
        }
        return new double[]{slope, raise};
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /**
     * How far back along the way from where they hung the feet are {@code u} ticks after the drop: as far as the falling
     * body's head swings out over them (it tips onto its back over {@link #DROP_FALL}, eased), then lying, still.
     */
    public static double back(double u) {
        double k = Math.max(0, Math.min(1, u / DROP_FALL));
        return DROP_BACK * Math.sin(Math.PI / 2 * k * k * (3 - 2 * k));
    }

    /** How far through ({@link #THROUGH}) a tentacle struck so far {@code hits} is after one more strike, with a tool or not. */
    public static int strike(int hits, boolean tool) {
        return Math.min(THROUGH, hits + (tool ? TOOL : BARE));
    }

    /** The hits of tentacle {@code k} of {@code packed} (8 bits each), and {@code packed} with them {@code hits}. */
    public static int hits(int packed, int k) {
        return packed >>> 8 * k & 0xFF;
    }

    public static int hits(int packed, int k, int hits) {
        return packed & ~(0xFF << 8 * k) | (hits & 0xFF) << 8 * k;
    }

    /** Whether every tentacle of {@code packed} is struck through. */
    public static boolean free(int packed) {
        for (int k = 0; k < TENTACLES; k++) {
            if (hits(packed, k) < THROUGH) {
                return false;
            }
        }
        return true;
    }
}
