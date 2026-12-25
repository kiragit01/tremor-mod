package tremor.hollow;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import tremor.config.TremorConfig;
import tremor.hollow.level.Complications;
import tremor.hollow.level.HollowLevels;

import java.util.List;
import java.util.Locale;

/**
 * The hollow's debug commands under {@code /tremor} (SPEC 14.1), added by {@link tremor.command.TremorCommands}:
 * <ul>
 *   <li>{@code hollow enter [hearts <1..4> [seed <seed>]]}: starts an event for the executing player where the player
 *   stands (the copy, then the move in), with that many hearts (as for a tremor of that mass; one with
 *   {@code hollow.heartsByMass} off); with a seed, laid out the same every time from the same place (benches);</li>
 *   <li>{@code hollow leave}: moves the executing player back out (an event still copying just stops);</li>
 *   <li>{@code hollow status}: the events, their phases, what the copying and clearing cost, the blocks their
 *   players placed, the level inside (the node and the network of ways to it: steps along the way, blocks in a straight
 *   line, the dead ends, the throat; the closing, the noise, the sinking, what the preparation cost:
 *   {@link HollowLevels#describe}), and who is in the hollow;</li>
 *   <li>{@code hollow tonode}: moves the executing player next to the nearest living heart of their level (debug,
 *   autotests);</li>
 *   <li>{@code hollow walk [steps]}: walks the copy as it is now from the executing player to the node of their level
 *   (the steps on foot, or how close it gets), and moves the player that many steps along the walk (debug, autotests:
 *   the way to the node is open, the closing has not shut it);</li>
 *   <li>{@code hollow fork [back]}: puts the executing player {@code back} steps (4) before the first fork of that walk
 *   where a dead end leaves it, facing the fork (autotests of the signs of the way);</li>
 *   <li>{@code hollow walk deadend <back>}: {@code back} steps before the end of the nearest dead end on foot, facing
 *   its end; {@code hollow walk between <back>}: {@code back} steps short of the middle of the way between two hearts,
 *   on the first one's side, facing the middle (autotests of the web's light);</li>
 *   <li>{@code hollow vein flow in|out}, {@code hollow vein style web|trail}: the signs' debug choices (single player);</li>
 *   <li>{@code restore}: ends every event at once, players back to their exits, all slots cleared.</li>
 * </ul>
 */
public final class HollowCommands {
    private HollowCommands() {
    }

    /** {@code /tremor hollow <enter|leave|status|tonode|totunnel [end [blocks]|out <blocks>]|fork [back]|walk [steps]>} */
    public static LiteralArgumentBuilder<CommandSourceStack> hollow() {
        return Commands.literal("hollow")
                .then(Commands.literal("enter").executes(ctx -> enter(ctx, 1, false))
                        .then(Commands.literal("hearts").then(Commands.argument("count",
                                IntegerArgumentType.integer(1, HollowEvent.MAX_HEARTS))
                                .executes(ctx -> enter(ctx, IntegerArgumentType.getInteger(ctx, "count"), false))
                                .then(Commands.literal("seed").then(Commands.argument("seed", LongArgumentType.longArg())
                                        .executes(ctx -> enter(ctx, IntegerArgumentType.getInteger(ctx, "count"), false,
                                                LongArgumentType.getLong(ctx, "seed")))))))
                        .then(Commands.literal("elsewhere").executes(HollowCommands::enterElsewhere))
                        .then(Commands.literal("nightmare").executes(ctx -> enter(ctx, 1, true))
                                .then(Commands.literal("hearts").then(Commands.argument("count",
                                        IntegerArgumentType.integer(1, HollowEvent.MAX_HEARTS))
                                        .executes(ctx -> enter(ctx, IntegerArgumentType.getInteger(ctx, "count"),
                                                true))))))
                .then(Commands.literal("leave").executes(HollowCommands::leave))
                .then(Commands.literal("status").executes(HollowCommands::status))
                .then(Commands.literal("tonode").executes(HollowCommands::toNode))
                .then(Commands.literal("totunnel").executes(ctx -> toTunnel(ctx, -1))
                        .then(Commands.literal("end").executes(ctx -> toTunnel(ctx, END_BLOCKS))
                                .then(Commands.argument("blocks", IntegerArgumentType.integer(1, 1000))
                                        .executes(ctx -> toTunnel(ctx, IntegerArgumentType.getInteger(ctx,
                                                "blocks")))))
                        .then(Commands.literal("out").then(Commands.argument("blocks",
                                IntegerArgumentType.integer(1, 30))
                                .executes(ctx -> outOfTunnel(ctx, IntegerArgumentType.getInteger(ctx, "blocks"))))))
                .then(Commands.literal("fork").executes(ctx -> walk(ctx, -4))
                        .then(Commands.literal("again").executes(HollowCommands::forkAgain))
                        .then(Commands.argument("back", IntegerArgumentType.integer(1, 30))
                                .executes(ctx -> walk(ctx, -IntegerArgumentType.getInteger(ctx, "back")))))
                .then(Commands.literal("walk").executes(ctx -> walk(ctx, 0))
                        .then(Commands.literal("fork").executes(HollowCommands::walkToFork))
                        .then(Commands.literal("deadend").then(Commands.argument("back",
                                IntegerArgumentType.integer(1, 30)).executes(ctx -> walkTo(ctx, "deadend",
                                IntegerArgumentType.getInteger(ctx, "back")))))
                        .then(Commands.literal("between").then(Commands.argument("back",
                                IntegerArgumentType.integer(0, 30)).executes(ctx -> walkTo(ctx, "between",
                                IntegerArgumentType.getInteger(ctx, "back")))))
                        .then(Commands.literal("cache").executes(ctx -> walk(ctx, 0, true))
                                .then(Commands.argument("steps", IntegerArgumentType.integer(0, 1000))
                                        .executes(ctx -> walk(ctx, IntegerArgumentType.getInteger(ctx, "steps"),
                                                true))))
                        .then(Commands.argument("steps", IntegerArgumentType.integer(0, 1000))
                                .executes(ctx -> walk(ctx, IntegerArgumentType.getInteger(ctx, "steps")))))
                .then(complication())
                .then(tremor.hollow.parts.HollowParts.command()) // a mock of the look of the new events' parts
                .then(Commands.literal("caches")
                        .then(Commands.literal("plain").executes(ctx -> careful(ctx, false)))
                        .then(Commands.literal("careful").executes(ctx -> careful(ctx, true))
                                .then(Commands.literal("autopilot").executes(ctx -> {
                                    CarefulPull.autopilot(true); // a test's hand on the aim, for films
                                    return careful(ctx, true);
                                }))))
                .then(Commands.literal("cache").then(Commands.literal("here").executes(HollowCommands::cacheHere)))
                .then(tremor.hollow.cut.Membranes.command()) // a membrane of flesh to cut open (a mock)
                .then(tremor.hollow.events.HollowEvents.command()) // the events' pool: what is laid, a test's force
                .then(Commands.literal("vein").then(Commands.literal("flow")
                                .then(Commands.literal("in").executes(ctx -> veinFlow(ctx, false)))
                                .then(Commands.literal("out").executes(ctx -> veinFlow(ctx, true))))
                        .then(Commands.literal("style")
                                .then(Commands.literal("web").executes(ctx -> veinStyle(ctx, false)))
                                .then(Commands.literal("trail").executes(ctx -> veinStyle(ctx, true)))))
                .then(Commands.literal("entry") // the flesh a player comes into (tests and comparing)
                        .then(Commands.literal("strands").executes(ctx -> entry(ctx, false, false)))
                        .then(Commands.literal("pixels").executes(ctx -> entry(ctx, true, false)))
                        .then(Commands.literal("replay").executes(ctx -> entry(ctx, entryPixels, true))))
                .then(Commands.literal("tosleeper").executes(ctx -> toSleeper(ctx, 0, 6))
                        .then(Commands.argument("n", IntegerArgumentType.integer(0, 9))
                                .executes(ctx -> toSleeper(ctx, IntegerArgumentType.getInteger(ctx, "n"), 6))
                                .then(Commands.argument("blocks", IntegerArgumentType.integer(0, 12))
                                        .executes(ctx -> toSleeper(ctx, IntegerArgumentType.getInteger(ctx, "n"),
                                                IntegerArgumentType.getInteger(ctx, "blocks"))))))
                .then(Commands.literal("atsleeper")
                        .then(Commands.argument("n", IntegerArgumentType.integer(0, 9))
                                .then(Commands.argument("along", DoubleArgumentType.doubleArg(-12, 12))
                                        .then(Commands.argument("out", DoubleArgumentType.doubleArg(0, 4))
                                                .executes(ctx -> atSleeper(ctx, ""))
                                                .then(Commands.literal("wake").executes(ctx -> atSleeper(ctx, "wake")))
                                                .then(Commands.literal("straight")
                                                        .executes(ctx -> atSleeper(ctx, "straight")))))));
    }

    /** Whether the beat's light runs toward the hearts (a debug choice; out of them by default). */
    private static volatile boolean veinIn;
    /** Whether the old vein is drawn, the plexus along the way to each heart, instead of the web (a debug choice). */
    private static volatile boolean veinTrail;

    /**
     * Whether the light runs out of the hearts. Shortcut: a static read by the client of the same game, so the switch
     * works in single player only (it is for comparing in the game), not on a dedicated server.
     */
    public static boolean veinFlowsOut() {
        return !veinIn;
    }

    /** Whether the old vein is drawn instead of the web; single player only, as {@link #veinFlowsOut}. */
    public static boolean veinTrail() {
        return veinTrail;
    }

    private static volatile boolean entryPixels;
    private static volatile int entryReplays;

    /** Whether the flesh a player comes into breaks up into pixels instead of drawing back into strands; as {@link #veinFlowsOut}. */
    public static boolean entryPixels() {
        return entryPixels;
    }

    /** Counts {@code /tremor hollow entry replay}: the client lays the flesh again where the player stands. */
    public static int entryReplays() {
        return entryReplays;
    }

    /** {@code /tremor hollow entry strands|pixels|replay}: how the flesh of the arrival goes; or once more, here. */
    private static int entry(CommandContext<CommandSourceStack> ctx, boolean pixels, boolean replay) {
        entryPixels = pixels;
        entryReplays += replay ? 1 : 0;
        ctx.getSource().sendSuccess(() -> Component.literal(replay ? "The flesh of the arrival once more, here"
                : pixels ? "The flesh of the arrival breaks up into pixels" : "The flesh of the arrival draws back into strands"), false);
        return 1;
    }

    /** {@code /tremor hollow vein flow in|out}: the beat's light runs toward the hearts, or out of them. */
    private static int veinFlow(CommandContext<CommandSourceStack> ctx, boolean out) {
        veinIn = !out;
        ctx.getSource().sendSuccess(() -> Component.literal(out ? "The light runs out of the hearts"
                : "The light runs toward the hearts"), false);
        return 1;
    }

    /**
     * {@code /tremor hollow vein style web|trail}: the web over every way, the light running out of the hearts (the
     * default), or the old vein along the way to each heart with its light running in, as it was.
     */
    private static int veinStyle(CommandContext<CommandSourceStack> ctx, boolean trail) {
        veinTrail = trail;
        veinIn = trail;
        ctx.getSource().sendSuccess(() -> Component.literal(trail
                ? "The old vein along the ways to the hearts, the light running toward them"
                : "The web over every way, the light running out of the hearts"), false);
        return 1;
    }

    /** {@code /tremor hollow walk deadend|between <back>} ({@link HollowLevels#walkToDeadEnd}, {@link HollowLevels#walkBetween}). */
    private static int walkTo(CommandContext<CommandSourceStack> ctx, String where, int back)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvent event = HollowManager.event(player);
        if (event == null || !HollowDimension.is(player.serverLevel())) {
            ctx.getSource().sendFailure(Component.literal("You are not in a hollow"));
            return 0;
        }
        String found = where.equals("deadend") ? HollowLevels.walkToDeadEnd(event, player, back)
                : HollowLevels.walkBetween(event, player, back);
        ctx.getSource().sendSuccess(() -> Component.literal(found), false);
        return 1;
    }

    /** {@code /tremor hollow caches plain|careful}: caches broken (the default), or pulled out carefully (a mock). */
    private static int careful(CommandContext<CommandSourceStack> ctx, boolean on) {
        Complications.careful(on);
        if (!on) {
            CarefulPull.autopilot(false);
        }
        ctx.getSource().sendSuccess(() -> Component.literal(on ? "Caches are pulled out carefully (a mock)"
                : "Caches are broken open"), true);
        return 1;
    }

    /** {@code /tremor hollow cache here}: a cache with a few test things two blocks ahead, in any world. */
    private static int cacheHere(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        net.minecraft.core.BlockPos at = CarefulPull.placeTestCache(ctx.getSource().getPlayerOrException());
        ctx.getSource().sendSuccess(() -> Component.literal("A cache at " + at.toShortString()), false);
        return 1;
    }

    /** {@code /tremor hollow tosleeper [n] [blocks]}: along the way before a sleeper in the wall, facing it. */
    private static int toSleeper(CommandContext<CommandSourceStack> ctx, int n, int blocks)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvent event = HollowManager.event(player);
        if (event == null) {
            ctx.getSource().sendFailure(Component.literal("You are not in a hollow"));
            return 0;
        }
        String found = HollowLevels.toSleeper(event, player, n, blocks);
        ctx.getSource().sendSuccess(() -> Component.literal(found), false);
        return 1;
    }

    /**
     * {@code /tremor hollow atsleeper <n> <along> <out> [wake|straight]}: stands {@code along} blocks along the wall from
     * sleeper {@code n}'s middle (toward the way it is come at from) and {@code out} from its wall, looking along the
     * wall at it (straight at the wall when {@code along} is 0); {@code wake} wakes it as a loud act would,
     * {@code straight} digs a straight way of its width 10 blocks along its wall each way first. For the films.
     */
    private static int atSleeper(CommandContext<CommandSourceStack> ctx, String mode) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvent event = HollowManager.event(player);
        if (event == null) {
            ctx.getSource().sendFailure(Component.literal("You are not in a hollow"));
            return 0;
        }
        String found = HollowLevels.atSleeper(event, player, IntegerArgumentType.getInteger(ctx, "n"),
                DoubleArgumentType.getDouble(ctx, "along"), DoubleArgumentType.getDouble(ctx, "out"), mode);
        ctx.getSource().sendSuccess(() -> Component.literal(found), false);
        return 1;
    }

    /**
     * {@code /tremor hollow complication <caches|sleepers|darkness> <on|off|marks>}: forces one of the hollow's answers
     * to the marks on (at least at its own first mark) or off for the next hollows, or back to the marks.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> complication() {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("complication");
        for (Complications.Kind kind : Complications.Kind.values()) {
            LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(kind.name().toLowerCase(Locale.ROOT));
            node.then(Commands.literal("on").executes(ctx -> force(ctx, kind, true)));
            node.then(Commands.literal("off").executes(ctx -> force(ctx, kind, false)));
            node.then(Commands.literal("marks").executes(ctx -> force(ctx, kind, null)));
            root.then(node);
        }
        return root;
    }

    private static int force(CommandContext<CommandSourceStack> ctx, Complications.Kind kind, Boolean on) {
        Complications.force(kind, on);
        ctx.getSource().sendSuccess(() -> Component.literal("The hollow's " + kind.name().toLowerCase(Locale.ROOT)
                + ": " + (on == null ? "by the marks" : on ? "forced on" : "forced off") + " for the next hollows"),
                true);
        return 1;
    }

    /** {@code /tremor restore} */
    public static LiteralArgumentBuilder<CommandSourceStack> restore() {
        return Commands.literal("restore").executes(HollowCommands::restore);
    }

    private static int enter(CommandContext<CommandSourceStack> ctx, int hearts, boolean nightmare)
            throws CommandSyntaxException {
        return enter(ctx, hearts, nightmare, null);
    }

    private static int enter(CommandContext<CommandSourceStack> ctx, int hearts, boolean nightmare, Long seed)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        // As after a frenzy over shards (Nightmare): a nightmare kills whatever awakening.lethal says.
        if (nightmare) {
            Nightmare.mark(player.getUUID());
        } else {
            Nightmare.clear(player.getUUID());
        }
        HollowEvent event;
        HollowManager.testSeed = seed;
        try {
            event = HollowManager.enter(player, Origin.of(player), hearts);
        } catch (HollowManager.Refusal refusal) {
            ctx.getSource().sendFailure(Component.literal(refusal.getMessage()));
            return 0;
        } finally {
            HollowManager.testSeed = null;
        }
        HollowBox box = event.box();
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "Into the hollow: copying %d x %d x %d blocks into slot %d, %d heart%s%s", box.sizeX(), box.sizeY(),
                box.sizeZ(), event.slot(), event.hearts(), event.hearts() == 1 ? "" : "s",
                nightmare ? ", a nightmare" : "")), false);
        return 1;
    }

    /** {@code /tremor hollow enter elsewhere}: into a copy of a place the creature ate the player at before. */
    private static int enterElsewhere(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Origin at = Origin.of(player), source = HollowManager.ateFar(player, at);
        if (source == null) {
            ctx.getSource().sendFailure(Component.literal("It ate you nowhere far from here"));
            return 0;
        }
        try {
            HollowManager.enter(player, at, 1, source);
        } catch (HollowManager.Refusal refusal) {
            ctx.getSource().sendFailure(Component.literal(refusal.getMessage()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Into the hollow: a copy of "
                + source.blockPos().toShortString()), false);
        return 1;
    }

    /** Blocks before the end of the escape tunnel {@code totunnel end} goes to. */
    private static final int END_BLOCKS = 8;

    /**
     * {@code /tremor hollow totunnel [end [blocks]]}: to the entrance of the escape tunnel, facing along it; or that
     * many blocks before its end ({@value #END_BLOCKS} by default, in its light), facing the end.
     */
    private static int toTunnel(CommandContext<CommandSourceStack> ctx, int fromEnd) throws CommandSyntaxException {
        boolean end = fromEnd > 0;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvent event = HollowManager.event(player);
        java.util.List<net.minecraft.core.BlockPos> tunnel = event == null ? java.util.List.of()
                : HollowLevels.tunnel(event);
        if (tunnel.size() < 2 || !HollowDimension.is(player.serverLevel())) {
            ctx.getSource().sendFailure(Component.literal("No escape tunnel: you are not in a hollow with one"));
            return 0;
        }
        net.minecraft.core.BlockPos from = tunnel.get(end ? Math.max(0, tunnel.size() - 1 - fromEnd) : 0);
        net.minecraft.core.BlockPos toward = tunnel.get(end ? tunnel.size() - 1 : Math.min(3, tunnel.size() - 1));
        float yaw = (float) Math.toDegrees(Math.atan2(-(toward.getX() - from.getX()), toward.getZ() - from.getZ()));
        player.teleportTo(player.serverLevel(), from.getX() + 0.5, from.getY(), from.getZ() + 0.5, yaw, 0);
        ctx.getSource().sendSuccess(() -> Component.literal("At the escape tunnel " + from.toShortString() + ", "
                + tunnel.size() + " blocks to the edge"), false);
        return tunnel.size();
    }

    /**
     * {@code /tremor hollow totunnel out <blocks>} (autotests of the draught): to a cell that many steps out of the
     * escape tunnel's mouth on foot, as straight out in front of it as the ways allow, facing the mouth.
     */
    private static int outOfTunnel(CommandContext<CommandSourceStack> ctx, int blocks) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvent event = HollowManager.event(player);
        java.util.List<net.minecraft.core.BlockPos> tunnel = event == null ? java.util.List.of()
                : HollowLevels.tunnel(event);
        if (tunnel.size() < 3 || !HollowDimension.is(player.serverLevel())) {
            ctx.getSource().sendFailure(Component.literal("No escape tunnel: you are not in a hollow with one"));
            return 0;
        }
        net.minecraft.server.level.ServerLevel level = player.serverLevel();
        net.minecraft.core.BlockPos mouth = tunnel.get(0), in = tunnel.get(2);
        double outX = mouth.getX() - in.getX(), outZ = mouth.getZ() - in.getZ();
        java.util.Set<net.minecraft.core.BlockPos> seen = new java.util.HashSet<>(tunnel);
        java.util.List<net.minecraft.core.BlockPos> ring = java.util.List.of(mouth);
        for (int step = 0; step < blocks && !ring.isEmpty(); step++) {
            java.util.List<net.minecraft.core.BlockPos> next = new java.util.ArrayList<>();
            for (net.minecraft.core.BlockPos at : ring) {
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    for (int dy = 1; dy >= -1; dy--) {
                        net.minecraft.core.BlockPos to = at.relative(d).above(dy);
                        if (standable(level, to) && seen.add(to)) {
                            next.add(to);
                        }
                    }
                }
            }
            if (next.isEmpty()) {
                break;
            }
            ring = next;
        }
        net.minecraft.core.BlockPos best = null;
        double bestCos = -2;
        for (net.minecraft.core.BlockPos at : ring) {
            double dx = at.getX() - mouth.getX(), dz = at.getZ() - mouth.getZ();
            double cos = (dx * outX + dz * outZ) / Math.max(1e-6, Math.hypot(dx, dz) * Math.hypot(outX, outZ));
            if (cos > bestCos) {
                bestCos = cos;
                best = at;
            }
        }
        net.minecraft.core.BlockPos stand = best == null ? mouth : best;
        float yaw = (float) Math.toDegrees(Math.atan2(-(mouth.getX() - stand.getX()), mouth.getZ() - stand.getZ()));
        player.teleportTo(level, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, yaw, 10);
        ctx.getSource().sendSuccess(() -> Component.literal("Out of the escape tunnel's mouth " + mouth.toShortString()
                + " at " + stand.toShortString() + ", facing it"), false);
        return 1;
    }

    private static boolean standable(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at) {
        return level.getBlockState(at).getCollisionShape(level, at).isEmpty()
                && level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty()
                && level.getBlockState(at.below()).isFaceSturdy(level, at.below(), net.minecraft.core.Direction.UP);
    }

    /**
     * Debug and autotests: moves the player inside the hollow to a free standing spot next to the node of their level,
     * facing it, so that the node can be broken at once.
     */
    private static int toNode(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvent event = HollowManager.event(player);
        net.minecraft.core.BlockPos node = event == null ? null : HollowLevels.node(event, player.position());
        if (node == null || !HollowDimension.is(player.serverLevel())) {
            ctx.getSource().sendFailure(Component.literal("No node: you are not in a hollow with one"));
            return 0;
        }
        net.minecraft.server.level.ServerLevel level = player.serverLevel();
        net.minecraft.core.BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    net.minecraft.core.BlockPos at = node.offset(dx, dy, dz);
                    if (at.equals(node) || !level.getBlockState(at).getCollisionShape(level, at).isEmpty()
                            || !level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty()
                            || !level.getBlockState(at.below()).isFaceSturdy(level, at.below(),
                            net.minecraft.core.Direction.UP)) {
                        continue;
                    }
                    double score = Math.abs(Math.sqrt(dx * dx + dz * dz) - 1.5) + Math.abs(dy) * 0.5;
                    if (score < bestScore) {
                        bestScore = score;
                        best = at;
                    }
                }
            }
        }
        if (best == null) {
            ctx.getSource().sendFailure(Component.literal("No free spot next to the node at " + node.toShortString()));
            return 0;
        }
        double x = best.getX() + 0.5, y = best.getY(), z = best.getZ() + 0.5;
        double dx = node.getX() + 0.5 - x, dy = node.getY() + 0.5 - (y + player.getEyeHeight()),
                dz = node.getZ() + 0.5 - z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        player.teleportTo(level, x, y, z, yaw, pitch);
        net.minecraft.core.BlockPos to = best;
        ctx.getSource().sendSuccess(() -> Component.literal("Next to the node at " + node.toShortString()
                + ", standing at " + to.toShortString()), false);
        return 1;
    }

    /**
     * Debug and autotests: walks the copy as it is now from the player to the node of their level and moves the player
     * {@code steps} steps along the walk ({@link HollowLevels#walk}).
     */
    private static int walk(CommandContext<CommandSourceStack> ctx, int steps) throws CommandSyntaxException {
        return walk(ctx, steps, false);
    }

    private static int walk(CommandContext<CommandSourceStack> ctx, int steps, boolean toCache)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvent event = HollowManager.event(player);
        if (event == null || !HollowDimension.is(player.serverLevel())) {
            ctx.getSource().sendFailure(Component.literal("You are not in a hollow"));
            return 0;
        }
        String found = toCache ? HollowLevels.walkToCache(event, player, steps) : HollowLevels.walk(event, player, steps);
        ctx.getSource().sendSuccess(() -> Component.literal(found), false);
        return 1;
    }

    /** {@code /tremor hollow fork again}: back where the last fork put the player. */
    private static int forkAgain(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvent event = HollowManager.event(player);
        if (event == null || !HollowDimension.is(player.serverLevel())) {
            ctx.getSource().sendFailure(Component.literal("You are not in a hollow"));
            return 0;
        }
        String found = HollowLevels.forkAgain(event, player);
        ctx.getSource().sendSuccess(() -> Component.literal(found), false);
        return 1;
    }

    /** {@code /tremor hollow walk fork}: to the next fork on the way to the nearest heart (or before it). */
    private static int walkToFork(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvent event = HollowManager.event(player);
        if (event == null || !HollowDimension.is(player.serverLevel())) {
            ctx.getSource().sendFailure(Component.literal("You are not in a hollow"));
            return 0;
        }
        String found = HollowLevels.walkToFork(event, player);
        ctx.getSource().sendSuccess(() -> Component.literal(found), false);
        return 1;
    }

    private static int leave(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        try {
            HollowManager.leave(player, null);
        } catch (HollowManager.Refusal refusal) {
            ctx.getSource().sendFailure(Component.literal(refusal.getMessage()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Out of the hollow"), false);
        return 1;
    }

    private static int restore(CommandContext<CommandSourceStack> ctx) {
        int ended = HollowManager.restore(ctx.getSource().getServer());
        ctx.getSource().sendSuccess(() -> Component.literal("Hollow restored: " + ended + " event"
                + (ended == 1 ? "" : "s") + " ended, players moved back, slots being cleared"), false);
        return ended;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        MinecraftServer server = ctx.getSource().getServer();
        if (!HollowManager.available(server)) {
            ctx.getSource().sendFailure(Component.literal("The dimension tremor:hollow is missing"));
            return 0;
        }
        List<HollowEvent> events = HollowManager.events(server);
        List<ServerPlayer> inside = HollowDimension.level(server).players();
        long now = server.overworld().getGameTime();
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT,
                "Hollow: %d event%s (at most %d running), %d player%s in it", events.size(),
                events.size() == 1 ? "" : "s", TremorConfig.COMMON.hollow.maxEvents.get(), inside.size(),
                inside.size() == 1 ? "" : "s"));
        for (HollowEvent event : events) {
            HollowBox box = event.box();
            text.append(String.format(Locale.ROOT, "\n%s: %s%s, %.1f s since the start", event.playerName(),
                    event.phase().id(), event.end() == null ? "" : " (" + event.end().id() + ")",
                    (now - event.createdGameTime()) / 20.0));
            text.append(String.format(Locale.ROOT, "\n  from %s %s, slot %d (chunk %d %d, offset %d %d)",
                    event.origin().dimension().location(), vec(event.origin().position()), event.slot(),
                    event.slotChunkX(), event.slotChunkZ(), event.offsetX(), event.offsetZ()));
            text.append(String.format(Locale.ROOT, "\n  box %d x %d x %d (y %d..%d), %d blocks; %d placed by the "
                            + "player", box.sizeX(), box.sizeY(), box.sizeZ(), box.minY(), box.maxY(), box.volume(),
                    event.placed().size()));
            appendJob(text, "copy", event.copyStats, event.phase() == HollowEvent.Phase.COPYING ? event.cursor : null);
            appendJob(text, "clear", event.clearStats, event.phase() == HollowEvent.Phase.CLEARING ? event.cursor : null);
            String level = HollowLevels.describe(event);
            if (level != null) {
                text.append("\n  ").append(level.replace("\n", "\n  "));
            }
        }
        for (ServerPlayer player : inside) {
            text.append(String.format(Locale.ROOT, "\nIn the hollow: %s at %s%s", player.getGameProfile().getName(),
                    vec(player.position()), HollowManager.insideEvent(player) ? "" : " (no event: moved out)"));
        }
        ctx.getSource().sendSuccess(() -> Component.literal(text.toString()), false);
        return events.size();
    }

    /** One line on a job (copying or clearing) that has started; {@code cursor} is its progress while it runs. */
    private static void appendJob(StringBuilder text, String name, WorkStats stats, PieceCursor cursor) {
        if (stats == null) {
            return;
        }
        text.append("\n  ").append(name).append(": ");
        if (cursor != null && cursor.hasNext()) {
            text.append(String.format(Locale.ROOT, "%d of %d pieces, ", cursor.done(), cursor.total()));
        }
        text.append(String.format(Locale.ROOT, "%d blocks (%d changed, %d light checks) in %d ticks, %.1f ms of "
                        + "server time, worst tick %.2f ms", stats.blocks(), stats.changed(), stats.lightChecks(),
                stats.ticks(), stats.totalMillis(), stats.worstMillis()));
        if (stats.finished()) {
            text.append(String.format(Locale.ROOT, "; light done %d ticks later", stats.lightTicks()));
        } else if (cursor == null) {
            text.append("; stopped");
        } else if (!cursor.hasNext()) {
            text.append("; waiting for the light");
        }
    }

    private static String vec(Vec3 v) {
        return String.format(Locale.ROOT, "%.1f %.1f %.1f", v.x, v.y, v.z);
    }
}
