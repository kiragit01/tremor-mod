package tremor.core.shape;

import tremor.core.noise.PerlinNoise;

/**
 * The outline of the wasteland's pool of oil round its hole, shared by the server that lays it and the wave's field
 * that rings it ({@link FrontField}): a radius wandering with the angle, never a neat circle. The server frays it
 * further cell by cell, by less than a block. Pure math.
 */
public final class PoolEdge {
    /** The pool reaches this far from the hole, its edge wandering in and out by up to RAGGED (blocks). */
    public static final double OUTER = 48, RAGGED = 4;

    private PoolEdge() {
    }

    /** The phase of the noise for a wasteland's seed. */
    public static double phase(long seed) {
        return (seed & 0xFFFF) / 97.0;
    }

    /** How far the pool reaches from the hole at this angle (radians). */
    public static double outer(double angle, double phase) {
        return OUTER + RAGGED * ragged(angle, phase + 11, 2.1) + 1.5 * ragged(angle, phase + 23, 6.3)
                + 0.9 * ragged(angle, phase + 41, 17);
    }

    /** A ragged edge: noise around the circle, -1..1, closed (the same at -pi and pi). */
    public static double ragged(double angle, double phase, double scale) {
        return Math.max(-1, Math.min(1, 1.4 * PerlinNoise.noise(Math.cos(angle) * scale + phase,
                Math.sin(angle) * scale + phase * 0.7, phase * 0.3)));
    }
}
