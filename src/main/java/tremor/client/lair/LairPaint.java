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
import net.minecraft.client.renderer.ItemBlockRenderTypes;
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
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.block.TremorBlocks;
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
 * and under a roof stays under it), looked at again every few frames and every other frame while the crater is dug.
 * What of each face never changes (its texels' needs) is worked out once, off the render thread; a face well inside
 * a zone is one quad, only those on an edge are cut texel by texel, again as the stain moves. A tremor's hill carries
 * the darkening on its copies, block by block: the deformation renderer asks {@link #dim} for each column it draws
 * (every kind of copy it has, which faces painted over them never covered). Plants standing on it are drawn again over
 * themselves, darkened with it (as the belly's stain does). On the darkened ground the oil heaves: small boxes of it,
 * a few texels across on the same grid, swell up out of the ground and sink back, each at its own place and time.
 * Render thread, but for the needs.
 */
public final class LairPaint {
    private static final ResourceLocation OIL = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/oil_still");
    /** How far a run lies out of its face (blocks), more far off, as the belly's stain. */
    private static final float LIFT = 0.0015f, LIFT_DISTANCE = 16;
    /** The oil's texture is taken this far inside its sprite's edges (a sixteenth of a texel). */
    private static final float INSET = 1 / 256f;
    /** {@link LairRules#SOAKED}: shared with the heaps' displays, which are drawn as dark as this paints them. */
    private static final float SOAKED = LairRules.SOAKED, DAMP = LairRules.DAMP;
    private static final int BLACK = 0, SOAK = 1, WET = 2;
    private static final float[] STRENGTH = {1, SOAKED, DAMP};
    /** How far a plant's dark copy is drawn toward the camera (blocks), and how near the camera plants are darkened. */
    private static final double PLANT_PULL = 0.01, PLANT_NEAR = 48;
    /** The stain is looked for this far past its radius (blocks): beyond lie only its rarest spatters. */
    private static final double MORE = 6.5;
    /** The ground is followed up to this many blocks up a step and this many down, and a side face this far down. */
    private static final int UP = 12, DOWN = 14, SIDE_DOWN = 14, CENTRE_DOWN = 48;
    /** The ground is looked at again every this many frames. */
    private static final int SCAN_EVERY = 12;
    /**
     * A face an edge crosses is cut again when the stain has moved a texel, or after this long (seconds: the rim's
     * drift is slow); such faces are spread over this many turns, so that they do not all come due in one frame.
     */
    private static final double RIM_SECONDS = 0.2, TEXEL = 1 / 16.0;
    private static final int TURNS = 16;
    /** The light on a face is asked for again every this many frames. */
    private static final int LIGHT_EVERY = 8;
    /** A lair farther than this from the camera (blocks, across, past its radius) is not drawn. */
    private static final double FAR = 224;
    private static final int NONE = Integer.MIN_VALUE;
    /** A side face of its column's top block: its upper edge meets the top face. */
    private static final int TOPMOST = 1 << 8;
    /**
     * Which edges of a run are drawn out past their face's edge by the run's own lift, so that two faces meeting at
     * a corner (each drawn a hair off its block) leave no line of the bare block between them: at the low and the
     * high end of the face's first axis, and of its second.
     */
    private static final int U_LOW = 1, U_HIGH = 2, V_LOW = 4, V_HIGH = 8, ROUND = 15;
    /** The height of oil standing in a block (a source's surface). */
    private static final float OIL_TOP = 8 / 9f;
    /** A heave lives this long (ticks) and more by chance, rises this high (texels) and more. */
    private static final int HEAVE_LIFE = 50, HEAVE_LIFE_MORE = 70;
    private static final double HEAVE_HIGH = 1.2, HEAVE_HIGH_MORE = 3.6;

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

        /** How dark the face is over all (0: untouched, 1: all black), for what stands on it. */
        float dark() {
            return (texels[BLACK] + SOAKED * texels[SOAK] + DAMP * texels[WET]) / 256;
        }
    }

    private record Ready(long key, LairStain.Face face) {
    }

    /** A small box of oil swelling out of the ground and sinking back: its corner texel, size, height, birth, life. */
    private record Heave(int tx, int tz, int size, double high, double born, double life) {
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
        final List<Heave> heaves = new ArrayList<>();
        /** The radius it was drawn at in the frame before (0: not drawn), and voxels' needs asked by {@link #dim}. */
        double shown;
        final Long2FloatOpenHashMap needs = new Long2FloatOpenHashMap();

        Kept() {
            needs.defaultReturnValue(Float.NaN);
        }
    }

    private static final int[] FULL = {0, 0, 16, 16};
    private static final int[] rowsAll = new int[16], rowsSoak = new int[16], rowsBlack = new int[16],
            rects = new int[4 * 256];
    private static final float[] shade = new float[6];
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
        double now = mc.level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        TextureAtlasSprite sprite = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(OIL);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = mc.level.getShade(d, true);
        }
        Vec3 cam = event.getCamera().getPosition();
        Vector3f look = event.getCamera().getLookVector();
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity();
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands. Put into the game's own, with Iris
        // among the mods (its shaders on or off) the stain was drawn later in the frame, when the camera's turn is
        // the matrix again: turned twice, it hung in the air and swung with the view.
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        Matrix4f m = event.getModelViewMatrix();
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
            buffers.endBatch(layer); // each layer has a buffer of its own there: a plant's dark copy may be of any
        }
        // What only darkens the ground, over everything solid drawn so far (the hills' copies among it).
        VertexConsumer out = buffers.getBuffer(LairType.DARKENING);
        for (int i = 0; i < later; i++) {
            Face f = laterFace[i];
            Direction d = Direction.from3DDataValue(laterAt[6 * i + 3] & 7);
            for (int tone = SOAK; tone <= WET; tone++) {
                emit(out, m, mc.level, f, tone, laterAt[6 * i], laterAt[6 * i + 1], laterAt[6 * i + 2], d,
                        laterHeight[i], laterAt[6 * i + 4], laterAt[6 * i + 5], laterAt[6 * i + 3] >> 8, cam, sprite, pos);
            }
            laterFace[i] = null;
        }
        buffers.endBatch(LairType.DARKENING);
        view.popMatrix();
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
        if (frame - k.scanned >= (digging ? 2 : SCAN_EVERY) || radius + MORE > k.scannedReach) {
            scan(level, seen, radius + MORE + 1.5);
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
            if (overlap) {
                f = joined(seen, f, x, y, z, Direction.UP, seconds, level, pos);
            }
            if (f == null || f.n[BLACK] + f.n[SOAK] + f.n[WET] == 0) {
                continue;
            }
            emit(out, m, level, f, BLACK, x, y, z, Direction.UP, k.top[n], 0, 16, ROUND, cam, sprite, pos);
            keep(f, x, y, z, Direction.UP, k.top[n], 0, 16, k.edges[n]);
            if (dx * dx + dy * dy + dz * dz < PLANT_NEAR * PLANT_NEAR) {
                for (int up = 1; up <= 2; up++) {
                    if (plant(buffers, m, level, pos.set(x, y + up, z), cam, f.dark())) {
                        out = buffers.getBuffer(RenderType.solid()); // the plant's layer may have closed the batch
                    }
                }
            }
        }
        for (int n = 0; n < k.sideCount; n++) {
            int x = k.sides[6 * n], y = k.sides[6 * n + 1], z = k.sides[6 * n + 2];
            Direction d = Direction.from3DDataValue(k.sides[6 * n + 3] & 7);
            if ((x + 0.5 - cam.x) * look.x + (y + 0.5 - cam.y) * look.y + (z + 0.5 - cam.z) * look.z < -3) {
                ask(seen, x, y, z, d.ordinal());
                continue;
            }
            Face f = face(seen, x, y, z, d.ordinal(), radius, soaked, black, seconds);
            if (overlap) {
                f = joined(seen, f, x, y, z, d, seconds, level, pos);
            }
            if (f != null && f.n[BLACK] + f.n[SOAK] + f.n[WET] > 0) {
                emit(out, m, level, f, BLACK, x, y, z, d, 1, k.sides[6 * n + 4], k.sides[6 * n + 5], ROUND, cam, sprite,
                        pos);
                keep(f, x, y, z, d, 1, k.sides[6 * n + 4], k.sides[6 * n + 5],
                        (k.sides[6 * n + 3] & TOPMOST) != 0 ? V_HIGH : 0);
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
            if (overlap) {
                f = joined(seen, f, x, y, z, Direction.UP, seconds, level, pos);
            }
            if (f != null && f.n[BLACK] + f.n[SOAK] + f.n[WET] > 0) {
                emit(out, m, level, f, BLACK, x, y, z, Direction.UP, height, 0, 16, ROUND, cam, sprite, pos);
                keep(f, x, y, z, Direction.UP, height, 0, 16, k.tops[5 * n + 3]);
            }
        }
        heaves(out, m, level, seen, now, cam, sprite, pos);
    }

    /**
     * How much of its colour a hill's copy of the voxel (x, y, z) keeps (0..255; 255: all of it), asked by the
     * deformation renderer for each column it draws: on a lair the ground is dark, and so is what a tremor lifts
     * of it. By the voxel's middle, the three tones going over into each other within a block (a copy is one tone
     * all over: under a moving hill the ragged edge is not missed, and a stain that breathes does not flick it).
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
            if (other == seen || !other.kept.laid.contains(key)) {
                continue; // only where the other's own scan lays the face too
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
        double ox = x - cam.x, oy = y - cam.y - (d == Direction.UP ? 1 - height : 0), oz = z - cam.z;
        float off = LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / LIFT_DISTANCE);
        int[] r = face.rects[tone];
        for (int n = 0; n < face.n[tone]; n++) {
            int r0 = Math.max(v0, r[4 * n + 1]), r1 = Math.min(v1, r[4 * n + 3]);
            if (r1 > r0) {
                // Past the corner by twice the lift: two runs that only met there, each on its own plane, left
                // pixels of the bare block's edge between them (a thin bright line along a ledge).
                quad(out, m, f, ox, oy, oz, r[4 * n] == 0 && (round & U_LOW) != 0 ? -2 * off : r[4 * n] / 16f,
                        r0 == 0 && (round & V_LOW) != 0 ? -2 * off : r0 / 16f,
                        r[4 * n + 2] == 16 && (round & U_HIGH) != 0 ? 1 + 2 * off : r[4 * n + 2] / 16f,
                        r1 == 16 && (round & V_HIGH) != 0 ? 1 + 2 * off : r1 / 16f, off, 0, light, STRENGTH[tone],
                        sprite);
            }
        }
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
     * A rectangle on face {@code f} of the voxel at (ox, oy, oz) from the camera, from (u0, v0) to (u1, v1) along the
     * face's axes (blocks), {@code off} blocks off the face along its normal; the oil's texture taken where it lies on
     * the face, {@code slide} down its v (a box's side higher than the block), covering what is under it by
     * {@code strength} (1: the oil itself, opaque). The voxel's place is kept in doubles down to each vertex: two
     * runs side by side on neighbouring blocks must come out with the very same edge, or pixels of the bare ground
     * show between them (a thin dotted line across level ground).
     */
    private static void quad(VertexConsumer out, Matrix4f m, int f, double ox, double oy, double oz, float u0, float v0,
                             float u1, float v1, float off, float slide, int light, float strength,
                             TextureAtlasSprite sprite) {
        int[] o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        Direction d = Direction.from3DDataValue(f);
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        int g = Math.min(255, Math.round(255 * shade[f]));
        int colour = Math.round(255 * strength) << 24 | g << 16 | g << 8 | g;
        for (int j = 0; j < 4; j++) {
            // Counter-clockwise seen from outside, as the belly's stain.
            float ca = j == 1 || j == 2 ? u1 : u0, cb = j >= 2 ? v1 : v0;
            // The texture never off its sprite, however far past the face's edge a run is drawn out, nor on its
            // very edge: there a pixel now and then took the sprite beside it in the atlas, and a run drawn out past
            // a ledge showed a thin bright line of some other texture along it.
            out.addVertex(m, (float) (ox + o[0] + a[0] * ca + b[0] * cb + nx * off),
                            (float) (oy + o[1] + a[1] * ca + b[1] * cb + ny * off),
                            (float) (oz + o[2] + a[2] * ca + b[2] * cb + nz * off)).setColor(colour)
                    .setUv(sprite.getU(Mth.clamp(ca, INSET, 1 - INSET)),
                            sprite.getV(1 - Mth.clamp(cb - slide, INSET, 1 - INSET)))
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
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
        for (int n = 0; n < k.count; n++) {
            int i = k.at[n];
            k.laid.add(face(k.cx - half + i / span, k.ground[n], k.cz - half + i % span, Direction.UP));
        }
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
                    side(k, x, y, z, d, down == 0, other, own);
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
                            side(k, x, w, z, d, top(level, x, w + 1, z, pos) == 0, there, own);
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
                        side(k, x, y, z, d, open, other, own);
                        round |= edge(d);
                    }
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

    /** A side face open to the air, rows {@code other..own} of it ({@code topmost}: its upper edge meets a top face). */
    private static void side(Kept k, int x, int y, int z, Direction d, boolean topmost, float other, float own) {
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
        k.sides[at + 3] = d.get3DDataValue() | (topmost ? TOPMOST : 0);
        k.sides[at + 4] = Math.round(other * 16);
        k.sides[at + 5] = Math.round(own * 16);
    }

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
        if (state.isAir() || !state.getFluidState().isEmpty() && !state.is(TremorBlocks.OIL_BED.get())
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

    // ---- the plants ----

    /**
     * A plant standing on the stain goes dark with it: drawn again over itself, its colour taken down by how dark the
     * face under it is ({@code dark}: 1 for all black). False if there is none there.
     */
    private static boolean plant(MultiBufferSource.BufferSource buffers, Matrix4f m, ClientLevel level, BlockPos pos,
                                 Vec3 cam, double dark) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.isSolidRender(level, pos) || !state.getFluidState().isEmpty()
                || state.getRenderShape() != RenderShape.MODEL || dark <= 0
                || !state.getCollisionShape(level, pos).isEmpty()) {
            return false; // not leaves either: a crown a few blocks over the stain stays as it is
        }
        PoseStack pose = new PoseStack();
        pose.mulPose(m);
        // Drawn after the plants themselves (the stage), a hair toward the camera so the dark copy wins over them.
        double dx = pos.getX() + 0.5 - cam.x, dy = pos.getY() + 0.5 - cam.y, dz = pos.getZ() + 0.5 - cam.z;
        double pull = PLANT_PULL / Math.max(1e-3, Math.sqrt(dx * dx + dy * dy + dz * dz));
        pose.translate(pos.getX() - cam.x - dx * pull, pos.getY() - cam.y - dy * pull, pos.getZ() - cam.z - dz * pull);
        RenderType type = ItemBlockRenderTypes.getChunkRenderType(state);
        VertexConsumer darker = new Dimmed(buffers.getBuffer(type), (float) (1 - dark));
        Minecraft.getInstance().getBlockRenderer().renderBatched(state, pos, level, pose, darker, false,
                RandomSource.create(state.getSeed(pos)), ModelData.EMPTY, type);
        return true;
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
            pose.last().pose().translateLocal((float) to.x * pull, (float) to.y * pull, (float) to.z * pull);
            int dim = dim(shown.getBlockX(), shown.getBlockY(), shown.getBlockZ());
            super.renderInner(shown, state, pose, dim == 255 ? buffers
                    : type -> new Dimmed(buffers.getBuffer(type), dim / 255f), light, partialTick);
        }
    }

    /** Passes vertices on with their colour taken down by a factor (a plant going dark with the stain). */
    private record Dimmed(VertexConsumer to, float dim) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(Math.round(r * dim), Math.round(g * dim), Math.round(b * dim), a);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }

    // ---- the heaving ----

    /**
     * A client tick of a lair's heaving: now and then a new small box of oil starts to swell at a place on its
     * darkened ground (on the black it would not be seen), more of them the wider the lair is and while it breathes
     * out; those that have sunk back are forgotten.
     */
    static void tick(LairClient.Seen seen, ClientLevel level) {
        Kept k = seen.kept;
        double now = level.getGameTime();
        k.heaves.removeIf(h -> now >= h.born + h.life);
        double radius = seen.radius(now);
        if (radius < LairRules.POOL_RADIUS + 1 || k.count == 0 || seen.p.r1() < seen.p.r0() && seen.p.r1() == 0) {
            return; // none on a pool, on one unseen, or on one drawing back for good
        }
        RandomSource random = level.random;
        int wanted = (int) Math.max(2, Math.min(64, radius * radius * 0.13));
        double breath = seen.stain.breath(now / 20) / LairStain.BREATH;
        if (k.heaves.size() >= wanted || random.nextDouble() > 0.4 + 0.25 * breath) {
            return;
        }
        double angle = random.nextDouble() * 2 * Math.PI, d = radius * 0.85 * Math.sqrt(random.nextDouble());
        int size = 3 + (int) (random.nextDouble() * random.nextDouble() * 6);
        int tx = Mth.floor((seen.p.x() + Math.cos(angle) * d) * 16), tz = Mth.floor((seen.p.z() + Math.sin(angle) * d) * 16);
        // Within one block's top, on the grid.
        tx -= Math.max(0, Math.floorMod(tx, 16) + size - 16);
        tz -= Math.max(0, Math.floorMod(tz, 16) + size - 16);
        int n = highest(k, column(k, tx >> 4, tz >> 4));
        if (n < 0) {
            return;
        }
        int ty = 16 * k.ground[n] + 15;
        double inside = radius - LairStain.RIM - LairStain.BREATH - 0.4, outside = LairRules.black(radius) + 0.5;
        for (int c = 0; c < 4; c++) {
            double need = seen.stain.need(tx + (c & 1) * (size - 1), ty, tz + (c >> 1) * (size - 1));
            if (need >= inside || need < outside) {
                return; // not all darkened ground under it
            }
        }
        k.heaves.add(new Heave(tx, tz, size, HEAVE_HIGH + HEAVE_HIGH_MORE * random.nextDouble() * (0.4 + 0.1 * size),
                now, HEAVE_LIFE + HEAVE_LIFE_MORE * random.nextDouble()));
    }

    /** The highest place of the ground in column {@code i} (-1: none, or no column). */
    private static int highest(Kept k, int i) {
        int best = -1;
        for (int n = i < 0 ? -1 : k.head[i]; n >= 0; n = k.next[n]) {
            if (best < 0 || k.ground[n] > k.ground[best]) {
                best = n;
            }
        }
        return best;
    }

    /** The index of column (x, z) in what is kept of the lair, or -1 if it lies outside. */
    private static int column(Kept k, int x, int z) {
        int ix = x - k.cx + k.half, iz = z - k.cz + k.half, span = 2 * k.half + 1;
        return ix < 0 || iz < 0 || ix >= span || iz >= span ? -1 : ix * span + iz;
    }

    /** The heaves as boxes of the oil standing on the darkened ground: a top and four sides each. */
    private static void heaves(VertexConsumer out, Matrix4f m, ClientLevel level, LairClient.Seen seen, double now,
                               Vec3 cam, TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos) {
        Kept k = seen.kept;
        for (Heave h : k.heaves) {
            int x = h.tx >> 4, z = h.tz >> 4, i = highest(k, column(k, x, z));
            double age = (now - h.born) / h.life;
            if (i < 0 || age <= 0 || age >= 1) {
                continue;
            }
            // Up over the first part of its time, held a while, down over the rest: nothing of it comes or goes at once.
            double up = age < 0.45 ? smooth(age / 0.45) : age < 0.6 ? 1 : 1 - smooth((age - 0.6) / 0.4);
            float high = (float) (h.high * up / 16);
            double base = !Float.isNaN(k.wet[i]) ? k.wet[i] : k.ground[i] + k.top[i];
            int by = Mth.floor(base - 1e-4);
            float from = (float) (base - by), u0 = Math.floorMod(h.tx, 16) / 16f, w0 = Math.floorMod(h.tz, 16) / 16f,
                    s = h.size / 16f;
            int light = LevelRenderer.getLightColor(level, pos.set(x, by + 1, z));
            double ox = x - cam.x, oy = by - cam.y, oz = z - cam.z;
            // Never lower than the paint's own lift: just born or all but gone, its top lay on the ground's face and
            // fought it for the pixels in stripes.
            high += LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / LIFT_DISTANCE);
            // The top (its u runs along z, its v along x), then the sides, each on its own plane inside the block.
            quad(out, m, Direction.UP.ordinal(), ox, oy, oz, w0, u0, w0 + s, u0 + s, from + high - 1, 0, light, 1, sprite);
            float slide = Math.max(0, from + high - 1);
            quad(out, m, Direction.NORTH.ordinal(), ox, oy, oz, 1 - u0 - s, from, 1 - u0, from + high, -w0, slide, light,
                    1, sprite);
            quad(out, m, Direction.SOUTH.ordinal(), ox, oy, oz, u0, from, u0 + s, from + high, w0 + s - 1, slide, light,
                    1, sprite);
            quad(out, m, Direction.WEST.ordinal(), ox, oy, oz, w0, from, w0 + s, from + high, -u0, slide, light, 1,
                    sprite);
            quad(out, m, Direction.EAST.ordinal(), ox, oy, oz, 1 - w0 - s, from, 1 - w0, from + high, u0 + s - 1, slide,
                    light, 1, sprite);
        }
    }

    private static double smooth(double v) {
        v = Math.max(0, Math.min(1, v));
        return v * v * (3 - 2 * v);
    }
}
