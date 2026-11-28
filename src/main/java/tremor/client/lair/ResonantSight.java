package tremor.client.lair;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBakery;
import tremor.item.ResonantHelmetItem;

/**
 * What the resonant helmet shows the one wearing it ({@link ResonantHelmetItem}; the owner, 2026-11-21/22): a small
 * one's shell standing open on its lit flesh as it strikes, the moment a blow kills it ({@code HeartRules}); to anyone
 * else it strikes shut ({@link WorldLairClient}). In the hollow, to everyone. And the game's own cracks for a small one
 * breaking. Render thread.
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
        // In the hollow all is of the shard: its ticks are seen as through the helmet (the owner, 2026-11-28: «чтоб они
        // были видны по дефолту так как типа он и так в измерение где всё под воздействием осколка»).
        boolean worn = mc.player != null && (ResonantHelmetItem.worn(mc.player) || tremor.hollow.HollowDimension.is(mc.level));
        sight = Math.max(0, Math.min(1, sight + (worn ? step : -step)));
        return sight;
    }

    /** A cube's faces, vanilla's corners for each (the side of each axis), and their way out. */
    private static final int[][][] FACES = {
            {{0, 0, 1}, {0, 0, 0}, {1, 0, 0}, {1, 0, 1}}, {{0, 1, 0}, {0, 1, 1}, {1, 1, 1}, {1, 1, 0}},
            {{1, 1, 0}, {1, 0, 0}, {0, 0, 0}, {0, 1, 0}}, {{0, 1, 1}, {0, 0, 1}, {1, 0, 1}, {1, 1, 1}},
            {{0, 1, 0}, {0, 0, 0}, {0, 0, 1}, {0, 1, 1}}, {{1, 1, 1}, {1, 0, 1}, {1, 0, 0}, {1, 1, 0}}};
    private static final int[][] OUT = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};

    /**
     * The game's own cracks of breaking a block at {@code stage} (0..9), dark, over the unit cube {@code pose} places: as
     * cut-out texels of the blocks' atlas a hair off each face ({@code out}: a cut-out type on that atlas, a block's or
     * an entity's), not through the game's crumbling buffer, which a shader pack does not draw at our stages.
     */
    static void cracks(VertexConsumer out, PoseStack.Pose pose, int stage, int light) {
        TextureAtlasSprite sprite = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS)
                .getSprite(ModelBakery.DESTROY_STAGES.get(stage));
        float[] us = {sprite.getU0(), sprite.getU0(), sprite.getU1(), sprite.getU1()};
        float[] vs = {sprite.getV0(), sprite.getV1(), sprite.getV1(), sprite.getV0()};
        for (int f = 0; f < 6; f++) {
            for (int k = 0; k < 4; k++) {
                int[] q = FACES[f][k];
                out.vertex(pose.pose(), q[0] * 1.04F - 0.02F, q[1] * 1.04F - 0.02F, q[2] * 1.04F - 0.02F)
                        .color(0.4F, 0.3F, 0.3F, 1F).uv(us[k], vs[k]).overlayCoords(OverlayTexture.NO_OVERLAY)
                        .uv2(light).normal(pose.normal(), OUT[f][0], OUT[f][1], OUT[f][2]).endVertex();
            }
        }
    }
}
