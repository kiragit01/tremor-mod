package tremor.hollow.parts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartRulesTest {
    private static final int NEVER = PartRules.NEVER;
    private static final double FULL = 1.2 * PartRules.PLUG_OPEN_TICKS;

    @Test
    void aPlugNeverOpenedIsShut() {
        assertTrue(PartRules.plugOpen(500, NEVER, NEVER) < 0);
    }

    @Test
    void itOpensOverItsTicksAndStaysOpen() {
        assertEquals(0, PartRules.plugOpen(100, 100, NEVER), 1e-9);
        assertEquals(15, PartRules.plugOpen(115, 100, NEVER), 1e-9);
        assertEquals(FULL, PartRules.plugOpen(10_000, 100, NEVER), 1e-9);
    }

    @Test
    void shuttingItGrowsBackFasterFromAsFarAsItHadOpened() {
        // Opened at 100, fully open by 136; shut at 200: closed again within its shutting ticks.
        assertEquals(FULL, PartRules.plugOpen(200, 100, 200), 1e-9);
        double half = PartRules.plugOpen(200 + PartRules.PLUG_CLOSE_TICKS / 2, 100, 200);
        assertEquals(FULL / 2, half, 1e-9);
        assertTrue(PartRules.plugOpen(200 + PartRules.PLUG_CLOSE_TICKS + 1, 100, 200) < 0);
        // Shut while still opening (at 110, ten ticks open): shut again sooner.
        assertTrue(PartRules.plugOpen(110 + PartRules.PLUG_CLOSE_TICKS * 10 / FULL + 0.5, 100, 110) < 0);
    }

    @Test
    void passableOnlyWhenOpenFarEnough() {
        assertTrue(PartRules.plugOpen(100 + PartRules.PLUG_PASS + 1, 100, NEVER) > PartRules.PLUG_PASS);
        // Shutting from full, it is solid again well before it has grown back whole.
        double shutAt = 200 + PartRules.PLUG_CLOSE_TICKS * (FULL - PartRules.PLUG_PASS) / FULL;
        assertTrue(PartRules.plugOpen(shutAt + 0.01, 100, 200) < PartRules.PLUG_PASS);
    }

    @Test
    void aSignalRunsFromItsRootAtItsSpeed() {
        assertTrue(PartRules.signal(-1) < 0);
        assertEquals(PartRules.SIGNAL_SPEED, PartRules.signal(20), 1e-9);
    }
    /** A block of a cord: its point on the rock {x, y, z}, the side of the rock, two more, its size. */
    private static float[] block(double x, double y, double z, int side, double size) {
        return new float[]{(float) x, (float) y, (float) z, side, 0, 0, (float) size, 0, 0, 0, 0, 0};
    }

    @Test
    void aBlockOnAWallKeepsAPlayerOffItsFaceOnly() {
        // A block of 0.4 on the east face of the rock at x 10 (side 5), by a player whose box is 0.1 out from it.
        float[][] chain = {block(10, 64.5, 5.5, 5, 0.4)};
        double[] out = new double[6];
        PartRules.keepOff(chain, 10.1, 64, 5.2, 10.7, 65.8, 5.8, out);
        assertEquals(0.3, out[5], 1e-6); // straight out east, to as far as it stands out
        assertEquals(0, out[2] + out[3] + out[4], 1e-9); // never along the way
        out = new double[6];
        PartRules.keepOff(chain, 10.5, 64, 5.2, 11.1, 65.8, 5.8, out);
        assertEquals(0, out[5], 1e-9); // clear of it
        PartRules.keepOff(chain, 10.1, 64, 6.4, 10.7, 65.8, 7.0, out);
        assertEquals(0, out[5], 1e-9); // beside it along the wall
        PartRules.keepOff(chain, 10.1, 66, 5.2, 10.7, 67.8, 5.8, out);
        assertEquals(0, out[5], 1e-9); // above it
        PartRules.keepOff(chain, 8.4, 64, 5.2, 9.0, 65.8, 5.8, out);
        assertEquals(0, out[5], 1e-9); // behind the rock
    }

    @Test
    void aBlockOnTheFloorOrTheRoofKeepsNobodyOff() {
        float[][] chain = {block(5.5, 64, 5.5, 1, 0.4), block(5.5, 66, 5.5, 0, 0.4)};
        double[] out = new double[6];
        PartRules.keepOff(chain, 5.2, 64, 5.2, 5.8, 65.8, 5.8, out);
        assertEquals(0, java.util.Arrays.stream(out).sum(), 1e-9);
    }

    @Test
    void ofManyBlocksTheMostNeededNotTheirSum() {
        float[][] chain = {block(10, 64.5, 5.4, 5, 0.3), block(10, 64.6, 5.5, 5, 0.4), block(10, 64.7, 5.6, 5, 0.2)};
        double[] out = new double[6];
        PartRules.keepOff(chain, 10.0, 64, 5.2, 10.6, 65.8, 5.8, out);
        assertEquals(0.4, out[5], 1e-6);
    }
}
