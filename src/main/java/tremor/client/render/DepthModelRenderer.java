package tremor.client.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import tremor.client.depth.DepthClient;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthLook;
import tremor.core.depth.DepthModel;
import tremor.network.TremorDepthModelPayload;
import tremor.network.TremorDepthPayload;

/**
 * Draws the Depth's creature as a model to look at whole ({@code /tremor depth model}, {@link DepthModel}): its skin's
 * copies laid out once by the creature's own rules ({@link DepthRenderer}: each block on the smooth surface along its
 * own axis, its column reaching under its lowest neighbour, the skin's tiles, scars and slow darkening, the eye's
 * funnel dented into the flank where the body keeps its skin smooth for it), at full light wherever it is, nothing of
 * the dark darkening it; the black lens in the funnel and the white pupil on it, at the point nearest the camera, at
 * the model's scale. It does not breathe and its eye does not follow; the eaten skin keeps its blocks. In the Depth's
 * water the fog is pushed out past the model, so the water round it is clear.
 */
public final class DepthModelRenderer {
    private static final double[] UP = {0, 1, 0};
    private static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};
    private static final ResourceLocation PUPIL =
            ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "textures/entity/depth/pupil.png");
    private static final VertexList.Corners FULL = new VertexList.Corners() {
        @Override
        public int light(float x, float y, float z) {
            return LightTexture.FULL_BRIGHT;
        }

        @Override
        public float shade(float x, float y, float z) {
            return 1;
        }
    };

    private static TremorDepthModelPayload shown;
    private static ClientLevel shownIn;
    private static double requested = Double.NaN;
    private static CompletableFuture<DepthModel> building;
    private static DepthModel model;
    /** The copies laid out: mesh, corner (model-local, x against u), faces left out, shade; and what for. */
    private static VertexList[] meshes = new VertexList[0];
    private static float[] xs = {}, ys = {}, zs = {}, shades = {};
    private static int[] hiddens = {};
    private static int count;
    private static DepthModel laidFor;
    private static int laidSkin = -1;
    private static ClientLevel laidIn;
    /** The skins' meshes, baked once per level, as the creature's. */
    private static ClientLevel bakedFor;
    private static List<VertexList> flesh, pool;
    private static List<List<VertexList>> darkSkins, scars;
    private static VertexList oil;
    private static final Turned TURNED = new Turned();

    private DepthModelRenderer() {
    }

    public static void accept(TremorDepthModelPayload payload) {
        shown = payload.on() ? payload : null;
        shownIn = Minecraft.getInstance().level;
        if (shown != null && shown.scale() != requested) {
            // Worked out away from the render thread (a tenth of a second at 1:8); until then nothing shows.
            double scale = requested = shown.scale();
            building = CompletableFuture.supplyAsync(() -> new DepthModel(scale));
        }
    }

    /** In the Depth's water, the fog only well past the model: the water clear round it. */
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (shown == null || Minecraft.getInstance().level != shownIn || !DepthClient.here()
                || event.getCamera().getFluidInCamera() != FogType.WATER) {
            return;
        }
        float far = (float) (3 * DepthBody.LENGTH / shown.scale());
        event.setNearPlaneDistance(far * 0.25f);
        event.setFarPlaneDistance(far);
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || shown == null) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level != shownIn || (model = building.getNow(null)) == null) {
            return;
        }
        long start = System.nanoTime();
        bake(level);
        lay(level);
        // The model's axes in the world: its head (-u) to the left of one looking into its eye, its side (+w) away
        // from the eye; its local origin, the tip of its head on its axis, half its length from its middle.
        Direction eye = Direction.from2DDataValue(shown.facing());
        double[] f = {eye.getClockWise().getStepX(), 0, eye.getClockWise().getStepZ()};
        double[] side = {-eye.getStepX(), 0, -eye.getStepZ()};
        double half = DepthBody.LENGTH / shown.scale() / 2;
        Vec3 cam = event.getCamera().getPosition();
        double dx = cam.x - shown.x() - half * f[0], dy = cam.y - shown.y(), dz = cam.z - shown.z() - half * f[2];
        float lx = (float) (dx * f[0] + dz * f[2]), ly = (float) dy, lz = (float) (dx * side[0] + dz * side[2]);
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer out = TURNED.set(buffers.getBuffer(RenderType.solid()), f, UP, side);
        int vertices = 0;
        for (int n = 0; n < count; n++) {
            vertices += meshes[n].emitCorners(out, xs[n] - lx, ys[n] - ly, zs[n] - lz, hiddens[n], FULL, shades[n]);
        }
        lens(out, lx, ly, lz);
        buffers.endBatch(RenderType.solid());
        pupil(f, side, lx, ly, lz);
        RenderStats.record(System.nanoTime() - start, count, vertices);
    }

    /** The skins' meshes, as {@link DepthRenderer} bakes them. */
    private static void bake(ClientLevel level) {
        if (bakedFor == level) {
            return;
        }
        bakedFor = level;
        flesh = new ArrayList<>();
        for (var block : tremor.block.TremorBlocks.DEPTH_FLESH) {
            flesh.add(DeformationRenderer.bakeSolid(level, block.get().defaultBlockState()));
        }
        darkSkins = new ArrayList<>();
        for (var tiles : tremor.block.TremorBlocks.DEPTH_SKINS) {
            List<VertexList> kinds = new ArrayList<>();
            for (var block : tiles) {
                kinds.add(DeformationRenderer.bakeSolid(level, block.get().defaultBlockState()));
            }
            darkSkins.add(kinds);
        }
        scars = new ArrayList<>();
        for (Block[] kinds : new Block[][]{{}, {Blocks.BASALT, Blocks.DEEPSLATE}, {Blocks.BLACKSTONE, Blocks.MUD}, {}}) {
            List<VertexList> meshes = new ArrayList<>();
            for (Block block : kinds) {
                meshes.add(DeformationRenderer.bakeSolid(level, block.defaultBlockState()));
            }
            scars.add(meshes);
        }
        pool = DeformationRenderer.chaosPool(level);
        oil = DeformationRenderer.bakeSolid(level, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
    }

    /**
     * Lays out every copy of the model's skin once for its scale and skin, as {@link DepthRenderer} draws the
     * creature's each frame (without the breath): the look of each cell is the body's at the real place it stands
     * for.
     */
    private static void lay(ClientLevel level) {
        int family = TremorDepthPayload.family(shown.skin());
        if (laidFor == model && laidSkin == family && laidIn == level) {
            return;
        }
        laidFor = model;
        laidSkin = family;
        laidIn = level;
        count = 0;
        double s = model.scale;
        boolean dark = family >= TremorDepthPayload.SLICK && family < TremorDepthPayload.SLICK + darkSkins.size();
        for (int n = 0; n < model.i.length; n++) {
            double u = model.i[n] + 0.5, v = model.j[n] + 0.5, w = model.k[n] + 0.5;
            int ri = (int) Math.floor(u * s), rj = (int) Math.floor(v * s), rk = (int) Math.floor(w * s);
            double dim = (dark ? DepthLook.BASE : 1) * DepthLook.mottle(u * s, Math.atan2(v, w) * DepthBody.RADIUS);
            double dent = dent(u, v, w, s);
            int sm = model.smooth[n], face = DepthBody.face(sm);
            int[] e = STEP[face];
            if (!DepthBody.drawn(sm)) {
                // Covered along its own axis: kept where it is (moved in with the funnel), its open faces only.
                put(skin(family, dark, ri, rj, rk), -u - 0.5 + e[0] * dent, v - 0.5 - e[1] * dent,
                        w - 0.5 - e[2] * dent, ~model.open[n] & 63, dim);
                continue;
            }
            double move = DepthBody.shift(sm) - dent;
            int hidden = Math.abs(dent) > 0.02 ? 1 << (face ^ 1) : DepthBody.hidden(sm);
            double ox = -u - 0.5 - e[0] * move, oy = v - 0.5 + e[1] * move, oz = w - 0.5 + e[2] * move;
            put(skin(family, dark, ri, rj, rk), ox, oy, oz, hidden, dim * fade(dent * s));
            int sides = DepthBody.lowerSides(sm);
            double drop = DepthBody.drop(sm) + 0.15;
            if (dent != 0) {
                double deepest = dent;
                for (int[] a : STEP) {
                    if (a[0] * e[0] + a[1] * e[1] + a[2] * e[2] == 0) {
                        deepest = Math.max(deepest, dent(u + a[0], v + a[1], w + a[2], s));
                    }
                }
                drop += deepest - dent;
                sides = 63 & ~(3 << (face & ~1));
            }
            if (sides != 0) {
                int below = 63 & ~sides;
                // Where the tail is only a few model blocks thick a column would come out of its far side: none
                // reaches past the body.
                for (int m = 1; m <= (int) Math.ceil(drop)
                        && model.inside(model.i[n] - e[0] * m, model.j[n] - e[1] * m, model.k[n] - e[2] * m); m++) {
                    put(skin(family, dark, ri, rj, rk + 31 * m), ox + e[0] * m, oy - e[1] * m, oz - e[2] * m, below,
                            dim * (dent != 0 ? fade((dent + m) * s) : 1));
                }
            }
        }
        // The layer under the skin, as the creature has it near the camera (the model is seen from everywhere at
        // once): what a slit between the skin's blocks shows is its own skin a block in, never the far side or the
        // sky; none where the hide caves in.
        for (int n = 0; n < model.underI.length; n++) {
            double u = model.underI[n] + 0.5, v = model.underJ[n] + 0.5, w = model.underK[n] + 0.5;
            if (dent(u, v, w, s) < 0.3) {
                put(skin(family, dark, (int) Math.floor(u * s), (int) Math.floor(v * s), (int) Math.floor(w * s)),
                        -u - 0.5, v - 0.5, w - 0.5, ~model.underFaces[n] & 63,
                        (dark ? DepthLook.BASE : 1) * DepthLook.mottle(u * s, Math.atan2(v, w) * DepthBody.RADIUS));
            }
        }
        tremor.Tremor.LOGGER.info("depth model 1:{}: {} skin cells, {} under them, {} copies", s, model.i.length,
                model.underI.length, count);
    }

    private static void put(VertexList mesh, double x, double y, double z, int hidden, double shade) {
        if (count == meshes.length) {
            int more = Math.max(1024, count * 2);
            meshes = Arrays.copyOf(meshes, more);
            xs = Arrays.copyOf(xs, more);
            ys = Arrays.copyOf(ys, more);
            zs = Arrays.copyOf(zs, more);
            shades = Arrays.copyOf(shades, more);
            hiddens = Arrays.copyOf(hiddens, more);
        }
        meshes[count] = mesh;
        xs[count] = (float) x;
        ys[count] = (float) y;
        zs[count] = (float) z;
        hiddens[count] = hidden;
        shades[count] = (float) shade;
        count++;
    }

    /** The mesh of the cell standing for the body's cell {@code (i, j, k)}, as the creature's skin picks it. */
    private static VertexList skin(int family, boolean dark, int i, int j, int k) {
        if (dark) {
            List<VertexList> kinds = scars.get(family - TremorDepthPayload.SLICK);
            int scar = kinds.isEmpty() ? -1 : DepthLook.scar(i, j, k, kinds.size());
            if (scar >= 0) {
                return kinds.get(scar);
            }
            List<VertexList> tiles = darkSkins.get(family - TremorDepthPayload.SLICK);
            return tiles.get(DepthLook.tile(i, j, k, tiles.size()));
        }
        if (family == TremorDepthPayload.FLESH) {
            return flesh.get(fleshKind(i, j, k));
        }
        return pool.get((int) (DepthLook.unit(i, j, k, 3) * pool.size()));
    }

    /** The flesh's kind at a cell, as {@link DepthRenderer}'s: patches, and the scar along seams and rings. */
    private static int fleshKind(int i, int j, int k) {
        double u = i + 0.5, theta = Math.atan2(j + 0.5, k + 0.5), s = theta * DepthBody.RADIUS;
        double seam = Math.sin(5 * theta + u / 80 + 0.3 * Math.sin(u / 13));
        double ring = Math.sin(Math.PI * u / 53 + 0.5 * Math.sin(2 * theta));
        if (Math.abs(seam) < 0.02 || Math.abs(ring) < 0.03 && DepthLook.unit(i / 9, (int) Math.floor(s / 9), 0, 4) < 0.6) {
            return 4;
        }
        double n = Math.sin(u / 23 + 1.3 * Math.sin(s / 31)) + Math.sin(s / 19 + 0.7 * Math.sin(u / 17))
                + 0.5 * Math.sin((u + s) / 9.0);
        int kind = (int) Math.floor((n + 2.5) / 5 * 4 + (DepthLook.unit(i, j, k, 5) - 0.5) * 0.6);
        return Math.max(0, Math.min(3, kind));
    }

    /**
     * How far the hide at model point {@code (u, v, w)} is pushed in by the eye's funnel, open and still, its middle
     * where the body keeps its skin smooth for the eye (model blocks; negative at its lip).
     */
    private static double dent(double u, double v, double w, double s) {
        double turn = Math.IEEEremainder(Math.atan2(v, w) - DepthBody.EYE_THETA, 2 * Math.PI) * DepthBody.RADIUS;
        double along = u * s - DepthBody.EYE_U, r = Math.hypot(along, turn), round = Math.atan2(turn, along);
        r *= 1 + 0.5 * (DepthLook.noise(1.6 * Math.cos(round), 1.6 * Math.sin(round) + 11) - 0.5);
        return DepthLook.funnelDepth(r, 1, DepthLook.THROAT_WIDE) / s;
    }

    /** The funnel's walls going black with depth (real blocks in), as the creature's. */
    private static double fade(double dent) {
        return dent < 4 ? 1 : Math.max(0, 1 - (dent - 4) / 14);
    }

    /** The lens: the creature's cubes of pure unlit black under the funnel's rim, at the model's scale. */
    private static void lens(VertexConsumer out, float lx, float ly, float lz) {
        double s = model.scale, sin = Math.sin(DepthBody.EYE_THETA), cos = Math.cos(DepthBody.EYE_THETA);
        double[] mid = DepthLook.under(DepthBody.EYE_U, DepthBody.EYE_THETA, DepthLook.LENS_UNDER);
        float grow = (float) ((1 / s - 1) / 2);
        for (double[] c : DepthLook.lens()) {
            for (int layer = 0; layer < 2; layer++) {
                double u = mid[0] + c[0], v = mid[1] + c[1] * cos - layer * sin, w = mid[2] - c[1] * sin - layer * cos;
                oil.emitShaded(out, (float) (-u / s - lx - 0.5), (float) (v / s - ly - 0.5), (float) (w / s - lz - 0.5),
                        grow, 0);
            }
        }
    }

    /**
     * The pupil: the creature's spot of pure white lying flat on the lens's face at its point nearest the camera, at
     * the model's scale, drawn added at full brightness with the fog held off it.
     */
    private static void pupil(double[] f, double[] side, float lx, float ly, float lz) {
        double s = model.scale, sin = Math.sin(DepthBody.EYE_THETA), cos = Math.cos(DepthBody.EYE_THETA);
        double[] mid = DepthLook.under(DepthBody.EYE_U, DepthBody.EYE_THETA, DepthLook.LENS_UNDER);
        // The camera from the lens's middle in the body's real blocks (the model's x runs against u).
        double tu = -lx * s - mid[0], tv = ly * s - mid[1], tw = lz * s - mid[2];
        double[] on = DepthLook.pupilOn(tu, tv * cos - tw * sin, tv * sin + tw * cos, DepthLook.PUPIL);
        double pu = mid[0] + on[0], pv = mid[1] + on[1] * cos + 0.53 * sin, pw = mid[2] - on[1] * sin + 0.53 * cos;
        double h = DepthLook.PUPIL / 2;
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(Float.MAX_VALUE / 2);
        RenderSystem.setShaderFogEnd(Float.MAX_VALUE);
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer out = TURNED.set(buffers.getBuffer(RenderType.eyes(PUPIL)), f, UP, side);
        double[][] corner = {{-h, -h, 0, 1}, {h, -h, 1, 1}, {h, h, 1, 0}, {-h, h, 0, 0}};
        for (int pass = 0; pass < 2; pass++) {
            for (int n = 0; n < 4; n++) {
                double[] c = corner[pass == 0 ? n : 3 - n];
                double u = pu + c[0], v = pv + c[1] * cos, w = pw - c[1] * sin;
                out.addVertex((float) (-u / s - lx), (float) (v / s - ly), (float) (w / s - lz), 0xFFFFFFFF, (float) c[2],
                        (float) c[3], net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,
                        LightTexture.FULL_BRIGHT, 0, 1, 0);
            }
        }
        buffers.endBatch();
        RenderSystem.setShaderFogStart(fogStart);
        RenderSystem.setShaderFogEnd(fogEnd);
    }
}
