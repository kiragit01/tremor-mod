package tremor.wasteland;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.core.shape.AbyssFunnel;
import tremor.core.shape.FrontField;
import tremor.core.shape.FrontTrajectory;
import tremor.core.shape.PoolEdge;
import tremor.core.shape.WaveHills;
import tremor.depth.TrialRuns;
import tremor.network.TremorBlackoutPayload;
import tremor.network.TremorWastelandPayload;

/**
 * The wasteland, a prototype of the opening act of 1.5.0, one event per run of the trial ({@link TrialRuns}, each in
 * its own region, slot 0 at today's places), entered by a debug command and
 * kept only in memory: a silent pink plain under a soft blue sky where the player wanders; then a wave of the
 * creature's hills coming out of the haze behind them, and far ahead of them a lit hole forming, around it a wide
 * shallow pool of black oil spreading, whose inner part gives way under the player, who sinks into the deep black water under it. The screen goes dark and
 * the player is brought back where they came from (the next act will begin there). Caught by the wave first, the
 * player is brought back too.
 * <p>
 * The phases run on the server tick; the client hears of every change ({@link TremorWastelandPayload}), draws the wave
 * from it the same way the server measures it ({@link FrontField}) and pulls its own player down while sinking (the
 * player's motion is the client's: pushed from here, it jerks).
 */
public final class Wasteland {
    public static final ResourceKey<Level> KEY =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "wasteland"));

    /** Where the player arrives, facing a random way (slot 0's; a run's own is shifted by its slot). */
    public static final double ARRIVE_X = 0.5, ARRIVE_Z = 0.5;
    static final int FADE_IN_TICKS = 20;
    /** Dark after the move, for the chunks around to arrive. */
    static final int ARRIVE_TICKS = 30;
    static final int FADE_OUT_TICKS = 20;
    /** The calm ends after CALM_TICKS, or once the player is CALM_WALK blocks from where they arrived. */
    static final double CALM_WALK = 40;
    static final int CALM_TICKS = 30 * 20;
    /**
     * The wave starts this far behind the player and the hole forms {@code HOLE_AHEAD} ahead of them (blocks). Close
     * enough that a sprint-jumper, keeping ahead of a wave coming at its far pace, has it at their heels by the time
     * they reach the oil ({@link FrontTrajectory}); far enough that it comes out of the haze.
     */
    public static final double WAVE_BEHIND = 200;
    static final double HOLE_AHEAD = 170;
    /** The client hears where the wave is this often (ticks). */
    static final int REPORT_TICKS = 5;
    static final double CATCH_HEIGHT = 1.5;
    /**
     * The ground this high under the player starts the fade of being caught (blocks): their feet half a block deep in
     * what is drawn. The wave's feet are held down until the last block before they catch (FrontField.low), so lower
     * than this nothing has closed over the player yet, and the screen would go dark round a runner who keeps ahead.
     */
    static final double CLOSING_HEIGHT = 0.5;
    static final double DROP_MIN = 20, DROP_MAX = 29;
    static final int LID_TICKS = 40;
    /** The oil takes a player who has not moved more than STILL_RADIUS blocks for STILL_TICKS. */
    static final double STILL_RADIUS = 0.5;
    static final int STILL_TICKS = 40;
    static final double LID_RADIUS = 2.5;
    static final int SINK_TICKS = 80;
    static final int SINK_DARK_AT = 20;
    static final int SINK_DARK_TICKS = 40;
    static final int CAUGHT_DARK_TICKS = 10;

    enum Phase { ENTERING, CALM, WAVE, SINKING, CAUGHT, OUT }

    /** The events by their run's id. */
    private static final Map<Integer, Event> events = new LinkedHashMap<>();
    /** True while this class moves its player across dimensions, so that the move does not end the event. */
    private static boolean moving;
    /** How the wave's body is drawn ({@code /tremor wasteland look}), for the owner to compare (for every run). */
    private static int look = TremorWastelandPayload.LOOK_CHAOS, chaosTicks = 8;
    /** Where the last way out formed in each slot, to put the plain back there at that slot's next entry. */
    private static final Map<Integer, int[]> lastHole = new java.util.HashMap<>();
    /** The last oil that came for someone outside the ring in each slot, put back to the plain at its next entry. */
    private static final Map<Integer, WastelandScene.Crawl> lastCrawl = new java.util.HashMap<>();

    /**
     * What belongs to one member of a run, apart from the run's own scene (the wave, the way out, the seed): who they
     * are and where they go home to, how the screen closes over them, how long they have stood still, a totem's save,
     * the oil coming for them outside the ring. One per run for now.
     */
    private static final class Member {
        final UUID player;
        final ResourceKey<Level> fromLevel;
        final Vec3 fromPos;
        final float fromYaw, fromPitch;
        /** Whether the screen is going dark as the wave closes over the player. */
        boolean closing;
        /** Where the player has stood still since, and for how many ticks. */
        double stillX, stillZ;
        int stillTicks;
        /** A totem of undying answered a killing blow: the stage begins again ({@link #saved}). */
        boolean saved;
        /** The oil coming for the player outside the ring once it has closed; null while they keep inside it. */
        WastelandScene.Crawl crawl;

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
        final long seed;
        final double dropAt;
        /** The side the wave comes from (radians) and the way the player faces on arrival (degrees). */
        final double waveAngle;
        final float arriveYaw;
        Phase phase = Phase.ENTERING;
        int ticks;
        Set<Long> lid = Set.of();
        double startX, startZ;
        long waveStart = -1;
        double originX, originZ, dirX, dirZ = 1;
        /** The way out forming in front of the player; null before the wave. */
        WastelandScene.Forming forming;
        int holeX, holeZ;
        final FrontTrajectory trajectory = new FrontTrajectory();
        /** Where the player was {@code speedTicks} ago, and how fast they ran over the last half second. */
        double lastX, lastZ, runSpeed = FrontTrajectory.PACE;
        int speedTicks;
        /** For the proof's table: the least and summed gap while the wave was within reach, over how many ticks. */
        double least = Double.MAX_VALUE, sumGap;
        int heeled, reported;
        /** Whether the sinking leads on into the Depth ({@code tremor.depth.Depth}) instead of home. */
        boolean toDepth;
        /** The way out's place is chosen but it is not built yet (its chunks loading, then a few rows a tick). */
        boolean holePending;
        /** The slot's last way out, put back to the plain a few rows a tick under the arrival's black; null: none left. */
        int[] oldHole;
        /** The next row (dx) of the plain being put back, the last way out's, then the new one's; MIN_VALUE: none going. */
        int restoreRow = Integer.MIN_VALUE;
        /** Of the way out's building: the game time it began, the time spent putting the plain back and laying out. */
        long buildBegan;
        long restoreNanos, layoutNanos;
        /** Pieces of the player's own world for the mirage ({@link Mirage}), cut as they were taken. */
        final tremor.network.TremorMiragePayload mirage;
        /** The sleeping hills on the way, placed as the wave comes ({@link WaveHills}); null before it. */
        WaveHills hills;
        /** When each hill was woken (game time, -1 while it sleeps), and where it strikes (x then z). */
        final long[] hillWoke = asleep();
        final double[] hillAims = new double[2 * WaveHills.COUNT];
        /** The runner's velocity over the last half second (blocks a second). */
        double velX, velZ;
        /** When a sleeping hill last touched the player (game time, -1 never), and how many times it has. */
        long touchedAt = -1;
        int touches;

        /** The same stage again, from its start: the same way home, the same wave. */
        Event(Event old) {
            run = old.run;
            m = new Member(old.m.player, run.home(old.m.player));
            seed = old.seed;
            dropAt = old.dropAt;
            waveAngle = old.waveAngle;
            arriveYaw = old.arriveYaw;
            toDepth = old.toDepth;
            mirage = old.mirage;
            if (old.oldHole != null) {
                oldHole = old.oldHole;
                restoreRow = old.restoreRow;
            }
        }

        Event(ServerPlayer p, TrialRuns.Run run, long seed) {
            this.run = run;
            m = new Member(p.getUUID(), run.home(p.getUUID()));
            this.seed = seed;
            java.util.Random random = new java.util.Random(seed);
            dropAt = DROP_MIN + random.nextDouble() * (DROP_MAX - DROP_MIN);
            waveAngle = random.nextDouble() * 2 * Math.PI;
            arriveYaw = random.nextFloat() * 360 - 180;
            mirage = Mirage.cut(p.serverLevel(), p.position(), seed); // still where they are taken, its chunks loaded
        }

        /** The wave now, its sleeping hills with it, as the player's client draws it around the player. */
        FrontField field(long gameTime, ServerPlayer p) {
            tremor.core.math.Vec3 at = new tremor.core.math.Vec3(p.getX(), WastelandScene.TOP + 1, p.getZ());
            double age = (gameTime - waveStart) / 20.0;
            return new FrontField(originX, originZ, dirX, dirZ, trajectory.travelled(), seed, age, holeX + 0.5,
                    holeZ + 0.5, false, at, at, FrontField.MAX_SCAN_RADIUS, false,
                    hills == null ? null : hills.frame(age, waveStart, hillWoke, hillAims));
        }

        /** Moves the wave on by a tick after the player, and tells the client every few ticks. */
        void advance(ServerPlayer p, long gameTime) {
            // From the front's line where it passes the player: beside its axis the line stands further forward.
            double ahead = field(gameTime, p).ahead(p.getX(), p.getZ());
            double dx = p.getX() - (holeX + 0.5), dz = p.getZ() - (holeZ + 0.5);
            double toOil = Math.hypot(dx, dz) - PoolEdge.outer(Math.atan2(dz, dx), PoolEdge.phase(seed));
            // Measured over half a second: the client's moves may reach the server unevenly from tick to tick. The pace
            // is told the whole speed: a sprint-jumper weaving round the sleeping hills is no slower for it (told only
            // the part along the wave's line, a weave of four seconds let it count them a plain sprinter, and it
            // surged); running off at an angle still cannot beat it, as it never eases back (FrontFlankTest).
            if (++speedTicks >= 10) {
                runSpeed = Math.max(0, (p.getX() - lastX) * dirX + (p.getZ() - lastZ) * dirZ) * 20 / speedTicks;
                velX = (p.getX() - lastX) * 20 / speedTicks;
                velZ = (p.getZ() - lastZ) * 20 / speedTicks;
                lastX = p.getX();
                lastZ = p.getZ();
                speedTicks = 0;
            }
            double speed = Math.hypot(velX, velZ);
            trajectory.step(0.05, ahead, toOil, speed, FrontTrajectory.tuning(tremor.config.Difficulty.current().gameLevel(p.level().getDifficulty().getId())));
            if (toOil > 0 && ahead - FrontTrajectory.LEAD < 2 * tremor.core.chase.ChasePace.wanted(
                    FrontTrajectory.tuning(tremor.config.Difficulty.current().gameLevel(p.level().getDifficulty().getId())), FrontTrajectory.PACE)) {
                // For the proof's table: how near it kept while the player ran within its reach.
                least = Math.min(least, ahead - FrontTrajectory.LEAD);
                sumGap += ahead - FrontTrajectory.LEAD;
                heeled++;
            }
            if (gameTime % 20 == 0) {
                // For the film's report: how the wave keeps to the runner.
                Tremor.LOGGER.info(String.format(java.util.Locale.ROOT,
                        "wasteland front: speed %.2f, player %.1f ahead of the crest (%.1f of its lead, wanted %.1f),"
                                + " %.1f from the oil, running %.2f", trajectory.speed(), ahead, ahead - FrontTrajectory.LEAD,
                        trajectory.wanted(toOil, FrontTrajectory.tuning(tremor.config.Difficulty.current().gameLevel(p.level().getDifficulty().getId()))), toOil, speed));
            }
            if (gameTime % REPORT_TICKS == 0) {
                send(this, p);
            }
        }
    }

    private Wasteland() {
    }

    private static long[] asleep() {
        long[] woke = new long[WaveHills.COUNT];
        java.util.Arrays.fill(woke, -1);
        return woke;
    }

    /** Whether {@code level} is the wasteland (either side). */
    public static boolean is(Level level) {
        return level.dimension() == KEY;
    }

    /** Whether (x, z) lies in the oil's outline round the way out of the run now, the way out too; false before it. */
    static boolean inLake(double x, double z) {
        for (Event e : events.values()) {
            double dx = x - (e.holeX + 0.5), dz = z - (e.holeZ + 0.5);
            if (e.waveStart >= 0 && Math.hypot(dx, dz) <= PoolEdge.outer(Math.atan2(dz, dx), PoolEdge.phase(e.seed)) + 1) {
                return true;
            }
        }
        return false;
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

    /** Ends the event of {@code player}, returning it (or null). */
    private static Event remove(UUID player) {
        Event e = of(player);
        if (e != null) {
            drop(e);
        }
        return e;
    }

    /** Takes the event out; a last way out it had not put back yet is left to the slot's next entry. */
    private static void drop(Event e) {
        events.remove(e.run.id);
        if (e.oldHole != null) {
            lastHole.putIfAbsent(e.run.slot, e.oldHole);
        }
    }

    /** Whether the wasteland holds {@code run} now. */
    public static boolean holds(TrialRuns.Run run) {
        return events.containsKey(run.id);
    }

    /**
     * The way out of every live run's wasteland, once it forms, and how far round it no stale repaint may touch: its
     * area, which it puts back to the plain as it begins and forms nothing past. (Eight blocks more, the ending's
     * margin, left a stale chunk's columns there unpainted for the session: a ring of an earlier session's pool by
     * the new shore.)
     */
    static List<int[]> holes() {
        List<int[]> holes = new ArrayList<>();
        for (Event e : events.values()) {
            if (e.waveStart >= 0) {
                holes.add(new int[]{e.holeX, e.holeZ, WastelandScene.AREA});
            }
        }
        return holes;
    }

    // ---- commands ----

    /** {@code /tremor wasteland <enter|leave|status>} */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("wasteland")
                .then(Commands.literal("enter").executes(ctx -> enterCommand(ctx, null, false))
                        .then(Commands.literal("depth").executes(ctx -> enterCommand(ctx, null, true)))
                        .then(Commands.argument("seed", com.mojang.brigadier.arguments.LongArgumentType.longArg())
                                .executes(ctx -> enterCommand(ctx,
                                        com.mojang.brigadier.arguments.LongArgumentType.getLong(ctx, "seed"), false))
                                .then(Commands.literal("depth").executes(ctx -> enterCommand(ctx,
                                        com.mojang.brigadier.arguments.LongArgumentType.getLong(ctx, "seed"), true)))))
                .then(Commands.literal("leave").executes(Wasteland::leaveCommand))
                .then(Commands.literal("beyond").executes(Wasteland::beyondCommand))
                .then(Commands.literal("beach").executes(Wasteland::beachCommand))
                .then(Commands.literal("status").executes(Wasteland::statusCommand))
                .then(Commands.literal("check").executes(ctx -> checkCommand(ctx, 80))
                        .then(Commands.argument("radius", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 200))
                                .executes(ctx -> checkCommand(ctx, com.mojang.brigadier.arguments.IntegerArgumentType
                                        .getInteger(ctx, "radius")))))
                .then(Commands.literal("look")
                        .then(Commands.literal("plain").executes(ctx -> lookCommand(ctx, TremorWastelandPayload.LOOK_PLAIN)))
                        .then(Commands.literal("oil").executes(ctx -> lookCommand(ctx, TremorWastelandPayload.LOOK_OIL)))
                        .then(Commands.literal("chaos").executes(ctx -> lookCommand(ctx, TremorWastelandPayload.LOOK_CHAOS))
                                .then(Commands.argument("ticks", com.mojang.brigadier.arguments.IntegerArgumentType
                                        .integer(1, 200)).executes(ctx -> {
                                            chaosTicks = com.mojang.brigadier.arguments.IntegerArgumentType
                                                    .getInteger(ctx, "ticks");
                                            return lookCommand(ctx, TremorWastelandPayload.LOOK_CHAOS);
                                        }))));
    }

    /**
     * Counts the neighbouring columns round the way out (or the player, before there is one) whose surfaces differ by
     * more than two layers: on this plain there should be none, the abyss's edge aside.
     */
    private static int checkCommand(CommandContext<CommandSourceStack> ctx, int radius) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel level = player.server.getLevel(KEY);
        if (level == null) {
            return 0;
        }
        Event e = of(player.getUUID());
        boolean hole = e != null && e.waveStart >= 0;
        int cx = hole ? e.holeX : player.getBlockX(), cz = hole ? e.holeZ : player.getBlockZ();
        String text = "Wasteland check: " + WastelandScene.check(level, cx, cz, radius, 2);
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int lookCommand(CommandContext<CommandSourceStack> ctx, int to) throws CommandSyntaxException {
        look = to;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = of(player.getUUID());
        if (e != null) {
            send(e, player);
        }
        ctx.getSource().sendSuccess(() -> Component.literal("The wave's look: " + switch (to) {
            case TremorWastelandPayload.LOOK_OIL -> "a crust of ground over oil";
            case TremorWastelandPayload.LOOK_CHAOS -> "chaos, every " + chaosTicks + " ticks or so";
            default -> "plain ground";
        }), false);
        return 1;
    }

    /**
     * @param seed    fixes the side the wave comes from, the facing on arrival and the drop (a film); null: random
     * @param toDepth whether the end of the sinking leads on into the Depth under black instead of home
     */
    private static int enterCommand(CommandContext<CommandSourceStack> ctx, Long seed, boolean toDepth)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!enter(player, seed, toDepth)) {
            ctx.getSource().sendFailure(Component.literal(player.server.getLevel(KEY) != null ? "The trial cannot take you now"
                    : "The wasteland dimension is missing"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Into the wasteland"), false);
        return 1;
    }

    /**
     * Takes {@code player} into the wasteland: the screen goes dark and the scene begins (also the shards' ritual,
     * {@code tremor.entity.Ritual}, under its own black). False if the wasteland is in use or missing.
     */
    public static boolean enter(ServerPlayer player, Long seed, boolean toDepth) {
        return enter(player, seed, toDepth, player.position());
    }

    /**
     * {@link #enter(ServerPlayer, Long, boolean)} from {@code from}, where they were taken: their way home and the pool
     * left there (the ritual's: where they stood, not down in the mud its oil sank them into).
     */
    public static boolean enter(ServerPlayer player, Long seed, boolean toDepth, Vec3 from) {
        TrialRuns.Run run = tremor.depth.TrialRules.busy(player) ? null
                : TrialRuns.open(player, player.level().dimension(), from, player.getYRot(), player.getXRot());
        if (run == null) {
            return false;
        }
        Event e = new Event(player, run, seed != null ? seed : player.getRandom().nextLong());
        e.toDepth = toDepth;
        events.put(run.id, e);
        tremor.lair.Lairs.taken(player, toDepth, from); // a pool of oil stays where they were taken
        tremor.sound.TrialCues.taken(player); // the ground is heard swallowing them
        blackout(player, true, FADE_IN_TICKS);
        // The hints open under the black: the plain's calm comes before its wave, time to read them.
        if (tremor.lair.WorldLairs.taking(player)) {
            tremor.advancement.TremorTriggers.fire(tremor.advancement.TremorTriggers.CAUGHT, player);
        }
        tremor.advancement.TremorTriggers.fire(tremor.advancement.TremorTriggers.WASTELAND, player);
        return true;
    }

    private static int leaveCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (of(player.getUUID()) == null) {
            ctx.getSource().sendFailure(Component.literal("Not in the wasteland"));
            return 0;
        }
        bringBack(player);
        blackout(player, false, FADE_OUT_TICKS);
        return 1;
    }

    /**
     * Puts the player outside the ring, past the pool's far side on the wave's own way, on the ground, as a pearl or an
     * elytra would: to see the border take them once the ring has closed.
     */
    private static int beyondCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = of(player.getUUID());
        if (e == null || e.waveStart < 0) {
            ctx.getSource().sendFailure(Component.literal("No pool yet"));
            return 0;
        }
        FrontField field = e.field(player.level().getGameTime(), player);
        double d = PoolEdge.OUTER;
        while (field.beyondRing(e.holeX + 0.5 + e.dirX * d, e.holeZ + 0.5 + e.dirZ * d) < 18) { // past its outer slope too
            d++;
        }
        double x = e.holeX + 0.5 + e.dirX * d, z = e.holeZ + 0.5 + e.dirZ * d, far = d;
        player.teleportTo(x, WastelandScene.surface((int) Math.floor(x), (int) Math.floor(z)), z);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
                "Beyond the ring, %.0f blocks from the hole", far)), false);
        return 1;
    }

    /**
     * Puts the player on the beach inside the ring, on the first cell out of the oil on the side the wave comes from:
     * to see the ring take one who is not in the oil once it has closed, and to watch the ring rise round them.
     */
    private static int beachCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = of(player.getUUID());
        if (e == null || e.waveStart < 0) {
            ctx.getSource().sendFailure(Component.literal("No pool yet"));
            return 0;
        }
        ServerLevel level = (ServerLevel) player.level();
        double d = PoolEdge.OUTER - PoolEdge.RAGGED - 3;
        int x, z;
        do {
            d += 0.5;
            x = (int) Math.floor(e.holeX + 0.5 - e.dirX * d);
            z = (int) Math.floor(e.holeZ + 0.5 - e.dirZ * d);
        } while (d < PoolEdge.OUTER + PoolEdge.RAGGED + 4 && inOil(level, x, z));
        double eighths = WastelandScene.surfaceEighths(level, x, z), far = d;
        player.teleportTo(x + 0.5, WastelandScene.TOP + (Double.isNaN(eighths) ? 8 : eighths) / 8.0 + 0.05, z + 0.5);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(java.util.Locale.ROOT,
                "On the beach, %.1f blocks from the hole", far)), false);
        return 1;
    }

    /**
     * Whether (x, z) is in the oil: inside its outline short of the frayed edge (the way out in its middle with it), or
     * on a cell of its bed or deep oil. The beach round it, a block or two of ground at the oil's level, is not.
     */
    private static boolean overOil(ServerLevel level, Event e, double x, double z) {
        double dx = x - (e.holeX + 0.5), dz = z - (e.holeZ + 0.5);
        // The edge frays by up to 0.8 a cell, and a point lies up to 0.71 from the middle of its cell.
        return Math.hypot(dx, dz) < PoolEdge.outer(Math.atan2(dz, dx), PoolEdge.phase(e.seed)) - 1.6
                || inOil(level, (int) Math.floor(x), (int) Math.floor(z));
    }

    /** Whether the column at (x, z) is the oil's at the plain's top: its bed or the deep oil. */
    private static boolean inOil(ServerLevel level, int x, int z) {
        var state = level.getBlockState(new BlockPos(x, WastelandScene.TOP, z));
        return state.is(TremorBlocks.OIL_BED.get()) || state.is(TremorBlocks.OIL.get());
    }

    /** {@code /tremor wasteland status}: every run's wasteland, the asking player's first, then the runs. */
    private static int statusCommand(CommandContext<CommandSourceStack> ctx) {
        List<Event> all = new ArrayList<>(events.values());
        ServerPlayer asking = ctx.getSource().getPlayer();
        all.sort(java.util.Comparator.comparing(e -> asking == null || !e.m.player.equals(asking.getUUID())));
        StringBuilder text = new StringBuilder(all.isEmpty() ? "Wasteland: no event" : "");
        for (Event e : all) {
            text.append(text.isEmpty() ? "" : "\n").append(String.format(java.util.Locale.ROOT,
                    "Wasteland: %s, tick %d, dropAt %.1f, arrival yaw %.0f, wave from yaw %.0f (look there for it), hole at %s,"
                            + " lid %d cells, front %.1f at %.2f b/s (%s)", e.phase, e.ticks, e.dropAt, e.arriveYaw,
                    Math.toDegrees(Math.atan2(Math.cos(e.waveAngle), -Math.sin(e.waveAngle))),
                    e.waveStart < 0 ? "not yet" : e.holeX + " " + e.holeZ, e.lid.size(), e.trajectory.travelled(),
                    e.trajectory.speed(), e.run));
        }
        text.append("\n").append(TrialRuns.describe());
        String said = text.toString();
        ctx.getSource().sendSuccess(() -> Component.literal(said), false);
        return 1;
    }

    // ---- the timeline ----

    public static void onServerTick(ServerTickEvent.Post tick) {
        if (events.isEmpty()) {
            return;
        }
        MinecraftServer server = tick.getServer();
        ServerLevel level = server.getLevel(KEY);
        if (level != null) {
            // Every live run's way out and ending pool is its scene's own, not a stale chunk.
            List<int[]> spare = holes();
            spare.addAll(BellyEnding.pools());
            WastelandScene.repaint(level, spare);
        }
        for (Event e : List.copyOf(events.values())) {
            tick(e, server, level);
        }
    }

    private static void tick(Event e, MinecraftServer server, ServerLevel level) {
        ServerPlayer player = server.getPlayerList().getPlayer(e.m.player);
        if (player == null || level == null) {
            drop(e);
            return;
        }
        if (e.m.saved) {
            // Back at the stage's start under the black, as on arrival: the plain put back, the calm, the wave again.
            Event again = new Event(e);
            events.put(e.run.id, again);
            blackout(player, true, FADE_IN_TICKS);
            send(again, player);
            return;
        }
        e.ticks++;
        if (e.oldHole != null) {
            putBack(e, level);
        }
        if (e.holePending) {
            formHole(e, level);
        }
        if (e.forming != null && !e.holePending && !e.forming.tick(level)) {
            e.forming = null;
        }
        switch (e.phase) {
            case ENTERING -> entering(e, player, level);
            case CALM, WAVE -> running(e, player, level);
            case SINKING -> sinking(e, player, level);
            case CAUGHT -> {
                // The wave's catch is a death (TrialRules); home unharmed only where no blow is dealt.
                if (e.ticks == CAUGHT_DARK_TICKS + 2 && !tremor.depth.TrialRules.take(player, tremor.depth.TrialRules.WAVE)) {
                    bringBack(player);
                    tremor.command.ScriptStatus.chat(player, "The wave caught you");
                    blackout(player, false, FADE_OUT_TICKS);
                }
            }
            case OUT -> {
                // Home unharmed under the black: no win, so the pool where they were taken becomes a lair as after any
                // loss (tremor.lair.Lairs: the run over with its player out of the trial and nothing won).
                if (e.ticks == FADE_OUT_TICKS + 2) {
                    bringBack(player);
                    tremor.command.ScriptStatus.chat(player, "You left the trial early");
                    blackout(player, false, FADE_OUT_TICKS);
                }
            }
        }
    }

    private static void entering(Event e, ServerPlayer player, ServerLevel level) {
        if (e.ticks == 1 && e.oldHole == null) {
            // An empty plain: whatever formed last time in this slot is put back as it was, a few rows a tick (putBack)
            // while the screen goes black and the player arrives, its chunks loaded ahead.
            e.oldHole = lastHole.remove(e.run.slot);
            if (e.oldHole != null) {
                net.minecraft.world.level.ChunkPos at = new net.minecraft.world.level.ChunkPos(e.oldHole[0] >> 4,
                        e.oldHole[1] >> 4);
                level.getChunkSource().addRegionTicket(HOLE_TICKET, at, HOLE_CHUNKS, at);
            }
        }
        if (e.ticks == FADE_IN_TICKS) {
            WastelandScene.Crawl crawl = lastCrawl.remove(e.run.slot);
            if (crawl != null) {
                crawl.restore(level);
            }
            e.startX = ARRIVE_X + e.run.dx;
            e.startZ = ARRIVE_Z + e.run.dz;
            moving = true;
            try {
                player.teleportTo(level, e.startX,
                        WastelandScene.surface((int) Math.floor(e.startX), (int) Math.floor(e.startZ)), e.startZ, Set.of(),
                        e.arriveYaw, 0);
            } finally {
                moving = false;
            }
            player.setDeltaMovement(Vec3.ZERO);
            player.resetFallDistance();
            PacketDistributor.sendToPlayer(player, e.mirage);
        } else if (e.ticks >= FADE_IN_TICKS + ARRIVE_TICKS && e.oldHole == null) {
            // (The black holds on while the last way out is still being put back: its chunks were slow to come.)
            blackout(player, false, FADE_OUT_TICKS);
            change(e, player, Phase.CALM);
        }
    }

    private static void running(Event e, ServerPlayer player, ServerLevel level) {
        if (e.phase == Phase.CALM) {
            if (Math.hypot(player.getX() - e.startX, player.getZ() - e.startZ) >= CALM_WALK || e.ticks >= CALM_TICKS) {
                startWave(e, player, level);
            }
            return;
        }
        e.advance(player, level.getGameTime());
        if (player.getY() < WastelandScene.TOP
                && Math.hypot(player.getX() - (e.holeX + 0.5), player.getZ() - (e.holeZ + 0.5)) <= AbyssFunnel.REACH) {
            // Down into the way out in the middle of the lake before the Depth (an ender pearl over the wave and the
            // oil, wings): the owner keeps it, but it wins nothing (2026-11-17: the lair forms all the same, "fair").
            // Into its light as on the belly's shore, and home.
            report(e, level, "out through the way out");
            e.phase = Phase.OUT;
            e.ticks = 0;
            tremor.command.ScriptStatus.bar(player, "wasteland: OUT");
            tremor.sound.TrialCues.intoLight(player);
            blackout(player, true, FADE_OUT_TICKS);
            return;
        }
        // A spectator or a creative player (a camera for a film) is not caught.
        boolean camera = player.isSpectator() || player.isCreative();
        FrontField field = e.field(level.getGameTime(), player);
        hills(e, player, level, field);
        // The wave's own ground catches; a sleeping hill's only touches (hurts, slows, the wave gains: touched).
        double under = camera ? 0 : field.waveAt(player.getX(), player.getZ());
        if (!camera && under < CATCH_HEIGHT && field.at(player.getX(), player.getY(), player.getZ()) >= CATCH_HEIGHT) {
            touched(e, player, level, field.hills());
        }
        if (!e.m.closing && under >= CLOSING_HEIGHT) {
            // The ground starts to rise under the player: the screen starts going dark now, so that it is nearly
            // black by the time the wall has closed over their head (blocks filling the view, not a cut to black).
            e.m.closing = true;
            blackout(player, true, CAUGHT_DARK_TICKS);
        } else if (e.m.closing && under < CLOSING_HEIGHT / 3) {
            e.m.closing = false;
            blackout(player, false, CAUGHT_DARK_TICKS);
        }
        if (under >= CATCH_HEIGHT) {
            report(e, level, e.touches > 0 ? "caught after " + e.touches + " touch" + (e.touches > 1 ? "es" : "")
                    + " of the sleeping hills" : "caught");
            change(e, player, Phase.CAUGHT);
            return;
        }
        boolean inOil = level.getBlockState(player.blockPosition()).is(TremorBlocks.OIL_BED.get());
        if (e.m.crawl == null && e.phase == Phase.WAVE && !camera && !inOil && field.ringClosed()
                && !overOil(level, e, player.getX(), player.getZ())) {
            // The ring is the border: whoever is outside it once it has closed (run, flown or pearled off) is taken
            // as the lake takes them, by the oil coming for them along the ground (the owner, 2026-11-17); and so is
            // whoever is not in the oil inside it, on the block or two of beach the wave never reaches.
            e.m.crawl = new WastelandScene.Crawl(player.getX(), player.getZ());
            lastCrawl.put(e.run.slot, e.m.crawl);
            tremor.sound.TrialCues.stain(level, player.getX(), WastelandScene.TOP + 1, player.getZ(), false);
            tremor.command.ScriptStatus.bar(player, "wasteland: BORDER");
            report(e, level, field.beyondRing(player.getX(), player.getZ()) > 0 ? "outside the ring" : "on the beach");
        }
        if (e.m.crawl != null) {
            e.m.crawl.tick(level, player.getX(), player.getZ());
            if (inOil || !player.onGround() && e.m.crawl.under(player.getX(), player.getZ())) {
                // In its oil (or the lake's, flown back), or over it off the ground (wings, rockets, a jump): the bed
                // gives way under them as when they stand in the lake, and the sinking draws them down into it.
                Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "wasteland: the border's oil has %s %s at %.1f %.1f"
                        + " %.1f, %.0f blocks from the run's arrival (%s)", player.getGameProfile().getName(),
                        inOil ? "in it" : "in the air over it", player.getX(), player.getY(), player.getZ(),
                        Math.hypot(player.getX() - ARRIVE_X - e.run.dx, player.getZ() - ARRIVE_Z - e.run.dz), e.run));
                WastelandScene.sinkUnder(level, e.lid, player.getX(), player.getZ(), e.holeX, e.holeZ);
                change(e, player, Phase.SINKING);
                return;
            }
        }
        if (Math.hypot(player.getX() - e.m.stillX, player.getZ() - e.m.stillZ) > STILL_RADIUS) {
            e.m.stillX = player.getX();
            e.m.stillZ = player.getZ();
            e.m.stillTicks = 0;
        } else {
            e.m.stillTicks++;
        }
        if (inOil && e.phase == Phase.WAVE && e.heeled >= 0 && e.reported == 0) {
            report(e, level, "reached the oil");
            e.reported = 1;
        }
        if (inOil && e.m.stillTicks >= STILL_TICKS) {
            // The oil itself takes one who stands: the deep oil is made under them, and the bed gives way as below.
            WastelandScene.sinkUnder(level, e.lid, player.getX(), player.getZ(), e.holeX, e.holeZ);
            change(e, player, Phase.SINKING);
        } else if (inOil && Math.hypot(player.getX() - (e.holeX + 0.5), player.getZ() - (e.holeZ + 0.5)) <= e.dropAt) {
            change(e, player, Phase.SINKING);
        }
    }

    /** One line for the proof's table: how the run went and how near the wave kept while it was within reach. */
    private static void report(Event e, ServerLevel level, String how) {
        String gap = e.heeled == 0 ? "the wave never within reach" // no samples: a teleport, a pearl
                : String.format(java.util.Locale.ROOT, "least %.1f mean %.1f blocks behind", e.least, e.sumGap / e.heeled);
        long woken = java.util.Arrays.stream(e.hillWoke).filter(t -> t >= 0).count();
        Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "wasteland report: %s; %s; %.1f s after the wave began;"
                + " %d sleeping hills woken", how, gap, (level.getGameTime() - e.waveStart) / 20.0, woken));
    }

    /** Ticks a woken hill shudders before it strikes, and the strike's. */
    private static final int SHUDDER_TICKS = (int) Math.round(WaveHills.SHUDDER * 20),
            STRIKE_TICKS = (int) Math.round(WaveHills.STRIKE * 20);
    /**
     * A sleeping hill's touch (the owner, 2026-11-27, took "a touch does not eat at once"): it hurts this much (never
     * the last of the player's health: the trial's blows are its own), slows them this long, by this much (Slowness
     * IV), and no new touch counts this soon after (the client throws them off it meanwhile).
     */
    private static final float TOUCH_HURT = 4;
    private static final int TOUCH_SLOW_TICKS = 20, TOUCH_SLOW = 3, TOUCH_AGAIN_TICKS = 30;

    /**
     * A sleeping hill's ground lifted under the player: it hurts them (told from the hill, the camera's tilt, no knock:
     * the wave's blow takes none, nor moves the body) and slows them a second; their client throws them off it
     * ({@code tremor.client.wasteland.WastelandGround}, the server never moving their body) and holds their jumps as
     * long; and the wave behind takes a share of their lead ({@link FrontTrajectory#touched}): the second touch is the
     * wave's, which runs them down.
     */
    private static void touched(Event e, ServerPlayer player, ServerLevel level, WaveHills.Frame hills) {
        long now = level.getGameTime();
        if (hills == null || e.touchedAt >= 0 && now - e.touchedAt < TOUCH_AGAIN_TICKS) {
            return;
        }
        int i = Math.max(0, hills.touching(player.getX(), player.getZ()));
        e.touchedAt = now;
        e.touches++;
        e.trajectory.touched();
        float hurt = Math.min(TOUCH_HURT, player.getHealth() - 1);
        if (hurt > 0) {
            player.hurt(new net.minecraft.world.damagesource.DamageSource(level.registryAccess()
                    .registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(tremor.depth.TrialRules.WAVE),
                    new Vec3(hills.x(i), player.getY(), hills.z(i))), hurt);
        }
        player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects
                .MOVEMENT_SLOWDOWN, TOUCH_SLOW_TICKS, TOUCH_SLOW, false, false, true));
        level.playSound(null, player.getX(), player.getY(), player.getZ(), tremor.sound.TremorSounds.STRIKE.get(),
                net.minecraft.sounds.SoundSource.HOSTILE, 1.5f, 0.6f);
        Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "wasteland: sleeping hill %d touched the runner at %.1f"
                        + " %.1f, %.1f blocks off its middle (touch %d), the ground under them %.2f high", i,
                player.getX(), player.getZ(), Math.hypot(player.getX() - hills.x(i), player.getZ() - hills.z(i)),
                e.touches, hills.at(player.getX(), player.getZ())));
        tremor.command.ScriptStatus.bar(player, "wasteland: TOUCHED " + e.touches);
        send(e, player);
    }

    /**
     * The sleeping hills ({@link WaveHills}): one the player comes within the reach of its strike wakes, shudders, and
     * strikes where they are as it begins, the spot showing for the strike's time (the owner, 2026-11-26: "тебе нужно
     * уклоняться от холмов перед тобой"; 2026-11-27: the strike readable before it lands); its ground touches
     * ({@link #touched}). Heard as it wakes (a crack) and as it strikes (its rage), as a trap of the mod springing.
     */
    private static void hills(Event e, ServerPlayer player, ServerLevel level, FrontField field) {
        WaveHills.Frame frame = field.hills();
        if (frame == null || e.phase != Phase.WAVE || player.isSpectator()) {
            return;
        }
        long now = level.getGameTime();
        int i = frame.wakes(player.getX(), player.getZ());
        if (i >= 0) {
            // Where it strikes is chosen as it begins its strike; till then its home.
            e.hillWoke[i] = now;
            e.hillAims[2 * i] = e.hills.x(i);
            e.hillAims[2 * i + 1] = e.hills.z(i);
            level.playSound(null, frame.x(i), WastelandScene.TOP + 2, frame.z(i),
                    tremor.sound.TremorSounds.CRACK.get(), net.minecraft.sounds.SoundSource.HOSTILE, 3.0f, 0.7f);
            Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "wasteland: sleeping hill %d woke at %.1f %.1f, the"
                            + " runner %.1f blocks off its middle (its reach %.1f) going %.1f blocks a second", i,
                    frame.x(i), frame.z(i), Math.hypot(player.getX() - frame.x(i), player.getZ() - frame.z(i)),
                    e.hills.strikeReach(i), Math.hypot(e.velX, e.velZ)));
            tremor.command.ScriptStatus.bar(player, "wasteland: HILL " + i);
            send(e, player);
        }
        for (int k = 0; k < WaveHills.COUNT; k++) {
            if (e.hillWoke[k] < 0) {
                continue;
            }
            if (now - e.hillWoke[k] == SHUDDER_TICKS) {
                double[] aim = e.hills.aim(k, player.getX(), player.getZ());
                e.hillAims[2 * k] = aim[0];
                e.hillAims[2 * k + 1] = aim[1];
                level.playSound(null, frame.x(k), WastelandScene.TOP + 2, frame.z(k),
                        tremor.sound.TremorSounds.RAGE.get(), net.minecraft.sounds.SoundSource.HOSTILE, 4.0f, 0.8f);
                Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "wasteland: sleeping hill %d strikes at %.1f"
                        + " %.1f, the runner there", k, aim[0], aim[1]));
                tremor.command.ScriptStatus.bar(player, "wasteland: STRIKE " + k);
                send(e, player);
            } else if (now - e.hillWoke[k] == SHUDDER_TICKS + STRIKE_TICKS) {
                Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "wasteland: sleeping hill %d landed at %.1f %.1f,"
                                + " the runner %.1f blocks off, the ground under them %.2f high", k, frame.x(k), frame.z(k),
                        Math.hypot(player.getX() - frame.x(k), player.getZ() - frame.z(k)),
                        frame.at(player.getX(), player.getZ())));
            }
        }
    }

    /**
     * The creatures appear on some side of the player, wherever they are, the side they look at included: the wave
     * starts {@value #WAVE_BEHIND} blocks from them and runs toward them and on; the way out forms {@value #HOLE_AHEAD}
     * blocks from them on the other side.
     */
    private static void startWave(Event e, ServerPlayer player, ServerLevel level) {
        double angle = e.waveAngle;
        e.dirX = Math.cos(angle);
        e.dirZ = Math.sin(angle);
        e.originX = player.getX() - e.dirX * WAVE_BEHIND;
        e.originZ = player.getZ() - e.dirZ * WAVE_BEHIND;
        e.holeX = (int) Math.floor(player.getX() + e.dirX * HOLE_AHEAD);
        e.holeZ = (int) Math.floor(player.getZ() + e.dirZ * HOLE_AHEAD);
        // Its chunks are loaded off the tick first (written into at once, they stalled the server a second and more):
        // the way out begins forming once they are there (formHole), far ahead in the haze.
        net.minecraft.world.level.ChunkPos at = new net.minecraft.world.level.ChunkPos(e.holeX >> 4, e.holeZ >> 4);
        level.getChunkSource().addRegionTicket(HOLE_TICKET, at, HOLE_CHUNKS, at);
        e.holePending = true;
        lastHole.put(e.run.slot, new int[]{e.holeX, e.holeZ});
        // From where the player is, worked out as the client works it out from what it is told.
        e.hills = new WaveHills(e.seed, e.originX + e.dirX * WAVE_BEHIND, e.originZ + e.dirZ * WAVE_BEHIND,
                e.holeX + 0.5, e.holeZ + 0.5);
        e.waveStart = level.getGameTime();
        e.lastX = player.getX();
        e.lastZ = player.getZ();
        change(e, player, Phase.WAVE);
    }

    /** Keeps the chunks of a way out loaded while it forms (lapses by itself). */
    private static final net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> HOLE_TICKET =
            net.minecraft.server.level.TicketType.create("tremor_wasteland_hole", java.util.Comparator.comparingLong(
                    net.minecraft.world.level.ChunkPos::toLong), 20 * 60 * 5);
    private static final int HOLE_CHUNKS = WastelandScene.AREA / 16 + 1;

    /**
     * The way out's heavy work a tick at the most (nanoseconds): while the run is played, and under the arrival's black,
     * where nothing else goes on. Done at once, the plain put back and the forming laid out took a server tick of some
     * 110 ms, over an earlier session's pool there up to 570 ms; the slot's last way out, put back at the arrival,
     * as long.
     */
    private static final long BUILD_NANOS = 8_000_000, DARK_NANOS = 20_000_000;
    private static final tremor.hollow.TickBudget BUILD = new tremor.hollow.TickBudget(System::nanoTime);

    /** Whether every chunk a way out round (x, z) can touch is loaded. */
    private static boolean loaded(ServerLevel level, int x, int z) {
        int cx = x >> 4, cz = z >> 4;
        for (int i = cx - HOLE_CHUNKS; i <= cx + HOLE_CHUNKS; i++) {
            for (int j = cz - HOLE_CHUNKS; j <= cz + HOLE_CHUNKS; j++) {
                if (level.getChunkSource().getChunkNow(i, j) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The slot's last way out put back to the plain under the arrival's black, a few rows a tick, once its chunks are
     * loaded and no other run is building.
     */
    private static void putBack(Event e, ServerLevel level) {
        if (e.restoreRow == Integer.MIN_VALUE) {
            if (!loaded(level, e.oldHole[0], e.oldHole[1]) || !TrialRuns.build(e.run)) {
                return; // next tick
            }
            e.restoreRow = -WastelandScene.AREA;
            e.buildBegan = level.getGameTime();
        }
        BUILD.start(DARK_NANOS);
        e.restoreRow = WastelandScene.restoreRows(level, e.oldHole[0], e.oldHole[1], e.restoreRow, BUILD);
        if (e.restoreRow > WastelandScene.AREA) {
            Tremor.LOGGER.info("wasteland: the last way out at {} {} put back over {} ticks ({})", e.oldHole[0],
                    e.oldHole[1], level.getGameTime() - e.buildBegan + 1, e.run);
            e.oldHole = null;
            e.restoreRow = Integer.MIN_VALUE;
            TrialRuns.built(e.run);
        }
    }

    /**
     * The way out is built once its chunks are loaded, the slot's last one is put back and no other run is building,
     * a few rows a tick: whatever an earlier run left there (the level is saved) put back to the plain first, then the
     * forming laid out (WastelandScene.Forming#layOut); it forms from the tick after.
     */
    private static void formHole(Event e, ServerLevel level) {
        if (e.restoreRow == Integer.MIN_VALUE) {
            if (e.oldHole != null || !loaded(level, e.holeX, e.holeZ) || !TrialRuns.build(e.run)) {
                return; // next tick
            }
            e.restoreRow = -WastelandScene.AREA;
            e.buildBegan = level.getGameTime();
        }
        BUILD.start(BUILD_NANOS);
        if (e.forming == null) {
            long t0 = System.nanoTime();
            e.restoreRow = WastelandScene.restoreRows(level, e.holeX, e.holeZ, e.restoreRow, BUILD);
            e.restoreNanos += System.nanoTime() - t0;
            if (e.restoreRow <= WastelandScene.AREA) {
                return;
            }
            e.forming = new WastelandScene.Forming(e.holeX, e.holeZ, e.seed, true);
            if (!BUILD.hasTime()) {
                return;
            }
        }
        long t0 = System.nanoTime();
        boolean laid = e.forming.layOut(level, BUILD);
        e.layoutNanos += System.nanoTime() - t0;
        if (!laid) {
            return;
        }
        e.lid = e.forming.lid;
        e.holePending = false;
        e.restoreRow = Integer.MIN_VALUE;
        TrialRuns.built(e.run);
        Tremor.LOGGER.info("wasteland: the way out begun at {} {}, {} s after the wave, built over {} ticks (the plain put"
                        + " back in {} ms, the forming laid out in {} ms) ({})", e.holeX, e.holeZ,
                String.format(java.util.Locale.ROOT, "%.2f", (level.getGameTime() - e.waveStart) / 20.0),
                level.getGameTime() - e.buildBegan + 1, e.restoreNanos / 1_000_000, e.layoutNanos / 1_000_000, e.run);
    }

    private static void sinking(Event e, ServerPlayer player, ServerLevel level) {
        e.advance(player, level.getGameTime());
        player.resetFallDistance(); // drawn down out of the air (the border took a flyer): no fall's blow on landing
        if (e.ticks <= LID_TICKS) {
            // The bottom goes under the player wherever the player is: the oil's bed turns to the oil itself, and
            // the shallow oil becomes the deep oil under it.
            int r = (int) Math.ceil(LID_RADIUS);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    int x = player.getBlockX() + dx, z = player.getBlockZ() + dz;
                    if (Math.hypot(x + 0.5 - player.getX(), z + 0.5 - player.getZ()) > LID_RADIUS
                            || !e.lid.contains(BlockPos.asLong(x, WastelandScene.TOP, z))) {
                        continue;
                    }
                    pos.set(x, WastelandScene.TOP, z);
                    if (!level.getBlockState(pos).is(TremorBlocks.OIL.get())) {
                        level.setBlock(pos, TremorBlocks.OIL.get().defaultBlockState(), Block.UPDATE_ALL);
                    }
                }
            }
        }
        if (e.ticks == SINK_DARK_AT) {
            blackout(player, true, SINK_DARK_TICKS);
        } else if (e.ticks >= SINK_TICKS && e.toDepth && tremor.depth.Depth.enterFromDark(player, e.run)) {
            // On into the Depth while the screen is black, the run handed on, the way home where the player came from.
            events.remove(e.run.id);
            PacketDistributor.sendToPlayer(player, TremorWastelandPayload.INACTIVE);
        } else if (e.ticks >= SINK_TICKS) {
            // Also if the Depth could not take them: home, not left in the black here.
            bringBack(player);
            blackout(player, false, FADE_OUT_TICKS);
        }
    }

    private static void change(Event e, ServerPlayer player, Phase phase) {
        e.phase = phase;
        e.ticks = 0;
        tremor.command.ScriptStatus.bar(player, "wasteland: " + phase);
        send(e, player);
    }

    /** The phase and where the wave is now, to the client. */
    private static void send(Event e, ServerPlayer player) {
        int code = switch (e.phase) {
            case ENTERING -> TremorWastelandPayload.NONE;
            case CALM -> TremorWastelandPayload.CALM;
            case WAVE -> TremorWastelandPayload.WAVE;
            case SINKING -> TremorWastelandPayload.SINKING;
            case CAUGHT -> TremorWastelandPayload.CAUGHT;
            case OUT -> TremorWastelandPayload.WAVE; // the client's wave goes on under the black until home
        };
        PacketDistributor.sendToPlayer(player, new TremorWastelandPayload(code, e.waveStart, e.originX, e.originZ,
                e.dirX, e.dirZ, e.trajectory.travelled(), e.trajectory.speed(), player.level().getGameTime(), e.seed, e.holeX + 0.5, WastelandScene.TOP + 1, e.holeZ + 0.5, look, chaosTicks,
                ARRIVE_X + e.run.dx, ARRIVE_Z + e.run.dz, e.hills == null ? new long[0] : e.hillWoke.clone(),
                e.hills == null ? new double[0] : e.hillAims.clone(), e.touchedAt));
    }

    // ---- the end ----

    /** Ends the event and moves its player back where they came from, the screen left as it is. */
    private static void bringBack(ServerPlayer player) {
        Event e = remove(player.getUUID());
        PacketDistributor.sendToPlayer(player, TremorWastelandPayload.INACTIVE);
        if (e == null) {
            return;
        }
        ServerLevel back = player.server.getLevel(e.m.fromLevel);
        if (back == null) {
            back = player.server.overworld();
        }
        Vec3 to = tremor.lair.WorldLairs.home(player, back, e.m.fromPos);
        moving = true;
        try {
            player.teleportTo(back, to.x, to.y, to.z, Set.of(), e.m.fromYaw, e.m.fromPitch);
        } finally {
            moving = false;
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.hurtMarked = true;
        player.resetFallDistance();
        player.setAirSupply(player.getMaxAirSupply());
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent logout) {
        if (of(logout.getEntity().getUUID()) != null && logout.getEntity() instanceof ServerPlayer player) {
            bringBack(player);
        }
    }

    public static void onLivingDeath(LivingDeathEvent death) {
        if (remove(death.getEntity().getUUID()) != null) {
            if (death.getEntity() instanceof ServerPlayer player) {
                PacketDistributor.sendToPlayer(player, TremorWastelandPayload.INACTIVE);
                blackout(player, false, 0);
            }
        }
    }

    /**
     * A totem of undying answers a blow dealt to the wasteland's player ({@code tremor.depth.TrialRules}): they are put
     * back at the stage's start on the next tick. True if {@code player} is the wasteland's.
     */
    public static boolean saved(ServerPlayer player) {
        Event e = of(player.getUUID());
        if (e == null) {
            return false;
        }
        e.m.saved = true;
        return true;
    }

    /**
     * With the real death off, a blow that would have killed the wasteland's player is not dealt
     * ({@code tremor.depth.TrialRules}): they are taken, as when the wave catches them: the same black, the same way
     * home. True if {@code player} is the wasteland's.
     */
    public static boolean taken(ServerPlayer player) {
        Event e = of(player.getUUID());
        if (e == null) {
            return false;
        }
        if (e.phase != Phase.CAUGHT && e.phase != Phase.OUT) {
            blackout(player, true, CAUGHT_DARK_TICKS);
            change(e, player, Phase.CAUGHT);
        }
        return true;
    }

    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent change) {
        if (!moving && change.getFrom() == KEY && change.getEntity() instanceof ServerPlayer player
                && remove(player.getUUID()) != null) {
            PacketDistributor.sendToPlayer(player, TremorWastelandPayload.INACTIVE);
            blackout(player, false, 0);
        }
    }

    /**
     * Before the players are saved (a dedicated server's stop, or the guests of a world open to LAN as its host quits):
     * whoever is still in the wasteland goes home as at a logout. Saved there with no run, they came back to it at
     * their next login, with nothing going on and no way out.
     */
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent stopping) {
        for (Event e : List.copyOf(events.values())) {
            ServerPlayer player = stopping.getServer().getPlayerList().getPlayer(e.m.player);
            if (player != null) {
                bringBack(player);
            }
        }
    }

    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent stopped) {
        events.clear();
        lastHole.clear();
        lastCrawl.clear();
        WastelandScene.onServerStopped();
    }

    private static void blackout(ServerPlayer player, boolean dark, int fadeTicks) {
        PacketDistributor.sendToPlayer(player, new TremorBlackoutPayload(dark, fadeTicks));
    }
}
