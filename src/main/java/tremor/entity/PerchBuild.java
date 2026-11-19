package tremor.entity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import tremor.world.TremorTags;

/**
 * The ground raised around a pillar the entity cannot climb (the user's design: after stalactites that missed, or
 * without a ceiling, it builds the pillar up out of the ground around): an inverted cave rather than a tower (the user:
 * the world is chaos, a neat 3x3 looks made). The 3x3 around the column the player was heard on, from the foot up to
 * the block under their feet, is filled whole with blocks of the ground around (it comes up on top, beside the player);
 * a trunk around it, with holes and a lumpy shell hiding it, leans aside from layer to layer, blocks and short branches
 * stick out of it, and a rough heap rises around it ({@link #plan}). Each block sinks into the ground where it is taken
 * (a block display going down, the block gone) and comes out of what it holds on to where it goes, the block under it
 * or one beside it (a display sliding out, then the block): any open cell with something to hold on to, at random among
 * the lowest {@value #RAGGED} + 1 layers of those (a cell of the core first, mostly), every {@value #MIN_INTERVAL} to
 * {@value #MAX_INTERVAL} ticks, more at a time the bigger the plan and the longer it has built. The player building
 * higher raises it ({@link #raise}). Going aside along a bridge out of the top, the player is followed on their heels
 * ({@link #walkTo}, the user's idea): once the core is up, the walkway along their trail is filled where broken and
 * widened a block each side, from the heap on (a block slides out of the one before it), so the entity crawls after
 * them; heard too far from where they were before, it builds anew under them ({@link #retarget}), what is built stays.
 * Idle with nothing left, it waits for more until it is {@link #finish}ed. Taken from the top of the ground
 * {@value #SOURCE_MIN} to {@value #SOURCE_MAX} blocks around the column, scattered over that disc (at random, the
 * nearer the likelier: the user saw a square pit), at half a chance the one under it soon after (pits of every
 * depth), the next layer once the top one is taken; its top found from
 * {@value #SOURCE_HEIGHT} over the foot down (a build on a heap built before takes from the ground far below): a whole
 * block of the skin with ground under it, never one a crater keeps (a block entity, {@code #tremor:protected},
 * unbreakable, magma, a fluid, the spawn protection, outside the world border); a plant on it goes. The block keeps its
 * state: an ore goes into the pillar, nothing is lost; one that falls is packed into its stone ({@link #packed}: sand
 * into sandstone). The displays carry the tag of devoured mobs: left by a server
 * stopping mid-way, they do not come back.
 */
final class PerchBuild {
    /** Ticks between two blocks set off, at random. */
    static final int MIN_INTERVAL = 1;
    static final int MAX_INTERVAL = 3;
    /** The next cell is any of those this many layers over the lowest one ready... */
    static final int RAGGED = 2;
    /** ...a cell of the core at this chance, if one is ready. */
    static final double CORE_FIRST = 0.6;
    /** The heap around the core reaches this far out (Chebyshev, blocks), its columns lower the farther out... */
    static final int HEAP_RING = 3;
    /** ...but at this chance one next to the trunk rises nearly as high as the core. */
    static final double SPIKE_CHANCE = 0.15;
    /** The trunk leans a block aside from one layer to the next at this chance (a block at most from the core). */
    static final double LEAN_CHANCE = 0.45;
    /** ...and at most this far from the core. */
    static final int LEAN_MAX = 2;
    /** The heap around the trunk rises to this share of the pillar's height (its columns, at random, lower out). */
    static final double HEAP_SHARE = 0.6;
    /** A cell of the leaning trunk below its top two layers is left open at this chance (the user: holes)... */
    static final double HOLE_CHANCE = 0.12;
    /** ...and a cell of the ring around it filled at this one, a lumpy shell hiding the core (the 3x3 showed). */
    static final double SHELL_CHANCE = 0.45;
    /**
     * ...and each cell around the core at this one ({@link #coreShell}): where the trunk leans away, a flat side of the
     * core showed on pillars 64+ high (the user).
     */
    static final double CORE_SHELL_CHANCE = 0.35;
    /** Out of each layer of the trunk a block sticks out at this chance, going on a block farther at the next. */
    static final double STICK_CHANCE = 0.55;
    static final double BRANCH_CHANCE = 0.35;
    /** One more block is set off at a time for every this many cells of the plan (a tall pillar is built faster)... */
    static final int CELLS_PER_BLOCK = 80;
    /** ...and for every this many ticks it has built (the higher the player goes, the faster it builds)... */
    static final int SPEED_UP_TICKS = 200;
    /** ...up to this many at a time. */
    static final int MAX_AT_ONCE = 8;
    /**
     * Under each cell of the walkway hangs a block at this chance, one stands on it at the next (the user: harder to
     * walk on); under and over each cell beside it at the next two; out beyond one beside it at the next, and under one
     * hanging another at the last (the user: bulkier, more chaotic).
     */
    static final double HANG_CHANCE = 0.55;
    static final double OVER_CHANCE = 0.3;
    static final double SIDE_UNDER_CHANCE = 0.45;
    static final double SIDE_OVER_CHANCE = 0.3;
    static final double SIDE_FAR_CHANCE = 0.4;
    static final double DEEP_CHANCE = 0.4;
    /** A column of the plan goes down this far under the foot where the ground dips. */
    static final int DIP = 3;
    /**
     * After a player who builds away it goes on only once they are farther than this from the end of what it built
     * (blocks, across or up): then a pillar up to their level, a bridge across to them.
     */
    static final int LEG = 2;
    /** A pillar of the way leans a block aside from one layer to the next at this chance, at most this far. */
    static final double LEG_LEAN_CHANCE = 0.3;
    static final int LEG_LEAN_MAX = 2;
    /** Heard farther than this (blocks, across) from where they were heard before, the player is built for anew. */
    static final int MAX_STRIDE = 16;
    /** The ground is taken at random, the nearer the likelier: the share into the nearest-first list, to this power. */
    static final double SOURCE_SKEW = 1.6;
    /**
     * Taking a block, the one under it is taken soon too (among the next {@value #DIG_SOON}) at this chance (the
     * user: strong unevenness, not the ground a layer at a time).
     */
    static final double DIG_DEEPER = 0.5;
    static final int DIG_SOON = 8;
    /** With nothing left to take, it looks this much farther out at a time, up to this far (water all around). */
    static final double SOURCE_WIDEN = 8;
    static final double SOURCE_FAR = 32;
    /** Ticks a block sinks where it is taken, and comes out where it goes, at first... */
    static final int SLIDE_TICKS = 6;
    /** ...a tick less for every {@value #SPEED_UP_TICKS} ticks it has built, down to this. */
    static final int MIN_SLIDE_TICKS = 3;
    /** Blocks are taken this far around the column (blocks, across): a free ring around the heap stays. */
    static final double SOURCE_MIN = HEAP_RING + 1.5;
    static final double SOURCE_MAX = 14;
    /** The ground is taken from its top at most this far over the foot, down to {@value #SOURCE_DEPTH} under it. */
    static final int SOURCE_HEIGHT = 3;
    static final int SOURCE_DEPTH = 48;
    /** How far a display goes down: into the block below, not flush with its top (no flicker of two faces). */
    private static final float DOWN = -0.98f;

    private final ServerLevel level;
    /**
     * How much faster and wilder it builds than a tremor of mass 1 ({@link GnawRules#speedup}; the owner, 2026-11-17:
     * merged, faster and more aggressively): blocks set off that much more often and more at a time, sliding quicker;
     * from 1 up to 3 more and more the trunk leans, and farther, more blocks stick out of it, more spikes off the heap.
     */
    double fury = 1;
    /**
     * A frenzy's build (the owner: in the frenzy more chaotically, even diagonally, to reach the player at any cost): a
     * block holds on to one it built under it aside or at a corner, or beside it at a corner, or to the ground at the
     * foot so ({@link #DIAGONAL}), sliding out of it slantwise: the heap climbs on diagonals, never waiting for the block
     * straight under; and it rises unevenly, any of the lowest {@value #FRENZY_RAGGED} + 1 layers of what is ready.
     */
    boolean frenzy;
    static final int FRENZY_RAGGED = 4;
    private static final int[][] DIAGONAL = {{1, -1, 0}, {-1, -1, 0}, {0, -1, 1}, {0, -1, -1}, {1, -1, 1},
            {-1, -1, -1}, {1, -1, -1}, {-1, -1, 1}, {1, 0, 1}, {-1, 0, -1}, {1, 0, -1}, {-1, 0, 1}};
    private int x, z, footY, topY;
    /** The heap's height, from the first top: it does not grow as the player builds higher. */
    private int heapHeight;
    /** The plan's seed, of the column: the same plan again after a raise, only taller. */
    private long seed;
    private final List<Move> moves = new ArrayList<>();
    /** Cells a block is on its way to, and those it has put a block in. */
    private final Set<BlockPos> pending = new HashSet<>();
    /** Shared by every build of the entity: what it built is never taken again (the user: it took its own pillar). */
    private final Set<BlockPos> built;
    /** Every cell to fill, the core's and the heap's; null until the first is chosen. */
    private List<BlockPos> plan;
    private final Set<BlockPos> core = new HashSet<>();
    private final Random random;
    private List<BlockPos> sources;
    /** How far out it takes the ground now ({@link #SOURCE_MAX}, farther once nothing is left there). */
    private double reach = SOURCE_MAX;
    /** Where the player was heard in order since they went aside ({@link #walkTo}). */
    private final List<BlockPos> trail = new ArrayList<>();
    /** The cells of the walkway along the trail from the core's top, and those beside it, in its order. */
    private List<BlockPos> walk = List.of();
    /** Each cell of the walkway or beside it, and the cell it slides out of. */
    private final Map<BlockPos, BlockPos> sides = new HashMap<>();
    private long nextAt;
    /** Game time it set its first block off at. */
    private long startedAt = Long.MIN_VALUE;
    /** No more blocks set off: filled up, nothing left to take, or {@link #finish}ed ({@link #stopped}). */
    private boolean done;
    private boolean stopped;
    private int placed;

    private static final class Move {
        final BlockState state;
        final BlockPos from;
        final BlockPos to;
        /** The block it comes out of where it goes: the one under it, or the walkway's beside it. */
        final BlockPos support;
        /** Ticks it sinks, and comes out. */
        final int slide;
        int ticks;
        boolean landed;
        Display.BlockDisplay shown;

        Move(BlockState state, BlockPos from, BlockPos to, BlockPos support, int slide) {
            this.state = state;
            this.from = from;
            this.to = to;
            this.support = support;
            this.slide = slide;
        }
    }

    /**
     * Around column {@code x, z}, from the layer over {@code footY} (the ground under the player) to {@code topY};
     * {@code built}: what the entity's builds have put so far, this one's added to it.
     */
    PerchBuild(ServerLevel level, int x, int z, int footY, int topY, Set<BlockPos> built) {
        this.level = level;
        this.built = built;
        this.x = x;
        this.z = z;
        this.footY = footY;
        this.topY = topY;
        this.heapHeight = (int) Math.round((topY - footY) * HEAP_SHARE);
        this.seed = BlockPos.asLong(x, footY, z);
        this.random = new Random(seed);
    }

    /** The column the core goes up (its trunk leans off it, a block or two). */
    int x() {
        return x;
    }

    int z() {
        return z;
    }

    int placed() {
        return placed;
    }

    /** Whether there is nothing to build now (all of it in place, or nothing left to take) until more comes. */
    boolean idle() {
        return done && moves.isEmpty();
    }

    /** Whether every cell of the core up to the top is filled: the pillar is wide enough to climb. */
    boolean coreFilled() {
        return plan != null && !core.isEmpty() && core.stream().noneMatch(p -> open(level.getBlockState(p)));
    }

    /**
     * The player went aside to {@code target} (the block now under their feet). Within {@value #LEG} blocks of the end
     * of the way it waits (it can get to them from there); farther, {@code target} joins the trail, the places the way
     * goes to in order from the core's top, and the way runs along it as the user put it: out of each place a trunk
     * slantwise to the next one, leaning and ragged ({@link #leg}); higher again, on out of its end. Once the core is up, every open cell of the way (a gap: the player broke it behind them, or
     * walked where it runs beside) is filled in its order, coming out of the cell before it, and around it: a 3x3 with
     * blocks sticking out around a pillar, a block each side of a bridge, coming out of it. False, changing nothing,
     * if the player got farther than {@value #MAX_STRIDE} blocks from the end of the way.
     */
    boolean walkTo(BlockPos target) {
        BlockPos start = new BlockPos(x, topY, z);
        BlockPos last = trail.isEmpty() ? start : trail.get(trail.size() - 1);
        int across = Math.max(Math.abs(target.getX() - last.getX()), Math.abs(target.getZ() - last.getZ()));
        int rise = Math.abs(target.getY() - last.getY());
        if (across > MAX_STRIDE || rise > MAX_STRIDE) {
            return false;
        }
        if (across <= LEG && rise <= LEG) {
            return true; // near the end of the way: it gets to them from there
        }
        trail.add(target);
        List<BlockPos> way = new ArrayList<>();
        BlockPos from = start;
        for (BlockPos to : trail) {
            leg(from, to, way);
            from = to;
        }
        Set<BlockPos> on = new HashSet<>(way);
        on.add(start);
        List<BlockPos> order = new ArrayList<>();
        BlockPos before = start;
        for (BlockPos w : way) {
            boolean pillar = w.getY() != before.getY(); // a cell of a pillar: the whole 3x3 around it
            sides.putIfAbsent(w, before);
            order.add(w);
            if (hang(w, w.below(), HANG_CHANCE, on, order)) {
                hang(w.below(), w.below(2), DEEP_CHANCE, on, order);
            }
            hang(w, w.above(), OVER_CHANCE, on, order);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos n = w.relative(d);
                if (!on.contains(n)) {
                    sides.putIfAbsent(n, w);
                    if (w.equals(sides.get(n))) {
                        order.add(n);
                        if (hang(n, n.below(), SIDE_UNDER_CHANCE, on, order)) {
                            hang(n.below(), n.below(2), DEEP_CHANCE, on, order);
                        }
                        hang(n, n.above(), SIDE_OVER_CHANCE, on, order);
                        BlockPos far = n.relative(d);
                        if (hang(n, far, SIDE_FAR_CHANCE, on, order)) {
                            hang(far, far.below(), SIDE_UNDER_CHANCE, on, order);
                        }
                    }
                }
                BlockPos corner = n.relative(d.getClockWise());
                if (pillar && !on.contains(corner)) {
                    sides.putIfAbsent(corner, w);
                    if (w.equals(sides.get(corner))) {
                        order.add(corner);
                    }
                }
            }
            before = w;
        }
        walk = order;
        reopen();
        return true;
    }

    /**
     * A block at {@code cell}, coming out of {@code from}, at {@code chance} (the same for the same cell every time the
     * walkway is laid again): the walkway raggeder, hanging under it and standing on it and its sides (never where
     * somebody stands: {@link #fillable}). Whether it comes out of {@code from}.
     */
    private boolean hang(BlockPos from, BlockPos cell, double chance, Set<BlockPos> on, List<BlockPos> order) {
        if (on.contains(cell) || draw(cell) >= chance) {
            return false;
        }
        sides.putIfAbsent(cell, from);
        if (!from.equals(sides.get(cell))) {
            return false;
        }
        order.add(cell);
        return true;
    }

    /**
     * The way from {@code a} (not included) to {@code b}: a trunk straight slantwise to it (the user: a very uneven
     * pillar going at a slant toward where the player builds), up and across at once, leaning a block aside now and
     * then at {@value #LEG_LEAN_CHANCE} (at most {@value #LEG_LEAN_MAX} off the straight line, back on it at {@code b}),
     * every cell touching the one before it. Drawn from the cells, so the same way again every time it is laid.
     */
    private void leg(BlockPos a, BlockPos b, List<BlockPos> out) {
        int dx = b.getX() - a.getX(), dy = b.getY() - a.getY(), dz = b.getZ() - a.getZ();
        int steps = Math.max(Math.abs(dy), Math.max(Math.abs(dx), Math.abs(dz)));
        int ox = 0, oz = 0;
        BlockPos before = a;
        for (int k = 1; k <= steps; k++) {
            double t = (double) k / steps;
            int bx = a.getX() + (int) Math.round(dx * t), by = a.getY() + (int) Math.round(dy * t);
            int bz = a.getZ() + (int) Math.round(dz * t);
            double lean = draw(new BlockPos(bx, by, bz));
            if (lean < LEG_LEAN_CHANCE) {
                int way = (int) (lean / LEG_LEAN_CHANCE * 4);
                ox += way == 0 ? 1 : way == 1 ? -1 : 0;
                oz += way == 2 ? 1 : way == 3 ? -1 : 0;
            }
            int room = Math.min(LEG_LEAN_MAX, steps - k); // back on the line at the end
            ox = Math.max(-room, Math.min(room, ox));
            oz = Math.max(-room, Math.min(room, oz));
            BlockPos p = new BlockPos(bx + ox, by, bz + oz);
            // A lean and a step the same way make two blocks: a cell between, so the trunk holds together.
            while (Math.abs(p.getX() - before.getX()) > 1 || Math.abs(p.getY() - before.getY()) > 1
                    || Math.abs(p.getZ() - before.getZ()) > 1) {
                before = new BlockPos(before.getX() + Integer.signum(p.getX() - before.getX()),
                        before.getY() + Integer.signum(p.getY() - before.getY()),
                        before.getZ() + Integer.signum(p.getZ() - before.getZ()));
                add(before, out);
            }
            add(p, out);
            before = p;
        }
    }

    /**
     * The cells from {@code a} (not included) straight to {@code b}, a step across at a time, the height spread; where
     * it rises (or falls) more than a block a step, up (down) the column first, a block at a time, so every cell
     * touches the one before it.
     */
    private static void line(BlockPos a, BlockPos b, List<BlockPos> out) {
        int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ(), steps = Math.abs(dx) + Math.abs(dz);
        int cx = a.getX(), cz = a.getZ(), cy = a.getY();
        if (steps == 0) {
            while (cy != b.getY()) {
                cy += Integer.signum(b.getY() - cy);
                add(new BlockPos(cx, cy, cz), out);
            }
            return;
        }
        for (int k = 1; k <= steps; k++) {
            int y = a.getY() + (int) Math.round((b.getY() - a.getY()) * (double) k / steps);
            while (Math.abs(y - cy) > 1) {
                cy += Integer.signum(y - cy);
                add(new BlockPos(cx, cy, cz), out);
            }
            // Across along whichever axis is further behind its share of the way.
            boolean xBehind = (long) Math.abs(cx - a.getX()) * Math.abs(dz)
                    <= (long) Math.abs(cz - a.getZ()) * Math.abs(dx);
            if (cx != b.getX() && (xBehind || cz == b.getZ())) {
                cx += Integer.signum(dx);
            } else {
                cz += Integer.signum(dz);
            }
            cy = y;
            add(new BlockPos(cx, y, cz), out);
        }
    }

    private static void add(BlockPos p, List<BlockPos> out) {
        if (!out.contains(p)) {
            out.add(p);
        }
    }

    /**
     * The player built the pillar higher: the core goes up to {@code top} (the block now under the feet), and a build
     * that had filled up goes on.
     */
    void raise(int top) {
        if (top <= topY) {
            return;
        }
        topY = top;
        plan = null;
        reopen();
    }

    /**
     * The player went aside (a bridge out of the pillar): the build goes under them, around column {@code x, z} from
     * {@code foot} (the ground there) to {@code top}; what is built stays, the blocks under way go on to their place.
     */
    void retarget(int x, int z, int foot, int top) {
        if (x == this.x && z == this.z) {
            raise(top);
            return;
        }
        this.x = x;
        this.z = z;
        footY = foot;
        topY = top;
        heapHeight = (int) Math.round((top - foot) * HEAP_SHARE);
        seed = BlockPos.asLong(x, foot, z);
        plan = null;
        sources = null;
        reach = SOURCE_MAX;
        walk = List.of();
        trail.clear();
        reopen();
    }

    private void reopen() {
        if (!stopped) {
            done = false;
        }
    }

    /** No more blocks set off; those under way go on to their place ({@link #tick} until it is over). */
    void finish() {
        stopped = done = true;
    }

    /** A guard begins anew near it: it goes on ({@link #finish} undone). */
    void resume() {
        stopped = done = false;
    }

    /**
     * Whether the column {@code x, z} with the player's feet on {@code top} is near the end of the way (or the core's
     * top): within twice {@value #MAX_STRIDE} blocks across and up; a guard begun anew goes on with it from there.
     */
    boolean near(int x, int top, int z) {
        BlockPos end = trail.isEmpty() ? new BlockPos(this.x, topY, this.z) : trail.get(trail.size() - 1);
        return Math.max(Math.abs(x - end.getX()), Math.abs(z - end.getZ())) <= 2 * MAX_STRIDE
                && Math.abs(top - end.getY()) <= 2 * MAX_STRIDE;
    }

    /**
     * True once it is over: {@link #finish}ed and every block under way in place. With nothing left to fill (or to
     * take) it is idle: more may come ({@link #raise}, {@link #walkTo}, {@link #retarget}).
     */
    boolean tick(long now) {
        for (Iterator<Move> it = moves.iterator(); it.hasNext(); ) {
            if (step(it.next())) {
                it.remove();
            }
        }
        if (!done && now >= nextAt) {
            nextAt = now + Math.max(1, (int) Math.round((MIN_INTERVAL
                    + random.nextInt(MAX_INTERVAL - MIN_INTERVAL + 1)) / fury));
            if (startedAt == Long.MIN_VALUE) {
                startedAt = now;
            }
            int atOnce = (int) Math.min(MAX_AT_ONCE * fury, (1 + (plan == null ? 0 : plan.size() / CELLS_PER_BLOCK)
                    + (int) ((now - startedAt) / SPEED_UP_TICKS)) * fury);
            for (int k = atOnce; k > 0 && !done; k--) {
                BlockPos to = nextCell();
                if (to == null) {
                    done = true;
                } else if (to == WAIT) {
                    break;
                } else {
                    BlockPos from = nextSource();
                    if (from == null) {
                        done = true;
                    } else {
                        start(from, to, now);
                    }
                }
            }
        }
        return stopped && moves.isEmpty();
    }

    /** Ends at once: every block under way is put in place (where it goes, or back where it was taken). */
    void discard() {
        for (Move m : moves) {
            if (m.shown != null) {
                m.shown.discard();
            }
            if (!m.landed) {
                if (fillable(m.to)) {
                    level.setBlock(m.to, m.state, Block.UPDATE_ALL);
                } else if (level.getBlockState(m.from).isAir()) {
                    level.setBlock(m.from, m.state, Block.UPDATE_ALL);
                }
            }
        }
        moves.clear();
        pending.clear();
        stopped = done = true;
    }

    // ---- where to ----

    private static final BlockPos WAIT = new BlockPos(0, Integer.MIN_VALUE, 0);

    /**
     * The next cell to fill: once the core is up, the first one of the walkway or beside it that is open, with the cell
     * it comes out of in place; otherwise one of the plan: open, with something to hold on to ({@link #holder}), at
     * random among the lowest {@value #RAGGED} + 1 layers of those, one of the core at {@value #CORE_FIRST}.
     * {@link #WAIT} while none is ready but blocks are on their way, null once nothing is left.
     */
    private BlockPos nextCell() {
        if (plan == null) {
            plan();
        }
        if (!walk.isEmpty() && coreFilled()) {
            for (BlockPos p : walk) {
                BlockPos from = sides.get(p);
                if (!pending.contains(p) && !pending.contains(from) && !open(level.getBlockState(from))
                        && fillable(p)) {
                    return p;
                }
            }
        }
        List<BlockPos> ready = new ArrayList<>();
        int lowest = Integer.MAX_VALUE;
        for (BlockPos p : plan) {
            if (!pending.contains(p) && fillable(p) && holder(p) != null) {
                ready.add(p);
                lowest = Math.min(lowest, p.getY());
            }
        }
        if (ready.isEmpty()) {
            return pending.isEmpty() ? null : WAIT;
        }
        int reach = lowest + (frenzy ? FRENZY_RAGGED : RAGGED);
        ready.removeIf(p -> p.getY() > reach);
        if (random.nextDouble() < CORE_FIRST) {
            List<BlockPos> cores = ready.stream().filter(core::contains).toList();
            if (!cores.isEmpty()) {
                return cores.get(random.nextInt(cores.size()));
            }
        }
        return ready.get(random.nextInt(ready.size()));
    }

    /**
     * The cells to fill, from the column's seed (the same plan again after a raise, only taller): the heap (columns of
     * random heights out to {@value #HEAP_RING}, up to {@value #HEAP_SHARE} of the pillar's height, lower the farther
     * out, at {@value #SPIKE_CHANCE} one next to the trunk nearly as high), from the ground up (where it dips under the
     * foot, from as far as {@value #DIP} down); and the trunk, a layer at a time: a 3x3 a block aside from the one
     * below at {@value #LEAN_CHANCE} (at most {@value #LEAN_MAX} from the core), with the core, the 3x3 right under the
     * player, whole in every layer (from the ground: a dip under it filled), around all of their pillar
     * ({@link #wrap}); below the top two layers a cell of the leaning 3x3 left open at {@value #HOLE_CHANCE}, a lumpy
     * shell around it (each cell of the ring at {@value #SHELL_CHANCE}) and around the core (at
     * {@value #CORE_SHELL_CHANCE}), and a block sticking out of its side at {@value #STICK_CHANCE}, a block farther at
     * {@value #BRANCH_CHANCE}: an inverted cave rather than a tower (the user).
     */
    private void plan() {
        Random r = new Random(seed);
        // The same draws as ever, against higher chances the heavier it is: one of mass 1 builds as it always did.
        double wild = Math.min(1, (fury - 1) / 2);
        double leanChance = LEAN_CHANCE + (1 - LEAN_CHANCE) * 0.5 * wild, spikeChance = SPIKE_CHANCE * (1 + 2 * wild);
        double stickChance = STICK_CHANCE + (1 - STICK_CHANCE) * 0.6 * wild, branchChance = BRANCH_CHANCE * (1 + wild);
        int leanMax = LEAN_MAX + (int) Math.round(wild);
        int height = topY - footY;
        Set<BlockPos> cells = new HashSet<>();
        for (int dz = -HEAP_RING; dz <= HEAP_RING; dz++) {
            for (int dx = -HEAP_RING; dx <= HEAP_RING; dx++) {
                double spike = r.nextDouble(), share = r.nextDouble();
                int ring = Math.max(Math.abs(dx), Math.abs(dz));
                if (ring > 1) {
                    double most = heapHeight * (1 - (ring - 1) / (double) HEAP_RING);
                    int h = Math.min(height, ring == 2 && spike < spikeChance ? heapHeight - 1 - (int) (share * 2)
                            : (int) Math.floor(share * (most + 1)));
                    int base = footY + 1;
                    while (base > footY + 1 - DIP
                            && open(level.getBlockState(new BlockPos(x + dx, base - 1, z + dz)))) {
                        base--;
                    }
                    for (int y = base; y <= footY + h; y++) {
                        cells.add(new BlockPos(x + dx, y, z + dz));
                    }
                }
            }
        }
        core.clear();
        int ox = 0, oz = 0;
        for (int h = 1; h <= height; h++) {
            double lean = r.nextDouble();
            int way = r.nextInt(4);
            if (lean < leanChance) {
                ox = Math.max(-leanMax, Math.min(leanMax, ox + (way == 0 ? 1 : way == 1 ? -1 : 0)));
                oz = Math.max(-leanMax, Math.min(leanMax, oz + (way == 2 ? 1 : way == 3 ? -1 : 0)));
            }
            boolean solid = h >= height - 1; // the top two layers whole: it comes up there, beside the player
            int y = footY + h;
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    double leanHole = r.nextDouble();
                    // The core whole, from the ground (a dip under it filled): a hole in it left the cell over it
                    // nothing to hold on to, and the core, so the walkway and coming up, never done (the user's play).
                    for (int cy = y; cy == y || h == 1 && cy > footY - DIP
                            && open(level.getBlockState(new BlockPos(x + dx, cy, z + dz))); cy--) {
                        BlockPos p = new BlockPos(x + dx, cy, z + dz);
                        cells.add(p);
                        core.add(p);
                    }
                    if (solid || leanHole >= HOLE_CHANCE) {
                        cells.add(new BlockPos(x + ox + dx, y, z + oz + dz));
                    }
                }
            }
            wrap(y, cells);
            if (!solid) {
                coreShell(y, cells);
            }
            for (int dz = -2; dz <= 2; dz++) {
                for (int dx = -2; dx <= 2; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == 2 && r.nextDouble() < SHELL_CHANCE && !solid) {
                        cells.add(new BlockPos(x + ox + dx, y, z + oz + dz));
                    }
                }
            }
            double stick = r.nextDouble(), branch = r.nextDouble();
            int side = r.nextInt(4), along = r.nextInt(3) - 1;
            if (stick < stickChance) {
                int sx = side == 0 ? 2 : side == 1 ? -2 : along, sz = side == 2 ? 2 : side == 3 ? -2 : along;
                cells.add(new BlockPos(x + ox + sx, y, z + oz + sz));
                if (branch < branchChance) {
                    cells.add(new BlockPos(x + ox + sx + Integer.signum(sx) * (Math.abs(sx) == 2 ? 1 : 0), y,
                            z + oz + sz + Integer.signum(sz) * (Math.abs(sz) == 2 ? 1 : 0)));
                }
            }
        }
        plan = new ArrayList<>(cells);
    }

    /**
     * The core wraps the player's pillar too: around each block of it in the 3x3 of the layer at {@code y} (not one
     * it built), the cells beside it (a pillar 2x2 showed through the shell, the user).
     */
    private void wrap(int y, Set<BlockPos> cells) {
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                BlockPos p = new BlockPos(x + dx, y, z + dz);
                if (open(level.getBlockState(p)) || built.contains(p)) {
                    continue;
                }
                for (int ez = -1; ez <= 1; ez++) {
                    for (int ex = -1; ex <= 1; ex++) {
                        BlockPos n = p.offset(ex, 0, ez);
                        cells.add(n);
                        core.add(n);
                    }
                }
            }
        }
    }

    /**
     * A number in [0, 1) drawn from {@code cell} and the column's seed: the same every time, unrelated cell to cell
     * (a {@code Random} seeded so gave cells one over the other the same: the shell came in stripes all the way up).
     */
    private double draw(BlockPos cell) {
        long h = cell.asLong() ^ seed;
        h = (h ^ (h >>> 33)) * 0xFF51AFD7ED558CCDL;
        h = (h ^ (h >>> 33)) * 0xC4CEB9FE1A85EC53L;
        return ((h ^ (h >>> 33)) >>> 11) * 0x1.0p-53;
    }

    /**
     * A lumpy shell around the core's outline in the layer at {@code y}: each cell beside it at
     * {@value #CORE_SHELL_CHANCE}, drawn from the cell (whatever the outline, the same cells on a raise).
     */
    private void coreShell(int y, Set<BlockPos> cells) {
        List<BlockPos> outline = new ArrayList<>();
        for (BlockPos c : core) {
            if (c.getY() == y) {
                outline.add(c);
            }
        }
        for (BlockPos c : outline) {
            for (int ez = -1; ez <= 1; ez++) {
                for (int ex = -1; ex <= 1; ex++) {
                    BlockPos n = c.offset(ex, 0, ez);
                    if (!core.contains(n) && draw(n) < CORE_SHELL_CHANCE) {
                        cells.add(n);
                    }
                }
            }
        }
    }

    /**
     * What a block at {@code p} holds on to, so it can be put there: the block under it, or else one beside it that it
     * built itself (it slides out of that one: holes and overhangs build out of what is built, never out of the
     * player's pillar; the user: a ring at their feet rose before the trunk got there); a frenzy's also one on a
     * diagonal ({@link #frenzy}); none on its way. Null if there is nothing.
     */
    private BlockPos holder(BlockPos p) {
        BlockPos below = p.below();
        if (!pending.contains(below) && !open(level.getBlockState(below))) {
            return below;
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = p.relative(d);
            if (built.contains(n) && !pending.contains(n) && !open(level.getBlockState(n))) {
                return n;
            }
        }
        if (frenzy) {
            // On diagonals, from a way of its own for each cell (drawn from it): now one corner, now another.
            int first = (int) (draw(p) * DIAGONAL.length);
            for (int k = 0; k < DIAGONAL.length; k++) {
                int[] o = DIAGONAL[(first + k) % DIAGONAL.length];
                BlockPos n = p.offset(o[0], o[1], o[2]);
                if ((built.contains(n) || n.getY() <= footY) && !pending.contains(n)
                        && !open(level.getBlockState(n))) {
                    return n;
                }
            }
        }
        return null;
    }

    private boolean fillable(BlockPos p) {
        BlockState state = level.getBlockState(p);
        return (state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty())
                && level.getEntitiesOfClass(LivingEntity.class, new AABB(p), e -> !e.isSpectator()).isEmpty();
    }

    // ---- where from ----

    /**
     * The next block to take, or null if none is left (the next layer is looked for once the top one is gone; with
     * none left, {@value #SOURCE_WIDEN} blocks farther out, up to {@value #SOURCE_FAR}).
     */
    private BlockPos nextSource() {
        while (true) {
            for (int pass = 0; pass < 2; pass++) {
                if (sources == null || sources.isEmpty()) {
                    sources = findSources();
                }
                while (!sources.isEmpty()) {
                    BlockPos p = sources.remove((int) (sources.size() * Math.pow(random.nextDouble(), SOURCE_SKEW)));
                    if (takeable(p)) {
                        if (random.nextDouble() < DIG_DEEPER) {
                            // The one under it soon too: pits of every depth rather than the ground a layer at a time.
                            sources.add(random.nextInt(Math.min(sources.size(), DIG_SOON) + 1), p.below());
                        }
                        return p;
                    }
                }
            }
            if (reach >= SOURCE_FAR) {
                return null;
            }
            reach = Math.min(SOURCE_FAR, reach + SOURCE_WIDEN);
            sources = null;
        }
    }

    /** The top of the ground in every column of the disc that may be taken, the nearest first. */
    private List<BlockPos> findSources() {
        List<BlockPos> found = new ArrayList<>();
        int r = (int) Math.ceil(reach);
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                double d = Math.hypot(dx, dz);
                if (d < SOURCE_MIN || d > reach) {
                    continue;
                }
                for (int y = footY + SOURCE_HEIGHT; y >= footY - SOURCE_DEPTH; y--) {
                    BlockPos p = new BlockPos(x + dx, y, z + dz);
                    if (!open(level.getBlockState(p))) {
                        if (takeable(p)) {
                            found.add(p);
                        }
                        break;
                    }
                }
            }
        }
        found.sort(Comparator.comparingDouble((BlockPos p) -> Math.hypot(p.getX() - x, p.getZ() - z))
                .thenComparingDouble(p -> Math.atan2(p.getZ() - z, p.getX() - x)));
        return found;
    }

    /**
     * A whole block, to stand on or to look at: mud and soul sand count, a little lower to stand on (the user: in a
     * mangrove swamp none was taken).
     */
    private boolean whole(BlockState state, BlockPos p) {
        return state.isCollisionShapeFullBlock(level, p) || state.isSolidRender(level, p);
    }

    private static boolean open(BlockState state) {
        return state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    /**
     * A whole block of the skin with open space (or a plant) over it and ground under it, as a crater would carve, and
     * no fluid beside or over it (the pit would fill).
     */
    private boolean takeable(BlockPos p) {
        if (level.isOutsideBuildHeight(p.getY()) || !level.getWorldBorder().isWithinBounds(p) || spawnProtected(p)
                || level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4) == null) {
            return false;
        }
        BlockState state = level.getBlockState(p);
        if (built.contains(p) || state.hasBlockEntity() || state.is(TremorTags.PROTECTED)
                || state.getDestroySpeed(level, p) < 0
                || state.is(Blocks.MAGMA_BLOCK) || state.is(BlockTags.LEAVES) || !state.getFluidState().isEmpty()
                || packed(state) == null || !whole(state, p)) {
            return false;
        }
        if (!open(level.getBlockState(p.above()))
                || !whole(level.getBlockState(p.below()), p.below())) {
            return false;
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (!level.getFluidState(p.relative(d)).isEmpty()) {
                return false; // the pit would fill
            }
        }
        return level.getFluidState(p.above()).isEmpty();
    }

    /**
     * What a taken block becomes in what it builds: itself, or for one that falls the stone it packs into, so nothing
     * it builds falls (the user: on sand it built nothing): {@code X_sand} into {@code X_sandstone}, gravel into
     * cobblestone, {@code X_concrete_powder} into {@code X_concrete}; null for one that falls and packs into nothing
     * (never taken).
     */
    static BlockState packed(BlockState state) {
        if (!(state.getBlock() instanceof Fallable)) {
            return state;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String path = id.getPath();
        String to = path.equals("gravel") ? "cobblestone" : path.endsWith("sand") ? path + "stone"
                : path.endsWith("_concrete_powder") ? path.substring(0, path.length() - "_powder".length()) : null;
        if (to == null) {
            return null;
        }
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(id.getNamespace(), to));
        return block == Blocks.AIR ? null : block.defaultBlockState();
    }

    private boolean spawnProtected(BlockPos p) {
        int radius = tremor.config.TremorConfig.spawnProtection(level);
        BlockPos spawn = level.getSharedSpawnPos();
        return radius > 0 && Math.max(Math.abs(p.getX() - spawn.getX()), Math.abs(p.getZ() - spawn.getZ())) <= radius;
    }

    // ---- a block on its way ----

    private void start(BlockPos from, BlockPos to, long now) {
        BlockState state = level.getBlockState(from);
        if (!level.getBlockState(from.above()).isAir()) {
            level.removeBlock(from.above(), false); // a plant on it
        }
        level.setBlock(from, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.playSound(null, from, state.getSoundType().getBreakSound(), SoundSource.BLOCKS, 0.8f, 0.6f);
        BlockPos holder = sides.containsKey(to) ? sides.get(to) : holder(to);
        int slide = Math.max(2, (int) Math.round(Math.max(MIN_SLIDE_TICKS,
                SLIDE_TICKS - (int) ((now - startedAt) / SPEED_UP_TICKS)) / fury));
        BlockState placed = packed(state);
        Move m = new Move(placed, from, to, holder != null ? holder : to.below(), slide);
        m.shown = display(level, placed, from, 0, 0, 0);
        pending.add(to);
        moves.add(m);
    }

    /** One tick of a block on its way; true once it is over. */
    private boolean step(Move m) {
        m.ticks++;
        if (m.ticks == 1) {
            slide(m.shown, 0, DOWN, 0, m.slide);
        } else if (m.ticks == m.slide + 1) {
            m.shown.discard();
            m.shown = display(level, m.state, m.to, -DOWN * (m.support.getX() - m.to.getX()),
                    -DOWN * (m.support.getY() - m.to.getY()), -DOWN * (m.support.getZ() - m.to.getZ()));
        } else if (m.ticks == m.slide + 2) {
            slide(m.shown, 0, 0, 0, m.slide);
            level.playSound(null, m.to, m.state.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.8f, 0.7f);
        } else if (m.ticks == 2 * m.slide + 2) {
            m.landed = true;
            pending.remove(m.to);
            if (fillable(m.to)) {
                level.setBlock(m.to, m.state, Block.UPDATE_ALL);
                built.add(m.to);
                placed++;
            } else if (level.getBlockState(m.from).isAir()) {
                level.setBlock(m.from, m.state, Block.UPDATE_ALL); // somebody stands there: it goes back
            }
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, m.state), m.to.getX() + 0.5,
                    m.to.getY() + 0.1, m.to.getZ() + 0.5, 8, 0.4, 0.05, 0.4, 0);
        } else if (m.ticks > 2 * m.slide + 2) {
            m.shown.discard();
            m.shown = null;
            return true;
        }
        return false;
    }

    /** A display of {@code state} at the block {@code at}, moved by {@code dx, dy, dz} (also what {@link Gnaw} eats). */
    static Display.BlockDisplay display(ServerLevel level, BlockState state, BlockPos at, float dx, float dy, float dz) {
        Display.BlockDisplay shown = new Display.BlockDisplay(EntityType.BLOCK_DISPLAY, level);
        shown.setPos(at.getX(), at.getY(), at.getZ());
        CompoundTag tag = shown.saveWithoutId(new CompoundTag());
        tag.put("block_state", NbtUtils.writeBlockState(state));
        tag.put("transformation", transformation(dx, dy, dz));
        shown.load(tag);
        level.addFreshEntity(shown);
        shown.addTag(Devour.TAG); // after it joined: a display saved mid-way does not come back
        return shown;
    }

    /** Moves the display by {@code dx, dy, dz}, smoothly over {@code ticks} on the clients (as {@code /data merge}). */
    private static void slide(Display.BlockDisplay shown, float dx, float dy, float dz, int ticks) {
        move(shown, dx, dy, dz, 1, 0, 0, 1, ticks);
    }

    /**
     * Moves the display's middle by {@code dx, dy, dz}, turned by {@code angle} radians about the level axis
     * {@code ax, az} (a unit vector) and scaled to {@code scale}, both about its middle, smoothly over {@code ticks} on
     * the clients (also what {@link Gnaw} eats: it sags, tilts and shrinks into the hill).
     */
    static void move(Display.BlockDisplay shown, float dx, float dy, float dz, float ax, float az, float angle,
                     float scale, int ticks) {
        // Turned about the axis a = (ax, 0, az) by +angle (Rodrigues, as the quaternion below turns it), the middle
        // v = (0.5, 0.5, 0.5) goes to r = v cos + (a x v) sin + a (a.v)(1 - cos); the translation brings the scaled
        // middle back to the middle, moved.
        double c = Math.cos(angle), sn = Math.sin(angle), dot = 0.5 * (ax + az);
        double rx = 0.5 * c - 0.5 * az * sn + ax * dot * (1 - c);
        double ry = 0.5 * c + 0.5 * (az - ax) * sn;
        double rz = 0.5 * c + 0.5 * ax * sn + az * dot * (1 - c);
        CompoundTag tag = shown.saveWithoutId(new CompoundTag());
        float h = (float) Math.sin(angle / 2);
        tag.put("transformation", transformation((float) (0.5 + dx - scale * rx), (float) (0.5 + dy - scale * ry),
                (float) (0.5 + dz - scale * rz), ax * h, 0, az * h, (float) Math.cos(angle / 2), scale));
        tag.putInt("interpolation_duration", ticks);
        tag.putInt("start_interpolation", 0);
        shown.load(tag);
    }

    private static CompoundTag transformation(float dx, float dy, float dz) {
        return transformation(dx, dy, dz, 0, 0, 0, 1, 1);
    }

    private static CompoundTag transformation(float dx, float dy, float dz, float qx, float qy, float qz, float qw,
                                              float scale) {
        CompoundTag t = new CompoundTag();
        t.put("translation", floats(dx, dy, dz));
        t.put("left_rotation", floats(qx, qy, qz, qw));
        t.put("right_rotation", floats(0, 0, 0, 1));
        t.put("scale", floats(scale, scale, scale));
        return t;
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float v : values) {
            list.add(FloatTag.valueOf(v));
        }
        return list;
    }
}
