package tremor.hollow.events;

import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import tremor.entity.Belly;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.PartRules;
import tremor.hollow.parts.SurfacePath;

/**
 * Event 2, the plate (the draft, 2026-11-27): a plug of flesh shuts a tunnel of the way; {@value #BACK} steps before
 * it a plate lies on the floor, things of every kind half sunk in it, and a web cord runs from it to the plug. Pressed,
 * it holds the plug open: stood on, the plug opens and shuts again as soon as one steps off, too soon to get to it; a
 * thing laid on it (any thing: the things sunk in it say so) sinks into it over {@link PartRules#SWALLOW_TICKS} ticks,
 * holding it down meanwhile, and goes into the creature's belly (the owner's rule for what is put into the creature,
 * 2026-11-14). One who stands on it {@link BiteRules#PLATE_STAND_TICKS} ticks with nothing given is bitten
 * ({@link BiteRules#PLATE_BITE}) and then let through for good. For a player who carries nothing too (the owner, 2026-11-28: they get a thing there). Once the player has been past the
 * plug it stays open: nobody is shut in beyond it. Server thread.
 */
final class Plate extends Placed {
    /** The plate lies this many steps of the way before its plug. */
    static final int BACK = 4;

    private HollowPart plate, plug;
    private BlockPos at;
    private Direction heading;
    private BlockPos plugCell;
    private UUID owner;
    private boolean pressed, passed, bitten;
    private int stoodTicks;

    private Plate() {
        super(EventKind.PLATE);
    }

    static Plate lay(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        for (int i : ways.candidates(w, BACK + 1, 2, 2)) {
            Direction heading = Ways.straight(path, i);
            BlockPos cell = path.get(i), on = path.get(i - BACK);
            int[] cells = heading == null ? null : HollowParts.section(level, cell, heading);
            if (cells == null || !HollowParts.solid(level, on.below()) || !HollowParts.standable(level, on)) {
                ways.miss(heading == null ? "bent" : cells == null ? "no tunnel" : "no floor for the plate");
                continue;
            }
            // One standing on it sees its plug open, all of it (in both hollows of the films it lay round a corner:
            // 2026-11-28; with its middle alone in sight, most of it was round the corner in one run of the fix).
            if (!inSight(ways, on, cells)) {
                ways.miss("the plug out of sight of the plate");
                continue;
            }
            long floor = Ways.face(on.below(), Direction.UP);
            for (Direction aside : Ways.across(heading)) {
                long rim = HollowParts.wall(level, cell.above(), aside);
                long[] faces = rim == HollowParts.NONE ? null : wandering(ways, floor, rim, 10, 2 * BACK + 10,
                        ways.seed ^ on.asLong() * 29);
                if (faces == null || faces.length > 2 * BACK + 10) {
                    ways.miss(rim == HollowParts.NONE ? "no rim" : "no cord");
                    continue;
                }
                Plate event = new Plate();
                long seed = ways.seed ^ on.asLong() * 31;
                event.plug = event.plug(level, cells, heading, seed); // the plug as event 1 lays it
                CompoundTag geom = cord(faces, 8, 8, SurfacePath.middle(rim), seed, null);
                geom.putInt("target", event.plug.getId());
                event.plate = event.add(level, HollowPart.PLATE, WEB, geom,
                        new Vec3(on.getX() + 0.5, on.getY() + 0.02, on.getZ() + 0.5));
                event.plate.cordFamily(WEB);
                event.hold(faces);
                keepOpen(ways, cells);
                event.at = on;
                event.heading = heading;
                event.plugCell = cell;
                event.path = path;
                event.senseStep = i - BACK;
                event.answerStep = i;
                event.points.put("past", Vec3.atBottomCenterOf(path.get(Math.min(path.size() - 1, i + 3))).add(0, 1.4, 0));
                event.sense = new Vec3(on.getX() + 0.5, on.getY(), on.getZ() + 0.5);
                event.where = "the plate at " + text(on) + ", its plug " + BACK + " steps on at " + text(cell)
                        + " across " + heading.getName() + ", a cord over " + faces.length + " faces";
                ways.take(w, i - BACK - 1, i + 1);
                return event;
            }
        }
        return null;
    }

    /** Whether every cell of a plug over {@code cells} is in sight from the plate at {@code on}. */
    private static boolean inSight(Ways ways, BlockPos on, int[] cells) {
        for (int c = 0; c + 2 < cells.length; c += 3) {
            if (!ways.seen(on, new Vec3(cells[c] + 0.5, cells[c + 1] + 0.5, cells[c + 2] + 0.5), BACK + 3)) {
                return false;
            }
        }
        return true;
    }

    @Override
    void tick(ServerLevel level, ServerPlayer player, long now) {
        if (plate == null || plate.isRemoved()) {
            return;
        }
        owner = player.getUUID();
        // Things laid on it sink into it: each goes into the belly at once, the plate shows it sinking.
        AABB on = new AABB(at).inflate(0.45, 0, 0.45).setMaxY(at.getY() + 0.6);
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, on, ItemEntity::isAlive)) {
            ItemStack stack = item.getItem().copy();
            item.discard();
            Belly.keep(level, stack, owner);
            plate.swallow(stack);
            level.playSound(null, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, SoundEvents.HONEY_BLOCK_SLIDE,
                    SoundSource.HOSTILE, 1.0f, 0.6f);
            tremor.Tremor.LOGGER.info("Hollow events: the plate at {} swallows {} into the belly", text(at), stack);
        }
        boolean stood = player.onGround() && player.getBoundingBox().intersects(new AABB(at).setMaxY(at.getY() + 0.2));
        boolean sinking = plate.gone() && plate.sinceGone(now) < PartRules.SWALLOW_TICKS;
        // Past the plug (on its far side), the way back is never shut.
        Vec3 off = player.position().subtract(Vec3.atCenterOf(plugCell));
        // (Near it only: where the way bends back, the far side of its plane is also where the player came in, and the
        // plug stood open from the start: run 20261128-035014.)
        passed |= off.x * heading.getStepX() + off.z * heading.getStepZ() > 0.6 && off.lengthSqr() < 16;
        // One who stands on it with nothing to give is bitten, and then let through (the owner, 2026-11-28).
        stoodTicks = BiteRules.stood(stoodTicks, stood);
        if (BiteRules.plateBites(stoodTicks, bitten, sinking)) {
            bitten = true;
            bite(level, player, at, BiteRules.PLATE_BITE);
            plate.swallow(ItemStack.EMPTY); // it chews, as on a thing
            sinking = true;
            tremor.Tremor.LOGGER.info("Hollow events: the plate at {} bit the one who stood on it", text(at));
        }
        passed |= bitten;
        boolean now2 = stood || sinking || passed;
        if (now2 != pressed) {
            pressed = now2;
            plate.mark(stood || sinking);
            if (pressed) {
                plug.open();
            } else {
                plug.shut();
            }
        }
    }

    @Override
    String describe() {
        return super.describe() + (plate == null ? "" : String.format(" (%s, %d swallowed%s%s)", pressed ? "pressed" : "up",
                plate.hits() - (bitten ? 1 : 0), bitten ? ", it bit" : "", passed ? ", passed" : ""));
    }
}
