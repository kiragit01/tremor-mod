package tremor.client.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;

/**
 * The copies under a shader pack, drawn through the game's program for creatures, on the block sheet as the ground's
 * own. Complementary blends each pixel of the solid world with the frames before it (to smooth the edges) and leaves
 * the creatures' out of that: a moving hill drawn as the ground left trails behind it (the owner, 2026-12-12: «а с
 * шейдерами почему-то гостинг появился при движении твари»). Without a pack the copies stay the ground's own layers.
 */
final class CopyType extends RenderType {
    private CopyType(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling, boolean sort,
                     Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    /** Off: under a pack too the copies are drawn as the ground (probe copies-pack-ground|creatures). */
    static boolean asCreatures = true;

    private static final RenderType SOLID = pack("tremor_copies_solid", RENDERTYPE_ENTITY_SOLID_SHADER, BLOCK_SHEET_MIPPED);
    private static final RenderType CUTOUT = pack("tremor_copies_cutout", RENDERTYPE_ENTITY_CUTOUT_SHADER, BLOCK_SHEET);
    private static final RenderType CUTOUT_MIPPED = pack("tremor_copies_cutout_mipped", RENDERTYPE_ENTITY_CUTOUT_SHADER,
            BLOCK_SHEET_MIPPED);

    private static RenderType pack(String name, ShaderStateShard shader, TextureStateShard sheet) {
        return create(name, DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 786432, true, false,
                CompositeState.builder()
                        .setShaderState(shader)
                        .setTextureState(sheet)
                        .setTransparencyState(NO_TRANSPARENCY)
                        .setLightmapState(LIGHTMAP)
                        .setOverlayState(OVERLAY)
                        .createCompositeState(true));
    }

    /** What the copies of the ground's {@code layer} are drawn as this frame. */
    static RenderType of(RenderType layer) {
        if (!asCreatures || !ShaderPack.active()) {
            return layer;
        }
        if (layer == RenderType.solid()) {
            return SOLID;
        }
        if (layer == RenderType.cutoutMipped()) {
            return CUTOUT_MIPPED;
        }
        return layer == RenderType.cutout() ? CUTOUT : layer;
    }
}
