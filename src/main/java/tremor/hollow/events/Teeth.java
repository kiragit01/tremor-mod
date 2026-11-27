package tremor.hollow.events;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import tremor.entity.StalactiteCrawlers;
import tremor.hollow.parts.HollowParts;

/**
 * Event 5, the vault's teeth (the draft, 2026-11-27): where the way crosses a hall, a stalactite crawler (two in a
 * nightmare) hangs on its roof over the way, as in the caves of the world: heard, it creeps over the noise and drops
 * its stalactites; a sneaking step it never hears, and light drives it into the rock. Its stalactites knock no pit
 * into the hollow's floor. Server thread.
 */
final class Teeth extends Placed {
    /** A hall: the roof this many blocks or more over the way's floor (the crawler drops from four up). */
    static final int HALL = 4, MOST = 14;

    private final List<Integer> crawlers = new ArrayList<>();

    private Teeth() {
        super(EventKind.TEETH);
    }

    static Teeth lay(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        for (int i : ways.candidates(w, 2, 3, 5)) {
            BlockPos cell = path.get(i);
            int high = 0;
            while (high < MOST && HollowParts.passable(level, cell.above(high))) {
                high++;
            }
            if (high >= MOST) {
                ways.miss("no roof in reach");
                continue;
            }
            if (high < HALL) {
                // The ways are tunnels (no hall on any of 46 places of six hollows: run 20261127-171452): the roof is
                // raised over the way into a ragged vault where the rock over it is whole.
                if (!vault(ways, cell, high)) {
                    ways.miss("no rock over the way for a vault");
                    continue;
                }
                high = 0;
                while (high < MOST && HollowParts.passable(level, cell.above(high))) {
                    high++;
                }
            }
            Teeth event = new Teeth();
            for (int k = 0; k < (ways.nightmare ? 2 : 1); k++) {
                BlockPos at = path.get(Math.min(path.size() - 1, i + 3 * k));
                Integer id = StalactiteCrawlers.spawn(level, at.above(2), "a hollow's event, the vault's teeth");
                if (id != null) {
                    event.crawlers.add(id);
                }
            }
            if (event.crawlers.isEmpty()) {
                ways.miss("no ceiling a crawler takes");
                continue;
            }
            Vec3 roof = StalactiteCrawlers.at(level, event.crawlers.get(0));
            event.path = path;
            event.senseStep = event.answerStep = i;
            event.sense = event.answer = roof != null ? roof : Vec3.atCenterOf(cell.above(high - 1));
            event.where = event.crawlers.size() + " crawler(s) on the roof " + high + " blocks over " + text(cell);
            ways.take(w, i - 2, i + 3);
            return event;
        }
        return null;
    }

    /**
     * Raises the roof over the way at {@code cell} ({@code high} open over its floor now) into a vault some
     * {@value #HALL} high and five across, ragged: each column of it as high as its distance from the middle and a
     * noise give, never lower than the way's head room by the walls. Only where all the rock over the way round it is
     * whole (nothing above is opened into); whether it was raised.
     */
    private static boolean vault(Ways ways, BlockPos cell, int high) {
        ServerLevel level = ways.level;
        // Whole rock over the way's middle up past the vault's top (a vault of five by five all of rock was found over
        // a way in two of 140 places: runs 20261127-171937 and -172638); round it only rock is opened, and none under
        // anything but rock, so the vault never breaks into what lies above.
        for (int up = high; up <= HALL + 2; up++) {
            BlockPos at = cell.above(up);
            if (!level.isLoaded(at) || ways.open.contains(at.asLong()) || !HollowParts.solid(level, at)) {
                return false;
            }
        }
        java.util.Random random = new java.util.Random(ways.seed ^ cell.asLong() * 11);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int top = (int) Math.round(HALL + 1.5 - 1.1 * Math.hypot(dx, dz) + random.nextDouble() - 0.5);
                for (int up = high; up < top; up++) {
                    BlockPos at = cell.offset(dx, up, dz);
                    if (!HollowParts.solid(level, at) || !HollowParts.solid(level, at.above())
                            || ways.open.contains(at.asLong()) || level.getBlockState(at).hasBlockEntity()) {
                        break; // the column stops where the rock does
                    }
                    level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                    ways.open.add(at.asLong());
                }
            }
        }
        return true;
    }

    @Override
    void end(ServerLevel level) {
        super.end(level);
        crawlers.forEach(id -> StalactiteCrawlers.sink(level, id));
    }

    @Override
    String describe() {
        return super.describe() + " (" + crawlers.size() + " crawler(s): " + crawlers + ")";
    }
}
