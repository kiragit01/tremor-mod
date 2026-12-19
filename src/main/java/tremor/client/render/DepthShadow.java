package tremor.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import tremor.client.depth.DepthClient;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthChase;

/**
 * The Depth's creature's shadow under a shader pack (the owner, 2026-12-19: «большая тварь не отбрасывает тень под
 * комплементари, типа лучи сквозь неё проходят»). A pack draws its shadows from the sun out of the chunks and the
 * entities alone, and the creature is neither: its blocks are drawn with the world by {@link DepthRenderer}. So while
 * the pack draws its shadow pass, a stand-in of the body goes into it along with the local player, whom the pack draws
 * there itself: a smooth tube along the body, a ring of {@link #SIDES} sides every {@link #STEP} blocks of it, as wide as
 * the body less {@link #INSET} (its own skin toward the sun is not shadowed by it), closed at both ends, lying and bent
 * as the body was in the last frame drawn. Nothing of it in the frame itself; some 2,400 quads in the shadow pass,
 * where the pack draws entities' shadows (Complementary and BSL by default, Photon on high and ultra), told to the pack
 * as the world's blocks ({@link ShaderPack#asWorld}), whose shadows it does not cut short round the player.
 */
public final class DepthShadow {
    static final int STEP = 8, SIDES = 24;
    static final double INSET = 2;
    private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath("neoforge", "textures/white.png");
    /** Each ring's u, and its corners' (v, w) in the body's axes before the bend; worked out once. */
    private static double[] us;
    private static float[][] rings;

    private DepthShadow() {
    }

    public static void onRenderPlayer(RenderPlayerEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        DepthChase.Pose pose = DepthRenderer.shown();
        if (pose == null || event.getEntity() != mc.player || !ShaderPack.shadowPass()) {
            return;
        }
        if (rings == null) {
            build();
            tremor.Tremor.LOGGER.info("depth: the creature's stand-in drawn in the pack's shadow pass, {} rings, {}", rings.length,
                    ShaderPack.canTellWorld() ? "as the world's blocks" : "as the player (the pack not told otherwise)");
        }
        float partialTick = event.getPartialTick();
        // The pose stack stands at the player, as the game put them there for this pass.
        Vec3 at = event.getEntity().getPosition(partialTick).add(event.getRenderer().getRenderOffset(
                (net.minecraft.client.player.AbstractClientPlayer) event.getEntity(), partialTick));
        double[] f = pose.f(), up = pose.up(), side = pose.side(), bendV = DepthClient.bendV(), bendW = DepthClient.bendW();
        double ox = pose.x() - at.x, oy = pose.y() - at.y, oz = pose.z() - at.z;
        float[][] world = new float[rings.length][];
        for (int n = 0; n < rings.length; n++) {
            double u = us[n];
            int slice = Math.min(DepthBody.LENGTH - 1, (int) u);
            float[] ring = rings[n], out = new float[ring.length / 2 * 3];
            for (int c = 0; c < ring.length / 2; c++) {
                double v = ring[2 * c] + bendV[slice], w = ring[2 * c + 1] + bendW[slice];
                out[3 * c] = (float) (ox - u * f[0] + v * up[0] + w * side[0]);
                out[3 * c + 1] = (float) (oy - u * f[1] + v * up[1] + w * side[1]);
                out[3 * c + 2] = (float) (oz - u * f[2] + v * up[2] + w * side[2]);
            }
            world[n] = out;
        }
        PoseStack.Pose matrix = event.getPoseStack().last();
        VertexConsumer out = event.getMultiBufferSource().getBuffer(RenderType.entitySolid(WHITE));
        // As the world's blocks, not as the player it is drawn with: a pack cuts entities' shadows short.
        ShaderPack.asWorld(() -> emit(out, matrix, world));
    }

    private static void emit(VertexConsumer out, PoseStack.Pose matrix, float[][] world) {
        for (int n = 0; n + 1 < world.length; n++) {
            float[] a = world[n], b = world[n + 1];
            for (int c = 0; c < SIDES; c++) {
                int d = (c + 1) % SIDES;
                quad(out, matrix, a, c, a, d, b, d, b, c);
            }
        }
        // The ends: fans to their middles, as quads with a corner twice.
        for (float[] end : new float[][]{world[0], world[world.length - 1]}) {
            float[] mid = new float[3];
            for (int c = 0; c < SIDES; c++) {
                mid[0] += end[3 * c] / SIDES;
                mid[1] += end[3 * c + 1] / SIDES;
                mid[2] += end[3 * c + 2] / SIDES;
            }
            for (int c = 0; c < SIDES; c++) {
                quad(out, matrix, end, c, end, (c + 1) % SIDES, mid, 0, mid, 0);
            }
        }
    }

    private static void quad(VertexConsumer out, PoseStack.Pose matrix, float[] p, int i, float[] q, int j, float[] r,
                             int k, float[] s, int l) {
        vertex(out, matrix, p, i);
        vertex(out, matrix, q, j);
        vertex(out, matrix, r, k);
        vertex(out, matrix, s, l);
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose matrix, float[] p, int i) {
        out.addVertex(matrix, p[3 * i], p[3 * i + 1], p[3 * i + 2]).setColor(255, 255, 255, 255).setUv(0.5F, 0.5F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(matrix, 0, 1, 0);
    }

    /** The rings along the body, from its head's tip to its tail's end. */
    private static void build() {
        int n = (DepthBody.LENGTH - 1) / STEP + 2;
        double[] u = new double[n];
        float[][] r = new float[n][2 * SIDES];
        for (int i = 0; i < n; i++) {
            u[i] = Math.min(DepthBody.LENGTH - 1, i * STEP);
            double centre = DepthBody.centerW(u[i]);
            for (int c = 0; c < SIDES; c++) {
                double theta = 2 * Math.PI * c / SIDES, radius = Math.max(0, DepthBody.radius(u[i], theta) - INSET);
                r[i][2 * c] = (float) (radius * Math.sin(theta));
                r[i][2 * c + 1] = (float) (centre + radius * Math.cos(theta));
            }
        }
        us = u;
        rings = r;
    }
}
