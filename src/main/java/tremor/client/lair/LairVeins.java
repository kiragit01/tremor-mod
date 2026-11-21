package tremor.client.lair;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import tremor.Tremor;
import tremor.block.LairHeartBlock;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.LairShape;
import tremor.core.lair.VeinMesh;

/**
 * Draws the veins and the heart of the lairs in the world this client knows ({@link WorldLairClient}). The veins
 * are not blocks: they are strands of the creature's flesh a texel or a few wide, drawn on the world's pixel grid
 * just off the real faces of the lair's floors, steps, walls and domes (as {@link LairPaint} draws the oil), each
 * texel taking the flesh texture's own pixel where it lies; they run unbroken from the heart's socket through every
 * passage and cave to every sleeper, over every step on the way, thinning as they go, a twig off them here and
 * there. On each beat of the heart a pulse runs out along them from the heart, at {@link #SPEED}: the texels it is
 * passing are lit (drawn at full light in the lit texture, its tail dimming), hard pixels, no glow. So whoever
 * walks against the pulse comes to the heart, and where a strand ends a sleeper lies.
 * <p>
 * Where every strand runs follows from the lair's shape ({@link LairShape#veins}); the texels are worked out once a
 * lair ({@link VeinMesh}), kept by the face they lie on, and drawn only near the camera; a face whose block is gone
 * or covered (the lair closing) is left out. The heart is drawn here too, since it beats by the same clock: the
 * node in a clump of flesh, swelling with each beat. Render thread.
 */
public final class LairVeins {
    private static final ResourceLocation FLESH = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/lair_vein"),
            DIM = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/lair_vein_dim"),
            LIT = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/lair_vein_lit");
    /** The pulse runs out along the veins this fast (blocks a second). */
    public static final double SPEED = 8;
    /** Its lit head and its dimming tail are this long (blocks). */
    private static final float HEAD = 10 / 16f, TAIL = 34 / 16f;
    /** Veins farther than this from the camera are not drawn (blocks); the same, for the heart. */
    private static final double FAR = 72;
    /** How far a texel lies out of its face (blocks), more far off, as the lair's stain. */
    private static final float LIFT = 0.002f, LIFT_DISTANCE = 16;
    /** A face is looked at again (is its block there, is it open, what light falls on it) every this many frames. */
    private static final int LOOK_EVERY = 20;
    /** A strand's rim keeps this much of the flesh's colour (its middle all of it): it reads as a vessel, not a stripe. */
    private static final float RIM = 0.55f;

    private static int frame;
    private static final float[] shade = new float[6];

    private LairVeins() {
    }

    // ---- drawing ----

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || WorldLairClient.KNOWN.isEmpty()
                || mc.level == null) {
            return;
        }
        frame++;
        double now = mc.level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite flesh = atlas.getSprite(FLESH), dim = atlas.getSprite(DIM), lit = atlas.getSprite(LIT);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = mc.level.getShade(d, true);
        }
        Vec3 cam = event.getCamera().getPosition();
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity();
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands (as the lair's stain is, and why).
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        Matrix4f m = event.getModelViewMatrix();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        long began = System.nanoTime();
        int quads = 0;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != mc.level || !known.near(cam.x, cam.y, cam.z, FAR)) {
                continue;
            }
            VeinMesh mesh = known.veins();
            if (mesh == null) {
                continue; // still being worked out
            }
            int cx = (int) Math.floor(cam.x - known.x) >> 4, cy = (int) Math.floor(cam.y - known.y) >> 4,
                    cz = (int) Math.floor(cam.z - known.z) >> 4, reach = (int) Math.ceil(FAR / 16);
            for (int x = cx - reach; x <= cx + reach; x++) {
                for (int y = cy - reach; y <= cy + reach; y++) {
                    for (int z = cz - reach; z <= cz + reach; z++) {
                        List<VeinMesh.Face> faces = mesh.cells.get(LairShape.key(x, y, z));
                        if (faces == null) {
                            continue;
                        }
                        for (VeinMesh.Face face : faces) {
                            quads += draw(out, m, mc.level, known, face, now, cam, flesh, dim, lit, pos);
                        }
                    }
                }
            }
            heart(out, m, mc.level, known, now, cam);
        }
        buffers.endBatch(RenderType.solid());
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
        WorldLairClient.drawn(quads, System.nanoTime() - began);
    }

    /** One face's texels: as its few rectangles while no pulse is on it, texel by texel while one passes. */
    private static int draw(VertexConsumer out, Matrix4f m, ClientLevel level, WorldLairClient.Known known, VeinMesh.Face face,
                            double now, Vec3 cam, TextureAtlasSprite flesh, TextureAtlasSprite dim, TextureAtlasSprite lit,
                            BlockPos.MutableBlockPos pos) {
        int wx = known.x + face.x, wy = known.y + face.y, wz = known.z + face.z;
        double ox = wx - cam.x, oy = wy - cam.y, oz = wz - cam.z, far = ox * ox + oy * oy + oz * oz;
        if (far > FAR * FAR) {
            return 0;
        }
        Direction d = Direction.from3DDataValue(face.side);
        if (frame - face.looked >= LOOK_EVERY) {
            face.looked = frame - (int) (Math.floorMod(BlockPos.asLong(wx, wy, wz) * 31, LOOK_EVERY));
            boolean solid = level.getBlockState(pos.set(wx, wy, wz)).isSolidRender(level, pos);
            pos.set(wx + d.getStepX(), wy + d.getStepY(), wz + d.getStepZ());
            face.shown = solid && !level.getBlockState(pos).isSolidRender(level, pos);
            face.light = LevelRenderer.getLightColor(level, pos);
        }
        if (!face.shown) {
            return 0;
        }
        float off = LIFT * Math.max(1f, (float) Math.sqrt(far) / LIFT_DISTANCE);
        // The pulses on this face, if any: the latest beat whose pulse has come this far, and how long ago it passed.
        double ticksPerBlock = 20 / SPEED;
        double sinceNear = known.sinceBeat(now - face.least * ticksPerBlock);
        if (sinceNear * SPEED / 20 > TAIL + (face.most - face.least)) {
            int n = 0;
            for (int i = 0; i < face.middle.length; i += 4) {
                quad(out, m, face.side, ox, oy, oz, face.middle[i], face.middle[i + 1], face.middle[i + 2],
                        face.middle[i + 3], off, face.light, 1, flesh);
                n++;
            }
            for (int i = 0; i < face.rim.length; i += 4) {
                quad(out, m, face.side, ox, oy, oz, face.rim[i], face.rim[i + 1], face.rim[i + 2], face.rim[i + 3], off,
                        face.light, RIM, flesh);
                n++;
            }
            return n;
        }
        for (int i = 0; i < face.count; i++) {
            int u = face.cells[i] & 15, v = face.cells[i] >> 4 & 15;
            boolean middle = (face.cells[i] & 256) != 0;
            // How far behind the pulse's front this texel is (blocks); beyond the tail it is dark again.
            double behind = known.sinceBeat(now - face.arcs[i] * ticksPerBlock) * SPEED / 20;
            if (behind < HEAD) {
                quad(out, m, face.side, ox, oy, oz, u, v, u + 1, v + 1, off, LightTexture.FULL_BRIGHT, 1, middle ? lit : dim);
            } else if (behind < TAIL) {
                quad(out, m, face.side, ox, oy, oz, u, v, u + 1, v + 1, off, middle ? LightTexture.FULL_BRIGHT : face.light,
                        middle ? 1 : RIM, middle ? dim : flesh);
            } else {
                quad(out, m, face.side, ox, oy, oz, u, v, u + 1, v + 1, off, face.light, middle ? 1 : RIM, flesh);
            }
        }
        return face.count;
    }

    /**
     * The texels {@code u0..u1, v0..v1} of face {@code side} of the block at (ox, oy, oz) from the camera, {@code off}
     * off the face, in the texture's own pixels there, its colour times {@code tone}. A top's or an underside's u runs
     * along x and its v along z; a side's v runs up, its u along x (north, south) or z (west, east).
     */
    private static void quad(VertexConsumer out, Matrix4f m, int side, double ox, double oy, double oz, int u0, int v0,
                             int u1, int v1, float off, int light, float tone, TextureAtlasSprite sprite) {
        Direction d = Direction.from3DDataValue(side);
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        int g = Math.min(255, Math.round(255 * shade[side] * tone));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        // Counter-clockwise seen from outside: the corners in turn, or the other way round, by the face.
        boolean turned = side == 1 || side == 2 || side == 5;
        for (int j = 0; j < 4; j++) {
            int k = turned ? 3 - j : j;
            float u = (k == 1 || k == 2 ? u1 : u0) / 16f, v = (k >= 2 ? v1 : v0) / 16f;
            double x, y, z;
            switch (side) {
                case 0 -> { // down
                    x = u;
                    y = -off;
                    z = v;
                }
                case 1 -> { // up
                    x = u;
                    y = 1 + off;
                    z = v;
                }
                case 2 -> { // north
                    x = u;
                    y = v;
                    z = -off;
                }
                case 3 -> { // south
                    x = u;
                    y = v;
                    z = 1 + off;
                }
                case 4 -> { // west
                    x = -off;
                    y = v;
                    z = u;
                }
                default -> { // east
                    x = 1 + off;
                    y = v;
                    z = u;
                }
            }
            out.addVertex(m, (float) (ox + x), (float) (oy + y), (float) (oz + z)).setColor(colour)
                    .setUv(sprite.getU(u), sprite.getV(v)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(nx, ny, nz);
        }
    }

    // ---- the heart ----

    /**
     * The heart's lumps {x, y, z from the foot of its block's middle, size, turn, tilt, ticks after the beat}: its
     * body, a chamber on its shoulder and one low at its side, another at its foot, and stubs of vessels on top.
     */
    /** The heart torn off bursts apart over this many ticks. */
    private static final double TEAR_TICKS = 8;
    private static final float[][] HEART = {
            {0, 0.52f, 0, 0.92f, 0.6f, 0.15f, 0},
            {0.36f, 0.88f, 0.12f, 0.58f, 1.9f, -0.3f, 1.5f},
            {-0.34f, 0.3f, -0.26f, 0.54f, 2.7f, 0.35f, 1},
            {0.1f, 0.2f, 0.42f, 0.44f, 0.2f, -0.2f, 2},
            {-0.2f, 1.13f, -0.12f, 0.3f, 1.1f, 0.5f, 2.5f},
            {0.26f, 1.27f, -0.06f, 0.22f, 2.2f, -0.4f, 3},
            {-0.42f, 0.84f, 0.3f, 0.26f, 0.9f, 0.3f, 2},
    };

    /**
     * The heart, where the lair's heart block stands: a clump of the creature's flesh half again as big as a block,
     * a body with chambers grown on it (the node's own veined flesh) and stubs of vessels over it, drawn at full
     * light: it glows of itself (the one light of the cave is the block's). With each beat the body swells and flashes lit and the beat runs on over the other
     * lumps a tick or two after it (a double beat while it sleeps), as the socket's flesh under it flashes. Torn off
     * (its block gone), its lumps fly apart and shrink to nothing over {@link #TEAR_TICKS}.
     */
    private static void heart(VertexConsumer out, Matrix4f m, ClientLevel level, WorldLairClient.Known known, double now,
                              Vec3 cam) {
        int[] at = known.shape().heartAt;
        BlockPos pos = new BlockPos(known.x + at[0], known.y + at[1], known.z + at[2]);
        if (!level.isLoaded(pos)) {
            return;
        }
        BlockState heart = level.getBlockState(pos);
        if (heart.is(TremorBlocks.LAIR_HEART.get())) {
            known.heart = heart;
            known.tornAt = Double.NaN;
        } else if (known.heart != null && Double.isNaN(known.tornAt)) {
            known.tornAt = now; // torn off: it bursts apart, as a small one struck
        }
        double torn = Double.isNaN(known.tornAt) ? 0 : (now - known.tornAt) / TEAR_TICKS;
        if (known.heart == null || torn >= 1) {
            return;
        }
        heart = known.heart;
        double since = known.sinceBeat(now);
        boolean twice = known.period >= 24;
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        PoseStack pose = new PoseStack();
        pose.mulPose(m);
        pose.translate(pos.getX() + 0.5 - cam.x, pos.getY() - cam.y, pos.getZ() + 0.5 - cam.z);
        pose.mulPose(Axis.YP.rotation((known.seed & 255) / 255f * 6.283f)); // each lair's turned its own way
        for (int i = 0; i < HEART.length; i++) {
            float[] lump = HEART[i];
            double swell = Math.min(1, thump(since - lump[6]) + (twice ? 0.7 * thump(since - lump[6] - 6) : 0));
            // Its body and chambers are the node's own flesh, dark, its veins alive (the heart block's model for how
            // fast it beats); the stubs dull flesh; all of it flashes lit flesh while the beat is on it.
            BlockState flesh = swell > 0.4 ? TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(LairVeinBlock.PULSE, 1)
                    : i < 4 ? heart : TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(LairVeinBlock.PULSE, 2);
            float size = lump[3] * (1 + 0.13f * (float) swell) * (float) (1 - torn);
            double apart = (1 + 0.1 * swell) * (1 + 2.5 * torn); // torn off: its lumps fly apart and shrink to nothing
            pose.pushPose();
            pose.translate(lump[0] * apart, lump[1] + 0.03 * swell + torn * (1.2 - 1.6 * torn), lump[2] * apart);
            pose.mulPose(Axis.YP.rotation(lump[4]));
            pose.mulPose(Axis.XP.rotation(lump[5]));
            pose.scale(size, size, size);
            pose.translate(-0.5, -0.5, -0.5);
            cube(out, pose.last(), dispatcher.getBlockModel(flesh), flesh, LightTexture.FULL_BRIGHT);
            pose.popPose();
        }
    }

    /** How far a beat's swelling stands {@code ticks} after it: up at once, sinking back over a few ticks. */
    private static double thump(double ticks) {
        return ticks < 0 ? 0 : ticks < 1.5 ? ticks / 1.5 : Math.exp(-(ticks - 1.5) / 2.6);
    }

    /** A block's model as it is, each face shaded as a block's face that way is. */
    private static void cube(VertexConsumer out, PoseStack.Pose pose, BakedModel model, BlockState state, int light) {
        RandomSource random = RandomSource.create(42);
        for (int f = 0; f <= 6; f++) {
            Direction d = f < 6 ? Direction.from3DDataValue(f) : null;
            float tone = d == null ? 1 : shade[f];
            random.setSeed(42);
            for (var quad : model.getQuads(state, d, random, ModelData.EMPTY, RenderType.solid())) {
                out.putBulkData(pose, quad, tone, tone, tone, 1, light, OverlayTexture.NO_OVERLAY);
            }
        }
    }
}
