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

import java.util.concurrent.CompletableFuture;

/**
 * The Depth's creature's shadow under a shader pack (the owner, 2026-12-19: «большая тварь не отбрасывает тень под
 * комплементари, типа лучи сквозь неё проходят»). A pack draws its shadows from the sun out of the chunks and the
 * entities alone, and the creature is neither: its blocks are drawn with the world by {@link DepthRenderer}. So while
 * the pack draws its shadow pass, a stand-in of its skin goes into it along with the local player, whom the pack draws
 * there itself, told to the pack as the world's blocks ({@link ShaderPack#asWorld}), whose shadows it does not cut short
 * round the player. Nothing of it in the frame itself.
 * <p>
 * The stand-in is the skin as far as the creature is drawn ({@link DepthRenderer#reach}) and no farther, tiles of some
 * {@link #STEP} blocks a side lying on it {@link #INSET} inside (its own skin toward the sun is not shadowed by them),
 * lumps and plates as the body has them, lying and bent as the body was in the last frame drawn; the tiles toward the
 * edge of the reach shrink to nothing as the body's blocks go into the fog there, so the shadow comes in with the body
 * as it comes out of the fog, and is the shape of what is seen of it. A smooth tube of the whole body cast a shadow
 * the body's length at once as it began to show, and none of its lumps (the owner, 2026-12-19: «ну будто снова слегка
 * не по форме твари, а ещё при появление твари, точнее при её плавном проявлении, тень как раз таки очень резко уже
 * образуется»). The tiles not culled (whichever way round they lie to the sun); a few thousand in the shadow pass,
 * some 0.2 ms of the frame's work (some 0.4 drawn both ways round). Not on the LOW quality: a weaker computer's
 * frame is spared it there (the owner, 2026-12-19: «если сильно грузит то лучше наверное на меньшей настройке не
 * рендерить»).
 */
public final class DepthShadow {
    /** Between the corners along the body and round it at its widest (blocks). */
    static final int STEP = 4;
    static final int SIDES = (int) Math.ceil(2 * Math.PI * DepthBody.RADIUS / STEP);
    static final double INSET = 2;
    /** Over how far a tile goes into the fog where the renderer's own fading is not given (blocks). */
    private static final double FADE = 16;
    private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath("neoforge", "textures/white.png");
    /** The skin's corners in the body's axes before the bend, ring by ring along it: (v, w) for each side. */
    private static CompletableFuture<float[][]> skin;

    private DepthShadow() {
    }

    public static void onRenderPlayer(RenderPlayerEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        DepthChase.Pose pose = DepthRenderer.shown();
        if (pose == null || event.getEntity() != mc.player || !ShaderPack.shadowPass()
                || tremor.config.TremorConfig.CLIENT.quality.get() == tremor.config.TremorConfig.Quality.LOW) {
            return;
        }
        long start = System.nanoTime();
        draw(event, pose);
        RenderStats.part("depth shadow", System.nanoTime() - start);
    }

    private static void draw(RenderPlayerEvent.Post event, DepthChase.Pose pose) {
        if (skin == null) {
            // Some 20 ms of the body's surface: worked out aside, the shadow beginning a few frames late (in the fog).
            skin = CompletableFuture.supplyAsync(DepthShadow::build);
        }
        float[][] rings = skin.getNow(null);
        if (rings == null) {
            return;
        }
        float partialTick = event.getPartialTick();
        // The pose stack stands at the player, as the game put them there for this pass.
        Vec3 at = event.getEntity().getPosition(partialTick).add(event.getRenderer().getRenderOffset(
                (net.minecraft.client.player.AbstractClientPlayer) event.getEntity(), partialTick));
        double reach = DepthRenderer.reach, fade = Double.isInfinite(DepthRenderer.fadeFrom) ? FADE
                : Math.max(1, reach - DepthRenderer.fadeFrom);
        int from = Math.max(0, (int) Math.floor((DepthRenderer.cu - reach) / STEP)),
                to = Math.min(rings.length - 1, (int) Math.ceil((DepthRenderer.cu + reach) / STEP));
        if (to <= from) {
            return;
        }
        double[] f = pose.f(), up = pose.up(), side = pose.side(), bendV = DepthClient.bendV(), bendW = DepthClient.bendW();
        double ox = pose.x() - at.x, oy = pose.y() - at.y, oz = pose.z() - at.z;
        // Each corner from the player (x, y, z) and how far it lies from the camera, ring by ring.
        float[][] world = new float[to - from + 1][];
        float[][] off = new float[to - from + 1][];
        for (int n = from; n <= to; n++) {
            double u = Math.min(DepthBody.LENGTH - 1, n * STEP);
            int slice = (int) u;
            float[] ring = rings[n], out = new float[SIDES * 3], d = new float[SIDES];
            for (int c = 0; c < SIDES; c++) {
                double v = ring[2 * c] + bendV[slice], w = ring[2 * c + 1] + bendW[slice];
                out[3 * c] = (float) (ox - u * f[0] + v * up[0] + w * side[0]);
                out[3 * c + 1] = (float) (oy - u * f[1] + v * up[1] + w * side[1]);
                out[3 * c + 2] = (float) (oz - u * f[2] + v * up[2] + w * side[2]);
                double du = u - DepthRenderer.cu, dv = v - DepthRenderer.cv, dw = w - DepthRenderer.cw;
                d[c] = (float) Math.sqrt(du * du + dv * dv + dw * dw);
            }
            world[n - from] = out;
            off[n - from] = d;
        }
        PoseStack.Pose matrix = event.getPoseStack().last();
        // Not culled: whichever way round a tile lies to the sun it is in the way (a pack culling the faces turned away
        // let the light through the half of the body toward the player); drawn once, not once each way round.
        VertexConsumer out = event.getMultiBufferSource().getBuffer(RenderType.entityCutoutNoCull(WHITE));
        // As the world's blocks, not as the player it is drawn with: a pack cuts entities' shadows short.
        ShaderPack.asWorld(() -> emit(out, matrix, world, off, reach, fade));
    }

    private static void emit(VertexConsumer out, PoseStack.Pose matrix, float[][] world, float[][] off, double reach,
                             double fade) {
        float[] q = new float[12];
        for (int n = 0; n + 1 < world.length; n++) {
            float[] a = world[n], b = world[n + 1], da = off[n], db = off[n + 1];
            for (int c = 0; c < SIDES; c++) {
                int e = (c + 1) % SIDES;
                double d = (da[c] + da[e] + db[c] + db[e]) / 4;
                double k = DepthRenderer.smooth((reach - d) / fade);
                if (k <= 0) {
                    continue;
                }
                corner(q, 0, a, c);
                corner(q, 1, a, e);
                corner(q, 2, b, e);
                corner(q, 3, b, c);
                if (k < 1) {
                    // Toward the edge of the reach the tile shrinks about its middle, the light coming through between.
                    for (int axis = 0; axis < 3; axis++) {
                        float mid = (q[axis] + q[3 + axis] + q[6 + axis] + q[9 + axis]) / 4;
                        for (int i = 0; i < 4; i++) {
                            q[3 * i + axis] = (float) (mid + (q[3 * i + axis] - mid) * k);
                        }
                    }
                }
                for (int i = 0; i < 4; i++) {
                    vertex(out, matrix, q, i);
                }
            }
        }
    }

    private static void corner(float[] q, int i, float[] ring, int c) {
        q[3 * i] = ring[3 * c];
        q[3 * i + 1] = ring[3 * c + 1];
        q[3 * i + 2] = ring[3 * c + 2];
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose matrix, float[] p, int i) {
        out.addVertex(matrix, p[3 * i], p[3 * i + 1], p[3 * i + 2]).setColor(255, 255, 255, 255).setUv(0.5F, 0.5F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(matrix, 0, 1, 0);
    }

    /** The skin's corners, ring by ring every {@link #STEP} blocks from the head's tip to the tail's end. */
    static float[][] build() {
        int n = (DepthBody.LENGTH - 1) / STEP + 2;
        float[][] r = new float[n][2 * SIDES];
        for (int i = 0; i < n; i++) {
            double u = Math.min(DepthBody.LENGTH - 1, i * STEP), centre = DepthBody.centerW(u);
            for (int c = 0; c < SIDES; c++) {
                double theta = 2 * Math.PI * c / SIDES, radius = Math.max(0, DepthBody.radius(u, theta) - INSET);
                r[i][2 * c] = (float) (radius * Math.sin(theta));
                r[i][2 * c + 1] = (float) (centre + radius * Math.cos(theta));
            }
        }
        tremor.Tremor.LOGGER.info("depth: the creature's stand-in for the pack's shadow pass, {} rings of {} corners, {}", n,
                SIDES, ShaderPack.canTellWorld() ? "as the world's blocks" : "as the player (the pack not told otherwise)");
        return r;
    }
}
