package tremor.lair;

import java.util.HashSet;
import java.util.Set;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import tremor.Tremor;
import tremor.core.lair.LairShape;
import tremor.core.math.SeedMix;
import tremor.lair.WorldLairData.Lair;

/**
 * The lairs of the world's generation ({@link LairStructure}): their registration, and their adoption. A generated lair
 * costs nothing until a player first comes near it (into a chunk within {@link #REACH} chunks of one its box covers);
 * then it is taken into {@link WorldLairData} as a lair carved and asleep, once (it is known by its mouth, after a
 * restart too), and {@link WorldLairs} runs it as any other. Its caches are filled then, on the server's own thread.
 * Each chunk of a lair, as it first loads whole, has its seal and walls shut again ({@link LairStructure.Piece#shut}).
 */
public final class LairGen {
    private static final DeferredRegister<StructureType<?>> TYPES = DeferredRegister.create(Registries.STRUCTURE_TYPE,
            Tremor.MODID);
    private static final DeferredRegister<StructurePieceType> PIECES = DeferredRegister.create(Registries.STRUCTURE_PIECE,
            Tremor.MODID);
    public static final DeferredHolder<StructureType<?>, StructureType<LairStructure>> TYPE = TYPES.register("lair",
            () -> () -> LairStructure.CODEC);
    public static final DeferredHolder<StructurePieceType, StructurePieceType> PIECE = PIECES.register("lair",
            () -> (StructurePieceType.ContextlessType) LairStructure.Piece::new);
    public static final ResourceKey<Structure> LAIR = ResourceKey.create(Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "lair"));
    /** A player this many chunks from a chunk of a lair's box adopts it (some 80 blocks: before it wakes, at 64). */
    static final int REACH = 5;

    /** The starts already looked at since the server started (chunk positions): each is looked up once. */
    private static final Set<Long> SEEN = new HashSet<>();
    /** Chunks of a lair just generated and loaded whole, to be shut on the next tick ({@link #shut}); so many a tick at most. */
    private static final java.util.Queue<Long> FRESH = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final int SHUT_A_TICK = 8;
    /** The cost of shutting, told in the log now and then: chunks, nanoseconds, the longest, blocks built up. */
    private static long shutChunks, shutNanos, shutWorst, shutBlocks;

    private LairGen() {
    }

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
        PIECES.register(modBus);
    }

    public static void registerGame(IEventBus game) {
        game.addListener(LairGen::onServerTick);
        game.addListener(LairGen::onChunkLoad);
        game.addListener((ServerStoppedEvent event) -> {
            SEEN.clear();
            FRESH.clear();
        });
        game.addListener((net.neoforged.neoforge.event.RegisterCommandsEvent event) -> event.getDispatcher().register(
                net.minecraft.commands.Commands.literal("tremor").requires(s -> s.hasPermission(2))
                        .then(net.minecraft.commands.Commands.literal("lairgen").then(net.minecraft.commands.Commands
                                .literal("check").executes(ctx -> check(ctx.getSource())))
                                .then(net.minecraft.commands.Commands.literal("look").then(net.minecraft.commands.Commands
                                        .argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                        .executes(ctx -> look(ctx.getSource(), net.minecraft.commands.arguments.coordinates
                                                .BlockPosArgument.getBlockPos(ctx, "pos")))))
                                .then(net.minecraft.commands.Commands.literal("go").executes(ctx -> go(ctx.getSource()))))));
    }

    /**
     * {@code /tremor lairgen go}: high over the start of the generated lair nearest the player, as {@code /locate} finds
     * it (a script cannot read the coordinates {@code /locate} gives); it is adopted a second after its chunks are in.
     */
    private static int go(net.minecraft.commands.CommandSourceStack source)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = player.serverLevel();
        var lair = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getHolder(LAIR).orElse(null);
        var found = lair == null ? null : level.getChunkSource().getGenerator().findNearestMapStructure(level,
                net.minecraft.core.HolderSet.direct(lair), player.blockPosition(), 100, false);
        if (found == null) {
            source.sendFailure(net.minecraft.network.chat.Component.literal("No lair of the world's generation near"));
            return 0;
        }
        BlockPos at = found.getFirst();
        player.teleportTo(level, at.getX() + 0.5, 200, at.getZ() + 0.5, Set.of(), player.getYRot(), 60);
        source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("Over the start of a generated lair at "
                + at.getX() + " " + at.getZ()), false);
        return 1;
    }

    /**
     * A chunk of the overworld just generated, loaded whole (all the chunks round it have had their features, which
     * reach a chunk across: nothing lays more into it): if a lair runs through it, it is shut on the next tick.
     */
    private static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkEvent.Load event) {
        if (!event.isNewChunk() || !(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) {
            return;
        }
        Structure lair = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(LAIR);
        if (lair != null && !event.getChunk().getReferencesForStructure(lair).isEmpty()) {
            FRESH.add(event.getChunk().getPos().toLong());
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().getLevel(Level.OVERWORLD);
        Structure lair = level == null ? null
                : level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(LAIR);
        if (lair == null) {
            return; // taken out by a datapack
        }
        for (int n = 0; n < SHUT_A_TICK && !FRESH.isEmpty(); n++) {
            shut(level, lair, FRESH.poll());
        }
        if (event.getServer().getTickCount() % 20 != 7) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            ChunkPos at = player.chunkPosition();
            for (int cx = at.x - REACH; cx <= at.x + REACH; cx++) {
                for (int cz = at.z - REACH; cz <= at.z + REACH; cz++) {
                    ChunkAccess chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) {
                        continue;
                    }
                    LongSet starts = chunk.getReferencesForStructure(lair);
                    for (long start : starts) {
                        if (SEEN.add(start)) {
                            adopt(level, lair, new ChunkPos(start));
                        }
                    }
                }
            }
        }
        WorldLairData data = WorldLairData.get(level);
        for (Lair l : data.lairs()) {
            if (l.formed && !l.spent && level.players().stream().anyMatch(p ->
                    WorldLairs.about(l, p.getX(), p.getZ(), WorldLairs.ACTIVE))) {
                fill(level, l);
            }
        }
    }

    /** The lairs running through chunk {@code at}, just loaded whole, are shut there ({@link LairStructure.Piece#shut}). */
    private static void shut(ServerLevel level, Structure structure, long at) {
        ChunkPos pos = new ChunkPos(at);
        ChunkAccess chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
        if (chunk == null) {
            return; // shortcut: unloaded again within a tick of loading, it is not shut; rare, a pass at a later load if it shows
        }
        long begun = System.nanoTime();
        int blocks = 0;
        for (long start : chunk.getReferencesForStructure(structure)) {
            StructureStart s = level.getChunk(ChunkPos.getX(start), ChunkPos.getZ(start), ChunkStatus.STRUCTURE_STARTS)
                    .getStartForStructure(structure);
            if (s != null && s.isValid() && !s.getPieces().isEmpty() && s.getPieces().get(0) instanceof LairStructure.Piece p) {
                blocks += p.shut(level, pos);
            }
        }
        long took = System.nanoTime() - begun;
        shutChunks++;
        shutNanos += took;
        shutWorst = Math.max(shutWorst, took);
        shutBlocks += blocks;
        if (blocks > 0 || shutChunks % 16 == 1) {
            Tremor.LOGGER.info("Lairs shut as their chunks load: chunk {} {}, {} blocks built up; {} chunks so far, {} ms a"
                    + " chunk, {} ms the longest, {} blocks in all", pos.x, pos.z, blocks, shutChunks,
                    String.format(java.util.Locale.ROOT, "%.2f", shutNanos / 1e6 / shutChunks),
                    String.format(java.util.Locale.ROOT, "%.2f", shutWorst / 1e6), shutBlocks);
        }
    }

    /** The lair started in {@code chunk} becomes one of {@link WorldLairData}, if it is not one yet. */
    private static void adopt(ServerLevel level, Structure structure, ChunkPos chunk) {
        StructureStart start = level.getChunk(chunk.x, chunk.z, ChunkStatus.STRUCTURE_STARTS).getStartForStructure(structure);
        if (start == null || !start.isValid() || start.getPieces().isEmpty()
                || !(start.getPieces().get(0) instanceof LairStructure.Piece p)) {
            return;
        }
        WorldLairData data = WorldLairData.get(level);
        if (data.lairs().stream().anyMatch(l -> l.x == p.x && l.y == p.y && l.z == p.z)) {
            return; // adopted before (a restart since)
        }
        LairShape shape = p.plan().shape();
        Lair lair = data.add(p.x, p.y, p.z, p.seed, shape, p.chambers, p.sleepers, p.sentries, p.caches,
                level.getGameTime());
        lair.formed = true;
        data.setDirty();
        Tremor.LOGGER.info("World lair #{} of the world's generation adopted at {} {} {} (seed {}, heart at {})", lair.id,
                lair.x, lair.y, lair.z, lair.seed, WorldLairs.heart(lair).toShortString());
    }

    /**
     * {@code /tremor lairgen check}: the nearest lair's shape against the world: how many of its cells of air are
     * open there, and a plan from above ({@code lairgen-plan-<id>.png} in the game's folder): on the left the shape
     * alone, on the right what of it is open in the world, both coloured by depth; red where the shape has air and
     * the world has a block (the socket, the caches and their rubble stand in the air by design).
     */
    private static int check(net.minecraft.commands.CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        net.minecraft.world.phys.Vec3 at = source.getPosition();
        Lair lair = WorldLairData.get(level).lairs().stream()
                .min(java.util.Comparator.comparingDouble(l -> l.distance(at.x, at.z))).orElse(null);
        if (lair == null) {
            source.sendFailure(net.minecraft.network.chat.Component.literal("No lair adopted yet"));
            return 0;
        }
        LairShape shape = WorldLairs.shape(lair);
        int w = shape.max[0] - shape.min[0] + 1, d = shape.max[2] - shape.min[2] + 1, scale = 4;
        int[][] top = new int[w][d], open = new int[w][d];
        boolean[][] wrong = new boolean[w][d];
        int air = 0, opened = 0, unloaded = 0;
        java.util.Set<Long> laid = new HashSet<>(); // the socket and the caches with their rubble stand in the air by design
        shape.socket.forEach(s -> laid.add(LairShape.key(s[0], s[1], s[2])));
        laid.add(LairShape.key(shape.heartAt[0], shape.heartAt[1], shape.heartAt[2]));
        for (int[] c : shape.caches) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = 0; dy <= 1; dy++) {
                        laid.add(LairShape.key(c[0] + dx, c[1] + dy, c[2] + dz));
                    }
                }
            }
        }
        StringBuilder odd = new StringBuilder();
        java.util.Map<String, Integer> kinds = new java.util.TreeMap<>();
        int strays = 0;
        for (long key : shape.air.keySet()) {
            int[] c = LairShape.cell(key);
            int i = c[0] - shape.min[0], j = c[2] - shape.min[2], up = c[1] - shape.min[1] + 1;
            top[i][j] = Math.max(top[i][j], up);
            BlockPos pos = WorldLairs.at(lair, c[0], c[1], c[2]);
            air++;
            if (!level.isLoaded(pos)) {
                unloaded++;
            } else if (level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
                opened++;
                open[i][j] = Math.max(open[i][j], up);
            } else {
                wrong[i][j] = true;
                if (!laid.contains(key)) {
                    kinds.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos)
                            .getBlock()).toString(), 1, Integer::sum);
                    if (strays++ < 8) {
                        odd.append(' ').append(pos.toShortString()).append(' ').append(
                                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()));
                    }
                }
            }
        }
        // Its walls under the mouth's level open in the world (a cave's air, a structure's corridor, water, a thing not a
        // whole block): an opening into it from outside, which its generation shuts (LairStructure: point 3 of
        // briefs/fixes-nests.md).
        tremor.core.lair.LairCells lc = new tremor.core.lair.LairCells(shape);
        int openings = 0;
        StringBuilder where = new StringBuilder();
        java.util.Map<String, Integer> through = new java.util.TreeMap<>();
        for (int i = lc.seal; i < lc.walls; i++) {
            int[] c = LairShape.cell(lc.cells[i]);
            BlockPos pos = WorldLairs.at(lair, c[0], c[1], c[2]);
            if (c[1] >= 0 || !level.isLoaded(pos)) {
                continue;
            }
            net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
            if (state.getFluidState().isEmpty() && state.isCollisionShapeFullBlock(level, pos)) {
                continue;
            }
            through.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), 1, Integer::sum);
            if (openings++ < 8) {
                where.append(' ').append(pos.toShortString());
            }
        }
        int span = shape.max[1] - shape.min[1] + 1;
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage((2 * w + 3) * scale, (d + 2) * scale,
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(new java.awt.Color(24, 24, 24));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < d; j++) {
                for (int half = 0; half < 2; half++) {
                    int up = half == 0 ? top[i][j] : open[i][j];
                    if (half == 1 && wrong[i][j] && open[i][j] == 0) {
                        g.setColor(new java.awt.Color(220, 30, 30));
                    } else if (up > 0) {
                        int v = 60 + 195 * up / span; // the deeper, the darker
                        g.setColor(new java.awt.Color(v, v, Math.min(255, v + 30)));
                    } else {
                        continue;
                    }
                    g.fillRect((1 + i + half * (w + 1)) * scale, (1 + j) * scale, scale, scale);
                }
            }
        }
        g.dispose();
        java.nio.file.Path file = level.getServer().getServerDirectory().resolve("lairgen-plan-" + lair.id + ".png");
        try {
            javax.imageio.ImageIO.write(img, "png", file.toFile());
        } catch (java.io.IOException e) {
            Tremor.LOGGER.warn("lairgen check: cannot write {}", file, e);
        }
        String text = String.format(java.util.Locale.ROOT,
                "Lair #%d (seed %d): %d of %d cells of its air open in the world, %d not loaded, %d blocked, %d of them"
                        + " not the socket nor a cache's%s %s; %d cells of its walls under its mouth open (an opening into it)%s %s;"
                        + " plan %s",
                lair.id, lair.seed, opened, air, unloaded, air - opened - unloaded, strays, odd, kinds, openings, where,
                through, file.toAbsolutePath());
        Tremor.LOGGER.info(text);
        source.sendSuccess(() -> net.minecraft.network.chat.Component.literal(text), false);
        return opened;
    }

    /**
     * {@code /tremor lairgen look <pos>} (films): the player stood with their eyes in the nearest lair's open air two to
     * four blocks from {@code pos}, the nearest such, looking at it.
     */
    private static int look(net.minecraft.commands.CommandSourceStack source, BlockPos target)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ServerLevel level = player.serverLevel();
        Lair lair = WorldLairData.get(level).lairs().stream()
                .min(java.util.Comparator.comparingDouble(l -> l.distance(target.getX(), target.getZ()))).orElse(null);
        if (lair == null) {
            source.sendFailure(net.minecraft.network.chat.Component.literal("No lair adopted yet"));
            return 0;
        }
        LairShape shape = WorldLairs.shape(lair);
        BlockPos best = null;
        double nearest = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(target.offset(-4, -4, -4), target.offset(4, 4, 4))) {
            double d = Math.sqrt(p.distSqr(target));
            if (d >= 2 && d < nearest && shape.air(p.getX() - lair.x, p.getY() - lair.y, p.getZ() - lair.z)
                    && level.getBlockState(p).isAir()) {
                nearest = d;
                best = p.immutable();
            }
        }
        if (best == null) {
            source.sendFailure(net.minecraft.network.chat.Component.literal("No open air of the lair by " + target.toShortString()));
            return 0;
        }
        double dx = target.getX() - best.getX(), dy = target.getY() - best.getY(), dz = target.getZ() - best.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz)), pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        player.teleportTo(level, best.getX() + 0.5, best.getY() + 0.5 - player.getEyeHeight(), best.getZ() + 0.5, Set.of(), yaw, pitch);
        String text = "Eyes at " + best.toShortString() + " in lair #" + lair.id + "'s air, looking at " + target.toShortString();
        source.sendSuccess(() -> net.minecraft.network.chat.Component.literal(text), false);
        return 1;
    }

    /** The caches of {@code lair} laid empty at generation, whose chunks are in, are filled (the belly's old loot). */
    private static void fill(ServerLevel level, Lair lair) {
        LairShape shape = WorldLairs.shape(lair);
        for (int i = 0; i < shape.caches.size(); i++) {
            int[] c = shape.caches.get(i);
            BlockPos pos = WorldLairs.at(lair, c[0], c[1], c[2]);
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof tremor.block.RubbleCacheBlockEntity cache)
                    || !cache.stacks().isEmpty()) {
                continue;
            }
            var table = level.getServer().reloadableRegistries().getLootTable(WorldLairs.CACHE_LOOT);
            cache.add(table.getRandomItems(new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
                    .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN,
                            net.minecraft.world.phys.Vec3.atCenterOf(pos))
                    .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.CHEST),
                    SeedMix.of(lair.seed, 0xCAC0 + i)));
            Tremor.LOGGER.info("World lair #{}: cache {} filled, {} stacks", lair.id, i + 1, cache.stacks().size());
        }
    }
}
