package tremor.core.depth;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * A shelter on the Depth's route: a small rough shell of a few dark blocks with an air pocket for one player, got into
 * from below. Each is a little different (from the route's seed and its number), as if grown or wrecked: a ragged blob
 * round the pocket with knobs and spurs on it and bites out of its outer layer, never a neat box.
 * <p>
 * In cells round the shelter's origin (the floor of the route point there): the pocket is 2 by 2 and 2 high at
 * {@code x, z} in {0, 1}, {@code y} in {0, 1}, its lantern in a niche in the roof; under it the throat, the same 2 by 2 at
 * {@code y = -1}, stays water and opens downward into the open water; the pocket is walled on every side and above,
 * so the water round it never flows in (water does not rise) and the air stays.
 */
public final class DepthShelter {
    /** Kinds of cell: three dark materials, the air of the pocket, and the niche in its roof with the lantern in it. */
    public static final int AIR = 3, LIGHT = 4;

    private DepthShelter() {
    }

    /** The middle of the pocket from the origin, where the player's head is when breathing there. */
    public static final double POCKET_X = 1, POCKET_Y = 1, POCKET_Z = 1;
    /** The mouth of the throat from the origin: the line ends just under it. */
    public static final double MOUTH_X = 1, MOUTH_Y = -1, MOUTH_Z = 1;

    public static boolean pocket(int x, int y, int z) {
        return x >= 0 && x <= 1 && z >= 0 && z <= 1 && y >= 0 && y <= 1;
    }

    /** The throat and the open water under it, which nothing of the shell may fill. */
    private static boolean below(int x, int y, int z) {
        return x >= 0 && x <= 1 && z >= 0 && z <= 1 && y < 0;
    }

    /** Every cell of shelter {@code index} of the route of {@code seed}: {@code {x, y, z, kind}} from its origin. */
    public static List<int[]> cells(long seed, int index) {
        Random random = new Random(tremor.core.math.SeedMix.of(tremor.core.math.SeedMix.of(seed, 0x632BE59BD9B4E019L), index));
        Map<Long, Integer> cells = new HashMap<>();
        // The blob: a lumpy ellipsoid round the pocket, its radius changed by a few broad bumps.
        // Squat or tall, long one way or the other, leaning: no two alike, none a box.
        double rx = 1.9 + random.nextDouble() * 1.4, ry = 1.7 + random.nextDouble() * 1.8, rz = 1.9 + random.nextDouble() * 1.4;
        double tilt = random.nextDouble() * 0.9 - 0.45, tiltZ = random.nextDouble() * 0.9 - 0.45;
        double[] bump = new double[6];
        for (int n = 0; n < bump.length; n++) {
            bump[n] = random.nextDouble() * 2 * Math.PI;
        }
        for (int x = -4; x <= 5; x++) {
            for (int y = -3; y <= 5; y++) {
                for (int z = -4; z <= 5; z++) {
                    double dx = x + 0.5 - 1, dy = y + 0.5 - 1 + tilt * dx + tiltZ * (z + 0.5 - 1), dz = z + 0.5 - 1;
                    double a = Math.atan2(dz, dx), b = Math.atan2(dy, Math.hypot(dx, dz));
                    double lump = 1 + 0.3 * Math.sin(2 * a + bump[0]) * Math.cos(b + bump[1])
                            + 0.22 * Math.sin(3 * a + bump[2] + 2 * b) + 0.16 * Math.sin(5 * a + bump[3]) * Math.sin(3 * b + bump[4])
                            + 0.12 * Math.sin(4 * b + bump[5]);
                    double r = Math.sqrt(dx * dx / (rx * rx) + dy * dy / (ry * ry) + dz * dz / (rz * rz));
                    if (r < lump) {
                        put(cells, x, y, z, random.nextInt(3));
                    }
                }
            }
        }
        // Bites out of the outer layer: wrecked in places, but never where the pocket's walls are.
        int bites = 3 + random.nextInt(4);
        for (int n = 0; n < bites; n++) {
            double a = random.nextDouble() * 2 * Math.PI, b = (random.nextDouble() - 0.3) * 1.4;
            int bx = (int) Math.floor(1 + 3.2 * Math.cos(a) * Math.cos(b)), bz = (int) Math.floor(1 + 3.2 * Math.sin(a) * Math.cos(b));
            int by = (int) Math.floor(1 + 3 * Math.sin(b));
            for (int k = 0; k < 3; k++) {
                cells.remove(key(bx + (k == 1 ? 1 : 0), by + (k == 2 ? -1 : 0), bz));
            }
        }
        // Knobs and spurs: a few short crooked runs out of the shell, as if it had grown.
        int spurs = 2 + random.nextInt(4);
        for (int n = 0; n < spurs; n++) {
            double a = random.nextDouble() * 2 * Math.PI, b = (random.nextDouble() - 0.4) * 1.6;
            double x = 1 + 2.4 * Math.cos(a) * Math.cos(b), y = 1 + 2.2 * Math.sin(b), z = 1 + 2.4 * Math.sin(a) * Math.cos(b);
            int length = 1 + random.nextInt(4), kind = random.nextInt(3);
            for (int k = 0; k < length; k++) {
                x += Math.cos(a) * Math.cos(b) + (random.nextDouble() - 0.5) * 0.6;
                y += Math.sin(b) + (random.nextDouble() - 0.5) * 0.6;
                z += Math.sin(a) * Math.cos(b) + (random.nextDouble() - 0.5) * 0.6;
                put(cells, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z), kind);
            }
        }
        // The pocket's walls and roof, whole whatever the bites took: every cell touching the pocket's side or top
        // (its edges and corners may go, which the water cannot get through).
        for (int x = -1; x <= 2; x++) {
            for (int y = 0; y <= 2; y++) {
                for (int z = -1; z <= 2; z++) {
                    boolean side = (x == -1 || x == 2) != (z == -1 || z == 2) && y <= 1;
                    boolean roof = y == 2 && x >= 0 && x <= 1 && z >= 0 && z <= 1;
                    if ((side || roof) && !cells.containsKey(key(x, y, z))) {
                        put(cells, x, y, z, random.nextInt(3));
                    }
                }
            }
        }
        // The pocket's lantern hangs in a niche in its roof over one corner (a different one each), above the pocket,
        // so a swimmer coming up into it cannot catch a head on it; the niche walled round and capped, so no water
        // comes in through it.
        int lx = index & 1, lz = index >> 1 & 1;
        cells.put(key(lx, 2, lz), LIGHT);
        put(cells, lx == 0 ? -1 : 2, 2, lz, random.nextInt(3));
        put(cells, lx, 2, lz == 0 ? -1 : 2, random.nextInt(3));
        put(cells, lx, 3, lz, random.nextInt(3));
        List<int[]> out = new ArrayList<>();
        for (Map.Entry<Long, Integer> c : cells.entrySet()) {
            long k = c.getKey();
            int x = (int) (k >> 40) - 512, y = (int) (k >> 20 & 0xFFFFF) - 512, z = (int) (k & 0xFFFFF) - 512;
            if (!pocket(x, y, z) && !below(x, y, z)) {
                out.add(new int[]{x, y, z, c.getValue()});
            }
        }
        for (int x = 0; x <= 1; x++) {
            for (int y = 0; y <= 1; y++) {
                for (int z = 0; z <= 1; z++) {
                    out.add(new int[]{x, y, z, AIR});
                }
            }
        }
        // Built from the inside out, so a shelter broken in this order goes from its outside in.
        out.sort((p, q) -> Double.compare(dist(p), dist(q)));
        return out;
    }

    /**
     * The shelter as it is built where the route runs through it the way {@code (ax, az)} (level, need not be unit):
     * {@link #cells(long, int)} with its underside cut away on the side the player comes from, below the pocket's
     * floor, raggedly, so that a swimmer making for its light sees the way in, the dark mouth under the pocket with
     * the lanterns round it, instead of a closed lump (a newcomer drowned looking for the door underneath). The
     * pocket's walls and roof are above the cut and stay whole.
     */
    public static List<int[]> cells(long seed, int index, double ax, double az) {
        double l = Math.max(1e-9, Math.hypot(ax, az));
        List<int[]> out = new ArrayList<>();
        for (int[] c : cells(seed, index)) {
            double ox = c[0] + 0.5 - 1, oz = c[2] + 0.5 - 1, ol = Math.max(1e-9, Math.hypot(ox, oz));
            // How far toward where the player comes from (against the way), each cell its own edge to the cut.
            double toward = -(ox * ax + oz * az) / (ol * l);
            double edge = 0.05 + 0.35 * unit(seed, index, c[0], c[1], c[2]);
            if (c[1] <= -1 && toward > edge) {
                continue;
            }
            out.add(c);
        }
        return out;
    }

    private static double unit(long seed, int index, int x, int y, int z) {
        long h = seed * 0x9E3779B97F4A7C15L + index * 0xC2B2AE3D27D4EB4FL + x * 0x165667B19E3779F9L + y * 31L + z * 0x27D4EB2FL;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return (h >>> 11) * 0x1.0p-53;
    }

    /** The columns beside the throat ({@code x, z} from the origin) a shelter's chain may hang in. */
    private static final int[][] BESIDE = {{-1, 0}, {2, 1}, {0, -1}, {1, 2}, {-1, 1}, {2, 0}, {1, -1}, {0, 2}};

    /**
     * Where shelter {@code index}'s lantern hangs, on a link of chain from the shell ({@code {x, y, z}} from the origin,
     * the chain's cell; the lantern hangs in the cell under it): in a column beside the throat,
     * on one side or the other of the route's way through it {@code (ax, az)} (level, need not be unit), so that it is
     * never in the way in or out; {@code y} the first cell of open water under the shell there. The chain runs down from
     * it into the dark, and the line is tied to it just under the shell. The pocket's walls stand in every such column,
     * so there is always a shell to hang from.
     */
    public static int[] chain(long seed, int index, double ax, double az) {
        List<int[]> cells = cells(seed, index, ax, az);
        double l = Math.max(1e-9, Math.hypot(ax, az));
        boolean flip = (tremor.core.math.SeedMix.of(tremor.core.math.SeedMix.of(seed, 31), index) & 1) == 1;
        // The columns most square to the way first, one side or the other by the seed.
        int[][] order = BESIDE.clone();
        java.util.Arrays.sort(order, java.util.Comparator.comparingDouble((int[] c) -> {
            double ox = c[0] - 0.5, oz = c[1] - 0.5, ol = Math.hypot(ox, oz);
            double along = Math.abs(ox * ax + oz * az) / (ol * l), side = (ox * az - oz * ax) / (ol * l);
            return Math.round(along * 10) + (flip == side > 0 ? 0 : 0.5);
        }));
        for (int[] c : order) {
            int lowest = Integer.MAX_VALUE;
            for (int[] cell : cells) {
                if (cell[0] == c[0] && cell[2] == c[1] && cell[3] < AIR) {
                    lowest = Math.min(lowest, cell[1]);
                }
            }
            if (lowest != Integer.MAX_VALUE) {
                return new int[]{c[0], lowest - 1, c[1]};
            }
        }
        return new int[]{-1, -1, 0};
    }

    /**
     * Where shelter {@code index}'s long chain hangs from: the column across the throat from its lantern's
     * ({@link #chain}), {@code y} the first cell of open water under the shell there.
     */
    public static int[] rope(long seed, int index, double ax, double az) {
        int[] lamp = chain(seed, index, ax, az);
        int x = 1 - lamp[0], z = 1 - lamp[2], lowest = Integer.MAX_VALUE;
        for (int[] cell : cells(seed, index, ax, az)) {
            if (cell[0] == x && cell[2] == z && cell[3] < AIR) {
                lowest = Math.min(lowest, cell[1]);
            }
        }
        return new int[]{x, lowest == Integer.MAX_VALUE ? -1 : lowest - 1, z};
    }

    /** How many more lanterns hang under the first shelter, and the most links of chain one hangs on. */
    public static final int CLUSTER = 4, CLUSTER_LINKS = 5;

    /**
     * The lanterns hung under shelter {@code index} besides its own ({@link #chain}), so that the first shelter stands in
     * the dark as a warm patch the eye finds at once: {@link #CLUSTER} of them, each from the underside of the shell in a
     * column of its own (none in the throat's, the lantern's or the long chain's, and none beside another where the shell
     * is wide enough), on a chain of 1
     * to {@value #CLUSTER_LINKS} links, every one a different length. Each {@code {x, top, z, links}} from the origin:
     * the chain's cells run down from {@code top} (the first open cell under the shell), the lantern hangs in the cell
     * under its last link.
     */
    public static List<int[]> cluster(long seed, int index, double ax, double az) {
        List<int[]> cells = cells(seed, index, ax, az);
        int[] lamp = chain(seed, index, ax, az), rope = rope(seed, index, ax, az);
        Map<Long, Integer> lowest = new HashMap<>();
        for (int[] c : cells) {
            if (c[3] < AIR) {
                lowest.merge(key(c[0], 0, c[2]), c[1], Math::min);
            }
        }
        List<int[]> columns = new ArrayList<>();
        for (Map.Entry<Long, Integer> c : lowest.entrySet()) {
            long k = c.getKey();
            int x = (int) (k >> 40) - 512, z = (int) (k & 0xFFFFF) - 512;
            if (!(x >= 0 && x <= 1 && z >= 0 && z <= 1)) {
                columns.add(new int[]{x, c.getValue() - 1, z});
            }
        }
        columns.sort((p, q) -> p[0] != q[0] ? p[0] - q[0] : p[2] - q[2]);
        Random random = new Random(tremor.core.math.SeedMix.of(tremor.core.math.SeedMix.of(seed, 77), index));
        java.util.Collections.shuffle(columns, random);
        List<Integer> lengths = new ArrayList<>();
        for (int n = 1; n <= CLUSTER_LINKS; n++) {
            lengths.add(n);
        }
        java.util.Collections.shuffle(lengths, random);
        List<int[]> taken = new ArrayList<>(List.of(lamp, rope));
        List<int[]> out = new ArrayList<>();
        // Apart from one another if the shell is wide enough, else only each in a column of its own.
        for (int apart = 2; apart >= 1 && out.size() < CLUSTER; apart--) {
            for (int[] c : columns) {
                if (out.size() == CLUSTER) {
                    break;
                }
                boolean clear = true;
                for (int[] t : taken) {
                    clear &= Math.max(Math.abs(t[0] - c[0]), Math.abs(t[2] - c[2])) >= apart;
                }
                if (clear) {
                    taken.add(c);
                    out.add(new int[]{c[0], c[1], c[2], lengths.get(out.size())});
                }
            }
        }
        return out;
    }

    private static double dist(int[] c) {
        double dx = c[0] + 0.5 - 1, dy = c[1] + 0.5 - 1, dz = c[2] + 0.5 - 1;
        return dx * dx + dy * dy + dz * dz;
    }

    private static void put(Map<Long, Integer> cells, int x, int y, int z, int kind) {
        cells.putIfAbsent(key(x, y, z), kind);
    }

    private static long key(int x, int y, int z) {
        return (long) (x + 512) << 40 | (long) (y + 512) << 20 | (z + 512);
    }
}
