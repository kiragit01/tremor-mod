package tremor.hollow.events;

import java.util.List;
import java.util.Random;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.SurfacePath;

/**
 * Event 3, the ear and the throat (the draft, 2026-11-27, in place of the sleepers in the walls): an ear on the floor
 * of the way ({@link Ear}), its web cord running {@value #BACK} steps on along the wall to a boil at the root of a
 * throat, a ring of flesh round the tunnel, open. Heard, the signal runs to the root and the throat shuts the tunnel
 * from all sides; three blows at the root burst it and the throat opens again, for good. Sneaked past, or with the
 * ear broken first, it never shuts; struck first, the root lets the throat be. It never shuts on one standing in it
 * or already past it. Server thread.
 */
final class Throat extends Placed {
    /** The ear lies this many steps of the way before the throat. */
    static final int BACK = 6;
    /** A stroke of the hand reaches a part this far from the eye (blocks): a survival player's reach for entities. */
    static final double REACH = 3;

    private Ear ear;
    private HollowPart throat, root;
    private BlockPos cell;
    private Direction heading;
    private boolean pending;
    private int shut;

    private Throat() {
        super(EventKind.THROAT);
    }

    static Throat lay(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        for (int i : ways.candidates(w, BACK + 1, 2, 3)) {
            Direction heading = Ways.straight(path, i);
            BlockPos cell = path.get(i);
            int[] cells = heading == null || Ways.straight(path, i - 1) != heading ? null
                    : HollowParts.section(level, cell, heading);
            BlockPos at = cells == null ? null : Ear.spot(ways, path, i - BACK, heading);
            if (at == null) {
                ways.miss(cells == null ? "bent or no tunnel" : "no floor for the ear in sight");
                continue;
            }
            long floor = Ways.face(at.below(), Direction.UP);
            for (Direction aside : Ways.across(heading)) {
                long rim = HollowParts.wall(level, cell.above(), aside);
                long base = HollowParts.wall(level, path.get(i - 1).above(), aside);
                long[] toRim = rim == HollowParts.NONE || base == HollowParts.NONE ? null
                        : SurfacePath.find(ways.rock, base, rim, 3);
                long[] toBase = toRim == null ? null : wandering(ways, floor, base, 10, 2 * BACK + 10,
                        ways.seed ^ cell.asLong() * 19);
                if (toBase == null || toBase.length > 2 * BACK + 10) {
                    ways.miss(rim == HollowParts.NONE || base == HollowParts.NONE ? "no rim" : toRim == null
                            ? "no root by the rim" : "no cord");
                    continue;
                }
                // The root is struck from the step before its own, as in most hollows (in one, a wall two cells off
                // the way held it out of reach there: the films, 2026-11-28).
                if (!ways.seen(path.get(i - 2), Ways.off(base, tremor.hollow.parts.PartRules.BUD_OUT / 2), REACH)) {
                    ways.miss("the root out of reach");
                    continue;
                }
                Throat event = new Throat();
                long seed = ways.seed ^ cell.asLong() * 17;
                event.throat = event.plug(level, cells, heading, seed);
                CompoundTag squeeze = event.throat.geom().copy();
                squeeze.putBoolean("throat", true); // drawn as flesh squeezing in from all four sides, not as a plug
                event.throat.set(HollowPart.PLUG, FLESH, squeeze, event.throat.position());
                event.throat.opened();
                Random random = new Random(seed);
                double[] point = new double[3];
                CompoundTag geom = cord(toRim, 6.5 + 3 * random.nextDouble(), 6.5 + 3 * random.nextDouble(),
                        SurfacePath.middle(rim), seed, point);
                geom.putInt("target", event.throat.getId());
                event.root = event.add(level, HollowPart.BUD, WEB, geom, new Vec3(point[0], point[1], point[2]));
                event.root.cordFamily(WEB);
                event.ear = Ear.set(level, at);
                CompoundTag heard = cord(toBase, 8, 8, SurfacePath.point(base, geom.getDouble("cu"),
                        geom.getDouble("cv")), seed + 1, null);
                heard.putInt("target", event.root.getId());
                event.ear.cord = event.add(level, HollowPart.EAR, WEB, heard, Vec3.atBottomCenterOf(at));
                event.ear.cord.cordFamily(WEB);
                event.hold(toRim);
                event.hold(toBase);
                keepOpen(ways, cells);
                event.cell = cell;
                event.heading = heading;
                event.path = path;
                event.senseStep = i - BACK;
                event.answerStep = i;
                event.points.put("past", Vec3.atBottomCenterOf(path.get(Math.min(path.size() - 1, i + 3))).add(0, 1.4, 0));
                event.sense = Vec3.atCenterOf(at);
                event.points.put("root", event.root.getBoundingBox().getCenter());
                event.steps.put("root", i - 1);
                event.where = "the ear at " + text(at) + ", the throat " + BACK + " steps on at " + text(cell) + " across "
                        + heading.getName() + " (" + cells.length / 3 + " cells), its root at " + text(event.root.blockPosition())
                        + ", a cord over " + toBase.length + " faces";
                ways.take(w, i - BACK - 1, i + 1);
                return event;
            }
        }
        return null;
    }

    @Override
    void noise(ServerLevel level, Vec3 at, double loudness, long now) {
        ear.hear(level, at, loudness, now);
    }

    @Override
    void tick(ServerLevel level, ServerPlayer player, long now) {
        if (ear.tick(level, now) && !root.gone()) {
            pending = true;
        }
        if (!pending) {
            return;
        }
        if (throat.openTicks(now) < 0) {
            pending = false; // shut already
            return;
        }
        Vec3 off = player.position().subtract(Vec3.atCenterOf(cell));
        if (off.x * heading.getStepX() + off.z * heading.getStepZ() > -0.4) {
            pending = false; // in it or past it: never shut on the player or behind them
        } else if (!player.getBoundingBox().intersects(throat.getBoundingBox().inflate(0.2))) {
            pending = false;
            throat.shut();
            shut++;
            tremor.Tremor.LOGGER.info("Hollow events: the throat at {} shuts", text(cell));
        }
    }

    @Override
    void end(ServerLevel level) {
        super.end(level);
        ear.end(level);
    }

    @Override
    String describe() {
        return super.describe() + String.format(" (the ear %s, shut %d times, the root %s)", ear.cord.gone() ? "dead"
                : "alive", shut, root.gone() ? "burst" : "whole");
    }
}
