package tremor.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelDataManager;
import tremor.client.ClientTremor;
import tremor.client.awakening.AwakeningGround;
import tremor.client.hollow.HollowGround;
import tremor.config.TremorConfig;
import tremor.core.VoxelView;
import tremor.core.deform.SurfaceCollector;
import tremor.core.deform.ZoneScan;
import tremor.core.deform.SurfacePoint;
import tremor.core.deform.ThinSwell;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;
import tremor.core.shape.AwakeningField;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.core.shape.BumpShape;
import tremor.core.shape.GroundField;
import tremor.core.shape.Ripple;
import tremor.core.shape.RippleParams;
import tremor.core.surface.SurfaceNormals;
import tremor.core.voxel.VoxelCache;
import tremor.world.LevelVoxelView;
import tremor.world.SurfaceLight;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Additive client-side deformation (SPEC 6.3): the world is never touched; instead copies of the affected surface
 * blocks are drawn pushed out along the surface normal, following the bump of every entity {@link ClientTremor} knows
 * of as it interpolates them (a dimension may have several; where two cover a voxel their heights add), and, while one
 * runs, the ground ripple of an ALERT freeze (SPEC 8) around it ({@link HeightField}),
 * fading with the bump ({@link Ripple#visibility}). While an Awakening runs in the real world (SPEC 9, phase 1), the
 * ground of its whole zone moves too ({@link AwakeningGround}): it breathes, rings run out from steps, a hill rises
 * under the swallowed player, and after a victory in the hollow the hill the player comes out of rises and settles;
 * its height adds to the bump's where both cover a voxel, and is drawn without the entity (sunk during the event) as
 * well. Inside the hollow (SPEC 9, phase 2) the walls and the floor around the player heave and the node's rings run
 * over them ({@link HollowGround}), drawn the same way as the ground of a zone ({@link GroundField}).
 * <p>
 * The bump's voxels are re-collected only when the bump has moved or turned noticeably (or every few ticks), over a
 * client-side {@link VoxelCache} of the level, and only as far out as the height can reach the render threshold
 * ({@link RenderReach}): a starting ripple widens the collection once, and it shrinks back once the ripple is over.
 * A big bump's collection is spread over frames, its last one drawn meanwhile ({@link #advanceCollect}).
 * The zone's voxels are scanned once over several frames and kept ({@link ZoneColumns}); each frame evaluates only
 * those in view. A voxel's block model is tesselated into {@link VertexList}s (with the real biome tint, and the light
 * and shade its block has in the ground: {@link #bakeGround}) the first time it rises above the threshold, a limited
 * number per frame, and kept, keyed by position, while the bump stays near or the zone lasts, so a moving bump only
 * bakes the voxels it newly raises; the zone's ground that will breathe is baked ahead in the spare bakes of each
 * frame. Every frame the heights are evaluated and the baked meshes are replayed at that offset, so the per-frame cost
 * is just copying vertices. A copy the camera is inside (a player in a hill risen around them, SPEC 9) is replayed
 * inside out as well ({@link VertexList#emitInside}; the blocks style only): its faces close the view in, as the copies
 * around it do, instead of letting it through to what lies beyond them, so the sky does not show through a hill that is
 * still over the player's eyes. Opaque layers are drawn after the block entities, translucent and tripwire layers in
 * their own terrain passes so that they blend correctly (and survive Fabulous graphics, which clears its translucent
 * target before the translucent terrain).
 * <p>
 * Once per game tick a running ripple and every ring also kick up a little dust of the ground along their fronts
 * ({@link #spawnDust}, {@link #spawnRingDust}), from the collected voxels, and so does a rising or settling hill from
 * its flanks ({@link #spawnHeaveDust}).
 */
public final class DeformationRenderer {
    private static final List<RenderType> OPAQUE = List.of(RenderType.solid(), RenderType.cutoutMipped(), RenderType.cutout());
    /** Re-collect the deformed voxels when the bump centre moved this far (blocks) since the last collection, */
    private static final double RECOLLECT_DISTANCE = 0.5;
    /** ... its normal turned by more than 10 degrees, */
    private static final double RECOLLECT_NORMAL_COS = Math.cos(Math.toRadians(10));
    /** ... or this many ticks passed. */
    private static final int RECOLLECT_INTERVAL = 10;
    /**
     * Added to the reach of the bump for the collection: the centre moves up to {@link #RECOLLECT_DISTANCE} and the
     * normal turns a little before the next collection.
     */
    private static final double REACH_SLACK = RECOLLECT_DISTANCE + 1;
    /**
     * The collection radius is rounded up to this step and re-collected when it grows, or shrinks by more than
     * {@link #RADIUS_SHRINK}, so a fading amplitude does not re-collect every frame.
     */
    private static final double RADIUS_STEP = 0.5;
    private static final double RADIUS_SHRINK = 1.0;
    /**
     * A bump whose collection radius is this (blocks) or more has it spread over frames ({@link #advanceCollect}): a
     * giant's takes a hundred milliseconds and more in one go, an ordinary bump's well under one; so does one widened
     * this far by its ripple's reach (an echo's ring some 33 blocks: 23-39 ms frames by a knocking thumper, the review),
     * made in time for its ring ({@link Collecting#ring}).
     */
    private static final double SPREAD_RADIUS = 20;
    /** Steps of a spread collection between two looks at the clock, and the time a frame spends on one at most. */
    private static final int COLLECT_STEP = 64;
    private static final long COLLECT_NANOS = 1_500_000;
    /** Columns baked per frame at least; the other newly raised ones wait for the next frames ({@link #BAKE_SHARE}). */
    private static final int MIN_BAKES_PER_FRAME = 48;
    /**
     * Beyond those, a frame goes on baking while its bakes have taken less than this share of the previous frame's
     * {@link #prepare}. A hill of the usual size bakes at about the fixed pace, its frames spending little else on the
     * deformation. A giant's tens of thousands of columns (shape x16: some 17 000, x32: 75 000) would take hundreds or
     * thousands of frames at it, drawn meanwhile only from the top down to the highest one still waiting, so the hill
     * stood in a wall at its foot (the benchmarks' "pot"; at x32, a tower), however far its collection reached. A frame
     * that spends that long on the deformation anyway can spare half as long again for the bakes.
     */
    private static final double BAKE_SHARE = 0.5;
    /**
     * And a frame always may go on baking for this long (ns), those of the zone ahead of time ({@link ZoneColumns#prebake})
     * a slice at a time: at a low frame rate 48 a frame fell behind the wasteland's wave, whose foot and carpet then came
     * up patch by patch when the player looked back at it.
     */
    private static final long BAKE_NANOS = 2_000_000;
    private static final int PREBAKE_SLICE = 16;
    /** Ticks between checks whether the blocks under the drawn copies changed. */
    private static final int VALIDATE_INTERVAL = 5;
    /** Ticks between re-reads of the light of the drawn copies. */
    private static final int LIGHT_INTERVAL = 20;
    /**
     * Drawn columns checked per {@link #validate} at most. A larger drawn set (an Awakening zone) is checked a slice
     * at a time, round and round, with its light re-read on every check: each column is looked at about every
     * {@link #LIGHT_INTERVAL} ticks for the default budget.
     */
    private static final int MAX_VALIDATED = 1024;
    /** Columns (baked or not) the bump has not covered for this many ticks are dropped. */
    private static final int EVICT_AGE = 100;
    private static final int EVICT_INTERVAL = 20;
    /**
     * The client gets no block change events, so cached terrain sections are re-read once they are this old (ticks).
     * Only a share of the sections in use is re-read per collection, so a resting bump does not re-read its whole
     * neighbourhood in a single frame.
     */
    private static final int SECTION_MAX_AGE = 40;
    private static final int SECTION_REFRESH_SHARE = 4;
    private static final int MIN_SECTION_REFRESH = 2;
    /** Sections the refresh lost track of (if any) are dropped after this many ticks. */
    private static final int SECTION_EXPIRE = 400;
    /** How far a copy sliding out of a swelling is nudged across its ray at most (blocks, {@link #emitSlid}). */
    private static final double SLIDE_NUDGE = 0.04;
    /** The widest a bridge of a leap is looked for round its line (its largest radius, blocks). */
    private static final double BRIDGE_MAX_RADIUS = 2.0;
    /** How much thinner a bridge is in its middle (a share of its thickness). */
    private static final double BRIDGE_NECK = 0.3;
    /** The ground a ripple runs over ({@link #scanRing}): this far up and down from its centre (blocks). */
    static final int RING_HEIGHT = 6;
    /** Its centre this far out in front of the surface, in the open. */
    static final double RING_LIFT = 0.6;
    /**
     * A surface facing the plane of its rings this much at least (the cosine) moves with it: every face but those
     * turned away from it. A ring on the ground climbs the walls rising from it, one on a wall runs down onto the floor
     * at its foot and over the tops of a wall of steps (the user); their distance in space makes it arcs there
     * ({@link HeightField#ringDistance}).
     */
    static final double RING_FACING = -0.1;
    /** The same ripple: its start within this many ticks. */
    static final double RING_SAME_TICKS = 2;
    /** Scan steps between two looks at the clock, and the time a frame spends on the scan at most. */
    static final int RING_STEP = 64;
    static final long RING_NANOS = 1_500_000;
    private static final double TICKS_PER_SECOND = 20;
    /** How far from the hill of an Awakening a thin structure under it is taken in (blocks). */
    private static final double ZONE_SWELL_RADIUS = 6;
    /** Surface and normal estimation (SPEC 6.2) read up to this many voxels beyond the collected ones. */
    private static final int NORMAL_REACH = 2;
    /** What a voxel is for the surface ({@link #surface}): not loaded, ground, open. */
    private static final int UNKNOWN = 0, GROUND = 1, OPEN = 2;
    /**
     * Constant depth bias of the copies, so they win against the original block's faces they exactly overlap. No
     * slope factor: that would also push faces seen edge-on (the shared sides of neighbouring copies) through the
     * surface in front of them.
     */
    private static final float POLYGON_OFFSET_FACTOR = 0f;
    private static final float POLYGON_OFFSET_UNITS = -4f;
    /**
     * Ripple dust starts this far out of the open face, so that the particle's box does not begin inside the block (as
     * vanilla's running dust starts 0.1 above the feet).
     */
    private static final double DUST_CLEARANCE = 0.1;
    /**
     * Velocity along the surface normal handed to a dust particle. A particle turns what it is handed into a small
     * random speed (the Particle constructor adds noise of up to 0.4 per axis, then rescales) and so keeps roughly its
     * direction only; vanilla's running dust hands 1.5 upward the same way.
     */
    private static final double DUST_LAUNCH = 1.5;
    private static final Comparator<Column> NEAREST_FIRST = Comparator.comparingDouble(c -> c.distanceSq);
    private static final Comparator<Column> HIGHEST_FIRST = Comparator.comparingDouble(c -> -c.h);

    /**
     * Source of the terrain cache: the level read through a {@link LevelVoxelView} that is replaced for every pass,
     * because a view keeps the last chunk it touched, which a later pass must not read after the chunk was unloaded
     * or re-sent.
     */
    private static final class LevelSource implements VoxelView {
        private LevelVoxelView view;

        LevelVoxelView begin(ClientLevel level) {
            view = new LevelVoxelView(level);
            return view;
        }

        void clear() {
            view = null;
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            return view.isSolid(x, y, z);
        }

        @Override
        public boolean isKnown(int x, int y, int z) {
            return view.isKnown(x, y, z);
        }

        @Override
        public float conductivity(int x, int y, int z) {
            return view.conductivity(x, y, z);
        }

        @Override
        public boolean isProtected(int x, int y, int z) {
            return view.isProtected(x, y, z);
        }
    }

    /** Columns (baked or not yet) by packed position, reused across collections, the bump's and the zone's alike. */
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Column> columns =
            new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    /**
     * The cells a thin structure swells into under the hill of an Awakening ({@link ThinSwell},
     * {@link GroundField#swellCenter}), and the voxels of that structure, which the zone leaves where they are; none
     * while the ground there is not thin.
     */
    private static final List<Column> zoneFills = new ArrayList<>();
    /** The cells of the bridge of each entity's leap, by instance, and the bridges drawn this frame. */
    private static final Map<Integer, BridgeCells> bridgeCells = new HashMap<>();
    private static final List<BridgeFrame> frameBridges = new ArrayList<>();

    /**
     * The open cells round the line of a leap ({@link ClientTremor.Bridge}): where along it, how far from it, and the
     * way out from it; and the line's direction and length.
     */
    private static final class BridgeCells {
        Vec3 from;
        Vec3 to;
        Vec3 axis = Vec3.UNIT_Y;
        double length;
        final List<Column> cells = new ArrayList<>();
        double[] along = new double[0];
        double[] off = new double[0];
        Vec3[] out = new Vec3[0];
    }

    /** A bridge to draw this frame: its cells, and the bridge as it is now. */
    private record BridgeFrame(BridgeCells cells, ClientTremor.Bridge bridge, double time) {
    }
    private static Set<Long> zoneThin = Set.of();
    /** Where and when they were last looked for, and whether the terrain changed since. */
    private static Vec3 zoneSwellAt;
    private static long zoneSwellTick;
    private static boolean zoneSwellStale;
    /** The bump of each entity known to the client, by its instance: its collection. */
    private static final Map<Integer, Bump> bumps = new HashMap<>();
    /** This frame's bumps with something to draw, nearest first; a column's {@link Column#bumps} bits are their places. */
    private static final List<Bump> frameBumps = new ArrayList<>();
    /** Bumps drawn at once at most (the bits of {@link Column#bumps}). */
    private static final int MAX_BUMPS = 64;
    /** This frame's columns with a height: the bump's, then the zone's in view not already among them. */
    private static final List<Column> frameColumns = new ArrayList<>();
    /** This frame's columns with a visible height that are not baked yet, then those baked ahead. */
    private static final List<Column> pending = new ArrayList<>();
    /** This frame's baked columns with a visible height, within budget. */
    private static final List<Column> drawn = new ArrayList<>();
    /** Columns on the front of a ripple, gathered for the dust and emptied again by {@link #kickUpDust}. */
    private static final List<Column> dustFront = new ArrayList<>();
    /** Terrain sections in use by packed section position, with the tick they were last (re)read. */
    private static final Map<Long, Long> sectionReads = new HashMap<>();
    private static final ProbeLevel probe = new ProbeLevel();
    private static final RandomSource random = RandomSource.create();
    private static final LevelSource source = new LevelSource();
    private static final VoxelCache voxels = new VoxelCache(source);
    private static final ZoneColumns zone = new ZoneColumns(voxels, DeformationRenderer::column,
            DeformationRenderer::chunkLoaded);
    private static MultiBufferSource.BufferSource buffers;

    private static ClientLevel boundLevel;
    private static boolean modelsChanged;
    /** An east face's shading the copies were baked with; NaN before the first frame. */
    private static float bakedShade = Float.NaN;
    private static long nextValidateTick;
    private static long nextLightTick;
    /** Where the next {@link #validate} of a large drawn set starts. */
    private static int validateCursor;
    private static long nextEvictTick;
    /** Game time of the last dust. */
    private static long dustTick = Long.MIN_VALUE;

    // per-frame state, prepared in the first pass and reused by the translucent passes of the same frame
    private static boolean frameReady;
    /** The layers any column drawn this frame has something in ({@link Column#layers}). */
    private static int frameLayers;
    /** The box (least and most block, inclusive) of the columns drawn this frame: a block outside it has no copy. */
    private static int drawnMinX, drawnMinY, drawnMinZ, drawnMaxX = -1, drawnMaxY = -1, drawnMaxZ = -1;

    /** Whether block (x, y, z) lies outside the box of the blocks this frame's copies show ({@link #copy}, {@link #seams}). */
    private static boolean outsideDrawn(int x, int y, int z) {
        return x < drawnMinX || x > drawnMaxX || y < drawnMinY || y > drawnMaxY || z < drawnMinZ || z > drawnMaxZ;
    }
    /** Number of the frame, for {@link Column#stamp}. */
    private static int frameStamp;
    /** Copies grow by their {@link Column#grow} out to this far from the camera, and in proportion beyond (blocks). */
    static final float GROW_DISTANCE = 16;
    /** Game time the ground was last drawn ({@link #groundShown}). */
    private static long groundShownAt = Long.MIN_VALUE / 2;
    private static boolean frameWarp;
    /** This frame's ground if it is a hill swallowing a player, its copies drawn whole ({@link #draw}); else null. */
    private static AwakeningField frameSwallowing;
    /**
     * Whether this frame's ground is the wasteland's wave ({@link tremor.core.shape.FrontField}): a wall tens of blocks
     * high, whose columns are drawn only where they can be seen and dark under their skin ({@link #wallShade}).
     */
    private static boolean frameWall;
    /**
     * The look of the wall (the owner compares them): its own ground all through, or a crust of ground
     * {@code CRUST_MIN..CRUST_MAX} copies thick (by a hash of the column) over a body of the creature's oil, with a
     * rare fleck of ground in it (FLECK of the copies, by a hash of the column and the copy's index from the top, so
     * the crust rides on the surface as the column rises).
     */
    private static final int CRUST_MIN = 1, CRUST_MAX = 4;
    private static final double FLECK = 0.03;
    private static boolean frameOil, frameChaos;
    /** This frame's wave of the wasteland, or null: its sleeping hills change their blocks at their own pace. */
    private static tremor.core.shape.FrontField frameFront;
    private static int frameChaosTicks;
    private static long frameTick;
    /**
     * The chaos look's pool: the game's solid full-cube blocks with a plain model and no biome tint, each baked once
     * (solid layer, full daylight: the wasteland's plain is lit evenly) so that a copy changing its block only picks
     * another ready mesh; null until first needed, empty if none was found.
     */
    private static List<VertexList> chaosPool;
    /**
     * Copies the wall may draw in a frame at most: only the ones that can be seen count ({@link #markWall},
     * {@link #hideWall}), but a wall across the whole horizon and tens high still needs many more than the Awakening's
     * bound: up to some 19 000 from the ground, where its face hides the rest, and over 30 000 from high above, where
     * nothing is hidden. At 16 000, with the hidden ones counted too, the budget cut it down to a mound 100 blocks
     * across, its nearest part, however wide it stood.
     */
    private static final int WALL_BUDGET = 40000;
    /**
     * Copies a frame may draw at least while a multitude of hills or a hill of great mass is in view (the shards'
     * ritual): two dozen hills take some 2500 copies and the huge one of mass 25 several thousand, against the 1500
     * of {@code render.maxDeformedBlocks}, a bound made for one hill. Cut to that, the farthest hills' columns came and
     * went frame by frame as the nearer ones moved (hundreds of pops in a run), and the huge one was drawn only as far
     * as the bound reached from the camera: its low near skirt without its high middle.
     */
    private static final int CROWD_BUDGET = 12000;
    /** This many bumps in view or more are a multitude ({@link #CROWD_BUDGET}); so is any torn one. */
    private static final int CROWD_BUMPS = 8;

    /** Whether this frame's bumps are a multitude, or one of them is torn (a hill of great mass). */
    private static boolean crowd() {
        if (frameBumps.size() >= CROWD_BUMPS) {
            return true;
        }
        for (int b = 0; b < frameBumps.size(); b++) {
            if (frameBumps.get(b).field.params().ragged() > 0) {
                return true;
            }
        }
        return false;
    }

    /** Distance from the camera at which the budget cut an Awakening's ground off ({@link RenderBudget}); NaN: none. */

    private static double frameCut = Double.NaN;
    private static double camX, camY, camZ;
    /**
     * How the shading of a face changes when it is turned inside out ({@link VertexList#emitInside}), by the
     * {@link Direction} ordinal of its outward normal: the level's shade of the opposite direction over its own (a
     * floor seen from inside a copy as bright as a top, its ceiling as dark as a bottom). Set every frame.
     */
    private static final float[] insideShade = new float[Direction.values().length];
    private static int frameCopies;
    private static int frameVertices;
    private static long pendingNanos;
    /** How long the last {@link #prepare} took, its bakes included ({@link #BAKE_SHARE}). */
    private static long prepareNanos;

    /** The voxels one entity's bump may raise, as last collected, and where and when they were. */
    private static final class Bump {
        /** Columns of the last collection. */
        List<Column> active = new ArrayList<>();
        boolean collected;
        boolean recollect;
        /** The next collection while it is spread over frames ({@link #advanceCollect}); null if none. */
        Collecting collecting;
        double collectX, collectY, collectZ;
        Vec3 collectNormal = Vec3.UNIT_Y;
        double collectRadius;
        long collectTick;
        /** This frame's height field; null while it draws nothing. */
        HeightField field;
        /**
         * The cells a thin structure under the entity swells into ({@link ThinSwell}), by cell: those of the last
         * collection, growing, and those before it still going down (the user: on a walkway of a few blocks the
         * swelling popped in and out), all in {@link #active} too.
         */
        final Map<Long, Column> fills = new HashMap<>();
        /** The normal it is drawn along, as of game time {@link #normalAt} ({@link #drawn}); null at first. */
        Vec3 normal;
        double normalAt = Double.NaN;
        /** The way a big bump is drawn heading, kept while its own all but vanishes in its plane; null at first. */
        Vec3 heading;
        /** Tests only (the pops' report): its middle and heading as drawn in the frame before; null at first. */
        Vec3 shownCenter, shownForward;
        /**
         * How far off its plane ground is still its own this frame (blocks): {@link BumpShape#PLANE} for a bump of
         * the default height, its full height for a big one ({@link #bump}).
         */
        double free = BumpShape.PLANE;
        /**
         * Those of its columns that go its way and stand on ground its plane runs through
         * ({@link SurfaceCollector#seesPlane}), as of its last collection: they rise as on the plane as far off it as
         * {@link #free}. And those it dropped, while they go down ({@link #leaving}).
         */
        final Set<Column> level = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        final Set<Column> leavingLevel = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        /**
         * Those of its columns that are the side of a step of its own ground, with the top and the foot of that step
         * ({@link SurfaceCollector#step}), as of its last collection: they ride up with it and do not come out
         * ({@link #carried}).
         */
        final Map<Column, double[]> risers = new java.util.IdentityHashMap<>();
        /**
         * The way the ground faces at the scale of a big bump ({@link #wide}), as found for its centre {@link #wideAt},
         * its own normal {@link #wideOwn} and the radius {@link #wideRadius} at tick {@link #wideTick}; null at first.
         */
        Vec3 wide, wideAt, wideOwn;
        double wideRadius;
        long wideTick;
        /**
         * Columns new to its collection and not judged yet ({@link #coming}): one that is already at a height when
         * it is first drawn comes up from nothing.
         */
        final Set<Column> fresh = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        /** Columns coming up to their height: the share of it each is at; whatever is not here stands whole. */
        final Map<Column, double[]> rising = new java.util.IdentityHashMap<>();
        /**
         * Columns its collection dropped while they stood raised, going down, with the share each is still at: the
         * ground round it became a bridge, which raises its tops alone, or it turned from on a floor one block thick
         * to under it and every column goes the other way. They went all at once (the user: harsh changes on rough
         * ground).
         */
        final Map<Column, double[]> leaving = new java.util.IdentityHashMap<>();
        /**
         * Columns whose standing to it its latest collection changed ({@link #level}, {@link #risers}: told anew each
         * time from where it is then), each with the share of the way it has come (from the height it stood at to the
         * one it has now) and how far apart the two were then. A torn hill going down into a trench, its plane tilted
         * some thirty degrees, had a row of them jump a block and a half in one frame at a collection (the escapes).
         */
        final Map<Column, double[]> settling = new java.util.IdentityHashMap<>();
        /**
         * How far the ground it stands on runs along its length, as of its last collection ({@link #room}), and the
         * share of its height it is drawn at for want of room ({@link #cramped}), as of game time {@link #crampAt}.
         */
        double room = Double.POSITIVE_INFINITY;
        double cramp = 1;
        double crampAt = Double.NaN;
        /** Game time of the frame its columns' shares were last moved on; NaN at first. */
        double fadeAt = Double.NaN;
        /** How far they move this frame (a share of the way up or down). */
        double fadeStep;
        /** Voxels of {@link #active}, to keep the ring's columns apart from them. */
        it.unimi.dsi.fastutil.longs.LongOpenHashSet activeKeys = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        /**
         * The ground its running ripple runs over ({@link #scanRing}): every surface connected through the open
         * space to its centre within the ripple's reach and facing the plane of its rings, scanned a little at a
         * time from the middle out; null while no ripple runs.
         */
        ZoneScan ring;
        double ringStart = Double.NaN;
        /** The frame its ripple went out from: the ring stays there while the bump moves on. */
        BumpFrame ringFrame;
        Vec3 ringNormal = Vec3.UNIT_Y;
        int ringTaken;
        final List<Column> ringColumns = new ArrayList<>();
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet ringKeys = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        /**
         * The traps' columns within its reach ({@link #traps}), by the node's place: {@link HeightField#clear}'s five
         * numbers each, the last eased; looked for once a tick ({@link #trapsTick}, none yet: {@link Long#MIN_VALUE}),
         * and laid out for its field ({@link #keep}, null for none).
         */
        final Map<Long, double[]> traps = new HashMap<>();
        long trapsTick = Long.MIN_VALUE;
        double[] keep;
    }

    /**
     * A big bump's collection being made over frames ({@link #advanceCollect}): its scan, the sorting of what that
     * finds ({@link ThinSwell.Sort}), then the columns of what is kept, made into the bump's next {@link Bump#active}
     * and {@link Bump#activeKeys} apart from the drawn ones, which they replace at once when complete.
     */
    private static final class Collecting {
        final SurfaceCollector.Scan scan;
        final ThinSwell.Sort sort;
        /** Where the bump was when it started, and how far out it looks. */
        final BumpFrame frame;
        final double radius;
        /** Points of the scan sorted so far; of the points kept, those made into columns so far. */
        int sorted, built;
        /** What the sorting kept, once the scan is complete; null until then. */
        ThinSwell.Result thin;
        /**
         * Spread only for its ripple's reach: it is made whole in the frame the ring's front comes near the edge of what
         * the last collection holds, if it is not through by then, so the ring is drawn as it was made at once.
         */
        boolean ring;
        final List<Column> active = new ArrayList<>();
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet activeKeys = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

        Collecting(SurfaceCollector.Scan scan, ThinSwell.Sort sort, BumpFrame frame, double radius) {
            this.scan = scan;
            this.sort = sort;
            this.frame = frame;
            this.radius = radius;
        }
    }

    private DeformationRenderer() {
    }

    /**
     * The hill of tremor {@code instance} as the client draws it, for a report ({@code tremor.client.ProbeReport}):
     * its frame and shape this frame, its collection, and every column of it within {@code radius} of its centre with
     * the height drawn, the height it is heading to and why (the user: instead of screenshots, numbers to send).
     */
    public static void report(StringBuilder out, int instance, double radius, long tick) {
        Bump bump = bumps.get(instance);
        if (bump == null || bump.field == null) {
            out.append("no hill drawn for #").append(instance).append(" this frame\n");
            return;
        }
        HeightField field = bump.field;
        BumpFrame frame = field.frame();
        BumpParams p = field.params();
        Vec3 c = frame.center(), n = frame.normal();
        out.append(String.format(Locale.ROOT, "frame centre %s, normal %s, forward %s%n", vec(c), vec(n),
                vec(frame.forward())));
        out.append(String.format(Locale.ROOT, "shape drawn: amplitude %.3f, sigma front %.3f back %.3f side %.3f, "
                        + "trail lag %.3f sigma %.3f depth %.3f, jitter %.3f, ripple %s%n", p.amplitude(),
                p.sigmaFront(), p.sigmaBack(), p.sigmaSide(), p.trailLag(), p.trailSigma(), p.trailDepth(), p.jitter(),
                field.ripple() == null ? "none" : String.format(Locale.ROOT, "%.3f high, %.2f s old",
                        field.ripple().amplitude(), field.rippleAge())));
        out.append(String.format(Locale.ROOT, "own ground off its plane %.2f, room %.2f, cramped to %.3f, drawn normal "
                        + "%s, wide %s, heading %s%n", bump.free, bump.room, bump.cramp,
                bump.normal == null ? "-" : vec(bump.normal), bump.wide == null ? "-" : vec(bump.wide),
                bump.heading == null ? "-" : vec(bump.heading)));
        out.append(String.format(Locale.ROOT, "collected %d ticks ago at %.2f %.2f %.2f, radius %.1f, normal %s: "
                        + "%d columns (own ground %d, step sides %d, coming up %d, going down %d, new %d, swelling "
                        + "cells %d, ring %d)%n", tick - bump.collectTick, bump.collectX, bump.collectY, bump.collectZ,
                bump.collectRadius, vec(bump.collectNormal), bump.active.size(), bump.level.size(),
                bump.risers.size(), bump.rising.size(), bump.leaving.size(), bump.fresh.size(), bump.fills.size(),
                bump.ringColumns.size()));
        out.append("columns within ").append(radius).append(" of the centre: x y z way | drawn target share | "
                + "facing sideways | flags block\n");
        out.append("  drawn: the height drawn last frame (every bump and the zone together); target: this bump's for "
                + "it now; share: how far it has come up, or is left going down; facing: kept of a face turned from "
                + "the bump; sideways: kept of a column going another way than the bump; flags: L its own ground "
                + "(as on the plane), R side of a step, S seam over it (way, reach), F swelling cell, N new, U going "
                + "down, Z also the zone, G not baked\n");
        List<Column> near = new ArrayList<>();
        int still = 0;
        for (Column col : bump.active) {
            double dx = col.cx - c.x(), dy = col.cy - c.y(), dz = col.cz - c.z();
            if (dx * dx + dy * dy + dz * dz > radius * radius) {
                continue;
            }
            // Ground that neither rises nor is marked anyhow says nothing: counted, not listed.
            boolean marked = bump.level.contains(col) || bump.risers.containsKey(col) || col.cross != null
                    || col.fill || bump.leaving.containsKey(col) || bump.rising.containsKey(col);
            double shaped = col.fill ? 0 : shape(bump, col, bump.level);
            if (!marked && col.h < BumpShape.RENDER_THRESHOLD && shaped < BumpShape.RENDER_THRESHOLD) {
                still++;
                continue;
            }
            near.add(col);
        }
        near.sort(java.util.Comparator.comparingInt((Column col) -> col.y).thenComparingInt(col -> col.z)
                .thenComparingInt(col -> col.x));
        out.append(String.format(Locale.ROOT, "  (%d more within reach do not rise and are not listed)%n", still));
        for (Column col : near) {
            double shaped = col.fill ? 0 : shape(bump, col, bump.level);
            double target = col.fill ? 0 : sideways(bump, col, shaped) * facing(col.normal, n);
            double[] up = bump.rising.get(col), down = bump.leaving.get(col);
            double share = up != null ? up[0] : down != null ? down[0] : 1;
            double side = shaped > 1e-9 ? sideways(bump, col, shaped) / shaped : 1;
            StringBuilder flags = new StringBuilder();
            if (bump.level.contains(col)) {
                flags.append('L');
            }
            if (bump.risers.containsKey(col)) {
                flags.append('R');
            }
            if (col.cross != null) {
                flags.append('S').append(col.cross.getName().charAt(0)).append(String.format(Locale.ROOT, "%.1f",
                        col.crossReach));
            }
            if (col.fill) {
                flags.append('F');
            }
            if (bump.fresh.contains(col)) {
                flags.append('N');
            }
            if (down != null) {
                flags.append('U');
            }
            if (col.inZone) {
                flags.append('Z');
            }
            if (!col.baked || !col.hasGeometry()) {
                flags.append('G');
            }
            out.append(String.format(Locale.ROOT, "%d %d %d %s | %.2f %.2f %.2f | %.2f %.2f | %s %s%n", col.x, col.y,
                    col.z, col.axis.getName(), col.h, target, share, facing(col.normal, n), side,
                    flags.length() == 0 ? "-" : flags, col.state == null ? "?"
                            : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(col.state.getBlock())
                            .getPath()));
        }
    }

    private static String vec(Vec3 v) {
        return String.format(Locale.ROOT, "%.3f %.3f %.3f", v.x(), v.y(), v.z());
    }

    /** Whether the ground under and near the creature's oil keeps still ({@link Column#dry}); a dev switch (probe dry-off). */
    public static boolean dryPools = true;

    /**
     * Where a copy standing for the block at (x, y, z) is drawn this frame: the top copy of its stack, {@code h}
     * blocks out along {@code axis} (and a seam's {@code side} blocks along {@code cross}, {@link #seams}), grown by
     * {@code grow} on every side about its middle (as {@link VertexList#emit}).
     */
    public record Copy(Direction axis, double h, float grow, Direction cross, double side) {
        public Copy(Direction axis, double h, float grow) {
            this(axis, h, grow, null, 0);
        }

        public double dx() {
            return axis.getStepX() * h + (cross == null ? 0 : cross.getStepX() * side);
        }

        public double dy() {
            return axis.getStepY() * h + (cross == null ? 0 : cross.getStepY() * side);
        }

        public double dz() {
            return axis.getStepZ() * h + (cross == null ? 0 : cross.getStepZ() * side);
        }
    }

    /**
     * The other copies showing the block at (x, y, z) this frame than the one it rides in ({@link #copy}): the seam's
     * ({@link Column#cross}), rows of copies the other way filling the corner a ledge's two faces leave as they go apart
     * (as {@code draw} lays them); and, of a block that stands still while a copy of it goes up its open side
     * ({@link Column#wraps}), the block itself, its foot seen under that copy. Paint riding the block is drawn on each
     * as on its own copy (the owners, 2026-11-27: a lair's heaving dome and the hollow's breathing walls showed them
     * bare, grey boxes and gaps in the flesh). Empty if none.
     */
    public static List<Copy> seams(int x, int y, int z) {
        if (!frameReady || frameWarp || outsideDrawn(x, y, z)) {
            return List.of();
        }
        shown();
        return seamCopies.getOrDefault(VoxelPos.pack(x, y, z), List.of());
    }

    /** This frame's {@link #seams}, and the copy each block rides in that has no column of its own drawn ({@link #copy}). */
    private static final Map<Long, List<Copy>> seamCopies = new HashMap<>();
    private static final Map<Long, Copy> wrapCopies = new HashMap<>();
    /** The frame they were worked out in: at its first question. */
    private static int shownStamp;

    /** Works out {@link #seamCopies} and {@link #wrapCopies}, once a frame: which block each copy shows ({@link Column#look}). */
    private static void shown() {
        if (shownStamp == frameStamp) {
            return;
        }
        shownStamp = frameStamp;
        seamCopies.clear();
        wrapCopies.clear();
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            int stack = (int) Math.ceil(col.h);
            if (col.fill || col.meshes.isEmpty() || wall(col) || col.cross == null && col.copies <= stack) {
                continue;
            }
            float bx = (float) (col.x - camX), by = (float) (col.y - camY), bz = (float) (col.z - camZ);
            float grow = col.grow * Math.max(1f, (float) Math.sqrt(bx * bx + by * by + bz * bz) / GROW_DISTANCE);
            Direction a = col.axis;
            for (int k = 1; col.cross != null && k <= stack; k++) {
                double off = Column.seamOff(col.h, k, col.under.isEmpty());
                double length = Column.seamLength(col.crossReach, col.h, off);
                int deep = Math.min(k, col.under.size());
                List<Copy> row = seamCopies.computeIfAbsent(VoxelPos.pack(col.x - deep * a.getStepX(),
                        col.y - deep * a.getStepY(), col.z - deep * a.getStepZ()), key -> new ArrayList<>(2));
                for (int s = 0; length - s > Column.SEAM_MIN; s++) {
                    row.add(new Copy(a, off + deep, Column.stackGrow(grow, k + s), col.cross, length - s));
                }
            }
            for (int k = stack; k < col.copies; k++) {
                int x = col.x - k * a.getStepX(), y = col.y - k * a.getStepY(), z = col.z - k * a.getStepZ();
                long key = VoxelPos.pack(x, y, z);
                Column own = columns.get(key);
                if (own == null || own.drawnStamp != frameStamp) {
                    wrapCopies.put(key, new Copy(a, col.h, Column.stackGrow(grow, k)));
                    seamCopies.computeIfAbsent(key, any -> new ArrayList<>(2)).add(new Copy(a, 0, 0));
                }
            }
        }
    }

    /**
     * How far face {@code side} of the block at (x, y, z), on its {@code copy}, stands out past each block beside it on
     * its plane this frame: {low u, high u, low v, high v} along the face's axes as
     * {@link tremor.core.shape.SwallowBlots} lays them
     * (blocks; 0 where nothing of its side shows: a neighbour as far out, or air beyond, its own face). Paint riding a
     * copy is drawn down those sides too (the owners, 2026-11-27: oil and flesh gone where blocks breathe): between it
     * and a neighbour heaved less only the copy's bare side showed.
     */
    public static float[] proud(int x, int y, int z, int side, Copy copy) {
        float[] out = new float[4];
        ClientLevel level = Minecraft.getInstance().level;
        if (copy == null || level == null) {
            return out;
        }
        int[] a = tremor.core.shape.SwallowBlots.AXIS_U[side], b = tremor.core.shape.SwallowBlots.AXIS_V[side];
        Direction face = Direction.from3DDataValue(side);
        double h = copy.dx() * face.getStepX() + copy.dy() * face.getStepY() + copy.dz() * face.getStepZ();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int e = 0; e < 4; e++) {
            int[] axis = e < 2 ? a : b;
            int sign = e % 2 == 0 ? -1 : 1, nx = x + sign * axis[0], ny = y + sign * axis[1], nz = z + sign * axis[2];
            if (!level.getBlockState(pos.set(nx, ny, nz)).isSolidRender(level, pos)) {
                continue; // air beyond: that side is a face of its own
            }
            Copy beside = copy(nx, ny, nz);
            double there = beside == null ? 0 : beside.dx() * face.getStepX() + beside.dy() * face.getStepY()
                    + beside.dz() * face.getStepZ();
            out[e] = (float) Math.max(0, h - there);
        }
        return out;
    }

    /**
     * A web's strip down a side ({@link #skirt}) reaches this far down it at most (blocks: two texels): its threads over
     * the edge and no farther. Down a side standing far out (a tick's hill out of a wall of the hollow's web) the edge's
     * texels drawn all the way down streaked the whole side (the owner, 2026-12-01: «баг наслоения иногда вот боковых
     * граней когда выдвигаются ... там баг был из-за лозы на стене»). The oil runs down them in ragged runs of
     * its own ({@link OilRide}).
     */
    public static final float SKIRT_MOST = 2 / 16f;

    /**
     * The strip of paint down side {@code e} ({@link #proud}'s order) of face {@code side} of a copy grown {@code grown}
     * about its block's middle: along that edge from {@code from} to {@code to} (of the face, 0..1), from the face's
     * plane {@code depth} blocks back, {@code lift} off the side. Into {@code at}: its corners {x, y, z} relative to the
     * block's least corner (the copy's own move left out), twice round, once each way (no side of it culled); into
     * {@code uv}: each corner's place on the face's grid (0..1) whose texel it shows, the edge's own texel down its depth.
     */
    public static void skirt(int side, int e, float from, float to, float depth, float grown, float lift, float[] at,
                             float[] uv) {
        int[] o = tremor.core.shape.SwallowBlots.ORIGIN[side], a = tremor.core.shape.SwallowBlots.AXIS_U[side];
        int[] b = tremor.core.shape.SwallowBlots.AXIS_V[side];
        Direction face = Direction.from3DDataValue(side);
        int[] axis = e < 2 ? a : b;
        int sign = e % 2 == 0 ? -1 : 1;
        float edge = e % 2 == 0 ? 0 : 1, texel = e % 2 == 0 ? 0.5f / 16 : 15.5f / 16;
        for (int k = 0; k < 8; k++) {
            int j = k < 4 ? k : 7 - k; // round one way, then back the other
            float along = j == 1 || j == 2 ? to : from, back = j >= 2 ? depth : 0;
            float u = e < 2 ? edge : along, v = e < 2 ? along : edge;
            for (int i = 0; i < 3; i++) {
                float p = o[i] + a[i] * u + b[i] * v - (i == 0 ? face.getStepX() : i == 1 ? face.getStepY() : face.getStepZ()) * back;
                at[3 * k + i] = 0.5f + (p - 0.5f) * grown + sign * axis[i] * lift;
            }
            uv[2 * k] = e < 2 ? texel : along;
            uv[2 * k + 1] = e < 2 ? along : texel;
        }
    }

    /**
     * The copy the block at (x, y, z) rides in this frame, for paint lying on the ground that must ride with it (the
     * oil's stains): the top one of its own column, or the one a column over it draws of it down an open side
     * ({@link Column#wraps}); null if the block shows where it is. Valid from this renderer's {@code AFTER_BLOCK_ENTITIES} on
     * (its listener runs first there); earlier in the frame it tells the frame before's.
     */
    public static Copy copy(int x, int y, int z) {
        if (!frameReady || frameWarp) {
            return null; // shortcut: the warp style bends its copies, paint stays on the still ground; rarely used
        }
        if (outsideDrawn(x, y, z)) {
            return null; // every painter asks for every face it paints, mostly far from any copy
        }
        Column col = columns.get(VoxelPos.pack(x, y, z));
        if (col == null || col.fill || col.drawnStamp != frameStamp || col.meshes.isEmpty()) {
            shown();
            return wrapCopies.get(VoxelPos.pack(x, y, z));
        }
        float bx = (float) (x - camX), by = (float) (y - camY), bz = (float) (z - camZ);
        return new Copy(col.axis, col.h,
                col.grow * Math.max(1f, (float) Math.sqrt(bx * bx + by * by + bz * bz) / GROW_DISTANCE));
    }

    /**
     * Each block whose copy is drawn this frame (packed by {@link BlockPos#asLong}), for paint lying on the ground that
     * must ride with it, found by its blocks rather than asked of every block it lies on ({@link #copy} for where).
     */
    public static void copied(java.util.function.LongConsumer each) {
        if (!frameReady || frameWarp) {
            return;
        }
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            if (!col.fill && col.drawnStamp == frameStamp && !col.meshes.isEmpty()) {
                each.accept(BlockPos.asLong(col.x, col.y, col.z));
            }
        }
        shown();
        for (long key : wrapCopies.keySet()) {
            each.accept(BlockPos.asLong(VoxelPos.x(key), VoxelPos.y(key), VoxelPos.z(key)));
        }
    }

    /** Tests only: the copies drawn tinted red, told from the real blocks on shots ({@code tint} of an autotest). */
    public static void tintCopies(boolean on) {
        VertexList.tinted = on;
    }

    /** A column of a bump this high or more (blocks) that comes or goes between two frames popped. */
    private static final double POP_HEIGHT = 0.3;
    /** A column whose height changes by this much (blocks) between two frames, and this fast (blocks a tick), jumped. */
    private static final double JUMP_HEIGHT = 0.3, JUMP_RATE = 0.6;
    /** Columns named per frame and kind at most. */
    private static final int POPS_LISTED = 6;
    /** Told of the pops of every frame ({@link #watchPops}); null: nobody watches (any normal game). */
    private static java.util.function.Consumer<String> popWatch;
    /** The columns drawn in the frame before, and its game time. */
    private static final List<Column> shown = new ArrayList<>();
    private static double shownAt = Double.NaN;
    private static int popIns, popOuts, popJumps, popFrames;

    /**
     * Tests only (the autotest's {@code pops}): from now on {@code watch} is told, frame by frame, of the columns of a
     * bump that came or went at a height ({@value #POP_HEIGHT} blocks or more: nothing may, a copy rises out of its
     * block and sinks back into it) and of the columns of any ground whose height jumped; null ends it. Returns the
     * totals since the call before.
     */
    public static String watchPops(java.util.function.Consumer<String> watch) {
        String totals = popIns + " came at a height, " + popOuts + " went at a height, " + popJumps
                + " jumped, over " + popFrames + " frames";
        popWatch = watch;
        shown.clear();
        shownAt = Double.NaN;
        popIns = popOuts = popJumps = popFrames = 0;
        return totals;
    }

    /** Compares this frame's drawn columns with those of the frame before for {@link #watchPops}. */
    private static void lookForPops(double now) {
        double dt = now - shownAt;
        if (dt > 0 && dt < 3) {
            popFrames++;
            StringBuilder in = new StringBuilder(), out = new StringBuilder(), jumped = new StringBuilder();
            int ins = 0, outs = 0, jumps = 0;
            long theirs = 0; // the bumps that raise the columns named (their places in frameBumps)
            for (int i = 0, n = drawn.size(); i < n; i++) {
                Column col = drawn.get(i);
                if (col.shownStamp != frameStamp - 1) {
                    if (col.h >= POP_HEIGHT && col.inBump && ins++ < POPS_LISTED) {
                        describe(in, col, col.h);
                        theirs |= col.bumps;
                    }
                } else if (Math.abs(col.h - col.shownH) >= JUMP_HEIGHT && Math.abs(col.h - col.shownH) / dt >= JUMP_RATE
                        && jumps++ < POPS_LISTED) {
                    describe(jumped, col, col.h);
                    jumped.append(String.format(java.util.Locale.ROOT, " from %.2f", col.shownH));
                    if (col.inBump) {
                        theirs |= col.bumps;
                    }
                }
            }
            for (int i = 0, n = shown.size(); i < n; i++) {
                Column col = shown.get(i);
                if (col.drawnStamp != frameStamp && col.shownH >= POP_HEIGHT && col.shownBump && outs++ < POPS_LISTED) {
                    describe(out, col, col.shownH);
                }
            }
            popIns += ins;
            popOuts += outs;
            popJumps += jumps;
            if (ins + outs + jumps > 0) {
                StringBuilder about = new StringBuilder();
                // The bumps the named columns stand on (many may be drawn at once: the ritual's multitude), or with
                // none known the two nearest the camera; four at most.
                for (int b = 0, told = 0; b < frameBumps.size() && told < 4; b++) {
                    if (theirs != 0 ? (theirs >> b & 1) == 0 : b >= 2) {
                        continue;
                    }
                    told++;
                    Bump bump = frameBumps.get(b);
                    Vec3 c = bump.field.frame().center(), n = bump.field.frame().normal();
                    Vec3 f = bump.field.frame().forward();
                    // How far it moved and turned since the frame before: a step of the playback, or a turn
                    // too fast for its length, tells itself apart from a column of its own.
                    String since = bump.shownCenter == null ? "" : String.format(java.util.Locale.ROOT,
                            ", moved %.3f turned %.4f", c.distance(bump.shownCenter),
                            Math.atan2(f.cross(bump.shownForward).length(), f.dot(bump.shownForward)));
                    about.append(String.format(java.util.Locale.ROOT,
                            " | bump at %.1f %.1f %.1f normal %.2f %.2f %.2f height %.2f width %.2f ragged %.2f, %d"
                                    + " columns%s%s", c.x(), c.y(), c.z(), n.x(), n.y(), n.z(),
                            bump.field.params().amplitude(), bump.field.params().sigmaSide(),
                            bump.field.params().ragged(), bump.active.size(), since,
                            bump.collectTick == (long) Math.floor(now) ? ", collected this tick" : ""));
                }

                popWatch.accept(String.format(java.util.Locale.ROOT,
                        "POPS at %.2f (frame %.3f ticks): %d came%s; %d went%s; %d jumped%s%s",
                        now, dt, ins, in, outs, out, jumps, jumped, about));
            }
        }
        shown.clear();
        shown.addAll(drawn);
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            col.shownStamp = frameStamp;
            col.shownH = col.h;
            col.shownBump = col.inBump;
        }
        for (int b = 0, n = frameBumps.size(); b < n; b++) {
            Bump bump = frameBumps.get(b);
            bump.shownCenter = bump.field.frame().center();
            bump.shownForward = bump.field.frame().forward();
        }
        shownAt = now;
    }

    private static void describe(StringBuilder to, Column col, double h) {
        to.append(String.format(java.util.Locale.ROOT, " [%d %d %d %s %.2f%s]", col.x, col.y, col.z,
                col.axis.getName(), h, col.fill ? " fill" : ""));
    }

    /** Forgets all baked geometry, e.g. after a resource reload moved the textures around the atlas. */
    public static void invalidate() {
        modelsChanged = true;
        chaosPool = null; // baked anew when next asked for, by the Depth's creature too (which may ask first)
        WaveFar.reset(); // the far wave's blocks too
    }

    /** A probe: the copies under a shader pack drawn as creatures ({@link CopyType}) or as the ground was. */
    public static String copiesUnderPack(boolean creatures) {
        CopyType.asCreatures = creatures;
        return "probe: the copies under a pack drawn as " + (creatures ? "creatures" : "the ground");
    }

    /** A probe (measuring): the copies' and the creature's vertices written straight into the buffer, or as before. */
    public static String rawVertices(boolean on) {
        VertexList.raw = on;
        return "probe: vertices " + (on ? "written straight into the buffer" : "through the builder's own call");
    }

    /**
     * A probe (measuring): bakes the columns drawn in the last frame again, six times over each way (lit evenly as
     * before, and as the ground, {@link #bakeGround}), by turns, and says how long a bake took on average either way.
     */
    public static String benchBakes() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || drawn.isEmpty()) {
            return "probe: no copies drawn to bake";
        }
        List<Column> cols = new ArrayList<>(drawn);
        LevelVoxelView view = source.begin(level);
        boolean was = groundLight;
        long[] took = new long[2];
        for (int turn = 0; turn < 6; turn++) {
            groundLight = (turn & 1) == 1;
            long start = System.nanoTime();
            for (int round = 0; round < 2; round++) {
                for (Column col : cols) {
                    bake(level, view, col);
                }
            }
            took[turn & 1] += System.nanoTime() - start;
        }
        groundLight = was;
        for (Column col : cols) {
            bake(level, view, col);
        }
        double bakes = 6.0 * cols.size();
        return String.format(Locale.ROOT, "probe: %d columns, a bake %.2f us evenly as before, %.2f us as the ground",
                cols.size(), took[0] / 1e3 / bakes, took[1] / 1e3 / bakes);
    }

    /**
     * A probe: the wasteland's ground scanned by strips as the player runs or from scratch at every move ({@code on},
     * {@code off}); each strip checked against a scan from scratch ({@code check-on}, {@code check-off}); or the ground
     * scanned from scratch now ({@code rescan}: the frames before and after it must be the same).
     */
    public static String strips(String how) {
        switch (how) {
            case "on", "off" -> ZoneColumns.strips = how.equals("on");
            case "check-on", "check-off" -> ZoneColumns.checkStrips = how.equals("check-on");
            case "log-on", "log-off" -> ZoneColumns.logScans = how.equals("log-on");
            case "rescan" -> zone.rescanNow(Minecraft.getInstance().level == null ? 0
                    : Minecraft.getInstance().level.getGameTime());
            case "status" -> {
                return "probe: the ground drawn now came from " + zone.drawnFrom();
            }
            default -> {
                return "probe: strips on|off|check-on|check-off|log-on|log-off|rescan|status, not " + how;
            }
        }
        return "probe: the wasteland's scan strips " + how;
    }

    /** Drops everything that references the old level. */
    public static void reset() {
        groundShownAt = Long.MIN_VALUE / 2; // a new level's ground is not shown yet
        shared.clear();
        buried.clear();
        columns.clear();
        bumps.clear();
        frameBumps.clear();
        frameColumns.clear();
        pending.clear();
        drawn.clear();
        sectionReads.clear();
        voxels.clear();
        zone.clear();
        clearZoneSwell();
        bridgeCells.clear();
        frameBridges.clear();
        AwakeningGround.reset();
        HollowGround.reset();
        WaveFar.reset();
        // The Depth's creature, its tail and its oil: drawn in the Depth's level, kept past it.
        DepthRenderer.reset();
        DepthTailRenderer.reset();
        OilRenderer.reset();
        source.clear();
        boundLevel = null;
        frameReady = false;
        probe.set(null, 0, 0);
        eyeSince = Double.NaN;
        eyeShare = 0;
        eyeAt = Double.NaN;
    }

    public static void onModelBakingCompleted(ModelEvent.BakingCompleted event) {
        invalidate();
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        // 1.20.1: the camera's rotation is in the event's pose stack, not in the model-view matrix the draws use.
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.mulPoseMatrix(event.getPoseStack().last().pose());
        RenderSystem.applyModelViewMatrix();
        try {
            RenderLevelStageEvent.Stage stage = event.getStage();
            if (stage == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
                long start = System.nanoTime();
                frameReady = !hideCopies && prepare(event);
                prepareNanos = System.nanoTime() - start;
                if (frameReady) {
                    RenderStats.recordPrepare(prepareNanos);
                    RenderStats.recordColumns(zone.evaluated, drawn.size());
                    long emit = System.nanoTime();
                    for (RenderType layer : OPAQUE) {
                        draw(layer);
                    }
                    lap("emit", emit);
                    RenderStats.record(System.nanoTime() - start + pendingNanos, frameCopies, frameVertices);
                }
                pendingNanos = 0;
            } else if (frameReady && stage == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
                long start = System.nanoTime();
                draw(RenderType.translucent());
                pendingNanos += System.nanoTime() - start;
            } else if (frameReady && stage == RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS) {
                long start = System.nanoTime();
                draw(RenderType.tripwire());
                pendingNanos += System.nanoTime() - start;
            }
        } finally {
            view.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /**
     * Runs a stage's drawing with the camera's rotation on the model-view matrix the draws use, where 1.21.1 has it
     * (1.20.1 keeps it in the event's pose stack). Not for the weather's stage, which has it there already.
     */
    public static void withCamera(RenderLevelStageEvent event, java.util.function.Consumer<RenderLevelStageEvent> draw) {
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.mulPoseMatrix(event.getPoseStack().last().pose());
        RenderSystem.applyModelViewMatrix();
        try {
            draw.accept(event);
        } finally {
            view.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** Counts the time since {@code from} as the part {@code name} of the frame (a bench's breakdown); returns now. */
    private static long lap(String name, long from) {
        long now = System.nanoTime();
        RenderStats.part(name, now - from);
        return now;
    }

    /** Brings the collections and the bakes up to date and computes this frame's heights and the columns to draw. */
    private static boolean prepare(RenderLevelStageEvent event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != boundLevel) {
            reset();
            boundLevel = level;
        }
        drawn.clear();
        if (level == null) {
            return false;
        }
        // Shaders switched on or off (Iris's packs take the faces' shading away): the copies keep the shading they were
        // baked with, flat or doubled, and so does every hill that comes again where one stood (the copies are kept by
        // place). The owner, 2026-12-12: «твари у меня стали без каких либо теней»; so all bake again.
        float shade = level.getShade(Direction.EAST, true);
        if (shade != bakedShade) {
            bakedShade = shade;
            invalidate();
        }
        if (modelsChanged) {
            modelsChanged = false;
            shared.clear();
            buried.clear();
            columns.clear();
            bumps.clear();
            bridgeCells.clear();
            zone.clear();
            clearZoneSwell();
        }
        long tick = level.getGameTime();
        if (due(tick, nextEvictTick, EVICT_INTERVAL)) {
            nextEvictTick = tick + EVICT_INTERVAL;
            zone.touch(tick);
            columns.values().removeIf(col -> tick - col.lastUsed > EVICT_AGE);
        }

        float partialTick = event.getPartialTick();
        net.minecraft.world.phys.Vec3 cam = event.getCamera().getPosition();
        camX = cam.x;
        camY = cam.y;
        camZ = cam.z;
        long part = System.nanoTime();
        bumps(level, partialTick, tick);
        GroundField ground = ground(level, (double) tick + partialTick, partialTick, tick);
        // Not "ground": that names this renderer's whole stage (RenderStats#stage), which would count this twice.
        part = lap("collect", part);
        frameSwallowing = AwakeningGround.swallowing(ground);
        frameWall = ground instanceof tremor.core.shape.FrontField;
        frameFront = frameWall ? (tremor.core.shape.FrontField) ground : null;
        int look = tremor.client.wasteland.WastelandGround.state().look();
        frameOil = frameWall && look == tremor.network.TremorWastelandPayload.LOOK_OIL;
        frameChaos = frameWall && look == tremor.network.TremorWastelandPayload.LOOK_CHAOS;
        frameChaosTicks = Math.max(1, tremor.client.wasteland.WastelandGround.state().chaosTicks());
        frameTick = tick;
        if (frameChaos && chaosPool == null) {
            chaosPool = bakeChaosPool(level);
        }
        if (frameBumps.isEmpty() && ground == null && frameBridges.isEmpty()) {
            eyeSince = Double.NaN;
            eyeShare = 0;
            return false;
        }

        frameStamp++;
        frameColumns.clear();
        zone.evaluated = 0;
        double now = (double) tick + partialTick; // in doubles: a long and a float add as floats (ClientTremor)
        for (int b = 0; b < frameBumps.size(); b++) {
            Bump bump = frameBumps.get(b);
            // By the game time passed since its last frame, never backwards (the server's time packet sets the
            // client's clock back whenever it ran ahead) and no more than the whole way at once.
            bump.fadeStep = Double.isNaN(bump.fadeAt) ? 0
                    : Math.max(0, Math.min(COLUMN_FADE_TICKS, now - bump.fadeAt)) / COLUMN_FADE_TICKS;
            bump.fadeAt = now;
            if (!bump.settling.isEmpty()) {
                // The higher the hill, the farther a column may have to go: never faster than a third of a block a tick.
                double step = bump.fadeStep * Math.min(1, ROOM_FREE / Math.max(ROOM_FREE, bump.field.params().amplitude()));
                bump.settling.values().removeIf(s -> (s[0] += step) >= 1);
            }
            for (int i = 0, n = bump.active.size(); i < n; i++) {
                evaluate(bump, b, bump.active.get(i), now, false);
            }
            for (int i = 0, n = bump.ringColumns.size(); i < n; i++) {
                Column col = bump.ringColumns.get(i);
                if (!bump.activeKeys.contains(VoxelPos.pack(col.x, col.y, col.z))) {
                    evaluate(bump, b, col, now, true);
                }
            }
            for (Iterator<Map.Entry<Column, double[]>> it = bump.leaving.entrySet().iterator(); it.hasNext(); ) {
                Map.Entry<Column, double[]> entry = it.next();
                Column col = entry.getKey();
                double[] share = entry.getValue();
                share[0] -= bump.fadeStep;
                if (share[0] <= 0) {
                    it.remove();
                    bump.leavingLevel.remove(col);
                    continue;
                }
                col.lastUsed = tick;
                // As high as it would stand were it still taken (held sideways, turned from the bump), times its share.
                raise(col, b, (sideways(bump, col, shape(bump, col, bump.leavingLevel)) + settled(bump, col))
                        * facing(col.normal, bump.field.frame().normal()) * share[0]);
            }
        }
        eyeClear(now); // the bumps' heights only: an Awakening's swallow, added next, still closes over the eyes
        if (ground != null) {
            zone.evaluate(ground, event.getFrustum(), frameStamp, frameColumns, now, camX, camY, camZ);
            if (frameWall) {
                settleWayOut(level, ground, tick);
            }
            swellZone(level, ground, tick, ((double) tick + partialTick) / 20.0);
        }
        pourBridges();
        part = lap("heights", part);
        for (int i = 0, n = frameColumns.size(); i < n; i++) {
            Column col = frameColumns.get(i);
            if (!col.baked && col.h >= BumpShape.RENDER_THRESHOLD) {
                pending.add(col);
            }
        }
        bakePending(level, ground);
        part = lap("bakes", part);
        boolean bumpRipple = false;
        for (Bump bump : frameBumps) {
            bumpRipple |= bump.field.ripple() != null;
        }
        boolean rings = ground != null && !ground.rings().isEmpty();
        boolean heaves = ground != null && !ground.heaves().isEmpty();
        if ((bumpRipple || rings || heaves) && tick != dustTick && TremorConfig.CLIENT.drawDust()) {
            // Once per game tick (per frame below 20 fps); none while the game time stands still, like the ripples.
            dustTick = tick;
            for (Bump bump : frameBumps) {
                HeightField field = bump.field;
                if (field.ripple() != null) {
                    List<Column> under = new ArrayList<>(bump.active);
                    for (Column col : bump.ringColumns) {
                        if (!bump.activeKeys.contains(VoxelPos.pack(col.x, col.y, col.z))) {
                            under.add(col);
                        }
                    }
                    spawnDust(level, under, field.ringFrame(), field.ripple(), field.rippleAge());
                }
            }
            if (rings) {
                spawnRingDust(level, ground);
            }
            if (heaves) {
                spawnHeaveDust(level, ground);
            }
        }
        frameWarp = TremorConfig.CLIENT.style.get() == TremorConfig.Style.WARP;
        for (Direction direction : Direction.values()) {
            float own = level.getShade(direction, true);
            insideShade[direction.ordinal()] = own > 0 ? level.getShade(direction.getOpposite(), true) / own : 1;
        }
        int total = 0;
        BlockPos mined = minedBlock();
        for (int i = 0, n = frameColumns.size(); i < n; i++) {
            Column col = frameColumns.get(i);
            if (dryPools) {
                col.h *= col.dry; // oil lies level: no ground rises through a pool, and the hill eases down to it
            }
            if (col.h < BumpShape.RENDER_THRESHOLD) {
                continue; // the trailing depression (h < 0) needs hidden real blocks: stage 4
            }
            if (!col.baked || !col.hasGeometry()) {
                continue; // waits for its bake in a later frame, or there is nothing to draw
            }
            if (col.inZone && !col.inBump && (col.source.equals(mined)
                    || col.state != null && col.state.is(tremor.block.TremorBlocks.HEART_NODE.get()))) {
                continue; // the real block shows, with the cracks of its mining (see minedBlock)
            }
            if (col.awaited) {
                // Baked in this very frame, its height worked out before that: judged now (coming). Turned up at a
                // height, it starts from nothing: nothing of it is drawn yet, and the seam of the column over it
                // finds it down (the review: it stood a frame at its full reach).
                col.awaited = false;
                boolean high = col.h >= POP_HEIGHT && col.inBump && !col.inZone;
                for (int b = 0; b < frameBumps.size(); b++) {
                    Bump bump = frameBumps.get(b);
                    if (bump.fresh.remove(col) && high) {
                        bump.rising.put(col, new double[]{0});
                    }
                }
                if (high) {
                    col.h = 0;
                    continue;
                }
            }
            // From here on its height is the one it is drawn at: it starts from its block (BumpShape.shown).
            col.h = BumpShape.shown(col.h);
            if (frameChaos && col.inZone && !col.inBump && col.decoState != null
                    && col.decoState.getBlock() instanceof tremor.block.WastelandLayerBlock) {
                // A dune's layer lies on this ground: the changing copy takes its place, just over its top.
                col.h = Math.max(col.h, col.decoState.getValue(tremor.block.WastelandLayerBlock.LAYERS) / 8.0 + 0.02);
            }
            if (restCopies) {
                col.h = REST;
            }
            drawn.add(col);
            total += col.cost();
        }
        frameCut = Double.NaN;
        markWall();
        part = lap("pick", part);
        int budget = ground != null ? TremorConfig.CLIENT.awakeningBlocks()
                : TremorConfig.CLIENT.deformedBlocks();
        if (frameWall) {
            budget = Math.max(budget, TremorConfig.CLIENT.wastelandBlocks(WALL_BUDGET));
            // Counted again now that this frame's wall is marked: above, a column's count was last frame's.
            total = 0;
            for (int i = 0, n = drawn.size(); i < n; i++) {
                total += drawn.get(i).cost();
            }
        }
        if (ground instanceof tremor.core.burst.NineWaves) {
            budget = Math.max(budget, 2 * CROWD_BUDGET);
        }
        if (ground == null && crowd()) {
            budget = Math.max(budget, CROWD_BUDGET);
        }
        if (total > budget) {
            trim(budget, ground != null);
        }
        part = lap("trim", part);
        LevelVoxelView seams = source.begin(level);
        frameLayers = 0;
        drawnMinX = drawnMinY = drawnMinZ = Integer.MAX_VALUE;
        drawnMaxX = drawnMaxY = drawnMaxZ = Integer.MIN_VALUE;
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            drawnMinX = Math.min(drawnMinX, col.x);
            drawnMinY = Math.min(drawnMinY, col.y);
            drawnMinZ = Math.min(drawnMinZ, col.z);
            drawnMaxX = Math.max(drawnMaxX, col.x);
            drawnMaxY = Math.max(drawnMaxY, col.y);
            drawnMaxZ = Math.max(drawnMaxZ, col.z);
            // The wall stands on a flat plain, its stacks covering each other's sides: no seams (they drew its own
            // ground over the body whatever the look, and cost a good part of the frame).
            col.cross = frameWarp || col.fill || frameWall && col.inZone && !col.inBump ? null : seam(seams, col, ground);
            col.drawnStamp = frameStamp;
        }
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            if (!col.fill && !wall(col)) {
                stack(level, seams, col); // once all are marked drawn: they cover each other
                // How far under its own the blocks its copies show lie (seams, copy).
                int deep = Math.max(col.copies - 1, col.cross == null ? 0 : (int) Math.ceil(col.h));
                drawnMinX = Math.min(drawnMinX, col.x - deep * Math.max(0, col.axis.getStepX()));
                drawnMinY = Math.min(drawnMinY, col.y - deep * Math.max(0, col.axis.getStepY()));
                drawnMinZ = Math.min(drawnMinZ, col.z - deep * Math.max(0, col.axis.getStepZ()));
                drawnMaxX = Math.max(drawnMaxX, col.x - deep * Math.min(0, col.axis.getStepX()));
                drawnMaxY = Math.max(drawnMaxY, col.y - deep * Math.min(0, col.axis.getStepY()));
                drawnMaxZ = Math.max(drawnMaxZ, col.z - deep * Math.min(0, col.axis.getStepZ()));
            }
            frameLayers |= col.layers;
        }
        if (frameWarp) {
            for (int i = 0, n = drawn.size(); i < n; i++) {
                if (!drawn.get(i).fill) {
                    warpCorners(drawn.get(i), ground);
                }
            }
        }
        if (due(tick, nextValidateTick, VALIDATE_INTERVAL)) {
            validate(level, tick);
        }
        validateTarget(level);
        if (popWatch != null) {
            lookForPops(now);
        }
        lap("seams", part);
        frameCopies = 0;
        frameVertices = 0;
        return !drawn.isEmpty();
    }

    /**
     * The height of {@code col} under the {@code b}-th bump of this frame, added to what other bumps raise it;
     * {@code ringOnly}: ground only the bump's ring took, beyond its own, moves with the ring alone (the user: the
     * ground around a pit a tremor was down in, the walls of the pit, rose with its hill as it sent its echo).
     */
    private static void evaluate(Bump bump, int b, Column col, double now, boolean ringOnly) {
        double h = ringOnly ? bump.field.ripple(col.cx, col.cy, col.cz)
                : col.fill ? fillCoverage(bump.field, col, rise(col, now)) : shape(bump, col, bump.level);
        if (!ringOnly && !col.fill) {
            h = (sideways(bump, col, h) + settled(bump, col)) * facing(col.normal, bump.field.frame().normal());
            h *= coming(bump, col, h);
        }
        raise(col, b, h);
    }

    /** What is still left of the jump a change of its standing would have made {@code col} ({@link Bump#settling}). */
    private static double settled(Bump bump, Column col) {
        double[] s = bump.settling.isEmpty() ? null : bump.settling.get(col);
        return s == null ? 0 : s[1] * (1 - s[0]);
    }

    /**
     * {@code col}'s standing to {@code bump} changed and would make it jump by {@code jump}: it goes the way over
     * ({@link Bump#settling}), from wherever it was on its way from a change before.
     */
    private static void unsettle(Bump bump, Column col, double jump) {
        bump.settling.put(col, new double[]{0, jump + settled(bump, col)});
    }

    /**
     * A face turned from its bump by {@link #FACE_NONE} (the cosine of the angle between its normal and the bump's)
     * or more is not raised by it, one turned by {@link #FACE_WHOLE} or less wholly, and between the two in part: a
     * wall no longer comes and goes whole as a tremor leans a little (the review: in a tunnel two blocks wide the top
     * row of the far wall left the hill 0.9 of a block high when it drifted a quarter of a block off the middle,
     * and came back as it drifted the other way). The collection takes faces turned {@link #FACE_MARGIN} farther, so
     * that one turning back toward the bump is there already when it starts to rise.
     */
    static double facing(Vec3 normal, Vec3 bumpNormal) {
        double d = normal.dot(bumpNormal);
        if (d >= FACE_WHOLE) {
            return 1;
        }
        if (d <= FACE_NONE) {
            return 0;
        }
        double t = (d - FACE_NONE) / (FACE_WHOLE - FACE_NONE);
        return t * t * (3 - 2 * t);
    }

    static final double FACE_NONE = -0.2, FACE_WHOLE = -0.05, FACE_MARGIN = 0.2;

    /**
     * A column whose blocks go another way than its bump stands (the wall beside a tremor on a floor, the face of a
     * ledge under one) goes out no farther than {@value #SIDE_REACH} of the bump's width to the side
     * ({@link BumpParams#sigmaSide}), however high the bump: a tremor is a lump under the ground, and one set tall in
     * the config came out blown up sideways as well, the wall by it out as far as it stood high (the user). A bump
     * no higher than that limit is not touched, the default one among them; of a higher one such a column takes the
     * share of its height that the limit is of the bump's, so it is the same lump made smaller (cut off at the
     * limit it came out flat, a wall moved out: the user). The corner of a ledge fills only as far as its face goes
     * ({@link #seam}), so it keeps to it too.
     */
    private static double sideways(Bump bump, Column col, double h) {
        return sideways(bump, col, h, bump.risers.get(col));
    }

    /** {@link #sideways(Bump, Column, double)} for {@code col} as the side of {@code step} (null: of none). */
    private static double sideways(Bump bump, Column col, double h, double[] step) {
        HeightField field = bump.field;
        double limit = SIDE_REACH * field.params().sigmaSide(), height = field.params().amplitude();
        if (height <= limit && step == null) {
            return h;
        }
        double side = Math.min(1, limit / height) * (1 - (step == null ? 0 : carried(bump, field.frame(), step)));
        return h * (side + (1 - side) * own(col, field.frame().normal()));
    }

    /**
     * How far the side of a step ({@link Bump#risers}) rides up with the bump instead of coming out: wholly while the
     * top and the foot of the step are both the bump's own ground ({@link Bump#free}), less over the block beyond
     * that. A big bump is whole over a step lower than itself, the floor at its foot and its top risen alike, and
     * the side between them is inside it; pushed out as well it came out under the risen top as a shelf, and the
     * corner over that filled into an even slope, the look of a wall (the user).
     */
    private static double carried(Bump bump, BumpFrame frame, double[] step) {
        Vec3 c = frame.center(), n = frame.normal();
        double top = (step[0] - c.x()) * n.x() + (step[1] - c.y()) * n.y() + (step[2] - c.z()) * n.z();
        double foot = (step[3] - c.x()) * n.x() + (step[4] - c.y()) * n.y() + (step[5] - c.z()) * n.z();
        return Math.max(0, Math.min(1, bump.free + 1 - Math.max(Math.abs(top), Math.abs(foot)))) * upright(n) * RISER_HOLD;
    }

    /**
     * How much a bump with the normal {@code n} stands on a floor or under a ceiling, for the sides of the steps of its
     * ground ({@link #carried}): wholly from {@value #UPRIGHT_FULL} (the cosine with the vertical) on, not at all up to
     * {@value #UPRIGHT_NONE}, eased between, so that it fades out before the axis it stands along turns sideways
     * (at the cosine 0.707) and the steps' sides are told along another axis.
     */
    static double upright(Vec3 n) {
        double t = Math.max(0, Math.min(1, (Math.abs(n.y()) - UPRIGHT_NONE) / (UPRIGHT_FULL - UPRIGHT_NONE)));
        return t * t * (3 - 2 * t);
    }

    static final double UPRIGHT_NONE = 0.72, UPRIGHT_FULL = 0.86;
    /**
     * How much of its coming out the side of a step under a big hill gives up ({@link #carried}): half. Wholly held it
     * stayed a flat wall under the risen top, the hill sawn off along the ledge, the corner over it never filled; let
     * out wholly it came out as a shelf, a mountain of steps (the user chose the half from films of the three).
     */
    static final double RISER_HOLD = 0.5;

    /**
     * How far {@code col} goes the way a bump with the normal {@code n} stands: 1 from {@link #SIDE_TO} (the cosine
     * between its axis and the normal) on, 0 up to {@link #SIDE_FROM}, eased between.
     */
    static double own(Column col, Vec3 n) {
        double along = col.axis.getStepX() * n.x() + col.axis.getStepY() * n.y() + col.axis.getStepZ() * n.z();
        double own = Math.max(0, Math.min(1, (along - SIDE_FROM) / (SIDE_TO - SIDE_FROM)));
        return own * own * (3 - 2 * own);
    }

    /**
     * The height the field of {@code bump} gives {@code col}: for one on its own ground ({@code level}) as on its
     * plane as far off it as that ground is its own ({@link Bump#free}), the more so the more it goes the bump's way.
     */
    private static double shape(Bump bump, Column col, Set<Column> level) {
        HeightField field = bump.field;
        if (!(bump.free > BumpShape.PLANE) || !level.contains(col)) {
            return field.at(col.cx, col.cy, col.cz);
        }
        return field.at(col.cx, col.cy, col.cz,
                BumpShape.PLANE + (bump.free - BumpShape.PLANE) * own(col, field.frame().normal()));
    }

    static final double SIDE_REACH = 1.1;
    /** A column whose way lies this near the bump's normal (the cosine) or nearer is its own, not held; below, eased. */
    static final double SIDE_FROM = 0.35, SIDE_TO = 0.8;

    /** Adds the height {@code h} the {@code b}-th bump of this frame gives {@code col} to what others give it. */
    private static void raise(Column col, int b, double h) {
        if (col.stamp != frameStamp) {
            col.stamp = frameStamp;
            col.inBump = true;
            col.inZone = false;
            col.bumps = 1L << b;
            col.h = h;
            frameColumns.add(col);
        } else {
            col.bumps |= 1L << b; // under two bumps at once: the heights add
            col.h += h;
        }
    }

    /**
     * A column of a bump that turns up at a height, or is dropped at one, comes up to it, or goes down from it, over
     * this many ticks ({@link #coming}, {@link Bump#leaving}): whatever brought it in or took it out, nothing of a
     * hill comes or goes at once (the user). One that rises out of the ground with the hill, as nearly all do, is not
     * touched. Whether a column is new to a bump is told by its collections, not by the clock: the client's game time
     * is set back by the server's whenever it ran ahead, and stands for many ticks in a stalled frame (the review).
     */
    static final double COLUMN_FADE_TICKS = 6;
    /** Tells the columns of two collections apart ({@link Column#mark}, {@link #collect}). */
    private static int marks;

    /**
     * The share of its height {@code h} a column of {@code bump}'s collection is drawn at this frame: all of it,
     * unless it was new to the collection and {@value #POP_HEIGHT} blocks high or more when it could first be drawn
     * (taken anew another way, baked late, the bump just come into view): then it rises from nothing over
     * {@value #COLUMN_FADE_TICKS} ticks. One not baked yet is not drawn: it keeps its whole height, which brings its
     * bake on, and is judged in the frame it is baked ({@link #prepare}).
     */
    private static double coming(Bump bump, Column col, double h) {
        if (!bump.fresh.isEmpty() && bump.fresh.contains(col)) {
            if (!col.baked) {
                col.awaited = true;
                return 1;
            }
            bump.fresh.remove(col);
            if (h >= POP_HEIGHT) {
                bump.rising.put(col, new double[]{0});
            }
        }
        if (bump.rising.isEmpty()) {
            return 1;
        }
        double[] share = bump.rising.get(col);
        if (share == null) {
            return 1;
        }
        share[0] += bump.fadeStep;
        if (share[0] >= 1) {
            bump.rising.remove(col);
            return 1;
        }
        return share[0];
    }

    /**
     * This frame's bumps ({@link #frameBumps}): of every entity known, the bump with the ground ripple of an ALERT
     * freeze while one runs, its voxels collected, and the mounds swallowing thrown shards ({@link
     * tremor.client.ShardMounds}); not one that has nothing high enough to draw or is too far from the camera. The
     * collections of the entities gone are dropped.
     */
    private static void bumps(ClientLevel level, float partialTick, long tick) {
        frameBumps.clear();
        List<ClientTremor.RenderState> states = new java.util.ArrayList<>(ClientTremor.renderStates(level,
                partialTick));
        states.addAll(tremor.client.ShardMounds.states(level, partialTick));
        states.addAll(tremor.client.lair.WorldLairClient.states(level, partialTick));
        states.addAll(tremor.client.hollow.WallSleepers.states(level, partialTick));
        java.util.Set<Integer> known = new java.util.HashSet<>();
        frameBridges.clear();
        for (ClientTremor.RenderState state : states) {
            known.add(state.instance());
            if (state.bridge() != null) {
                frameBridges.add(new BridgeFrame(bridgeCells(level, state.instance(), state.bridge(), tick),
                        state.bridge(), state.timeSeconds()));
            }
            if (frameBumps.size() < MAX_BUMPS) {
                Bump bump = bumps.computeIfAbsent(state.instance(), instance -> new Bump());
                bump.field = bump(level, state, bump, frameBumps.isEmpty(), tick, (double) tick + partialTick);
                if (bump.field != null) {
                    frameBumps.add(bump);
                } else {
                    bump.collecting = null; // dived or far off: collected anew where it shows again
                }
            }
        }
        bumps.keySet().retainAll(known);
        bridgeCells.keySet().retainAll(known);
    }

    /**
     * The cells of the bridge of an entity's leap: every open cell within the bridge's reach of the line from where it
     * leaves to where it lands, a copy of the ground it leaves sliding out from the line; found again when the leap
     * changes.
     */
    private static BridgeCells bridgeCells(ClientLevel level, int instance, ClientTremor.Bridge bridge, long tick) {
        BridgeCells cells = bridgeCells.computeIfAbsent(instance, i -> new BridgeCells());
        Vec3 a = bridge.from(), b = bridge.to();
        if (cells.from != null && a.distanceSquared(cells.from) < 1e-6 && b.distanceSquared(cells.to) < 1e-6) {
            for (Column col : cells.cells) {
                col.lastUsed = tick;
            }
            return cells;
        }
        cells.from = a;
        cells.to = b;
        cells.cells.clear();
        source.begin(level);
        voxels.setTime(tick);
        Vec3 ab = b.sub(a);
        double length2 = ab.lengthSquared();
        if (!(length2 <= ClientTremor.MAX_LEAP * ClientTremor.MAX_LEAP)) {
            cells.from = null; // not a leap to build a bridge for
            cells.along = new double[0];
            cells.off = new double[0];
            cells.out = new Vec3[0];
            return cells;
        }
        Vec3 dir = length2 < 1e-9 ? Vec3.UNIT_Y : ab.normalize();
        double reach = BRIDGE_MAX_RADIUS + 1;
        int r = (int) Math.ceil(reach);
        int x0 = (int) Math.floor(Math.min(a.x(), b.x())) - r, x1 = (int) Math.floor(Math.max(a.x(), b.x())) + r;
        int y0 = (int) Math.floor(Math.min(a.y(), b.y())) - r, y1 = (int) Math.floor(Math.max(a.y(), b.y())) + r;
        int z0 = (int) Math.floor(Math.min(a.z(), b.z())) - r, z1 = (int) Math.floor(Math.max(a.z(), b.z())) + r;
        BlockPos look = BlockPos.containing(a.x(), a.y(), a.z());
        List<Double> along = new ArrayList<>(), off = new ArrayList<>();
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) {
                    Vec3 q = Vec3.voxelCenter(x, y, z);
                    double t = length2 < 1e-9 ? 0 : Math.max(0, Math.min(1, q.sub(a).dot(ab) / length2));
                    Vec3 p = a.add(ab.scale(t));
                    double d = q.distance(p);
                    if (d > reach || !voxels.isOpen(x, y, z) || !voxels.isKnown(x, y, z)) {
                        continue;
                    }
                    // It slides out from the line: from the cell of the nearest point of it, or along it on the line.
                    BlockPos from = BlockPos.containing(p.x(), p.y(), p.z());
                    if (from.getX() == x && from.getY() == y && from.getZ() == z) {
                        from = BlockPos.containing(p.x() - dir.x(), p.y() - dir.y(), p.z() - dir.z());
                    }
                    cells.cells.add(fill(new ThinSwell.Fill(x, y, z, from.getX(), from.getY(), from.getZ(),
                            look.getX(), look.getY(), look.getZ(), Math.max(d, 0.5)), tick));
                    along.add(t);
                    off.add(d);
                }
            }
        }
        cells.along = along.stream().mapToDouble(Double::doubleValue).toArray();
        cells.off = off.stream().mapToDouble(Double::doubleValue).toArray();
        cells.out = new Vec3[cells.cells.size()];
        for (int i = 0; i < cells.out.length; i++) {
            cells.out[i] = cells.cells.get(i).normal; // from the line out to the cell, as the fill was made
        }
        cells.axis = dir;
        cells.length = Math.sqrt(length2);
        return cells;
    }

    /**
     * How far each cell of this frame's bridges is filled ({@link ClientTremor.Bridge}): the tongue is pushed across as
     * from a tube (a cell at its head fills as the head passes it, its copy sliding in forward), its tail moves on into
     * the far hill (a cell there empties as the tail passes it, its copy sliding on forward), and it is as thick as
     * the mass on its way, thinner in the middle like a neck (a cell held back by that slides out from the line).
     */
    private static void pourBridges() {
        for (int f = 0, nf = frameBridges.size(); f < nf; f++) {
            BridgeFrame frame = frameBridges.get(f);
            ClientTremor.Bridge bridge = frame.bridge();
            BridgeCells cells = frame.cells();
            double head = bridge.head() * cells.length, tail = bridge.tail() * cells.length;
            double thick = bridge.radius();
            Vec3 forward = cells.axis, backward = forward.negate();
            for (int i = 0, n = cells.cells.size(); i < n; i++) {
                Column col = cells.cells.get(i);
                double at = cells.along[i] * cells.length;
                double byHead = Math.max(0, Math.min(1, head - at + 0.5));
                double byTail = tail <= 0 ? 1 : Math.max(0, Math.min(1, at - tail + 0.5));
                double radius = thick * (1 - BRIDGE_NECK * Math.sin(Math.PI * cells.along[i]));
                double byThickness = Math.max(0, Math.min(1, radius - cells.off[i] + 0.5));
                double h = Math.min(byHead, Math.min(byTail, byThickness));
                // It slides the way the side that holds it back moves: forward at the head, on into the far hill at
                // the tail, out from the line as the bridge thickens.
                col.normal = byHead <= byTail && byHead <= byThickness ? forward
                        : byTail <= byThickness ? backward : cells.out[i];
                if (col.stamp == frameStamp) {
                    col.h += h;
                } else {
                    col.stamp = frameStamp;
                    col.h = h;
                    col.inBump = false;
                    col.inZone = false;
                    frameColumns.add(col);
                }
            }
        }
    }

    /**
     * The bump of {@code state} this frame, with the ground ripple of an ALERT freeze while one runs, its voxels
     * collected into {@code bump}; null if nothing of it is high enough to draw, or it is too far from the camera.
     *
     * @param nearest the entity nearest to the camera, whose centre the frame statistics follow
     */
    private static HeightField bump(ClientLevel level, ClientTremor.RenderState state, Bump bump, boolean nearest,
                                    long tick, double now) {
        boolean pulse = tremor.network.TremorStatePayload.pulse(state.instance());
        // A pulse runs over the face it struck as it is, a wall one block thick too (no bump to turn upright on it).
        BumpFrame frame = pulse ? state.frame()
                : drawn(level, bump, state.frame(), state.fullAmplitude(), tick, now);
        // To a big bump a step lower than itself is its own ground: it is whole over it, not cut within a few
        // blocks of its plane as a bump of the default height is.
        bump.free = pulse ? BumpShape.PLANE : BumpShape.PLANE
                + Math.max(0, state.fullAmplitude() - BumpShape.PLANE) * big(state.fullAmplitude());
        BumpParams params = state.params();
        RippleParams ripple = runningRipple(state.rippleAgeSeconds(),
                Ripple.visibility(params.amplitude(), state.fullAmplitude()), pulse,
                tremor.network.TremorStatePayload.call(state.instance()));
        if (ripple == null && bump.ring != null) {
            bump.ring = null;
            bump.ringFrame = null;
            bump.ringColumns.clear();
            bump.ringKeys.clear();
        }
        if (!(params.amplitude() >= BumpShape.RENDER_THRESHOLD) && ripple == null) {
            return null; // dived (or inverted), and its ripple is gone with it, or there is none
        }
        Vec3 c = frame.center();
        if (nearest) {
            RenderStats.recordCenter(c.x(), c.y(), c.z(), System.nanoTime());
        }
        double range = TremorConfig.CLIENT.deformationDistance();
        double ox = c.x() - camX, oy = c.y() - camY, oz = c.z() - camZ;
        if (ox * ox + oy * oy + oz * oz > range * range) {
            return null;
        }
        SurfaceCollector.Options options = SurfaceCollector.Options.forParams(params);
        double band = Math.max(options.normalBand(), bump.free + BAND_BEYOND);
        double radius = RenderReach.collectRadius(params, ripple, REACH_SLACK, band, RADIUS_STEP);
        if (bump.collecting == null && needsCollect(bump, frame, radius, tick)) {
            double ownRadius = RenderReach.collectRadius(params, null, REACH_SLACK, band, RADIUS_STEP);
            boolean own = ownRadius >= SPREAD_RADIUS, ring = !own && radius >= SPREAD_RADIUS;
            // A bump first drawn while its young ring runs is collected at once as far as its own reach, its ring's wide
            // collection spread from the next frame on (a ring already out past that reach: the wide one at once).
            boolean first = ring && !bump.collected && ripple != null
                    && ripple.speed() * state.rippleAgeSeconds() + RING_AHEAD < ownRadius - REACH_SLACK;
            collect(level, bump, frame, params, new SurfaceCollector.Options(first ? ownRadius : radius, band,
                    options.minNormalDot() - FACE_MARGIN), bump.collected && (own || ring), tick);
            if (bump.collecting != null) {
                bump.collecting.ring = ring;
            }
        }
        if (bump.collecting != null) {
            // The ring's front near the edge of what the last, narrower collection holds: the next one is wanted whole.
            advanceCollect(level, bump, tick, bump.collecting.ring && ripple != null
                    && bump.collectRadius < bump.collecting.radius
                    && ripple.speed() * state.rippleAgeSeconds() + RING_AHEAD >= bump.collectRadius - REACH_SLACK);
        }
        if (ripple != null) {
            scanRing(level, bump, frame, ripple, state.rippleAgeSeconds(), now, tick);
        }
        double[] cap = tremor.client.hollow.WallSleepers.cap(state.instance());
        if (!pulse && cap == null) { // a sleeper's bump is cut at its box, not cramped
            params = cramped(bump, params, now);
        }
        traps(level, bump, c, radius + HeightField.CLEAR_MOST * (1 + HeightField.CLEAR_RAGGED) + 1, tick);
        return new HeightField(params, frame, state.timeSeconds(), TremorConfig.CLIENT.drawJitter(), ripple,
                state.rippleAgeSeconds(), ripple != null ? bump.ringFrame : frame, bump.keep, cap);
    }

    /** A trap's column broken (its thumper gone) gives its ground back to a hill over this many ticks. */
    static final double TRAP_FADE_TICKS = 10;

    /**
     * Looks, once a tick, for the traps' columns within {@code reach} of {@code c} for {@code bump}'s field
     * ({@link HeightField#clear}): read from the blocks the client has (a node with a thumper on it), as on any client.
     * One found is kept clear at once; one no longer there (or out of reach) eases out.
     */
    private static void traps(ClientLevel level, Bump bump, Vec3 c, double reach, long tick) {
        if (tick == bump.trapsTick) {
            return;
        }
        double step = bump.trapsTick == Long.MIN_VALUE ? 1
                : Math.min(1, Math.max(0, tick - bump.trapsTick) / TRAP_FADE_TICKS);
        bump.trapsTick = tick;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        int x0 = (int) Math.floor(c.x() - reach) >> 4, x1 = (int) Math.floor(c.x() + reach) >> 4;
        int z0 = (int) Math.floor(c.z() - reach) >> 4, z1 = (int) Math.floor(c.z() + reach) >> 4;
        for (int cx = x0; cx <= x1; cx++) {
            for (int cz = z0; cz <= z1; cz++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (net.minecraft.world.level.block.entity.BlockEntity entity : chunk.getBlockEntities().values()) {
                    if (!(entity instanceof tremor.block.NodeBlockEntity)) {
                        continue;
                    }
                    BlockPos node = entity.getBlockPos();
                    double dx = node.getX() + 0.5 - c.x(), dz = node.getZ() + 0.5 - c.z();
                    if (dx * dx + dz * dz > reach * reach || Math.abs(node.getY() + 0.5 - c.y()) > reach
                            || !level.getBlockState(node.above()).is(tremor.block.TremorBlocks.THUMPER.get())) {
                        continue;
                    }
                    int top = node.getY() + (level.getBlockState(node.above(2))
                            .is(tremor.item.TremorItems.GEOPHONE.get()) ? 2 : 1);
                    seen.add(node.asLong());
                    double[] trap = bump.traps.get(node.asLong());
                    if (trap == null) {
                        bump.traps.put(node.asLong(), new double[]{node.getX() + 0.5, node.getZ() + 0.5, node.getY(),
                                top, 1}); // found, kept at once: the blocks are there already
                    } else {
                        trap[3] = top;
                        trap[4] = Math.min(1, trap[4] + step);
                    }
                }
            }
        }
        bump.traps.entrySet().removeIf(e -> !seen.contains((long) e.getKey()) && (e.getValue()[4] -= step) <= 0);
        if (bump.traps.isEmpty()) {
            bump.keep = null;
            return;
        }
        double[] keep = new double[bump.traps.size() * 5];
        int i = 0;
        for (double[] trap : bump.traps.values()) {
            System.arraycopy(trap, 0, keep, i, 5);
            i += 5;
        }
        bump.keep = keep;
    }

    /**
     * The ground of the hollow around the player this frame ({@link HollowGround}), or else that of the Awakening
     * ({@link AwakeningGround}), with its region scanned ({@link ZoneColumns}); null if there is none, it is too far
     * from the camera, or the first scan of its region is not complete yet.
     *
     * @param gameTime the level's game time plus the partial tick
     */
    private static GroundField ground(ClientLevel level, double gameTime, float partialTick, long tick) {
        GroundField ground = HollowGround.frame(gameTime, partialTick);
        if (ground == null) {
            ground = tremor.client.wasteland.WastelandGround.frame(gameTime, partialTick);
        }
        if (ground == null) {
            ground = AwakeningGround.frame(gameTime);
        }
        if (ground == null) {
            ground = tremor.client.awakening.ThumpRing.frame(gameTime); // a thumper's blow
        }
        if (ground == null) {
            ground = tremor.client.lair.LairHeave.frame(gameTime); // a lair's heart cave flinching as its node is taken
        }
        if (ground == null) {
            ground = BurstRenderer.ground(gameTime); // an overfull node's nine waves
        }
        if (ground == null || !nearCamera(ground)) {
            zone.release();
            return null;
        }
        source.begin(level);
        // The wasteland's way out is laid out and settles from the wave's start, its pool's bed turns to oil under one
        // sinking: the ground there is no scan's to keep (ZoneColumns#unsettled).
        var wave = tremor.client.wasteland.WastelandGround.state();
        zone.unsettled(ground instanceof tremor.core.shape.FrontField && wave.waveStart() >= 0 ? wave.holeX() : Double.NaN,
                wave.holeZ(), tremor.wasteland.WastelandScene.AREA);
        boolean ready = zone.update(ground, tick, camX, camY, camZ);
        groundShownAt = ready ? tick : groundShownAt;
        return ready ? ground : null;
    }

    /**
     * Whether the ground of an Awakening or the hollow was drawn lately (its region scanned): the victor's screen
     * stays dark until the hill they come out of shows ({@code tremor.client.ClientBlackout}).
     */
    public static boolean groundShown() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.level.getGameTime() - groundShownAt <= 2;
    }

    /** Whether the ground's region can lie within the deformation draw distance of the camera. */
    private static boolean nearCamera(GroundField ground) {
        double range = TremorConfig.CLIENT.deformationDistance();
        Vec3 c = ground.scanCenter();
        double dx = c.x() - camX, dz = c.z() - camZ, across = range + ground.scanRadius();
        return dx * dx + dz * dz <= across * across
                && Math.abs(c.y() - camY) <= range + ground.scanHeight();
    }

    /**
     * The ground ripple running at {@code ageSeconds} (NaN: none has started), as high as the client config says
     * times {@code visibility} ({@link Ripple#visibility}: it fades with the bump, so none shows around a bump hidden
     * in a dive); null if there is none, it is over, it is flat, or the client config switches it off.
     */
    private static RippleParams runningRipple(double ageSeconds, double visibility, boolean pulse, boolean call) {
        // A resonance arrow's: small; a call's: wide and slow; a frozen tremor's: the big ring of its echo (as high as
        // the config says, times its height over the default ripple's).
        RippleParams ripple = call ? RippleParams.call() : pulse ? RippleParams.pulse() : RippleParams.echo();
        if (!Ripple.active(ripple, ageSeconds) || !TremorConfig.CLIENT.ripple.get()) {
            return null;
        }
        double amplitude = TremorConfig.CLIENT.rippleAmplitude.get() * visibility * ripple.amplitude()
                / RippleParams.defaults().amplitude();
        return amplitude > 0 ? ripple.withAmplitude(amplitude) : null;
    }

    /**
     * Over budget: keeps whole columns (block + decoration together), nearest to the camera first. While an
     * Awakening is drawn ({@code soft}), the kept ground also lowers smoothly towards the distance where the budget
     * ran out ({@link RenderBudget}), and what falls below the threshold is not drawn.
     */
    private static void trim(int budget, boolean soft) {
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            double dx = col.cx - camX, dy = col.cy - camY, dz = col.cz - camZ;
            col.distanceSq = dx * dx + dy * dy + dz * dz;
        }
        sortNearestFirst();
        int used = 0, keep = 0;
        while (keep < drawn.size() && used + drawn.get(keep).cost() <= budget) {
            used += drawn.get(keep++).cost();
        }
        if (soft && keep < drawn.size()) {
            frameCut = Math.sqrt(drawn.get(keep).distanceSq);
        }
        while (drawn.size() > keep) {
            drawn.remove(drawn.size() - 1);
        }
        if (Double.isNaN(frameCut)) {
            return;
        }
        int kept = 0;
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            col.h *= RenderBudget.fade(Math.sqrt(col.distanceSq), frameCut);
            if (col.h > 0) {
                drawn.set(kept++, col);
            }
        }
        while (drawn.size() > kept) {
            drawn.remove(drawn.size() - 1);
        }
    }

    /** Low bits of a sort key that hold the column's place in {@link #drawn}: up to a million columns. */
    private static final int KEY_INDEX_BITS = 20;
    private static long[] sortKeys = new long[0];
    private static Column[] sortColumns = new Column[0];

    /**
     * Sorts {@link #drawn} nearest first, as {@code drawn.sort(NEAREST_FIRST)} does, but on primitive keys: the wall
     * draws tens of thousands of columns, and the comparator chasing each column's distance through memory cost a
     * few milliseconds a frame. A key is the distance's bits (non-negative doubles order as their bits do) with the
     * lowest ones replaced by the column's place, so equal distances keep their order, as in a stable sort;
     * distances that differ by less than a ten-billionth part may come in their old order too, which nobody sees.
     */
    private static void sortNearestFirst() {
        int n = drawn.size();
        if (n >= 1 << KEY_INDEX_BITS) {
            drawn.sort(NEAREST_FIRST);
            return;
        }
        if (sortKeys.length < n) {
            sortKeys = new long[n * 2];
            sortColumns = new Column[n * 2];
        }
        long mask = (1L << KEY_INDEX_BITS) - 1;
        for (int i = 0; i < n; i++) {
            Column col = drawn.get(i);
            sortColumns[i] = col;
            sortKeys[i] = Double.doubleToRawLongBits(col.distanceSq) & ~mask | i;
        }
        java.util.Arrays.sort(sortKeys, 0, n);
        for (int i = 0; i < n; i++) {
            drawn.set(i, sortColumns[(int) (sortKeys[i] & mask)]);
        }
        java.util.Arrays.fill(sortColumns, 0, n, null);
    }

    /** Warp style: the height at the 8 corners of the voxel, from the fields that cover it this frame. */
    private static void warpCorners(Column col, GroundField ground) {
        for (int k = 0; k < 8; k++) {
            double x = col.x + (k & 1), y = col.y + (k >> 1 & 1), z = col.z + (k >> 2 & 1);
            double h = 0;
            if (col.inBump) {
                for (int b = 0; b < frameBumps.size(); b++) {
                    if ((col.bumps & 1L << b) != 0) {
                        h += frameBumps.get(b).field.at(x, y, z);
                    }
                }
            }
            if (col.inZone) {
                h += ground.at(x, y, z);
            }
            if (!Double.isNaN(frameCut)) {
                double dx = x - camX, dy = y - camY, dz = z - camZ;
                h *= RenderBudget.fade(Math.sqrt(dx * dx + dy * dy + dz * dz), frameCut);
            }
            col.corners[k] = h;
        }
    }

    /**
     * A little dust of the ground kicked up along the front of the running {@code ripple} (SPEC 8 ALERT), so that the
     * rings read where raised copies of a block over the same block show only as thin seams: {@link RippleDust#count}
     * particles on the open faces of random collected voxels on the front circle ({@link #kickUpDust}).
     */
    private static void spawnDust(ClientLevel level, List<Column> active, BumpFrame frame, RippleParams ripple,
                                  double ageSeconds) {
        int count = RippleDust.count(ripple, ageSeconds, dustShare(), level.random.nextDouble());
        if (count == 0) {
            return;
        }
        double front = RippleDust.front(ripple, ageSeconds);
        for (int i = 0, n = active.size(); i < n; i++) {
            Column col = active.get(i);
            if (!col.fill && RippleDust.onFront(HeightField.ringDistance(frame, col.cx, col.cy, col.cz), front)) {
                dustFront.add(col);
            }
        }
        kickUpDust(level, count);
    }

    /**
     * The same dust along the fronts of the step rings of an Awakening and of the node's rings in the hollow (SPEC 9),
     * {@link RippleDust#count} particles per ring on the zone's voxels on its front sphere ({@link ZoneColumns#front}),
     * but only on the part of the front where the ground shows its rings ({@link GroundField#ringShare}: around the
     * player in the hollow) and only that part's share of them ({@link RippleDust#keep}). All the rings running at once
     * kick up no more than one ripple at its densest ({@link RippleDust#MAX_PER_TICK}) between them.
     */
    private static void spawnRingDust(ClientLevel level, GroundField ground) {
        if (ground instanceof tremor.core.shape.HollowField hollow && hollow.alongWays()) {
            return; // its fronts are no spheres: the hollow's wake kicks up the dust along them
        }
        double share = dustShare(), total = 0;
        for (AwakeningField.Ring ring : ground.rings()) {
            total += Math.min(RippleDust.rate(ring.params(), ring.ageSeconds()), RippleDust.MAX_PER_TICK);
        }
        if (total > RippleDust.MAX_PER_TICK) {
            share *= RippleDust.MAX_PER_TICK / total;
        }
        for (AwakeningField.Ring ring : ground.rings()) {
            int count = RippleDust.count(ring.params(), ring.ageSeconds(), share, level.random.nextDouble());
            if (count > 0) {
                zone.front(ring.origin(), RippleDust.front(ring.params(), ring.ageSeconds()), dustFront);
                kickUpDust(level, keepShown(level, ground, count));
            }
        }
    }

    /**
     * Drops the columns of {@link #dustFront} where the ground shows little of its rings
     * ({@link GroundField#ringShare} below {@link RippleDust#SHOWN_SHARE}) and returns the share of {@code count}
     * that falls on the rest; {@code count} as it is if every column stays.
     */
    private static int keepShown(ClientLevel level, GroundField ground, int count) {
        int total = dustFront.size(), kept = 0;
        for (int i = 0; i < total; i++) {
            Column col = dustFront.get(i);
            if (ground.ringShare(col.cx, col.cy, col.cz) >= RippleDust.SHOWN_SHARE) {
                dustFront.set(kept++, col);
            }
        }
        if (kept == total) {
            return count;
        }
        while (dustFront.size() > kept) {
            dustFront.remove(dustFront.size() - 1);
        }
        return RippleDust.keep(count, kept, total, level.random.nextDouble());
    }

    /**
     * Dust shaken off a rising or settling hill (after a victory in the hollow, SPEC 9 "Победа"):
     * {@link RippleDust#heaveCount} particles per tick on the zone's voxels within its radius
     * ({@link ZoneColumns#within}), as many as a ripple at its densest at most.
     */
    private static void spawnHeaveDust(ClientLevel level, GroundField ground) {
        double share = dustShare();
        for (GroundField.Heave heave : ground.heaves()) {
            int count = RippleDust.heaveCount(heave.speed(), heave.radius(), share, level.random.nextDouble());
            if (count > 0) {
                zone.within(heave.origin(), heave.radius(), dustFront);
                kickUpDust(level, count);
            }
        }
    }

    /** Share of the dust the particle setting allows: as with vanilla's rain splashes, half at decreased, none at minimal. */
    private static double dustShare() {
        ParticleStatus setting = Minecraft.getInstance().options.particles().get();
        return setting == ParticleStatus.ALL ? 1 : (setting == ParticleStatus.DECREASED ? 0.5 : 0);
    }

    /**
     * Spawns {@code count} dust particles on {@link #dustFront} and empties it: each a {@link ParticleTypes#BLOCK}
     * particle of the surface block (as vanilla's running and landing dust) on the open face of a random voxel of the
     * front, raised with the copy drawn over the voxel this frame, and thrown out along the surface normal. The level
     * then thins and culls them like any particle. Voxels in chunks that are no longer loaded, or whose open face got
     * covered since the collection, give no dust; no voxels on the front (it ran beyond the collection, where the
     * ripple is too low to draw), no dust.
     */
    private static void kickUpDust(ClientLevel level, int count) {
        if (dustFront.isEmpty()) {
            return;
        }
        RandomSource rand = level.random;
        LevelVoxelView view = source.begin(level);
        double out = 0.5 + DUST_CLEARANCE;
        for (int i = 0; i < count; i++) {
            Column col = dustFront.get(rand.nextInt(dustFront.size()));
            BlockState block = view.stateAt(col.x, col.y, col.z);
            BlockPos open = col.decoPos;
            if (block == null || block.getRenderShape() == RenderShape.INVISIBLE
                    || !view.isOpen(open.getX(), open.getY(), open.getZ())) {
                continue;
            }
            Direction axis = col.axis;
            double x = col.cx + axis.getStepX() * out;
            double y = col.cy + axis.getStepY() * out;
            double z = col.cz + axis.getStepZ() * out;
            double u = rand.nextDouble() - 0.5, v = rand.nextDouble() - 0.5; // anywhere on the face
            switch (axis.getAxis()) {
                case X -> {
                    y += u;
                    z += v;
                }
                case Y -> {
                    x += u;
                    z += v;
                }
                case Z -> {
                    x += u;
                    y += v;
                }
            }
            Vec3 normal = col.normal;
            double lift = col.stamp == frameStamp && col.h >= BumpShape.RENDER_THRESHOLD ? col.h : 0;
            level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, block).setPos(col.pos),
                    x + axis.getStepX() * lift, y + axis.getStepY() * lift, z + axis.getStepZ() * lift,
                    normal.x() * DUST_LAUNCH, normal.y() * DUST_LAUNCH, normal.z() * DUST_LAUNCH);
        }
        dustFront.clear();
    }

    /** Whether a periodic job scheduled for {@code next} should run (also if the game time jumped back). */
    private static boolean due(long tick, long next, int interval) {
        return tick >= next || next - tick > interval;
    }

    /**
     * A bump higher than the face it stands on is long is drawn no higher than that face is long (and never lower than
     * a tremor of the default height, which is not touched): a big tremor crossing the face of a ledge four blocks
     * high pushed its whole height out of those few blocks, a great tongue out of the wall (the user: under the
     * ground it need not go round every corner, it may cut it as a dive does). It sinks while it is cramped and
     * swells again on wide ground, over about {@value #CRAMP_TICKS} ticks, so nothing of it comes or goes at once
     * as it did in the dives that cut corners.
     */
    private static BumpParams cramped(Bump bump, BumpParams params, double now) {
        double height = params.amplitude();
        double target = height > ROOM_FREE ? Math.min(1, Math.max(ROOM_FREE, bump.room) / height) : 1;
        double dt = Double.isNaN(bump.crampAt) ? 0 : Math.max(0, Math.min(4 * CRAMP_TICKS, now - bump.crampAt));
        bump.crampAt = now;
        bump.cramp += (target - bump.cramp) * (1 - Math.exp(-dt / CRAMP_TICKS));
        return bump.cramp < 0.999 ? params.withAmplitude(height * bump.cramp) : params;
    }

    /** A bump no higher than this (blocks: the default height) is never held for want of room. */
    static final double ROOM_FREE = BumpParams.defaults().amplitude();
    static final double CRAMP_TICKS = 8;
    /** The room is looked for this many blocks each way along the bump at most, and this far to either side. */
    static final int ROOM_REACH = 8;
    static final double ROOM_ACROSS = 1.0;

    /**
     * How far the ground {@code bump} stands on runs along its length through its middle ({@link RenderReach#room}):
     * of its collected columns within {@value #ROOM_ACROSS} block of that line, those that go its own way (their axis
     * within {@link #SIDE_TO} of its normal), wherever along the normal they lie (a step down is still its ground).
     */
    private static double room(Bump bump, BumpFrame frame, double radius) {
        int reach = Math.max(1, Math.min(ROOM_REACH, (int) Math.floor(radius) - 1));
        boolean[] own = new boolean[2 * reach + 1];
        boolean any = false;
        Vec3 c = frame.center(), n = frame.normal(), f = frame.forward();
        for (int i = 0, count = bump.active.size(); i < count; i++) {
            Column col = bump.active.get(i);
            if (col.fill || col.axis.getStepX() * n.x() + col.axis.getStepY() * n.y() + col.axis.getStepZ() * n.z()
                    < SIDE_TO) {
                continue;
            }
            any = true;
            double dx = col.cx - c.x(), dy = col.cy - c.y(), dz = col.cz - c.z();
            double along = dx * f.x() + dy * f.y() + dz * f.z(), out = dx * n.x() + dy * n.y() + dz * n.z();
            double sx = dx - along * f.x() - out * n.x(), sy = dy - along * f.y() - out * n.y();
            double sz = dz - along * f.z() - out * n.z();
            int bin = (int) Math.floor(along + 0.5) + reach;
            if (sx * sx + sy * sy + sz * sz <= ROOM_ACROSS * ROOM_ACROSS && bin >= 0 && bin < own.length) {
                own[bin] = true;
            }
        }
        // In the middle of a turn no column goes its way, and that says nothing of the room it has: it took that
        // for none at all and sank at every corner, to shoot up after it.
        return any ? RenderReach.room(own, reach) : bump.room;
    }

    /** @param radius collection radius this frame needs, see {@link RenderReach#collectRadius} */
    private static boolean needsCollect(Bump bump, BumpFrame frame, double radius, long tick) {
        if (!bump.collected || bump.recollect || tick - bump.collectTick >= RECOLLECT_INTERVAL
                || tick < bump.collectTick) {
            return true;
        }
        Vec3 c = frame.center();
        double dx = c.x() - bump.collectX, dy = c.y() - bump.collectY, dz = c.z() - bump.collectZ;
        return dx * dx + dy * dy + dz * dz > RECOLLECT_DISTANCE * RECOLLECT_DISTANCE
                || frame.normal().dot(bump.collectNormal) < RECOLLECT_NORMAL_COS
                || radius > bump.collectRadius || radius < bump.collectRadius - RADIUS_SHRINK;
    }

    /**
     * Finds the voxels the bump may raise now, and the cells a thin structure the entity is on swells into
     * ({@link ThinSwell}): at once, or, if {@code spread}, over the next frames ({@link #advanceCollect}). New ones are
     * not baked here but once they rise above the threshold ({@link #bakePending}).
     */
    private static void collect(ClientLevel level, Bump bump, BumpFrame frame, BumpParams params,
                                SurfaceCollector.Options options, boolean spread, long tick) {
        source.begin(level);
        voxels.setTime(tick);
        refreshSections(bump, frame.center(), options.radius(), tick);
        bump.recollect = false; // a change seen from now on, while a spread one is made too, collects again
        if (spread) {
            bump.collecting = new Collecting(new SurfaceCollector.Scan(voxels, frame, options),
                    new ThinSwell.Sort(voxels, frame, params, options.radius()), frame, options.radius());
            return;
        }
        List<SurfacePoint> points = SurfaceCollector.collect(voxels, frame, options);
        ThinSwell.Result thin = ThinSwell.apply(voxels, frame, params, options.radius(), points);

        List<Column> taken = new ArrayList<>(thin.points().size());
        it.unimi.dsi.fastutil.longs.LongOpenHashSet keys = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (SurfacePoint p : thin.points()) {
            taken.add(column(p, tick));
            keys.add(VoxelPos.pack(p.x(), p.y(), p.z()));
        }
        collected(bump, taken, keys, thin.fills(), frame, options.radius(), tick);
    }

    /**
     * Works on a big bump's spread collection for about {@link #COLLECT_NANOS} a frame: its scan along with the
     * sorting of what it finds, then the columns of what is kept; once they are all made they become its collection at
     * once, the last one drawn until then, as the ground of a zone is scanned ({@link ZoneColumns}). In one frame a
     * giant's collection stalls it for a hundred milliseconds and more, again every half block it crawls.
     * <p>
     * Meanwhile the giant crawls on a few blocks past its last collection: the front of its hill falls off well within
     * the reach taken for its long back ({@link RenderReach}), so that still holds it. (shortcut: a giant as long in
     * front as behind would show a low rim cut off at its front; add the distance crawled during a collection to the
     * slack if such shapes are wanted.)
     *
     * @param whole made whole in this frame: a ring's front is about to leave what the last collection holds
     */
    private static void advanceCollect(ClientLevel level, Bump bump, long tick, boolean whole) {
        Collecting next = bump.collecting;
        source.begin(level);
        voxels.setTime(tick);
        for (int i = 0, n = bump.active.size(); i < n; i++) {
            bump.active.get(i).lastUsed = tick; // drawn meanwhile, however many frames it takes: not to be evicted
        }
        long began = System.nanoTime();
        do {
            if (next.thin == null) {
                boolean done = next.scan.advance(COLLECT_STEP);
                List<SurfacePoint> points = next.scan.points();
                for (; next.sorted < points.size(); next.sorted++) {
                    next.sort.keep(points.get(next.sorted));
                }
                if (done) {
                    next.thin = next.sort.result();
                }
                continue;
            }
            List<SurfacePoint> points = next.thin.points();
            for (int end = Math.min(points.size(), next.built + COLLECT_STEP); next.built < end; next.built++) {
                SurfacePoint p = points.get(next.built);
                next.active.add(column(p, tick));
                next.activeKeys.add(VoxelPos.pack(p.x(), p.y(), p.z()));
            }
            if (next.built == points.size()) {
                bump.collecting = null;
                collected(bump, next.active, next.activeKeys, next.thin.fills(), next.frame, next.radius, tick);
                return;
            }
        } while (whole || System.nanoTime() - began < COLLECT_NANOS);
    }

    /** A ripple-spread collection is made whole once the ring's front is this near what the last one holds (blocks). */
    private static final double RING_AHEAD = 2;

    /**
     * The bump's new collection is in, made at {@code frame}: {@code taken} (the columns of its points, their voxels
     * {@code keys}) replace its columns at once, all of them at the same time, whether the collection was made in one
     * go or over frames ({@link #advanceCollect}). Those new to it are told from those it keeps and those it drops
     * ({@link Bump#fresh}, {@link Bump#rising}, {@link Bump#leaving}), its own ground off the plane and the sides of
     * its steps are found ({@link Bump#level}, {@link Bump#risers}), the cells a thin structure swells into join
     * them, those of the collection before still going down too, its room is measured, and where it was taken is
     * kept for {@link #needsCollect}.
     */
    private static void collected(Bump bump, List<Column> taken, it.unimi.dsi.fastutil.longs.LongOpenHashSet keys,
                                  List<ThinSwell.Fill> fills, BumpFrame frame, double radius, long tick) {
        List<Column> before = bump.active;
        int was = ++marks, is = ++marks;
        for (int i = 0, n = before.size(); i < n; i++) {
            before.get(i).mark = was;
        }
        List<Column> kept = new ArrayList<>();
        for (int i = 0, n = taken.size(); i < n; i++) {
            Column col = taken.get(i);
            if (col.mark == was) {
                kept.add(col);
            }
            if (col.mark != was && col.mark != is) {
                // New to this bump. One it had dropped, still going down, comes back up from where it is; any other
                // is judged when it is first drawn (coming).
                double[] share = bump.leaving.remove(col);
                bump.leavingLevel.remove(col);
                if (share != null) {
                    bump.rising.put(col, share);
                } else {
                    bump.fresh.add(col);
                }
            }
            col.mark = is;
        }
        bump.active = taken;
        bump.activeKeys = keys;
        for (int i = 0, n = before.size(); i < n; i++) {
            Column col = before.get(i);
            if (col.mark == is || col.fill) {
                continue; // still taken; or a cell of a swelling, which goes down by itself (Column.swell)
            }
            // Dropped. If it stood raised in the last frame drawn it goes down, not out (Bump.leaving).
            bump.fresh.remove(col);
            double[] share = bump.rising.remove(col);
            if (col.baked && col.stamp == frameStamp && col.inBump && col.h >= POP_HEIGHT) {
                bump.leaving.put(col, share != null ? share : new double[]{1});
                if (bump.level.contains(col)) {
                    bump.leavingLevel.add(col); // it goes down from the height it stood at, not from a lower one
                }
                double[] step = bump.risers.get(col);
                if (step != null && bump.field != null) {
                    // No longer the side of a step as it goes down: from the height it stood at all the same.
                    double h = shape(bump, col, bump.level);
                    unsettle(bump, col, sideways(bump, col, h, step) - sideways(bump, col, h, null));
                }
            } else {
                bump.settling.remove(col);
            }
        }
        // Its standing as it was, for the columns it keeps: a change of it is gone over, not jumped (Bump.settling).
        Set<Column> wasLevel = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        wasLevel.addAll(bump.level);
        Map<Column, double[]> wasRisers = new java.util.IdentityHashMap<>(bump.risers);
        bump.level.clear();
        bump.risers.clear();
        if (bump.free > BumpShape.PLANE) {
            Vec3 n = frame.normal();
            // The axis the bump stands along, more or less: the steps of its ground are told along it.
            double mx = Math.abs(n.x()), my = Math.abs(n.y()), mz = Math.abs(n.z());
            int ux = mx > my && mx >= mz ? (int) Math.signum(n.x()) : 0;
            int uy = ux == 0 && my >= mz ? (int) Math.signum(n.y()) : 0;
            int uz = ux == 0 && uy == 0 ? (int) Math.signum(n.z()) : 0;
            int reach = (int) Math.ceil(bump.free) + 2;
            for (int i = 0, count = bump.active.size(); i < count; i++) {
                Column col = bump.active.get(i);
                if (col.fill) {
                    continue;
                }
                int ax = col.axis.getStepX(), ay = col.axis.getStepY(), az = col.axis.getStepZ();
                if (SurfaceCollector.seesPlane(voxels, col.x, col.y, col.z, ax, ay, az, frame.center(), n)) {
                    bump.level.add(col);
                }
                // Steps only of a floor or a ceiling: on a steep slope the axis it stands along is a side, and the
                // tops of the slope's steps were taken for their sides and held still (the user's report: on a
                // mountainside the faces came out and every top stayed, a tremor made big in the config).
                if (uy != 0 && ax * ux + ay * uy + az * uz == 0) {
                    double[] step = SurfaceCollector.step(voxels, col.x, col.y, col.z, ax, ay, az, ux, uy, uz, reach);
                    if (step != null) {
                        bump.risers.put(col, step);
                    }
                }
            }
        }
        if (bump.field != null && !(wasLevel.isEmpty() && wasRisers.isEmpty() && bump.level.isEmpty()
                && bump.risers.isEmpty())) {
            for (int i = 0, n = kept.size(); i < n; i++) {
                Column col = kept.get(i);
                double[] wasStep = wasRisers.get(col), isStep = bump.risers.get(col);
                if (wasLevel.contains(col) != bump.level.contains(col) || !java.util.Arrays.equals(wasStep, isStep)) {
                    unsettle(bump, col, sideways(bump, col, shape(bump, col, wasLevel), wasStep)
                            - sideways(bump, col, shape(bump, col, bump.level), isStep));
                }
            }
        }
        for (Column col : bump.fills.values()) {
            col.swelling = false;
        }
        for (ThinSwell.Fill f : fills) {
            long key = VoxelPos.pack(f.x(), f.y(), f.z());
            Column old = bump.fills.get(key), col = fill(f, tick);
            if (old == null) {
                col.swell = 0;
                col.swellAt = Double.NaN;
            } else if (old != col) {
                col.swell = old.swell; // the same cell out of another voxel: as far up as it was
                col.swellAt = old.swellAt;
            }
            col.swelling = true;
            bump.fills.put(key, col);
        }
        bump.fills.values().removeIf(col -> !col.swelling && col.swell <= 0);
        for (Column col : bump.fills.values()) {
            col.lastUsed = tick;
            bump.active.add(col);
        }
        bump.room = room(bump, frame, radius);
        Vec3 c = frame.center();
        bump.collectX = c.x();
        bump.collectY = c.y();
        bump.collectZ = c.z();
        bump.collectNormal = frame.normal();
        bump.collectRadius = radius;
        bump.collectTick = tick;
        bump.collected = true;
    }

    /**
     * The ground the running {@code ripple} of {@code bump} runs over, beyond what its collection holds (the user: the
     * echo's ring and an arrow's pulse moved a block or two and left the rest still, went off into another plane):
     * the collection keeps to a band along the bump's normal, which a ring dozens of blocks wide leaves on any hill,
     * step or slope. This floods the open space from the ring's centre instead, as an Awakening's zone does
     * ({@link ZoneScan}), out to the ripple's reach and {@value #RING_HEIGHT} blocks up and down, and takes every
     * surface voxel not turned away from the plane of its rings ({@link HeightField#ringNormal}, {@link #RING_FACING}:
     * the ground and the walls rising from it for a ring on the ground; the wall and the floor at its foot for a pulse
     * on a wall), a little each frame from the middle out, ahead of the ring. The ring stays where it went out while the bump creeps on, as the server's echo does (the user: jumped it,
     * and found a second later all the same); a new ripple scans anew.
     */
    private static void scanRing(ClientLevel level, Bump bump, BumpFrame frame, RippleParams ripple, double age,
                                 double now, long tick) {
        double start = now - age * TICKS_PER_SECOND;
        if (bump.ring == null || Math.abs(start - bump.ringStart) > RING_SAME_TICKS) {
            Vec3 n = HeightField.ringNormal(frame.normal());
            Vec3 c = frame.center().add(n.scale(RING_LIFT)); // in the open in front of the surface
            bump.ring = new ZoneScan(voxels, c, Ripple.maxRadius(ripple) + 1, RING_HEIGHT, RING_HEIGHT, n);
            bump.ringStart = start;
            bump.ringFrame = frame;
            bump.ringNormal = n;
            bump.ringTaken = 0;
            bump.ringColumns.clear();
            bump.ringKeys.clear();
        }
        if (!bump.ring.done()) {
            source.begin(level);
            voxels.setTime(tick);
            long began = System.nanoTime();
            while (!bump.ring.advance(RING_STEP) && System.nanoTime() - began < RING_NANOS) {
                // a little each frame, from the middle out
            }
        }
        List<SurfacePoint> points = bump.ring.points();
        Vec3 n = bump.ringNormal;
        for (; bump.ringTaken < points.size(); bump.ringTaken++) {
            SurfacePoint p = points.get(bump.ringTaken);
            long key = VoxelPos.pack(p.x(), p.y(), p.z());
            if (p.normal().dot(n) >= RING_FACING && bump.ringKeys.add(key)) {
                // A voxel that has its column already (the bump's, its axis maybe another way) keeps it: making one of
                // the ring's own would replace it, and the two would take turns, each new one unbaked (the review).
                Column col = columns.get(key);
                if (col == null) {
                    bump.ringColumns.add(column(p, tick));
                } else if (!col.fill) {
                    col.lastUsed = tick;
                    bump.ringColumns.add(col);
                }
            }
        }
        for (int i = 0, k = bump.ringColumns.size(); i < k; i++) {
            bump.ringColumns.get(i).lastUsed = tick;
        }
    }

    /** The column of a collected surface voxel (the bump's or the zone's), made or refreshed, used at {@code tick}. */
    private static Column column(SurfacePoint p, long tick) {
        long key = VoxelPos.pack(p.x(), p.y(), p.z());
        Vec3 n = p.normal();
        // The way its copies go: up for a slope of steps, the open side for the face of a ledge (SurfaceCollector).
        Vec3 push = SurfaceCollector.pushNormal(voxels, p.x(), p.y(), p.z(), n);
        Vec3 way = push == null ? n : push;
        Direction axis = Direction.getNearest(way.x(), way.y(), way.z());
        Column col = columns.get(key);
        if (col == null || col.axis != axis || col.fill) {
            col = new Column(p.x(), p.y(), p.z(), axis, n);
            columns.put(key, col);
        } else if (!col.hasGeometry()) {
            col.baked = false; // baked empty (no model, chunk not loaded): look again when it rises next
        }
        if (!n.equals(col.normal)) {
            // Set again only if it changed: a new one in every column at every scan was a hundred thousand fresh
            // objects held by old ones, for each young collection to find and copy.
            col.normal = n;
        }
        col.lastUsed = tick;
        return col;
    }

    /** The column of a cell a thin structure swells into ({@link ThinSwell}), made or refreshed, used at {@code tick}. */
    private static Column fill(ThinSwell.Fill f, long tick) {
        long key = VoxelPos.pack(f.x(), f.y(), f.z());
        Column col = columns.get(key);
        if (col == null || !col.is(f)) {
            col = new Column(f);
            columns.put(key, col);
        } else if (!col.hasGeometry()) {
            col.baked = false;
        }
        col.lastUsed = tick;
        return col;
    }

    /**
     * The swelling of a thin structure under the hill of an Awakening this frame ({@link GroundField#swellCenter}):
     * its voxels the zone pushed out are put back, its cells are filled as far as the ground at their sources says
     * ({@link ThinSwell#coverage}). Looked for again when the hill moves, every {@link #RECOLLECT_INTERVAL} ticks, and
     * when the terrain changed.
     */
    private static void swellZone(ClientLevel level, GroundField ground, long tick, double seconds) {
        Vec3 at = ground.swellCenter();
        if (at == null) {
            clearZoneSwell();
            return;
        }
        if (zoneSwellStale || !at.equals(zoneSwellAt) || tick - zoneSwellTick >= RECOLLECT_INTERVAL
                || tick < zoneSwellTick) {
            collectZoneSwell(level, ground, at, tick);
        }
        if (zoneThin.isEmpty()) {
            return;
        }
        for (int i = 0, n = frameColumns.size(); i < n; i++) {
            Column col = frameColumns.get(i);
            if (col.inZone && zoneThin.contains(VoxelPos.pack(col.x, col.y, col.z))) {
                col.h = 0;
            }
        }
        for (int i = 0, n = zoneFills.size(); i < n; i++) {
            Column col = zoneFills.get(i);
            double h = ThinSwell.coverage(ThinSwell.HILL_SWELL * Math.max(0, ground.at(col.sx, col.sy, col.sz))
                    * ThinSwell.breath(seconds, col.x, col.y, col.z), col.fillDistance);
            if (col.stamp == frameStamp) {
                col.h += h;
            } else {
                col.stamp = frameStamp;
                col.h = h;
                col.inBump = false;
                col.inZone = false;
                frameColumns.add(col);
            }
        }
    }

    /** Finds the thin structure under the hill at {@code at} and the cells it swells into ({@link ThinSwell}). */
    private static void collectZoneSwell(ClientLevel level, GroundField ground, Vec3 at, long tick) {
        zoneSwellStale = false;
        zoneSwellAt = at;
        zoneSwellTick = tick;
        zoneFills.clear();
        source.begin(level);
        voxels.setTime(tick);
        zoneThin = ThinSwell.structure(voxels, at, Vec3.UNIT_Y, ZONE_SWELL_RADIUS);
        if (zoneThin.isEmpty()) {
            return;
        }
        List<Column> near = new ArrayList<>();
        zone.within(at, ZONE_SWELL_RADIUS + ThinSwell.MAX_REACH + 1, near);
        List<SurfacePoint> rising = new ArrayList<>(near.size());
        for (Column col : near) {
            if (!zoneThin.contains(VoxelPos.pack(col.x, col.y, col.z))) {
                rising.add(new SurfacePoint(col.x, col.y, col.z, col.normal));
            }
        }
        for (ThinSwell.Fill f : ThinSwell.fills(voxels, zoneThin, rising,
                (x, y, z) -> ThinSwell.HILL_SWELL * Math.max(0, ground.swellAhead(x, y, z)))) {
            zoneFills.add(fill(f, tick));
        }
    }

    private static void clearZoneSwell() {
        zoneFills.clear();
        zoneThin = Set.of();
        zoneSwellAt = null;
    }

    /** The drawn normal of a bump follows its target over about this many ticks ({@link #drawn})... */
    static final double DRAWN_NORMAL_TICKS = 5;
    /** ...unless it was not drawn for this long: then it is the target at once. */
    static final double DRAWN_NORMAL_GAP = 10;

    /** Ground is taken this far beyond where it is a bump's own ({@link Bump#free}): where it has faded out. */
    static final double BAND_BEYOND = 2.0;

    /**
     * How big a bump of the full {@code height} is, from 0 at the default height, which is drawn as it always was, to
     * 1 from twice that on: how far it is drawn along the ground's way at its own scale ({@link #drawn}) and takes a
     * step lower than itself for its own ground ({@link Bump#free}).
     */
    static double big(double height) {
        return Math.max(0, Math.min(1, (height - ROOM_FREE) / ROOM_FREE));
    }

    /** The ground's way at the scale of a big bump is found anew once it has moved this far (blocks). */
    static final double WIDE_STEP = 0.25;
    /** A big bump keeps the heading it had while its own is shorter than this in the plane it is drawn in. */
    static final double HEADING_MIN = 0.35;
    /** A bump big all through ({@link #big}) turns its drawn heading this far a tick at most (radians): half round in 1.5 s. */
    static final double HEADING_TURN = Math.PI / 30;

    /** A drawn normal this near the entity's own (cosine) was not turned upright by thin ground ({@link #drawn}). */
    static final double UPRIGHT_NOT = 1 - 1e-9;

    /**
     * The frame a bump is drawn in: the entity's, its normal turned upright on ground one block thick
     * ({@link ThinSwell#drawnNormal}), and following that over about {@value #DRAWN_NORMAL_TICKS} ticks (the user: on a
     * lumpy bridge it jerked from a pillar to sticking out sideways and back).
     * <p>
     * A bump higher than the default is drawn along the way the ground faces at its own scale
     * ({@link SurfaceNormals#wideNormal} within {@code height} blocks), all of it from twice the default height on.
     * The entity's own normal is that of the voxel under it: crossing a ledge four blocks high it lies on its side
     * for some eight ticks, and a hill six blocks high turned onto that side and off it again, pressed flat in each
     * turn and shooting up after it (the user: it grows at once on the ledge, is cut by half, then is big again).
     *
     * @param height the full height of the bump, whatever it is drawn at now (it sinks in a dive)
     */
    private static BumpFrame drawn(ClientLevel level, Bump bump, BumpFrame frame, double height, long tick,
                                   double now) {
        source.begin(level);
        voxels.setTime(tick);
        Vec3 own = frame.normal();
        Vec3 target = ThinSwell.drawnNormal(voxels, frame.center(), own);
        double wide = big(height);
        if (wide > 0 && target.dot(own) > UPRIGHT_NOT) {
            Vec3 n = own.lerp(wide(bump, frame, height, tick), wide);
            target = n.isNearZero() ? target : n.normalize();
        }
        double dt = Double.isNaN(bump.normalAt) ? Double.POSITIVE_INFINITY : Math.max(0, now - bump.normalAt);
        if (bump.normal == null || dt > DRAWN_NORMAL_GAP) {
            bump.normal = target;
        } else {
            Vec3 n = bump.normal.lerp(target, 1 - Math.exp(-dt / DRAWN_NORMAL_TICKS));
            bump.normal = n.isNearZero() ? target : n.normalize();
        }
        bump.normalAt = now;
        if (!(wide > 0)) {
            return new BumpFrame(frame.center(), bump.normal, frame.forward());
        }
        // Drawn along another way than the entity lies, its heading may all but vanish in the plane it is drawn in
        // (straight up the side of a ledge it is drawn upright on): it keeps the one it had. And it turns to a new
        // one no faster than a hill its size may (RenderReach.turned), the bigger the slower.
        Vec3 flat = frame.forward().projectOnPlane(bump.normal);
        if (bump.heading == null || dt > DRAWN_NORMAL_GAP) {
            bump.heading = flat;
        } else if (flat.length() >= HEADING_MIN) {
            bump.heading = RenderReach.turned(bump.heading, flat, bump.normal, HEADING_TURN * dt / wide);
        }

        return new BumpFrame(frame.center(), bump.normal, bump.heading);
    }

    /** The way the ground faces at the scale of a big bump, {@code radius} blocks, found anew as it moves. */
    private static Vec3 wide(Bump bump, BumpFrame frame, double radius, long tick) {
        Vec3 c = frame.center();
        if (bump.wide == null || radius != bump.wideRadius || tick < bump.wideTick
                || tick - bump.wideTick >= RECOLLECT_INTERVAL
                || c.distanceSquared(bump.wideAt) > WIDE_STEP * WIDE_STEP
                || frame.normal().dot(bump.wideOwn) < RECOLLECT_NORMAL_COS) {
            bump.wide = SurfaceNormals.wideNormal(voxels, c, frame.normal(), radius);
            bump.wideAt = c;
            bump.wideOwn = frame.normal();
            bump.wideRadius = radius;
            bump.wideTick = tick;
        }
        return bump.wide;
    }

    /** The swelling of thin ground around the entity grows, or goes down, over this many ticks ({@link Column#swell}). */
    static final double SWELL_FADE_TICKS = 10;

    /** How far the swelling at a fill cell of a bump is up at game time {@code now}, growing or going down. */
    private static double rise(Column col, double now) {
        if (col.swellAt != now) {
            double step = Double.isNaN(col.swellAt) ? 0 : Math.max(0, now - col.swellAt) / SWELL_FADE_TICKS;
            col.swell = Math.max(0, Math.min(1, col.swell + (col.swelling ? step : -step)));
            col.swellAt = now;
        }
        return col.swell;
    }

    /**
     * How far a cell a thin structure swells into is filled this frame ({@link ThinSwell#coverage}): from the height of
     * the field at its source, and how far the swelling is up ({@code swell}, 0 to 1).
     */
    private static double fillCoverage(HeightField field, Column col, double swell) {
        double height = Math.max(0, field.at(col.sx, col.sy, col.sz)) * swell;
        return ThinSwell.coverage(ThinSwell.SWELL * height * ThinSwell.breath(field.time(), col.x, col.y, col.z)
                * ThinSwell.falloff(field.frame(), field.params().sigmaSide(), col.sx, col.sy, col.sz), col.fillDistance);
    }

    /**
     * Keeps the cached terrain around the bump fresh: sections older than {@link #SECTION_MAX_AGE} are re-read, a share
     * of them per collection; sections every bump has left are dropped once they are that old.
     */
    private static void refreshSections(Bump bump, Vec3 center, double radius, long tick) {
        int reach = (int) Math.ceil(radius) + NORMAL_REACH + 1;
        int bx = (int) Math.floor(center.x()), by = (int) Math.floor(center.y()), bz = (int) Math.floor(center.z());
        int x0 = bx - reach >> 4, x1 = bx + reach >> 4;
        int y0 = by - reach >> 4, y1 = by + reach >> 4;
        int z0 = bz - reach >> 4, z1 = bz + reach >> 4;
        int inUse = 0;
        for (int sy = y0; sy <= y1; sy++) {
            for (int sz = z0; sz <= z1; sz++) {
                for (int sx = x0; sx <= x1; sx++) {
                    sectionReads.putIfAbsent(VoxelPos.pack(sx, sy, sz), tick);
                    inUse++;
                }
            }
        }
        int refresh = Math.max(MIN_SECTION_REFRESH, inUse / SECTION_REFRESH_SHARE);
        for (Iterator<Map.Entry<Long, Long>> it = sectionReads.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Long> entry = it.next();
            long read = entry.getValue();
            if (tick - read < SECTION_MAX_AGE && read <= tick) {
                continue;
            }
            long key = entry.getKey();
            int sx = VoxelPos.x(key), sy = VoxelPos.y(key), sz = VoxelPos.z(key);
            boolean inside = sx >= x0 && sx <= x1 && sy >= y0 && sy <= y1 && sz >= z0 && sz <= z1;
            if (!inside && usedByAnother(bump, sx, sy, sz)) {
                continue; // in use around another bump: its own collections keep it fresh
            }
            if (!inside) {
                voxels.invalidate(sx << 4, sy << 4, sz << 4);
                it.remove();
            } else if (refresh > 0) {
                voxels.invalidate(sx << 4, sy << 4, sz << 4);
                entry.setValue(tick);
                refresh--;
            }
        }
        voxels.expire(SECTION_EXPIRE);
    }

    /** Whether the section lies around another bump's last collection, as {@link #refreshSections} spans them. */
    private static boolean usedByAnother(Bump bump, int sx, int sy, int sz) {
        for (Bump other : bumps.values()) {
            if (other != bump && other.collected) {
                int reach = (int) Math.ceil(other.collectRadius) + NORMAL_REACH + 1;
                int bx = (int) Math.floor(other.collectX), by = (int) Math.floor(other.collectY);
                int bz = (int) Math.floor(other.collectZ);
                if (sx >= bx - reach >> 4 && sx <= bx + reach >> 4 && sy >= by - reach >> 4 && sy <= by + reach >> 4
                        && sz >= bz - reach >> 4 && sz <= bz + reach >> 4) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Bakes this frame's newly raised columns, the highest first: {@link #MIN_BAKES_PER_FRAME} of them, and more while
     * the frame has the time to spare ({@link #more}); the rest are left unbaked (and undrawn) until a later frame.
     * Bakes to spare go to the zone's ground that is going to rise ({@link ZoneColumns#prebake}), nearest first.
     */
    private static void bakePending(ClientLevel level, GroundField ground) {
        long start = System.nanoTime();
        if (pending.size() > MIN_BAKES_PER_FRAME) {
            pending.sort(HIGHEST_FIRST);
        }
        LevelVoxelView view = null;
        int baked = 0;
        for (int i = 0, n = pending.size(); i < n && more(baked, start); i++, baked++) {
            if (view == null) {
                view = source.begin(level);
            }
            bake(level, view, pending.get(i));
        }
        pending.clear();
        // Ahead of time only within the frame's fixed time: the share was a frame's more again, each slow frame
        // making the next one slow (6 to 11 ms of the wasteland's frames went on it for seconds on end).
        while (ground != null && System.nanoTime() - start < BAKE_NANOS) {
            zone.prebake(ground, PREBAKE_SLICE, pending, frameStamp);
            if (pending.isEmpty()) {
                break;
            }
            if (view == null) {
                view = source.begin(level);
            }
            for (int i = 0, n = pending.size(); i < n; i++, baked++) {
                bake(level, view, pending.get(i));
            }
            pending.clear();
        }
        bakeNanos = System.nanoTime() - start;
    }

    /** How long the last frame's bakes took ({@link #more}). */
    private static long bakeNanos;

    /**
     * Whether a frame that baked {@code baked} columns since {@code start} may bake more ({@link #BAKE_NANOS},
     * {@link #BAKE_SHARE}).
     */
    private static boolean more(int baked, long start) {
        // The joining's giants spend long on the deformation anyway: then half of that again goes to the bakes. Half
        // of the rest of it, not of the bakes too: else the share fed itself, and one slow frame made the next slow.
        long allowed = Math.max(BAKE_NANOS, (long) ((prepareNanos - bakeNanos) * BAKE_SHARE));
        return baked < MIN_BAKES_PER_FRAME || System.nanoTime() - start < allowed;
    }

    /** The block looked at in the frame before, or null ({@link #validateTarget}). */
    private static BlockPos lastTarget;

    /**
     * Re-bakes drawn columns whose block (or the block riding on it) changed, and every {@link #LIGHT_INTERVAL} ticks
     * those whose light changed; at most {@link #MAX_VALIDATED} per call. A change that moves the surface (ground
     * became open or the other way round, or the chunk came or went: {@link #surface}) also has the terrain around it
     * re-read, and the bump's voxels collected and the zone scanned again; one that does not (a crop growing, a door,
     * redstone power, a water level) only re-bakes the column, since the surface reads nothing else.
     */
    private static void validate(ClientLevel level, long tick) {
        nextValidateTick = tick + VALIDATE_INTERVAL;
        boolean light = due(tick, nextLightTick, LIGHT_INTERVAL);
        if (light) {
            nextLightTick = tick + LIGHT_INTERVAL;
        }
        int n = drawn.size();
        boolean sliced = n > MAX_VALIDATED;
        int first = sliced ? validateCursor % n : 0, count = Math.min(n, MAX_VALIDATED);
        validateCursor = sliced ? (first + count) % n : 0;
        light |= sliced;
        LevelVoxelView view = source.begin(level);
        for (int j = 0; j < count; j++) {
            validateColumn(level, view, drawn.get((first + j) % n), light);
        }
    }

    /**
     * Checks the column of the block looked at in the frame before at once: one just broken goes from the copies with
     * it, instead of floating in its hole until {@link #validate} gets to it.
     */
    private static void validateTarget(ClientLevel level) {
        BlockPos target = lastTarget;
        lastTarget = Minecraft.getInstance().hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? hit.getBlockPos() : null;
        Column col = target == null ? null : columns.get(VoxelPos.pack(target.getX(), target.getY(), target.getZ()));
        if (col != null && col.baked && !col.fill) {
            validateColumn(level, source.begin(level), col, false);
        }
    }

    /** How far down a column of the wasteland's way out looks for its floor once the ground sank from under it. */
    private static final int SINK_REACH = 20;
    /** The way out has formed, its shore settled, well within this many ticks of the wave's start (some 15 seconds). */
    private static final int WAY_OUT_FORMING = 600;

    /**
     * Keeps the wave's ground on the wasteland's way out on the floor as it is now, every frame before it is drawn. The
     * shore round the pool of oil is still settling as the wave's carpet comes over it ({@code WastelandScene.Forming}
     * lowers its dunes a layer at a time until some 14 seconds after the wave began), while the zone's columns stand
     * where the last scan found the ground, two to five seconds before, and were checked against the level only a
     * slice at a time ({@link #validate}): the carpet's changing blocks stood on dunes no longer there, up to a block
     * over the floor, until the next scan dropped them onto it all at once (the owner: like a magnet to the floor). A
     * column whose ground sank from under it gives way at once to the voxel the floor is at now in the same column
     * ({@link ZoneColumns#resettle}), baked and drawn from this frame on, so one coming into sight is born on the floor
     * as it is; one whose blocks changed otherwise (a dune's layer over it going down) is baked again. Nothing is
     * hidden meanwhile: hiding them until the next scan (469444a) left holes all over the shore.
     */
    private static void settleWayOut(ClientLevel level, GroundField ground, long tick) {
        var wave = tremor.client.wasteland.WastelandGround.state();
        if (wave.waveStart() < 0 || tick - wave.waveStart() > WAY_OUT_FORMING) {
            return; // no way out yet, or it has formed: the slices of validate are enough again
        }
        double reach = tremor.wasteland.WastelandScene.AREA + 1, reach2 = reach * reach;
        LevelVoxelView view = null;
        for (int i = 0, n = frameColumns.size(); i < n; i++) {
            Column col = frameColumns.get(i);
            double dx = col.cx - wave.holeX(), dz = col.cz - wave.holeZ();
            if (!col.inZone || col.inBump || col.fill || col.h < BumpShape.RENDER_THRESHOLD || dx * dx + dz * dz >= reach2) {
                continue;
            }
            if (view == null) {
                view = source.begin(level);
            }
            BlockState state = view.stateAt(col.x, col.y, col.z);
            boolean sank = state != null && !view.isSkin(state, col.pos);
            if (col.baked || sank) {
                validateColumn(level, view, col, false); // a sunk one: the terrain round it read afresh, a scan asked for
            }
            if (!sank) {
                continue;
            }
            int y = col.y - 1;
            BlockState below = view.stateAt(col.x, y, col.z);
            while (below != null && !view.isSkin(below, new BlockPos(col.x, y, col.z)) && y > col.y - SINK_REACH) {
                below = view.stateAt(col.x, --y, col.z);
            }
            if (below == null || y <= col.y - SINK_REACH) {
                continue; // no floor found (its chunk gone): drawn as what it is now until the scan
            }
            Column floor = column(new SurfacePoint(col.x, y, col.z, col.normal), tick);
            if (!zone.resettle(col, floor) || floor.stamp == frameStamp) {
                col.h = 0; // the drawn ground has the floor's voxel already: that column is drawn there, not this one
                continue;
            }
            if (!floor.baked) {
                bake(level, view, floor);
            }
            floor.stamp = frameStamp;
            floor.inZone = true;
            floor.inBump = false;
            floor.h = ground.at(floor.cx, floor.cy, floor.cz);
            frameColumns.set(i, floor);
        }
    }

    /** Bakes {@code col} again if its blocks (or, with {@code light}, its light) changed; a changed surface rescans. */
    private static void validateColumn(ClientLevel level, LevelVoxelView view, Column col, boolean light) {
        BlockPos decoPos = col.decoPos, src = col.source;
        BlockState state = view.stateAt(src.getX(), src.getY(), src.getZ());
        BlockState deco = view.stateAt(decoPos.getX(), decoPos.getY(), decoPos.getZ());
        boolean blocksChanged = state != col.state || deco != col.decoState;
        boolean surfaceChanged = blocksChanged
                && (surface(view, state, src) != surface(view, col.state, src)
                || surface(view, deco, decoPos) != surface(view, col.decoState, decoPos));
        if (col.fill && !view.isOpen(col.x, col.y, col.z)) {
            surfaceChanged = true; // something was put where the structure swells
        }
        boolean lightChanged = light && col.lightPos != null
                && (level.getBrightness(LightLayer.SKY, col.lightPos) != col.skyLight
                || level.getBrightness(LightLayer.BLOCK, col.lightPos) != col.blockLight);
        if (blocksChanged || lightChanged) {
            bake(level, view, col);
        } else if (!col.fill) {
            // What lies under it and beside it: dug or built on without a change of its own.
            col.open = openSides(view, col.pos, col.axis);
            for (int i = 0; i < col.under.size(); i++) {
                BlockPos at = col.pos.relative(col.axis, -i - 1);
                if (view.stateAt(at.getX(), at.getY(), at.getZ()) != col.under.get(i).state()) {
                    col.under.clear();
                    col.bottom = false;
                }
            }
        }
        if (surfaceChanged) {
            // The surface around it changed too: re-read the terrain there and collect again.
            voxels.invalidateBox(col.x - NORMAL_REACH, col.y - NORMAL_REACH, col.z - NORMAL_REACH,
                    col.x + NORMAL_REACH, col.y + NORMAL_REACH, col.z + NORMAL_REACH);
            for (Bump bump : bumps.values()) {
                bump.recollect = true;
            }
            zoneSwellStale = true;
            if (col.inZone) {
                zone.requestRescan(col.x, col.y, col.z);
            }
        }
    }

    /**
     * What a block state makes of its voxel for the surface, as the terrain cache reads it ({@link LevelVoxelView}):
     * {@link #UNKNOWN} (no chunk), {@link #GROUND} or {@link #OPEN}.
     */
    private static int surface(LevelVoxelView view, BlockState state, BlockPos pos) {
        return state == null ? UNKNOWN : view.isSkin(state, pos) ? GROUND : OPEN;
    }

    /** Whether the client has the chunk now (the zone's terrain arriving, {@link ZoneColumns}). */
    private static boolean chunkLoaded(int chunkX, int chunkZ) {
        ClientLevel level = boundLevel;
        return level != null && level.getChunkSource().getChunkNow(chunkX, chunkZ) != null;
    }

    /**
     * The block the local player is mining now, or null. In the zone's ground no copy is drawn of it, nor of the heart
     * node, which stands still while the ground around it heaves (the user's wish: the copy of the breathing heart
     * covered its cracks whenever it heaved, so mining it looked like doing nothing); not in a bump, whose copies
     * stand blocks high: one left out would be a hole.
     */
    private static BlockPos minedBlock() {
        Minecraft mc = Minecraft.getInstance();
        return mc.gameMode != null && mc.gameMode.isDestroying()
                && mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? hit.getBlockPos() : null;
    }

    /**
     * The way {@code col} also fills this frame ({@link Column#cross}), or null: when the column behind it (the voxel
     * at its back, against its axis) goes a way sideways to its axis, and the cell next to it that way is open. The
     * user's screenshot: a big hill over a ledge, the top going up and the face of the ledge sideways, left the corner
     * between them hollow. Sets how far out the corner fills ({@link Column#crossReach}): as far as the column is
     * high, and no farther than the face behind it goes out, so the corner grows out of the two as they rise and
     * draws back into them as they settle, with nothing of it while either stands still (it used to come and go
     * whole: at a height of one block, and with the face behind it, even when that only left the view).
     */
    private static Direction seam(LevelVoxelView view, Column col, GroundField ground) {
        Direction a = col.axis;
        Column behind = columns.get(VoxelPos.pack(col.x - a.getStepX(), col.y - a.getStepY(), col.z - a.getStepZ()));
        if (behind == null || behind.fill || behind.axis.getAxis() == a.getAxis()) {
            return null;
        }
        Direction b = behind.axis;
        if (!view.isOpen(col.x + b.getStepX(), col.y + b.getStepY(), col.z + b.getStepZ())) {
            return null;
        }
        // A face of the zone out of view this frame (its cell culled) is as far out as the ground says all the same;
        // one that nothing raises any more is down, and the corner with it (the review: a column a bump no longer
        // took, still in the map, gave the corner its full reach, and its eviction took it away at once).
        double out = behind.stamp == frameStamp ? behind.h
                : col.inZone && behind.inZone && ground != null ? ground.at(behind.cx, behind.cy, behind.cz) : 0;
        col.crossReach = Math.min(col.h, out);
        return col.crossReach > Column.SEAM_MIN ? b : null;
    }

    /**
     * A copy the camera is in, or so near that the view starts inside it (the near plane), is replayed inside out
     * as well ({@link VertexList#emitInside}): a stack's, a seam's and a swelling's alike (the user: sucked in on the
     * very edge of a cliff, where the camera is in a copy of the seam, the block that should have closed the view in
     * was see-through).
     */
    private static void emitInsideIfIn(VertexConsumer consumer, VertexList mesh, float x, float y, float z) {
        if (within(x, y, z, INSIDE_MARGIN)) {
            mesh.emitInside(consumer, x, y, z, insideShade);
            frameVertices += mesh.size();
        }
    }

    private static void draw(RenderType layer) {
        int bit = Column.layerBit(layer);
        if (bit != 0 && (frameLayers & bit) == 0) {
            return; // no column drawn has anything in this layer (most frames: translucent, tripwire)
        }
        MultiBufferSource.BufferSource out = buffers();
        RenderType as = CopyType.of(layer);
        VertexConsumer consumer = null;
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            if (bit != 0 && (col.layers & bit) == 0) {
                continue; // nothing in this layer: as below, without looking into its maps
            }
            VertexList mesh = col.meshes.get(layer);
            VertexList deco = col.decoMeshes.get(layer);
            boolean wall = wall(col);
            if (mesh == null && deco == null && (wall || col.under.isEmpty())) {
                continue;
            }
            if (consumer == null) {
                consumer = out.getBuffer(as);
            }
            float bx = (float) (col.x - camX);
            float by = (float) (col.y - camY);
            float bz = (float) (col.z - camZ);
            shade(col, col.h);
            // A grown copy keeps in front of what shares its faces however far it is: the depth buffer grows coarser
            // with the distance, so the growth does too (still well under a pixel).
            float grow = col.grow * Math.max(1f, (float) Math.sqrt(bx * bx + by * by + bz * bz) / GROW_DISTANCE);
            // The blocks style draws the copies out along the axis nearest to the normal: a slanted normal (an edge, a
            // step) would set them off along a diagonal, away from their neighbours, with holes behind.
            int ax = col.axis.getStepX(), ay = col.axis.getStepY(), az = col.axis.getStepZ();
            if (mesh != null && col.fill) {
                emitSlid(consumer, mesh, col, bx, by, bz);
                frameVertices += mesh.size();
                frameCopies++;
            } else if (mesh != null || !wall && !col.fill) {
                int stack = (int) Math.ceil(col.h); // copies at h, h-1, ... fill the gap down to the original
                // A copy of a thin layer under the top of the wall is drawn as a whole block of it.
                float stretch = wall && mesh.top() > 0.05f && mesh.top() < 0.99f ? 1 / mesh.top() : 1;
                // By the camera the wall is drawn whole, every face and the insides of the copies it is in: a player it
                // swallows sees blocks all round, never the hollow inside of a shell.
                boolean byCamera = wall && bx * bx + bz * bz < WALL_WHOLE * WALL_WHOLE;
                if (wall && col.wallStack >= 0 && !byCamera) {
                    // The wall's copies below the lowest of its four neighbours are inside it, never seen.
                    stack = Math.min(stack, col.wallStack);
                }
                VertexList oil = wall && frameOil ? col.oilMeshes.get(layer) : null;
                int crust = CRUST_MIN + (int) (unit(col.x, col.z, 0) * (CRUST_MAX - CRUST_MIN + 1));
                boolean chaos = wall && frameChaos && !chaosPool.isEmpty();
                if (chaos && layer != RenderType.solid()) {
                    stack = 0; // the pool is all solid: nothing of this column in the other layers
                }
                // A sleeping hill's copies change slowly, a shuddering one's frantically (FrontField.churn).
                double churn = chaos && stack > 0 && frameFront != null ? frameFront.churn(col.cx, col.cz) : 1;
                for (int k = 0, copies = wall ? stack : col.copies; k < copies; k++) {
                    VertexList look = wall || k == 0 ? mesh : col.look(k).get(layer);
                    if (look == null || !wall && col.left[k] == ALL_SIDES) {
                        continue;
                    }
                    shade(col, col.h - k);
                    if (chaos) {
                        double off = col.h - k;
                        VertexList any = chaosPool.get(chaosPick(col.x, col.z, k, churn));
                        frameVertices += any.emitCulled(consumer, bx, by + (float) off, bz,
                                byCamera ? 0 : hiddenOfWall(col, k, off, bx, by + (float) off, bz, true), Column.stackGrow(grow, k));
                        if (byCamera) {
                            emitInsideIfIn(consumer, any, bx, by + (float) off, bz);
                        }
                        continue;
                    }
                    if (wall && frameOil && k >= crust && unit(col.x, col.z, k + 1) >= FLECK) {
                        // The body under the crust: the creature's oil, a whole block (none in this layer: nothing).
                        if (oil != null) {
                            double off = col.h - k;
                            frameVertices += oil.emitCulled(consumer, bx, by + (float) off, bz,
                                    byCamera ? 0 : hiddenOfWall(col, k, off, bx, by + (float) off, bz, true), Column.stackGrow(grow, k));
                            if (byCamera) {
                                emitInsideIfIn(consumer, oil, bx, by + (float) off, bz);
                            }
                        }
                        continue;
                    }
                    if (wall && k > 0 && stretch != 1) {
                        double off = col.h - k;
                        mesh.emitStretched(consumer, bx, by + (float) off, bz, Column.stackGrow(grow, k), stretch);
                        frameVertices += mesh.size();
                        if (byCamera && within(bx, by + (float) off, bz, INSIDE_MARGIN)) {
                            mesh.emitInside(consumer, bx, by + (float) off, bz, insideShade, stretch);
                            frameVertices += mesh.size();
                        }
                        continue;
                    }
                    if (frameWarp) {
                        emitWarped(consumer, look, col, k, bx, by, bz, 0, 0, 0);
                        frameVertices += look.size();
                    } else {
                        double off = col.h - k;
                        float x = bx + (float) (ax * off), y = by + (float) (ay * off);
                        float z = bz + (float) (az * off);
                        frameVertices += look.emitCulled(consumer, x, y, z, wall ? left(col, k) : col.left[k],
                                Column.stackGrow(grow, k));
                        if (k < stack) {
                            // The camera is inside this copy, or so near it that the view starts inside it (a hill
                            // risen around the player): seen from inside, its faces would be culled and show what
                            // lies beyond them, the sky over the hill.
                            emitInsideIfIn(consumer, look, x, y, z);
                        }
                    }
                }
                frameCopies += stack;
                if (col.cross != null && !frameWarp) {
                    // The seam: from each copy of the stack, and from under it at its foot, a row of copies
                    // the other way, as long as the cut corner is there (Column.seamLength). Every copy of a row
                    // slides out from under the one before it as the row grows, so none comes or goes in the open.
                    int cx = col.cross.getStepX(), cy = col.cross.getStepY(), cz = col.cross.getStepZ();
                    VertexList.kind = VertexList.SEAM;
                    for (int k = 1; k <= stack; k++) {
                        VertexList look = col.look(k).get(layer);
                        if (look == null) {
                            continue;
                        }
                        double off = Column.seamOff(col.h, k, col.under.isEmpty());
                        double length = Column.seamLength(col.crossReach, col.h, off);
                        shade(col, off);
                        for (int s = 0; length - s > Column.SEAM_MIN; s++) {
                            double side = length - s;
                            float x = bx + (float) (ax * off + cx * side), y = by + (float) (ay * off + cy * side);
                            float z = bz + (float) (az * off + cz * side);
                            look.emit(consumer, x, y, z, Column.stackGrow(grow, k + s));
                            frameVertices += look.size();
                            frameCopies++;
                            emitInsideIfIn(consumer, look, x, y, z);
                        }
                    }
                    VertexList.kind = VertexList.STACK;
                }
            }
            // The wall carries no riding layer: the real one stays on the ground and is swallowed as the column rises
            // through it (a layer over the wall's blocks hid them).
            if (deco != null && !(frameWall && col.inZone && !col.inBump)) {
                shade(col, col.h);
                // Plants stay the ground's own under a pack too, told which they are: as a creature's skin their leaves
                // are lit as walls, black on the side turned from the sun.
                VertexConsumer leaves = consumer;
                if (as != layer && col.decoState.getBlock() instanceof BushBlock) {
                    leaves = out.getBuffer(layer);
                    ShaderPack.ofBlock(leaves, col.decoState);
                }
                if (frameWarp) {
                    emitWarped(leaves, deco, col, 0, bx, by, bz, ax, ay, az);
                } else {
                    deco.emit(leaves, bx + ax + (float) (ax * col.h), by + ay + (float) (ay * col.h),
                            bz + az + (float) (az * col.h), 0, 1);
                }
                frameVertices += deco.size();
                frameCopies++;
            }
        }
        VertexList.plain = 0;
        if (consumer == null) {
            return;
        }
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(POLYGON_OFFSET_FACTOR, POLYGON_OFFSET_UNITS);
        long start = System.nanoTime();
        out.endBatch(as);
        out.endBatch(layer);
        RenderStats.recordUpload(System.nanoTime() - start);
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
    }

    /** Whether {@code col} is one of the wasteland's wall this frame, drawn its own way ({@link #markWall}). */
    private static boolean wall(Column col) {
        return frameWall && col.inZone && !col.inBump && !frameWarp && col.axis == Direction.UP;
    }

    /** All six faces of a copy, as {@link Direction} ordinal bits. */
    private static final int ALL_SIDES = (1 << 6) - 1;

    /**
     * Works out what is drawn of each copy of {@code col} this frame ({@link Column#left}), once for all the layers, and
     * reads the blocks those seen show ({@link #dig}).
     */
    private static void stack(ClientLevel level, LevelVoxelView view, Column col) {
        int stack = (int) Math.ceil(col.h), wraps = 0;
        if (!col.cube || col.cross != null) {
            dig(level, view, col, stack);
        }
        if (col.open != 0 && !frameWarp) {
            dig(level, view, col, Column.WRAP);
            Direction a = col.axis;
            wraps = Column.wraps(col.under.size(), i -> i == 0 ? col.open : col.under.get(i - 1).open(), i -> {
                Column below = columns.get(VoxelPos.pack(col.x - i * a.getStepX(), col.y - i * a.getStepY(),
                        col.z - i * a.getStepZ()));
                return below != null && below.drawnStamp == frameStamp;
            });
        }
        col.copies = stack + wraps;
        if (col.left.length < col.copies) {
            col.left = new byte[col.copies];
        }
        for (int k = 0; k < stack; k++) {
            int left = frameWarp ? 0 : left(col, k);
            if (k > 0 && left != ALL_SIDES) {
                dig(level, view, col, k);
            }
            col.left[k] = (byte) left;
        }
        for (int i = 0; i < wraps; i++) {
            dig(level, view, col, stack + i);
            col.left[stack + i] = (byte) (ALL_SIDES & ~(i == 0 ? col.open : col.under.get(i - 1).open()));
        }
    }

    /** The faces copy {@code k} of the stack of {@code col} leaves out this frame, as {@link Direction} ordinal bits. */
    private static int left(Column col, int k) {
        // The hill swallowing a player draws all its faces: it is seen from inside, through the gaps between
        // its stacks, and the faces left out showed its blocks hollow (the user, on the edge of a ledge).
        if (col.inZone && frameSwallowing != null
                && frameSwallowing.hill(col.cx, col.cy, col.cz) >= BumpShape.RENDER_THRESHOLD) {
            return 0;
        }
        double off = col.h - k;
        // Near the camera every face: swallowed by the hill off the middle of a block, the copy
        // beside the one it is in showed hollow, the face toward it left out (the user).
        boolean near = within((float) (col.x - camX + col.axis.getStepX() * off),
                (float) (col.y - camY + col.axis.getStepY() * off), (float) (col.z - camZ + col.axis.getStepZ() * off),
                NEAR_CAMERA);
        return near ? 0 : hidden(col, k, off);
    }

    /**
     * Reads and bakes the blocks under {@code col}'s own ({@link Column#under}) down to the {@code k}-th, as far as whole
     * opaque ones go. An ore or a chest of its kind in the ground, which nobody could see, is not given away: the look
     * of the block over it goes on there.
     */
    private static void dig(ClientLevel level, LevelVoxelView view, Column col, int k) {
        while (!col.bottom && col.under.size() < k) {
            BlockPos pos = col.pos.relative(col.axis, -col.under.size() - 1);
            BlockState state = view.stateAt(pos.getX(), pos.getY(), pos.getZ());
            if (state == null || !state.isSolidRender(level, pos) || state.getRenderShape() != RenderShape.MODEL) {
                col.bottom = true;
                return;
            }
            int open = openSides(view, pos, col.axis);
            boolean secret = open == 0 && (state.is(net.minecraftforge.common.Tags.Blocks.ORES) || state.hasBlockEntity());
            Map<RenderType, VertexList> look = secret ? col.look(col.under.size())
                    : bakeUnder(level, state, pos, col.axis, open, col.skyLight << 4 | col.blockLight);
            col.under.add(new Column.Layer(state, open, look));
            for (RenderType type : look.keySet()) {
                col.layers |= Column.layerBit(type);
            }
        }
    }

    /** The sides of the block at {@code pos} across {@code axis} open to the air, as {@link Direction} ordinal bits. */
    private static int openSides(LevelVoxelView view, BlockPos pos, Direction axis) {
        int open = 0;
        for (Direction d : DIRECTIONS) {
            if (d.getAxis() != axis.getAxis()
                    && view.isOpen(pos.getX() + d.getStepX(), pos.getY() + d.getStepY(), pos.getZ() + d.getStepZ())) {
                open |= 1 << d.ordinal();
            }
        }
        return open;
    }

    /** Within this distance (blocks) of the camera a copy draws all its faces ({@link #left}). */
    private static final float NEAR_CAMERA = 2;
    /** Within this far of the camera (blocks, across) the wasteland's wall is drawn whole, insides and all. */
    private static final float WALL_WHOLE = 4;
    /**
     * A copy the camera is this near (blocks) is drawn inside out too: the view begins a little in front of the camera
     * (the near plane), inside the copy beside the one it is in when it stands by its edge.
     */
    private static final float INSIDE_MARGIN = 0.15f;

    /**
     * A bump's copies may stand before the eyes this long (ticks: a hill rising over the player as a police grabs them,
     * or passing under them), then those by the eyes are drawn down out of them over {@code EYE_EASE}.
     */
    private static final double EYE_LONG = 20, EYE_EASE = 10;
    /** Since when (game time) a bump's copies stand before the eyes ({@link #eyeClear}); NaN: they do not now. */
    private static double eyeSince = Double.NaN;
    /** How far the copies by the eyes are drawn down out of them (0..1), and the game time that was set at. */
    private static double eyeShare, eyeAt = Double.NaN;

    /**
     * Nothing a bump draws stays before the eyes for long (the owner, 2026-11-29 night: a police carried him to the big
     * one «но всё время экран будет перекрыт фантомными блоками»; held in its hill halfway, his eyes a tenth of a block
     * over its top, the big one's front or a shudder of the hill put them in the copy under him, and he saw its inside
     * all the way to the swallow). Once the copies of the column under the eyes have reached them for
     * {@link #EYE_LONG}, the copies there and a block round sink to {@link Column#EYE_CLEAR} under the eyes, eased in
     * and out, those farther the less ({@link Column#eyeRoom}). The bumps' heights alone (an Awakening's ground, its
     * swallow among it, is added after): the Awakening keeps its own ({@link ZoneColumns#nearHead} for its walls and
     * roof, measured from a block's middle, so that the floor under the eyes, two blocks off, kept nearly all of it).
     */
    private static void eyeClear(double now) {
        double step = Double.isNaN(eyeAt) ? 0 : Math.max(0, Math.min(EYE_EASE, now - eyeAt)) / EYE_EASE;
        eyeAt = now;
        boolean covered = false;
        for (int i = 0, n = frameColumns.size(); i < n && !covered; i++) {
            Column col = frameColumns.get(i);
            double ex = camX - col.x, ey = camY - col.y, ez = camZ - col.z;
            int axis = col.axis.getAxis().ordinal();
            covered = !col.fill && Column.across(axis, ex, ey, ez) <= INSIDE_MARGIN && col.h > Column.eyeRoom(axis,
                    col.axis.getAxisDirection().getStep(), ex, ey, ez, !col.decoMeshes.isEmpty());
        }
        eyeSince = !covered ? Double.NaN : Double.isNaN(eyeSince) ? now : eyeSince;
        eyeShare = covered && now - eyeSince >= EYE_LONG ? Math.min(1, eyeShare + step) : Math.max(0, eyeShare - step);
        if (eyeShare <= 0) {
            return;
        }
        double share = eyeShare * eyeShare * (3 - 2 * eyeShare);
        for (int i = 0, n = frameColumns.size(); i < n; i++) {
            Column col = frameColumns.get(i);
            double room = col.fill ? Double.POSITIVE_INFINITY : Math.max(0, Column.eyeRoom(col.axis.getAxis().ordinal(),
                    col.axis.getAxisDirection().getStep(), camX - col.x, camY - col.y, camZ - col.z,
                    !col.decoMeshes.isEmpty()));
            if (col.h > room) {
                col.h -= share * (col.h - room);
            }
        }
    }

    /** Whether the camera (the origin) is within {@code margin} of the copy of a voxel at {@code (x, y, z)}. */
    private static boolean within(float x, float y, float z, float margin) {
        return x <= margin && x + 1 >= -margin && y <= margin && y + 1 >= -margin && z <= margin && z + 1 >= -margin;
    }

    /**
     * Works out, for every column of the wall about to be drawn, how many of its copies can be seen
     * ({@link Column#wallStack}), before the budget is applied, so that only those count against it.
     */
    private static void markWall() {
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            col.wallStack = -1;
            col.wallStamp = frameWall ? frameStamp : 0;
        }
        if (!frameWall) {
            return;
        }
        fillWallGrid();
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            if (col.inZone && !col.inBump && !col.fill && col.axis == Direction.UP) {
                col.wallStack = (int) Math.ceil(col.h - lowestNeighbour(col)) + 1;
            }
        }
        hideWall();
    }

    /**
     * The view all round the camera is cut into this many slices, even in {@link #slice}; a column 200 blocks off still
     * covers the middles of two or more.
     */
    private static final int HIDE_SLICES = 4096;
    /** Columns are taken in rings a block deep round the camera, the nearest first; this many and no further. */
    private static final int HIDE_RINGS = 256;
    /** Nearer than this (blocks) every column is drawn: the camera may be in among them. */
    private static final double HIDE_FROM = 6;
    /** In each slice of the view, how high the nearer columns stand against the sky (their tops' slope from the eye). */
    private static final double[] hideHorizon = new double[HIDE_SLICES];
    private static final int[] hideRing = new int[HIDE_RINGS + 1];
    private static int[] hideOrder = new int[0];
    private static double[] hideDistance = new double[0], hideSlice = new double[0];

    /**
     * Leaves out the wall's columns that stand wholly behind nearer ones, as the camera sees them (the user: draw no
     * phantom hidden by other phantoms): their {@link Column#wallStack} is nothing. A wall across the horizon is
     * mostly back, which its own face hides from anyone on the ground; drawn all the same it cost twice the copies
     * and ran the budget out. The columns are taken nearest first, a ring a block deep at a time; each is looked at
     * against the sky line of the rings nearer than its own, in every slice of the view it reaches into (taken a
     * little wider and nearer than it is, so one that may show is drawn), then raises that line where it surely
     * stands (its middle, taken at its far side).
     */
    private static void hideWall() {
        int n = drawn.size();
        if (hideOrder.length < n) {
            hideOrder = new int[n * 2];
            hideDistance = new double[n * 2];
            hideSlice = new double[n * 2];
        }
        java.util.Arrays.fill(hideRing, 0);
        for (int i = 0; i < n; i++) {
            Column col = drawn.get(i);
            if (col.wallStack < 0) {
                hideDistance[i] = -1;
                continue;
            }
            double dx = col.cx - camX, dz = col.cz - camZ, distance = Math.sqrt(dx * dx + dz * dz);
            hideDistance[i] = distance;
            hideSlice[i] = slice(dx, dz);
            hideRing[Math.min(HIDE_RINGS - 1, (int) distance) + 1]++;
        }
        for (int r = 0; r < HIDE_RINGS; r++) {
            hideRing[r + 1] += hideRing[r];
        }
        for (int i = 0; i < n; i++) {
            if (hideDistance[i] >= 0) {
                hideOrder[hideRing[Math.min(HIDE_RINGS - 1, (int) hideDistance[i])]++] = i;
            }
        }
        // hideRing[r] is now where ring r ends in hideOrder (it began where ring r - 1 ends).
        java.util.Arrays.fill(hideHorizon, Double.NEGATIVE_INFINITY);
        for (int r = 0, from = 0; r < HIDE_RINGS; from = hideRing[r++]) {
            for (int pass = 0; pass < 2; pass++) {
                for (int k = from; k < hideRing[r]; k++) {
                    int i = hideOrder[k];
                    Column col = drawn.get(i);
                    double distance = hideDistance[i], top = col.y + 1 + col.h - camY;
                    if (distance < 1.5) {
                        continue;
                    }
                    // A slice is as many blocks wide out there as the view's turn is fast in it (see slice).
                    double dx = Math.abs(col.cx - camX), dz = Math.abs(col.cz - camZ);
                    double perBlock = HIDE_SLICES / 4.0 * distance / ((dx + dz) * (dx + dz));
                    if (pass == 0) {
                        if (distance < HIDE_FROM) {
                            continue;
                        }
                        // The most of it that may show: its top's near edge if over the eye, its far edge if under.
                        double most = top > 0 ? top / (distance - 0.75) : top / (distance + 0.75);
                        int first = (int) Math.floor(hideSlice[i] - 0.75 * perBlock);
                        int last = (int) Math.floor(hideSlice[i] + 0.75 * perBlock);
                        boolean hidden = true;
                        for (int s = first; s <= last && hidden; s++) {
                            hidden = most < hideHorizon[s & HIDE_SLICES - 1];
                        }
                        if (hidden) {
                            col.wallStack = 0;
                        }
                    } else {
                        double least = top > 0 ? top / (distance + 0.75) : top / (distance - 0.75);
                        int first = (int) Math.ceil(hideSlice[i] - 0.5 * perBlock - 0.5);
                        int last = (int) Math.floor(hideSlice[i] + 0.5 * perBlock - 0.5);
                        for (int s = first; s <= last; s++) {
                            int at = s & HIDE_SLICES - 1;
                            hideHorizon[at] = Math.max(hideHorizon[at], least);
                        }
                    }
                }
            }
        }
    }

    /**
     * Which slice of the view round the camera a point lies in, 0 to {@link #HIDE_SLICES} round the circle and on
     * without a break: not its angle but {@code dx / (|dx| + |dz|)} stitched round, which grows with the angle,
     * half to once as fast, and costs no arctangent.
     */
    private static double slice(double dx, double dz) {
        double p = dx / (Math.abs(dx) + Math.abs(dz));
        return (dz < 0 ? 3 - p : 1 + p) * (HIDE_SLICES / 4.0);
    }

    /**
     * The columns about to be drawn that can stand beside a column of the wall ({@link #lowestNeighbour}: upright,
     * not a fill), by their place across the plain, so that finding the four beside each is an array read instead of
     * a look into the map of every column (thousands of columns a frame, and the map's misses cost milliseconds).
     * Where two such columns share a place at different heights, it holds {@link #WALL_GRID_BOTH} and the map is asked.
     */
    private static Object[] wallGrid = new Object[0];
    private static int wallGridX, wallGridZ, wallGridW, wallGridD;
    private static final Object WALL_GRID_BOTH = new Object();

    private static void fillWallGrid() {
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            if (col.axis == Direction.UP && !col.fill) {
                minX = Math.min(minX, col.x);
                minZ = Math.min(minZ, col.z);
                maxX = Math.max(maxX, col.x);
                maxZ = Math.max(maxZ, col.z);
            }
        }
        java.util.Arrays.fill(wallGrid, 0, wallGridW * wallGridD, null);
        if (minX > maxX) {
            wallGridW = wallGridD = 0;
            return;
        }
        wallGridX = minX;
        wallGridZ = minZ;
        wallGridW = maxX - minX + 1;
        wallGridD = maxZ - minZ + 1;
        if (wallGrid.length < wallGridW * wallGridD) {
            wallGrid = new Object[wallGridW * wallGridD];
        }
        for (int i = 0, n = drawn.size(); i < n; i++) {
            Column col = drawn.get(i);
            if (col.axis == Direction.UP && !col.fill) {
                int at = (col.x - wallGridX) * wallGridD + col.z - wallGridZ;
                wallGrid[at] = wallGrid[at] == null ? col : WALL_GRID_BOTH;
            }
        }
    }

    /**
     * The lowest height among the four columns beside {@code col} (across its axis) about to be drawn this frame; 0
     * if any of them is not, so that the whole stack is drawn there. The four are kept in the column
     * ({@link Column#wallNorth} and the rest) for {@link #hiddenOfWall}: asking the map of every column about them
     * for every copy drawn was a good part of drawing the wall.
     */
    private static double lowestNeighbour(Column col) {
        Column north = col.wallNorth = wallSide(col, 0, -1), south = col.wallSouth = wallSide(col, 0, 1);
        Column west = col.wallWest = wallSide(col, -1, 0), east = col.wallEast = wallSide(col, 1, 0);
        if (north == null || south == null || west == null || east == null) {
            return 0; // no column that could stand beside it is drawn there
        }
        return Math.max(0, Math.min(Math.min(north.h, south.h), Math.min(west.h, east.h)));
    }

    /** The column of the wall standing beside {@code col} that way, about to be drawn this frame; null if none. */
    private static Column wallSide(Column col, int dx, int dz) {
        int x = col.x + dx, z = col.z + dz, gx = x - wallGridX, gz = z - wallGridZ;
        if (gx < 0 || gz < 0 || gx >= wallGridW || gz >= wallGridD) {
            return null;
        }
        Object held = wallGrid[gx * wallGridD + gz];
        Column side = held == WALL_GRID_BOTH ? columns.get(VoxelPos.pack(x, col.y, z))
                : held != null && ((Column) held).y == col.y ? (Column) held : null;
        return side == null || side.wallStamp != frameStamp || side.axis != col.axis || side.fill ? null : side;
    }

    /**
     * {@link #hidden} for copy {@code k} of a column of the wasteland's wall, with the faces turned from the camera
     * left out too (the game would not draw them, but each was still handed over, four vertices of it: from the
     * ground that is the top of nearly every column of the wall). {@code (bx, y, bz)} is the copy from the camera;
     * {@code whole}: the copy is a whole block whatever the column's own is (the chaos look's, the oil's).
     */
    private static int hiddenOfWall(Column col, int k, double off, float bx, float y, float bz, boolean whole) {
        // A hair inside each face's own plane, the copies being grown a hair: a face seen edge-on is still drawn.
        int hidden = (bz < -0.02f ? 1 << Direction.NORTH.ordinal() : 0) | (bz > -0.98f ? 1 << Direction.SOUTH.ordinal() : 0)
                | (bx < -0.02f ? 1 << Direction.WEST.ordinal() : 0) | (bx > -0.98f ? 1 << Direction.EAST.ordinal() : 0)
                | (y > -0.98f ? 1 << Direction.UP.ordinal() : 0);
        // A column whose own block is a thin layer (the plain's dunes, the whole beach) drew every face of its copies
        // that faced the camera, hidden or not, and so did the columns beside it toward it.
        if (!col.cube && !whole) {
            return hidden;
        }
        hidden |= 1 << Direction.DOWN.ordinal();
        if (k > 0) {
            hidden |= 1 << Direction.UP.ordinal();
        }
        return hidden | (covers(col.wallNorth, off) ? 1 << Direction.NORTH.ordinal() : 0)
                | (covers(col.wallSouth, off) ? 1 << Direction.SOUTH.ordinal() : 0)
                | (covers(col.wallWest, off) ? 1 << Direction.WEST.ordinal() : 0)
                | (covers(col.wallEast, off) ? 1 << Direction.EAST.ordinal() : 0);
    }

    /** Whether the column beside a copy {@code off} up its own column is drawn this frame, whole and as high. */
    private static boolean covers(Column side, double off) {
        return side != null && side.drawnStamp == frameStamp && (side.cube || frameChaos) && side.h >= off;
    }

    /**
     * The block of the chaos pool copy {@code k} (from the top) of column {@code (x, z)} is this frame, for the wave
     * beyond the terrain loaded ({@link WaveFar}); null unless the wave is drawn in its chaos look.
     */
    static VertexList chaosBlock(int x, int z, int k, double churn) {
        return frameChaos && chaosPool != null && !chaosPool.isEmpty() ? chaosPool.get(chaosPick(x, z, k, churn)) : null;
    }

    /**
     * Which block of the chaos pool copy {@code k} (from the top) of a column is now: every copy has its own period,
     * half to one and a half times the chosen one, and its own phase, so they never all change in one tick.
     */
    private static int chaosPick(int x, int z, int k, double churn) {
        double period = frameChaosTicks * churn * (0.5 + unit(x, z, 1000 + k));
        long slot = (long) Math.floor((frameTick + period * unit(x, z, 2000 + k)) / period);
        return (int) (unit(x * 31 + (int) slot, z * 17 - (int) (slot >>> 7), 3000 + k) * chaosPool.size());
    }

    /** The chaos look's pool of block meshes (baked on first use), for the Depth's creature too ({@link DepthRenderer}). */
    static List<VertexList> chaosPool(ClientLevel level) {
        if (chaosPool == null) {
            chaosPool = bakeChaosPool(level);
        }
        return chaosPool;
    }

    /** The solid mesh of {@code state} as the chaos pool's are baked (full light, which a draw may replace). */
    static VertexList bakeSolid(ClientLevel level, BlockState state) {
        Map<RenderType, VertexList> meshes = new HashMap<>();
        probe.set(level, 15, 0);
        bakeBlock(Minecraft.getInstance().getBlockRenderer(), level, state, BlockPos.ZERO, meshes, ALL_QUADS);
        probe.set(null, 0, 0);
        VertexList solid = meshes.get(RenderType.solid());
        return solid != null ? solid : new VertexList();
    }

    private static List<VertexList> bakeChaosPool(ClientLevel level) {
        List<VertexList> pool = new ArrayList<>();
        BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
        net.minecraft.client.color.block.BlockColors colours = Minecraft.getInstance().getBlockColors();
        BlockPos at = BlockPos.ZERO;
        probe.set(level, 15, 0);
        for (net.minecraft.world.level.block.Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            BlockState state = block.defaultBlockState();
            if (state.isAir() || !state.getFluidState().isEmpty() || state.hasBlockEntity()
                    // the mod's own blocks (the heart node, the oil) are not things it swallowed (the owner, 2026-11-19)
                    || tremor.Tremor.MODID.equals(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block).getNamespace())
                    || state.getRenderShape() != RenderShape.MODEL
                    || !state.isSolidRender(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, at)
                    || !net.minecraft.world.level.block.Block.isShapeFullBlock(state.getShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, at))) {
                continue;
            }
            int tinted;
            try {
                tinted = colours.getColor(state, null, null, 0);
            } catch (RuntimeException e) {
                tinted = 0;
            }
            if (tinted != -1) {
                continue; // coloured by the biome (grass, leaves): would come out grey here
            }
            Map<RenderType, VertexList> meshes = new HashMap<>();
            bakeBlock(dispatcher, level, state, at, meshes, ALL_QUADS);
            if (meshes.size() == 1 && meshes.get(RenderType.solid()) != null && meshes.get(RenderType.solid()).size() > 0) {
                pool.add(meshes.get(RenderType.solid()));
            }
        }
        probe.set(null, 0, 0);
        tremor.Tremor.LOGGER.info("wasteland chaos pool: {} blocks", pool.size());
        return pool;
    }

    /** A hash of a column and a number, 0..1. */
    private static double unit(int x, int z, int n) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ n * 0x165667B19E3779F9L;
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h >>> 11) * 0x1.0p-53;
    }

    /** {@link Direction#values()} once: it makes a new array at every call, and {@link #hidden} runs for every copy. */
    private static final Direction[] DIRECTIONS = Direction.values();

    /**
     * The faces of copy {@code k} of the stack of {@code col} (at {@code off} along its axis) that cannot show, as
     * {@link Direction} ordinal bits (the user: draw no phantom hidden by other phantoms); none unless its block is a
     * whole opaque one: its bottom (on the copy under it, or in the block itself), its top but for the highest copy
     * (under the copy over it), and a side where the column beside it is drawn this frame along the same axis, of a
     * whole opaque block too, and as high: the block and the stack there cover from its foot to {@code h + 1}. What
     * lies under a block that is no such one (farmland, glass) is, if anything does ({@link #dig}).
     */
    private static int hidden(Column col, int k, double off) {
        boolean under = !col.under.isEmpty();
        if (!col.cube && (k == 0 || !under)) {
            return 0;
        }
        Direction a = col.axis;
        int hidden = 1 << a.getOpposite().ordinal();
        if (k > 0 && (col.cube || k > 1)) {
            hidden |= 1 << a.ordinal();
        }
        for (Direction d : DIRECTIONS) {
            if (d.getAxis() == a.getAxis()) {
                continue;
            }
            Column side = columns.get(VoxelPos.pack(col.x + d.getStepX(), col.y + d.getStepY(), col.z + d.getStepZ()));
            if (side != null && side.drawnStamp == frameStamp && side.cube && !side.fill && side.axis == a
                    && side.h >= off) {
                hidden |= 1 << d.ordinal();
            }
        }
        return hidden;
    }

    /**
     * Warp style: each vertex moves by h at that vertex (trilinear from the voxel corners), so neighbouring copies
     * share displaced corners and form one continuous mound instead of terraces.
     */
    private static void emitWarped(VertexConsumer consumer, VertexList mesh, Column col, int layer,
                                   float bx, float by, float bz, int ox, int oy, int oz) {
        Vec3 n = col.normal;
        double[] h = col.corners;
        for (int i = 0; i < mesh.size(); i++) {
            float lx = mesh.x(i) + ox, ly = mesh.y(i) + oy, lz = mesh.z(i) + oz;
            double tx = clamp01(lx), ty = clamp01(ly), tz = clamp01(lz);
            double h00 = lerp(h[0], h[1], tx), h10 = lerp(h[2], h[3], tx);
            double h01 = lerp(h[4], h[5], tx), h11 = lerp(h[6], h[7], tx);
            double hv = lerp(lerp(h00, h10, ty), lerp(h01, h11, ty), tz) - layer;
            mesh.emitAt(consumer, i, bx + lx + (float) (n.x() * hv), by + ly + (float) (n.y() * hv),
                    bz + lz + (float) (n.z() * hv));
        }
    }

    /**
     * A cell a thin structure swells into ({@link ThinSwell}): its one copy, a whole block, slid out along the ray from
     * its source ({@link Column#normal}) as far as it is filled ({@link Column#h}, 0..1: a block back toward the source
     * at 0, in the cell at 1), and nudged a little across the ray on its way, so that its faces never lie in the plane
     * of those of the copy it slides out of. A copy the camera is inside is replayed inside out as well, as in a stack.
     */
    private static void emitSlid(VertexConsumer consumer, VertexList mesh, Column col, float bx, float by, float bz) {
        double back = 1 - Math.min(1, col.h), nudge = SLIDE_NUDGE * back;
        Vec3 ray = col.normal;
        float x = bx + (float) (col.nudgeX * nudge - ray.x() * back);
        float y = by + (float) (col.nudgeY * nudge - ray.y() * back);
        float z = bz + (float) (col.nudgeZ * nudge - ray.z() * back);
        VertexList.kind = VertexList.FILL;
        mesh.emit(consumer, x, y, z, col.grow * Math.max(1f, (float) Math.sqrt(x * x + y * y + z * z) / GROW_DISTANCE));
        VertexList.kind = VertexList.STACK;
        emitInsideIfIn(consumer, mesh, x, y, z);
    }

    private static double clamp01(double v) {
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    /** (Re-)tesselates the voxel and the plant/snow layer on it as they are in the level now. */
    private static void bake(ClientLevel level, LevelVoxelView view, Column col) {
        col.baked = true;
        col.meshes.clear();
        col.decoMeshes.clear();
        col.layers = 0;
        col.under.clear();
        col.bottom = false;
        col.open = col.fill ? 0 : openSides(view, col.pos, col.axis);
        BlockPos pos = col.pos, decoPos = col.decoPos, source = col.source;
        BlockState state = view.stateAt(source.getX(), source.getY(), source.getZ());
        BlockState deco = view.stateAt(decoPos.getX(), decoPos.getY(), decoPos.getZ());
        col.state = state;
        col.decoState = deco;
        col.cube = state != null && state.isSolidRender(level, source);
        col.dry = Column.dry(oilNear(level, view, col));
        if (state == null || state.getRenderShape() != RenderShape.MODEL) {
            col.lightPos = null;
            return;
        }
        // A fill cell is open: the copy in it has its light. The faces buried in the ground take this light.
        col.lightPos = col.fill ? pos : SurfaceLight.brightestOpenNeighbour(level, view, pos, col.axis);
        col.skyLight = level.getBrightness(LightLayer.SKY, col.lightPos);
        col.blockLight = level.getBrightness(LightLayer.BLOCK, col.lightPos);
        BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
        int light = col.skyLight << 4 | col.blockLight;
        VertexList.plainAxis = col.axis.getAxis(); // its risen sides: the faces across it
        bakeInto(dispatcher, level, state, source, light, col.meshes);
        VertexList.plainAxis = null;
        col.oilMeshes.clear();
        if (level.dimension() == tremor.wasteland.Wasteland.KEY && !col.fill) {
            // The body of the wave, should it rise here: a block of the creature's oil, lit as the column is.
            bakeInto(dispatcher, level, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState(), source, light,
                    col.oilMeshes);
        }
        // Grass, flowers and snow layers ride on top of the ground they grow on.
        if (!col.fill && col.axis == Direction.UP && deco != null && !deco.isAir() && deco.getRenderShape() == RenderShape.MODEL
                && !deco.hasBlockEntity() && deco.getFluidState().isEmpty()
                && view.isOpen(decoPos.getX(), decoPos.getY(), decoPos.getZ())) {
            bakeInto(dispatcher, level, deco, decoPos, light, col.decoMeshes);
        }
        col.layersBaked();
        probe.set(null, 0, 0);
    }

    /**
     * How far across (blocks) the nearest of the creature's oil lying on the ground is from the column of an upward
     * copy: oil in the block over it or a block higher, within {@link Column#DRY_REACH}; NaN if none, or in the
     * wasteland (its lake and its wave are the oil's own). A pool's ground must not rise through its oil.
     */
    private static double oilNear(ClientLevel level, LevelVoxelView view, Column col) {
        if (col.fill || col.axis != Direction.UP || level.dimension() == tremor.wasteland.Wasteland.KEY) {
            return Double.NaN;
        }
        int reach = (int) Math.ceil(Column.DRY_REACH);
        double best = Double.NaN;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > Column.DRY_REACH || d >= best) {
                    continue;
                }
                for (int dy = 0; dy <= 1; dy++) {
                    BlockState s = view.stateAt(col.x + dx, col.y + dy + (dx == 0 && dz == 0 ? 1 : 0), col.z + dz);
                    if (s != null && s.getFluidState().getType().isSame(tremor.fluid.TremorFluids.OIL.get())) {
                        best = d;
                        break;
                    }
                }
            }
        }
        return best;
    }

    /**
     * The meshes of the wasteland's own blocks (its ground, its layers, the creature's oil), by state and light: a copy
     * of one looks the same wherever it is (one model, one biome, the probe's empty world round it, evenly lit), so all
     * the columns share them. Each column's own were most of what the young collections had to copy in the wasteland,
     * some 3 KB a column, a hundred thousand columns, baked hundreds a frame (pauses of 10 to 30 ms, several a run).
     */
    private static final Map<BlockState, Map<RenderType, VertexList>[]> shared = new HashMap<>();

    /**
     * {@link #bakeGround} into {@code into} ({@code light}: sky, block); the wasteland's own blocks evenly lit, from
     * {@link #shared}.
     */
    private static void bakeInto(BlockRenderDispatcher dispatcher, ClientLevel level, BlockState state, BlockPos pos,
                                 int light, Map<RenderType, VertexList> into) {
        if (!ofWasteland(state)) {
            bakeGround(dispatcher, level, state, pos, light, null, into);
            return;
        }
        @SuppressWarnings("unchecked")
        Map<RenderType, VertexList>[] byLight = shared.computeIfAbsent(state, s -> new Map[256]);
        Map<RenderType, VertexList> meshes = byLight[light];
        if (meshes == null) {
            byLight[light] = meshes = new java.util.IdentityHashMap<>(2);
            probe.set(level, light >> 4, light & 15);
            bakeBlock(dispatcher, level, state, pos, meshes, ALL_QUADS);
        }
        into.putAll(meshes);
    }

    /** Whether {@code state} is one of the wasteland's own blocks ({@link #shared}). */
    private static boolean ofWasteland(BlockState state) {
        return state.getBlock() instanceof tremor.block.WastelandLayerBlock
                || state.is(tremor.block.TremorBlocks.WASTELAND_GROUND.get())
                || state.is(tremor.block.TremorBlocks.WASTELAND_GROUND_PALE.get())
                || state.is(tremor.block.TremorBlocks.OIL_MASS.get());
    }

    /**
     * The meshes of blocks lying under others in the ground, all round them ({@link #bakeUnder}), by state, then by the
     * way the copies go and the light: the same wherever they lie, so columns share them.
     */
    private static final Map<BlockState, Map<RenderType, VertexList>[]> buried = new HashMap<>();

    /**
     * What a copy of the block {@code state} at {@code pos}, under the block of a column going along {@code axis}, looks
     * like ({@link Column#under}): its open sides as they are in the ground, the buried ones as those of the column's own
     * block ({@link #bakeGround}), its top lit as a top is, for it shows where a hill comes down in steps
     * ({@link #seam}). One buried all round looks the same wherever it lies, unless its colour is its place's (grass).
     */
    private static Map<RenderType, VertexList> bakeUnder(ClientLevel level, BlockState state, BlockPos pos, Direction axis,
                                                         int open, int light) {
        Minecraft mc = Minecraft.getInstance();
        BlockRenderDispatcher dispatcher = mc.getBlockRenderer();
        Map<RenderType, VertexList> look = new java.util.IdentityHashMap<>(2);
        VertexList.plainAxis = axis.getAxis();
        try {
            if (ofWasteland(state)) {
                bakeInto(dispatcher, level, state, pos, light, look);
            } else if (open != 0 || mc.getBlockColors().getColor(state, level, pos, 0) != -1) {
                bakeGround(dispatcher, level, state, pos, light, axis, look);
            } else {
                @SuppressWarnings("unchecked")
                Map<RenderType, VertexList>[] byLight = buried.computeIfAbsent(state, s -> new Map[6 * 256]);
                int i = axis.ordinal() * 256 + light;
                if (byLight[i] == null) {
                    byLight[i] = look;
                    bakeBuried(dispatcher, level, state, pos, light, axis, look, ALL_QUADS);
                }
                look = byLight[i];
            }
        } finally {
            VertexList.plainAxis = null;
            probe.set(null, 0, 0);
        }
        return look;
    }

    /**
     * The faces {@code quads} of a block buried in the ground, which show only once a copy of it rises: lit with
     * {@code light} (sky, block) and {@link #BURIED_SHADE}, but for the one toward {@code top} (null: none), lit whole.
     */
    private static void bakeBuried(BlockRenderDispatcher dispatcher, ClientLevel level, BlockState state, BlockPos pos,
                                   int light, Direction top, Map<RenderType, VertexList> into, int quads) {
        int up = top == null ? 0 : quads & 1 << top.ordinal();
        if (quads != up) {
            probe.set(level, light >> 4, light & 15, BURIED_SHADE);
            bakeBlock(dispatcher, level, state, pos, into, quads & ~up);
        }
        if (up != 0) {
            probe.set(level, light >> 4, light & 15);
            bakeBlock(dispatcher, level, state, pos, into, up);
        }
    }

    /**
     * How much darker than the faces open to the air (their own shading) a face of a copy buried in the ground is: as
     * dark as a face lying along a wall is on average in the game's soft shade (1.0 at its top, 0.6 at its foot on a
     * step a block high), the darkness the ground's own steps have in that light. Every risen side of a copy has it
     * alike, one buried at rest and one open at rest, risen past its place (the plain look of a face across its axis,
     * {@link #shade}): the owner, 2026-12-20, by day on a field hill, liked the sides darker so («боковые грани не
     * светлые а будто притемненные»), and some sides darker than the ones beside them split the hill («половина блоков
     * яркая а другая половина нет»).
     */
    static final float BURIED_SHADE = 0.8f;
    /** Whether the copies are lit as their blocks are in the ground ({@link #bakeGround}); off: as before (a probe). */
    private static boolean groundLight = true;

    /**
     * {@link #bakeBlock} lit as the block is in the ground at {@code pos} (the owner, 2026-12-20: «у фантомных блоков
     * вообще изначально есть косяк что освещение нормально не просчитывается... грани ярче чем изначальная, потому
     * что типа тени нет»): the faces the game draws there, open to the air, with the light and the soft shade (ambient
     * occlusion) their real neighbours give them, as the chunk's own mesh has them, so that a copy at its place cannot
     * be told from the ground beside it; the faces buried in the ground, which show only once the copy rises and whose
     * neighbours would leave them black, with {@code light} (sky, block: the open space nearest the block) and
     * {@link #BURIED_SHADE}. It used to be baked whole with that one light, every face as bright as the open space next
     * to it, with no shade at all: in a tunnel the copies' sides stood out bright against its walls. {@code top}: as in
     * {@link #bakeBuried}.
     */
    private static void bakeGround(BlockRenderDispatcher dispatcher, ClientLevel level, BlockState state, BlockPos pos,
                                   int light, Direction top, Map<RenderType, VertexList> into) {
        if (!groundLight) {
            probe.set(level, light >> 4, light & 15);
            bakeBlock(dispatcher, level, state, pos, into, ALL_QUADS);
            return;
        }
        int open = 1 << SIDELESS;
        BlockPos.MutableBlockPos beside = new BlockPos.MutableBlockPos();
        for (Direction d : DIRECTIONS) {
            if (net.minecraft.world.level.block.Block.shouldRenderFace(state, level, pos, d, beside.setWithOffset(pos, d))) {
                open |= 1 << d.ordinal();
            }
        }
        // Beside it the plain look it takes as it rises (shade): the light of the open space nearest the block.
        VertexList.plainLight = net.minecraft.client.renderer.LightTexture.pack(light & 15, light >> 4);
        try {
            probe.ground(level);
            bakeBlock(dispatcher, level, state, pos, into, open);
            if (open != ALL_QUADS) {
                VertexList.plainLight = -1; // seen only risen, and baked as it is drawn risen: its plain look its own
                bakeBuried(dispatcher, level, state, pos, light, top, into, ALL_QUADS & ~open);
            }
        } finally {
            VertexList.plainLight = -1;
        }
    }

    /**
     * Up to this height over its place (blocks) a copy keeps the shade it was baked with at rest, the very shade of the
     * ground beside it: over the most the Awakening's ground breathes (0.4, {@code AwakeningParams}), so a breathing
     * copy never changes its shade at all (the owner, 2026-12-20: «чтоб если тварь дышала то у неё не переключалась
     * сотню раз текстурка в тень и без неё»).
     */
    static final double SHADE_KEPT = 0.5;
    /** From this height over its place (blocks) a copy is drawn in its plain look ({@link #shade}): a block. */
    static final double SHADE_PLAIN = 1.0;
    /** A probe: off, every copy keeps the shade it was baked with at rest however high it stands (as 2.5.1 drew it). */
    private static boolean plainRisen = true;

    /**
     * Sets how far ({@link VertexList#plain}) the copy {@code off} blocks over its place in column {@code col} is drawn
     * in its plain look instead of the shade it was baked with at rest: none up to {@link #SHADE_KEPT}, all from
     * {@link #SHADE_PLAIN}, eased between (smoothstep), so no height flips it. The plain look is one light, the open
     * space's nearest the block, each face by its side, the sides across its axis as dark as a buried one
     * ({@link #BURIED_SHADE}). Its top risen loses the soft shade baked beside a neighbour that now stands below it (the
     * owner, 2026-12-20, in a cave by torches: «тень от его края отображалась как на полу, хотя по факту блок фантомный
     * уже выше свеого соседа»; on a tall hill those shades ran in steps, «лесенкой»), while the foot of a hill, its seam
     * with the ground and the breathing ground keep the ground's own (his idea: «ближайшие не выше блока от пола грани
     * типа с тенью»). By the height over its own place, not over its neighbours': copies at one height take one light,
     * so no block is lighter than the one beside it for a reason the eye cannot see.
     */
    static void shade(Column col, double off) {
        VertexList.plain = col.fill || !plainRisen ? 0 : ease(off);
    }

    /** {@link #shade} at {@code off} blocks: 0 up to {@link #SHADE_KEPT}, 256 from {@link #SHADE_PLAIN}, smoothstep between. */
    static int ease(double off) {
        if (off <= SHADE_KEPT) {
            return 0;
        }
        if (off >= SHADE_PLAIN) {
            return 256;
        }
        double t = (off - SHADE_KEPT) / (SHADE_PLAIN - SHADE_KEPT);
        return (int) (256 * t * t * (3 - 2 * t) + 0.5);
    }


    /** A probe: risen copies eased into their plain look ({@link #shade}), or all kept as baked at rest (2.5.1). */
    public static String copiesShade(boolean on) {
        plainRisen = on;
        return "probe: risen copies " + (on ? "eased into their plain look" : "kept as baked at rest (2.5.1)");
    }

    /** A bit for the quads of a model on no side of the block ({@link Sides}), after those of the six. */
    private static final int SIDELESS = 6;
    private static final int ALL_QUADS = (1 << (SIDELESS + 1)) - 1;

    /**
     * Tesselates {@code state}'s model as at {@code pos} into {@code into}, as the world {@link #probe} is set to shows
     * it: its quads on the sides whose bits are set in {@code quads} ({@link Direction} ordinal, {@link #SIDELESS}).
     */
    private static void bakeBlock(BlockRenderDispatcher dispatcher, ClientLevel level, BlockState state, BlockPos pos,
                                  Map<RenderType, VertexList> into, int quads) {
        BakedModel model = dispatcher.getBlockModel(state);
        ModelDataManager models = level.getModelDataManager();
        ModelData stored = models == null ? null : models.getAt(pos);
        ModelData data = model.getModelData(probe, pos, state, stored == null ? ModelData.EMPTY : stored);
        long seed = state.getSeed(pos);
        random.setSeed(seed);
        BakedModel only = quads == ALL_QUADS ? model : new Sides(model, quads);
        for (RenderType type : model.getRenderTypes(state, random, data)) {
            VertexList mesh = into.computeIfAbsent(type, t -> new VertexList());
            dispatcher.getModelRenderer().tesselateBlock(probe, only, state, pos, new PoseStack(), mesh, false, random,
                    seed, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, data, type);
        }
    }

    /** A model's quads on some of its sides only ({@link #bakeBlock}). */
    private static final class Sides extends net.minecraftforge.client.model.BakedModelWrapper<BakedModel> {
        private final int quads;

        Sides(BakedModel model, int quads) {
            super(model);
            this.quads = quads;
        }

        @Override
        public List<net.minecraft.client.renderer.block.model.BakedQuad> getQuads(BlockState state, Direction side,
                RandomSource rand, ModelData data, RenderType type) {
            return (quads >> (side == null ? SIDELESS : side.ordinal()) & 1) != 0
                    ? originalModel.getQuads(state, side, rand, data, type) : List.of();
        }
    }

    /**
     * A probe: every copy drawn at its block's place (a hair out of it, {@code REST} blocks), side by side with the real
     * ground where nothing rises: the closest test of its light, the two should not be told apart.
     */
    private static boolean restCopies;
    private static final double REST = 1e-3;

    public static String copiesRest(boolean on) {
        restCopies = on;
        return "probe: the copies drawn " + (on ? "at their places" : "where they rise");
    }

    /** A probe: no copy drawn, the real ground alone (the shot the copies at rest are held up to). */
    private static boolean hideCopies;

    public static String copiesHide(boolean on) {
        hideCopies = on;
        return "probe: the copies " + (on ? "hidden" : "drawn");
    }

    /** A probe: the copies lit as their blocks are in the ground ({@link #bakeGround}), or as before; all baked anew. */
    public static String copiesLight(boolean ground) {
        groundLight = ground;
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            LevelVoxelView view = source.begin(level);
            for (Column col : columns.values()) {
                if (col.baked) {
                    bake(level, view, col);
                }
            }
        }
        return "probe: the copies lit " + (ground ? "as the ground" : "as before, evenly");
    }

    /**
     * The mod's own buffers, for whatever must be drawn at the moment it is handed over ({@code endBatch}), under the
     * matrix and the fog set for it. The game's own ({@code RenderBuffers.bufferSource()}) are not ours to empty:
     * with Iris among the mods, its shaders on or off, an {@code endBatch} of one layer does nothing and everything
     * put into them waits for a later moment of the frame.
     */
    public static MultiBufferSource.BufferSource buffers() {
        if (buffers == null) {
            Map<RenderType, BufferBuilder> fixed = new LinkedHashMap<>();
            for (RenderType layer : RenderType.chunkBufferLayers()) {
                fixed.put(layer, new BufferBuilder(layer.bufferSize()));
            }
            // Made, not asked of immediateWithBuffers: ImmediatelyFast answers that with buffers that hold layers back
            // past their endBatch, drawn later under another matrix (the owner, 2026-11-29: the picture broken with it).
            buffers = new MultiBufferSource.BufferSource(new BufferBuilder(256), fixed) {
            };
        }
        return buffers;
    }
}
