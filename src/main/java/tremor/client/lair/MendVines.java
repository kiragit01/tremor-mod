package tremor.client.lair;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.client.hollow.VeinWeb;
import tremor.core.shape.FleshDrain;
import tremor.core.shape.SwallowBlots;
import tremor.network.TremorLairPayload;

/**
 * A block a world lair mends ({@code tremor.lair.LairMend#regrow}) is filled with the lair's vine pixel by pixel as oil
 * spreads, its walls first, and the vine takes its shape (the owner, 2026-11-28: «я думал чтобы сначала появлялось
 * именно заполнения стенок, и типа внутренее заполнение и сжатия к центру блока»; nothing seen through it, never a
 * block of vine swelling). The vine comes in at a point of the side of its cell that leans on the rock farthest from the
 * eyes and creeps over the hole's walls from there, spilling on over the rock round the rims, ragged, with flat pixels
 * of vine strewn round it off the block grid (the owner: «пусть за рамки блока тоже выходит ... рядом разбросанные
 * пиксели вне сетки»), then closes the cell's open faces from their rims in; every face is drawn from both sides, so a
 * gap in one shows the vine on the inside of the others, never the hole. Once the block is laid under it the
 * vine lets go texel by texel as the hollow's flesh does round a player coming in ({@link FleshDrain}), its strands
 * last, and the spill and the strewn pixels draw back into it as it does, the farthest first, ending with it (the
 * owner: «пусть именно на этапе превращения блока в настоящий будут уходить и вышедшая за край лоза»). Flat pixels only,
 * different every time; with the experimental switch on ({@code worldLair.vineMending}). Either way, while the hole is
 * held the lair's oil lies on over its walls and bottom by its own field ({@link #oil}). The server tells only where
 * and which ({@link TremorLairPayload#MEND}); what comes back and when is its own ({@code tremor.depth.Slides}). Main
 * and render thread.
 */
final class MendVines {
    /**
     * Ticks: the hole left as it is first (the owner, 2026-11-28: «наверное нужно микро кулдаун перед восстановлением
     * блока»), the vine over its walls (to here), over its open faces (to {@link #SHUT} at the latest; the server lays the
     * block 43 ticks on, {@code LairMend#MEND_TICKS}), each slow enough to be seen (his word: «слишком быстро ... игрок
     * даже не видит этого»); its letting go once the block is laid, its spill's with it, and how long after the block is
     * seen laid that starts.
     */
    private static final float PAUSE = 8, WALLS = 24, SHUT = 38, DRAIN = 22, AFTER_LAID = 2;
    /** A texel is dark this long after it comes and before it goes (ticks). */
    private static final float FRINGE = 1;
    /** Let go after this many ticks whatever happens (its block never seen: out of reach). */
    private static final float MOST = 160;
    /** Drawn this far from the camera at most (blocks), as the web at rest; a texel this far off its face, more far off. */
    private static final double FAR = 48;
    private static final float LIFT = 0.0055f;
    /**
     * Its looks by {@link FleshDrain#DARK} and on: the lair's vine as its web is drawn ({@link LairVeins}: its flesh and
     * its dark rim) and a shade between; never the lit flesh (the owner: «не надо что он светился пока восстанавливается»),
     * in the world's own light where it lies.
     */
    private static final ResourceLocation[] TEXTURES = {tex("lair_vein"), tex("lair_vein"), tex("lair_vein"),
            tex("oil_still")};
    private static final float[] TONES = {0.55f, 1, 0.8f, 1};
    /** The lair's oil (as LairBlots draws it): its black in the oil's texture, its soaked and damp tones darkening. */
    private static final byte OIL = 3;
    private static final float[] OIL_STRENGTH = {1, tremor.core.lair.LairRules.SOAKED, tremor.core.lair.LairRules.DAMP};
    /** Each lair's socket, worked out once ({@link tremor.core.lair.Grip#socket}). */
    private static final java.util.Map<WorldLairClient.Known, java.util.Set<Long>> SOCKETS = new java.util.WeakHashMap<>();
    private static final Direction[] DIRECTIONS = Direction.values();
    /**
     * What a face is: one of its cell's toward the air, one toward the rock, the rock's beside an open one, the rock's
     * round the hole with the lair's oil on it.
     */
    private static final int OPEN = 0, WALL = 1, SPILL = 2, OILED = 3;

    /** A face its vine lies on: each texel's look, when it comes and when it goes (ticks; an open face's going from the drain's start). */
    private static final class Face {
        final int x, y, z, side, light, kind;
        final byte[] look = new byte[256];
        final float[] on = new float[256], off = new float[256];

        Face(int x, int y, int z, int side, int light, int kind) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            this.light = light;
            this.kind = kind;
            Arrays.fill(on, Float.POSITIVE_INFINITY);
        }
    }

    /** A flat pixel of vine round the cell, off the block grid: its middle and its two half sides, its texel, look, light. */
    private record Speck(Vector3f middle, Vector3f a, Vector3f b, int side, float on, float off, float u, float v,
                         byte look, int light, float raise) {
    }

    private static final class Mend {
        final ClientLevel level;
        final BlockPos pos;
        final long born;
        final List<Face> faces = new ArrayList<>();
        final List<Speck> specks = new ArrayList<>();
        /** The side the vine comes in at (a Direction's ordinal); the light it is seen in inside the hole. */
        int from, light;
        /** When its vine starts to let go (ticks from the start), once its block is seen laid. */
        float drain = Float.NaN;
        /** Its cell seen held (its barrier, or the hole a breaking player's client makes at once). */
        boolean held;
        /** By the experimental vine; else it slides back in and only the oil round its hole is drawn here. */
        boolean vine;
        long layNanos, nanos, most;
        int frames, quads, quadsMost;

        Mend(ClientLevel level, BlockPos pos) {
            this.level = level;
            this.pos = pos;
            born = level.getGameTime();
        }
    }

    private static final List<Mend> MENDS = new ArrayList<>();
    private static final float[] SHADE = new float[6];
    private static final TextureAtlasSprite[] SPRITES = new TextureAtlasSprite[TEXTURES.length];
    private static final int[] ROWS = new int[TEXTURES.length * 16], RECTS = new int[4 * 256];

    private MendVines() {
    }

    private static ResourceLocation tex(String name) {
        return new ResourceLocation(Tremor.MODID, "block/" + name);
    }

    /** A block mended at the cell the server names. */
    static void accept(TremorLairPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            MENDS.add(lay(mc.level, BlockPos.containing(p.x(), p.y(), p.z()),
                    mc.gameRenderer.getMainCamera().getPosition(), p.id() == 1));
        }
    }

    static void forget() {
        MENDS.clear();
    }

    /** The side its vine comes in at (the rock beside it farthest from the eyes), its faces, its spill, its specks. */
    private static Mend lay(ClientLevel level, BlockPos pos, Vec3 eye, boolean vine) {
        long began = System.nanoTime();
        Mend m = new Mend(level, pos);
        m.vine = vine;
        long seed = tremor.core.math.SeedMix.of(m.born, pos.asLong());
        RandomSource random = RandomSource.create(seed);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        Vec3 away = Vec3.atCenterOf(pos).subtract(eye).normalize();
        double best = -2;
        boolean[] open = new boolean[6];
        int[] light = new int[6];
        m.from = Direction.DOWN.ordinal();
        for (Direction d : DIRECTIONS) {
            int s = d.ordinal();
            light[s] = LevelRenderer.getLightColor(level, at.setWithOffset(pos, d));
            open[s] = !level.getBlockState(at).isSolidRender(level, at);
            double along = d.getStepX() * away.x + d.getStepY() * away.y + d.getStepZ() * away.z;
            if (!open[s] && along > best) {
                best = along;
                m.from = s;
            }
        }
        // Where it comes in: a point of that side.
        int[] fo = SwallowBlots.ORIGIN[m.from], fu = SwallowBlots.AXIS_U[m.from], fv = SwallowBlots.AXIS_V[m.from];
        float pu = 0.2f + 0.6f * random.nextFloat(), pv = 0.2f + 0.6f * random.nextFloat();
        float sx = fo[0] + fu[0] * pu + fv[0] * pv, sy = fo[1] + fu[1] * pu + fv[1] * pv, sz = fo[2] + fu[2] * pu + fv[2] * pv;
        int block = 0, sky = 0;
        byte[] going = new byte[256];
        for (Direction d : DIRECTIONS) {
            int s = d.ordinal();
            if (open[s]) {
                block = Math.max(block, LightTexture.block(light[s]));
                sky = Math.max(sky, LightTexture.sky(light[s]));
            }
            if (!vine) {
                continue;
            }
            Face f = new Face(pos.getX(), pos.getY(), pos.getZ(), s, light[s], open[s] ? OPEN : WALL);
            int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
            for (int c = 0; c < 256; c++) {
                float u = ((c & 15) + 0.5f) / 16, v = ((c >> 4) + 0.5f) / 16;
                if (open[s]) {
                    // Closes from its rims in, as the vine comes over them off the walls.
                    float rim = Math.min(Math.min(u, 1 - u), Math.min(v, 1 - v)) / 0.5f;
                    f.on[c] = WALLS + 1 + (SHUT - WALLS - 3) * rim * (0.7f + 0.3f * random.nextFloat())
                            + 2 * random.nextFloat();
                } else {
                    // Creeps over the walls from where it comes in.
                    float x = o[0] + a[0] * u + b[0] * v - sx, y = o[1] + a[1] * u + b[1] * v - sy, z = o[2] + a[2] * u + b[2] * v - sz;
                    f.on[c] = PAUSE + (WALLS - PAUSE - 1.5f) * Math.min(1, (float) Math.sqrt(x * x + y * y + z * z) / 1.6f)
                            * (0.8f + 0.2f * random.nextFloat()) + 1.5f * random.nextFloat();
                }
            }
            if (open[s]) {
                // It lets go from a point of the face of its own, its strands last (the hollow's).
                double qa = 0.8 * random.nextDouble() - 0.4, qb = 0.8 * random.nextDouble() - 0.4;
                int go = FleshDrain.face(pos.getX(), pos.getY(), pos.getZ(), s, 16,
                        pos.getX() + 0.5 * (1 + d.getStepX()) + qa * a[0] + qb * b[0],
                        pos.getY() + 0.5 * (1 + d.getStepY()) + qa * a[1] + qb * b[1],
                        pos.getZ() + 0.5 * (1 + d.getStepZ()) + qa * a[2] + qb * b[2], 1, seed, FleshDrain.STRANDS, f.look, going);
                float steps = Math.max(1, (go & 255) - (go >> 8));
                for (int c = 0; c < 256; c++) {
                    f.off[c] = DRAIN * (going[c] - (go >> 8)) / steps;
                }
                spill(m, level, pos, s, random, at);
                specks(m, level, pos, s, random, at);
            } else {
                Arrays.fill(f.look, FleshDrain.FLESH);
            }
            m.faces.add(f);
        }
        m.light = LightTexture.pack(block, sky); // the hole's walls in the light that falls into it, nothing more
        oil(m, level, pos);
        m.layNanos = System.nanoTime() - began;
        return m;
    }

    /**
     * The lair's oil on the rock round the hole while it is held, by its own field with the hole open to it, so that
     * it lies on over the hole's walls and bottom as on any of its open faces, not cut off at the rims (the owner,
     * 2026-11-28: «чтоб мазут ложился будто там нет прозрачного блока»); with the vine or not.
     */
    private static void oil(Mend m, ClientLevel level, BlockPos pos) {
        for (WorldLairClient.Known k : WorldLairClient.KNOWN.values()) {
            tremor.core.lair.LairShape shape = k.level == level ? k.shape() : null;
            int x = pos.getX() - k.x, y = pos.getY() - k.y, z = pos.getZ() - k.z;
            boolean by = false;
            for (int d = 0; shape != null && d < 6; d++) {
                by |= shape.air(x + VeinWeb.DX[d], y + VeinWeb.DY[d], z + VeinWeb.DZ[d]);
            }
            if (!by) {
                continue; // not by this lair's air
            }
            java.util.Set<Long> socket = SOCKETS.computeIfAbsent(k, known -> tremor.core.lair.Grip.socket(shape, known.seed));
            long hole = tremor.core.lair.LairShape.key(x, y, z);
            int zone = tremor.core.lair.LairOil.zone(shape, x, y, z);
            int[] rows = new int[48];
            for (int d = 0; d < 6; d++) {
                int nx = x + VeinWeb.DX[d], ny = y + VeinWeb.DY[d], nz = z + VeinWeb.DZ[d];
                if (shape.air(nx, ny, nz) && !socket.contains(tremor.core.lair.LairShape.key(nx, ny, nz))
                        || !tremor.core.lair.LairOil.face(shape, k.seed, socket, nx, ny, nz, d ^ 1, zone, rows, hole)) {
                    continue; // the lair's air that way, or no oil on the rock there
                }
                Face f = new Face(pos.getX() + VeinWeb.DX[d], pos.getY() + VeinWeb.DY[d], pos.getZ() + VeinWeb.DZ[d], d ^ 1,
                        m.light, OILED);
                Arrays.fill(f.look, FleshDrain.NONE);
                for (int t = 2; t >= 0; t--) { // the black over the soaked over the damp
                    for (int c = 0; c < 256; c++) {
                        if ((rows[16 * t + (c >> 4)] & 1 << (c & 15)) != 0) {
                            f.look[c] = (byte) t;
                        }
                    }
                }
                m.faces.add(f);
            }
            return;
        }
    }

    /**
     * The vine spilt over the rock round open face {@code s}, in its plane, never an even band (the owner, 2026-11-28:
     * «будто не хватает большей хаотичности разбросанной лозе»): three to six tongues off the rims, each its own reach (2
     * to 9 texels) and breadth, none between them; strays on their own out to a block off; two to four small clumps off
     * the rims. It comes with the walls, the wave up them running on over the rock (the owner: «когда восстанавливаются
     * стены то как раз эта волна восстановления слегка распространяется на соседние блоки размазано и хаотично и плюс
     * разбросанно, а потом уже верх восстанавливается»), and draws back to the rims as the vine lets go, its farthest
     * texels first.
     */
    private static void spill(Mend m, ClientLevel level, BlockPos pos, int s, RandomSource random,
                              BlockPos.MutableBlockPos at) {
        int[] a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
        int nx = VeinWeb.DX[s], ny = VeinWeb.DY[s], nz = VeinWeb.DZ[s];
        // The tongues, by where round the rims they stand (64 texels round, in order): middle, half breadth, reach.
        float[][] tongues = new float[3 + random.nextInt(4)][];
        for (int k = 0; k < tongues.length; k++) {
            tongues[k] = new float[]{64 * random.nextFloat(), 1.5f + 4.5f * random.nextFloat(), 2 + 7 * random.nextFloat()};
        }
        // The clumps: their middles (texels from the face's middle), their sizes.
        float[][] clumps = new float[2 + random.nextInt(3)][];
        for (int k = 0; k < clumps.length; k++) {
            float round = 64 * random.nextFloat(), off = 3 + 8 * random.nextFloat();
            float[] rim = rim(round);
            clumps[k] = new float[]{rim[0] + rim[2] * off, rim[1] + rim[3] * off, 0.8f + 1.4f * random.nextFloat()};
        }
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                int bx = pos.getX() + i * a[0] + j * b[0], by = pos.getY() + i * a[1] + j * b[1], bz = pos.getZ() + i * a[2] + j * b[2];
                if (i == 0 && j == 0 || !level.getBlockState(at.set(bx, by, bz)).isSolidRender(level, at)
                        || level.getBlockState(at.set(bx + nx, by + ny, bz + nz)).isSolidRender(level, at)) {
                    continue; // the cell itself, or no rock there in the face's plane
                }
                Face f = new Face(bx, by, bz, s, LevelRenderer.getLightColor(level, at), SPILL);
                boolean any = false;
                for (int c = 0; c < 256; c++) {
                    // The texel's middle in texels from the face's middle; how far off the rims; where round them.
                    float u = 16 * i + (c & 15) + 0.5f - 8, v = 16 * j + (c >> 4) + 0.5f - 8;
                    float out = Math.max(Math.abs(u), Math.abs(v)) - 8;
                    float ru = Math.max(-8, Math.min(8, u)), rv = Math.max(-8, Math.min(8, v));
                    float round = ru <= -8 ? 8 + rv : rv >= 8 ? 24 + ru : ru >= 8 ? 40 - rv : 56 - ru;
                    float reach = 0;
                    for (float[] t : tongues) {
                        float d = Math.abs(round - t[0]);
                        d = Math.min(d, 64 - d) / t[1];
                        reach = Math.max(reach, t[2] * (1 - d * d));
                    }
                    boolean in = out < reach * (0.55f + 0.45f * random.nextFloat())
                            || random.nextFloat() < 0.07f * (1 - out / 14);
                    for (float[] k : clumps) {
                        float du = u - k[0], dv = v - k[1];
                        in |= du * du + dv * dv < k[2] * k[2] * (0.5f + 0.7f * random.nextFloat());
                    }
                    if (!in || out <= 0) {
                        continue;
                    }
                    float far = Math.min(1, out / 11);
                    f.look[c] = random.nextFloat() < 0.35f ? FleshDrain.DARK : FleshDrain.FLESH;
                    // With the walls: as the wave up them reaches the rims it runs on over the rock, the farther later.
                    f.on[c] = PAUSE + 0.4f * (WALLS - PAUSE) + 0.6f * (WALLS - PAUSE) * (0.5f * far + 0.5f * random.nextFloat());
                    f.off[c] = (DRAIN - 1) * (1 - far) * (0.6f + 0.4f * random.nextFloat());
                    any = true;
                }
                if (any) {
                    m.faces.add(f);
                }
            }
        }
    }

    /** The point {@code round} texels round a face's rims (in order, from its low u, low v corner up its low u edge), in texels from its middle, and the way out there. */
    private static float[] rim(float round) {
        float r = (round % 64 + 64) % 64, t = r % 16;
        return r < 16 ? new float[]{-8, t - 8, -1, 0} : r < 32 ? new float[]{t - 8, 8, 0, 1}
                : r < 48 ? new float[]{8, 8 - t, 1, 0} : new float[]{8 - t, -8, 0, -1};
    }

    /**
     * Flat pixels of vine strewn over the rock round open face {@code s}, in its plane, thicker by the cell (the owner,
     * 2026-11-28: «рядом разбросанные пиксели вне сетки ... да бы не было ровного контура»): each where it falls, turned
     * its own way and of its own size, so on no grid; each comes with the walls, the farther later, and goes as the vine
     * lets go (ticks from then), the farthest first.
     */
    private static void specks(Mend m, ClientLevel level, BlockPos pos, int s, RandomSource random,
                               BlockPos.MutableBlockPos at) {
        for (int k = 10 + random.nextInt(17), tries = 0; k > 0 && tries < 120; tries++) {
            float pu = 2.9f * random.nextFloat() - 1.45f, pv = 2.9f * random.nextFloat() - 1.45f;
            float out = Math.max(Math.abs(pu), Math.abs(pv)) - 0.5f, near = 1 - out / 0.95f;
            if (out > 0 && random.nextFloat() <= near * (float) Math.sqrt(near)
                    && speck(m, level, pos, s, random, at, pu, pv, out, (1 + 1.6f * random.nextFloat()) / 32, 1)) {
                k--;
            }
        }
        // The rims smeared: pixels of their own sizes and turns straddling them all round, so the block's outline is
        // never a straight line on the grid while it fills (the owner: «более хаотично размазанный край чтоб не
        // ощущалась ровность»), a little over the face's own texels.
        for (int k = 28 + random.nextInt(16), tries = 0; k > 0 && tries < 120; tries++) {
            float[] rim = rim(64 * random.nextFloat());
            float off = 1.8f * random.nextFloat() * random.nextFloat();
            float pu = (rim[0] + rim[2] * off) / 16, pv = (rim[1] + rim[3] * off) / 16;
            if (speck(m, level, pos, s, random, at, pu, pv, Math.max(Math.abs(pu), Math.abs(pv)) - 0.5f,
                    (1.5f + 3 * random.nextFloat()) / 32, 1.3f)) {
                k--;
            }
        }
    }

    /**
     * A flat pixel of vine at (pu, pv) of open face {@code s}'s plane (blocks from its middle), {@code out} off its rims,
     * {@code half} its half side, raised {@code raise} times the texels' lift, if there is rock there to lie on.
     */
    private static boolean speck(Mend m, ClientLevel level, BlockPos pos, int s, RandomSource random,
                                 BlockPos.MutableBlockPos at, float pu, float pv, float out, float half, float raise) {
        int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
        int nx = VeinWeb.DX[s], ny = VeinWeb.DY[s], nz = VeinWeb.DZ[s];
        int i = (int) Math.floor(pu + 0.5f), j = (int) Math.floor(pv + 0.5f);
        int bx = pos.getX() + i * a[0] + j * b[0], by = pos.getY() + i * a[1] + j * b[1], bz = pos.getZ() + i * a[2] + j * b[2];
        if (i == 0 && j == 0 || !level.getBlockState(at.set(bx, by, bz)).isSolidRender(level, at)
                || level.getBlockState(at.set(bx + nx, by + ny, bz + nz)).isSolidRender(level, at)) {
            return false; // no rock there in the face's plane to lie on
        }
        float turn = (float) (Math.PI / 2 * random.nextFloat());
        float cu = (float) Math.cos(turn) * half, su = (float) Math.sin(turn) * half;
        Vector3f middle = new Vector3f(pos.getX() + o[0] + a[0] * (pu + 0.5f) + b[0] * (pv + 0.5f),
                pos.getY() + o[1] + a[1] * (pu + 0.5f) + b[1] * (pv + 0.5f),
                pos.getZ() + o[2] + a[2] * (pu + 0.5f) + b[2] * (pv + 0.5f));
        float far = Math.max(0, Math.min(1, out / 0.95f));
        m.specks.add(new Speck(middle, new Vector3f(a[0] * cu + b[0] * su, a[1] * cu + b[1] * su, a[2] * cu + b[2] * su),
                new Vector3f(b[0] * cu - a[0] * su, b[1] * cu - a[1] * su, b[2] * cu - a[2] * su), s,
                PAUSE + 0.5f * (WALLS - PAUSE) + 0.5f * (WALLS - PAUSE) * (0.5f * far + 0.5f * random.nextFloat()),
                (DRAIN - 1) * (1 - far) * (0.6f + 0.4f * random.nextFloat()),
                (random.nextInt(16) + 0.5f) / 16, (random.nextInt(16) + 0.5f) / 16,
                random.nextFloat() < 0.3f ? FleshDrain.DARK : FleshDrain.FLESH,
                LevelRenderer.getLightColor(level, at.set(bx + nx, by + ny, bz + nz)), raise));
        return true;
    }

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || MENDS.isEmpty() || mc.level == null) {
            return;
        }
        ClientLevel level = mc.level;
        float partial = event.getPartialTick();
        Vec3 cam = event.getCamera().getPosition();
        TextureAtlas atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        for (int k = 0; k < TEXTURES.length; k++) {
            SPRITES[k] = atlas.getSprite(TEXTURES[k]);
        }
        for (Direction d : DIRECTIONS) {
            SHADE[d.ordinal()] = level.getShade(d, true);
        }
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.last().pose().set(event.getPoseStack().last().pose()); // 1.20.1 keeps the camera's rotation here
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        for (Iterator<Mend> it = MENDS.iterator(); it.hasNext(); ) {
            Mend m = it.next();
            long began = System.nanoTime();
            float now = level.getGameTime() - m.born + partial;
            BlockState here = level.getBlockState(m.pos);
            if (here.is(Blocks.BARRIER) || here.isAir() || now > 10) {
                m.held = true; // a client never shown it held (told late) lets it go once its block is there
            }
            if (m.held && Float.isNaN(m.drain) && !here.is(Blocks.BARRIER) && !here.isAir()) {
                m.drain = now + AFTER_LAID; // laid: its vine lets go once its section is drawn
            }
            if (m.level != level || now > MOST || now > m.drain + (m.vine ? DRAIN + FRINGE : 0)) {
                it.remove();
                told(m);
                continue;
            }
            if (cam.distanceToSqr(Vec3.atCenterOf(m.pos)) > FAR * FAR
                    || !event.getFrustum().isVisible(new AABB(m.pos).inflate(0.6))) {
                continue;
            }
            int quads = (Float.isNaN(m.drain) ? oiled(out, m, cam, true) : 0) + draw(out, m, now, cam);
            long spent = System.nanoTime() - began;
            m.frames++;
            m.nanos += spent;
            m.most = Math.max(m.most, spent);
            m.quads += quads;
            m.quadsMost = Math.max(m.quadsMost, quads);
        }
        // Over the web (LairVeins: drawn before, its texels less far off their faces, its bias -4).
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -6f);
        buffers.endBatch(RenderType.solid());
        // The oil's soaked and damp tones round the holes, darkening what is under them (LairBlots' pass).
        RenderType darkening = LairType.darkening();
        VertexConsumer dark = LairType.into(buffers, darkening);
        for (Mend m : MENDS) {
            if (m.level == level && Float.isNaN(m.drain) && cam.distanceToSqr(Vec3.atCenterOf(m.pos)) <= FAR * FAR) {
                oiled(dark, m, cam, false);
            }
        }
        buffers.endBatch(darkening);
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popPose();
        RenderSystem.applyModelViewMatrix();
    }

    /**
     * Its vine at {@code now} (ticks from its start): till its block is laid, its walls and open faces from inside (seen
     * through the hole and through the gaps), its open faces and its spill from outside, its specks; then its open faces,
     * spill and specks letting go. Quads.
     */
    private static int draw(VertexConsumer out, Mend m, float now, Vec3 cam) {
        boolean laid = !Float.isNaN(m.drain);
        int quads = 0;
        for (Face f : m.faces) {
            if (laid && f.kind == WALL || f.kind == OILED) {
                continue; // under the block laid; the oil round the hole is drawn on its own (oiled)
            }
            Arrays.fill(ROWS, 0);
            boolean any = false;
            for (int c = 0; c < 256; c++) {
                float left = laid ? f.off[c] - (now - m.drain) : Float.POSITIVE_INFINITY; // till it goes
                float since = now - f.on[c]; // a texel that never came (a spill face's off the spill) never shows
                int look = left <= 0 || since < 0 ? -1 : since < FRINGE || left < FRINGE ? FleshDrain.DARK : f.look[c];
                if (look >= 0) {
                    ROWS[look * 16 + (c >> 4)] |= 1 << (c & 15);
                    any = true;
                }
            }
            if (!any) {
                continue;
            }
            double ox = f.x - cam.x, oy = f.y - cam.y, oz = f.z - cam.z;
            int s = f.side;
            double cx = ox + 0.5 + 0.5 * VeinWeb.DX[s], cy = oy + 0.5 + 0.5 * VeinWeb.DY[s], cz = oz + 0.5 + 0.5 * VeinWeb.DZ[s];
            boolean outside = cx * VeinWeb.DX[s] + cy * VeinWeb.DY[s] + cz * VeinWeb.DZ[s] < 0.01; // its outer side faces the camera
            // From outside: an open face and the spill; from inside (the cell's faces only, before the block is laid).
            boolean front = f.kind != WALL && outside, back = !laid && f.kind != SPILL && !outside;
            if (!front && !back) {
                continue;
            }
            float lift = LIFT * Math.max(1f, (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / 16);
            int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
            float sign = front ? 1 : -1, nx = VeinWeb.DX[s] * sign, ny = VeinWeb.DY[s] * sign, nz = VeinWeb.DZ[s] * sign;
            float over = lift + 0.001f;
            int light = front ? f.light : m.light;
            for (int look = 0; look < TEXTURES.length; look++) {
                int n = SwallowBlots.rects(ROWS, look * 16, RECTS);
                int colour = grey(TONES[look] * SHADE[front ? s : s ^ 1]);
                TextureAtlasSprite sprite = SPRITES[look];
                for (int i = 0; i < n; i++) {
                    // Drawn out past the face's edges by the lift, as the web's are, so that faces meet at its edges;
                    // its inner side the other way round, a lift inside the cell (over the rock's own face there).
                    for (int k = 0; k < 4; k++) {
                        int j = front ? k : 3 - k;
                        int ru = j == 1 || j == 2 ? RECTS[4 * i + 2] : RECTS[4 * i], rv = j >= 2 ? RECTS[4 * i + 3] : RECTS[4 * i + 1];
                        float u = ru / 16f, v = rv / 16f;
                        float pu = u + (ru == 0 ? -over : ru == 16 ? over : 0), pv = v + (rv == 0 ? -over : rv == 16 ? over : 0);
                        put(out, (float) (ox + o[0] + a[0] * pu + b[0] * pv + nx * lift),
                                (float) (oy + o[1] + a[1] * pu + b[1] * pv + ny * lift),
                                (float) (oz + o[2] + a[2] * pu + b[2] * pv + nz * lift), colour, sprite.getU(u * 16),
                                sprite.getV((1 - v) * 16), OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
                    }
                }
                quads += n;
            }
        }
        for (Speck p : m.specks) {
            if (now >= p.on() && !(now - m.drain >= p.off())) {
                quads += speck(out, p, cam);
            }
        }
        return quads;
    }

    /**
     * The lair's oil on the rock round its hole, facing into it, a little off the faces and under the vine's: its black
     * ({@code black}, in the solid pass) or its soaked and damp tones (in the darkening one); quads.
     */
    private static int oiled(VertexConsumer out, Mend m, Vec3 cam, boolean black) {
        int quads = 0;
        TextureAtlasSprite sprite = SPRITES[OIL];
        for (Face f : m.faces) {
            if (f.kind != OILED) {
                continue;
            }
            Arrays.fill(ROWS, 0);
            for (int c = 0; c < 256; c++) {
                if (f.look[c] >= 0 && (f.look[c] == tremor.core.lair.LairOil.BLACK) == black) {
                    ROWS[f.look[c] * 16 + (c >> 4)] |= 1 << (c & 15);
                }
            }
            int s = f.side;
            double ox = f.x - cam.x, oy = f.y - cam.y, oz = f.z - cam.z;
            double cx = ox + 0.5 + 0.5 * VeinWeb.DX[s], cy = oy + 0.5 + 0.5 * VeinWeb.DY[s], cz = oz + 0.5 + 0.5 * VeinWeb.DZ[s];
            float lift = 0.5f * LIFT * Math.max(1f, (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / 16);
            int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
            float nx = VeinWeb.DX[s], ny = VeinWeb.DY[s], nz = VeinWeb.DZ[s];
            int g = Math.min(255, Math.round(255 * SHADE[s]));
            for (int t = 0; t < 3; t++) {
                int n = SwallowBlots.rects(ROWS, t * 16, RECTS);
                int colour = Math.round(255 * OIL_STRENGTH[t]) << 24 | g << 16 | g << 8 | g;
                for (int i = 0; i < n; i++) {
                    for (int j = 0; j < 4; j++) {
                        int ru = j == 1 || j == 2 ? RECTS[4 * i + 2] : RECTS[4 * i], rv = j >= 2 ? RECTS[4 * i + 3] : RECTS[4 * i + 1];
                        float u = ru / 16f, v = rv / 16f;
                        put(out, (float) (ox + o[0] + a[0] * u + b[0] * v + nx * lift),
                                (float) (oy + o[1] + a[1] * u + b[1] * v + ny * lift),
                                (float) (oz + o[2] + a[2] * u + b[2] * v + nz * lift), colour,
                                sprite.getU(Math.max(1 / 256f, Math.min(1 - 1 / 256f, u)) * 16),
                                sprite.getV((1 - Math.max(1 / 256f, Math.min(1 - 1 / 256f, v))) * 16), OverlayTexture.NO_OVERLAY,
                                f.light, nx, ny, nz);
                    }
                }
                quads += n;
            }
        }
        return quads;
    }

    /** A pixel strewn round it, flat on the rock a little off its face, in its texel's colour; one quad. */
    private static int speck(VertexConsumer out, Speck p, Vec3 cam) {
        float nx = VeinWeb.DX[p.side()], ny = VeinWeb.DY[p.side()], nz = VeinWeb.DZ[p.side()];
        float x = (float) (p.middle().x - cam.x), y = (float) (p.middle().y - cam.y), z = (float) (p.middle().z - cam.z);
        float lift = p.raise() * LIFT * Math.max(1f, (float) Math.sqrt(x * x + y * y + z * z) / 16);
        int colour = grey(TONES[p.look()] * SHADE[p.side()]);
        TextureAtlasSprite sprite = SPRITES[p.look()];
        Vector3f a = p.a(), b = p.b();
        for (int j = 0; j < 4; j++) {
            float sa = j == 1 || j == 2 ? 1 : -1, sb = j >= 2 ? 1 : -1; // counter-clockwise seen from outside
            put(out, x + nx * lift + a.x * sa + b.x * sb, y + ny * lift + a.y * sa + b.y * sb,
                    z + nz * lift + a.z * sa + b.z * sb, colour, sprite.getU(p.u() * 16), sprite.getV(p.v() * 16),
                    OverlayTexture.NO_OVERLAY, p.light(), nx, ny, nz);
        }
        return 1;
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }

    private static int grey(float tone) {
        int g = Math.min(255, Math.round(255 * tone));
        return 0xFF000000 | g << 16 | g << 8 | g;
    }

    /** What it cost, in the log, once it is over. */
    private static void told(Mend m) {
        int open = (int) m.faces.stream().filter(f -> f.kind == OPEN).count();
        int spilt = (int) m.faces.stream().filter(f -> f.kind == SPILL).count();
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Lair mend look at %d %d %d: %d open faces, in at side %s, %d faces "
                        + "spilt over, %d specks, laid in %.2f ms; its block seen laid at %.1f ticks; %d frames drawn, %.3f ms "
                        + "a frame on average, %.3f at most, %d quads a frame on average, %d at most", m.pos.getX(),
                m.pos.getY(), m.pos.getZ(), open, DIRECTIONS[m.from], spilt, m.specks.size(), m.layNanos / 1e6,
                m.drain - AFTER_LAID, m.frames, m.nanos / 1e6 / Math.max(1, m.frames), m.most / 1e6,
                m.quads / Math.max(1, m.frames), m.quadsMost));
    }
}
