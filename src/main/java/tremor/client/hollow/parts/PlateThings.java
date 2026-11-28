package tremor.client.hollow.parts;

import java.util.List;
import java.util.Random;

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
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.phys.Vec3;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.PartRules;
import tremor.hollow.parts.SurfacePath;

/**
 * The things half sunk in an events' plate ({@code tremor.hollow.events.Plate}): a few of every kind (a stick, a bone,
 * a block of dirt, a boot, a pickaxe...) lying askew in its mouth, so that one look says any thing will do (the owner,
 * 2026-11-27: «нужно чтобы игрок понял, что любой предмет подойдет»); and the thing it swallows now, sinking out of
 * sight. The game's own item models, in the place's light. Render thread.
 */
final class PlateThings {
    /** What lies in a plate already: of every kind, by its seed. */
    private static final ItemLike[] LYING = {Items.STICK, Items.BONE, Items.DIRT, Items.ROTTEN_FLESH, Items.WOODEN_PICKAXE,
            Items.LEATHER_BOOTS, Items.COBBLESTONE, Items.APPLE, Items.FLINT, Items.COAL, Items.STRING, Items.TORCH};
    private static final int SUNK = 5;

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
            Random random = new Random(part.geom().getLong("seed"));
            boolean trap = part.geom().getBoolean("trap"); // nothing lies round a trap, nothing shows in it
            for (int k = 0; k < SUNK && !trap; k++) {
                // Apart round the mouth, each seen for what it is (close together they read as one heap: 20261127-173745).
                // Round the mouth's lips, not in them.
                double angle = 2 * Math.PI * (k + 0.4 * random.nextDouble()) / SUNK, r = 0.5 + 0.14 * random.nextDouble();
                ItemStack stack = new ItemStack(LYING[random.nextInt(LYING.length)]);
                thing(pose, buffers, level, stack, x + r * Math.cos(angle) - cam.x, y - cam.y, z + r * Math.sin(angle) - cam.z,
                        random.nextFloat() * 360, 50 + random.nextFloat() * 35, 0.02 + 0.05 * random.nextDouble(), light, k);
            }
            // What the player holds lies dark in the mouth as it opens to them (the owner's pick, 2026-11-28): its
            // own shape, flat on the mouth's dark, all but black.
            var player = Minecraft.getInstance().player;
            ItemStack held = player == null ? ItemStack.EMPTY : player.getMainHandItem().isEmpty() ? player.getOffhandItem()
                    : player.getMainHandItem();
            double open = EventLooks.mouthOpen(part, now);
            if (!trap && !held.isEmpty() && open > 0.3 && !(part.gone() && part.sinceGone(now) < PartRules.SWALLOW_TICKS)) {
                MultiBufferSource into = buffers;
                MultiBufferSource darkened = type -> new Dark(into.getBuffer(type));
                pose.pushPose();
                pose.translate(x - cam.x, y + 0.012 - cam.y, z - cam.z);
                pose.mulPose(Axis.YP.rotation((float) -EventLooks.mouthTurn(part.geom().getLong("seed"))));
                pose.mulPose(Axis.XP.rotationDegrees(90));
                float size = (float) (0.42 * EventLooks.smooth((open - 0.3) / 0.4));
                pose.scale(size, size * 0.6f, 0.02f);
                Minecraft.getInstance().getItemRenderer().renderStatic(held, ItemDisplayContext.FIXED, 0,
                        OverlayTexture.NO_OVERLAY, pose, darkened, level, 98);
                pose.popPose();
            }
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

    /** Passes vertices on all but black: a thing's dark shape. */
    private record Dark(com.mojang.blaze3d.vertex.VertexConsumer to) implements com.mojang.blaze3d.vertex.VertexConsumer {
        @Override
        public com.mojang.blaze3d.vertex.VertexConsumer vertex(double x, double y, double z) {
            to.vertex(x, y, z);
            return this;
        }

        @Override
        public com.mojang.blaze3d.vertex.VertexConsumer color(int r, int g, int b, int a) {
            to.color(r / 9, g / 12, b / 12, a);
            return this;
        }

        @Override
        public com.mojang.blaze3d.vertex.VertexConsumer uv(float u, float v) {
            to.uv(u, v);
            return this;
        }

        @Override
        public com.mojang.blaze3d.vertex.VertexConsumer overlayCoords(int u, int v) {
            to.overlayCoords(u, v);
            return this;
        }

        @Override
        public com.mojang.blaze3d.vertex.VertexConsumer uv2(int u, int v) {
            to.uv2(u, v);
            return this;
        }

        @Override
        public com.mojang.blaze3d.vertex.VertexConsumer normal(float x, float y, float z) {
            to.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            to.endVertex();
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            to.defaultColor(r / 9, g / 12, b / 12, a);
        }

        @Override
        public void unsetDefaultColor() {
            to.unsetDefaultColor();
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
