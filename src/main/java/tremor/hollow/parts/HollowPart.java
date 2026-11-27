package tremor.hollow.parts;

import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import tremor.block.TremorBlocks;

/**
 * One part of the hollow's events as an entity (a mock of the look, {@link HollowParts}): a boil at a cord's end
 * ({@link #BUD}), the plug it holds shut ({@link #PLUG})... What it is, of which family of the look, where it lies and
 * what it leads to are told once ({@link #GEOM}); what has happened to it is told as game times ({@link #T0},
 * {@link #T1}) and strokes taken ({@link #HITS}), from which every client draws it as it stands
 * ({@code tremor.client.hollow.parts.PartsRenderer}): nothing of it is drawn by the game itself. A boil is struck as an
 * entity is (a stroke of the hand each); a plug is solid as a boat is while it is shut. Not saved.
 */
public final class HollowPart extends Entity {
    public static final int BUD = 0, PLUG = 1;

    static final EntityDataAccessor<Integer> KIND = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> FAMILY = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    /** A boil's cord's family: not always its boil's (the owner's pick, 2026-11-27: the boil of the web family). */
    static final EntityDataAccessor<Integer> CORD = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    /** Strokes taken; the game time of the last one; the game time it burst, let go or opened ({@link #NEVER}: not yet). */
    static final EntityDataAccessor<Integer> HITS = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> T0 = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> T1 = SynchedEntityData.defineId(HollowPart.class, EntityDataSerializers.INT);
    /**
     * Where it lies and what it leads to. A boil: {@code face} (the face of rock it sits on,
     * {@link SurfacePath#face}), {@code cu, cv} (its middle there, texels), {@code cord} (the faces its cord runs
     * over), {@code ex, ey, ez} (where the cord ends), {@code target} (the id of what the cord holds), {@code seed}.
     * A plug: {@code cells} ({@code x, y, z} of each open cell of the way's section it shuts), {@code way} (the side
     * the way runs toward), {@code seed}.
     */
    static final EntityDataAccessor<CompoundTag> GEOM = SynchedEntityData.defineId(HollowPart.class,
            EntityDataSerializers.COMPOUND_TAG);
    public static final int NEVER = -1_000_000;

    public HollowPart(EntityType<? extends HollowPart> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(KIND, BUD);
        builder.define(FAMILY, 0);
        builder.define(CORD, 0);
        builder.define(HITS, 0);
        builder.define(T0, NEVER);
        builder.define(T1, NEVER);
        builder.define(GEOM, new CompoundTag());
    }

    /** Makes it what it is, at {@code at}. */
    void set(int kind, int family, CompoundTag geom, Vec3 at) {
        entityData.set(KIND, kind);
        entityData.set(FAMILY, family);
        entityData.set(GEOM, geom);
        setPos(at);
        setBoundingBox(makeBoundingBox());
    }

    public int kind() {
        return entityData.get(KIND);
    }

    public int family() {
        return entityData.get(FAMILY);
    }

    public int cordFamily() {
        return entityData.get(CORD);
    }

    public CompoundTag geom() {
        return entityData.get(GEOM);
    }

    public int hits() {
        return entityData.get(HITS);
    }

    /** Ticks since its last stroke, and since it burst or opened (huge: never), at game time {@code now}. */
    public double sinceHit(double now) {
        return now - entityData.get(T0);
    }

    public double sinceGone(double now) {
        return now - entityData.get(T1);
    }

    public boolean gone() {
        return entityData.get(T1) != NEVER;
    }

    // ---- what happens to it (server) ----

    /** A stroke at a boil: it flinches; the last one bursts it, and the slack sets out along its cord. */
    void strike() {
        if (kind() != BUD || gone() || !(level() instanceof ServerLevel level)) {
            return;
        }
        int now = (int) level.getGameTime(), hits = hits() + 1;
        entityData.set(HITS, hits);
        entityData.set(T0, now);
        boolean burst = hits >= PartRules.BURST_HITS;
        Vec3 at = position();
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, TremorBlocks.LAIR_VEIN.get().defaultBlockState()),
                at.x, at.y, at.z, burst ? 26 : 7, 0.12, 0.12, 0.12, 0.08);
        level.playSound(null, at.x, at.y, at.z, burst ? SoundEvents.SCULK_BLOCK_BREAK : SoundEvents.SCULK_BLOCK_HIT,
                SoundSource.HOSTILE, burst ? 1.0f : 0.8f, burst ? 0.7f : 0.9f + 0.15f * hits);
        if (burst) {
            entityData.set(T1, now);
        }
        tremor.Tremor.LOGGER.info("Hollow parts: the boil took stroke {} of {} at game time {}{}", hits, PartRules.BURST_HITS,
                now, burst ? " and burst" : "");
    }

    /** A plug opens, now: it withers away from its middle out. */
    void open() {
        if (kind() == PLUG && !gone()) {
            entityData.set(T1, (int) level().getGameTime());
            Vec3 at = position();
            level().playSound(null, at.x, at.y, at.z, SoundEvents.SCULK_BLOCK_SPREAD, SoundSource.HOSTILE, 1.0f, 0.6f);
        }
    }

    /** Whole again, as laid (for a film's next take). */
    void mend() {
        entityData.set(HITS, 0);
        entityData.set(T0, NEVER);
        entityData.set(T1, NEVER);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || kind() != BUD || !gone()) {
            return;
        }
        // Burst: once the slack has run its cord's length, what the cord held lets go.
        CompoundTag geom = geom();
        if (sinceGone(level().getGameTime()) >= PartRules.BURST_TICKS + geom.getDouble("length") / PartRules.SLACK_SPEED * 20
                && level().getEntity(geom.getInt("target")) instanceof HollowPart held) {
            held.open();
        }
    }

    // ---- its box ----

    @Override
    protected AABB makeBoundingBox() {
        if (entityData == null) {
            return super.makeBoundingBox(); // still being made
        }
        CompoundTag geom = geom();
        if (kind() == PLUG && geom.contains("cells")) {
            int[] cells = geom.getIntArray("cells");
            int way = geom.getInt("way");
            AABB box = null;
            for (int i = 0; i + 2 < cells.length; i += 3) {
                AABB cell = new AABB(cells[i], cells[i + 1], cells[i + 2], cells[i] + 1, cells[i + 1] + 1, cells[i + 2] + 1);
                box = box == null ? cell : box.minmax(cell);
            }
            // As thick as it is drawn, in the middle of its cells along the way.
            return box == null ? super.makeBoundingBox() : box.deflate(Math.abs(SurfacePath.DX[way]) * PartRules.PLUG_THIN,
                    0, Math.abs(SurfacePath.DZ[way]) * PartRules.PLUG_THIN);
        }
        if (kind() == BUD && geom.contains("face")) {
            int side = SurfacePath.side(geom.getLong("face"));
            double out = PartRules.BUD_OUT / 2, half = PartRules.BUD_HALF;
            double x = getX() + SurfacePath.DX[side] * out, y = getY() + SurfacePath.DY[side] * out;
            double z = getZ() + SurfacePath.DZ[side] * out;
            return new AABB(x - (SurfacePath.DX[side] != 0 ? out : half), y - (SurfacePath.DY[side] != 0 ? out : half),
                    z - (SurfacePath.DZ[side] != 0 ? out : half), x + (SurfacePath.DX[side] != 0 ? out : half),
                    y + (SurfacePath.DY[side] != 0 ? out : half), z + (SurfacePath.DZ[side] != 0 ? out : half));
        }
        return super.makeBoundingBox();
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (entityData != null && (GEOM.equals(key) || KIND.equals(key))) {
            setBoundingBox(makeBoundingBox());
        }
    }

    /** A boil is struck while it is whole; a plug is in the way until it has withered open. */
    @Override
    public boolean isPickable() {
        return kind() == BUD && !gone();
    }

    @Override
    public boolean canBeCollidedWith() {
        return kind() == PLUG ? !(sinceGone(level().getGameTime()) > PartRules.PLUG_PASS) : !gone();
    }

    @Override
    public boolean skipAttackInteraction(Entity attacker) {
        if (attacker instanceof Player && !level().isClientSide) {
            strike();
        }
        return true;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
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
