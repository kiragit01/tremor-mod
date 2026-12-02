package tremor.client.lair;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4f;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.block.VineCarpetBlockEntity;
import tremor.client.hollow.VeinWeb;
import tremor.core.lair.LairShape;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.VineSignal;
import tremor.core.shape.VineSpread;
import tremor.core.shape.WebTexels;

/**
 * Draws the carpets of the lair's vine ({@code tremor.block.VineCarpetBlock}), set down anywhere (the owner,
 * 2026-11-26: «просто рендер для игрока будет особый получается»): on each face a carpet lies on, the lair's own web
 * ({@link WebTexels}, as {@link LairVeins} lays it: ragged cords in the creases, strands crossing over the face, laid by
 * noise in the world's own coordinates, so carpets side by side make one web and a strand runs on round a corner),
 * hard pixels of the flesh just off the face, its bright texels and its dark ones, lit by the light in the carpet's
 * cell. Laid, it grows in texel by texel over {@link #GROW_IN} ticks: nothing pops in. Then its web grows out past its
 * own block over the faces round it (the owner, 2026-11-25: «будет вот красивое разростание визуальное, типа вот будет
 * выходить за рамки своей сетки и адаптироваться к окружению»): along the open cells from its own, so round corners, up
 * and down steps and over edges, never through a wall, a block of way every {@link #SPREAD} ticks, thinner the farther,
 * thinning out to nothing at the reach the client's config sets ({@code effects.vineReach}); each face drawn by the
 * carpet nearest it. Only drawn: no block is placed (glow lichen does not spread by itself either, and the server has
 * nothing to do for it). Its strands are worked out once a carpet, again only when the server says blocks near it
 * changed ({@link VineCarpetBlockEntity#version}), its own faces did or the reach was set anew, a few carpets a frame at
 * most. By a mined node (the owner, 2026-11-25: «короче типа визуально пульсации будут от лазы видны и чем больше заполнен
 * узел, тем сильнее пульсация, а вообще надо подумать как можно понимать что последняя стадия, может как раз благодаря
 * лазе это сделать») the carpets touching it carry its beat on along the carpets touching them ({@link VineSignal}, worked
 * out again only once a carpet or a node came or went): with each beat of the node its light runs out along their
 * strands as a lair's beat runs through its web, at {@link LairVeins#SPEED}, the band lit texel by texel, each strand a
 * little out of step; brighter and fuller the fuller the node (an empty one carries nothing), and as often as it beats.
 * At its last stage the vine never goes dark between the beats: its bright strands smoulder in the dim light, breathing,
 * so the last stage is read off it far from the node. Render thread.
 */
public final class VineCarpets implements BlockEntityRenderer<VineCarpetBlockEntity> {
    private static final ResourceLocation FLESH = new ResourceLocation(Tremor.MODID, "block/lair_vein"),
            DIM = new ResourceLocation(Tremor.MODID, "block/lair_vein_dim"),
            LIT = new ResourceLocation(Tremor.MODID, "block/lair_vein_lit");
    /** A beat's light, its head and its tail, is this long (blocks), as a lair's. */
    private static final double TAIL = 2.4;
    /** The ways of the nodes' signals along the carpets ({@link LairShape#key} of each), and whether to work them out. */
    private static java.util.Map<Long, VineSignal.Way> ways = java.util.Map.of();
    private static boolean waysStale = true;
    /** How many times the ways were worked out: a face's places along them kept for the latest. */
    private static int waysMade;
    /**
     * How thick the web lies on a carpet's own faces: as by a lair's heart ({@link WebTexels#heart}), its strands
     * {@link #DENSE} times as close together as a lair's (there, a block of floor was crossed by a strand or none).
     */
    static final double OWN = 1, DENSE = 2;
    /** A carpet laid grows its web in over this many ticks... */
    static final int GROW_IN = 30;
    /** ...and on out over the faces round it a block of way every this many ticks ({@link VineSpread#grown}). */
    static final int SPREAD = 600;
    /** Strands worked out in a frame, at most this long (ns): the rest wait for the next frames. */
    private static final long BUDGET = 2_000_000;
    private static long window, spent;
    /** As the lair's web: a strand's dark texels keep this much of the flesh's colour; how far off its face it lies. */
    private static final float RIM = 0.55f, LIFT = 0.003f, LIFT_DISTANCE = 16;
    /** The carpets this client has, for the ways along them (every one loaded). */
    static final Set<VineCarpetBlockEntity> LAID = Collections.newSetFromMap(new IdentityHashMap<>());

    private final float[] shade = new float[6];
    private final int[] rows = new int[16], rects = new int[4 * 256], lit = new int[3 * 16];
    private final org.joml.Vector3f p = new org.joml.Vector3f(), n = new org.joml.Vector3f();

    public VineCarpets(BlockEntityRendererProvider.Context context) {
    }

    /** Mod bus. */
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(TremorBlocks.LAIR_VINE_ENTITY.get(), VineCarpets::new);
    }

    public static void laid(VineCarpetBlockEntity carpet) {
        LAID.add(carpet);
        changed();
    }

    public static void gone(VineCarpetBlockEntity carpet) {
        LAID.remove(carpet);
        changed();
    }

    /** A carpet or a node came or went: the signals' ways are worked out again before the next is drawn. */
    public static void changed() {
        waysStale = true;
    }

    /** The way of a node's signal into {@code carpet}, or null: none reaches it. */
    private static VineSignal.Way way(Level level, VineCarpetBlockEntity carpet) {
        if (waysStale) {
            waysStale = false;
            waysMade++;
            java.util.Set<Long> cells = new java.util.HashSet<>();
            for (VineCarpetBlockEntity c : LAID) {
                if (c.getLevel() == level) {
                    cells.add(LairShape.key(c.getBlockPos().getX(), c.getBlockPos().getY(), c.getBlockPos().getZ()));
                }
            }
            BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
            ways = cells.isEmpty() ? java.util.Map.of()
                    : VineSignal.ways(cells, (x, y, z) -> level.getBlockState(probe.set(x, y, z)).is(TremorBlocks.NODE.get()));
        }
        BlockPos p = carpet.getBlockPos();
        return ways.get(LairShape.key(p.getX(), p.getY(), p.getZ()));
    }

    /** A carpet's strands as worked out: for which of the server's words and faces, and on each face. */
    static final class Look {
        final int version, reach;
        final BlockState state;
        final List<Face> faces = new ArrayList<>();

        Look(int version, BlockState state, int reach) {
            this.version = version;
            this.state = state;
            this.reach = reach;
        }
    }

    /**
     * A face the web lies on: the block's (from the carpet's), which of its sides, its texels, its rectangles as grown
     * at {@link #at} (MAX_VALUE: grown whole); out past the carpet's own faces, how far its cell is by way from the
     * carpet's (blocks) and the light there (-1: one of its own, lit as its cell).
     */
    static final class Face {
        final int x, y, z, side;
        final int[] texels;
        int[] bright, dark;
        long at = Long.MIN_VALUE;
        double way;
        int light = -1;
        /** How far along each texel lies past the carpet's own place on its signal's way (blocks), for which ways. */
        float[] along;
        float least, most;
        int alongFor;

        Face(int x, int y, int z, int side, int[] texels) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            this.texels = texels;
        }
    }

    /** The strands of {@code carpet} worked out anew: its web on each face of the blocks round its cell it lies on. */
    static Look look(Level level, VineCarpetBlockEntity carpet) {
        BlockState state = carpet.getBlockState();
        int reach = tremor.config.TremorConfig.CLIENT.vineReach.get();
        Look look = new Look(carpet.version(), state, reach);
        BlockPos at = carpet.getBlockPos();
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        tremor.core.path.PathMap.Cells open = (x, y, z) -> !level.getBlockState(probe.set(x, y, z)).isSolidRender(level, probe);
        for (Direction d : Direction.values()) {
            if (!MultifaceBlock.hasFace(state, d)) {
                continue;
            }
            // The face of the block it lies on, looking back into its cell.
            int side = d.getOpposite().ordinal();
            int[] texels = WebTexels.texels(open, at.getX() + d.getStepX(), at.getY() + d.getStepY(),
                    at.getZ() + d.getStepZ(), side, OWN, DENSE);
            if (texels.length > 0) {
                look.faces.add(new Face(d.getStepX(), d.getStepY(), d.getStepZ(), side, texels));
            }
        }
        if (reach > 0) {
            spread(level, carpet, look, open, reach);
        }
        return look;
    }

    /**
     * Its web out over the faces round it within {@code reach} blocks of way ({@link VineSpread}), each with the light in
     * the open cell before it.
     */
    private static void spread(Level level, VineCarpetBlockEntity carpet, Look look, tremor.core.path.PathMap.Cells open,
                               int reach) {
        BlockPos at = carpet.getBlockPos();
        int ax = at.getX(), ay = at.getY(), az = at.getZ();
        List<int[]> others = new ArrayList<>();
        for (VineCarpetBlockEntity c : LAID) {
            BlockPos p = c.getBlockPos();
            if (c != carpet && c.getLevel() == level && Math.abs(p.getX() - ax) <= 2 * reach + 1
                    && Math.abs(p.getY() - ay) <= 2 * reach + 1 && Math.abs(p.getZ() - az) <= 2 * reach + 1) {
                others.add(new int[]{p.getX(), p.getY(), p.getZ()});
            }
        }
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        VineSpread.Laid laid = (x, y, z, side) -> {
            BlockState in = level.getBlockState(cell.set(x, y, z));
            return in.is(TremorBlocks.LAIR_VINE.get()) && MultifaceBlock.hasFace(in, Direction.from3DDataValue(side));
        };
        for (VineSpread.Face f : VineSpread.faces(open, laid, ax, ay, az, reach, others, OWN, DENSE)) {
            Face face = new Face(f.x() - ax, f.y() - ay, f.z() - az, f.side(), f.texels());
            face.way = f.way();
            face.light = net.minecraft.client.renderer.LevelRenderer.getLightColor(level, cell.set(
                    f.x() + WebTexels.DX[f.side()], f.y() + WebTexels.DY[f.side()], f.z() + WebTexels.DZ[f.side()]));
            look.faces.add(face);
        }
    }

    @Override
    public void render(VineCarpetBlockEntity carpet, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        Level level = carpet.getLevel();
        if (level == null) {
            return;
        }
        Look look = carpet.look instanceof Look l ? l : null;
        if (look == null || look.version != carpet.version() || look.state != carpet.getBlockState()
                || look.reach != tremor.config.TremorConfig.CLIENT.vineReach.get()) {
            long began = System.nanoTime();
            if (began - window > 16_000_000) {
                window = began;
                spent = 0;
            }
            if (spent < BUDGET) {
                look = look(level, carpet);
                carpet.look = look;
                spent += System.nanoTime() - began;
            }
            if (look == null) {
                return; // its turn comes in a frame or two
            }
        }
        double now = level.getGameTime() + partialTick;
        float grown = (float) Math.min(1, Math.max(0, (now - carpet.placedAt()) / GROW_IN));
        // How far out its web has grown (blocks of way), in steps of 5 ticks: its faces' rectangles made anew as often.
        long step = (long) Math.floor(now / 5);
        double front = (5 * step - carpet.placedAt()) / (double) SPREAD;
        TextureAtlasSprite flesh = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS)
                .getSprite(FLESH);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
        Matrix4f m = pose.last().pose();
        float[] t = fromCamera(carpet.getBlockPos());
        float tx = t[0], ty = t[1], tz = t[2]; // the carpet's block from the camera
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        // A node's beat it carries: how full the node is, read off its block each frame (an empty one carries nothing).
        VineSignal.Way signal = way(level, carpet);
        int fill = 0;
        if (signal != null) {
            int[] n = LairShape.cell(signal.node());
            BlockState node = level.getBlockState(new BlockPos(n[0], n[1], n[2]));
            fill = node.is(TremorBlocks.NODE.get()) ? node.getValue(tremor.block.NodeBlock.FILL) : 0;
            signal = fill > 0 ? signal : null;
        }
        for (Face face : look.faces) {
            int s = face.side;
            float cx = tx + face.x + 0.5f + 0.5f * WebTexels.DX[s], cy = ty + face.y + 0.5f + 0.5f * WebTexels.DY[s];
            float cz = tz + face.z + 0.5f + 0.5f * WebTexels.DZ[s];
            if (cx * WebTexels.DX[s] + cy * WebTexels.DY[s] + cz * WebTexels.DZ[s] > 0.01f) {
                continue; // facing away
            }
            boolean own = face.light < 0;
            if (face.at != Long.MAX_VALUE && (own || face.at != step)) {
                face.bright = rects(face, true, grown, front);
                face.dark = rects(face, false, grown, front);
                face.at = (own ? grown >= 1 : front - VineSpread.RAGGED > face.way + WebTexels.LAG_MOST) ? Long.MAX_VALUE
                        : step;
            }
            if (face.bright.length + face.dark.length == 0) {
                continue;
            }
            int lit = own ? light : face.light;
            float off = LIFT * Math.max(1f, (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / LIFT_DISTANCE);
            for (int i = 0; i < face.bright.length; i += 4) {
                quad(out, pose.last(), face, face.bright, i, off, lit, 1, flesh);
            }
            for (int i = 0; i < face.dark.length; i += 4) {
                quad(out, pose.last(), face, face.dark, i, off, lit, RIM, flesh);
            }
            if (signal != null) {
                beat(out, pose.last(), face, signal, fill, now, grown, front, off);
            }
        }
    }

    /**
     * The node's beat on one face: the band of each beat as it passes, texel by texel ({@link VeinWeb#level}), as
     * strong as the node is full; at its last stage, its bright texels smouldering in the dim light between the beats.
     */
    private void beat(VertexConsumer out, PoseStack.Pose pose, Face face, VineSignal.Way signal, int fill, double now,
                      float grown, double front, float off) {
        if (face.alongFor != waysMade) {
            along(face, signal);
        }
        int period = tremor.core.behavior.TrapRules.beatTicks(fill);
        double perBlock = 20 / LairVeins.SPEED, phase = Math.floorMod(signal.node() * 31, period);
        // A quarter full: a dim flicker in the darker shades; full: all of a lair's beat.
        double strength = 0.4 + 0.6 * (fill - 1) / (tremor.core.behavior.TrapRules.STAGES - 1);
        boolean last = fill >= tremor.core.behavior.TrapRules.STAGES;
        var atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        if (last) {
            // Between the beats its strands smoulder, breathing slowly: the last stage, read off it anywhere along it.
            float tone = (float) (0.75 + 0.2 * Math.sin(now * 0.12 + phase));
            for (int i = 0; i < face.bright.length; i += 4) {
                quad(out, pose, face, face.bright, i, 1.5f * off, LightTexture.FULL_BRIGHT, tone, atlas.getSprite(DIM));
            }
        }
        double since = Mth.positiveModulo(now - (signal.way() + face.least) * perBlock - phase, period);
        if (since * LairVeins.SPEED / 20 > TAIL + (face.most - face.least)) {
            return; // no band on it now
        }
        java.util.Arrays.fill(lit, 0);
        boolean any = false;
        for (int i = 0; i < face.texels.length; i++) {
            int t = face.texels[i];
            if (!shows(face, t, grown, front)) {
                continue;
            }
            double at = Mth.positiveModulo(now - (signal.way() + face.along[i]) * perBlock - phase, period)
                    * LairVeins.SPEED / 20 / TAIL;
            int glow = at < 1 ? VeinWeb.level(at, t, strength) : 0;
            if (glow > 0) {
                lit[16 * (glow >= 5 ? 0 : glow >= 3 ? 1 : 2) + WebTexels.v(t)] |= 1 << WebTexels.u(t);
                any = true;
            }
        }
        for (int look = 0; any && look < 3; look++) {
            int count = SwallowBlots.rects(lit, 16 * look, rects);
            for (int k = 0; k < count; k++) {
                quad(out, pose, face, rects, 4 * k, 2 * off, LightTexture.FULL_BRIGHT, look < 2 ? 1 : RIM,
                        atlas.getSprite(look == 0 ? LIT : look == 1 ? DIM : FLESH));
            }
        }
    }

    /**
     * How far along past the carpet's own place each texel of the face lies on the signal's way (blocks), its strand's
     * lag in it: on its own faces by how far the texel lies on along the way it comes in, out past them by the way
     * out to the face.
     */
    private static void along(Face face, VineSignal.Way signal) {
        int side = face.side;
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        face.along = new float[face.texels.length];
        float least = Float.MAX_VALUE, most = -Float.MAX_VALUE;
        for (int i = 0; i < face.texels.length; i++) {
            int t = face.texels[i];
            float on;
            if (face.light < 0) {
                float fu = (WebTexels.u(t) + 0.5f) / 16, fv = (WebTexels.v(t) + 0.5f) / 16;
                float px = face.x + o[0] + a[0] * fu + b[0] * fv - 0.5f, py = face.y + o[1] + a[1] * fu + b[1] * fv - 0.5f;
                float pz = face.z + o[2] + a[2] * fu + b[2] * fv - 0.5f;
                on = px * signal.dx() + py * signal.dy() + pz * signal.dz();
            } else {
                on = (float) face.way + 0.5f;
            }
            face.along[i] = on + WebTexels.lag(t);
            least = Math.min(least, face.along[i]);
            most = Math.max(most, face.along[i]);
        }
        face.least = least;
        face.most = most;
        face.alongFor = waysMade;
    }

    /** Whether texel {@code t} of the face has grown in: on its own faces by {@code grown}, out past them by {@code front}. */
    private static boolean shows(Face face, int t, float grown, double front) {
        return face.light < 0 ? WebTexels.n(t) < grown : VineSpread.grown(t, face.way, front);
    }

    /**
     * The face's texels of the bright or the dark shades grown in, as rectangles: on its own faces by {@code grown}
     * (by their own numbers), out past them as far as its web has grown ({@code front}, blocks of way).
     */
    private int[] rects(Face face, boolean bright, float grown, double front) {
        java.util.Arrays.fill(rows, 0);
        boolean own = face.light < 0;
        for (int t : face.texels) {
            if (VeinMesh.bright(t) == bright && shows(face, t, grown, front)) {
                rows[WebTexels.v(t)] |= 1 << WebTexels.u(t);
            }
        }
        return java.util.Arrays.copyOf(rects, 4 * SwallowBlots.rects(rows, 0, rects));
    }

    /**
     * The texels {@code r[i]..r[i + 3]} ({u0, v0, u1, v1} on the face's grid as {@link SwallowBlots} lays it) of the
     * face, {@code off} off it, in the flesh's own pixels there, its colour times {@code tone}; as {@link LairVeins} lays
     * a lair's, a rectangle on the face's edge drawn out past it by the lift and a hair.
     */
    private void quad(VertexConsumer out, PoseStack.Pose pose, Face face, int[] r, int i, float off, int light,
                      float tone, TextureAtlasSprite sprite) {
        int side = face.side;
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side];
        int g = Math.min(255, Math.round(255 * shade[side] * tone));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        float over = off + 0.001f;
        org.joml.Vector3f p = this.p, n = pose.normal().transform(nx, ny, nz, this.n);
        for (int j = 0; j < 4; j++) {
            int ru = j == 1 || j == 2 ? r[i + 2] : r[i], rv = j >= 2 ? r[i + 3] : r[i + 1];
            float u = ru / 16f, v = rv / 16f;
            float pu = u + (ru == 0 ? -over : ru == 16 ? over : 0), pv = v + (rv == 0 ? -over : rv == 16 ? over : 0);
            pose.pose().transformPosition(face.x + o[0] + a[0] * pu + b[0] * pv + nx * off,
                    face.y + o[1] + a[1] * pu + b[1] * pv + ny * off, face.z + o[2] + a[2] * pu + b[2] * pv + nz * off, p);
            put(out, p.x, p.y, p.z, colour, sprite.getU(u * 16), sprite.getV(v * 16), OverlayTexture.NO_OVERLAY, light, n.x,
                    n.y, n.z);
        }
    }

    /** As far as the client's config has it drawn ({@code effects.vineDistance}). */
    @Override
    public int getViewDistance() {
        return tremor.config.TremorConfig.CLIENT.vineDistance.get();
    }

    /** The box its strands may lie in (1.20.1: the block entity's own render box asks it). */
    public static AABB box(VineCarpetBlockEntity carpet) {
        return new AABB(carpet.getBlockPos()).inflate(1 + tremor.config.TremorConfig.CLIENT.vineReach.get());
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }

    /** Where the block at {@code at} is from the camera (blocks, unturned). */
    private static float[] fromCamera(BlockPos at) {
        net.minecraft.world.phys.Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        return new float[]{(float) (at.getX() - cam.x), (float) (at.getY() - cam.y), (float) (at.getZ() - cam.z)};
    }
}
