package tremor.core.shape;

/**
 * The hole in the middle of the wasteland's pool of oil, under the light, as the server opens it: a ragged funnel,
 * never a shaft (the owner: an even square tube in the middle of the lake, against the rule that nothing the mod makes
 * is neat). Wide and torn at the rim, its walls come down in uneven steps whose lobes and notches turn as they go
 * down, narrowing to a throat that wanders on down into the dark. Pure math.
 */
public final class AbyssFunnel {
    /** The rim's radius and the throat's (blocks), and how deep it narrows from the one to the other. */
    public static final double RIM = 7, THROAT = 2.8, DEPTH = 14;
    /** How far its lobes and notches reach in and out at the rim, and down in the throat (blocks). */
    static final double RIM_TEAR = 2.2, THROAT_TEAR = 0.7;
    /** How far the axis wanders from straight down under the funnel (blocks). */
    static final double WANDER = 0.7;
    /** Nothing it opens lies further than this from the hole (blocks). */
    public static final double REACH = RIM + RIM_TEAR + 0.6;

    private AbyssFunnel() {
    }

    /**
     * How many cells down from the plain's top the column {@code dx, dz} from the hole is open, the top cell counted: 0
     * for one it leaves shut, never more than {@code deepest}. Open from the top down with no shut cell between, so
     * what runs over the rim falls freely. {@code fray} (0..1, the column's own) frays the walls' steps cell by cell.
     */
    public static int depth(int dx, int dz, double phase, double fray, int deepest) {
        int d = 0;
        while (d < deepest && open(dx, dz, d, phase, fray)) {
            d++;
        }
        return d;
    }

    /** Whether the cell {@code d} under the plain's top of the column {@code dx, dz} is open. */
    static boolean open(int dx, int dz, int d, double phase, double fray) {
        double down = Math.min(1, d / DEPTH), k = 1 - down;
        double ox = dx - WANDER * down * Math.sin(d * 0.21 + phase), oz = dz - WANDER * down * Math.cos(d * 0.17 + phase * 1.3);
        double wide = THROAT + (RIM - THROAT) * k * k;
        // Lobes and notches turning as it goes down, deepest at the rim; each cell of the steps frayed on its own.
        double tear = (THROAT_TEAR + (RIM_TEAR - THROAT_TEAR) * k)
                * PoolEdge.ragged(Math.atan2(oz, ox) + d * 0.25, phase + 3 + d * 0.07, 1.7) + (fray - 0.5) * 1.2 * k;
        return Math.hypot(ox, oz) <= wide + tear;
    }
}
