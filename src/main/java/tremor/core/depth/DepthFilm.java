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
    /**
     * Whether the client counts the creature's pops (copies coming or going where they could be seen, logged as
     * "depth pops"), for the films' checks: on in an autotest unless its script turns it off
     * ({@code /tremor depth film pops off}), never in play, where it was a frame's work for nothing and kept the
     * hide within its reach from being left out where the camera cannot see it.
     */
    public static volatile boolean pops = !System.getProperty("tremor.autotest", "").isBlank();

    private DepthFilm() {
    }
}
