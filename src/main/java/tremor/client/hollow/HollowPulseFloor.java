package tremor.client.hollow;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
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
import java.util.List;

/**
 * The beat's light painted on the ground of the hollow: as a beat runs out along the ways from the heart that made it
 * ({@link HollowPaths}, {@link PathMap}), the floor's own texels, and the lowest texels of the walls beside it, light
 * in the heart's red, brightest at the front and fewer and darker along a tail of a few blocks behind it, so one still
 * frame shows which way the band runs. Hard pixels on the 16-texel grid of the faces, drawn with the heart node's own
 * texture as runs of texels just off the real faces (as the belly's stain is, {@link SwallowBlots#rects}), at full
 * brightness: it is the heart's light. Which texels light is ragged: each texel has its own threshold, and the tail
 * passes it at its own time, so the light soaks along the floor and dies out of it texel by texel. The faces move
 * with the hollow's ground ({@link HollowGround#lastFrame}). Off with {@code hollowSigns} off. Render thread only.
 */
public final class HollowPulseFloor {
    private static final ResourceLocation HEART = new ResourceLocation(Tremor.MODID, "block/heart_node");
    /** The tail of a band (blocks behind its front), at most, and as a share of the way between two beats of a heart. */
    static final double TAIL_MOST = 3.5, TAIL_SHARE = 0.55;
    /** The front is ragged by this much (blocks), either way, texel by texel. */
    static final double LEAD = 0.3;
    /** A wall beside the floor lights at most this many texels up its foot, and fewer farther along the tail. */
    static final int WALL_ROWS = 5;
    /**
     * The colours of a band, darkest first, two to each of its tail, middle and head: the heart's core texel (its
     * texture's brightest, which throbs with the heart's own animation) taken down to the reds of the heart's texture
     * (176 40 52, 140 30 40, 110 22 30 and so on, as shares of the core's 217 104 91), red, green, blue.
     */
    private static final float[][] COLOURS = {{0.42f, 0.17f, 0.27f}, {0.51f, 0.21f, 0.33f}, {0.65f, 0.29f, 0.44f},
            {0.81f, 0.38f, 0.57f}, {0.9f, 0.75f, 0.8f}, {1f, 1f, 1f}};
    /** The core texel of the heart's texture (its brightest through the whole animation), u and v of 16. */
    private static final float CORE_U = 7.5f / 16, CORE_V = 8.5f / 16;
    /** {@link #COLOURS} packed, alpha red green blue. */
    private static final int[] ARGB = new int[COLOURS.length];

    static {
        for (int i = 0; i < COLOURS.length; i++) {
            float[] c = COLOURS[i];
            ARGB[i] = 0xFF000000 | Math.round(255 * c[0]) << 16 | Math.round(255 * c[1]) << 8 | Math.round(255 * c[2]);
        }
    }
    /** How far a run lies out of its face (blocks), more far off. */
    private static final float LIFT = 0.002f, LIFT_DISTANCE = 16;
    /** The floor cells near the player are looked for again this often (ticks) or when the player moves a block. */
    private static final int RESCAN_TICKS = 10;
    /** Floor cells are looked for this far below the feet and above them (blocks). */
    private static final int DOWN = 3, UP = 2;
    /** A floor cell is painted only when its box grown by this much (blocks) is in sight. */
    private static final double SIGHT_MARGIN = 1.5;
    /**
     * The heart's light is seen this many times as far through the black fog as the unlit ground is (a light in the
     * dark shows itself beyond what it lights): the band is drawn under a fog this much thinner.
     */
    static final float LIGHT_REACH = 1.3f;

    /** Open cells over a floor near the player, packed, with a mask of the horizontal sides walled (bit by 2D index). */
    private static final LongArrayList cells = new LongArrayList();
    private static final IntArrayList walls = new IntArrayList();
    private static ClientLevel owner;
    private static BlockPos scannedAt;
    private static int scanAge, scannedRadius;

    private static final int[][] rows = new int[COLOURS.length][16];
    private static final int[] rects = new int[4 * 256];
    private static final byte[] lit = new byte[256];
    /** The fixed numbers of the faces seen lately ({@link #face}), by {@link #key}. */
    private static Long2ObjectOpenHashMap<Face> faces = new Long2ObjectOpenHashMap<>();
    /** Past this many faces kept, only those of the floor cells near the player now are kept. */
    private static final int FACES_KEPT = 8192;
    /**
     * New faces worked out at most this many a frame: the rest wait for the next frames (a face a few frames late,
     * never a hitch when much new floor comes near at once). Those near the player are worked out ahead, with what
     * is left of this in each frame, so that a band rarely meets a face not ready.
     */
    private static final int NEW_FACES = 24;
    /** New faces left to work out this frame; the next floor cell to work out ahead. */
    private static int budget, warmAt;
    /** Numbers kept per texel of a face: offsets along x and z, the front's raggedness, threshold, wall rows, odd. */
    private static final int STRIDE = 6;
    private static long frameNanos, frameCount, frameMost, emitNanos, newNanos, newFaces;
    private static final int LOG_FRAMES = 300;

    /**
     * The fixed numbers of a face ({@link #face}), {@link #STRIDE} a texel, and its texels (those a band may light:
     * a wall's lowest {@link #WALL_ROWS} rows) by their thresholds, the most easily lit first.
     */
    private record Face(float[] numbers, short[] order) {
    }

    /** A beat whose band may be in sight this frame. */
    private record Band(PathMap map, double front, double strength) {
    }

    private HollowPulseFloor() {
    }

    /** Looks for the floor near the player now and then. */
    public static void onClientTick(TickEvent.ClientTickEvent tick) {
        if (tick.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        LocalPlayer player = mc.player;
        if (level != owner || player == null || !HollowPaths.ready() || !on()) {
            owner = level;
            cells.clear();
            walls.clear();
            faces.clear();
            scannedAt = null;
            warmAt = 0;
            return;
        }
        BlockPos feet = player.blockPosition();
        // As far as the light is seen now, or, once the eyes begin to open, as far as it will be seen with them open.
        double fog = HollowSight.open() > 0.02 ? Math.max(HollowFog.far(), HollowFog.widest()) : HollowFog.far();
        int r = (int) Math.ceil(fog * LIGHT_REACH) + 1;
        if (feet.equals(scannedAt) && ++scanAge < RESCAN_TICKS && r <= scannedRadius) {
            return;
        }
        scannedAt = feet;
        scanAge = 0;
        scannedRadius = r;
        cells.clear();
        walls.clear();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r) {
                    continue;
                }
                int x = feet.getX() + dx, z = feet.getZ() + dz;
                for (int y = feet.getY() + UP; y >= feet.getY() - DOWN; y--) {
                    if (!open(level, pos.set(x, y, z)) || open(level, pos.set(x, y - 1, z))
                            || !level.getBlockState(pos).isFaceSturdy(level, pos, Direction.UP)) {
                        continue;
                    }
                    int mask = 0;
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        pos.set(x + d.getStepX(), y, z + d.getStepZ());
                        if (level.getBlockState(pos).isSolidRender(level, pos)) {
                            mask |= 1 << d.get2DDataValue();
                        }
                    }
                    cells.add(BlockPos.asLong(x, y, z));
                    walls.add(mask);
                }
            }
        }
        warmAt = 0;
        if (faces.size() > FACES_KEPT) {
            Long2ObjectOpenHashMap<Face> kept = new Long2ObjectOpenHashMap<>();
            for (int i = 0, n = cells.size(); i < n; i++) {
                long cell = cells.getLong(i);
                int x = BlockPos.getX(cell), y = BlockPos.getY(cell), z = BlockPos.getZ(cell), mask = walls.getInt(i);
                for (int f = 0; f < 5; f++) {
                    Direction d = f == 0 ? Direction.DOWN : Direction.from2DDataValue(f - 1);
                    if (f == 0 || (mask >> d.get2DDataValue() & 1) != 0) {
                        long key = key(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ(), d.getOpposite());
                        Face face = faces.get(key);
                        if (face != null) {
                            kept.put(key, face);
                        }
                    }
                }
            }
            faces = kept;
        }
    }

    /** The key of face {@code d} of the block at {@code bx, by, bz} in {@link #faces}. */
    private static long key(int bx, int by, int bz, Direction d) {
        return BlockPos.asLong(bx, by, bz) ^ (long) d.ordinal() << 61;
    }

    /** Works out ahead the faces of the floor cells near the player, with what is left of this frame's budget. */
    private static void warm() {
        for (int n = cells.size(); budget > 0 && warmAt < n; warmAt++) {
            long cell = cells.getLong(warmAt);
            int x = BlockPos.getX(cell), y = BlockPos.getY(cell), z = BlockPos.getZ(cell), mask = walls.getInt(warmAt);
            if (face(x, y - 1, z, Direction.UP, x, z) == null) {
                return; // the budget ran out on this cell: the next frame starts on it again
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if ((mask >> d.get2DDataValue() & 1) != 0
                        && face(x + d.getStepX(), y, z + d.getStepZ(), d.getOpposite(), x, z) == null) {
                    return;
                }
            }
        }
    }

    private static boolean open(ClientLevel level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || cells.isEmpty()
                || mc.level == null || mc.player == null || !HollowPaths.on() || !on()) {
            return;
        }
        TremorHollowStatePayload state = ClientHollow.state();
        if (state == null || state.beatTicks() <= 0) {
            return;
        }
        long started = System.nanoTime();
        budget = NEW_FACES;
        double now = mc.level.getGameTime() + event.getPartialTick();
        List<Band> bands = bands(state, now, mc.player.position());
        if (bands.isEmpty()) {
            warm();
            long spent = System.nanoTime() - started;
            frameNanos += spent;
            frameMost = Math.max(frameMost, spent);
            return;
        }
        // Each heart beats once in beatTicks: its bands that far apart along its ways, the tail a share of that.
        double tail = Math.min(TAIL_MOST, TAIL_SHARE * HollowPaths.SPEED * state.beatTicks() / 20.0);
        TextureAtlasSprite sprite = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(HEART);
        Vec3 cam = event.getCamera().getPosition();
        Frustum frustum = event.getFrustum();
        HollowField field = HollowGround.lastFrame();
        // The light shows through the fog further than the ground does; nothing beyond where it shows is painted.
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(fogStart * LIGHT_REACH);
        RenderSystem.setShaderFogEnd(fogEnd * LIGHT_REACH);
        // Past nine tenths of the way to its end the fog is all but black (a smoothstep): nothing there is painted.
        double shown = fogEnd * LIGHT_REACH * 0.92 + 0.9, shownSq = shown * shown;
        PoseStack view = RenderSystem.getModelViewStack();
        // The view's turn done by the shader, not vertex by vertex here.
        view.pushPose();
        view.last().pose().set(event.getPoseStack().last().pose());
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        for (int i = 0, n = cells.size(); i < n; i++) {
            long cell = cells.getLong(i);
            int x = BlockPos.getX(cell), y = BlockPos.getY(cell), z = BlockPos.getZ(cell);
            int mask = walls.getInt(i);
            double cx = x + 0.5 - cam.x, cy = y + 0.5 - cam.y, cz = z + 0.5 - cam.z;
            if (cx * cx + cy * cy + cz * cz > shownSq) {
                continue; // black: the fog ends before it
            }
            // Out of sight: the cell holds its floor and the feet of its walls, the ground moves them less than this.
            if (!frustum.isVisible(new AABB(x - SIGHT_MARGIN, y - SIGHT_MARGIN, z - SIGHT_MARGIN, x + 1 + SIGHT_MARGIN,
                    y + 1 + SIGHT_MARGIN, z + 1 + SIGHT_MARGIN)) || !near(bands, tail, x, y, z)) {
                continue;
            }
            // The floor: the top face of the block under the open cell.
            if (paint(bands, tail, x, y, z, mask, x, y - 1, z, Direction.UP)) {
                long e0 = System.nanoTime();
                emit(out, sprite, cam, field, x, y - 1, z, Direction.UP);
                emitNanos += System.nanoTime() - e0;
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if ((mask >> d.get2DDataValue() & 1) != 0
                        && paint(bands, tail, x, y, z, mask, x + d.getStepX(), y, z + d.getStepZ(), d.getOpposite())) {
                    long e0 = System.nanoTime();
                    emit(out, sprite, cam, field, x + d.getStepX(), y, z + d.getStepZ(), d.getOpposite());
                    emitNanos += System.nanoTime() - e0;
                }
            }
        }
        buffers.endBatch(RenderType.solid());
        RenderSystem.setShaderFogStart(fogStart);
        RenderSystem.setShaderFogEnd(fogEnd);
        view.popPose();
        warm();
        RenderSystem.applyModelViewMatrix();
        long spent = System.nanoTime() - started;
        frameNanos += spent;
        frameMost = Math.max(frameMost, spent);
        if (++frameCount % LOG_FRAMES == 0) {
            Tremor.LOGGER.info("Hollow pulse floor: {} ms a frame on average, {} ms at most, emit {} ms, {} new faces"
                            + " ({} ms a frame), {} floor cells, {} hearts, at {}",
                    ms(frameNanos / LOG_FRAMES), ms(frameMost), ms(emitNanos / LOG_FRAMES), newFaces,
                    ms(newNanos / LOG_FRAMES), cells.size(), state.nodes().size(),
                    mc.player.blockPosition().toShortString());
            frameNanos = 0;
            frameMost = 0;
            emitNanos = 0;
            newNanos = 0;
            newFaces = 0;
        }
    }

    /** Whether the light is painted (the client config {@code hollowPulsePaint}, off by default: the owner's choice). */
    static boolean on() {
        return tremor.config.TremorConfig.CLIENT.hollowPulsePaint.get();
    }

    private static String ms(long nanos) {
        return String.format(java.util.Locale.ROOT, "%.3f", nanos / 1e6);
    }

    /** The beats whose bands may be within sight of the player now. */
    private static List<Band> bands(TremorHollowStatePayload state, double now, Vec3 player) {
        List<Band> bands = new ArrayList<>();
        double sight = HollowFog.far() * LIGHT_REACH + TAIL_MOST + 2;
        for (HollowPulse.Beat beat : HollowPulse.pulses()) {
            double age = (now - beat.time()) / 20.0;
            PathMap map = HollowPaths.map(beat.node());
            if (age < 0 || age >= HollowPaths.DURATION || map == null) {
                continue;
            }
            double front = HollowPaths.SPEED * age;
            double here = map.at(player.x, player.y + 0.5, player.z);
            if (Double.isNaN(here) || Math.abs(front - here) > sight) {
                continue;
            }
            // Weaker far out along the ways, as the ring is; the light comes in over its first block too.
            double strength = (1 - 0.6 * age / HollowPaths.DURATION) * Math.min(1, front);
            bands.add(new Band(map, front, strength));
        }
        return bands;
    }

    /** Whether a band runs over the open cell at {@code x, y, z} now. */
    private static boolean near(List<Band> bands, double tail, int x, int y, int z) {
        for (Band band : bands) {
            double here = band.map.at(x + 0.5, y + 0.5, z + 0.5);
            if (here <= band.front + 1.5 && here >= band.front - tail - 1.5) {
                return true;
            }
        }
        return false;
    }

    /**
     * Marks in {@link #rows} the lit texels of face {@code d} of the block at {@code bx, by, bz} beside the open cell
     * {@code x, y, z} (a wall's lowest {@link #WALL_ROWS} rows only); whether any.
     */
    private static boolean paint(List<Band> bands, double tail, int x, int y, int z, int mask, int bx, int by, int bz,
                                 Direction d) {
        java.util.Arrays.fill(lit, (byte) 0);
        boolean any = false;
        boolean floor = d == Direction.UP;
        for (Band band : bands) {
            double here = band.map.at(x + 0.5, y + 0.5, z + 0.5);
            if (Double.isNaN(here) || here > band.front + 1.5 || here < band.front - tail - 1.5) {
                continue;
            }
            // How the distance grows across the cell, by its open neighbours.
            double gx = slope(band.map, x, y, z, mask, Direction.EAST, Direction.WEST, here);
            double gz = slope(band.map, x, y, z, mask, Direction.SOUTH, Direction.NORTH, here);
            double lo = band.front - tail, hi = band.front;
            // A texel's offsets from the cell's middle are at most half a block: none of this face within reach?
            double spread = 0.5 * (Math.abs(gx) + Math.abs(gz)) + 1e-6;
            if (here - spread >= hi + LEAD || here + spread <= lo - LEAD) {
                continue;
            }
            Face face = face(bx, by, bz, d, x, z);
            if (face == null) {
                continue; // not worked out yet: painted from a frame or two later
            }
            float[] noise = face.numbers;
            // No texel of the face is less far along the tail than this, and the threshold only grows along it.
            double cut = PulseShade.threshold(Math.max(0, (band.front - here - spread - LEAD) / tail - 1e-9), !floor);
            for (short k : face.order) {
                int v = k >> 4, q = STRIDE * k;
                if (noise[q + 3] * band.strength < cut) {
                    break; // the rest have higher thresholds: none of them lights
                }
                double along = here + gx * noise[q] + gz * noise[q + 1];
                if (!(along > lo - LEAD && along < hi + LEAD)) {
                    continue;
                }
                double t = (band.front - along + noise[q + 2]) / tail;
                if (!(t >= 0 && t < 1)) {
                    continue;
                }
                if (!floor && v >= noise[q + 4] * (1 - 0.6 * t)) {
                    continue; // a wall only a ragged few texels up its foot, and lower along the tail
                }
                int level = PulseShade.shade(t, noise[q + 3], band.strength, !floor, noise[q + 5] != 0);
                if (level > lit[k]) {
                    lit[k] = (byte) level;
                    any = true;
                }
            }
        }
        if (!any) {
            return false;
        }
        for (int[] r : rows) {
            java.util.Arrays.fill(r, 0);
        }
        for (int k = 0; k < 256; k++) {
            if (lit[k] > 0) {
                rows[lit[k] - 1][k >> 4] |= 1 << (k & 15);
            }
        }
        return true;
    }

    /**
     * The fixed numbers of each texel of face {@code d} of the block at {@code bx, by, bz} beside the open cell at
     * {@code x, z}, six a texel: its offset from the cell's middle along x and z, how far the front is ragged there,
     * its threshold, how far up a wall it may light, and which of a shade's pair it takes; worked out once per face
     * and kept, at most {@link #budget} new ones a frame: null when the budget is spent.
     */
    private static Face face(int bx, int by, int bz, Direction d, int x, int z) {
        long key = key(bx, by, bz, d);
        Face face = faces.get(key);
        if (face != null || budget <= 0) {
            return face;
        }
        budget--;
        long n0 = System.nanoTime();
        int f = d.ordinal();
        float[] kept = new float[STRIDE * 256];
        int[] o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        for (int v = 0; v < 16; v++) {
            for (int u = 0; u < 16; u++) {
                double px = bx + o[0] + a[0] * (u + 0.5) / 16 + b[0] * (v + 0.5) / 16;
                double py = by + o[1] + a[1] * (u + 0.5) / 16 + b[1] * (v + 0.5) / 16;
                double pz = bz + o[2] + a[2] * (u + 0.5) / 16 + b[2] * (v + 0.5) / 16;
                int tx = Mth.floor(px * 16), ty = Mth.floor(py * 16), tz = Mth.floor(pz * 16);
                int q = STRIDE * (v * 16 + u);
                kept[q] = (float) (Mth.clamp(px - x, 0, 1) - 0.5);
                kept[q + 1] = (float) (Mth.clamp(pz - z, 0, 1) - 0.5);
                kept[q + 2] = (float) ((PulseShade.hash(tx, ty, tz, 3) - 0.5) * 2 * LEAD);
                kept[q + 3] = (float) PulseShade.hash(tx, ty, tz, 1);
                kept[q + 4] = (float) (2 + 3 * PulseShade.hash(tx, 0, tz, 7));
                kept[q + 5] = PulseShade.odd(kept[q + 3]) ? 1 : 0;
            }
        }
        // By number, the highest (the most easily lit) first: its bits sort as it does, the texel in the low byte.
        int count = d == Direction.UP ? 256 : 16 * WALL_ROWS;
        long[] keys = new long[count];
        for (int k = 0; k < count; k++) {
            keys[k] = (long) Float.floatToIntBits(kept[STRIDE * k + 3]) << 8 | k;
        }
        java.util.Arrays.sort(keys);
        short[] order = new short[count];
        for (int i = 0; i < count; i++) {
            order[i] = (short) (keys[count - 1 - i] & 255);
        }
        face = new Face(kept, order);
        faces.put(key, face);
        newNanos += System.nanoTime() - n0;
        newFaces++;
        return face;
    }

    /** Blocks of distance gained a block toward {@code plus}, by the open neighbours on both sides (0 if none). */
    private static double slope(PathMap map, int x, int y, int z, int mask, Direction plus, Direction minus,
                                double here) {
        boolean p = (mask >> plus.get2DDataValue() & 1) == 0, q = (mask >> minus.get2DDataValue() & 1) == 0;
        double dp = p ? map.at(x + plus.getStepX() + 0.5, y + 0.5, z + plus.getStepZ() + 0.5) : Double.NaN;
        double dq = q ? map.at(x + minus.getStepX() + 0.5, y + 0.5, z + minus.getStepZ() + 0.5) : Double.NaN;
        // Open but out of the way (a cell the walk came to from elsewhere) says nothing of this passage.
        if (!Double.isNaN(dp) && Math.abs(dp - here) > 1.5) {
            dp = Double.NaN;
        }
        if (!Double.isNaN(dq) && Math.abs(dq - here) > 1.5) {
            dq = Double.NaN;
        }
        if (!Double.isNaN(dp) && !Double.isNaN(dq)) {
            return (dp - dq) / 2;
        }
        return !Double.isNaN(dp) ? dp - here : !Double.isNaN(dq) ? here - dq : 0;
    }

    /** Draws the texels marked in {@link #rows}, each shade with its share of the heart's texture. */
    private static void emit(VertexConsumer out, TextureAtlasSprite sprite, Vec3 cam, HollowField field,
                             int bx, int by, int bz, Direction d) {
        int f = d.ordinal();
        int[] o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        float ox = (float) (bx - cam.x), oy = (float) (by - cam.y), oz = (float) (bz - cam.z);
        // With the ground: the block's copy is drawn moved along its normal by the ground's height at its middle.
        double h = field == null ? 0 : field.at(bx + 0.5, by + 0.5, bz + 0.5);
        float lift = (float) h + LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / LIFT_DISTANCE);
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        float cu = sprite.getU(CORE_U * 16), cv = sprite.getV(CORE_V * 16);
        for (int level = 0; level < COLOURS.length; level++) {
            int colour = ARGB[level];
            int count = SwallowBlots.rects(rows[level], 0, rects);
            for (int k = 0; k < count; k++) {
                int u0 = rects[4 * k], r0 = rects[4 * k + 1], u1 = rects[4 * k + 2], r1 = rects[4 * k + 3];
                for (int j = 0; j < 4; j++) {
                    float ca = (j == 1 || j == 2 ? u1 : u0) / 16f, cb = (j >= 2 ? r1 : r0) / 16f;
                    float px = o[0] + a[0] * ca + b[0] * cb + nx * lift, py = o[1] + a[1] * ca + b[1] * cb + ny * lift;
                    float pz = o[2] + a[2] * ca + b[2] * cb + nz * lift;
                    // The whole vertex in one call: the block buffer's fast way.
                    put(out, px + ox, py + oy, pz + oz, colour, cu, cv, OverlayTexture.NO_OVERLAY,
                            LightTexture.FULL_BRIGHT, nx, ny, nz);
                }
            }
        }
    }

    /**
     * How much of the heart's light lies at {@code x, y, z} now, 0..1: the share a band's head would have there (for
     * what floats in the air over it, such as the draught's motes, to catch).
     */
    static double glow(double x, double y, double z, double now) {
        TremorHollowStatePayload state = ClientHollow.state();
        if (state == null || state.beatTicks() <= 0 || !on()) {
            return 0; // no light painted, none for the motes to catch
        }
        double tail = Math.min(TAIL_MOST, TAIL_SHARE * HollowPaths.SPEED * state.beatTicks() / 20.0);
        double most = 0;
        for (HollowPulse.Beat beat : HollowPulse.pulses()) {
            PathMap map = HollowPaths.map(beat.node());
            double age = (now - beat.time()) / 20.0;
            if (map == null || age < 0 || age >= HollowPaths.DURATION) {
                continue;
            }
            double t = (HollowPaths.SPEED * age - map.at(x, y, z)) / tail;
            if (t >= 0 && t < 1) {
                most = Math.max(most, (1 - t) * (1 - 0.6 * age / HollowPaths.DURATION));
            }
        }
        return most;
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }
}
