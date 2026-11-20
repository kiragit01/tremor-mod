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

    private LairGen() {
    }

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
        PIECES.register(modBus);
    }

    public static void registerGame(IEventBus game) {
        game.addListener(LairGen::onServerTick);
        game.addListener((ServerStoppedEvent event) -> SEEN.clear());
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 7) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(Level.OVERWORLD);
        Structure lair = level == null ? null
                : level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(LAIR);
        if (lair == null) {
            return; // taken out by a datapack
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
                    WorldLairs.about(l, WorldLairs.shape(l), p.getX(), p.getZ(), WorldLairs.ACTIVE))) {
                fill(level, l);
            }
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
