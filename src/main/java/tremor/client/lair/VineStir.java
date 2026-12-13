package tremor.client.lair;

import java.util.Random;

import tremor.client.hollow.VeinWeb;

/**
 * A very rare stir of a lair's web (the owner, 2026-11-27: «очень редкое движение у лозы? типа чтоб она могла либо
 * чуть удлиниться, либо чуть шевельнуться»): 20 to 40 seconds apart, never two at once, one face of the web within
 * {@link #SIGHT} blocks of the camera stirs, texel by texel on its own grid: a strand's free end grows on by two to four
 * texels over a second or so, holds a few seconds and draws back ({@link #GROW}), or two texels of a thin stretch of a
 * strand step a texel aside, the step running four to six texels along it, and it settles back ({@link #RIPPLE}). Both,
 * one or the other at random (the owner, 2026-11-27: «берем оба варианта»; {@code probe vine-a|vine-b|vine-ab|vine-off},
 * {@code vine-now}: the next one at once, on the face nearest the middle of the view). Client only: the server's step
 * on a vein knows none of it. Nothing is worked out while nothing stirs but whether one is due; a stir changes its
 * face's rectangles at rest and has its cell built again, nothing else. Main thread only.
 */
public final class VineStir {
    static final int OFF = 0, GROW = 1, RIPPLE = 2, BOTH = 3;
    /** Which stirs happen ({@link #OFF}: none). */
    static int mode = BOTH;
    /** Ticks from one stir's end to the next one's start, and up to this many more at random. */
    static final int GAP = 400, GAP_MORE = 400;
    /** A stir happens only on a face this near the camera (blocks), seen at rest. */
    static final double SIGHT = 12;
    /** The dev's stir now ({@code vine-now}) only this near (blocks), for a close shot. */
    static final double NOW_SIGHT = 5;
    /** Faces offered in a frame a stir is due in, kept at random as they come, tried in turn. */
    private static final int OFFERS = 16;
    /** The 8 steps on a face's grid, round in order. */
    private static final int[] DU = {1, 1, 0, -1, -1, -1, 0, 1}, DV = {0, 1, 1, 1, 0, -1, -1, -1};
    private static final int[] NONE = {};

    private static final Random RANDOM = new Random();
    /** The game tick the next stir is due at (MIN: the switch just turned on, one is due after a gap). */
    private static long due = Long.MIN_VALUE;
    /** Dev: the next one now, on the face nearest the middle of the view. */
    private static boolean at;
    /** Whether faces in sight are offered this frame ({@link #offer}): a stir is due. */
    static boolean looking;
    private static final VeinMesh.Face[] offered = new VeinMesh.Face[OFFERS];
    private static final Object[] offeredCell = new Object[OFFERS];
    private static int offers;
    private static double nearest;
    /** The stir under way: its face, the face's cell, its frames (extra texels, hidden ones), the tick of each. */
    private static VeinMesh.Face face;
    private static Object cell;
    private static int[][] extras, hiddens;
    private static long[] when;
    private static int step;

    private VineStir() {
    }

    /**
     * Leaving a world: the stir under way and the time of the next are of its clock. Kept, a world joined next whose
     * clock stood earlier had no stir till its own came up to that time.
     */
    static void forget() {
        face = null;
        cell = null;
        extras = hiddens = null;
        when = null;
        step = 0;
        offers = 0;
        due = Long.MIN_VALUE;
        java.util.Arrays.fill(offered, null);
        java.util.Arrays.fill(offeredCell, null);
    }

    /** The dev switch: {@code a}, {@code b}, {@code ab}, {@code off} or {@code now}. */
    public static String dev(String what) {
        switch (what) {
            case "a" -> mode = GROW;
            case "b" -> mode = RIPPLE;
            case "ab" -> mode = BOTH;
            case "off" -> mode = OFF;
            case "now" -> at = true;
            default -> throw new IllegalArgumentException("vine-a|vine-b|vine-ab|vine-off|vine-now");
        }
        due = Long.MIN_VALUE;
        return "probe: the web's stir " + (mode == GROW ? "A (grows)" : mode == RIPPLE ? "B (ripples)"
                : mode == BOTH ? "A and B" : "off") + (at ? ", the next one now" : "");
    }

    /**
     * Each frame before the web is drawn, at game tick {@code now}: the stir under way on by its frames; whether faces
     * should be offered ({@link #looking}). The cell of the face changed this frame (to be built again), or null.
     */
    static Object frame(long now) {
        looking = false;
        if (face == null) {
            if (mode == OFF && !at) {
                return null;
            }
            if (due == Long.MIN_VALUE) {
                due = at ? now : now + GAP + RANDOM.nextInt(GAP_MORE + 1);
            }
            looking = now >= due;
            offers = 0;
            nearest = Double.MAX_VALUE;
            return null;
        }
        boolean changed = false;
        while (face != null && now >= when[step]) {
            face.stir(extras[step], hiddens[step]);
            changed = true;
            if (++step == when.length) {
                face = null;
                due = now + GAP + RANDOM.nextInt(GAP_MORE + 1);
            }
        }
        Object c = cell;
        if (face == null) {
            cell = null;
        }
        return changed ? c : null;
    }

    /**
     * A face of web drawn at rest this frame {@code dx, dy, dz} from the camera (its middle), the camera looking along
     * {@code lx, ly, lz}: kept at random among those offered, or the one nearest the middle of the view for the dev's
     * stir now.
     */
    static void offer(VeinMesh.Face f, Object c, double dx, double dy, double dz, double lx, double ly, double lz) {
        double d2 = dx * dx + dy * dy + dz * dz;
        if (d2 > SIGHT * SIGHT || f.cut != 0 || f.dried != 0) {
            return;
        }
        if (at && d2 > NOW_SIGHT * NOW_SIGHT) {
            return; // the dev's stir now: close up
        }
        if (at) { // nearest the middle of the view first, then the rest
            double off = 1 - (dx * lx + dy * ly + dz * lz) / Math.sqrt(d2 + 1e-9);
            if (off < nearest) {
                nearest = off;
                System.arraycopy(offered, 0, offered, 1, OFFERS - 1);
                System.arraycopy(offeredCell, 0, offeredCell, 1, OFFERS - 1);
                offered[0] = f;
                offeredCell[0] = c;
                offers = Math.min(OFFERS, offers + 1);
            }
            return;
        }
        int k = offers < OFFERS ? offers : RANDOM.nextInt(offers + 1);
        offers++;
        if (k < OFFERS) {
            offered[k] = f;
            offeredCell[k] = c;
        }
    }

    /** After the faces were offered: the first of them a stir can be laid on begins (none: tried again next frame). */
    static void begin(long now) {
        if (!looking) {
            return;
        }
        looking = false;
        boolean grow = mode == GROW || mode == BOTH && RANDOM.nextBoolean() || mode == OFF;
        for (int i = 0; i < Math.min(offers, OFFERS); i++) {
            VeinMesh.Face f = offered[i];
            int[][][] frames = grow ? grow(f.texels, RANDOM) : ripple(f.texels, RANDOM);
            offered[i] = null;
            if (frames == null) {
                continue;
            }
            extras = frames[0];
            hiddens = frames[1];
            when = new long[extras.length];
            long t = now;
            for (int k = 0; k < when.length; k++) {
                when[k] = t;
                t += grow ? growTicks(k, when.length) : 3 + RANDOM.nextInt(4);
            }
            face = f;
            cell = offeredCell[i];
            step = 0;
            at = false;
            tremor.Tremor.LOGGER.info("Lair web stir: {} at {} {} {} side {}, {} frames over {} ticks",
                    grow ? "A grows" : "B ripples", f.x, f.y, f.z, f.side, when.length, t - now);
            break;
        }
        java.util.Arrays.fill(offered, null);
        java.util.Arrays.fill(offeredCell, null);
    }

    /**
     * Ticks a growth's frame {@code k} of {@code n} lasts: the end creeps on a texel each 8 to 24 ticks, holds 3 to 8
     * seconds at its longest, draws back a texel each 6 to 20.
     */
    private static int growTicks(int k, int n) {
        int out = n / 2; // frames 0..out-1 grow (the last of them the longest), out.. draw back
        return k < out - 1 ? 8 + RANDOM.nextInt(17) : k == out - 1 ? 60 + RANDOM.nextInt(101) : 6 + RANDOM.nextInt(15);
    }

    /**
     * A strand's free end on a face (a texel with one neighbour, off the face's edges) grown on by 2 to 4 texels, each
     * on from the last, now and then a step aside, never onto or beside another texel: the frames, {extras, hiddens},
     * the end growing a texel a frame and drawing back to none ({@code n} on and {@code n} back); null if no end can.
     */
    static int[][][] grow(int[] texels, Random r) {
        boolean[] on = grid(texels);
        for (int tries = 0; tries < 24 && texels.length > 0; tries++) {
            int t = texels[r.nextInt(texels.length)], u = VeinWeb.u(t), v = VeinWeb.v(t);
            if (u < 2 || u > 13 || v < 2 || v > 13) {
                continue;
            }
            int count = 0, from = 0;
            for (int d = 0; d < 8; d++) {
                if (on(on, u + DU[d], v + DV[d])) {
                    count++;
                    from = d;
                }
            }
            if (count != 1) {
                continue;
            }
            int dir = (from + 4) % 8, n = 2 + r.nextInt(3), len = 0, pu = u, pv = v, qu0 = u, qv0 = v;
            int[] path = new int[n];
            boolean[] grown = on.clone();
            while (len < n) {
                int turn = r.nextInt(10) < 3 ? (r.nextBoolean() ? 1 : -1) : 0;
                boolean stepped = false;
                for (int s : new int[]{turn, 0, -turn}) {
                    int d = (dir + s + 8) % 8, qu = pu + DU[d], qv = pv + DV[d];
                    if (qu < 0 || qu > 15 || qv < 0 || qv > 15 || grown[qv * 16 + qu]
                            || touches(grown, qu, qv, pu, pv, qu0, qv0)) {
                        continue;
                    }
                    grown[qv * 16 + qu] = true;
                    int shade = len == n - 1 ? 1 : Math.max(1, VeinWeb.shade(t) - r.nextInt(2));
                    path[len++] = t & ~0x3FF | qu | qv << 4 | shade << 8;
                    qu0 = pu;
                    qv0 = pv;
                    pu = qu;
                    pv = qv;
                    dir = d;
                    stepped = true;
                    break;
                }
                if (!stepped) {
                    break;
                }
            }
            if (len < 2) {
                continue;
            }
            int[][] extras = new int[2 * len][], hiddens = new int[2 * len][];
            for (int k = 0; k < 2 * len; k++) {
                extras[k] = java.util.Arrays.copyOf(path, k < len ? k + 1 : 2 * len - 1 - k);
                hiddens[k] = NONE;
            }
            return new int[][][]{extras, hiddens};
        }
        return null;
    }

    /**
     * A thin stretch of a strand on a face (4 to 6 texels, each with no more than two neighbours, off the face's edges)
     * stirred: two texels of it at a time a texel to one side, the step running along it and off its end, so it settles
     * back as it was: the frames, {extras, hiddens}, the last with none; null if no stretch can.
     */
    static int[][][] ripple(int[] texels, Random r) {
        boolean[] on = grid(texels);
        int[] index = new int[256];
        for (int i = 0; i < texels.length; i++) {
            index[VeinWeb.v(texels[i]) * 16 + VeinWeb.u(texels[i])] = i;
        }
        for (int tries = 0; tries < 24 && texels.length > 0; tries++) {
            int s = texels[r.nextInt(texels.length)];
            int length = 4 + r.nextInt(3), n = 0;
            int[] chain = new int[length]; // cells, v * 16 + u
            int c = VeinWeb.v(s) * 16 + VeinWeb.u(s), prev = -1;
            while (n < length && c >= 0) {
                int u = c & 15, v = c >> 4;
                if (u < 1 || u > 14 || v < 1 || v > 14 || neighbours(on, u, v) > 2) {
                    break;
                }
                chain[n++] = c;
                int next = -1;
                for (int d = 0; d < 8 && next < 0; d++) {
                    int q = (v + DV[d]) * 16 + u + DU[d];
                    if (on(on, u + DU[d], v + DV[d]) && q != prev && !has(chain, n, q)) {
                        next = q;
                    }
                }
                prev = c;
                c = next;
            }
            if (n < 4) {
                continue;
            }
            int du = (chain[n - 1] & 15) - (chain[0] & 15), dv = (chain[n - 1] >> 4) - (chain[0] >> 4);
            int side = r.nextBoolean() ? 1 : -1, pu = -Integer.signum(dv) * side, pv = Integer.signum(du) * side;
            int[] target = new int[n];
            int good = 0;
            for (int k = 0; k < n; k++) {
                int u = (chain[k] & 15) + pu, v = (chain[k] >> 4) + pv;
                boolean free = u >= 0 && u <= 15 && v >= 0 && v <= 15 && !on[v * 16 + u];
                for (int d = 0; free && d < 8; d++) {
                    int q = (v + DV[d]) * 16 + u + DU[d];
                    free = !on(on, u + DU[d], v + DV[d]) || has(chain, n, q);
                }
                target[k] = free ? v * 16 + u : -1;
                good += free ? 1 : 0;
            }
            if (good < 3) {
                continue;
            }
            int[][] extras = new int[n + 2][], hiddens = new int[n + 2][];
            for (int k = 0; k <= n + 1; k++) {
                int[] e = new int[2], h = new int[2];
                int m = 0;
                for (int j = k - 1; j <= k; j++) {
                    if (j >= 0 && j < n && k <= n && target[j] >= 0) {
                        int i = index[chain[j]];
                        h[m] = i;
                        e[m++] = texels[i] & ~0xFF | target[j] & 15 | (target[j] >> 4) << 4;
                    }
                }
                extras[k] = java.util.Arrays.copyOf(e, m);
                hiddens[k] = java.util.Arrays.copyOf(h, m);
            }
            return new int[][][]{extras, hiddens};
        }
        return null;
    }

    private static boolean[] grid(int[] texels) {
        boolean[] on = new boolean[256];
        for (int t : texels) {
            on[VeinWeb.v(t) * 16 + VeinWeb.u(t)] = true;
        }
        return on;
    }

    private static boolean on(boolean[] on, int u, int v) {
        return u >= 0 && u <= 15 && v >= 0 && v <= 15 && on[v * 16 + u];
    }

    private static int neighbours(boolean[] on, int u, int v) {
        int n = 0;
        for (int d = 0; d < 8; d++) {
            n += on(on, u + DU[d], v + DV[d]) ? 1 : 0;
        }
        return n;
    }

    /** Whether a texel at {@code u, v} would touch any but the two it grows on from ({@code pu, pv} and the one before). */
    private static boolean touches(boolean[] on, int u, int v, int pu, int pv, int bu, int bv) {
        for (int d = 0; d < 8; d++) {
            int qu = u + DU[d], qv = v + DV[d];
            if (on(on, qu, qv) && !(qu == pu && qv == pv) && !(qu == bu && qv == bv)) {
                return true;
            }
        }
        return false;
    }

    private static boolean has(int[] cells, int n, int c) {
        for (int k = 0; k < n; k++) {
            if (cells[k] == c) {
                return true;
            }
        }
        return false;
    }
}
