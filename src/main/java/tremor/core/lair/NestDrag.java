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
