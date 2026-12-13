package tremor.depth;

import tremor.network.TremorNetwork;
import net.minecraftforge.event.TickEvent;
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
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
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
 * The Depth, a prototype of the first frame of 1.5.0's second act, one event per run of the trial ({@link TrialRuns},
 * each in its own region, slot 0 at today's places; the dev settings here are one for all runs), entered by a debug command
 * (or from the end of the wasteland) and kept only in memory: water with no bottom and no sky, the player's lantern
 * finding nothing; then a creature too vast to see whole comes out of the dark beside them, slides, opens an eye on
 * them, and goes. The client plays the scene from the time it started ({@link TremorDepthPayload},
 * {@link tremor.core.depth.DepthMotion}); here the player is moved there and back under black, kept breathing, and
 * carries the lantern: a few waterlogged light blocks along the way they look, moved as the view moves.
 */
public final class Depth {
    public static final ResourceKey<Level> KEY =
            ResourceKey.create(Registries.DIMENSION, new ResourceLocation(Tremor.MODID, "depth"));

    /** The water's surface (the flat world's 199 blocks of water over its bedrock). */
    public static final double SURFACE_Y = 200;
    /**
     * Where the player arrives (slot 0's: a run's own is shifted by its slot): 90 blocks under the surface (so that swimming straight up is no way out:
     * {@link tremor.client.depth.DepthClient} slows it more and more over the last 35), 109 over the floor.
     */
    public static final double ARRIVE_X = 0.5, ARRIVE_Y = SURFACE_Y - 90, ARRIVE_Z = 0.5;
    static final int FADE_IN_TICKS = 20;
    /** Dark after the move, for the chunks around to arrive. */
    static final int ARRIVE_TICKS = 30;
    static final int FADE_OUT_TICKS = 20;
    /** How near the creature's front is to the mouth of the shelter the player is at when the server says NEAR. */
    private static final double NEAR = 8;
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

    /** The events by their run's id. */
    private static final Map<Integer, Event> events = new java.util.LinkedHashMap<>();
    /** True while this class moves its player across dimensions, so that the move does not end the event. */
    private static boolean moving;
    private static int visibility = 48;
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
    /** Whether the pursuer stays at the hole ({@code /tremor depth hold}): a film's, for a scene at an oil in front alone. */
    private static boolean holdOil;
    /** Whether the next run starts at the wall's hole, the first frame and the route skipped ({@code tunnels}). */
    private static boolean nextDirect;
    /**
     * Whether the next run's first frame is the creature swimming up out of the dark ({@code /tremor depth opening up},
     * the default) or the old one, its flank found beside the player ({@code old}).
     */
    private static boolean nextUp = true;
    /**
     * The first act's autopilot, a script's tool for the proof ({@code /tremor depth autopilot flawless|slow|off}): the
     * client swims the player along the route as a flawless player would, or a slow one (0 off, 1, 2).
     */
    private static int autopilot;

    /**
     * What belongs to one member of a run, apart from the run's own scene (the seed, the route, the creature, the
     * tunnels and the oil): who they are and their home, their body's peace, the air they took in each shelter, their
     * lantern and its lights, the lamps they let go, how their run ended for
     * them. One per run for now.
     */
    private static final class Member {
        final UUID player;
        final ResourceKey<Level> fromLevel;
        final Vec3 fromPos;
        /** Decompression sickness: rising too fast or too high in the open water. */
        final tremor.core.depth.DepthBends bends = new tremor.core.depth.DepthBends();
        /** What the player is told when brought back at the end of a run in play. */
        String said;
        /** A totem of undying answered a killing blow: the stage begins again ({@link #saved}). An oil barring a
         * crossing caught them, not the pursuer (for the death's message). */
        boolean saved, barred;
        /** The lantern's lights now, by place, and their levels. */
        final Map<BlockPos, Integer> lights = new HashMap<>();
        /** Those of the lantern's lights that stand in air (dry, like a pocket's own, so told apart by place). */
        final java.util.Set<BlockPos> airLights = new java.util.HashSet<>();
        /** Whether the lantern is on ultraviolet, what is left of its charge (0..1), and whether it holds the oil now. */
        boolean uv, held;
        /** Whether the attack key is held with the lamp (the client says so), which the ultraviolet shines for. */
        boolean uvKey;
        /** The lamps floating in the water, let go (the plain one given so on arrival, or either dropped). */
        final java.util.List<net.minecraft.world.entity.item.ItemEntity> floating = new java.util.ArrayList<>();
        double charge = 1;
        /** Whether the player is cranking the lamp's generator now (holding the use key with it). */
        boolean cranking;
        /** Whether the player has been told the ultraviolet's key (on first having the lamp) and the crank's (when the
         * charge first ran out): once each a run, in the action bar, by the keys' real bindings. */
        boolean uvHinted, crankHinted;

        Member(UUID player, TrialRuns.Home home) {
            this.player = player;
            fromLevel = home.level();
            fromPos = home.pos();
        }
    }

    private static final class Event {
        final TrialRuns.Run run;
        final Member m;
        /** This run's arrival (the slot's shift of {@link #ARRIVE_X}, {@link #ARRIVE_Z}). */
        final double arriveX, arriveZ;
        final boolean play;
        /**
         * The route of this run: at first from the arrival, as the seed draws it; in play laid anew when the first
         * frame ends ({@link #layRoute}), from where the player is then, away from the creature.
         */
        final long seed;
        DepthRoute route;
        /** Where the route was laid from, its set-off yaw and first leg; a first leg of -1: the seed's own route. */
        double routeX, routeY, routeZ, routeYaw, routeFirst;
        /** The difficulty the route was laid on: it sets the legs. */
        int routeLegs = 3;
        /** The first frame: the creature swimming up ({@link DepthMotion#along}), and the way it swims once chosen. */
        final boolean up;
        double wayX = 1, wayZ;
        boolean wayChosen;
        /** Where the first frame is played: the arrival, and in play wherever the player goes meanwhile. */
        final tremor.core.depth.DepthAnchor anchor;
        /** Ticks the player has been out of bounds ({@link tremor.core.depth.DepthLunge}); the game tick the lunge
         * began, -1: not; and where under the player it rises (eased after them). */
        int outTicks;
        long lunge = -1;
        double lungeX, lungeZ, lookX = 1, lookZ;
        /** Game time the creature set off after the player along the route; -1: not yet. */
        long chase = -1;
        /** The creature hunting the player once it has set off ({@link tremor.core.depth.DepthHunt}). */
        tremor.core.depth.DepthHunt hunt;
        /** Game tick each shelter was eaten at, by its number; -1: not yet. */
        final long[] eaten = new long[DepthRoute.SHELTERS + 1];
        /**
         * Whether the player was a little past the creature's teeth last tick, not yet caught, and whether it was near
         * the mouth of the shelter they are at (a film's statuses).
         */
        boolean pastTeeth, near;
        /**
         * The shelter the player makes for (-1: none yet), the farthest one they have been at, and the game tick before
         * which the creature does not come to the mouth of the one they make for (fixed as they set out for it).
         */
        int making = -1, lastAt;
        long breathEnds;
        /** For the report: the least and the summed distance behind while the player swam, and over how many ticks. */
        double least = Double.MAX_VALUE, sumBehind;
        int swum, lastShelter;
        Phase phase = Phase.ENTERING;
        int ticks;
        long start = -1;
        String part = "";
        /** In play, past the first frame: the route has begun and the air is real. */
        boolean playing;
        /** Every block this run built in the water (shelters, the wall), to be water again at its end. */
        final java.util.Set<BlockPos> built = new java.util.LinkedHashSet<>(); // a set: the tunnels ask it of thousands of cells
        /**
         * What is left to build of the route laid in play ({@link #layRoute}), a few milliseconds a tick, nearest first;
         * the slowest tick of it (ns) and the ticks it took.
         */
        final java.util.ArrayDeque<Piece> laying = new java.util.ArrayDeque<>();
        long layWorst;
        int layTicks;
        /**
         * The oil creature's body and stains as last told to the client in full ({@link Depth#sendOil}; null: tell them
         * next), and over the second so far the longs of them a word of every tick would hold and those told.
         */
        long[] sentBody, sentStains;
        final long[] oilWord = new long[2];
        /** The chunks the route's pieces were built in, held by {@link Depth#ROUTE_TICKET} until the run is put away. */
        final java.util.Set<Long> routeChunks = new java.util.HashSet<>();
        /** A run at the hole being built under its black: the player's eyes as they arrived, where its lamp floats
         * from once the wall is there to float clear of; null otherwise. */
        Vec3 lampFrom;
        /** Whether its route waited for another run's build (logged once). */
        boolean waitedTurn;
        /** Lights this run built that the lantern must never take (the hole's). */
        final java.util.Set<BlockPos> keep = new java.util.HashSet<>();
        /** Each shelter's blocks by its number on the route, outside last. */
        final Map<Integer, java.util.List<BlockPos>> shelters = new HashMap<>();
        /** Started at the wall's hole ({@code /tremor depth tunnels}): no first frame, no route behind. */
        final boolean direct;
        /** When the player asked to skip the first frame ({@link #onSkip}), the screen going black meanwhile; 0: not. */
        long skipAt;
        /** A first trial's run: its player had never shone the ultraviolet as it began; its tunnels have the first
         * meeting's stretch ({@link DepthTunnels#MEET}). */
        final boolean first;
        /** The tunnels behind the hole (made when first wanted), the way into the hole, and the hole's mouth. */
        private DepthTunnels tunnels;
        /** The tunnels worked out off the server thread from the start (they hang on the seed alone; ~150 ms). */
        private java.util.concurrent.CompletableFuture<DepthTunnels> tunnelsAhead;
        int[] facing;
        BlockPos mouth;
        /** Game time the player swam into the hole; -1: not yet. */
        long inTunnels = -1;
        /** The oil creature, once it has set off from the hole. */
        DepthOil oil;
        /** The hunt's rules (the pursuer's pace and lurking, the oils barring crossings), from the hole on. */
        tremor.core.depth.DepthOilHunt oilHunt;
        /** How much the plain lamp's beam is dimmed this tick as the oil closes in ({@link tremor.core.depth.DepthLampFalter}). */
        double falter;
        /** The cell of the oil the ultraviolet sears now (a bar's front, or the pursuer's head), packed; or none. */
        long searAt = Long.MIN_VALUE;
        /** Seconds the pursuer has lurked under the pocket the player is in, for its ink creeping on. */
        double lurkFor;
        /** The barring oils whose first lighting has been logged (for the proof), by their index in the hunt's list. */
        long barLogged;
        /**
         * For the report, each barring oil's meeting with the player by its index in the hunt's list ({@link #meetBars}):
         * whether it has come in sight, been lit, been passed (bits), the seconds of light on it, the cells swum on with it
         * back in its side way and no light on it, and the cell of the way the player was in last tick.
         */
        long barSeen, barLitEver, barPassed;
        final double[] barLight = new double[8], barFree = new double[8];
        int barAlong = -1;
        /**
         * The first meeting ({@link #firstMeeting}): how far this run's time has come to a stop, 0..1 before it is eased
         * ({@link #pace}); 0 none, 1 stopping or stood still, 2 coming back; the air the player had as it began (none
         * is lost while it stands); and the ticks this run's own time has lost by it, and of those the whole ticks
         * that what waits on the game's ticks has been put off by.
         */
        double stop, lag;
        int stopping, stopAir;
        long lagTicks;
        /** The oil that stopped time at the first meeting (its index among the bars), and the one that, the lamp shone on
         * it, keeps out of the way until the player is through its crossing; -1 none. */
        int stopBar = -1, yieldBar = -1;
        /** This run's mark on its lamps let go, so that one met again after the run (in a chunk saved meanwhile) is
         * known for a stale one. */
        final String runTag = "tremor_depth_run_" + UUID.randomUUID();
        /** This run's numbers by the world's difficulty when it began. */
        final tremor.core.depth.DepthAct act;
        /** Game time the player's head came out of the water in the cave and the tunnel's mouth began to fall in; -1:
         * not yet. The blocks that fall, each with the second it goes at. */
        long collapse = -1;
        boolean sealed;
        /** Game time the player's head came out in the cave, and they stood on its floor out of the pool; -1: not yet. */
        long out = -1, leftPool = -1, leftRoom = -1;
        /** The wasteland's oil draining in over the tunnels ({@link #seep}): when the next knock in the roof and the next
         * sound of the draining come, and how many knocks there have been. */
        long seepAt = -1, drainAt = -1;
        int seeps;
        /** The climb out ({@link #junction}): the step the player last stood on, how far the oil was last told to close
         * over the eyes and how far it has (as the client's fade goes), and the tick the move to the shore is due at. */
        int stood;
        double oilAim, oilLevel;
        long cutAt = -1;
        /** Which pockets the player has left behind and the oil has reached (bits), for the report. */
        long leftPocket, oilPocket;
        /**
         * The cave closing behind the player ({@link #startCollapse}): its cells in the order they close and the game
         * tick each is due at, how many have come due, and those due that are not shut yet (tried every tick).
         */
        final java.util.List<BlockPos> closing = new java.util.ArrayList<>();
        final java.util.List<Long> closingAt = new java.util.ArrayList<>();
        int closingDue;
        final java.util.List<BlockPos> due = new java.util.ArrayList<>();
        /** The box round the cave and its way out with their rock, in cells (least a, b, k, most a, b, k), once wanted. */
        private int[] caveBox;
        /** The cells its body fills now, and what each held before the oil came. */
        final java.util.Set<BlockPos> body = new java.util.HashSet<>();
        /** Rock the oil's stain is coming to, and the game tick it goes black at (the client dabs it till then). */
        final Map<BlockPos, Long> stainDue = new HashMap<>();
        /** Rock the stain has turned black, and what it was; and black the light is burning off ({@link Depth#sear}). */
        final Map<BlockPos, BlockState> smeared = new HashMap<>(), burning = new HashMap<>();
        /** Seconds the light has stayed on each block of set black without a break, and the tick it last shone. */
        final Map<BlockPos, Double> heat = new HashMap<>();
        long searTick;
        /** The stain spreading over a wall ({@code /tremor depth wall}), or null. */
        Wall wall;
        /** Rock a vein's trail runs over ahead of the oil (its veins as trails), and the game tick it was marked at. */
        final Map<BlockPos, Long> trails = new HashMap<>();
        final Map<BlockPos, BlockState> under = new HashMap<>();
        /** The wall's rock fallen into the hole's mouth behind the player ({@link #shutMouth}): it stays when oil passes. */
        final Map<BlockPos, BlockState> shut = new HashMap<>();
        /** The ground the lamp room's rock was put over, to be put back when the run ends. */
        final Map<BlockPos, BlockState> ground = new HashMap<>();

        Event(ServerPlayer p, TrialRuns.Run run) {
            this.run = run;
            m = new Member(p.getUUID(), run.home(p.getUUID()));
            arriveX = ARRIVE_X + run.dx;
            arriveZ = ARRIVE_Z + run.dz;
            anchor = new tremor.core.depth.DepthAnchor(arriveX, ARRIVE_Y, arriveZ);
            this.play = nextPlay;
            this.seed = nextSeed != null ? nextSeed : new java.util.Random().nextLong();
            nextSeed = null;
            this.route = DepthRoute.of(seed, arriveX, ARRIVE_Y, arriveZ);
            long tunnelSeed = seed;
            boolean firstTrial = this.first = !usedUv(p);
            this.tunnelsAhead = java.util.concurrent.CompletableFuture.supplyAsync(() -> DepthTunnels.of(tunnelSeed, firstTrial));
            this.routeX = arriveX;
            this.routeY = ARRIVE_Y;
            this.routeZ = arriveZ;
            this.up = nextUp;
            this.direct = nextDirect;
            nextDirect = false;
            // A run at the hole keeps the seed's own route, known from the start; in play it is laid later.
            this.routeFirst = direct ? -1 : 0;
            this.facing = DepthWall.facing(route);
            int h = route.hole();
            this.mouth = BlockPos.containing(route.x(h), route.y(h), route.z(h));
            java.util.Arrays.fill(eaten, -1);
            this.act = tremor.core.depth.DepthAct.of(tremor.config.Difficulty.current().gameLevel(p.level().getDifficulty().getId()));
        }

        /** Lays the route anew, the wall's hole and the tunnels behind it with it. */
        void lay(DepthRoute r) {
            route = r;
            facing = DepthWall.facing(r);
            int h = r.hole();
            mouth = BlockPos.containing(r.x(h), r.y(h), r.z(h));
        }

        /** The cells of the broken opening round the hole's mouth that are not whole stone ({@link DepthWall#opened}). */
        private java.util.Set<Long> mouthCells;

        java.util.Set<Long> mouth() {
            if (mouthCells == null) {
                mouthCells = DepthWall.opened(seed);
            }
            return mouthCells;
        }

        DepthTunnels tunnels() {
            if (tunnels == null) {
                tunnels = tunnelsAhead != null ? tunnelsAhead.join() : DepthTunnels.of(seed, first);
            }
            return tunnels;
        }

        /** Whether the block {@code pos} lies in the cave or its way out, or in their rock ({@link #swallows}). */
        boolean inCave(BlockPos pos) {
            if (caveBox == null) {
                int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
                for (Map.Entry<Long, Integer> c : tunnels().cells().entrySet()) {
                    int kind = c.getValue();
                    if (kind == DepthTunnels.CAVE_AIR || kind == DepthTunnels.CAVE_LIGHT || kind == DepthTunnels.CAVE_WATER) {
                        int[] at = {DepthTunnels.a(c.getKey()), DepthTunnels.b(c.getKey()), DepthTunnels.k(c.getKey())};
                        for (int i = 0; i < 3; i++) {
                            box[i] = Math.min(box[i], at[i] - DepthTunnels.SHELL - 1);
                            box[i + 3] = Math.max(box[i + 3], at[i] + DepthTunnels.SHELL + 1);
                        }
                    }
                }
                caveBox = box;
            }
            double[] c = cells(Vec3.atCenterOf(pos));
            for (int i = 0; i < 3; i++) {
                int v = (int) Math.floor(c[i]);
                if (v < caveBox[i] || v > caveBox[i + 3]) {
                    return false;
                }
            }
            return true;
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

    /** The event of {@code player}, or null. */
    private static Event of(UUID player) {
        for (Event e : events.values()) {
            if (e.m.player.equals(player)) {
                return e;
            }
        }
        return null;
    }

    /** The event of the player giving a command, or null. */
    private static Event of(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        return player == null ? null : of(player.getUUID());
    }

    /**
     * Ends the event of {@code player}, returning it (or null). A route still being built gives the next run its turn
     * ({@link TrialRuns#build}).
     */
    private static Event remove(UUID player) {
        Event e = of(player);
        if (e != null) {
            events.remove(e.run.id);
            if (!e.laying.isEmpty()) {
                TrialRuns.built(e.run);
            }
        }
        return e;
    }

    /**
     * Whether a block broken at {@code pos} is swallowed ({@link Slides#refill}): in a run's cave, its way out or their
     * rock, once the player's head is out in the cave (the creature closed the tunnels behind them, and closes up
     * their digging too).
     */
    public static boolean swallows(ServerLevel level, BlockPos pos) {
        if (level.dimension() != KEY) {
            return false;
        }
        for (Event e : events.values()) {
            if (e.out >= 0 && e.phase == Phase.INSIDE && e.inCave(pos)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the Depth holds {@code run} now: playing it, or still putting back what it built. */
    public static boolean holds(TrialRuns.Run run) {
        return events.containsKey(run.id) || puttingAway(run);
    }

    /** Whether what {@code run} built is still being put back ({@link #putAway}). */
    static boolean puttingAway(TrialRuns.Run run) {
        for (PutAway p : putting) {
            if (p.run == run) {
                return true;
            }
        }
        return false;
    }

    public static boolean is(Level level) {
        return level.dimension() == KEY;
    }

    // ---- commands ----

    /** {@code /tremor depth enter [visibility] [scene] | leave | status | look <visibility> | at <seconds>} ... */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("depth")
                .then(Commands.literal("enter").executes(ctx -> enter(ctx, true)).then(settings(Depth::enterCommand, true)))
                .then(Commands.literal("look").then(settings(Depth::lookCommand, false)))
                .then(Commands.literal("at").then(Commands.argument("seconds", DoubleArgumentType.doubleArg(0, 200))
                        .executes(Depth::atCommand)))
                .then(Commands.literal("chase").then(Commands.argument("seconds", DoubleArgumentType.doubleArg(0, 600))
                        .executes(Depth::chaseCommand)))
                .then(Commands.literal("autopilot")
                        .then(Commands.literal("off").executes(ctx -> autopilotCommand(ctx, 0)))
                        .then(Commands.literal("flawless").executes(ctx -> autopilotCommand(ctx, 1)))
                        .then(Commands.literal("slow").executes(ctx -> autopilotCommand(ctx, 2)))
                        .then(Commands.literal("run").executes(ctx -> autopilotCommand(ctx, 3)))
                        .then(Commands.literal("walk").executes(ctx -> autopilotCommand(ctx, 4)))
                        .then(Commands.literal("back").executes(ctx -> autopilotCommand(ctx, 5)))
                        .then(Commands.literal("jump").executes(ctx -> autopilotCommand(ctx, 6)))
                        .then(Commands.literal("naive").executes(ctx -> autopilotCommand(ctx, 7)))
                        .then(Commands.literal("dodge").executes(ctx -> autopilotCommand(ctx, 8)))
                        .then(Commands.literal("graze").executes(ctx -> autopilotCommand(ctx, 9)))
                        .then(Commands.literal("flinch").executes(ctx -> autopilotCommand(ctx, 10)))
                        .then(Commands.literal("bump").executes(ctx -> autopilotCommand(ctx, 11)))
                        .then(Commands.literal("brush").executes(ctx -> autopilotCommand(ctx, 12))))
                .then(Commands.literal("opening")
                        .then(Commands.literal("up").executes(ctx -> openingCommand(ctx, true)))
                        .then(Commands.literal("old").executes(ctx -> openingCommand(ctx, false))))
                .then(DepthFilmCommand.command())
                .then(Commands.literal("seed").then(Commands.argument("seed", LongArgumentType.longArg())
                        .executes(Depth::seedCommand)))
                .then(Commands.literal("tunnels").executes(ctx -> tunnelsCommand(ctx, null))
                        .then(Commands.argument("seed", LongArgumentType.longArg())
                                .executes(ctx -> tunnelsCommand(ctx, LongArgumentType.getLong(ctx, "seed")))))
                .then(Commands.literal("way").then(Commands.argument("index", IntegerArgumentType.integer(0, 400))
                        .executes(Depth::wayCommand)))
                .then(Commands.literal("climb").executes(Depth::climbCommand))
                .then(Commands.literal("refill")
                        .then(Commands.literal("smooth").executes(ctx -> refillCommand(ctx, Slides.Look.SMOOTH)))
                        .then(Commands.literal("hunt").executes(ctx -> refillCommand(ctx, Slides.Look.HUNT))))
                .then(Commands.literal("seep").executes(ctx -> {
                    // A film's: the roof knocks ahead of the player now ({@link #seep}).
                    Event e = of(ctx);
                    if (e == null || e.inTunnels < 0) {
                        ctx.getSource().sendFailure(Component.literal("Not in the tunnels"));
                        return 0;
                    }
                    e.seepAt = 0;
                    return 1;
                }))
                .then(Commands.literal("uv").executes(Depth::uvCommand))
                .then(Commands.literal("newcomer").executes(Depth::newcomerCommand))
                .then(Commands.literal("hold").executes(ctx -> {
                    holdOil = !holdOil;
                    ctx.getSource().sendSuccess(() -> Component.literal("The Depth: the pursuer "
                            + (holdOil ? "stays at the hole" : "sets off as ever")), false);
                    return 1;
                }))
                .then(Commands.literal("breathe").then(Commands.argument("seconds", IntegerArgumentType.integer(1, 600))
                        .executes(ctx -> {
                            // A film's: water breathing without its icon or swirls, for a long wait in the tunnels.
                            ctx.getSource().getPlayerOrException().addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING,
                                    IntegerArgumentType.getInteger(ctx, "seconds") * 20, 0, false, false, false));
                            return 1;
                        })))
                .then(Commands.literal("quiet")
                        // The older switch of the same words, kept for the scripts that use it (/tremor status).
                        .then(Commands.literal("on").executes(ctx -> {
                            tremor.command.ScriptStatus.set(false);
                            return 1;
                        }))
                        .then(Commands.literal("off").executes(ctx -> {
                            tremor.command.ScriptStatus.set(true);
                            return 1;
                        })))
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
                .then(Commands.literal("tail")
                        .then(Commands.literal("on").executes(ctx -> lookFlag(ctx, TremorDepthPayload.TAIL_OFF, false, "tail on")))
                        .then(Commands.literal("off").executes(ctx -> lookFlag(ctx, TremorDepthPayload.TAIL_OFF, true, "tail off")))
                        .then(Commands.argument("blocks", IntegerArgumentType.integer(1, 255)).executes(ctx -> {
                            int blocks = IntegerArgumentType.getInteger(ctx, "blocks");
                            lookFlags &= ~(0xFF << 17);
                            return lookFlag(ctx, blocks << 17, true, "the tail sheds " + blocks + " blocks a second");
                        })))
                .then(Commands.literal("leave").executes(Depth::leaveCommand))
                .then(Commands.literal("status").executes(Depth::statusCommand));
    }

    private interface Run {
        int run(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException;
    }

    /**
     * {@code <visibility>}, kept for the next scene too, then {@code run}; with {@code modes}, a last {@code scene} may
     * follow (the first frame alone, as the older films want it).
     */
    private static ArgumentBuilder<CommandSourceStack, ?> settings(Run run, boolean modes) {
        ArgumentBuilder<CommandSourceStack, ?> vis = Commands.argument("visibility", IntegerArgumentType.integer(8, 160))
                .executes(ctx -> settings(ctx, run, true));
        if (modes) {
            vis.then(Commands.literal("scene").executes(ctx -> settings(ctx, run, false)));
        }
        return vis;
    }

    private static int settings(CommandContext<CommandSourceStack> ctx, Run run, boolean play)
            throws CommandSyntaxException {
        visibility = IntegerArgumentType.getInteger(ctx, "visibility");
        nextPlay = play;
        return run.run(ctx);
    }

    private static int enterCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return enter(ctx, nextPlay);
    }

    private static int enter(CommandContext<CommandSourceStack> ctx, boolean play) throws CommandSyntaxException {
        nextPlay = play;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (player.server.getLevel(KEY) == null) {
            ctx.getSource().sendFailure(Component.literal("The Depth dimension is missing"));
            return 0;
        }
        // The player's own run if they are in one (a film's way in from the wasteland), else one of their own.
        TrialRuns.Run run = TrialRuns.of(player);
        if (run == null) {
            run = TrialRuns.open(player);
        }
        if (run == null || events.containsKey(run.id)) {
            ctx.getSource().sendFailure(Component.literal("The Depth is already in use"));
            return 0;
        }
        events.put(run.id, new Event(player, run));
        blackout(player, true, FADE_IN_TICKS);
        ctx.getSource().sendSuccess(() -> Component.literal("Into the Depth: visibility " + visibility
                + (play ? ", play" : ", the scene alone")), false);
        return 1;
    }

    /**
     * Into the Depth from a screen already black (the end of the wasteland), the way back being where the player came
     * from before that: the move is now, the scene starts once the chunks around have come. The run is the one handed
     * on from the wasteland; false (nothing done) if the Depth holds it already or is missing.
     */
    public static boolean enterFromDark(ServerPlayer player, TrialRuns.Run run) {
        if (events.containsKey(run.id) || player.server.getLevel(KEY) == null) {
            return false;
        }
        nextPlay = true;
        Event e = new Event(player, run);
        e.ticks = FADE_IN_TICKS - 1;
        events.put(run.id, e);
        return true;
    }

    private static int lookCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event ev = of(player.getUUID());
        if (ev != null) {
            send(ev, player);
        }
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: visibility " + visibility), false);
        return 1;
    }

    /** Sets the creature on its way as if it had set off {@code seconds} ago (a film's shortcut). */
    private static int chaseCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = of(player.getUUID());
        if (e == null || !e.playing || e.phase != Phase.INSIDE) {
            ctx.getSource().sendFailure(Component.literal("Not on the Depth's route"));
            return 0;
        }
        double seconds = DoubleArgumentType.getDouble(ctx, "seconds");
        startHunt(e, player, player.level().getGameTime() - Math.round(seconds * 20),
                seconds * tremor.core.depth.DepthHunt.pace(tremor.core.chase.ChasePace.of(tremor.config.Difficulty.current()
                        .gameLevel(player.level().getDifficulty().getId()))) * DepthRoute.SWIM);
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
        Event e = of(player.getUUID());
        if (e == null || !e.play || e.phase != Phase.INSIDE) {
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

    /**
     * Stands the player on the cave's floor at the foot of its way out, looking up it at its top (a film's shortcut, from
     * the cave: the stair is climbed with the game's own keys from there).
     */
    private static int climbCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = of(player.getUUID());
        java.util.List<int[]> climb = e == null ? java.util.List.of() : e.tunnels().climb();
        if (e == null || e.phase != Phase.INSIDE || climb.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("No way out to climb here"));
            return 0;
        }
        int[] foot = climb.get(0);
        // Up the stair itself, not toward its landing, which turns aside: the middle of the steps under its top one.
        int below = foot[1] - 1 + DepthTunnels.CLIMB - 1;
        double[] top = climb.stream().filter(c -> c[1] <= below).map(c -> new double[]{c[0] + 0.5, c[1] - 1.0, c[2] + 0.5})
                .reduce(new double[3], (a, b) -> new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]});
        long n = climb.stream().filter(c -> c[1] <= below).count();
        Vec3 from = e.world(new double[]{foot[0] + 0.5, foot[1] - 1 + 0.01, foot[2] + 0.5}); // its first cell is over the floor
        Vec3 to = e.world(new double[]{top[0] / n, top[1] / n, top[2] / n});
        Vec3 d = to.subtract(from.add(0, player.getEyeHeight(), 0));
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
        player.teleportTo(player.serverLevel(), from.x, from.y, from.z, Set.of(), yaw, pitch);
        player.setDeltaMovement(Vec3.ZERO);
        Tremor.LOGGER.info("depth: at the foot of the way out at {}, looking up it at {}", from, to);
        return 1;
    }

    /**
     * {@code /tremor depth refill smooth|hunt}: how a block broken after the tunnels comes back, for the owner to
     * compare ({@link Slides.Look}).
     */
    private static int refillCommand(CommandContext<CommandSourceStack> ctx, Slides.Look look) {
        Slides.refill = look;
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: a block broken after the tunnels comes back "
                + (look == Slides.Look.HUNT ? "hunting for its look" : "smoothly")), false);
        return 1;
    }

    private static int autopilotCommand(CommandContext<CommandSourceStack> ctx, int mode) throws CommandSyntaxException {
        autopilot = mode;
        // Told at once, for the wasteland's runner too (it reads it from the same payload).
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event ev = of(player.getUUID());
        if (ev != null) {
            sendHunt(ev, player);
        } else {
            TremorNetwork.sendToPlayer(player, new tremor.network.TremorHuntPayload(false, 0, 0, 0, 1, 0, 0, new long[0],
                    -1, 0, 0, 0, 0, 0, 1, 0, 1, mode, 3));
        }
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: autopilot "
                + new String[]{"off", "flawless", "slow", "run (wasteland)", "walk (wasteland)", "back (wasteland)",
                "jump (wasteland)", "naive", "dodge (wasteland)", "graze (wasteland)", "flinch (wasteland)",
                "bump (wasteland)", "brush (wasteland)"}[mode]),
                false);
        return 1;
    }

    private static int openingCommand(CommandContext<CommandSourceStack> ctx, boolean up) {
        nextUp = up;
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: the next first frame "
                + (up ? "with the creature swimming up" : "the old one, its flank beside the player")), false);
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
        return at(ctx, DoubleArgumentType.getDouble(ctx, "seconds"));
    }

    /** The scene played on from {@code seconds} in (also the film's phases, {@link DepthFilmCommand}). */
    static int at(CommandContext<CommandSourceStack> ctx, double seconds) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = of(player.getUUID());
        if (e == null || e.phase != Phase.INSIDE) {
            ctx.getSource().sendFailure(Component.literal("Not in the Depth's scene"));
            return 0;
        }
        e.start = player.level().getGameTime() - Math.round(seconds * 20);
        send(e, player);
        return 1;
    }

    private static int leaveCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (of(player.getUUID()) == null) {
            ctx.getSource().sendFailure(Component.literal("Not in the Depth"));
            return 0;
        }
        bringBack(player);
        blackout(player, false, FADE_OUT_TICKS);
        return 1;
    }

    /** {@code /tremor depth status}: the asking player's run (or the only one), then every run. */
    private static int statusCommand(CommandContext<CommandSourceStack> ctx) {
        Event e = of(ctx);
        if (e == null && events.size() == 1) {
            e = events.values().iterator().next();
        }
        String text;
        if (e == null) {
            text = "Depth: no event; visibility " + visibility;
        } else {
            double t = e.phase != Phase.INSIDE && e.start < 0 ? 0 : (ctx.getSource().getLevel().getGameTime() - e.start) / 20.0;
            Vec3 at = ctx.getSource().getPosition();
            text = String.format(java.util.Locale.ROOT, "Depth: %s, %s at %.1f s, visibility %d, lantern %d lights, player at %.1f %.2f %.1f",
                    e.phase, part(e, t), t, visibility, e.m.lights.size(), at.x, at.y, at.z);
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
                    Vec3 me = ctx.getSource().getPosition();
                    text += String.format(java.util.Locale.ROOT, "; the creature %.1f s on its way, %.1f blocks behind at %.2f b/s",
                            tc, e.hunt == null ? Double.NaN : e.hunt.behind(me.x, me.y + 0.9, me.z),
                            e.hunt == null ? 0 : e.hunt.speed());
                }
                DepthTunnels tn = e.tunnels();
                text += String.format(java.util.Locale.ROOT, "; tunnels from the hole at %d %d %d facing %d %d: pockets %s,"
                                + " forks %s, loops %s",
                        e.mouth.getX(), e.mouth.getY(), e.mouth.getZ(), e.facing[0], e.facing[1],
                        java.util.Arrays.toString(tn.pockets()), java.util.Arrays.toString(tn.forks()),
                        tn.loops().stream().map(java.util.Arrays::toString).toList());
            }
        }
        if (!events.isEmpty()) {
            text += "\n" + TrialRuns.describe();
        }
        String said = text;
        ctx.getSource().sendSuccess(() -> Component.literal(said), false);
        return 1;
    }

    /** The name of the part of the run at {@code t}: the first frame's, then in play the route's. */
    private static String part(Event e, double t) {
        if (!e.play || t < DepthMotion.END) {
            return DepthMotion.phase(t, e.up);
        }
        return e.chase < 0 ? "ROUTE" : "CHASE";
    }

    // ---- the timeline ----

    public static void onServerTick(TickEvent.ServerTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        putAway(LAY_NANOS);
        for (Event e : java.util.List.copyOf(events.values())) {
            tick(e, tick.getServer());
        }
    }

    private static void tick(Event e, MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayer(e.m.player);
        ServerLevel level = server.getLevel(KEY);
        if (player == null || level == null) {
            // Gone without the logout's way home: what the run built is put away all the same.
            remove(e.m.player);
            if (level != null) {
                clearBeam(e, level);
                unbuild(e, level);
            }
            return;
        }
        if (e.m.saved) {
            again(e, player, level);
            return;
        }
        e.ticks++;
        holdFloating(e);
        switch (e.phase) {
            case ENTERING -> {
                if (e.ticks == FADE_IN_TICKS && e.play && e.direct && (!TrialRuns.build(e.run) || puttingAway(e.run))) {
                    // A run at the hole is built under its black: once no other run builds, and its slot's last run
                    // (a totem's restart: this very run) is all put away.
                    e.ticks--;
                    break;
                }
                if (e.ticks == FADE_IN_TICKS) {
                    moving = true;
                    try {
                        // The player's own view is kept: the mod never turns their head. A run at the hole puts them
                        // three blocks out from it, their eyes level with it.
                        Vec3 to = e.direct ? Vec3.atCenterOf(e.mouth).add(-3 * e.facing[0], -1.62, -3 * e.facing[1])
                                : new Vec3(e.arriveX, ARRIVE_Y, e.arriveZ);
                        player.teleportTo(level, to.x, to.y, to.z, Set.of(), player.getYRot(), player.getXRot());
                    } finally {
                        moving = false;
                    }
                    player.setDeltaMovement(Vec3.ZERO);
                    player.resetFallDistance();
                    breathe(player);
                    tremor.advancement.TremorTriggers.fire(tremor.advancement.TremorTriggers.DEPTH, player);
                    if (e.direct) {
                        // A run at the hole starts whole, whatever the last run left of the player.
                        player.setHealth(player.getMaxHealth());
                        player.getFoodData().setFoodLevel(20);
                    }
                    // In play the route, the wall and the tunnels are laid when the chase begins (layRoute). A run at
                    // the hole has them all at once, built under its black a share a tick (in one tick it held the
                    // server 360-415 ms), the light waiting for them; its lamp floats once the wall stands.
                    if (e.play && e.direct) {
                        e.laying.addAll(shelterPieces(e, level, 1));
                        e.laying.addAll(wallPieces(e, level));
                        e.laying.addAll(tunnelPieces(e, level));
                        ticket(e, level, e.laying);
                        e.lampFrom = player.getEyePosition();
                    } else {
                        floatLamp(e, player, level, player.getEyePosition());
                    }
                    send(e, player);
                    if (e.play && e.direct) {
                        sendHunt(e, player);
                    }
                    break;
                }
                if (!e.laying.isEmpty()) {
                    lay(e, level, BLACK_NANOS);
                }
                if (e.lampFrom != null && e.laying.isEmpty()) {
                    floatLamp(e, player, level, e.lampFrom);
                    e.lampFrom = null;
                }
                if (e.ticks == FADE_IN_TICKS + ARRIVE_TICKS && (!e.laying.isEmpty() || e.lampFrom != null)) {
                    e.ticks--; // the black held until the run at the hole stands whole
                } else if (e.ticks == FADE_IN_TICKS + ARRIVE_TICKS) {
                    blackout(player, false, FADE_OUT_TICKS);
                    e.phase = Phase.INSIDE;
                    // A run at the hole begins where the first frame ends.
                    e.start = level.getGameTime() - (e.direct ? Math.round(DepthMotion.END * 20) : 0);
                    send(e, player);
                }
            }
            case INSIDE -> {
                if (e.skipAt != 0 && level.getGameTime() - e.skipAt >= SKIP_DARK) {
                    // Under the black: the first frame at its end, the route laid as after it, the screen back.
                    e.skipAt = 0;
                    e.start = level.getGameTime() - Math.round(DepthMotion.END * 20);
                    send(e, player);
                    blackout(player, false, SKIP_LIGHT);
                }
                double t = (level.getGameTime() - e.start) / 20.0;
                String part = part(e, t);
                if (!part.equals(e.part)) {
                    e.part = part;
                    // For the autotest's waitfor; hidden on a film shot with the HUD off.
                    status(player, part);
                    Tremor.LOGGER.info("depth: {} at {} s, the player at {}, the scene round {}", part,
                            String.format(java.util.Locale.ROOT, "%.1f", t), String.format(java.util.Locale.ROOT,
                                    "%.1f %.1f %.1f", player.getX(), player.getY(), player.getZ()),
                            String.format(java.util.Locale.ROOT, "%.1f %.1f %.1f", e.anchor.x(1), e.anchor.y(1), e.anchor.z(1)));
                }
                if (e.ticks % 20 == 0 && !(e.play && t >= DepthMotion.END)) {
                    breathe(player);
                }
                if (e.play && !e.playing && !e.direct) {
                    // In play the first frame goes with the player (DepthAnchor), wherever they swim meanwhile.
                    Vec3 c = player.position().add(0, player.getBbHeight() / 2, 0);
                    e.anchor.step(c.x, c.y, c.z, e.wayX, e.wayZ, t >= DepthMotion.WAY_AT);
                }
                if (e.ticks % BEAM_TICKS == 0) {
                    beam(e, player, level);
                }
                if (e.up && !e.wayChosen && !e.direct && t >= DepthMotion.WAY_AT) {
                    chooseWay(e, player);
                }
                boolean laidNow = false;
                if (e.play && t >= DepthMotion.END && !e.playing && (e.direct || layTurn(e))) {
                    // The first frame is over: from here the air is vanilla's, running down under water as always.
                    e.playing = true;
                    player.removeEffect(MobEffects.WATER_BREATHING);
                    if (!e.direct) {
                        layRoute(e, player, level);
                        laidNow = true;
                    }
                }
                if (!e.laying.isEmpty() && !laidNow) { // the laying's tick has had its share: the pieces from the next
                    lay(e, level, LAY_NANOS);
                }
                if (e.play && !e.direct && e.inTunnels < 0 && e.phase == Phase.INSIDE) {
                    bends(e, player, level);
                    bounds(e, player, level);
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
                    String said = e.m.said;
                    // Being taken is a death (TrialRules), dealt under the black: the game's own death ends the run
                    // (onLivingDeath), a totem begins the stage again (saved). Home unharmed only where no blow is dealt.
                    if (said != null && !"You got out".equals(said) && TrialRules.take(player, e.lunge >= 0 ? TrialRules.BELOW
                            : e.inTunnels < 0 ? TrialRules.DEPTH : e.m.barred ? TrialRules.BAR : TrialRules.OIL)) {
                        return;
                    }
                    bringBack(player);
                    if ("You got out".equals(said) && tremor.wasteland.BellyEnding.enterFromDark(player, e.run)) {
                        return; // first the belly's ending, under the same black; home after it
                    }
                    blackout(player, false, FADE_OUT_TICKS);
                    if (said != null) {
                        tremor.command.ScriptStatus.chat(player, said);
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
        // The plain lamp falters as the oil closes in behind (the owner could not tell when to turn): its beam flickers
        // and dims, more the nearer it is, never quite out; the client flickers its lens and its sputter by the same.
        e.falter = plain && !e.m.uv && e.oilHunt != null ? tremor.core.depth.DepthLampFalter.dim(
                tremor.core.depth.DepthLampFalter.strength(e.oilHunt.behind()), level.getGameTime() - e.lagTicks, e.seed) : 0;
        for (int n = 0; n < BEAM_AT.length && (e.m.uv || plain); n++) {
            BlockPos pos = BlockPos.containing(eye.add(look.scale(Math.max(0.3, Math.min(BEAM_AT[n], open)))));
            if (!e.keep.contains(pos)) {
                wanted.merge(pos, e.m.uv ? UV_LEVEL[n] : tremor.core.depth.DepthLampFalter.level(BEAM_LEVEL[n], e.falter),
                        Math::max);
            }
        }
        floatingLampLights(e, level, wanted);
        eyeLights(e, player, level, wanted);
        for (Map.Entry<BlockPos, Integer> old : e.m.lights.entrySet()) {
            if (!wanted.containsKey(old.getKey())) {
                unlight(e, level, old.getKey());
            }
        }
        e.m.lights.clear();
        for (Map.Entry<BlockPos, Integer> want : wanted.entrySet()) {
            BlockPos pos = want.getKey();
            BlockState here = level.getBlockState(pos);
            boolean dry = here.isAir() || e.m.airLights.contains(pos) && here.is(Blocks.LIGHT);
            BlockState light = Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, want.getValue())
                    .setValue(LightBlock.WATERLOGGED, !dry);
            if (here == light) {
                e.m.lights.put(pos, want.getValue());
            } else if (dry || here.is(Blocks.WATER) && here.getFluidState().isSource() || ownLight(here)) {
                level.setBlock(pos, light, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                e.m.lights.put(pos, want.getValue());
                if (dry) {
                    e.m.airLights.add(pos);
                }
            }
        }
    }

    /**
     * The lantern's light kept out of the body: while the first frame lasts, the lantern lights no place deeper than a
     * block under the creature's skin (so the funnel's throat is black by real lack of light). The eye itself casts no
     * light.
     */
    private static void eyeLights(Event e, ServerPlayer player, ServerLevel level, Map<BlockPos, Integer> wanted) {
        double t = (level.getGameTime() - e.start) / 20.0;
        if (t >= DepthMotion.END || e.chase >= 0) {
            return;
        }
        var pose = tremor.core.depth.DepthChase.scene(t, e.anchor.x(1), e.anchor.y(1), e.anchor.z(1), visibility, e.up,
                e.wayX, e.wayZ);
        wanted.keySet().removeIf(p -> {
            double[] b = pose.body(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
            return tremor.core.depth.DepthBody.outside(b[0], b[1], b[2]) < -1;
        });
    }

    /** The block at a point of the body's space. */
    private static BlockPos blockAt(tremor.core.depth.DepthChase.Pose pose, double u, double v, double w) {
        double[] f = pose.f(), up = pose.up(), side = pose.side();
        return BlockPos.containing(pose.x() - u * f[0] + v * up[0] + w * side[0],
                pose.y() - u * f[1] + v * up[1] + w * side[1], pose.z() - u * f[2] + v * up[2] + w * side[2]);
    }

    // ---- the play: the first frame's way, the route, the bounds ----

    /** How far the creature's way is turned from straight at the player (degrees), so that its flank crosses their view. */
    static final double WAY_SLANT = 30;

    /**
     * The way the creature swims up in the first frame, chosen at {@link DepthMotion#WAY_AT}, the latest moment it is
     * still beyond sight: toward the player from where they face now (level, by their yaw alone: looking straight up
     * or down they still face a way), slanted so
     * that its flank, passing on one side, crosses the line they look along some 25 blocks out: it comes out of the dark
     * in front of them, a darkness blotting out the water's glow, and slides past.
     */
    private static void chooseWay(Event e, ServerPlayer player) {
        Vec3 look = Vec3.directionFromRotation(0, player.getYRot());
        double l = Math.hypot(look.x, look.z);
        if (l > 1e-3) {
            double lx = look.x / l, lz = look.z / l;
            for (double slant : new double[]{WAY_SLANT, -WAY_SLANT}) {
                double a = Math.toRadians(slant), c = Math.cos(a), s = Math.sin(a);
                double dx = -lx * c + lz * s, dz = -lx * s - lz * c;
                // Its flank lies on its side (-dz, dx): the look must lean toward that side to meet it.
                if (lx * -dz + lz * dx > 0) {
                    e.wayX = dx;
                    e.wayZ = dz;
                    break;
                }
            }
        }
        e.wayChosen = true;
        sendHunt(e, player);
        Tremor.LOGGER.info("depth: the creature swims up from yaw {}", String.format(java.util.Locale.ROOT, "%.0f",
                Math.toDegrees(Math.atan2(e.wayX, -e.wayZ))));
    }

    /**
     * The first shelter is this much short of the visibility when the route is laid: far off, but near enough that its
     * light is not lost in the fog (at 6 short it was).
     */
    static final double FIRST_SHORT_OF_SIGHT = 14;
    /**
     * The highest a route may start: its shelters then lie no higher than 32 under the surface, where swimming up into
     * one is still hardly slowed ({@code DepthClient}: the water holds a player from 35 under it and lets nobody past
     * 25). A player hanging there has the first shelter some 16 to 36 blocks under them.
     */
    static final double ROUTE_TOP = SURFACE_Y - 50;
    /**
     * The farthest from the run's arrival a route may start (blocks, level). The first frame has no bounds: one who
     * swims on all through it (77 s, a sprint-swim's 430 blocks; a riptide trident much farther) has the route laid
     * this far from the arrival toward them: the bounds are the route's ({@link #bounds}, 64 blocks round it), so out
     * of them the Depth comes up from below for them, and no run's Depth reaches past 500 and a route's 700 from its
     * arrival.
     */
    static final double ROUTE_FROM_ARRIVAL = 500;

    /**
     * Lays the route as the first frame ends, from where the player is then (its depth kept within a band round the
     * arrival), setting off away from the side the creature went and will come back from, its first shelter at the
     * edge of sight; then builds the shelters, the wall and the tunnels, all beyond sight but the first, which comes
     * out of the fog.
     */
    private static void layRoute(Event e, ServerPlayer player, ServerLevel level) {
        long laid = System.nanoTime();
        Vec3 c = player.position().add(0, player.getBbHeight() / 2, 0);
        // The creature went off along its way (the old first frame's: the world's +x, its flank on the +z side), so
        // the route sets off back the way it came (the old: toward -z).
        double ax = e.up ? -e.wayX : 0, az = e.up ? -e.wayZ : -1;
        double off = Math.hypot(c.x - e.arriveX, c.z - e.arriveZ), keep = Math.min(1, ROUTE_FROM_ARRIVAL / Math.max(off, 1e-9));
        e.routeX = e.arriveX + (c.x - e.arriveX) * keep;
        e.routeY = Math.max(ARRIVE_Y - 25, Math.min(ROUTE_TOP, c.y)); // the depth band is one for every slot
        e.routeZ = e.arriveZ + (c.z - e.arriveZ) * keep;
        if (keep < 1) {
            Tremor.LOGGER.info("depth: {} blocks from the arrival at the first frame's end, the route laid {} from it",
                    String.format(java.util.Locale.ROOT, "%.0f", off), String.format(java.util.Locale.ROOT, "%.0f", ROUTE_FROM_ARRIVAL));
        }
        e.routeYaw = Math.atan2(ax, -az);
        e.routeLegs = tremor.config.Difficulty.current().gameLevel(level.getDifficulty().getId());
        e.routeFirst = DepthRoute.firstLeg(e.routeLegs, Math.max(20, visibility - FIRST_SHORT_OF_SIGHT));
        e.lay(DepthRoute.of(e.seed, e.routeX, e.routeY, e.routeZ, e.routeYaw, e.routeFirst, e.routeLegs));
        // A player who swam up under the surface, or far down, is over or under the depths a route keeps to. The
        // route then starts back from them along its way, so that its first shelter is as near them as it is to one at
        // its own depth, only steeply under or over them: its light is theirs to find wherever they are.
        double dy = e.route.y(1) - c.y, flat = Math.hypot(e.route.x(1) - e.routeX, e.route.z(1) - e.routeZ);
        double back = flat - Math.sqrt(Math.max(0, e.routeFirst * e.routeFirst - dy * dy));
        if (back > 0.5) {
            e.routeX -= ax * back;
            e.routeZ -= az * back;
            e.lay(DepthRoute.of(e.seed, e.routeX, e.routeY, e.routeZ, e.routeYaw, e.routeFirst, e.routeLegs));
        }
        // Mid-scene, so a few milliseconds a tick (it stalled the server 2 to 5 s at once): the first shelter now, whole,
        // as it is the one coming out of the fog; the rest, each piece whole, beyond sight, in the route's order.
        buildShelter(e, level, 1);
        e.laying.addAll(shelterPieces(e, level, 2));
        e.laying.addAll(wallPieces(e, level));
        e.laying.addAll(tunnelPieces(e, level));
        int chunks = ticket(e, level, e.laying);
        sendHunt(e, player);
        Tremor.LOGGER.info("depth: the route laid in {} ms, {} pieces to come in {} chunks", String.format(
                java.util.Locale.ROOT, "%.1f", (System.nanoTime() - laid) / 1e6), e.laying.size(), chunks);
        Tremor.LOGGER.info("depth: the route laid from {} {} {} toward yaw {}", String.format(java.util.Locale.ROOT, "%.1f", e.routeX),
                String.format(java.util.Locale.ROOT, "%.1f", e.routeY), String.format(java.util.Locale.ROOT, "%.1f", e.routeZ),
                String.format(java.util.Locale.ROOT, "%.0f", Math.toDegrees(e.routeYaw)));
    }

    /**
     * Decompression sickness ({@link tremor.core.depth.DepthBends}), kept here as the client keeps it for what it
     * shows: whole, it hurts, a point a second (the game's own hurt: its sound, its red flash).
     */
    private static void bends(Event e, ServerPlayer player, ServerLevel level) {
        double was = e.m.bends.sickness();
        double mid = player.getY() + player.getBbHeight() / 2;
        e.m.bends.step(mid, tremor.core.depth.DepthBends.top(e.route),
                tremor.core.depth.DepthBends.sheltered(e.route, player.getX(), mid, player.getZ()));
        if (e.m.bends.sickness() > 0 && was == 0) {
            Tremor.LOGGER.info("depth: the bends at {} ({} over the route's top)", String.format(java.util.Locale.ROOT,
                    "%.1f", player.getY()), String.format(java.util.Locale.ROOT, "%.1f", player.getY()
                    - tremor.core.depth.DepthBends.top(e.route)));
            status(player, "BENDS");
        }
        if (e.m.bends.sickness() >= 1 && level.getGameTime() % 20 == 0 && !player.isCreative() && !player.isSpectator()) {
            player.hurt(new net.minecraft.world.damagesource.DamageSource(level.registryAccess()
                    .registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE)
                    .getHolderOrThrow(TrialRules.DEPTH)), 1);
        }
    }

    /**
     * Out of bounds ({@link tremor.core.depth.DepthLunge#out}) for a few seconds, the creature comes up from below and
     * swallows the player: a rumble swelling from under them, then its head rising straight at them, maw first.
     */
    private static void bounds(Event e, ServerPlayer player, ServerLevel level) {
        long now = level.getGameTime();
        Vec3 c = player.position().add(0, player.getBbHeight() / 2, 0);
        if (e.lunge < 0) {
            // No bounds before the route is laid: until the creature has come, looked and left, a player who strays
            // is simply where that happens (DepthAnchor). After it the bounds are the route's.
            boolean laid = e.routeFirst > 0;
            e.outTicks = laid && tremor.core.depth.DepthLunge.out(c.x, c.y, c.z, e.route, e.arriveX, e.arriveZ)
                    ? e.outTicks + 1 : 0;
            if (e.outTicks < tremor.core.depth.DepthLunge.OUT_FOR * 20) {
                return;
            }
            e.lunge = now;
            e.lungeX = c.x;
            e.lungeZ = c.z;
            Vec3 look = player.getLookAngle();
            if (Math.hypot(look.x, look.z) > 1e-3) {
                e.lookX = look.x;
                e.lookZ = look.z;
            }
            Tremor.LOGGER.info("depth: out of bounds at {} {} {}: it comes up from below", String.format(java.util.Locale.ROOT,
                    "%.1f", c.x), String.format(java.util.Locale.ROOT, "%.1f", c.y), String.format(java.util.Locale.ROOT, "%.1f", c.z));
        }
        double since = (now - e.lunge) / 20.0;
        // Straight under them, following them closely: nobody swims out from over it.
        double k = 1 - Math.exp(-0.05 / 0.25);
        e.lungeX += (c.x - e.lungeX) * k;
        e.lungeZ += (c.z - e.lungeZ) * k;
        // The rumble swelling from below is the client's (TrialCue.LUNGE_WARN), timed with what it draws.
        sendHunt(e, player);
        if (tremor.core.depth.DepthLunge.done(since)) {
            Tremor.LOGGER.info("depth: swallowed from below");
            report(e, now, "swallowed from below (out of bounds)");
            finish(e, player, level, "The Depth swallowed you", "CAUGHT");
        }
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
        if (e.lunge >= 0) {
            return; // coming up from below: nothing else hunts them now
        }
        if (e.chase < 0 && !e.direct) {
            // It sets off when the player reaches the first shelter, or after a while anyway: nobody waits it out.
            // Not before the route it hunts along is all there.
            if (e.laying.isEmpty() && (inShelter(e, player, 1)
                    || (now - e.start) / 20.0 - DepthMotion.END > SETS_OFF_ANYWAY)) {
                startHunt(e, player, now, 0);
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
            if (e.chase >= 0) {
                report(e, now, "reached the wall");
            }
            Tremor.LOGGER.info("depth: into the tunnels{}", e.chase < 0 ? "" : String.format(java.util.Locale.ROOT,
                    " %.1f s after the creature set off", (now - e.chase) / 20.0));
            status(player, "TUNNELS");
            send(e, player);
            return;
        }
        if (e.chase < 0) {
            return;
        }
        hunt(e, player, level);
    }

    /**
     * Sets the creature after the player ({@link tremor.core.depth.DepthHunt}): from beyond sight on the side away from
     * the way on (from the next shelter back past the one they are at), {@code nearer} blocks nearer than that (a
     * film's shortcut); {@code since} the game time it is taken to have set off at.
     */
    private static void startHunt(Event e, ServerPlayer player, long since, double nearer) {
        Vec3 c = player.position().add(0, player.getBbHeight() / 2, 0);
        double bx = e.route.x(1) - e.route.x(2), bz = e.route.z(1) - e.route.z(2);
        e.hunt = tremor.core.depth.DepthHunt.behind(c.x, c.y, c.z, bx, bz, visibility, nearer);
        e.chase = since;
        send(e, player);
        Tremor.LOGGER.info("depth: the creature sets off after the player");
    }

    /**
     * The creature hunting the player, each tick: it steers at them at its one pace (by the world's difficulty,
     * {@link tremor.core.depth.DepthHunt#pace}), never stopping: for the shelter they make for it slows early, so as to
     * come to its mouth only as a sprint-swimmer's breath there runs out ({@link tremor.core.depth.DepthHunt#due}),
     * eats every shelter it touches, and catches whoever gets well past its teeth.
     */
    private static void hunt(Event e, ServerPlayer player, ServerLevel level) {
        long now = level.getGameTime();
        Vec3 c = player.position().add(0, player.getBbHeight() / 2, 0);
        var tuning = tremor.core.chase.ChasePace.of(tremor.config.Difficulty.current().gameLevel(level.getDifficulty().getId()));
        int in = 0;
        for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
            if (e.eaten[i] < 0 && inShelter(e, player, i)) {
                in = i;
                e.lastShelter = Math.max(e.lastShelter, i);
            }
        }
        // The shelter they are at (in it, or climbing in or dropping out), else the next one not eaten past the farthest
        // they have been at: the one they make for. The time it gives them is fixed as they set out for it.
        int at = 0;
        for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
            double[] pocket = pocket(e, i);
            if (e.eaten[i] < 0 && tremor.core.depth.DepthHunt.underShelter(c.x, c.y, c.z, pocket[0], pocket[1], pocket[2])) {
                at = i;
            }
        }
        e.lastAt = Math.max(e.lastAt, at);
        int making = at;
        for (int i = e.lastAt + 1; making == 0 && i <= DepthRoute.SHELTERS; i++) {
            making = e.eaten[i] < 0 ? i : 0;
        }
        double[] shelter = making > 0 ? pocket(e, making) : null;
        if (making != e.making) {
            // None once it has eaten the one they were at or making for: it comes on.
            e.breathEnds = making > 0 && !(e.making > 0 && e.eaten[e.making] >= 0) ? now + Math.round(20
                    * tremor.core.depth.DepthHunt.due(tuning, c.x, c.y, c.z, shelter[0], shelter[1], shelter[2])) : now;
            e.making = making;
        }
        double left = (e.breathEnds - now) / 20.0;
        e.hunt.step(0.05, tuning, DepthRoute.SWIM, c.x, c.y, c.z, making > 0 ? tremor.core.depth.DepthHunt.ahead(shelter[0],
                shelter[1], shelter[2], e.route.x(making + 1) - e.route.x(making), e.route.z(making + 1) - e.route.z(making),
                left, at == making) : null);
        // Near the mouth of the shelter they are at: a film waits on this to leave in time.
        boolean near = at > 0 && at == making && e.hunt.toShelter(shelter[0], shelter[1], shelter[2])
                < tremor.core.depth.DepthHunt.STOP + NEAR;
        if (near && !e.near) {
            Tremor.LOGGER.info("depth: near the mouth of shelter {} {} s after it set off, {} s of its breath left", at,
                    String.format(java.util.Locale.ROOT, "%.1f", (now - e.chase) / 20.0),
                    String.format(java.util.Locale.ROOT, "%.1f", left));
            status(player, "NEAR");
        }
        e.near = near;
        for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
            double[] pocket = pocket(e, i);
            if (e.eaten[i] < 0 && e.hunt.touches(pocket[0], pocket[1], pocket[2], 1.5)) {
                e.eaten[i] = now;
                tremor.sound.TrialCues.shelterEaten(level, pocket[0], pocket[1], pocket[2]);
                Tremor.LOGGER.info("depth: the creature eats shelter {} {} s after it set off", i,
                        String.format(java.util.Locale.ROOT, "%.1f", (now - e.chase) / 20.0));
            }
        }
        double behind = e.hunt.behind(c.x, c.y, c.z);
        if (in == 0) {
            e.least = Math.min(e.least, behind);
            e.sumBehind += behind;
            e.swum++;
        }
        if ((now - e.chase) % 20 == 0) {
            Tremor.LOGGER.info("depth: hunt {} s, {} blocks behind (wanted {}), {} b/s, the player {}", (now - e.chase) / 20,
                    String.format(java.util.Locale.ROOT, "%.1f", behind),
                    String.format(java.util.Locale.ROOT, "%.1f", tremor.core.chase.ChasePace.wanted(tuning, DepthRoute.SWIM)),
                    String.format(java.util.Locale.ROOT, "%.2f", e.hunt.speed()),
                    (in > 0 ? "in shelter " + in : at > 0 ? "at shelter " + at : "swimming") + (making > 0 && left > 0
                            ? String.format(java.util.Locale.ROOT, ", %.1f s before it may come to shelter %d", left, making) : "")
                            + String.format(java.util.Locale.ROOT, " at %.1f %.1f %.1f, it at %.1f %.1f %.1f facing yaw %.1f pitch %.1f",
                            c.x, c.y, c.z, e.hunt.x(), e.hunt.y(), e.hunt.z(),
                            Math.toDegrees(Math.atan2(-e.hunt.heading()[0], e.hunt.heading()[2])),
                            Math.toDegrees(Math.asin(e.hunt.heading()[1]))));
        }
        sendHunt(e, player);
        // Past the ring of its teeth and not yet caught: a film waits on this to swim out at the last moment.
        double[] b = e.hunt.pose().body(c.x, c.y, c.z);
        boolean past = Math.hypot(b[1], b[2]) < tremor.core.depth.DepthChase.MAW_RIM
                && b[0] > tremor.core.depth.DepthChase.front(tremor.core.depth.DepthChase.MAW_RIM);
        if (past && !e.pastTeeth && !e.hunt.pose().catches(c.x, c.y, c.z)) {
            Tremor.LOGGER.info("depth: past its teeth {} s after it set off, {} blocks from being caught",
                    String.format(java.util.Locale.ROOT, "%.1f", (now - e.chase) / 20.0),
                    String.format(java.util.Locale.ROOT, "%.1f", tremor.core.depth.DepthChase.toCatch(b)));
            status(player, "TEETH");
        }
        e.pastTeeth = past;
        if (e.hunt.pose().catches(c.x, c.y, c.z)) {
            Tremor.LOGGER.info("depth: caught {} s after the creature set off, {}", String.format(java.util.Locale.ROOT,
                    "%.1f", (now - e.chase) / 20.0), in > 0 ? "in shelter " + in : "between shelters" + passed(e));
            report(e, now, "caught" + (in > 0 ? " in shelter " + in : passed(e)));
            finish(e, player, level, "The Depth swallowed you", "CAUGHT");
        }
    }

    /** Which shelter the player last breathed in (for the report), as " past shelter n" or nothing. */
    private static String passed(Event e) {
        return e.lastShelter > 0 ? " past shelter " + e.lastShelter : "";
    }

    /** One line for the proof's table: how the run ended and how close the creature came while the player swam. */
    private static void report(Event e, long now, String how) {
        Tremor.LOGGER.info("depth: hunt report: {}; least {} mean {} blocks behind; {} s after it set off", how,
                String.format(java.util.Locale.ROOT, "%.1f", e.swum == 0 ? Double.NaN : e.least),
                String.format(java.util.Locale.ROOT, "%.1f", e.swum == 0 ? Double.NaN : e.sumBehind / e.swum),
                String.format(java.util.Locale.ROOT, "%.1f", e.chase < 0 ? 0 : (now - e.chase) / 20.0));
    }

    /** The middle of shelter {@code i}'s pocket. */
    private static double[] pocket(Event e, int i) {
        return new double[]{Math.floor(e.route.x(i)) + DepthShelter.POCKET_X, Math.floor(e.route.y(i)) + DepthShelter.POCKET_Y,
                Math.floor(e.route.z(i)) + DepthShelter.POCKET_Z};
    }

    /** Where the server has the creature now (hunting, or rising from below), and the first frame's way and the route. */
    private static void sendHunt(Event e, ServerPlayer player) {
        tremor.core.depth.DepthChase.Pose p = null;
        if (e.lunge >= 0) {
            Vec3 c = player.position().add(0, player.getBbHeight() / 2, 0);
            p = tremor.core.depth.DepthLunge.pose((player.level().getGameTime() - e.lunge) / 20.0, e.lungeX, c.y, e.lungeZ,
                    e.lookX, e.lookZ);
        } else if (e.hunt != null) {
            p = e.hunt.pose();
        }
        TremorNetwork.sendToPlayer(player, new tremor.network.TremorHuntPayload(p != null,
                p == null ? 0 : p.x(), p == null ? 0 : p.y(), p == null ? 0 : p.z(),
                p == null ? 1 : (float) p.f()[0], p == null ? 0 : (float) p.f()[1], p == null ? 0 : (float) p.f()[2],
                e.eaten.clone(), e.lunge, e.routeX, e.routeY, e.routeZ, (float) e.routeYaw, (float) e.routeFirst,
                (float) e.wayX, (float) e.wayZ, e.up ? 1 : 0, autopilot, e.routeLegs));
    }

    /** Seconds after the route is laid when the creature sets off even if the player has not reached the first shelter. */
    static final double SETS_OFF_ANYWAY = 30;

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
        for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
            java.util.List<BlockPos> blocks = e.shelters.get(i);
            double left = e.eaten[i] < 0 ? 1
                    : Math.max(0, Math.min(1, 1 - (level.getGameTime() - e.eaten[i]) / 20.0 / DepthChase.BREAK));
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
        tremor.lair.Lairs.trialOver(player, "OUT".equals(part), e.m.fromLevel, e.m.fromPos); // a win ends the pool or lair
        tremor.sound.TrialCues.depthEnd(player, "OUT".equals(part), e.inTunnels >= 0, e.lunge >= 0);
        clearBeam(e, level);
        e.phase = Phase.ENDING;
        e.ticks = 0;
        e.m.said = said;
        status(player, part);
        blackout(player, true, FADE_OUT_TICKS);
    }

    /** The dark blocks the shelters are built of: each shelter takes three of them. */
    private static final Block[] SHELL = {Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE, Blocks.BLACKSTONE, Blocks.BASALT,
            Blocks.TUFF, Blocks.CRACKED_DEEPSLATE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.SMOOTH_BASALT, Blocks.MUD,
            Blocks.POLISHED_BLACKSTONE};
    /** The faint warm light in each shelter's pocket. */
    static final int SHELTER_LIGHT = 10;
    /** How far down the shelters' chains run (y): a little over the floor, far out of sight. */
    static final int CHAIN_BOTTOM = 4;

    /** A piece of the route's building and the chunks it sets blocks in, which must be there before it is built. */
    record Piece(java.util.Set<Long> chunks, Runnable work) {
    }

    /**
     * Holds the chunks of the route's pieces from when they are built until the run is put away ({@link #unbuild}
     * writes water back into them all, far behind the player too); it lapses by itself after half an hour, should a run
     * be lost track of.
     */
    private static final net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> ROUTE_TICKET =
            net.minecraft.server.level.TicketType.create("tremor_depth_route", java.util.Comparator.comparingLong(
                    net.minecraft.world.level.ChunkPos::toLong), 20 * 60 * 30);

    /**
     * The route's work left over from {@link #layRoute}: as much as {@link #LAY_NANOS} allows this tick, in order, each
     * piece once its chunks have loaded.
     */
    private static void lay(Event e, ServerLevel level, long nanos) {
        long t0 = System.nanoTime();
        e.layTicks++;
        while (!e.laying.isEmpty() && System.nanoTime() - t0 < nanos) {
            for (long c : e.laying.peek().chunks()) {
                if (level.getChunkSource().getChunkNow(net.minecraft.world.level.ChunkPos.getX(c),
                        net.minecraft.world.level.ChunkPos.getZ(c)) == null) {
                    e.layWorst = Math.max(e.layWorst, System.nanoTime() - t0);
                    return; // not loaded yet (hasChunk asks only the ticket): next tick
                }
            }
            e.laying.poll().work().run();
        }
        e.layWorst = Math.max(e.layWorst, System.nanoTime() - t0);
        if (e.laying.isEmpty()) {
            Tremor.LOGGER.info("depth: the route built in {} more ticks, the slowest {} ms", e.layTicks,
                    String.format(java.util.Locale.ROOT, "%.1f", e.layWorst / 1e6));
            TrialRuns.built(e.run);
        }
    }

    /**
     * Whether the route may be laid now: no other run is building ({@link TrialRuns#build}); else the first frame
     * holds a little longer, its creature gone, the air still given.
     */
    private static boolean layTurn(Event e) {
        if (TrialRuns.build(e.run)) {
            return true;
        }
        if (!e.waitedTurn) {
            e.waitedTurn = true;
            Tremor.LOGGER.info("depth: {} waits for another run's build to lay its route", e.run);
        }
        return false;
    }

    /** Server time the route's building may take a tick ({@link #lay}), as the belly's ending's forming takes. */
    static final long LAY_NANOS = 8_000_000;
    /** And a run at the hole's under its black (as the belly's shore is built under its own): it is all there by the
     * time the black would lift (some 20 ticks of it). */
    static final long BLACK_NANOS = 20_000_000;

    /** Shelters {@code from} to the last as pieces of the route's building, each whole, with the chunks round it. */
    private static java.util.List<Piece> shelterPieces(Event e, ServerLevel level, int from) {
        java.util.List<Piece> pieces = new java.util.ArrayList<>();
        for (int i = from; i <= DepthRoute.SHELTERS; i++) {
            int n = i;
            BlockPos o = BlockPos.containing(e.route.x(i), e.route.y(i), e.route.z(i));
            java.util.Set<Long> near = new java.util.HashSet<>();
            for (int dx = -8; dx <= 8; dx += 16) {
                for (int dz = -8; dz <= 8; dz += 16) {
                    near.add(net.minecraft.world.level.ChunkPos.asLong((o.getX() + dx) >> 4, (o.getZ() + dz) >> 4));
                }
            }
            pieces.add(new Piece(near, () -> buildShelter(e, level, n)));
        }
        return pieces;
    }

    /**
     * The chunks of {@code pieces} held for the run ({@link #ROUTE_TICKET}) so they load meanwhile, off the tick (a
     * piece in a chunk not yet there waited a second and more for it); how many.
     */
    private static int ticket(Event e, ServerLevel level, java.util.Collection<Piece> pieces) {
        java.util.Set<Long> chunks = new java.util.HashSet<>();
        pieces.forEach(piece -> chunks.addAll(piece.chunks()));
        for (long chunk : chunks) {
            net.minecraft.world.level.ChunkPos at = new net.minecraft.world.level.ChunkPos(chunk);
            level.getChunkSource().addRegionTicket(ROUTE_TICKET, at, 0, at);
        }
        e.routeChunks.addAll(chunks);
        return chunks.size();
    }
    /** Cells of the wall or the tunnels set in one piece of that work. */
    static final int LAY_PIECE = 256;

    /** Shelter {@code i}, whole. */
    private static void buildShelter(Event e, ServerLevel level, int i) {
        BlockPos origin = BlockPos.containing(e.route.x(i), e.route.y(i), e.route.z(i));
        java.util.Random pick = new java.util.Random(tremor.core.math.SeedMix.of(tremor.core.math.SeedMix.of(e.seed, 0x5DEECE66DL), i));
        Block[] palette = {SHELL[pick.nextInt(SHELL.length)], SHELL[pick.nextInt(SHELL.length)], SHELL[pick.nextInt(SHELL.length)]};
        java.util.List<BlockPos> blocks = new java.util.ArrayList<>();
        for (int[] c : DepthShelter.cells(e.seed, i, e.route.x(i + 1) - e.route.x(i - 1), e.route.z(i + 1) - e.route.z(i - 1))) {
            BlockPos pos = origin.offset(c[0], c[1], c[2]);
            BlockState state = c[3] == DepthShelter.AIR ? Blocks.AIR.defaultBlockState()
                    // The pocket's light is a lantern hung from its roof: no light without a thing that gives it.
                    : c[3] == DepthShelter.LIGHT ? Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true)
                    : palette[c[3]].defaultBlockState();
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
            e.built.add(pos);
            blocks.add(pos);
        }
        // A chain from under the shell straight down into the dark, nearly to the floor: it gives the depth its
        // scale. Last in the list, so a shelter that is eaten loses it first, from its unseen bottom up.
        double ax = e.route.x(i + 1) - e.route.x(i - 1), az = e.route.z(i + 1) - e.route.z(i - 1);
        BlockState link = Blocks.CHAIN.defaultBlockState().setValue(net.minecraft.world.level.block.ChainBlock.WATERLOGGED, true);
        // The line's fixing: a lantern on a link of chain under the shell. The client draws the lantern (so the
        // first one reads far off through the fog); its light is a real light block where it hangs.
        int[] lamp = DepthShelter.chain(e.seed, i, ax, az);
        BlockPos fix = origin.offset(lamp[0], lamp[1], lamp[2]);
        level.setBlock(fix, link, Block.UPDATE_CLIENTS);
        level.setBlock(fix.below(), Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15)
                .setValue(LightBlock.WATERLOGGED, true), Block.UPDATE_CLIENTS);
        e.built.add(fix);
        e.built.add(fix.below());
        blocks.add(fix);
        blocks.add(fix.below());
        int[] chain = DepthShelter.rope(e.seed, i, ax, az);
        for (int y = origin.getY() + chain[1]; y >= CHAIN_BOTTOM; y--) {
            BlockPos pos = new BlockPos(origin.getX() + chain[0], y, origin.getZ() + chain[2]);
            level.setBlock(pos, link, Block.UPDATE_CLIENTS);
            e.built.add(pos);
            blocks.add(pos);
        }
        // The first shelter is the one thing to find in the dark: more lanterns hang under it on chains of
        // different lengths (drawn by the client as the first one is), their real light falling on the shell.
        if (i == 1) {
            for (int[] c : DepthShelter.cluster(e.seed, i, ax, az)) {
                for (int n = 0; n <= c[3]; n++) {
                    BlockPos pos = origin.offset(c[0], c[1] - n, c[2]);
                    level.setBlock(pos, n < c[3] ? link : Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15)
                            .setValue(LightBlock.WATERLOGGED, true), Block.UPDATE_CLIENTS);
                    e.built.add(pos);
                    blocks.add(pos);
                }
            }
        }
        e.shelters.put(i, blocks);
    }

    /** The wall's stones: rough and dark. */
    private static final Block[] WALL = {Blocks.COBBLED_DEEPSLATE, Blocks.DEEPSLATE, Blocks.BLACKSTONE};
    /**
     * The wall at the route's end ({@link DepthWall}) as pieces of {@link #LAY_PIECE} cells, in order: its face square
     * across the last leg's way, the hole's mouth at the route's last point.
     */
    private static java.util.List<Piece> wallPieces(Event e, ServerLevel level) {
        java.util.List<int[]> cells = DepthWall.cells(e.seed, visibility);
        int[] n = DepthWall.facing(e.route);
        int h = e.route.hole();
        BlockPos mouth = BlockPos.containing(e.route.x(h), e.route.y(h), e.route.z(h));
        java.util.List<Piece> pieces = new java.util.ArrayList<>();
        for (int from = 0; from < cells.size(); from += LAY_PIECE) {
            java.util.List<int[]> part = cells.subList(from, Math.min(cells.size(), from + LAY_PIECE));
            java.util.Set<Long> chunks = new java.util.HashSet<>();
            for (int[] c : part) {
                chunks.add(net.minecraft.world.level.ChunkPos.asLong((mouth.getX() - n[1] * c[0] + n[0] * c[2]) >> 4,
                        (mouth.getZ() + n[0] * c[0] + n[1] * c[2]) >> 4));
            }
            pieces.add(new Piece(chunks, () -> buildWall(e, level, part)));
        }
        return pieces;
    }

    private static void buildWall(Event e, ServerLevel level, java.util.List<int[]> cells) {
        int[] n = DepthWall.facing(e.route);
        int h = e.route.hole();
        BlockPos mouth = BlockPos.containing(e.route.x(h), e.route.y(h), e.route.z(h));
        for (int[] c : cells) {
            // a across (level, to the left going in), b up, k in.
            BlockPos pos = mouth.offset(-n[1] * c[0] + n[0] * c[2], c[1], n[0] * c[0] + n[1] * c[2]);
            if (pos.getY() > SURFACE_Y - 4 || pos.getY() < 1) {
                continue; // never out of the water: it stops a few blocks under the surface (and over the floor)
            }
            // No light in the hole without a thing that gives it: the line's last lantern beside it shows the way.
            BlockState state = c[3] == DepthWall.LIGHT ? Blocks.WATER.defaultBlockState() : mouthState(c, n);
            // No neighbour told of its shape, as place(): the water beside it set flowing ran into the lamp room's air.
            level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            e.built.add(pos);
            if (c[3] == DepthWall.LIGHT) {
                e.keep.add(pos);
            }
        }
    }

    /**
     * A cell of the wall as a block: one of its stones, or of the broken opening round the hole's mouth
     * ({@link DepthWall#mouth}): its stone cobbled or cracked, a slab or a stair of it, glow lichen or the lair's vine on
     * faces, all in the water; the ways in the wall's cells turned into the world's by its facing {@code n}.
     */
    private static BlockState mouthState(int[] c, int[] n) {
        int data = c.length > 4 ? c[4] : 0;
        return switch (c[3]) {
            case DepthWall.COBBLE -> (data == 1 ? Blocks.CRACKED_DEEPSLATE_TILES : Blocks.COBBLED_DEEPSLATE).defaultBlockState();
            case DepthWall.SLAB -> ((data & 2) != 0 ? Blocks.BLACKSTONE_SLAB : Blocks.COBBLED_DEEPSLATE_SLAB).defaultBlockState()
                    .setValue(net.minecraft.world.level.block.SlabBlock.TYPE, (data & 1) != 0
                            ? net.minecraft.world.level.block.state.properties.SlabType.TOP
                            : net.minecraft.world.level.block.state.properties.SlabType.BOTTOM)
                    .setValue(net.minecraft.world.level.block.SlabBlock.WATERLOGGED, true);
            case DepthWall.STAIR -> ((data & 16) != 0 ? Blocks.BLACKSTONE_STAIRS : Blocks.COBBLED_DEEPSLATE_STAIRS).defaultBlockState()
                    .setValue(net.minecraft.world.level.block.StairBlock.FACING, wallWay(n, data & 7))
                    .setValue(net.minecraft.world.level.block.StairBlock.HALF, (data & 8) != 0
                            ? net.minecraft.world.level.block.state.properties.Half.TOP
                            : net.minecraft.world.level.block.state.properties.Half.BOTTOM)
                    .setValue(net.minecraft.world.level.block.StairBlock.WATERLOGGED, true);
            case DepthWall.LICHEN, DepthWall.VINE -> {
                BlockState carpet = (c[3] == DepthWall.LICHEN ? Blocks.GLOW_LICHEN : tremor.block.TremorBlocks.LAIR_VINE.get())
                        .defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true);
                for (int w = 0; w < DepthWall.WAYS.length; w++) {
                    if ((data & 1 << w) != 0) {
                        carpet = carpet.setValue(net.minecraft.world.level.block.MultifaceBlock.getFaceProperty(wallWay(n, w)), true);
                    }
                }
                yield carpet;
            }
            default -> WALL[c[3]].defaultBlockState();
        };
    }

    /** The world's way of way {@code w} of the wall's cells ({@link DepthWall#WAYS}), the wall facing {@code n}. */
    private static net.minecraft.core.Direction wallWay(int[] n, int w) {
        int[] d = DepthWall.WAYS[w];
        // a across (to the left going in), b up, k in: as buildWall puts a cell.
        return net.minecraft.core.Direction.fromDelta(-n[1] * d[0] + n[0] * d[2], d[1], n[0] * d[0] + n[1] * d[2]);
    }

    /** Whether the player has swum into the hole in the wall. */
    private static boolean through(Event e, ServerPlayer player) {
        int[] n = DepthWall.facing(e.route);
        int h = e.route.hole();
        BlockPos mouth = BlockPos.containing(e.route.x(h), e.route.y(h), e.route.z(h));
        Vec3 c = player.position().add(0, player.getBbHeight() / 2, 0).subtract(Vec3.atCenterOf(mouth));
        double in = c.x * n[0] + c.z * n[1], across = -c.x * n[1] + c.z * n[0];
        // In only once wholly past the mouth's cell, so that it can shut behind them: until then they are outside
        // and the creature still hunts them, at the wall as anywhere (swimming in and straight out was a way out).
        if (in > 0.9 && Math.abs(across) < 0.8 && Math.abs(c.y) < 0.8) {
            return true;
        }
        // Or anywhere further in (a film's jump straight into the tunnels).
        double[] cell = e.cells(player.position().add(0, player.getBbHeight() / 2, 0));
        return cell[2] >= 1.4 && e.tunnels().kind((int) Math.floor(cell[0]), (int) Math.floor(cell[1]),
                (int) Math.floor(cell[2])) == DepthTunnels.WATER;
    }

    /** The dark stones of the tunnels' rock: the wall's own. */
    private static final Block[] ROCK = WALL;

    /** The tunnels' rock at {@code pos}, one of its stones by the place; also the rock of the shaft on the shore it comes up in. */
    public static BlockState rock(BlockPos pos) {
        return ROCK[(int) Math.floorMod(pos.asLong() * 0x9E3779B97F4A7C15L >>> 33, (long) ROCK.length)].defaultBlockState();
    }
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
     * The tunnels behind the hole ({@link DepthTunnels}) as pieces, their cells {@link #LAY_PIECE} at a time, then
     * their lights and things: their water, air and lights, and the shell of rock round them wherever there is open
     * water (the wall's own stones stay as they are, its hole's light too, and the block closing the hole is opened).
     */
    private static java.util.List<Piece> tunnelPieces(Event e, ServerLevel level) {
        java.util.List<Map.Entry<Long, Integer>> cells = new java.util.ArrayList<>(e.tunnels().cells().entrySet());
        java.util.List<Piece> pieces = new java.util.ArrayList<>();
        for (int from = 0; from < cells.size(); from += LAY_PIECE) {
            java.util.List<Map.Entry<Long, Integer>> part = cells.subList(from, Math.min(cells.size(), from + LAY_PIECE));
            java.util.Set<Long> chunks = new java.util.HashSet<>();
            for (Map.Entry<Long, Integer> c : part) {
                chunks.add(net.minecraft.world.level.ChunkPos.asLong(e.cell(c.getKey())));
            }
            pieces.add(new Piece(chunks, () -> tunnelCells(e, level, part)));
        }
        pieces.add(new Piece(java.util.Set.of(), () -> furnishTunnels(e, level)));
        return pieces;
    }

    private static void tunnelCells(Event e, ServerLevel level, java.util.List<Map.Entry<Long, Integer>> cells) {
        for (Map.Entry<Long, Integer> c : cells) {
            BlockPos pos = e.cell(c.getKey());
            if (pos.getY() > SURFACE_Y - 2) {
                continue; // never out of the water
            }
            BlockState here = level.getBlockState(pos);
            int kind = c.getValue();
            BlockState want = switch (kind) {
                case DepthTunnels.ROCK -> rock(pos); // round the way out too: the client paints the oil on it (shaft)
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
            } else if (kind == DepthTunnels.ROCK ? !here.is(Blocks.WATER) || e.mouth().contains(c.getKey())
                    : here == want || e.keep.contains(pos)) {
                continue; // the rock round the hole leaves the wall's broken opening open
            }
            place(level, pos, want);
            e.built.add(pos);
        }
    }

    private static void furnishTunnels(Event e, ServerLevel level) {
        // The owner: no light without a source ("this is not a magic mod"): in each pocket and in the cave a
        // lantern, the game's own, hangs from the roof where the old unseen light was.
        BlockState lantern = Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true);
        for (long c : lanterns(e.tunnels())) {
            BlockPos pos = e.cell(c);
            // The same guard as the cells above: a route laid high (up to 50 under the surface) still gets its lights.
            if (pos.getY() <= SURFACE_Y - 2) {
                place(level, pos, lantern);
                e.built.add(pos);
                Tremor.LOGGER.info("depth: a lantern hung at {} {} {}", pos.getX(), pos.getY(), pos.getZ());
            }
        }
        // The lamp in the barrel, among a cobweb or two and a few bones in other slots, never the same twice (the owner).
        int[] bc = e.tunnels().barrel();
        if (level.getBlockEntity(e.cell(bc[0], bc[1], bc[2]))
                instanceof net.minecraft.world.level.block.entity.BarrelBlockEntity barrel) {
            barrel.clearContent();
            barrel.setItem(LAMP_SLOT, new net.minecraft.world.item.ItemStack(tremor.item.TremorItems.UV_LAMP.get()));
            net.minecraft.util.RandomSource r = level.getRandom();
            for (int n = 0; n < 6; n++) {
                int slot = r.nextInt(barrel.getContainerSize()), count = r.nextInt(3); // 0, 1 or 2 in a slot
                if (slot != LAMP_SLOT && count > 0) {
                    barrel.setItem(slot, new net.minecraft.world.item.ItemStack(r.nextBoolean()
                            ? net.minecraft.world.item.Items.COBWEB : net.minecraft.world.item.Items.BONE, count));
                }
            }
        }
        roomLights(e, level, bc);
        // The dens of the oils that bar a crossing are oil-black from the start, the ink on their mouths. A fork no oil
        // bars is plain rock: its black on a wall beside the way, shutting nothing, read as oil left there by mistake
        // (the owner, 2026-12-06: «мазут который просто на стене рядом стоит не перекрывая путь, оно выглядит как баг,
        // если это намерено, то наверное убирай»). A notch a cell deep needs no ink to be told from the way.
        for (DepthTunnels.Crossing c : e.tunnels().barred(e.act)) {
            int[] w = tremor.core.depth.DepthBar.walled(c);
            if (w != null) {
                // A barred loop: where it comes back into the way it is walled up with the rock beside it, its oil two
                // cells short of the wall (DepthBar.LOOP_SHORT), so no black lies there beside the way.
                BlockState rock = Blocks.DEEPSLATE.defaultBlockState();
                for (int[] d : DepthTunnels.NEIGHBOURS) {
                    BlockState beside = level.getBlockState(e.cell(w[0] + d[0], w[1] + d[1], w[2] + d[2]));
                    if (e.tunnels().kind(w[0] + d[0], w[1] + d[1], w[2] + d[2]) == DepthTunnels.ROCK && beside.isSolid()
                            && !beside.is(tremor.block.TremorBlocks.OIL_MASS.get())) {
                        rock = beside;
                        break;
                    }
                }
                BlockPos pos = e.cell(w[0], w[1], w[2]);
                place(level, pos, rock);
                e.built.add(pos);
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
     * Sets a block without telling its neighbours, not even of its shape, and takes back any flow the game set going
     * there: the tunnels' water, air and oil stay exactly where they are put (the oil would otherwise run down into the
     * water under it). Told of its shape, the water beside it began to flow: the route is built over ticks, and open water
     * still standing where a wall was yet to come ran into the air laid beside it and stayed (the owner's block of water in
     * the lamp room).
     */
    private static void place(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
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
        java.util.Random random = new java.util.Random(tremor.core.math.SeedMix.of(e.seed, 0x11C4E7L));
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
                // The shore the way out comes up on is made ready now, out of sight, so the climb out is only a move.
                tremor.wasteland.BellyEnding.prepare(player, e.run);
                shaft(e, player);
                Tremor.LOGGER.info("depth: the head out in the cave {} s into the tunnels, the oil's head {}",
                        String.format(java.util.Locale.ROOT, "%.1f", t), e.oil == null ? "not yet out"
                                : "at cell " + along(e, e.oil.headPosition()) + " of the way");
            }
        }
        if (e.out < 0) {
            seep(e, player, level, centre);
        }
        if (e.out >= 0 && e.leftPool < 0 && !player.isInWater() && player.onGround()) {
            e.leftPool = now;
        }
        if (e.out >= 0 && e.collapse < 0 && (e.leftPool >= 0 && now - e.leftPool >= CLOSE_AFTER_POOL * 20
                || now - e.out >= CLOSE_AFTER_OUT * 20)) {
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
                            " (%.1f behind%s)", e.oilHunt.behind(), e.oilHunt.lurking() ? ", lurking" : "")
                            + e.oilHunt.bars().stream().filter(b -> b.awake()).map(b -> String.format(java.util.Locale.ROOT,
                            "; bar %d front %.1f%s", b.crossing().at(), b.front(), b.lit() ? " lit" : "")).reduce("", String::concat),
                    (e.m.uv ? ", ultraviolet" + (e.m.held ? " on it" : "") : "")
                            + String.format(java.util.Locale.ROOT, ", charge %.2f, the oil's word %.1f of %.1f kB",
                            e.m.charge, e.oilWord[1] * 8 / 1024.0, e.oilWord[0] * 8 / 1024.0));
            e.oilWord[0] = e.oilWord[1] = 0;
        }
        if (e.oilHunt == null) {
            e.oilHunt = new tremor.core.depth.DepthOilHunt(e.tunnels(), e.act,
                    tremor.core.depth.DepthAct.pace(tremor.config.Difficulty.current().gameLevel(level.getDifficulty().getId())));
        }
        if (e.inTunnels == now) {
            roomDark(e, level);
        }
        shutMouth(e, player, level, now);
        blow(e, level, now);
        if (e.oilHunt.setsOff(t, me) && !sealed && e.oil == null && !holdOil) {
            e.oilHunt.setOff();
            e.oil = e.oilHunt.oil();
            Tremor.LOGGER.info("depth: the oil sets off from the hole");
        }
        if (!sealed) {
            double[] c = e.cells(centre);
            Vec3 eye = player.getEyePosition();
            boolean oilLit = false, oilPush = false;
            e.searAt = Long.MIN_VALUE;
            if (e.oil != null) {
                Vec3 head = e.world(e.oil.headPosition());
                oilLit = e.m.uv && lit(player, level, head, UV_REACH + UV_EDGE);
                oilPush = eye.distanceTo(head) < UV_REACH;
            }
            java.util.List<tremor.core.depth.DepthBar> bars = e.oilHunt.bars();
            boolean[] barLit = new boolean[bars.size()], barPush = new boolean[bars.size()];
            for (int n = 0; n < bars.size(); n++) {
                long front = bars.get(n).frontCell();
                if (front == DepthOil.NONE) {
                    continue;
                }
                Vec3 at = Vec3.atCenterOf(e.cell(front));
                // Lit if the beam falls on any of it, not only its front, or on the crossing it shuts (its junction
                // and its plug's cells, empty or not): the light there keeps it in its side way. It sears only where
                // the beam is on the oil itself.
                boolean onOil = false, onCrossing = false;
                if (e.m.uv) {
                    for (long cell : bars.get(n).filled()) {
                        onOil = onOil || lit(player, level, Vec3.atCenterOf(e.cell(cell)), UV_REACH + UV_EDGE);
                    }
                    onCrossing = onOil;
                    for (long cell : bars.get(n).passage()) {
                        onCrossing = onCrossing || lit(player, level, Vec3.atCenterOf(e.cell(cell)), UV_REACH + UV_EDGE);
                    }
                }
                barLit[n] = onCrossing;
                barPush[n] = eye.distanceTo(at) < UV_REACH;
                if (e.m.uv && bars.get(n).awake() && (e.barLogged & 1L << n) == 0
                        && (barLit[n] || e.ticks % 4 == 0)) {
                    logBarSight(e, player, bars.get(n), n, barLit[n]);
                }
                if (onOil) {
                    e.searAt = e.cell(front).asLong();
                }
            }
            int along = along(e, c), pocket = pocketOf(e, player);
            firstMeeting(e, player, level, along, pocket);
            if (e.yieldBar >= 0 && along > bars.get(e.yieldBar).crossing().at()) {
                e.yieldBar = -1;
            } else if (e.yieldBar >= 0) {
                // The first meeting's oil keeps out of the way until the player is through its crossing, as if the
                // light stayed on it: the way ahead free for a while, so they learn the lamp (the owner: «мазут должен
                // предполагать что дальше будет свободный проход»).
                barLit[e.yieldBar] = true;
                barPush[e.yieldBar] = true;
            }
            var caught = e.oilHunt.tick(0.05, pace(e), new tremor.core.depth.DepthOilHunt.Input(target(e, player), c,
                    along < 0 ? -1000 : along, pocket, oilLit, oilPush, barLit, barPush));
            tremor.sound.TrialCues.bars(level, bars, cell -> Vec3.atCenterOf(e.cell(cell))); // one welling out is heard
            meetBars(e, player, level, along, barLit);
            e.m.held = e.oil != null && e.oil.lit();
            if (e.m.held && e.searAt == Long.MIN_VALUE) {
                e.searAt = BlockPos.containing(e.world(e.oil.headPosition())).asLong();
            }
            if (e.m.uv) {
                sear(e, player, now);
            }
            oil(e, level);
            creep(e, level, pocket);
            if (caught != tremor.core.depth.DepthOilHunt.Caught.NONE) {
                Tremor.LOGGER.info("depth: {} caught the player {} s into the tunnels at cell {} of the way; the pursuer"
                                + " behind least {} mean {}", caught == tremor.core.depth.DepthOilHunt.Caught.BAR
                                ? "an oil barring a crossing" : "the oil", String.format(java.util.Locale.ROOT, "%.1f", t),
                        along, String.format(java.util.Locale.ROOT, "%.1f", e.oilHunt.least()),
                        String.format(java.util.Locale.ROOT, "%.1f", e.oilHunt.mean()));
                e.m.barred = caught == tremor.core.depth.DepthOilHunt.Caught.BAR;
                finish(e, player, level, "The oil took you", "CAUGHT");
                return;
            }
        }
    }

    /** How many cells of the hole, from its mouth in, the wall's rock fills behind the player. */
    static final int SHUT_CELLS = 2;

    /**
     * The hole's mouth falls shut behind the player with the wall's blow (the owner: no swimming in and straight back
     * out): the mouth's cell as the player goes in, the next one as soon as they are clear of it, each a block of the
     * wall's own rock crumbling into place with the game's breaking specks and sound. With the first, the huge creature
     * outside is taken away: nothing of it can be seen through the shut mouth, and nothing hunts from there again.
     */
    private static void shutMouth(Event e, ServerPlayer player, ServerLevel level, long now) {
        int k = e.shut.size();
        if (k >= SHUT_CELLS) {
            return;
        }
        double[] c = e.cells(player.position().add(0, player.getBbHeight() / 2, 0));
        if (c[2] - player.getBbWidth() / 2 < k + 1.05) {
            return; // never a block on the player
        }
        BlockPos pos = e.cell(0, 0, k);
        BlockState rock = WALL[(int) Math.floorMod(tremor.core.math.SeedMix.of(e.seed, 0x5407 + k), (long) WALL.length)]
                .defaultBlockState();
        e.shut.put(pos, rock);
        e.built.add(pos);
        if (e.body.contains(pos)) {
            e.under.put(pos, rock); // the oil there now: the rock is what stays when it has gone
        } else {
            place(level, pos, rock);
            level.levelEvent(2001, pos, Block.getId(rock));
            if (k == 0) {
                tremor.sound.TrialCues.holeShut(level, pos); // once: the next block a tick or two on has the game's own
            }
            Vec3 at = Vec3.atCenterOf(pos);
            level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                    net.minecraft.core.particles.ParticleTypes.FALLING_DUST, rock), at.x, at.y + 0.4, at.z, 6, 0.3, 0.1, 0.3, 0);
        }
        Tremor.LOGGER.info("depth: the hole's mouth shuts behind the player, cell {} of {}", k + 1, SHUT_CELLS);
        if (k == 0 && e.hunt != null) {
            e.hunt = null;
            sendHunt(e, player);
            Tremor.LOGGER.info("depth: the huge creature is taken away");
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
        java.util.Random r = new java.util.Random(tremor.core.math.SeedMix.of(tremor.core.math.SeedMix.of(e.seed, 31), now));
        if (tick == 1) { // the first tick of the tunnels: they begin the tick after the player went in, never at 0
            Vec3 mouth = Vec3.atCenterOf(e.cell(0, 0, -1));
            tremor.sound.TrialCues.wallBlow(level, mouth); // the blow, the rock cracking and settling after it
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
        if (!e.oilHunt.lurking() || pocket < 0) {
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
        double grace = tremor.core.chase.ChasePace.of(tremor.config.Difficulty.current().gameLevel(level.getDifficulty().getId())).grace(), spent = e.oilHunt.sheltered();
        boolean come = spent >= grace;
        var walls = e.tunnels().pocketWalls(pocket);
        if (e.oilHunt.lurking() || come) {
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
        if (now % 20 == 0 && (e.oilHunt.lurking() || come)) {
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
     * The end: the cave closes behind the player this long after they climbed out of the pool onto its floor (time to
     * turn and see it), or this long after their head came out, whichever is first. The shaft under the pool is shut
     * first and sealed at {@link #SEAL} (the oil held under it); then the cave's own rock swells in out of its walls,
     * roof and floor, from its far side toward the foot of the way out, over some {@link #CLOSE} seconds. One leaves
     * only by climbing the way out ({@link DepthTunnels#climb}, {@link #junction}).
     */
    static final double CLOSE_AFTER_POOL = 1.2, CLOSE_AFTER_OUT = 4.0, SEAL = 3.0, CLOSE = 7.0;
    /** How long a block of the closing swells in (ticks): at least, and up to this many more. */
    static final int CLOSE_LEAST = 10, CLOSE_MORE = 10;

    /**
     * The closing set going (the owner: no fake clutter, the cave filling with real blocks): every cell of the cave
     * (its air, its pool and the shaft's top under it; never the way out) gets the second it is due to close at: the
     * shaft's top first, then the pool, then the rest from the far side toward the way out's foot, the cells against the
     * rock a little before those in the open, each a little out of step with its neighbours.
     */
    private static void startCollapse(Event e, ServerLevel level, double t) {
        e.collapse = level.getGameTime();
        DepthTunnels tunnels = e.tunnels();
        java.util.List<int[]> way = tunnels.way();
        int[] top = way.get(way.size() - 1);
        java.util.Set<Long> climb = new java.util.HashSet<>();
        for (int[] c : tunnels.climb()) {
            climb.add(DepthTunnels.key(c[0], c[1], c[2]));
        }
        int[] foot = tunnels.climb().isEmpty() ? top : tunnels.climb().get(0);
        java.util.List<Long> cave = new java.util.ArrayList<>();
        double far = 1;
        for (Map.Entry<Long, Integer> c : tunnels.cells().entrySet()) {
            int kind = c.getValue();
            long k = c.getKey();
            if ((kind == DepthTunnels.CAVE_AIR || kind == DepthTunnels.CAVE_LIGHT || kind == DepthTunnels.CAVE_WATER)
                    && !climb.contains(k)) {
                cave.add(k);
                far = Math.max(far, Math.hypot(DepthTunnels.a(k) - foot[0], DepthTunnels.k(k) - foot[2]));
            }
        }
        record Due(long cell, double at) {
        }
        java.util.List<Due> order = new java.util.ArrayList<>();
        // The shaft under the pool shut at once below its top cell, which stays the last gap (the oil's eyes look up
        // through it, OilRenderer) and closes with the water over it after the rest of the pool.
        order.add(new Due(DepthTunnels.key(top[0], top[1] - 2, top[2]), 0.1));
        order.add(new Due(DepthTunnels.key(top[0], top[1] - 1, top[2]), 0.4));
        order.add(new Due(DepthTunnels.key(top[0], top[1], top[2]), 2.5));
        for (long k : cave) {
            int a = DepthTunnels.a(k), b = DepthTunnels.b(k), kk = DepthTunnels.k(k);
            double jitter = (tremor.core.math.SeedMix.of(e.seed ^ 0xC105EL, k) >>> 11) * 0x1.0p-53 - 0.5;
            if (tunnels.kind(a, b, kk) == DepthTunnels.CAVE_WATER) {
                boolean over = a == top[0] && kk == top[2];
                order.add(new Due(k, over ? 2.5 + 0.1 * (b - top[1]) : 0.6 + 0.8 * (jitter + 0.5) + 0.3 * (top[1] + 2 - b)));
                continue;
            }
            boolean walled = false;
            for (int[] d : DepthTunnels.NEIGHBOURS) {
                walled |= tunnels.kind(a + d[0], b + d[1], kk + d[2]) == DepthTunnels.ROCK;
            }
            double sweep = 1 - Math.hypot(a - foot[0], kk - foot[2]) / far;
            order.add(new Due(k, 1.0 + (CLOSE - 2.4) * sweep + (walled ? 0 : 0.9) + 0.5 * jitter));
        }
        order.sort(java.util.Comparator.comparingDouble(Due::at));
        for (Due o : order) {
            e.closing.add(e.cell(o.cell()));
            e.closingAt.add(e.collapse + Math.round(20 * o.at()));
        }
        Vec3 pool = e.world(new double[]{top[0] + 0.5, top[1] + 2.5, top[2] + 0.5});
        // Its crack as it begins, and the rumble of the whole closing.
        tremor.sound.TrialCues.collapse(level, pool);
        Tremor.LOGGER.info("depth: the cave closes {} s into the tunnels, {} cells", String.format(java.util.Locale.ROOT,
                "%.1f", t), e.closing.size());
    }

    /**
     * The closing, each tick: every cell come due and still open swells shut out of a wall beside it ({@link Slides}:
     * the cave's own rock), unless the player is in it or right by it, or it lies on
     * their way to the way out's foot, the straight one or the one they can really walk, climb and swim
     * ({@link #wayOut}); those wait and close behind them once they have gone, so nobody is ever walled
     * in or moved. At {@link #SEAL} the shaft is sealed, the oil held under it.
     */
    private static void collapse(Event e, ServerPlayer player, ServerLevel level) {
        double tc = (level.getGameTime() - e.collapse) / 20.0;
        long now = level.getGameTime();
        while (e.closingDue < e.closing.size() && e.closingAt.get(e.closingDue) <= now) {
            e.due.add(e.closing.get(e.closingDue++));
        }
        net.minecraft.world.phys.AABB near = player.getBoundingBox().inflate(0.6, 0.3, 0.6);
        double[] feet = e.cells(player.position().add(0, 0.1, 0));
        int[] foot = e.tunnels().climb().isEmpty() ? null : e.tunnels().climb().get(0);
        boolean onStair = foot == null || e.tunnels().climb().stream().anyMatch(c -> c[0] == (int) Math.floor(feet[0])
                && c[2] == (int) Math.floor(feet[2]) && c[1] <= feet[1] + 0.5 && c[1] + 3 > feet[1]);
        java.util.function.Predicate<BlockPos> kept = pos -> near.intersects(new net.minecraft.world.phys.AABB(pos))
                || !onStair && onTheWay(e, pos, feet, foot);
        Set<BlockPos> way = e.due.isEmpty() || foot == null ? Set.of() : wayOut(e, player, level, feet, kept);
        if (now % 20 == 0 && !e.due.isEmpty()) {
            Tremor.LOGGER.info("depth: the closing, {} cells due, the way out {}", e.due.size(),
                    way == null ? "not found: nothing closes" : way.size() + " cells kept");
        }
        e.due.removeIf(pos -> {
            BlockState here = level.getBlockState(pos);
            if (!Slides.open(here)) {
                return true; // shut (or a lantern's, which stays where it hangs)
            }
            if (way == null || Slides.busy(level, pos) || kept.test(pos) || way.contains(pos)) {
                return false;
            }
            net.minecraft.core.Direction from = wall(level, pos);
            if (from != null) {
                e.body.remove(pos);
                Slides.close(level, pos, level.getBlockState(pos.relative(from)), from,
                        CLOSE_LEAST + (int) (CLOSE_MORE * ((tremor.core.math.SeedMix.of(e.seed, pos.asLong()) >>> 11) * 0x1.0p-53)));
            }
            return false; // kept until it is shut: one pushed back by the player is tried again
        });
        if (tc >= SEAL && !e.sealed) {
            e.sealed = true;
            Tremor.LOGGER.info("depth: the shaft sealed, {} cells of the cave still to close", e.due.size()
                    + e.closing.size() - e.closingDue);
        }
        if (e.phase == Phase.INSIDE) {
            junction(e, player, level, tc);
        }
    }

    /** How many cells the search for the player's way out looks at, at most (the cave and its pool are some 600). */
    private static final int WAY_LOOK = 4000;

    /**
     * The cells of the way the player (feet at {@code feet}, in cells) can walk, climb and swim to the foot of the way
     * out through what is open now ({@link tremor.core.depth.DepthWayOut}), keeping to the cells {@code kept} open
     * anyway where it can; null if there is none (then nothing closes, rather than wall them in). A cell a block
     * swells into is shut already, unless the player is in it (the slide gives way to them).
     */
    private static Set<BlockPos> wayOut(Event e, ServerPlayer player, ServerLevel level, double[] feet,
                                        java.util.function.Predicate<BlockPos> kept) {
        java.util.Set<Long> goal = new java.util.HashSet<>();
        for (int[] c : e.tunnels().climb()) {
            goal.add(DepthTunnels.key(c[0], c[1], c[2]));
        }
        net.minecraft.world.phys.AABB body = player.getBoundingBox();
        Map<Long, Boolean> seen = new HashMap<>();
        tremor.core.depth.DepthWayOut.Cells cells = new tremor.core.depth.DepthWayOut.Cells() {
            @Override
            public boolean open(int a, int b, int k) {
                return seen.computeIfAbsent(DepthTunnels.key(a, b, k), c -> {
                    BlockPos pos = e.cell(a, b, k);
                    return Slides.open(level.getBlockState(pos))
                            && (!Slides.busy(level, pos) || body.intersects(new net.minecraft.world.phys.AABB(pos)));
                });
            }

            @Override
            public boolean water(int a, int b, int k) {
                return level.getFluidState(e.cell(a, b, k)).is(net.minecraft.tags.FluidTags.WATER);
            }
        };
        int[] at = {(int) Math.floor(feet[0]), (int) Math.floor(feet[1]), (int) Math.floor(feet[2])};
        java.util.Set<Long> way = tremor.core.depth.DepthWayOut.keep(at, goal, cells, c -> kept.test(e.cell(c)), WAY_LOOK);
        if (way.isEmpty()) {
            return null;
        }
        Set<BlockPos> out = new java.util.HashSet<>();
        for (long c : way) {
            out.add(e.cell(c));
        }
        return out;
    }

    /** Whether the cell {@code pos} lies on the player's way (feet at {@code feet}, in cells) to the way out's foot. */
    private static boolean onTheWay(Event e, BlockPos pos, double[] feet, int[] foot) {
        double[] c = e.cells(Vec3.atCenterOf(pos));
        if (c[1] < feet[1] - 0.5 || c[1] > feet[1] + 2.5) {
            return false;
        }
        double ax = foot[0] + 0.5 - feet[0], az = foot[2] + 0.5 - feet[2], len = ax * ax + az * az;
        double u = len < 1e-6 ? 0 : Math.max(0, Math.min(1, ((c[0] - feet[0]) * ax + (c[2] - feet[2]) * az) / len));
        return Math.hypot(c[0] - feet[0] - u * ax, c[2] - feet[2] - u * az) < 1.1;
    }

    /** A side of {@code pos} with a wall a block can swell out of (in an order of the cell's own), or null. */
    private static net.minecraft.core.Direction wall(ServerLevel level, BlockPos pos) {
        net.minecraft.core.Direction[] all = net.minecraft.core.Direction.values();
        int first = (int) Math.floorMod(tremor.core.math.SeedMix.of(0x5A11DEL, pos.asLong()), (long) all.length);
        for (int i = 0; i < all.length; i++) {
            net.minecraft.core.Direction d = all[(first + i) % all.length];
            if (Slides.solid(level, pos.relative(d))) {
                return d;
            }
        }
        return null;
    }

    /**
     * The top of the way out: its last step's middle cell (feet), as a cell; or null when it has no steps. Its steps
     * climb from the foot (its first two cells) a cell up and a cell on along one way.
     */
    private static int[] stairTop(Event e) {
        java.util.List<int[]> climb = e.tunnels().climb();
        if (climb.size() < 3) {
            return null;
        }
        int[] foot = climb.get(0), first = climb.get(2);
        int da = first[0] - foot[0], dk = first[2] - foot[2], floor = foot[1] - 1, steps = 0;
        for (int[] c : climb) {
            steps = Math.max(steps, c[1] - 2 - floor);
        }
        steps = Math.min(steps, DepthTunnels.CLIMB);
        return new int[]{foot[0] + steps * da, floor + steps, foot[2] + steps * dk, da, dk, steps};
    }

    /**
     * Climbing the way out, its rock in the oil: the oil closes over the eyes as they come up its last steps (from the
     * screen's edges in, a share a step stood on, {@link tremor.core.depth.OilEdge#climb}), half over them on the last
     * step but one, and from there on over them by itself whatever the player does; under it whole the player is moved
     * onto the shore, into the shaft there at the same place on the step and the same view along the stair
     * ({@link tremor.wasteland.BellyEnding#climbIn}). Without a shore ready the old way: the black, and home.
     */
    private static void junction(Event e, ServerPlayer player, ServerLevel level, double tc) {
        int[] head = stairTop(e);
        double[] feet = e.cells(player.position().add(0, 0.1, 0));
        long now = level.getGameTime();
        if (head == null) {
            if (e.tunnels().climbedOut(feet[0], feet[1], feet[2])) {
                out(e, player, level, tc);
            }
            return;
        }
        if (e.cutAt >= 0) {
            if (now >= e.cutAt) {
                cut(e, player, level, head, tc);
            }
            return;
        }
        int floor = e.tunnels().climb().get(0)[1] - 1;
        boolean on = e.tunnels().climb().stream().anyMatch(c -> c[0] == (int) Math.floor(feet[0])
                && c[2] == (int) Math.floor(feet[2]) && c[1] <= feet[1] + 0.5 && c[1] + 3 > feet[1]);
        // The step stood on, not where a jump carries the feet: jumping on a step leaves the oil as it is.
        if (!on) {
            e.stood = 0;
        } else if (player.onGround()) {
            e.stood = (int) Math.round(feet[1] - floor);
        }
        double aim = tremor.core.depth.OilEdge.climb(e.stood, head[5]);
        if (aim >= tremor.core.depth.OilEdge.HALF) {
            TremorNetwork.sendToPlayer(player, new TremorBlackoutPayload(true, tremor.core.depth.OilEdge.FINISH_TICKS,
                    TremorBlackoutPayload.OIL, 1));
            e.cutAt = now + (long) Math.ceil((1 - e.oilLevel) * tremor.core.depth.OilEdge.FINISH_TICKS) + 3;
            Tremor.LOGGER.info("depth: up the way out {} s into the closing, half way the oil goes on over the eyes",
                    String.format(java.util.Locale.ROOT, "%.1f", tc));
            return;
        }
        if (aim != e.oilAim) {
            e.oilAim = aim;
            Tremor.LOGGER.info("depth: on step {} of {} of the way out, the oil over the eyes to {}", e.stood, head[5],
                    String.format(java.util.Locale.ROOT, "%.2f", aim));
            TremorNetwork.sendToPlayer(player, new TremorBlackoutPayload(aim > 0, tremor.core.depth.OilEdge.CLOSE_TICKS,
                    TremorBlackoutPayload.OIL, (float) aim));
        }
        // How far the client's oil has come (its fade's pace), so the move waits until it is whole.
        double pace = 1.0 / tremor.core.depth.OilEdge.CLOSE_TICKS;
        e.oilLevel += Math.max(-pace, Math.min(pace, aim - e.oilLevel));
    }

    /**
     * The way out's cells to its player's client, which paints the oil on its rock as the world lairs' blots are
     * ({@code tremor.client.lair.ShaftBlots}; the owner, 2026-11-27: plain steps in our oil's blots and puddles, not a
     * block of running oil).
     */
    private static void shaft(Event e, ServerPlayer player) {
        TremorNetwork.sendToPlayer(player, new tremor.network.TremorShaftPayload(e.tunnels().climb().stream()
                .mapToLong(c -> e.cell(c[0], c[1], c[2]).asLong()).toArray(), e.seed));
    }

    /** The move to the shore, under the cover: the run won and put away where the player stands, then the shore. */
    private static void cut(Event e, ServerPlayer player, ServerLevel level, int[] head, double tc) {
        if (!tremor.wasteland.BellyEnding.readyFor(player)) {
            out(e, player, level, tc);
            return;
        }
        // Where on the top step, and the view along the stair's line.
        Vec3 step = e.world(new double[]{head[0] + 0.5, head[1], head[2] + 0.5});
        Vec3 next = e.world(new double[]{head[0] + head[3] + 0.5, head[1], head[2] + head[4] + 0.5});
        Vec3 d = next.subtract(step).normalize();
        Vec3 rel = player.position().subtract(step);
        double along = rel.x * d.x + rel.z * d.z, across = -rel.x * d.z + rel.z * d.x;
        float stairYaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float yaw = net.minecraft.util.Mth.wrapDegrees(player.getYRot() - stairYaw), pitch = player.getXRot();
        logOut(e, tc, " up the way out");
        tremor.lair.Lairs.trialOver(player, true, e.m.fromLevel, e.m.fromPos);
        tremor.sound.TrialCues.depthEnd(player, true, e.inTunnels >= 0, e.lunge >= 0);
        status(player, "OUT");
        // Put away as when brought home, but where the player stands: the shore's move is the only one.
        events.remove(e.run.id);
        TremorNetwork.sendToPlayer(player, TremorDepthPayload.INACTIVE);
        clearBeam(e, level);
        unbuild(e, level);
        player.removeEffect(MobEffects.WATER_BREATHING);
        dropLamp(player);
        player.setAirSupply(player.getMaxAirSupply());
        player.resetFallDistance();
        tremor.wasteland.BellyEnding.climbIn(player, along, across, rel.y, yaw, pitch);
    }

    /** Out the old way: the black, and home (no shore to come up on). */
    private static void out(Event e, ServerPlayer player, ServerLevel level, double tc) {
        logOut(e, tc, "");
        finish(e, player, level, "You got out", "OUT");
    }

    private static void logOut(Event e, double tc, String how) {
        Tremor.LOGGER.info("depth: out{} {} s into the closing; the head out in the cave {} s into the tunnels; the pursuer behind least {} mean {}",
                how, String.format(java.util.Locale.ROOT, "%.1f", tc),
                String.format(java.util.Locale.ROOT, "%.1f", (e.out - e.inTunnels) / 20.0),
                e.oilHunt == null ? "-" : String.format(java.util.Locale.ROOT, "%.1f", e.oilHunt.least()),
                e.oilHunt == null ? "-" : String.format(java.util.Locale.ROOT, "%.1f", e.oilHunt.mean()));
    }

    /**
     * Whether the ultraviolet beam falls on {@code at}: within {@code reach} blocks along the player's view, in a narrow
     * cone round it, with no rock between.
     */
    private static boolean lit(ServerPlayer player, ServerLevel level, Vec3 at, double reach) {
        return inBeam(player, at, reach) && seen(player, level, at);
    }

    /** Whether the line from the eye to {@code at} meets no block short of its own (0.6 short of it). */
    private static boolean seen(ServerPlayer player, ServerLevel level, Vec3 at) {
        Vec3 eye = player.getEyePosition();
        var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, at,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS
                || hit.getLocation().distanceTo(eye) > eye.distanceTo(at) - 0.6;
    }

    /**
     * For the report (the measure of how the oil meets the player, {@code DepthOilMeetTest} offline): each oil barring
     * a crossing, once its junction first comes in sight (a clear line from the eye, as far as the beam lights), logged
     * as shutting the way ahead or lying back in its side way with the way open, at a turn or on a straight stretch; and
     * on being passed, the seconds of light it took and the cells swum on to it and through it with it back in its side
     * way and no light on it.
     */
    private static void meetBars(Event e, ServerPlayer player, ServerLevel level, int along, boolean[] barLit) {
        java.util.List<tremor.core.depth.DepthBar> bars = e.oilHunt.bars();
        Vec3 eye = player.getEyePosition();
        for (int n = 0; n < bars.size() && n < e.barLight.length; n++) {
            tremor.core.depth.DepthBar bar = bars.get(n);
            long bit = 1L << n;
            if ((e.barPassed & bit) != 0 || along < 0) {
                continue;
            }
            int j = bar.crossing().at();
            if (barLit[n]) {
                e.barLight[n] += 0.05;
                e.barLitEver |= bit;
                e.barFree[n] = 0; // counted from the last light on it
            } else if ((e.barLitEver & bit) != 0 && bar.open() && e.barAlong >= 0 && along > e.barAlong) {
                e.barFree[n] += along - e.barAlong;
            }
            Vec3 mid = Vec3.atCenterOf(e.cell(e.tunnels().way().get(j)[0], e.tunnels().way().get(j)[1], e.tunnels().way().get(j)[2]));
            if ((e.barSeen & bit) == 0 && along < j && eye.distanceTo(mid) <= UV_REACH + UV_EDGE) {
                var hit = level.clip(new net.minecraft.world.level.ClipContext(eye, mid,
                        net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player));
                if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getLocation().distanceTo(eye) > eye.distanceTo(mid) - 0.6) {
                    e.barSeen |= bit;
                    Tremor.LOGGER.info("depth: oil in front at cell {} first in sight from cell {}: {} (front {}{}), {}", j, along,
                            bar.open() ? "the way ahead open, it lies back in its side way" : "the way ahead shut",
                            String.format(java.util.Locale.ROOT, "%.1f", bar.front()), (e.barLitEver & bit) != 0 ? ", lit already" : "",
                            e.tunnels().straight(j - 3, j + 3) ? "on a straight stretch" : "at a turn");
                }
            }
            if ((e.barSeen & bit) != 0 && along > j) {
                e.barPassed |= bit;
                Tremor.LOGGER.info("depth: oil in front at cell {} passed: light {} s, swum on {} cells with it back in its side"
                                + " way and no light on it", j, String.format(java.util.Locale.ROOT, "%.2f", e.barLight[n]),
                        String.format(java.util.Locale.ROOT, "%.0f", e.barFree[n]));
            }
        }
        e.barAlong = along;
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
     * gone; out of the light it grows again. A vein's trail likewise. Rock already turned black gives way too, the same
     * look but far slower (the owner, 2026-12-06: «этот мазут на стенах сильно дольше он ведь типа застывший... при
     * обычном заплыве чтоб стены так и были в мазуте когда игрок просто основной убивающий мазут высжег»): only once the
     * light has stayed on it {@link #SET_HOLD} seconds without a break, then over
     * {@link #SET_CLEAR} seconds more of light, holding where it got to while the light is off; told to the client as
     * {@link tremor.core.depth.DepthLook#BURNING} plus how far gone, rock again a tick after it starts; burnt off, it is
     * gone for good (an oil coming beside it again stains it anew).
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
        long burning = tremor.core.depth.DepthLook.BURNING;
        for (var it = e.burning.entrySet().iterator(); it.hasNext(); ) {
            var burnt = it.next();
            BlockPos b = burnt.getKey();
            Long due = e.stainDue.get(b);
            if (due == null || due < burning) {
                it.remove(); // stained anew meanwhile: a stain coming again like any
                if (player.serverLevel().getBlockState(b).is(tremor.block.TremorBlocks.OIL_MASS.get())) {
                    e.smeared.put(b, burnt.getValue());
                }
            } else if (player.serverLevel().getBlockState(b).is(tremor.block.TremorBlocks.OIL_MASS.get())) {
                place(player.serverLevel(), b, burnt.getValue());
            } else if (inBeamBlock(player, b)) {
                long gone = due + Math.round(1000 / (20 * SET_CLEAR));
                e.stainDue.put(b, gone >= burning + 1000 ? BURNT : gone);
                if (gone >= burning + 1000) {
                    it.remove();
                }
            }
        }
        for (var mark : e.trails.entrySet()) {
            if (inBeamBlock(player, mark.getKey())) {
                mark.setValue(Math.min(mark.getValue() + 2, now));
            }
        }
        if (e.searTick != now - 1) {
            e.heat.clear(); // the light was off: it starts again on every block
        }
        e.searTick = now;
        Vec3 eye = player.getEyePosition();
        for (var it = e.smeared.entrySet().iterator(); it.hasNext(); ) {
            var set = it.next();
            BlockPos b = set.getKey();
            if (b.distToCenterSqr(eye.x, eye.y, eye.z) < (UV_REACH + 1) * (UV_REACH + 1) && inBeamBlock(player, b)) {
                if (e.heat.merge(b, 0.05, Double::sum) >= SET_HOLD) {
                    e.heat.remove(b);
                    e.burning.put(b, set.getValue());
                    e.stainDue.put(b, burning);
                    it.remove();
                }
            } else {
                e.heat.remove(b);
            }
        }
    }

    /** A stain's time once burnt off by the light: never. */
    private static final long BURNT = Long.MAX_VALUE / 4;
    /**
     * Set black gives way once the light has stayed on it this long (seconds), then clears over this long of light (the
     * owner, 2026-12-06, on 3 s: «пусть за 1 секунду он начинает пропадать и просто более медленно сходить будет ещё»).
     */
    static final double SET_HOLD = 1, SET_CLEAR = 7.5;

    /**
     * The ultraviolet is on while the attack key is held with the lamp in hand and it has charge ({@link #onUvKey}).
     * Its charge runs down while it is on (spent, the beam is light again) and never comes back by
     * itself: it is wound back by hand, holding the use key with the lamp ({@link tremor.item.UvLampItem}), one second
     * of ultraviolet for {@link tremor.core.depth.DepthAct#crank} seconds of cranking. Winding gives no light (to see
     * meanwhile is what the plain lamp in the other hand is for) and the ultraviolet cannot be used; the client slows
     * the player's swim and whirs the generator.
     */
    private static void charge(Event e, ServerPlayer player) {
        boolean was = e.m.cranking;
        e.m.cranking = cranking(player);
        if (e.m.cranking != was) {
            Tremor.LOGGER.info("depth: cranking {}", e.m.cranking ? "on" : "off");
        }
        boolean uvWas = e.m.uv;
        e.m.uv = e.m.uvKey && !e.m.cranking && e.m.charge > 0 && lampInHand(player);
        if (e.m.cranking) {
            e.m.charge = Math.min(1, e.m.charge + 0.05 / (e.act.crank() * e.act.charge()));
        } else if (e.m.uv) {
            e.m.charge -= 0.05 / e.act.charge();
            if (e.m.charge <= 0) {
                e.m.charge = 0;
                e.m.uv = false;
                crankHint(e, player, false);
            }
        }
        if (e.m.uv != uvWas) {
            Tremor.LOGGER.info("depth: the lantern on {}", e.m.uv ? "ultraviolet" : "light");
        }
        if (e.m.uv && !usedUv(player)) {
            player.getPersistentData().putBoolean(UV_USED, true);
        }
        if (!e.m.uvHinted && hasLamp(player)) {
            e.m.uvHinted = true;
            player.displayClientMessage(Component.translatable("tremor.depth.uv_hint", Component.keybind("key.attack")), true);
        }
        // The charge on the lamp itself, for its slot's bar and its lens (written in steps, not every tick).
        for (net.minecraft.world.item.ItemStack stack : player.getInventory().items) {
            if (stack.is(tremor.item.TremorItems.UV_LAMP.get()) && Math.abs(tremor.item.UvLampItem.charge(stack) - e.m.charge) > 0.015
                    || stack.is(tremor.item.TremorItems.UV_LAMP.get()) && (e.m.charge == 0 || e.m.charge == 1)
                    && tremor.item.UvLampItem.charge(stack) != (float) e.m.charge) {
                tremor.item.UvLampItem.charge(stack, (float) e.m.charge);
            }
        }
    }

    /** The crank's key, by its real binding, in the game's own manner (as it says which key dismounts): the first
     * time the charge runs out, and again whenever the ultraviolet is wanted with none left ({@code again}). */
    private static void crankHint(Event e, ServerPlayer player, boolean again) {
        if (!e.m.crankHinted || again) {
            e.m.crankHinted = true;
            player.displayClientMessage(Component.translatable("tremor.depth.crank_hint", Component.keybind("key.use")), true);
        }
    }

    /** Whether the player holds the use key with the lamp in hand. */
    public static boolean cranking(net.minecraft.world.entity.player.Player player) {
        return player.isUsingItem() && player.getUseItem().is(tremor.item.TremorItems.UV_LAMP.get());
    }

    /**
     * Whether the player has the ultraviolet lamp with them, whatever its charge (written on it once it runs down: a
     * lamp with its charge on it is no longer the same stack as a new one).
     */
    public static boolean hasLamp(net.minecraft.world.entity.player.Player player) {
        return player.getInventory().hasAnyOf(java.util.Set.of(tremor.item.TremorItems.UV_LAMP.get()));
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
    private static void floatLamp(Event e, ServerPlayer player, ServerLevel level, Vec3 eye) {
        // One plain lamp per player per run: an arrival made again (a totem's restart) while the player still carries
        // the first, or while it floats, floats no second one.
        if (player.getInventory().contains(new net.minecraft.world.item.ItemStack(tremor.item.TremorItems.LAMP.get()))
                || e.m.floating.stream().anyMatch(i -> !i.isRemoved() && i.getItem().is(tremor.item.TremorItems.LAMP.get()))) {
            Tremor.LOGGER.info("depth: the player has the plain lamp already, none floated");
            return;
        }
        Vec3 look = player.getLookAngle();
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
        e.m.floating.add(item);
    }

    /**
     * The lamps floating, let go: each held where it is (a throw glides to a stop, nothing rises to the roof), and the
     * plain lamp's light where it floats, in the beam's own way (a light block in its water or air).
     */
    private static void floatingLampLights(Event e, ServerLevel level, Map<BlockPos, Integer> wanted) {
        e.m.floating.removeIf(item -> item.isRemoved() || item.level() != level);
        for (var item : e.m.floating) {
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
        for (var item : e.m.floating) {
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
    public static void onEntityJoin(net.minecraftforge.event.entity.EntityJoinLevelEvent join) {
        var tags = join.getEntity().getTags();
        if (!join.getLevel().isClientSide() && tags.contains(LAMP_TAG) && events.values().stream().noneMatch(e -> tags.contains(e.runTag))) {
            join.setCanceled(true);
        } else if (!join.getLevel().isClientSide() && join.getLevel().dimension() == KEY
                && join.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item && item.getOwner() == null) {
            // The trial's furniture lying loose (lanterns dropped by earlier runs' endings, saved in the Depth), and
            // outside a run any lamp left from before lamps were marked: never picked up.
            var stack = item.getItem();
            if (stack.is(Blocks.LANTERN.asItem()) || stack.is(Blocks.BARREL.asItem()) || stack.is(Blocks.GLOW_LICHEN.asItem())
                    || events.isEmpty() && (stack.is(tremor.item.TremorItems.LAMP.get()) || stack.is(tremor.item.TremorItems.UV_LAMP.get()))) {
                join.setCanceled(true);
            }
        }
    }

    /**
     * Nothing of the trial's own furniture ends up in the player's pack: no block in the Depth drops anything (a
     * lantern whose support has gone, broken by hand, or anything the run unbuilds). Asked by the mod's loot modifier
     * ({@link tremor.hollow.HollowDrops}: Forge 1.20.1 has no block drops event) with what the block would drop.
     */
    public static boolean dropsNothing(ServerLevel level, net.minecraft.world.level.block.state.BlockState state,
                                       BlockPos pos, java.util.List<net.minecraft.world.item.ItemStack> drops) {
        if (level.dimension() != KEY) {
            return false;
        }
        if (!drops.isEmpty()) {
            Tremor.LOGGER.info("depth: {} at {} dropped nothing", state, pos);
        }
        return true;
    }

    /** A lamp dropped during a run floats where it was let go and can be picked up again. */
    public static void onItemToss(net.minecraftforge.event.entity.item.ItemTossEvent toss) {
        var stack = toss.getEntity().getItem();
        Event e = of(toss.getPlayer().getUUID());
        if (e != null && (stack.is(tremor.item.TremorItems.LAMP.get()) || stack.is(tremor.item.TremorItems.UV_LAMP.get()))) {
            floating(e, toss.getEntity());
        }
    }

    /** Whether the player holds the ultraviolet lamp in their main hand. */
    public static boolean lampInHand(net.minecraft.world.entity.player.Player player) {
        return player.getMainHandItem().is(tremor.item.TremorItems.UV_LAMP.get());
    }

    /**
     * The first frame skipped (the owner, 2026-11-26: a button held, and the pockets come in at once as the swim off
     * begins): the screen goes black over {@link #SKIP_DARK} ticks, the scene goes on from its end, where the route
     * is laid as after it played through, and the screen comes back over {@link #SKIP_LIGHT}. Only in play, in the
     * first frame, and once.
     */
    public static void onSkip(net.minecraft.world.entity.player.Player player) {
        Event e = of(player.getUUID());
        if (e == null || e.phase != Phase.INSIDE || !e.play || e.direct || e.skipAt != 0
                || !(player instanceof ServerPlayer sp)) {
            return;
        }
        long now = sp.level().getGameTime();
        if ((now - e.start) / 20.0 >= DepthMotion.END - 2) {
            return; // all but over anyway
        }
        e.skipAt = now;
        blackout(sp, true, SKIP_DARK);
        Tremor.LOGGER.info("depth: {} skips the first frame at {} s", sp.getGameProfile().getName(),
                String.format(java.util.Locale.ROOT, "%.1f", (now - e.start) / 20.0));
    }

    /** The skip's black: coming over this many ticks, and going again over these. */
    static final int SKIP_DARK = 12, SKIP_LIGHT = 30;

    /**
     * The attack key held or let go with the lamp in hand, as the client tells it ({@link tremor.network.TremorUvPayload}):
     * the lantern shines ultraviolet for as long as it is held and the lamp has charge, as any item is used by holding
     * a button; let go, it is the ordinary beam again.
     */
    public static void onUvKey(net.minecraft.world.entity.player.Player player, boolean held) {
        Event e = of(player.getUUID());
        if (e != null && e.playing && e.phase == Phase.INSIDE && player instanceof ServerPlayer sp) {
            setUvKey(e, sp, held);
        }
    }

    private static void setUvKey(Event e, ServerPlayer player, boolean held) {
        if (held && !e.m.uvKey && e.m.charge < 0.05 && lampInHand(player)) {
            crankHint(e, player, true);
        }
        e.m.uvKey = held;
    }

    /** For the autotest's waitfor ({@link tremor.command.ScriptStatus}); logged anyway. */
    private static void status(ServerPlayer player, String part) {
        tremor.command.ScriptStatus.bar(player, "depth: " + part);
    }

    /** The tail's switches ({@link TremorDepthPayload#TAIL_OFF}, its rate): a film's. */
    private static int lookFlags;

    private static int lookFlag(CommandContext<CommandSourceStack> ctx, int flag, boolean on, String said)
            throws CommandSyntaxException {
        lookFlags = on ? lookFlags | flag : lookFlags & ~flag;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event ev = of(player.getUUID());
        if (ev != null) {
            send(ev, player);
        }
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: " + said), false);
        return 1;
    }

    /** {@code /tremor depth uv}: for a film's script, as if the attack key were pressed and held, or let go if held. */
    private static int uvCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Event e = of(player.getUUID());
        if (e == null || !e.playing || e.phase != Phase.INSIDE) {
            ctx.getSource().sendFailure(Component.literal("Not in the Depth's play"));
            return 0;
        }
        setUvKey(e, player, !e.m.uvKey);
        return 1;
    }

    /** {@code /tremor depth newcomer}: the player as one who has never shone the ultraviolet (a film's: the first meeting). */
    private static int newcomerCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        player.getPersistentData().remove(UV_USED);
        ctx.getSource().sendSuccess(() -> Component.literal("The Depth: never shone the ultraviolet"), false);
        return 1;
    }

    /** The first meeting: seconds for time to come to a stop, and to come back once the lamp is shone. */
    static final double STOP_IN = 1.0, STOP_OUT = 0.7;
    /**
     * How near the oil that shuts the way the player's eyes come (blocks) before time stops: they slow to a stand with it
     * over some blocks more (half a second's swim), so a swimmer stands some 3.5 blocks off it, one crawling some 6, the
     * oil in plain view in their lamp's light (from 4.5 a swimmer came to stand all but in it, in the dark: the lamp's
     * light has no room there).
     */
    static final double STOP_NEAR = 7;
    /** The mark of a player who has shone the ultraviolet (their persistent data, over a death too). */
    private static final String UV_USED = "tremor_uv_used";

    /** Whether the player has ever shone the ultraviolet. */
    public static boolean usedUv(net.minecraft.world.entity.player.Player player) {
        return player.getPersistentData().getBoolean(UV_USED);
    }

    /** The mark goes with the player over a death (a new player entity). */
    public static void onClone(net.minecraftforge.event.entity.player.PlayerEvent.Clone event) {
        if (usedUv(event.getOriginal())) {
            event.getEntity().getPersistentData().putBoolean(UV_USED, true);
        }
    }

    /** The pace of a run's own time now: 1 as ever, 0 stood still, eased in and out of it. */
    static double pace(Event e) {
        return tremor.core.depth.DepthStill.pace(e.stop);
    }

    /**
     * The first meeting (the owner, 2026-12-05: «время замораживается и игрок тоже, останавливается все, мазут типа
     * перекрыл проход и вот игрок уже неподалеку от мазута, визуально время замедляется как во всех экшен играх, и
     * показывает что надо зажать кнопку чтобы убрать мазут с пути»): the first time a player who has never shone the
     * ultraviolet comes within {@value #STOP_NEAR} blocks of the oil that shuts their way at the first meeting's fork
     * (a first trial's own stretch, the same for everyone: {@link DepthTunnels#MEET}; nowhere else), in sight of it,
     * with the lamp, this run's time slows to a stop over {@value #STOP_IN} s, its oil and its creature with it (and what its client
     * draws, and the player, held by their own client: {@code DepthStop}), and stands until they shine the lamp; then it
     * comes back over {@value #STOP_OUT} s, the ultraviolet working on the oil at once at its full pace, and that oil
     * keeps out of the way until the player is through its crossing. Shone already as it begins, it comes back from
     * wherever it got to. Nothing of anyone else's run nor the server's ticks stops; no air is lost while it stands. Once
     * a player: shining the lamp marks them for good.
     */
    private static void firstMeeting(Event e, ServerPlayer player, ServerLevel level, int along, int pocket) {
        if (e.stopping == 0) {
            if (along < 0 || pocket >= 0 || usedUv(player) || !hasLamp(player) || e.tunnels().meeting() == null) {
                return;
            }
            Vec3 eye = player.getEyePosition();
            for (int n = 0; n < e.oilHunt.bars().size(); n++) {
                tremor.core.depth.DepthBar bar = e.oilHunt.bars().get(n);
                long front = bar.frontCell();
                // Only at the first meeting's own stretch (a first trial's), never at a random place.
                if (bar.crossing() != e.tunnels().meeting() || bar.open() || along >= bar.crossing().at()
                        || front == DepthOil.NONE) {
                    continue;
                }
                Vec3 at = Vec3.atCenterOf(e.cell(front));
                if (eye.distanceTo(at) <= STOP_NEAR && seen(player, level, at)) {
                    e.stopping = 1;
                    e.stopBar = n;
                    e.stopAir = player.getAirSupply();
                    Tremor.LOGGER.info("depth: the first meeting: time stops at the oil at cell {} (front {}), the player at"
                            + " cell {}", bar.crossing().at(), String.format(java.util.Locale.ROOT, "%.1f", bar.front()), along);
                    break;
                }
            }
            return;
        }
        if (e.stopping == 1) {
            e.stop = Math.min(1, e.stop + 0.05 / STOP_IN);
            if (e.m.uv) {
                e.stopping = 2;
                e.yieldBar = e.stopBar;
                Tremor.LOGGER.info("depth: the first meeting: the lamp shone, time comes back from {} stopped",
                        String.format(java.util.Locale.ROOT, "%.2f", 1 - pace(e)));
            }
        } else {
            e.stop = Math.max(0, e.stop - 0.05 / STOP_OUT);
            if (e.stop == 0) {
                e.stopping = 0;
                Tremor.LOGGER.info("depth: the first meeting: time runs again");
            }
        }
        e.lag += 1 - pace(e);
        while (e.lag >= e.lagTicks + 1) {
            // What waits on the game's ticks waits for the run's time: the stains coming over rock and the veins'
            // trails (the client draws them by how near their tick is, so they stand as they are), the roof's cracks
            // and the far draining.
            e.lagTicks++;
            e.stainDue.replaceAll((b, at) -> at >= tremor.core.depth.DepthLook.BURNING ? at : at + 1);
            e.trails.replaceAll((b, at) -> at + 1);
            if (e.seepAt > 0) {
                e.seepAt++;
                e.drainAt++;
            }
        }
        if (player.getAirSupply() < e.stopAir) {
            player.setAirSupply(e.stopAir);
        }
    }

    /**
     * The wasteland's oil draining down over the tunnels (it is the oil that comes after the player): now and then a low
     * knock in the roof a few cells ahead of them, no crack drawn on it (the owner, 2026-12-06, on the rock round the
     * lamp room's hole showing cracks: «я не знаю нахера вот эффект ломанных блоков в туннелях добавлен, будто их надо
     * доломать, убирай его»); every so often the sound of a great mass of
     * liquid draining away somewhere above. Ticks from first to last are {@link #SEEP_EVERY} and {@link #DRAIN_EVERY}, each with as much
     * again by chance.
     */
    static final int SEEP_EVERY = 100, DRAIN_EVERY = 260;

    private static void seep(Event e, ServerPlayer player, ServerLevel level, Vec3 centre) {
        long now = level.getGameTime();
        net.minecraft.util.RandomSource random = level.getRandom();
        if (e.seepAt < 0) {
            e.seepAt = now + 20 + random.nextInt(SEEP_EVERY / 2); // the first soon after the hole
            e.drainAt = now + DRAIN_EVERY / 3 + random.nextInt(DRAIN_EVERY);
        }
        java.util.List<int[]> way = e.tunnels().way();
        if (now >= e.seepAt) {
            boolean called = e.seepAt == 0; // by the film's command: right in front, in sight
            e.seepAt = now + SEEP_EVERY + random.nextInt(SEEP_EVERY);
            int me = along(e, e.cells(centre));
            for (int tries = 0; me >= 0 && tries < 8; tries++) {
                int[] c = way.get(Math.min(way.size() - 1, me + 2 + (called ? 0 : random.nextInt(4))));
                if (e.tunnels().kind(c[0], c[1], c[2]) == DepthTunnels.WATER
                        && e.tunnels().kind(c[0], c[1] + 1, c[2]) == DepthTunnels.ROCK) {
                    e.seeps++;
                    BlockPos roof = e.cell(c[0], c[1] + 1, c[2]);
                    Tremor.LOGGER.info("depth: the roof seeps at {} {} {}, cell {} of the way, the player at {}",
                            roof.getX(), roof.getY(), roof.getZ(), way.indexOf(c), me);
                    level.playSound(null, roof, net.minecraft.sounds.SoundEvents.DEEPSLATE_HIT,
                            net.minecraft.sounds.SoundSource.BLOCKS, 0.35f, 0.55f);
                    break;
                }
            }
        }
        if (now >= e.drainAt) {
            e.drainAt = now + DRAIN_EVERY + random.nextInt(DRAIN_EVERY);
            // A whirlpool's churning, slowed and deepened: the lake going down somewhere over all this rock.
            level.playSound(null, player.getX(), player.getY() + 14, player.getZ(),
                    net.minecraft.sounds.SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, net.minecraft.sounds.SoundSource.AMBIENT,
                    1.6f, 0.5f + 0.06f * random.nextFloat());
        }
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
                BlockState was = e.shut.getOrDefault(pos, e.under.remove(pos));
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
            e.under.put(pos, e.m.airLights.remove(pos) ? Blocks.AIR.defaultBlockState()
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
        if (e.oilHunt != null) {
            for (var bar : e.oilHunt.bars()) {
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
                BlockState was = e.burning.remove(due.getKey());
                if (was != null && level.getBlockState(due.getKey()).is(tremor.block.TremorBlocks.OIL_MASS.get())) {
                    e.smeared.put(due.getKey(), was); // the light gone before its rock was back: black as it was
                } else {
                    stain(e, level, due.getKey());
                }
                it.remove();
            }
        }
    }



    /** Rock on a vein ahead of the oil: a trail marked over it (false: nothing scheduled to go black; {@code at} unused). */
    private static boolean vein(Event e, ServerLevel level, BlockPos b, long at) {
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
        Event e = of(player.getUUID());
        if (e == null || e.phase != Phase.INSIDE) {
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
        TremorNetwork.sendToPlayer(player, new TremorOilPayload(false, from.getX() + 0.5, from.getY() + 0.5,
                from.getZ() + 0.5, false, e.m.uv, false, (float) e.m.charge, -1, new long[0], pilot,
                stainPairs(e, player.blockPosition(), 24), false, Long.MIN_VALUE, 0f, 0f, false));
        e.sentBody = null; // what the client keeps is now this film's: the next word tells all
    }

    /** Rock at {@code pos} (if it is rock the stain can take) is to go black at game tick {@code at}, or sooner. */
    private static void schedule(Event e, ServerLevel level, BlockPos pos, long at) {
        BlockState here = level.getBlockState(pos);
        if (here.isAir() || !here.getFluidState().isEmpty() || here.is(Blocks.LIGHT)
                || here.is(tremor.block.TremorBlocks.OIL_MASS.get()) || !here.isSolid() || here.is(Blocks.BARREL)) {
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
        e.smeared.put(pos.immutable(), here);
        place(level, pos, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
        e.built.add(pos);
        e.trails.remove(pos);
    }

    private static void sendOil(Event e, ServerPlayer player) {
        long[] body = bodyCells(e).stream().mapToLong(c -> e.cell(c).asLong()).toArray();
        long[] stains = stainPairs(e, player.blockPosition(), 24);
        // The body and the stains only when they change (each up to some hundreds of longs, every tick), with a word of
        // the scene (it may have cleared the client's: send) and once a second besides; else the client keeps its own.
        boolean same = e.ticks % 20 != 0 && java.util.Arrays.equals(body, e.sentBody)
                && java.util.Arrays.equals(stains, e.sentStains);
        e.oilWord[0] += body.length + stains.length;
        if (!same) {
            e.sentBody = body;
            e.sentStains = stains;
            e.oilWord[1] += body.length + stains.length;
        }
        long[] told = same ? NOTHING : body, toldStains = same ? NOTHING : stains;
        if (e.oil == null) {
            TremorNetwork.sendToPlayer(player, new TremorOilPayload(false, 0, 0, 0, false, e.m.uv, false,
                    (float) e.m.charge, e.collapse, told, pilot, toldStains, slowPilot, e.searAt, (float) e.falter,
                    (float) (1 - pace(e)), same));
            return;
        }
        Vec3 head = e.world(e.oil.headPosition());
        TremorNetwork.sendToPlayer(player, new TremorOilPayload(true, head.x, head.y, head.z, e.oil.inRock(), e.m.uv,
                e.m.held, (float) e.m.charge, e.collapse, told, pilot, toldStains, slowPilot, e.searAt, (float) e.falter,
                (float) (1 - pace(e)), same));
    }

    private static final long[] NOTHING = new long[0];

    /** The barrel's slot the lamp lies in (the middle of its middle row). */
    public static final int LAMP_SLOT = 13;

    /**
     * Water again wherever this run built (and wherever in the tunnels the cave's closing laid its blocks), and the
     * lamp room's ground as it was: the cave's closing stopped at
     * once, the blocks put back from this tick on, a share a tick ({@link #putAway}; all at once it held the server
     * 53-105 ms at every run's end, some 72,000 blocks).
     */
    private static void unbuild(Event e, ServerLevel level) {
        if (e.out >= 0) {
            // The cave's closing and any refill under way go first: nothing of them is laid after.
            Slides.drop(level, pos -> e.inCave(pos));
        }
        java.util.List<BlockPos> water = new java.util.ArrayList<>(e.built);
        if (e.collapse >= 0) {
            for (long c : e.tunnels().cells().keySet()) {
                water.add(e.cell(c));
            }
        }
        if (!water.isEmpty() || !e.ground.isEmpty() || !e.routeChunks.isEmpty()) {
            putting.add(new PutAway(e.run, level, water, new HashMap<>(e.ground), new java.util.HashSet<>(e.routeChunks)));
        }
        e.ground.clear();
        e.built.clear();
        e.keep.clear();
        e.routeChunks.clear();
    }

    /**
     * What an ended run built, being put back ({@link #unbuild}): water at each block in turn, then the ground, then its
     * chunks let go. Its slot stays its own till then ({@link #holds}), so no run builds there meanwhile.
     */
    private static final class PutAway {
        final TrialRuns.Run run;
        final ServerLevel level;
        final java.util.List<BlockPos> water;
        final Map<BlockPos, BlockState> ground;
        final java.util.Set<Long> chunks;
        int next, ticks;
        long worst;

        PutAway(TrialRuns.Run run, ServerLevel level, java.util.List<BlockPos> water, Map<BlockPos, BlockState> ground,
                java.util.Set<Long> chunks) {
            this.run = run;
            this.level = level;
            this.water = water;
            this.ground = ground;
            this.chunks = chunks;
        }
    }

    /** The ended runs whose blocks are being put back, the oldest first. */
    private static final java.util.ArrayDeque<PutAway> putting = new java.util.ArrayDeque<>();

    /** The ended runs' blocks put back for up to {@code nanos} of this tick, the oldest run's first. */
    private static void putAway(long nanos) {
        long t0 = System.nanoTime();
        while (!putting.isEmpty()) {
            PutAway p = putting.peek();
            long began = System.nanoTime();
            p.ticks++;
            while (p.next < p.water.size()) {
                BlockPos pos = p.water.get(p.next++);
                if (p.level.getBlockEntity(pos) instanceof net.minecraft.world.Container box) {
                    box.clearContent(); // nothing spills out of the barrel when it goes
                }
                if (!p.level.getBlockState(pos).is(Blocks.WATER)) {
                    p.level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
                if ((p.next & 127) == 0 && System.nanoTime() - t0 >= nanos) {
                    p.worst = Math.max(p.worst, System.nanoTime() - began);
                    return;
                }
            }
            for (var g : p.ground.entrySet()) {
                p.level.setBlock(g.getKey(), g.getValue(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
            for (long chunk : p.chunks) {
                net.minecraft.world.level.ChunkPos at = new net.minecraft.world.level.ChunkPos(chunk);
                p.level.getChunkSource().removeRegionTicket(ROUTE_TICKET, at, 0, at);
            }
            p.worst = Math.max(p.worst, System.nanoTime() - began);
            Tremor.LOGGER.info("depth: {} put away in {} ticks, the slowest {} ms, {} blocks", p.run, p.ticks,
                    String.format(java.util.Locale.ROOT, "%.1f", p.worst / 1e6), p.water.size());
            putting.poll();
        }
    }

    /** A light of the lantern's: waterlogged, unlike the dry light in a shelter's pocket, which it must never take. */
    private static boolean ownLight(BlockState state) {
        return state.is(Blocks.LIGHT) && state.getValue(LightBlock.WATERLOGGED);
    }

    private static void clearBeam(Event e, ServerLevel level) {
        // The lamps belong to the Depth: one let go is gone with the light.
        e.m.floating.forEach(net.minecraft.world.entity.Entity::discard);
        e.m.floating.clear();
        for (BlockPos pos : e.m.lights.keySet()) {
            unlight(e, level, pos);
        }
        e.m.lights.clear();
    }

    /** One of the lantern's lights put out: water again, or air again where it stood in air. */
    private static void unlight(Event e, ServerLevel level, BlockPos pos) {
        BlockState here = level.getBlockState(pos);
        if (ownLight(here)) {
            level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        } else if (e.m.airLights.remove(pos) && here.is(Blocks.LIGHT)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    private static void send(Event e, ServerPlayer player) {
        e.sentBody = null; // a word of the scene may clear the client's oil: the next tells all of it
        TremorNetwork.sendToPlayer(player, new TremorDepthPayload(e.phase == Phase.INSIDE ? e.start : TremorDepthPayload.NO_SCENE,
                visibility, lookFlags, e.arriveX, ARRIVE_Y, e.arriveZ, e.play, e.seed, e.chase, e.inTunnels, e.first));
    }

    // ---- the end ----

    /** Ends the event and moves its player back where they came from, the screen left as it is. */
    private static void bringBack(ServerPlayer player) {
        Event e = remove(player.getUUID());
        TremorNetwork.sendToPlayer(player, TremorDepthPayload.INACTIVE);
        if (e == null) {
            return;
        }
        ServerLevel level = player.server.getLevel(KEY);
        if (level != null) {
            clearBeam(e, level);
            unbuild(e, level);
        }
        ServerLevel back = player.server.getLevel(e.m.fromLevel);
        if (back == null) {
            back = player.server.overworld();
        }
        Vec3 to = tremor.lair.WorldLairs.home(player, back, e.m.fromPos);
        moving = true;
        try {
            player.teleportTo(back, to.x, to.y, to.z, Set.of(), player.getYRot(), player.getXRot());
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
        Event e = remove(player.getUUID());
        ServerLevel level = player.server.getLevel(KEY);
        if (e != null && level != null) {
            clearBeam(e, level);
            unbuild(e, level);
        }
        TremorNetwork.sendToPlayer(player, TremorDepthPayload.INACTIVE);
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
        if (of(logout.getEntity().getUUID()) != null && logout.getEntity() instanceof ServerPlayer player) {
            bringBack(player);
        }
    }

    public static void onLivingDeath(LivingDeathEvent death) {
        Event e = of(death.getEntity().getUUID());
        if (e != null && death.getEntity() instanceof ServerPlayer player) {
            if (e.playing) {
                report(e, player.level().getGameTime(), "died (" + death.getSource().getMsgId() + ")" + passed(e));
            }
            drop(player);
        }
    }

    /**
     * A totem of undying answers a blow dealt to the Depth's player ({@link TrialRules}): they are put back at the
     * start of the stage they were in on the next tick ({@link #again}). True if {@code player} is the Depth's.
     */
    static boolean saved(ServerPlayer player) {
        Event e = of(player.getUUID());
        if (e == null) {
            return false;
        }
        e.m.saved = true;
        return true;
    }

    /**
     * The stage begins again for a player a totem saved: under black, back in front of the wall's hole if they were in
     * the tunnels (as a run at the hole arrives, the same tunnels), else back where the Depth begins, the creature
     * swimming up again; the way home stays the same. The lamp is the Depth's and lies in its barrel again.
     */
    private static void again(Event e, ServerPlayer player, ServerLevel level) {
        Tremor.LOGGER.info("depth: a totem saved the player: the {} again", e.inTunnels >= 0 || e.direct ? "tunnels" : "first act");
        clearBeam(e, level);
        unbuild(e, level);
        dropLamp(player);
        TremorNetwork.sendToPlayer(player, TremorDepthPayload.INACTIVE);
        nextSeed = e.seed;
        nextDirect = e.inTunnels >= 0 || e.direct;
        nextPlay = true;
        if (!e.laying.isEmpty()) {
            TrialRuns.built(e.run);
        }
        events.put(e.run.id, new Event(player, e.run));
        blackout(player, true, FADE_IN_TICKS);
    }

    /**
     * With the real death off, a blow that would have killed the Depth's player is not dealt ({@link TrialRules}):
     * running out of air, like anything else that would kill here, is being taken home unharmed, as the creature's
     * catch is then: the same black, the same way home. {@code how} names the blow, for the report. True if
     * {@code player} is the Depth's.
     */
    static boolean taken(ServerPlayer player, String how) {
        Event e = of(player.getUUID());
        if (e == null) {
            return false;
        }
        ServerLevel level = player.server.getLevel(KEY);
        if (e.phase != Phase.ENDING && level != null) {
            Tremor.LOGGER.info("depth: taken at a blow that would have killed ({})", how);
            if (e.playing) {
                report(e, level.getGameTime(), "died (" + how + ")" + passed(e));
            }
            finish(e, player, level, e.inTunnels >= 0 ? "The oil took you" : "The Depth swallowed you", "CAUGHT");
        }
        return true;
    }

    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent change) {
        if (!moving && of(change.getEntity().getUUID()) != null
                && change.getFrom() == KEY && change.getEntity() instanceof ServerPlayer player) {
            drop(player);
        }
    }

    public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent stopping) {
        // Before the players are saved (a dedicated server's stop, or the guests of a world open to LAN as its host
        // quits): whoever is still in a run goes home as at a logout. Saved in the Depth's water with no run, they came
        // back there at their next login, held under the surface by its drag, and drowned.
        for (Event e : java.util.List.copyOf(events.values())) {
            ServerPlayer player = stopping.getServer().getPlayerList().getPlayer(e.m.player);
            if (player != null) {
                bringBack(player);
            }
        }
        ServerLevel level = stopping.getServer().getLevel(KEY);
        for (Event e : events.values()) {
            if (level != null) {
                // Before the level is saved: no light or shelter left standing in the water.
                clearBeam(e, level);
                unbuild(e, level);
            }
        }
        events.clear();
        putAway(Long.MAX_VALUE); // all of it now, before the save
    }

    private static void blackout(ServerPlayer player, boolean dark, int fadeTicks) {
        TremorNetwork.sendToPlayer(player, new TremorBlackoutPayload(dark, fadeTicks));
    }
}
