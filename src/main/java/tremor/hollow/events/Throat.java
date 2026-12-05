package tremor.hollow.events;

import java.util.List;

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
 * of the way ({@link Ear}), its web cord running {@value #BACK} steps on along the wall to the rim of a throat, a ring
 * of flesh round the tunnel, open. It is passed by sneaking (the owner, 2026-11-28: «лучше именно что сделать, чтобы
 * игрок на шифте эту дверь проходил»; the root's boil that opened it is gone): a step not sneaked, heard by the ear (the
 * signal runs along its cord) or at the throat itself ({@link ThroatRules#HEAR} of it), shuts it from all sides; it
 * opens again after a quiet while ({@link ThroatRules#QUIET_TICKS}). With the ear broken it hears nothing. It never
 * shuts on one standing in it or already past it. Server thread.
 */
final class Throat extends Placed {
    /** The ear lies this many steps of the way before the throat. */
    static final int BACK = 6;

    private Ear ear;
    private HollowPart throat;
    private BlockPos cell;
    private Direction heading;
    private boolean pending, closed;
    private int shut, opened;
    /** The last noise heard, or its shutting, whichever came later (game time): it opens again a quiet while after. */
    private long quietSince = Long.MIN_VALUE;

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
                long seed = ways.seed ^ cell.asLong() * 17;
                long[] toRim = rim == HollowParts.NONE ? null : wandering(ways, floor, rim, 10, 2 * BACK + 12,
                        ways.seed ^ cell.asLong() * 19);
                if (toRim == null || toRim.length > 2 * BACK + 12) {
                    ways.miss(rim == HollowParts.NONE ? "no rim" : "no cord");
                    continue;
                }
                Throat event = new Throat();
                event.throat = event.plug(level, cells, heading, seed);
                CompoundTag squeeze = event.throat.geom().copy();
                squeeze.putBoolean("throat", true); // drawn as flesh squeezing in from all four sides, not as a plug
                event.throat.set(HollowPart.PLUG, FLESH, squeeze, event.throat.position());
                event.throat.opened();
                event.ear = Ear.set(level, at);
                CompoundTag heard = cord(toRim, 8, 8, SurfacePath.middle(rim), seed + 1, null);
                heard.putInt("target", event.throat.getId());
                event.ear.cord = event.add(level, HollowPart.EAR, WEB, heard, Vec3.atBottomCenterOf(at));
                event.ear.cord.cordFamily(WEB);
                event.hold(toRim);
                keepOpen(ways, cells);
                event.cell = cell;
                event.heading = heading;
                event.path = path;
                event.senseStep = i - BACK;
                event.answerStep = i;
                event.points.put("past", Vec3.atBottomCenterOf(path.get(Math.min(path.size() - 1, i + 3))).add(0, 1.4, 0));
                event.sense = Vec3.atCenterOf(at);
                event.where = "the ear at " + text(at) + ", the throat " + BACK + " steps on at " + text(cell) + " across "
                        + heading.getName() + " (" + cells.length / 3 + " cells), a cord over " + toRim.length + " faces";
                ways.take(w, i - BACK - 1, i + 1);
                return event;
            }
        }
        return null;
    }

    @Override
    Ear ear() {
        return ear;
    }

    @Override
    void noise(ServerLevel level, Vec3 at, double loudness, long now) {
        if (!ear.hears(level)) {
            // It hears through its ear: broken, or deaf with no feeler left, the throat stays open, a step at it too (the
            // owner, 2026-12-04, of a deaf ear's door: «та думаю может не закрываться больше, ведь не слышит»).
            return;
        }
        boolean atThroat = ThroatRules.hears(loudness, at.distanceTo(Vec3.atCenterOf(cell)));
        if (atThroat || ThroatRules.hears(loudness, at.distanceTo(Vec3.atCenterOf(ear.block)))) {
            quietSince = now;
        }
        ear.hear(level, at, loudness, now); // its click and rings, its signal along the cord (not while it is deaf)
        pending |= atThroat; // felt at the throat itself: it shuts at once
    }

    @Override
    void tick(ServerLevel level, ServerPlayer player, long now) {
        pending |= ear.tick(level, now); // its signal reached the throat
        if (pending) {
            Vec3 off = player.position().subtract(Vec3.atCenterOf(cell));
            if (closed || off.x * heading.getStepX() + off.z * heading.getStepZ() > -0.4) {
                pending = false; // shut already; or in it or past it: never shut on the player or behind them
            } else if (!player.getBoundingBox().intersects(throat.getBoundingBox().inflate(0.2))) {
                pending = false;
                closed = true;
                quietSince = Math.max(quietSince, now);
                throat.shut();
                shut++;
                tremor.Tremor.LOGGER.info("Hollow events: the throat at {} shuts", text(cell));
            }
        }
        if (ThroatRules.opens(closed, quietSince, now)) {
            closed = false;
            throat.open();
            opened++;
            tremor.Tremor.LOGGER.info("Hollow events: the throat at {} opens again after {} quiet ticks", text(cell),
                    ThroatRules.QUIET_TICKS);
        }
    }

    @Override
    void end(ServerLevel level) {
        super.end(level);
        ear.end(level);
    }

    @Override
    String describe() {
        return super.describe() + String.format(" (the ear %s, shut %d times, opened again %d, %s now)",
                ear.cord.gone() ? "dead" : ear.hears((ServerLevel) ear.cord.level()) ? "alive" : "deaf", shut, opened, closed ? "shut" : "open");
    }
}
