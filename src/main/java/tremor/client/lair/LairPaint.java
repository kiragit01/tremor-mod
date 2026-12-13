package tremor.client.lair;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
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
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.client.render.DeformationRenderer;
import tremor.client.render.OilRide;
import tremor.core.lair.LairRules;
import tremor.core.lair.LairStain;
import tremor.core.shape.SwallowBlots;
import tremor.fluid.TremorFluids;
import tremor.network.TremorLairPayload;

/**
 * Draws the pools and lairs ({@link LairClient}) as one continuous stain on the world's pixel grid ({@link LairStain}):
 * every texel of the ground's top faces round its middle, and of the side faces down every step, slope and crater wall
 * it reaches, is taken as the stain's radius comes to need it, drawn as runs of texels just off the real faces. Nothing
 * of the world changes for it. Where stains overlap, a face is painted once between them, in the darkest of their tones.
 * <p>
 * A pool is the creature's black, the oil's own texture, to its edge. A lair's black keeps to its middle, about its
 * crater's bottom ({@link LairRules#black}); round that the ground is soaked dark and, farther out, damp: the same
 * oil drawn over the ground's own look at two strengths, three tones in all with ragged edges between them, each
 * coming and going at its rim as the pool's does. So the land under a lair still shows its shape, a crater's walls
 * and a tremor's hill among them, darkened.
 * <p>
 * The ground is followed out from the middle column by column (so the stain runs down into a crater and up out of it,
 * and under a roof stays under it), looked at again only when something of it changes ({@link #changed}: a block, a
 * chunk come or gone), when the stain grows past what was looked at or draws well back inside it, and every other frame
 * while the crater is dug.
 * What of each face never changes (its texels' needs) is worked out once, off the render thread; a face well inside
 * a zone is one quad, only those on an edge are cut texel by texel, again as the stain moves. A tremor's hill carries
 * the stain on its copies texel for texel, with ragged runs down the sides they bare ({@link OilRide}: the copies used
 * to be darkened whole, block by block, and the stain's edge was cut square on them). Plants standing on it are drawn again over
 * themselves, darkened with it (as the belly's stain does). No small boxes of oil heave out of it any more (the
 * owner, 2026-11-26: random black cubes nobody can tell, out of place). Render thread, but for the needs.
 */
public final class LairPaint {
    private static final ResourceLocation OIL = new ResourceLocation(Tremor.MODID, "block/oil_still");
    /** How far a run lies out of its face (blocks), more far off, as the belly's stain. */
    private static final float LIFT = 0.0015f, LIFT_DISTANCE = 16;
    /** The oil's texture is taken this far inside its sprite's edges (a sixteenth of a texel). */
    private static final float INSET = 1 / 256f;
    /** {@link LairRules#SOAKED}: shared with the heaps' displays, which are drawn as dark as this paints them. */
    private static final float SOAKED = LairRules.SOAKED, DAMP = LairRules.DAMP;
    private static final int BLACK = 0, SOAK = 1, WET = 2;
    private static final float[] STRENGTH = {1, SOAKED, DAMP};
    /** The stain is looked for this far past its radius (blocks): beyond lie only its rarest spatters. */
    private static final double MORE = 6.5;
    /** The ground is followed up to this many blocks up a step and this many down, and a side face this far down. */
    private static final int UP = 12, DOWN = 14, SIDE_DOWN = 14, CENTRE_DOWN = 48;
    /**
     * While its crater is dug the ground is looked at again every this many frames; otherwise only once something in it
     * has changed (the owner, 2026-12-12: «а нельзя ли просчитывать только при поломке блока в зоне?»), or the stain
     * has drawn back this many blocks inside what was looked at.
     */
    private static final int DIG_EVERY = 2, SHRUNK = 2;
    /**
     * Measuring only ({@code probe stain-every-<n>}): the ground in the view looked at again every this many frames all
     * the same, as Forge did before its stains heard of the blocks that change (0, as now: never); and the looks taken
     * since last asked, and their time ({@code probe stain-looks}).
     */
    private static int every, looks;
    private static long lookNanos;
    /**
     * A face an edge crosses is cut again when the stain has moved a texel, or after this long (seconds: the rim's
     * drift is slow); such faces are spread over this many turns, so that they do not all come due in one frame.
     */
    private static final double RIM_SECONDS = 0.2, TEXEL = 1 / 16.0;
    private static final int TURNS = 16;
    /** The light on a face is asked for again every this many frames. */
    private static final int LIGHT_EVERY = 8;
    /** A lair farther than this from the camera (blocks, across, past its radius) is not drawn. */
    static final double FAR = 224;
    private static final int NONE = Integer.MIN_VALUE;
    /**
     * A side face of its column's top block: its upper edge meets the top face. Over it in a side face's word, from
     * {@link #OUTER} on: which of its edges are outer edges of its block (bits as {@link #ROUND}'s).
     */
    private static final int TOPMOST = 1 << 8, OUTER = 9;
    /** The black is drawn this much (blocks) over the edges of its runs inside a face: far under a pixel. */
    private static final float HAIR = 0.001f;
    /**
     * Which edges of a run are drawn out past their face's edge by the run's own lift, so that two faces meeting at
     * a corner (each drawn a hair off its block) leave no line of the bare block between them: at the low and the
     * high end of the face's first axis, and of its second.
     */
    private static final int U_LOW = 1, U_HIGH = 2, V_LOW = 4, V_HIGH = 8, ROUND = 15;
    /** The height of oil standing in a block (a source's surface). */
    private static final float OIL_TOP = 8 / 9f;

    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(2, task -> {
        Thread thread = new Thread(task, "tremor-lair-stain");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    /**
     * A face of the stain: what never changes of it, and the texels of its three tones (black, soaked, damp) as
     * rectangles, cut again (if an edge crosses it) now and then, each in its own {@code turn}.
     */
    private static final class Face {
        final LairStain.Face face;
        final int turn;
        /** When it was last cut (seconds) and the stain's radius then. */
        double cutAt, cutRadius;
        /** The light on it (packed), and the frame it was asked for. */
        int light, litAt = -1000;
        final int[][] rects = {FULL, FULL, FULL};
        /** How many rectangles and how many texels each tone has; whether the face is cut texel by texel now. */
        final int[] n = new int[3], texels = new int[3];
        boolean cut;

        Face(LairStain.Face face, int turn) {
            this.face = face;
            this.turn = turn;
        }

        /** The whole face one tone. */
        void all(int tone) {
            for (int t = 0; t < 3; t++) {
                n[t] = t == tone ? 1 : 0;
                texels[t] = t == tone ? 256 : 0;
                rects[t] = FULL;
            }
            cut = false;
        }
    }

    private record Ready(long key, LairStain.Face face) {
    }

    /** What the painter keeps of one lair. */
    static final class Kept {
        /** The square of columns it looks at: its middle column, and how far out it goes. */
        int cx, cz, half = -1;
        /**
         * The ground the stain lies on, as places followed out from the middle, the nearest first; a column may have
         * more than one (the bowl's floor and the passage under it). Each place's column, its block's y, its top's
         * height, the surface of oil over it (NaN: none), which of its top's four edges have a side face under them
         * (bits: north, south, west, east), and the column's next place (-1: none); each column's first (-1: none).
         */
        int[] at = new int[0], ground = new int[0], next = new int[0], head = new int[0];
        float[] top = new float[0], wet = new float[0];
        byte[] edges = new byte[0];
        int count;
        /** The faces this scan has laid down already (a voxel and its face), so that none is drawn twice. */
        final LongOpenHashSet laid = new LongOpenHashSet();
        /** The side faces open to the air: x, y, z, face (and {@link #TOPMOST} for a column's top block), first row, end row. */
        int[] sides = new int[0];
        int sideCount;
        /**
         * The tops of what stands over a place of the ground with air between that nothing was followed to (rubble on
         * a crater's floor, a ledge): x, y, z, which of its edges have a side face under them, its height in texels.
         */
        int[] tops = new int[0];
        int topCount;
        final Long2ObjectOpenHashMap<Face> faces = new Long2ObjectOpenHashMap<>();
        final LongOpenHashSet asked = new LongOpenHashSet();
        final ConcurrentLinkedQueue<Ready> ready = new ConcurrentLinkedQueue<>();
        int scanned = -1000;
        double scannedReach;
        /** Something in the box its last look covered changed since (a block, a chunk come or gone, {@link #changed}). */
        boolean changed;
        /** The lowest and the highest y anything its last look found may be painted at, a block past them. */
        int y0, y1;
        /** The radius it was drawn at in the frame before (0: not drawn), and voxels' needs asked by {@link #dim}. */
        double shown;
        final Long2FloatOpenHashMap needs = new Long2FloatOpenHashMap();

        Kept() {
            needs.defaultReturnValue(Float.NaN);
        }
    }

    private static final int[] FULL = {0, 0, 16, 16};
    private static final int[] rowsAll = new int[16], rowsSoak = new int[16], rowsBlack = new int[16],
            rects = new int[4 * 256], RUN_ROWS = new int[16];
    private static final float[] shade = new float[6];
    private static final double[] POINT = new double[3];
    private static final Vector3f AT = new Vector3f();
    /** This frame's view (the projection and the model-view, as the runs are drawn), and how much a block is grown for it. */
    private static final org.joml.FrustumIntersection VIEW = new org.joml.FrustumIntersection();
    private static final Matrix4f CLIP = new Matrix4f();
    private static final float SLACK = 0.25f;
    private static int frame;
    /**
     * This frame's stains, and whether any two of them overlap; if so, the faces painted so far this frame (each is
     * painted once between them, {@link #joined}).
     */
    private static final List<LairClient.Seen> SHOWN = new ArrayList<>();
    private static boolean overlap;
    private static final LongOpenHashSet DRAWN = new LongOpenHashSet();
    private static final int[][] JOIN = new int[3][16];
    /**
     * This frame's faces with soaked or damp texels, kept from the first pass (the black, with the solid blocks) for
     * the second (what darkens the ground, over it): the face, its voxel and direction and rows, the top's height.
     */
    private static Face[] laterFace = new Face[256];
    private static int[] laterAt = new int[6 * 256];
    private static float[] laterHeight = new float[256];
    private static int later;

    private LairPaint() {
    }

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        // After the block entities: the hills' copies are drawn by then (the deformation renderer is registered before
        // this), so what darkens the ground is hidden where a copy covers it.
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || LairClient.LAIRS.isEmpty()
                || mc.level == null) {
            return;
        }
        frame++;
        double now = mc.level.getGameTime() + event.getPartialTick();
        TextureAtlasSprite sprite = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(OIL);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = mc.level.getShade(d, true);
        }
        Vec3 cam = event.getCamera().getPosition();
        Vector3f look = event.getCamera().getLookVector();
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.setIdentity();
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands. Put into the game's own, with Iris
        // among the mods (its shaders on or off) the stain was drawn later in the frame, when the camera's turn is
        // the matrix again: turned twice, it hung in the air and swung with the view.
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        Matrix4f m = event.getPoseStack().last().pose(); // 1.20.1: the camera's rotation is in the event's pose
        VIEW.set(CLIP.set(event.getProjectionMatrix()).mul(m), false);
        later = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        SHOWN.clear();
        for (LairClient.Seen seen : LairClient.LAIRS.values()) {
            double radius = seen.radius(now);
            if (seen.level != mc.level || radius <= 0
                    || Math.hypot(cam.x - seen.p.x(), cam.z - seen.p.z()) > FAR + radius) {
                seen.kept.shown = 0;
                continue;
            }
            // It breathes; a pool just born or all but gone breathes less, so it never jumps into being.
            seen.kept.shown = Math.max(0, radius + seen.stain.breath(now / 20) * Math.min(1, radius / 2));
            if (!within(seen, radius, cam)) {
                continue; // nothing of it on the screen: not followed or drawn this frame
            }
            SHOWN.add(seen);
        }
        overlap = false;
        DRAWN.clear();
        for (int i = 0; i < SHOWN.size(); i++) {
            for (int j = i + 1; j < SHOWN.size(); j++) {
                LairClient.Seen a = SHOWN.get(i), b = SHOWN.get(j);
                // Each scan reaches its radius and MORE, and 2.5 blocks past that at most.
                overlap |= Math.hypot(a.p.x() - b.p.x(), a.p.z() - b.p.z()) < a.kept.shown + b.kept.shown + 2 * MORE + 6;
            }
        }
        for (LairClient.Seen seen : SHOWN) {
            draw(buffers, m, mc.level, seen, seen.kept.shown, now, cam, look, sprite, pos);
        }
        for (RenderType layer : RenderType.chunkBufferLayers()) {
            buffers.endBatch(layer); // each layer has a buffer of its own there
        }
        // What only darkens the ground, over everything solid drawn so far (the hills' copies among it).
        RenderType dark = LairType.darkening();
        VertexConsumer out = LairType.into(buffers, dark);
        for (int i = 0; i < later; i++) {
            Face f = laterFace[i];
            Direction d = Direction.from3DDataValue(laterAt[6 * i + 3] & 7);
            for (int tone = SOAK; tone <= WET; tone++) {
                emit(out, m, mc.level, f, tone, laterAt[6 * i], laterAt[6 * i + 1], laterAt[6 * i + 2], d,
                        laterHeight[i], laterAt[6 * i + 4], laterAt[6 * i + 5], laterAt[6 * i + 3] >> 8, cam, sprite, pos);
            }
            laterFace[i] = null;
        }
        buffers.endBatch(dark);
        view.popPose();
        RenderSystem.applyModelViewMatrix();
    }

    private static void draw(MultiBufferSource.BufferSource buffers, Matrix4f m, ClientLevel level, LairClient.Seen seen,
                             double radius, double now, Vec3 cam, Vector3f look, TextureAtlasSprite sprite,
                             BlockPos.MutableBlockPos pos) {
        Kept k = seen.kept;
        for (Ready r = k.ready.poll(); r != null; r = k.ready.poll()) {
            k.asked.remove(r.key);
            k.faces.put(r.key, new Face(r.face, Math.floorMod(r.key * 31 >> 7, TURNS)));
        }
        boolean digging = (seen.p.flags() & TremorLairPayload.DIGGING) != 0;
        if (k.half < 0 || k.changed || digging && frame - k.scanned >= DIG_EVERY || radius + MORE > k.scannedReach
                || radius + MORE + 1.5 < k.scannedReach - SHRUNK || every > 0 && frame - k.scanned >= every) {
            long start = System.nanoTime(); // (NeoForge's frame trace times it; Forge has none: the probe's count)
            scan(level, seen, radius + MORE + 1.5);
            lookNanos += System.nanoTime() - start;
            looks++;
        }
        if (k.faces.size() > 16000) {
            k.faces.clear(); // the ground has changed many times over (a crater dug): what is still there is asked again
        }
        double seconds = now / 20, black = black(seen, radius), soaked = soaked(seen, radius);
        int span = 2 * k.half + 1;
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        for (int n = 0; n < k.count; n++) {
            int i = k.at[n], x = k.cx - k.half + i / span, z = k.cz - k.half + i % span, y = k.ground[n];
            double dx = x + 0.5 - cam.x, dy = y + 1 - cam.y, dz = z + 0.5 - cam.z;
            if (dx * look.x + dy * look.y + dz * look.z < -3) {
                ask(seen, x, y, z, Direction.UP.ordinal()); // behind the camera: not drawn, but there on turning round
                continue;
            }
            Face f = face(seen, x, y, z, Direction.UP.ordinal(), radius, soaked, black, seconds);
            if (!seen(x, y, z, cam)) {
                continue; // out of the view: neither drawn nor joined with another stain's (nobody draws it)
            }
            if (overlap) {
                f = joined(seen, f, x, y, z, Direction.UP, seconds, level, pos);
            }
            if (f == null || f.n[BLACK] + f.n[SOAK] + f.n[WET] == 0) {
                continue;
            }
            emit(out, m, level, f, BLACK, x, y, z, Direction.UP, k.top[n], 0, 16, ROUND, cam, sprite, pos);
            keep(f, x, y, z, Direction.UP, k.top[n], 0, 16, k.edges[n]);
        }
        for (int n = 0; n < k.sideCount; n++) {
            int x = k.sides[6 * n], y = k.sides[6 * n + 1], z = k.sides[6 * n + 2];
            Direction d = Direction.from3DDataValue(k.sides[6 * n + 3] & 7);
            if ((x + 0.5 - cam.x) * look.x + (y + 0.5 - cam.y) * look.y + (z + 0.5 - cam.z) * look.z < -3) {
                ask(seen, x, y, z, d.ordinal());
                continue;
            }
            Face f = face(seen, x, y, z, d.ordinal(), radius, soaked, black, seconds);
            if (!seen(x, y, z, cam)) {
                continue;
            }
            if (overlap) {
                f = joined(seen, f, x, y, z, d, seconds, level, pos);
            }
            if (f != null && f.n[BLACK] + f.n[SOAK] + f.n[WET] > 0) {
                emit(out, m, level, f, BLACK, x, y, z, d, 1, k.sides[6 * n + 4], k.sides[6 * n + 5], ROUND, cam, sprite,
                        pos);
                // The wet tones drawn out round every outer edge of the block (not only its top's): round the corner
                // of two side faces and under a ledge, each a hair off its own plane, the bare block's edge showed
                // between them in a dotted line (the owner, 2026-11-27).
                keep(f, x, y, z, d, 1, k.sides[6 * n + 4], k.sides[6 * n + 5],
                        ((k.sides[6 * n + 3] & TOPMOST) != 0 ? V_HIGH : 0) | k.sides[6 * n + 3] >> OUTER & ROUND);
            }
        }
        for (int n = 0; n < k.topCount; n++) {
            int x = k.tops[5 * n], y = k.tops[5 * n + 1], z = k.tops[5 * n + 2];
            float height = k.tops[5 * n + 4] / 16f;
            if ((x + 0.5 - cam.x) * look.x + (y + height - cam.y) * look.y + (z + 0.5 - cam.z) * look.z < -3) {
                ask(seen, x, y, z, Direction.UP.ordinal());
                continue;
            }
            Face f = face(seen, x, y, z, Direction.UP.ordinal(), radius, soaked, black, seconds);
            if (!seen(x, y, z, cam)) {
                continue;
            }
            if (overlap) {
                f = joined(seen, f, x, y, z, Direction.UP, seconds, level, pos);
            }
            if (f != null && f.n[BLACK] + f.n[SOAK] + f.n[WET] > 0) {
                emit(out, m, level, f, BLACK, x, y, z, Direction.UP, height, 0, 16, ROUND, cam, sprite, pos);
                keep(f, x, y, z, Direction.UP, height, 0, 16, k.tops[5 * n + 3]);
            }
        }
    }

    /**
     * How much of its colour a heap's display standing for the voxel (x, y, z) keeps (0..255; 255: all of it): on a
     * lair the ground is dark, and so is what rises of it. By the voxel's middle, the three tones going over into each
     * other within a block (a display is one tone all over).
     */
    public static int dim(int x, int y, int z) {
        if (LairClient.LAIRS.isEmpty()) {
            return 255;
        }
        double dark = 0;
        for (LairClient.Seen seen : LairClient.LAIRS.values()) {
            Kept k = seen.kept;
            double radius = k.shown, dx = x + 0.5 - seen.p.x(), dz = z + 0.5 - seen.p.z();
            if (radius <= 0 || dx * dx + dz * dz > (radius + MORE) * (radius + MORE)) {
                continue;
            }
            // Only where the stain lies (as it is painted): over the ground it has followed in this column, as high as
            // it climbs, and down that ground's own blocks, not in a hollow under them. Without this a pool darkened
            // every hill under it however deep (the sleepers of a lair's cave 25 blocks below a pool left by a test came
            // out black cut-outs, and were taken for unlit).
            if (!lies(seen, x, y, z)) {
                continue;
            }
            long key = BlockPos.asLong(x, y, z);
            float need = k.needs.get(key);
            if (Float.isNaN(need)) {
                if (k.needs.size() > 20000) {
                    k.needs.clear();
                }
                need = (float) seen.stain.need(16 * x + 8, 16 * y + 15, 16 * z + 8);
                k.needs.put(key, need);
            }
            dark = Math.max(dark, LairRules.dark(need, radius, soaked(seen, radius), black(seen, radius)));
        }
        return (int) Math.round(255 * (1 - dark));
    }

    /**
     * Whether the voxel (x, y, z) lies where the stain is painted: over its column's ground up to {@link #UP} (what
     * stands on the ground or over it), or in the ground's own blocks from there down to {@link #SIDE_DOWN}.
     */
    private static boolean lies(LairClient.Seen seen, int x, int y, int z) {
        Kept k = seen.kept;
        int column = column(k, x, z);
        for (int n = column < 0 ? -1 : k.head[column]; n >= 0; n = k.next[n]) {
            int g = k.ground[n], below = y + 1;
            if (y > g + UP || y < g - SIDE_DOWN) {
                continue;
            }
            while (below <= g && top(seen.level, x, below, z, LIES_POS) > 0) {
                below++;
            }
            if (below > g) {
                return true;
            }
        }
        return false;
    }

    private static final BlockPos.MutableBlockPos LIES_POS = new BlockPos.MutableBlockPos();

    /**
     * How far the black itself reaches of a stain of {@code radius}: a lair's keeps to its middle
     * ({@link LairRules#black}); the stain round the mouth of a lair in the world is black nearly to its ragged
     * edge, a thin soaked and damp fringe round it (it is the mouth's mark on the meadow, not a crater's wet ground).
     */
    private static double black(LairClient.Seen seen, double radius) {
        return (seen.p.flags() & TremorLairPayload.WORLD) != 0 ? Math.max(LairRules.black(radius), radius - 1.2)
                : LairRules.black(radius);
    }

    private static double soaked(LairClient.Seen seen, double radius) {
        return (seen.p.flags() & TremorLairPayload.WORLD) != 0 ? Math.max(LairRules.soaked(radius), radius - 0.5)
                : LairRules.soaked(radius);
    }

    /**
     * Keeps a face with soaked or damp texels for the second pass; {@code round}: the edges where it meets another
     * face of the stain round a corner (only those: drawn out everywhere, two darkening runs side by side on one
     * plane would lap over each other in a darker line).
     */
    private static void keep(Face f, int x, int y, int z, Direction d, float height, int v0, int v1, int round) {
        if (f.n[SOAK] + f.n[WET] == 0) {
            return;
        }
        if (later == laterFace.length) {
            laterFace = Arrays.copyOf(laterFace, 2 * later);
            laterAt = Arrays.copyOf(laterAt, 12 * later);
            laterHeight = Arrays.copyOf(laterHeight, 2 * later);
        }
        laterFace[later] = f;
        laterAt[6 * later] = x;
        laterAt[6 * later + 1] = y;
        laterAt[6 * later + 2] = z;
        laterAt[6 * later + 3] = d.get3DDataValue() | round << 8;
        laterAt[6 * later + 4] = v0;
        laterAt[6 * later + 5] = v1;
        laterHeight[later] = height;
        later++;
    }

    /**
     * Has the needs of face {@code f} of voxel (x, y, z) worked out off the render thread, unless they are there or
     * asked for already. Faces behind the camera are asked for too: looked for only once in view, a lair one turned
     * round to came in face by face over a second.
     */
    private static void ask(LairClient.Seen seen, int x, int y, int z, int f) {
        Kept k = seen.kept;
        long key = BlockPos.asLong(x, y, z) ^ (long) f << 61;
        if (!k.faces.containsKey(key) && k.asked.add(key)) {
            LairStain stain = seen.stain;
            WORKERS.execute(() -> k.ready.add(new Ready(key, stain.face(x, y, z, f))));
        }
    }

    /**
     * The kept face {@code f} of voxel (x, y, z) with its three tones as of now (the stain reaching {@code radius},
     * soaked to {@code soaked}, black to {@code black}), or null while its needs are being worked out (asked for
     * here, off the render thread).
     */
    private static Face face(LairClient.Seen seen, int x, int y, int z, int f, double radius, double soaked,
                             double black, double seconds) {
        Kept k = seen.kept;
        Face face = k.faces.get(BlockPos.asLong(x, y, z) ^ (long) f << 61);
        if (face == null) {
            ask(seen, x, y, z, f);
            return null;
        }
        LairStain.Face of = face.face;
        if (of.bare(radius)) {
            face.n[BLACK] = face.n[SOAK] = face.n[WET] = 0;
            face.texels[BLACK] = face.texels[SOAK] = face.texels[WET] = 0;
            face.cut = false;
        } else if (of.whole(black)) {
            face.all(BLACK);
        } else if (of.bare(black) && of.whole(soaked)) {
            face.all(SOAK);
        } else if (of.bare(soaked) && of.whole(radius)) {
            face.all(WET);
        } else if (!face.cut || seconds - face.cutAt >= RIM_SECONDS || Math.abs(radius - face.cutRadius) >= TEXEL) {
            // An edge crosses it: each tone is what its radius takes and the one inside it has not. Cut again once
            // the stain has moved a texel or its rim's drift has had time to show, not every few frames: the
            // cutting was most of what a lair cost a frame.
            face.cutAt = face.cut ? seconds : seconds - face.turn * RIM_SECONDS / TURNS;
            face.cutRadius = radius;
            LairStain stain = seen.stain;
            fill(stain, of, radius, seconds, rowsAll);
            fill(stain, of, soaked, seconds, rowsSoak);
            fill(stain, of, black, seconds, rowsBlack);
            for (int row = 0; row < 16; row++) {
                rowsAll[row] &= ~rowsSoak[row];
                rowsSoak[row] &= ~rowsBlack[row];
            }
            cut(face, BLACK, rowsBlack);
            cut(face, SOAK, rowsSoak);
            cut(face, WET, rowsAll);
            face.cut = true;
        }
        return face;
    }

    /**
     * Where stains overlap (a pool left in a lair's stain, a lair by the mouth of one in the world) a face is painted
     * once between them, by the first to come to it this frame, each of its texels in the darkest tone any of them
     * lays there: each painting it, their runs lay at one lift and fought for its pixels in stripes (the owner,
     * 2026-11-21). Null if another has painted it this frame already.
     */
    private static Face joined(LairClient.Seen seen, Face f, int x, int y, int z, Direction d, double seconds,
                               ClientLevel level, BlockPos.MutableBlockPos pos) {
        long key = face(x, y, z, d);
        if (!DRAWN.add(key)) {
            return null;
        }
        for (LairClient.Seen other : SHOWN) {
            Kept ok = other.kept;
            // Only where the other's own scan lays the face too: never outside the columns it looked at (asked first,
            // the faces of a hundred stains near each other were looked up in each of the others' every frame).
            if (other == seen || x < ok.cx - ok.half || x > ok.cx + ok.half || z < ok.cz - ok.half || z > ok.cz + ok.half
                    || !ok.laid.contains(key)) {
                continue;
            }
            double r = other.kept.shown;
            Face o = face(other, x, y, z, d.ordinal(), r, soaked(other, r), black(other, r), seconds);
            if (o == null || o.n[BLACK] + o.n[SOAK] + o.n[WET] == 0) {
                continue;
            }
            if (f == null || f.n[BLACK] + f.n[SOAK] + f.n[WET] == 0 || o.texels[BLACK] == 256) {
                f = o; // the other's alone, or all black
            } else if (f.texels[BLACK] < 256) {
                f = union(f, o, light(f, level, x, y, z, d, pos));
            }
        }
        return f;
    }

    /** A face with the texels of both {@code a} and {@code b}, each in the darker of the tones it has in them. */
    private static Face union(Face a, Face b, int light) {
        for (int tone = BLACK; tone <= WET; tone++) {
            Arrays.fill(JOIN[tone], 0);
            rows(a, tone, JOIN[tone]);
            rows(b, tone, JOIN[tone]);
        }
        for (int row = 0; row < 16; row++) {
            JOIN[SOAK][row] &= ~JOIN[BLACK][row];
            JOIN[WET][row] &= ~(JOIN[BLACK][row] | JOIN[SOAK][row]);
        }
        Face u = new Face(a.face, a.turn);
        u.light = light;
        u.litAt = frame;
        for (int tone = BLACK; tone <= WET; tone++) {
            cut(u, tone, JOIN[tone]);
        }
        u.cut = true;
        return u;
    }

    /** Adds the texels of one tone of {@code face} to {@code rows}. */
    private static void rows(Face face, int tone, int[] rows) {
        int[] r = face.rects[tone];
        for (int n = 0; n < face.n[tone]; n++) {
            int bits = (1 << r[4 * n + 2]) - (1 << r[4 * n]);
            for (int v = r[4 * n + 1]; v < r[4 * n + 3]; v++) {
                rows[v] |= bits;
            }
        }
    }

    /** The texels of {@code face} a stain of {@code radius} takes, into {@code rows}: all, none, or texel by texel. */
    private static void fill(LairStain stain, LairStain.Face face, double radius, double seconds, int[] rows) {
        if (face.bare(radius)) {
            Arrays.fill(rows, 0);
        } else if (face.whole(radius)) {
            Arrays.fill(rows, 0xFFFF);
        } else {
            stain.mask(face, radius, seconds, rows, 0);
        }
    }

    private static void cut(Face face, int tone, int[] rows) {
        int texels = 0;
        for (int row = 0; row < 16; row++) {
            texels += Integer.bitCount(rows[row]);
        }
        face.texels[tone] = texels;
        face.n[tone] = SwallowBlots.rects(rows, 0, rects);
        face.rects[tone] = Arrays.copyOf(rects, 4 * face.n[tone]);
    }

    /**
     * The rectangles of one tone of face {@code d} of voxel (x, y, z), rows {@code v0..v1} only; the top face lowered
     * to {@code height} of the block (a layer, the oil's bed, a path); those that end at an edge of the face named
     * in {@code round} drawn out past it by their lift.
     */
    private static void emit(VertexConsumer out, Matrix4f m, ClientLevel level, Face face, int tone, int x, int y, int z,
                             Direction d, float height, int v0, int v1, int round, Vec3 cam,
                             TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos) {
        if (face.n[tone] == 0) {
            return;
        }
        int f = d.ordinal();
        int light = light(face, level, x, y, z, d, pos);
        float drop = d == Direction.UP ? 1 - height : 0;
        double ox = x - cam.x, oy = y - cam.y, oz = z - cam.z;
        float off = LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + (oy - drop) * (oy - drop) + oz * oz) / LIFT_DISTANCE);
        int[] r = face.rects[tone];
        // Where a hill lifts its block, on the copy (OilRide), with the runs down the sides it bares.
        DeformationRenderer.Copy copy = OilRide.copy(x, y, z);
        if (copy != null) {
            if (drop < 1e-6) {
                java.util.Arrays.fill(RUN_ROWS, 0);
                OilRide.rows(r, 0, face.n[tone], RUN_ROWS, 0);
                for (int row = 0; row < 16; row++) {
                    RUN_ROWS[row] = row < v0 || row >= v1 ? 0 : RUN_ROWS[row];
                }
                OilRide.runs(out, m, RUN_ROWS, 0, x, y, z, f, copy, ox, oy, oz, off, Math.round(255 * STRENGTH[tone]),
                        sprite, light);
            }
        }
        // On a copy drawn out past every edge: each copy stands at its own height, all its edges are corners.
        rects(out, m, face, tone, f, ox, oy, oz, drop, copy, v0, v1, copy == null ? round : ROUND, off, light, sprite);
        if (copy != null) { // and on the copies filling a ledge's corner, or they stand out of the stain bare
            for (DeformationRenderer.Copy seam : DeformationRenderer.seams(x, y, z)) {
                rects(out, m, face, tone, f, ox, oy, oz, drop, seam, v0, v1, ROUND, off, light, sprite);
            }
        }
    }

    /** The rectangles of one tone of a face on its block, or on its {@code copy}. */
    private static void rects(VertexConsumer out, Matrix4f m, Face face, int tone, int f, double ox, double oy, double oz,
                              float drop, DeformationRenderer.Copy copy, int v0, int v1, int round, float off, int light,
                              TextureAtlasSprite sprite) {
        int[] r = face.rects[tone];
        // The black a hair over its own edges inside the face too: where it meets a run of the wet tones (drawn by
        // another shader) or another of its own runs ending part way along its side, their edges parted by a hair
        // and the bare block showed in single pixels along them.
        float hair = tone == BLACK ? HAIR : 0;
        for (int n = 0; n < face.n[tone]; n++) {
            int r0 = Math.max(v0, r[4 * n + 1]), r1 = Math.min(v1, r[4 * n + 3]);
            if (r1 > r0) {
                // Past the corner by twice the lift: two runs that only met there, each on its own plane, left
                // pixels of the bare block's edge between them (a thin bright line along a ledge).
                quad(out, m, f, ox, oy, oz, drop, copy,
                        r[4 * n] == 0 && (round & U_LOW) != 0 ? -2 * off : r[4 * n] / 16f - hair,
                        r0 == 0 && (round & V_LOW) != 0 ? -2 * off : r0 / 16f - hair,
                        r[4 * n + 2] == 16 && (round & U_HIGH) != 0 ? 1 + 2 * off : r[4 * n + 2] / 16f + hair,
                        r1 == 16 && (round & V_HIGH) != 0 ? 1 + 2 * off : r1 / 16f + hair, 0, light, STRENGTH[tone],
                        sprite);
            }
        }
    }

    /**
     * Whether a face of the voxel (x, y, z) can be on the screen this frame: its block, a little larger (a run is drawn a
     * hair past its face), in the view; or lifted by a hill, drawn on its copy elsewhere ({@link OilRide}). One that is not
     * is neither drawn nor kept for the second pass: its needs and cuts are kept up all the same ({@link #face}).
     */
    private static boolean seen(int x, int y, int z, Vec3 cam) {
        float bx = (float) (x - cam.x), by = (float) (y - cam.y), bz = (float) (z - cam.z);
        return VIEW.testAab(bx - SLACK, by - SLACK, bz - SLACK, bx + 1 + SLACK, by + 1 + SLACK, bz + 1 + SLACK)
                || OilRide.copy(x, y, z) != null;
    }

    /**
     * Whether any of a stain may be on the screen this frame: the box of what its last look at the ground found (its
     * columns, from its lowest side face to the most a thing standing on its highest ground is painted) in the view. One
     * wholly out of it is neither drawn nor its ground looked at again (most of what a grown lair cost a frame behind
     * the player, or over the rock of a cave under it): not while it has not been looked at, its stain grows past what
     * was looked at, its crater is being dug, nor once something of its ground has changed (its box may be another now).
     */
    private static boolean within(LairClient.Seen seen, double radius, Vec3 cam) {
        Kept k = seen.kept;
        if (k.half < 0 || k.changed || radius + MORE > k.scannedReach || (seen.p.flags() & TremorLairPayload.DIGGING) != 0) {
            return true;
        }
        // Two blocks wider: a hill's copy of a block of it stands a little out of its place (OilRide).
        float x0 = (float) (k.cx - k.half - cam.x) - 2, z0 = (float) (k.cz - k.half - cam.z) - 2;
        return VIEW.testAab(x0, (float) (k.y0 - cam.y), z0, x0 + 2 * k.half + 5, (float) (k.y1 - cam.y), z0 + 2 * k.half + 5);
    }

    /** The light on face {@code d} of the voxel (x, y, z), asked for again only every few frames, not for each tone. */
    private static int light(Face face, ClientLevel level, int x, int y, int z, Direction d,
                             BlockPos.MutableBlockPos pos) {
        if (frame - face.litAt >= LIGHT_EVERY) {
            face.light = LevelRenderer.getLightColor(level, pos.set(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ()));
            face.litAt = frame + face.turn % LIGHT_EVERY;
        }
        return face.light;
    }

    /**
     * A rectangle on face {@code f} of the voxel at (ox, oy, oz) from the camera (a top {@code drop} below the block's
     * top; on the block's {@code copy} if a hill lifts it, null: on the block), from (u0, v0) to (u1, v1) along the
     * face's axes (blocks), lifted off the face along its normal ({@link #LIFT}, more far off); the oil's texture taken
     * where it lies on the face, {@code slide} down its v (a box's side higher than the block), covering what is under
     * it by {@code strength} (1: the oil itself, opaque). The voxel's place is kept in doubles down to each vertex,
     * and each corner is lifted by its own distance, not by its face's: two runs side by side on neighbouring blocks
     * must come out with the very same edge, or pixels of the bare ground show between them (a thin dotted line across
     * level ground; past 16 blocks, faces lifted each by its own distance parted along every edge of the blocks).
     */
    private static void quad(VertexConsumer out, Matrix4f m, int f, double ox, double oy, double oz, float drop,
                             DeformationRenderer.Copy copy, float u0, float v0, float u1, float v1, float slide, int light,
                             float strength, TextureAtlasSprite sprite) {
        int[] o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        Direction d = Direction.from3DDataValue(f);
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        int g = Math.min(255, Math.round(255 * shade[f]));
        int colour = Math.round(255 * strength) << 24 | g << 16 | g << 8 | g;
        for (int j = 0; j < 4; j++) {
            // Counter-clockwise seen from outside, as the belly's stain.
            float ca = j == 1 || j == 2 ? u1 : u0, cb = j >= 2 ? v1 : v0;
            double lx = o[0] + a[0] * ca + b[0] * cb, ly = o[1] + a[1] * ca + b[1] * cb - drop, lz = o[2] + a[2] * ca + b[2] * cb;
            double px = ox + lx, py = oy + ly, pz = oz + lz;
            float off = LIFT * Math.max(1f, (float) Math.sqrt(px * px + py * py + pz * pz) / LIFT_DISTANCE);
            // The texture never off its sprite, however far past the face's edge a run is drawn out, nor on its
            // very edge: there a pixel now and then took the sprite beside it in the atlas, and a run drawn out past
            // a ledge showed a thin bright line of some other texture along it.
            POINT[0] = px + nx * off;
            POINT[1] = py + ny * off;
            POINT[2] = pz + nz * off;
            if (copy != null) {
                OilRide.place(copy, ox, oy, oz, lx, ly, lz, nx, ny, nz, off, POINT);
            }
            // Turned as vertex(m, ...) turns it, and written in one call: 1.20.1's buffer writes a vertex of the block
            // format whole at once on its fast path, element by element through six calls otherwise (the same bytes).
            m.transformPosition((float) POINT[0], (float) POINT[1], (float) POINT[2], AT);
            put(out, AT.x, AT.y, AT.z, colour, sprite.getU(Mth.clamp(ca, INSET, 1 - INSET) * 16),
                    sprite.getV((1 - Mth.clamp(cb - slide, INSET, 1 - INSET)) * 16), OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        }
    }

    // ---- what changes the ground ----

    /**
     * A block the client sees become another (the server's word of one or of many, or the player's own guess): the
     * stains whose ground it may touch, its neighbours' faces with it, look at their ground again. Forge 47 tells
     * nothing of a section of blocks built again (NeoForge's AddSectionGeometryEvent, which NeoForge hears this by): a
     * client-only mixin calls this from the client level's own word of a changed block ({@code ClientLevelMixin}).
     * Asked from another thread, it is passed over.
     */
    public static void onBlockChanged(ClientLevel level, BlockPos pos) {
        if (Minecraft.getInstance().isSameThread()) {
            changed(level, pos.getX() - 1, pos.getY() - 1, pos.getZ() - 1, pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
        }
    }

    /** Measuring only: {@code every-<n>} ({@link #every}), or the looks since last asked and their time. */
    public static String dev(String what) {
        if (what.startsWith("every-")) {
            every = Integer.parseInt(what.substring("every-".length()));
            return "probe: a stain's ground looked at again " + (every > 0 ? "every " + every + " frames" : "only on a change");
        }
        String said = String.format(java.util.Locale.ROOT, "probe: stain looks %d, %.3f ms each, %.2f ms in all", looks,
                looks == 0 ? 0 : lookNanos / 1e6 / looks, lookNanos / 1e6);
        looks = 0;
        lookNanos = 0;
        return said;
    }

    /** A chunk came to the client or went: the stains over it look at their ground again (a gone one's bare). */
    static void onChunk(net.minecraftforge.event.level.ChunkEvent event) {
        if (event.getLevel() instanceof ClientLevel level) {
            net.minecraft.world.level.ChunkPos c = event.getChunk().getPos();
            changed(level, c.getMinBlockX(), Integer.MIN_VALUE / 2, c.getMinBlockZ(), c.getMaxBlockX(), Integer.MAX_VALUE / 2,
                    c.getMaxBlockZ());
        }
    }

    /** Something in the box (x0, y0, z0)..(x1, y1, z1) of {@code level} changed: each stain whose ground's box it meets. */
    private static void changed(net.minecraft.world.level.LevelAccessor level, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (LairClient.Seen seen : LairClient.LAIRS.values()) {
            Kept k = seen.kept;
            // The box within() looks for in the view: two blocks wider for a hill's copies, the heights its look found.
            if (seen.level == level && k.half >= 0 && x1 >= k.cx - k.half - 2 && x0 <= k.cx + k.half + 3
                    && z1 >= k.cz - k.half - 2 && z0 <= k.cz + k.half + 3 && y1 >= k.y0 && y0 <= k.y1) {
                k.changed = true;
            }
        }
    }

    // ---- the ground ----

    /**
     * Follows the ground out from the lair's middle column, as far as the stain may reach now ({@code reach} blocks,
     * less in the directions it reaches less): each column's ground is looked for from its neighbour's, a few blocks
     * up or down, so the stain keeps to one surface. Then the side faces left open to the air.
     */
    private static void scan(ClientLevel level, LairClient.Seen seen, double reach) {
        Kept k = seen.kept;
        k.changed = false;
        k.scanned = frame;
        k.scannedReach = reach;
        int half = (int) Math.ceil(reach) + 1, span = 2 * half + 1;
        if (k.half != half) {
            k.half = half;
            k.cx = Mth.floor(seen.p.x());
            k.cz = Mth.floor(seen.p.z());
            k.head = new int[span * span];
        }
        Arrays.fill(k.head, -1);
        k.count = 0;
        k.sideCount = 0;
        k.topCount = 0;
        k.laid.clear();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int from = Mth.floor(seen.p.y()) + 2, middle = half * span + half;
        for (int y = from; y >= from - CENTRE_DOWN && k.count == 0; y--) {
            if (top(level, k.cx, y, k.cz, pos) > 0 && top(level, k.cx, y + 1, k.cz, pos) == 0) {
                place(k, middle, y);
            }
        }
        // Out from the middle, each place's neighbours from it: a column the stain reaches at two heights (the bowl's
        // floor round the mouth, the passage it ran down into under it) is followed at both.
        for (int n = 0; n < k.count; n++) {
            int i = k.at[n], ix = i / span, iz = i % span, x = k.cx - half + ix, z = k.cz - half + iz, g = k.ground[n];
            k.top[n] = top(level, x, g, z, pos);
            k.wet[n] = wet(level, x, g, z, pos);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int jx = ix + d.getStepX(), jz = iz + d.getStepZ(), j = jx * span + jz;
                // Level with it or a step up there, following would find that very place again.
                if (jx < 0 || jz < 0 || jx >= span || jz >= span || placed(k, j, g) || placed(k, j, g + 1)) {
                    continue;
                }
                double ddx = x + d.getStepX() + 0.5 - seen.p.x(), ddz = z + d.getStepZ() + 0.5 - seen.p.z();
                if (Math.hypot(ddx, ddz) > reach * seen.stain.lobe(Math.atan2(ddz, ddx)) + 1) {
                    continue; // the stain does not come this far this way
                }
                int found = follow(level, x + d.getStepX(), z + d.getStepZ(), g, pos);
                if (found != NONE && !placed(k, j, found)) {
                    place(k, j, found);
                }
            }
        }
        int lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
        for (int n = 0; n < k.count; n++) {
            int i = k.at[n];
            k.laid.add(face(k.cx - half + i / span, k.ground[n], k.cz - half + i % span, Direction.UP));
            lowest = Math.min(lowest, k.ground[n]);
            highest = Math.max(highest, k.ground[n]);
        }
        // Side faces lie down to SIDE_DOWN under their ground, tops and walls up to UP over it (a display rising there too);
        // none found (its chunk not come yet): every height, so that a change anywhere over it has it looked at again.
        k.y0 = k.count == 0 ? Integer.MIN_VALUE / 2 : lowest - SIDE_DOWN - 1;
        k.y1 = k.count == 0 ? Integer.MAX_VALUE / 2 : highest + UP + 2;
        for (int n = 0; n < k.count; n++) {
            int i = k.at[n], x = k.cx - half + i / span, z = k.cz - half + i % span, g = k.ground[n];
            k.edges[n] = 0;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int y = g;
                for (int down = 0; down < SIDE_DOWN; y--, down++) {
                    float own = down == 0 ? k.top[n] : top(level, x, y, z, pos);
                    float other = top(level, x + d.getStepX(), y, z + d.getStepZ(), pos);
                    if (own == 0 || other >= own) {
                        break; // nothing of the column here, or its neighbour hides it from here down
                    }
                    side(k, level, x, y, z, d, down == 0, other, own);
                    if (down == 0) {
                        k.edges[n] |= (byte) edge(d);
                    }
                }
                // Under what hid it: the walls of a hollow the stain ran into beside it (a passage under the bowl's
                // floor, seen through its opening), the faces looking into the air over the neighbour's ground.
                int jx = i / span + d.getStepX(), jz = i % span + d.getStepZ();
                for (int o = jx < 0 || jz < 0 || jx >= span || jz >= span ? -1 : k.head[jx * span + jz]; o >= 0;
                     o = k.next[o]) {
                    for (int w = Math.min(y - 1, k.ground[o] + UP); w > k.ground[o]; w--) {
                        float own = top(level, x, w, z, pos), there = top(level, x + d.getStepX(), w, z + d.getStepZ(), pos);
                        if (own > there) {
                            side(k, level, x, w, z, d, top(level, x, w + 1, z, pos) == 0, there, own);
                        }
                    }
                }
            }
            // What stands over the ground here with air between and is followed to from nowhere (rubble on a
            // crater's floor, a ledge) lies in the stain too: its tops and open sides, as high as the stain climbs a
            // wall. The ground's block has none of the column's ground right over it.
            int high = Math.min(g + UP, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1);
            for (int y = g + 2; y <= high; y++) {
                float own = top(level, x, y, z, pos);
                if (own == 0) {
                    continue;
                }
                boolean open = top(level, x, y + 1, z, pos) == 0;
                int round = 0;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    float other = top(level, x + d.getStepX(), y, z + d.getStepZ(), pos);
                    if (other < own) {
                        side(k, level, x, y, z, d, open, other, own);
                        round |= edge(d);
                    }
                }
                if (own == 1 && top(level, x, y - 1, z, pos) == 0) {
                    // Its underside over the air too (the owner, 2026-11-22: under a ledge the bare block showed, cut off
                    // square where its painted sides ended).
                    side(k, level, x, y, z, Direction.DOWN, false, 0, 1);
                }
                if (open && k.laid.add(face(x, y, z, Direction.UP))) {
                    if (5 * k.topCount + 5 > k.tops.length) {
                        k.tops = Arrays.copyOf(k.tops, Math.max(200, k.tops.length * 2));
                    }
                    int at = 5 * k.topCount++;
                    k.tops[at] = x;
                    k.tops[at + 1] = y;
                    k.tops[at + 2] = z;
                    k.tops[at + 3] = round;
                    k.tops[at + 4] = Math.round(own * 16);
                }
            }
        }
    }

    /** Whether column {@code i} has a place of the ground at {@code y}. */
    private static boolean placed(Kept k, int i, int y) {
        for (int n = k.head[i]; n >= 0; n = k.next[n]) {
            if (k.ground[n] == y) {
                return true;
            }
        }
        return false;
    }

    /** A place of the ground the stain lies on: the block at {@code y} of column {@code i}. */
    private static void place(Kept k, int i, int y) {
        if (k.count == k.at.length) {
            int more = Math.max(256, 2 * k.count);
            k.at = Arrays.copyOf(k.at, more);
            k.ground = Arrays.copyOf(k.ground, more);
            k.next = Arrays.copyOf(k.next, more);
            k.top = Arrays.copyOf(k.top, more);
            k.wet = Arrays.copyOf(k.wet, more);
            k.edges = Arrays.copyOf(k.edges, more);
        }
        int n = k.count++;
        k.at[n] = i;
        k.ground[n] = y;
        k.next[n] = k.head[i];
        k.head[i] = n;
    }

    /** The key of face {@code d} of the voxel (x, y, z), as the kept faces are keyed. */
    private static long face(int x, int y, int z, Direction d) {
        return BlockPos.asLong(x, y, z) ^ (long) d.ordinal() << 61;
    }

    /**
     * A side face open to the air, rows {@code other..own} of it ({@code topmost}: its upper edge meets a top face), with
     * which of its edges are outer edges of its block ({@link #outer}).
     */
    private static void side(Kept k, ClientLevel level, int x, int y, int z, Direction d, boolean topmost, float other,
                             float own) {
        if (!k.laid.add(face(x, y, z, d))) {
            return;
        }
        if (6 * k.sideCount + 6 > k.sides.length) {
            k.sides = Arrays.copyOf(k.sides, Math.max(600, k.sides.length * 2));
        }
        int at = 6 * k.sideCount++;
        k.sides[at] = x;
        k.sides[at + 1] = y;
        k.sides[at + 2] = z;
        k.sides[at + 3] = d.get3DDataValue() | (topmost ? TOPMOST : 0) | outer(level, x, y, z, d) << OUTER;
        k.sides[at + 4] = Math.round(other * 16);
        k.sides[at + 5] = Math.round(own * 16);
    }

    /**
     * Which edges of face {@code d} of the voxel (x, y, z) are outer edges of its block (bits as {@link #ROUND}'s): beyond
     * the edge the voxel is no whole block of ground, so the block's face that way is open too and the paint on this
     * face must go on round the edge.
     */
    private static int outer(ClientLevel level, int x, int y, int z, Direction d) {
        int f = d.ordinal(), bits = 0;
        for (int e = 0; e < 4; e++) {
            int[] axis = e < 2 ? SwallowBlots.AXIS_U[f] : SwallowBlots.AXIS_V[f];
            int sign = e % 2 == 0 ? -1 : 1;
            bits |= top(level, x + sign * axis[0], y + sign * axis[1], z + sign * axis[2], OUTER_POS) < 1 ? 1 << e : 0;
        }
        return bits;
    }

    private static final BlockPos.MutableBlockPos OUTER_POS = new BlockPos.MutableBlockPos();

    /** The edge of a top face over its side face {@code d}: its u runs along z, its v along x. */
    private static int edge(Direction d) {
        return d == Direction.NORTH ? U_LOW : d == Direction.SOUTH ? U_HIGH : d == Direction.WEST ? V_LOW : V_HIGH;
    }

    /** The ground block of column (x, z) next to one whose ground block is at {@code g}: a few up, or down; or NONE. */
    private static int follow(ClientLevel level, int x, int z, int g, BlockPos.MutableBlockPos pos) {
        if (top(level, x, g + 1, z, pos) > 0) {
            int y = g + 1;
            for (int n = 1; n < UP && top(level, x, y + 1, z, pos) > 0; n++) {
                y++;
            }
            return top(level, x, y + 1, z, pos) > 0 ? NONE : y; // a wall too high: the stain stops at its foot
        }
        for (int y = g; y >= g - DOWN; y--) {
            if (top(level, x, y, z, pos) > 0) {
                return y;
            }
        }
        return NONE;
    }

    /**
     * The height of the top face of the block at (x, y, z) if it is ground the stain lies on (a whole opaque block, or
     * a lower one: a layer, a path, the oil's bed), else 0. The height it is seen at, not stood on: mud and soul sand
     * stand lower than they look, and the stain laid at their feet's height lay inside them, unseen, cut off square at
     * their edges; a single layer of snow, nothing to stand on, hid the stain under it.
     */
    private static float top(ClientLevel level, int x, int y, int z, BlockPos.MutableBlockPos pos) {
        BlockState state = level.getBlockState(pos.set(x, y, z));
        // No oil on the geophone (the owner, 2026-11-22): the stain lies on what it stands on, under it.
        if (state.isAir() || state.is(tremor.item.TremorItems.GEOPHONE.get())
                || !state.getFluidState().isEmpty() && !state.is(TremorBlocks.OIL_BED.get())
                || state.getCollisionShape(level, pos).isEmpty()
                && !(state.getBlock() instanceof net.minecraft.world.level.block.SnowLayerBlock)) {
            return 0;
        }
        VoxelShape shape = state.getShape(level, pos);
        if (shape.isEmpty()) {
            return 0;
        }
        double max = shape.max(Direction.Axis.Y);
        return state.isSolidRender(level, pos) || max < 1 ? (float) max : 0;
    }

    /** The surface (y) of the oil standing over the ground block at (x, g, z), or in it (its bed); NaN if none. */
    private static float wet(ClientLevel level, int x, int g, int z, BlockPos.MutableBlockPos pos) {
        if (level.getBlockState(pos.set(x, g, z)).is(TremorBlocks.OIL_BED.get())) {
            return g + OIL_TOP;
        }
        int y = g;
        while (y < g + 6 && level.getFluidState(pos.set(x, y + 1, z)).is(TremorFluids.OIL_TAG)) {
            y++;
        }
        return y == g ? Float.NaN : y + OIL_TOP;
    }

    /**
     * Block displays (a heap's column rising, a closing cell sliding in, a pillar's build) are drawn through the stain
     * where it lies on their cell, as the ground's copies are ({@link #dim}): as dark as the paint makes their block
     * once it is laid, so nothing changes shade when the block takes over.
     */
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(EntityType.BLOCK_DISPLAY, Stained::new);
    }

    private static final class Stained extends DisplayRenderer.BlockDisplayRenderer {
        Stained(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public void renderInner(Display.BlockDisplay shown, Display.BlockDisplay.BlockRenderState state, PoseStack pose,
                                MultiBufferSource buffers, int light, float partialTick) {
            // Drawn a few depth steps toward the camera (24-bit, the game's near plane: 8 steps at d blocks are
            // d * d / 104858 blocks), so that over the block it hands over to (a heap's column, a carved block until it
            // goes) it is the display alone that is seen, at any distance: held 0.002 off that block's faces, it lay
            // within a hair of the stain's paint on them, and from 16 blocks on the two fought in stripes.
            Vec3 to = shown.position().add(0.5, 0.5, 0.5)
                    .subtract(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
            float pull = (float) (-to.length() / 104858);
            // 1.20.1's pose holds the camera's turn (1.21.1's model-view held it): the pull, along the world's line to
            // the camera, turned into the view's axes as the pose's own are.
            org.joml.Vector3f by = new org.joml.Vector3f((float) to.x * pull, (float) to.y * pull, (float) to.z * pull)
                    .mulTranspose(com.mojang.blaze3d.systems.RenderSystem.getInverseViewRotationMatrix());
            pose.last().pose().translateLocal(by.x, by.y, by.z);
            int dim = dim(shown.getBlockX(), shown.getBlockY(), shown.getBlockZ());
            super.renderInner(shown, state, pose, dim == 255 ? buffers
                    : type -> new Dimmed(buffers.getBuffer(type), dim / 255f), light, partialTick);
            ClosingCoat.draw(shown, pose, buffers, light); // a closing block's oil and web, as the rock it comes from has
        }
    }

    /** Passes vertices on with their colour taken down by a factor (a display drawn through the stain). */
    private record Dimmed(VertexConsumer to, float dim) implements VertexConsumer {
        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            to.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a) {
            to.color(Math.round(r * dim), Math.round(g * dim), Math.round(b * dim), a);
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            to.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            to.overlayCoords(u, v);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            to.uv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            to.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            to.endVertex();
        }

        @Override
        public void defaultColor(int r, int g, int b, int a) {
            to.defaultColor(Math.round(r * dim), Math.round(g * dim), Math.round(b * dim), a);
        }

        @Override
        public void unsetDefaultColor() {
            to.unsetDefaultColor();
        }
    }

    /** The index of column (x, z) in what is kept of the lair, or -1 if it lies outside. */
    private static int column(Kept k, int x, int z) {
        int ix = x - k.cx + k.half, iz = z - k.cz + k.half, span = 2 * k.half + 1;
        return ix < 0 || iz < 0 || ix >= span || iz >= span ? -1 : ix * span + iz;
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }
}
