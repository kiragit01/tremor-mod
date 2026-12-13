package tremor.core.path;

import java.util.Arrays;

/**
 * How far each cell of a box is from the node along the open ways, not through the rock (the mock of the pulse that
 * runs along the passages): a walk from the node over open cells, a block aside, up or down at a time, and a block
 * aside on the slant where both sides are open (the costs 5 and 7: in an open room the front is near round, not a
 * diamond). A solid cell gets the distance of its nearest open neighbour plus a block, so the floor, the walls and the
 * ceiling of a passage move with the air in it; a cell the walk never reaches has none. Plain Java, no game classes.
 */
public final class PathMap {
    /** The box as the walk sees it. */
    public interface Cells {
        /** Whether the cell at {@code x, y, z} (inside the box) is open: air goes through it. */
        boolean open(int x, int y, int z);

        /**
         * The block's shape in the cell, for what lies on its faces: bit d (a Direction ordinal) set where it is full
         * on that side ({@link #FULL} every way), and from bit {@link #LOW} up the height in sixteenths of a low block
         * lying flat over the whole floor of the cell (a carpet, a snow layer), 0 for none; a stair's step, a top
         * half, a plate's rim ({@link #STAIR}, {@link #HANG}, {@link #RIM}). By default an open cell is none of these
         * and any other is full every way.
         */
        default int shape(int x, int y, int z) {
            return open(x, y, z) ? 0 : FULL;
        }
    }

    /**
     * {@link Cells#shape}: full every way, and where the low block's height starts (4 bits); a block a vine's strands go
     * by as through air but climb onto at its hinge or its post ({@code VineTendrils#climb}: a door, a fence); where the
     * quarters of a stair's step start (4 bits, quarter x + 2 z by the halves of the cell: a bottom stair's step stands
     * from its low height up to the cell's top, an upside-down one's from the floor up to half of it); a block whose
     * upper half is all full (a top slab, an upside-down stair); a low block a texel in from its cell's sides (a
     * pressure plate).
     */
    public static final int FULL = 63, LOW = 6, THIN = 1 << 10, STAIR = 11, HANG = 1 << 15, RIM = 1 << 16;

    private static final int STEP = 5;
    private static final int SLANT = 7;
    private static final int NONE = Integer.MAX_VALUE;

    private final int minX, minY, minZ, sx, sy, sz;
    private final int[] dist;

    private PathMap(int minX, int minY, int minZ, int sx, int sy, int sz) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.sx = sx;
        this.sy = sy;
        this.sz = sz;
        dist = new int[sx * sy * sz];
        Arrays.fill(dist, NONE);
    }

    /**
     * Walks the box {@code [minX, maxX] x [minY, maxY] x [minZ, maxZ]} from the node at {@code nx, ny, nz} (a solid
     * cell itself: the walk leaves it to every side).
     */
    public static PathMap walk(Cells cells, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int nx, int ny,
                        int nz) {
        PathMap map = new PathMap(minX, minY, minZ, maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        if (!map.inside(nx, ny, nz)) {
            return map;
        }
        int n = map.dist.length;
        boolean[] open = new boolean[n];
        for (int y = 0; y < map.sy; y++) {
            for (int z = 0; z < map.sz; z++) {
                for (int x = 0; x < map.sx; x++) {
                    open[map.index(x, y, z)] = cells.open(minX + x, minY + y, minZ + z);
                }
            }
        }
        // Dial's queue: buckets by distance, the costs at most SLANT, so SLANT + 1 buckets in a ring.
        int[][] bucket = new int[SLANT + 1][16];
        int[] size = new int[SLANT + 1];
        int start = map.index(nx - minX, ny - minY, nz - minZ);
        map.dist[start] = 0;
        bucket[0][size[0]++] = start;
        int queued = 1;
        int plane = map.sx * map.sz;
        for (int d = 0; queued > 0; d++) {
            int b = d % (SLANT + 1);
            for (int i = 0; i < size[b]; i++) {
                int cell = bucket[b][i];
                queued--;
                if (map.dist[cell] != d) {
                    continue; // reached sooner since
                }
                int x = cell % map.sx, z = cell / map.sx % map.sz, y = cell / plane;
                for (int k = 0; k < 6; k++) {
                    int ax = x + (k == 0 ? 1 : k == 1 ? -1 : 0);
                    int ay = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
                    int az = z + (k == 4 ? 1 : k == 5 ? -1 : 0);
                    queued += map.reach(open, bucket, size, ax, ay, az, d + STEP, d);
                }
                for (int k = 0; k < 4; k++) {
                    int ddx = (k & 1) == 0 ? 1 : -1, ddz = (k & 2) == 0 ? 1 : -1;
                    if (map.openAt(open, x + ddx, y, z) && map.openAt(open, x, y, z + ddz)) {
                        queued += map.reach(open, bucket, size, x + ddx, y, z + ddz, d + SLANT, d);
                    }
                }
            }
            size[b] = 0;
        }
        return map;
    }

    /**
     * Distance in blocks of the cell holding {@code x, y, z} from the node along the open ways; NaN outside the box or
     * where the walk never came.
     */
    public double at(double x, double y, double z) {
        int cx = (int) Math.floor(x) - minX, cy = (int) Math.floor(y) - minY, cz = (int) Math.floor(z) - minZ;
        if (cx < 0 || cy < 0 || cz < 0 || cx >= sx || cy >= sy || cz >= sz) {
            return Double.NaN;
        }
        int d = dist[index(cx, cy, cz)];
        return d == NONE ? Double.NaN : d / (double) STEP;
    }

    /** Puts the cell on the walk at {@code to} if that is sooner; how many cells it queued (0 or 1). */
    private int reach(boolean[] open, int[][] bucket, int[] size, int x, int y, int z, int to, int from) {
        if (x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz) {
            return 0;
        }
        int cell = index(x, y, z);
        if (to >= dist[cell]) {
            return 0;
        }
        dist[cell] = to;
        if (!open[cell]) {
            return 0; // solid: it moves with the air beside it, the walk does not go into it
        }
        int b = to % (SLANT + 1);
        if (size[b] == bucket[b].length) {
            bucket[b] = Arrays.copyOf(bucket[b], size[b] * 2);
        }
        bucket[b][size[b]++] = cell;
        return 1;
    }

    private boolean openAt(boolean[] open, int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < sx && y < sy && z < sz && open[index(x, y, z)];
    }

    private boolean inside(int x, int y, int z) {
        return x >= minX && y >= minY && z >= minZ && x < minX + sx && y < minY + sy && z < minZ + sz;
    }

    private int index(int x, int y, int z) {
        return (y * sz + z) * sx + x;
    }
}
