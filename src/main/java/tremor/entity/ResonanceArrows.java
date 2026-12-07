package tremor.entity;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.core.math.Vec3;
import tremor.core.shape.BumpParams;
import tremor.effect.TremorEffects;
import tremor.hearing.VibrationListener;
import tremor.sound.TremorSounds;
import tremor.network.TremorShapePayload;
import tremor.network.TremorStatePayload;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The resonance arrows in flight and where they strike (1.4.0, the user's idea; the item is
 * {@link tremor.item.ResonanceArrowItem}). Flying, one rings: small rings of light around it. Where it strikes it bursts
 * into a pulse, a small ring of copies running out over the surface it struck, and is gone: every listener's signal within {@value #SIGNAL_RADIUS} blocks is soaked up (the user: a
 * running signal is too small to hit, the pulse has a reach), every listener and stalactite crawler within
 * {@value #CREATURE_RADIUS} dissolves (bigger and still, a smaller reach), every small one of a lair within
 * {@value tremor.lair.MiniTremor#RESONANCE_REACH} bursts, under the ground too (the owner: an area strike that kills
 * several at once; {@link tremor.lair.MiniTremor#resonate}). One that struck a block and none of them
 * rings through the ground there, {@value #LOUDNESS} loud: it may bring the tremor (a miss is a risk, or a lure). The
 * tremor itself it does not touch.
 */
public final class ResonanceArrows {
    /** An arrow of this tag is a resonance arrow (the tag is saved with it). */
    public static final String TAG = "tremor_resonance";
    static final double SIGNAL_RADIUS = 4;
    static final double CREATURE_RADIUS = 2.2;
    /**
     * How loud a miss rings through the ground (the owner, 2026-12-07: «Я думал сделать её громче», «можно чтоб от
     * стрелы звук был 18 даже»): a door is 14, an explosion 20; was 10. How much it draws a grown tremor:
     * {@code Growth.RESONANCE_DRAW}.
     */
    static final double LOUDNESS = 18;
    private static final DustParticleOptions LIGHT = new DustParticleOptions(new Vector3f(0.72f, 0.45f, 1.0f), 0.9f);

    private static final Map<ServerLevel, Set<AbstractArrow>> FLYING = new HashMap<>();

    private ResonanceArrows() {
    }

    /** Marks {@code arrow} as a resonance arrow; returns it. */
    public static <T extends AbstractArrow> T mark(T arrow) {
        arrow.addTag(TAG);
        return arrow;
    }

    static boolean marked(Entity entity) {
        return entity instanceof AbstractArrow && entity.getTags().contains(TAG);
    }

    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && marked(event.getEntity())) {
            FLYING.computeIfAbsent(level, l -> new HashSet<>()).add((AbstractArrow) event.getEntity());
            Entity arrow = event.getEntity();
            level.playSound(null, arrow.getX(), arrow.getY(), arrow.getZ(), TremorSounds.RESONANCE_FLIGHT.get(),
                    SoundSource.PLAYERS, 0.9f, 0.95f + level.getRandom().nextFloat() * 0.1f);
        }
    }

    /** Rings around every resonance arrow in flight. */
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        tickPulses(level);
        Set<AbstractArrow> flying = FLYING.get(level);
        if (flying == null || flying.isEmpty()) {
            return;
        }
        flying.removeIf(Entity::isRemoved);
        for (AbstractArrow arrow : java.util.List.copyOf(flying)) {
            // Through the heart of a main nest's ajar tulip (drawn, not a block or a mob: no hit of the game's own), its
            // flight of this tick from where it was.
            net.minecraft.world.phys.Vec3 heart = tremor.lair.MainNests.arrow(level,
                    new net.minecraft.world.phys.Vec3(arrow.xo, arrow.yo, arrow.zo), arrow.position());
            if (heart != null) {
                burst(level, arrow, heart);
            }
        }
        flying.removeIf(Entity::isRemoved);
        if (level.getGameTime() % 2 != 0) {
            return;
        }
        for (AbstractArrow arrow : flying) {
            net.minecraft.world.phys.Vec3 v = arrow.getDeltaMovement();
            if (v.lengthSqr() > 1e-4) {
                ring(level, arrow.position(), new Vec3(v.x, v.y, v.z), 0.35, 6);
            }
            if (v.lengthSqr() > 0.04 && level.getGameTime() % 10 == 0) {
                level.playSound(null, arrow.getX(), arrow.getY(), arrow.getZ(), TremorSounds.RESONANCE_FLIGHT.get(),
                        SoundSource.PLAYERS, 0.35f, 0.9f + level.getRandom().nextFloat() * 0.2f); // it rings on as it goes
            }
        }
    }

    /** Where a resonance arrow strikes: the pulse (see the class). */
    public static void onImpact(ProjectileImpactEvent event) {
        Projectile projectile = event.getProjectile();
        if (!(projectile.level() instanceof ServerLevel level) || !marked(projectile)) {
            return;
        }
        HitResult hit = event.getRayTraceResult();
        net.minecraft.world.phys.Vec3 at = hit.getLocation();
        net.minecraft.world.phys.Vec3 heart = tremor.lair.MainNests.arrow(level, projectile.position(), at);
        if (heart != null) { // a main nest's heart before what it hit
            burst(level, projectile, heart);
            event.setCanceled(true);
            return;
        }
        Vec3 where = new Vec3(at.x, at.y, at.z);
        boolean struck = Listeners.resonate(level, where, SIGNAL_RADIUS, CREATURE_RADIUS)
                | StalactiteCrawlers.resonate(level, where, CREATURE_RADIUS)
                | tremor.lair.MiniTremor.resonate(level, at);
        // The pulse runs out over the surface struck as a small ring of copies (the user), not of light.
        if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK) {
            net.minecraft.core.BlockPos b = block.getBlockPos();
            net.minecraft.core.Vec3i n = block.getDirection().getNormal();
            pulse(level, new Vec3(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5), new Vec3(n.getX(), n.getY(), n.getZ()));
        } else {
            net.minecraft.core.BlockPos b = net.minecraft.core.BlockPos.containing(at.x, at.y - 0.5, at.z);
            pulse(level, new Vec3(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5), Vec3.UNIT_Y);
        }
        // Each its own sound (the user: to tell a sound soaked up from one the tremor hears): the pulse swallowing a
        // signal or the small ones; a miss into a block, ringing on into the ground; an entity struck.
        float pitch = 0.95f + level.getRandom().nextFloat() * 0.1f;
        if (struck) {
            level.playSound(null, at.x, at.y, at.z, TremorSounds.RESONANCE_SOAK.get(), SoundSource.PLAYERS, 1.6f, pitch);
        } else {
            level.playSound(null, at.x, at.y, at.z, TremorSounds.RESONANCE_HIT.get(), SoundSource.PLAYERS, 1.6f, pitch);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 0.6f);
            if (hit.getType() == HitResult.Type.BLOCK) {
                level.playSound(null, at.x, at.y, at.z, TremorSounds.RESONANCE_GROUND.get(), SoundSource.PLAYERS, 1.4f,
                        pitch);
            }
        }
        if (hit instanceof net.minecraft.world.phys.EntityHitResult struckEntity
                && struckEntity.getEntity() instanceof net.minecraft.world.entity.LivingEntity living) {
            // A small concussion of sound: the ears ring, every sound goes detuned for a while (the user).
            living.addEffect(new net.minecraft.world.effect.MobEffectInstance(TremorEffects.RESONANCE,
                    TremorEffects.RESONANCE_TICKS));
        }
        if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult block) {
            if (!struck) {
                VibrationListener.resonance(level, block.getBlockPos(), LOUDNESS); // a miss rings through the ground
            }
            projectile.discard(); // it is spent in the pulse
            event.setCanceled(true);
        }
        Tremor.LOGGER.info("A resonance arrow strikes at {} in {}: {}", String.format(java.util.Locale.ROOT,
                "%.1f %.1f %.1f", at.x, at.y, at.z), level.dimension().location(),
                struck ? "it struck the small ones" : hit.getType() == HitResult.Type.BLOCK ? "a miss rings through the ground"
                        : "an entity");
    }

    /**
     * A resonance arrow bursts on a main nest's heart at {@code at} ({@code tremor.lair.MainNests#arrow}): its pulse as
     * anywhere (the small ones round it burst, its ring over the floor under it), its sound, and it is gone.
     */
    private static void burst(ServerLevel level, Projectile projectile, net.minecraft.world.phys.Vec3 at) {
        boolean struck = Listeners.resonate(level, new Vec3(at.x, at.y, at.z), SIGNAL_RADIUS, CREATURE_RADIUS)
                | StalactiteCrawlers.resonate(level, new Vec3(at.x, at.y, at.z), CREATURE_RADIUS)
                | tremor.lair.MiniTremor.resonate(level, at);
        net.minecraft.core.BlockPos b = net.minecraft.core.BlockPos.containing(at.x, at.y - 1, at.z);
        pulse(level, new Vec3(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5), Vec3.UNIT_Y);
        float pitch = 0.95f + level.getRandom().nextFloat() * 0.1f;
        level.playSound(null, at.x, at.y, at.z, struck ? TremorSounds.RESONANCE_SOAK.get() : TremorSounds.RESONANCE_HIT.get(),
                SoundSource.PLAYERS, 1.6f, pitch);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0f, 0.6f);
        projectile.discard();
        Tremor.LOGGER.info("A resonance arrow bursts on a main nest's heart at {}", String.format(java.util.Locale.ROOT,
                "%.1f %.1f %.1f", at.x, at.y, at.z));
    }

    /** Drawing a bow (or loading a crossbow) with a resonance arrow on it: its head starts to ring. */
    public static void onUseItem(net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof net.minecraft.world.entity.player.Player player
                && player.level() instanceof ServerLevel level
                && event.getItem().getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem
                && player.getProjectile(event.getItem()).is(tremor.item.TremorItems.RESONANCE_ARROW.get())) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), TremorSounds.RESONANCE_DRAW.get(),
                    SoundSource.PLAYERS, 0.6f, 0.95f + level.getRandom().nextFloat() * 0.1f);
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        FLYING.clear();
        PULSES.clear();
    }

    // ---- the pulse: a small ring of copies over the surface struck ----

    /** A pulse's bump is too low to be drawn: only its ring is (as high as a full ripple). */
    private static final double PULSE_HEIGHT = 0.02;
    /** It lasts this long (ticks): the ring, and a little slack. */
    static final int PULSE_TICKS = 28;
    private static final Map<ServerLevel, java.util.List<Pulse>> PULSES = new HashMap<>();

    private static final class Pulse {
        final int instance;
        final Vec3 center;
        final Vec3 normal;
        final int lasts;
        int ticks;
        /** The players told its shape: one who comes within range later is told it with its next state (review-core). */
        final java.util.Set<java.util.UUID> told = new java.util.HashSet<>();

        Pulse(Vec3 center, Vec3 normal, boolean call) {
            this.instance = call ? MinorIds.nextCall() : MinorIds.nextPulse();
            this.center = center;
            this.normal = normal;
            this.lasts = call ? (int) Math.ceil(tremor.core.shape.RippleParams.call().duration() * 20) : PULSE_TICKS;
        }
    }

    /**
     * A pulse at the voxel {@code center} of the surface struck, its face {@code normal}; also the ground trembling
     * under a player at a sign of the young tremor ({@code tremor.spawn.NaturalSpawner}).
     */
    public static void pulse(ServerLevel level, Vec3 center, Vec3 normal) {
        pulse(level, center, normal, false);
    }

    /** The wide slow ring of a tremor's call ({@link Summons}) from {@code center}, as a pulse is sent. */
    static void callRing(ServerLevel level, Vec3 center, Vec3 normal) {
        pulse(level, center, normal, true);
    }

    private static void pulse(ServerLevel level, Vec3 center, Vec3 normal, boolean call) {
        Pulse p = new Pulse(center, normal, call);
        PULSES.computeIfAbsent(level, l -> new java.util.ArrayList<>()).add(p);
        sendPulse(level, p);
    }

    private static void tickPulses(ServerLevel level) {
        java.util.List<Pulse> pulses = PULSES.get(level);
        if (pulses == null || pulses.isEmpty()) {
            return;
        }
        pulses.removeIf(p -> {
            p.ticks++;
            if (p.ticks >= p.lasts) {
                PacketDistributor.sendToPlayersInDimension(level, TremorStatePayload.absent(p.instance, level.getGameTime()));
                return true;
            }
            if (p.ticks % tremor.config.TremorConfig.COMMON.syncInterval.get() == 0) {
                sendPulse(level, p);
            }
            return false;
        });
    }

    private static void sendPulse(ServerLevel level, Pulse p) {
        Vec3 forward = p.normal.anyPerpendicular().normalize();
        TremorStatePayload state = new TremorStatePayload(p.instance, true, level.getGameTime(), p.center, p.normal,
                forward, Vec3.ZERO, (float) PULSE_HEIGHT, 0, tremor.core.behavior.Stage.HUNTING, p.ticks, 0, null);
        double range = tremor.config.TremorConfig.COMMON.syncRange.get();
        for (net.minecraft.server.level.ServerPlayer player : level.players()) {
            if (player.distanceToSqr(p.center.x(), p.center.y(), p.center.z()) <= range * range) {
                if (p.told.add(player.getUUID())) {
                    PacketDistributor.sendToPlayer(player, new TremorShapePayload(p.instance,
                            BumpParams.defaults().scaled(0.3).withAmplitude(PULSE_HEIGHT)));
                }
                PacketDistributor.sendToPlayer(player, state);
            }
        }
    }

    /** A ring of light of {@code radius} around {@code center}, square to {@code axis}. */
    private static void ring(ServerLevel level, net.minecraft.world.phys.Vec3 center, Vec3 axis, double radius,
                             int points) {
        Vec3 n = axis.normalize();
        Vec3 u = n.anyPerpendicular().normalize();
        Vec3 w = n.cross(u);
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            Vec3 p = u.scale(Math.cos(a) * radius).add(w.scale(Math.sin(a) * radius));
            level.sendParticles(LIGHT, center.x + p.x(), center.y + p.y(), center.z + p.z(), 1, 0, 0, 0, 0);
        }
    }
}
