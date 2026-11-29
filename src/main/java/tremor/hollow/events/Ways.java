package tremor.hollow.events;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.SurfacePath;

/**
 * The ways of a level of the hollow as its events are laid along them: each the cells a player walks from its mouth to
 * its heart (the planning's paths, as written), which steps of it are taken by an event already, and the cells the
 * level keeps open. Events lie {@value #FROM_START} steps or more along a way and from where the player comes in, and
 * out of the last {@value #HEART_ZONE} steps before its heart, which are kept for an event at the heart (otherwise the
 * events along the way took them first: run 20261127-171452); {@value #GAP} steps apart. Server thread.
 */
final class Ways {
    static final int FROM_START = 7, HEART_ZONE = 10, GAP = 2;

    final ServerLevel level;
    final List<List<BlockPos>> paths;
    final List<BlockPos> hearts;
    final BlockPos start;
    /** The level's cells kept open (its ways): an event's own open cells join them. */
    final LongSet open;
    final long seed;
    final boolean nightmare;
    private final boolean[][] taken;
    final SurfacePath.Solid rock;
    /** Why places were turned down, by reason, for the log of an event that found none. */
    final java.util.Map<String, Integer> misses = new java.util.TreeMap<>();

    Ways(ServerLevel level, List<List<BlockPos>> paths, List<BlockPos> hearts, BlockPos start, LongSet open, long seed,
         boolean nightmare) {
        this.level = level;
        this.paths = paths;
        this.hearts = hearts;
        this.start = start;
        this.open = open;
        this.seed = seed;
        this.nightmare = nightmare;
        taken = new boolean[paths.size()][];
        for (int w = 0; w < paths.size(); w++) {
            taken[w] = new boolean[paths.get(w).size()];
        }
        rock = (x, y, z) -> HollowParts.solid(level, new BlockPos(x, y, z));
    }

    /** A place was turned down for {@code why}; false, so that a placer may return it. */
    boolean miss(String why) {
        misses.merge(why, 1, Integer::sum);
        return false;
    }

    List<BlockPos> path(int w) {
        return paths.get(w);
    }

    /** Whether steps {@code from}..{@code to} of way {@code w} are free, and where events may lie (at its heart: its end). */
    boolean free(int w, int from, int to, boolean atHeart) {
        List<BlockPos> path = paths.get(w);
        if (from < 0 || to >= path.size() || !atHeart && (from < FROM_START || to > path.size() - 1 - HEART_ZONE
                || path.get(from).distSqr(start) < FROM_START * FROM_START)) {
            return false;
        }
        for (int i = from; i <= to; i++) {
            if (taken[w][i]) {
                return false;
            }
        }
        return true;
    }

    /** Steps {@code from}..{@code to} of way {@code w} are taken, and {@value #GAP} more either side. */
    void take(int w, int from, int to) {
        for (int i = Math.max(0, from - GAP); i <= Math.min(taken[w].length - 1, to + GAP); i++) {
            taken[w][i] = true;
        }
    }

    /**
     * The steps of way {@code w} an event reaching {@code before} steps back and {@code after} on could lie at, free,
     * the longest straight and level stretch through the event first (it is seen coming, and the eye runs along it
     * from what heard to what answers; on a winding way nothing of it showed: run 20261127-170608), the rest in an
     * order of the seed and {@code salt}.
     */
    List<Integer> candidates(int w, int before, int after, long salt) {
        List<Integer> found = new ArrayList<>();
        List<BlockPos> path = paths.get(w);
        for (int i = before; i + after < path.size(); i++) {
            if (free(w, i - before, i + after, false)) {
                found.add(i);
            }
        }
        Collections.shuffle(found, new Random(seed ^ salt * 0x9E3779B97F4A7C15L ^ w));
        int[] run = new int[path.size()];
        for (int i : found) {
            run[i] = straightRun(path, i + after, before + after + 3);
        }
        found.sort((a, b) -> Integer.compare(run[b], run[a])); // stable: ties stay shuffled
        return found;
    }

    /** How many steps back from {@code to} (at most {@code most}) the way runs straight one way. */
    static int straightRun(List<BlockPos> path, int to, int most) {
        Direction heading = straight(path, to);
        int run = 0;
        while (heading != null && run < most && straight(path, to - run) == heading) {
            run++;
        }
        return run;
    }

    /** The way along x or z from {@code a} to {@code b} next to it on the level (any height); null if not one step. */
    static Direction step(BlockPos a, BlockPos b) {
        int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        if (Math.abs(dx) + Math.abs(dz) != 1) {
            return null;
        }
        return Direction.fromDelta(dx, 0, dz);
    }

    /**
     * The way's heading at step {@code i} if it runs straight through it, level or a block up or down a step (the
     * ways go down into the ground: level stretches are few, run 20261127-171040 had none fit); else null.
     */
    static Direction straight(List<BlockPos> path, int i) {
        if (i < 1 || i + 1 >= path.size()) {
            return null;
        }
        BlockPos a = path.get(i - 1), b = path.get(i), c = path.get(i + 1);
        Direction in = step(a, b), out = step(b, c);
        return in != null && in == out && Math.abs(a.getY() - b.getY()) <= 1 && Math.abs(b.getY() - c.getY()) <= 1
                ? in : null;
    }

    /**
     * Whether a player standing in {@code stand} sees {@code at} with nothing solid between, no farther than
     * {@code most} blocks from the eye: what a player coming that way is to see (or to strike, within a stroke's reach)
     * from there (the films of 2026-11-28 found an ear round a bend, a plate's plug round a corner from the plate, a
     * throat's root out of reach from the step before it).
     */
    boolean seen(BlockPos stand, net.minecraft.world.phys.Vec3 at, double most) {
        net.minecraft.world.phys.Vec3 eye = net.minecraft.world.phys.Vec3.atBottomCenterOf(stand).add(0, EYE, 0);
        return eye.distanceToSqr(at) <= most * most && HollowParts.sees(level, eye, at);
    }

    /** A standing player's eyes are this high over their feet (blocks). */
    static final double EYE = 1.62;

    /** The two sides across {@code heading}. */
    static Direction[] across(Direction heading) {
        return new Direction[]{heading.getClockWise(), heading.getCounterClockWise()};
    }

    /** The face of {@code pos} toward {@code side}, packed ({@link SurfacePath#face}). */
    static long face(BlockPos pos, Direction side) {
        return SurfacePath.face(pos.getX(), pos.getY(), pos.getZ(), side.get3DDataValue());
    }

    /** The middle of a face, a little off it toward where it looks, as a point. */
    static net.minecraft.world.phys.Vec3 off(long face, double out) {
        double[] m = SurfacePath.middle(face);
        int s = SurfacePath.side(face);
        return new net.minecraft.world.phys.Vec3(m[0] + out * SurfacePath.DX[s], m[1] + out * SurfacePath.DY[s],
                m[2] + out * SurfacePath.DZ[s]);
    }
}
