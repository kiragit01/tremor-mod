package tremor.entity;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import tremor.Tremor;
import tremor.awakening.AwakeningManager;
import tremor.config.TremorConfig;
import tremor.core.behavior.Growth;
import tremor.core.behavior.Stage;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;
import tremor.core.motion.Crawler;
import tremor.world.TremorTags;

/**
 * A tremor eats its way to its prey (the owner, 2026-11-17: walled in on all sides, a player beat it). Hunting (or
 * seeking, or in a frenzy), its bump standing still within {@link GnawRules#range} of the player it heard last (in a
 * frenzy, the frenzy's player), with a block between its bump and the player's body, it tears through. Its hill
 * swells against the wall and breathes ({@link #swell}); it bites at several blocks at once around the first one in
 * its way, more of them toward the player ({@link GnawRules#bite}): each cracks as digging cracks it, with the block's
 * own knocks and crumbs, for a time by its hardness ({@link GnawRules#blockSeconds}: a box of cobblestone holds one
 * tremor a good while, a heavier one less, a frenzy little), starting and giving at uneven moments; a block that gives
 * sags, tilts and is drawn down into the hill, shrinking, crumbs falling off it; never gone from one tick to the next.
 * The next bite where the line still meets a block. Once nothing stands between, it goes for the player: the way in
 * is open. Too far off to gnaw (its way to them failing far off), it first goes up to what stands between. While it
 * gnaws or goes in its brain waits and its anger holds: walls delay, they do not save; after {@value #MAX_TICKS} ticks
 * it gives up for a while (a player walling up anew as fast as it eats). A player high over a frenzy has the ground
 * under their feet eaten only where that brings them down (sand, gravel: {@link GnawRules#bringsDown}); else the
 * frenzy builds up to them ({@link Perch}). Never a block a player cannot break (bedrock, barriers, portal frames:
 * unbreakable or {@code #tremor:protected}), nor the mod's own, nor where a crater would not dig (the spawn protection,
 * outside the world border); a container's contents, the container as silk touch takes it, and whatever falls off
 * what it eats go to the {@link Belly}. A server switches it off ({@code behavior.contact.eatBlocks}: none of this
 * starts, the brain goes on as at bedrock) or keeps what holds things out of it ({@code eatContainers}: a block entity
 * stands as bedrock does). With no player heard for a while, hunting or seeking, a loud mob is a prey too
 * ({@link GnawRules#digsToMob}): it digs to where it heard it. Not saved; server thread only.
 */
public final class Gnaw {
    /** A player it heard longer ago than this (ticks), or this far (blocks) from there since, is nobody it gnaws toward. */
    static final int RECENT_TICKS = 1200;
    static final double MOVED = 4;
    /** It begins once its bump has stood this long (ticks) with the prey near and something between... */
    static final int SETTLE_TICKS = 40;
    /** ...in a frenzy this long. */
    static final int FRENZY_SETTLE_TICKS = 10;
    /** Slower than this (blocks a second) the bump stands. */
    static final double STILL_SPEED = 0.3;
    /** It knocks at one of the blocks it tears at every this many ticks, give or take as many. */
    static final int CHEW_TICKS = 6;
    /** It gives up after gnawing this long (ticks)... */
    static final int MAX_TICKS = 3600;
    /** ...and gnaws nothing again for this long; nor after finding a block it cannot eat in the way. */
    static final int REST_TICKS = 600;
    static final int BLOCKED_TICKS = 200;
    /** It goes up to the wall, or through, in for the player, for this long (ticks), sent again every so often. */
    static final int APPROACH_TICKS = 200;
    static final int APPROACH_EVERY = 20;
    /** Its hill swells this much higher while it gnaws, breathing this much more and less over this many ticks. */
    static final double SWELL = 1.3, BREATH = 0.15;
    static final int BREATH_TICKS = 36;
    /** A block that gives sags this far (blocks) and tilts this much (radians, at random up to twice)... */
    static final float SAG = 0.14f, SAG_TILT = 0.12f;
    /** ...then tilts on up to this much more while it is drawn down into the hill, shrinking to this. */
    static final float DRAWN_TILT = 0.9f, SHRINK = 0.3f;
    /** Cracks on the clients are keyed by a breaker: one per block a tremor tears at, far from any entity's id. */
    private static final int BREAKER = -0x7A000000;

    /** What falls off a block while it is eaten (a torch on it, a door's other half), caught for the belly. */
    private static List<ItemStack> catching;

    private final TremorRuntime runtime;
    private final ServerLevel level;
    private final TremorEntity entity;
    private final Random random = new Random();
    private UUID preyId;
    private Vec3 heardWhere;
    private long heardAt = Long.MIN_VALUE / 2;
    /** Where it heard a loud mob last ({@link GnawRules#digsToMob}), when, and whether that is its prey now. */
    private Vec3 mobAt;
    private long mobHeardAt = Long.MIN_VALUE / 2;
    private boolean onMob;
    /** Ticks its bump has stood with the prey near and something between. */
    private int still;
    private boolean gnawing;
    /**
     * Come to a stand at what stands between it and a prey whose sound it could not get to (the way partial,
     * {@link TremorRuntime#soundCut}): it stays and settles to gnaw instead of searching about (the QA's B3).
     */
    private boolean settling;
    /** {@link #presses}, as of the last tick. */
    private boolean presses;
    /**
     * Going up to the wall it will gnaw (to {@link #approachTo}), or through, in for the player (null): its brain still
     * waiting (it would go after an old sound, or roam).
     */
    private boolean approaching;
    private Vec3 approachTo;
    private long since, nextChew;
    private int eaten;
    /** Game time before which it gnaws nothing; and until which it goes up to the wall or in. */
    private long restUntil = Long.MIN_VALUE, approachUntil = Long.MIN_VALUE, nextApproach;
    /** The blocks of its bite: each from when it cracks, when it gives, and the crack shown. */
    private final List<Bitten> bite = new ArrayList<>();
    /** Blocks eaten on their way down into the hill: their displays. */
    private final List<Drawn> drawn = new ArrayList<>();

    /** What it gnaws toward: a player where they stand, or where it heard a loud mob ({@code mob}). */
    private record Prey(Vec3 feet, double height, String name, boolean mob) {
    }

    private static final class Bitten {
        final BlockPos pos;
        final int breaker;
        final long from, due;
        int crack = -1;

        Bitten(BlockPos pos, int breaker, long from, long due) {
            this.pos = pos;
            this.breaker = breaker;
            this.from = from;
            this.due = due;
        }
    }

    private static final class Drawn {
        final Display.BlockDisplay shown;
        final BlockState state;
        final BlockPos pos;
        /** Toward the middle of the bump's block, the axis it tilts about, how far it tilts as it sags. */
        final float dx, dy, dz, ax, az, tilt;
        final int sag, slide;
        int ticks;

        Drawn(Display.BlockDisplay shown, BlockState state, BlockPos pos, float dx, float dy, float dz, float ax,
              float az, float tilt, int sag, int slide) {
            this.shown = shown;
            this.state = state;
            this.pos = pos;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
            this.ax = ax;
            this.az = az;
            this.tilt = tilt;
            this.sag = sag;
            this.slide = slide;
        }
    }

    Gnaw(TremorRuntime runtime, TremorEntity entity) {
        this.runtime = runtime;
        this.level = runtime.level();
        this.entity = entity;
    }

    /** {@code player} made a sound the entity heard at {@code at}. */
    void heard(UUID player, Vec3 at, long now) {
        preyId = player;
        heardWhere = at;
        heardAt = now;
    }

    /**
     * A mob made a sound the entity heard at {@code at}, {@code perceived} loud: a loud one it may dig to. Gnawing or
     * going in for one, it keeps to where it began: another's steps (three pigs in there) do not turn it aside.
     */
    void heardMob(Vec3 at, double perceived, long now) {
        if (GnawRules.loudMob(perceived) && !(onMob && (gnawing || now < approachUntil))) {
            mobAt = at;
            mobHeardAt = now;
        }
    }

    /** Whether it gnaws now, or goes up to the wall or in for the player: its brain waits, its anger holds. */
    boolean holds() {
        return gnawing || approaching || settling;
    }

    /**
     * Whether it has a prey with something in the way it would eat, gnawing or not yet (its bump still to stand):
     * a build up to them waits ({@link Perch}), sand eaten from under them brings them down sooner.
     */
    boolean presses() {
        return presses;
    }

    /** How much higher than its stage's its hill stands now: swollen against the wall and breathing while it gnaws. */
    double swell(long now) {
        return gnawing ? SWELL + BREATH * Math.sin(2 * Math.PI * (now % BREATH_TICKS) / BREATH_TICKS) : 1;
    }

    /**
     * After the move, every tick: starts, goes on with or ends the gnawing ({@code held}: something else holds the
     * bump, building under the ground, lying in wait, the ritual); the blocks eaten sink on.
     */
    void tick(long now, Stage stage, boolean held) {
        if (!drawn.isEmpty()) {
            tickDrawn();
        }
        Prey prey = held ? null : preyNear(now, stage);
        onMob = prey != null && prey.mob();
        long block = prey == null ? GnawRules.NONE : blocking(prey);
        if (block != GnawRules.NONE && high(prey) && !bringsDown(block, prey)) {
            prey = null; // eaten from under, a pillar of ordinary blocks just hangs there: a frenzy builds instead
            block = GnawRules.NONE;
        }
        presses = prey != null && (block != GnawRules.NONE || !bite.isEmpty());
        if (block == GnawRules.NONE && bite.isEmpty()) {
            if (gnawing && prey != null) {
                approachUntil = now + APPROACH_TICKS; // through: nothing between it and them now
                approachTo = null;
                nextApproach = now + 2; // once the graph has the hole
                stop(now, "through to " + prey.name());
            } else if (gnawing) {
                stop(now, "the prey is gone or out of reach");
            } else if (approachTo != null) {
                approachUntil = Long.MIN_VALUE; // nothing between any more: the brain goes on
                approachTo = null;
            }
            still = 0;
            settling = false;
        } else if (prey == null) {
            stop(now, "the prey is gone or out of reach");
            settling = false;
        }
        approaching = prey != null && now < approachUntil && !gnawing && !entity.frenzy();
        if (approaching && now >= nextApproach) {
            nextApproach = now + APPROACH_EVERY;
            runtime.brainGo(entity, approachTo != null ? approachTo : prey.feet(), TremorEntity.TargetKind.ROAM, 0,
                    false);
        }
        if (prey == null || block == GnawRules.NONE && bite.isEmpty()) {
            return;
        }
        if (!gnawing) {
            still = entity.crawler().speed() < STILL_SPEED ? still + 1 : 0;
            if (still == 0) {
                settling = false;
            } else if (!settling && !approaching && !entity.frenzy() && runtime.soundCut()) {
                settling = true; // the brain waits from here: no search leg takes it off the wall
                runtime.dropTarget(entity);
            }
            // Grown, it starts sooner and every block gives sooner (Growth#gnawTicks).
            boolean stuck = still >= Growth.gnawTicks(entity.frenzy() ? FRENZY_SETTLE_TICKS : SETTLE_TICKS,
                    runtime.growth());
            Vec3 at = entity.crawler().position();
            Vec3 feet = prey.feet();
            if (Math.hypot(feet.x() - at.x(), feet.z() - at.z()) > GnawRules.range(entity.frenzy())) {
                if ((stuck || still >= 5 && runtime.bodyIdle(entity)) && !approaching) {
                    // Too far to gnaw from: first up to the wall, beside the block in the way on its side; deep under
                    // it (no way to their sound), over them: it digs down from there.
                    still = 0;
                    Vec3 c = VoxelPos.center(block);
                    double dx = at.x() - c.x(), dz = at.z() - c.z(), d = Math.max(1e-6, Math.hypot(dx, dz));
                    approachTo = feet.y() - at.y() < -GnawRules.HEIGHT
                            ? new Vec3(feet.x(), at.y(), feet.z())
                            : new Vec3(c.x() + dx / d * 1.2, c.y(), c.z() + dz / d * 1.2);
                    approachUntil = now + APPROACH_TICKS;
                    nextApproach = now;
                }
                return;
            }
            if (!stuck) {
                return;
            }
            gnawing = true;
            settling = false;
            approaching = false;
            approachUntil = Long.MIN_VALUE;
            approachTo = null;
            since = now;
            eaten = 0;
            if (!entity.frenzy()) {
                runtime.dropTarget(entity); // it stays at the wall: no route it had under way takes it off
            }
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Tremor #%d (mass %d%s) gnaws its way to %s, %.1f blocks "
                            + "off", entity.instance(), entity.mass(), entity.frenzy() ? ", frenzy" : "",
                    prey.name(), feet.distance(at)));
        }
        if (now - since > MAX_TICKS) {
            stop(now, "it gave up");
            restUntil = now + REST_TICKS;
            return;
        }
        if (bite.isEmpty() && !startBite(now, block, prey)) {
            return;
        }
        work(now);
    }

    /** The entity is gone: what is on its way down goes, the cracks with it. */
    void discard() {
        clearBite();
        for (Drawn d : drawn) {
            d.shown.discard();
        }
        drawn.clear();
        gnawing = approaching = settling = false;
    }

    /**
     * What falls off a block while it is eaten is the belly's, never let into the world (and no experience comes out
     * of a furnace eaten). Registered by {@link Tremor}.
     */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (catching == null || event.getLevel().isClientSide()) {
            return;
        }
        if (event.getEntity() instanceof ItemEntity item) {
            catching.add(item.getItem());
            event.setCanceled(true);
        } else if (event.getEntity() instanceof ExperienceOrb) {
            event.setCanceled(true);
        }
    }

    // ---- the prey ----

    /**
     * What it gnaws toward, if anything now: the player heard lately (a frenzy's own), still near where it heard them,
     * who can be taken; else, no player heard for a while, a loud mob where it heard it ({@link GnawRules#digsToMob});
     * within {@link GnawRules#SEEK} (it goes up to the wall from there).
     */
    private Prey preyNear(long now, Stage stage) {
        boolean frenzy = entity.frenzy();
        Crawler crawler = entity.crawler();
        if (!TremorConfig.COMMON.eatBlocks.get() || entity.leaving() || entity.absorbed() || crawler.diving()
                || now < restUntil || !frenzy && (stage != Stage.HUNTING && stage != Stage.AWAKENING
                || !entity.aiEnabled() || entity.targetKind() == TremorEntity.TargetKind.MANUAL)) {
            return null;
        }
        // At them already, it keeps feeling where they are (a player gone quiet in there is not forgotten).
        boolean at = gnawing || now < approachUntil;
        UUID id = frenzy ? Frenzy.playerOf(level, entity)
                : at && !onMob || now - heardAt <= RECENT_TICKS ? preyId : null;
        ServerPlayer player = id == null ? null : level.getServer().getPlayerList().getPlayer(id);
        // Still near where it heard them: one who got quietly away it does not know where to find.
        if (player != null && player.level() == level && AwakeningManager.takeable(player)
                && (frenzy || at && !onMob || heardWhere == null
                || heardWhere.distance(new Vec3(player.getX(), player.getY(), player.getZ())) <= MOVED)) {
            Prey prey = new Prey(new Vec3(player.getX(), player.getY(), player.getZ()), player.getBbHeight(),
                    player.getGameProfile().getName(), false);
            if (near(prey, frenzy)) {
                return prey;
            }
        }
        if (frenzy || mobAt == null || !GnawRules.digsToMob(now - heardAt, now - mobHeardAt, at && onMob)) {
            return null;
        }
        // A mob is heard on the block it stands on: its feet on top of that.
        Prey mob = new Prey(mobAt.add(0, 0.5, 0), 1, "a mob", true);
        return near(mob, false) ? mob : null;
    }

    /** Whether {@code prey} is near enough to gnaw toward: no way to its sound (deeper than it dives), it digs down. */
    private boolean near(Prey prey, boolean frenzy) {
        Vec3 at = entity.crawler().position();
        double up = prey.feet().y() - at.y();
        return Math.hypot(prey.feet().x() - at.x(), prey.feet().z() - at.z()) <= Math.max(GnawRules.SEEK,
                GnawRules.range(frenzy)) && up <= GnawRules.height(frenzy)
                && up >= -GnawRules.depth(gnawing || runtime.soundCut());
    }

    /** Where it aims at the prey: its body's middle; for a player higher up than a strike reaches, under their feet. */
    private Vec3 aim(Prey prey) {
        Vec3 feet = prey.feet();
        return new Vec3(feet.x(), high(prey) ? feet.y() - 0.5 : feet.y() + prey.height() / 2, feet.z());
    }

    /** Whether the prey is higher up than a strike reaches (only a frenzy's player may be: {@link #preyNear}). */
    private boolean high(Prey prey) {
        return prey.feet().y() - entity.crawler().position().y() > GnawRules.HEIGHT;
    }

    /**
     * Whether eating {@code block} brings the player down ({@link GnawRules#bringsDown}): a block of the column under
     * their feet with nothing but blocks that fall over it up to them (sand, gravel, concrete powder).
     */
    private boolean bringsDown(long block, Prey prey) {
        int x = VoxelPos.x(block), z = VoxelPos.z(block);
        return x == (int) Math.floor(prey.feet().x()) && z == (int) Math.floor(prey.feet().z())
                && GnawRules.bringsDown(VoxelPos.y(block), (int) Math.floor(prey.feet().y() - 0.5),
                y -> level.getBlockState(new BlockPos(x, y, z)).getBlock() instanceof FallingBlock);
    }

    /**
     * The first solid block on the line from inside its bump (where a strike looks from) to where it aims at the player
     * ({@link #aim}: a frenzy's prey high over it has the ground eaten from under them).
     */
    private long blocking(Prey prey) {
        Crawler crawler = entity.crawler();
        Vec3 at = crawler.position();
        Vec3 from = at.add(crawler.normal().normalize().scale(0.75)); // as ContactZone's line of sight starts
        return GnawRules.firstSolid(runtime.liveView(), from, aim(prey), VoxelPos.containing(at));
    }

    // ---- the gnawing ----

    /** A new bite around the first block in its way; false (and it stops) if that is one it cannot eat. */
    private boolean startBite(long now, long block, Prey prey) {
        BlockPos first = pos(block);
        if (!eatable(first)) {
            stop(now, "a block it cannot eat in the way at " + first.toShortString());
            restUntil = now + BLOCKED_TICKS;
            return false;
        }
        boolean frenzy = entity.frenzy();
        double mass = entity.shownMass();
        List<Long> cells = GnawRules.bite(block, aim(prey), GnawRules.biteSize(mass, frenzy, random), frenzy, random,
                v -> runtime.liveView().isSolid(VoxelPos.x(v), VoxelPos.y(v), VoxelPos.z(v)) && eatable(pos(v)));
        for (int i = 0; i < cells.size(); i++) {
            BlockPos p = pos(cells.get(i));
            long need = Growth.gnawTicks(Math.max(1, Math.round(20 * GnawRules.blockSeconds(level.getBlockState(p)
                    .getDestroySpeed(level, p), mass, frenzy, random.nextDouble()))), runtime.growth());
            long from = now + (i == 0 ? 0 : Math.round(random.nextDouble() * GnawRules.LATE * need));
            bite.add(new Bitten(p, BREAKER - entity.instance() * 16 - i, from, from + need));
        }
        entity.crawler().face(VoxelPos.center(block).sub(entity.crawler().position()));
        return true;
    }

    /** A tick of the bite: knocks, crumbs and cracks as it goes; each block eaten once its time is up. */
    private void work(long now) {
        Vec3 at = entity.crawler().position();
        List<Bitten> working = new ArrayList<>();
        for (Iterator<Bitten> it = bite.iterator(); it.hasNext(); ) {
            Bitten b = it.next();
            if (level.getBlockState(b.pos).isAir() || !eatable(b.pos)) {
                showCrack(b, -1); // broken by somebody else meanwhile, or no more to be eaten (eatContainers off since)
                it.remove();
            } else if (now >= b.due) {
                showCrack(b, -1);
                it.remove();
                BlockState state = level.getBlockState(b.pos);
                eat(b.pos);
                eaten++;
                double seconds = (now - since) / 20.0;
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Tremor #%d eats %s at %d %d %d: %d blocks in %.1f s, "
                                + "%.2f a second", entity.instance(), BuiltInRegistries.BLOCK.getKey(state.getBlock())
                                .getPath(), b.pos.getX(), b.pos.getY(), b.pos.getZ(), eaten, seconds,
                        seconds > 0 ? eaten / seconds : 0));
            } else if (now >= b.from) {
                showCrack(b, (int) Math.min(9, (now - b.from) * 10 / Math.max(1, b.due - b.from)));
                working.add(b);
            }
        }
        if (now >= nextChew && !working.isEmpty()) {
            nextChew = now + CHEW_TICKS / 2 + random.nextInt(CHEW_TICKS + 1);
            BlockPos p = working.get(random.nextInt(working.size())).pos;
            BlockState state = level.getBlockState(p);
            level.playSound(null, p, state.getSoundType().getHitSound(), SoundSource.BLOCKS, 0.7f,
                    0.45f + random.nextFloat() * 0.2f);
            double x = p.getX() + 0.5, y = p.getY() + 0.5, z = p.getZ() + 0.5;
            Vec3 toward = new Vec3(at.x() - x, at.y() + 0.5 - y, at.z() - z).normalize().scale(0.55);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), x + toward.x(), y + toward.y(),
                    z + toward.z(), 3 + random.nextInt(4), 0.25, 0.25, 0.25, 0.05);
        }
    }

    /**
     * Eats the block at {@code pos}: a display of it takes its place at once, sags and tilts, then is drawn down into
     * the hill; what it held (and what falls off it) goes to the belly.
     */
    private void eat(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        List<ItemStack> into = new ArrayList<>();
        BlockEntity holds = level.getBlockEntity(pos);
        if (holds != null) {
            if (holds instanceof Container box) {
                for (int i = 0; i < box.getContainerSize(); i++) {
                    ItemStack stack = box.removeItemNoUpdate(i);
                    if (!stack.isEmpty()) {
                        into.add(stack);
                    }
                }
            }
            ItemStack pick = new ItemStack(Items.NETHERITE_PICKAXE);
            pick.enchant(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                    .getHolderOrThrow(Enchantments.SILK_TOUCH), 1);
            into.addAll(Block.getDrops(state, level, pos, holds, null, pick));
        }
        catching = into;
        try {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        } finally {
            catching = null;
        }
        if (!into.isEmpty()) {
            into.forEach(stack -> Belly.keep(level, stack, null));
            Tremor.LOGGER.info("Tremor #{} swallows into the belly {}", entity.instance(), into);
        }
        level.playSound(null, pos, state.getSoundType().getBreakSound(), SoundSource.BLOCKS, 0.9f,
                0.5f + random.nextFloat() * 0.15f);
        crumble(state, pos, 6);
        // Down into the hill: to the middle of the block its bump is in, a little off at random, slower from farther,
        // tilting about a level axis across the way it goes (now one way, now the other).
        Vec3 at = entity.crawler().position();
        float dx = (float) (at.x() - pos.getX() - 0.5 + (random.nextDouble() - 0.5) * 0.6);
        float dy = (float) (at.y() - pos.getY() - 0.5 - 0.3 * random.nextDouble());
        float dz = (float) (at.z() - pos.getZ() - 0.5 + (random.nextDouble() - 0.5) * 0.6);
        double across = Math.hypot(dx, dz);
        double turn = random.nextDouble() * 0.6 - 0.3;
        float ax = (float) (across < 1e-3 ? 1 : (-dz / across) * Math.cos(turn) - (dx / across) * Math.sin(turn));
        float az = (float) (across < 1e-3 ? 0 : (dx / across) * Math.cos(turn) - (dz / across) * Math.sin(turn));
        float sign = random.nextBoolean() ? 1 : -1;
        int slide = Math.min(30, 8 + (int) Math.round(2 * Math.sqrt(dx * dx + dy * dy + dz * dz)) + random.nextInt(6));
        drawn.add(new Drawn(PerchBuild.display(level, state, pos, 0, 0, 0), state, pos, dx, dy, dz, ax, az,
                sign * SAG_TILT * (1 + random.nextFloat()), 3 + random.nextInt(4), slide));
    }

    /** The displays of the blocks eaten: each sags and tilts, then goes down into the hill, crumbs falling off it. */
    private void tickDrawn() {
        for (Iterator<Drawn> it = drawn.iterator(); it.hasNext(); ) {
            Drawn d = it.next();
            d.ticks++;
            if (d.ticks == 1) {
                // It gives: sags a little toward the hill, tilting.
                PerchBuild.move(d.shown, d.dx * 0.06f, -SAG, d.dz * 0.06f, d.ax, d.az, d.tilt, 1, d.sag);
            } else if (d.ticks == d.sag + 2) {
                PerchBuild.move(d.shown, d.dx, d.dy, d.dz, d.ax, d.az,
                        d.tilt + Math.signum(d.tilt) * DRAWN_TILT * (0.4f + random.nextFloat() * 0.6f), SHRINK, d.slide);
                crumble(d.state, d.pos, 3);
            } else if (d.ticks == d.sag + 2 + d.slide / 2) {
                crumble(d.state, d.pos, 2);
            } else if (d.ticks > d.sag + d.slide + 3) {
                d.shown.discard();
                it.remove();
            }
        }
    }

    /** Crumbs of {@code state} off the block at {@code pos}: some flying, some falling (vanilla's falling dust). */
    private void crumble(BlockState state, BlockPos pos, int count) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.3, z = pos.getZ() + 0.5;
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), x, y + 0.2, z, count, 0.3, 0.3, 0.3,
                0.05);
        level.sendParticles(new BlockParticleOption(ParticleTypes.FALLING_DUST, state), x, y, z, count, 0.35, 0.2, 0.35,
                0);
    }

    /**
     * Whether it eats the block at {@code p} ({@link GnawRules#eatable}), where a crater would dig: inside the world
     * and its border, out of the spawn protection, in a loaded chunk.
     */
    private boolean eatable(BlockPos p) {
        return eatable(level, p);
    }

    /**
     * Whether a tremor may break the block at {@code p} by itself at all (a jukebox at its disc's end, a block that
     * sounded by itself, {@link Jukeboxes#crack}): the server lets it eat blocks ({@code eatBlocks}) and it is one it
     * would eat on its way.
     */
    static boolean breaks(ServerLevel level, BlockPos p) {
        return TremorConfig.COMMON.eatBlocks.get() && eatable(level, p);
    }

    private static boolean eatable(ServerLevel level, BlockPos p) {
        if (level.isOutsideBuildHeight(p.getY()) || !level.getWorldBorder().isWithinBounds(p)
                || level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4) == null) {
            return false;
        }
        int spawn = TremorConfig.spawnProtection(level);
        BlockPos s = level.getSharedSpawnPos();
        if (spawn > 0 && Math.max(Math.abs(p.getX() - s.getX()), Math.abs(p.getZ() - s.getZ())) <= spawn) {
            return false;
        }
        BlockState state = level.getBlockState(p);
        return GnawRules.eatable(state.isAir(), state.getDestroySpeed(level, p), state.is(TremorTags.PROTECTED),
                BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals(Tremor.MODID),
                state.hasBlockEntity(), TremorConfig.COMMON.eatContainers.get());
    }

    private static BlockPos pos(long voxel) {
        return new BlockPos(VoxelPos.x(voxel), VoxelPos.y(voxel), VoxelPos.z(voxel));
    }

    private void showCrack(Bitten b, int stage) {
        if (stage != b.crack) {
            level.destroyBlockProgress(b.breaker, b.pos, stage);
            b.crack = stage;
        }
    }

    private void clearBite() {
        for (Bitten b : bite) {
            showCrack(b, -1);
        }
        bite.clear();
    }

    private void stop(long now, String why) {
        clearBite();
        if (gnawing) {
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Tremor #%d stops gnawing: %s (%d blocks in %.1f s)",
                    entity.instance(), why, eaten, (now - since) / 20.0));
        }
        gnawing = false;
        still = 0;
    }
}
