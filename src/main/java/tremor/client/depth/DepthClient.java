package tremor.client.depth;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.joml.Matrix4f;
import tremor.Tremor;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthChase;
import tremor.core.depth.DepthLunge;
import tremor.core.depth.DepthRoute;
import tremor.core.depth.DepthSpine;
import tremor.depth.Depth;
import tremor.network.TremorDepthPayload;
import tremor.network.TremorHuntPayload;

/**
 * The Depth as its player's client sees it ({@link Depth}): the scene's state from the server, the water's fog (as far
 * as the visibility in use, its colour lighter and bluer looking up and black looking down, eased), the marine snow
 * drifting round the player, the player floating at their depth, and the gentle push away from the creature's side;
 * the creature itself is drawn by {@link tremor.client.render.DepthRenderer}.
 */
public final class DepthClient {
    public static final ResourceLocation EFFECTS = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth");
    /** The fog's colour looking straight down, level and straight up. */
    private static final float[] DOWN = {0.0f, 0.002f, 0.006f}, LEVEL = {0.010f, 0.030f, 0.055f},
            UP = {0.075f, 0.165f, 0.250f}, SHALLOW = {0.20f, 0.38f, 0.52f};
    /** How fast the fog's colour follows the view (time constant, seconds): a sense of light, not a switch. */
    private static final double COLOUR_EASE = 0.6;
    /** Marine snow: how far round the camera it drifts (blocks) and how much of it at a time. */
    private static final double SNOW_RADIUS = 16;
    private static final int SNOW_PER_TICK = 2;
    /** None nearer the camera than this (blocks), coming in from nothing out to {@link #SNOW_FULL}: never in the face. */
    private static final double SNOW_NEAR = 5, SNOW_FULL = 9;
    /** The slow current the snow drifts on (blocks a tick): level, a little sinking, the same way everywhere. */
    private static final double[] CURRENT = {0.0042, -0.0018, 0.0026};
    /** How far round a plain lamp floating lit its halo of specks reaches (blocks). */
    private static final double HALO = 2.5;
    /** Closer than this to the creature's side (blocks) the player is pushed away from it, harder the closer. */
    private static final double PUSH_FROM = 3.5;
    /**
     * Swimming up slows from this many blocks under the surface, more and more, until it stops short of the last
     * {@code RISE_NEVER}: the surface seems near and never comes.
     */
    private static final double RISE_SLOWS = 35, RISE_NEVER = 15;
    /**
     * The open water has no floor to reach, and its bottom is never to be seen (the owner, 2026-11-14): swimming down
     * slows from this height over the dimension's bottom, more and more, to nothing above {@code SINK_NEVER}; under
     * the same height the server counts them out of bounds ({@code DepthLunge.FLOOR_Y}) and the creature takes them
     * from below. The route never goes below {@code DepthRoute.LOWEST}.
     */
    private static final double SINK_SLOWS = 70, SINK_NEVER = 50;
    /** How strongly the drifting snow is drawn down now (0..1): the creature coming up from below. */
    private static double pull;
    /**
     * A current of a quiet stretch ({@link #stream}): the way it carries the snow now (blocks a tick), its speed, two
     * ways square to it (the stream meanders along them), how thick with snow it comes, and the tick it was told last.
     */
    private static double streamX, streamY, streamZ, streamSpeed, streamThick;
    private static final double[] streamA = new double[3], streamB = new double[3];
    private static long streamTick = Long.MIN_VALUE;
    /**
     * How many more specks a tick a current at its thickest brings; they are let in where they will cross the
     * swimmer's light: from this near to this far along the way they look, this far to every side of it, and up to
     * this far up the current from there (blocks).
     */
    private static final int STREAM_SNOW = 20;
    private static final double STREAM_NEAR = 3, STREAM_REACH = 19, STREAM_WIDE = 5.5, STREAM_UP = 12;

    /**
     * A current through the water round the swimmer, told every tick it runs ({@code
     * tremor.client.render.DepthQuietRenderer}): the marine snow streams {@code (x, y, z)} blocks a tick, all of it one
     * way on a slow meander, and the water it brings is {@code thick} with snow of its own (0..1). The snow alone is
     * carried: nothing ever moves the swimmer.
     */
    public static void stream(double x, double y, double z, double thick) {
        ClientLevel level = Minecraft.getInstance().level;
        double speed = Math.sqrt(x * x + y * y + z * z);
        if (level == null || speed < 1e-6) {
            return;
        }
        streamX = x;
        streamY = y;
        streamZ = z;
        streamSpeed = speed;
        streamThick = thick;
        streamTick = level.getGameTime();
        // Square to its way: level across it, and the third.
        double flat = Math.hypot(x, z);
        streamA[0] = flat < 1e-6 ? 1 : -z / flat;
        streamA[1] = 0;
        streamA[2] = flat < 1e-6 ? 0 : x / flat;
        streamB[0] = (y * streamA[2] - z * streamA[1]) / speed;
        streamB[1] = (z * streamA[0] - x * streamA[2]) / speed;
        streamB[2] = (x * streamA[1] - y * streamA[0]) / speed;
    }

    private static boolean streaming(ClientLevel level) {
        return level.getGameTime() - streamTick <= 2;
    }
    /** Decompression sickness, kept as the server keeps it ({@link tremor.core.depth.DepthBends}), for what it shows. */
    private static final tremor.core.depth.DepthBends BENDS = new tremor.core.depth.DepthBends();

    private static TremorDepthPayload state = TremorDepthPayload.INACTIVE;
    private static double look = 0;
    private static long lookAt = -1;

    private DepthClient() {
    }

    public static void accept(TremorDepthPayload payload) {
        if (payload.active() && !state.active()) {
            anchor = new tremor.core.depth.DepthAnchor(payload.x(), payload.y(), payload.z());
        }
        if (payload.active() && payload.play() && (tunnelsAhead == null || aheadSeed != payload.seed()
                || aheadFirst != payload.first())) {
            // The tunnels hang on the seed alone (and whether it is a first trial) and take 50 to 700 ms to work out:
            // off the render thread, from the run's first word, long before the player swims into the hole (where it
            // was a frame that long).
            long seed = payload.seed();
            boolean first = payload.first();
            aheadSeed = seed;
            aheadFirst = first;
            tunnelsAhead = java.util.concurrent.CompletableFuture.supplyAsync(() -> tremor.core.depth.DepthTunnels.of(seed, first));
        }
        state = payload;
        if (!payload.active()) {
            hunt = huntBefore = TremorHuntPayload.NONE;
            BENDS.reset();
        }
        if (!payload.active() || payload.tunnels() < 0) {
            oil = oilBefore = tremor.network.TremorOilPayload.NONE;
        }
    }

    public static TremorDepthPayload state() {
        return state;
    }

    /**
     * How sick with decompression the player is now, 0..1 ({@link tremor.core.depth.DepthBends#sickness}): the edges
     * of the view darken and redden with it, veins creeping in ({@link BendsOverlay}), the ears ring and the heart pounds
     * ({@code tremor.client.sound.TrialSoundscape}); whole, the server hurts them. Nothing moves the camera.
     */
    public static double bends() {
        return state.active() && here() ? BENDS.sickness() : 0;
    }

    private static tremor.network.TremorOilPayload oil = tremor.network.TremorOilPayload.NONE, oilBefore = oil;
    /** How violet the block light is now (0..1), eased after the lamp's ultraviolet. */
    private static double uvTint;

    /**
     * The oil creature in the tunnels, every tick: the one before is kept, to draw its head between the two; its body
     * and stains as last told when they come as the same ({@link tremor.network.TremorOilPayload#same}).
     */
    public static void acceptOil(tremor.network.TremorOilPayload payload) {
        if (payload.same()) {
            payload = payload.withPartsOf(oil);
        }
        oilBefore = oil.on() ? oil : payload;
        oil = payload;
    }

    /** The oil creature now, and a tick before. */
    public static tremor.network.TremorOilPayload oil() {
        return oil;
    }

    public static tremor.network.TremorOilPayload oilBefore() {
        return oilBefore;
    }

    private static DepthRoute route;
    private static long routeSeed;

    /** Seconds since the creature set off along the route after the player, or NaN if it has not. */
    public static double chaseTime(float partialTick) {
        ClientLevel level = Minecraft.getInstance().level;
        long since = state.chase() >= 0 ? state.chase() : hunt.on() ? hunt.lunge() : -1;
        if (!state.active() || since < 0 || !here()) {
            return Double.NaN;
        }
        return (level.getGameTime() + (double) partialTick - since) / 20.0;
    }

    /** Seconds since the creature began to come up from below at a player out of bounds, or NaN. */
    public static double lungeTime(float partialTick) {
        ClientLevel level = Minecraft.getInstance().level;
        if (!state.active() || !hunt.on() || hunt.lunge() < 0 || !here()) {
            return Double.NaN;
        }
        return (level.getGameTime() + (double) partialTick - hunt.lunge()) / 20.0;
    }

    /** How far open the maw is while it comes up from below ({@link DepthLunge#maw}), or -1 if it does not. */
    public static double lungeMaw(float partialTick) {
        double since = lungeTime(partialTick);
        return since >= 0 ? DepthLunge.maw(since) : -1;
    }

    /** Where the creature's body lies at {@code t} (seconds into the scene): the first frame's pose, or on the route. */
    public static DepthChase.Pose pose(double t, float partialTick) {
        if (hunt.on() && here()) {
            // Between the last two ticks the server sent.
            TremorHuntPayload a = huntBefore.on() ? huntBefore : hunt, b = hunt;
            double k = partialTick;
            double fx = a.fx() + (b.fx() - a.fx()) * k, fy = a.fy() + (b.fy() - a.fy()) * k, fz = a.fz() + (b.fz() - a.fz()) * k;
            double l = Math.max(1e-9, Math.sqrt(fx * fx + fy * fy + fz * fz));
            return DepthChase.Pose.facing(a.x() + (b.x() - a.x()) * k, a.y() + (b.y() - a.y()) * k,
                    a.z() + (b.z() - a.z()) * k, new double[]{fx / l, fy / l, fz / l});
        }
        return DepthChase.scene(t, anchor.x(partialTick), anchor.y(partialTick), anchor.z(partialTick), state.visibility(),
                hunt.opening() == 1, hunt.wx(), hunt.wz());
    }

    /** The first frame's pose at {@code t} as it is played now, chase or not: the tail's loose blocks follow it. */
    public static DepthChase.Pose scene(double t) {
        return DepthChase.scene(t, anchor.x(0), anchor.y(0), anchor.z(0), state.visibility(), hunt.opening() == 1,
                hunt.wx(), hunt.wz());
    }

    /**
     * Where the first frame is played ({@link tremor.core.depth.DepthAnchor}): the arrival, and in play wherever the
     * player goes meanwhile, stepped every tick from this client's own player as the server steps its own.
     */
    private static tremor.core.depth.DepthAnchor anchor = new tremor.core.depth.DepthAnchor(0, 0, 0);

    private static TremorHuntPayload hunt = TremorHuntPayload.NONE, huntBefore = hunt;

    /** The head's past path and the body's bend this frame ({@link DepthSpine}): each slice's offset up and across. */
    private static final DepthSpine SPINE = new DepthSpine();
    private static final double[] BEND_V = new double[DepthBody.LENGTH], BEND_W = new double[DepthBody.LENGTH];

    /** Records where the head is now and works out the body's bend for this frame. */
    public static void bend(DepthChase.Pose pose, double t) {
        SPINE.record(pose.x(), pose.y(), pose.z());
        SPINE.offsets(pose, t, BEND_V, BEND_W);
    }

    public static double[] bendV() {
        return BEND_V;
    }

    public static double[] bendW() {
        return BEND_W;
    }

    /** The creature as the server last told it, the first frame's way and the route. */
    public static TremorHuntPayload hunt() {
        return hunt;
    }

    /** The creature hunting the player, every tick: the one before is kept, to draw it between the two. */
    public static void acceptHunt(TremorHuntPayload payload) {
        huntBefore = hunt;
        hunt = payload;
    }

    /** How far along the route the line is gone: up to the last shelter the creature ate. */
    public static double eatenTo(float partialTick) {
        DepthRoute r = route();
        double to = Double.NEGATIVE_INFINITY;
        for (int i = 1; r != null && i < hunt.eaten().length; i++) {
            if (hunt.eaten()[i] >= 0) {
                to = Math.max(to, r.s(i));
            }
        }
        return to;
    }

    /** How much is left of shelter {@code i} (1 whole, 0 gone): it breaks up over a second once eaten. */
    public static double shelterLeft(int i, float partialTick) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || i >= hunt.eaten().length || hunt.eaten()[i] < 0) {
            return 1;
        }
        double since = (level.getGameTime() + (double) partialTick - hunt.eaten()[i]) / 20.0;
        return Math.max(0, Math.min(1, 1 - since / DepthChase.BREAK));
    }

    /** This run's route, or null if the scene does not go on into play. */
    /** The difficulty the route was laid on, as the server says ({@code Difficulty#gameLevel}). */
    static int legs() {
        return hunt.legs();
    }

    public static DepthRoute route() {
        if (!state.play()) {
            return null;
        }
        if (route == null || routeSeed != state.seed() || routeFirst != hunt.first() || routeX != hunt.rx()) {
            // Laid when the first frame ended, from where the player was; until then (and at the hole) the seed's own.
            route = hunt.laid() ? DepthRoute.of(state.seed(), hunt.rx(), hunt.ry(), hunt.rz(), hunt.yaw(), hunt.first(),
                    hunt.legs())
                    : DepthRoute.of(state.seed(), state.x(), state.y(), state.z());
            routeSeed = state.seed();
            routeFirst = hunt.first();
            routeX = hunt.rx();
        }
        return route;
    }

    private static float routeFirst;
    private static double routeX;

    /** Whether the route is there to be drawn: laid, or known from the start (a run at the hole). */
    public static boolean routeShown() {
        return hunt.first() != 0;
    }

    private static tremor.core.depth.DepthTunnels tunnels;
    private static long tunnelsSeed;
    private static boolean tunnelsFirst;
    /** The tunnels being worked out ahead ({@link #accept}), and for which seed (and whether a first trial's). */
    private static java.util.concurrent.CompletableFuture<tremor.core.depth.DepthTunnels> tunnelsAhead;
    private static long aheadSeed;
    private static boolean aheadFirst;

    /** This run's tunnels behind the wall's hole, or null if the scene does not go on into play. */
    public static tremor.core.depth.DepthTunnels tunnels() {
        if (route() == null) {
            return null;
        }
        if (tunnels == null || tunnelsSeed != state.seed() || tunnelsFirst != state.first()) {
            long seed = state.seed();
            boolean first = state.first();
            tunnels = tunnelsAhead != null && aheadSeed == seed && aheadFirst == first ? tunnelsAhead.join()
                    : tremor.core.depth.DepthTunnels.of(seed, first);
            tunnelsSeed = seed;
            tunnelsFirst = first;
        }
        return tunnels;
    }

    /** The world point of a point in the tunnels' cells, or null if there are none. */
    public static double[] tunnelPoint(double a, double b, double k) {
        DepthRoute r = route();
        if (r == null) {
            return null;
        }
        int[] facing = tremor.core.depth.DepthWall.facing(r);
        int h = r.hole();
        double[] w = tremor.core.depth.DepthTunnels.worldPoint(facing, a, b, k);
        return new double[]{Math.floor(r.x(h)) + w[0], Math.floor(r.y(h)) + w[1], Math.floor(r.z(h)) + w[2]};
    }

    /** The point in the tunnels' cells of a world point (there must be a route). */
    public static double[] cellOf(double x, double y, double z) {
        DepthRoute r = route();
        int[] facing = tremor.core.depth.DepthWall.facing(r);
        int h = r.hole();
        return tremor.core.depth.DepthTunnels.cellPoint(facing, x - Math.floor(r.x(h)), y - Math.floor(r.y(h)),
                z - Math.floor(r.z(h)));
    }

    /** The middle of the top cell of the shaft into the cave, in the world, or null. */
    public static double[] shaftTop() {
        tremor.core.depth.DepthTunnels t = tunnels();
        if (t == null) {
            return null;
        }
        int[] top = t.way().get(t.way().size() - 1);
        return tunnelPoint(top[0] + 0.5, top[1] + 0.5, top[2] + 0.5);
    }

    /**
     * The game's own specks drifting in water ({@code underwater}) are not made in the Depth at all (the owner,
     * 2026-11-14: the big flakes he saw were these, not the mod's marine snow); anywhere else the game's maker of them
     * makes them as ever. The mods' makers are registered after the game's, so this one is the one asked.
     */
    public static void onRegisterParticles(net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(net.minecraft.core.particles.ParticleTypes.UNDERWATER, sprites -> {
            net.minecraft.client.particle.ParticleProvider<net.minecraft.core.particles.SimpleParticleType> game =
                    new net.minecraft.client.particle.SuspendedParticle.UnderwaterProvider(sprites);
            return (type, level, x, y, z, dx, dy, dz) -> level.dimension() == Depth.KEY ? null
                    : game.createParticle(type, level, x, y, z, dx, dy, dz);
        });
    }

    /** Whether the client's level is the Depth. */
    public static boolean here() {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && level.dimension() == Depth.KEY;
    }

    /** Seconds into the scene, or NaN if there is none here. */
    public static double time(float partialTick) {
        ClientLevel level = Minecraft.getInstance().level;
        if (!state.active() || !here()) {
            return Double.NaN;
        }
        return (level.getGameTime() + (double) partialTick - state.start()) / 20.0;
    }

    public static void onRegisterDimensionEffects(RegisterDimensionSpecialEffectsEvent event) {
        event.register(EFFECTS, new Sky());
    }

    /** Whether the Depth's water fog is the camera's now (also read by {@link tremor.client.render.PackFog}). */
    public static boolean underWater(Camera camera) {
        // In a shelter's air pocket of the first act too: else, as the eyes come out, the water in the throat shows
        // for a moment under the game's own fog, pale grey like daylight.
        return here() && (camera.getFluidInCamera() == FogType.WATER
                || camera.getFluidInCamera() == FogType.NONE && state.active() && state.tunnels() < 0);
    }

    /**
     * How far one sees in the water: the scene's visibility, or a film's (the client's config, so it holds in a
     * replay's playback too). Only the sight: the scene is played by the visibility whatever this is.
     */
    public static double fog() {
        int film = tremor.config.TremorConfig.CLIENT.filmFogDistance.get();
        return film > 0 ? film : state.visibility();
    }

    /**
     * Whether a shader pack draws the Depth's water with its own fog alone (the client's {@code effects.packWaterFog}
     * off): thinner than ours (Complementary's is 63 % at the visibility, 98 % at twice it).
     */
    public static boolean packFog() {
        return tremor.client.render.ShaderPack.active() && !tremor.config.TremorConfig.CLIENT.packWaterFog.get();
    }

    /**
     * How far off the creature is drawn: as far as one sees, twice that in a pack's own fog (it fades in out of it there,
     * {@link tremor.client.render.DepthRenderer}), or as far as the client's one setting for it says, nearer or farther
     * (render.depthCreatureDistance; the owner, 2026-11-26: one setting for the creature, any value one likes). The
     * quality draws less of it where the fog all but hides it (the owner, 2026-12-04: «можешь ли ты везде где тяжело
     * слабым пк сделать более простые или примитивные или меньшие визуалы»): in a pack's fog, of the way past the sight
     * LOW a quarter and MEDIUM half (the far body there, seen through most of the pack's fog, was most of what it
     * cost); in our own fog LOW to 85 % of the sight and MEDIUM to 92.5 %, its far cells going into the fog inside
     * that as they do inside any nearer reach.
     */
    public static double creatureReach() {
        int set = tremor.config.TremorConfig.CLIENT.depthCreatureDistance.get();
        return set > 0 ? set : packFog() ? tremor.config.TremorConfig.CLIENT.packFar(fog(), 2 * fog())
                : fog() * tremor.config.TremorConfig.CLIENT.creatureFog();
    }

    /** How far off the route's rope and its lanterns are drawn: a little past sight, or farther for a film. */
    public static double ropeReach() {
        return Math.max(fog() + 4, tremor.config.TremorConfig.CLIENT.filmRopeDistance.get());
    }

    /** The water's fog: clear close by, nothing at all past the visibility, the same every way (a sphere). */
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (!underWater(event.getCamera())) {
            return;
        }
        float far = (float) fog();
        event.setNearPlaneDistance(far * 0.05f);
        event.setFarPlaneDistance(far);
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }

    /** Lighter and bluer looking up, to black looking down: light above, an abyss below. */
    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (!underWater(event.getCamera())) {
            lookAt = -1;
            return;
        }
        double target = Math.max(-1, Math.min(1, -event.getCamera().getXRot() / 75.0));
        long now = System.nanoTime();
        if (lookAt < 0) {
            look = target;
        } else {
            double dt = Math.min(0.5, (now - lookAt) / 1e9);
            look += (target - look) * (1 - Math.exp(-dt / COLOUR_EASE));
        }
        lookAt = now;
        float[] to = look >= 0 ? UP : DOWN;
        double s = Math.abs(look);
        s = s * s * (3 - 2 * s);
        // Nearer the surface the whole water grows paler, up to its daylight just under it.
        double shallow = Math.max(0, Math.min(1, (event.getCamera().getPosition().y - (Depth.SURFACE_Y - 40)) / 40));
        shallow *= shallow;
        for (int c = 0; c < 3; c++) {
            double deep = LEVEL[c] + (to[c] - LEVEL[c]) * s;
            float v = (float) (deep + (SHALLOW[c] - deep) * shallow);
            if (c == 0) event.setRed(v);
            else if (c == 1) event.setGreen(v);
            else event.setBlue(v);
        }
    }

    /** A few new specks of marine snow every tick round the camera. */
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) {
            return;
        }
        DepthFilmCamera.tick(mc); // a film's camera, anywhere: the wasteland's runner is filmed from the side too
        if (!here()) {
            return;
        }
        double scene = time(0);
        if (state.play() && scene < tremor.core.depth.DepthMotion.END) {
            // In play the first frame goes with the player, wherever they swim meanwhile (as Depth has it): the
            // player, not the camera (in a replay the one recorded, Subject).
            var who = tremor.client.Subject.of(mc);
            Vec3 at = who.position().add(0, who.getBbHeight() / 2, 0);
            anchor.step(at.x, at.y, at.z, hunt.wx(), hunt.wz(), scene >= tremor.core.depth.DepthMotion.WAY_AT);
        }
        Vec3 c = mc.gameRenderer.getMainCamera().getPosition();
        RandomSource random = mc.level.random;
        // Fewer new specks as the first meeting slows time, none once it stands (DepthStop).
        double pace = DepthStop.pace();
        int snow = !tremor.core.depth.DepthFilm.snow ? 0
                : pace >= 1 ? SNOW_PER_TICK : (int) Math.floor(SNOW_PER_TICK * pace + random.nextDouble());
        for (int n = 0; n < snow; n++) {
            double x, y, z;
            do {
                x = random.nextDouble() * 2 - 1;
                y = random.nextDouble() * 2 - 1;
                z = random.nextDouble() * 2 - 1;
            } while (x * x + y * y + z * z > 1 || x * x + y * y + z * z < SNOW_NEAR * SNOW_NEAR / (SNOW_RADIUS * SNOW_RADIUS));
            double px = c.x + x * SNOW_RADIUS, py = c.y + y * SNOW_RADIUS, pz = c.z + z * SNOW_RADIUS;
            if (mc.level.getFluidState(net.minecraft.core.BlockPos.containing(px, py, pz)).isEmpty()) {
                continue;
            }
            mc.particleEngine.add(new Snow(mc.level, px, py, pz, random, false, false));
        }
        // A current brings snow of its own, and it is seen where the swimmer's light is (the snow is all but unseen
        // out of it): more specks let in where they will cross that light, each a way up the current from there and
        // coming out of nothing as it goes, so the stream thickens in the light as it gathers speed. They follow the
        // look: turn the lamp, and the stream is thick there within a second or two.
        if (streaming(mc.level) && tremor.core.depth.DepthFilm.snow) {
            var who = tremor.client.Subject.of(mc);
            Vec3 eye = who != null ? who.getEyePosition() : c;
            Vec3 look = who != null ? who.getViewVector(1) : new Vec3(mc.gameRenderer.getMainCamera().getLookVector());
            for (int n = (int) (streamThick * STREAM_SNOW * pace + random.nextDouble()); n > 0; n--) {
                double reach = STREAM_NEAR + (STREAM_REACH - STREAM_NEAR) * random.nextDouble();
                double up = STREAM_UP * random.nextDouble() / streamSpeed;
                double px = eye.x + look.x * reach + (random.nextDouble() * 2 - 1) * STREAM_WIDE - streamX * up,
                        py = eye.y + look.y * reach + (random.nextDouble() * 2 - 1) * STREAM_WIDE - streamY * up,
                        pz = eye.z + look.z * reach + (random.nextDouble() * 2 - 1) * STREAM_WIDE - streamZ * up;
                if (!mc.level.getFluidState(net.minecraft.core.BlockPos.containing(px, py, pz)).isEmpty()) {
                    mc.particleEngine.add(new Snow(mc.level, px, py, pz, random, false, true));
                }
            }
        }
        // Thicker round a plain lamp floating lit (as specks gather to a light), so its light stands as a halo of lit
        // specks in the dark and the lamp is found by sight: one every few ticks within a couple of blocks of it.
        if (mc.player.tickCount % 3 == 0 && tremor.core.depth.DepthFilm.snow
                && (pace >= 1 || random.nextDouble() < pace)) {
            for (var item : mc.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(c, c).inflate(SNOW_RADIUS * 2),
                    i -> i.getItem().is(tremor.item.TremorItems.LAMP.get()))) {
                double x, y, z;
                do {
                    x = random.nextDouble() * 2 - 1;
                    y = random.nextDouble() * 2 - 1;
                    z = random.nextDouble() * 2 - 1;
                } while (x * x + y * y + z * z > 1);
                Vec3 p = item.position().add(x * HALO, 0.25 + y * HALO, z * HALO);
                if (!mc.level.getFluidState(net.minecraft.core.BlockPos.containing(p)).isEmpty()) {
                    mc.particleEngine.add(new Snow(mc.level, p.x, p.y, p.z, random, true, false));
                }
            }
        }
        pocketBubbles(mc, c);
        meetBubbles(mc, c);
        holeSnow(mc, c);
        double lunge = lungeTime(0);
        pull = lunge >= 0 ? DepthLunge.dread(lunge) : 0;
        uvMotes(mc);
        // The light map is worked out anew every tick, so easing this per tick turns the light violet over a few.
        uvTint += ((oil.uv() ? 1 : 0) - uvTint) * 0.45;
        if (tremor.client.Subject.replayCamera(mc.player)) {
            return; // a replay's camera is nobody's swimmer: no pilot, no lamp key
        }
        DepthPilot.tick(mc);
        DepthRoutePilot.tick(mc);
        boolean held = mc.screen == null && Depth.lampInHand(mc.player) && mc.options.keyAttack.isDown();
        if (held != uvHeld) {
            uvHeld = held;
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(new tremor.network.TremorUvPayload(held));
        }
    }

    /** How near a pocket's springs must be for its bubbles to rise (blocks), and each spring's chance of one a tick. */
    private static final double BUBBLES_NEAR = 24, BUBBLE_CHANCE = 0.06;

    /**
     * The tunnels' air pockets found by sight: the owner could not tell them in play, and their light did not help (his
     * own lamp is as bright), so thin streams of bubbles rise from the springs on the floor and the walls under each
     * pocket's neck ({@link tremor.core.depth.DepthTunnels#springs}) within {@value #BUBBLES_NEAR} blocks of the camera,
     * up through it into the air: a pocket's place is seen in the beam from afar, and a line of bubbles leads to the air.
     * One now and then, never a bunch (the owner, 2026-11-21: they came in sudden big bunches), each swelling out of the
     * rock ({@link Bubble}); the second act only.
     */
    private static void pocketBubbles(Minecraft mc, Vec3 camera) {
        tremor.core.depth.DepthTunnels t = state.tunnels() >= 0 ? tunnels() : null;
        if (t == null) {
            return;
        }
        for (int i = 0; i < t.pockets().length; i++) {
            for (double[] cell : t.springs(i, state.seed())) {
                double[] w = tunnelPoint(cell[0], cell[1], cell[2]);
                if (camera.distanceToSqr(w[0], w[1], w[2]) > BUBBLES_NEAR * BUBBLES_NEAR) {
                    continue;
                }
                if (mc.level.random.nextDouble() < BUBBLE_CHANCE * DepthStop.pace()) {
                    mc.particleEngine.add(new Bubble(mc.level, w[0], w[1], w[2], mc.level.random, 200));
                }
            }
        }
    }

    /** The tunnels the first meeting's oil's face was found in, and that face (its plug's cell nearest the player). */
    private static tremor.core.depth.DepthTunnels meetOf;
    private static long meetFace;

    /**
     * The first meeting's oil lets out a bubble now and then off its face, in the lamp's light, so that its stop is seen
     * (nothing else that moves is in sight there: the specks fade out within five blocks, the plug is black and still):
     * they hang still with time and rise on as it comes back. Each swells out of the oil and shrinks away under the roof;
     * fewer as time slows, none once it stands; none once the oil has drawn back from its face.
     */
    private static void meetBubbles(Minecraft mc, Vec3 camera) {
        tremor.core.depth.DepthTunnels t = state.tunnels() >= 0 ? tunnels() : null;
        RandomSource r = mc.level.random;
        if (t == null || t.meeting() == null || !(r.nextDouble() < 0.25 * DepthStop.pace())) {
            return;
        }
        if (meetOf != t) {
            meetOf = t;
            meetFace = new tremor.core.depth.DepthBar(t, t.meeting()).faceCell();
        }
        int a = tremor.core.depth.DepthTunnels.a(meetFace), b = tremor.core.depth.DepthTunnels.b(meetFace),
                k = tremor.core.depth.DepthTunnels.k(meetFace);
        double[] mid = tunnelPoint(a + 0.5, b + 0.5, k + 0.5);
        long cell = net.minecraft.core.BlockPos.containing(mid[0], mid[1], mid[2]).asLong();
        if (camera.distanceToSqr(mid[0], mid[1], mid[2]) > 16 * 16 || java.util.Arrays.stream(oil.body()).noneMatch(c -> c == cell)) {
            return;
        }
        // On its face toward the player (the meeting's stretch runs on along k), low on it, just out of the oil.
        double[] p = tunnelPoint(a + 0.15 + 0.7 * r.nextDouble(), b + 0.05 + 0.5 * r.nextDouble(), k - 0.06);
        mc.particleEngine.add(new Bubble(mc.level, p[0], p[1], p[2], r, 16 + r.nextInt(12)));
    }

    /** How near the camera the wall's hole must be for its specks (blocks), and how far out before it they start. */
    private static final double HOLE_NEAR = 20, HOLE_OUT = 3;

    /**
     * The wall's hole at the open water's end read as the way on, by anyone there before going in (the owner,
     * 2026-12-06: «может сделать снег водный чтоб из дыры или в дыру лез»): the water's own specks drawn into its mouth
     * from the water before the wall, now and then one or two, from anywhere out to {@value #HOLE_OUT} blocks, each on
     * its own line at its own pace, through the rock round the mouth as through water (none sticks), on into the hole.
     */
    private static void holeSnow(Minecraft mc, Vec3 camera) {
        DepthRoute route = route();
        RandomSource r = mc.level.random;
        if (route == null || state.tunnels() >= 0 || route.count() < 2) {
            return;
        }
        int h = route.hole();
        int[] n = tremor.core.depth.DepthWall.facing(route);
        Vec3 mouth = Vec3.atCenterOf(net.minecraft.core.BlockPos.containing(route.x(h), route.y(h), route.z(h)));
        if (camera.distanceToSqr(mouth) > HOLE_NEAR * HOLE_NEAR) {
            return;
        }
        for (int i = r.nextDouble() < 0.7 ? r.nextDouble() < 0.35 ? 2 : 1 : 0; i > 0; i--) {
            double d = 0.8 + HOLE_OUT * r.nextDouble(), spread = 0.2 + 0.4 * d;
            double across = (r.nextDouble() * 2 - 1) * spread, up = (r.nextDouble() * 2 - 1) * spread;
            Vec3 p = mouth.add(-n[0] * d - n[1] * across, up, -n[1] * d + n[0] * across);
            if (mc.level.getFluidState(net.minecraft.core.BlockPos.containing(p)).is(net.minecraft.tags.FluidTags.WATER)) {
                Vec3 to = mouth.add(n[0] * 1.5, (r.nextDouble() - 0.5) * 0.4, n[1] * 1.5);
                mc.particleEngine.add(new Snow(mc.level, p.x, p.y, p.z, r, true, true)
                        .drift(to.subtract(p).normalize().scale(0.03 + 0.03 * r.nextDouble())));
            }
        }
    }

    /** What the server was last told of the attack key held with the lamp. */
    private static boolean uvHeld;

    /**
     * The attack key with the lamp in hand shines the ultraviolet (told to the server each tick it changes), so it
     * neither strikes nor mines, and the arm does not swing: the lamp is held out.
     */
    public static void onInteraction(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.isAttack() && mc.player != null && here() && Depth.lampInHand(mc.player)) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /**
     * The ultraviolet's faint violet shimmer: a few motes along the beam, out to its reach, each glowing a moment and
     * fading.
     */
    private static void uvMotes(Minecraft mc) {
        if (!oil.uv()) {
            return;
        }
        var who = tremor.client.Subject.of(mc);
        Vec3 eye = who.getEyePosition(), look = who.getLookAngle();
        RandomSource random = mc.level.random;
        for (int n = 0; n < 4; n++) {
            double along = 1.2 + random.nextDouble() * 9;
            double spread = 0.08 * along;
            double x = eye.x + look.x * along + (random.nextDouble() - 0.5) * spread;
            double y = eye.y + look.y * along + (random.nextDouble() - 0.5) * spread;
            double z = eye.z + look.z * along + (random.nextDouble() - 0.5) * spread;
            if (!mc.level.getBlockState(net.minecraft.core.BlockPos.containing(x, y, z)).isSolid()) {
                mc.particleEngine.add(new Mote(mc.level, x, y, z, random));
            }
        }
    }

    /**
     * A particle of the Depth that slows with its run's time ({@link DepthStop}, the first meeting): it moves by the
     * pace's share of its speed each tick and ages by as much, so it slows to a stop and goes on from there; at the full
     * pace its tick is the game's own.
     */
    private abstract static class Slowed extends TextureSheetParticle {
        private double aged;

        Slowed(ClientLevel level, double x, double y, double z) {
            super(level, x, y, z);
        }

        /** The game's own tick of a particle, at the pace of time now. */
        void slowTick() {
            double pace = DepthStop.pace();
            if (pace >= 1) {
                super.tick();
                return;
            }
            xo = x;
            yo = y;
            zo = z;
            aged += pace;
            if (aged >= 1) {
                aged -= 1;
                if (age++ >= lifetime) {
                    remove();
                    return;
                }
            }
            yd -= 0.04 * gravity * pace;
            move(xd * pace, yd * pace, zd * pace);
            double f = Math.pow(friction, pace);
            xd *= f;
            yd *= f;
            zd *= f;
        }
    }

    /**
     * A pocket's bubble: the game's own bubble, rising as a bubble column's does, but swelling from nothing over its
     * first ticks as it leaves the rock, so none pops up in the water; it ends in the air as the game's own does, or,
     * kept under rock, shrinks away over its last ticks of {@code life}.
     */
    private static final class Bubble extends Slowed {
        private final float full;

        Bubble(ClientLevel level, double x, double y, double z, RandomSource random, int life) {
            super(level, x, y, z);
            setSprite(((TextureAtlas) Minecraft.getInstance().getTextureManager()
                    .getTexture(TextureAtlas.LOCATION_PARTICLES))
                    .getSprite(ResourceLocation.withDefaultNamespace("bubble")));
            setSize(0.02f, 0.02f);
            full = quadSize * (0.2f + random.nextFloat() * 0.6f);
            gravity = -0.125f;
            friction = 0.85f;
            xd = (random.nextDouble() * 2 - 1) * 0.02;
            yd = (random.nextDouble() * 2 - 1) * 0.02;
            zd = (random.nextDouble() * 2 - 1) * 0.02;
            lifetime = life; // a pocket's: long enough to reach the air
        }

        @Override
        public void tick() {
            slowTick();
            if (!removed && !level.getFluidState(net.minecraft.core.BlockPos.containing(x, y, z))
                    .is(net.minecraft.tags.FluidTags.WATER)) {
                remove();
            }
        }

        @Override
        public float getQuadSize(float partialTick) {
            float t = age + partialTick * (float) DepthStop.pace();
            return full * Math.min(1, t / 10f) * Math.max(0, Math.min(1, (lifetime - t) / 6f));
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
        }
    }

    /** A mote of the ultraviolet: a tiny violet glint, at full brightness, there and gone within a second. */
    private static final class Mote extends Slowed {
        private final float peak;

        Mote(ClientLevel level, double x, double y, double z, RandomSource random) {
            super(level, x, y, z);
            setSprite(((TextureAtlas) Minecraft.getInstance().getTextureManager()
                    .getTexture(TextureAtlas.LOCATION_PARTICLES))
                    .getSprite(ResourceLocation.withDefaultNamespace("generic_0")));
            lifetime = 10 + random.nextInt(14);
            quadSize = 0.02f + random.nextFloat() * 0.03f;
            setColor(0.62f + random.nextFloat() * 0.1f, 0.3f + random.nextFloat() * 0.1f, 1.0f);
            peak = 0.35f + random.nextFloat() * 0.35f;
            alpha = 0;
            xd = (random.nextDouble() - 0.5) * 0.01;
            yd = (random.nextDouble() - 0.5) * 0.01;
            zd = (random.nextDouble() - 0.5) * 0.01;
            friction = 1;
            gravity = 0;
            hasPhysics = false;
        }

        @Override
        public void tick() {
            slowTick();
            alpha = peak * Math.min(1, Math.min(age / 4f, (lifetime - age) / 6f));
        }

        @Override
        protected int getLightColor(float partialTick) {
            return 0xF000F0;
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /**
     * The lamp shows its own charge and its cranking as the game shows an item's state (the strip over the hearts
     * there was read as a cheap add-on): {@code tremor:charge} picks its lens, bright to spent, and {@code tremor:crank}
     * turns its crank a quarter every two ticks while the use key winds it (as a bow is seen drawn).
     */
    public static void onClientSetup(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            net.minecraft.client.renderer.item.ItemProperties.register(tremor.item.TremorItems.UV_LAMP.get(),
                    ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "charge"),
                    (stack, level, entity, seed) -> tremor.item.UvLampItem.charge(stack));
            net.minecraft.client.renderer.item.ItemProperties.register(tremor.item.TremorItems.UV_LAMP.get(),
                    ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "crank"),
                    (stack, level, entity, seed) -> entity != null && entity.isUsingItem() && entity.getUseItem() == stack
                            ? (entity.getTicksUsingItem() / 2 % 4) / 4f : 0f);
            // The plain lamp's lens flickers with its beam as the oil closes in (DepthLampFalter, sent with the oil).
            net.minecraft.client.renderer.item.ItemProperties.register(tremor.item.TremorItems.LAMP.get(),
                    ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "falter"),
                    (stack, level, entity, seed) -> here() ? oil.falter() : 0f);
        });
    }

    /** How fast the player swims while cranking, as a share of their pace. */
    private static final float CRANK_PACE = 0.6f;

    /**
     * While cranking the lamp the player swims slower: the movement input as the player gives it, scaled to
     * {@value #CRANK_PACE} of itself (the game scales an item in use to 0.2 after this, so it is set to three times
     * that here). On the client, as input: the server never pushes the player. The generator's whir is
     * {@code tremor.client.sound.TrialSoundscape}'s. The swim key still swims meanwhile ({@link #onPlayerTickPre}).
     */
    public static void onMovementInput(net.neoforged.neoforge.client.event.MovementInputUpdateEvent event) {
        if (tremor.client.Subject.replayCamera(event.getEntity())) {
            return;
        }
        if (event.getEntity() instanceof LocalPlayer player && here() && Depth.cranking(player)) {
            event.getInput().forwardImpulse *= CRANK_PACE / 0.2f;
            event.getInput().leftImpulse *= CRANK_PACE / 0.2f;
        }
        if (event.getEntity() instanceof LocalPlayer && here() && oil.pilot() && oil.slow()) {
            // The pilot playing a slow player (a proof's tool): 60% of the swim.
            event.getInput().forwardImpulse *= 0.6f;
            event.getInput().leftImpulse *= 0.6f;
        }
    }

    /**
     * The view shakes a little, fading out (cosmetic, on the client only, added to wherever the player looks): hard
     * at the wall's blow as the player goes into the hole, dying away over {@value #BLOW_SHAKE} seconds, and as the
     * cave begins to close.
     */
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (tremor.client.Subject.replayCamera(Minecraft.getInstance().player)) {
            return; // a replay's own camera: neither the film's camera nor the swimmer's shake
        }
        DepthFilmCamera.onCameraAngles(event);
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !here()) {
            return;
        }
        double now = level.getGameTime() + event.getPartialTick(), amp = 0, since = 0;
        if (state().tunnels() >= 0) {
            since = (now - state().tunnels()) / 20.0;
            double left = 1 - since / BLOW_SHAKE;
            amp = since >= 0 && left > 0 ? 2.2 * left * left : 0;
        }
        if (oil.collapse() >= 0) {
            double fall = (now - oil.collapse()) / 20.0;
            double a = 0.7 * Math.max(0, 1 - fall / 3.4) * Math.min(1, fall / 0.2);
            if (a > amp) {
                amp = a;
                since = fall;
            }
        }
        if (amp <= 0) {
            return;
        }
        event.setYaw(event.getYaw() + (float) (amp * Math.sin(since * 37)));
        event.setPitch(event.getPitch() + (float) (amp * Math.sin(since * 29 + 1)));
        event.setRoll(event.getRoll() + (float) (0.5 * amp * Math.sin(since * 43 + 2)));
    }

    /** Seconds the wall's blow shakes the view. */
    static final double BLOW_SHAKE = 1.8;

    /** The film's camera backs the detached view off to where it hangs ({@link DepthFilmCamera}); never a replay's. */
    public static void onCameraDistance(net.neoforged.neoforge.client.event.CalculateDetachedCameraDistanceEvent event) {
        if (!tremor.client.Subject.replayCamera(Minecraft.getInstance().player)) {
            DepthFilmCamera.onCameraDistance(event);
        }
    }

    /** The player is never let into the creature: near its side they are pushed gently out across it. */
    public static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof LocalPlayer player) || player.isSpectator()
                || tremor.client.Subject.replayCamera(player)) {
            return;
        }
        if (!here()) {
            return;
        }
        DepthRoute way = route();
        if (way != null && state.tunnels() < 0 && !player.isCreative()) {
            double mid = player.getY() + player.getBbHeight() / 2;
            BENDS.step(mid, tremor.core.depth.DepthBends.top(way),
                    tremor.core.depth.DepthBends.sheltered(way, player.getX(), mid, player.getZ()));
        } else {
            BENDS.reset();
        }
        if (player.isInWater() && !player.isSprinting() && Minecraft.getInstance().options.keySprint.isDown()
                && player.input.hasForwardImpulse()) {
            // In the Depth's water the sprint key held with forward always swims (the owner could not get going, at
            // the start and on the way): the game starts a swim only with no item in use (the crank) and drops one it
            // began against a wall before the swim starts (the pockets, the tunnels). Set before the tick, so the
            // game's own swimming rule sees it this tick; the game still decides the pose (eyes under water).
            player.setSprinting(true);
        }
        if (player.isInWater() && !player.getAbilities().flying && !player.input.jumping && !player.input.shiftKeyDown
                && !player.isSwimming()) {
            // The player floats where they are, neither sinking nor rising (the water's own pull is 0.005 a tick):
            // the scene is played round the depth they arrived at. Not while sprint-swimming, which goes up and down
            // the way the player looks, along the route.
            Vec3 m = player.getDeltaMovement();
            player.setDeltaMovement(m.x, m.y * 0.5 + 0.005, m.z);
        }
        double top = Depth.SURFACE_Y - RISE_SLOWS;
        if (player.isInWater() && player.getY() > top) {
            // Drag on the player's own rising (on their client, eased: never the server moving them): the higher, the
            // slower, to nothing short of the last blocks.
            double k = Math.max(0, 1 - (player.getY() - top) / (RISE_SLOWS - RISE_NEVER));
            // At the top the cap is below nothing by more than a sprint-swim's push, so they hang there.
            double most = 0.2 * k * k - 0.1 * (1 - k);
            Vec3 m = player.getDeltaMovement();
            if (m.y > most) {
                player.setDeltaMovement(m.x, most, m.z);
            }
        }
        if (player.isInWater() && state().tunnels() < 0 && player.getY() < SINK_SLOWS) {
            // The same drag on the player's own sinking, mirrored, in the open water only (the tunnels' way goes where
            // it goes): at the bottom the cap is above nothing by more than a sprint-swim's push, so they hang there.
            double k = Math.max(0, 1 - (SINK_SLOWS - player.getY()) / (SINK_SLOWS - SINK_NEVER));
            double least = -0.2 * k * k + 0.1 * (1 - k);
            Vec3 m = player.getDeltaMovement();
            if (m.y < least) {
                player.setDeltaMovement(m.x, least, m.z);
            }
        }
        double t = time(0);
        if (!(t >= 0)) {
            return;
        }
        DepthChase.Pose pose = pose(t, 0);
        Vec3 p = player.position().add(0, player.getBbHeight() / 2, 0);
        double[] b = pose.body(p.x, p.y, p.z);
        double u = b[0], v = b[1], w = b[2];
        if (u >= 0 && u < DepthBody.LENGTH) {
            // Against the body as it is bent this frame.
            v -= BEND_V[(int) u];
            w -= BEND_W[(int) u];
        }
        // Not off its head's front while it comes: what that reaches is caught (on the server), not pushed aside.
        double from = chaseTime(0) >= 0 ? DepthBody.HEAD : 0;
        if (u < from || u > DepthBody.LENGTH) {
            return;
        }
        double out = DepthBody.outside(u, v, w);
        if (out >= PUSH_FROM) {
            return;
        }
        // Across the body, out from its line (curved toward the eye's side behind the head), in the world.
        double dw = w - DepthBody.centerW(u), r = Math.max(1e-6, Math.hypot(v, dw));
        double push = 0.04 * Math.min(3, (PUSH_FROM - out) / PUSH_FROM);
        double[] up = pose.up(), side = pose.side();
        double py = v / r * push, pz = dw / r * push;
        player.setDeltaMovement(player.getDeltaMovement().add(up[0] * py + side[0] * pz, up[1] * py + side[1] * pz,
                up[2] * py + side[2] * pz));
    }

    /**
     * How many times the game's models have been baked anew since it started (a change of resource packs or of mipmap
     * levels moves the textures round the block atlas): the Depth's renderers bake their own meshes again whenever it
     * moves on, as {@code DeformationRenderer} drops its own; else the creature, its tail and the oil kept the old
     * textures until the player next came into the Depth.
     */
    private static volatile int bakes;

    public static int bakes() {
        return bakes;
    }

    public static void onModelBakingCompleted(net.neoforged.neoforge.client.event.ModelEvent.BakingCompleted event) {
        bakes++;
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        state = TremorDepthPayload.INACTIVE;
        hunt = huntBefore = TremorHuntPayload.NONE;
        pull = 0;
        oil = oilBefore = tremor.network.TremorOilPayload.NONE;
        // As a run's end resets them (no word of the end comes once the connection is gone): else the next run began
        // with the last one's sickness at the screen's edges, and the server was told of a key still held.
        BENDS.reset();
        uvHeld = false;
        uvTint = 0;
    }

    /**
     * A speck of marine snow: a pale dot drifting slowly, sinking a little, coming and going softly, lit by the light
     * where it is (the lantern finds it) and never quite black.
     */
    private static final class Snow extends Slowed {
        private final float peak, size;
        /** One of a floating lamp's halo: lit up close, so it may come nearer the camera before it fades. */
        private final boolean halo;
        /** How many ticks it takes to come out of nothing: one a current brings is there sooner, it is on its way. */
        private final float comes;
        /** Its own slow drift (blocks a tick), and how lightly a current carries it: no two quite alike. */
        private double driftX, driftY, driftZ;
        private final double light;

        Snow(ClientLevel level, double x, double y, double z, RandomSource random, boolean halo, boolean brought) {
            super(level, x, y, z);
            this.halo = halo;
            comes = brought ? 8 : 40;
            light = 0.72 + 0.56 * random.nextDouble();
            setSprite(((TextureAtlas) Minecraft.getInstance().getTextureManager()
                    .getTexture(TextureAtlas.LOCATION_PARTICLES))
                    .getSprite(ResourceLocation.withDefaultNamespace("generic_0")));
            lifetime = brought ? 40 + random.nextInt(30) : 160 + random.nextInt(200);
            // What a current brings is larger and plainer to see (a speck is one pixel of its sprite's eight: the
            // drifting ones are a pixel on the screen or less, and gone by this fast such are not seen at all).
            size = quadSize = (brought ? 3.2f : 1) * (0.025f + random.nextFloat() * 0.04f);
            float g = 0.8f + random.nextFloat() * 0.15f;
            setColor(g, g + 0.03f, g + 0.06f);
            // Never opaque: a third of what it was.
            peak = (halo || brought ? 2.2f : 1) * (0.18f + random.nextFloat() * 0.13f);
            alpha = 0;
            // All one way, as one slow current, each a little off it.
            xd = driftX = CURRENT[0] + (random.nextDouble() - 0.5) * 0.0015;
            yd = driftY = CURRENT[1] + (random.nextDouble() - 0.5) * 0.0015;
            zd = driftZ = CURRENT[2] + (random.nextDouble() - 0.5) * 0.0015;
            friction = 1;
            gravity = 0;
            hasPhysics = false;
        }

        /** Drifting its own way at its own pace (blocks a tick): drawn into the wall's hole ({@link #holeSnow}). */
        Snow drift(Vec3 v) {
            xd = driftX = v.x;
            yd = driftY = v.y;
            zd = driftZ = v.z;
            return this;
        }

        @Override
        public void tick() {
            // Drawn down toward what comes up from below.
            driftY -= 0.006 * pull * DepthStop.pace();
            xd = driftX;
            yd = driftY;
            zd = driftZ;
            if (streaming(level)) {
                // Carried by a current, each as lightly as it is, on a meander that neighbours share (it is a wave
                // of the place, not of the speck): water moving, not specks sliding in step.
                double time = level.getGameTime();
                double a = Math.sin(0.45 * (x * streamB[0] + y * streamB[1] + z * streamB[2]) + 0.07 * time),
                        b = Math.sin(0.33 * (x * streamA[0] + y * streamA[1] + z * streamA[2]) + 0.11 * time + 1.7);
                double bend = 0.24 * streamSpeed;
                xd += streamX * light + bend * (streamA[0] * a + streamB[0] * b);
                yd += streamY * light + bend * (streamA[1] * a + streamB[1] * b);
                zd += streamZ * light + bend * (streamA[2] * a + streamB[2] * b);
            }
            slowTick();
            // Faded by its distance from the camera too, which moves: nothing drifts up close.
            Vec3 c = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double d = Math.sqrt(c.distanceToSqr(x, y, z));
            double from = halo ? 1.5 : SNOW_NEAR, full = halo ? 3 : SNOW_FULL;
            double near = Math.max(0, Math.min(1, (d - from) / (full - from)));
            alpha = (float) (peak * Math.min(1, Math.min(age / comes, (lifetime - age) / (comes + 10))) * near * near * (3 - 2 * near));
            // And no large ones near the camera: the nearer, the smaller.
            quadSize = (float) (size * Math.min(1, d / (halo ? 4 : 12)));
        }

        @Override
        protected int getLightColor(float partialTick) {
            int light = super.getLightColor(partialTick);
            return LightTexture.pack(Math.max(2, LightTexture.block(light)), LightTexture.sky(light));
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }

    /**
     * Nothing of vanilla's sky (no sun, moon, stars, clouds, glow of dawn, rain): above the water one even pale tone,
     * the biome's fog colour, and from below a soft brighter area as the fog's colour lightens looking up. The fixed
     * time of day stays in the dimension type, for shader packs to take the light's direction from.
     */
    private static final class Sky extends DimensionSpecialEffects {
        Sky() {
            super(Float.NaN, false, SkyType.NONE, false, false);
        }

        @Override
        public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelViewMatrix,
                                 Camera camera, Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog) {
            return true;
        }

        @Override
        public float[] getSunriseColor(float timeOfDay, float partialTicks) {
            return null;
        }

        /**
         * No clouds here; but a shader pack lays its own at the height Iris tells it, and for none it takes 192
         * (Complementary), inside the Depth's water under its surface at 200. So while a pack draws, they are told as
         * high over the surface as the overworld's stand over its sea, and float in the sky beyond the surface.
         */
        @Override
        public float getCloudHeight() {
            return tremor.client.render.ShaderPack.active() ? (float) (Depth.SURFACE_Y + 129) : Float.NaN;
        }

        @Override
        public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
            return fogColor.multiply(brightness * 0.94F + 0.06F, brightness * 0.94F + 0.06F, brightness * 0.91F + 0.09F);
        }

        /**
         * Under the ultraviolet the lamp's own light is violet: every block light level but the darkest and the
         * brightest (full-bright eyes and sparks stay white) keeps its strength and takes the violet's hue. The
         * light map is the only thing changed, so the rock, the ink and the oil are lit as always, only violet.
         */
        @Override
        public void adjustLightmapColors(ClientLevel level, float partialTicks, float skyDarken, float blockLightRedFlicker,
                                         float skyLight, int pixelX, int pixelY, org.joml.Vector3f colors) {
            if (uvTint < 0.01 || pixelX == 0 || pixelX == 15) {
                return;
            }
            float lum = Math.max(colors.x, Math.max(colors.y, colors.z));
            float t = (float) uvTint;
            colors.lerp(new org.joml.Vector3f(lum * 0.72f, lum * 0.46f, Math.min(1, lum * 1.08f)), t);
        }

        @Override
        public boolean isFoggyAt(int x, int y) {
            return false;
        }

        @Override
        public boolean renderClouds(ClientLevel level, int ticks, float partialTick, PoseStack poseStack, double camX,
                                    double camY, double camZ, Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
            return true;
        }

        @Override
        public boolean renderSnowAndRain(ClientLevel level, int ticks, float partialTick, LightTexture lightTexture,
                                         double camX, double camY, double camZ) {
            return true;
        }

        @Override
        public boolean tickRain(ClientLevel level, int ticks, Camera camera) {
            return true;
        }
    }
}
