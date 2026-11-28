package tremor.client.hollow;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import com.mojang.blaze3d.vertex.PoseStack;
import tremor.Tremor;
import tremor.core.path.PathMap;
import tremor.core.shape.HollowField;
import tremor.core.shape.SwallowBlots;
import tremor.network.TremorHollowStatePayload;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The hearts' vein on the floor of the hollow, the sign of the way: a ragged line of the creature's own vein texels
 * ({@code lair_vein_dim}) lying along the floor from each living heart to where the player arrived, thinner far from
 * the heart, with a thinner, darker twig to each cache ({@link VeinTrace}); it is always there and takes the place's
 * own light. At each beat of a heart a short stretch of the heart's light ({@code lair_vein_lit}, full brightness,
 * head and tail as {@link PulseShade} shades them) runs along that heart's vein at {@link HollowPaths#SPEED}: toward
 * the heart, arriving on its beat (the heart drinks), or out of it with {@code /tremor hollow vein flow out}. The vein
 * grows in and fades out texel by texel as the traces change (the closing fills the ways, a heart is broken); a
 * broken heart's light drains out of its vein into it over a second before the vein fades. Drawn as runs of texels
 * just off the real faces, as {@link HollowPulseFloor} draws its light, moving with the hollow's ground. Off with
 * {@code hollowVein} or {@code hollowSigns} off. Main and render thread.
 */
public final class HollowVein {
    static final ResourceLocation DIM = new ResourceLocation(Tremor.MODID, "block/lair_vein_dim");
    static final ResourceLocation LIT = new ResourceLocation(Tremor.MODID, "block/lair_vein_lit");
    /** The four shades of the vein textures, darkest first: a texel (u, v of 16) of each, at the same places in all. */
    static final float[][] SHADES = {{15.5f, 1.5f}, {0.5f, 0.5f}, {2.5f, 0.5f}, {15.5f, 2.5f}};
    /** The lit shade of each of {@link PulseShade}'s six levels. */
    static final int[] LIT_SHADE = {0, 1, 1, 2, 2, 3};
    /** The vein grows in, and fades out, over this many ticks, texel by texel. */
    static final double FADE_TICKS = 25;
    /** A broken heart's light drains out of its vein over this many ticks. */
    static final double DRAIN_TICKS = 20;
    /**
     * The vein is lit at least as a block light this bright would light it: a pale pigment the player's own light of
     * 3 still picks out a few blocks away, not a glow.
     */
    static final int LIGHT_FLOOR = 2;
    private static final float LIFT = 0.0025f, LIFT_DISTANCE = 16;
    private static final double SIGHT_MARGIN = 1.5;
    /** Cells whose drawing is worked out in one frame at most (the nearest first). */
    private static final int NEW_DRAWINGS = 6;
    /** Texels looked at a frame at most (the nearest cells first). */
    static final int BUDGET = 40_000;
    /** Past this far from the eyes (squared blocks) only the first strands of the plexus are drawn. */
    private static final double THIN_SQ = 8 * 8;
    private static final int THIN_STRANDS = 2;

    private static double sq(VeinTrace.Cell c, Vec3 cam) {
        double x = c.x + 0.5 - cam.x, y = c.y + 0.5 - cam.y, z = c.z + 0.5 - cam.z;
        return x * x + y * y + z * z;
    }

    /** How far ahead the bands toward a heart are counted (blocks of way). */
    private static final double FARTHEST = 150;

    private static ClientLevel owner;
    private static int event, seenVersion = Integer.MIN_VALUE;
    private static List<BlockPos> living = List.of();
    private static Map<Long, VeinTrace.Cell> shown = Map.of();
    private static final List<VeinTrace.Cell> leaving = new ArrayList<>();
    /** Broken hearts by {@link VeinTrace#key}: game time broken, and the length of their vein then. */
    private static final Map<Long, double[]> dying = new HashMap<>();

    private static final int[][] rest = new int[4][16], lit = new int[6][16];
    private static final int[] rects = new int[4 * 256];
    private static final IntArrayList litQuads = new IntArrayList();
    private static long frameNanos, frameMost, frameCount, cellsDrawn, texelsDrawn;
    private static final int LOG_FRAMES = 300;

    private HollowVein() {
    }

    /**
     * Whether this vein is drawn: the signs on, the client config {@code hollowVein} (on by default), and the old
     * style chosen with {@code /tremor hollow vein style trail} (the web, {@link HollowWeb}, is the default).
     */
    static boolean on() {
        return HollowPaths.on() && tremor.config.TremorConfig.CLIENT.hollowVein.get()
                && tremor.hollow.HollowCommands.veinTrail();
    }

    /** Traces the vein again whenever the maps change; marks broken hearts; lets the old vein go. */
    public static void onClientTick(TickEvent.ClientTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        TremorHollowStatePayload state = ClientHollow.state();
        if (level != owner || state == null || !on() || state.event() != event) {
            owner = level;
            event = state == null ? 0 : state.event();
            shown = Map.of();
            leaving.clear();
            dying.clear();
            living = state == null ? List.of() : state.nodes();
            seenVersion = Integer.MIN_VALUE;
            return;
        }
        double now = level.getGameTime();
        for (BlockPos node : living) {
            if (!state.nodes().contains(node)) {
                dying.put(VeinTrace.key(node.getX(), node.getY(), node.getZ()), new double[]{now, length(node)});
            }
        }
        living = state.nodes();
        dying.values().removeIf(d -> now - d[0] > DRAIN_TICKS + FADE_TICKS + 5);
        leaving.removeIf(c -> now - c.gone > FADE_TICKS + 1);
        PathMap.Cells cells = HollowPaths.cells();
        int[] at = HollowPaths.arrival();
        if (HollowPaths.version() == seenVersion || cells == null || at == null) {
            return;
        }
        seenVersion = HollowPaths.version();
        List<PathMap> maps = new ArrayList<>();
        List<int[]> nodes = new ArrayList<>();
        for (BlockPos node : living) {
            PathMap map = HollowPaths.map(node);
            if (map != null) {
                maps.add(map);
                nodes.add(new int[]{node.getX(), node.getY(), node.getZ()});
            }
        }
        long started = System.nanoTime();
        // No twigs to the caches any more: a twig is a trail (the lead, 2026-11-20).
        Map<Long, VeinTrace.Cell> traced = VeinTrace.trace(cells, maps, nodes, at[0], at[1], at[2], List.of());
        for (Map.Entry<Long, VeinTrace.Cell> e : traced.entrySet()) {
            VeinTrace.Cell old = shown.get(e.getKey()), fresh = e.getValue();
            if (old != null && old.sameShape(fresh)) {
                old.take(fresh);
                e.setValue(old);
                continue;
            }
            fresh.born = now;
            if (old != null) {
                go(old, now);
            }
        }
        for (Map.Entry<Long, VeinTrace.Cell> e : shown.entrySet()) {
            if (!traced.containsKey(e.getKey())) {
                go(e.getValue(), now);
            }
        }
        if (shown.isEmpty()) {
            int steps = 0, twigs = 0;
            for (VeinTrace.Cell c : traced.values()) {
                for (int side = 0; side < 4; side++) {
                    steps += c.dy[side] > 0 && c.width[side] > 0 ? 1 : 0;
                }
                twigs += c.twigs != 0 && c.hearts[0] == 0 && c.hearts[1] == 0 && c.hearts[2] == 0 && c.hearts[3] == 0
                        ? 1 : 0;
            }
            Tremor.LOGGER.info("Hollow vein traced: {} cells ({} of twigs, {} steps up) from {} heart(s), {} cache(s), "
                            + "arrived at {} {} {}, in {} ms", traced.size(), twigs, steps, maps.size(),
                    HollowPaths.caches().size(), at[0], at[1], at[2],
                    String.format(java.util.Locale.ROOT, "%.2f", (System.nanoTime() - started) / 1e6));
        }
        shown = traced;
    }

    /** The cell leaves: now, or once a broken heart's light has drained out of it. */
    private static void go(VeinTrace.Cell cell, double now) {
        double gone = now;
        for (int side = 0; side < 4; side++) {
            for (int h = 0; h < cell.nodes.size(); h++) {
                double[] d = (cell.hearts[side] >> h & 1) != 0 ? dying.get(key(cell.nodes.get(h))) : null;
                if (d != null) {
                    gone = Math.max(gone, d[0] + DRAIN_TICKS);
                }
            }
        }
        cell.gone = gone;
        leaving.add(cell);
    }

    private static long key(int[] node) {
        return VeinTrace.key(node[0], node[1], node[2]);
    }

    /** The longest way along the vein of the heart at {@code node} now (blocks). */
    private static double length(BlockPos node) {
        double most = 0;
        for (VeinTrace.Cell c : shown.values()) {
            for (int h = 0; h < c.nodes.size(); h++) {
                int[] n = c.nodes.get(h);
                if (n[0] == node.getX() && n[1] == node.getY() && n[2] == node.getZ() && c.s[h] > most) {
                    most = c.s[h];
                }
            }
        }
        return most;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || mc.level == null
                || mc.player == null || shown.isEmpty() && leaving.isEmpty() || !on()) {
            return;
        }
        long started = System.nanoTime();
        TremorHollowStatePayload state = ClientHollow.state();
        int period = state == null ? 0 : state.beatTicks();
        double now = mc.level.getGameTime() + event.getPartialTick();
        double tail = Math.min(HollowPulseFloor.TAIL_MOST, HollowPulseFloor.TAIL_SHARE * HollowPaths.SPEED
                * Math.max(period, 10) / 20.0);
        boolean out = tremor.hollow.HollowCommands.veinFlowsOut();
        Map<Long, double[]> fronts = fronts(now, period, out);
        TextureAtlas atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite dim = atlas.getSprite(DIM), bright = atlas.getSprite(LIT);
        Vec3 cam = event.getCamera().getPosition();
        Frustum frustum = event.getFrustum();
        HollowField field = HollowGround.lastFrame();
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        double restSq = Math.pow(fogEnd + 1, 2);
        double litSq = Math.pow(fogEnd * HollowPulseFloor.LIGHT_REACH * 0.92 + 0.9, 2);
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.last().pose().set(event.getPoseStack().last().pose());
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer buffer = buffers.getBuffer(RenderType.solid());
        litQuads.clear();
        int drawn = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        PathMap.Cells blocks = HollowPaths.cells();
        List<VeinTrace.Cell> all = new ArrayList<>(shown.values());
        all.addAll(leaving);
        // Nearest first: when the frame's texels run out, the far ones go.
        all.sort(java.util.Comparator.comparingDouble(c -> sq(c, cam)));
        int texels = 0, made = 0;
        for (VeinTrace.Cell c : all) {
            double sq = sq(c, cam);
            if (texels > BUDGET || blocks == null && c.drawing == null) {
                break;
            }
            if (sq > Math.max(restSq, litSq) || !frustum.isVisible(new AABB(c.x - SIGHT_MARGIN, c.y - 1 - SIGHT_MARGIN,
                    c.z - SIGHT_MARGIN, c.x + 1 + SIGHT_MARGIN, c.y + 1 + SIGHT_MARGIN, c.z + 1 + SIGHT_MARGIN))) {
                continue;
            }
            if (c.drawing == null) {
                if (made++ >= NEW_DRAWINGS) {
                    continue; // worked out in the next frames: never a hitch when much of the vein comes near at once
                }
                c.drawing = VeinTrace.draw(c, blocks);
            }
            drawn++;
            int packed = LevelRenderer.getLightColor(mc.level, pos.set(c.x, c.y, c.z));
            int light = LightTexture.pack(Math.max(LightTexture.block(packed), LIGHT_FLOOR), LightTexture.sky(packed));
            double[][] cellFronts = new double[c.nodes.size()][];
            double[][] cellDying = new double[c.nodes.size()][];
            for (int h = 0; h < c.nodes.size(); h++) {
                cellFronts[h] = fronts.get(key(c.nodes.get(h)));
                cellDying[h] = dying.get(key(c.nodes.get(h)));
            }
            VeinTrace.Drawing d = c.drawing;
            for (int f = 0; 4 * f < d.faces.length; f++) {
                boolean any = false, anyLit = false;
                for (int i = 0; i < d.count; i++) {
                    if (d.face[i] != f) {
                        continue;
                    }
                    float n = d.n[i];
                    double late = (n * 7919) % 1 * FADE_TICKS; // when this texel comes and goes
                    if (now - c.born < late || !Double.isNaN(c.gone) && now - c.gone >= late) {
                        continue;
                    }
                    if (d.strand[i] >= THIN_STRANDS && sq > THIN_SQ) {
                        continue; // far off only the first strands: the plexus thins with distance
                    }
                    texels++;
                    int side = d.side[i];
                    int level = sq > litSq ? 0 : level(c, side, d.along[i], d.lag[i], n, now, tail, out, cellFronts,
                            cellDying);
                    if (level > 0) {
                        lit[LIT_SHADE[level - 1]][d.v[i]] |= 1 << d.u[i];
                        anyLit = true;
                    } else if (sq <= restSq) {
                        boolean twig = (c.twigs >> side & 1) != 0;
                        int shade = twig ? (n < 0.5 ? 0 : 1) : n < 0.12 ? 0 : n < 0.56 ? 1 : n < 0.93 ? 2 : 3;
                        rest[shade][d.v[i]] |= 1 << d.u[i];
                        any = true;
                    }
                }
                int bx = d.faces[4 * f], by = d.faces[4 * f + 1], bz = d.faces[4 * f + 2], dir = d.faces[4 * f + 3];
                if (any) {
                    for (int s = 0; s < 4; s++) {
                        int count = SwallowBlots.rects(rest[s], 0, rects);
                        emit(buffer, dim, s, light, cam, field, bx, by, bz, dir, rects, count);
                    }
                }
                if (anyLit) {
                    for (int s = 0; s < 4; s++) {
                        int count = SwallowBlots.rects(lit[s], 0, rects);
                        for (int k = 0; k < count; k++) {
                            litQuads.add(bx);
                            litQuads.add(by);
                            litQuads.add(bz);
                            litQuads.add(dir);
                            litQuads.add(s);
                            for (int j = 0; j < 4; j++) {
                                litQuads.add(rects[4 * k + j]);
                            }
                        }
                    }
                }
            }
        }
        buffers.endBatch(RenderType.solid());
        if (!litQuads.isEmpty()) {
            // The heart's light shows through the black fog further than the ground does.
            RenderSystem.setShaderFogStart(fogStart * HollowPulseFloor.LIGHT_REACH);
            RenderSystem.setShaderFogEnd(fogEnd * HollowPulseFloor.LIGHT_REACH);
            buffer = buffers.getBuffer(RenderType.solid());
            int[] one = new int[4];
            for (int q = 0; q < litQuads.size(); q += 9) {
                for (int j = 0; j < 4; j++) {
                    one[j] = litQuads.getInt(q + 5 + j);
                }
                emit(buffer, bright, litQuads.getInt(q + 4), LightTexture.FULL_BRIGHT, cam, field, litQuads.getInt(q),
                        litQuads.getInt(q + 1), litQuads.getInt(q + 2), litQuads.getInt(q + 3), one, 1);
            }
            buffers.endBatch(RenderType.solid());
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
        }
        view.popPose();
        RenderSystem.applyModelViewMatrix();
        long spent = System.nanoTime() - started;
        frameNanos += spent;
        frameMost = Math.max(frameMost, spent);
        cellsDrawn += drawn;
        texelsDrawn += texels;
        if (++frameCount % LOG_FRAMES == 0) {
            Tremor.LOGGER.info("Hollow vein: {} ms a frame on average, {} ms at most, {} cells drawn of {} ({} "
                            + "leaving), {} texels a frame, flow {}, at {}", ms(frameNanos / LOG_FRAMES), ms(frameMost),
                    cellsDrawn / LOG_FRAMES, shown.size(), leaving.size(), texelsDrawn / LOG_FRAMES, out ? "out" : "in",
                    mc.player.blockPosition().toShortString());
            frameNanos = 0;
            frameMost = 0;
            cellsDrawn = 0;
            texelsDrawn = 0;
        }
    }

    private static String ms(long nanos) {
        return String.format(java.util.Locale.ROOT, "%.3f", nanos / 1e6);
    }

    /**
     * Where each living heart's bands are along its vein now (blocks from the heart), by {@link VeinTrace#key}: toward
     * the heart, the band arriving at it on each of its beats (from its last beat, a beat every {@code period}); out,
     * the band each remembered beat sent out.
     */
    private static Map<Long, double[]> fronts(double now, int period, boolean out) {
        Map<Long, double[]> fronts = new HashMap<>();
        if (period <= 0) {
            return fronts;
        }
        Map<Long, List<Double>> lists = new HashMap<>();
        Map<Long, Double> last = new HashMap<>();
        for (HollowPulse.Beat beat : HollowPulse.pulses()) {
            long key = VeinTrace.key(beat.node().getX(), beat.node().getY(), beat.node().getZ());
            if (out) {
                double age = (now - beat.time()) / 20.0;
                if (age >= 0 && age < HollowPaths.DURATION) {
                    lists.computeIfAbsent(key, k -> new ArrayList<>()).add(HollowPaths.SPEED * age);
                }
            } else {
                last.put(key, (double) beat.time());
            }
        }
        for (Map.Entry<Long, Double> e : last.entrySet()) {
            List<Double> list = new ArrayList<>();
            for (int k = 0; ; k++) {
                double f = HollowPaths.SPEED * (e.getValue() + (double) k * period - now) / 20.0;
                if (f > FARTHEST) {
                    break;
                }
                list.add(f);
            }
            lists.put(e.getKey(), list);
        }
        for (Map.Entry<Long, List<Double>> e : lists.entrySet()) {
            fronts.put(e.getKey(), e.getValue().stream().mapToDouble(Double::doubleValue).toArray());
        }
        return fronts;
    }

    /** The lit level (0 unlit, else 1..6 as {@link PulseShade} gives) of a texel of the cell's vein now. */
    private static int level(VeinTrace.Cell c, int side, float along, float lag, float n, double now, double tail,
                             boolean out, double[][] fronts, double[][] dying) {
        int mask = c.hearts[side], best = 0;
        for (int h = 0; mask >> h != 0; h++) {
            if ((mask >> h & 1) == 0) {
                continue;
            }
            double e = c.edge[side][h], s = Double.isNaN(c.s[h]) ? e : e + (c.s[h] - e) * along;
            if (Double.isNaN(s)) {
                continue;
            }
            s += lag; // each strand a little out of step with the others
            if (dying[h] != null) {
                // Broken: the light drains out of the vein into it, the lit stretch shrinking toward it.
                double front = dying[h][1] * (1 - (now - dying[h][0]) / DRAIN_TICKS);
                if (s < front) {
                    best = Math.max(best, PulseShade.shade(Math.min(0.99, (front - s) / (2 * tail)), n, 1, false));
                }
                continue;
            }
            if (fronts[h] == null) {
                continue;
            }
            for (double f : fronts[h]) {
                double t = (out ? f - s : s - f) / tail;
                if (t >= 0 && t < 1) {
                    best = Math.max(best, PulseShade.shade(t, n, 1, false));
                }
            }
        }
        return best;
    }

    /** Draws {@code count} rectangles of {@code rects} on face {@code dir} of the block, in one shade of the sprite. */
    private static void emit(VertexConsumer out, TextureAtlasSprite sprite, int shade, int light, Vec3 cam,
                             HollowField field, int bx, int by, int bz, int dir, int[] rects, int count) {
        if (count == 0) {
            return;
        }
        int[] o = SwallowBlots.ORIGIN[dir], a = SwallowBlots.AXIS_U[dir], b = SwallowBlots.AXIS_V[dir];
        net.minecraft.core.Direction d = net.minecraft.core.Direction.from3DDataValue(dir);
        float ox = (float) (bx - cam.x), oy = (float) (by - cam.y), oz = (float) (bz - cam.z);
        double h = field == null ? 0 : field.at(bx + 0.5, by + 0.5, bz + 0.5);
        float lift = (float) h + LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / LIFT_DISTANCE);
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        float cu = sprite.getU(SHADES[shade][0]), cv = sprite.getV(SHADES[shade][1]);
        for (int k = 0; k < count; k++) {
            int u0 = rects[4 * k], r0 = rects[4 * k + 1], u1 = rects[4 * k + 2], r1 = rects[4 * k + 3];
            for (int j = 0; j < 4; j++) {
                float ca = (j == 1 || j == 2 ? u1 : u0) / 16f, cb = (j >= 2 ? r1 : r0) / 16f;
                float px = o[0] + a[0] * ca + b[0] * cb + nx * lift, py = o[1] + a[1] * ca + b[1] * cb + ny * lift;
                float pz = o[2] + a[2] * ca + b[2] * cb + nz * lift;
                put(out, px + ox, py + oy, pz + oz, 0xFFFFFFFF, cu, cv, OverlayTexture.NO_OVERLAY, light, nx, ny,
                        nz);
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
