package tremor.core.depth;

/**
 * A film's tools for the Depth, set by {@code /tremor depth film} and read by the client in the same game (single
 * player only: the integrated server and the client share these fields). Off unless a script turns them on, so a
 * player never sees them.
 */
public final class DepthFilm {
    /**
     * A free camera: where it hangs from the player, in their facing's frame (blocks to their right, up from their
     * eyes, behind them), looking at their eyes; null for the player's own view.
     */
    public static volatile double[] camera;
    /** The least block light the creature's blocks are drawn at, so a take shows its shape in the dark; 0 none. */
    public static volatile int light;

    private DepthFilm() {
    }
}
