package tremor.client.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.event.TickEvent;
import tremor.client.wasteland.WastelandGround;
import tremor.network.TremorMiragePayload;
import tremor.network.TremorWastelandPayload;
import tremor.wasteland.Wasteland;

/**
 * The wasteland's mirage (the owner, 2026-11-26): once the avalanche has begun, pieces of the player's own world (whole
 * chunks cut round where they were taken, {@code tremor.wasteland.Mirage}) show far off at the sides of the run and
 * beyond the lake, hanging over the plain, and glitch: "то верх ногами они, то его дергает и телепает", turned upside
 * down, jerking and shaking, jumping to another place. Never near the player: one they come near, or leave behind,
 * glitches away to somewhere ahead, so nobody ever gets to one. Each piece is baked once into meshes as the hills'
 * copies are ({@link VertexList}: lit evenly, as the plain is, its grass coloured as where it was cut) and drawn whole,
 * turned and moved, {@value #SHOWN} at once at most. It comes and goes by flickers, a glitch's own; nothing else of it
 * pops.
 */
public final class MirageRenderer {
    /** Pieces shown at once at most; the first this many seconds after the avalanche begins, then one more this often. */
    static final int SHOWN = 4;
    static final double FIRST = 2, EVERY = 3.5;
    /**
     * Shown no nearer the player than this (blocks, across); one they come within the second glitches away. Near enough
     * to be seen through the avalanche's haze (the owner: "их тогда возможно просто не увидит игрок").
     */
    static final double PLACE_NEAR = 40, NEAREST = 30;
    /** Shown pieces keep this far apart (blocks, across). */
    static final double APART = 30;
    /** Sites at the sides of the run: this far ahead of the player toward the lake and to one side (blocks), and more. */
    static final double AHEAD_MIN = 25, AHEAD_MORE = 35, SIDE_MIN = 28, SIDE_MORE = 20;
    /** Sites beyond the lake: this far past its hole along the run (blocks), and more, and to either side at most. */
    static final double BEYOND_MIN = 25, BEYOND_MORE = 35, BEYOND_SIDE = 45;
    /** Taken once the player is this near the hole (blocks), the lake in sight. */
    static final double BEYOND_FROM = 120;
    /** A jump in sight: this far from where it was at least (blocks, across), and up to this much more. */
    static final double HOP = 8, HOP_MORE = 14;
    /** A piece's bottom hangs this far over the plain, and up to the second more (blocks); beyond the lake higher. */
    static final double LIFT = 5, LIFT_MORE = 10, LIFT_BEYOND = 4;
    /** How far a jerk throws a piece at most (blocks). */
    static final double JERK = 3;
    /** A piece baked to more vertices than this is never shown: four at most cost a few milliseconds a frame at worst. */
    static final int MAX_VERTICES = 30_000;

    private static List<Piece> pieces = List.of();
    private static final List<Shown> shown = new ArrayList<>();
    private static final PieceLevel bakeLevel = new PieceLevel();
    private static final Posed posed = new Posed();

    private MirageRenderer() {
    }

    /** A piece of the world as the client keeps it: its blocks, and its meshes once baked. */
    private static final class Piece {
        final TremorMiragePayload.Piece cut;
        final BlockState[] palette;
        /** By layer; null until baked ({@link #bake}). */
        Map<RenderType, VertexList> meshes;
        int vertices;

        Piece(TremorMiragePayload.Piece cut) {
            this.cut = cut;
            palette = new BlockState[cut.palette().length];
            for (int i = 0; i < palette.length; i++) {
                palette[i] = Block.stateById(cut.palette()[i]);
            }
        }

        BlockState at(int x, int y, int z) {
            if (x < 0 || x > 15 || z < 0 || z > 15 || y < 0 || y >= cut.height()) {
                return Blocks.AIR.defaultBlockState();
            }
            int k = cut.at(x, y, z);
            return k == 0 || k > palette.length ? Blocks.AIR.defaultBlockState() : palette[k - 1];
        }
    }

    /** One piece shown: where, how turned, and its glitches. */
    private static final class Shown {
        Piece piece;
        /** Whether it has a place, is about to go from it (only a short way: hop), is drawn this tick, hangs upside down. */
        boolean placed, leaving, hop, visible, flipped;
        /** Its middle in the world. */
        double x, y, z;
        /** Its quarter turns about the up; ticks to its next glitch, of flickering left, of jerking left. */
        int yaw, wait, flicker = 1, jerk;
        /** This tick's jerk: thrown this far, and turned this many quarters more. */
        double jx, jy, jz;
        int jyaw;
    }

    public static void accept(TremorMiragePayload payload) {
        List<Piece> list = new ArrayList<>();
        for (TremorMiragePayload.Piece cut : payload.pieces()) {
            list.add(new Piece(cut));
        }
        pieces = list;
        shown.clear();
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        pieces = List.of();
        shown.clear();
    }

    /** The glitches, a tick at a time: more pieces as the avalanche goes on, each jerking, turning, jumping. */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.level.dimension() != Wasteland.KEY) {
            pieces = List.of(); // out of the wasteland: the next arrival brings them again
            shown.clear();
            return;
        }
        TremorWastelandPayload s = WastelandGround.state();
        if (!s.waving() || s.waveStart() < 0 || pieces.isEmpty()) {
            shown.clear();
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        double since = (mc.level.getGameTime() - s.waveStart()) / 20.0;
        int wanted = (int) Math.max(0, Math.min(SHOWN, Math.floor((since - FIRST) / EVERY) + 1));
        while (shown.size() < wanted) {
            shown.add(new Shown());
        }
        RandomSource r = mc.player.getRandom();
        double px = mc.player.getX(), pz = mc.player.getZ();
        for (Shown sh : shown) {
            tick(sh, r, s, px, pz);
        }
    }

    private static void tick(Shown sh, RandomSource r, TremorWastelandPayload s, double px, double pz) {
        if (sh.placed && !sh.leaving && (Math.hypot(sh.x - px, sh.z - pz) < NEAREST || ahead(sh, s, px, pz) < -8)) {
            // The player near it, or past it: it goes elsewhere, never within reach, never left behind.
            sh.leaving = true;
            sh.flicker = 2 + r.nextInt(3);
        }
        if (sh.placed && !sh.leaving && sh.flicker == 0 && --sh.wait <= 0) {
            glitch(sh, r);
        }
        if (sh.flicker > 0) {
            sh.visible = sh.placed && r.nextBoolean();
            if (--sh.flicker == 0) {
                if (!sh.placed || sh.leaving) {
                    // Gone, and flickering in somewhere else (or tried again a little later, if no place would do); a
                    // hop's a short way off, at once, so that it is seen to jump.
                    boolean hopped = sh.hop && hop(sh, r, px, pz);
                    sh.leaving = sh.hop = false;
                    sh.placed = hopped || place(sh, r, s, px, pz);
                    sh.flicker = hopped ? 1 + r.nextInt(3) : sh.placed ? 5 + r.nextInt(8) : 10;
                    sh.visible = hopped;
                } else {
                    sh.visible = true;
                }
            }
        } else {
            sh.visible = sh.placed;
        }
        if (sh.jerk > 0) {
            sh.jerk--;
            sh.jx = (r.nextDouble() * 2 - 1) * JERK;
            sh.jy = (r.nextDouble() * 2 - 1) * JERK * 0.5;
            sh.jz = (r.nextDouble() * 2 - 1) * JERK;
            sh.jyaw = r.nextInt(5) == 0 ? 1 + r.nextInt(3) : 0;
        } else {
            sh.jx = sh.jy = sh.jz = 0;
            sh.jyaw = 0;
        }
    }

    /** A script's camera only: the middle of the shown piece nearest (x, z), or null if none is. */
    public static double[] nearest(double x, double z) {
        Shown best = null;
        for (Shown sh : shown) {
            if (sh.placed && (best == null || Math.hypot(sh.x - x, sh.z - z) < Math.hypot(best.x - x, best.z - z))) {
                best = sh;
            }
        }
        return best == null ? null : new double[]{best.x, best.y, best.z};
    }

    /** One glitch of a piece: it jerks and shakes, turns upside down (or back), turns round, or jumps elsewhere. */
    private static void glitch(Shown sh, RandomSource r) {
        double g = r.nextDouble();
        if (g < 0.4) {
            sh.jerk = 3 + r.nextInt(7);
        } else if (g < 0.62) {
            sh.flipped = !sh.flipped;
            sh.jerk = 1 + r.nextInt(2);
        } else if (g < 0.8) {
            sh.yaw = (sh.yaw + 1 + r.nextInt(3)) & 3;
            sh.jerk = 1;
        } else {
            sh.leaving = sh.hop = true;
            sh.flicker = 1 + r.nextInt(3);
        }
        sh.wait = 10 + r.nextInt(40);
    }

    /** The piece a short way from where it is, the same piece, no nearer the player nor another; false if none would do. */
    private static boolean hop(Shown sh, RandomSource r, double px, double pz) {
        for (int tries = 0; tries < 6; tries++) {
            double a = r.nextDouble() * 2 * Math.PI, d = HOP + r.nextDouble() * HOP_MORE;
            double x = sh.x + Math.cos(a) * d, z = sh.z + Math.sin(a) * d;
            if (Math.hypot(x - px, z - pz) >= PLACE_NEAR && !crowded(sh, x, z)) {
                sh.x = x;
                sh.z = z;
                return true;
            }
        }
        return false;
    }

    /** How far ahead of the player toward the lake the piece is (blocks; negative: behind them). */
    private static double ahead(Shown sh, TremorWastelandPayload s, double px, double pz) {
        double[] f = forward(s, px, pz);
        return (sh.x - px) * f[0] + (sh.z - pz) * f[1];
    }

    /** The way from the player to the lake's hole (the run's own way once they are at it). */
    private static double[] forward(TremorWastelandPayload s, double px, double pz) {
        double dx = s.holeX() - px, dz = s.holeZ() - pz, d = Math.hypot(dx, dz);
        return d > 4 ? new double[]{dx / d, dz / d} : new double[]{s.dirX(), s.dirZ()};
    }

    /**
     * A new place for the piece, false if none would do: at a side of the run ahead of the player, or, the lake in
     * sight, over its far side and past it; never near the player nor another piece. A piece not shown elsewhere now,
     * turned any way, upside down now and then.
     */
    private static boolean place(Shown sh, RandomSource r, TremorWastelandPayload s, double px, double pz) {
        double[] f = forward(s, px, pz);
        boolean lakeNear = Math.hypot(s.holeX() - px, s.holeZ() - pz) < BEYOND_FROM;
        for (int tries = 0; tries < 8; tries++) {
            double x, z, lift = LIFT + r.nextDouble() * LIFT_MORE;
            if (lakeNear && r.nextDouble() < 0.4) {
                double a = BEYOND_MIN + r.nextDouble() * BEYOND_MORE, c = (r.nextDouble() * 2 - 1) * BEYOND_SIDE;
                x = s.holeX() + a * s.dirX() - c * s.dirZ();
                z = s.holeZ() + a * s.dirZ() + c * s.dirX();
                lift += LIFT_BEYOND;
            } else {
                double a = AHEAD_MIN + r.nextDouble() * AHEAD_MORE;
                double c = (r.nextBoolean() ? 1 : -1) * (SIDE_MIN + r.nextDouble() * SIDE_MORE);
                x = px + a * f[0] - c * f[1];
                z = pz + a * f[1] + c * f[0];
            }
            if (Math.hypot(x - px, z - pz) < PLACE_NEAR || crowded(sh, x, z)) {
                continue;
            }
            sh.piece = pick(sh, r);
            if (sh.piece == null) {
                return false;
            }
            sh.x = x;
            sh.z = z;
            sh.y = s.holeY() + lift + sh.piece.cut.height() / 2.0;
            sh.yaw = r.nextInt(4);
            sh.flipped = r.nextInt(10) < 3;
            sh.wait = 20 + r.nextInt(50);
            return true;
        }
        return false;
    }

    private static boolean crowded(Shown sh, double x, double z) {
        for (Shown other : shown) {
            if (other != sh && other.placed && Math.hypot(other.x - x, other.z - z) < APART) {
                return true;
            }
        }
        return false;
    }

    /** A baked piece not shown elsewhere now if there is one, else any baked one; null while none is baked. */
    private static Piece pick(Shown sh, RandomSource r) {
        int n = pieces.size(), from = r.nextInt(n);
        Piece any = null;
        for (int i = 0; i < n; i++) {
            Piece p = pieces.get((from + i) % n);
            if (p.meshes == null || p.vertices > MAX_VERTICES) {
                continue;
            }
            boolean taken = false;
            for (Shown other : shown) {
                taken |= other != sh && other.placed && other.piece == p;
            }
            if (!taken) {
                return p;
            }
            any = any == null ? p : any;
        }
        return any;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES && !pieces.isEmpty()) {
            DeformationRenderer.withCamera(event, MirageRenderer::render);
        }
    }

    private static void render(RenderLevelStageEvent event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || level.dimension() != Wasteland.KEY) {
            return;
        }
        // One piece baked a frame at most: they come at the arrival, long before the avalanche.
        for (Piece p : pieces) {
            if (p.meshes == null) {
                bake(level, p);
                break;
            }
        }
        if (shown.isEmpty()) {
            return;
        }
        long started = System.nanoTime();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        for (RenderType layer : RenderType.chunkBufferLayers()) {
            VertexConsumer out = null;
            for (Shown sh : shown) {
                VertexList mesh = sh.visible && sh.piece != null ? sh.piece.meshes.get(layer) : null;
                if (mesh == null || !seen(event, sh)) {
                    continue;
                }
                if (out == null) {
                    out = buffers.getBuffer(layer);
                }
                mesh.emit(posed.set(out, level, sh, cam), 0, 0, 0);
                statVertices += mesh.size();
            }
            if (out != null) {
                buffers.endBatch(layer);
            }
        }
        statNanos += System.nanoTime() - started;
        if (++statFrames == 600) {
            // What it costs, now and then while it shows (for the owner's eye on the frame time).
            tremor.Tremor.LOGGER.info(String.format(java.util.Locale.ROOT, "wasteland mirage: %d shown, %d vertices"
                    + " and %.2f ms a frame", shown.size(), statVertices / statFrames, statNanos / 1e6 / statFrames));
            statFrames = 0;
            statVertices = statNanos = 0;
        }
    }

    private static int statFrames;
    private static long statVertices, statNanos;

    /** Whether any of the piece can be in the view now. */
    private static boolean seen(RenderLevelStageEvent event, Shown sh) {
        double r = Math.sqrt(128 + sh.piece.cut.height() * sh.piece.cut.height() / 4.0) + JERK;
        double x = sh.x + sh.jx, y = sh.y + sh.jy, z = sh.z + sh.jz;
        return event.getFrustum().isVisible(new AABB(x - r, y - r, z - r, x + r, y + r, z + r));
    }

    /**
     * Bakes the piece's blocks into a mesh per layer, each block among its own neighbours in the piece (the faces
     * between them left out, its corners shaded by them), lit by the full sky.
     */
    private static void bake(ClientLevel level, Piece piece) {
        long started = System.nanoTime();
        BlockRenderDispatcher dispatcher = Minecraft.getInstance().getBlockRenderer();
        RandomSource random = RandomSource.create();
        bakeLevel.set(level, piece);
        Map<RenderType, VertexList> meshes = new HashMap<>();
        PoseStack pose = new PoseStack();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = 0; y < piece.cut.height(); y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = piece.at(x, y, z);
                    if (state.isAir() || state.getRenderShape() != RenderShape.MODEL) {
                        continue;
                    }
                    pos.set(x, y, z);
                    BakedModel model = dispatcher.getBlockModel(state);
                    ModelData data = model.getModelData(bakeLevel, pos, state, ModelData.EMPTY);
                    random.setSeed(state.getSeed(pos));
                    for (RenderType type : model.getRenderTypes(state, random, data)) {
                        pose.pushPose();
                        pose.translate(x, y, z);
                        dispatcher.renderBatched(state, pos, bakeLevel, pose, meshes.computeIfAbsent(type,
                                t -> new VertexList()), true, random, data, type);
                        pose.popPose();
                    }
                }
            }
        }
        bakeLevel.set(null, null);
        piece.meshes = meshes;
        piece.vertices = meshes.values().stream().mapToInt(VertexList::size).sum();
        tremor.Tremor.LOGGER.info("wasteland mirage: a piece {} high baked to {} vertices in {} ms", piece.cut.height(),
                piece.vertices, (System.nanoTime() - started) / 1_000_000);
    }

    /** A piece as its block models see it while it is baked: its own blocks round each, the full sky over all. */
    private static final class PieceLevel implements BlockAndTintGetter {
        private ClientLevel level;
        private Piece piece;

        void set(ClientLevel level, Piece piece) {
            this.level = level;
            this.piece = piece;
        }

        @Override
        public int getBrightness(LightLayer layer, BlockPos pos) {
            return layer == LightLayer.SKY ? 15 : 0;
        }

        @Override
        public int getRawBrightness(BlockPos pos, int amount) {
            return Math.max(0, 15 - amount);
        }

        @Override
        public float getShade(Direction direction, boolean shade) {
            return level.getShade(direction, shade);
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return level.getLightEngine();
        }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            // Coloured as where it was cut: the plain's own grass would be the wasteland's.
            return resolver == BiomeColors.GRASS_COLOR_RESOLVER ? piece.cut.grass()
                    : resolver == BiomeColors.FOLIAGE_COLOR_RESOLVER ? piece.cut.foliage() : level.getBlockTint(pos, resolver);
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            BlockState state = piece.at(pos.getX(), pos.getY(), pos.getZ());
            // Leaves hide the faces of leaves behind them, as on the fast setting: a crown is its outside only, which is
            // all that shows from where the piece is seen (half the vertices of a wood's piece).
            return state.is(net.minecraft.tags.BlockTags.LEAVES) ? Blocks.STONE.defaultBlockState() : state;
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return level.getHeight();
        }

        @Override
        public int getMinBuildHeight() {
            return level.getMinBuildHeight();
        }
    }

    /**
     * Passes a piece's vertices on turned as it is shown (upside down about its x, then its quarter turns about the up,
     * about its middle) and moved to where it is from the camera; each face's colour, which holds the shade of the way
     * it faced, given the shade of the way it faces now, so an upturned top is as dark as an underside.
     */
    private static final class Posed implements VertexConsumer {
        private VertexConsumer to;
        private float mx, my, mz, tx, ty, tz;
        private int cos, sin;
        private boolean flipped;
        private final float[] shade = new float[6];
        private float lastX = Float.NaN, lastY, lastZ, factor = 1;

        Posed set(VertexConsumer to, ClientLevel level, Shown sh, Vec3 cam) {
            this.to = to;
            mx = 8;
            my = sh.piece.cut.height() / 2f;
            mz = 8;
            tx = (float) (sh.x + sh.jx - cam.x);
            ty = (float) (sh.y + sh.jy - cam.y);
            tz = (float) (sh.z + sh.jz - cam.z);
            int q = (sh.yaw + sh.jyaw) & 3;
            cos = q == 0 ? 1 : q == 2 ? -1 : 0;
            sin = q == 1 ? 1 : q == 3 ? -1 : 0;
            flipped = sh.flipped;
            for (Direction d : Direction.values()) {
                shade[d.ordinal()] = level.getShade(d, true);
            }
            lastX = Float.NaN;
            return this;
        }

        @Override
        public void vertex(float x, float y, float z, float red, float green, float blue, float alpha, float u, float v,
                           int overlay, int light, float nx, float ny, float nz) {
            float lx = x - mx, ly = flipped ? my - y : y - my, lz = flipped ? mz - z : z - mz;
            float fy = flipped ? -ny : ny, fz = flipped ? -nz : nz;
            float rx = nx * cos - fz * sin, rz = nx * sin + fz * cos;
            if (nx != lastX || ny != lastY || nz != lastZ) {
                lastX = nx;
                lastY = ny;
                lastZ = nz;
                // A plant's crossed quads lie on no face and were shaded as none.
                factor = Math.max(Math.abs(nx), Math.max(Math.abs(ny), Math.abs(nz))) < 0.9 ? 1
                        : shade[Direction.getNearest(rx, fy, rz).ordinal()] / shade[Direction.getNearest(nx, ny, nz).ordinal()];
            }
            if (factor != 1) {
                // The colour comes as floats on 1.20.1: its bytes, scaled as 1.21.1 scales the packed colour.
                int c = scale((int) (red * 255) << 16 | (int) (green * 255) << 8 | (int) (blue * 255), factor);
                red = (c >> 16 & 0xFF) / 255f;
                green = (c >> 8 & 0xFF) / 255f;
                blue = (c & 0xFF) / 255f;
            }
            to.vertex(lx * cos - lz * sin + tx, ly + ty, lx * sin + lz * cos + tz, red, green, blue, alpha, u, v, overlay,
                    light, rx, fy, rz);
        }

        @Override
        public VertexConsumer vertex(double dx, double dy, double dz) {
            float x = (float) dx, y = (float) dy, z = (float) dz;
            float lx = x - mx, ly = flipped ? my - y : y - my, lz = flipped ? mz - z : z - mz;
            to.vertex(lx * cos - lz * sin + tx, ly + ty, lx * sin + lz * cos + tz);
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            to.color(red, green, blue, alpha);
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            to.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            to.overlayCoords(u, v);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            to.uv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float nx, float ny, float nz) {
            float fy = flipped ? -ny : ny, fz = flipped ? -nz : nz;
            to.normal(nx * cos - fz * sin, fy, nx * sin + fz * cos);
            return this;
        }

        @Override
        public void endVertex() {
            to.endVertex();
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
            to.defaultColor(red, green, blue, alpha);
        }

        @Override
        public void unsetDefaultColor() {
            to.unsetDefaultColor();
        }

        private static int scale(int argb, float factor) {
            int r = Math.min(255, Math.round((argb >> 16 & 0xFF) * factor));
            int g = Math.min(255, Math.round((argb >> 8 & 0xFF) * factor));
            int b = Math.min(255, Math.round((argb & 0xFF) * factor));
            return argb & 0xFF000000 | r << 16 | g << 8 | b;
        }
    }
}
