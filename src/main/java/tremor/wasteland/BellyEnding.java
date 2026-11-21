package tremor.wasteland;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.core.shape.BellyLayout;
import tremor.core.shape.PoolEdge;
import tremor.entity.Belly;
import tremor.item.BellyLureItem;
import tremor.item.TremorItems;
import tremor.network.TremorBellyPayload;
import tremor.network.TremorBellyStainPayload;
import tremor.depth.TrialRuns;
import tremor.depth.TrialSlots;
import tremor.network.TremorBlackoutPayload;

/**
 * The belly's ending, a prototype for one player at a time: what the tremor could not digest comes back. Under the
 * black the player arrives on the shore of the wasteland's pool of oil, calm (no wave), the light hanging over the
 * abyss; the mobs of the player's store ({@link Belly}) rise out of the oil along the shore one after another and stay
 * about it, harmless and unharmed (copies: the store keeps them until they come home); the player's things lie in a
 * few caches about the arrival ({@link ShoreCaches}); a lure ({@link BellyLureItem}) used on a mob lets the oil take it: it will
 * come home. Walking into the light: black, and back where the player was taken, where the oil spreads over the ground
 * as one stain drawn by the client pixel by pixel ({@link TremorBellyStainPayload}), the player rises out of it (on the
 * client, through the one column of real oil under it, {@link OilPatch}), then the chosen mobs one after another at its
 * rim, through the ground, and the stain draws back. Entered by {@code /tremor belly ending}, or at the end of the Depth's tunnels.
 */
public final class BellyEnding {
    static final int FADE_TICKS = 20;
    /**
     * Ticks of the pool's forming run each server tick under the black, so it is whole on arrival: about 300 of them,
     * so it takes a handful of server ticks (each one longer: the same blocks are set, sooner).
     */
    static final int FORM_PER_TICK = 64;
    /** Dark after the move, for the chunks round the shore to arrive. */
    static final int ARRIVE_TICKS = 30;
    /**
     * The belly's pool lies here, far from the wasteland's own scene. Its outline, the side the player arrives on and
     * where everything lies are drawn from the ending's own seed ({@link Event#seed}), new every time.
     */
    static final int HOLE_X = TrialSlots.POOL_X, HOLE_Z = TrialSlots.POOL_Z;
    /**
     * The player arrives this far beyond the oil's edge (blocks), facing the abyss: ARRIVE_BEYOND with the rubble
     * caches, as it was; with the others ARRIVE_BACK, up the shore, so that the player's own caches lie before them
     * on the pink ground with the oil and the light beyond.
     */
    static final double ARRIVE_BEYOND = 4, ARRIVE_BACK = 10;
    /** At most this many mobs about the shore at once; the rest stay under until one is taken. */
    static final int SHORE_MAX = 12;
    /**
     * The first comes up this many ticks after the black starts lifting (as the last of the lake goes down off the bed
     * it rises from, {@link WastelandScene.Draining}), then one every RISE_EVERY, each rising RISE_TICKS; the nearest
     * places first.
     */
    static final int FIRST_RISE = WastelandScene.Draining.HOLD + WastelandScene.Draining.SINK_TICKS - 30 - 40,
            RISE_EVERY = 22, RISE_TICKS = 50;
    /** Mobs come up out of the drained bed RISE_OUT..+RISE_SPAN blocks past the oil's edge; every other one stops half out. */
    static final double RISE_OUT = 1.5, RISE_SPAN = 2.5;
    /** The half-out ones hold there this long (ticks) before the rest of them comes up. */
    static final int HALF_HOLD = 30;
    /** Blocks the lake swallowed, left stranded on its bed: at least this many, at most twice as many. */
    static final int STRANDED = 7;
    /** Black specks drip off one risen for this long (ticks), thinning out. */
    static final int DRIP_TICKS = 80;
    /** The stretch of shore the mobs come up along, round the player's arrival (blocks of the edge). */
    static final double SHORE_WIDTH = 30;
    /** Once up they keep within ROAM of a spot SHORE_OUT beyond the oil's edge (blocks). */
    static final double SHORE_OUT = 5, ROAM = 3;
    /**
     * Risen, it wades out WADE_STEP blocks a tick to WADE_OUT blocks past the oil's edge; one that strays into the oil
     * later is steered out at WADE_SPEED of its own speed (a villager's 0.5 would be a run at 1).
     */
    static final double WADE_STEP = 0.07, WADE_OUT = 1.5, WADE_SPEED = 0.8;
    /**
     * Taken: the stain wells up under it, it sinks after SINK_DELAY over SINK_TICKS, and the stain draws back
     * STAIN_STAY after over STAIN_RECEDE.
     */
    static final int SINK_DELAY = 10, SINK_TICKS = 30, STAIN_STAY = 25, STAIN_RECEDE = 30;
    /**
     * The stain under a mob taken reaches this far past the mob's half width (blocks), its clock held there. START and
     * OUT are SwallowStain's own (private there, the copy kept identical to proto/swallow): its front leaves the feet at
     * START seconds and comes OUT seconds later for every block; the edge wavers by its own noise either way.
     */
    static final double BLOT_MORE = 1.0, STAIN_START = 0.05, STAIN_OUT = 0.3;
    /** About this many stacks to a cache, at most CACHES_MAX, CACHE_BEYOND..+CACHE_SPAN blocks past the oil, along CACHE_WIDTH. */
    static final int CACHE_STACKS = 3, CACHES_MAX = 4;
    static final double CACHE_BEYOND = 2.5, CACHE_SPAN = 4, CACHE_WIDTH = 50;
    /**
     * Caches of old loot ({@link #OLD_LOOT}, how many: the config's {@code belly.oldCaches}) lie OLD_GAP..+OLD_WIDTH
     * blocks along the shore beyond the player's own (which keep the stretch round the arrival, so are found first);
     * with none of the player's they take that stretch.
     */
    static final double OLD_GAP = 6, OLD_WIDTH = 24;
    static final ResourceKey<net.minecraft.world.level.storage.loot.LootTable> OLD_LOOT = ResourceKey.create(
            net.minecraft.core.registries.Registries.LOOT_TABLE,
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "chests/belly_cache"));
    /** How far on out a cache may be put to find a place where it sinks halfway (blocks). */
    static final int CACHE_SEARCH = 14;
    /** Stepping this near the abyss's centre is walking into the light (blocks): over the funnel's rim, as it goes down. */
    static final double LIGHT_REACH = tremor.core.shape.AbyssFunnel.RIM - 1;
    /**
     * The shore's border (blocks from the pool's middle), far out on the empty plain past everything of the shore: one
     * who goes past it (walking off, or on the wings and rockets the caches gave back) is come for by the oil along the
     * ground as the wasteland's ring comes for one outside it ({@link WastelandScene.Crawl}), and taken by it.
     */
    static final double BORDER = TrialSlots.POOL_REACH - 28;
    /** At home: how deep the real oil is in the one column the player rises through (blocks). */
    static final int HOME_DEPTH = 3;
    /**
     * At home: the lift starts at LIFT_AT and the stain spreads from STAIN_AT, so the eyes come out of the oil while
     * its rim is still spreading round them (the black lifted by then); then the chosen
     * come up one every HOME_EVERY, each over HOME_RISE, between HOME_RIM_IN and HOME_RIM_OUT blocks from the middle;
     * the stain waits HOME_HOLD, then draws back over HOME_RECEDE.
     */
    static final int STAIN_AT = 40, LIFT_AT = 30, LIFT_TIMEOUT = 200, HOME_FIRST = 15, HOME_EVERY = 25,
            HOME_RISE = 40, HOME_HOLD = 40, HOME_RECEDE = 50;
    static final double HOME_RIM_IN = 1.9, HOME_RIM_OUT = 2.8;
    /** At home the chosen come up within this angle either side of where the player faces (radians, 35 degrees). */
    static final double HOME_SPREAD = Math.toRadians(35);
    /** The tag of the copies on the shore, so that none saved by a stopped server ever comes back. */
    static final String SHADE = "tremor.belly_shade";

    enum Phase { ENTERING, SHORE, LEAVING, HOME }

    /** A mob of the store come out of the oil: the shore's copy, or at home the mob itself. */
    private static final class Riser {
        final Belly.KeptMob kept;
        final Mob mob;
        final boolean noAi, noGravity, invulnerable;
        final double x, z, fromY, toY;
        /** 0 rising, 4 wading out, 1 about the shore, 2 sinking, 3 gone. */
        int state;
        int t, slot = -1;
        /** Stops half out of the bed a while before the rest of it comes up. */
        boolean half;
        BlockPos shore, wade;
        double sinkFrom, sinkTo;

        Riser(Belly.KeptMob kept, Mob mob, double x, double z, double fromY, double toY) {
            this.kept = kept;
            this.mob = mob;
            noAi = mob.isNoAi();
            noGravity = mob.isNoGravity();
            invulnerable = mob.isInvulnerable();
            this.x = x;
            this.z = z;
            this.fromY = fromY;
            this.toY = toY;
        }
    }

    /** A stain under a mob taken, and the tick (of the event) it draws back at. */
    private record Blot(int id, double x, double y, double z, long start, int recedeAt, float hold) {
    }

    /**
     * What belongs to one member of a run, apart from the run's shore (its pool, mobs, caches): who they are, the home
     * they go back to and what happens round them there. One per run for now.
     */
    private static final class Member {
        final UUID player;
        final ResourceKey<Level> fromLevel;
        final Vec3 fromPos;
        final float fromYaw, fromPitch;
        // at home
        OilPatch pool;
        OilPatch.Cell centre;
        double target = Double.NaN;
        boolean up;
        /** Home through a lair: on the shore of its oil, which is the pool here; no column, no stain of the ending's. */
        boolean lair;
        int homeStain = -1;
        long homeRecede = -1, homeStart;
        double homeX, homeY, homeZ;
        int upAt, lastRiseEnd;
        int nextHome;

        Member(UUID player, TrialRuns.Home home) {
            this.player = player;
            fromLevel = home.level();
            fromPos = home.pos();
            fromYaw = home.yaw();
            fromPitch = home.pitch();
        }
    }

    private static final class Event {
        final TrialRuns.Run run;
        final Member m;
        /** The run's pool, the middle of its shore (slot 0's at {@link #HOLE_X}, {@link #HOLE_Z}). */
        final int holeX, holeZ;
        /**
         * This ending's own seed, drawn as the wasteland draws its own (not the world's): the pool's outline, the
         * arrival, the mobs' places and the caches each from their own mix of it ({@link BellyLayout#mix}).
         */
        final long seed;
        Phase phase = Phase.ENTERING;
        int ticks;
        WastelandScene.Forming forming;
        boolean formed;
        /** The last of the lake going down, once the player is on the shore. */
        WastelandScene.Draining draining;
        /**
         * Made ready while the player is still in the Depth's cave ({@link #prepare}): the shore formed and waiting for
         * the climb out ({@link #climbIn}); the fissure they come up in, once made; where on its first step and how
         * they look (along, across, up, yaw from the stair's line, pitch) and the cover's colour, once they climb in.
         */
        boolean prepared;
        /** Whether it has waited for another run's heavy build (logged once). */
        boolean waited;
        /** The next row (dx from the hole) of the restoring of the plain, or MAX_VALUE when none is going. */
        int restoreDx = Integer.MAX_VALUE;
        /** The drained lake's tide bands laid (a tick after the drain, when made ready ahead). */
        boolean banded;
        WastelandScene.FarStair far;
        double[] pose;
        int cover;
        final List<net.minecraft.world.entity.Display.BlockDisplay> stranded = new ArrayList<>();
        int arrivedAt = -1;
        double phaseOfEdge, arriveAngle;
        final List<Riser> risers = new ArrayList<>();
        final Deque<Belly.KeptMob> waiting = new ArrayDeque<>();
        final List<Belly.KeptMob> taken = new ArrayList<>();
        final List<ShoreCaches.Cache> caches = new ArrayList<>();
        /** Mixed from the seed: where the old caches lie and what each holds, so no two shores are alike. */
        long oldSeed;
        final List<Blot> blots = new ArrayList<>();
        final boolean[] slots = new boolean[SHORE_MAX];
        /** The places along the shore, the nearest to the player's arrival first (they look that way). */
        final double[] slotAt;
        int nextRise = FIRST_RISE;
        /** The oil come for the player past the {@link #BORDER}, once they have gone past it; taken by it. */
        WastelandScene.Crawl crawl;
        boolean lost;

        Event(ServerPlayer p, TrialRuns.Run run) {
            this.run = run;
            m = new Member(p.getUUID(), run.home(p.getUUID()));
            holeX = HOLE_X + run.dx;
            holeZ = HOLE_Z + run.dz;
            seed = nextSeed != null ? nextSeed : p.getRandom().nextLong();
            nextSeed = null;
            slotAt = java.util.Arrays.stream(BellyLayout.spread(BellyLayout.mix(seed, 3), SHORE_MAX, SHORE_WIDTH))
                    .boxed().sorted(java.util.Comparator.comparingDouble(Math::abs)).mapToDouble(Double::doubleValue)
                    .toArray();
            Tremor.LOGGER.info("belly ending: seed {}, the pool at {} {} ({})", seed, holeX, holeZ, run);
        }

        net.minecraft.world.level.ChunkPos shoreChunk() {
            return new net.minecraft.world.level.ChunkPos(holeX >> 4, holeZ >> 4);
        }
    }

    /** The events by their run's id. */
    private static final Map<Integer, Event> events = new java.util.LinkedHashMap<>();
    /** The next ending's seed, for a film or a test ({@code /tremor belly ending seed}); null: its own. */
    private static Long nextSeed;
    /** The next stain's id. */
    private static int nextStain;
    /** True while this class moves its player across dimensions. */
    private static boolean moving;

    private BellyEnding() {
    }

    /** The event of {@code player}, or null. */
    private static Event of(UUID player) {
        for (Event e : events.values()) {
            if (e.m.player.equals(player)) {
                return e;
            }
        }
        return null;
    }

    /** Whether the ending holds {@code run} now. */
    public static boolean holds(TrialRuns.Run run) {
        return events.containsKey(run.id);
    }

    /** The pools of every live run's ending, which no stale repaint of the wasteland may touch. */
    static List<int[]> pools() {
        List<int[]> pools = new ArrayList<>();
        for (Event e : events.values()) {
            pools.add(new int[]{e.holeX, e.holeZ});
        }
        return pools;
    }

    // ---- commands ----

    /**
     * {@code /tremor belly ending [take [<n>]|cache [near|far]|look <name>|seed <n>|leave|status]}: take and cache for
     * films (the nearest cache still shut is opened as the player would open it; {@code cache near} and {@code far}
     * only stand the player a few blocks up the shore from it, looking at it and the oil beyond); {@code look} is how
     * the caches look and open, at once if the player is on the shore ({@link ShoreCaches.Look}); {@code seed} fixes
     * the next ending's.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        LiteralArgumentBuilder<CommandSourceStack> looks = Commands.literal("look");
        for (ShoreCaches.Look look : ShoreCaches.Look.values()) {
            looks.then(Commands.literal(look.name().toLowerCase(java.util.Locale.ROOT))
                    .executes(ctx -> lookCommand(ctx, look)));
        }
        return Commands.literal("ending").executes(BellyEnding::startCommand)
                .then(Commands.literal("take").executes(ctx -> takeCommand(ctx, -1))
                        .then(Commands.argument("index", IntegerArgumentType.integer(0))
                        .executes(ctx -> takeCommand(ctx, IntegerArgumentType.getInteger(ctx, "index")))))
                .then(Commands.literal("cache").executes(ctx -> cacheCommand(ctx, 0))
                        .then(Commands.literal("near").executes(ctx -> cacheCommand(ctx, 3.5)))
                        .then(Commands.literal("far").executes(ctx -> cacheCommand(ctx, 10))))
                .then(looks)
                .then(Commands.literal("seed").then(Commands.argument("seed", LongArgumentType.longArg())
                        .executes(ctx -> {
                            nextSeed = LongArgumentType.getLong(ctx, "seed");
                            ctx.getSource().sendSuccess(() -> Component.literal("The next ending's seed: " + nextSeed),
                                    false);
                            return 1;
                        })))
                .then(Commands.literal("leave").executes(BellyEnding::leaveCommand))
                .then(Commands.literal("status").executes(BellyEnding::statusCommand));
    }

    /** The caches' look from now on; on the shore they are laid again in it at once, with what they still hold. */
    private static int lookCommand(CommandContext<CommandSourceStack> ctx, ShoreCaches.Look look) {
        ShoreCaches.look = look;
        ServerLevel level = ctx.getSource().getServer().getLevel(Wasteland.KEY);
        for (Event e : events.values()) { // every shore now, the look being one for all
            ServerPlayer player = ctx.getSource().getServer().getPlayerList().getPlayer(e.m.player);
            if (e.phase != Phase.SHORE || player == null || level == null) {
                continue;
            }
            List<ShoreCaches.Thing> own = new ArrayList<>();
            List<List<ShoreCaches.Thing>> olds = new ArrayList<>();
            for (ShoreCaches.Cache c : e.caches) {
                if (c.old) {
                    olds.add(List.copyOf(c.things));
                } else {
                    own.addAll(c.things);
                }
            }
            ShoreCaches.clear(e.caches, level, player);
            layCaches(e, level, player, own, olds);
        }
        ctx.getSource().sendSuccess(() -> Component.literal("The caches' look: " + look.name().toLowerCase(
                java.util.Locale.ROOT)), false);
        return 1;
    }

    private static int startCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        TrialRuns.Run run = TrialRuns.of(player);
        if (run == null && !Wasteland.is(player.level())) {
            run = TrialRuns.open(player);
        }
        if (run == null || events.containsKey(run.id) || player.server.getLevel(Wasteland.KEY) == null) {
            ctx.getSource().sendFailure(Component.literal("The belly's ending cannot start now"));
            return 0;
        }
        events.put(run.id, new Event(player, run));
        blackout(player, true, FADE_TICKS);
        ctx.getSource().sendSuccess(() -> Component.literal("Into the belly"), false);
        return 1;
    }

    /** Takes the {@code index}-th mob about the shore with a lure from the inventory, as a click with it would. */
    private static int takeCommand(CommandContext<CommandSourceStack> ctx, int index) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = of(player.getUUID());
        ItemStack lure = ItemStack.EMPTY;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(TremorItems.BELLY_LURE.get())) {
                lure = stack;
                break;
            }
        }
        List<Riser> about = e == null ? List.of() : e.risers.stream().filter(r -> r.state == 1 || r.state == 4)
                .sorted(java.util.Comparator.comparingDouble(r -> index < 0 ? r.mob.distanceToSqr(player) : 0)).toList();
        int i = Math.max(0, index);
        if (lure.isEmpty() || i >= about.size() || !take(player, about.get(i).mob, lure)) {
            ctx.getSource().sendFailure(Component.literal("Nothing to take"));
            return 0;
        }
        return 1;
    }

    /**
     * Opens the nearest cache still shut as the player would (the rubble broken as a shovel breaks it); or, with
     * {@code off}, stands the player that many blocks up the shore from it, looking at it, for a film.
     */
    private static int cacheCommand(CommandContext<CommandSourceStack> ctx, double off) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = of(player.getUUID());
        // To stand by: the nearest still shut. To open: the nearest, which does nothing if it is open already.
        ShoreCaches.Cache nearest = e == null || e.phase != Phase.SHORE ? null : e.caches.stream()
                .filter(c -> off > 0 ? c.state == 0 : c.state < 3).min(java.util.Comparator.comparingDouble(
                        c -> Math.hypot(c.x - player.getX(), c.z - player.getZ()))).orElse(null);
        if (nearest == null) {
            ctx.getSource().sendFailure(Component.literal("No cache"));
            return 0;
        }
        ServerLevel level = (ServerLevel) player.level();
        if (off > 0) {
            // Up the shore from it, so the oil and the light are behind it.
            double dx = nearest.x - (e.holeX + 0.5), dz = nearest.z - (e.holeZ + 0.5), d = Math.hypot(dx, dz);
            double x = nearest.x + dx / d * off, z = nearest.z + dz / d * off;
            double y = surface(level, (int) Math.floor(x), (int) Math.floor(z));
            float yaw = (float) Math.toDegrees(Math.atan2(-(nearest.x - x), nearest.z - z));
            float pitch = (float) Math.toDegrees(Math.atan2(y + 1.62 - nearest.y - 0.3, off));
            player.teleportTo(level, x, y, z, Set.of(), yaw, pitch);
            return 1;
        }
        if (nearest.look == ShoreCaches.Look.RUBBLE) {
            level.destroyBlock(nearest.block, true, player);
        } else {
            ShoreCaches.open(nearest, level, player);
        }
        return 1;
    }

    private static int leaveCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = of(player.getUUID());
        if (e == null || e.phase != Phase.SHORE) {
            return 0;
        }
        leave(e, player);
        return 1;
    }

    /** {@code /tremor belly ending status}: every run's ending, the asking player's first, then the runs. */
    private static int statusCommand(CommandContext<CommandSourceStack> ctx) {
        List<Event> all = new ArrayList<>(events.values());
        ServerPlayer asking = ctx.getSource().getPlayer();
        all.sort(java.util.Comparator.comparing(e -> asking == null || !e.m.player.equals(asking.getUUID())));
        StringBuilder text = new StringBuilder(all.isEmpty() ? "Belly ending: none, the caches' look " + ShoreCaches.look : "");
        for (Event e : all) {
            text.append(text.isEmpty() ? "" : "\n").append(String.format(java.util.Locale.ROOT,
                    "Belly ending: %s, tick %d, seed %d, %d about, %d waiting, %d taken, %d caches (%s) holding %d stacks,"
                            + " pool %s, at %d %d (%s)", e.phase, e.ticks, e.seed,
                    e.risers.stream().filter(r -> r.state < 3).count(), e.waiting.size(), e.taken.size(), e.caches.size(),
                    ShoreCaches.look, e.caches.stream().mapToInt(ShoreCaches.Cache::left).sum(),
                    e.m.pool == null ? "none" : e.m.pool.cells().size() + " cells", e.holeX, e.holeZ, e.run));
        }
        text.append("\n").append(TrialRuns.describe());
        String said = text.toString();
        ctx.getSource().sendSuccess(() -> Component.literal(said), false);
        return 1;
    }

    /**
     * From a screen already black (the end of the Depth's tunnels, the player just brought home): on to the shore,
     * also with nothing of theirs in the store (a first run: the calm shore with caches of old loot, no creatures, no
     * lure); false (nothing done) if the ending is in use or there is no wasteland.
     */
    /** The time a tick the shore made ready ahead of the climb out may take. */
    private static final long PREPARE_NANOS = 8_000_000;
    private static final tremor.hollow.TickBudget BUDGET = new tremor.hollow.TickBudget(System::nanoTime);
    /** Keeps the shore's chunks loaded while it is made ready ahead of the climb out. */
    private static final net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> SHORE_TICKET =
            net.minecraft.server.level.TicketType.create("tremor_shore", java.util.Comparator.comparingLong(
                    net.minecraft.world.level.ChunkPos::toLong));
    /** The shore's chunks round the hole: the scene's reach in chunks. */
    private static final int SHORE_CHUNKS = WastelandScene.AREA / 16 + 2;

    /**
     * From the Depth's cave, as the player's head comes out in it: the shore made ready out of sight (its pool formed
     * and drained, the fissure they will come up in), so that the climb out is only a move ({@link #climbIn}). Their
     * home is where the Depth took them from. Nothing if the ending is in use or there is no wasteland.
     */
    public static void prepare(ServerPlayer player, TrialRuns.Run run) {
        ServerLevel level = player.server.getLevel(Wasteland.KEY);
        if (events.containsKey(run.id) || level == null) {
            return;
        }
        Event e = new Event(player, run);
        e.prepared = true;
        e.ticks = FADE_TICKS - 1;
        events.put(run.id, e);
        level.getChunkSource().addRegionTicket(SHORE_TICKET, e.shoreChunk(), SHORE_CHUNKS, e.shoreChunk());
        Tremor.LOGGER.info("belly ending: the shore made ready ahead of the climb out");
    }

    /** Whether the shore made ready for this player can take them now. */
    public static boolean readyFor(ServerPlayer player) {
        Event e = of(player.getUUID());
        return e != null && e.prepared && e.phase == Phase.ENTERING && e.pose == null;
    }

    /**
     * The climb out of the Depth's cave, under its cover (the glare of the daylight, {@code colour}; or black, 0): the
     * player onto the shore's fissure at the same place on its first step as on the cave's top step ({@code along},
     * {@code across}, {@code up} from its middle, the yaw from the stair's line), so one holding forward climbs on; the
     * cover falls away there. If the shore is not quite ready, the move waits for it under the cover.
     */
    public static void climbIn(ServerPlayer player, double along, double across, double up, float yaw, float pitch,
                               int colour) {
        Event e = of(player.getUUID());
        if (!readyFor(player)) {
            return;
        }
        e.pose = new double[]{along, across, up, yaw, pitch};
        e.cover = colour;
        if (e.far != null) {
            land(e, player, player.server.getLevel(Wasteland.KEY));
        }
    }

    public static boolean enterFromDark(ServerPlayer player, TrialRuns.Run run) {
        if (events.containsKey(run.id) || player.server.getLevel(Wasteland.KEY) == null) {
            return false;
        }
        Event e = new Event(player, run);
        e.ticks = FADE_TICKS - 1;
        events.put(run.id, e);
        return true;
    }

    // ---- the timeline ----

    public static void onServerTick(ServerTickEvent.Post tick) {
        for (Event e : List.copyOf(events.values())) {
            tick(e, tick.getServer());
        }
    }

    private static void tick(Event e, MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayer(e.m.player);
        ServerLevel level = server.getLevel(Wasteland.KEY);
        if (player == null || level == null) {
            end(e, server, false);
            return;
        }
        e.ticks++;
        if (e.draining != null) {
            e.draining.tick(level);
        }
        switch (e.phase) {
            case ENTERING -> entering(e, player, level);
            case SHORE -> shore(e, player, level);
            case LEAVING -> {
                tickShore(e, player, level);
                if (e.lost) {
                    player.resetFallDistance(); // the oil's blow, not a fall's
                }
                if (e.ticks == FADE_TICKS + 2) {
                    // Taken by the border's oil: the trial's death under the black (home unharmed only with it off).
                    if (e.lost && tremor.depth.TrialRules.take(player, tremor.depth.TrialRules.OIL)) {
                        return;
                    }
                    goHome(e, player, level);
                }
            }
            case HOME -> home(e, player);
        }
    }

    private static void entering(Event e, ServerPlayer player, ServerLevel level) {
        if (e.far == null && e.ticks >= FADE_TICKS && !TrialRuns.build(e.run)) {
            // Another run's heavy build goes on: this shore waits its turn, under the black or the climb's cover.
            if (!e.waited) {
                e.waited = true;
                Tremor.LOGGER.info("belly ending: {} waits for another run's build", e.run);
            }
            e.ticks--;
            return;
        }
        // Made ready ahead of the climb out, while the player watches the cave's roof fall: a few milliseconds a tick,
        // so the server never stalls there. Under the black (no cave before it) all at once, as ever.
        BUDGET.start(e.prepared ? PREPARE_NANOS : Long.MAX_VALUE / 4);
        if (e.ticks == FADE_TICKS) {
            e.restoreDx = -WastelandScene.AREA;
        }
        if (e.restoreDx != Integer.MAX_VALUE) {
            // Whatever an earlier visit left (the level is saved) is put back to the plain first.
            e.restoreDx = WastelandScene.restoreRows(level, e.holeX, e.holeZ, e.restoreDx, BUDGET);
            if (e.restoreDx > WastelandScene.AREA) {
                e.restoreDx = Integer.MAX_VALUE;
                long t0 = System.nanoTime();
                e.forming = new WastelandScene.Forming(level, e.holeX, e.holeZ, BellyLayout.mix(e.seed, 2), false);
                Tremor.LOGGER.info("belly ending: restored in {} server ticks, the forming laid out in {} ms",
                        e.ticks - FADE_TICKS + 1, (System.nanoTime() - t0) / 1_000_000);
            }
        } else if (e.forming != null) {
            for (int i = 0; e.prepared ? BUDGET.hasTime() : i < FORM_PER_TICK; i++) {
                if (!e.forming.tick(level)) {
                    e.forming = null;
                    e.formed = true;
                    // The oil that chased the player through the tunnels was this pool draining down into them.
                    long t0 = System.nanoTime();
                    e.draining = WastelandScene.drain(level, e.holeX, e.holeZ, BellyLayout.mix(e.seed, 2));
                    Tremor.LOGGER.info("belly ending: the pool formed and drained in {} server ticks (the drain {} ms)",
                            e.ticks - FADE_TICKS, (System.nanoTime() - t0) / 1_000_000);
                    if (!e.prepared) {
                        e.draining.bands(level);
                        e.banded = true;
                    }
                    break;
                }
            }
        } else if (e.formed && !e.banded) {
            long t0 = System.nanoTime();
            e.draining.bands(level);
            e.banded = true;
            Tremor.LOGGER.info("belly ending: the tide bands laid in {} ms", (System.nanoTime() - t0) / 1_000_000);
        } else if (e.formed && e.far == null) {
            ready(e, level);
            TrialRuns.built(e.run);
            if (!e.prepared || e.pose != null) {
                land(e, player, level);
            }
        } else if (e.prepared && e.arrivedAt < 0 && e.pose == null && !tremor.depth.Depth.is(player.level())) {
            end(e, player.server, false); // the run ended some other way: no climb out after all
        } else if (!e.prepared && e.arrivedAt >= 0 && e.ticks == e.arrivedAt + ARRIVE_TICKS) {
            blackout(player, false, FADE_TICKS);
            e.phase = Phase.SHORE;
            e.ticks = 0;
            Tremor.LOGGER.info("belly ending: on the shore, {} waiting, {} caches", e.waiting.size(), e.caches.size());
            status(player, "SHORE");
        }
    }

    /** The move to the shore under the black: the store's mobs set waiting, the caches laid, the lure given. */
    private static void ready(Event e, ServerLevel level) {
        e.phaseOfEdge = PoolEdge.phase(BellyLayout.mix(e.seed, 2));
        e.arriveAngle = new Random(BellyLayout.mix(e.seed, 1)).nextDouble() * 2 * Math.PI;
        // Square to the world, so the fissure's stair (along x or z) leads straight at the hole: forward out of it is
        // forward to the light.
        e.arriveAngle = Math.round(e.arriveAngle / (Math.PI / 2)) * (Math.PI / 2);
        double r = WastelandScene.drainedOuter(e.arriveAngle, e.phaseOfEdge)
                + (ShoreCaches.look == ShoreCaches.Look.RUBBLE ? ARRIVE_BEYOND : ARRIVE_BACK);
        int cx = (int) Math.floor(e.holeX + 0.5 + Math.cos(e.arriveAngle) * r);
        int cz = (int) Math.floor(e.holeZ + 0.5 + Math.sin(e.arriveAngle) * r);
        // High on the bed (its top block three up from the lake's floor or more: over where the last of the oil stands
        // at first), and the ground before it toward the lake too: out (or in) to it.
        int upper = WastelandScene.TOP - WastelandScene.DRAIN_DROP + 3;
        double ox = -Math.cos(e.arriveAngle), oz = -Math.sin(e.arriveAngle);
        for (int k = 0; k <= 24 && (WastelandScene.ringTop(level, cx, cz) < upper
                || WastelandScene.ringTop(level, (int) Math.floor(cx + 0.5 + 2 * ox), (int) Math.floor(cz + 0.5 + 2 * oz)) < upper); k++) {
            double rk = r + (k % 2 == 0 ? k / 2 : -(k + 1) / 2) * 0.8;
            cx = (int) Math.floor(e.holeX + 0.5 + Math.cos(e.arriveAngle) * rk);
            cz = (int) Math.floor(e.holeZ + 0.5 + Math.sin(e.arriveAngle) * rk);
        }
        // The fissure the cave's way out comes up in, its mouth here.
        e.far = WastelandScene.climbOut(level, cx, cz, e.arriveAngle, BellyLayout.mix(e.seed, 7));
        if (e.far == null) { // never so on the upper terrace; a stand on the ground all the same
            e.far = new WastelandScene.FarStair(cx + 0.5, surface(level, cx, cz), cz + 0.5,
                    (int) -Math.signum(Math.round(Math.cos(e.arriveAngle))), (int) -Math.signum(Math.round(Math.sin(e.arriveAngle))), List.of());
        }
        Tremor.LOGGER.info("belly ending: the fissure ready, its first step at {} {} {}", e.far.x(), e.far.y(), e.far.z());
    }

    /**
     * The move onto the shore: into the fissure's first step (where the cave's top step was, when climbed into), the
     * store's mobs set waiting, the caches laid, the lure given, the last of the lake set going down.
     */
    private static void land(Event e, ServerPlayer player, ServerLevel level) {
        e.arrivedAt = e.ticks;
        WastelandScene.FarStair f = e.far;
        float stairYaw = (float) Math.toDegrees(Math.atan2(-f.dx(), f.dz()));
        double x = f.x(), y = f.y(), z = f.z();
        float yaw = stairYaw, pitch = 5;
        if (e.pose != null) {
            double along = Math.max(-0.7, Math.min(0.7, e.pose[0])), across = Math.max(-0.7, Math.min(0.7, e.pose[1]));
            x += along * f.dx() - across * f.dz();
            z += along * f.dz() + across * f.dx();
            y += Math.max(0, Math.min(1.2, e.pose[2]));
            yaw = stairYaw + (float) e.pose[3];
            pitch = (float) e.pose[4];
        }
        Tremor.LOGGER.info("belly ending: arriving at {} {} {}", x, y, z);
        Vec3 motion = player.getDeltaMovement();
        moving = true;
        try {
            player.teleportTo(level, x, y, z, Set.of(), yaw, pitch);
        } finally {
            moving = false;
        }
        if (e.pose != null) {
            // The climb goes on: the cover falls away as the eyes adjust (or the black lifts), on the far side at once.
            player.setDeltaMovement(new Vec3(0, Math.max(0, motion.y), 0));
            player.hurtMarked = true;
            PacketDistributor.sendToPlayer(player, new TremorBlackoutPayload(false, e.cover != 0 ? 30 : 10, e.cover, 1));
            e.phase = Phase.SHORE;
            e.ticks = 0;
            Tremor.LOGGER.info("belly ending: climbed in from the cave, on the shore, the cover ({}) falling away",
                    e.cover != 0 ? "glare" : "black");
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        PacketDistributor.sendToPlayer(player, new TremorBellyPayload(TremorBellyPayload.SHORE, e.holeX + 0.5,
                WastelandScene.TOP + 1, e.holeZ + 0.5, level.getGameTime() - 40));
        e.waiting.addAll(Belly.mobsOf(player.server, player.getUUID()));
        // The biggest first, right in front of the player: a horse or a villager reads where a cat is a speck.
        e.waiting.stream().max(java.util.Comparator.comparingDouble(BellyEnding::bulk)).ifPresent(big -> {
            e.waiting.remove(big);
            e.waiting.addFirst(big);
        });
        // The player's own things, and the packs of earlier victims for the old caches (as many as the config asks).
        e.oldSeed = BellyLayout.mix(e.seed, 5);
        List<List<ShoreCaches.Thing>> olds = new ArrayList<>();
        for (int j = 0; j < tremor.config.TremorConfig.COMMON.bellyOldCaches.get(); j++) {
            olds.add(oldLoot(level, BellyLayout.mix(e.oldSeed, j)).stream().map(ShoreCaches.Thing::new).toList());
        }
        layCaches(e, level, player, ShoreCaches.things(Belly.itemsOf(player.server, player.getUUID()),
                BellyLayout.mix(e.seed, 8)), olds);
        strand(e, level, player);
        // Last, on the ground as it lies now: the oil standing over the lower terraces, going down as the black lifts.
        if (e.draining != null) {
            e.draining.start(level, f.x() + (WastelandScene.FAR_STEPS - 1) * f.dx(), f.z() + (WastelandScene.FAR_STEPS - 1) * f.dz());
        }
        if (!e.waiting.isEmpty()) {
            ItemStack lure = new ItemStack(TremorItems.BELLY_LURE.get());
            int hand = player.getInventory().selected;
            if (player.getInventory().getItem(hand).isEmpty()) {
                player.getInventory().setItem(hand, lure); // in the hand, its bar in sight
            } else if (!player.getInventory().add(lure)) {
                player.drop(lure, false);
            }
        }
    }

    /**
     * Blocks the lake swallowed, left stranded on its drained bed between the oil and the old shore, most of them in
     * sight of the arrival, each half sunk and tipped its own way ({@link ShoreCaches#strand}).
     */
    private static void strand(Event e, ServerLevel level, ServerPlayer player) {
        Random random = new Random(BellyLayout.mix(e.seed, 9));
        ServerLevel home = player.server.getLevel(e.m.fromLevel);
        List<net.minecraft.world.level.block.state.BlockState> ground = home == null ? List.of()
                : ShoreCaches.groundAt(home, BlockPos.containing(e.m.fromPos));
        int n = STRANDED + random.nextInt(STRANDED + 1);
        for (int i = 0; i < n; i++) {
            double angle = e.arriveAngle + (i < n * 2 / 3 ? (random.nextDouble() - 0.5) * 1.6 : random.nextDouble() * 2 * Math.PI);
            double inner = WastelandScene.drainedOuter(angle, e.phaseOfEdge);
            double out = PoolEdge.outer(angle, e.phaseOfEdge) - inner;
            double r = inner + 1 + (out - 3) * random.nextDouble();
            double x = e.holeX + 0.5 + Math.cos(angle) * r, z = e.holeZ + 0.5 + Math.sin(angle) * r;
            int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
            long seed = random.nextLong(), second = random.nextLong();
            if (WastelandScene.ringTop(level, bx, bz) == Integer.MIN_VALUE
                    || Math.hypot(x - player.getX(), z - player.getZ()) < 3) {
                continue; // a crack, a pool, the player's own hole
            }
            e.stranded.add(ShoreCaches.strand(level, x, z, seed, ground));
            // Now and then a second beside it, as it came apart.
            if ((second & 7) < 2 && WastelandScene.ringTop(level, bx + 1, bz) != Integer.MIN_VALUE) {
                e.stranded.add(ShoreCaches.strand(level, x + 1, z, second, ground));
            }
        }
    }

    /**
     * A cache's old loot, from the table {@code tremor:chests/belly_cache}: the pack one earlier victim carried (worn
     * gear, food, torches, a few ingots, bones). Invented: no real player's things are ever given. Seeded per cache.
     */
    private static List<ItemStack> oldLoot(ServerLevel level, long seed) {
        var table = level.getServer().reloadableRegistries().getLootTable(OLD_LOOT);
        return table.getRandomItems(new net.minecraft.world.level.storage.loot.LootParams.Builder(level)
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN,
                        new Vec3(HOLE_X + 0.5, WastelandScene.TOP + 1, HOLE_Z + 0.5)) // slot 0's: only a loot origin
                .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.CHEST), seed);
    }

    /** How big a kept mob is (its type's box), to bring the biggest up first. */
    private static double bulk(Belly.KeptMob kept) {
        return net.minecraft.world.entity.EntityType.byString(kept.type())
                .map(t -> (double) t.getWidth() * t.getWidth() * t.getHeight()).orElse(0.0);
    }

    /** Where one stands at a column of the wasteland (the oil's bed counts as its top). */
    private static double surface(ServerLevel level, int x, int z) {
        double eighths = WastelandScene.surfaceEighths(level, x, z);
        return WastelandScene.TOP + (Double.isNaN(eighths) ? 8 : eighths) / 8.0;
    }

    /**
     * The point at {@code angle} round the abyss, {@code beyond} blocks past the drained oil's edge (negative: inside
     * it), at the height of its bed.
     */
    private static BlockPos edge(Event e, double angle, double beyond) {
        double r = WastelandScene.drainedOuter(angle, e.phaseOfEdge) + beyond;
        return BlockPos.containing(e.holeX + 0.5 + Math.cos(angle) * r, WastelandScene.TOP - WastelandScene.DRAIN_DROP,
                e.holeZ + 0.5 + Math.sin(angle) * r);
    }

    /**
     * The caches laid on the shore in the look of the day ({@link ShoreCaches}): the player's own things, about
     * {@link #CACHE_STACKS} stacks to a cache, and the old ones with what earlier victims carried (the owner's words:
     * the trial is hard, so other past players' loot as well, alongside the player's own). Where they lie is drawn
     * from the ending's seed ({@link BellyLayout#caches}): the player's own before the arrival, in sight as the
     * black lifts, the first straight ahead; the old ones far along the shore both ways. The rubble
     * keeps the places it had: along the shore beside the arrival, each block half sunk. The store keeps every stack
     * until the player's pack has it.
     */
    private static void layCaches(Event e, ServerLevel level, ServerPlayer player, List<ShoreCaches.Thing> own,
                                  List<List<ShoreCaches.Thing>> olds) {
        int n = Math.min(CACHES_MAX, (own.size() + CACHE_STACKS - 1) / CACHE_STACKS), m = olds.size();
        boolean rubble = ShoreCaches.look == ShoreCaches.Look.RUBBLE;
        double[] along = BellyLayout.spread(BellyLayout.mix(e.seed, 4), n, CACHE_WIDTH);
        double[] far = BellyLayout.flanks(e.oldSeed, m, n == 0 ? 0 : CACHE_WIDTH / 2 + OLD_GAP,
                n == 0 ? CACHE_WIDTH / 2 : OLD_WIDTH);
        double[][] about = BellyLayout.caches(BellyLayout.mix(e.seed, 6), n, m, ARRIVE_BACK);
        ServerLevel home = player.server.getLevel(e.m.fromLevel);
        List<net.minecraft.world.level.block.state.BlockState> ground = home == null ? List.of()
                : ShoreCaches.groundAt(home, BlockPos.containing(e.m.fromPos));
        double r = WastelandScene.drainedOuter(e.arriveAngle, e.phaseOfEdge);
        for (int i = 0; i < n + m; i++) {
            boolean old = i >= n;
            int j = old ? i - n : i;
            List<ShoreCaches.Thing> held = new ArrayList<>();
            for (int k = i; !old && k < own.size(); k += n) {
                held.add(own.get(k));
            }
            if (old) {
                held.addAll(olds.get(j));
            }
            long seed = BellyLayout.mix(old ? e.oldSeed : e.seed, 16 + j);
            double angle = e.arriveAngle + (rubble ? (old ? far : along)[j] : about[i][0]) / r;
            double beyond = rubble ? CACHE_BEYOND + CACHE_SPAN * BellyLayout.hash(j, 3, old ? e.oldSeed : e.seed)
                    : about[i][1];
            BlockPos column = edge(e, angle, beyond);
            BlockPos pos = null;
            if (rubble) {
                // Half sunk: out along the shore's slope to where the surface lies within the block's middle half.
                for (int k = 0; k <= CACHE_SEARCH; k++) {
                    BlockPos c = edge(e, angle, beyond + k);
                    double f = surface(level, c.getX(), c.getZ()) % 1;
                    if (f >= 0.3 && f <= 0.75) {
                        column = c;
                        break;
                    }
                }
                double s = surface(level, column.getX(), column.getZ());
                pos = new BlockPos(column.getX(), (int) Math.floor(s - (s % 1 >= 0.3 ? 0 : 0.5)), column.getZ());
            } else {
                // On dry ground: the oil's edge frays by a block or so; nor over a crack.
                for (int k = 0; k < 4 && (level.getBlockState(column).is(TremorBlocks.OIL_BED.get())
                        || Double.isNaN(WastelandScene.surfaceEighths(level, column.getX(), column.getZ()))); k++) {
                    beyond += 0.7;
                    column = edge(e, angle, beyond);
                }
            }
            double d = WastelandScene.drainedOuter(angle, e.phaseOfEdge) + beyond;
            ShoreCaches.Cache cache = ShoreCaches.lay(level, player, old, rubble ? column.getX() + 0.5
                    : e.holeX + 0.5 + Math.cos(angle) * d, rubble ? column.getZ() + 0.5
                    : e.holeZ + 0.5 + Math.sin(angle) * d, seed, held, pos, ground);
            e.caches.add(cache);
            Tremor.LOGGER.info("belly ending: {} {} cache at {} {} with {}", old ? "old" : "own", cache.look,
                    String.format(java.util.Locale.ROOT, "%.1f", cache.x), String.format(java.util.Locale.ROOT, "%.1f",
                            cache.z), cache.things.stream().map(t -> t.left).toList());
        }
    }

    private static void shore(Event e, ServerPlayer player, ServerLevel level) {
        if (e.pose != null && e.ticks == 5) {
            status(player, "SHORE"); // a few ticks after the cave's "OUT", so a script waiting for each sees both
        }
        tickShore(e, player, level);
        if (border(e, player, level)) {
            return;
        }
        if (Math.hypot(player.getX() - (e.holeX + 0.5), player.getZ() - (e.holeZ + 0.5)) <= LIGHT_REACH) {
            leave(e, player);
        }
    }

    /**
     * Past the {@link #BORDER} the oil comes for the player along the ground from where they crossed it, after them
     * as fast as they go; once they are in it, or over it off the ground, it has them: the screen goes black and the
     * trial takes them. Back inside the border it waits where it is. True once it has them.
     */
    private static boolean border(Event e, ServerPlayer player, ServerLevel level) {
        double x = player.getX(), z = player.getZ();
        if (player.isSpectator() || player.isCreative() || Math.hypot(x - (e.holeX + 0.5), z - (e.holeZ + 0.5)) < BORDER) {
            return false;
        }
        if (e.crawl == null) {
            e.crawl = new WastelandScene.Crawl(x, z);
            tremor.sound.TrialCues.stain(level, x, WastelandScene.TOP + 1, z, false);
            status(player, "BORDER");
            Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "belly ending: past the shore's border at %.1f %.1f %.1f,"
                    + " the oil comes for %s (%s)", x, player.getY(), z, player.getGameProfile().getName(), e.run));
        }
        e.crawl.tick(level, x, z);
        boolean inOil = level.getBlockState(player.blockPosition()).is(TremorBlocks.OIL_BED.get());
        if (!inOil && (player.onGround() || !e.crawl.under(x, z))) {
            return false;
        }
        Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "belly ending: the border's oil has %s %s at %.1f %.1f %.1f,"
                + " %.0f blocks from the pool (%s)", player.getGameProfile().getName(), inOil ? "in it" : "in the air over it",
                x, player.getY(), z, Math.hypot(x - (e.holeX + 0.5), z - (e.holeZ + 0.5)), e.run));
        e.lost = true;
        e.phase = Phase.LEAVING;
        e.ticks = 0;
        blackout(player, true, FADE_TICKS);
        status(player, "TAKEN");
        return true;
    }

    /** Walking into the light: the screen goes black. */
    private static void leave(Event e, ServerPlayer player) {
        e.phase = Phase.LEAVING;
        e.ticks = 0;
        blackout(player, true, FADE_TICKS);
        tremor.sound.TrialCues.intoLight(player);
        Tremor.LOGGER.info("belly ending: into the light, {} taken", e.taken.size());
        status(player, "LEAVING");
    }

    /** The mobs on the shore: the next coming up as there is room, each rising, about the shore, or sinking. */
    private static void tickShore(Event e, ServerPlayer player, ServerLevel level) {
        for (int i = e.blots.size() - 1; i >= 0; i--) {
            Blot b = e.blots.get(i);
            if (e.ticks >= b.recedeAt) {
                stain(player, b.id, b.x, b.y, b.z, b.start, level.getGameTime(), STAIN_RECEDE, b.hold);
                e.blots.remove(i);
            }
        }
        if (e.phase == Phase.SHORE) {
            ShoreCaches.tick(e.caches, level, player);
            // The lake's oil running down the fissure the player came up: thin threads down its walls a while.
            if (e.far != null && !e.far.walls().isEmpty() && e.ticks < 900 && level.random.nextDouble() < 0.3) {
                BlockPos w = e.far.walls().get(level.random.nextInt(e.far.walls().size()));
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    if (level.getBlockState(w.relative(d)).isAir()) { // its face to the slot
                        double along = (level.random.nextDouble() - 0.5) * 0.8;
                        level.sendParticles(player, net.minecraft.core.particles.ParticleTypes.SQUID_INK, true,
                                w.getX() + 0.5 + d.getStepX() * 0.56 + (d.getStepX() == 0 ? along : 0), w.getY() + 0.9,
                                w.getZ() + 0.5 + d.getStepZ() * 0.56 + (d.getStepZ() == 0 ? along : 0),
                                0, 0, -1, 0, 0.04 + 0.03 * level.random.nextDouble());
                        break;
                    }
                }
            }
        }
        if (e.phase == Phase.SHORE && e.ticks >= e.nextRise && !e.waiting.isEmpty()) {
            for (int s = 0; s < SHORE_MAX; s++) {
                if (!e.slots[s]) {
                    rise(e, player, level, e.waiting.poll(), s);
                    e.nextRise = e.ticks + RISE_EVERY;
                    break;
                }
            }
        }
        for (Riser r : e.risers) {
            if (r.state == 3) {
                continue;
            }
            r.t++;
            if (!r.mob.isAlive()) {
                r.state = 3;
                free(e, r);
                continue;
            }
            switch (r.state) {
                case 0 -> {
                    int end = r.half ? RISE_TICKS + HALF_HOLD : RISE_TICKS;
                    double k = !r.half ? smooth(r.t / (double) RISE_TICKS)
                            : r.t < RISE_TICKS / 2 ? 0.55 * smooth(r.t / (RISE_TICKS / 2.0))
                            : r.t < RISE_TICKS / 2 + HALF_HOLD ? 0.55
                            : 0.55 + 0.45 * smooth((r.t - RISE_TICKS / 2.0 - HALF_HOLD) / (RISE_TICKS / 2.0));
                    r.mob.setPos(r.x, r.fromY + (r.toY - r.fromY) * k, r.z);
                    drip(level, r.mob, r.toY, 2);
                    if (r.t >= end) {
                        r.state = 4;
                        r.t = 0;
                    }
                }
                case 1, 4 -> {
                    if (r.t < DRIP_TICKS && level.random.nextDouble() < 1 - r.t / (double) DRIP_TICKS) {
                        drip(level, r.mob, Double.NEGATIVE_INFINITY, 1);
                    }
                    if (r.state == 4) {
                        wade(r, level);
                    } else {
                        calm(r);
                    }
                }
                case 2 -> sink(e, r, level);
                default -> {
                }
            }
        }
    }

    /** The next of the store comes up out of the oil at shore place {@code slot}: a copy, harmless and unharmed. */
    private static void rise(Event e, ServerPlayer player, ServerLevel level, Belly.KeptMob kept, int slot) {
        Mob mob = Belly.revive(level, kept);
        if (mob == null) {
            return;
        }
        mob.setUUID(UUID.randomUUID()); // a copy: the one in the store stays there until it comes home
        double r = WastelandScene.drainedOuter(e.arriveAngle, e.phaseOfEdge);
        double angle = e.arriveAngle + e.slotAt[slot] / r;
        // Up out of the drained bed it lay in, just past the oil's edge; out until the ring's ground (not a crack or a
        // pool), never two out of one place.
        double beyond = RISE_OUT + RISE_SPAN * BellyLayout.hash(slot, 7, e.seed);
        BlockPos cell = edge(e, angle, beyond);
        for (int k = 0; k < 8; k++) {
            BlockPos c = edge(e, angle, beyond + 0.8 * k);
            boolean taken = false;
            for (Riser other : e.risers) {
                taken |= other.state < 3 && Math.hypot(other.x - c.getX() - 0.5, other.z - c.getZ() - 0.5) < 1.2;
            }
            if (!taken && WastelandScene.ringTop(level, c.getX(), c.getZ()) != Integer.MIN_VALUE) {
                cell = c;
                beyond += 0.8 * k;
                break;
            }
        }
        double top = surface(level, cell.getX(), cell.getZ());
        Riser riser = new Riser(kept, mob, cell.getX() + 0.5, cell.getZ() + 0.5, top - mob.getBbHeight() - 0.3, top);
        riser.slot = slot;
        riser.half = slot % 2 == 1;
        riser.wade = edge(e, angle, beyond + WADE_OUT);
        riser.shore = edge(e, angle, SHORE_OUT + 2 * BellyLayout.hash(slot, 11, e.seed));
        riser.shore = new BlockPos(riser.shore.getX(), (int) Math.floor(surface(level, riser.shore.getX(),
                riser.shore.getZ())), riser.shore.getZ());
        e.slots[slot] = true;
        mob.addTag(SHADE);
        mob.setPersistenceRequired();
        // Toward the abyss, then a little aside, as if looking about.
        float yaw = (float) Math.toDegrees(Math.atan2(-(e.holeX + 0.5 - riser.x), e.holeZ + 0.5 - riser.z)) + 180
                + (float) (BellyLayout.hash(slot, 13, e.seed) - 0.5) * 120;
        startRise(riser, yaw);
        level.addFreshEntity(mob);
        e.risers.add(riser);
        tremor.sound.TrialCues.rises(level, riser.x, top, riser.z);
        status(player, "RISE " + mob.getName().getString());
        Tremor.LOGGER.info("belly ending: {} rises at {} {} {}, its spot {}", mob.getName().getString(),
                cell.getX(), cell.getY(), cell.getZ(), riser.shore.toShortString());
    }

    /** Frozen in place out of reach of harm, moved by this class alone, at the bottom of its rise. */
    private static void startRise(Riser r, float yaw) {
        r.mob.setInvulnerable(true);
        r.mob.setNoAi(true);
        r.mob.setNoGravity(true);
        r.mob.noPhysics = true;
        r.mob.moveTo(r.x, r.fromY, r.z, yaw, 0);
        r.mob.setYHeadRot(yaw);
        r.mob.setYBodyRot(yaw);
    }

    /**
     * Risen: it walks out of the oil onto the shore, moved by this class (no mob's own legs or path get it out of the
     * oil: to the pathfinder one there is neither on the ground nor in water), the client animating its legs from the
     * steps; on dry ground it is its own again.
     */
    private static void wade(Riser r, ServerLevel level) {
        double dx = r.wade.getX() + 0.5 - r.mob.getX(), dz = r.wade.getZ() + 0.5 - r.mob.getZ();
        double d = Math.hypot(dx, dz);
        if (d < WADE_STEP) {
            release(r);
            r.state = 1;
            return;
        }
        double x = r.mob.getX() + dx / d * WADE_STEP, z = r.mob.getZ() + dz / d * WADE_STEP;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        r.mob.setPos(x, surface(level, (int) Math.floor(x), (int) Math.floor(z)), z);
        r.mob.setYRot(yaw);
        r.mob.setYHeadRot(yaw);
        r.mob.setYBodyRot(yaw);
    }

    /** Out of the oil: its own again, walking to its spot, kept to the shore, and still unharmed. */
    private static void release(Riser r) {
        r.mob.noPhysics = false;
        r.mob.setNoGravity(r.noGravity);
        r.mob.setNoAi(r.noAi);
        r.mob.restrictTo(r.shore, (int) ROAM);
        r.mob.getNavigation().moveTo(r.shore.getX() + 0.5, r.shore.getY(), r.shore.getZ() + 0.5, 1.0);
    }

    /** Here nothing fights: no target, no swelling, and back toward its spot if it strays. */
    private static void calm(Riser r) {
        r.mob.setTarget(null);
        r.mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
        if (r.mob instanceof Creeper creeper) {
            creeper.setSwellDir(-1);
        }
        boolean inOil = !r.mob.level().getFluidState(r.mob.blockPosition()).isEmpty();
        if (r.mob instanceof TamableAnimal pet && pet.isTame() && !pet.isOrderedToSit() && !inOil
                && (r.mob.distanceToSqr(Vec3.atBottomCenterOf(r.shore)) < 2.5 || r.t > 100)) {
            pet.setOrderedToSit(true); // on the shore: it would follow its owner off it
            pet.setInSittingPose(true);
        }
        if (inOil) {
            // Out of the oil on its own legs, straight for its spot: no path can start in the oil (to the pathfinder a
            // mob there is neither on the ground nor in water), so it is steered without one.
            r.mob.getNavigation().stop();
            r.mob.getMoveControl().setWantedPosition(r.shore.getX() + 0.5, r.shore.getY(), r.shore.getZ() + 0.5,
                    WADE_SPEED);
        } else if (r.t % 40 == 0 && r.mob.distanceToSqr(Vec3.atBottomCenterOf(r.shore)) > (ROAM + 4) * (ROAM + 4)) {
            r.mob.getNavigation().moveTo(r.shore.getX() + 0.5, r.shore.getY(), r.shore.getZ() + 0.5, 1.0);
        }
    }

    /**
     * Used with a lure on a mob of the belly about the shore: the oil wells up under it in blots, it sinks into it
     * smoothly with a low sound, and it is marked to come home; the lure spends a use. False if it is not one.
     */
    public static boolean take(ServerPlayer player, Mob mob, ItemStack lure) {
        Event e = of(player.getUUID());
        if (e == null || e.phase != Phase.SHORE) {
            return false;
        }
        for (Riser r : e.risers) {
            if (r.mob == mob && (r.state == 1 || r.state == 4)) {
                ServerLevel level = (ServerLevel) mob.level();
                r.state = 2;
                r.t = 0;
                r.mob.getNavigation().stop();
                r.mob.setNoAi(true);
                // The stain wells up from under its feet; it sinks through the ground under it (nothing of the
                // ground changes).
                // About the mob's own footprint and a block more: the stain's clock is held where its front
                // has come that far (it spreads OUT seconds a block from START), never to its full reach.
                float hold = (float) (STAIN_START + STAIN_OUT * (mob.getBbWidth() / 2 + BLOT_MORE));
                Blot blot = new Blot(nextStain++, mob.getX(), mob.getY(), mob.getZ(), level.getGameTime(),
                        e.ticks + SINK_DELAY + SINK_TICKS + STAIN_STAY, hold);
                stain(player, blot.id, blot.x, blot.y, blot.z, blot.start, -1, 0, hold);
                e.blots.add(blot);
                r.sinkFrom = mob.getY();
                r.sinkTo = mob.getY() - mob.getBbHeight() - 0.4;
                e.taken.add(r.kept);
                BellyLureItem.spend(lure);
                tremor.sound.TrialCues.swallows(level, mob.getX(), mob.getY(), mob.getZ()); // the welling and the sinking
                Tremor.LOGGER.info("belly ending: taken {}", mob.getName().getString());
                return true;
            }
        }
        return false;
    }

    private static void sink(Event e, Riser r, ServerLevel level) {
        if (r.t < SINK_DELAY) {
            return;
        }
        if (r.t == SINK_DELAY) {
            r.mob.noPhysics = true;
            r.mob.setNoGravity(true);
        }
        double k = smooth((r.t - SINK_DELAY) / (double) SINK_TICKS);
        r.mob.setPos(r.mob.getX(), r.sinkFrom + (r.sinkTo - r.sinkFrom) * k, r.mob.getZ());
        drip(level, r.mob, r.sinkFrom - 0.2, 1);
        if (r.t >= SINK_DELAY + SINK_TICKS) {
            r.mob.discard();
            r.state = 3;
            free(e, r);
        }
    }

    private static void free(Event e, Riser r) {
        if (r.slot >= 0) {
            e.slots[r.slot] = false;
            e.nextRise = Math.max(e.nextRise, e.ticks + RISE_EVERY / 2);
        }
    }

    /** Black specks falling off the part of {@code mob} above {@code surface}. */
    private static void drip(ServerLevel level, Mob mob, double surface, int count) {
        double lo = Math.max(mob.getY(), surface), hi = mob.getY() + mob.getBbHeight();
        if (hi <= lo) {
            return;
        }
        OilPatch.specks(level, mob.getX(), (lo + hi) / 2, mob.getZ(), count, mob.getBbWidth() * 0.4, (hi - lo) / 3);
    }

    private static double smooth(double v) {
        v = Math.max(0, Math.min(1, v));
        return v * v * (3 - 2 * v);
    }

    // ---- home ----

    /**
     * Under the black: the shore put away (the copies gone, the caches with what was not taken out of them, the lure
     * taken back), and the player back where they were taken, into the deep middle of
     * a pool of oil about to spread there.
     */
    private static void goHome(Event e, ServerPlayer player, ServerLevel wasteland) {
        PacketDistributor.sendToPlayer(player, TremorBellyPayload.INACTIVE);
        endShore(e, player, wasteland);
        ServerLevel home = player.server.getLevel(e.m.fromLevel);
        if (home == null) {
            home = player.server.overworld();
        }
        BlockPos under = BlockPos.containing(e.m.fromPos).below();
        double x = e.m.fromPos.x, y = e.m.fromPos.y, z = e.m.fromPos.z;
        float yaw = e.m.fromYaw;
        double[] shore = tremor.lair.Lairs.shore(home, player.getUUID());
        if (shore != null) {
            // Taken through a lair, they were brought back to the bottom of its oil: out on its shore instead, under
            // the black, its oil and stain the pool here (the win ends it once they are home, out of its oil).
            e.m.lair = e.m.up = true;
            x = shore[0];
            y = shore[1];
            z = shore[2];
            yaw = (float) shore[3];
            e.m.homeY = y;
        } else {
            // The one column the player rises through is real oil; the rest of what is seen is the stain over the ground.
            e.m.pool = new OilPatch(home, under, 0, 0, 1);
            e.m.centre = e.m.pool.at(under.getX(), under.getZ());
            if (e.m.centre != null) {
                int depth = e.m.pool.deepen(e.m.centre, HOME_DEPTH);
                x = e.m.centre.top.getX() + 0.5;
                z = e.m.centre.top.getZ() + 0.5;
                y = e.m.centre.top.getY() - depth + 1 + 0.05;
                e.m.target = e.m.centre.top.getY() + 1.04;
                e.m.homeY = e.m.centre.top.getY() + 1;
            } else {
                e.m.up = true; // no ground to rise out of: standing where they were
                e.m.homeY = e.m.fromPos.y;
            }
        }
        e.m.homeX = x;
        e.m.homeZ = z;
        moving = true;
        try {
            player.teleportTo(home, x, y, z, Set.of(), yaw, 0);
        } finally {
            moving = false;
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        player.setAirSupply(player.getMaxAirSupply());
        e.phase = Phase.HOME;
        e.ticks = 0;
        Tremor.LOGGER.info("belly ending: home, {}, {} to come", e.m.lair ? String.format(java.util.Locale.ROOT,
                "on the lair's shore at %.1f %.1f %.1f", x, y, z) : e.m.centre != null ? "a column of oil" : "no column",
                e.taken.size());
        status(player, "HOME");
    }

    private static void home(Event e, ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (e.ticks == 2) {
            blackout(player, false, FADE_TICKS + 10);
        }
        if (e.ticks == STAIN_AT && !e.m.lair) {
            e.m.homeStain = nextStain++;
            e.m.homeStart = level.getGameTime();
            stain(player, e.m.homeStain, e.m.homeX, e.m.homeY, e.m.homeZ, e.m.homeStart, -1, 0, 0);
            tremor.sound.TrialCues.stain(level, e.m.homeX, e.m.homeY, e.m.homeZ, false);
        }
        if (e.ticks == LIFT_AT && !e.m.up) {
            PacketDistributor.sendToPlayer(player, new TremorBellyPayload(TremorBellyPayload.RISE, 0, e.m.target, 0, 0));
        }
        // Up once the feet are clear of the column's top block, so the ground can come back under them.
        boolean clear = e.m.centre != null && player.getY() >= e.m.centre.top.getY() + 1 - 0.005;
        if (!e.m.up && e.ticks > LIFT_AT && (clear || e.ticks > LIFT_AT + LIFT_TIMEOUT)) {
            e.m.up = true;
            e.m.upAt = e.ticks;
            if (clear) {
                e.m.pool.restoreNow(); // the column as it was: only the stain is left round them
            }
            PacketDistributor.sendToPlayer(player, TremorBellyPayload.INACTIVE);
            status(player, "UP");
        }
        if (e.m.up && e.m.nextHome < e.taken.size() && e.ticks >= Math.max(e.m.upAt, STAIN_AT + 20) + HOME_FIRST
                + e.m.nextHome * HOME_EVERY) {
            surface(e, player, level, e.taken.get(e.m.nextHome++));
        }
        for (Riser r : e.risers) {
            if (r.state != 0) {
                continue;
            }
            r.t++;
            r.mob.setPos(r.x, r.fromY + (r.toY - r.fromY) * smooth(r.t / (double) HOME_RISE), r.z);
            drip(level, r.mob, r.toY, 2);
            if (r.t >= HOME_RISE) {
                settle(r);
                e.m.lastRiseEnd = e.ticks;
            }
        }
        boolean allUp = e.m.up && e.m.nextHome >= e.taken.size() && e.risers.stream().allMatch(r -> r.state != 0);
        if (e.m.lair && allUp && e.ticks >= Math.max(STAIN_AT + 40, e.m.lastRiseEnd) + HOME_HOLD) {
            Tremor.LOGGER.info("belly ending: done, on the lair's shore");
            status(player, "DONE");
            events.remove(e.run.id);
            return;
        }
        if (allUp && e.m.homeRecede < 0 && e.m.homeStain >= 0
                && e.ticks >= Math.max(Math.max(e.m.upAt, STAIN_AT + 40), e.m.lastRiseEnd) + HOME_HOLD) {
            e.m.homeRecede = level.getGameTime();
            stain(player, e.m.homeStain, e.m.homeX, e.m.homeY, e.m.homeZ, e.m.homeStart, e.m.homeRecede, HOME_RECEDE, 0);
            tremor.sound.TrialCues.stain(level, e.m.homeX, e.m.homeY, e.m.homeZ, true);
            status(player, "RECEDE");
        }
        if (e.m.homeRecede >= 0 && level.getGameTime() >= e.m.homeRecede + HOME_RECEDE) {
            Tremor.LOGGER.info("belly ending: done, the ground whole");
            status(player, "DONE");
            events.remove(e.run.id);
        }
    }

    /** Tells the player's client of a stain of the oil on the ground ({@link TremorBellyStainPayload}). */
    private static void stain(ServerPlayer player, int id, double x, double y, double z, long start, long recede,
                              int recedeTicks, float hold) {
        PacketDistributor.sendToPlayer(player, new TremorBellyStainPayload(id, x, y, z, start, recede, recedeTicks,
                hold));
    }

    /** A chosen mob comes up out of the pool's rim, where there is room, away from the player and the others. */
    private static void surface(Event e, ServerPlayer player, ServerLevel level, Belly.KeptMob kept) {
        Mob mob = Belly.revive(level, kept);
        if (mob == null) {
            Tremor.LOGGER.warn("belly ending: cannot make {} again", kept.type());
            return;
        }
        Belly.forget(player.server, kept);
        // Where there is room on the stain: in front of where the player faces (seen without turning), away from the
        // player and those already up, on ground. Minecraft's yaw 0 looks along +z, so the look is at yaw + 90 degrees.
        double facing = Math.toRadians(player.getYRot() + 90);
        double x = e.m.homeX, z = e.m.homeZ, top = e.m.homeY, bestRoom = -1;
        for (int k = 0; k < 24; k++) {
            double a = facing + (level.random.nextDouble() - 0.5) * 2 * HOME_SPREAD;
            double d = HOME_RIM_IN + (HOME_RIM_OUT - HOME_RIM_IN) * level.random.nextDouble();
            double cx = Math.floor(e.m.homeX + Math.cos(a) * d) + 0.5, cz = Math.floor(e.m.homeZ + Math.sin(a) * d) + 0.5;
            double ground = ground(level, (int) Math.floor(cx), (int) Math.floor(e.m.homeY), (int) Math.floor(cz));
            if (Double.isNaN(ground) || !level.getFluidState(BlockPos.containing(cx, ground, cz)).isEmpty()) {
                continue; // not up into a lair's oil on its shore
            }
            double room = Math.hypot(cx - player.getX(), cz - player.getZ());
            for (Riser r : e.risers) {
                room = Math.min(room, Math.hypot(cx - r.x, cz - r.z));
            }
            if (room > bestRoom) {
                bestRoom = room;
                x = cx;
                z = cz;
                top = ground;
            }
        }
        Riser r = new Riser(kept, mob, x, z, top - mob.getBbHeight() - 0.3, top);
        startRise(r, level.random.nextFloat() * 360);
        level.addFreshEntity(mob);
        e.risers.add(r);
        tremor.sound.TrialCues.rises(level, x, top, z);
    }

    /** The top of the ground at column (x, z) near y (a full block with room over it), or NaN. */
    private static double ground(ServerLevel level, int x, int y, int z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int at = y + 2; at >= y - 3; at--) {
            if (level.getBlockState(pos.set(x, at, z)).isCollisionShapeFullBlock(level, pos)) {
                return level.getBlockState(pos.set(x, at + 1, z)).isCollisionShapeFullBlock(level, pos) ? Double.NaN
                        : at + 1;
            }
        }
        return Double.NaN;
    }

    /** Up at home: itself again, as it was kept. */
    private static void settle(Riser r) {
        r.mob.setPos(r.x, r.toY, r.z);
        r.mob.noPhysics = false;
        r.mob.setNoGravity(r.noGravity);
        r.mob.setNoAi(r.noAi);
        r.mob.setInvulnerable(r.invulnerable);
        r.state = 1;
    }

    // ---- the end ----

    /** The shore put away: copies gone, blots back, caches settled with the store, the lure taken back. */
    private static void endShore(Event e, ServerPlayer player, ServerLevel level) {
        for (Riser r : e.risers) {
            if (r.state != 3) {
                r.mob.discard();
            }
        }
        e.risers.clear();
        e.stranded.forEach(net.minecraft.world.entity.Entity::discard);
        e.stranded.clear();
        if (player != null) {
            for (Blot b : e.blots) {
                stain(player, b.id, b.x, b.y, b.z, b.start, 0, 0, b.hold); // gone under the black
            }
        }
        e.blots.clear();
        if (e.crawl != null) {
            e.crawl.restore(level);
        }
        // What the player took is theirs and off the store already; what still lies in a cache stays the store's.
        ShoreCaches.clear(e.caches, level, player);
        if (player != null) {
            player.getInventory().clearOrCountMatchingItems(s -> s.is(TremorItems.BELLY_LURE.get()), -1,
                    player.inventoryMenu.getCraftSlots());
        }
    }

    /** Ends the ending at once, whatever its phase: everything put back, the player home if still away. */
    private static void end(Event e, MinecraftServer server, boolean bringHome) {
        if (e == null || events.remove(e.run.id) == null) {
            return;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(e.m.player);
        ServerLevel wasteland = server.getLevel(Wasteland.KEY);
        if (e.prepared && wasteland != null) {
            wasteland.getChunkSource().removeRegionTicket(SHORE_TICKET, e.shoreChunk(), SHORE_CHUNKS, e.shoreChunk());
        }
        if (e.phase != Phase.HOME && wasteland != null) {
            endShore(e, player, wasteland);
            if (bringHome && player != null && Wasteland.is(player.level())) {
                ServerLevel home = server.getLevel(e.m.fromLevel);
                moving = true;
                try {
                    player.teleportTo(home != null ? home : server.overworld(), e.m.fromPos.x, e.m.fromPos.y, e.m.fromPos.z,
                            Set.of(), e.m.fromYaw, e.m.fromPitch);
                } finally {
                    moving = false;
                }
            }
        } else if (e.phase == Phase.HOME) {
            for (Riser r : e.risers) {
                if (r.state == 0) {
                    settle(r);
                }
            }
            if (e.m.centre != null) {
                e.m.pool.fill(e.m.centre);
            }
            if (e.m.pool != null) {
                e.m.pool.restoreNow();
            }
        }
        if (player != null) {
            PacketDistributor.sendToPlayer(player, TremorBellyPayload.INACTIVE);
        }
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent logout) {
        Event e = of(logout.getEntity().getUUID());
        if (e != null) {
            end(e, logout.getEntity().getServer(), true);
        }
    }

    public static void onLivingDeath(LivingDeathEvent death) {
        Event e = of(death.getEntity().getUUID());
        if (e != null && death.getEntity() instanceof ServerPlayer player) {
            end(e, player.server, false);
            blackout(player, false, 0);
        }
    }

    /**
     * With the real death off, a blow that would have killed the ending's player is not dealt
     * ({@code tremor.depth.TrialRules}): on the shore
     * it is the way home, as walking into the light is (the same black); under the black and at home the ending goes
     * on. True if {@code player} is the ending's.
     */
    public static boolean taken(ServerPlayer player) {
        Event e = of(player.getUUID());
        if (e == null) {
            return false;
        }
        if (e.phase == Phase.SHORE) {
            leave(e, player);
        }
        return true;
    }

    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent change) {
        Event e = of(change.getEntity().getUUID());
        if (!moving && e != null && change.getEntity() instanceof ServerPlayer player) {
            end(e, player.server, false);
            blackout(player, false, 0);
        }
    }

    public static void onServerStopping(ServerStoppingEvent stopping) {
        for (Event e : List.copyOf(events.values())) {
            end(e, stopping.getServer(), true);
        }
    }

    /** A copy of the shore saved by a server stopped mid-ending never comes back. */
    /**
     * The lure used on a mob: before the mob's own answer to a click (a villager's trades, a horse's saddle, a pet
     * sitting), so the oil takes it whatever it is; in the wasteland the mob's own answer is always held back.
     */
    public static void onEntityInteract(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract use) {
        ItemStack held = use.getItemStack();
        if (!held.is(TremorItems.BELLY_LURE.get()) || !(use.getTarget() instanceof Mob mob)
                || !Wasteland.is(use.getLevel())) {
            return;
        }
        if (use.getEntity() instanceof ServerPlayer p) {
            take(p, mob, held);
        }
        // Held back even when it took nothing (a second click on one sinking): no trades, no saddle, no sitting.
        use.setCanceled(true);
        use.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
    }

    /** A wreck or a swelling struck or used opens ({@link ShoreCaches#click}); the click itself goes on as it would. */
    public static void onLeftClickBlock(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock hit) {
        clicked(hit.getEntity(), hit.getPos());
    }

    public static void onRightClickBlock(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock use) {
        clicked(use.getEntity(), use.getPos());
    }

    private static void clicked(net.minecraft.world.entity.player.Player by, BlockPos pos) {
        Event e = by instanceof ServerPlayer p ? of(p.getUUID()) : null;
        if (e != null && e.phase == Phase.SHORE && by instanceof ServerPlayer player && Wasteland.is(player.level())) {
            ShoreCaches.click(e.caches, player.serverLevel(), player, pos);
        }
    }

    public static void onEntityJoin(EntityJoinLevelEvent join) {
        if (join.loadedFromDisk() && join.getEntity().getTags().contains(SHADE)) {
            join.setCanceled(true);
        }
    }

    /** For the autotest's waitfor ({@link tremor.command.ScriptStatus}). */
    private static void status(ServerPlayer player, String phase) {
        tremor.command.ScriptStatus.bar(player, "belly: " + phase);
    }

    private static void blackout(ServerPlayer player, boolean dark, int fadeTicks) {
        PacketDistributor.sendToPlayer(player, new TremorBlackoutPayload(dark, fadeTicks));
    }
}
