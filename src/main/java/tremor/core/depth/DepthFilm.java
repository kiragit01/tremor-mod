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
    /**
     * The creature drawn as it was before its renderer's frame-time pass: every face and every copy of it, those the
     * camera cannot see too, and the light looked up block by block; and a world lair's web at rest drawn on the CPU
     * every frame, as before it was kept on the GPU. For shots that show the picture is the same either way (the
     * autotest's {@code whole}).
     */
    public static volatile boolean whole;

    private DepthFilm() {
    }
}
