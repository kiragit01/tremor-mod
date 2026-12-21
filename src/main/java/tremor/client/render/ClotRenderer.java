package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import tremor.awakening.ClotMock;
import tremor.awakening.RiftShape;
import tremor.block.LairVeinBlock;
import tremor.block.NodeBlock;
import tremor.block.TremorBlocks;
import tremor.client.ClientTremor;
import tremor.core.behavior.Stage;
import tremor.core.clot.Clot;
import tremor.core.depth.Tumble;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.sound.TremorSounds;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Draws the mock of the nine tremors in one body ({@link Clot}, {@link ClotMock}): each block of its skin is a block of
 * the ground the rift tears out, drawn from the moment and the very place it is dug, lit by its faces as the game lights
 * blocks; under it a lining of the creature's flesh and in the hollow a heart with a ring of torn pieces round it. And the
 * nine hills that run to the rift and over its edge before their part of the body heaves up ({@link #hills}).
 */
public final class ClotRenderer {
    private static final int SKIN = 2300, LINING = 1000, HEART = 9, RING = 34;
    /** The blocks of the ground are taken this far either way along the rift, this many layers of them. */
    private static final int ALONG = 27, LAYERS = 14;

    /** A block's faces: for each {@link Direction} (then those of none) its quads, {x, y, z, u, v} a corner. */
    record Mesh(float[][][] faces, boolean cutout, int tint) {
    }

    private static Clot.Scene scene;
    private static Clot clot;
    private static ClientLevel level;
    private static BlockPos[] from;
    private static BlockState[] was;
    private static List<Mesh>[] looks;
    private static float[] sky, block;
    private static final Map<Long, List<Mesh>> MESHES = new HashMap<>();
    private static List<Mesh>[] flesh;
    private static List<Mesh> heartLit, heartDark, heartCore;
    private static Tumble[] tumbles;
    private static double clock;
    private static int frame, heard;
    private static double[][] hillWays;

    /** Each block a shade of its own, a little: side by side in one plane they would run into one. */
    private static final float[] TONE = new float[256];

    static {
        for (int n = 0; n < TONE.length; n++) {
            TONE[n] = 1 - 0.2f * (float) unit(n, 11);
        }
    }

    private ClotRenderer() {
    }

    /** Seconds since the burst (before it, below 0). */
    private static double time(float partialTick) {
        return (level.getGameTime() - scene.burst() + (double) partialTick) / 20;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Clot.Scene asked = Clot.scene;
        if (mc.level == null || asked == null || level != null && level != mc.level) {
            clot = null;
            scene = null;
            level = null;
            MESHES.clear();
            return;
        }
        if (scene == null || asked.burst() != scene.burst()) {
            scene = asked;
            level = mc.level;
            begin();
        } else if (asked.end() != scene.end()) {
            scene = asked;
            clot.leave();
        }
        if (clot == null) {
            return;
        }
        double t = time(0);
        for (int j = 0; t >= 0 && j < clot.skin; j++) {
            if (clot.state[j] == Clot.GROUND && level.getBlockState(from[j]) != was[j]) {
                clot.dug(j);
            }
        }
        clot.faces(mc.player.getX() - scene.x() - 0.5, mc.player.getZ() - scene.z() - 0.5);
        Vec3 middle = new Vec3(scene.x() + 0.5 + clot.cx, scene.y() + 1 + clot.cy, scene.z() + 0.5 + clot.cz);
        for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class, AABB.ofSize(middle, 120, 90, 120))) {
            Vec3 at = arrow.position(), v = at.subtract(arrow.xo, arrow.yo, arrow.zo).scale(20);
            clot.arrow(arrow.getId(), at.x - scene.x() - 0.5, at.y - scene.y() - 1, at.z - scene.z() - 0.5, v.x, v.y, v.z);
        }
        for (; heard < Clot.LOBES && t > Clot.join(heard) + 0.15; heard++) {
            level.playLocalSound(middle.x, middle.y, middle.z, (heard % 3 == 0 ? TremorSounds.RAGE : TremorSounds.CRACK).get(),
                    SoundSource.HOSTILE, 4, 0.5f + 0.03f * heard, false);
            level.playLocalSound(middle.x, middle.y, middle.z, TremorSounds.RUMBLE.get(), SoundSource.HOSTILE, 4, 0.5f, false);
        }
        if (clot.gone()) {
            Clot.scene = null;
        }
    }

    /** Takes the blocks the rift will dig round the node, the upper ones first, and lays out the hills' ways. */
    @SuppressWarnings("unchecked")
    private static void begin() {
        clot = new Clot(SKIN, LINING, scene.yaw(), scene.seed());
        heard = 0;
        RiftShape rift = ClotMock.rift(scene);
        double a = Math.toRadians(scene.yaw()), ux = -Math.sin(a), uz = Math.cos(a);
        SplittableRandom random = new SplittableRandom(scene.seed() + 5);
        record Found(BlockPos at, BlockState state, double order) {
        }
        List<Found> found = new ArrayList<>();
        for (int dx = -ALONG - 9; dx <= ALONG + 9; dx++) {
            for (int dz = -ALONG - 9; dz <= ALONG + 9; dz++) {
                int deep = rift.depthAt(dx, dz);
                if (deep <= 0 || Math.abs(dx * ux + dz * uz) > ALONG || dx == 0 && dz == 0) {
                    continue;
                }
                int x = scene.x() + dx, z = scene.z() + dz, top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                for (int k = 0; k < Math.min(LAYERS, deep - 1); k++) {
                    BlockPos at = new BlockPos(x, top - k, z);
                    BlockState state = level.getBlockState(at);
                    if (state.isCollisionShapeFullBlock(level, at) && !state.hasBlockEntity()) {
                        found.add(new Found(at, state, k + 9 * random.nextDouble()));
                    }
                }
            }
        }
        found.sort(java.util.Comparator.comparingDouble(Found::order));
        List<Found> taken = new ArrayList<>(found.subList(0, Math.min(SKIN, found.size())));
        // Which place on the body each comes to lie at has nothing to do with where it lay.
        java.util.Collections.shuffle(taken, new java.util.Random(scene.seed()));
        from = new BlockPos[SKIN];
        was = new BlockState[SKIN];
        looks = new List[clot.count];
        sky = new float[clot.count];
        block = new float[clot.count];
        flesh = new List[]{meshes(vein(0)), meshes(TremorBlocks.LAIR_GRIP.get().defaultBlockState()),
                meshes(TremorBlocks.OILED_STONE.get().defaultBlockState()), meshes(vein(2))};
        for (int j = 0; j < clot.count; j++) {
            sky[j] = 15;
            if (j >= SKIN) {
                double pick = random.nextDouble();
                looks[j] = flesh[pick < 0.42 ? 0 : pick < 0.72 ? 1 : pick < 0.92 ? 2 : 3];
                continue;
            }
            Found it = taken.isEmpty() ? new Found(new BlockPos(scene.x(), scene.y() - 4, scene.z()), Blocks.STONE.defaultBlockState(), 0)
                    : taken.get(j % taken.size());
            from[j] = it.at;
            was[j] = it.state;
            looks[j] = meshes(it.state, it.at);
            clot.ground(j, it.at.getX() - scene.x(), it.at.getY() - scene.y() - 0.5, it.at.getZ() - scene.z());
        }
        heartCore = meshes(TremorBlocks.NODE.get().defaultBlockState().setValue(NodeBlock.FILL, 4));
        heartLit = meshes(vein(1));
        heartDark = meshes(TremorBlocks.LAIR_GRIP.get().defaultBlockState());
        tumbles = new Tumble[HEART + RING];
        for (int n = 0; n < tumbles.length; n++) {
            tumbles[n] = new Tumble(n * 13 + 401, n < HEART ? 0.05 : 0.3, n < HEART ? 0.5 : 2.6);
        }
        clock = Double.NaN;
        hillWays = new double[Clot.LOBES][];
        double turn = random.nextDouble() * 360;
        for (int i = 0; i < Clot.LOBES; i++) {
            // From all round, none along the rift itself: {where it comes from, where it goes over, its bend}.
            double way = Math.toRadians(turn + i * 137.5 + 18 * (random.nextDouble() - 0.5));
            double across = Math.cos(way), along = Math.sin(way) * 0.8;
            across = Math.copySign(Math.max(0.45, Math.abs(across)), across);
            double far = 34 + 14 * random.nextDouble();
            hillWays[i] = new double[]{(across * uz + along * ux) * far, (-across * ux + along * uz) * far,
                    along * 9 * ux + Math.copySign(5, across) * uz, along * 9 * uz - Math.copySign(5, across) * ux,
                    5 * (random.nextDouble() - 0.5), 2.3 + 1.1 * random.nextDouble(), 0.55 + 0.3 * random.nextDouble()};
        }
    }

    private static BlockState vein(int pulse) {
        return TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(LairVeinBlock.PULSE, pulse);
    }

    /** The hills of the nine now: each comes up out of the ground, runs to the rift and sinks over its edge. */
    static List<ClientTremor.RenderState> hills(ClientLevel in, float partialTick) {
        if (clot == null || in != level) {
            return List.of();
        }
        double t = time(partialTick);
        List<ClientTremor.RenderState> states = new ArrayList<>();
        for (int i = 0; i < Clot.LOBES; i++) {
            double[] w = hillWays[i];
            double ends = Clot.join(i) + 0.1, takes = 4.1, s = (t - ends + takes) / takes;
            if (s <= 0 || s >= 1.12) {
                continue;
            }
            // It gathers way: slow out of the ground, then faster and faster to the edge.
            double k = Math.pow(Math.min(1.1, s), 1.7), k2 = Math.pow(Math.min(1.1, s + 0.01), 1.7);
            double[] p = way(w, k, s), q = way(w, k2, s + 0.01);
            double l = Math.max(1e-6, Math.hypot(q[0] - p[0], q[1] - p[1]));
            double high = w[5] * Clot.smooth(s / 0.25) * (1 - Clot.smooth((s - 0.96) / 0.14))
                    * (1 + 0.12 * Math.sin(t * 9 + i));
            double x = scene.x() + 0.5 + p[0], z = scene.z() + 0.5 + p[1];
            states.add(new ClientTremor.RenderState(new BumpFrame(new tremor.core.math.Vec3(x, ground(x, z), z),
                    new tremor.core.math.Vec3(0, 1, 0), new tremor.core.math.Vec3((q[0] - p[0]) / l, 0, (q[1] - p[1]) / l)),
                    new BumpParams(high, 1.7, 2.9, 2.3, 4, 3, 0.3, 0.06), w[5], t + 60, Integer.MIN_VALUE + 0x7000000 + i,
                    Stage.HUNTING, Double.NaN, null));
        }
        // The ground swells up round it where it stands, and breathes with it.
        double swell = clot.up() * (2.5 + 0.35 * Math.sin(t * 1.75));
        if (swell > 0.02) {
            double yaw = Math.toRadians(scene.yaw());
            states.add(new ClientTremor.RenderState(new BumpFrame(new tremor.core.math.Vec3(scene.x() + 0.5, scene.y() + 1, scene.z() + 0.5),
                    new tremor.core.math.Vec3(0, 1, 0), new tremor.core.math.Vec3(-Math.sin(yaw), 0, Math.cos(yaw))),
                    new BumpParams(swell, 9, 9, 6.5, 0, 1, 0, 0.12), 2.5, t + 60, Integer.MIN_VALUE + 0x7000100, Stage.HUNTING,
                    Double.NaN, null));
        }
        return states;
    }

    private static double[] way(double[] w, double k, double s) {
        double side = w[4] * Math.sin(Math.PI * k) + 1.1 * Math.sin(s * 7 + w[4]) * (1 - k);
        double x = w[0] + (w[2] - w[0]) * k, z = w[1] + (w[3] - w[1]) * k, l = Math.hypot(w[0], w[1]);
        return new double[]{x - w[1] / l * side, z + w[0] / l * side};
    }

    /** The top of the ground eased between columns, the rift's open ones left out. */
    private static double ground(double x, double z) {
        double sum = 0, weight = 0;
        int x0 = (int) Math.floor(x - 0.5), z0 = (int) Math.floor(z - 0.5);
        for (int i = 0; i < 4; i++) {
            int bx = x0 + (i & 1), bz = z0 + (i >> 1);
            double wgt = (1 - Math.abs(x - 0.5 - bx)) * (1 - Math.abs(z - 0.5 - bz)) + 1e-4;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            if (top > scene.y() - 4) {
                sum += wgt * top;
                weight += wgt;
            }
        }
        return weight > 0 ? sum / weight : scene.y() + 1;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || clot == null
                || level != Minecraft.getInstance().level) {
            return;
        }
        double t = time(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        clot.advance(t, (x, z) -> {
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, scene.x() + (int) Math.floor(x + 0.5),
                    scene.z() + (int) Math.floor(z + 0.5));
            return top < scene.y() - 4 ? Double.NaN : top - scene.y() - 1;
        });
        double dt = Double.isNaN(clock) ? 0 : Math.max(0, Math.min(0.1, t - clock));
        clock = t;
        frame++;
        if (t < 0) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        double ox = scene.x() + 0.5 - cam.x, oy = scene.y() + 1 - cam.y, oz = scene.z() + 0.5 - cam.z;
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer solid = buffers.getBuffer(RenderType.solid()), cutout = buffers.getBuffer(RenderType.cutoutMipped());
        double beat = clot.beat(), up = clot.up();
        double[] m = new double[9];
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int j = 0; j < clot.count; j++) {
            if (clot.state[j] == Clot.GROUND || clot.state[j] == Clot.DOWN) {
                continue;
            }
            light(j, at, dt);
            matrix(clot.qw[j], clot.qx[j], clot.qy[j], clot.qz[j], m);
            // The faces turned to the heart take its light, the lining's most.
            double glow = (j < clot.skin ? 5 : 11) * (0.35 + 0.65 * beat) * up;
            cube(solid, cutout, looks[j], ox + clot.x[j], oy + clot.y[j], oz + clot.z[j], clot.size[j], m, clot.open[j] * TONE[j & 255],
                    sky[j], block[j], glow, clot.cx - clot.x[j], clot.cy - clot.y[j], clot.cz - clot.z[j]);
        }
        if (up > 0.05) {
            heart(solid, cutout, ox + clot.cx, oy + clot.cy, oz + clot.cz, t, dt, beat, Clot.smooth(up * 1.6 - 0.3));
        }
        buffers.endBatch(RenderType.solid());
        buffers.endBatch(RenderType.cutoutMipped());
    }

    /** The heart: lumps of flesh pressed into one another that swell with each beat, and the ring of torn pieces round it. */
    private static void heart(VertexConsumer solid, VertexConsumer cutout, double x, double y, double z, double t, double dt,
                              double beat, double grown) {
        double[] m = new double[9];
        for (int n = 0; n < HEART + RING; n++) {
            tumbles[n].advance(t, dt * (n < HEART ? 1 : 1 + 1.5 * beat));
            double[][] r = tumbles[n].matrix();
            for (int i = 0; i < 9; i++) {
                m[i] = r[i / 3][i % 3];
            }
            if (n < HEART) {
                double h = n == 0 ? 0 : 1 - 2 * (n - 0.5) / (HEART - 1), a = n * 2.39996, q = Math.sqrt(1 - h * h);
                double out = n == 0 ? 0 : (0.78 + 0.24 * unit(n, 1)) * (1 + 0.28 * beat) * grown;
                double size = (n == 0 ? 1.65 : 0.9 + 0.4 * unit(n, 2)) * (1 + (n == 0 ? 0.16 : 0.1) * beat) * grown;
                cube(solid, cutout, n == 0 || n % 4 == 1 ? heartCore : n % 4 == 2 ? heartDark : heartLit, x + out * q * Math.cos(a), y + out * h,
                        z + out * q * Math.sin(a), size, m, 0.75 + 0.25 * beat, 15, 15, 0, 0, 1, 0);
                continue;
            }
            // The ring: each piece on a way of its own, all of them nearly in one plane that itself leans and turns.
            double k = unit(n, 3), radius = 2.35 + 1.2 * k + 0.12 * beat, a = 2 * Math.PI * unit(n, 4) + t * (1.25 - 0.55 * k);
            double lift = 0.28 * (unit(n, 5) - 0.5) + 0.1 * Math.sin(t * 1.7 + n), lean = 0.45 + 0.12 * Math.sin(t * 0.4), turn = t * 0.23;
            double px = radius * Math.cos(a), py = lift + radius * Math.sin(a) * Math.sin(lean), pz = radius * Math.sin(a) * Math.cos(lean);
            double qx = px * Math.cos(turn) - pz * Math.sin(turn), qz = px * Math.sin(turn) + pz * Math.cos(turn);
            int look = (int) (unit(n, 6) * SKIN);
            cube(solid, cutout, unit(n, 7) < 0.3 ? heartDark : looks[look], x + qx * grown, y + py * grown, z + qz * grown,
                    (0.26 + 0.3 * unit(n, 8)) * grown, m, 0.7, 5, 5, 13 * (0.4 + 0.6 * beat), -qx, -py, -qz);
        }
    }

    private static double unit(int n, int salt) {
        return tremor.core.depth.DepthLook.unit(n, salt, 0, 66);
    }

    /** The light of the open air at a piece, eased toward what it is there: asked for a part of the pieces each frame. */
    private static void light(int j, BlockPos.MutableBlockPos at, double dt) {
        if ((j + frame) % 5 != 0) {
            return;
        }
        at.set(Math.floor(scene.x() + 0.5 + clot.x[j]), Math.floor(scene.y() + 1.6 + clot.y[j]), Math.floor(scene.z() + 0.5 + clot.z[j]));
        if (level.getBlockState(at).isSolidRender(level, at)) {
            return;
        }
        int l = LevelRenderer.getLightColor(level, at);
        float k = (float) Math.min(1, 5 * dt * 6);
        block[j] += ((l >> 4 & 15) - block[j]) * k;
        sky[j] += ((l >> 20 & 15) - sky[j]) * k;
    }

    /** The turning (w, x, y, z) by columns: where a block's own x, y and z axes point. */
    static void matrix(double w, double x, double y, double z, double[] m) {
        m[0] = 1 - 2 * (y * y + z * z);
        m[1] = 2 * (x * y - w * z);
        m[2] = 2 * (x * z + w * y);
        m[3] = 2 * (x * y + w * z);
        m[4] = 1 - 2 * (x * x + z * z);
        m[5] = 2 * (y * z - w * x);
        m[6] = 2 * (x * z - w * y);
        m[7] = 2 * (y * z + w * x);
        m[8] = 1 - 2 * (x * x + y * y);
    }

    /**
     * A block, its middle at (x, y, z) from the camera, turned by {@code m}: its faces toward the camera, each shaded by
     * the way it looks as the game shades a block's sides (the same on one lying square, so nothing changes as it leaves
     * the ground), darkened to {@code open}; {@code glow} (a block light level) on the faces turned to (hx, hy, hz).
     */
    static void cube(VertexConsumer solid, VertexConsumer cutout, List<Mesh> looks, double x, double y, double z,
                     double size, double[] m, double open, double sky, double block, double glow, double hx, double hy,
                     double hz) {
        cube(solid, cutout, looks, x, y, z, size, m, open, sky, block, glow, hx, hy, hz, 1, 1);
    }

    /**
     * The same, the shading of its sides {@code contrast} times as deep as the game's (less in a place full of light), and
     * all but the red of its colour dimmed to {@code pale} (1: its own colour; less: flushed with blood).
     */
    static void cube(VertexConsumer solid, VertexConsumer cutout, List<Mesh> looks, double x, double y, double z,
                             double size, double[] m, double open, double sky, double block, double glow, double hx, double hy,
                             double hz, double contrast, double pale) {
        double far = Math.max(1e-6, Math.sqrt(hx * hx + hy * hy + hz * hz));
        for (int f = 0; f < 7; f++) {
            double nx = 0, ny = 1, nz = 0;
            if (f < 6) {
                Direction d = Direction.from3DDataValue(f);
                nx = m[0] * d.getStepX() + m[1] * d.getStepY() + m[2] * d.getStepZ();
                ny = m[3] * d.getStepX() + m[4] * d.getStepY() + m[5] * d.getStepZ();
                nz = m[6] * d.getStepX() + m[7] * d.getStepY() + m[8] * d.getStepZ();
                if ((x + nx * size / 2) * nx + (y + ny * size / 2) * ny + (z + nz * size / 2) * nz >= 0) {
                    continue;
                }
            }
            double shade = 1 - (1 - Math.min(1, nx * nx * 0.6 + ny * ny * (3 + ny) / 4 + nz * nz * 0.8)) * contrast;
            double facing = (nx * hx + ny * hy + nz * hz) / far, own = Math.max(block, facing > 0 ? glow * facing : 0);
            // Lit by the heart it is no longer in the dark of the body.
            double dim = shade * Math.min(1, open + (facing > 0 ? 0.05 * glow * facing : 0));
            int light = (int) Math.round(own * 16) | (int) Math.round(sky * 16 * Math.min(1, 0.6 + 0.4 * open)) << 16;
            for (Mesh mesh : looks) {
                VertexConsumer out = mesh.cutout ? cutout : solid;
                for (float[] q : mesh.faces[f]) {
                    int tint = q[20] > 0 ? mesh.tint : 0xffffff;
                    int colour = 0xff000000 | (int) ((tint >> 16 & 255) * dim) << 16 | (int) ((tint >> 8 & 255) * dim * pale) << 8
                            | (int) ((tint & 255) * dim * pale);
                    for (int c = 0; c < 20; c += 5) {
                        double a = (q[c] - 0.5) * size, b = (q[c + 1] - 0.5) * size, e = (q[c + 2] - 0.5) * size;
                        out.addVertex((float) (x + m[0] * a + m[1] * b + m[2] * e), (float) (y + m[3] * a + m[4] * b + m[5] * e),
                                (float) (z + m[6] * a + m[7] * b + m[8] * e), colour, q[c + 3], q[c + 4],
                                OverlayTexture.NO_OVERLAY, light, (float) nx, (float) ny, (float) nz);
                    }
                }
            }
        }
    }

    private static List<Mesh> meshes(BlockState state) {
        return meshes(state, new BlockPos(scene.x(), scene.y(), scene.z()));
    }

    private static List<Mesh> meshes(BlockState state, BlockPos at) {
        return meshes(level, MESHES, state, at);
    }

    /** The quads of a block as it looks at {@code at} (its biome's colour), a mesh for each layer it is drawn in. */
    static List<Mesh> meshes(ClientLevel level, Map<Long, List<Mesh>> kept, BlockState state, BlockPos at) {
        Minecraft mc = Minecraft.getInstance();
        int tint = mc.getBlockColors().getColor(state, level, at, 0) & 0xffffff;
        return kept.computeIfAbsent((long) net.minecraft.world.level.block.Block.getId(state) << 32 | tint, k -> {
            var model = mc.getBlockRenderer().getBlockModel(state);
            RandomSource random = RandomSource.create(42);
            List<Mesh> made = new ArrayList<>();
            for (RenderType type : model.getRenderTypes(state, random, ModelData.EMPTY)) {
                float[][][] faces = new float[7][][];
                for (int f = 0; f < 7; f++) {
                    random.setSeed(42);
                    List<BakedQuad> quads = model.getQuads(state, f < 6 ? Direction.from3DDataValue(f) : null, random,
                            ModelData.EMPTY, type);
                    faces[f] = new float[quads.size()][21];
                    for (int n = 0; n < quads.size(); n++) {
                        int[] v = quads.get(n).getVertices();
                        for (int c = 0; c < 4; c++) {
                            int o = c * v.length / 4;
                            for (int i = 0; i < 3; i++) {
                                faces[f][n][c * 5 + i] = Float.intBitsToFloat(v[o + i]);
                            }
                            faces[f][n][c * 5 + 3] = Float.intBitsToFloat(v[o + 4]);
                            faces[f][n][c * 5 + 4] = Float.intBitsToFloat(v[o + 5]);
                        }
                        faces[f][n][20] = quads.get(n).isTinted() ? 1 : 0;
                    }
                }
                made.add(new Mesh(faces, type != RenderType.solid(), tint));
            }
            return made;
        });
    }
}
