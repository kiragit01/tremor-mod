package tremor.hearing;

import it.unimi.dsi.fastutil.objects.Object2DoubleOpenHashMap;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.neoforge.event.VanillaGameEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import tremor.awakening.AwakeningManager;
import tremor.config.TremorConfig;
import tremor.core.math.Vec3;
import tremor.debug.DebugParticles;
import tremor.entity.TremorEntity;
import tremor.entity.TremorManager;
import tremor.entity.TremorRuntime;
import tremor.hollow.level.HollowLevels;
import tremor.world.LevelVoxelView;

import java.util.List;
import java.util.Locale;

/**
 * Server-side sources of vibrations (SPEC 7.1, 7.4): vanilla game events ({@link VanillaGameEvent}, fired for server
 * levels only) and falls ({@link LivingFallEvent}); registered on the game bus by {@link tremor.Tremor}. Each becomes a
 * {@link Vibration} for the entity of the level ({@link TremorRuntime#hear}) and for the level's Awakening, with the
 * player behind it ({@link AwakeningManager#vibration}: who was heard last, the ring waves of steps in its zone, SPEC
 * 9), and in the hollow for the level played there ({@link HollowLevels#vibration}: noise that speeds up the closing,
 * lures that pause it). Nothing is computed for a source that is beyond the hearing distance of the level's entity (or
 * there is none), not in the zone of a running Awakening and not in the hollow while a level plays there. Server
 * thread only.
 * <p>
 * Loudness: the {@code hearing.loudness} config list per game event (events not listed are ignored), then by source
 * ({@code context.sourceEntity()}):
 * <ul>
 *   <li>a sneaking player's step or landing is silent (vanilla sculk ignores both), a sprinting player's step has
 *   {@code sprintStepLoudness};</li>
 *   <li>{@code hit_ground} is a landing only after a drop of {@value SoundRules#MIN_LANDING_DROP} blocks or more
 *   ({@link SoundRules#isLanding}): vanilla posts it after any drop, so also for every step down a stair or a slab,
 *   which is ignored (the walk is heard through its steps);</li>
 *   <li>steps of a mount ridden by a player and of any minecart have {@code mountStepLoudness} (vanilla emits a
 *   minecart's steps while it rolls on rails, every ~1.7 blocks);</li>
 *   <li>other living sources: times {@code mobLoudnessFactor} (0.6 by default: it hears mobs, more quietly than
 *   players, and they anger it less, {@code mobAngerFactor}), except explosions (creepers), which always count fully;</li>
 *   <li>projectiles and other non-living sources count fully, whoever threw them: decoys (SPEC 7.4);</li>
 *   <li>items: every entity emits {@code hit_ground} when it lands after falling; for an item that becomes
 *   {@code item_land} with {@code itemLandLoudness} plus up to 2 for a fast impact, and nothing below
 *   {@value SoundRules#MIN_ITEM_SPEED} blocks per tick (whatever {@code hit_ground} is set to); experience orbs are
 *   ignored;</li>
 *   <li>a fall with fall damage is {@code fall} with {@code fallLoudness} + height (sneaking does not soften it), and
 *   replaces the {@code hit_ground} of the same landing. One landing is one fall, keyed by the root vehicle: when a
 *   pig, strider, minecart or boat falls, vanilla forwards the fall to its riders, whose fall events are then dropped.
 *   Horses (also donkeys, mules, llamas, camels) fire no fall event at all ({@code AbstractHorse.causeFallDamage}
 *   hurts the riders directly), so their {@code hit_ground} after a drop longer than their safe fall distance is the
 *   fall;</li>
 *   <li>a heard explosion adds {@code explosionAngerBonus} anger on top;</li>
 *   <li>a goat horn blown ({@code instrument_play}) goes into the ground under whoever blows it; a bell rung
 *   ({@link LoudnessTable#BELL}: vanilla posts only a {@code block_change} at it), a note block's note and each second
 *   of a jukebox's disc ({@code jukebox_play}) go into what they stand on, whoever sounds them; a disc played to its end
 *   lets a tremor that came to it break the jukebox ({@link tremor.entity.Jukeboxes}); a block that sounds by itself
 *   (a redstone clock: its sound comes with nobody, and no player or villager is near) is broken by a tremor that
 *   reached nobody at it through its whole peak ({@link tremor.entity.Clocks});</li>
 *   <li>a lightning strike ({@code lightning_strike}) goes into the ground it hits, as a blast; every tremor within its
 *   hearing's reach hears it, and for a moment no step near it is heard ({@link Thunder}).</li>
 * </ul>
 * Footing ({@link Contact}): steps, landings and falls go into the ground under the source entity (a fall: under the
 * vehicle it rides; on leaves, {@code #tremor:rustling}, they rustle, louder than on stone, and the leaves they
 * rustle in do not damp them on their way, {@link Vibration#foliage}), a step on a ladder, vine
 * or scaffolding into what it climbs, a step in powder snow into the snow; events that carry a block state (placed or
 * broken block, a projectile hitting a block) into that block; an explosion into the better conductor of its centre
 * voxel and the one below; anything else through the source entity, or the block at the event position if there is
 * none.
 */
public final class VibrationListener {
    /** Sources this much beyond the hearing distance (from the event position) are dropped before anything else. */
    private static final double RANGE_MARGIN = 3;
    /** The game event of a step ({@link #walkingStepLoudness}). */
    private static final ResourceLocation STEP = ResourceLocation.withDefaultNamespace("step");
    /** A bell rung ({@link LoudnessTable#BELL}). */
    private static final ResourceLocation BELL = ResourceLocation.parse(LoudnessTable.BELL);

    private static List<? extends String> parsedFrom;
    private static Object2DoubleOpenHashMap<ResourceLocation> loudness = new Object2DoubleOpenHashMap<>();

    /** The last fall heard, by root vehicle. */
    private static final FallSlot LAST_FALL = new FallSlot();

    private VibrationListener() {
    }

    public static void onGameEvent(VanillaGameEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || tremor.TremorSwitch.off(level)) {
            return;
        }
        List<TremorRuntime> runtimes = TremorManager.runtimes(level);
        if (!hasEntity(runtimes) && !AwakeningManager.listens(level) && !HollowLevels.listens(level)
                && !tremor.entity.StalactiteCrawlers.listens(level) && !tremor.entity.Listeners.listens(level)
                && !tremor.lair.WorldLairs.listens(level) && !Echolocation.listens(level)) {
            return;
        }
        GameEvent.Context context = event.getContext();
        Entity cause = context.sourceEntity();
        if (cause != null && cause.isSpectator() || cause instanceof ExperienceOrb) {
            return;
        }
        GameEvent type = event.getVanillaEvent().value();
        net.minecraft.world.phys.Vec3 pos = event.getEventPosition();
        if (type == GameEvent.JUKEBOX_STOP_PLAY.value()) {
            tremor.entity.Jukeboxes.stopped(level, net.minecraft.core.BlockPos.containing(pos), runtimes);
            return;
        }
        // A bell rung: the game says only that its block changed (as for a cake bitten or a candle lit).
        boolean bell = type == GameEvent.BLOCK_CHANGE.value() && level.getBlockState(
                net.minecraft.core.BlockPos.containing(pos)).getBlock() instanceof net.minecraft.world.level.block.BellBlock;
        // Into what it stands on whoever sounds it (a note block played by hand, a bell rung by hand), not under them.
        boolean sounding = bell || type == GameEvent.NOTE_BLOCK_PLAY.value() || type == GameEvent.JUKEBOX_PLAY.value();
        boolean step = type == GameEvent.STEP.value();
        boolean landing = type == GameEvent.HIT_GROUND.value();
        boolean lightning = type == GameEvent.LIGHTNING_STRIKE.value();
        if (cause instanceof ItemEntity item) {
            if (landing) {
                itemLanded(level, runtimes, item, pos);
            }
            return;
        }
        String drop = null;
        if (landing && cause != null) {
            if (LAST_FALL.consume(cause.getRootVehicle().getId(), level.getGameTime())) {
                return; // heard as the fall
            }
            if (!SoundRules.isLanding(cause.fallDistance)) {
                return; // a step down: the walk is heard through its steps
            }
            if (cause instanceof AbstractHorse horse && SoundRules.isDamagingFall(horse.fallDistance,
                    horse.getAttributeValue(Attributes.SAFE_FALL_DISTANCE), 1)) {
                // No fall event for horses; the damage multiplier of the block it lands on is not known here.
                fall(level, runtimes, horse, horse.fallDistance);
                return;
            }
            drop = String.format(Locale.ROOT, "%.1f blocks", cause.fallDistance);
        }
        ResourceLocation id = bell ? BELL : key(event.getVanillaEvent());
        double base = id == null ? 0 : table().getDouble(id);
        if (lightning && base > 0) {
            Thunder.struck(level, pos.x, pos.z); // its thunder drowns the steps near it for a moment
        }
        if (!(base > 0) || !wanted(level, runtimes, pos)) {
            return;
        }
        // A block's own sound (a jukebox's has its own rule): by itself when it comes with nobody (a redstone clock).
        if ((sounding || type == GameEvent.BLOCK_OPEN.value() || type == GameEvent.BLOCK_CLOSE.value()
                || cause == null && !lightning && type != GameEvent.EXPLODE.value()
                && type != GameEvent.BLOCK_PLACE.value() && type != GameEvent.BLOCK_DESTROY.value())
                && type != GameEvent.JUKEBOX_PLAY.value()) {
            tremor.entity.Clocks.sounded(level, net.minecraft.core.BlockPos.containing(pos), cause);
        }
        TremorConfig.Common config = TremorConfig.COMMON;
        LevelVoxelView view = new LevelVoxelView(level);
        String name = name(id);
        if (type == GameEvent.EXPLODE.value() || lightning) {
            // A strike goes into the ground it hits, as a blast does; noticed even calm, as a lure is.
            Contact contact = Contact.ofBlast(view, pos);
            emit(level, runtimes, new Vibration(name, contact.point(), base, contact.footing(),
                    lightning ? RESONANCE_BONUS : (float) config.explosionAngerBonus.getAsDouble(), null), cause);
            return;
        }

        double loudness = base;
        if (cause instanceof net.minecraft.world.entity.projectile.Snowball
                && type == GameEvent.PROJECTILE_LAND.value()) {
            loudness *= SNOWBALL_SHARE; // a snowball is soft: it hardly knocks on the ground
        }
        String note = null;
        boolean ringing = cause instanceof LivingEntity living && living.hasEffect(tremor.effect.TremorEffects.RESONANCE);
        if (cause instanceof Player player) {
            if (step || landing) {
                boolean sneaking = player.isSteppingCarefully() || player.isCrouching();
                boolean sprinting = player.isSprinting();
                loudness = SoundRules.playerMovement(base, landing, sneaking && !ringing, sprinting,
                        config.sprintStepLoudness.getAsDouble());
                if (ringing) {
                    // Struck by a resonance arrow it rings with every step: even sneaking a little (the user).
                    loudness *= sneaking ? RINGING_SNEAK : RINGING_LOUDER;
                }
                note = sneaking ? "sneaking" : step && sprinting ? "sprinting" : null;
                note = ringing ? (note == null ? "ringing" : note + ", ringing") : note;
                if (muffled(player)) {
                    loudness *= config.muffledStepsFactor.getAsDouble();
                    note = note == null ? "muffled" : note + ", muffled";
                }
            }
        } else if (cause instanceof AbstractMinecart) {
            if (step) {
                loudness = config.mountStepLoudness.getAsDouble();
                note = "minecart";
            }
        } else if (cause != null && ridden(cause)) {
            if (step) {
                loudness = config.mountStepLoudness.getAsDouble();
                note = "mount";
            }
        } else if (cause instanceof LivingEntity) {
            loudness *= config.mobLoudnessFactor.getAsDouble() * (ringing ? RINGING_MOB : 1);
            note = "mob"; // louder when ringing, still a mob to whoever lets mobs be
            if (!(loudness > 0)) {
                return;
            }
        }

        Contact contact;
        if (cause != null && (step || landing)) {
            contact = Contact.ofEntity(view, cause, landing);
        } else if (sounding) {
            contact = Contact.ofSounding(view, pos);
        } else if (context.affectedState() != null || cause == null) {
            contact = Contact.ofBlock(view, pos, context.affectedState());
        } else {
            contact = Contact.ofEntity(view, cause, false);
        }
        emit(level, runtimes, new Vibration(name, contact.point(), loudness, contact.footing(), 0,
                join(join(note, drop), contact.note()), contact.rustling(), "mob".equals(note), ringing), cause,
                step && Thunder.deafens(level, pos.x, pos.z));
    }

    /**
     * Fired in {@code LivingEntity.causeFallDamage}, before the {@code hit_ground} of the same landing (on both sides);
     * for a rider also when its vehicle falls (forwarded by {@code Entity.causeFallDamage}), right after the vehicle's
     * own event if it has one.
     */
    public static void onLivingFall(LivingFallEvent event) {
        LivingEntity entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level) || entity.isSpectator() || tremor.TremorSwitch.off(level)) {
            return;
        }
        List<TremorRuntime> runtimes = TremorManager.runtimes(level);
        if (!hasEntity(runtimes) && !AwakeningManager.listens(level) && !HollowLevels.listens(level)
                && !tremor.entity.StalactiteCrawlers.listens(level) && !tremor.entity.Listeners.listens(level)
                && !tremor.lair.WorldLairs.listens(level) && !Echolocation.listens(level)) {
            return;
        }
        if (LAST_FALL.isMarked(entity.getRootVehicle().getId(), level.getGameTime())) {
            return; // a rider's share of a fall already heard
        }
        float distance = event.getDistance();
        if (!SoundRules.isDamagingFall(distance, entity.getAttributeValue(Attributes.SAFE_FALL_DISTANCE),
                event.getDamageMultiplier())) {
            return; // no fall damage: an ordinary landing
        }
        fall(level, runtimes, entity, distance);
    }

    /**
     * A fall with fall damage of {@code entity} or of the vehicle it rides: heard from the ground under the root
     * vehicle, and that landing is marked as heard.
     */
    private static void fall(ServerLevel level, List<TremorRuntime> runtimes, LivingEntity entity, float distance) {
        TremorConfig.Common config = TremorConfig.COMMON;
        double loudness = SoundRules.fall(config.fallLoudness.getAsDouble(), distance);
        String note = null;
        if (ridden(entity)) {
            note = "mount";
        } else if (!(entity instanceof Player)) {
            loudness *= config.mobLoudnessFactor.getAsDouble();
            note = "mob";
        }
        if (!(loudness > 0)) {
            return;
        }
        Entity root = entity.getRootVehicle();
        LAST_FALL.mark(root.getId(), level.getGameTime());
        if (!wanted(level, runtimes, root.position())) {
            return;
        }
        Contact contact = Contact.ofEntity(new LevelVoxelView(level), root, true);
        emit(level, runtimes, new Vibration("fall", contact.point(), loudness, contact.footing(), 0,
                join(join(note, String.format(Locale.ROOT, "%.1f blocks", distance)), contact.note()),
                contact.rustling(), "mob".equals(note)), entity);
    }

    /**
     * An item's {@code hit_ground}: posted inside {@code Entity.move} before the landing zeroes the vertical motion, so
     * the motion is still the impact speed.
     */
    private static void itemLanded(ServerLevel level, List<TremorRuntime> runtimes, ItemEntity item,
                                   net.minecraft.world.phys.Vec3 pos) {
        double speed = -item.getDeltaMovement().y;
        double loudness = SoundRules.itemLanding(TremorConfig.COMMON.itemLandLoudness.getAsDouble(), speed);
        if (!(loudness > 0) || !wanted(level, runtimes, pos)) {
            return;
        }
        Contact contact = Contact.ofEntity(new LevelVoxelView(level), item, true);
        emit(level, runtimes, new Vibration("item_land", contact.point(), loudness, contact.footing(), 0,
                join(String.format(Locale.ROOT, "%.2f b/t", speed), contact.note()), contact.rustling(), false), item);
    }

    /**
     * A player speaking in a voice chat ({@link Voices}), {@code loudness} as loud as their voice: like a step, it goes
     * into the ground under them; in the hollow it is noise like any other.
     */
    public static void spoke(net.minecraft.server.level.ServerPlayer player, double loudness, String note) {
        fromPlayer(player, "voice", loudness, note);
    }

    /**
     * Something {@code player} has on them is heard ({@code event}, {@code loudness} loud): like a step, it goes into
     * the ground under them. A voice ({@link #spoke}), a nearly full node carried ({@code tremor.entity.Traps}).
     */
    public static void fromPlayer(net.minecraft.server.level.ServerPlayer player, String event, double loudness,
                                  String note) {
        ServerLevel level = player.serverLevel();
        List<TremorRuntime> runtimes = TremorManager.runtimes(level);
        if (!(loudness > 0) || tremor.TremorSwitch.off(level) || !wanted(level, runtimes, player.position())) {
            return;
        }
        Contact contact = Contact.ofEntity(new LevelVoxelView(level), player, false);
        emit(level, runtimes, new Vibration(event, contact.point(), loudness, contact.footing(), 0,
                join(note, contact.note()), contact.rustling(), false), player);
    }

    /**
     * A resonance arrow's pulse into the block it struck, missing every small one
     * ({@code tremor.entity.ResonanceArrows}): {@code loudness} loud, as a block event there.
     */
    public static void resonance(ServerLevel level, net.minecraft.core.BlockPos pos, double loudness) {
        // A lure even a calm tremor notices however faint it comes (the user: sometimes nothing came).
        lure(level, pos, "resonance", loudness, "resonance arrow");
    }

    /**
     * A blow into the block at {@code pos} that is a lure, {@code loudness} loud, as a block event there, noticed even
     * calm: a resonance arrow's miss ({@link #resonance}), a thumper's strike ({@code tremor.block.ThumperBlock}).
     */
    public static void lure(ServerLevel level, net.minecraft.core.BlockPos pos, String event, double loudness,
                            String note) {
        if (tremor.TremorSwitch.off(level)) {
            return;
        }
        List<TremorRuntime> runtimes = TremorManager.runtimes(level);
        net.minecraft.world.phys.Vec3 at = net.minecraft.world.phys.Vec3.atCenterOf(pos);
        if (!wanted(level, runtimes, at)) {
            return;
        }
        Contact contact = Contact.ofBlock(new LevelVoxelView(level), at, null);
        emit(level, runtimes, new Vibration(event, contact.point(), loudness, contact.footing(), RESONANCE_BONUS, note),
                null);
    }

    /**
     * The vibration goes to every entity of the level (each within hearing distance evaluates it), unless the player
     * behind it ({@link #playerBehind}) is being taken by an Awakening (the user: a second tremor kept striking them),
     * then once to the level's Awakening, and in the hollow to the level of the hollow there
     * ({@link HollowLevels#vibration}: the player's noise, or a lure).
     *
     * @param cause what made it, or null
     */
    private static void emit(ServerLevel level, List<TremorRuntime> runtimes, Vibration vibration, Entity cause) {
        emit(level, runtimes, vibration, cause, false);
    }

    /**
     * {@link #emit(ServerLevel, List, Vibration, Entity)}; {@code drowned}: a step lost in a lightning strike's thunder
     * ({@link Thunder}), which no tremor, lair (nest, sleeper) or listener hears; an Awakening's zone, the hollow and
     * the stalactite crawlers still do.
     */
    private static void emit(ServerLevel level, List<TremorRuntime> runtimes, Vibration vibration, Entity cause,
                             boolean drowned) {
        Echolocation.vibration(level, vibration, cause);
        Player player = playerBehind(cause);
        boolean taken = player != null && AwakeningManager.taken(player);
        for (TremorRuntime runtime : drowned ? List.<TremorRuntime>of() : runtimes) {
            if (player != null && !taken && tremor.entity.Packs.ignores(runtime, player, vibration)) {
                continue; // another of its pack is after that player: it looks for its own
            }
            Perception perception = taken ? null : runtime.hear(vibration);
            TremorEntity entity = runtime.entity();
            if (perception != null && entity != null) {
                DebugParticles.hearing(level, vibration, perception);
                tremor.debug.DebugProbe.heard(player, vibration, perception);
                AwakeningManager.heard(level, entity, player, perception);
                if (player != null && perception.heard()) {
                    runtime.heardPlayer(player, vibration.source());
                    tremor.entity.Packs.heard(runtime, player, vibration);
                }
            }
        }
        AwakeningManager.vibration(level, vibration, player);
        HollowLevels.vibration(level, vibration, player);
        tremor.entity.StalactiteCrawlers.vibration(level, vibration,
                player instanceof net.minecraft.server.level.ServerPlayer p ? p : null);
        if (drowned) {
            return;
        }
        tremor.lair.WorldLairs.vibration(level, vibration,
                player instanceof net.minecraft.server.level.ServerPlayer p ? p : null);
        tremor.entity.Listeners.vibration(level, vibration,
                player instanceof net.minecraft.server.level.ServerPlayer p ? p : null);
    }

    /** The anger bonus of a resonance arrow's miss: noticed even calm. */
    static final float RESONANCE_BONUS = 4;
    /**
     * A creature struck by a resonance arrow rings ({@link tremor.effect.TremorEffects#RESONANCE}): a player's steps
     * sneaking come this loud of a plain step, its other steps this much louder; a mob this much louder.
     */
    static final double RINGING_SNEAK = 0.5;
    static final double RINGING_LOUDER = 1.5;
    static final double RINGING_MOB = 2.5;

    private static boolean hasEntity(List<TremorRuntime> runtimes) {
        return !runtimes.isEmpty();
    }

    /**
     * Whether a source at {@code pos} concerns anybody: an entity of the level, if the source is within its hearing
     * distance (plus a margin), the level's Awakening, if the source lies in its zone
     * ({@link AwakeningManager#listens(ServerLevel, double, double)}), or a level of the hollow playing there
     * ({@link HollowLevels#listens}: the whole hollow listens), or a stalactite crawler within its hearing range.
     */
    private static boolean wanted(ServerLevel level, List<TremorRuntime> runtimes, net.minecraft.world.phys.Vec3 pos) {
        double range = TremorConfig.COMMON.hearingMaxDistance.getAsDouble() + RANGE_MARGIN;
        for (TremorRuntime runtime : runtimes) {
            TremorEntity entity = runtime.entity();
            Vec3 c = entity == null ? null : entity.crawler().position();
            if (c != null && pos.distanceToSqr(c.x(), c.y(), c.z()) <= range * range) {
                return true;
            }
        }
        return AwakeningManager.listens(level, pos.x, pos.z) || HollowLevels.listens(level)
                || tremor.entity.StalactiteCrawlers.wants(level, pos) || tremor.entity.Listeners.wants(level, pos)
                || tremor.lair.WorldLairs.wants(level, pos) || Echolocation.listens(level);
    }

    /**
     * The player behind a vibration of {@code cause}: the player itself, or a player riding it or riding with it (a
     * mount, a minecart, a boat); null for anything else (mobs, items, projectiles, explosions) and for no cause.
     */
    private static Player playerBehind(Entity cause) {
        if (cause == null) {
            return null;
        }
        if (cause instanceof Player player) {
            return player;
        }
        for (Entity passenger : cause.getRootVehicle().getIndirectPassengers()) {
            if (passenger instanceof Player player) {
                return player;
            }
        }
        return null;
    }

    /**
     * Loudness of a walking step in the config ({@code minecraft:step} of {@code hearing.loudness}; 0 if steps are
     * not heard): the measure of the Awakening's step ripples (SPEC 9).
     */
    public static double walkingStepLoudness() {
        return table().getDouble(STEP);
    }

    /** A vehicle or mount with a player on board. */
    private static boolean ridden(Entity entity) {
        return entity.hasPassenger(passenger -> passenger instanceof Player);
    }

    /**
     * Event id to loudness, parsed again whenever the config list changes; the defaults of an older version, never
     * changed, are replaced with the new ones in the config file too.
     */
    private static Object2DoubleOpenHashMap<ResourceLocation> table() {
        List<? extends String> entries = TremorConfig.COMMON.loudness.get();
        if (entries != parsedFrom && LoudnessTable.outdated(entries)) {
            TremorConfig.COMMON.loudness.set(LoudnessTable.DEFAULTS);
            TremorConfig.COMMON.loudness.save();
            entries = TremorConfig.COMMON.loudness.get();
        }
        if (entries != parsedFrom) {
            Object2DoubleOpenHashMap<ResourceLocation> table = new Object2DoubleOpenHashMap<>();
            LoudnessTable.parse(entries).forEach((id, value) -> {
                ResourceLocation location = ResourceLocation.tryParse(id);
                if (location != null) {
                    table.put(location, value.doubleValue());
                }
            });
            loudness = table;
            parsedFrom = entries;
        }
        return loudness;
    }

    private static ResourceLocation key(Holder<GameEvent> event) {
        if (event instanceof Holder.Reference<GameEvent> reference) {
            return reference.key().location();
        }
        return event.unwrapKey().map(ResourceKey::location).orElse(null);
    }

    /** The path for the minecraft namespace, else the full id. */
    private static String name(ResourceLocation id) {
        return ResourceLocation.DEFAULT_NAMESPACE.equals(id.getNamespace()) ? id.getPath() : id.toString();
    }

    private static String join(String a, String b) {
        return a == null ? b : b == null ? a : a + ", " + b;
    }

    /** Share of a projectile's landing loudness a snowball makes (it is soft). */
    static final double SNOWBALL_SHARE = 0.4;

    /** The enchantment that muffles the steps of whoever wears it on the feet (SPEC 15, stage 5). */
    public static final ResourceKey<Enchantment> MUFFLED_STEPS = ResourceKey.create(Registries.ENCHANTMENT,
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "muffled_steps"));

    /** Whether {@code player}'s boots have {@link #MUFFLED_STEPS}: its steps and landings are much quieter. */
    static boolean muffled(Player player) {
        Holder<Enchantment> holder = player.level().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(MUFFLED_STEPS).orElse(null);
        return holder != null
                && EnchantmentHelper.getItemEnchantmentLevel(holder, player.getItemBySlot(EquipmentSlot.FEET)) > 0;
    }
}
