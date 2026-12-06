package tremor.hollow.parts;

/**
 * The paces and sizes of the hollow's parts (a mock of the look, {@link HollowParts}), shared by the server, which
 * times what happens, and the clients, which draw it. Plain Java.
 */
public final class PartRules {
    /** A boil bursts at this many full swings of an iron sword (its life: {@code HollowPart#life}), sooner with a stronger weapon. */
    public static final int BURST_HITS = 3;
    /** ...and at this many of a bare hand (the owner, 2026-12-06: «нарыв (рукой 6 раз)»), as many a blow for a boil of fewer. */
    public static final int BURST_HAND = 6;
    /** It flinches for this long after a stroke, and bursts over this long (ticks). */
    public static final double FLINCH_TICKS = 7, BURST_TICKS = 10;
    /** The slack runs along a cut cord this fast, and a signal along a living one (blocks a second): the eye follows. */
    public static final double SLACK_SPEED = 5, SIGNAL_SPEED = 6;
    /** A cord withers this long behind the slack's front (ticks). */
    public static final double WITHER_TICKS = 26;
    /** A plug withers open over this long (ticks); it is walked through from this long after it let go. */
    public static final double PLUG_OPEN_TICKS = 30, PLUG_PASS = 20;
    /** A veil is this much thinner than its cells either side along the way (blocks): its drawn thickness about. */
    public static final double PLUG_THIN = 0.2;
    /**
     * A shut plug or throat stands in the way this far either side of its middle (blocks), so that the eye of a player
     * pressed against it stays out of its blocks (the owner, 2026-11-28: «игрока не должно подпускать ровно настолько,
     * чтоб он не видел внутренность элемента»): they reach 0.89 off the middle at the most (64,000 drawn lumps
     * measured), the camera's near plane 0.1 past the eye, a player's half width 0.3.
     */
    public static final double PLUG_HALF = 0.7;
    /** The rock round a plug is smeared this many blocks off its cells at the most. */
    public static final int SMEAR_REACH = 4;
    /** A boil's box: this far out of its rock, this far either way across it (blocks). */
    public static final double BUD_OUT = 0.34, BUD_HALF = 0.3;
    /** A game time that never came: a part's moment that has not happened. */
    public static final int NEVER = -1_000_000;
    /** A plug shuts again over this long (ticks): fast, so one who let go of what held it open cannot run through it. */
    public static final double PLUG_CLOSE_TICKS = 12;
    /** A thing laid on a plate sinks into it over this long (ticks), holding the plate down meanwhile. */
    public static final double SWALLOW_TICKS = 160;

    /**
     * How far open a plug is at {@code now}, as ticks of its opening ({@link #PLUG_OPEN_TICKS} and on: open; a fifth
     * more: its rim's shreds gone too), negative while it is shut: it began to open at {@code opened} ({@link #NEVER}:
     * never) and to shut again at {@code closed} ({@link #NEVER}, or before it opened: not shutting). Shutting, it
     * grows back from its rim inward as it had withered open, faster.
     */
    public static double plugOpen(double now, int opened, int closed) {
        if (opened == NEVER) {
            return -1;
        }
        double full = 1.2 * PLUG_OPEN_TICKS;
        if (closed == NEVER || closed < opened) {
            return Math.max(0, Math.min(full, now - opened));
        }
        double left = Math.min(full, closed - opened) - Math.max(0, now - closed) * full / PLUG_CLOSE_TICKS;
        return left > 0 ? left : -1;
    }

    /** Where a cord's signal is at {@code since} ticks after it set out (blocks from its root; negative: none). */
    public static double signal(double since) {
        return since < 0 ? -1 : since / 20 * SIGNAL_SPEED;
    }

    /**
     * A block of a tentacle or a door's cord keeps a player off the face it sits on this many times its size (it stands
     * out 0.9 of it, its turned corners more), and is felt this many times its size either way along that face.
     */
    public static final double SOFT_OUT = 1.0, SOFT_ALONG = 0.6;

    /**
     * How far out from each side's faces ({@code out}, by side: the most any block needs, never less than it held) a
     * player's box {@code minX..maxZ} must go to clear the blocks of {@code chain} on the walls that it touches (each
     * {x, y, z of its point on the rock, the side of the rock there, two more, its size, ...}: the client's drawing of a
     * tentacle). One on the floor or the roof keeps nobody off (walked over, under), nor one behind its face.
     */
    public static void keepOff(float[][] chain, double minX, double minY, double minZ, double maxX, double maxY,
                               double maxZ, double[] out) {
        for (float[] b : chain) {
            int side = (int) b[3];
            int nx = SurfacePath.DX[side], nz = SurfacePath.DZ[side];
            double size = b[6], along = SOFT_ALONG * size;
            if (nx == 0 && nz == 0 || b[1] + along <= minY || b[1] - along >= maxY) {
                continue;
            }
            // Along the face across the way: z for a face looking along x, x for one looking along z.
            double t = nx != 0 ? b[2] : b[0], lo = nx != 0 ? minZ : minX, hi = nx != 0 ? maxZ : maxX;
            if (t + along <= lo || t - along >= hi) {
                continue;
            }
            double face = nx != 0 ? b[0] : b[2], near = nx > 0 ? minX : nx < 0 ? maxX : nz > 0 ? minZ : maxZ;
            double gap = (nx + nz) * (near - face), reach = SOFT_OUT * size;
            if (gap < reach && gap > -0.5) {
                out[side] = Math.max(out[side], reach - gap);
            }
        }
    }

    private PartRules() {
    }
}
