package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class PixelMoundTest {
    @Test
    void oneLumpOfOverlappingPiecesTallestInTheMiddle() {
        List<PixelMound.Piece> pieces = PixelMound.pieces(100.3, -40.7, 1);
        assertTrue(pieces.size() >= 4, "a few pieces: " + pieces.size());
        PixelMound.Piece top = pieces.stream().max((a, b) -> Double.compare(a.h(), b.h())).orElseThrow();
        double d = Math.hypot(top.x() + top.w() / 2.0 - 100.3, top.z() + top.l() / 2.0 + 40.7);
        assertTrue(d < 5 && top.h() > 4, "the tallest in the middle: " + top + " " + d);
        for (PixelMound.Piece p : pieces) {
            assertTrue(p.w() >= 1 && p.w() <= 6 && p.l() >= 1 && p.l() <= 6, "4 to 6 texels, less cut: " + p);
            assertTrue(Math.floorDiv(p.x(), 16) == Math.floorDiv(p.x() + p.w() - 1, 16), "within its block: " + p);
            assertTrue(p.h() >= PixelMound.SHOWN, "shown from a texel up: " + p);
        }
    }

    @Test
    void turfSidesRunOnFromTheTopsEdgeWithinTheTexture() {
        assertTrue(PixelMound.fold(8, 5, -1) == 3, "outward from the north edge");
        assertTrue(PixelMound.fold(12, 5, 1) == 7, "back inward where outward leaves the texture");
        assertTrue(PixelMound.fold(2, 5, -1) == 7, "back inward at the other side too");
        assertTrue(PixelMound.fold(10, 30, 1) == 0, "never outside the texture");
    }

    @Test
    void piecesStayAndEaseAsItPasses() {
        // A piece is where it is whatever the bump does; its height changes a little at a step of the bump.
        for (int step = 1; step <= 400; step++) {
            double mx = step * 0.05, mxBefore = (step - 1) * 0.05;
            for (PixelMound.Piece p : PixelMound.pieces(mx, 0, 1)) {
                for (PixelMound.Piece q : PixelMound.pieces(mxBefore, 0, 1)) {
                    if (q.x() == p.x() && q.z() == p.z()) {
                        assertTrue(Math.abs(p.h() - q.h()) < 0.5, "eases: " + q + " -> " + p);
                    }
                }
            }
        }
    }

    @Test
    void aFaceRoundTheCornerBulgesAsFarAsTheBumpReachesItAndNoFarther() {
        java.util.SplittableRandom random = new java.util.SplittableRandom(4);
        for (int i = 0; i < 400; i++) {
            double mx = random.nextDouble(-200, 200), mz = random.nextDouble(-200, 200);
            double scale = random.nextDouble(0.05, 1), over = random.nextDouble(0, 12);
            long salt = random.nextBoolean() ? 0 : random.nextLong();
            // Every anchor within the old reach looked at, as before it was cut to what can show: the same pieces.
            List<PixelMound.Piece> cut = PixelMound.pieces(mx, mz, over, scale, salt);
            List<PixelMound.Piece> wide = PixelMound.piecesWithin(mx, mz, over, scale, salt, PixelMound.REACH);
            assertTrue(cut.equals(wide), "the reach leaves nothing out at " + mx + " " + mz + " over " + over);
            for (PixelMound.Piece p : cut) {
                assertTrue(p.h() >= PixelMound.SHOWN, "shown from a texel up: " + p);
            }
        }
        assertTrue(PixelMound.pieces(10, 10, 0, 1, 0).equals(PixelMound.pieces(10, 10, 1)), "a floor as ever");
        assertTrue(!PixelMound.pieces(10, 10, 4, 1, 7).isEmpty(), "a face a quarter block off: small pieces");
        assertTrue(PixelMound.pieces(10, 10, 9, 1, 7).isEmpty(), "past half a block: none");
    }
}
