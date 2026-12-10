package tremor.core.lair;

/**
 * The breath of a main nest's tulip, its one tell: on the in-breath its petals clench into a bud and it listens; on the
 * out-breath they part at the top, the mouth its heart is seen through ({@code tremor.client.lair.NestTulip}). The same
 * on the server and every client from three numbers ({@link #breath}). Plain Java.
 */
public final class NestBreath {
    /**
     * The tulip breathes once in this many ticks (4.8 s) calm, its in-breath the first half ({@link #breath}); at its
     * nest's full anger {@link #QUICKER} times as fast again (some 2.8 s, the out-breath 1.4 s), between as angry as it
     * is. The lead to the owner, taken: «Злое гнездо дышит чаще, момент короче».
     */
    public static final double BREATH = 96, QUICKER = 0.7;

    private NestBreath() {
    }

    /** Where the breath of the tulip seeded {@code seed} stands at game time 0, its nest never angered: its own. */
    public static double start(long seed) {
        return (seed & 1023) / 1023.0 + 0.25;
    }

    /**
     * Where the breath of a tulip is at game time {@code now} (0..1: its in-breath from 0 to a half, its petals clenched
     * and listening; its out-breath from there, its mouth open), {@code from} at game time {@code at}, when its nest
     * was angered to {@code anger}: from then on it breathes the faster the angrier ({@link #QUICKER}), its anger falling
     * as {@link MainNest#anger} has it, so that the server and every client have the same breath from those three
     * numbers, and it goes on smoothly when its nest is angered anew (from where it stood then).
     */
    public static double breath(double from, long at, double anger, double now) {
        double t = now - at, held = Math.min(t, MainNest.QUIET);
        double falls = Math.max(0, Math.min(t - MainNest.QUIET, anger / MainNest.CALMS));
        double angry = anger * (held + falls) - MainNest.CALMS * falls * falls / 2; // its anger summed over the time since
        double b = from + (t + QUICKER * angry) / BREATH;
        return b - Math.floor(b);
    }
}
