package tremor.client.lair;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import com.mojang.blaze3d.vertex.PoseStack;
import tremor.Tremor;
import tremor.client.hollow.VeinWeb;
import tremor.client.render.DeformationRenderer;
import tremor.client.render.OilRide;
import tremor.core.depth.ShaftOil;
import tremor.core.lair.LairOil;
import tremor.core.lair.LairRules;
import tremor.core.shape.SwallowBlots;
import tremor.network.TremorShaftPayload;

/**
 * The creature's oil on the rock of the shaft this client's player climbs out by ({@link TremorShaftPayload}: the
 * Depth's cave's way out, then the one it comes up in on the wasteland's shore), as blots over the rock drawn as the
 * world lairs' are ({@link LairBlots}): the black in the oil's own moving texture, the soaked and damp tones round it
 * darkening the rock ({@link ShaftOil}). Its edges breathe: every {@link #EVERY} ticks each face's texels are told again
 * by their depth and the breath ({@link ShaftOil#breath}), with the light before the face and whether its block is there
 * (a block broken there is filled back: its oil goes with it and comes back with it). One shaft, of the level it came
 * in, worked out off the render thread once its chunks are here; drawn on the CPU each frame, being a few hundred
 * faces. Render thread but for the working out.
 */
public final class ShaftBlots {
    private static final ResourceLocation OIL = new ResourceLocation(Tremor.MODID, "block/oil_still");
    /** The faces are told again this often (ticks). */
    private static final int EVERY = 2;
    /** Drawn while the camera is this near the shaft's first cell (blocks). */
    private static final double FAR = 64;
    /** As the lairs' blots: how far off the faces, the texture's inset, the black's hair over its own edges. */
    private static final float LIFT = 0.0015f, LIFT_DISTANCE = 16, INSET = 1 / 256f, HAIR = 0.001f;
    /** The tones' strengths: the oil itself, and over the rock at two strengths ({@link LairRules}). */
    private static final float[] STRENGTH = {1, LairRules.SOAKED, LairRules.DAMP};

    /** A face as told last: its rectangles {u0, v0, u1, v1} (the black, then the soaked, then the damp), how many of each. */
    private static final class Face {
        final ShaftOil.Face oil;
        final int[] count = new int[3];
        int[] rects = new int[0];
        int light;
        boolean shown;

        Face(ShaftOil.Face oil) {
            this.oil = oil;
        }
    }

    private static TremorShaftPayload shaft;
    private static ClientLevel level;
    /** Its faces with oil on them, or null while not worked out (and the working out); the game time they were last told. */
    private static List<Face> faces;
    private static CompletableFuture<List<ShaftOil.Face>> working;
    private static long told;
    private static final float[] shade = new float[6];
    private static final int[] RUN_ROWS = new int[16];
    private static final double[] POINT = new double[3];

    private ShaftBlots() {
    }

    public static void accept(TremorShaftPayload payload) {
        shaft = payload.cells().length == 0 ? null : payload;
        level = Minecraft.getInstance().level;
        faces = null;
        working = null;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || shaft == null) {
            return;
        }
        if (mc.level != level) { // the player has left its level: the shaft is behind them
            shaft = null;
            level = null; // nor that level kept in memory
            faces = null;
            working = null;
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        if (cam.distanceToSqr(Vec3.atCenterOf(BlockPos.of(shaft.cells()[0]))) > FAR * FAR
                || faces == null && !build()) {
            return;
        }
        long now = level.getGameTime();
        if (now - told >= EVERY || now < told) {
            told = now;
            tell(now / 20.0);
        }
        draw(event, cam);
    }

    /**
     * Works out the oil on the shaft's rock once its chunks are here (a client level says it has every chunk: its
     * chunk source is asked); whether it has. Which blocks are open round it is read once into a box, the oil worked
     * out over that off the render thread.
     */
    private static boolean build() {
        if (working != null) {
            if (!working.isDone()) {
                return false;
            }
            List<ShaftOil.Face> oil = working.join();
            working = null;
            faces = new ArrayList<>(oil.size());
            oil.forEach(f -> faces.add(new Face(f)));
            told = Long.MIN_VALUE / 2; // told at once
            return true;
        }
        long[] cells = shaft.cells();
        int[] xyz = new int[3 * cells.length], lo = new int[3], hi = new int[3];
        Arrays.fill(lo, Integer.MAX_VALUE);
        Arrays.fill(hi, Integer.MIN_VALUE);
        for (int i = 0; i < cells.length; i++) {
            BlockPos p = BlockPos.of(cells[i]);
            xyz[3 * i] = p.getX();
            xyz[3 * i + 1] = p.getY();
            xyz[3 * i + 2] = p.getZ();
            for (int a = 0; a < 3; a++) { // as far as its faces and their corners' neighbours are looked at
                lo[a] = Math.min(lo[a], xyz[3 * i + a] - ShaftOil.REACH - 2);
                hi[a] = Math.max(hi[a], xyz[3 * i + a] + ShaftOil.REACH + 2);
            }
        }
        for (int cx = lo[0] >> 4; cx <= hi[0] >> 4; cx++) {
            for (int cz = lo[2] >> 4; cz <= hi[2] >> 4; cz++) {
                if (!level.getChunkSource().hasChunk(cx, cz)) {
                    return false;
                }
            }
        }
        long began = System.nanoTime();
        int sx = hi[0] - lo[0] + 1, sy = hi[1] - lo[1] + 1, sz = hi[2] - lo[2] + 1;
        boolean[] open = new boolean[sx * sy * sz];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < sx; x++) {
            for (int y = 0; y < sy; y++) {
                for (int z = 0; z < sz; z++) {
                    open[(x * sy + y) * sz + z] = !level.getBlockState(pos.set(lo[0] + x, lo[1] + y, lo[2] + z))
                            .isSolidRender(level, pos);
                }
            }
        }
        ShaftOil field = new ShaftOil(xyz, (x, y, z) -> x >= lo[0] && x <= hi[0] && y >= lo[1] && y <= hi[1]
                && z >= lo[2] && z <= hi[2] && open[((x - lo[0]) * sy + y - lo[1]) * sz + z - lo[2]]);
        long seed = shaft.seed();
        working = CompletableFuture.supplyAsync(() -> {
            List<ShaftOil.Face> oil = field.faces(seed);
            Tremor.LOGGER.info("Shaft blots: {} faces round {} cells worked out in {} ms", oil.size(), cells.length,
                    (System.nanoTime() - began) / 1_000_000);
            return oil;
        }, Util.backgroundExecutor());
        return false;
    }

    /** Tells each face again {@code t} seconds in: whether it shows, its light, its texels by their depth and breath. */
    private static void tell(double t) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int[] rows = new int[48], out = new int[4 * 256], all = new int[3 * 4 * 256];
        for (Face face : faces) {
            ShaftOil.Face f = face.oil;
            face.shown = level.getBlockState(pos.set(f.x(), f.y(), f.z())).isSolidRender(level, pos)
                    && !level.getBlockState(pos.move(Direction.from3DDataValue(f.side()))).isSolidRender(level, pos);
            if (!face.shown) {
                continue;
            }
            face.light = LevelRenderer.getLightColor(level, pos);
            Arrays.fill(rows, 0);
            for (int i = 0; i < 256; i++) {
                int tone = LairOil.tone(f.depth()[i] + ShaftOil.breath(t, f.phase()[i]));
                if (tone >= 0) {
                    rows[16 * tone + (i >> 4)] |= 1 << (i & 15);
                }
            }
            int n = 0;
            for (int k = 0; k < 3; k++) {
                face.count[k] = SwallowBlots.rects(rows, 16 * k, out);
                System.arraycopy(out, 0, all, n, 4 * face.count[k]);
                n += 4 * face.count[k];
            }
            face.rects = Arrays.copyOf(all, n);
        }
    }

    /** The faces shown: the black in the state the solid blocks are drawn in, then the wet tones darkening the rock. */
    private static void draw(RenderLevelStageEvent event, Vec3 cam) {
        TextureAtlasSprite oil = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(OIL);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
        PoseStack stack = RenderSystem.getModelViewStack();
        stack.pushPose();
        stack.last().pose().set(event.getPoseStack().last().pose());
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -2f); // over the rock it lies on, as the lairs' blots
        for (int pass = 0; pass < 2; pass++) {
            RenderType type = pass == 0 ? RenderType.solid() : LairType.darkening();
            VertexConsumer out = LairType.into(buffers, type);
            for (Face face : faces) {
                if (!face.shown) {
                    continue;
                }
                double ox = face.oil.x() - cam.x, oy = face.oil.y() - cam.y, oz = face.oil.z() - cam.z;
                float off = LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / LIFT_DISTANCE);
                // On the copy of its block where the ground is lifted, with the runs down the sides it bares.
                DeformationRenderer.Copy copy = OilRide.copy(face.oil.x(), face.oil.y(), face.oil.z());
                for (int t = 0, at = 0; t < 3; t++) {
                    if ((pass == 0) == (t == 0) && copy != null && face.count[t] > 0) {
                        Arrays.fill(RUN_ROWS, 0);
                        OilRide.rows(face.rects, at, face.count[t], RUN_ROWS, 0);
                        OilRide.runs(out, null, RUN_ROWS, 0, face.oil.x(), face.oil.y(), face.oil.z(), face.oil.side(),
                                copy, ox, oy, oz, off, Math.round(255 * STRENGTH[t]), oil, face.light);
                    }
                    for (int r = 0; r < face.count[t]; r++, at += 4) {
                        if ((pass == 0) == (t == 0)) {
                            quad(out, face, ox, oy, oz, at, off, STRENGTH[t], t == 0, oil, copy);
                        }
                    }
                }
            }
            buffers.endBatch(type);
        }
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        stack.popPose();
        RenderSystem.applyModelViewMatrix();
    }

    /**
     * The texels {@code rects[i]..rects[i + 3]} of {@code face} on its block at (ox, oy, oz) from the camera, {@code off}
     * off the face, in the oil's texture where they lie, covering the rock by {@code strength}: past an outer edge of the
     * block by twice the lift and the black a hair over its other edges, as the lairs' blots ({@link LairBlots}), so no
     * line of the bare block shows along an edge; on the {@code copy} of its block if the ground is lifted (null: on the
     * block), moved and grown as the copy is.
     */
    private static void quad(VertexConsumer out, Face face, double ox, double oy, double oz, int i, float off,
                             float strength, boolean black, TextureAtlasSprite sprite, DeformationRenderer.Copy copy) {
        int side = face.oil.side(), round = face.oil.round();
        int[] r = face.rects, o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = VeinWeb.DX[side], ny = VeinWeb.DY[side], nz = VeinWeb.DZ[side];
        int g = Math.min(255, Math.round(255 * shade[side]));
        int colour = Math.round(255 * strength) << 24 | g << 16 | g << 8 | g;
        float hair = black ? HAIR : 0;
        float u0 = r[i] == 0 && (round & 1) != 0 ? -2 * off : r[i] / 16f - hair;
        float u1 = r[i + 2] == 16 && (round & 2) != 0 ? 1 + 2 * off : r[i + 2] / 16f + hair;
        float v0 = r[i + 1] == 0 && (round & 4) != 0 ? -2 * off : r[i + 1] / 16f - hair;
        float v1 = r[i + 3] == 16 && (round & 8) != 0 ? 1 + 2 * off : r[i + 3] / 16f + hair;
        for (int j = 0; j < 4; j++) {
            float u = j == 1 || j == 2 ? u1 : u0, v = j >= 2 ? v1 : v0;
            float lx = o[0] + a[0] * u + b[0] * v, ly = o[1] + a[1] * u + b[1] * v, lz = o[2] + a[2] * u + b[2] * v;
            POINT[0] = ox + lx + nx * off;
            POINT[1] = oy + ly + ny * off;
            POINT[2] = oz + lz + nz * off;
            if (copy != null) {
                OilRide.place(copy, ox, oy, oz, lx, ly, lz, nx, ny, nz, off, POINT);
            }
            put(out, (float) POINT[0], (float) POINT[1], (float) POINT[2], colour,
                    sprite.getU(Mth.clamp(u, INSET, 1 - INSET) * 16), sprite.getV((1 - Mth.clamp(v, INSET, 1 - INSET)) * 16),
                    OverlayTexture.NO_OVERLAY, face.light, nx, ny, nz);
        }
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }
}
