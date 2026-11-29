package tremor.hollow.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HushTest {
    @Test
    void aLoudActClosesItAtOnceAndQuietOpensItInFourToSixSeconds() {
        Hush hush = new Hush();
        hush.tick(false);
        assertEquals(0, hush.level());
        hush.tick(true);
        assertEquals(Hush.STEP, hush.level(), 1e-9);
        hush.tick(true);
        assertEquals(1, hush.level(), 1e-9);
        int ticks = 0;
        double before = hush.level();
        while (hush.level() > 0) {
            hush.tick(false);
            assertTrue(before - hush.level() <= 1.0 / Hush.FADE + 1e-9, "it opens evenly, never a jump");
            before = hush.level();
            ticks++;
        }
        assertTrue(ticks >= 80 && ticks <= 120, ticks + " ticks to open");
    }

    @Test
    void noiseKeepsItClosed() {
        Hush hush = new Hush();
        for (int t = 0; t < 200; t++) {
            hush.tick(t % 15 == 0); // a jump every three quarters of a second
            assertTrue(t < 1 || hush.level() >= Hush.STEP - 1e-9);
        }
    }
}
