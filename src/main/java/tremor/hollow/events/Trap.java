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
 * way, open, easy to step on. Stepped on, it bites ({@link BiteRules#TRAP_BITE}), lies shut
 * {@link BiteRules#TRAP_REST_TICKS} ticks (one may cross it meanwhile) and opens again. A thing thrown onto it
 * springs it on the thing, which goes whole into the creature's belly (the owner's rule for what is put into the
 * creature, 2026-11-14), and it stays shut for good. It only hurts: nothing pushes or pulls the player. Its part is a
 * plate's ({@link HollowPart#PLATE}) told {@code trap}, with no cord. Server thread.
 */
final class Trap extends Placed {
    private HollowPart mouth;
    private BlockPos at;
    private boolean sprung;
    private long bitAt = Long.MIN_VALUE;
    private int bites;

    private Trap() {
        super(EventKind.TRAP);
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
            Trap event = new Trap();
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
        if (mouth == null || mouth.isRemoved() || sprung) {
            return;
        }
        // A thing thrown onto it: it shuts on the thing for good, the thing whole into the belly.
        AABB on = new AABB(at).inflate(0.2, 0, 0.2).setMaxY(at.getY() + 0.6);
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, on, ItemEntity::isAlive)) {
            ItemStack stack = item.getItem().copy();
            item.discard();
            Belly.keep(level, stack, player.getUUID());
            mouth.swallow(stack);
            sprung = true;
            level.playSound(null, at, SoundEvents.EVOKER_FANGS_ATTACK, SoundSource.HOSTILE, 1.0f, 0.6f);
            tremor.Tremor.LOGGER.info("Hollow events: the trap at {} sprang on {}: into the belly", text(at), stack);
            return;
        }
        if (bitAt != Long.MIN_VALUE && !BiteRules.resting(bitAt, now) && mouth.since()) {
            mouth.mark(false); // rested: open again
        }
        boolean stood = !player.isCreative() && !player.isSpectator() && player.onGround()
                && player.getBoundingBox().intersects(new AABB(at).deflate(0.15, 0, 0.15).setMaxY(at.getY() + 0.2));
        if (BiteRules.trapBites(sprung, bitAt, now, stood)) {
            bitAt = now;
            bites++;
            mouth.mark(true);
            bite(level, player, at, BiteRules.TRAP_BITE);
            tremor.Tremor.LOGGER.info("Hollow events: the trap at {} bit the one who stepped on it", text(at));
        }
    }

    @Override
    String describe() {
        return super.describe() + (sprung ? " (sprung on a thing: safe)" : " (open, bit " + bites + " times)");
    }
}
