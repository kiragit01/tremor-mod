package tremor.core.depth;

/**
 * Where the body of the Depth's creature ({@link DepthBody}) is at every moment of the scene, in seconds {@code t} since
 * the player came out of the black, round the place they arrived at {@code (px, py, pz)}. The body lies along the
 * world's x axis, its head toward +x (a cell at {@code u} lies at {@code x = headX - u}), on the +z side of the player.
 * <p>
 * The owner, 2026-12-16 («большая тварь из глубины ну очень долго не появляется перед игроком? может всё таки уменьшить
 * время ожидания пустого?»): the whole scene 20 seconds earlier than it was, the creature swimming up into sight at
 * about 17.6 seconds rather than 37.6; the old frame's body drifts in at once.
 * <p>
 * The scene: for {@value #VOID_END} seconds nothing (the body lies just beyond sight); it drifts nearer until its side
 * is {@value #WALL_GAP} blocks from the player (a wall); after a while it slides back along its length, slowly, until
 * the eye near its head is level with the player, and stops; the eye opens and follows the player; then the body
 * gathers speed head first and goes off, the long body sliding by, narrowing into the tail, whose end goes past before
 * the screen goes black. Every move is eased in and out: nothing in it starts or stops at once, and it only slides,
 * drifts and sways.
 */
public final class DepthMotion {
    public static final double VOID_END = 0, DRIFT_END = 10, SLIDE_START = 16, SLIDE_END = 30;
    public static final double OPEN_AT = 31, LEAVE_AT = 36.5;
    /** How far each lid draws back in the eye's middle when open (blocks), and the quiver's before it opens. */
    public static final double LID_OPEN = 3.5, QUIVER = 0.1, QUIVER_SECONDS = 0.5;
    /**
     * The opening, tick by tick from {@link #OPEN_AT}: over three ticks, sudden but seen (shares of {@link #LID_OPEN}).
     */
    private static final double[] OPENING = {0, 0.38, 0.78, 1.0};
    /** A blink: shut over this many ticks, the same way it opens but slower, and open again over these. */
    private static final double BLINK_SHUT = 6, BLINK_OPEN = 3;
    /** When it blinks, seconds after it opened: every 3 to 6 seconds, the same every run. */
    private static final double[] BLINKS;

    static {
        java.util.Random random = new java.util.Random(0xB11C);
        double[] at = new double[16];
        double t = 0;
        for (int n = 0; n < at.length; n++) {
            t += 3 + random.nextDouble() * 3;
            at[n] = t;
        }
        BLINKS = at;
    }
    /** The end of the scene: the screen goes black from here. */
    public static final double END = 57;
    /** How far the side lies from the player as a wall, and how far beyond sight before it comes. */
    public static final double WALL_GAP = 12, BEYOND = 12;
    /** How far it slides back to bring its eye to the player. */
    public static final double SLIDE = 90;
    /**
     * Going off: its top speed (blocks a second) and how long it takes to reach it: fast enough that the whole of the
     * moray, 800 blocks, goes by and its tail's end passes the player some 16 seconds after it set off, before the
     * black (the owner, 2026-11-14: "is it really the moray? I don't see a tail"). It goes on straight, never drifting
     * aside: the body follows its head's way and the tail blocks come loose where the straight body's end would be.
     */
    public static final double LEAVE_SPEED = 54, LEAVE_RAMP = 6;

    /**
     * The creature swimming up (the first frame chosen by default since 2026-11-13): instead of lying beside the player
     * and sliding back, it comes head first along its way from out of the dark where the player looks, from
     * {@value #APPROACH_START} seconds over to {@link #SLIDE_END}, its head's tip {@value #APPROACH} blocks short of where
     * its eye comes level with the player, its side closing in from {@value #APPROACH_GAP} blocks farther than the
     * wall's gap by {@value #APPROACH_CLOSED} seconds, still in the dark, before its head's tip comes level with the
     * player: every slice of the body follows its head's way ({@link DepthSpine}), so the line it closes in on is the
     * one the long body and the tail go by along, and the tail's loose blocks come off where its end is drawn; it slows
     * to a stop with its eye on the player, then goes on the same way as before, the long body going by.
     */
    public static final double APPROACH_START = 10, APPROACH = 110, APPROACH_GAP = 14, APPROACH_CLOSED = 17;
    /**
     * When the way it swims up is chosen, from the way the player faces then: as late as it can be, a second and a half
     * before its hide first comes into sight (at the visibility of 48 it is 58 blocks off here and 48 at 17.6 seconds),
     * so that it comes out of the dark in front of where they look when it comes, wherever they looked before. From
     * here on it has a flank ({@link DepthAnchor}).
     */
    public static final double WAY_AT = 16;

    private DepthMotion() {
    }

    /**
     * How far the head's tip is along the creature's way from where it lies with its eye level with the player
     * (blocks), in the first frame {@code up} (swimming up) or the old one.
     */
    public static double along(double t, boolean up) {
        if (!up || t >= LEAVE_AT) {
            return headX(t, 0) - DepthBody.EYE_U;
        }
        return -APPROACH * (1 - smooth((t - APPROACH_START) / (SLIDE_END - APPROACH_START)));
    }

    /** How far the body's side lies from the player, in the first frame {@code up} or the old one. */
    public static double gap(double t, double vis, boolean up) {
        if (!up || t >= LEAVE_AT) {
            return gap(t, vis);
        }
        return WALL_GAP + APPROACH_GAP * (1 - smooth((t - APPROACH_START) / (APPROACH_CLOSED - APPROACH_START)));
    }

    /** The name of the part of the first frame {@code up} at {@code t}. */
    public static String phase(double t, boolean up) {
        if (!up || t >= SLIDE_END) {
            return phase(t);
        }
        return t < APPROACH_START ? "VOID" : "APPROACH";
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /** The world x of the head's tip. */
    public static double headX(double t, double px) {
        double atEye = px + DepthBody.EYE_U;
        if (t < LEAVE_AT) {
            return atEye + SLIDE * (1 - smooth((t - SLIDE_START) / (SLIDE_END - SLIDE_START)));
        }
        // Gathering speed smoothly (the speed itself eases in): the distance is the integral of that speed.
        double tau = t - LEAVE_AT, s = Math.min(1, tau / LEAVE_RAMP);
        double ramp = LEAVE_SPEED * LEAVE_RAMP * (s * s * s - s * s * s * s / 2);
        return atEye + ramp + LEAVE_SPEED * Math.max(0, tau - LEAVE_RAMP);
    }

    /** How far the body's side lies from the player across its length (blocks), {@code vis} the visibility in use. */
    public static double gap(double t, double vis) {
        if (t < DRIFT_END) {
            double far = vis + BEYOND;
            return far + (WALL_GAP - far) * smooth((t - VOID_END) / (DRIFT_END - VOID_END));
        }
        return WALL_GAP;
    }

    /** The world z of the body's axis: the side toward the player is {@link #gap} from them, swaying a little. */
    public static double axisZ(double t, double pz, double vis) {
        return pz + DepthBody.RADIUS + gap(t, vis) + 0.8 * Math.sin(2 * Math.PI * t / 13 + 0.4);
    }

    /** The world y of the body's axis: level with the player, rising and falling slowly by a block or so. */
    public static double axisY(double t, double py) {
        return py + 1.1 * Math.sin(2 * Math.PI * t / 11) + 0.5 * Math.sin(2 * Math.PI * t / 7.3 + 1);
    }

    /**
     * How far each lid has drawn back from the eye's middle line at {@code t} (blocks, in the middle of the eye; less
     * toward its corners): shut until, half a second before it opens, the crease quivers (the lids part by a fifth of a
     * block and close, twice, unevenly); then it snaps open over 3 ticks ({@link #OPENING}) and stays open, following
     * the player out of sight, blinking now and then (shut in 6 ticks, open in 3).
     */
    public static double eyeLid(double t) {
        double q = t - (OPEN_AT - QUIVER_SECONDS);
        if (t < OPEN_AT) {
            if (q < 0) {
                return 0;
            }
            double first = bump(q, 0.04, 0.18), second = 0.7 * bump(q, 0.27, 0.43);
            return QUIVER * Math.max(first, second);
        }
        double ticks = (t - OPEN_AT) * 20;
        double open;
        if (ticks >= OPENING.length - 1) {
            open = 1;
        } else {
            int k = (int) ticks;
            open = OPENING[k] + (OPENING[k + 1] - OPENING[k]) * (ticks - k);
        }
        for (double blink : BLINKS) {
            double b = ticks - (blink * 20 + OPENING.length);
            if (b >= 0 && b < BLINK_SHUT + BLINK_OPEN) {
                open *= b < BLINK_SHUT ? 1 - b / BLINK_SHUT : (b - BLINK_SHUT) / BLINK_OPEN;
            }
        }
        return LID_OPEN * open;
    }

    /** A soft bump from 0 up to 1 and back between {@code from} and {@code to}. */
    private static double bump(double x, double from, double to) {
        if (x <= from || x >= to) {
            return 0;
        }
        double s = Math.sin(Math.PI * (x - from) / (to - from));
        return s * s;
    }

    /** The name of the part of the scene at {@code t}, for the logs and the film's script. */
    public static String phase(double t) {
        if (t < VOID_END) return "VOID";
        if (t < DRIFT_END) return "DRIFT";
        if (t < SLIDE_START) return "WALL";
        if (t < SLIDE_END) return "SLIDE";
        if (t < OPEN_AT) return "STILL";
        if (t < LEAVE_AT) return "EYE";
        if (t < END) return "LEAVE";
        return "END";
    }
}
