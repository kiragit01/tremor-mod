package tremor.client.lair;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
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
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import tremor.Tremor;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.client.hollow.VeinWeb;
import tremor.client.render.DeformationRenderer;
import tremor.core.lair.Knot;
import tremor.core.shape.SwallowBlots;
import tremor.lair.MiniTremor;
import tremor.lair.SleeperEntity;

/**
 * Draws the knots of the lairs' webs where their sleepers lie ({@link KnotMesh}, {@link Knot}, {@link SleeperEntity};
 * the owner, 2026-11-21: the old swelling of the floor's own blocks read as a tremor lying in ambush). Each is a crown
 * of lumps of the web's flesh on a floor, a wall or the roof round a lit one in its middle (the main nests' look before
 * their tulips), half sunk into the rock and breathing slowly, the strands running into it from several sides in hard pixels on the rock as the web is drawn ({@link LairVeins}),
 * lit by the place's own light. On each beat of the heart its light comes in along the strands, and the knot throbs
 * where it arrives, its flesh flashing lit (the beat's light, as the web's). Stirred, it swells and shudders. Letting a
 * small one out it splits open, its lit inside showing: off a floor the small one slides out over its rim, toward
 * where it goes, and down into the floor; off a wall or the roof it pushes out of the knot's middle and drops to the
 * floor; there its bump in the ground takes over ({@link #out}): nothing comes out of empty floor. A knot grows up out
 * of its rock as its sleeper comes and sinks back into it as it goes, its strands fading texel by texel. Render thread.
 */
public final class LairKnots {
    private static final ResourceLocation FLESH = new ResourceLocation(Tremor.MODID, "block/lair_vein"),
            DIM = new ResourceLocation(Tremor.MODID, "block/lair_vein_dim"),
            LIT = new ResourceLocation(Tremor.MODID, "block/lair_vein_lit");
    /**
     * A knot breathes this slowly (seconds a breath, as the sleeper's swelling did); with a breath a lump rises and swells
     * this much (blocks; a share of its size) and rocks this far (radians), as the main nests' crowns did.
     */
    private static final double BREATH_SECONDS = 3.6, RISE = 0.035, SWELL = 0.035, ROCK = 0.05;
    /** Stirred, its middle swells by this share of its size, the crown round it by this. */
    private static final double STIR_CORE = 0.25, STIR_BODY = 0.18;
    /** A beat come in swells what it reaches by this share. */
    private static final double THROB = 0.12;
    /**
     * Its lumps are drawn this far from the camera at most (blocks), beyond SMALL_FAR without its smallest lumps; its
     * strands as the web is ({@link LairVeins}).
     */
    private static final double LUMP_FAR = 48, SMALL_FAR = 24, FAR = 72, REST_FAR = 20, RIM_FAR = 12;
    /** A strand's texels lie this far out of their face (blocks), more far off: a hair over the web's own. */
    private static final float LIFT = 0.0045f, LIFT_DISTANCE = 16;
    /** A beat's light, its head and its tail, is this long (blocks; the web's). */
    private static final float TAIL = 2.4f;
    /** A strand's dark texels keep this much of the flesh's colour (the web's). */
    private static final float RIM = 0.55f;
    private static final int LOOK_EVERY = 20;
    /** A small one is drawn coming out of a floor's knot it was let out of for this long at most (ticks). */
    private static final int BIRTH = 26;

    /** Where a sleeper's knot is: its lair, its number there and where it lies, and once worked out its mesh. */
    private static final class Placed {
        final WorldLairClient.Known known;
        final Knot knot;
        final CompletableFuture<KnotMesh> working;

        Placed(WorldLairClient.Known known, Knot knot, CompletableFuture<KnotMesh> working) {
            this.known = known;
            this.knot = knot;
            this.working = working;
        }

        KnotMesh mesh() {
            return working.getNow(null);
        }
    }

    /** A knot close enough to draw its lumps this frame. */
    private record Shown(SleeperEntity sleeper, WorldLairClient.Known known, KnotMesh knot) {
    }

    private static final List<SleeperEntity> SLEEPERS = new ArrayList<>();
    private static final List<MiniTremor> MINIS = new ArrayList<>();
    /** By the sleeper's id; the knots and meshes by lair and sleeper number (a lair told of anew keeps its old ones). */
    private static final Map<Integer, Placed> PLACED = new HashMap<>();
    private static final Map<WorldLairClient.Known, Knot[]> KNOTS = new WeakHashMap<>();
    private static final Map<WorldLairClient.Known, Map<Integer, CompletableFuture<KnotMesh>>> MESHES = new WeakHashMap<>();
    /** The sleeper each small one came out of, by the small one's id (-1: none). */
    private static final Map<Integer, Integer> BORN = new HashMap<>();
    private static long scanned = Long.MIN_VALUE;
    private static ClientLevel scannedLevel;
    private static int frame;
    private static long logNanos, logMost, logQuads, logFrames, logKnots;
    private static final float[] shade = new float[6];
    private static BlockState flesh, dim, lit, dark;
    /** The flesh's block models' quads by side (the last: those of no side), looked up once a model. */
    private record Quads(BakedModel model, List<BakedQuad>[] faces) {
    }

    private static final Map<BlockState, Quads> QUADS = new HashMap<>();
    /** A lump's face's middle from the eye and its way out, worked out for each face drawn. */
    private static final org.joml.Vector3f MIDDLE = new org.joml.Vector3f(), FACING = new org.joml.Vector3f();
    /** A lump's turn onto each face of the rock: its up out of the face, its across and along the face's axes. */
    private static final Quaternionf[] ONTO = new Quaternionf[6];

    static {
        for (int s = 0; s < 6; s++) {
            int[] a = SwallowBlots.AXIS_U[s], b = SwallowBlots.AXIS_V[s];
            ONTO[s] = new Quaternionf().setFromNormalized(new Matrix3f(b[0], b[1], b[2], Knot.DX[s], Knot.DY[s], Knot.DZ[s],
                    a[0], a[1], a[2]));
        }
    }

    private LairKnots() {
    }

    // ---- what is near ----

    /** The sleepers and small ones round the camera, looked for once a tick; each new small one's knot, if it has one. */
    private static void scan(ClientLevel level, Vec3 cam) {
        long tick = level.getGameTime();
        if (tick == scanned && level == scannedLevel) {
            return;
        }
        scanned = tick;
        scannedLevel = level;
        SLEEPERS.clear();
        MINIS.clear();
        for (Entity e : level.getEntitiesOfClass(Entity.class, AABB.ofSize(cam, 2 * FAR + 16, 96, 2 * FAR + 16),
                e -> e instanceof SleeperEntity || e instanceof MiniTremor)) {
            if (e instanceof SleeperEntity s) {
                SLEEPERS.add(s);
            } else {
                MINIS.add((MiniTremor) e);
            }
        }
        PLACED.keySet().removeIf(id -> SLEEPERS.stream().noneMatch(s -> s.getId() == id));
        BORN.keySet().removeIf(id -> MINIS.stream().noneMatch(m -> m.getId() == id));
        for (MiniTremor m : MINIS) {
            born(m);
        }
    }

    /**
     * The sleeper whose knot {@code m} came out of, looked for once in its first ticks by where it came down (the
     * knot's own place on a floor, the floor under it off a wall or the roof); null: none, or gone.
     */
    private static SleeperEntity born(MiniTremor m) {
        Integer id = BORN.get(m.getId());
        if (id == null) {
            id = -1;
            for (SleeperEntity s : SLEEPERS) {
                Placed placed = m.tickCount <= 4 && !s.isRemoved() ? placed(s) : null;
                if (placed != null) {
                    WorldLairClient.Known known = placed.known;
                    Knot k = placed.knot;
                    if (Math.hypot(m.getX() - known.x - k.lx, m.getZ() - known.z - k.lz) < 0.75
                            && Math.abs(m.getY() - known.y - k.ly) < 1.5) {
                        id = s.getId();
                    }
                }
            }
            BORN.put(m.getId(), id);
        }
        for (SleeperEntity s : SLEEPERS) {
            if (s.getId() == id) {
                return s.isRemoved() ? null : s;
            }
        }
        return null;
    }

    /**
     * Whether a knot drawn now stands in cell {@code pos}: one of the cells its lumps stand in ({@link KnotMesh#cells}),
     * as the server rules it ({@code tremor.lair.WorldLairs#flesh}); unknown while its mesh is being worked out.
     */
    static boolean standsIn(ClientLevel level, BlockPos pos) {
        for (SleeperEntity s : level.getEntitiesOfClass(SleeperEntity.class, new AABB(pos).inflate(4))) {
            Placed placed = s.isRemoved() || s.shownMass < 0.01 ? null : placed(s);
            KnotMesh knot = placed == null ? null : placed.mesh();
            if (knot != null && knot.cells().contains(tremor.core.lair.LairShape.key(pos.getX() - placed.known.x,
                    pos.getY() - placed.known.y, pos.getZ() - placed.known.z))) {
                return true;
            }
        }
        return false;
    }

    /** Where {@code s}'s knot is and its mesh (worked out off the render thread once), or null while unknown. */
    private static Placed placed(SleeperEntity s) {
        Placed placed = PLACED.get(s.getId());
        if (placed != null && WorldLairClient.KNOWN.containsValue(placed.known)) {
            return placed;
        }
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != s.level() || !known.near(s.getX(), s.getY(), s.getZ(), 2)) {
                continue;
            }
            Knot[] knots = KNOTS.computeIfAbsent(known, k -> {
                Knot[] all = new Knot[k.shape().sleepers.size()];
                for (int i = 0; i < all.length; i++) {
                    all[i] = Knot.of(k.shape(), k.seed, i);
                }
                return all;
            });
            List<int[]> sleepers = known.shape().sleepers;
            int bx = (int) Math.floor(s.getX()), by = (int) Math.round(s.getY()), bz = (int) Math.floor(s.getZ());
            for (int i = 0; i < knots.length; i++) {
                int[] c = sleepers.get(i); // where it sleeps; its knot may lie on a wall or the roof above
                if (known.x + c[0] == bx && known.y + c[1] == by && known.z + c[2] == bz) {
                    int index = i;
                    Knot knot = knots[i];
                    CompletableFuture<KnotMesh> working = MESHES.computeIfAbsent(known, k -> new HashMap<>())
                            .computeIfAbsent(i, k -> CompletableFuture.supplyAsync(() -> {
                                KnotMesh mesh = KnotMesh.build(known.shape(), index, known.seed);
                                Tremor.LOGGER.info("Lair knot: sleeper {} on the {} at {} {} {}, {} strands, {} faces, {} lumps",
                                        index, knot.kind == Knot.FLOOR ? "floor" : knot.kind == Knot.WALL ? "wall" : "roof",
                                        known.x + knot.x, known.y + knot.y, known.z + knot.z, mesh.strands.size(),
                                        mesh.faces.size(), mesh.lumps.size());
                                return mesh;
                            }, Util.backgroundExecutor()));
                    placed = new Placed(known, knot, working);
                    PLACED.put(s.getId(), placed);
                    return placed;
                }
            }
        }
        return null;
    }

    // ---- drawing ----

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        if (WorldLairClient.KNOWN.isEmpty() || mc.level == null) {
            if (scannedLevel != null) { // no lair known any more: the sleepers and the level they were found in let go
                scannedLevel = null;
                SLEEPERS.clear();
                MINIS.clear();
                PLACED.clear();
                BORN.clear();
            }
            return;
        }
        ClientLevel level = mc.level;
        Vec3 cam = event.getCamera().getPosition();
        scan(level, cam);
        if (SLEEPERS.isEmpty()) {
            return;
        }
        frame++;
        long began = System.nanoTime();
        float partial = event.getPartialTick();
        double now = level.getGameTime() + partial;
        var atlas = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        TextureAtlasSprite fleshTex = atlas.getSprite(FLESH), dimTex = atlas.getSprite(DIM), litTex = atlas.getSprite(LIT);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
        if (flesh == null) {
            flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
            dim = flesh.setValue(LairVeinBlock.PULSE, 2);
            lit = flesh.setValue(LairVeinBlock.PULSE, 1);
            dark = TremorBlocks.LAIR_GRIP.get().defaultBlockState(); // the grip's own darker flesh, here and there
        }
        Frustum frustum = event.getFrustum();
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.last().pose().set(event.getPoseStack().last().pose());
        RenderSystem.applyModelViewMatrix();
        // The mod's own buffers, drawn at once while the matrix above stands (as the web's).
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        List<Shown> shown = new ArrayList<>();
        int quads = 0;
        for (SleeperEntity s : SLEEPERS) {
            Placed placed = s.isRemoved() ? null : placed(s);
            KnotMesh knot = placed == null ? null : placed.mesh();
            double grown = Math.max(0, Math.min(1, s.shownMass));
            if (knot == null || grown < 0.01) {
                continue;
            }
            if (!knot.arcs) {
                VeinMesh web = placed.known.veins();
                if (web != null) {
                    knot.arcs(web);
                }
            }
            WorldLairClient.Known known = placed.known;
            double mx = known.x + knot.knot.mx, my = known.y + knot.knot.my, mz = known.z + knot.knot.mz;
            double far = Math.sqrt((mx - cam.x) * (mx - cam.x) + (my - cam.y) * (my - cam.y) + (mz - cam.z) * (mz - cam.z));
            if (far > FAR + knot.reach || !frustum.isVisible(new AABB(mx - knot.reach, my - knot.reach, mz - knot.reach,
                    mx + knot.reach, my + knot.reach, mz + knot.reach))) {
                continue;
            }
            quads += strands(out, level, known, knot, now, cam, grown, fleshTex, dimTex, litTex, pos);
            if (far <= LUMP_FAR) {
                shown.add(new Shown(s, known, knot));
            }
        }
        BlockRenderDispatcher blocks = mc.getBlockRenderer();
        PoseStack pose = new PoseStack();
        for (Shown k : shown) {
            quads += lumps(out, pose, blocks, level, k.sleeper(), k.known(), k.knot(), now, partial, cam, pos);
        }
        for (MiniTremor m : MINIS) {
            SleeperEntity from = m.isRemoved() ? null : born(m);
            Placed placed = from == null ? null : PLACED.get(from.getId());
            KnotMesh knot = placed == null ? null : placed.mesh();
            if (knot != null && m.tickCount <= BIRTH + knot.knot.lands()) {
                quads += coming(out, pose, blocks, level, m, placed.known, knot, now, partial, cam, pos);
            }
        }
        // The texels' depth bias, as the web's (on a copy of a block the lift alone lost to it); the lumps share it, all
        // in one batch (a hair nearer in depth: nothing to see).
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popPose();
        RenderSystem.applyModelViewMatrix();
        long spent = System.nanoTime() - began;
        if (quads > 0) {
            logNanos += spent;
            logMost = Math.max(logMost, spent);
            logQuads += quads;
            logKnots += shown.size();
            if (++logFrames == 300) {
                Tremor.LOGGER.info("Lair knots: {} ms a frame on average, {} ms at most, {} quads and {} knots close a frame",
                        String.format(java.util.Locale.ROOT, "%.3f", logNanos / 300e6),
                        String.format(java.util.Locale.ROOT, "%.3f", logMost / 1e6), logQuads / 300,
                        String.format(java.util.Locale.ROOT, "%.1f", logKnots / 300.0));
                logNanos = logMost = logQuads = logFrames = logKnots = 0;
            }
        }
    }

    /**
     * A knot's strands: at rest as their few rectangles near enough (fewer texels while it grows or sinks), and the
     * texels a beat's light is passing as it runs in along them, each face's lit ones as few rectangles too.
     */
    private static int strands(VertexConsumer out, ClientLevel level, WorldLairClient.Known known, KnotMesh knot,
                               double now, Vec3 cam, double grown, TextureAtlasSprite fleshTex, TextureAtlasSprite dimTex,
                               TextureAtlasSprite litTex, BlockPos.MutableBlockPos pos) {
        double perBlock = 20 / LairVeins.SPEED, least = Double.MAX_VALUE, most = -Double.MAX_VALUE;
        for (KnotMesh.Strand s : knot.strands) {
            if (!Double.isNaN(s.base)) {
                least = Math.min(least, s.base);
                most = Math.max(most, s.arrives());
            }
        }
        // Whether a beat's light is on any of its strands now.
        boolean beat = least <= most && known.sinceBeat(now - least * perBlock) * LairVeins.SPEED / 20 <= TAIL + most - least;
        int n = 0;
        int[] one = new int[4];
        for (KnotMesh.Face face : knot.faces) {
            int side = face.side, wx = known.x + face.x, wy = known.y + face.y, wz = known.z + face.z;
            double cx = wx + 0.5 + 0.5 * VeinWeb.DX[side] - cam.x, cy = wy + 0.5 + 0.5 * VeinWeb.DY[side] - cam.y;
            double cz = wz + 0.5 + 0.5 * VeinWeb.DZ[side] - cam.z, far = cx * cx + cy * cy + cz * cz;
            boolean rest = far <= REST_FAR * REST_FAR;
            if (!rest && !beat || far > FAR * FAR
                    || cx * VeinWeb.DX[side] + cy * VeinWeb.DY[side] + cz * VeinWeb.DZ[side] > 0.01) {
                continue;
            }
            if (frame - face.looked >= LOOK_EVERY) {
                face.looked = frame - (int) Math.floorMod(BlockPos.asLong(wx, wy, wz) * 31, LOOK_EVERY);
                boolean solid = level.getBlockState(pos.set(wx, wy, wz)).isSolidRender(level, pos);
                pos.set(wx + VeinWeb.DX[side], wy + VeinWeb.DY[side], wz + VeinWeb.DZ[side]);
                face.shown = solid && !level.getBlockState(pos).isSolidRender(level, pos);
                face.light = LevelRenderer.getLightColor(level, pos);
            }
            if (!face.shown) {
                continue;
            }
            DeformationRenderer.Copy copy = DeformationRenderer.copy(wx, wy, wz);
            float off = LIFT * Math.max(1f, (float) Math.sqrt(far) / LIFT_DISTANCE);
            double ox = wx - cam.x, oy = wy - cam.y, oz = wz - cam.z;
            if (rest && grown > 0.98) {
                for (int i = 0; i < face.middle.length; i += 4) {
                    quad(out, side, ox, oy, oz, face.middle, i, off, face.light, 1, fleshTex, copy);
                }
                n += face.middle.length / 4;
                if (far <= RIM_FAR * RIM_FAR) {
                    for (int i = 0; i < face.rim.length; i += 4) {
                        quad(out, side, ox, oy, oz, face.rim, i, off, face.light, RIM, fleshTex, copy);
                    }
                    n += face.rim.length / 4;
                }
            } else if (rest) {
                // Growing in or fading out, texel by texel, each at its own moment.
                for (int t : face.texels) {
                    boolean bright = KnotMesh.shade(t) >= 2;
                    if (KnotMesh.n(t) < grown && (bright || far <= RIM_FAR * RIM_FAR)) {
                        one[0] = KnotMesh.u(t);
                        one[1] = KnotMesh.v(t);
                        one[2] = one[0] + 1;
                        one[3] = one[1] + 1;
                        quad(out, side, ox, oy, oz, one, 0, off, face.light, bright ? 1 : RIM, fleshTex, copy);
                        n++;
                    }
                }
            }
            if (beat) {
                n += lit(out, known, knot, face, now, perBlock, grown, side, ox, oy, oz, 2 * off, fleshTex, dimTex,
                        litTex, copy);
            }
        }
        return n;
    }

    /** Rows of a face's lit texels by look (the lit texture, the dim one, the flesh's dimmed), and their rectangles. */
    private static final int[] LIT_ROWS = new int[48], LIT_RECTS = new int[4 * 256];

    /** The texels of a face a beat's light is passing (on the texels at rest, a little farther off the face). */
    private static int lit(VertexConsumer out, WorldLairClient.Known known, KnotMesh knot, KnotMesh.Face face, double now,
                           double perBlock, double grown, int side, double ox, double oy, double oz, float off,
                           TextureAtlasSprite fleshTex, TextureAtlasSprite dimTex, TextureAtlasSprite litTex,
                           DeformationRenderer.Copy copy) {
        java.util.Arrays.fill(LIT_ROWS, 0);
        boolean any = false;
        for (int i = 0; i < face.texels.length; i++) {
            int t = face.texels[i];
            double arc = knot.strands.get(face.strand[i]).base + face.inward[i];
            if (Double.isNaN(arc) || KnotMesh.n(t) >= grown) {
                continue;
            }
            double behind = known.sinceBeat(now - arc * perBlock) * LairVeins.SPEED / 20;
            int glow = VeinWeb.level(behind / TAIL, KnotMesh.n(t), VeinWeb.strength(arc));
            if (glow > 0) {
                LIT_ROWS[(glow >= 5 ? 0 : glow >= 3 ? 16 : 32) + KnotMesh.v(t)] |= 1 << KnotMesh.u(t);
                any = true;
            }
        }
        if (!any) {
            return 0;
        }
        int n = 0;
        for (int look = 0; look < 3; look++) {
            int rects = SwallowBlots.rects(LIT_ROWS, 16 * look, LIT_RECTS);
            for (int r = 0; r < rects; r++) {
                quad(out, side, ox, oy, oz, LIT_RECTS, 4 * r, off, LightTexture.FULL_BRIGHT, look == 2 ? RIM : 1,
                        look == 0 ? litTex : look == 1 ? dimTex : fleshTex, copy);
            }
            n += rects;
        }
        return n;
    }

    /** How many breaths {@code s} has drawn by {@code now}, each knot its own. */
    private static double breaths(SleeperEntity s, double now) {
        return now / 20 / BREATH_SECONDS + s.getId() * 1.7 / (2 * Math.PI);
    }

    /** Whether it begins to draw a breath on this tick. */
    static boolean breathesIn(SleeperEntity s, long now) {
        return Math.floor(breaths(s, now)) != Math.floor(breaths(s, now - 1));
    }

    /** {@code s}'s lumps drawn once more into {@code out}, for one who hears its breath through the rock ({@code tremor.client.echo.EchoView}). */
    public static void heard(SleeperEntity s, VertexConsumer out, double now, float partial, Vec3 cam) {
        Placed placed = flesh == null ? null : placed(s);
        KnotMesh knot = placed == null ? null : placed.mesh();
        if (knot != null && s.shownMass >= 0.01) {
            lumps(out, new PoseStack(), Minecraft.getInstance().getBlockRenderer(), (ClientLevel) s.level(), s, placed.known, knot, now,
                    partial, cam, new BlockPos.MutableBlockPos());
        }
    }

    /**
     * A knot's lumps as they stand now ({@link KnotMesh#lay}: its crown), each a whole block's model as big every way:
     * breathing, swollen as far as its sleeper is stirred, throbbing where a beat comes in (its flesh flashing lit with
     * the beat's light), parted where a small one comes out of it, risen out of its rock as far as its sleeper has come.
     */
    private static int lumps(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                             SleeperEntity s, WorldLairClient.Known known, KnotMesh knot, double now, float partial,
                             Vec3 cam, BlockPos.MutableBlockPos pos) {
        Knot k = knot.knot;
        int light = LevelRenderer.getLightColor(level, pos.set(known.x + k.x + knot.N[0], known.y + k.y + knot.N[1],
                known.z + k.z + knot.N[2]));
        boolean small = cam.distanceToSqr(known.x + k.mx, known.y + k.my, known.z + k.mz) > SMALL_FAR * SMALL_FAR;
        double grown = Math.max(0, Math.min(1, s.shownMass)), stir = s.stirred(now);
        double breath = 2 * Math.PI * breaths(s, now);
        double shudder = 0.12 * stir * (1 - stir);
        // The whole knot glows at once, when the beat's light first reaches it along any strand (the owner, 2026-11-22:
        // lit piece by piece it looked as if its animation lagged).
        double perBlock = 20 / LairVeins.SPEED, first = Double.NaN;
        for (KnotMesh.Strand strand : knot.strands) {
            if (!strand.twig && !Double.isNaN(strand.base) && !(strand.arrives() >= first)) {
                first = strand.arrives();
            }
        }
        double middle = Double.isNaN(first) ? 0 : thump(known.sinceBeat(now - first * perBlock)) * VeinWeb.strength(first);
        // Parted where a small one comes out: toward where it goes on a floor, all round one coming up in the middle or
        // pushing out of a wall's or the roof's knot.
        double open = 0, heading = 0;
        boolean round = false;
        for (MiniTremor m : MINIS) {
            if (m.isRemoved() || m.tickCount > BIRTH + 12 + k.lands() || born(m) != s) {
                continue;
            }
            double t = m.tickCount + partial;
            double o = SleeperEntity.smooth(t / 5) * (1 - SleeperEntity.smooth((t - 14 - k.lands() / 2.0) / 10));
            if (o > open) {
                Vec3 at = m.getPosition(partial);
                double dx = at.x - known.x - k.mx, dy = at.y - known.y - k.my, dz = at.z - known.z - k.mz;
                double across = dx * knot.B[0] + dy * knot.B[1] + dz * knot.B[2];
                double along = dx * knot.A[0] + dy * knot.A[1] + dz * knot.A[2];
                open = o;
                heading = Math.hypot(across, along) > 0.05 ? Math.atan2(along, across) : Math.toRadians(m.getYRot() + 90);
                round = k.kind != Knot.FLOOR || m.state() != MiniTremor.UNDER && Math.hypot(across, along) < 0.6;
            }
        }
        double px = -Math.sin(heading), pz = Math.cos(heading);
        int n = 0, c = 0;
        for (KnotMesh.Lump lump : knot.lumps) {
            if (small && lump.size < 0.5) {
                continue; // too small to tell so far off
            }
            double own = middle, b = Math.sin(breath + lump.phase * 1.3);
            double size = lump.size * (1 + SWELL * b + (lump.kind == KnotMesh.CORE ? STIR_CORE : STIR_BODY) * stir + THROB * own);
            double foot = lump.y + RISE * b, x = lump.x, z = lump.z, lean = 0;
            if (open > 0) {
                if (round) {
                    x += Math.cos(lump.bearing) * 0.26 * open;
                    z += Math.sin(lump.bearing) * 0.26 * open;
                    lean = 0.3 * open;
                } else if (lump.kind == KnotMesh.CORE) {
                    double side = x * px + z * pz >= 0 == (c++ % 2 == 0) ? 1 : -1; // the middle splits either way
                    x += px * side * 0.32 * open;
                    z += pz * side * 0.32 * open;
                    foot -= 0.08 * open;
                    lean = 0.35 * open;
                } else {
                    double off = Math.IEEEremainder(lump.bearing - heading, 2 * Math.PI), wide = Math.toRadians(70);
                    if (Math.abs(off) < wide) {
                        double push = 0.3 * open * (1 - Math.abs(off) / wide) * (off >= 0 ? 1 : -1);
                        x += px * push;
                        z += pz * push;
                        lean = 0.3 * open * (1 - Math.abs(off) / wide);
                    }
                }
            }
            x += shudder * Math.sin(now * 2.1 + lump.phase * 9);
            z += shudder * Math.cos(now * 2.3 + lump.phase * 7);
            double top = foot + size / 2; // off its rock; its foot stays in it
            double[] at = knot.point(x, lump.floor + foot - (1 - grown) * (Math.max(0, top) + 0.06), z);
            BlockState state = own > 0.55 ? lit : own > 0.3 ? dim : switch (lump.look) {
                case 1 -> dim;
                case 2 -> lit;
                case 3 -> dark;
                default -> flesh;
            };
            pose.pushPose();
            pose.translate(known.x + at[0] - cam.x, known.y + at[1] - cam.y, known.z + at[2] - cam.z);
            pose.mulPose(ONTO[k.side]);
            pose.mulPose(Axis.YP.rotation(lump.yaw));
            pose.mulPose(Axis.XP.rotation(lump.tilt + (float) (ROCK * b + lean)));
            pose.mulPose(Axis.YP.rotation(lump.spin));
            // Its light comes up and goes down with the beat's, step by step of the game's sixteen, not in one jump.
            int glowing = Math.max(LightTexture.block(light), (int) Math.round(15 * Math.min(1, own / 0.6)));
            lump(out, pose, blocks, state, size, size, size, 0, 0, LightTexture.pack(glowing, LightTexture.sky(light)));
            pose.popPose();
            n += 6;
        }
        return n;
    }

    /**
     * A small one coming out of the knot it was let out of: a lump of flesh lit from within with two bits of it beside.
     * Off a floor it pushes up in the knot's split and slides out over its rim the way it goes and down into the floor
     * there; off a wall or the roof it pushes out of the knot's middle and drops to the floor, where it sinks in.
     */
    private static int coming(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, ClientLevel level,
                              MiniTremor m, WorldLairClient.Known known, KnotMesh knot, double now, float partial, Vec3 cam,
                              BlockPos.MutableBlockPos pos) {
        int state = m.state();
        if (state != MiniTremor.UNDER && state != MiniTremor.UP) {
            return 0;
        }
        Knot k = knot.knot;
        double t = m.tickCount + partial, mx = known.x + k.mx, my = known.y + k.my, mz = known.z + k.mz;
        Vec3 at = m.getPosition(partial);
        double x, y, z, top, heading;
        boolean inside;
        if (k.kind == Knot.FLOOR) {
            double follow = SleeperEntity.smooth((t - 2) / 8);
            x = mx + (at.x - mx) * follow;
            z = mz + (at.z - mz) * follow;
            double r = Math.hypot(x - mx, z - mz);
            top = 0.62 * SleeperEntity.smooth(t / 4) * (1 - SleeperEntity.smooth((r - 0.4 * knot.radius) / (0.75 * knot.radius)));
            y = my + top;
            heading = r > 0.05 ? Math.atan2(z - mz, x - mx) : Math.toRadians(m.getYRot() + 90);
            inside = r < knot.radius;
        } else {
            // Out of the knot's middle along its face's normal, then down to the floor under it, then into the floor.
            int fall = k.lands() - Knot.OUT_TICKS;
            double[] o = knot.point(0, 0.45 * SleeperEntity.smooth(t / Knot.OUT_TICKS), 0); // out to Knot.start, and on
            double sx = known.x + o[0], sy = known.y + o[1], sz = known.z + o[2];
            double lx = known.x + k.lx, ly = known.y + k.ly + 0.21, lz = known.z + k.lz;
            double u = Math.max(0, Math.min(1, (t - Knot.OUT_TICKS) / Math.max(1, fall)));
            double landed = Math.max(0, t - k.lands());
            double follow = SleeperEntity.smooth(landed / 8);
            x = sx + (lx - sx) * SleeperEntity.smooth(u) + (at.x - lx) * follow;
            z = sz + (lz - sz) * SleeperEntity.smooth(u) + (at.z - lz) * follow;
            y = sy + (ly - sy) * u * u - 0.32 * SleeperEntity.smooth(landed / 6);
            top = 1 - SleeperEntity.smooth((landed - 2) / 6);
            heading = Math.atan2(lz - sz, lx - sx) + 0.3 * t;
            inside = t < Knot.OUT_TICKS + 1;
        }
        if (state == MiniTremor.UP) {
            top *= 1 - SleeperEntity.smooth((m.stateAge() + partial) / 5); // its clump comes up out of the knot instead
        }
        if (top <= 0.005) {
            return 0;
        }
        double qx = -Math.sin(heading), qz = Math.cos(heading), size = 0.46 * (1 + 0.06 * Math.sin(now * 1.4 + m.getId()));
        int light = inside ? LightTexture.FULL_BRIGHT : LevelRenderer.getLightColor(level, pos.set(Math.floor(x), Math.floor(y + 0.3), Math.floor(z)));
        float yaw = (float) (Math.PI / 2 - heading + 0.2 * Math.sin(now * 0.5 + m.getId()));
        double low = k.kind == Knot.FLOOR ? 0.21 : 0;
        draw(out, pose, blocks, inside ? lit : dim, x, y - low, z, size, 0.42, size * 1.15, yaw, 0.25f, light, cam);
        for (int i = -1; i <= 1; i += 2) {
            draw(out, pose, blocks, i < 0 ? dim : flesh, x + qx * i * 0.22 - Math.cos(heading) * 0.1, y - low - 0.08,
                    z + qz * i * 0.22 - Math.sin(heading) * 0.1, 0.27, 0.24, 0.32, yaw + i * 0.5f, 0.1f * i, light, cam);
        }
        return 18;
    }

    /**
     * How far a small one's bump in the ground stands, 0 to 1 ({@link WorldLairClient}): while it is still in the knot
     * it came out of, or coming down from one on a wall or the roof, none (it is drawn here); out of it, up as it leaves
     * the rim or once it is down. Any other one rises out of the ground over its first ten ticks, as ever.
     */
    public static double out(MiniTremor m, float partial) {
        double ramp = Math.min(1, (m.tickCount + partial) / 10.0);
        SleeperEntity from = born(m);
        Placed placed = from == null ? null : PLACED.get(from.getId());
        if (placed == null) {
            return ramp;
        }
        Knot k = placed.knot;
        double t = m.tickCount + partial;
        if (k.kind != Knot.FLOOR) {
            return SleeperEntity.smooth((t - k.lands() - 2) / 8);
        }
        KnotMesh knot = placed.mesh();
        double radius = knot == null ? 1.3 : knot.radius;
        Vec3 at = m.getPosition(partial);
        double r = Math.hypot(at.x - placed.known.x - k.mx, at.z - placed.known.z - k.mz);
        return Math.min(SleeperEntity.smooth((r - 0.8 * radius) / 0.8), SleeperEntity.smooth((t - 6) / 8));
    }

    /** A lump turned onto its rock already: a block's model scaled {@code w} across, {@code h} out and {@code l} along. */
    private static void lump(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, BlockState state, double w,
                             double h, double l, float yaw, float tilt, int light) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotation(yaw));
        pose.mulPose(Axis.XP.rotation(tilt));
        pose.scale((float) w, (float) h, (float) l);
        pose.translate(-0.5, -0.5, -0.5);
        BakedModel model = blocks.getBlockModel(state);
        Quads cached = QUADS.get(state);
        if (cached == null || cached.model() != model) { // looked up anew after the resources reload
            RandomSource random = RandomSource.create(42);
            @SuppressWarnings("unchecked")
            List<BakedQuad>[] all = new List[7];
            for (int f = 0; f <= 6; f++) {
                random.setSeed(42);
                all[f] = model.getQuads(state, f < 6 ? Direction.from3DDataValue(f) : null, random, ModelData.EMPTY,
                        RenderType.solid());
            }
            cached = new Quads(model, all);
            QUADS.put(state, cached);
        }
        PoseStack.Pose last = pose.last();
        for (int f = 0; f <= 6; f++) {
            if (f < 6) {
                // A face turned away from the eye is not handed on (half of them): its middle and its way out, as drawn.
                Direction d = Direction.from3DDataValue(f);
                last.pose().transformPosition(0.5f + 0.5f * d.getStepX(), 0.5f + 0.5f * d.getStepY(),
                        0.5f + 0.5f * d.getStepZ(), MIDDLE);
                last.normal().transform(d.getStepX(), d.getStepY(), d.getStepZ(), FACING);
                if (MIDDLE.dot(FACING) >= 0) {
                    continue;
                }
            }
            float tone = f == 6 ? 1 : shade[f];
            for (BakedQuad quad : cached.faces()[f]) {
                out.putBulkData(last, quad, tone, tone, tone, light, OverlayTexture.NO_OVERLAY);
            }
        }
        pose.popPose();
    }

    /** A lump standing free (a small one coming out): its middle at the point, upright. */
    private static void draw(VertexConsumer out, PoseStack pose, BlockRenderDispatcher blocks, BlockState state, double x,
                             double y, double z, double w, double h, double l, float yaw, float tilt, int light, Vec3 cam) {
        pose.pushPose();
        pose.translate(x - cam.x, y - cam.y, z - cam.z);
        lump(out, pose, blocks, state, w, h, l, yaw, tilt, light);
        pose.popPose();
    }

    /**
     * The texels {@code r[i]..r[i + 3]} ({u0, v0, u1, v1} on the face's grid) of face {@code side} of the block at
     * (ox, oy, oz) from the camera, {@code off} off the face, in the texture's own pixels there, its colour times
     * {@code tone}; on the copy of the block if the ground lifts it (null: on the block). As the web's.
     */
    private static void quad(VertexConsumer out, int side, double ox, double oy, double oz, int[] r, int i, float off,
                             int light, float tone, TextureAtlasSprite sprite, DeformationRenderer.Copy copy) {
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
            put(out, (float) (ox + x), (float) (oy + y), (float) (oz + z), colour, sprite.getU(u * 16), sprite.getV(v * 16),
                    OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        }
    }

    /** How far a beat's swelling stands {@code ticks} after it reaches (as the heart's): up at once, sinking back. */
    /** A beat's light in a knot: it swells in over a quarter of a second and dies down over about half a second. */
    private static double thump(double ticks) {
        // Soft both ways, not long (the owner, 2026-11-22: the knots blinked; they should glow as if breathing).
        return ticks < 0 ? 0 : ticks < 5 ? SleeperEntity.smooth(ticks / 5) : Math.exp(-(ticks - 5) / 7);
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }
}
