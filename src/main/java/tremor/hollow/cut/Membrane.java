package tremor.hollow.cut;

import java.util.Arrays;

/**
 * MOCK, easy to remove (the owner, 2026-11-27: cutting the flesh of a wall open with a sword or an axe; his idea of
 * 2026-11-20: hold and do something carefully while panic presses): a membrane of the creature's flesh across a
 * tunnel, and the cut in it. The membrane is a grid of texels, 16 a block, u along it and v up; the cut is the texels
 * a blade went through, each with the tick it was cut at and the tick it heals at. All that is shown follows from
 * those ({@link #field}): a cut texel is a slit at once, the flesh round it parts over the next ticks, farther where
 * more is cut near by (a long slit gapes in its middle and stays a hair at its ends, gashes that meet gape together),
 * its edges swelling as they go, each texel in its own ragged turn; nothing pops. Three ways of cutting to choose from
 * ({@link Way}); in each the membrane tears open once the cut runs from one edge to the one across, the hole running
 * out from the cut and leaving ragged remains round the rim ({@link #remains}). Times are ticks since the membrane was
 * laid. Plain Java, the same on both sides.
 */
public final class Membrane {
    /** How it is cut. */
    public enum Way {
        /** Every blow of a blade leaves a ragged gash where it lands, running to the nearest gash; no line. */
        HACK,
        /**
         * A ragged vein crosses it; the blade is led along the vein from either end, no faster than it cuts, and the
         * slit opens behind it. Off the vein the blade sticks: a slip, and the last of the slit closes up.
         */
        VEIN,
        /** The slit follows the blade anywhere but heals from its start: it has to be drawn across in one go. */
        SWEEP
    }

    /** What a blow or a tick of a held blade did. */
    public enum Did {
        NOTHING, DENT, CUT, SLIP, TORN
    }

    public static final int PIXELS = 16;
    /** How many looks there are to choose from ({@link #look}: 0 ..). */
    public static final int LOOKS = 2;
    public static final float NEVER = Float.POSITIVE_INFINITY;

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

    /** A gash of a sword and of an axe (texels long), how fast it runs (texels a tick), how far it looks for another. */
    static final float GASH_SWORD = 16, GASH_AXE = 11, GASH_RATE = 5, JOIN = 14;

    /** The blade is led along the vein this fast at most (texels a tick), within this far of it (texels)... */
    public static final float LEAD = 1.1f, ON = 2.5f;
    /** ...goes in within this far of either end, cuts toward an aim up to this far ahead... */
    static final float START = 3.5f;
    static final int AHEAD = 7;
    /** ...and off the vein this many ticks in a row it sticks: this much of the slit closes, the blade held this long. */
    public static final int OFF = 6;
    static final int BACK = 10;
    static final float STUCK = 18, CLOSE = 0.8f;

    /** A sweeping blade follows the aim this fast (texels a tick); its slit heals this long after, over these ticks. */
    public static final float RIP = 1.7f, HEAL = 34;
    static final float KNIT = 8;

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

        Field(int n) {
            open = new boolean[n];
            lip = new float[n];
            raw = new float[n];
            scar = new float[n];
        }
    }

    public final int w, h;
    public final long seed;
    public final Way way;
    public final int look;
    private final int salt;
    private final boolean[] in;
    /** How many texels of the membrane lie beyond each one, in a row, each way: 0 at its edge. */
    private final int[] left, right, below, above;
    private final float[] cutAt, healAt;
    /** The vein's texels in turn, edge to edge ({@link Way#VEIN}; else empty). */
    private final int[] vein;

    private float tornAt = NEVER;
    /** At the tear: how far each texel is from the cut (texels). */
    private float[] far;

    /** The vein: how much of it is cut, from which end, the aim on it in this hold, ticks off it, the blade stuck. */
    private float head = -1;
    private boolean fromEnd, on;
    private int off;
    private float stuckUntil = -1, slipAt = NEVER;
    /** The sweep: where the blade is, how far it has gone, when it last moved. */
    private float bladeU = Float.NaN, bladeV, gone, lastDrag = -100;
    /** The last blow's dent: where, when, which way it pushed (+1, -1 along the membrane's own way through). */
    private float dentU, dentV, dentAt = NEVER;
    private int dentPush;
    private int blows;

    private final Field field;
    private final float[] weight, near, kernel;
    private final float[] opens;
    /** {@link #remains}, worked out once a texel: 0 not yet, 1 it stays, 2 it goes. */
    private byte[] stays;

    /**
     * @param cells the cells of the tunnel's section that are membrane: bit x + y * blocksWide (x along it, y up)
     */
    public Membrane(int blocksWide, int blocksHigh, long cells, long seed, Way way, int look) {
        w = blocksWide * PIXELS;
        h = blocksHigh * PIXELS;
        this.seed = seed;
        this.way = way;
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
        vein = way == Way.VEIN ? vein() : new int[0];
        field = new Field(n);
        weight = new float[n];
        near = new float[n];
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

    public boolean torn() {
        return tornAt != NEVER;
    }

    /** The vein's texels (u + v * w) in turn from its start; empty unless {@link Way#VEIN}. */
    public int[] veinTexels() {
        return vein;
    }

    /** The vein's k-th texel from the end the cut began at (or from its start, not begun). */
    public int veinAt(int k) {
        return vein[fromEnd ? vein.length - 1 - k : k];
    }

    /** How much of the vein is cut (texels from the end the cut began at), -1 not begun. */
    public float head() {
        return head;
    }

    public boolean fromEnd() {
        return fromEnd;
    }

    /** The last slip ({@link #NEVER}: none), and until when the blade is stuck after it. */
    public float slipAt() {
        return slipAt;
    }

    public float stuckUntil() {
        return stuckUntil;
    }

    /** Where the blade is in the flesh (u, v), or null: the end of the vein's cut, the point of a sweep. */
    public float[] blade() {
        if (way == Way.VEIN && head >= 0 && vein.length > 0) {
            int i = veinAt(Math.min(vein.length - 1, (int) head));
            return new float[] {i % w + 0.5f, i / w + 0.5f};
        }
        return way == Way.SWEEP && !Float.isNaN(bladeU) ? new float[] {bladeU, bladeV} : null;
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
    public void sync(int[] cuts, float[] cutAts, float[] healAts, float tornAt, float head, boolean fromEnd,
                     float slipAt, float stuckUntil, float dentU, float dentV, float dentAt, int dentPush) {
        Arrays.fill(cutAt, NEVER);
        Arrays.fill(healAt, NEVER);
        for (int k = 0; k < cuts.length; k++) {
            if (cuts[k] >= 0 && cuts[k] < cutAt.length) {
                cutAt[cuts[k]] = cutAts[k];
                healAt[cuts[k]] = healAts[k];
            }
        }
        this.head = head;
        this.fromEnd = fromEnd;
        this.slipAt = slipAt;
        this.stuckUntil = stuckUntil;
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
     * A blow at (u, v): the flesh gives under it ({@code push}: which way through the membrane, +1 or -1); a blade's
     * blow in {@link Way#HACK} leaves a gash ({@code axe}: a shorter, wider one).
     */
    public Did hit(float u, float v, boolean blade, boolean axe, int push, float now) {
        if (torn() || blade && way != Way.HACK) {
            return Did.NOTHING; // a blade held to it goes in ({@link #drag}), it does not knock
        }
        dentU = u;
        dentV = v;
        dentAt = now;
        dentPush = push;
        if (!blade) {
            return Did.DENT;
        }
        gash(u, v, axe, now);
        return Did.CUT;
    }

    private void gash(float u, float v, boolean axe, float now) {
        int n = blows++;
        float length = (axe ? GASH_AXE : GASH_SWORD) * (0.8f + 0.4f * rnd(n, 1, salt));
        float du, dv, back = length / 2;
        // Toward the nearest cut, so that gashes meet; one alone slants steeply, to either side.
        int nearest = -1;
        float nearestFar = JOIN;
        for (int y = Math.max(0, (int) (v - JOIN)); y <= Math.min(h - 1, (int) (v + JOIN)); y++) {
            for (int x = Math.max(0, (int) (u - JOIN)); x <= Math.min(w - 1, (int) (u + JOIN)); x++) {
                float d = (float) Math.hypot(x + 0.5f - u, y + 0.5f - v);
                if (d < nearestFar && cutAt[x + y * w] != NEVER && healAt[x + y * w] > now) {
                    nearestFar = d;
                    nearest = x + y * w;
                }
            }
        }
        if (nearest >= 0 && nearestFar >= 2) {
            du = (u - nearest % w - 0.5f) / nearestFar;
            dv = (v - nearest / w - 0.5f) / nearestFar;
            back = Math.min(nearestFar + 1, length * 0.7f);
        } else {
            double slant = Math.toRadians(90 + (rnd(n, 2, salt) < 0.5f ? -1 : 1) * (20 + 35 * rnd(n, 3, salt)));
            du = (float) Math.cos(slant);
            dv = (float) Math.sin(slant);
        }
        float fore = length / 2;
        int steps = Math.round((back + fore) * 2);
        for (int k = 0; k <= steps; k++) {
            float along = k / 2f - back;
            float aside = (noise(k * 0.17f, n, salt + 41) - 0.5f) * 2.6f;
            int x = (int) Math.floor(u + du * along - dv * aside), y = (int) Math.floor(v + dv * along + du * aside);
            cut(x, y, now + k / 2f / GASH_RATE, NEVER);
            if (axe) { // a wider chop
                cut(Math.abs(du) > Math.abs(dv) ? x : x + 1, Math.abs(du) > Math.abs(dv) ? y + 1 : y,
                        now + k / 2f / GASH_RATE, NEVER);
            }
        }
    }

    /**
     * One tick of a blade held on the membrane, aimed at (u, v) (maybe off it): in {@link Way#VEIN} it is led along
     * the vein, in {@link Way#SWEEP} the slit follows it.
     */
    public Did drag(float u, float v, float now) {
        if (torn() || way == Way.HACK) {
            return Did.NOTHING;
        }
        float ticks = Math.max(0.5f, Math.min(2, now - lastDrag));
        boolean fresh = now - lastDrag > 3;
        lastDrag = now;
        return way == Way.VEIN ? lead(u, v, now, ticks) : sweep(u, v, now, ticks, fresh);
    }

    /** The blade let go of. */
    public void release() {
        bladeU = Float.NaN;
        on = false;
        off = 0;
    }

    private Did lead(float u, float v, float now, float ticks) {
        if (now < stuckUntil || vein.length == 0) {
            return Did.NOTHING;
        }
        int n = vein.length;
        if (head < 0) { // the blade goes in at either end
            float first = away(vein[0], u, v), last = away(vein[n - 1], u, v);
            if (Math.min(first, last) > START) {
                return Did.NOTHING;
            }
            fromEnd = last < first;
            head = 0;
        }
        int best = -1;
        float bestFar = Float.MAX_VALUE;
        for (int k = Math.max(0, (int) head - 2); k <= Math.min(n - 1, (int) head + AHEAD); k++) {
            float d = away(veinAt(k), u, v);
            if (d < bestFar) {
                bestFar = d;
                best = k;
            }
        }
        if (bestFar > ON) {
            if (on && ++off > OFF) {
                return slip(now);
            }
            return Did.NOTHING;
        }
        on = true;
        off = 0;
        float to = Math.min(best + 1, head + LEAD * ticks);
        if (to <= head) {
            return Did.NOTHING;
        }
        for (int k = (int) head; k < Math.min(n, (int) Math.ceil(to)); k++) {
            int i = veinAt(k);
            if (!live(i, now)) {
                cutAt[i] = now;
                healAt[i] = NEVER;
            }
        }
        head = to;
        if (head >= n) {
            tear(now);
            return Did.TORN;
        }
        return Did.CUT;
    }

    /**
     * The blade sticks: the last of the slit closes up, its edges coming together first and then its texels shutting
     * one after another from its end back, and the blade is held meanwhile.
     */
    private Did slip(float now) {
        int back = Math.min((int) head, BACK);
        for (int k = 0; k < back; k++) {
            healAt[veinAt((int) head - 1 - k)] = now + KNIT + (k + 1) * CLOSE;
        }
        if (head - back < 1) { // all of it closed: the blade goes in anew, at either end
            for (int k = 0; k < (int) Math.ceil(head); k++) {
                healAt[veinAt(k)] = Math.min(healAt[veinAt(k)], now + KNIT + (back + 1) * CLOSE);
            }
            head = -1;
        } else {
            head = (int) head - back;
        }
        stuckUntil = now + STUCK;
        slipAt = now;
        on = false;
        off = 0;
        return Did.SLIP;
    }

    private Did sweep(float u, float v, float now, float ticks, boolean fresh) {
        float tu = Math.max(0, Math.min(w - 0.01f, u)), tv = Math.max(0, Math.min(h - 0.01f, v));
        if (Float.isNaN(bladeU) || fresh) { // the blade goes in
            if (u < -START || v < -START || u > w + START || v > h + START) {
                return Did.NOTHING;
            }
            bladeU = tu;
            bladeV = tv;
            cut((int) bladeU, (int) bladeV, now, now + HEAL);
            return Did.CUT;
        }
        float du = tu - bladeU, dv = tv - bladeV, d = (float) Math.hypot(du, dv);
        if (d < 0.05f) {
            return Did.NOTHING;
        }
        float go = Math.min(d, RIP * ticks);
        du /= d;
        dv /= d;
        for (float s = 0.5f; s <= go; s += 0.5f) { // ragged whatever the hand: a texel to either side now and then
            float aside = Math.round((noise((gone + s) * 0.3f, 7, salt + 43) - 0.5f) * 2.4f);
            cut((int) Math.floor(bladeU + du * s - dv * aside), (int) Math.floor(bladeV + dv * s + du * aside), now,
                    now + HEAL + rnd((int) (gone + s), 9, salt) * 3);
        }
        gone += go;
        bladeU += du * go;
        bladeV += dv * go;
        cut((int) bladeU, (int) bladeV, now, now + HEAL);
        return Did.CUT;
    }

    private void cut(int u, int v, float at, float heal) {
        if (u < 0 || v < 0 || u >= w || v >= h || !in[u + v * w]) {
            return;
        }
        int i = u + v * w;
        if (cutAt[i] != NEVER && healAt[i] > at) {
            return; // cut already and open still
        }
        cutAt[i] = at;
        healAt[i] = heal;
    }

    private float away(int i, float u, float v) {
        return (float) Math.hypot(i % w + 0.5f - u, i / w + 0.5f - v);
    }

    /**
     * A tick of its own: scars long healed are forgotten, and a cut that runs from one edge to the one across tears it
     * open ({@link Did#TORN}, once).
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

    /** How far each texel is from the cut as it is at {@code now} (a gash still running counts whole). */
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
     * (now and then a long one), stubs at the sides, nothing left on the floor. Look 1: the flesh parted like
     * two curtains, with a ragged gap between them.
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
        int top = 2 + (int) (9 * Math.pow(noise(u / 3.5f, 0, salt + 21), 1.6)) + hash(u / 2, 1, salt) % 3
                + (hash(u / 2, 2, salt) % 6 == 0 ? 5 : 0);
        int l = 1 + (int) (3.2f * noise(v / 4f, 1, salt + 22)) + hash(v, 3, salt) % 2;
        int r = 1 + (int) (3.2f * noise(v / 4f, 2, salt + 23)) + hash(v, 4, salt) % 2;
        return above[i] < top || left[i] < l || right[i] < r;
    }

    /** What is seen of each texel at {@code now}; the same arrays every time. */
    public Field field(float now) {
        int n = cutAt.length, side = 2 * REACH + 1;
        Arrays.fill(weight, 0);
        Arrays.fill(near, 0);
        Arrays.fill(field.raw, 0);
        for (int i = 0; i < n; i++) {
            if (!live(i, now)) {
                continue;
            }
            int u = i % w, v = i / w;
            float age = now - cutAt[i], left = healAt[i] - now;
            float pull = Math.min(1, age / PART) * Math.min(1, left / KNIT);
            float swell = Math.min(1, age / SWELL) * Math.min(1, left / SWELL);
            float raw = Math.max(0, 1 - age / RAW);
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
                    if (Math.abs(du) <= 1 && Math.abs(dv) <= 1) {
                        near[j] = Math.max(near[j], swell);
                    }
                    if (du * du + dv * dv <= 16) {
                        field.raw[j] = Math.max(field.raw[j], raw);
                    }
                }
            }
        }
        boolean torn = torn() && far != null;
        for (int i = 0; i < n; i++) {
            float gape = GAPE + RAGGED * (rnd(i % w, i / w, salt + 7) * 2 - 1);
            // When the tear reaches it: out from the cut, each texel a ragged bit sooner or later; never: the remains.
            opens[i] = !torn || !in[i] || remains(i % w, i / w) ? NEVER
                    : tornAt + Math.max(0, far[i] / SPREAD + (rnd(i % w, i / w, salt + 9) - 0.5f) * 3);
            field.open[i] = !in[i] || live(i, now) || weight[i] >= gape || opens[i] <= now;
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

    // ---- the vein ----

    /** A ragged line from one edge to the one across: side to side, top to bottom, or slanting; texels in turn. */
    private int[] vein() {
        int kind = hash(1, 77, salt) % 3;
        float au, av, bu, bv;
        if (kind == 0) {
            au = 0;
            av = h / 6f + hash(2, 77, salt) % Math.max(1, h * 2 / 3);
            bu = w - 1;
            bv = h / 6f + hash(3, 77, salt) % Math.max(1, h * 2 / 3);
        } else if (kind == 1) {
            au = w / 6f + hash(2, 77, salt) % Math.max(1, w * 2 / 3);
            av = h - 1;
            bu = w / 6f + hash(3, 77, salt) % Math.max(1, w * 2 / 3);
            bv = 0;
        } else {
            au = 0;
            av = h - 1 - h / 8f - hash(2, 77, salt) % Math.max(1, h / 5);
            bu = w - 1;
            bv = h / 8f + hash(3, 77, salt) % Math.max(1, h / 5);
        }
        float length = (float) Math.hypot(bu - au, bv - av), sway = Math.min(6.5f, Math.min(w, h) / 5f);
        int steps = Math.max(1, Math.round(length * 2));
        int[] line = new int[steps * 3 + 3];
        int count = 0, lastU = 0, lastV = 0;
        for (int k = 0; k <= steps; k++) {
            float f = k / (float) steps, ends = Math.min(1, Math.min(f * 6, (1 - f) * 6));
            float aside = ((noise(k * 0.045f, 0, salt + 31) - 0.5f) * 2 * sway
                    + (noise(k * 0.2f, 1, salt + 32) - 0.5f) * 2.8f) * ends;
            int u = Math.max(0, Math.min(w - 1, Math.round(au + (bu - au) * f - (bv - av) / length * aside)));
            int v = Math.max(0, Math.min(h - 1, Math.round(av + (bv - av) * f + (bu - au) / length * aside)));
            while (count > 0 && Math.max(Math.abs(u - lastU), Math.abs(v - lastV)) > 1) { // no gaps in it
                lastU += Integer.signum(u - lastU);
                lastV += Integer.signum(v - lastV);
                line[count++] = lastU + lastV * w;
            }
            if (count == 0 || u != lastU || v != lastV) {
                line[count++] = u + v * w;
                lastU = u;
                lastV = v;
            }
        }
        return Arrays.copyOf(line, count);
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
