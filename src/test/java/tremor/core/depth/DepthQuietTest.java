package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthQuietTest {
    @Test
    void quietOnlyWhereNothingIsScripted() {
        assertFalse(DepthQuiet.quiet(2, true, true, false), "just out of the black");
        assertFalse(DepthQuiet.quiet(7, true, true, false), "the far call");
        assertTrue(DepthQuiet.quiet(12, true, true, false));
        for (double t = 15; t < DepthMotion.END + 5; t += 0.5) {
            assertFalse(DepthQuiet.quiet(t, true, true, false), "the creature comes, stares and goes, the route lit: " + t);
        }
        assertTrue(DepthQuiet.quiet(90, true, true, false), "the route before it sets off");
        assertFalse(DepthQuiet.quiet(90, true, true, true), "it hunts");
        assertFalse(DepthQuiet.quiet(90, true, false, false), "the first frame alone ends in black");
    }

    @Test
    void anEventBeginsOnlyWhereTheQuietLastsToItsEndAndNeverOften() {
        int[] seen = new int[DepthQuiet.Kind.values().length];
        for (long seed = 0; seed < 300; seed++) {
            DepthQuiet.Clock clock = new DepthQuiet.Clock(seed);
            double lastEnd = Double.NEGATIVE_INFINITY;
            int count = 0, firstFrame = 0;
            for (int tick = 0; tick < 150 * 20; tick++) {
                double t = tick / 20.0;
                boolean busy = t >= DepthMotion.END + 30; // it sets off after the player
                boolean lanterns = t >= DepthMotion.END;
                // The first shelter's lights stand far off before the swimmer for a while, then they have swum near.
                boolean far = lanterns && t < DepthMotion.END + 16;
                int k = clock.tick(t, true, true, busy, lanterns, far, true);
                if (k < 0) {
                    continue;
                }
                count++;
                seen[k]++;
                assertFalse(busy, "never once it hunts");
                // When the creature will set off is not known beforehand (the client fades an event out then); the
                // first frame's script is.
                for (double s = t; s <= t + DepthQuiet.LASTS[k]; s += 0.05) {
                    assertTrue(DepthQuiet.quiet(s, true, true, false), k + " at " + t + " runs into " + s);
                }
                assertTrue(t - lastEnd >= DepthQuiet.GAP_MIN, "apart: " + t);
                assertFalse(k == DepthQuiet.Kind.CALL.ordinal() && t < DepthMotion.END, "the first frame has its own call");
                assertFalse(k == DepthQuiet.Kind.HIDDEN.ordinal() && !far, "no lights hidden but far ones in view: " + t);
                firstFrame += t < DepthMotion.END ? 1 : 0;
                lastEnd = t + DepthQuiet.LASTS[k];
            }
            assertTrue(count >= 1 && count <= 3, "a run's events (the route's alone now): " + count);
            // The owner, 2026-12-16: the creature comes 20 seconds sooner; no event has room in the dark before it.
            assertEquals(0, firstFrame, "none in the short dark before the creature comes");
        }
        int all = 0;
        for (int k = 0; k < seen.length; k++) {
            boolean off = k == DepthQuiet.Kind.EYE.ordinal() || k == DepthQuiet.Kind.SILHOUETTE.ordinal()
                    || k == DepthQuiet.Kind.MASS.ordinal() || k == DepthQuiet.Kind.BUBBLES.ordinal()
                    || k == DepthQuiet.Kind.HIDDEN.ordinal();
            // The far eye, the silhouette, the mass below and the bubbles are off until redone (the owner, 2026-11-19).
            assertTrue(off ? seen[k] == 0 : seen[k] > 0, (off ? "off: " : "every kind comes up: ") + DepthQuiet.Kind.values()[k]);
            all += seen[k];
        }
        assertTrue(all > 0, "events come up");
    }

    @Test
    void whatNeedsFarLightsOrTheLampWaitsForThem() {
        for (long seed = 0; seed < 100; seed++) {
            DepthQuiet.Clock clock = new DepthQuiet.Clock(seed);
            int count = 0;
            for (int tick = 0; tick < (DepthMotion.END + 30) * 20; tick++) {
                double t = tick / 20.0;
                // No far lights before the swimmer, and no lamp in their hand.
                int k = clock.tick(t, true, true, false, t >= DepthMotion.END, false, false);
                assertFalse(k == DepthQuiet.Kind.HIDDEN.ordinal(), "nothing to hide: " + t);
                assertFalse(k == DepthQuiet.Kind.VISITOR.ordinal(), "no light to come to: " + t);
                count += k >= 0 ? 1 : 0;
            }
            assertTrue(count >= 1, "a run still has its events (the route's): " + count);
        }
    }

    @Test
    void theFarCopyIsAFewHundredFacesHeadToTail() {
        int[] faces = DepthQuiet.coarse();
        assertTrue(faces.length > 200 && faces.length < 3000, "faces: " + faces.length);
        int last = (int) Math.ceil(DepthBody.LENGTH / (double) DepthQuiet.CELL) - 1;
        boolean head = false, tail = false;
        for (int p : faces) {
            int i = p & 63;
            head |= i == 0;
            tail |= i >= last - 1;
        }
        assertTrue(head && tail, "the head's tip and the tail's end are kept");
        assertEquals(faces.length, java.util.Arrays.stream(faces).distinct().count(), "no face twice");
    }
}
