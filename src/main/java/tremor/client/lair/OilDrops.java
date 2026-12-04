package tremor.client.lair;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import tremor.Tremor;
import tremor.core.math.SeedMix;
import tremor.core.shape.SwallowBlots;

/**
 * MOCK ONLY (proto/lairlead, part 2: pictures for the owner to choose from; ships nothing). Small marks of the
 * creature's black oil on the ground within 300 blocks of a lair, each leaning toward its heart (the owner, 2026-12-04:
 * «может типа черные капли мазутные слегка в сторону логова могут быть где либо находится»), in three looks: A a blot
 * with a thin streak drawn out of it toward the lair, B a chain of drops shrinking toward it, C as A with the streak
 * slowly stretching out and easing back. Texels of the oil's own texture on the world's pixel grid just off the top
 * faces of the ground (as the mouth's stain, {@link LairPaint}, draws them); placed by a seeded formula from the lair's
 * place, one at most a cell of {@code FarBeat.mockDrops[5]} blocks, thicker toward the lair; they thin out texel by
 * texel over the last blocks of their reach, so nothing pops. Turned on by {@code /tremor lair drops} (single player:
 * the integrated server's numbers are read straight).
 */
public final class OilDrops {
    private static final ResourceLocation OIL = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/oil_still");
    /** They thin out over the last this many blocks of their reach from the camera (48, or farther for a view from high up). */
    private static final double FADE = 10;
    private static final float LIFT = 0.0015f, LIFT_DISTANCE = 16, INSET = 1 / 256f;
    /** The quads drawn last frame (for the frame cost). */
    public static int quads, marks;
    private static int frames;
    private static long nanos;
    /** The texels of a still mark (looks A and B), by its id: worked out once. */
    private static final Map<Long, long[]> STILL = new HashMap<>();
    private static final Long2IntOpenHashMap GROUND = new Long2IntOpenHashMap();

    private OilDrops() {
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        double[] mock = tremor.lair.FarBeat.mockDrops;
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || mock == null || mc.level == null) {
            quads = marks = 0;
            return;
        }
        long begun = System.nanoTime();
        int look = (int) mock[4], cell = (int) mock[5];
        double far = mock[6];
        long seed = (long) mock[3];
        double hx = mock[0], hz = mock[2];
        double seconds = (mc.level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false)) / 20;
        Vec3 cam = event.getCamera().getPosition();
        TextureAtlasSprite sprite = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(OIL);
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity();
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        Matrix4f m = event.getModelViewMatrix();
        GROUND.clear();
        int q = 0, n = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int c0x = Mth.floor((cam.x - far) / cell), c1x = Mth.floor((cam.x + far) / cell);
        int c0z = Mth.floor((cam.z - far) / cell), c1z = Mth.floor((cam.z + far) / cell);
        for (int cx = c0x; cx <= c1x; cx++) {
            for (int cz = c0z; cz <= c1z; cz++) {
                double[] mark = tremor.lair.FarBeat.mockMark(seed, cell, cx, cz, hx, hz);
                if (mark == null || Math.hypot(mark[0] - cam.x, mark[1] - cam.z) > far) {
                    continue;
                }
                long id = Double.doubleToRawLongBits(mark[3]);
                double x = mark[0], z = mark[1], angle = mark[2], near = Math.hypot(x - cam.x, z - cam.z);
                long[] texels = look == 3 ? raster(id, look, angle, x, z, seconds)
                        : STILL.computeIfAbsent(id * 31 + look, k -> raster(id, look, angle, x, z, 0));
                double fade = Math.min(1, (far - near) / FADE);
                n++;
                q += emit(out, m, mc.level, texels, fade, cam, sprite, pos, ground(mc.level, Mth.floor(x), Mth.floor(z), cam, pos));
            }
        }
        buffers.endBatch(RenderType.solid());
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
        quads = q;
        marks = n;
        nanos += System.nanoTime() - begun;
        if (++frames == 300) { // the frame cost, for the note
            Tremor.LOGGER.info("Oil drops (mock): {} marks, {} quads in the last frame; {} ms a frame on the CPU, on average",
                    n, q, String.format(java.util.Locale.ROOT, "%.3f", nanos / 1e6 / frames));
            frames = 0;
            nanos = 0;
        }
        if (STILL.size() > 4096) {
            STILL.clear();
        }
    }

    /** 0..1 of {@code id}'s {@code k}th draw. */
    private static double unit(long id, long k) {
        return (SeedMix.of(id, k) >>> 11) * 0x1.0p-53;
    }

    /**
     * The mark's texels (world texel x, z packed): discs along the way to the lair, each texel in if within a disc's
     * radius give or take its own jitter (ragged pixel edges, each mark its own).
     */
    private static long[] raster(long id, int look, double angle, double x, double z, double seconds) {
        double fx = Math.cos(angle), fz = Math.sin(angle);
        java.util.List<double[]> discs = new java.util.ArrayList<>(); // along, side, radius (texels)
        if (look == 2) { // B: a chain of 3 to 5 drops, shrinking toward the lair
            int count = 3 + (int) (unit(id, 10) * 3);
            double r = 2.6 + 1.6 * unit(id, 11), along = 0;
            for (int i = 0; i < count; i++) {
                discs.add(new double[]{along, (unit(id, 20 + i) - 0.5) * 1.6, r});
                double next = r * (0.6 + 0.12 * unit(id, 30 + i));
                along += r + next + 1.2 + 2.2 * unit(id, 40 + i) * (1 + 0.4 * i);
                r = Math.max(0.7, next);
            }
        } else { // A and C: a blot, a thin streak drawn out of it toward the lair
            double r = 3.2 + 2.6 * unit(id, 11), length = 12 + 14 * unit(id, 12);
            if (look == 3) {
                double period = 5 + 3 * unit(id, 13);
                double breath = 0.5 - 0.5 * Math.cos(2 * Math.PI * seconds / period + 6.28 * unit(id, 14));
                length *= 0.5 + 0.5 * breath;
            }
            discs.add(new double[]{0, 0, r});
            discs.add(new double[]{(unit(id, 15) - 0.5) * r, (unit(id, 16) - 0.5) * r, r * 0.7}); // lumpy, not round
            double wobble = 6.28 * unit(id, 17);
            for (double a = r * 0.6; a <= r + length; a += 0.5) {
                double t = (a - r * 0.6) / (r * 0.4 + length);
                discs.add(new double[]{a, 0.7 * Math.sin(wobble + a * 0.25) * t, 1.5 - 1.0 * t});
            }
            if (unit(id, 18) < 0.7) { // a spatter beside it
                discs.add(new double[]{(unit(id, 19) - 0.3) * r * 2, (unit(id, 21) < 0.5 ? -1 : 1) * (r + 1.5), 0.9});
            }
        }
        double reach = 0;
        for (double[] d : discs) {
            reach = Math.max(reach, Math.abs(d[0]) + Math.abs(d[1]) + d[2] + 1);
        }
        int ox = Mth.floor(x * 16), oz = Mth.floor(z * 16), span = (int) Math.ceil(reach);
        LongArrayList in = new LongArrayList();
        for (int i = -span; i <= span; i++) {
            for (int j = -span; j <= span; j++) {
                int tx = ox + i, tz = oz + j;
                double px = tx + 0.5 - x * 16, pz = tz + 0.5 - z * 16;
                double along = px * fx + pz * fz, side = -px * fz + pz * fx;
                double jitter = (unit(SeedMix.of(tx, tz), id) - 0.5) * 0.9;
                for (double[] d : discs) {
                    double da = along - d[0], ds = side - d[1], rr = d[2] + jitter;
                    if (rr > 0.35 && da * da + ds * ds < rr * rr) {
                        in.add((long) tx << 32 | (tz & 0xFFFFFFFFL));
                        break;
                    }
                }
            }
        }
        return in.toLongArray();
    }

    /** The texels as runs along z on the top faces of the ground they fall on; how many quads. */
    private static int emit(VertexConsumer out, Matrix4f m, ClientLevel level, long[] texels, double fade, Vec3 cam,
                            TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos, int floor) {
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
            if (y == Integer.MIN_VALUE || floor == Integer.MIN_VALUE || Math.abs(y - floor) > 1) {
                continue; // only on its own floor and a step up or down: never up a wall nor down a drop
            }
            pos.set(bx, y + 1, bz);
            int light = LevelRenderer.getLightColor(level, pos);
            quad(out, m, bx - cam.x, y - cam.y, bz - cam.z, Math.floorMod(tz, 16) / 16f, Math.floorMod(tx, 16) / 16f,
                    (Math.floorMod(end, 16) + 1) / 16f, (Math.floorMod(tx, 16) + 1) / 16f, light, sprite);
            q++;
        }
        return q;
    }

    /** A texel shown at {@code fade}: they go one by one, each at its own share. */
    private static boolean shown(int tx, int tz, double fade) {
        return fade >= 1 || unit(SeedMix.of(tx, tz), 7) < fade;
    }

    /** The ground under the camera's level in column {@code bx, bz}: a solid top with open air over it (none: MIN_VALUE). */
    private static int ground(ClientLevel level, int bx, int bz, Vec3 cam, BlockPos.MutableBlockPos pos) {
        long key = (long) bx << 32 | (bz & 0xFFFFFFFFL);
        if (GROUND.containsKey(key)) {
            return GROUND.get(key);
        }
        int found = Integer.MIN_VALUE, top = Mth.floor(cam.y) + 4;
        for (int y = top; y > top - 84; y--) {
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

    /** One rectangle on a top face (as {@link LairPaint}'s quad for the face UP: u along z, v along x), the oil opaque. */
    private static void quad(VertexConsumer out, Matrix4f m, double ox, double oy, double oz, float u0, float v0,
                             float u1, float v1, int light, TextureAtlasSprite sprite) {
        int f = Direction.UP.ordinal();
        int[] o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        for (int j = 0; j < 4; j++) {
            float ca = j == 1 || j == 2 ? u1 : u0, cb = j >= 2 ? v1 : v0;
            double px = ox + o[0] + a[0] * ca + b[0] * cb, py = oy + o[1] + a[1] * ca + b[1] * cb;
            double pz = oz + o[2] + a[2] * ca + b[2] * cb;
            float off = LIFT * Math.max(1f, (float) Math.sqrt(px * px + py * py + pz * pz) / LIFT_DISTANCE);
            out.addVertex(m, (float) px, (float) (py + off), (float) pz).setColor(0xFFFFFFFF)
                    .setUv(sprite.getU(Mth.clamp(ca, INSET, 1 - INSET)), sprite.getV(1 - Mth.clamp(cb, INSET, 1 - INSET)))
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(0, 1, 0);
        }
    }
}
