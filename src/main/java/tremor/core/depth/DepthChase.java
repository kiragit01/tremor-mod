package tremor.core.depth;

/**
 * The creature coming back along the route ({@link DepthRoute}) after the player, head-on: it sets off when the player
 * reaches the first shelter, its head {@value #BEHIND} blocks back along the route (far in the fog, beyond the beam),
 * and comes on evenly,
 * relentlessly, at {@value #SPEED} blocks a second: 4.6 to the 5.6 the brief takes a sprint-swim for, of vanilla's
 * real sprint-swim ({@link DepthRoute#SWIM}), so the player gains on it only while swimming and every second spent
 * breathing costs ground. It eats every shelter its head reaches and catches whoever gets {@value #PAST} blocks past
 * its teeth ({@link #toCatch}). Set off from there, it reaches each shelter some 8 to 5 seconds after a player who
 * breathes no more than they need has left it, so it is seen behind, 20 to 30 blocks off, swallowing the shelter they
 * were just in.
 * Times are seconds since it set off.
 * <p>
 * Where the body is ({@link Pose}): its head on the route, facing along it, the body lying back along that heading;
 * in the first frame the same pose stands for {@link DepthMotion}'s, the body along the world's x.
 */
public final class DepthChase {
    /** {@code CATCH}: beside its head, how near its skin takes a swimmer (and the route chase's front). */
    public static final double SPEED = 3.2, BEHIND = 36, CATCH = 3;
    /**
     * Its open maw's rim, where its teeth stand (blocks from its axis: twice the first maw's 12), and how far past the
     * ring of its teeth a swimmer may get and still swim out ({@code PAST}): the owner, 2026-12-06: «можно было бы даже
     * сделать чтоб игрок мог слегка за линию её зубов попадать и будро успеть выплыть из пасти»; it took them 3 blocks
     * before its front, before they reached its teeth), and then 8, the maw snapping shut on them deep inside (the
     * owner: «пусть прям пасть схлопывается с игроком, получается может вообще и на 8 блоков внутрь можно, чтоб
     * захлопнуть игрока»; it was 2). Beyond the rim its brow takes them at {@code BROW}.
     */
    public static final double MAW_RIM = 24, PAST = 8, BROW = 1;
    /** Its maw opens when its head is within this many blocks of the player, over {@code MAW_SECONDS}. */
    public static final double MAW_NEAR = 40, MAW_SECONDS = 2;
    /** How long a shelter takes to break up once the head reaches it (seconds). */
    public static final double BREAK = 1;

    private DepthChase() {
    }

    /** How far along the route its head is. It stops at the wall. */
    public static double head(DepthRoute r, double seconds) {
        return Math.min(r.length(), r.s(1) - BEHIND + SPEED * Math.max(0, seconds));
    }

    /** When its head reaches point {@code i} of the route (seconds since it set off). */
    public static double reaches(DepthRoute r, int i) {
        return (r.s(i) - (r.s(1) - BEHIND)) / SPEED;
    }

    /** How much is left of shelter {@code i}: 1 until the head reaches it, then less, to 0 a {@link #BREAK} later. */
    public static double left(DepthRoute r, int i, double seconds) {
        return Math.max(0, Math.min(1, 1 - (seconds - reaches(r, i)) / BREAK));
    }

    /** How far open its maw is, {@code since} seconds after its head came within {@link #MAW_NEAR} of the player. */
    public static double maw(double since) {
        double t = Math.max(0, Math.min(1, since / MAW_SECONDS));
        return t * t * (3 - 2 * t);
    }

    /** Its pose at {@code seconds} after it set off: on the route, rising and falling a little as it comes. */
    public static Pose pose(DepthRoute r, double seconds) {
        double s = head(r, seconds);
        double[] p = r.point(s), f = r.heading(s);
        return Pose.facing(p[0], p[1] + 0.8 * Math.sin(2 * Math.PI * seconds / 11), p[2], f);
    }

    /** Its pose in the first frame, where {@link DepthMotion} has it: along the world's x, the head toward +x. */
    public static Pose scene(double t, double px, double py, double pz, double vis) {
        return scene(t, px, py, pz, vis, false, 1, 0);
    }

    /**
     * Its pose in the first frame {@code up} (swimming up, {@link DepthMotion#along}) or the old one, going the level
     * way {@code (wx, wz)} (a unit vector), its side toward the player on their left as it goes.
     */
    public static Pose scene(double t, double px, double py, double pz, double vis, boolean up, double wx, double wz) {
        double a = DepthBody.EYE_U + DepthMotion.along(t, up);
        double off = DepthBody.RADIUS + DepthMotion.gap(t, vis, up) + 0.8 * Math.sin(2 * Math.PI * t / 13 + 0.4);
        // Its side (w) is its heading crossed with the world's up: (-wz, 0, wx).
        return Pose.facing(px + wx * a - wz * off, DepthMotion.axisY(t, py), pz + wz * a + wx * off,
                new double[]{wx, 0, wz});
    }

    /**
     * Where the body lies: the tip of its head on its axis at {@code (x, y, z)}, and its own axes in the world: the way
     * its head faces ({@code f}, the body's {@code -u}), its up ({@code up}, {@code v}) and its side ({@code side},
     * {@code w}); {@code f} is turned only in yaw and pitch, never rolled, so its up stays as near the world's as it can.
     */
    public record Pose(double x, double y, double z, double[] f, double[] up, double[] side) {
        public static Pose facing(double x, double y, double z, double[] f) {
            double dot = f[1];
            double ux = -f[0] * dot, uy = 1 - f[1] * dot, uz = -f[2] * dot, ul = Math.sqrt(ux * ux + uy * uy + uz * uz);
            double[] up = {ux / ul, uy / ul, uz / ul};
            double[] side = {f[1] * up[2] - f[2] * up[1], f[2] * up[0] - f[0] * up[2], f[0] * up[1] - f[1] * up[0]};
            return new Pose(x, y, z, f, up, side);
        }

        /** The body's {@code (u, v, w)} of a point in the world. */
        public double[] body(double px, double py, double pz) {
            double dx = px - x, dy = py - y, dz = pz - z;
            return new double[]{-(dx * f[0] + dy * f[1] + dz * f[2]), dx * up[0] + dy * up[1] + dz * up[2],
                    dx * side[0] + dy * side[1] + dz * side[2]};
        }

        /** Whether a point in the world is caught: {@link #PAST} past its teeth, at its brow or beside its head. */
        public boolean catches(double px, double py, double pz) {
            double[] b = body(px, py, pz);
            boolean beside = Math.hypot(b[1], b[2]) >= MAW_RIM && b[0] >= front(Math.hypot(b[1], b[2]));
            return toCatch(b) < 0 && (!beside || b[0] < DepthBody.HEAD);
        }
    }

    /**
     * How far a point at {@code b} in its body's axes is from being caught (blocks; under nothing: caught). Within its
     * maw's rim, along its axis to {@link #PAST} past the ring of its teeth (the rim's depth on the blunt front: the
     * head's tip is a block before it); before its brow, beyond the rim, to {@link #BROW} from the brow; beside its
     * head, to {@link #CATCH} from its skin.
     */
    public static double toCatch(double[] b) {
        double r = Math.hypot(b[1], b[2]);
        if (r < MAW_RIM) {
            return front(MAW_RIM) + PAST - b[0];
        }
        double front = front(r);
        return b[0] < front ? front - b[0] - BROW : DepthBody.outside(b[0], b[1], b[2]) - CATCH;
    }

    /** How far back from the tip the head's blunt front lies at {@code r} from its axis: nearly flat round its axis. */
    public static double front(double r) {
        double a = Math.min(1, r / DepthBody.RADIUS);
        return DepthBody.HEAD * (1 - Math.sqrt(1 - a * a));
    }
}
