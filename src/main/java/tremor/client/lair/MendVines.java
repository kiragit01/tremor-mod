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
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import tremor.Tremor;
import tremor.client.hollow.VeinWeb;
import tremor.core.shape.FleshDrain;
import tremor.core.shape.SwallowBlots;
import tremor.network.TremorLairPayload;

/**
 * A block a world lair mends ({@code tremor.lair.LairMend#regrow}) comes back as the living thing's own (the owner,
 * 2026-11-28: «надо чтобы блок восстанавливался прям изнутри типа как вот психоз выдвигался с ближайшей стороны так с
 * этой стороны должен во все стороны блок восстанавливаться и типа изнутри заполняться»): out of the side of its cell
 * that leans on the standing rock (the one farthest from the eyes, as the Depth's refill slides out of the wall behind
 * it), a block of the lair's vine swells in every way, at first small, half in the rock and a little turned, quickly and
 * then settling, till it fills the cell; one or two smaller lumps well up beside it, each its own way. While it swells
 * the vine goes past the block's frame, the lumps out of its open side and over its edges, and flat pixels of vine lie
 * strewn round it off the block grid, so its outline is never even (the owner: «пусть за рамки блока тоже выходит и
 * типа пока восстанавливается рядом разбросанные пиксели вне сетки»); as it settles into its cell they sink back into it
 * and go. Once the block is laid under it the vine lets go texel by texel as the hollow's flesh does round a player
 * coming in ({@link FleshDrain}), its strands last. Blocks in free poses and flat pixels, its cube never stretched,
 * different every time. The server tells only where ({@link TremorLairPayload#MEND}); what comes back and when is its own
 * ({@code tremor.depth.Slides#hold}). Main and render thread.
 */
final class MendVines {
    /**
     * Ticks: the vine's swelling into the cell and its spill round it settling (before its block is laid, 28 ticks on);
     * its letting go once the block is laid, and how long after that it starts.
     */
    private static final float GROW = 21, SETTLE = 5, DRAIN = 22, AFTER_LAID = 2;
    /** The block's own lump at its biggest, past its cell (the owner, 2026-11-28: «пусть за рамки блока тоже выходит»). */
    private static final float OVER = 1.07f;
    /** A texel is dark this long before it goes (ticks). */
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

    /** A face of its cell, by side: an open one's texels in their looks and when each lets go; a closed one's all flesh. */
    private static final class Face {
        final int side, light;
        final boolean open;
        final byte[] look = new byte[256];
        /** When each texel lets go (ticks from the vine's letting go). */
        final float[] off = new float[256];

        Face(int side, int light, boolean open) {
            this.side = side;
            this.light = light;
            this.open = open;
        }
    }

    /**
     * A lump of vine swelling out of the side the vine comes from: from its start (ticks) over its time, from size
     * {@code s0} to {@code s1}, half in the rock at first and {@code e1} of its size in at the end (less than nothing:
     * out past the cell's other side); off the side's middle by (u, v) in its plane, turned about its axis. The block's
     * own ({@code main}) ends off nowhere and unturned, a little bigger than its cell, and settles to it; the others sink
     * back into it.
     */
    private record Lump(boolean main, float start, float time, float s0, float s1, float e1, float u, float v,
                        Vector3f axis, float angle) {
    }

    /** A flat pixel of vine round the cell, off the block grid: its middle and its two half sides, its texel, look, light. */
    private record Speck(Vector3f middle, Vector3f a, Vector3f b, int side, float on, float off, float u, float v,
                         byte look, int light) {
    }

    private static final class Mend {
        final ClientLevel level;
        final BlockPos pos;
        final long born;
        final Face[] faces = new Face[6];
        final List<Lump> lumps = new ArrayList<>(3);
        final List<Speck> specks = new ArrayList<>();
        /** The side the vine comes out of (a Direction's ordinal); the light it is seen in. */
        int from, light;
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
    private static final Matrix4f POSE = new Matrix4f();
    private static final Vector3f AT = new Vector3f(), NORMAL = new Vector3f();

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

    /** Its faces, the side its vine comes out of (the rock beside it farthest from the eyes) and its lumps. */
    private static Mend lay(ClientLevel level, BlockPos pos, Vec3 eye) {
        long began = System.nanoTime();
        Mend m = new Mend(level, pos);
        long seed = tremor.core.math.SeedMix.of(m.born, pos.asLong());
        RandomSource random = RandomSource.create(seed);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        byte[] going = new byte[256];
        Vec3 away = Vec3.atCenterOf(pos).subtract(eye).normalize();
        double best = -2;
        int block = 0, sky = 0;
        m.from = Direction.DOWN.ordinal();
        for (Direction d : DIRECTIONS) {
            int s = d.ordinal(), light = LevelRenderer.getLightColor(level, at.setWithOffset(pos, d));
            boolean open = !level.getBlockState(at).isSolidRender(level, at);
            Face f = m.faces[s] = new Face(s, light, open);
            if (!open) {
                Arrays.fill(f.look, FleshDrain.FLESH); // seen only while its lumps grow, as they come out of the rock
                double along = d.getStepX() * away.x + d.getStepY() * away.y + d.getStepZ() * away.z;
                if (along > best) {
                    best = along;
                    m.from = s;
                }
                continue;
            }
            block = Math.max(block, LightTexture.block(light));
            sky = Math.max(sky, LightTexture.sky(light));
            // It lets go from a point of the face of its own, its strands last (the hollow's).
            int[] u = SwallowBlots.AXIS_U[s], v = SwallowBlots.AXIS_V[s];
            double a = 0.8 * random.nextDouble() - 0.4, b = 0.8 * random.nextDouble() - 0.4;
            int go = FleshDrain.face(pos.getX(), pos.getY(), pos.getZ(), s, 16,
                    pos.getX() + 0.5 * (1 + d.getStepX()) + a * u[0] + b * v[0],
                    pos.getY() + 0.5 * (1 + d.getStepY()) + a * u[1] + b * v[1],
                    pos.getZ() + 0.5 * (1 + d.getStepZ()) + a * u[2] + b * v[2], 1, seed, FleshDrain.STRANDS, f.look, going);
            float steps = Math.max(1, (go & 255) - (go >> 8));
            for (int c = 0; c < 256; c++) {
                f.off[c] = DRAIN * (going[c] - (go >> 8)) / steps;
            }
            specks(m, level, pos, s, random, at);
        }
        m.light = LightTexture.pack(block, sky);
        // The block itself, from off the side's middle into the whole cell; one or two smaller lumps beside it that
        // well out past its other side and its edges (the owner: past the block's frame), then sink back into it.
        m.lumps.add(lump(random, true, 0, GROW, 0.1f, OVER, 0, 0.25f, 10 + 10 * random.nextFloat()));
        for (int k = 1 + random.nextInt(2); k > 0; k--) {
            m.lumps.add(lump(random, false, 1 + 4 * random.nextFloat(), 11 + 6 * random.nextFloat(), 0.08f,
                    0.45f + 0.25f * random.nextFloat(), -0.5f - 0.3f * random.nextFloat(), 0.35f, 15 + 15 * random.nextFloat()));
        }
        m.layNanos = System.nanoTime() - began;
        return m;
    }

    private static Lump lump(RandomSource random, boolean main, float start, float time, float s0, float s1, float e1,
                             float off, float degrees) {
        Vector3f axis = new Vector3f(random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f);
        if (axis.lengthSquared() < 1e-4f) {
            axis.set(0, 1, 0);
        }
        return new Lump(main, start, time, s0, s1, e1, off * (2 * random.nextFloat() - 1), off * (2 * random.nextFloat() - 1),
                axis.normalize(), (float) Math.toRadians(degrees) * (random.nextBoolean() ? 1 : -1));
    }

    /**
     * Flat pixels of vine strewn over the rock round open face {@code s}, in its plane, thicker by the cell (the owner,
     * 2026-11-28: «рядом разбросанные пиксели вне сетки ... да бы не было ровного контура»): each where it falls, turned
     * its own way and of its own size, so on no grid; each comes as the vine swells and goes as it settles.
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
                    1 + 0.75f * GROW * random.nextFloat(), GROW - 2 + (SETTLE + 1) * random.nextFloat(),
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
                    || !event.getFrustum().isVisible(new AABB(m.pos).inflate(0.5))) {
                continue;
            }
            int quads = Float.isNaN(m.drain) ? grow(out, m, now, cam) : drain(out, m, now - m.drain, cam);
            long spent = System.nanoTime() - began;
            m.frames++;
            m.nanos += spent;
            m.most = Math.max(m.most, spent);
            m.quads += quads;
            m.quadsMost = Math.max(m.quadsMost, quads);
        }
        // Over the web (LairVeins: drawn before, its texels less far off their faces, its bias -4), and over the block
        // laid under the vine till it lets go.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -6f);
        buffers.endBatch(RenderType.solid());
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
    }

    /**
     * Its lumps at {@code now} (ticks from its start), each a whole block of vine in its own pose, and the pixels strewn
     * round it; quads.
     */
    private static int grow(VertexConsumer out, Mend m, float now, Vec3 cam) {
        int quads = 0;
        int[] n = {VeinWeb.DX[m.from], VeinWeb.DY[m.from], VeinWeb.DZ[m.from]};
        int[] u = SwallowBlots.AXIS_U[m.from], v = SwallowBlots.AXIS_V[m.from];
        float settle = Math.max(0, Math.min(1, (now - GROW) / SETTLE));
        settle = settle * settle * (3 - 2 * settle);
        for (Lump l : m.lumps) {
            float x = Math.min(1, (now - l.start()) / l.time());
            if (x <= 0 || !l.main() && settle >= 1) {
                continue; // not yet; or sunk into the block, whole by now
            }
            float ease = 1 - (float) Math.pow(1 - x, 2.2), s = l.s0() + (l.s1() - l.s0()) * ease;
            float e = 0.5f + (l.e1() - 0.5f) * ease, off = 1 - ease, angle = l.angle() * (1 - ease);
            if (l.main()) {
                s += (1 - s) * settle; // its spill past the cell goes as it settles into it
            } else {
                s += (0.15f - s) * settle; // sinks back into the block, toward the side it came out of
                e += (0.5f - e) * settle;
                off = 1 - settle;
                angle = l.angle() * (1 - 0.5f * ease) * (1 - settle);
            }
            // Its side toward the rock it comes out of stays at that side (half in it at first); off the side's middle.
            float d = 0.5f - s * (0.5f - e);
            POSE.translation((float) (m.pos.getX() - cam.x) + 0.5f + n[0] * d + (u[0] * l.u() + v[0] * l.v()) * off,
                            (float) (m.pos.getY() - cam.y) + 0.5f + n[1] * d + (u[1] * l.u() + v[1] * l.v()) * off,
                            (float) (m.pos.getZ() - cam.z) + 0.5f + n[2] * d + (u[2] * l.u() + v[2] * l.v()) * off)
                    .rotate(new Quaternionf().rotationAxis(angle, l.axis())).scale(s).translate(-0.5f, -0.5f, -0.5f);
            for (Face f : m.faces) {
                quads += texels(out, f, Float.NEGATIVE_INFINITY, 0, 0, 0, 0, m.light, POSE);
            }
        }
        for (Speck p : m.specks) {
            if (now >= p.on() && now < p.off()) {
                quads += speck(out, p, cam);
            }
        }
        return quads;
    }

    /** A pixel strewn round it, flat on the rock a little off its face, in its texel's colour; one quad. */
    private static int speck(VertexConsumer out, Speck p, Vec3 cam) {
        float nx = VeinWeb.DX[p.side()], ny = VeinWeb.DY[p.side()], nz = VeinWeb.DZ[p.side()];
        float x = (float) (p.middle().x - cam.x), y = (float) (p.middle().y - cam.y), z = (float) (p.middle().z - cam.z);
        float lift = LIFT * Math.max(1f, (float) Math.sqrt(x * x + y * y + z * z) / 16);
        int g = Math.min(255, Math.round(255 * TONES[p.look()] * SHADE[p.side()]));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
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

    /** Its vine letting go {@code since} ticks after its start on the block laid, on its open faces; quads. */
    private static int drain(VertexConsumer out, Mend m, float since, Vec3 cam) {
        double ox = m.pos.getX() - cam.x, oy = m.pos.getY() - cam.y, oz = m.pos.getZ() - cam.z;
        int quads = 0;
        for (Face f : m.faces) {
            int s = f.side;
            double cx = ox + 0.5 + 0.5 * VeinWeb.DX[s], cy = oy + 0.5 + 0.5 * VeinWeb.DY[s], cz = oz + 0.5 + 0.5 * VeinWeb.DZ[s];
            if (!f.open || cx * VeinWeb.DX[s] + cy * VeinWeb.DY[s] + cz * VeinWeb.DZ[s] > 0.01) {
                continue; // under the rock beside it, or turned away from the camera
            }
            float lift = LIFT * Math.max(1f, (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / 16);
            quads += texels(out, f, since, ox, oy, oz, lift, f.light, null);
        }
        return quads;
    }

    /**
     * The texels of face {@code f} still there {@code since} ticks after the vine began to let go (-infinity: all of
     * them), in as few rectangles as can be: on the block at (ox, oy, oz) from the camera {@code lift} off it, or on a
     * lump in {@code pose} (from its unit block to the camera's); quads.
     */
    private static int texels(VertexConsumer out, Face f, float since, double ox, double oy, double oz, float lift,
                              int light, Matrix4f pose) {
        Arrays.fill(ROWS, 0);
        for (int c = 0; c < 256; c++) {
            float left = f.off[c] - since; // till it goes
            if (left > 0) {
                ROWS[(left < FRINGE ? FleshDrain.DARK : f.look[c]) * 16 + (c >> 4)] |= 1 << (c & 15);
            }
        }
        int quads = 0;
        for (int look = 0; look < TEXTURES.length; look++) {
            int n = SwallowBlots.rects(ROWS, look * 16, RECTS);
            for (int i = 0; i < n; i++) {
                quad(out, f, RECTS, 4 * i, ox, oy, oz, lift, look, light, pose);
            }
            quads += n;
        }
        return quads;
    }

    /**
     * The texels {@code r[i]..r[i + 3]} ({u0, v0, u1, v1}) of face {@code f} in the texture's own pixels there, as the
     * hollow's flesh is, drawn out past the face's edges by the lift (as the web's are) so that faces meet at the block's
     * edges: on the block at (ox, oy, oz) from the camera, {@code lift} off it, or on a lump in {@code pose}.
     */
    private static void quad(VertexConsumer out, Face f, int[] r, int i, double ox, double oy, double oz, float lift,
                             int look, int light, Matrix4f pose) {
        int s = f.side;
        int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
        float nx = VeinWeb.DX[s], ny = VeinWeb.DY[s], nz = VeinWeb.DZ[s], over = lift + 0.001f;
        if (pose != null) {
            pose.transformDirection(NORMAL.set(nx, ny, nz)).normalize();
        } else {
            NORMAL.set(nx, ny, nz);
        }
        int g = Math.min(255, Math.round(255 * TONES[look] * SHADE[s]));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        TextureAtlasSprite sprite = SPRITES[look];
        for (int j = 0; j < 4; j++) {
            int ru = j == 1 || j == 2 ? r[i + 2] : r[i], rv = j >= 2 ? r[i + 3] : r[i + 1];
            float u = ru / 16f, v = rv / 16f;
            float pu = u + (ru == 0 ? -over : ru == 16 ? over : 0), pv = v + (rv == 0 ? -over : rv == 16 ? over : 0);
            AT.set(o[0] + a[0] * pu + b[0] * pv + nx * lift, o[1] + a[1] * pu + b[1] * pv + ny * lift,
                    o[2] + a[2] * pu + b[2] * pv + nz * lift);
            if (pose != null) {
                pose.transformPosition(AT);
            } else {
                AT.add((float) ox, (float) oy, (float) oz);
            }
            out.addVertex(AT.x, AT.y, AT.z, colour, sprite.getU(u), sprite.getV(1 - v), OverlayTexture.NO_OVERLAY, light,
                    NORMAL.x, NORMAL.y, NORMAL.z);
        }
    }

    /** What it cost, in the log, once it is over. */
    private static void told(Mend m) {
        int open = (int) Arrays.stream(m.faces).filter(f -> f.open).count();
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Lair mend look at %d %d %d: %d open faces, out of side %s, %d lumps, "
                        + "laid in %.2f ms; its block seen laid at %.1f ticks; %d frames drawn, %.3f ms a frame on average, "
                        + "%.3f at most, %d quads a frame on average, %d at most", m.pos.getX(), m.pos.getY(), m.pos.getZ(),
                open, DIRECTIONS[m.from], m.lumps.size(), m.layNanos / 1e6, m.drain - AFTER_LAID, m.frames,
                m.nanos / 1e6 / Math.max(1, m.frames), m.most / 1e6, m.quads / Math.max(1, m.frames), m.quadsMost));
    }
}
