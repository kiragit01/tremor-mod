package tremor.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.awakening.Bog;
import tremor.core.behavior.Mass;
import tremor.core.behavior.RitualRules;
import tremor.core.behavior.Stage;
import tremor.core.graph.SurfaceGraph;
import tremor.core.math.Vec3;
import tremor.network.TremorBlackoutPayload;
import tremor.network.TremorRitualPayload;
import tremor.sound.TremorSounds;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The shards' ritual (a prototype; the owner, 2026-11-11: a batch of shards can call a huge number of tremors round
 * the player, which merge into one before they swallow). {@link RitualRules#CALL_SHARDS} shards taken by the ground
 * close together, each within {@link RitualRules#ANSWER_TICKS} of the one before ({@link RitualRules#gathered}; the
 * small hill takes each as ever, {@link Frenzy}), call them for the player who threw the last one, that long after it:
 * nothing attacks while shards are given ({@link #shardTaken}). From the call the outcome cannot be put off or got out
 * of (the owner, after playing: it must feel inevitable), and it comes fast (he found them slow to gather):
 * <ol>
 *   <li>HELD: the oil wells up under the player's feet wherever they stand and holds them ({@link Bog}); the world
 *   falls silent on their client ({@link TremorRitualPayload}), the tremors near stop where they are, and any frenzy
 *   over a shard dies down. The hold lasts to the end.</li>
 *   <li>CLOSING: a multitude ({@link RitualRules#multitude}) rises far round the player, all within a moment, on the
 *   open ground of each one's own place, and comes straight in fast with the tremors that were near, to circle the
 *   player ({@link RitualRules#RING_LEAST}): from the held player's eyes, the horizon closing in. Any two that come
 *   near each other flow together on the move ({@link #pour}), so the many become fewer and bigger as they close.
 *   Their brains are off, they strike nobody, and they do not keep apart.</li>
 *   <li>GATHERING: what is left goes round the player to the place in front of them, the way they look
 *   ({@link RitualRules#gatherAt}), and flows together there into one huge one, before their eyes.</li>
 *   <li>TAKING: the huge one comes over the player ({@link RitualRules#past}), no faster than
 *   {@link RitualRules#TAKE_SPEED}: it is seen coming. Once its middle is near enough (sideways: a player on a pillar
 *   or in a pit is under it all the same) the screen goes dark on the player's client while the bog draws them under,
 *   and under the black they are put into the wasteland ({@link tremor.wasteland.Wasteland#enter}). The huge one
 *   rolls on, its brain comes back, calm; it divides by itself after its calm while ({@link Joining}), and its halves,
 *   risen as natural ones, leave once no player is near.</li>
 * </ol>
 * Every phase has its limit ({@link RitualRules}): what does not gather in time is hurried, and where no huge one can
 * come (no ground for any to rise from, or none finds its way) the oil that holds the player takes them itself.
 * <p>
 * Any number of rituals at once, one a player, near each other or far apart (the owner, 2026-12-10: «обряд может
 * сделать любой игрок параллельно чуть неподалеку даже»): each its own shards, multitude, huge one and way into the
 * trial. A shard counts toward the giving of whoever threw it, wherever it lands: another player's shards near never
 * join it, and theirs near a running ritual start their own. A tremor that is another's (of another ritual's
 * multitude, in another player's frenzy) is never held, stopped or taken into this one. Nothing of it is saved. A
 * player who dies, leaves the level or logs out ends theirs: the multitude is let go as it is. Server thread only;
 * registered by {@link Tremor}.
 */
public final class Ritual {
    /** Game ticks between two looks at where each of the multitude goes and which of them meet. */
    static final int AIM_TICKS = 5;
    /** Tremors already this near the player (blocks) when the multitude rises come in with it. */
    static final double NEAR = RitualRules.FARTHEST + 16;
    /** A riser with no ground where it was meant to rise tries this much nearer, and then farther (blocks). */
    static final double[] RETRIES = {-6, 6, -12};
    /** One of the multitude is sent on only once where it should go lies this far (blocks) from where it was sent. */
    static final double REAIM = 1.5;
    /** One flowing into another is removed once its hill is this low (blocks)... */
    static final double GONE_HEIGHT = 0.02;
    /** ...or at the latest this long (game ticks) after its mass was all gone. */
    static final int GONE_TICKS = 20;

    enum Phase { HELD, CLOSING, GATHERING, TAKING, TAKEN }

    /** One tremor flowing into another on the move, since {@code since} (the ritual's multitude, a frenzy's few). */
    record Pour(TremorRuntime giver, TremorRuntime keeper, long since) {
    }

    private static final class State {
        final UUID player;
        final ServerLevel level;
        final long started;
        final List<RitualRules.Riser> risers;
        /** The multitude as it is now: those that are still hills of their own. */
        final List<TremorRuntime> members = new ArrayList<>();
        /** Those flowing into others. */
        final List<Pour> pours = new ArrayList<>();
        /** Where each of the multitude was last sent ({@code {x, z}}). */
        final Map<TremorRuntime, double[]> sent = new IdentityHashMap<>();
        /** For a film: the place they close on and the huge one rolls over, in place of the player; or null. */
        final net.minecraft.world.phys.Vec3 focus;
        Phase phase = Phase.HELD;
        long phaseSince;
        int next;
        /** The way the player looked as the gathering began (the game's degrees): they gather that way from them. */
        double gatherYaw;
        TremorRuntime huge;
        long coveredAt = -1;
        /** The oil bog that holds the player from the call to the taking. */
        Bog bog;
        /** Every shard the ground took for this gathering, those given while it runs too ({@link RitualRules#riftLength}). */
        int shards;
        /** The place the player was taken from, as the taking began ({@link #cover}); null before. */
        BlockPos place;

        State(ServerPlayer player, net.minecraft.world.phys.Vec3 focus, long now, Random random) {
            this.player = player.getUUID();
            this.level = player.serverLevel();
            this.started = now;
            this.phaseSince = now;
            this.risers = RitualRules.multitude(random);
            this.risers.sort((a, b) -> Integer.compare(a.delay(), b.delay()));
            this.focus = focus;
        }

        /** Where they close and the huge one rolls: the focus, or the player as they are now. */
        net.minecraft.world.phys.Vec3 at(ServerPlayer player) {
            return focus != null ? focus : player.position();
        }
    }

    /** The rituals running, by their player. */
    private static final Map<UUID, State> RITUALS = new LinkedHashMap<>();

    private Ritual() {
    }

    /**
     * The ground took a shard {@code player} threw ({@link Frenzy}). Nothing comes for it at once (the owner,
     * 2026-11-13: the tremors eat the shards but do not attack at once, the build-up goes on under the ground): it is
     * counted with the others given near it ({@link RitualRules#gathered}), the ground answers under it with small
     * signs of its own ({@link #answer}), and the wait of {@link RitualRules#ANSWER_TICKS} starts over. Only when that
     * long has passed with no further shard does what was given take effect ({@link #onLevelTick}): the ritual for
     * {@link RitualRules#CALL_SHARDS} or more, the frenzy of a thrown shard for fewer. A stack counts each of its
     * shards and waits the same. Each thrower's giving is their own ({@link Waiting}).
     */
    static void shardTaken(ServerLevel level, ItemEntity shard, ServerPlayer player) {
        long now = level.getGameTime();
        UUID id = player.getUUID();
        int count = shard.getItem().getCount();
        State running = RITUALS.get(id);
        if (running != null) {
            running.shards += count; // their multitude is coming already, and the ground counts what they give
            Tremor.LOGGER.info("Ritual: the ground took {} shard(s) of {}, {} given in all", count,
                    player.getGameProfile().getName(), running.shards);
            return;
        }
        Waiting before = WAITING.get(id);
        List<RitualRules.Take> takes = before == null ? new ArrayList<>() : before.takes();
        takes.add(new RitualRules.Take(shard.getX(), shard.getZ(), count));
        int gathered = RitualRules.gathered(takes, shard.getX(), shard.getZ());
        Tremor.LOGGER.info("Ritual: the ground took {} shard(s) of {}, {} given together so far", count,
                player.getGameProfile().getName(), gathered);
        answer(level, shard, gathered);
        List<TremorRuntime> held = before == null ? new ArrayList<>() : before.held();
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (entity != null && (entity.aiEnabled() || waitingHolds(runtime)) && !held.contains(runtime)
                    && Joining.free(runtime) && !othersOwn(level, entity, id)
                    && TremorManager.horizontal(entity, shard.getX(), shard.getZ()) <= NEAR) {
                // Whatever is near stops where it is, its brain off, while the ground waits: let go it could hunt on
                // to the player and swallow them before what they gave has had its answer. One another giving near
                // holds already is held by this one too, and goes on only once neither waits.
                runtime.setAi(false);
                runtime.stop();
                held.add(runtime);
            }
        }
        WAITING.put(id, new Waiting(level, now + RitualRules.ANSWER_TICKS, shard.getX(), shard.getZ(), held, takes));
    }

    /** Whether a giving still waiting holds {@code runtime} still. */
    private static boolean waitingHolds(TremorRuntime runtime) {
        for (Waiting waiting : WAITING.values()) {
            if (waiting.held().contains(runtime)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether {@code entity} is another's now, never held, stopped or taken in for {@code player}'s giving or ritual:
     * one of a ritual's multitude, or in the frenzy of another player.
     */
    private static boolean othersOwn(ServerLevel level, TremorEntity entity, UUID player) {
        return holds(entity) || entity.frenzy() && !player.equals(Frenzy.playerOf(level, entity));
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
        level.playSound(null, shard.getX(), shard.getY(), shard.getZ(), TremorSounds.THUMP.get(), SoundSource.HOSTILE,
                1.2F + 0.2F * n, 1.0F - 0.06F * n);
    }

    /**
     * Shards one player gave and not answered yet: in which level, when the answer comes, where the latest went under,
     * the tremors near held still meanwhile, and every shard of this giving.
     */
    private record Waiting(ServerLevel level, long due, double x, double z, List<TremorRuntime> held,
                           List<RitualRules.Take> takes) {
    }

    /** The givings waiting for their answer, by their thrower. */
    private static final Map<UUID, Waiting> WAITING = new LinkedHashMap<>();

    /**
     * Starts the ritual for {@code player} (also {@code /tremor ritual}); false if theirs runs already. With
     * a {@code focus} (a film's {@code /tremor ritual at}), they close on that place and the huge one rolls over it
     * instead of the player, who is not held and is taken all the same once it is covered: a camera can watch from
     * aside.
     */
    public static boolean start(ServerPlayer player, net.minecraft.world.phys.Vec3 focus) {
        return start(player, focus, RitualRules.CALL_SHARDS);
    }

    /** {@link #start(ServerPlayer, net.minecraft.world.phys.Vec3)} for {@code shards} given (a rift from 16 on). */
    public static boolean start(ServerPlayer player, net.minecraft.world.phys.Vec3 focus, int shards) {
        ServerLevel level = player.serverLevel();
        if (RITUALS.containsKey(player.getUUID()) || tremor.TremorSwitch.off(level)
                || tremor.TremorSwitch.peaceful(level) || tremor.depth.TrialRules.busy(player)) {
            return false;
        }
        State state = new State(player, focus, level.getGameTime(), new Random(level.getRandom().nextLong()));
        state.shards = shards;
        RITUALS.put(state.player, state);
        // From this moment the player is held, wherever they are: the oil wells up under their feet.
        state.bog = focus == null ? Bog.open(player) : Bog.show(level, focus);
        Frenzy.calm(player); // their own frenzy; another player's goes on
        net.minecraft.world.phys.Vec3 p = state.at(player);
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            if (runtime.entity() != null && TremorManager.horizontal(runtime.entity(), p.x, p.z)
                    <= NEAR && Joining.free(runtime) && !othersOwn(level, runtime.entity(), state.player)) {
                runtime.stop(); // the stillness: nothing moves
            }
        }
        PacketDistributor.sendToPlayer(player, new TremorRitualPayload(true));
        tremor.advancement.TremorTriggers.fire(tremor.advancement.TremorTriggers.RITUAL, player);
        tremor.sound.TrialCues.ritualHush(player);
        Tremor.LOGGER.info("Ritual: called for {} at {} {} by {} shards; {} tremors will rise",
                player.getGameProfile().getName(), (int) player.getX(), (int) player.getZ(), shards,
                state.risers.size());
        tell(player, "ritual: STILL"); // the status words of the first pass, which the older scripts wait for
        return true;
    }

    /**
     * {@code /tremor ritual stop}, or peaceful ({@code why}): ends every ritual of the level, the multitudes let go.
     * Returns how many.
     */
    public static int stop(ServerLevel level, String why) {
        int stopped = 0;
        for (State state : List.copyOf(RITUALS.values())) {
            if (state.level == level) {
                end(level, state, why);
                stopped++;
            }
        }
        return stopped;
    }

    /** Whether a ritual is running for {@code player}: its taking is the ritual's, nothing else may take them. */
    public static boolean calls(ServerPlayer player) {
        State state = RITUALS.get(player.getUUID());
        return state != null && state.level == player.serverLevel();
    }

    /** Whether {@code entity} is one of a ritual's multitude: it strikes nobody ({@link TremorMind}). */
    static boolean holds(TremorEntity entity) {
        for (State state : RITUALS.values()) {
            for (TremorRuntime member : state.members) {
                if (member.entity() == entity) {
                    return true;
                }
            }
            for (Pour pour : state.pours) {
                if (pour.giver().entity() == entity) {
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
        for (Map.Entry<UUID, Waiting> entry : List.copyOf(WAITING.entrySet())) {
            Waiting waiting = entry.getValue();
            if (waiting.level() != level || now < waiting.due()) {
                continue;
            }
            WAITING.remove(entry.getKey());
            for (TremorRuntime held : waiting.held()) {
                // Not one another giving still holds, nor one another's ritual has taken in meanwhile.
                if (held.entity() != null && !waitingHolds(held) && !holds(held.entity())) {
                    held.setAi(true);
                }
            }
            int gathered = RitualRules.gathered(waiting.takes(), waiting.x(), waiting.z());
            ServerPlayer thrower = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (thrower != null && !RITUALS.containsKey(entry.getKey())) {
                if (gathered >= RitualRules.CALL_SHARDS) {
                    start(thrower, null, gathered);
                } else {
                    Frenzy.begin(level, thrower, gathered); // too few for a call: the frenzy of a few shards
                }
            }
        }
        for (State state : List.copyOf(RITUALS.values())) {
            if (state.level == level && RITUALS.get(state.player) == state) {
                tick(level, state, now);
            }
        }
    }

    /** One tick of one ritual. */
    private static void tick(ServerLevel level, State state, long now) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(state.player);
        boolean there = player != null && player.isAlive() && player.level() == level;
        if (there && state.focus == null) {
            // Held every tick, whatever the phase; at the taking the mud gives way under them as the screen goes dark.
            state.bog.tick(player, state.phase != Phase.TAKEN ? 0
                    : (now - state.coveredAt) / (double) RitualRules.TAKE_TICKS);
        }
        if (state.phase == Phase.TAKEN) {
            if (now - state.coveredAt >= RitualRules.TAKE_TICKS) {
                take(level, state, player);
            }
            return;
        }
        if (!there) {
            end(level, state, "its player is gone", true);
            return;
        }
        if (now - state.started > RitualRules.GIVE_UP_TICKS) {
            // Whatever held the multitude up, the outcome is the same: the oil has the player and takes them itself.
            cover(state, player, now, "it took too long: the oil takes them itself");
            return;
        }
        state.members.removeIf(m -> m.entity() == null || m.entity().leaving() || m.entity().absorbed()
                || !TremorManager.runs(level, m));
        flow(state, now);
        switch (state.phase) {
            case HELD -> {
                if (now - state.phaseSince >= RitualRules.HOLD_TICKS) {
                    rise(level, state, player, now);
                }
            }
            case CLOSING -> closing(level, state, player, now);
            case GATHERING -> gathering(level, state, player, now);
            case TAKING -> taking(level, state, player, now);
            default -> {
            }
        }
    }

    /** The hold has lasted its while: the tremors near join the multitude, and the silence lifts as the first rises. */
    private static void rise(ServerLevel level, State state, ServerPlayer player, long now) {
        net.minecraft.world.phys.Vec3 p = state.at(player);
        state.phase = Phase.CLOSING;
        state.phaseSince = now;
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            if (runtime.entity() != null && TremorManager.horizontal(runtime.entity(), p.x, p.z)
                    <= NEAR && Joining.free(runtime) && !othersOwn(level, runtime.entity(), state.player)) {
                enlist(state, runtime);
            }
        }
        PacketDistributor.sendToPlayer(player, new TremorRitualPayload(false));
        tremor.sound.TrialCues.ritualCall(level, p.x, p.y, p.z); // the multitude rising far round the place
        tell(player, "ritual: RISING");
    }

    /**
     * The multitude rises, each at its moment, and comes straight in to circle the player; those that come near each
     * other flow together. Once nearly all are near (or the time for it is up) the gathering begins.
     */
    private static void closing(ServerLevel level, State state, ServerPlayer player, long now) {
        net.minecraft.world.phys.Vec3 p = state.at(player);
        long since = now - state.phaseSince;
        while (state.next < state.risers.size() && state.risers.get(state.next).delay() <= since) {
            RitualRules.Riser riser = state.risers.get(state.next++);
            TremorEntity risen = null;
            for (int attempt = 0; attempt <= RETRIES.length && risen == null; attempt++) {
                double d = riser.distance() + (attempt == 0 ? 0 : RETRIES[attempt - 1]);
                double x = p.x + Math.cos(riser.angle()) * d, z = p.z + Math.sin(riser.angle()) * d;
                // Natural: once the player is gone and nobody is near, its halves leave by themselves.
                risen = TremorManager.spawn(level, BlockPos.containing(x, p.y, z), true, false);
                if (risen == null) {
                    // No ground at the player's own height there (they stand on a pillar, in a pit, under a hill):
                    // it rises on the open ground of that place, wherever that lies.
                    risen = TremorManager.spawn(level, BlockPos.containing(x, top(level, x, z), z), true, false);
                }
            }
            TremorRuntime runtime = risen == null ? null : TremorManager.byInstance(level, risen.instance());
            if (runtime != null) {
                enlist(state, runtime);
                Vec3 at = risen.crawler().position();
                level.playSound(null, at.x(), at.y(), at.z(), TremorSounds.CRACK.get(), SoundSource.HOSTILE, 4.0F,
                        0.5F + level.random.nextFloat() * 0.25F);
            } else {
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Ritual: no ground for one of the multitude %.0f blocks "
                        + "off (way %.0f degrees)", riser.distance(), Math.toDegrees(riser.angle())));
            }
        }
        boolean allRisen = state.next >= state.risers.size();
        if (allRisen && state.members.isEmpty() && state.pours.isEmpty()) {
            alone(state, player, now, "none of the multitude could rise");
            return;
        }
        if (since % AIM_TICKS != 0) {
            return;
        }
        meet(state, now);
        int far = 0;
        for (TremorRuntime member : state.members) {
            Vec3 at = member.entity().crawler().position();
            double d = Math.hypot(at.x() - p.x, at.z() - p.z);
            if (d > RitualRules.RING_LEAST + RitualRules.GATHER_SLACK) {
                far++;
            }
            member.entity().speedCap = smooth(member.entity(), false);
            // Straight in; there, round the player, each its own way, until all gather.
            double[] to = d > RitualRules.RING_LEAST + 2
                    ? RitualRules.onRing(at.x(), at.z(), p.x, p.z, RitualRules.RING_LEAST)
                    : RitualRules.circle(at.x(), at.z(), p.x, p.z, RitualRules.RING_LEAST,
                    (member.entity().instance() % 2 == 0 ? 1 : -1) * RitualRules.CIRCLE_STEP);
            send(level, state, member, to, p.y);
        }
        if (allRisen && (far <= RitualRules.STRAGGLERS || since > RitualRules.CLOSE_CAP_TICKS)) {
            state.phase = Phase.GATHERING;
            state.phaseSince = now;
            // In front of the player as they look now; for a film's focus, on the camera's side of it.
            state.gatherYaw = state.focus == null ? player.getYRot()
                    : Math.toDegrees(Math.atan2(-(player.getX() - p.x), player.getZ() - p.z));
            Tremor.LOGGER.info("Ritual: {} of the multitude gather in front of {}", state.members.size(),
                    player.getGameProfile().getName());
            tell(player, "ritual: GATHERING");
            // Those on the far side do not go the long way round: each flows at once into the nearest one that is
            // nearer the gathering place, the farthest first, so the ring falls in toward the front.
            double[] gather = RitualRules.gatherAt(p.x, p.z, state.gatherYaw, RitualRules.RING_LEAST);
            List<TremorRuntime> farthestFirst = new ArrayList<>(state.members);
            farthestFirst.sort((a, b) -> Double.compare(round(b, p, gather), round(a, p, gather)));
            for (TremorRuntime member : farthestFirst) {
                double round = round(member, p, gather);
                if (round <= RitualRules.FAR_SIDE) {
                    break;
                }
                Vec3 at = member.entity().crawler().position();
                TremorRuntime nearest = null;
                for (TremorRuntime other : state.members) {
                    if (other != member && round(other, p, gather) < round && (nearest == null
                            || TremorManager.horizontal(other.entity(), at.x(), at.z())
                            < TremorManager.horizontal(nearest.entity(), at.x(), at.z()))) {
                        nearest = other;
                    }
                }
                if (nearest != null) {
                    pour(state, member, nearest, now);
                }
            }

        }
    }

    /**
     * What is left of the multitude goes round the player to the place in front of them and flows together there;
     * once it is one hill, whole, that one comes for the player.
     */
    private static void gathering(ServerLevel level, State state, ServerPlayer player, long now) {
        net.minecraft.world.phys.Vec3 p = state.at(player);
        long since = now - state.phaseSince;
        if (state.members.isEmpty() && state.pours.isEmpty()) {
            alone(state, player, now, "the multitude is gone");
            return;
        }
        if (state.members.size() == 1) {
            // One hill is left, the last of the others still flowing into it: it comes while it grows.
            state.phase = Phase.TAKING;
            state.phaseSince = now;
            state.huge = state.members.get(0);
            TremorEntity huge = state.huge.entity();
            Vec3 at = huge.crawler().position();
            level.playSound(null, at.x(), at.y(), at.z(), TremorSounds.RAGE.get(), SoundSource.HOSTILE, 4.0F, 0.6F);
            tremor.sound.TrialCues.ritualRoar(level, at.x(), top(level, at.x(), at.z()), at.z());
            Tremor.LOGGER.info("Ritual: one huge tremor #{} of mass {} is left; it comes for {}", huge.instance(),
                    huge.mass(), player.getGameProfile().getName());
            tell(player, "ritual: TAKING");
            return;
        }
        if (since % AIM_TICKS != 0) {
            return;
        }
        if (since > RitualRules.GATHER_CAP_TICKS && state.members.size() > 1) {
            // Hurried: the rest flow into the heaviest from wherever they are.
            TremorRuntime heaviest = state.members.get(0);
            for (TremorRuntime member : state.members) {
                if (Mass.firstKeeps(member.entity().mass(), member.entity().instance(), heaviest.entity().mass(),
                        heaviest.entity().instance())) {
                    heaviest = member;
                }
            }
            for (TremorRuntime member : List.copyOf(state.members)) {
                if (member != heaviest) {
                    pour(state, member, heaviest, now);
                }
            }
            return;
        }
        meet(state, now);
        double[] gather = RitualRules.gatherAt(p.x, p.z, state.gatherYaw, RitualRules.RING_LEAST);
        for (TremorRuntime member : state.members) {
            Vec3 at = member.entity().crawler().position();
            member.entity().speedCap = smooth(member.entity(), false);
            send(level, state, member, RitualRules.toward(at.x(), at.z(), p.x, p.z, gather[0], gather[1],
                    RitualRules.RING_LEAST, RitualRules.CIRCLE_STEP), p.y);
        }
    }

    /** The huge one comes over the player; with none, the oil takes them itself a little later. */
    private static void taking(ServerLevel level, State state, ServerPlayer player, long now) {
        net.minecraft.world.phys.Vec3 p = state.at(player);
        TremorEntity huge = state.huge == null ? null : state.huge.entity();
        if (huge == null || !state.members.contains(state.huge)) {
            // No huge one (none could rise, or it is gone): the outcome is the same, a little later.
            if (now - state.phaseSince >= RitualRules.ALONE_TICKS) {
                cover(state, player, now, "no huge one: the oil takes them itself");
            }
            return;
        }
        Vec3 at = huge.crawler().position();
        double side = huge.shape().sigmaSide();
        double d = Math.hypot(at.x() - p.x, at.z() - p.z);
        // Sideways only: its middle may be far below the player (they stand on a pillar, on a roof) or above (in a
        // pit, a cellar); the oil that holds them is its own and draws them under all the same.
        if (d <= RitualRules.COVER_SIDES * side) {
            cover(state, player, now, "the huge one has them under it");
            return;
        }
        if (now - state.phaseSince > RitualRules.TAKE_CAP_TICKS) {
            cover(state, player, now, "the huge one could not reach them: the oil takes them itself");
            return;
        }
        if ((now - state.phaseSince) % AIM_TICKS == 0) {
            huge.speedCap = Math.min(RitualRules.TAKE_SPEED, smooth(huge, false));
            send(level, state, state.huge, RitualRules.past(at.x(), at.z(), p.x, p.z, side), p.y);
        }
    }

    /** No huge one will come ({@code why}): the taking is the oil's alone ({@link #taking}). */
    private static void alone(State state, ServerPlayer player, long now, String why) {
        state.phase = Phase.TAKING;
        state.phaseSince = now;
        state.huge = null;
        Tremor.LOGGER.info("Ritual: {}; the oil will take {} itself", why, player.getGameProfile().getName());
        tell(player, "ritual: TAKING");
    }

    /**
     * The taking begins, whatever brought it on ({@code why}: the huge one over the player, or the time the ritual
     * allows itself run out): the screen goes dark on the player's client while the bog draws them under
     * ({@link Bog#tick}), and {@link RitualRules#TAKE_TICKS} later they are taken ({@link #take}). Nothing a player
     * does after the call keeps this from coming.
     */
    private static void cover(State state, ServerPlayer player, long now, String why) {
        state.phase = Phase.TAKEN;
        state.coveredAt = now;
        state.place = BlockPos.containing(state.at(player));
        PacketDistributor.sendToPlayer(player, new TremorBlackoutPayload(true, RitualRules.CLOSE_TICKS));
        Tremor.LOGGER.info("Ritual: {} is taken ({}), {} s after the call", player.getGameProfile().getName(), why,
                String.format(Locale.ROOT, "%.1f", (now - state.started) / 20.0));
    }

    /**
     * Under the black: into the wasteland, on into the Depth when it sinks (the whole trial, as {@code /tremor wasteland
     * enter depth}); the huge one rolls on, calm, and the ritual is over.
     */
    private static void take(ServerLevel level, State state, ServerPlayer player) {
        // The trial's pool and the way home go where they stood on the ground as the oil took hold, not two blocks down
        // in its mud: home was in the ground, and with no column of oil to rise through there they came back buried
        // (the owner, 2026-12-20: «могло слегка в блоках зажевать»).
        net.minecraft.world.phys.Vec3 held = state.focus == null ? state.bog.at() : null;
        net.minecraft.world.phys.Vec3 stood = player == null ? null : held != null ? held : player.position();
        boolean taken = player != null && player.isAlive() && player.level() == level
                && tremor.wasteland.Wasteland.enter(player, null, true, stood);
        if (player != null && !taken) {
            PacketDistributor.sendToPlayer(player, new TremorBlackoutPayload(false, RitualRules.CLOSE_TICKS));
        }
        if (taken) {
            tear(level, state, stood); // they are gone under the black: nobody falls into it
        }
        end(level, state, taken ? "the player is taken into the wasteland" : "the player could not be taken");
    }

    /** The oil pool the trial leaves where the player stood ({@code Lairs.taken}) is spared this far (blocks). */
    static final double POOL_SPARED = tremor.core.lair.LairRules.POOL_RADIUS + 2;

    /**
     * Too many shards given ({@link RitualRules#riftLength}): the ground does not hold and a rift opens through the
     * ritual's place along the line the huge one came (from it to the place, else the way the gathering lay), moved
     * sideways off that line as little as spares the pool round {@code stood}, so the lair to be keeps whole ground at
     * the rift's lip.
     */
    private static void tear(ServerLevel level, State state, net.minecraft.world.phys.Vec3 stood) {
        int length = RitualRules.riftLength(state.shards);
        if (state.place == null) {
            return;
        }
        if (length == 0) {
            Tremor.LOGGER.info("Ritual: {} shards given, the ground holds", state.shards);
            return;
        }
        double yaw = state.gatherYaw;
        if (state.huge != null && state.huge.entity() != null) {
            Vec3 h = state.huge.entity().crawler().position();
            double dx = h.x() - (state.place.getX() + 0.5), dz = h.z() - (state.place.getZ() + 0.5);
            if (dx * dx + dz * dz > 1) {
                yaw = Math.toDegrees(Math.atan2(-dx, dz)); // Minecraft's: 0 faces south, 90 west
            }
        }
        tremor.awakening.RiftShape rift = new tremor.awakening.RiftShape(length, yaw,
                state.place.asLong() ^ level.getSeed());
        double px = stood == null ? 0 : stood.x - (state.place.getX() + 0.5);
        double pz = stood == null ? 0 : stood.z - (state.place.getZ() + 0.5);
        int[] shift = rift.sparing(px, pz, POOL_SPARED);
        if (shift == null) {
            Tremor.LOGGER.info("Ritual: {} shards given, but no rift spares the pool at {}", state.shards,
                    state.place.toShortString());
            return;
        }
        BlockPos top = state.place.offset(shift[0], 0, shift[1]);
        Tremor.LOGGER.info("Ritual: {} shards given, more than the ground holds: a rift {} long along yaw {} at {}, "
                        + "{} blocks aside of the place to spare the pool", state.shards, length,
                String.format(Locale.ROOT, "%.0f", yaw), top.toShortString(),
                String.format(Locale.ROOT, "%.1f", Math.hypot(shift[0], shift[1])));
        tremor.awakening.Craters.rift(level, top, rift, "too many shards", () -> true, crater -> {
        });
    }

    // ---- the multitude ----

    /**
     * One of the multitude: brain off, hunting, its anger held, strikes nobody, in the ritual's hands, and as fast as
     * the ritual's rush ({@link RitualRules#RUSH_SPEED}).
     */
    private static void enlist(State state, TremorRuntime runtime) {
        if (state.members.contains(runtime)) {
            return;
        }
        runtime.setAi(false);
        if (runtime.entity().stage() != Stage.HUNTING) {
            runtime.forceStage(Stage.HUNTING);
        }
        runtime.holdAnger(true);
        runtime.setParam(Param.SPEED, RitualRules.RUSH_SPEED);
        runtime.setParam(Param.ACCELERATION, RitualRules.RUSH_ACCELERATION);
        state.members.add(runtime);
    }

    /**
     * The fastest one of the multitude may crawl as its hill is now ({@link RitualRules#smoothSpeed}), so that no
     * block of it rises faster than the renderer's watch allows a hill's: by the height it has, or is growing to,
     * whichever is more, and a share less for what its growing adds to its crawling; one flowing into another
     * ({@code pouring}) a good deal less, since its own hill sinks under it as it goes.
     */
    static double smooth(TremorEntity entity, boolean pouring) {
        tremor.core.shape.BumpParams shape = entity.shape();
        double height = Math.max(entity.crawler().amplitude(), Math.max(shape.amplitude(), Mass.height(
                entity.params().bumpParams().amplitude(), entity.mass()))
                * tremor.config.TremorConfig.COMMON.amplitudeFactor(entity.stage()));
        return (pouring ? RitualRules.POURING_SHARE : RitualRules.GROWING_SHARE)
                * RitualRules.smoothSpeed(height, shape.sigmaFront());
    }

    /** How far round the player at {@code p} one of the multitude is from the gathering place (radians). */
    private static double round(TremorRuntime member, net.minecraft.world.phys.Vec3 p, double[] gather) {
        Vec3 at = member.entity().crawler().position();
        return RitualRules.round(at.x(), at.z(), p.x, p.z, gather[0], gather[1]);
    }

    /** Those of the multitude that have come near each other start to flow together, the lighter into the heavier. */
    private static void meet(State state, long now) {
        int n = state.members.size();
        double[][] xz = new double[n][];
        double[] reach = new double[n];
        for (int i = 0; i < n; i++) {
            TremorEntity entity = state.members.get(i).entity();
            Vec3 at = entity.crawler().position();
            xz[i] = new double[]{at.x(), at.z()};
            reach[i] = RitualRules.CONTACT_SIDES * entity.shape().sigmaSide();
        }
        List<TremorRuntime[]> meeting = new ArrayList<>();
        for (int[] pair : RitualRules.pairs(xz, reach)) {
            TremorRuntime a = state.members.get(pair[0]), b = state.members.get(pair[1]);
            boolean aKeeps = Mass.firstKeeps(a.entity().mass(), a.entity().instance(), b.entity().mass(),
                    b.entity().instance());
            meeting.add(aKeeps ? new TremorRuntime[]{b, a} : new TremorRuntime[]{a, b});
        }
        for (TremorRuntime[] pair : meeting) {
            pour(state, pair[0], pair[1], now);
        }
    }

    /**
     * {@code giver} starts to flow into {@code keeper}, both on the move: the keeper has the mass of both from now on
     * and grows to it over {@link RitualRules#POUR_TICKS} while the giver shrinks to nothing and follows it
     * ({@link #flow}). The joining of two tremors that stop for it ({@link Joining}) takes four seconds a pair; a
     * multitude closing in ten has no time to stand.
     */
    private static void pour(State state, TremorRuntime giver, TremorRuntime keeper, long now) {
        state.members.remove(giver);
        state.sent.remove(giver);
        state.pours.add(pour(giver, keeper, now, "Ritual"));
    }

    /**
     * {@code giver} starts to flow into {@code keeper} on the move ({@code who}: whose, for the log), as
     * {@link #pour(State, TremorRuntime, TremorRuntime, long)}; the caller keeps the pour and leads it on
     * ({@link #flow(List, long)}). Also a frenzy's few ({@link Frenzy}).
     */
    static Pour pour(TremorRuntime giver, TremorRuntime keeper, long now, String who) {
        TremorEntity g = giver.entity(), k = keeper.entity();
        int mass = k.mass() + g.mass();
        Tremor.LOGGER.info("{}: tremor #{} flows into tremor #{}: mass {} and {} make {}", who, g.instance(),
                k.instance(), g.mass(), k.mass(), mass);
        k.setMass(mass);
        Vec3 joined = k.crawler().position(); // heard from the ground over it: the crawler runs far under the surface
        tremor.sound.TrialCues.ritualJoin(keeper.level(), joined.x(), top(keeper.level(), joined.x(), joined.z()),
                joined.z(), mass);
        k.easeMass(k.shownMass(), mass, now, RitualRules.POUR_TICKS);
        g.easeMass(g.shownMass(), 0, now, RitualRules.POUR_TICKS);
        // Its height keeps up with its mass: lagging a third of a second behind (a tremor's own smoothing), the hill
        // was still two blocks high when it was narrowed to a spike, and that spike crawling jumped the ground.
        giver.setParam(Param.AMPLITUDE_SMOOTHING, RitualRules.POUR_SMOOTHING);
        return new Pour(giver, keeper, now);
    }

    /**
     * One tick of those flowing into others: each follows the one it flows into, no faster than brings it there as
     * its own hill is gone (sooner, the two hills drawn one on the other stood up as a tower), and is removed once
     * nothing of it is left to see.
     */
    private static void flow(State state, long now) {
        flow(state.pours, now);
    }

    /** {@link #flow(State, long)} for any pours ({@link #pour(TremorRuntime, TremorRuntime, long, String)}). */
    static void flow(List<Pour> pours, long now) {
        for (Iterator<Pour> it = pours.iterator(); it.hasNext(); ) {
            Pour pour = it.next();
            TremorEntity g = pour.giver().entity(), k = pour.keeper().entity();
            long since = now - pour.since();
            if (g == null) {
                it.remove();
            } else if (k == null || !g.massEasing(now) && (g.crawler().amplitude() < GONE_HEIGHT
                    || since > RitualRules.POUR_TICKS + GONE_TICKS)) {
                TremorManager.despawn(pour.giver());
                it.remove();
            } else if (since % AIM_TICKS == 0) {
                Vec3 at = k.crawler().position();
                double left = Math.max(AIM_TICKS, RitualRules.POUR_TICKS - since) / 20.0;
                g.speedCap = Math.min(smooth(g, true),
                        k.crawler().speed() + TremorManager.horizontal(g, at.x(), at.z()) / left);


                long goal = pour.giver().snap(BlockPos.containing(at.x(), at.y(), at.z()));
                if (goal != SurfaceGraph.NO_NODE) {
                    pour.giver().moveTo(goal, null);
                }
            }
        }
    }

    /**
     * Sends one of the multitude to {@code to} ({@code {x, z}}) on the ground there, at the player's height {@code y}
     * if there is ground at it and else on the open ground of that place; not again while where it should go has
     * hardly moved and it is still on its way.
     */
    private static void send(ServerLevel level, State state, TremorRuntime runtime, double[] to, double y) {
        double[] last = state.sent.get(runtime);
        if (last != null && Math.hypot(last[0] - to[0], last[1] - to[1]) < REAIM && runtime.entity().target() != null) {
            return;
        }
        long goal = runtime.snap(BlockPos.containing(to[0], y, to[1]));
        if (goal == SurfaceGraph.NO_NODE) {
            goal = runtime.snap(BlockPos.containing(to[0], top(level, to[0], to[1]), to[1]));
        }
        if (goal != SurfaceGraph.NO_NODE && runtime.moveTo(goal, null)) {
            state.sent.put(runtime, to);
        }
    }

    /** The height just over the open ground of the column at {@code x, z} (leaves do not count). */
    private static int top(ServerLevel level, double x, double z) {
        return level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                net.minecraft.util.Mth.floor(x), net.minecraft.util.Mth.floor(z));
    }

    /**
     * The ritual is over: the multitude left as it is gets its brain and its own pace back, calm, and is free; what
     * was flowing into another is gone with it; the oil lets go.
     */
    private static void end(ServerLevel level, State state, String why) {
        end(level, state, why, false);
    }

    /** {@link #end}; {@code gone}: its player left, the multitude goes down at once instead of wandering on. */
    private static void end(ServerLevel level, State state, String why, boolean gone) {
        RITUALS.remove(state.player);
        for (Pour pour : state.pours) {
            if (pour.giver().entity() != null) {
                TremorManager.despawn(pour.giver());
            }
        }
        for (TremorRuntime member : state.members) {
            TremorEntity entity = member.entity();
            if (entity == null) {
                continue;
            }
            entity.speedCap = Double.POSITIVE_INFINITY;
            member.resetParams();
            member.holdAnger(false);
            if (member == state.huge && state.phase == Phase.TAKEN) {
                member.forceStage(Stage.DORMANT); // it has what it came for
            }
            member.setAi(true);
            if (gone) {
                entity.setLeaving(true); // nobody left to come for: it sinks and is gone, as a leaving one does
                member.dropTarget(entity);
            }
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(state.player);
        state.bog.close(player); // the oil lets go and draws back, the ground it softened comes back
        if (player != null) {
            PacketDistributor.sendToPlayer(player, new TremorRitualPayload(false));
            tell(player, "ritual: OVER");
        }
        Tremor.LOGGER.info("Ritual: over ({}), {} of the multitude left", why, state.members.size());
    }

    /** For the autotest's waitfor ({@link tremor.command.ScriptStatus}). */
    private static void tell(ServerPlayer player, String text) {
        tremor.command.ScriptStatus.bar(player, text);
    }

    /**
     * The server stops, before the level is saved (a quit in single player): every ritual ends as when its player is
     * gone, its multitude going down, and every giving still waiting lets go of what it holds. Nothing of a ritual
     * outlives the server, but what it held was saved held: each of the multitude with its brain off and at the
     * ritual's rush, and stood where the save found it for good once the world was opened again (ritual-relog-*.txt).
     */
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        for (Waiting waiting : WAITING.values()) {
            for (TremorRuntime held : waiting.held()) {
                if (held.entity() != null) {
                    held.setAi(true);
                }
            }
        }
        WAITING.clear();
        for (State state : List.copyOf(RITUALS.values())) {
            end(state.level, state, "the server stops", true);
        }
    }

    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        RITUALS.clear();
        WAITING.clear();
    }
}
