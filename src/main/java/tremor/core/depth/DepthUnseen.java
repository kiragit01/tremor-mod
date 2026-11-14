package tremor.core.depth;

/**
 * What of the Depth's creature the camera cannot see and the renderer therefore need not work out: a copy wholly
 * outside the view, and the faces of a copy turned away from the camera, which the game throws away itself after
 * they are drawn. Leaving them out changes nothing in the picture and takes most of the vertices with it.
 * <p>
 * Everything is given from the camera, in axes a copy's cube is square to: the copy is the unit cube whose lowest
 * corner is at {@code (x, y, z)}.
 */
public final class DepthUnseen {
    /** A copy is out of view once its middle is this far outside a side of the view: its half diagonal and half a block. */
    public static final double OUT = 1.4;
    /**
     * A face counts as turned away once the camera is this far behind it. Not at once: what the game draws from may
     * stand a tenth of a block off the camera (the view's bobbing), and a face seen edge-on is no loss.
     */
    public static final double BEHIND = 0.25;

    private DepthUnseen() {
    }

    /**
     * The faces of the copy at {@code (x, y, z)} turned away from the camera, as bits by the directions' order (down,
     * up, north, south, west, east: {@code -y, +y, -z, +z, -x, +x}).
     */
    public static int away(double x, double y, double z) {
        return (y < -BEHIND ? 1 : 0) | (y + 1 > BEHIND ? 2 : 0) | (z < -BEHIND ? 4 : 0) | (z + 1 > BEHIND ? 8 : 0)
                | (x < -BEHIND ? 16 : 0) | (x + 1 > BEHIND ? 32 : 0);
    }

    /**
     * The view's sides as the body's axes have them: each plane of {@code world} (four numbers each, as
     * {@link #outside} takes them, in the world's axes round the camera) into {@code into}, the body's three axes
     * pointing along {@code f}, {@code up} and {@code side} in the world.
     */
    public static void turned(double[] world, double[] f, double[] up, double[] side, double[] into) {
        for (int n = 0; n + 3 < world.length; n += 4) {
            double a = world[n], b = world[n + 1], c = world[n + 2];
            into[n] = a * f[0] + b * f[1] + c * f[2];
            into[n + 1] = a * up[0] + b * up[1] + c * up[2];
            into[n + 2] = a * side[0] + b * side[1] + c * side[2];
            into[n + 3] = world[n + 3];
        }
    }

    /**
     * Whether everything within {@code r} of the point {@code (x, y, z)} lies outside the view, whose sides are the
     * planes {@code sides} (four numbers each, {@code a, b, c, d}, of unit {@code (a, b, c)}: a point is on the seen
     * side while {@code a x + b y + c z + d} is not negative).
     */
    public static boolean outside(double[] sides, double x, double y, double z, double r) {
        for (int n = 0; n + 3 < sides.length; n += 4) {
            if (sides[n] * x + sides[n + 1] * y + sides[n + 2] * z + sides[n + 3] < -r) {
                return true;
            }
        }
        return false;
    }
}
