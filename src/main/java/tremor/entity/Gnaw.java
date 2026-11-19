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
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import tremor.Tremor;
import tremor.awakening.AwakeningManager;
import tremor.config.TremorConfig;
import tremor.core.behavior.Stage;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;
import tremor.core.motion.Crawler;
import tremor.world.TremorTags;

/**
 * A tremor eats its way to its prey (the owner, 2026-11-17: walled in on all sides, a player beat it). Hunting (or
 * seeking, or in a frenzy), its bump standing still within {@link GnawRules#range} of the player it heard last (in a
 * frenzy, the frenzy's player), with a block between its bump and the player's body, it gnaws through: the first
 * block on the line from its bump to them cracks as a player's digging cracks it, with the block's own knocks and
 * crumbs, for a time by its hardness ({@link GnawRules#blockSeconds}: a box of cobblestone holds one tremor a good
 * while, a heavier one less, a frenzy little), and is drawn down into its hill, with a few more around it at random
 * (the hole ragged; {@link GnawRules#extras}); then the next one on the line. Once nothing stands between, it goes
 * for the player: the way in is open. While it gnaws its brain waits and its anger holds: walls delay, they do not
 * save; after {@value #MAX_TICKS} ticks it gives up for a while (a player walling up anew as fast as it eats). A
 * player high over a frenzy has the ground under their feet eaten. Never a block a player cannot break (bedrock,
 * barriers, portal frames: unbreakable or {@code #tremor:protected}), nor the mod's own, nor where a crater would not
 * dig (the spawn protection, outside the world border); a container's contents, the container as silk touch takes
 * it, and whatever falls off what it eats go to the {@link Belly}. Not saved; server thread only.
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
    /** It knocks at the block it gnaws every this many ticks, give or take a few. */
    static final int CHEW_TICKS = 8;
    /** It gives up after gnawing this long (ticks)... */
    static final int MAX_TICKS = 3600;
    /** ...and gnaws nothing again for this long; nor after finding a block it cannot eat in the way. */
    static final int REST_TICKS = 600;
    static final int BLOCKED_TICKS = 200;
    /** Through, it goes for the player for this long (ticks), sent again every {@value #APPROACH_EVERY}. */
    static final int APPROACH_TICKS = 200;
    static final int APPROACH_EVERY = 20;
    /** A block eaten shrinks to this on its way down into the hill. */
    static final float SHRINK = 0.3f;
    /** Cracks on the clients are keyed by a breaker: one per tremor, far from any entity's id. */
    private static final int BREAKER = -0x7A000000;

    /** What falls off a block while it is eaten (a torch on it, a door's other half), caught for the belly. */
    private static List<ItemStack> catching;

    private final TremorRuntime runtime;
    private final ServerLevel level;
    private final TremorEntity entity;
    private final Random random = new Random();
    private UUID prey;
    private Vec3 heardWhere;
    private long heardAt = Long.MIN_VALUE;
    /** Ticks its bump has stood with the prey near and something between. */
    private int still;
    private boolean gnawing;
    /**
     * Going up to the wall it will gnaw (to {@link #approachTo}), or through, in for the player (null): its brain still
     * waiting (it would go after an old sound, or roam).
     */
    private boolean approaching;
    private Vec3 approachTo;
    private long since;
    private int eaten;
    /** The block it works on now, the ticks it has worked and needs, the crack shown. */
    private BlockPos target;
    private int worked, need, crack = -1, nextChew;
    /** Game time before which it gnaws nothing; and until which it goes for the player it got through to. */
    private long restUntil = Long.MIN_VALUE, approachUntil = Long.MIN_VALUE, nextApproach;
    /** Blocks eaten on their way down into the hill: their displays. */
    private final List<Drawn> drawn = new ArrayList<>();

    private static final class Drawn {
        final Display.BlockDisplay shown;
        final float dx, dy, dz;
        final int delay, slide;
        int ticks;

        Drawn(Display.BlockDisplay shown, float dx, float dy, float dz, int delay, int slide) {
            this.shown = shown;
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
            this.delay = delay;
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
        prey = player;
        heardWhere = at;
        heardAt = now;
    }

    /** Whether it gnaws now, or goes in for the player it got through to: its brain waits, its anger holds. */
    boolean holds() {
        return gnawing || approaching;
    }

    /**
     * After the move, every tick: starts, goes on with or ends the gnawing ({@code held}: something else holds the
     * bump, building under the ground, lying in wait, the ritual); the blocks eaten sink on.
     */
    void tick(long now, Stage stage, boolean held) {
        if (!drawn.isEmpty()) {
            tickDrawn();
        }
        ServerPlayer player = held ? null : preyNear(now, stage);
        long block = player == null ? GnawRules.NONE : blocking(player);
        if (block == GnawRules.NONE) {
            if (gnawing && player != null) {
                approachUntil = now + APPROACH_TICKS; // through: nothing between it and them now
                approachTo = null;
                nextApproach = now + 2; // once the graph has the hole
                stop(now, "through to " + player.getGameProfile().getName());
            } else if (gnawing) {
                stop(now, "the prey is gone or out of reach");
            } else if (approachTo != null) {
                approachUntil = Long.MIN_VALUE; // nothing between any more: the brain goes on
                approachTo = null;
            }
            still = 0;
        }
        approaching = player != null && now < approachUntil && !gnawing && !entity.frenzy();
        if (approaching && now >= nextApproach) {
            nextApproach = now + APPROACH_EVERY;
            runtime.brainGo(entity, approachTo != null ? approachTo
                    : new Vec3(player.getX(), player.getY(), player.getZ()), TremorEntity.TargetKind.ROAM, 0, false);
        }
        if (block == GnawRules.NONE) {
            return;
        }
        if (!gnawing) {
            still = entity.crawler().speed() < STILL_SPEED ? still + 1 : 0;
            if (still < (entity.frenzy() ? FRENZY_SETTLE_TICKS : SETTLE_TICKS)) {
                return;
            }
            Vec3 at = entity.crawler().position();
            if (Math.hypot(player.getX() - at.x(), player.getZ() - at.z()) > GnawRules.range(entity.frenzy())) {
                // Too far to gnaw from: first up to the wall, beside the block in the way on its side.
                still = 0;
                Vec3 c = VoxelPos.center(block);
                double dx = at.x() - c.x(), dz = at.z() - c.z(), d = Math.max(1e-6, Math.hypot(dx, dz));
                approachTo = new Vec3(c.x() + dx / d * 1.2, c.y(), c.z() + dz / d * 1.2);
                approachUntil = now + APPROACH_TICKS;
                nextApproach = now;
                return;
            }
            gnawing = true;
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
                    player.getGameProfile().getName(), Math.sqrt(player.distanceToSqr(entity.crawler().position().x(),
                            entity.crawler().position().y(), entity.crawler().position().z()))));
        }
        if (now - since > MAX_TICKS) {
            stop(now, "it gave up");
            restUntil = now + REST_TICKS;
            return;
        }
        BlockPos at = BlockPos.of(BlockPos.asLong(VoxelPos.x(block), VoxelPos.y(block), VoxelPos.z(block)));
        if (!at.equals(target)) {
            if (!eatable(at)) {
                stop(now, "a block it cannot eat in the way at " + at.toShortString());
                restUntil = now + BLOCKED_TICKS;
                return;
            }
            showCrack(-1);
            target = at;
            worked = 0;
            nextChew = 1 + random.nextInt(CHEW_TICKS);
            need = Math.max(1, (int) Math.round(20 * GnawRules.blockSeconds(level.getBlockState(at)
                    .getDestroySpeed(level, at), entity.shownMass(), entity.frenzy(), random.nextDouble())));
        }
        work(now);
    }

    /** The entity is gone: what is on its way down goes, the crack with it. */
    void discard() {
        showCrack(-1);
        for (Drawn d : drawn) {
            d.shown.discard();
        }
        drawn.clear();
        gnawing = approaching = false;
        target = null;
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
     * The player it gnaws toward, if any now: heard lately (a frenzy's own), who can be taken, near enough.
     */
    private ServerPlayer preyNear(long now, Stage stage) {
        boolean frenzy = entity.frenzy();
        Crawler crawler = entity.crawler();
        if (entity.leaving() || entity.absorbed() || crawler.diving() || now < restUntil
                || !frenzy && (stage != Stage.HUNTING && stage != Stage.AWAKENING || !entity.aiEnabled()
                || entity.targetKind() == TremorEntity.TargetKind.MANUAL)) {
            return null;
        }
        // At them already, it keeps feeling where they are (a player gone quiet in there is not forgotten).
        UUID id = frenzy ? Frenzy.playerOf(level, entity)
                : gnawing || now < approachUntil || now - heardAt <= RECENT_TICKS ? prey : null;
        ServerPlayer player = id == null ? null : level.getServer().getPlayerList().getPlayer(id);
        if (player == null || player.level() != level || !AwakeningManager.takeable(player)
                || !frenzy && !gnawing && now >= approachUntil && heardWhere != null
                && heardWhere.distance(new Vec3(player.getX(), player.getY(), player.getZ())) > MOVED) {
            return null; // got quietly away from where it heard them: it does not know where they are
        }
        Vec3 at = crawler.position();
        double up = player.getY() - at.y();
        return Math.hypot(player.getX() - at.x(), player.getZ() - at.z()) <= Math.max(GnawRules.SEEK,
                GnawRules.range(frenzy)) && up <= GnawRules.height(frenzy) && up >= -GnawRules.HEIGHT ? player : null;
    }

    /**
     * The first solid block on the line from inside its bump (where a strike looks from) to the player's body; to the
     * block under their feet for a player higher up than a strike reaches (a frenzy's: it eats the ground from under
     * them).
     */
    private long blocking(ServerPlayer player) {
        Crawler crawler = entity.crawler();
        Vec3 at = crawler.position();
        Vec3 from = at.add(crawler.normal().normalize().scale(0.75)); // as ContactZone's line of sight starts
        boolean high = player.getY() - at.y() > GnawRules.HEIGHT;
        Vec3 to = new Vec3(player.getX(), high ? player.getY() - 0.5 : player.getY() + player.getBbHeight() / 2,
                player.getZ());
        return GnawRules.firstSolid(runtime.liveView(), from, to, VoxelPos.containing(at));
    }

    // ---- the gnawing ----

    /** A tick of work on the block: knocks, crumbs and cracks as it goes; eaten once its time is up. */
    private void work(long now) {
        worked++;
        BlockState state = level.getBlockState(target);
        if (worked >= nextChew) {
            nextChew = worked + CHEW_TICKS / 2 + random.nextInt(CHEW_TICKS);
            level.playSound(null, target, state.getSoundType().getHitSound(), SoundSource.BLOCKS, 0.7f,
                    0.45f + random.nextFloat() * 0.2f);
            Vec3 at = entity.crawler().position();
            double x = target.getX() + 0.5, y = target.getY() + 0.5, z = target.getZ() + 0.5;
            Vec3 toward = new Vec3(at.x() - x, at.y() + 0.5 - y, at.z() - z).normalize().scale(0.55);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), x + toward.x(), y + toward.y(),
                    z + toward.z(), 4, 0.2, 0.2, 0.2, 0.05);
        }
        showCrack(Math.min(9, worked * 10 / need));
        if (worked < need) {
            return;
        }
        showCrack(-1);
        boolean frenzy = entity.frenzy();
        BlockPos first = target;
        target = null;
        int more = 0;
        eat(first, 1);
        int[][] around = GnawRules.around(frenzy);
        for (int k = GnawRules.extras(entity.shownMass(), frenzy, random); k > 0; k--) {
            int[] d = around[random.nextInt(around.length)];
            BlockPos p = first.offset(d[0], d[1], d[2]);
            if (runtime.liveView().isSolid(p.getX(), p.getY(), p.getZ()) && eatable(p)) {
                eat(p, 2 + random.nextInt(6)); // one after the other, never in a beat
                more++;
            }
        }
        eaten += 1 + more;
        double seconds = (now - since) / 20.0;
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Tremor #%d eats %s at %d %d %d%s: %d blocks in %.1f s, %.2f a "
                        + "second", entity.instance(), BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath(),
                first.getX(), first.getY(), first.getZ(), more > 0 ? " and " + more + " around it" : "", eaten, seconds,
                seconds > 0 ? eaten / seconds : 0));
    }

    /**
     * Eats the block at {@code pos}: it is gone at once, drawn down into the hill as a display of it that starts to move
     * {@code delay} ticks later; what it held (and what falls off it) goes to the belly.
     */
    private void eat(BlockPos pos, int delay) {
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
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), pos.getX() + 0.5, pos.getY() + 0.5,
                pos.getZ() + 0.5, 10, 0.3, 0.3, 0.3, 0.05);
        // Down into the hill: to the middle of the block its bump is in, a little off at random, slower from farther.
        Vec3 at = entity.crawler().position();
        float dx = (float) (at.x() - pos.getX() - 0.5 + (random.nextDouble() - 0.5) * 0.6);
        float dy = (float) (at.y() - pos.getY() - 0.5 - 0.3 * random.nextDouble());
        float dz = (float) (at.z() - pos.getZ() - 0.5 + (random.nextDouble() - 0.5) * 0.6);
        int slide = Math.min(30, 6 + (int) Math.round(2 * Math.sqrt(dx * dx + dy * dy + dz * dz)) + random.nextInt(5));
        drawn.add(new Drawn(PerchBuild.display(level, state, pos, 0, 0, 0), dx, dy, dz, delay, slide));
    }

    private void tickDrawn() {
        for (Iterator<Drawn> it = drawn.iterator(); it.hasNext(); ) {
            Drawn d = it.next();
            d.ticks++;
            if (d.ticks == d.delay) {
                PerchBuild.slide(d.shown, d.dx, d.dy, d.dz, SHRINK, d.slide);
            } else if (d.ticks > d.delay + d.slide + 1) {
                d.shown.discard();
                it.remove();
            }
        }
    }

    /**
     * Whether it eats the block at {@code p} ({@link GnawRules#eatable}), where a crater would dig: inside the world
     * and its border, out of the spawn protection, in a loaded chunk.
     */
    private boolean eatable(BlockPos p) {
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
                BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals(Tremor.MODID));
    }

    private void showCrack(int stage) {
        if (stage != crack && target != null) {
            level.destroyBlockProgress(BREAKER - entity.instance(), target, stage);
        }
        crack = stage;
    }

    private void stop(long now, String why) {
        showCrack(-1);
        if (gnawing) {
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Tremor #%d stops gnawing: %s (%d blocks in %.1f s)",
                    entity.instance(), why, eaten, (now - since) / 20.0));
        }
        gnawing = false;
        target = null;
        still = 0;
    }
}
