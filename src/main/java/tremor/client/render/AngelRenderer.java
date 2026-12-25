package tremor.client.render;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.burst.Angel;
import tremor.core.burst.NineWaves;
import tremor.core.burst.Rings;
import tremor.core.depth.DepthLook;
import tremor.core.depth.Tumble;
import tremor.sound.TremorSounds;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws the big creature as it comes down out of the sky to the player at the end of a node's burst ({@link BurstRenderer}
 * says where it is): its rings of gilded and pale blocks set with eyes ({@link Rings}), and high over them its body
 * ({@link Angel}), a pale clot that reddens inward to raw flesh in a torn pale shell, with a red heart, every one a whole
 * block. The wave of each beat turns the blocks it runs through to colour as it passes, in a pattern of six leaves.
 */
final class AngelRenderer {
    private static final Block[] PALE = {Blocks.CALCITE, Blocks.SMOOTH_QUARTZ, Blocks.QUARTZ_BRICKS, Blocks.BONE_BLOCK, Blocks.CHISELED_QUARTZ_BLOCK},
            BLUSH = {Blocks.CHERRY_PLANKS, Blocks.PINK_CONCRETE_POWDER, Blocks.PINK_TERRACOTTA, Blocks.CHERRY_PLANKS},
            FADED = {Blocks.CALCITE, Blocks.CHERRY_PLANKS, Blocks.BONE_BLOCK, Blocks.SMOOTH_QUARTZ},
            SIDE = {Blocks.CHISELED_QUARTZ_BLOCK, Blocks.QUARTZ_PILLAR, Blocks.SMOOTH_QUARTZ},
            COLOUR = {Blocks.PINK_GLAZED_TERRACOTTA, Blocks.LIGHT_BLUE_GLAZED_TERRACOTTA, Blocks.YELLOW_GLAZED_TERRACOTTA,
                    Blocks.MAGENTA_GLAZED_TERRACOTTA, Blocks.LIME_GLAZED_TERRACOTTA, Blocks.ORANGE_GLAZED_TERRACOTTA};
    private static final int PETALS = 10;
    /** Of the clot's layers from its kernel out, this share is raw flesh. */
    private static final double[] RAW = {1, 0.85, 0.3, 0, 0};
    /** Its sides are shaded this deep of the game's own: the light there comes from everywhere. */
    private static final double SOFT = 0.62, BRIGHT = 0.4;
    /** No block of its rings comes nearer to the camera than this. */
    private static final double HEAD = 0.9;
    /** Its colours fade into the light this far off (blocks), of the light's colour; its rings' as its body's do. */
    private static final float PALE_NEAR = 60, PALE_FAR = 1300, RINGS_PALE = 0.26f;
    private static final float[] PALE_TO = {1, 0.99f, 0.945f};
    /** As it was shown to the owner. */
    private static final int SEED = 7;

    /**
     * Where its body's middle is in the world, and the point its rings come to; whether it is seen now, how far its eyes have
     * found the player. What is farther off than can be drawn is drawn nearer and as much smaller: {@code nearer}, a share,
     * of the body, of the rings.
     */
    double x, y, z, toX, toY, toZ, found, nearer = 1, ringsNearer = 1, size = 1;
    boolean seen;
    final Rings rings = new Rings(SEED);

    private final Map<Long, List<LooseCubes.Mesh>> meshes = new HashMap<>();
    private final Angel angel = new Angel(SEED);
    private final ClientLevel level;
    private final BlockPos at;
    private final List<LooseCubes.Mesh>[] looks, colours, quartz;
    private final List<LooseCubes.Mesh> white, gold, black, heart, flesh, vein;
    private final Tumble[] tumbles = new Tumble[1 + PETALS];
    private double clock = Double.NaN;
    private int beats;

    @SuppressWarnings("unchecked")
    AngelRenderer(ClientLevel level, BlockPos at) {
        this.level = level;
        this.at = at;
        white = mesh(Blocks.SMOOTH_QUARTZ.defaultBlockState());
        gold = mesh(Blocks.GOLD_BLOCK.defaultBlockState());
        black = mesh(Blocks.BLACK_CONCRETE.defaultBlockState());
        BlockState raw = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
        heart = mesh(raw.setValue(LairVeinBlock.PULSE, 1));
        vein = mesh(raw);
        flesh = mesh(TremorBlocks.LAIR_GRIP.get().defaultBlockState());
        looks = new List[angel.count];
        for (int j = 0; j < angel.count; j++) {
            int row = angel.row[j];
            boolean clot = angel.part[j] == Angel.CLOT;
            if (clot && unit(j, 2) < RAW[row]) {
                looks[j] = unit(j, 1) < 0.5 ? vein : unit(j, 1) < 0.8 ? flesh : heart;
                continue;
            }
            Block[] of = !clot || row == Angel.LAYERS ? PALE : row == Angel.LAYERS - 1 ? FADED : BLUSH;
            looks[j] = mesh(of[(int) (unit(j, 1) * of.length)].defaultBlockState());
        }
        quartz = all(SIDE);
        colours = all(COLOUR);
        for (int n = 0; n < tumbles.length; n++) {
            tumbles[n] = new Tumble(n * 17 + 71, 0.1, n == 0 ? 0.7 : 1.4);
        }
    }

    private List<LooseCubes.Mesh>[] all(Block[] blocks) {
        @SuppressWarnings("unchecked") List<LooseCubes.Mesh>[] made = new List[blocks.length];
        for (int i = 0; i < blocks.length; i++) {
            made[i] = mesh(blocks[i].defaultBlockState());
        }
        return made;
    }

    private List<LooseCubes.Mesh> mesh(BlockState state) {
        return LooseCubes.meshes(level, meshes, state, at);
    }

    private static double unit(int n, int salt) {
        return DepthLook.unit(n, salt, 0, 97);
    }

    /** Its heart is heard while it is seen; {@code t}: seconds since its body began to come together. */
    void tick(double t) {
        int beat = (int) Math.floor(t / Angel.BEAT);
        if (seen && t > 0 && beat != beats) {
            beats = beat;
            level.playLocalSound(x + angel.hx - angel.cx, y + angel.hy - angel.cy, z + angel.hz - angel.cz, TremorSounds.LAIR_HEART_BEAT.get(),
                    SoundSource.HOSTILE, 5, 0.6f, false);
        }
    }

    void render(Vec3 cam, double t) {
        angel.advance(t);
        double dt = Double.isNaN(clock) ? 0 : Math.max(0, Math.min(0.1, t - clock));
        clock = t;
        if (!seen) {
            return;
        }
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer solid = buffers.getBuffer(RenderType.solid()), cutout = buffers.getBuffer(RenderType.cutoutMipped());
        double[] m = new double[9];
        double stroke = Angel.stroke(t);
        for (int j = 0; j < angel.count; j++) {
            if (!angel.here[j] || angel.shown[j] < 0.02) {
                continue;
            }
            double dx = angel.x[j] - angel.hx, dy = angel.y[j] - angel.hy, dz = angel.z[j] - angel.hz, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            LooseCubes.matrix(angel.qw[j], angel.qx[j], angel.qy[j], angel.qz[j], m);
            int hue = t > 0 ? hue(j, t, d, dx, dy, dz) : -1;
            double flush = angel.part[j] == Angel.CLOT ? (0.5 + 0.35 * stroke) * (1 - NineWaves.smooth((d - 2.6) / 5.4)) : 0;
            LooseCubes.cube(solid, cutout, hue >= 0 ? colours[hue] : looks[j], (x + angel.x[j] - angel.cx - cam.x) * nearer,
                    (y + angel.y[j] - angel.cy - cam.y) * nearer, (z + angel.z[j] - angel.cz - cam.z) * nearer, angel.shown[j] * nearer * size, m,
                    15, 15, SOFT, 1 - flush);
        }
        heart(solid, cutout, (x - angel.cx + angel.hx - cam.x) * nearer, (y - angel.cy + angel.hy - cam.y) * nearer,
                (z - angel.cz + angel.hz - cam.z) * nearer, t, dt, stroke, NineWaves.smooth(t / 1.6) * nearer * size);
        float near = RenderSystem.getShaderFogStart(), far = RenderSystem.getShaderFogEnd();
        float[] colour = RenderSystem.getShaderFogColor().clone();
        FogShape shape = RenderSystem.getShaderFogShape();
        RenderSystem.setShaderFogColor(PALE_TO[0], PALE_TO[1], PALE_TO[2]);
        RenderSystem.setShaderFogShape(FogShape.SPHERE);
        for (int n = 0; n < 2; n++) {
            float k = (float) (n == 0 ? nearer : RINGS_PALE * ringsNearer);
            RenderSystem.setShaderFogStart(PALE_NEAR * k);
            RenderSystem.setShaderFogEnd(PALE_FAR * k);
            if (n == 1) {
                rings(buffers.getBuffer(RenderType.solid()), buffers.getBuffer(RenderType.cutoutMipped()), cam, t);
            }
            buffers.endBatch(RenderType.solid());
            buffers.endBatch(RenderType.cutoutMipped());
        }
        RenderSystem.setShaderFogStart(near);
        RenderSystem.setShaderFogEnd(far);
        RenderSystem.setShaderFogColor(colour[0], colour[1], colour[2], colour[3]);
        RenderSystem.setShaderFogShape(shape);
    }

    /** The rings it lets down to the player. */
    private void rings(VertexConsumer solid, VertexConsumer cutout, Vec3 cam, double t) {
        Rings r = rings;
        for (int j = 0; j < r.count; j++) {
            double wx = toX + r.x[j], wy = toY + r.y[j], wz = toZ + r.z[j], big = r.size[j] * size, k = ringsNearer;
            if (r.y[j] < 40) { // whatever would reach into the ground, a hill or a tree is that much smaller
                double top = -999;
                for (int c = 0; c < 4; c++) {
                    top = Math.max(top, level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(wx + (c & 1) - 0.5), (int) Math.floor(wz + (c >> 1) - 0.5)));
                }
                big = Math.min(big, (wy - top - 0.02) / 0.87);
            }
            double px = (wx - cam.x) * k, py = (wy - cam.y) * k, pz = (wz - cam.z) * k;
            // Nor does any of it come over the viewer's head.
            big = Math.min(big * k, (Math.sqrt(px * px + py * py + pz * pz) - HEAD) / 0.87);
            if (big < 0.02) {
                continue;
            }
            int hue = r.eye[j] ? -1 : hue(j, t, 5 + 6 * r.ring[j], r.turned[j][0], r.turned[j][3], r.turned[j][6]);
            List<LooseCubes.Mesh> look = r.eye[j] ? white : hue >= 0 ? colours[hue] : r.row[j] == 0 ? gold : quartz[j % quartz.length];
            double[] m = r.turned[j];
            LooseCubes.cube(solid, cutout, look, px, py, pz, big, m, 15, 15, r.eye[j] ? BRIGHT / 2 : BRIGHT, 1);
            for (int n = 0; r.eye[j] && n < 3; n++) { // raw red, gold in it, the pupil, each a little farther out; it narrows on whom it finds
                double across = big * (n == 0 ? 0.68 : n == 1 ? 0.48 : 0.32 - 0.1 * found), out = big * (0.53 + 0.025 * n) - across / 2;
                LooseCubes.cube(solid, cutout, n == 0 ? heart : n == 1 ? gold : black, px + m[2] * out, py + m[5] * out, pz + m[8] * out, across, m,
                        15, 15, BRIGHT, 1);
            }
        }
    }

    private static double sq(double a) {
        return a * a;
    }

    /** How much of what is within {@code wide} (a tangent) of the middle of the sky its rings hide from the player's eyes, 0 to 1. */
    double covers(double wide) {
        if (!seen) {
            return 0;
        }
        double all = 0;
        for (int j = 0; j < rings.count; j++) {
            if (rings.y[j] > 0 && sq(rings.x[j]) + sq(rings.z[j]) < sq(wide * rings.y[j])) {
                all += sq(rings.size[j] / rings.y[j]);
            }
        }
        return Math.min(1, all / (Math.PI * wide * wide));
    }

    /** The colour the last wave turned the block to, or -1 once it has gone back, each in its own moment. */
    private static int hue(int j, double t, double d, double dx, double dy, double dz) {
        double since = (t - d / Angel.WAVE) / Angel.BEAT;
        int beat = (int) Math.floor(since);
        double s = (since - beat) * Angel.BEAT, lasts = 0.34 + 0.3 * unit(j, 3);
        if (beat < 0 || s > lasts) {
            return -1;
        }
        double leaf = Math.atan2(dy, Math.hypot(dx, dz) * Math.signum(dx + 1e-6)) * 3 / Math.PI + 0.4 * d;
        return Math.floorMod(beat * 3 + (int) Math.floor(leaf + 0.5), COLOUR.length);
    }

    /** The heart: a block of it, and round it smaller ones that every stroke throws open and draws in again. */
    private void heart(VertexConsumer solid, VertexConsumer cutout, double px, double py, double pz, double t, double dt, double stroke, double grown) {
        double[] m = new double[9];
        for (int n = 0; n <= PETALS; n++) {
            tumbles[n].advance(t, dt * (1 + 2 * stroke));
            double[][] r = tumbles[n].matrix();
            for (int i = 0; i < 9; i++) {
                m[i] = r[i / 3][i % 3];
            }
            if (n == 0) {
                LooseCubes.cube(solid, cutout, heart, px, py, pz, (1.45 + 0.15 * stroke) * grown, m, 15, 15, SOFT, 1);
                continue;
            }
            double h = 1 - 2 * (n - 0.5) / PETALS, a = n * 2.39996 + 0.5 * t, q = Math.sqrt(1 - h * h), out = (1.78 + 0.13 * stroke) * grown;
            LooseCubes.cube(solid, cutout, n % 3 == 0 ? vein : n % 3 == 1 ? heart : flesh, px + out * q * Math.cos(a), py + out * h,
                    pz + out * q * Math.sin(a), 0.42 * grown, m, 15, 15, SOFT, 1);
        }
    }
}
