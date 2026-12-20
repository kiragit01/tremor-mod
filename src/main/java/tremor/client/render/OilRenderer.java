package tremor.client.render;

import java.util.ArrayDeque;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import tremor.client.depth.DepthClient;
import tremor.network.TremorOilPayload;

/**
 * Draws the oil creature in the Depth's tunnels ({@link tremor.core.depth.DepthOil}, owned by the server). Its body is
 * real oil in the world; over each of its cells a black copy of the {@code oil_mass} block a hair larger, so the water's
 * own face at the oil's edge (blue, see-through) never tints it: it reflects no light at all. Its front flows instead of
 * stepping from block to block: a few copies at fractions of a block along its way, bulging and drawing in a little,
 * glide down the tunnel ahead of the real blocks. It has no eyes and no glint (the owner's look; the others are gone),
 * and its stain inks the rock over every texel of a block before the block turns ({@link #dabs}); on LOW each face of
 * rock it takes darkens whole instead ({@link #darken}).
 */
public final class OilRenderer {
    /** Where the head was, tick by tick, newest last: the copies behind the head follow its way. */
    private static final ArrayDeque<Vec3> trail = new ArrayDeque<>();

    private static VertexList mass;

    /**
     * When each cell of its body was first seen (game seconds), and when each cell that left it went: a cell swells in
     * from nothing after a delay of its own (up to half a second, hashed), and sinks away, so the black runs ahead on
     * one side and lags on another and never fills a whole ring on one tick.
     */
    private static final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap cellSeen = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap(),
            cellLeft = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();

    private static final double CELL_GROW = 0.35, CELL_DELAY = 0.5;

    /**
     * This frame's view, round the camera: a cell of the body wholly outside it is not drawn (the game would throw all
     * of it away), and the cells of the body as a set, kept from frame to frame. The body fills the tunnels behind the
     * pursuer, most of it out of sight of one running from it, and each of its cells was drawn whole every frame.
     */
    private static final org.joml.FrustumIntersection view = new org.joml.FrustumIntersection();
    private static final org.joml.Matrix4f clip = new org.joml.Matrix4f();
    private static final it.unimi.dsi.fastutil.longs.LongOpenHashSet inBody = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    private static ClientLevel bakedFor;

    /** The models' bake the oil's mesh was made after ({@link DepthClient#bakes}). */
    private static int bakedAt;

    private OilRenderer() {
    }

    /** Lets go of the level its mesh was baked for (a level left, a logout: {@link DeformationRenderer#reset}). */
    static void reset() {
        bakedFor = null;
    }

    /** The head's way (the copies behind the head follow it), and its searing under the ultraviolet. */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        TremorOilPayload oil = DepthClient.oil();
        if (mc.level == null || !DepthClient.here()) {
            stainDue.clear();
            stainSeen.clear();
        }
        if (mc.level != null && !mc.isPaused() && DepthClient.here() && oil.searAt() != Long.MIN_VALUE
                && (!oil.on() || !oil.held())) {
            // A bar's front seared (the pursuer's own hiss is below).
            sear(mc, Vec3.atCenterOf(BlockPos.of(oil.searAt())), oil.body());
        }
        if (mc.level == null || mc.isPaused() || !oil.on() || !DepthClient.here()) {
            trail.clear();
            return;
        }
        Vec3 head = new Vec3(oil.x(), oil.y(), oil.z());
        if (trail.isEmpty() || trail.peekLast().distanceToSqr(head) > 1e-6) {
            trail.addLast(head);
            while (trail.size() > 12) {
                trail.removeFirst();
            }
        }
        if (oil.held() && !oil.inRock()) {
            sear(mc, oil.searAt() != Long.MIN_VALUE ? Vec3.atCenterOf(BlockPos.of(oil.searAt())) : head, oil.body());
        }
    }

    /**
     * The oil seared by the ultraviolet: a wet hiss of living slime burning (one sound while it is lit, from the
     * seared place: {@code tremor.sound.TrialCue#OIL_SEAR}), louder the more of it lies in the beam.
     */
    public static void sear(Minecraft mc, Vec3 at, long[] body) {
        var who = tremor.client.Subject.of(mc); // the swimmer's lamp, not a replay's camera
        Vec3 eye = who.getEyePosition(), look = who.getLookAngle();
        int inBeam = 0;
        for (long c : body) {
            if (inBeam(Vec3.atCenterOf(BlockPos.of(c)), eye, look)) {
                inBeam++;
            }
        }
        float loud = (float) Math.min(1, 0.3 + 0.1 * inBeam);
        tremor.client.sound.TrialSoundscape.sear(at, loud); // one hiss while it is lit, from the seared place
    }

    /** Whether {@code p} lies in the ultraviolet's beam as the client reckons it (its reach and a little more). */
    private static boolean inBeam(Vec3 p, Vec3 eye, Vec3 look) {
        Vec3 to = p.subtract(eye);
        double along = to.dot(look);
        return along > 0 && along < 11.5 && to.subtract(look.scale(along)).length() < Math.max(0.9, along * 0.25);
    }

    /** Over every cell of oil, black: each swelling in after its own delay, and sinking away once left. */
    private static void cells(VertexConsumer out, long[] cells, Vec3 cam, double time) {
        inBody.clear();
        for (long c : cells) {
            inBody.add(c);
        }
        for (long c : cells) {
            if (!cellSeen.containsKey(c)) {
                cellSeen.put(c, time);
            }
            cellLeft.remove(c);
        }
        for (var it = cellSeen.long2DoubleEntrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            long c = entry.getLongKey();
            if (!inBody.contains(c)) {
                cellLeft.putIfAbsent(c, time);
                if (time - cellLeft.get(c) > CELL_GROW) {
                    it.remove();
                    cellLeft.remove(c);
                    continue;
                }
            }
            double in = Math.max(0, Math.min(1, (time - entry.getDoubleValue() - CELL_DELAY * hash(c)) / CELL_GROW));
            double out2 = cellLeft.containsKey(c) ? Math.max(0, 1 - (time - cellLeft.get(c)) / CELL_GROW) : 1;
            double size = in * in * (3 - 2 * in) * out2;
            if (size <= 0.01) {
                continue;
            }
            double x = BlockPos.getX(c) + 0.5 - cam.x, y = BlockPos.getY(c) + 0.5 - cam.y, z = BlockPos.getZ(c) + 0.5 - cam.z;
            boolean asBefore = tremor.core.depth.DepthFilm.whole;
            if (!asBefore && !view.testAab((float) x - 0.52f, (float) y - 0.52f, (float) z - 0.52f, (float) x + 0.52f,
                    (float) y + 0.52f, (float) z + 0.52f)) {
                continue;
            }
            black(out, x, y, z, (float) (-0.5 + 0.512 * size), c);
        }
    }

    /** The way the head is going (a unit vector), or zero if it stands. */
    private static Vec3 way() {
        if (trail.size() < 2) {
            return Vec3.ZERO;
        }
        Vec3 last = trail.peekLast(), before = null;
        for (var it = trail.descendingIterator(); it.hasNext(); ) {
            Vec3 p = it.next();
            if (p.distanceToSqr(last) > 0.04) {
                before = p;
                break;
            }
        }
        return before == null ? Vec3.ZERO : last.subtract(before).normalize();
    }

    /** A point {@code back} blocks behind the newest along the head's way (the trail), or the oldest if it is short. */
    private static Vec3 behind(Vec3 head, double back) {
        Vec3 p = head;
        for (var it = trail.descendingIterator(); it.hasNext(); ) {
            Vec3 q = it.next();
            double d = p.distanceTo(q);
            if (d >= back && d > 0) {
                return p.add(q.subtract(p).scale(back / d));
            }
            back -= d;
            p = q;
        }
        return p;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            DeformationRenderer.withCamera(event, OilRenderer::render);
        }
    }

    private static void render(RenderLevelStageEvent event) {
        TremorOilPayload oil = DepthClient.oil(), before = DepthClient.oilBefore();
        Minecraft mc = Minecraft.getInstance();
        if (!DepthClient.here() || mc.level == null) {
            return;
        }
        float pt = event.getPartialTick();
        Vec3 cam = event.getCamera().getPosition();
        // The run's own time (the first meeting stops it, tremor.client.depth.DepthStop); the stains by the game's.
        double time = tremor.client.depth.DepthStop.ticks(mc.level, pt) / 20.0;
        double stainTime = tremor.client.depth.DepthStop.gameTicks(mc.level, pt);
        // On 1.20.1 the camera's turn is in the event's pose stack (DeformationRenderer.withCamera).
        view.set(clip.set(event.getProjectionMatrix()).mul(event.getPoseStack().last().pose()));
        if (!oil.on() && oil.body().length > 0) {
            // No pursuer yet, but the oils barring crossings: their cells, black, swelling in and sinking away.
            if (bakedFor != mc.level || mass == null || bakedAt != DepthClient.bakes()) {
                bakedFor = mc.level;
                bakedAt = DepthClient.bakes();
                mass = DeformationRenderer.bakeSolid(mc.level, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
            }
            MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
            VertexConsumer out = buffers.getBuffer(RenderType.solid());
            cells(out, oil.body(), cam, time);
            dabs(out, oil.stains(), cam, cam, stainTime);
            buffers.endBatch(RenderType.solid());
            return;
        }
        if (!oil.on()) {
            // No creature: only its stain coming over rock (the wall's film), the oil coming from (x, y, z).
            if (oil.stains().length > 0 || !stainDue.isEmpty()) {
                MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
                dabs(buffers.getBuffer(RenderType.solid()), oil.stains(), cam, new Vec3(oil.x(), oil.y(), oil.z()),
                        mc.level.getGameTime() + pt);
                buffers.endBatch(RenderType.solid());
            }
            return;
        }
        if (bakedFor != mc.level || mass == null || bakedAt != DepthClient.bakes()) {
            bakedFor = mc.level;
            bakedAt = DepthClient.bakes();
            mass = DeformationRenderer.bakeSolid(mc.level, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
        }
        Vec3 head = new Vec3(before.x() + (oil.x() - before.x()) * pt, before.y() + (oil.y() - before.y()) * pt,
                before.z() + (oil.z() - before.z()) * pt);
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        cells(out, oil.body(), cam, time);
        // Its front: copies along its way behind the head and one a little ahead, each swelling and drawing in.
        Vec3 way = way();
        Vec3 across = way.cross(new Vec3(0, 1, 0));
        across = across.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : across.normalize();
        Vec3 over = across.cross(way).lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : across.cross(way).normalize();
        for (int n = 0; n < 3; n++) {
            Vec3 at = behind(head, n * 0.33);
            float grow = (float) (0.02 + 0.05 * Math.sin(time * 5.3 + n * 1.9) * Math.sin(time * 2.1 + n));
            black(out, at.x - cam.x, at.y - cam.y, at.z - cam.z, grow, n);
        }
        // Lumps reaching forward along one side of the way, then another (the side eased from one hashed angle to the
        // next every second or so), the rest closing in behind them: never a plug filling the whole way at once.
        double slot = time / 1.3, f0 = slot - Math.floor(slot);
        double from = 2 * Math.PI * hash((long) Math.floor(slot) * 7 + 3), to = 2 * Math.PI * hash((long) Math.floor(slot + 1) * 7 + 3);
        double turn = from + Math.IEEEremainder(to - from, 2 * Math.PI) * f0 * f0 * (3 - 2 * f0);
        for (int n = 0; n < 3; n++) {
            double lead = (n == 0 ? 0.95 : n == 1 ? 0.6 : 0.3) + 0.12 * Math.sin(time * 3.1 + n * 2);
            double phi = turn + n * 0.5, off = 0.33 - 0.06 * n;
            Vec3 at = head.add(way.scale(lead)).add(across.scale(off * Math.cos(phi))).add(over.scale(off * Math.sin(phi)));
            float grow = (float) ((n == 0 ? -0.25 : n == 1 ? -0.17 : -0.1) + 0.04 * Math.sin(time * 4.4 + n * 3));
            black(out, at.x - cam.x, at.y - cam.y, at.z - cam.z, grow, 8 + n);
        }
        dabs(out, oil.stains(), cam, head, stainTime);
        buffers.endBatch(RenderType.solid());
    }

    /** One black copy of the oil, its middle at {@code (x, y, z)} from the camera, grown on every side by {@code grow}. */
    /**
     * The dabs are drawn over this long (seconds) before a block goes black, and only this near the camera on HIGH
     * (MEDIUM three quarters as near, a stain shrinking back over the last {@link #INK_EDGE} blocks of it; LOW draws
     * none, {@link #darken}).
     */
    private static final double DAB_WINDOW = 1.2, DAB_NEAR = 14, INK_EDGE = 2;

    /**
     * Every stain told of: the game tick its block goes black, and when it was first told of. Each is kept this many
     * ticks past its time, its face all dabs, so nothing of the rock shows while the black block is put in its place.
     */
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap stainDue = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();

    private static final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap stainSeen = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();

    private static final double DAB_KEEP = 8;

    /**
     * On LOW, which leaves no ink on a block once it turned, how many ticks past its time a stain's block is still drawn
     * as the oil's: the server may turn it late and the game draw its chunk anew late (with Sodium, under load), and its
     * rock showed for a frame (seen under the owner's pack).
     */
    private static final double TURN_KEEP = 40;

    /** Each face's two axes across it, the first crossed with the second giving its outward normal. */
    private static final int[][][] FACE_AXES = {
            {{1, 0, 0}, {0, 0, 1}}, {{0, 0, 1}, {1, 0, 0}}, {{0, 1, 0}, {1, 0, 0}},
            {{1, 0, 0}, {0, 1, 0}}, {{0, 0, 1}, {0, 1, 0}}, {{0, 1, 0}, {0, 0, 1}}};

    /**
     * The oil's stain coming over the rock as ink: blots, smears and flung drops on one pixel grid across every face
     * (16 texels to a block, edges on that grid), blind to the blocks' bounds, spilling over edges and onto blocks not
     * yet due, merging as they grow ({@link tremor.core.depth.DepthLook#blots}); each block's own blot covers it whole by
     * its turn, so the black block put in its place changes nothing; a vein's trail a thin smear running ahead. Pure
     * black, hard-edged, a hair above the faces; each texel row of a face drawn as runs. That is {@code full}; else the
     * stain lands loose ({@link tremor.core.depth.DepthOil#splats}): big sharp splats, a block turning once most of it
     * is inked.
     */
    private static void dabs(VertexConsumer out, long[] stains, Vec3 cam, Vec3 head, double ticks) {
        var level = Minecraft.getInstance().level;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        java.util.List<tremor.core.depth.DepthOil.Ink> blots = new java.util.ArrayList<>();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet near = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(),
                live = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        var who = tremor.client.Subject.of(Minecraft.getInstance());
        Vec3 eye = who.getEyePosition(), look = who.getLookAngle();
        boolean uv = DepthClient.oil().uv();
        double inkNear = tremor.config.TremorConfig.CLIENT.nearer(DAB_NEAR);
        // LOW draws no blots (the owner, 2026-12-05: «убрать мазут для лоу который по стенам спереди появляется, типа
        // как кляксы»): each face of rock the stain takes darkens whole instead, and no vein's trail runs ahead.
        boolean blotted = tremor.config.TremorConfig.CLIENT.oilBlots();
        for (int n = 0; n + 1 < stains.length; n += 2) {
            if (stains[n + 1] < 0) {
                // A vein's trail, marked at tick -value.
                if (blotted) {
                    BlockPos p = BlockPos.of(stains[n]);
                    tremor.core.depth.DepthLook.trail(p.getX(), p.getY(), p.getZ(), (ticks + stains[n + 1]) / 20, head.x,
                            head.y, head.z, blots);
                    near.add(stains[n]);
                }
                continue;
            }
            // A stain told of anew (a wall built again where one was) starts afresh.
            if (Math.abs(stainDue.getOrDefault(stains[n], Long.MIN_VALUE / 2) - stains[n + 1]) > 40) {
                stainSeen.put(stains[n], ticks);
            }
            stainDue.put(stains[n], stains[n + 1]);
        }
        for (var it = stainDue.long2LongEntrySet().iterator(); it.hasNext(); ) {
            var stain = it.next();
            long key = stain.getLongKey(), due = stain.getLongValue();
            double keep = blotted ? DAB_KEEP : TURN_KEEP;
            // Kept past its time while any rock it spilled over is left round it, so no blot ever shrinks off a face;
            // dropped if its own block is rock again (a wall built anew), as a stain of something gone.
            if (ticks > due + keep && (bareRound(level, BlockPos.of(key), at)
                    || !level.getBlockState(BlockPos.of(key)).is(tremor.block.TremorBlocks.OIL_MASS.get()))) {
                it.remove();
                stainSeen.remove(key);
                continue;
            }
            BlockPos p = BlockPos.of(key);
            if (ticks <= due + keep && level.getBlockState(p).is(tremor.block.TremorBlocks.OIL_MASS.get())
                    && cam.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5) < DAB_NEAR * DAB_NEAR
                    && (blotted || inView(p, cam))) {
                // Just turned: the chunk is re-meshed a frame or more after the block changes, and till then the rock
                // would show for that frame (measured: one frame at the rock's brightness). The oil block itself drawn
                // a hair larger over it, lit as the chunk will light it, covers the gap and changes nothing after.
                turned(out, level, p, cam, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
            }
            // From nothing when the stain was first told of (the server may tell of it later than the window before
            // its time), so nothing comes at once.
            double span = Math.min(20 * DAB_WINDOW, due - stainSeen.get(key));
            // Set black the light is burning off is told by how far it is gone (Depth#sear), not by a time.
            double progress = due >= tremor.core.depth.DepthLook.BURNING
                    ? Math.min(1, 1 - (due - tremor.core.depth.DepthLook.BURNING) / 1000.0)
                    : span <= 0 ? 1 : 1 - (due - ticks) / span;
            double far2 = cam.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
            if (!blotted) {
                if (progress > 0 && far2 < DAB_NEAR * DAB_NEAR) {
                    darken(out, level, p, cam, progress);
                }
                continue;
            }
            if (progress > 0 && far2 < inkNear * inkNear) {
                // MEDIUM inks the rock only three quarters as far (the owner, 2026-12-04: «меньшие визуалы»), a stain
                // near the edge of that drawn as if less far on, so none is gone at once.
                double edge = inkNear < DAB_NEAR ? Math.max(0, Math.min(1, (inkNear - Math.sqrt(far2)) / INK_EDGE)) : 1;
                double grown = Math.min(1, progress) * edge * edge * (3 - 2 * edge);
                if (grown > 0) {
                    tremor.core.depth.DepthLook.blots(p.getX(), p.getY(), p.getZ(), grown, head.x, head.y, head.z, blots);
                    near.add(key);
                    if (progress < 1) {
                        live.add(key);
                    }
                }
            }
        }
        if (blots.isEmpty()) {
            ragged.clear();
            return;
        }
        // Every face of the blocks stained and of those round them: a blot does not stop at its own block.
        it.unimi.dsi.fastutil.longs.LongOpenHashSet faces = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (long key : near) {
            BlockPos p = BlockPos.of(key);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        faces.add(BlockPos.asLong(p.getX() + dx, p.getY() + dy, p.getZ() + dz));
                    }
                }
            }
        }
        java.util.List<tremor.core.depth.DepthOil.Ink> here = new java.util.ArrayList<>(), round = new java.util.ArrayList<>();
        boolean[] inked = new boolean[256];
        inkSprite = Minecraft.getInstance().getBlockRenderer()
                .getBlockModel(tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState()).getParticleIcon();
        for (long key : faces) {
            BlockPos p = BlockPos.of(key);
            var state = level.getBlockState(p);
            if (!state.isSolid() || state.is(tremor.block.TremorBlocks.OIL_MASS.get())) {
                continue;
            }
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                if (level.getBlockState(at.setWithOffset(p, d)).isSolid()) {
                    continue;
                }
                double fx = p.getX() + 0.5 + d.getStepX() * 0.5, fy = p.getY() + 0.5 + d.getStepY() * 0.5,
                        fz = p.getZ() + 0.5 + d.getStepZ() * 0.5;
                if ((cam.x - fx) * d.getStepX() + (cam.y - fy) * d.getStepY() + (cam.z - fz) * d.getStepZ() <= 0) {
                    continue; // the camera is behind this face
                }
                here.clear();
                for (var b : blots) {
                    double dx = fx - b.x(), dy = fy - b.y(), dz = fz - b.z(), r = b.reach() + 0.71;
                    if (dx * dx + dy * dy + dz * dz < r * r) {
                        here.add(b);
                    }
                }
                if (here.isEmpty()) {
                    continue;
                }
                int[] a = FACE_AXES[d.ordinal()][0], b = FACE_AXES[d.ordinal()][1];
                // The face's corner on the grid, and the same a hair out from it to draw at.
                double gx = p.getX() + (d.getStepX() > 0 ? 1 : 0), gy = p.getY() + (d.getStepY() > 0 ? 1 : 0),
                        gz = p.getZ() + (d.getStepZ() > 0 ? 1 : 0);
                float[] rag = ragged.computeIfAbsent(key * 6 + d.ordinal(), k -> {
                    float[] r = new float[256];
                    for (int t = 0; t < 256; t++) {
                        double u = (t >> 4) + 0.5, v = (t & 15) + 0.5;
                        r[t] = (float) tremor.core.depth.DepthLook.rag((int) Math.floor((gx + (a[0] * u + b[0] * v) / 16) * 16),
                                (int) Math.floor((gy + (a[1] * u + b[1] * v) / 16) * 16),
                                (int) Math.floor((gz + (a[2] * u + b[2] * v) / 16) * 16));
                    }
                    return r;
                });
                // The round blots tested texel by texel.
                java.util.Arrays.fill(inked, false);
                int axis = d.getAxis().ordinal();
                round.clear();
                round.addAll(here);
                int count = 0;
                for (int t = 0; t < 256; t++) {
                    if (!inked[t] && !round.isEmpty()) {
                        double u = ((t >> 4) + 0.5) / 16, v = ((t & 15) + 0.5) / 16;
                        double qx = gx + a[0] * u + b[0] * v, qy = gy + a[1] * u + b[1] * v, qz = gz + a[2] * u + b[2] * v;
                        for (int n = 0; n < round.size() && !inked[t]; n++) {
                            inked[t] = round.get(n).covers(qx, qy, qz, axis, rag[t]);
                        }
                    }
                    count += inked[t] ? 1 : 0;
                }
                if (count == 0) {
                    continue;
                }
                double ox = gx + d.getStepX() * 0.002 - cam.x, oy = gy + d.getStepY() * 0.002 - cam.y,
                        oz = gz + d.getStepZ() * 0.002 - cam.z;
                inkLight = net.minecraft.client.renderer.LevelRenderer.getLightColor(level, at.setWithOffset(p, d));
                int shade = Math.round(255 * level.getShade(d, true));
                inkColour = 0xFF000000 | shade << 16 | shade << 8 | shade;
                if (uv && liveRound(live, p) && inBeam(new Vec3(fx, fy, fz), eye, look)) {
                    sparks(out, ox, oy, oz, a, b, d, inked, key * 6 + d.ordinal(), (long) Math.floor(ticks));
                }
                if (count == 256) {
                    dab(out, ox, oy, oz, a, b, 0, 1, 0, 1, d);
                    continue;
                }
                // Row by row (along b), the inked texels in runs along a.
                for (int v = 0; v < 16; v++) {
                    for (int u = 0; u < 16; u++) {
                        if (!inked[u * 16 + v]) {
                            continue;
                        }
                        int end = u;
                        while (end + 1 < 16 && inked[(end + 1) * 16 + v]) {
                            end++;
                        }
                        dab(out, ox, oy, oz, a, b, u / 16.0, (end + 1) / 16.0, v / 16.0, (v + 1) / 16.0, d);
                        u = end;
                    }
                }
            }
        }
    }

    /** Whether a stain still coming or going (not yet a black block) lies at {@code p} or touches it. */
    private static boolean liveRound(it.unimi.dsi.fastutil.longs.LongOpenHashSet live, BlockPos p) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (live.contains(BlockPos.asLong(p.getX() + dx, p.getY() + dy, p.getZ() + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static net.minecraft.client.renderer.texture.TextureAtlasSprite sparkSprite;

    /**
     * The sear on the ink's edge under the ultraviolet: a few of the edge's texels (inked, beside one of the same face
     * that is not) at full brightness in violet-white, a different few every other tick, hard pixels on the face's
     * grid a hair over the ink.
     */
    private static void sparks(VertexConsumer out, double ox, double oy, double oz, int[] a, int[] b,
                               net.minecraft.core.Direction d, boolean[] inked, long face, long tick) {
        if (sparkSprite == null) {
            sparkSprite = Minecraft.getInstance().getBlockRenderer()
                    .getBlockModel(net.minecraft.world.level.block.Blocks.WHITE_CONCRETE.defaultBlockState()).getParticleIcon();
        }
        var keepSprite = inkSprite;
        int keepLight = inkLight, keepColour = inkColour;
        inkSprite = sparkSprite;
        inkLight = 0xF000F0;
        double lift = 0.001;
        for (int t = 0; t < 256; t++) {
            if (!inked[t]) {
                continue;
            }
            int u = t >> 4, v = t & 15;
            boolean edge = u > 0 && !inked[t - 16] || u < 15 && !inked[t + 16] || v > 0 && !inked[t - 1] || v < 15 && !inked[t + 1];
            if (!edge) {
                continue;
            }
            double h = hash(face * 7919 + t * 31 + (tick / 2) * 104729);
            if (h > 0.2) {
                continue;
            }
            inkColour = h < 0.08 ? 0xFFF4ECFF : 0xFFC9A8FF;
            dab(out, ox + d.getStepX() * lift, oy + d.getStepY() * lift, oz + d.getStepZ() * lift, a, b, u / 16.0,
                    (u + 1) / 16.0, v / 16.0, (v + 1) / 16.0, d);
        }
        inkSprite = keepSprite;
        inkLight = keepLight;
        inkColour = keepColour;
    }

    /** Whether nothing round {@code p} (it and the blocks touching it) is rock the stain has still to take. */
    private static boolean bareRound(net.minecraft.client.multiplayer.ClientLevel level, BlockPos p,
                                     BlockPos.MutableBlockPos at) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    var state = level.getBlockState(at.set(p.getX() + dx, p.getY() + dy, p.getZ() + dz));
                    if (state.isSolid() && !state.is(tremor.block.TremorBlocks.OIL_MASS.get())) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** Each face's ragged edge, worked out once (it is the world's grid's, the same every frame). */
    private static final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<float[]> ragged =
            new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();

    /**
     * The oil's own block as the ink is drawn with: its texture, the light in front of a face and the face's shade, so
     * the stain and the black block put in its place look the same and no block shows as a square in it.
     */
    private static net.minecraft.client.renderer.texture.TextureAtlasSprite inkSprite;

    private static int inkLight, inkColour = 0xFF000000;

    /**
     * One dab: the rectangle {@code [a0, a1] x [b0, b1]} of a face (in blocks along its axes), as ink, wound to face
     * outward (a then b, their cross the face's normal): the back is culled, and faces turned away are skipped anyway.
     */
    private static void dab(VertexConsumer out, double ox, double oy, double oz, int[] a, int[] b, double a0, double a1,
                            double b0, double b1, net.minecraft.core.Direction d) {
        double[][] c = {{a0, b0}, {a1, b0}, {a1, b1}, {a0, b1}};
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        {
            for (int k = 0; k < 4; k++) {
                double[] q = c[k];
                float x = (float) (ox + a[0] * q[0] + b[0] * q[1]), y = (float) (oy + a[1] * q[0] + b[1] * q[1]),
                        z = (float) (oz + a[2] * q[0] + b[2] * q[1]);
                // The texture laid on as the block's own model lays it on that face (cube_all's default UVs), so the
                // black block put in its place shows the very same texels.
                double lx = a[0] * q[0] + b[0] * q[1], ly = a[1] * q[0] + b[1] * q[1], lz = a[2] * q[0] + b[2] * q[1];
                double[] uv = switch (d) {
                    case DOWN -> new double[]{lx, 1 - lz};
                    case UP -> new double[]{lx, lz};
                    case NORTH -> new double[]{1 - lx, 1 - ly};
                    case SOUTH -> new double[]{lx, 1 - ly};
                    case WEST -> new double[]{lz, 1 - ly};
                    case EAST -> new double[]{1 - lz, 1 - ly};
                };
                // 1.20.1's sprites take texels (0..16), 1.21.1's a share (0..1).
                float u = inkSprite == null ? 0 : inkSprite.getU((float) uv[0] * 16),
                        v = inkSprite == null ? 0 : inkSprite.getV((float) uv[1] * 16);
                VertexList.put(out, x, y, z, inkColour, u, v, inkSprite == null ? 0xF000F0 : inkLight, nx, ny, nz);
            }
        }
    }

    /**
     * Of a block's darkening on LOW, the share over which its rock goes down to black; the oil's own look comes up after.
     */
    private static final double DARK_ROCK = 0.8;

    /**
     * The stain coming over block {@code p} on LOW, {@code progress} of the way to its turn (1): no blots, the block's
     * every face open to the water darkening whole and smoothly, its own look taken down to black and then the oil's own
     * block (all but black itself) brought up out of black, so the oil block put in its place changes nothing.
     */
    private static void darken(VertexConsumer out, ClientLevel level, BlockPos p, Vec3 cam, double progress) {
        var state = level.getBlockState(p);
        if (!state.isSolid() || state.is(tremor.block.TremorBlocks.OIL_MASS.get())
                || net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(state) != RenderType.solid()) {
            return; // turned already (drawn by turned), gone, or no solid rock (a lantern simply turns at its time)
        }
        if (!inView(p, cam)) {
            return;
        }
        double k = Math.min(1, progress), s = k < DARK_ROCK ? k / DARK_ROCK : (k - DARK_ROCK) / (1 - DARK_ROCK);
        s = s * s * (3 - 2 * s);
        turned(new Dimmed(out, (float) (k < DARK_ROCK ? 1 - s : s)), level, p, cam,
                k < DARK_ROCK ? state : tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
    }

    /** Whether any of block {@code p} lies in this frame's view (the game would throw away what does not). */
    private static boolean inView(BlockPos p, Vec3 cam) {
        float x = (float) (p.getX() - cam.x), y = (float) (p.getY() - cam.y), z = (float) (p.getZ() - cam.z);
        return view.testAab(x - 0.01f, y - 0.01f, z - 0.01f, x + 1.01f, y + 1.01f, z + 1.01f);
    }

    private static final net.minecraft.util.RandomSource TURNED_RANDOM = net.minecraft.util.RandomSource.create();

    /**
     * Block {@code state} at {@code p} (the real oil block once it turned), drawn by the block renderer (smooth light and
     * all) a hair larger.
     */
    private static void turned(VertexConsumer out, ClientLevel level, BlockPos p, Vec3 cam,
                               net.minecraft.world.level.block.state.BlockState state) {
        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(p.getX() + 0.5 - cam.x, p.getY() + 0.5 - cam.y, p.getZ() + 0.5 - cam.z);
        pose.scale(1.004f, 1.004f, 1.004f);
        pose.translate(-0.5, -0.5, -0.5);
        Minecraft.getInstance().getBlockRenderer().renderBatched(state, p, level, pose, out, true, TURNED_RANDOM,
                net.minecraftforge.client.model.data.ModelData.EMPTY, RenderType.solid());
    }

    /** Passes vertices on with their colour taken down by a factor (rock going black under the stain on LOW). */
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

    private static void black(VertexConsumer out, double x, double y, double z, float grow, long id) {
        mass.emitShaded(out, (float) x - 0.5f, (float) y - 0.5f, (float) z - 0.5f, grow, 0);
    }

    private static double hash(long n) {
        long h = n * 0x9E3779B97F4A7C15L;
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        return ((h ^ (h >>> 29)) >>> 11) * 0x1.0p-53;
    }
}
