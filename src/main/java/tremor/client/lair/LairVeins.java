package tremor.client.lair;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.Util;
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
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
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
import tremor.core.shape.SwallowBlots;
import tremor.client.hollow.PathMap;
import tremor.client.hollow.VeinWeb;

/**
 * Draws the veins and the heart of the lairs in the world this client knows ({@link WorldLairClient}). The veins are
 * the creature's web ({@link VeinMesh}, the hollow's web) over every face of the lair's rock, the descent, the
 * passages, the caves and their domes alike: hard pixels on the world's grid just off the real faces, each texel taking
 * the flesh texture's own pixel where it lies, lit by the place's own light. On each beat of the heart its light runs
 * out through the web from the heart by way, at {@link #SPEED}, into every passage and cave: the texels it is passing
 * are lit (the lit texture at full light, its tail sparser and dimmer, fainter far from the heart), each strand a
 * little out of step; so the way shows only in where the light comes from. Where the ground breathes (a sleeper's
 * swelling, the small ones rising) the web lies on the copy of its block, moved and grown as the copy is, never under
 * it. Drawn only where the eyes can see it: in the camera's sight, facing it, and not behind rock (a cell of the lair
 * much farther from the player by its ways than in a straight line); a face whose block is gone or covered (the lair
 * closing) is left out. The heart is drawn here too, since it beats by the same clock: the node in a clump of flesh,
 * swelling with each beat. Render thread.
 */
public final class LairVeins {
    private static final ResourceLocation FLESH = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/lair_vein"),
            DIM = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/lair_vein_dim"),
            LIT = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/lair_vein_lit");
    /** The pulse runs out along the veins this fast (blocks a second). */
    public static final double SPEED = 8;
    /** A beat's light, its head and its tail, is this long (blocks). */
    private static final float TAIL = 2.4f;
    /** The beat's light is drawn this far from the camera at most (blocks); the web at rest this far, its dark texels this far. */
    private static final double FAR = 72, REST_FAR = 20, RIM_FAR = 12;
    /** How far a texel lies out of its face (blocks), more far off, as the lair's stain. */
    private static final float LIFT = 0.003f, LIFT_DISTANCE = 16;
    /** A face is looked at again (is its block there, is it open, what light falls on it) every this many frames. */
    private static final int LOOK_EVERY = 20;
    /** A strand's dark texels keep this much of the flesh's colour (its bright ones all of it). */
    private static final float RIM = 0.55f;
    /**
     * What the eyes can see: the ways of the lair the player is in or near are walked from the player's cell (or the
     * nearest of its air within {@link #SEE_REACH} blocks) this far round, on a worker; a cell is behind rock when its
     * way is longer than {@link #SEE_RATIO} times the straight line to it, and a little more.
     */
    private static final int SEE_XZ = 32, SEE_Y = 16, SEE_REACH = 24;
    private static final double SEE_RATIO = 1.45, SEE_SLACK = 2.5;

    private static int frame;
    private static long logNanos, logMost, logQuads, logFrames;
    private static final float[] shade = new float[6];
    private static final List<java.lang.management.GarbageCollectorMXBean> COLLECTORS =
            java.lang.management.ManagementFactory.getGarbageCollectorMXBeans();
    /** The ways round the player: of which lair, the walk, how far its start is from the player, and the next one. */
    private static WorldLairClient.Known seenIn;
    private static PathMap seen;
    private static double seenGap;
    private static CompletableFuture<Object[]> seeing;
    private static int seenX = Integer.MIN_VALUE, seenY, seenZ;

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
        see(mc.level, cam);
        Frustum frustum = event.getFrustum();
        // The web drawn as it is under the frame's matrix; the hearts below under their own (as the lair's stain is).
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands (as the lair's stain is, and why).
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        Matrix4f m = event.getModelViewMatrix();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        long began = System.nanoTime(), collections = collections();
        int quads = 0;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != mc.level || !known.near(cam.x, cam.y, cam.z, FAR)) {
                continue;
            }
            VeinMesh mesh = known.veins();
            if (mesh == null) {
                continue; // still being worked out
            }
            PathMap ways = seenIn == known ? seen : null;
            int cx = (int) Math.floor(cam.x - known.x) >> 4, cy = (int) Math.floor(cam.y - known.y) >> 4,
                    cz = (int) Math.floor(cam.z - known.z) >> 4, reach = (int) Math.ceil(FAR / 16);
            for (int x = cx - reach; x <= cx + reach; x++) {
                for (int y = cy - reach; y <= cy + reach; y++) {
                    for (int z = cz - reach; z <= cz + reach; z++) {
                        List<VeinMesh.Face> faces = mesh.cells.get(LairShape.key(x, y, z));
                        if (faces == null || !frustum.isVisible(new AABB(known.x + 16 * x - 1, known.y + 16 * y - 1,
                                known.z + 16 * z - 1, known.x + 16 * x + 17, known.y + 16 * y + 17,
                                known.z + 16 * z + 17))) {
                            continue;
                        }
                        for (VeinMesh.Face face : faces) {
                            quads += draw(out, mc.level, known, face, now, cam, flesh, dim, lit, pos, ways);
                        }
                    }
                }
            }
        }
        // The copies' own depth bias (DeformationRenderer's polygon offset): on a copy, the lift alone lost to it.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.identity();
        RenderSystem.applyModelViewMatrix();
        out = buffers.getBuffer(RenderType.solid());
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level == mc.level && known.near(cam.x, cam.y, cam.z, FAR)) {
                heart(out, m, mc.level, known, now, cam);
                LairGrip.draw(out, m, mc.level, known, now, cam);
            }
        }
        buffers.endBatch(RenderType.solid());
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
        long spent = System.nanoTime() - began;
        WorldLairClient.drawn(quads, spent, collections() != collections);
        if (quads > 0) {
            logNanos += spent;
            logMost = Math.max(logMost, spent);
            logQuads += quads;
            if (++logFrames == 300) {
                Tremor.LOGGER.info("Lair web: {} ms a frame on average, {} ms at most, {} quads a frame",
                        String.format(java.util.Locale.ROOT, "%.3f", logNanos / 300e6),
                        String.format(java.util.Locale.ROOT, "%.3f", logMost / 1e6), logQuads / 300);
                logNanos = logMost = logQuads = logFrames = 0;
            }
        }
    }

    /** Garbage collections so far: a frame in which one ran was stopped by it, not slowed by the web. */
    private static long collections() {
        long n = 0;
        for (java.lang.management.GarbageCollectorMXBean c : COLLECTORS) {
            n += c.getCollectionCount();
        }
        return n;
    }

    /**
     * Walks the ways round the player again, on a worker, once the camera is in another cell: in the lair the player is
     * in, from the player's cell, or from the nearest of a lair's air within {@link #SEE_REACH}; none: nothing of the
     * lairs is seen (they lie under the ground).
     */
    private static void see(ClientLevel level, Vec3 cam) {
        if (seeing != null && seeing.isDone()) {
            Object[] walked = seeing.join();
            seenIn = (WorldLairClient.Known) walked[0];
            seen = (PathMap) walked[1];
            seenGap = (double) walked[2];
            seeing = null;
        }
        int px = (int) Math.floor(cam.x), py = (int) Math.floor(cam.y), pz = (int) Math.floor(cam.z);
        if (seeing != null || px == seenX && py == seenY && pz == seenZ) {
            return;
        }
        seenX = px;
        seenY = py;
        seenZ = pz;
        WorldLairClient.Known near = null;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level == level && known.near(cam.x, cam.y, cam.z, SEE_REACH)) {
                near = known;
            }
        }
        if (near == null) {
            seenIn = null;
            seen = null;
            return;
        }
        WorldLairClient.Known known = near;
        LairShape shape = known.shape();
        int lx = px - known.x, ly = py - known.y, lz = pz - known.z;
        seeing = CompletableFuture.supplyAsync(() -> {
            int sx = lx, sy = shape.air(lx, ly, lz) ? ly : ly - 1, sz = lz;
            double gap = 0;
            if (!shape.air(sx, sy, sz)) {
                double best = SEE_REACH * SEE_REACH;
                for (long key : shape.air.keySet()) {
                    int[] c = LairShape.cell(key);
                    double d = (c[0] - lx) * (c[0] - lx) + (c[1] - ly) * (c[1] - ly) + (c[2] - lz) * (double) (c[2] - lz);
                    if (d < best) {
                        best = d;
                        sx = c[0];
                        sy = c[1];
                        sz = c[2];
                    }
                }
                if (!shape.air(sx, sy, sz)) {
                    return new Object[]{known, null, 0.0};
                }
                gap = Math.sqrt(best);
            }
            PathMap.Cells air = shape::air;
            return new Object[]{known, PathMap.walk(air, sx - SEE_XZ, sy - SEE_Y, sz - SEE_XZ, sx + SEE_XZ,
                    sy + SEE_Y, sz + SEE_XZ, sx, sy, sz), gap};
        }, Util.backgroundExecutor());
    }

    /**
     * One face's web: as its few rectangles while no beat's light is on it, texel by texel while one passes; nothing if
     * it faces away, lies behind rock by {@code ways} (the ways round the player in this lair; null: none walked, all
     * of it behind the ground), or its block is gone.
     */
    private static int draw(VertexConsumer out, ClientLevel level, WorldLairClient.Known known,
                            VeinMesh.Face face, double now, Vec3 cam, TextureAtlasSprite flesh, TextureAtlasSprite dim,
                            TextureAtlasSprite lit, BlockPos.MutableBlockPos pos, PathMap ways) {
        int side = face.side, wx = known.x + face.x, wy = known.y + face.y, wz = known.z + face.z;
        double cx = wx + 0.5 + 0.5 * VeinWeb.DX[side] - cam.x, cy = wy + 0.5 + 0.5 * VeinWeb.DY[side] - cam.y;
        double cz = wz + 0.5 + 0.5 * VeinWeb.DZ[side] - cam.z, far = cx * cx + cy * cy + cz * cz;
        if (far > FAR * FAR || cx * VeinWeb.DX[side] + cy * VeinWeb.DY[side] + cz * VeinWeb.DZ[side] > 0.01) {
            return 0;
        }
        double line = Math.sqrt(far);
        if (line > 2) {
            double way = ways == null ? Double.NaN : ways.at(face.x + VeinWeb.DX[side] + 0.5,
                    face.y + VeinWeb.DY[side] + 0.5, face.z + VeinWeb.DZ[side] + 0.5);
            if (!(way <= SEE_RATIO * line + SEE_SLACK + seenGap)) {
                return 0;
            }
        }
        if (frame - face.looked >= LOOK_EVERY) {
            face.looked = frame - (int) (Math.floorMod(BlockPos.asLong(wx, wy, wz) * 31, LOOK_EVERY));
            boolean solid = level.getBlockState(pos.set(wx, wy, wz)).isSolidRender(level, pos);
            pos.set(wx + VeinWeb.DX[side], wy + VeinWeb.DY[side], wz + VeinWeb.DZ[side]);
            face.shown = solid && !level.getBlockState(pos).isSolidRender(level, pos);
            face.light = LevelRenderer.getLightColor(level, pos);
            int cut = face.shown ? cut(level, known, face, pos) : face.cut;
            if (cut != face.cut) {
                face.cut(cut);
            }
        }
        if (!face.shown) {
            return 0;
        }
        // Where the ground breathes, on the copy of its block, moved and grown as the copy is: never under it.
        tremor.client.render.DeformationRenderer.Copy copy = tremor.client.render.DeformationRenderer.copy(wx, wy, wz);
        float off = LIFT * Math.max(1f, (float) line / LIFT_DISTANCE);
        double ox = wx - cam.x, oy = wy - cam.y, oz = wz - cam.z, ticksPerBlock = 20 / SPEED;
        boolean rest = far <= REST_FAR * REST_FAR;
        // The latest beat whose light has come as far as the face's nearest texel, and how far it has run on since.
        double sinceNear = known.sinceBeat(now - face.least * ticksPerBlock);
        int n = 0;
        if (rest) {
            int[] middle = face.restMiddle, rim = face.restRim;
            for (int i = 0; i < middle.length; i += 4) {
                quad(out, side, ox, oy, oz, middle, i, off, face.light, 1, flesh, copy);
            }
            n += middle.length / 4;
            if (far <= RIM_FAR * RIM_FAR) { // farther off the dark texels show nothing in the lair's dark
                for (int i = 0; i < rim.length; i += 4) {
                    quad(out, side, ox, oy, oz, rim, i, off, face.light, RIM, flesh, copy);
                }
                n += rim.length / 4;
            }
        }
        if (sinceNear * SPEED / 20 > TAIL + (face.most - face.least)) {
            return n; // no beat's light on it
        }
        // The texels the light is passing, each over its texel at rest (a little farther off the face).
        int[] one = new int[4];
        for (int i = 0; i < face.texels.length; i++) {
            int t = face.texels[i];
            if (!face.kept(t)) {
                continue;
            }
            // How far behind the light's front this texel is (blocks); past the tail it is at rest again.
            double behind = known.sinceBeat(now - face.arcs[i] * ticksPerBlock) * SPEED / 20;
            int glow = VeinWeb.level(behind / TAIL, VeinWeb.n(t), VeinWeb.strength(face.arcs[i]));
            if (glow == 0) {
                continue;
            }
            one[0] = VeinWeb.u(t);
            one[1] = VeinWeb.v(t);
            one[2] = one[0] + 1;
            one[3] = one[1] + 1;
            quad(out, side, ox, oy, oz, one, 0, 2 * off, LightTexture.FULL_BRIGHT, glow > 2 ? 1 : RIM,
                    glow >= 5 ? lit : glow >= 3 ? dim : flesh, copy);
            n++;
        }
        return n;
    }

    /**
     * Which of a face's edges (bits: the low and the high u, the low and the high v) lead onto no web where the rock
     * goes on as it really is: the face a strand would carry on onto (round a hollow corner, on over the next block,
     * or round the block's own edge) has none, the lair meeting a natural cave or a structure there, or a face gone.
     */
    private static int cut(ClientLevel level, WorldLairClient.Known known, VeinMesh.Face face,
                           BlockPos.MutableBlockPos pos) {
        VeinMesh mesh = known.veins();
        int s = face.side, nx = VeinWeb.DX[s], ny = VeinWeb.DY[s], nz = VeinWeb.DZ[s], cut = 0;
        for (int e = 0; e < 4; e++) {
            int[] axis = e < 2 ? SwallowBlots.AXIS_U[s] : SwallowBlots.AXIS_V[s];
            int sign = e % 2 == 0 ? -1 : 1, dx = sign * axis[0], dy = sign * axis[1], dz = sign * axis[2];
            int x = face.x, y = face.y, z = face.z;
            VeinMesh.Face on;
            if (solid(level, known, x + nx + dx, y + ny + dy, z + nz + dz, pos)) {
                on = mesh.at(x + nx + dx, y + ny + dy, z + nz + dz, side(-dx, -dy, -dz));
            } else if (solid(level, known, x + dx, y + dy, z + dz, pos)) {
                on = mesh.at(x + dx, y + dy, z + dz, s);
            } else {
                on = mesh.at(x, y, z, side(dx, dy, dz));
            }
            if (on == null) {
                cut |= 1 << e;
            }
        }
        return cut;
    }

    /** Whether the block at (x, y, z) of the lair (from its mouth) is whole rock as it stands now. */
    private static boolean solid(ClientLevel level, WorldLairClient.Known known, int x, int y, int z,
                                 BlockPos.MutableBlockPos pos) {
        return level.getBlockState(pos.set(known.x + x, known.y + y, known.z + z)).isSolidRender(level, pos);
    }

    /** The side (Direction ordinal) that looks along (dx, dy, dz). */
    private static int side(int dx, int dy, int dz) {
        int k = 0;
        while (VeinWeb.DX[k] != dx || VeinWeb.DY[k] != dy || VeinWeb.DZ[k] != dz) {
            k++;
        }
        return k;
    }

    /**
     * The texels {@code r[i]..r[i + 3]} ({u0, v0, u1, v1} on the face's grid as {@link SwallowBlots} lays it) of face
     * {@code side} of the block at (ox, oy, oz) from the camera, {@code off} off the face, in the texture's own pixels
     * there, its colour times {@code tone}; on the copy of the block if the ground lifts it (null: on the block).
     */
    private static void quad(VertexConsumer out, int side, double ox, double oy, double oz, int[] r, int i,
                             float off, int light, float tone, TextureAtlasSprite sprite,
                             tremor.client.render.DeformationRenderer.Copy copy) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = VeinWeb.DX[side], ny = VeinWeb.DY[side], nz = VeinWeb.DZ[side], grown = 1;
        if (copy != null) {
            ox += copy.dx();
            oy += copy.dy();
            oz += copy.dz();
            grown = 1 + 2 * copy.grow();
        }
        int g = Math.min(255, Math.round(255 * shade[side] * tone));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        for (int j = 0; j < 4; j++) {
            float u = (j == 1 || j == 2 ? r[i + 2] : r[i]) / 16f, v = (j >= 2 ? r[i + 3] : r[i + 1]) / 16f;
            double x = 0.5 + (o[0] + a[0] * u + b[0] * v - 0.5) * grown + nx * off;
            double y = 0.5 + (o[1] + a[1] * u + b[1] * v - 0.5) * grown + ny * off;
            double z = 0.5 + (o[2] + a[2] * u + b[2] * v - 0.5) * grown + nz * off;
            out.addVertex((float) (ox + x), (float) (oy + y), (float) (oz + z), colour, sprite.getU(u), sprite.getV(v),
                    OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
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
        double[] sag = LairGrip.sag(known, now); // toward the gaps the grip's broken fingers left
        pose.translate(pos.getX() + 0.5 - cam.x + sag[0], pos.getY() - cam.y + sag[1], pos.getZ() + 0.5 - cam.z + sag[2]);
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
    static void cube(VertexConsumer out, PoseStack.Pose pose, BakedModel model, BlockState state, int light) {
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
