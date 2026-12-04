package tremor.hollow.events;

import java.util.List;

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

/**
 * Event 9, the trap (the owner's idea, 2026-11-28: «можно кстати вообще капкан добавить такого плана. типа случайно
 * наступил и здоровье сильно потратил, и чтоб активировать надо чет кинуть»): a mouth lying flush in the floor of the
 * way, open, easy to step on. Stepped on, it draws back a beat and closes ({@link BiteRules#trapShut}), bites as its
 * jaws meet ({@link BiteRules#TRAP_BITE}, whoever stepped on it), lies shut
 * {@link BiteRules#TRAP_REST_TICKS} ticks (one may cross it meanwhile) and opens again. A thing thrown onto it
 * lies there through the same beat, then springs it on the thing, which goes whole into the creature's belly (the owner's rule for what is put into the
 * creature, 2026-11-14), and it stays shut for good. It only hurts: nothing pushes or pulls the player. Its part is a
 * plate's ({@link HollowPart#PLATE}) told {@code trap}, with no cord.
 * <p>
 * Event 2 is the same trap tied to a closing wall ({@link #tied}; in place of the plate, the owner's verdict on its
 * films, 2026-11-28: «может вообще сделать вместо плиты капкан. типа будет капкан привязанный к закрывающейся стене
 * и просто капканы»): a plug of flesh shuts a tunnel of the way, the trap lies {@value #BACK} steps before it and a
 * cord runs from it to the plug. Sprung either way (a thing thrown onto it, or stepped on and bitten), it opens the
 * plug for good. Server thread.
 */
final class Trap extends Placed {
    /** A tied trap lies this many steps of the way before its plug. */
    static final int BACK = 4;
    private HollowPart mouth, plug;
    private BlockPos at;
    private boolean sprung;
    /** Sprung on a thing: it goes down this long after the snap, and the mouth begins to dry this long after (ticks, as drawn). */
    private static final int SWALLOWS = 16, DRIES = 60;
    private long sprungAt, thrownAt, bitAt = Long.MIN_VALUE;
    /** A thing thrown onto it, lying there through the build-up until the jaws meet on it. */
    private ItemEntity thrown;
    private int bites;

    private Trap(EventKind kind) {
        super(kind);
    }

    /** Event 2: a trap {@value #BACK} steps before a plug across the way, a cord from it to the plug. */
    static Trap tied(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        for (int i : ways.candidates(w, BACK + 1, 2, 2)) {
            Direction heading = Ways.straight(path, i);
            BlockPos cell = path.get(i), on = path.get(i - BACK);
            int[] cells = heading == null ? null : HollowParts.section(level, cell, heading);
            if (cells == null || !HollowParts.solid(level, on.below()) || !HollowParts.standable(level, on)
                    || level.getBlockState(on.below()).hasBlockEntity()) {
                ways.miss(heading == null ? "bent" : cells == null ? "no tunnel" : "no floor for the trap");
                continue;
            }
            // One by the trap sees its plug open, all of it (in both hollows of the films the plate's lay round a
            // corner: 2026-11-28; with its middle alone in sight, most of it was round the corner in one run).
            if (!inSight(ways, on, cells)) {
                ways.miss("the plug out of sight of the trap");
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
                Trap event = new Trap(EventKind.PLATE);
                long seed = ways.seed ^ on.asLong() * 31;
                event.plug = event.plug(level, cells, heading, seed); // the plug as event 1 lays it
                CompoundTag geom = cord(faces, 8, 8, tremor.hollow.parts.SurfacePath.middle(rim), seed, null);
                geom.putInt("target", event.plug.getId());
                geom.putBoolean("trap", true);
                event.mouth = event.add(level, HollowPart.PLATE, WEB, geom,
                        new Vec3(on.getX() + 0.5, on.getY() + 0.02, on.getZ() + 0.5));
                event.mouth.cordFamily(WEB);
                event.hold(faces);
                keepOpen(ways, cells);
                event.at = on;
                event.path = path;
                event.senseStep = i - BACK;
                event.answerStep = i;
                event.points.put("past", Vec3.atBottomCenterOf(path.get(Math.min(path.size() - 1, i + 3))).add(0, 1.4, 0));
                event.sense = new Vec3(on.getX() + 0.5, on.getY(), on.getZ() + 0.5);
                event.where = "the tied trap at " + text(on) + ", its plug " + BACK + " steps on at " + text(cell)
                        + " across " + heading.getName() + ", a cord over " + faces.length + " faces";
                ways.take(w, i - BACK - 1, i + 1);
                return event;
            }
        }
        return null;
    }

    /** Whether every cell of a plug over {@code cells} is in sight from the trap at {@code on}. */
    private static boolean inSight(Ways ways, BlockPos on, int[] cells) {
        for (int c = 0; c + 2 < cells.length; c += 3) {
            if (!ways.seen(on, new Vec3(cells[c] + 0.5, cells[c + 1] + 0.5, cells[c + 2] + 0.5), BACK + 3)) {
                return false;
            }
        }
        return true;
    }

    static Trap lay(Ways ways, int w) {
        List<BlockPos> path = ways.path(w);
        ServerLevel level = ways.level;
        for (int i : ways.candidates(w, 1, 1, 9)) {
            Direction heading = Ways.straight(path, i);
            BlockPos on = path.get(i);
            if (heading == null || !HollowParts.solid(level, on.below()) || !HollowParts.standable(level, on)
                    || level.getBlockState(on.below()).hasBlockEntity()) {
                ways.miss(heading == null ? "bent" : "no floor for the trap");
                continue;
            }
            Trap event = new Trap(EventKind.TRAP);
            CompoundTag geom = new CompoundTag();
            geom.putLong("face", Ways.face(on.below(), Direction.UP));
            geom.putLong("seed", ways.seed ^ on.asLong() * 37);
            geom.putBoolean("trap", true);
            event.mouth = event.add(level, HollowPart.PLATE, WEB, geom, new Vec3(on.getX() + 0.5, on.getY() + 0.02, on.getZ() + 0.5));
            event.held.add(on.below().asLong());
            event.at = on;
            event.path = path;
            event.senseStep = event.answerStep = i;
            event.sense = event.answer = new Vec3(on.getX() + 0.5, on.getY(), on.getZ() + 0.5);
            event.where = "the trap at " + text(on) + " in the floor of the way heading " + heading.getName();
            ways.take(w, i - 1, i + 1);
            return event;
        }
        return null;
    }

    @Override
    void tick(ServerLevel level, ServerPlayer player, long now) {
        if (mouth == null || mouth.isRemoved()) {
            return;
        }
        if (sprung) {
            if (now - sprungAt == SWALLOWS) {
                level.playSound(null, at, tremor.sound.TremorSounds.TRAP_ABSORB.get(), SoundSource.HOSTILE, 0.8f, 0.5f);
            } else if (now - sprungAt == DRIES) {
                level.playSound(null, at, SoundEvents.CHORUS_FLOWER_DEATH, SoundSource.HOSTILE, 1.0f, 0.8f);
            }
            return;
        }
        if (thrown != null) {
            // The thing landed: the trap takes a beat, then its jaws meet on it.
            if (now - thrownAt >= BiteRules.TRAP_MEET_TICKS) {
                ItemStack stack = thrown.isAlive() ? thrown.getItem().copy() : ItemStack.EMPTY;
                thrown.discard();
                thrown = null;
                if (stack.isEmpty()) {
                    mouth.lay(ItemStack.EMPTY);
                    mouth.mark(false); // taken away meanwhile: it opens again
                    return;
                }
                spring(level, player, stack, now);
            }
            return;
        }
        if (bitAt != Long.MIN_VALUE && now - bitAt == BiteRules.TRAP_MEET_TICKS) {
            bite(level, player, at, BiteRules.TRAP_BITE); // the jaws meet: the one who stepped on it is bitten
            open();
            tremor.Tremor.LOGGER.info("Hollow events: the trap at {} bit the one who stepped on it", text(at));
        }
        // A thing thrown onto it: it shuts on the thing for good, the thing whole into the belly (not while its jaws
        // are on their way to a bite).
        boolean closing = bitAt != Long.MIN_VALUE && now - bitAt < BiteRules.TRAP_MEET_TICKS;
        AABB on = new AABB(at).inflate(0.2, 0, 0.2).setMaxY(at.getY() + 0.6);
        for (ItemEntity item : closing ? List.<ItemEntity>of() : level.getEntitiesOfClass(ItemEntity.class, on, ItemEntity::isAlive)) {
            if (BiteRules.resting(bitAt, now)) {
                ItemStack stack = item.getItem().copy(); // already shut after a bite: it takes the thing as it lies
                item.discard();
                spring(level, player, stack, now);
                return;
            }
            thrown = item;
            thrownAt = now;
            item.setPickUpDelay(BiteRules.TRAP_MEET_TICKS + 10);
            item.setDeltaMovement(Vec3.ZERO);
            mouth.lay(item.getItem());
            mouth.mark(true); // its build-up begins
            return;
        }
        if (bitAt != Long.MIN_VALUE && now - bitAt == BiteRules.TRAP_OPENS_TICKS) {
            level.playSound(null, at, SoundEvents.HONEY_BLOCK_STEP, SoundSource.HOSTILE, 1.0f, 0.6f); // its lips part
        }
        if (bitAt != Long.MIN_VALUE && !BiteRules.resting(bitAt, now) && mouth.since()) {
            mouth.mark(false); // rested: open again
        }
        boolean stood = !player.isCreative() && !player.isSpectator() && player.onGround()
                && player.getBoundingBox().intersects(new AABB(at).deflate(0.15, 0, 0.15).setMaxY(at.getY() + 0.2));
        if (BiteRules.trapBites(sprung, bitAt, now, stood)) {
            bitAt = now;
            bites++;
            mouth.mark(true); // its build-up begins; the bite lands when the jaws meet
        }
    }

    /** Shut on {@code stack} for good, the thing whole into the belly. */
    private void spring(ServerLevel level, ServerPlayer player, ItemStack stack, long now) {
        Belly.keep(level, stack, player.getUUID());
        mouth.swallow(stack);
        mouth.mark(false);
        sprung = true;
        sprungAt = now;
        open();
        level.playSound(null, at, SoundEvents.EVOKER_FANGS_ATTACK, SoundSource.HOSTILE, 1.0f, 0.6f);
        tremor.Tremor.LOGGER.info("Hollow events: the trap at {} sprang on {}: into the belly", text(at), stack);
    }

    /** A tied trap sprung: its plug opens, for good. */
    private void open() {
        if (plug != null && !plug.isRemoved()) {
            plug.open();
        }
    }

    @Override
    String describe() {
        return super.describe() + (sprung ? " (sprung on a thing: safe" : " (open, bit " + bites + " times")
                + (plug == null ? ")" : plug.openTicks(plug.level().getGameTime()) < 0 ? ", its plug shut)" : ", its plug open)");
    }
}
