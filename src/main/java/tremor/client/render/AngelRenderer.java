package tremor.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import tremor.Tremor;
import tremor.awakening.AngelMock;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.clot.Angel;
import tremor.core.clot.Clot;
import tremor.core.clot.Rings;
import tremor.core.depth.DepthLook;
import tremor.core.depth.Tumble;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws the mock of the big creature in its own place ({@link Angel}, {@link AngelMock}): a pale clot that reddens inward to
 * raw flesh, a torn pale shell, gilded wheels, eyes and a red heart, every one a whole block. Two things tell where in the
 * clot the heart is: the blocks near it flush with blood, more with each stroke; and the wave of a beat, that turns the
 * blocks it runs through to colour as it passes, in a pattern of six leaves, runs out from there.
 */
public final class AngelRenderer {
    private static final Block[] PALE = {Blocks.CALCITE, Blocks.SMOOTH_QUARTZ, Blocks.QUARTZ_BRICKS, Blocks.BONE_BLOCK, Blocks.CHISELED_QUARTZ_BLOCK},
            BLUSH = {Blocks.CHERRY_PLANKS, Blocks.PINK_CONCRETE_POWDER, Blocks.PINK_TERRACOTTA, Blocks.CHERRY_PLANKS},
            FADED = {Blocks.CALCITE, Blocks.CHERRY_PLANKS, Blocks.BONE_BLOCK, Blocks.SMOOTH_QUARTZ},
            GOLD = {Blocks.GOLD_BLOCK, Blocks.GOLD_BLOCK, Blocks.RAW_GOLD_BLOCK, Blocks.GOLD_BLOCK},
            SIDE = {Blocks.CHISELED_QUARTZ_BLOCK, Blocks.QUARTZ_PILLAR, Blocks.SMOOTH_QUARTZ},
            COLOUR = {Blocks.PINK_GLAZED_TERRACOTTA, Blocks.LIGHT_BLUE_GLAZED_TERRACOTTA, Blocks.YELLOW_GLAZED_TERRACOTTA,
                    Blocks.MAGENTA_GLAZED_TERRACOTTA, Blocks.LIME_GLAZED_TERRACOTTA, Blocks.ORANGE_GLAZED_TERRACOTTA};
    private static final int PETALS = 10;
    /** Its sides are shaded this deep of the game's own: the light there comes from everywhere. */
    private static final double SOFT = 0.62, BRIGHT = 0.4;
    /** The haze of the place: what hangs far off in it goes pale (blocks). */
    private static final float HAZE_NEAR = 60, HAZE_FAR = 300;

    /**
     * Its flight over another place, at the end of a node's burst ({@link NineRenderer}): where its body's middle is in the
     * world, and the point its rings come to; whether it is seen now, how far its eyes have found the player. What is
     * farther off than can be drawn is drawn nearer and as much smaller: {@code nearer}, a share, of the body, of the rings.
     */
    static final class Flight {
        double x, y, z, toX, toY, toZ, found, nearer = 1, ringsNearer = 1, size = 1;
        boolean seen;
        final Rings rings = new Rings(7);
    }

    /** Null: it hangs in its own place. */
    static Flight flight;
    private static final double HEAD = 0.9;
    /** In flight its colours fade into the light this far off (blocks), of the light's colour; its rings' as its body's do. */
    private static final float PALE_NEAR = 60, PALE_FAR = 1300, RINGS_PALE = 0.26f;
    private static final float[] PALE_TO = {1, 0.99f, 0.945f};

    private static final Map<Long, List<ClotRenderer.Mesh>> MESHES = new HashMap<>();
    private static Angel.Scene scene;
    private static Angel angel;
    private static ClientLevel level;
    private static List<ClotRenderer.Mesh>[] looks, colours, quartz;
    private static List<ClotRenderer.Mesh> white, gold, black, heart, flesh, vein;
    private static Tumble[] tumbles;
    private static double clock = Double.NaN;
    private static int beats;

    private AngelRenderer() {
    }

    /** Its place's sky: the game's own, pale, its clouds far under the land. */
    public static void onRegisterDimensionEffects(RegisterDimensionSpecialEffectsEvent event) {
        event.register(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "angel"),
                new DimensionSpecialEffects(18, true, DimensionSpecialEffects.SkyType.NORMAL, false, true) {
                    @Override
                    public Vec3 getBrightnessDependentFogColor(Vec3 colour, float brightness) {
                        return colour;
                    }

                    @Override
                    public boolean isFoggyAt(int x, int y) {
                        return false;
                    }
                });
    }

    public static void onRenderFog(net.neoforged.neoforge.client.event.ViewportEvent.RenderFog event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level.dimension() != AngelMock.KEY
                || event.getMode() != net.minecraft.client.renderer.FogRenderer.FogMode.FOG_TERRAIN) {
            return;
        }
        event.setNearPlaneDistance(HAZE_NEAR);
        event.setFarPlaneDistance(HAZE_FAR);
        event.setFogShape(com.mojang.blaze3d.shaders.FogShape.SPHERE);
        event.setCanceled(true);
    }

    @SuppressWarnings("unchecked")
    private static void begin() {
        MESHES.clear();
        angel = new Angel(scene.seed());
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
            Block[] of = angel.part[j] >= Angel.EYE ? new Block[]{Blocks.SMOOTH_QUARTZ} : angel.part[j] >= Angel.WHEEL ? row == 0 ? GOLD : SIDE
                    : angel.part[j] == Angel.CLOT && row < Angel.LAYERS ? row == Angel.LAYERS - 1 ? FADED : BLUSH : PALE;
            if (angel.part[j] == Angel.CLOT && unit(j, 2) < new double[]{1, 0.85, 0.3, 0, 0}[row]) {
                looks[j] = unit(j, 1) < 0.5 ? vein : unit(j, 1) < 0.8 ? flesh : heart;
                continue;
            }
            looks[j] = mesh(of[(int) (unit(j, 1) * of.length)].defaultBlockState());
        }
        quartz = new List[SIDE.length];
        for (int i = 0; i < SIDE.length; i++) {
            quartz[i] = mesh(SIDE[i].defaultBlockState());
        }
        colours = new List[COLOUR.length];
        for (int i = 0; i < COLOUR.length; i++) {
            colours[i] = mesh(COLOUR[i].defaultBlockState());
        }
        tumbles = new Tumble[1 + PETALS];
        for (int n = 0; n < tumbles.length; n++) {
            tumbles[n] = new Tumble(n * 17 + 71, 0.1, n == 0 ? 0.7 : 1.4);
        }
        clock = Double.NaN;
    }

    private static List<ClotRenderer.Mesh> mesh(BlockState state) {
        return ClotRenderer.meshes(level, MESHES, state, new BlockPos(scene.x(), scene.y(), scene.z()));
    }

    private static double unit(int n, int salt) {
        return DepthLook.unit(n, salt, 0, 97);
    }

    /** Where to aim a drawn bow now so that the arrow meets the heart ({@code lookat angel}); null if it is not there. */
    public static double[] aim(Vec3 from) {
        if (angel == null) {
            return null;
        }
        double far = from.distanceTo(new Vec3(scene.x(), scene.y(), scene.z())), ticks = far / 2.76;
        double[] at = angel.heartIn(ticks / 20);
        return new double[]{scene.x() + 0.5 + at[0], scene.y() + 0.5 + at[1] + 0.0235 * ticks * ticks, scene.z() + 0.5 + at[2]};
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Angel.Scene asked = Angel.scene;
        if (mc.level == null || mc.player == null || asked == null || mc.level.dimension() != AngelMock.KEY && flight == null) {
            angel = null;
            scene = null;
            level = null;
            return;
        }
        if (!asked.equals(scene) || level != mc.level) {
            scene = asked;
            level = mc.level;
            begin();
        }
        double t = (level.getGameTime() - scene.from()) / 20.0;
        int beat = (int) Math.floor(t / Angel.BEAT);
        Flight f = flight;
        // From where it is in its own scene to where it is now: nothing but in flight.
        double ox = f == null ? 0 : f.x - scene.x() - 0.5 - angel.cx, oy = f == null ? 0 : f.y - scene.y() - 0.5 - angel.cy,
                oz = f == null ? 0 : f.z - scene.z() - 0.5 - angel.cz;
        if (t > 0 && beat != beats && (f == null || f.seen)) {
            beats = beat;
            level.playLocalSound(scene.x() + ox + angel.hx, scene.y() + oy + angel.hy, scene.z() + oz + angel.hz,
                    tremor.sound.TremorSounds.LAIR_HEART_BEAT.get(), net.minecraft.sounds.SoundSource.HOSTILE, 5, 0.6f, false);
        }
        angel.looks(mc.player.getX() - scene.x() - 0.5 - ox, mc.player.getEyeY() - scene.y() - 0.5 - oy,
                mc.player.getZ() - scene.z() - 0.5 - oz);
        if (f != null) {
            return;
        }
        for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class, AABB.ofSize(new Vec3(scene.x(), scene.y(), scene.z()), 160, 120, 160))) {
            Vec3 at = arrow.position(), v = at.subtract(arrow.xo, arrow.yo, arrow.zo).scale(20);
            angel.arrow(arrow.getId(), at.x - scene.x() - 0.5, at.y - scene.y() - 0.5, at.z - scene.z() - 0.5, v.x, v.y, v.z);
        }
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || angel == null || Angel.scene == null
                || level != Minecraft.getInstance().level) {
            return;
        }
        double t = (level.getGameTime() - scene.from() + (double) event.getPartialTick().getGameTimeDeltaPartialTick(false)) / 20;
        angel.advance(t);
        double dt = Double.isNaN(clock) ? 0 : Math.max(0, Math.min(0.1, t - clock));
        clock = t;
        Flight f = flight;
        if (f != null && !f.seen) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        double ox = scene.x() + 0.5 - cam.x, oy = scene.y() + 0.5 - cam.y, oz = scene.z() + 0.5 - cam.z;
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer solid = buffers.getBuffer(RenderType.solid()), cutout = buffers.getBuffer(RenderType.cutoutMipped());
        double[] m = new double[9];
        double stroke = Angel.stroke(t);
        for (int j = 0; j < angel.count; j++) {
            if (!angel.here[j] || f != null && angel.part[j] >= Angel.WHEEL) {
                continue; // in flight it has other rings
            }
            double dx = angel.x[j] - angel.hx, dy = angel.y[j] - angel.hy, dz = angel.z[j] - angel.hz, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            ClotRenderer.matrix(angel.qw[j], angel.qx[j], angel.qy[j], angel.qz[j], m);
            List<ClotRenderer.Mesh> look = looks[j];
            double size = angel.shown[j];
            if (size < 0.02) {
                continue;
            }
            if (angel.part[j] < Angel.EYE && t > 0) {
                int hue = hue(j, t, d, dx, dy, dz);
                if (hue >= 0) {
                    look = colours[hue];
                }
            }
            double flush = angel.part[j] == Angel.CLOT ? (0.5 + 0.35 * stroke) * (1 - Clot.smooth((d - 2.6) / 5.4)) : 0;
            double x = ox + angel.x[j], y = oy + angel.y[j], z = oz + angel.z[j];
            if (f != null) {
                x = (f.x + angel.x[j] - angel.cx - cam.x) * f.nearer;
                y = (f.y + angel.y[j] - angel.cy - cam.y) * f.nearer;
                z = (f.z + angel.z[j] - angel.cz - cam.z) * f.nearer;
                size *= f.nearer * f.size;
            }
            ClotRenderer.cube(solid, cutout, look, x, y, z, size, m, 1, 15, 15, 0, 0, 1, 0, SOFT, 1 - flush);
            if (angel.part[j] >= Angel.EYE) {
                pupil(solid, cutout, j, t, x, y, z, size, m, 0);
            }
        }
        if (f != null) {
            ox = (f.x - angel.cx + angel.hx - cam.x) * f.nearer - angel.hx;
            oy = (f.y - angel.cy + angel.hy - cam.y) * f.nearer - angel.hy;
            oz = (f.z - angel.cz + angel.hz - cam.z) * f.nearer - angel.hz;
        }
        heart(solid, cutout, ox + angel.hx, oy + angel.hy, oz + angel.hz, t, dt, stroke, Clot.smooth(t / 1.6) * (f == null ? 1 : f.nearer * f.size));
        if (f == null) {
            buffers.endBatch(RenderType.solid());
            buffers.endBatch(RenderType.cutoutMipped());
            return;
        }
        float near = RenderSystem.getShaderFogStart(), far = RenderSystem.getShaderFogEnd();
        float[] colour = RenderSystem.getShaderFogColor().clone();
        com.mojang.blaze3d.shaders.FogShape shape = RenderSystem.getShaderFogShape();
        RenderSystem.setShaderFogColor(PALE_TO[0], PALE_TO[1], PALE_TO[2]);
        RenderSystem.setShaderFogShape(com.mojang.blaze3d.shaders.FogShape.SPHERE);
        for (int n = 0; n < 2; n++) {
            float k = (float) (n == 0 ? f.nearer : RINGS_PALE * f.ringsNearer);
            RenderSystem.setShaderFogStart(PALE_NEAR * k);
            RenderSystem.setShaderFogEnd(PALE_FAR * k);
            if (n == 1) {
                rings(buffers.getBuffer(RenderType.solid()), buffers.getBuffer(RenderType.cutoutMipped()), f, cam, t);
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
    private static void rings(VertexConsumer solid, VertexConsumer cutout, Flight f, Vec3 cam, double t) {
        Rings r = f.rings;
        for (int j = 0; j < r.count; j++) {
            double wx = f.toX + r.x[j], wy = f.toY + r.y[j], wz = f.toZ + r.z[j], size = r.size[j] * f.size, k = f.ringsNearer;
            if (r.y[j] < 40) { // whatever would reach into the ground, a hill or a tree is that much smaller
                double top = -999;
                for (int c = 0; c < 4; c++) {
                    top = Math.max(top, level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(wx + (c & 1) - 0.5), (int) Math.floor(wz + (c >> 1) - 0.5)));
                }
                size = Math.min(size, (wy - top - 0.02) / 0.87);
            }
            double x = (wx - cam.x) * k, y = (wy - cam.y) * k, z = (wz - cam.z) * k;
            // Nor does any of it come over the viewer's head.
            size = Math.min(size * k, (Math.sqrt(x * x + y * y + z * z) - HEAD) / 0.87);
            if (size < 0.02) {
                continue;
            }
            int hue = r.eye[j] ? -1 : hue(j, t, 5 + 6 * r.ring[j], r.turned[j][0], r.turned[j][3], r.turned[j][6]);
            List<ClotRenderer.Mesh> look = r.eye[j] ? white : hue >= 0 ? colours[hue] : r.row[j] == 0 ? gold : quartz[j % quartz.length];
            double[] m = r.turned[j];
            ClotRenderer.cube(solid, cutout, look, x, y, z, size, m, 1, 15, 15, 0, 0, 1, 0, r.eye[j] ? BRIGHT / 2 : BRIGHT, 1);
            for (int n = 0; r.eye[j] && n < 3; n++) { // raw red, gold in it, the pupil, each a little farther out; it narrows on whom it finds
                double across = size * (n == 0 ? 0.68 : n == 1 ? 0.48 : 0.32 - 0.1 * f.found), out = size * (0.53 + 0.025 * n) - across / 2;
                ClotRenderer.cube(solid, cutout, n == 0 ? heart : n == 1 ? gold : black, x + m[2] * out, y + m[5] * out, z + m[8] * out, across, m,
                        1, 15, 15, 0, 0, 1, 0, BRIGHT, 1);
            }
        }
    }

    private static double sq(double a) {
        return a * a;
    }

    /** How much of what is within {@code wide} (a tangent) of the middle of the sky its rings hide from the player's eyes, 0 to 1. */
    static double covers(double wide) {
        Flight f = flight;
        if (f == null || !f.seen) {
            return 0;
        }
        double all = 0;
        Rings r = f.rings;
        for (int j = 0; j < r.count; j++) {
            if (r.y[j] > 0 && sq(r.x[j]) + sq(r.z[j]) < sq(wide * r.y[j])) {
                all += sq(r.size[j] / r.y[j]);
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

    /**
     * An eye's iris and its pupil, a raw red block and a black one set into the face it looks with, darting now and then, and
     * shut in for a blink; once it has {@code found} what it looked for (0..1), still and wide.
     */
    private static void pupil(VertexConsumer solid, VertexConsumer cutout, int j, double t, double x, double y, double z,
                              double size, double[] m, double found) {
        double glance = t * 0.9 + 7 * unit(j, 4);
        int g = (int) Math.floor(glance);
        double k = Clot.smooth((glance - g) / 0.1), px = 0.15 * (mix(j + 31 * g, 5, k) - 0.5) * 2, py = 0.13 * (mix(j + 31 * g, 6, k) - 0.5) * 2;
        double blink = t / (2.6 + 2.4 * unit(j, 7)) + unit(j, 8);
        blink = (blink - Math.floor(blink)) * (2.6 + 2.4 * unit(j, 7));
        double shut = Clot.smooth(blink / 0.08) * (1 - Clot.smooth((blink - 0.16) / 0.1)) * (1 - found), across = (0.33 + 0.1 * found) * size, round = 0.6 * size;
        // In the south face, standing a tenth of a block out of it; for a blink wholly within.
        double out = size / 2 + 0.1 - across / 2 - 0.16 * shut;
        px *= size * (1 - found);
        py *= size * (1 - found);
        double in = size / 2 + 0.05 - round / 2 - 0.16 * shut;
        ClotRenderer.cube(solid, cutout, heart, x + m[0] * px + m[1] * py + m[2] * in, y + m[3] * px + m[4] * py + m[5] * in,
                z + m[6] * px + m[7] * py + m[8] * in, round, m, 1, 15, 15, 0, 0, 1, 0, SOFT, 1);
        ClotRenderer.cube(solid, cutout, black, x + m[0] * px + m[1] * py + m[2] * out, y + m[3] * px + m[4] * py + m[5] * out,
                z + m[6] * px + m[7] * py + m[8] * out, across, m, 1, 15, 15, 0, 0, 1, 0, SOFT, 1);
    }

    /** The glance's place eased from the one before to this one. */
    private static double mix(int n, int salt, double k) {
        return unit(n - 31, salt) * (1 - k) + unit(n, salt) * k;
    }

    /** The heart: a block of it, and round it smaller ones that every stroke throws open and draws in again. */
    private static void heart(VertexConsumer solid, VertexConsumer cutout, double x, double y, double z, double t, double dt,
                              double stroke, double grown) {
        double[] m = new double[9];
        for (int n = 0; n <= PETALS; n++) {
            tumbles[n].advance(t, dt * (1 + 2 * stroke));
            double[][] r = tumbles[n].matrix();
            for (int i = 0; i < 9; i++) {
                m[i] = r[i / 3][i % 3];
            }
            if (n == 0) {
                ClotRenderer.cube(solid, cutout, heart, x, y, z, (1.45 + 0.15 * stroke) * grown, m, 1, 15, 15, 0, 0, 1, 0, SOFT, 1);
                continue;
            }
            double h = 1 - 2 * (n - 0.5) / PETALS, a = n * 2.39996 + 0.5 * t, q = Math.sqrt(1 - h * h), out = (1.78 + 0.13 * stroke) * grown;
            ClotRenderer.cube(solid, cutout, n % 3 == 0 ? vein : n % 3 == 1 ? heart : flesh, x + out * q * Math.cos(a), y + out * h,
                    z + out * q * Math.sin(a), 0.42 * grown, m, 1, 15, 15, 0, 0, 1, 0, SOFT, 1);
        }
    }
}
