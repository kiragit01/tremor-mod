package tremor.client.hollow.cut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SeamHintTest {
    private static final double AT_WALL = 2, NONE = Double.POSITIVE_INFINITY;

    /** A player and their setting, as the client keeps them: the setting off for good once the hint is spent. */
    private static final class Player {
        final SeamHint hint = new SeamHint();
        boolean armed = true;
        int spent;

        /** {@code ticks} ticks; the largest change of what shows from one tick to the next. */
        float run(int ticks, double distance, boolean seen, boolean blade) {
            float most = 0;
            for (int t = 0; t < ticks; t++) {
                float before = hint.alpha(1);
                if (hint.tick(armed, distance, seen, blade && t == 0)) {
                    armed = false;
                    spent++;
                }
                most = Math.max(most, Math.abs(hint.alpha(1) - before));
            }
            return most;
        }

        float run(int ticks, double distance) {
            return run(ticks, distance, true, false);
        }
    }

    @Test
    void comesAfterFiveSecondsAtTheWallAndFadesIn() {
        Player p = new Player();
        p.run(SeamHint.WAIT - 1, AT_WALL);
        assertFalse(p.hint.showing());
        assertEquals(0, p.hint.alpha(1));
        p.run(1, AT_WALL);
        assertTrue(p.hint.showing());
        assertEquals(1, p.spent);
        assertTrue(p.run(SeamHint.FADE, AT_WALL) <= 1f / SeamHint.FADE + 1e-6, "no pop");
        assertEquals(1, p.hint.alpha(1), 1e-6);
        p.run(2000, AT_WALL); // stays while they stand there
        assertEquals(1, p.hint.alpha(0.5f), 1e-6);
    }

    @Test
    void theFiveSecondsAreOneStandNearAndInSight() {
        Player p = new Player();
        p.run(SeamHint.WAIT - 10, AT_WALL);
        p.run(1, SeamHint.NEAR + 0.5); // a step back
        p.run(SeamHint.WAIT - 1, AT_WALL);
        assertFalse(p.hint.showing());
        p.run(SeamHint.WAIT - 10, AT_WALL, false, false); // round a corner: not in sight
        assertFalse(p.hint.showing());
        p.run(SeamHint.WAIT, AT_WALL);
        assertTrue(p.hint.showing());
    }

    @Test
    void goesAtABladeAndNeverComesAgain() {
        Player p = new Player();
        p.run(SeamHint.WAIT + SeamHint.FADE, AT_WALL);
        p.run(1, AT_WALL, true, false);
        assertTrue(p.hint.showing(), "a fist only dents it: they still do not know");
        assertTrue(p.run(SeamHint.FADE, AT_WALL, true, true) <= 1f / SeamHint.FADE + 1e-6, "fades out");
        assertFalse(p.hint.showing());
        assertEquals(0, p.hint.alpha(1));
        p.run(10 * SeamHint.WAIT, AT_WALL);
        assertFalse(p.hint.showing());
        assertEquals(1, p.spent);
    }

    @Test
    void goesOnceTheyWalkAwayAndNeverComesAgain() {
        Player p = new Player();
        p.run(SeamHint.WAIT + SeamHint.FADE, AT_WALL);
        p.run(1, SeamHint.AWAY - 0.5);
        assertTrue(p.hint.showing(), "a few steps about the wall are no going");
        p.run(SeamHint.FADE, SeamHint.AWAY + 1);
        assertFalse(p.hint.showing());
        assertEquals(0, p.hint.alpha(1));
        p.run(1, NONE);
        p.run(10 * SeamHint.WAIT, AT_WALL);
        assertFalse(p.hint.showing());
        assertEquals(1, p.spent);
    }

    @Test
    void aBladeBeforeItCameMeansTheyKnow() {
        Player p = new Player();
        p.run(SeamHint.WAIT / 2, AT_WALL);
        p.run(1, AT_WALL, true, true);
        assertEquals(1, p.spent);
        p.run(10 * SeamHint.WAIT, AT_WALL);
        assertFalse(p.hint.showing());
        assertEquals(0, p.hint.alpha(1));
    }

    @Test
    void outOfSightItFadesOutAndBack() {
        Player p = new Player();
        p.run(SeamHint.WAIT + SeamHint.FADE, AT_WALL);
        p.run(SeamHint.FADE, AT_WALL, false, false);
        assertTrue(p.hint.showing());
        assertEquals(0, p.hint.alpha(1));
        p.run(SeamHint.FADE, AT_WALL);
        assertEquals(1, p.hint.alpha(1), 1e-6);
    }

    @Test
    void neverWithTheSettingOff() {
        Player p = new Player();
        p.armed = false;
        p.run(10 * SeamHint.WAIT, AT_WALL);
        assertFalse(p.hint.showing());
        assertEquals(0, p.spent);
    }
}
