package tremor.lair;

import java.util.LinkedHashMap;
import java.util.List;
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
 * it takes any ground (terracotta, mud, tuff as well as stone) and is laid over whatever else the generation put there
 * (a mineshaft's corridor, a stronghold's room: the owner, 2026-12-06, a mineshaft through a lair's roof, «думаю лучше
 * любое что угодно такое пусть перекрывается»), all but anything that holds things and the unbreakable. What the
 * chunks beside lay into it after it (their features reach a chunk across) is shut as the chunk first loads whole
 * ({@link Piece#shut}). It becomes a live lair of {@link WorldLairData} when a player first comes near ({@link LairGen}).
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
        // A shape that can be walked and lies within the start's reach, cut by no ravine or big cave of the world's:
        // the next seed till one is (as WorldLairs.make; each seed turns the lair another way).
        Map<Long, NoiseColumn> columns = new java.util.HashMap<>();
        long begun = System.nanoTime();
        List<double[]> ravines = ravines(ctx, x, z);
        Plan plan = plan(seed, chambers, sleepers, sentries, caches);
        boolean ok = fits(plan, x, z, chunk) && whole(ctx, plan, x, y, z, ravines, columns, seed);
        for (int t = 0; t < 8 && !ok; t++) {
            plan = plan(++seed, chambers, sleepers, sentries, caches);
            ok = fits(plan, x, z, chunk) && whole(ctx, plan, x, y, z, ravines, columns, seed);
        }
        LairShape shape = plan.shape;
        Tremor.LOGGER.debug("Lair start at {} {}: {} in {} ms", x, z, ok ? "seed " + seed : "no seed whole",
                (System.nanoTime() - begun) / 1_000_000);
        if (!ok || y + shape.min[1] < ctx.heightAccessor().getMinBuildHeight() + 6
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

    /**
     * Whether no ravine of the world's (vanilla's canyon carvers, {@link #ravines}) nor a big cave of its noise (seen in
     * the base columns, one in 64) cuts the lair's rock at {@code x, y, z}: its seal and walls under the mouth's
     * level. A small cave across a passage may; it is built up as the lair forms ({@code WorldLairs.seal}).
     */
    private static boolean whole(GenerationContext ctx, Plan plan, int x, int y, int z, List<double[]> ravines,
                                 Map<Long, NoiseColumn> columns, long seed) {
        LairCells cells = plan.cells;
        LairShape shape = plan.shape;
        int cut = 0, sampled = 0, open = 0;
        for (double[] r : ravines) {
            // a step of a ravine: its middle and its reach across and up, against the lair's box first
            if (r[0] + r[3] < x + shape.min[0] - LairCells.SEAL || r[0] - r[3] > x + shape.max[0] + LairCells.SEAL
                    || r[2] + r[3] < z + shape.min[2] - LairCells.SEAL || r[2] - r[3] > z + shape.max[2] + LairCells.SEAL
                    || r[1] + r[4] < y + shape.min[1] - LairCells.SEAL || r[1] - r[4] > y) {
                continue;
            }
            for (int i = 0; i < cells.cells.length; i++) {
                int[] c = LairShape.cell(cells.cells[i]);
                double dx = (x + c[0] + 0.5 - r[0]) / r[3], dy = (y + c[1] - 0.5 - r[1]) / r[4], dz = (z + c[2] + 0.5 - r[2]) / r[3];
                if (c[1] < 0 && dx * dx + dz * dz + dy * dy < 1 && ++cut > RAVINE_MOST) {
                    break;
                }
            }
        }
        if (cut > RAVINE_MOST) {
            Tremor.LOGGER.info("Lair start at {} {}: seed {} cut by a ravine ({} of its cells), turned another way", x, z, seed, cut);
            PASSED.incrementAndGet();
            return false;
        }
        for (int i = 0; i < cells.walls; i++) {
            int[] c = LairShape.cell(cells.cells[i]);
            if (c[1] >= 0 || Math.floorMod(x + c[0], CAVE_SAMPLE) != 0 || Math.floorMod(z + c[2], CAVE_SAMPLE) != 0) {
                continue;
            }
            int wx = x + c[0], wz = z + c[2];
            NoiseColumn column = columns.computeIfAbsent(ChunkPos.asLong(wx, wz), k -> ctx.chunkGenerator().getBaseColumn(wx, wz,
                    ctx.heightAccessor(), ctx.randomState()));
            sampled++;
            if (column.getBlock(y + c[1]).isAir() && ++open * CAVE_SAMPLE * CAVE_SAMPLE > WorldLairs.OPEN_MOST) {
                break; // enough to tell
            }
        }
        if (open * CAVE_SAMPLE * CAVE_SAMPLE > WorldLairs.OPEN_MOST) {
            Tremor.LOGGER.info("Lair start at {} {}: seed {} cut by a big cave (about {} cells open where its rock would"
                    + " be, of {} looked at), turned another way", x, z, seed, open * CAVE_SAMPLE * CAVE_SAMPLE, sampled);
            PASSED.incrementAndGet();
            return false;
        }
        return true;
    }

    /** More of a lair's cells than this in a ravine and it is not placed so; one column in this many either way looked at for caves. */
    static final int RAVINE_MOST = 40, CAVE_SAMPLE = 8;
    /** Seeds passed over for a ravine or a cave since the game started (told now and then). */
    static final AtomicLong PASSED = new AtomicLong();

    /**
     * The ravines vanilla will carve near a lair whose mouth is at {@code x, z} (its canyon carvers run after a structure
     * is placed, so the base columns do not show them): for each chunk within their reach, each canyon carver of the
     * chunk's biome as {@code NoiseBasedChunkGenerator.applyCarvers} seeds it, and if it starts there, its path as
     * {@code CanyonWorldCarver} walks it: each step it carves {x, y, z, reach across, reach up and down}.
     */
    private static List<double[]> ravines(GenerationContext ctx, int x, int z) {
        List<double[]> steps = new java.util.ArrayList<>();
        ChunkGenerator gen = ctx.chunkGenerator();
        net.minecraft.world.level.levelgen.WorldGenerationContext height = new net.minecraft.world.level.levelgen
                .WorldGenerationContext(gen, ctx.heightAccessor());
        net.minecraft.world.level.levelgen.WorldgenRandom random = new net.minecraft.world.level.levelgen.WorldgenRandom(
                new net.minecraft.world.level.levelgen.LegacyRandomSource(0));
        int reach = CHUNKS + 8; // a lair lies within CHUNKS of its start; a carver reaches 8 chunks from its own
        for (int cx = (x >> 4) - reach; cx <= (x >> 4) + reach; cx++) {
            for (int cz = (z >> 4) - reach; cz <= (z >> 4) + reach; cz++) {
                var biome = ctx.biomeSource().getNoiseBiome(QuartPos.fromBlock(cx << 4), 0, QuartPos.fromBlock(cz << 4),
                        ctx.randomState().sampler());
                int l = 0;
                for (var holder : gen.getBiomeGenerationSettings(biome).getCarvers(
                        net.minecraft.world.level.levelgen.GenerationStep.Carving.AIR)) {
                    var carver = holder.value();
                    random.setLargeFeatureSeed(ctx.seed() + l++, cx, cz);
                    if (carver.config() instanceof net.minecraft.world.level.levelgen.carver.CanyonCarverConfiguration config
                            && carver.isStartChunk(random)) {
                        canyon(steps, config, height, random, carver.worldCarver().getRange(), cx, cz);
                    }
                }
            }
        }
        return steps;
    }

    /** One canyon's path from chunk {@code cx, cz}, as {@code CanyonWorldCarver.carve} and {@code doCarve} walk it. */
    private static void canyon(List<double[]> steps, net.minecraft.world.level.levelgen.carver.CanyonCarverConfiguration config,
                               net.minecraft.world.level.levelgen.WorldGenerationContext height, RandomSource random,
                               int range, int cx, int cz) {
        int length = (range * 2 - 1) * 16;
        double x = (cx << 4) + random.nextInt(16);
        double y = config.y.sample(random, height);
        double z = (cz << 4) + random.nextInt(16);
        float yaw = random.nextFloat() * (float) (Math.PI * 2);
        float pitch = config.verticalRotation.sample(random);
        double ratio = config.yScale.sample(random);
        float thickness = config.shape.thickness.sample(random);
        int count = (int) ((float) length * config.shape.distanceFactor.sample(random));
        RandomSource r = RandomSource.create(random.nextLong());
        for (int j = 0; j < height.getGenDepth(); j++) {
            if (j == 0 || r.nextInt(config.shape.widthSmoothness) == 0) {
                r.nextFloat(); // its width factors, drawn as it draws them
                r.nextFloat();
            }
        }
        float f = 0, f1 = 0;
        for (int i = 0; i < count; i++) {
            double across = 1.5 + (double) (net.minecraft.util.Mth.sin((float) i * (float) Math.PI / (float) count) * thickness);
            double up = across * ratio;
            across *= config.shape.horizontalRadiusFactor.sample(r);
            float g = 1.0F - net.minecraft.util.Mth.abs(0.5F - (float) i / (float) count) * 2.0F;
            up = (double) (config.shape.verticalRadiusDefaultFactor + config.shape.verticalRadiusCenterFactor * g) * up
                    * (double) net.minecraft.util.Mth.randomBetween(r, 0.75F, 1.0F);
            float f2 = net.minecraft.util.Mth.cos(pitch), f3 = net.minecraft.util.Mth.sin(pitch);
            x += (double) (net.minecraft.util.Mth.cos(yaw) * f2);
            y += (double) f3;
            z += (double) (net.minecraft.util.Mth.sin(yaw) * f2);
            pitch *= 0.7F;
            pitch += f1 * 0.05F;
            yaw += f * 0.05F;
            f1 *= 0.8F;
            f *= 0.5F;
            f1 += (r.nextFloat() - r.nextFloat()) * r.nextFloat() * 2.0F;
            f += (r.nextFloat() - r.nextFloat()) * r.nextFloat() * 4.0F;
            if (r.nextInt(4) != 0) {
                steps.add(new double[]{x, y, z, across, up + 1.5});
            }
        }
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
            // Round its seal too (LairCells.SEAL deep beyond its air), or the chunks just past its walls never carve it.
            super(LairGen.PIECE.get(), 0, new BoundingBox(x + shape.min[0] - LairCells.SEAL, y + shape.min[1] - LairCells.SEAL,
                    z + shape.min[2] - LairCells.SEAL, x + shape.max[0] + LairCells.SEAL, y + shape.max[1] + LairCells.SEAL,
                    z + shape.max[2] + LairCells.SEAL));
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
            Plan plan = plan();
            cells(level, box, plan.cells.cells.length, Block.UPDATE_CLIENTS);
            laid(level, box, Block.UPDATE_CLIENTS);
            long took = System.nanoTime() - begun;
            long n = CHUNKS_CARVED.incrementAndGet(), all = NANOS.addAndGet(took);
            WORST.accumulateAndGet(took, Math::max);
            if (n % 64 == 1) {
                Tremor.LOGGER.info("Lairs at generation: {} chunks carved, {} ms a chunk, {} ms the longest; {} seeds"
                        + " passed over for a ravine or a cave", n, String.format(java.util.Locale.ROOT, "%.2f", all / 1e6 / n),
                        String.format(java.util.Locale.ROOT, "%.2f", WORST.get() / 1e6), PASSED.get());
            }
        }

        /**
         * What of the lair lies in chunk {@code chunk}, loaded whole for the first time, is laid again over what the
         * generation of the chunks beside it put there after it was carved (a geode's shell and hollow, a dungeon, a
         * lake: their features reach a chunk across, and a chunk is whole only once all round it have had theirs), by the
         * same rule: its seal and walls, its air, then what stands in its air. The blocks changed.
         */
        int shut(net.minecraft.server.level.ServerLevel level, ChunkPos chunk) {
            BoundingBox box = new BoundingBox(chunk.getMinBlockX(), level.getMinBuildHeight(), chunk.getMinBlockZ(),
                    chunk.getMaxBlockX(), level.getMaxBuildHeight() - 1, chunk.getMaxBlockZ());
            if (!box.intersects(getBoundingBox())) {
                return 0;
            }
            int changed = cells(level, box, plan().cells.cells.length, WorldLairs.FLAGS);
            laid(level, box, WorldLairs.FLAGS);
            return changed;
        }

        /**
         * The cells of the lair numbered under {@code upTo} that lie in {@code box} (one chunk) are carved: its seal and
         * walls ({@link LairCells#walls} of them), then its air. The blocks changed.
         */
        private int cells(WorldGenLevel level, BoundingBox box, int upTo, int flags) {
            Plan plan = plan();
            LairShape shape = plan.shape;
            LairCells cells = plan.cells;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int[] changed = {0};
            cells.in(box.minX() - x, box.minZ() - z, box.maxX() - x, box.maxZ() - z, i -> {
                int[] c = LairShape.cell(cells.cells[i]);
                pos.set(x + c[0], y + c[1], z + c[2]);
                if (i >= upTo || !box.isInside(pos)) {
                    return;
                }
                BlockState was = level.getBlockState(pos);
                // The ground as generation left it, whatever it is (terracotta, mud, tuff...), but what holds things.
                if (!carvable(level, pos, was)) {
                    return;
                }
                if (i >= cells.walls) {
                    if (!was.isAir()) {
                        level.setBlock(pos, (c[1] < 0 ? Blocks.CAVE_AIR : Blocks.AIR).defaultBlockState(), flags);
                        changed[0]++;
                    }
                    return;
                }
                // As WorldLairs.carve: its seal and walls whole under the mouth's level, the world's caves and what else
                // the generation opened there built up.
                BlockState now = WorldLairs.seal(level, pos, was, shape, seed, c, cells.zones[i], i >= cells.seal, true);
                if (now != null && now != was) {
                    level.setBlock(pos, now, flags);
                    changed[0]++;
                }
            });
            return changed[0];
        }

        /** What stands in the lair's air in {@code box} (one chunk) is laid, set with {@code flags}: the socket, the heart, the caches. */
        private void laid(WorldGenLevel level, BoundingBox box, int flags) {
            Plan plan = plan();
            LairShape shape = plan.shape;
            BlockState flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
            java.util.Set<Long> blocks = tremor.core.lair.Grip.socket(shape, seed);
            for (int i = 0; i < shape.socket.size(); i++) {
                int[] s = shape.socket.get(i);
                long key = LairShape.key(s[0], s[1], s[2]);
                BlockPos at = new BlockPos(x + s[0], y + s[1], z + s[2]);
                // The stalk under the heart is the creature's flesh; of the mound, one block in three, the rest the
                // ground's own rock (the oil painted on it, as WorldLairs lays it); none by a finger. Only what is in
                // this chunk: the rock is told by its neighbours.
                if (blocks.contains(key) && box.isInside(at)) {
                    set(level, box, flags, s, i < 2 || Math.floorMod(SeedMix.of(seed, key), 3) == 0 ? flesh
                            : WorldLairs.sealing(level, at));
                }
            }
            set(level, box, flags, shape.heartAt, TremorBlocks.LAIR_HEART.get().defaultBlockState());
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
                            set(level, box, flags, new int[]{bx, c[1], bz}, rubble(r));
                            if (r.nextDouble() < 0.3 && shape.air(bx, c[1] + 1, bz)) {
                                set(level, box, flags, new int[]{bx, c[1] + 1, bz}, rubble(r));
                            }
                        }
                    }
                }
                // Filled when the lair is adopted (LairGen): its loot is rolled on the server's own thread.
                set(level, box, flags, c, TremorBlocks.RUBBLE_CACHE.get().defaultBlockState());
                java.util.Random r = new java.util.Random(SeedMix.of(seed, 0xCAC1 + i));
                if (r.nextBoolean()) {
                    set(level, box, flags, new int[]{c[0], c[1] + 1, c[2]}, rubble(r)); // half buried
                }
            }
        }

        private void set(WorldGenLevel level, BoundingBox box, int flags, int[] c, BlockState state) {
            BlockPos pos = new BlockPos(x + c[0], y + c[1], z + c[2]);
            if (box.isInside(pos) && carvable(level, pos, level.getBlockState(pos))) {
                level.setBlock(pos, state, flags);
            }
        }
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
