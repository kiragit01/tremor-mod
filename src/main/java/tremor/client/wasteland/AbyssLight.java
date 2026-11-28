package tremor.client.wasteland;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import com.mojang.blaze3d.vertex.PoseStack;
import tremor.client.render.ShaderPack;
import tremor.network.TremorWastelandPayload;
import tremor.wasteland.Wasteland;

/**
 * The light over the wasteland's abyss: a soft pillar hanging over it, nested translucent shells added onto what is
 * behind them, bright and about a block wide at the core, faint and about {@code 2 * HALF_WIDTH_MAX} wide outside, warm
 * white, breathing slowly, coming up from nothing as the shaft opens. It never touches the oil or the abyss: the black
 * oil swallows all light, so a column standing in it looks cut off. It begins {@value #FOOT} blocks over the pool,
 * fades in over {@value #FADE_IN} blocks, is brightest from about 13 to {@value #PEAK} blocks up and thins away to
 * nothing at {@value #TOP}, soft at both ends: a shaft down from the sky, which from where the player stands when it
 * comes up runs out of the top of their view. Each shell is a quad turned to face the camera about the vertical axis.
 * Very few motes rise from the pillar's foot. Drawn from the payload's hole and wave start. It is what the player runs
 * toward, so it is made to be seen from there and to stay seen as the wave's haze closes in ({@link #MIN_CORE_SHARE},
 * {@link #HAZE_INTO}).
 */
public final class AbyssLight {
    /** Heights over the pool: the pillar's foot, how far it fades in, where it starts fading out, its top. */
    private static final double FOOT = 5, FADE_IN = 8, PEAK = 40, TOP = 220;
    private static final int SHELLS = 7, SEGMENTS = 72;
    private static final double HALF_WIDTH_MIN = 0.5, HALF_WIDTH_MAX = 2.0;
    /** The core's opacity; the outer shells are fainter. */
    private static final double CORE_ALPHA = 0.32;
    private static final float RED = 1.0F, GREEN = 0.9F, BLUE = 0.72F;
    private static final double GROW_SECONDS = 2, BREATH_SECONDS = 4, BREATH = 0.1;
    /**
     * From far off the pillar would thin to a faint hair against the sky (six pixels of a window 900 high, which a
     * player took for nothing): its core is never narrower on screen than this share of the window's height (the
     * shells round it widened alike, to four times that), which first happens some 64 blocks away; from the 170
     * blocks at which it comes up it is as if 2.6 blocks wide at the core and 10 in all.
     */
    private static final double MIN_CORE_SHARE = 1 / 90.0;
    /**
     * Brighter the farther: as it was up to the first distance (blocks), and from the second on brighter by this share
     * of itself, so it is noticed against the pale sky. No more than this: an added light can only whiten that sky,
     * and at two and a half times the brightness the widened pillar was a hard white bar on it.
     */
    private static final double BRIGHT_NEAR = 60, BRIGHT_FAR = 170, FAR_BRIGHTNESS = 0.6;
    /**
     * The haze fades an added light out wholly, its opacity and its colour alike, so that from the start point the
     * pillar kept a twentieth of itself, and once the wave's thick haze closed in, nothing. It is the one thing to run
     * toward, so it is hazed as if it stood nearer: never more than {@code HAZE_INTO} of the way into the haze (it
     * keeps three quarters of itself however far it is and however thick the haze), by drawing it with the haze pushed
     * out, up to {@code HAZE_PUSH} times and no more, so that the dark closing over one who sinks still takes it.
     */
    private static final double HAZE_INTO = 0.25, HAZE_PUSH = 3;

    private AbyssLight() {
    }

    /** The way out as the wasteland's event gives it, or the belly's ending's ({@link BellyEndingClient}) if it has one. */
    private static TremorWastelandPayload state() {
        TremorWastelandPayload ending = BellyEndingClient.light();
        return ending != null ? ending : WastelandGround.state();
    }

    /** Seconds since the way out began to form, or NaN if there is none in this level. */
    private static double age(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        TremorWastelandPayload s = state();
        if (mc.level == null || mc.level.dimension() != Wasteland.KEY || !s.waving() || s.waveStart() < 0) {
            return Double.NaN;
        }
        return (mc.level.getGameTime() + partialTick - s.waveStart()) / 20.0;
    }

    /** Under a shader pack, the haze the terrain was drawn with this frame, for the light drawn after the pack's frame. */
    private static float hazeStart, hazeEnd;
    private static FogShape hazeShape = FogShape.SPHERE;
    /** The camera's turn this frame, as the weather was drawn with it (1.20.1 hands the last stage another matrix). */
    private static final org.joml.Matrix4f camera = new org.joml.Matrix4f();

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        // Under a shader pack the light went through the pack's lightning program and then its bloom and smoothing,
        // which blurred the shells' hard steps into a soft glow: it is drawn once the pack has finished the frame
        // instead (AFTER_LEVEL, the main target's depth still the scene's), with the game's own shader and the haze
        // kept from this frame's terrain.
        boolean pack = ShaderPack.active();
        if (pack && event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            hazeStart = RenderSystem.getShaderFogStart();
            hazeEnd = RenderSystem.getShaderFogEnd();
            hazeShape = RenderSystem.getShaderFogShape();
            camera.set(event.getPoseStack().last().pose());
            return;
        }
        if (event.getStage() != (pack ? RenderLevelStageEvent.Stage.AFTER_LEVEL : RenderLevelStageEvent.Stage.AFTER_WEATHER)) {
            return;
        }
        double age = age(event.getPartialTick());
        if (!(age > 0)) {
            return;
        }
        double g = Math.min(1, age / GROW_SECONDS);
        double grow = g * g * (3 - 2 * g);
        double breath = 1 + BREATH * Math.sin(2 * Math.PI * age / BREATH_SECONDS);
        TremorWastelandPayload s = state();
        Vec3 cam = event.getCamera().getPosition();
        double x = s.holeX() - cam.x, z = s.holeZ() - cam.z;
        double len = Math.hypot(x, z);
        // Sideways across the view, so every shell faces the camera.
        float rx = (float) (len < 1e-3 ? 1 : -z / len), rz = (float) (len < 1e-3 ? 0 : x / len);
        float bottom = (float) (s.holeY() + FOOT - cam.y);
        // The view's height at the pillar's distance, by the projection's vertical scale: the core's least share of it.
        double widen = Math.max(1, MIN_CORE_SHARE * 2 * len / event.getProjectionMatrix().m11() / (2 * HALF_WIDTH_MIN));
        double far = Math.max(0, Math.min(1, (len - BRIGHT_NEAR) / (BRIGHT_FAR - BRIGHT_NEAR)));
        far = far * far * (3 - 2 * far);
        double bright = 1 + FAR_BRIGHTNESS * far;
        float wasStart = RenderSystem.getShaderFogStart(), wasEnd = RenderSystem.getShaderFogEnd();
        FogShape wasShape = RenderSystem.getShaderFogShape();
        float fogStart = pack ? hazeStart : wasStart, fogEnd = pack ? hazeEnd : wasEnd;
        double into = fogStart + HAZE_INTO * (fogEnd - fogStart);
        double push = into > 0 ? Math.min(HAZE_PUSH, Math.max(1, len / into)) : 1;
        RenderSystem.setShaderFogStart((float) (fogStart * push));
        RenderSystem.setShaderFogEnd((float) (fogEnd * push));
        RenderSystem.setShaderFogShape(pack ? hazeShape : wasShape);
        if (pack) {
            Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
            RenderSystem.backupProjectionMatrix();
            RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
        }
        // Fixed in place and growing only in brightness, so the soft foot is never squeezed into an edge.
        float height = (float) (TOP - FOOT);
        // The camera's turn goes to the shader, the vertices stay in world axes about the camera: the haze measures
        // its cylinder from those, and with the turn baked into the vertices it was measured along the view, so the
        // pillar faded and brightened in other places as the head went up and down.
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.last().pose().set(pack ? camera : event.getPoseStack().last().pose());
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once, while the haze is pushed out: the game's own Iris holds back to the next
        // frame's time (its shaders on or off), when the haze is as it was and the camera has moved on.
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.lightning());
        for (int i = 0; i < SHELLS; i++) {
            double share = i / (double) (SHELLS - 1);
            float w = (float) ((HALF_WIDTH_MIN + (HALF_WIDTH_MAX - HALF_WIDTH_MIN) * share) * widen);
            double alpha = CORE_ALPHA * Math.pow(1 - share * 0.85, 2) / SHELLS * 2.2 * breath * grow * bright;
            for (int j = 0; j < SEGMENTS; j++) {
                float f0 = j / (float) SEGMENTS, f1 = (j + 1) / (float) SEGMENTS;
                float y0 = bottom + height * f0, y1 = bottom + height * f1;
                float a0 = (float) (alpha * fade(f0)), a1 = (float) (alpha * fade(f1));
                float x0 = (float) x - rx * w, z0 = (float) z - rz * w, x1 = (float) x + rx * w, z1 = (float) z + rz * w;
                // Both windings: whichever faces the camera is drawn, the other is culled.
                out.vertex(x0, y0, z0).color(RED, GREEN, BLUE, a0).endVertex();
                out.vertex(x1, y0, z1).color(RED, GREEN, BLUE, a0).endVertex();
                out.vertex(x1, y1, z1).color(RED, GREEN, BLUE, a1).endVertex();
                out.vertex(x0, y1, z0).color(RED, GREEN, BLUE, a1).endVertex();
                out.vertex(x0, y1, z0).color(RED, GREEN, BLUE, a1).endVertex();
                out.vertex(x1, y1, z1).color(RED, GREEN, BLUE, a1).endVertex();
                out.vertex(x1, y0, z1).color(RED, GREEN, BLUE, a0).endVertex();
                out.vertex(x0, y0, z0).color(RED, GREEN, BLUE, a0).endVertex();
            }
        }
        buffers.endBatch(RenderType.lightning());
        RenderSystem.setShaderFogStart(wasStart);
        RenderSystem.setShaderFogEnd(wasEnd);
        RenderSystem.setShaderFogShape(wasShape);
        if (pack) {
            RenderSystem.restoreProjectionMatrix();
        }
        view.popPose();
        RenderSystem.applyModelViewMatrix();
    }

    /** Along the pillar ({@code f} 0 at its foot, 1 at its top): soft in from nothing, soft out to nothing. */
    private static double fade(float f) {
        double h = f * (TOP - FOOT);
        double in = Math.min(1, h / FADE_IN);
        in = in * in * (3 - 2 * in);
        double out = h <= PEAK - FOOT ? 1 : Math.pow(1 - (h - (PEAK - FOOT)) / (TOP - PEAK), 1.6);
        return in * out;
    }

    /**
     * Petals born this many a tick ({@link AbyssPetal}), between these distances from the hole (out over the shore) and
     * these heights over the pool, while the camera is within {@code PETALS_SEEN} blocks: the air draws them in from all
     * round, so they come in as a stream and gather circling over the hole. Born as many at every distance, not evenly
     * over the area: the stream is whole from the hole out to the shore from its first seconds, the few the run lasts,
     * and the nearer the hole the thicker; low, so that they are seen against the black oil, not the pale sky.
     */
    static final double PETALS_PER_TICK = 3, PETALS_NEAR = 8, PETALS_FAR = 72, PETALS_LOW = 1.5, PETALS_HIGH = 7,
            PETALS_SEEN = 160;
    /**
     * Most petals are born in a few streams, each along the spiral a petal from the shore follows in on the air (so a
     * stream is one arm winding in to the hole, {@code SPIRAL}: radians it turns per block of 1/distance), from a way
     * round the hole that wanders on its own and on no pattern ({@code STREAM_WANDER} radians either way over the
     * seconds), spread across by {@code STREAM_SPREAD} radians: arms seen against the black oil lead the eye in where an
     * even scatter did not.
     */
    static final int STREAMS = 3;
    static final double STREAM_SHARE = 0.85, STREAM_WANDER = Math.PI, STREAM_SPREAD = 0.08,
            SPIRAL = AbyssPetal.AROUND / (AbyssPetal.INWARD * 0.75);

    /**
     * Now and then a soft mote rising slowly from the pillar's foot; nothing bright at the surface. Petals drifting in
     * on a slow air toward the light and down into the abyss.
     */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        double age = age(0);
        if (!(age > GROW_SECONDS) || mc.player == null || mc.isPaused()) {
            return;
        }
        TremorWastelandPayload s = state();
        var random = mc.player.getRandom();
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        int born = Math.hypot(cam.x - s.holeX(), cam.z - s.holeZ()) >= PETALS_SEEN ? 0
                : (int) PETALS_PER_TICK + (random.nextDouble() < PETALS_PER_TICK % 1 ? 1 : 0);
        for (int i = 0; i < born; i++) {
            double a = random.nextDouble() * Math.PI * 2, r = PETALS_NEAR + random.nextDouble() * (PETALS_FAR - PETALS_NEAR);
            if (random.nextDouble() < STREAM_SHARE) {
                int k = random.nextInt(STREAMS);
                a = k * 2.1 + STREAM_WANDER * tremor.core.noise.PerlinNoise.noise(age * 0.02, k * 5.3, 0.5)
                        - SPIRAL * (1 / r - 1 / PETALS_FAR) + random.nextGaussian() * STREAM_SPREAD;
            }
            mc.particleEngine.add(new AbyssPetal(mc.level, s.holeX() + Math.cos(a) * r,
                    s.holeY() + PETALS_LOW + random.nextDouble() * (PETALS_HIGH - PETALS_LOW), s.holeZ() + Math.sin(a) * r,
                    s.holeX(), s.holeY(), s.holeZ()));
        }
        if (random.nextFloat() < 0.03F) {
            double a = random.nextDouble() * Math.PI * 2, r = random.nextDouble() * 2.2;
            mc.level.addParticle(ParticleTypes.END_ROD, s.holeX() + Math.cos(a) * r, s.holeY() + FOOT,
                    s.holeZ() + Math.sin(a) * r, 0, 0.04 + random.nextDouble() * 0.03, 0);
        }
    }
}
