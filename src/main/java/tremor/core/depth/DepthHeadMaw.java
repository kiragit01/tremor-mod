package tremor.core.depth;

/**
 * The maw of plates on the creature that hunts ({@code /tremor depth maw plates|whirl}): the model's plates
 * ({@link DepthMaw}, cut by {@link DepthModel} from {@link DepthTeardrop}, which is the hunting body with its maw) for
 * just the head's front, at full size, so the hunting head's cells and the model's are the same cells. The plates, the
 * bed they lie on and the throat's walls are drawn from here; the body's own cells there are left out ({@link #taken}).
 */
public final class DepthHeadMaw {
    /** The part of the head cut: u, v, w from and to (real blocks), well past the plates' reach (1.2 of 18 round). */
    private static final double[] BOX = {-8, 24, -32, 32, -32, 32};
    /** Within this of the throat's cavity a cell of the model is the throat's wall, drawn from here. */
    private static final double WALL = 1.5;

    public final DepthModel model;
    public final DepthMaw maw;
    /** The model's skin cells drawn from here: the bed under the plates and the throat's walls. */
    public final int[] walls;
    private final boolean[] taken;

    public DepthHeadMaw() {
        model = new DepthModel(DepthTeardrop.INSTANCE, 1, true, BOX);
        maw = model.maw;
        taken = new boolean[model.ni * model.nj * model.nk];
        for (int n = 0; n < model.plateI.length; n++) {
            taken[cell(model.plateI[n], model.plateJ[n], model.plateK[n])] = true;
        }
        int count = 0;
        int[] all = new int[model.i.length];
        for (int n = 0; n < model.i.length; n++) {
            if (model.bed[n] || cavity(model.i[n], model.j[n], model.k[n]) < WALL) {
                all[count++] = n;
            }
        }
        walls = java.util.Arrays.copyOf(all, count);
        for (int a = model.i0; a < model.i0 + model.ni; a++) {
            for (int b = model.j0; b < model.j0 + model.nj; b++) {
                for (int c = model.k0; c < model.k0 + model.nk; c++) {
                    taken[cell(a, b, c)] |= cavity(a, b, c) < WALL;
                }
            }
        }
        for (int n : walls) {
            taken[cell(model.i[n], model.j[n], model.k[n])] = true;
        }
    }

    /** Whether the body's cell {@code (i, j, k)} is left to the maw: a plate's, the bed's, the throat's or carved out. */
    public boolean taken(int i, int j, int k) {
        return i >= model.i0 && i < model.i0 + model.ni && j >= model.j0 && j < model.j0 + model.nj
                && k >= model.k0 && k < model.k0 + model.nk && taken[cell(i, j, k)];
    }

    /** How far the middle of cell {@code (i, j, k)} lies outside the throat's cavity (negative inside). */
    public double cavity(int i, int j, int k) {
        double[] m = DepthTeardrop.INSTANCE.maw();
        return DepthForm.mawCavity(i + 0.5, j + 0.5, k + 0.5, m[0], m[1], m[2], m[3], m[4]);
    }

    /** How deep down the throat cell {@code (i, j, k)} lies, 0 at the rim to 1 at its back. */
    public double depth(int i) {
        double[] m = DepthTeardrop.INSTANCE.maw();
        return Math.max(0, Math.min(1, (i + 0.5 - m[0]) / m[4]));
    }

    private int cell(int a, int b, int c) {
        return ((a - model.i0) * model.nj + b - model.j0) * model.nk + c - model.k0;
    }
}
