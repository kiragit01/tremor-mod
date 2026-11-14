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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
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
 *   <li>Only a win of a run entered through a lair ends it: its oil is put back, its stain draws back over a while,
 *   its tremors scatter, the place is cleansed; the crater stays as the land now is.</li>
 * </ul>
 * The trial takes one player at a time, so one run is open at a time. {@code /tremor lair make [seed]|grow|end|list|
 * clear} for films and tests. Server thread only; registered by {@link #register}.
 */
public final class Lairs {
    /** Players within this distance of a lair (blocks, across) are told of it. */
    static final double TRACK = 192;
    /** Tremors within the stain's reach and this much more are the lair's: they keep together there. */
    static final double HOLD_MORE = 28;
    /** A winner counts as back by their pool within this distance of its middle (blocks, across). */
    static final double HOME_NEAR = 12;
    /**
     * One sinking in a lair's oil is taken once sunk {@code lair.sinkDepth} under its surface; one not down there after
     * SINK_MOST ticks, or that the trial cannot take, is let go and not pulled again for SINK_AGAIN.
     */
    static final int SINK_MOST = 100, SINK_AGAIN = 100;
    /** A tremor of a lair rises this far from its middle at least (blocks), and a scattering one makes for this far off. */
    static final double RISE_LEAST = 7, SCATTER = 48;
    /** Every half second this many places of a lair's black are looked at for a plant or a leaf to die ({@link #wither}). */
    static final int WITHER_TRIES = 48;
    /** The earth dug out of a crater is heaped round it this many blocks a tick ({@link #heap}). */
    static final int HEAP_PER_TICK = 14;
    /**
     * The pool mends what is done to it this often (ticks), answering this many places a turn, at random among them
     * (a crust that lies open is closed at once, or its oil would run).
     */
    static final int MEND_EVERY = 4, MEND_PER_TURN = 3;
    /** A block the pool swallows sinks this far (blocks) out of sight over this many ticks and more by chance. */
    static final float SWALLOW_DEPTH = 1.15F;
    static final int SWALLOW_TICKS = 16, SWALLOW_TICKS_MORE = 10;
    /**
     * A block the pool spits out flies this many ticks and this many more for every block across it goes (and up to
     * two more by chance), as high over its straight way at the middle as this and this much for every block across.
     */
    static final int SPIT_TICKS = 8;
    static final double SPIT_TICKS_PER_BLOCK = 1.5, SPIT_HIGH = 0.9, SPIT_HIGH_PER_BLOCK = 0.3;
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

    /** A block of dug earth still to be laid on a heap ({@link #heap}); not saved. */
    private record Spoil(ServerLevel level, BlockPos pos, BlockState state) {
    }

    private static final java.util.ArrayDeque<Spoil> SPOIL = new java.util.ArrayDeque<>();

    /** A display of a block the pool swallowed, sinking: it slides at {@code slideAt}, and is gone at {@code goneAt}. */
    private static final class Swallowed {
        final net.minecraft.world.entity.Display.BlockDisplay shown;
        final long slideAt, goneAt;
        final int ticks;
        boolean slid;

        Swallowed(net.minecraft.world.entity.Display.BlockDisplay shown, long slideAt, int ticks) {
            this.shown = shown;
            this.slideAt = slideAt;
            this.ticks = ticks;
            this.goneAt = slideAt + ticks + 2;
        }
    }

    private static final List<Swallowed> SWALLOWED = new ArrayList<>();

    /**
     * A block the pool spat out ({@link #spit}), flying as a display from where it stood to where it lands from game
     * time {@code at} over {@code ticks} ({@link #fly}): set down there with what it held ({@code data}), or broken
     * into its things ({@code whole} false: no free place). Not saved: it lands at once as the game stops.
     */
    private static final class Spat {
        final ServerLevel level;
        final net.minecraft.world.entity.Display.BlockDisplay shown;
        final BlockState state;
        final net.minecraft.nbt.CompoundTag data;
        final BlockPos from, to;
        final boolean whole;
        final long at;
        final int ticks;
        final double high;
        final org.joml.Quaternionf rest, tilt;
        boolean landed;

        Spat(ServerLevel level, net.minecraft.world.entity.Display.BlockDisplay shown, BlockState state,
             net.minecraft.nbt.CompoundTag data, BlockPos from, BlockPos to, boolean whole, long at, int ticks,
             double high, org.joml.Quaternionf rest, org.joml.Quaternionf tilt) {
            this.level = level;
            this.shown = shown;
            this.state = state;
            this.data = data;
            this.from = from;
            this.to = to;
            this.whole = whole;
            this.at = at;
            this.ticks = ticks;
            this.high = high;
            this.rest = rest;
            this.tilt = tilt;
        }
    }

    private static final List<Spat> SPAT = new ArrayList<>();

    private Lairs() {
    }

    public static void register(IEventBus game) {
        game.addListener(Lairs::onServerTick);
        game.addListener(Lairs::onLoggedOut);
        game.addListener(Lairs::onRespawn);
        game.addListener(Lairs::onServerStopping);
        game.addListener(Lairs::onServerStopped);
    }

    // ---- what the rest of the mod tells and asks ----

    /**
     * {@code player} is being taken into the trial from where they stand ({@code tremor.wasteland.Wasteland#enter}):
     * a pool of oil spreads there, or, taken within a pool or a lair that is there already, that one waits for them.
     * A wasteland alone ({@code whole} false: a film's) leaves nothing.
     */
    public static void taken(ServerPlayer player, boolean whole) {
        ServerLevel level = player.serverLevel();
        if (!whole || Wasteland.is(level) || Depth.is(level)) {
            return;
        }
        LairData data = LairData.get(level);
        long now = level.getGameTime();
        Lair lair = null;
        for (Lair l : data.lairs()) {
            if (!l.ending && !l.won && l.distance(player.getX(), player.getZ()) <= Math.max(LairRules.POOL_RADIUS,
                    l.radius(now)) && (lair == null || l.distance(player.getX(), player.getZ())
                    < lair.distance(player.getX(), player.getZ()))) {
                lair = l;
            }
        }
        if (lair == null) {
            lair = make(level, data, player.position(), now, level.random.nextLong());
        }
        lair.runner = player.getUUID();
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
     * The run of {@code player} in the trial is ending ({@code tremor.depth.Depth}); {@code won}: they got out. A win is
     * told here; every other end is found by the player being out of the trial ({@link LairRules#over}). A lair
     * they went in through keeps its oil until they are home and out of it ({@link #run}).
     */
    public static void trialOver(ServerPlayer player, boolean won) {
        if (!won) {
            return;
        }
        for (ServerLevel level : player.server.getAllLevels()) {
            LairData data = LairData.get(level);
            for (Lair lair : data.lairs()) {
                if (player.getUUID().equals(lair.runner) && !lair.ending) {
                    lair.won = true;
                    lair.homeTicks = 0;
                    data.setDirty();
                    Tremor.LOGGER.info("Lair #{}: {} has won; it draws back once they are home", lair.id,
                            player.getGameProfile().getName());
                }
            }
        }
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

    private static void onServerTick(ServerTickEvent.Post event) {
        for (int n = 0; n < HEAP_PER_TICK && !SPOIL.isEmpty(); n++) {
            drop(SPOIL.poll(), n);
        }
        sink();
        fly();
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
            if (lair.runner != null) {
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

    /** The run a pool waits for: over as a death once its player is out of the trial; won, it ends once they are home. */
    private static void run(ServerLevel level, LairData data, Lair lair, long now) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(lair.runner);
        if (lair.won) {
            // Home through a lair they come up in its oil (they are brought back to where it took them): it stays
            // open until they are out of it, or the ground would close round them.
            boolean home = player != null && player.isAlive() && player.level() == level
                    && lair.distance(player.getX(), player.getZ()) <= HOME_NEAR && !lair.oil.containsKey(
                    BlockPos.containing(player.getX(), player.getY() + 0.1, player.getZ()).asLong());
            lair.homeTicks = home ? lair.homeTicks + 1 : 0;
            if (player == null || lair.homeTicks >= LairRules.HOME_TICKS) {
                end(level, data, lair, true);
            }
            return;
        }
        boolean inTrial = player != null && (Wasteland.is(player.level()) || Depth.is(player.level()));
        if (!LairRules.over(player != null, inTrial, now - lair.takenAt)) {
            return;
        }
        if (player != null) {
            CAME_BACK.put(lair.runner, new int[]{lair.id, 0});
        }
        lair.runner = null;
        lair.version++;
        data.setDirty();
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
                if (lair.stage >= 1 && !lair.ending && lair.runner == null && (oldest == null || lair.born < oldest.born)) {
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
            dig(level, data, lair, radius, LairRules.craterDepth(lair.stage, stages, config.craterDepth.get()), lair.stage);
        }
    }

    private static void stage(ServerLevel level, LairData data, Lair lair, long now, int stage, long spreadTicks) {
        LairConfig config = TremorConfig.COMMON.lair;
        lair.stage = stage;
        lair.stageSince = now;
        lair.spread(now, LairRules.radius(stage, config.stages.get(), config.stainRadius.get()), spreadTicks);
        data.setDirty();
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
                });
    }

    /** What the heaps are of: dug earth and stones, block by block at random. */
    private static final Block[] SPOILS = {Blocks.COARSE_DIRT, Blocks.COARSE_DIRT, Blocks.COARSE_DIRT, Blocks.DIRT,
            Blocks.DIRT, Blocks.ROOTED_DIRT, Blocks.GRAVEL, Blocks.GRAVEL, Blocks.TUFF};

    /**
     * The earth dug out of the lair's crater is heaped round its rim ({@link LairMounds}: a few uneven lumps with
     * gaps), which is what shows a lair from far off on level ground: real blocks on plain ground only (never into
     * the crater, onto anything held or kept, or where a creature stands), laid a few a tick from the bottom up, and
     * left as the land is when the lair ends. A wider crater at the next stage takes the heaps in its way with it.
     */
    private static void heap(ServerLevel level, Lair lair, int radius, int stage, double high) {
        if (high <= 0) {
            return;
        }
        int cx = (int) Math.floor(lair.x), cy = (int) Math.floor(lair.y), cz = (int) Math.floor(lair.z);
        int reach = LairMounds.reach(radius);
        List<Spoil> blocks = new ArrayList<>();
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
                for (int up = 1; up <= h; up++) {
                    long mix = (lair.seed ^ pos.set(cx + dx, g + up, cz + dz).asLong()) * 0x9E3779B97F4A7C15L;
                    blocks.add(new Spoil(level, pos.immutable(),
                            SPOILS[(int) ((mix >>> 33) % SPOILS.length)].defaultBlockState()));
                }
            }
        }
        // From the bottom up, the blocks of a layer in no order.
        java.util.Collections.shuffle(blocks, new java.util.Random(lair.seed ^ stage));
        blocks.sort(java.util.Comparator.comparingInt(s -> s.pos().getY()));
        SPOIL.addAll(blocks);
        Tremor.LOGGER.info("Lair #{}: {} blocks of dug earth are heaped round its crater, up to {} high", lair.id,
                blocks.size(), String.format(Locale.ROOT, "%.1f", high));
    }

    /** Ground a heap may lie on: earth, sand, gravel, the world's stone, or another heap's blocks. */
    private static boolean earth(BlockState state) {
        return state.is(net.minecraft.tags.BlockTags.DIRT) || state.is(net.minecraft.tags.BlockTags.SAND)
                || state.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)
                || state.is(net.minecraft.tags.BlockTags.BASE_STONE_NETHER)
                || state.is(net.minecraft.tags.BlockTags.TERRACOTTA) || state.is(Blocks.GRAVEL)
                || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.CLAY) || state.is(Blocks.END_STONE);
    }

    /** Lays one block of a heap, if its place is still free: on something whole, in air or a plant, nobody in it. */
    private static void drop(Spoil spoil, int n) {
        ServerLevel level = spoil.level();
        BlockPos pos = spoil.pos();
        BlockState there = level.getBlockState(pos);
        if (!level.isLoaded(pos) || !(there.isAir() || there.canBeReplaced() && there.getFluidState().isEmpty())
                || !whole(level, pos.below()) || !level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                new net.minecraft.world.phys.AABB(pos)).isEmpty()) {
            return;
        }
        level.setBlock(pos, spoil.state(), Block.UPDATE_ALL);
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                net.minecraft.core.particles.ParticleTypes.BLOCK, spoil.state()), pos.getX() + 0.5, pos.getY() + 0.9,
                pos.getZ() + 0.5, 5, 0.3, 0.2, 0.3, 0.05);
        if (n % 5 == 0) {
            level.playSound(null, pos, spoil.state().getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.7F,
                    0.6F + level.random.nextFloat() * 0.3F);
        }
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
            level.playSound(null, lair.x, g + 1, lair.z, SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.BLOCKS, 1.0F, 0.5F);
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
     * its oil closing over; a side or a bottom laid open (dug, blown, pushed away) is closed by its crust
     * ({@link #crust}), which only something whole stands in for. A block holding things or kept ({@link #kept}) it
     * never replaces: put into its oil or onto its surface, it is spat out whole onto the shore with what it holds
     * ({@link #spit}); one that stood beside or under it before it came, or one that cannot be broken, it gives way to.
     */
    private static void mend(ServerLevel level, LairData data, Lair lair) {
        if (lair.want.isEmpty() || lair.digging) {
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

    private static LairRules.Answer answer(ServerLevel level, BlockPos pos, BlockState want) {
        BlockState now = level.getBlockState(pos);
        // Its own oil, bed or crust in another of its places (a side given way, a bed turned crust) is only reshaped.
        boolean empty = now.isAir() || ours(now) || now.canBeReplaced() && !now.hasBlockEntity();
        return LairRules.answer(now == want, want.is(TremorBlocks.OIL_MASS.get()), empty, whole(level, pos),
                kept(level, pos),
                now.is(TremorTags.PROTECTED) || now.hasBlockEntity() && now.getDestroySpeed(level, pos) >= 0);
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
            }
            case SWALLOW -> {
                swallow(level, pos, now);
                level.playSound(null, pos, now.getSoundType().getBreakSound(), SoundSource.BLOCKS, 0.8F, 0.5F);
                level.playSound(null, pos, SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.BLOCKS, 1.0F, 0.35F);
                level.sendParticles(black, x, y + 0.5, z, 10, 0.4, 0.1, 0.4, 0.05);
            }
            case SPIT -> {
                if (!spit(level, lair, pos, now)) {
                    return; // its shore has no room at all: it stays
                }
                level.playSound(null, pos, SoundEvents.HONEY_BLOCK_SLIDE, SoundSource.BLOCKS, 1.0F, 0.6F);
                level.sendParticles(black, x, y + 0.5, z, 12, 0.35, 0.2, 0.35, 0.1);
            }
            default -> {
                return;
            }
        }
        if (!want.getCollisionShape(level, pos).isEmpty()) {
            Block.pushEntitiesUp(level.getBlockState(pos), want, level, pos);
        }
        level.setBlock(pos, want, Block.UPDATE_ALL);
        Tremor.LOGGER.info("Lair #{}: {} {} at {} {} {}", lair.id, switch (answer) {
            case WELL -> want.is(TremorBlocks.OIL_MASS.get()) ? "crusts over" : "wells back over";
            case SPIT -> "spits out";
            default -> "swallows";
        }, what, pos.getX(), pos.getY(), pos.getZ());
        status(level, "lair: " + (answer == LairRules.Answer.WELL ? want.is(TremorBlocks.OIL_MASS.get()) ? "CRUST"
                : "WELL" : answer.name()));
    }

    /** A block the pool swallows: a display of it sinks out of sight where it stood, at a pace of its own. */
    private static void swallow(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getRenderShape() != net.minecraft.world.level.block.RenderShape.MODEL) {
            return;
        }
        net.minecraft.world.entity.Display.BlockDisplay shown = new net.minecraft.world.entity.Display.BlockDisplay(
                net.minecraft.world.entity.EntityType.BLOCK_DISPLAY, level);
        shown.setPos(pos.getX(), pos.getY(), pos.getZ());
        net.minecraft.nbt.CompoundTag tag = shown.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        tag.put("block_state", net.minecraft.nbt.NbtUtils.writeBlockState(state));
        tag.put("transformation", transformation(0, 0));
        shown.load(tag);
        level.addFreshEntity(shown);
        shown.addTag(tremor.entity.Devour.TAG); // saved mid-way, it does not come back
        SWALLOWED.add(new Swallowed(shown, level.getGameTime() + 1,
                SWALLOW_TICKS + level.random.nextInt(SWALLOW_TICKS_MORE + 1)));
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
                tag.put("transformation", transformation(-SWALLOW_DEPTH, (s.shown.getId() % 7 - 3) * 0.035F));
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

    private static net.minecraft.nbt.CompoundTag transformation(float dy, float tilt) {
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        org.joml.Quaternionf q = new org.joml.Quaternionf().rotateXYZ(tilt, 0, -tilt * 0.6F);
        t.put("translation", floats(0, dy, 0));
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
     * A block holding things or tagged tremor:protected, put into the pool's oil or onto its surface, is spat out
     * whole onto its shore with what it holds ({@link LairRules#spitTo}): taken from its place as it is, nothing of it
     * dropped into the oil, it flies there as a display in a short arc ({@link #fly}) and is set down where it lands, or
     * with no free place there breaks into its things. False if its shore has no room at all: it stays.
     */
    private static boolean spit(ServerLevel level, Lair lair, BlockPos pos, BlockState state) {
        int top = pos.getY();
        while (lair.want.containsKey(BlockPos.asLong(pos.getX(), top + 1, pos.getZ()))) {
            top++; // up to the air over its oil: the pool's surface there
        }
        java.util.Set<Long> columns = new java.util.HashSet<>();
        for (Map.Entry<Long, BlockState> e : lair.want.entrySet()) {
            if (!e.getValue().is(TremorBlocks.OIL_MASS.get())) {
                columns.add(BlockPos.asLong(BlockPos.getX(e.getKey()), 0, BlockPos.getZ(e.getKey())));
            }
        }
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int[] to = LairRules.spitTo(pos.getX(), top, pos.getZ(), lair.craterRadius, level.random.nextLong(),
                new LairRules.Shore() {
                    @Override
                    public boolean pool(int x, int z) {
                        return columns.contains(BlockPos.asLong(x, 0, z));
                    }

                    @Override
                    public int room(int x, int y, int z) {
                        if (!level.isLoaded(p.set(x, y, z)) || !open(level, p) || lair.want.containsKey(p.asLong())
                                || SPAT.stream().anyMatch(s -> s.level == level && s.to.equals(p))) {
                            return 0;
                        }
                        boolean nobody = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                                new net.minecraft.world.phys.AABB(p)).isEmpty();
                        BlockState under = level.getBlockState(p.move(Direction.DOWN));
                        return nobody && under.isFaceSturdy(level, p, Direction.UP) && !ours(under)
                                && !lair.want.containsKey(p.asLong()) ? 2 : 1;
                    }
                });
        if (to == null) {
            return false;
        }
        BlockPos land = new BlockPos(to[0], to[1], to[2]);
        net.minecraft.world.level.block.entity.BlockEntity entity = level.getBlockEntity(pos);
        net.minecraft.nbt.CompoundTag data = entity == null ? null : entity.saveWithFullMetadata(level.registryAccess());
        level.removeBlockEntity(pos); // so that the block, as its place closes, drops nothing it held into the oil
        if (state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.CHEST_TYPE)) {
            state = state.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.CHEST_TYPE,
                    net.minecraft.world.level.block.state.properties.ChestType.SINGLE); // half of a double chest
        }
        if (state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED,
                    false); // or it would be a spring of water on the shore
        }
        net.minecraft.world.entity.Display.BlockDisplay shown = new net.minecraft.world.entity.Display.BlockDisplay(
                net.minecraft.world.entity.EntityType.BLOCK_DISPLAY, level);
        shown.setPos(pos.getX(), pos.getY(), pos.getZ());
        net.minecraft.nbt.CompoundTag tag = shown.saveWithoutId(new net.minecraft.nbt.CompoundTag());
        org.joml.Quaternionf rest = rest(state);
        tag.put("block_state", net.minecraft.nbt.NbtUtils.writeBlockState(state));
        tag.put("transformation", turned(rest));
        tag.putInt("teleport_duration", 1); // its place is set every tick, and the clients go there smoothly
        // Lit all its way as where it lands: in the oil, and within the block it becomes, it would be drawn black.
        net.minecraft.nbt.CompoundTag light = new net.minecraft.nbt.CompoundTag();
        light.putInt("block", level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, land));
        light.putInt("sky", level.getBrightness(net.minecraft.world.level.LightLayer.SKY, land));
        tag.put("brightness", light);
        shown.load(tag);
        level.addFreshEntity(shown);
        shown.addTag(tremor.entity.Devour.TAG); // saved mid-way, it does not come back
        double across = Math.hypot(land.getX() - pos.getX(), land.getZ() - pos.getZ());
        float lean = 0.2F + level.random.nextFloat() * 0.15F, turn = level.random.nextFloat() * 2 * (float) Math.PI;
        SPAT.add(new Spat(level, shown, state, data, pos.immutable(), land, to[3] == 2, level.getGameTime(),
                SPIT_TICKS + (int) Math.round(SPIT_TICKS_PER_BLOCK * across) + level.random.nextInt(3),
                SPIT_HIGH + SPIT_HIGH_PER_BLOCK * across, rest,
                new org.joml.Quaternionf().rotationAxis(lean, (float) Math.cos(turn), 0, (float) Math.sin(turn))));
        return true;
    }

    /**
     * The spat blocks fly their arcs (a place a tick, smoothed on the clients), askew up to the middle of the way and
     * straight again as they come down, dripping oil, and land ({@link #land}); a display goes a tick after its block
     * stands, so that nothing is missing between them.
     */
    private static void fly() {
        SPAT.removeIf(s -> {
            long t = s.level.getGameTime() - s.at;
            if (t > s.ticks) {
                if (!s.landed) {
                    land(s);
                } else if (t > s.ticks + 1) {
                    s.shown.discard();
                    return true;
                }
                return false;
            }
            double f = Math.max(0, t) / (double) s.ticks;
            double x = s.from.getX() + (s.to.getX() - s.from.getX()) * f;
            double z = s.from.getZ() + (s.to.getZ() - s.from.getZ()) * f;
            double y = s.from.getY() + (s.to.getY() - s.from.getY()) * f + s.high * 4 * f * (1 - f);
            s.shown.setPos(x, y, z);
            if (t == 1 || t == 1 + s.ticks / 2) {
                net.minecraft.nbt.CompoundTag tag = s.shown.saveWithoutId(new net.minecraft.nbt.CompoundTag());
                tag.put("transformation", turned(t == 1 ? new org.joml.Quaternionf(s.tilt).mul(s.rest) : s.rest));
                tag.putInt("interpolation_duration", t == 1 ? s.ticks / 2 : s.ticks - s.ticks / 2 - 1);
                tag.putInt("start_interpolation", 0);
                s.shown.load(tag);
            }
            if (t % 2 == 0) {
                s.level.sendParticles(drops(), x + 0.5, y + 0.2, z + 0.5, 2, 0.25, 0.1, 0.25, 0);
            }
            return false;
        });
    }

    /** A spat block comes down: set down whole with what it held, or (no free place) broken there into its things. */
    private static void land(Spat s) {
        s.landed = true;
        ServerLevel level = s.level;
        BlockPos at = s.to;
        while (!open(level, at) && at.getY() < level.getMaxBuildHeight() - 1) {
            at = at.above(); // something was put where it was to land: it lands on that
        }
        Block.pushEntitiesUp(level.getBlockState(at), s.state, level, at);
        level.setBlock(at, s.state, Block.UPDATE_ALL);
        net.minecraft.world.level.block.entity.BlockEntity entity = level.getBlockEntity(at);
        if (entity != null && s.data != null) {
            entity.loadWithComponents(s.data, level.registryAccess());
            entity.setChanged();
        }
        String what = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.state.getBlock()).toString();
        if (s.whole) {
            level.playSound(null, at, s.state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 1.0F, 0.8F);
            Tremor.LOGGER.info("Lair: {} spat out of {} {} {} is set down at {} {} {}, {} blocks off, with {}", what,
                    s.from.getX(), s.from.getY(), s.from.getZ(), at.getX(), at.getY(), at.getZ(),
                    String.format(Locale.ROOT, "%.1f", Math.sqrt(s.from.distSqr(at))),
                    entity == null ? "nothing" : entity.saveWithoutMetadata(level.registryAccess()));
        } else {
            level.destroyBlock(at, true);
            for (net.minecraft.world.entity.item.ItemEntity item : level.getEntitiesOfClass(
                    net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(0.5),
                    e -> e.tickCount == 0)) {
                item.setPos(at.getX() + 0.5, at.getY() + 0.1, at.getZ() + 0.5);
                item.setDeltaMovement(Vec3.ZERO); // straight down onto the shore, never off it into the oil
            }
            Tremor.LOGGER.info("Lair: {} spat out of {} {} {} finds no free place on the shore and breaks into its "
                    + "things at {} {} {}", what, s.from.getX(), s.from.getY(), s.from.getZ(), at.getX(), at.getY(),
                    at.getZ());
        }
        level.sendParticles(drops(), at.getX() + 0.5, at.getY() + 0.15, at.getZ() + 0.5, 6, 0.35, 0.05, 0.35, 0.05);
        status(level, "lair: LANDED");
    }

    /** Room a spat block may come down in: air or a plant, no fluid, nothing of the pool's. */
    private static boolean open(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.canBeReplaced() && state.getFluidState().isEmpty() && !ours(state);
    }

    /** The oil's black drops. */
    private static net.minecraft.core.particles.BlockParticleOption drops() {
        return new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,
                crustState());
    }

    /** A display's transformation turning its block by {@code q} about its middle. */
    private static net.minecraft.nbt.CompoundTag turned(org.joml.Quaternionf q) {
        org.joml.Vector3f moved = q.transform(new org.joml.Vector3f(0.5F));
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        t.put("translation", floats(0.5F - moved.x, 0.5F - moved.y, 0.5F - moved.z));
        t.put("left_rotation", floats(q.x, q.y, q.z, q.w));
        t.put("right_rotation", floats(0, 0, 0, 1));
        t.put("scale", floats(1, 1, 1));
        return t;
    }

    /**
     * How a display of {@code state} is turned to stand as the block stands: a chest is drawn by the game as its item,
     * which faces south whichever way the chest does.
     */
    private static org.joml.Quaternionf rest(BlockState state) {
        net.minecraft.world.level.block.state.properties.DirectionProperty facing =
                net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        return state.getRenderShape() == net.minecraft.world.level.block.RenderShape.ENTITYBLOCK_ANIMATED
                && state.hasProperty(facing) ? new org.joml.Quaternionf().rotationY(
                (float) Math.toRadians(-state.getValue(facing).toYRot())) : new org.joml.Quaternionf();
    }

    /** A spat block still flying as the game stops lands at once: what it holds is never lost with its display. */
    private static void onServerStopping(ServerStoppingEvent event) {
        for (Spat s : SPAT) {
            if (!s.landed) {
                land(s);
            }
            s.shown.discard();
        }
        SPAT.clear();
    }

    /**
     * A block the pool never takes the place of, by any path: one holding things (a chest, a sign, a bed, a hopper),
     * one the mod keeps, one that cannot be broken; the pool's own oil, bed and crust are none.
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
        double radius = lair.radius(now);
        LairStain stain = stain(lair);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; n < WITHER_TRIES; n++) {
            double angle = level.random.nextDouble() * 2 * Math.PI, d = radius * Math.sqrt(level.random.nextDouble());
            int x = (int) Math.floor(lair.x + Math.cos(angle) * d), z = (int) Math.floor(lair.z + Math.sin(angle) * d);
            if (!level.isLoaded(pos.set(x, (int) lair.y, z))) {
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
                if (in && now >= NOT_BEFORE.getOrDefault(id, 0L) && free(level.getServer())) {
                    if (deep) {
                        take(player, now); // came in under it at once (a dive, a fall)
                        continue;
                    }
                    SINKING.put(id, new int[]{lair.id, 0});
                    PacketDistributor.sendToPlayer(player, TremorLairPayload.of(TremorLairPayload.SINK, lair.id));
                    level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.HONEY_BLOCK_SLIDE,
                            SoundSource.PLAYERS, 1.0F, 0.5F);
                    status(level, "lair: SINK");
                }
                continue;
            }
            sink[1]++;
            if (!in) {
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

    /** Whether the trial can take a player now: nobody is in it (it takes one at a time), and its place is there. */
    private static boolean free(MinecraftServer server) {
        if (server.getLevel(Wasteland.KEY) == null) {
            return false;
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (Lair lair : LairData.get(level).lairs()) {
                if (lair.runner != null) {
                    return false;
                }
            }
        }
        return true;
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
        if (lair.stage >= 1) {
            scatter(level, lair, now);
        }
        lair.runner = null;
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

    private static void onServerStopped(ServerStoppedEvent event) {
        SPOIL.clear();
        SWALLOWED.clear();
        SPAT.clear();
        CAME_BACK.clear();
        SENT.clear();
        SINKING.clear();
        NOT_BEFORE.clear();
        STAINS.clear();
    }

    private static LairStain stain(Lair lair) {
        return STAINS.computeIfAbsent(lair, l -> new LairStain(l.x, l.z, l.seed));
    }

    /** A new pool at {@code at}, its stain spreading from nothing; {@code y} the top of the ground under it. */
    private static Lair make(ServerLevel level, LairData data, Vec3 at, long now, long seed) {
        int g = ground(level, (int) Math.floor(at.x), (int) Math.floor(at.y + 0.5), (int) Math.floor(at.z), 12);
        Lair lair = data.add(at.x, g == Integer.MIN_VALUE ? at.y : g + 1, at.z, seed, now);
        lair.spread(now, LairRules.POOL_RADIUS, LairRules.POOL_SPREAD_TICKS);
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
                .then(Commands.literal("clear").executes(Lairs::clearCommand));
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
            lair.runner = null;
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
                        lair.oil.size(), near, lair.runner == null ? "" : lair.won ? ", its player has won"
                                : ", its player is in the trial"));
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
