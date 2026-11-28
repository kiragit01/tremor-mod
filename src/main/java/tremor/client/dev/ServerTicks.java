package tremor.client.dev;

import net.minecraftforge.event.TickEvent;

/**
 * The integrated server's whole ticks for the bench ({@link FrameBench}): from the first listener of a tick's start to
 * the last of its end. The game's own record of a tick (getTickTimesNanos) ends before its Post event, where most of
 * the mod's server work runs (the trial's scenes among it), and a bench read from it missed that work. Kept for the
 * last {@value #KEPT} ticks; written on the server thread, read on the client's.
 */
final class ServerTicks {
    static final int KEPT = 4096;
    private static final long[] TIMES = new long[KEPT];
    private static long started;
    private static int ended;

    private ServerTicks() {
    }

    /** The first listener of a tick's start (highest priority). */
    static void onStart(TickEvent.ServerTickEvent tick) {
        if (tick.phase == TickEvent.Phase.START) {
            started = System.nanoTime();
        }
    }

    /** The last listener of a tick's end (lowest priority). */
    static void onEnd(TickEvent.ServerTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        long took = System.nanoTime() - started;
        synchronized (TIMES) {
            TIMES[ended++ % KEPT] = took;
        }
    }

    /** How many ticks have ended so far. */
    static int ended() {
        synchronized (TIMES) {
            return ended;
        }
    }

    /** How long tick {@code n} took (counted from 0; the last {@value #KEPT} only), nanoseconds. */
    static long took(int n) {
        synchronized (TIMES) {
            return TIMES[n % KEPT];
        }
    }
}
