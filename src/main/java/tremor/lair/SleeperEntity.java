package tremor.lair;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/**
 * A tremor asleep under a lair's floor ({@link WorldLairs}): what shows of it is a knot of the creature's web, a low
 * swelling of the web's flesh breathing on the floor over it, on a wall beside it or on the roof above
 * ({@link tremor.core.lair.Knot}), the web's strands running into it from several sides (drawn by the client,
 * {@code tremor.client.lair.LairKnots}). It hears from where it sleeps. It stirs when it hears someone or lets a small
 * one out (the knot swells; the small one comes out of it); when the node is taken it clenches and sinks back into the
 * ground ({@link #MASS} to nothing). No body to touch or strike; not saved (the lair puts its sleepers back).
 */
public final class SleeperEntity extends Crawler {
    /** How many tremors it is; 0 once it sinks away. */
    static final EntityDataAccessor<Integer> MASS = SynchedEntityData.defineId(SleeperEntity.class,
            EntityDataSerializers.INT);
    /** The game time it last stirred (low bits). */
    static final EntityDataAccessor<Integer> STIR = SynchedEntityData.defineId(SleeperEntity.class,
            EntityDataSerializers.INT);
    /** Client: the mass it is drawn at, easing toward what it is told. */
    public double shownMass;

    // ---- the lair's, on the server ----
    /** Its lair, and its place in the lair's list of sleepers (its knot: {@code WorldLairs.Live#knots}). */
    int lair, index = -1;
    double homeX, homeY, homeZ;
    long stirredAt = -10_000, sunkAt = -1;

    public SleeperEntity(EntityType<? extends SleeperEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(MASS, 1);
        builder.define(STIR, -10_000);
    }

    public int mass() {
        return entityData.get(MASS);
    }

    void setMass(int mass) {
        entityData.set(MASS, mass);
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
