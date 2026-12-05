package tremor.core.depth;

import java.util.Map;

/**
 * What the ultraviolet's beam falls on, in the tunnels' cells: the same rule the server applies with the world's blocks,
 * here over {@link DepthTunnels#cells} so that the simulated runs light only what a player could see. Points are in
 * cells (fractional); {@code look} is a unit vector.
 */
public final class DepthSight {
    /** How far along the view the beam pushes the oil, and the half angle of its narrow cone (degrees). */
    public static final double REACH = 10, CONE = 12;
    /** Just past its reach the beam still holds the oil where it is. */
    public static final double EDGE = 1.5;
    /** A point counts as seen if the line to it meets no rock until this close to it (the oil's own cell). */
    public static final double SLACK = 0.6;

    private DepthSight() {
    }

    /** Whether {@code at} lies in the beam's cone within {@code reach}, whatever stands between. */
    public static boolean inBeam(double[] eye, double[] look, double[] at, double reach) {
        double dx = at[0] - eye[0], dy = at[1] - eye[1], dz = at[2] - eye[2];
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double along = dx * look[0] + dy * look[1] + dz * look[2];
        double ox = dx - look[0] * along, oy = dy - look[1] * along, oz = dz - look[2] * along;
        double off = Math.sqrt(ox * ox + oy * oy + oz * oz);
        // A narrow cone, but never narrower than the beam's own width close by (a block and a half across).
        return d <= reach && along > 0 && off <= Math.max(along * Math.tan(Math.toRadians(CONE)), 0.75);
    }

    /** Whether the line from {@code eye} to {@code at} runs through open cells until {@link #SLACK} short of it. */
    public static boolean clear(Map<Long, Integer> cells, double[] eye, double[] at) {
        double dx = at[0] - eye[0], dy = at[1] - eye[1], dz = at[2] - eye[2];
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        for (double s = 0; s < d - SLACK; s += 0.05) {
            double f = s / d;
            long c = DepthTunnels.key((int) Math.floor(eye[0] + dx * f), (int) Math.floor(eye[1] + dy * f),
                    (int) Math.floor(eye[2] + dz * f));
            if (!DepthTunnels.open(cells.getOrDefault(c, -1))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether the beam lights a bar: any cell it fills, or any cell of the crossing it shuts, empty or not (the middle of
     * the cell in the cone, the line to it clear).
     */
    public static boolean lights(Map<Long, Integer> cells, DepthBar bar, double[] eye, double[] look) {
        java.util.Set<Long> all = new java.util.LinkedHashSet<>(bar.passage());
        all.addAll(bar.filled());
        for (long c : all) {
            double[] at = middle(c);
            if (inBeam(eye, look, at, REACH + EDGE) && clear(cells, eye, at)) {
                return true;
            }
        }
        return false;
    }

    public static double[] middle(long c) {
        return new double[]{DepthTunnels.a(c) + 0.5, DepthTunnels.b(c) + 0.5, DepthTunnels.k(c) + 0.5};
    }
}
