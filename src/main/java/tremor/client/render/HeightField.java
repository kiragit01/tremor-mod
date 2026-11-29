package tremor.client.render;

import tremor.core.math.Vec3;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.core.shape.BumpShape;
import tremor.core.shape.Ripple;
import tremor.core.shape.RippleParams;

/**
 * The displacement along the surface normal that one frame draws: the bump (SPEC 6.1) plus, while one runs, the
 * ground ripple of an ALERT freeze (SPEC 8: "по земле вокруг идёт мелкая рябь") centred on the bump. The ripple's
 * distance is measured in space from where it went out ({@link #ringDistance}), so its rings run on over the ground,
 * the walls and the steps they reach as one wave. Pure math, no game classes.
 *
 * @param time      animation clock of the jitter, seconds
 * @param jitter    whether to include the jitter term
 * @param ripple    the ripple running now, null if none (then this is exactly the bump)
 * @param rippleAge seconds since the ripple started; ignored without a ripple
 * @param ringFrame the bump's frame as the ripple went out: its rings stay centred there while the bump moves on, as
 *                  the server's echo does (the user: jumped the ring, found a second later all the same)
 * @param cap       a box of ground the field moves and how far at most, null for none ({@link #capAt})
 */
record HeightField(BumpParams params, BumpFrame frame, double time, boolean jitter, RippleParams ripple,
                   double rippleAge, BumpFrame ringFrame, double[] keep, double[] cap) {
    /** No cut ({@link #cap}). */
    HeightField(BumpParams params, BumpFrame frame, double time, boolean jitter, RippleParams ripple,
                double rippleAge, BumpFrame ringFrame, double[] keep) {
        this(params, frame, time, jitter, ripple, rippleAge, ringFrame, keep, null);
    }

    /** A ripple centred on the bump as it is. */
    HeightField(BumpParams params, BumpFrame frame, double time, boolean jitter, RippleParams ripple,
                double rippleAge) {
        this(params, frame, time, jitter, ripple, rippleAge, frame, null, null);
    }

    /** No trap's column to keep clear ({@link #keep}). */
    HeightField(BumpParams params, BumpFrame frame, double time, boolean jitter, RippleParams ripple,
                double rippleAge, BumpFrame ringFrame) {
        this(params, frame, time, jitter, ripple, rippleAge, ringFrame, null, null);
    }

    /** The ripple alone at {@code (x, y, z)}: for ground only its ring took, beyond the bump's own. */
    double ripple(double x, double y, double z) {
        return ripple == null ? 0 : Ripple.height(ripple, ringDistance(ringFrame, x, y, z), rippleAge) * kept(x, y, z);
    }

    double at(double x, double y, double z) {
        double h = jitter ? BumpShape.height(params, frame, x, y, z, time) : BumpShape.height(params, frame, x, y, z);
        return cut((ripple == null ? h : h + Ripple.height(ripple, ringDistance(ringFrame, x, y, z), rippleAge))
                * kept(x, y, z), x, y, z);
    }

    private double cut(double h, double x, double y, double z) {
        return cap == null ? h : Math.min(h, capAt(cap, x, y, z));
    }

    /**
     * The most a field with the cut {@code cap} may move the ground at {@code (x, y, z)}: {@code cap} holds a box
     * (its least x, y, z, then its most) and a height; within the box that height, outside it nothing. A sleeper in
     * the hollow's wall ({@code tremor.client.hollow.WallSleepers}) moves only the blocks of the wall its solid box
     * spans and never farther out than that box reaches, so that nothing is drawn where a player may stand.
     */
    static double capAt(double[] cap, double x, double y, double z) {
        return x >= cap[0] && y >= cap[1] && z >= cap[2] && x <= cap[3] && y <= cap[4] && z <= cap[5] ? cap[6] : 0;
    }

    /** The share of its height the field keeps at {@code (x, y, z)} for the traps' columns ({@link #clear}). */
    private double kept(double x, double y, double z) {
        return keep == null ? 1 : clear(keep, params.amplitude(), x, y, z);
    }

    /**
     * A trap's column (a thumper on a node, the geophone on top: the owner, 2026-11-20, saw the geophone lifted apart
     * from the node, the column inside the hill) is never lifted: the hill keeps none of its height on it and rises
     * round it, falling away toward it in a funnel, {@value #CLEAR_LEAST} blocks wide and {@value #CLEAR_PER_HEIGHT}
     * more for every block of the hill's {@code height}, up to {@value #CLEAR_MOST}, its rim ragged by the angle.
     * {@code keep} holds five numbers a column: its middle x and z, the y of its foot (the node) and of its top, and how
     * far it is kept (0..1: eased in and out as a column is built or broken). The share kept at {@code (x, y, z)}: 0 on
     * the column, 1 beyond the funnel and over or under the column; several columns multiply.
     */
    static double clear(double[] keep, double height, double x, double y, double z) {
        double reach = Math.min(CLEAR_MOST, CLEAR_LEAST + CLEAR_PER_HEIGHT * Math.max(0, height));
        double far = reach * (1 + CLEAR_RAGGED) + CLEAR_OWN;
        double share = 1;
        for (int i = 0; i + 4 < keep.length; i += 5) {
            double dx = x - keep[i], dz = z - keep[i + 1];
            double d2 = dx * dx + dz * dz;
            if (d2 >= far * far || y < keep[i + 2] - reach || y > keep[i + 3] + CLEAR_OVER) {
                continue;
            }
            double d = Math.sqrt(d2);
            double phase = keep[i] * 12.9898 + keep[i + 1] * 78.233;
            double angle = Math.atan2(dz, dx);
            double ragged = 1 + CLEAR_RAGGED * (0.62 * Math.sin(3 * angle + phase) + 0.38 * Math.sin(5 * angle
                    + 1.7 * phase));
            double t = Math.max(0, Math.min(1, (d - CLEAR_OWN) / (reach * ragged)));
            double s = t * t * (3 - 2 * t);
            share *= 1 - keep[i + 4] * (1 - s);
        }
        return share;
    }

    /** The funnel round a trap's column ({@link #clear}): its width at least and by the hill's height, at most. */
    static final double CLEAR_LEAST = 2.5, CLEAR_PER_HEIGHT = 1.2, CLEAR_MOST = 10;
    /** Within this of the column's middle (blocks) nothing is lifted: the column's own blocks. */
    static final double CLEAR_OWN = 0.6;
    /** The funnel's rim is ragged by up to this share of its width; it is kept clear this far over the column's top. */
    static final double CLEAR_RAGGED = 0.2, CLEAR_OVER = 1.5;

    /**
     * As {@link #at(double, double, double)} for ground that is the bump's own as far as {@code free} blocks off its
     * plane instead of {@link BumpShape#PLANE}: within that it is as on the plane, beyond it fades as ever. A bump
     * fades within a few blocks of its plane so that it leaves alone what lies over and under its ground; a big one
     * crossing a ledge lower than itself left its own ground alone that way, the floor as it came up the ledge's
     * side and the top until it was up, and sank to a part of its height in between. The ripple keeps its own
     * measure, in space. Looked up at the point itself, not moved onto the plane ({@link BumpShape#height(BumpParams,
     * BumpFrame, double, double, double, double, double)}), so a torn hill whose middle sinks into a hollow keeps its
     * own ground as it was.
     */
    double at(double x, double y, double z, double free) {
        if (!(free > BumpShape.PLANE)) {
            return at(x, y, z);
        }
        double h = BumpShape.height(params, frame, x, y, z, jitter ? time : Double.NaN, free);
        return cut((ripple == null ? h : h + Ripple.height(ripple, ringDistance(ringFrame, x, y, z), rippleAge))
                * kept(x, y, z), x, y, z);
    }

    /** A bump facing up (or down) at least this much has its rings run level ({@link Ripple#RING_LEVEL}). */
    static final double RING_LEVEL = Ripple.RING_LEVEL;

    /** The normal of the plane its rings run in ({@link Ripple#ringNormal}). */
    static Vec3 ringNormal(Vec3 normal) {
        return Ripple.ringNormal(normal);
    }

    /**
     * Distance of {@code (x, y, z)} from the frame's centre as its rings measure it: in space, from where they went
     * out, so they run on over every surface they reach as a wave would: across the ground, up a wall from its foot in
     * an arc, down from a wall onto the floor in a half ring, a little behind up a hill (the user: measured in a plane,
     * a wall's ring ran onto the floor as two stripes and a floor's climbed a wall as two blocks).
     */
    static double ringDistance(BumpFrame frame, double x, double y, double z) {
        Vec3 c = frame.center();
        double dx = x - c.x(), dy = y - c.y(), dz = z - c.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
