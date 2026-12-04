package tremor.core.shape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * A face a vine carpet's strands lie on ({@link VineTendrils.Face}) as it is drawn, and how its texels come and go: a
 * carpet laid grows in from its middle along its strands ({@link #front}); a carpet broken dies away where it lay (the
 * owner, 2026-12-02: «при ломании желательно сделать анимацию типа отмирания лозы»), each strand from its tip back to where
 * it came from, ragged, thinning and darkening, over {@link #DIE} ticks, never in one frame ({@link #dies},
 * {@link #back}); where blocks it lies on changed, only the runs of its strands they touched change, the old dying away and
 * the new growing in ({@link #shift}). Plain Java ({@code tremor.client.lair.VineCarpets} draws it).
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
    /**
     * On a new run of its strand since what the strands lie on changed ({@link #shift}): from which arc each texel grows
     * in (-1: none, it was there), since when (game ticks); the farthest of them out past there, the latest since, and
     * the carpet's farthest strand (as fast as it grows). null: none.
     */
    public float[] from;
    public long[] since;
    private float fromFar, growFar;
    private long fromSince = Long.MIN_VALUE;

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
     * middle first, and along its new run if it lies on one ({@link #from}); if it is dying, not yet died away
     * ({@link #back}).
     */
    public boolean shows(int i, double front, double now) {
        double lead = web.arc[i] + TIP * web.edge[i], own = WebTexels.n(web.texels[i]) - 0.5;
        if (lead + 0.06 * own >= front || from != null && from[i] >= 0
                && lead - from[i] + 0.06 * own >= front(now - since[i], growFar)) {
            return false;
        }
        return dies == null || dies[i] < 0 || lead - dies[i] + RAGGED * own < back(i, now);
    }

    /** Whether nothing on it grows in along a new run any more by {@code now}: done with them once grown whole. */
    public boolean settled(double now) {
        if (from != null && front(now - fromSince, growFar) > fromFar + TIP + 0.05) {
            from = null;
            since = null;
        }
        return from == null;
    }

    /** Texel {@code j} set growing in along its new run from arc {@code at} since {@code when}, {@code far} as fast. */
    private void grow(int j, float at, long when, float far) {
        if (from == null) {
            from = new float[web.texels.length];
            java.util.Arrays.fill(from, -1);
            since = new long[web.texels.length];
        }
        from[j] = at;
        since[j] = when;
        fromFar = Math.max(fromFar, web.arc[j] - at);
        fromSince = Math.max(fromSince, when);
        growFar = far;
    }

    /**
     * The faces of a carpet's strands worked out anew as what they lie on changed ({@code fresh}) take over from those
     * they were ({@code old}; {@code dying} those of theirs still dying away) (the owner, 2026-12-02: «если это
     * происходить плавно чисто для нового блока, то норм. типа прошлый путь может наверное проигрывать анимацию отмирания
     * и новый захватываться, можно ведь управлять динамически зонами для анимации или нет?»): a texel on the same strand
     * as far along it stays as it was (growing on, if it was); a strand whose run changed changed from the least arc
     * along it of a texel that differs, old or new: past there its old run dies away back to there ({@link #die}), and
     * its new run grows in from there as a carpet set down grows ({@link #front}); the rest of the strands stay as they
     * are. {@code front} how far the carpet had grown out, {@code far} its farthest strand now. The faces dying now.
     */
    public static <F extends VineFace> List<F> shift(List<F> old, List<F> dying, List<F> fresh, long now, double front,
                                                     float far) {
        Map<Long, F> was = new HashMap<>();
        for (F f : old) {
            was.put(VineTendrils.key(f.web.x, f.web.y, f.web.z, f.web.side), f);
        }
        // Of each face, old or new, which texels are on both; of each strand from the source, where its run changed.
        Map<VineFace, boolean[]> same = new IdentityHashMap<>();
        float[] split = new float[128];
        java.util.Arrays.fill(split, Float.POSITIVE_INFINITY);
        int[] at = new int[256];
        for (F f : fresh) {
            VineTendrils.Face w = f.web;
            boolean[] kept = new boolean[w.texels.length];
            same.put(f, kept);
            F o = was.get(VineTendrils.key(w.x, w.y, w.z, w.side));
            if (o == null) {
                continue;
            }
            boolean[] keptOld = new boolean[o.web.texels.length];
            same.put(o, keptOld);
            java.util.Arrays.fill(at, -1);
            for (int i = 0; i < o.web.texels.length; i++) {
                at[cell(o.web.texels[i])] = i;
            }
            for (int j = 0; j < w.texels.length; j++) {
                int i = at[cell(w.texels[j])];
                if (i >= 0 && o.web.root[i] == w.root[j] && o.web.arc[i] == w.arc[j]) {
                    kept[j] = keptOld[i] = true;
                    if (o.from != null && o.from[i] >= 0) {
                        ((VineFace) f).grow(j, o.from[i], o.since[i], far);
                    }
                }
            }
        }
        for (F f : old) {
            split(f.web, same.get(f), split);
        }
        for (F f : fresh) {
            split(f.web, same.get(f), split);
        }
        for (F f : fresh) {
            boolean[] kept = same.get(f);
            for (int j = 0; j < kept.length; j++) {
                if (!kept[j]) {
                    ((VineFace) f).grow(j, split[f.web.root[j]], now, far);
                }
            }
        }
        List<F> out = new ArrayList<>();
        for (F d : dying) {
            if (!d.dead(now)) {
                out.add(d);
            }
        }
        List<F> died = new ArrayList<>();
        float dieFar = 0;
        for (F o : old) {
            boolean[] kept = same.get(o);
            float[] dies = null;
            for (int i = 0; i < o.web.texels.length; i++) {
                if (kept == null || !kept[i]) {
                    if (dies == null) {
                        dies = new float[o.web.texels.length];
                        java.util.Arrays.fill(dies, -1);
                    }
                    dies[i] = split[o.web.root[i]];
                }
            }
            if (dies != null) {
                dieFar = Math.max(dieFar, o.die(dies, now, front));
                died.add(o);
            }
        }
        for (F o : died) {
            o.dieFar = dieFar;
        }
        out.addAll(died);
        return out;
    }

    /** Where each strand's run changed: the least arc along it of a texel of {@code w} not {@code kept} (null: none). */
    private static void split(VineTendrils.Face w, boolean[] kept, float[] split) {
        for (int i = 0; i < w.texels.length; i++) {
            if (kept == null || !kept[i]) {
                split[w.root[i]] = Math.min(split[w.root[i]], w.arc[i]);
            }
        }
    }

    /** A texel's place on its face's grid. */
    private static int cell(int texel) {
        return 16 * WebTexels.v(texel) + WebTexels.u(texel);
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
