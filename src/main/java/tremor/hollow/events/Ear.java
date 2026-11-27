package tremor.hollow.events;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SculkSensorPhase;
import net.minecraft.world.phys.Vec3;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.PartRules;

/**
 * The ear of events 3 and 4 (the draft, 2026-11-27: the senses): the game's own sculk sensor on the floor of the way,
 * read at a glance by anyone who has met one, a web cord ({@link HollowPart#EAR}) running from under it to what it
 * sets off. It does not listen as the game's sensors do (eight blocks round, before it can be seen in the hollow's
 * dark): set resting for good, it hears only the player's noise within {@value #HEAR} blocks, never a sneaking step;
 * hearing, its tendrils click and glow as the game's do and a signal runs along its cord. Breaking its block kills it:
 * its cord withers from it. Server thread.
 */
final class Ear {
    /** It hears the player's noise this near (blocks, from where a noise is made to its middle). */
    static final double HEAR = 4.5;
    /** Its tendrils click this long (ticks, the game's own), and it hears nothing more for this long after. */
    static final int ACTIVE = 30, DEAF = 60;

    final BlockPos block;
    HollowPart cord;
    private long activeUntil = Long.MIN_VALUE, deafUntil = Long.MIN_VALUE;
    /** When its signal reaches its cord's end (game time; {@link Long#MIN_VALUE}: none on its way). */
    private long due = Long.MIN_VALUE;

    private Ear(BlockPos block) {
        this.block = block;
    }

    /**
     * The cell for an ear by step {@code cell} of {@code path}, heading {@code heading}: one beside it across the way,
     * off the way's own steps, where a player can stand and the floor is rock (so it stands by the way); else the step
     * itself if there is room over it to step across the sensor's half block (on a step of a way two high the walk
     * through found the way shut by it: run 20261127-180915); null if neither will do.
     */
    static BlockPos spot(ServerLevel level, java.util.List<BlockPos> path, BlockPos cell, Direction heading) {
        for (Direction side : Ways.across(heading)) {
            BlockPos beside = cell.relative(side);
            if (!path.contains(beside) && HollowParts.standable(level, beside) && HollowParts.solid(level, beside.below())) {
                return beside;
            }
        }
        return HollowParts.standable(level, cell) && HollowParts.solid(level, cell.below())
                && HollowParts.passable(level, cell.above(2)) ? cell : null;
    }

    /** Sets the game's sensor at {@code block}, resting for good (nothing ticks it back to listening). */
    static Ear set(ServerLevel level, BlockPos block) {
        level.setBlock(block, Blocks.SCULK_SENSOR.defaultBlockState().setValue(SculkSensorBlock.PHASE,
                SculkSensorPhase.COOLDOWN), 2);
        return new Ear(block);
    }

    boolean alive(ServerLevel level) {
        return level.getBlockState(block).is(Blocks.SCULK_SENSOR) && !cord.gone();
    }

    /** A noise of the player at {@code at}, {@code loudness} into the ground: whether it heard it (its signal sets out). */
    boolean hear(ServerLevel level, Vec3 at, double loudness, long now) {
        if (loudness <= 0 || now < deafUntil || !alive(level) || at.distanceTo(Vec3.atCenterOf(block)) > HEAR) {
            return false;
        }
        BlockState state = level.getBlockState(block);
        level.setBlock(block, state.setValue(SculkSensorBlock.PHASE, SculkSensorPhase.ACTIVE), 2);
        level.playSound(null, block, SoundEvents.SCULK_CLICKING, SoundSource.HOSTILE, 1.0f,
                0.8f + 0.2f * level.random.nextFloat());
        activeUntil = now + ACTIVE;
        deafUntil = now + ACTIVE + DEAF;
        cord.mark(true);
        due = now + Math.round(PartRules.BURST_TICKS / 2 + cord.geom().getDouble("length") / PartRules.SIGNAL_SPEED * 20);
        tremor.Tremor.LOGGER.info("Hollow events: the ear at {} heard a noise {} blocks off", Placed.text(block),
                String.format(java.util.Locale.ROOT, "%.1f", at.distanceTo(Vec3.atCenterOf(block))));
        return true;
    }

    /** Each tick: its tendrils rest again, a dead one's cord withers; true once its signal reaches the cord's end. */
    boolean tick(ServerLevel level, long now) {
        if (activeUntil != Long.MIN_VALUE && now >= activeUntil) {
            activeUntil = Long.MIN_VALUE;
            BlockState state = level.getBlockState(block);
            if (state.is(Blocks.SCULK_SENSOR)) {
                level.setBlock(block, state.setValue(SculkSensorBlock.PHASE, SculkSensorPhase.COOLDOWN), 2);
                level.playSound(null, block, SoundEvents.SCULK_CLICKING_STOP, SoundSource.HOSTILE, 1.0f, 0.9f);
            }
        }
        if (!cord.gone() && !level.getBlockState(block).is(Blocks.SCULK_SENSOR)) {
            cord.end(); // killed: the slack runs along its cord from it, and nothing it says arrives any more
            due = Long.MIN_VALUE;
            tremor.Tremor.LOGGER.info("Hollow events: the ear at {} was broken", Placed.text(block));
        }
        if (due != Long.MIN_VALUE && now >= due) {
            due = Long.MIN_VALUE;
            return true;
        }
        return false;
    }

    /** It goes with its level (its block too, if it still stands). */
    void end(ServerLevel level) {
        if (level.getBlockState(block).is(Blocks.SCULK_SENSOR)) {
            level.setBlock(block, Blocks.AIR.defaultBlockState(), 2);
        }
    }
}
