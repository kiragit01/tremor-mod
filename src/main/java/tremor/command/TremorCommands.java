package tremor.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import tremor.awakening.AwakeningCommands;
import tremor.awakening.AwakeningManager;
import tremor.awakening.Craters;
import tremor.config.Difficulty;
import tremor.config.TremorConfig;
import tremor.core.behavior.DespawnClock;
import tremor.core.behavior.Stage;
import tremor.core.graph.SurfaceGraph;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;
import tremor.core.motion.Crawler;
import tremor.core.path.Path;
import tremor.core.path.PathSearch;
import tremor.core.path.PathSpline;
import tremor.debug.DebugParticles;
import tremor.debug.DebugProbe;
import tremor.debug.DebugView;
import tremor.entity.Param;
import tremor.entity.TremorEntity;
import tremor.entity.TremorManager;
import tremor.entity.Routes;
import tremor.entity.TremorRuntime;
import tremor.hollow.HollowCommands;
import tremor.spawn.NaturalSpawner;

import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * {@code /tremor ...} debug commands (SPEC 14.1), op level 2. A dimension may have several entities (one for each part
 * of the world where players are); the commands act on the one nearest to where they run:
 * <ul>
 *   <li>{@code spawn [pos]} (in place of an entity within {@code spawn.distanceBetween} of the place, else one more),
 *   {@code spawn natural} (a natural spawn for the player at once, SPEC 11), {@code despawn [all]},
 *   {@code goto [pos]} (without a position: the block looked at, else the feet; heard sounds do
 *   not replace it until it is reached), {@code stop} (forget the target, goto or sound), {@code info} (also the
 *   Awakening of the dimension, and the natural spawn pause after one, with or without an entity);</li>
 *   <li>{@code set} lists the parameters, {@code set <param> <value>} overrides one for the entity,
 *   {@code set reset} restores the config values;</li>
 *   <li>{@code anger <0..100>} sets the anger and the stage it implies, {@code stage <dormant|alert|hunting|awakening>}
 *   jumps to a stage (both with the sound and state update of a stage change, SPEC 8; at the top the entity starts
 *   seeking a player afresh, and the Awakening starts once it has reached one, unlike {@code awaken}, which starts it
 *   at once), {@code ai <on|off>} switches the stage behaviour's decisions (off: the entity only obeys {@code goto}
 *   and {@code stop});</li>
 *   <li>{@code debug <path|normals|graph|hearing> <on|off>} toggles particles (hearing: also the action bar) for the
 *   player.</li>
 *   <li>{@code route <add [pos]|listen [pos]|undo|clear|list|go|loop|stop|show [on|off]>}: a route for filming, see
 *   {@link tremor.entity.Routes}; {@code hold [on|off]} holds the look of the tremor (its anger) without one;
 *   {@code probe <pin|unpin|hide>} shows the panel of the debug probe also without it in hand, only with it, or not
 *   at all; {@code probe quiet [on|off]} puts the short answers above the hotbar ({@link #answer});
 *   {@code ai toggle}; {@code ambush [stop]}: the nearest tremor lies in wait where it is (see
 *   {@link tremor.core.behavior.Ambush}), or no longer.</li>
 *   <li>{@code hollow <enter|leave|status>} and {@code restore}: the hollow, see {@link HollowCommands}.</li>
 *   <li>{@code awaken [player]}, {@code awaken stop [targets]} and {@code awaken swallow [targets]}: the Awakenings,
 *   see {@link AwakeningCommands}.</li>
 *   <li>{@code hollow outcome <victory|edge|defeat>}: ends the level inside the hollow for the player, see
 *   {@link AwakeningCommands}.</li>
 *   <li>{@code crater [pos]}: digs a crater there without an event, see {@link AwakeningCommands}.</li>
 *   <li>{@code belly <list|clear|spit <index>>}: what the tremor keeps of what it devours, see
 *   {@link tremor.entity.Belly}.</li>
 * </ul>
 */
public final class TremorCommands {
    private static final SimpleCommandExceptionType NO_NODE = new SimpleCommandExceptionType(
            Component.literal("No surface the tremor could crawl on there (look at the ground or give a position near it)"));
    private static final SimpleCommandExceptionType NO_CEILING = new SimpleCommandExceptionType(
            Component.literal("No dark ceiling there (or another crawler too near)"));
    private static final SimpleCommandExceptionType OFF = new SimpleCommandExceptionType(
            Component.literal("Tremor is switched off (/tremor system on)"));
    private static final SimpleCommandExceptionType PEACEFUL = new SimpleCommandExceptionType(
            Component.literal("No tremors on peaceful difficulty (spawn.allowPeaceful)"));
    private static final SimpleCommandExceptionType NO_ENTITY = new SimpleCommandExceptionType(
            Component.literal("No tremor in this dimension (/tremor spawn)"));
    private static final SimpleCommandExceptionType OFF_SURFACE = new SimpleCommandExceptionType(
            Component.literal("The tremor is not on the surface any more (the ground under it changed); respawn it"));
    private static final DynamicCommandExceptionType UNKNOWN_PARAM = new DynamicCommandExceptionType(
            name -> Component.literal("Unknown parameter " + name + "; one of " + String.join(", ", Param.ids())));
    private static final DynamicCommandExceptionType BAD_VALUE = new DynamicCommandExceptionType(
            message -> Component.literal(String.valueOf(message)));

    private TremorCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    private static int hear(CommandContext<CommandSourceStack> ctx, int seconds) throws CommandSyntaxException {
        tremor.hearing.Echolocation.begin(ctx.getSource().getPlayerOrException(), 0, 20 * seconds,
                net.minecraft.world.item.ItemStack.EMPTY);
        return 1;
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("tremor")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("spawn")
                        .executes(ctx -> spawn(ctx, null, true))
                        .then(Commands.literal("natural").executes(TremorCommands::spawnNatural))
                        .then(Commands.literal("near").then(Commands.argument("player",
                                net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(TremorCommands::spawnNear)))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> spawn(ctx, BlockPosArgument.getBlockPos(ctx, "pos"), true))
                                .then(Commands.literal("add")
                                        .executes(ctx -> spawn(ctx, BlockPosArgument.getBlockPos(ctx, "pos"), false)))))
                .then(Commands.literal("system").executes(ctx -> system(ctx, null))
                        .then(Commands.literal("on").executes(ctx -> system(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> system(ctx, false))))
                .then(Commands.literal("despawn").executes(ctx -> despawn(ctx, false))
                        .then(Commands.literal("all").executes(ctx -> despawn(ctx, true))))
                .then(Commands.literal("hear") // the world heard as the creature hears it, for so many seconds
                        .executes(ctx -> hear(ctx, 20))
                        .then(Commands.argument("seconds", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 600))
                                .executes(ctx -> hear(ctx, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "seconds")))))
                .then(Commands.literal("marks")
                        .executes(ctx -> marks(ctx, ctx.getSource().getPlayerOrException(), -1))
                        .then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(ctx -> marks(ctx, net.minecraft.commands.arguments.EntityArgument
                                        .getPlayer(ctx, "player"), -1))
                                .then(Commands.literal("set").then(Commands.argument("count",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 1000))
                                        .executes(ctx -> marks(ctx, net.minecraft.commands.arguments.EntityArgument
                                                .getPlayer(ctx, "player"), com.mojang.brigadier.arguments
                                                .IntegerArgumentType.getInteger(ctx, "count")))))))
                .then(Commands.literal("growth")
                        .executes(ctx -> growth(ctx, ctx.getSource().getPlayerOrException(), false, null))
                        .then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(ctx -> growth(ctx, net.minecraft.commands.arguments.EntityArgument
                                        .getPlayer(ctx, "player"), false, null))
                                .then(Commands.literal("days").executes(ctx -> growth(ctx, net.minecraft.commands
                                        .arguments.EntityArgument.getPlayer(ctx, "player"), true, null)))
                                .then(Commands.literal("set").then(Commands.argument("level",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(0,
                                                tremor.core.behavior.Growth.MAX))
                                        .executes(ctx -> growth(ctx, net.minecraft.commands.arguments.EntityArgument
                                                .getPlayer(ctx, "player"), true, com.mojang.brigadier.arguments
                                                .IntegerArgumentType.getInteger(ctx, "level")))))))
                .then(Commands.literal("listener")
                        .then(Commands.literal("spawn")
                                .executes(ctx -> spawnListener(ctx, null))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> spawnListener(ctx, BlockPosArgument.getBlockPos(ctx, "pos")))))
                        .then(Commands.literal("clear").executes(TremorCommands::clearListeners)))
                .then(Commands.literal("crawler")
                        .then(Commands.literal("spawn")
                                .executes(ctx -> spawnCrawler(ctx, null))
                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                        .executes(ctx -> spawnCrawler(ctx, BlockPosArgument.getBlockPos(ctx, "pos")))))
                        .then(Commands.literal("clear").executes(TremorCommands::clearCrawlers)))
                .then(Commands.literal("cache").executes(TremorCommands::cache))
                .then(Commands.literal("goto")
                        .executes(ctx -> goTo(ctx, null))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> goTo(ctx, BlockPosArgument.getBlockPos(ctx, "pos")))))
                .then(Commands.literal("stop").executes(TremorCommands::stop))
                .then(Commands.literal("set")
                        .executes(TremorCommands::listParams)
                        .then(Commands.literal("reset").executes(TremorCommands::resetParams))
                        .then(Commands.argument("param", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(Param.ids(), builder))
                                .then(Commands.argument("value", DoubleArgumentType.doubleArg())
                                        .executes(ctx -> setParam(ctx, StringArgumentType.getString(ctx, "param"),
                                                DoubleArgumentType.getDouble(ctx, "value"))))))
                .then(Commands.literal("info").executes(TremorCommands::info))
                .then(Commands.literal("anger")
                        .then(Commands.argument("anger", DoubleArgumentType.doubleArg(0, TremorEntity.MAX_ANGER))
                                .executes(ctx -> anger(ctx, DoubleArgumentType.getDouble(ctx, "anger")))))
                .then(stage())
                .then(Commands.literal("ai")
                        .then(Commands.literal("on").executes(ctx -> ai(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> ai(ctx, false)))
                        .then(Commands.literal("toggle").executes(ctx -> ai(ctx,
                                !requireRuntime(ctx.getSource()).entity().aiEnabled()))))
                .then(debug())
                .then(route())
                .then(probe())
                .then(hold())
                .then(trait())
                .then(Commands.literal("procession").executes(ctx -> procession(ctx, Double.NaN, Double.NaN))
                        .then(Commands.argument("x", DoubleArgumentType.doubleArg())
                                .then(Commands.argument("z", DoubleArgumentType.doubleArg())
                                        .executes(ctx -> procession(ctx, DoubleArgumentType.getDouble(ctx, "x"),
                                                DoubleArgumentType.getDouble(ctx, "z"))))))
                .then(tremor.entity.NightEvents.command())
                .then(difficulty())
                .then(Commands.literal("voice")
                        .then(Commands.argument("db", DoubleArgumentType.doubleArg(-100, 0))
                                .executes(ctx -> voice(ctx, DoubleArgumentType.getDouble(ctx, "db"), false))
                                .then(Commands.literal("whisper").executes(ctx -> voice(ctx,
                                        DoubleArgumentType.getDouble(ctx, "db"), true)))))
                .then(Commands.literal("merge").executes(ctx -> merge(ctx, MERGE_RADIUS))
                        .then(Commands.argument("radius", DoubleArgumentType.doubleArg(1, 1000))
                                .executes(ctx -> merge(ctx, DoubleArgumentType.getDouble(ctx, "radius")))))
                .then(Commands.literal("split").executes(TremorCommands::split))
                .then(Commands.literal("frenzy").executes(ctx -> frenzy(ctx, 1))
                        .then(Commands.argument("shards", IntegerArgumentType.integer(1,
                                        tremor.core.behavior.RitualRules.CALL_SHARDS - 1))
                                .executes(ctx -> frenzy(ctx, IntegerArgumentType.getInteger(ctx, "shards")))))
                .then(Commands.literal("ritual").executes(ctx -> ritual(ctx, null))
                        .then(Commands.literal("shards").then(Commands.argument("count",
                                        IntegerArgumentType.integer(tremor.core.behavior.RitualRules.CALL_SHARDS, 640))
                                .executes(ctx -> ritual(ctx, null, IntegerArgumentType.getInteger(ctx, "count")))))
                        .then(Commands.literal("at").then(Commands.argument("pos",
                                net.minecraft.commands.arguments.coordinates.Vec3Argument.vec3()).executes(ctx -> ritual(
                                ctx, net.minecraft.commands.arguments.coordinates.Vec3Argument.getVec3(ctx, "pos")))))
                        .then(Commands.literal("stop").executes(ctx -> {
                            int stopped = tremor.entity.Ritual.stop(ctx.getSource().getLevel(),
                                    "stopped by a command");
                            answer(ctx.getSource(), () -> Component.literal(stopped == 0 ? "No ritual here"
                                    : stopped == 1 ? "The ritual is over" : stopped + " rituals are over"));
                            return stopped;
                        }))
                        .then(Commands.literal("mass").then(Commands.argument("mass",
                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 64)).executes(ctx ->
                                ritualMass(ctx, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx,
                                        "mass"))))))
                .then(tremor.entity.Police.command())
                .then(tremor.entity.Packs.command())
                .then(tremor.debug.Runners.command())
                .then(tremor.entity.Sleuths.command())
                .then(tremor.awakening.Carry.command())
                .then(Commands.literal("mass")
                        .then(Commands.argument("mass", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1,
                                        tremor.core.behavior.Mass.MAX_JOINED))
                                .executes(ctx -> mass(ctx, com.mojang.brigadier.arguments.IntegerArgumentType
                                        .getInteger(ctx, "mass")))))
                .then(Commands.literal("echo").executes(TremorCommands::echo))
                .then(Commands.literal("ambush").executes(TremorCommands::ambush)
                        .then(Commands.literal("stop").executes(TremorCommands::ambushStop)))
                .then(HollowCommands.hollow())
                .then(HollowCommands.restore())
                .then(ScriptStatus.command())
                .then(tremor.lair.Lairs.command())
                .then(tremor.lair.WorldLairs.command())
                .then(tremor.wasteland.Wasteland.command())
                .then(tremor.depth.Depth.command())
                .then(tremor.sound.TrialCues.command())
                // Merged into the hollow branch above: hollow outcome <victory|edge|defeat>.
                .then(AwakeningCommands.hollowOutcome())
                .then(AwakeningCommands.awaken())
                .then(AwakeningCommands.crater())
                .then(tremor.entity.Belly.command())
                .then(tremor.entity.Traps.command()));
    }

    /** {@code /tremor stage <dormant|alert|hunting|awakening>} */
    private static LiteralArgumentBuilder<CommandSourceStack> stage() {
        LiteralArgumentBuilder<CommandSourceStack> command = Commands.literal("stage");
        for (Stage stage : Stage.values()) {
            command.then(Commands.literal(stage.name().toLowerCase(Locale.ROOT)).executes(ctx -> stage(ctx, stage)));
        }
        return command;
    }

    /** {@code /tremor debug <path|normals|graph|hearing> <on|off>} */
    private static LiteralArgumentBuilder<CommandSourceStack> debug() {
        LiteralArgumentBuilder<CommandSourceStack> debug = Commands.literal("debug");
        for (DebugView view : DebugView.values()) {
            debug.then(Commands.literal(view.id())
                    .then(Commands.literal("on").executes(ctx -> debug(ctx, view, true)))
                    .then(Commands.literal("off").executes(ctx -> debug(ctx, view, false))));
        }
        return debug;
    }

    /** {@code /tremor route ...}: points for the nearest entity to crawl, for filming ({@link Routes}). */
    private static LiteralArgumentBuilder<CommandSourceStack> route() {
        return Commands.literal("route")
                .then(Commands.literal("add").executes(ctx -> routeAdd(ctx, null, false))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> routeAdd(ctx, BlockPosArgument.getBlockPos(ctx, "pos"), false))))
                .then(Commands.literal("listen").executes(ctx -> routeAdd(ctx, null, true))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(ctx -> routeAdd(ctx, BlockPosArgument.getBlockPos(ctx, "pos"), true))))
                .then(Commands.literal("undo").executes(TremorCommands::routeUndo))
                .then(Commands.literal("clear").executes(TremorCommands::routeClear))
                .then(Commands.literal("list").executes(TremorCommands::routeList))
                .then(Commands.literal("go").executes(ctx -> routeGo(ctx, false)))
                .then(Commands.literal("loop").executes(ctx -> routeGo(ctx, true)))
                .then(Commands.literal("stop").executes(TremorCommands::routeStop))
                .then(Commands.literal("show").executes(ctx -> routeShow(ctx, null))
                        .then(Commands.literal("on").executes(ctx -> routeShow(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> routeShow(ctx, false))));
    }

    /** {@code route show [on|off]}: the route and the lure points as particles, for whoever runs it. */
    private static int routeShow(CommandContext<CommandSourceStack> ctx, Boolean on) {
        boolean shown = Routes.show(routeOwner(ctx.getSource()), on);
        answer(ctx.getSource(), () -> Component.literal(shown ? "Route and lure points shown"
                : "Route and lure points hidden"));
        return shown ? 1 : 0;
    }

    /**
     * {@code /tremor probe <pin|unpin|hide>}: the panel of the debug probe also without it in hand, only with it, or
     * not at all; {@code /tremor probe quiet [on|off]}: the short answers of the commands above the hotbar, not in
     * the chat.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> probe() {
        return Commands.literal("probe")
                .then(Commands.literal("pin").executes(ctx -> probePanel(ctx, DebugProbe.Panel.PINNED)))
                .then(Commands.literal("unpin").executes(ctx -> probePanel(ctx, DebugProbe.Panel.HELD)))
                .then(Commands.literal("hide").executes(ctx -> probePanel(ctx, DebugProbe.Panel.HIDDEN)))
                .then(Commands.literal("quiet").executes(ctx -> probeQuiet(ctx, null))
                        .then(Commands.literal("on").executes(ctx -> probeQuiet(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> probeQuiet(ctx, false))))
                .then(Commands.literal("report").executes(TremorCommands::probeReport))
                .then(Commands.literal("select").then(Commands.literal("nearest").executes(ctx -> select(ctx, -1)))
                        .then(Commands.argument("instance", com.mojang.brigadier.arguments.IntegerArgumentType
                                .integer(0)).executes(ctx -> select(ctx, com.mojang.brigadier.arguments
                                .IntegerArgumentType.getInteger(ctx, "instance")))));
    }

    /** {@code /tremor probe select <instance>|nearest}: which tremor the player's commands go to. */
    private static int select(CommandContext<CommandSourceStack> ctx, int instance) throws CommandSyntaxException {
        net.minecraft.server.level.ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (instance >= 0 && (TremorManager.byInstance(ctx.getSource().getLevel(), instance) == null
                || TremorManager.byInstance(ctx.getSource().getLevel(), instance).entity() == null)) {
            ctx.getSource().sendFailure(Component.literal("No tremor #" + instance + " in "
                    + ctx.getSource().getLevel().dimension().location()));
            return 0;
        }
        DebugProbe.select(player, instance);
        answer(ctx.getSource(), () -> Component.literal(instance < 0 ? "Commands go to the nearest tremor"
                : "Commands go to tremor #" + instance));
        return 1;
    }

    /** The server's part of a report for a bug report, sent to the client, which adds its own and copies it. */
    private static int probeReport(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        net.minecraft.server.level.ServerPlayer player = ctx.getSource().getPlayerOrException();
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new tremor.network.TremorReportPayload(tremor.debug.DebugReport.text(player)));
        return 1;
    }

    private static int probePanel(CommandContext<CommandSourceStack> ctx, DebugProbe.Panel panel)
            throws CommandSyntaxException {
        DebugProbe.panel(ctx.getSource().getPlayerOrException(), panel);
        answer(ctx.getSource(), () -> Component.literal(switch (panel) {
            case HELD -> "Tremor panel shown with the probe in hand";
            case PINNED -> "Tremor panel pinned: shown without the probe in hand too";
            case HIDDEN -> "Tremor panel hidden (/tremor probe unpin shows it again)";
        }));
        return panel.ordinal();
    }

    private static int probeQuiet(CommandContext<CommandSourceStack> ctx, Boolean on) throws CommandSyntaxException {
        boolean quiet = DebugProbe.quiet(ctx.getSource().getPlayerOrException(), on);
        answer(ctx.getSource(), () -> Component.literal(quiet
                ? "Short tremor answers above the hotbar, not in the chat (/tremor probe quiet off)"
                : "Tremor answers in the chat"));
        return quiet ? 1 : 0;
    }

    /** {@code /tremor merge}: the radius around whoever runs it when none is given (blocks). */
    private static final double MERGE_RADIUS = 48;

    /**
     * {@code /tremor ritual [at <pos>]}: the shards' ritual starts for the player who runs it, as if the shards were
     * given; with {@code at}, for a film, it closes on that place instead of the player (who is still the one taken).
     */
    private static int ritual(CommandContext<CommandSourceStack> ctx, net.minecraft.world.phys.Vec3 focus)
            throws CommandSyntaxException {
        return ritual(ctx, focus, tremor.core.behavior.RitualRules.CALL_SHARDS);
    }

    /** {@code /tremor ritual [shards <count>]}: the ritual as if {@code shards} were given (a rift from 16 on). */
    private static int ritual(CommandContext<CommandSourceStack> ctx, net.minecraft.world.phys.Vec3 focus, int shards)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!tremor.entity.Ritual.start(player, focus, shards)) {
            ctx.getSource().sendFailure(Component.literal(tremor.depth.TrialRules.busy(player)
                    ? "The trial cannot take you now" : "Your ritual runs already"));
            return 0;
        }
        answer(ctx.getSource(), () -> Component.literal("The ground falls still"));
        return 1;
    }

    /** {@code /tremor frenzy [shards]}: the frenzy as if {@code shards} (1 to 7) were thrown and taken. */
    private static int frenzy(CommandContext<CommandSourceStack> ctx, int shards) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!tremor.entity.Frenzy.begin(player.serverLevel(), player, shards)) {
            ctx.getSource().sendFailure(Component.literal("No frenzy: yours runs already, or no tremor can come"));
            return 0;
        }
        answer(ctx.getSource(), () -> Component.literal("A frenzy over " + shards + " shard(s)"));
        return 1;
    }

    /**
     * {@code /tremor ritual mass <n>}: the nearest tremor grows (or shrinks) to the mass of {@code n} tremors as one that
     * joins does, without the joining; for looking at a huge one and filming it.
     */
    private static int ritualMass(CommandContext<CommandSourceStack> ctx, int mass) {
        CommandSourceStack source = ctx.getSource();
        net.minecraft.world.phys.Vec3 p = source.getPosition();
        tremor.entity.TremorRuntime runtime = tremor.entity.TremorManager.nearest(source.getLevel(), p.x, p.y, p.z);
        if (runtime == null || runtime.entity() == null) {
            source.sendFailure(Component.literal("No tremor in this dimension (/tremor spawn)"));
            return 0;
        }
        tremor.entity.TremorEntity entity = runtime.entity();
        entity.setMass(mass);
        entity.easeMass(entity.shownMass(), mass, source.getLevel().getGameTime());
        answer(source, () -> Component.literal("Tremor #" + entity.instance() + " grows to mass " + mass));
        return 1;
    }

    /**
     * {@code /tremor merge [radius]}: every tremor within the radius of whoever runs it joins the others, pair by
     * pair, into one ({@link tremor.entity.Joining}); for trying and filming. Who ran it is told when it is done.
     */
    private static int merge(CommandContext<CommandSourceStack> ctx, double radius) {
        CommandSourceStack source = ctx.getSource();
        net.minecraft.world.phys.Vec3 p = source.getPosition();
        UUID requester = source.getEntity() instanceof ServerPlayer player ? player.getUUID() : null;
        int count = tremor.entity.Joining.merge(source.getLevel(), new Vec3(p.x, p.y, p.z), radius, requester);
        if (count < 2) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT, "%s free tremor within %.0f blocks: "
                    + "nothing to join", count == 0 ? "No" : "Only one", radius)));
            return 0;
        }
        answer(source, () -> Component.literal(count + " tremors go to each other to join, pair by pair, into one"));
        return count;
    }

    /**
     * {@code /tremor split}: the nearest tremor of mass above 1 that is not joining divides now, as it does by itself
     * after a calm while ({@link tremor.entity.Joining#divide}).
     */
    private static int split(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        TremorRuntime heavy = null;
        double best = Double.POSITIVE_INFINITY;
        for (TremorRuntime runtime : TremorManager.runtimes(source.getLevel())) {
            TremorEntity entity = runtime.entity();
            if (entity != null && entity.mass() > 1 && tremor.entity.Joining.free(runtime)) {
                Vec3 at = entity.crawler().position();
                double d = source.getPosition().distanceToSqr(at.x(), at.y(), at.z());
                if (d < best) {
                    best = d;
                    heavy = runtime;
                }
            }
        }
        if (heavy == null) {
            source.sendFailure(Component.literal("No tremor heavier than 1 that is free to divide"));
            return 0;
        }
        TremorEntity entity = heavy.entity();
        int mass = entity.mass();
        TremorEntity half = tremor.entity.Joining.divide(heavy);
        if (half == null) {
            source.sendFailure(Component.literal("Tremor #" + entity.instance() + " has no room to divide here"));
            return 0;
        }
        answer(source, () -> Component.literal(String.format(Locale.ROOT, "Tremor #%d of mass %d divides: it keeps "
                + "%d, tremor #%d of mass %d grows out of it", entity.instance(), mass, entity.mass(), half.instance(),
                half.mass())));
        return half.instance();
    }

    /**
     * {@code /tremor mass <n>}: the tremor the command goes to weighs {@code n} from now on, its hill growing or
     * shrinking to that size over two seconds as in a join ({@link tremor.entity.Joining}); for making a huge one
     * quickly in tests.
     */
    private static int mass(CommandContext<CommandSourceStack> ctx, int mass) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        TremorEntity entity = runtime.entity();
        int before = entity.mass();
        entity.setMass(mass);
        entity.easeMass(entity.shownMass(), mass, ctx.getSource().getLevel().getGameTime());
        answer(ctx.getSource(), () -> Component.literal(String.format(Locale.ROOT, "Tremor #%d: mass %d, was %d%s",
                entity.instance(), mass, before, tremor.core.behavior.Mass.huge(mass) ? " (huge)" : "")));
        return mass;
    }

    /**
     * {@code /tremor echo}: the nearest tremor stops, draws in and sends its echo out, ring after ring while they find
     * nobody ({@code echo.rings}), as when it froze to listen; for tests.
     */
    private static int echo(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        int instance = runtime.entity().instance();
        if (!runtime.listenHere()) {
            ctx.getSource().sendFailure(Component.literal("Tremor #" + instance
                    + " cannot send its echo now: a ring still runs, or it dives"));
            return 0;
        }
        int rings = TremorConfig.COMMON.echo.rings.get();
        answer(ctx.getSource(), () -> Component.literal(String.format(Locale.ROOT, "Tremor #%d draws in and sends its "
                + "echo out: up to %d ring%s while they find nobody", instance, rings, rings == 1 ? "" : "s")));
        return 1;
    }

    /** {@code /tremor ambush}: the nearest tremor lies in wait where it is ({@link TremorRuntime#lurk}). */
    private static int ambush(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        int instance = runtime.entity().instance();
        String refusal = runtime.lurk();
        if (refusal != null) {
            ctx.getSource().sendFailure(Component.literal("Tremor #" + instance + " cannot lie in wait: " + refusal));
            return 0;
        }
        double radius = TremorConfig.COMMON.ambush.triggerRadius.get();
        answer(ctx.getSource(), () -> Component.literal(String.format(Locale.ROOT, "Tremor #%d lies in wait where it "
                + "is; a player in survival mode within %.1f blocks of it springs it", instance, radius)));
        return 1;
    }

    private static int ambushStop(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        int instance = runtime.entity().instance();
        if (!runtime.stopLurking()) {
            ctx.getSource().sendFailure(Component.literal("Tremor #" + instance + " does not lie in wait"));
            return 0;
        }
        answer(ctx.getSource(), () -> Component.literal("Tremor #" + instance + " no longer lies in wait"));
        return 1;
    }

    /**
     * {@code difficulty [calm|normal|hard|nightmare]}: tells how hard the mod is set ({@link Difficulty}), or sets it,
     * saved to the common config.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> difficulty() {
        LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal("difficulty").executes(ctx -> {
            Difficulty level = Difficulty.current();
            ctx.getSource().sendSuccess(() -> Component.literal("Difficulty " + level.summary()), false);
            return level.ordinal();
        });
        for (Difficulty level : Difficulty.values()) {
            node.then(Commands.literal(level.id()).executes(ctx -> setDifficulty(ctx.getSource(), level)));
        }
        return node;
    }

    /**
     * {@code voice <dB> [whisper]}: the caller speaks at that level (dBFS), as through the voice chat
     * ({@link tremor.hearing.Voices}): to try the tremor's ear without a microphone.
     */
    private static int voice(CommandContext<CommandSourceStack> ctx, double db, boolean whisper)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        tremor.hearing.Voices.heard(player.getUUID(), db, whisper);
        answer(ctx.getSource(), () -> Component.literal(String.format(Locale.ROOT, "%s speaks at %.0f dB%s",
                player.getName().getString(), db, whisper ? ", whispering" : "")));
        return 1;
    }

    private static int setDifficulty(CommandSourceStack source, Difficulty level) {
        TremorConfig.COMMON.difficulty.set(level);
        TremorConfig.COMMON_SPEC.save();
        tremor.Tremor.LOGGER.info("{} set the difficulty to {}", source.getTextName(), level.id());
        answer(source, () -> Component.literal("Difficulty " + level.summary()));
        return level.ordinal();
    }

    /** {@code /tremor hold [on|off]}: the look of the nearest tremor (its anger) stays as it is, or not. */
    /**
     * {@code /tremor procession [<x> <z>]}: a procession near the player now, rising at {@code x z} if given (tests and
     * films), else where it would at dusk.
     */
    private static int procession(CommandContext<CommandSourceStack> ctx, double x, double z)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String what = tremor.entity.Processions.start(player.serverLevel(), player, x, z);
        if (what == null) {
            ctx.getSource().sendFailure(Component.literal("No procession fits here: it wants the open sky over you, a "
                    + "living lair 40 to 160 blocks off and open ground 64 to 96 blocks off"));
            return 0;
        }
        answer(ctx.getSource(), () -> Component.literal("Now " + what));
        return 1;
    }

    /** {@code /tremor trait <none|mimic|patient>}: for tests, the tremor has that trait until it is unloaded. */
    private static LiteralArgumentBuilder<CommandSourceStack> trait() {
        LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal("trait");
        for (tremor.core.behavior.Trait trait : tremor.core.behavior.Trait.values()) {
            node.then(Commands.literal(trait.name().toLowerCase(Locale.ROOT)).executes(ctx -> {
                TremorRuntime runtime = requireRuntime(ctx.getSource());
                runtime.entity().setTrait(trait);
                answer(ctx.getSource(), () -> Component.literal("Tremor #" + runtime.entity().instance() + ": trait "
                        + trait.name().toLowerCase(Locale.ROOT) + " (until it is unloaded)"));
                return 1;
            }));
        }
        return node;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> hold() {
        return Commands.literal("hold")
                .executes(ctx -> hold(ctx, null))
                .then(Commands.literal("on").executes(ctx -> hold(ctx, true)))
                .then(Commands.literal("off").executes(ctx -> hold(ctx, false)));
    }

    private static int hold(CommandContext<CommandSourceStack> ctx, Boolean on) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        boolean held = on != null ? on : !runtime.angerHeld();
        runtime.holdAnger(held);
        int instance = runtime.entity().instance();
        answer(ctx.getSource(), () -> Component.literal("Tremor #" + instance + (held
                ? ": look held (its anger stays as it is)" : ": look free (its anger changes again)")));
        return held ? 1 : 0;
    }

    private static UUID routeOwner(CommandSourceStack source) {
        return Routes.owner(source.getEntity() instanceof ServerPlayer player ? player : null);
    }

    /** {@code route add|listen [pos]}: the block looked at (or {@code pos}) is the next point. */
    private static int routeAdd(CommandContext<CommandSourceStack> ctx, BlockPos requested, boolean listen) {
        CommandSourceStack source = ctx.getSource();
        BlockPos pos = requested != null ? requested : lookTarget(source);
        int count = Routes.add(routeOwner(source), pos, listen);
        answer(source, () -> Component.literal(String.format(Locale.ROOT, "Route point %d: %s%s", count,
                pos.toShortString(), listen ? ", it stops and listens there" : "")));
        return count;
    }

    private static int routeUndo(CommandContext<CommandSourceStack> ctx) {
        int left = Routes.undo(routeOwner(ctx.getSource()));
        answer(ctx.getSource(), () -> Component.literal("Last route point taken away, " + left + " left"));
        return left;
    }

    private static int routeClear(CommandContext<CommandSourceStack> ctx) {
        Routes.clear(routeOwner(ctx.getSource()));
        answer(ctx.getSource(), () -> Component.literal("Route cleared"));
        return 1;
    }

    private static int routeList(CommandContext<CommandSourceStack> ctx) {
        java.util.List<Routes.Point> points = Routes.laid(routeOwner(ctx.getSource()));
        if (points.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("No route: look at the ground and /tremor route add"));
            return 0;
        }
        StringBuilder text = new StringBuilder("Route of " + points.size() + " points:");
        for (int i = 0; i < points.size(); i++) {
            text.append('\n').append(i + 1).append(". ").append(points.get(i).pos().toShortString())
                    .append(points.get(i).listen() ? " (listens)" : "");
        }
        ctx.getSource().sendSuccess(() -> Component.literal(text.toString()), false);
        return points.size();
    }

    /** {@code route go|loop}: the nearest entity crawls the route, once or round and round. */
    private static int routeGo(CommandContext<CommandSourceStack> ctx, boolean loop) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        TremorRuntime runtime = requireRuntime(source);
        if (!Routes.go(runtime, routeOwner(source), loop)) {
            source.sendFailure(Component.literal("No route: look at the ground and /tremor route add"));
            return 0;
        }
        int count = Routes.laid(routeOwner(source)).size();
        answer(source, () -> Component.literal(String.format(Locale.ROOT, "Tremor #%d crawls the route of %d "
                        + "points %s; its own decisions are off and its look held (/tremor route stop)",
                runtime.entity().instance(), count, loop ? "round and round" : "once")));
        return count;
    }

    private static int routeStop(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        int instance = runtime.entity().instance();
        if (!Routes.stop(runtime)) {
            ctx.getSource().sendFailure(Component.literal("Tremor #" + instance + " crawls no route"));
            return 0;
        }
        answer(ctx.getSource(), () -> Component.literal("Tremor #" + instance + " stops its route and is itself "
                + "again"));
        return 1;
    }

    /**
     * {@code /tremor system [on|off]}: the mod as a whole on or off, the game rule {@code doTremor}
     * ({@link tremor.TremorSwitch}); without an argument, which it is.
     */
    private static int system(CommandContext<CommandSourceStack> ctx, Boolean on) {
        CommandSourceStack source = ctx.getSource();
        if (on != null) {
            tremor.TremorSwitch.set(source.getServer(), on);
        }
        boolean off = tremor.TremorSwitch.off(source.getServer());
        answer(source, () -> Component.literal(off
                ? "Tremor is off: nothing of it runs (game rule doTremor false; /tremor system on)"
                : "Tremor is on (game rule doTremor true; /tremor system off turns all of it off)"));
        return off ? 0 : 1;
    }

    /** Fails unless the mod runs in the source's level: not switched off, not on peaceful. */
    private static void running(CommandSourceStack source) throws CommandSyntaxException {
        if (tremor.TremorSwitch.off(source.getLevel())) {
            throw OFF.create();
        }
        if (tremor.TremorSwitch.peaceful(source.getLevel())) {
            throw PEACEFUL.create();
        }
    }

    /**
     * {@code /tremor spawn [pos [add]]}: a tremor at the block (looked at, by default), in place of the nearest one
     * within {@code spawn.distanceBetween}; with {@code add}, one more whatever is near (the debug probe's Alt+click).
     */
    private static int spawn(CommandContext<CommandSourceStack> ctx, BlockPos requested, boolean replace)
            throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        running(source);
        TremorEntity entity = TremorManager.spawn(source.getLevel(), requested != null ? requested : lookTarget(source),
                false, replace);
        if (entity == null) {
            throw NO_NODE.create();
        }
        Crawler crawler = entity.crawler();
        // Only whoever ran it is told (no broadcast to other operators); the server log keeps it.
        tremor.Tremor.LOGGER.info("{} spawned tremor #{} in {} at {}", source.getTextName(), entity.instance(),
                source.getLevel().dimension().location(), voxel(VoxelPos.containing(crawler.position())));
        int count = TremorManager.runtimes(source.getLevel()).size();
        answer(source, () -> Component.literal(String.format(Locale.ROOT, "Tremor #%d spawned at %s, normal %s; "
                        + "%d in the dimension", entity.instance(), voxel(VoxelPos.containing(crawler.position())),
                vec(crawler.normal()), count)));
        return entity.instance();
    }

    /**
     * {@code /tremor crawler spawn [pos]}: a stalactite crawler on the ceiling at the block (looked at, by default),
     * or on the first ceiling over it.
     */
    private static int spawnCrawler(CommandContext<CommandSourceStack> ctx, BlockPos requested)
            throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        running(source);
        BlockPos pos = requested != null ? requested : lookTarget(source);
        Integer instance = tremor.entity.StalactiteCrawlers.spawn(source.getLevel(), pos,
                "spawned by " + source.getTextName());
        if (instance == null) {
            throw NO_CEILING.create();
        }
        answer(source, () -> Component.literal("Stalactite crawler spawned on the ceiling over " + voxel(
                VoxelPos.pack(pos.getX(), pos.getY(), pos.getZ()))));
        return 1;
    }

    /**
     * {@code /tremor listener spawn [pos]}: a listener of the nearest tremor on a floor near the block (looked at, by
     * default).
     */
    private static int spawnListener(CommandContext<CommandSourceStack> ctx, BlockPos requested)
            throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        running(source);
        BlockPos pos = requested != null ? requested : lookTarget(source);
        Integer instance = tremor.entity.Listeners.spawn(source.getLevel(), pos, "spawned by " + source.getTextName());
        if (instance == null) {
            throw NO_ENTITY.create();
        }
        answer(source, () -> Component.literal("Listener spawned near " + pos.getX() + " " + pos.getY() + " "
                + pos.getZ()));
        return 1;
    }

    /** {@code /tremor marks [player] [set n]}: how many marks a player has ({@link tremor.hollow.Marks}), or sets them. */
    private static int marks(CommandContext<CommandSourceStack> ctx, ServerPlayer player, int set) {
        if (set >= 0) {
            tremor.hollow.Marks.set(player, set);
        }
        int count = tremor.hollow.Marks.of(player);
        answer(ctx.getSource(), () -> Component.literal(player.getGameProfile().getName() + " has " + count
                + (count == 1 ? " mark" : " marks")));
        return count;
    }

    /**
     * {@code /tremor growth [player] [set <level>|days]}: the growth level of a player ({@link tremor.core.behavior
     * .Growth}): by the days they played, or set for a test until the server stops ({@code days} goes back to the
     * days).
     */
    private static int growth(CommandContext<CommandSourceStack> ctx, ServerPlayer player, boolean change,
                              Integer level) {
        if (change) {
            tremor.entity.GrowthLevels.set(player, level);
        }
        long played = tremor.entity.GrowthLevels.played(player);
        Integer set = tremor.entity.GrowthLevels.set(player);
        int now = tremor.entity.GrowthLevels.of(player);
        String why = !tremor.entity.GrowthLevels.on() ? "growth is off (growth.enabled)"
                : set != null ? "set by a command" + (set != now ? " to " + set + ", held at " + now
                + " on the calm difficulty" : "")
                : String.format(Locale.ROOT, "by %.1f played days", played / (double) tremor.core.behavior.Growth.DAY_TICKS);
        answer(ctx.getSource(), () -> Component.literal(String.format(Locale.ROOT, "%s: growth level %d (%s)",
                player.getGameProfile().getName(), now, why)));
        return now;
    }

    /** {@code /tremor listener clear}: removes every listener of the dimension. */
    private static int clearListeners(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        int count = tremor.entity.Listeners.clear(source.getLevel());
        answer(source, () -> Component.literal(count + " listeners removed"));
        return count;
    }

    /** {@code /tremor crawler clear}: removes every stalactite crawler of the dimension. */
    private static int clearCrawlers(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        int count = tremor.entity.StalactiteCrawlers.clear(source.getLevel());
        answer(source, () -> Component.literal(count + " stalactite crawlers removed"));
        return count;
    }

    /** {@code /tremor spawn natural}: {@link NaturalSpawner#spawnNow} for the executing player. */
    private static int spawnNatural(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        running(source);
        NaturalSpawner.Outcome outcome = NaturalSpawner.spawnNow(source.getPlayerOrException());
        if (outcome.entity() == null) {
            source.sendFailure(Component.literal(outcome.message()));
            return 0;
        }
        answer(source, () -> Component.literal(outcome.message()));
        return outcome.entity().instance();
    }

    /**
     * {@code /tremor spawn near <player>}: a natural spawn point around that player as {@code /tremor spawn natural}
     * finds one for them, and the entity ALERT and coming for them (a player raising the tension for friends away
     * from them; one that never heard them would be dull, the user).
     */
    private static int spawnNear(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        running(source);
        ServerPlayer target = net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx, "player");
        NaturalSpawner.Outcome outcome = NaturalSpawner.spawnNow(target);
        TremorRuntime runtime = outcome.entity() == null ? null
                : TremorManager.byInstance(target.serverLevel(), outcome.entity().instance());
        if (runtime == null) {
            source.sendFailure(Component.literal(outcome.message()));
            return 0;
        }
        runtime.comeFor(target);
        answer(source, () -> Component.literal(outcome.message() + "; alert, coming for "
                + target.getGameProfile().getName()));
        return outcome.entity().instance();
    }

    /** {@code /tremor despawn [all]}: the nearest entity, or every one of the dimension. */
    private static int despawn(CommandContext<CommandSourceStack> ctx, boolean all) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        if (all) {
            int removed = TremorManager.despawnAll(source.getLevel());
            if (removed == 0) {
                throw NO_ENTITY.create();
            }
            answer(source, () -> Component.literal(removed + (removed == 1 ? " tremor" : " tremors") + " removed"));
            return removed;
        }
        TremorRuntime runtime = requireRuntime(source);
        int instance = runtime.entity().instance();
        TremorManager.despawn(runtime);
        answer(source, () -> Component.literal("Tremor #" + instance + " removed"));
        return 1;
    }

    private static int goTo(CommandContext<CommandSourceStack> ctx, BlockPos requested) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        TremorRuntime runtime = requireRuntime(source);
        long goal = runtime.snap(requested != null ? requested : lookTarget(source));
        if (goal == SurfaceGraph.NO_NODE) {
            throw NO_NODE.create();
        }
        UUID requester = source.getEntity() instanceof ServerPlayer player ? player.getUUID() : null;
        if (!runtime.moveTo(goal, requester)) {
            throw OFF_SURFACE.create();
        }
        TremorEntity entity = runtime.entity();
        double distance = entity.crawler().position().distance(VoxelPos.center(goal));
        answer(source, () -> Component.literal(String.format(Locale.ROOT,
                "Tremor #%d heading for %s (%.1f blocks away), searching a path...",
                entity.instance(), voxel(goal), distance)));
        return 1;
    }

    private static int stop(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        runtime.stop();
        answer(ctx.getSource(), () -> Component.literal("Tremor #" + runtime.entity().instance()
                + " stopped, no target"));
        return 1;
    }

    private static int listParams(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        TremorEntity entity = requireRuntime(ctx.getSource()).entity();
        StringBuilder text = new StringBuilder("Tremor #" + entity.instance() + " parameters (* = set for this entity):");
        for (Param param : Param.values()) {
            text.append(String.format(Locale.ROOT, "\n  %s = %s%s  [%s..%s]", param.id(),
                    number(entity.params().get(param)), entity.params().isOverridden(param) ? " *" : "",
                    number(param.min()), number(param.max())));
        }
        ctx.getSource().sendSuccess(() -> Component.literal(text.toString()), false);
        return Param.values().length;
    }

    private static int setParam(CommandContext<CommandSourceStack> ctx, String name, double value)
            throws CommandSyntaxException {
        Param param = Param.byId(name);
        if (param == null) {
            throw UNKNOWN_PARAM.create(name);
        }
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        try {
            runtime.setParam(param, value);
        } catch (IllegalArgumentException e) {
            throw BAD_VALUE.create(e.getMessage());
        }
        double now = runtime.entity().params().get(param);
        answer(ctx.getSource(), () -> Component.literal(String.format(Locale.ROOT, "Tremor #%d: %s = %s",
                runtime.entity().instance(), param.id(), number(now))));
        return 1;
    }

    private static int resetParams(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        runtime.resetParams();
        answer(ctx.getSource(), () -> Component.literal("Tremor #" + runtime.entity().instance()
                + ": parameters reset to the config values"));
        return 1;
    }

    /**
     * The entity (stage, anger, behaviour with the seeking at the top, despawn clock, motion, route, cost), then the
     * Awakening of the dimension and the natural spawn pause after one ({@link AwakeningManager#describe}), and the
     * craters being dug there ({@link Craters#describe}); the latter also without an entity.
     */
    private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        String described = AwakeningManager.describe(source.getLevel(), source.getPosition().x,
                source.getPosition().z);
        String craters = Craters.describe(source.getLevel());
        String awakening = described == null ? craters : craters == null ? described : described + "\n" + craters;
        TremorRuntime runtime = DebugProbe.tremor(source.getLevel(), source.getPlayer(), source.getPosition().x,
                source.getPosition().y, source.getPosition().z);
        if (runtime == null || runtime.entity() == null) {
            if (awakening == null) {
                throw NO_ENTITY.create();
            }
            source.sendSuccess(() -> Component.literal("No tremor in " + source.getLevel().dimension().location()
                    + "\n" + awakening), false);
            return 0;
        }
        TremorEntity entity = runtime.entity();
        Crawler crawler = entity.crawler();
        long node = runtime.currentNode();
        StringBuilder text = new StringBuilder();
        text.append(String.format(Locale.ROOT, "Tremor #%d in %s: stage %s, mass %d%s%s", entity.instance(),
                source.getLevel().dimension().location(), entity.stage().name().toLowerCase(Locale.ROOT),
                entity.mass(), entity.massEasing(source.getLevel().getGameTime())
                        ? String.format(Locale.ROOT, " (drawn at %.2f)", entity.shownMass()) : "",
                runtime.isPaused() ? " (paused: its chunk is not loaded)" : ""));
        text.append(String.format(Locale.ROOT, "\nAnger %.1f of %.0f; last heard: %s", entity.anger(),
                TremorEntity.MAX_ANGER, heard(entity.lastHeard(), source.getLevel().getGameTime())));
        text.append(String.format(Locale.ROOT, "\nGrowth level %d, reach %.2f blocks, dives %d blocks deep",
                runtime.growth(), runtime.reach(), runtime.graph().maxDiveDepth()));
        text.append("\nBehaviour: ").append(runtime.behavior()).append(entity.aiEnabled() ? "" : " (ai off)");
        text.append("\nTrait: ").append(switch (entity.trait()) {
            case NONE -> "none";
            case MIMIC -> "the mimic: plays back sounds it heard, from under the ground (keeps "
                    + tremor.entity.Mimic.kept(entity) + ")";
            case PATIENT -> "the patient one: having lost the player, waits under the last sound";
        });
        if (entity.natural()) {
            DespawnClock clock = entity.despawnClock();
            text.append(String.format(Locale.ROOT, "\nNatural%s%s; no player near for %.0f of %.0f s, nothing "
                            + "happening for %.0f of %.0f s", entity.young() ? ", young" : "",
                    entity.leaving() ? ", leaving" : "", clock.farSeconds(),
                    TremorConfig.COMMON.despawnFarSeconds.get(), clock.quietSeconds(),
                    TremorConfig.COMMON.despawnQuietSeconds.get()));
        } else {
            text.append("\nSpawned by a command: does not despawn by itself");
        }
        text.append(String.format(Locale.ROOT, "\nPosition %s, node %s", vec(crawler.position()),
                node == SurfaceGraph.NO_NODE ? "none" : voxel(node)));
        text.append(String.format(Locale.ROOT, "\nNormal %s, forward %s", vec(crawler.normal()), vec(crawler.forward())));
        // The stage's cruise speed and bump height (SPEC 8).
        text.append(String.format(Locale.ROOT, "\nSpeed %.2f of %.2f b/s, amplitude %.2f of %.2f%s", crawler.speed(),
                entity.params().get(Param.SPEED) * TremorConfig.COMMON.speedFactor(entity.stage())
                        * tremor.core.behavior.Mass.speedScale(entity.shownMass()),
                crawler.amplitude(), entity.shape().amplitude() * (entity.leaving() || runtime.absorbed()
                        ? 0 : TremorConfig.COMMON.amplitudeFactor(entity.stage())),
                crawler.diving() ? ", diving" : ""));
        BlockPos target = entity.target();
        PathSearch search = runtime.search();
        text.append("\nTarget ").append(target == null ? "none" : target.toShortString() + " ("
                        + entity.targetKind().name().toLowerCase(Locale.ROOT) + ")").append(", search ")
                .append(search == null ? "idle" : search.status().name().toLowerCase(Locale.ROOT) + " ("
                        + search.expanded() + " nodes expanded)");
        PathSpline spline = crawler.spline();
        if (spline == null) {
            text.append("\nNo path");
        } else {
            Path path = spline.path();
            int dives = 0;
            for (boolean dive : path.dive()) {
                dives += dive ? 1 : 0;
            }
            text.append(String.format(Locale.ROOT, "\nPath %.1f blocks (%.1f left), %d segments, %d dives, %s, arrived %s",
                    spline.length(), spline.length() - crawler.progress(), path.size() - 1, dives,
                    path.complete() ? "complete" : "partial", crawler.arrived() ? "yes" : "no"));
        }
        text.append(String.format(Locale.ROOT, "\nCache %d sections, graph %d sections; tick %.3f ms average, %.3f ms max "
                        + "(last %d ticks)", runtime.cache().sectionCount(), runtime.graph().sectionCount(),
                runtime.averageTickMillis(), runtime.maxTickMillis(), runtime.measuredTicks()));
        if (runtime.error() != null) {
            text.append("\nStopped after an error: ").append(runtime.error());
        }
        String police = tremor.entity.Police.describe(runtime);
        if (police != null) {
            text.append("\n").append(police);
        }
        for (TremorRuntime other : TremorManager.runtimes(source.getLevel())) {
            TremorEntity more = other.entity();
            if (other != runtime && more != null) {
                Vec3 at = more.crawler().position();
                text.append(String.format(Locale.ROOT, "\nAlso tremor #%d: %s, mass %d, %.0f blocks away, at %s",
                        more.instance(), more.stage().name().toLowerCase(Locale.ROOT), more.mass(),
                        Math.sqrt(source.getPosition().distanceToSqr(at.x(), at.y(), at.z())), vec(at)));
            }
        }
        if (awakening != null) {
            text.append('\n').append(awakening);
        }
        source.sendSuccess(() -> Component.literal(text.toString()), false);
        return entity.instance();
    }

    private static int anger(CommandContext<CommandSourceStack> ctx, double anger) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        runtime.setAnger(anger);
        return reportAnger(ctx, runtime.entity());
    }

    private static int stage(CommandContext<CommandSourceStack> ctx, Stage stage) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        runtime.forceStage(stage);
        return reportAnger(ctx, runtime.entity());
    }

    /**
     * {@code Tremor #1: anger 25.0, stage alert}, at the top with the seeking ({@code ..., stage awakening: seeking a
     * player for 35 s}); returns the stage's ordinal.
     */
    private static int reportAnger(CommandContext<CommandSourceStack> ctx, TremorEntity entity) {
        String seeking = entity.stage() == Stage.AWAKENING && !entity.absorbed() ? String.format(Locale.ROOT,
                ": seeking a player for %d s", TremorConfig.COMMON.awakening.seekSeconds.get()) : "";
        answer(ctx.getSource(), () -> Component.literal(String.format(Locale.ROOT,
                "Tremor #%d: anger %.1f, stage %s%s", entity.instance(), entity.anger(),
                entity.stage().name().toLowerCase(Locale.ROOT), seeking)));
        return entity.stage().ordinal();
    }

    private static int ai(CommandContext<CommandSourceStack> ctx, boolean on) throws CommandSyntaxException {
        TremorRuntime runtime = requireRuntime(ctx.getSource());
        runtime.setAi(on);
        answer(ctx.getSource(), () -> Component.literal("Tremor #" + runtime.entity().instance() + ": ai "
                + (on ? "on" : "off (it only obeys goto and stop)")));
        return 1;
    }

    private static int debug(CommandContext<CommandSourceStack> ctx, DebugView view, boolean on)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        DebugParticles.set(player, view, on);
        answer(ctx.getSource(), () -> Component.literal("Tremor debug " + view.id() + (on ? " on" : " off")));
        return 1;
    }

    /**
     * A short answer to whoever ran the command: in the chat, or above the hotbar for an operator who wants it quiet
     * ({@code /tremor probe quiet}: the clicks of the multitool do not fill the chat). Long readouts (info, lists) and
     * failures always go to the chat.
     */
    private static void answer(CommandSourceStack source, Supplier<Component> message) {
        if (source.getEntity() instanceof ServerPlayer player && DebugProbe.quiet(player)) {
            source = source.withSource(new ActionBar(player));
        }
        source.sendSuccess(message, false);
    }

    /** Where {@link #answer} puts a quiet answer: above the hotbar of the player. */
    private record ActionBar(ServerPlayer player) implements CommandSource {
        @Override
        public void sendSystemMessage(Component message) {
            player.displayClientMessage(message, true);
        }

        @Override
        public boolean acceptsSuccess() {
            return player.acceptsSuccess();
        }

        @Override
        public boolean acceptsFailure() {
            return player.acceptsFailure();
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }

    /**
     * {@code /tremor cache}: the terrain the entities of this dimension hold (benchmarks): caches, 16³ sections and
     * about how much memory, sections read from the world so far and the time that took.
     */
    private static int cache(CommandContext<CommandSourceStack> ctx) {
        java.util.Set<tremor.core.voxel.VoxelCache> seen = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<>());
        long sections = 0, loads = 0, nanos = 0;
        for (TremorRuntime runtime : TremorManager.runtimes(ctx.getSource().getLevel())) {
            tremor.core.voxel.VoxelCache cache = runtime.cache();
            if (seen.add(cache)) {
                sections += cache.sections();
                loads += cache.loads();
                nanos += cache.loadNanos();
            }
        }
        long caches = seen.size(), s = sections, l = loads, n = nanos;
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "Terrain cache: %d caches, %d sections (~%.1f MB), %d sections read, %.1f ms reading", caches, s,
                s * SECTION_BYTES / 1048576.0, l, n / 1e6)), false);
        return (int) caches;
    }

    /** About the memory of a cached section: two bitsets of 4096 bits, its object and its table slot. */
    private static final int SECTION_BYTES = 2 * 512 + 64;

    /**
     * The entity the command goes to: the one the player chose ({@code /tremor select}), else the nearest to where it
     * runs (a dimension may have several).
     */
    private static TremorRuntime requireRuntime(CommandSourceStack source) throws CommandSyntaxException {
        TremorRuntime runtime = DebugProbe.tremor(source.getLevel(), source.getPlayer(), source.getPosition().x,
                source.getPosition().y, source.getPosition().z);
        if (runtime == null || runtime.entity() == null) {
            throw NO_ENTITY.create();
        }
        return runtime;
    }

    /** {@code step at (x, y, z), perceived 0.18 (threshold 0.10), 3.2 s ago}, or {@code nothing}. */
    private static String heard(TremorEntity.Heard heard, long now) {
        if (heard == null) {
            return "nothing";
        }
        return String.format(Locale.ROOT, "%s at %s, perceived %.2f (threshold %.2f), %.1f s ago", heard.event(),
                vec(heard.position()), heard.perceived(), TremorConfig.COMMON.hearingThreshold.getAsDouble(),
                (now - heard.gameTime()) / 20.0);
    }

    private static String voxel(long packed) {
        return VoxelPos.x(packed) + " " + VoxelPos.y(packed) + " " + VoxelPos.z(packed);
    }

    private static String vec(Vec3 v) {
        return String.format(Locale.ROOT, "(%.2f, %.2f, %.2f)", v.x(), v.y(), v.z());
    }

    private static String number(double value) {
        return value == Math.rint(value) ? String.format(Locale.ROOT, "%.0f", value)
                : String.format(Locale.ROOT, "%.3f", value).replaceAll("0+$", "");
    }

    /** The block the command source is looking at, or its feet position if it is not an entity / sees nothing. */
    private static BlockPos lookTarget(CommandSourceStack source) {
        Entity entity = source.getEntity();
        if (entity != null) {
            HitResult hit = entity.pick(96.0, 1.0f, false);
            if (hit.getType() == HitResult.Type.BLOCK) {
                return ((BlockHitResult) hit).getBlockPos();
            }
        }
        return BlockPos.containing(source.getPosition());
    }
}
