package tremor.core.depth;

/**
 * The first meeting's stop of time, as rules (the server's {@code tremor.depth.Depth#firstMeeting}, the client's
 * {@code tremor.client.depth.DepthStop}): how its pace eases, and how far the view turns while it stands.
 */
public final class DepthStill {
    private DepthStill() {
    }

    /** The pace of time when it has come {@code stop} (0..1) of the way to standing: 1 as ever, 0 still, eased. */
    public static double pace(double stop) {
        double x = Math.max(0, Math.min(1, stop));
        return 1 - x * x * (3 - 2 * x);
    }

    /**
     * The view's offset from the middle of a cone {@code cone} degrees wide each way {@code (yaw, pitch)}, turned by
     * {@code (dYaw, dPitch)}: inward freely, outward braking softly, so that it nears the edge and never passes it (as
     * {@code cone * tanh}); the offset stays put when nothing turns it.
     */
    public static double[] brake(double yaw, double pitch, double dYaw, double dPitch, double cone) {
        double r = Math.hypot(yaw, pitch), ty = yaw + dYaw, tp = pitch + dPitch, tr = Math.hypot(ty, tp);
        if (tr <= r || tr < 1e-9) {
            return new double[]{ty, tp};
        }
        double from = Math.min(r / cone, 0.999999);
        double to = Math.max(r, cone * Math.tanh(atanh(from) + (tr - r) / cone));
        return new double[]{ty / tr * to, tp / tr * to};
    }

    private static double atanh(double x) {
        return 0.5 * Math.log((1 + x) / (1 - x));
    }
}
