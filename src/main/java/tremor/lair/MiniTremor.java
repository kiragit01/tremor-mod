package tremor.lair;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import tremor.core.lair.RaidRules;
import tremor.sound.TremorSounds;

/**
 * A small tremor a lair's sleeper lets out ({@link WorldLairs}). In the ground it is only a bump crawling toward its
 * player (drawn by the hill renderer, {@code tremor.client.lair.WorldLairClient}); near them it comes up for a moment
 * as a solid clump of blocks and bites ({@link RaidRules#UP_TICKS}), and only then can it be struck, by anything (a
 * sword, an axe, an arrow, a fist): struck, it bursts. Like a shulker or the warden's open moments: one strikes it
 * when it shows. Not saved.
 */
public final class MiniTremor extends Crawler {
    static final EntityDataAccessor<Integer> STATE = SynchedEntityData.defineId(MiniTremor.class,
            EntityDataSerializers.INT);
    public static final int UNDER = 0, UP = 1, BURST = 2, SINK = 3, MEND = 4;
    /** It goes back under for good this long after it is called back (ticks). */
    public static final int SINK_TICKS = 20;

    /** Client: the tick count at which its state last changed, how long the state before had lasted then, and which it was. */
    private int clientSince, lastAge, clientState, lastState;
    // ---- the lair's, on the server ----
    UUID target;
    int lair, wave;
    private int stateTicks, rest, stuck;
    private boolean burrowed, away;
    /**
     * Whether it goes to mend the grip's open crack once there is one; where it comes up to mend it, and the finger's
     * foot it mends (set by its lair each tick; null: it goes for its player).
     */
    boolean mender;
    BlockPos mendAt, mendTo;
    /** Walled in this long (ticks), it goes through the rock; there it crawls at this share of its pace. */
    static final int STUCK_TICKS = 20;
    static final double BURROW_PACE = 0.8;

    public MiniTremor(EntityType<? extends MiniTremor> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(STATE, UNDER);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (STATE.equals(key)) {
            lastAge = tickCount - clientSince;
            clientSince = tickCount;
            lastState = clientState;
            clientState = state();
            if (level().isClientSide && (state() == UP || state() == MEND)) {
                crumbs(10, 0.18);
            }
        }
    }

    public int state() {
        return entityData.get(STATE);
    }

    /** Ticks since its state began, on either side. */
    public int stateAge() {
        return level().isClientSide ? tickCount - clientSince : stateTicks;
    }

    /** Client: how long it had been up when it was struck (its burst goes on from there). */
    public int struckAt() {
        return lastAge;
    }

    /** Client: whether it was mending when it was struck (else it was up biting). */
    public boolean struckMending() {
        return lastState == MEND;
    }

    private void setState(int state) {
        entityData.set(STATE, state);
        stateTicks = 0;
    }

    /**
     * Called back under the ground for good (the raid is over, or its sleeper rose); one that is up goes down out of
     * its bite first (its clump would vanish at once).
     */
    void sinkAway() {
        if (state() == UP || state() == MEND) {
            away = true;
        } else if (state() != BURST && state() != SINK) {
            setState(SINK);
        }
    }

    /** Only while it is up out of the ground. */
    @Override
    public boolean isPickable() {
        int age = stateAge();
        return (state() == UP && age <= RaidRules.HIT_UNTIL || state() == MEND && age <= RaidRules.MEND_TICKS - 3)
                && age >= RaidRules.HIT_FROM && !isRemoved();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || !isPickable()) {
            return false;
        }
        burst();
        return true;
    }

    /** Struck while up: its blocks fly apart and it is gone. */
    private void burst() {
        setState(BURST);
        if (level() instanceof ServerLevel level) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground()), getX(), getY() + 0.6,
                    getZ(), 26, 0.3, 0.3, 0.3, 0.15);
            level.playSound(null, getX(), getY(), getZ(), TremorSounds.CRACK.get(), SoundSource.HOSTILE, 1.0F, 1.35F);
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.MUD_BREAK, SoundSource.HOSTILE, 1.0F, 0.7F);
            tremor.Tremor.LOGGER.info("Lair #{}: a mini tremor is struck and bursts at {} {} {}", lair, (int) getX(),
                    (int) getY(), (int) getZ());
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (state() == UNDER && tickCount % 7 == 0) {
                crumbs(1, 0.08);
            }
            return;
        }
        ServerLevel level = (ServerLevel) level();
        stateTicks++;
        switch (state()) {
            case BURST -> {
                if (stateTicks >= RaidRules.BURST_TICKS) {
                    discard();
                }
            }
            case SINK -> {
                if (stateTicks >= SINK_TICKS) {
                    discard();
                }
            }
            case UP -> up(level);
            case MEND -> mend(level);
            default -> under(level);
        }
    }

    private Player prey(ServerLevel level) {
        Player player = target == null ? null : level.getPlayerByUUID(target);
        return player == null || !player.isAlive() || player.isSpectator() || distanceToSqr(player) > 48 * 48
                ? null : player;
    }

    /** In the ground: it crawls toward its player along the floor, and comes up once near enough. */
    private void under(ServerLevel level) {
        Player player = prey(level);
        if (player == null) {
            sinkAway();
            return;
        }
        if (rest > 0) {
            rest--;
        }
        if (mendAt != null) {
            toMend(level);
            return;
        }
        double dx = player.getX() - getX(), dz = player.getZ() - getZ(), d = Math.hypot(dx, dz);
        double dy = player.getY() - getY();
        BlockPos cell = blockPosition();
        boolean inRock = !level.getBlockState(cell).getCollisionShape(level, cell).isEmpty();
        if (rest == 0 && d <= RaidRules.SURFACE_REACH && Math.abs(dy) <= RaidRules.SURFACE_HEIGHT && !inRock) {
            setState(UP);
            level.playSound(null, getX(), getY(), getZ(), TremorSounds.PULL.get(), SoundSource.HOSTILE, 0.8F, 1.3F);
            return;
        }
        // Out of the floor's reach (up a wall, in a nook, walled in): it comes on straight through the rock.
        if (inRock || stuck >= STUCK_TICKS || Math.abs(dy) > RaidRules.SURFACE_HEIGHT && d <= 2 * RaidRules.SURFACE_REACH) {
            burrow(level, player);
            return;
        }
        if (d < 0.6) {
            return;
        }
        double step = Math.min(d - 0.5, RaidRules.miniSpeed(wave));
        double nx = getX() + dx / d * step, nz = getZ() + dz / d * step;
        Double ny = floor(level, nx, getY(), nz);
        if (ny == null) { // a wall in the way: along it, one way or the other
            ny = floor(level, nx, getY(), getZ());
            if (ny != null) {
                nz = getZ();
            } else {
                ny = floor(level, getX(), getY(), nz);
                nx = getX();
            }
        }
        if (ny != null) {
            setPos(nx, ny, nz);
            setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            stuck = 0;
        } else {
            stuck++;
        }
    }

    /**
     * A step straight through the ground toward the block under {@code player}'s feet; once it comes on a floor within
     * their reach, it is on that floor (and comes up there as ever).
     */
    private void burrow(ServerLevel level, Player player) {
        double bx = player.getX() - getX(), by = player.getY() - 1 - getY(), bz = player.getZ() - getZ();
        double bd = Math.sqrt(bx * bx + by * by + bz * bz);
        if (bd < 0.05) {
            return;
        }
        double step = Math.min(bd, RaidRules.miniSpeed(wave) * BURROW_PACE);
        double nx = getX() + bx / bd * step, ny = getY() + by / bd * step, nz = getZ() + bz / bd * step;
        Double floor = floor(level, nx, ny, nz);
        if (floor != null && Math.abs(player.getY() - floor) <= RaidRules.SURFACE_HEIGHT
                && Math.hypot(player.getX() - nx, player.getZ() - nz) <= RaidRules.SURFACE_REACH) {
            ny = floor;
            stuck = 0;
            if (!burrowed) {
                tremor.Tremor.LOGGER.info("Lair #{}: a mini tremor comes through the rock to its player at {} {} {}", lair,
                        (int) Math.floor(nx), (int) Math.floor(ny), (int) Math.floor(nz));
            }
            burrowed = true;
        } else {
            burrowed = false;
        }
        setPos(nx, ny, nz);
        setYRot((float) Math.toDegrees(Math.atan2(-bx, bz)));
    }

    /** It crawls under the floor to where it mends the grip, and comes up there against the finger. */
    private void toMend(ServerLevel level) {
        double tx = mendAt.getX() + 0.5, tz = mendAt.getZ() + 0.5, dx = tx - getX(), dz = tz - getZ(), d = Math.hypot(dx, dz);
        if (d < 0.3) {
            if (rest == 0) {
                setPos(tx, mendAt.getY(), tz);
                if (mendTo != null) {
                    setYRot((float) Math.toDegrees(Math.atan2(-(mendTo.getX() + 0.5 - tx), mendTo.getZ() + 0.5 - tz)));
                }
                setState(MEND);
                level.playSound(null, getX(), getY(), getZ(), TremorSounds.PULL.get(), SoundSource.HOSTILE, 0.9F, 1.1F);
            }
            return;
        }
        double step = Math.min(d, RaidRules.miniSpeed(wave));
        double nx = getX() + dx / d * step, nz = getZ() + dz / d * step;
        Double ny = floor(level, nx, getY(), nz);
        setPos(nx, ny != null ? ny : getY() + (mendAt.getY() - getY()) * 0.2, nz); // under a root or the mound: on through
        setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
    }

    /** Up against the grip, mending: once it has been long enough, the crack goes back a step; then it goes under. */
    private void mend(ServerLevel level) {
        if (stateTicks >= RaidRules.MEND_TICKS) {
            if (!away && mendAt != null) {
                WorldLairs.mended(level, this);
            }
            setState(away ? SINK : UNDER);
            rest = RaidRules.REST_TICKS / 2;
        }
    }

    /** Up out of the ground: it bites once at the height of its rise, then sinks back and rests. */
    private void up(ServerLevel level) {
        if (stateTicks == RaidRules.BITE_AT) {
            Player player = prey(level);
            if (player != null && player.position().add(0, 0.9, 0).distanceTo(position().add(0, 0.5, 0))
                    <= RaidRules.BITE_REACH && !player.isCreative()) {
                player.hurt(bite(level), RaidRules.bite(level.getDifficulty().getId()));
                tremor.Tremor.LOGGER.info("Lair #{}: a mini tremor bites {} at {} {} {}", lair,
                        player.getGameProfile().getName(), (int) Math.floor(player.getX()), (int) Math.floor(player.getY()),
                        (int) Math.floor(player.getZ()));
                level.playSound(null, getX(), getY(), getZ(), TremorSounds.STRIKE.get(), SoundSource.HOSTILE, 0.7F,
                        1.5F);
            }
        }
        if (stateTicks >= RaidRules.UP_TICKS) {
            setState(away ? SINK : UNDER);
            rest = RaidRules.REST_TICKS + random.nextInt(RaidRules.REST_TICKS + 1);
        }
    }

    static DamageSource bite(ServerLevel level) {
        return new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(WorldLairs.BITE));
    }

    /** The y of the first air over a floor at {@code x, z} near {@code y}: the same, a step up, or down to four; null if none. */
    static Double floor(ServerLevel level, double x, double y, double z) {
        int fx = (int) Math.floor(x), fy = (int) Math.floor(y + 0.01), fz = (int) Math.floor(z);
        for (int dy : new int[]{0, 1, -1, -2, -3, -4}) {
            BlockPos at = new BlockPos(fx, fy + dy, fz), below = at.below();
            if (level.getBlockState(at).getCollisionShape(level, at).isEmpty()
                    && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) {
                return (double) at.getY();
            }
        }
        return null;
    }

    /** The block under it (its own blocks are the ground's). */
    BlockState ground() {
        BlockState state = level().getBlockState(BlockPos.containing(getX(), getY() - 0.5, getZ()));
        return state.isAir() ? tremor.block.TremorBlocks.OILED_STONE.get().defaultBlockState() : state;
    }

    private void crumbs(int n, double up) {
        BlockState ground = ground();
        for (int i = 0; i < n; i++) {
            level().addParticle(new BlockParticleOption(ParticleTypes.BLOCK, ground),
                    getX() + (random.nextDouble() - 0.5) * 0.9, getY() + 0.15, getZ() + (random.nextDouble() - 0.5) * 0.9,
                    0, up, 0);
        }
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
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
