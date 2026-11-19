package tremor.lair;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A tremor asleep under a lair's floor ({@link WorldLairs}): nothing of it shows but a slow swelling of the floor, a
 * bump of the ground's own blocks breathing (drawn by the hill renderer, {@code tremor.client.lair.WorldLairClient}),
 * dust jumping off it now and then. It stirs when it hears someone or lets a small one out; sleepers flow into each
 * other ({@link #MASS}); the last of them rises at the raid's end as the big one ({@link #LOOK}). No body to touch or
 * strike; not saved (the lair puts its sleepers back).
 */
public final class SleeperEntity extends Entity {
    /** How many tremors it is; 0 while it flows into another. */
    static final EntityDataAccessor<Integer> MASS = SynchedEntityData.defineId(SleeperEntity.class,
            EntityDataSerializers.INT);
    /** The game time it last stirred (low bits). */
    static final EntityDataAccessor<Integer> STIR = SynchedEntityData.defineId(SleeperEntity.class,
            EntityDataSerializers.INT);
    /** 0 asleep, 1 risen (the big one), 2 sinking away. */
    static final EntityDataAccessor<Integer> LOOK = SynchedEntityData.defineId(SleeperEntity.class,
            EntityDataSerializers.INT);
    public static final int ASLEEP = 0, RISEN = 1, SINKING = 2;

    /** Client: the mass, risen share and sunk share it is drawn at, each easing toward what it is told. */
    public double shownMass, shownRisen, shownSunk;

    // ---- the lair's, on the server ----
    int lair;
    double homeX, homeY, homeZ;
    SleeperEntity keeper;
    long givingSince = -1, stirredAt = -10_000, sunkAt = -1;

    public SleeperEntity(EntityType<? extends SleeperEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(MASS, 1);
        builder.define(STIR, -10_000);
        builder.define(LOOK, ASLEEP);
    }

    public int mass() {
        return entityData.get(MASS);
    }

    void setMass(int mass) {
        entityData.set(MASS, mass);
    }

    public int look() {
        return entityData.get(LOOK);
    }

    void setLook(int look) {
        entityData.set(LOOK, look);
    }

    /** It wakes a moment: it swells up, and dust jumps off it. */
    void stir(long now) {
        stirredAt = now;
        entityData.set(STIR, (int) now);
    }

    /** How far it is stirred at game time {@code now} (ticks, with the partial tick): up over 12 ticks, down over 40. */
    public double stirred(double now) {
        double since = now - entityData.get(STIR);
        if (since < 0 || since > 70) {
            return 0;
        }
        return since < 12 ? smooth(since / 12) : since < 30 ? 1 : 1 - smooth((since - 30) / 40);
    }

    public static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide) {
            return;
        }
        shownMass += (mass() - shownMass) * (shownMass < 0.01 && mass() > 0 ? 0.03 : 0.035);
        shownRisen += ((look() == RISEN || look() == SINKING ? 1 : 0) - shownRisen) * 0.04;
        shownSunk += ((look() == SINKING ? 1 : 0) - shownSunk) * 0.04;
        double stir = stirred(level().getGameTime());
        if (shownMass > 0.2 && random.nextFloat() < 0.025 + 0.25 * stir) {
            BlockPos below = BlockPos.containing(getX(), getY() - 0.5, getZ());
            BlockState ground = level().getBlockState(below);
            if (!ground.isAir()) {
                double spread = 1.2 * Math.sqrt(shownMass);
                level().addParticle(new BlockParticleOption(ParticleTypes.BLOCK, ground),
                        getX() + (random.nextDouble() - 0.5) * spread, getY() + 0.3 + 0.4 * stir,
                        getZ() + (random.nextDouble() - 0.5) * spread, 0, 0.12, 0);
            }
        }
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
