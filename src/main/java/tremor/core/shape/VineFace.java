package tremor.core.shape;

/**
 * A face a vine carpet's strands lie on ({@link VineTendrils.Face}) as it is drawn, and how its texels come and go: a
 * carpet laid grows in from its middle along its strands ({@link #front}); a carpet broken dies away where it lay (the
 * owner, 2026-12-02: «при ломании желательно сделать анимацию типа отмирания лозы»), each strand from its tip back to where
 * it came from, ragged, thinning and darkening, over {@link #DIE} ticks, never in one frame ({@link #dies},
 * {@link #back}). Plain Java ({@code tremor.client.lair.VineCarpets} draws it).
 */
public class VineFace {
    /** A carpet laid grows its strands out whole over this many ticks ({@link #front})... */
    public static final int GROW = 1200;
    /** ...a growing strand's tip this long (blocks): its edges this far behind its middle. */
    public static final float TIP = 0.3f;
    /**
     * A carpet broken dies away over this many ticks ({@link #back}); a texel's own number moves where it dies by this
     * much (blocks, from half of it less to half more); this near the dying end its strand is dark, withering.
     */
    public static final int DIE = 30;
    private static final double RAGGED = 0.35, WITHER = 0.6;

    public final VineTendrils.Face web;
    /** The farthest arc on it. */
    public final float far;
    /**
     * Dying away ({@link #back}): back to which arc along its strand each texel dies (-1: it does not), since when (game
     * ticks), how far out past there the farthest of them showed (blocks). null: not dying.
     */
    public float[] dies;
    public long diedAt;
    public float dieFar;

    public VineFace(VineTendrils.Face web) {
        this.web = web;
        float far = 0;
        for (float a : web.arc) {
            far = Math.max(far, a);
        }
        this.far = far;
    }

    /**
     * How far out along its strands a carpet whose farthest strand is {@code far} long has grown {@code ticks} after it
     * was laid (blocks): quick at first, slowing, whole at {@link #GROW}.
     */
    public static double front(double ticks, double far) {
        double x = 1 - Math.min(1, Math.max(0, ticks / GROW));
        return (Math.max(1, far) + TIP + 0.1) * (1 - x * x * Math.sqrt(x));
    }

    /**
     * Whether texel {@code i} shows {@code now} (game ticks): grown in with its strands grown out to {@code front}, its
     * middle first; and if it is dying, not yet died away ({@link #back}).
     */
    public boolean shows(int i, double front, double now) {
        double lead = web.arc[i] + TIP * web.edge[i], own = WebTexels.n(web.texels[i]) - 0.5;
        if (lead + 0.06 * own >= front) {
            return false;
        }
        return dies == null || dies[i] < 0 || lead - dies[i] + RAGGED * own < back(i, now);
    }

    /**
     * A dying texel shows while it lies less than this far out (blocks) past where it dies back to, its edge's
     * {@link #TIP} and its own number's share ({@link #RAGGED}) on: from past the farthest of them down to below naught
     * over {@link #DIE} ticks, slowly, quickly, slowly; each strand of the carpet its own pace, so they go ragged. So a
     * strand dies from its tip back to where it came from, thinning (its edges first), never all in one frame.
     */
    public double back(int i, double now) {
        double pace = 0.7 + 0.3 * WebTexels.hash(web.root[i], 0, 0, 77);
        double p = Math.min(1, Math.max(0, (now - diedAt) / (DIE * pace)));
        return (dieFar + TIP + 0.4) * (1 - p * p * (3 - 2 * p)) - 0.2;
    }

    /** Whether dying texel {@code i} lies by its strand's dying end now: dark, withering. */
    public boolean withers(int i, double now) {
        return dies != null && dies[i] >= 0 && web.arc[i] + TIP * web.edge[i] - dies[i]
                + RAGGED * (WebTexels.n(web.texels[i]) - 0.5) >= back(i, now) - WITHER;
    }

    /**
     * Set dying away from {@code now}, each texel back to the arc in {@code dies} (-1: not dying), as it was grown out to
     * {@code front}: how far out past there the farthest of them shows now (blocks); each face dying with it takes the
     * farthest of theirs as its {@link #dieFar}.
     */
    public float die(float[] dies, long now, double front) {
        float far = 0;
        for (int i = 0; i < dies.length; i++) {
            if (dies[i] >= 0 && shows(i, front, now)) {
                far = Math.max(far, web.arc[i] - dies[i]);
            }
        }
        this.dies = dies;
        this.diedAt = now;
        return far;
    }

    /** Whether it has died away whole by {@code now}. */
    public boolean dead(double now) {
        return dies != null && now - diedAt > DIE;
    }
}
