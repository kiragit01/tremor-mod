package tremor.client.render;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Solid blocks drawn with one block texture repeated across a face, at the game's grain however big the face: a block's
 * sprite copied out of the atlas into a texture of its own that wraps, with the atlas's own mip levels, drawn as the
 * world's solid blocks are (no light from normals, the shade in the colour). The levels of detail of the Depth's
 * creature at full size ({@link DepthModelLod}) use it so a cube of 8 blocks shows 8 by 8 texels' tiles, not giant
 * pixels.
 */
final class TiledType extends RenderType {
    private static final Map<ResourceLocation, RenderType> TYPES = new HashMap<>();

    private TiledType(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling,
                      boolean sort, Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    /** The type drawing {@code sprite} repeated (u and v in blocks), made on first use; on the render thread. */
    static RenderType of(TextureAtlasSprite sprite) {
        ResourceLocation name = sprite.contents().name();
        return TYPES.computeIfAbsent(name, n -> {
            ResourceLocation texture = ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID,
                    "tiled/" + n.getNamespace() + "/" + n.getPath());
            Minecraft.getInstance().getTextureManager().register(texture, new Repeat(sprite.contents()));
            return create("tremor_tiled", DefaultVertexFormat.BLOCK, VertexFormat.Mode.QUADS, 1 << 18, false, false,
                    CompositeState.builder()
                            .setLightmapState(LIGHTMAP)
                            .setShaderState(RENDERTYPE_SOLID_SHADER)
                            .setTextureState(new TextureStateShard(texture, false, true))
                            .createCompositeState(true));
        });
    }

    /** A sprite's first frame and its mip levels as a texture that wraps (GL's default, left as it is). */
    private static final class Repeat extends AbstractTexture {
        private final SpriteContents contents;

        Repeat(SpriteContents contents) {
            this.contents = contents;
        }

        @Override
        public void load(ResourceManager resources) {
            NativeImage[] mips = contents.byMipLevel;
            int w = contents.width(), h = contents.height(), levels = mips.length - 1;
            TextureUtil.prepareImage(getId(), levels, w, h);
            for (int l = 0; l <= levels; l++) {
                mips[l].upload(l, 0, 0, 0, 0, w >> l, h >> l, false, false, levels > 0, false);
            }
        }

        /**
         * Kept as first uploaded through a resource reload, which loads every registered texture again: by then the
         * atlas may have freed the sprite these pixels came from, and the game crashed ("Image is not allocated").
         */
        @Override
        public void reset(TextureManager manager, ResourceManager resources, ResourceLocation path, Executor executor) {
        }
    }
}
