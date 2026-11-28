package tremor.client.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.event.RegisterNamedRenderTypesEvent;

/**
 * The lamps' lens ({@code tremor:item_lens} in their item models): drawn unlit as NeoForge's own {@code item_unlit} draws
 * it, and under a shader pack with the game's glowing translucent shader, which the pack knows. NeoForge's unlit shader
 * is one Iris does not know: with unknown shaders not allowed (as the owner plays) it got the pack's longer vertex
 * layout, so a lamp floating as a dropped item or held had no lens and threw a stray line across the screen.
 */
public final class LensType extends RenderType {
    private LensType(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling, boolean sort,
                     Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    /** As NeoForge's unsorted unlit translucent item type, but for the shader, picked each time it is set up. */
    private static final RenderType LENS = create("tremor_lens", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
            256, true, false, CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> ShaderPack.active()
                            ? GameRenderer.getRendertypeEntityTranslucentEmissiveShader()
                            : ForgeHooksClient.ClientEvents.getEntityTranslucentUnlitShader()))
                    .setTextureState(new TextureStateShard(InventoryMenu.BLOCK_ATLAS, false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(NO_CULL)
                    .setLightmapState(LIGHTMAP)
                    .setOverlayState(OVERLAY)
                    .createCompositeState(true));

    /** Mod bus; Forge puts the name in the mod's own namespace: {@code tremor:item_lens}. */
    public static void onRegisterNamedRenderTypes(RegisterNamedRenderTypesEvent event) {
        event.register("item_lens", RenderType.translucent(), LENS);
    }
}
