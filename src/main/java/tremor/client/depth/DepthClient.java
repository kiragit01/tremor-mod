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
import tremor.core.depth.DepthMotion;
import tremor.depth.Depth;
import tremor.network.TremorDepthPayload;

/**
 * The Depth as its player's client sees it ({@link Depth}): the scene's state from the server, the water's fog (as far
 * as the visibility in use, its colour lighter and bluer looking up and black looking down, eased), the marine snow
 * drifting round the player, and the gentle push away from the creature's side. The creature itself is drawn by
 * {@link tremor.client.render.DepthRenderer}.
 */
public final class DepthClient {
    public static final ResourceLocation EFFECTS = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "depth");
    /** The fog's colour looking straight down, level and straight up. */
    private static final float[] DOWN = {0.0f, 0.002f, 0.006f}, LEVEL = {0.010f, 0.030f, 0.055f},
            UP = {0.075f, 0.165f, 0.250f};
    /** How fast the fog's colour follows the view (time constant, seconds): a sense of light, not a switch. */
    private static final double COLOUR_EASE = 0.6;
    /** Marine snow: how far round the camera it drifts (blocks) and how much of it at a time. */
    private static final double SNOW_RADIUS = 16;
    private static final int SNOW_PER_TICK = 2;
    /** Closer than this to the creature's side (blocks) the player is pushed away from it, harder the closer. */
    private static final double PUSH_FROM = 3.5;

    private static TremorDepthPayload state = TremorDepthPayload.INACTIVE;
    private static double look = 0;
    private static long lookAt = -1;

    private DepthClient() {
    }

    public static void accept(TremorDepthPayload payload) {
        state = payload;
    }

    public static TremorDepthPayload state() {
        return state;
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

    private static boolean underWater(Camera camera) {
        return here() && camera.getFluidInCamera() == FogType.WATER;
    }

    /** The water's fog: clear close by, nothing at all past the visibility, the same every way (a sphere). */
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (!underWater(event.getCamera())) {
            return;
        }
        float far = state.visibility();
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
        event.setRed((float) (LEVEL[0] + (to[0] - LEVEL[0]) * s));
        event.setGreen((float) (LEVEL[1] + (to[1] - LEVEL[1]) * s));
        event.setBlue((float) (LEVEL[2] + (to[2] - LEVEL[2]) * s));
    }

    /** A few new specks of marine snow every tick round the camera. */
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused() || !here()) {
            return;
        }
        Vec3 c = mc.gameRenderer.getMainCamera().getPosition();
        RandomSource random = mc.level.random;
        for (int n = 0; n < SNOW_PER_TICK; n++) {
            double x, y, z;
            do {
                x = random.nextDouble() * 2 - 1;
                y = random.nextDouble() * 2 - 1;
                z = random.nextDouble() * 2 - 1;
            } while (x * x + y * y + z * z > 1);
            double px = c.x + x * SNOW_RADIUS, py = c.y + y * SNOW_RADIUS, pz = c.z + z * SNOW_RADIUS;
            if (mc.level.getFluidState(net.minecraft.core.BlockPos.containing(px, py, pz)).isEmpty()) {
                continue;
            }
            mc.particleEngine.add(new Snow(mc.level, px, py, pz, random));
        }
    }

    /** The player is never let into the creature: near its side they are pushed gently out across it. */
    public static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof LocalPlayer player) || player.isSpectator()) {
            return;
        }
        double t = time(0);
        if (!(t >= 0)) {
            return;
        }
        double vis = state.visibility();
        double hx = DepthMotion.headX(t, state.x()), ay = DepthMotion.axisY(t, state.y()),
                az = DepthMotion.axisZ(t, state.z(), vis);
        Vec3 p = player.position().add(0, player.getBbHeight() / 2, 0);
        double u = hx - p.x, v = p.y - ay, w = p.z - az;
        if (u < 0 || u > DepthBody.LENGTH) {
            return;
        }
        double out = DepthBody.outside(u, v, w);
        if (out >= PUSH_FROM) {
            return;
        }
        double r = Math.max(1e-6, Math.hypot(v, w));
        double push = 0.04 * Math.min(3, (PUSH_FROM - out) / PUSH_FROM);
        player.setDeltaMovement(player.getDeltaMovement().add(0, v / r * push, w / r * push));
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        state = TremorDepthPayload.INACTIVE;
    }

    /**
     * A speck of marine snow: a pale dot drifting slowly, sinking a little, coming and going softly, lit by the light
     * where it is (the lantern finds it) and never quite black.
     */
    private static final class Snow extends TextureSheetParticle {
        private final float peak;

        Snow(ClientLevel level, double x, double y, double z, RandomSource random) {
            super(level, x, y, z);
            setSprite(((TextureAtlas) Minecraft.getInstance().getTextureManager()
                    .getTexture(TextureAtlas.LOCATION_PARTICLES))
                    .getSprite(ResourceLocation.withDefaultNamespace("generic_0")));
            lifetime = 160 + random.nextInt(200);
            quadSize = 0.025f + random.nextFloat() * 0.04f;
            float g = 0.8f + random.nextFloat() * 0.15f;
            setColor(g, g + 0.03f, g + 0.06f);
            peak = 0.55f + random.nextFloat() * 0.4f;
            alpha = 0;
            xd = (random.nextDouble() - 0.5) * 0.008;
            yd = -0.002 - random.nextDouble() * 0.004;
            zd = (random.nextDouble() - 0.5) * 0.008;
            friction = 1;
            gravity = 0;
            hasPhysics = false;
        }

        @Override
        public void tick() {
            super.tick();
            alpha = peak * Math.min(1, Math.min(age / 40f, (lifetime - age) / 50f));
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

    /** No clouds (the surface is near), no rain, a plain sky above the water lit by a sun at mid-morning. */
    private static final class Sky extends DimensionSpecialEffects {
        Sky() {
            super(Float.NaN, true, SkyType.NORMAL, false, false);
        }

        @Override
        public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
            return fogColor.multiply(brightness * 0.94F + 0.06F, brightness * 0.94F + 0.06F, brightness * 0.91F + 0.09F);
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
