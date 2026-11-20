package tremor.core.depth;

/**
 * Decompression sickness, why nobody swims up out of the Depth (the owner's pick, 2026-11-15: "хорошая идея прям").
 * The body is at peace with the depth it has been at: it follows the swimmer down at once and up only at
 * {@value #SAFE_RISE} blocks a second, and never past {@value #SAFE_ABOVE} blocks over the highest the route goes.
 * The farther the swimmer is above that peace ({@link #excess}), rising too fast or too high, the sicker
 * ({@link #sickness}): the edges of the view darken, the ears ring, the heart pounds, and once it is whole it hurts.
 * All of that is on the swimmer's own client but the hurt; one who goes on up past {@link DepthLunge#CEILING} over the
 * route is out of bounds and taken from below. Plain Java: the server and the client each keep one, from the same
 * heights, a step a tick.
 */
public final class DepthBends {
    /** How fast the body comes to terms with a rise (blocks a second): following the route never outruns it. */
    public static final double SAFE_RISE = 1.0;
    /** It never comes to terms with more than this over the route's highest point (blocks). */
    public static final double SAFE_ABOVE = 8;
    /** Blocks over the depth it is at peace with at which the sickness begins, and at which it is whole and hurts. */
    public static final double FROM = 5, FULL = 15;

    /**
     * Under a shelter (blocks sideways of its pocket, and from its air down): rising into it to breathe is at peace,
     * the route's own breaths never set the sickness off.
     */
    public static final double SHELTER_WIDE = 5, SHELTER_UNDER = 16;

    private double peace = Double.NaN, excess;

    /** One tick, the swimmer's middle at {@code y}, the route's highest point at {@code top}. */
    public void step(double y, double top) {
        step(y, top, false);
    }

    /** {@link #step(double, double)}; {@code sheltered}: in or under a shelter's air ({@link #sheltered}). */
    public void step(double y, double top, boolean sheltered) {
        peace = Double.isNaN(peace) || y < peace || sheltered ? y : Math.min(y, peace + SAFE_RISE / 20);
        peace = Math.min(peace, top + SAFE_ABOVE);
        excess = y - peace;
    }

    /** At peace again wherever the swimmer is next (out of the open water: the tunnels, another run). */
    public void reset() {
        peace = Double.NaN;
        excess = 0;
    }

    /** Blocks the swimmer is above the depth the body is at peace with. */
    public double excess() {
        return excess;
    }

    /** How sick: 0 well, 1 whole (it hurts). */
    public double sickness() {
        return Math.max(0, Math.min(1, (excess - FROM) / (FULL - FROM)));
    }

    /** Whether {@code x, y, z} is in or under the air pocket of one of the route's shelters ({@link #SHELTER_WIDE}). */
    public static boolean sheltered(DepthRoute route, double x, double y, double z) {
        for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
            double px = Math.floor(route.x(i)) + DepthShelter.POCKET_X, py = Math.floor(route.y(i)) + DepthShelter.POCKET_Y,
                    pz = Math.floor(route.z(i)) + DepthShelter.POCKET_Z;
            if (y <= py + 1.5 && y >= py - SHELTER_UNDER && Math.hypot(x - px, z - pz) <= SHELTER_WIDE) {
                return true;
            }
        }
        return false;
    }

    /** The highest point of a route (its y). */
    public static double top(DepthRoute route) {
        double top = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < route.count(); i++) {
            top = Math.max(top, route.y(i));
        }
        return top;
    }
}
