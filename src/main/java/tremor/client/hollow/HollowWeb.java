package tremor.client.hollow;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import com.mojang.blaze3d.vertex.PoseStack;
import tremor.Tremor;
import tremor.client.render.DeformationRenderer;
import tremor.core.path.PathMap;
import tremor.core.shape.SwallowBlots;
import tremor.network.TremorHollowStatePayload;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The creature's web over every way of the hollow, the sign of the way ({@link VeinWeb} lays it): always there, lit
 * by the place's own light (no lower than {@link HollowVein#LIGHT_FLOOR}), denser round a heart in every way. On each
 * beat a front of the heart's light ({@code lair_vein_lit}, full brightness, head and tail as {@link PulseShade}
 * shades them) leaves the heart and runs out through the web at {@link HollowPaths#SPEED} by way from it, into every
 * way, dimmer the farther it runs, each strand a little out of step; each place belongs to the nearest living heart by
 * way, and where two hearts' regions meet their fronts die out (not where their beats run the same way, down a way
 * that leads to both: there the nearer lights it, {@link VeinWeb#together}). {@code /tremor hollow vein flow in} turns the fronts
 * toward the heart, arriving on its beat. A broken heart: the fronts in its region run back into it and go out, and its
 * places join the regions of the others, their fronts coming in from the next beat on.
 * <p>
 * The faces are worked out on a worker whenever the hollow's blocks are read again ({@link HollowPaths}), nearest the
 * player first, each once, again only where the blocks round it change; they grow in and fade out texel by texel. Drawn
 * as rectangles of texels just off the faces (as {@link HollowVein} draws), moving with the hollow's ground, only where
 * the eyes can see them: in front of the camera, within the fog, and not behind rock (a cell much farther from the
 * player by way than in a straight line is behind it). Off with {@code hollowVein} or {@code hollowSigns} off, and with
 * {@code /tremor hollow vein style trail} (the old vein). Main and render thread.
 */
public final class HollowWeb {
    /** The web at rest is drawn this far at most (blocks): past it the place's dim light shows nothing in the fog. */
    private static final double REST_MOST = 10;
    private static final float LIFT = 0.0025f, LIFT_DISTANCE = 16;
    /** Faces are kept in sections of 2^this blocks a side, for what the camera sees. */
    private static final int SECTION = 3;
    /** Faces handed over from the worker in one batch, and batches taken in one tick at most. */
    private static final int BATCH = 256, BATCHES_A_TICK = 8;
    /** What the eyes can see is walked this far round the player (blocks, along x and z, and along y), on a worker... */
    private static final int SEE_XZ = 19, SEE_Y = 10;
    /** ...and a cell is behind rock when its way from the player is longer than this times the line to it, and more. */
    private static final double SEE_RATIO = 1.45, SEE_SLACK = 2.5;
    /** The fronts toward a heart are counted this far ahead (blocks of way). */
    private static final double FARTHEST = 150;
    private static final int LOG_FRAMES = 300;

    /** A batch from the worker: the faces gone, or the faces made, of one round of work. */
    private record Handed(int round, long[] gone, VeinWeb.Face[] made) {
    }

    private static ClientLevel owner;
    private static int event, round;
    private static final Map<Long, VeinWeb.Face> faces = new HashMap<>();
    private static final Map<Long, List<VeinWeb.Face>> sections = new HashMap<>();
    private static final List<VeinWeb.Face> leaving = new ArrayList<>();
    private static final ConcurrentLinkedQueue<Handed> handed = new ConcurrentLinkedQueue<>();
    private static CompletableFuture<Void> job;
    private static AtomicBoolean stop = new AtomicBoolean();
    /** The maps' version the faces were last brought up to, and the cells they were made over. */
    private static int builtVersion = Integer.MIN_VALUE;
    private static PathMap.Cells builtCells;
    /** Every heart of the hollow so far, in the order first seen: its block, its map (a broken one's last), broken when. */
    private static final List<BlockPos> hearts = new ArrayList<>();
    private static final List<PathMap> heartMaps = new ArrayList<>();
    private static final List<Double> brokenAt = new ArrayList<>();
    /** The ways round the player, for what the eyes can see, the walk of the next on a worker, and where it was from. */
    private static PathMap seen;
    private static CompletableFuture<PathMap> seeing;
    private static int seenX, seenY, seenZ, seenVersion;

    // A frame's work, kept between frames.
    private static double[][] frontAt = new double[0][], frontBorn = new double[0][];
    private static int[] frontCount = new int[0];
    private static double[] frontShare = new double[0];
    private static final byte[] lit = new byte[256];
    private static final int[] rows = new int[64], tmp = new int[4 * 256], restRects = new int[256];
    /** The lit rectangles of a frame, and for each lit face: where its rectangles start, how many, its lift. */
    private static final IntArrayList litRects = new IntArrayList(), litSpans = new IntArrayList();
    private static final List<VeinWeb.Face> litFaces = new ArrayList<>(), NEAR = new ArrayList<>();
    private static final List<DeformationRenderer.Copy> litCopies = new ArrayList<>();
    private static final float[] restUv = new float[8], litUv = new float[8];
    private static long frameNanos, frameMost, cleanMost, collected, frameCount, facesDrawn, restDrawn, litDrawn;
    private static volatile long seenNanos;
    private static final List<java.lang.management.GarbageCollectorMXBean> COLLECTORS =
            java.lang.management.ManagementFactory.getGarbageCollectorMXBeans();

    private HollowWeb() {
    }

    /** Whether the web is drawn: the signs on, the client config {@code hollowVein}, and not the old vein chosen. */
    static boolean on() {
        return HollowPaths.on() && tremor.config.TremorConfig.CLIENT.hollowVein.get()
                && !tremor.hollow.HollowCommands.veinTrail();
    }

    /** Keeps the hearts, takes what the worker made, sets it to work on a new reading, walks the ways round the player. */
    public static void onClientTick(TickEvent.ClientTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        TremorHollowStatePayload state = ClientHollow.state();
        if (level != owner || state == null || !on() || state.event() != event || mc.player == null) {
            reset(level, state);
            return;
        }
        double now = level.getGameTime();
        for (BlockPos node : state.nodes()) {
            if (!hearts.contains(node)) {
                hearts.add(node);
                heartMaps.add(null);
                brokenAt.add(Double.NaN);
            }
        }
        for (int h = 0; h < hearts.size(); h++) {
            PathMap map = HollowPaths.map(hearts.get(h));
            if (map != null) {
                heartMaps.set(h, map);
            }
            if (Double.isNaN(brokenAt.get(h)) && !state.nodes().contains(hearts.get(h))) {
                brokenAt.set(h, now);
            }
        }
        Handed hand;
        for (int b = 0; b < BATCHES_A_TICK && (hand = handed.poll()) != null; b++) {
            if (hand.round() != round) {
                continue;
            }
            if (hand.gone() != null) {
                for (long key : hand.gone()) {
                    leave(faces.remove(key), now);
                }
            } else {
                for (VeinWeb.Face face : hand.made()) {
                    leave(faces.put(face.key, face), now);
                    face.born = now;
                    if (face.texels.length > 0) {
                        sections.computeIfAbsent(section(face), k -> new ArrayList<>()).add(face);
                    }
                }
            }
        }
        leaving.removeIf(face -> now - face.gone > HollowVein.FADE_TICKS + 1);
        PathMap.Cells cells = HollowPaths.cells();
        int[] box = HollowPaths.box();
        if (cells != null && box != null && (job == null || job.isDone()) && handed.isEmpty()
                && HollowPaths.version() != builtVersion && heartMaps.stream().anyMatch(m -> m != null)) {
            work(cells, box, mc.player);
        }
        LocalPlayer player = mc.player;
        int fx = player.getBlockX(), fy = player.getBlockY(), fz = player.getBlockZ();
        if (seeing != null && seeing.isDone()) {
            seen = seeing.join();
            seeing = null;
        }
        if (cells != null && seeing == null && (seen == null || fx != seenX || fy != seenY || fz != seenZ
                || seenVersion != HollowPaths.version())) {
            seenX = fx;
            seenY = fy;
            seenZ = fz;
            seenVersion = HollowPaths.version();
            seeing = CompletableFuture.supplyAsync(() -> {
                long started = System.nanoTime();
                PathMap walked = PathMap.walk(cells, fx - SEE_XZ, fy - SEE_Y, fz - SEE_XZ, fx + SEE_XZ, fy + SEE_Y,
                        fz + SEE_XZ, fx, fy, fz);
                seenNanos = Math.max(seenNanos, System.nanoTime() - started);
                return walked;
            }, Util.backgroundExecutor());
        }
    }

    /** Sets the worker to bring the web up to the blocks as {@code cells} read them. */
    private static void work(PathMap.Cells cells, int[] box, LocalPlayer player) {
        builtVersion = HollowPaths.version();
        PathMap.Cells before = builtCells;
        builtCells = cells;
        Set<Long> had = new HashSet<>(faces.keySet());
        List<PathMap> maps = new ArrayList<>(heartMaps);
        Set<Long> bare = new HashSet<>();
        for (int h = 0; h < hearts.size(); h++) {
            // A living heart only: what stands where a broken one stood is rock as any other, under the web (bare, it
            // was a clean block among the vines: the owner, 2026-11-28).
            if (Double.isNaN(brokenAt.get(h))) {
                bare.add(VeinTrace.key(hearts.get(h).getX(), hearts.get(h).getY(), hearts.get(h).getZ()));
            }
        }
        for (int[] cache : HollowPaths.caches()) {
            bare.add(VeinTrace.key(cache[0], cache[1], cache[2]));
        }
        double px = player.getX(), py = player.getY(), pz = player.getZ();
        AtomicBoolean halt = stop;
        int mine = round;
        boolean first = before == null;
        job = CompletableFuture.runAsync(() -> {
            long started = System.nanoTime();
            VeinWeb.Change change = VeinWeb.change(cells, box, before, had, maps, bare, px, py, pz);
            long found = System.nanoTime();
            if (change.gone().length > 0) {
                handed.add(new Handed(mine, change.gone(), null));
            }
            VeinWeb.Face[] batch = new VeinWeb.Face[BATCH];
            int n = 0, texels = 0;
            for (long key : change.make()) {
                if (halt.get()) {
                    return;
                }
                VeinWeb.Face face = VeinWeb.face(cells, key, maps);
                texels += face.texels.length;
                batch[n++] = face;
                if (n == BATCH) {
                    handed.add(new Handed(mine, null, batch));
                    batch = new VeinWeb.Face[BATCH];
                    n = 0;
                }
            }
            if (n > 0) {
                handed.add(new Handed(mine, null, Arrays.copyOf(batch, n)));
            }
            if (first || change.make().length > 0 || change.gone().length > 0) {
                Tremor.LOGGER.info("Hollow web: {} faces made ({} texels), {} gone, of {} before; found in {} ms, made "
                                + "in {} ms on a worker", change.make().length, texels, change.gone().length, had.size(),
                        ms(found - started), ms(System.nanoTime() - found));
            }
        }, Util.backgroundExecutor());
    }

    private static void reset(ClientLevel level, TremorHollowStatePayload state) {
        owner = level;
        event = state == null ? 0 : state.event();
        if (job != null || !faces.isEmpty() || !hearts.isEmpty()) {
            stop.set(true);
            stop = new AtomicBoolean();
            round++;
            job = null;
            handed.clear();
            faces.clear();
            sections.clear();
            leaving.clear();
            hearts.clear();
            heartMaps.clear();
            brokenAt.clear();
            builtVersion = Integer.MIN_VALUE;
            builtCells = null;
        }
        seen = null;
        seeing = null;
    }

    private static void leave(VeinWeb.Face face, double now) {
        if (face == null) {
            return;
        }
        List<VeinWeb.Face> in = sections.get(section(face));
        if (in != null) {
            in.remove(face);
        }
        face.gone = now;
        leaving.add(face);
    }

    private static long section(VeinWeb.Face face) {
        return VeinTrace.key(face.bx >> SECTION, face.by >> SECTION, face.bz >> SECTION);
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || mc.level == null
                || mc.player == null || faces.isEmpty() && leaving.isEmpty() || !on()) {
            return;
        }
        long started = System.nanoTime(), collections = collections();
        TremorHollowStatePayload state = ClientHollow.state();
        int period = state == null ? 0 : state.beatTicks();
        double now = mc.level.getGameTime() + event.getPartialTick();
        double tail = Math.min(HollowPulseFloor.TAIL_MOST, HollowPulseFloor.TAIL_SHARE * HollowPaths.SPEED
                * Math.max(period, 10) / 20.0);
        boolean out = tremor.hollow.HollowCommands.veinFlowsOut();
        fronts(now, period, out, tail);
        TextureAtlas atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        uvs(atlas.getSprite(HollowVein.DIM), restUv);
        uvs(atlas.getSprite(HollowVein.LIT), litUv);
        Vec3 cam = event.getCamera().getPosition();
        Frustum frustum = event.getFrustum();
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        double restSq = Math.pow(Math.min(fogEnd + 1, REST_MOST), 2);
        double litSq = Math.pow(fogEnd * HollowPulseFloor.LIGHT_REACH * 0.92 + 0.9, 2);
        double far = Math.sqrt(Math.max(restSq, litSq));
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.last().pose().set(event.getPoseStack().last().pose());
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer buffer = buffers.getBuffer(RenderType.solid());
        litRects.clear();
        litSpans.clear();
        litFaces.clear();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        PathMap.Cells cells = HollowPaths.cells();
        int version = HollowPaths.version();
        int drawn = 0, rest = 0;
        int s0x = (int) Math.floor(cam.x - far) >> SECTION, s1x = (int) Math.floor(cam.x + far) >> SECTION;
        int s0y = (int) Math.floor(cam.y - far) >> SECTION, s1y = (int) Math.floor(cam.y + far) >> SECTION;
        int s0z = (int) Math.floor(cam.z - far) >> SECTION, s1z = (int) Math.floor(cam.z + far) >> SECTION;
        List<VeinWeb.Face> near = NEAR;
        near.clear();
        litCopies.clear();
        for (int sx = s0x; sx <= s1x; sx++) {
            for (int sy = s0y; sy <= s1y; sy++) {
                for (int sz = s0z; sz <= s1z; sz++) {
                    List<VeinWeb.Face> in = sections.get(VeinTrace.key(sx, sy, sz));
                    if (in != null && !in.isEmpty() && frustum.isVisible(new AABB((sx << SECTION) - 1,
                            (sy << SECTION) - 1, (sz << SECTION) - 1, (sx + 1 << SECTION) + 1,
                            (sy + 1 << SECTION) + 1, (sz + 1 << SECTION) + 1))) {
                        near.addAll(in);
                    }
                }
            }
        }
        near.addAll(leaving);
        for (VeinWeb.Face f : near) {
            int dir = f.dir, ax = f.ax(), ay = f.ay(), az = f.az();
            // The face's middle; it must face the camera, and lie within the fog.
            double cx = f.bx + 0.5 + 0.5 * VeinWeb.DX[dir] - cam.x, cy = f.by + 0.5 + 0.5 * VeinWeb.DY[dir] + f.raise - cam.y;
            double cz = f.bz + 0.5 + 0.5 * VeinWeb.DZ[dir] - cam.z;
            double sq = cx * cx + cy * cy + cz * cz;
            if (sq > far * far || cx * VeinWeb.DX[dir] + cy * VeinWeb.DY[dir] + cz * VeinWeb.DZ[dir] > 0.01) {
                continue;
            }
            // Behind rock: much farther from the player by way than in a straight line.
            double line = Math.sqrt(sq);
            if (seen != null && line > 2) {
                double way = seen.at(ax + 0.5, ay + 0.5, az + 0.5);
                if (!(way <= SEE_RATIO * line + SEE_SLACK)) {
                    continue;
                }
            }
            if (mc.level.getBlockState(pos.set(f.bx, f.by, f.bz)).isAir()) {
                continue; // broken since the blocks were read
            }
            drawn++;
            int packed = LevelRenderer.getLightColor(mc.level, pos.set(ax, ay, az));
            int light = LightTexture.pack(Math.max(LightTexture.block(packed), HollowVein.LIGHT_FLOOR),
                    LightTexture.sky(packed));
            // Where the ground heaves, on the copy of its block, moved and grown as the copy is: never under it.
            DeformationRenderer.Copy copy = DeformationRenderer.copy(f.bx, f.by, f.bz);
            float lift = LIFT * Math.max(1f, (float) line / LIFT_DISTANCE);
            boolean whole = now - f.born >= HollowVein.FADE_TICKS && Double.isNaN(f.gone);
            if (sq <= restSq) {
                int count = whole ? f.rects.length : fading(f, now);
                emit(buffer, whole ? f.rects : restRects, 0, count, f, cam, lift, copy, restUv, light);
                if (copy != null) {
                    skirts(buffer, whole ? f.rects : restRects, count, f, cam, lift, copy, restUv, light);
                    for (DeformationRenderer.Copy seam : DeformationRenderer.seams(f.bx, f.by, f.bz)) {
                        emit(buffer, whole ? f.rects : restRects, 0, count, f, cam, lift, seam, restUv, light);
                    }
                }
                rest += count;
            }
            if (sq <= litSq && cells != null && Double.isNaN(f.gone)
                    && light(f, cells, version, now, tail, out, lift + LIFT, whole)) {
                litCopies.add(copy);
            }
        }
        // The copies' own depth bias (DeformationRenderer's polygon offset): on a copy, the lift alone lost to it.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        if (!litFaces.isEmpty()) {
            // The heart's light shows through the black fog further than the ground does.
            RenderSystem.setShaderFogStart(fogStart * HollowPulseFloor.LIGHT_REACH);
            RenderSystem.setShaderFogEnd(fogEnd * HollowPulseFloor.LIGHT_REACH);
            buffer = buffers.getBuffer(RenderType.solid());
            int[] all = litRects.elements();
            for (int i = 0; i < litFaces.size(); i++) {
                emit(buffer, all, litSpans.getInt(3 * i), litSpans.getInt(3 * i + 1), litFaces.get(i), cam,
                        Float.intBitsToFloat(litSpans.getInt(3 * i + 2)), litCopies.get(i), litUv,
                        LightTexture.FULL_BRIGHT);
            }
            buffers.endBatch(RenderType.solid());
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
        }
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popPose();
        RenderSystem.applyModelViewMatrix();
        long spent = System.nanoTime() - started;
        frameNanos += spent;
        frameMost = Math.max(frameMost, spent);
        if (collections() == collections) {
            cleanMost = Math.max(cleanMost, spent);
        } else {
            collected++;
        }
        facesDrawn += drawn;
        restDrawn += rest;
        litDrawn += litRects.size();
        if (++frameCount % LOG_FRAMES == 0) {
            Tremor.LOGGER.info("Hollow web: {} ms a frame on average, {} ms at most ({} ms at most in the frames no "
                            + "collection stopped, {} frames it did), {} faces drawn of {} ({} leaving), {} rectangles "
                            + "at rest and {} lit a frame, the ways round the player walked in {} ms at most on a "
                            + "worker, flow {}, at {}", ms(frameNanos / LOG_FRAMES), ms(frameMost), ms(cleanMost),
                    collected, facesDrawn / LOG_FRAMES, faces.size(), leaving.size(), restDrawn / LOG_FRAMES,
                    litDrawn / LOG_FRAMES, ms(seenNanos), out ? "out" : "in", mc.player.blockPosition().toShortString());
            frameNanos = 0;
            frameMost = 0;
            cleanMost = 0;
            collected = 0;
            facesDrawn = 0;
            restDrawn = 0;
            litDrawn = 0;
            seenNanos = 0;
        }
    }

    /** Collections so far: a frame in which one ran was stopped by it, not slowed by the web. */
    private static long collections() {
        long n = 0;
        for (java.lang.management.GarbageCollectorMXBean c : COLLECTORS) {
            n += c.getCollectionCount();
        }
        return n;
    }

    private static String ms(long nanos) {
        return String.format(Locale.ROOT, "%.3f", nanos / 1e6);
    }

    /** The sprite's u, v at each of the vein textures' four shades, into {@code uv}. */
    private static void uvs(TextureAtlasSprite sprite, float[] uv) {
        for (int s = 0; s < 4; s++) {
            uv[2 * s] = sprite.getU(HollowVein.SHADES[s][0]);
            uv[2 * s + 1] = sprite.getV(HollowVein.SHADES[s][1]);
        }
    }

    /** The face's texels shown now while it grows in or fades out, as rectangles into {@link #restRects}; how many. */
    private static int fading(VeinWeb.Face f, double now) {
        for (int t : f.texels) {
            double late = (VeinWeb.n(t) * 7919) % 1 * HollowVein.FADE_TICKS; // when this texel comes and goes
            if (now - f.born >= late && (Double.isNaN(f.gone) || now - f.gone < late)) {
                rows[VeinWeb.shade(t) * 16 + VeinWeb.v(t)] |= 1 << VeinWeb.u(t);
            }
        }
        return rects(restRects);
    }

    /** {@link #rows} (four shades) as packed rectangles into {@code out} (cleared rows); how many. */
    private static int rects(int[] out) {
        int n = 0;
        for (int s = 0; s < 4; s++) {
            int c = SwallowBlots.rects(rows, s * 16, tmp);
            for (int k = 0; k < c && n < out.length; k++) {
                out[n++] = tmp[4 * k] | tmp[4 * k + 1] << 4 | (tmp[4 * k + 2] - 1) << 8 | (tmp[4 * k + 3] - 1) << 12
                        | s << 16;
            }
        }
        Arrays.fill(rows, 0);
        return n;
    }

    /**
     * Where each heart's fronts are now (blocks of way from it) and when the beat that sent each was: out of the heart,
     * one for each remembered beat; toward it, one arriving on each coming beat. A broken heart's fronts are those it
     * had when it broke, running back into it as they fade.
     */
    private static void fronts(double now, int period, boolean out, double tail) {
        int n = hearts.size();
        if (frontAt.length != n) {
            frontAt = new double[n][64];
            frontBorn = new double[n][64];
            frontCount = new int[n];
            frontShare = new double[n];
        }
        List<HollowPulse.Beat> beats = HollowPulse.pulses();
        for (int h = 0; h < n; h++) {
            double broke = brokenAt.get(h), at = Double.isNaN(broke) ? now : broke;
            double share = Double.isNaN(broke) ? 1 : 1 - (now - broke) / HollowVein.DRAIN_TICKS;
            frontCount[h] = 0;
            frontShare[h] = share;
            if (share <= 0 || period <= 0) {
                continue;
            }
            BlockPos node = hearts.get(h);
            double last = Double.NaN;
            for (HollowPulse.Beat beat : beats) {
                if (!beat.node().equals(node) || beat.time() > at) {
                    continue;
                }
                last = beat.time();
                if (out) {
                    add(h, HollowPaths.SPEED * (at - beat.time()) / 20.0 * share, beat.time());
                }
            }
            if (!out && !Double.isNaN(last)) {
                for (int k = 0; ; k++) {
                    double arrives = last + (double) k * period, f = HollowPaths.SPEED * (arrives - at) / 20.0;
                    if (f > FARTHEST) {
                        break;
                    }
                    if (f > -tail) {
                        add(h, f * share, arrives - FARTHEST / HollowPaths.SPEED * 20);
                    }
                }
            }
        }
    }

    private static void add(int h, double at, double born) {
        if (at > FARTHEST || frontCount[h] == frontAt[h].length) {
            return;
        }
        frontAt[h][frontCount[h]] = at;
        frontBorn[h][frontCount[h]++] = born;
    }

    /**
     * Lights the face's texels the fronts are passing (each heart's, where its region is: a heart counts against another
     * if it beat when the other's front set out), into {@link #litRects}; whether any is lit.
     */
    private static boolean light(VeinWeb.Face f, PathMap.Cells cells, int version, double now, double tail, boolean out,
                                 float lift, boolean whole) {
        if (f.waysVersion != version) {
            f.ways = VeinWeb.ways(cells, heartMaps, f.ax(), f.ay(), f.az());
            f.waysVersion = version;
        }
        float[] w = f.ways;
        int hearts = Math.min(w.length / 3, frontCount.length);
        boolean any = false;
        for (int h = 0; h < hearts; h++) {
            double s = w[3 * h];
            if (Double.isNaN(s) || frontCount[h] == 0) {
                continue;
            }
            double reach = 0.5 * (Math.abs(w[3 * h + 1]) + Math.abs(w[3 * h + 2])) + VeinWeb.LAG_MOST + 0.1;
            double strength = VeinWeb.strength(s) * frontShare[h];
            for (int j = 0; j < frontCount[h]; j++) {
                double front = frontAt[h][j];
                if (out ? s + reach <= front - tail || s - reach > front : s + reach < front || s - reach >= front + tail) {
                    continue;
                }
                double other = Double.NaN;
                boolean nearer = false; // a heart whose beat runs this way too is nearer: it alone lights here
                for (int g = 0; g < hearts; g++) {
                    double broke = brokenAt.get(g), there = w[3 * g];
                    if (g == h || !(Double.isNaN(broke) || broke > frontBorn[h][j]) || Double.isNaN(there)) {
                        continue;
                    }
                    if (VeinWeb.together(w, h, g)) {
                        nearer |= there < s || there == s && g < h;
                    } else if (!(there >= other)) {
                        other = there;
                    }
                }
                if (nearer) {
                    continue;
                }
                double share = strength * VeinWeb.border(s, other);
                if (share < 0.05) {
                    continue;
                }
                for (int i = 0; i < f.texels.length; i++) {
                    int t = f.texels[i];
                    if (!whole) {
                        double late = (VeinWeb.n(t) * 7919) % 1 * HollowVein.FADE_TICKS;
                        if (now - f.born < late) {
                            continue;
                        }
                    }
                    double way = VeinWeb.way(f, h, t);
                    int level = VeinWeb.level((out ? front - way : way - front) / tail, t, share); // its shade's pair looked up
                    int at = VeinWeb.v(t) * 16 + VeinWeb.u(t);
                    if (level > lit[at]) {
                        lit[at] = (byte) level;
                        any = true;
                    }
                }
            }
        }
        if (!any) {
            return false;
        }
        for (int t : f.texels) {
            int at = VeinWeb.v(t) * 16 + VeinWeb.u(t);
            if (lit[at] > 0) {
                rows[HollowVein.LIT_SHADE[lit[at] - 1] * 16 + VeinWeb.v(t)] |= 1 << VeinWeb.u(t);
                lit[at] = 0;
            }
        }
        int count = rects(restRects);
        litFaces.add(f);
        litSpans.add(litRects.size());
        litSpans.add(count);
        litSpans.add(Float.floatToIntBits(lift));
        litRects.addElements(litRects.size(), restRects, 0, count);
        return true;
    }

    /**
     * The first {@code count} packed rectangles of {@code rects} where they reach the face's edges, down the sides of
     * its block's copy that stand out past the blocks beside it ({@link DeformationRenderer#proud}): each edge's texels
     * down its strip, so no bare rock shows between the web and a neighbour heaved less.
     */
    private static void skirts(VertexConsumer out, int[] rects, int count, VeinWeb.Face f, Vec3 cam, float lift,
                               DeformationRenderer.Copy copy, float[] uv, int light) {
        float[] proud = DeformationRenderer.proud(f.bx, f.by, f.bz, f.dir, copy);
        float grown = 1 + 2 * copy.grow();
        double bx = f.bx - cam.x + copy.dx(), by = f.by + f.raise - cam.y + copy.dy(), bz = f.bz - cam.z + copy.dz();
        for (int k = 0; k < count; k++) {
            int r = rects[k];
            int u0 = r & 15, v0 = r >> 4 & 15, u1 = (r >> 8 & 15) + 1, v1 = (r >> 12 & 15) + 1, s = r >> 16 & 3;
            for (int e = 0; e < 4; e++) {
                boolean on = e == 0 ? u0 == 0 : e == 1 ? u1 == 16 : e == 2 ? v0 == 0 : v1 == 16;
                if (!on || proud[e] < 0.002f) {
                    continue;
                }
                DeformationRenderer.skirt(f.dir, e, (e < 2 ? v0 : u0) / 16f, (e < 2 ? v1 : u1) / 16f,
                        Math.min(proud[e], DeformationRenderer.SKIRT_MOST), grown,
                        lift, SKIRT, SKIRT_UV);
                int[] axis = e < 2 ? SwallowBlots.AXIS_U[f.dir] : SwallowBlots.AXIS_V[f.dir];
                int sign = e % 2 == 0 ? -1 : 1;
                for (int j = 0; j < 8; j++) {
                    put(out, (float) (bx + SKIRT[3 * j]), (float) (by + SKIRT[3 * j + 1]),
                            (float) (bz + SKIRT[3 * j + 2]), 0xFFFFFFFF, uv[2 * s], uv[2 * s + 1],
                            OverlayTexture.NO_OVERLAY, light, sign * axis[0], sign * axis[1], sign * axis[2]);
                }
            }
        }
    }

    private static final float[] SKIRT = new float[24], SKIRT_UV = new float[16];

    /**
     * Draws {@code count} packed rectangles of {@code rects} from {@code from} on the face, lifted off it; on the copy
     * of its block if the ground lifts it ({@code copy}, null: on the block), moved and grown about its middle as the
     * copy is.
     */
    private static void emit(VertexConsumer out, int[] rects, int from, int count, VeinWeb.Face f, Vec3 cam, float lift,
                             DeformationRenderer.Copy copy, float[] uv, int light) {
        int dir = f.dir;
        int[] o = SwallowBlots.ORIGIN[dir], a = SwallowBlots.AXIS_U[dir], b = SwallowBlots.AXIS_V[dir];
        float nx = VeinWeb.DX[dir], ny = VeinWeb.DY[dir], nz = VeinWeb.DZ[dir];
        float bx = (float) (f.bx - cam.x), by = (float) (f.by + f.raise - cam.y), bz = (float) (f.bz - cam.z), grown = 1;
        if (copy != null) {
            bx += (float) copy.dx();
            by += (float) copy.dy();
            bz += (float) copy.dz();
            grown = 1 + 2 * copy.grow();
        }
        float ox = bx + 0.5f + (o[0] - 0.5f) * grown + nx * lift, oy = by + 0.5f + (o[1] - 0.5f) * grown + ny * lift;
        float oz = bz + 0.5f + (o[2] - 0.5f) * grown + nz * lift;
        for (int k = from; k < from + count; k++) {
            int r = rects[k];
            int u0 = r & 15, v0 = r >> 4 & 15, u1 = (r >> 8 & 15) + 1, v1 = (r >> 12 & 15) + 1, s = r >> 16 & 3;
            float cu = uv[2 * s], cv = uv[2 * s + 1];
            for (int j = 0; j < 4; j++) {
                float ca = (j == 1 || j == 2 ? u1 : u0) / 16f * grown, cb = (j >= 2 ? v1 : v0) / 16f * grown;
                put(out, ox + a[0] * ca + b[0] * cb, oy + a[1] * ca + b[1] * cb, oz + a[2] * ca + b[2] * cb,
                        0xFFFFFFFF, cu, cv, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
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
