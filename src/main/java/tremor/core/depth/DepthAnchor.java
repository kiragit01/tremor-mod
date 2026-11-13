package tremor.core.depth;

/**
 * Where the Depth's first frame is played in play: a point that goes with the player, so that the creature swims up,
 * passes, opens its eye and leaves where the player is, whatever they did meanwhile (stayed, swam off level, up as
 * far as the water lets them, down). The owner: "what if the player swims anywhere at once: it must still work".
 * {@link DepthChase#scene} lays the scene out round this point as it did round the arrival.
 * <p>
 * It follows the player's middle eased, {@link #EASE} seconds behind: a thing of that mass keeps to them without
 * snapping after their every turn. Along its way and up and down it follows both ways. Across its way it follows only
 * away from its flank: a player who swims at the flank closes on a hide that holds its ground (it can be swum up to
 * and touched, and pushes them off as before), one who swims away has it come after them and keep its distance.
 * Before there is a flank (the creature still beyond sight, its way not chosen) it follows every way.
 * <p>
 * Stepped once a tick by the server (which keeps the lantern's light out of the body) and by the client (which draws
 * the body and pushes the player off its side), each from the player as it has them: the two agree to within the
 * player's move of a tick. The client draws between its last two steps ({@link #x(double)}).
 */
public final class DepthAnchor {
    /** How far behind the player it keeps (seconds): at a sprint-swim some five blocks. */
    public static final double EASE = 1.2;
    private static final double STEP = 1 - Math.exp(-0.05 / EASE);

    private double x, y, z, ox, oy, oz;

    /** At {@code (x, y, z)}: where the player arrived. */
    public DepthAnchor(double x, double y, double z) {
        this.x = ox = x;
        this.y = oy = y;
        this.z = oz = z;
    }

    /**
     * A tick: after the player's middle at {@code (px, py, pz)}. With a {@code flank} (the creature has come, going
     * the level way {@code (wx, wz)}, its flank toward {@code (-wz, wx)} of that), never toward the flank.
     */
    public void step(double px, double py, double pz, double wx, double wz, boolean flank) {
        ox = x;
        oy = y;
        oz = z;
        double dx = (px - x) * STEP, dz = (pz - z) * STEP;
        if (flank) {
            double toward = dx * -wz + dz * wx;
            if (toward > 0) {
                dx -= toward * -wz;
                dz -= toward * wx;
            }
        }
        x += dx;
        y += (py - y) * STEP;
        z += dz;
    }

    /** Where it is, {@code partial} of the way from the step before to the last one (1: now). */
    public double x(double partial) {
        return ox + (x - ox) * partial;
    }

    public double y(double partial) {
        return oy + (y - oy) * partial;
    }

    public double z(double partial) {
        return oz + (z - oz) * partial;
    }
}
