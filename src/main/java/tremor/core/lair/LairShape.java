package tremor.core.lair;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.IntBinaryOperator;

import tremor.core.math.SeedMix;

/**
 * The shape of a lair in the world ({@code tremor.lair.WorldLairs}), plain Java, the same for the same seed: a big
 * cave whose floor rises toward a ragged rim, the wall bending over into a low dome; the heart in the middle on the
 * floor, a ragged socket of blocks round it; the sleepers round it at their own places; the veins from the heart
 * across the floor to each sleeper and on to the wall and up it; and a ragged tunnel from the cave's edge up to the
 * surface. Blocks relative to the middle column; y relative to the middle's floor (0 is the first air over it).
 */
public final class LairShape {
    /** Never this many steps of tunnel or more: a surface farther up than that is not reached. */
    static final int TUNNEL_MOST = 140;

    public final int radius, height;
    /** No air or wall of the cave lies farther from the middle column than this (blocks, either way). */
    public final int reach;
    private final double[] amp = new double[4], phase = new double[4];
    private final int span;
    /** Per column: the cave's air is {@code floor <= y < ceiling} (none where they meet). */
    private final int[] floor, ceiling;
    /** The sleepers' places {dx, y, dz}, y the first air over the floor there. */
    public final List<int[]> sleepers = new ArrayList<>();
    /** Cells {dx, y, dz} of floor and wall that are veins: from the heart to each sleeper, on to the wall, up it. */
    public final List<int[]> veins = new ArrayList<>();
    /** Cells {dx, y, dz} of the socket round the heart (which is at 0, 0, 0). */
    public final List<int[]> socket = new ArrayList<>();
    /** The tunnel's floor line {x, y, z} from inside the cave to the surface: the way out, and the closing's order. */
    public final List<double[]> tunnel = new ArrayList<>();
    /** The tunnel's air, each cell (packed by {@link #key}) with the point of {@link #tunnel} nearest it. */
    public final Map<Long, Integer> tunnelAir = new HashMap<>();
    /** Whether the tunnel came up to the surface ({@code surface} of the constructor) before TUNNEL_MOST steps. */
    public final boolean open;

    /**
     * @param surface the first air over the ground at column {@code (dx, dz)}, relative to the middle's floor
     */
    public LairShape(long seed, int sleeperCount, IntBinaryOperator surface) {
        Random random = new Random(SeedMix.of(seed, 0x1A12));
        radius = 10 + random.nextInt(4);
        height = 7 + random.nextInt(3);
        for (int i = 0; i < amp.length; i++) {
            amp[i] = 0.4 + random.nextDouble();
            phase[i] = random.nextDouble() * 2 * Math.PI;
        }
        reach = radius + 1;
        span = 2 * reach + 1;
        floor = new int[span * span];
        ceiling = new int[span * span];
        Random grain = new Random(SeedMix.of(seed, 0x6A1));
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                double r = Math.hypot(dx, dz), q = r / rim(Math.atan2(dz, dx));
                int i = index(dx, dz);
                double a = grain.nextDouble(), b = grain.nextDouble();
                if (q >= 1) {
                    continue; // floor == ceiling: no air
                }
                int f = r < 2.5 ? 0 : (int) Math.round(2.2 * q * q * q + (a - 0.5) * 0.9);
                floor[i] = f;
                ceiling[i] = Math.max(f + 1, (int) Math.round(height * Math.sqrt(1 - q * q) * (0.85 + 0.3 * b)));
            }
        }
        // The sleepers: round the heart, each at its own distance, never in a row.
        double turn = random.nextDouble() * 2 * Math.PI;
        for (int s = 0; s < sleeperCount; s++) {
            double a = turn + 2 * Math.PI * s / sleeperCount + (random.nextDouble() - 0.5) * 0.6;
            double d = Math.max(3.6, rim(a) * (0.5 + 0.18 * random.nextDouble()));
            int dx = (int) Math.round(d * Math.cos(a)), dz = (int) Math.round(d * Math.sin(a));
            sleepers.add(new int[]{dx, floorAt(dx, dz), dz});
        }
        for (int[] s : sleepers) {
            vein(random, s);
        }
        // The socket: a ragged clump round the heart, its top left open (it is touched from over it).
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int ring = Math.max(Math.abs(dx), Math.abs(dz));
                if (ring == 1 && random.nextDouble() < 0.85 || ring == 2 && random.nextDouble() < 0.2) {
                    socket.add(new int[]{dx, 0, dz});
                }
                if (ring == 1 && (dx == 0 || dz == 0) && random.nextDouble() < 0.45) {
                    socket.add(new int[]{dx, 1, dz});
                }
            }
        }
        open = tunnel(random, surface);
    }

    /** How far the cave's rim lies from the middle the way of angle {@code a} (radians): ragged, by a few waves. */
    double rim(double a) {
        double sum = 0, most = 0;
        for (int i = 0; i < amp.length; i++) {
            sum += amp[i] * Math.sin((i + 2) * a + phase[i]);
            most += amp[i];
        }
        return radius * (0.8 + 0.2 * (0.5 + 0.5 * sum / most));
    }

    private int index(int dx, int dz) {
        return (dx + reach) * span + dz + reach;
    }

    private boolean inColumns(int dx, int dz) {
        return Math.abs(dx) <= reach && Math.abs(dz) <= reach;
    }

    /** The first air over the floor of column {@code (dx, dz)}; 0 outside the cave. */
    public int floorAt(int dx, int dz) {
        return inColumns(dx, dz) ? floor[index(dx, dz)] : 0;
    }

    /** The first solid cell over the air of column {@code (dx, dz)} (the dome); equal to the floor where there is no air. */
    public int ceilingAt(int dx, int dz) {
        return inColumns(dx, dz) ? ceiling[index(dx, dz)] : 0;
    }

    /** Whether the cell is of the cave's air. */
    public boolean cave(int dx, int y, int dz) {
        return inColumns(dx, dz) && y >= floor[index(dx, dz)] && y < ceiling[index(dx, dz)];
    }

    /** Whether the cell is of the cave's or the tunnel's air. */
    public boolean air(int dx, int y, int dz) {
        return cave(dx, y, dz) || tunnelAir.containsKey(key(dx, y, dz));
    }

    /** A cell packed into one long (each part within 2^20 either way). */
    public static long key(int dx, int y, int dz) {
        return ((long) (dx & 0xFFFFF) << 40) | ((long) (y & 0xFFFFF) << 20) | (dz & 0xFFFFF);
    }

    /** The cell of a {@link #key}: {dx, y, dz}. */
    public static int[] cell(long key) {
        return new int[]{(int) (key << 4 >> 44), (int) (key << 24 >> 44), (int) (key << 44 >> 44)};
    }

    /**
     * A vein from the socket to the sleeper at {@code s} across the floor, wandering, then on past it to the wall
     * and inward up along the dome a few blocks.
     */
    private void vein(Random random, int[] s) {
        double heading = Math.atan2(s[2], s[0]);
        double x = 1.6 * Math.cos(heading), z = 1.6 * Math.sin(heading);
        for (int guard = 0; guard < 60 && Math.hypot(s[0] - x, s[2] - z) > 0.8; guard++) {
            double a = Math.atan2(s[2] - z, s[0] - x) + (random.nextDouble() - 0.5) * 1.3;
            x += Math.cos(a);
            z += Math.sin(a);
            floorCell((int) Math.round(x), (int) Math.round(z));
        }
        double a = heading + (random.nextDouble() - 0.5) * 0.7;
        int lastX = s[0], lastZ = s[2];
        for (int guard = 0; guard < 30; guard++) {
            x += Math.cos(a);
            z += Math.sin(a);
            a += (random.nextDouble() - 0.5) * 0.5;
            int cx = (int) Math.round(x), cz = (int) Math.round(z);
            if (ceilingAt(cx, cz) <= floorAt(cx, cz)) {
                break; // past the rim: the wall
            }
            floorCell(cx, cz);
            lastX = cx;
            lastZ = cz;
        }
        // Up the wall: inward again along the dome, a little aside, from the rim to where the dome stands high.
        double b = a + Math.PI + (random.nextBoolean() ? 0.5 : -0.5);
        x = lastX;
        z = lastZ;
        int up = 3 + random.nextInt(4), prevX = lastX, prevZ = lastZ;
        for (int i = 0; i < up; i++) {
            x += Math.cos(b);
            z += Math.sin(b);
            b += (random.nextDouble() - 0.5) * 0.6;
            int cx = (int) Math.round(x), cz = (int) Math.round(z);
            if (!cave(cx, floorAt(cx, cz), cz)) {
                break;
            }
            // The step of the dome between the column before and this one is wall too.
            for (int y = ceilingAt(prevX, prevZ); y < ceilingAt(cx, cz); y++) {
                veins.add(new int[]{prevX, y, prevZ});
            }
            veins.add(new int[]{cx, ceilingAt(cx, cz), cz});
            prevX = cx;
            prevZ = cz;
        }
    }

    private void floorCell(int dx, int dz) {
        if (Math.max(Math.abs(dx), Math.abs(dz)) > 1 && ceilingAt(dx, dz) > floorAt(dx, dz)) {
            veins.add(new int[]{dx, floorAt(dx, dz) - 1, dz});
        }
    }

    /**
     * The tunnel from inside the cave out its rim and up to the surface, a step of a block across at a time, rising
     * by about 0.6 of a block a step (jumped up as steps), wandering a little either way; about three blocks high and
     * wide, its walls ragged. Returns whether it reached the surface.
     */
    private boolean tunnel(Random random, IntBinaryOperator surface) {
        double way = random.nextDouble() * 2 * Math.PI;
        double x = rim(way) * 0.55 * Math.cos(way), z = rim(way) * 0.55 * Math.sin(way);
        double y = floorAt((int) Math.round(x), (int) Math.round(z));
        double a = way;
        tunnel.add(new double[]{x, y, z});
        boolean open = false;
        for (int i = 0; i < TUNNEL_MOST && !open; i++) {
            a = way + Math.max(-0.9, Math.min(0.9, a + (random.nextDouble() - 0.5) * 0.5 - way));
            x += Math.cos(a);
            z += Math.sin(a);
            int cx = (int) Math.round(x), cz = (int) Math.round(z);
            if (cave(cx, floorAt(cx, cz), cz) && Math.hypot(cx, cz) < rim(Math.atan2(cz, cx)) * 0.9) {
                y = Math.max(y, floorAt(cx, cz)); // still on the cave's floor, never down
            } else {
                y += 0.35 + 0.5 * random.nextDouble();
            }
            tunnel.add(new double[]{x, y, z});
            open = y >= surface.applyAsInt(cx, cz);
        }
        if (open) { // one step more: out on the surface
            tunnel.add(new double[]{x + Math.cos(a), y + 0.5, z + Math.sin(a)});
        }
        for (int i = 0; i < tunnel.size(); i++) {
            double[] p = tunnel.get(i);
            carve(i, p[0], p[1], p[2], random);
            if (i + 1 < tunnel.size()) {
                double[] n = tunnel.get(i + 1);
                carve(i, (p[0] + n[0]) / 2, (p[1] + n[1]) / 2, (p[2] + n[2]) / 2, random);
            }
        }
        return open;
    }

    /** The tunnel's air round the floor point {@code x, y, z} (point {@code i}): a ball of its own size over it. */
    private void carve(int i, double x, double y, double z, Random random) {
        double r = 1.4 + 0.4 * random.nextDouble(), cy = y + 1.4;
        for (int dx = (int) Math.floor(x - r); dx <= (int) Math.ceil(x + r); dx++) {
            for (int dz = (int) Math.floor(z - r); dz <= (int) Math.ceil(z + r); dz++) {
                for (int dy = (int) Math.floor(cy - r); dy <= (int) Math.ceil(cy + r); dy++) {
                    double ex = dx - x, ey = dy + 0.5 - cy, ez = dz - z; // cell middles against the column-centred point
                    if (ex * ex + 0.8 * ey * ey + ez * ez <= r * r) {
                        tunnelAir.putIfAbsent(key(dx, dy, dz), i);
                    }
                }
            }
        }
    }

    /** The point of the tunnel nearest {@code (x, y, z)} (relative blocks) and how far it is: {index, distance}. */
    public double[] nearestTunnel(double x, double y, double z) {
        int best = 0;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < tunnel.size(); i++) {
            double[] p = tunnel.get(i);
            double d = Math.sqrt(sq(p[0] - x) + sq(p[1] + 1 - y) + sq(p[2] - z));
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return new double[]{best, bestD};
    }

    private static double sq(double v) {
        return v * v;
    }
}
