package tremor.awakening;

import tremor.core.noise.PerlinNoise;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Shape of the rift a huge tremor leaves where it swallowed a player, instead of the round crater of
 * {@link CraterShape}: a long fissure along the way it came. Plain Java, unit-tested directly; what is actually dug out
 * of it is up to {@link CraterRules}, as for a crater. Every number here is provisional, for the user to decide
 * (docs/design/rift.md).
 * <p>
 * It runs along its axis ({@code yaw}, as Minecraft's: 0 faces south, 90 west) {@code front} blocks ahead of the
 * swallow point and {@code back} behind it, the two unequal by up to {@value #ASYMMETRY} of half its length. Its centre
 * line goes through the swallow point and wanders sideways by smooth noise (some {@value #WANDER} blocks) with a finer
 * zigzag on it ({@value #ZIGZAG}). Away from its ends it is {@value #MIN_WIDTH} to {@value #MAX_WIDTH} blocks wide, the
 * width changing along it by noise and shared unequally between its two walls; it is deepest at the swallow point
 * ({@link #depth}) and tapers towards both ends, in width (to {@value #TIP_WIDTH} at its tips) and in depth; its floor
 * lies a block higher or lower here and there. Its walls are steep and jagged: along stretches of a wall picked by
 * noise its outer columns stop part of the way down (a ledge), along others the wall goes out a block or two under a
 * lip of ground (the column begins {@value #ROOF_MIN} to {@value #ROOF_MAX} blocks under its top, {@link #roofAt}: an
 * overhang). Side cracks
 * branch off it ({@value #MIN_CRACKS} to {@value #MAX_CRACKS}): from its centre line out through a wall at a slant and
 * some blocks beyond it, narrow, shallower than the rift and tapering to their tips. The floor is covered by one or two
 * layers of rubble, uneven by noise ({@link #rubbleAt}); the ledges, the overhangs and the cracks are not. The ground
 * splits from the swallow point towards the ends ({@link #delayAt}).
 * <p>
 * The noise follows from the seed: the same seed, length and yaw give the same rift. No column lies farther than
 * {@link #reach} from the swallow point on either axis.
 */
public final class RiftShape implements CraterRules.Shape {
    /** Its length when none is asked for: from this up to {@value #MAX_LENGTH}, by the seed. */
    public static final int MIN_LENGTH = 40;
    public static final int MAX_LENGTH = 60;
    /** The shortest one asked for. */
    public static final int SHORTEST = 8;
    /** How deep it goes at the swallow point: from this up to {@value #MAX_DEPTH}, by the seed. */
    static final int MIN_DEPTH = 20;
    static final int MAX_DEPTH = 40;
    /** Its width away from its ends, the least and the most. */
    static final double MIN_WIDTH = 3;
    static final double MAX_WIDTH = 9;
    /**
     * Its width at its tips and at those of its cracks: running slantwise across the blocks it still covers blocks
     * side by side, never only corner to corner.
     */
    static final double TIP_WIDTH = 2;
    /** How much longer one half of it is than the other, at most (of half its length). */
    static final double ASYMMETRY = 0.15;
    /** The centre line wanders sideways about this many blocks, over this many blocks along it. */
    static final double WANDER = 3;
    private static final double WANDER_SCALE = 16;
    /** And zigzags by about this much, over this many blocks. */
    static final double ZIGZAG = 0.8;
    private static final double ZIGZAG_SCALE = 3.5;
    /** The width changes over this many blocks along it. */
    private static final double WIDTH_SCALE = 10;
    /** Each wall takes half of the width, give or take this much of it, changing over this many blocks. */
    private static final double SHARE = 0.18;
    private static final double SHARE_SCALE = 7;
    /** The depth by the distance {@code t} from the swallow point (1 at an end): {@code 1 - t^2}. */
    /** The depth along it is bent by noise by up to this much of it, over this many blocks. */
    private static final double DEPTH_NOISE = 0.15;
    private static final double DEPTH_SCALE = 8;
    /** The width by the distance from the swallow point: {@code sqrt(1 - t^}{@value}{@code )}. */
    private static final double TAPER_POWER = 3;
    /** The floor lies up to this many blocks higher or lower, column by column (noise over this many blocks). */
    private static final double FLOOR_ROUGHNESS = 1.2;
    private static final double FLOOR_SCALE = 3;
    /** A rift (or a crack) is at least this deep where it is at all. */
    private static final int SHALLOWEST = 2;
    /**
     * A ledge: where a wall's ledge noise is over {@value #LEDGE_ABOVE}, its columns farther than {@value #LEDGE_FROM} of
     * its half width from the centre line stop at {@value #LEDGE_MIN} to {@value #LEDGE_MAX} of the depth; only on a
     * wall {@value #LEDGE_WALL} blocks or more from the centre line. The noise changes over {@value #LEDGE_SCALE}
     * blocks.
     */
    private static final double LEDGE_ABOVE = 0.15;
    private static final double LEDGE_FROM = 0.55;
    private static final double LEDGE_MIN = 0.3;
    private static final double LEDGE_MAX = 0.65;
    private static final double LEDGE_WALL = 2;
    private static final double LEDGE_SCALE = 7;
    /**
     * An overhang: where a wall's overhang noise is over {@value #OVERHANG_ABOVE}, the wall goes out up to
     * {@value #BULGE} blocks under a lip {@value #ROOF_MIN} to {@value #ROOF_MAX} blocks thick, down to
     * {@value #UNDER_MIN} to {@value #UNDER_MAX} of the depth; only where the rift is {@value #OVERHANG_DEPTH} deep or
     * more, and beside a column open deeper than the lip. The noise changes over {@value #OVERHANG_SCALE} blocks.
     */
    private static final double OVERHANG_ABOVE = 0.2;
    private static final double BULGE = 2;
    static final int ROOF_MIN = 2;
    static final int ROOF_MAX = 4;
    private static final double UNDER_MIN = 0.5;
    private static final double UNDER_MAX = 0.85;
    private static final int OVERHANG_DEPTH = 8;
    private static final double OVERHANG_SCALE = 6;
    /** How many side cracks branch off. */
    static final int MIN_CRACKS = 2;
    static final int MAX_CRACKS = 5;
    /** A crack leaves the axis at this many degrees, forwards or backwards. */
    private static final double CRACK_MIN_ANGLE = 35;
    private static final double CRACK_MAX_ANGLE = 75;
    /** It goes this many blocks beyond the wall. */
    private static final double CRACK_MIN_LENGTH = 4;
    private static final double CRACK_MAX_LENGTH = 11;
    /** It is this wide where it leaves the rift, {@value #TIP_WIDTH} at its tip. */
    private static final double CRACK_MIN_WIDTH = 2.4;
    private static final double CRACK_MAX_WIDTH = 3.4;
    /** It branches off at most this far (of the rift's half length) from the swallow point. */
    private static final double CRACK_SPREAD = 0.7;
    /** It goes down this much of the rift's depth where it branches off, {@value #SHALLOWEST} at its tip. */
    private static final double CRACK_DEPTH = 0.5;
    /** It wiggles sideways by up to this many blocks. */
    private static final double CRACK_WIGGLE = 0.5;
    /** Rubble as on a crater's bottom: noise over the columns, a second layer above {@value #SECOND_LAYER}. */
    private static final double RUBBLE_FREQUENCY = 0.45;
    private static final double SECOND_LAYER = 0.1;
    /** The rubble leaves the floor this many blocks below the swallow point's height at least. */
    private static final int RUBBLE_ROOM = 3;
    /** A column waits this many layers for every block it lies from the swallow point along the axis. */
    static final double SPLIT = 0.5;
    /** The noise seldom goes far from 0: amplified by this, cut at -1 and 1 (as the crater's). */
    private static final double GAIN = 2.2;

    private final int length;
    private final int depth;
    private final double front;
    private final double back;
    /** The axis, and the way across it. */
    private final double ux, uz;
    private final long seed;
    /** How much wider than {@link #MIN_WIDTH} to {@link #MAX_WIDTH} it is away from its ends (1: as those say). */
    private final double wide;
    /** Offsets into the (unseeded, 256-periodic) noise, from the seed. */
    private final double wanderAt, zigzagAt, widthAt, shareAt, depthAt, floorAt, rubbleAt, plane;
    /** A wall's offsets, the wall on the side of negative {@code across} first. */
    private final double[] ledgeAt = new double[2], ledgeDepthAt = new double[2], overhangAt = new double[2],
            roofAt = new double[2], underAt = new double[2];
    private final List<Crack> cracks = new ArrayList<>();
    /** What a column may be in, in the rift's own coordinates: along the axis and across it. */
    private final double minAlong, maxAlong, minAcross, maxAcross;
    private final int reach;

    /** One side crack: where it leaves the centre line, its way (along, across), length, width there and depth. */
    private record Crack(double along, double across, double wayAlong, double wayAcross, double length,
                         double halfWidth, double depth, double wiggleAt) {
    }

    /** What a column is: how deep it goes, under how thick a lip, and whether it is the floor (rubble goes on it). */
    private record Cut(int depth, int roof, boolean floor) {
        static final Cut NONE = new Cut(0, 0, false);
    }

    /**
     * @param length blocks from end to end; 0 for one of {@value #MIN_LENGTH} to {@value #MAX_LENGTH} by the seed
     * @param yaw    the way along it, as Minecraft's yaw (degrees)
     * @param seed   picks its depth (and length) and its roughness
     * @throws IllegalArgumentException for a length other than 0 and shorter than {@value #SHORTEST}
     */
    public RiftShape(int length, double yaw, long seed) {
        this(length, yaw, seed, 1);
    }

    /** {@link #RiftShape(int, double, long)} {@code widen} times as wide away from its ends (its tips as they are). */
    public RiftShape(int length, double yaw, long seed, double widen) {
        this.wide = widen;
        if (length != 0 && length < SHORTEST) {
            throw new IllegalArgumentException("length " + length);
        }
        SplittableRandom random = new SplittableRandom(seed);
        this.seed = seed;
        this.length = length != 0 ? length : MIN_LENGTH + random.nextInt(MAX_LENGTH - MIN_LENGTH + 1);
        depth = MIN_DEPTH + random.nextInt(MAX_DEPTH - MIN_DEPTH + 1);
        front = this.length / 2.0 * (1 + ASYMMETRY * (2 * random.nextDouble() - 1));
        back = this.length - front;
        double radians = Math.toRadians(yaw);
        ux = -Math.sin(radians);
        uz = Math.cos(radians);
        wanderAt = random.nextDouble(256);
        zigzagAt = random.nextDouble(256);
        widthAt = random.nextDouble(256);
        shareAt = random.nextDouble(256);
        depthAt = random.nextDouble(256);
        floorAt = random.nextDouble(256);
        rubbleAt = random.nextDouble(256);
        plane = random.nextDouble(256);
        for (int side = 0; side < 2; side++) {
            ledgeAt[side] = random.nextDouble(256);
            ledgeDepthAt[side] = random.nextDouble(256);
            overhangAt[side] = random.nextDouble(256);
            roofAt[side] = random.nextDouble(256);
            underAt[side] = random.nextDouble(256);
        }
        int count = MIN_CRACKS + random.nextInt(MAX_CRACKS - MIN_CRACKS + 1);
        for (int i = 0; i < count; i++) {
            double along = (2 * random.nextDouble() - 1) * CRACK_SPREAD;
            along *= along >= 0 ? front : back;
            double angle = Math.toRadians(CRACK_MIN_ANGLE + (CRACK_MAX_ANGLE - CRACK_MIN_ANGLE) * random.nextDouble());
            double wayAlong = (random.nextBoolean() ? 1 : -1) * Math.cos(angle);
            int side = random.nextBoolean() ? 1 : -1;
            double wayAcross = side * Math.sin(angle);
            // From the centre line through the wall (slantwise) and on beyond it.
            double wall = halfWidth(along, side) / Math.sin(angle);
            double beyond = CRACK_MIN_LENGTH + (CRACK_MAX_LENGTH - CRACK_MIN_LENGTH) * random.nextDouble();
            double width = CRACK_MIN_WIDTH + (CRACK_MAX_WIDTH - CRACK_MIN_WIDTH) * random.nextDouble();
            cracks.add(new Crack(along, centre(along), wayAlong, wayAcross, wall + beyond, width / 2,
                    Math.max(SHALLOWEST + 1, CRACK_DEPTH * depthAlong(along)), random.nextDouble(256)));
        }
        // The box of all it may reach: its walls (an overhang beyond them), the tips of its cracks.
        double minA = -back, maxA = front, minC = 0, maxC = 0;
        for (double along = -back; along <= front; along += 0.5) {
            double centre = centre(along);
            double slope = centre(along + 0.5) - centre(along - 0.5);
            double aslant = Math.sqrt(1 + slope * slope);
            minC = Math.min(minC, centre - halfWidth(along, -1) * aslant - BULGE);
            maxC = Math.max(maxC, centre + halfWidth(along, 1) * aslant + BULGE);
        }
        for (Crack crack : cracks) {
            double tipAlong = crack.along + crack.length * crack.wayAlong;
            double tipAcross = crack.across + crack.length * crack.wayAcross;
            double wide = crack.halfWidth + CRACK_WIGGLE;
            minA = Math.min(minA, Math.min(crack.along, tipAlong) - wide);
            maxA = Math.max(maxA, Math.max(crack.along, tipAlong) + wide);
            minC = Math.min(minC, Math.min(crack.across, tipAcross) - wide);
            maxC = Math.max(maxC, Math.max(crack.across, tipAcross) + wide);
        }
        minAlong = minA - 1;
        maxAlong = maxA + 1;
        minAcross = minC - 1;
        maxAcross = maxC + 1;
        double far = 0;
        for (double along : new double[]{minAlong, maxAlong}) {
            for (double across : new double[]{minAcross, maxAcross}) {
                far = Math.max(far, Math.max(Math.abs(along * ux - across * uz), Math.abs(along * uz + across * ux)));
            }
        }
        reach = (int) Math.ceil(far);
    }

    /**
     * How far (blocks, x and z) to move the swallow point sideways off its axis, the least either way, so that nothing
     * of the rift is dug within {@code radius} of the place {@code (px, pz)} (blocks from the swallow point as it was):
     * a pool there stays on whole ground at its lip. {@code {0, 0}} if it is spared already; null if no shift within
     * twice the reach spares it.
     */
    public int[] sparing(double px, double pz, double radius) {
        for (int k = 0; k <= 2 * reach; k++) {
            for (int side = 1; side >= (k == 0 ? 1 : -1); side -= 2) {
                int ox = (int) Math.round(side * k * uz), oz = (int) Math.round(-side * k * ux);
                if (spares(px - ox, pz - oz, radius)) {
                    return new int[]{ox, oz};
                }
            }
        }
        return null;
    }

    /** Whether nothing is dug within {@code radius} of {@code (px, pz)} (blocks from the swallow point). */
    boolean spares(double px, double pz, double radius) {
        int r = (int) Math.ceil(radius), cx = (int) Math.floor(px), cz = (int) Math.floor(pz);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz <= radius * radius && depthAt(cx + dx, cz + dz) > 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Blocks from end to end. */
    public int length() {
        return length;
    }

    /** Blocks it goes down at the swallow point, its deepest column. */
    @Override
    public int depth() {
        return depth;
    }

    @Override
    public int reach() {
        return reach;
    }

    @Override
    public int depthAt(int dx, int dz) {
        return dx == 0 && dz == 0 ? depth : cut(dx, dz).depth;
    }

    @Override
    public int roofAt(int dx, int dz) {
        return cut(dx, dz).roof;
    }

    /** One or two layers on its floor, none on a ledge, under an overhang, in a crack, nor outside it. */
    @Override
    public int rubbleAt(int dx, int dz) {
        Cut cut = cut(dx, dz);
        int room = depthAt(dx, dz) - RUBBLE_ROOM;
        if (!cut.floor && !(dx == 0 && dz == 0) || room <= 0) {
            return 0;
        }
        double noise = PerlinNoise.noise(rubbleAt + RUBBLE_FREQUENCY * dx, rubbleAt + RUBBLE_FREQUENCY * dz,
                plane + 0.75);
        return Math.min(room, noise > SECOND_LAYER ? 2 : 1);
    }

    /** {@value #SPLIT} of a layer for every block along the axis from the swallow point, and 0 to 3 at random. */
    @Override
    public int delayAt(int dx, int dz) {
        return (int) Math.round(Math.abs(along(dx, dz)) * SPLIT) + CraterShape.jitter(seed, dx, dz);
    }

    /**
     * The columns of its centre line, from the swallow point to both ends, each {@code {dx, dz, blocks from the swallow
     * point along the axis}}, the nearest first; one beside another (also where the line steps sideways).
     */
    public List<int[]> line() {
        List<int[]> line = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (int way : new int[]{1, -1}) {
            int lastX = 0;
            int lastZ = 0;
            for (double along = 0; along <= (way > 0 ? front : back); along += 0.25) {
                double a = way * along;
                double c = centre(a);
                int dx = (int) Math.round(a * ux - c * uz);
                int dz = (int) Math.round(a * uz + c * ux);
                if (depthAt(dx, dz) == 0) {
                    continue;
                }
                if (dx != lastX && dz != lastZ) {
                    // A step aside as well as on: the block between, so the line runs on side by side.
                    int bx = depthAt(dx, lastZ) > 0 ? dx : lastX;
                    int bz = bx == dx ? lastZ : dz;
                    if (seen.add((long) bx << 32 | (bz & 0xFFFFFFFFL))) {
                        line.add(new int[]{bx, bz, (int) Math.round(along)});
                    }
                }
                if (seen.add((long) dx << 32 | (dz & 0xFFFFFFFFL))) {
                    line.add(new int[]{dx, dz, (int) Math.round(along)});
                }
                lastX = dx;
                lastZ = dz;
            }
        }
        line.sort(Comparator.comparingInt(point -> point[2]));
        return line;
    }

    @Override
    public String toString() {
        return String.format(java.util.Locale.ROOT, "rift %d long (%.0f ahead, %.0f behind), %d deep, %d cracks", length,
                front, back, depth, cracks.size());
    }

    // ---- the shape ----

    private double along(int dx, int dz) {
        return dx * ux + dz * uz;
    }

    private Cut cut(int dx, int dz) {
        double a = along(dx, dz);
        double c = -dx * uz + dz * ux;
        if (a < minAlong || a > maxAlong || c < minAcross || c > maxAcross) {
            return Cut.NONE;
        }
        Cut open = open(a, c);
        if (open.depth > 0) {
            // A block of its tip touching the rest only at a corner is left: the rift is one hollow.
            return opensBeside(dx, dz, 0) ? open : Cut.NONE;
        }
        return overhang(dx, dz, a, c);
    }

    /** Whether a column beside {@code dx, dz} is open from the top deeper than {@code roof}. */
    private boolean opensBeside(int dx, int dz, int roof) {
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] step : sides) {
            int x = dx + step[0];
            int z = dz + step[1];
            if (open(along(x, z), -x * uz + z * ux).depth > roof) {
                return true;
            }
        }
        return false;
    }

    /** A column of the rift or of a crack, open from the top; {@link Cut#NONE} for any other. */
    private Cut open(double a, double c) {
        Cut rift = rift(a, c);
        int crack = crack(a, c);
        return crack > rift.depth ? new Cut(Math.min(depth, crack), 0, false) : rift;
    }

    private Cut rift(double a, double c) {
        double down = depthAlong(a);
        if (down <= 0) {
            return Cut.NONE;
        }
        double off = c - centre(a);
        int side = off < 0 ? -1 : 1;
        // As wide across its own way as across the axis: where the centre line runs aslant, wider across the axis.
        double slope = centre(a + 0.5) - centre(a - 0.5);
        double half = halfWidth(a, side) * Math.sqrt(1 + slope * slope);
        if (Math.abs(off) >= half) {
            return Cut.NONE;
        }
        int wall = side < 0 ? 0 : 1;
        if (half >= LEDGE_WALL && Math.abs(off) > LEDGE_FROM * half && wave(a / LEDGE_SCALE, ledgeAt[wall]) > LEDGE_ABOVE) {
            double ledge = LEDGE_MIN + (LEDGE_MAX - LEDGE_MIN) * (0.5 + 0.5 * wave(a / 5, ledgeDepthAt[wall]));
            return new Cut(clamp(down * ledge), 0, false);
        }
        double rough = FLOOR_ROUGHNESS * Math.max(-1, Math.min(1, GAIN * PerlinNoise.noise(floorAt + a / FLOOR_SCALE,
                floorAt + c / FLOOR_SCALE, plane + 0.25)));
        return new Cut(clamp(down + rough), 0, true);
    }

    /** How deep a crack goes at the column; 0 outside every crack. */
    private int crack(double a, double c) {
        int deepest = 0;
        for (Crack crack : cracks) {
            double da = a - crack.along;
            double dc = c - crack.across;
            double s = da * crack.wayAlong + dc * crack.wayAcross;
            if (s < 0 || s > crack.length) {
                continue;
            }
            double t = s / crack.length;
            double q = -da * crack.wayAcross + dc * crack.wayAlong - CRACK_WIGGLE * wave(s / 2.5, crack.wiggleAt);
            if (Math.abs(q) < Math.max(TIP_WIDTH / 2, crack.halfWidth * (1 - 0.5 * t))) {
                deepest = Math.max(deepest, clamp(crack.depth * Math.pow(1 - t, 1.3)));
            }
        }
        return deepest;
    }

    /** A column just beyond a wall where the wall goes out under a lip; {@link Cut#NONE} for any other. */
    private Cut overhang(int dx, int dz, double a, double c) {
        double down = depthAlong(a);
        if (down < OVERHANG_DEPTH) {
            return Cut.NONE;
        }
        double off = c - centre(a);
        int side = off < 0 ? -1 : 1;
        int wall = side < 0 ? 0 : 1;
        double noise = wave(a / OVERHANG_SCALE, overhangAt[wall]);
        double bulge = BULGE * (noise - OVERHANG_ABOVE) / (1 - OVERHANG_ABOVE);
        if (noise <= OVERHANG_ABOVE || Math.abs(off) - halfWidth(a, side) >= bulge) {
            return Cut.NONE;
        }
        int roof = ROOF_MIN + (int) Math.round((ROOF_MAX - ROOF_MIN) * (0.5 + 0.5 * wave(a / 4, roofAt[wall])));
        int under = clamp(down * (UNDER_MIN + (UNDER_MAX - UNDER_MIN) * (0.5 + 0.5 * wave(a / 5, underAt[wall]))));
        if (under < roof + 2) {
            return Cut.NONE;
        }
        // Hollowed out from the rift: beside it a column open deeper than the lip.
        return opensBeside(dx, dz, roof) ? new Cut(under, roof, false) : Cut.NONE;
    }

    /** The distance of the end on the side of {@code a} from the swallow point: 0 there, 1 at an end. */
    private double t(double a) {
        return a >= 0 ? a / front : -a / back;
    }

    /** How far the centre line lies across the axis at {@code a}: 0 at the swallow point. */
    private double centre(double a) {
        return WANDER * (wave(a / WANDER_SCALE, wanderAt) - wave(0, wanderAt))
                + ZIGZAG * (wave(a / ZIGZAG_SCALE, zigzagAt) - wave(0, zigzagAt));
    }

    /** How far the wall on {@code side} (-1 or 1) of the centre line lies from it at {@code a}; 0 beyond an end. */
    private double halfWidth(double a, int side) {
        double t = t(a);
        if (t >= 1) {
            return 0;
        }
        double width = wide * (MIN_WIDTH + (MAX_WIDTH - MIN_WIDTH) * (0.5 + 0.5 * wave(a / WIDTH_SCALE, widthAt)));
        width = Math.max(TIP_WIDTH, width * Math.sqrt(1 - Math.pow(t, TAPER_POWER)));
        double share = 0.5 + SHARE * wave(a / SHARE_SCALE, shareAt);
        return width * (side < 0 ? share : 1 - share);
    }

    /** How deep the rift goes at {@code a} on its floor, before its roughness: the full depth at the swallow point. */
    private double depthAlong(double a) {
        double t = t(a);
        if (t >= 1) {
            return 0;
        }
        double bend = 1 + DEPTH_NOISE * (wave(a / DEPTH_SCALE, depthAt) - wave(0, depthAt)) / 2;
        return depth * (1 - t * t) * bend;
    }

    /** A depth in whole blocks: at least {@value #SHALLOWEST}, never deeper than the rift. */
    private int clamp(double down) {
        return (int) Math.max(SHALLOWEST, Math.min(depth, Math.round(down)));
    }

    /** Smooth noise from -1 to 1 along a line of the noise at {@code at}, amplified and cut. */
    private double wave(double x, double at) {
        return Math.max(-1, Math.min(1, GAIN * PerlinNoise.noise(at + x, at * 0.618 + 0.37, plane)));
    }
}
