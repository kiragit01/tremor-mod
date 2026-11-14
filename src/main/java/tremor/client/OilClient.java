package tremor.client;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.fluid.TremorFluids;

/**
 * How the oil looks ({@link TremorFluids}): its own black textures, drawn opaque (fluids are drawn solid unless given
 * another layer), and inside it a black fog about a block deep, as lava's.
 */
public final class OilClient {
    private static final ResourceLocation STILL = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/oil_still");
    private static final ResourceLocation FLOW = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/oil_flow");
    /** The fog inside the oil: black, all of it within a block of the eyes. */
    public static final float FOG_RED = 0.01F, FOG_GREEN = 0.01F, FOG_BLUE = 0.012F, FOG_START = -0.5F, FOG_END = 1.0F;
    /** The oil's tint under a shader pack (ARGB): 0.55 red and green, 0.70 blue. */
    private static final int PACK_TINT = 0xFF8C8CB3;

    private OilClient() {
    }

    /** Mod bus. */
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerFluidType(new IClientFluidTypeExtensions() {
            @Override
            public ResourceLocation getStillTexture() {
                return STILL;
            }

            @Override
            public ResourceLocation getFlowingTexture() {
                return FLOW;
            }

            /**
             * Under a shader pack the oil is lit by the pack's own light, not by the light map the mod tints: it came
             * out grey and nearly twice as bright as in the plain game, like coal. This takes it back to the plain
             * game's dark blue (measured on the wasteland's pool from close over it, both ways).
             */
            @Override
            public int getTintColor() {
                return tremor.client.render.ShaderPack.active() ? PACK_TINT : 0xFFFFFFFF;
            }

            @Override
            public Vector3f modifyFogColor(Camera camera, float partialTick, ClientLevel level, int renderDistance,
                                           float darkenWorldAmount, Vector3f fluidFogColor) {
                return new Vector3f(FOG_RED, FOG_GREEN, FOG_BLUE);
            }

            @Override
            public void modifyFogRender(Camera camera, FogRenderer.FogMode mode, float renderDistance,
                                        float partialTick, float nearDistance, float farDistance, FogShape shape) {
                RenderSystem.setShaderFogStart(FOG_START);
                RenderSystem.setShaderFogEnd(FOG_END);
                RenderSystem.setShaderFogShape(FogShape.SPHERE);
            }
        }, TremorFluids.OIL_TYPE.get());
    }

    /** Whether the camera is inside the oil (below its surface in the block it is in). */
    public static boolean cameraInOil(Camera camera) {
        var level = camera.getEntity().level();
        var pos = camera.getBlockPosition();
        var state = level.getFluidState(pos);
        return state.is(TremorFluids.OIL_TAG) && camera.getPosition().y < pos.getY() + state.getHeight(level, pos);
    }
}
