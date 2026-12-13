package tremor.client.hollow;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraftforge.event.TickEvent;
import tremor.config.TremorConfig;
import tremor.core.math.Vec3;
import tremor.core.path.PathMap;
import tremor.core.shape.RippleParams;
import tremor.network.TremorHollowStatePayload;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The pulse that leads to the hearts: how far each cell of the hollow the local player is in lies from each living
 * heart along its open ways ({@link PathMap}, one per heart), walked over the client's own copy of the blocks. The
 * hearts' rings run by it instead of straight out through the rock ({@link HollowGround}, {@link HollowWake}), and the
 * beat's light is painted on the floor by it ({@link HollowPulseFloor}). Walked again {@value #REWALK_TICKS} ticks
 * after the last walk is done, as the closing fills the ways. Off the render thread: the blocks are read a few layers
 * a tick within {@link #READ_NANOS} (the client's blocks belong to the main thread), and the walks themselves run on a
 * worker; the old maps stay until the new ones are done. Off with {@code hollowSigns} off. Main thread only.
 */
public final class HollowPaths {
    /** Ticks between the end of one walk and the start of the next: the closing changes the ways slowly. */
    static final int REWALK_TICKS = 40;
    /** Time the blocks are read for in one tick, at most (one layer at least). */
    static final long READ_NANOS = 600_000;
    /**
     * Speed of a ring and of the beat's light along the ways (blocks per second): slow enough that the band of light
     * shows a head and a tail within the few blocks the fog lets one see.
     */
    static final double SPEED = 5;
    /** How long a ring along the ways runs (seconds): far enough along the longest ways at {@link #SPEED}. */
    static final double DURATION = 24;

    private static ClientLevel owner;
    /** The walked maps by heart, swapped whole when a walk is done. */
    private static Map<BlockPos, PathMap> maps = Map.of();
    private static int event;
    private static int age;
    private static int walks;
    /** The blocks being read for the next walk (open cells), or null; the next layer to read, and the box. */
    private static boolean[] reading;
    /** The shapes of the cells being read, as {@link PathMap.Cells#shape} gives them. */
    private static int[] readShapes;
    /** The highest a low block may stand a texel or two in from its cell's sides and still be lain on (texels). */
    private static final int RIMMED = 2;
    /** {@link #shape} of each block state met (-1: not yet). */
    private static final it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap<net.minecraft.world.level.block.state.BlockState>
            SHAPES = new it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap<>();

    static {
        SHAPES.defaultReturnValue(-1);
    }
    private static int readLayer, minX, minY, minZ, sx, sy, sz;
    private static List<BlockPos> readNodes = List.of();
    private static long readNanos, readMost;
    /** The walk running on a worker, or null. */
    private static CompletableFuture<Map<BlockPos, PathMap>> walking;
    private static long walkStarted;
    /** When the hollow became known and when its first maps were walked (System.nanoTime). */
    private static long knownNanos, readyNanos;
    /** Changes whenever the maps do: the vein is traced again then. */
    private static int version;
    /** The open cells the maps were walked over, the caches found among them, and where the player arrived. */
    private static PathMap.Cells walkedCells, pendingCells;
    /** The box of those cells: x, y, z and the sizes along them. */
    private static int[] walkedBox, pendingBox;
    private static List<int[]> caches = List.of(), pendingCaches = List.of();
    private static final List<int[]> readCaches = new java.util.ArrayList<>();
    private static int[] arrival;
    /** The waves along the ways come in over this long once the first maps are walked (seconds). */
    static final double COME_IN_SECONDS = 0.4;

    private HollowPaths() {
    }

    public static void onClientTick(TickEvent.ClientTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        TremorHollowStatePayload state = ClientHollow.state();
        List<BlockPos> nodes = state == null ? List.of() : nodes(state);
        if (level != owner || nodes.isEmpty() || !on() || state.event() != event) {
            knownNanos = System.nanoTime();
            owner = level;
            maps = Map.of();
            walkedCells = null;
            walkedBox = null;
            arrival = null;
            reading = null;
            readShapes = null;
            walking = null;
            event = state == null ? 0 : state.event();
            age = REWALK_TICKS;
            if (level == null || nodes.isEmpty() || !on()) {
                return;
            }
        }
        if (!nodes.containsAll(maps.keySet())) {
            // A heart broken: its map goes, the others stand.
            Map<BlockPos, PathMap> kept = new HashMap<>(maps);
            kept.keySet().retainAll(nodes);
            maps = Map.copyOf(kept);
            version++;
        }
        if (walking != null) {
            if (!walking.isDone()) {
                return;
            }
            try {
                Map<BlockPos, PathMap> walked = new HashMap<>(walking.join());
                walked.keySet().retainAll(nodes);
                if (maps.isEmpty()) {
                    readyNanos = System.nanoTime();
                    // The place the player arrived at: where they are once the hollow's blocks are first read.
                    arrival = mc.player == null ? null : new int[]{mc.player.getBlockX(), mc.player.getBlockY(),
                            mc.player.getBlockZ()};
                    tremor.Tremor.LOGGER.info("Hollow paths: first walk done {} ms after the hollow was known",
                            String.format(Locale.ROOT, "%.0f", (readyNanos - knownNanos) / 1e6));
                }
                maps = Map.copyOf(walked);
                walkedCells = pendingCells;
                walkedBox = pendingBox;
                caches = pendingCaches;
                version++;
            } catch (RuntimeException e) {
                tremor.Tremor.LOGGER.warn("Hollow paths: the walk failed", e);
            }
            if (walks++ % 15 == 0) {
                tremor.Tremor.LOGGER.info("Hollow paths walked from {} heart(s): blocks read in {} ms over ticks "
                                + "(at most {} ms in one), walked on a worker, {} ms from start to done",
                        readNodes.size(), String.format(Locale.ROOT, "%.2f", readNanos / 1e6),
                        String.format(Locale.ROOT, "%.2f", readMost / 1e6),
                        String.format(Locale.ROOT, "%.0f", (System.nanoTime() - walkStarted) / 1e6));
            }
            walking = null;
            age = 0;
        }
        if (reading == null) {
            if (++age < REWALK_TICKS && maps.keySet().containsAll(nodes)) {
                return;
            }
            int r = (int) Math.ceil(state.boxRadius());
            int cx = (int) Math.floor(state.center().x()), cy = (int) Math.floor(state.center().y());
            int cz = (int) Math.floor(state.center().z());
            int below = TremorConfig.COMMON.hollow.below.get(), above = TremorConfig.COMMON.hollow.above.get();
            minX = cx - r;
            minZ = cz - r;
            minY = Math.max(level.getMinBuildHeight(), cy - below);
            sx = 2 * r + 1;
            sz = 2 * r + 1;
            sy = Math.min(level.getMaxBuildHeight() - 1, cy + above) - minY + 1;
            reading = new boolean[sx * sy * sz];
            readShapes = new int[sx * sy * sz];
            readLayer = 0;
            readNanos = 0;
            readMost = 0;
            readNodes = List.copyOf(nodes);
            readCaches.clear();
            walkStarted = System.nanoTime();
        }
        long started = System.nanoTime();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        do {
            int y = minY + readLayer;
            int base = readLayer * sx * sz;
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++) {
                    pos.set(minX + x, y, minZ + z);
                    net.minecraft.world.level.block.state.BlockState block = level.getBlockState(pos);
                    // An event's ear is no rock but a thing standing in the way, stepped over: no web on its cell's
                    // sides in the air (the owner, 2026-11-28: «усики распознаются как блок и на них лоза проявляется»).
                    boolean open = block.getCollisionShape(level, pos).isEmpty()
                            || block.is(tremor.block.TremorBlocks.HOLLOW_EAR.get());
                    reading[base + z * sx + x] = open;
                    if (!block.isAir()) {
                        int shape = shape(block, level, pos);
                        // An open cell's block covers no face (a cobweb): only a low one lifts the web (a snow layer).
                        readShapes[base + z * sx + x] = open ? shape & ~PathMap.FULL : shape;
                    }
                    if (block.is(tremor.block.TremorBlocks.RUBBLE_CACHE.get())) {
                        readCaches.add(new int[]{minX + x, y, minZ + z});
                    }
                }
            }
            readLayer++;
        } while (readLayer < sy && System.nanoTime() - started < READ_NANOS);
        long spent = System.nanoTime() - started;
        readNanos += spent;
        readMost = Math.max(readMost, spent);
        if (readLayer < sy) {
            return;
        }
        boolean[] open = reading;
        int[] shapes = readShapes;
        int x0 = minX, y0 = minY, z0 = minZ, wx = sx, wy = sy, wz = sz;
        List<BlockPos> walkNodes = readNodes;
        reading = null;
        readShapes = null;
        PathMap.Cells cells = new PathMap.Cells() {
            @Override
            public boolean open(int x, int y, int z) {
                return x >= x0 && y >= y0 && z >= z0 && x < x0 + wx && y < y0 + wy && z < z0 + wz
                        && open[((y - y0) * wz + (z - z0)) * wx + (x - x0)];
            }

            @Override
            public int shape(int x, int y, int z) {
                return x >= x0 && y >= y0 && z >= z0 && x < x0 + wx && y < y0 + wy && z < z0 + wz
                        ? shapes[((y - y0) * wz + (z - z0)) * wx + (x - x0)] : 0;
            }
        };
        pendingCells = cells;
        pendingBox = new int[]{x0, y0, z0, wx, wy, wz};
        pendingCaches = List.copyOf(readCaches);
        walking = CompletableFuture.supplyAsync(() -> {
            Map<BlockPos, PathMap> walked = new HashMap<>();
            for (BlockPos node : walkNodes) {
                walked.put(node, PathMap.walk(cells, x0, y0, z0, x0 + wx - 1, y0 + wy - 1, z0 + wz - 1,
                        node.getX(), node.getY(), node.getZ()));
            }
            return walked;
        }, Util.backgroundExecutor());
    }

    /**
     * The block's shape for {@link PathMap.Cells#shape}, by its outline: the sides it is full on (vanilla's face-full
     * test), and the height of a low block lying flat over the floor of its cell, all of it (a carpet, moss carpet, a
     * snow layer, a bottom slab) or, no higher than {@link #RIMMED} texels, all but a rim of a texel (a pressure plate, a
     * lily pad: {@link PathMap#RIM}), or all of it up to some height with something on it (a lectern's foot); a stair by
     * the eighths of its cell it fills, its step's quarters as it faces and turns a corner, upside down too
     * ({@link PathMap#STAIR}, {@link PathMap#HANG}); a top slab by its upper half. Kept by block state. A
     * plant (tall grass, a tall flower, a large fern, a crop, an azalea: a bush to the game) is none: its box is a whole
     * block or a layer over the floor though nothing of it is there to lie on, so the strands go on along the ground
     * under it (the owner, 2026-12-13: «на большую траву ложиться лоза. и наверное на другие подобные растения тоже»).
     * So is a block higher than that a texel in from its sides (a chest, an ender chest, a cake): taken for a low one,
     * its strands climbed its corners a texel off it and lay over its lid (the owner, 2026-12-13, with a picture of a
     * chest: «а ещё есть баг до сих пор с лозой»); now they go on along the ground under it.
     */
    public static int shape(net.minecraft.world.level.block.state.BlockState block, net.minecraft.world.level.BlockGetter level,
                            BlockPos pos) {
        if (block.isSolidRender(level, pos)) {
            return PathMap.FULL; // most of them, at once (the game keeps it)
        }
        if (block.getBlock() instanceof net.minecraft.world.level.block.BushBlock) {
            return 0;
        }
        int shape = SHAPES.getInt(block);
        if (shape >= 0) {
            return shape;
        }
        net.minecraft.world.phys.shapes.VoxelShape outline = block.getShape(level, pos);
        shape = 0;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            if (net.minecraft.world.level.block.Block.isFaceFull(outline, d)) {
                shape |= 1 << d.ordinal();
            }
        }
        int low = 0;
        if (!outline.isEmpty() && outline.toAabbs().size() == 1) {
            net.minecraft.world.phys.AABB box = outline.bounds();
            int top = (int) Math.round(box.maxY * 16);
            double least = top <= RIMMED ? 0.875 : 0.999; // a rim only on a plate: a chest is a texel in, and none
            low = box.minY == 0 && top < 16 && box.getXsize() >= least && box.getZsize() >= least ? top : 0;
            shape |= low > 0 && box.getXsize() < 0.999 ? PathMap.RIM : 0;
        }
        if (low == 0 && !outline.isEmpty()) {
            // A stair as it stands, of eighths of the cell: its lower half and the quarters of its step over it, or
            // upside down its upper half and the quarters of its step under it (the owner, 2026-12-13: «тот же баг с
            // лестницами там не учитывается из разное состояние верхней части и он будто полублок»); a top slab.
            int lower = 0, upper = 0;
            for (int k = 0; k < 8 && lower >= 0; k++) {
                double x = (k & 1) / 2.0, z = (k >> 1 & 1) / 2.0, y = (k >> 2) / 2.0;
                net.minecraft.world.phys.shapes.VoxelShape eighth = net.minecraft.world.phys.shapes.Shapes.box(x, y, z,
                        x + 0.5, y + 0.5, z + 0.5);
                boolean all = !net.minecraft.world.phys.shapes.Shapes.joinIsNotEmpty(eighth, outline,
                        net.minecraft.world.phys.shapes.BooleanOp.ONLY_FIRST);
                if (all) {
                    upper |= (k >> 2) << (k & 3);
                    lower |= (1 - (k >> 2)) << (k & 3);
                } else if (net.minecraft.world.phys.shapes.Shapes.joinIsNotEmpty(eighth, outline,
                        net.minecraft.world.phys.shapes.BooleanOp.AND)) {
                    lower = -1; // a part of an eighth: no stair
                }
            }
            if (lower == 15 && upper != 15) {
                low = 8;
                shape |= upper << PathMap.STAIR;
            } else if (upper == 15 && lower >= 0 && lower != 15) {
                shape |= PathMap.HANG | lower << PathMap.STAIR;
            }
        }
        // Or the floor of the cell all covered up to some height, something on it (a lectern's foot).
        for (int h = 15; low == 0 && h > 0 && (shape & 3) == 1; h--) {
            if (!net.minecraft.world.phys.shapes.Shapes.joinIsNotEmpty(net.minecraft.world.phys.shapes.Shapes.box(0, 0, 0,
                    1, h / 16.0, 1), outline, net.minecraft.world.phys.shapes.BooleanOp.ONLY_FIRST)) {
                low = h;
            }
        }
        shape |= low << PathMap.LOW;
        SHAPES.put(block, shape);
        return shape;
    }

    /** The hearts whose rings run along the ways: every living one, in the order they beat in. */
    static List<BlockPos> nodes(TremorHollowStatePayload state) {
        return state.nodes();
    }

    /** Whether the signs of the way are on (the client config {@code hollowSigns}). */
    public static boolean on() {
        return TremorConfig.CLIENT.hollowSigns.get();
    }

    /**
     * Whether the ground's ring wave runs along the ways (the client config {@code hollowWave}, off by default: the
     * owner wants to try the hollow without the swelling; the vein is the sign).
     */
    public static boolean wave() {
        return TremorConfig.CLIENT.hollowWave.get();
    }

    /** Changes whenever the maps do. */
    static int version() {
        return version;
    }

    /** The open cells the maps were walked over (false outside their box), or null. */
    static PathMap.Cells cells() {
        return walkedCells;
    }

    /** The box of {@link #cells}: x, y, z and the sizes along them; null with them. */
    static int[] box() {
        return walkedBox;
    }

    /** The caches among the cells the maps were walked over, block x, y, z each. */
    static List<int[]> caches() {
        return caches;
    }

    /** Where the player arrived (block x, y, z), or null before the first maps. */
    static int[] arrival() {
        return arrival;
    }

    /** Whether the rings run along the ways now: on, and walked for at least one heart. */
    public static boolean ready() {
        return !maps.isEmpty();
    }

    /**
     * The crest and trough of a ring along the ways (blocks): a narrower crest stands sharper against the still ground
     * than the open ring's.
     */
    static final double WAVELENGTH = 4;

    /** A ring of a heart as it runs along the ways when they are walked ({@link #SPEED}, {@link #DURATION}). */
    public static RippleParams ring(RippleParams ring) {
        return ready() ? new RippleParams(ring.amplitude(), SPEED, WAVELENGTH, ring.waves(), DURATION,
                ring.fadePower()) : ring;
    }

    /**
     * Share of their height the hearts' waves show now, 0..1: with the signs on they run along the ways only, so none
     * shows until the first maps are walked (half a second or so after arrival), and they come in smoothly then
     * instead of jumping from straight rings to rings along the ways; with the signs off, all of it (straight rings).
     */
    public static double shown() {
        if (!on()) {
            return 1;
        }
        if (!ready() || !wave()) {
            return 0;
        }
        double s = Math.min(1, (System.nanoTime() - readyNanos) / 1e9 / COME_IN_SECONDS);
        return s * s * (3 - 2 * s);
    }

    /** Seconds since the hollow became known to the client. */
    static double sinceKnown() {
        return (System.nanoTime() - knownNanos) / 1e9;
    }

    /** The walked map of the heart at {@code node}, or null. */
    static PathMap map(BlockPos node) {
        return maps.get(node);
    }

    /**
     * Distance in blocks along the open ways from the heart whose centre is {@code node} to the cell at {@code x, y,
     * z}; NaN if not known.
     */
    public static double at(Vec3 node, double x, double y, double z) {
        PathMap m = maps.get(BlockPos.containing(node.x(), node.y(), node.z()));
        return m == null ? Double.NaN : m.at(x, y, z);
    }
}
