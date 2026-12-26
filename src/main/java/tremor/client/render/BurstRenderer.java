package tremor.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import tremor.awakening.NodeBurst;
import tremor.awakening.RiftShape;
import tremor.block.NodeBlockEntity;
import tremor.core.burst.Angel;
import tremor.core.burst.NineWaves;
import tremor.core.burst.Rings;
import tremor.core.burst.Visit;
import tremor.core.depth.DepthLook;
import tremor.core.depth.Tumble;
import tremor.core.shape.GroundField;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static tremor.core.burst.NineWaves.FAILS;
import static tremor.core.burst.NineWaves.FLASH;
import static tremor.core.burst.NineWaves.LIGHT_GOES;
import static tremor.core.burst.NineWaves.NINTH;
import static tremor.core.burst.NineWaves.bright;
import static tremor.core.burst.NineWaves.lit;
import static tremor.core.burst.NineWaves.smooth;

/**
 * What is seen of an overfull node's burst ({@link NineWaves}, {@link NodeBurst}): the ground's waves
 * ({@link DeformationRenderer} asks {@link #ground}), the sun pulled down by each beat (this client's own clock), the blocks
 * the tear throws up; then the whole sky alight, and out of it the big creature coming down to the player and going again
 * ({@link Visit}, drawn by {@link AngelRenderer}), and the light with it. One at a time: a second one near is heard only.
 */
public final class BurstRenderer {
    /** The sun at its going down and well into the night, by either side of the sky (ticks of the day). */
    private static final double SETS = 12783, NIGHT = 15983, ROSE = -783, BEFORE = -3983;
    private static final int PIECES = 210;
    private static final double GRAVITY = 22;
    /** The creature's body begins this long after the scene does (seconds): its heart strikes for the eighth time as its rings are snapped away. */
    private static final double BODY_FROM = NINTH + FLASH + Visit.SNAPS - 8 * Angel.BEAT;
    /** How dark the land gets at the most as the creature hides the middle of the sky (1: no darker). */
    private static final double SHADED = 0.5, MIDDLE = 0.4;
    private static final double UNDER_CLOUDS = 80;
    /** In that light the land pales from this near on (blocks), at the most this far out, to the sky's own colour. */
    private static final double HAZE_NEAR = 18, HAZE_FAR = 230;
    /** The sky is drawn this far off (blocks). */
    private static final double SKY = 90;
    /** That sky from its middle down (degrees, colour): white, cream, rose, and nearly white again at the land's edge. */
    private static final double[][] TONES = {{0, 255, 253, 241}, {16, 255, 246, 226}, {40, 254, 230, 224}, {64, 242, 229, 244}, {90, 226, 234, 252}, {180, 170, 196, 246}};
    /** The view shakes in full this near the node (blocks), and by half as much again as far. */
    private static final double SHAKES = 30;

    private record Piece(double x, double y, double z, double vx, double vy, double vz, double from, double size,
                         List<LooseCubes.Mesh> look, Tumble tumble) {
    }

    private static NineWaves.Scene scene;
    private static ClientLevel level;
    /** The creature that comes, or null where there is no sky. */
    private static AngelRenderer angel;
    private static final List<Piece> pieces = new ArrayList<>();
    /** Ticks since the catch, a tick ago and now: the server's clock, followed softly, for its own stumbles while it digs. */
    private static double before, now;
    /** The day's own time when the scene began, and whether it runs. */
    private static long day, dayFrom;
    private static boolean dayRuns;
    /** When the last frame was drawn (seconds since the catch), and the light's before it. */
    private static double drawn, was;
    /** The way the player looks, followed a little late till its rings are near: level (x, z), and how high (its sine); NaN before. */
    private static double wayX, wayZ, wayUp;
    /** How much of the sky's middle it hides, eased. */
    private static double covered;
    private static boolean faded;
    /** The world's turn before the camera this frame: once the level is drawn 1.20.1 hands the projection in its place. */
    private static final Matrix4f TURN = new Matrix4f();
    private static float[][] lightCells;

    private BurstRenderer() {
    }

    // ---- the scene ----

    public static void accept(NineWaves.Scene told) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || scene != null && level == mc.level && (scene.x() != told.x() || scene.y() != told.y() || scene.z() != told.z())) {
            return;
        }
        end(level == mc.level);
        if (told.length() > 0) {
            scene = told;
            level = mc.level;
            begin();
        }
    }

    private static void begin() {
        before = now = level.getGameTime() - scene.from();
        drawn = was = seconds(0);
        wayX = Double.NaN;
        covered = 0;
        day = level.getDayTime();
        dayFrom = level.getGameTime();
        dayRuns = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        BlockPos node = new BlockPos(scene.x(), scene.y(), scene.z());
        if (level.getBlockEntity(node) instanceof NodeBlockEntity it) {
            it.bursts();
        }
        angel = NodeBurst.underSky(level) ? new AngelRenderer(level, node) : null;
        // Blocks of the ground that will be torn are thrown up from it.
        RiftShape rift = NodeBurst.rift(scene);
        SplittableRandom random = new SplittableRandom(scene.seed() + 9);
        Map<Long, List<LooseCubes.Mesh>> meshes = new HashMap<>();
        double a = Math.toRadians(scene.yaw()), ux = -Math.sin(a), uz = Math.cos(a);
        for (int i = 0, tries = 0; i < PIECES && tries < 40 * PIECES; tries++) {
            int dx = random.nextInt(-rift.reach(), rift.reach() + 1), dz = random.nextInt(-rift.reach(), rift.reach() + 1);
            if (rift.depthAt(dx, dz) <= 0) {
                continue;
            }
            i++;
            int x = scene.x() + dx, z = scene.z() + dz;
            BlockPos at = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1 - random.nextInt(3), z);
            BlockState state = level.getBlockState(at);
            if (!state.isCollisionShapeFullBlock(level, at)) {
                continue;
            }
            double along = dx * ux + dz * uz, across = dx * uz - dz * ux;
            double out = (across >= 0 ? 1 : -1) * (1.5 + 6 * random.nextDouble()), on = 4 * (random.nextDouble() - 0.5);
            pieces.add(new Piece(x + 0.5, at.getY() + 0.5, z + 0.5, out * uz + on * ux, 9 + 11 * random.nextDouble() * random.nextDouble(),
                    -out * ux + on * uz, NINTH + 0.1 + Math.abs(along) / 45 + 0.35 * random.nextDouble(), 0.55 + 0.45 * random.nextDouble(),
                    LooseCubes.meshes(level, meshes, state, at), new Tumble(i * 13 + 5, 0.6, 5)));
        }
    }

    /** It is over; {@code here}: still in its world, whose own hour comes back. */
    private static void end(boolean here) {
        if (here && scene != null && angel != null) {
            level.getLevelData().setDayTime(own());
        }
        scene = null;
        level = null;
        angel = null;
        pieces.clear();
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (scene == null || mc.isPaused()) {
            return;
        }
        if (level != mc.level || mc.player == null) {
            end(false);
            return;
        }
        before = now;
        now += Math.max(0.2, Math.min(2, 1 + 0.1 * (level.getGameTime() - scene.from() - now - 1)));
        if (angel != null) {
            angel.tick(seconds(1) - BODY_FROM);
        }
        if (seconds(1) - NINTH > (angel != null ? FAILS + LIGHT_GOES : NineWaves.STILL - NINTH) + 0.2) {
            end(true);
        }
    }

    /** Seconds since the catch. */
    private static double seconds(double partialTick) {
        return (before + (now - before) * partialTick) / 20;
    }

    /** The ground of the scene this frame for {@link DeformationRenderer}, or null. */
    static GroundField ground(double gameTime) {
        Minecraft mc = Minecraft.getInstance();
        if (scene == null || level != mc.level) {
            return null;
        }
        double t = seconds(gameTime - level.getGameTime());
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        return t > NineWaves.STILL ? null : new NineWaves(scene, t, eye.x, eye.z);
    }

    // ---- the sun, the shake ----

    /** What the day's time would be without the scene. */
    private static long own() {
        return day + (dayRuns ? level.getGameTime() - dayFrom : 0);
    }

    /** The sun is pulled down on the side of the sky it is on, a step with each beat, and comes back with the light. */
    public static void onRenderFrame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (angel == null || level != mc.level || mc.player == null) {
            return;
        }
        float partialTick = event.renderTickTime;
        double t = seconds(partialTick), after = t - NINTH;
        long own = own(), hour = Math.floorMod(own, 24000L);
        if (after > FLASH) {
            double dt = Math.min(0.1, Math.max(0, after - was));
            was = after;
            fly(after - FLASH, dt, mc.player.getEyePosition(partialTick), partialTick);
            // Out of the dark up to the hour it is, or, at night, to noon until the light goes; darker while the creature hides the sky.
            double gone = smooth((after - FAILS) / LIGHT_GOES);
            covered += (angel.covers(MIDDLE) - covered) * (1 - Math.exp(-dt / 0.1));
            boolean lightDay = hour < 12000 || hour > 24000 + ROSE;
            double risen = NineWaves.risen(after), to = lightDay ? hour : 6000;
            if (risen < 1) {
                double dark = !lightDay ? hour : hour < 6000 || hour > 18000 ? BEFORE : NIGHT, lead = smooth((after - FLASH) / 1.4);
                level.getLevelData().setDayTime(5 * 24000 + Math.round(dark + (dimmed(to, 1 - risen, 0.2) - dark) * lead));
                return;
            }
            level.getLevelData().setDayTime(covered > 0.02 ? 5 * 24000 + Math.round(dimmed(to, (covered - 0.02) / 0.98, SHADED))
                    : lightDay ? own : Math.round(5 * 24000 + 6000 + (hour - 6000) * gone));
            return;
        }
        double down = NineWaves.pulled(t);
        if (down <= 0 || hour > SETS && hour < 24000 + ROSE) {
            return; // not begun, or it is night
        }
        boolean morning = hour < 6000 || hour > 18000;
        double from = hour > 18000 ? hour - 24000 : hour, sets = morning ? ROSE : SETS, night = morning ? BEFORE : NIGHT;
        double sun = down < 8 ? from + (sets - from) * down / 8 : sets + (night - sets) * (down - 8);
        // A day whose night has no moon.
        level.getLevelData().setDayTime(Math.round((morning ? 5 : 4) * 24000 + sun));
    }

    /** The day's hour with the sun as much lower, on its own side of the sky, as leaves the land {@code least} of its light at {@code k} = 1. */
    private static double dimmed(double hour, double k, double least) {
        boolean morning = hour < 6000 || hour > 18000;
        double own = morning ? 12000 - (hour > 18000 ? hour - 24000 : hour) : hour, dims = Math.max(own, dusk(0.99)), to = Math.max(own, dusk(least));
        double sun = k < 0.25 ? own + (dims - own) * k / 0.25 : dims + (to - dims) * (k - 0.25) / 0.75;
        return morning ? 12000 - sun : sun;
    }

    /** The hour of an afternoon at which the sky gives this much of its light (0.2..1). */
    private static long dusk(double light) {
        double cos = ((light - 0.2) / 0.8 - 0.2) / 2, from = 6000, to = 14000;
        for (int i = 0; i < 20; i++) {
            double at = (from + to) / 2, d = at / 24000 - 0.25; // as DimensionType.timeOfDay has it
            if (Math.cos(2 * Math.PI * (d * 2 + 0.5 - Math.cos(d * Math.PI) / 2) / 3) > cos) {
                from = at;
            } else {
                to = at;
            }
        }
        return (long) from;
    }

    /** Where the creature and its rings are, {@code s} seconds after the sky lit up: they come to the player, whom they follow, and before the face. */
    private static void fly(double s, double dt, Vec3 eye, float partialTick) {
        AngelRenderer f = angel;
        Minecraft mc = Minecraft.getInstance();
        double yaw = Math.toRadians(mc.player.getViewYRot(partialTick)), up = Math.max(Rings.LEAST, -Math.sin(Math.toRadians(mc.player.getViewXRot(partialTick))));
        if (Double.isNaN(wayX)) {
            wayX = -Math.sin(yaw);
            wayZ = Math.cos(yaw);
            wayUp = up;
            f.toX = eye.x;
            f.toY = eye.y;
            f.toZ = eye.z;
        } else if (s < Visit.LOW - 0.4) {
            double k = 1 - Math.exp(-dt / 0.25), x = wayX - (Math.sin(yaw) + wayX) * k, z = wayZ + (Math.cos(yaw) - wayZ) * k, l = Math.hypot(x, z);
            if (l > 1e-3) {
                wayX = x / l;
                wayZ = z / l;
            }
            wayUp += (up - wayUp) * k;
        }
        double k = 1 - Math.exp(-dt / 0.1);
        f.toX += (eye.x - f.toX) * k;
        f.toY += (eye.y - f.toY) * k;
        f.toZ += (eye.z - f.toZ) * k;
        f.rings.pose(s, wayX, wayZ, wayUp, eye.x - f.toX, eye.y - f.toY, eye.z - f.toZ);
        f.x = f.toX;
        f.y = f.toY + Visit.body(s);
        f.z = f.toZ;
        f.seen = s > Visit.DROPS && s < Visit.GONE;
        f.found = smooth((s - Visit.LOW + 1) / 0.4);
        // Drawn no farther off than the clouds: a shader pack would lay its own over them.
        f.nearer = Math.min(1, UNDER_CLOUDS / Visit.body(s));
        f.ringsNearer = Math.min(1, 0.7 * UNDER_CLOUDS / Visit.rings(s));
        f.size = Visit.size(s);
    }

    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (scene == null || level != mc.level) {
            return;
        }
        double t = seconds(event.getPartialTick()), shake = 0;
        for (int k = 0; k < NineWaves.WAVES; k++) {
            double since = t - NineWaves.beat(k);
            if (since > 0) {
                shake += k == NineWaves.WAVES - 1 ? 1.5 * Math.exp(-since / 0.8) : (0.12 + 0.05 * k) * Math.exp(-since / 0.18);
            }
        }
        Vec3 eye = event.getCamera().getPosition();
        shake /= Math.max(1, Math.hypot(eye.x - scene.x(), eye.z - scene.z()) / SHAKES);
        if (angel != null) { // the rings before their very eyes, the band drawn out
            double from = (t - NINTH - FLASH - Visit.LOW) / 0.35;
            shake += 0.5 * Math.exp(-from * from);
        }
        shake *= mc.options.screenEffectScale().get();
        if (shake > 0.01) {
            event.setRoll(event.getRoll() + (float) (shake * Math.sin(t * 41)));
            event.setPitch(event.getPitch() + (float) (shake * 0.7 * Math.sin(t * 53 + 1)));
        }
    }

    // ---- the light ----

    private static double brightNow(double partialTick) {
        return angel == null || level != Minecraft.getInstance().level ? 0 : bright(seconds(partialTick) - NINTH);
    }

    /** In that light the land lies in a pale haze. */
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        double b = brightNow(event.getPartialTick());
        if (b <= 0 || event.getMode() != FogRenderer.FogMode.FOG_TERRAIN || event.getCamera().getFluidInCamera() != FogType.NONE) {
            return;
        }
        event.setNearPlaneDistance((float) (event.getNearPlaneDistance() + (HAZE_NEAR - event.getNearPlaneDistance()) * b));
        event.setFarPlaneDistance((float) (event.getFarPlaneDistance() + (Math.min(HAZE_FAR, event.getFarPlaneDistance()) - event.getFarPlaneDistance()) * b));
        event.setCanceled(true);
    }

    public static void onFogColour(ViewportEvent.ComputeFogColor event) {
        double b = brightNow(event.getPartialTick());
        if (b <= 0 || event.getCamera().getFluidInCamera() != FogType.NONE) {
            return;
        }
        double[] to = tone(80);
        event.setRed((float) (event.getRed() + (to[0] / 255 - event.getRed()) * b));
        event.setGreen((float) (event.getGreen() + (to[1] / 255 - event.getGreen()) * b));
        event.setBlue((float) (event.getBlue() + (to[2] / 255 - event.getBlue()) * b));
    }

    /**
     * The same light for shader packs, which give a triangle one colour or do not draw it at all: small square cells that
     * stay where they are in the sky, each lit a little sooner or later than its neighbours, so that the edge is ragged and
     * not even circles.
     */
    private static void cells(Matrix4f view, double lit, BufferBuilder out) {
        int n = 56;
        if (lightCells == null) { // {how far from the light's middle (degrees), sooner or later, its four corners}
            lightCells = new float[6 * n * n][14];
            for (int k = 0; k < lightCells.length; k++) {
                int face = k / (n * n), i = k % n, j = k / n % n;
                lightCells[k][0] = (float) Math.toDegrees(Math.acos(cell(face, i + 0.5, j + 0.5, n)[1]));
                lightCells[k][1] = (float) (0.5 * (DepthLook.unit(i, j, face, 3) - 0.5));
                for (int c = 0; c < 4; c++) {
                    double[] at = cell(face, i + (c == 1 || c == 2 ? 1 : 0), j + c / 2, n);
                    for (int d = 0; d < 3; d++) {
                        lightCells[k][2 + 3 * c + d] = (float) (SKY * at[d]);
                    }
                }
            }
        }
        for (float[] m : lightCells) {
            int alpha = (int) (255 * smooth((lit - m[0]) / NineWaves.EDGE + m[1] * Math.min(1, lit / 20)));
            double[] tone = alpha > 0 ? tone(m[0]) : null;
            for (int c = 2; c < 14 && alpha > 0; c += 3) {
                out.vertex(view, m[c], m[c + 1], m[c + 2]).color((int) tone[0], (int) tone[1], (int) tone[2], alpha).endVertex();
            }
        }
    }

    /** The way to a place on one of a cube's sides laid out in n×n cells of one width to the eye. */
    private static double[] cell(int face, double i, double j, int n) {
        double a = Math.tan((2 * i / n - 1) * Math.PI / 4), b = Math.tan((2 * j / n - 1) * Math.PI / 4), s = face % 2 == 0 ? 1 : -1, l = 1 / Math.sqrt(1 + a * a + b * b);
        return face < 2 ? new double[]{a * l, s * l, b * l} : face < 4 ? new double[]{s * l, a * l, b * l} : new double[]{a * l, b * l, s * l};
    }

    /** The lit sky's colour (0..255) so many degrees from its middle. */
    private static double[] tone(double angle) {
        int i = 0;
        while (i < TONES.length - 2 && angle > TONES[i + 1][0]) {
            i++;
        }
        double k = Math.max(0, Math.min(1, (angle - TONES[i][0]) / (TONES[i + 1][0] - TONES[i][0])));
        double[] to = new double[3];
        for (int c = 0; c < 3; c++) {
            to[c] = TONES[i][c + 1] + k * (TONES[i + 1][c + 1] - TONES[i][c + 1]);
        }
        return to;
    }

    /** The light that fills the sky, from its middle down: before the game's own sky, behind all else. */
    private static void dome(Matrix4f view, double after) {
        double lit = lit(after);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder out = Tesselator.getInstance().getBuilder();
        out.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        if (ShaderPack.active()) {
            cells(view, lit, out);
        } else {
            int fine = 30, rings = 2 * fine, round = 48;
            double edge = Math.max(0, lit - NineWaves.EDGE), end = Math.min(180, lit);
            for (int i = 0; i < rings; i++) {
                double[] at = {i < fine ? edge * i / fine : edge + (end - edge) * (i - fine) / fine, i < fine ? edge * (i + 1) / fine : edge + (end - edge) * (i + 1 - fine) / fine};
                double[][] tone = {tone(at[0]), tone(at[1])};
                for (int j = 0; j < round && at[1] > at[0]; j++) {
                    for (int c = 0; c < 4; c++) {
                        int in = c == 0 || c == 3 ? 0 : 1;
                        double down = Math.toRadians(at[in]), a = 2 * Math.PI * (j + (c > 1 ? 1 : 0)) / round;
                        out.vertex(view, (float) (SKY * Math.sin(down) * Math.cos(a)), (float) (SKY * Math.cos(down)), (float) (SKY * Math.sin(down) * Math.sin(a)))
                                .color((int) tone[in][0], (int) tone[in][1], (int) tone[in][2], (int) (255 * smooth((lit - at[in]) / NineWaves.EDGE))).endVertex();
                    }
                }
            }
        }
        BufferUploader.drawWithShader(out.end());
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    /** A shader pack lays clouds of its own over the sky: the light once more over its finished frame, where nothing of the world is (the depth of nothing: 1). */
    private static void overPack(RenderLevelStageEvent event, double after) {
        Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        GL11.glDepthRange(1, 1);
        dome(TURN, after);
        GL11.glDepthRange(0, 1);
        RenderSystem.restoreProjectionMatrix();
    }

    // ---- drawing ----

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER && faded) {
            RenderSystem.setShaderColor(1, 1, 1, 1);
            faded = false;
            return;
        }
        if (scene == null || level != Minecraft.getInstance().level) {
            return;
        }
        float partialTick = event.getPartialTick();
        double t = seconds(partialTick), after = t - NINTH;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY && angel != null && lit(after) > 0) {
            TURN.set(event.getPoseStack().last().pose());
            dome(TURN, after);
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL && angel != null && lit(after) > 0 && ShaderPack.active()) {
            overPack(event, after);
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES && angel != null && lit(after) > 0) {
            // The clouds come next: they are lost in the light till it has gone from over them.
            RenderSystem.setShaderColor(1, 1, 1, (float) (1 - smooth(lit(after) / 110)));
            faded = true;
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            double dt = Math.max(0, Math.min(0.1, t - drawn));
            drawn = t;
            Vec3 cam = event.getCamera().getPosition();
            // 1.20.1: the camera's turn is in the event's pose, not in the matrix things are drawn by.
            PoseStack view = RenderSystem.getModelViewStack();
            view.pushPose();
            view.last().pose().set(event.getPoseStack().last().pose());
            RenderSystem.applyModelViewMatrix();
            if (after > 0) {
                pieces(cam, t, dt);
            }
            if (angel != null) {
                angel.render(cam, t - BODY_FROM);
            }
            view.popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** What the tear throws up: blocks of its own ground, out and back down through the ground they fall on. */
    private static void pieces(Vec3 cam, double t, double dt) {
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer solid = buffers.getBuffer(RenderType.solid()), cutout = buffers.getBuffer(RenderType.cutoutMipped());
        double[] m = new double[9];
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (Piece p : pieces) {
            double s = t - p.from, up = p.vy * s - GRAVITY / 2 * s * s;
            if (s < 0 || up < -4) {
                continue;
            }
            p.tumble.advance(t, dt);
            double[][] r = p.tumble.matrix();
            for (int i = 0; i < 9; i++) {
                m[i] = r[i / 3][i % 3];
            }
            double x = p.x + p.vx * s, y = p.y + up, z = p.z + p.vz * s;
            int light = LevelRenderer.getLightColor(level, at.set(Math.floor(x), Math.floor(Math.max(y, p.y + 1)), Math.floor(z)));
            LooseCubes.cube(solid, cutout, p.look, x - cam.x, y - cam.y, z - cam.z, p.size, m, light >> 20 & 15, light >> 4 & 15, 1, 1);
        }
        buffers.endBatch(RenderType.solid());
        buffers.endBatch(RenderType.cutoutMipped());
    }
}
