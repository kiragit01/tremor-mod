package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

import tremor.core.lair.LairOil;
import tremor.core.noise.PerlinNoise;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.WallSmear;

/**
 * The creature's oil on the rock of a shaft one climbs out by (the Depth's cave's way out, and the one it comes up in
 * on the wasteland's shore), as blots over the rock in the world lairs' way ({@link LairOil}). The owner, 2026-11-27, of
 * the block of running oil it was walled in: «лучше просто ступени которые визуально были бы в наших кляксах/лужам
 * мазутных, чтобы чел видел куда поднимается но и мазут черный как обычно и вот вдишается или типа стекает». So the rock
 * is the shaft's own; its roof and walls all but whole in the oil, and the steps, treads and fronts, the rock with the
 * oil come in over them from the walls and pooled in their corners, their edges bare, so the stair is read as a lighter
 * way up between black walls. It thins out into the bare rock within a few blocks of the shaft's cells (round its foot
 * in the cave, round its mouth on the shore), and its edges breathe, a slow swell running down the walls and the pools
 * swelling and shrinking ({@link #breath}). Pure, so it is tested without the game; the drawing is the client's.
 */
public final class ShaftOil implements LairOil.Field {
    /** How much of a face the oil takes (as {@link LairOil#share}): the roof, a wall, a step (its tread or its front). */
    static final double ROOF = 0.95, WALL = 0.65, STEP = 0.28;
    /**
     * How much the lairs' zones count here ({@link LairOil.Field#zones}): their patches, three blocks across, made one
     * stair's treads all black and the next one's bare by chance; so the oil lies as the faces have it, ragged.
     */
    static final double ZONES = 0.3;
    /**
     * How much more the oil lies in a corner, and less on an edge (as the level, at the most open or shut): it pools at
     * the back of a tread and along the walls, and a step's edge stays bare, a line to climb by.
     */
    static final double POOL = 0.4;
    /** Whole within this much of the shaft's cells (blocks), thinning out to none over the next {@link #THIN}. */
    static final double WHOLE = 0.25, THIN = 2.5;
    /** Faces are looked for this far round the shaft's cells (blocks), past where it thins out to none. */
    public static final int REACH = 3;
    /**
     * The breath: how far it moves the edges (as {@link LairOil#depths}' depths: a texel or two), how long one
     * takes (seconds), the swell's length down a wall (texels), and how much its time differs over the rock (breaths).
     */
    static final double BREATH = 0.08, PERIOD = 5, LENGTH = 32, PATCHES = 1.2;

    /** Which cells are open (not rock). */
    public interface Open {
        boolean open(int x, int y, int z);
    }

    /**
     * A face of the shaft's rock with oil on it: its block and side (a Direction's ordinal), how deep in the oil each
     * texel lies ({@link LairOil#depths}) and the time of its breath ({@link #breath}), and which of its edges are outer
     * edges of its block, open beyond them (bits: low u, high u, low v, high v).
     */
    public record Face(int x, int y, int z, int side, double[] depth, double[] phase, int round) {
    }

    private final int[] cells;
    private final java.util.Set<Long> shaft = new java.util.HashSet<>();
    private final Open open;

    /** The oil round a shaft of open cells {@code cells} ({@code x, y, z} of each) in a world whose open cells are {@code open}. */
    public ShaftOil(int[] cells, Open open) {
        this.cells = cells;
        this.open = open;
        for (int i = 0; i + 2 < cells.length; i += 3) {
            shaft.add(key(cells[i], cells[i + 1], cells[i + 2]));
        }
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFF) << 38 | ((long) z & 0x3FFFFFF) << 12 | y & 0xFFF;
    }

    @Override
    public boolean open(int x, int y, int z) {
        return open.open(x, y, z);
    }

    /**
     * The level on face {@code side} of rock cell (x, y, z) at (px, py, pz): by which way it looks (a vertical face of a
     * block with the shaft's air over it is a step's front; with the sky over it, a wall's top by a slot), more in a
     * corner and less on an edge ({@link #POOL}), sinking under
     * anything the noise reaches over {@link #THIN} past {@link #WHOLE} from the nearest of the shaft's cells.
     */
    @Override
    public double level(int x, int y, int z, int side, double px, double py, double pz) {
        double share = side == 0 ? ROOF : side == 1 || shaft.contains(key(x, y + 1, z)) ? STEP : WALL;
        double near = Double.MAX_VALUE;
        for (int i = 0; i + 2 < cells.length; i += 3) {
            double dx = Math.max(0, Math.max(cells[i] - px, px - cells[i] - 1));
            double dy = Math.max(0, Math.max(cells[i + 1] - py, py - cells[i + 1] - 1));
            double dz = Math.max(0, Math.max(cells[i + 2] - pz, pz - cells[i + 2] - 1));
            near = Math.min(near, dx * dx + dy * dy + dz * dz);
        }
        double whole = Math.max(0, Math.min(1, (WHOLE + THIN - Math.sqrt(near)) / THIN));
        return (0.5 + (share - 0.5) * 0.8 + POOL * (0.5 - openness(px, py, pz))) * whole - 0.25 * (1 - whole);
    }

    @Override
    public double zones() {
        return ZONES;
    }

    /**
     * How much of what touches the point (px, py, pz) of a face is open: a half on a flat face, more on an edge that
     * stands out (a step's), less in a corner. The same for every face meeting there, so their levels stay one there.
     */
    double openness(double px, double py, double pz) {
        int open = 0, all = 0;
        for (int x = (int) Math.floor(px - 0.25); x <= (int) Math.floor(px + 0.25); x++) {
            for (int y = (int) Math.floor(py - 0.25); y <= (int) Math.floor(py + 0.25); y++) {
                for (int z = (int) Math.floor(pz - 0.25); z <= (int) Math.floor(pz + 0.25); z++) {
                    open += this.open.open(x, y, z) ? 1 : 0;
                    all++;
                }
            }
        }
        return open / (double) all;
    }

    /** The faces of the shaft's rock with oil on them, the oil's own noise by {@code seed}. */
    public List<Face> faces(long seed) {
        int[] found = WallSmear.faces((x, y, z) -> !open.open(x, y, z), cells, REACH);
        List<Face> out = new ArrayList<>();
        double off = (seed & 1023) * 7.31;
        for (int i = 0; i + 3 < found.length; i += 4) {
            int x = found[i], y = found[i + 1], z = found[i + 2], side = found[i + 3];
            double[] depth = new double[256];
            if (!LairOil.depths(this, seed, x, y, z, side, BREATH, depth)) {
                continue;
            }
            int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
            double[] phase = new double[256];
            for (int v = 0; v < 16; v++) {
                for (int u = 0; u < 16; u++) {
                    // Up a wall the later (so the swell runs down it); over the rock patches of their own.
                    double tx = 16 * (x + o[0]) + a[0] * u + b[0] * v, ty = 16 * (y + o[1]) + a[1] * u + b[1] * v;
                    double tz = 16 * (z + o[2]) + a[2] * u + b[2] * v;
                    phase[16 * v + u] = ty / LENGTH + PATCHES * PerlinNoise.noise(tx / 24 + off, 0.5, tz / 24 - off);
                }
            }
            int round = 0;
            for (int e = 0; e < 4; e++) {
                int[] axis = e < 2 ? a : b;
                int sign = e % 2 == 0 ? -1 : 1;
                round |= open.open(x + sign * axis[0], y + sign * axis[1], z + sign * axis[2]) ? 1 << e : 0;
            }
            out.add(new Face(x, y, z, side, depth, phase, round));
        }
        return out;
    }

    /** How far the breath moves the oil's edges (as {@link LairOil#depths}' depths) {@code t} seconds in, at {@code phase}. */
    public static double breath(double t, double phase) {
        return BREATH * Math.sin(2 * Math.PI * (t / PERIOD + phase));
    }
}
