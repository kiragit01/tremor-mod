package tremor.core.depth;

/**
 * Where the body of the Depth's creature ({@link DepthBody}) is at every moment of the scene, in seconds {@code t} since
 * the player came out of the black, round the place they arrived at {@code (px, py, pz)}. The body lies along the
 * world's x axis, its head toward +x (a cell at {@code u} lies at {@code x = headX - u}), on the +z side of the player.
 * <p>
 * The scene: for {@value #VOID_END} seconds nothing (the body lies just beyond sight); it drifts nearer until its side
 * is {@value #WALL_GAP} blocks from the player (a wall); after a while it slides back along its length, slowly, until
 * the eye near its head is level with the player, and stops; the eye opens and follows the player; then the body
 * gathers speed head first and goes off, drifting away as it passes, narrowing toward the tail, until the dark takes
 * it. Every move is eased in and out: nothing in it starts or stops at once, and it only slides, drifts and sways.
 */
public final class DepthMotion {
    public static final double VOID_END = 20, DRIFT_END = 30, SLIDE_START = 36, SLIDE_END = 50;
    public static final double OPEN_AT = 51, OPEN_SECONDS = 0.33, LEAVE_AT = 56.5, CLOSE_SECONDS = 0.8;
    /** The end of the scene: the screen goes black from here. */
    public static final double END = 77;
    /** How far the side lies from the player as a wall, and how far beyond sight before it comes. */
    public static final double WALL_GAP = 12, BEYOND = 12;
    /** How far it slides back to bring its eye to the player. */
    public static final double SLIDE = 90;
    /** Going off: its top speed (blocks a second), how long it takes to reach it, and how far it drifts aside meanwhile. */
    public static final double LEAVE_SPEED = 30, LEAVE_RAMP = 6, LEAVE_DRIFT = 70, LEAVE_DRIFT_SECONDS = 20;

    private DepthMotion() {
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
        return WALL_GAP + LEAVE_DRIFT * smooth((t - LEAVE_AT) / LEAVE_DRIFT_SECONDS);
    }

    /** The world z of the body's axis: the side toward the player is {@link #gap} from them, swaying a little. */
    public static double axisZ(double t, double pz, double vis) {
        return pz + DepthBody.RADIUS + gap(t, vis) + 0.8 * Math.sin(2 * Math.PI * t / 13 + 0.4);
    }

    /** The world y of the body's axis: level with the player, rising and falling slowly by a block or so. */
    public static double axisY(double t, double py) {
        return py + 1.1 * Math.sin(2 * Math.PI * t / 11) + 0.5 * Math.sin(2 * Math.PI * t / 7.3 + 1);
    }

    /** How far the eye is open, 0..1: suddenly (in a third of a second), and shut again as the body goes off. */
    public static double eyeOpen(double t) {
        if (t < OPEN_AT) {
            return 0;
        }
        double o = Math.min(1, (t - OPEN_AT) / OPEN_SECONDS);
        o = 1 - (1 - o) * (1 - o); // fast at first, settling
        double shut = smooth((t - LEAVE_AT - 1.0) / CLOSE_SECONDS);
        return o * (1 - shut);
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
