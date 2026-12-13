package tremor.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.TickEvent;
import tremor.Tremor;
import tremor.awakening.AwakeningManager;
import tremor.config.Difficulty;
import tremor.config.TremorConfig;
import tremor.core.behavior.Mass;
import tremor.core.behavior.RitualRules;
import tremor.core.behavior.Stage;
import tremor.core.math.Vec3;
import tremor.core.graph.SurfaceGraph;
import tremor.hollow.HollowDimension;
import tremor.item.TremorItems;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The frenzy over a dropped shard (the user's wish: a shard thrown on the ground drives the entity mad). A player
 * tosses a {@code tremor:tremor_shard}: the ground takes it at once (the user's wish, 1.2.2: it could be picked up
 * again before the entity came): nobody can pick it up, and where it lands a little mound swallows it ({@link
 * #SWALLOW_TICKS}; the clients draw the mound over the shard the server marks with no gravity,
 * {@code tremor.client.ShardMounds}); it is gone for good. And the entity of that part of the world (the nearest within
 * {@link TremorManager#REGION}; or one that rises some {@value #SPAWN_DISTANCE} blocks away if there is none and the
 * dimension has fewer than {@code spawn.tremorsAtOnce}, else the nearest from however far; none if an Awakening has
 * taken the one near) roars and rushes to the player who dropped it, much faster and taller than when HUNTING
 * ({@code items.frenzySpeedFactor}, {@code frenzyAmplitudeFactor}, {@link TremorEntity#frenzy}), its brain idle,
 * following them; reaching them starts an Awakening
 * with a build-up too short to run from ({@link AwakeningManager#frenzy}). A frenzy that has not reached the player
 * in {@code items.frenzySeconds}, or whose player died, left or went into the hollow, dies down: the entity hunts on
 * as usual. The frenzy does not start at once: the ground takes the shard in, waits a moment for more, and only then
 * answers what it was given, with the frenzy for a few shards and with a ritual for a batch ({@link Ritual}). Two to
 * four shards (five to seven count as four, {@link RitualRules#frenzyTremors}) bring as many tremors, the nearest
 * (risen as the one is where there are too few), all mad: the others rush at the first, which comes on at
 * {@link #LEAD_PACE} meanwhile, and they flow together on the way as the ritual's multitude does
 * ({@link Ritual#pour(TremorRuntime, TremorRuntime, long, String)}); only the one they make, of their mass, takes the
 * player. One frenzy a thrower, any number at once (the owner, 2026-12-10, of the ritual: «обряд может сделать любой
 * игрок параллельно»): a tremor in another player's frenzy, of a ritual's multitude or taken by an Awakening is theirs,
 * so none near is free and one rises for the thrower as above. Not saved (after a restart the entity is itself again).
 * Server thread only; registered by {@link Tremor}.
 */
public final class Frenzy {
    /** How far from the player an entity rises when there is none in the level (blocks). */
    static final int SPAWN_DISTANCE = 24;
    /** The ground swallows a thrown shard this long after it lands (ticks), under a little mound. */
    static final int SWALLOW_TICKS = 30;
    /** A shard still in the air after this long (ticks) is swallowed where it is. */
    private static final int FLIGHT_TICKS = 60;
    /** Ticks between two new routes after a moving target. */
    private static final int RETARGET_TICKS = 10;

    /** The first of a frenzy's few comes on no faster than this (blocks a second) while the others catch it up. */
    static final double LEAD_PACE = 2.5;

    private static final class State {
        final ServerLevel level;
        /** The one that takes the player: the first, or the one the others flowed into. */
        TremorRuntime runtime;
        /** The others still hills of their own, rushing at it, and those flowing into it. */
        final List<TremorRuntime> others = new ArrayList<>();
        final List<Ritual.Pour> pours = new ArrayList<>();
        int shards = 1;
        UUID player;
        long started;
        long lastRoute = -1_000_000;
        long routedTo = SurfaceGraph.NO_NODE;

        State(ServerLevel level) {
            this.level = level;
        }
    }

    /** The frenzies going on, by the player each is after. */
    private static final Map<UUID, State> FRENZIES = new java.util.LinkedHashMap<>();

    /** A thrown shard the ground takes: when it was thrown, and when it landed (or -1 while in the air). */
    private static final class Swallow {
        final ItemEntity shard;
        final long thrown;
        /** The player who threw it, whose frenzy it starts; null for one dropped by a death. */
        final UUID thrower;
        long landed = -1;

        Swallow(ItemEntity shard, long thrown, UUID thrower) {
            this.shard = shard;
            this.thrown = thrown;
            this.thrower = thrower;
        }
    }

    private static final Map<ServerLevel, java.util.List<Swallow>> SWALLOWS = new HashMap<>();

    private Frenzy() {
    }

    /** The player the frenzy of {@code entity} is after; null if it is in none. */
    static UUID playerOf(ServerLevel level, TremorEntity entity) {
        for (State state : FRENZIES.values()) {
            if (state.level != level) {
                continue;
            }
            if (state.runtime.entity() == entity) {
                return state.player;
            }
            for (TremorRuntime other : state.others) {
                if (other.entity() == entity) {
                    return state.player;
                }
            }
            for (Ritual.Pour pour : state.pours) {
                if (pour.giver().entity() == entity) {
                    return state.player;
                }
            }
        }
        return null;
    }

    /** A player threw a shard on the ground: the ground takes it, and their frenzy or ritual comes of it. */
    public static void onItemToss(ItemTossEvent event) {
        ItemEntity item = event.getEntity();
        if (!(item.level() instanceof ServerLevel level) || !(event.getPlayer() instanceof ServerPlayer player)
                || !item.getItem().is(TremorItems.SHARD.get()) || HollowDimension.is(level) || player.isSpectator()
                || item.getOwner() != player || tremor.TremorSwitch.off(level)
                || tremor.TremorSwitch.peaceful(level)) { // on peaceful a shard is an item like any other
            return; // not thrown by the player: the show item of /give (the test of 1.3.1 started a frenzy)
        }
        if (tremor.depth.TrialRuns.of(player) != null) {
            // The trial holds the thrower: the ground does not take it, the shard lies there as any thrown thing. Never
            // refused for another player's run (each has their own).
            Tremor.LOGGER.info("Frenzy: {} is in the trial; the ground leaves their shard", player.getGameProfile().getName());
            return;
        }
        // The ground takes it, whatever comes of the frenzy: nobody gets it back. What it brings (the frenzy, or a
        // ritual for a batch) starts a moment after the ground has taken in the last one given (Ritual).
        takeAway(level, item, player.getUUID());
    }

    /**
     * The frenzy over {@code shards} (fewer than a ritual's batch) {@code player} threw starts, unless theirs runs
     * already; also {@code /tremor frenzy [shards]}. Returns whether it started.
     */
    public static boolean begin(ServerLevel level, ServerPlayer player, int shards) {
        if (FRENZIES.containsKey(player.getUUID()) || !player.isAlive() || player.isSpectator()
                || player.level() != level || tremor.TremorSwitch.peaceful(level)) {
            return false; // one frenzy a thrower; none on peaceful
        }
        TremorRuntime runtime = TremorManager.nearest(level, player.getX(), player.getY(), player.getZ());
        TremorEntity entity = runtime == null ? null : runtime.entity();
        boolean taken = entity != null && (entity.absorbed() || entity.frenzy() || Ritual.holds(entity));
        boolean near = entity != null && !taken
                && TremorManager.horizontal(entity, player.getX(), player.getZ()) <= TremorManager.REGION;
        // One that is another player's (their Awakening has taken it, it is in their frenzy or of a ritual's multitude)
        // is theirs: a new one rises for this player (none at the cap), as any number of players are taken at once.
        if (entity == null || entity.leaving() || !near) {
            // One leaving near is replaced by the risen one; else a new one only below the cap (it counts, and it
            // leaves by itself as a natural one does), and at the cap the nearest comes from however far.
            if (near || TremorManager.runtimes(level).size()
                    < Difficulty.current().maxTremors(TremorConfig.COMMON.spawn.maxEntities.get())) {
                entity = rise(level, player, near);
                runtime = entity == null ? null : TremorManager.byInstance(level, entity.instance());
            } else if (entity == null || taken || entity.leaving()) {
                return false;
            }
        }
        if (entity == null || runtime == null) {
            return false;
        }
        State state = new State(level);
        state.runtime = runtime;
        state.shards = shards;
        state.player = player.getUUID();
        state.started = level.getGameTime();
        FRENZIES.put(state.player, state);
        madden(level, runtime);
        gather(level, player, state, RitualRules.frenzyTremors(shards) - 1);
        StringBuilder who = new StringBuilder("#" + entity.instance());
        for (TremorRuntime other : state.others) {
            who.append(", #").append(other.entity().instance());
        }
        Tremor.LOGGER.info("Frenzy: {} shard(s) {} dropped: {} tremor(s) answer ({})", shards,
                player.getGameProfile().getName(), 1 + state.others.size(), who);
        return true;
    }

    /** {@code runtime} goes mad: frenzied, at least HUNTING, with a roar. */
    private static void madden(ServerLevel level, TremorRuntime runtime) {
        TremorEntity entity = runtime.entity();
        entity.setFrenzy(true);
        if (entity.stage().ordinal() < Stage.HUNTING.ordinal()) {
            runtime.forceStage(Stage.HUNTING);
        }
        Vec3 at = entity.crawler().position();
        level.playSound(null, at.x(), at.y(), at.z(), tremor.sound.TremorSounds.AWAKEN.get(), SoundSource.HOSTILE,
                TremorConfig.COMMON.transitionVolume.get().floatValue(), 1.3F);
    }

    /**
     * {@code more} tremors besides the first answer as well: the nearest free ones within {@link TremorManager#REGION}, and
     * where there are too few, risen as the first one is, past the dimension's cap too (they flow into one on the way,
     * as the ritual's multitude does; with the cap two or three shards often brought fewer, the owner, 2026-11-29:
     * «почему на 3 осколка тоже 2 сердца»).
     */
    private static void gather(ServerLevel level, ServerPlayer player, State state, int more) {
        if (more <= 0) {
            return;
        }
        double spacing = TremorManager.REGION;
        List<TremorRuntime> near = new ArrayList<>();
        for (TremorRuntime r : TremorManager.runtimes(level)) {
            if (r != state.runtime && Joining.free(r) && !r.entity().frenzy() && !Ritual.holds(r.entity())
                    && TremorManager.horizontal(r.entity(), player.getX(), player.getZ()) <= spacing) {
                near.add(r);
            }
        }
        near.sort(java.util.Comparator.comparingDouble(r -> TremorManager.horizontal(r.entity(), player.getX(),
                player.getZ())));
        for (int i = 0; i < near.size() && state.others.size() < more; i++) {
            state.others.add(near.get(i));
        }
        while (state.others.size() < more) {
            TremorEntity risen = rise(level, player, false);
            TremorRuntime r = risen == null ? null : TremorManager.byInstance(level, risen.instance());
            if (r == null) {
                break;
            }
            state.others.add(r);
        }
        for (TremorRuntime other : state.others) {
            madden(level, other);
        }
    }

    /**
     * One tick of a frenzy's few on their way: the others rush at the one ahead, the first comes on slowly meanwhile,
     * and any two that touch flow together (the ritual's contact, {@link RitualRules#pairs}).
     */
    private static void gathering(State state, long now) {
        Ritual.flow(state.pours, now);
        state.others.removeIf(r -> r.entity() == null || r.entity().absorbed() || r.entity().leaving());
        TremorEntity lead = state.runtime.entity();
        if (state.others.isEmpty()) {
            lead.speedCap = state.pours.isEmpty() ? Double.POSITIVE_INFINITY : Ritual.smooth(lead, false);
            return;
        }
        lead.speedCap = Math.min(LEAD_PACE, Ritual.smooth(lead, false));
        if (now % Ritual.AIM_TICKS != 0) {
            return;
        }
        List<TremorRuntime> all = new ArrayList<>();
        all.add(state.runtime);
        all.addAll(state.others);
        double[][] xz = new double[all.size()][];
        double[] reach = new double[all.size()];
        for (int i = 0; i < all.size(); i++) {
            TremorEntity e = all.get(i).entity();
            xz[i] = new double[]{e.crawler().position().x(), e.crawler().position().z()};
            reach[i] = RitualRules.CONTACT_SIDES * e.shape().sigmaSide();
        }
        for (int[] pair : RitualRules.pairs(xz, reach)) {
            TremorRuntime a = all.get(pair[0]), b = all.get(pair[1]);
            boolean aKeeps = Mass.firstKeeps(a.entity().mass(), a.entity().instance(), b.entity().mass(),
                    b.entity().instance());
            TremorRuntime giver = aKeeps ? b : a, keeper = aKeeps ? a : b;
            state.pours.add(Ritual.pour(giver, keeper, now, "Frenzy"));
            if (giver == state.runtime) {
                state.others.remove(keeper);
                state.runtime = keeper; // the one it flowed into leads on
            } else {
                state.others.remove(giver);
            }
        }
        Vec3 at = state.runtime.entity().crawler().position();
        for (TremorRuntime other : state.others) {
            long node = other.snap(BlockPos.containing(at.x(), at.y(), at.z()));
            if (node != SurfaceGraph.NO_NODE) {
                other.moveTo(node, null);
            }
        }
    }

    /**
     * The shards a dead player drops are taken by the ground as a thrown one is, with no frenzy: the player is dead
     * already (the user). Low priority: after the crater and the hollow have taken the drops they keep. Not while the
     * mod is switched off: then a shard is an item like any other, dropped by dying as well as thrown.
     */
    public static void onPlayerDrops(net.minecraftforge.event.entity.living.LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)
                || HollowDimension.is(level) || tremor.TremorSwitch.off(level)) {
            return;
        }
        for (ItemEntity drop : event.getDrops()) {
            if (drop.getItem().is(TremorItems.SHARD.get())) {
                takeAway(level, drop);
            }
        }
    }

    /**
     * The ground takes {@code item} if it is a shard: nobody can pick it up, and a little mound swallows it once it
     * lands ({@link #SWALLOW_TICKS}); no frenzy. For the shards of a player dead in the hollow, dropped where they come
     * back.
     */
    public static void takeAway(ServerLevel level, ItemEntity item) {
        takeAway(level, item, null);
    }

    /** {@link #takeAway}, a shard {@code thrower} threw (null: dropped by a death): its frenzy starts once taken in. */
    private static void takeAway(ServerLevel level, ItemEntity item, UUID thrower) {
        if (!item.getItem().is(TremorItems.SHARD.get()) || HollowDimension.is(level)) {
            return;
        }
        item.setNeverPickUp();
        SWALLOWS.computeIfAbsent(level, l -> new java.util.ArrayList<>())
                .add(new Swallow(item, level.getGameTime(), thrower));
    }

    /** Leads the frenzies of the level on: the route after the player, the end; and the ground takes the shards. */
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.level instanceof ServerLevel level)) {
            return;
        }
        swallow(level);
        for (State state : List.copyOf(FRENZIES.values())) {
            if (state.level == level) {
                tick(level, state);
            }
        }
    }

    /** One tick of one frenzy. */
    private static void tick(ServerLevel level, State state) {
        TremorRuntime runtime = state.runtime;
        TremorEntity entity = runtime.entity();
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(state.player);
        long now = level.getGameTime();
        if (entity == null || entity.absorbed() || entity.leaving()) {
            end(state, entity, "the entity is gone");
            return;
        }
        if (player == null || !player.isAlive() || player.level() != level || player.isSpectator()) {
            end(state, entity, "its player is gone");
            return;
        }
        if (now - state.started > TremorConfig.COMMON.frenzySeconds.get() * 20L) {
            end(state, entity, "it died down");
            runtime.listenHere(); // it never got there: it sends its echo out to find them (the user)
            return;
        }
        if (entity.stage().ordinal() < Stage.HUNTING.ordinal()) {
            runtime.forceStage(Stage.HUNTING);
        }
        gathering(state, now);
        runtime = state.runtime; // the one the first flowed into, if so
        entity = runtime.entity();
        Vec3 at = entity.crawler().position();
        boolean whole = state.others.isEmpty() && state.pours.isEmpty(); // only the one they make takes the player
        double reach = TremorConfig.COMMON.awakening.catchDistance.get()
                * tremor.core.behavior.Mass.lengthScale(entity.shownMass()); // its hill's reach
        if (whole && horizontal(at, player.getX(), player.getZ()) <= reach && Math.abs(at.y() - player.getY()) <= 5
                && runtime.sees(player)) { // walled in, it gnaws first
            entity.setFrenzy(false);
            entity.speedCap = Double.POSITIVE_INFINITY;
            FRENZIES.remove(state.player);
            Tremor.LOGGER.info("Frenzy: tremor #{} of mass {} takes {} ({} shard(s))", entity.instance(),
                    entity.mass(), player.getGameProfile().getName(), state.shards);
            if (!AwakeningManager.frenzy(player, runtime)) {
                Tremor.LOGGER.info("Tremor #{}: the frenzy reached {}, but no Awakening could start",
                        entity.instance(), player.getGameProfile().getName());
            }
            return;
        }
        if (!runtime.buildsHidden()) {
            // Building up to them under the ground it stays at the foot: it comes up beside them once it is up (Perch).
            route(runtime, state, now, player.blockPosition().below());
        }
    }

    /** Sends the bump after {@code target}, at most every {@value #RETARGET_TICKS} ticks and when it moved. */
    private static void route(TremorRuntime runtime, State state, long now, BlockPos target) {
        if (now - state.lastRoute < RETARGET_TICKS) {
            return;
        }
        long node = runtime.snap(target);
        if (node == SurfaceGraph.NO_NODE || node == state.routedTo && now - state.lastRoute < 4L * RETARGET_TICKS) {
            return;
        }
        state.lastRoute = now;
        state.routedTo = node;
        runtime.moveTo(node, null);
    }

    /**
     * The ground takes the thrown shards of the level: one that has landed (or flown long enough) is marked with no
     * gravity, which the clients draw a little mound over, and {@link #SWALLOW_TICKS} later it is gone.
     */
    private static void swallow(ServerLevel level) {
        java.util.List<Swallow> swallows = SWALLOWS.get(level);
        if (swallows == null) {
            return;
        }
        long now = level.getGameTime();
        for (java.util.Iterator<Swallow> it = swallows.iterator(); it.hasNext(); ) {
            Swallow s = it.next();
            ItemEntity shard = s.shard;
            if (!shard.isAlive()) {
                it.remove();
            } else if (s.landed < 0) {
                if (shard.onGround() || now - s.thrown >= FLIGHT_TICKS) {
                    s.landed = now;
                    shard.setNoGravity(true);
                    shard.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                }
            } else if (now - s.landed >= SWALLOW_TICKS) {
                takeIn(level, shard, s.thrower);
                it.remove();
                ServerPlayer thrower = s.thrower == null ? null : level.getServer().getPlayerList().getPlayer(s.thrower);
                if (thrower != null) {
                    Ritual.shardTaken(level, shard, thrower); // a frenzy, or a batch calling the multitude
                }
            }
        }
        if (swallows.isEmpty()) {
            SWALLOWS.remove(level);
        }
    }

    /** The ground takes the shard {@code thrower} gave in (null: a death dropped it): gone, with a crack and dust. */
    private static void takeIn(ServerLevel level, ItemEntity shard, UUID thrower) {
        BlockState ground = level.getBlockState(shard.blockPosition().below());
        if (!ground.isAir()) {
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), shard.getX(), shard.getY() + 0.2,
                    shard.getZ(), 30, 0.4, 0.2, 0.4, 0.1);
        }
        level.playSound(null, shard.getX(), shard.getY(), shard.getZ(), tremor.sound.TremorSounds.CRACK.get(),
                SoundSource.HOSTILE, 1.5F, 0.6F);
        tremor.sound.TrialCues.shardTaken(level, thrower, shard.getX(), shard.getY(), shard.getZ(),
                shard.getItem().getCount());
        shard.discard();
    }

    /**
     * An entity rises some way off the player, to answer the shard (in place of one leaving near there, if
     * {@code replace}: never one of another part of the world); it spawned naturally as far as leaving goes: it
     * despawns by itself. Null if there is no ground for one.
     */
    private static TremorEntity rise(ServerLevel level, ServerPlayer player, boolean replace) {
        double yaw = level.getRandom().nextDouble() * Math.PI * 2;
        for (int attempt = 0; attempt < 8; attempt++) {
            double a = yaw + attempt * Math.PI / 4;
            BlockPos at = BlockPos.containing(player.getX() + SPAWN_DISTANCE * Math.cos(a), player.getY(),
                    player.getZ() + SPAWN_DISTANCE * Math.sin(a));
            TremorEntity entity = TremorManager.spawn(level, at, true, replace);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    /** Forgets the frenzies and the shards the ground was taking: their levels are gone. */
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        FRENZIES.clear();
        SWALLOWS.clear();
    }

    /** The frenzy after {@code player}, if any, dies down: their ritual takes over ({@link Ritual}). */
    static void calm(ServerPlayer player) {
        State state = FRENZIES.get(player.getUUID());
        if (state != null) {
            end(state, state.runtime.entity(), "a ritual takes over");
        }
    }

    /**
     * The frenzy ends ({@code why}): its tremor and the others with it are themselves again; any flowing into another
     * is gone into it (its mass is the other's already).
     */
    private static void end(State state, TremorEntity entity, String why) {
        if (FRENZIES.remove(state.player) != null) {
            for (TremorRuntime other : state.others) {
                if (other.entity() != null) {
                    other.entity().setFrenzy(false);
                    other.entity().speedCap = Double.POSITIVE_INFINITY;
                }
            }
            for (Ritual.Pour pour : state.pours) {
                if (pour.giver().entity() != null) {
                    TremorManager.despawn(pour.giver());
                }
            }
            if (state.runtime.entity() != null) {
                state.runtime.entity().speedCap = Double.POSITIVE_INFINITY;
            }
        }
        if (entity != null) {
            entity.setFrenzy(false);
            Tremor.LOGGER.info("Tremor #{}: the frenzy ends ({})", entity.instance(), why);
        }
    }

    private static double horizontal(Vec3 at, double x, double z) {
        return Math.hypot(at.x() - x, at.z() - z);
    }
}
