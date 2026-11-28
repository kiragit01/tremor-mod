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
import tremor.Tremor;
import tremor.client.hollow.VeinWeb;
import tremor.core.shape.FleshDrain;
import tremor.core.shape.SwallowBlots;
import tremor.network.TremorLairPayload;

/**
 * A block a world lair mends ({@code tremor.lair.LairMend#regrow}) comes back as the living thing's own (the owner,
 * 2026-11-28: «я бы хотел типа чтобы блок с каждой грани попиксельно восстанавливался в лозу и после уже в блок
 * превращался»): each of its open faces fills with the lair's vine texel by texel, ragged, each from a point of its own,
 * till the whole block stands as vine; once its block is laid under it, the vine lets go texel by texel as the hollow's
 * flesh does round a player coming into it ({@link FleshDrain}), its strands last. Flat texels just off the faces,
 * different every time. The server tells only where ({@link TremorLairPayload#MEND}); what comes back and when is its
 * own ({@code tremor.depth.Slides#hold}). Main and render thread.
 */
final class MendVines {
    /**
     * Ticks: when the vine starts on its faces and how long it takes to cover them; how long it takes to let go once the
     * block is laid, and how long after that it starts (the block's section drawn by then).
     */
    private static final float START = 1, GATHER = 18, DRAIN = 22, AFTER_LAID = 2;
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

    /** One of its block's open faces. */
    private static final class Face {
        final int side, light;
        final byte[] look = new byte[256];
        /** When each texel comes (ticks from the start) and goes (ticks from the vine's letting go). */
        final float[] on = new float[256], off = new float[256];

        Face(int side, int light) {
            this.side = side;
            this.light = light;
        }
    }

    private static final class Mend {
        final ClientLevel level;
        final BlockPos pos;
        final long born;
        final List<Face> faces = new ArrayList<>(6);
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
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            MENDS.add(lay(level, BlockPos.containing(p.x(), p.y(), p.z())));
        }
    }

    static void forget() {
        MENDS.clear();
    }

    /** Its open faces, each texel's coming and going worked out once. */
    private static Mend lay(ClientLevel level, BlockPos pos) {
        long began = System.nanoTime();
        Mend m = new Mend(level, pos);
        long seed = tremor.core.math.SeedMix.of(m.born, pos.asLong());
        RandomSource random = RandomSource.create(seed);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        byte[] going = new byte[256], coming = new byte[256], unused = new byte[256];
        for (Direction d : DIRECTIONS) {
            if (level.getBlockState(at.setWithOffset(pos, d)).isSolidRender(level, at)) {
                continue;
            }
            int s = d.ordinal();
            Face f = new Face(s, LevelRenderer.getLightColor(level, at));
            // A point of the face of its own: the vine comes from about there, and lets go from there.
            int[] u = SwallowBlots.AXIS_U[s], v = SwallowBlots.AXIS_V[s];
            double a = 0.8 * random.nextDouble() - 0.4, b = 0.8 * random.nextDouble() - 0.4;
            double px = pos.getX() + 0.5 * (1 + d.getStepX()) + a * u[0] + b * v[0];
            double py = pos.getY() + 0.5 * (1 + d.getStepY()) + a * u[1] + b * v[1];
            double pz = pos.getZ() + 0.5 * (1 + d.getStepZ()) + a * u[2] + b * v[2];
            // Coming, texel by texel all over it (the hollow's pixels, most of it each texel's own lot); going, a front
            // from the point with its strands last (the hollow's strands).
            int come = FleshDrain.face(pos.getX(), pos.getY(), pos.getZ(), s, 16, px, py, pz, 3, ~seed,
                    FleshDrain.PIXELS, unused, coming);
            int go = FleshDrain.face(pos.getX(), pos.getY(), pos.getZ(), s, 16, px, py, pz, 1, seed,
                    FleshDrain.STRANDS, f.look, going);
            float comeSteps = Math.max(1, (come & 255) - (come >> 8)), goSteps = Math.max(1, (go & 255) - (go >> 8));
            for (int c = 0; c < 256; c++) {
                f.on[c] = START + GATHER * (coming[c] - (come >> 8)) / comeSteps;
                f.off[c] = DRAIN * (going[c] - (go >> 8)) / goSteps;
            }
            m.faces.add(f);
        }
        m.layNanos = System.nanoTime() - began;
        return m;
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
            if (cam.distanceToSqr(Vec3.atCenterOf(m.pos)) > FAR * FAR || !event.getFrustum().isVisible(new AABB(m.pos))) {
                continue;
            }
            int quads = draw(out, m, now, cam);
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

    /** Its texels shown at {@code now} (ticks from its start); quads. */
    private static int draw(VertexConsumer out, Mend m, float now, Vec3 cam) {
        float since = Float.isNaN(m.drain) ? Float.NEGATIVE_INFINITY : now - m.drain;
        double ox = m.pos.getX() - cam.x, oy = m.pos.getY() - cam.y, oz = m.pos.getZ() - cam.z;
        int quads = 0;
        for (Face f : m.faces) {
            int s = f.side;
            double cx = ox + 0.5 + 0.5 * VeinWeb.DX[s], cy = oy + 0.5 + 0.5 * VeinWeb.DY[s], cz = oz + 0.5 + 0.5 * VeinWeb.DZ[s];
            if (cx * VeinWeb.DX[s] + cy * VeinWeb.DY[s] + cz * VeinWeb.DZ[s] > 0.01) {
                continue; // turned away from the camera
            }
            Arrays.fill(ROWS, 0);
            boolean any = false;
            for (int c = 0; c < 256; c++) {
                float left = f.off[c] - since; // till it goes
                if (now < f.on[c] || left <= 0) {
                    continue;
                }
                byte look = now - f.on[c] < FRINGE || left < FRINGE ? FleshDrain.DARK : f.look[c];
                ROWS[look * 16 + (c >> 4)] |= 1 << (c & 15);
                any = true;
            }
            if (!any) {
                continue;
            }
            float lift = LIFT * Math.max(1f, (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / 16);
            for (int look = 0; look < TEXTURES.length; look++) {
                int n = SwallowBlots.rects(ROWS, look * 16, RECTS);
                for (int i = 0; i < n; i++) {
                    quad(out, f, RECTS, 4 * i, ox, oy, oz, lift, look);
                }
                quads += n;
            }
        }
        return quads;
    }

    /**
     * The texels {@code r[i]..r[i + 3]} ({u0, v0, u1, v1}) of face {@code f}, its block at (ox, oy, oz) from the camera,
     * {@code lift} off it, in the texture's own pixels there, as the hollow's flesh is; drawn out past the face's edges
     * by the lift, as the web's are, so that faces meet at the block's edges.
     */
    private static void quad(VertexConsumer out, Face f, int[] r, int i, double ox, double oy, double oz, float lift,
                             int look) {
        int s = f.side;
        int[] o = SwallowBlots.ORIGIN[s], a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
        float nx = VeinWeb.DX[s], ny = VeinWeb.DY[s], nz = VeinWeb.DZ[s], over = lift + 0.001f;
        int g = Math.min(255, Math.round(255 * TONES[look] * SHADE[s]));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        TextureAtlasSprite sprite = SPRITES[look];
        for (int j = 0; j < 4; j++) {
            int ru = j == 1 || j == 2 ? r[i + 2] : r[i], rv = j >= 2 ? r[i + 3] : r[i + 1];
            float u = ru / 16f, v = rv / 16f;
            float pu = u + (ru == 0 ? -over : ru == 16 ? over : 0), pv = v + (rv == 0 ? -over : rv == 16 ? over : 0);
            out.addVertex((float) (ox + o[0] + a[0] * pu + b[0] * pv + nx * lift),
                    (float) (oy + o[1] + a[1] * pu + b[1] * pv + ny * lift),
                    (float) (oz + o[2] + a[2] * pu + b[2] * pv + nz * lift), colour, sprite.getU(u), sprite.getV(1 - v),
                    OverlayTexture.NO_OVERLAY, f.light, nx, ny, nz);
        }
    }

    /** What it cost, in the log, once it is over. */
    private static void told(Mend m) {
        Tremor.LOGGER.info(String.format(Locale.ROOT, "Lair mend look at %d %d %d: %d open faces, laid in %.2f ms; its block "
                        + "seen laid at %.1f ticks; %d frames drawn, %.3f ms a frame on average, %.3f at most, %d quads a "
                        + "frame on average, %d at most", m.pos.getX(), m.pos.getY(), m.pos.getZ(), m.faces.size(),
                m.layNanos / 1e6, m.drain - AFTER_LAID, m.frames, m.nanos / 1e6 / Math.max(1, m.frames), m.most / 1e6,
                m.quads / Math.max(1, m.frames), m.quadsMost));
    }
}
