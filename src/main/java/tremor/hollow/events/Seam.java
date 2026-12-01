package tremor.hollow.events;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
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

    private Seam() {
        super(EventKind.SEAM);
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
                    Seam event = new Seam();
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
