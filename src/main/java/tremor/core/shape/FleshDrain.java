package tremor.core.shape;

import tremor.core.math.SeedMix;
import tremor.core.noise.PerlinNoise;

/**
 * The flesh a hollow is made of when a player comes into it, and how it drains away (the owner, 2026-11-27: «сначало
 * всё окружение из плоти и оно быстро от игрока рассасывается в норм блоки оставляя лозу ... этот живой организм
 * мимикрировал под окружение»). Every face round the player is whole flesh at first, in three tones mottled in slow
 * blots; then each texel lets go at its own step ({@link #face}): a front runs out from the player, ragged by a slow
 * noise (ahead on one wall, behind on the next) and by each texel's own lot, so never a ring or an even wipe. Behind
 * the front the flesh draws back into thin wandering strands, the creature's vine, which thin out last
 * ({@link #STRANDS}); or it only breaks up into pixels over a wide band ({@link #PIXELS}). A texel darkens just before
 * it goes ({@link #rows}). One field over every face, so it runs on over their edges and round their corners. Plain
 * Java, the same for the same seed; drawing it is the caller's.
 */
public final class FleshDrain {
    /** A texel's tone: bare, the darker flesh, the flesh, the lighter flesh (as {@link WallSmear}'s). */
    public static final byte NONE = -1, DARK = 0, FLESH = 1, LIGHT = 2;
    /** Every texel is gone by this step; 20 steps a second. */
    public static final int STEPS = 60;
    /** How the flesh goes: drawing back into strands, or breaking up into pixels. */
    public static final int STRANDS = 0, PIXELS = 1;
    /** A texel is {@link #DARK} for this many steps before it goes. */
    private static final int FRINGE = 2;
    /** Steps: the front's run out to the reach, its raggedness, a texel's own lot, a strand's lingering; by style. */
    private static final double[] RUN = {30, 30}, RAG = {10, 10}, LOT = {5, 19}, LINGER = {14, 0};
    /** A strand is this wide at most, in the noise's own measure, and the strands' noise turns this often a block. */
    private static final double STRAND = 0.11, STRAND_PITCH = 0.83;
    /** The axes of its noise, turned off the world's grid, on which the faces lie: unturned it went in squares. */
    private static final double[] TURN = {0.6161, -0.3188, 0.7202, 0.6733, 0.6877, -0.2715, -0.4088, 0.6522, 0.6384};

    private FleshDrain() {
    }

    /**
     * The flesh on face {@code side} (a Direction's ordinal) of block (x, y, z), its lowest {@code rows} rows of texels
     * (16: the whole face; fewer on the side of a low block), seen from (px, py, pz) with the flesh reaching
     * {@code reach} blocks from there: for each texel ({@code v * 16 + u}, laid as {@link SwallowBlots} lays a face)
     * its tone into {@code tone} ({@link #NONE} over the rows) and the step it lets go at into {@code at}
     * (0 to {@link #STEPS} - 1). Returns the first and the last of those steps, {@code first << 8 | last}.
     */
    public static int face(int x, int y, int z, int side, int rows, double px, double py, double pz, double reach,
                           long seed, int style, byte[] tone, byte[] at) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        long mine = SeedMix.of(seed, ((x * 73856093L ^ y * 19349663L ^ z * 83492791L) * 6 + side));
        double sx = (seed & 1023) * 0.37, sy = (seed >>> 10 & 1023) * 0.37, sz = (seed >>> 20 & 1023) * 0.37;
        int first = STEPS, last = 0;
        for (int c = 0; c < 256; c++) {
            int u = c & 15, v = c >> 4;
            if (v >= rows) {
                tone[c] = NONE;
                at[c] = 0;
                continue;
            }
            double fu = (u + 0.5) / 16, fv = (v + 0.5) / 16;
            double wx = x + o[0] + a[0] * fu + b[0] * fv, wy = y + o[1] + a[1] * fu + b[1] * fv;
            double wz = z + o[2] + a[2] * fu + b[2] * fv;
            double tx = TURN[0] * wx + TURN[1] * wy + TURN[2] * wz + sx, ty = TURN[3] * wx + TURN[4] * wy + TURN[5] * wz + sy;
            double tz = TURN[6] * wx + TURN[7] * wy + TURN[8] * wz + sz;
            long lot = SeedMix.of(mine, c);
            double lot1 = (lot >>> 11 & 0xFFFFF) / (double) 0x100000, lot2 = (lot >>> 33 & 0xFFFFF) / (double) 0x100000;
            // Its tone: slow blots of the darker and the lighter flesh in the flesh, their rims ragged by its lot.
            double blot = PerlinNoise.noise(tx * 0.43 + 31.7, ty * 0.43 + 4.1, tz * 0.43 + 77.3) + 0.05 * (lot2 - 0.5);
            tone[c] = blot < -0.3 ? DARK : blot > 0.36 ? LIGHT : FLESH;
            // Its step: the front's, out from the eyes; held back by the slow noise, by its lot, and on a strand.
            double far = Math.sqrt((wx - px) * (wx - px) + (wy - py) * (wy - py) + (wz - pz) * (wz - pz));
            double step = 1 + RUN[style] * Math.min(1, far / reach)
                    + RAG[style] * (0.5 + 0.5 * PerlinNoise.noise(tx * 0.19 + 9.3, ty * 0.19 + 58.9, tz * 0.19 + 23.1))
                    + LOT[style] * lot1;
            if (LINGER[style] > 0) {
                double one = Math.abs(PerlinNoise.noise(tx * STRAND_PITCH, ty * STRAND_PITCH, tz * STRAND_PITCH));
                double two = Math.abs(PerlinNoise.noise(tx * STRAND_PITCH + 41.3, ty * STRAND_PITCH + 17.9, tz * STRAND_PITCH + 5.7));
                double strand = Math.max(0, 1 - Math.min(one, two) / STRAND);
                step += LINGER[style] * strand * (0.75 + 0.25 * lot2);
            }
            int s = Math.max(0, Math.min(STEPS - 1, (int) step));
            at[c] = (byte) s;
            first = Math.min(first, s);
            last = Math.max(last, s);
        }
        return first << 8 | last;
    }

    /**
     * The texels of a face still flesh once step {@code shown} is shown (those that let go later) whose tone is then
     * {@code t}, a row of bits to each row of the face into {@code rows} (16 of them, as {@link SwallowBlots#rects}
     * takes them): a texel within {@value #FRINGE} steps of going is {@link #DARK}. Returns how many.
     */
    public static int rows(byte[] tone, byte[] at, int shown, byte t, int[] rows) {
        int n = 0;
        for (int v = 0; v < 16; v++) {
            int row = 0;
            for (int u = 0; u < 16; u++) {
                int c = v * 16 + u;
                if (tone[c] != NONE && at[c] > shown && (at[c] - shown <= FRINGE && shown >= 0 ? DARK : tone[c]) == t) {
                    row |= 1 << u;
                    n++;
                }
            }
            rows[v] = row;
        }
        return n;
    }
}
