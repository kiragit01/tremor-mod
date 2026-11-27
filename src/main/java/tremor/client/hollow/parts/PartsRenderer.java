package tremor.client.hollow.parts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4fStack;
import tremor.Tremor;
import tremor.client.render.DeformationRenderer;
import tremor.core.shape.SwallowBlots;
import tremor.hollow.HollowEntities;
import tremor.hollow.parts.HollowPart;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.SurfacePath;

/**
 * Draws the hollow's parts (a mock of the look, {@link HollowParts}; {@link HollowPart}) as they stand: each one's
 * shape in its family ({@link Looks}) worked out once, then every frame each texel's height and look from what has
 * happened to the part ({@link Poses}: its breath, a stroke's flinch, its bursting, the slack running along its cord,
 * its withering), drawn as the web is: hard texels of the creature's own flesh textures on the rock's faces, a hair off them or raised
 * out of them in steps with their sides, in the place's own light; what is lit from within at full brightness, seen a
 * little farther through the black fog, as the heart's light is. Nothing is drawn by the game for these entities.
 * Render thread.
 */
public final class PartsRenderer {
    /**
     * A part is lit at least as a block light this bright would light it. In the hollow's own dim (its sky gives four
     * tenths of full light whatever the block light) the game's light curve leaves a low block light all but nothing:
     * 4 adds a twentieth, this an eighth.
     */
    private static final int LIGHT_FLOOR = 8;
    /** Paint lies this far off its face (blocks), more far off; what is lit from within shows this much farther in the fog. */
    private static final float LIFT = 0.004f, LIFT_DISTANCE = 16, LIGHT_REACH = 1.3f;
    private static final double FAR = 48;
    /** A part's shape as last worked out: for which telling of where it lies, which family and its cord's. */
    private static final class Built {
        CompoundTag geom;
        int family, cordFamily;
        /** A boil's cord; a plug's smear on the rock round it. */
        List<Tile> body = List.of(), cord = List.of(), smear = List.of();
        /** Its cord's length (blocks), and how far its body's texels lie from its middle at most (texels). */
        double length, reach;
    }

    private static final Map<Integer, Built> BUILT = new HashMap<>();
    private static final List<HollowPart> SEEN = new ArrayList<>();
    private static long scanned = Long.MIN_VALUE;
    private static ClientLevel scannedLevel;
    private static final float[] HIGH = new float[256];
    private static final int[] LOOK = new int[256], ROWS = new int[16], RECTS = new int[4 * 256];
    private static final boolean[] DONE = new boolean[256];
    private static final float[] shade = new float[6];
    private static final TextureAtlasSprite[] sprites = new TextureAtlasSprite[Poses.TEXTURES.length];
    private static long logNanos, logMost, logQuads, logFrames;
    private static int quads;

    private PartsRenderer() {
    }

    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(HollowEntities.PART.get(), NoopRenderer::new);
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || level == null) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        long tick = level.getGameTime();
        if (tick != scanned || level != scannedLevel) {
            scanned = tick;
            scannedLevel = level;
            SEEN.clear();
            SEEN.addAll(level.getEntitiesOfClass(HollowPart.class, AABB.ofSize(cam, 2 * FAR, 2 * FAR, 2 * FAR)));
            BUILT.keySet().removeIf(id -> !(level.getEntity(id) instanceof HollowPart));
        }
        if (SEEN.isEmpty()) {
            return;
        }
        long began = System.nanoTime();
        double now = tick + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        for (int i = 0; i < Poses.TEXTURES.length; i++) {
            sprites[i] = atlas.getSprite(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/" + Poses.TEXTURES[i]));
        }
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        quads = 0;
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 1) {
                // What is lit from within shows through the black fog farther than the rock does, as the heart's light.
                RenderSystem.setShaderFogStart(fogStart * LIGHT_REACH);
                RenderSystem.setShaderFogEnd(fogEnd * LIGHT_REACH);
            }
            VertexConsumer out = buffers.getBuffer(RenderType.solid());
            for (HollowPart part : SEEN) {
                if (!part.isRemoved() && part.distanceToSqr(cam) < FAR * FAR) {
                    draw(out, level, part, now, cam, pass == 1);
                }
            }
            buffers.endBatch(RenderType.solid());
        }
        outline(buffers, cam);
        RenderSystem.setShaderFogStart(fogStart);
        RenderSystem.setShaderFogEnd(fogEnd);
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
        long spent = System.nanoTime() - began;
        logNanos += spent;
        logMost = Math.max(logMost, spent);
        logQuads += quads;
        if (++logFrames == 300) {
            Tremor.LOGGER.info("Hollow parts: {} ms a frame on average, {} ms at most, {} quads a frame, {} parts",
                    String.format(java.util.Locale.ROOT, "%.3f", logNanos / 300e6),
                    String.format(java.util.Locale.ROOT, "%.3f", logMost / 1e6), logQuads / 300, SEEN.size());
            logNanos = logMost = logQuads = logFrames = 0;
        }
    }

    /** The part's shape, worked out again when it is told anew where it lies or of which family it or its cord is. */
    private static Built built(HollowPart part) {
        Built built = BUILT.computeIfAbsent(part.getId(), id -> new Built());
        CompoundTag geom = part.geom();
        if (built.geom == geom && built.family == part.family() && built.cordFamily == part.cordFamily()) {
            return built;
        }
        built.geom = geom;
        built.family = part.family();
        built.cordFamily = part.cordFamily();
        built.body = List.of();
        built.cord = List.of();
        built.smear = List.of();
        long seed = geom.getLong("seed");
        if (part.kind() == HollowPart.BUD && geom.contains("face")) {
            long face = geom.getLong("face");
            double cu = geom.getDouble("cu"), cv = geom.getDouble("cv");
            long[] faces = geom.getLongArray("cord");
            double[] line = SurfacePath.line(faces, SurfacePath.point(face, cu, cv),
                    new double[]{geom.getDouble("ex"), geom.getDouble("ey"), geom.getDouble("ez")}, seed);
            built.cord = Looks.cord(faces, line, built.cordFamily, seed);
            built.length = SurfacePath.length(line);
            built.body = List.of(Looks.bud(face, cu, cv, built.family, seed));
        } else if (part.kind() == HollowPart.PLUG && geom.contains("cells")) {
            built.body = Looks.plug(geom.getIntArray("cells"), geom.getInt("way"), built.family, seed);
            if (geom.contains("smear")) {
                built.smear = Looks.smear(geom.getIntArray("smear"), geom.getIntArray("cells"), geom.getInt("way"), seed);
            }
        }
        built.reach = Looks.reach(built.body);
        return built;
    }

    private static void draw(VertexConsumer out, ClientLevel level, HollowPart part, double now, Vec3 cam, boolean lit) {
        Built built = built(part);
        boolean skin = built.family == Looks.SKIN;
        double gone = part.gone() ? part.sinceGone(now) : -1;
        for (Tile tile : built.cord) {
            Poses.cord(tile, built.cordFamily, now, gone, HIGH, LOOK);
            emit(out, level, tile, cam, lit, 0, built.cordFamily == Looks.SKIN);
        }
        for (Tile tile : lit ? List.<Tile>of() : built.smear) { // nothing of it is lit from within
            Poses.smear(tile, built.family, gone, HIGH, LOOK);
            emit(out, level, tile, cam, false, -0.5f, skin); // over the web, under a cord
        }
        for (Tile tile : built.body) {
            if (part.kind() == HollowPart.BUD) {
                Poses.bud(tile, built.family, built.reach, now, part.getId(), part.hits(), part.sinceHit(now), gone, HIGH,
                        LOOK);
            } else {
                Poses.plug(tile, built.family, built.reach, now, part.getId(), gone, HIGH, LOOK);
            }
            emit(out, level, tile, cam, lit, 1, skin);
        }
    }

    /**
     * The box of the boil the crosshair rests on, in the game's own lines of a block looked at: it can be struck.
     * Drawn once the parts are, under the same matrix.
     */
    private static void outline(MultiBufferSource.BufferSource buffers, Vec3 cam) {
        if (!(Minecraft.getInstance().crosshairPickEntity instanceof HollowPart part) || !part.isPickable()) {
            return;
        }
        AABB box = part.getBoundingBox().move(-cam.x, -cam.y, -cam.z);
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        double[] x = {box.minX, box.maxX}, y = {box.minY, box.maxY}, z = {box.minZ, box.maxZ};
        for (int axis = 0; axis < 3; axis++) {
            for (int k = 0; k < 4; k++) {
                int i = k & 1, j = k >> 1;
                float ax = (float) (axis == 0 ? x[0] : x[i]), ay = (float) (axis == 1 ? y[0] : axis == 0 ? y[i] : y[j]);
                float az = (float) (axis == 2 ? z[0] : z[j]);
                float bx = (float) (axis == 0 ? x[1] : x[i]), by = (float) (axis == 1 ? y[1] : axis == 0 ? y[i] : y[j]);
                float bz = (float) (axis == 2 ? z[1] : z[j]);
                lines.addVertex(ax, ay, az).setColor(0, 0, 0, 102).setNormal(axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0);
                lines.addVertex(bx, by, bz).setColor(0, 0, 0, 102).setNormal(axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0);
            }
        }
        buffers.endBatch(RenderType.lines());
    }

    // ---- drawing a tile as it stands in HIGH and LOOK ----

    /**
     * The texels of {@code tile} whose look is lit from within ({@code lit}) or not: each texel's top at its height,
     * those of one height and look as few rectangles, and its sides down to the texel beside it where that is lower.
     * {@code order}: what is drawn over what where two lie flat on one face (a hair farther off it).
     */
    private static void emit(VertexConsumer out, ClientLevel level, Tile tile, Vec3 cam, boolean lit, float order,
                             boolean skin) {
        int side = tile.side;
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        int nx = SurfacePath.DX[side], ny = SurfacePath.DY[side], nz = SurfacePath.DZ[side];
        double ox = tile.x + o[0] - cam.x, oy = tile.y + o[1] - cam.y, oz = tile.z + o[2] - cam.z;
        double far = Math.sqrt(sq(ox + 0.5 * (a[0] + b[0])) + sq(oy + 0.5 * (a[1] + b[1])) + sq(oz + 0.5 * (a[2] + b[2])));
        if (far > FAR) {
            return;
        }
        // A face turned away from the eye shows nothing of itself (a plug's far skin; its near one hides it).
        if (!tile.twoSided && nx * (ox + 0.5 * (a[0] + b[0])) + ny * (oy + 0.5 * (a[1] + b[1])) + nz * (oz + 0.5 * (a[2] + b[2])) > 0.5) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        float grown = 1;
        TextureAtlasSprite rock = null;
        if (tile.free) {
            pos.set(Math.floor(tile.x + 0.5), Math.floor(tile.y + 0.5), Math.floor(tile.z + 0.5));
            rock = skin ? rockNear(level, pos) : null;
        } else {
            int bx = (int) tile.x, by = (int) tile.y, bz = (int) tile.z;
            net.minecraft.world.level.block.state.BlockState host = level.getBlockState(pos.set(bx, by, bz));
            if (!host.isSolidRender(level, pos)
                    || level.getBlockState(pos.set(bx + nx, by + ny, bz + nz)).isSolidRender(level, pos)) {
                return; // its rock is gone, or grown over
            }
            rock = skin ? Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(host) : null;
            // Where the ground heaves, on the copy of its block, moved and grown as the copy is.
            DeformationRenderer.Copy copy = DeformationRenderer.copy(bx, by, bz);
            if (copy != null) {
                ox += copy.dx();
                oy += copy.dy();
                oz += copy.dz();
                grown = 1 + 2 * copy.grow();
            }
        }
        int packed = LevelRenderer.getLightColor(level, pos);
        int light = lit ? LightTexture.FULL_BRIGHT
                : LightTexture.pack(Math.max(LightTexture.block(packed), LIGHT_FLOOR), LightTexture.sky(packed));
        float lift = (LIFT + 0.0015f * order) * Math.max(1f, (float) far / LIFT_DISTANCE);
        java.util.Arrays.fill(DONE, false);
        for (int c = 0; c < 256; c++) {
            if (LOOK[c] < 0 || Poses.GLOWS[LOOK[c]] != lit) {
                DONE[c] = true;
            }
        }
        // The tops: all texels of one look and height (to a quarter of a texel) at once.
        for (int c = 0; c < 256; c++) {
            if (DONE[c]) {
                continue;
            }
            int look = LOOK[c], level4 = Math.round(HIGH[c] * 4);
            java.util.Arrays.fill(ROWS, 0);
            for (int k = c; k < 256; k++) {
                if (!DONE[k] && LOOK[k] == look && Math.round(HIGH[k] * 4) == level4) {
                    ROWS[k >> 4] |= 1 << (k & 15);
                    DONE[k] = true;
                }
            }
            int count = SwallowBlots.rects(ROWS, 0, RECTS);
            float h = level4 / 4f / 16 + lift;
            TextureAtlasSprite sprite = Poses.SPRITE[look] < 0 ? rock : sprites[Poses.SPRITE[look]];
            // Flesh as the hollow's web is drawn: by its texture and the place's light alone, with no shade of its face
            // (shaded, it was all but black there); the rock's own surface takes its face's shade, as the rock beside it.
            int colour = tone(Poses.SPRITE[look] < 0 ? Poses.TONE[look] * shade[side] : Poses.TONE[look]);
            for (int r = 0; r < count; r++) {
                int u0 = RECTS[4 * r], v0 = RECTS[4 * r + 1], u1 = RECTS[4 * r + 2], v1 = RECTS[4 * r + 3];
                for (int j = 0; j < 4; j++) {
                    // Corners in order: (u0, v0), (u1, v0), (u1, v1), (u0, v1).
                    float u = (j == 1 || j == 2 ? u1 : u0) / 16f, v = (j >= 2 ? v1 : v0) / 16f;
                    vertex(out, ox, oy, oz, a, b, nx, ny, nz, u, v, h, grown, colour, sprite.getU(u), sprite.getV(v), light,
                            nx, ny, nz);
                }
                if (tile.twoSided) {
                    for (int j = 3; j >= 0; j--) {
                        float u = (j == 1 || j == 2 ? u1 : u0) / 16f, v = (j >= 2 ? v1 : v0) / 16f;
                        vertex(out, ox, oy, oz, a, b, nx, ny, nz, u, v, h - 2 * lift, grown, colour, sprite.getU(u),
                                sprite.getV(v), light, -nx, -ny, -nz);
                    }
                }
                quads += tile.twoSided ? 2 : 1;
            }
        }
        // The sides: down to the texel beside it, or to what the tile stands on at its own edge.
        for (int c = 0; c < 256; c++) {
            int look = LOOK[c];
            if (look < 0 || Poses.GLOWS[look] != lit) {
                continue;
            }
            int u = c & 15, v = c >> 4;
            float top = HIGH[c];
            for (int e = 0; e < 4; e++) {
                int eu = e == 0 ? -1 : e == 1 ? 1 : 0, ev = e == 2 ? -1 : e == 3 ? 1 : 0, bu = u + eu, bv = v + ev;
                float low;
                if (bu < 0 || bu > 15 || bv < 0 || bv > 15) {
                    if (tile.next[e] != null) {
                        continue; // the next tile's texel stands beside it
                    }
                    low = tile.floor;
                } else {
                    low = LOOK[bv * 16 + bu] < 0 ? tile.floor : HIGH[bv * 16 + bu];
                }
                if (top - low < 0.2f) {
                    continue;
                }
                // Its side toward (eu, ev): a strip one texel long from low to top, facing that way.
                int sx = a[0] * eu + b[0] * ev, sy = a[1] * eu + b[1] * ev, sz = a[2] * eu + b[2] * ev;
                int facing = SurfacePath.side(sx, sy, sz);
                TextureAtlasSprite sprite = Poses.SPRITE[look] < 0 ? rock : sprites[Poses.SPRITE[look]];
                int colour = tone(Poses.TONE[look] * (Poses.SPRITE[look] < 0 ? 0.85f * shade[facing] : 0.5f + 0.35f * shade[facing]));
                float tu = sprite.getU((u + 0.5f) / 16), tv = sprite.getV((v + 0.5f) / 16);
                float hi = top / 16 + lift, lo = low / 16 + (low == 0 && !tile.free ? 0 : lift);
                float p0 = eu != 0 ? (eu > 0 ? u + 1 : u) / 16f : u / 16f, p1 = eu != 0 ? p0 : (u + 1) / 16f;
                float q0 = ev != 0 ? (ev > 0 ? v + 1 : v) / 16f : v / 16f, q1 = ev != 0 ? q0 : (v + 1) / 16f;
                // Counter-clockwise seen from where it faces: along the edge one way for +u and -v, the other for the rest.
                boolean flip = e == 0 || e == 3;
                float au = flip ? p1 : p0, av = flip ? q1 : q0, cu = flip ? p0 : p1, cv = flip ? q0 : q1;
                vertex(out, ox, oy, oz, a, b, nx, ny, nz, au, av, lo, grown, colour, tu, tv, light, sx, sy, sz);
                vertex(out, ox, oy, oz, a, b, nx, ny, nz, cu, cv, lo, grown, colour, tu, tv, light, sx, sy, sz);
                vertex(out, ox, oy, oz, a, b, nx, ny, nz, cu, cv, hi, grown, colour, tu, tv, light, sx, sy, sz);
                vertex(out, ox, oy, oz, a, b, nx, ny, nz, au, av, hi, grown, colour, tu, tv, light, sx, sy, sz);
                quads++;
            }
        }
    }

    /** A corner at (u, v) of the face (blocks) and {@code h} blocks out of it, from the camera; on a copy, grown as it. */
    private static void vertex(VertexConsumer out, double ox, double oy, double oz, int[] a, int[] b, int nx, int ny,
                               int nz, float u, float v, float h, float grown, int colour, float tu, float tv, int light,
                               int fx, int fy, int fz) {
        double x = a[0] * u + b[0] * v + nx * h, y = a[1] * u + b[1] * v + ny * h, z = a[2] * u + b[2] * v + nz * h;
        if (grown != 1) {
            // About the block's middle: the face's origin is a corner of it.
            x = (x - 0.5 * (a[0] + b[0]) + 0.5 * nx) * grown + 0.5 * (a[0] + b[0]) - 0.5 * nx;
            y = (y - 0.5 * (a[1] + b[1]) + 0.5 * ny) * grown + 0.5 * (a[1] + b[1]) - 0.5 * ny;
            z = (z - 0.5 * (a[2] + b[2]) + 0.5 * nz) * grown + 0.5 * (a[2] + b[2]) - 0.5 * nz;
        }
        out.addVertex((float) (ox + x), (float) (oy + y), (float) (oz + z), colour, tu, tv, OverlayTexture.NO_OVERLAY, light,
                fx, fy, fz);
    }

    /** The texture of the rock nearest {@code at} (a free tile's cell): the skin a plug across a way is drawn in. */
    private static TextureAtlasSprite rockNear(ClientLevel level, BlockPos at) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int reach = 1; reach <= 3; reach++) {
            for (Direction d : Direction.values()) {
                net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos.setWithOffset(at,
                        d.getStepX() * reach, d.getStepY() * reach, d.getStepZ() * reach));
                if (state.isSolidRender(level, pos)) {
                    return Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(state);
                }
            }
        }
        return Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(
                net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
    }

    private static int tone(float tone) {
        int g = Math.max(0, Math.min(255, Math.round(255 * tone)));
        return 0xFF000000 | g << 16 | g << 8 | g;
    }

    private static double sq(double d) {
        return d * d;
    }
}
