package tremor.client.echo;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import tremor.Tremor;
import tremor.client.lair.LairClient;
import tremor.client.lair.NestHold;
import tremor.client.lair.NestHold;
import tremor.client.lair.LairKnots;
import tremor.item.EchoHelmet;
import tremor.lair.SleeperEntity;
import tremor.network.TremorClickPayload;
import tremor.network.TremorEchoPayload;
import tremor.network.TremorNetwork;
import tremor.sound.TremorSounds;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The world heard as the creature hears it ({@code tremor.hearing.Echolocation}): it goes dark, and only a noise shows it.
 * The wave of each runs out over the blocks as far as it carries, lighting them texel by texel, and the light goes out
 * behind it; who made it is seen through the walls for a moment. Who keeps still or sneaks is not there. One's own heart
 * shows a few blocks round one at each beat. What is the creature's comes red: its crawling, and in a lair the heart, the
 * nests' breath, the small ones ({@link LairClient#noises}). Laid over the finished frame, so under a shader pack too.
 */
public final class EchoView {
    /** A noise's wave runs this fast (blocks a second), what it lit goes out so long after (seconds). */
    private static final double SPEED = 20, AFTER = 1.3;
    /** Who made a noise is seen through the walls so long (seconds). */
    private static final double SEEN = 1.1;
    /** The dark closes in from so far, so fast, and is let out again (blocks, seconds). */
    private static final double FROM = 60, CLOSES = 0.9, OPENS = 1.6, TO = 100;
    /** The heart beats so often (ticks), its beat seen so far (blocks). */
    private static final int BEATS = 26;
    private static final float BEAT = 5;
    /** So many waves at once: the shader's. */
    private static final int MOST = 32;

    private record Ring(Vec3 at, float reach, double from, boolean creature) {
    }

    private static final List<Ring> rings = new ArrayList<>();
    /** When each made its last noise, by the entity. */
    private static final Map<Integer, Double> seen = new HashMap<>();
    private static double began, ends;
    /** How far its first beat is seen (blocks). */
    private static float first;
    /** Where they hear so; null: nobody does. */
    private static ClientLevel level;
    /** Who hears so: whoever wakes after a death, or comes out in another dimension, is not they. */
    private static LocalPlayer hearer;
    /** Their eyes' own light meanwhile, or the waves would show nothing where it is dark. */
    private static MobEffectInstance light;
    private static ShaderInstance shader;
    private static RenderTarget drawn, shown;
    /** The camera's turn this frame: 1.20.1 has it in the pose of the world's stages, and no more in the last one's. */
    private static final Matrix4f TURN = new Matrix4f();

    private EchoView() {
    }

    public static void onRegisterShaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), new ResourceLocation(Tremor.MODID, "echo"),
                DefaultVertexFormat.POSITION), made -> shader = made);
    }

    /** The echo helmet's: X, which neither the game nor the voice chat has in play. */
    public static final KeyMapping CLICK = new KeyMapping("key.tremor.click", InputConstants.KEY_X, "key.categories.tremor");

    public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(CLICK);
    }

    private static double now(float partialTick) {
        return level == null ? 0 : (level.getGameTime() + partialTick) / 20.0;
    }

    public static void accept(TremorEchoPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (p.ticks() > 0) {
            if (mc.player != hearer) {
                stop(hearer);
            }
            // Again while the light is still coming back: it goes out from where it is.
            double open = level == null ? FROM : Math.min(FROM, open(now(0)));
            boolean lasts = level != null && now(0) < ends;
            level = mc.level;
            hearer = mc.player;
            double now = now(0);
            ends = now + p.ticks() / 20.0;
            if (!lasts) {
                began = now - CLOSES * (1 - Math.pow(open / FROM, 1 / 1.5));
                first = Math.max(BEAT, p.reach());
            }
        } else if (level == mc.level && level != null) {
            ring(new Vec3(p.x(), p.y(), p.z()), p.reach(), p.creature());
            if (p.who() >= 0 && mc.player != null && p.who() != mc.player.getId()) {
                seen.put(p.who(), now(0));
            }
        }
    }

    private static void ring(Vec3 at, float reach, boolean creature) {
        if (rings.size() >= MOST) {
            rings.remove(0);
        }
        rings.add(new Ring(at, reach, now(0), creature));
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        while (CLICK.consumeClick()) {
            if (mc.player != null && EchoHelmet.worn(mc.player)) {
                TremorNetwork.sendToServer(TremorClickPayload.INSTANCE);
            }
        }
        if (level == null || mc.isPaused()) {
            return;
        }
        double now = now(0);
        if (mc.player == null || mc.player != hearer || !mc.player.isAlive() || now > ends + OPENS) {
            stop(mc.player);
            return;
        }
        long since = Math.round((now - began - CLOSES) * 20);
        boolean dark = since >= 0 && now < ends;
        if (dark && !mc.player.hasEffect(MobEffects.NIGHT_VISION)) {
            light = new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, true, false, false);
            mc.player.addEffect(light);
        } else if (!dark) {
            unlight(mc.player);
        }
        rings.removeIf(ring -> now - ring.from > ring.reach / SPEED + AFTER);
        seen.values().removeIf(when -> now - when > SEEN);
        if (!dark) {
            return;
        }
        LairClient.noises(level, mc.player.position(), (at, reach, who) -> {
            ring(at, reach, true);
            if (who != LairClient.NOBODY) {
                seen.put(who, now);
            }
        });
        if (since % BEATS == 0) {
            ring(mc.player.position(), since == 0 ? first : BEAT, false);
            level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(), TremorSounds.PULSE.get(), SoundSource.PLAYERS, since == 0 && first > BEAT ? 1 : 0.4f, 0.7f, false);
        }
    }

    private static void stop(LocalPlayer player) {
        unlight(player);
        level = null;
        hearer = null;
        rings.clear();
        seen.clear();
        for (RenderTarget target : new RenderTarget[]{drawn, shown}) {
            if (target != null) {
                target.destroyBuffers();
            }
        }
        drawn = shown = null;
    }

    /** Only the light given here goes, not one they drank meanwhile. */
    private static void unlight(LocalPlayer player) {
        if (light != null && player != null && player.getEffect(MobEffects.NIGHT_VISION) == light) {
            player.removeEffect(MobEffects.NIGHT_VISION);
        }
        light = null;
    }

    /** How muffled everything is to them, 0 to 1 ({@link tremor.client.sound.ResonanceDaze} makes it so). */
    public static float muffles() {
        double now = now(0);
        return level == null || now > ends ? 0 : 0.75f;
    }

    /** The hand goes down out of the view as the dark closes in on it, and comes up again with the light. */
    public static void onRenderHand(RenderHandEvent event) {
        if (level == null) {
            return;
        }
        double away = away(event.getPartialTick());
        if (away >= 1) {
            event.setCanceled(true);
        } else if (away > 0 && !NestHold.punchy()) {
            event.getPoseStack().translate(0, -away * away * (3 - 2 * away), 0);
        }
    }

    /** How far the hand is gone: 0 in its place, 1 out of the view. */
    public static double away(double partialTick) {
        double now = now((float) partialTick);
        return level == null ? 0 : Math.max(0, Math.min(1, now < ends ? (now - began) / CLOSES : 1 - 2 * (now - ends) / OPENS));
    }

    /**
     * Punchy draws its own arms past {@link #onRenderHand} (the owner, 2026-12-28: «баговано работает пропадение своих рук с
     * панчи мувис и обычным панчи»): it asks where they are to be, and with one too old to ask ({@link NestHold#punchyAsks})
     * all that the hands' pass draws goes down, by the matrix it is drawn with. Out of the view the pass is turned off
     * ({@link NestHold#handsOff}).
     */
    private static boolean sunk;

    public static void onHands(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL && !sunk && NestHold.punchy()
                && !NestHold.punchyAsks()) {
            double away = away(event.getPartialTick());
            if (away > 0) {
                sunk = true;
                RenderSystem.getModelViewStack().pushPose();
                RenderSystem.getModelViewStack().translate(0, -away * away * (3 - 2 * away), 0);
                RenderSystem.applyModelViewMatrix();
            }
        }
    }

    public static void onFrameDone(net.minecraftforge.event.TickEvent.RenderTickEvent event) {
        if (sunk && event.phase == net.minecraftforge.event.TickEvent.Phase.END) {
            sunk = false;
            RenderSystem.getModelViewStack().popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (level == null || shader == null) {
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            TURN.set(event.getPoseStack().last().pose());
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        float partialTick = event.getPartialTick();
        double now = now(partialTick);
        Vec3 cam = event.getCamera().getPosition();
        drawn = sized(drawn, main, false);
        shown = sized(shown, main, true);
        RenderSystem.depthMask(true); // a shader pack leaves it off, and then the depth is not cleared
        shown.setClearColor(0, 0, 0, 0);
        shown.clear(Minecraft.ON_OSX);
        shown.bindWrite(false);
        show(event, cam, partialTick, now);

        // Whole numbers of blocks are taken off, so that what is left is exact in the shader's floats.
        double bx = Math.floor(cam.x / 256) * 256, by = Math.floor(cam.y / 256) * 256, bz = Math.floor(cam.z / 256) * 256;
        drawn.bindWrite(false);
        shader.setSampler("SceneSampler", main.getColorTextureId());
        shader.setSampler("DepthSampler", main.getDepthTextureId());
        shader.setSampler("SeenSampler", shown.getColorTextureId());
        shader.safeGetUniform("InverseMat").set(new Matrix4f(event.getProjectionMatrix()).mul(TURN).invert());
        shader.safeGetUniform("Cam").set((float) (cam.x - bx), (float) (cam.y - by), (float) (cam.z - bz));
        shader.safeGetUniform("Count").set((float) rings.size());
        shader.safeGetUniform("Open").set((float) open(now));
        shader.safeGetUniform("Trail").set((float) (SPEED * AFTER));
        for (int i = 0; i < rings.size(); i++) {
            Ring ring = rings.get(i);
            set("Ring", i, ring.at.x - bx, ring.at.y - by, ring.at.z - bz, (now - ring.from) * SPEED);
            set("Look", i, ring.reach, ring.creature ? 1 : 0, 0, 0);
        }
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(() -> shader);
        BufferBuilder quad = Tesselator.getInstance().getBuilder();
        quad.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        quad.vertex(-1, -1, 0).endVertex();
        quad.vertex(1, -1, 0).endVertex();
        quad.vertex(1, 1, 0).endVertex();
        quad.vertex(-1, 1, 0).endVertex();
        BufferUploader.drawWithShader(quad.end());
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, drawn.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, main.width, main.height, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        main.bindWrite(false);
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    /** Nearer than this all is seen as it is (blocks). */
    private static double open(double now) {
        return now < ends ? FROM * Math.pow(Math.max(0, 1 - (now - began) / CLOSES), 1.5) : TO * Math.pow((now - ends) / OPENS, 1.7);
    }

    private static void set(String name, int i, double x, double y, double z, double w) {
        Uniform uniform = shader.getUniform(name + "[" + i + "]");
        if (uniform != null) {
            uniform.set((float) x, (float) y, (float) z, (float) w);
        }
    }

    private static RenderTarget sized(RenderTarget target, RenderTarget as, boolean depth) {
        if (target == null) {
            return new TextureTarget(as.width, as.height, depth, Minecraft.ON_OSX);
        }
        if (target.width != as.width || target.height != as.height) {
            target.resize(as.width, as.height, Minecraft.ON_OSX);
        }
        return target;
    }

    /** Those who made a noise lately, each as bright as it is fresh, whatever is before them. */
    private static void show(RenderLevelStageEvent event, Vec3 cam, float partialTick, double now) {
        if (seen.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        buffers.endBatch();
        FogRenderer.setupNoFog();
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        dispatcher.setRenderShadow(false);
        for (Map.Entry<Integer, Double> who : seen.entrySet()) {
            Entity entity = level.getEntity(who.getKey());
            float fresh = (float) (1 - 0.8 * Math.min(1, (now - who.getValue()) / SEEN));
            float bright = who.getKey() < 0 || entity instanceof SleeperEntity ? 3 : 1; // a lair's flesh is so dark that its shape would not be seen
            RenderSystem.setShaderColor(bright, bright, bright, fresh);
            view.last().pose().set(TURN);
            RenderSystem.applyModelViewMatrix();
            if (who.getKey() < 0) {
                LairClient.heard(who.getKey(), mc.player.position(), now * 20, cam);
                continue;
            } else if (entity == null) {
                continue;
            } else if (entity instanceof SleeperEntity knot) {
                LairKnots.heard(knot, buffers.getBuffer(RenderType.solid()), now * 20, partialTick, cam);
                buffers.endBatch();
                continue;
            }
            double x = Mth.lerp(partialTick, entity.xOld, entity.getX()), y = Mth.lerp(partialTick, entity.yOld, entity.getY()), z = Mth.lerp(partialTick, entity.zOld, entity.getZ());
            // The light on a creature goes by its pose, so the camera's turn is in that here, as the game has it.
            view.last().pose().identity();
            RenderSystem.applyModelViewMatrix();
            PoseStack pose = new PoseStack();
            pose.last().pose().set(TURN);
            pose.last().normal().set(TURN);
            dispatcher.render(entity, x - cam.x, y - cam.y, z - cam.z, entity.getViewYRot(partialTick), partialTick, pose, buffers, LightTexture.FULL_BRIGHT);
            buffers.endBatch();
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
        dispatcher.setRenderShadow(true);
        view.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
    }
}
