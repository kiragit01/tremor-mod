package tremor.core.clot;

import tremor.core.depth.DepthLook;

import java.util.ArrayList;
import java.util.List;

/**
 * A mock (the owner, 2026-12-22: «я думал именно кольца с глазами будут в упор подлетать а не сердце архангела»): the rings
 * the big creature lets down to a player's very eyes ({@link Visit}): three, one within another about one middle, each
 * turning its own way and set with eyes that all look at that player. As they come the least turns over till its rim is
 * before the face, an eye of it right there, and the two others pass round the head. Every piece is a whole block and none
 * lies in another, however the rings lean. Plain Java; blocks from the point the player's eyes are at.
 */
public final class Rings {
    /** Their radii, how big and how many their eyes are. An eye turns every way: no ring reaches where another's eyes do. */
    private static final double[] R = {4.4, 7.6, 10.7}, EYE = {1.9, 1.6, 1.6};
    private static final int[] EYES = {6, 10, 14};
    /** The blocks between two eyes, three abreast: how far from the middle between them (degrees). */
    private static final double[][] LINKS = {{0}, {-3.95, 3.95}, {-2.85, 2.85}};
    /** How far the two outer ones lean (degrees): up in the sky; by the head of one who looks level; of one who looks up. */
    private static final double[][] LEANS = {{24, 10, 50}, {16, 8, 34}};
    /** Lower over the level than this (its sine) they do not come from: there is the ground. */
    public static final double LEAST = 0.24;

    public final int count;
    /** Which ring it is of, and which of the three abreast it is: -1, 0, 1. */
    public final byte[] ring, row;
    public final boolean[] eye;
    public final double[] x, y, z, size;
    /** How it is turned: its own x, y and z axis in the columns. */
    public final double[][] turned;
    private final double[] angle, side;

    public Rings(int seed) {
        List<double[]> made = new ArrayList<>(); // {ring, row, eye, angle, to the side, size}
        for (int w = 0; w < R.length; w++) {
            for (int i = 0; i < EYES[w]; i++) {
                made.add(new double[]{w, 0, 1, 2 * Math.PI * i / EYES[w], 0, EYE[w]});
                for (double off : LINKS[w]) {
                    double a = 2 * Math.PI * (i + 0.5) / EYES[w] + Math.toRadians(off);
                    made.add(new double[]{w, 0, 0, a, 0, 0.9});
                    for (int row = -1; row <= 1; row += 2) { // its sides worn away here and there
                        double there = DepthLook.unit(made.size(), row, w, seed), big = 0.5 + 0.35 * DepthLook.unit(made.size(), row, w, seed + 1);
                        if (there > 0.25) {
                            made.add(new double[]{w, row, 0, a, row * (0.49 + big / 2), big});
                        }
                    }
                }
            }
        }
        count = made.size();
        ring = new byte[count];
        row = new byte[count];
        eye = new boolean[count];
        x = new double[count];
        y = new double[count];
        z = new double[count];
        size = new double[count];
        angle = new double[count];
        side = new double[count];
        turned = new double[count][9];
        for (int j = 0; j < count; j++) {
            double[] m = made.get(j);
            ring[j] = (byte) m[0];
            row[j] = (byte) m[1];
            eye[j] = m[2] > 0;
            angle[j] = m[3];
            side[j] = m[4];
            size[j] = m[5];
        }
    }

    /**
     * Puts every piece where it is {@code s} seconds after the sky lit up.
     *
     * @param wayX,wayZ the level way the player looks (a unit vector)
     * @param up        how high over the level that is (its sine), {@link #LEAST} or more: they come out of the middle of
     *                  the sky and end up there, before the face
     * @param ex,ey,ez  where the player's eyes are now
     */
    public void pose(double s, double wayX, double wayZ, double up, double ex, double ey, double ez) {
        double t = s - Visit.LOW, off = Math.abs(t), near = Clot.smooth((1.2 - off) / 0.8), over = Math.max(0, (up - LEAST) / (1 - LEAST));
        // The way to their middle, u; e, square to it, about which the least ring turns over; f, square to both.
        double level = near * Math.sqrt(Math.max(0, 1 - up * up)), high = 1 + (up - 1) * near, l = Math.hypot(level, high);
        level /= l;
        high /= l;
        double[] u = {wayX * level, high, wayZ * level}, rises = {-wayX * high, level, -wayZ * high}, across = cross(u, rises);
        double skew = 1.42 - 0.82 * over, far = Visit.rings(s); // for one who looks level it lies level
        double[] e = mix(rises, Math.cos(skew), across, Math.sin(skew)), f = cross(u, e);
        double[][] first = new double[3][], next = new double[3][], axis = new double[3][];
        // Edge on to the player when nearest, an eye of it the foremost; it comes and goes turning over, the same way round.
        double a = Math.PI / 2 + Math.signum(t) * 1.2 * Clot.smooth((off - 0.25) / 0.9);
        first[0] = mix(f, Math.cos(a), u, -Math.sin(a));
        next[0] = e;
        axis[0] = mix(u, Math.cos(a), f, Math.sin(a));
        for (int w = 1; w < 3; w++) {
            // In the sky their leaning goes round and round; by the player the one is raised on their side of it, clear of
            // the head, and so is the other for who looks level; on its far side for who looks up.
            double[] of = LEANS[w - 1];
            double by = (of[1] + (of[2] - of[1]) * over) * near, to = w == 1 ? 0.8 + t : 4.4 - 0.7 * t, turn = w == 1 ? 0.7 * t : Math.PI * Math.min(1, 1.5 * over) - 0.6 * t;
            double lx = of[0] * (1 - near) * Math.cos(to) + by * (wayX * Math.cos(turn) - wayZ * Math.sin(turn)),
                    lz = of[0] * (1 - near) * Math.sin(to) + by * (wayZ * Math.cos(turn) + wayX * Math.sin(turn));
            double lean = Math.toRadians(Math.hypot(lx, lz)), k = Math.sin(lean) / Math.max(1e-6, Math.hypot(lx, lz));
            axis[w] = new double[]{lx * k, Math.cos(lean), lz * k};
            double p = 1 / Math.sqrt(1 - axis[w][0] * axis[w][0]);
            first[w] = new double[]{(1 - axis[w][0] * axis[w][0]) * p, -axis[w][0] * axis[w][1] * p, -axis[w][0] * axis[w][2] * p};
            next[w] = cross(axis[w], first[w]);
        }
        double[] turns = {0.2 * t + Math.signum(t) * 0.8 * Math.pow(Math.max(0, off - 0.4), 2), 0.7 + 0.55 * t, 0.2 - 0.42 * t};
        for (int j = 0; j < count; j++) {
            int w = ring[j];
            double[] n = axis[w], out = mix(first[w], Math.cos(angle[j] + turns[w]), next[w], Math.sin(angle[j] + turns[w]));
            x[j] = u[0] * far + out[0] * R[w] + n[0] * side[j];
            y[j] = u[1] * far + out[1] * R[w] + n[1] * side[j];
            z[j] = u[2] * far + out[2] * R[w] + n[2] * side[j];
            if (!eye[j]) {
                turn(j, out, n, cross(out, n));
                continue;
            }
            // From looking straight back along u with its side along e, the shortest way over to the player's eyes.
            double[] look = {ex - x[j], ey - y[j], ez - z[j]};
            double d = 1 / Math.max(1e-6, Math.sqrt(dot(look, look)));
            look = new double[]{look[0] * d, look[1] * d, look[2] * d};
            double k = -dot(look, e) / Math.max(0.05, 1 - dot(look, u));
            double[] own = {e[0] + (look[0] - u[0]) * k, e[1] + (look[1] - u[1]) * k, e[2] + (look[2] - u[2]) * k};
            turn(j, own, cross(look, own), look);
        }
    }

    private void turn(int j, double[] ax, double[] ay, double[] az) {
        for (int i = 0; i < 3; i++) {
            turned[j][3 * i] = ax[i];
            turned[j][3 * i + 1] = ay[i];
            turned[j][3 * i + 2] = az[i];
        }
    }

    private static double[] mix(double[] a, double p, double[] b, double q) {
        return new double[]{a[0] * p + b[0] * q, a[1] * p + b[1] * q, a[2] * p + b[2] * q};
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }
}
