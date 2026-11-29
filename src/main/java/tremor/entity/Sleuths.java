package tremor.entity;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import tremor.Tremor;
import tremor.awakening.AwakeningManager;
import tremor.core.behavior.Mass;
import tremor.core.behavior.PoliceRules;
import tremor.core.math.Vec3;
import tremor.hollow.HollowDimension;
import tremor.world.LevelVoxelView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * The sleuths (a prototype for 1.5.0; an old note of the user's, and his words of 2026-11-12): points of dust that crawl
 * over the ground and squeak when they come under a player's feet, calling the big tremor. A huge tremor that lost the
 * player scatters {@value #MIN}..{@value #MAX} of them around where it last heard them, within {@value #RADIUS} blocks
 * (the owner, 2026-11-28: far more over a wider area; then even more, "so that it is really hard for the player to get
 * through, the floor is nearly clear"), on floors, walls and roofs ({@link PoliceRules#scatter}: at random, the floor
 * more often than the roof, no two nearer than {@value #SPACING}); each wanders its own small area on ragged, random
 * paths at about a block a second, from face to face of the ground ({@link PoliceRules.Dust}), the ground bulging over
 * it ({@link SleuthLook}). Whenever one comes under the feet of a player who could be taken
 * ({@link AwakeningManager#takeable}), crouching or standing still makes no difference, or one on a wall or the roof
 * touches them ({@link PoliceRules#touches}), it squeaks,
 * bursts into dust and is gone, and the place is marked for its tremor: a huge one's police answer it
 * ({@link Police#answer}), any other hears it there as from a listener. They cannot be disarmed: neither a carpet nor
 * breaking their block does anything; one sees them coming and steps out of the way. They live
 * {@value #LIFETIME_SECONDS} s, go with their tremor and are not saved. Server thread only; every number here is
 * provisional.
 */
public final class Sleuths {
    /** A huge tremor that lost the player scatters this many at the least... */
    static final int MIN = 96;
    /** ...and at the most. */
    static final int MAX = 128;
    /** Around where it last heard the player, this far at most (blocks), no two nearer than this. */
    static final double RADIUS = 32;
    static final double SPACING = 2;
    static final int PLACE_TRIES = 2400;
    static final int LIFETIME_SECONDS = 240;
    static final double TICK_SECONDS = 0.05;

    private static final class Sleuth {
        final TremorRuntime owner;
        final PoliceRules.Dust dust;
        final long until;
        final SleuthLook look = new SleuthLook();

        Sleuth(TremorRuntime owner, PoliceRules.Dust dust, long until) {
            this.owner = owner;
            this.dust = dust;
            this.until = until;
        }
    }

    private static final Map<ServerLevel, List<Sleuth>> SLEUTHS = new HashMap<>();
    private static final Map<ServerLevel, SplittableRandom> RANDOMS = new HashMap<>();

    /**
     * In autotest runs only: what their words to the clients take on the wire, by player ({bytes, words}), logged every
     * {@value #TALLY_TICKS} ticks (the owner, 2026-11-28: they sent too much to each player near).
     */
    static final boolean TALLY = !System.getProperty("tremor.autotest", "").isBlank();
    static final int TALLY_TICKS = 200;
    /** A word's packet round it, uncompressed: the packet's id, the word's name (tremor:sleuth), the frame's two bytes. */
    private static final int FRAME = 1 + 14 + 2;
    private static final Map<String, long[]> SENT = new java.util.TreeMap<>();
    private static final net.minecraft.network.FriendlyByteBuf SCRATCH =
            new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());

    private Sleuths() {
    }

    /**
     * A scatter is laid at most this long a tick (nanoseconds), so that none of its ticks stands out: in one go it took a
     * tick of up to a tenth of a second, mostly in the islands' walks over ground not read yet (the owner, 2026-11-28:
     * "they need not all spawn in one tick"). The faces are drawn, then each is kept where its tremor can get and comes
     * up as a sleuth at once, so the crowd comes up over a few ticks.
     */
    static final long SLICE_NANOS = 3_000_000;
    /**
     * Between looks at the clock: this many draws of a face, or this many nodes of an island's walk (at 50 and 64 the
     * first scatter after the game starts, on code not yet compiled, ran a tick 4 ms past {@link #SLICE_NANOS}).
     */
    private static final int DRAWS_AT_ONCE = 10, NODES_AT_ONCE = 16;

    /** A scatter under way ({@link #SLICE_NANOS}). */
    private static final class Laying {
        final TremorRuntime owner;
        final Vec3 where;
        final int count;
        final double radius;
        final String why;
        final long home, until;
        final List<int[]> faces = new ArrayList<>();
        final Map<Long, Boolean> islands = new HashMap<>();
        final int[] by = new int[6];
        int draws, next, laid, ticks;
        tremor.core.graph.Islands.Walk walk;
        long nanos, longest;

        Laying(TremorRuntime owner, Vec3 where, int count, double radius, String why) {
            this.owner = owner;
            this.where = where;
            this.count = count;
            this.radius = radius;
            this.why = why;
            home = owner.entity() == null ? tremor.core.graph.SurfaceGraph.NO_NODE
                    : owner.graph().nearestNode(owner.entity().crawler().position(), 2);
            until = owner.level().getGameTime() + LIFETIME_SECONDS * 20L;
        }
    }

    private static final Map<ServerLevel, java.util.ArrayDeque<Laying>> LAYING = new HashMap<>();

    /**
     * {@code owner} scatters {@code count} sleuths on the ground around {@code where}, over the next few ticks (its log
     * line tells how many found room); false if none: in the hollow, while the mod is switched off.
     */
    static boolean scatter(TremorRuntime owner, Vec3 where, int count, String why) {
        return scatter(owner, where, count, RADIUS, why);
    }

    /** {@link #scatter(TremorRuntime, Vec3, int, String)} within {@code radius} of {@code where}. */
    static boolean scatter(TremorRuntime owner, Vec3 where, int count, double radius, String why) {
        ServerLevel level = owner.level();
        if (where == null || count <= 0 || HollowDimension.is(level) || tremor.TremorSwitch.off(level)) {
            return false;
        }
        LAYING.computeIfAbsent(level, key -> new java.util.ArrayDeque<>()).add(new Laying(owner, where, count, radius,
                why));
        return true;
    }

    /** A huge tremor lost the player around {@code where}: {@value #MIN}..{@value #MAX} sleuths there. */
    static boolean scatter(TremorRuntime owner, Vec3 where, String why) {
        return scatter(owner, where, MIN + owner.level().getRandom().nextInt(MAX - MIN + 1), why);
    }

    /** This tick's share of the scatters under way: {@link #SLICE_NANOS} in all. */
    private static void lay(ServerLevel level) {
        java.util.ArrayDeque<Laying> queue = LAYING.get(level);
        long end = System.nanoTime() + SLICE_NANOS;
        while (queue != null && !queue.isEmpty() && System.nanoTime() < end) {
            Laying s = queue.peek();
            if (s.owner.entity() == null || !TremorManager.runtimes(level).contains(s.owner) || lay(level, s, end)) {
                queue.poll();
            }
        }
    }

    /** Lays on {@code s} until {@code end} (System.nanoTime); true once it is all laid. */
    private static boolean lay(ServerLevel level, Laying s, long end) {
        long start = System.nanoTime();
        SplittableRandom random = random(level);
        LevelVoxelView view = new LevelVoxelView(level);
        tremor.core.graph.SurfaceGraph graph = s.owner.graph();
        boolean done = false;
        while (!done && System.nanoTime() < end) {
            if (s.draws < PLACE_TRIES && s.faces.size() < s.count) {
                int draws = Math.min(DRAWS_AT_ONCE, PLACE_TRIES - s.draws);
                PoliceRules.scatter(view, s.where.x(), s.where.y(), s.where.z(), s.radius, s.count,
                        Math.min(SPACING, s.radius), random, draws, s.faces);
                s.draws += draws;
            } else if (s.next < s.faces.size()) {
                // Never where its tremor cannot get (the floor of a sealed room, as listeners, the QA's B2).
                int[] f = s.faces.get(s.next);
                if (s.walk == null) {
                    long node = graph.nearestNode(new Vec3(f[0] + 0.5, f[1] + 0.5, f[2] + 0.5), 1);
                    if (node == tremor.core.graph.SurfaceGraph.NO_NODE) {
                        put(level, s, f, random); // no node near it: put, as it always was
                        s.next++;
                        continue;
                    }
                    s.walk = new tremor.core.graph.Islands.Walk(node, s.home, Listeners.ISLAND_LIMIT, s.islands);
                }
                Boolean open = s.walk.on(graph, NODES_AT_ONCE);
                if (open != null) {
                    if (open) {
                        put(level, s, f, random);
                    }
                    s.walk = null;
                    s.next++;
                }
            } else {
                done = true;
            }
        }
        long took = System.nanoTime() - start;
        s.nanos += took;
        s.longest = Math.max(s.longest, took);
        s.ticks++;
        if (done) {
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Tremor #%d in %s scatters %d sleuths around %.0f %.0f %.0f "
                            + "(%s): %d on floors, %d on walls, %d on roofs (%.1f ms over %d ticks, the longest %.1f ms)",
                    s.owner.entity().instance(), level.dimension().location(), s.laid, s.where.x(), s.where.y(),
                    s.where.z(), s.why, s.by[PoliceRules.UP], s.laid - s.by[PoliceRules.UP] - s.by[PoliceRules.DOWN],
                    s.by[PoliceRules.DOWN], s.nanos / 1e6, s.ticks, s.longest / 1e6));
        }
        return done;
    }

    /** A sleuth of {@code s} comes up on face {@code f}. */
    private static void put(ServerLevel level, Laying s, int[] f, SplittableRandom random) {
        SLEUTHS.computeIfAbsent(level, key -> new ArrayList<>()).add(new Sleuth(s.owner, new PoliceRules.Dust(f[0], f[1],
                f[2], f[3], random.nextDouble() * Math.PI * 2, 0.6 + random.nextDouble() * 0.8), s.until));
        s.by[f[3]]++;
        s.laid++;
    }

    /** How many sleuths of {@code owner} crawl now. */
    static int count(TremorRuntime owner) {
        List<Sleuth> all = SLEUTHS.get(owner.level());
        return all == null ? 0 : (int) all.stream().filter(s -> s.owner == owner).count();
    }

    /** Removes every sleuth of {@code level}; how many there were. */
    public static int clear(ServerLevel level) {
        LAYING.remove(level);
        List<Sleuth> all = SLEUTHS.remove(level);
        return all == null ? 0 : all.size();
    }

    /** Forgets every sleuth (the server stops). */
    static void clearAll() {
        LAYING.clear();
        SLEUTHS.clear();
        RANDOMS.clear();
    }

    /** Each tick (from {@link TremorManager}): the sleuths crawl, kick up dust, go off under feet, or go. */
    static void tick(ServerLevel level) {
        long now = level.getGameTime();
        tallied(level);
        lay(level);
        List<Sleuth> all = SLEUTHS.get(level);
        if (all == null || all.isEmpty()) {
            return;
        }
        if (tremor.TremorSwitch.off(level)) {
            clear(level);
            return;
        }
        LevelVoxelView view = new LevelVoxelView(level);
        SplittableRandom random = random(level);
        List<ServerPlayer> takeable = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (AwakeningManager.takeable(player)) {
                takeable.add(player);
            }
        }
        all.removeIf(s -> tick(level, view, random, s, takeable, now));
        send(level, all, now);
    }

    /** A sleuth gone this tick ({@link SleuthLook#gone}): told to the players near in this tick's word. */
    private record Gone(int id, double x, double y, double z) {
    }

    private static final List<Gone> GONE = new ArrayList<>();

    static void gone(int id, PoliceRules.Dust d) {
        GONE.add(new Gone(id, d.x(), d.y(), d.z()));
    }

    /**
     * This tick's word to each player ({@link tremor.network.TremorSleuthPayload}): where the sleuths within the sync
     * range of them are, every other tick as it always was (the clients draw them two ticks behind, moving between the
     * last two), and which are gone; one word for all of them (it was a word for each).
     */
    private static void send(ServerLevel level, List<Sleuth> all, long now) {
        boolean where = now % 2 == 0;
        if (!where && GONE.isEmpty()) {
            return;
        }
        double range = tremor.config.TremorConfig.COMMON.syncRange.get(), range2 = range * range;
        for (ServerPlayer player : level.players()) {
            int[] ids = new int[where ? all.size() : 0];
            double[] points = new double[ids.length * 3];
            int n = 0;
            for (int i = 0; i < ids.length; i++) {
                Sleuth s = all.get(i);
                PoliceRules.Dust d = s.dust;
                if (player.distanceToSqr(d.x(), d.y(), d.z()) <= range2) {
                    ids[n] = s.look.pixel();
                    points[3 * n] = d.x();
                    points[3 * n + 1] = d.y();
                    points[3 * n + 2] = d.z();
                    n++;
                }
            }
            int[] gone = GONE.stream().filter(g -> player.distanceToSqr(g.x(), g.y(), g.z()) <= range2)
                    .mapToInt(Gone::id).toArray();
            if (n > 0 || gone.length > 0) {
                tremor.network.TremorSleuthPayload word = new tremor.network.TremorSleuthPayload(now,
                        player.getBlockX(), player.getBlockY(), player.getBlockZ(), java.util.Arrays.copyOf(ids, n),
                        java.util.Arrays.copyOf(points, 3 * n), gone);
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, word);
                if (TALLY) {
                    tally(player, word);
                }
            }
        }
        GONE.clear();
    }

    /** One tick of a sleuth; true once it is gone. */
    private static boolean tick(ServerLevel level, LevelVoxelView view, SplittableRandom random, Sleuth s,
                                List<ServerPlayer> takeable, long now) {
        PoliceRules.Dust d = s.dust;
        if (!level.isLoaded(new BlockPos(d.bx(), d.by(), d.bz()))) {
            s.look.gone(d);
            return true; // left behind in a chunk that unloaded
        }
        TremorEntity owner = s.owner.entity();
        if (now >= s.until || owner == null || !TremorManager.runtimes(level).contains(s.owner)) {
            SleuthLook.puff(level, d, 3); // a last little puff of dust where it was
            s.look.gone(d);
            return true;
        }
        for (ServerPlayer player : takeable) {
            if (d.face() == PoliceRules.UP ? PoliceRules.underFeet(d.x(), d.by(), d.z(), player.getX(), player.getY(),
                    player.getZ()) : PoliceRules.touches(d.x(), d.y(), d.z(), player.getX(), player.getY(), player.getZ(),
                    player.getBbWidth(), player.getBbHeight())) {
                s.look.gone(d);
                goOff(level, s, player);
                return true;
            }
        }
        double pace = s.look.tick(level, d, random, now);
        if (pace > 0) {
            d.step(view, TICK_SECONDS * pace, random);
        }
        return false;
    }

    /**
     * It came under {@code player}'s feet (or touched them): a short high squeak and a burst of dust, and the place is
     * marked for its tremor: a huge one's police answer it, any other hears it there as from a listener.
     */
    private static void goOff(ServerLevel level, Sleuth s, ServerPlayer player) {
        PoliceRules.Dust d = s.dust;
        double y = d.y();
        RandomSource random = level.getRandom();
        level.playSound(null, d.x(), y, d.z(), SoundEvents.BAT_HURT, SoundSource.HOSTILE, 0.9f,
                1.7f + random.nextFloat() * 0.2f);
        level.playSound(null, d.x(), y, d.z(), SoundEvents.SCULK_CLICKING, SoundSource.HOSTILE, 0.8f, 1.5f);
        SleuthLook.puff(level, d, 24);
        Vec3 at = new Vec3(d.x(), y, d.z());
        TremorEntity owner = s.owner.entity();
        String answer;
        if (Mass.huge(owner.mass())) {
            answer = Police.answer(s.owner, at, player, Listeners.RELAY_ANGER, "a sleuth");
        } else {
            s.owner.relay(at, player, Listeners.RELAYED, Listeners.RELAY_ANGER, "sleuth");
            answer = "tremor #" + owner.instance() + " heard it there";
        }
        Tremor.LOGGER.info(String.format(Locale.ROOT, "A sleuth of tremor #%d in %s went off under %s at %.1f %.0f "
                        + "%.1f: %s", owner.instance(), level.dimension().location(), player.getGameProfile().getName(),
                d.x(), y, d.z(), answer));
    }

    private static SplittableRandom random(ServerLevel level) {
        return RANDOMS.computeIfAbsent(level, key -> new SplittableRandom(level.getRandom().nextLong()));
    }

    /**
     * {@link #TALLY}: {@code payload} went to {@code player}; its bytes as the network writes it, and read back as a
     * client over the network would (a single player's game passes the word as it is, never written).
     */
    private static void tally(ServerPlayer player, tremor.network.TremorSleuthPayload payload) {
        SCRATCH.clear();
        tremor.network.TremorSleuthPayload.STREAM_CODEC.encode(SCRATCH, payload);
        long[] sent = SENT.computeIfAbsent(player.getGameProfile().getName(), key -> new long[2]);
        sent[0] += SCRATCH.writerIndex() + FRAME;
        sent[1]++;
        tremor.network.TremorSleuthPayload back = tremor.network.TremorSleuthPayload.STREAM_CODEC.decode(SCRATCH);
        boolean same = back.gameTime() == payload.gameTime() && java.util.Arrays.equals(back.ids(), payload.ids())
                && java.util.Arrays.equals(back.gone(), payload.gone()) && SCRATCH.readableBytes() == 0;
        for (int i = 0; same && i < payload.points().length; i++) {
            same = Math.abs(back.points()[i] - payload.points()[i]) <= 0.5 / tremor.network.Compact.STEPS + 1e-9;
        }
        if (!same) {
            Tremor.LOGGER.error("A sleuths' word to {} read back otherwise than written", player.getGameProfile().getName());
        }
    }

    /** {@link #TALLY}: every {@value #TALLY_TICKS} ticks, what went to each player in them, a second (all levels). */
    private static void tallied(ServerLevel level) {
        if (!TALLY || SENT.isEmpty() || level.dimension() != net.minecraft.world.level.Level.OVERWORLD
                || level.getGameTime() % TALLY_TICKS != 0) {
            return;
        }
        StringBuilder text = new StringBuilder();
        double seconds = TALLY_TICKS * TICK_SECONDS;
        SENT.forEach((name, sent) -> text.append(String.format(Locale.ROOT, "; to %s %.0f bytes a second in %.0f words",
                name, sent[0] / seconds, sent[1] / seconds)));
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Sleuths: %d crawling%s",
                SLEUTHS.values().stream().mapToInt(List::size).sum(), text));
        SENT.clear();
    }

    /**
     * {@code /tremor sleuths [n] [radius]}: the tremor a command goes to (a police's: its huge one) scatters n sleuths
     * ({@value #MIN} to {@value #MAX}) within the radius ({@value #RADIUS} blocks) around whoever runs it.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("sleuths")
                .executes(ctx -> scatter(ctx, 0, RADIUS))
                .then(Commands.argument("count", IntegerArgumentType.integer(1, 256))
                        .executes(ctx -> scatter(ctx, IntegerArgumentType.getInteger(ctx, "count"), RADIUS))
                        .then(Commands.argument("radius", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0,
                                        64))
                                .executes(ctx -> scatter(ctx, IntegerArgumentType.getInteger(ctx, "count"),
                                        com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "radius")))));
    }

    private static int scatter(CommandContext<CommandSourceStack> ctx, int count, double radius) {
        CommandSourceStack source = ctx.getSource();
        TremorRuntime runtime = tremor.debug.DebugProbe.tremor(source.getLevel(), source.getPlayer(),
                source.getPosition().x, source.getPosition().y, source.getPosition().z);
        if (runtime == null || runtime.entity() == null) {
            source.sendFailure(Component.literal("No tremor here"));
            return 0;
        }
        TremorRuntime owner = Police.parent(runtime) != null ? Police.parent(runtime) : runtime;
        net.minecraft.world.phys.Vec3 p = source.getPosition();
        Vec3 where = new Vec3(p.x, p.y, p.z);
        int n = count > 0 ? count : MIN + source.getLevel().getRandom().nextInt(MAX - MIN + 1);
        if (!scatter(owner, where, n, radius, "a command")) {
            source.sendFailure(Component.literal("No sleuths here"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Tremor #%d scatters up to %d sleuths "
                + "around you", owner.entity().instance(), n)), false);
        return n;
    }
}
