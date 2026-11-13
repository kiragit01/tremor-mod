package tremor.client.render;

import java.util.ArrayDeque;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;
import tremor.client.depth.DepthClient;
import tremor.core.depth.DepthOilLook;
import tremor.network.TremorOilPayload;

/**
 * Draws the oil creature in the Depth's tunnels ({@link tremor.core.depth.DepthOil}, owned by the server). Its body is
 * real oil in the world; over each of its cells a black copy of the {@code oil_mass} block a hair larger, so the water's
 * own face at the oil's edge (blue, see-through) never tints it: it reflects no light at all. Its front flows instead of
 * stepping from block to block: a few copies at fractions of a block along its way, bulging and drawing in a little,
 * glide down the tunnel ahead of the real blocks, with a few black specks before them. Its eyes are two small white
 * dots at its head, at full brightness whatever the light, a little apart, turned to the player, now and then blinking,
 * not drawn while the head is inside rock.
 * <p>
 * That is its old look. Its eyes and the light on it are the owner's to choose ({@link DepthOilLook}): no eyes, two that
 * read as eyes, or none and its front reaching for the player in the dark ({@link #knowing}); no glint, or its faces
 * wet in the world's own light ({@link #oilBox}).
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
    private static ClientLevel bakedFor;
    private static boolean wasInRock;

    private OilRenderer() {
    }

    /** The head's way, and specks of black ahead of it (and a burst where it comes out of rock). */
    public static void onClientTick(ClientTickEvent.Post event) {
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
            front = gaze = null;
            reach = new DepthOilLook.Reach();
            return;
        }
        Vec3 head = new Vec3(oil.x(), oil.y(), oil.z());
        if (trail.isEmpty() || trail.peekLast().distanceToSqr(head) > 1e-6) {
            trail.addLast(head);
            while (trail.size() > 12) {
                trail.removeFirst();
            }
        }
        Vec3 way = way();
        var random = mc.level.random;
        if (oil.held() && !oil.inRock()) {
            sear(mc, oil.searAt() != Long.MIN_VALUE ? Vec3.atCenterOf(BlockPos.of(oil.searAt())) : head, oil.body());
        }
        int specks = wasInRock && !oil.inRock() ? 10 : way.lengthSqr() > 0 && random.nextFloat() < 0.6f ? 1 : 0;
        wasInRock = oil.inRock();
        for (int n = 0; n < specks; n++) {
            // Round the edge of its front, never across its middle, where the eyes are (black specks drawn after
            // them would cut their glow).
            Vec3 across = way.lengthSqr() > 0 ? way.cross(new Vec3(0, 1, 0)) : new Vec3(1, 0, 0);
            across = across.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : across.normalize();
            Vec3 over = across.cross(way).lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : across.cross(way).normalize();
            double angle = random.nextDouble() * 2 * Math.PI;
            Vec3 at = head.add(way.scale(0.45)).add(across.scale(0.42 * Math.cos(angle))).add(over.scale(0.42 * Math.sin(angle)));
            Vec3 v = way.scale(0.04 + random.nextDouble() * 0.04);
            mc.level.addParticle(ParticleTypes.SQUID_INK, at.x, at.y, at.z, v.x, v.y, v.z);
        }
    }

    /**
     * The oil seared by the ultraviolet: a wet hiss of living slime burning (vanilla's fire going out, high, over the
     * slime's small squelch, low, laid over each other tick by tick so they run on as one sound while it is lit),
     * louder the more of it lies in the beam, and dark wisps coming off the lit part.
     */
    public static void sear(Minecraft mc, Vec3 at, long[] body) {
        var random = mc.level.random;
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
        int inBeam = 0;
        for (long c : body) {
            if (inBeam(Vec3.atCenterOf(BlockPos.of(c)), eye, look)) {
                inBeam++;
            }
        }
        float loud = (float) Math.min(1, 0.3 + 0.1 * inBeam);
        if (random.nextFloat() < 0.55f) {
            mc.level.playLocalSound(at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH,
                    net.minecraft.sounds.SoundSource.HOSTILE, 0.3f * loud, 1.5f + random.nextFloat() * 0.5f, false);
        }
        if (random.nextFloat() < 0.3f) {
            mc.level.playLocalSound(at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.SLIME_SQUISH_SMALL,
                    net.minecraft.sounds.SoundSource.HOSTILE, 0.5f * loud, 0.5f + random.nextFloat() * 0.2f, false);
        }
        for (int n = 0; n < 2; n++) {
            Vec3 p = at.add((random.nextDouble() - 0.5) * 0.8, (random.nextDouble() - 0.5) * 0.8, (random.nextDouble() - 0.5) * 0.8);
            mc.level.addParticle(ParticleTypes.SQUID_INK, p.x, p.y, p.z, (random.nextDouble() - 0.5) * 0.02,
                    0.02 + random.nextDouble() * 0.03, (random.nextDouble() - 0.5) * 0.02);
        }
    }

    /** Whether {@code p} lies in the ultraviolet's beam as the client reckons it (its reach and a little more). */
    private static boolean inBeam(Vec3 p, Vec3 eye, Vec3 look) {
        Vec3 to = p.subtract(eye);
        double along = to.dot(look);
        return along > 0 && along < 11.5 && to.subtract(look.scale(along)).length() < Math.max(0.9, along * 0.25);
    }

    /** Over every cell of oil, black: each swelling in after its own delay, and sinking away once left. */
    private static void cells(VertexConsumer out, long[] cells, Vec3 cam, double time) {
        it.unimi.dsi.fastutil.longs.LongOpenHashSet inBody = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(cells);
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
            BlockPos p = BlockPos.of(c);
            black(out, p.getX() + 0.5 - cam.x, p.getY() + 0.5 - cam.y, p.getZ() + 0.5 - cam.z, (float) (-0.5 + 0.512 * size), c);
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
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            // The eyes last of all, after the particles too, so no black speck is ever drawn over their glow.
            for (Eye e : eyesToDraw) {
                drawEyes(event, e.head, event.getCamera().getPosition(), e.time, e.alpha, e.squash, e.tremble);
            }
            eyesToDraw.clear();
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        TremorOilPayload oil = DepthClient.oil(), before = DepthClient.oilBefore();
        Minecraft mc = Minecraft.getInstance();
        if (!DepthClient.here() || mc.level == null) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 cam = event.getCamera().getPosition();
        double time = (mc.level.getGameTime() + pt) / 20.0;
        int eyesLook = DepthOilLook.eyes(oil.look());
        wet = DepthOilLook.glint(oil.look()) == DepthOilLook.GLINT_WET;
        wetSprite = mc.getTextureAtlas(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS).apply(WETNESS);
        frameCam = cam;
        flow = Vec3.ZERO;
        if (oil.collapse() >= 0) {
            lastGap(event, cam, time, (mc.level.getGameTime() + pt - oil.collapse()) / 20.0);
        }
        if (!oil.on() && oil.body().length > 0) {
            // No pursuer yet, but the oils barring crossings: their cells, black, swelling in and sinking away.
            if (bakedFor != mc.level || mass == null) {
                bakedFor = mc.level;
                mass = DeformationRenderer.bakeSolid(mc.level, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
            }
            MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
            VertexConsumer out = buffers.getBuffer(RenderType.solid());
            cells(out, oil.body(), cam, time);
            dabs(out, oil.stains(), oil.fullFill(), cam, cam, mc.level.getGameTime() + pt);
            buffers.endBatch(RenderType.solid());
            beamSheen(oil, cam, time);
            return;
        }
        if (!oil.on()) {
            // No creature: only its stain coming over rock (the wall's film), the oil coming from (x, y, z).
            if (oil.stains().length > 0 || !stainDue.isEmpty()) {
                MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
                dabs(buffers.getBuffer(RenderType.solid()), oil.stains(), oil.fullFill(), cam, new Vec3(oil.x(), oil.y(), oil.z()),
                        mc.level.getGameTime() + pt);
                buffers.endBatch(RenderType.solid());
            }
            return;
        }
        if (bakedFor != mc.level || mass == null) {
            bakedFor = mc.level;
            mass = DeformationRenderer.bakeSolid(mc.level, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
        }
        Vec3 head = new Vec3(before.x() + (oil.x() - before.x()) * pt, before.y() + (oil.y() - before.y()) * pt,
                before.z() + (oil.z() - before.z()) * pt);
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        cells(out, oil.body(), cam, time);
        if (eyesLook == DepthOilLook.EYES_TWO || eyesLook == DepthOilLook.EYES_REACH) {
            knowing(out, oil, head, cam, time, mc.level.getGameTime() + pt, eyesLook == DepthOilLook.EYES_TWO);
            // The old glint, if that is the one chosen with these eyes, as below.
            long now = System.nanoTime();
            sheen += ((oil.held() && oil.glow() ? 1 : 0) - sheen) * Math.min(1, (easedAt < 0 ? 0 : Math.min(0.25, (now - easedAt) / 1e9)) / 0.1);
            easedAt = now;
            if (sheen > 0.01) {
                sheen(event, head, cam, front, time);
            }
            beamSheen(oil, cam, time);
            return;
        }
        // Its front: copies along its way behind the head and one a little ahead, each swelling and drawing in.
        Vec3 way = way();
        flow = way;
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
        dabs(out, oil.stains(), oil.fullFill(), cam, head, (mc.level.getGameTime() + pt));
        buffers.endBatch(RenderType.solid());
        // Under the ultraviolet its eyes narrow to slits and tremble while the beam holds it, and (if the glow is on)
        // a faint violet sheen crawls over its front: both eased in and out.
        long now = System.nanoTime();
        double dt = easedAt < 0 ? 0 : Math.min(0.25, (now - easedAt) / 1e9);
        easedAt = now;
        squash += ((oil.held() ? 1.0 / 3 : 1) - squash) * Math.min(1, dt / 0.07);
        sheen += ((oil.held() && oil.glow() ? 1 : 0) - sheen) * Math.min(1, dt / 0.1);
        if (sheen > 0.01) {
            sheen(event, head, cam, way, time);
        }
        beamSheen(oil, cam, time);
        if (!oil.inRock()) {
            eyes(event, head, cam, time, 1, squash, oil.held() ? 0.012 : 0);
        }
    }

    /**
     * As the roof falls into the pool behind the player, in the last gap the two white dots show for half a second
     * under the water over the shaft, and are covered.
     */
    private static void lastGap(RenderLevelStageEvent event, Vec3 cam, double time, double since) {
        double show = Math.min(smooth((since - 1.9) / 0.12), smooth((2.45 - since) / 0.12));
        double[] top = DepthClient.shaftTop();
        if (show <= 0 || top == null) {
            return;
        }
        // Under the water at the bottom of the pool, in the last gap between the fallen blocks.
        eyes(event, new Vec3(top[0], top[1] + 0.6, top[2]), cam, time, (float) show, 1, 0);
        if (DepthOilLook.eyes(DepthClient.oil().look()) == DepthOilLook.EYES_TWO) {
            Vec3 at = new Vec3(top[0], top[1] + 0.6, top[2]);
            pair(at.subtract(cam), turnedTo(cam.subtract(at).normalize(), new Vec3(1, 0, 0)), show, 0, time);
        }
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /** One black copy of the oil, its middle at {@code (x, y, z)} from the camera, grown on every side by {@code grow}. */
    /** The dabs are drawn over this long (seconds) before a block goes black, and only this near the camera. */
    private static final double DAB_WINDOW = 1.2, DAB_NEAR = 14;
    /**
     * Every stain told of: the game tick its block goes black, and when it was first told of. Each is kept this many
     * ticks past its time, its face all dabs, so nothing of the rock shows while the black block is put in its place.
     */
    private static final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap stainDue = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();
    private static final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap stainSeen = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
    private static final double DAB_KEEP = 8;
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
    private static void dabs(VertexConsumer out, long[] stains, boolean full, Vec3 cam, Vec3 head, double ticks) {
        var level = Minecraft.getInstance().level;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        java.util.List<tremor.core.depth.DepthOil.Ink> blots = new java.util.ArrayList<>();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet near = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(),
                live = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        Vec3 eye = Minecraft.getInstance().player.getEyePosition(), look = Minecraft.getInstance().player.getLookAngle();
        boolean uv = DepthClient.oil().uv();
        for (int n = 0; n + 1 < stains.length; n += 2) {
            if (stains[n + 1] < 0) {
                // A vein's trail, marked at tick -value.
                BlockPos p = BlockPos.of(stains[n]);
                tremor.core.depth.DepthLook.trail(p.getX(), p.getY(), p.getZ(), (ticks + stains[n + 1]) / 20, head.x,
                        head.y, head.z, blots);
                near.add(stains[n]);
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
            // Kept past its time while any rock it spilled over is left round it, so no blot ever shrinks off a face;
            // dropped if its own block is rock again (a wall built anew), as a stain of something gone.
            if (ticks > due + DAB_KEEP && (bareRound(level, BlockPos.of(key), at)
                    || !level.getBlockState(BlockPos.of(key)).is(tremor.block.TremorBlocks.OIL_MASS.get()))) {
                it.remove();
                stainSeen.remove(key);
                continue;
            }
            BlockPos p = BlockPos.of(key);
            if (ticks <= due + DAB_KEEP && level.getBlockState(p).is(tremor.block.TremorBlocks.OIL_MASS.get())
                    && cam.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5) < DAB_NEAR * DAB_NEAR) {
                // Just turned: the chunk is re-meshed a frame or more after the block changes, and till then the rock
                // would show for that frame (measured: one frame at the rock's brightness). The oil block itself drawn
                // a hair larger over it, lit as the chunk will light it, covers the gap and changes nothing after.
                turned(out, level, p, cam);
            }
            // From nothing when the stain was first told of (the server may tell of it later than the window before
            // its time), so nothing comes at once.
            double span = Math.min(20 * DAB_WINDOW, due - stainSeen.get(key));
            double progress = span <= 0 ? 1 : 1 - (due - ticks) / span;
            if (progress > 0 && cam.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5) < DAB_NEAR * DAB_NEAR) {
                if (full) {
                    tremor.core.depth.DepthLook.blots(p.getX(), p.getY(), p.getZ(), Math.min(1, progress), head.x, head.y,
                            head.z, blots);
                } else {
                    tremor.core.depth.DepthOil.splats(p.getX(), p.getY(), p.getZ(), Math.min(1, progress), Math.max(1, span), head.x,
                            head.y, head.z, blots);
                }
                near.add(key);
                if (progress < 1) {
                    live.add(key);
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
                // A splat's oblongs filled straight in as rectangles of texels (texel by texel they cost seven times
                // the frame); the round blots tested texel by texel.
                java.util.Arrays.fill(inked, false);
                int axis = d.getAxis().ordinal(), ia = a[0] != 0 ? 0 : a[1] != 0 ? 1 : 2, ib = b[0] != 0 ? 0 : b[1] != 0 ? 1 : 2;
                double[] g = {gx, gy, gz};
                round.clear();
                for (var ink : here) {
                    if (!(ink instanceof tremor.core.depth.DepthOil.Oblong o)) {
                        round.add(ink);
                    } else if (Math.abs(g[axis] - (o.lo()[axis] + o.hi()[axis]) / 2)
                            <= tremor.core.depth.DepthOil.DEPTH) {
                        int u0 = Math.max(0, (int) Math.round((o.lo()[ia] - g[ia]) * 16)), u1 = Math.min(16, (int) Math.round((o.hi()[ia] - g[ia]) * 16));
                        int v0 = Math.max(0, (int) Math.round((o.lo()[ib] - g[ib]) * 16)), v1 = Math.min(16, (int) Math.round((o.hi()[ib] - g[ib]) * 16));
                        for (int u = u0; u < u1; u++) {
                            for (int v = v0; v < v1; v++) {
                                inked[u * 16 + v] = true;
                            }
                        }
                    }
                }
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
                float u = inkSprite == null ? 0 : inkSprite.getU((float) uv[0]), v = inkSprite == null ? 0 : inkSprite.getV((float) uv[1]);
                out.addVertex(x, y, z, inkColour, u, v, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,
                        inkSprite == null ? 0xF000F0 : inkLight, nx, ny, nz);
            }
        }
    }

    private static final net.minecraft.util.RandomSource TURNED_RANDOM = net.minecraft.util.RandomSource.create();

    /** The real oil block at {@code p}, drawn by the block renderer (smooth light and all) a hair larger. */
    private static void turned(VertexConsumer out, ClientLevel level, BlockPos p, Vec3 cam) {
        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(p.getX() + 0.5 - cam.x, p.getY() + 0.5 - cam.y, p.getZ() + 0.5 - cam.z);
        pose.scale(1.004f, 1.004f, 1.004f);
        pose.translate(-0.5, -0.5, -0.5);
        Minecraft.getInstance().getBlockRenderer().renderBatched(tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState(),
                p, level, pose, out, true, TURNED_RANDOM, net.neoforged.neoforge.client.model.data.ModelData.EMPTY,
                RenderType.solid());
    }

    private static void black(VertexConsumer out, double x, double y, double z, float grow, long id) {
        if (wet) {
            double half = 0.5 + grow;
            oilBox(out, new Vec3(x, y, z), AXES, new double[]{half, half, half}, id);
            return;
        }
        mass.emitShaded(out, (float) x - 0.5f, (float) y - 0.5f, (float) z - 0.5f, grow, 0);
    }

    /** How much of the eyes' height is left (eased), how strong the sheen is (eased), and when they were last eased. */
    private static double squash = 1, sheen;
    private static long easedAt = -1;
    private static final net.minecraft.resources.ResourceLocation SHEEN =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "textures/entity/depth/oil_sheen.png");

    /**
     * The fluorescence: over the creature's front (its head's copies and the first cells of its body) the faces toward
     * the camera are drawn again a hair larger with a small noise texture in a few violet steps at the game's grain,
     * added faintly; each face shows one of four frames of the noise and steps to the next at its own time, so the sheen
     * crawls and shimmers pixel by pixel. Drawn with the depth test, so the tunnel hides it.
     */
    private static void sheen(RenderLevelStageEvent event, Vec3 head, Vec3 cam, Vec3 way, double time) {
        if (DepthOilLook.glint(DepthClient.oil().look()) != DepthOilLook.GLINT_OLD) {
            return;
        }
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer out = buffers.getBuffer(GlowType.sheen(SHEEN));
        float strength = (float) (0.5 * sheen);
        int n = 0;
        for (int i = 0; i < 3; i++) {
            box(out, behind(head, i * 0.33), cam, 0.53, time, n++, strength);
        }
        box(out, head.add(way.scale(0.26)), cam, 0.33, time, n++, strength);
        long[] body = DepthClient.oil().body();
        for (int i = body.length - 1; i >= Math.max(0, body.length - 3); i--) {
            BlockPos p = BlockPos.of(body[i]);
            box(out, new Vec3(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5), cam, 0.52, time, n++, strength * 0.7f);
        }
        buffers.endBatch();
    }

    /** How strong the sheen is on each cell of oil the ultraviolet falls on (eased in and out cell by cell). */
    private static final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap cellSheen = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
    /** Likewise the wet glint on each cell of oil the plain lamp's beam falls on. */
    private static final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap cellWet = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
    private static long cellSheenAt = -1;
    private static final net.minecraft.resources.ResourceLocation WET =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "textures/entity/depth/oil_wet.png");

    /**
     * The same fluorescence on every cell of oil inside the ultraviolet's beam, the oils barring crossings too: black
     * on black rock they are only seen by it. Each cell's sheen eases in as the beam falls on it and out as it leaves.
     * Under the plain lamp's beam the oil is wet instead: a few pale specks on its faces where the light catches it,
     * crawling, dimmer further off, so an oil standing in a junction reads as a thing in the way, not a dark gap.
     */
    private static void beamSheen(TremorOilPayload oil, Vec3 cam, double time) {
        if (DepthOilLook.glint(oil.look()) != DepthOilLook.GLINT_OLD) {
            cellSheen.clear();
            cellWet.clear();
            return;
        }
        long now = System.nanoTime();
        double dt = cellSheenAt < 0 ? 0 : Math.min(0.25, (now - cellSheenAt) / 1e9);
        cellSheenAt = now;
        Minecraft mc = Minecraft.getInstance();
        Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet lit = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(), wet =
                new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        boolean plain = mc.player.getMainHandItem().is(tremor.item.TremorItems.LAMP.get())
                || mc.player.getOffhandItem().is(tremor.item.TremorItems.LAMP.get());
        for (long c : oil.body()) {
            if (inBeam(Vec3.atCenterOf(BlockPos.of(c)), eye, look)) {
                if (oil.uv() && oil.glow()) {
                    lit.add(c);
                } else if (plain) {
                    wet.add(c);
                }
            }
        }
        glow(mc, cellSheen, lit, SHEEN, 0.4, cam, eye, time, dt, false);
        glow(mc, cellWet, wet, WET, 1.0, cam, eye, time, dt, true);
    }

    /** One kind of glow over the oil's cells in a beam, each cell eased in and out ({@code fade}: dimmer further off). */
    private static void glow(Minecraft mc, it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap cells,
                             it.unimi.dsi.fastutil.longs.LongOpenHashSet lit, net.minecraft.resources.ResourceLocation texture,
                             double strength, Vec3 cam, Vec3 eye, double time, double dt, boolean fade) {
        for (long c : lit) {
            cells.putIfAbsent(c, 0);
        }
        if (cells.isEmpty()) {
            return;
        }
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer out = buffers.getBuffer(GlowType.sheen(texture));
        for (var it = cells.long2DoubleEntrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            double v = e.getDoubleValue() + ((lit.contains(e.getLongKey()) ? 1 : 0) - e.getDoubleValue()) * Math.min(1, dt / 0.12);
            if (v < 0.01 && !lit.contains(e.getLongKey())) {
                it.remove();
                continue;
            }
            e.setValue(v);
            Vec3 at = Vec3.atCenterOf(BlockPos.of(e.getLongKey()));
            double far = fade ? Math.max(0.35, 1 - at.distanceTo(eye) / 14) : 1;
            box(out, at, cam, 0.525, time, (int) (e.getLongKey() & 0xFFFF), (float) Math.min(1, strength * v * far));
        }
        buffers.endBatch();
    }

    /** The faces toward the camera of a box of half size {@code h} round {@code c}, with the sheen's noise. */
    private static void box(VertexConsumer out, Vec3 c, Vec3 cam, double h, double time, int which, float strength) {
        int colour = net.minecraft.util.FastColor.ARGB32.colorFromFloat(1, strength, strength, strength);
        for (int f = 0; f < 6; f++) {
            int axis = f / 2, sign = f % 2 == 0 ? 1 : -1;
            double[] centre = {c.x, c.y, c.z};
            centre[axis] += sign * h;
            double[] toCam = {cam.x - centre[0], cam.y - centre[1], cam.z - centre[2]};
            if (toCam[axis] * sign <= 0) {
                continue;
            }
            int frame = (int) Math.floor(time * 5 + hash(which * 6L + f) * 4) & 3;
            float u0 = frame / 4f, u1 = (frame + 1) / 4f;
            int ua = (axis + 1) % 3, va = (axis + 2) % 3;
            double[][] corners = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
            float[][] uv = {{u0, 0}, {u1, 0}, {u1, 1}, {u0, 1}};
            for (int k = 0; k < 4; k++) {
                int kk = sign > 0 ? k : 3 - k;
                double[] p = centre.clone();
                p[ua] += corners[kk][0] * h;
                p[va] += corners[kk][1] * h;
                vertex(out, (float) (p[0] - cam.x), (float) (p[1] - cam.y), (float) (p[2] - cam.z), colour, uv[kk][0], uv[kk][1]);
            }
        }
    }

    private static final net.minecraft.resources.ResourceLocation EYE_GLOW =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "textures/entity/depth/oil_eye.png");
    /** Each eye is one texel at the game's 16 to a block. */
    private static final double TEXEL = 1 / 16.0;

    /**
     * The two white dots: in front of its head toward the camera, a little apart, a touch above its middle; out for an
     * instant now and then, each on its own. Each is a single hard texel of white at the game's grain, uneven (one a
     * texel higher, the other brighter, each wandering a texel or so), drawn over everything, and only if the camera can
     * see the place it is at (no rock between). Their real light is the server's, two weak light blocks ahead of the head. {@code squash} is how
     * much of their height is left (1 open, a third: narrowed to slits), {@code tremble} how far they shake (blocks).
     */
    private record Eye(Vec3 head, double time, float alpha, double squash, double tremble) {
    }

    private static final java.util.List<Eye> eyesToDraw = new java.util.ArrayList<>();

    /** The eyes to be drawn this frame, after the particles. */
    private static void eyes(RenderLevelStageEvent event, Vec3 head, Vec3 cam, double time, float alpha, double squash,
                             double tremble) {
        if (DepthOilLook.eyes(DepthClient.oil().look()) != DepthOilLook.EYES_OLD) {
            return;
        }
        eyesToDraw.add(new Eye(head, time, alpha, squash, tremble));
    }

    private static void drawEyes(RenderLevelStageEvent event, Vec3 head, Vec3 cam, double time, float alpha, double squash,
                                 double tremble) {
        Vec3 to = cam.subtract(head);
        if (to.lengthSqr() < 1e-6) {
            return;
        }
        to = to.normalize();
        Vec3 side = to.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 up = side.cross(to).normalize();
        Vec3 middle = head.add(to.scale(0.64)).add(up.scale(0.06));
        if (tremble > 0) {
            middle = middle.add(side.scale(tremble * Math.sin(time * 71))).add(up.scale(tremble * Math.sin(time * 53 + 1)));
        }
        Vector3f left = event.getCamera().getLeftVector(), camUp = event.getCamera().getUpVector();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer glow = buffers.getBuffer(GlowType.onTop(EYE_GLOW));
        var level = Minecraft.getInstance().level;
        for (int s = -1; s <= 1; s += 2) {
            int which = s < 0 ? 0 : 1;
            if (tremor.core.depth.DepthLook.oilEyeShut(which, time)) {
                continue; // each blinks on its own
            }
            // Uneven: the one a texel higher, the other brighter, each wandering a texel or so on its own.
            int[] wander = tremor.core.depth.DepthLook.oilEyeWander(which, time);
            Vec3 at = middle.add(side.scale(0.15 * s + wander[0] * TEXEL))
                    .add(up.scale((which == 0 ? TEXEL : 0) + wander[1] * TEXEL));
            var hit = level.clip(new net.minecraft.world.level.ClipContext(cam, at,
                    net.minecraft.world.level.ClipContext.Block.VISUAL, net.minecraft.world.level.ClipContext.Fluid.NONE,
                    net.minecraft.world.phys.shapes.CollisionContext.empty()));
            if (hit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) {
                continue; // behind rock: not seen
            }
            Vec3 e = at.subtract(cam);
            float bright = which == 1 ? 1f : 0.72f;
            dot(glow, left, camUp, e, TEXEL, TEXEL * squash, bright, bright, bright, alpha);
        }
        buffers.endBatch();
    }

    /** A square facing the camera, {@code w} wide and {@code h} high, its strength in its colour (it is added). */
    private static void dot(VertexConsumer out, Vector3f left, Vector3f up, Vec3 c, double w, double h, float r, float g,
                            float b, float a) {
        float lx = left.x() * (float) w / 2, ly = left.y() * (float) w / 2, lz = left.z() * (float) w / 2;
        float ux = up.x() * (float) h / 2, uy = up.y() * (float) h / 2, uz = up.z() * (float) h / 2;
        int colour = net.minecraft.util.FastColor.ARGB32.colorFromFloat(1, r * a, g * a, b * a);
        float x = (float) c.x, y = (float) c.y, z = (float) c.z;
        vertex(out, x + lx + ux, y + ly + uy, z + lz + uz, colour, 0, 0);
        vertex(out, x + lx - ux, y + ly - uy, z + lz - uz, colour, 0, 1);
        vertex(out, x - lx - ux, y - ly - uy, z - lz - uz, colour, 1, 1);
        vertex(out, x - lx + ux, y - ly + uy, z - lz + uz, colour, 1, 0);
    }

    private static void vertex(VertexConsumer out, float x, float y, float z, int colour, float u, float v) {
        out.addVertex(x, y, z, colour, u, v, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, 0xF000F0, 0, 1, 0);
    }

    // ---- the looks the owner chooses among: the knowing front, the two eyes, the wetness ----

    /** The world's own axes, for the boxes that lie square to it. */
    private static final Vec3[] AXES = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
    /** The oil's wet face among the blocks' textures: black, a few pale crests creeping over it, the game's to animate
     * (tools/oil_wetness_texture.py). */
    private static final net.minecraft.resources.ResourceLocation WETNESS =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "block/oil_wet");
    /** The two eyes' pale blocks: the first act's eye's own pupils. */
    private static final net.minecraft.resources.ResourceLocation PUPIL =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "textures/entity/depth/pupil_block.png");
    /** This frame: whether the oil is drawn wet, its wet face in the blocks' atlas, the camera, and the way the oil's
     * front goes (zero for what stands). */
    private static boolean wet;
    private static net.minecraft.client.renderer.texture.TextureAtlasSprite wetSprite;
    private static Vec3 frameCam = Vec3.ZERO, flow = Vec3.ZERO;
    /** The knowing front: the way it faces and where its head looks (eased; null before it has any), how far it has
     * flinched from the ultraviolet, how far its eyes are out of the rock, its fingers, and the game time (seconds) it
     * was last eased at. */
    private static Vec3 front, gaze;
    private static double flinch, seen = 1, knownAt = -1;
    private static DepthOilLook.Reach reach = new DepthOilLook.Reach();

    /**
     * The front of the two looks that know where the player is, drawn in place of the old front: the same copies and
     * lumps, but facing a way that turns smoothly at a corner and is not turned round when the ultraviolet drives it
     * back, the lumps drawn in while the ultraviolet holds it. With {@code eyes}, its foremost lump is a head that
     * turns to the player, two pale eyes on its face ({@link #pair}); without, thin fingers reach from its front for
     * the player in the dark and are snatched back from their lamp ({@link DepthOilLook.Reach}). Ends the solid batch.
     */
    private static void knowing(VertexConsumer out, TremorOilPayload oil, Vec3 head, Vec3 cam, double time, double ticks,
                                boolean eyes) {
        Minecraft mc = Minecraft.getInstance();
        // Eased by the game's own time, so that a film shot at a slowed tick rate shows it at its real pace.
        double dt = knownAt < 0 ? 0 : Math.max(0, Math.min(0.25, time - knownAt));
        knownAt = time;
        Vec3 way = way(), to = way.lengthSqr() > 0 && (front == null || way.dot(front) > -0.5) ? way : front;
        if (to == null) {
            // It has not moved yet: toward the player, along the nearest axis.
            Vec3 d = cam.subtract(head);
            to = Vec3.atLowerCornerOf(net.minecraft.core.Direction.getNearest(d.x, d.y, d.z).getNormal());
        }
        front = front == null ? to : front.lerp(to, 1 - Math.exp(-dt / 0.12)).normalize();
        flow = front;
        Vec3 across = front.cross(new Vec3(0, 1, 0));
        across = across.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : across.normalize();
        Vec3 over = across.cross(front).normalize();
        flinch += ((oil.held() ? 1 : 0) - flinch) * (1 - Math.exp(-dt / 0.08));
        seen += ((oil.inRock() ? 0 : 1) - seen) * (1 - Math.exp(-dt / 0.1));
        squash += ((oil.held() ? 1.0 / 3 : 1) - squash) * (1 - Math.exp(-dt / 0.07));
        for (int n = 0; n < 3; n++) {
            // Straight behind its face, not back along its trail: drawing back, the trail lies before it.
            Vec3 at = head.subtract(front.scale(n * 0.33));
            float grow = (float) (0.02 + 0.05 * Math.sin(time * 5.3 + n * 1.9) * Math.sin(time * 2.1 + n));
            black(out, at.x - cam.x, at.y - cam.y, at.z - cam.z, grow, n);
        }
        double slot = time / 1.3, f0 = slot - Math.floor(slot);
        double from = 2 * Math.PI * hash((long) Math.floor(slot) * 7 + 3), till = 2 * Math.PI * hash((long) Math.floor(slot + 1) * 7 + 3);
        double turn = from + Math.IEEEremainder(till - from, 2 * Math.PI) * f0 * f0 * (3 - 2 * f0);
        Vec3 headAt = head;
        for (int n = eyes ? 0 : 1; n < 3; n++) {
            // The head keeps clear of the copies behind it even drawn in (its eyes are never inside the black).
            double lead = (n == 0 ? 0.95 : n == 1 ? 0.6 : 0.3) + 0.12 * Math.sin(time * 3.1 + n * 2);
            lead = n == 0 ? lead - 0.4 * flinch : lead * (1 - 0.85 * flinch);
            double phi = turn + n * 0.5, off = n == 0 ? 0.2 : 0.33 - 0.06 * n;
            Vec3 at = head.add(front.scale(lead)).add(across.scale(off * Math.cos(phi))).add(over.scale(off * Math.sin(phi)));
            if (n == 0) {
                headAt = at;
                continue;
            }
            float grow = (float) ((n == 1 ? -0.17 : -0.1) + 0.04 * Math.sin(time * 4.4 + n * 3));
            black(out, at.x - cam.x, at.y - cam.y, at.z - cam.z, grow, 8 + n);
        }
        Vec3[] axes = null;
        if (eyes) {
            Vec3 toward = cam.subtract(headAt).normalize();
            gaze = gaze == null ? toward : gaze.lerp(toward, 1 - Math.exp(-dt / 0.1));
            gaze = gaze.lengthSqr() < 1e-6 ? toward : gaze.normalize();
            axes = turnedTo(gaze, across);
            oilBox(out, headAt.subtract(cam), axes, new double[]{0.25, 0.25, 0.25}, 20);
        } else {
            Vec3 eye = mc.player.getEyePosition(), look = mc.player.getLookAngle();
            boolean lamp = oil.uv() || mc.player.getMainHandItem().is(tremor.item.TremorItems.LAMP.get())
                    || mc.player.getOffhandItem().is(tremor.item.TremorItems.LAMP.get());
            boolean inLight = lamp && inBeam(head.add(front.scale(0.5)), eye, look);
            for (int k = 0; k < DepthOilLook.Reach.FINGERS; k++) {
                Vec3 tip = null;
                long id = 64 + k * 64L;
                for (double[] cube : DepthOilLook.finger(k, reach.episode(k), reach.length(k), time)) {
                    tip = head.add(front.scale(cube[0])).add(across.scale(cube[1])).add(over.scale(cube[2]));
                    black(out, tip.x - cam.x, tip.y - cam.y, tip.z - cam.z, (float) (cube[3] - 1) / 2, id++);
                }
                inLight |= lamp && tip != null && inBeam(tip, eye, look);
            }
            reach.step(dt, time, inLight, oil.held(), eye.distanceTo(head) - DepthOilLook.Reach.KEEP - DepthOilLook.BASE);
        }
        dabs(out, oil.stains(), oil.fullFill(), cam, head, ticks);
        DeformationRenderer.buffers().endBatch(RenderType.solid());
        if (eyes) {
            pair(headAt.subtract(cam), axes, seen * squash * DepthOilLook.lids(time), oil.held() ? 0.012 : 0, time);
        }
    }

    /** Axes for a box that faces along {@code f} (unit): its right, its up (as near the world's as may be) and
     * {@code f}, right-handed; {@code spare} its right if it faces straight up or down. */
    private static Vec3[] turnedTo(Vec3 f, Vec3 spare) {
        Vec3 r = new Vec3(0, 1, 0).cross(f);
        r = r.lengthSqr() < 1e-6 ? spare : r.normalize();
        return new Vec3[]{r, f.cross(r).normalize(), f};
    }

    /**
     * The two eyes on the face of a head at {@code at} (from the camera) that looks along {@code axes[2]}: two pale
     * blocks two texels square and one proud of the face, two texels apart, level, alike, a texel over its middle;
     * {@code open} of their height is left (the lids, the slits under the ultraviolet), and they shake {@code tremble}
     * blocks. Blocks at full brightness whatever the light, as the game's own eyes are, and hidden by whatever is
     * before them: they never show through the oil or one another.
     */
    private static void pair(Vec3 at, Vec3[] axes, double open, double tremble, double time) {
        if (open < 0.04) {
            return;
        }
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        RenderType type = RenderType.eyes(PUPIL);
        VertexConsumer out = buffers.getBuffer(type);
        Vec3 r = axes[0], u = axes[1], f = axes[2];
        Vec3 shake = r.scale(tremble * Math.sin(time * 71)).add(u.scale(tremble * Math.sin(time * 53 + 1)));
        double[] half = {TEXEL, TEXEL * open, TEXEL / 2};
        for (int s = -1; s <= 1; s += 2) {
            Vec3 c = at.add(f.scale(0.25 + TEXEL / 2)).add(r.scale(2 * TEXEL * s)).add(u.scale(TEXEL)).add(shake);
            // Its own two texels of the pupils' texture on every face.
            float u0 = (s < 0 ? 3 : 10) / 16f, v0 = 6 / 16f;
            for (int i = 0; i < 3; i++) {
                for (int side = -1; side <= 1; side += 2) {
                    if (i == 2 && side < 0) {
                        continue; // its back lies on the head
                    }
                    int j = (i + 1) % 3, k = (i + 2) % 3;
                    Vec3 n = axes[i].scale(side);
                    face(out, c.add(n.scale(half[i])), side > 0 ? axes[j] : axes[k], side > 0 ? axes[k] : axes[j],
                            half[side > 0 ? j : k], half[side > 0 ? k : j], n, u0, v0, u0 + 2 / 16f, v0 + 2 / 16f, -1, 0xF000F0);
                }
            }
        }
        buffers.endBatch(type);
    }

    /**
     * A box of the oil in the solid layer: its middle {@code c} from the camera, its three axes (unit, right-handed)
     * and its half sizes along them. Black whatever the light; or, in the wet look, each face that looks on open water
     * or air wears the oil's wet texture at the game's grain (sixteen texels to a block, a window of the texture as
     * large as the face, {@code id} choosing which), lit by the light before that face as a block is: black where no
     * light falls, a few pale crests in the lamp's beam, violet under the ultraviolet. The crests creep with the oil
     * ({@link DepthOilLook#creep}) because the texture is laid that way on each face, and ride with the box.
     */
    private static void oilBox(VertexConsumer out, Vec3 c, Vec3[] ax, double[] half, long id) {
        ClientLevel level = Minecraft.getInstance().level;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 3; i++) {
            for (int s = -1; s <= 1; s += 2) {
                Vec3 n = ax[i].scale(s), m = c.add(n.scale(half[i]));
                if (m.dot(n) >= 0) {
                    continue; // turned away from the camera
                }
                // The way the wetness creeps over this face (b, along axis j), and a across it: a then b, their cross
                // the normal. A turned box: down its sides, forward over its top and bottom.
                int creep = ax == AXES ? DepthOilLook.creep(n.x, n.y, n.z, flow.x, flow.y, flow.z, hash(id * 6 + i * 2 + s))
                        : i == 1 ? 5 : 2;
                int j = creep / 2, k = 3 - i - j;
                Vec3 b = ax[j].scale(creep % 2 == 0 ? -1 : 1), a = b.cross(n);
                int colour = 0xFF000000, light = 0;
                if (wet) {
                    at.set(frameCam.x + m.x + n.x * 0.3, frameCam.y + m.y + n.y * 0.3, frameCam.z + m.z + n.z * 0.3);
                    var state = level.getBlockState(at);
                    if (!state.is(tremor.block.TremorBlocks.OIL.get()) && !state.isSolidRender(level, at)) {
                        int shade = Math.round(255 * level.getShade(net.minecraft.core.Direction.getNearest(n.x, n.y, n.z), true));
                        colour = 0xFF000000 | shade << 16 | shade << 8 | shade;
                        light = net.minecraft.client.renderer.LevelRenderer.getLightColor(level, at);
                    }
                }
                // As many texels as the face is wide, round a middle of its own that stays put as the box swells.
                double wa = Math.min(16, 32 * half[k]), wb = Math.min(16, 32 * half[j]);
                double ua = Math.max(wa / 2, Math.min(16 - wa / 2, Math.round(4 + 8 * hash(id * 31 + i * 2 + s + 7)))),
                        vb = Math.max(wb / 2, Math.min(16 - wb / 2, Math.round(4 + 8 * hash(id * 37 + i * 2 + s + 11))));
                double mirror = hash(id * 41 + i * 2 + s) < 0.5 ? -wa / 2 : wa / 2;
                face(out, m, a, b, half[k], half[j], n, wetSprite.getU((float) ((ua - mirror) / 16)),
                        wetSprite.getV((float) ((vb - wb / 2) / 16)), wetSprite.getU((float) ((ua + mirror) / 16)),
                        wetSprite.getV((float) ((vb + wb / 2) / 16)), colour, light);
            }
        }
    }

    /**
     * One face: its middle {@code m} from the camera, its two unit ways across it ({@code a} then {@code b}: their
     * cross its outward normal {@code n}) and its half sizes along them, the texture from {@code (u0, v0)} at its
     * corner least along both to {@code (u1, v1)} at the one most along both.
     */
    private static void face(VertexConsumer out, Vec3 m, Vec3 a, Vec3 b, double ha, double hb, Vec3 n, float u0, float v0,
                             float u1, float v1, int colour, int light) {
        for (int corner = 0; corner < 4; corner++) {
            int sa = corner == 0 || corner == 3 ? -1 : 1, sb = corner < 2 ? -1 : 1;
            out.addVertex((float) (m.x + a.x * ha * sa + b.x * hb * sb), (float) (m.y + a.y * ha * sa + b.y * hb * sb),
                    (float) (m.z + a.z * ha * sa + b.z * hb * sb), colour, sa < 0 ? u0 : u1, sb < 0 ? v0 : v1,
                    net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, light, (float) n.x, (float) n.y, (float) n.z);
        }
    }

    private static double hash(long n) {
        long h = n * 0x9E3779B97F4A7C15L;
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        return ((h ^ (h >>> 29)) >>> 11) * 0x1.0p-53;
    }
}
