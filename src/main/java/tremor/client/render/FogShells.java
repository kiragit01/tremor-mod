package tremor.client.render;

import java.util.Arrays;

/** The nested spheres {@link PackFog} lays over a shader pack's frame to make the game's fog (pure). */
final class FogShells {
    /** Shells from the fog's start to its end: each one a step of the fog's rise, of at most 1.5 / SHELLS of it. */
    static final int SHELLS = 64;
    /**
     * No shell nearer than this (blocks): a pack draws the hand with its depth squeezed to what the world's projection
     * reads as 0.09 to 0.11 blocks, and the near plane cuts nearer spheres at the corners of the screen.
     */
    static final float NEAREST = 0.15F;

    private FogShells() {
    }

    /** The game's fog at a distance: none up to the start, all of it from the end. */
    static double fog(double distance, double start, double end) {
        if (distance <= start) {
            return 0;
        }
        if (distance >= end) {
            return 1;
        }
        double t = (distance - start) / (end - start);
        return t * t * (3 - 2 * t);
    }

    /**
     * The shells for a fog, nearest first, as radius and opacity in turn: laid one over another, those up to a radius
     * cover as much as the fog at that radius, and the last, at the fog's end, covers all.
     */
    static float[] shells(float start, float end) {
        float[] out = new float[2 * SHELLS];
        int n = 0;
        float lo = Math.min(Math.max(start, NEAREST), end);
        double covered = 0;
        for (int i = 0; i < SHELLS && covered < 1; i++) {
            float r = Math.max(NEAREST, lo + (end - lo) * i / (SHELLS - 1));
            double want = fog(r, start, end);
            if (want > covered) {
                // Over what the nearer shells left.
                out[n++] = r;
                out[n++] = (float) ((want - covered) / (1 - covered));
                covered = want;
            }
        }
        return Arrays.copyOf(out, n);
    }
}
