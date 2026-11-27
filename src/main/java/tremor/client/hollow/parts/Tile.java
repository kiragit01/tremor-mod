package tremor.client.hollow.parts;

import tremor.core.shape.SwallowBlots;
import tremor.hollow.parts.SurfacePath;

/**
 * One block's face worth of a hollow part's relief (a mock of the look, {@code tremor.hollow.parts.HollowParts}): 16 by
 * 16 texels on the face's grid as the web lays it ({@link SwallowBlots}), each standing so many texels out of the face
 * at rest ({@link #h}; none: {@link Float#NaN}), of some kind ({@link #role}), so far along its part ({@link #arc}: a
 * cord's blocks from its root, a boil's or a plug's texels from its middle), with its own number ({@link #n}, 0 to 1:
 * which go first as it withers) and its piece of the part ({@link #group}: a strand, a lobe). The face is a real
 * block's, or stands free in the air ({@link #free}: the face of a block that is not there, anywhere along its
 * normal). Plain Java; {@link PartsRenderer} draws it.
 */
public final class Tile {
    /**
     * What a texel is: the dark sheath or outline, flesh, the brighter flesh of a strand's middle or a swelling's top,
     * a boil's hot gash, the lit flesh round it, the darker flesh at a swelling's foot, and the very crest of a turn,
     * a blade or a strand (bright as {@link #BRIGHT}; some of these glint).
     */
    public static final byte RIM = 0, BODY = 1, BRIGHT = 2, CORE = 3, HALO = 4, SHADE = 5, CREST = 6;

    /** The block whose face it is (its low corner), and which face. */
    public final double x, y, z;
    public final int side;
    public final boolean free;
    public final float[] h = new float[256], arc = new float[256], n = new float[256];
    public final byte[] role = new byte[256], group = new byte[256];
    /** A texel with nothing beside it stands on this (texels out of the face): the face itself, or a free one's back. */
    public float floor;
    /** Drawn from behind too (a free one with nothing behind it). */
    public boolean twoSided;
    /** The tiles beside it toward lower and higher u, lower and higher v (null: none, its edge is the part's). */
    public final Tile[] next = new Tile[4];
    /**
     * How each texel stands this frame ({@link Poses}): its height (texels) and look (-1: none). Kept on the tile so
     * that a texel at its edge can be drawn down to the texel of the next tile.
     */
    public final float[] nowHigh = new float[256];
    public final int[] nowLook = new int[256];

    public Tile(double x, double y, double z, int side, boolean free) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.side = side;
        this.free = free;
        java.util.Arrays.fill(h, Float.NaN);
    }

    /** The tile of a real face ({@link SurfacePath#face}). */
    public static Tile on(long face) {
        return new Tile(SurfacePath.x(face), SurfacePath.y(face), SurfacePath.z(face), SurfacePath.side(face), false);
    }

    public boolean has(int cell) {
        return !Float.isNaN(h[cell]);
    }

    /** Sets texel (u, v): the higher of what is there and this. */
    public void set(int u, int v, float height, byte role, float arc, int group) {
        if (u < 0 || u > 15 || v < 0 || v > 15) {
            return;
        }
        int c = v * 16 + u;
        if (has(c) && h[c] > height) {
            return;
        }
        h[c] = height;
        this.role[c] = role;
        this.arc[c] = arc;
        this.group[c] = (byte) group;
        n[c] = number(u, v);
    }

    /** The world's point at (u, v) texels on the face and {@code out} texels out of it. */
    public void point(double u, double v, double out, double[] into) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        into[0] = x + o[0] + (a[0] * u + b[0] * v + SurfacePath.DX[side] * out) / 16;
        into[1] = y + o[1] + (a[1] * u + b[1] * v + SurfacePath.DY[side] * out) / 16;
        into[2] = z + o[2] + (a[2] * u + b[2] * v + SurfacePath.DZ[side] * out) / 16;
    }

    /** Where the world's point lies on the face's grid: {u, v} in texels. */
    public double[] uv(double px, double py, double pz) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        double dx = px - x - o[0], dy = py - y - o[1], dz = pz - z - o[2];
        return new double[]{16 * (dx * a[0] + dy * a[1] + dz * a[2]), 16 * (dx * b[0] + dy * b[1] + dz * b[2])};
    }

    /** A texel's own number, 0 to 1, by where it is in the world. */
    private float number(int u, int v) {
        double[] p = new double[3];
        point(u + 0.5, v + 0.5, 0, p);
        return (float) unit((long) Math.floor(p[0] * 16), (long) Math.floor(p[1] * 16) * 7 + side, (long) Math.floor(p[2] * 16));
    }

    public static double unit(long a, long b, long c) {
        long h = a * 0x9E3779B97F4A7C15L ^ b * 0xC2B2AE3D27D4EB4FL ^ c * 0x165667B19E3779F9L;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 29;
        return (h >>> 11) * 0x1.0p-53;
    }
}
