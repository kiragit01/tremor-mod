package tremor.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.core.behavior.RitualRules;
import tremor.core.behavior.Stage;
import tremor.core.graph.SurfaceGraph;
import tremor.core.math.Vec3;
import tremor.network.TremorBlackoutPayload;
import tremor.network.TremorRitualPayload;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The shards' ritual (a prototype; the owner, 2026-11-11: a batch of shards can call a huge number of tremors round
 * the player, which merge into one before they swallow). {@link RitualRules#CALL_SHARDS} shards taken by the ground
 * close together, each within {@link RitualRules#ANSWER_TICKS} of the one before ({@link RitualRules#gathered}; the
 * small hill takes each as ever, {@link Frenzy}), call them for the player who threw the last one, that long after it:
 * nothing attacks while shards are given ({@link #shardTaken}). Then, in phases:
 * <ol>
 *   <li>STILL: the world falls silent on that player's client ({@link TremorRitualPayload}), the tremors near stop
 *   where they are, and any frenzy over a shard dies down.</li>
 *   <li>RISING: a multitude ({@link RitualRules#multitude}) rises far round the player, each at a moment of its own,
 *   and comes in with the tremors that were near; all of them keep to a ring round where the player is now, which
 *   closes ({@link RitualRules#ring}); those that come near each other join ({@link Joining#join}), so the many become
 *   a few and then one. Their brains are off, they strike nobody, and they do not keep apart.</li>
 *   <li>TAKING: the one left rolls over the player ({@link RitualRules#past}); once its middle is near enough to have
 *   the player under it the screen goes dark on the player's client while the ground closes over them, and under the
 *   black they are put into the wasteland ({@link tremor.wasteland.Wasteland#enter}). The huge one rolls on, its brain
 *   comes back, calm; it divides by itself after its calm while ({@link Joining}), and its halves, risen as natural
 *   ones, leave once no player is near.</li>
 * </ol>
 * One ritual per level; nothing of it is saved. A player who dies, leaves the level or logs out ends it: the multitude
 * is let go as it is. Server thread only; registered by {@link Tremor}.
 */
public final class Ritual {
    /** Game ticks between two new aims of the multitude. */
    static final int AIM_TICKS = 10;
    /** Tremors already this near the player (blocks) when the multitude rises come in with it. */
    static final double NEAR = RitualRules.FARTHEST + 16;
    /** A riser with no ground where it was meant to rise tries this much nearer, and then farther (blocks). */
    static final double[] RETRIES = {-8, 8, -16};

    enum Phase { STILL, RISING, TAKING, TAKEN }

    private static final class State {
        final UUID player;
        final long started;
        final List<RitualRules.Riser> risers;
        final List<TremorRuntime> members = new ArrayList<>();
        /** For a film: the place the ring closes on and the huge one rolls over, in place of the player; or null. */
        final net.minecraft.world.phys.Vec3 focus;
        Phase phase = Phase.STILL;
        long phaseSince;
        int next;
        TremorRuntime huge;
        long coveredAt = -1;

        State(ServerPlayer player, net.minecraft.world.phys.Vec3 focus, long now, Random random) {
            this.player = player.getUUID();
            this.started = now;
            this.phaseSince = now;
            this.risers = RitualRules.multitude(random);
            this.risers.sort((a, b) -> Integer.compare(a.delay(), b.delay()));
            this.focus = focus;
        }

        /** Where the ring closes and the huge one rolls: the focus, or the player as they are now. */
        net.minecraft.world.phys.Vec3 at(ServerPlayer player) {
            return focus != null ? focus : player.position();
        }
    }

    private static final Map<ServerLevel, State> RITUALS = new HashMap<>();
    private static final Map<ServerLevel, List<RitualRules.Take>> TAKES = new HashMap<>();

    private Ritual() {
    }

    /**
     * The ground took a shard {@code player} threw ({@link Frenzy}). Nothing comes for it at once (the owner,
     * 2026-11-13: the tremors eat the shards but do not attack at once, the build-up goes on under the ground): it is
     * counted with the others given near it ({@link RitualRules#gathered}), the ground answers under it with small
     * signs of its own ({@link #answer}), and the wait of {@link RitualRules#ANSWER_TICKS} starts over. Only when that
     * long has passed with no further shard does what was given take effect ({@link #onLevelTick}): the ritual for
     * {@link RitualRules#CALL_SHARDS} or more, the frenzy of a thrown shard for fewer. A stack counts each of its
     * shards and waits the same.
     */
    static void shardTaken(ServerLevel level, ItemEntity shard, ServerPlayer player) {
        long now = level.getGameTime();
        List<RitualRules.Take> takes = TAKES.computeIfAbsent(level, l -> new ArrayList<>());
        int count = shard.getItem().getCount();
        takes.add(new RitualRules.Take(shard.getX(), shard.getZ(), count));
        int gathered = RitualRules.gathered(takes, shard.getX(), shard.getZ());
        Tremor.LOGGER.info("Ritual: the ground took {} shard(s), {} given together so far", count, gathered);
        if (RITUALS.containsKey(level)) {
            takes.clear();
            return; // the ground has its multitude coming already
        }
        answer(level, shard, gathered);
        Waiting before = WAITING.get(level);
        List<TremorRuntime> held = before == null ? new ArrayList<>() : before.held();
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (entity != null && entity.aiEnabled() && Joining.free(runtime)
                    && TremorManager.horizontal(entity, shard.getX(), shard.getZ()) <= NEAR) {
                // Whatever is near stops where it is, its brain off, while the ground waits: let go it could hunt on
                // to the player and swallow them before what they gave has had its answer.
                runtime.setAi(false);
                runtime.stop();
                held.add(runtime);
            }
        }
        WAITING.put(level, new Waiting(player.getUUID(), now + RitualRules.ANSWER_TICKS, shard.getX(), shard.getZ(),
                held));
    }

    /**
     * The ground's own small signs that it has taken a shard and something builds under it, out of sight: a ring runs
     * out over the ground from where it went under (a resonance arrow's pulse), and a thump comes from below, deeper
     * and louder with every shard of the batch.
     */
    private static void answer(ServerLevel level, ItemEntity shard, int gathered) {
        BlockPos ground = shard.blockPosition().below();
        ResonanceArrows.pulse(level, new Vec3(ground.getX() + 0.5, ground.getY() + 0.5, ground.getZ() + 0.5),
                Vec3.UNIT_Y);
        int n = Math.min(gathered, RitualRules.CALL_SHARDS);
        level.playSound(null, shard.getX(), shard.getY(), shard.getZ(), tremor.sound.TremorSounds.THUMP.get(),
                net.minecraft.sounds.SoundSource.HOSTILE, 1.2F + 0.2F * n, 1.0F - 0.06F * n);
    }

    /**
     * Shards given and not answered yet: whose they are, when the answer comes, where the latest went under, and the
     * tremors near held still meanwhile.
     */
    private record Waiting(UUID player, long due, double x, double z, List<TremorRuntime> held) {
    }

    private static final Map<ServerLevel, Waiting> WAITING = new HashMap<>();

    /**
     * Starts the ritual for {@code player} (also {@code /tremor ritual}); false if one runs in the level already. With
     * a {@code focus} (a film's {@code /tremor ritual at}), the ring closes on that place and the huge one rolls over it
     * instead of the player, who is taken all the same once it is covered: a camera can watch from aside.
     */
    public static boolean start(ServerPlayer player, net.minecraft.world.phys.Vec3 focus) {
        ServerLevel level = player.serverLevel();
        if (RITUALS.containsKey(level) || tremor.TremorSwitch.off(level)) {
            return false;
        }
        State state = new State(player, focus, level.getGameTime(), new Random(level.getRandom().nextLong()));
        RITUALS.put(level, state);
        Frenzy.calm(level);
        net.minecraft.world.phys.Vec3 p = state.at(player);
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            if (runtime.entity() != null && TremorManager.horizontal(runtime.entity(), p.x, p.z)
                    <= NEAR && Joining.free(runtime)) {
                runtime.stop(); // the stillness: nothing moves
            }
        }
        PacketDistributor.sendToPlayer(player, new TremorRitualPayload(true));
        Tremor.LOGGER.info("Ritual: called for {} at {} {}; {} tremors will rise", player.getGameProfile().getName(),
                (int) player.getX(), (int) player.getZ(), state.risers.size());
        tell(player, "ritual: STILL");
        return true;
    }

    /** {@code /tremor ritual stop}: ends the ritual of the level, letting the multitude go as it is. */
    public static boolean stop(ServerLevel level) {
        State state = RITUALS.get(level);
        if (state == null) {
            return false;
        }
        end(level, state, "stopped by a command");
        return true;
    }

    /** Whether {@code entity} is one of a ritual's multitude: it strikes nobody ({@link TremorMind}). */
    static boolean holds(TremorEntity entity) {
        for (State state : RITUALS.values()) {
            for (TremorRuntime member : state.members) {
                if (member.entity() == entity) {
                    return true;
                }
            }
        }
        return false;
    }

    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) {
            return;
        }
        long now = level.getGameTime();
        Waiting waiting = WAITING.get(level);
        if (waiting != null && now >= waiting.due()) {
            WAITING.remove(level);
            for (TremorRuntime held : waiting.held()) {
                if (held.entity() != null) {
                    held.setAi(true);
                }
            }
            List<RitualRules.Take> takes = TAKES.remove(level);
            int gathered = takes == null ? 0 : RitualRules.gathered(takes, waiting.x(), waiting.z());
            ServerPlayer thrower = level.getServer().getPlayerList().getPlayer(waiting.player());
            if (thrower != null && !RITUALS.containsKey(level)) {
                if (gathered >= RitualRules.CALL_SHARDS) {
                    start(thrower, null);
                } else {
                    Frenzy.begin(level, thrower); // too few for a call: the frenzy of a thrown shard
                }
            }
        }
        State state = RITUALS.get(level);
        if (state == null) {
            return;
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(state.player);
        if (state.phase == Phase.TAKEN) {
            if (now - state.coveredAt >= RitualRules.TAKE_TICKS) {
                take(level, state, player);
            }
            return;
        }
        if (player == null || !player.isAlive() || player.level() != level) {
            end(level, state, "its player is gone");
            return;
        }
        if (now - state.started > RitualRules.GIVE_UP_TICKS) {
            end(level, state, "it took too long");
            return;
        }
        state.members.removeIf(m -> m.entity() == null || m.entity().leaving() || m.entity().absorbed()
                || !TremorManager.runtimes(level).contains(m));
        switch (state.phase) {
            case STILL -> {
                if (now - state.phaseSince >= RitualRules.STILL_TICKS) {
                    rise(level, state, player, now);
                }
            }
            case RISING -> rising(level, state, player, now);
            case TAKING -> taking(level, state, player, now);
            default -> {
            }
        }
    }

    /** The stillness is over: the tremors near join the multitude, and the silence lifts as the first rises. */
    private static void rise(ServerLevel level, State state, ServerPlayer player, long now) {
        net.minecraft.world.phys.Vec3 p = state.at(player);
        state.phase = Phase.RISING;
        state.phaseSince = now;
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            if (runtime.entity() != null && TremorManager.horizontal(runtime.entity(), p.x, p.z)
                    <= NEAR && Joining.free(runtime)) {
                enlist(state, runtime);
            }
        }
        PacketDistributor.sendToPlayer(player, new TremorRitualPayload(false));
        tell(player, "ritual: RISING");
    }

    private static void rising(ServerLevel level, State state, ServerPlayer player, long now) {
        net.minecraft.world.phys.Vec3 p = state.at(player);
        long since = now - state.phaseSince;
        while (state.next < state.risers.size() && state.risers.get(state.next).delay() <= since) {
            RitualRules.Riser riser = state.risers.get(state.next++);
            TremorEntity risen = null;
            for (int attempt = 0; attempt <= RETRIES.length && risen == null; attempt++) {
                double d = riser.distance() + (attempt == 0 ? 0 : RETRIES[attempt - 1]);
                BlockPos at = BlockPos.containing(p.x + Math.cos(riser.angle()) * d, p.y,
                        p.z + Math.sin(riser.angle()) * d);
                // Natural: once the player is gone and nobody is near, its halves leave by themselves.
                risen = TremorManager.spawn(level, at, true, false);
            }
            TremorRuntime runtime = risen == null ? null : TremorManager.byInstance(level, risen.instance());
            if (runtime != null) {
                enlist(state, runtime);
            }
        }
        boolean allRisen = state.next >= state.risers.size();
        if (allRisen && state.members.size() == 1 && Joining.free(state.members.get(0))) {
            state.phase = Phase.TAKING;
            state.phaseSince = now;
            state.huge = state.members.get(0);
            Tremor.LOGGER.info("Ritual: one huge tremor #{} of mass {} is left; it comes for {}",
                    state.huge.entity().instance(), state.huge.entity().mass(), player.getGameProfile().getName());
            tell(player, "ritual: TAKING");
            return;
        }
        if (allRisen && state.members.isEmpty()) {
            end(level, state, "none of the multitude could rise");
            return;
        }
        if (since % AIM_TICKS != 0) {
            return;
        }
        double ring = RitualRules.ring(since);
        List<TremorRuntime> free = new ArrayList<>();
        boolean joining = false;
        for (TremorRuntime member : state.members) {
            if (Joining.free(member)) {
                free.add(member);
            } else {
                joining = true;
            }
        }
        double[][] xz = new double[free.size()][];
        for (int i = 0; i < xz.length; i++) {
            Vec3 at = free.get(i).entity().crawler().position();
            xz[i] = new double[]{at.x(), at.z()};
        }
        boolean forced = allRisen && !joining && ring <= RitualRules.RING_LEAST;
        boolean[] paired = new boolean[xz.length];
        for (int[] pair : RitualRules.pairs(xz, forced)) {
            paired[pair[0]] = paired[pair[1]] = true;
            Joining.join(free.get(pair[0]), free.get(pair[1]), "the ritual");
        }
        for (int i = 0; i < xz.length; i++) {
            if (!paired[i]) {
                double[] to = RitualRules.onRing(xz[i][0], xz[i][1], p.x, p.z, ring);
                goTo(free.get(i), to[0], p.y, to[1]);
            }
        }
    }

    private static void taking(ServerLevel level, State state, ServerPlayer player, long now) {
        net.minecraft.world.phys.Vec3 p = state.at(player);
        TremorEntity huge = state.huge.entity();
        if (huge == null || !state.members.contains(state.huge)) {
            end(level, state, "the huge one is gone");
            return;
        }
        Vec3 at = huge.crawler().position();
        double side = huge.shape().sigmaSide();
        double d = Math.hypot(at.x() - p.x, at.z() - p.z);
        // Its middle may be well below the player (down in a pit or a crater) or above: its hill reaches them anyway.
        if (d <= RitualRules.COVER_SIDES * side && Math.abs(at.y() - p.y) <= side + huge.shape().amplitude()) {
            state.phase = Phase.TAKEN;
            state.coveredAt = now;
            PacketDistributor.sendToPlayer(player, new TremorBlackoutPayload(true, RitualRules.CLOSE_TICKS));
            Tremor.LOGGER.info("Ritual: the huge one has {} under it", player.getGameProfile().getName());
            return;
        }
        if (now - state.phaseSince > RitualRules.TAKE_GIVE_UP_TICKS) {
            end(level, state, "the huge one could not reach its player");
            return;
        }
        if ((now - state.phaseSince) % AIM_TICKS == 0) {
            double[] to = RitualRules.past(at.x(), at.z(), p.x, p.z, side);
            goTo(state.huge, to[0], p.y, to[1]);
        }
    }

    /**
     * Under the black: into the wasteland, on into the Depth when it sinks (the whole trial, as {@code /tremor wasteland
     * enter depth}); the huge one rolls on, calm, and the ritual is over.
     */
    private static void take(ServerLevel level, State state, ServerPlayer player) {
        boolean taken = player != null && player.isAlive() && player.level() == level
                && tremor.wasteland.Wasteland.enter(player, null, true);
        if (player != null && !taken) {
            PacketDistributor.sendToPlayer(player, new TremorBlackoutPayload(false, RitualRules.CLOSE_TICKS));
        }
        end(level, state, taken ? "the player is taken into the wasteland" : "the player could not be taken");
    }

    /** One of the multitude: brain off, hunting, its anger held, strikes nobody, in the ritual's hands. */
    private static void enlist(State state, TremorRuntime runtime) {
        if (state.members.contains(runtime)) {
            return;
        }
        runtime.setAi(false);
        if (runtime.entity().stage() != Stage.HUNTING) {
            runtime.forceStage(Stage.HUNTING);
        }
        runtime.holdAnger(true);
        state.members.add(runtime);
    }

    /** The ritual is over: the multitude left as it is gets its brain back, calm, and is free. */
    private static void end(ServerLevel level, State state, String why) {
        RITUALS.remove(level);
        for (TremorRuntime member : state.members) {
            TremorEntity entity = member.entity();
            if (entity == null) {
                continue;
            }
            member.holdAnger(false);
            if (member == state.huge && state.phase == Phase.TAKEN) {
                member.forceStage(Stage.DORMANT); // it has what it came for
            }
            member.setAi(true);
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(state.player);
        if (player != null) {
            PacketDistributor.sendToPlayer(player, new TremorRitualPayload(false));
            tell(player, "ritual: OVER");
        }
        Tremor.LOGGER.info("Ritual: over ({}), {} of the multitude left", why, state.members.size());
    }

    private static void goTo(TremorRuntime runtime, double x, double y, double z) {
        long goal = runtime.snap(BlockPos.containing(x, y, z));
        if (goal != SurfaceGraph.NO_NODE) {
            runtime.moveTo(goal, null);
        }
    }

    /** For the autotest's waitfor ({@link tremor.command.ScriptStatus}). */
    private static void tell(ServerPlayer player, String text) {
        tremor.command.ScriptStatus.bar(player, text);
    }

    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        RITUALS.clear();
        TAKES.clear();
        WAITING.clear();
    }
}
