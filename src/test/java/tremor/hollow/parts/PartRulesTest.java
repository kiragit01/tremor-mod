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
}
