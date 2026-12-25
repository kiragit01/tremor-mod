package tremor.lair;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.awakening.Craters;
import tremor.block.TremorBlocks;
import tremor.config.LairConfig;
import tremor.config.TremorConfig;
import tremor.core.lair.LairMounds;
import tremor.core.lair.LairPool;
import tremor.core.lair.LairRules;
import tremor.core.lair.LairStain;
import tremor.depth.Depth;
import tremor.entity.TremorEntity;
import tremor.entity.TremorManager;
import tremor.entity.TremorRuntime;
import tremor.fluid.TremorFluids;
import tremor.lair.LairData.Lair;
import tremor.network.TremorLairPayload;
import tremor.wasteland.Wasteland;
import tremor.world.TremorTags;

/**
 * What a death in the trial leaves in the ordinary world (the owner, 2026-11-13). From the moment a player is taken
 * ({@link #taken}) a pool of the creature's oil lies where they stood: a stain a few blocks across, drawn by every
 * client near pixel by pixel ({@link TremorLairPayload}, {@code tremor.client.lair.LairPaint}), nothing of the world
 * changed for it, kept with the level ({@link LairData}).
 * <ul>
 *   <li>A win ({@link #trialOver}): once the winner has come home through it the pool draws back into the ground and
 *   the place is cleansed: for a while no tremor rises by itself within a distance of it, and one that comes there
 *   sinks away ({@link #mayRise}, {@link #cleanse}).</li>
 *   <li>A death, which is every end of the run that is not a win ({@link LairRules#over}): the pool becomes a lair and
 *   grows by stages over game time ({@link LairRules}): the stain spreads all through each stage; from the second
 *   stage the ground sinks into a crater by the mod's own crater maker ({@link Craters}), wider and deeper at each
 *   stage; tremors rise out of its black and keep round it ({@link #home}, {@link #gathered}), and at the last stage
 *   a big one keeps to its middle and does not divide there ({@link #keepsWhole}).</li>
 *   <li>The way back: in the middle of a lair lies real oil, deep in its middle and shallow at its shore, on the
 *   ground or on the crater's bottom ({@link #lay}; put back exactly when the lair ends). A player who goes into the
 *   deep sinks, pulled by their own client, and once their eyes are under is taken into the trial again
 *   ({@link #sinking}).</li>
 *   <li>Only a win of a run entered through a lair, or coming home on its stain, ends it: its oil is put back, its
 *   stain draws back over a while, its tremors scatter, the place is cleansed; the crater stays as the land now is.</li>
 * </ul>
 * The trial takes one player at a time, so one run is open at a time. {@code /tremor lair make [seed]|grow|end|list|
 * clear} for films and tests. Server thread only; registered by {@link #register}.
 */
public final class Lairs {
    /** Players within this distance of a lair (blocks, across) are told of it. */
    static final double TRACK = 192;
    /** Tremors within the stain's reach and this much more are the lair's: they keep together there. */
    static final double HOLD_MORE = 28;
    /**
     * One sinking in a lair's oil is taken once sunk {@code lair.sinkDepth} under its surface; one not down there after
     * SINK_MOST ticks, or that the trial cannot take, is let go and not pulled again for SINK_AGAIN.
     */
    static final int SINK_MOST = 100, SINK_AGAIN = 100;
    /** A tremor of a lair rises this far from its middle at least (blocks), and a scattering one makes for this far off. */
    static final double RISE_LEAST = 7, SCATTER = 48;
    /** Every half second this many places of a lair's black are looked at for a plant or a leaf to die ({@link #wither}). */
    static final int WITHER_TRIES = 48;
    /** A heap column that cannot rise for a creature in it tries again this often (ticks), this many times. */
    static final int HEAP_RETRY_TICKS = 20, HEAP_RETRIES = 12;
    /**
     * A heap's display is a hair bigger than its block, so it covers the block laid under it, and stays this many ticks
     * after: the stain's paint takes a moment to reach a new block, which would flash its own colours meanwhile.
     */
    static final float HEAP_SCALE = 1.004F;
    static final int HEAP_HOLD = 10;
    /**
     * The pool mends what is done to it this often (ticks), answering this many places a turn, at random among them
     * (a crust that lies open is closed at once, or its oil would run).
     */
    static final int MEND_EVERY = 4, MEND_PER_TURN = 3;
    /** A block the pool swallows sinks this far (blocks) out of sight over this many ticks and more by chance. */
    static final float SWALLOW_DEPTH = 1.15F;
    static final int SWALLOW_TICKS = 16, SWALLOW_TICKS_MORE = 10;
    /** Written without neighbour updates, so the oil never runs and nothing round it drops. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** What each player has been told: the level it was in, and the version of each lair told. */
    private record Sent(ResourceKey<Level> level, Map<Integer, Integer> versions) {
    }

    private static final Map<UUID, Sent> SENT = new HashMap<>();
    /** Players sinking into a lair's oil: the lair and for how many ticks. */
    private static final Map<UUID, int[]> SINKING = new HashMap<>();
    /** Players the oil does not pull before a game time (let go a moment ago). */
    private static final Map<UUID, Long> NOT_BEFORE = new HashMap<>();
    /** Who came back from a lost run into the oil of which lair (its id), and for how many ticks they are out of it. */
    private static final Map<UUID, int[]> CAME_BACK = new HashMap<>();
    private static final int OUT_TICKS = 20;
    private static final Map<Lair, LairStain> STAINS = new java.util.WeakHashMap<>();

    /**
     * A column of a heap coming up out of the ground ({@link #heap}) or going back into it ({@link #unheap}): displays
     * of its blocks, all moving together, the real blocks laid under them at the end of a rise (taken at the start of a
     * sink), so what is drawn and what is there agree with no jump. Not saved.
     */
    private static final class Column {
        final ServerLevel level;
        final Lair lair;
        final boolean up;
        final List<BlockPos> cells;
        final List<BlockState> states;
        /** Where it comes from (or goes) against where it stands: toward the crater, down, turned about a level axis. */
        final float ox, oz, ax, az, angle;
        final int ticks;
        long at;
        int tries, step = -1;
        final List<net.minecraft.world.entity.Display.BlockDisplay> shown = new ArrayList<>();
        boolean[] laid;
        /**
         * A column of the lair's crater ({@link #cave}): its blocks were carved by the dig and are drawn by displays
         * from that tick on, which sink a block farther than its height, into the crater's new floor.
         */
        boolean carved;
        /** A crater's column in the stain's black: drawn as the oil's own block, as the paint drew its faces. */
        boolean oil;

        Column(ServerLevel level, Lair lair, boolean up, List<BlockPos> cells, List<BlockState> states, long at,
               int ticks, java.util.Random random) {
            this.level = level;
            this.lair = lair;
            this.up = up;
            this.cells = cells;
            this.states = states;
            this.at = at;
            this.ticks = ticks;
            // Each column its own way out of the crater's side, a little askew: never all along one axis.
            double inX = lair.x - cells.get(0).getX() - 0.5, inZ = lair.z - cells.get(0).getZ() - 0.5;
            double len = Math.max(0.01, Math.hypot(inX, inZ)), push = 0.2 + 0.35 * random.nextDouble();
            double turn = (random.nextDouble() - 0.5) * 0.9;
            this.ox = (float) ((inX * Math.cos(turn) - inZ * Math.sin(turn)) / len * push);
            this.oz = (float) ((inX * Math.sin(turn) + inZ * Math.cos(turn)) / len * push);
            this.ax = (float) (-inZ / len);
            this.az = (float) (inX / len);
            this.angle = (float) ((0.06 + 0.12 * random.nextDouble()) * (random.nextBoolean() ? 1 : -1));
        }
    }

    private static final List<Column> COLUMNS = new ArrayList<>();
    /** The crater's columns being carved, not sinking yet, by their place (x, 0, z); and their displays in all. */
    private static final Map<Long, Column> CAVING = new HashMap<>();
    private static int caved;
    /** At most so many crater blocks are shown sinking at once (a lair dug into a hill: the rest just go). */
    private static final int CAVED_MOST = 1200;
    /** A crater's column waits so many ticks after its last block was carved, and a lag of its own, then sinks. */
    private static final int CAVE_AFTER = 3;
    /** The heap blocks laid round each lair while the server runs ({@link #unheap} takes those in a crater's way). */
    private static final Map<Lair, java.util.Set<BlockPos>> HEAPED = new java.util.WeakHashMap<>();

    /**
     * A display of a block the pool swallowed, sinking, turned as the block stood ({@link #rest}): it slides at
     * {@code slideAt}, and is gone at {@code goneAt}.
     */
    private static final class Swallowed {
        final net.minecraft.world.entity.Display.BlockDisplay shown;
        final long slideAt, goneAt;
        final int ticks;
        final org.joml.Quaternionf rest;
        boolean slid;

        Swallowed(net.minecraft.world.entity.Display.BlockDisplay shown, long slideAt, int ticks,
                  org.joml.Quaternionf rest) {
            this.shown = shown;
            this.slideAt = slideAt;
            this.ticks = ticks;
            this.rest = rest;
            this.goneAt = slideAt + ticks + 2;
        }
    }

    private static final List<Swallowed> SWALLOWED = new ArrayList<>();

    /** While the pool closes over a block it swallowed, what drops of it (a lectern's book) is caught for the belly. */
    private static List<ItemStack> catching;

    private Lairs() {
    }

    public static void register(IEventBus game) {
        game.addListener(Lairs::onServerTick);
        game.addListener(Lairs::onLoggedOut);
        game.addListener(Lairs::onRespawn);
        game.addListener(Lairs::onChangedDimension);
        game.addListener(Lairs::onJoin);
        game.addListener(Lairs::onPlace);
        game.addListener(Lairs::onServerStopped);
    }

    // ---- what the rest of the mod tells and asks ----

    /**
     * {@code player} is being taken into the trial from {@code at} ({@code tremor.wasteland.Wasteland#enter}): a pool
     * of oil spreads there, or, taken on the ground of a pool or a lair living there (as far as its stain grows,
     * {@link #ground}), that one waits for them.
     * A wasteland alone ({@code whole} false: a film's) leaves nothing.
     */
    public static void taken(ServerPlayer player, boolean whole, Vec3 at) {
        ServerLevel level = player.serverLevel();
        if (!whole || Wasteland.is(level) || Depth.is(level) || WorldLairs.taking(player)) {
            return; // a lair in the world that took them is the place: no pool of its own there
        }
        LairData data = LairData.get(level);
        long now = level.getGameTime();
        Lair lair = ground(data, at.x, at.z);
        if (lair == null) {
            lair = make(level, data, at, now, level.random.nextLong());
        }
        lair.runners.add(player.getUUID());
        lair.takenAt = now;
        lair.won = false;
        lair.homeTicks = 0;
        lair.version++;
        data.setDirty();
        Tremor.LOGGER.info("Lair #{}: {} is taken at {} {} {} (stage {})", lair.id, player.getGameProfile().getName(),
                (int) lair.x, (int) lair.y, (int) lair.z, lair.stage);
        status(level, "lair: TAKEN");
    }

    /**
     * The run of {@code player} in the trial is ending ({@code tremor.depth.Depth}); {@code won}: they got out, and
     * come home at {@code home} in {@code homeLevel}. A win is told here; every other end is found by the player being
     * out of the trial ({@link LairRules#over}). It ends the lair they went in through, or else the one their way home
     * lies at ({@link LairRules#at}): the owner (2026-11-14), taken through a lair, died in its tunnels, went back into
     * them by command from where he came to, on its stain, won, and the lair lived on. That lair keeps its oil until
     * they are home and out of it ({@link #run}).
     */
    public static void trialOver(ServerPlayer player, boolean won, ResourceKey<Level> homeLevel, Vec3 home) {
        // Taken there by a lair in the world, a win still gives the node.
        WorldLairs.trialOver(player, won, player.server.getLevel(homeLevel));
        if (!won) {
            return;
        }
        boolean through = false;
        for (ServerLevel level : player.server.getAllLevels()) {
            LairData data = LairData.get(level);
            for (Lair lair : data.lairs()) {
                if (lair.runners.contains(player.getUUID()) && !lair.ending) {
                    won(data, lair, player);
                    through = true;
                }
            }
        }
        ServerLevel level = player.server.getLevel(homeLevel);
        if (!through && level != null) {
            LairData data = LairData.get(level);
            Lair lair = at(data, home.x, home.z, level.getGameTime());
            if (lair != null && lair.runners.isEmpty()) {
                lair.runners.add(player.getUUID());
                won(data, lair, player);
            }
        }
    }

    /**
     * Where the winner of a run entered through a lair of {@code level} comes home ({@code tremor.wasteland.BellyEnding}):
     * on the shore of its oil, a whole block just off it with room over it, facing its middle, so they need not swim
     * up out of it and the ending makes no pool of its own there; {x, y, z, yaw}, or null when no lair with its oil
     * waits for them (a pool where they were first taken has none: the ending's own rise is the way home then).
     */
    public static double[] shore(ServerLevel level, UUID player) {
        for (Lair lair : LairData.get(level).lairs()) {
            if (!lair.won || !lair.runners.contains(player) || lair.oil.isEmpty()) {
                continue;
            }
            int over = Integer.MIN_VALUE; // the air over its oil, the highest of its places
            for (long p : lair.oil.keySet()) {
                over = Math.max(over, BlockPos.getY(p));
            }
            double reach = LairRules.core(lair.craterRadius), start = level.random.nextDouble() * 2 * Math.PI;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (double d = reach + 0.5; d <= reach + 6; d += 0.5) {
                for (int k = 0; k < 24; k++) {
                    double a = start + k * Math.PI / 12;
                    int x = (int) Math.floor(lair.x + Math.cos(a) * d), z = (int) Math.floor(lair.z + Math.sin(a) * d);
                    int g = ground(level, x, over + 2, z, 6);
                    if (g == Integer.MIN_VALUE || lair.oil.containsKey(BlockPos.asLong(x, g, z))
                            || lair.oil.containsKey(BlockPos.asLong(x, g + 1, z)) || whole(level, pos.set(x, g + 2, z))
                            || !level.getFluidState(pos.set(x, g + 1, z)).isEmpty()) {
                        continue;
                    }
                    double yaw = Math.toDegrees(Math.atan2(-(lair.x - x - 0.5), lair.z - z - 0.5));
                    return new double[]{x + 0.5, g + 1, z + 0.5, yaw};
                }
            }
        }
        return null;
    }

    private static void won(LairData data, Lair lair, ServerPlayer player) {
        // The winner's now: the others taken through it go on in their runs without it (it draws back once the winner
        // is home); a later win or loss of theirs finds it gone.
        lair.runners.retainAll(java.util.Set.of(player.getUUID()));
        lair.won = true;
        lair.homeTicks = 0;
        data.setDirty();
        Tremor.LOGGER.info("Lair #{}: {} has won; it draws back once they are home", lair.id,
                player.getGameProfile().getName());
    }

    /** The pool or lair a place is at: the nearest still open whose stain reaches it ({@link LairRules#at}), or null. */
    private static Lair at(LairData data, double x, double z, long now) {
        Lair lair = null;
        for (Lair l : data.lairs()) {
            if (!l.ending && !l.won && LairRules.at(l.distance(x, z), l.radius(now))
                    && (lair == null || l.distance(x, z) < lair.distance(x, z))) {
                lair = l;
            }
        }
        return lair;
    }

    /**
     * The pool or lair on whose ground a place is, grown ({@link LairRules#onGround}): the nearest still open, or null.
     * One taken there is taken through it, so that no new pool is made on a living one's ground.
     */
    private static Lair ground(LairData data, double x, double z) {
        double grown = TremorConfig.COMMON.lair.stainRadius.get();
        Lair lair = null;
        for (Lair l : data.lairs()) {
            if (!l.ending && !l.won && LairRules.onGround(l.distance(x, z), grown)
                    && (lair == null || l.distance(x, z) < lair.distance(x, z))) {
                lair = l;
            }
        }
        return lair;
    }

    /** Whether a tremor may rise by itself at {@code (x, z)}: not in a place a win cleansed ({@code NaturalSpawner}). */
    public static boolean mayRise(ServerLevel level, double x, double z) {
        double distance = TremorConfig.COMMON.lair.cleansedDistance.get();
        long now = level.getGameTime();
        for (LairData.Cleansed c : LairData.get(level).cleansed()) {
            if (LairRules.cleansed(x, z, c.x(), c.z(), distance, now, c.until())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Where a calm tremor of {@code mass} at {@code from} wanders to rather than roam off ({@code TremorMind}): round
     * the nearest lair that draws it, as {x, y, z, nearest, farthest} of its legs' ends from that point; a big one to
     * the lair's middle. Null if no lair draws it.
     */
    public static double[] home(ServerLevel level, tremor.core.math.Vec3 from, int mass) {
        LairConfig config = TremorConfig.COMMON.lair;
        long now = level.getGameTime();
        Lair nearest = null;
        for (Lair lair : LairData.get(level).lairs()) {
            if (draws(lair, config) && lair.distance(from.x(), from.z()) <= config.drawDistance.get()
                    && (nearest == null || lair.distance(from.x(), from.z()) < nearest.distance(from.x(), from.z()))) {
                nearest = lair;
            }
        }
        if (nearest == null) {
            return null;
        }
        double radius = nearest.radius(now);
        boolean big = config.bigMass.get() >= 2 && mass >= config.bigMass.get();
        return big ? new double[]{nearest.x, nearest.y - nearest.craterDepth, nearest.z, 0, Math.max(4, 0.5 * nearest.craterRadius)}
                : new double[]{nearest.x, nearest.y, nearest.z, 0.45 * radius, radius + 8};
    }

    /** Whether two tremors at {@code (ax, az)} and {@code (bx, bz)} are of one lair: they do not keep apart ({@code TremorManager}). */
    public static boolean gathered(ServerLevel level, double ax, double az, double bx, double bz) {
        long now = level.getGameTime();
        for (Lair lair : LairData.get(level).lairs()) {
            if (draws(lair, TremorConfig.COMMON.lair) && holds(lair, ax, az, now) && holds(lair, bx, bz, now)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a heavy tremor stays whole: the big one of a full-grown lair does not divide while it keeps to it ({@code Joining}). */
    public static boolean keepsWhole(ServerLevel level, TremorEntity entity) {
        LairConfig config = TremorConfig.COMMON.lair;
        tremor.core.math.Vec3 at = entity.crawler().position();
        long now = level.getGameTime();
        for (Lair lair : LairData.get(level).lairs()) {
            if (draws(lair, config) && LairRules.big(lair.stage, config.stages.get()) && holds(lair, at.x(), at.z(), now)) {
                return true;
            }
        }
        return false;
    }

    /** A lair that tremors gather at: past its first stage, not won, not ending. */
    private static boolean draws(Lair lair, LairConfig config) {
        return !lair.ending && !lair.won && LairRules.tremors(lair.stage, config.stages.get(), config.tremors.get()) > 0;
    }

    private static boolean holds(Lair lair, double x, double z, long now) {
        return lair.distance(x, z) <= lair.radius(now) + HOLD_MORE;
    }

    // ---- the tick ----

    /** This part of the server's ticks since last asked ({@code /tremor worldlair cost}): their sum and the longest (ns). */
    static long costSum, costMost;

    private static void onServerTick(ServerTickEvent.Post event) {
        long began = System.nanoTime();
        tickAll(event);
        long took = System.nanoTime() - began;
        costSum += took;
        costMost = Math.max(costMost, took);
    }

    private static void tickAll(ServerTickEvent.Post event) {
        COLUMNS.removeIf(Lairs::step);
        if (COLUMNS.isEmpty()) {
            CAVING.clear();
            caved = 0;
        }
        sink();
        for (ServerLevel level : event.getServer().getAllLevels()) {
            LairData data = LairData.get(level);
            if (level.tickRateManager().runsNormally() && !(data.lairs().isEmpty() && data.cleansed().isEmpty())) {
                tick(level, data);
            }
        }
    }

    private static void tick(ServerLevel level, LairData data) {
        long now = level.getGameTime();
        LairConfig config = TremorConfig.COMMON.lair;
        for (Lair lair : List.copyOf(data.lairs())) {
            if (lair.ending) {
                if (now >= lair.t1) {
                    remove(level, data, lair);
                }
                continue;
            }
            if (now % 5 == 2) {
                swallowThings(level, lair);
            }
            if (!lair.runners.isEmpty()) {
                run(level, data, lair, now);
            }
            if (lair.stage >= 1 && !lair.won && !lair.ending) {
                grow(level, data, lair, now, config);
                if (now % 10 == 0) {
                    core(level, data, lair);
                    wither(level, lair, now);
                }
                if (now % MEND_EVERY == 0) {
                    mend(level, data, lair);
                }
                sinking(level, lair, now);
                if (now % 20 == Math.floorMod(lair.id, 20)) {
                    tremors(level, data, lair, now, config);
                }
            }
        }
        if (now % 20 == 0) {
            cleanse(level, data, now, config);
        }
        sync(level, data);
    }

    /**
     * The runs a pool waits for: each over as a death once its player is out of the trial, the pool's fate once the
     * last is; won, it ends once the winner is home.
     */
    private static void run(ServerLevel level, LairData data, Lair lair, long now) {
        if (lair.won) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(lair.runners.iterator().next());
            // Home through a lair they come up in its oil (they are brought back to where it took them): it stays
            // open until they are out of it, or the ground would close round them. Anywhere else in its level counts
            // as home: they come home anywhere on its stain, and a lair waiting on a winner who had stepped off it
            // kept its oil and stain for good.
            boolean home = player != null && player.isAlive() && player.level() == level && !lair.oil.containsKey(
                    BlockPos.containing(player.getX(), player.getY() + 0.1, player.getZ()).asLong());
            lair.homeTicks = home ? lair.homeTicks + 1 : 0;
            if (player == null || lair.homeTicks >= LairRules.HOME_TICKS) {
                end(level, data, lair, true);
            }
            return;
        }
        for (UUID runner : List.copyOf(lair.runners)) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(runner);
            boolean inTrial = player != null && (Wasteland.is(player.level()) || Depth.is(player.level()));
            if (LairRules.over(player != null, inTrial, now - lair.takenAt)) {
                if (player != null) {
                    CAME_BACK.put(runner, new int[]{lair.id, 0});
                }
                lair.runners.remove(runner);
                lair.version++;
                data.setDirty();
            }
        }
        if (!lair.runners.isEmpty()) {
            return; // another one taken through it is still in their run
        }
        if (lair.stage >= 1) {
            Tremor.LOGGER.info("Lair #{}: the one who went in through it did not come out", lair.id);
            return; // a lair already: it lives on
        }
        LairConfig config = TremorConfig.COMMON.lair;
        LairRules.Fate fate = LairRules.death(config.enabled.get(), count(level.getServer()), config.maxLairs.get(),
                config.pastLimit.get());
        Tremor.LOGGER.info("Lair #{}: its player died in the trial: {}", lair.id, fate);
        if (fate == LairRules.Fate.GONE) {
            end(level, data, lair, false);
            return;
        }
        if (fate == LairRules.Fate.LAIR_FOR_OLDEST) {
            endOldest(level.getServer());
        }
        becomeLair(level, data, lair, now, stageTicks(config));
    }

    private static long stageTicks(LairConfig config) {
        return Math.max(1, Math.round(config.stageMinutes.get() * 1200));
    }

    /** How many lairs (not pools) the world holds, in all its dimensions. */
    private static int count(MinecraftServer server) {
        int n = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (Lair lair : LairData.get(level).lairs()) {
                n += lair.stage >= 1 && !lair.ending ? 1 : 0;
            }
        }
        return n;
    }

    private static void endOldest(MinecraftServer server) {
        ServerLevel where = null;
        Lair oldest = null;
        for (ServerLevel level : server.getAllLevels()) {
            for (Lair lair : LairData.get(level).lairs()) {
                if (lair.stage >= 1 && !lair.ending && lair.runners.isEmpty() && (oldest == null || lair.born < oldest.born)) {
                    oldest = lair;
                    where = level;
                }
            }
        }
        if (oldest != null) {
            end(where, LairData.get(where), oldest, false);
        }
    }

    /** The pool of a death becomes a lair at its first stage, its stain spreading over {@code spreadTicks}. */
    private static void becomeLair(ServerLevel level, LairData data, Lair lair, long now, long spreadTicks) {
        LairConfig config = TremorConfig.COMMON.lair;
        lair.stage = 1;
        lair.stageSince = now;
        lair.spread(now, LairRules.radius(1, config.stages.get(), config.stainRadius.get()), spreadTicks);
        // The ground heaves up round the oil as it wells up: a few low lumps in its soaked dark, which stand over the
        // grass and show the place from far off before there is a crater (a flat stain is not seen from 40 blocks).
        heap(level, lair, LairRules.HEAVE_RADIUS, 1, LairRules.heave(config.moundHeight.get()));
        data.setDirty();
        tremor.sound.TrialCues.lairGrows(level, lair.x, lair.y, lair.z, 1);
        status(level, "lair: STAGE 1");
    }

    /** The next stage when its time has come, and the crater of the stage it is at. */
    private static void grow(ServerLevel level, LairData data, Lair lair, long now, LairConfig config) {
        int stages = config.stages.get();
        long ticks = stageTicks(config);
        if (config.enabled.get() && lair.stage < stages && now >= lair.stageSince + ticks) {
            stage(level, data, lair, now, lair.stage + 1, ticks);
        }
        int radius = LairRules.craterRadius(lair.stage, stages, config.craterRadius.get());
        if (config.crater.get() && !lair.digging && now >= lair.digAfter && lair.crater < lair.stage
                && radius > lair.craterRadius) {
            // The heaps in the wider crater's way sink back into the ground first; it caves in once they are down.
            int sinking = unheap(level, lair, radius, now);
            if (sinking > 0) {
                lair.digAfter = now + sinking;
            } else {
                dig(level, data, lair, radius, LairRules.craterDepth(lair.stage, stages, config.craterDepth.get()),
                        lair.stage);
            }
        }
    }

    private static void stage(ServerLevel level, LairData data, Lair lair, long now, int stage, long spreadTicks) {
        LairConfig config = TremorConfig.COMMON.lair;
        lair.stage = stage;
        lair.stageSince = now;
        lair.spread(now, LairRules.radius(stage, config.stages.get(), config.stainRadius.get()), spreadTicks);
        data.setDirty();
        tremor.sound.TrialCues.lairGrows(level, lair.x, lair.y, lair.z, stage);
        Tremor.LOGGER.info("Lair #{}: stage {} of {}", lair.id, stage, config.stages.get());
        status(level, "lair: STAGE " + stage);
    }

    /** The ground of the lair caves in to the size of its stage: its oil put back first, laid again on the new bottom. */
    private static void dig(ServerLevel level, LairData data, Lair lair, int radius, int depth, int stage) {
        uncore(level, data, lair);
        lair.digging = true;
        lair.version++;
        BlockPos top = BlockPos.containing(lair.x, lair.y, lair.z);
        Craters.dig(level, top, "lair #" + lair.id, radius, depth,
                () -> data.lairs().contains(lair) && !lair.ending && !lair.won, crater -> {
                    lair.digging = false;
                    if (crater.bottom() == null) {
                        // Nothing could be dug (its chunks would not load, the ground is kept): tried again later.
                        lair.digAfter = level.getGameTime() + 600;
                    } else {
                        lair.crater = stage;
                        lair.craterRadius = radius;
                        lair.craterDepth = depth;
                        heap(level, lair, radius, stage, LairRules.mounds(stage, TremorConfig.COMMON.lair.stages.get(),
                                TremorConfig.COMMON.lair.moundHeight.get()));
                    }
                    lair.version++;
                    data.setDirty();
                    status(level, "lair: DUG " + stage);
                }, (pos, state) -> cave(level, lair, pos, state));
    }

    /**
     * A block of the lair's crater about to be carved: drawn by a display from this tick, in its column
     * ({@link Column#carved}), which sinks into the new floor once the whole column is carved, after a lag of its own
     * ({@link LairMounds#riseDelay}). The dig takes a few ticks; the ground is seen caving in over a second or two,
     * column by column, out of step (the owner, 2026-11-21: the pit's blocks just vanished).
     */
    private static void cave(ServerLevel level, Lair lair, BlockPos pos, BlockState state) {
        if (caved >= CAVED_MOST || state.isAir() || !state.getFluidState().isEmpty()) {
            return;
        }
        long key = BlockPos.asLong(pos.getX(), 0, pos.getZ()), now = level.getGameTime(), seed = lair.seed + lair.version;
        int dx = pos.getX() - (int) Math.floor(lair.x), dz = pos.getZ() - (int) Math.floor(lair.z);
        Column c = CAVING.get(key);
        boolean top = c == null || c.step >= 0 || c.level != level;
        if (top) {
            c = new Column(level, lair, false, new ArrayList<>(List.of(pos.immutable())), new ArrayList<>(List.of(state)),
                    now, LairMounds.riseTicks(seed, dx, dz) * 4 / 5, new java.util.Random(seed ^ key));
            c.carved = true;
            // Where the stain is black, all of the column as the oil's block (the paint drew the walls black too).
            c.oil = dark(lair, pos, now) > (LairRules.SOAKED + LairRules.BLACKEST) / 2;
            CAVING.put(key, c);
            COLUMNS.add(c);
        } else {
            c.cells.add(pos.immutable());
            c.states.add(state);
        }
        c.at = now + CAVE_AFTER + LairMounds.riseDelay(seed, dx, dz) / 2;
        var shown = tremor.entity.PerchBuild.made(level, c.oil ? TremorBlocks.OIL_MASS.get().defaultBlockState() : state,
                pos, 0, 0, 0);
        tremor.entity.PerchBuild.move(shown, 0, 0, 0, c.ax, c.az, 0, HEAP_SCALE, 0); // over the block it stands for
        if (c.oil) {
            // In the light over the column, as the paint was: the carved cells are dark until the light comes in.
            BlockPos over = c.cells.get(0).above();
            bright(shown, level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, over),
                    level.getBrightness(net.minecraft.world.level.LightLayer.SKY, over));
        } else {
            shade(shown, level, c.cells.get(0).above()); // in the light over it; the client lays the stain's dark on it
        }
        c.shown.add(tremor.entity.PerchBuild.join(shown));
        caved++;
    }

    /** What the heaps are of: dug earth and stones, block by block at random. */
    private static final Block[] SPOILS = {Blocks.COARSE_DIRT, Blocks.COARSE_DIRT, Blocks.COARSE_DIRT, Blocks.DIRT,
            Blocks.DIRT, Blocks.ROOTED_DIRT, Blocks.GRAVEL, Blocks.GRAVEL, Blocks.TUFF};

    /**
     * The earth dug out of the lair's crater is heaped round its rim ({@link LairMounds}: a few uneven lumps with
     * gaps), which is what shows a lair from far off on level ground: real blocks on plain ground only (never into
     * the crater, onto anything held or kept, or where a creature stands), coming up out of the ground column by column
     * over some seconds ({@link Column}, {@link LairMounds#riseDelay}), and left as the land is when the lair ends. A
     * wider crater at the next stage sinks the heaps in its way back into the ground first ({@link #unheap}).
     */
    private static void heap(ServerLevel level, Lair lair, int radius, int stage, double high) {
        if (high <= 0) {
            return;
        }
        int cx = (int) Math.floor(lair.x), cy = (int) Math.floor(lair.y), cz = (int) Math.floor(lair.z);
        int reach = LairMounds.reach(radius);
        long now = level.getGameTime(), seed = tremor.core.math.SeedMix.of(lair.seed, stage);
        java.util.Random random = new java.util.Random(seed);
        int count = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int h = LairMounds.height(lair.seed, radius, high, dx, dz);
                if (h == 0 || !level.isLoaded(pos.set(cx + dx, cy, cz + dz))) {
                    continue;
                }
                // On the ground under the sky (leaves do not count), not into the crater (its columns lie three
                // blocks down at least), and only on plain earth or stone: never on a trunk, a roof, a floor.
                int g = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        cx + dx, cz + dz) - 1;
                if (g < cy - 3 || g > cy + 6 || !plain(level, pos.set(cx + dx, g, cz + dz))
                        || !earth(level.getBlockState(pos))) {
                    continue;
                }
                List<BlockPos> cells = new ArrayList<>();
                List<BlockState> states = new ArrayList<>();
                for (int up = 1; up <= h; up++) {
                    long mix = (lair.seed ^ pos.set(cx + dx, g + up, cz + dz).asLong()) * 0x9E3779B97F4A7C15L;
                    cells.add(pos.immutable());
                    states.add(SPOILS[(int) ((mix >>> 33) % SPOILS.length)].defaultBlockState());
                }
                COLUMNS.add(new Column(level, lair, true, cells, states, now + LairMounds.riseDelay(seed, dx, dz),
                        LairMounds.riseTicks(seed, dx, dz), random));
                count += h;
            }
        }
        Tremor.LOGGER.info("Lair #{}: {} blocks of dug earth come up round its crater, up to {} high", lair.id,
                count, String.format(Locale.ROOT, "%.1f", high));
    }

    /**
     * The heap blocks laid round the lair that a crater of {@code radius} would take (its rim lies up to a quarter
     * farther out) sink back into the ground, column by column, a little out of step; how many ticks until the last
     * is down (0: none in its way). Heaps laid before the server last started are not known: the crater takes them.
     */
    private static int unheap(ServerLevel level, Lair lair, int radius, long now) {
        java.util.Set<BlockPos> heaped = HEAPED.get(lair);
        if (heaped == null || heaped.isEmpty()) {
            return 0;
        }
        double way = radius * 1.25 + 1;
        Map<Long, List<BlockPos>> byColumn = new HashMap<>();
        for (java.util.Iterator<BlockPos> it = heaped.iterator(); it.hasNext(); ) {
            BlockPos p = it.next();
            if (lair.distance(p.getX() + 0.5, p.getZ() + 0.5) <= way) {
                it.remove();
                if (level.isLoaded(p) && java.util.Arrays.asList(SPOILS).contains(level.getBlockState(p).getBlock())) {
                    byColumn.computeIfAbsent(BlockPos.asLong(p.getX(), 0, p.getZ()), k -> new ArrayList<>()).add(p);
                }
            }
        }
        java.util.Random random = new java.util.Random(now);
        int last = 0;
        for (List<BlockPos> cells : byColumn.values()) {
            cells.sort(java.util.Comparator.comparingInt(BlockPos::getY));
            List<BlockState> states = new ArrayList<>();
            for (BlockPos p : cells) {
                states.add(level.getBlockState(p));
            }
            int dx = cells.get(0).getX(), dz = cells.get(0).getZ();
            int delay = LairMounds.riseDelay(now, dx, dz) / 2, ticks = LairMounds.riseTicks(now, dx, dz) * 4 / 5;
            COLUMNS.add(new Column(level, lair, false, cells, states, now + delay, ticks, random));
            last = Math.max(last, delay + ticks + 3);
        }
        return last;
    }

    /**
     * One tick of a heap's column; true once it is over. Rising: its displays come up out of the ground below where it
     * stands, fast and then settling, and its blocks are laid under them where still free and nobody stands (a display
     * whose block cannot be laid goes back down); sinking: displayed where its blocks stood, the blocks taken, down.
     */
    private static boolean step(Column c) {
        long now = c.level.getGameTime();
        if (now < c.at) {
            return false;
        }
        c.step++;
        int h = c.cells.size(), slow = c.ticks * 2 / 5, fast = c.ticks - slow;
        if (c.step == 0) {
            if (c.up) {
                if (!c.level.isLoaded(c.cells.get(0)) || !whole(c.level, c.cells.get(0).below())) {
                    return true;
                }
                for (BlockPos p : c.cells) {
                    if (!nobody(c.level, p)) {
                        c.step = -1;
                        c.at = now + HEAP_RETRY_TICKS;
                        return c.tries++ >= HEAP_RETRIES;
                    }
                }
                int free = 0;
                while (free < h && free(c.level, c.cells.get(free))) {
                    free++;
                }
                c.cells.subList(free, h).clear();
                c.states.subList(free, h).clear();
                h = free;
                if (h == 0) {
                    return true;
                }
                BlockPos ground = c.cells.get(0).below();
                c.level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, c.level.getBlockState(ground)),
                        ground.getX() + 0.5, ground.getY() + 1.05, ground.getZ() + 0.5, 3 + 2 * h, 0.35, 0.05, 0.35, 0.05);
                if (c.level.random.nextInt(4) == 0) {
                    c.level.playSound(null, ground, c.states.get(0).getSoundType().getPlaceSound(), SoundSource.BLOCKS,
                            0.6F, 0.5F + c.level.random.nextFloat() * 0.25F);
                }
            }
            if (c.carved) {
                return false; // drawn since its blocks were carved
            }
            BlockPos air = c.cells.get(h - 1).above();
            for (int i = 0; i < h; i++) {
                var shown = tremor.entity.PerchBuild.made(c.level, c.states.get(i), c.cells.get(i), 0, 0, 0);
                shade(shown, c.level, air);
                c.shown.add(shown);
            }
            move(c, c.up ? 1 : 0, 0);
            c.shown.forEach(tremor.entity.PerchBuild::join); // in its first pose and shade, not flashing where it ends
            return false;
        }
        if (c.up) {
            if (c.step == 1) {
                // Most of the way fast, the rest settling.
                move(c, 0.15F, fast);
            } else if (c.step == 1 + fast) {
                move(c, 0, slow);
            } else if (c.step == 1 + c.ticks) {
                c.laid = new boolean[h];
                java.util.Set<BlockPos> heaped = HEAPED.computeIfAbsent(c.lair, l -> new java.util.HashSet<>());
                for (int i = 0; i < h; i++) {
                    BlockPos p = c.cells.get(i);
                    if (free(c.level, p) && whole(c.level, p.below()) && nobody(c.level, p)) {
                        c.level.setBlock(p, c.states.get(i), Block.UPDATE_ALL);
                        heaped.add(p);
                        c.laid[i] = true;
                    } else {
                        tremor.entity.PerchBuild.move(c.shown.get(i), c.ox, -h, c.oz, c.ax, c.az, c.angle, HEAP_SCALE, 16);
                    }
                }
            } else if (c.step == 1 + c.ticks + HEAP_HOLD) {
                for (int i = 0; i < h; i++) {
                    if (c.laid[i]) {
                        c.shown.get(i).discard(); // the stain has painted the block laid under it by now
                    }
                }
            } else if (c.step >= c.ticks + 18) {
                c.shown.forEach(net.minecraft.world.entity.Entity::discard);
                return true;
            }
            return false;
        }
        if (c.step == 1) {
            for (BlockPos p : c.carved ? List.<BlockPos>of() : c.cells) {
                c.level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS); // drawn by its display a tick already
            }
            move(c, 0.85F, slow);
        } else if (c.step == 1 + slow) {
            move(c, 1, fast);
        } else if (c.step >= 2 + c.ticks) {
            c.shown.forEach(net.minecraft.world.entity.Entity::discard);
            if (c.carved) {
                caved -= c.shown.size();
            }
            return true;
        }
        return false;
    }

    /** All the column's displays to {@code share} of the way out of the ground (1: under it, 0: where they stand). */
    private static void move(Column c, float share, int ticks) {
        int h = c.carved ? c.cells.size() + 1 : c.cells.size();
        for (var shown : c.shown) {
            tremor.entity.PerchBuild.move(shown, c.ox * share, -h * share, c.oz * share, c.ax, c.az, c.angle * share,
                    HEAP_SCALE, ticks);
        }
    }

    /**
     * The display is drawn in the light of the air over its column (its own cell is solid while it sinks, and would
     * draw it black); the stain's dark is laid on it by the client as on the block it becomes ({@code LairPaint}).
     */
    private static void shade(net.minecraft.world.entity.Display.BlockDisplay shown, ServerLevel level, BlockPos air) {
        bright(shown, level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, air),
                level.getBrightness(net.minecraft.world.level.LightLayer.SKY, air));
    }

    /** The display drawn at these block and sky light levels wherever it is. */
    private static void bright(net.minecraft.world.entity.Display.BlockDisplay shown, int block, int sky) {
        net.minecraft.nbt.CompoundTag tag = shown.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        net.minecraft.nbt.CompoundTag lit = new net.minecraft.nbt.CompoundTag();
        lit.putInt("block", block);
        lit.putInt("sky", sky);
        tag.put("brightness", lit);
        shown.load(tag);
    }

    /** How dark the stain paints the top of the block at {@code p} at game time {@code at} ({@link LairRules#dark}). */
    private static double dark(Lair lair, BlockPos p, long at) {
        double radius = lair.radius(at);
        return LairRules.dark(stain(lair).need(16 * p.getX() + 8, 16 * p.getY() + 15, 16 * p.getZ() + 8),
                radius, LairRules.soaked(radius), LairRules.black(radius));
    }

    /** A place a heap block may come into: loaded, air or a plant, no fluid. */
    private static boolean free(ServerLevel level, BlockPos pos) {
        BlockState there = level.getBlockState(pos);
        return level.isLoaded(pos) && (there.isAir() || there.canBeReplaced() && there.getFluidState().isEmpty());
    }

    /** No creature in the block at {@code pos} (a heap is never laid on anyone). */
    private static boolean nobody(ServerLevel level, BlockPos pos) {
        return level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                new net.minecraft.world.phys.AABB(pos)).isEmpty();
    }

    /** Ground a heap may lie on: earth, sand, gravel, the world's stone, or another heap's blocks. */
    private static boolean earth(BlockState state) {
        return state.is(net.minecraft.tags.BlockTags.DIRT) || state.is(net.minecraft.tags.BlockTags.SAND)
                || state.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)
                || state.is(net.minecraft.tags.BlockTags.BASE_STONE_NETHER)
                || state.is(net.minecraft.tags.BlockTags.TERRACOTTA) || state.is(Blocks.GRAVEL)
                || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.CLAY) || state.is(Blocks.END_STONE);
    }

    // ---- the oil in the middle ----

    /** The oil wells up in the middle of a lair that has none, once nobody stands where it comes. */
    private static void core(ServerLevel level, LairData data, Lair lair) {
        if (!lair.oil.isEmpty() || lair.digging) {
            return; // a crater due is begun before this is asked (grow), and the oil comes onto its bottom after
        }
        double reach = LairRules.core(lair.craterRadius);
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator() && lair.distance(player.getX(), player.getZ()) < reach + 1.5
                    && player.getY() > lair.y - lair.craterDepth - 3 && player.getY() < lair.y + 3) {
                return; // they came back alive where it lies: it wells up once they have stepped away
            }
        }
        lay(level, data, lair, reach);
    }

    /**
     * Real oil in the middle of the lair, on the ground or on its crater's bottom ({@link LairPool}: a closed basin
     * level with the middle column's ground, deep toward the middle, the oil's shallow bed toward its shore). What
     * was there is kept, to be put back exactly ({@link #uncore}).
     */
    private static void lay(ServerLevel level, LairData data, Lair lair, double reach) {
        int cx = (int) Math.floor(lair.x), cz = (int) Math.floor(lair.z);
        int r = (int) Math.ceil(reach) + 1;
        if (!level.hasChunksAt(cx - r, cz - r, cx + r, cz + r)) {
            return;
        }
        int g = ground(level, cx, (int) Math.floor(lair.y) + 2, cz, 48);
        if (g == Integer.MIN_VALUE) {
            return;
        }
        LairStain stain = stain(lair);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        List<LairPool.Cell> cells = LairPool.cells(cx, cz, reach, new LairPool.Ground() {
            @Override
            public boolean plain(int x, int z) {
                return Lairs.plain(level, pos.set(x, g, z));
            }

            @Override
            public boolean solid(int x, int z) {
                return whole(level, pos.set(x, g, z));
            }

            @Override
            public double need(int x, int z) {
                return stain.need(16 * x + 8, 16 * g + 15, 16 * z + 8);
            }
        });
        BlockState oil = TremorBlocks.OIL.get().defaultBlockState(), bed = TremorBlocks.OIL_BED.get().defaultBlockState();
        for (LairPool.Cell cell : cells) {
            int x = cell.x(), z = cell.z();
            // The air over it is the pool's too (a plant or a layer on it goes): what is put there it swallows.
            put(level, lair, pos.set(x, g + 1, z), Blocks.AIR.defaultBlockState());
            put(level, lair, pos.set(x, g, z), cell.deep() > 0 ? oil : bed);
            // Deeper toward the middle, through ground or a hollow under it alike (its sides are crusted after).
            int deep = LairRules.columnDeep(cell.deep(), TremorConfig.COMMON.lair.sinkDepth.get());
            for (int down = 1; down < deep; down++) {
                if (!plainBody(level, pos.set(x, g - down, z)) && !hollow(level, pos)) {
                    break;
                }
                put(level, lair, pos, oil);
            }
        }
        crust(level, lair, true);
        if (!cells.isEmpty()) {
            lair.version++;
            data.setDirty();
            tremor.sound.TrialCues.rises(level, lair.x, g + 1, lair.z);
            Tremor.LOGGER.info("Lair #{}: its oil wells up at {} {} {}, {} columns", lair.id, cx, g, cz, cells.size());
            status(level, "lair: OIL");
        }
    }

    private static void put(ServerLevel level, Lair lair, BlockPos pos, BlockState state) {
        if (kept(level, pos)) {
            return; // never in the place of a block holding things or kept: what was in it would be lost
        }
        lair.oil.putIfAbsent(pos.asLong(), level.getBlockState(pos));
        lair.want.put(pos.asLong(), state);
        level.setBlock(pos, state, FLAGS);
    }

    /** What closes a side of the pool that lies open: the oil set hard, black, not to be broken or blown away. */
    private static BlockState crustState() {
        return TremorBlocks.OIL_MASS.get().defaultBlockState();
    }

    private static final Direction[] CRUST_SIDES = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST,
            Direction.DOWN};

    /**
     * Every side and bottom of the pool's oil that is not closed by something whole (a cave under it, a hole dug or
     * blown beside it) is closed by its crust, so its oil never runs out of it. {@code now}: laid at once (as the pool
     * wells up); else only taken as the pool's, for {@link #mend} to close. Whether any was found.
     */
    private static boolean crust(ServerLevel level, Lair lair, boolean now) {
        List<BlockPos> open = new ArrayList<>(), giveWay = new ArrayList<>();
        for (Map.Entry<Long, BlockState> e : lair.want.entrySet()) {
            if (e.getValue().getFluidState().isEmpty()) {
                continue;
            }
            BlockPos at = BlockPos.of(e.getKey());
            List<BlockPos> sides = new ArrayList<>();
            boolean gives = false;
            for (Direction side : CRUST_SIDES) {
                BlockPos n = at.relative(side);
                if (lair.want.containsKey(n.asLong()) || !level.isLoaded(n)) {
                    continue;
                }
                switch (LairRules.side(whole(level, n), kept(level, n))) {
                    case CRUST -> sides.add(n);
                    case GIVE_WAY -> gives = true;
                    default -> {
                    }
                }
            }
            if (gives) {
                giveWay.add(at); // a chest, a sign, a bed beside or under it: this place of the oil sets hard instead
            } else {
                for (BlockPos n : sides) {
                    if (!open.contains(n)) {
                        open.add(n);
                    }
                }
            }
        }
        for (BlockPos at : giveWay) {
            if (now) {
                put(level, lair, at, crustState());
            } else {
                lair.want.put(at.asLong(), crustState());
            }
        }
        for (BlockPos n : open) {
            if (now) {
                put(level, lair, n, crustState());
            } else {
                lair.oil.putIfAbsent(n.asLong(), level.getBlockState(n));
                lair.want.put(n.asLong(), crustState());
            }
        }
        return !open.isEmpty();
    }

    /**
     * The pool is a living thing and cannot be got rid of by ordinary means (only a win of a run entered through it
     * ends it): whatever is done to the places it keeps it answers, a few at a time, at places of their own. Emptied
     * (a bucket, a command, a wither) its oil wells back; flooded with water or lava it swallows them hissing; a block
     * put into it or onto its surface, by hand, a piston, a falling block or a command, sinks into it and is gone,
     * its oil closing over, whatever it is (a chest, a bed with both its halves, a sign, bedrock): what it held and the
     * block itself as an item go to the creature's belly ({@link #take}); a side or a bottom laid open (dug, blown,
     * pushed away) is closed by its crust ({@link #crust}), which only something whole stands in for. A block holding
     * things or kept ({@link #kept}) that stood beside or under it before it came it never touches: it gives way to it.
     */
    private static void mend(ServerLevel level, LairData data, Lair lair) {
        if (lair.want.isEmpty() || lair.digging || !loaded(level, lair)) {
            return;
        }
        if (crust(level, lair, false)) {
            data.setDirty();
        }
        List<BlockPos> due = new ArrayList<>();
        for (Map.Entry<Long, BlockState> e : List.copyOf(lair.want.entrySet())) {
            BlockPos pos = BlockPos.of(e.getKey());
            if (!level.isLoaded(pos)) {
                continue;
            }
            LairRules.Answer answer = answer(level, pos, e.getValue());
            if (answer == LairRules.Answer.WELL && e.getValue().is(TremorBlocks.OIL_MASS.get())) {
                mend(level, lair, pos, e.getValue(), answer); // an open side: its oil would run
            } else if (answer != LairRules.Answer.NONE) {
                due.add(pos);
            }
        }
        net.minecraft.Util.shuffle(due, level.random);
        for (int i = 0; i < Math.min(MEND_PER_TURN, due.size()); i++) {
            BlockState want = lair.want.get(due.get(i).asLong());
            mend(level, lair, due.get(i), want, answer(level, due.get(i), want));
        }
    }

    /**
     * Whether any chunk its pool keeps places in (or beside them: {@link #crust} looks there) is loaded. None: nothing
     * there can have changed, and {@link #mend} would look at every place only to find it not loaded. Every lair of the
     * world is mended so, every few ticks, however far off (some 70 µs each, most of what one far off cost a tick).
     */
    private static boolean loaded(ServerLevel level, Lair lair) {
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (long key : lair.want.keySet()) {
            int x = BlockPos.getX(key), z = BlockPos.getZ(key);
            x0 = Math.min(x0, x);
            z0 = Math.min(z0, z);
            x1 = Math.max(x1, x);
            z1 = Math.max(z1, z);
        }
        for (int cx = (x0 - 1) >> 4; cx <= (x1 + 1) >> 4; cx++) {
            for (int cz = (z0 - 1) >> 4; cz <= (z1 + 1) >> 4; cz++) {
                if (level.hasChunk(cx, cz)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static LairRules.Answer answer(ServerLevel level, BlockPos pos, BlockState want) {
        BlockState now = level.getBlockState(pos);
        // Its own oil, bed or crust in another of its places (a side given way, a bed turned crust) is only reshaped.
        boolean empty = now.isAir() || ours(now) || now.canBeReplaced() && !now.hasBlockEntity();
        return LairRules.answer(now == want, want.is(TremorBlocks.OIL_MASS.get()), empty, whole(level, pos),
                now.is(Blocks.MOVING_PISTON));
    }

    /** One place of the pool put back as it keeps it, answering what was there ({@link #mend}). */
    private static void mend(ServerLevel level, Lair lair, BlockPos pos, BlockState want, LairRules.Answer answer) {
        BlockState now = level.getBlockState(pos);
        if (want.is(TremorBlocks.OIL_MASS.get()) && !level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                new net.minecraft.world.phys.AABB(pos)).isEmpty()) {
            return; // never closed round one standing there: once they have stepped out
        }
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        net.minecraft.core.particles.BlockParticleOption black = new net.minecraft.core.particles.BlockParticleOption(
                net.minecraft.core.particles.ParticleTypes.BLOCK, crustState());
        String what = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(now.getBlock()).toString();
        List<ItemStack> into = null;
        switch (answer) {
            case WELL -> {
                if (!now.getFluidState().isEmpty() && !now.getFluidState().is(TremorFluids.OIL_TAG)) {
                    // Water or lava poured in: it drinks it, hissing.
                    level.playSound(null, pos, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.7F, 0.5F);
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.SMOKE, x, y + 0.6, z, 8, 0.3, 0.1,
                            0.3, 0.01);
                } else {
                    level.playSound(null, pos, SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.BLOCKS, 0.8F,
                            0.4F + level.random.nextFloat() * 0.2F);
                }
                level.sendParticles(black, x, y + 0.3, z, 6, 0.3, 0.2, 0.3, 0.05);
                if (!want.is(TremorBlocks.OIL_MASS.get())) {
                    tremor.sound.TrialCues.rises(level, x, y, z); // the oil welling back
                }
            }
            case SWALLOW -> {
                into = take(level, lair, pos, now);
                tremor.sound.TrialCues.swallows(level, x, y, z);
                level.playSound(null, pos, now.getSoundType().getBreakSound(), SoundSource.BLOCKS, 0.8F, 0.5F);
                level.playSound(null, pos, SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.BLOCKS, 1.0F, 0.35F);
                level.sendParticles(black, x, y + 0.5, z, 10, 0.4, 0.1, 0.4, 0.05);
            }
            default -> {
                return;
            }
        }
        if (!want.getCollisionShape(level, pos).isEmpty()) {
            Block.pushEntitiesUp(level.getBlockState(pos), want, level, pos);
        }
        catching = into; // what drops as its oil closes over a block it swallowed goes with the block
        try {
            level.setBlock(pos, want, Block.UPDATE_ALL);
        } finally {
            catching = null;
        }
        if (into != null) {
            // Who set it there, or nobody known (a piston, a command): then it is given back to whoever comes for it.
            Map<Long, java.util.UUID> placed = PLACED.get(level.dimension());
            java.util.UUID owner = placed == null ? null : placed.remove(pos.asLong());
            into.forEach(stack -> tremor.entity.Belly.keep(level, stack, owner));
            ServerPlayer setter = owner == null ? null : level.getServer().getPlayerList().getPlayer(owner);
            what += owner == null ? ", set by nobody known" : ", set by " + (setter != null
                    ? setter.getGameProfile().getName() : owner.toString());
        }
        Tremor.LOGGER.info("Lair #{}: {} {} at {} {} {}{}", lair.id, switch (answer) {
            case WELL -> want.is(TremorBlocks.OIL_MASS.get()) ? "crusts over" : "wells back over";
            default -> "swallows";
        }, what, pos.getX(), pos.getY(), pos.getZ(), into == null || into.isEmpty() ? "" : ", into the belly " + into);
        status(level, "lair: " + (answer == LairRules.Answer.WELL ? want.is(TremorBlocks.OIL_MASS.get()) ? "CRUST"
                : "WELL" : answer.name()));
    }

    /**
     * A block the pool swallows, before its oil closes over it: sinking out of sight ({@link #swallow}) with its other
     * half if it is a bed or a door, wherever that stands; what it held and the block itself as an item, as a silk
     * touch pick takes it (none for bedrock or a command block, which are simply gone), are what it gives the belly.
     */
    private static List<ItemStack> take(ServerLevel level, Lair lair, BlockPos pos, BlockState state) {
        List<ItemStack> into = new ArrayList<>();
        BlockPos other = other(pos, state);
        if (other != null && level.getBlockState(other).is(state.getBlock())) {
            BlockState half = level.getBlockState(other);
            give(level, other, half, into);
            swallow(level, other, half);
            // Gone without a word to its neighbours, or the half in the oil would break and drop the bed a second time.
            level.setBlock(other, lair.want.getOrDefault(other.asLong(), Blocks.AIR.defaultBlockState()), FLAGS);
        }
        give(level, pos, state, into);
        swallow(level, pos, state);
        return into;
    }

    /** The other half of a bed or a door (or a tall flower) at {@code pos}, or null. */
    private static BlockPos other(BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof BedBlock) {
            return pos.relative(BedBlock.getConnectedDirection(state));
        }
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER ? pos.above()
                    : pos.below();
        }
        return null;
    }

    /** What the block at {@code pos} holds, taken out of it whole, and the block itself as silk touch takes it. */
    private static void give(ServerLevel level, BlockPos pos, BlockState state, List<ItemStack> into) {
        net.minecraft.world.level.block.entity.BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) {
            return; // a plain block is only eaten: a pool filled with dirt must not push older loot out of the belly
        }
        if (entity instanceof net.minecraft.world.Container box) {
            for (int i = 0; i < box.getContainerSize(); i++) {
                ItemStack stack = box.removeItemNoUpdate(i);
                if (!stack.isEmpty()) {
                    into.add(stack);
                }
            }
        }
        ItemStack pick = new ItemStack(net.minecraft.world.item.Items.NETHERITE_PICKAXE);
        pick.enchant(level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH), 1);
        into.addAll(Block.getDrops(state, level, pos, entity, null, pick));
    }

    /** Who set a block where a lair keeps its places, by level and place: it goes into the belly as theirs. */
    private static final Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, Map<Long, java.util.UUID>>
            PLACED = new HashMap<>();

    /** A player sets a block on a pool or a lair: remembered, so that what it swallows of it is theirs. */
    private static void onPlace(net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent place) {
        if (place.getEntity() instanceof ServerPlayer player && place.getLevel() instanceof ServerLevel level) {
            long at = place.getPos().asLong();
            for (Lair lair : LairData.get(level).lairs()) {
                if (lair.want.containsKey(at)) {
                    PLACED.computeIfAbsent(level.dimension(), k -> new HashMap<>()).put(at, player.getUUID());
                    return;
                }
            }
        }
    }

    /**
     * Things thrown or dropped onto its oil: once one has come to rest in it (or touched it), it sinks and goes into
     * the belly whole, as its thrower's (the owner's rule: whatever is put into the creature's oil is swallowed whole).
     */
    private static void swallowThings(ServerLevel level, Lair lair) {
        double r = LairRules.black(Math.max(lair.r0, lair.r1)) + 2;
        for (net.minecraft.world.entity.item.ItemEntity item : level.getEntitiesOfClass(
                net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(lair.x - r,
                        lair.y - 8, lair.z - r, lair.x + r, lair.y + 4, lair.z + r))) {
            if (item.isRemoved() || item.tickCount < 20 || item.isNoGravity() // a shard the ground is taking
                    || !(item.onGround() || item.isInFluidType())) {
                continue;
            }
            BlockPos at = item.blockPosition();
            if (pooled(level, lair, at) || pooled(level, lair, at.below())) {
                tremor.wasteland.Swallowing.intoLair(level, item);
                Tremor.LOGGER.info("Lair #{}: its oil swallows {} {}", lair.id, item.getItem().getCount(),
                        item.getItem().getHoverName().getString());
                status(level, "lair: SWALLOW");
            }
        }
    }

    /** What drops as the pool closes over a block it swallows is the belly's, never let into the world. */
    private static void onJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && catching != null
                && event.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item) {
            catching.add(item.getItem());
            event.setCanceled(true);
        }
    }

    /**
     * A display of a block the pool swallows sinks out of sight where it stood, at a pace of its own: drawn as its
     * block, or a chest or a bed as its item, turned as it stands ({@link #rest}; a bed's head draws it all).
     */
    private static void swallow(ServerLevel level, BlockPos pos, BlockState state) {
        net.minecraft.world.level.block.RenderShape shape = state.getRenderShape();
        if (shape != net.minecraft.world.level.block.RenderShape.MODEL
                && (shape != net.minecraft.world.level.block.RenderShape.ENTITYBLOCK_ANIMATED
                || state.hasProperty(BedBlock.PART) && state.getValue(BedBlock.PART) == BedPart.FOOT)) {
            return;
        }
        net.minecraft.world.entity.Display.BlockDisplay shown = new net.minecraft.world.entity.Display.BlockDisplay(
                net.minecraft.world.entity.EntityType.BLOCK_DISPLAY, level);
        shown.setPos(pos.getX(), pos.getY(), pos.getZ());
        net.minecraft.nbt.CompoundTag tag = shown.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        org.joml.Quaternionf rest = rest(state);
        tag.put("block_state", net.minecraft.nbt.NbtUtils.writeBlockState(state));
        tag.put("transformation", transformation(0, 0, rest));
        net.minecraft.nbt.CompoundTag dark = new net.minecraft.nbt.CompoundTag();
        dark.putInt("block", 0); // drawn in the oil's dark, so a block the stain painted black does not flash its colours
        dark.putInt("sky", 0);
        tag.put("brightness", dark);
        shown.load(tag);
        level.addFreshEntity(shown);
        shown.addTag(tremor.entity.Devour.TAG); // saved mid-way, it does not come back
        SWALLOWED.add(new Swallowed(shown, level.getGameTime() + 1,
                SWALLOW_TICKS + level.random.nextInt(SWALLOW_TICKS_MORE + 1), rest));
    }

    /**
     * How a display of {@code state} is turned to stand as the block stands: a chest or a bed is drawn by the game as
     * its item, which faces south whichever way the block does.
     */
    private static org.joml.Quaternionf rest(BlockState state) {
        net.minecraft.world.level.block.state.properties.DirectionProperty facing =
                BlockStateProperties.HORIZONTAL_FACING;
        return state.getRenderShape() == net.minecraft.world.level.block.RenderShape.ENTITYBLOCK_ANIMATED
                && state.hasProperty(facing) ? new org.joml.Quaternionf().rotationY(
                (float) Math.toRadians(-state.getValue(facing).toYRot())) : new org.joml.Quaternionf();
    }

    /** The swallowed blocks sink (smoothly on the clients, as {@code /data merge} does) and are gone. */
    private static void sink() {
        SWALLOWED.removeIf(s -> {
            if (s.shown.isRemoved()) {
                return true;
            }
            long now = s.shown.level().getGameTime();
            if (!s.slid && now >= s.slideAt) {
                s.slid = true;
                net.minecraft.nbt.CompoundTag tag = s.shown.saveWithoutId(new net.minecraft.nbt.CompoundTag());
                // Down, and a little askew, as a thing goes under.
                tag.put("transformation", transformation(-SWALLOW_DEPTH, (s.shown.getId() % 7 - 3) * 0.035F, s.rest));
                tag.putInt("interpolation_duration", s.ticks);
                tag.putInt("start_interpolation", 0);
                s.shown.load(tag);
            }
            if (now >= s.goneAt) {
                s.shown.discard();
                return true;
            }
            return false;
        });
    }

    /** A display's transformation: its block turned by {@code rest} about its middle, then askew and down {@code dy}. */
    private static net.minecraft.nbt.CompoundTag transformation(float dy, float tilt, org.joml.Quaternionf rest) {
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        org.joml.Quaternionf q = new org.joml.Quaternionf().rotateXYZ(tilt, 0, -tilt * 0.6F);
        // Turning about the middle is turning about the corner and moving back by what that moved the middle.
        org.joml.Vector3f turned = rest.transform(new org.joml.Vector3f(0.5F));
        org.joml.Vector3f back = q.transform(new org.joml.Vector3f(0.5F).sub(turned));
        q.mul(rest);
        t.put("translation", floats(back.x, back.y + dy, back.z));
        t.put("left_rotation", floats(q.x, q.y, q.z, q.w));
        t.put("right_rotation", floats(0, 0, 0, 1));
        t.put("scale", floats(1, 1, 1));
        return t;
    }

    private static net.minecraft.nbt.ListTag floats(float... values) {
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (float v : values) {
            list.add(net.minecraft.nbt.FloatTag.valueOf(v));
        }
        return list;
    }

    /**
     * A block the pool never takes the place of as it wells up or closes its sides ({@link #put}, {@link #crust}): one
     * holding things (a chest, a sign, a bed, a hopper), one the mod keeps, one that cannot be broken; the pool's own
     * oil, bed and crust are none. One put into its oil or onto its surface after it came is swallowed all the same.
     */
    private static boolean kept(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (ours(state)) {
            return false;
        }
        return state.hasBlockEntity() || state.is(TremorTags.PROTECTED) || state.getDestroySpeed(level, pos) < 0;
    }

    /** The pool's own oil, bed or crust. */
    private static boolean ours(BlockState state) {
        return state.is(TremorBlocks.OIL.get()) || state.is(TremorBlocks.OIL_BED.get()) || state.is(TremorBlocks.OIL_MASS.get());
    }

    /** Room the oil may fill as it deepens: air, a fluid or a plant, nothing held, nothing kept. */
    private static boolean hollow(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !whole(level, pos) && (state.isAir() || state.canBeReplaced() || !state.getFluidState().isEmpty())
                && !state.hasBlockEntity() && !state.is(TremorTags.PROTECTED);
    }

    /** The lair's oil taken away again: every block it took as it was, the last taken first. */
    private static void uncore(ServerLevel level, LairData data, Lair lair) {
        if (lair.oil.isEmpty()) {
            return;
        }
        List<Map.Entry<Long, BlockState>> blocks = new ArrayList<>(lair.oil.entrySet());
        for (int i = blocks.size() - 1; i >= 0; i--) {
            BlockPos pos = BlockPos.of(blocks.get(i).getKey());
            BlockState now = level.getBlockState(pos), was = blocks.get(i).getValue();
            if (was.getFluidState().is(TremorFluids.OIL_TAG)) {
                was = Blocks.AIR.defaultBlockState(); // its own leak that a crust closed over: dried
            }
            if (now.is(TremorBlocks.OIL.get()) || now.is(TremorBlocks.OIL_BED.get()) || now.is(TremorBlocks.OIL_MASS.get())
                    || now.isAir()) {
                // Whatever stands in it is lifted onto the ground as it comes back, as vanilla does on farmland.
                Block.pushEntitiesUp(now, was, level, pos);
                level.setBlock(pos, was, FLAGS);
            }
        }
        lair.oil.clear();
        lair.want.clear();
        lair.version++;
        data.setDirty();
    }

    /** The y of the highest whole block at or under {@code from} in the column with open room over it, or MIN_VALUE. */
    private static int ground(ServerLevel level, int x, int from, int z, int depth) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = from; y >= from - depth; y--) {
            if (whole(level, pos.set(x, y, z)) && !whole(level, pos.set(x, y + 1, z))) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** A whole block to stand or lie on; a tree's leaves are none (the oil and the heaps keep to the ground). */
    private static boolean whole(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(level, pos)
                && !(state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock);
    }

    /** A whole block the oil may take the place of: nothing held in it, nothing kept, nothing that cannot be broken. */
    private static boolean plainBody(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return whole(level, pos) && !state.hasBlockEntity() && !state.is(TremorTags.PROTECTED)
                && state.getDestroySpeed(level, pos) >= 0;
    }

    /** {@link #plainBody} with nothing over it but air, a plant or a layer. */
    private static boolean plain(ServerLevel level, BlockPos.MutableBlockPos pos) {
        if (!plainBody(level, pos)) {
            return false;
        }
        BlockState over = level.getBlockState(pos.move(Direction.UP));
        pos.move(Direction.DOWN);
        return over.getFluidState().isEmpty() && (over.isAir() || over.canBeReplaced()) && !over.hasBlockEntity();
    }

    /**
     * What grows on a lair's black dies, a few at a time at places of their own: a plant well inside it crumbles (one
     * in three is left a dead bush, which the black then covers), and the leaves a tree grew over it crumble from the
     * top down, so that bare trunks stand on it. Never leaves a player laid.
     */
    private static void wither(ServerLevel level, Lair lair, long now) {
        wither(level, lair.x, lair.y, lair.z, lair.radius(now), stain(lair));
    }

    /**
     * {@link #wither(ServerLevel, Lair, long)} for a stain of {@code radius} round {@code (x, y, z)}: the home lair's,
     * and a world lair's round its mouth ({@link WorldLairs}, the owner, 2026-11-22: its plants wither too).
     */
    static void wither(ServerLevel level, double cx, double cy, double cz, double radius, LairStain stain) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < WITHER_TRIES; n++) {
            double angle = level.random.nextDouble() * 2 * Math.PI, d = radius * Math.sqrt(level.random.nextDouble());
            int x = (int) Math.floor(cx + Math.cos(angle) * d), z = (int) Math.floor(cz + Math.sin(angle) * d);
            if (!level.isLoaded(pos.set(x, (int) cy, z))) {
                continue;
            }
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            BlockState state = level.getBlockState(pos.set(x, y, z));
            boolean leaves = state.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock
                    && !state.getValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT);
            if (!leaves && (!(state.getBlock() instanceof net.minecraft.world.level.block.BushBlock)
                    || state.is(Blocks.DEAD_BUSH) || !state.getFluidState().isEmpty())) {
                continue;
            }
            // Well inside the black as it lies on the ground under it (the stain's distance is across only).
            if (stain.need(16 * x + 8, 16 * y, 16 * z + 8) >= radius - 2) {
                continue;
            }
            level.destroyBlock(pos, false);
            if (!leaves && level.random.nextInt(3) == 0 && level.getBlockState(pos).isAir()
                    && Blocks.DEAD_BUSH.defaultBlockState().canSurvive(level, pos)) {
                level.setBlock(pos, Blocks.DEAD_BUSH.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    // ---- the way back ----

    /**
     * A player in the deep of the lair's oil sinks (their own client pulls them, {@link TremorLairPayload#SINK}), and
     * with their eyes under is taken into the trial, the whole of it, as the shards' ritual takes one.
     */
    private static void sinking(ServerLevel level, Lair lair, long now) {
        if (lair.oil.isEmpty() || lair.won) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            UUID id = player.getUUID();
            int[] sink = SINKING.get(id);
            if (sink != null && sink[0] != lair.id) {
                continue;
            }
            BlockPos feet = BlockPos.containing(player.getX(), player.getY() + 0.1, player.getZ());
            boolean in = player.isAlive() && !player.isSpectator() && !player.isCreative() && pooled(level, lair, feet);
            // Sunk far enough under the surface of the very column of the pool they are in.
            boolean deep = in && LairRules.sunk(top(level, lair, feet), player.getY(),
                    TremorConfig.COMMON.lair.sinkDepth.get());
            if (sink == null) {
                int[] back = CAME_BACK.get(id);
                if (back != null && back[0] == lair.id) {
                    // Back from a run that went in here and was lost, they come to in this oil: it does not take
                    // them again until they have been out of it for a second (it did at once, over and over, with
                    // no way out; and one bobbing at its surface is not out of it).
                    back[1] = in ? 0 : back[1] + 1;
                    if (back[1] >= OUT_TICKS) {
                        CAME_BACK.remove(id);
                    }
                    continue;
                }
                // A ritual called on an old pool takes its player itself; the pool waits (else two takings race).
                if (in && now >= NOT_BEFORE.getOrDefault(id, 0L)
                        && !tremor.depth.TrialRules.busy(player) && !tremor.entity.Ritual.calls(player)) {
                    if (deep) {
                        take(player, now); // came in under it at once (a dive, a fall)
                        continue;
                    }
                    SINKING.put(id, new int[]{lair.id, 0});
                    PacketDistributor.sendToPlayer(player, TremorLairPayload.of(TremorLairPayload.SINK, lair.id));
                    tremor.sound.TrialCues.grip(level, player.getX(), player.getY(), player.getZ());
                    status(level, "lair: SINK");
                }
                continue;
            }
            sink[1]++;
            if (!in || tremor.entity.Ritual.calls(player)) {
                release(player, now, 20);
            } else if (deep) {
                SINKING.remove(id);
                take(player, now);
            } else if (sink[1] >= SINK_MOST) {
                release(player, now, SINK_AGAIN); // could not get down there: let go
            }
        }
    }

    /** Taken under the oil's own black; their client goes on pulling until they are moved. */
    private static void take(ServerPlayer player, long now) {
        Tremor.LOGGER.info("Lair: {} has sunk {} blocks under its oil and is taken", player.getGameProfile().getName(),
                TremorConfig.COMMON.lair.sinkDepth.get());
        if (!Wasteland.enter(player, null, true)) {
            release(player, now, SINK_AGAIN);
        }
    }

    /** Whether {@code pos} is of the deep oil of the lair's pool as it lies now. */
    private static boolean pooled(ServerLevel level, Lair lair, BlockPos pos) {
        BlockState want = lair.want.get(pos.asLong());
        return want != null && want.is(TremorBlocks.OIL.get()) && level.getBlockState(pos).is(TremorBlocks.OIL.get());
    }

    /** The y of the topmost block of the pool's oil in the column of {@code feet}, one of them. */
    private static int top(ServerLevel level, Lair lair, BlockPos feet) {
        BlockPos.MutableBlockPos pos = feet.mutable();
        while (pooled(level, lair, pos.move(Direction.UP))) {
            // up through the column
        }
        return pos.getY() - 1;
    }

    private static void release(ServerPlayer player, long now, int again) {
        SINKING.remove(player.getUUID());
        NOT_BEFORE.put(player.getUUID(), now + again);
        PacketDistributor.sendToPlayer(player, TremorLairPayload.of(TremorLairPayload.RELEASE, 0));
    }

    // ---- the tremors ----

    /**
     * While a player is within the lair's draw and fewer tremors are gathered than its stage holds, one more rises out
     * of its black now and then; and at the last stage a big one in its middle.
     */
    private static void tremors(ServerLevel level, LairData data, Lair lair, long now, LairConfig config) {
        int wanted = LairRules.tremors(lair.stage, config.stages.get(), config.tremors.get());
        if (wanted == 0 || lair.digging || now - lair.lastRise < config.riseSeconds.get() * 20L
                || tremor.TremorSwitch.off(level) || level.getDifficulty() == Difficulty.PEACEFUL
                && !TremorConfig.COMMON.spawn.allowPeaceful.get() || !mayRise(level, lair.x, lair.z)) {
            return;
        }
        boolean near = false;
        for (ServerPlayer player : level.players()) {
            near |= !player.isSpectator() && lair.distance(player.getX(), player.getZ()) <= config.drawDistance.get();
        }
        if (!near) {
            return;
        }
        int bigMass = config.bigMass.get(), small = 0;
        boolean big = false;
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (entity != null && !entity.leaving() && holds(lair, entity.crawler().position().x(),
                    entity.crawler().position().z(), now)) {
                if (bigMass >= 2 && entity.mass() >= bigMass) {
                    big = true;
                } else {
                    small++;
                }
            }
        }
        double radius = lair.radius(now);
        if (small < wanted) {
            // Out of the black, off its middle, at a place of its own.
            for (int attempt = 0; attempt < 4; attempt++) {
                double angle = level.random.nextDouble() * 2 * Math.PI;
                double d = RISE_LEAST + level.random.nextDouble() * Math.max(1, radius * 0.8 - RISE_LEAST);
                TremorEntity risen = TremorManager.spawn(level, BlockPos.containing(lair.x + Math.cos(angle) * d,
                        lair.y + 1, lair.z + Math.sin(angle) * d), true, false);
                if (risen != null) {
                    risen(level, data, lair, risen, now, "a tremor");
                    return;
                }
            }
        } else if (bigMass >= 2 && !big && LairRules.big(lair.stage, config.stages.get())) {
            TremorEntity risen = TremorManager.spawn(level, BlockPos.containing(lair.x, lair.y - lair.craterDepth + 1,
                    lair.z), true, false);
            if (risen != null) {
                // Grown out of the ground at its whole size, as a half that divides off grows.
                risen.setMass(bigMass);
                risen.easeMass(0, bigMass, now);
                risen(level, data, lair, risen, now, "the big one, of mass " + bigMass + ",");
            }
        }
    }

    private static void risen(ServerLevel level, LairData data, Lair lair, TremorEntity risen, long now, String what) {
        lair.lastRise = now;
        data.setDirty();
        tremor.core.math.Vec3 at = risen.crawler().position();
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Lair #%d: %s rises at %.0f %.0f %.0f (tremor #%d)", lair.id, what,
                at.x(), at.y(), at.z(), risen.instance()));
        status(level, "lair: RISE");
    }

    /** The lair's tremors scatter: each turns away from its middle, sinking as it goes, and is gone. */
    private static void scatter(ServerLevel level, Lair lair, long now) {
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            if (entity == null || entity.leaving() || entity.absorbed()) {
                continue;
            }
            tremor.core.math.Vec3 at = entity.crawler().position();
            if (!holds(lair, at.x(), at.z(), now)) {
                continue;
            }
            double dx = at.x() - lair.x, dz = at.z() - lair.z, d = Math.hypot(dx, dz);
            if (d < 1e-3) {
                double angle = level.random.nextDouble() * 2 * Math.PI;
                dx = Math.cos(angle);
                dz = Math.sin(angle);
                d = 1;
            }
            entity.setLeaving(true);
            long goal = runtime.snap(BlockPos.containing(at.x() + dx / d * SCATTER, at.y() + 2, at.z() + dz / d * SCATTER));
            if (goal != tremor.core.graph.SurfaceGraph.NO_NODE) {
                runtime.moveTo(goal, null);
            }
            Tremor.LOGGER.info("Lair #{}: tremor #{} scatters", lair.id, entity.instance());
        }
    }

    /** A cleansed place: its time over, it is forgotten; while it lasts, a free tremor that comes there sinks away. */
    private static void cleanse(ServerLevel level, LairData data, long now, LairConfig config) {
        if (data.cleansed().removeIf(c -> now >= c.until())) {
            data.setDirty();
        }
        if (data.cleansed().isEmpty()) {
            return;
        }
        for (TremorRuntime runtime : TremorManager.runtimes(level)) {
            TremorEntity entity = runtime.entity();
            // One held by something else (a ritual's, a film's route, an Awakening's) is not the place's to send off.
            if (entity == null || entity.leaving() || entity.absorbed() || entity.frenzy() || !entity.aiEnabled()
                    || !entity.natural()) {
                continue;
            }
            tremor.core.math.Vec3 at = entity.crawler().position();
            if (!mayRise(level, at.x(), at.z())) {
                entity.setLeaving(true);
                runtime.stop();
                Tremor.LOGGER.info("Tremor #{} came into a cleansed place: it sinks away", entity.instance());
            }
        }
    }

    // ---- the end ----

    /**
     * The lair (or the pool) ends: its oil is put back, its stain draws back over a while, its tremors scatter; the
     * crater stays as the land now is. {@code cleansed}: a win ended it, and the place is cleansed.
     */
    private static void end(ServerLevel level, LairData data, Lair lair, boolean cleansed) {
        long now = level.getGameTime();
        LairConfig config = TremorConfig.COMMON.lair;
        uncore(level, data, lair);
        tremor.sound.TrialCues.lairEnds(level, lair.x, lair.y, lair.z, lair.stage, cleansed);
        if (lair.stage >= 1) {
            scatter(level, lair, now);
        }
        lair.runners.clear();
        lair.won = false;
        lair.ending = true;
        lair.spread(now, 0, LairRules.recedeTicks(lair.radius(now)));
        if (cleansed && config.cleansedDistance.get() > 0 && config.cleansedMinutes.get() > 0) {
            data.cleansed().add(new LairData.Cleansed(lair.x, lair.z, now + Math.round(config.cleansedMinutes.get() * 1200)));
        }
        data.setDirty();
        for (ServerPlayer player : level.players()) {
            int[] sink = SINKING.get(player.getUUID());
            if (sink != null && sink[0] == lair.id) {
                release(player, now, 20);
            }
        }
        Tremor.LOGGER.info("Lair #{} ends{}: it draws back over {} ticks", lair.id, cleansed ? ", the place cleansed" : "",
                lair.t1 - lair.t0);
        status(level, "lair: ENDING");
    }

    private static void remove(ServerLevel level, LairData data, Lair lair) {
        data.lairs().remove(lair);
        data.setDirty();
        for (ServerPlayer player : level.players()) {
            Sent sent = SENT.get(player.getUUID());
            if (sent != null && sent.versions.remove(lair.id) != null) {
                PacketDistributor.sendToPlayer(player, TremorLairPayload.of(TremorLairPayload.GONE, lair.id));
            }
        }
        Tremor.LOGGER.info("Lair #{} is gone, the ground whole", lair.id);
        status(level, "lair: GONE");
    }

    // ---- the clients ----

    /** Every player near a lair is told of it once for each change of it. */
    private static void sync(ServerLevel level, LairData data) {
        for (ServerPlayer player : level.players()) {
            Sent sent = SENT.get(player.getUUID());
            if (sent == null || sent.level != level.dimension()) {
                sent = new Sent(level.dimension(), new HashMap<>());
                SENT.put(player.getUUID(), sent);
            }
            for (Lair lair : data.lairs()) {
                if (lair.distance(player.getX(), player.getZ()) <= TRACK && !Integer.valueOf(lair.version)
                        .equals(sent.versions.get(lair.id))) {
                    sent.versions.put(lair.id, lair.version);
                    PacketDistributor.sendToPlayer(player, new TremorLairPayload(TremorLairPayload.STATE, lair.id,
                            lair.x, lair.y, lair.z, lair.seed, lair.r0, lair.t0, lair.r1, lair.t1, lair.stage,
                            lair.oil.isEmpty() ? 0 : (float) LairRules.core(lair.craterRadius),
                            lair.digging ? TremorLairPayload.DIGGING : 0));
                }
            }
        }
    }

    private static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        SENT.remove(id);
        SINKING.remove(id);
        NOT_BEFORE.remove(id);
    }

    /** A respawned player's client has a new level and nothing in it: told everything again. */
    private static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        SENT.remove(event.getEntity().getUUID());
        SINKING.remove(event.getEntity().getUUID());
    }

    /**
     * Nor does a client that went into another level (the trial and back) know this one's lairs any more: told again.
     * (A winner home through a lair saw its stain only once it ended, its next change.)
     */
    private static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        SENT.remove(event.getEntity().getUUID());
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        COLUMNS.clear();
        CAVING.clear();
        caved = 0;
        HEAPED.clear();
        SWALLOWED.clear();
        CAME_BACK.clear();
        SENT.clear();
        SINKING.clear();
        NOT_BEFORE.clear();
        STAINS.clear();
        PLACED.clear();
    }

    private static LairStain stain(Lair lair) {
        return STAINS.computeIfAbsent(lair, l -> new LairStain(l.x, l.z, l.seed));
    }

    /** A new pool at {@code at}, its stain spreading from nothing; {@code y} the top of the ground under it. */
    private static Lair make(ServerLevel level, LairData data, Vec3 at, long now, long seed) {
        int g = ground(level, (int) Math.floor(at.x), (int) Math.floor(at.y + 0.5), (int) Math.floor(at.z), 12);
        Lair lair = data.add(at.x, g == Integer.MIN_VALUE ? at.y : g + 1, at.z, seed, now);
        lair.spread(now, LairRules.POOL_RADIUS, LairRules.POOL_SPREAD_TICKS);
        tremor.sound.TrialCues.stain(level, lair.x, lair.y, lair.z, false);
        status(level, "lair: POOL");
        return lair;
    }

    /** For the autotest's waitfor ({@link tremor.command.ScriptStatus}). */
    private static void status(ServerLevel level, String text) {
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            tremor.command.ScriptStatus.bar(player, text);
        }
    }

    // ---- commands ----

    /** {@code /tremor lair make [seed]|grow|end|list|clear}, for films and tests. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("lair")
                .then(Commands.literal("make").executes(ctx -> makeCommand(ctx, null))
                        .then(Commands.argument("seed", com.mojang.brigadier.arguments.LongArgumentType.longArg())
                                .executes(ctx -> makeCommand(ctx, com.mojang.brigadier.arguments.LongArgumentType
                                        .getLong(ctx, "seed")))))
                .then(Commands.literal("grow").executes(Lairs::growCommand))
                .then(Commands.literal("end").executes(Lairs::endCommand))
                .then(Commands.literal("list").executes(Lairs::listCommand))
                .then(Commands.literal("clear").executes(Lairs::clearCommand))
                .then(Commands.literal("beat").executes(FarBeat::command)) // the far beat of a world lair, now
                .then(OilSplashes.command());
    }

    /** The lair nearest the command's place within 96 blocks, or null (said). */
    private static Lair nearest(CommandContext<CommandSourceStack> ctx) {
        Vec3 at = ctx.getSource().getPosition();
        Lair nearest = null;
        for (Lair lair : LairData.get(ctx.getSource().getLevel()).lairs()) {
            if (!lair.ending && lair.distance(at.x, at.z) <= 96
                    && (nearest == null || lair.distance(at.x, at.z) < nearest.distance(at.x, at.z))) {
                nearest = lair;
            }
        }
        if (nearest == null) {
            ctx.getSource().sendFailure(Component.literal("No pool or lair within 96 blocks"));
        }
        return nearest;
    }

    /**
     * A pool here, as a taking leaves it (nobody is in the trial for it: it stays a pool until grown or ended); with a
     * {@code seed}, of that shape every time (a film's).
     */
    private static int makeCommand(CommandContext<CommandSourceStack> ctx, Long seed) {
        ServerLevel level = ctx.getSource().getLevel();
        Lair lair = make(level, LairData.get(level), ctx.getSource().getPosition(), level.getGameTime(),
                seed != null ? seed : level.random.nextLong());
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Lair #%d: a pool at %.1f %.1f %.1f",
                lair.id, lair.x, lair.y, lair.z)), false);
        return lair.id;
    }

    /** The nearest one grows a stage now (a pool becomes a lair, as by a death), its stain spreading in seconds. */
    private static int growCommand(CommandContext<CommandSourceStack> ctx) {
        Lair lair = nearest(ctx);
        if (lair == null) {
            return 0;
        }
        ServerLevel level = ctx.getSource().getLevel();
        LairData data = LairData.get(level);
        LairConfig config = TremorConfig.COMMON.lair;
        long now = level.getGameTime();
        int stages = config.stages.get();
        if (lair.stage == 0) {
            lair.runners.clear();
            becomeLair(level, data, lair, now, LairRules.GROW_TICKS);
        } else if (lair.stage < stages) {
            stage(level, data, lair, now, lair.stage + 1, LairRules.GROW_TICKS);
        } else {
            lair.spread(now, LairRules.radius(stages, stages, config.stainRadius.get()), LairRules.GROW_TICKS);
        }
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "Lair #%d: stage %d of %d, its stain to %.1f blocks, crater %d by %d, %d tremors%s", lair.id, lair.stage,
                stages, lair.r1, LairRules.craterRadius(lair.stage, stages, config.craterRadius.get()),
                LairRules.craterDepth(lair.stage, stages, config.craterDepth.get()),
                LairRules.tremors(lair.stage, stages, config.tremors.get()),
                LairRules.big(lair.stage, stages) && config.bigMass.get() >= 2 ? " and the big one" : "")), false);
        return lair.stage;
    }

    /** The nearest one ends as a win ends it. */
    private static int endCommand(CommandContext<CommandSourceStack> ctx) {
        Lair lair = nearest(ctx);
        if (lair == null) {
            return 0;
        }
        ServerLevel level = ctx.getSource().getLevel();
        end(level, LairData.get(level), lair, true);
        ctx.getSource().sendSuccess(() -> Component.literal("Lair #" + lair.id + " ends: it draws back over "
                + (lair.t1 - lair.t0) / 20 + " s, and the place is cleansed"), false);
        return 1;
    }

    private static int listCommand(CommandContext<CommandSourceStack> ctx) {
        StringBuilder text = new StringBuilder();
        LairConfig config = TremorConfig.COMMON.lair;
        for (ServerLevel level : ctx.getSource().getServer().getAllLevels()) {
            LairData data = LairData.get(level);
            long now = level.getGameTime();
            for (Lair lair : data.lairs()) {
                int near = 0;
                for (TremorRuntime runtime : TremorManager.runtimes(level)) {
                    TremorEntity entity = runtime.entity();
                    near += entity != null && holds(lair, entity.crawler().position().x(), entity.crawler().position().z(),
                            now) ? 1 : 0;
                }
                text.append(text.isEmpty() ? "" : "\n").append(String.format(Locale.ROOT,
                        "Lair #%d in %s at %.0f %.0f %.0f: %s, stain %.1f of %.1f blocks, crater %d, oil %d blocks, "
                                + "%d tremors%s", lair.id, level.dimension().location(), lair.x, lair.y, lair.z,
                        lair.ending ? "drawing back" : lair.stage == 0 ? "a pool" : "stage " + lair.stage + " of "
                                + config.stages.get() + String.format(Locale.ROOT, " (%.0f s into it)",
                                (now - lair.stageSince) / 20.0), lair.radius(now), lair.r1, lair.craterRadius,
                        lair.oil.size(), near, lair.runners.isEmpty() ? "" : lair.won ? ", its player has won"
                                : ", " + lair.runners.size() + " of its players in the trial"));
            }
            for (LairData.Cleansed c : data.cleansed()) {
                text.append(text.isEmpty() ? "" : "\n").append(String.format(Locale.ROOT,
                        "Cleansed in %s round %.0f %.0f for %.0f s more", level.dimension().location(), c.x(), c.z(),
                        (c.until() - now) / 20.0));
            }
        }
        String all = text.isEmpty() ? "No pools or lairs" : text.toString();
        ctx.getSource().sendSuccess(() -> Component.literal(all), false);
        return 1;
    }

    /** Every pool, lair and cleansed place of the world gone at once, the oil put back (a test's clean start). */
    private static int clearCommand(CommandContext<CommandSourceStack> ctx) {
        int n = 0;
        for (ServerLevel level : ctx.getSource().getServer().getAllLevels()) {
            LairData data = LairData.get(level);
            for (Lair lair : List.copyOf(data.lairs())) {
                uncore(level, data, lair);
                lair.ending = true;
                remove(level, data, lair);
                n++;
            }
            if (!data.cleansed().isEmpty()) {
                data.cleansed().clear();
                data.setDirty();
            }
        }
        int gone = n;
        ctx.getSource().sendSuccess(() -> Component.literal(gone + " pools and lairs cleared"), false);
        return n;
    }
}
