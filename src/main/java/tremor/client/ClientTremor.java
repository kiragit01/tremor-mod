package tremor.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.TickRateManager;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import tremor.core.behavior.Stage;
import tremor.core.math.Vec3;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.network.TremorShapePayload;
import tremor.network.TremorStatePayload;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Client view of the entities in the current dimension: the latest server snapshots of each (by instance), interpolated
 * for rendering and sound. A dimension may have several entities, {@code spawn.distanceBetween} apart: the client hears of
 * those within the server's sync range and draws them all ({@link #renderStates}); the one nearest to the camera is
 * heard rustling and shown by the seismograph ({@link #presence}). Main (render) thread only.
 * <p>
 * Everything received belongs to the level it arrived in and is dropped when the player logs out or the client
 * level changes (another dimension). Interpolation and its timing: {@link SnapshotPlayback}.
 */
public final class ClientTremor {
    /** The playback of each entity whose state arrives, by instance; dropped once its states stop coming. */
    private static final Map<Integer, SnapshotPlayback> playbacks = new HashMap<>();
    /** The shape of each entity of the level, by instance (sent to the whole dimension, kept until it is gone). */
    private static final Map<Integer, BumpParams> shapes = new HashMap<>();
    /**
     * The shape each was drawn at when its latest one came, and the game time of that: it is drawn going from the one
     * to the other over {@link #SHAPE_TICKS} ({@link #shape}). A hill growing or shrinking to a new mass is sent a
     * new shape every few ticks; taken at once, its flanks moved in steps (the ground jumped where hills joined).
     */
    private static final Map<Integer, BumpParams> shapesBefore = new HashMap<>();
    private static final Map<Integer, Double> shapesSince = new HashMap<>();
    /** A little longer than the server's two ticks between shapes, so one change runs into the next. */
    private static final double SHAPE_TICKS = 3;
    /** The game time of the latest frame ({@link #states}). */
    private static double frameTime = Double.NaN;
    /** The leap of each entity as the server last told it, and how it is drawn, by instance. */
    private static final Map<Integer, TremorStatePayload.Leap> leapsTold = new HashMap<>();
    private static final Map<Integer, LeapView> leaps = new HashMap<>();
    /**
     * Over how much of its way (blocks) before the gap and after it the hill pours over: from this far before the edge
     * the hill on the far side starts to grow, and this far after the landing the one it left is gone.
     */
    private static final double LEAP_IN = 2.5;
    private static final double LEAP_OUT = 2.5;
    /** How fast the pouring finishes, or goes back, once the server no longer tells the leap (shares per second). */
    private static final double LEAP_SETTLE = 2;
    /**
     * How much longer the hills are drawn out toward each other halfway through the pouring (their half-length
     * toward the other end times {@code 1 + LEAP_STRETCH}, their sides narrower to match).
     */
    private static final double LEAP_STRETCH = 1.3;
    /** A hill drawn out straight up toward the other end grows by this share of its stretch. */
    private static final double LEAP_TALL = 0.5;
    /** The thickest the bridge of a leap gets (its radius), as a share of the hill's height, within these bounds. */
    private static final double BRIDGE_PER_HEIGHT = 0.6;
    private static final double BRIDGE_MIN = 1.0;
    private static final double BRIDGE_MAX = 2.0;
    /**
     * The flow of a leap over its pouring (shares of it): the tongue touches the far side at {@link #LEAP_ARRIVE} (the
     * far hill grows from then on), the hill it leaves is empty at {@link #LEAP_DRAIN}, and the tongue's tail lets go of
     * the near side from {@link #LEAP_LET_GO} on.
     */
    private static final double LEAP_ARRIVE = 0.4;
    private static final double LEAP_DRAIN = 0.75;
    private static final double LEAP_LET_GO = 0.7;
    /** The longest leap taken from the server (blocks), and how far from the entity it may start. */
    public static final double MAX_LEAP = 16;
    private static final double MAX_LEAP_DISTANCE = 64;
    private static long lastStatesNanos;
    /**
     * How a grown tremor's hill is drawn out toward its prey (the server's {@code stretch} and {@code prey}), and the way
     * it is drawn out now ({@link BumpParams#reach}), by instance: the way follows the prey as the client sees it, and
     * swings or grows toward a new one over {@link #REACH_EASE} seconds, so nothing jumps.
     */
    private static final class Reach {
        double stretch = 1;
        int prey = -1;
        Vec3 shown = Vec3.ZERO;
    }

    private static final Map<Integer, Reach> reaches = new HashMap<>();
    private static final double REACH_EASE = 0.15;
    /** The partial tick of the latest frame, for where the prey is drawn. */
    private static float framePartial;

    /**
     * How a leap is drawn: the leap, how far the hill has poured over (0..1, from the tremor's way through it), the
     * height of the hill before it began, and whether the tremor has left the ground it leaves.
     */
    private static final class LeapView {
        TremorStatePayload.Leap leap;
        double share;
        double rest = Double.NaN;
        boolean gone;
    }
    /** Level the received data belongs to, null before anything arrived. */
    private static ClientLevel owner;
    /** The nearest entity as of the latest {@link #renderState} call, null if there is none. */
    private static Presence presence;

    private ClientTremor() {
    }

    /** Autotests only: the tremors' states received since {@link #countStates} (-1: not counting), their bytes. */
    private static long statesCounted = -1, statesBytes, statesSince, slowStates;
    private static final net.minecraft.network.FriendlyByteBuf SIZE = new net.minecraft.network.FriendlyByteBuf(
            io.netty.buffer.Unpooled.buffer());

    /** Autotests only ({@code probe states-count}): counts the states received from now on. */
    public static String countStates() {
        statesCounted = 0;
        statesBytes = 0;
        slowStates = 0;
        statesSince = System.nanoTime();
        return "probe: the tremors' states counted from now";
    }

    /** Autotests only ({@code probe states}): what came since {@link #countStates}, a second's worth. */
    public static String statesCounted() {
        double seconds = (System.nanoTime() - statesSince) / 1e9;
        if (statesCounted < 0 || seconds <= 0) {
            return "probe: the tremors' states are not counted";
        }
        // A custom payload's frame: the length, the packet's id, the payload's id ("tremor:state").
        long framed = statesBytes + statesCounted * (2 + 1 + 1 + "tremor:state".length());
        return String.format(java.util.Locale.ROOT, "probe: tremor states %.1f s: %d (%.0f a second, %.0f%% told slow),"
                        + " %.1f KB/s of payload, %.1f KB/s with the packets' frames", seconds, statesCounted,
                statesCounted / seconds, 100.0 * slowStates / Math.max(1, statesCounted), statesBytes / seconds / 1024,
                framed / seconds / 1024);
    }

    public static void acceptState(TremorStatePayload payload) {
        long now = System.nanoTime();
        if (statesCounted >= 0) {
            statesCounted++;
            slowStates += payload.next() > 2 ? 1 : 0;
            SIZE.clear();
            TremorStatePayload.STREAM_CODEC.encode(SIZE, payload);
            statesBytes += SIZE.readableBytes();
        }
        adopt(Minecraft.getInstance().level);
        if (!payload.present()) {
            playbacks.remove(payload.instance());
            reaches.remove(payload.instance());
            shapes.remove(payload.instance());
            shapesBefore.remove(payload.instance());
            shapesSince.remove(payload.instance());
            leapsTold.remove(payload.instance());
            leaps.remove(payload.instance());
            return;
        }
        int rippleAge = payload.rippleAge();
        long rippleStart = rippleAge >= 0 && rippleAge < TremorStatePayload.NO_RIPPLE
                ? payload.gameTime() - rippleAge : SnapshotPlayback.NO_RIPPLE;
        SnapshotPlayback.Snapshot snap = SnapshotPlayback.Snapshot.of(payload.gameTime(), payload.position(),
                payload.normal(), payload.forward(), payload.velocity(), payload.amplitude(), payload.phase(),
                payload.stage(), rippleStart, payload.lurk());
        if (snap != null) {
            playbacks.computeIfAbsent(payload.instance(), instance -> new SnapshotPlayback())
                    .accept(payload.instance(), snap, now, payload.next());
            if (payload.stretch() > 1 && Float.isFinite(payload.stretch()) || reaches.containsKey(payload.instance())) {
                Reach reach = reaches.computeIfAbsent(payload.instance(), i -> new Reach());
                reach.stretch = Float.isFinite(payload.stretch()) ? Math.min(2, payload.stretch()) : 1;
                if (payload.prey() >= 0) {
                    reach.prey = payload.prey();
                }
            }
            if (sane(payload.leap(), payload.position())) {
                leapsTold.put(payload.instance(), payload.leap());
            } else {
                leapsTold.remove(payload.instance());
            }
        }
    }

    public static void acceptShape(TremorShapePayload payload) {
        adopt(Minecraft.getInstance().level);
        BumpParams drawn = shape(payload.instance(), frameTime);
        if (drawn != null && !Double.isNaN(frameTime)) {
            shapesBefore.put(payload.instance(), drawn);
            shapesSince.put(payload.instance(), frameTime);
        }
        shapes.put(payload.instance(), payload.params());
    }

    /** The shape of the entity {@code instance} as drawn at {@code gameTime}: on its way to its latest; null: none. */
    private static BumpParams shape(int instance, double gameTime) {
        BumpParams latest = shapes.get(instance), before = shapesBefore.get(instance);
        if (latest == null || before == null) {
            return latest;
        }
        double share = (gameTime - shapesSince.get(instance)) / SHAPE_TICKS;
        if (!(share >= 0 && share < 1)) { // also a clock set back, or not a number
            shapesBefore.remove(instance);
            shapesSince.remove(instance);
            return latest;
        }
        return before.blend(latest, share);
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    /**
     * The state this frame of every entity known (whose shape has come too), the nearest to the camera first; empty if
     * there is none. Whether any of it is high enough to be drawn is up to the caller. Call once per frame (the
     * renderer does, also when it draws nothing): this advances every playback and updates {@link #presence()}.
     *
     * @param partialTick partial game tick of the frame
     */
    public static List<RenderState> renderStates(ClientLevel level, float partialTick) {
        if (level == null) {
            presence = null;
            return List.of();
        }
        adopt(level);
        framePartial = partialTick;
        TickRateManager rates = level.tickRateManager();
        boolean running = rates.runsNormally() && !Minecraft.getInstance().isPaused();
        // The sum in doubles: a long and a float add as floats, which hold whole ticks only from 8.4 million on (a
        // world five days old) and every fourth from 33.5 million (twenty days): the drawn time went in steps, the
        // playback chased it and the creature's speed swung, rings were scanned anew every few frames (the review).
        return states((double) level.getGameTime() + partialTick, rates.tickrate(), running);
    }

    /**
     * Advances every playback to {@code gameTime} (one whose states stopped coming is dropped), sets {@link #presence}
     * to the entity nearest to the camera and returns the render states of all whose shape is known, nearest first.
     */
    private static List<RenderState> states(double gameTime, double tickRate, boolean running) {
        long nanos = System.nanoTime();
        double dt = lastStatesNanos == 0 ? 0 : Math.min(0.1, (nanos - lastStatesNanos) / 1e9);
        lastStatesNanos = nanos;
        frameTime = gameTime;
        net.minecraft.world.phys.Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 eye = new Vec3(camera.x, camera.y, camera.z);
        List<RenderState> states = new ArrayList<>();
        List<Double> distances = new ArrayList<>();
        SnapshotPlayback.Sample best = null;
        int bestInstance = 0;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (Iterator<Map.Entry<Integer, SnapshotPlayback>> it = playbacks.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Integer, SnapshotPlayback> entry = it.next();
            SnapshotPlayback.Sample sample = entry.getValue().sample(gameTime, nanos, tickRate, running);
            if (sample == null) {
                if (entry.getValue().isEmpty()) {
                    reaches.remove(entry.getKey());
                    leapsTold.remove(entry.getKey());
                    leaps.remove(entry.getKey());
                    it.remove(); // gone stale: out of the sync range, or gone without word
                }
                continue;
            }
            double distance = sample.frame().center().distance(eye);
            if (distance < bestDistance && !tremor.network.TremorStatePayload.crawler(entry.getKey())) {
                bestDistance = distance;
                best = sample;
                bestInstance = entry.getKey();
            }
            BumpParams shape = shape(entry.getKey(), gameTime);
            if (shape != null) {
                // Lying in wait it is round, wide, low and breathing (core Ambush), more so as it settles in.
                BumpParams drawn = shape.lurking(sample.lurk(), tremor.core.behavior.Ambush.SPREAD).withAmplitude(
                        sample.amplitude() * tremor.core.behavior.Ambush.breath(gameTime / 20.0, sample.lurk()))
                        .withReach(reach(entry.getKey(), sample.frame(), dt));
                RenderState state = new RenderState(sample.frame(), drawn, shape.amplitude(), sample.phase(),
                        entry.getKey(), sample.stage(), sample.rippleAge(), null);
                for (RenderState part : pour(state, dt)) {
                    double d = part.frame().center().distance(eye);
                    int where = 0;
                    while (where < distances.size() && distances.get(where) <= d) {
                        where++;
                    }
                    distances.add(where, d);
                    states.add(where, part);
                }
            }
        }
        presence = best == null ? null : new Presence(best.frame().center(), running ? best.velocity() : Vec3.ZERO,
                best.amplitude(), best.stage(), bestInstance);
        lastStates = List.copyOf(states);
        return states;
    }

    private static List<RenderState> lastStates = List.of();

    /** The render states of the latest frame, nearest to the camera first (the debug probe picks and reports them). */
    public static List<RenderState> lastStates() {
        return lastStates;
    }

    /**
     * The hills of an entity this frame: its own, and while it leaps across a gap (the user's wish) the hill pours over
     * from where it leaves to where it lands. How far it has poured ({@code share}) follows the tremor's way: from
     * {@link #LEAP_IN} blocks before the edge, across the gap, to {@link #LEAP_OUT} blocks after the landing. Before the
     * gap its own hill sinks as one grows where it will land; across the gap one stands at each end, the height going
     * from the first to the second; after it, its own hill rises as the one it left sinks away. Once the server no
     * longer tells the leap, the pouring finishes (or goes back, if it never left) on its own.
     */
    private static List<RenderState> pour(RenderState own, double dt) {
        int instance = own.instance();
        TremorStatePayload.Leap told = leapsTold.get(instance);
        LeapView view = leaps.get(instance);
        if (told == null && view == null) {
            return List.of(own);
        }
        if (view == null) {
            view = new LeapView();
            leaps.put(instance, view);
        }
        if (Double.isNaN(view.rest) || told == null && view.leap == null) {
            view.rest = own.params().amplitude();
        }
        Vec3 c = own.frame().center();
        if (told != null) {
            if (view.leap == null || told.to().distanceSquared(view.leap.to()) > 1e-6) {
                view.leap = told;
                view.gone = false;
                view.share = 0;
                view.rest = Math.max(view.rest, own.params().amplitude());
            }
            Vec3 a = told.from(), b = told.to(), ab = b.sub(a);
            double length = ab.length();
            double t = length < 1e-6 ? 1 : c.sub(a).dot(ab) / (length * length);
            double way = t <= 0 ? -c.distance(a) : t >= 1 ? length + c.distance(b) : t * length;
            view.gone |= t > 0;
            view.share = Math.max(0, Math.min(1, (way + LEAP_IN) / (LEAP_IN + length + LEAP_OUT)));
        } else {
            // No longer told: it finishes pouring if it has left, it goes back if it never did.
            view.share = view.gone ? Math.min(1, view.share + dt * LEAP_SETTLE)
                    : Math.max(0, view.share - dt * LEAP_SETTLE);
            if (view.share <= 0 || view.share >= 1) {
                leaps.remove(instance);
                return List.of(own);
            }
        }
        TremorStatePayload.Leap leap = view.leap;
        double p = view.share, rest = view.rest;
        // One mass: what the hill it leaves still holds, what has come into the one it lands in, what is on its way.
        double left = 1 - smoothstep(p / LEAP_DRAIN);
        double arrived = smoothstep((p - LEAP_ARRIVE) / (1 - LEAP_ARRIVE));
        double moving = Math.max(0, 1 - left - arrived);
        double head = smoothstep(p / LEAP_ARRIVE), tail = smoothstep((p - LEAP_LET_GO) / (1 - LEAP_LET_GO));
        double thickest = Math.max(BRIDGE_MIN, Math.min(BRIDGE_MAX, BRIDGE_PER_HEIGHT * rest));
        Bridge bridge = new Bridge(leap.from(), leap.to(), head, tail,
                thickest * Math.min(1, Math.sqrt(moving / Math.max(0.15, head - tail))));
        Vec3 a = leap.from(), b = leap.to();
        boolean before = !view.gone, across = view.gone && c.sub(a).dot(b.sub(a)) < b.sub(a).dot(b.sub(a));
        List<RenderState> parts = new ArrayList<>(3);
        // Drawn out toward each other while much is on its way: each hill's front faces the other end of the leap.
        double stretch = 1 + LEAP_STRETCH * Math.min(1, 2 * moving);
        // Its own hill: the one it leaves before the gap (heading for it: its front), nothing across it, the one it
        // lands in after it (heading away: its back faces the gap).
        double ownHeight = before ? rest * left : across ? 0 : rest * arrived;
        parts.add(drawnOut(own, own.frame(), ownHeight, instance, stretch, (before ? a : b).sub(c).add(b.sub(a)
                .scale(before ? 1 : -1)), before).withBridge(bridge));
        // A normal told as none (BumpFrame.normalOr) is the way to the other end: an older server tells it.
        if (!before) {
            parts.add(drawnOut(own, new BumpFrame(a, BumpFrame.normalOr(leap.fromNormal(), b.sub(a)),
                    b.sub(a)), rest * left, -(instance * 2 + 1), stretch, b.sub(a), true));
        }
        if (before || across) {
            parts.add(drawnOut(own, new BumpFrame(b, BumpFrame.normalOr(leap.toNormal(), a.sub(b)),
                    a.sub(b)), rest * arrived, -(instance * 2 + 2), stretch, a.sub(b), true));
        }
        return parts;
    }

    /**
     * A hill of the leap, {@code height} high and drawn out {@code k} times toward the other end ({@code toward}, from
     * its centre): where that end is beside it, its front ({@code front}) or back half-length longer and its sides
     * narrower by the square root; where it is over it (a leap straight up to a ceiling), taller and narrower all
     * round. No trailing dip.
     */
    private static RenderState drawnOut(RenderState own, BumpFrame frame, double height, int instance, double k,
                                        Vec3 toward, boolean front) {
        BumpParams p = own.params();
        Vec3 dir = toward.normalize();
        BumpParams shape;
        if (!dir.isNearZero() && Math.abs(dir.dot(frame.normal())) > 0.7) {
            double narrow = 1 / Math.sqrt(k);
            shape = new BumpParams(p.amplitude(), p.sigmaFront() * narrow, p.sigmaBack() * narrow,
                    p.sigmaSide() * narrow, p.trailLag(), p.trailSigma(), 0, p.jitter());
            height *= 1 + LEAP_TALL * (k - 1);
        } else {
            shape = new BumpParams(p.amplitude(), front ? p.sigmaFront() * k : p.sigmaFront(),
                    front ? p.sigmaBack() : p.sigmaBack() * k, p.sigmaSide() / Math.sqrt(k), p.trailLag(),
                    p.trailSigma(), 0, p.jitter());
        }
        return new RenderState(frame, shape.withAmplitude(height), own.fullAmplitude(), own.timeSeconds(),
                instance, own.stage(), instance == own.instance() ? own.rippleAgeSeconds() : Double.NaN, null);
    }

    /**
     * The way the hill of {@code instance} is drawn out toward its prey this frame ({@link BumpParams#reach}), or null:
     * toward where the prey is drawn, in the hill's plane, as long as the server's stretch less 1; eased from the way it
     * was drawn out last frame ({@code dt} seconds ago). Gone once it is back to nothing and the server says none.
     */
    private static Vec3 reach(int instance, BumpFrame frame, double dt) {
        Reach reach = reaches.get(instance);
        if (reach == null) {
            return null;
        }
        Vec3 target = Vec3.ZERO;
        net.minecraft.world.entity.Entity prey = reach.stretch > 1 && owner != null ? owner.getEntity(reach.prey) : null;
        if (prey != null) {
            net.minecraft.world.phys.Vec3 at = prey.getPosition(framePartial);
            Vec3 toward = new Vec3(at.x, at.y, at.z).sub(frame.center()).projectOnPlane(frame.normal());
            if (toward.length() > 0.25) {
                target = toward.normalize().scale(reach.stretch - 1);
            }
        }
        reach.shown = reach.shown.lerp(target, 1 - Math.exp(-dt / REACH_EASE));
        if (reach.stretch <= 1 && reach.shown.length() < 1e-3) {
            reaches.remove(instance);
            return null;
        }
        return reach.shown;
    }

    /** Whether a leap the server tells is one to draw: finite, at most {@link #MAX_LEAP} long, near the entity. */
    private static boolean sane(TremorStatePayload.Leap leap, Vec3 position) {
        return leap != null && leap.from().isFinite() && leap.to().isFinite() && leap.fromNormal().isFinite()
                && leap.toNormal().isFinite() && leap.from().distance(leap.to()) <= MAX_LEAP
                && leap.from().distance(position) <= MAX_LEAP_DISTANCE;
    }

    static double smoothstep(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /**
     * The entity nearest to the camera in the current level as of the latest frame, for effects that follow it between
     * frames (the rustle, the seismograph); null if there is none.
     */
    public static Presence presence() {
        return presence;
    }

    /** Binds the received data to {@code level}; anything received in another level is dropped. */
    private static void adopt(ClientLevel level) {
        if (level != owner) {
            if (owner != null) {
                clear();
            }
            owner = level;
        }
    }

    private static void clear() {
        playbacks.clear();
        shapes.clear();
        shapesBefore.clear();
        shapesSince.clear();
        frameTime = Double.NaN;

        leapsTold.clear();
        leaps.clear();
        reaches.clear();
        owner = null;
        presence = null;
        lastStates = List.of();
    }

    /**
     * @param frame            interpolated bump frame (centre on the skin, smoothed normal, forward)
     * @param params           shape with the current (interpolated) amplitude, which may be below the render
     *                         threshold (diving) or negative
     * @param fullAmplitude    the shape's own amplitude, as the server sent it: the bump's full height, before the
     *                         stage factor and the dives scale it into {@code params}
     * @param timeSeconds      animation clock for the jitter
     * @param instance         entity instance, changes on respawn
     * @param stage            aggression stage (SPEC 8)
     * @param rippleAgeSeconds age of the latest ground ripple (SPEC 8, ALERT) on the playback clock: advances
     *                         smoothly between snapshots and stands still while the game is paused; NaN if none has
     *                         started. It keeps growing after the ripple is over; when that is, is up to the renderer.
     */
    public record RenderState(BumpFrame frame, BumpParams params, double fullAmplitude, double timeSeconds,
                              int instance, Stage stage, double rippleAgeSeconds, Bridge bridge) {
        /** The same, with the bridge of a leap the entity pours over. */
        RenderState withBridge(Bridge bridge) {
            return new RenderState(frame, params, fullAmplitude, timeSeconds, instance, stage, rippleAgeSeconds,
                    bridge);
        }
    }

    /**
     * The tongue of ground flowing across a gap in a leap, from where the entity leaves the ground ({@code from}) to
     * where it lands ({@code to}): how far along the line its head has come and its tail has moved on (shares of the
     * line, 0..1) and how thick it is now (its radius, blocks, before the neck the renderer gives it).
     */
    public record Bridge(Vec3 from, Vec3 to, double head, double tail, double radius) {
    }

    /**
     * Where the entity is and how it moves, interpolated.
     *
     * @param center    bump centre on the skin
     * @param velocity  blocks per second; zero while the game time stands still (paused, frozen)
     * @param amplitude current height of the bump (low or negative while diving)
     * @param stage     aggression stage (SPEC 8)
     * @param instance  entity instance, changes on respawn
     */
    public record Presence(Vec3 center, Vec3 velocity, double amplitude, Stage stage, int instance) {
    }
}
