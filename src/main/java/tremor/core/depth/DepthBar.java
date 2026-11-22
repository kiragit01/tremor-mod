package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * An oil that bars a crossing ({@link DepthTunnels.Crossing}): it does not hunt. It lies back in its side way until the
 * player comes within {@value #AWAKE} cells of the crossing (so that it is out before they can see that far), then
 * wells out of its side way at {@value #WELL} cells a second and fills the junction. The ultraviolet drives it back as
 * it drives the pursuer ({@link DepthOil.Recoil}): lit, it draws back into its side way, no further than
 * {@value #BACK} cells behind the mouth, and holds only while lit; let go, it wavers {@value #WAVER} seconds (far
 * longer than the pursuer) and wells out again, behind the player who swam straight past it. Touching it is being caught.
 * <p>
 * Its body lies along one line of cells: the way's cell before the junction, the junction, the way's cell after it
 * (all three filled when it is out), then the side way's cells from the mouth inward. Positions along that line: the
 * side way's {@code i}-th cell (from 1 at the mouth) at {@code 0.5 - i}, the junction at {@code 0.5}, the way's
 * cells beside it at {@code 1.5}. Its front is a position; it fills every cell whose middle lies behind the front and
 * within {@value #LENGTH} cells of it.
 */
public final class DepthBar {
    /** How near (cells along the way) the player comes before it wells out. */
    public static final int AWAKE = 18;
    /** How fast it wells out, cells a second. */
    public static final double WELL = 2;
    /** Its front lying back in its side way, fully out (the junction filled, the way either side of it clear: lit,
     * it is out of the way at once), and the furthest the light drives it back. Its side way it always fills whole, to
     * its mouth (the owner, 2026-11-22: driven back two cells in, it left them open to swim into, a dead end). */
    public static final double REST = 0, OUT = 1, BACK = 0;
    /** How many cells long its body is behind its front. */
    public static final double LENGTH = 4;
    /** Whoever comes within this of a cell it fills is caught (blocks, from the cell's middle). */
    public static final double TOUCH = 0.9;

    private final DepthTunnels.Crossing crossing;
    private final List<long[]> line = new ArrayList<>();
    /**
     * Let go, it wavers this long before it wells out again: time for one who lit it from as far as the beam pushes
     * and swims straight on to be past the junction (the light leaves it as soon as it is back in its side way, out of
     * sight; 3.5 seconds is the least that lets a brisk swimmer by at every crossing of sixty seeds, this a little more,
     * and a second more since it no longer draws back two cells in: as long as before till the junction fills again).
     */
    public static final double WAVER = 4.75;
    private final DepthOil.Recoil recoil = new DepthOil.Recoil(WAVER);
    /**
     * Lit from far off, it holds back besides for as long as one who was that many cells short when the light left
     * needs to reach the junction and get clear past it at {@value #PASS} cells a second (a little under the brisk swim: corners, steps), if
     * that is longer than its waver: in the game on hard the pilot lit it eleven cells short, the light left as it went
     * back into its side way, and its waver ran out a cell or two before the junction.
     */
    public static final double PASS = 2.5;
    private double extra;
    private boolean wasLit;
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
        if (wasLit && !lit) {
            extra = Math.max(0, (near + 1.5) / PASS - WAVER); // to the junction and clear past it
        }
        wasLit = lit;
        int way = recoil.step(dt, lit, inReach && front > BACK);
        if (way > 0 && extra > 0) {
            extra = Math.max(0, extra - dt);
            way = 0;
        }
        if (way < 0) {
            front = Math.max(BACK, front - retreat * dt);
        } else if (way > 0 && awake) {
            front = Math.min(OUT, front + WELL * dt);
        }
    }

    /** Whether it fills a cell at {@code at} along its line now: its side way whole, the crossing as far as its front. */
    private boolean fills(double at) {
        return at < front && (at < 0 || at > front - LENGTH);
    }

    /** The cells it fills now. */
    public List<Long> filled() {
        List<Long> out = new ArrayList<>();
        for (long[] c : line) {
            double at = Double.longBitsToDouble(c[1]);
            if (fills(at)) {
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
            if (fills(at) && at > bestAt) {
                bestAt = at;
                best = c[0];
            }
        }
        return best;
    }

    /**
     * Whether a point (cells, fractional) touches it: within {@link #TOUCH} where it fills the crossing itself (the
     * junction or the way beside it). Back in its side way it does not reach out (in the game a player swimming past
     * the junction a little off its middle came within reach of the side way's first cell and was caught by an oil
     * already driven out of the way); there it takes only whoever is in a cell it fills, swum into it.
     */
    public boolean touches(double a, double b, double k) {
        for (long[] cell : line) {
            double at = Double.longBitsToDouble(cell[1]);
            if (!fills(at)) {
                continue;
            }
            long c = cell[0];
            double da = a - DepthTunnels.a(c) - 0.5, db = b - DepthTunnels.b(c) - 0.5, dk = k - DepthTunnels.k(c) - 0.5;
            if (at > 0 ? da * da + db * db + dk * dk < TOUCH * TOUCH
                    : Math.abs(da) < 0.5 && Math.abs(db) < 0.5 && Math.abs(dk) < 0.5) {
                return true;
            }
        }
        return false;
    }
}
