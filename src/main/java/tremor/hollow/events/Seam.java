package tremor.hollow.events;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import tremor.hollow.cut.Membrane;
import tremor.hollow.cut.Membranes;
import tremor.hollow.parts.HollowParts;

/**
 * Event 7, the seam (the draft, 2026-11-27; the cut is the owner's pick of the flesh cut the same day): where the way
 * doubles back past itself with a few blocks of rock between, a short way is opened through the rock, a block wide
 * and two high, and a membrane of flesh shuts it ({@link Membranes}); a sword or an axe cuts it open in two blows, and
 * the way is {@value #SAVES} steps or more shorter. Uncut, the long way is still there: nobody is shut in. Server thread.
 */
final class Seam extends Placed {
    /**
     * The short way skips at least this many steps of the long one, through this much rock at most and least, straight
     * or with one turn, rising or falling a block a step (level and straight ones were found in none of six hollows,
     * level ones with a turn in none of six more: runs 20261127-171452 and -171937).
     */
    static final int SAVES = 8, MOST_ROCK = 8, LEAST_ROCK = 1;

    private int membrane = -1;
    /** The seconds it gives, if its own ({@link SeamRules#seconds}: across the way, by its width); else its kind's. */
    private double seconds = -1;

    private Seam(EventKind kind) {
        super(kind);
    }

    @Override
    double seconds() {
        return seconds >= 0 ? seconds : super.seconds();
    }

    static Seam lay(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        for (int i : ways.candidates(w, 1, 1, 7)) {
            BlockPos a = path.get(i);
            for (int j = i + SAVES; j + 1 < path.size(); j++) {
                BlockPos b = path.get(j);
                int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ(), rock = Math.abs(dx) + Math.abs(dz) - 1;
                if (rock < LEAST_ROCK || rock > MOST_ROCK || Math.abs(b.getY() - a.getY()) > rock - 1
                        || !ways.free(w, j - 1, j + 1, false)) {
                    continue;
                }
                for (boolean xFirst : new boolean[]{true, false}) {
                    List<BlockPos> tunnel = tunnel(a, b, xFirst);
                    java.util.Set<BlockPos> carve = carve(tunnel, b);
                    if (!clean(ways, tunnel, carve, a, b)) {
                        continue;
                    }
                    for (BlockPos cell : carve) {
                        level.setBlock(cell, Blocks.AIR.defaultBlockState(), 3);
                        ways.open.add(cell.asLong());
                    }
                    // In the mouth of the short way, level with the long one, seen from it.
                    BlockPos mouth = tunnel.get(0);
                    Direction through = Ways.step(a, mouth);
                    Seam event = new Seam(EventKind.SEAM);
                    event.membrane = Membranes.lay(level, mouth, through, ways.seed ^ mouth.asLong());
                    if (event.membrane < 0) {
                        continue; // cannot be: the cells were just opened
                    }
                    for (BlockPos cell : carve) {
                        for (Direction side : Direction.Plane.HORIZONTAL) {
                            event.held.add(cell.relative(side).asLong());
                        }
                    }
                    event.path = path;
                    event.senseStep = event.answerStep = i;
                    event.sense = event.answer = new Vec3(mouth.getX() + 0.5, mouth.getY() + 1, mouth.getZ() + 0.5);
                    // Its plane across the short way: a blow near one edge starts the cut, one on across tears it.
                    Vec3 u = through.getAxis() == Direction.Axis.Z ? new Vec3(1, 0, 0) : new Vec3(0, 0, 1);
                    event.points.put("left", event.answer.add(u.scale(-0.4)));
                    event.points.put("right", event.answer.add(u.scale(0.25)));
                    event.points.put("through", Vec3.atCenterOf(tunnel.size() > 1 ? tunnel.get(1) : b).add(0, 0.6, 0));
                    event.where = "a short way of " + tunnel.size() + " blocks through the rock from " + text(a) + " (step "
                            + i + ") to " + text(b) + " (step " + j + "), " + (j - i) + " steps of the way, its membrane at "
                            + text(mouth);
                    ways.take(w, i - 1, i + 1);
                    ways.take(w, j - 1, j + 1);
                    return event;
                }
            }
        }
        ways.miss("no short way");
        return null;
    }

    /**
     * Event 7b, the seam across the way itself ({@link SeamRules}): where the way runs straight through a tunnel no
     * wider than {@value SeamRules#MOST_WIDE} and no higher than {@value SeamRules#MOST_HIGH}, walkable past it, a
     * membrane of flesh fills the tunnel's section and shuts the way the player must go. Anything tears it (a fist in 7,
     * 13 or 20 blows by its width); the time a fist takes is laid into the clock. Seen coming: the longest straight
     * stretch first ({@link Ways#candidates}).
     */
    static Seam across(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        List<int[]> cells = path.stream().map(p -> new int[]{p.getX(), p.getY(), p.getZ()}).toList();
        Membrane.Free free = (x, y, z) -> Membranes.free(level, new BlockPos(x, y, z));
        for (int i : ways.candidates(w, 1, SeamRules.PAST, 0x5EA7)) {
            Direction heading = Ways.straight(path, i);
            if (heading == null) {
                ways.miss("not straight");
                continue;
            }
            BlockPos at = path.get(i);
            List<int[]> section = Membranes.section(level, at, heading);
            if (section == null) {
                ways.miss("no tunnel across");
                continue;
            }
            boolean alongX = heading.getAxis() == Direction.Axis.Z;
            int[] size = SeamRules.size(section, alongX);
            if (!SeamRules.fits(size)) {
                ways.miss("too wide or high across");
                continue;
            }
            if (!SeamRules.passable(cells, i - 1, i + SeamRules.PAST, free)) {
                ways.miss("not walkable past it");
                continue;
            }
            // All of it within the crosshair's clear reach from the step before it, where it is cut from: a way stepping
            // down into a wider tunnel hid its far half behind the rock, and a fist's cut stopped there (runs
            // 20261206-201550, 20261207-102647); a plant in it took the blows.
            if (!struck(level, path.get(i - 1), section, alongX)) {
                ways.miss("not all in reach");
                continue;
            }
            Seam event = new Seam(EventKind.SEAM_ACROSS);
            event.membrane = Membranes.lay(level, at, heading, ways.seed ^ at.asLong());
            if (event.membrane < 0) {
                continue; // cannot be: its section was just found
            }
            event.seconds = SeamRules.seconds(size[0]);
            // The rock round it is held: no moving wall takes the frame its flesh is grown into.
            Direction aside = heading.getClockWise();
            for (int[] c : section) {
                BlockPos cell = new BlockPos(c[0], c[1], c[2]);
                for (Direction side : new Direction[]{aside, aside.getOpposite(), Direction.UP, Direction.DOWN}) {
                    event.held.add(cell.relative(side).asLong());
                }
            }
            // Its points: its middle, and along its row at chest height its two edges and its middle (a film's blows).
            int minA = Integer.MAX_VALUE, maxA = Integer.MIN_VALUE;
            double sx = 0, sy = 0, sz = 0;
            for (int[] c : section) {
                sx += c[0] + 0.5;
                sy += c[1] + 0.5;
                sz += c[2] + 0.5;
                if (c[1] == at.getY() + 1) {
                    minA = Math.min(minA, alongX ? c[0] : c[2]);
                    maxA = Math.max(maxA, alongX ? c[0] : c[2]);
                }
            }
            event.path = path;
            event.senseStep = event.answerStep = i;
            event.sense = event.answer = new Vec3(sx / section.size(), sy / section.size(), sz / section.size());
            double plane = alongX ? at.getZ() + 0.5 : at.getX() + 0.5, y = at.getY() + 1.1, wide = maxA + 1 - minA;
            double[] along = {minA + 0.25, minA + 0.55 * wide, maxA + 1 - 0.3};
            String[] names = {"left", "mid", "right"};
            for (int k = 0; k < names.length; k++) {
                event.points.put(names[k], alongX ? new Vec3(along[k], y, plane) : new Vec3(plane, y, along[k]));
            }
            event.points.put("through", Vec3.atBottomCenterOf(path.get(i + 1)).add(0, 0.6, 0));
            event.where = String.format(java.util.Locale.ROOT, "across the way at %s (step %d of %d), %d wide and %d high, "
                    + "%.1f s", text(at), i, path.size(), size[0], size[1], event.seconds);
            ways.take(w, i - 1, i + 1);
            return event;
        }
        ways.miss("no tunnel to shut");
        return null;
    }

    /**
     * Whether a player standing in {@code stand} can strike every part of a membrane over {@code section} (across a way
     * along z, {@code alongX}, or x): each cell empty air, and a clear line of the crosshair (the blocks' outlines, as
     * the game's own) from the eyes to near each corner of each cell in its plane, within a stroke's reach.
     */
    private static boolean struck(ServerLevel level, BlockPos stand, List<int[]> section, boolean alongX) {
        Vec3 eye = Vec3.atBottomCenterOf(stand).add(0, Ways.EYE, 0);
        for (int[] c : section) {
            if (!level.getBlockState(new BlockPos(c[0], c[1], c[2])).isAir()) {
                return false;
            }
            for (double u : new double[]{0.2, 0.8}) {
                for (double v : new double[]{0.2, 0.8}) {
                    Vec3 at = alongX ? new Vec3(c[0] + u, c[1] + v, c[2] + 0.5) : new Vec3(c[0] + 0.5, c[1] + v, c[2] + u);
                    if (eye.distanceToSqr(at) > STROKE * STROKE || level.clip(new ClipContext(eye, at, ClipContext.Block.OUTLINE,
                            ClipContext.Fluid.NONE, CollisionContext.empty())).getType() != HitResult.Type.MISS) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** A player's stroke reaches this far (blocks): the game's own block reach. */
    private static final double STROKE = 4.5;

    /**
     * The cells from {@code a} to {@code b} (neither among them) along x and then z, or z and then x: the first level
     * with {@code a}, then a block up or down at each toward the height of {@code b} (a step up is jumped).
     */
    private static List<BlockPos> tunnel(BlockPos a, BlockPos b, boolean xFirst) {
        List<BlockPos> cells = new java.util.ArrayList<>();
        int x = a.getX(), y = a.getY(), z = a.getZ();
        for (int leg = 0; leg < 2; leg++) {
            boolean alongX = leg == 0 == xFirst;
            int to = alongX ? b.getX() : b.getZ();
            while ((alongX ? x : z) != to) {
                if (alongX) {
                    x += Integer.signum(to - x);
                } else {
                    z += Integer.signum(to - z);
                }
                if (!cells.isEmpty()) {
                    y += Integer.signum(b.getY() - y);
                }
                cells.add(new BlockPos(x, y, z));
            }
        }
        cells.remove(cells.size() - 1); // b itself
        return cells;
    }

    /**
     * The blocks to open for {@code tunnel}: each cell two high, three where the cell before or after it is higher
     * (room for the jump up, and for the head stepping down: the owner, 2026-11-29, «сразу начинался спуск вниз и
     * игрок в один блок бы не пролез»).
     */
    private static java.util.Set<BlockPos> carve(List<BlockPos> tunnel, BlockPos b) {
        java.util.Set<BlockPos> carve = new java.util.LinkedHashSet<>();
        for (int k = 0; k < tunnel.size(); k++) {
            BlockPos cell = tunnel.get(k), next = k + 1 < tunnel.size() ? tunnel.get(k + 1) : b;
            int before = k > 0 ? tunnel.get(k - 1).getY() : cell.getY(); // the first cell is level with a
            int high = next.getY() > cell.getY() || before > cell.getY() ? 3 : 2;
            for (int up = 0; up < high; up++) {
                carve.add(cell.above(up));
            }
        }
        return carve;
    }

    /**
     * Whether the blocks {@code carve} of {@code tunnel} are rock with rock round them (a floor under each cell, a roof
     * over each column, walls but where the short way meets itself or its two ends), none of it kept open by the level:
     * a clean short way.
     */
    private static boolean clean(Ways ways, List<BlockPos> tunnel, java.util.Set<BlockPos> carve, BlockPos a, BlockPos b) {
        if (tunnel.isEmpty() || tunnel.get(0).getY() != a.getY()) {
            return false;
        }
        java.util.Set<BlockPos> own = new java.util.HashSet<>(carve);
        for (int up = -1; up <= 3; up++) {
            own.add(a.above(up));
            own.add(b.above(up));
        }
        for (BlockPos cell : tunnel) {
            if (!HollowParts.solid(ways.level, cell.below())) {
                return false;
            }
        }
        for (BlockPos at : carve) {
            if (!HollowParts.solid(ways.level, at) || ways.level.getBlockState(at).hasBlockEntity()
                    || ways.open.contains(at.asLong())
                    || !own.contains(at.above()) && !HollowParts.solid(ways.level, at.above())) {
                return false;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos next = at.relative(side);
                if (!own.contains(next) && !HollowParts.solid(ways.level, next)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    void end(ServerLevel level) {
        super.end(level);
        if (membrane >= 0) {
            Membranes.remove(membrane);
        }
    }

    @Override
    String describe() {
        return super.describe() + (membrane >= 0 && Membranes.torn(membrane) ? " (cut open)" : " (whole)");
    }
}
