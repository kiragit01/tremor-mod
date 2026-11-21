package tremor.client.lair;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;
import tremor.item.ResonantHelmetItem;

/**
 * What the resonant helmet shows the one wearing it ({@link ResonantHelmetItem}; the owner, 2026-11-21/22): a small
 * one's shell standing open on its lit flesh as it strikes, the moment a blow kills it ({@code HeartRules}); to anyone
 * else it strikes shut ({@link WorldLairClient}). And the game's own cracks for a small one breaking. Render thread.
 */
public final class ResonantSight {
    private static float sight;
    private static long last;

    private ResonantSight() {
    }

    /**
     * How far the local player sees through the helmet now, 0..1: eased over 0.6 s as it goes on or off while a small
     * one is drawn (asked each frame one is), at once if none was.
     */
    static float sight() {
        long now = Util.getMillis();
        float step = now - last > 100 ? 1 : (now - last) / 600F;
        last = now;
        Minecraft mc = Minecraft.getInstance();
        boolean worn = mc.player != null && ResonantHelmetItem.worn(mc.player);
        sight = Math.max(0, Math.min(1, sight + (worn ? step : -step)));
        return sight;
    }

    /** The game's own cracks of breaking a block at {@code stage} (0..9), laid over {@code block} drawn at {@code pose}. */
    static void cracks(BlockRenderDispatcher blocks, BlockState block, PoseStack pose, MultiBufferSource buffers, int stage) {
        VertexConsumer decal = new SheetedDecalTextureGenerator(buffers.getBuffer(ModelBakery.DESTROY_TYPES.get(stage)),
                pose.last(), 1.0F);
        blocks.getModelRenderer().renderModel(pose.last(), decal, block, blocks.getBlockModel(block), 1, 1, 1,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
    }
}
