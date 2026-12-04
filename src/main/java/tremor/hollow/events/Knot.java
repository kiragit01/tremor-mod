package tremor.hollow.events;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.PartRules;
import tremor.hollow.parts.SurfacePath;
import tremor.core.lair.RaidRules;
import tremor.lair.MiniTremor;

/**
 * Event 4, the ear and the knot (the draft, 2026-11-27; the small one a tick, the owner the same day): an ear on the
 * floor of the way ({@link Ear}), its web cord running {@value #BACK} steps on to a knot on the roof or a wall of the
 * way. Heard, the signal runs to the knot, it bursts and lets its ticks out as a lair's sleeper lets out its first wave
 * (the owner, 2026-11-28: «можно и просто гнездо там спавнить»): the first drops out of it, the others come up out of
 * the floor under it, {@link RaidRules#RELEASE_GAP} ticks apart; each comes up and bites for {@value #LIFE_TICKS}
 * ticks and goes back under (seen as through the resonant helmet: the hollow is all of the shard). Sneaked past, or
 * with the ear broken first, the knot stays shut. Once. Server thread.
 */
final class Knot extends Placed {
    /** The ear lies this many steps of the way before the knot. */
    static final int BACK = 6;
    /** The tick bites for this long (ticks), and does not come up before this many after it drops. */
    static final int LIFE_TICKS = 200, LANDS = 14;

    private Ear ear;
    private HollowPart knot;
    private BlockPos under;
    private long dropAt = Long.MIN_VALUE, landAt = Long.MIN_VALUE;
    private boolean dropped;
    /** Its ticks let out so far, of {@link #TICKS}. */
    private final java.util.List<MiniTremor> ticks = new java.util.ArrayList<>();
    /** It lets out this many in all: a lair's first wave. */
    static final int TICKS = RaidRules.minis(1);

    private Knot() {
        super(EventKind.KNOT);
    }

    static Knot lay(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        for (int i : ways.candidates(w, BACK + 1, 1, 4)) {
            BlockPos cell = path.get(i);
            Direction heading = Ways.step(path.get(i - 1), cell);
            BlockPos at = heading == null ? null : Ear.spot(ways, path, i - BACK, heading);
            if (at == null) {
                ways.miss("no floor for the ear in sight");
                continue;
            }
            long floor = Ways.face(at.below(), Direction.UP);
            // On the roof over the way where it is low (seen overhead), else on a wall at the height of the eyes.
            long[] spots = {HollowParts.solid(level, cell.above(2)) ? Ways.face(cell.above(2), Direction.DOWN)
                    : HollowParts.NONE, HollowParts.wall(level, cell.above(), heading.getClockWise()),
                    HollowParts.wall(level, cell.above(), heading.getCounterClockWise())};
            for (long spot : spots) {
                long[] faces = spot == HollowParts.NONE ? null : wandering(ways, floor, spot, 10, 2 * BACK + 10,
                        ways.seed ^ cell.asLong() * 23);
                if (faces == null || faces.length > 2 * BACK + 10) {
                    ways.miss(spot == HollowParts.NONE ? "no roof or wall" : "no cord");
                    continue;
                }
                Knot event = new Knot();
                long seed = ways.seed ^ cell.asLong() * 13;
                double[] point = new double[3];
                CompoundTag geom = cord(new long[]{spot}, 8, 8, SurfacePath.point(spot, 8.5, 8), seed, point);
                geom.putBoolean("self", true);
                geom.putLong("under", cell.asLong()); // where its tick lands: the clients show it dropping there
                event.knot = event.add(level, HollowPart.BUD, WEB, geom, new Vec3(point[0], point[1], point[2]));
                event.knot.cordFamily(WEB);
                event.ear = Ear.set(level, at);
                CompoundTag heard = cord(faces, 8, 8, SurfacePath.point(spot, 8, 8), seed + 1, null);
                heard.putInt("target", event.knot.getId());
                event.ear.cord = event.add(level, HollowPart.EAR, WEB, heard, Vec3.atBottomCenterOf(at));
                event.ear.cord.cordFamily(WEB);
                event.hold(faces);
                event.under = cell;
                event.path = path;
                event.senseStep = i - BACK;
                event.answerStep = i;
                event.sense = Vec3.atCenterOf(at);
                event.answer = event.knot.getBoundingBox().getCenter();
                event.where = "the ear at " + text(at) + ", the knot " + BACK + " steps on " + (SurfacePath.side(spot) == 0
                        ? "on the roof" : "on a wall") + " over " + text(cell) + ", a cord over " + faces.length + " faces";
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
        if (!dropped) {
            ear.hear(level, at, loudness, now);
        }
    }

    @Override
    void tick(ServerLevel level, ServerPlayer player, long now) {
        if (ear.tick(level, now) && !knot.gone()) {
            knot.burst();
            dropAt = now + Math.round(PartRules.BURST_TICKS);
        }
        MiniTremor last = ticks.isEmpty() ? null : ticks.get(ticks.size() - 1);
        if (last != null && !last.isRemoved()) {
            points.put("tick", last.position().add(0, 0.5, 0)); // the films follow the last one out
        }
        if (now == landAt) { // the first, drawn dropping out of it, lands on the floor under it
            level.playSound(null, under, SoundEvents.MUD_BREAK, SoundSource.HOSTILE, 0.7f, 0.6f);
        }
        if (dropAt != Long.MIN_VALUE && now >= dropAt) {
            // The first drops out of it (the clients draw that), the next come up out of the floor under it.
            landAt = dropped ? landAt : now + LANDS;
            dropped = true;
            MiniTremor tick = MiniTremor.loose(level, under.getX() + 0.5, under.getY(), under.getZ() + 0.5, player,
                    LIFE_TICKS, LANDS);
            if (tick != null) {
                ticks.add(tick);
            }
            dropAt = tick != null && ticks.size() < TICKS ? now + RaidRules.RELEASE_GAP : Long.MIN_VALUE;
            tremor.Tremor.LOGGER.info("Hollow events: the knot over {} lets out tick {} of {}{}", text(under),
                    ticks.size(), TICKS, tick == null ? ", but none could be made" : "");
        }
    }

    @Override
    void end(ServerLevel level) {
        super.end(level);
        ear.end(level);
        for (MiniTremor tick : ticks) {
            if (!tick.isRemoved()) {
                tick.sinkAway(); // its level ended (the player died, left, went out): it goes back under with it
            }
        }
    }

    @Override
    String describe() {
        return super.describe() + String.format(" (the ear %s, the knot %s)", ear.cord.gone() ? "dead" : "alive",
                dropped ? "burst, " + ticks.size() + " of its " + TICKS + " ticks out" : "shut");
    }
}
