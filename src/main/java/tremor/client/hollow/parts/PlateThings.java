package tremor.client.hollow.parts;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.PartRules;
import tremor.hollow.parts.SurfacePath;

/**
 * The thing a trap of the hollow's events swallows ({@code tremor.hollow.events.Trap}), sinking out of sight in its
 * mouth. The game's own item model, in the place's light. Render thread.
 */
final class PlateThings {
    private PlateThings() {
    }

    static void draw(List<HollowPart> parts, ClientLevel level, double now, Vec3 cam) {
        MultiBufferSource.BufferSource buffers = null;
        PoseStack pose = new PoseStack();
        for (HollowPart part : parts) {
            if (part.isRemoved() || part.kind() != HollowPart.PLATE || part.distanceToSqr(cam) > 32 * 32) {
                continue;
            }
            if (buffers == null) {
                buffers = Minecraft.getInstance().renderBuffers().bufferSource();
            }
            long face = part.geom().getLong("face");
            double x = SurfacePath.x(face) + 0.5, y = SurfacePath.y(face) + 1, z = SurfacePath.z(face) + 0.5;
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(x, y + 0.1, z));
            ItemStack swallowed = part.item();
            double since = part.sinceGone(now);
            if (!swallowed.isEmpty() && part.gone() && since < PartRules.SWALLOW_TICKS) {
                // Sinks out of sight, turning a little, as into mud.
                double share = since / PartRules.SWALLOW_TICKS;
                thing(pose, buffers, level, swallowed, x - cam.x, y - cam.y, z - cam.z, (float) (since * 1.5),
                        (float) (70 * share), 0.15 - 0.45 * share, light, 99);
            }
        }
        if (buffers != null) {
            buffers.endBatch();
        }
    }

    /** One thing at the plate's middle offset, turned {@code yaw}, tipped {@code tip} degrees, its middle {@code up} over the floor. */
    private static void thing(PoseStack pose, MultiBufferSource buffers, ClientLevel level, ItemStack stack, double x,
                              double y, double z, float yaw, float tip, double up, int light, int seed) {
        pose.pushPose();
        pose.translate(x, y + up, z);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.mulPose(Axis.XP.rotationDegrees(tip));
        pose.scale(0.36f, 0.36f, 0.36f);
        Minecraft.getInstance().getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, light,
                OverlayTexture.NO_OVERLAY, pose, buffers, level, seed);
        pose.popPose();
    }
}
