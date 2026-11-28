package tremor.client.depth;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import tremor.Tremor;
import tremor.core.depth.BendsVeins;

/**
 * Decompression sickness over the view ({@link BendsVeins}): the edges reddening and veins creeping in from them as the
 * swimmer grows sicker, drawing back as they come to, stretched over the screen as vanilla's powder snow is. A HUD
 * layer right above the black shade of {@code tremor.client.hollow.SinkOverlay}; red, so it is seen where that is not,
 * in the Depth's dark. The sickness shown is eased, never more than {@link #RISE} or {@link #FALL} a tick, so it swells
 * and fades even where the sickness itself drops to nothing at once (under a shelter, out of the open water). Render
 * thread only.
 */
public final class BendsOverlay {
    public static final ResourceLocation ID = new ResourceLocation(Tremor.MODID, "depth_bends");
    /** The most the shown sickness moves a tick: up (no slower than the sickness can rise) and down. */
    private static final float RISE = 1 / 20f, FALL = 1 / 40f;
    /** The picture is filled again each time the shown sickness moves by one of so many steps. */
    private static final int STEPS = 200;
    private static final BendsVeins VEINS = new BendsVeins(0xB3D5L);
    private static DynamicTexture texture;
    private static ResourceLocation drawn;
    private static float shown;
    private static int filled = -1;

    private BendsOverlay() {
    }

    /** The sickness shown now, 0..1 (eased): the black shade under this closes in by it too. */
    public static double shown() {
        return shown;
    }

    public static void render(GuiGraphics graphics, float partialTick) {
        float step = Minecraft.getInstance().getDeltaFrameTime(); // the ticks of real time since the last frame
        shown = Mth.clamp(shown + Mth.clamp((float) DepthClient.bends() - shown, -FALL * step, RISE * step), 0, 1);
        int at = Math.round(shown * STEPS);
        if (at == 0) {
            return;
        }
        if (texture == null) {
            texture = new DynamicTexture(BendsVeins.W, BendsVeins.H, false);
            drawn = Minecraft.getInstance().getTextureManager().register(Tremor.MODID + "_bends", texture);
        }
        if (at != filled) {
            filled = at;
            NativeImage pixels = texture.getPixels();
            for (int y = 0; y < BendsVeins.H; y++) {
                for (int x = 0; x < BendsVeins.W; x++) {
                    int argb = VEINS.argb(y * BendsVeins.W + x, at / (double) STEPS);
                    pixels.setPixelRGBA(x, y, argb & 0xFF00FF00 | argb >> 16 & 0xFF | (argb & 0xFF) << 16); // as ABGR
                }
            }
            texture.upload();
        }
        // Laid over the view as vanilla lays its powder snow.
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        graphics.blit(drawn, 0, 0, -90, 0, 0, graphics.guiWidth(), graphics.guiHeight(), graphics.guiWidth(), graphics.guiHeight());
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }
}
