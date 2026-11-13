package tremor.core.depth;

/**
 * The maw as the body's own plates parting ({@code /tremor depth model maw plates}): no teeth; the hide of the head's
 * front, shut, is cut along ragged seams into four to seven uneven plates (as many, and where, hashed for each form,
 * no two alike), each a shell some blocks thick. To open, each draws apart outward from the maw's middle, back along
 * the body and up off the hide, starting at its own moment and going at its own pace, about two seconds in all,
 * baring the throat that the form carves behind them; shutting is the same backwards and slower, the last to open
 * the first to shut. Open, each keeps stirring a little by a drift of its own that never repeats.
 */
public final class DepthMaw {
    /** The maw's rim middle (real {@code u, v, w}), its radius, how far round it the plates reach and how thick. */
    public final double mu, mv, mw, radius, cap, thick;
    /** The grid's cell (real blocks), the thinnest a plate may get. */
    private final double cell;
    public final int count;
    private final int seed;
    private final DepthForm form;
    /** Each plate's first edge (its angle round the maw, the rest of its share follows) and its share. */
    private final double first;
    private final double[] edges;
    /** Each plate's start and length of its parting (seconds), how far it goes out, back and up, its way out. */
    private final double[] start, length, out, back, lift, mid;
    private final double[][] normal;

    public DepthMaw(DepthForm form, double scale) {
        this.form = form;
        double[] m = form.maw();
        mu = m[0];
        mv = m[1];
        mw = m[2];
        radius = m[3];
        // Wide enough at small scales for every plate to have cells of its own (the teardrop's maw is 12 round).
        cap = Math.max(1.5 * radius, 3.5 * scale);
        // At least a model cell, so a plate is never thinner than the grid that draws it.
        cell = scale * 1.01;
        thick = Math.max(cell, 0.25 * radius);
        seed = form.getClass().getSimpleName().hashCode() & 0xFFFF;
        count = 4 + (int) (DepthLook.unit(seed, 0, 0, 61) * 4);
        first = 2 * Math.PI * DepthLook.unit(seed, 1, 0, 62);
        edges = new double[count + 1];
        double sum = 0;
        for (int k = 0; k < count; k++) {
            sum += 0.7 + 0.6 * DepthLook.unit(seed, k, 2, 63);
            edges[k + 1] = sum;
        }
        start = new double[count];
        length = new double[count];
        out = new double[count];
        back = new double[count];
        lift = new double[count];
        mid = new double[count];
        normal = new double[count][];
        for (int k = 0; k < count; k++) {
            edges[k + 1] *= 2 * Math.PI / sum;
            start[k] = 0.75 * DepthLook.unit(seed, k, 3, 64);
            length[k] = 1.0 + 0.5 * DepthLook.unit(seed, k, 4, 65);
            out[k] = cap * (0.35 + 0.3 * DepthLook.unit(seed, k, 5, 66));
            back[k] = cap * (0.2 + 0.35 * DepthLook.unit(seed, k, 6, 67));
            lift[k] = thick * 1.3 + cap * 0.1 * DepthLook.unit(seed, k, 7, 68);
        }
        for (int k = 0; k < count; k++) {
            mid[k] = first + (edges[k] + edges[k + 1]) / 2;
            double v = mv + 0.6 * cap * Math.sin(mid[k]), w = mw + 0.6 * cap * Math.cos(mid[k]);
            double u = DepthForm.front(form::closed, mu - 60, v, w);
            normal[k] = Double.isNaN(u) ? new double[]{-1, 0, 0} : DepthForm.normal(form::closed, u, v, w);
        }
    }

    /**
     * The plate the shut head's hide at real {@code (u, v, w)} belongs to, or -1: only the shell of the head's front
     * round the maw (within {@link #thick} of the outside forward or sideways: the fields are not distances at a blunt
     * front), its outline and the seams between plates ragged.
     */
    public int plateAt(double u, double v, double w) {
        double dv = v - mv, dw = w - mw, r = Math.hypot(dv, dw);
        double rim = cap * (0.8 + 0.4 * DepthLook.noise3(u / 9, v / 9, w / 9, seed + 3));
        if (u > mu + 0.8 * cap || r > rim || form.closed(u, v, w) >= 0) {
            return -1;
        }
        // The seams wander smoothly (no block's own hash in them), so they are ragged lines, not specks.
        double a = Math.atan2(dv, dw) - first + 0.6 * (DepthLook.noise3(u / 11, v / 11, w / 11, seed + 4) - 0.5);
        a = ((a % (2 * Math.PI)) + 2 * Math.PI) % (2 * Math.PI);
        int k = count - 1;
        for (int n = 0; n < count; n++) {
            if (a < edges[n + 1]) {
                k = n;
                break;
            }
        }
        // Full thickness in the plate's middle, thinning toward its seams and its rim to a ragged edge of a cell.
        double edge = Math.min(a - edges[k], edges[k + 1] - a) * Math.max(r, 1), margin = Math.min(edge, rim - r);
        double t = Math.max(cell, thick * Math.min(1, 0.25 + margin / (1.5 * thick))
                * (0.75 + 0.5 * DepthLook.noise3(u / 5, v / 5, w / 5, seed + 5)));
        if (form.closed(u - t, v, w) < 0 && form.closed(u, v + t, w) < 0 && form.closed(u, v - t, w) < 0
                && form.closed(u, v, w + t) < 0 && form.closed(u, v, w - t) < 0) {
            return -1;
        }
        return k;
    }

    /**
     * How far plate {@code k} is open (0 shut, 1 open), {@code since} seconds after the maw was told to open
     * ({@code opening}) or shut, having been {@code from} open then. Shutting goes backwards and 1.6 times slower.
     */
    public double amount(int k, boolean opening, double since, double from) {
        double s = opening ? start[k] : 1.6 * (0.75 - start[k]), d = opening ? length[k] : 1.6 * length[k];
        double p = Math.max(0, Math.min(1, (since - s) / d));
        p = p * p * (3 - 2 * p);
        return from + ((opening ? 1 : 0) - from) * p;
    }

    /** The longest a parting takes (seconds): the latest start and the longest length. */
    public static final double SPAN = 0.75 + 1.5;

    /**
     * How far plate {@code k} is open when the maw as a whole is {@code open} (0..1, as the chase's maw opens and
     * shuts): the parting played to {@code open} of its span, so each plate still goes at its own moment and pace, and
     * going back down the last to open is the first to shut. No state: it follows the maw however that moves.
     */
    public double at(int k, double open) {
        return amount(k, true, Math.max(0, Math.min(1, open)) * SPAN, 0);
    }

    /** Where plate {@code k}, {@code a} open, has gone from its shut place at {@code t} seconds (real u, v, w). */
    public double[] offset(int k, double a, double t) {
        return offset(k, a, t, false);
    }

    /**
     * {@link #offset}; {@code flat}: for a head whose front is a flat face hundreds of blocks wide (the hunting
     * creature's), no going back along the body, which would sink the plate into it: only outward over the face and up.
     */
    public double[] offset(int k, double a, double t, boolean flat) {
        double[] d = new double[3];
        double[] way = {flat ? 0 : back[k], out[k] * Math.sin(mid[k]), out[k] * Math.cos(mid[k])};
        for (int c = 0; c < 3; c++) {
            double stir = 0.05 * cap * (DepthForm.drift(t * 0.35, seed + 11 * k + c) - 0.5) * 2;
            d[c] = a * (way[c] + lift[k] * normal[k][c] + stir);
        }
        return d;
    }
}
