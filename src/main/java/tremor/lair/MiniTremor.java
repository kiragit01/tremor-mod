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
import tremor.core.lair.HeartRules;
import tremor.core.lair.RaidRules;
import tremor.sound.TremorSounds;

/**
 * A small tremor a lair's sleeper lets out ({@link WorldLairs}). In the ground it is only a bump crawling toward its
 * player (drawn by the hill renderer, {@code tremor.client.lair.WorldLairClient}); near them it comes up for a moment
 * as a solid clump of blocks and bites ({@link RaidRules#UP_TICKS}), and only then can it be struck, by anything (a
 * sword, an axe, an arrow, a fist). Its body is stone: struck at full strength while its heart is open (its strike, or
 * clinging to the grip; {@link HeartRules}) it bursts, else the blow glances off. The resonant helmet shows the heart.
 * Not saved.
 */
public final class MiniTremor extends Crawler {
    static final EntityDataAccessor<Integer> STATE = SynchedEntityData.defineId(MiniTremor.class,
            EntityDataSerializers.INT);
    public static final int UNDER = 0, UP = 1, BURST = 2, SINK = 3, MEND = 4, FEED = 5;
    /** It goes back under for good this long after it is called back (ticks). */
    public static final int SINK_TICKS = 20;

    /** Client: the tick count at which its state last changed, how long the state before had lasted then, and which it was. */
    private int clientSince, lastAge, clientState, lastState;
    private net.minecraft.world.phys.Vec3 mendBase;
    // ---- the lair's, on the server ----
    UUID target;
    int lair, wave;
    private int stateTicks, stuck;
    /** It does not come up again (or for the first time, out of a knot off a wall or the roof) before this many ticks. */
    int rest;
    private boolean burrowed, away;
    /**
     * Whether it goes to mend the grip's open crack once there is one; the finger's foot it comes up out of to mend it
     * (set by its lair each tick; null: it goes for its player), where on the finger it clings and what it faces there.
     */
    boolean mender;
    /** The finger it goes to mend or feed (-1: none), and whether it feeds one broken away back. */
    int mendFor = -1;
    boolean feeds;
    BlockPos mendAt;
    net.minecraft.world.phys.Vec3 latch, face;
    /** Where it came up to mend (the finger's foot), and the latch it climbed to. */
    private net.minecraft.world.phys.Vec3 mendFrom, mendTo;
    /** Walled in this long (ticks), it goes through the rock; there it crawls at this share of its pace. */
    static final int STUCK_TICKS = 20;
    static final double BURROW_PACE = 0.8;

    /** Ticks it has left before it goes back under for good (a hollow's tick); -1: as long as its lair keeps it. */
    private int life = -1;

    /**
     * A tick let out in the hollow (its event 4, the knot): at {@code x, y, z} for {@code player}, coming up no sooner
     * than {@code rest} ticks (seen dropping out of its knot meanwhile), gone back under after {@code lifeTicks}. No
     * lair keeps it.
     */
    public static MiniTremor loose(net.minecraft.server.level.ServerLevel level, double x, double y, double z,
                                   Player player, int lifeTicks, int rest) {
        MiniTremor mini = tremor.TremorSwitch.peaceful(level) ? null : LairEntities.MINI_TREMOR.get().create(level);
        if (mini == null) {
            return null;
        }
        mini.lair = -1;
        mini.wave = 1;
        mini.target = player.getUUID();
        mini.life = lifeTicks;
        mini.rest = rest;
        mini.moveTo(x, y, z);
        level.addFreshEntity(mini);
        return mini;
    }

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
            if (state() == MEND || state() == FEED) {
                mendBase = position();
            }
            if (level().isClientSide && (state() == UP || state() == MEND || state() == FEED)) {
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

    /** Client: where it went up into the grip to mend (its bump in the ground stays there meanwhile). */
    public net.minecraft.world.phys.Vec3 mendBase() {
        return mendBase != null ? mendBase : position();
    }

    /** Client: whether it was mending when it was struck (else it was up biting). */
    public boolean struckMending() {
        return lastState == MEND || lastState == FEED;
    }

    private void setState(int state) {
        entityData.set(STATE, state);
        stateTicks = 0;
    }

    /**
     * Called back under the ground for good (the raid is over, or its sleeper rose); one that is up goes down out of
     * its bite first (its clump would vanish at once).
     */
    public void sinkAway() {
        if (state() == UP || state() == MEND || state() == FEED) {
            away = true;
        } else if (state() != BURST && state() != SINK) {
            setState(SINK);
        }
    }

    /** Only while it is up out of the ground. */
    @Override
    public boolean isPickable() {
        int age = stateAge();
        return (state() == UP && age <= RaidRules.HIT_UNTIL
                || (state() == MEND || state() == FEED) && age <= RaidRules.LATCH_TICKS + held())
                && age >= RaidRules.HIT_FROM && !isRemoved();
    }

    /**
     * Its body is stone (the owner, 2026-11-21/22): a blow kills it only while its heart is open ({@link #heartOpen})
     * and only if it takes enough ({@link HeartRules#KILLING}); any other glances off, dust and a knock, no harm (an
     * arrow bounces).
     */
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || !isPickable()) {
            return false;
        }
        wear(source);
        boolean full = HeartRules.kills(amount);
        boolean helmet = source.getEntity() instanceof net.minecraft.world.entity.LivingEntity by
                && tremor.item.ResonantHelmetItem.worn(by);
        tremor.Tremor.LOGGER.info("Lair #{}: a blow of {} at a small one at tick {} of its {}, its striker {} the resonant "
                + "helmet: {}", lair, String.format(java.util.Locale.ROOT, "%.2f", amount), stateAge(),
                state() == UP ? "rise" : "clinging",
                helmet ? "in" : "without", heartOpen() && full ? "it breaks" : "it glances off");
        if (!heartOpen() || !full) {
            glance();
            return false;
        }
        burst();
        return true;
    }

    /**
     * What a player struck it with wears as on a mob ({@link HeartRules#wear}): it is no mob, so the game itself wears
     * nothing on it.
     */
    private static void wear(DamageSource source) {
        if (source.getDirectEntity() instanceof Player player && source.getEntity() == player) {
            net.minecraft.world.item.ItemStack held = player.getMainHandItem();
            net.minecraft.world.item.Item item = held.getItem();
            int wear = HeartRules.wear(item instanceof net.minecraft.world.item.SwordItem
                            || item instanceof net.minecraft.world.item.MaceItem || item instanceof net.minecraft.world.item.TridentItem,
                    item instanceof net.minecraft.world.item.DiggerItem);
            if (wear > 0) {
                held.hurtAndBreak(wear, player, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
            }
        }
    }

    /** Whether its heart is open: from its strike's wind-up through its bite, and all the while it clings to the grip. */
    public boolean heartOpen() {
        return state() == MEND || state() == FEED || state() == UP && HeartRules.open(stateAge());
    }

    /** The clients shake its clump: a blow glanced off it. */
    private static final byte GLANCE = 70;
    private int glancedAt = -1000;

    private void glance() {
        if (level() instanceof ServerLevel level) {
            BlockState ground = ground();
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), getX(), getY() + 0.6, getZ(), 7,
                    0.25, 0.2, 0.25, 0.05);
            level.playSound(null, getX(), getY(), getZ(), ground.getSoundType().getHitSound(), SoundSource.HOSTILE, 1.0F,
                    0.6F);
            level.broadcastEntityEvent(this, GLANCE);
        }
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == GLANCE) {
            glancedAt = tickCount;
        } else {
            super.handleEntityEvent(id);
        }
    }

    /** Client: ticks since a blow last glanced off it. */
    public int sinceGlance() {
        return tickCount - glancedAt;
    }

    /** How far a resonance arrow's pulse bursts the small ones (blocks): a strike over an area, through the ground too. */
    public static final double RESONANCE_REACH = 4;

    /**
     * A resonance arrow's pulse at {@code at} (the owner, 2026-11-21: an area strike that kills several at once, even
     * under the ground): every small one within {@link #RESONANCE_REACH} of it bursts, up, mending, waiting under the
     * floor to rise or going through the rock; whether any did. Sleepers and the tremors it leaves be.
     */
    public static boolean resonate(ServerLevel level, net.minecraft.world.phys.Vec3 at) {
        int n = 0, under = 0;
        for (MiniTremor mini : level.getEntitiesOfClass(MiniTremor.class,
                new net.minecraft.world.phys.AABB(at, at).inflate(RESONANCE_REACH),
                m -> m.position().distanceTo(at) <= RESONANCE_REACH && m.state() != BURST && m.state() != SINK)) {
            under += mini.state() == UNDER ? 1 : 0;
            mini.burst();
            n++;
        }
        if (n > 0) {
            tremor.Tremor.LOGGER.info("A resonance arrow's pulse bursts {} small one(s) within {} blocks, {} of them under "
                    + "the ground", n, RESONANCE_REACH, under);
        }
        return n > 0;
    }

    /** Struck while its heart is open (or by a resonance arrow's pulse, anywhere): its blocks fly apart and it is gone. */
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
        if (life > 0 && --life == 0 || tremor.TremorSwitch.peaceful(level)) {
            sinkAway(); // a hollow's tick has bitten its while; or peaceful: every tick goes back under
        }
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
            case MEND, FEED -> mend(level);
            default -> under(level);
        }
    }

    private Player prey(ServerLevel level) {
        Player player = target == null ? null : level.getPlayerByUUID(target);
        if (player == null || !player.isAlive() || player.isSpectator()) {
            player = WorldLairs.prey(level, this); // its player gone: whoever is left in the raid, if anyone
            target = player != null ? player.getUUID() : target;
        }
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
        boolean clear = clearOfPlayers(level);
        if (rest == 0 && d <= RaidRules.SURFACE_REACH && Math.abs(dy) <= RaidRules.SURFACE_HEIGHT && !inRock && clear) {
            setYRot((float) Math.toDegrees(Math.atan2(-dx, dz))); // its flesh lunges this way at its bite
            setState(UP);
            tremor.Tremor.LOGGER.info("Lair #{}: a mini tremor comes up at {} {} {}, {} cells off its player (their box)",
                    lair, (int) Math.floor(getX()), (int) Math.floor(getY()), (int) Math.floor(getZ()), cellsOff(player));
            level.playSound(null, getX(), getY(), getZ(), TremorSounds.PULL.get(), SoundSource.HOSTILE, 0.8F, 1.3F);
            return;
        }
        // Out of the floor's reach (up a wall, in a nook, walled in): it comes on straight through the rock.
        if (inRock || stuck >= STUCK_TICKS || Math.abs(dy) > RaidRules.SURFACE_HEIGHT && d <= 2 * RaidRules.SURFACE_REACH) {
            burrow(level, player);
            return;
        }
        // It makes for a spot beside its player to come up at, never under them; too near a player, it draws off.
        double aim = d <= RaidRules.SURFACE_REACH && !clear ? RaidRules.SURFACE_REACH - 0.15 : RaidRules.RISE_AT;
        if (Math.abs(d - aim) < 0.08) {
            return;
        }
        double ux = d > 1e-3 ? dx / d : Math.sin(getId()), uz = d > 1e-3 ? dz / d : Math.cos(getId());
        double step = Math.signum(d - aim) * Math.min(Math.abs(d - aim), RaidRules.miniSpeed(wave));
        double nx = getX() + ux * step, nz = getZ() + uz * step;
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
        if (ny != null && clear && !clearAt(level, nx, ny, nz)) {
            // The step would take it too near a player: it waits where it is, clear (it stepped in, drew off, stepped
            // in again, a hop a tick, as long as it rested: the owner saw it twitch).
            return;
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

    /**
     * It crawls under the floor to the foot of the finger it mends and comes up out of the finger there (never where a
     * player is: the finger's own cell), to climb onto it.
     */
    private void toMend(ServerLevel level) {
        double tx = mendAt.getX() + 0.5, tz = mendAt.getZ() + 0.5, dx = tx - getX(), dz = tz - getZ(), d = Math.hypot(dx, dz);
        if (d < 0.3) {
            if (rest == 0 && latch != null) {
                setPos(tx, mendAt.getY(), tz);
                mendFrom = position();
                mendTo = latch;
                if (face != null) {
                    setYRot((float) Math.toDegrees(Math.atan2(-(face.x - latch.x), face.z - latch.z)));
                }
                setState(feeds ? FEED : MEND);
                level.playSound(null, getX(), getY(), getZ(), TremorSounds.PULL.get(), SoundSource.HOSTILE, 0.9F, 1.1F);
            }
            return;
        }
        double step = Math.min(d, RaidRules.miniSpeed(wave));
        setPos(getX() + dx / d * step, getY() + (mendAt.getY() - getY()) * 0.2, getZ() + dz / d * step); // under it all
        setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
    }

    /**
     * Mending: it climbs out of the finger's foot onto it, up to the point it mends, clings there while its strands
     * close the crack (the crack goes back a step at the end), then drops off back down into the foot and goes under.
     */
    private void mend(ServerLevel level) {
        int t = stateTicks, held = RaidRules.LATCH_TICKS + held();
        if (mendFrom == null || mendTo == null) {
            setState(UNDER);
            return;
        }
        if (t <= RaidRules.LATCH_TICKS) {
            goTo(mendFrom.lerp(mendTo, smooth(t / (double) RaidRules.LATCH_TICKS)));
        } else if (t == held) {
            if (!away && mendAt != null && state() == FEED) {
                WorldLairs.fed(level, this);
            } else if (!away && mendAt != null) {
                WorldLairs.mended(level, this);
            }
        } else if (t > held) {
            goTo(mendTo.lerp(mendFrom, smooth((t - held) / (double) RaidRules.DROP_TICKS)));
        }
        if (t >= held + RaidRules.DROP_TICKS) {
            setPos(mendFrom.x, mendFrom.y, mendFrom.z);
            setState(away ? SINK : UNDER);
            rest = RaidRules.REST_TICKS / 2;
        }
    }

    /** How long it clings at the grip past its climb: a mend's step, or feeding a finger broken away back. */
    public int held() {
        return state() == FEED ? RaidRules.FEED_TICKS : RaidRules.MEND_TICKS;
    }

    private void goTo(net.minecraft.world.phys.Vec3 at) {
        setPos(at.x, at.y, at.z);
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /**
     * Whether it may come up at its own cell: a whole cell between it and every cell a player's box takes, near in
     * height (the owner: no block of it rises into or round a player).
     */
    /** How many cells lie between its own and the nearest cell {@code player}'s box takes, across: 1 beside, 0 in it. */
    int cellsOff(Player player) {
        net.minecraft.world.phys.AABB box = player.getBoundingBox();
        int mx = net.minecraft.util.Mth.floor(getX()), mz = net.minecraft.util.Mth.floor(getZ());
        int x0 = net.minecraft.util.Mth.floor(box.minX), x1 = net.minecraft.util.Mth.floor(box.maxX);
        int z0 = net.minecraft.util.Mth.floor(box.minZ), z1 = net.minecraft.util.Mth.floor(box.maxZ);
        return Math.max(mx < x0 ? x0 - mx : mx > x1 ? mx - x1 : 0, mz < z0 ? z0 - mz : mz > z1 ? mz - z1 : 0);
    }

    boolean clearOfPlayers(ServerLevel level) {
        return clearAt(level, getX(), getY(), getZ());
    }

    /** {@link #clearOfPlayers} at {@code x, y, z}. */
    boolean clearAt(ServerLevel level, double x, double y, double z) {
        int mx = net.minecraft.util.Mth.floor(x), mz = net.minecraft.util.Mth.floor(z);
        for (Player p : level.players()) {
            if (p.isSpectator() || p.getY() > y + 3 || p.getY() + p.getBbHeight() < y - 1) {
                continue;
            }
            net.minecraft.world.phys.AABB box = p.getBoundingBox();
            int x0 = net.minecraft.util.Mth.floor(box.minX), x1 = net.minecraft.util.Mth.floor(box.maxX);
            int z0 = net.minecraft.util.Mth.floor(box.minZ), z1 = net.minecraft.util.Mth.floor(box.maxZ);
            int gx = mx < x0 ? x0 - mx : mx > x1 ? mx - x1 : 0, gz = mz < z0 ? z0 - mz : mz > z1 ? mz - z1 : 0;
            if (Math.max(gx, gz) < RaidRules.GAP_CELLS) {
                return false;
            }
        }
        return true;
    }

    /** Up out of the ground: it bites once at the height of its rise, then sinks back and rests. */
    private void up(ServerLevel level) {
        if (stateTicks == RaidRules.BITE_AT) {
            Player player = prey(level);
            // Across within its reach, and up as high as it comes up for (the owner, 2026-11-24: one a block or two
            // over it, on a step, was never bitten): a straight line from its middle left them out.
            double dx = player == null ? 0 : player.getX() - getX(), dz = player == null ? 0 : player.getZ() - getZ();
            double dy = player == null ? 0 : player.getY() - getY();
            if (player != null && dx * dx + dz * dz <= RaidRules.BITE_REACH * RaidRules.BITE_REACH && dy >= -1.2
                    && dy <= RaidRules.SURFACE_HEIGHT + 0.2 && !player.isCreative()) {
                player.hurt(bite(level), RaidRules.bite(tremor.config.Difficulty.current().gameLevel(level.getDifficulty().getId())));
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

    /**
     * Its bite, dealt by the tick itself: the hurt is told from where it is (the camera's tilt, the knock), and a
     * death by it names the tick (the owner, 2026-11-28).
     */
    private DamageSource bite(ServerLevel level) {
        return new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(WorldLairs.BITE), this);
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

    /** The block under it (its own blocks are the ground's); over none, the rock of its depth, as its clump is drawn. */
    BlockState ground() {
        BlockState state = level().getBlockState(BlockPos.containing(getX(), getY() - 0.5, getZ()));
        return state.isAir() ? (getY() < 0 ? net.minecraft.world.level.block.Blocks.DEEPSLATE
                : net.minecraft.world.level.block.Blocks.STONE).defaultBlockState() : state;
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
