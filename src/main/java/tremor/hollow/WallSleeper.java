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
 * with the wall's normal, {@code tremor.client.hollow.WallSleepers}), dust trickling off it, a low breath. It hears in
 * two rings ({@link SleeperEar}): a walking step farther off makes it flinch (a jerk out and back, a dry click of the
 * wall's own block, a puff of its dust, its breath held), a step near or anything loud wakes it, and it swells across
 * the way ({@link SleeperSwell}), shutting it some 4 seconds, then sinks back and lies slack and deaf a while.
 * Sneaking is never heard. Its box is the bulge in every state ({@link #out}), solid while it swells (a player bumps
 * into it as into a shulker's or a boat's); it never grows into a player, and asleep it gives way under the shoulder of
 * one brushing past ({@link #room}). It stands where it was put, facing out of its
 * wall ({@link #FACING}) over a way {@link #REACH} blocks wide; no body to strike; not saved (the level puts its
 * sleepers).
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
    /** The game time it last flinched (a walking step heard in its outer ring). */
    static final EntityDataAccessor<Integer> FLINCHED = SynchedEntityData.defineId(WallSleeper.class,
            EntityDataSerializers.INT);
    /**
     * Half its width along the wall, and its height from the floor (blocks): the three blocks of the wall beside the
     * way's cell and the two over its floor, which its drawn bulge moves (and nothing else).
     */
    public static final double HALF_WIDTH = 1.5, HEIGHT = 2.0;
    /** It stops this far short of a player it would grow into (blocks). */
    private static final double SHY = 0.02;

    /** What it does with what it hears (server only). */
    private final SleeperEar ear = new SleeperEar();
    /** Client: the flinch last answered with a click and a puff. */
    private int puffed = -100_000;

    public WallSleeper(EntityType<? extends WallSleeper> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
        noCulling = true; // in the wall: occlusion mods (EntityCulling) would neither draw nor tick it
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(FACING, Direction.NORTH.get2DDataValue());
        builder.define(REACH, 1f);
        builder.define(WOKE, -100_000);
        builder.define(FLINCHED, -100_000);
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

    /** Server: it hears a sound made at {@code source} now ({@code loud}: a loud act), {@link SleeperEar}'s way. */
    public SleeperEar.Answer hear(long now, net.minecraft.world.phys.Vec3 source, boolean loud) {
        SleeperEar.Answer answer = ear.hear(now, source.distanceTo(middle()), loud);
        if (answer == SleeperEar.Answer.WAKE) {
            wake(now);
        } else if (answer == SleeperEar.Answer.FLINCH) {
            entityData.set(FLINCHED, (int) now);
        }
        return answer;
    }

    /** How far across the way it is swollen at {@code now}, 0..1. */
    public double swell(double now) {
        return SleeperSwell.share(sinceWoke(now));
    }

    /** Ticks since it last flinched, at game time {@code now}. */
    public double sinceFlinch(double now) {
        return now - entityData.get(FLINCHED);
    }

    /**
     * How far it stands out of its wall at {@code now} (blocks; with the partial tick on the client): its pose
     * ({@link SleeperSwell#out}), never into a player ({@link #room}). Its box and its drawn bulge alike.
     */
    public double out(double now) {
        double[] room = room();
        double swell = swell(now);
        // Asleep it gives way softly to one brushing along its wall (no solid there to bump); swelling it does not.
        return Math.min(SleeperSwell.out(now, getId(), sinceWoke(now), sinceFlinch(now), reach()),
                Math.min(room[0], room[1] + (reach() + SleeperSwell.OVERLAP) * swell));
    }

    /** Within this far beyond its span along the wall a player brushing past makes the sleeping bulge give way. */
    private static final double YIELD = 0.8;

    /**
     * How far out of its wall it may stand without growing into a player (blocks): one standing in front of it (within
     * its span along the wall and its height) holds it a hair short of their near side (the first number). The server
     * never moves a player's body, and nothing of it is drawn in a player's eyes. The second number: as the first, and
     * a player coming along its wall within {@value #YIELD} of its span holds it the less the nearer they come, so
     * that the sleeping bulge sinks smoothly under the shoulder of one who brushes past it. Both sides work it out
     * alike from the players' boxes, so the client's own collision agrees with what it draws.
     */
    private double[] room() {
        Direction out = facing();
        double hard = reach() + SleeperSwell.OVERLAP, soft = hard;
        for (net.minecraft.world.entity.player.Player p : level().players()) {
            AABB b = p.getBoundingBox();
            if (b.maxY <= getY() || b.minY >= getY() + HEIGHT) {
                continue;
            }
            double near = out.getStepX() > 0 ? b.minX - getX() : out.getStepX() < 0 ? getX() - b.maxX
                    : out.getStepZ() > 0 ? b.minZ - getZ() : getZ() - b.maxZ;
            if (near <= -0.3) {
                continue;
            }
            // How far the player's box is beyond its span along the wall (0 within it, by more than a hair).
            double lo = out.getStepX() != 0 ? b.minZ - getZ() : b.minX - getX();
            double hi = out.getStepX() != 0 ? b.maxZ - getZ() : b.maxX - getX();
            double beyond = Math.max(0, Math.max(lo - (HALF_WIDTH - 0.05), -(HALF_WIDTH - 0.05) - hi));
            double room = Math.max(0, near - SHY);
            if (beyond <= 0) {
                hard = Math.min(hard, room);
            }
            if (beyond < YIELD) {
                soft = Math.min(soft, room + beyond / YIELD * SleeperSwell.ASLEEP * 2);
            }
        }
        return new double[] {hard, soft};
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
        double length = out(level().getGameTime());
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

    /**
     * Dust trickles off it now and then (more while it swells, none while slack), a flinch answers with a dry click of
     * the wall's own block and a puff of its dust, and it breathes out, low, once a breath (not slack, not held).
     */
    private void clientTick() {
        long now = level().getGameTime();
        double swell = swell(now);
        double slack = SleeperSwell.slack(sinceWoke(now));
        int flinched = entityData.get(FLINCHED);
        Direction out = facing();
        BlockPos wall = BlockPos.containing(getX() - out.getStepX() * 0.5, getY() + 1, getZ() - out.getStepZ() * 0.5);
        BlockState block = level().getBlockState(wall);
        if (flinched != puffed) {
            puffed = flinched;
            if (!block.isAir() && now - flinched < SleeperSwell.FLINCH) {
                net.minecraft.world.phys.Vec3 at = middle();
                level().playLocalSound(at.x, at.y, at.z, block.getSoundType().getHitSound(), SoundSource.HOSTILE,
                        1.0f, 0.55f + 0.1f * random.nextFloat(), false);
                double face = out(now) + 0.05;
                for (int i = 0; i < 8; i++) {
                    double along = (random.nextDouble() - 0.5) * 2.2;
                    level().addParticle(new BlockParticleOption(ParticleTypes.BLOCK, block),
                            getX() + out.getStepX() * face + out.getStepZ() * along,
                            getY() + 0.3 + 1.4 * random.nextDouble(),
                            getZ() + out.getStepZ() * face + out.getStepX() * along,
                            out.getStepX() * 0.12, 0.05, out.getStepZ() * 0.12);
                }
            }
        }
        if (!block.isAir() && random.nextFloat() < 0.05 * (1 - slack) + 0.3 * swell) {
            double along = (random.nextDouble() - 0.5) * 1.6;
            double out1 = out(now) + 0.05 + 0.15 * random.nextDouble();
            level().addParticle(new BlockParticleOption(ParticleTypes.BLOCK, block),
                    getX() + out.getStepX() * out1 + out.getStepZ() * along, getY() + 0.4 + 1.2 * random.nextDouble(),
                    getZ() + out.getStepZ() * out1 + out.getStepX() * along,
                    out.getStepX() * 0.06, 0.1, out.getStepZ() * 0.06);
        }
        if ((now + getId() * 13L) % SleeperSwell.BREATH_TICKS == 0 && swell < 0.05 && slack < 0.1
                && sinceFlinch(now) > SleeperSwell.FLINCH + SleeperSwell.HOLD_BREATH) {
            net.minecraft.world.phys.Vec3 at = middle();
            level().playLocalSound(at.x, at.y, at.z, TremorSounds.SIGH.get(), SoundSource.HOSTILE, 0.4f,
                    0.5f + 0.06f * random.nextFloat(), false);
        }
    }

    @Override
    public boolean canBeCollidedWith() {
        return swell(level().getGameTime()) > 0.02; // asleep it gives way to one brushing past ({@link #out})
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
