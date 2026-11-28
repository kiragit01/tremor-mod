package tremor.client.lair;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.systems.RenderSystem;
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
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.client.hollow.VeinWeb;
import tremor.core.shape.FleshDrain;
import tremor.core.shape.SwallowBlots;
import tremor.network.TremorLairPayload;

/**
 * A block a world lair mends ({@code tremor.lair.LairMend#regrow}) is flooded with the lair's vine as oil floods, pixel
 * by pixel, and so takes its shape (the owner, 2026-11-28: «я просил именно чтобы оно пиксель блок заполняло, будто
 * мазут типа прям постепенно блок заливался этой лозой образуя его»; not a block of vine swelling, which is the
 * Depth's hunt). The vine comes in at a point of the side of its cell that leans on the rock farthest from the eyes,
 * spreads over that side and rises from it in every way, a pixel at a time in each column of the block's pixels, each
 * column its own way, till it stands at the cell's other sides: its rising top is seen in the hole as pixels at their
 * own depths, and the cell's open faces fill pixel by pixel as it reaches them. While it rises, flat pixels of vine lie
 * strewn on the rock round it off the block grid, so its outline is never even (the owner: «пусть за рамки блока тоже
 * выходит и типа пока восстанавливается рядом разбросанные пиксели вне сетки»); they go as it fills. Once the block is
 * laid under it the vine lets go texel by texel as the hollow's flesh does round a player coming in ({@link FleshDrain}),
 * its strands last. Flat pixels only, different every time. The server tells only where ({@link TremorLairPayload#MEND});
 * what comes back and when is its own ({@code tremor.depth.Slides#hold}). Main and render thread.
 */
final class MendVines {
    /**
     * Ticks: the vine's spread over the side it comes in at (its last column starts rising by then), a column's rise
     * through the cell at the quickest and the slowest (it is full before its block is laid, 28 ticks on); its letting
     * go once the block is laid, and how long after that it starts.
     */
    private static final float SPREAD = 9, RISE = 8, RISE_MOST = 12, DRAIN = 22, AFTER_LAID = 2;
    /** The pixels strewn round it come over this many ticks from the start, and go between these two (ticks). */
    private static final float SPECKS_COME = 15, SPECKS_GO = 19, SPECKS_GONE = 26;
    /** A texel is dark this long after it comes and before it goes (ticks). */
    private static final float FRINGE = 1;
    /** Let go after this many ticks whatever happens (its block never seen: out of reach). */
    private static final float MOST = 160;
    /** Drawn this far from the camera at most (blocks), as the web at rest; a texel this far off its face, more far off. */
    private static final double FAR = 48;
    private static final float LIFT = 0.0055f;
    /**
     * Its looks by {@link FleshDrain#DARK} and on: the lair's vine as its web is drawn ({@link LairVeins}: its flesh and
     * its dark rim), lit here and there as the hollow's flesh is.
     */
    private static final ResourceLocation[] TEXTURES = {tex("lair_vein"), tex("lair_vein"), tex("lair_vein_lit")};
    private static final float[] TONES = {0.55f, 1, 0.62f};
    private static final Direction[] DIRECTIONS = Direction.values();

    /** One of its cell's open faces: its texels' looks, when each comes (ticks from the start) and goes (from the drain's). */
    private static final class Face {
        final int side, light;
        final byte[] look = new byte[256];
        final float[] on = new float[256], off = new float[256];

        Face(int side, int light) {
            this.side = side;
            this.light = light;
        }
    }

    /** A flat pixel of vine round the cell, off the block grid: its middle and its two half sides, its texel, look, light. */
    private record Speck(Vector3f middle, Vector3f a, Vector3f b, int side, float on, float off, float u, float v,
                         byte look, int light) {
    }

    private static final class Mend {
        final ClientLevel level;
        final BlockPos pos;
        final long born;
        final List<Face> faces = new ArrayList<>(6);
        final List<Speck> specks = new ArrayList<>();
        /** The side the vine comes in at (a Direction's ordinal); the light it is seen in inside the hole. */
        int from, light;
        /** Each column of the cell's pixels across that side ({@code v * 16 + u} on its face): when it starts rising, and how long it takes. */
        final float[] start = new float[256], rise = new float[256];
        /** When its vine starts to let go (ticks from the start), once its block is seen laid. */
        float drain = Float.NaN;
        /** Its cell seen held (its barrier, or the hole a breaking player's client makes at once). */
        boolean held;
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
        return ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/" + name);
    }

    /** A block mended at the cell the server names. */
    static void accept(TremorLairPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            MENDS.add(lay(mc.level, BlockPos.containing(p.x(), p.y(), p.z()),
                    mc.gameRenderer.getMainCamera().getPosition()));
        }
    }

    static void forget() {
        MENDS.clear();
    }

    /** The side its vine comes in at (the rock beside it farthest from the eyes), its columns, its open faces, its specks. */
    private static Mend lay(ClientLevel level, BlockPos pos, Vec3 eye) {
        long began = System.nanoTime();
        Mend m = new Mend(level, pos);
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
        // It comes in at a point of that side and spreads over it, each column of pixels starting to rise as it gets
        // there, a little out of turn, and rising its own pace.
        float pu = 0.2f + 0.6f * random.nextFloat(), pv = 0.2f + 0.6f * random.nextFloat();
        for (int c = 0; c < 256; c++) {
            float du = ((c & 15) + 0.5f) / 16 - pu, dv = ((c >> 4) + 0.5f) / 16 - pv;
            m.start[c] = 1 + SPREAD * Math.min(1, (float) Math.sqrt(du * du + dv * dv) / 0.85f) * (0.75f + 0.25f * random.nextFloat())
                    + 1.5f * random.nextFloat();
            m.rise[c] = RISE + (RISE_MOST - RISE) * random.nextFloat();
        }
        int[] fo = SwallowBlots.ORIGIN[m.from], fu = SwallowBlots.AXIS_U[m.from], fv = SwallowBlots.AXIS_V[m.from];
        int fx = VeinWeb.DX[m.from], fy = VeinWeb.DY[m.from], fz = VeinWeb.DZ[m.from];
        int block = 0, sky = 0;
        byte[] going = new byte[256];
        for (Direction d : DIRECTIONS) {
            int s = d.ordinal();
            if (!open[s]) {
                continue;
            }
            block = Math.max(block, LightTexture.block(light[s]));
            sky = Math.max(sky, LightTexture.sky(light[s]));
            Face f = new Face(s, light[s]);
            // Each texel comes as the vine's column under it has risen to it.
            int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
            for (int c = 0; c < 256; c++) {
                float x = o[0] + a[0] * ((c & 15) + 0.5f) / 16 + b[0] * ((c >> 4) + 0.5f) / 16 - fo[0];
                float y = o[1] + a[1] * ((c & 15) + 0.5f) / 16 + b[1] * ((c >> 4) + 0.5f) / 16 - fo[1];
                float z = o[2] + a[2] * ((c & 15) + 0.5f) / 16 + b[2] * ((c >> 4) + 0.5f) / 16 - fo[2];
                int cu = Math.max(0, Math.min(15, (int) Math.floor(16 * (x * fu[0] + y * fu[1] + z * fu[2]))));
                int cv = Math.max(0, Math.min(15, (int) Math.floor(16 * (x * fv[0] + y * fv[1] + z * fv[2]))));
                float deep = Math.max(1 / 16f, -(x * fx + y * fy + z * fz)); // how far it is from the side it comes in at
                f.on[c] = m.start[cv * 16 + cu] + m.rise[cv * 16 + cu] * deep;
            }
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
            m.faces.add(f);
            specks(m, level, pos, s, random, at);
        }
        m.light = LightTexture.pack(block, sky);
        m.layNanos = System.nanoTime() - began;
        return m;
    }

    /**
     * Flat pixels of vine strewn over the rock round open face {@code s}, in its plane, thicker by the cell (the owner,
     * 2026-11-28: «рядом разбросанные пиксели вне сетки ... да бы не было ровного контура»): each where it falls, turned
     * its own way and of its own size, so on no grid; each comes as the vine rises and goes as it fills.
     */
    private static void specks(Mend m, ClientLevel level, BlockPos pos, int s, RandomSource random,
                               BlockPos.MutableBlockPos at) {
        int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
        int nx = VeinWeb.DX[s], ny = VeinWeb.DY[s], nz = VeinWeb.DZ[s];
        for (int k = 12 + random.nextInt(8), tries = 0; k > 0 && tries < 80; tries++) {
            float pu = 2.1f * random.nextFloat() - 1.05f, pv = 2.1f * random.nextFloat() - 1.05f;
            float out = Math.max(Math.abs(pu), Math.abs(pv)) - 0.5f, near = 1 - out / 0.55f;
            if (out <= 0 || random.nextFloat() > near * near) {
                continue;
            }
            int i = (int) Math.floor(pu + 0.5f), j = (int) Math.floor(pv + 0.5f);
            int bx = pos.getX() + i * a[0] + j * b[0], by = pos.getY() + i * a[1] + j * b[1], bz = pos.getZ() + i * a[2] + j * b[2];
            if (!level.getBlockState(at.set(bx, by, bz)).isSolidRender(level, at)
                    || level.getBlockState(at.set(bx + nx, by + ny, bz + nz)).isSolidRender(level, at)) {
                continue; // no rock there in the face's plane to lie on
            }
            k--;
            float half = (1 + 1.6f * random.nextFloat()) / 32, turn = (float) (Math.PI / 2 * random.nextFloat());
            float cu = (float) Math.cos(turn) * half, su = (float) Math.sin(turn) * half;
            Vector3f middle = new Vector3f(pos.getX() + o[0] + a[0] * (pu + 0.5f) + b[0] * (pv + 0.5f),
                    pos.getY() + o[1] + a[1] * (pu + 0.5f) + b[1] * (pv + 0.5f),
                    pos.getZ() + o[2] + a[2] * (pu + 0.5f) + b[2] * (pv + 0.5f));
            m.specks.add(new Speck(middle, new Vector3f(a[0] * cu + b[0] * su, a[1] * cu + b[1] * su, a[2] * cu + b[2] * su),
                    new Vector3f(b[0] * cu - a[0] * su, b[1] * cu - a[1] * su, b[2] * cu - a[2] * su), s,
                    1 + SPECKS_COME * random.nextFloat(), SPECKS_GO + (SPECKS_GONE - SPECKS_GO) * random.nextFloat(),
                    (random.nextInt(16) + 0.5f) / 16, (random.nextInt(16) + 0.5f) / 16,
                    random.nextFloat() < 0.3f ? FleshDrain.DARK : FleshDrain.FLESH,
                    LevelRenderer.getLightColor(level, at.set(bx + nx, by + ny, bz + nz))));
        }
    }

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || MENDS.isEmpty() || mc.level == null) {
            return;
        }
        ClientLevel level = mc.level;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 cam = event.getCamera().getPosition();
        TextureAtlas atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        for (int k = 0; k < TEXTURES.length; k++) {
            SPRITES[k] = atlas.getSprite(TEXTURES[k]);
        }
        for (Direction d : DIRECTIONS) {
            SHADE[d.ordinal()] = level.getShade(d, true);
        }
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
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
            if (m.level != level || now > MOST || now > m.drain + DRAIN + FRINGE) {
                it.remove();
                told(m);
                continue;
            }
            if (cam.distanceToSqr(Vec3.atCenterOf(m.pos)) > FAR * FAR
                    || !event.getFrustum().isVisible(new AABB(m.pos).inflate(0.6))) {
                continue;
            }
            boolean laid = !Float.isNaN(m.drain);
            int quads = faces(out, m, laid ? Float.POSITIVE_INFINITY : now, laid ? now - m.drain : Float.NEGATIVE_INFINITY, cam);
            if (!laid) {
                quads += rising(out, m, now, cam);
                for (Speck p : m.specks) {
                    if (now >= p.on() && now < p.off()) {
                        quads += speck(out, p, cam);
                    }
                }
            }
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
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }

    /**
     * Its open faces' texels come by {@code now} (ticks from the start) and not yet gone {@code since} ticks after the
     * vine began to let go, in as few rectangles as can be, a little off the faces; quads.
     */
    private static int faces(VertexConsumer out, Mend m, float now, float since, Vec3 cam) {
        double ox = m.pos.getX() - cam.x, oy = m.pos.getY() - cam.y, oz = m.pos.getZ() - cam.z;
        int quads = 0;
        for (Face f : m.faces) {
            int s = f.side;
            double cx = ox + 0.5 + 0.5 * VeinWeb.DX[s], cy = oy + 0.5 + 0.5 * VeinWeb.DY[s], cz = oz + 0.5 + 0.5 * VeinWeb.DZ[s];
            if (cx * VeinWeb.DX[s] + cy * VeinWeb.DY[s] + cz * VeinWeb.DZ[s] > 0.01) {
                continue; // turned away from the camera
            }
            Arrays.fill(ROWS, 0);
            for (int c = 0; c < 256; c++) {
                float left = f.off[c] - since; // till it goes
                if (now >= f.on[c] && left > 0) {
                    ROWS[(now - f.on[c] < FRINGE || left < FRINGE ? FleshDrain.DARK : f.look[c]) * 16 + (c >> 4)] |= 1 << (c & 15);
                }
            }
            float lift = LIFT * Math.max(1f, (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / 16);
            int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
            float nx = VeinWeb.DX[s], ny = VeinWeb.DY[s], nz = VeinWeb.DZ[s], over = lift + 0.001f;
            for (int look = 0; look < TEXTURES.length; look++) {
                int n = SwallowBlots.rects(ROWS, look * 16, RECTS);
                int colour = grey(TONES[look] * SHADE[s]);
                TextureAtlasSprite sprite = SPRITES[look];
                for (int i = 0; i < n; i++) {
                    // Drawn out past the face's edges by the lift, as the web's are, so that faces meet at its edges.
                    for (int j = 0; j < 4; j++) {
                        int ru = j == 1 || j == 2 ? RECTS[4 * i + 2] : RECTS[4 * i], rv = j >= 2 ? RECTS[4 * i + 3] : RECTS[4 * i + 1];
                        float u = ru / 16f, v = rv / 16f;
                        float pu = u + (ru == 0 ? -over : ru == 16 ? over : 0), pv = v + (rv == 0 ? -over : rv == 16 ? over : 0);
                        out.addVertex((float) (ox + o[0] + a[0] * pu + b[0] * pv + nx * lift),
                                (float) (oy + o[1] + a[1] * pu + b[1] * pv + ny * lift),
                                (float) (oz + o[2] + a[2] * pu + b[2] * pv + nz * lift), colour, sprite.getU(u),
                                sprite.getV(1 - v), OverlayTexture.NO_OVERLAY, f.light, nx, ny, nz);
                    }
                }
                quads += n;
            }
        }
        return quads;
    }

    /**
     * The vine's rising top inside the cell at {@code now}: each column of pixels risen so far, a pixel at a time, its top
     * a flat pixel at that depth facing away from the side it came in at; quads.
     */
    private static int rising(VertexConsumer out, Mend m, float now, Vec3 cam) {
        int[] o = SwallowBlots.ORIGIN[m.from], a = SwallowBlots.AXIS_U[m.from], b = SwallowBlots.AXIS_V[m.from];
        float nx = VeinWeb.DX[m.from], ny = VeinWeb.DY[m.from], nz = VeinWeb.DZ[m.from];
        float ox = (float) (m.pos.getX() - cam.x) + o[0], oy = (float) (m.pos.getY() - cam.y) + o[1];
        float oz = (float) (m.pos.getZ() - cam.z) + o[2];
        int colour = grey(TONES[FleshDrain.FLESH] * SHADE[m.from ^ 1]);
        TextureAtlasSprite sprite = SPRITES[FleshDrain.FLESH];
        int quads = 0;
        for (int c = 0; c < 256; c++) {
            int h = (int) (16 * (now - m.start[c]) / m.rise[c]);
            if (h <= 0 || h >= 16) {
                continue; // not come yet (the rock's own face there), or up at the cell's other side (its face's texel)
            }
            float u0 = (c & 15) / 16f, v0 = (c >> 4) / 16f, u1 = u0 + 1 / 16f, v1 = v0 + 1 / 16f, deep = h / 16f;
            for (int j = 3; j >= 0; j--) { // seen from inside the cell: the other way round from the side's own face
                float u = j == 1 || j == 2 ? u1 : u0, v = j >= 2 ? v1 : v0;
                out.addVertex(ox + a[0] * u + b[0] * v - nx * deep, oy + a[1] * u + b[1] * v - ny * deep,
                        oz + a[2] * u + b[2] * v - nz * deep, colour, sprite.getU(u), sprite.getV(1 - v),
                        OverlayTexture.NO_OVERLAY, m.light, -nx, -ny, -nz);
            }
            quads++;
        }
        return quads;
    }

    /** A pixel strewn round it, flat on the rock a little off its face, in its texel's colour; one quad. */
    private static int speck(VertexConsumer out, Speck p, Vec3 cam) {
        float nx = VeinWeb.DX[p.side()], ny = VeinWeb.DY[p.side()], nz = VeinWeb.DZ[p.side()];
        float x = (float) (p.middle().x - cam.x), y = (float) (p.middle().y - cam.y), z = (float) (p.middle().z - cam.z);
        float lift = LIFT * Math.max(1f, (float) Math.sqrt(x * x + y * y + z * z) / 16);
        int colour = grey(TONES[p.look()] * SHADE[p.side()]);
        TextureAtlasSprite sprite = SPRITES[p.look()];
        Vector3f a = p.a(), b = p.b();
        for (int j = 0; j < 4; j++) {
            float sa = j == 1 || j == 2 ? 1 : -1, sb = j >= 2 ? 1 : -1; // counter-clockwise seen from outside
            out.addVertex(x + nx * lift + a.x * sa + b.x * sb, y + ny * lift + a.y * sa + b.y * sb,
                    z + nz * lift + a.z * sa + b.z * sb, colour, sprite.getU(p.u()), sprite.getV(p.v()),
                    OverlayTexture.NO_OVERLAY, p.light(), nx, ny, nz);
        }
        return 1;
    }

    private static int grey(float tone) {
        int g = Math.min(255, Math.round(255 * tone));
        return 0xFF000000 | g << 16 | g << 8 | g;
    }

    /** What it cost, in the log, once it is over. */
    private static void told(Mend m) {
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Lair mend look at %d %d %d: %d open faces, in at side %s, %d specks, "
                        + "laid in %.2f ms; its block seen laid at %.1f ticks; %d frames drawn, %.3f ms a frame on average, "
                        + "%.3f at most, %d quads a frame on average, %d at most", m.pos.getX(), m.pos.getY(), m.pos.getZ(),
                m.faces.size(), DIRECTIONS[m.from], m.specks.size(), m.layNanos / 1e6, m.drain - AFTER_LAID, m.frames,
                m.nanos / 1e6 / Math.max(1, m.frames), m.most / 1e6, m.quads / Math.max(1, m.frames), m.quadsMost));
    }
}
