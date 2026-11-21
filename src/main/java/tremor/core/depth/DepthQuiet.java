package tremor.core.depth;

import java.util.Random;

/**
 * The Depth's quiet stretches and the small things that happen in them now and then. The owner (2026-11-15): in places
 * nothing happens for a long while; it builds dread, but in time it will surely bore, and events in the quiet stretches
 * "must be added". The quiet stretches are where nothing is scripted ({@link #quiet}): the first frame's dark before
 * the creature comes, clear of its far call, and in play the route before the creature sets off after the player. In
 * them, at random and never often ({@link Clock}), one of the {@link Kind}s. The client plays them
 * ({@code tremor.client.render.DepthQuietRenderer}); none of it is the server's.
 * <p>
 * The owner (2026-11-19) threw out the far pictures (the eye, the silhouette, the mass below) and the bubbles: the
 * events are to be "around the player". So the four added last draw no far thing at all and are made of what the
 * scene already has: the vast thing is told only by what it does to the lights, the snow and the small life near the
 * swimmer.
 */
public final class DepthQuiet {
    /**
     * A distant call; a vast mass passing far below; bubbles rising from below; a route lantern faltering; debris
     * sinking past; a dim eye far off opening and closing; another creature as huge as this one, seen for an instant
     * against a flare of plankton far behind it. Then the four round the player: the first shelter's far lights
     * hidden one after another and shown again, as by something vast passing in front of them; small pale fish
     * fleeing past the swimmer, all one way; a current streaming the marine snow hard one way past them; one small
     * fish alone that comes to the swimmer's lamp, keeps in its light, and is suddenly gone.
     */
    public enum Kind { CALL, MASS, BUBBLES, FALTER, DEBRIS, EYE, SILHOUETTE, HIDDEN, FLEE, CURRENT, VISITOR }

    /**
     * How often each is drawn, by the kinds' order; the far eye, the silhouette, the mass below, the bubbles and the hidden lights are off
     * (the owner, 2026-11-19: they look very bad), still played by /tremor depth film event; the debris he is unsure
     * of, so it comes up least; the current is the faintest of the four round the swimmer, so it comes up less than
     * the other three.
     */
    private static final int[] WEIGHT = {3, 0, 0, 2, 1, 0, 0, 0, 3, 2, 3}; // the hidden lights off too (the owner, 2026-11-21)
    /** How long each lasts (seconds), by the kinds' order: none begins unless the stretch stays quiet to its end. */
    public static final double[] LASTS = {6, 14, 6, 3, 12, 5, 5, 9.5, 9, 9, 9};
    /** Out of the black this long before anything (seconds). */
    static final double SETTLE = 4;
    /** The first frame's call from the dark at 14 seconds ({@code TrialSoundscape}): nothing from here to there. */
    static final double CALL_FROM = 10, CALL_TO = 18;
    /**
     * Swimming up, the creature comes into sight at about 37.6 seconds at the visibility of 48 (as {@link DepthMotion}
     * has it): quiet until here. The old first frame's body drifts in from its {@link DepthMotion#VOID_END}.
     */
    static final double UP_QUIET_TO = 34;
    /** In play the route comes out of the dark over 3 seconds after the first frame: quiet from this long after it. */
    static final double ROUTE_AFTER = 5;
    /** The first of a stretch this long after it opened, the next this long after the last one ended (at random). */
    static final double FIRST_MIN = 2, FIRST_MAX = 6, GAP_MIN = 12, GAP_MAX = 28;

    /** The far creatures' coarse copy of the body: cells this many blocks on a side, this many either way across. */
    public static final int CELL = 24, SPAN = 12;
    /** Each face's unit step in the body's (u, v, w), as {@link DepthBody}'s open bits' order. */
    public static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};

    /**
     * A kind asked for by {@code /tremor depth film event} and read by the client in the same game (single player: the
     * integrated server and the client share it, as {@link DepthFilm}'s fields), played at once whatever the stretch;
     * -1: none.
     */
    public static volatile int forced = -1;
    /**
     * Whether the kind asked for is played as the clock would play it now ({@code ... event <name> natural}: from
     * where the stretch has it come, and only while it is quiet), not in front of the swimmer whatever the stretch.
     */
    public static volatile boolean forcedNatural;

    private DepthQuiet() {
    }

    /**
     * Whether nothing scripted happens at {@code t} seconds into the scene: in the first frame {@code up} (the creature
     * swimming up) or the old one, then in {@code play} on the route; never while {@code busy} (the creature hunting or
     * coming up from below, the tunnels).
     */
    public static boolean quiet(double t, boolean up, boolean play, boolean busy) {
        if (busy || !(t >= SETTLE)) {
            return false;
        }
        if (t < DepthMotion.END) {
            return t <= (up ? UP_QUIET_TO : DepthMotion.VOID_END) && (t <= CALL_FROM || t >= CALL_TO);
        }
        return play && t >= DepthMotion.END + ROUTE_AFTER;
    }

    /**
     * Whether {@code kind} may begin at {@code t}: quiet to its end; a call only after the first frame (it has its own),
     * a lantern only where the route's are drawn ({@code lanterns}), the lights hidden only while the first shelter's
     * stand far off before the swimmer's eyes ({@code far}), the visitor only where the swimmer's lamp gives it a
     * light to come to ({@code lit}).
     */
    static boolean fits(int kind, double t, boolean up, boolean play, boolean busy, boolean lanterns, boolean far,
                        boolean lit) {
        if (kind == Kind.FALTER.ordinal() && !lanterns || kind == Kind.CALL.ordinal() && t < DepthMotion.END
                || kind == Kind.HIDDEN.ordinal() && !far || kind == Kind.VISITOR.ordinal() && !lit) {
            return false;
        }
        double end = t + LASTS[kind];
        for (double s = t; s < end; s += 0.5) {
            if (!quiet(s, up, play, busy)) {
                return false;
            }
        }
        return quiet(end, up, play, busy);
    }

    /** When the next event is due in a run, and which it is. */
    public static final class Clock {
        private final Random random;
        private double next = Double.NEGATIVE_INFINITY;
        private boolean open;
        private int last = -1;

        public Clock(long seed) {
            random = new Random(seed);
        }

        /**
         * The kind to begin now, at {@code t} seconds into the scene, or -1: a quiet stretch's first is due some seconds
         * after it opens, the next well after the last has ended; one that fits ({@link #fits}) is drawn by the
         * weights, never the same kind twice running.
         */
        public int tick(double t, boolean up, boolean play, boolean busy, boolean lanterns, boolean far, boolean lit) {
            if (!quiet(t, up, play, busy)) {
                open = false;
                return -1;
            }
            if (!open) {
                open = true;
                next = Math.max(next, t + between(FIRST_MIN, FIRST_MAX));
            }
            if (t < next) {
                return -1;
            }
            int[] weight = new int[WEIGHT.length];
            int total = 0;
            for (int k = 0; k < weight.length; k++) {
                if (k != last && fits(k, t, up, play, busy, lanterns, far, lit)) {
                    weight[k] = WEIGHT[k];
                    total += WEIGHT[k];
                }
            }
            if (total == 0) {
                return -1;
            }
            int pick = random.nextInt(total), k = 0;
            while (pick >= weight[k]) {
                pick -= weight[k++];
            }
            last = k;
            next = t + LASTS[k] + between(GAP_MIN, GAP_MAX);
            return k;
        }

        private double between(double from, double to) {
            return from + (to - from) * random.nextDouble();
        }
    }

    /**
     * The faces of the body's coarse copy for the far creatures ({@link DepthBody} in cells of {@link #CELL}), each
     * packed by {@link #pack}: a cell is in where the surface passes within a third of a cell of its middle, so the thin
     * tail's end is kept. Worked out once (some tens of milliseconds), away from the render thread.
     */
    public static int[] coarse() {
        int n = (int) Math.ceil(DepthBody.LENGTH / (double) CELL), side = 2 * SPAN;
        boolean[] in = new boolean[n * side * side];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < side; j++) {
                for (int k = 0; k < side; k++) {
                    in[(i * side + j) * side + k] = DepthBody.outside((i + 0.5) * CELL, (j - SPAN + 0.5) * CELL,
                            (k - SPAN + 0.5) * CELL) < CELL / 3.0;
                }
            }
        }
        int[] faces = new int[1024];
        int count = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < side; j++) {
                for (int k = 0; k < side; k++) {
                    if (!in[(i * side + j) * side + k]) {
                        continue;
                    }
                    for (int d = 0; d < 6; d++) {
                        int a = i + STEP[d][0], b = j + STEP[d][1], c = k + STEP[d][2];
                        if (a >= 0 && a < n && b >= 0 && b < side && c >= 0 && c < side && in[(a * side + b) * side + c]) {
                            continue;
                        }
                        if (count == faces.length) {
                            faces = java.util.Arrays.copyOf(faces, count * 2);
                        }
                        faces[count++] = pack(i, j, k, d);
                    }
                }
            }
        }
        return java.util.Arrays.copyOf(faces, count);
    }

    /** A coarse face: its cell along ({@code i}), up ({@code j}) and across ({@code k}, both from 0) and its side. */
    public static int pack(int i, int j, int k, int d) {
        return i | j << 6 | k << 12 | d << 18;
    }
}
