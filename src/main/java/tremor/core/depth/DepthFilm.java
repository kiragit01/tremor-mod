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
     * every frame, as before it was kept on the GPU; and each vertex of the vine's beat put through the game's builder,
     * as before its frame-time pass; and the oil in the tunnels, every copy over its body (those outside the view too);
     * and the route's first shelter made out of the world anew every frame; and the hollow's parts with every face of
     * their blocks handed on and the rectangles of their flat texels worked out anew every frame. For shots that show the
     * picture is the same either way (the autotest's {@code whole}).
     */
    public static volatile boolean whole;
    /**
     * Whether the client counts the creature's pops (copies coming or going where they could be seen, logged as
     * "depth pops"), for the films' checks: on in an autotest unless its script turns it off
     * ({@code /tremor depth film pops off}), never in play, where it was a frame's work for nothing and kept the
     * hide within its reach from being left out where the camera cannot see it.
     */
    public static volatile boolean pops = !System.getProperty("tremor.autotest", "").isBlank();
    /**
     * For two runs' frames to be compared one for one ({@code /tremor depth film clock <tick>|off}, {@code snow on|off}):
     * the game tick the eaten hide's blocks are chosen by instead of the world's (-1: the world's), and whether the
     * marine snow falls (its specks are random).
     */
    public static volatile long clock = -1;
    public static volatile boolean snow = true;
    /**
     * A bench's maw (a script's {@code probe maw-<size>}): drawn this many times the old opening, 1 to 3, instead of
     * the creature's own (twice it), or none at all (0), to measure what it costs; -1: the creature's own.
     */
    public static volatile double maw = -1;

    private DepthFilm() {
    }
}
