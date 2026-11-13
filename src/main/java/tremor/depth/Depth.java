package tremor.depth;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.core.depth.DepthChase;
import tremor.core.depth.DepthMotion;
import tremor.core.depth.DepthOil;
import tremor.core.depth.DepthRoute;
import tremor.core.depth.DepthShelter;
import tremor.core.depth.DepthTunnels;
import tremor.core.depth.DepthWall;
import tremor.network.TremorBlackoutPayload;
import tremor.network.TremorDepthPayload;
import tremor.network.TremorOilPayload;

/**
 * The Depth, a prototype of the first frame of 1.5.0's second act, for one player at a time, entered by a debug command
 * (or from the end of the wasteland) and kept only in memory: water with no bottom and no sky, the player's lantern
 * finding nothing; then a creature too vast to see whole comes out of the dark beside them, slides, opens an eye on
 * them, and goes. The client plays the scene from the time it started ({@link TremorDepthPayload},
 * {@link tremor.core.depth.DepthMotion}); here the player is moved there and back under black, kept breathing, and
 * carries the lantern: a few waterlogged light blocks along the way they look, moved as the view moves.
 */
public final class Depth {
    public static final ResourceKey<Level> KEY =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth"));

    /** Where the player arrives: 40 blocks under the surface, 159 over the floor; the creature comes on the +z side. */
    public static final double ARRIVE_X = 0.5, ARRIVE_Y = 160, ARRIVE_Z = 0.5;
    static final int FADE_IN_TICKS = 20;
    /** Dark after the move, for the chunks around to arrive. */
    static final int ARRIVE_TICKS = 30;
    static final int FADE_OUT_TICKS = 20;
    /** The lantern: how far along the view each light sits (blocks) and how bright it is, the brightest nearest. */
    static final double[] BEAM_AT = {2, 5, 8, 11};
    static final int[] BEAM_LEVEL = {15, 14, 13, 12};
    /**
     * The ultraviolet beam's lights: dimmer than the ordinary beam, but enough to see the oil flinch and its ink go
     * where it falls; the client turns this light violet in the light map ({@code DepthClient}).
     */
    static final int[] UV_LEVEL = {12, 11, 10, 9};
    /** How far along the view the ultraviolet pushes the oil (the beam's cone is {@code DepthSight}'s, as in the tests). */
    static final double UV_REACH = tremor.core.depth.DepthSight.REACH;
    /** Just past its reach the beam still holds the oil where it is (it can push it no further), so it does not
     * waver and come on at the very edge of the light. */
    static final double UV_EDGE = tremor.core.depth.DepthSight.EDGE;
    static final int BEAM_TICKS = 2;

    enum Phase { ENTERING, INSIDE, ENDING }

    private static Event event;
    /** True while this class moves its player across dimensions, so that the move does not end the event. */
    private static boolean moving;
    private static int visibility = 48, skin = TremorDepthPayload.EATEN;
    /**
     * Whether the next scene goes on into play (the default): the player breathes only until the route begins, then
     * vanilla's air runs down as always. {@code scene} on the command keeps the first frame alone, breathing to its
     * end, for the older films.
     */
    private static boolean nextPlay = true;
    /** The next run's route seed, if one was asked for ({@code /tremor depth seed}); otherwise a new one every run. */
    private static Long nextSeed;
    /**
     * Whether the client swims the player through the tunnels itself ({@code /tremor depth pilot}): a film's tool, so
     * that a scripted swim follows the winding way and breathes at the pockets as a player who breathes only what is
     * needed would.
     */
    private static boolean pilot;
    /** Whether the pilot plays a slow player ({@code /tremor depth pilot slow}): for the proof that the act can be lost. */
    private static boolean slowPilot;
    /** Whether the oil fluoresces faintly under the ultraviolet ({@code /tremor depth glow on|off}), for the owner to
     * compare. */
    private static boolean glow = true;
    /** Whether the next run starts at the wall's hole, the first frame and the route skipped ({@code tunnels}). */
    private static boolean nextDirect;
    /** The eye's width ({@code /tremor depth eye <width>}, the old eye's, kept for the older films) and way ({@code /tremor depth eye black}, the one left). */
    private static double eyeWidth = tremor.core.depth.DepthBody.EYE_WIDTH;
    private static int eyeLook;

    private static final class Event {
        final UUID player;
        final ResourceKey<Level> fromLevel;
        final Vec3 fromPos;
        final boolean play;
        /** The route of this run, laid out from the arrival. */
        final long seed;
        final DepthRoute route;
        /** Game time the creature set off after the player along the route; -1: not yet. */
        long chase = -1;
        /** What the player is told when brought back at the end of a run in play. */
        String said;
        Phase phase = Phase.ENTERING;
        int ticks;
        long start = -1;
        String part = "";
        /** In play, past the first frame: the route has begun and the air is real. */
        boolean playing;
        /** Every block this run built in the water (shelters, the wall), to be water again at its end. */
        final java.util.List<BlockPos> built = new java.util.ArrayList<>();
        /** Lights this run built that the lantern must never take (the hole's). */
        final java.util.Set<BlockPos> keep = new java.util.HashSet<>();
        /** Each shelter's blocks by its number on the route, outside last. */
        final Map<Integer, java.util.List<BlockPos>> shelters = new HashMap<>();
        /** The lantern's lights now, by place, and their levels. */
        final Map<BlockPos, Integer> lights = new HashMap<>();
        /** Those of the lantern's lights that stand in air (dry, like a pocket's own, so told apart by place). */
        final java.util.Set<BlockPos> airLights = new java.util.HashSet<>();
        /** Started at the wall's hole ({@code /tremor depth tunnels}): no first frame, no route behind. */
        final boolean direct;
        /** The tunnels behind the hole (made when first wanted), the way into the hole, and the hole's mouth. */
        private DepthTunnels tunnels;
        final int[] facing;
        final BlockPos mouth;
        /** Game time the player swam into the hole; -1: not yet. */
        long inTunnels = -1;
        /** The oil creature, once it has set off from the hole. */
        DepthOil oil;
        /** The hunt's rules (the pursuer's pace and lurking, the oils barring crossings), from the hole on. */
        tremor.core.depth.DepthOilHunt hunt;
        /** The cell of the oil the ultraviolet sears now (a bar's front, or the pursuer's head), packed; or none. */
        long searAt = Long.MIN_VALUE;
        /** Seconds the pursuer has lurked under the pocket the player is in, for its ink creeping on. */
        double lurkFor;
        /** Whether the lantern is on ultraviolet, what is left of its charge (0..1), and whether it holds the oil now. */
        boolean uv, held;
        /** Whether the attack key is held with the lamp (the client says so), which the ultraviolet shines for. */
        boolean uvKey;
        /** The barring oils whose first lighting has been logged (for the proof), by their index in the hunt's list. */
        long barLogged;
        /** The lamps floating in the water, let go (the plain one given so on arrival, or either dropped). */
        final java.util.List<net.minecraft.world.entity.item.ItemEntity> floating = new java.util.ArrayList<>();
        /** This run's mark on its lamps let go, so that one met again after the run (in a chunk saved meanwhile) is
         * known for a stale one. */
        final String runTag = "tremor_depth_run_" + UUID.randomUUID();
        double charge = 1;
        /** Whether the player is cranking the lamp's generator now (holding the use key with it). */
        boolean cranking;
        /** Whether the player has been told the ultraviolet's key (on first having the lamp) and the crank's (when the
         * charge first ran out): once each a run, in the action bar, by the keys' real bindings. */
        boolean uvHinted, crankHinted;
        /** This run's numbers by the world's difficulty when it began. */
        final tremor.core.depth.DepthAct act;
        /** Game time the player's head came out of the water in the cave and the tunnel's mouth began to fall in; -1:
         * not yet. The blocks that fall, each with the second it goes at. */
        long collapse = -1;
        boolean sealed;
        /** Game time the player's head came out in the cave, and they stood on its floor out of the pool; -1: not yet. */
        long out = -1, leftPool = -1, leftRoom = -1;
        /** Which pockets the player has left behind and the oil has reached (bits), for the report. */
        long leftPocket, oilPocket;
        final java.util.List<net.minecraft.world.entity.item.FallingBlockEntity> falling = new java.util.ArrayList<>();
        final java.util.List<BlockPos> falls = new java.util.ArrayList<>();
        final java.util.List<Double> fallAt = new java.util.ArrayList<>();
        /** The cells its body fills now, and what each held before the oil came. */
        final java.util.Set<BlockPos> body = new java.util.HashSet<>();
        /** Rock the oil's stain is coming to, and the game tick it goes black at (the client dabs it till then). */
        final Map<BlockPos, Long> stainDue = new HashMap<>();
        /** The stain spreading over a wall ({@code /tremor depth wall}), or null. */
        Wall wall;
        /** Rock a vein's trail runs over ahead of the oil (its veins as trails), and the game tick it was marked at. */
        final Map<BlockPos, Long> trails = new HashMap<>();
        final Map<BlockPos, BlockState> under = new HashMap<>();
        /** The ground the lamp room's rock was put over, to be put back when the run ends. */
        final Map<BlockPos, BlockState> ground = new HashMap<>();

        Event(ServerPlayer p, ResourceKey<Level> fromLevel, Vec3 fromPos) {
            player = p.getUUID();
            this.fromLevel = fromLevel;
            this.fromPos = fromPos;
            this.play = nextPlay;
            this.seed = nextSeed != null ? nextSeed : new java.util.Random().nextLong();
            nextSeed = null;
            this.route = DepthRoute.of(seed, ARRIVE_X, ARRIVE_Y, ARRIVE_Z);
            this.direct = nextDirect;
            nextDirect = false;
            this.facing = DepthWall.facing(route);
            int h = route.hole();
            this.mouth = BlockPos.containing(route.x(h), route.y(h), route.z(h));
            this.act = tremor.core.depth.DepthAct.of(p.level().getDifficulty().getId());
        }

        DepthTunnels tunnels() {
            if (tunnels == null) {
                tunnels = DepthTunnels.of(seed);
            }
            return tunnels;
        }

        /** The block of the tunnels' cell {@code (a, b, k)}. */
        BlockPos cell(int a, int b, int k) {
            int[] o = DepthTunnels.toWorld(facing, a, b, k);
            return mouth.offset(o[0], o[1], o[2]);
        }

        BlockPos cell(long key) {
            return cell(DepthTunnels.a(key), DepthTunnels.b(key), DepthTunnels.k(key));
        }

        /** The world point of a point in cells. */
        Vec3 world(double[] c) {
            double[] w = DepthTunnels.worldPoint(facing, c[0], c[1], c[2]);
            return new Vec3(mouth.getX() + w[0], mouth.getY() + w[1], mouth.getZ() + w[2]);
        }

        /** The point in cells of a world point. */
        double[] cells(Vec3 p) {
            return DepthTunnels.cellPoint(facing, p.x - mouth.getX(), p.y - mouth.getY(), p.z - mouth.getZ());
        }
    }

    private Depth() {
    }

    public static boolean is(Level level) {
        return level.dimension() == KEY;
    }

    // ---- commands ----

    /** {@code /tremor depth enter [visibility] [flesh|eaten] | leave | status | look <visibility> [skin] | at <seconds>} */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("depth")
                .then(Commands.literal("enter").executes(ctx -> enter(ctx, true)).then(settings(Depth::enterCommand, true)))
                .then(Commands.literal("look").then(settings(Depth::lookCommand, false)))
                .then(Commands.literal("at").then(Commands.argument("seconds", DoubleArgumentType.doubleArg(0, 200))
                        .executes(Depth::atCommand)))
                .then(eyeLooks(Commands.literal("eye").then(Commands.argument("width", DoubleArgumentType.doubleArg(4, 32))
                        .executes(Depth::eyeCommand))))
                .then(Commands.literal("chase").then(Commands.argument("seconds", DoubleArgumentType.doubleArg(0, 600))
                        .executes(Depth::chaseCommand)))
                .then(Commands.literal("seed").then(Commands.argument("seed", LongArgumentType.longArg())
                        .executes(Depth::seedCommand)))
                .then(Commands.literal("tunnels").executes(ctx -> tunnelsCommand(ctx, null))
                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                .executes(ctx -> tunnelsCommand(ctx, LongArgumentType.getLong(ctx, "seed")))))
                .then(Commands.literal("way").then(Commands.argument("index", IntegerArgumentType.integer(0, 400))
                        .executes(Depth::wayCommand)))
                .then(Commands.literal("uv").executes(Depth::uvCommand))
                .then(Commands.literal("breathe").then(Commands.argument("seconds", IntegerArgumentType.integer(1, 600))
                        .executes(ctx -> {
                            // A film's: water breathing without its icon or swirls, for a long wait in the tunnels.
                            ctx.getSource().getPlayerOrException().addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING,
                                    IntegerArgumentType.getInteger(ctx, "seconds") * 20, 0, false, false, false));
                            return 1;
                        })))
                .then(Commands.literal("quiet")
                        .then(Commands.literal("on").executes(ctx -> {
                            quiet = true;
                            return 1;
                        }))
                        .then(Commands.literal("off").executes(ctx -> {
                            quiet = false;
                            return 1;
                        })))
                .then(Commands.literal("smooth")
                        .then(Commands.literal("on").executes(ctx -> lookFlag(ctx, TremorDepthPayload.VOXEL, false, "smooth skin on")))
                        .then(Commands.literal("off").executes(ctx -> lookFlag(ctx, TremorDepthPayload.VOXEL, true, "smooth skin off"))))
                .then(Commands.literal("glint")
                        .then(Commands.literal("on").executes(ctx -> lookFlag(ctx, TremorDepthPayload.GLINT, true, "glint on")))
                        .then(Commands.literal("off").executes(ctx -> lookFlag(ctx, TremorDepthPayload.GLINT, false, "glint off"))))
                .then(Commands.literal("specks")
                        .then(Commands.literal("on").executes(ctx -> lookFlag(ctx, TremorDepthPayload.SPECKS, true, "specks on")))
                        .then(Commands.literal("off").executes(ctx -> lookFlag(ctx, TremorDepthPayload.SPECKS, false, "specks off"))))
                .then(Commands.literal("glow")
                        .then(Commands.literal("on").executes(ctx -> glowCommand(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> glowCommand(ctx, false))))
                .then(Commands.literal("oil").then(Commands.literal("veins")
                        .then(Commands.literal("trail").executes(ctx -> veinsCommand(ctx, true)))
                        .then(Commands.literal("blocks").executes(ctx -> veinsCommand(ctx, false))))
                        .then(Commands.literal("fill")
                                .then(Commands.literal("loose").executes(ctx -> fillCommand(ctx, false)))
                                .then(Commands.literal("full").executes(ctx -> fillCommand(ctx, true)))))
                .then(Commands.literal("wall").executes(ctx -> wallCommand(ctx, false))
                        .then(Commands.literal("lantern").executes(ctx -> wallCommand(ctx, true))))
                .then(Commands.literal("pilot").executes(ctx -> {
                    pilot = !pilot;
                    slowPilot = false;
                    ctx.getSource().sendSuccess(() -> Component.literal("The Depth: pilot " + (pilot ? "on" : "off")), false);
                    return 1;
                }).then(Commands.literal("slow").executes(ctx -> {
                    pilot = true;
                    slowPilot = true;
                    ctx.getSource().sendSuccess(() -> Component.literal("The Depth: pilot on, slow"), false);
                    return 1;
                })))
                .then(Commands.literal("leave").executes(Depth::leaveCommand))
                .then(Commands.literal("status").executes(Depth::statusCommand));
    }

    private interface Run {
        int run(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException;
    }

    /**
     * {@code <visibility> [flesh|eaten]}, kept for the next scene too, then {@code run}; with {@code modes}, a last
     * {@code scene} may follow (the first frame alone, as the older films want it).
     */
    private static ArgumentBuilder<CommandSourceStack, ?> settings(Run run, boolean modes) {
        ArgumentBuilder<CommandSourceStack, ?> vis = Commands.argument("visibility", IntegerArgumentType.integer(8, 160))
                .executes(ctx -> settings(ctx, -1, run, true));
        for (int sk = 0; sk < TremorDepthPayload.SKIN_NAMES.length; sk++) {
            int s = sk;
            ArgumentBuilder<CommandSourceStack, ?> skinArg = Commands.literal(TremorDepthPayload.SKIN_NAMES[s])
                    .executes(ctx -> settings(ctx, s, run, true));
            if (modes) {
                skinArg.then(Commands.literal("scene").executes(ctx -> settings(ctx, s, run, false)));
            }
            vis.then(skinArg);
        }
        if (modes) {
            vis.then(Commands.literal("scene").executes(ctx -> settings(ctx, -1, run, false)));
        }
        return vis;
    }

    private static int settings(CommandContext<CommandSourceStack> ctx, int skinTo, Run run, boolean play)
            throws CommandSyntaxException {
        visibility = IntegerArgumentType.getInteger(ctx, "visibility");
        if (skinTo >= 0) {
            skin = skinTo;
        }
        nextPlay = play;
        return run.run(ctx);
    }

    private static int enterCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return enter(ctx, nextPlay);
    }

    private static int enter(CommandContext<CommandSourceStack> ctx, boolean play) throws CommandSyntaxException {
        nextPlay = play;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (event != null) {
            ctx.getSource().sendFailure(Component.literal("The Depth is already in use"));
            return 0;
        }
        if (player.server.getLevel(KEY) == null) {
            ctx.getSource().sendFailure(Component.literal("The Depth dimension is missing"));
            return 0;
        }
        event = new Event(player, player.level().dimension(), player.position());
        blackout(player, true, FADE_IN_TICKS);
        ctx.getSource().sendSuccess(() -> Component.literal("Into the Depth: visibility " + visibility + ", "
                + skinName() + (play ? ", play" : ", the scene alone")), false);
        return 1;
    }

    /**
     * Into the Depth from a screen already black (the end of the wasteland), the way back being where the player came
     * from before that: the move is now, the scene starts once the chunks around have come.
     */
    public static void enterFromDark(ServerPlayer player, ResourceKey<Level> fromLevel, Vec3 fromPos) {
        if (event != null || player.server.getLevel(KEY) == null) {
            return;
        }
        nextPlay = true;
        event = new Event(player, fromLevel, fromPos);
        event.ticks = FADE_IN_TICKS - 1;
    }

    private static int lookCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (event != null && event.player.equals(player.getUUID())) {
            send(event, player);
        }
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: visibility " + visibility + ", " + skinName()),
                false);
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> eyeLooks(LiteralArgumentBuilder<CommandSourceStack> eye) {
        for (int n = 0; n < tremor.core.depth.DepthLook.EYES.length; n++) {
            int look = n;
            eye.then(Commands.literal(tremor.core.depth.DepthLook.EYES[n]).executes(ctx -> {
                eyeLook = look;
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                if (event != null && event.player.equals(player.getUUID())) {
                    send(event, player);
                }
                ctx.getSource().sendSuccess(() -> Component.literal("The Depth: the eye "
                        + tremor.core.depth.DepthLook.EYES[look]), false);
                return 1;
            }));
        }
        return eye;
    }

    private static int eyeCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        eyeWidth = DoubleArgumentType.getDouble(ctx, "width");
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (event != null && event.player.equals(player.getUUID())) {
            send(event, player);
        }
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: the eye " + eyeWidth + " blocks wide"), false);
        return 1;
    }

    /** Sets the creature on its way as if it had set off {@code seconds} ago (a film's shortcut). */
    private static int chaseCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = event;
        if (e == null || !e.playing || e.phase != Phase.INSIDE || !e.player.equals(player.getUUID())) {
            ctx.getSource().sendFailure(Component.literal("Not on the Depth's route"));
            return 0;
        }
        e.chase = player.level().getGameTime() - Math.round(DoubleArgumentType.getDouble(ctx, "seconds") * 20);
        send(e, player);
        return 1;
    }

    /**
     * A run started at the wall's hole, for trying and filming the tunnels: the player arrives under black a few blocks
     * in front of the hole, the first frame and the route behind them skipped, the air real.
     */
    private static int tunnelsCommand(CommandContext<CommandSourceStack> ctx, Long seed) throws CommandSyntaxException {
        if (seed != null) {
            nextSeed = seed;
        }
        nextDirect = true;
        return enter(ctx, true);
    }

    /**
     * Puts the player in cell {@code index} of the tunnels' way, the view kept (a film's shortcut, made between its
     * sequences).
     */
    private static int wayCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = event;
        if (e == null || !e.play || e.phase != Phase.INSIDE || !e.player.equals(player.getUUID())) {
            ctx.getSource().sendFailure(Component.literal("Not in the Depth's play"));
            return 0;
        }
        java.util.List<int[]> way = e.tunnels().way();
        int[] c = way.get(Math.min(way.size() - 1, IntegerArgumentType.getInteger(ctx, "index")));
        Vec3 to = e.world(new double[]{c[0] + 0.5, c[1] + 0.2, c[2] + 0.5});
        player.teleportTo(player.serverLevel(), to.x, to.y, to.z, Set.of(), player.getYRot(), player.getXRot());
        player.setDeltaMovement(Vec3.ZERO);
        return 1;
    }

    /** Fixes the next run's route (a film's, so that its script knows where the shelters are). */
    private static int seedCommand(CommandContext<CommandSourceStack> ctx) {
        long seed = LongArgumentType.getLong(ctx, "seed");
        nextSeed = seed;
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: the next route from seed " + seed), false);
        return 1;
    }

    /** Moves the scene to {@code seconds} after its start (a film's shortcut). */
    private static int atCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = event;
        if (e == null || e.phase != Phase.INSIDE || !e.player.equals(player.getUUID())) {
            ctx.getSource().sendFailure(Component.literal("Not in the Depth's scene"));
            return 0;
        }
        double seconds = DoubleArgumentType.getDouble(ctx, "seconds");
        e.start = player.level().getGameTime() - Math.round(seconds * 20);
        send(e, player);
        return 1;
    }

    private static int leaveCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (event == null || !event.player.equals(player.getUUID())) {
            ctx.getSource().sendFailure(Component.literal("Not in the Depth"));
            return 0;
        }
        bringBack(player);
        blackout(player, false, FADE_OUT_TICKS);
        return 1;
    }

    private static int statusCommand(CommandContext<CommandSourceStack> ctx) {
        Event e = event;
        String text;
        if (e == null) {
            text = "Depth: no event; visibility " + visibility + ", " + skinName();
        } else {
            double t = e.start < 0 ? 0 : (ctx.getSource().getLevel().getGameTime() - e.start) / 20.0;
            Vec3 at = ctx.getSource().getPosition();
            text = String.format(java.util.Locale.ROOT, "Depth: %s, %s at %.1f s, visibility %d, %s, lantern %d lights, player at %.1f %.2f %.1f",
                    e.phase, part(e, t), t, visibility, skinName(), e.lights.size(), at.x, at.y, at.z);
            if (e.play) {
                StringBuilder route = new StringBuilder(String.format(java.util.Locale.ROOT, "; route %d, %.0f blocks:",
                        e.seed, e.route.length()));
                for (int i = 1; i < e.route.count(); i++) {
                    route.append(String.format(java.util.Locale.ROOT, " %.1f %.1f %.1f", e.route.x(i), e.route.y(i),
                            e.route.z(i)));
                }
                text += route;
                if (e.chase >= 0) {
                    double tc = (ctx.getSource().getLevel().getGameTime() - e.chase) / 20.0;
                    text += String.format(java.util.Locale.ROOT, "; the creature %.1f s on its way, its head %.1f blocks along",
                            tc, DepthChase.head(e.route, tc));
                }
                DepthTunnels tn = e.tunnels();
                text += String.format(java.util.Locale.ROOT, "; tunnels from the hole at %d %d %d facing %d %d: pockets %s,"
                                + " forks %s, loops %s",
                        e.mouth.getX(), e.mouth.getY(), e.mouth.getZ(), e.facing[0], e.facing[1],
                        java.util.Arrays.toString(tn.pockets()), java.util.Arrays.toString(tn.forks()),
                        tn.loops().stream().map(java.util.Arrays::toString).toList());
            }
        }
        String said = text;
        ctx.getSource().sendSuccess(() -> Component.literal(said), false);
        return 1;
    }

    /** The name of the part of the run at {@code t}: the first frame's, then in play the route's. */
    private static String part(Event e, double t) {
        if (!e.play || t < DepthMotion.END) {
            return DepthMotion.phase(t);
        }
        return e.chase < 0 ? "ROUTE" : "CHASE";
    }

    private static String skinName() {
        return TremorDepthPayload.SKIN_NAMES[skin];
    }

    // ---- the timeline ----

    public static void onServerTick(ServerTickEvent.Post tick) {
        Event e = event;
        if (e == null) {
            return;
        }
        MinecraftServer server = tick.getServer();
        ServerPlayer player = server.getPlayerList().getPlayer(e.player);
        ServerLevel level = server.getLevel(KEY);
        if (player == null || level == null) {
            event = null;
            return;
        }
        e.ticks++;
        holdFloating(e);
        switch (e.phase) {
            case ENTERING -> {
                if (e.ticks == FADE_IN_TICKS) {
                    moving = true;
                    try {
                        // The player's own view is kept: the mod never turns their head. A run at the hole puts them
                        // three blocks out from it, their eyes level with it.
                        Vec3 to = e.direct ? Vec3.atCenterOf(e.mouth).add(-3 * e.facing[0], -1.62, -3 * e.facing[1])
                                : new Vec3(ARRIVE_X, ARRIVE_Y, ARRIVE_Z);
                        player.teleportTo(level, to.x, to.y, to.z, Set.of(), player.getYRot(), player.getXRot());
                    } finally {
                        moving = false;
                    }
                    player.setDeltaMovement(Vec3.ZERO);
                    player.resetFallDistance();
                    breathe(player);
                    if (e.direct) {
                        // A run at the hole starts whole, whatever the last run left of the player.
                        player.setHealth(player.getMaxHealth());
                        player.getFoodData().setFoodLevel(20);
                    }
                    if (e.play) {
                        buildShelters(e, level);
                        buildWall(e, level);
                        buildTunnels(e, level);
                    }
                    floatLamp(e, player, level);
                    send(e, player);
                } else if (e.ticks == FADE_IN_TICKS + ARRIVE_TICKS) {
                    blackout(player, false, FADE_OUT_TICKS);
                    e.phase = Phase.INSIDE;
                    // A run at the hole begins where the first frame ends.
                    e.start = level.getGameTime() - (e.direct ? Math.round(DepthMotion.END * 20) : 0);
                    send(e, player);
                }
            }
            case INSIDE -> {
                double t = (level.getGameTime() - e.start) / 20.0;
                String part = part(e, t);
                if (!part.equals(e.part)) {
                    e.part = part;
                    // For the autotest's waitfor; hidden on a film shot with the HUD off.
                    status(player, part);
                    Tremor.LOGGER.info("depth: {} at {} s", part, String.format(java.util.Locale.ROOT, "%.1f", t));
                }
                if (e.ticks % 20 == 0 && !(e.play && t >= DepthMotion.END)) {
                    breathe(player);
                }
                if (e.ticks % BEAM_TICKS == 0) {
                    beam(e, player, level);
                }
                if (e.play && t >= DepthMotion.END && !e.playing) {
                    // The first frame is over: from here the air is vanilla's, running down under water as always.
                    e.playing = true;
                    player.removeEffect(MobEffects.WATER_BREATHING);
                }
                if (e.playing && e.phase == Phase.INSIDE) {
                    charge(e, player);
                    play(e, player, level);
                }
                if (e.playing && e.phase == Phase.INSIDE) {
                    sendOil(e, player);
                }
                if (e.wall != null && e.phase == Phase.INSIDE) {
                    wall(e, player, level);
                }
                if (t >= DepthMotion.END && !e.play) {
                    clearBeam(e, level);
                    e.phase = Phase.ENDING;
                    e.ticks = 0;
                    blackout(player, true, FADE_OUT_TICKS);
                }
            }
            case ENDING -> {
                if (player.containerMenu != player.inventoryMenu) {
                    player.closeContainer(); // no barrel opened in the black after a catch
                }
                if (e.playing) {
                    // The creature goes on eating while the screen goes black.
                    breakShelters(e, level);
                }
                if (e.ticks == FADE_OUT_TICKS + 2) {
                    String said = e.said;
                    bringBack(player);
                    blackout(player, false, FADE_OUT_TICKS);
                    if (said != null) {
                        player.sendSystemMessage(Component.literal(said));
                    }
                }
            }
        }
    }

    /** The player does not drown here: water breathing, without its swirls or its icon. */
    private static void breathe(ServerPlayer player) {
        player.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 60, 0, false, false, false));
        player.setAirSupply(player.getMaxAirSupply());
    }

    /**
     * Moves the lantern's lights to where the player looks now: each a light block in a block of open water (waterlogged)
     * or of air (the lamp room, the pockets, the cave), never in anything else, the brightest nearest; those no longer
     * wanted are water or air again, so it never leaves light behind. Written without neighbour updates: nothing round them needs to know, only the light.
     */
    private static void beam(Event e, ServerPlayer player, ServerLevel level) {
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        Map<BlockPos, Integer> wanted = new HashMap<>();
        // Where the view meets rock (or the oil): a light meant further on sits just short of it instead, so the beam
        // lights the wall it falls on even where the way bends close ahead.
        var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, eye.add(look.scale(BEAM_AT[BEAM_AT.length - 1])),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        double open = hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS ? Double.MAX_VALUE
                : hit.getLocation().distanceTo(eye) - 0.5;
        // A light has a thing that gives it: the ultraviolet lamp shining, or else the plain lamp held in either hand.
        boolean plain = holdsPlainLamp(player);
        for (int n = 0; n < BEAM_AT.length && (e.uv || plain); n++) {
            BlockPos pos = BlockPos.containing(eye.add(look.scale(Math.max(0.3, Math.min(BEAM_AT[n], open)))));
            if (!e.keep.contains(pos)) {
                wanted.merge(pos, e.uv ? UV_LEVEL[n] : BEAM_LEVEL[n], Math::max);
            }
        }
        floatingLampLights(e, level, wanted);
        eyeLights(e, player, level, wanted);
        oilEyeLights(e, player, level, wanted);
        for (Map.Entry<BlockPos, Integer> old : e.lights.entrySet()) {
            if (!wanted.containsKey(old.getKey())) {
                unlight(e, level, old.getKey());
            }
        }
        e.lights.clear();
        for (Map.Entry<BlockPos, Integer> want : wanted.entrySet()) {
            BlockPos pos = want.getKey();
            BlockState here = level.getBlockState(pos);
            boolean dry = here.isAir() || e.airLights.contains(pos) && here.is(Blocks.LIGHT);
            BlockState light = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, want.getValue())
                    .setValue(LightBlock.WATERLOGGED, !dry);
            if (here == light) {
                e.lights.put(pos, want.getValue());
            } else if (dry || here.is(Blocks.WATER) && here.getFluidState().isSource() || ownLight(here)) {
                level.setBlock(pos, light, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                e.lights.put(pos, want.getValue());
                if (dry) {
                    e.airLights.add(pos);
                }
            }
        }
    }

    /** Where the server keeps the funnel on the flank (eased after the player as the client does), NaN before it opens. */
    private static double funnelU = Double.NaN, funnelTheta;

    /**
     * The eye's real light, and the lantern's kept out of the body: while the first frame lasts, the lantern lights no
     * place deeper than a block under the creature's skin (so the funnel's throat is black by real lack of light).
     * The eye itself casts no light.
     */
    private static void eyeLights(Event e, ServerPlayer player, ServerLevel level, Map<BlockPos, Integer> wanted) {
        double t = (level.getGameTime() - e.start) / 20.0;
        if (t >= DepthMotion.END || e.chase >= 0) {
            return;
        }
        var pose = tremor.core.depth.DepthChase.scene(t, ARRIVE_X, ARRIVE_Y, ARRIVE_Z, visibility);
        wanted.keySet().removeIf(p -> {
            double[] b = pose.body(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
            return tremor.core.depth.DepthBody.outside(b[0], b[1], b[2]) < -1;
        });
        double open = tremor.core.depth.DepthLook.funnelOpen(t);
        Vec3 eye = player.getEyePosition();
        double[] cam = pose.body(eye.x, eye.y, eye.z);
        double[] target = tremor.core.depth.DepthLook.funnelTarget(cam[0], cam[1], cam[2]);
        if (open <= 0 || Double.isNaN(funnelU)) {
            funnelU = target[0];
            funnelTheta = target[1];
        } else {
            double k = 1 - Math.exp(-BEAM_TICKS / 20.0 / 0.45);
            funnelU += (target[0] - funnelU) * k;
            funnelTheta += Math.IEEEremainder(target[1] - funnelTheta, 2 * Math.PI) * k;
        }
    }

    /** The oil creature's eyes' light: weak, one block each just ahead of its head toward the player. */
    private static final int OIL_EYE_LIGHT = 5;

    /**
     * The oil creature's eyes give a little real light: two weak light blocks just ahead of its head in the water,
     * moving with it, each out while that eye blinks, so the tunnel's walls near its head are faintly lit and the lit
     * patch is seen coming.
     */
    private static void oilEyeLights(Event e, ServerPlayer player, ServerLevel level, Map<BlockPos, Integer> wanted) {
        if (e.oil == null || e.oil.inRock()) {
            return;
        }
        Vec3 head = e.world(e.oil.headPosition()), to = player.getEyePosition().subtract(head);
        if (to.lengthSqr() < 1e-6) {
            return;
        }
        to = to.normalize();
        Vec3 side = to.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : side.normalize();
        double seconds = level.getGameTime() / 20.0;
        for (int which = 0; which < 2; which++) {
            if (tremor.core.depth.DepthLook.oilEyeShut(which, seconds)) {
                continue;
            }
            // Shared between the cell the eye is in and the next one along the way it goes, by how far it is through
            // the cell, so the lit patch on the walls slides instead of stepping a whole cell.
            Vec3 at = head.add(to.scale(0.9)).add(side.scale(which == 0 ? -0.45 : 0.45));
            int axis = Math.abs(to.x) >= Math.abs(to.y) && Math.abs(to.x) >= Math.abs(to.z) ? 0 : Math.abs(to.y) >= Math.abs(to.z) ? 1 : 2;
            double c = axis == 0 ? at.x : axis == 1 ? at.y : at.z, frac = c - Math.floor(c);
            BlockPos here = BlockPos.containing(at);
            int step = frac >= 0.5 ? 1 : -1;
            BlockPos next = here.relative(net.minecraft.core.Direction.Axis.values()[axis], step);
            double share = Math.abs(frac - 0.5);
            int toNext = (int) Math.round(OIL_EYE_LIGHT * share), toHere = OIL_EYE_LIGHT - toNext / 2;
            if (!e.keep.contains(here)) {
                wanted.merge(here, toHere, Math::max);
            }
            if (toNext > 0 && !e.keep.contains(next)) {
                wanted.merge(next, toNext, Math::max);
            }
        }
    }

    /** The block at a point of the body's space. */
    private static BlockPos blockAt(tremor.core.depth.DepthChase.Pose pose, double u, double v, double w) {
        double[] f = pose.f(), up = pose.up(), side = pose.side();
        return BlockPos.containing(pose.x() - u * f[0] + v * up[0] + w * side[0],
                pose.y() - u * f[1] + v * up[1] + w * side[1], pose.z() - u * f[2] + v * up[2] + w * side[2]);
    }

    // ---- the play: the chase ----

    /**
     * The route after the first frame: the creature sets off when the player reaches the first shelter
     * ({@link DepthChase}); from then on its head eats each shelter it reaches, and its front catches the player.
     */
    private static void play(Event e, ServerPlayer player, ServerLevel level) {
        long now = level.getGameTime();
        if (e.inTunnels >= 0) {
            tunnels(e, player, level);
            return;
        }
        if (e.chase < 0 && !e.direct) {
            if (inShelter(e, player, 1)) {
                e.chase = now;
                send(e, player);
                Tremor.LOGGER.info("depth: the creature sets off after the player");
            }
            return;
        }
        if (e.direct) {
            // In front of the hole nothing drains: the air starts running down in the lamp room.
            breathe(player);
        }
        breakShelters(e, level);
        if (through(e, player)) {
            // Into the hole: the huge creature behind lets loose the oil after them (DepthOil).
            e.inTunnels = now;
            Tremor.LOGGER.info("depth: into the tunnels{}", e.chase < 0 ? "" : String.format(java.util.Locale.ROOT,
                    " %.1f s after the creature set off", (now - e.chase) / 20.0));
            status(player, "TUNNELS");
            send(e, player);
            return;
        }
        if (e.chase < 0) {
            return;
        }
        double tc = (now - e.chase) / 20.0;
        Vec3 c = player.position().add(0, player.getBbHeight() / 2, 0);
        if (DepthChase.pose(e.route, tc).catches(c.x, c.y, c.z)) {
            Tremor.LOGGER.info("depth: caught {} s after the creature set off, {} blocks along the route", String.format(
                    java.util.Locale.ROOT, "%.1f", tc), String.format(java.util.Locale.ROOT, "%.1f", DepthChase.head(e.route, tc)));
            finish(e, player, level, "The Depth swallowed you", "CAUGHT");
        }
    }

    /** Whether the player's head is in the pocket of shelter {@code i}. */
    private static boolean inShelter(Event e, ServerPlayer player, int i) {
        Vec3 eye = player.getEyePosition();
        double x = Math.floor(e.route.x(i)) + DepthShelter.POCKET_X, y = Math.floor(e.route.y(i)) + DepthShelter.POCKET_Y,
                z = Math.floor(e.route.z(i)) + DepthShelter.POCKET_Z;
        return eye.distanceToSqr(x, y, z) < 2.0 * 2.0;
    }

    /**
     * Each shelter the creature's head has reached breaks up over {@link DepthChase#BREAK}: its blocks go from the
     * outside in, each with the game's breaking particles and sound, its light dimming as they go and out with the
     * last, the pocket water again.
     */
    private static void breakShelters(Event e, ServerLevel level) {
        if (e.chase < 0) {
            return;
        }
        double tc = (level.getGameTime() - e.chase) / 20.0;
        for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
            java.util.List<BlockPos> blocks = e.shelters.get(i);
            double left = DepthChase.left(e.route, i, tc);
            if (blocks == null || blocks.isEmpty() || left >= 1) {
                continue;
            }
            // Outside first: the list runs from the inside out.
            int keep = (int) Math.floor(blocks.size() * left);
            while (blocks.size() > keep) {
                BlockPos pos = blocks.remove(blocks.size() - 1);
                BlockState was = level.getBlockState(pos);
                if (!was.isAir() && !was.is(Blocks.LIGHT) && !was.is(Blocks.WATER)) {
                    level.levelEvent(2001, pos, Block.getId(was));
                }
                level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            int light = (int) Math.round(SHELTER_LIGHT * left);
            for (BlockPos pos : blocks) {
                BlockState here = level.getBlockState(pos);
                if (here.is(Blocks.LIGHT) && !here.getValue(LightBlock.WATERLOGGED) && here.getValue(LightBlock.LEVEL) != light) {
                    level.setBlock(pos, light > 0 ? here.setValue(LightBlock.LEVEL, light) : Blocks.AIR.defaultBlockState(),
                            Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    /** The end of a run in play: the screen goes black, then the player is brought back and told {@code said}. */
    private static void finish(Event e, ServerPlayer player, ServerLevel level, String said, String part) {
        clearBeam(e, level);
        e.phase = Phase.ENDING;
        e.ticks = 0;
        e.said = said;
        status(player, part);
        blackout(player, true, FADE_OUT_TICKS);
    }

    /** The dark blocks the shelters are built of: each shelter takes three of them. */
    private static final Block[] SHELL = {Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE, Blocks.BLACKSTONE, Blocks.BASALT,
            Blocks.TUFF, Blocks.CRACKED_DEEPSLATE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.SMOOTH_BASALT, Blocks.MUD,
            Blocks.POLISHED_BLACKSTONE};
    /** The faint warm light in each shelter's pocket. */
    static final int SHELTER_LIGHT = 10;

    /**
     * Builds the route's shelters ({@link DepthShelter}) under the black of arrival, so none appears in sight. Written
     * without neighbour updates, so the water round them stays as it is and never flows into the pockets.
     */
    private static void buildShelters(Event e, ServerLevel level) {
        for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
            BlockPos origin = BlockPos.containing(e.route.x(i), e.route.y(i), e.route.z(i));
            java.util.Random pick = new java.util.Random(e.seed ^ i * 0x5DEECE66DL);
            Block[] palette = {SHELL[pick.nextInt(SHELL.length)], SHELL[pick.nextInt(SHELL.length)], SHELL[pick.nextInt(SHELL.length)]};
            java.util.List<BlockPos> blocks = new java.util.ArrayList<>();
            for (int[] c : DepthShelter.cells(e.seed, i)) {
                BlockPos pos = origin.offset(c[0], c[1], c[2]);
                BlockState state = c[3] == DepthShelter.AIR ? Blocks.AIR.defaultBlockState()
                        : c[3] == DepthShelter.LIGHT ? Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, SHELTER_LIGHT)
                        : palette[c[3]].defaultBlockState();
                level.setBlock(pos, state, Block.UPDATE_CLIENTS);
                e.built.add(pos);
                blocks.add(pos);
            }
            e.shelters.put(i, blocks);
        }
    }

    /** The wall's stones: rough and dark. */
    private static final Block[] WALL = {Blocks.COBBLED_DEEPSLATE, Blocks.DEEPSLATE, Blocks.BLACKSTONE};
    /** The faint light at the far end of the hole. */
    static final int HOLE_LIGHT = 7;

    /**
     * Builds the wall at the route's end ({@link DepthWall}) under the black of arrival: its face square across the
     * last leg's way, the hole's mouth at the route's last point.
     */
    private static void buildWall(Event e, ServerLevel level) {
        int[] n = DepthWall.facing(e.route);
        int h = e.route.hole();
        BlockPos mouth = BlockPos.containing(e.route.x(h), e.route.y(h), e.route.z(h));
        for (int[] c : DepthWall.cells(e.seed, visibility)) {
            // a across (level, to the left going in), b up, k in.
            BlockPos pos = mouth.offset(-n[1] * c[0] + n[0] * c[2], c[1], n[0] * c[0] + n[1] * c[2]);
            if (pos.getY() > ARRIVE_Y + 36) {
                continue; // never out of the water: it stops a few blocks under the surface
            }
            BlockState state = c[3] == DepthWall.LIGHT
                    ? Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, HOLE_LIGHT).setValue(LightBlock.WATERLOGGED, true)
                    : WALL[c[3]].defaultBlockState();
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
            e.built.add(pos);
            if (c[3] == DepthWall.LIGHT) {
                e.keep.add(pos);
            }
        }
    }

    /** Whether the player has swum into the hole in the wall. */
    private static boolean through(Event e, ServerPlayer player) {
        int[] n = DepthWall.facing(e.route);
        int h = e.route.hole();
        BlockPos mouth = BlockPos.containing(e.route.x(h), e.route.y(h), e.route.z(h));
        Vec3 c = player.position().add(0, player.getBbHeight() / 2, 0).subtract(Vec3.atCenterOf(mouth));
        double in = c.x * n[0] + c.z * n[1], across = -c.x * n[1] + c.z * n[0];
        if (in > 0 && Math.abs(across) < 0.8 && Math.abs(c.y) < 0.8) {
            return true;
        }
        // Or anywhere further in (a film's jump straight into the tunnels).
        double[] cell = e.cells(player.position().add(0, player.getBbHeight() / 2, 0));
        return cell[2] >= 1 && e.tunnels().kind((int) Math.floor(cell[0]), (int) Math.floor(cell[1]),
                (int) Math.floor(cell[2])) == DepthTunnels.WATER;
    }

    /** The dark stones of the tunnels' rock: the wall's own. */
    private static final Block[] ROCK = WALL;
    /**
     * Where the lanterns hang: each light cell of the tunnels ({@link DepthTunnels#POCKET_LIGHT}, {@code CAVE_LIGHT})
     * moved up through the air to just under the roof; in a pocket never over its neck, where the head comes up to
     * breathe (then the next air cell beside it under the roof, or none).
     */
    static java.util.List<Long> lanterns(DepthTunnels t) {
        java.util.List<Long> out = new java.util.ArrayList<>();
        java.util.List<int[]> way = t.way();
        java.util.Set<Long> necks = new java.util.HashSet<>();
        for (int p : t.pockets()) {
            int[] w = way.get(p);
            for (int b = 1; b <= 4; b++) {
                necks.add(DepthTunnels.key(w[0], w[1] + b, w[2]));
            }
        }
        for (Map.Entry<Long, Integer> c : t.cells().entrySet()) {
            int kind = c.getValue();
            if (kind != DepthTunnels.POCKET_LIGHT && kind != DepthTunnels.CAVE_LIGHT) {
                continue;
            }
            long at = up(t, c.getKey());
            if (necks.contains(at)) {
                at = DepthOil.NONE;
                for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}}) {
                    long side = DepthTunnels.key(DepthTunnels.a(c.getKey()) + d[0], DepthTunnels.b(c.getKey()), DepthTunnels.k(c.getKey()) + d[2]);
                    int sk = t.cells().getOrDefault(side, -1);
                    if (sk == DepthTunnels.POCKET_AIR) {
                        at = up(t, side);
                        break;
                    }
                }
            }
            if (at != DepthOil.NONE) {
                out.add(at);
            }
        }
        return out;
    }

    /** From an air cell up through the air to the last cell under the roof. */
    private static long up(DepthTunnels t, long c) {
        while (true) {
            long above = DepthTunnels.key(DepthTunnels.a(c), DepthTunnels.b(c) + 1, DepthTunnels.k(c));
            int k = t.cells().getOrDefault(above, -1);
            if (k != DepthTunnels.POCKET_AIR && k != DepthTunnels.POCKET_LIGHT && k != DepthTunnels.CAVE_AIR && k != DepthTunnels.CAVE_LIGHT) {
                return c;
            }
            c = above;
        }
    }

    /**
     * Builds the tunnels behind the hole ({@link DepthTunnels}) under the black of arrival: their water, air and lights,
     * and the shell of rock round them wherever there is open water (the wall's own stones stay as they are, its
     * hole's light too, and the block closing the hole is opened).
     */
    private static void buildTunnels(Event e, ServerLevel level) {
        for (Map.Entry<Long, Integer> c : e.tunnels().cells().entrySet()) {
            BlockPos pos = e.cell(c.getKey());
            if (pos.getY() > ARRIVE_Y + 38) {
                continue; // never out of the water
            }
            BlockState here = level.getBlockState(pos);
            int kind = c.getValue();
            BlockState want = switch (kind) {
                case DepthTunnels.ROCK -> ROCK[(int) Math.floorMod(pos.asLong() * 0x9E3779B97F4A7C15L >>> 33, (long) ROCK.length)]
                        .defaultBlockState();
                case DepthTunnels.POCKET_AIR, DepthTunnels.CAVE_AIR, DepthTunnels.ROOM_AIR -> Blocks.AIR.defaultBlockState();
                case DepthTunnels.BARREL -> Blocks.BARREL.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.BarrelBlock.FACING, net.minecraft.core.Direction.UP);
                // The pockets' and the cave's light is a lantern hung from their roof (lanterns(), placed below).
                case DepthTunnels.POCKET_LIGHT, DepthTunnels.CAVE_LIGHT -> Blocks.AIR.defaultBlockState();
                default -> Blocks.WATER.defaultBlockState();
            };
            // Round the lamp room the rock is the tunnels' own even where the ground stood (kept, to be put back).
            boolean roomRock = kind == DepthTunnels.ROCK && DepthTunnels.k(c.getKey()) >= DepthTunnels.ROOM_START
                    && DepthTunnels.k(c.getKey()) <= DepthTunnels.ROOM_END + 1 && !here.is(Blocks.WATER) && !e.built.contains(pos)
                    && !here.is(ROCK[0]) && !here.is(ROCK[1]) && !here.is(ROCK[2]);
            if (roomRock) {
                e.ground.put(pos.immutable(), here);
            } else if (kind == DepthTunnels.ROCK ? !here.is(Blocks.WATER) : here == want || e.keep.contains(pos)) {
                continue;
            }
            place(level, pos, want);
            e.built.add(pos);
        }
        // The owner: no light without a source ("this is not a magic mod"): in each pocket and in the cave a
        // lantern, the game's own, hangs from the roof where the old unseen light was.
        BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true);
        for (long c : lanterns(e.tunnels())) {
            BlockPos pos = e.cell(c);
            if (pos.getY() <= ARRIVE_Y + 38) {
                place(level, pos, lantern);
                e.built.add(pos);
                Tremor.LOGGER.info("depth: a lantern hung at {} {} {}", pos.getX(), pos.getY(), pos.getZ());
            }
        }
        // The lamp in the barrel.
        int[] bc = e.tunnels().barrel();
        if (level.getBlockEntity(e.cell(bc[0], bc[1], bc[2]))
                instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity barrel) {
            barrel.clearContent();
            barrel.setItem(LAMP_SLOT, new net.minecraft.world.item.ItemStack(tremor.item.TremorItems.UV_LAMP.get()));
        }
        roomLights(e, level, bc);
        // The wrong ways are oil-black from the start, the ink on their mouths, so the right way can be told.
        for (DepthTunnels.Crossing c : e.tunnels().crossings()) {
            if (c.loop()) {
                continue;
            }
            for (int n = 0; n < Math.min(2, c.side().size()); n++) {
                int[] s = c.side().get(n);
                for (int[] d : DepthTunnels.NEIGHBOURS) {
                    if (e.tunnels().kind(s[0] + d[0], s[1] + d[1], s[2] + d[2]) == DepthTunnels.ROCK) {
                        BlockPos pos = e.cell(s[0] + d[0], s[1] + d[1], s[2] + d[2]);
                        place(level, pos, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
                        e.built.add(pos);
                    }
                }
            }
        }
    }

    /**
     * Sets a block without telling its neighbours and takes back any flow the game set going there: the tunnels' water,
     * air and oil stay exactly where they are put (the oil would otherwise run down into the water under it).
     */
    private static void place(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, Block.UPDATE_CLIENTS);
        level.getFluidTicks().clearArea(new net.minecraft.world.level.levelgen.structure.BoundingBox(pos));
    }

    /**
     * The lamp room read at a glance by a newcomer, by real things that give light: a lantern standing on the barrel,
     * so the barrel is what the eye goes to, and glow lichen on the rock round the hole in the pool's floor (ragged, on
     * some faces and not others), so the way out glows faintly from below.
     */
    private static void roomLights(Event e, ServerLevel level, int[] bc) {
        BlockPos onBarrel = e.cell(bc[0], bc[1] + 1, bc[2]);
        if (level.getBlockState(onBarrel).isAir()) {
            place(level, onBarrel, Blocks.LANTERN.defaultBlockState());
            e.built.add(onBarrel);
        }
        java.util.Random random = new java.util.Random(e.seed ^ 0x11C4E7L);
        java.util.List<int[]> way = e.tunnels().way();
        for (int i = DepthTunnels.ROOM_END; i <= DepthTunnels.ROOM_END + 1; i++) {
            int[] w = way.get(i);
            BlockPos pos = e.cell(w[0], w[1], w[2]);
            BlockState lichen = Blocks.GLOW_LICHEN.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true);
            boolean any = false;
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos rock = pos.relative(d);
                if (level.getBlockState(rock).isFaceSturdy(level, rock, d.getOpposite()) && random.nextDouble() < 0.6) {
                    lichen = lichen.setValue(net.minecraft.world.level.block.MultifaceBlock.getFaceProperty(d), true);
                    any = true;
                }
            }
            if (any) {
                place(level, pos, lichen);
                e.built.add(pos);
            }
        }
    }

    /**
     * The tunnels, each tick from the player swimming into the hole: {@link tremor.core.depth.DepthOilHunt#setOffAt} later the oil creature sets
     * off from the hole after them; its body is real oil in the tunnel, the rock beside it goes black, and whoever its
     * head reaches is caught.
     */
    private static void tunnels(Event e, ServerPlayer player, ServerLevel level) {
        long now = level.getGameTime();
        double t = (now - e.inTunnels) / 20.0;
        Vec3 centre = player.position().add(0, player.getBbHeight() / 2, 0);
        if (e.out < 0) {
            double[] eye = e.cells(player.getEyePosition());
            if (e.tunnels().inCaveAir(eye[0], eye[1], eye[2])) {
                e.out = now;
                Tremor.LOGGER.info("depth: the head out in the cave {} s into the tunnels, the oil's head {}",
                        String.format(java.util.Locale.ROOT, "%.1f", t), e.oil == null ? "not yet out"
                                : "at cell " + along(e, e.oil.headPosition()) + " of the way");
            }
        }
        if (e.out >= 0 && e.leftPool < 0 && !player.isInWater() && player.onGround()) {
            e.leftPool = now;
        }
        if (e.out >= 0 && e.collapse < 0 && (e.leftPool >= 0 && now - e.leftPool >= FALL_AFTER_POOL * 20
                || now - e.out >= FALL_AFTER_OUT * 20)) {
            startCollapse(e, level, t);
        }
        boolean sealed = e.collapse >= 0 && (now - e.collapse) / 20.0 >= SEAL;
        if (e.collapse >= 0) {
            collapse(e, player, level);
            if (e.phase != Phase.INSIDE) {
                return;
            }
        }
        // For the report: when the player leaves each pocket behind, and when the oil's head reaches it.
        int[] pockets = e.tunnels().pockets();
        int me = along(e, e.cells(centre)), it = e.oil == null ? -1 : along(e, e.oil.headPosition());
        if (me > DepthTunnels.ROOM_END && e.leftRoom < 0) {
            e.leftRoom = now;
            Tremor.LOGGER.info("depth: the player leaves the lamp room at {} s (its dark is through at {} s)",
                    String.format(java.util.Locale.ROOT, "%.2f", t), e.act.room());
        }
        for (int n = 0; n < pockets.length; n++) {
            if (me > pockets[n] + 1 && (e.leftPocket & 1L << n) == 0) {
                e.leftPocket |= 1L << n;
                Tremor.LOGGER.info("depth: the player leaves pocket {} (cell {}) at {} s", n + 1, pockets[n],
                        String.format(java.util.Locale.ROOT, "%.2f", t));
            }
            if (it >= pockets[n] && (e.oilPocket & 1L << n) == 0) {
                e.oilPocket |= 1L << n;
                Tremor.LOGGER.info("depth: the oil reaches pocket {} (cell {}) at {} s", n + 1, pockets[n],
                        String.format(java.util.Locale.ROOT, "%.2f", t));
            }
        }
        if ((now - e.inTunnels) % 20 == 0) {
            // For the report: where the player and the oil are along the way, every second.
            Tremor.LOGGER.info("depth: {} s, the player at cell {} of the way, air {}, the oil at {}{}",
                    String.format(java.util.Locale.ROOT, "%.0f", t), along(e, e.cells(centre)), player.getAirSupply(),
                    e.oil == null ? "the hole, not yet out" : along(e, e.oil.headPosition()) + String.format(java.util.Locale.ROOT,
                            " (%.1f behind%s)", e.hunt.behind(), e.hunt.lurking() ? ", lurking" : "")
                            + e.hunt.bars().stream().filter(b -> b.awake()).map(b -> String.format(java.util.Locale.ROOT,
                            "; bar %d front %.1f%s", b.crossing().at(), b.front(), b.lit() ? " lit" : "")).reduce("", String::concat),
                    (e.uv ? ", ultraviolet" + (e.held ? " on it" : "") : "")
                            + String.format(java.util.Locale.ROOT, ", charge %.2f", e.charge));
        }
        if (e.hunt == null) {
            e.hunt = new tremor.core.depth.DepthOilHunt(e.tunnels(), e.act,
                    tremor.core.chase.ChasePace.of(level.getDifficulty().getId()));
        }
        if (e.inTunnels == now) {
            roomDark(e, level);
        }
        blow(e, level, now);
        if (t >= e.hunt.setOffAt() && !sealed && e.oil == null) {
            e.hunt.setOff();
            e.oil = e.hunt.oil();
            Tremor.LOGGER.info("depth: the oil sets off from the hole");
        }
        if (!sealed) {
            double[] c = e.cells(centre);
            Vec3 eye = player.getEyePosition();
            boolean oilLit = false, oilPush = false;
            e.searAt = Long.MIN_VALUE;
            if (e.oil != null) {
                Vec3 head = e.world(e.oil.headPosition());
                oilLit = e.uv && lit(player, level, head, UV_REACH + UV_EDGE);
                oilPush = eye.distanceTo(head) < UV_REACH;
            }
            java.util.List<tremor.core.depth.DepthBar> bars = e.hunt.bars();
            boolean[] barLit = new boolean[bars.size()], barPush = new boolean[bars.size()];
            for (int n = 0; n < bars.size(); n++) {
                long front = bars.get(n).frontCell();
                if (front == DepthOil.NONE) {
                    continue;
                }
                Vec3 at = Vec3.atCenterOf(e.cell(front));
                // Lit if the beam falls on any of it, not only its front.
                barLit[n] = false;
                for (long cell : bars.get(n).filled()) {
                    barLit[n] |= e.uv && lit(player, level, Vec3.atCenterOf(e.cell(cell)), UV_REACH + UV_EDGE);
                }
                barPush[n] = eye.distanceTo(at) < UV_REACH;
                if (e.uv && bars.get(n).awake() && (e.barLogged & 1L << n) == 0
                        && (barLit[n] || e.ticks % 4 == 0)) {
                    logBarSight(e, player, bars.get(n), n, barLit[n]);
                }
                if (barLit[n]) {
                    e.searAt = e.cell(front).asLong();
                }
            }
            int along = along(e, c), pocket = pocketOf(e, player);
            var caught = e.hunt.tick(0.05, new tremor.core.depth.DepthOilHunt.Input(target(e, player), c,
                    along < 0 ? -1000 : along, pocket, oilLit, oilPush, barLit, barPush));
            e.held = e.oil != null && e.oil.lit();
            if (e.held && e.searAt == Long.MIN_VALUE) {
                e.searAt = BlockPos.containing(e.world(e.oil.headPosition())).asLong();
            }
            if (e.uv) {
                sear(e, player, now);
            }
            oil(e, level);
            creep(e, level, pocket);
            if (caught != tremor.core.depth.DepthOilHunt.Caught.NONE) {
                Tremor.LOGGER.info("depth: {} caught the player {} s into the tunnels at cell {} of the way; the pursuer"
                                + " behind least {} mean {}", caught == tremor.core.depth.DepthOilHunt.Caught.BAR
                                ? "an oil barring a crossing" : "the oil", String.format(java.util.Locale.ROOT, "%.1f", t),
                        along, String.format(java.util.Locale.ROOT, "%.1f", e.hunt.least()),
                        String.format(java.util.Locale.ROOT, "%.1f", e.hunt.mean()));
                finish(e, player, level, "The oil took you", "CAUGHT");
                return;
            }
        }
    }

    /** The wall's blow: how long its dust and stones keep coming off the tunnel's roof (ticks). */
    static final int BLOW_TICKS = 36;

    /**
     * The creature rams the wall behind the player as they go into the hole (the owner: "with a huge blow and the
     * camera shaking"): a deep boom at the hole's mouth, and for under two seconds dust and small stones coming off the
     * roof of the hole and the lamp room's near end, at ragged moments from ragged places, thinning out. The shake is
     * the client's own ({@code DepthClient}, from the moment the player went in); the server never moves the view.
     */
    private static void blow(Event e, ServerLevel level, long now) {
        int tick = (int) (now - e.inTunnels);
        if (tick < 0 || tick >= BLOW_TICKS) {
            return;
        }
        java.util.Random r = new java.util.Random(e.seed * 31 + now);
        if (tick == 0) {
            Vec3 mouth = Vec3.atCenterOf(e.cell(0, 0, -1));
            level.playSound(null, mouth.x, mouth.y, mouth.z, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(),
                    net.minecraft.sounds.SoundSource.HOSTILE, 2.0f, 0.3f);
            level.playSound(null, mouth.x, mouth.y, mouth.z, net.minecraft.sounds.SoundEvents.DEEPSLATE_BREAK,
                    net.minecraft.sounds.SoundSource.HOSTILE, 2.0f, 0.5f);
            level.playSound(null, mouth.x, mouth.y, mouth.z, net.minecraft.sounds.SoundEvents.ANVIL_LAND,
                    net.minecraft.sounds.SoundSource.HOSTILE, 0.5f, 0.5f);
        }
        if (tick == 6) {
            // The rock settling after it.
            Vec3 mouth = Vec3.atCenterOf(e.cell(0, 0, 1));
            level.playSound(null, mouth.x, mouth.y, mouth.z, net.minecraft.sounds.SoundEvents.GRAVEL_BREAK,
                    net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, 0.5f);
        }
        double left = 1 - tick / (double) BLOW_TICKS;
        int spots = (int) Math.round((tick < 4 ? 6 : 3) * left + r.nextDouble());
        for (int n = 0; n < spots; n++) {
            // A ragged place on the roof of the hole or the first cells of the room.
            int k = r.nextInt(DepthTunnels.ROOM_START + 3);
            int a = k < DepthTunnels.ROOM_START ? 0 : r.nextInt(3) - 1;
            int b = k < DepthTunnels.ROOM_START ? 0 : 2;
            BlockPos roof = e.cell(a, b + 1, k);
            BlockState rock = level.getBlockState(roof);
            if (rock.isAir() || !rock.getFluidState().isEmpty()) {
                continue;
            }
            Vec3 at = Vec3.atCenterOf(e.cell(a, b, k));
            double x = at.x + r.nextDouble() - 0.5, y = at.y + 0.45, z = at.z + r.nextDouble() - 0.5;
            level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                    net.minecraft.core.particles.ParticleTypes.FALLING_DUST, rock), x, y, z, 1 + r.nextInt(4), 0.25, 0.02, 0.25, 0);
            if (r.nextDouble() < 0.5 * left) {
                // Small stones: the game's own breaking specks of the roof's rock.
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, rock), x, y, z, 2 + r.nextInt(5), 0.15, 0.02, 0.15, 0.02);
            }
        }
    }

    /**
     * The dark comes after the player into the lamp room: the ink spreads from the hole over the room's walls, floor
     * and roof (each block of rock round the room goes black at its time, by how far it is from the hole, a little of
     * its own on top), reaching the far tunnel's mouth some {@link tremor.core.depth.DepthAct#room} seconds after the
     * player came in; the pursuer's body follows it out of the hole.
     */
    private static void roomDark(Event e, ServerLevel level) {
        DepthTunnels t = e.tunnels();
        long now = level.getGameTime();
        double length = DepthTunnels.ROOM_END - DepthTunnels.ROOM_START + 1;
        for (long c : t.cells().keySet()) {
            int a = DepthTunnels.a(c), b = DepthTunnels.b(c), k = DepthTunnels.k(c);
            if (!t.inRoom(a, b, k) && !(a == 0 && b == 0 && k < DepthTunnels.ROOM_START)) {
                continue;
            }
            for (int[] d : DepthTunnels.NEIGHBOURS) {
                int ka = a + d[0], kb = b + d[1], kk = k + d[2];
                if (t.kind(ka, kb, kk) != DepthTunnels.ROCK || kk < DepthTunnels.ROOM_START - 1) {
                    continue;
                }
                BlockPos pos = e.cell(ka, kb, kk);
                double far = (kk - DepthTunnels.ROOM_START + 1 + 0.4 * Math.abs(ka) + 0.3 * Math.max(0, kb)) / length;
                double at = e.act.room() * Math.min(1, far) * 0.9
                        + 0.6 * tremor.core.depth.DepthLook.stainDelay(pos.getX(), pos.getY(), pos.getZ(), e.seed);
                schedule(e, level, pos, now + Math.round(20 * (STAIN_DABS + at)));
            }
        }
    }

    /** The pocket whose air the player's head is in, or -1. */
    private static int pocketOf(Event e, ServerPlayer player) {
        double[] eye = e.cells(player.getEyePosition());
        int kind = e.tunnels().kind((int) Math.floor(eye[0]), (int) Math.floor(eye[1]), (int) Math.floor(eye[2]));
        if (kind != DepthTunnels.POCKET_AIR && kind != DepthTunnels.POCKET_LIGHT) {
            return -1;
        }
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int n = 0; n < e.tunnels().pockets().length; n++) {
            double[] air = e.tunnels().pocketAir(n);
            double d = Math.pow(air[0] - eye[0], 2) + Math.pow(air[1] - eye[1], 2) + Math.pow(air[2] - eye[2], 2);
            if (d < bestD) {
                bestD = d;
                best = n;
            }
        }
        return best;
    }

    /**
     * While the pursuer lurks under a pocket its ink creeps on: the rock beside its way on to the foot of the neck and
     * up the neck goes black cell by cell, a cell every second and a half or so, each block after its own delay.
     */
    private static void creep(Event e, ServerLevel level, int pocket) {
        climb(e, level, pocket);
        if (!e.hunt.lurking() || pocket < 0) {
            e.lurkFor = 0;
            return;
        }
        e.lurkFor += 0.05;
        if (level.getGameTime() % 5 != 0) {
            return;
        }
        int[] foot = e.tunnels().way().get(e.tunnels().pockets()[pocket]);
        java.util.List<Long> ahead = new java.util.ArrayList<>(e.oil.ahead(DepthTunnels.key(foot[0], foot[1], foot[2])));
        ahead.add(DepthTunnels.key(foot[0], foot[1] + 1, foot[2]));
        int reach = Math.min(ahead.size(), 1 + (int) (e.lurkFor / 1.5));
        for (int n = 0; n < reach; n++) {
            BlockPos at = e.cell(ahead.get(n));
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos b = at.relative(d);
                if (!e.stainDue.containsKey(b)) {
                    schedule(e, level, b, level.getGameTime() + Math.round(20 * (STAIN_DABS
                            + tremor.core.depth.DepthLook.stainDelay(b.getX(), b.getY(), b.getZ(), e.seed))));
                }
            }
        }
    }

    /** Seconds a climbing stain is dabbed before its block goes black: the client's whole window, so it grows slowly. */
    private static final double CLIMB_DABS = 1.2;

    /**
     * While the pursuer lurks under a pocket its ink climbs the pocket's own walls out of the water (the owner: from a
     * pocket one hardly sees it, which is more frightening; but it must not feel as if it simply stands beside you):
     * each block is dabbed once the grace spent comes near its share ({@link DepthTunnels#pocketWalls}), so it goes
     * black on its share and the head-high walls are black as the grace runs out; then, the oil coming, all round.
     * Nothing is dabbed while it does not lurk, so a player who leaves finds the ink where it got to (the grace is a
     * total per pocket).
     */
    private static void climb(Event e, ServerLevel level, int pocket) {
        long now = level.getGameTime();
        if (pocket < 0 || now % 5 != 0) {
            return;
        }
        double grace = tremor.core.chase.ChasePace.of(level.getDifficulty().getId()).grace(), spent = e.hunt.sheltered();
        boolean come = spent >= grace;
        var walls = e.tunnels().pocketWalls(pocket);
        if (e.hunt.lurking() || come) {
            for (var w : walls.entrySet()) {
                BlockPos b = e.cell(w.getKey());
                if (e.stainDue.containsKey(b)) {
                    continue;
                }
                if (come) {
                    schedule(e, level, b, now + Math.round(20 * (CLIMB_DABS + 2 * Math.max(0, w.getValue() - 1))));
                } else if (spent >= w.getValue() * grace - CLIMB_DABS) {
                    schedule(e, level, b, now + Math.round(20 * CLIMB_DABS));
                }
            }
        }
        if (now % 20 == 0 && (e.hunt.lurking() || come)) {
            // How far it has climbed, for the film's report: blocks black and dabbed of the floor, head height, above.
            int[] black = new int[3], dabbed = new int[3], all = new int[3];
            for (var w : walls.entrySet()) {
                int band = w.getValue() < 0.25 ? 0 : w.getValue() <= 1 ? 1 : 2;
                BlockPos b = e.cell(w.getKey());
                all[band]++;
                black[band] += level.getBlockState(b).is(tremor.block.TremorBlocks.OIL_MASS.get()) ? 1 : 0;
                dabbed[band] += e.stainDue.containsKey(b) ? 1 : 0;
            }
            Tremor.LOGGER.info("depth: pocket {} ink climbing, grace {} of {} s{}: floor {}+{}/{}, head {}+{}/{}, above {}+{}/{}",
                    pocket, String.format(java.util.Locale.ROOT, "%.2f", spent), grace, come ? " (it comes)" : "",
                    black[0], dabbed[0], all[0], black[1], dabbed[1], all[1], black[2], dabbed[2], all[2]);
        }
    }

    /**
     * The end: the cave's roof falls this long after the player has climbed out of the pool onto the cave's
     * floor (time to turn and see it), or this long after their head came out, whichever is first; it comes down over
     * {@link #FALL} seconds, the shaft is sealed at {@link #SEAL}, and at {@link #OUT} the black. How many pieces fall.
     */
    static final double FALL_AFTER_POOL = 1.2, FALL_AFTER_OUT = 4.0, FALL = 4.0, SEAL = 3.0, OUT = 5.6;
    static final int PIECES = 150;

    /**
     * The cave's roof comes down (the owner: blocks must really fall and shower the whole space): {@link #PIECES}
     * falling blocks of the cave's own rock over {@link #FALL} seconds, from all over the roof, at ragged moments and
     * from ragged places: first the inner layer of the roof (the outer layer stays, so the cave stays closed), each
     * block at a time of its own, some in little bursts with a neighbour; then more pieces breaking off from just under
     * the roof where it has already gone, so that they heap up on the floor and in the pool. The roof over a lantern
     * stays, so the lanterns hang on and light the fall.
     */
    private static void startCollapse(Event e, ServerLevel level, double t) {
        e.collapse = level.getGameTime();
        java.util.List<int[]> way = e.tunnels().way();
        int[] top = way.get(way.size() - 1);
        Map<Long, Integer> cells = e.tunnels().cells();
        java.util.Random random = new java.util.Random(e.seed ^ 0xFA11L);
        java.util.Set<Long> hung = new java.util.HashSet<>();
        for (long c : lanterns(e.tunnels())) {
            hung.add(DepthTunnels.key(DepthTunnels.a(c), DepthTunnels.b(c) + 1, DepthTunnels.k(c)));
        }
        java.util.List<Long> roof = new java.util.ArrayList<>(), under = new java.util.ArrayList<>();
        for (Map.Entry<Long, Integer> c : cells.entrySet()) {
            long k = c.getKey();
            int a = DepthTunnels.a(k), b = DepthTunnels.b(k), kk = DepthTunnels.k(k);
            if (b < top[1] + 3 || hung.contains(k)) {
                continue;
            }
            int above = cells.getOrDefault(DepthTunnels.key(a, b + 1, kk), -1);
            int below = cells.getOrDefault(DepthTunnels.key(a, b - 1, kk), -1);
            if (c.getValue() == DepthTunnels.ROCK && (below == DepthTunnels.CAVE_AIR || below == DepthTunnels.CAVE_LIGHT)) {
                roof.add(k);
            } else if (c.getValue() == DepthTunnels.CAVE_AIR && above == DepthTunnels.ROCK && !hung.contains(DepthTunnels.key(a, b + 1, kk))) {
                under.add(k);
            }
        }
        java.util.Collections.sort(roof);
        java.util.Collections.sort(under);
        java.util.Collections.shuffle(roof, random);
        java.util.Collections.shuffle(under, random);
        java.util.List<Long> picks = new java.util.ArrayList<>();
        java.util.List<Double> times = new java.util.ArrayList<>();
        for (long k : roof) {
            picks.add(k);
            // Ragged: anywhere in the fall, a few sooner (it starts with a crack), now and then right after another.
            double at = random.nextDouble() < 0.25 && !times.isEmpty() ? times.get(times.size() - 1) + random.nextDouble() * 0.15
                    : Math.pow(random.nextDouble(), 1.3) * (FALL - 0.5);
            times.add(Math.min(FALL - 0.1, at + 0.05));
        }
        for (int n = 0; picks.size() < PIECES && !under.isEmpty() && n < under.size() * 3; n++) {
            // From just under the roof, where it has already gone: later on.
            picks.add(under.get(n % under.size()));
            times.add(Math.min(FALL - 0.05, 0.8 + random.nextDouble() * (FALL - 0.9)));
        }
        for (int n = 0; n < picks.size() && n < PIECES; n++) {
            e.falls.add(e.cell(picks.get(n)));
            e.fallAt.add(times.get(n));
        }
        Vec3 pool = e.world(new double[]{top[0] + 0.5, top[1] + 2.5, top[2] + 0.5});
        // A low rumble as it begins.
        level.playSound(null, pool.x, pool.y, pool.z, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(),
                net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 0.4f);
        Tremor.LOGGER.info("depth: the roof falls {} s into the tunnels, {} pieces ({} of the roof)", String.format(java.util.Locale.ROOT,
                "%.1f", t), e.falls.size(), roof.size());
    }

    /**
     * The fall: each piece breaks off the roof at its moment (the game's breaking specks and sound, dust of its own
     * colour) and drops as a falling block; where it lands a splash while there is water to hit and a puff of its dust;
     * a piece that would come to rest in the player's own cells breaks into specks instead, so they are never buried.
     * Dust sifts off the roof all the while and the rumble rolls on. At {@link #SEAL} the shaft's top is stone and the
     * oil held under it; at {@link #OUT} the black, and home: You got out.
     */
    private static void collapse(Event e, ServerPlayer player, ServerLevel level) {
        double tc = (level.getGameTime() - e.collapse) / 20.0;
        for (int n = 0; n < e.falls.size(); n++) {
            BlockPos pos = e.falls.get(n);
            if (e.fallAt.get(n) < 0 || tc < e.fallAt.get(n)) {
                continue;
            }
            e.fallAt.set(n, -1.0);
            BlockState was = level.getBlockState(pos);
            boolean fromAir = was.isAir();
            if (fromAir) {
                // A piece breaking off the roof just over this cell: the roof's own stone.
                BlockState roof = level.getBlockState(pos.above());
                was = roof.isAir() || !roof.getFluidState().isEmpty() ? Blocks.COBBLED_DEEPSLATE.defaultBlockState() : roof;
                level.setBlock(pos, was, Block.UPDATE_CLIENTS);
            } else if (!was.getFluidState().isEmpty()) {
                continue;
            }
            level.levelEvent(2001, fromAir ? pos.above() : pos, Block.getId(was));
            level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                    net.minecraft.core.particles.ParticleTypes.FALLING_DUST, was), pos.getX() + 0.5, pos.getY() + 0.9,
                    pos.getZ() + 0.5, 8, 0.5, 0.1, 0.5, 0);
            net.minecraft.world.entity.item.FallingBlockEntity fall =
                    net.minecraft.world.entity.item.FallingBlockEntity.fall(level, pos, was);
            fall.disableDrop();
            e.falling.add(fall);
        }
        net.minecraft.world.phys.AABB keep = player.getBoundingBox().inflate(0.35, 0.6, 0.35);
        for (java.util.Iterator<net.minecraft.world.entity.item.FallingBlockEntity> it = e.falling.iterator(); it.hasNext(); ) {
            var fall = it.next();
            BlockState state = fall.getBlockState();
            if (fall.isAlive() && fall.getBoundingBox().intersects(keep)) {
                // It would come to rest on the player: it breaks into specks instead.
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, state), fall.getX(), fall.getY() + 0.5, fall.getZ(),
                        24, 0.3, 0.3, 0.3, 0.05);
                fall.discard();
                it.remove();
                continue;
            }
            if (!fall.isAlive()) {
                // Landed: a splash while there is water to hit, and a puff of its own dust.
                BlockPos at = fall.blockPosition();
                if (level.getBlockState(at.above()).is(Blocks.WATER) || fall.isInWater()) {
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH, fall.getX(), at.getY() + 1.3,
                            fall.getZ(), 30, 0.4, 0.1, 0.4, 0.1);
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.BUBBLE, fall.getX(), at.getY() + 0.5,
                            fall.getZ(), 16, 0.4, 0.4, 0.4, 0.05);
                    level.playSound(null, at, net.minecraft.sounds.SoundEvents.GENERIC_SPLASH,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.5f, 0.7f + level.random.nextFloat() * 0.3f);
                }
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                        net.minecraft.core.particles.ParticleTypes.BLOCK, state), fall.getX(), at.getY() + 1, fall.getZ(),
                        14, 0.4, 0.2, 0.4, 0.02);
                level.playSound(null, at, net.minecraft.sounds.SoundEvents.DEEPSLATE_BREAK,
                        net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 0.6f);
                it.remove();
            }
        }
        if (tc < FALL + 0.8 && level.getGameTime() % 3 == 0) {
            // Dust sifting off the cave's roof all the while.
            Vec3 roof = e.world(e.tunnels().caveAir()).add(0, 2.0, 0);
            level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                    net.minecraft.core.particles.ParticleTypes.FALLING_DUST, Blocks.COBBLED_DEEPSLATE.defaultBlockState()),
                    roof.x, roof.y, roof.z, 10, 3.5, 0.4, 3.5, 0);
        }
        if (tc < FALL && level.getGameTime() % 16 == 0) {
            // The rumble rolls on.
            Vec3 pool = e.world(e.tunnels().caveAir());
            level.playSound(null, pool.x, pool.y, pool.z, net.minecraft.sounds.SoundEvents.DEEPSLATE_BREAK,
                    net.minecraft.sounds.SoundSource.BLOCKS, 1.0f, 0.4f);
        }
        java.util.List<int[]> way = e.tunnels().way();
        int[] top = way.get(way.size() - 1);
        if (tc >= SEAL && !e.sealed) {
            e.sealed = true;
            // Sealed: the shaft's top three cells are stone under the heap, the oil held under it.
            for (int b = top[1] - 2; b <= top[1]; b++) {
                BlockPos pos = e.cell(top[0], b, top[2]);
                e.body.remove(pos);
                place(level, pos, Blocks.COBBLED_DEEPSLATE.defaultBlockState());
                e.built.add(pos);
            }
        }
        if (tc >= OUT && e.phase == Phase.INSIDE) {
            Tremor.LOGGER.info("depth: out; the head out in the cave {} s into the tunnels; the pursuer behind least {} mean {}",
                    String.format(java.util.Locale.ROOT, "%.1f", (e.out - e.inTunnels) / 20.0),
                    e.hunt == null ? "-" : String.format(java.util.Locale.ROOT, "%.1f", e.hunt.least()),
                    e.hunt == null ? "-" : String.format(java.util.Locale.ROOT, "%.1f", e.hunt.mean()));
            finish(e, player, level, "You got out", "OUT");
        }
    }

    /**
     * Whether the ultraviolet beam falls on {@code at}: within {@code reach} blocks along the player's view, in a narrow
     * cone round it, with no rock between.
     */
    private static boolean lit(ServerPlayer player, ServerLevel level, Vec3 at, double reach) {
        if (!inBeam(player, at, reach)) {
            return false;
        }
        Vec3 eye = player.getEyePosition();
        double d = at.distanceTo(eye);
        var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, at,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getLocation().distanceTo(eye) > d - 0.6;
    }

    /**
     * For the proof: where the real eye is in its cell and whether the server, the pure rule from that same eye, and
     * the pure rule from the middle of the player's cell (the simulation's eye) see a barring oil, while the player
     * nears it with the ultraviolet on, until the server first lights it.
     */
    private static void logBarSight(Event e, ServerPlayer player, tremor.core.depth.DepthBar bar, int n, boolean lit) {
        double[] eye = e.cells(player.getEyePosition());
        int along = along(e, e.cells(player.position().add(0, player.getBbHeight() / 2, 0)));
        if (along < 0 || bar.crossing().at() - along > 12) {
            return;
        }
        Vec3 look = player.getLookAngle();
        // The view in cells: the tunnels' frame may be turned against the world's, so take it through two points.
        double[] ahead = e.cells(player.getEyePosition().add(look));
        double[] lk = {ahead[0] - eye[0], ahead[1] - eye[1], ahead[2] - eye[2]};
        int[] w = e.tunnels().way().get(along);
        double[] mid = {w[0] + 0.5, w[1] + 0.5, w[2] + 0.5};
        var cells = e.tunnels().cells();
        Tremor.LOGGER.info("depth: sight bar {} from cell {}: eye in cell {} {} {}, server {}, rule at eye {}, rule at middle {}",
                bar.crossing().at(), along, String.format(java.util.Locale.ROOT, "%.2f", eye[0] - Math.floor(eye[0])),
                String.format(java.util.Locale.ROOT, "%.2f", eye[1] - Math.floor(eye[1])),
                String.format(java.util.Locale.ROOT, "%.2f", eye[2] - Math.floor(eye[2])), lit,
                tremor.core.depth.DepthSight.lights(cells, bar, eye, lk), tremor.core.depth.DepthSight.lights(cells, bar, mid, lk));
        if (lit) {
            e.barLogged |= 1L << n;
        }
    }

    /**
     * Whether the beam falls on any of a block (its point nearest the beam's axis in the cone): a stain on the wall of a
     * tunnel one block wide lies a whole block off the axis by its middle, so testing the middle missed every wall close
     * by, which is where the ink is seen giving way.
     */
    private static boolean inBeamBlock(ServerPlayer player, BlockPos b) {
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        Vec3 axis = eye.add(look.scale(Math.max(0, Vec3.atCenterOf(b).subtract(eye).dot(look))));
        Vec3 near = new Vec3(Math.max(b.getX(), Math.min(b.getX() + 1, axis.x)), Math.max(b.getY(), Math.min(b.getY() + 1, axis.y)),
                Math.max(b.getZ(), Math.min(b.getZ() + 1, axis.z)));
        return inBeam(player, near, UV_REACH);
    }

    /** Whether {@code at} lies in the ultraviolet's cone within {@code reach}, whatever stands between. */
    private static boolean inBeam(ServerPlayer player, Vec3 at, double reach) {
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        return tremor.core.depth.DepthSight.inBeam(new double[]{eye.x, eye.y, eye.z}, new double[]{look.x, look.y, look.z},
                new double[]{at.x, at.y, at.z}, reach);
    }

    /**
     * The ink running ahead of the oil gives way to the ultraviolet too (the owner: "when one shines on them, they also
     * disappear"): every stain still coming over rock in the beam is put back in time, two ticks a tick, so the client,
     * which draws a stain by how near its time is, shrinks it pixel by pixel the reverse of how it grew, until it is
     * gone; out of the light it grows again. A vein's trail likewise. Rock already turned to oil stays.
     */
    private static void sear(Event e, ServerPlayer player, long now) {
        // The client draws a stain over its last 24 ticks: put that far off, it is gone.
        int window = 24;
        for (var due : e.stainDue.entrySet()) {
            BlockPos b = due.getKey();
            if (due.getValue() > now && due.getValue() < now + window && inBeamBlock(player, b)) {
                due.setValue(Math.min(due.getValue() + 2, now + window));
            }
        }
        for (var mark : e.trails.entrySet()) {
            if (inBeamBlock(player, mark.getKey())) {
                mark.setValue(Math.min(mark.getValue() + 2, now));
            }
        }
    }

    /**
     * The ultraviolet is on while the attack key is held with the lamp in hand and it has charge ({@link #onUvKey}).
     * Its charge runs down while it is on (spent, the beam is light again) and never comes back by
     * itself: it is wound back by hand, holding the use key with the lamp ({@link tremor.item.UvLampItem}), one second
     * of ultraviolet for {@link tremor.core.depth.DepthAct#crank} seconds of cranking. Winding gives no light (to see
     * meanwhile is what the plain lamp in the other hand is for) and the ultraviolet cannot be used; the client slows
     * the player's swim and whirs the generator.
     */
    private static void charge(Event e, ServerPlayer player) {
        boolean was = e.cranking;
        e.cranking = cranking(player);
        if (e.cranking != was) {
            Tremor.LOGGER.info("depth: cranking {}", e.cranking ? "on" : "off");
        }
        boolean uvWas = e.uv;
        e.uv = e.uvKey && !e.cranking && e.charge > 0 && lampInHand(player);
        if (e.cranking) {
            e.charge = Math.min(1, e.charge + 0.05 / (e.act.crank() * e.act.charge()));
        } else if (e.uv) {
            e.charge -= 0.05 / e.act.charge();
            if (e.charge <= 0) {
                e.charge = 0;
                e.uv = false;
                crankHint(e, player, false);
            }
        }
        if (e.uv != uvWas) {
            Tremor.LOGGER.info("depth: the lantern on {}", e.uv ? "ultraviolet" : "light");
        }
        if (!e.uvHinted && hasLamp(player)) {
            e.uvHinted = true;
            player.displayClientMessage(Component.translatable("tremor.depth.uv_hint", Component.keybind("key.attack")), true);
        }
        // The charge on the lamp itself, for its slot's bar and its lens (written in steps, not every tick).
        for (net.minecraft.world.item.ItemStack stack : player.getInventory().items) {
            if (stack.is(tremor.item.TremorItems.UV_LAMP.get()) && Math.abs(tremor.item.UvLampItem.charge(stack) - e.charge) > 0.015
                    || stack.is(tremor.item.TremorItems.UV_LAMP.get()) && (e.charge == 0 || e.charge == 1)
                    && tremor.item.UvLampItem.charge(stack) != (float) e.charge) {
                tremor.item.UvLampItem.charge(stack, (float) e.charge);
            }
        }
    }

    /** The crank's key, by its real binding, in the game's own manner (as it says which key dismounts): the first
     * time the charge runs out, and again whenever the ultraviolet is wanted with none left ({@code again}). */
    private static void crankHint(Event e, ServerPlayer player, boolean again) {
        if (!e.crankHinted || again) {
            e.crankHinted = true;
            player.displayClientMessage(Component.translatable("tremor.depth.crank_hint", Component.keybind("key.use")), true);
        }
    }

    /** Whether the player holds the use key with the lamp in hand. */
    public static boolean cranking(net.minecraft.world.entity.player.Player player) {
        return player.isUsingItem() && player.getUseItem().is(tremor.item.TremorItems.UV_LAMP.get());
    }

    /** Whether the player has the ultraviolet lamp with them. */
    public static boolean hasLamp(net.minecraft.world.entity.player.Player player) {
        return player.getInventory().contains(new net.minecraft.world.item.ItemStack(tremor.item.TremorItems.UV_LAMP.get()));
    }

    /** Whether the plain lamp is in the player's main hand or off hand: the ordinary beam shines only then. */
    static boolean holdsPlainLamp(net.minecraft.world.entity.player.Player player) {
        return player.getMainHandItem().is(tremor.item.TremorItems.LAMP.get())
                || player.getOffhandItem().is(tremor.item.TremorItems.LAMP.get());
    }

    /** How bright the plain lamp shines where it floats, let go (its block's light). */
    static final int FLOATING_LAMP_LIGHT = 15;

    /**
     * The plain lamp as the player arrives: not given, but floating lit in the water a few blocks in front of where they
     * look, an item they swim to and pick up as any other (its glow the first thing seen in the dark).
     */
    private static void floatLamp(Event e, ServerPlayer player, ServerLevel level) {
        // One plain lamp per player per run: an arrival made again (a totem's restart) while the player still carries
        // the first, or while it floats, floats no second one.
        if (player.getInventory().contains(new net.minecraft.world.item.ItemStack(tremor.item.TremorItems.LAMP.get()))
                || e.floating.stream().anyMatch(i -> !i.isRemoved() && i.getItem().is(tremor.item.TremorItems.LAMP.get()))) {
            Tremor.LOGGER.info("depth: the player has the plain lamp already, none floated");
            return;
        }
        Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
        Vec3 flat = new Vec3(look.x, 0, look.z).lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : new Vec3(look.x, 0, look.z).normalize();
        if (e.direct) {
            // At the hole it floats beside the start, off to the side of the way in (swimming into the hole for it
            // would begin the tunnels).
            flat = new Vec3(-e.facing[1], 0, e.facing[0]);
        }
        Vec3 at = eye;
        for (double d = 4.5; d >= 1; d -= 0.5) {
            Vec3 p = eye.add(flat.scale(d)).add(0, -0.3, 0);
            if (level.getBlockState(BlockPos.containing(p)).getCollisionShape(level, BlockPos.containing(p)).isEmpty()) {
                at = p;
                break;
            }
        }
        var item = new net.minecraft.world.entity.item.ItemEntity(level, at.x, at.y, at.z,
                new net.minecraft.world.item.ItemStack(tremor.item.TremorItems.LAMP.get()), 0, 0, 0);
        item.setPickUpDelay(10);
        floating(e, item); // marked before it joins, so the stale-lamp check lets it in
        level.addFreshEntity(item);
        Tremor.LOGGER.info("depth: the lamp floats at {} {} {}", String.format(java.util.Locale.ROOT, "%.1f", at.x),
                String.format(java.util.Locale.ROOT, "%.1f", at.y), String.format(java.util.Locale.ROOT, "%.1f", at.z));
    }

    /** A lamp let go floats where it is: it neither sinks nor rises, nor goes away by itself. */
    private static void floating(Event e, net.minecraft.world.entity.item.ItemEntity item) {
        item.setNoGravity(true);
        item.setUnlimitedLifetime();
        item.addTag(LAMP_TAG);
        item.addTag(e.runTag);
        e.floating.add(item);
    }

    /**
     * The lamps floating, let go: each held where it is (a throw glides to a stop, nothing rises to the roof), and the
     * plain lamp's light where it floats, in the beam's own way (a light block in its water or air).
     */
    private static void floatingLampLights(Event e, ServerLevel level, Map<BlockPos, Integer> wanted) {
        e.floating.removeIf(item -> item.isRemoved() || item.level() != level);
        for (var item : e.floating) {
            if (item.getItem().is(tremor.item.TremorItems.LAMP.get())) {
                BlockPos pos = BlockPos.containing(item.position().add(0, 0.2, 0));
                if (!e.keep.contains(pos)) {
                    wanted.merge(pos, FLOATING_LAMP_LIGHT, Math::max);
                }
            }
        }
    }

    /**
     * The lamps floating are held still every tick: held only with the beam (every other tick), the water's lift in
     * between added up and a lamp rose four blocks in a minute.
     */
    private static void holdFloating(Event e) {
        for (var item : e.floating) {
            Vec3 v = item.getDeltaMovement();
            item.setDeltaMovement(v.x * 0.5, 0, v.z * 0.5);
        }
    }

    /** The mark of a lamp let go in a run (besides its run's own, {@link Event#runTag}). */
    private static final String LAMP_TAG = "tremor_depth_lamp";

    /**
     * A lamp of a finished run is never met again: one left floating in a chunk that unloaded outlived the run in the
     * save, out of the cleanup's reach; when its chunk loads, a lamp that belongs to no running run is discarded.
     */
    public static void onEntityJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent join) {
        var tags = join.getEntity().getTags();
        if (!join.getLevel().isClientSide() && tags.contains(LAMP_TAG) && (event == null || !tags.contains(event.runTag))) {
            join.setCanceled(true);
        } else if (!join.getLevel().isClientSide() && join.getLevel().dimension() == KEY
                && join.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item && item.getOwner() == null) {
            // The trial's furniture lying loose (lanterns dropped by earlier runs' endings, saved in the Depth), and
            // outside a run any lamp left from before lamps were marked: never picked up.
            var stack = item.getItem();
            if (stack.is(Blocks.LANTERN.asItem()) || stack.is(Blocks.BARREL.asItem()) || stack.is(Blocks.GLOW_LICHEN.asItem())
                    || event == null && (stack.is(tremor.item.TremorItems.LAMP.get()) || stack.is(tremor.item.TremorItems.UV_LAMP.get()))) {
                join.setCanceled(true);
            }
        }
    }

    /**
     * Nothing of the trial's own furniture ends up in the player's pack: no block in the Depth drops anything (a
     * lantern whose support has gone, broken by hand, or anything the run unbuilds).
     */
    public static void onBlockDrops(net.neoforged.neoforge.event.level.BlockDropsEvent drops) {
        if (drops.getLevel().dimension() == KEY) {
            if (!drops.getDrops().isEmpty()) {
                Tremor.LOGGER.info("depth: {} at {} dropped nothing", drops.getState(), drops.getPos());
            }
            drops.setCanceled(true);
        }
    }

    /** A lamp dropped during a run floats where it was let go and can be picked up again. */
    public static void onItemToss(net.neoforged.neoforge.event.entity.item.ItemTossEvent toss) {
        var stack = toss.getEntity().getItem();
        if (event != null && event.player.equals(toss.getPlayer().getUUID())
                && (stack.is(tremor.item.TremorItems.LAMP.get()) || stack.is(tremor.item.TremorItems.UV_LAMP.get()))) {
            floating(event, toss.getEntity());
        }
    }

    /** Whether the player holds the ultraviolet lamp in their main hand. */
    public static boolean lampInHand(net.minecraft.world.entity.player.Player player) {
        return player.getMainHandItem().is(tremor.item.TremorItems.UV_LAMP.get());
    }

    /**
     * The attack key held or let go with the lamp in hand, as the client tells it ({@link tremor.network.TremorUvPayload}):
     * the lantern shines ultraviolet for as long as it is held and the lamp has charge, as any item is used by holding
     * a button; let go, it is the ordinary beam again.
     */
    public static void onUvKey(net.minecraft.world.entity.player.Player player, boolean held) {
        if (event != null && event.player.equals(player.getUUID()) && event.playing && event.phase == Phase.INSIDE
                && player instanceof ServerPlayer sp) {
            setUvKey(event, sp, held);
        }
    }

    private static void setUvKey(Event e, ServerPlayer player, boolean held) {
        if (held && !e.uvKey && e.charge < 0.05 && lampInHand(player)) {
            crankHint(e, player, true);
        }
        e.uvKey = held;
    }

    /**
     * Whether the debug status lines ("depth: CHASE" and so on, for the autotest's waitfor) are shown in the action bar;
     * a film turns them off ({@code /tremor depth quiet on}) so that none stands in its frames. They are logged anyway.
     */
    private static boolean quiet;

    private static void status(ServerPlayer player, String part) {
        if (!quiet) {
            player.displayClientMessage(Component.literal("depth: " + part), true);
        }
    }

    /** The look's switches over the skin ({@link TremorDepthPayload#VOXEL}, ...), for the owner to compare. */
    private static int lookFlags;

    private static int lookFlag(CommandContext<CommandSourceStack> ctx, int flag, boolean on, String said)
            throws CommandSyntaxException {
        lookFlags = on ? lookFlags | flag : lookFlags & ~flag;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (event != null && event.player.equals(player.getUUID())) {
            send(event, player);
        }
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: " + said), false);
        return 1;
    }

    private static int glowCommand(CommandContext<CommandSourceStack> ctx, boolean on) {
        glow = on;
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: the oil's glow under ultraviolet " + (on ? "on" : "off")),
                false);
        return 1;
    }

    /** {@code /tremor depth uv}: for a film's script, as if the attack key were pressed and held, or let go if held. */
    private static int uvCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = event;
        if (e == null || !e.playing || e.phase != Phase.INSIDE || !e.player.equals(player.getUUID())) {
            ctx.getSource().sendFailure(Component.literal("Not in the Depth's play"));
            return 0;
        }
        setUvKey(e, player, !e.uvKey);
        return 1;
    }

    /** Where along the way a point in cells is: the index of the nearest cell of the way within two cells, or -1. */
    private static int along(Event e, double[] c) {
        java.util.List<int[]> way = e.tunnels().way();
        int best = -1;
        double bestD = 4;
        for (int i = 0; i < way.size(); i++) {
            int[] w = way.get(i);
            double d = Math.pow(w[0] + 0.5 - c[0], 2) + Math.pow(w[1] + 0.5 - c[1], 2) + Math.pow(w[2] + 0.5 - c[2], 2);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /**
     * The cell of the tunnels the creature goes for: the one the player is in, or (in a pocket's air, half out of a
     * cell) the nearest open one round them.
     */
    private static long target(Event e, ServerPlayer player) {
        Map<Long, Integer> cells = e.tunnels().cells();
        Vec3 centre = player.position().add(0, player.getBbHeight() / 2, 0);
        double[] c = e.cells(centre);
        long best = DepthOil.NONE;
        double bestD = Double.MAX_VALUE;
        for (int da = -1; da <= 1; da++) {
            for (int db = -1; db <= 1; db++) {
                for (int dk = -1; dk <= 1; dk++) {
                    int a = (int) Math.floor(c[0]) + da, b = (int) Math.floor(c[1]) + db, k = (int) Math.floor(c[2]) + dk;
                    long key = DepthTunnels.key(a, b, k);
                    int kind = cells.getOrDefault(key, -1);
                    if (kind != DepthTunnels.WATER && kind != DepthTunnels.POCKET_AIR && kind != DepthTunnels.POCKET_LIGHT
                            && kind != DepthTunnels.ROOM_AIR) {
                        continue;
                    }
                    double d = Math.pow(a + 0.5 - c[0], 2) + Math.pow(b + 0.5 - c[1], 2) + Math.pow(k + 0.5 - c[2], 2);
                    if (d < bestD) {
                        bestD = d;
                        best = key;
                    }
                }
            }
        }
        return best;
    }

    /**
     * The creature's body in the world: the cells it fills now hold the mod's oil (real blocks of it, so the tunnel
     * there is opaque black), the cells its tail has left are what they were again (water where it came through rock),
     * and every block of rock beside its body, or in its way, turns black for the rest of the run.
     */
    private static void oil(Event e, ServerLevel level) {
        java.util.Set<BlockPos> now = new java.util.HashSet<>();
        for (long c : bodyCells(e)) {
            now.add(e.cell(c));
        }
        for (BlockPos pos : e.body) {
            if (!now.contains(pos)) {
                BlockState was = e.under.remove(pos);
                place(level, pos, was == null ? Blocks.WATER.defaultBlockState() : was);
            }
        }
        BlockState oil = tremor.block.TremorBlocks.OIL.get().defaultBlockState();
        for (BlockPos pos : now) {
            if (e.body.contains(pos)) {
                continue;
            }
            BlockState here = level.getBlockState(pos);
            // Rock it came through, or the lantern's light, is water once it has gone.
            e.under.put(pos, e.airLights.remove(pos) ? Blocks.AIR.defaultBlockState()
                    : here.isAir() || here.is(Blocks.LANTERN) || here.is(Blocks.LIGHT) && !ownLight(here) ? here : Blocks.WATER.defaultBlockState());
            place(level, pos, oil);
            if (!here.isAir() && here.getFluidState().isEmpty() && !here.is(Blocks.LIGHT)) {
                Tremor.LOGGER.info("depth: the oil comes through the rock at {} {} {}", pos.getX(), pos.getY(), pos.getZ());
            }
            e.built.add(pos);
            // The rock beside it goes black patch by patch, each block after its own delay, never as a ring.
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos b = pos.relative(d);
                schedule(e, level, b, level.getGameTime() + Math.round(20 * (STAIN_DABS
                        + tremor.core.depth.DepthLook.stainDelay(b.getX(), b.getY(), b.getZ(), e.seed))));
            }
        }
        e.body.clear();
        e.body.addAll(now);
        if (e.oil != null) {
            veins(e, level);
        }
        stainDue(e, level);
        long black = e.oil == null ? DepthOil.NONE : e.oil.blackening();
        if (black != DepthOil.NONE) {
            stain(e, level, e.cell(black));
        }
    }

    /** Every cell of oil in the tunnels now: the pursuer's body and the oils barring crossings. */
    private static java.util.List<Long> bodyCells(Event e) {
        java.util.List<Long> out = new java.util.ArrayList<>();
        if (e.oil != null) {
            out.addAll(e.oil.body());
        }
        if (e.hunt != null) {
            for (var bar : e.hunt.bars()) {
                out.addAll(bar.filled());
            }
        }
        return out;
    }

    /** The rock whose time has come goes black. */
    private static void stainDue(Event e, ServerLevel level) {
        for (var it = e.stainDue.entrySet().iterator(); it.hasNext(); ) {
            var due = it.next();
            if (due.getValue() <= level.getGameTime()) {
                stain(e, level, due.getKey());
                it.remove();
            }
        }
    }

    /**
     * Whether the oil's veins run ahead of it as trails of smears over the rock ({@code /tremor depth oil veins trail},
     * the default) or as whole blocks going black ahead of it ({@code blocks}, the first way, perhaps for a fright in
     * the chase).
     */
    private static boolean veinTrails = true;

    private static int veinsCommand(CommandContext<CommandSourceStack> ctx, boolean trails) {
        veinTrails = trails;
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: the oil's veins as " + (trails ? "trails" : "blocks")),
                false);
        return 1;
    }

    /**
     * Whether the stain inks every texel of a block before the block turns ({@code /tremor depth oil fill full}, the
     * default) or lands loose, in big splats, the block turning once about three quarters of it is inked
     * ({@code loose}, tried and kept as an option). The client draws it; the times are the same.
     */
    private static boolean fullFill = true;

    private static int fillCommand(CommandContext<CommandSourceStack> ctx, boolean full) {
        fullFill = full;
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: the oil's stain " + (full ? "filling every pixel" : "landing loose")),
                false);
        return 1;
    }

    /** Rock on a vein ahead of the oil: a trail marked over it, or the block scheduled to go black, by the veins' way. */
    private static boolean vein(Event e, ServerLevel level, BlockPos b, long at) {
        if (!veinTrails) {
            schedule(e, level, b, at);
            return true;
        }
        e.trails.putIfAbsent(b.immutable(), level.getGameTime());
        return false;
    }

    /** The stains coming and the veins' trails, in pairs: a place and the tick it goes black, or minus the tick a trail
     * was marked at; only those within {@code reach} of {@code near}. */
    private static long[] stainPairs(Event e, BlockPos near, double reach) {
        java.util.List<Long> pairs = new java.util.ArrayList<>();
        for (var due : e.stainDue.entrySet()) {
            if (pairs.size() < 800 && due.getKey().distSqr(near) < reach * reach) {
                pairs.add(due.getKey().asLong());
                pairs.add(due.getValue());
            }
        }
        for (var mark : e.trails.entrySet()) {
            if (pairs.size() < 1200 && mark.getKey().distSqr(near) < reach * reach) {
                pairs.add(mark.getKey().asLong());
                pairs.add(-mark.getValue());
            }
        }
        return pairs.stream().mapToLong(Long::longValue).toArray();
    }

    /** How long (seconds) the client dabs a block of rock with black before it goes black. */
    private static final double STAIN_DABS = 0.4;

    /**
     * The stain spreading over a flat wall, a film's: its front layer's blocks from the left edge as seen from where it
     * was built ({@code left} its bottom corner, {@code right} the way along it, {@code width} by {@code height}), the
     * game tick the oil reached its left edge, and which of its blocks have their time set.
     */
    private record Wall(BlockPos left, int[] right, int width, int height, long start, java.util.Set<BlockPos> set) {
    }

    /** The wall: how far in front of the eyes, how wide and high, and how long after it stands the oil reaches it. */
    private static final int WALL_AT = 7, WALL_WIDTH = 13, WALL_HEIGHT = 9;
    private static final double WALL_WAIT = 1;

    /**
     * {@code /tremor depth wall [lantern]}: a flat stone wall two blocks thick across the view in front of the player,
     * evenly lit by a plane of light blocks a block in front of it (with {@code lantern} only the player's own), and
     * the oil's stain spreading over it from its left edge as it does beside the oil creature (a film's: in the game
     * only the rock beside the creature's body and on its veins goes black). All of it water again when the run ends.
     */
    private static int wallCommand(CommandContext<CommandSourceStack> ctx, boolean lantern) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = event;
        if (e == null || e.phase != Phase.INSIDE || !e.player.equals(player.getUUID())) {
            ctx.getSource().sendFailure(Component.literal("Not in the Depth's scene"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        Vec3 look = player.getLookAngle();
        // Square to the view's nearest level axis, so the wall is flat to the camera.
        int[] toward = Math.abs(look.x) > Math.abs(look.z) ? new int[]{look.x > 0 ? 1 : -1, 0} : new int[]{0, look.z > 0 ? 1 : -1};
        int[] right = {-toward[1], toward[0]};
        BlockPos eye = BlockPos.containing(player.getEyePosition());
        BlockPos front = eye.offset(toward[0] * WALL_AT, 0, toward[1] * WALL_AT);
        BlockPos left = front.offset(-right[0] * (WALL_WIDTH / 2), -(WALL_HEIGHT / 2), -right[1] * (WALL_WIDTH / 2));
        BlockState light = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15).setValue(LightBlock.WATERLOGGED, true);
        for (int c = 0; c < WALL_WIDTH; c++) {
            for (int r = 0; r < WALL_HEIGHT; r++) {
                BlockPos at = left.offset(right[0] * c, r, right[1] * c);
                for (int deep = 0; deep < 2; deep++) {
                    BlockPos b = at.offset(toward[0] * deep, 0, toward[1] * deep);
                    place(level, b, Blocks.STONE.defaultBlockState());
                    e.built.add(b);
                }
                BlockPos lit = at.offset(-toward[0], 0, -toward[1]);
                place(level, lit, lantern ? Blocks.WATER.defaultBlockState() : light);
                e.built.add(lit);
                if (!lantern) {
                    e.keep.add(lit);
                }
            }
        }
        e.stainDue.clear();
        e.trails.clear();
        e.wall = new Wall(left, right, WALL_WIDTH, WALL_HEIGHT, level.getGameTime() + Math.round(20 * WALL_WAIT),
                new java.util.HashSet<>());
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: a wall, the oil coming over it"
                + (lantern ? " under the lantern alone" : "")), false);
        return 1;
    }

    /**
     * The wall's front moving from its left edge at the oil creature's speed: rock it has reached goes black after its
     * own delay (patch by patch, as beside the creature), rock on a vein within that vein's lead of it goes ahead, a
     * trail of dabs; the client is told the stains coming and when each goes black, as in the tunnels.
     */
    private static void wall(Event e, ServerPlayer player, ServerLevel level) {
        Wall w = e.wall;
        long now = level.getGameTime();
        double front = (now - w.start()) / 20.0 * DepthOil.SPEED;
        for (int c = 0; c < w.width() && front >= 0; c++) {
            for (int r = 0; r < w.height(); r++) {
                BlockPos b = w.left().offset(w.right()[0] * c, r, w.right()[1] * c);
                if (w.set().contains(b)) {
                    continue;
                }
                double ahead = c - front;
                if (ahead <= 0) {
                    schedule(e, level, b, now + Math.round(20 * (STAIN_DABS
                            + tremor.core.depth.DepthLook.stainDelay(b.getX(), b.getY(), b.getZ(), e.seed))));
                } else if (tremor.core.depth.DepthLook.vein(b.getX(), b.getY(), b.getZ(), e.seed)
                        && ahead <= tremor.core.depth.DepthLook.veinLead(b.getX(), b.getY(), b.getZ(), e.seed)) {
                    if (!vein(e, level, b, now + Math.round(20 * (STAIN_DABS + 0.6 * ahead / 5)))) {
                        continue; // only a trail: the block goes black when the oil itself comes
                    }
                } else {
                    continue;
                }
                w.set().add(b);
            }
        }
        stainDue(e, level);
        // Where the oil comes from: off the wall's left edge, at its middle height, in front of it.
        BlockPos from = w.left().offset(-w.right()[0] * 2, w.height() / 2, -w.right()[1] * 2);
        PacketDistributor.sendToPlayer(player, new TremorOilPayload(false, from.getX() + 0.5, from.getY() + 0.5,
                from.getZ() + 0.5, false, e.uv, false, (float) e.charge, -1, new long[0], pilot, glow,
                stainPairs(e, player.blockPosition(), 24), fullFill, false, Long.MIN_VALUE));
    }

    /** Rock at {@code pos} (if it is rock the stain can take) is to go black at game tick {@code at}, or sooner. */
    private static void schedule(Event e, ServerLevel level, BlockPos pos, long at) {
        BlockState here = level.getBlockState(pos);
        if (here.isAir() || !here.getFluidState().isEmpty() || here.is(Blocks.LIGHT)
                || here.is(tremor.block.TremorBlocks.OIL_MASS.get()) || !here.isSolid()) {
            return;
        }
        e.stainDue.merge(pos.immutable(), at, Math::min);
    }

    /**
     * The veins: rock on one of the run's vein paths within its lead (2 to 5 blocks) of the oil's head, toward the
     * player, and open to the tunnel, is stained ahead of the body, a trail of dabs before it fills.
     */
    private static void veins(Event e, ServerLevel level) {
        if (e.oil.inRock()) {
            return;
        }
        Vec3 head = e.world(e.oil.headPosition());
        BlockPos centre = BlockPos.containing(head);
        long now = level.getGameTime();
        for (int dx = -5; dx <= 5; dx++) {
            for (int dy = -5; dy <= 5; dy++) {
                for (int dz = -5; dz <= 5; dz++) {
                    BlockPos b = centre.offset(dx, dy, dz);
                    if (e.stainDue.containsKey(b) || e.trails.containsKey(b)
                            || !tremor.core.depth.DepthLook.vein(b.getX(), b.getY(), b.getZ(), e.seed)) {
                        continue;
                    }
                    double d = Math.sqrt(head.distanceToSqr(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5));
                    if (d > tremor.core.depth.DepthLook.veinLead(b.getX(), b.getY(), b.getZ(), e.seed)) {
                        continue;
                    }
                    boolean open = false;
                    for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
                        BlockState n = level.getBlockState(b.relative(dir));
                        open |= !n.getFluidState().isEmpty() || n.isAir();
                    }
                    if (open) {
                        vein(e, level, b, now + Math.round(20 * (STAIN_DABS + 0.6 * d / 5)));
                    }
                }
            }
        }
    }

    /** Rock at {@code pos} turns black (the creature's oil gone into it): the oil as a block. */
    private static void stain(Event e, ServerLevel level, BlockPos pos) {
        BlockState here = level.getBlockState(pos);
        if (here.isAir() || !here.getFluidState().isEmpty() || here.is(Blocks.LIGHT)
                || here.is(tremor.block.TremorBlocks.OIL_MASS.get()) || !here.isSolid()) {
            return;
        }
        place(level, pos, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
        e.built.add(pos);
        e.trails.remove(pos);
    }

    private static void sendOil(Event e, ServerPlayer player) {
        long[] body = bodyCells(e).stream().mapToLong(c -> e.cell(c).asLong()).toArray();
        if (e.oil == null) {
            PacketDistributor.sendToPlayer(player, new TremorOilPayload(false, 0, 0, 0, false, e.uv, false,
                    (float) e.charge, e.collapse, body, pilot, glow, stainPairs(e, player.blockPosition(), 24), fullFill,
                    slowPilot, e.searAt));
            return;
        }
        Vec3 head = e.world(e.oil.headPosition());
        PacketDistributor.sendToPlayer(player, new TremorOilPayload(true, head.x, head.y, head.z, e.oil.inRock(), e.uv,
                e.held, (float) e.charge, e.collapse, body, pilot, glow, stainPairs(e, player.blockPosition(), 24), fullFill,
                slowPilot, e.searAt));
    }

    /** The barrel's slot the lamp lies in (the middle of its middle row). */
    public static final int LAMP_SLOT = 13;

    /** Water again wherever this run built (and wherever in the tunnels a falling block came to rest). */
    private static void unbuild(Event e, ServerLevel level) {
        for (BlockPos pos : e.built) {
            if (level.getBlockEntity(pos) instanceof net.minecraft.world.Container box) {
                box.clearContent(); // nothing spills out of the barrel when it goes
            }
            if (!level.getBlockState(pos).is(Blocks.WATER)) {
                level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
        if (e.collapse >= 0) {
            for (net.minecraft.world.entity.item.FallingBlockEntity fall : level.getEntitiesOfClass(
                    net.minecraft.world.entity.item.FallingBlockEntity.class,
                    new net.minecraft.world.phys.AABB(e.mouth).inflate(400))) {
                fall.discard();
            }
            for (long c : e.tunnels().cells().keySet()) {
                BlockPos pos = e.cell(c);
                if (!level.getBlockState(pos).is(Blocks.WATER)) {
                    level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
        for (var g : e.ground.entrySet()) {
            level.setBlock(g.getKey(), g.getValue(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        e.ground.clear();
        e.built.clear();
        e.keep.clear();
    }

    /** A light of the lantern's: waterlogged, unlike the dry light in a shelter's pocket, which it must never take. */
    private static boolean ownLight(BlockState state) {
        return state.is(Blocks.LIGHT) && state.getValue(LightBlock.WATERLOGGED);
    }

    private static void clearBeam(Event e, ServerLevel level) {
        // The lamps belong to the Depth: one let go is gone with the light.
        e.floating.forEach(net.minecraft.world.entity.Entity::discard);
        e.floating.clear();
        for (BlockPos pos : e.lights.keySet()) {
            unlight(e, level, pos);
        }
        e.lights.clear();
    }

    /** One of the lantern's lights put out: water again, or air again where it stood in air. */
    private static void unlight(Event e, ServerLevel level, BlockPos pos) {
        BlockState here = level.getBlockState(pos);
        if (ownLight(here)) {
            level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        } else if (e.airLights.remove(pos) && here.is(Blocks.LIGHT)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    private static void send(Event e, ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new TremorDepthPayload(e.phase == Phase.INSIDE ? e.start : -1,
                visibility, skin | lookFlags | eyeLook << 8, ARRIVE_X, ARRIVE_Y, ARRIVE_Z, eyeWidth, e.play, e.seed, e.chase, e.inTunnels));
    }

    // ---- the end ----

    /** Ends the event and moves its player back where they came from, the screen left as it is. */
    private static void bringBack(ServerPlayer player) {
        Event e = event;
        event = null;
        PacketDistributor.sendToPlayer(player, TremorDepthPayload.INACTIVE);
        if (e == null) {
            return;
        }
        ServerLevel level = player.server.getLevel(KEY);
        if (level != null) {
            clearBeam(e, level);
            unbuild(e, level);
        }
        ServerLevel back = player.server.getLevel(e.fromLevel);
        if (back == null) {
            back = player.server.overworld();
        }
        moving = true;
        try {
            player.teleportTo(back, e.fromPos.x, e.fromPos.y, e.fromPos.z, Set.of(), player.getYRot(), player.getXRot());
        } finally {
            moving = false;
        }
        player.removeEffect(MobEffects.WATER_BREATHING);
        dropLamp(player);
        player.setDeltaMovement(Vec3.ZERO);
        player.hurtMarked = true;
        player.resetFallDistance();
        player.setAirSupply(player.getMaxAirSupply());
    }

    /** Ends the event where the player is, the lantern put out. */
    private static void drop(ServerPlayer player) {
        Event e = event;
        event = null;
        ServerLevel level = player.server.getLevel(KEY);
        if (e != null && level != null) {
            clearBeam(e, level);
            unbuild(e, level);
        }
        PacketDistributor.sendToPlayer(player, TremorDepthPayload.INACTIVE);
        blackout(player, false, 0);
        dropLamp(player);
    }

    /** The lamps belong to the Depth: they are gone from the player's things when the run ends. */
    private static void dropLamp(ServerPlayer player) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).is(tremor.item.TremorItems.UV_LAMP.get()) || inv.getItem(i).is(tremor.item.TremorItems.LAMP.get())) {
                inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent logout) {
        if (event != null && event.player.equals(logout.getEntity().getUUID())
                && logout.getEntity() instanceof ServerPlayer player) {
            bringBack(player);
        }
    }

    public static void onLivingDeath(LivingDeathEvent death) {
        if (event != null && event.player.equals(death.getEntity().getUUID())
                && death.getEntity() instanceof ServerPlayer player) {
            drop(player);
        }
    }

    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent change) {
        if (!moving && event != null && event.player.equals(change.getEntity().getUUID())
                && change.getFrom() == KEY && change.getEntity() instanceof ServerPlayer player) {
            drop(player);
        }
    }

    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent stopping) {
        Event e = event;
        ServerLevel level = stopping.getServer().getLevel(KEY);
        if (e != null && level != null) {
            // Before the level is saved: no light or shelter left standing in the water.
            clearBeam(e, level);
            unbuild(e, level);
        }
        event = null;
    }

    private static void blackout(ServerPlayer player, boolean dark, int fadeTicks) {
        PacketDistributor.sendToPlayer(player, new TremorBlackoutPayload(dark, fadeTicks));
    }
}
