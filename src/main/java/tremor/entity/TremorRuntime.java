package tremor.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.config.Difficulty;
import tremor.config.TremorConfig;
import tremor.spawn.NaturalSpawner;
import tremor.core.VoxelView;
import tremor.core.behavior.Stage;
import tremor.core.graph.SurfaceGraph;
import tremor.core.hearing.Hearing;
import tremor.core.hearing.HearingParams;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;
import tremor.core.motion.Crawler;
import tremor.core.path.Path;
import tremor.core.path.PathSearch;
import tremor.core.surface.Surface;
import tremor.core.path.PathSpline;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.core.voxel.VoxelCache;
import tremor.hearing.Perception;
import tremor.hearing.Vibration;
import tremor.network.TremorShapePayload;
import tremor.network.TremorStatePayload;
import tremor.world.LevelVoxelView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Server logic of the entity in one level (SPEC 3, 5): a terrain cache and the surface graph over it, the incremental
 * path search, the motion along the route, block change invalidation and the state sync to players; the stage
 * behaviour (SPEC 8, 11) is a {@link TremorMind}, whose orders it carries out. Owned by {@link TremorManager}; server
 * thread only.
 * <p>
 * Each tick: terrain changes reported since the last tick are applied to the cache and graph; the mind decays the
 * anger and its brain decides ({@link TremorMind#think}); a running search expands up to {@code pathNodesPerTick}
 * nodes; the crawler moves at the stage's speed and bump height ({@link TremorMind#motion}); the mind checks contact
 * and despawning ({@link TremorMind#afterMove}), and an entity that has left is removed; every
 * {@code syncInterval} ticks (and at the end of the tick of a stage change) nearby players get the state. While the
 * chunk under the entity is not loaded nothing runs but the despawn clock of a naturally spawned entity
 * ({@link TremorMind#pausedTick}); such an entity is removed at once when it is due.
 * <p>
 * A state is a snapshot of one game time: the position after that time's move. A stage change before the move (the
 * mind's tick, a vibration heard while the level ticks its entities) or during the tick is sent with the state at the
 * end of the tick; one between ticks (a command, a player's movement) at once, as the position is the current one
 * then (see {@link #stageChanged}).
 * <p>
 * Terrain changes: a block change matters if it changes what the cache says about the voxel (solid or known) in a
 * section the cache has read; a loaded chunk matters for the sections of its column the cache has read (they may
 * have been read as unknown, and no block event reports the terrain that appears). Either way the whole section is
 * read again, and the graph forgets what depended on every voxel that differs, not only on the reported one.
 * <p>
 * Routes: a partial route (search limit) is followed to its end and planned on from there; a route is replanned when
 * the terrain within {@value #REPLAN_DISTANCE} blocks of its remaining part changes (of its nodes, and of the rock its
 * dives pass through). A new route starts at the far end of the dive the crawler is in, if any (the crawler finishes
 * a dive before it turns), else at the node nearest to it. The whole cache and graph are dropped every
 * {@code cacheMaxAge} ticks as a safety net for changes no event reported, and when the entity's chunk loads again;
 * an active route is then planned again (see {@link #resetTerrain}).
 * <p>
 * Hearing (SPEC 7.3, {@link #hear}): a heard vibration updates {@code lastHeard} and the anger, and the brain hears it;
 * whether it goes there is the brain's decision on the next tick. Targets: a {@code /tremor goto}
 * ({@link TremorEntity.TargetKind#MANUAL}, which suspends the brain's decisions until it ends), a heard sound the
 * brain goes after ({@link #brainGo}, {@link TremorEntity.TargetKind#SOUND}: at most once per retarget cooldown, and
 * not again for a while near a goal whose search just failed from the same start, see {@link SoundPursuit}), or a
 * wander or search leg ({@link TremorEntity.TargetKind#ROAM}). A target without a path is given up (a DEBUG log for
 * the brain's targets, INFO for a goto), the retarget cooldown running on from the give-up, and the body is idle; so
 * is a wander leg whose route does not keep away from the players ({@link TremorMind#wayClear}: while seeking).
 * <p>
 * Stopping (a give-up, a goal the body cannot go to, a freeze of the brain, {@code /tremor stop}) brakes along the
 * current path within the acceleration limit ({@link Crawler#brake}); in a dive the entity first goes on to the dive's
 * far end.
 * <p>
 * An exception stops the runtime (see {@link #error}): a command's entity freezes until it is respawned or despawned,
 * a naturally spawned one is removed at once, as it would otherwise keep other entities from spawning naturally.
 */
public final class TremorRuntime {
    /** How far below an open requested position the ground is looked for (SPEC 14.1 spawn / goto). */
    public static final int SNAP_DEPTH = 24;
    /** Chebyshev radius of the nearest-node fallback when snapping a requested position. */
    public static final int SNAP_RADIUS = 3;
    /** Chebyshev radius around the crawler searched for its current node (search start, normals). */
    public static final int NODE_RADIUS = 2;
    /** Number of recent ticks the cost statistics cover. */
    public static final int COST_WINDOW = 200;

    /**
     * A terrain change this close (Chebyshev) to a node of the remaining route, or to the box spanned by the ends of
     * one of its dives, triggers a replan.
     */
    private static final int REPLAN_DISTANCE = 2;
    /** Length of a server tick in seconds. */
    static final double TICK_SECONDS = 0.05;
    /** Ticks between marking the saved data dirty while the entity moves, so its position survives a restart. */
    private static final int SAVE_INTERVAL = 100;
    /** Above this many changed sections in one tick the graph is cleared instead of invalidated around each. */
    private static final int MASS_CHANGE = 16;
    /** Changed boxes during a search that are remembered one by one; beyond that its route is replanned anyway. */
    private static final int MAX_SEARCH_CHANGES = 256;
    /** How many nodes at the start of a new route may be skipped as already passed (see {@link #skipPassed}). */
    private static final int SKIP_LOOKAHEAD = 6;

    private final ServerLevel level;
    private final TremorSavedData data;
    /** This runtime's entity (one of the level's), or null once it is gone. */
    private TremorEntity entity;
    /** How far ahead along its path (blocks) a leap starts to pour the hill over. */
    private static final double LEAP_LOOKAHEAD = 5;
    /** The last leap is still told this long after it (ticks), while the hill it left sinks away. */
    private static final int LEAP_LINGER_TICKS = 40;
    /**
     * A calm or still tremor sends its state this many ticks apart (the owner, 2026-12-12: 2-3 times a second instead
     * of 10, for the traffic of a crowd; {@link #slowMay}): once it has been so for {@link #SLOW_SETTLE} ticks and has
     * told the players for {@link #SLOW_HANDOVER} more, while their playback eased into the longer wait
     * ({@code SnapshotPlayback}). Waking or moving off, its next state goes at once and the 2 ticks apart again.
     */
    static final int SLOW_INTERVAL = 8, SLOW_SETTLE = 20, SLOW_HANDOVER = 100;
    /**
     * No player within this many blocks, for its state to go slowly (40 for one that was in it to be out of it again):
     * a calm one near a player shows as now when it wakes, and every sound of a tremor that goes with something drawn
     * (a ring, a strike) is heard within it.
     */
    private static final double SLOW_NEAR = 32, SLOW_NEAR_OUT = 40;
    /** The leap told the clients ({@link #leap}), and the game time until which it is told after it. */
    private TremorStatePayload.Leap leap;
    private long leapUntil;
    private final VoxelCache cache;
    /** The level's terrain, shared by every creature ({@link WorldTerrain}); this one's graph is its own. */
    private final WorldTerrain terrain;
    /** The terrain's last tick this runtime followed ({@link #followTerrain}). */
    private long terrainSeen;
    private SurfaceGraph graph;
    /** Uncached view of the world for the current pass (see {@link SectionTrackingView} on why it is replaced). */
    private LevelVoxelView live;
    private final Crawler.NormalSource normals = this::normalAt;

    private PathSearch search;
    /** Player told about the outcome of the running search (a goto), or null. */
    private UUID searchRequester;
    /** Terrain that changed while the search ran: its route is replanned if it passes near one of these. */
    private final List<WorldTerrain.Box> searchChanges = new ArrayList<>();
    private boolean searchChangesOverflow;
    /** The crawler follows a route whose arrival has not been handled yet. */
    private boolean pathActive;
    /** Ends of the dive edge the crawler is in ({@link #trackDive}), NO_NODE if it is not diving. */
    private long diveFrom = SurfaceGraph.NO_NODE, diveTo = SurfaceGraph.NO_NODE;
    /** That route is partial: planning goes on from its end. */
    private boolean pathPartial;
    /** The last search for a heard sound ended short of it (partial or failed): something stands in the way. */
    private boolean soundCut;
    /** The target is a wander leg of the brain: each route planned for it is checked ({@link #brainGo}). */
    private boolean wanderRoute;
    private boolean replanRequested;

    /** Retarget cooldown and failed sound searches. */
    private final SoundPursuit pursuit = new SoundPursuit();
    /** Stage behaviour of the entity; made anew with each entity ({@link #mind(TremorEntity)}). */
    private TremorMind mind;

    private boolean paused;
    /** Inside {@link #tick()}. */
    private boolean ticking;
    /** Game time of the last move of the crawler ({@link #tick(TremorEntity)}), or {@link Long#MIN_VALUE}. */
    private long movedAt = Long.MIN_VALUE;
    /** A stage change waits for the state sent at the end of the tick ({@link #stageChanged}). */
    private boolean syncDue;
    private int ticksSinceSync;
    /** Ticks it may have sent its state slowly ({@link #slowMay}), up to {@code SLOW_SETTLE + SLOW_HANDOVER}. */
    private int calmTicks;
    /** A player within {@link #SLOW_NEAR} at the last look. */
    private boolean playerNear;
    private int ticksSinceSave;
    private BumpParams sentShape;
    private String error;

    private final long[] costs = new long[COST_WINDOW];
    private int costCount;
    private int costIndex;

    /** @param entity one of the level's entities, or null for a runtime that is to {@link #spawn} one */
    TremorRuntime(ServerLevel level, TremorSavedData data, TremorEntity entity) {
        this.level = level;
        this.data = data;
        this.entity = entity;
        this.terrain = WorldTerrain.of(level);
        this.cache = terrain.cache();
        this.live = terrain.live();
        this.terrainSeen = terrain.tickedAt();
        this.graph = new SurfaceGraph(cache, entity != null
                ? entity.params().maxDiveDepth() : TremorConfig.COMMON.maxDiveDepth.get(),
                TremorConfig.COMMON.minGroundWidth.get(), TremorConfig.COMMON.cavesOnly(level));
        // The route is not saved: an entity loaded on its way somewhere plans a new one.
        this.replanRequested = entity != null && entity.target() != null;
    }

    public ServerLevel level() {
        return level;
    }

    /** This runtime's entity, or null once it is gone. */
    public TremorEntity entity() {
        return entity;
    }

    public SurfaceGraph graph() {
        return graph;
    }

    public VoxelCache cache() {
        return cache;
    }

    /** The running path search, or null. */
    public PathSearch search() {
        return search;
    }

    /** True while the chunk under the entity is not loaded (nothing is simulated then). */
    public boolean isPaused() {
        return paused;
    }

    /** Description of the exception that stopped this runtime, or null if it runs normally. */
    public String error() {
        return error;
    }

    /** Average wall time of the recent ticks ({@value #COST_WINDOW}), in milliseconds. */
    public double averageTickMillis() {
        long sum = 0;
        for (int i = 0; i < costCount; i++) {
            sum += costs[i];
        }
        return costCount == 0 ? 0 : sum / (costCount * 1e6);
    }

    /** Longest of the recent ticks, in milliseconds. */
    public double maxTickMillis() {
        long max = 0;
        for (int i = 0; i < costCount; i++) {
            max = Math.max(max, costs[i]);
        }
        return max / 1e6;
    }

    /** Number of ticks the statistics currently cover. */
    public int measuredTicks() {
        return costCount;
    }

    /**
     * The graph node for a requested position (SPEC 14.1 spawn / goto): the voxel itself if it is a node; for an open
     * voxel the first solid voxel at most {@value #SNAP_DEPTH} blocks below it, if that is a node; otherwise the node
     * nearest to the voxel centre within {@value #SNAP_RADIUS} blocks, where for a pillar too narrow for nodes (that
     * first solid voxel, or the voxel itself) the voxel is the one under the pillar's foot.
     * {@link SurfaceGraph#NO_NODE} if there is none.
     */
    public long snap(BlockPos pos) {
        beginPass();
        followTerrain();
        return snapNode(pos.getX(), pos.getY(), pos.getZ());
    }

    /** The node the entity is at (nearest within {@value #NODE_RADIUS} blocks), or {@link SurfaceGraph#NO_NODE}. */
    public long currentNode() {
        TremorEntity entity = this.entity;
        if (entity == null) {
            return SurfaceGraph.NO_NODE;
        }
        beginPass();
        return graph.nearestNode(entity.crawler().position(), NODE_RADIUS);
    }

    /**
     * Replaces this runtime's entity (if any) by a new one standing at the centre of {@code node} with the smoothed
     * normal there, and sends its shape and state to every player in the dimension.
     *
     * @param natural spawned by the world, not by a command: it despawns by itself (SPEC 11)
     */
    public TremorEntity spawn(long node, boolean natural) {
        beginPass();
        int x = VoxelPos.x(node), y = VoxelPos.y(node), z = VoxelPos.z(node);
        TremorEntity old = this.entity;
        if (old != null) {
            discardMind();
            data.remove(old, level.getGameTime());
            PacketDistributor.sendToPlayersInDimension(level,
                    TremorStatePayload.absent(old.instance(), level.getGameTime()));
        }
        TremorEntity entity = data.spawn(VoxelPos.center(node), graph.normal(x, y, z), natural, level.getGameTime());
        this.entity = entity;
        resetRoute();
        pursuit.reset();
        error = null;
        costCount = 0;
        costIndex = 0;
        syncDue = false;
        ticksSinceSync = 0;
        calmTicks = 0;
        ticksSinceSave = 0;
        sendShape(entity);
        PacketDistributor.sendToPlayersInDimension(level, state(entity));
        return entity;
    }

    /** Removes the entity; every player in the dimension is told it is gone. Returns false if there was none. */
    public boolean despawn() {
        TremorEntity entity = this.entity;
        if (entity == null) {
            return false;
        }
        data.remove(entity, level.getGameTime());
        this.entity = null;
        resetRoute();
        discardMind();
        syncDue = false;
        PacketDistributor.sendToPlayersInDimension(level, TremorStatePayload.absent(entity.instance(),
                level.getGameTime()));
        return true;
    }

    /**
     * Sends the entity to {@code goal} (a node, e.g. from {@link #snap}): it becomes the target and a new path search
     * starts from the node the entity is at, or mid-dive from the far end of the dive ({@link #startNode}). The
     * current route is followed until the search is done. Heard sounds do not replace this target until it is
     * reached, given up or {@linkplain #stop() cancelled}.
     *
     * @param requester player told about the outcome of the search, or null
     * @return false if there is no entity or it is not near any node (the terrain under it changed)
     */
    public boolean moveTo(long goal, UUID requester) {
        TremorEntity entity = this.entity;
        if (entity == null) {
            return false;
        }
        beginPass();
        followTerrain();
        long start = startNode(entity.crawler());
        if (start == SurfaceGraph.NO_NODE) {
            return false;
        }
        head(entity, start, goal, TremorEntity.TargetKind.MANUAL, requester);
        return true;
    }

    /**
     * Forgets the target, whoever chose it, and what the brain ordered, and stops: braking along the current path, or
     * mid-dive at the far end of the dive ({@link #halt}). Returns false if there is no entity.
     */
    public boolean stop() {
        TremorEntity entity = this.entity;
        if (entity == null) {
            return false;
        }
        beginPass();
        dropTarget(entity);
        return true;
    }

    /**
     * {@code /tremor spawn near}: the entity is at least ALERT ({@value #COME_FOR_ANGER} over its threshold) and comes
     * for {@code player}, sensing where they are until it is near ({@link TremorMind#comeFor}).
     * @throws IllegalStateException if there is no entity
     */
    public void comeFor(net.minecraft.world.entity.player.Player player) {
        TremorEntity entity = requireEntity();
        double alert = TremorConfig.COMMON.alertAt.get() + COME_FOR_ANGER;
        if (entity.anger() < alert) {
            mind(entity).setAnger(alert);
        }
        Vec3 at = new Vec3(player.getX(), player.getY(), player.getZ());
        mind(entity).comeFor(player.getUUID(), at, alert, level.getGameTime());
        heardPlayer(player, at);
        data.setDirty();
    }

    /** {@link #comeFor}: the anger this much over the ALERT threshold. */
    static final double COME_FOR_ANGER = 10;

    /**
     * Debug ({@code /tremor anger}, SPEC 14.1): sets the anger and the stage it implies; a stage change is marked by
     * its sound and sent to the players as usual. @throws IllegalStateException if there is no entity
     */
    public void setAnger(double anger) {
        TremorEntity entity = requireEntity();
        mind(entity).setAnger(anger);
        data.setDirty();
    }

    /**
     * Debug ({@code /tremor stage}, SPEC 14.1): jumps to {@code stage}, the anger set to its threshold; the change is
     * marked as usual. @throws IllegalStateException if there is no entity
     */
    public void forceStage(Stage stage) {
        TremorEntity entity = requireEntity();
        mind(entity).forceStage(stage);
        data.setDirty();
    }

    /**
     * Debug ({@code /tremor ai on|off}): switches the stage behaviour's decisions (see
     * {@link TremorEntity#aiEnabled}). Switched off, the entity stops, unless it is on a {@code /tremor goto}.
     * @throws IllegalStateException if there is no entity
     */
    public void setAi(boolean on) {
        TremorEntity entity = requireEntity();
        if (!on && entity.aiEnabled() && entity.targetKind() != TremorEntity.TargetKind.MANUAL) {
            beginPass();
            dropTarget(entity);
        }
        mind(entity).setAi(on);
        data.setDirty();
    }

    /**
     * What the stage behaviour is doing, e.g. {@code hunting: searching, 12 s left}, {@code ai off} or
     * {@code leaving}. @throws IllegalStateException if there is no entity
     */
    public String behavior() {
        return mind(requireEntity()).describe();
    }

    /**
     * The top speed of the entity now, blocks a second: its stage's, the dimension's, the depth's, a frenzy's
     * (the debug probe); 0 without an entity.
     */
    public double cruiseSpeed() {
        TremorEntity entity = this.entity;
        return entity == null ? 0 : mind(entity).motion().maxSpeed();
    }

    /**
     * Holds the entity's anger where it is, so its look stays, or lets it go again (filming: a route, {@link Routes},
     * or {@code /tremor hold}).
     */
    public void holdAnger(boolean held) {
        TremorEntity entity = this.entity;
        if (entity != null) {
            mind(entity).holdAnger(held);
        }
    }

    /** Whether the entity's anger is held ({@link #holdAnger}). */
    public boolean angerHeld() {
        TremorEntity entity = this.entity;
        return entity != null && mind(entity).angerHeld();
    }

    /** A route's listening stop: it stands and sends a ring of ripples ({@link TremorMind#listenNow}). */
    public boolean listenHere() {
        TremorEntity entity = this.entity;
        if (entity != null) {
            beginPass();
            return mind(entity).listenNow();
        }
        return false;
    }

    /**
     * {@code /tremor ambush}: the entity lies in wait where it is ({@link TremorMind#lurkNow}). Returns null, or why it
     * cannot.
     */
    public String lurk() {
        TremorEntity entity = this.entity;
        if (entity == null) {
            return "there is no tremor";
        }
        beginPass();
        return mind(entity).lurkNow(level.getGameTime());
    }

    /**
     * The ambush that took the entity let it go: its player got out of the quicksand
     * ({@link TremorMind#freeFromAmbush}: hunting again, going for {@code at}, striking nobody for {@code graceTicks}).
     */
    public void freeFromAmbush(tremor.core.math.Vec3 at, int graceTicks) {
        TremorEntity entity = this.entity;
        if (entity != null && mind(entity).absorbed()) {
            beginPass();
            mind(entity).freeFromAmbush(level.getGameTime(), at, graceTicks);
            data.setDirty();
        }
    }

    /** A player broke the block at {@code pos}: lying in wait there, the entity is enraged. */
    public void groundBroken(net.minecraft.core.BlockPos pos, ServerPlayer player) {
        TremorEntity entity = this.entity;
        if (entity != null) {
            beginPass();
            mind(entity).groundBroken(pos, player, level.getGameTime());
        }
    }

    /** {@code /tremor ambush stop}: whether the entity lay in wait (and no longer does). */
    public boolean stopLurking() {
        TremorEntity entity = this.entity;
        return entity != null && mind(entity).stopLurkNow(level.getGameTime());
    }

    /** The ambush, as the debug probe tells it ({@link TremorMind#ambushState}). */
    public String ambush() {
        TremorEntity entity = this.entity;
        return entity == null ? "no tremor" : mind(entity).ambushState(level.getGameTime());
    }

    /** Its growth level ({@link TremorMind#growth}); 0 without an entity. */
    public int growth() {
        TremorEntity entity = this.entity;
        return entity == null ? 0 : mind(entity).growth();
    }

    /** How far its hill reaches a player ({@link TremorMind#reach}); 0 without an entity. */
    public double reach() {
        TremorEntity entity = this.entity;
        return entity == null ? 0 : mind(entity).reach();
    }

    /** The player the entity heard last ({@link TremorMind#quarry}), or null. */
    UUID quarry() {
        TremorEntity entity = this.entity;
        return entity == null ? null : mind(entity).quarry();
    }

    /** When it last heard a player ({@link TremorMind#heardPlayerAt}); long ago if it has not. */
    long heardPlayerAt() {
        TremorEntity entity = this.entity;
        return entity == null ? Long.MIN_VALUE : mind(entity).heardPlayerAt();
    }

    /** Whether it lies in wait as the patient one ({@link TremorMind#waitsPatiently}). */
    boolean waitsPatiently() {
        TremorEntity entity = this.entity;
        return entity != null && mind(entity).waitsPatiently();
    }

    /** Where the sound its brain last went for was ({@link TremorMind#aim}), or null. */
    Vec3 aim() {
        TremorEntity entity = this.entity;
        return entity == null ? null : mind(entity).aim();
    }

    /** The entity leaves, sinking into the ground, as by its despawn clock ({@code why}: peaceful difficulty). */
    public void leave(String why) {
        TremorEntity entity = this.entity;
        if (entity != null) {
            mind(entity).leave(why);
        }
    }

    /** Another entity came too near: this one gives way to {@code other} ({@link TremorMind#yieldTo}). */
    void yieldTo(TremorEntity other) {
        TremorEntity entity = this.entity;
        if (entity != null) {
            mind(entity).yieldTo(other.crawler().position(), other.instance());
        }
    }

    /** Whether the entity listens now (ALERT, a ring under way): it hears louder ({@code alertListenFactor}). */
    public boolean listening() {
        TremorEntity entity = this.entity;
        return entity != null && mind(entity).listening();
    }

    /**
     * Hands the entity to an Awakening (SPEC 9, {@link TremorMind#absorb}): it drops its target and stops (braking)
     * and from now on is the whole area rather than a bump, until it is removed. Nothing happens if it is taken
     * already. @throws IllegalStateException if there is no entity
     */
    public void absorb() {
        TremorEntity entity = requireEntity();
        TremorMind mind = mind(entity);
        if (mind.absorbed()) {
            return;
        }
        beginPass();
        dropTarget(entity);
        mind.absorb();
        data.setDirty();
    }

    /**
     * A player stepped into its swallow's circle while it is free ({@code AwakeningManager}): it goes with them as
     * into its ambush, lying low, with no roar ({@link #absorb}).
     */
    public void absorbLow() {
        TremorEntity entity = this.entity;
        if (entity != null && !mind(entity).absorbed()) {
            mind(entity).lieLow();
            absorb();
        }
    }

    /**
     * Taken by a catch whose swallow hill rises out of its own (the run-over, {@code awakening.onCatch}): its bump
     * stands at {@code height} from now on, sinking into that hill as the catch says each tick, rather than sinking
     * away at once ({@link TremorMind#standAt}). Nothing for one not taken.
     */
    public void standAt(double height) {
        TremorEntity entity = this.entity;
        if (entity != null && mind(entity).absorbed()) {
            mind(entity).standAt(height);
        }
    }

    /** Whether an Awakening took the entity ({@link #absorb}); false if there is none. */
    public boolean absorbed() {
        TremorEntity entity = this.entity;
        return entity != null && mind(entity).absorbed();
    }

    /**
     * Reaction to a vibration in the level (SPEC 7.2, 7.3, 8). Its perceived loudness at the entity is
     * {@link Hearing#perceived} over the live level (the leaves a rustling source rustles in do not damp it,
     * {@link Vibration#foliage}). From the threshold on it is heard: {@code lastHeard} is updated,
     * the anger grows by {@code perceived * angerPerLoudness} plus the vibration's bonus, and the brain hears it
     * ({@link TremorMind#heard}); what the brain does about it is decided on the next tick.
     *
     * @return what the entity perceived, or null if the vibration was not evaluated: no entity, stopped by an error,
     * paused (its chunk is not loaded), or the source is beyond the hearing distance
     */
    public Perception hear(Vibration vibration) {
        TremorEntity entity = this.entity;
        if (entity == null || error != null || paused) {
            return null;
        }
        try {
            return hear(entity, vibration);
        } catch (RuntimeException e) {
            fail(entity, e);
            return null;
        }
    }

    private Perception hear(TremorEntity entity, Vibration vibration) {
        HearingParams params = TremorConfig.COMMON.hearingParams();
        Vec3 listener = entity.crawler().position();
        double distance = vibration.source().distance(listener);
        if (distance > params.maxDistance()) {
            return null;
        }
        LevelVoxelView view = new LevelVoxelView(level);
        if (!view.isKnown(floor(listener.x()), floor(listener.y()), floor(listener.z()))) {
            return null; // its chunk unloaded since the last tick
        }
        double perceived = Hearing.perceived(view, vibration.source(), listener, vibration.loudness(),
                vibration.footing(), vibration.foliage(view), params)
                * TremorConfig.COMMON.depth(level, listener.y(), TremorConfig.COMMON.depthHearingFactor)
                * NaturalSpawner.reluctance(level, entity, vibration.source().y()); // young: reluctant to climb
        if (mind(entity).listening()) {
            perceived *= TremorConfig.COMMON.alertListenFactor.getAsDouble();
        }
        long now = level.getGameTime();
        boolean decoy = tremor.core.behavior.Growth.decoy(vibration.event());
        double weight = decoy ? mind(entity).decoyWeight(now) : 1; // grown, a thrown thing fools it once
        perceived *= weight;
        if (vibration.mob() && !vibration.ringing()) {
            perceived *= tremor.core.behavior.Growth.mobEar(mind(entity).growth()); // grown, it tells the player
        }
        if (vibration.ringing() && !vibration.mob()) {
            perceived *= tremor.core.behavior.Growth.ringingLoud(mind(entity).growth());
        }
        if ("lightning_strike".equals(vibration.event())) {
            perceived = Math.max(perceived, params.threshold()); // within reach heard, however the ground carries it
        }
        Stage stage = entity.stage();
        if (!(perceived >= params.threshold())) {
            return new Perception(listener, distance, perceived, false, 0, entity.anger(), stage, stage, null);
        }
        if (decoy) {
            mind(entity).decoyHeard(now);
        }
        entity.setLastHeard(new TremorEntity.Heard(vibration.source(), now, perceived, vibration.event()));
        data.setDirty();
        float before = entity.anger();
        double angerShare = vibration.mob() ? TremorConfig.COMMON.mobAngerFactor.getAsDouble() : 1;
        // A bang (a vibration with an anger bonus) is noticed even calm, however faint it came (the user: a huge bang
        // should draw it).
        double noticed = vibration.angerBonus() > 0
                ? Math.max(perceived, TremorConfig.COMMON.dormantReactLoudness.get()) : perceived;
        String reaction = mind(entity).heard(vibration.source(), noticed,
                perceived * Difficulty.current().anger(TremorConfig.COMMON.angerPerLoudness.getAsDouble()) * angerShare
                        * (level.dimension() == net.minecraft.world.level.Level.NETHER
                        ? TremorConfig.COMMON.netherAngerFactor.getAsDouble() : 1)
                        * TremorConfig.COMMON.depth(level, listener.y(), TremorConfig.COMMON.depthAngerFactor)
                        + vibration.angerBonus(), vibration.mob(),
                "resonance".equals(vibration.event()) ? tremor.core.behavior.Growth.resonanceDraw(mind(entity).growth())
                        : 1, vibration.ringing()); // grown, a resonance arrow angers it as ever but draws it less
        if (vibration.mob()) {
            mind(entity).heardMob(vibration.source(), perceived, now); // its own steps, as loud as heard (Gnaw)
        }
        if (weight < 1) {
            reaction += String.format(java.util.Locale.ROOT, " (thrown again: weighs x%.2f)", weight);
        }
        int grown = mind(entity).growth();
        if (vibration.ringing() && (vibration.mob() ? tremor.core.behavior.Growth.ringingMobPeak(grown)
                : tremor.core.behavior.Growth.ringingPeak(grown)) && mind(entity).ringingHeard(now, vibration.source())) {
            reaction += vibration.mob() ? " (a ringing mob: to the top of its anger, it goes to take it)"
                    : " (a ringing player: to the top of its anger)";
        }
        return new Perception(listener, distance, perceived, true, entity.anger() - before, entity.anger(), stage,
                entity.stage(), reaction);
    }

    // ---- the brain's orders (TremorMind) ----

    /**
     * Whether the body has nothing left to do for the brain: no target, no search or replan under way, and the
     * crawler stands (no path to follow or brake on, no route waiting for it to stop).
     */
    boolean bodyIdle(TremorEntity entity) {
        Crawler crawler = entity.crawler();
        return entity.target() == null && search == null && !replanRequested && crawler.speed() == 0
                && (crawler.spline() == null || crawler.arrived()) && crawler.pendingPath() == null
                && !crawler.braking();
    }

    /**
     * Whether a sound heard {@code perceived} loud may become the target now: not while the entity heads for another
     * sound (or gave one up) less than {@code retargetCooldownTicks} ago, unless it is 1.5 times louder
     * ({@link SoundPursuit#mayRetarget}).
     */
    boolean mayRetarget(TremorEntity entity, long now, double perceived) {
        return pursuit.mayRetarget(entity.targetKind() == TremorEntity.TargetKind.SOUND, now,
                TremorConfig.COMMON.retargetCooldownTicks.get(), perceived);
    }

    /**
     * Carries out a GO of the brain (SPEC 8, 5.6): the node for {@code point} (the {@link #snap} rules) becomes the
     * target of {@code kind}, unless it already is the target (that route goes on). Where the body cannot go (no node
     * there, the entity is not on the surface itself, or, for a sound, a search from here just failed near that goal,
     * {@link SoundPursuit#knownUnreachable}), or is there already, it stops: idle, so the brain moves on.
     *
     * @param kind      {@link TremorEntity.TargetKind#SOUND} (the caller checked {@link #mayRetarget}) or
     *                  {@link TremorEntity.TargetKind#ROAM}
     * @param perceived how loud a sound target was heard (the loudness a later sound must beat)
     * @param wander    a wander leg (a ROAM target that is no search leg): every route planned for it must keep away
     *                  from the players ({@link TremorMind#wayClear}), or the leg is given up
     */
    void brainGo(TremorEntity entity, Vec3 point, TremorEntity.TargetKind kind, double perceived, boolean wander) {
        brainGo(entity, point, null, kind, perceived, wander);
    }

    /**
     * {@link #brainGo}, going for {@code fallback} instead where {@code point} has no node (a seeking lead over a void
     * or deep in rock goes for the last heard place, never stops the entity).
     */
    void brainGo(TremorEntity entity, Vec3 point, Vec3 fallback, TremorEntity.TargetKind kind, double perceived,
            boolean wander) {
        long now = level.getGameTime();
        long goal = snapNode(floor(point.x()), floor(point.y()), floor(point.z()));
        if (goal == SurfaceGraph.NO_NODE && fallback != null) {
            goal = snapNode(floor(fallback.x()), floor(fallback.y()), floor(fallback.z()));
        }
        if (goal == SurfaceGraph.NO_NODE) {
            forget(entity);
            return;
        }
        boolean sound = kind == TremorEntity.TargetKind.SOUND;
        if (sound) {
            pursuit.retargeted(now, perceived);
            if (tremor.core.behavior.Mass.huge(entity.mass()) && (entity.stage() == Stage.HUNTING
                    || entity.stage() == Stage.AWAKENING) && !tremor.core.surface.Room.roomy(graph.view(),
                    VoxelPos.x(goal), VoxelPos.y(goal), VoxelPos.z(goal), tremor.core.surface.Room.HUGE)) {
                // What it hunts is where it cannot get in: its police go (it comes as near as it can meanwhile).
                Tremor.LOGGER.info("Tremor #{}: {}", entity.instance(), Police.answer(this, VoxelPos.center(goal), null,
                        Listeners.RELAY_ANGER, "it cannot get in there"));
            }
        }
        BlockPos target = entity.target();
        if (target != null && VoxelPos.pack(target.getX(), target.getY(), target.getZ()) == goal) {
            return; // already on its way there
        }
        long start = startNode(entity.crawler());
        if (start == SurfaceGraph.NO_NODE) {
            mind(entity).strand();
        }
        if (start == SurfaceGraph.NO_NODE || start == goal || sound && pursuit.knownUnreachable(start, goal, now)) {
            forget(entity);
            return;
        }
        if (sound) {
            soundCut = false; // a new sound's search: what it says, not the last one's, decides (Gnaw)
        }
        head(entity, start, goal, kind, null);
        wanderRoute = wander;
    }

    /**
     * Carries out a FREEZE of the brain (SPEC 8 ALERT): forgets the target and stops ({@link #halt}: braking, or at
     * the far end of a dive it is in), then turns toward {@code facing} once standing ({@link Crawler#face}).
     */
    void freeze(TremorEntity entity, Vec3 facing) {
        forget(entity);
        Crawler crawler = entity.crawler();
        crawler.face(facing.sub(crawler.position()));
    }

    /** Forgets the target and what the brain ordered, and stops ({@link #forget}). */
    void dropTarget(TremorEntity entity) {
        mind(entity).clearOrders();
        forget(entity);
    }

    /**
     * The stage changed (SPEC 8): saved soon, and the players get the state with the stage as soon as the position
     * in it belongs to the game time it is sent with. That is at the end of the tick if the change came during it, or
     * before it in the same server tick (the crawler has not moved for this game time yet); at once otherwise (between
     * ticks, or when no tick of the runtime is to come: paused, stopped by an error, the game frozen).
     */
    void stageChanged(TremorEntity entity) {
        data.setDirty();
        if (ticking || error == null && !paused && level.tickRateManager().runsNormally()
                && movedAt != level.getGameTime()) {
            syncDue = true;
            return;
        }
        ticksSinceSync = 0;
        sync(entity);
    }

    /** The uncached view of the world for the current tick (or command), for checks against the live terrain. */
    VoxelView liveView() {
        return live;
    }

    /**
     * Whether nothing solid stands between its bump and {@code player}'s body: the line a strike needs
     * ({@link tremor.core.behavior.ContactZone#sees}). An Awakening starts only so: walled in, it gnaws first.
     */
    public boolean sees(net.minecraft.world.entity.player.Player player) {
        Crawler crawler = entity == null ? null : entity.crawler();
        return crawler != null && tremor.core.behavior.ContactZone.sees(live, crawler.position(), crawler.normal(),
                new Vec3(player.getX(), player.getY(), player.getZ()), player.getBbHeight());
    }

    /**
     * Whether the way to the last heard sound it went for ended short of it (a partial route or none): at a wall, it
     * gnaws rather than searching ({@link Gnaw}).
     */
    boolean soundCut() {
        return soundCut;
    }

    /** Forgets the target and any search for it, and stops ({@link #halt}). */
    private void forget(TremorEntity entity) {
        search = null;
        searchRequester = null;
        replanRequested = false;
        pursuit.targetSet();
        halt(entity);
    }

    private void discardMind() {
        if (mind != null) {
            mind.discard();
            mind = null;
        }
    }

    /** Whether the entity's bump is down under the ground, building up to a player ({@link TremorMind#buildsHidden}). */
    boolean buildsHidden() {
        TremorEntity entity = this.entity;
        return entity != null && mind(entity).buildsHidden();
    }

    /** The stage behaviour of the entity, made anew for a new entity. */
    private TremorMind mind(TremorEntity entity) {
        if (mind == null || mind.entity() != entity) {
            mind = new TremorMind(this, entity);
        }
        return mind;
    }

    /** Makes {@code goal} the target (no wander leg, see {@link #brainGo}) and starts the search for it. */
    private void head(TremorEntity entity, long start, long goal, TremorEntity.TargetKind kind, UUID requester) {
        wanderRoute = false;
        pursuit.targetSet();
        entity.setTarget(toBlockPos(goal), kind);
        data.setDirty();
        replanRequested = false;
        searchRequester = requester;
        startSearch(entity, start, goal);
    }

    /**
     * Overrides a parameter of the entity; a shape change is sent to the clients, a dive depth or cost change replans.
     *
     * @throws IllegalArgumentException (with a message for players) if the value is not allowed
     * @throws IllegalStateException    if there is no entity
     */
    public void setParam(Param param, double value) {
        TremorEntity entity = requireEntity();
        double before = entity.params().diveCost();
        entity.params().set(param, value);
        paramsChanged(entity, before);
    }

    /** Restores the config values of all parameters. @throws IllegalStateException if there is no entity */
    public void resetParams() {
        TremorEntity entity = requireEntity();
        double before = entity.params().diveCost();
        entity.params().reset();
        paramsChanged(entity, before);
    }

    /** Sends the shape and the state of the entity (or that there is none) to a player entering the dimension. */
    public void sendTo(ServerPlayer player) {
        TremorEntity entity = this.entity;
        if (entity == null) {
            PacketDistributor.sendToPlayer(player, TremorStatePayload.absent(data.lastInstance(), level.getGameTime()));
            return;
        }
        PacketDistributor.sendToPlayer(player, new TremorShapePayload(entity.instance(), entity.shape()));
        PacketDistributor.sendToPlayer(player, state(entity));
    }

    /** Before an orderly shutdown: make sure the latest position is written. */
    void markDirty() {
        if (this.entity != null) {
            data.setDirty();
        }
    }

    void tick() {
        TremorEntity entity = this.entity;
        if (entity == null || error != null) {
            return;
        }
        long start = System.nanoTime();
        ticking = true;
        try {
            tick(entity);
        } catch (RuntimeException e) {
            fail(entity, e);
        } finally {
            ticking = false;
        }
        costs[costIndex] = System.nanoTime() - start;
        costIndex = (costIndex + 1) % COST_WINDOW;
        costCount = Math.min(costCount + 1, COST_WINDOW);
    }

    /**
     * Keeps the server alive: a command's entity freezes until it is respawned or despawned; a naturally spawned one
     * is removed (while it exists, no other entity spawns naturally near it).
     */
    private void fail(TremorEntity entity, RuntimeException e) {
        error = e.toString();
        resetRoute();
        entity.crawler().stop();
        Tremor.LOGGER.error("Tremor #{} in {} stopped after an error{}", entity.instance(),
                level.dimension().location(), entity.natural() ? "; it is removed" : "", e);
        if (entity.natural()) {
            TremorManager.despawn(this);
        }
    }

    private void tick(TremorEntity entity) {
        long now = level.getGameTime();
        entity.tickMass(now); // a hill growing or shrinking goes on doing so, the shape sent with the next sync
        beginPass();
        int depth = diveDepth(entity);
        if (depth != graph.maxDiveDepth() || TremorConfig.COMMON.minGroundWidth.get() != graph.minWidth()
                || TremorConfig.COMMON.cavesOnly(level) != graph.cavesOnly()) {
            rebuildGraph(depth); // config reload, or its growth level changed how deep it dives
        }
        followTerrain();

        Crawler crawler = entity.crawler();
        Vec3 p = crawler.position();
        if (!live.isKnown(floor(p.x()), floor(p.y()), floor(p.z()))) {
            paused = true;
            if (mind(entity).pausedTick()) {
                TremorManager.despawn(this);
            } else if (syncDue) {
                // A stage change while the level ticked: the crawler stands still while paused, so this position is
                // the one of this game time.
                syncDue = false;
                ticksSinceSync = 0;
                sync(entity);
            }
            return;
        }
        if (paused) {
            // Its graph took in "unknown" for terrain that may be loaded by now (the shared terrain reads the chunks
            // again as they load).
            paused = false;
            resetGraph();
        }

        TremorMind mind = mind(entity);
        mind.think(now);
        if (replanRequested && search == null) {
            replanRequested = false;
            startSearch(entity, SurfaceGraph.NO_NODE, SurfaceGraph.NO_NODE);
        }
        if (search != null) {
            stepSearch(entity);
        }
        crawler.tick(TICK_SECONDS, mind.motion(), normals);
        movedAt = now;
        trackDive(crawler);
        if (pathActive && crawler.arrived()) {
            arrived(entity);
        }
        if (mind.afterMove(now)) {
            Tremor.LOGGER.info("Tremor #{} in {} is gone", entity.instance(), level.dimension().location());
            TremorManager.despawn(this);
            return;
        }

        if (crawler.speed() > 0 && ++ticksSinceSave >= SAVE_INTERVAL) {
            ticksSinceSave = 0;
            data.setDirty();
        }
        if (slowMay(entity, now)) {
            calmTicks = Math.min(calmTicks + 1, SLOW_SETTLE + SLOW_HANDOVER);
        } else {
            syncDue |= calmTicks == SLOW_SETTLE + SLOW_HANDOVER; // its first state after the slow ones goes at once
            calmTicks = 0;
        }
        int interval = TremorConfig.COMMON.syncInterval.get();
        if (calmTicks == SLOW_SETTLE + SLOW_HANDOVER) {
            interval = Math.max(interval, SLOW_INTERVAL);
        }
        if (syncDue || ++ticksSinceSync >= interval) {
            syncDue = false;
            ticksSinceSync = 0;
            sync(entity);
        }
    }

    /**
     * Whether its state may go slowly ({@link #SLOW_INTERVAL}): calm or standing still, and nothing of it that keeps
     * time with a player or a sound: no player within {@link #SLOW_NEAR}, no ripple drawing in or running, no leap, its
     * hill not growing, shrinking or sinking away (the end of a hill's sinking is drawn as now).
     */
    private boolean slowMay(TremorEntity entity, long now) {
        Vec3 p = entity.crawler().position();
        double near = playerNear ? SLOW_NEAR_OUT : SLOW_NEAR;
        playerNear = false;
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(p.x(), p.y(), p.z()) <= near * near) {
                playerNear = true;
                break;
            }
        }
        return !playerNear && (entity.stage() == Stage.DORMANT || entity.crawler().speed() == 0)
                && !entity.leaving() && !entity.massEasing(now) && leap == null && !mind(entity).rippling(now);
    }

    // ---- route ----

    /**
     * Starts a search toward the entity's target.
     *
     * @param start node to start from, or NO_NODE for the {@link #startNode} of the entity
     * @param goal  goal node, or NO_NODE for the target (snapped again if it stopped being a node)
     */
    private void startSearch(TremorEntity entity, long start, long goal) {
        BlockPos target = entity.target();
        if (target == null) {
            return;
        }
        if (goal == SurfaceGraph.NO_NODE) {
            goal = VoxelPos.pack(target.getX(), target.getY(), target.getZ());
            if (!graph.isNode(goal)) {
                long snapped = snapNode(target.getX(), target.getY(), target.getZ());
                if (snapped != SurfaceGraph.NO_NODE) {
                    goal = snapped;
                    entity.setTarget(toBlockPos(snapped));
                    data.setDirty();
                }
            }
        }
        if (start == SurfaceGraph.NO_NODE) {
            start = startNode(entity.crawler());
        }
        searchChanges.clear();
        searchChangesOverflow = false;
        if (start == SurfaceGraph.NO_NODE) {
            search = null;
            mind(entity).strand();
            giveUp(entity, "it is not on the surface");
            return;
        }
        if (entity != null) {
            graph.setMaxLeap(TremorConfig.COMMON.leap(entity.stage(), entity.frenzy()));
        }
        // A huge tremor keeps out of passages much narrower than its hill (its police go there).
        search = new PathSearch(tremor.core.behavior.Mass.huge(entity.mass())
                ? new tremor.core.graph.RoomyGraph(graph, graph.view(), start, tremor.core.surface.Room.HUGE) : graph,
                start, goal, TremorConfig.COMMON.pathMaxNodes.get(), entity.params().diveCost());
    }

    private void stepSearch(TremorEntity entity) {
        PathSearch.Status status = search.step(TremorConfig.COMMON.pathNodesPerTick.get());
        if (status == PathSearch.Status.RUNNING) {
            return;
        }
        PathSearch done = search;
        search = null;
        UUID requester = searchRequester;
        searchRequester = null;
        if (status == PathSearch.Status.FAILED) {
            tell(requester, String.format(Locale.ROOT, "Tremor #%d: no path to %s (%d nodes expanded)",
                    entity.instance(), node(done.goal()), done.expanded()));
            if (entity.targetKind() == TremorEntity.TargetKind.SOUND) {
                pursuit.searchFailed(done.start(), done.goal(), level.getGameTime());
                soundCut = true;
            }
            giveUp(entity, "no path (" + done.expanded() + " nodes expanded)");
            return;
        }
        Crawler crawler = entity.crawler();
        Path path = done.path();
        long exit = diveExit(crawler);
        if (exit != SurfaceGraph.NO_NODE && path.node(0) != exit) {
            // The crawler went into a dive while the search ran, and a route must start where that dive ends: plan
            // again from there. Meanwhile it keeps to its current route.
            searchRequester = requester;
            replanRequested = true;
            searchChanges.clear();
            searchChangesOverflow = false;
            return;
        }
        if (exit == SurfaceGraph.NO_NODE) {
            path = skipPassed(path, crawler.position());
        }
        if (wanderRoute && !mind(entity).wayClear(path)) {
            // Seeking (SPEC 8): a quiet player is not found by chance on the way to some wander point.
            giveUp(entity, "the route passes within reach of a player");
            return;
        }
        if (stranded(crawler, path.node(0))) {
            crawler.follow(PathSpline.of(crawler.position(), Vec3.ZERO, path, true)); // a dive lead-in to the ground
        } else {
            crawler.follow(path);
        }
        pathActive = true;
        pathPartial = status == PathSearch.Status.PARTIAL;
        if (entity.targetKind() == TremorEntity.TargetKind.SOUND) {
            soundCut = pathPartial;
        }
        if (requester != null) {
            tell(requester, describe(entity, done, path));
        }
        if (searchChangesOverflow || touches(path, 0, searchChanges) || nearTrackedDive(searchChanges)) {
            replanRequested = true; // the terrain changed while the search ran (on the route, or in the dive it is in)
        }
        searchChanges.clear();
        searchChangesOverflow = false;
    }

    private void arrived(TremorEntity entity) {
        pathActive = false;
        if (search != null) {
            return; // a replan is running and brings the next route
        }
        if (pathPartial) {
            pathPartial = false;
            long reached = entity.crawler().spline().path().last();
            startSearch(entity, graph.isNode(reached) ? reached : SurfaceGraph.NO_NODE, SurfaceGraph.NO_NODE);
        } else {
            entity.setTarget(null);
            data.setDirty();
        }
    }

    /**
     * Forgets the target, which cannot be reached, and stops ({@link #halt}); the brain then finds the body idle and
     * moves on. The brain's targets are given up often in normal play (a player walking where the entity cannot get,
     * a wander point across a chasm): that logs at DEBUG, and for a sound the retarget cooldown runs on from here
     * ({@link SoundPursuit#gaveUp}). A goto logs at INFO.
     */
    private void giveUp(TremorEntity entity, String reason) {
        String target = entity.target() == null ? "-" : entity.target().toShortString();
        TremorEntity.TargetKind kind = entity.targetKind();
        if (kind == TremorEntity.TargetKind.SOUND || kind == TremorEntity.TargetKind.ROAM) {
            Tremor.LOGGER.debug("Tremor #{} in {} gives up on the {} target {}: {}", entity.instance(),
                    level.dimension().location(), kind.name().toLowerCase(Locale.ROOT), target, reason);
            if (kind == TremorEntity.TargetKind.SOUND) {
                pursuit.gaveUp(level.getGameTime());
            }
        } else {
            Tremor.LOGGER.info("Tremor #{} in {} gives up on {}: {}", entity.instance(), level.dimension().location(),
                    target, reason);
        }
        halt(entity);
    }

    /**
     * Forgets the target and stops the entity: it brakes along its current path within the acceleration limit (SPEC
     * 5.5) and stands where that ends ({@link Crawler#brake}, which never stops inside rock). In a dive it goes on to
     * the far end of the dive instead and stops there.
     */
    private void halt(TremorEntity entity) {
        Crawler crawler = entity.crawler();
        long exit = diveExit(crawler);
        if (exit != SurfaceGraph.NO_NODE) {
            crawler.follow(new Path(new long[]{exit}, new boolean[0], true)); // never stop inside the rock
        } else {
            crawler.brake();
        }
        entity.setTarget(null);
        data.setDirty();
        pathActive = false;
        pathPartial = false;
    }

    private void resetRoute() {
        search = null;
        searchRequester = null;
        searchChanges.clear();
        searchChangesOverflow = false;
        pathActive = false;
        pathPartial = false;
        replanRequested = false;
    }

    private void paramsChanged(TremorEntity entity, double diveCostBefore) {
        data.setDirty();
        BumpParams shape = entity.shape();
        if (!shape.equals(sentShape)) {
            sendShape(entity);
        }
        int depth = diveDepth(entity);
        if (depth != graph.maxDiveDepth()) {
            rebuildGraph(depth);
        } else if (entity.params().diveCost() != diveCostBefore) {
            requestReplan();
        }
    }

    /**
     * How deep it dives now (blocks): its {@code maxDiveDepth}, grown by its level ({@link
     * tremor.core.behavior.Growth#diveDepth}: two at first, the config's four at level 3); as configured with the
     * growth off. Deeper than that it eats its way to a sound ({@link Gnaw}).
     */
    private int diveDepth(TremorEntity entity) {
        int depth = entity.params().maxDiveDepth();
        return GrowthLevels.on() ? tremor.core.behavior.Growth.diveDepth(depth, mind(entity).growth(),
                SurfaceGraph.MAX_DIVE_DEPTH) : depth;
    }

    /** New dive depth: a new graph over the same cache, and a new route through it. */
    private void rebuildGraph(int depth) {
        graph = new SurfaceGraph(cache, depth, TremorConfig.COMMON.minGroundWidth.get(),
                TremorConfig.COMMON.cavesOnly(level));
        pursuit.forgetFailure(); // other dives, other places within reach
        requestReplan();
    }

    /** Plans the route to the target again; a running search is restarted (its graph or costs are outdated). */
    private void requestReplan() {
        if (search != null || pathActive) {
            search = null;
            replanRequested = true;
        }
    }

    // ---- terrain ----

    private void beginPass() {
        terrain.tick();
        live = terrain.live();
    }

    /**
     * What changed in the shared terrain since this runtime's last tick: its graph forgets what depended on it and the
     * route is checked against it ({@link #applyChanges}); after a reset of the terrain, or a tick of it this runtime
     * missed, the whole graph goes and the route is planned again ({@link #resetGraph}).
     */
    private void followTerrain() {
        long at = terrain.tickedAt();
        if (at == terrainSeen) {
            return;
        }
        if (terrain.resetAt() > terrainSeen || terrainSeen < at - 1) {
            resetGraph();
        } else {
            applyChanges(terrain.changes());
        }
        terrainSeen = at;
    }

    /**
     * The node a new route of the entity starts from. In a dive: its far end, while the dive is still an edge (the
     * crawler finishes a dive before it turns onto a new route). Otherwise the node nearest to the crawler within
     * {@value #NODE_RADIUS} blocks, or, if it is deeper in rock than that (loaded, unpaused or given up in the middle
     * of a dive, or its dive was cut), within half the longest dive. Failing that (the ground around it was blown or
     * dug away), within {@value #STRANDED_RADIUS}: the route then begins with a dive there ({@link #stepSearch}).
     * {@link SurfaceGraph#NO_NODE} if there is none.
     */
    long startNode(Crawler crawler) {
        long exit = diveExit(crawler);
        if (exit != SurfaceGraph.NO_NODE) {
            return exit;
        }
        long node = graph.nearestNode(crawler.position(), NODE_RADIUS);
        if (node == SurfaceGraph.NO_NODE) {
            node = graph.nearestNode(crawler.position(), nearReach());
        }
        return node != SurfaceGraph.NO_NODE ? node : graph.nearestNode(crawler.position(), STRANDED_RADIUS);
    }

    /** How far (Chebyshev) {@link #startNode} looks before it takes the entity for stranded: half the longest dive. */
    private int nearReach() {
        return (graph.maxDiveDepth() + 1) / 2 + 1;
    }

    /** {@link #startNode}: how far it looks for ground at last; with none there a natural entity leaves. */
    static final int STRANDED_RADIUS = 12;

    /**
     * Whether a route from {@code first} must reach it unseen: the crawler is not in a dive and is farther from it than
     * {@link #nearReach} (it was stranded), so it sinks where it is and comes up there instead of floating over.
     */
    private boolean stranded(Crawler crawler, long first) {
        long at = VoxelPos.containing(crawler.position());
        int far = Math.max(Math.abs(VoxelPos.x(first) - VoxelPos.x(at)), Math.max(
                Math.abs(VoxelPos.y(first) - VoxelPos.y(at)), Math.abs(VoxelPos.z(first) - VoxelPos.z(at))));
        return !crawler.diving() && far > nearReach();
    }

    /** The far end of the dive the crawler is in, if that dive is still an edge of the graph; else NO_NODE. */
    private long diveExit(Crawler crawler) {
        trackDive(crawler);
        long exit = diveTo;
        if (exit == SurfaceGraph.NO_NODE) {
            return SurfaceGraph.NO_NODE;
        }
        boolean[] found = {false};
        graph.forEachEdge(diveFrom, (to, length, dive) -> found[0] |= dive && to == exit);
        return found[0] ? exit : SurfaceGraph.NO_NODE;
    }

    /**
     * Notes the dive edge the crawler is on ({@link #diveFrom} to {@link #diveTo}; NO_NODE when not diving). A route
     * taken over mid-dive starts at the dive's far end, reached by a lead-in from inside the rock that has no node of
     * its own: the edge seen before still describes that crossing. Called after every move of the crawler.
     */
    private void trackDive(Crawler crawler) {
        if (!crawler.diving()) {
            diveFrom = diveTo = SurfaceGraph.NO_NODE;
            return;
        }
        PathSpline spline = crawler.spline();
        Path path = spline.path();
        int edge = spline.segment(crawler.progress());
        if (edge >= 0) {
            diveFrom = path.node(edge);
            diveTo = path.node(edge + 1);
        } else if (path.node(0) != diveTo) {
            diveFrom = diveTo = SurfaceGraph.NO_NODE; // a lead-in into a dive not seen before (stopped right in it)
        }
    }

    /** Whether a changed box lies within {@value #REPLAN_DISTANCE} of the tracked dive (see {@link #trackDive}). */
    private boolean nearTrackedDive(List<WorldTerrain.Box> changes) {
        if (diveTo == SurfaceGraph.NO_NODE) {
            return false;
        }
        for (WorldTerrain.Box change : changes) {
            if (change.near(diveFrom, diveTo, REPLAN_DISTANCE)) {
                return true;
            }
        }
        return false;
    }

    private long snapNode(int x, int y, int z) {
        if (graph.isNode(x, y, z)) {
            return VoxelPos.pack(x, y, z);
        }
        if (cache.isOpen(x, y, z)) {
            for (int below = y - 1; below >= y - SNAP_DEPTH; below--) {
                if (cache.isSolid(x, below, z)) {
                    if (graph.isNode(x, below, z)) {
                        return VoxelPos.pack(x, below, z);
                    }
                    y = below;
                    break;
                }
            }
        }
        // Down a pillar too narrow for nodes (movement.minGroundWidth) to where it stands: a node beside its foot.
        int foot = y;
        while (foot > y - SNAP_DEPTH && cache.isSolid(x, foot, z) && !graph.isNode(x, foot, z)
                && Surface.isSurface(cache, x, foot, z)) {
            foot--;
        }
        long node = graph.nearestNode(Vec3.voxelCenter(x, foot, z), SNAP_RADIUS);
        return node == SurfaceGraph.NO_NODE && graph.cavesOnly() ? caveUnder(x, foot, z) : node;
    }

    /**
     * {@code movement.cavesOnly}: a point up in the sky's light (a player heard on the surface) goes to the cave
     * under it: down through the rock, at most {@value #CAVE_SNAP_DEPTH} blocks, to the first open voxel, and to the
     * node at its floor or the nearest within {@value #SNAP_RADIUS}; NO_NODE if none.
     */
    private long caveUnder(int x, int y, int z) {
        for (int below = y - 1; below >= y - CAVE_SNAP_DEPTH; below--) {
            if (!cache.isOpen(x, below, z)) {
                continue;
            }
            int floor = below - 1;
            while (floor > below - SNAP_DEPTH && cache.isOpen(x, floor, z)) {
                floor--;
            }
            return graph.isNode(x, floor, z) ? VoxelPos.pack(x, floor, z)
                    : graph.nearestNode(Vec3.voxelCenter(x, floor, z), SNAP_RADIUS);
        }
        return SurfaceGraph.NO_NODE;
    }

    /** {@link #caveUnder}: how far down it looks for a cave. */
    static final int CAVE_SNAP_DEPTH = 32;

    /**
     * Moves the entity at once to the centre of {@code node}, standing, with the surface normal there: it comes up out
     * of the ground there ({@link Perch}: its bump was down while it built). The clients see its bump, still down, go
     * across.
     */
    void relocate(TremorEntity entity, long node) {
        forget(entity);
        int x = VoxelPos.x(node), y = VoxelPos.y(node), z = VoxelPos.z(node);
        entity.crawler().setPosition(VoxelPos.center(node), graph.normal(x, y, z));
        diveFrom = diveTo = SurfaceGraph.NO_NODE;
        data.setDirty();
        syncDue = true;
    }

    /** A new instance number for something drawn as a bump of its own. */
    int newInstance() {
        return data.newInstance();
    }

    Crawler.NormalSource normals() {
        return normals;
    }

    /**
     * A listener's signal reached the entity ({@link Listeners}): it hears {@code source} as a sound {@code perceived}
     * loud, {@code bonus} more anger on top (its own listener calls it: it wakes), the brain goes there; from
     * {@code player} if they made it (null: a thing that landed).
     */
    void relay(Vec3 source, net.minecraft.world.entity.player.Player player, double perceived, double bonus,
               String event) {
        TremorEntity entity = this.entity;
        if (entity == null || error != null || paused) {
            return;
        }
        double reluctance = NaturalSpawner.reluctance(level, entity, source.y()); // young: reluctant to climb
        perceived *= reluctance;
        bonus *= reluctance;
        long now = level.getGameTime();
        entity.setLastHeard(new TremorEntity.Heard(source, now, perceived, event));
        data.setDirty();
        mind(entity).heard(source, perceived, bonus + perceived * Difficulty.current().anger(
                TremorConfig.COMMON.angerPerLoudness.getAsDouble()), player == null && "echo".equals(event));
        if (player != null) {
            heardPlayer(player, source);
        }
    }

    /**
     * A player's echo came back to it ({@link Echo}): heard as a relayed sound, and it is sure of the place whatever
     * else it remembers, so it goes there (the user: after the knock it did not always come).
     */
    void echoed(Vec3 source, net.minecraft.world.entity.player.Player player, double perceived, double bonus) {
        relay(source, player, perceived, bonus, "echo");
        TremorEntity entity = this.entity;
        if (entity != null && error == null && !paused && !entity.leaving() && !entity.absorbed()) {
            mind(entity).knew(source);
        }
    }

    /**
     * The entity is sent to hunt at {@code at} ({@link Police}: combing near its huge one, answering a sleuth): it knows
     * to go there at once, {@code bonus} more anger, {@code player} the one it is after if known. What it heard last
     * stays as it was.
     */
    void huntAt(Vec3 at, net.minecraft.world.entity.player.Player player, double bonus) {
        huntAt(at, player == null ? null : player.getUUID(), bonus);
    }

    /** {@link #huntAt(Vec3, net.minecraft.world.entity.player.Player, double)} for a player known by id ({@link Packs}). */
    void huntAt(Vec3 at, UUID player, double bonus) {
        TremorEntity entity = this.entity;
        if (entity == null || error != null || paused || entity.leaving() || entity.absorbed()) {
            return;
        }
        if (bonus > 0) {
            mind(entity).setAnger(entity.anger() + bonus);
        }
        mind(entity).knew(at);
        if (player != null) {
            mind(entity).heardPlayer(player, at, level.getGameTime());
        }
    }

    /** {@code player} made a sound at {@code at} that the entity heard. */
    public void heardPlayer(net.minecraft.world.entity.player.Player player, Vec3 at) {
        TremorEntity entity = this.entity;
        if (entity != null) {
            mind(entity).heardPlayer(player.getUUID(), at, level.getGameTime());
        }
    }

    private Vec3 normalAt(Vec3 position) {
        long node = graph.nearestNode(position, NODE_RADIUS);
        return node == SurfaceGraph.NO_NODE ? Vec3.ZERO
                : graph.normal(VoxelPos.x(node), VoxelPos.y(node), VoxelPos.z(node));
    }

    /**
     * The shared terrain was all forgotten (its safety net for changes no event reported), or this runtime missed a
     * tick of it: the graph goes too, and an active route (or a running search) is planned again on the fresh terrain.
     */
    private void resetGraph() {
        graph.clear();
        pursuit.forgetFailure(); // the safety net for changes no event reported
        requestReplan();
    }

    /** The terrain changed in {@code changes} (boxes): the graph forgets what depended on them, the route is checked. */
    private void applyChanges(List<WorldTerrain.Box> changes) {
        if (changes.isEmpty()) {
            return;
        }
        pursuit.forgetFailure(); // a way to an unreachable sound may have opened
        if (changes.size() > MASS_CHANGE) {
            graph.clear();
        } else {
            for (WorldTerrain.Box b : changes) {
                graph.invalidateBox(b.x0(), b.y0(), b.z0(), b.x1(), b.y1(), b.z1());
            }
        }

        if (search != null) {
            if (searchChanges.size() + changes.size() > MAX_SEARCH_CHANGES) {
                searchChangesOverflow = true;
            } else {
                searchChanges.addAll(changes);
            }
        } else if (pathActive) {
            // The rest of the route, the dive the crawler is in (also on a lead-in, which has no nodes), and a route
            // that starts once the crawler has braked.
            Crawler crawler = this.entity.crawler();
            PathSpline spline = crawler.spline();
            Path pending = crawler.pendingPath();
            if (spline != null) {
                trackDive(crawler);
                if (touches(spline.path(), spline.segment(crawler.progress()), changes) || nearTrackedDive(changes)
                        || pending != null && touches(pending, 0, changes)) {
                    replanRequested = true;
                }
            }
        }
    }

    /**
     * The route from the one of its first nodes that is nearest to {@code position}. The search started where the
     * crawler was when it began; meanwhile the crawler kept moving along its old route. The crawler keeps its motion
     * continuous ({@link Crawler#follow(Path)}), but only takes over a route that heads on within 45° of its motion:
     * one whose first nodes it has passed in the meantime heads back, so it would brake to a stop and walk back over
     * them first. Not for a route that starts at the end of the dive the crawler is in (that start is ahead of it,
     * and the crawler needs it).
     */
    private static Path skipPassed(Path path, Vec3 position) {
        int first = 0;
        double best = position.distanceSquared(path.point(0));
        for (int i = 1; i < Math.min(path.size(), SKIP_LOOKAHEAD + 1); i++) {
            double d = position.distanceSquared(path.point(i));
            if (d <= best) {
                best = d;
                first = i;
            }
        }
        if (first == 0) {
            return path;
        }
        return new Path(Arrays.copyOfRange(path.nodes(), first, path.size()),
                Arrays.copyOfRange(path.dive(), first, path.size() - 1), path.complete());
    }

    /**
     * Whether a changed box lies within {@value #REPLAN_DISTANCE} of the route from node {@code from} on: of one of
     * its nodes, or of the rock a dive passes through (the box spanned by the dive's ends; a long dive has no node in
     * its middle).
     */
    private static boolean touches(Path path, int from, List<WorldTerrain.Box> changes) {
        if (changes.isEmpty()) {
            return false;
        }
        boolean[] dive = path.dive();
        for (int i = Math.max(0, from); i < path.size(); i++) {
            long a = path.node(i);
            long b = i < dive.length && dive[i] ? path.node(i + 1) : a;
            for (WorldTerrain.Box change : changes) {
                if (change.near(a, b, REPLAN_DISTANCE)) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---- sync ----

    /**
     * The phase is sent modulo the jitter period: unbounded, it would lose its precision as a float. The spacing told
     * is the slow one from {@link #SLOW_SETTLE} on, ahead of the slow states.
     */
    private TremorStatePayload state(TremorEntity entity) {
        Crawler c = entity.crawler();
        int next = TremorConfig.COMMON.syncInterval.get();
        return new TremorStatePayload(entity.instance(), true, level.getGameTime(), c.position(), c.normal(),
                c.forward(), c.velocity(), (float) c.amplitude(), (float) TremorEntity.wrapPhase(c.phase()),
                entity.stage(), mind(entity).rippleAge(level.getGameTime()), (float) mind(entity).lurkShare(),
                leap(entity.crawler()), (float) mind(entity).stretch(), mind(entity).prey(),
                calmTicks >= SLOW_SETTLE ? Math.max(next, SLOW_INTERVAL) : next);
    }

    /**
     * The leap to tell the clients (the user's wish: a leap across a gap pours the hill over from where it leaves to
     * where it lands, rather than the bump going under and coming up on the far side): the one the crawler is in or
     * comes to within {@link #LEAP_LOOKAHEAD}, and the last one for {@link #LEAP_LINGER_TICKS} after it, while the hill
     * it left sinks away; null if none. A leap is a dive edge through open air
     * ({@link tremor.core.graph.SurfaceGraph}); one through rock stays a dive.
     */
    private TremorStatePayload.Leap leap(Crawler c) {
        long now = level.getGameTime();
        TremorStatePayload.Leap ahead = leapAhead(c);
        if (ahead != null) {
            if (leap != null && ahead.to().distanceSquared(leap.to()) < 1e-6
                    && live.isOpen((int) Math.floor(ahead.from().x()), (int) Math.floor(ahead.from().y()),
                    (int) Math.floor(ahead.from().z()))) {
                ahead = leap; // a replan in mid-air starts the dive where the crawler is: it still left from there
            }
            leap = ahead;
            leapUntil = now + LEAP_LINGER_TICKS;
        } else if (now >= leapUntil) {
            leap = null;
        }
        return leap;
    }

    /** The dive through open air the crawler is in, or comes to within {@link #LEAP_LOOKAHEAD}; null if none. */
    private TremorStatePayload.Leap leapAhead(Crawler c) {
        tremor.core.path.PathSpline spline = c.spline();
        if (spline == null) {
            return null;
        }
        double[] dive = spline.dive(c.progress());
        if (dive == null || dive[0] - c.progress() > LEAP_LOOKAHEAD) {
            return null;
        }
        // A block into the dive: past the face of the node it leaves, in the gap if it is a leap.
        Vec3 probe = spline.position(Math.min(dive[1], dive[0] + 1));
        if (!live.isOpen((int) Math.floor(probe.x()), (int) Math.floor(probe.y()), (int) Math.floor(probe.z()))) {
            return null;
        }
        Vec3 from = spline.position(dive[0]), to = spline.position(dive[1]);
        return new TremorStatePayload.Leap(from, BumpFrame.normalOr(normalAt(from), to.sub(from)), to,
                BumpFrame.normalOr(normalAt(to), from.sub(to)));
    }

    private void sendShape(TremorEntity entity) {
        sentShape = entity.shape();
        PacketDistributor.sendToPlayersInDimension(level, new TremorShapePayload(entity.instance(), sentShape));
    }

    private void sync(TremorEntity entity) {
        if (!entity.shape().equals(sentShape)) {
            sendShape(entity); // config reload, or a hill growing or shrinking to a new mass
        }
        TremorStatePayload state = state(entity);
        Vec3 p = entity.crawler().position();
        double range = TremorConfig.COMMON.syncRange.get();
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(p.x(), p.y(), p.z()) <= range * range) {
                PacketDistributor.sendToPlayer(player, state);
            }
        }
    }

    private void tell(UUID player, String message) {
        ServerPlayer receiver = player == null ? null : level.getServer().getPlayerList().getPlayer(player);
        if (receiver != null) {
            // Above the hotbar for an operator who wants it quiet (/tremor probe quiet).
            receiver.displayClientMessage(Component.literal(message), tremor.debug.DebugProbe.quiet(receiver));
        }
    }

    private static String describe(TremorEntity entity, PathSearch search, Path path) {
        int dives = 0;
        for (boolean dive : path.dive()) {
            if (dive) {
                dives++;
            }
        }
        if (path.complete()) {
            return String.format(Locale.ROOT, "Tremor #%d: path to %s, %.1f blocks, %d segments, %d dives "
                            + "(%d nodes expanded)", entity.instance(), node(search.goal()), path.length(),
                    path.size() - 1, dives, search.expanded());
        }
        return String.format(Locale.ROOT, "Tremor #%d: no full path to %s within %d nodes; heading for the closest "
                        + "point found, %s (%.1f blocks, %d dives), and planning on from there",
                entity.instance(), node(search.goal()), search.expanded(), node(path.last()), path.length(), dives);
    }

    private TremorEntity requireEntity() {
        TremorEntity entity = this.entity;
        if (entity == null) {
            throw new IllegalStateException("no tremor in " + level.dimension().location());
        }
        return entity;
    }

    private static BlockPos toBlockPos(long node) {
        return new BlockPos(VoxelPos.x(node), VoxelPos.y(node), VoxelPos.z(node));
    }

    private static String node(long node) {
        return VoxelPos.x(node) + " " + VoxelPos.y(node) + " " + VoxelPos.z(node);
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}
