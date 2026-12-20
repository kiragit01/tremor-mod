package tremor.client.lair;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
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
     * program for marks on blocks: no depth, nothing the pack would read as the block's own. Pulled toward the camera as
     * the cracks are: Complementary shifts the solid blocks by a part of a pixel each frame (to smooth their edges), the
     * marks not. And just as the game's cracks are, as a grey that doubled times what is under it gives what shows
     * ({@link #RAMP}): Photon and BSL take the mark's texture alone, no colour of its vertices, and Photon blends it with
     * the block's own colour (twice the two) whatever blending is asked for, so the strength carried in the colour under
     * a white texture brightened the ground under Photon, the ring round a lair's pool pale yellow-green on grass (the
     * owner, 2026-12-18: «фотон слегка косячно отображает полупрозрачный мазут»), and blackened it outright under BSL.
     */
    static final RenderType DARKENING_PACK = create("tremor_lair_darkening_pack", DefaultVertexFormat.BLOCK,
            VertexFormat.Mode.QUADS, 786432, false, false, CompositeState.builder()
                    .setShaderState(RENDERTYPE_CRUMBLING_SHADER)
                    .setTextureState(new TextureStateShard(rampName(LairType.LEVELS), false, false))
                    .setTransparencyState(CRUMBLING_TRANSPARENCY)
                    .setWriteMaskState(COLOR_WRITE)
                    .setLayeringState(POLYGON_OFFSET_LAYERING)
                    .createCompositeState(false));

    /** The darkening's kind this frame. */
    static RenderType darkening() {
        if (ShaderPack.active()) {
            ramp(1);
            return DARKENING_PACK;
        }
        return DARKENING;
    }

    /**
     * The texture of {@link #DARKENING_PACK}: a row of 256 greys, the one at {@code i} half of {@code 1 - i / 255}, so a
     * strength {@code i / 255} leaves {@code 1 - i / 255} of what is under it (the game's cracks blend twice the two).
     * Kept runs fading in or out ({@link LairBlots}) take a row of the strengths times how much shows, one of LEVELS:
     * Photon and BSL take no colour from the game, so the fade cannot ride in it.
     */
    static final int RAMP = 256, LEVELS = 32;
    private static ResourceLocation[] ramps, flats;

    /** The row of greys for a darkening shown {@code shown} of its strength ({@link #RAMP}); all of them made at first. */
    static ResourceLocation ramp(float shown) {
        if (ramps == null) {
            ramps = new ResourceLocation[LEVELS + 1];
            flats = new ResourceLocation[LEVELS + 1];
            for (int k = 0; k <= LEVELS; k++) {
                NativeImage image = new NativeImage(RAMP, 1, false), flat = new NativeImage(1, 1, false);
                for (int i = 0; i < RAMP; i++) {
                    int g = (int) ((255 - i * k / (float) LEVELS) / 2);
                    image.setPixelRGBA(i, 0, 0xFF000000 | g << 16 | g << 8 | g);
                }
                flat.setPixelRGBA(0, 0, image.getPixelRGBA(RAMP - 1, 0));
                ramps[k] = rampName(k);
                flats[k] = ResourceLocation.fromNamespaceAndPath("tremor", "lair_darkening_flat_" + k);
                Minecraft.getInstance().getTextureManager().register(ramps[k], new DynamicTexture(image));
                Minecraft.getInstance().getTextureManager().register(flats[k], new DynamicTexture(flat));
            }
        }
        return ramps[level(shown)];
    }

    /**
     * The full strength's grey of {@link #ramp} all over, one texel: the black of a world lair's kept cells keeps its
     * place on the block atlas, as it is drawn solid too ({@link LairBlots}), so it fades in and out over this.
     */
    static ResourceLocation flat(float shown) {
        ramp(shown);
        return flats[level(shown)];
    }

    private static int level(float shown) {
        return Math.round(Math.max(0, Math.min(1, shown)) * LEVELS);
    }

    private static ResourceLocation rampName(int level) {
        return ResourceLocation.fromNamespaceAndPath("tremor", "lair_darkening_" + level);
    }

    /**
     * Where what is drawn as {@code type} goes: for {@link #DARKENING_PACK} the strength each vertex is given as its
     * alpha (how much of the oil covers what is under it) picks its grey in {@link #RAMP}, its colour white.
     */
    static VertexConsumer into(MultiBufferSource buffers, RenderType type) {
        VertexConsumer out = buffers.getBuffer(type);
        return type == DARKENING_PACK ? new Shade(out) : out;
    }

    /** Passes vertices on with their alpha as their place in {@link #RAMP}, white and opaque ({@link #into}). */
    record Shade(VertexConsumer to) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(255, 255, 255, 255);
            to.setUv((a + 0.5f) / RAMP, 0.5f);
            return this;
        }

        /** Its own texture's place is left alone: the strength has set it ({@link #setColor}). */
        @Override
        public VertexConsumer setUv(float u, float v) {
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
