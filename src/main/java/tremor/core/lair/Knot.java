package tremor.core.lair;

import java.util.Random;

import tremor.core.math.SeedMix;
import tremor.core.shape.SwallowBlots;

/**
 * Where a world lair's sleeper lies as a knot of the creature's web (the owner, 2026-11-21: as the web's own knots,
 * anywhere the web runs): on the floor where it sleeps, on the nearest wall beside that place, or on the roof over it
 * (the sleeper itself is where it sleeps under the floor, and hears from there as ever). The face of rock it lies on,
 * its middle there, and where a small one let out of it comes down on the floor (a knot on the floor: its own place). Worked out from the lair's shape and seed alone, by the server and
 * every client alike, with draws of its own: the shape's own draws are left as they were, so a lair already carved
 * keeps its shape. Plain Java.
 */
public final class Knot {
    /** The kinds of place. */
    public static final int FLOOR = 0, WALL = 1, ROOF = 2;
    /** Of the sleepers about this share lies on the roof over its place, this on a wall beside it; the rest on the floor. */
    static final double ROOFS = 0.2, WALLS = 0.38;
    /** A wall is looked for this far from the sleeper's place (blocks across); a roof higher than this is left. */
    static final double WALL_REACH = 6;
    static final int ROOF_REACH = 9;
    /** Off a wall or the roof a small one comes out of it this far out into the air (blocks). */
    static final double OUT = 0.35;
    /** A small one let out of a knot off a wall or the roof pushes out of it this long before it drops (ticks). */
    public static final int OUT_TICKS = 5;
    /** The step to each side, by Direction ordinal: down, up, north, south, west, east. */
    public static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};

    public final int kind;
    /** The block (the lair's, from its mouth) whose face it lies on, and which face (0 down: a roof's, 1 up: a floor's). */
    public final int x, y, z, side;
    /** Its middle on that face, and where a small one let out of it comes down: the floor's top there (the lair's). */
    public final double mx, my, mz, lx, ly, lz;

    private Knot(int kind, int x, int y, int z, int side, double mx, double my, double mz, double lx, double ly, double lz) {
        this.kind = kind;
        this.x = x;
        this.y = y;
        this.z = z;
        this.side = side;
        this.mx = mx;
        this.my = my;
        this.mz = mz;
        this.lx = lx;
        this.ly = ly;
        this.lz = lz;
    }

    /** The knot of sleeper {@code index} of {@code shape}, the lair of seed {@code seed}. */
    public static Knot of(LairShape shape, long seed, int index) {
        int[] s = shape.sleepers.get(index);
        Random random = new Random(SeedMix.of(seed ^ 0x4B4E4F54L, 0x5100 + index));
        double draw = random.nextDouble();
        Knot knot = draw < ROOFS ? roof(shape, s, random) : null;
        if (knot == null && draw < ROOFS + WALLS) {
            knot = wall(shape, s, random);
        }
        return knot != null ? knot
                : new Knot(FLOOR, s[0], s[1] - 1, s[2], 1, s[0] + 0.5, s[1], s[2] + 0.5, s[0] + 0.5, s[1], s[2] + 0.5);
    }

    /** Where a small one let out of it comes out of it (the lair's blocks): its middle, a little out off a wall or roof. */
    public double[] start() {
        double out = kind == FLOOR ? 0 : OUT;
        return new double[]{mx + DX[side] * out, my + DY[side] * out, mz + DZ[side] * out};
    }

    /** How far a small one let out of it falls to the floor once out of it (blocks; none off the floor). */
    public double drop() {
        return kind == FLOOR ? 0 : Math.max(0, start()[1] - ly);
    }

    /**
     * The ticks till a small one let out of it is down on the floor: none off a floor; off a wall or the roof, out of
     * the knot, then its fall (as a thing falls in the game, 0.08 blocks a tick each tick).
     */
    public int lands() {
        return kind == FLOOR ? 0 : OUT_TICKS + (int) Math.ceil(5 * Math.sqrt(drop()));
    }

    /**
     * Whether the block {@code (bx, by, bz)} (the lair's) is the knot's: the block it lies on and those round it on the
     * face's plane, and the layer behind them.
     */
    public boolean covers(int bx, int by, int bz) {
        int dx = bx - x, dy = by - y, dz = bz - z;
        int[] a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        int along = dx * a[0] + dy * a[1] + dz * a[2], across = dx * b[0] + dy * b[1] + dz * b[2];
        int out = dx * DX[side] + dy * DY[side] + dz * DZ[side];
        return Math.abs(along) <= 1 && Math.abs(across) <= 1 && (out == 0 || out == -1);
    }

    /** On the roof over the sleeper's place, if it is low enough and whole round there; else null. */
    private static Knot roof(LairShape shape, int[] s, Random random) {
        int top = shape.roofNear(s[0], s[1], s[2]);
        if (top == Integer.MIN_VALUE || top - s[1] > ROOF_REACH || !whole(shape, s[0], top, s[2], 0)) {
            return null;
        }
        return new Knot(ROOF, s[0], top, s[2], 0, s[0] + 0.3 + 0.4 * random.nextDouble(), top,
                s[2] + 0.3 + 0.4 * random.nextDouble(), s[0] + 0.5, s[1], s[2] + 0.5);
    }

    /**
     * On the nearest wall beside the sleeper's place, a block or two over the floor (each way round from a way of its
     * own, the nearest that is whole round there); else null.
     */
    private static Knot wall(LairShape shape, int[] s, Random random) {
        double turn = random.nextDouble() * 2 * Math.PI;
        int lift = 1 + random.nextInt(2);
        double u = 0.25 + 0.5 * random.nextDouble(), v = 0.25 + 0.5 * random.nextDouble();
        Knot best = null;
        double bestFar = Double.MAX_VALUE;
        for (int k = 0; k < 8; k++) {
            double a = turn + k * Math.PI / 4, cx = Math.cos(a), cz = Math.sin(a);
            int y = s[1] + lift, px = s[0], pz = s[2];
            if (!shape.air(px, y, pz)) {
                continue; // no room a block or two up here: the floor's place itself is under a low roof
            }
            for (double far = 0.25; far <= WALL_REACH && far < bestFar; far += 0.25) {
                int wx = (int) Math.floor(s[0] + 0.5 + cx * far), wz = (int) Math.floor(s[2] + 0.5 + cz * far);
                if (wx == px && wz == pz) {
                    continue;
                }
                if (shape.air(wx, y, wz)) {
                    px = wx;
                    pz = wz;
                    continue;
                }
                // The wall's block; its face looks back at the air it was come to from (across a corner: an open side).
                int dx = px - wx, dz = pz - wz;
                if (dx != 0 && dz != 0) {
                    if (shape.air(wx + dx, y, wz)) {
                        dz = 0;
                    } else {
                        dx = 0;
                    }
                }
                int side = dz < 0 ? 2 : dz > 0 ? 3 : dx < 0 ? 4 : 5;
                if (shape.air(wx + DX[side], y, wz + DZ[side]) && whole(shape, wx, y, wz, side)) {
                    int[] o = SwallowBlots.ORIGIN[side], ua = SwallowBlots.AXIS_U[side], vb = SwallowBlots.AXIS_V[side];
                    double mx = wx + o[0] + ua[0] * u + vb[0] * v, my = y + o[1] + ua[1] * u + vb[1] * v;
                    double mz = wz + o[2] + ua[2] * u + vb[2] * v;
                    int fx = wx + DX[side], fz = wz + DZ[side], floor = shape.floorNear(fx, y, fz);
                    best = floor == Integer.MIN_VALUE
                            ? new Knot(WALL, wx, y, wz, side, mx, my, mz, s[0] + 0.5, s[1], s[2] + 0.5)
                            : new Knot(WALL, wx, y, wz, side, mx, my, mz, fx + 0.5, floor, fz + 0.5);
                    bestFar = far;
                }
                break;
            }
        }
        return best;
    }

    /**
     * Whether the face {@code side} of the block is rock open to the air, and round it on its plane the rock goes on
     * (six at least of the eight round it open to the air, as it is or a step out or in): a knot's body has rock under it.
     */
    private static boolean whole(LairShape shape, int x, int y, int z, int side) {
        int[] a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        int nx = DX[side], ny = DY[side], nz = DZ[side], round = 0;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                boolean open = false;
                for (int k : i == 0 && j == 0 ? new int[]{0} : new int[]{0, 1, -1}) {
                    int bx = x + a[0] * i + b[0] * j + nx * k, by = y + a[1] * i + b[1] * j + ny * k;
                    int bz = z + a[2] * i + b[2] * j + nz * k;
                    open |= !shape.air(bx, by, bz) && shape.air(bx + nx, by + ny, bz + nz);
                }
                if (i == 0 && j == 0 && !open) {
                    return false;
                }
                round += open && (i != 0 || j != 0) ? 1 : 0;
            }
        }
        return round >= 6;
    }
}
