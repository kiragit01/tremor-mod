package tremor.client.hollow;

/** When the client tells the server that the hollow is drawn round the player ({@link ClientHollow#onClientTick}). */
final class HollowArrival {
    /** After this long in the level (ticks) the loading screen and the mesher no longer hold the word back... */
    static final int EASE_TICKS = 60;
    /** ...and after this long only the chunks round the player do. */
    static final int LAST_TICKS = 160;

    private HollowArrival() {
    }

    /**
     * Whether the hollow counts as drawn round the player, {@code waited} ticks into its level: the 9 chunks round in,
     * its own section meshed, the loading screen gone and the mesher idle; after {@link #EASE_TICKS} the loading screen
     * and the mesher are let go, after {@link #LAST_TICKS} the own section too. A 30 s black screen on entering was seen
     * once (fleshcut's run 20261127-102418: the world was drawn 5 s in, no word went) and never caught again.
     */
    // shortcut: the cause of that black screen is unknown, so whatever held it, the screen comes back within 3-8 s; the
    // "not drawn" warning of ClientHollow names what was missing: fix the cause once a log shows it.
    static boolean drawn(int waited, boolean loading, boolean own, boolean idle, int round) {
        return round == 9 && (waited >= LAST_TICKS || own && (waited >= EASE_TICKS || !loading && idle));
    }
}
