package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthBodyTest {
    @Test
    void theBodyIsThickerThanTheLongestViewAndHollowNowhereButInside() {
        assertTrue(DepthBody.inside(150, 0, 0));
        assertTrue(DepthBody.inside(150, 0, -100));
        assertFalse(DepthBody.inside(150, 0, -160));
        assertFalse(DepthBody.inside(-1, 0, 0));
        for (double theta = -Math.PI; theta < Math.PI; theta += 0.01) {
            assertTrue(DepthBody.radius(150, theta) >= 1.3 * 96, "thin at " + theta);
        }
    }

    @Test
    void theSkinOfEverySliceIsFoundWithItsOpenFacesAndTheEyeLiesInItsPlane() {
        int[][][] slices = DepthBody.build();
        assertEquals(DepthBody.LENGTH, slices.length);
        int eye = (int) DepthBody.EYE_U;
        boolean found = false;
        for (int p : slices[eye][0]) {
            if (DepthBody.j(p) == 0 && DepthBody.k(p) == DepthBody.EYE_K) {
                found = (DepthBody.open(p) & DepthBody.NORTH) != 0;
            }
        }
        assertTrue(found, "the eye's middle is skin facing the player");
        // The layer under the skin is inside and closed.
        for (int p : slices[300][1]) {
            assertEquals(0, DepthBody.open(p));
        }
        assertTrue(slices[300][0].length > 600 && slices[300][0].length < 3000, "" + slices[300][0].length);
    }

    @Test
    void theMotionNeverJumpsAndBringsTheEyeToThePlayer() {
        double px = 0.5, vis = 48;
        double lastX = DepthMotion.headX(0, px), lastGap = DepthMotion.gap(0, vis);
        for (double t = 0.05; t < DepthMotion.END; t += 0.05) {
            double x = DepthMotion.headX(t, px), gap = DepthMotion.gap(t, vis);
            assertTrue(Math.abs(x - lastX) < DepthMotion.LEAVE_SPEED * 0.05 + 1e-6, "x jumps at " + t);
            assertTrue(Math.abs(gap - lastGap) < 1, "gap jumps at " + t);
            lastX = x;
            lastGap = gap;
        }
        assertEquals(vis + DepthMotion.BEYOND, DepthMotion.gap(5, vis), 1e-9);
        assertEquals(DepthMotion.WALL_GAP, DepthMotion.gap(40, vis), 1e-9);
        assertEquals(px, DepthMotion.headX(53, px) - DepthBody.EYE_U, 1e-9);
        assertEquals(0, DepthMotion.eyeLid(50), 1e-9);
        double quiver = 0;
        for (double t = 50.5; t < DepthMotion.OPEN_AT; t += 0.01) {
            quiver = Math.max(quiver, DepthMotion.eyeLid(t));
        }
        assertTrue(quiver > 0.05 && quiver <= DepthMotion.QUIVER + 1e-9, "quiver " + quiver);
        // Too wide at tick 5, settled by tick 8, then blinking now and then.
        assertTrue(DepthMotion.eyeLid(DepthMotion.OPEN_AT + 0.25) > DepthMotion.LID_OPEN);
        assertEquals(DepthMotion.LID_OPEN, DepthMotion.eyeLid(DepthMotion.OPEN_AT + 0.4), 1e-9);
        double shut = 1;
        for (double t = DepthMotion.OPEN_AT + 1; t < DepthMotion.OPEN_AT + 8; t += 0.05) {
            shut = Math.min(shut, DepthMotion.eyeLid(t) / DepthMotion.LID_OPEN);
        }
        assertTrue(shut < 0.1, "it blinks");
    }
}
