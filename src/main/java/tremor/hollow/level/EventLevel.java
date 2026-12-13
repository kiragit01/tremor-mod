package tremor.hollow.level;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.awakening.Outcomes;
import tremor.block.TremorBlocks;
import tremor.config.Difficulty;
import tremor.config.TremorConfig;
import tremor.hollow.HollowBox;
import tremor.hollow.HollowEvent;
import tremor.hollow.TickBudget;
import tremor.network.TremorHollowStatePayload;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * The level of one event of the hollow (SPEC 9, phase 2): what is played out in the copy around the swallowed player.
 * Runtime only (an event does not survive a restart). Server thread only.
 * <p>
 * <b>Before the player arrives</b> ({@link #prepare}, while the screen is still dark, within the
 * {@code hollow.budgetMillis} per tick that the copying and clearing of all events share, as it finishes the copy; then
 * the light engine is waited for): a snapshot of the copy around the player is read ({@link GridReader}, a chunk column
 * at a time); a tight place around the player is widened into a cave some 16 blocks across ({@link Widening}); the
 * network of ways is planned on the snapshot ({@link WayPlanner}, a part at a time): the node under the ground
 * {@code nodeMinDistance}..{@code nodeMaxDistance} steps away, the way to it (from a throat on open ground) kept open
 * for good, {@code minDeadEnds}..{@code maxDeadEnds} dead ends, walled corridors where they pass through caves; then
 * the blocks are written, a batch at a time. All of it stays inside the copy, {@value #MARGIN} blocks from its sides,
 * top and bottom (a block over the floor of the world, where the copy lies on it) and a quarter of its radius (4
 * blocks at least) from its round edge (a seal or a wall a block further out at most); what is carved is sealed from the fluids, lava and fire around it. No pit is left to be stuck in: a place a player falls into and cannot walk out of
 * gets a ragged heap of rubble to climb out by ({@link Scree}). The time it took is logged.
 * <p>
 * <b>While the player is inside</b> ({@link #tick}, within {@code hollow.level.budgetMillis}):
 * <ul>
 *   <li>the closing ({@link ClosingSchedule}, {@link Closer}): after a grace period the edges close in, faster with
 *   the noise the player makes ({@link #noise}), paused by lures ({@link #lure});</li>
 *   <li>the moving walls ({@link WallShifter});</li>
 *   <li>the soft ground ({@link Mire}): a player who stands still sinks; pulled in over the eyes is the defeat
 *   ({@link Outcomes#defeat});</li>
 *   <li>the edge: a player who gets within a block of the round edge of the copy, over its top (flying, on a pillar)
 *   or under its bottom (dug through) is out ({@link Outcomes#edgeEscape}, which finds the place to come out at);</li>
 *   <li>the node: breaking it is the victory ({@link #nodeBroken}, {@link Outcomes#victory}); a node gone otherwise
 *   comes back;</li>
 *   <li>the player gets the state of the hollow ({@link TremorHollowStatePayload}) every {@value #SYNC_TICKS} ticks
 *   and on changes.</li>
 * </ul>
 * Once an outcome is called (or the event has one, {@link HollowEvent#outcome}) everything stands still. A level that
 * fails ({@link #fail}) stands still too, and {@link HollowLevels} brings its player back.
 */
final class EventLevel {
    /** A plan whose node is nearer the player than this (blocks) is no level: the event is called off. */
    private static final int NEAREST_NODE = 4;
    /** Stays this far inside the sides, top and bottom of the copy (blocks). */
    private static final int MARGIN = 3;
    /** The planning looks this far above the player's feet (blocks)... */
    private static final int SNAPSHOT_ABOVE = 12;
    /** ...and this far below: the node goes under the ground, on open ground some 10 blocks down. */
    private static final int SNAPSHOT_BELOW = 20;
    /** How far around the player open space counts for the widening (blocks). */
    private static final int WIDEN_RADIUS = 8;
    /**
     * The widened cave: radius and height under its middle (some 16 blocks across, 6 high, give or take the wobble of
     * {@link Widening}: some 700 open blocks, well over {@code widenBelow}).
     */
    private static final double CAVE_RADIUS = 8;
    private static final double CAVE_HEIGHT = 6;
    /** Blocks written between two looks at the clock. */
    private static final int CLOCK_EVERY = 32;
    /** How far the closing front wanders in and out (blocks). */
    private static final double FRONT_WOBBLE = 1.5;
    /** Standing within this distance of where the player stopped is standing still (blocks, SPEC 9). */
    private static final double STILL_DISTANCE = 0.25;
    /** {@link #walk}'s steps meaning "to the next fork on the way" ({@code /tremor hollow walk fork}). */
    static final int NEXT_FORK = Integer.MAX_VALUE;
    /** Where {@code /tremor hollow fork} put the player last (x, y, z, yaw), or null. */
    private float[] lastFork;

    /** {@code /tremor hollow fork again}: back where the last fork put the player, the same way faced (films). */
    String forkAgain(ServerPlayer player) {
        if (lastFork == null) {
            return "No fork yet";
        }
        player.teleportTo(hollow, lastFork[0], lastFork[1], lastFork[2], lastFork[3], 25);
        return "Back before the fork";
    }

    /** Fork cells this few steps apart are one fork ({@link #forks}). */
    private static final int FORK_MERGE = 3;
    /** How deep the ground softens at most: a little over the eye height of a standing player (blocks). */
    private static final double SINK_DEPTH = 1.75;
    /** The state goes to the player this often at least (ticks)... */
    private static final int SYNC_TICKS = 10;
    /** ...and every this many ticks while the player sinks by {@value #SINK_STEP} or more. */
    private static final int SINK_SYNC_TICKS = 2;
    private static final double SINK_STEP = 0.02;
    /** ...and as soon as the player gets this much nearer to or further from the light of the way out. */
    private static final double EXIT_STEP = 0.05;
    /** How far along the escape tunnel the light of the way out shows through the fog (blocks off it). */
    private static final double EXIT_REACH = 12;
    /** The node is looked for this often (ticks). */
    private static final int NODE_CHECK_TICKS = 20;
    /** {@code /tremor hollow walk} walks up to this many times the longest way planned ({@code nodeMaxDistance}). */
    private static final int WALK_LENGTHS = 4;

    private enum Stage {
        READ, WIDEN, PLAN, WRITE, LIGHT, WALL, READY
    }

    private final ServerLevel hollow;
    private final HollowEvent event;
    /** Id of the level in {@link TremorHollowStatePayload#event}: new for every swallow while the server runs. */
    private final int id;
    private final long seed;
    private final HollowBox box;
    private final double centreX;
    private final double centreY;
    /** A nightmare hollow ({@link tremor.hollow.Nightmare}): far harder, no way out by the edge. */
    private final boolean nightmare;
    private final double centreZ;
    /** Horizontal radius of the copy: the edge. */
    private final double boxRadius;
    /** The player's feet on arrival. */
    private final BlockPos start;
    /** Where the planning may change blocks and put the node. */
    private final VoxelGrid.Region region;

    private Stage stage = Stage.READ;
    private GridReader reader;
    private VoxelGrid grid;
    private WayPlanner planner;
    /** What the widening changes, until it is merged with the plan of the network. */
    private Widening.Cave cave;
    /** The cells to empty, then the cells to fill; {@link #written} of them are written so far. */
    private long[] carving;
    private long[] filling;
    private int written;
    private final LongOpenHashSet changedChunks = new LongOpenHashSet();
    private final List<CompletableFuture<?>> light = new ArrayList<>();
    private int openAround;
    private boolean widened;
    /** How big the widened cave is, for the log and the status; empty if there is none. */
    private String caveSize = "";
    private int dug;
    private int filled;
    /** Blocks left hanging over dug cells that were taken away ({@link #uncover}). */
    private int uncovered;
    /** The scree out of the copy's pits ({@link Scree}), its cells (laid as rubble) and the time it took; null before. */
    private Scree.Result scree;
    private LongSet screeCells = new LongOpenHashSet();
    private double screeMillis;
    /** The hearts (nodes) placed, in the order planned (the tremor's mass of them, as many as fitted). */
    private final List<BlockPos> nodes = new ArrayList<>();
    /** Which of them are broken, by index. */
    private boolean[] broken = new boolean[0];
    /** The time the hearts broken while others were left added ({@code hollow.heartBonusSeconds} each). */
    private final HeartClock clock = new HeartClock();
    /** The open cells of the way to the node: never filled, never moved into. */
    private LongSet way = new LongOpenHashSet();
    /** The player's way out to the way through the closing ({@link Lifeline}): kept open while it is the player's. */
    private LongSet lifeline = new LongOpenHashSet();
    /** The feet the lifeline was found from ({@link BlockPos#asLong}). */
    private long lifelineFrom = Long.MIN_VALUE;
    /** The lifeline is looked for again this often (ticks) while the player stands, as the copy changes around. */
    private static final int LIFELINE_TICKS = 20;
    /** The copy now, as the lifeline's walk sees it. */
    private final Lifeline.Cells cells = new Lifeline.Cells() {
        private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

        @Override
        public boolean passable(long cell) {
            net.minecraft.world.level.block.state.BlockState state = hollow.getBlockState(at.set(cell));
            return state.getCollisionShape(hollow, at).isEmpty() && !Materials.hazard(state);
        }

        @Override
        public boolean firm(long cell) {
            net.minecraft.world.level.block.state.BlockState state = hollow.getBlockState(at.set(cell));
            return !state.getCollisionShape(hollow, at).isEmpty() && !Materials.hazard(state);
        }

        @Override
        public boolean water(long cell) {
            return hollow.getFluidState(at.set(cell)).is(net.minecraft.tags.FluidTags.WATER);
        }
    };
    /** Cells of the escape tunnel from its mouth told to the client for the draught (the mock of the sign). */
    private static final int DRAUGHT_CELLS = 10;
    /** The one way out besides the node ({@link EscapeTunnel}); none in a nightmare. */
    private EscapeTunnel tunnel = EscapeTunnel.NONE;
    /** The light at the end of the escape tunnel ({@link CellKey}, the cell at feet height), once written; or none. */
    private long exitLight = NO_EXIT;
    private static final long NO_EXIT = Long.MIN_VALUE;
    /** The network as planned; null until then. */
    private WayPlanner.Plan plan;
    /** The steps to the node it was planned for ({@code nodeMinDistance}..{@code nodeMaxDistance} then). */
    private int minLength;
    private int maxLength;
    /** The box of the snapshot the planning read (bounds inclusive), for {@link #walk}; null until it is read. */
    private BlockPos snapshotMin;
    private BlockPos snapshotMax;
    private double prepareMillis;
    private int prepareTicks;
    private int planSteps;
    /** Server time each stage of the preparation took (nanoseconds), by {@link Stage#ordinal}. */
    private final long[] stageNanos = new long[Stage.values().length];
    private String failure;

    private ClosingSchedule schedule;
    private Closer closer;
    private final WallShifter walls = new WallShifter();
    private Mire mire;
    private long ticks;
    /** How deep the edge of the copy is closed before the player comes in (blocks). */
    private static final double WALL_BLOCKS = 6;
    /** The wall is made within this many ticks at most. */
    private static final int WALL_MAX_TICKS = 100;
    /** The player is brought back if still inside this long after the outcome (ticks)... */
    private static final int STUCK_TICKS = 600;
    /** ...or this long while a crater is dug, which a defeat waits for (a big one on a slow server takes a while). */
    private static final int STUCK_DIGGING_TICKS = 3600;
    private boolean outcomeCalled;
    /** {@link #prepareTicks} when the wall began ({@link #wall}). */
    private int wallFrom;
    /** Ticks the player has been inside since the outcome was decided. */
    private int ticksAfterOutcome;

    private long sentTick = Long.MIN_VALUE / 2;
    private float sentSink;
    /** {@link #breath} last sent. */
    private float sentBreath = 1;
    private float sentExit;
    private int sentBeat;
    private List<BlockPos> sentNode = List.of();
    private long workNanos;
    private long worstNanos;

    EventLevel(ServerLevel hollow, HollowEvent event, int id) {
        this.hollow = hollow;
        this.event = event;
        this.id = id;
        nightmare = tremor.hollow.Nightmare.is(event.player());
        ServerPlayer taken = hollow.getServer().getPlayerList().getPlayer(event.player());
        // The tremor takes them once more: counted once they are in (HollowManager), not by a level made again.
        marks = taken != null ? tremor.hollow.Marks.next(taken) : 1;
        boolean marksOn = TremorConfig.COMMON.marks.enabled.get();
        cachesWanted = Complications.caches(Complications.marksFor(Complications.Kind.CACHES, marks, marksOn));
        // The ear and the throat of the events' pool took the sleepers' place (2026-11-27): only a test forces them on.
        sleepersWanted = Boolean.TRUE.equals(Complications.forced(Complications.Kind.SLEEPERS))
                ? Complications.sleepers(Math.max(marks, tremor.hollow.Marks.SLEEPERS_FROM)) : 0;
        darkness = Complications.marksFor(Complications.Kind.DARKNESS, marks, marksOn) > 0;
        box = event.hollowBox();
        centreX = (box.minX() + box.maxX() + 1) / 2.0;
        centreZ = (box.minZ() + box.maxZ() + 1) / 2.0;
        Vec3 arrival = event.toHollow(event.origin().position());
        centreY = arrival.y;
        start = BlockPos.containing(arrival);
        boxRadius = (box.sizeX() - 1) / 2.0;
        seed = LevelNoise.mix(event.player().getMostSignificantBits() ^ event.player().getLeastSignificantBits()
                ^ event.createdGameTime());
        double inner = boxRadius - Math.max(4, boxRadius / 4);
        // On the floor of the world there is nothing under the copy to dig out into: down to a row over that floor.
        int bottom = box.minY() <= hollow.getMinBuildHeight() ? hollow.getMinBuildHeight() + 1 : box.minY() + MARGIN;
        region = (x, y, z) -> x >= box.minX() + MARGIN && x <= box.maxX() - MARGIN && z >= box.minZ() + MARGIN
                && z <= box.maxZ() - MARGIN && y >= bottom && y <= box.maxY() - MARGIN
                && square(x + 0.5 - centreX) + square(z + 0.5 - centreZ) <= inner * inner;
    }

    // ---- before the player arrives ----

    /**
     * One tick of the preparation: parts of it while {@code budget} has time (the tick's {@code hollow.budgetMillis},
     * shared with the copying and the clearing of every event and the preparation of the others), at least one; true
     * once the level is ready (the player may be moved in).
     */
    boolean prepare(TickBudget budget) {
        if (stage != Stage.READY && !budget.hasTime()) {
            return false; // the tick's time is spent (on the copying, or on another level): the next part next tick
        }
        long begin = System.nanoTime();
        if (stage != Stage.READY) {
            prepareTicks++;
        }
        try {
            do {
                Stage part = stage;
                long from = System.nanoTime();
                switch (stage) {
                    case READ -> read();
                    case WIDEN -> widen();
                    case PLAN -> plan();
                    case WRITE -> write(budget);
                    case LIGHT -> settle();
                    case WALL -> wall(budget);
                    case READY -> {
                    }
                }
                stageNanos[part.ordinal()] += System.nanoTime() - from;
            } while (stage != Stage.LIGHT && stage != Stage.READY && budget.hasTime());
        } finally {
            prepareMillis += (System.nanoTime() - begin) / 1e6;
        }
        return stage == Stage.READY;
    }

    /** Something went wrong: the level stands still for good (its player is brought back by {@link HollowLevels}). */
    void fail(RuntimeException e) {
        failure = e.toString();
        stage = Stage.READY;
        reader = null;
        grid = null;
        planner = null;
        cave = null;
        carving = null;
        filling = null;
        light.clear();
    }

    /** Reads the next chunk column of the snapshot. */
    private void read() {
        if (reader == null) {
            TremorConfig.HollowLevel config = TremorConfig.COMMON.hollow.level;
            int reach = (int) Math.ceil(Difficulty.current().nodeDistance(
                    Math.max(config.nodeMinDistance.get(), config.nodeMaxDistance.get()))
                    * tremor.hollow.Marks.nodeFactor(marks)) + MARGIN;
            snapshotMin = new BlockPos(Math.max(box.minX(), start.getX() - reach),
                    Math.max(box.minY(), start.getY() - SNAPSHOT_BELOW), Math.max(box.minZ(), start.getZ() - reach));
            snapshotMax = new BlockPos(Math.min(box.maxX(), start.getX() + reach),
                    Math.min(box.maxY(), start.getY() + SNAPSHOT_ABOVE), Math.min(box.maxZ(), start.getZ() + reach));
            reader = new GridReader(hollow, snapshotMin.getX(), snapshotMin.getY(), snapshotMin.getZ(),
                    snapshotMax.getX(), snapshotMax.getY(), snapshotMax.getZ());
        }
        if (reader.step()) {
            grid = reader.grid();
            reader = null;
            stage = Stage.WIDEN;
        }
    }

    /** Widens a tight place into a cave (in the snapshot; the blocks are written with the network's). */
    private void widen() {
        TremorConfig.HollowLevel config = TremorConfig.COMMON.hollow.level;
        int threshold = config.widenBelow.get();
        openAround = Widening.openSpace(grid, start.getX(), start.getY(), start.getZ(), WIDEN_RADIUS,
                Math.max(threshold, 1));
        if (Widening.needed(openAround, threshold)) {
            cave = Widening.cave(grid, region, start.getX(), start.getY(), start.getZ(), CAVE_RADIUS, CAVE_HEIGHT,
                    seed);
            cave.applyTo(grid);
            widened = true;
            caveSize = size(cave.carve());
        }
        double far = (nightmare ? tremor.hollow.Nightmare.NODE_FACTOR : 1) * Difficulty.current().nodeDistance(1)
                * tremor.hollow.Marks.nodeFactor(marks);
        minLength = (int) Math.round(config.nodeMinDistance.get() * far);
        maxLength = Math.max(minLength, (int) Math.round(config.nodeMaxDistance.get() * far));
        planner = new WayPlanner(grid, region, start.getX(), start.getY(), start.getZ(), new WayPlanner.Params(
                minLength, maxLength, config.nodeMinStraight.get(), config.minDeadEnds.get(),
                Math.max(config.minDeadEnds.get(), config.maxDeadEnds.get()), event.hearts(), cachesWanted), seed + 1);
        stage = Stage.PLAN;
    }

    /**
     * A part of the planning of the network; once it is done, what the cave and the network change is merged into the
     * blocks to write: a cell the cave filled and the network empties is empty, and the other way round.
     */
    private void plan() {
        planSteps++;
        if (!planner.step()) {
            return;
        }
        plan = planner.plan();
        planner = null;
        int nearest = Math.min(NEAREST_NODE, minLength); // a node asked for nearer in the config is no failure
        if (BlockPos.of(plan.node()).distSqr(start) < nearest * nearest) {
            // Hemmed in (the top of the world over the head; the floor of the world under the feet, should no way fit
            // over it even so): no node, or one won in seconds.
            throw new IllegalStateException("no room for a way to a node: it would be "
                    + BlockPos.of(plan.node()).toShortString() + " from the player at " + start.toShortString());
        }
        if (!nightmare) {
            tunnel = EscapeTunnel.plan(grid, plan, centreX, centreZ, start.getX(), start.getY(), start.getZ(),
                    boxRadius, seed);
            if (tunnel == null) {
                throw new IllegalStateException("no escape tunnel a player walks from " + start.toShortString()
                        + " to the edge");
            }
        }
        Set<Long> carve = new LinkedHashSet<>();
        Set<Long> fill = new LinkedHashSet<>();
        if (cave != null) {
            carve.addAll(cave.carve());
            fill.addAll(cave.fill());
            cave = null;
        }
        carve.removeAll(plan.fill());
        fill.removeAll(plan.carve());
        carve.addAll(plan.carve());
        fill.addAll(plan.fill());
        // The escape tunnel goes through whatever is there; its floors and seals are never a cell of the ways
        // (EscapeTunnel), and over the cave they close what the cave opened under it.
        fill.removeAll(tunnel.carve());
        carve.addAll(tunnel.carve());
        carve.removeAll(tunnel.floor());
        fill.addAll(tunnel.floor());
        // No pit to be stuck in: the grid as it will be, and a scree out of every place a player falls into.
        long screeFrom = System.nanoTime();
        carve.forEach(grid::carve);
        fill.forEach(grid::fill);
        plan.nodes().forEach(grid::carve);
        List<Long> exits = new ArrayList<>(tunnel.carve());
        exits.addAll(plan.nodes());
        Set<Long> keep = new java.util.HashSet<>(plan.network());
        keep.addAll(tunnel.carve());
        keep.add(start.asLong());
        keep.add(start.above().asLong());
        scree = Scree.lay(grid, region, start.asLong(), exits, keep, seed + 2);
        screeMillis = (System.nanoTime() - screeFrom) / 1e6;
        fill.addAll(scree.fill());
        screeCells = new LongOpenHashSet(scree.fill());
        grid = null;
        carving = carve.stream().mapToLong(Long::longValue).toArray();
        filling = fill.stream().mapToLong(Long::longValue).toArray();
        way = new LongOpenHashSet(plan.way());
        way.addAll(tunnel.carve());
        way.addAll(plan.pockets()); // the caches' pockets stay open as the ways do
        stage = Stage.WRITE;
    }

    /**
     * Empties the cells to carve (air), then fills the cells to fill (floors, walls, sealed fluids) with what is around
     * them, while {@code budget} has time; once all are written, places the node and waits for the light.
     */
    private void write(TickBudget budget) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int n = 0; written < carving.length + filling.length; n++) {
            if (n > 0 && n % CLOCK_EVERY == 0 && !budget.hasTime()) {
                return;
            }
            if (written < carving.length) {
                pos.set(carving[written]);
                if (!hollow.getBlockState(pos).isAir()) {
                    hollow.setBlock(pos, Materials.AIR, Materials.FLAGS);
                    changedChunks.add(ChunkPos.asLong(pos));
                    dug++;
                }
            } else {
                pos.set(filling[written - carving.length]);
                hollow.setBlock(pos, screeCells.contains(pos.asLong()) ? Materials.scree(hollow, pos, seed)
                        : Materials.floor(hollow, pos), Materials.FLAGS);
                changedChunks.add(ChunkPos.asLong(pos));
                filled++;
            }
            written++;
        }
        uncover(pos);
        carving = null;
        filling = null;
        // The light at the end of the escape tunnel, in cells it carved.
        tunnel.glow(centreX, centreZ, start.getY(), boxRadius - 1).forEach((cell, level) -> {
            if (exitLight == NO_EXIT) {
                exitLight = cell;
            }
            pos.set(cell);
            hollow.setBlock(pos, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, level), Materials.FLAGS);
            changedChunks.add(ChunkPos.asLong(pos));
        });
        for (long cell : plan.nodes()) {
            BlockPos at = BlockPos.of(cell);
            // Only if the planning had nowhere to go at all would it be the player's own cell: then there is no node.
            if (!at.equals(start) && !at.equals(start.above())) {
                hollow.setBlock(at, TremorBlocks.HEART_NODE.get().defaultBlockState(), Materials.FLAGS);
                changedChunks.add(ChunkPos.asLong(at));
                nodes.add(at);
            }
        }
        broken = new boolean[nodes.size()];
        for (BlockPos at : caches.lay(hollow, event.player(), plan.caches(), plan.cacheSteps())) {
            changedChunks.add(ChunkPos.asLong(at));
        }
        for (long chunk : changedChunks) {
            light.add(hollow.getChunkSource().getLightEngine().waitForPendingTasks(ChunkPos.getX(chunk),
                    ChunkPos.getZ(chunk)));
        }
        stage = Stage.LIGHT;
    }

    /**
     * Before the player comes in, the closing fills the outer {@value #WALL_BLOCKS} blocks of the copy (the user's
     * wish: with shaders, which light the darkness away, the copy ended in the open and was eaten away from there; now
     * its edge is the closing wall from the first moment, and it closes in from there), within the tick's budget, for
     * {@value #WALL_MAX_TICKS} ticks at most.
     */
    private void wall(TickBudget budget) {
        closer.tick(hollow, this, schedule.radius(), new net.minecraft.world.phys.Vec3(centreX, centreY, centreZ), 1.8,
                prepareTicks, budget.deadline(), Integer.MAX_VALUE);
        if (closer.idle() || prepareTicks - wallFrom >= WALL_MAX_TICKS) {
            stage = Stage.READY;
        }
    }

    /** Waits for the light of the changes, then sets up the running parts with the config of now. */
    private void settle() {
        for (CompletableFuture<?> future : light) {
            if (!future.isDone()) {
                return;
            }
        }
        light.clear();
        TremorConfig.HollowLevel config = TremorConfig.COMMON.hollow.level;
        double edge = boxRadius - 1;
        double start = Math.max(config.minRadius.get(), edge - WALL_BLOCKS); // the wall is there from the first moment
        schedule = new ClosingSchedule(new ClosingSchedule.Params(nightmare ? 0 : config.graceSeconds.get() * 20, start,
                config.minRadius.get(), Difficulty.current().closeSpeed(config.closeSpeed.get())
                        * (nightmare ? tremor.hollow.Nightmare.CLOSE_FACTOR : 1) * tremor.hollow.Marks.closeFactor(marks),
                config.noiseFactor.get(), config.noiseSeconds.get(),
                ticks(config.lurePauseSeconds.get()), ticks(config.lureCooldownSeconds.get()),
                config.lureMinDistance.get(), config.beatSlowTicks.get(), config.beatFastTicks.get()));
        closer = new Closer(new ClosingOrder(box.minX(), box.minZ(), box.maxX(), box.maxZ(), centreX, centreZ, edge,
                FRONT_WOBBLE, seed), box.minY(), box.maxY(), centreX, centreY, centreZ, seed);
        int sinkTicks = ticks(nightmare ? tremor.hollow.Nightmare.SINK_SECONDS : config.sinkSeconds.get());
        mire = new Mire(new SinkTracker.Params(ticks(nightmare ? tremor.hollow.Nightmare.STILL_SECONDS
                : config.standStillSeconds.get()), STILL_DISTANCE,
                SINK_DEPTH / sinkTicks, SINK_DEPTH), ticks(config.recoverSeconds.get()));
        sleepers.place(hollow, plan.paths(), this.start, nodes, sleepersWanted, seed + 3);
        ServerPlayer taken = hollow.getServer().getPlayerList().getPlayer(event.player());
        events.lay(hollow, plan.paths(), this.start, List.copyOf(nodes), way,
                TremorConfig.COMMON.marks.enabled.get() ? marks : 0, nightmare,
                taken == null || !taken.getInventory().isEmpty(), seed + 5, this::addNode, this::reviveNode);
        wallFrom = prepareTicks;
        stage = Stage.WALL;
        Tremor.LOGGER.info("Hollow level: {} ready in {} ms of server time over {} ticks (reading {} ms, widening {} "
                        + "ms, planning {} ms in {} parts, writing {} ms); {}; {}", event,
                String.format(Locale.ROOT, "%.1f", prepareMillis), prepareTicks, millis(Stage.READ),
                millis(Stage.WIDEN), millis(Stage.PLAN), planSteps, millis(Stage.WRITE), network(), changes());
    }

    /** Server time the stage of the preparation took, for the log. */
    private String millis(Stage part) {
        return String.format(Locale.ROOT, "%.1f", stageNanos[part.ordinal()] / 1e6);
    }

    /** The node and the network, for the log and the status. */
    private String network() {
        BlockPos mouth = BlockPos.of(plan.mouth());
        String throat = plan.throat() ? String.format(Locale.ROOT, "a throat down from the surface at %s (%.1f blocks "
                + "from the player)", text(mouth), Math.hypot(mouth.getX() - start.getX(), mouth.getZ() - start.getZ()))
                : "no throat";
        String length = plan.length() < 0 ? "NOT reached on foot"
                : plan.length() < minLength ? String.format(Locale.ROOT, "%d steps away along the way, SHORT (fewer "
                + "than nodeMinDistance %d)", plan.length(), minLength)
                : plan.length() > maxLength ? String.format(Locale.ROOT, "%d steps away along the way, LONG (more "
                + "than nodeMaxDistance %d)", plan.length(), maxLength)
                : plan.length() + " steps away along the way";
        return String.format(Locale.ROOT, "%s, %s, %.1f blocks in a straight line "
                        + "(%.1f from the nearest place of the start)%s%s; %s; %d dead ends (%d out of the start, %d "
                        + "decoy throats); way of %d blocks (%d tries)", hearts(), length, plan.straight(),
                plan.clearance(),
                plan.covered() ? ", under the ground" : ", NOT under the ground (nowhere deep enough)",
                plan.stuck() == 0 ? "" : ", STUCK: " + plan.stuck() + " places walked to without a way on to it",
                throat, plan.branches(), plan.fromStart(), plan.decoys(), way.size(), plan.tries())
                + "; " + caches.describe(cachesWanted, plan.caches().size()) + "; " + sleepers.describe(sleepersWanted)
                + (darkness ? String.format(Locale.ROOT, "; the dark answers noise (now %.2f)", hush.level()) : "")
                + (nightmare ? "; no escape tunnel (a nightmare)" : tunnel.carve().isEmpty() ? "; NO escape tunnel"
                : "; an escape tunnel from " + text(BlockPos.of(tunnel.carve().iterator().next())) + ", "
                + tunnel.carve().size() / 2 + " blocks long, " + tunnel.carve().stream()
                .filter(cell -> !Materials.open(hollow.getBlockState(BlockPos.of(cell)))).count() + " of its "
                + tunnel.carve().size() + " cells closed, light at its end "
                + tunnel.glow(centreX, centreZ, start.getY(), boxRadius - 1).values().stream().findFirst()
                .map(String::valueOf).orElse("none"));
    }

    /** The hearts, for the log and the status: where, how far along their ways, which are broken, any not placed. */
    private String hearts() {
        if (nodes.isEmpty()) {
            return "node none";
        }
        StringBuilder text = new StringBuilder(nodes.size() == 1 ? "node " : nodes.size() + " hearts: ");
        for (int i = 0; i < nodes.size(); i++) {
            text.append(i == 0 ? "" : ", ").append(text(nodes.get(i)));
            if (nodes.size() > 1 && i < plan.lengths().size()) {
                text.append(" (").append(plan.lengths().get(i)).append(" steps)");
            }
            text.append(broken[i] ? " (destroyed)" : "");
        }
        if (plan.wanted() > nodes.size()) {
            text.append(String.format(Locale.ROOT, "; %d of %d hearts wanted, NO ROOM for the rest", nodes.size(),
                    plan.wanted()));
        }
        return text.toString();
    }

    /**
     * Takes away what was left hanging over a dug cell with nothing to stand on: a snow layer, a carpet, a plant, a
     * pressure plate, a torch on the ground... ({@code canSurvive}, which the copy, written without updates, never
     * checks). Left there, such a thin cover hides the way under it (the snow of the surface over a passage that runs
     * just below it looks like the ground, and one falls through it); without it the passage shows as an opening.
     */
    private void uncover(BlockPos.MutableBlockPos pos) {
        BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();
        for (long cell : carving) {
            pos.set(cell);
            above.setWithOffset(pos, 0, 1, 0);
            net.minecraft.world.level.block.state.BlockState state = hollow.getBlockState(above);
            if (!state.isAir() && !state.canSurvive(hollow, above)) {
                hollow.setBlock(above, Materials.AIR, Materials.FLAGS);
                changedChunks.add(ChunkPos.asLong(above));
                uncovered++;
            }
        }
    }

    /** What the preparation changed, for the log and the status. */
    private String changes() {
        return String.format(Locale.ROOT, "%s (%d open blocks around the player)%s; %d blocks dug, %d filled, %d left "
                        + "hanging over the dug ones taken away; %s", widened ? "widened" : "not widened", openAround,
                caveSize, dug, filled, uncovered, scree == null ? "no scree yet" : String.format(Locale.ROOT,
                        "scree of %d blocks in %d heaps, %d drops floored over, %d places left to be stuck in (%.1f ms)",
                        scree.fill().size(), scree.heaps(), scree.caps(), scree.left(), screeMillis));
    }

    /** The size of the widened cave ({@code cells}: what it digs), for {@link #changes}. */
    private static String size(Set<Long> cells) {
        if (cells.isEmpty()) {
            return "";
        }
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (long cell : cells) {
            minX = Math.min(minX, CellKey.x(cell));
            maxX = Math.max(maxX, CellKey.x(cell));
            minY = Math.min(minY, CellKey.y(cell));
            maxY = Math.max(maxY, CellKey.y(cell));
            minZ = Math.min(minZ, CellKey.z(cell));
            maxZ = Math.max(maxZ, CellKey.z(cell));
        }
        return String.format(Locale.ROOT, " into a cave of %d blocks, %d x %d across and %d high", cells.size(),
                maxX - minX + 1, maxZ - minZ + 1, maxY - minY + 1);
    }

    // ---- while the player is inside ----

    /** Whether the level failed ({@link #fail}). */
    boolean failed() {
        return failure != null;
    }

    /** Whether the level plays: ready, the player inside, no outcome yet. */
    boolean running() {
        return stage == Stage.READY && failure == null && !outcomeCalled && event.outcome() == null
                && event.phase() == HollowEvent.Phase.INSIDE;
    }

    /** One tick with the player inside the copy, alive. */
    void tick(ServerPlayer player) {
        if ((outcomeCalled || event.outcome() != null) && event.phase() == HollowEvent.Phase.INSIDE
                && ticksAfterOutcome >= 0 && ++ticksAfterOutcome
                >= (tremor.awakening.Craters.digging() ? STUCK_DIGGING_TICKS : STUCK_TICKS)) {
            // What should have taken the player out (a defeat's crater...) failed: never leave them in the dark.
            Tremor.LOGGER.warn("Hollow level: {} still inside {} s after the outcome, brought back", event,
                    ticksAfterOutcome / 20);
            ticksAfterOutcome = -1; // once
            HollowLevels.bringBack(event, player);
            return;
        }
        if (!running() || !hollow.tickRateManager().runsNormally()) {
            return;
        }
        long begin = System.nanoTime();
        TremorConfig.HollowLevel config = TremorConfig.COMMON.hollow.level;
        ticks++;
        clock.tick();
        schedule.pace(clock.pace(ticks, baseSeconds()));
        schedule.tick();
        Vec3 at = player.position();
        String out = out(at);
        if (out != null && nightmare) {
            decided(player, out + ", but a nightmare has no way out");
            Outcomes.defeat(player);
            return;
        }
        if (out != null) {
            decided(player, out);
            Outcomes.edgeEscape(player, new tremor.core.math.Vec3(at.x, at.y, at.z));
            return;
        }
        if (ticks % NODE_CHECK_TICKS == 0) {
            keepNode(player);
        }
        if (mire.tick(hollow, player, this, ticks) >= 1) {
            decided(player, "was pulled in");
            Outcomes.defeat(player);
            return;
        }
        if (breath() <= 0) {
            decided(player, "ran out of time");
            Outcomes.defeat(player);
            return;
        }
        // The closing never cuts the player's last way out to the way: looked for as the player moves (and now and
        // then as the copy changes), before anything closes this tick; one not found keeps the last one.
        long feet = player.blockPosition().asLong();
        if (feet != lifelineFrom || ticks % LIFELINE_TICKS == 0) {
            lifelineFrom = feet;
            Set<Long> found = Lifeline.find(cells, way::contains, feet, box.minY());
            if (found != null) {
                lifeline = new LongOpenHashSet(found);
            }
        }
        int shiftTicks = Math.max(1, ticks(config.wallShiftSeconds.get()));
        if (config.wallShifts.get() > 0 && ticks % shiftTicks == 0) {
            walls.shift(hollow, this, at.add(0, player.getBbHeight() / 2, 0), schedule.radius(),
                    config.wallShifts.get());
        }
        closer.tick(hollow, this, schedule.radius(), at, player.getBbHeight(), ticks,
                begin + (long) (config.budgetMillis.get() * 1e6), config.fillsPerTick.get());
        sleepers.watch(player, hollow.getGameTime());
        events.tick(hollow, player, hollow.getGameTime());
        if (darkness) {
            hush.tick(loud);
            float dark = (float) hush.level();
            if (Math.abs(dark - sentDark) >= 0.04 || dark == 0 && sentDark != 0 || dark == 1 && sentDark != 1) {
                PacketDistributor.sendToPlayer(player, new tremor.network.TremorHollowDarkPayload(dark));
                sentDark = dark;
            }
        }
        loud = false;
        sync(player, false);
        long spent = System.nanoTime() - begin;
        workNanos += spent;
        worstNanos = Math.max(worstNanos, spent);
    }

    // ---- the marks: the creature knows the player ----

    /** The player's marks, this one counted ({@link tremor.hollow.Marks}). */
    private final int marks;
    /** The events of the pool laid along the ways ({@link tremor.hollow.events.HollowEvents}). */
    private final tremor.hollow.events.HollowEvents events = new tremor.hollow.events.HollowEvents();
    /** Side pockets with a cache asked of the planning ({@link Complications}), and the caches laid. */
    private final int cachesWanted;
    private final LevelCaches caches = new LevelCaches();
    /** Sleepers in the walls asked for ({@link Complications}), and the ones set. */
    private final int sleepersWanted;
    private final LevelSleepers sleepers = new LevelSleepers();
    /** Whether the dark answers noise here ({@link Complications}), how far it has closed, what the client was sent. */
    private final boolean darkness;
    private final Hush hush = new Hush();
    private float sentDark;
    /** A loud act ({@link #LOUD} or louder) of the player came this tick: it wakes sleepers, darkens the dark. */
    private boolean loud;
    /** A vibration of the player this loud (its base loudness, before the ground it went into) is a loud act: a jump
     * landing (8), a block broken (9) or placed (6), a sprinting step (8); a walking step (3) is not. */
    static final double LOUD = 6;

    /** The player made a vibration that reached the ground with {@code loudness} (SPEC 9: the noise speeds the closing). */
    void noise(double loudness, double base, tremor.core.math.Vec3 source) {
        if (running()) {
            schedule.noise(loudness);
            loud |= base >= LOUD;
            if (loudness > 0) { // a sneaking step makes none
                sleepers.heard(hollow, new Vec3(source.x(), source.y(), source.z()), base >= LOUD);
            }
            events.noise(hollow, new Vec3(source.x(), source.y(), source.z()), loudness, hollow.getGameTime());
        }
    }

    /** Something without a player behind it landed at {@code at} (SPEC 9, "Приманки"): a lure, if far enough. */
    void lure(tremor.core.math.Vec3 at) {
        ServerPlayer player = running() ? hollow.getServer().getPlayerList().getPlayer(event.player()) : null;
        if (player != null && schedule.lure(Math.sqrt(player.distanceToSqr(at.x(), at.y(), at.z())))) {
            Tremor.LOGGER.debug("Hollow level: a lure at {} stops the closing of {}", at, event);
        }
    }

    /**
     * The node at {@code pos} was broken by {@code player}; true if it was this level's node. Broken by the event's
     * player, it is the victory; by anybody else, it comes back.
     */
    boolean nodeBroken(ServerPlayer player, BlockPos pos) {
        int i = nodes.indexOf(pos);
        if (i < 0 || broken[i]) {
            return false;
        }
        if (player.getUUID().equals(event.player()) && stage == Stage.READY && failure == null && !outcomeCalled
                && event.outcome() == null) {
            broken[i] = true;
            tremor.hollow.HollowManager.heartBroken(player, event);
            int left = living().size();
            if (left == 0) {
                // The last one: the victory, as with one heart.
                decided(player, nodes.size() == 1 ? "destroyed the node" : "destroyed the last of "
                        + nodes.size() + " hearts");
                Outcomes.victory(player);
            } else {
                // A twin's first gives no time: else breaking it and letting it grow back would give time without end.
                double bonus = events.heartBroken(hollow, pos, hollow.getGameTime()) ? 0
                        : nightmare ? tremor.hollow.Nightmare.HEART_SECONDS
                        : HeartClock.heartSeconds(TremorConfig.COMMON.hollow.heartBonusSeconds.get(), steps(i), nextSteps());
                clock.grant(bonus);
                Outcomes.heart(player);
                Tremor.LOGGER.info(String.format(Locale.ROOT, "Hollow level: %s destroyed heart %d of %d at %s after "
                                + "%.1f s: %.0f s more, %d left", event.playerName(), nodes.size() - left,
                        nodes.size(), text(pos), ticks / 20.0, bonus, left));
                sync(player, true);
            }
        }
        return true;
    }

    /** The steps of node {@code i}'s way (0 for one not of the plan: a twin). */
    private int steps(int i) {
        return i < plan.lengths().size() ? plan.lengths().get(i) : 0;
    }

    /** The steps of the shortest way to a node not broken yet (0: none of the plan left). */
    private int nextSteps() {
        int least = Integer.MAX_VALUE;
        for (int i = 0; i < nodes.size(); i++) {
            if (!broken[i] && steps(i) > 0) {
                least = Math.min(least, steps(i));
            }
        }
        return least == Integer.MAX_VALUE ? 0 : least;
    }

    /** The events of the pool laid in this level. */
    tremor.hollow.events.HollowEvents events() {
        return events;
    }

    /** A twin heart of the events: a heart more of this level, standing at {@code pos}. */
    private void addNode(BlockPos pos) {
        nodes.add(pos);
        broken = java.util.Arrays.copyOf(broken, nodes.size());
    }

    /** A broken heart at {@code pos} grew back (a twin, too late): standing again. */
    private void reviveNode(BlockPos pos) {
        int i = nodes.indexOf(pos);
        if (i >= 0 && broken[i]) {
            broken[i] = false;
            ServerPlayer player = hollow.getServer().getPlayerList().getPlayer(event.player());
            if (player != null) {
                sync(player, true);
            }
        }
    }

    /** A cache at {@code pos} broke open; true if it was one of this level's (what it held leaves the belly then). */
    boolean cacheSpilled(BlockPos pos) {
        return caches.spilled(hollow, pos); // at any time: a late break must not drop what the belly still holds
    }

    /** Debug: puts {@code player} {@code blocks} steps along the way before sleeper {@code n}, facing it. */
    String toSleeper(ServerPlayer player, int n, int blocks) {
        BlockPos[] at = sleepers.approach(hollow, n, blocks);
        if (at == null) {
            return "No sleeper " + n + " in this hollow (" + sleepers.describe(sleepersWanted) + ")";
        }
        BlockPos stand = at[0];
        Vec3 middle = sleepers.middle(n);
        // Looking along the way at the cell beside it: the bulge in the side wall ahead, the way on past it.
        double dx = at[1].getX() - stand.getX();
        double dz = at[1].getZ() - stand.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(Math.atan2(stand.getY() + 1.62 - middle.y, Math.hypot(dx, dz)));
        player.teleportTo(hollow, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, yaw, pitch);
        return String.format(Locale.ROOT, "At %s, %.1f blocks before sleeper %d at %s, looking at it", text(stand),
                Math.sqrt(player.getEyePosition().distanceToSqr(middle)), n, text(at[1]));
    }

    /** Debug: stands {@code player} by sleeper {@code n} ({@link LevelSleepers#stand}). */
    String atSleeper(ServerPlayer player, int n, double along, double out, String mode) {
        String done = sleepers.stand(hollow, player, n, along, out, mode);
        return done != null ? done : "No sleeper " + n + " in this hollow (" + sleepers.describe(sleepersWanted) + ")";
    }

    /** The event ended: the player's client drops the state. */
    void ended() {
        caches.clear(hollow);
        sleepers.remove();
        events.end(hollow);
        ServerPlayer gone = hollow.getServer().getPlayerList().getPlayer(event.player());
        if (darkness && gone != null && sentDark != 0) {
            PacketDistributor.sendToPlayer(gone, new tremor.network.TremorHollowDarkPayload(0));
        }
        ServerPlayer player = hollow.getServer().getPlayerList().getPlayer(event.player());
        if (player != null && sentTick > Long.MIN_VALUE / 2) {
            PacketDistributor.sendToPlayer(player, TremorHollowStatePayload.inactive(id,
                    player.level().getGameTime()));
        }
    }

    /** The cells of the escape tunnel at the player's feet, from its entrance to the edge; empty if there is none. */
    java.util.List<BlockPos> tunnel() {
        return tunnel.carve().stream().filter(cell -> CellKey.y(cell) == start.getY()).map(BlockPos::of).toList();
    }

    /** The hearts not broken yet, in the order planned. */
    List<BlockPos> living() {
        List<BlockPos> living = new ArrayList<>(nodes.size());
        for (int i = 0; i < nodes.size(); i++) {
            if (!broken[i]) {
                living.add(nodes.get(i));
            }
        }
        return living;
    }

    /** The living heart nearest {@code from} in a straight line, or null while there is none. */
    BlockPos node(Vec3 from) {
        BlockPos nearest = null;
        for (BlockPos at : living()) {
            if (nearest == null || at.distToCenterSqr(from) < nearest.distToCenterSqr(from)) {
                nearest = at;
            }
        }
        return nearest;
    }

    /** Whether the cell is on the way to the node or the player's way out to it: not filled, not moved into. */
    boolean keepsOpen(long cell) {
        return way.contains(cell) || lifeline.contains(cell);
    }

    /** Whether the cell is on the player's way out ({@link Lifeline}), which moves on with the player. */
    boolean onLifeline(long cell) {
        return lifeline.contains(cell);
    }

    boolean isNode(BlockPos pos) {
        return nodes.contains(pos);
    }

    /**
     * Whether a moving wall may take or leave {@code pos}: inside the copy, inside the part still open (the closing
     * {@code radius}), off the way, the player's way out and the node, {@code near}..{@code far} blocks from
     * {@code player}.
     */
    boolean mayShift(BlockPos pos, Vec3 player, double radius, double near, double far) {
        double distance = Math.sqrt(player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
        return pos.getX() > box.minX() && pos.getX() < box.maxX() && pos.getZ() > box.minZ()
                && pos.getZ() < box.maxZ() && pos.getY() > box.minY() && pos.getY() < box.maxY()
                && Math.hypot(pos.getX() + 0.5 - centreX, pos.getZ() + 0.5 - centreZ) < radius - 1
                && !keepsOpen(pos.asLong()) && !isNode(pos) && !events.holds(pos) && distance >= near && distance <= far;
    }

    /** For {@code /tremor hollow status}. */
    String describe() {
        if (failure != null) {
            return "level: failed (" + failure + "), the player is brought back";
        }
        if (stage != Stage.READY) {
            return "level: preparing (" + stage.name().toLowerCase(Locale.ROOT) + ")";
        }
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "level #%d: %s\n  %s", id, network(),
                changes()));
        String closing = schedule.graceLeft() > 0
                ? String.format(Locale.ROOT, "grace %.1f s", schedule.graceLeft() / 20.0)
                : schedule.pauseLeft() > 0 ? String.format(Locale.ROOT, "lured, %.1f s", schedule.pauseLeft() / 20.0)
                : schedule.closed() >= 1 ? "closed" : "closing";
        text.append(String.format(Locale.ROOT, "\n  closing radius %.1f of %.1f (min %.1f, %.0f%%): %s, %.2f "
                        + "blocks/s, noise %.1f, %d lures; %d blocks filled, %d columns pending; %d wall blocks "
                        + "moved; the way out kept open: %d cells",
                schedule.radius(), boxRadius - 1, Math.min(TremorConfig.COMMON.hollow.level.minRadius.get(),
                        boxRadius - 1), 100 * schedule.closed(), closing, schedule.speed(), schedule.noiseLevel(),
                schedule.lures(), closer.filled(), closer.pending(), walls.shifted(), lifeline.size()));
        text.append(String.format(Locale.ROOT, "\n  sink %.2f (still for %.1f s, softened %.2f blocks), %d soft "
                        + "blocks; a beat every %d ticks; %s; work %.3f ms per tick on average, worst %.2f ms; "
                        + "prepared in %.1f ms over %d ticks (planning %s ms)", mire.sink(),
                mire.tracker().stillTicks() / 20.0, mire.tracker().depth(), mire.size(), schedule.beatTicks(),
                outcomeCalled || event.outcome() != null ? "stopped (outcome)" : running() ? "running" : "waiting",
                ticks == 0 ? 0 : workNanos / 1e6 / ticks, worstNanos / 1e6, prepareMillis, prepareTicks,
                millis(Stage.PLAN)));
        text.append(String.format(Locale.ROOT, "\n  the clock: %.1f s given, %.1f s of them laid in by the events, "
                + "%.1f s left", baseSeconds(), events.seconds(), breath() * baseSeconds()));
        text.append("\n  ").append(events.describe());
        if (nodes.size() > 1) {
            text.append(String.format(Locale.ROOT, "\n  hearts: %d of %d broken, %d beating in turn (a beat every "
                            + "%.1f ticks), %.1f s added, the time left %.0f%% (%.1f s), the closing at %.0f%% of its "
                            + "pace", nodes.size() - living().size(), nodes.size(), living().size(),
                    schedule.beatTicks() / (double) Math.max(1, living().size()), clock.addedSeconds(),
                    100 * breath(), breath() * baseSeconds(), 100 * clock.pace()));
        }
        return text.toString();
    }

    /**
     * Debug ({@code /tremor hollow walk}): walks the copy as it is now (the box the planning read, read afresh, the
     * moving walls and the closing included) from where {@code player} stands to the node, the way the planning walks
     * ({@link WayPlanner#landing}), up to {@value #WALK_LENGTHS} times {@code nodeMaxDistance} steps; then moves the
     * player {@code steps} steps along that walk (0: not at all, at most to the cell before the node), facing the step
     * after. What it found, for the command.
     */
    String walk(ServerPlayer player, int steps, boolean toCache) {
        return walk(player, steps, toCache ? caches.positions() : living(), toCache, false);
    }

    /**
     * Debug ({@code /tremor hollow walk deadend}): as {@link #walk}, to the end of the nearest dead end on foot, the
     * player put {@code back} steps before it, facing it.
     */
    String walkToDeadEnd(ServerPlayer player, int back) {
        return walk(player, back, plan == null ? List.of() : plan.branchEnds().stream().map(BlockPos::of).toList(),
                true, true);
    }

    /**
     * Debug ({@code /tremor hollow walk between}): the walk on foot from the first living heart to the second, and the
     * player put {@code back} steps short of its middle (where their ways are about equal) on the first one's side,
     * facing along it toward the second.
     */
    String walkBetween(ServerPlayer player, int back) {
        List<BlockPos> living = living();
        if (living.size() < 2 || stage != Stage.READY || failure != null || snapshotMin == null) {
            return "Not two hearts to walk between";
        }
        VoxelGrid now = gridNow(living);
        List<BlockPos> toFirst = path(now, player.blockPosition(), living.get(0));
        if (toFirst == null || toFirst.size() < 2) {
            return "No way on foot to the heart at " + text(living.get(0));
        }
        List<BlockPos> between = path(now, toFirst.get(toFirst.size() - 2), living.get(1));
        if (between == null || between.size() < 3) {
            return "No way on foot between the hearts at " + text(living.get(0)) + " and " + text(living.get(1));
        }
        int to = Math.max(0, Math.min(between.size() - 2, between.size() / 2 - back));
        BlockPos stand = between.get(to), next = between.get(to + 1);
        float yaw = (float) Math.toDegrees(Math.atan2(-(next.getX() - stand.getX()), next.getZ() - stand.getZ()));
        player.teleportTo(hollow, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, yaw, 10);
        return String.format(Locale.ROOT, "Between the hearts at %s and %s, %d steps on foot apart: at %s, %d steps "
                + "short of the middle", text(living.get(0)), text(living.get(1)), between.size() - 1, text(stand), back);
    }

    /** The copy as it is now, the box the planning read, read afresh, with {@code carve} open (the hearts walked to). */
    private VoxelGrid gridNow(List<BlockPos> carve) {
        GridReader read = new GridReader(hollow, snapshotMin.getX(), snapshotMin.getY(), snapshotMin.getZ(),
                snapshotMax.getX(), snapshotMax.getY(), snapshotMax.getZ());
        while (!read.step()) {
            // A debug command: all at once.
        }
        VoxelGrid now = read.grid();
        carve.forEach(at -> now.carve(at.asLong()));
        return now;
    }

    /** The walk on foot over {@code now} from {@code from} to {@code to}, both ends in it; null if it is not reached. */
    private List<BlockPos> path(VoxelGrid now, BlockPos from, BlockPos to) {
        WayPlanner.Walk walk = WayPlanner.distances(now, from.getX(), from.getY(), from.getZ(),
                WALK_LENGTHS * maxLength);
        if (walk.distance(to.getX(), to.getY(), to.getZ()) < 0) {
            return null;
        }
        List<BlockPos> path = new ArrayList<>();
        for (int at = now.index(to.getX(), to.getY(), to.getZ()); at >= 0; at = walk.parent()[at]) {
            path.add(0, BlockPos.of(key(now, at)));
        }
        return path;
    }

    /**
     * {@link #walk}, to the nearest of {@code living} ({@code anyTarget}: any of them, else the nearest heart by the
     * line when none is reached); {@code fromEnd}: {@code steps} counted back from the end.
     */
    private String walk(ServerPlayer player, int steps, List<BlockPos> living, boolean anyTarget, boolean fromEnd) {
        if (living.isEmpty() || stage != Stage.READY || failure != null || snapshotMin == null) {
            return "No node to walk to";
        }
        BlockPos feet = player.blockPosition();
        if (living.contains(feet)) {
            return "You are at the node";
        }
        if (feet.getX() < snapshotMin.getX() || feet.getY() < snapshotMin.getY() || feet.getZ() < snapshotMin.getZ()
                || feet.getX() > snapshotMax.getX() || feet.getY() > snapshotMax.getY()
                || feet.getZ() > snapshotMax.getZ()) {
            return "You stand outside the part of the copy the level was planned in";
        }
        VoxelGrid now = gridNow(living);
        WayPlanner.Walk walk = WayPlanner.distances(now, feet.getX(), feet.getY(), feet.getZ(),
                WALK_LENGTHS * maxLength);
        // To the nearest living heart on foot, or, if none is reached, to the nearest in a straight line.
        BlockPos node = anyTarget ? living.get(0) : node(player.position());
        int length = -1;
        for (BlockPos at : living) {
            int reached = walk.distance(at.getX(), at.getY(), at.getZ());
            if (reached >= 0 && (length < 0 || reached < length)) {
                node = at;
                length = reached;
            }
        }
        if (length < 0) {
            BlockPos closest = feet;
            for (int i = 0; i < walk.reached(); i++) {
                BlockPos at = BlockPos.of(key(now, walk.order()[i]));
                if (at.distSqr(node) < closest.distSqr(node)) {
                    closest = at;
                }
            }
            return String.format(Locale.ROOT, "No way on foot from %s to the node at %s within %d steps: %d cells "
                            + "reached, the closest %s, %.1f blocks from it", text(feet), text(node),
                    WALK_LENGTHS * maxLength, walk.reached(), text(closest), Math.sqrt(closest.distSqr(node)));
        }
        List<BlockPos> path = new ArrayList<>();
        for (int at = now.index(node.getX(), node.getY(), node.getZ()); at >= 0; at = walk.parent()[at]) {
            path.add(0, BlockPos.of(key(now, at)));
        }
        if (steps < 0) {
            return toFork(player, path, -steps);
        }
        List<Integer> forks = forks(path);
        String found = String.format(Locale.ROOT, "The node at %s is %d steps on foot from %s (%.1f blocks in a "
                + "straight line)%s; forks on the way at steps %s", text(node), length, text(feet),
                Math.sqrt(feet.distSqr(node)), living.size() > 1 ? ", the nearest of " + living.size() + " hearts left"
                        : "", forks);
        if (steps == NEXT_FORK) {
            // Past the fork the player stands at (its cells reach a few steps on).
            steps = forks.stream().filter(f -> f > FORK_MERGE).findFirst().orElse(length - 1);
        } else if (fromEnd) {
            steps = Math.max(1, length - steps);
        }
        if (steps <= 0) {
            return found;
        }
        int to = Math.min(steps, length - 1);
        BlockPos stand = path.get(to);
        BlockPos next = path.get(to + 1);
        float yaw = (float) Math.toDegrees(Math.atan2(-(next.getX() - stand.getX()), next.getZ() - stand.getZ()));
        // At the cell before the node, looking at it (so that it can be broken at once); else a little down the way.
        float pitch = next.equals(node) ? (float) Math.toDegrees(Math.atan2(stand.getY() + player.getEyeHeight()
                - next.getY() - 0.5, Math.hypot(next.getX() - stand.getX(), next.getZ() - stand.getZ()))) : 10;
        player.teleportTo(hollow, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, yaw, pitch);
        return found + String.format(Locale.ROOT, "; moved %d steps to %s, %d left", to, text(stand), length - to);
    }

    /**
     * Where a walk along {@code path} (from the feet, index 0, to the node) meets a fork: the steps at which a dead end
     * starts beside it or another heart's way leaves it, those within {@value #FORK_MERGE} steps of each other counted
     * once, as is a stretch where they run side by side (autotests: the time a player who stops at each fork to look needs).
     */
    private List<Integer> forks(List<BlockPos> path) {
        java.util.Set<Long> on = new java.util.HashSet<>();
        path.forEach(at -> on.add(at.asLong()));
        List<BlockPos> off = new ArrayList<>();
        plan.branchStarts().forEach(cell -> off.add(BlockPos.of(cell)));
        for (List<Long> way : plan.paths()) {
            way.stream().filter(cell -> !on.contains(cell)).forEach(cell -> off.add(BlockPos.of(cell)));
        }
        List<Integer> forks = new ArrayList<>();
        int last = Integer.MIN_VALUE / 2;
        for (int i = 1; i < path.size() - 1; i++) {
            BlockPos at = path.get(i);
            boolean fork = off.stream().anyMatch(o -> !on.contains(o.asLong()) && Math.abs(o.getX() - at.getX()) <= 1
                    && Math.abs(o.getY() - at.getY()) <= 1 && Math.abs(o.getZ() - at.getZ()) <= 1);
            if (fork) {
                // A stretch beside another way (they run side by side a while) is one fork.
                if (i - last > FORK_MERGE) {
                    forks.add(i);
                }
                last = i;
            }
        }
        return forks;
    }

    /**
     * The mock of the signs: puts the player {@code back} steps before the first fork of the walk to the node where a
     * dead end leaves it, facing the fork (autotests: film the pulse coming out of one branch).
     */
    private String toFork(ServerPlayer player, List<BlockPos> path, int back) {
        for (int i = back + 1; i < path.size() - 2; i++) {
            BlockPos at = path.get(i);
            for (long branch : plan.branchStarts()) {
                BlockPos off = BlockPos.of(branch);
                if (Math.abs(off.getX() - at.getX()) > 1 || Math.abs(off.getY() - at.getY()) > 1
                        || Math.abs(off.getZ() - at.getZ()) > 1 || off.getY() >= start.getY() - 1) {
                    continue; // not here, or a decoy throat on the surface
                }
                BlockPos stand = path.get(i - back);
                BlockPos next = at; // facing the fork itself, not the next step (the ways wind)
                float yaw = (float) Math.toDegrees(Math.atan2(-(next.getX() - stand.getX()),
                        next.getZ() - stand.getZ()));
                player.teleportTo(hollow, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, yaw, 25);
                lastFork = new float[]{stand.getX() + 0.5f, stand.getY(), stand.getZ() + 0.5f, yaw};
                return String.format(Locale.ROOT, "A fork at %s: the way goes on to %s, a dead end starts at %s; %d"
                        + " steps before it at %s", text(at), text(path.get(i + 1)), text(off), back, text(stand));
            }
        }
        // None with a dead end: the first fork under the ground where another heart's way leaves this one.
        for (int i : forks(path)) {
            BlockPos at = path.get(i);
            if (i - back < 0 || at.getY() >= start.getY() - 1) {
                continue;
            }
            BlockPos stand = path.get(i - back);
            float yaw = (float) Math.toDegrees(Math.atan2(-(at.getX() - stand.getX()), at.getZ() - stand.getZ()));
            player.teleportTo(hollow, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, yaw, 25);
            lastFork = new float[]{stand.getX() + 0.5f, stand.getY(), stand.getZ() + 0.5f, yaw};
            return String.format(Locale.ROOT, "A fork at %s where another way leaves; %d steps before it at %s",
                    text(at), back, text(stand));
        }
        return "No fork with a dead end on the walk to the node";
    }

    // ---- internals ----

    /** The cell of {@code grid} at the index {@code index}, as a {@link CellKey}. */
    private static long key(VoxelGrid grid, int index) {
        int sizeX = grid.maxX() - grid.minX() + 1;
        int sizeZ = grid.maxZ() - grid.minZ() + 1;
        return CellKey.of(grid.minX() + index % sizeX, grid.minY() + index / sizeX / sizeZ,
                grid.minZ() + index / sizeX % sizeZ);
    }

    /**
     * How the player at {@code at} (feet) is out of the copy, or null if not: within a block of its round edge, with
     * the feet over its top layer (flying, on a pillar), or under the shell below it (dug through). The copy's bottom
     * is closed ({@code TerrainCopier}), so nobody falls out of it.
     */
    private String out(Vec3 at) {
        if (Math.hypot(at.x - centreX, at.z - centreZ) >= boxRadius - 1) {
            return "got to the edge";
        }
        if (at.y >= box.maxY() + 1) {
            return "got out over the top";
        }
        return at.y < box.minY() - 1 ? "got out under the bottom" : null;
    }

    /** An outcome is about to be called: the level stops, and the player gets its last state. */
    private void decided(ServerPlayer player, String what) {
        outcomeCalled = true;
        sync(player, true);
        Tremor.LOGGER.info("Hollow level: {} {} after {} s", event.playerName(), what,
                String.format(Locale.ROOT, "%.1f", ticks / 20.0));
    }

    /** Puts the node back if it is gone (not broken by the player: something else took it). */
    private void keepNode(ServerPlayer player) {
        for (BlockPos node : living()) {
            if (!hollow.getBlockState(node).is(TremorBlocks.HEART_NODE)
                    && !player.getBoundingBox().intersects(new AABB(node))) {
                hollow.setBlock(node, TremorBlocks.HEART_NODE.get().defaultBlockState(), Materials.FLAGS);
            }
        }
    }

    /**
     * The time the player has left (SPEC 9: the earth closes in), 1 on arrival, down to 0 over
     * {@code hollow.level.breathSeconds} of play inside, whatever the player eats or drinks; at 0 the ground takes the
     * player (the defeat). Always 1 with the limit off (0).
     */
    double breath() {
        return clock.breath(ticks, baseSeconds());
    }

    /** The time given on arrival (seconds; 0 or less: no limit), before any heart added to it. */
    private double baseSeconds() {
        // The marks no longer cut the time now that the events' pool grows with them (the lead, 2026-11-27, after the
        // owner's «либо убрать либо уменьшить»); each event's own seconds are laid into it.
        double base = nightmare ? tremor.hollow.Nightmare.SECONDS
                : Difficulty.current().hollowSeconds(TremorConfig.COMMON.hollow.level.breathSeconds.get());
        return base <= 0 ? base : base + events.seconds();
    }

    /** Sends the state when it is due ({@code force}: now). */
    private void sync(ServerPlayer player, boolean force) {
        List<BlockPos> shown = living();
        float sink = (float) mire.sink();
        int beat = schedule.beatTicks();
        float breath = (float) breath();
        float exit = (float) exit(player);
        long since = ticks - sentTick;
        if (!force && since < SYNC_TICKS && Objects.equals(shown, sentNode) && beat == sentBeat
                && (since < SINK_SYNC_TICKS || Math.abs(sink - sentSink) < SINK_STEP && !clock.ramping())
                && Math.ceil(breath * 10) == Math.ceil(sentBreath * 10)
                && Math.abs(exit - sentExit) < EXIT_STEP && (exit == 0) == (sentExit == 0)) {
            return;
        }
        PacketDistributor.sendToPlayer(player, new TremorHollowStatePayload(id, true,
                new tremor.core.math.Vec3(centreX, centreY, centreZ), (float) boxRadius, (float) schedule.radius(),
                shown, nodes.size(), beat, sink, breath, exit,
                TremorConfig.COMMON.marks.enabled.get() ? marks : 0, hollow.getGameTime()));
        java.util.List<BlockPos> mouth = tunnel();
        if (!mouth.isEmpty()) {
            PacketDistributor.sendToPlayer(player, new tremor.network.TremorHollowDraughtPayload(id,
                    mouth.subList(0, Math.min(DRAUGHT_CELLS, mouth.size()))));
        }
        sentTick = ticks;
        sentExit = exit;
        sentSink = sink;
        sentBreath = breath;
        sentBeat = beat;
        sentNode = shown;
    }

    /**
     * How near the player is to the light at the end of the escape tunnel, while in the tunnel: 0 (elsewhere, or
     * {@value #EXIT_REACH} blocks off it and more) .. 1 (at it). The client lifts the fog by it, so the way out shows
     * as a light ahead; from outside the tunnel nothing of it shows.
     */
    private double exit(ServerPlayer player) {
        BlockPos feet = player.blockPosition();
        if (exitLight == NO_EXIT || !tunnel.carve().contains(CellKey.of(feet.getX(), feet.getY(), feet.getZ()))) {
            return 0;
        }
        double distance = Math.sqrt(player.distanceToSqr(CellKey.x(exitLight) + 0.5, CellKey.y(exitLight) + 0.5,
                CellKey.z(exitLight) + 0.5));
        return Math.max(0, 1 - distance / EXIT_REACH);
    }

    private static int ticks(double seconds) {
        return (int) Math.round(seconds * 20);
    }

    private static double square(double v) {
        return v * v;
    }

    private static String text(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }
}
