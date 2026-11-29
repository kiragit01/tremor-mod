package tremor.core.shape;

import java.util.ArrayList;
import java.util.List;

/**
 * The pixel sleuth's body (the user's drawing and words, 2026-11-12): pieces of the floor, each 4 to 6 texels a side on
 * the block's grid, anchored where they are and never sliding, pushed out and sunk back as a small round bump passes
 * beneath, like the tremor's columns, only small. The pieces lie on a lattice four texels apart, each its own size by
 * its place, so neighbours overlap and go into each other: the tallest piece in the middle, smaller and lower ones
 * peeking out of it, one lumpy mound rather than a grid; at the rim a piece is a texel smaller. Heights are continuous,
 * so every piece eases up and down; a piece shows from a texel up. Plain Java; every number provisional.
 */
public final class PixelMound {
    /** The bump's peak and spread (texels): round, no trail. */
    static final double PEAK = 6.5, SPREAD = 6;
    /** Pieces lie this many texels apart, and are drawn from this height on (texels). */
    static final int LATTICE = 4;
    public static final double SHOWN = 1;
    /** Anchors farther than this from the middle (texels) are always down. */
    static final double REACH = 15;

    /** A piece: its corner and size on the world's texel grid, and its height (texels). */
    public record Piece(int x, int z, int w, int l, double h) {
    }

    private PixelMound() {
    }

    /**
     * Where a side's band of the top texture ends, for a block whose top differs from its sides (grass and the like: the
     * user, 2026-11-13, the low pieces read as turf heaving, not clods of dirt): the band starts at the piece's top edge
     * {@code edge} (texels in the block) and runs {@code depth} texels on outward ({@code out} +1 or -1), so the colours
     * carry on past the edge as if the top were bent down; where that would leave the block's texture it runs back inward.
     */
    public static float fold(float edge, float depth, int out) {
        float end = edge + out * depth;
        if (end < 0 || end > 16) {
            end = edge - out * depth;
        }
        return Math.max(0, Math.min(16, end));
    }

    /**
     * The pieces standing up around a bump at {@code mx, mz} (texels on the world's grid), {@code scale} 0..1 how far it
     * has grown or sunk; each lies within one block (cut at its edges).
     */
    public static List<Piece> pieces(double mx, double mz, double scale) {
        return pieces(mx, mz, 0, scale, 0);
    }

    /**
     * The pieces standing up off one plane of the ground around a bump whose middle lies {@code over} texels out of
     * that plane at {@code mx, mz} along its two axes (texels on the world's grid): as high as the bump is at each in
     * the world, so near an edge of the ground the faces round the corner bulge too. {@code salt} gives each plane a
     * lattice of its own (0: every floor's, as {@link #pieces(double, double, double)}).
     */
    public static List<Piece> pieces(double mx, double mz, double over, double scale, long salt) {
        // Only anchors whose piece can stand a texel up are looked at: none at all on a plane too far from the middle.
        double room = SPREAD * SPREAD * Math.log(PEAK * 1.15 * scale / SHOWN) - over * over;
        return room > 0 ? piecesWithin(mx, mz, over, scale, salt, Math.min(REACH, Math.sqrt(room) + LATTICE))
                : new ArrayList<>();
    }

    /** {@link #pieces(double, double, double, double, long)} of the anchors within {@code reach} texels of the middle. */
    static List<Piece> piecesWithin(double mx, double mz, double over, double scale, long salt, double reach) {
        List<Piece> pieces = new ArrayList<>();
        int a0x = (int) Math.floor((mx - reach) / LATTICE), a1x = (int) Math.ceil((mx + reach) / LATTICE);
        int a0z = (int) Math.floor((mz - reach) / LATTICE), a1z = (int) Math.ceil((mz + reach) / LATTICE);
        for (int ax = a0x; ax <= a1x; ax++) {
            for (int az = a0z; az <= a1z; az++) {
                long hash = mix(ax * 0x9E3779B97F4A7C15L ^ az * 0xC2B2AE3D27D4EB4FL ^ salt);
                int w = 4 + (int) ((hash >>> 8) % 3), l = 4 + (int) ((hash >>> 16) % 3);
                int x = ax * LATTICE + (int) ((hash >>> 24) % 2), z = az * LATTICE + (int) ((hash >>> 28) % 2);
                double cx = x + w / 2.0 - mx, cz = z + l / 2.0 - mz;
                double h = PEAK * Math.exp(-(cx * cx + cz * cz + over * over) / (SPREAD * SPREAD)) * scale
                        * (0.85 + 0.3 * ((hash >>> 40) & 0xFF) / 255.0);
                if (h < SHOWN) {
                    continue;
                }
                if (h < PEAK * 0.45) {
                    w--; // smaller at the rim
                    l--;
                }
                // Within its block: cut at the block's far edge.
                int bx = Math.floorDiv(x, 16) * 16, bz = Math.floorDiv(z, 16) * 16;
                w = Math.min(w, bx + 16 - x);
                l = Math.min(l, bz + 16 - z);
                pieces.add(new Piece(x, z, w, l, h));
            }
        }
        return pieces;
    }

    private static long mix(long h) {
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }
}
