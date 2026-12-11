package tremor.client.lair;

import java.util.LinkedHashMap;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.client.render.DeformationRenderer;
import tremor.client.render.OilRide;
import tremor.core.lair.OilSplash;
import tremor.core.math.SeedMix;
import tremor.core.shape.SwallowBlots;
import tremor.network.TremorSplashPayload;

/**
 * Draws the oil splashes round the living lairs the server tells of ({@link OilSplash}, {@link TremorSplashPayload}):
 * texels of the oil's own texture on the world's pixel grid, just off the top faces of the floor they fall on (the
 * camera's floor: the surface, or a cave's), as the mouth's stain draws them ({@link LairPaint}). Each splash's texels
 * are worked out once and kept; its floor is looked for again every few frames. A splash keeps to its own floor and a
 * step up or down (never up a wall nor down a drop), and leaves out the columns broken clean there. They thin out
 * texel by texel over the last blocks of their reach from the camera, so nothing pops. Where a hill lifts a block they
 * lie on, they lie on its copy, with ragged runs down the sides it bares ({@link OilRide}). Render thread.
 */
public final class OilSplashes {
    private static final ResourceLocation OIL = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/oil_still");
    /** Drawn this far from the camera at most (blocks), thinning out over the last FADE: as the lair's signs. */
    private static final double FAR = 48, FADE = 10;
    private static final float LIFT = 0.0015f, LIFT_DISTANCE = 16, INSET = 1 / 256f;
    /** The floors found are kept this many frames. */
    private static final int GROUND_EVERY = 10;

    /** The lairs told (heart x, z, seed in threes), and the spots broken clean by column (x, z) with their heights. */
    private static long[] lairs = new long[0];
    private static final Long2ObjectOpenHashMap<int[]> CLEANED = new Long2ObjectOpenHashMap<>();
    /** Each splash's texels, by its id (the oldest let go past a few hundred). */
    private static final Map<Long, long[]> TEXELS = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, long[]> eldest) {
            return size() > 400;
        }
    };
    private static final Long2IntOpenHashMap GROUND = new Long2IntOpenHashMap();
    /** This frame's texels on blocks a copy lifts (each block's top face's rows), for the runs down its sides. */
    private static final Long2ObjectOpenHashMap<int[]> RIDING = new Long2ObjectOpenHashMap<>();
    private static int frame, groundFrame;
    /** The splashes and quads drawn last frame, and the time spent (for the frame cost, logged now and then). */
    public static int quads, splashes;
    private static int frames;
    private static long nanos;

    private OilSplashes() {
    }

    public static void accept(TremorSplashPayload payload) {
        Minecraft.getInstance().execute(() -> {
            lairs = payload.lairs();
            CLEANED.clear();
            for (long pos : payload.cleaned()) {
                int x = BlockPos.getX(pos), y = BlockPos.getY(pos), z = BlockPos.getZ(pos);
                long key = column(x, z);
                int[] was = CLEANED.get(key);
                int[] now = was == null ? new int[1] : java.util.Arrays.copyOf(was, was.length + 1);
                now[now.length - 1] = y;
                CLEANED.put(key, now);
            }
            GROUND.clear();
        });
    }

    static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        lairs = new long[0];
        CLEANED.clear();
        TEXELS.clear();
        GROUND.clear();
    }

    private static long column(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || lairs.length == 0 || mc.level == null
                || mc.level.dimension() != Level.OVERWORLD) {
            quads = splashes = 0;
            return;
        }
        long begun = System.nanoTime();
        if (++frame - groundFrame >= GROUND_EVERY) {
            GROUND.clear();
            groundFrame = frame;
        }
        Vec3 cam = event.getCamera().getPosition();
        Vector3f look = event.getCamera().getLookVector();
        TextureAtlasSprite sprite = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(OIL);
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity();
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        Matrix4f m = event.getModelViewMatrix();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int q = 0, n = 0;
        RIDING.clear();
        for (int i = 0; i + 2 < lairs.length; i += 3) {
            double hx = lairs[i] + 0.5, hz = lairs[i + 1] + 0.5;
            if (Math.hypot(hx - cam.x, hz - cam.z) > OilSplash.REACH + FAR + OilSplash.SPAN) {
                continue;
            }
            for (OilSplash.Mark mark : OilSplash.marks(lairs[i + 2], hx, hz, cam.x - FAR - OilSplash.SPAN,
                    cam.z - FAR - OilSplash.SPAN, cam.x + FAR + OilSplash.SPAN, cam.z + FAR + OilSplash.SPAN)) {
                double mx = mark.x() + 1.2 * Math.cos(mark.angle()), mz = mark.z() + 1.2 * Math.sin(mark.angle());
                double near = Math.hypot(mx - cam.x, mz - cam.z);
                if (near > FAR) {
                    continue;
                }
                int floor = ground(mc.level, Mth.floor(mark.x()), Mth.floor(mark.z()), cam, pos);
                if (floor == Integer.MIN_VALUE
                        || (mx - cam.x) * look.x + (floor + 1 - cam.y) * look.y + (mz - cam.z) * look.z < -4) {
                    continue; // behind the camera
                }
                long[] texels = TEXELS.computeIfAbsent(mark.id(), k -> OilSplash.texels(mark));
                n++;
                q += emit(out, m, mc.level, texels, Math.min(1, (FAR - near) / FADE), floor, cam, sprite, pos);
            }
        }
        for (Long2ObjectMap.Entry<int[]> e : RIDING.long2ObjectEntrySet()) {
            long at = e.getLongKey();
            int bx = BlockPos.getX(at), y = BlockPos.getY(at), bz = BlockPos.getZ(at);
            double ox = bx - cam.x, oy = y - cam.y, oz = bz - cam.z;
            float off = LIFT * Math.max(1f, (float) Math.sqrt(ox * ox + oy * oy + oz * oz) / LIFT_DISTANCE);
            q += OilRide.runs(out, m, e.getValue(), 0, bx, y, bz, Direction.UP.ordinal(), OilRide.copy(bx, y, bz), ox, oy,
                    oz, off, 255, sprite, LevelRenderer.getLightColor(mc.level, pos.set(bx, y + 1, bz)));
        }
        // The copies' own depth bias (as the belly's stain): on a copy far off, the lift alone lost to it.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
        quads = q;
        splashes = n;
        nanos += System.nanoTime() - begun;
        if (++frames == 600) { // the frame cost, for the note
            Tremor.LOGGER.debug("Oil splashes: {} in view, {} quads in the last frame; {} ms a frame on the CPU, on average",
                    n, q, String.format(java.util.Locale.ROOT, "%.3f", nanos / 1e6 / frames));
            if (System.getProperty("tremor.autotest") != null) {
                Tremor.LOGGER.info("Oil splashes: {} in view, {} quads in the last frame; {} ms a frame on the CPU, on average",
                        n, q, String.format(java.util.Locale.ROOT, "%.3f", nanos / 1e6 / frames));
            }
            frames = 0;
            nanos = 0;
        }
    }

    /** The texels as runs along z on the top faces of their floor (that of the splash's start, a step up or down); quads. */
    private static int emit(VertexConsumer out, Matrix4f m, ClientLevel level, long[] texels, double fade, int floor,
                            Vec3 cam, TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos) {
        int q = 0; // the texels come row by row (x), each along z
        for (int i = 0; i < texels.length; ) {
            int tx = (int) (texels[i] >> 32), tz = (int) texels[i], end = tz;
            if (!shown(tx, tz, fade)) {
                i++;
                continue;
            }
            int j = i + 1;
            while (j < texels.length && (int) (texels[j] >> 32) == tx && (int) texels[j] == end + 1
                    && Math.floorDiv(end + 1, 16) == Math.floorDiv(tz, 16) && shown(tx, end + 1, fade)) {
                end++;
                j++;
            }
            i = j;
            int bx = Math.floorDiv(tx, 16), bz = Math.floorDiv(tz, 16), y = ground(level, bx, bz, cam, pos);
            if (y == Integer.MIN_VALUE || Math.abs(y - floor) > 1) {
                continue; // only on its own floor and a step up or down
            }
            int[] cleaned = CLEANED.get(column(bx, bz));
            if (cleaned != null && OilSplash.cleaned(y, cleaned)) {
                continue; // its block was broken: gone for good
            }
            pos.set(bx, y + 1, bz);
            int light = LevelRenderer.getLightColor(level, pos);
            DeformationRenderer.Copy copy = OilRide.copy(bx, y, bz);
            if (copy != null) { // kept for the runs down its sides (row along x, bits along z, as the top's grid)
                RIDING.computeIfAbsent(BlockPos.asLong(bx, y, bz), k -> new int[16])[Math.floorMod(tx, 16)]
                        |= (2 << Math.floorMod(end, 16)) - (1 << Math.floorMod(tz, 16));
            }
            quad(out, m, bx - cam.x, y - cam.y, bz - cam.z, Math.floorMod(tz, 16) / 16f, Math.floorMod(tx, 16) / 16f,
                    (Math.floorMod(end, 16) + 1) / 16f, (Math.floorMod(tx, 16) + 1) / 16f, light, sprite, copy);
            q++;
        }
        return q;
    }

    /** A texel shown at {@code fade}: they go one by one, each at its own share. */
    private static boolean shown(int tx, int tz, double fade) {
        return fade >= 1 || OilSplash.unit(SeedMix.of(tx, tz), 7) < fade;
    }

    /**
     * The floor under the camera's level in column {@code bx, bz}: the top of a block solid on top, open air over it,
     * no leaves (none: MIN_VALUE). Kept a few frames.
     */
    private static int ground(ClientLevel level, int bx, int bz, Vec3 cam, BlockPos.MutableBlockPos pos) {
        long key = column(bx, bz);
        if (GROUND.containsKey(key)) {
            return GROUND.get(key);
        }
        int found = Integer.MIN_VALUE, top = Mth.floor(cam.y) + 4;
        for (int y = top; y > top - 40; y--) {
            BlockState state = level.getBlockState(pos.set(bx, y, bz)), over = level.getBlockState(pos.set(bx, y + 1, bz));
            if (over.getCollisionShape(level, pos).isEmpty() && over.getFluidState().isEmpty()
                    && !state.is(BlockTags.LEAVES) && state.isFaceSturdy(level, pos.set(bx, y, bz), Direction.UP)) {
                found = y;
                break;
            }
        }
        GROUND.put(key, found);
        return found;
    }

    /**
     * One rectangle on a top face (as {@link LairPaint}'s quad for the face UP: u along z, v along x), the oil opaque; on
     * the block's {@code copy} if a hill lifts it, moved and grown as the copy is.
     */
    private static void quad(VertexConsumer out, Matrix4f m, double ox, double oy, double oz, float u0, float v0,
                             float u1, float v1, int light, TextureAtlasSprite sprite, DeformationRenderer.Copy copy) {
        int f = Direction.UP.ordinal();
        int[] o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        float grown = OilRide.grown(copy);
        if (copy != null) {
            ox += copy.dx();
            oy += copy.dy();
            oz += copy.dz();
        }
        for (int j = 0; j < 4; j++) {
            float ca = j == 1 || j == 2 ? u1 : u0, cb = j >= 2 ? v1 : v0;
            double lx = o[0] + a[0] * ca + b[0] * cb, ly = o[1] + a[1] * ca + b[1] * cb, lz = o[2] + a[2] * ca + b[2] * cb;
            if (copy != null) {
                lx = 0.5 + (lx - 0.5) * grown;
                ly = 0.5 + (ly - 0.5) * grown;
                lz = 0.5 + (lz - 0.5) * grown;
            }
            double px = ox + lx, py = oy + ly, pz = oz + lz;
            float off = LIFT * Math.max(1f, (float) Math.sqrt(px * px + py * py + pz * pz) / LIFT_DISTANCE);
            out.addVertex(m, (float) px, (float) (py + off), (float) pz).setColor(0xFFFFFFFF)
                    .setUv(sprite.getU(Mth.clamp(ca, INSET, 1 - INSET)), sprite.getV(1 - Mth.clamp(cb, INSET, 1 - INSET)))
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        }
    }
}
