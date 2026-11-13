package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * An oil that bars a crossing ({@link DepthTunnels.Crossing}): it does not hunt. It lies back in its side way until the
 * player comes within {@value #AWAKE} cells of the crossing, then wells out of its side way at {@value #WELL} cells a
 * second and fills the crossing (the junction and a cell of the way either side of it). The ultraviolet drives it back
 * as it drives the pursuer ({@link DepthOil.Recoil}): lit, it draws back into its side way, but no further than
 * {@value #BACK} cells behind the mouth, enough to open the crossing, and holds there only while lit; let go, it wavers
 * {@value #WAVER} seconds (longer than the pursuer) and wells out again, behind the player who dashed across. Touching it is being caught.
 * <p>
 * Its body lies along one line of cells: the way's cell before the junction, the junction, the way's cell after it
 * (all three filled when it is out), then the side way's cells from the mouth inward. Positions along that line: the
 * side way's {@code i}-th cell (from 1 at the mouth) at {@code 0.5 - i}, the junction at {@code 0.5}, the way's
 * cells beside it at {@code 1.5}. Its front is a position; it fills every cell whose middle lies behind the front and
 * within {@value #LENGTH} cells of it.
 */
public final class DepthBar {
    /** How near (cells along the way) the player comes before it wells out. */
    public static final int AWAKE = 5;
    /** How fast it wells out, cells a second. */
    public static final double WELL = 2;
    /** Its front lying back in its side way, fully out, and the furthest the light drives it back. */
    public static final double REST = -2.5, OUT = 2, BACK = -2;
    /** How many cells long its body is behind its front. */
    public static final double LENGTH = 4;
    /** Whoever comes within this of a cell it fills is caught (blocks, from the cell's middle). */
    public static final double TOUCH = 0.9;

    private final DepthTunnels.Crossing crossing;
    private final List<long[]> line = new ArrayList<>();
    /** Let go, it wavers this long before it wells out again: time for the one who dashed to be across. */
    public static final double WAVER = 1.2;
    private final DepthOil.Recoil recoil = new DepthOil.Recoil(WAVER);
    private double front = REST;
    private boolean awake;

    public DepthBar(DepthTunnels.Crossing crossing, List<int[]> way) {
        this.crossing = crossing;
        int j = crossing.at();
        add(way.get(j - 1), 1.5);
        add(way.get(j + 1), 1.5);
        add(way.get(j), 0.5);
        List<int[]> side = crossing.side();
        for (int i = 0; i < side.size(); i++) {
            add(side.get(i), -0.5 - i);
        }
    }

    private void add(int[] c, double at) {
        line.add(new long[]{DepthTunnels.key(c[0], c[1], c[2]), Double.doubleToLongBits(at)});
    }

    public DepthTunnels.Crossing crossing() {
        return crossing;
    }

    /**
     * One step: {@code near} how many cells along the way the player is from the junction (any way), {@code lit}
     * whether the ultraviolet falls on it, {@code inReach} whether its front is still inside the beam's reach, and
     * {@code retreat} how fast the light drives it back (cells a second).
     */
    public void step(double dt, int near, boolean lit, boolean inReach, double retreat) {
        awake |= near <= AWAKE;
        int way = recoil.step(dt, lit, inReach && front > BACK);
        if (way < 0) {
            front = Math.max(BACK, front - retreat * dt);
        } else if (way > 0 && awake) {
            front = Math.min(OUT, front + WELL * dt);
        }
    }

    /** The cells it fills now. */
    public List<Long> filled() {
        List<Long> out = new ArrayList<>();
        for (long[] c : line) {
            double at = Double.longBitsToDouble(c[1]);
            if (at < front && at > front - LENGTH) {
                out.add(c[0]);
            }
        }
        return out;
    }

    /** Whether the crossing is open: the junction is clear of it. */
    public boolean open() {
        return front <= 0.5;
    }

    /** Whether the light holds it now. */
    public boolean lit() {
        return recoil.lit();
    }

    /** Whether it has woken (the player came near). */
    public boolean awake() {
        return awake;
    }

    /** Its front's position along its line (see the class's comment). */
    public double front() {
        return front;
    }

    /** The cell at its front (the foremost it fills), or {@link DepthOil#NONE} if it fills none. */
    public long frontCell() {
        long best = DepthOil.NONE;
        double bestAt = -1e9;
        for (long[] c : line) {
            double at = Double.longBitsToDouble(c[1]);
            if (at < front && at > front - LENGTH && at > bestAt) {
                bestAt = at;
                best = c[0];
            }
        }
        return best;
    }

    /** Whether a point (cells, fractional) touches it. */
    public boolean touches(double a, double b, double k) {
        for (long c : filled()) {
            double da = a - DepthTunnels.a(c) - 0.5, db = b - DepthTunnels.b(c) - 0.5, dk = k - DepthTunnels.k(c) - 0.5;
            if (da * da + db * db + dk * dk < TOUCH * TOUCH) {
                return true;
            }
        }
        return false;
    }

    /**
     * Seconds of ultraviolet a player needs to open it and pass: from the moment it is fully out, the light driving it
     * from {@link #OUT} back to open at {@code retreat} cells a second, then held while the player, coming on at
     * {@code swim} blocks a second from {@code from} cells short of the junction, swims past the cell beyond it.
     */
    public static double lightNeeded(double retreat, double swim, double from) {
        double opening = (OUT - 0.5) / retreat;
        // The player keeps swimming meanwhile; once it is open they cross the junction and the cell after it.
        double crossed = (from + 2) / swim;
        return Math.max(opening, crossed);
    }
}
