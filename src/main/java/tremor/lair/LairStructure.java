package tremor.lair;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.config.TremorConfig;
import tremor.config.WorldLairConfig;
import tremor.core.lair.LairCells;
import tremor.core.lair.LairShape;
import tremor.core.math.SeedMix;

/**
 * The lair as a structure of the world's generation ({@code tremor:lair}, {@code data/tremor/worldgen}): there from the
 * start in ground nobody has been to, found by {@code /locate structure tremor:lair}. Its one piece carves, chunk by
 * chunk as the world generates, the cells of the lair's {@link LairShape} that fall in the chunk, by the rules of
 * a lair carved over the ticks ({@link WorldLairs}), from the seed alone and only inside the chunk being generated;
 * it takes any ground (terracotta, mud, tuff as well as stone) but goes round the pieces of other structures and
 * anything that holds things.
 * It becomes a live lair of {@link WorldLairData} when a player first comes near ({@link LairGen}).
 */
public final class LairStructure extends Structure {
    public static final MapCodec<LairStructure> CODEC = simpleCodec(LairStructure::new);
    /** A lair's start and all of its cells must lie within this many chunks of each other (vanilla's reach for references). */
    static final int CHUNKS = 8;

    public LairStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    public StructureType<?> type() {
        return LairGen.TYPE.get();
    }

    /**
     * A mouth somewhere in the chunk on dry ground, the whole lair under it within the world and within reach of the
     * start, no cave of it in the deep dark (where the ancient cities are), its mouth dry and its way not drowned in
     * the ground's own water; else no lair here.
     */
    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext ctx) {
        WorldLairConfig config = TremorConfig.COMMON.worldLair;
        if (!config.enabled.get()) {
            return Optional.empty();
        }
        ChunkPos chunk = ctx.chunkPos();
        int x = chunk.getMinBlockX() + ctx.random().nextInt(16), z = chunk.getMinBlockZ() + ctx.random().nextInt(16);
        long seed = ctx.random().nextLong();
        ChunkGenerator gen = ctx.chunkGenerator();
        int y = gen.getFirstFreeHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, ctx.heightAccessor(), ctx.randomState());
        NoiseColumn column = gen.getBaseColumn(x, z, ctx.heightAccessor(), ctx.randomState());
        BlockState ground = column.getBlock(y - 1);
        if (ground.isAir() || !ground.getFluidState().isEmpty() || !column.getBlock(y).getFluidState().isEmpty()) {
            return Optional.empty();
        }
        int chambers = config.chambers.get(), sleepers = config.sleepers.get(), sentries = config.sentries.get(),
                caches = config.caches.get();
        // A shape that can be walked and lies within the start's reach: the next seed till one does (as WorldLairs.make).
        Plan plan = plan(seed, chambers, sleepers, sentries, caches);
        for (int t = 0; t < 8 && !fits(plan, x, z, chunk); t++) {
            plan = plan(++seed, chambers, sleepers, sentries, caches);
        }
        LairShape shape = plan.shape;
        if (!fits(plan, x, z, chunk) || y + shape.min[1] < ctx.heightAccessor().getMinBuildHeight() + 6
                || y + LairShape.MOUTH_CLEAR >= ctx.heightAccessor().getMaxBuildHeight()) {
            return Optional.empty();
        }
        for (LairShape.Chamber c : shape.chambers) {
            if (ctx.biomeSource().getNoiseBiome(QuartPos.fromBlock(x + c.x), QuartPos.fromBlock(y + c.y),
                    QuartPos.fromBlock(z + c.z), ctx.randomState().sampler()).is(Biomes.DEEP_DARK)) {
                return Optional.empty();
            }
        }
        // The ground's own water along the way (the aquifers; the base column knows no lakes nor carvers' caves): none
        // near the mouth, little elsewhere. What there is is sealed off by the carving.
        int samples = 0, wet = 0;
        for (int i = 0; i < shape.route.size(); i += 8) {
            double[] p = shape.route.get(i);
            int px = (int) Math.floor(p[0]), py = (int) Math.floor(p[1]), pz = (int) Math.floor(p[2]);
            BlockState at = gen.getBaseColumn(x + px, z + pz, ctx.heightAccessor(), ctx.randomState()).getBlock(y + py);
            samples++;
            if (!at.getFluidState().isEmpty()) {
                if (py > -8) {
                    return Optional.empty();
                }
                wet++;
            }
        }
        if (wet * 4 > samples) {
            return Optional.empty();
        }
        int[] sizes = {chambers, sleepers, sentries, caches};
        long chosen = seed;
        return Optional.of(new GenerationStub(new BlockPos(x, y, z),
                builder -> builder.addPiece(new Piece(x, y, z, chosen, sizes, shape))));
    }

    /** Whether the shape can be walked and all its cells lie within {@link #CHUNKS} of the start's chunk. */
    private static boolean fits(Plan plan, int x, int z, ChunkPos chunk) {
        LairShape shape = plan.shape;
        return plan.passable && (x + shape.min[0] - 1 >> 4) >= chunk.x - CHUNKS && (x + shape.max[0] + 1 >> 4) <= chunk.x + CHUNKS
                && (z + shape.min[2] - 1 >> 4) >= chunk.z - CHUNKS && (z + shape.max[2] + 1 >> 4) <= chunk.z + CHUNKS;
    }

    // ---- the shape, worked out once for all the chunks of a lair ----

    /** A lair's shape and its cells, shared by the generation's threads (neither changes once made). */
    record Plan(LairShape shape, LairCells cells, boolean passable) {
    }

    private static final Map<String, Plan> PLANS = new LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Plan> eldest) {
            return size() > 12;
        }
    };

    static Plan plan(long seed, int chambers, int sleepers, int sentries, int caches) {
        String key = seed + "/" + chambers + "/" + sleepers + "/" + sentries + "/" + caches;
        synchronized (PLANS) {
            Plan plan = PLANS.get(key);
            if (plan == null) {
                LairShape shape = new LairShape(seed, chambers, sleepers, sentries, caches);
                plan = new Plan(shape, new LairCells(shape), shape.passable());
                PLANS.put(key, plan);
            }
            return plan;
        }
    }

    // ---- the cost, told in the log now and then ----

    private static final AtomicLong CHUNKS_CARVED = new AtomicLong(), NANOS = new AtomicLong(), WORST = new AtomicLong();

    /** The one piece of a lair: its mouth, seed and sizes; it carves what of the lair falls in each chunk. */
    public static final class Piece extends StructurePiece {
        final int x, y, z;
        final long seed;
        final int chambers, sleepers, sentries, caches;

        Piece(int x, int y, int z, long seed, int[] sizes, LairShape shape) {
            super(LairGen.PIECE.get(), 0, new BoundingBox(x + shape.min[0] - 1, y + shape.min[1] - 1,
                    z + shape.min[2] - 1, x + shape.max[0] + 1, y + shape.max[1] + 1, z + shape.max[2] + 1));
            this.x = x;
            this.y = y;
            this.z = z;
            this.seed = seed;
            chambers = sizes[0];
            sleepers = sizes[1];
            sentries = sizes[2];
            caches = sizes[3];
        }

        public Piece(CompoundTag tag) {
            super(LairGen.PIECE.get(), tag);
            x = tag.getInt("MouthX");
            y = tag.getInt("MouthY");
            z = tag.getInt("MouthZ");
            seed = tag.getLong("Seed");
            chambers = tag.getInt("Chambers");
            sleepers = tag.getInt("Sleepers");
            sentries = tag.getInt("Sentries");
            caches = tag.getInt("Caches");
        }

        @Override
        protected void addAdditionalSaveData(StructurePieceSerializationContext ctx, CompoundTag tag) {
            tag.putInt("MouthX", x);
            tag.putInt("MouthY", y);
            tag.putInt("MouthZ", z);
            tag.putLong("Seed", seed);
            tag.putInt("Chambers", chambers);
            tag.putInt("Sleepers", sleepers);
            tag.putInt("Sentries", sentries);
            tag.putInt("Caches", caches);
        }

        Plan plan() {
            return LairStructure.plan(seed, chambers, sleepers, sentries, caches);
        }

        @Override
        public void postProcess(WorldGenLevel level, StructureManager structures, ChunkGenerator gen, RandomSource random,
                                BoundingBox box, ChunkPos chunk, BlockPos pivot) {
            long begun = System.nanoTime();
            // The pieces of the other structures here (a mineshaft's corridors, a stronghold's rooms, an ancient city, a
            // trial chamber): the lair goes round them, whatever they are made of.
            java.util.List<BoundingBox> others = new java.util.ArrayList<>();
            for (net.minecraft.world.level.levelgen.structure.StructureStart start
                    : structures.startsForStructure(chunk, s -> !(s instanceof LairStructure))) {
                for (StructurePiece piece : start.getPieces()) {
                    if (piece.getBoundingBox().intersects(box)) {
                        others.add(piece.getBoundingBox());
                    }
                }
            }
            carve(level, box, others);
            long took = System.nanoTime() - begun;
            long n = CHUNKS_CARVED.incrementAndGet(), all = NANOS.addAndGet(took);
            WORST.accumulateAndGet(took, Math::max);
            if (n % 64 == 1) {
                Tremor.LOGGER.info("Lairs at generation: {} chunks carved, {} ms a chunk, {} ms the longest",
                        n, String.format(java.util.Locale.ROOT, "%.2f", all / 1e6 / n),
                        String.format(java.util.Locale.ROOT, "%.2f", WORST.get() / 1e6));
            }
        }

        /** What of the lair lies in {@code box} (one chunk) is carved: walls, air, then the socket, the heart, the caches. */
        private void carve(WorldGenLevel level, BoundingBox box, java.util.List<BoundingBox> others) {
            Plan plan = plan();
            LairShape shape = plan.shape;
            LairCells cells = plan.cells;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            BlockState oiled = TremorBlocks.OILED_STONE.get().defaultBlockState();
            cells.in(box.minX() - x, box.minZ() - z, box.maxX() - x, box.maxZ() - z, i -> {
                int[] c = LairShape.cell(cells.cells[i]);
                pos.set(x + c[0], y + c[1], z + c[2]);
                if (!box.isInside(pos) || inside(others, pos)) {
                    return;
                }
                BlockState was = level.getBlockState(pos);
                boolean wet = !was.getFluidState().isEmpty();
                // The ground as generation left it, whatever it is (terracotta, mud, tuff...), but what holds things.
                if (!carvable(level, pos, was)) {
                    return;
                }
                if (i >= cells.walls) {
                    if (!was.isAir()) {
                        level.setBlock(pos, (c[1] < 0 ? Blocks.CAVE_AIR : Blocks.AIR).defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                    return;
                }
                // As WorldLairs.carve: what would flow or fall in is sealed, a hole under a floor floored, the rest
                // the ground as it is, black where the oil has soaked it.
                boolean floor = shape.air(c[0], c[1] + 1, c[2]);
                boolean open = !wet && was.getCollisionShape(level, pos).isEmpty();
                if (wet || was.getBlock() instanceof net.minecraft.world.level.block.FallingBlock
                        || open && floor && c[1] < -3
                        || !open && !was.is(TremorBlocks.OILED_STONE.get())
                        && WorldLairs.oiled(shape, seed, c[0], c[1], c[2], cells.zones[i], floor)) {
                    level.setBlock(pos, oiled, Block.UPDATE_CLIENTS);
                }
            });
            BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
            java.util.function.Predicate<int[]> byFinger = WorldLairs.byFinger(shape, seed);
            for (int i = 0; i < shape.socket.size(); i++) {
                int[] s = shape.socket.get(i);
                // The stalk under the heart is the creature's flesh; of the mound, one block in three (none by a finger).
                if (i < 2 || !byFinger.test(s)) {
                    set(level, box, others, s, i < 2 || Math.floorMod(SeedMix.of(seed, LairShape.key(s[0], s[1], s[2])), 3) == 0
                            ? flesh : oiled);
                }
            }
            for (tremor.core.lair.Grip.Finger finger : tremor.core.lair.Grip.fingers(shape, seed)) {
                tremor.block.LairGripBlock.whole(finger, (c, state) -> set(level, box, others, c, state));
            }
            set(level, box, others, shape.heartAt, TremorBlocks.LAIR_HEART.get().defaultBlockState());
            for (int i = 0; i < shape.caches.size(); i++) {
                int[] c = shape.caches.get(i);
                if (!shape.air(c[0], c[1], c[2]) || shape.air(c[0], c[1] - 1, c[2])) {
                    continue;
                }
                // Rubble heaped round it, a cell's share of it by the cell's own number (the same whichever chunk).
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int bx = c[0] + dx, bz = c[2] + dz;
                        java.util.Random r = new java.util.Random(SeedMix.of(seed ^ 0xCA7E, LairShape.key(bx, c[1], bz)));
                        if ((dx != 0 || dz != 0) && r.nextDouble() < 0.6 && shape.air(bx, c[1], bz)
                                && !shape.air(bx, c[1] - 1, bz)) {
                            set(level, box, others, new int[]{bx, c[1], bz}, rubble(r));
                            if (r.nextDouble() < 0.3 && shape.air(bx, c[1] + 1, bz)) {
                                set(level, box, others, new int[]{bx, c[1] + 1, bz}, rubble(r));
                            }
                        }
                    }
                }
                // Filled when the lair is adopted (LairGen): its loot is rolled on the server's own thread.
                set(level, box, others, c, TremorBlocks.RUBBLE_CACHE.get().defaultBlockState());
                java.util.Random r = new java.util.Random(SeedMix.of(seed, 0xCAC1 + i));
                if (r.nextBoolean()) {
                    set(level, box, others, new int[]{c[0], c[1] + 1, c[2]}, rubble(r)); // half buried
                }
            }
        }

        private void set(WorldGenLevel level, BoundingBox box, java.util.List<BoundingBox> others, int[] c,
                         BlockState state) {
            BlockPos pos = new BlockPos(x + c[0], y + c[1], z + c[2]);
            if (box.isInside(pos) && !inside(others, pos) && carvable(level, pos, level.getBlockState(pos))) {
                level.setBlock(pos, state, Block.UPDATE_CLIENTS);
            }
        }
    }

    private static boolean inside(java.util.List<BoundingBox> boxes, BlockPos pos) {
        for (BoundingBox b : boxes) {
            if (b.isInside(pos)) {
                return true;
            }
        }
        return false;
    }

    /** As WorldLairs' own: not the unbreakable, nothing holding things, not the mod's blocks (but its oiled stone). */
    static boolean carvable(WorldGenLevel level, BlockPos pos, BlockState state) {
        return state.getDestroySpeed(level, pos) >= 0 && !state.hasBlockEntity()
                && (state.is(TremorBlocks.OILED_STONE.get()) || !Tremor.MODID.equals(
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace()));
    }

    /** A block of a cache's rubble, as WorldLairs': mostly gravel, some cobbled deepslate and tuff. */
    static BlockState rubble(java.util.Random random) {
        int roll = random.nextInt(20);
        return (roll < 3 ? Blocks.TUFF : roll < 8 ? Blocks.COBBLED_DEEPSLATE : Blocks.GRAVEL).defaultBlockState();
    }
}
