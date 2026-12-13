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
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import com.mojang.blaze3d.vertex.PoseStack;
import tremor.Tremor;
import tremor.client.render.DeformationRenderer;
import tremor.core.shape.SwallowBlots;
import tremor.hollow.HollowEntities;
import tremor.hollow.parts.HollowPart;
import tremor.core.shape.WallSmear;
import tremor.hollow.parts.HollowParts;
import tremor.hollow.parts.PartRules;
import tremor.hollow.parts.SurfacePath;

/**
 * Draws the hollow's parts (a mock of the look, {@link HollowParts}; {@link HollowPart}) as they stand: each one's
 * shape in its family ({@link Looks}) worked out once, then every frame each texel's height and look from what has
 * happened to the part ({@link Poses}: its breath, a stroke's flinch, its bursting, the slack running along its cord,
 * its withering), drawn as the web is: hard texels of the creature's own flesh textures flat on the rock's faces, a hair
 * off them, in the place's own light; what is lit from within at full brightness, seen a little farther through the
 * black fog, as the heart's light is; what has a body, real blocks ({@link EventLooks}). Nothing is drawn by the game
 * for these entities.
 * Render thread.
 */
public final class PartsRenderer {
    /**
     * A part is lit at least as a block light this bright would light it. In the hollow's own dim (its sky gives four
     * tenths of full light whatever the block light) the game's light curve leaves a low block light all but nothing:
     * 4 adds a twentieth, this an eighth.
     */
    static final int LIGHT_FLOOR = 8;
    /** The rings of an ear that hears run this high over its floor (blocks): on it. */
    static final double DRUM_TOP = 0.02;
    /** Paint lies this far off its face (blocks), more far off; what is lit from within shows this much farther in the fog. */
    private static final float LIFT = 0.004f, LIFT_DISTANCE = 16, LIGHT_REACH = 1.3f;
    private static final double FAR = 48;
    /**
     * A face is left out once its middle lies this much past the whole fog (blocks): half a face across, and the
     * heaving ground's push.
     */
    private static final double MARGIN = 2;
    /** How far the parts are drawn this frame, unlit and lit from within (blocks). */
    private static double seenFar = FAR, litFar = FAR;
    /** A plug's smear is laid anew on the rock as it stands this often (ticks): the hollow moves its walls. */
    private static final int SMEAR_TICKS = 5;
    /** New faces of a smear laid in one frame at most: the rest the frames after (it is first built some 48 blocks off). */
    private static final int SMEAR_FACES = 16;
    /** A part's shape as last worked out: for which telling of where it lies, which family and its cord's. */
    static final class Built {
        CompoundTag geom;
        int family, cordFamily;
        List<Tile> body = List.of(), cord = List.of();
        /** A plug's smear kept in step with the rock, its faces' tiles, and the game time it was last looked at. */
        WallSmear.Kept kept;
        Map<WallSmear.Face, Tile> smear = new java.util.IdentityHashMap<>();
        long smearAt = Long.MIN_VALUE / 2; // never: far enough back not to overflow
        /** Its cord's length (blocks), and how far its body's texels lie from its middle at most (texels). */
        double length, reach;
        /** What shuts a way (a throat, a plug, a veil): its lumps at rest ({@link EventLooks#wall}). */
        float[][] lumps;
        /** A grip's tentacle, or a cord to a door: its blocks at rest ({@link EventLooks#tentacle}). */
        float[][] chain;
        /** The twins' skin on the floor between them, and how far apart they stand (blocks). */
        List<Tile> skin = List.of();
        double span;
        /** A tentacle standing across the way: its lumps at rest and the piece cut off it ({@link TentacleLooks}). */
        TentacleLooks.Kept tentacle;
    }

    static final Map<Integer, Built> BUILT = new HashMap<>();
    static final List<HollowPart> SEEN = new ArrayList<>();
    private static long scanned = Long.MIN_VALUE;
    private static ClientLevel scannedLevel;
    private static final int[] ROWS = new int[16], RECTS = new int[4 * 256];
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

    /** Out of the world: nothing of it is kept (the parts seen hold their level, which stayed in memory till the next one). */
    public static void forget() {
        SEEN.clear();
        BUILT.clear();
        TentacleLooks.forget();
        EventLooks.forget();
        scannedLevel = null;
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
        double now = tick + event.getPartialTick();
        var atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        for (int i = 0; i < Poses.TEXTURES.length; i++) {
            sprites[i] = atlas.getSprite(new ResourceLocation(Tremor.MODID, "block/" + Poses.TEXTURES[i]));
        }
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        // Past where the fog is whole nothing shows but the fog's own colour, whatever is drawn there: what of the parts
        // lies that far is neither posed nor drawn (a shader pack draws a fog of its own: then all of it is).
        boolean pack = tremor.client.render.ShaderPack.active();
        seenFar = Math.min(FAR, fogEnd + MARGIN);
        litFar = Math.min(FAR, fogEnd * LIGHT_REACH + MARGIN);
        if (pack) {
            // Under a pack all of it on HIGH, the lower qualities less of the way past where the fog ends.
            seenFar = tremor.config.TremorConfig.CLIENT.packFar(seenFar, FAR);
            litFar = tremor.config.TremorConfig.CLIENT.packFar(litFar, FAR);
        }
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.last().pose().set(event.getPoseStack().last().pose());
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
            EventLooks.begin(out, pass == 1, shade);
            for (HollowPart part : SEEN) {
                if (!part.isRemoved() && part.distanceToSqr(cam) < FAR * FAR) {
                    draw(out, level, part, now, cam, pass == 1);
                }
            }
            quads += EventLooks.quads;
            EventLooks.quads = 0;
            buffers.endBatch(RenderType.solid());
        }
        twins(buffers, level, cam, fogStart, fogEnd);
        outline(buffers, cam);
        PlateThings.draw(SEEN, level, now, cam);
        RenderSystem.setShaderFogStart(fogStart);
        RenderSystem.setShaderFogEnd(fogEnd);
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popPose();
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
    private static Built built(ClientLevel level, HollowPart part) {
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
        built.kept = null;
        built.smear = new java.util.IdentityHashMap<>();
        built.smearAt = Long.MIN_VALUE / 2;
        built.lumps = null;
        built.skin = List.of();
        built.span = 0;
        built.chain = null;
        built.tentacle = null;
        long seed = geom.getLong("seed");
        int kind = part.kind();
        boolean self = geom.getBoolean("self");
        if (kind != HollowPart.PLUG && kind != HollowPart.HOLD && geom.contains("face")
                && geom.getLongArray("cord").length > 0) {
            long face = geom.getLong("face");
            double cu = geom.getDouble("cu"), cv = geom.getDouble("cv");
            long[] faces = geom.getLongArray("cord");
            double[] line = SurfacePath.line(faces, SurfacePath.point(face, cu, cv),
                    new double[]{geom.getDouble("ex"), geom.getDouble("ey"), geom.getDouble("ez")}, seed);
            if (!self) { // a knot has no cord of its own: its ear's runs to it
                BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
                built.cord = Looks.cord((x, y, z) -> level.getBlockState(at.set(x, y, z)).isSolidRender(level, at), faces, line,
                        built.cordFamily, seed, geom.contains("swell") ? geom.getDouble("swell") : 0.7);
            }
            built.length = SurfacePath.length(line);
            if (geom.getBoolean("tentacle")) {
                built.chain = EventLooks.tentacle(faces, line, geom, seed, 0.14, 0.42);
            } else if (geom.contains("target")) {
                // A cord to what it sets off: drawn in blocks too when that is a door.
                built.chain = EventLooks.tentacle(faces, line, geom, seed, 0.1, 0.22);
            }
            if (kind == HollowPart.BUD) {
                built.body = List.of(self ? Looks.pit(face, cu, cv, seed, 4.4, 1, 0)
                        : Looks.bud(face, cu, cv, built.family, seed, geom.contains("size") ? geom.getDouble("size") : 1));
            } else if (kind == HollowPart.PLATE) {
                built.body = List.of(slit(face, seed)); // a trap tied to a plug
            } else if (kind == HollowPart.EAR) {
                built.body = List.of(Looks.drum(SurfacePath.x(face), SurfacePath.y(face) + 1, SurfacePath.z(face), DRUM_TOP));
            } else if (kind == HollowPart.TWIN && geom.contains("a")) {
                BlockPos a = BlockPos.of(geom.getLong("a")), b = BlockPos.of(geom.getLong("b"));
                BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
                // Their one skin on the floor between them where they stand close; apart, the cord alone ties them.
                if (a.distManhattan(b) <= 5 && Math.abs(a.getY() - b.getY()) <= 1) {
                    built.skin = Looks.skin((x, y, z) -> level.getBlockState(pos.set(x, y, z)).isSolidRender(level, pos),
                            new int[]{a.getX(), a.getY(), a.getZ()}, new int[]{b.getX(), b.getY(), b.getZ()}, seed);
                }
                built.span = Math.hypot(b.getX() - a.getX(), b.getZ() - a.getZ());
            }
        } else if (kind == HollowPart.PLATE) {
            built.body = List.of(slit(geom.getLong("face"), seed)); // a trap by itself, no cord
        } else if (kind == HollowPart.PLUG && geom.contains("cells")) {
            built.lumps = geom.getBoolean("throat") ? EventLooks.throat(geom.getIntArray("cells"), geom.getInt("way"), seed)
                    : EventLooks.wall(geom.getIntArray("cells"), geom.getInt("way"), seed, true, geom.getBoolean("veil") ? 0.6 : 1,
                    geom.getBoolean("veil") ? 0.5 : 1);
            boolean alongX = SurfacePath.DX[geom.getInt("way")] != 0;
            for (float[] lump : built.lumps) { // how far from its middle it reaches: it withers open that far
                built.span = Math.max(built.span, Math.hypot(lump[0] - (alongX ? part.getZ() : part.getX()), lump[1] - part.getY()));
            }
        }
        built.reach = Looks.reach(built.body);
        if (built.lumps != null) {
            for (float[] lump : built.lumps) {
                built.reach = Math.max(built.reach, lump[4]); // how far its middle lies from the rock (blocks)
            }
        }
        return built;
    }

    /** The dark slit a trap's lips lie round on {@code face}: its length on the face's grid as the lips lie in the world. */
    private static Tile slit(long face, long seed) {
        Tile on = Tile.on(face);
        double turn = EventLooks.mouthTurn(seed);
        double[] a = on.uv(0, 0, 0), b = on.uv(Math.cos(turn), 0, Math.sin(turn));
        return Looks.pit(face, 8, 8, seed, 5.6, 0.5, Math.atan2(b[1] - a[1], b[0] - a[0]));
    }

    private static void draw(VertexConsumer out, ClientLevel level, HollowPart part, double now, Vec3 cam, boolean lit) {
        Built built = built(level, part);
        boolean skin = built.family == Looks.SKIN;
        int kind = part.kind();
        // Its blocks within sight of this pass at the most (a plug's spread over its cells, a knot's tick dropping).
        if (Math.sqrt(part.distanceToSqr(cam)) - (kind == HollowPart.PLUG ? built.span : built.chain != null ? built.length + 1 : 3)
                - 1.5 <= (lit ? litFar : seenFar)) {
            EventLooks.draw(level, part, built, now, cam);
        }
        if (!lit && !built.skin.isEmpty()) {
            double left = part.secondsLeft(now), all = part.geom().getDouble("seconds");
            for (Tile tile : built.skin) {
                if (far(tile, cam) <= litFar) {
                    Poses.skin(tile, now, part.brokenTwin(), left < 0 || all <= 0 ? -1 : 1 - left / all, built.span,
                            part.gone() ? part.sinceGone(now) : -1, tile.nowHigh, tile.nowLook);
                }
                emit(out, level, tile, cam, false, -1, false);
            }
        }
        if (lit && !built.skin.isEmpty()) {
            for (Tile tile : built.skin) {
                emit(out, level, tile, cam, true, -1, false); // as it stands since the pass before
            }
        }
        boolean self = part.geom().getBoolean("self");
        double gone = part.gone() && kind != HollowPart.PLATE ? part.sinceGone(now) : -1;
        double signal = signal(part, now);
        double left = kind == HollowPart.TWIN ? part.secondsLeft(now) : -1, all = part.geom().getDouble("seconds");
        double share = left < 0 || all <= 0 ? -1 : 1 - left / all;
        if (kind == HollowPart.TWIN && !part.gone()) {
            // The beat from one to the other and back; counting, from where the dark has come to the one still standing.
            double front = Math.max(0, share) * built.length, turn = now % (share > 0.66 ? 9 : 18) / (share > 0.66 ? 9 : 18);
            signal = share < 0 ? Poses.beat(now, built.length, part.getId()) : part.brokenTwin() == 1
                    ? front + turn * (built.length - front) : built.length - front - turn * (built.length - front) + 0.9;
        }
        for (Tile tile : built.cord) {
            // Posed once a frame, as far as either pass draws (a twins' cord all of it: its end on the other heart shows
            // farther, twins()).
            if (!lit && (kind == HollowPart.TWIN || far(tile, cam) <= litFar)) {
                Poses.cord(tile, built.cordFamily, now, gone, signal, tile.nowHigh, tile.nowLook);
                if (share >= 0) {
                    Poses.count(tile, part.brokenTwin(), share, built.length, tile.nowLook);
                }
            }
            emit(out, level, tile, cam, lit, 0, built.cordFamily == Looks.SKIN);
        }
        // Nothing of the smear is lit from within; a veil has none (its twin must show through it and past it).
        if (!lit && part.kind() == HollowPart.PLUG && !part.geom().getBoolean("veil")) {
            smear(level, built, part.geom(), (long) now);
            for (Tile tile : built.smear.values()) {
                if (far(tile, cam) <= seenFar) {
                    if (tremor.core.depth.DepthFilm.whole) { // a check's: posed every frame, as before (it is still)
                        Poses.smear(tile, built.family, tile.nowHigh, tile.nowLook);
                    }
                    emit(out, level, tile, cam, false, -0.5f, skin); // over the web, under a cord
                }
            }
        }
        // Every tile of the body is posed before any is drawn.
        for (Tile tile : built.body) {
            if (lit || far(tile, cam) > litFar) {
                continue; // posed once a frame, as far as either pass draws
            }
            if (kind == HollowPart.BUD && self) {
                // The burrow's flesh dries once its tick is out and away.
                Poses.pit(tile, now, gone < 0 ? -1 : gone - PartRules.BURST_TICKS - 14, false, tile.nowHigh, tile.nowLook);
            } else if (kind == HollowPart.BUD) {
                Poses.bud(tile, built.family, built.reach, now, part.getId(), part.strokes(), part.sinceHit(now), gone,
                        tile.nowHigh, tile.nowLook);
            } else if (kind == HollowPart.PLATE) {
                Poses.pit(tile, now, -1, part.since(), tile.nowHigh, tile.nowLook);
            } else if (kind == HollowPart.EAR) {
                Poses.drum(tile, part.since() && !part.gone() ? part.sinceHit(now) : -1, tile.nowHigh, tile.nowLook);
            }
        }
        for (Tile tile : built.body) {
            emit(out, level, tile, cam, lit, 1, skin);
        }
    }

    /**
     * The twin heart, and once it is broken first the heart the count runs to, shows through the black fog as far as
     * eyes held open see ({@code HollowFog#widest}), walking too (the owner, 2026-11-28: the hearts so placed «чтобы
     * игрок видел сердце»; down the slot of the way round it was black till one stood still, behind the veil one dark
     * red among others). Up close it is the block as the game draws it.
     */
    private static void twins(MultiBufferSource.BufferSource buffers, ClientLevel level, Vec3 cam, float fogStart, float fogEnd) {
        float reach = fogEnd > 0 ? (float) (tremor.client.hollow.HollowFog.widest() / fogEnd) : 1;
        if (reach <= 1) {
            return; // the eyes are open: the block shows as far already
        }
        VertexConsumer out = null;
        for (HollowPart part : SEEN) {
            if (part.kind() != HollowPart.TWIN || part.isRemoved() || part.gone() || !part.geom().contains("b")) {
                continue;
            }
            if (out == null) {
                RenderSystem.setShaderFogStart(fogStart * reach);
                RenderSystem.setShaderFogEnd(fogEnd * reach);
                out = buffers.getBuffer(RenderType.solid());
                EventLooks.begin(out, true, shade);
            }
            BlockPos heart = BlockPos.of(part.geom().getLong(part.brokenTwin() == 2 ? "a" : "b"));
            EventLooks.heart(level, heart, cam);
            Built built = BUILT.get(part.getId());
            if (built != null) {
                // The cord's end on that heart's face with it (left in the thicker fog, it lay black over the heart).
                double seen = seenFar, glow = litFar;
                seenFar = litFar = FAR;
                for (Tile tile : built.cord) {
                    if ((int) tile.x == heart.getX() && (int) tile.y == heart.getY() && (int) tile.z == heart.getZ()) {
                        emit(out, level, tile, cam, false, 0, built.cordFamily == Looks.SKIN);
                        emit(out, level, tile, cam, true, 0, built.cordFamily == Looks.SKIN);
                    }
                }
                seenFar = seen;
                litFar = glow;
            }
        }
        if (out != null) {
            quads += EventLooks.quads;
            EventLooks.quads = 0;
            buffers.endBatch(RenderType.solid());
        }
    }

    /**
     * Where the signal along a part's cord is ({@link PartRules#signal}; negative: none): an ear's runs once from it
     * when it hears; a pressed plate's over and over to its plug; a broken twin's over and over to the other, faster
     * in the last third of its while.
     */
    static double signal(HollowPart part, double now) {
        if (!part.since()) {
            return -1;
        }
        double since = part.sinceHit(now);
        return switch (part.kind()) {
            case HollowPart.EAR -> PartRules.signal(since);
            case HollowPart.PLATE -> PartRules.signal(since % 24);
            case HollowPart.TWIN -> -1; // its own beat and count: draw()
            default -> -1;
        };
    }

    /**
     * A plug's smear on the rock round it as the blocks stand now ({@link WallSmear.Kept}), looked at again every
     * {@value #SMEAR_TICKS} ticks: a block the hollow's walls push out takes it where it stands, and the face it left
     * bare too. Laid once by the server, the smear went from a block the walls moved (the owner, 2026-11-27: «когда
     * стены вздуваются, то плоть на них не рендерится»).
     */
    private static void smear(ClientLevel level, Built built, CompoundTag geom, long tick) {
        if (tick - built.smearAt < SMEAR_TICKS && (built.kept == null || !built.kept.pending()) || !geom.contains("cells")) {
            return;
        }
        built.smearAt = tick;
        if (built.kept == null) {
            built.kept = new WallSmear.Kept(geom.getIntArray("cells"), SurfacePath.DX[geom.getInt("way")] != 0 ? 0 : 2,
                    PartRules.SMEAR_REACH, geom.getLong("seed"), SMEAR_FACES);
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        if (built.kept.update((x, y, z) -> level.getBlockState(pos.set(x, y, z)).isSolidRender(level, pos))) {
            Map<WallSmear.Face, Tile> now = new java.util.IdentityHashMap<>();
            for (WallSmear.Face face : built.kept.faces()) {
                Tile tile = built.smear.get(face);
                if (tile == null) {
                    tile = Looks.smear(face);
                    Poses.smear(tile, built.family, tile.nowHigh, tile.nowLook); // still: posed once
                }
                now.put(face, tile);
            }
            built.smear = now;
        }
    }

    /**
     * The box of the boil the crosshair rests on, in the game's own lines of a block looked at: it can be struck.
     * Drawn once the parts are, under the same matrix.
     */
    private static void outline(MultiBufferSource.BufferSource buffers, Vec3 cam) {
        if (!(Minecraft.getInstance().crosshairPickEntity instanceof HollowPart part) || !part.isPickable()
                || part.kind() == HollowPart.TENTACLE) { // a tentacle shows no box, as the vine's grab's show none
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
                lines.vertex(ax, ay, az).color(0, 0, 0, 102).normal(axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0).endVertex();
                lines.vertex(bx, by, bz).color(0, 0, 0, 102).normal(axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0).endVertex();
            }
        }
        buffers.endBatch(RenderType.lines());
    }

    // ---- drawing a tile as it stands now ----

    /**
     * The texels of {@code tile} whose look is lit from within ({@code lit}) or not, as they stand now
     * ({@link Tile#nowLook}), flat on its face, those of one look as few rectangles; none past where this pass's fog is
     * whole. {@code order}: what is drawn over what where two lie flat on one face (a hair farther off it).
     */
    private static void emit(VertexConsumer out, ClientLevel level, Tile tile, Vec3 cam, boolean lit, float order,
                             boolean skin) {
        emit(out, level, tile, cam, lit, order, skin, null);
    }

    /**
     * As above; on {@code shift}, a copy of the seam of its block ({@link DeformationRenderer#seams}) instead of the
     * block's own copy, or (null) on its own and then on each of its seam's copies.
     */
    private static void emit(VertexConsumer out, ClientLevel level, Tile tile, Vec3 cam, boolean lit, float order,
                             boolean skin, DeformationRenderer.Copy shift) {
        int side = tile.side;
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        int nx = SurfacePath.DX[side], ny = SurfacePath.DY[side], nz = SurfacePath.DZ[side];
        double ox = tile.x + o[0] - cam.x, oy = tile.y + o[1] - cam.y, oz = tile.z + o[2] - cam.z;
        double far = far(tile, cam);
        if (far > (lit ? litFar : seenFar)) {
            return;
        }
        // A face turned away from the eye shows nothing of itself (a plug's far skin; its near one hides it).
        if (nx * (ox + 0.5 * (a[0] + b[0])) + ny * (oy + 0.5 * (a[1] + b[1])) + nz * (oz + 0.5 * (a[2] + b[2])) > 0.5) {
            return;
        }
        int pass = lit ? 1 : 0, count = rects(tile, pass);
        if (count == 0) {
            return; // nothing of it in this pass (most faces in the pass of what is lit from within): no rock looked up
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        float grown = 1;
        float[] proud = null; // how far its copy stands out past the blocks beside it (the ground breathing)
        TextureAtlasSprite rock = null;
        if (tile.free) {
            pos.set(Math.floor(tile.x + 0.5), Math.floor(tile.y + 0.5), Math.floor(tile.z + 0.5));
            rock = skin ? Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(rockNear(level, pos)) : null;
        } else {
            int bx = (int) tile.x, by = (int) tile.y, bz = (int) tile.z;
            net.minecraft.world.level.block.state.BlockState host = level.getBlockState(pos.set(bx, by, bz));
            if (!host.isSolidRender(level, pos)
                    || level.getBlockState(pos.set(bx + nx, by + ny, bz + nz)).isSolidRender(level, pos)) {
                return; // its rock is gone, or grown over
            }
            rock = skin ? Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(host) : null;
            // Where the ground heaves, on the copy of its block, moved and grown as the copy is; and on its seam's.
            DeformationRenderer.Copy copy = shift != null ? shift : DeformationRenderer.copy(bx, by, bz);
            if (copy != null && shift == null) {
                for (DeformationRenderer.Copy seam : DeformationRenderer.seams(bx, by, bz)) {
                    emit(out, level, tile, cam, lit, order, skin, seam);
                }
            }
            if (copy != null) {
                ox += copy.dx();
                oy += copy.dy();
                oz += copy.dz();
                grown = 1 + 2 * copy.grow();
                proud = shift != null ? null : DeformationRenderer.proud(bx, by, bz, side, copy);
            }
        }
        int packed = LevelRenderer.getLightColor(level, pos);
        int light = lit ? LightTexture.FULL_BRIGHT
                : LightTexture.pack(Math.max(LightTexture.block(packed), LIGHT_FLOOR), LightTexture.sky(packed));
        float lift = (LIFT + 0.0015f * order) * Math.max(1f, (float) far / LIFT_DISTANCE);
        int[] looks = tile.nowLook, rects = tile.rects[pass];
        // Flat on its face, every texel (the owner's look rule, 2026-11-28: pixels only as flat overlays; no little
        // cubes stepping out of the rock): what stands out of the rock is EventLooks' blocks. The tops: all texels of
        // one look at once, a look's rectangles in a row.
        int was = -1, tint = 0;
        TextureAtlasSprite top = null;
        for (int r = 0; r < count; r++) {
            int u0 = rects[5 * r], v0 = rects[5 * r + 1], u1 = rects[5 * r + 2], v1 = rects[5 * r + 3], look = rects[5 * r + 4];
            if (look != was) {
                was = look;
                top = Poses.SPRITE[look] < 0 ? rock : sprites[Poses.SPRITE[look]];
                // Flesh as the hollow's web is drawn: by its texture and the place's light alone, with no shade of its
                // face (shaded, it was all but black there); the rock's own surface takes its face's shade, as the rock
                // beside it.
                tint = tone(Poses.SPRITE[look] < 0 ? Poses.TONE[look] * shade[side] : Poses.TONE[look]);
            }
            for (int j = 0; j < 4; j++) {
                // Corners in order: (u0, v0), (u1, v0), (u1, v1), (u0, v1).
                float u = (j == 1 || j == 2 ? u1 : u0) / 16f, v = (j >= 2 ? v1 : v0) / 16f;
                vertex(out, ox, oy, oz, a, b, nx, ny, nz, u, v, lift, grown, tint, top.getU(u * 16), top.getV(v * 16), light,
                        nx, ny, nz);
            }
            quads++;
        }
        // At the tile's edge on a copy standing out past the block beside it, down past the face to that block's
        // (the owner, 2026-11-27: gaps in the flesh where the blocks breathe): a flat strip a texel long.
        for (int k = 0; proud != null && k < EDGE.length; k++) {
            int c = EDGE[k], look = looks[c];
            if (look < 0 || Poses.GLOWS[look] != lit) {
                continue;
            }
            int u = c & 15, v = c >> 4;
            for (int e = 0; e < 4; e++) {
                int eu = e == 0 ? -1 : e == 1 ? 1 : 0, ev = e == 2 ? -1 : e == 3 ? 1 : 0;
                if ((eu < 0 ? u != 0 : eu > 0 ? u != 15 : ev < 0 ? v != 0 : v != 15) || proud[e] < 0.002f) {
                    continue;
                }
                int sx = a[0] * eu + b[0] * ev, sy = a[1] * eu + b[1] * ev, sz = a[2] * eu + b[2] * ev;
                int facing = SurfacePath.side(sx, sy, sz);
                TextureAtlasSprite sprite = Poses.SPRITE[look] < 0 ? rock : sprites[Poses.SPRITE[look]];
                int colour = tone(Poses.TONE[look] * (Poses.SPRITE[look] < 0 ? 0.85f * shade[facing] : 0.5f + 0.35f * shade[facing]));
                float tu = sprite.getU(u + 0.5f), tv = sprite.getV(v + 0.5f);
                float p0 = eu != 0 ? (eu > 0 ? u + 1 : u) / 16f : u / 16f, p1 = eu != 0 ? p0 : (u + 1) / 16f;
                float q0 = ev != 0 ? (ev > 0 ? v + 1 : v) / 16f : v / 16f, q1 = ev != 0 ? q0 : (v + 1) / 16f;
                // Counter-clockwise seen from where it faces: along the edge one way for +u and -v, the other for the rest.
                boolean flip = e == 0 || e == 3;
                float au = flip ? p1 : p0, av = flip ? q1 : q0, cu = flip ? p0 : p1, cv = flip ? q0 : q1;
                vertex(out, ox, oy, oz, a, b, nx, ny, nz, au, av, -proud[e], grown, colour, tu, tv, light, sx, sy, sz);
                vertex(out, ox, oy, oz, a, b, nx, ny, nz, cu, cv, -proud[e], grown, colour, tu, tv, light, sx, sy, sz);
                vertex(out, ox, oy, oz, a, b, nx, ny, nz, cu, cv, lift, grown, colour, tu, tv, light, sx, sy, sz);
                vertex(out, ox, oy, oz, a, b, nx, ny, nz, au, av, lift, grown, colour, tu, tv, light, sx, sy, sz);
                quads++;
            }
        }
    }

    /**
     * How many rectangles {@code tile}'s texels drawn in {@code pass} (1: those lit from within) make as they stand
     * now, into its {@link Tile#rects}: all texels of one look at once, the looks in the order of their first texels.
     * Worked out again only once its looks changed (most stand still most frames), every time while
     * {@code DepthFilm.whole} (a check's: as before).
     */
    private static int rects(Tile tile, int pass) {
        int[] looks = tile.nowLook;
        if (tremor.core.depth.DepthFilm.whole || !java.util.Arrays.equals(looks, tile.rectLook)) {
            System.arraycopy(looks, 0, tile.rectLook, 0, 256);
            tile.rectsMade = 0;
        }
        if ((tile.rectsMade & 1 << pass) != 0) {
            return tile.rectCount[pass];
        }
        boolean lit = pass == 1;
        for (int c = 0; c < 256; c++) {
            DONE[c] = looks[c] < 0 || Poses.GLOWS[looks[c]] != lit;
        }
        int[] rects = tile.rects[pass];
        int n = 0;
        for (int c = 0; c < 256; c++) {
            if (DONE[c]) {
                continue;
            }
            int look = looks[c];
            java.util.Arrays.fill(ROWS, 0);
            for (int k = c; k < 256; k++) {
                if (!DONE[k] && looks[k] == look) {
                    ROWS[k >> 4] |= 1 << (k & 15);
                    DONE[k] = true;
                }
            }
            int count = SwallowBlots.rects(ROWS, 0, RECTS);
            if (rects.length < 5 * (n + count)) {
                rects = tile.rects[pass] = java.util.Arrays.copyOf(rects, 5 * (n + count) + 20);
            }
            for (int r = 0; r < count; r++, n++) {
                System.arraycopy(RECTS, 4 * r, rects, 5 * n, 4);
                rects[5 * n + 4] = look;
            }
        }
        tile.rectCount[pass] = n;
        tile.rectsMade |= 1 << pass;
        return n;
    }

    /** The texels at a tile's edges, in the order of their cells (an edge's strip comes only from these). */
    private static final int[] EDGE = java.util.stream.IntStream.range(0, 256)
            .filter(c -> (c & 15) == 0 || (c & 15) == 15 || c >> 4 == 0 || c >> 4 == 15).toArray();

    /** How far the middle of {@code tile}'s face is from the eye (blocks). */
    private static double far(Tile tile, Vec3 cam) {
        int[] o = SwallowBlots.ORIGIN[tile.side], a = SwallowBlots.AXIS_U[tile.side], b = SwallowBlots.AXIS_V[tile.side];
        return Math.sqrt(sq(tile.x + o[0] + 0.5 * (a[0] + b[0]) - cam.x) + sq(tile.y + o[1] + 0.5 * (a[1] + b[1]) - cam.y)
                + sq(tile.z + o[2] + 0.5 * (a[2] + b[2]) - cam.z));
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
        put(out, (float) (ox + x), (float) (oy + y), (float) (oz + z), colour, tu, tv, OverlayTexture.NO_OVERLAY, light,
                fx, fy, fz);
    }

    /** The texture of the rock nearest {@code at} (a free tile's cell): the skin a plug across a way is drawn in. */
    static net.minecraft.world.level.block.state.BlockState rockNear(ClientLevel level, BlockPos at) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int reach = 1; reach <= 3; reach++) {
            for (Direction d : Direction.values()) {
                net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos.setWithOffset(at,
                        d.getStepX() * reach, d.getStepY() * reach, d.getStepZ() * reach));
                if (state.isSolidRender(level, pos) && !state.hasBlockEntity()) {
                    return state;
                }
            }
        }
        return net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
    }

    private static int tone(float tone) {
        int g = Math.max(0, Math.min(255, Math.round(255 * tone)));
        return 0xFF000000 | g << 16 | g << 8 | g;
    }

    private static double sq(double d) {
        return d * d;
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }
}
