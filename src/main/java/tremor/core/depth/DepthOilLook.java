package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * The oil creature's looks the owner chooses among ({@code /tremor depth oil eyes <name>} and {@code /tremor depth oil
 * glint <name>}), and the rules of the new ones, kept here so that they can be tested: when its two eyes blink, how it
 * reaches for the player in the dark and snatches its fingers back from their light, and which way the wetness on a
 * face of it creeps. Lengths are blocks, times seconds.
 */
public final class DepthOilLook {
    /**
     * Its eyes: {@code old}, the two wandering dots as they were; {@code none}; {@code two}, a pair that reads as eyes
     * (two pale squares side by side on a head that turns to the player, blinking together); {@code reach}, none, but
     * it knows where the player's light is ({@link Reach}).
     */
    public static final String[] EYES = {"old", "none", "two", "reach"};
    public static final int EYES_OLD = 0, EYES_NONE = 1, EYES_TWO = 2, EYES_REACH = 3;
    /**
     * The light on it: {@code old}, the specks scattered anew five times a second and the violet noise under the
     * ultraviolet; {@code none}, pure black whatever the light; {@code wet}, its own faces catching the world's light.
     */
    public static final String[] GLINTS = {"old", "none", "wet"};
    public static final int GLINT_OLD = 0, GLINT_NONE = 1, GLINT_WET = 2;
    /** What a run shows unless another is asked for: no eyes and no glint, the owner's own leaning. */
    public static final int DEFAULT_EYES = EYES_NONE, DEFAULT_GLINT = GLINT_NONE;

    private DepthOilLook() {
    }

    /** Both looks as the one byte the client is told. */
    public static byte pack(int eyes, int glint) {
        return (byte) (eyes | glint << 4);
    }

    public static int eyes(byte look) {
        return look & 15;
    }

    public static int glint(byte look) {
        return look >> 4 & 15;
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    // ---- the two eyes ----

    /**
     * How far open the two eyes are at {@code seconds} of game time, 0 shut to 1 open: they blink together, at uneven
     * times some five seconds apart, the lids closing and opening over a quarter of a second in all (never gone at
     * once).
     */
    public static double lids(double seconds) {
        double period = 5.3, cycle = Math.floor(seconds / period), since = seconds - cycle * period
                - (0.6 + (period - 1.4) * DepthLook.unit((int) cycle, 7, 0, 41));
        if (since < 0 || since > 0.26) {
            return 1;
        }
        return since < 0.08 ? 1 - smooth(since / 0.08) : since < 0.14 ? 0 : smooth((since - 0.14) / 0.12);
    }

    // ---- reaching without eyes ----

    /**
     * The eyeless look's fingers. In the dark it reaches for the player: thin fingers of oil creep out of its front
     * along the way's corners and walls, each at its own pace to its own length, never nearer the player than
     * {@value #KEEP}. When the player's lamp finds it (its front or a fingertip in the beam) it takes
     * {@value #NOTICE} of a second to notice, then snatches them all back and keeps them in for {@value #STARTLE}; while
     * the light stays on it, it only tries the light: one finger or another creeps a little way out, slowly, and is
     * snatched back. Once the light has left it waits a moment and reaches again, from other places. Under the
     * ultraviolet nothing of it comes out at all. Whatever goes back eases back: nothing is gone within a frame.
     */
    public static final class Reach {
        public static final int FINGERS = 4;
        public static final double NOTICE = 0.15, STARTLE = 0.6, KEEP = 1.6;
        /** How far a finger tries the light, how fast it creeps out while lit, and the snatch's time constant. */
        public static final double PROBE = 1.1, PROBE_SPEED = 0.35, BACK = 0.07;
        private final double[] length = new double[FINGERS];
        private final int[] episode = new int[FINGERS];
        private final boolean[] out = new boolean[FINGERS];
        private double lit, dark = 99;

        /**
         * One step of {@code dt}: {@code inLight} whether the lamp's beam is on its front or a fingertip, {@code seared}
         * whether the ultraviolet holds it, {@code room} how far ahead of its front the fingers may come.
         */
        public void step(double dt, double seconds, boolean inLight, boolean seared, double room) {
            lit = inLight ? lit + dt : 0;
            dark = inLight ? 0 : dark + dt;
            for (int k = 0; k < FINGERS; k++) {
                double want;
                if (seared || inLight && lit >= NOTICE && lit < NOTICE + STARTLE) {
                    want = 0;
                } else if (inLight && lit >= NOTICE) {
                    want = PROBE * probe(k, seconds);
                } else if (!inLight && dark >= pause(k, episode[k])) {
                    want = full(k, episode[k]) * (0.92 + 0.08 * Math.sin(seconds * 1.7 + k * 2.1));
                } else {
                    want = length[k]; // it has not noticed the light yet, or the light has only just left
                }
                want = Math.max(0, Math.min(room, want));
                if (want > length[k]) {
                    length[k] = Math.min(want, length[k] + dt * (inLight ? PROBE_SPEED : speed(k, episode[k])));
                } else {
                    length[k] += (want - length[k]) * (1 - Math.exp(-dt / BACK));
                    if (length[k] - want < 0.01) {
                        length[k] = want;
                    }
                }
                out[k] |= length[k] > 0.15;
                if (out[k] && length[k] < 0.02) {
                    // All the way back in: the next time it comes out somewhere else.
                    out[k] = false;
                    episode[k]++;
                }
            }
        }

        public double length(int k) {
            return length[k];
        }

        /** How many times finger {@code k} has been out and back: each time it lies in another place. */
        public int episode(int k) {
            return episode[k];
        }
    }

    /**
     * How far out (0..1 of {@link Reach#PROBE}) finger {@code k} tries the light at {@code seconds}: out for the first
     * part of a period of its own, then in; a third of its periods it does not come out at all, so that mostly one or
     * two are out and never all in step.
     */
    static double probe(int k, double seconds) {
        double x = seconds / (3.4 + 0.9 * k) + 0.37 * k, cycle = Math.floor(x);
        boolean sits = DepthLook.unit((int) cycle, k, 4, 58) < 0.35;
        return sits || x - cycle > 0.62 ? 0 : 0.45 + 0.55 * DepthLook.unit((int) cycle, k, 3, 57);
    }

    private static double full(int k, int episode) {
        return 1.6 + 1.8 * DepthLook.unit(episode, k, 5, 59);
    }

    private static double speed(int k, int episode) {
        return 0.7 + 0.8 * DepthLook.unit(episode, k, 6, 60);
    }

    private static double pause(int k, int episode) {
        return 0.25 + 0.6 * DepthLook.unit(episode, k, 7, 61);
    }

    /** A finger's thickness at its tip and at its root (it thickens by {@value #TAPER} a block from the tip back). */
    public static final double TIP = 2 / 16.0, ROOT = 6 / 16.0, TAPER = 0.085;
    /** How far ahead of the head's middle a finger begins (inside its front), and the way's half width. */
    public static final double BASE = 0.3, HALF = 0.5;

    /**
     * The cubes of finger {@code k} in its {@code episode}, {@code length} long: for each, how far ahead of the head's
     * middle it lies, how far across and up from the way's middle, and its size. It lies along one of the eight places
     * round the way (a corner or the middle of a wall, another each episode), against the rock, thin at the tip and
     * thicker toward its root, a mid-wall one wavering a little; its last stretch curls in toward the way's middle,
     * where the player is.
     */
    public static List<double[]> finger(int k, int episode, double length, double seconds) {
        List<double[]> cubes = new ArrayList<>();
        int slot = Math.floorMod(2 * k + (int) (3 * DepthLook.unit(episode, k, 8, 62)), 8);
        double angle = slot * Math.PI / 4;
        int ca = (int) Math.round(Math.cos(angle) * 1.2), cb = (int) Math.round(Math.sin(angle) * 1.2);
        double phase = 6.28 * DepthLook.unit(episode, k, 9, 63);
        for (double s = 0; s < length; ) {
            double size = Math.min(ROOT, TIP + (length - s) * TAPER);
            // The last 0.8 of a block leaves the rock for the middle of the way.
            double curl = 1 - 0.6 * smooth((s - (length - 0.8)) / 0.8);
            double waver = 0.09 * Math.sin(2.3 * s + phase + 0.6 * seconds);
            double reach = HALF - size / 2;
            cubes.add(new double[]{BASE + s, ca == 0 ? waver : ca * reach * curl, cb == 0 ? waver : cb * reach * curl, size});
            s += 0.55 * size;
        }
        return cubes;
    }

    // ---- the wetness ----

    /**
     * Which way the wetness creeps over a face of the oil whose outward normal is {@code (nx, ny, nz)} (a unit vector
     * along an axis), as one of the six ways along the axes (0 -x, 1 +x, 2 -y, 3 +y, 4 -z, 5 +z): with the oil where it
     * is going, along {@code (fx, fy, fz)} (zero if it stands), on a face that lies along that way; else down, on a
     * face that stands upright; else (a face lying level) one of the four level ways by {@code hash} (0..1). Never
     * along the normal, and never against the way it goes.
     */
    public static int creep(double nx, double ny, double nz, double fx, double fy, double fz, double hash) {
        double ax = Math.abs(fx), ay = Math.abs(fy), az = Math.abs(fz);
        if (ax + ay + az > 1e-6) {
            int axis = ax >= ay && ax >= az ? 0 : ay >= az ? 1 : 2;
            double along = axis == 0 ? fx : axis == 1 ? fy : fz, normal = axis == 0 ? nx : axis == 1 ? ny : nz;
            if (Math.abs(normal) < 0.5) {
                return 2 * axis + (along > 0 ? 1 : 0);
            }
        }
        if (Math.abs(ny) < 0.5) {
            return 2;
        }
        return new int[]{0, 1, 4, 5}[(int) Math.min(3, hash * 4)];
    }
}
