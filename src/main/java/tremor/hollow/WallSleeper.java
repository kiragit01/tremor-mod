package tremor.hollow;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import tremor.sound.TremorSounds;

/**
 * A sleeper in a wall of the hollow's ways (from the second mark, {@code tremor.hollow.level.LevelSleepers}): nothing
 * of it shows but a bulge of the wall's own blocks breathing slowly in and out (drawn by the hill renderer as a bump
 * with the wall's normal, {@code tremor.client.hollow.WallSleepers}), dust jumping off it, a low breath. It listens:
 * walking or anything loud near it wakes it, and it swells across the way ({@link SleeperSwell}), shutting it for some
 * 4 to 5 seconds (its box grows with the bulge, a solid a player bumps into, as a shulker's or a boat's), then sinks
 * back and sleeps again. Sneaking past does not wake it. It stands where it was put, facing out of its wall
 * ({@link #FACING}) over a way {@link #REACH} blocks wide; no body to strike; not saved (the level puts its sleepers).
 */
public final class WallSleeper extends Entity {
    /** Out of which wall it bulges: the horizontal direction into the way (2D data value). */
    static final EntityDataAccessor<Integer> FACING = SynchedEntityData.defineId(WallSleeper.class,
            EntityDataSerializers.INT);
    /** How wide the way is in front of it (blocks): what it fills when it swells. */
    static final EntityDataAccessor<Float> REACH = SynchedEntityData.defineId(WallSleeper.class,
            EntityDataSerializers.FLOAT);
    /** The game time it last woke. */
    static final EntityDataAccessor<Integer> WOKE = SynchedEntityData.defineId(WallSleeper.class,
            EntityDataSerializers.INT);
    /** One breath, in and out (ticks): slow. */
    public static final int BREATH_TICKS = 76;
    /** Its box reaches this much beyond the far wall when it is swollen, so that no gap is left. */
    private static final double OVERLAP = 0.3;
    /** Half its width along the wall, and its height from the floor (blocks). */
    private static final double HALF_WIDTH = 1.0, HEIGHT = 2.0;

    public WallSleeper(EntityType<? extends WallSleeper> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(FACING, Direction.NORTH.get2DDataValue());
        builder.define(REACH, 1f);
        builder.define(WOKE, -100_000);
    }

    /** Puts it at {@code floor} (the floor of the way in front of the wall, the middle of the wall's face). */
    public void place(double x, double floor, double z, Direction facing, float reach) {
        entityData.set(FACING, facing.get2DDataValue());
        entityData.set(REACH, reach);
        setPos(x, floor, z);
    }

    public Direction facing() {
        return Direction.from2DDataValue(entityData.get(FACING));
    }

    public float reach() {
        return entityData.get(REACH);
    }

    /** It wakes and swells, now. */
    public void wake(long now) {
        entityData.set(WOKE, (int) now);
    }

    /** Ticks since it last woke, at game time {@code now} (with the partial tick on the client). */
    public double sinceWoke(double now) {
        return now - entityData.get(WOKE);
    }

    /** Whether it may be woken at {@code now}: asleep, and rested since the last time. */
    public boolean wakeable(long now) {
        return SleeperSwell.wakeable(sinceWoke(now));
    }

    /** How far across the way it is swollen at {@code now}, 0..1. */
    public double swell(double now) {
        return SleeperSwell.share(sinceWoke(now));
    }

    /** The middle of the bulge on the wall's face. */
    public net.minecraft.world.phys.Vec3 middle() {
        return position().add(0, HEIGHT / 2, 0);
    }

    @Override
    protected AABB makeBoundingBox() {
        if (entityData == null) {
            return super.makeBoundingBox(); // still being made
        }
        Direction out = facing();
        double length = Math.max(0.05, (reach() + OVERLAP) * swell(level().getGameTime()));
        double x = getX(), y = getY(), z = getZ();
        double ax = out.getStepX(), az = out.getStepZ();
        double x0 = x + Math.min(0, ax * length) - (az != 0 ? HALF_WIDTH : 0);
        double x1 = x + Math.max(0, ax * length) + (az != 0 ? HALF_WIDTH : 0);
        double z0 = z + Math.min(0, az * length) - (ax != 0 ? HALF_WIDTH : 0);
        double z1 = z + Math.max(0, az * length) + (ax != 0 ? HALF_WIDTH : 0);
        return new AABB(x0, y, z0, x1, y + HEIGHT, z1);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (entityData != null) {
            setBoundingBox(makeBoundingBox());
        }
    }

    @Override
    public void tick() {
        super.tick();
        setBoundingBox(makeBoundingBox());
        if (level().isClientSide) {
            clientTick();
        }
    }

    /** Dust jumps off it now and then (more while it swells), and it breathes out, low, once a breath. */
    private void clientTick() {
        long now = level().getGameTime();
        double swell = swell(now);
        Direction out = facing();
        BlockPos wall = BlockPos.containing(getX() - out.getStepX() * 0.5, getY() + 1, getZ() - out.getStepZ() * 0.5);
        BlockState block = level().getBlockState(wall);
        if (!block.isAir() && random.nextFloat() < 0.05 + 0.3 * swell) {
            double along = (random.nextDouble() - 0.5) * 1.6;
            double out1 = 0.1 + 0.3 * random.nextDouble() + swell * reach();
            level().addParticle(new BlockParticleOption(ParticleTypes.BLOCK, block),
                    getX() + out.getStepX() * out1 + out.getStepZ() * along, getY() + 0.4 + 1.2 * random.nextDouble(),
                    getZ() + out.getStepZ() * out1 + out.getStepX() * along,
                    out.getStepX() * 0.06, 0.1, out.getStepZ() * 0.06);
        }
        if ((now + getId() * 13L) % BREATH_TICKS == 0 && swell < 0.05) {
            net.minecraft.world.phys.Vec3 at = middle();
            level().playLocalSound(at.x, at.y, at.z, TremorSounds.SIGH.get(), SoundSource.HOSTILE, 0.4f,
                    0.5f + 0.06f * random.nextFloat(), false);
        }
    }

    @Override
    public boolean canBeCollidedWith() {
        return swell(level().getGameTime()) > 0.02;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }
}
