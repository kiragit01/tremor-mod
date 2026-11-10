package tremor.client.wasteland;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import tremor.Tremor;
import tremor.wasteland.Wasteland;

/**
 * What the wasteland shows above the plain: nothing but one even soft tone, the colour of the haze at that moment (no
 * sun, moon, stars, glow of dawn, clouds, horizon band or rain), so the sky follows the haze as it turns rose-grey
 * when the wall nears ({@code WaveDread}) and the two never meet in a seam; and the soft haze the wave comes out of
 * ({@link #onRenderFog}), the biome's pale fog colour, only in that dimension. The dimension type
 * {@code tremor:wasteland} names these effects.
 */
public final class WastelandSky extends DimensionSpecialEffects {
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "wasteland");
    static final float HAZE_NEAR = 80;
    static final float HAZE_FAR = 220;

    private WastelandSky() {
        super(Float.NaN, true, SkyType.NONE, false, false);
    }

    /** Registers the effects under {@link #ID} (mod bus). */
    public static void onRegisterDimensionEffects(RegisterDimensionSpecialEffectsEvent event) {
        event.register(ID, new WastelandSky());
    }

    /**
     * The haze over the terrain: from {@value #HAZE_NEAR} to {@value #HAZE_FAR} blocks, so the wave comes out of it
     * from afar.
     */
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level.dimension() != Wasteland.KEY || event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) {
            return;
        }
        // Inside the oil (or any fluid) its own fog stays.
        if (event.getCamera().getFluidInCamera() != FogType.NONE || tremor.client.OilClient.cameraInOil(event.getCamera())) {
            return;
        }
        event.setNearPlaneDistance(HAZE_NEAR);
        event.setFarPlaneDistance(HAZE_FAR);
        event.setFogShape(FogShape.CYLINDER);
        event.setCanceled(true);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        return fogColor;
    }

    @Override
    public boolean isFoggyAt(int x, int y) {
        return false;
    }

    /**
     * Nothing of the sky is drawn, so the background stays the colour the frame was cleared with, which is the haze's
     * own: vanilla clears with the fog colour, after the colour events (the wave's rose-grey among them).
     */
    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelViewMatrix, Camera camera,
                             Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog) {
        return true;
    }

    /** No glow of a dawn or dusk: it is always noon. */
    @Override
    public float[] getSunriseColor(float timeOfDay, float partialTicks) {
        return null;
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
