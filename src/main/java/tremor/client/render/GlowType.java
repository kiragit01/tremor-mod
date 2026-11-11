package tremor.client.render;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/**
 * A glow added to what is behind it and drawn over everything (no depth test): the oil creature's eyes, whose soft
 * round glow would otherwise be cut by straight edges where its quad passes into the creature's own blocks or the
 * tunnel's. Whether an eye can be seen at all is decided before it is drawn (a line of sight to it), so it never shows
 * through rock.
 */
final class GlowType extends RenderType {
    private static final Map<ResourceLocation, RenderType> TYPES = new HashMap<>();

    private GlowType(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling, boolean sort,
                     Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    private static final Map<ResourceLocation, RenderType> SHEENS = new HashMap<>();

    /** Added light on a surface: depth tested (the tunnel hides it), both sides drawn, no depth written. */
    static RenderType sheen(ResourceLocation texture) {
        return SHEENS.computeIfAbsent(texture, t -> create("tremor_sheen", DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS, 1536, false, true, CompositeState.builder()
                        .setShaderState(RENDERTYPE_EYES_SHADER)
                        .setTextureState(new TextureStateShard(t, false, false))
                        .setTransparencyState(ADDITIVE_TRANSPARENCY)
                        .setWriteMaskState(COLOR_WRITE)
                        .setCullState(NO_CULL)
                        .createCompositeState(false)));
    }

    static RenderType onTop(ResourceLocation texture) {
        return TYPES.computeIfAbsent(texture, t -> create("tremor_glow_on_top", DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS, 1536, false, true, CompositeState.builder()
                        .setShaderState(RENDERTYPE_EYES_SHADER)
                        .setTextureState(new TextureStateShard(t, false, false))
                        .setTransparencyState(ADDITIVE_TRANSPARENCY)
                        .setWriteMaskState(COLOR_WRITE)
                        .setDepthTestState(NO_DEPTH_TEST)
                        .createCompositeState(false)));
    }
}
