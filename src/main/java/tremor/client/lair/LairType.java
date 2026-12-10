package tremor.client.lair;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import tremor.client.render.ShaderPack;

/**
 * What darkens a lair's ground is drawn as the game's translucent blocks are, but not sorted by distance first: every
 * run of it lies on a face of a solid block, so which of two is in front is settled by the blocks themselves, and
 * sorting some thousands of them every frame was a good part of what a lair cost.
 */
final class LairType extends RenderType {
    private LairType(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling, boolean sort,
                     Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    static final RenderType DARKENING = create("tremor_lair_darkening", DefaultVertexFormat.BLOCK,
            VertexFormat.Mode.QUADS, 786432, true, false, CompositeState.builder()
                    .setLightmapState(LIGHTMAP)
                    .setShaderState(RENDERTYPE_TRANSLUCENT_SHADER)
                    .setTextureState(BLOCK_SHEET_MIPPED)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(TRANSLUCENT_TARGET)
                    .createCompositeState(true));

    /**
     * The darkening under a shader pack. There the game's translucent shader is the pack's program for water and glass,
     * made to run after the solid world is lit; this is drawn before that, with the solid blocks it lies on, and the
     * pack did not draw it as a darkening. Complementary keeps a texel of its water only where its clouds' depth says
     * so, read here from the frame before: on its middle settings that is nought but in a small round spot straight
     * away from the sun, where its light shafts leave their strength, so the wet rings were gone but for a small dark
     * disc there (the owner's, 2026-12-08); on its lowest settings every texel kept, opaque; on its highest kept,
     * opaque and a mirror. So under a pack it is drawn as the cracks on a block being broken are, through the pack's
     * program for marks on blocks, which writes the colour alone: what is under it, lit already, is taken down by the
     * strength, carried in the colour ({@link #into}); no depth, nothing the pack would read as the block's own. Pulled
     * toward the camera as the cracks are: Complementary shifts the solid blocks by a part of a pixel each frame (to
     * smooth their edges), the marks not.
     */
    static final RenderType DARKENING_PACK = create("tremor_lair_darkening_pack", DefaultVertexFormat.BLOCK,
            VertexFormat.Mode.QUADS, 786432, false, false, CompositeState.builder()
                    .setShaderState(RENDERTYPE_CRUMBLING_SHADER)
                    .setTextureState(new TextureStateShard(
                            ResourceLocation.fromNamespaceAndPath("neoforge", "textures/white.png"), false, false))
                    .setTransparencyState(new TransparencyStateShard("tremor_shade", () -> {
                        RenderSystem.enableBlend();
                        // What is there times one less the colour: the colour is the strength (alpha left as it was).
                        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ZERO,
                                GlStateManager.DestFactor.ONE_MINUS_SRC_COLOR, GlStateManager.SourceFactor.ZERO,
                                GlStateManager.DestFactor.ONE);
                    }, () -> {
                        RenderSystem.disableBlend();
                        RenderSystem.defaultBlendFunc();
                    }))
                    .setWriteMaskState(COLOR_WRITE)
                    .setLayeringState(POLYGON_OFFSET_LAYERING)
                    .createCompositeState(false));

    /** The darkening's kind this frame. */
    static RenderType darkening() {
        return ShaderPack.active() ? DARKENING_PACK : DARKENING;
    }

    /**
     * Where what is drawn as {@code type} goes: for {@link #DARKENING_PACK} the strength each vertex is given as its
     * alpha (how much of the oil covers what is under it) is put in its colour, which that kind multiplies by.
     */
    static VertexConsumer into(MultiBufferSource buffers, RenderType type) {
        VertexConsumer out = buffers.getBuffer(type);
        return type == DARKENING_PACK ? new Shade(out) : out;
    }

    /** Passes vertices on with their alpha as their colour, opaque ({@link #into}). */
    record Shade(VertexConsumer to) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(a, a, a, 255);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }
}
