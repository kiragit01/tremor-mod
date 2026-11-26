package tremor.core.lair;

import tremor.core.path.PathMap;
import tremor.core.shape.WebTexels;

import java.util.List;

/**
 * A lair's web as its clients lay it ({@code tremor.client.lair.VeinMesh}), asked of one face at a time on the server:
 * the floor under a player's feet, and whether they stand on a texel of it (the owner, 2026-11-26: «если чел наступил на
 * жилу то она тоже типа призывает мини тварь»; {@code tremor.lair.WorldLairs#veinStep}). Plain Java.
 */
public final class LairWeb {
    /**
     * A heart thickens a lair's web by this share of what it does in the hollow (the heart's whole cave lies within
     * it), and never less than this share of a heart's own place anywhere (the owner, 2026-11-23: its floors bare in
     * places).
     */
    public static final double SHARE = 0.5, LEAST = 0.25;
    /**
     * Farther than this from the heart (blocks, straight) a heart thickens the web less than {@link #LEAST} however
     * its ways run (a way is never shorter than 0.99 of the straight line, and the thickening is under it past 4.16
     * blocks of way): only nearer are its ways walked, round it alone.
     */
    static final int HEART_REACH = 5;

    private LairWeb() {
    }

    /**
     * The web's texels on the top of the block under the feet at cell {@code x, y, z} of the lair (from its mouth),
     * packed as {@link WebTexels} packs them: as its clients lay them, but for its strands thinning out where the lair
     * meets a natural cave (they tell that by the world's blocks); none if that cell is no floor of its air.
     */
    // shortcut: a floor no way from the heart reaches is webbed here, its clients draw none there: only bubbles of the
    // lair's air a block big shut in the rock (LairWebTest), nobody's feet there unless they dig in; walk the whole
    // lair's ways if such a place ever matters.
    public static int[] under(LairShape shape, int x, int y, int z) {
        if (!shape.air(x, y, z) || shape.air(x, y - 1, z)) {
            return new int[0];
        }
        PathMap.Cells air = shape::air;
        int[] h = shape.heartAt;
        int dx = x - h[0], dy = y - h[1], dz = z - h[2], r = HEART_REACH + 1;
        List<PathMap> heart = dx * dx + dy * dy + dz * dz > HEART_REACH * HEART_REACH ? List.of()
                : List.of(PathMap.walk(air, h[0] - r, h[1] - r, h[2] - r, h[0] + r, h[1] + r, h[2] + r, h[0], h[1], h[2]));
        return WebTexels.texels(air, x, y - 1, z, 1, heart, SHARE, LEAST);
    }

    /** Whether the point {@code x, z} on the top of a block lies on one of {@code texels} of that top. */
    public static boolean on(int[] texels, double x, double z) {
        int u = (int) Math.floor((z - Math.floor(z)) * 16), v = (int) Math.floor((x - Math.floor(x)) * 16);
        for (int t : texels) {
            if (WebTexels.u(t) == u && WebTexels.v(t) == v) {
                return true;
            }
        }
        return false;
    }
}
