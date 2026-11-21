package tremor.core.lair;

/**
 * The lair in the world closing behind its runner reads as an avalanche at their back (the owner, 2026-11-21), plain
 * Java: how hard the view shakes and how loud the rumble is by how near the closing's front is, how it all swells in
 * as the closing sets out and dies away once it stops, the layers of the rumble, and where the ceiling sheds its dust.
 * The closing itself (its pace, whom it catches) is {@code tremor.lair.WorldLairs}'. Every number provisional.
 */
public final class Avalanche {
    /**
     * The view shakes once the front is this near (blocks), the most with it this near: at the runner's back. Only
     * when it really closes in (a surge, a slip): a runner holding their lead feels nothing (the owner, 2026-11-21: no
     * shaking all the way); the rumble and the dust carry it the rest of the time.
     */
    public static final double SHAKE_FROM = 7, SHAKE_FULL = 1.5;
    /** The node taken, the whole place shudders once: this hard at most, and over about this long (s). */
    public static final double QUAKE = 0.75, QUAKE_SECONDS = 3;
    /** The rumble is heard from this far off the front (blocks), the louder the nearer. */
    public static final double HEARD_FROM = 28;
    /** It all swells in over this long as the closing sets out, and dies away over this long once it stops (s). */
    public static final double EASE_IN = 0.8, EASE_OUT = 2.0;
    /** Dust of the ceiling falls between the front and the runner this thick, the more the nearer the front. */
    public static final double DUST_CROWD = 1.7;

    /** The layers of the rumble, each a clip of the mod's own started again and again at uneven gaps. */
    public enum Layer {
        /** The rock's low rumble (a clip of 4.6 s): under it all, two or three at once. */
        RUMBLE(20, 26, 0.5, 0.7, 0.95),
        /** Rock cracking (3 s): now and then. */
        CRACK(34, 56, 0.5, 0.65, 0.7),
        /** A heavy thump of the ground (2 s): uneven, never a beat. */
        THUMP(14, 30, 0.55, 0.8, 0.8);

        /** Ticks to the next one: at least this and up to this many more by chance. */
        public final int least, more;
        /** Its pitch from this low to this high, by chance; its share of the loudness. */
        public final double low, high, volume;

        Layer(int least, int more, double low, double high, double volume) {
            this.least = least;
            this.more = more;
            this.low = low;
            this.high = high;
            this.volume = volume;
        }

        /** Ticks to the next one, by chance {@code r} (0 to 1). */
        public int gap(double r) {
            return least + (int) (more * r);
        }

        /** Its pitch, by chance {@code r} (0 to 1). */
        public float pitch(double r) {
            return (float) (low + (high - low) * r);
        }
    }

    private Avalanche() {
    }

    /** How hard the view shakes with the front {@code distance} off (blocks): 0 from SHAKE_FROM, 1 at SHAKE_FULL. */
    public static double shake(double distance) {
        return smooth((SHAKE_FROM - distance) / (SHAKE_FROM - SHAKE_FULL));
    }

    /** How hard the view shakes {@code seconds} after the node is taken: up at once, dying away over a few seconds. */
    public static double quake(double seconds) {
        return QUAKE * smooth(seconds / 0.25) * (1 - smooth((seconds - 0.5) / (QUAKE_SECONDS - 0.5)));
    }

    /** How loud the rumble is with the front {@code distance} off (blocks): 1 at it, nothing from HEARD_FROM. */
    public static double loudness(double distance) {
        return Math.max(0, Math.min(1, 1 - distance / HEARD_FROM));
    }

    /**
     * The swell ({@code shown}, 0 to 1) a step of {@code seconds} on toward {@code aim}: evenly up over EASE_IN, down
     * over EASE_OUT, never past it. What it drives takes it through {@link #smooth}: easing in and out.
     */
    public static double ease(double shown, double aim, double seconds) {
        return aim > shown ? Math.min(aim, shown + seconds / EASE_IN) : Math.max(aim, shown - seconds / EASE_OUT);
    }

    /**
     * A point of the way (as the closing counts it) where dust falls, by chance {@code r} (0 to 1): between the front
     * and the runner's point {@code at}, the thicker the nearer the front; at the front if the runner is not ahead.
     */
    public static double dust(double front, double at, double r) {
        return front + Math.max(0, at - front) * Math.pow(r, DUST_CROWD);
    }

    /** 0 below 0, 1 above 1, smooth between. */
    public static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }
}
