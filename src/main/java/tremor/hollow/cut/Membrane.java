package tremor.hollow.cut;

import java.util.Arrays;

/**
 * MOCK, easy to remove (the owner, 2026-11-27: cutting the flesh of a wall open with a sword or an axe; of the ways
 * shown him, «можно наверное объединить A и C, типа игрок может начать с любого края и там 2-3-4 удара нужно по полосе
 * от того где он начал», and «у любого варианта разреза со временем он начинает сплетаться, чтобы чел быстрее это
 * делал»): a membrane of the creature's flesh across a tunnel, and the cut in it. The membrane is a grid of texels, 16 a
 * block, u along it and v up; the cut is the texels a blade went through, each with the tick it was cut at and the tick
 * it heals at. All that is shown follows from those ({@link #field}): a cut texel is a slit at once, the flesh round it
 * parts over the next ticks, farther where more is cut near by (a long slit gapes in its middle and stays a hair at its
 * ends), its edges swelling as they go, each texel in its own ragged turn; nothing pops.
 * <p>
 * The cut ({@link #hit}): a blade's first blow near an edge starts it there; each blow after it near where it has come
 * to carries it on across, toward the edge across, 2 to 4 blows by the membrane's width; a blow anywhere else, and a
 * fist's, only dents the flesh. Left alone a while after a blow, the cut weaves itself shut from where it has come to
 * back to the edge it began at, strands of flesh growing across the gap before it closes. Once the cut reaches the edge
 * across the membrane tears open, the hole running out from the cut and leaving ragged remains round the rim
 * ({@link #remains}). Times are ticks since the membrane was laid. Plain Java, the same on both sides (the cut's own
 * course, {@link #hit}, is the server's).
 */
public final class Membrane {
    /** Whether a player's blow at {@code now} comes too soon after their last at {@code last} (null: none yet). */
    public static boolean tooSoon(Long last, long now) {
        return last != null && now - last < BLOW_TICKS;
    }

    /** Whether a cell is free for the flesh to fill: nothing to collide with, no fluid. */
    @FunctionalInterface
    public interface Free {
        boolean at(int x, int y, int z);
    }

    /** A way's section is looked for this far round its first cell (blocks): across either way, under it, over it. */
    public static final int ASIDE = 3, BELOW = 1, ABOVE = 4;

    /**
     * The section of a tunnel at the cell {@code (x, y, z)} across a way whose side is {@code (sideX, sideZ)}: the
     * free cells joined to it in that plane, each {@code {x, y, z}}; null if that cell is not free or the free cells
     * run out of the window ({@link #ASIDE}, {@link #BELOW}, {@link #ABOVE}): the open, no tunnel to fill.
     */
    public static java.util.List<int[]> section(int x, int y, int z, int sideX, int sideZ, Free free) {
        if (!free.at(x, y, z)) {
            return null;
        }
        java.util.List<int[]> section = new java.util.ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        section.add(new int[]{x, y, z});
        seen.add(pack(x, y, z));
        queue.add(section.get(0));
        int[][] ways = {{sideX, 0, sideZ}, {-sideX, 0, -sideZ}, {0, 1, 0}, {0, -1, 0}};
        while (!queue.isEmpty()) {
            int[] at = queue.poll();
            for (int[] d : ways) {
                int nx = at[0] + d[0], ny = at[1] + d[1], nz = at[2] + d[2];
                if (!free.at(nx, ny, nz) || seen.contains(pack(nx, ny, nz))) {
                    continue;
                }
                int across = (nx - x) * sideX + (nz - z) * sideZ, up = ny - y;
                if (Math.abs(across) > ASIDE || up < -BELOW || up > ABOVE) {
                    return null;
                }
                int[] next = {nx, ny, nz};
                seen.add(pack(nx, ny, nz));
                section.add(next);
                queue.add(next);
            }
        }
        return section;
    }

    private static long pack(int x, int y, int z) {
        return ((long) x & 0x3FFFFFF) << 38 | ((long) z & 0x3FFFFFF) << 12 | (long) y & 0xFFF;
    }

    /** What a blow or a tick did. */
    public enum Did {
        NOTHING, DENT, CUT, WEAVE, TORN
    }

    public static final int PIXELS = 16;
    /** How many looks there are to choose from ({@link #look}: 0 ..). */
    public static final int LOOKS = 2;
    /**
     * A test look told to the clients with the look ({@code /tremor hollow cut test}, the owner, 2026-11-28: to cut
     * either look at different sizes): the sheet of slabs a texel square, as thick as the flesh is there, its swelling
     * and the ring of a blow standing out of it, as it was drawn before it was made flat (commit 25690848).
     */
    public static final int STEPPED = 16;
    public static final float NEVER = Float.POSITIVE_INFINITY;
    /**
     * A player's blows count this many ticks apart at the closest, as at a nest's parts: weak blows in a hurry would cut
     * sooner than full swings (point 9 of briefs/fixes-nests.md).
     */
    public static final int BLOW_TICKS = tremor.core.lair.NestDrag.GAP;

    /** A cut texel pulls on the flesh this far round it (texels), with its whole weight after this many ticks. */
    static final int REACH = 7;
    static final float PART = 8;
    /** The flesh parts where the cut near by weighs this much, each texel its own ragged bit more or less. */
    static final float GAPE = 5.2f, RAGGED = 1.3f;
    /** The edge of a gap swells over this much of that weight before it parts, and next to a cut over these ticks. */
    static final float LIP = 2.2f, SWELL = 4;
    /** A cut is raw this long (ticks), a healed one leaves a scar this long. */
    static final float RAW = 30, SCAR = 40;
    /** The tear runs out from the cut this fast (texels a tick); the way is open this many ticks after it began. */
    static final float SPREAD = 2.2f;
    public static final int PASSABLE = 8;
    /**
     * Of what the tear leaves (look 0), the shreds from the top hang at most this far over the middle of the way, and
     * a texel longer for each texel nearer a side wall than this (texels).
     */
    static final int FRINGE = 3, HUG = 8;

    /**
     * A blade's first blow bites within this many texels of an edge. A blow after it carries the cut on from as far as
     * this behind where it has come to, up to this many of its steps ahead of it and this far to either side of its way
     * (texels); the cut turns toward the blow by at most this much (radians).
     */
    public static final float EDGE = 6, BEHIND = 5, AHEAD = 2.2f, STRIP = 9;
    static final double TURN = 0.55;
    /**
     * A blow's slit runs on this fast (texels a tick), wandering up to this far either side of its way (texels). A blow
     * carries the cut its power of a step; under this much of a texel, nothing (a swing hardly come back).
     */
    static final float RUNS = 4, WANDER = 1.3f, LEAST = 1f;
    /**
     * A blow's power is its damage over an iron sword's full swing ({@link tremor.core.lair.NestDrag#IRON}): anything
     * tears the flesh, a fist a sixth of a sword's step a blow (the owner, 2026-12-06: «может дать возможность шов рвать
     * чем угодно просто очень слабо»); under this much the blow sounds a knock, not a blade's bite.
     */
    public static final double WEAKEST = 0.3;
    /**
     * The cut weaves itself shut: this many ticks after the last blow that carried it, it starts at where it has come
     * to, closing back this fast (texels a tick), each texel's edges coming together over this many ticks before it
     * shuts, strands growing across meanwhile. Two to four blows at a steady pace (a sword's swing comes back in 13
     * ticks, an axe's in 20 to 25) never meet it; a pause of a few seconds loses the cut.
     */
    public static final float WEAVE_AFTER = 40, WEAVE_RATE = 1.2f, KNIT = 8;

    /** What is seen of each texel at one moment. */
    public static final class Field {
        /** Nothing there: the slit, the gap. */
        public final boolean[] open;
        /** How far the flesh has swollen and curled at the edge of a gap, 0..1. */
        public final float[] lip;
        /** How raw it is, 1 just cut .. 0. */
        public final float[] raw;
        /** A cut healed over a moment ago, 1 .. 0. */
        public final float[] scar;
        /** A strand grown across a gap that weaves itself shut, 0 none .. 1 about to close. */
        public final float[] knit;

        Field(int n) {
            open = new boolean[n];
            lip = new float[n];
            raw = new float[n];
            scar = new float[n];
            knit = new float[n];
        }
    }

    public final int w, h;
    public final long seed;
    public final int look;
    private final int salt;
    private final boolean[] in;
    /** How many texels of the membrane lie beyond each one, in a row, each way: 0 at its edge. */
    private final int[] left, right, below, above;
    private final float[] cutAt, healAt;

    private float tornAt = NEVER;
    /** At the tear: how far each texel is from the cut (texels). */
    private float[] far;

    /**
     * The cut's course (the server's): the edge it began at (0 low u, 1 high u, 2 low v, 3 high v; -1 none), how far a
     * full blow carries it (texels), its way unwandered half a texel a point from the edge on, the point that cut each
     * texel last, and when it starts weaving itself shut.
     */
    private int side = -1;
    private float step;
    private final float[] wayU, wayV;
    private int points;
    private final int[] order;
    private float weaveAt = NEVER;

    /** The last blow's dent: where, when, which way it pushed (+1, -1 along the membrane's own way through). */
    private float dentU, dentV, dentAt = NEVER;
    private int dentPush;

    private final Field field;
    /** The pull on each texel as it is, and as it was before any weaving: what the gap was. */
    private final float[] weight, before, near, kernel, knitSum, knitWeight;
    private final float[] opens;
    /** {@link #remains}, worked out once a texel: 0 not yet, 1 it stays, 2 it goes. */
    private byte[] stays;

    /**
     * @param cells the cells of the tunnel's section that are membrane: bit x + y * blocksWide (x along it, y up)
     */
    public Membrane(int blocksWide, int blocksHigh, long cells, long seed, int look) {
        w = blocksWide * PIXELS;
        h = blocksHigh * PIXELS;
        this.seed = seed;
        this.look = look;
        salt = (int) (seed ^ seed >>> 32);
        int n = w * h;
        in = new boolean[n];
        for (int i = 0; i < n; i++) {
            in[i] = (cells >>> (i % w / PIXELS + i / w / PIXELS * blocksWide) & 1) != 0;
        }
        left = new int[n];
        right = new int[n];
        below = new int[n];
        above = new int[n];
        for (int i = 0; i < n; i++) {
            if (in[i]) {
                left[i] = i % w > 0 && in[i - 1] ? left[i - 1] + 1 : 0;
                below[i] = i >= w && in[i - w] ? below[i - w] + 1 : 0;
            }
        }
        for (int i = n - 1; i >= 0; i--) {
            if (in[i]) {
                right[i] = i % w < w - 1 && in[i + 1] ? right[i + 1] + 1 : 0;
                above[i] = i < n - w && in[i + w] ? above[i + w] + 1 : 0;
            }
        }
        cutAt = new float[n];
        healAt = new float[n];
        Arrays.fill(cutAt, NEVER);
        Arrays.fill(healAt, NEVER);
        wayU = new float[4 * (w + h) + 8];
        wayV = new float[wayU.length];
        order = new int[n];
        field = new Field(n);
        weight = new float[n];
        before = new float[n];
        near = new float[n];
        knitSum = new float[n];
        knitWeight = new float[n];
        opens = new float[n];
        int side = 2 * REACH + 1;
        kernel = new float[side * side];
        for (int dv = -REACH; dv <= REACH; dv++) {
            for (int du = -REACH; du <= REACH; du++) {
                kernel[du + REACH + (dv + REACH) * side] = Math.max(0, 1 - (float) Math.hypot(du, dv) / REACH);
            }
        }
    }

    // ---- what is read of it ----

    public boolean in(int u, int v) {
        return u >= 0 && v >= 0 && u < w && v < h && in[u + v * w];
    }

    /** How many texels of the membrane lie beyond texel {@code i} in a row: 0 to its left, 1 right, 2 below, 3 above. */
    public int toEdge(int i, int side) {
        return (side == 0 ? left : side == 1 ? right : side == 2 ? below : above)[i];
    }

    public float tornAt() {
        return tornAt;
    }

    /**
     * Whether cell {@code x, y, z} is one of a membrane's across the way, where no block is put while it is whole: its
     * least corner {@code cx, cy, cz}, along x (else z), so many cells wide and high, a bit a cell (across + up * wide).
     */
    public static boolean covers(int cx, int cy, int cz, boolean alongX, int wide, int high, long cells, int x, int y, int z) {
        int across = alongX ? x - cx : z - cz, up = y - cy;
        return (alongX ? z == cz : x == cx) && across >= 0 && up >= 0 && across < wide && up < high
                && (cells >>> (across + up * wide) & 1) != 0;
    }

    public boolean torn() {
        return tornAt != NEVER;
    }

    /** The edge the cut began at (0 low u, 1 high u, 2 low v, 3 high v), -1 none (the server's copy only). */
    public int side() {
        return side;
    }

    /** How many blows at full strength carry a cut from that edge across (the server's copy only); 0: none begun. */
    public int blowsAcross() {
        return side < 0 ? 0 : Math.round(span() / step);
    }

    private float span() {
        int i = (int) wayU[0] + (int) wayV[0] * w;
        return side < 2 ? left[i] + right[i] + 1 : below[i] + above[i] + 1;
    }

    /** Where the cut has come to at {@code now} (u, v; the server's copy only), or null: none, or all woven shut. */
    public float[] tip(float now) {
        int k = tipPoint(now);
        return k < 0 ? null : new float[] {wayU[k], wayV[k]};
    }

    public float dentU() {
        return dentU;
    }

    public float dentV() {
        return dentV;
    }

    public float dentAt() {
        return dentAt;
    }

    public int dentPush() {
        return dentPush;
    }

    public float cutAt(int i) {
        return cutAt[i];
    }

    public float healAt(int i) {
        return healAt[i];
    }

    /** The texels cut and not long healed, for telling the other side. */
    public int[] cuts() {
        int count = 0;
        for (float at : cutAt) {
            count += at != NEVER ? 1 : 0;
        }
        int[] out = new int[count];
        for (int i = 0, k = 0; i < cutAt.length; i++) {
            if (cutAt[i] != NEVER) {
                out[k++] = i;
            }
        }
        return out;
    }

    /** The other side's copy takes what it was told. */
    public void sync(int[] cuts, float[] cutAts, float[] healAts, float tornAt, float dentU, float dentV, float dentAt,
                     int dentPush) {
        Arrays.fill(cutAt, NEVER);
        Arrays.fill(healAt, NEVER);
        for (int k = 0; k < cuts.length; k++) {
            if (cuts[k] >= 0 && cuts[k] < cutAt.length) {
                cutAt[cuts[k]] = cutAts[k];
                healAt[cuts[k]] = healAts[k];
            }
        }
        this.dentU = dentU;
        this.dentV = dentV;
        this.dentAt = dentAt;
        this.dentPush = dentPush;
        if (tornAt != this.tornAt) {
            this.tornAt = tornAt;
            far = tornAt == NEVER ? null : farFromCut(tornAt);
        }
    }

    private boolean live(int i, float now) {
        return cutAt[i] <= now && healAt[i] > now;
    }

    // ---- cutting ----

    /**
     * A blow of {@code power} at (u, v), texels ({@code push}: which way through the membrane the flesh gives, +1 or -1).
     * A blow's first within {@link #EDGE} of an edge starts a cut there; each
     * blow after it near where the cut has come to, along the strip from that edge, carries it on toward the edge across
     * its power of a step (a step a half to a quarter of the way, by the membrane's width there: an iron sword's full
     * swing); one anywhere else only dents it too. Woven shut all the way back, the cut is gone and begins anew at an
     * edge.
     */
    public Did hit(float u, float v, double power, boolean axe, int push, float now) {
        if (torn()) {
            return Did.NOTHING;
        }
        dentU = u;
        dentV = v;
        dentAt = now;
        dentPush = push;
        if (!(power > 0)) {
            return Did.DENT;
        }
        int tip = tipPoint(now), edge = side;
        float span = 0, tu, tv;
        if (tip < 0) {
            int i = Math.max(0, Math.min(w - 1, (int) Math.floor(u))) + Math.max(0, Math.min(h - 1, (int) Math.floor(v))) * w;
            for (int s = 0, least = (int) EDGE + 1; s < 4 && in[i]; s++) {
                if (toEdge(i, s) < least) {
                    least = toEdge(i, s);
                    edge = s;
                }
            }
            if (edge < 0) {
                return Did.DENT; // no edge near: the blade finds nothing to bite on
            }
            // From the very edge, on the row (or the column) struck.
            span = edge < 2 ? left[i] + right[i] + 1 : below[i] + above[i] + 1;
            tu = edge == 0 ? i % w - left[i] + 0.5f : edge == 1 ? i % w + right[i] + 0.5f : i % w + 0.5f;
            tv = edge == 2 ? i / w - below[i] + 0.5f : edge == 3 ? i / w + above[i] + 0.5f : i / w + 0.5f;
        } else {
            tu = wayU[tip];
            tv = wayV[tip];
        }
        float fu = edge == 0 ? 1 : edge == 1 ? -1 : 0, fv = edge == 2 ? 1 : edge == 3 ? -1 : 0, pu = -fv, pv = fu;
        float ahead = (u - tu) * fu + (v - tv) * fv, aside = (u - tu) * pu + (v - tv) * pv;
        if (tip >= 0 && (ahead < -BEHIND || ahead > AHEAD * step || Math.abs(aside) > STRIP)) {
            return Did.DENT; // off the strip, or far from where the cut has come to
        }
        float full = tip < 0 ? span / Math.max(2, Math.min(4, Math.round(span / PIXELS) + 1)) : step;
        float forward = (float) (full * power);
        if (forward < LEAST) {
            return Did.DENT; // a swing not come back: the blade only knocks
        }
        side = edge;
        step = full;
        // On from where it has come to, toward the blow (a little), ragged whatever the hand.
        double turn = ahead > 2 ? Math.max(-TURN, Math.min(TURN, Math.atan2(aside, ahead))) : 0;
        float cu = (float) (fu * Math.cos(turn) + pu * Math.sin(turn));
        float cv = (float) (fv * Math.cos(turn) + pv * Math.sin(turn));
        float length = forward / (float) Math.cos(turn);
        for (int k = 0; k < cutAt.length; k++) {
            if (cutAt[k] != NEVER && healAt[k] > now) {
                // What has not shut yet stays open, the weaving stops; what was coming together opens again from as
                // far as it had come.
                float pull = Math.min(1, Math.max(0, now - cutAt[k]) / PART) * Math.min(1, (healAt[k] - now) / KNIT);
                if (cutAt[k] <= now && healAt[k] - now < KNIT) {
                    cutAt[k] = Math.max(cutAt[k], now - PART * pull);
                }
                healAt[k] = NEVER;
            }
        }
        int across = side ^ 1;
        points = tip + 1;
        for (float s = tip < 0 ? 0 : 0.5f; points < wayU.length; s += 0.5f) {
            float bu = tu + cu * s, bv = tv + cv * s, aside2 = wander(points);
            int x = (int) Math.floor(bu + pu * aside2), y = (int) Math.floor(bv + pv * aside2);
            if (!in(x, y)) {
                break; // at an edge
            }
            add(bu, bv);
            float at = now + s / RUNS;
            cut(x, y, at, points - 1);
            if (axe) { // a wider chop
                cut(x + (int) pu, y + (int) pv, at, points - 1);
            }
            if (s >= length && toEdge(x + y * w, across) > step * 0.5f) {
                break; // a short way left to the edge across is cut on to it
            }
        }
        if (points == 0) {
            side = -1;
            return Did.DENT; // the first texel strayed off the flesh (a corner): nothing to bite on
        }
        // It weaves itself shut, after a while, from where it has come to back.
        int last = points - 1;
        weaveAt = now + WEAVE_AFTER;
        for (int k = 0; k < cutAt.length; k++) {
            if (cutAt[k] != NEVER && healAt[k] == NEVER) {
                healAt[k] = weaveAt + KNIT + Math.max(0, last - order[k]) * 0.5f / WEAVE_RATE;
            }
        }
        return Did.CUT;
    }

    private void add(float u, float v) {
        wayU[points] = u;
        wayV[points] = v;
        points++;
    }

    /** How far the cut strays from its way at its point {@code k} (texels), the same along it whatever the blows. */
    private float wander(int k) {
        return (noise(k * 0.085f, 3, salt + 41) - 0.5f) * 2 * WANDER;
    }

    private void cut(int u, int v, float at, int point) {
        if (u < 0 || v < 0 || u >= w || v >= h || !in[u + v * w]) {
            return;
        }
        int i = u + v * w;
        order[i] = point;
        if (cutAt[i] == NEVER || healAt[i] <= at) { // else cut already and open still
            cutAt[i] = at;
            healAt[i] = NEVER;
        }
    }

    /** The last point of the cut's way whose texel is not shut at {@code now}; -1 none (none begun, or all woven shut). */
    private int tipPoint(float now) {
        if (side >= 0) {
            float fu = side == 0 ? 1 : side == 1 ? -1 : 0, fv = side == 2 ? 1 : side == 3 ? -1 : 0;
            for (int k = points - 1; k >= 0; k--) {
                float a = wander(k); // the texel the point cut: its way, strayed aside as it was
                int x = (int) Math.floor(wayU[k] - fv * a), y = (int) Math.floor(wayV[k] + fu * a);
                if (in(x, y) && cutAt[x + y * w] != NEVER && healAt[x + y * w] > now) {
                    return k;
                }
            }
        }
        side = -1;
        points = 0;
        return -1;
    }

    /**
     * A tick of its own: scars long healed are forgotten; a cut that runs from one edge to the one across tears it open
     * ({@link Did#TORN}, once); {@link Did#WEAVE} on the tick the cut begins to weave itself shut.
     */
    public Did tick(float now) {
        if (torn()) {
            return Did.NOTHING;
        }
        for (int i = 0; i < cutAt.length; i++) {
            if (healAt[i] + SCAR <= now) {
                cutAt[i] = healAt[i] = NEVER;
            }
        }
        if (spans(now)) {
            tear(now);
            return Did.TORN;
        }
        if (now >= weaveAt) {
            weaveAt = NEVER;
            return Did.WEAVE;
        }
        return Did.NOTHING;
    }

    /**
     * Whether the cut open at {@code now} runs from one edge of the membrane to the one across (left to right, or top
     * to bottom): its texels within two of each other are one cut, within two of an edge at it.
     */
    public boolean spans(float now) {
        int n = cutAt.length;
        boolean[] seen = new boolean[n];
        int[] queue = new int[n];
        for (int start = 0; start < n; start++) {
            if (seen[start] || !live(start, now)) {
                continue;
            }
            int size = 0, minU = w, maxU = -1, minV = h, maxV = -1;
            boolean l = false, r = false, b = false, a = false;
            queue[size++] = start;
            seen[start] = true;
            for (int q = 0; q < size; q++) {
                int i = queue[q], u = i % w, v = i / w;
                minU = Math.min(minU, u);
                maxU = Math.max(maxU, u);
                minV = Math.min(minV, v);
                maxV = Math.max(maxV, v);
                l |= left[i] <= 2;
                r |= right[i] <= 2;
                b |= below[i] <= 2;
                a |= above[i] <= 2;
                for (int y = Math.max(0, v - 2); y <= Math.min(h - 1, v + 2); y++) {
                    for (int x = Math.max(0, u - 2); x <= Math.min(w - 1, u + 2); x++) {
                        int j = x + y * w;
                        if (!seen[j] && live(j, now)) {
                            seen[j] = true;
                            queue[size++] = j;
                        }
                    }
                }
            }
            if (l && r && maxU - minU >= Math.min(12, w / 2) || b && a && maxV - minV >= Math.min(12, h / 2)) {
                return true;
            }
        }
        return false;
    }

    private void tear(float now) {
        tornAt = now;
        far = farFromCut(now);
    }

    /** How far each texel is from the cut as it is at {@code now} (a slit still running counts whole). */
    private float[] farFromCut(float now) {
        int n = cutAt.length;
        float[] d = new float[n];
        for (int i = 0; i < n; i++) {
            d[i] = cutAt[i] != NEVER && healAt[i] > now ? 0 : 1e6f;
        }
        float diagonal = 1.414f;
        for (int v = 0; v < h; v++) {
            for (int u = 0; u < w; u++) {
                int i = u + v * w;
                float best = d[i];
                best = u > 0 ? Math.min(best, d[i - 1] + 1) : best;
                best = v > 0 ? Math.min(best, d[i - w] + 1) : best;
                best = u > 0 && v > 0 ? Math.min(best, d[i - w - 1] + diagonal) : best;
                best = u < w - 1 && v > 0 ? Math.min(best, d[i - w + 1] + diagonal) : best;
                d[i] = best;
            }
        }
        for (int v = h - 1; v >= 0; v--) {
            for (int u = w - 1; u >= 0; u--) {
                int i = u + v * w;
                float best = d[i];
                best = u < w - 1 ? Math.min(best, d[i + 1] + 1) : best;
                best = v < h - 1 ? Math.min(best, d[i + w] + 1) : best;
                best = u < w - 1 && v < h - 1 ? Math.min(best, d[i + w + 1] + diagonal) : best;
                best = u > 0 && v < h - 1 ? Math.min(best, d[i + w - 1] + diagonal) : best;
                d[i] = best;
            }
        }
        return d;
    }

    // ---- what is seen ----

    /**
     * Whether texel (u, v) stays after the tear. Look 0: ragged remains round the rim, shreds hanging from the top
     * (long ones only by the walls, over the middle of the way a short fringe), stubs at the sides, nothing left on
     * the floor. Look 1: the flesh parted like two curtains, with a ragged gap between them.
     */
    public boolean remains(int u, int v) {
        if (!in(u, v)) {
            return false;
        }
        if (stays == null) {
            stays = new byte[w * h];
        }
        int i = u + v * w;
        if (stays[i] == 0) {
            stays[i] = (byte) (staysAfterTheTear(u, v, i) ? 1 : 2);
        }
        return stays[i] == 1;
    }

    private boolean staysAfterTheTear(int u, int v, int i) {
        if (look == 1) {
            // The other look: the flesh parted like two curtains, more of it the higher up, a ragged gap between
            // them to step through (never less than two fifths of the way), a short fringe along the top.
            float up = (below[i] + 0.5f) / (below[i] + above[i] + 1), most = (left[i] + right[i] + 1) * 0.3f;
            float hang = 3 + 7 * (float) Math.pow(up, 1.3);
            float l = Math.min(most, (int) (hang + 3.2f * noise(v / 5f, 1, salt + 22)) + hash(v, 3, salt) % 2);
            float r = Math.min(most, (int) (hang + 3.2f * noise(v / 5f, 2, salt + 23)) + hash(v, 4, salt) % 2);
            int fringe = 1 + (int) (4 * noise(u / 3f, 0, salt + 21)) + hash(u / 2, 1, salt) % 2;
            return above[i] < fringe || left[i] < l || right[i] < r;
        }
        // The shreds from the top hang long only by the walls; over the middle of the way a short fringe (the owner,
        // 2026-11-27: a flap in the middle of the passage «сильно выпирает»).
        int top = Math.min(FRINGE + Math.max(0, HUG - Math.min(left[i], right[i])),
                2 + (int) (9 * Math.pow(noise(u / 3.5f, 0, salt + 21), 1.6)) + hash(u / 2, 1, salt) % 3
                        + (hash(u / 2, 2, salt) % 6 == 0 ? 5 : 0));
        int l = 1 + (int) (3.2f * noise(v / 4f, 1, salt + 22)) + hash(v, 3, salt) % 2;
        int r = 1 + (int) (3.2f * noise(v / 4f, 2, salt + 23)) + hash(v, 4, salt) % 2;
        return above[i] < top || left[i] < l || right[i] < r;
    }

    /** What is seen of each texel at {@code now}; the same arrays every time. */
    public Field field(float now) {
        int n = cutAt.length, side = 2 * REACH + 1;
        Arrays.fill(weight, 0);
        Arrays.fill(before, 0);
        Arrays.fill(near, 0);
        Arrays.fill(knitSum, 0);
        Arrays.fill(knitWeight, 0);
        Arrays.fill(field.raw, 0);
        for (int i = 0; i < n; i++) {
            if (!live(i, now)) {
                continue;
            }
            int u = i % w, v = i / w;
            float age = now - cutAt[i], left = healAt[i] - now;
            float parted = Math.min(1, age / PART), pull = parted * Math.min(1, left / KNIT);
            float swell = Math.min(1, age / SWELL) * Math.min(1, left / SWELL);
            float raw = Math.max(0, 1 - age / RAW), knit = Math.max(0, 1 - left / KNIT);
            for (int dv = -REACH; dv <= REACH; dv++) {
                int y = v + dv;
                if (y < 0 || y >= h) {
                    continue;
                }
                for (int du = -REACH; du <= REACH; du++) {
                    int x = u + du;
                    float k = kernel[du + REACH + (dv + REACH) * side];
                    if (x < 0 || x >= w || k <= 0) {
                        continue;
                    }
                    int j = x + y * w;
                    weight[j] += pull * k;
                    before[j] += parted * k;
                    if (Math.abs(du) <= 1 && Math.abs(dv) <= 1) {
                        near[j] = Math.max(near[j], swell);
                    }
                    if (du * du + dv * dv <= 16) {
                        field.raw[j] = Math.max(field.raw[j], raw);
                    }
                    if (du * du + dv * dv <= 9) {
                        knitSum[j] += knit * k;
                        knitWeight[j] += k;
                    }
                }
            }
        }
        boolean torn = torn() && far != null;
        // Which way the cut runs, by how far its live texels reach each way: strands grow across it.
        int minU = w, maxU = -1, minV = h, maxV = -1;
        for (int i = 0; i < n; i++) {
            if (live(i, now)) {
                minU = Math.min(minU, i % w);
                maxU = Math.max(maxU, i % w);
                minV = Math.min(minV, i / w);
                maxV = Math.max(maxV, i / w);
            }
        }
        boolean alongU = maxU - minU >= maxV - minV;
        for (int i = 0; i < n; i++) {
            int u = i % w, v = i / w;
            float gape = GAPE + RAGGED * (rnd(u, v, salt + 7) * 2 - 1);
            // When the tear reaches it: out from the cut, each texel a ragged bit sooner or later; never: the remains.
            opens[i] = !torn || !in[i] || remains(u, v) ? NEVER
                    : tornAt + Math.max(0, far[i] / SPREAD + (rnd(u, v, salt + 9) - 0.5f) * 3);
            boolean gap = live(i, now) || weight[i] >= gape;
            // A gap weaving itself shut: strands grow across what it was as its edges come together, one every
            // few texels along it, each in its own turn, from the edges of the gap in to its middle.
            float knit = knitWeight[i] > 0 ? knitSum[i] / knitWeight[i] : 0;
            int line = alongU ? u : v;
            boolean strand = in[i] && (live(i, now) || before[i] >= gape) && opens[i] > now
                    && hash(line, 13, salt) % 4 == 0
                    && knit > 0.08f + 0.3f * rnd(line, 14, salt) + 0.25f * Math.max(0, Math.min(1, (before[i] - gape) / 3));
            field.knit[i] = strand ? knit : 0;
            field.open[i] = !in[i] || gap && !strand || opens[i] <= now;
            field.lip[i] = Math.max(Math.min(1, near[i]), Math.max(0, Math.min(1, (weight[i] - gape + LIP) / LIP)));
            field.scar[i] = healAt[i] <= now && now < healAt[i] + SCAR ? 1 - (now - healAt[i]) / SCAR : 0;
        }
        if (torn) { // the flesh next to where the tear has passed swells and curls as the cut's edges do
            for (int i = 0; i < n; i++) {
                if (field.open[i]) {
                    continue;
                }
                int u = i % w, v = i / w;
                float passed = NEVER;
                for (int y = Math.max(0, v - 1); y <= Math.min(h - 1, v + 1); y++) {
                    for (int x = Math.max(0, u - 1); x <= Math.min(w - 1, u + 1); x++) {
                        passed = Math.min(passed, opens[x + y * w]);
                    }
                }
                if (passed <= now) {
                    field.lip[i] = Math.max(field.lip[i], Math.min(1, (now - passed) / SWELL));
                    field.raw[i] = Math.max(field.raw[i], Math.max(0, 1 - (now - passed) / RAW));
                }
            }
        }
        return field;
    }

    // ---- where a look meets it ----

    /**
     * Where a look from {@code eye} along {@code look} meets the membrane's plane, in texels (u, v; maybe off it), or
     * null if it looks away or from too far. The membrane's least corner is {@code corner}; {@code alongX}: u runs
     * along x and the plane is z = corner z + 0.5, else u runs along z and the plane is x = corner x + 0.5.
     */
    public static float[] aim(double[] corner, boolean alongX, double[] eye, double[] look) {
        int through = alongX ? 2 : 0, along = alongX ? 0 : 2;
        if (Math.abs(look[through]) < 1e-6) {
            return null;
        }
        double t = (corner[through] + 0.5 - eye[through]) / look[through];
        if (t <= 0 || t > 8) {
            return null;
        }
        return new float[] {(float) ((eye[along] + look[along] * t - corner[along]) * PIXELS),
                (float) ((eye[1] + look[1] * t - corner[1]) * PIXELS)};
    }

    // ---- its raggedness: the same numbers on both sides ----

    static int hash(int a, int c) {
        int x = a * 0x45D9F3B ^ c * 0x27D4EB2D;
        x ^= x >>> 15;
        x *= 0x2C1B3C6D;
        x ^= x >>> 12;
        return x & 0x7FFFFFFF;
    }

    public static int hash(int a, int b, int c) {
        return hash(hash(a, b) ^ 0x5BD1E995, c);
    }

    /** 0..1 */
    public static float rnd(int a, int b, int c) {
        return hash(a, b, c) % 10000 / 10000f;
    }

    /** Smooth noise along x, 0..1; each {@code row} its own. */
    public static float noise(float x, int row, int seed) {
        int a = (int) Math.floor(x);
        float f = x - a, e = f * f * (3 - 2 * f);
        return rnd(a, row, seed) * (1 - e) + rnd(a + 1, row, seed) * e;
    }
}
