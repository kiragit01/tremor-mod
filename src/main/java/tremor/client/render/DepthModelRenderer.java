package tremor.client.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import tremor.client.depth.DepthClient;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthForm;
import tremor.core.depth.DepthLook;
import tremor.core.depth.DepthMaw;
import tremor.core.depth.DepthModel;
import tremor.network.TremorDepthModelPayload;
import tremor.network.TremorDepthPayload;

/**
 * Draws the Depth's creature as a model to look at whole ({@code /tremor depth model}, {@link DepthModel}), in one
 * of its forms ({@link DepthForm}): its skin's copies laid out once by the creature's own rules ({@link DepthRenderer}:
 * each block on the smooth surface along its own axis, its column reaching under its lowest neighbour, the layer under
 * the skin so no slit shows through, the skin's tiles, scars and slow darkening, what else the form is made of), at
 * full light wherever it is, nothing of the dark darkening it; the maw carved into the form, darker down its throat;
 * the eye's funnel dented into the flank at the form's eye, the black lens in it and the white pupil on it at the point
 * nearest the camera, at the model's scale; and the form's loose pieces (teeth, the frayed tail, a lure...) as blocks
 * of their real size. It does not breathe and its eye does not follow; the eaten skin keeps its blocks. In the Depth's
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
    /** The flesh of the mountain's belly: the flesh blocks a good deal darker. */
    private static final double DARK_FLESH = 0.55;

    private static TremorDepthModelPayload shown;
    /** The scene time the model began to glide from where it was put (NaN: at the next frame). */
    private static double swimFrom = Double.NaN;
    private static ClientLevel shownIn;
    private static double requested = Double.NaN;
    private static int requestedForm = -1;
    private static boolean requestedPlates;
    private static CompletableFuture<DepthModel> building;
    private static DepthModel model;
    /** The copies laid out: mesh, corner (model-local, x against u), faces left out, shade; and what for. */
    private static VertexList[] meshes = new VertexList[0];
    private static float[] xs = {}, ys = {}, zs = {}, shades = {};
    private static int[] hiddens = {};
    private static int count;
    /** The pieces laid out: mesh, middle (model-local), side (model blocks). */
    private static final List<Object[]> pieces = new ArrayList<>();
    /** A living form's skin cells: each one's mesh, shade and funnel dent, its lattice neighbours, its move now. */
    private static VertexList[] cellMesh = new VertexList[0];
    private static float[] cellDim = {};
    private static double[] cellDent = {}, disp = {};
    private static int[] neighbours = {};
    private static int family;
    private static boolean dark;
    private static DepthModel laidFor;
    private static int laidSkin = -1;
    private static ClientLevel laidIn;
    /** The eye: its middle (real u, v, w) and its frame there (along the body, across, out). */
    private static double[] eyeAt, eyeA, eyeB, eyeN;
    /** The skins' and blocks' meshes, baked once per level at full light. */
    private static ClientLevel bakedFor;
    /** The models' bake the meshes were made after ({@link DepthClient#bakes}). */
    private static int bakedAt;
    private static List<VertexList> flesh, pool, teeth;
    private static List<List<VertexList>> darkSkins, scars;
    private static final Map<Integer, VertexList> blocks = new HashMap<>();
    private static VertexList oil;
    /** The maw's plates: each cell's mesh and shade; whether the maw is opening, since when, and how open each was. */
    private static VertexList[] plateMesh = new VertexList[0];
    private static float[] plateDim = {};
    private static boolean mawOpen;
    private static double mawSince;
    private static double[] mawFrom = {};
    /** The bed a plate lies on, bared as it goes: dark, as the throat's rim. */
    private static final double BED = 0.45;
    /** A plate's cells along a seam, shut: a little darker, so the seams show where it will part. */
    private static final double SEAM = 0.62;
    /** Each baked mesh's block's texture, for the levels of detail at full size ({@link DepthModelLod}). */
    private static final Map<VertexList, net.minecraft.client.renderer.texture.TextureAtlasSprite> SPRITES =
            new HashMap<>();
    private static final ProbeLevel PROBE = new ProbeLevel();
    private static final Turned TURNED = new Turned();

    private DepthModelRenderer() {
    }

    public static void accept(TremorDepthModelPayload payload) {
        shown = payload.on() ? payload : null;
        swimFrom = Double.NaN;
        shownIn = Minecraft.getInstance().level;
        if (shown != null && !DepthModelLod.wanted(shown.scale()) && (shown.scale() != requested || shown.form() != requestedForm
                || (shown.maw() >= 2) != requestedPlates)) {
            // Worked out away from the render thread (a tenth of a second at 1:8); until then nothing shows.
            double scale = requested = shown.scale();
            int form = requestedForm = shown.form();
            boolean plates = requestedPlates = shown.maw() >= 2;
            building = CompletableFuture.supplyAsync(() -> new DepthModel(DepthForm.of(form), scale, plates));
        }
    }

    /** In the Depth's water, the fog only well past the model: the water clear round it. */
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (shown == null || Minecraft.getInstance().level != shownIn || !DepthClient.here()
                || event.getCamera().getFluidInCamera() != FogType.WATER) {
            return;
        }
        double[] b = DepthForm.of(shown.form()).bounds();
        float far = (float) (3 * (b[1] - b[0]) / shown.scale());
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
        if (level == null || level != shownIn) {
            return;
        }
        boolean lod = DepthModelLod.wanted(shown.scale());
        long start = System.nanoTime();
        if (lod) {
            bake(level);
            family = TremorDepthPayload.family(shown.skin());
            dark = family >= TremorDepthPayload.SLICK && family < TremorDepthPayload.SLICK + darkSkins.size();
            if ((model = DepthModelLod.base(shown.scale(), shown.form(), family, shown.maw() >= 2)) == null) {
                return;
            }
            if (laidFor != model) {
                laidFor = model;
                eyeFrame(model.form);
                mawFrom = new double[0];
            }
        } else {
            if (building == null || (model = building.getNow(null)) == null) {
                return;
            }
            bake(level);
            lay(level);
        }
        // The model's axes in the world: its head (-u) to the left of one looking into its eye, its side (+w) away
        // from the eye; its local origin (u = 0 on its axis) the middle of its length's distance from its middle.
        Direction eye = Direction.from2DDataValue(shown.facing());
        double[] f = {eye.getClockWise().getStepX(), 0, eye.getClockWise().getStepZ()};
        double[] side = {-eye.getStepX(), 0, -eye.getStepZ()};
        double[] b = model.form.bounds();
        double mid = (b[0] + b[1]) / 2 / shown.scale();
        Vec3 cam = event.getCamera().getPosition();
        double dx = cam.x - shown.x() - mid * f[0], dy = cam.y - shown.y(), dz = cam.z - shown.z() - mid * f[2];
        // The scene's own time: still while the game's ticks are frozen (a film steps them a frame at a time).
        double t = (level.getGameTime() + (level.tickRateManager().runsNormally()
                ? event.getPartialTick().getGameTimeDeltaPartialTick(false) : 0)) / 20.0;
        if (Double.isNaN(swimFrom)) {
            swimFrom = t;
        }
        // Gliding head first (its head lies toward +f): the camera falls back along it as far as it has gone.
        double swum = shown.swim() * (t - swimFrom);
        float lx = (float) (dx * f[0] + dz * f[2] - swum), ly = (float) dy, lz = (float) (dx * side[0] + dz * side[2]);
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer out = TURNED.set(buffers.getBuffer(RenderType.solid()), f, UP, side);
        int vertices = 0, drawn = lod ? 0 : count;
        for (int n = 0; n < count && !lod; n++) {
            vertices += meshes[n].emitCorners(out, xs[n] - lx, ys[n] - ly, zs[n] - lz, hiddens[n], FULL, shades[n]);
        }
        if (lod) {
            org.joml.Vector3f look = event.getCamera().getLookVector();
            double[] localLook = {look.x() * f[0] + look.z() * f[2], look.y(), look.x() * side[0] + look.z() * side[2]};
            buffers.endBatch(RenderType.solid());
            int[] made = DepthModelLod.draw(buffers, TURNED, f, side, lx, ly, lz, localLook, t, model.form,
                    model.form.living() ? model.form.pieces(t) : model.form.pieces(), 200 - shown.y(),
                    model.maw != null ? mawOffsets(model.maw, t) : null, swum, shown.swim() > 0);
            drawn += made[0];
            vertices += made[1];
            pieces.clear();
            out = TURNED.set(buffers.getBuffer(RenderType.solid()), f, UP, side);
        } else if (model.form.living()) {
            int[] made = livingSkin(out, t, lx, ly, lz);
            drawn += made[0];
            vertices += made[1];
            placePieces(model.form.pieces(t));
        }
        if (model.maw != null && !lod) {
            int[] made = plates(out, t, lx, ly, lz);
            drawn += made[0];
            vertices += made[1];
        }
        if (model.maw != null && (shown.maw() >> 1) == 2) {
            vertices += whirl(out, t, lx, ly, lz);
        }
        if (!lod) {
            // At full size the eye's black disc is left out until the eye is redone.
            lens(out, lx, ly, lz);
        }
        buffers.endBatch(RenderType.solid());
        out = TURNED.set(buffers.getBuffer(RenderType.cutout()), f, UP, side);
        for (Object[] p : pieces) {
            VertexList mesh = (VertexList) p[0];
            float size = (float) (double) p[4];
            mesh.emitShaded(out, (float) (double) p[1] - lx - 0.5f, (float) (double) p[2] - ly - 0.5f,
                    (float) (double) p[3] - lz - 0.5f, (size - 1) / 2, 1);
            vertices += mesh.size();
        }
        buffers.endBatch(RenderType.cutout());
        if (!lod) {
            pupil(f, side, lx, ly, lz);
        }
        RenderStats.record(System.nanoTime() - start, drawn + pieces.size(), vertices);
    }

    /** One block's model in all its layers, baked at full light in an empty world (as the copies of the ground). */
    private static VertexList bakeAll(ClientLevel level, BlockState state) {
        VertexList mesh = new VertexList();
        BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
        BakedModel baked = dispatcher.getBlockModel(state);
        RandomSource random = RandomSource.create(state.getSeed(BlockPos.ZERO));
        PROBE.set(level, 15, 15);
        ModelData data = baked.getModelData(PROBE, BlockPos.ZERO, state, ModelData.EMPTY);
        for (RenderType type : baked.getRenderTypes(state, random, data)) {
            dispatcher.renderBatched(state, BlockPos.ZERO, PROBE, new PoseStack(), mesh, false, random, data, type);
        }
        PROBE.set(null, 0, 0);
        SPRITES.put(mesh, dispatcher.getBlockModelShaper().getParticleIcon(state));
        return mesh;
    }

    /** The skins' meshes, as {@link DepthRenderer} bakes them, and the blocks the forms are made of. */
    private static void bake(ClientLevel level) {
        if (bakedFor == level && bakedAt == DepthClient.bakes()) {
            return;
        }
        if (bakedFor != null) {
            DepthModelLod.forget(); // its tiles are worked out from these meshes' textures
        }
        bakedFor = level;
        bakedAt = DepthClient.bakes();
        SPRITES.clear();
        flesh = new ArrayList<>();
        for (var block : tremor.block.TremorBlocks.DEPTH_FLESH) {
            flesh.add(bakeAll(level, block.get().defaultBlockState()));
        }
        darkSkins = new ArrayList<>();
        for (var tiles : tremor.block.TremorBlocks.DEPTH_SKINS) {
            List<VertexList> kinds = new ArrayList<>();
            for (var block : tiles) {
                kinds.add(bakeAll(level, block.get().defaultBlockState()));
            }
            darkSkins.add(kinds);
        }
        scars = new ArrayList<>();
        for (Block[] kinds : new Block[][]{{}, {Blocks.BASALT, Blocks.DEEPSLATE}, {Blocks.BLACKSTONE, Blocks.MUD}, {}}) {
            List<VertexList> meshes = new ArrayList<>();
            for (Block block : kinds) {
                meshes.add(bakeAll(level, block.defaultBlockState()));
            }
            scars.add(meshes);
        }
        teeth = new ArrayList<>();
        for (Block block : new Block[]{Blocks.BONE_BLOCK, Blocks.CALCITE, Blocks.QUARTZ_BLOCK, Blocks.SMOOTH_QUARTZ,
                Blocks.DIORITE}) {
            teeth.add(bakeAll(level, block.defaultBlockState()));
        }
        blocks.clear();
        Object[][] table = {{DepthForm.STONE, Blocks.STONE}, {DepthForm.DIRT, Blocks.DIRT},
                {DepthForm.COARSE_DIRT, Blocks.COARSE_DIRT}, {DepthForm.PODZOL, Blocks.PODZOL},
                {DepthForm.MOSS, Blocks.MOSS_BLOCK}, {DepthForm.GRAVEL, Blocks.GRAVEL}, {DepthForm.COAL, Blocks.COAL_ORE},
                {DepthForm.IRON, Blocks.IRON_ORE}, {DepthForm.COPPER, Blocks.COPPER_ORE},
                {DepthForm.ANDESITE, Blocks.ANDESITE}, {DepthForm.TUFF, Blocks.TUFF}, {DepthForm.LOG, Blocks.DARK_OAK_LOG},
                {DepthForm.CHAIN, Blocks.CHAIN}, {DepthForm.ROOTED_DIRT, Blocks.ROOTED_DIRT}};
        for (Object[] row : table) {
            blocks.put((Integer) row[0], bakeAll(level, ((Block) row[1]).defaultBlockState()));
        }
        blocks.put(DepthForm.LANTERN, bakeAll(level, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true)));
        pool = DeformationRenderer.chaosPool(level);
        oil = bakeAll(level, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
    }

    /**
     * Lays out every copy of the model's skin once for its form, scale and skin, as {@link DepthRenderer} draws the
     * creature's each frame (without the breath): the look of each cell is the form's at the real place it stands for;
     * and its pieces.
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
        DepthForm form = model.form;
        eyeFrame(form);
        dark = family >= TremorDepthPayload.SLICK && family < TremorDepthPayload.SLICK + darkSkins.size();
        DepthModelRenderer.family = family;
        int cells = model.i.length;
        cellMesh = new VertexList[cells];
        cellDim = new float[cells];
        cellDent = new double[cells];
        neighbours = new int[cells * 6];
        for (int n = 0; n < cells; n++) {
            double u = model.i[n] + 0.5, v = model.j[n] + 0.5, w = model.k[n] + 0.5;
            int material = form.material(u * s, v * s, w * s);
            cellMesh[n] = mesh(material, family, dark, (int) Math.floor(u * s), (int) Math.floor(v * s),
                    (int) Math.floor(w * s));
            cellDim[n] = (float) (look(material, dark, u * s, v, w) * form.shade(u * s, v * s, w * s)
                    * (model.bed[n] ? BED : 1));
            cellDent[n] = dent(u, v, w, s);
            for (int d = 0; d < 6; d++) {
                neighbours[n * 6 + d] = model.skinAt(model.i[n] + STEP[d][0], model.j[n] + STEP[d][1],
                        model.k[n] + STEP[d][2]);
            }
        }
        for (int n = 0; n < cells && !form.living(); n++) {
            double u = model.i[n] + 0.5, v = model.j[n] + 0.5, w = model.k[n] + 0.5;
            int ri = (int) Math.floor(u * s), rj = (int) Math.floor(v * s), rk = (int) Math.floor(w * s);
            int material = form.material(u * s, v * s, w * s);
            double dim = cellDim[n];
            double dent = cellDent[n];
            int sm = model.smooth[n], face = DepthBody.face(sm);
            int[] e = STEP[face];
            if (!DepthBody.drawn(sm)) {
                // Covered along its own axis: kept where it is (moved in with the funnel), its open faces only.
                put(mesh(material, family, dark, ri, rj, rk), -u - 0.5 + e[0] * dent, v - 0.5 - e[1] * dent,
                        w - 0.5 - e[2] * dent, ~model.open[n] & 63, dim);
                continue;
            }
            double move = DepthBody.shift(sm) - dent;
            int hidden = Math.abs(dent) > 0.02 ? 1 << (face ^ 1) : DepthBody.hidden(sm);
            double ox = -u - 0.5 - e[0] * move, oy = v - 0.5 + e[1] * move, oz = w - 0.5 + e[2] * move;
            put(mesh(material, family, dark, ri, rj, rk), ox, oy, oz, hidden, dim * fade(dent * s));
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
                    put(mesh(material, family, dark, ri, rj, rk + 31 * m), ox + e[0] * m, oy - e[1] * m, oz - e[2] * m,
                            below, dim * (dent != 0 ? fade((dent + m) * s) : 1));
                }
            }
        }
        // The layer under the skin, as the creature has it near the camera (the model is seen from everywhere at
        // once): what a slit between the skin's blocks shows is its own skin a block in, never the far side or the
        // sky; none where the hide caves in.
        for (int n = 0; n < model.underI.length; n++) {
            double u = model.underI[n] + 0.5, v = model.underJ[n] + 0.5, w = model.underK[n] + 0.5;
            if (dent(u, v, w, s) < 0.3) {
                int material = form.material(u * s, v * s, w * s);
                put(mesh(material, family, dark, (int) Math.floor(u * s), (int) Math.floor(v * s), (int) Math.floor(w * s)),
                        -u - 0.5, v - 0.5, w - 0.5, ~model.underFaces[n] & 63,
                        look(material, dark, u * s, v, w) * form.shade(u * s, v * s, w * s));
            }
        }
        int plates = model.plateI.length;
        plateMesh = new VertexList[plates];
        plateDim = new float[plates];
        mawFrom = new double[0];
        for (int n = 0; n < plates; n++) {
            double u = model.plateI[n] + 0.5, v = model.plateJ[n] + 0.5, w = model.plateK[n] + 0.5;
            int material = form.material(u * s, v * s, w * s);
            plateMesh[n] = mesh(material, family, dark, (int) Math.floor(u * s), (int) Math.floor(v * s),
                    (int) Math.floor(w * s));
            plateDim[n] = (float) (look(material, dark, u * s, v, w) * (model.plateSeam[n] ? SEAM : 1));
        }
        placePieces(form.pieces());
        tremor.Tremor.LOGGER.info("depth model {} 1:{}: {} skin cells, {} under them, {} copies, {} pieces",
                DepthForm.NAMES[shown.form()], s, model.i.length, model.underI.length, count, pieces.size());
    }

    /** The eye's middle and its frame there: along the body as near as the surface lets it, across, and out. */
    private static void eyeFrame(DepthForm form) {
        eyeAt = form.eye();
        eyeN = DepthForm.normal(form::outside, eyeAt[0], eyeAt[1], eyeAt[2]);
        eyeA = new double[]{1 - eyeN[0] * eyeN[0], -eyeN[0] * eyeN[1], -eyeN[0] * eyeN[2]};
        double al = Math.sqrt(eyeA[0] * eyeA[0] + eyeA[1] * eyeA[1] + eyeA[2] * eyeA[2]);
        eyeA = new double[]{eyeA[0] / al, eyeA[1] / al, eyeA[2] / al};
        eyeB = new double[]{eyeN[1] * eyeA[2] - eyeN[2] * eyeA[1], eyeN[2] * eyeA[0] - eyeN[0] * eyeA[2],
                eyeN[0] * eyeA[1] - eyeN[1] * eyeA[0]};
    }

    /** The mesh of a cell made of {@code material} standing for the body's cell {@code (i, j, k)}, in the skin shown. */
    static VertexList cellMesh(int material, int i, int j, int k) {
        return mesh(material, family, dark, i, j, k);
    }

    /** A tooth's pale block by its number. */
    static VertexList toothMesh(int seed) {
        return teeth.get((int) (DepthLook.unit(seed, 0, 0, 9) * teeth.size()));
    }

    /** The texture of the block a baked mesh is of (stone for one this renderer did not bake). */
    static net.minecraft.client.renderer.texture.TextureAtlasSprite sprite(VertexList mesh) {
        var sprite = SPRITES.get(mesh);
        return sprite != null ? sprite : Minecraft.getInstance().getBlockRenderer().getBlockModelShaper()
                .getParticleIcon(Blocks.STONE.defaultBlockState());
    }

    /** {@link #look(int, boolean, double, double, double)} in the skin shown. */
    static double look(int material, double u, double v, double w) {
        return look(material, dark, u, v, w);
    }

    /** The pieces as blocks of their real size: each piece's mesh by its material (a tooth's of the pale blocks). */
    private static void placePieces(List<double[]> list) {
        pieces.clear();
        double s = model.scale;
        int seed = 0;
        for (double[] p : list) {
            int material = (int) p[4];
            if (material == DepthForm.TOOTH && model.maw != null) {
                continue; // the plates are the maw: no teeth
            }
            VertexList mesh = material == DepthForm.TOOTH ? teeth.get((int) (DepthLook.unit(seed, 0, 0, 9) * teeth.size()))
                    : mesh(material, family, dark, seed, 7, 11);
            pieces.add(new Object[]{mesh, -p[0] / s, p[1] / s, p[2] / s, p[3] / s});
            seed++;
        }
    }

    /**
     * A living form's skin this frame, as {@link DepthRenderer} moves the creature's with its breath and its funnel:
     * each block along its own axis by the form's move here and now; where it stands higher than a neighbour beside
     * it, all its sides drawn and its column reaching down under that neighbour's face (and one more), so an outgrowth
     * rises out of the skin as a stack of blocks and nothing ever comes or goes but under a neighbour's face. Returns the
     * copies and vertices drawn.
     */
    private static int[] livingSkin(VertexConsumer out, double t, float lx, float ly, float lz) {
        double s = model.scale;
        DepthForm form = model.form;
        int cells = model.i.length, copies = 0, vertices = 0;
        if (disp.length < cells) {
            disp = new double[cells];
        }
        for (int n = 0; n < cells; n++) {
            disp[n] = form.move((model.i[n] + 0.5) * s, (model.j[n] + 0.5) * s, (model.k[n] + 0.5) * s, t) / s;
        }
        for (int n = 0; n < cells; n++) {
            double u = model.i[n] + 0.5, v = model.j[n] + 0.5, w = model.k[n] + 0.5, d = disp[n], dent = cellDent[n];
            int sm = model.smooth[n], face = DepthBody.face(sm);
            int[] e = STEP[face];
            VertexList mesh = cellMesh[n];
            if (!DepthBody.drawn(sm)) {
                double move = d - dent;
                vertices += mesh.emitLit(out, (float) (-u - 0.5 - e[0] * move - lx), (float) (v - 0.5 + e[1] * move - ly),
                        (float) (w - 0.5 + e[2] * move - lz), ~model.open[n] & 63, LightTexture.FULL_BRIGHT, cellDim[n]);
                copies++;
                continue;
            }
            double lowest = d;
            for (int a = 0; a < 6; a++) {
                int m = neighbours[n * 6 + a];
                if (a >> 1 != face >> 1 && m >= 0) {
                    lowest = Math.min(lowest, disp[m]);
                }
            }
            double rise = d - lowest, move = DepthBody.shift(sm) + d - dent;
            int hidden = rise > 0.02 || Math.abs(dent) > 0.02 ? 1 << (face ^ 1) : DepthBody.hidden(sm);
            double ox = -u - 0.5 - e[0] * move, oy = v - 0.5 + e[1] * move, oz = w - 0.5 + e[2] * move;
            float dim = (float) (cellDim[n] * fade(dent * s));
            vertices += mesh.emitLit(out, (float) (ox - lx), (float) (oy - ly), (float) (oz - lz), hidden,
                    LightTexture.FULL_BRIGHT, dim);
            copies++;
            int sides = DepthBody.lowerSides(sm);
            double drop = DepthBody.drop(sm) + 0.15 + Math.max(0, rise);
            if (dent != 0) {
                double deepest = dent;
                for (int[] a : STEP) {
                    if (a[0] * e[0] + a[1] * e[1] + a[2] * e[2] == 0) {
                        deepest = Math.max(deepest, dent(u + a[0], v + a[1], w + a[2], s));
                    }
                }
                drop += deepest - dent;
            }
            if (dent != 0 || rise > 0.02) {
                sides = 63 & ~(3 << (face & ~1));
            }
            if (sides == 0) {
                continue;
            }
            int below = 63 & ~sides;
            for (int m = 1; m <= (int) Math.ceil(drop)
                    && model.inside(model.i[n] - e[0] * m, model.j[n] - e[1] * m, model.k[n] - e[2] * m); m++) {
                vertices += mesh.emitLit(out, (float) (ox + e[0] * m - lx), (float) (oy - e[1] * m - ly),
                        (float) (oz - e[2] * m - lz), below, LightTexture.FULL_BRIGHT, dent != 0 ? (float) (dim * fade((dent + m) * s)) : dim);
                copies++;
            }
        }
        return new int[]{copies, vertices};
    }

    /**
     * The maw's plates this frame: each plate's cells as one rigid lump of blocks, gone from its shut place as far as
     * it has opened by now ({@link DepthMaw}), the faces it shares with its own plate left out. Returns the copies and
     * vertices drawn.
     */
    private static int[] plates(VertexConsumer out, double t, float lx, float ly, float lz) {
        double s = model.scale;
        double[][] off = mawOffsets(model.maw, t);
        int vertices = 0;
        for (int n = 0; n < plateMesh.length; n++) {
            double[] o = off[model.plateOf[n]];
            vertices += plateMesh[n].emitLit(out, (float) (-model.plateI[n] - 1 - o[0] / s - lx),
                    (float) (model.plateJ[n] + o[1] / s - ly), (float) (model.plateK[n] + o[2] / s - lz),
                    model.plateHidden[n], LightTexture.FULL_BRIGHT, plateDim[n]);
        }
        return new int[]{plateMesh.length, vertices};
    }

    /** How far each plate has gone from its shut place at {@code t} (real blocks), keeping track of open and shut. */
    private static double[][] mawOffsets(DepthMaw maw, double t) {
        boolean opening = (shown.maw() & 1) != 0;
        if (mawFrom.length != maw.count) {
            // Freshly laid: as it was told, at once (nobody saw it shut or open before).
            mawFrom = new double[maw.count];
            Arrays.fill(mawFrom, opening ? 1 : 0);
            mawOpen = opening;
            mawSince = t;
        }
        if (opening != mawOpen) {
            for (int k = 0; k < maw.count; k++) {
                mawFrom[k] = maw.amount(k, mawOpen, t - mawSince, mawFrom[k]);
            }
            mawOpen = opening;
            mawSince = t;
        }
        double[][] off = new double[maw.count][];
        mawAmount = 0;
        for (int k = 0; k < maw.count; k++) {
            double a = maw.amount(k, mawOpen, t - mawSince, mawFrom[k]);
            off[k] = maw.offset(k, a, t);
            mawAmount += a / maw.count;
        }
        return off;
    }

    /** How far the maw's plates are open on the whole, 0 to 1, as last worked out. */
    private static double mawAmount;
    /** The whirl's blocks: how many for a maw of the chase's (12 round), and the world's blocks among the hide's. */
    private static final int WHIRL = 260;
    private static final Block[] EATEN = {Blocks.STONE, Blocks.DIRT, Blocks.COBBLESTONE, Blocks.GRAVEL,
            Blocks.DEEPSLATE, Blocks.MOSS_BLOCK, Blocks.OAK_LOG, Blocks.COAL_ORE, Blocks.SAND, Blocks.ANDESITE,
            Blocks.COARSE_DIRT, Blocks.TUFF};

    /**
     * The whirl in the maw ({@code maw whirl}), as the chase's maelstrom: once the plates part, blocks of the head's
     * own hide and of the eaten world among them come off the throat's rim and spiral inward and down into the black,
     * round quicker the nearer the middle, shrinking and darkening until they are lost there. Each block's every pass
     * is hashed anew (where it comes off, how far out, how often round, its size, which block), each tumbles on axes
     * of its own that wander, so nothing of it repeats. Drawn on the block atlas, at the model's scale.
     */
    private static int whirl(VertexConsumer out, double t, float lx, float ly, float lz) {
        double open = mawAmount;
        if (open <= 0.01) {
            return 0;
        }
        double[] m = model.form.maw();
        double s = shown.scale(), radius = m[3], deep = m[4];
        int count = (int) Math.min(1600, WHIRL * Math.pow(radius / 12, 2));
        double grow = Math.max(1, 0.5 * s);
        var shaper = Minecraft.getInstance().getBlockRenderer().getBlockModelShaper();
        int vertices = 0;
        for (int n = 0; n < count; n++) {
            double f = t * (0.08 + 0.07 * DepthLook.unit(n, 0, 0, 40)) + DepthLook.unit(n, 0, 0, 41);
            int pass = (int) Math.floor(f), h = n * 1009 + pass;
            double life = f - pass;
            double theta0 = 2 * Math.PI * DepthLook.unit(h, 1, 0, 42);
            double r0 = radius * (0.75 + 0.3 * DepthLook.unit(h, 1, 0, 43));
            double turns = (0.9 + 1.3 * DepthLook.unit(h, 1, 0, 44)) * 2 * Math.PI;
            double theta = theta0 + turns * (0.3 * life + 0.7 * life * life * life);
            double r = r0 * (1 - Math.pow(life, 1.3)) * (1 - 0.7 * life) + radius * 0.06
                    + radius * 0.05 * (DepthLook.noise3(t * 0.7, h, 3, 45) - 0.5) * (1 - life);
            double u = m[0] + 2 + deep * 0.9 * Math.pow(life, 1.7);
            double size = (0.55 + 0.9 * DepthLook.unit(h, 1, 0, 46)) * grow
                    * smoothStep(life / 0.12) * smoothStep((1 - life) / 0.3) * open;
            if (size < 0.02) {
                continue;
            }
            net.minecraft.client.renderer.texture.TextureAtlasSprite sprite = DepthLook.unit(h, 1, 0, 47) < 0.55
                    ? sprite(cellMesh(DepthForm.SKIN, n, pass, 950))
                    : shaper.getParticleIcon(EATEN[(int) (DepthLook.unit(h, 1, 0, 48) * EATEN.length)].defaultBlockState());
            double x = -u / s, y = (m[1] + r * Math.sin(theta)) / s, z = (m[2] + r * Math.cos(theta)) / s;
            // Tumbling: two turns on axes of its own, each angle wandering by smooth noise, never a steady spin.
            double a = t * (0.6 + 1.2 * DepthLook.unit(n, 2, 0, 49)) + 3 * DepthLook.noise3(t * 0.3, n, 7, 50);
            double b = t * (0.4 + 1.0 * DepthLook.unit(n, 3, 0, 51)) + 3 * DepthLook.noise3(t * 0.25, n, 8, 52);
            double shade = Math.pow(1 - life, 1.4);
            vertices += tumbled(out, sprite, x - lx, y - ly, z - lz, size / s / 2, a, b, n, (float) shade);
        }
        return vertices;
    }

    private static double smoothStep(double x) {
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }

    /** A cube of half side {@code h} round {@code (x, y, z)}, turned by {@code a} and {@code b} on axes of its own. */
    private static int tumbled(VertexConsumer out, net.minecraft.client.renderer.texture.TextureAtlasSprite sprite,
                               double x, double y, double z, double h, double a, double b, int seed, float shade) {
        double ax = DepthLook.unit(seed, 4, 0, 53) - 0.5, ay = DepthLook.unit(seed, 5, 0, 54) - 0.5 + 0.8,
                az = DepthLook.unit(seed, 6, 0, 55) - 0.5;
        double l = Math.sqrt(ax * ax + ay * ay + az * az);
        double[][] r = mul(rotation(ax / l, ay / l, az / l, a), rotation(1, 0, 0, b));
        int grey = Math.max(0, Math.min(255, (int) (255 * shade)));
        int[][] faces = {{0, 1, 5, 4}, {2, 6, 7, 3}, {0, 4, 6, 2}, {1, 3, 7, 5}, {4, 5, 7, 6}, {0, 2, 3, 1}};
        float[] faceShade = {0.5f, 1, 0.6f, 0.6f, 0.8f, 0.8f};
        double[][] c = new double[8][];
        for (int k = 0; k < 8; k++) {
            double px = (k & 1) == 0 ? -h : h, py = (k & 2) == 0 ? -h : h, pz = (k & 4) == 0 ? -h : h;
            c[k] = new double[]{x + r[0][0] * px + r[0][1] * py + r[0][2] * pz, y + r[1][0] * px + r[1][1] * py
                    + r[1][2] * pz, z + r[2][0] * px + r[2][1] * py + r[2][2] * pz};
        }
        float[][] uv = {{sprite.getU0(), sprite.getV1()}, {sprite.getU1(), sprite.getV1()},
                {sprite.getU1(), sprite.getV0()}, {sprite.getU0(), sprite.getV0()}};
        for (int f = 0; f < 6; f++) {
            int g = (int) (grey * faceShade[f]), colour = 0xFF000000 | g << 16 | g << 8 | g;
            for (int k = 0; k < 4; k++) {
                double[] p = c[faces[f][k]];
                out.addVertex((float) p[0], (float) p[1], (float) p[2], colour, uv[k][0], uv[k][1],
                        net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, LightTexture.FULL_BRIGHT,
                        0, 1, 0);
            }
        }
        return 24;
    }

    private static double[][] rotation(double x, double y, double z, double a) {
        double c = Math.cos(a), s = Math.sin(a), t = 1 - c;
        return new double[][]{{t * x * x + c, t * x * y - s * z, t * x * z + s * y},
                {t * x * y + s * z, t * y * y + c, t * y * z - s * x},
                {t * x * z - s * y, t * y * z + s * x, t * z * z + c}};
    }

    private static double[][] mul(double[][] a, double[][] b) {
        double[][] o = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                o[i][j] = a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j];
            }
        }
        return o;
    }

    /** A material's own shade: the dark skins a step under full and their slow darkening, the flesh darker. */
    private static double look(int material, boolean dark, double u, double v, double w) {
        if (material == DepthForm.SKIN) {
            return (dark ? DepthLook.BASE : 1) * DepthLook.mottle(u, Math.atan2(v, w) * DepthBody.RADIUS);
        }
        return material == DepthForm.FLESH ? DARK_FLESH : 1;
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

    /** The mesh of the cell standing for the body's cell {@code (i, j, k)} made of {@code material}. */
    private static VertexList mesh(int material, int family, boolean dark, int i, int j, int k) {
        if (material == DepthForm.SKIN) {
            return skin(family, dark, i, j, k);
        }
        if (material == DepthForm.FLESH) {
            return flesh.get(fleshKind(i, j, k));
        }
        VertexList mesh = blocks.get(material);
        return mesh != null ? mesh : skin(family, dark, i, j, k);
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
     * How far the hide at model point {@code (u, v, w)} is pushed in by the eye's funnel, open and still, round the
     * form's eye (model blocks; negative at its lip).
     */
    static double dent(double u, double v, double w, double s) {
        double du = u * s - eyeAt[0], dv = v * s - eyeAt[1], dw = w * s - eyeAt[2];
        double r = Math.sqrt(du * du + dv * dv + dw * dw);
        if (r > 2 * (DepthLook.FUNNEL_R + 5)) {
            return 0;
        }
        double round = Math.atan2(du * eyeB[0] + dv * eyeB[1] + dw * eyeB[2], du * eyeA[0] + dv * eyeA[1] + dw * eyeA[2]);
        double near = r;
        r *= 1 + 0.5 * (DepthLook.noise(1.6 * Math.cos(round), 1.6 * Math.sin(round) + 11) - 0.5);
        double dent = DepthLook.funnelDepth(r, 1, DepthLook.THROAT_WIDE) / s;
        // At a small scale the funnel is narrower than a model block and may fall between cells: the cells over the
        // eye go in at least past the lens's face, so the lens always shows.
        return near < 0.75 * s ? Math.max(dent, (DepthLook.LENS_UNDER + 1.5) / s) : dent;
    }

    /** The funnel's walls going black with depth (real blocks in), as the creature's. */
    private static double fade(double dent) {
        return dent < 4 ? 1 : Math.max(0, 1 - (dent - 4) / 14);
    }

    /** A point {@code a} along the eye's frame from its middle {@code under} blocks in, in real {@code (u, v, w)}. */
    private static double[] onEye(double under, double a, double b, double n) {
        double[] p = new double[3];
        for (int c = 0; c < 3; c++) {
            p[c] = eyeAt[c] - eyeN[c] * under + eyeA[c] * a + eyeB[c] * b + eyeN[c] * n;
        }
        return p;
    }

    /** The lens: the creature's cubes of pure unlit black under the funnel's rim, at the model's scale. */
    private static void lens(VertexConsumer out, float lx, float ly, float lz) {
        double s = shown.scale();
        float grow = (float) ((1 / s - 1) / 2);
        for (double[] c : DepthLook.lens()) {
            for (int layer = 0; layer < 2; layer++) {
                double[] p = onEye(DepthLook.LENS_UNDER, c[0], c[1], -layer);
                oil.emitShaded(out, (float) (-p[0] / s - lx - 0.5), (float) (p[1] / s - ly - 0.5),
                        (float) (p[2] / s - lz - 0.5), grow, 0);
            }
        }
    }

    /**
     * The pupil: the creature's spot of pure white lying flat on the lens's face at its point nearest the camera, at
     * the model's scale, drawn added at full brightness with the fog held off it.
     */
    private static void pupil(double[] f, double[] side, float lx, float ly, float lz) {
        double s = shown.scale();
        double[] mid = onEye(DepthLook.LENS_UNDER, 0, 0, 0);
        // The camera from the lens's middle in the body's real blocks (the model's x runs against u).
        double tu = -lx * s - mid[0], tv = ly * s - mid[1], tw = lz * s - mid[2];
        double[] on = DepthLook.pupilOn(tu * eyeA[0] + tv * eyeA[1] + tw * eyeA[2],
                tu * eyeB[0] + tv * eyeB[1] + tw * eyeB[2], tu * eyeN[0] + tv * eyeN[1] + tw * eyeN[2], DepthLook.PUPIL);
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
                double[] p = onEye(DepthLook.LENS_UNDER, on[0] + c[0], on[1] + c[1], 0.53);
                out.addVertex((float) (-p[0] / s - lx), (float) (p[1] / s - ly), (float) (p[2] / s - lz), 0xFFFFFFFF,
                        (float) c[2], (float) c[3], net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,
                        LightTexture.FULL_BRIGHT, 0, 1, 0);
            }
        }
        buffers.endBatch();
        RenderSystem.setShaderFogStart(fogStart);
        RenderSystem.setShaderFogEnd(fogEnd);
    }
}
