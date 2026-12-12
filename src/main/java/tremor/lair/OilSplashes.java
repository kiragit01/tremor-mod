package tremor.lair;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.core.lair.OilSplash;
import tremor.network.TremorSplashPayload;

/**
 * The oil splashes round the living lairs ({@link OilSplash}), the server's side: which lairs each player's client
 * draws them round, and the spots broken clean. A splash lies where the seed puts it and is never saved; only a block
 * broken (by a player, or blown up) under one is: its place is kept in a small set a chunk ({@link Data}), sent to the
 * clients near, and the drops of its column are gone at that floor for good (a block put back there brings nothing
 * back).
 */
public final class OilSplashes {
    /** Lairs this far from a player (blocks, across, past the splashes' reach) are told to their client. */
    private static final int TOLD = OilSplash.REACH + 64;
    /** The spots cleaned in the chunks this far from a player's (chunks) are told to their client. */
    private static final int CHUNKS = 5;
    /** What each player's client was told last (its hash), and who is due a word now (a spot cleaned near). */
    private static final Map<UUID, Integer> TOLD_HASH = new HashMap<>();
    /** The texels of the splashes looked at for a broken block, by their id (a few hundred at most). */
    private static final Map<Long, long[]> TEXELS = new HashMap<>();

    private OilSplashes() {
    }

    public static void register(net.neoforged.bus.api.IEventBus game) {
        game.addListener(OilSplashes::onServerTick);
        game.addListener(EventPriority.LOWEST, OilSplashes::onBreak);
        game.addListener(EventPriority.LOWEST, OilSplashes::onExplosion);
        game.addListener((ServerStoppedEvent event) -> {
            TOLD_HASH.clear();
            TEXELS.clear();
        });
        // Its client forgets the splashes as it logs out: told again as it comes back (on a server that runs on, one who
        // came back saw none till a lair or a cleaned spot near them changed).
        game.addListener((net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) ->
                TOLD_HASH.remove(event.getEntity().getUUID()));
    }

    /** The spots broken clean, a set of block places ({@link BlockPos#asLong}) a chunk, kept with the overworld. */
    static final class Data extends SavedData {
        private static final String NAME = Tremor.MODID + "_oil_splashes";
        private static final Factory<Data> FACTORY = new Factory<>(Data::new, Data::load);
        final Long2ObjectOpenHashMap<LongOpenHashSet> chunks = new Long2ObjectOpenHashMap<>();

        static Data get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
        }

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            ListTag list = tag.getList("Cleaned", Tag.TAG_LONG_ARRAY);
            for (int i = 0; i < list.size(); i++) {
                for (long pos : ((LongArrayTag) list.get(i)).getAsLongArray()) {
                    data.add(pos);
                }
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (LongOpenHashSet set : chunks.values()) {
                list.add(new LongArrayTag(set.toLongArray()));
            }
            tag.put("Cleaned", list);
            return tag;
        }

        boolean add(long pos) {
            BlockPos p = BlockPos.of(pos);
            return chunks.computeIfAbsent(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4), k -> new LongOpenHashSet())
                    .add(pos);
        }
    }

    private static void onBreak(BlockEvent.BreakEvent event) {
        if (!event.isCanceled() && event.getLevel() instanceof ServerLevel level) {
            broken(level, event.getPos());
        }
    }

    private static void onExplosion(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level) {
            for (BlockPos pos : event.getAffectedBlocks()) {
                broken(level, pos);
            }
        }
    }

    /**
     * {@code pos} is being broken: if a splash lies on its top (open air over it, a splash's texels on its column), its
     * place is kept clean for good. Before the block goes (its state is still there).
     */
    static void broken(ServerLevel level, BlockPos pos) {
        if (level.dimension() != Level.OVERWORLD || level.getBlockState(pos).isAir()) {
            return;
        }
        BlockPos over = pos.above();
        BlockState above = level.getBlockState(over);
        if (!above.getCollisionShape(level, over).isEmpty() || !above.getFluidState().isEmpty()) {
            return; // no top face open to the air: nothing lies on it
        }
        if (!covered(level, pos.getX(), pos.getZ())) {
            return;
        }
        Data data = Data.get(level);
        if (data.add(pos.asLong())) {
            data.setDirty();
            TOLD_HASH.clear(); // everyone near is told on the next turn
        }
    }

    /** Whether a splash of a living lair lies on block column {@code x, z}. */
    static boolean covered(ServerLevel level, int x, int z) {
        for (FarBeat.Found lair : FarBeat.living(level, x, z, OilSplash.REACH)) {
            long seed = seed(lair);
            for (OilSplash.Mark m : OilSplash.marks(seed, lair.heart().getX() + 0.5, lair.heart().getZ() + 0.5,
                    x - OilSplash.SPAN, z - OilSplash.SPAN, x + 1 + OilSplash.SPAN, z + 1 + OilSplash.SPAN)) {
                if (TEXELS.size() > 512) {
                    TEXELS.clear();
                }
                if (OilSplash.covers(TEXELS.computeIfAbsent(m.id(), k -> OilSplash.texels(m)), x, z)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The seed of a lair's splashes: from its mouth, the same on every side. */
    static long seed(FarBeat.Found lair) {
        return tremor.core.math.SeedMix.of(lair.mouth().asLong(), 0x5B1A);
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 10 != 3) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(Level.OVERWORLD);
        if (level == null) {
            return;
        }
        Data data = Data.get(level);
        for (ServerPlayer player : level.players()) {
            LongArrayList lairs = new LongArrayList();
            for (FarBeat.Found f : FarBeat.living(level, player.getX(), player.getZ(), TOLD)) {
                if (Math.hypot(f.heart().getX() - player.getX(), f.heart().getZ() - player.getZ()) <= TOLD) {
                    lairs.add(f.heart().getX());
                    lairs.add(f.heart().getZ());
                    lairs.add(seed(f));
                }
            }
            LongArrayList cleaned = new LongArrayList();
            ChunkPos at = player.chunkPosition();
            for (int cx = at.x - CHUNKS; cx <= at.x + CHUNKS; cx++) {
                for (int cz = at.z - CHUNKS; cz <= at.z + CHUNKS; cz++) {
                    LongOpenHashSet set = data.chunks.get(ChunkPos.asLong(cx, cz));
                    if (set != null) {
                        cleaned.addAll(set);
                    }
                }
            }
            long[] l = lairs.toLongArray(), c = cleaned.toLongArray();
            java.util.Arrays.sort(c);
            int hash = 31 * java.util.Arrays.hashCode(l) + java.util.Arrays.hashCode(c);
            Integer last = TOLD_HASH.put(player.getUUID(), hash);
            if (last == null || last != hash) {
                PacketDistributor.sendToPlayer(player, new TremorSplashPayload(l, c));
            }
        }
    }

    // ---- commands, for the pictures and tests ----

    /** {@code /tremor lair splash go <surface|cave|above> [sector]}, {@code break}, {@code restore}. */
    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("splash")
                .then(Commands.literal("go").then(Commands.argument("where", StringArgumentType.word())
                        .executes(ctx -> go(ctx, StringArgumentType.getString(ctx, "where"), -1))
                        .then(Commands.argument("sector", IntegerArgumentType.integer(0, 2)).executes(ctx -> go(ctx,
                                StringArgumentType.getString(ctx, "where"), IntegerArgumentType.getInteger(ctx, "sector"))))))
                .then(Commands.literal("break").executes(OilSplashes::breakIt))
                .then(Commands.literal("restore").executes(OilSplashes::restore));
    }

    /** The last splash gone to: its block under its start, and what stood there. */
    private static BlockPos lastBlock;
    private static BlockState lastState;

    /**
     * To the nearest splash with clear ground round it (bare first, no grass over it; then any): {@code surface} or
     * {@code cave} from {@link #STAND} blocks beside it looking at it (across its way), {@code above} straight over it
     * looking down, north up; with a {@code sector} (0, 1, 2), only one drawn out within that third of the compass
     * (so three of them show three angles).
     */
    private static int go(CommandContext<CommandSourceStack> ctx, String where, int sector)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        if (where.equals("dozen")) { // high over the side of the nearest living lair's heart, where they lie thickest
            FarBeat.Found lair = FarBeat.living(level, player.getX(), player.getZ(), OilSplash.REACH).stream()
                    .min(java.util.Comparator.comparingDouble(f -> f.heart().distToCenterSqr(player.position()))).orElse(null);
            if (lair == null) {
                return 0;
            }
            // Of eight places round it, the one with the most splashes on dry ground within 40 blocks ahead of it.
            double bx = 0, bz = 0;
            float yaw = 0;
            int most = -1;
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4, x = lair.heart().getX() + 0.5 + 40 * Math.cos(a), z = lair.heart().getZ() + 0.5 + 40 * Math.sin(a);
                int count = 0;
                for (OilSplash.Mark m : OilSplash.marks(seed(lair), lair.heart().getX() + 0.5, lair.heart().getZ() + 0.5,
                        x - 40, z - 40, x + 40, z + 40)) {
                    int mx = (int) Math.floor(m.x()), mz = (int) Math.floor(m.z());
                    // ahead: toward the heart from here
                    if ((m.x() - x) * -Math.cos(a) + (m.z() - z) * -Math.sin(a) > 0 && Math.hypot(m.x() - x, m.z() - z) < 40
                            && level.getHeight(Heightmap.Types.OCEAN_FLOOR, mx, mz)
                            == level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, mx, mz)) {
                        count++;
                    }
                }
                if (count > most) {
                    most = count;
                    bx = x;
                    bz = z;
                    yaw = (float) Math.toDegrees(Math.atan2(Math.cos(a), -Math.sin(a))); // facing the heart
                }
            }
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(bx), (int) Math.floor(bz));
            player.teleportTo(level, bx, top + 14, bz, java.util.Set.of(), yaw, 45);
            ctx.getSource().sendSuccess(() -> Component.literal("Over the side of the heart at " + lair.heart().toShortString()),
                    false);
            return 1;
        }
        double best = Double.MAX_VALUE;
        double[] stand = null;
        for (int pass = 0; pass < 2 && stand == null; pass++) {
            for (FarBeat.Found lair : FarBeat.living(level, player.getX(), player.getZ(), OilSplash.REACH)) {
                for (OilSplash.Mark m : OilSplash.marks(seed(lair), lair.heart().getX() + 0.5, lair.heart().getZ() + 0.5,
                        player.getX() - 200, player.getZ() - 200, player.getX() + 200, player.getZ() + 200)) {
                    double d = Math.hypot(m.x() - player.getX(), m.z() - player.getZ());
                    double turn = Math.floorMod(Math.round(Math.toDegrees(m.angle())), 360);
                    if (d >= best || sector >= 0 && (int) (turn / 120) != sector
                            || !level.isLoaded(BlockPos.containing(m.x(), 0, m.z()))) {
                        continue;
                    }
                    double[] s = standBy(level, new double[]{m.x(), m.z(), m.angle()}, where, pass == 0);
                    if (s != null) {
                        best = d;
                        stand = s;
                    }
                }
            }
        }
        if (stand == null) {
            ctx.getSource().sendFailure(Component.literal("No splash with a place to stand for " + where + " near"));
            return 0;
        }
        player.teleportTo(level, stand[0], stand[1], stand[2], java.util.Set.of(), (float) stand[3], (float) stand[4]);
        lastBlock = BlockPos.containing(stand[5], stand[6] - 1, stand[7]);
        lastState = level.getBlockState(lastBlock);
        double[] s = stand;
        String text = String.format(java.util.Locale.ROOT, "By a splash (%s) at %.1f %.1f %.1f, drawn out toward %.0f"
                + " degrees of the compass (0 north, 90 east)", where, s[5], s[6], s[7], s[8]);
        Tremor.LOGGER.info("Oil splashes: {}", text);
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    /** {@code break}: the block under the last splash's start is broken, as a player would (its drops gone for good). */
    private static int breakIt(CommandContext<CommandSourceStack> ctx) {
        if (lastBlock == null) {
            return 0;
        }
        broken(ctx.getSource().getLevel(), lastBlock);
        ctx.getSource().getLevel().destroyBlock(lastBlock, false);
        ctx.getSource().sendSuccess(() -> Component.literal("Broke " + lastBlock.toShortString()), false);
        return 1;
    }

    /** {@code restore}: what stood there is put back (the drops stay gone). */
    private static int restore(CommandContext<CommandSourceStack> ctx) {
        if (lastBlock == null) {
            return 0;
        }
        ctx.getSource().getLevel().setBlockAndUpdate(lastBlock, lastState);
        ctx.getSource().sendSuccess(() -> Component.literal("Put back " + lastBlock.toShortString()), false);
        return 1;
    }

    /** How far from a splash the eye pictures stand (blocks): as far as one should notice it on a cave floor. */
    private static final double STAND = 6;

    /**
     * Where to stand for a look at the splash at {@code k} (x, z, angle): {x, y, z, yaw, pitch, its x, floor y, z, its
     * compass bearing}, or null.
     */
    private static double[] standBy(ServerLevel level, double[] k, String where, boolean bare) {
        // Its middle, a block and a bit along its way: what is looked at.
        double mx = k[0] + 1.2 * Math.cos(k[2]), mz = k[1] + 1.2 * Math.sin(k[2]);
        int x = (int) Math.floor(mx), z = (int) Math.floor(mz);
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int floor = Integer.MIN_VALUE;
        if (where.equals("cave")) {
            for (int y = top - 8; y > level.getMinBuildHeight() + 8 && floor == Integer.MIN_VALUE; y--) {
                BlockPos p = new BlockPos(x, y, z);
                if (open(level, p) && open(level, p.above()) && open(level, p.above(2))
                        && level.getBrightness(net.minecraft.world.level.LightLayer.SKY, p) == 0
                        && level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)
                        && flat(level, x, y, z, true, false)) {
                    floor = y;
                }
            }
        } else if (level.getBlockState(new BlockPos(x, top - 1, z)).isFaceSturdy(level, new BlockPos(x, top - 1, z),
                Direction.UP) && level.getFluidState(new BlockPos(x, top, z)).isEmpty()) {
            floor = top;
        }
        if (floor == Integer.MIN_VALUE || !flat(level, x, floor, z, where.equals("cave"), bare)) {
            return null;
        }
        double bearing = Math.floorMod(Math.round(Math.toDegrees(Math.atan2(Math.cos(k[2]), -Math.sin(k[2])))), 360);
        if (where.equals("above")) {
            return new double[]{mx, floor + 6, mz, 180, 90, k[0], floor, k[1], bearing}; // looking straight down, north up
        }
        for (int i = 0; i < 8; i++) {
            // Beside it across its way first, so its drawing out runs across the view.
            double a = k[2] + Math.PI / 2 + (i % 2 == 0 ? 1 : -1) * (i / 2) * Math.PI / 4 + (i % 2) * Math.PI;
            double sx = mx + STAND * Math.cos(a), sz = mz + STAND * Math.sin(a);
            for (int dy = 2; dy >= -2; dy--) {
                BlockPos feet = BlockPos.containing(sx, floor + dy, sz);
                if (open(level, feet) && open(level, feet.above()) && !open(level, feet.below())) {
                    double ex = mx - sx, ey = floor - (feet.getY() + 1.62), ez = mz - sz;
                    float yaw = (float) Math.toDegrees(Math.atan2(-ex, ez));
                    float pitch = (float) -Math.toDegrees(Math.atan2(ey, Math.hypot(ex, ez)));
                    return new double[]{sx, feet.getY(), sz, yaw, pitch, k[0], floor, k[1], bearing};
                }
            }
        }
        return null;
    }

    /** Level ground round {@code x, z} (5 by 5 blocks, a step at most; under a roof, 3 by 3 of one floor), for a clear picture. */
    private static boolean flat(ServerLevel level, int x, int floor, int z, boolean cave, boolean bare) {
        int r = cave ? 1 : 2;
        for (int i = -r; i <= r; i++) {
            for (int j = -r; j <= r; j++) {
                if (cave) {
                    BlockPos p = new BlockPos(x + i, floor, z + j);
                    if (!open(level, p) || !open(level, p.above()) || open(level, p.below())) {
                        return false;
                    }
                } else if (Math.abs(level.getHeight(Heightmap.Types.MOTION_BLOCKING, x + i, z + j) - floor) > 1
                        || level.getHeight(Heightmap.Types.OCEAN_FLOOR, x + i, z + j)
                        != level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + i, z + j)
                        || bare && Math.abs(i) <= 1 && Math.abs(j) <= 1
                        && !level.getBlockState(new BlockPos(x + i, floor, z + j)).isAir()) {
                    return false; // leaves, water or a step; grass over it (it hides drops)
                }
            }
        }
        return true;
    }

    private static boolean open(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty() && level.getFluidState(p).isEmpty();
    }
}
