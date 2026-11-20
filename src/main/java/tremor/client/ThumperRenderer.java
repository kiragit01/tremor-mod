package tremor.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import tremor.Tremor;
import tremor.block.ThumperBlockEntity;
import tremor.block.TremorBlocks;
import tremor.core.behavior.TrapRules;

/**
 * Draws a thumper's collar ({@code tremor:block/thumper_collar}) on its rod where its stroke has it at this frame
 * ({@link TrapRules#collar}, from the stroke's game time and the partial tick, so it slides smoothly at any frame rate);
 * the rod and the plate are the block's own model. Lit as the block is, as a block display would be. Render thread only.
 */
public final class ThumperRenderer implements BlockEntityRenderer<ThumperBlockEntity> {
    private static final ModelResourceLocation COLLAR = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/thumper_collar"));
    /** Seen from this far (blocks): no collar lost off a rod still seen. */
    private static final int VIEW_DISTANCE = 256;

    public ThumperRenderer(BlockEntityRendererProvider.Context context) {
    }

    /** Mod bus. */
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(TremorBlocks.THUMPER_ENTITY.get(), ThumperRenderer::new);
    }

    /** Mod bus: the collar's model is baked with the blocks' though no block state names it. */
    public static void onRegisterModels(ModelEvent.RegisterAdditional event) {
        event.register(COLLAR);
    }

    @Override
    public void render(ThumperBlockEntity thumper, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        Level level = thumper.getLevel();
        if (level == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        double ticks = (double) (level.getGameTime() - thumper.stroke()) + partialTick;
        pose.pushPose();
        pose.translate(0, TrapRules.collar(ticks) / 16, 0);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.solidBlockSheet()),
                null, mc.getModelManager().getModel(COLLAR), 1, 1, 1, light, overlay, ModelData.EMPTY,
                RenderType.solid());
        pose.popPose();
    }

    @Override
    public int getViewDistance() {
        return VIEW_DISTANCE;
    }
}
