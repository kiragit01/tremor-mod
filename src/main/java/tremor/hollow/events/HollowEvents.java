package tremor.hollow.events;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import tremor.Tremor;
import tremor.hollow.parts.HollowPart;

/**
 * The events of one level of the hollow (the pool, {@link EventPool}): drawn and laid along the level's ways once its
 * blocks are written ({@link #lay}), each by its own class; ticked while the level runs, told the player's noise,
 * asked about the hearts and the rock they hold, taken away when it ends. Their seconds are laid into the level's
 * clock. Server thread.
 */
public final class HollowEvents {
    /** The events the next level lays instead of drawing (a test's), in order; null: drawn. */
    private static List<EventKind> forced;

    private final List<Placed> placed = new ArrayList<>();
    private String drawn = "none";
    /** The level's ways and their hearts, as laid along (a test's walk through goes along them). */
    private List<List<BlockPos>> ways = List.of();
    private List<BlockPos> hearts = List.of();
    /** What the events' ticks cost the server: in all, at most in one tick, and the ticks counted. */
    private long tickNanos, worstNanos, ticks;
    /** One event's tick longer than this is told in the log, by name (5 ms: a tenth of a tick). */
    private static final long SLOW_NANOS = 5_000_000;

    /**
     * {@code /tremor hollow events}: what the player's level laid; {@code events force <kind,...>|draw}: the next
     * levels lay these, in order, wherever they find a place (a test's), or are drawn again; {@code events go <n>
     * <sense|answer> [back]}: stands the player that many steps of its way before the event's sense or answer, facing
     * it; {@code events face <n> <sense|answer>}: turns them where they stand to face it; {@code events boils
     * <2..4>|draw}: the next plugs of event 1 are held by that many boils (a test's), or drawn again; {@code events
     * twins <apart|wall|round|tunnel|draw>}: the next twins are laid that way first (a test's), or by the seed again;
     * {@code events tentacles <2..4>|draw}: the next tentacles open with that many cut (a test's), or as found again;
     * {@code events tentacles strands <4..8>}: hang at least so many; {@code events tentacles section <1|2|3|step|any>}:
     * only in a section so many wide or with a step across its floor (several joined by +: any of them; the places
     * passed by are counted by their kind in the log); {@code events tear <n> <low|high>}: event n's
     * strands all torn but the lowest (to jump over) or the highest (to crouch under), points {@code from}, {@code to};
     * {@code events mend <n>}: event n's parts whole again, as laid (a film's next take of the same); {@code events slide
     * <n> <point>}: glides the player from where they stand to the point itself at a walk's pace (a film's step aside).
     */
    public static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> command() {
        var force = net.minecraft.commands.Commands.argument("kinds",
                com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(ctx -> {
            String asked = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "kinds").trim();
            if (asked.equals("draw")) {
                force(null);
                return say(ctx, "The events are drawn again");
            }
            List<EventKind> kinds = new ArrayList<>();
            for (String name : asked.split("[ ,]+")) {
                try {
                    kinds.add(EventKind.valueOf(name.toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException e) {
                    return say(ctx, "No event " + name + " (" + java.util.Arrays.stream(EventKind.values())
                            .map(EventKind::id).toList() + ")");
                }
            }
            force(kinds);
            return say(ctx, "The next hollows lay " + kinds.stream().map(EventKind::id).toList());
        });
        var n = com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 20);
        var name = com.mojang.brigadier.arguments.StringArgumentType.word();
        var go = net.minecraft.commands.Commands.literal("go").then(net.minecraft.commands.Commands.argument("n", n)
                .then(net.minecraft.commands.Commands.argument("point", name).executes(ctx -> say(ctx, go(ctx, 3)))
                        .then(net.minecraft.commands.Commands.argument("back",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(-20, 40))
                                .executes(ctx -> say(ctx, go(ctx, com.mojang.brigadier.arguments.IntegerArgumentType
                                        .getInteger(ctx, "back")))))));
        var face = net.minecraft.commands.Commands.literal("face").then(net.minecraft.commands.Commands.argument("n", n)
                .then(net.minecraft.commands.Commands.argument("point", name).executes(ctx -> say(ctx, turn(ctx, 180)))
                        // Test only (autotest/noplace-hollow.txt): the floor's top right under the point, where a use puts a block.
                        .then(net.minecraft.commands.Commands.literal("floor").executes(ctx -> say(ctx, turn(ctx, -1))))
                        .then(net.minecraft.commands.Commands.argument("most",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 180))
                                .executes(ctx -> say(ctx, turn(ctx, com.mojang.brigadier.arguments.IntegerArgumentType
                                        .getInteger(ctx, "most")))))));
        return net.minecraft.commands.Commands.literal("events").executes(ctx -> {
            HollowEvents events = of(ctx.getSource().getPlayerOrException());
            return say(ctx, events == null ? "No level here" : events.describe());
        }).then(net.minecraft.commands.Commands.literal("force").then(force)).then(go).then(face)
                .then(net.minecraft.commands.Commands.literal("boils")
                        .then(net.minecraft.commands.Commands.argument("count",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(Overgrown.FEWEST, Overgrown.MOST))
                                .executes(ctx -> {
                                    Overgrown.forcedBoils = com.mojang.brigadier.arguments.IntegerArgumentType
                                            .getInteger(ctx, "count");
                                    return say(ctx, "The next plugs are held by " + Overgrown.forcedBoils + " boils");
                                }))
                        .then(net.minecraft.commands.Commands.literal("draw").executes(ctx -> {
                            Overgrown.forcedBoils = null;
                            return say(ctx, "The boils are drawn again");
                        })))
                .then(net.minecraft.commands.Commands.literal("slide").then(net.minecraft.commands.Commands.argument("n", n)
                        .then(net.minecraft.commands.Commands.argument("point", name).executes(ctx -> {
                            Object[] aim = aim(ctx);
                            if (aim.length == 1) {
                                return say(ctx, (String) aim[0]);
                            }
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            GLIDES.put(player.getUUID(), new Glide(List.of(player.position(), (Vec3) aim[1]), new double[]{0}));
                            return say(ctx, "Sliding to the " + aim[2] + " of " + ((Placed) aim[0]).kind.id());
                        }))))
                .then(net.minecraft.commands.Commands.literal("mend").then(net.minecraft.commands.Commands.argument("n", n)
                        .executes(ctx -> {
                            HollowEvents events = of(ctx.getSource().getPlayerOrException());
                            int k = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "n");
                            if (events == null || k > events.placed.size()) {
                                return say(ctx, "No event " + k);
                            }
                            events.placed.get(k - 1).parts.forEach(HollowPart::mend);
                            return say(ctx, "Event " + k + " whole again, as laid");
                        })))
                .then(net.minecraft.commands.Commands.literal("tentacles")
                        .then(net.minecraft.commands.Commands.argument("cuts",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(TentacleRules.CUTS_FEWEST,
                                                TentacleRules.CUTS_MOST))
                                .executes(ctx -> {
                                    TentacleRules.forcedCuts = com.mojang.brigadier.arguments.IntegerArgumentType
                                            .getInteger(ctx, "cuts");
                                    return say(ctx, "The next tentacles open with " + TentacleRules.forcedCuts + " cut");
                                }))
                        .then(net.minecraft.commands.Commands.literal("draw").executes(ctx -> {
                            TentacleRules.forcedCuts = null;
                            TentacleRules.forcedLeast = null;
                            Tentacles.asked = null;
                            return say(ctx, "The tentacles are laid as found again");
                        }))
                        .then(net.minecraft.commands.Commands.literal("strands")
                                .then(net.minecraft.commands.Commands.argument("count",
                                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(TentacleRules.FEWEST,
                                                        TentacleRules.MOST))
                                        .executes(ctx -> {
                                            TentacleRules.forcedLeast = com.mojang.brigadier.arguments.IntegerArgumentType
                                                    .getInteger(ctx, "count");
                                            return say(ctx, "The next tentacles hang " + TentacleRules.forcedLeast + " strands at the fewest");
                                        })))
                        .then(net.minecraft.commands.Commands.literal("section")
                                .then(net.minecraft.commands.Commands.argument("kind", name).executes(ctx -> {
                                    String kind = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "kind");
                                    Tentacles.asked = kind.equals("any") ? null : kind;
                                    return say(ctx, "The next tentacles hang in " + (Tentacles.asked == null ? "any section"
                                            : "a section " + kind + " (1, 2, 3 wide or step, joined by +)"));
                                }))))
                .then(net.minecraft.commands.Commands.literal("tear").then(net.minecraft.commands.Commands.argument("n", n)
                        .then(net.minecraft.commands.Commands.argument("which", name).executes(ctx -> {
                            HollowEvents events = of(ctx.getSource().getPlayerOrException());
                            int k = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "n");
                            String which = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "which");
                            if (events == null || k > events.placed.size() || !(events.placed.get(k - 1) instanceof Tentacles t)) {
                                return say(ctx, "No tentacles " + k);
                            }
                            return say(ctx, t.keep(which.equals("high")));
                        }))))
                .then(net.minecraft.commands.Commands.literal("walkthrough").then(net.minecraft.commands.Commands
                        .argument("way", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 8))
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            HollowEvents events = of(player);
                            int w = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "way") - 1;
                            return say(ctx, events == null || w >= events.ways.size() ? "No way " + (w + 1)
                                    : Walkthrough.start(player, events, w + 1, events.ways.get(w), events.hearts.get(w)));
                        })))
                .then(net.minecraft.commands.Commands.literal("walkway").then(net.minecraft.commands.Commands.argument("n", n)
                        .executes(ctx -> say(ctx, walkWay(ctx)))))
                .then(net.minecraft.commands.Commands.literal("glideto").then(net.minecraft.commands.Commands.argument("n", n)
                        .then(net.minecraft.commands.Commands.argument("point", name)
                                .then(net.minecraft.commands.Commands.argument("back",
                                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(-20, 20))
                                        .executes(ctx -> say(ctx, glideTo(ctx)))))))
                .then(net.minecraft.commands.Commands.literal("glide").then(net.minecraft.commands.Commands.argument("n", n)
                        .then(net.minecraft.commands.Commands.argument("from",
                                        com.mojang.brigadier.arguments.IntegerArgumentType.integer(-200, 200))
                                .then(net.minecraft.commands.Commands.argument("to",
                                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(-200, 200))
                                        .executes(ctx -> say(ctx, glide(ctx)))))));
    }

    private static int say(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx,
                           String text) {
        ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(text), false);
        return 1;
    }

    /** The ear whose block is {@code pos} among the events {@code player} is in (null: none). */
    static Ear earAt(ServerPlayer player, net.minecraft.core.BlockPos pos) {
        HollowEvents events = of(player);
        if (events != null) {
            for (Placed event : events.placed) {
                Ear ear = event.ear();
                if (ear != null && ear.block.equals(pos)) {
                    return ear;
                }
            }
        }
        return null;
    }

    private static HollowEvents of(ServerPlayer player) {
        tremor.hollow.HollowEvent event = tremor.hollow.HollowManager.event(player);
        return event == null ? null : tremor.hollow.level.HollowLevels.events(event);
    }

    /** The event the command names and the point of it, or a reason there is none. */
    private static Object[] aim(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        HollowEvents events = of(ctx.getSource().getPlayerOrException());
        int n = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "n");
        String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "point");
        if (events == null || n > events.placed.size()) {
            return new Object[]{"No event " + n + (events == null ? " (no level here)" : " (" + events.placed.size()
                    + " laid)")};
        }
        Placed event = events.placed.get(n - 1);
        Vec3 at = event.point(name);
        return at == null ? new Object[]{"Event " + n + " (" + event.kind.id() + ") has no point " + name + " (sense, answer, "
                + event.points.keySet() + ")"} : new Object[]{event, at, name};
    }

    /**
     * {@code events go <n> <point> [back]}: stands the player {@code back} steps of the event's way before the step of
     * its sense ({@code sense}) or of its answer (any other point), facing the point.
     */
    private static String go(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx,
                             int back) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        Object[] aim = aim(ctx);
        if (aim.length == 1) {
            return (String) aim[0];
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Placed event = (Placed) aim[0];
        Vec3 at = (Vec3) aim[1];
        int step = Math.max(0, Math.min(event.path.size() - 1, event.stepOf((String) aim[2]) - back));
        BlockPos stand = event.path.get(step);
        double x = stand.getX() + 0.5, y = stand.getY(), z = stand.getZ() + 0.5;
        double dx = at.x - x, dy = at.y - y - player.getEyeHeight(), dz = at.z - z;
        player.teleportTo(player.serverLevel(), x, y, z, (float) Math.toDegrees(Math.atan2(-dx, dz)),
                (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz))));
        return String.format(Locale.ROOT, "At %s, %.1f blocks from the %s of %s", Placed.text(stand),
                Math.sqrt(at.distanceToSqr(x, y + player.getEyeHeight(), z)), aim[2], event.kind.id());
    }

    /** {@code events face <n> <point> [most]}: turns toward it by {@code most} degrees at the most (a film's turn of the head). */
    private static String turn(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx,
                               int most) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        Object[] aim = aim(ctx);
        if (aim.length == 1) {
            return (String) aim[0];
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Vec3 at = (Vec3) aim[1], eye = player.getEyePosition();
        if (most < 0) { // the floor under the point
            BlockPos.MutableBlockPos down = BlockPos.containing(at).mutable();
            for (int k = 0; k < 8 && player.level().getBlockState(down).getCollisionShape(player.level(), down).isEmpty(); k++) {
                down.move(0, -1, 0);
            }
            at = new Vec3(at.x, down.getY() + 1.0, at.z);
            most = 180;
        }
        double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z;
        float yaw = net.minecraft.util.Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-dx, dz)) - player.getYRot());
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.hypot(dx, dz))) - player.getXRot();
        player.teleportTo(player.serverLevel(), player.getX(), player.getY(), player.getZ(),
                player.getYRot() + Math.max(-most, Math.min(most, yaw)),
                player.getXRot() + Math.max(-most, Math.min(most, pitch)));
        return "Facing the " + aim[2] + " of " + ((Placed) aim[0]).kind.id();
    }

    /**
     * {@code events glide <n> <from> <to>}: moves the player along the event's way from step {@code from} to step
     * {@code to} of it (counted from the step of its sense; negative: before it), at a walk's pace, a little each tick,
     * facing on along the way: a film's walk on a way that winds and steps, where a walk by the keys toward a point ran
     * into the walls (runs 20261127-173745 and on); at its end the player is told "Glide done" (a script waits on it).
     * Test only.
     */
    private static String glide(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvents events = of(player);
        int n = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "n");
        if (events == null || n > events.placed.size()) {
            return "No event " + n;
        }
        Placed event = events.placed.get(n - 1);
        int from = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "from") + event.senseStep;
        int to = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "to") + event.senseStep;
        List<Vec3> points = new ArrayList<>();
        for (int i = from; from <= to ? i <= to : i >= to; i += from <= to ? 1 : -1) {
            if (i >= 0 && i < event.path.size()) {
                points.add(Vec3.atBottomCenterOf(event.path.get(i)));
            }
        }
        if (points.size() < 2) {
            return "No way to glide along";
        }
        GLIDES.put(player.getUUID(), new Glide(points, new double[]{0}));
        return "Gliding " + (points.size() - 1) + " steps along event " + n;
    }

    /**
     * {@code events glideto <n> <point> <back>}: glides the player along the event's way from the step nearest them to
     * {@code back} steps before the step of the point (past it if negative). Test only.
     */
    private static String glideTo(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        Object[] aim = aim(ctx);
        if (aim.length == 1) {
            return (String) aim[0];
        }
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Placed event = (Placed) aim[0];
        int from = 0;
        for (int i = 0; i < event.path.size(); i++) {
            if (event.path.get(i).distToCenterSqr(player.position()) < event.path.get(from).distToCenterSqr(player.position())) {
                from = i;
            }
        }
        int to = Math.max(0, Math.min(event.path.size() - 1, event.stepOf((String) aim[2])
                - com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "back")));
        List<Vec3> points = new ArrayList<>();
        points.add(player.position());
        for (int i = from; from <= to ? i <= to : i >= to; i += from <= to ? 1 : -1) {
            points.add(Vec3.atBottomCenterOf(event.path.get(i)));
        }
        GLIDES.put(player.getUUID(), new Glide(points, new double[]{0}));
        return "Gliding from step " + from + " to step " + to + " of event " + aim[2];
    }

    /**
     * {@code events walkway <n>}: glides the player at a walk's pace from the step of the event's way nearest them back
     * to its answer's step (the mouth of a dug way) and on along the dug way to where its piece is struck (the twins'
     * way round: does a walk reach the twin within the count). Test only.
     */
    private static String walkWay(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        HollowEvents events = of(player);
        int n = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "n");
        if (events == null || n > events.placed.size() || events.placed.get(n - 1).walk.isEmpty()) {
            return "No dug way to walk for event " + n;
        }
        Placed event = events.placed.get(n - 1);
        int from = 0;
        for (int i = 0; i < event.path.size(); i++) {
            if (event.path.get(i).distToCenterSqr(player.position()) < event.path.get(from).distToCenterSqr(player.position())) {
                from = i;
            }
        }
        List<Vec3> points = new ArrayList<>();
        points.add(player.position());
        for (int i = from; from <= event.answerStep ? i <= event.answerStep : i >= event.answerStep;
             i += from <= event.answerStep ? 1 : -1) {
            points.add(Vec3.atBottomCenterOf(event.path.get(i)));
        }
        points.addAll(event.walk);
        double length = 0;
        for (int i = 0; i + 1 < points.size(); i++) {
            length += points.get(i).distanceTo(points.get(i + 1));
        }
        GLIDES.put(player.getUUID(), new Glide(points, new double[]{0}));
        return String.format(Locale.ROOT, "Walking %.1f blocks (%d ticks at a walk) to where event %d's piece is struck",
                length, (int) Math.ceil(length / GLIDE_PACE), n);
    }

    /** A film's glide along a way: its points, and how far along them it has come (blocks). */
    private record Glide(List<Vec3> points, double[] done) {
    }

    private static final java.util.Map<java.util.UUID, Glide> GLIDES = new java.util.HashMap<>();

    /** Whether a test moves {@code player} now (a film's glide, a walk through): the strands across the way let them be. */
    static boolean driven(ServerPlayer player) {
        return GLIDES.containsKey(player.getUUID()) || Walkthrough.walking(player);
    }
    /** A glide goes this far a tick (blocks): a walk. */
    private static final double GLIDE_PACE = 0.21;

    /** One tick of {@code player}'s glide, if any. */
    private static void glide(ServerPlayer player) {
        Glide glide = GLIDES.get(player.getUUID());
        if (glide == null) {
            return;
        }
        glide.done()[0] += GLIDE_PACE;
        double left = glide.done()[0];
        List<Vec3> points = glide.points();
        for (int i = 0; i + 1 < points.size(); i++) {
            Vec3 a = points.get(i), b = points.get(i + 1);
            double length = a.distanceTo(b);
            if (left <= length || i + 2 == points.size()) {
                Vec3 at = a.add(b.subtract(a).scale(Math.min(1, left / Math.max(1e-6, length))));
                Vec3 ahead = points.get(Math.min(points.size() - 1, i + 2));
                double dx = ahead.x - at.x, dz = ahead.z - at.z;
                float yaw = dx * dx + dz * dz < 1e-6 ? player.getYRot() : (float) Math.toDegrees(Math.atan2(-dx, dz));
                // The head turns toward where the way goes, a little each tick.
                float turn = net.minecraft.util.Mth.wrapDegrees(yaw - player.getYRot());
                player.teleportTo(player.serverLevel(), at.x, at.y, at.z, player.getYRot() + Math.max(-12, Math.min(12, turn)),
                        player.getXRot());
                if (left >= length && i + 2 == points.size()) {
                    GLIDES.remove(player.getUUID());
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal("Glide done"));
                }
                return;
            }
            left -= length;
        }
        GLIDES.remove(player.getUUID());
    }

    /** {@code /tremor hollow events force}: the next levels lay these (null: back to the draw). */
    public static void force(List<EventKind> kinds) {
        forced = kinds;
    }

    public static List<EventKind> forced() {
        return forced;
    }

    /**
     * Draws the events of a level and lays them: {@code paths} its ways (cell keys from each mouth to its heart, in the
     * order of {@code hearts}), {@code start} where the player comes in, {@code open} the cells it keeps open (an
     * event's own open cells join them), {@code marks} the player's, {@code carries} whether the player has anything
     * on them; {@code addHeart} makes a block a heart of the level more (a twin), {@code reviveHeart} brings a broken
     * one back (a twin grown back).
     */
    public void lay(ServerLevel level, List<List<Long>> paths, BlockPos start, List<BlockPos> hearts, LongSet open,
                    int marks, boolean nightmare, boolean carries, long seed, Consumer<BlockPos> addHeart,
                    Consumer<BlockPos> reviveHeart) {
        List<List<BlockPos>> ways = new ArrayList<>();
        for (List<Long> path : paths) {
            ways.add(path.stream().map(BlockPos::of).toList());
        }
        Ways along = new Ways(level, ways, List.copyOf(hearts), start, open, seed, nightmare);
        this.ways = ways;
        this.hearts = List.copyOf(hearts);
        // The trap may be turned off on the server (hollow.trap).
        List<EventKind> pool = tremor.config.TremorConfig.COMMON.hollow.trap.get() ? EventPool.POOL
                : EventPool.POOL.stream().filter(kind -> kind != EventKind.TRAP).toList();
        List<EventKind> order = forced != null ? forced : EventPool.order(pool, nightmare, carries, seed);
        int count = forced != null ? forced.size() : EventPool.count(marks, hearts.size());
        boolean[] heartTaken = new boolean[ways.size()];
        long began = System.nanoTime();
        List<EventKind> laid = EventPool.pick(count, order, kind -> {
            for (int k = 0; k < ways.size(); k++) {
                int w = (placed.size() + k) % ways.size(); // round the ways: one event to each in turn
                if (kind.atHeart && heartTaken[w]) {
                    continue;
                }
                Placed event = lay(kind, along, w, addHeart);
                if (event instanceof Twins twins) {
                    twins.revive(reviveHeart);
                }
                if (event != null) {
                    along.misses.clear();
                    heartTaken[w] |= kind.atHeart;
                    placed.add(event);
                    Tremor.LOGGER.info("Hollow events: {} laid on way {}: {}", kind.id(), w, event.where);
                    return true;
                }
            }
            Tremor.LOGGER.info("Hollow events: no place for {} on any of {} ways (turned down: {})", kind.id(),
                    ways.size(), along.misses);
            along.misses.clear();
            return false;
        });
        drawn = String.format(Locale.ROOT, "%d asked (%d marks, %d hearts%s%s), laid %s of %s in %.1f ms", count, marks,
                hearts.size(), nightmare ? ", nightmare" : "", forced != null ? ", forced" : carries ? "" : ", empty pockets",
                laid.stream().map(EventKind::id).toList(), order.stream().map(EventKind::id).toList(),
                (System.nanoTime() - began) / 1e6);
        Tremor.LOGGER.info("Hollow events: {}", drawn);
    }

    /** Lays one event of {@code kind} on way {@code w}, or null if it finds no place there. */
    private static Placed lay(EventKind kind, Ways ways, int w, Consumer<BlockPos> addHeart) {
        return switch (kind) {
            case OVERGROWN -> Overgrown.lay(ways, w);
            case SEAM -> Seam.lay(ways, w);
            case SEAM_ACROSS -> Seam.across(ways, w);
            case PLATE -> Trap.tied(ways, w);
            case THROAT -> Throat.lay(ways, w);
            case KNOT -> Knot.lay(ways, w);
            case TEETH -> Teeth.lay(ways, w);
            case GRIP -> HeartGrip.lay(ways, w);
            case TWINS -> Twins.lay(ways, w, addHeart);
            case TRAP -> Trap.lay(ways, w);
            case TENTACLES -> Tentacles.lay(ways, w);
        };
    }

    /** Whether the heart at {@code pos} of {@code level} is held by tentacles (either side; event 6). */
    public static boolean heartHeld(net.minecraft.world.level.Level level, BlockPos pos) {
        return tremor.hollow.HollowDimension.is(level) && HeartGrip.held(level, pos);
    }

    /** The seconds the events laid add to the clock. */
    public double seconds() {
        return placed.stream().mapToDouble(Placed::seconds).sum();
    }

    public void tick(ServerLevel level, ServerPlayer player, long now) {
        glide(player);
        Walkthrough.tick(level, player);
        long began = System.nanoTime(), last = began;
        for (Placed event : placed) {
            event.tick(level, player, now);
            long at = System.nanoTime();
            event.worstNanos = Math.max(event.worstNanos, at - last);
            if (at - last > SLOW_NANOS) {
                Tremor.LOGGER.info("Hollow events: {} took {} ms of one tick", event.kind.id(),
                        String.format(Locale.ROOT, "%.1f", (at - last) / 1e6));
            }
            last = at;
        }
        long spent = last - began;
        tickNanos += spent;
        worstNanos = Math.max(worstNanos, spent);
        ticks++;
    }

    public void noise(ServerLevel level, Vec3 at, double loudness, long now) {
        for (Placed event : placed) {
            event.noise(level, at, loudness, now);
        }
    }

    /** The events laid, in the order laid. */
    List<Placed> placed() {
        return placed;
    }

    /** Whether the hollow's moving walls must leave the block at {@code pos} be (an event's part lies on it). */
    public boolean holds(BlockPos pos) {
        long key = pos.asLong();
        for (Placed event : placed) {
            if (event.held.contains(key)) {
                return true;
            }
        }
        return false;
    }

    /** The heart at {@code pos} was broken: whether the time it gives is held back for now (a twin's first). */
    public boolean heartBroken(ServerLevel level, BlockPos pos, long now) {
        boolean held = false;
        for (Placed event : placed) {
            held |= event.heartBroken(level, pos, now);
        }
        return held;
    }

    public void end(ServerLevel level) {
        placed.forEach(event -> event.end(level));
        placed.clear();
    }

    public String describe() {
        StringBuilder text = new StringBuilder("events: " + drawn + String.format(Locale.ROOT,
                "; their ticks %.4f ms on average, %.3f ms at most over %d", ticks == 0 ? 0 : tickNanos / 1e6 / ticks,
                worstNanos / 1e6, ticks));
        for (int i = 0; i < placed.size(); i++) {
            Placed event = placed.get(i);
            text.append("\n  ").append(i + 1).append(". ").append(event.describe()).append(String.format(Locale.ROOT,
                    " [way %d, steps %d to %d of %d; its tick %.3f ms at most]", ways.indexOf(event.path) + 1,
                    event.senseStep, event.answerStep, event.path.size(), event.worstNanos / 1e6));
        }
        return text.toString();
    }
}
