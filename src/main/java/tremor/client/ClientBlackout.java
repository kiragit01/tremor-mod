package tremor.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import tremor.Tremor;
import tremor.config.TremorConfig;
import tremor.network.TremorBlackoutPayload;
import tremor.sound.TremorSounds;

/**
 * Screen blackout around moves into and out of the hollow (SPEC 9: the player is swallowed, the screen goes dark, the
 * terrain is copied and the player is moved while it is dark); see {@link TremorBlackoutPayload}. The server decides
 * when it starts and ends; the timing of the fade is {@link BlackoutFade}. Main (render) thread only.
 * <p>
 * The black is drawn once the whole HUD is drawn ({@link RenderGuiEvent.Post} at the lowest priority): above every
 * HUD layer, vanilla's and those of other mods whenever they were registered, and above what other mods draw after
 * the HUD at a higher priority; in place of the HUD when another mod hides all of it. So it covers the world and the
 * whole HUD (also with the HUD hidden by F1). It is also drawn over the loading screen of a dimension change
 * ({@link ReceivingLevelScreen}, also when another mod replaces it with a subclass for its dimension), so the move
 * itself happens in the dark. Every other screen (pause menu, inventory, chat, death screen) is drawn above it and
 * stays usable; toasts and vanilla's saving indicator, drawn after screens, show above it too.
 * <p>
 * The blackout belongs to the connection, not to a level: it survives the level change of a dimension switch and is
 * cleared when the player logs out or the client level is dropped without a new one (back to the configuration
 * phase). The player is never left in the dark by a server that does not lift it: it is cleared at once while the
 * player is dead (on the death screen) and on the respawn after a death, and it lifts by itself after a minute of
 * running clock without a payload ({@link BlackoutFade#FAILSAFE_TICKS}).
 * <p>
 * The way out over the edge of the hollow ({@link TremorBlackoutPayload#white}) is white instead: the player runs into
 * the light with a rush of air ({@link TremorSounds#ESCAPE}) and comes back into the real world as from a bright day.
 */
public final class ClientBlackout {
    private static final BlackoutFade fade = new BlackoutFade();
    /** The blackout is the white of the way out, not black; set by every fade out, kept by the fade back. */
    private static boolean white;
    /** The colour of the cover when it is neither black nor the white (a glare: {@link TremorBlackoutPayload#colour}). */
    private static int glare;
    /**
     * A lift held back while the victor's hill is not drawn yet: its fade (ticks), or -1; and since when. It is let go
     * once the hill shows, or after {@link #HOLD_NANOS} at most.
     */
    private static int heldLift = -1;
    private static long heldSince;
    private static final long HOLD_NANOS = 3_000_000_000L;

    private ClientBlackout() {
    }

    public static void accept(TremorBlackoutPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        advance(mc);
        if (payload.dark()) {
            if (payload.white() && !(white && fade.target())) {
                rush(mc);
            }
            white = payload.white();
            glare = payload.white() ? 0 : payload.colour();
            heldLift = -1;
        } else if (tremor.client.awakening.ClientEmerge.awaitsHill()) {
            heldLift = payload.fadeTicks(); // lifted once the hill shows ({@link #advance})
            heldSince = System.nanoTime();
            return;
        }
        fade.set(payload.dark() ? payload.level() : 0, payload.fadeTicks());
    }

    /**
     * The rush of air of the way out, once as the white starts: at the listener, not at a place in the hollow, and
     * short, so it is over before the move out of the hollow stops every sound.
     */
    private static void rush(Minecraft mc) {
        mc.getSoundManager().play(new SimpleSoundInstance(TremorSounds.ESCAPE.getId(), SoundSource.HOSTILE,
                TremorConfig.COMMON.transitionVolume.get().floatValue(), 1, SoundInstance.createUnseededRandom(), false,
                0, SoundInstance.Attenuation.NONE, 0, 0, 0, true));
    }

    /**
     * Advances the fade once per frame, before anything is drawn, so the HUD and screens agree on the opacity; clears
     * it once there is no client level (a dimension switch replaces the level without ever dropping it) and while the
     * player is dead.
     */
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        advance(mc);
        if (mc.level == null || mc.player != null && mc.player.isDeadOrDying()) {
            fade.clear();
        }
    }

    /** Game bus, lowest priority: the black above the whole HUD. */
    public static void onRenderGui(RenderGuiEvent.Post event) {
        draw(event.getGuiGraphics());
    }

    /**
     * Game bus, lowest priority, cancelled events included: another mod cancelled the HUD, so there is no
     * {@link RenderGuiEvent.Post}; the black still covers the world.
     */
    public static void onRenderGuiCancelled(RenderGuiEvent.Pre event) {
        if (event.isCanceled()) {
            draw(event.getGuiGraphics());
        }
    }

    /** The black over the loading screen of a dimension change; other screens stay above the black. */
    public static void onScreenRender(ScreenEvent.Render.Post event) {
        if (event.getScreen() instanceof ReceivingLevelScreen) {
            draw(event.getGuiGraphics());
        }
    }

    /**
     * A new player: on the respawn after a death the blackout is cleared. A dimension change makes a new player too,
     * from a living one (as vanilla tells them apart in {@code ClientPacketListener.handleRespawn}); the black stays.
     */
    public static void onRespawn(ClientPlayerNetworkEvent.Clone event) {
        if (event.getOldPlayer().isDeadOrDying()) {
            fade.clear();
        }
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        fade.clear();
        heldLift = -1;
    }

    /** Opacity of the black over the screen as of the last frame, 0 (none) to 1 (fully black). */
    public static double opacity() {
        return fade.opacity();
    }

    /**
     * Whether the black covers the screen at all as of the last frame, or a new level is loading under it (the move
     * itself): the player does not see the world clearly yet.
     */
    public static boolean dark() {
        return fade.opacity() > 0 || levelLoading(Minecraft.getInstance());
    }

    private static void advance(Minecraft mc) {
        if (heldLift >= 0 && (!tremor.client.awakening.ClientEmerge.awaitsHill()
                || System.nanoTime() - heldSince > HOLD_NANOS)) {
            fade.set(false, heldLift);
            heldLift = -1;
        }
        if (fade.update(System.nanoTime(), mc.isPaused(), levelLoading(mc))) {
            Tremor.LOGGER.warn("Hollow: the server left the screen black for {} s; lifting it",
                    Math.round(BlackoutFade.FAILSAFE_TICKS / BlackoutFade.TICKS_PER_SECOND));
        }
    }

    /** The "Loading terrain" screen of a dimension change (or of joining) is up: the new level is not drawn yet. */
    private static boolean levelLoading(Minecraft mc) {
        return mc.screen instanceof ReceivingLevelScreen;
    }

    /**
     * The glare: the eyes blinded by daylight. The first half of the way the colour is added over the picture (an
     * overexposure: the bright sky blows out first and comes back last, the dark walls show through longest), the second
     * half it covers it, so at whole it is the plain colour. Flat, no shapes.
     */
    private static void glare(GuiGraphics graphics, double o) {
        graphics.flush();
        float add = (float) Math.min(1, 2 * o), cover = (float) Math.max(0, 2 * o - 1);
        float r = (glare >> 16 & 255) / 255f, g = (glare >> 8 & 255) / 255f, b = (glare & 255) / 255f;
        org.joml.Matrix4f pose = graphics.pose().last().pose();
        float w = graphics.guiWidth(), h = graphics.guiHeight();
        com.mojang.blaze3d.systems.RenderSystem.disableDepthTest();
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);
        for (int pass = 0; pass < 2; pass++) {
            float a = pass == 0 ? add : cover;
            if (a <= 0) {
                continue;
            }
            if (pass == 0) {
                com.mojang.blaze3d.systems.RenderSystem.blendFunc(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA,
                        com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE);
            } else {
                com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
            }
            com.mojang.blaze3d.vertex.BufferBuilder quad = com.mojang.blaze3d.vertex.Tesselator.getInstance().begin(
                    com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_COLOR);
            quad.addVertex(pose, 0, 0, 0).setColor(r, g, b, a);
            quad.addVertex(pose, 0, h, 0).setColor(r, g, b, a);
            quad.addVertex(pose, w, h, 0).setColor(r, g, b, a);
            quad.addVertex(pose, w, 0, 0).setColor(r, g, b, a);
            com.mojang.blaze3d.vertex.BufferUploader.drawWithShader(quad.buildOrThrow());
        }
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
        com.mojang.blaze3d.systems.RenderSystem.enableDepthTest();
    }

    private static void draw(GuiGraphics graphics) {
        if (glare != 0 && fade.opacity() > 0) {
            glare(graphics, fade.opacity());
            return;
        }
        int alpha = (int) Math.round(fade.opacity() * 255);
        if (alpha > 0) {
            // As vanilla's sleep overlay: no depth test, so it covers whatever was drawn before it.
            graphics.fill(RenderType.guiOverlay(), 0, 0, graphics.guiWidth(), graphics.guiHeight(),
                    alpha << 24 | (white ? 0xFFFFFF : 0));
        }
    }
}
