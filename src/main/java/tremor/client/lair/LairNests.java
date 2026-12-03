package tremor.client.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4fStack;
import tremor.Tremor;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.lair.LairShape;
import tremor.core.lair.MainNest;
import tremor.core.shape.NestStrand;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.VineTendrils;
import tremor.core.shape.WebTexels;

/**
 * Draws the main nests of the lairs' caves ({@link MainNest}; the owner, 2026-12-03: «свой органически живой
 * визуал, от которого будет отходить лоза»): in the middle of each cave on the way a clump of the creature's flesh,
 * real blocks of it in free poses, tilted, sunk into the floor, each keeping a cube's shape, breathing slowly, a wave
 * of it running through the clump; its strands, the lair's own vine, curled round it on the floor in hard pixels as
 * the web is drawn ({@link NestStrand#curls}), lit by the cave's own light. Three looks to choose from
 * ({@code probe nest-a|nest-b|nest-c}). Render thread.
 */
public final class LairNests {
    private static final ResourceLocation FLESH = ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/lair_vein");
    /** Its lumps are drawn this far from the camera at most (blocks), its strands this far, their dark texels this far. */
    private static final double FAR = 64, STRANDS_FAR = 40, RIM_FAR = 20;
    /** A breath: so many ticks, and its wave through the clump runs over this share of it from its middle out. */
    private static final double BREATH = 96, WAVE = 0.35;
    /** How far a lump rises and swells with a breath (blocks; share of its size), and how far it rocks (radians). */
    private static final double RISE = 0.035, SWELL = 0.035, ROCK = 0.05;
    /** A strand's texels lie this far off their face (blocks), more far off; its dark texels keep this much colour. */
    private static final float LIFT = 0.0045f, LIFT_DISTANCE = 16, RIM = 0.55f;
    /** The look of the clumps, {@code probe nest-a|b|c}: a heap, a pod, a crown (the lead's pick for now; the owner chooses). */
    static int look = 2;
    private static final String[] LOOKS = {"a heap of lumps", "a pod on its roots", "a crown round a lit core"};

    /** One lump: its middle from the nest's (x, up from the floor, z), its size, yaw, lean, own turn, look, its breath's lag. */
    record Lump(double x, double y, double z, double size, float yaw, float tilt, float spin, int look, double lag) {
    }

    /** A main nest as this client keeps it: where, its lumps, its curls' faces (and their rectangles, worked out once). */
    static final class Nest {
        final int cave;
        final int[] at;
        final long seed;
        final List<Lump> lumps;
        final List<VineTendrils.Face> curls;
        final int[][] bright, dark;

        Nest(LairShape shape, long lairSeed, int cave, int look) {
            this.cave = cave;
            at = MainNest.at(shape, cave);
            seed = MainNest.seed(lairSeed, cave);
            lumps = lumps(seed, look);
            curls = NestStrand.curls(shape::air, at, seed);
            bright = new int[curls.size()][];
            dark = new int[curls.size()][];
            for (int f = 0; f < curls.size(); f++) {
                bright[f] = rects(curls.get(f), true);
                dark[f] = rects(curls.get(f), false);
            }
        }
    }

    private static final Map<WorldLairClient.Known, Nest[]> NESTS = new WeakHashMap<>();
    private static final int[] ROWS = new int[16];
    private static final float[] shade = new float[6];
    private static BlockState flesh, dim, lit, dark;
    private static long logNanos, logMost, logFrames, logQuads;

    private LairNests() {
    }

    /** The dev switch: {@code a}, {@code b} or {@code c}. */
    public static String dev(String what) {
        look = switch (what) {
            case "a" -> 0;
            case "b" -> 1;
            case "c" -> 2;
            default -> throw new IllegalArgumentException("nest-a|nest-b|nest-c");
        };
        NESTS.clear();
        return "probe: the main nests as " + LOOKS[look];
    }

    /** The main nests of {@code known}, one a cave but the heart's (null there), worked out once. */
    static Nest[] nests(WorldLairClient.Known known) {
        return NESTS.computeIfAbsent(known, k -> {
            LairShape shape = k.shape();
            Nest[] out = new Nest[shape.chambers.size()];
            for (int c = 0; c < out.length; c++) {
                out[c] = shape.chambers.get(c).heart ? null : new Nest(shape, k.seed, c, look);
            }
            return out;
        });
    }

    // ---- the clump ----

    /**
     * The lumps of a clump of look {@code look}, each its own by {@code seed} (never two alike, nothing in a row): the
     * heap, a big lump half sunk with smaller ones leaning on it all round; the pod, two or three lumps stacked and
     * leaning with low ones splayed round its foot like roots; the crown, lumps round a lit one sunk in the middle,
     * leaning out like the petals of a bud.
     */
    static List<Lump> lumps(long seed, int look) {
        Random r = new Random(seed);
        List<Lump> out = new ArrayList<>();
        double turn = r.nextDouble() * 2 * Math.PI;
        switch (look) {
            case 1 -> {
                double lean = r.nextDouble() * 2 * Math.PI;
                double[][] stack = {{0.86, 0.26, 0.14}, {0.72, 0.8, 0.32}, {0.48, 1.24, 0.5}};
                double sx = 0, sz = 0;
                for (int i = 0; i < stack.length; i++) {
                    double size = stack[i][0] * (0.92 + 0.16 * r.nextDouble());
                    if (i > 0) {
                        sx += Math.cos(lean) * (0.07 + 0.06 * r.nextDouble());
                        sz += Math.sin(lean) * (0.07 + 0.06 * r.nextDouble());
                    }
                    out.add(new Lump(sx, stack[i][1], sz, size, yaw(lean), (float) (stack[i][2] * (0.8 + 0.4 * r.nextDouble())),
                            (float) (r.nextDouble() * 6.3), i == 1 ? 1 : 0, 0.1 * i));
                }
                int roots = 4 + r.nextInt(2);
                for (int i = 0; i < roots; i++) {
                    double a = turn + 2 * Math.PI * (i + 0.35 * r.nextDouble()) / roots, d = 0.62 + 0.2 * r.nextDouble();
                    out.add(new Lump(d * Math.cos(a), 0.06 + 0.06 * r.nextDouble(), d * Math.sin(a),
                            0.42 + 0.14 * r.nextDouble(), yaw(a), (float) (0.75 + 0.3 * r.nextDouble()),
                            (float) (r.nextDouble() * 6.3), r.nextDouble() < 0.6 ? 3 : 0, 0.3 + 0.05 * i));
                }
            }
            case 2 -> {
                out.add(new Lump(0.05 * (r.nextDouble() - 0.5), 0.08, 0.05 * (r.nextDouble() - 0.5), 0.6, 0,
                        (float) (0.2 * r.nextDouble()), (float) (r.nextDouble() * 6.3), 2, 0));
                int petals = 6 + r.nextInt(2);
                for (int i = 0; i < petals; i++) {
                    double a = turn + 2 * Math.PI * (i + 0.3 * r.nextDouble()) / petals, d = 0.6 + 0.12 * r.nextDouble();
                    out.add(new Lump(d * Math.cos(a), 0.24 + 0.1 * r.nextDouble(), d * Math.sin(a),
                            0.5 + 0.13 * r.nextDouble(), yaw(a), (float) (0.55 + 0.22 * r.nextDouble()),
                            (float) (0.4 * (r.nextDouble() - 0.5)), r.nextDouble() < 0.35 ? 3 : r.nextDouble() < 0.5 ? 1 : 0,
                            0.15 + 0.04 * i));
                }
            }
            default -> {
                out.add(new Lump(0.06 * (r.nextDouble() - 0.5), 0.28, 0.06 * (r.nextDouble() - 0.5),
                        0.9 + 0.1 * r.nextDouble(), (float) (r.nextDouble() * 6.3), (float) (0.12 + 0.12 * r.nextDouble()),
                        0, 0, 0));
                double a0 = r.nextDouble() * 2 * Math.PI;
                out.add(new Lump(0.18 * Math.cos(a0), 0.84, 0.18 * Math.sin(a0), 0.46 + 0.08 * r.nextDouble(), yaw(a0),
                        (float) (0.35 + 0.2 * r.nextDouble()), (float) (r.nextDouble() * 6.3), 1, 0.12));
                int ring = 5 + r.nextInt(2);
                for (int i = 0; i < ring; i++) {
                    double a = turn + 2 * Math.PI * (i + 0.4 * r.nextDouble()) / ring, d = 0.66 + 0.16 * r.nextDouble();
                    out.add(new Lump(d * Math.cos(a), 0.12 + 0.1 * r.nextDouble(), d * Math.sin(a),
                            0.5 + 0.2 * r.nextDouble(), yaw(a), (float) (0.32 + 0.3 * r.nextDouble()),
                            (float) (r.nextDouble() * 6.3), i % 3 == 0 ? 3 : i % 3 == 1 ? 0 : 1, 0.2 + 0.04 * i));
                }
            }
        }
        return out;
    }

    /** The yaw that leans a lump's top out along {@code a} (radians round from +x) under its X turn. */
    private static float yaw(double a) {
        return (float) (Math.PI / 2 - a);
    }

    // ---- drawing ----

    static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || WorldLairClient.KNOWN.isEmpty()
                || mc.level == null) {
            return;
        }
        ClientLevel level = mc.level;
        Vec3 cam = event.getCamera().getPosition();
        long began = System.nanoTime();
        double now = level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false);
        if (flesh == null) {
            flesh = TremorBlocks.LAIR_VEIN.get().defaultBlockState();
            dim = flesh.setValue(LairVeinBlock.PULSE, 2);
            lit = flesh.setValue(LairVeinBlock.PULSE, 1);
            dark = TremorBlocks.LAIR_GRIP.get().defaultBlockState(); // the grip's own darker flesh
        }
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
        TextureAtlasSprite fleshTex = mc.getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS).getSprite(FLESH);
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        MultiBufferSource.BufferSource buffers = tremor.client.render.DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        PoseStack pose = new PoseStack();
        int quads = 0;
        for (WorldLairClient.Known known : WorldLairClient.KNOWN.values()) {
            if (known.level != level || !known.near(cam.x, cam.y, cam.z, FAR)) {
                continue;
            }
            for (Nest nest : nests(known)) {
                if (nest == null) {
                    continue;
                }
                double mx = known.x + nest.at[0] + 0.5, my = known.y + nest.at[1], mz = known.z + nest.at[2] + 0.5;
                double far = Math.sqrt((mx - cam.x) * (mx - cam.x) + (my - cam.y) * (my - cam.y) + (mz - cam.z) * (mz - cam.z));
                pos.set(known.x + nest.at[0], known.y + nest.at[1], known.z + nest.at[2]);
                if (far > FAR || !event.getFrustum().isVisible(new AABB(mx - 4, my - 1, mz - 4, mx + 4, my + 3, mz + 4))
                        || !level.isLoaded(pos) || level.getBlockState(pos).isSolidRender(level, pos)) {
                    continue; // far, out of sight, or its cave filled (a closing)
                }
                int light = LevelRenderer.getLightColor(level, pos);
                quads += clump(out, pose, mc, nest, mx, my, mz, now, light, cam);
                if (far <= STRANDS_FAR) {
                    quads += curls(out, level, known, nest, cam, fleshTex, pos, far <= RIM_FAR);
                }
            }
        }
        // The texels' depth bias, as the web's and the knots'; the lumps share it.
        RenderSystem.enablePolygonOffset();
        RenderSystem.polygonOffset(0f, -4f);
        buffers.endBatch(RenderType.solid());
        RenderSystem.polygonOffset(0f, 0f);
        RenderSystem.disablePolygonOffset();
        view.popMatrix();
        RenderSystem.applyModelViewMatrix();
        if (quads > 0) {
            long spent = System.nanoTime() - began;
            logNanos += spent;
            logMost = Math.max(logMost, spent);
            logQuads += quads;
            if (++logFrames == 300) {
                Tremor.LOGGER.info("Lair nests: {} ms a frame on average, {} ms at most, {} quads a frame",
                        String.format(java.util.Locale.ROOT, "%.3f", logNanos / 300e6),
                        String.format(java.util.Locale.ROOT, "%.3f", logMost / 1e6), logQuads / 300);
                logNanos = logMost = logQuads = logFrames = 0;
            }
        }
    }

    /** The clump as it stands now: each lump breathing, the breath running out from its middle. Quads. */
    private static int clump(VertexConsumer out, PoseStack pose, Minecraft mc, Nest nest, double mx, double my, double mz,
                             double now, int light, Vec3 cam) {
        var blocks = mc.getBlockRenderer();
        double own = (nest.seed & 1023) / 1023.0;
        int n = 0;
        for (Lump l : nest.lumps) {
            double b = Math.sin(2 * Math.PI * (now / BREATH + own - WAVE * l.lag()));
            double size = l.size() * (1 + SWELL * b);
            BlockState state = switch (l.look()) {
                case 1 -> dim;
                case 2 -> lit;
                case 3 -> dark;
                default -> flesh;
            };
            pose.pushPose();
            pose.translate(mx + l.x() - cam.x, my + l.y() + RISE * b - cam.y, mz + l.z() - cam.z);
            pose.mulPose(Axis.YP.rotation(l.yaw()));
            pose.mulPose(Axis.XP.rotation(l.tilt() + (float) (ROCK * b)));
            pose.mulPose(Axis.YP.rotation(l.spin()));
            pose.scale((float) size, (float) size, (float) size);
            pose.translate(-0.5, -0.5, -0.5);
            LairVeins.cube(out, pose.last(), blocks.getBlockModel(state), state, light);
            pose.popPose();
            n += 6;
        }
        return n;
    }

    /** The strands curled round it at rest: each face's bright rectangles, and its dark ones near enough. Quads. */
    private static int curls(VertexConsumer out, ClientLevel level, WorldLairClient.Known known, Nest nest, Vec3 cam,
                             TextureAtlasSprite sprite, BlockPos.MutableBlockPos pos, boolean rims) {
        int n = 0;
        for (int f = 0; f < nest.curls.size(); f++) {
            VineTendrils.Face face = nest.curls.get(f);
            int side = face.side, wx = known.x + face.x, wy = known.y + face.y, wz = known.z + face.z;
            double cx = wx + 0.5 + 0.5 * WebTexels.DX[side] - cam.x, cy = wy + 0.5 + 0.5 * WebTexels.DY[side] - cam.y;
            double cz = wz + 0.5 + 0.5 * WebTexels.DZ[side] - cam.z;
            if (cx * WebTexels.DX[side] + cy * WebTexels.DY[side] + cz * WebTexels.DZ[side] > 0.01) {
                continue; // facing away
            }
            pos.set(wx + WebTexels.DX[side], wy + WebTexels.DY[side], wz + WebTexels.DZ[side]);
            int light = LevelRenderer.getLightColor(level, pos);
            float off = LIFT * Math.max(1f, (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / LIFT_DISTANCE);
            int[] r = nest.bright[f];
            for (int i = 0; i < r.length; i += 4) {
                quad(out, side, wx - cam.x, wy - cam.y, wz - cam.z, r, i, off, light, 1, sprite);
            }
            n += r.length / 4;
            if (rims) {
                r = nest.dark[f];
                for (int i = 0; i < r.length; i += 4) {
                    quad(out, side, wx - cam.x, wy - cam.y, wz - cam.z, r, i, off, light, RIM, sprite);
                }
                n += r.length / 4;
            }
        }
        return n;
    }

    /** A face's bright texels (or its dark ones) as rectangles {u0, v0, u1, v1, ...}. */
    static int[] rects(VineTendrils.Face face, boolean bright) {
        java.util.Arrays.fill(ROWS, 0);
        for (int t : face.texels) {
            if (WebTexels.shade(t) >= 2 == bright) {
                ROWS[WebTexels.v(t)] |= 1 << WebTexels.u(t);
            }
        }
        int[] rects = new int[4 * 256];
        return java.util.Arrays.copyOf(rects, 4 * SwallowBlots.rects(ROWS, 0, rects));
    }

    /**
     * The texels {@code r[i]..r[i + 3]} ({u0, v0, u1, v1} on the face's grid) of face {@code side} of the block at
     * (ox, oy, oz) from the camera, {@code off} off the face, in the texture's own pixels there, its colour times
     * {@code tone}. As the web's.
     */
    static void quad(VertexConsumer out, int side, double ox, double oy, double oz, int[] r, int i, float off, int light,
                     float tone, TextureAtlasSprite sprite) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side];
        int g = Math.min(255, Math.round(255 * shade[side] * tone));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        for (int j = 0; j < 4; j++) {
            float u = (j == 1 || j == 2 ? r[i + 2] : r[i]) / 16f, v = (j >= 2 ? r[i + 3] : r[i + 1]) / 16f;
            double x = o[0] + a[0] * u + b[0] * v + nx * off;
            double y = o[1] + a[1] * u + b[1] * v + ny * off;
            double z = o[2] + a[2] * u + b[2] * v + nz * off;
            out.addVertex((float) (ox + x), (float) (oy + y), (float) (oz + z), colour, sprite.getU(u), sprite.getV(v),
                    OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        }
    }
}
