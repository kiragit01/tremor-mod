package tremor.entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.IntPredicate;
import java.util.function.LongPredicate;

import tremor.awakening.AwakeningRules;
import tremor.core.VoxelView;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;

/**
 * The pace and the rules of a tremor eating its way to its prey ({@link Gnaw}), kept free of the game for tests. It
 * tears at several blocks at once (a bite), around the first one in its way, the more of them the nearer the prey
 * (it presses hardest toward them): never a neat tunnel a block wide. Each block takes it a time by its hardness
 * (vanilla's destroy time), give or take a lot, and they start at uneven moments; a heavier tremor eats faster and
 * bites wider, one in a frenzy faster and wider again, under it and diagonally too.
 */
final class GnawRules {
    /** Seconds a tremor of mass 1 takes over a block: this... */
    static final double BASE_SECONDS = 4;
    /** ...and this for every point of the block's hardness (dirt 0.5, stone 1.5, cobblestone and planks 2)... */
    static final double SECONDS_PER_HARDNESS = 4;
    /** ...at most this (obsidian: a wall of it holds a minute and a half a block, it does not save). */
    static final double MAX_SECONDS = 90;
    /** Each block takes its time give or take this share, at random (never a steady beat)... */
    static final double SPREAD = 0.4;
    /** ...and, but the first, starts up to this share of it late (the blocks of a bite loosen at uneven moments). */
    static final double LATE = 0.6;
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
    /**
     * ...but below it as deep as this when it found no way to their sound (deeper than it dives: the owner, 2026-12-10,
     * «если она слышит звук она до него копается если нет маршрута»)...
     */
    static final double DEPTH = SEEK;
    /** ...in a frenzy this far across and up: a player high over it has the ground under their feet eaten. */
    static final double FRENZY_RANGE = 12;
    static final double FRENZY_HEIGHT = 24;
    /**
     * A mob is a prey too once it has heard no player for this long (ticks), and the mob was loud within the last
     * {@link #MOB_RECENT_TICKS} (the owner, 2026-12-10: «если она на пике или охоте и долго не слышит игрока а мобы
     * сильно шумят то может пойти»): heard at least {@link #LOUD_MOB}, twice the faintest it hears (its steps within
     * some 10 blocks of it through the ground, 6 under 4 blocks with a room's air between; a mob landing hard much
     * farther). Gnawing or going in for it, it goes on however quiet the mob keeps.
     */
    static final int NO_PLAYER_TICKS = 600;
    static final double LOUD_MOB = 0.1;
    static final int MOB_RECENT_TICKS = 200;
    /** Blocks in a bite: one tremor 2 or 3, a heavier one 3 to 5, one in a frenzy 4 to 7. */
    static final int BITE = 2, HEAVY_BITE = 3, FRENZY_BITE = 4;
    static final int BITE_MORE = 1, HEAVY_BITE_MORE = 2, FRENZY_BITE_MORE = 3;
    /** A block around the first is the likelier in the bite the nearer the prey: its distance plus up to this. */
    static final double JITTER = 1.5;
    /** The line to the prey is looked along in steps this long (blocks). */
    static final double STEP = 0.2;
    /** No block on the line. */
    static final long NONE = Long.MIN_VALUE;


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

    /** How many blocks its next bite takes ({@link #BITE} and so on). */
    static int biteSize(double mass, boolean frenzy, Random random) {
        return frenzy ? FRENZY_BITE + random.nextInt(FRENZY_BITE_MORE + 1)
                : mass >= 2 ? HEAVY_BITE + random.nextInt(HEAVY_BITE_MORE + 1) : BITE + random.nextInt(BITE_MORE + 1);
    }

    /**
     * The blocks of a bite: {@code first} (the first in its way) and up to {@code size - 1} of the 26 around it that
     * it may eat ({@code eatable}), the nearer {@code prey} the likelier (each scored by its distance to the prey plus a
     * random 0..{@link #JITTER}, the lowest taken); never one under {@code first} but in a frenzy (the floor it crawls in
     * on stays). Voxels as {@link VoxelPos} packs, {@code first} first.
     */
    static List<Long> bite(long first, Vec3 prey, int size, boolean frenzy, Random random, LongPredicate eatable) {
        List<Long> around = new ArrayList<>();
        List<Double> score = new ArrayList<>();
        for (int dy = frenzy ? -1 : 0; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    long v = VoxelPos.offset(first, dx, dy, dz);
                    if ((dx != 0 || dy != 0 || dz != 0) && eatable.test(v)) {
                        around.add(v);
                        score.add(VoxelPos.center(v).distance(prey) + random.nextDouble() * JITTER);
                    }
                }
            }
        }
        List<Long> bite = new ArrayList<>(List.of(first));
        while (bite.size() < size && !around.isEmpty()) {
            int best = 0;
            for (int i = 1; i < around.size(); i++) {
                if (score.get(i) < score.get(best)) {
                    best = i;
                }
            }
            bite.add(around.remove(best));
            score.remove(best);
        }
        return bite;
    }

    static double range(boolean frenzy) {
        return frenzy ? FRENZY_RANGE : RANGE;
    }

    static double height(boolean frenzy) {
        return frenzy ? FRENZY_HEIGHT : HEIGHT;
    }

    /** How far below its bump a prey may be (blocks): {@link #DEPTH} if it found no way to their sound ({@code cut}). */
    static double depth(boolean cut) {
        return cut ? DEPTH : HEIGHT;
    }

    /** Whether a mob's sound heard {@code perceived} loud is loud enough to dig to ({@link #LOUD_MOB}). */
    static boolean loudMob(double perceived) {
        return perceived >= LOUD_MOB;
    }

    /**
     * Whether a loud mob is its prey: no player heard for {@code sincePlayer} ticks, the mob loud {@code sinceMob} ticks
     * ago, {@code at} whether it gnaws or goes in for it already ({@link #NO_PLAYER_TICKS}).
     */
    static boolean digsToMob(long sincePlayer, long sinceMob, boolean at) {
        return sincePlayer >= NO_PLAYER_TICKS && (at || sinceMob <= MOB_RECENT_TICKS);
    }

    /**
     * Whether eating the block at height {@code y} of the column a player stands on, the block under their feet at
     * {@code feet}, brings them down (the owner: a pillar of ordinary blocks eaten from under just hangs there): it is
     * that block, or every block over it up to that one falls once nothing holds it ({@code falls}, by height: sand,
     * gravel, concrete powder, which the game's own physics drop).
     */
    static boolean bringsDown(int y, int feet, IntPredicate falls) {
        for (int k = y + 1; k <= feet; k++) {
            if (!falls.test(k)) {
                return false;
            }
        }
        return y <= feet;
    }

    /**
     * Whether it eats a block: one there ({@code air} false) that a player can break ({@code hardness} at least 0: not
     * bedrock, a barrier, a portal frame), not in {@code #tremor:protected}, not the mod's own ({@code ours}: a
     * lair's node, the trial's oil), and not one that holds things ({@code holds}: a block entity, a chest, a furnace)
     * if the server keeps those out of it ({@code containers} false: {@code behavior.contact.eatContainers}).
     */
    static boolean eatable(boolean air, double hardness, boolean isProtected, boolean ours, boolean holds,
                           boolean containers) {
        return !air && hardness >= 0 && !isProtected && !ours && (containers || !holds);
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
