package tremor.depth;

import tremor.hollow.SlotLayout;

/**
 * Where each run of the trial lies ({@link TrialRuns}): a region of the wasteland and of the Depth of its own, slot
 * {@code s} shifted by ({@link #dx}, {@link #dz}) blocks from today's places. Slot 0 is today's places exactly (the
 * wasteland's arrival at 0.5 0.5, the ending's pool at -1600 1600, the Depth's arrival at 0.5 0.5), so every script
 * and film made for one player still works. The slots sit on the hollow's square spiral ({@link SlotLayout}),
 * {@value #SPACING_CHUNKS} chunks (4096 blocks) apart: far enough that nothing of one run (its chase, its Depth, its
 * ending's pool, each with its reach) is ever in sight of a player of another, even at the largest view distance.
 * Plain Java.
 */
public final class TrialSlots {
    public static final int SPACING_CHUNKS = 256;
    /**
     * Rings of the spiral used: 121 slots (49 before; the owner, 2026-12-10: «я вообще рассчитывал что нет никаких
     * ограничений ни по испытанию, ни по изнанке»). The farthest lies 20480 blocks out, its pool some 22300.
     */
    public static final int RINGS = 5;
    public static final int MAX_SLOTS = (2 * RINGS + 1) * (2 * RINGS + 1);
    /**
     * How far a run's places reach from its slot's middle (blocks). The wasteland's chase: the calm's wandering (30 s),
     * the wave 200 behind and the hole 170 ahead of where the player is then, the pool's area round it. The Depth: the
     * route laid from where the first frame ends (seven legs of at most 51 blocks and the wall), the tunnels behind
     * the wall's hole (170 cells and the cave). About 700 at most; 800 kept.
     */
    public static final int REACH = 800;
    /**
     * The ending's pool, from the slot's middle (today's), and how far its shore reaches round it: the shore and its
     * fissure lie within 90, its border ({@code BellyEnding.BORDER}) 28 short of this, the oil taking whoever goes
     * past it within a few blocks more.
     */
    public static final int POOL_X = -1600, POOL_Z = 1600, POOL_REACH = 220;
    /** The farthest a player sees (32 chunks). */
    public static final int VIEW = 512;

    private TrialSlots() {
    }

    /** Block offset x of slot {@code slot} from today's places. */
    public static int dx(int slot) {
        return SlotLayout.chunkX(slot, SPACING_CHUNKS) << 4;
    }

    /** Block offset z of slot {@code slot} from today's places. */
    public static int dz(int slot) {
        return SlotLayout.chunkZ(slot, SPACING_CHUNKS) << 4;
    }

    /**
     * The corners of the box every place of slot {@code slot} lies in, {x0, z0, x1, z1}: to check it against the world
     * border.
     */
    public static double[] box(int slot) {
        return new double[]{dx(slot) + Math.min(-REACH, POOL_X - POOL_REACH), dz(slot) + Math.min(-REACH, POOL_Z - POOL_REACH),
                dx(slot) + Math.max(REACH, POOL_X + POOL_REACH), dz(slot) + Math.max(REACH, POOL_Z + POOL_REACH)};
    }
}
