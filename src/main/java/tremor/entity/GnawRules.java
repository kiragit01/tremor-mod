package tremor.entity;

import java.util.Random;

import tremor.awakening.AwakeningRules;
import tremor.core.VoxelView;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;

/**
 * The pace and the rules of a tremor eating its way to its prey ({@link Gnaw}), kept free of the game for tests. A
 * block takes it a time by its hardness (vanilla's destroy time); a heavier tremor eats faster, one in a frenzy faster
 * again, and both take more around each block (the hole ragged), a frenzy diagonally too.
 */
final class GnawRules {
    /** Seconds a tremor of mass 1 takes over a block: this... */
    static final double BASE_SECONDS = 4;
    /** ...and this for every point of the block's hardness (dirt 0.5, stone 1.5, cobblestone and planks 2)... */
    static final double SECONDS_PER_HARDNESS = 4;
    /** ...at most this (obsidian: a wall of it holds a minute and a half a block, it does not save). */
    static final double MAX_SECONDS = 90;
    /** Each block takes its time give or take this share, at random (never a steady beat). */
    static final double SPREAD = 0.25;
    /** A heavier tremor eats faster: by its mass to this power (mass 2: 1.7 times, 3: 2.3, 9: 5.2)... */
    static final double MASS_POWER = 0.75;
    /** ...and one in a frenzy this many times faster again. */
    static final double FRENZY_SPEEDUP = 3;
    /**
     * Walled off from a prey this near (blocks, across), its way to them failing, it comes up to what stands between
     * (a sealed box: its search found no way in nor anywhere near, the third run)...
     */
    static final double SEEK = 16;
    /** ...and eats toward a prey at most this far from its bump (blocks, across)... */
    static final double RANGE = 6;
    /** ...and this far above or below it (as far as an Awakening reaches up)... */
    static final double HEIGHT = AwakeningRules.REACH_HEIGHT;
    /** ...in a frenzy this far across and up: a player high over it has the ground under their feet eaten. */
    static final double FRENZY_RANGE = 12;
    static final double FRENZY_HEIGHT = 24;
    /** With each block it takes up to this many more around it, each at this chance: one tremor... */
    static final int EXTRA = 1;
    static final double EXTRA_CHANCE = 0.35;
    /** ...a heavier one... */
    static final int HEAVY_EXTRA = 2;
    static final double HEAVY_EXTRA_CHANCE = 0.5;
    /** ...one in a frenzy. */
    static final int FRENZY_EXTRA = 3;
    static final double FRENZY_EXTRA_CHANCE = 0.75;
    /** The line to the prey is looked along in steps this long (blocks). */
    static final double STEP = 0.2;
    /** No block on the line. */
    static final long NONE = Long.MIN_VALUE;

    /** Around a block it eats: over it and beside it, never under it (the floor it crawls in on stays). */
    private static final int[][] FACES = {{0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
    /** In a frenzy every block around, under and diagonal too. */
    private static final int[][] AROUND = new int[26][];

    static {
        int i = 0;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if (dx != 0 || dy != 0 || dz != 0) {
                        AROUND[i++] = new int[]{dx, dy, dz};
                    }
                }
            }
        }
    }

    private GnawRules() {
    }

    /** How many times faster than a tremor of mass 1 one of {@code mass} eats (a mass under 1 counts as 1). */
    static double speedup(double mass, boolean frenzy) {
        return Math.pow(Math.max(1, mass), MASS_POWER) * (frenzy ? FRENZY_SPEEDUP : 1);
    }

    /**
     * Seconds it takes over a block of {@code hardness} (vanilla's destroy time, at least 0), {@code roll} in [0, 1)
     * drawn at random: {@link #BASE_SECONDS} plus {@link #SECONDS_PER_HARDNESS} a point, at most {@link #MAX_SECONDS},
     * give or take {@link #SPREAD}, over {@link #speedup}.
     */
    static double blockSeconds(double hardness, double mass, boolean frenzy, double roll) {
        double seconds = Math.min(MAX_SECONDS, BASE_SECONDS + Math.max(0, hardness) * SECONDS_PER_HARDNESS);
        return seconds * (1 + SPREAD * (2 * roll - 1)) / speedup(mass, frenzy);
    }

    /** How many more blocks around it go with the one it has eaten. */
    static int extras(double mass, boolean frenzy, Random random) {
        int max = frenzy ? FRENZY_EXTRA : mass >= 2 ? HEAVY_EXTRA : EXTRA;
        double chance = frenzy ? FRENZY_EXTRA_CHANCE : mass >= 2 ? HEAVY_EXTRA_CHANCE : EXTRA_CHANCE;
        int n = 0;
        while (n < max && random.nextDouble() < chance) {
            n++;
        }
        return n;
    }

    /** Where those may be, as offsets from the block eaten: over and beside it; in a frenzy all 26 around. */
    static int[][] around(boolean frenzy) {
        return frenzy ? AROUND : FACES;
    }

    static double range(boolean frenzy) {
        return frenzy ? FRENZY_RANGE : RANGE;
    }

    static double height(boolean frenzy) {
        return frenzy ? FRENZY_HEIGHT : HEIGHT;
    }

    /**
     * Whether it eats a block: one there ({@code air} false) that a player can break ({@code hardness} at least 0: not
     * bedrock, a barrier, a portal frame), not in {@code #tremor:protected} and not the mod's own ({@code ours}: a
     * lair's node, the trial's oil).
     */
    static boolean eatable(boolean air, double hardness, boolean isProtected, boolean ours) {
        return !air && hardness >= 0 && !isProtected && !ours;
    }

    /**
     * The first solid voxel on the segment {@code from}-{@code to} (looked at every {@value #STEP} blocks), not counting
     * the one {@code from} is in nor {@code skip} (the one its bump is in: never its own ground from under it);
     * {@link #NONE} if there is none (or the segment is too long to look along).
     */
    static long firstSolid(VoxelView view, Vec3 from, Vec3 to, long skip) {
        double length = from.distance(to);
        if (!(length <= 64)) {
            return NONE;
        }
        long start = VoxelPos.containing(from);
        int steps = (int) Math.ceil(length / STEP);
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            long v = VoxelPos.containing(new Vec3(from.x() + (to.x() - from.x()) * t,
                    from.y() + (to.y() - from.y()) * t, from.z() + (to.z() - from.z()) * t));
            if (v != start && v != skip && view.isSolid(VoxelPos.x(v), VoxelPos.y(v), VoxelPos.z(v))) {
                return v;
            }
        }
        return NONE;
    }
}
