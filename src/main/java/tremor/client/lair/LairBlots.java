package tremor.client.lair;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.client.hollow.VeinWeb;
import tremor.client.render.DeformationRenderer;
import tremor.client.render.OilRide;
import tremor.core.lair.LairOil;
import tremor.core.lair.LairRules;
import tremor.core.lair.LairShape;
import tremor.core.shape.SwallowBlots;

/**
 * Draws the creature's oil on the rock of the lairs in the world this client knows ({@link WorldLairClient}) as blots
 * over the world's own rock ({@link LairOil#face}; the owner, 2026-11-26: the oiled stone's black blocks misled, "our
 * base oil thrown on in blots instead of those blocks"): black, soaked and damp texels on the world's pixel grid just
 * off the faces of the lair's rock that look into its air, under the web, in the oil's own texture, the wet tones laid
 * over the rock as the stain round the mouth darkens the ground. Kept cheap the vein web's way ({@link LairVeins}):
 * worked out once a lair off the render thread, kept on the GPU a 16-block cell at a time (built once, again only when
 * a face of it changes), each frame only the cells in the camera's sight and in reach drawn, each as a few runs: the
 * black within {@link #FAR}, the wet tones within {@link #NEAR}, a cell fading in and out over the last blocks of its
 * reach (and in over a second when first built where one stands) so nothing pops. A face is looked at again now and
 * then, a few a frame: its block gone or covered (the lair closing), its light changed, or oiled stone (a lair made
 * before, or with the dev switch off, {@code tremor.lair.WorldLairs#blots}: such a lair keeps its stone and is not
 * painted at all, which is told by the rock its stone would be). Where the ground breathes or a hill heaves it, a face
 * of its block is drawn on the copy, with ragged runs down the sides the copy bares ({@link OilRide}). The oil follows
 * the world as it changes: the faces of its closing's blocks that show keep their oil once it is over
 * ({@link #closed}), and a block of its rock this player breaks out leaves a hole the oil lies on into, the rim round it
 * laid again with it open ({@link #opened}). Render thread but for the working out.
 */
public final class LairBlots {
    private static final ResourceLocation OIL = new ResourceLocation(Tremor.MODID, "block/oil_still");
    /** The black is drawn this far from the camera at most (blocks), the wet tones this far; each fades over the last FADE. */
    private static final double FAR = 48, NEAR = 24, FADE = 8;
    /** How far the blots lie out of their faces (blocks), more far off: under the web's ({@link LairVeins}), over the rock. */
    private static final float LIFT = 0.0015f, LIFT_DISTANCE = 16;
    /** The tones as the mouth's stain lays them: the oil itself, and over the rock at two strengths ({@link LairRules}). */
    private static final float[] STRENGTH = {1, LairRules.SOAKED, LairRules.DAMP};
    /** The oil's texture is taken this far inside its sprite's edges (as the mouth's stain, LairPaint). */
    private static final float INSET = 1 / 256f;
    /** The black is drawn this much (blocks) over its own edges: far under a pixel (as the mouth's stain's). */
    private static final float HAIR = 0.001f;
    /** A cell first built where it is seen comes in over this long (ticks). */
    private static final double COME_IN = 20;
    /** A cell is built once the camera is this much farther than {@link #FAR} from it (blocks), one a frame, the nearest first. */
    private static final double BUILD_AHEAD = 12;
    /** A cell holds this many faces at most (a 16-block cell of more is kept in parts). */
    private static final int PART = 96;
    /** Faces looked at again a frame, spread over the cells drawn. */
    private static final int LOOKS = 160;
    /**
     * Whether a lair is painted, told by the rock its old rule oiled ({@link LairOil#oiled}): one oiled stone there and
     * it keeps its stone, unpainted; this many plain blocks there and it is painted. So many of them looked at a frame.
     */
    private static final int PLAIN = 24, PROBES = 128;
    private static final int UNSURE = 0, PAINTED = 1, STONE = -1;

    /** A face of a lair's rock with oil on it. */
    static final class Face {
        /** Its block (the lair's grid) and which of its faces (a Direction's ordinal). */
        final int x, y, z, side;
        /** Its rectangles {u0, v0, u1, v1}: the black ones, then the soaked, then the damp; how many of each. */
        final int[] rects;
        final int[] count;
        /** Which of its edges are outer edges of its block, the lair's air beyond them (bits: low u, high u, low v, high v). */
        int round;
        /** As last looked at: the light on it, whether its block is there, open, and no oiled stone. */
        int light;
        boolean shown;
        /** A closing block's face ({@link Mesh#laid}): the point of the way its block closes at, and its lair. */
        float point;
        WorldLairClient.Known in;
        /** The frame its block rode a copy in, the copy; its cell. */
        int rode = -1;
        DeformationRenderer.Copy copy;
        /** The seam's copies of its block this frame ({@link DeformationRenderer#seams}): drawn on each too. */
        List<DeformationRenderer.Copy> seams = List.of();
        Cell cell;
        /** A closing block's face found showing once its closing was over ({@link Lair#exposed}). */
        boolean kept;
        /** Laid again round a hole ({@link Lair#holeFaces} has its new self): never drawn from its cell again. */
        boolean redone;

        Face(int x, int y, int z, int side, int[] rects, int[] count) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            this.rects = rects;
            this.count = count;
        }
    }

    /** A lair's oil as faces, worked out once ({@link #build}). */
    static final class Mesh {
        /** The faces by the 16-block cell of the lair they are in ({@link LairShape#key} of the cell), and by their block. */
        final Map<Long, List<Face>> cells = new HashMap<>();
        final Long2ObjectOpenHashMap<Face[]> blocks = new Long2ObjectOpenHashMap<>();
        /** Rock its old rule oiled ({@link LairShape#key}s), in an order spread over the whole lair. */
        long[] probes = new long[0];
        int faces, rects;
        /**
         * The faces a block of the lair's closing has, laid in its air, toward the air beside it (by the block), and all
         * of them in the order of the points of the way their blocks close at ({@link #laidAt}): the oil goes on with
         * the rock as it closes in (the owner, 2026-11-27: its blocks «как-то не учитывают мазут»).
         */
        final Long2ObjectOpenHashMap<Face[]> laid = new Long2ObjectOpenHashMap<>();
        Face[] laidOrder = new Face[0];
        float[] laidAt = new float[0];
        /** The blocks of the heart's socket ({@link tremor.core.lair.Grip#socket}). */
        java.util.Set<Long> socket = java.util.Set.of();
    }

    /** What is kept of one lair. */
    private static final class Lair {
        final WorldLairClient.Known known;
        final CompletableFuture<Mesh> working;
        Mesh mesh;
        Cell[] cells;
        int verdict = UNSURE, plain, probed;
        /**
         * Blocks of its rock this player broke out ({@link #opened}), each {depth, zone} by its key ({@link
         * LairOil#face}'s holes), and the faces round them with the oil, by {@link #holeKey}.
         */
        final Map<Long, int[]> holes = new HashMap<>();
        final Map<Long, Face> holeFaces = new HashMap<>();
        /** Its closing over: how far the faces of its blocks have been looked through, and those found showing. */
        int scanned;
        final List<Face> exposed = new ArrayList<>();

        Lair(WorldLairClient.Known known) {
            this.known = known;
            working = CompletableFuture.supplyAsync(() -> {
                long began = System.nanoTime();
                Mesh mesh = build(known.shape(), known.seed);
                Tremor.LOGGER.info("Lair blots: {} rectangles on {} faces, {} faces of its closing's blocks, worked out in {} ms",
                        mesh.rects, mesh.faces, mesh.laidOrder.length, (System.nanoTime() - began) / 1_000_000);
                return mesh;
            }, Util.backgroundExecutor());
        }
    }

    /**
     * A 16-block cell of a lair's oil (or a part of one, {@link #PART}), kept on the GPU: its faces' rectangles in face
     * order, all the black, then the soaked, then the damp, in the lair's own blocks.
     */
    private static final class Cell {
        final Lair lair;
        final int x, y, z;
        final List<Face> faces;
        VertexBuffer gpu;
        boolean built, stale;
        /** When it was first built (game time; NaN: not yet), and how much of it shows this frame, of the black and the wet. */
        double builtAt = Double.NaN;
        float black, wet;
        /** Where each face's quads start in each tone's run; one more each: where the run ends. */
        final int[][] starts = new int[3][];
        /** The next face to look at again; the frame a face of it rode a copy in, and the frame it was last drawn in. */
        int looking, rode = -1, seen = -1;
        /** This frame's runs of quads {from, to}: of the black, and of the wet tones. */
        final IntArrayList solid = new IntArrayList(), wetRuns = new IntArrayList();

        Cell(Lair lair, int x, int y, int z, List<Face> faces) {
            this.lair = lair;
            this.x = x;
            this.y = y;
            this.z = z;
            this.faces = faces;
            for (int t = 0; t < 3; t++) {
                starts[t] = new int[faces.size() + 1];
            }
        }

        /** How far the camera is from the cell's blocks, squared. */
        double far(Vec3 cam) {
            WorldLairClient.Known k = lair.known;
            double dx = Math.max(0, Math.max(k.x + 16 * x - cam.x, cam.x - k.x - 16 * x - 16));
            double dy = Math.max(0, Math.max(k.y + 16 * y - cam.y, cam.y - k.y - 16 * y - 16));
            double dz = Math.max(0, Math.max(k.z + 16 * z - cam.z, cam.z - k.z - 16 * z - 16));
            return dx * dx + dy * dy + dz * dz;
        }

        /** This frame's runs: all of it, but the faces riding copies (drawn on them instead); the wet ones if {@code wet}. */
        void runs(int frame, boolean wet) {
            int n = faces.size();
            if (rode != frame) {
                add(solid, starts[0][0], starts[0][n]);
                if (wet) {
                    add(wetRuns, starts[1][0], starts[2][n]);
                }
                return;
            }
            for (int t = 0; t < (wet ? 3 : 1); t++) {
                for (int i = 0; i < n; i++) {
                    if (faces.get(i).rode != frame) {
                        add(t == 0 ? solid : wetRuns, starts[t][i], starts[t][i + 1]);
                    }
                }
            }
        }

        private static void add(IntArrayList runs, int from, int to) {
            int n = runs.size();
            if (from == to) {
                return;
            } else if (n > 0 && runs.getInt(n - 1) == from) {
                runs.set(n - 1, to);
            } else {
                runs.add(from);
                runs.add(to);
            }
        }
    }

    private static final Map<WorldLairClient.Known, Lair> LAIRS = new IdentityHashMap<>();
    private static final List<Cell> KEPT = new ArrayList<>();
    private static final List<Face> RIDING = new ArrayList<>();
    private static final float[] shade = new float[6];
    private static int frame;
    /** Tests only ({@code probe blots-hide|blots-show}): nothing of the oil drawn, to tell what else a frame shows. */
    public static boolean hidden;
    private static BufferBuilder building;
    private static TextureAtlasSprite builtWith;
    /** Whether the cells were built for a shader pack: the wet tones' strengths as places on the row of greys. */
    private static boolean builtPack;
    private static long logNanos, logMost, logQuads, logFrames;

    private LairBlots() {
    }

    // ---- working out ----

    /**
     * The oil over every face of rock that looks into the air of {@code shape} ({@link LairOil#face}), the blocks of the
     * heart's socket among the rock (its mound the ground's own rock, painted as the walls; its flesh never: {@link
     * #look}), in the lair's own blocks; and the rock its old rule oiled, by which a lair made with oiled stone is told
     * (not the socket's: its mound was oiled stone for a while after the walls were painted). Plain work, off the
     * render thread.
     */
    static Mesh build(LairShape shape, long seed) {
        Mesh mesh = new Mesh();
        int[] rows = new int[48], out = new int[4 * 256], all = new int[3 * 4 * 256];
        Map<Long, List<Face>> byBlock = new HashMap<>();
        List<Long> probes = new ArrayList<>();
        java.util.Set<Long> probed = new java.util.HashSet<>(), socket = tremor.core.lair.Grip.socket(shape, seed);
        for (long cell : shape.air.keySet()) {
            if (socket.contains(cell)) {
                continue;
            }
            int[] c = LairShape.cell(cell);
            for (int k = 0; k < 6; k++) {
                int x = c[0] + VeinWeb.DX[k], y = c[1] + VeinWeb.DY[k], z = c[2] + VeinWeb.DZ[k];
                long key = LairShape.key(x, y, z);
                if (shape.air(x, y, z) && !socket.contains(key)) {
                    continue;
                }
                int zone = LairOil.zone(shape, x, y, z);
                if (!socket.contains(key) && probed.add(key)
                        && LairOil.oiled(shape, seed, x, y, z, zone, shape.air(x, y + 1, z))) {
                    probes.add(key);
                }
                if (!LairOil.face(shape, seed, socket, x, y, z, k ^ 1, zone, rows)) {
                    continue;
                }
                Face face = face(shape, x, y, z, k ^ 1, rows, out, all);
                mesh.cells.computeIfAbsent(LairShape.key(x >> 4, y >> 4, z >> 4), key2 -> new ArrayList<>()).add(face);
                byBlock.computeIfAbsent(key, key2 -> new ArrayList<>()).add(face);
                mesh.faces++;
                mesh.rects += face.rects.length / 4;
            }
        }
        byBlock.forEach((key, faces) -> mesh.blocks.put((long) key, faces.toArray(new Face[0])));
        // The faces of the blocks the closing lays in its air, by the oil's own field there (the heart's cave's cells
        // closing about the middle of its run-up).
        List<Face> laid = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : shape.air.entrySet()) {
            if (socket.contains(e.getKey())) {
                continue; // the socket's blocks are there from the start, their faces the rock's above
            }
            int[] c = LairShape.cell(e.getKey());
            int zone = LairOil.zone(shape, c[0], c[1], c[2]);
            List<Face> mine = new ArrayList<>(2);
            for (int k = 0; k < 6; k++) {
                if (!shape.air(c[0] + VeinWeb.DX[k], c[1] + VeinWeb.DY[k], c[2] + VeinWeb.DZ[k])
                        || !LairOil.face(shape, seed, socket, c[0], c[1], c[2], k, zone, rows)) {
                    continue;
                }
                Face face = face(shape, c[0], c[1], c[2], k, rows, out, all);
                face.point = e.getValue() == LairShape.HEART ? shape.foot - 3 : e.getValue();
                mine.add(face);
                laid.add(face);
            }
            if (!mine.isEmpty()) {
                mesh.laid.put((long) e.getKey(), mine.toArray(new Face[0]));
            }
        }
        laid.sort(Comparator.comparingDouble(f -> f.point));
        mesh.laidOrder = laid.toArray(new Face[0]);
        mesh.laidAt = new float[laid.size()];
        for (int i = 0; i < laid.size(); i++) {
            mesh.laidAt[i] = laid.get(i).point;
        }
        // Spread over the lair: every so many of them in turn, so that those looked at first lie all over it.
        java.util.Collections.shuffle(probes, new java.util.Random(seed));
        mesh.probes = probes.stream().mapToLong(Long::longValue).toArray();
        mesh.socket = socket;
        return mesh;
    }

    /**
     * The face {@code side} of the lair's block (x, y, z) with the oil {@code rows} hold ({@link LairOil#face}), merged
     * into few rectangles a tone, the black, the soaked and the damp in turn; its edges with the lair's air beyond them.
     */
    private static Face face(LairShape shape, int x, int y, int z, int side, int[] rows, int[] out, int[] all) {
        int[] count = new int[3];
        int n = 0;
        for (int t = 0; t < 3; t++) {
            count[t] = SwallowBlots.rects(rows, 16 * t, out);
            System.arraycopy(out, 0, all, n, 4 * count[t]);
            n += 4 * count[t];
        }
        Face face = new Face(x, y, z, side, Arrays.copyOf(all, n), count);
        for (int e = 0; e < 4; e++) {
            int[] axis = e < 2 ? SwallowBlots.AXIS_U[side] : SwallowBlots.AXIS_V[side];
            int sign = e % 2 == 0 ? -1 : 1;
            face.round |= shape.air(x + sign * axis[0], y + sign * axis[1], z + sign * axis[2]) ? 1 << e : 0;
        }
        return face;
    }

    // ---- drawing ----

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        // The lairs this client no longer knows (gone, or of another level) let go.
        LAIRS.entrySet().removeIf(e -> !WorldLairClient.KNOWN.containsValue(e.getKey()) && close(e.getValue()));
        if (WorldLairClient.KNOWN.isEmpty() || mc.level == null || hidden) {
            return;
        }
        frame++;
        long began = System.nanoTime();
        double now = mc.level.getGameTime() + event.getPartialTick();
        TextureAtlasSprite oil = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(OIL);
        boolean pack = tremor.client.render.ShaderPack.active();
        if (oil != builtWith || pack != builtPack) { // the atlas made anew, a pack turned on or off: every cell built again
            LAIRS.values().forEach(LairBlots::close);
            builtWith = oil;
            builtPack = pack;
        }
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = mc.level.getShade(d, true);
        }
        Vec3 cam = event.getCamera().getPosition();
        Frustum frustum = event.getFrustum();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        List<Cell> seen = new ArrayList<>();
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != mc.level) {
                continue;
            }
            Lair lair = LAIRS.computeIfAbsent(known, Lair::new); // worked out as soon as it is known, as its web is
            if (!known.near(cam.x, cam.y, cam.z, FAR + BUILD_AHEAD)
                    || lair.mesh == null && (lair.mesh = lair.working.getNow(null)) == null) {
                continue; // far off, or still being worked out
            }
            if (lair.verdict == UNSURE) {
                judge(mc.level, lair, pos);
            }
            if (lair.verdict != PAINTED) {
                continue;
            }
            if (lair.cells == null) {
                lair.cells = cells(lair);
            }
            int cx = (int) Math.floor(cam.x - known.x) >> 4, cy = (int) Math.floor(cam.y - known.y) >> 4,
                    cz = (int) Math.floor(cam.z - known.z) >> 4, reach = (int) Math.ceil(FAR / 16) + 1;
            for (Cell cell : lair.cells) {
                if (!cell.built || Math.abs(cell.x - cx) > reach || Math.abs(cell.y - cy) > reach
                        || Math.abs(cell.z - cz) > reach) {
                    continue;
                }
                double away = Math.sqrt(cell.far(cam));
                if (away > FAR || !frustum.isVisible(new AABB(known.x + 16 * cell.x - 1, known.y + 16 * cell.y - 1,
                        known.z + 16 * cell.z - 1, known.x + 16 * cell.x + 17, known.y + 16 * cell.y + 17,
                        known.z + 16 * cell.z + 17))) {
                    continue;
                }
                float in = (float) Math.min(1, (now - cell.builtAt) / COME_IN);
                cell.black = in * (float) Math.min(1, (FAR - away) / FADE);
                cell.wet = in * (float) Math.max(0, Math.min(1, (NEAR - away) / FADE));
                cell.seen = frame;
                seen.add(cell);
            }
        }
        look(mc.level, seen, pos);
        broke(mc, pos);
        mended(mc.level, pos);
        ride();
        laid(mc.level, cam, pos);
        for (Cell cell : seen) {
            cell.runs(frame, cell.wet > 0);
            if (!cell.solid.isEmpty() || !cell.wetRuns.isEmpty()) {
                KEPT.add(cell);
            }
        }
        int quads = drawKept(event.getPoseStack().last().pose(), cam) + drawRiding(event.getPoseStack().last().pose(), cam);
        buildNearest(mc.level, cam, oil, now, pos);
        long spent = System.nanoTime() - began;
        if (quads > 0) {
            logNanos += spent;
            logMost = Math.max(logMost, spent);
            logQuads += quads;
            if (++logFrames == 300) {
                Tremor.LOGGER.info("Lair blots: {} ms a frame on average, {} ms at most, {} quads a frame",
                        String.format(java.util.Locale.ROOT, "%.3f", logNanos / 300e6),
                        String.format(java.util.Locale.ROOT, "%.3f", logMost / 1e6), logQuads / 300);
                logNanos = logMost = logQuads = logFrames = 0;
            }
        }
    }

    /**
     * Tells by the rock its old rule oiled whether the lair is painted: a block of oiled stone there (a lair made
     * before, or with the switch off) and it keeps its stone; {@link #PLAIN} plain blocks and it is painted. Air or what
     * is not loaded tells nothing; a few each frame.
     */
    private static void judge(ClientLevel level, Lair lair, BlockPos.MutableBlockPos pos) {
        long[] probes = lair.mesh.probes;
        if (probes.length == 0) {
            lair.verdict = PAINTED; // nothing it would have oiled: nothing to tell by, nothing to paint either
            return;
        }
        WorldLairClient.Known k = lair.known;
        for (int n = 0; n < Math.min(PROBES, probes.length); n++) {
            int[] c = LairShape.cell(probes[lair.probed++ % probes.length]);
            BlockState state = level.getBlockState(pos.set(k.x + c[0], k.y + c[1], k.z + c[2]));
            if (state.is(TremorBlocks.OILED_STONE.get())) {
                lair.verdict = STONE;
                Tremor.LOGGER.info("Lair blots: lair at {} {} {} keeps its oiled stone, not painted", k.x, k.y, k.z);
                return;
            }
            if (!state.isAir() && ++lair.plain >= Math.min(PLAIN, probes.length)) {
                lair.verdict = PAINTED;
                return;
            }
        }
    }

    /** A lair's cells, by x, then y, then z. */
    private static Cell[] cells(Lair lair) {
        List<Cell> cells = new ArrayList<>(lair.mesh.cells.size());
        lair.mesh.cells.forEach((key, faces) -> {
            int[] c = LairShape.cell(key);
            for (int from = 0; from < faces.size(); from += PART) {
                Cell cell = new Cell(lair, c[0], c[1], c[2], faces.subList(from, Math.min(faces.size(), from + PART)));
                cell.faces.forEach(face -> face.cell = cell);
                cells.add(cell);
            }
        });
        cells.sort(Comparator.<Cell>comparingInt(c -> c.x).thenComparingInt(c -> c.y).thenComparingInt(c -> c.z));
        return cells.toArray(new Cell[0]);
    }

    /** Looks again at {@link #LOOKS} faces of the cells drawn this frame, a share of each in turn. */
    private static void look(ClientLevel level, List<Cell> seen, BlockPos.MutableBlockPos pos) {
        if (seen.isEmpty()) {
            return;
        }
        int each = Math.max(1, LOOKS / seen.size());
        for (Cell cell : seen) {
            for (int n = 0; n < Math.min(each, cell.faces.size()); n++) {
                cell.looking = (cell.looking + 1) % cell.faces.size();
                if (look(level, cell.lair.known, cell.faces.get(cell.looking), pos)) {
                    cell.stale = true; // built again soon; till then drawn as it was
                }
            }
        }
    }

    /**
     * Looks at the face again: is its block there, no oiled stone nor the creature's flesh (the socket's), open; what
     * light falls on it; whether that changed.
     */
    private static boolean look(ClientLevel level, WorldLairClient.Known known, Face face, BlockPos.MutableBlockPos pos) {
        int wx = known.x + face.x, wy = known.y + face.y, wz = known.z + face.z, light = face.light;
        boolean shown = face.shown;
        BlockState state = level.getBlockState(pos.set(wx, wy, wz));
        boolean solid = state.isSolidRender(level, pos) && !state.is(TremorBlocks.OILED_STONE.get())
                && !state.is(TremorBlocks.LAIR_VEIN.get());
        pos.set(wx + VeinWeb.DX[face.side], wy + VeinWeb.DY[face.side], wz + VeinWeb.DZ[face.side]);
        face.shown = solid && !face.redone && !level.getBlockState(pos).isSolidRender(level, pos);
        face.light = LevelRenderer.getLightColor(level, pos);
        return face.shown != shown || face.shown && face.light != light;
    }

    /** The faces of the cells drawn this frame whose blocks ride copies (the ground breathing), found by the copies. */
    private static void ride() {
        RIDING.clear();
        DeformationRenderer.copied(packed -> {
            int bx = BlockPos.getX(packed), by = BlockPos.getY(packed), bz = BlockPos.getZ(packed);
            for (Lair lair : LAIRS.values()) {
                WorldLairClient.Known k = lair.known;
                Face[] faces = lair.cells != null ? lair.mesh.blocks.get(LairShape.key(bx - k.x, by - k.y, bz - k.z))
                        : null;
                if (faces == null) {
                    continue;
                }
                DeformationRenderer.Copy copy = OilRide.copy(bx, by, bz);
                for (Face face : faces) {
                    if (copy != null && face.shown && face.cell.seen == frame) {
                        face.rode = frame;
                        face.copy = copy;
                        face.seams = DeformationRenderer.seams(bx, by, bz);
                        face.cell.rode = frame;
                        RIDING.add(face);
                    }
                }
            }
        });
    }

    /**
     * This frame's runs of the cells, from their buffers, under the frame's matrix moved to each lair's mouth: the black
     * of those seen whole in the state the solid blocks are drawn in, then the black fading at its reach and the wet
     * tones as the stain darkens the ground; quads drawn.
     */
    private static int drawKept(Matrix4f view, Vec3 cam) {
        if (KEPT.isEmpty()) {
            return 0;
        }
        int quads = 0;
        VertexFormat.IndexType type = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS).type();
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -2f); // over the rock it lies on; the web's -4 over it
        for (int pass = 0; pass < 2; pass++) {
            RenderType state = pass == 0 ? RenderType.solid() : LairType.darkening();
            state.setupRenderState();
            ShaderInstance shader = RenderSystem.getShader();
            Matrix4f lair = new Matrix4f();
            for (Cell cell : KEPT) {
                // The first pass: the black of the cells seen whole. The second: the black of those fading, the wet.
                boolean whole = cell.black >= 1;
                IntArrayList black = (pass == 0) == whole ? cell.solid : null, wet = pass == 1 ? cell.wetRuns : null;
                if (shader == null || cell.gpu == null || black == null && wet == null) {
                    continue;
                }
                WorldLairClient.Known at = cell.lair.known;
                lair.set(view).translate((float) (at.x - cam.x), (float) (at.y - cam.y), (float) (at.z - cam.z));
                cell.gpu.bind();
                if (black != null && !black.isEmpty()) {
                    showing(state, pass == 0 ? 1 : cell.black, true);
                    LairType.setDefaultUniforms(shader, VertexFormat.Mode.QUADS, lair, RenderSystem.getProjectionMatrix());
                    shader.apply();
                    quads += runs(black, type);
                }
                if (wet != null && !wet.isEmpty()) {
                    showing(state, cell.wet, false);
                    LairType.setDefaultUniforms(shader, VertexFormat.Mode.QUADS, lair, RenderSystem.getProjectionMatrix());
                    shader.apply();
                    quads += runs(wet, type);
                }
            }
            RenderSystem.setShaderColor(1, 1, 1, 1);
            if (shader != null) {
                shader.clear();
            }
            VertexBuffer.unbind();
            state.clearRenderState();
        }
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        for (Cell cell : KEPT) {
            cell.solid.clear();
            cell.wetRuns.clear();
        }
        KEPT.clear();
        return quads;
    }

    /**
     * How much of what is drawn as {@code state} shows: in the alpha, or in the greys {@link LairType#DARKENING_PACK}
     * takes: the row, where the wet tones' strengths have their places; for the {@code black}, which keeps the oil's
     * place on the block atlas, one grey all over.
     */
    private static void showing(RenderType state, float shown, boolean black) {
        if (state == LairType.DARKENING_PACK) {
            RenderSystem.setShaderTexture(0, black ? LairType.flat(shown) : LairType.ramp(shown));
        } else {
            RenderSystem.setShaderColor(1, 1, 1, shown);
        }
    }

    /** Draws the runs of quads {from, to} of the buffer bound; how many. */
    private static int runs(IntArrayList runs, VertexFormat.IndexType type) {
        int quads = 0;
        for (int k = 0; k < runs.size(); k += 2) {
            int from = runs.getInt(k), to = runs.getInt(k + 1);
            GlStateManager._drawElements(GL11.GL_TRIANGLES, 6 * (to - from), type.asGLType, 6L * from * type.bytes);
            quads += to - from;
        }
        return quads;
    }

    /** The closing blocks' faces looked at again a frame at most (round the front: {@link #laid}). */
    private static final int LAID_LOOKS = 1500;
    /** This frame's faces of blocks the closing laid that show ({@link Mesh#laid}), and of the rock round holes. */
    private static final List<Face> LAID = new ArrayList<>();

    /**
     * The faces of the blocks a lair's closing has laid, where they can show: the points of its way round its front
     * (behind it all is shut, ahead of it nothing laid yet), within {@link #FAR}, or, its closing over, those found
     * showing ({@link #closed}); and those round the holes dug in its rock ({@link #opened}). A share of them looked at
     * again a frame, those that show this frame into {@link #LAID}, on the copy of their block where the ground breathes.
     */
    private static void laid(ClientLevel level, Vec3 cam, BlockPos.MutableBlockPos pos) {
        LAID.clear();
        for (Lair lair : LAIRS.values()) {
            WorldLairClient.Known k = lair.known;
            if (lair.mesh == null || lair.verdict != PAINTED || k.level != level) {
                continue;
            }
            int n = 0, often = Math.max(1, lair.holeFaces.size() / HOLE_LOOKS);
            for (Face face : lair.holeFaces.values()) {
                lay(level, k, face, cam, pos, (n++ + frame) % often == 0);
            }
            if (k.front <= 0) {
                if (LairClient.spent(k)) {
                    closed(level, lair, cam, pos); // spent and no front: its closing is over (a new one's heart is not there yet either)
                }
                continue;
            }
            if (lair.scanned > 0) { // closing (again): what its blocks show is told by the front from here on
                lair.exposed.forEach(face -> face.kept = false);
                lair.exposed.clear();
                lair.scanned = 0;
            }
            float[] at = lair.mesh.laidAt;
            int from = Arrays.binarySearch(at, (float) k.front - 8), to = Arrays.binarySearch(at, (float) k.front + 16);
            from = from < 0 ? -from - 1 : from;
            to = to < 0 ? -to - 1 : to;
            int every = Math.max(1, (to - from + LAID_LOOKS - 1) / LAID_LOOKS);
            for (int i = from; i < to; i++) {
                lay(level, k, lair.mesh.laidOrder[i], cam, pos, (i + frame) % every == 0);
            }
        }
    }

    /** Faces of holes, or of a closed lair's blocks found showing, looked at again a frame at most ({@link #laid}). */
    private static final int HOLE_LOOKS = 200;
    /** A lair keeps this many holes at most ({@link #opened}). */
    private static final int HOLES_MOST = 256;

    /**
     * Into {@link #LAID} if it shows within {@link #FAR}, on the copy of its block where the ground breathes: a face of
     * a block the closing laid, or of the rock round a hole; looked at again first if {@code look}.
     */
    private static void lay(ClientLevel level, WorldLairClient.Known k, Face face, Vec3 cam, BlockPos.MutableBlockPos pos,
                            boolean look) {
        double dx = k.x + face.x + 0.5 - cam.x, dy = k.y + face.y + 0.5 - cam.y, dz = k.z + face.z + 0.5 - cam.z;
        if (dx * dx + dy * dy + dz * dz > FAR * FAR) {
            return;
        }
        if (look) {
            look(level, k, face, pos);
        }
        if (face.shown) {
            int bx = k.x + face.x, by = k.y + face.y, bz = k.z + face.z;
            face.copy = OilRide.copy(bx, by, bz);
            face.seams = face.copy == null ? List.of() : DeformationRenderer.seams(bx, by, bz);
            face.in = k;
            LAID.add(face);
        }
    }

    /**
     * A lair whose closing is over (the owner, 2026-11-29 night: «мазут не обновляется после того как лавина тебя
     * завалила»): the faces of its blocks that show keep their oil, the front it stopped at and anything dug open in it
     * since; found once, {@link #LAID_LOOKS} of them looked at a frame, then those found ({@link Lair#exposed}) and those
     * a broken block lays bare ({@link #opened}). Its closing told nothing more once it stopped, and they lost it at once.
     */
    private static void closed(ClientLevel level, Lair lair, Vec3 cam, BlockPos.MutableBlockPos pos) {
        Face[] order = lair.mesh.laidOrder;
        boolean looking = lair.scanned < order.length;
        for (int n = 0; lair.scanned < order.length && n < LAID_LOOKS; n++) {
            expose(level, lair, order[lair.scanned++], pos);
        }
        if (looking && lair.scanned == order.length) {
            Tremor.LOGGER.info("Lair blots: lair at {} {} {}, its closing over: {} faces of its blocks show", lair.known.x,
                    lair.known.y, lair.known.z, lair.exposed.size());
        }
        int often = Math.max(1, lair.exposed.size() / HOLE_LOOKS);
        for (int i = 0, n = lair.exposed.size(); i < n; i++) {
            lay(level, lair.known, lair.exposed.get(i), cam, pos, (i + frame) % often == 0);
        }
    }

    /** Looks at a closing block's face: kept if it shows. */
    private static void expose(ClientLevel level, Lair lair, Face face, BlockPos.MutableBlockPos pos) {
        look(level, lair.known, face, pos);
        if (face.shown && !face.kept) {
            face.kept = true;
            lair.exposed.add(face);
        }
    }

    /** The block under the crosshair as of the frame before, and whether it stood then: one this player broke. */
    private static BlockPos aimed;
    private static boolean aimedSolid;
    /** Blocks the lair mends ({@link #mending}), by the game time it was told; given up this many ticks on (as MendVines). */
    private static final Map<BlockPos, Long> MENDING = new HashMap<>();
    private static final long MEND_MOST = 160;

    /** The lair mends the block at {@code pos} ({@code tremor.lair.LairMend}): a hole dug there closes once it is back. */
    static void mending(ClientLevel level, BlockPos pos) {
        MENDING.put(pos.immutable(), level.getGameTime());
    }

    /**
     * The holes whose blocks the lair has mended, back in place: no more holes, the faces round them laid again with them
     * shut, so the block comes back with the oil it had (the owner, 2026-12-20: «всё ещё нет мазута когда блок ломаешь и
     * он восстанавливается»). A block a player puts back in a hole leaves it as it is.
     */
    private static void mended(ClientLevel level, BlockPos.MutableBlockPos pos) {
        long now = level.getGameTime();
        MENDING.entrySet().removeIf(told -> {
            BlockPos at = told.getKey();
            if (!level.getBlockState(at).isSolidRender(level, at)) {
                return now - told.getValue() > MEND_MOST || now < told.getValue(); // still held; given up, or another level
            }
            for (Lair lair : LAIRS.values()) {
                WorldLairClient.Known k = lair.known;
                int x = at.getX() - k.x, y = at.getY() - k.y, z = at.getZ() - k.z;
                if (lair.mesh == null || k.level != level || lair.holes.remove(LairShape.key(x, y, z)) == null) {
                    continue;
                }
                for (int d = 0; d < 6; d++) { // its walls, covered again
                    lair.holeFaces.remove(holeKey(x + VeinWeb.DX[d], y + VeinWeb.DY[d], z + VeinWeb.DZ[d], d ^ 1));
                }
                Tremor.LOGGER.info("Lair blots: the hole at {} {} {} mended: {} faces round it laid again with the oil",
                        at.getX(), at.getY(), at.getZ(), relay(level, lair, x, y, z, pos));
            }
            return true;
        });
    }

    /** A block this player broke since the frame before, if any, opened ({@link #opened}); the block aimed at now. */
    private static void broke(Minecraft mc, BlockPos.MutableBlockPos pos) {
        ClientLevel level = mc.level;
        if (aimed != null && aimedSolid && !level.getBlockState(aimed).isSolidRender(level, aimed)
                && level.getChunkSource().hasChunk(aimed.getX() >> 4, aimed.getZ() >> 4)) {
            opened(level, aimed, pos);
        }
        aimed = mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? hit.getBlockPos() : null;
        aimedSolid = aimed != null && level.getBlockState(aimed).isSolidRender(level, aimed);
    }

    /**
     * The block at {@code at} is broken out. In a lair's air (its closing's, or one brought in) the faces round it of
     * the rock and of its closing's blocks show, with their oil, at once. In its rock by its air or by a hole dug before
     * (the owner, 2026-11-29 night: «если блоки ломать, то срез резкий получается»; a heart's cave alive mends its own,
     * {@link MendVines}), a hole: the oil lies on over its walls and bottom as on any open face, and the faces round its
     * rim are laid again with it open, drawn so instead of as they were, so the oil runs on over the rim; dug on
     * deeper, it thins out ({@link LairOil#face}'s holes).
     */
    private static void opened(ClientLevel level, BlockPos at, BlockPos.MutableBlockPos pos) {
        for (Lair lair : LAIRS.values()) {
            WorldLairClient.Known k = lair.known;
            if (lair.mesh == null || lair.verdict != PAINTED || k.level != level || !k.near(at.getX(), at.getY(), at.getZ(), 2)) {
                continue;
            }
            LairShape shape = k.shape();
            java.util.Set<Long> socket = lair.mesh.socket;
            int x = at.getX() - k.x, y = at.getY() - k.y, z = at.getZ() - k.z;
            long key = LairShape.key(x, y, z);
            if (shape.air(x, y, z) && !socket.contains(key)) {
                int rock = 0, laid = 0;
                for (int d = 0; d < 6; d++) {
                    long by = LairShape.key(x + VeinWeb.DX[d], y + VeinWeb.DY[d], z + VeinWeb.DZ[d]);
                    for (Face face : faces(lair.mesh.blocks.get(by))) {
                        if (face.side == (d ^ 1) && look(level, k, face, pos) && face.cell != null) {
                            face.cell.stale = true;
                        }
                        rock += face.side == (d ^ 1) && face.shown ? 1 : 0;
                    }
                    for (Face face : faces(lair.mesh.laid.get(by))) {
                        if (face.side == (d ^ 1)) {
                            expose(level, lair, face, pos);
                            laid += face.shown ? 1 : 0;
                        }
                    }
                }
                Tremor.LOGGER.info("Lair blots: a block of its air broken at {} {} {}: {} faces of its rock and {} of its "
                        + "closing's blocks round it show their oil", at.getX(), at.getY(), at.getZ(), rock, laid);
                return;
            }
            if (k.stage >= 0 && (shape.heartGround(x, y, z) || socket.contains(key)) || lair.holes.size() >= HOLES_MOST) {
                return; // shortcut: a lair dug out by more than HOLES_MOST blocks lays no more; raise it if one ever is
            }
            int depth = Integer.MAX_VALUE, zone = Integer.MAX_VALUE, floor = 0;
            for (int d = 0; d < 6; d++) {
                int nx = x + VeinWeb.DX[d], ny = y + VeinWeb.DY[d], nz = z + VeinWeb.DZ[d];
                int[] hole = lair.holes.get(LairShape.key(nx, ny, nz));
                if (shape.air(nx, ny, nz) && !socket.contains(LairShape.key(nx, ny, nz))) {
                    depth = 1;
                    zone = LairOil.zone(shape, x, y, z);
                } else if (hole != null && hole[0] + 1 < depth) {
                    depth = hole[0] + 1;
                    zone = hole[1];
                    floor = hole[2];
                }
            }
            if (depth > 3 || zone == Integer.MAX_VALUE) {
                return; // not by this lair, or so deep in that no oil reaches it
            }
            if (depth == 1) { // dug down from a floor if the lair's air is over it
                floor = open(lair, x, y + 1, z) ? 1 : 0;
            }
            lair.holes.put(key, new int[]{depth, zone, floor});
            Tremor.LOGGER.info("Lair blots: a block of its rock broken at {} {} {}: a hole {} deep, {} faces round it laid"
                    + " again with the oil", at.getX(), at.getY(), at.getZ(), depth, relay(level, lair, x, y, z, pos));
            return;
        }
    }

    /** The faces of a block ({@link Mesh#blocks}, {@link Mesh#laid}), none if null. */
    private static Face[] faces(Face[] faces) {
        return faces == null ? NONE : faces;
    }

    private static final Face[] NONE = new Face[0];

    /**
     * Lays again, with its holes open, every face of the rock within a block of the hole (x, y, z) (the lair's grid)
     * that looks into the open (the hole's walls and bottom, the rim round it): into {@link Lair#holeFaces}, the faces
     * they were before put out of their cells for good ({@link Face#redone}); how many have oil.
     */
    private static int relay(ClientLevel level, Lair lair, int x, int y, int z, BlockPos.MutableBlockPos pos) {
        LairShape shape = lair.known.shape();
        java.util.Set<Long> socket = lair.mesh.socket;
        int[] rows = new int[48], out = new int[4 * 256], all = new int[3 * 4 * 256];
        int laid = 0;
        for (int s = 0; s < 6; s++) {
            lair.holeFaces.remove(holeKey(x, y, z, s)); // the hole's own block is gone
        }
        for (Face face : faces(lair.mesh.blocks.get(LairShape.key(x, y, z)))) {
            redo(level, lair, face, pos);
        }
        for (int cx = x - 1; cx <= x + 1; cx++) {
            for (int cy = y - 1; cy <= y + 1; cy++) {
                for (int cz = z - 1; cz <= z + 1; cz++) {
                    if (open(lair, cx, cy, cz)) {
                        continue;
                    }
                    for (int s = 0; s < 6; s++) {
                        if (!open(lair, cx + VeinWeb.DX[s], cy + VeinWeb.DY[s], cz + VeinWeb.DZ[s])) {
                            continue;
                        }
                        for (Face face : faces(lair.mesh.blocks.get(LairShape.key(cx, cy, cz)))) {
                            if (face.side == s) {
                                redo(level, lair, face, pos);
                            }
                        }
                        if (!LairOil.face(shape, lair.known.seed, socket, cx, cy, cz, s, lair.holes, rows)) {
                            lair.holeFaces.remove(holeKey(cx, cy, cz, s));
                            continue;
                        }
                        Face face = face(shape, cx, cy, cz, s, rows, out, all);
                        for (int e = 0; e < 4; e++) { // its edges with a hole beyond them are outer edges too
                            int[] axis = e < 2 ? SwallowBlots.AXIS_U[s] : SwallowBlots.AXIS_V[s];
                            int sign = e % 2 == 0 ? -1 : 1;
                            face.round |= lair.holes.containsKey(LairShape.key(cx + sign * axis[0], cy + sign * axis[1],
                                    cz + sign * axis[2])) ? 1 << e : 0;
                        }
                        look(level, lair.known, face, pos);
                        lair.holeFaces.put(holeKey(cx, cy, cz, s), face);
                        laid++;
                    }
                }
            }
        }
        return laid;
    }

    /** A face of the rock laid again round a hole: out of its cell for good, the cell built again without it. */
    private static void redo(ClientLevel level, Lair lair, Face face, BlockPos.MutableBlockPos pos) {
        face.redone = true;
        if (look(level, lair.known, face, pos) && face.cell != null) {
            face.cell.stale = true;
        }
    }

    /** Whether the lair's cell (x, y, z) is open to its oil: its air but the socket, or a hole dug in its rock. */
    private static boolean open(Lair lair, int x, int y, int z) {
        long key = LairShape.key(x, y, z);
        return lair.holes.containsKey(key) || lair.known.shape().air(x, y, z) && !lair.mesh.socket.contains(key);
    }

    /** The key of face {@code side} of the lair's cell (x, y, z) among {@link Lair#holeFaces}. */
    private static long holeKey(int x, int y, int z, int side) {
        return LairShape.key(x, y, z) | (long) side << 60;
    }

    /** How much shows {@code far} blocks off of what is drawn out to {@code reach}: fading over its last {@link #FADE}. */
    private static float fade(double far, double reach) {
        return (float) Math.max(0, Math.min(1, (reach - far) / FADE));
    }

    /**
     * The oil a closing block has once laid at the lair's cell (x, y, z) ({@link Mesh#laid}), drawn on its display as it
     * slides in, on the faces of the unit block the display draws under {@code pose} ({@code far} blocks off): the same
     * as the block once laid, so nothing changes as it takes over from the display.
     */
    static void drawOn(WorldLairClient.Known known, int x, int y, int z, PoseStack.Pose pose, MultiBufferSource buffers,
                       int light, double far) {
        Lair lair = LAIRS.get(known);
        Face[] faces = lair == null || lair.mesh == null || lair.verdict != PAINTED || builtWith == null || hidden ? null
                : lair.mesh.laid.get(LairShape.key(x, y, z));
        if (faces == null) {
            return;
        }
        float black = fade(far, FAR), wet = fade(far, NEAR);
        for (int pass = 0; pass < 2; pass++) {
            VertexConsumer out = LairType.into(buffers, pass == 0 ? RenderType.solid() : LairType.darkening());
            for (Face face : faces) {
                for (int t = 0, at = 0; t < 3; t++) {
                    float strength = t == 0 ? black : STRENGTH[t] * wet;
                    boolean here = (pass == 0) == (t == 0 && black >= 1) && strength > 0;
                    for (int r = 0; r < face.count[t]; r++, at += 4) {
                        if (here) {
                            on(out, face, at, strength, t == 0, pose, light, (float) (0.002 * Math.max(1, far / LIFT_DISTANCE)));
                        }
                    }
                }
            }
        }
    }

    /** The rectangle {@code face.rects[i]..} on the unit block of a display, under its pose, a hair off its face. */
    private static void on(VertexConsumer out, Face face, int i, float strength, boolean black, PoseStack.Pose pose,
                           int light, float lift) {
        int side = face.side;
        int[] r = face.rects, o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = VeinWeb.DX[side], ny = VeinWeb.DY[side], nz = VeinWeb.DZ[side], hair = black ? HAIR : 0;
        int g = Math.min(255, Math.round(255 * shade[side]));
        int colour = Math.round(255 * strength) << 24 | g << 16 | g << 8 | g;
        float u0 = r[i] / 16f - hair, u1 = r[i + 2] / 16f + hair, v0 = r[i + 1] / 16f - hair, v1 = r[i + 3] / 16f + hair;
        for (int j = 0; j < 4; j++) {
            float u = j == 1 || j == 2 ? u1 : u0, v = j >= 2 ? v1 : v0;
            out.vertex(pose.pose(), o[0] + a[0] * u + b[0] * v + nx * lift, o[1] + a[1] * u + b[1] * v + ny * lift,
                            o[2] + a[2] * u + b[2] * v + nz * lift)
                    .color(colour)
                    .uv(builtWith.getU(Mth.clamp(u, INSET, 1 - INSET) * 16), builtWith.getV((1 - Mth.clamp(v, INSET, 1 - INSET)) * 16))
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(pose.normal(), nx, ny, nz).endVertex();
        }
    }

    /**
     * The faces on copies this frame, and those of the closing's blocks laid ({@link #LAID}), on the CPU: moved and
     * grown as each copy is, with the ragged runs down the sides it bares ({@link OilRide}), lifted off it, over its
     * depth bias as the web is ({@link LairVeins}), shown as much as their cells are (a laid block's by how far off it
     * is); quads drawn.
     */
    private static int drawRiding(Matrix4f view, Vec3 cam) {
        if (RIDING.isEmpty() && LAID.isEmpty()) {
            return 0;
        }
        PoseStack stack = RenderSystem.getModelViewStack();
        stack.pushPose();
        stack.last().pose().set(view);
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        int quads = 0;
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        for (int pass = 0; pass < 2; pass++) {
            RenderType type = pass == 0 ? RenderType.solid() : LairType.darkening();
            VertexConsumer out = LairType.into(buffers, type);
            for (int f = 0, n = RIDING.size() + LAID.size(); f < n; f++) {
                Face face = f < RIDING.size() ? RIDING.get(f) : LAID.get(f - RIDING.size());
                Cell cell = f < RIDING.size() ? face.cell : null;
                WorldLairClient.Known k = cell != null ? cell.lair.known : face.in;
                double ox = k.x + face.x - cam.x, oy = k.y + face.y - cam.y, oz = k.z + face.z - cam.z;
                double far = Math.sqrt(ox * ox + oy * oy + oz * oz);
                float off = LIFT * Math.max(1f, (float) far / LIFT_DISTANCE);
                float black = cell != null ? cell.black : fade(far, FAR), wet = cell != null ? cell.wet : fade(far, NEAR);
                for (int t = 0, at = 0; t < 3; t++) {
                    // The black of a whole cell solid; the black of one fading, and the wet tones, over the ground.
                    float strength = t == 0 ? black >= 1 ? 1 : black : STRENGTH[t] * wet;
                    boolean here = (pass == 0) == (t == 0 && black >= 1) && strength > 0;
                    if (here && face.copy != null && face.count[t] > 0) {
                        java.util.Arrays.fill(RUN_ROWS, 0);
                        OilRide.rows(face.rects, at, face.count[t], RUN_ROWS, 0);
                        quads += OilRide.runs(out, null, RUN_ROWS, 0, k.x + face.x, k.y + face.y, k.z + face.z,
                                face.side, face.copy, ox, oy, oz, off, Math.round(255 * strength), builtWith, face.light);
                    }
                    for (int r = 0; r < face.count[t]; r++, at += 4) {
                        if (here) {
                            quad(out, face, ox, oy, oz, at, off, strength, t == 0, builtWith, face.copy);
                            quads++;
                            for (DeformationRenderer.Copy seam : face.seams) {
                                quad(out, face, ox, oy, oz, at, off, strength, t == 0, builtWith, seam);
                                quads++;
                            }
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
        return quads;
    }

    /**
     * Builds the cell nearest the camera whose oil is not kept yet or has changed, if it is within {@link #FAR} and
     * {@link #BUILD_AHEAD} of it: one a frame at most.
     */
    private static void buildNearest(ClientLevel level, Vec3 cam, TextureAtlasSprite oil, double now,
                                     BlockPos.MutableBlockPos pos) {
        Cell nearest = null;
        double best = (FAR + BUILD_AHEAD) * (FAR + BUILD_AHEAD), far;
        for (Lair lair : LAIRS.values()) {
            if (lair.cells == null || lair.verdict != PAINTED || lair.known.level != level) {
                continue;
            }
            for (Cell cell : lair.cells) {
                if ((!cell.built || cell.stale) && (far = cell.far(cam)) < best) {
                    best = far;
                    nearest = cell;
                }
            }
        }
        if (nearest == null) {
            return;
        }
        if (building == null) {
            building = new BufferBuilder(1 << 18);
        }
        BufferBuilder buffer = building;
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        // Under a pack the wet tones' strengths pick their places on the row of greys; the black keeps its place on the
        // atlas, for where its cell is seen whole it is drawn solid, the atlas bound: at the row's place it took an
        // empty texel of the atlas, which Complementary drops, and the black was gone but for its wet edges (the owner,
        // 2026-12-20: «весь мазут черный в логове стал прозрачным»).
        VertexConsumer wet = builtPack ? new LairType.Shade(buffer) : buffer;
        List<Face> faces = nearest.faces;
        int n = faces.size(), quads = 0;
        for (Face face : faces) {
            look(level, nearest.lair.known, face, pos);
        }
        for (int t = 0; t < 3; t++) {
            for (int i = 0; i < n; i++) {
                Face face = faces.get(i);
                nearest.starts[t][i] = quads;
                int at = 4 * (t == 0 ? 0 : t == 1 ? face.count[0] : face.count[0] + face.count[1]);
                for (int r = 0; face.shown && r < face.count[t]; r++, at += 4) {
                    quad(t == 0 ? buffer : wet, face, face.x, face.y, face.z, at, LIFT, STRENGTH[t], t == 0, oil, null);
                    quads++;
                }
            }
            nearest.starts[t][n] = quads;
        }
        BufferBuilder.RenderedBuffer mesh = buffer.endOrDiscardIfEmpty();
        if (mesh == null && nearest.gpu != null) {
            nearest.gpu.close();
            nearest.gpu = null;
        } else if (mesh != null) {
            if (nearest.gpu == null) {
                nearest.gpu = new VertexBuffer(VertexBuffer.Usage.STATIC);
            }
            nearest.gpu.bind();
            nearest.gpu.upload(mesh);
            VertexBuffer.unbind();
        }
        if (Double.isNaN(nearest.builtAt)) {
            // Built out of sight ahead of the camera it is there in full when it comes in reach; where it is seen
            // already (the lair just told, come into by a door or a command), it comes in over a second.
            nearest.builtAt = Math.sqrt(best) > FAR ? now - COME_IN : now;
        }
        nearest.built = true;
        nearest.stale = false;
    }

    /**
     * The texels {@code rects[i]..rects[i + 3]} of {@code face} ({u0, v0, u1, v1} on the face's grid as
     * {@link SwallowBlots} lays it) on its block at (ox, oy, oz), {@code off} off the face, in the oil's texture where
     * they lie, covering what is under them by {@code strength}; on the copy of the block if the ground lifts it (null:
     * on the block). Past an outer edge of the block by twice the lift, where the paint goes on round it: two faces each
     * a hair off its own plane left a thin line of the bare block's edge between them (as the mouth's stain, LairPaint).
     * The {@code black} a hair over its other edges too: where it met the wet tones (drawn by another shader) their
     * edges parted by a hair, and the bare block showed in single pixels along them (the owner, 2026-11-27).
     */
    private static void quad(VertexConsumer out, Face face, double ox, double oy, double oz, int i, float off,
                             float strength, boolean black, TextureAtlasSprite sprite, DeformationRenderer.Copy copy) {
        int side = face.side, light = face.light;
        int[] r = face.rects, o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = VeinWeb.DX[side], ny = VeinWeb.DY[side], nz = VeinWeb.DZ[side], grown = 1;
        if (copy != null) {
            ox += copy.dx();
            oy += copy.dy();
            oz += copy.dz();
            grown = 1 + 2 * copy.grow();
        }
        int g = Math.min(255, Math.round(255 * shade[side]));
        int colour = Math.round(255 * strength) << 24 | g << 16 | g << 8 | g;
        float hair = black ? HAIR : 0;
        float u0 = r[i] == 0 && (face.round & 1) != 0 ? -2 * off : r[i] / 16f - hair;
        float u1 = r[i + 2] == 16 && (face.round & 2) != 0 ? 1 + 2 * off : r[i + 2] / 16f + hair;
        float v0 = r[i + 1] == 0 && (face.round & 4) != 0 ? -2 * off : r[i + 1] / 16f - hair;
        float v1 = r[i + 3] == 16 && (face.round & 8) != 0 ? 1 + 2 * off : r[i + 3] / 16f + hair;
        for (int j = 0; j < 4; j++) {
            float u = j == 1 || j == 2 ? u1 : u0, v = j >= 2 ? v1 : v0;
            double x = 0.5 + (o[0] + a[0] * u + b[0] * v - 0.5) * grown + nx * off;
            double y = 0.5 + (o[1] + a[1] * u + b[1] * v - 0.5) * grown + ny * off;
            double z = 0.5 + (o[2] + a[2] * u + b[2] * v - 0.5) * grown + nz * off;
            put(out, (float) (ox + x), (float) (oy + y), (float) (oz + z), colour,
                    sprite.getU(Mth.clamp(u, INSET, 1 - INSET) * 16), sprite.getV((1 - Mth.clamp(v, INSET, 1 - INSET)) * 16),
                    OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        }
    }

    private static final int[] RUN_ROWS = new int[16];

    /** A Direction's ordinal by its step. */
    static int side(int dx, int dy, int dz) {
        for (int k = 0; k < 6; k++) {
            if (VeinWeb.DX[k] == dx && VeinWeb.DY[k] == dy && VeinWeb.DZ[k] == dz) {
                return k;
            }
        }
        return 0;
    }

    /** Frees a lair's vertex buffers (built again if wanted); true. */
    private static boolean close(Lair lair) {
        for (Cell cell : lair.cells == null ? new Cell[0] : lair.cells) {
            if (cell.gpu != null) {
                cell.gpu.close();
                cell.gpu = null;
            }
            cell.built = false;
        }
        return true;
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }
}
