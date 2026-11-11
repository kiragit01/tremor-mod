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
 * {@code x, z} in {0, 1}, {@code y} in {0, 1}, a faint light in its top; under it the throat, the same 2 by 2 at
 * {@code y = -1}, stays water and opens downward into the open water; the pocket is walled on every side and above,
 * so the water round it never flows in (water does not rise) and the air stays.
 */
public final class DepthShelter {
    /** Kinds of cell: three dark materials, the air of the pocket, and the air with the light in it. */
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
        Random random = new Random(seed * 0x9E3779B97F4A7C15L + index * 0x632BE59BD9B4E019L);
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
                    // The light in one top corner (a different one each), where the head does not go first.
                    boolean light = y == 1 && x == (index & 1) && z == (index >> 1 & 1);
                    out.add(new int[]{x, y, z, light ? LIGHT : AIR});
                }
            }
        }
        // Built from the inside out, so a shelter broken in this order goes from its outside in.
        out.sort((p, q) -> Double.compare(dist(p), dist(q)));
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
