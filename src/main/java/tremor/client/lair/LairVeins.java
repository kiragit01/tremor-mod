package tremor.client.lair;

import java.util.ArrayList;
import java.util.Comparator;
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
import com.mojang.math.Axis;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import tremor.Tremor;
import tremor.block.LairHeartBlock;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.LairShape;
import tremor.core.shape.SwallowBlots;
import tremor.core.path.PathMap;
import tremor.client.hollow.VeinWeb;

/**
 * Draws the veins and the heart of the lairs in the world this client knows ({@link WorldLairClient}). The veins are
 * the creature's web ({@link VeinMesh}, the hollow's web) over every face of the lair's rock, the descent, the
 * passages, the caves and their domes alike: hard pixels on the world's grid just off the real faces, each texel taking
 * the flesh texture's own pixel where it lies, lit by the place's own light. On each beat of the heart its light runs
 * out through the web from the heart by way, at {@link #SPEED}, into every passage and cave: the texels it is passing
 * are lit (the lit texture at full light, its tail sparser and dimmer, fainter far from the heart), each strand a
 * little out of step; so the way shows only in where the light comes from. Where the ground breathes (a sleeper's
 * swelling, the small ones rising) the web lies on the copy of its block, moved and grown as the copy is, never under
 * it. Drawn only where the eyes can see it: in the camera's sight, facing it, and not behind rock (a cell of the lair
 * much farther from the player by its ways than in a straight line); a face whose block is gone or covered (the lair
 * closing) is left out. The web at rest is kept on the GPU ({@link Cell}): built once a 16-block cell of the lair, again
 * only when a face of it changes, each frame handed only the runs of faces to draw (a face on a copy under its copy's
 * own matrix); the beat's light is laid on the CPU each frame. The heart is drawn here too, since it beats by the same
 * clock: the node in a clump of flesh, swelling with each beat. Render thread.
 */
public final class LairVeins {
    private static final ResourceLocation FLESH = new ResourceLocation(Tremor.MODID, "block/lair_vein"),
            DIM = new ResourceLocation(Tremor.MODID, "block/lair_vein_dim"),
            LIT = new ResourceLocation(Tremor.MODID, "block/lair_vein_lit");
    /** The pulse runs out along the veins this fast (blocks a second). */
    public static final double SPEED = 8;
    /** A beat's light, its head and its tail, is this long (blocks). */
    private static final float TAIL = 2.4f;
    /** The beat's light is drawn this far from the camera at most (blocks); the web at rest this far, its dark texels this far. */
    // The owner, 2026-11-23: the web seen farther, the whole lair's place at once (it was 20 at rest, 12 its dark texels).
    private static final double FAR = 72, REST_FAR = 48, RIM_FAR = 24;
    /**
     * The way out (the owner, 2026-11-22: running out, nobody knows which way): while the lair closes, a pulse runs
     * from whoever carries its node along the web toward the mouth every OUT_EVERY ticks, as far as OUT_AHEAD blocks of
     * way; down the ways, so out of a dead end and never into one.
     */
    private static final double OUT_AHEAD = 16;
    private static final int OUT_EVERY = 30;
    /**
     * A won lair's web dries away (the owner, 2026-11-26: it stayed round a won lair's mouth for good; let it go bit by
     * bit): from its farthest strands back toward the heart this many blocks of way a day, strand by strand, so the
     * mouth's bowl from the strands on the meadow down to where the way goes down in about three days, its throat after
     * ({@link VeinMesh.Face#dry}; the deep lair, shut and unseen, last, over weeks).
     */
    private static final float DRY_PACE = tremor.core.lair.LairWeb.DRY_PACE;
    /** How far a texel lies out of its face (blocks), more far off, as the lair's stain. */
    private static final float LIFT = 0.003f, LIFT_DISTANCE = 16;
    /** A face is looked at again (is its block there, is it open, what light falls on it) every this many frames. */
    private static final int LOOK_EVERY = 20;
    /** A strand's dark texels keep this much of the flesh's colour (its bright ones all of it). */
    private static final float RIM = 0.55f;
    /**
     * What the eyes can see: the ways of the lair the player is in or near are walked from the player's cell (or the
     * nearest of its air within {@link #SEE_REACH} blocks) this far round, on a worker; a cell is behind rock when its
     * way is longer than {@link #SEE_RATIO} times the straight line to it, and a little more.
     */
    private static final int SEE_XZ = 32, SEE_Y = 16, SEE_REACH = 24;
    private static final double SEE_RATIO = 1.45, SEE_SLACK = 2.5;

    private static int frame;
    /** Tests only ({@code probe web-edge-off}): the rectangles not drawn out past a face's edges, as before. */
    public static boolean edgeless;
    /** Where the camera looks this frame. */
    private static org.joml.Vector3f look = new org.joml.Vector3f(0, 0, 1);
    private static long logNanos, logMost, logQuads, logFrames;
    private static final float[] shade = new float[6];
    /** A face's lit texels by look (lit, dim, flesh), as rows of the face's grid, and as rectangles. */
    private static final int[] LIT_ROWS = new int[3 * 16], LIT_RECTS = new int[4 * 256];
    private static final List<java.lang.management.GarbageCollectorMXBean> COLLECTORS =
            java.lang.management.ManagementFactory.getGarbageCollectorMXBeans();
    /** The ways round the player: of which lair, the walk, how far its start is from the player, and the next one. */
    private static WorldLairClient.Known seenIn;
    private static PathMap seen;
    private static double seenGap;
    private static CompletableFuture<Object[]> seeing;
    private static int seenX = Integer.MIN_VALUE, seenY, seenZ;
    /** The web at rest kept on the GPU, by lair, and the cells drawn from it this frame. */
    private static final Map<WorldLairClient.Known, Cell[]> CELLS = new IdentityHashMap<>();
    private static final List<Cell> KEPT = new ArrayList<>();
    /** Whether the faces on the ground's copies are drawn from the cells this frame, each under its own matrix. */
    private static boolean moving;
    /** Where the cells are built, and the flesh's sprite they were built in (another after a resource reload). */
    private static BufferBuilder building;
    private static TextureAtlasSprite builtWith;
    /** A cell is built once the camera is this much farther than {@link #REST_FAR} from it (blocks): before it shows. */
    private static final double BUILD_AHEAD = 12;
    /** A cell holds this many faces at most (a 16-block cell of more is kept in parts): one is built in a frame. */
    private static final int PART = 96;

    /**
     * A 16-block cell of a lair's web at rest (or a part of one, {@link #PART}), kept on the GPU: its faces' rectangles
     * at rest in face order, the strands' bright texels and then their dark ones, in the lair's own blocks, each face
     * looked at anew as it is built; built again only once a face of it has changed (its block gone or covered, its
     * light, its edges). Each frame only the runs of the faces drawn are handed to the GPU, a face on the copy of its
     * block under that copy's matrix; the whole cell while it waits to be built again is drawn on the CPU as it always was.
     */
    private static final class Cell {
        final WorldLairClient.Known known;
        final int x, y, z;
        final List<VeinMesh.Face> faces;
        /** How far along the ways from the heart its faces' texels lie, the least and the most (blocks). */
        final float least, most;
        VertexBuffer gpu;
        boolean built, stale;
        /** Where each face's bright quads start, and its dark ones; one more each: where the next part starts. */
        final int[] middle, rim;
        /** This frame's runs of quads drawn from the GPU, {from, to} each: of bright texels, and of dark ones. */
        final IntArrayList bright = new IntArrayList(), dark = new IntArrayList();
        /** This frame's faces on copies drawn from the GPU: {face, its dark texels too, dx, dy, dz, grown, off} each. */
        final it.unimi.dsi.fastutil.floats.FloatArrayList moved = new it.unimi.dsi.fastutil.floats.FloatArrayList();

        Cell(WorldLairClient.Known known, int x, int y, int z, List<VeinMesh.Face> faces) {
            this.known = known;
            this.x = x;
            this.y = y;
            this.z = z;
            this.faces = faces;
            middle = new int[faces.size() + 1];
            rim = new int[faces.size() + 1];
            float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
            for (VeinMesh.Face face : faces) {
                lo = Math.min(lo, face.least);
                hi = Math.max(hi, face.most);
            }
            least = lo;
            most = hi;
        }

        /** Face {@code i}'s strands at rest drawn from the GPU this frame, their dark texels too if {@code rims}; quads. */
        int show(int i, boolean rims) {
            return run(bright, middle[i], middle[i + 1]) + (rims ? run(dark, rim[i], rim[i + 1]) : 0);
        }

        /**
         * The same for a face on the copy of its block: drawn from the GPU under its own matrix, moved and grown as the
         * copy is and {@code off} off it, as {@link #quad} lays it there.
         */
        int move(int i, boolean rims, tremor.client.render.DeformationRenderer.Copy copy, float off) {
            moved.add(i);
            moved.add(rims ? 1 : 0);
            moved.add((float) copy.dx());
            moved.add((float) copy.dy());
            moved.add((float) copy.dz());
            moved.add(1 + 2 * copy.grow());
            moved.add(off);
            return middle[i + 1] - middle[i] + (rims ? rim[i + 1] - rim[i] : 0);
        }

        private static int run(IntArrayList runs, int from, int to) {
            int n = runs.size();
            if (from == to) {
                return 0;
            } else if (n > 0 && runs.getInt(n - 1) == from) {
                runs.set(n - 1, to);
            } else {
                runs.add(from);
                runs.add(to);
            }
            return to - from;
        }

        /** How far the camera is from the cell's blocks, squared. */
        double far(Vec3 cam) {
            double dx = Math.max(0, Math.max(known.x + 16 * x - cam.x, cam.x - known.x - 16 * x - 16));
            double dy = Math.max(0, Math.max(known.y + 16 * y - cam.y, cam.y - known.y - 16 * y - 16));
            double dz = Math.max(0, Math.max(known.z + 16 * z - cam.z, cam.z - known.z - 16 * z - 16));
            return dx * dx + dy * dy + dz * dz;
        }
    }

    private LairVeins() {
    }

    // ---- drawing ----

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        // The cells of a lair this client no longer knows (gone, or of another level) let go.
        CELLS.entrySet().removeIf(e -> !WorldLairClient.KNOWN.containsValue(e.getKey()) && close(e.getValue()));
        CARRIED.keySet().removeIf(k -> !WorldLairClient.KNOWN.containsValue(k));
        if (WorldLairClient.KNOWN.isEmpty() || mc.level == null) {
            return;
        }
        frame++;
        double now = mc.level.getGameTime() + event.getPartialTick();
        var atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite flesh = atlas.getSprite(FLESH), dim = atlas.getSprite(DIM), lit = atlas.getSprite(LIT);
        if (flesh != builtWith) { // the atlas made anew: every cell built again in its pixels
            CELLS.values().forEach(LairVeins::close);
            CELLS.clear();
            builtWith = flesh;
        }
        boolean whole = tremor.core.depth.DepthFilm.whole; // a film's check: all of it drawn as before the cells
        ShaderInstance solid = net.minecraft.client.renderer.GameRenderer.getRendertypeSolidShader();
        moving = solid != null && solid.MODEL_VIEW_MATRIX != null; // faces on copies drawn from the cells too
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = mc.level.getShade(d, true);
        }
        Vec3 cam = event.getCamera().getPosition();
        see(mc.level, cam);
        // A rare stir of the web (VineStir): its face's cell built again as it changes.
        Object stirred = VineStir.frame(mc.level.getGameTime());
        if (stirred != null) {
            ((Cell) stirred).stale = true;
        }
        look = event.getCamera().getLookVector();
        Frustum frustum = event.getFrustum();
        // The web drawn as it is under the frame's matrix; the hearts below under their own (as the lair's stain is).
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.last().pose().set(event.getPoseStack().last().pose());
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands (as the lair's stain is, and why).
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        Matrix4f m = event.getPoseStack().last().pose();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        long began = System.nanoTime(), collections = collections();
        int quads = 0;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != mc.level || !known.near(cam.x, cam.y, cam.z, FAR)) {
                continue;
            }
            VeinMesh mesh = known.veins();
            if (mesh == null) {
                continue; // still being worked out
            }
            PathMap ways = seenIn == known ? seen : null;
            double outFrom = carrier(mc, known, mesh);
            int cx = (int) Math.floor(cam.x - known.x) >> 4, cy = (int) Math.floor(cam.y - known.y) >> 4,
                    cz = (int) Math.floor(cam.z - known.z) >> 4, reach = (int) Math.ceil(FAR / 16);
            for (Cell cell : CELLS.computeIfAbsent(known, k -> cells(k, mesh))) {
                int x = cell.x, y = cell.y, z = cell.z;
                if (Math.abs(x - cx) > reach || Math.abs(y - cy) > reach || Math.abs(z - cz) > reach
                        || !frustum.isVisible(new AABB(known.x + 16 * x - 1, known.y + 16 * y - 1, known.z + 16 * z - 1,
                        known.x + 16 * x + 17, known.y + 16 * y + 17, known.z + 16 * z + 17))) {
                    continue;
                }
                double away = cell.far(cam);
                if (ways == null ? away > 9 : away > (REST_FAR + 1) * (REST_FAR + 1) && Double.isNaN(outFrom)
                        && known.sinceBeat(now - cell.least * (20 / SPEED)) * SPEED / 20 > TAIL + (cell.most - cell.least)) {
                    continue; // none of its faces would be drawn (as draw would find them: all behind rock, or dark)
                }
                boolean kept = !whole && cell.built && !cell.stale;
                for (int i = 0; i < cell.faces.size(); i++) {
                    quads += draw(out, mc.level, cell, i, kept, now, cam, flesh, dim, lit, pos, ways, outFrom);
                }
                if (!cell.bright.isEmpty() || !cell.dark.isEmpty() || !cell.moved.isEmpty()) {
                    KEPT.add(cell);
                }
            }
            quads += carried(out, mc.level, known, cam, flesh, pos);
        }
        VineStir.begin(mc.level.getGameTime());
        // The copies' own depth bias (DeformationRenderer's polygon offset): on a copy, the lift alone lost to it.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        drawKept(m, cam);
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.setIdentity();
        RenderSystem.applyModelViewMatrix();
        out = buffers.getBuffer(RenderType.solid());
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level == mc.level && known.near(cam.x, cam.y, cam.z, FAR)) {
                heart(out, m, mc.level, known, now, cam);
                LairGrip.draw(out, m, mc.level, known, now, cam);
            }
        }
        buffers.endBatch(RenderType.solid());
        LairGrip.drawCracking(); // over the grip just drawn
        view.popPose();
        RenderSystem.applyModelViewMatrix();
        if (!whole) {
            buildNearest(mc.level, cam, flesh, pos);
        }
        long spent = System.nanoTime() - began;
        WorldLairClient.drawn(quads, spent, collections() != collections);
        if (quads > 0) {
            logNanos += spent;
            logMost = Math.max(logMost, spent);
            logQuads += quads;
            if (++logFrames == 300) {
                Tremor.LOGGER.info("Lair web: {} ms a frame on average, {} ms at most, {} quads a frame",
                        String.format(java.util.Locale.ROOT, "%.3f", logNanos / 300e6),
                        String.format(java.util.Locale.ROOT, "%.3f", logMost / 1e6), logQuads / 300);
                logNanos = logMost = logQuads = logFrames = 0;
            }
        }
    }

    /** Garbage collections so far: a frame in which one ran was stopped by it, not slowed by the web. */
    private static long collections() {
        long n = 0;
        for (java.lang.management.GarbageCollectorMXBean c : COLLECTORS) {
            n += c.getCollectionCount();
        }
        return n;
    }

    /**
     * Walks the ways round the player again, on a worker, once the camera is in another cell: in the lair the player is
     * in, from the player's cell, or from the nearest of a lair's air within {@link #SEE_REACH}; none: nothing of the
     * lairs is seen (they lie under the ground).
     */
    private static void see(ClientLevel level, Vec3 cam) {
        if (seeing != null && seeing.isDone()) {
            Object[] walked = seeing.join();
            seenIn = (WorldLairClient.Known) walked[0];
            seen = (PathMap) walked[1];
            seenGap = (double) walked[2];
            seeing = null;
        }
        int px = (int) Math.floor(cam.x), py = (int) Math.floor(cam.y), pz = (int) Math.floor(cam.z);
        if (seeing != null || px == seenX && py == seenY && pz == seenZ) {
            return;
        }
        seenX = px;
        seenY = py;
        seenZ = pz;
        WorldLairClient.Known near = null;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level == level && known.near(cam.x, cam.y, cam.z, SEE_REACH)) {
                near = known;
            }
        }
        if (near == null) {
            seenIn = null;
            seen = null;
            return;
        }
        WorldLairClient.Known known = near;
        LairShape shape = known.shape();
        int lx = px - known.x, ly = py - known.y, lz = pz - known.z;
        // Under the open sky the lair is seen through its mouth only: the nearest of its air may lie under the ground
        // there, and walked from that its bowl was all behind rock (the owner, 2026-11-26: from one side of a lair's
        // bowl its whole web was gone).
        boolean open = level.canSeeSky(new BlockPos(px, py, pz)) && shape.air(0, 0, 0);
        seeing = CompletableFuture.supplyAsync(() -> {
            int sx = lx, sy = shape.air(lx, ly, lz) ? ly : ly - 1, sz = lz;
            double gap = 0;
            if (!shape.air(sx, sy, sz) && open) {
                sx = 0;
                sy = 0;
                sz = 0;
                gap = Math.sqrt((double) lx * lx + (double) ly * ly + (double) lz * lz);
            } else if (!shape.air(sx, sy, sz)) {
                double best = SEE_REACH * SEE_REACH;
                for (long key : shape.air.keySet()) {
                    int[] c = LairShape.cell(key);
                    double d = (c[0] - lx) * (c[0] - lx) + (c[1] - ly) * (c[1] - ly) + (c[2] - lz) * (double) (c[2] - lz);
                    if (d < best) {
                        best = d;
                        sx = c[0];
                        sy = c[1];
                        sz = c[2];
                    }
                }
                if (!shape.air(sx, sy, sz)) {
                    return new Object[]{known, null, 0.0};
                }
                gap = Math.sqrt(best);
            }
            PathMap.Cells air = shape::air;
            return new Object[]{known, PathMap.walk(air, sx - SEE_XZ, sy - SEE_Y, sz - SEE_XZ, sx + SEE_XZ,
                    sy + SEE_Y, sz + SEE_XZ, sx, sy, sz), gap};
        }, Util.backgroundExecutor());
    }

    /**
     * One face's web, face {@code index} of {@code cell}: as its few rectangles while no beat's light is on it (from the
     * cell's buffer if {@code kept}), texel by texel while one passes; nothing if it faces away, lies behind rock by
     * {@code ways} (the ways round the player in this lair; null: none walked, all of it behind the ground), or its block
     * is gone. The way out's pulse ({@link #OUT_EVERY}) runs from {@code outFrom}, its carrier's way to the mouth (NaN:
     * none).
     */
    private static int draw(VertexConsumer out, ClientLevel level, Cell cell, int index, boolean kept, double now,
                            Vec3 cam, TextureAtlasSprite flesh, TextureAtlasSprite dim, TextureAtlasSprite lit,
                            BlockPos.MutableBlockPos pos, PathMap ways, double outFrom) {
        WorldLairClient.Known known = cell.known;
        VeinMesh.Face face = cell.faces.get(index);
        int side = face.side, wx = known.x + face.x, wy = known.y + face.y, wz = known.z + face.z;
        double cx = wx + 0.5 + 0.5 * VeinWeb.DX[side] - cam.x, cy = wy + 0.5 + 0.5 * VeinWeb.DY[side] - cam.y;
        double cz = wz + 0.5 + 0.5 * VeinWeb.DZ[side] - cam.z, far = cx * cx + cy * cy + cz * cz;
        if (far > FAR * FAR || cx * VeinWeb.DX[side] + cy * VeinWeb.DY[side] + cz * VeinWeb.DZ[side] > 0.01) {
            return 0;
        }
        double ticksPerBlock = 20 / SPEED;
        boolean rest = far <= REST_FAR * REST_FAR;
        // The latest beat whose light has come as far as the face's nearest texel, and how far it has run on since. Each
        // of its texels' latest beat lies between that one and the farthest texel's (the same beat but while a beat's
        // front crosses the face): looked for there only, not through all the beats kept for every texel.
        int nearBeat = known.beatAt(now - face.least * ticksPerBlock);
        double sinceNear = known.since(now - face.least * ticksPerBlock, nearBeat);
        boolean beat = sinceNear * SPEED / 20 <= TAIL + (face.most - face.least);
        double toFace = outFrom - face.out, since = now - toFace * ticksPerBlock;
        double outAlong = (since - OUT_EVERY * Math.floor(since / OUT_EVERY)) * SPEED / 20 / TAIL;
        boolean outBeat = toFace > 0 && toFace <= OUT_AHEAD && outAlong < 1; // false while NaN: no carrier
        double outStrength = outBeat ? VeinWeb.strength(toFace) : 0;
        if (!rest && !beat && !outBeat) {
            return 0; // nothing of it would be drawn: not looked at either
        }
        double line = Math.sqrt(far);
        if (line > 2) {
            double way = ways == null ? Double.NaN : ways.at(face.x + VeinWeb.DX[side] + 0.5,
                    face.y + VeinWeb.DY[side] + 0.5, face.z + VeinWeb.DZ[side] + 0.5);
            if (!(way <= SEE_RATIO * line + SEE_SLACK + seenGap)) {
                return 0;
            }
        }
        if (frame - face.looked >= LOOK_EVERY && look(level, known, face, pos)) {
            cell.stale = true; // built again soon; till then drawn here as it now is
            kept = false;
        }
        if (!face.shown) {
            return 0;
        }
        if (VineStir.looking && rest) {
            VineStir.offer(face, cell, cx, cy, cz, look.x(), look.y(), look.z());
        }
        // Where the ground breathes, on the copy of its block, moved and grown as the copy is: never under it.
        tremor.client.render.DeformationRenderer.Copy copy = tremor.client.render.DeformationRenderer.copy(wx, wy, wz);
        float off = LIFT * Math.max(1f, (float) line / LIFT_DISTANCE);
        double ox = wx - cam.x, oy = wy - cam.y, oz = wz - cam.z;
        int n = 0;
        if (rest && kept && copy == null) {
            n += cell.show(index, far <= RIM_FAR * RIM_FAR);
        } else if (rest && kept && moving) {
            n += cell.move(index, far <= RIM_FAR * RIM_FAR, copy, off);
        } else if (rest) {
            int[] middle = face.restMiddle, rim = face.restRim;
            for (int i = 0; i < middle.length; i += 4) {
                quad(out, side, ox, oy, oz, middle, i, off, face.light, 1, flesh, copy);
            }
            n += middle.length / 4;
            if (far <= RIM_FAR * RIM_FAR) { // farther off the dark texels show nothing in the lair's dark
                for (int i = 0; i < rim.length; i += 4) {
                    quad(out, side, ox, oy, oz, rim, i, off, face.light, RIM, flesh, copy);
                }
                n += rim.length / 4;
            }
        }
        if (rest && copy != null) {
            // Down the sides its copy shows past its neighbours, however the face itself was drawn; and on its seam's
            // copies (DeformationRenderer.seams), as on its own.
            float[] proud = tremor.client.render.DeformationRenderer.proud(wx, wy, wz, side, copy);
            boolean rims = far <= RIM_FAR * RIM_FAR;
            n += skirts(out, side, ox, oy, oz, face.restMiddle, off, face.light, 1, flesh, copy, proud);
            if (rims) {
                n += skirts(out, side, ox, oy, oz, face.restRim, off, face.light, RIM, flesh, copy, proud);
            }
            for (tremor.client.render.DeformationRenderer.Copy seam : tremor.client.render.DeformationRenderer.seams(wx, wy, wz)) {
                for (int i = 0; i < face.restMiddle.length; i += 4) {
                    quad(out, side, ox, oy, oz, face.restMiddle, i, off, face.light, 1, flesh, seam);
                }
                for (int i = 0; rims && i < face.restRim.length; i += 4) {
                    quad(out, side, ox, oy, oz, face.restRim, i, off, face.light, RIM, flesh, seam);
                }
                n += face.restMiddle.length / 4 + (rims ? face.restRim.length / 4 : 0);
            }
        }
        if (!beat && !outBeat) {
            return n; // no beat's light on it
        }
        int farBeat = known.beatAt(now - face.most * ticksPerBlock, -1, nearBeat); // an earlier time's: not a later one
        // The texels the light is passing, each over its texel at rest (a little farther off the face), in rectangles
        // of one look: the lit texture, the dim one, the flesh's own at the dark texels' tone. A stir's texels after
        // its own, each lit as its own texel nearest it.
        boolean any = false;
        int own = face.texels.length;
        for (int i = 0; i < own + face.extra.length; i++) {
            int t = i < own ? face.texels[i] : face.extra[i - own], at = i < own ? i : face.extraOf[i - own];
            if (i < own && !face.shows(i)) {
                continue;
            }
            // How far behind the light's front this texel is (blocks); past the tail it is at rest again.
            double when = now - face.arcs[at] * ticksPerBlock;
            double behind = known.since(when, known.beatAt(when, farBeat, nearBeat)) * SPEED / 20, along = behind / TAIL;
            double strength = face.strengths[at];
            if (outBeat && !(along >= 0 && along < 1)) {
                along = outAlong;
                strength = outStrength;
            }
            if (!(along >= 0 && along < 1)) {
                continue; // not in the light (as level would say, without working out its strength)
            }
            int glow = VeinWeb.level(along, t, strength);
            if (glow > 0) {
                LIT_ROWS[16 * (glow >= 5 ? 0 : glow >= 3 ? 1 : 2) + VeinWeb.v(t)] |= 1 << VeinWeb.u(t);
                any = true;
            }
        }
        for (int look = 0; any && look < 3; look++) {
            int count = SwallowBlots.rects(LIT_ROWS, 16 * look, LIT_RECTS);
            for (int k = 0; k < count; k++) {
                quad(out, side, ox, oy, oz, LIT_RECTS, 4 * k, 2 * off, LightTexture.FULL_BRIGHT, look < 2 ? 1 : RIM,
                        look == 0 ? lit : look == 1 ? dim : flesh, copy);
            }
            n += count;
        }
        return n;
    }

    /**
     * How far whoever carries the node of {@code known} is from its mouth by its ways (blocks) while it closes: the way
     * out's pulse runs from there. NaN if this client sees no carrier in its air: the node in its own player's pack, or
     * in another player's hand.
     */
    private static double carrier(Minecraft mc, WorldLairClient.Known known, VeinMesh mesh) {
        if (known.front <= 0 || mesh.mouth == null) {
            return Double.NaN;
        }
        for (net.minecraft.world.entity.player.Player p : mc.level.players()) {
            boolean has = p == mc.player ? p.getInventory().hasAnyMatching(s -> s.is(TremorBlocks.NODE_ITEM.get()))
                    : p.getMainHandItem().is(TremorBlocks.NODE_ITEM.get()) || p.getOffhandItem().is(TremorBlocks.NODE_ITEM.get());
            double d = has ? mesh.mouth.at(p.getX() - known.x, Math.floor(p.getY()) - known.y + 0.5, p.getZ() - known.z)
                    : Double.NaN;
            if (!Double.isNaN(d)) {
                return d;
            }
        }
        return Double.NaN;
    }

    /**
     * Looks at the face again: is its block there and open, what light falls on it, which of its edges lead onto no web,
     * how much of it has dried away; whether what is drawn of it changed.
     */
    private static boolean look(ClientLevel level, WorldLairClient.Known known, VeinMesh.Face face,
                                BlockPos.MutableBlockPos pos) {
        int side = face.side, wx = known.x + face.x, wy = known.y + face.y, wz = known.z + face.z, light = face.light;
        boolean shown = face.shown;
        face.looked = frame - (int) (Math.floorMod(BlockPos.asLong(wx, wy, wz) * 31, LOOK_EVERY));
        boolean solid = level.getBlockState(pos.set(wx, wy, wz)).isSolidRender(level, pos);
        pos.set(wx + VeinWeb.DX[side], wy + VeinWeb.DY[side], wz + VeinWeb.DZ[side]);
        float scraped = known.scraped(face, level.getGameTime());
        face.shown = solid && !level.getBlockState(pos).isSolidRender(level, pos) && scraped < 1;
        face.light = LevelRenderer.getLightColor(level, pos);
        int cut = face.shown ? cut(level, known, face, pos) : face.cut;
        float dry = dry(known, level.getGameTime());
        boolean dries = face.shown && dry != face.dry && face.dried(dry) != face.dried;
        boolean scrapes = face.shown && scraped != face.scraped;
        boolean changed = face.shown != shown || face.shown && (face.light != light || cut != face.cut || dries || scrapes);
        if (cut != face.cut) {
            face.cut(cut);
        }
        if (dries) {
            face.dry(dry);
        }
        if (scrapes) {
            face.scrape(scraped);
        }
        if (scraped > 0 && scraped < 1) {
            face.looked = frame - LOOK_EVERY; // looked at again next frame while the shears' cut thins it out
        }
        return changed;
    }

    /**
     * How far along the ways from the heart the web of {@code known} has dried back to at game time {@code now}
     * ({@link #DRY_PACE}; infinite while it is not won).
     */
    private static float dry(WorldLairClient.Known known, long now) {
        VeinMesh mesh = known.veins();
        return known.wonAt == Long.MIN_VALUE || mesh == null ? Float.POSITIVE_INFINITY
                : mesh.far - DRY_PACE * Math.max(0, now - known.wonAt) / 24000f;
    }

    /** A lair's cells of web, in the order its faces were always drawn in (by x, then y, then z, the parts in turn). */
    private static Cell[] cells(WorldLairClient.Known known, VeinMesh mesh) {
        List<Cell> cells = new ArrayList<>(mesh.cells.size());
        mesh.cells.forEach((key, faces) -> {
            int[] c = LairShape.cell(key);
            for (int from = 0; from < faces.size(); from += PART) {
                cells.add(new Cell(known, c[0], c[1], c[2], faces.subList(from, Math.min(faces.size(), from + PART))));
            }
        });
        cells.sort(Comparator.<Cell>comparingInt(c -> c.x).thenComparingInt(c -> c.y).thenComparingInt(c -> c.z));
        return cells.toArray(new Cell[0]);
    }

    /** Every lair's cells let go, to be made again from its veins (worked out anew). */
    static void forgetCells() {
        CELLS.values().forEach(LairVeins::close);
        CELLS.clear();
    }

    /** Frees the cells' vertex buffers (they are built again if wanted); true. */
    private static boolean close(Cell[] cells) {
        for (Cell cell : cells) {
            if (cell.gpu != null) {
                cell.gpu.close();
                cell.gpu = null;
            }
            cell.built = false;
        }
        return true;
    }

    /**
     * This frame's runs of the cells' web at rest, from their buffers, in the state the web at rest is drawn in on the
     * CPU, under the frame's matrix moved to each lair's mouth.
     */
    private static void drawKept(Matrix4f view, Vec3 cam) {
        if (KEPT.isEmpty()) {
            return;
        }
        RenderType solid = RenderType.solid();
        solid.setupRenderState();
        ShaderInstance shader = RenderSystem.getShader();
        VertexFormat.IndexType type = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS).type();
        WorldLairClient.Known at = null;
        Matrix4f lair = new Matrix4f(), face = new Matrix4f();
        for (Cell cell : KEPT) {
            if (shader != null && cell.gpu != null) {
                if (cell.known != at) {
                    at = cell.known;
                    lair.set(view).translate((float) (at.x - cam.x), (float) (at.y - cam.y), (float) (at.z - cam.z));
                    LairType.setDefaultUniforms(shader, VertexFormat.Mode.QUADS, lair, RenderSystem.getProjectionMatrix());
                    shader.apply();
                }
                cell.gpu.bind();
                runs(cell.bright, type);
                runs(cell.dark, type);
                // The faces on copies, each under the lair's matrix times its copy's: c + d + n off + grown (v - c - n lift).
                float[] m = cell.moved.elements();
                for (int k = 0; shader.MODEL_VIEW_MATRIX != null && k < cell.moved.size(); k += 7) {
                    int i = (int) m[k];
                    VeinMesh.Face f = cell.faces.get(i);
                    float nx = VeinWeb.DX[f.side], ny = VeinWeb.DY[f.side], nz = VeinWeb.DZ[f.side];
                    float x = f.x + 0.5f, y = f.y + 0.5f, z = f.z + 0.5f, grown = m[k + 5], off = m[k + 6];
                    face.set(lair).translate(x + m[k + 2] + nx * off, y + m[k + 3] + ny * off, z + m[k + 4] + nz * off)
                            .scale(grown).translate(-x - nx * LIFT, -y - ny * LIFT, -z - nz * LIFT);
                    shader.MODEL_VIEW_MATRIX.set(face);
                    shader.MODEL_VIEW_MATRIX.upload();
                    range(cell.middle[i], cell.middle[i + 1], type);
                    if (m[k + 1] != 0) {
                        range(cell.rim[i], cell.rim[i + 1], type);
                    }
                }
                if (shader.MODEL_VIEW_MATRIX != null && !cell.moved.isEmpty()) {
                    shader.MODEL_VIEW_MATRIX.set(lair);
                    shader.MODEL_VIEW_MATRIX.upload();
                }
            }
            cell.bright.clear();
            cell.dark.clear();
            cell.moved.clear();
        }
        if (shader != null) {
            shader.clear();
        }
        VertexBuffer.unbind();
        solid.clearRenderState();
        KEPT.clear();
    }

    /** Draws the runs of quads {from, to} of the buffer bound. */
    private static void runs(IntArrayList runs, VertexFormat.IndexType type) {
        for (int k = 0; k < runs.size(); k += 2) {
            range(runs.getInt(k), runs.getInt(k + 1), type);
        }
    }

    /** Draws quads {@code from} to {@code to} of the buffer bound. */
    private static void range(int from, int to, VertexFormat.IndexType type) {
        if (from < to) {
            GlStateManager._drawElements(GL11.GL_TRIANGLES, 6 * (to - from), type.asGLType, 6L * from * type.bytes);
        }
    }

    /**
     * Builds the cell nearest the camera whose web at rest is not kept yet or has changed, if it is within
     * {@link #REST_FAR} and {@link #BUILD_AHEAD} of it: one a frame at most, so that no frame waits on many.
     */
    private static void buildNearest(ClientLevel level, Vec3 cam, TextureAtlasSprite flesh,
                                     BlockPos.MutableBlockPos pos) {
        Cell nearest = null;
        double best = (REST_FAR + BUILD_AHEAD) * (REST_FAR + BUILD_AHEAD), far;
        for (Cell[] cells : CELLS.values()) {
            for (Cell cell : cells) {
                if ((!cell.built || cell.stale) && cell.known.level == level && (far = cell.far(cam)) < best) {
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
        List<VeinMesh.Face> faces = nearest.faces;
        int n = faces.size(), quads = 0;
        for (VeinMesh.Face face : faces) {
            look(level, nearest.known, face, pos);
        }
        for (int i = 0; i < n; i++) {
            nearest.middle[i] = quads;
            quads += rest(buffer, faces.get(i), faces.get(i).restMiddle, 1, flesh);
        }
        nearest.middle[n] = quads;
        for (int i = 0; i < n; i++) {
            nearest.rim[i] = quads;
            quads += rest(buffer, faces.get(i), faces.get(i).restRim, RIM, flesh);
        }
        nearest.rim[n] = quads;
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
        nearest.built = true;
        nearest.stale = false;
    }

    /**
     * A face's rectangles at rest {@code rects} into a cell's buffer, as {@link #draw} lays them on its block (in the
     * lair's own blocks, {@link #LIFT} off it), if it is shown; how many.
     */
    private static int rest(VertexConsumer out, VeinMesh.Face face, int[] rects, float tone, TextureAtlasSprite flesh) {
        if (!face.shown) {
            return 0;
        }
        for (int i = 0; i < rects.length; i += 4) {
            quad(out, face.side, face.x, face.y, face.z, rects, i, LIFT, face.light, tone, flesh, null);
        }
        return rects.length / 4;
    }

    /**
     * Which of a face's edges (bits: the low and the high u, the low and the high v) lead onto no web where the rock
     * goes on as it really is: the face a strand would carry on onto (round a hollow corner, on over the next block,
     * or round the block's own edge) has none, the lair meeting a natural cave or a structure there, or a face gone.
     */
    private static int cut(ClientLevel level, WorldLairClient.Known known, VeinMesh.Face face,
                           BlockPos.MutableBlockPos pos) {
        VeinMesh mesh = known.veins();
        int s = face.side, nx = VeinWeb.DX[s], ny = VeinWeb.DY[s], nz = VeinWeb.DZ[s], cut = 0;
        for (int e = 0; e < 4; e++) {
            int[] axis = e < 2 ? SwallowBlots.AXIS_U[s] : SwallowBlots.AXIS_V[s];
            int sign = e % 2 == 0 ? -1 : 1, dx = sign * axis[0], dy = sign * axis[1], dz = sign * axis[2];
            int x = face.x, y = face.y, z = face.z;
            VeinMesh.Face on;
            if (solid(level, known, x + nx + dx, y + ny + dy, z + nz + dz, pos)) {
                on = mesh.at(x + nx + dx, y + ny + dy, z + nz + dz, side(-dx, -dy, -dz));
            } else if (solid(level, known, x + dx, y + dy, z + dz, pos)) {
                on = mesh.at(x + dx, y + dy, z + dz, s);
            } else {
                on = mesh.at(x, y, z, side(dx, dy, dz));
            }
            if (on == null || known.scraped(on, level.getGameTime()) > 0) {
                cut |= 1 << e; // a face the shears took its web off thins its neighbours' strands out toward it too
            }
        }
        return cut;
    }

    /** Whether the block at (x, y, z) of the lair (from its mouth) is whole rock as it stands now. */
    private static boolean solid(ClientLevel level, WorldLairClient.Known known, int x, int y, int z,
                                 BlockPos.MutableBlockPos pos) {
        return level.getBlockState(pos.set(known.x + x, known.y + y, known.z + z)).isSolidRender(level, pos);
    }

    /** The side (Direction ordinal) that looks along (dx, dy, dz). */
    private static int side(int dx, int dy, int dz) {
        int k = 0;
        while (VeinWeb.DX[k] != dx || VeinWeb.DY[k] != dy || VeinWeb.DZ[k] != dz) {
            k++;
        }
        return k;
    }

    /**
     * The texels {@code r[i]..r[i + 3]} ({u0, v0, u1, v1} on the face's grid as {@link SwallowBlots} lays it) of face
     * {@code side} of the block at (ox, oy, oz) from the camera, {@code off} off the face, in the texture's own pixels
     * there, its colour times {@code tone}; on the copy of the block if the ground lifts it (null: on the block).
     */
    private static void quad(VertexConsumer out, int side, double ox, double oy, double oz, int[] r, int i,
                             float off, int light, float tone, TextureAtlasSprite sprite,
                             tremor.client.render.DeformationRenderer.Copy copy) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = VeinWeb.DX[side], ny = VeinWeb.DY[side], nz = VeinWeb.DZ[side], grown = 1;
        if (copy != null) {
            ox += copy.dx();
            oy += copy.dy();
            oz += copy.dz();
            grown = 1 + 2 * copy.grow();
        }
        int g = Math.min(255, Math.round(255 * shade[side] * tone));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        // A rectangle on a face's edge drawn out past it by the lift and a hair: lifted off its face, it would end short
        // of the next face's round a block's outer edge, and the block's edge showed between them as a dotted line of
        // bright pixels (round a hollow edge the overhang lies behind the rock). The texture as it is.
        float over = edgeless ? 0 : off + 0.001f;
        for (int j = 0; j < 4; j++) {
            int ru = j == 1 || j == 2 ? r[i + 2] : r[i], rv = j >= 2 ? r[i + 3] : r[i + 1];
            float u = ru / 16f, v = rv / 16f;
            float pu = u + (ru == 0 ? -over : ru == 16 ? over : 0), pv = v + (rv == 0 ? -over : rv == 16 ? over : 0);
            double x = 0.5 + (o[0] + a[0] * pu + b[0] * pv - 0.5) * grown + nx * off;
            double y = 0.5 + (o[1] + a[1] * pu + b[1] * pv - 0.5) * grown + ny * off;
            double z = 0.5 + (o[2] + a[2] * pu + b[2] * pv - 0.5) * grown + nz * off;
            put(out, (float) (ox + x), (float) (oy + y), (float) (oz + z), colour, sprite.getU(u * 16), sprite.getV(v * 16),
                    OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        }
    }

    /**
     * The rectangles {@code r} of face {@code side} where they reach its edges, down the sides of its copy that stand out
     * past the blocks beside it ({@code proud}, {@link tremor.client.render.DeformationRenderer#proud}): the edge's
     * texels down each strip, as {@link #quad} lays the face's; quads drawn.
     */
    private static int skirts(VertexConsumer out, int side, double ox, double oy, double oz, int[] r, float off,
                              int light, float tone, TextureAtlasSprite sprite,
                              tremor.client.render.DeformationRenderer.Copy copy, float[] proud) {
        int quads = 0;
        float grown = 1 + 2 * copy.grow();
        for (int i = 0; i < r.length; i += 4) {
            for (int e = 0; e < 4; e++) {
                boolean on = e == 0 ? r[i] == 0 : e == 1 ? r[i + 2] == 16 : e == 2 ? r[i + 1] == 0 : r[i + 3] == 16;
                if (!on || proud[e] < 0.002f) {
                    continue;
                }
                float from = (e < 2 ? r[i + 1] : r[i]) / 16f, to = (e < 2 ? r[i + 3] : r[i + 2]) / 16f;
                tremor.client.render.DeformationRenderer.skirt(side, e, from, to,
                        Math.min(proud[e], tremor.client.render.DeformationRenderer.SKIRT_MOST), grown, off, SKIRT, SKIRT_UV);
                int[] axis = e < 2 ? SwallowBlots.AXIS_U[side] : SwallowBlots.AXIS_V[side];
                int sign = e % 2 == 0 ? -1 : 1;
                int g = Math.min(255, Math.round(255 * shade[LairBlots.side(sign * axis[0], sign * axis[1],
                        sign * axis[2])] * tone));
                int colour = 0xFF000000 | g << 16 | g << 8 | g;
                double bx = ox + copy.dx(), by = oy + copy.dy(), bz = oz + copy.dz();
                for (int k = 0; k < 8; k++) {
                    put(out, (float) (bx + SKIRT[3 * k]), (float) (by + SKIRT[3 * k + 1]),
                            (float) (bz + SKIRT[3 * k + 2]), colour, sprite.getU(SKIRT_UV[2 * k] * 16),
                            sprite.getV(SKIRT_UV[2 * k + 1] * 16), OverlayTexture.NO_OVERLAY, light, sign * axis[0],
                            sign * axis[1], sign * axis[2]);
                }
                quads += 2;
            }
        }
        return quads;
    }

    private static final float[] SKIRT = new float[24], SKIRT_UV = new float[16];

    // ---- the web the closing's blocks carry ----

    /** The web a closing block keeps on its face toward the open way once laid ({@link #carry}), by lair and block. */
    private static final Map<WorldLairClient.Known, it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<int[][]>> CARRIED =
            new IdentityHashMap<>();

    /**
     * The web at rest on face {@code side} of the lair's block (x, y, z): of its rock, or carried there by a closing block
     * ({@link #carry}); {its bright rectangles, its dark ones, {side}} as {@link VeinMesh.Face#restMiddle} has them, or
     * null if none.
     */
    static int[][] web(WorldLairClient.Known known, int x, int y, int z, int side) {
        VeinMesh mesh = known.veins();
        VeinMesh.Face face = mesh == null ? null : mesh.at(x, y, z, side);
        if (face != null) {
            return face.restMiddle.length + face.restRim.length == 0 ? null : new int[][]{face.restMiddle, face.restRim, {side}};
        }
        var carried = CARRIED.get(known);
        int[][] kept = carried == null ? null : carried.get(LairShape.key(x, y, z));
        return kept != null && kept[2][0] == side ? kept : null;
    }

    /**
     * A closing block laid at the lair's cell (x, y, z) keeps the web it brought out of the rock it slid from, on its
     * face {@code side} toward the open way (the owner, 2026-11-27: the lair's moving blocks without its oil and web).
     */
    static void carry(WorldLairClient.Known known, int x, int y, int z, int side, int[][] web) {
        CARRIED.computeIfAbsent(known, k -> new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>())
                .putIfAbsent(LairShape.key(x, y, z), new int[][]{web[0], web[1], {side}});
    }

    /**
     * The web {@code web} ({@link #web}) on face {@code side} of the unit block a display draws under {@code pose}
     * ({@code far} blocks off), over its oil, as the rock's own is drawn.
     */
    static void drawOn(int side, int[][] web, PoseStack.Pose pose, VertexConsumer out, int light, double far) {
        TextureAtlasSprite flesh = builtWith;
        if (flesh == null || far > REST_FAR) {
            return;
        }
        float lift = (float) (0.004 * Math.max(1, far / LIFT_DISTANCE));
        for (int i = 0; i < web[0].length; i += 4) {
            on(out, side, web[0], i, 1, pose, light, flesh, lift);
        }
        for (int i = 0; far <= RIM_FAR && i < web[1].length; i += 4) {
            on(out, side, web[1], i, RIM, pose, light, flesh, lift);
        }
    }

    /** The texels {@code r[i]..} of face {@code side} on the unit block of a display, under its pose, over its oil. */
    private static void on(VertexConsumer out, int side, int[] r, int i, float tone, PoseStack.Pose pose, int light,
                           TextureAtlasSprite sprite, float lift) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = VeinWeb.DX[side], ny = VeinWeb.DY[side], nz = VeinWeb.DZ[side];
        int g = Math.min(255, Math.round(255 * shade[side] * tone));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        for (int j = 0; j < 4; j++) {
            float u = (j == 1 || j == 2 ? r[i + 2] : r[i]) / 16f, v = (j >= 2 ? r[i + 3] : r[i + 1]) / 16f;
            out.vertex(pose.pose(), o[0] + a[0] * u + b[0] * v + nx * lift, o[1] + a[1] * u + b[1] * v + ny * lift,
                            o[2] + a[2] * u + b[2] * v + nz * lift)
                    .color(colour).uv(sprite.getU(u * 16), sprite.getV(v * 16)).overlayCoords(OverlayTexture.NO_OVERLAY)
                    .uv2(light).normal(pose.normal(), nx, ny, nz).endVertex();
        }
    }

    /**
     * The web the closing's blocks keep on their laid blocks ({@link #CARRIED}) in {@code known}, where its block is there
     * and the air before it open, as the rock's own is drawn; let go once covered (the next layer laid over it) or gone.
     */
    private static int carried(VertexConsumer out, ClientLevel level, WorldLairClient.Known known, Vec3 cam,
                               TextureAtlasSprite flesh, BlockPos.MutableBlockPos pos) {
        var carried = CARRIED.get(known);
        if (carried == null || carried.isEmpty()) {
            return 0;
        }
        int n = 0;
        for (var it = carried.long2ObjectEntrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            int[] c = LairShape.cell(e.getLongKey());
            int[][] web = e.getValue();
            int side = web[2][0], wx = known.x + c[0], wy = known.y + c[1], wz = known.z + c[2];
            if (!level.getBlockState(pos.set(wx, wy, wz)).isSolidRender(level, pos)) {
                it.remove(); // gone: the lair opened again, or mined
                continue;
            }
            pos.set(wx + VeinWeb.DX[side], wy + VeinWeb.DY[side], wz + VeinWeb.DZ[side]);
            if (level.getBlockState(pos).isSolidRender(level, pos)) {
                it.remove(); // covered: the closing laid on over it
                continue;
            }
            double ox = wx - cam.x, oy = wy - cam.y, oz = wz - cam.z;
            double cx = ox + 0.5 + 0.5 * VeinWeb.DX[side], cy = oy + 0.5 + 0.5 * VeinWeb.DY[side];
            double cz = oz + 0.5 + 0.5 * VeinWeb.DZ[side], far = cx * cx + cy * cy + cz * cz;
            if (far > REST_FAR * REST_FAR || cx * VeinWeb.DX[side] + cy * VeinWeb.DY[side] + cz * VeinWeb.DZ[side] > 0.01) {
                continue;
            }
            // The shears took it off (VineScrape): its rectangles go one by one over the cut's ticks, then all of it.
            float scraped = known.scraped(c[0], c[1], c[2], side, level.getGameTime());
            if (scraped >= 1) {
                continue;
            }
            int light = LevelRenderer.getLightColor(level, pos);
            float off = LIFT * Math.max(1f, (float) Math.sqrt(far) / LIFT_DISTANCE);
            tremor.client.render.DeformationRenderer.Copy copy = tremor.client.render.DeformationRenderer.copy(wx, wy, wz);
            for (int i = 0; i < web[0].length; i += 4) {
                if (scraped == 0 || (i * 0.1545f) % 1 >= scraped) {
                    quad(out, side, ox, oy, oz, web[0], i, off, light, 1, flesh, copy);
                }
            }
            n += web[0].length / 4;
            if (far <= RIM_FAR * RIM_FAR) {
                for (int i = 0; i < web[1].length; i += 4) {
                    if (scraped == 0 || (i * 0.1545f) % 1 >= scraped) {
                        quad(out, side, ox, oy, oz, web[1], i, off, light, RIM, flesh, copy);
                    }
                }
                n += web[1].length / 4;
            }
        }
        return n;
    }

    // ---- the heart ----

    /**
     * The heart's lumps {x, y, z from the foot of its block's middle, size, turn, tilt, ticks after the beat}: its
     * body, a chamber on its shoulder and one low at its side, another at its foot, and stubs of vessels on top.
     */
    /** The heart torn off bursts apart over this many ticks. */
    private static final double TEAR_TICKS = 8;
    private static final float[][] HEART = {
            {0, 0.52f, 0, 0.92f, 0.6f, 0.15f, 0},
            {0.36f, 0.88f, 0.12f, 0.58f, 1.9f, -0.3f, 1.5f},
            {-0.34f, 0.3f, -0.26f, 0.54f, 2.7f, 0.35f, 1},
            {0.1f, 0.2f, 0.42f, 0.44f, 0.2f, -0.2f, 2},
            {-0.2f, 1.13f, -0.12f, 0.3f, 1.1f, 0.5f, 2.5f},
            {0.26f, 1.27f, -0.06f, 0.22f, 2.2f, -0.4f, 3},
            {-0.42f, 0.84f, 0.3f, 0.26f, 0.9f, 0.3f, 2},
    };

    /**
     * The heart, where the lair's heart block stands: a clump of the creature's flesh half again as big as a block,
     * a body with chambers grown on it (the node's own veined flesh) and stubs of vessels over it, drawn at full
     * light: it glows of itself (the one light of the cave is the block's). With each beat the body swells and flashes lit and the beat runs on over the other
     * lumps a tick or two after it (a double beat while it sleeps), as the socket's flesh under it flashes. Torn off
     * (its block gone), its lumps fly apart and shrink to nothing over {@link #TEAR_TICKS}.
     */
    private static void heart(VertexConsumer out, Matrix4f m, ClientLevel level, WorldLairClient.Known known, double now,
                              Vec3 cam) {
        int[] at = known.shape().heartAt;
        BlockPos pos = new BlockPos(known.x + at[0], known.y + at[1], known.z + at[2]);
        if (!level.isLoaded(pos)) {
            return;
        }
        BlockState heart = level.getBlockState(pos);
        if (heart.is(TremorBlocks.LAIR_HEART.get())) {
            known.heart = heart;
            known.tornAt = Double.NaN;
        } else if (known.heart != null && Double.isNaN(known.tornAt)) {
            known.tornAt = now; // torn off: it bursts apart, as a small one struck
        }
        double torn = Double.isNaN(known.tornAt) ? 0 : (now - known.tornAt) / TEAR_TICKS;
        if (known.heart == null || torn >= 1) {
            return;
        }
        heart = known.heart;
        double since = known.sinceBeat(now);
        boolean twice = known.period >= 24;
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        PoseStack pose = new PoseStack();
        pose.mulPoseMatrix(m);
        pose.last().normal().mul(new org.joml.Matrix3f(m)); // 1.21.1's mulPose turns the normals by m (a turn) too
        double[] sag = LairGrip.sag(known, now); // toward the gaps the grip's broken fingers left
        pose.translate(pos.getX() + 0.5 - cam.x + sag[0], pos.getY() - cam.y + sag[1], pos.getZ() + 0.5 - cam.z + sag[2]);
        pose.mulPose(Axis.YP.rotation((known.seed & 255) / 255f * 6.283f)); // each lair's turned its own way
        for (int i = 0; i < HEART.length; i++) {
            float[] lump = HEART[i];
            double swell = Math.min(1, thump(since - lump[6]) + (twice ? 0.7 * thump(since - lump[6] - 6) : 0));
            // Its body and chambers are the node's own flesh, dark, its veins alive (the heart block's model for how
            // fast it beats); the stubs dull flesh; all of it flashes lit flesh while the beat is on it.
            BlockState flesh = swell > 0.4 ? TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(LairVeinBlock.PULSE, 1)
                    : i < 4 ? heart : TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(LairVeinBlock.PULSE, 2);
            float size = lump[3] * (1 + 0.13f * (float) swell) * (float) (1 - torn);
            double apart = (1 + 0.1 * swell) * (1 + 2.5 * torn); // torn off: its lumps fly apart and shrink to nothing
            pose.pushPose();
            pose.translate(lump[0] * apart, lump[1] + 0.03 * swell + torn * (1.2 - 1.6 * torn), lump[2] * apart);
            pose.mulPose(Axis.YP.rotation(lump[4]));
            pose.mulPose(Axis.XP.rotation(lump[5]));
            pose.scale(size, size, size);
            pose.translate(-0.5, -0.5, -0.5);
            cube(out, pose.last(), dispatcher.getBlockModel(flesh), flesh, LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
    }

    /** How far a beat's swelling stands {@code ticks} after it: up at once, sinking back over a few ticks. */
    private static double thump(double ticks) {
        return ticks < 0 ? 0 : ticks < 1.5 ? ticks / 1.5 : Math.exp(-(ticks - 1.5) / 2.6);
    }

    /** A block's model as it is, each face shaded as a block's face that way is. */
    static void cube(VertexConsumer out, PoseStack.Pose pose, BakedModel model, BlockState state, int light) {
        cube(out, pose, model, state, light, 1, 1, 1);
    }

    /** The same, each face lit as {@code lights} has it (by {@link Direction#get3DDataValue}; the last, the faces of none). */
    static void cube(VertexConsumer out, PoseStack.Pose pose, BakedModel model, BlockState state, int[] lights, float r, float g,
                     float b) {
        RandomSource random = RandomSource.create(42);
        for (int f = 0; f <= 6; f++) {
            Direction d = f < 6 ? Direction.from3DDataValue(f) : null;
            float tone = d == null ? 1 : shade[f];
            random.setSeed(42);
            for (var quad : model.getQuads(state, d, random, ModelData.EMPTY, RenderType.solid())) {
                out.putBulkData(pose, quad, tone * r, tone * g, tone * b, lights[f], OverlayTexture.NO_OVERLAY);
            }
        }
    }

    /**
     * The part of the cube from {@code lo} to {@code hi} (0..1 each way), each of its sides with the piece of the block's
     * own texture that lies there: a cube falling to pieces is still itself.
     */
    static void part(VertexConsumer out, PoseStack.Pose pose, BakedModel model, BlockState state, float[] lo, float[] hi, int light,
                     float r, float g, float b) {
        RandomSource random = RandomSource.create(42);
        for (int f = 0; f < 6; f++) {
            random.setSeed(42);
            for (var quad : model.getQuads(state, Direction.from3DDataValue(f), random, ModelData.EMPTY, RenderType.solid())) {
                int[] v = quad.getVertices();
                int n = v.length / 4;
                float[] p = new float[3], e1 = new float[3], e3 = new float[3];
                for (int c = 0; c < 3; c++) {
                    p[c] = Float.intBitsToFloat(v[c]);
                    e1[c] = Float.intBitsToFloat(v[n + c]) - p[c];
                    e3[c] = Float.intBitsToFloat(v[3 * n + c]) - p[c];
                }
                float u0 = Float.intBitsToFloat(v[4]), v0 = Float.intBitsToFloat(v[5]);
                var normal = Direction.from3DDataValue(f).getNormal();
                for (int i = 0; i < 4; i++) {
                    float a = 0, c = 0, n1 = 0, n3 = 0;
                    float[] q = new float[3];
                    for (int k = 0; k < 3; k++) {
                        q[k] = Float.intBitsToFloat(v[i * n + k]) < 0.5F ? lo[k] : hi[k];
                        a += (q[k] - p[k]) * e1[k];
                        c += (q[k] - p[k]) * e3[k];
                        n1 += e1[k] * e1[k];
                        n3 += e3[k] * e3[k];
                    }
                    a /= n1;
                    c /= n3;
                    out.vertex(pose.pose(), q[0], q[1], q[2]).color(shade[f] * r, shade[f] * g, shade[f] * b, 1)
                            .uv(u0 + a * (Float.intBitsToFloat(v[n + 4]) - u0) + c * (Float.intBitsToFloat(v[3 * n + 4]) - u0),
                                    v0 + a * (Float.intBitsToFloat(v[n + 5]) - v0) + c * (Float.intBitsToFloat(v[3 * n + 5]) - v0))
                            .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                            .normal(pose.normal(), normal.getX(), normal.getY(), normal.getZ()).endVertex();
                }
            }
        }
    }

    /** The same, its colour times {@code r, g, b}. */
    static void cube(VertexConsumer out, PoseStack.Pose pose, BakedModel model, BlockState state, int light, float r, float g,
                     float b) {
        RandomSource random = RandomSource.create(42);
        for (int f = 0; f <= 6; f++) {
            Direction d = f < 6 ? Direction.from3DDataValue(f) : null;
            float tone = d == null ? 1 : shade[f];
            random.setSeed(42);
            for (var quad : model.getQuads(state, d, random, ModelData.EMPTY, RenderType.solid())) {
                out.putBulkData(pose, quad, tone * r, tone * g, tone * b, light, OverlayTexture.NO_OVERLAY);
            }
        }
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }
}
