package tremor.client.wasteland;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import tremor.network.TremorWastelandPayload;
import tremor.wasteland.Wasteland;

/**
 * The light over the wasteland's abyss: a soft pillar hanging over it, nested translucent shells added onto what is
 * behind them, bright and about a block wide at the core, faint and about {@code 2 * HALF_WIDTH_MAX} wide outside, warm
 * white, breathing slowly, coming up from nothing as the shaft opens. It never touches the oil or the abyss: the black
 * oil swallows all light, so a column standing in it looks cut off. It begins {@value #FOOT} blocks over the pool,
 * fades in over {@value #FADE_IN} blocks, is brightest from about 13 to {@value #PEAK} blocks up and fades to nothing at
 * {@value #TOP}, soft at both ends. Each shell is a quad turned to face the camera about the vertical axis. Very few
 * motes rise from the pillar's foot. Drawn from the payload's hole and wave start; seen from far, through the haze.
 */
public final class AbyssLight {
    /** Heights over the pool: the pillar's foot, how far it fades in, where it starts fading out, its top. */
    private static final double FOOT = 5, FADE_IN = 8, PEAK = 18, TOP = 60;
    private static final int SHELLS = 7, SEGMENTS = 30;
    private static final double HALF_WIDTH_MIN = 0.5, HALF_WIDTH_MAX = 2.0;
    /** The core's opacity; the outer shells are fainter. */
    private static final double CORE_ALPHA = 0.32;
    private static final float RED = 1.0F, GREEN = 0.9F, BLUE = 0.72F;
    private static final double GROW_SECONDS = 2, BREATH_SECONDS = 4, BREATH = 0.1;

    private AbyssLight() {
    }

    /** Seconds since the way out began to form, or NaN if there is none in this level. */
    private static double age(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        TremorWastelandPayload s = WastelandGround.state();
        if (mc.level == null || mc.level.dimension() != Wasteland.KEY || !s.waving() || s.waveStart() < 0) {
            return Double.NaN;
        }
        return (mc.level.getGameTime() + partialTick - s.waveStart()) / 20.0;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            return;
        }
        double age = age(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        if (!(age > 0)) {
            return;
        }
        double g = Math.min(1, age / GROW_SECONDS);
        double grow = g * g * (3 - 2 * g);
        double breath = 1 + BREATH * Math.sin(2 * Math.PI * age / BREATH_SECONDS);
        TremorWastelandPayload s = WastelandGround.state();
        Vec3 cam = event.getCamera().getPosition();
        double x = s.holeX() - cam.x, z = s.holeZ() - cam.z;
        double len = Math.hypot(x, z);
        // Sideways across the view, so every shell faces the camera.
        float rx = (float) (len < 1e-3 ? 1 : -z / len), rz = (float) (len < 1e-3 ? 0 : x / len);
        float bottom = (float) (s.holeY() + FOOT - cam.y);
        // Fixed in place and growing only in brightness, so the soft foot is never squeezed into an edge.
        float height = (float) (TOP - FOOT);
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity();
        RenderSystem.applyModelViewMatrix();
        Matrix4f m = event.getModelViewMatrix();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer out = buffers.getBuffer(RenderType.lightning());
        for (int i = 0; i < SHELLS; i++) {
            double share = i / (double) (SHELLS - 1);
            float w = (float) (HALF_WIDTH_MIN + (HALF_WIDTH_MAX - HALF_WIDTH_MIN) * share);
            double alpha = CORE_ALPHA * Math.pow(1 - share * 0.85, 2) / SHELLS * 2.2 * breath * grow;
            for (int j = 0; j < SEGMENTS; j++) {
                float f0 = j / (float) SEGMENTS, f1 = (j + 1) / (float) SEGMENTS;
                float y0 = bottom + height * f0, y1 = bottom + height * f1;
                float a0 = (float) (alpha * fade(f0)), a1 = (float) (alpha * fade(f1));
                float x0 = (float) x - rx * w, z0 = (float) z - rz * w, x1 = (float) x + rx * w, z1 = (float) z + rz * w;
                // Both windings: whichever faces the camera is drawn, the other is culled.
                out.addVertex(m, x0, y0, z0).setColor(RED, GREEN, BLUE, a0);
                out.addVertex(m, x1, y0, z1).setColor(RED, GREEN, BLUE, a0);
                out.addVertex(m, x1, y1, z1).setColor(RED, GREEN, BLUE, a1);
                out.addVertex(m, x0, y1, z0).setColor(RED, GREEN, BLUE, a1);
                out.addVertex(m, x0, y1, z0).setColor(RED, GREEN, BLUE, a1);
                out.addVertex(m, x1, y1, z1).setColor(RED, GREEN, BLUE, a1);
                out.addVertex(m, x1, y0, z1).setColor(RED, GREEN, BLUE, a0);
                out.addVertex(m, x0, y0, z0).setColor(RED, GREEN, BLUE, a0);
            }
        }
        buffers.endBatch(RenderType.lightning());
        view.popMatrix();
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

    /** Now and then a soft mote rising slowly from the pillar's foot; nothing bright at the surface. */
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        double age = age(0);
        if (!(age > GROW_SECONDS) || mc.player == null || mc.isPaused()) {
            return;
        }
        TremorWastelandPayload s = WastelandGround.state();
        var random = mc.player.getRandom();
        if (random.nextFloat() < 0.03F) {
            double a = random.nextDouble() * Math.PI * 2, r = random.nextDouble() * 2.2;
            mc.level.addParticle(ParticleTypes.END_ROD, s.holeX() + Math.cos(a) * r, s.holeY() + FOOT,
                    s.holeZ() + Math.sin(a) * r, 0, 0.04 + random.nextDouble() * 0.03, 0);
        }
    }
}
