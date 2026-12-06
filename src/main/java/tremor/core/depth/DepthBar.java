package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * An oil that bars a crossing ({@link DepthTunnels.Crossing}): it does not hunt. It lies back in its side way until the
 * player comes within {@value #AWAKE} cells of the crossing (so that it is out before they can see that far), then
 * wells out of its side way at {@value #WELL} cells a second into the junction and on along the way toward the player,
 * up to {@value #PLUG} cells as far as they are seen from {@value #SEEN} cells off: the passage ahead shut wall to wall.
 * It shuts the way and never closes on the player: it does not come out into a cell whose middle is nearer them than
 * {@value #SPARE} blocks, but waits there (so it takes only whoever swims into it). The ultraviolet drives it back as
 * it drives the pursuer ({@link DepthOil.Recoil}): lit, it draws back toward its side way, no further than
 * {@value #BACK} cells behind the mouth, and holds only while lit, the beam on it or on the crossing it shuts (its
 * junction and its plug's cells, empty or not: the light at its mouth keeps it in its side way). Let go, it wavers
 * {@value #WAVER} of a second, as the pursuer does, and comes out again: the light must stay on the crossing until the
 * player is at the junction, where it cannot come out on them, and so through it. Touching it is being caught.
 * <p>
 * The owner, 2026-12-05: «мазут просто сбоку стены не заполнил проход перед игроком и можно спокойно проплыть,
 * перезарядка вообще какая-то бесполезная выходит». It filled the junction alone, and a glimpse of the light (0.7 of a
 * second on average, five passes in six under a second over two hundred simulated runs) sent it back into its side
 * way for a waver of 4.75 seconds, the way open and its walls black, while the player swam on six cells to it and
 * past it unlit.
 * <p>
 * Its body lies along one line of cells: the way's cells before the junction (the plug's), the junction, then the side
 * way's cells from the mouth inward. Positions along that line: the side way's {@code i}-th cell (from 1 at the mouth)
 * at {@code 0.5 - i}, the junction at {@code 0.5}, the way's {@code n}-th cell before it at {@code 0.5 + n}. Its front is
 * a position; it fills its side way whole and every cell of the passage whose middle lies behind the front.
 */
public final class DepthBar {
    /** How near (cells along the way) the player comes before it wells out. */
    public static final int AWAKE = 18;
    /** How fast it wells out, cells a second. */
    public static final double WELL = 2;
    /** How many of the way's cells before the junction it fills besides, at the most. */
    public static final int PLUG = 3;
    /**
     * The plug reaches toward the player only over cells in one line with the junction, and only as far as its face is
     * seen along a clear line from the way's cell this many before it: never just round a bend, on top of a swimmer.
     */
    public static final int SEEN = 5;
    /** Its front lying back in its side way, and the furthest the light drives it back. Its side way it always fills
     * whole, to its mouth (the owner, 2026-11-22: driven back two cells in, it left them open to swim into, a dead end). */
    public static final double REST = 0, BACK = 0;
    /** Whoever comes within this of a cell it fills in the passage is caught (blocks, from the cell's middle). */
    public static final double TOUCH = 0.9;
    /** It never comes out into a cell of the passage whose middle is nearer the player than this (blocks). */
    public static final double SPARE = 1.6;
    /** Let go, it wavers this long (seconds) before it comes out again. */
    public static final double WAVER = DepthOil.Recoil.WAVER;
    /**
     * In a loop (its side way comes back into the way a few cells on) it stops this many cells short of where the loop
     * comes back, and the world walls that mouth up ({@link #walled}): filled to it, it lay beside the way there, black,
     * shutting nothing (the owner, 2026-12-06: «когда по ровному туннелю плывешь, а сбоку просто черные блоки
     * мазутные какие-то»). Two, so the wall is no cell of its own side and no stain of it reaches the wall.
     */
    public static final int LOOP_SHORT = 2;

    /** The cell that walls up the far mouth of a barred loop (its side way's last, by the way), or null for a fork. */
    public static int[] walled(DepthTunnels.Crossing crossing) {
        return crossing.loop() ? crossing.side().get(crossing.side().size() - 1) : null;
    }

    private final DepthTunnels.Crossing crossing;
    private final List<long[]> line = new ArrayList<>();
    /** Its front fully out (past the plug's last cell), and that cell: its face toward the player. */
    private final double out;
    private final long face;
    private double front = REST, wavering;
    private boolean awake, lit;

    public DepthBar(DepthTunnels tunnels, DepthTunnels.Crossing crossing) {
        this.crossing = crossing;
        List<int[]> way = tunnels.way();
        int j = crossing.at(), plug = 0;
        for (int q = 1; q <= PLUG && j - q - SEEN >= 0 && tunnels.straight(j - q, j); q++) {
            int[] f = way.get(j - q), from = way.get(j - q - SEEN);
            if (!DepthSight.clear(tunnels.cells(), DepthSight.middle(DepthTunnels.key(from[0], from[1], from[2])),
                    DepthSight.middle(DepthTunnels.key(f[0], f[1], f[2])))) {
                break;
            }
            plug = q;
        }
        for (int n = 1; n <= plug; n++) {
            add(way.get(j - n), 0.5 + n);
        }
        out = plug + 1;
        int[] f = way.get(j - plug);
        face = DepthTunnels.key(f[0], f[1], f[2]);
        add(way.get(j), 0.5);
        List<int[]> side = crossing.side();
        for (int i = 0; i < side.size() - (crossing.loop() ? LOOP_SHORT : 0); i++) {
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
     * One step: {@code near} how many cells along the way the player is from the junction (any way), {@code player}
     * their middle (cells), {@code lit} whether the ultraviolet falls on it, {@code inReach} whether its front is still
     * inside the beam's reach, and {@code retreat} how fast the light drives it back (cells a second).
     */
    public void step(double dt, int near, double[] player, boolean lit, boolean inReach, double retreat) {
        awake |= near <= AWAKE;
        this.lit = lit;
        if (lit) {
            wavering = WAVER;
            if (inReach && front > BACK) {
                front = Math.max(BACK, front - retreat * dt);
            }
            return;
        }
        if (wavering > 0) {
            wavering = Math.max(0, wavering - dt);
            return;
        }
        if (!awake) {
            return;
        }
        // Out as far as it goes, but not into a cell by the player: it waits for them to go by.
        double to = Math.min(out, front + WELL * dt);
        for (long[] c : line) {
            double at = Double.longBitsToDouble(c[1]);
            if (at >= front && at < to && dist(player, c[0]) < SPARE) {
                to = at;
            }
        }
        front = Math.max(front, to);
    }

    private static double dist(double[] p, long c) {
        double da = p[0] - DepthTunnels.a(c) - 0.5, db = p[1] - DepthTunnels.b(c) - 0.5, dk = p[2] - DepthTunnels.k(c) - 0.5;
        return Math.sqrt(da * da + db * db + dk * dk);
    }

    /** Whether it fills a cell at {@code at} along its line now: its side way whole, the passage as far as its front. */
    private boolean fills(double at) {
        return at < 0 || at < front;
    }

    /** The cells of the passage it shuts fully out, filled now or not: its junction and its plug's (the light on any of
     * them holds it). */
    public List<Long> passage() {
        List<Long> out = new ArrayList<>();
        for (long[] c : line) {
            if (Double.longBitsToDouble(c[1]) > 0) {
                out.add(c[0]);
            }
        }
        return out;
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

    /** Whether it is fully out: the passage shut as far as it goes. */
    public boolean shut() {
        return front >= out;
    }

    /** Whether the light holds it now. */
    public boolean lit() {
        return lit;
    }

    /** Whether it has woken (the player came near). */
    public boolean awake() {
        return awake;
    }

    /** Its front's position along its line (see the class's comment). */
    public double front() {
        return front;
    }

    /** Its front's position fully out. */
    public double out() {
        return out;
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

    /** The cell of the passage nearest the player that it fills fully out: the plug's face (the junction if none). */
    public long faceCell() {
        return face;
    }

    /**
     * Whether a point (cells, fractional) touches it: within {@link #TOUCH} where it fills the passage itself (the
     * junction or the way's cells before it). Back in its side way it does not reach out (in the game a player swimming
     * past the junction a little off its middle came within reach of the side way's first cell and was caught by an oil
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
