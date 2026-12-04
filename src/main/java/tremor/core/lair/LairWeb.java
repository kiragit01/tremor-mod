package tremor.core.lair;

import tremor.core.path.PathMap;
import tremor.core.shape.WebTexels;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * A lair's web as its clients lay it ({@code tremor.client.lair.VeinMesh}), asked of one face at a time on the server:
 * the floor under a player's feet, and whether they stand on a texel of it (the owner, 2026-11-26: «если чел наступил на
 * жилу то она тоже типа призывает мини тварь»; {@code tremor.lair.WorldLairs#veinStep}). Plain Java.
 */
public final class LairWeb {
    /**
     * A heart thickens a lair's web on its walls and roofs by this share of what it does in the hollow (the heart's
     * whole cave lies within it), and nothing more far from it.
     */
    public static final double SHARE = 0.5;
    /** Film only: the walls' and roofs' least as it was laid from 2026-11-23 (0.25) for stills of it; else none. */
    public static volatile double wallLeast;
    /**
     * Its floors, which lie flat and open with hardly a crease (where most of the web's thickness comes from: the
     * cords in the creases and the strands widening by them), are thickened by a heart by FLOOR_SHARE and never less
     * than FLOOR_LEAST of a heart's own place anywhere, by {@link #floor}: 0 as before 2026-11-23 (as the walls), 1 as
     * since (the owner, 2026-11-23: its floors bare in places; 2026-11-27: the floor meant, by the heart above all,
     * not the roof), 2 to 4 thicker (a dev switch, {@code probe floor-<n>}), 5 the thickest by the heart, as 4, falling
     * off from it to 1's least far from it (the owner, 2026-11-27: «густота в логове мне нравится как "самая густая".
     * но везде в остальном "новая по умолчанию"... от узла должно уходить вот много»).
     */
    private static final double[] FLOOR_SHARE = {0.5, 0.5, 1, 3, 6, 6}, FLOOR_LEAST = {0, 0.25, 0.3, 0.5, 0.7, 0.25};
    /** Which of the floors' strengths is laid ({@link #FLOOR_SHARE}); the client and the server in one game alike. */
    public static volatile int floor = 5;
    /**
     * Farther than this from the heart (blocks, straight) a heart thickens a floor less than its least however its
     * ways run (a way is never shorter than 0.99 of the straight line): only nearer are its ways walked, round it
     * alone, once a lair (the last walk kept by its shape).
     */
    static final int REACH_MOST = 24;
    private static final java.util.Map<LairShape, Object[]> NEAR_HEART =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    /**
     * A won lair's web dries away (the owner, 2026-11-26: it stayed round a won lair's mouth for good; let it go bit by
     * bit): from its farthest strands back toward the heart DRY_PACE blocks of way a day, each texel within DRYING blocks
     * of way behind that front going by its own number ({@code tremor.client.lair.VeinMesh.Face#dry}).
     */
    public static final float DRY_PACE = 7, DRYING = 3;
    /** How far a texel's way lies from its face's (its place on the face's slope and its strand's lag), at most. */
    private static final double TEXEL_WAY = 2.2;
    /** The heart's ways over the whole lair and the farthest of them, walked once a lair on a worker ({@link #shows}). */
    private static final java.util.Map<LairShape, CompletableFuture<Object[]>> WHOLE =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private LairWeb() {
    }

    /**
     * The web's texels on the top of the block under the feet at cell {@code x, y, z} of the lair (from its mouth),
     * packed as {@link WebTexels} packs them: as its clients lay them, but for its strands thinning out where the lair
     * meets a natural cave (they tell that by the world's blocks); none if that cell is no floor of its air, nor near
     * its heart while the heart's ways are being walked (a moment, once a lair).
     */
    // shortcut: a floor no way from the heart reaches is webbed here, its clients draw none there: only bubbles of the
    // lair's air a block big shut in the rock (LairWebTest), nobody's feet there unless they dig in; walk the whole
    // lair's ways if such a place ever matters.
    public static int[] under(LairShape shape, int x, int y, int z) {
        if (!shape.air(x, y, z) || shape.air(x, y - 1, z)) {
            return new int[0];
        }
        int[] h = shape.heartAt;
        int dx = x - h[0], dy = y - h[1], dz = z - h[2], reach = reach();
        // With no least (floor 0) a heart is felt however far: its ways walked over the whole lair, as its clients do.
        List<PathMap> heart = List.of();
        if (reach < 0 || dx * dx + dy * dy + dz * dz <= reach * reach) {
            PathMap near = nearHeart(shape, reach);
            if (near == null) {
                return new int[0]; // its ways still being walked, off the server's thread: no web under foot till then
            }
            heart = List.of(near);
        }
        return WebTexels.texels(shape::air, x, y - 1, z, 1, heart, floorShare(), floorLeast());
    }

    public static double floorShare() {
        return FLOOR_SHARE[floor];
    }

    public static double floorLeast() {
        return FLOOR_LEAST[floor];
    }

    /** The straight distance from the heart past which a floor is laid as far from any heart; -1: none (no least). */
    static int reach() {
        if (floorLeast() <= 0) {
            return -1;
        }
        int d = 0;
        while (d < REACH_MOST && Math.min(1, floorShare() * WebTexels.heart(0.99 * d)) >= floorLeast()) {
            d++;
        }
        return d;
    }

    /**
     * The ways round the heart of {@code shape} within {@code reach} (-1: the whole lair), walked once while wanted, on a
     * worker (the owner, 2026-11-27: the vine must not weigh on the server; a walk took 30 to 130 ms and more on the
     * server's thread, as the clients walk theirs off the render thread); null until walked.
     */
    @SuppressWarnings("unchecked")
    private static PathMap nearHeart(LairShape shape, int reach) {
        Object[] kept = NEAR_HEART.get(shape);
        if (kept == null || (int) kept[0] != reach) {
            int[] h = shape.heartAt;
            int r = reach + 1;
            kept = new Object[]{reach, CompletableFuture.supplyAsync(() -> reach < 0
                    ? PathMap.walk(shape::air, shape.min[0] - 1, shape.min[1] - 1, shape.min[2] - 1, shape.max[0] + 1,
                    shape.max[1] + 1, shape.max[2] + 1, h[0], h[1], h[2])
                    : PathMap.walk(shape::air, h[0] - r, h[1] - r, h[2] - r, h[0] + r, h[1] + r, h[2] + r, h[0], h[1], h[2]))};
            NEAR_HEART.put(shape, kept);
        }
        return ((CompletableFuture<PathMap>) kept[1]).getNow(null);
    }

    /** Tests: the ways round the heart of {@code shape} walked, as {@link #under} would have them now. */
    @SuppressWarnings("unchecked")
    static void walked(LairShape shape) {
        nearHeart(shape, reach());
        ((CompletableFuture<PathMap>) NEAR_HEART.get(shape)[1]).join();
        whole(shape).join();
    }

    /**
     * Whether the web of {@code shape} still lies on the face of its block {@code x, y, z} looking along {@code side}
     * (Direction ordinal) as its clients draw it, the lair won {@code days} ago: that face looks into its air a way from
     * the heart reaches and carries texels of the web, and its drying has not yet gone past it. Null while the heart's
     * ways over the whole lair are being walked (a moment, once a lair, off the server's thread).
     */
    // shortcut: its clients dry it texel by texel by each one's way, this by the face's own way with the most a texel's
    // can differ by, in the vine's favour: a face just behind the drying's front, bare by then, still counts as webbed.
    public static Boolean shows(LairShape shape, int x, int y, int z, int side, double days) {
        int ax = x + WebTexels.DX[side], ay = y + WebTexels.DY[side], az = z + WebTexels.DZ[side];
        if (shape.air(x, y, z) || !shape.air(ax, ay, az)) {
            return false;
        }
        Object[] whole = whole(shape).getNow(null);
        if (whole == null) {
            return null;
        }
        PathMap heart = (PathMap) whole[0];
        if (Double.isNaN(heart.at(ax + 0.5, ay + 0.5, az + 0.5))) {
            return false; // no way from the heart comes here: its clients lay no web on it
        }
        boolean top = side == 1;
        if (WebTexels.texels(shape::air, x, y, z, side, List.of(heart), top ? floorShare() : SHARE,
                top ? floorLeast() : wallLeast).length == 0) {
            return false;
        }
        int[] f = WebTexels.floor(shape::air, ax, ay, az);
        double way = heart.at(f[0] + 0.5, f[1] + 0.5, f[2] + 0.5), front = (double) whole[1] - DRY_PACE * days;
        return way - TEXEL_WAY < front + TEXEL_WAY + DRYING;
    }

    /** The heart's ways over the whole of {@code shape} and the farthest of them, walked once on a worker. */
    private static CompletableFuture<Object[]> whole(LairShape shape) {
        return WHOLE.computeIfAbsent(shape, s -> CompletableFuture.supplyAsync(() -> {
            int[] h = s.heartAt;
            PathMap heart = PathMap.walk(s::air, s.min[0] - 1, s.min[1] - 1, s.min[2] - 1, s.max[0] + 1, s.max[1] + 1,
                    s.max[2] + 1, h[0], h[1], h[2]);
            double far = 0;
            for (long key : s.air.keySet()) {
                int[] c = LairShape.cell(key), f = WebTexels.floor(s::air, c[0], c[1], c[2]);
                double d = heart.at(f[0] + 0.5, f[1] + 0.5, f[2] + 0.5);
                far = d > far ? d : far; // NaN: no way comes there
            }
            return new Object[]{heart, far};
        }));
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
