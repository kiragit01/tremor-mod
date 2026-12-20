package tremor.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** The far wave's samples, shared by the tiles on one lattice a frame ({@link WaveFar.Lattice}). */
class WaveFarTest {
    /**
     * Each tile gets the wave at its own points, whichever of its neighbours asked for a shared one first, and each
     * point of the frame's lattice is worked out once; the next frame works them out anew.
     */
    @Test
    void eachTileGetsItsOwnPointsEachWorkedOutOnce() {
        int x0 = -96, z0 = 32, tiles = 5;
        Map<String, Integer> asked = new HashMap<>();
        // A wave whose height tells the point it was asked at.
        WaveFar.Lattice.ready((x, z) -> {
            asked.merge(x + " " + z, 1, Integer::sum);
            return x * 1000 + z;
        }, x0, z0, tiles);
        double[] sampled = new double[WaveFar.SAMPLES * WaveFar.SAMPLES];
        // Every tile from one corner, then every one again from another.
        for (int pass = 0; pass < 2; pass++) {
            for (int n = 0; n < tiles * tiles; n++) {
                int i = pass == 0 ? tiles - 1 - n / tiles : n % tiles, j = pass == 0 ? n % tiles : n / tiles;
                int tx = x0 + i * WaveFar.TILE, tz = z0 + j * WaveFar.TILE;
                WaveFar.Lattice.sample(tx, tz, sampled);
                for (int a = 0; a < WaveFar.SAMPLES; a++) {
                    for (int b = 0; b < WaveFar.SAMPLES; b++) {
                        int x = tx - 2 + a * WaveFar.SAMPLE, z = tz - 2 + b * WaveFar.SAMPLE;
                        assertEquals(x * 1000 + z, sampled[a * WaveFar.SAMPLES + b], "tile " + tx + " " + tz);
                    }
                }
            }
        }
        int side = (tiles - 1) * WaveFar.TILE / WaveFar.SAMPLE + WaveFar.SAMPLES;
        assertEquals(side * side, asked.size(), "every point of the lattice");
        asked.forEach((point, times) -> assertEquals(1, times, "worked out once: " + point));
        WaveFar.Lattice.ready((x, z) -> -1, x0, z0, tiles);
        WaveFar.Lattice.sample(x0, z0, sampled);
        for (double h : sampled) {
            assertEquals(-1, h, "a new frame's wave");
        }
    }
}
