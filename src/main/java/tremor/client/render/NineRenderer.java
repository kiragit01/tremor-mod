package tremor.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import tremor.awakening.NineMock;
import tremor.awakening.RiftShape;
import tremor.block.LairVeinBlock;
import tremor.block.TremorBlocks;
import tremor.core.clot.Angel;
import tremor.core.clot.NineWaves;
import tremor.core.clot.Rings;
import tremor.core.clot.Visit;
import tremor.core.depth.DepthLook;
import tremor.core.depth.Tumble;
import tremor.core.shape.GroundField;

import static tremor.core.clot.NineWaves.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Draws the mock of an overfull node's burst ({@link NineWaves}): the sun pulled down by each beat (the client's own clock),
 * the blocks the tear throws up; then the whole sky is alight at once, and out of it the big creature comes down to the
 * player ({@link Visit}, drawn by {@link AngelRenderer}) and goes again, and the light with it.
 * <p>
 * Or, the first way it ended ({@code below}): at the bottom of the rift the sky that was pulled under the ground, with the
 * creature's wheels turning in it; their eyes find whoever looks down, and the bottom grows over with stone. What lies
 * under the rift is far away and yet must be seen only through its opening: every point of it is moved toward the
 * eye along its own line of sight, into the last {@value #LAYER} of a block over the bottom ({@link Under}). So it looks as
 * far as it is, slides past as the viewer walks, and the rift's walls hide it as they hide the bottom, with any shaders.
 */
public final class NineRenderer {
    /** How deep under the rift's lip the sky lies (blocks), and how much deeper the rift must go there. */
    private static final int DEEP = 14, UNDER = 4;
    private static final double LAYER = 0.9, HALF = 60;
    /** The sun at its going down and well into the night, by either side of the sky (ticks of the day). */
    private static final double SETS = 12783, NIGHT = 15983, ROSE = -783, BEFORE = -3983;
    private static final int PIECES = 210;
    /** The creature's body begins this long after the scene does (ticks): its heart strikes for the eighth time as its rings are snapped away. */
    private static final int BODY_FROM = (int) Math.round(20 * (NineWaves.NINTH + FLASH + Visit.SNAPS - 8 * Angel.BEAT));
    private static final double GRAVITY = 22;
    private static final double[][] WHEELS = {{36, 4.2, 7, 0.13, 62, 0.24, 0.6}, {24, 3.3, 5, -0.19, 74, 0.34, 3.4}};
    private static final double[] SQUARE = {1, 0, 0, 0, 1, 0, 0, 0, 1};

    /** One place of the bottom: its column, what stood there, when it came open and when it shuts (seconds; NaN: not yet). */
    private static final class Cell {
        int x, z;
        List<ClotRenderer.Mesh> look;
        double opened = Double.NaN, shuts = Double.NaN;
    }

    private record Piece(double x, double y, double z, double vx, double vy, double vz, double from, double size,
                         List<ClotRenderer.Mesh> look, Tumble tumble) {
    }

    private static NineWaves.Scene scene;
    private static ClientLevel level;
    private static final Map<Long, List<ClotRenderer.Mesh>> MESHES = new HashMap<>();
    private static final List<Cell> cells = new ArrayList<>();
    private static final List<Piece> pieces = new ArrayList<>();
    private static final List<BlockPos> lights = new ArrayList<>();
    private static int lit;
    private static List<ClotRenderer.Mesh> white, gold, raw, iris, black;
    /** The bottom's height, the rift's way along it and the wheels' place over the rift's middle; the viewer's side. */
    private static double bottom, ux, uz, along, side;
    private static boolean placed, faded;
    /** The day's own time when the scene began, and whether it runs. */
    private static long day, dayFrom;
    private static boolean dayRuns;
    private static double clock;
    /** Where on the bottom the eye that sees the viewer last is seen (the last place to shut); NaN: not yet known. */
    private static double lastX = Double.NaN, lastZ;
    /** The way the player looks, followed a little late till its rings are near: level (x, z), and how high (its sine); NaN before. */
    private static double wayX = Double.NaN, wayZ, wayUp;
    /** How much of the sky's middle it hides, eased, and how dark that makes the land at the most (1: no darker). */
    private static double covered, was;
    private static final double SHADED = 0.5, MIDDLE = 0.4;
    private static final double UNDER_CLOUDS = 80;
    /** In that light the land pales from this near on (blocks), at the most this far out, to the sky's own colour. */
    private static final double HAZE_NEAR = 18, HAZE_FAR = 230;
    /** The sky is drawn this far off (blocks). */
    private static final double SKY = 90;
    /** That sky from its middle down (degrees, colour): white, cream, rose, and nearly white again at the land's edge. */
    private static final double[][] ABOVE = {{0, 255, 253, 241}, {16, 255, 246, 226}, {40, 254, 230, 224}, {64, 242, 229, 244}, {90, 226, 234, 252}, {180, 170, 196, 246}};
    /** The sky under the rift, from the light's first point round to the other side (degrees, colour): cream, rose, then blue. */
    private static final double[][] TONES = {{0, 255, 250, 230}, {14, 255, 236, 214}, {34, 238, 218, 226}, {62, 186, 204, 246}, {110, 140, 172, 240}, {180, 126, 160, 236}};

    private NineRenderer() {
    }

    private static double time(double partialTick) {
        return (level.getGameTime() - scene.from() + partialTick) / 20;
    }

    /** The ground of the scene this frame for {@link DeformationRenderer}, or null. */
    static GroundField ground(double gameTime) {
        NineWaves.Scene s = NineWaves.scene;
        Minecraft mc = Minecraft.getInstance();
        if (s == null || scene == null || level != mc.level || mc.level == null) {
            return null;
        }
        double t = (gameTime - s.from()) / 20;
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        return t > NineWaves.STILL ? null : new NineWaves(s, t, eye.x, eye.z);
    }

    // ---- the scene ----

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        NineWaves.Scene asked = NineWaves.scene;
        if (mc.level == null || mc.player == null || level != null && level != mc.level) {
            end(false);
            return;
        }
        if (asked == null) {
            return;
        }
        if (!asked.equals(scene)) {
            end(true);
            scene = asked;
            level = mc.level;
            begin();
        }
        double t = time(0), after = t - NineWaves.NINTH;
        if (after > (scene.below() ? DAY + DAY_TAKES : FAILS + LIGHT_GOES) + 0.2) {
            NineWaves.scene = null;
            end(true);
            return;
        }
        if (!scene.below()) {
            return;
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (Cell cell : cells) {
            if (Double.isNaN(cell.opened) && level.getBlockState(at.set(cell.x, (int) bottom, cell.z)).getCollisionShape(level, at).isEmpty()) {
                cell.opened = t;
            }
        }
        light(after);
        if (after > 0.4 && !placed) {
            // The wheels lie so that whoever looks down from their side of the rift has them before the eyes.
            placed = true;
            double dx = mc.player.getX() - scene.x() - 0.5, dz = mc.player.getZ() - scene.z() - 0.5;
            along = Math.max(-40, Math.min(40, dx * ux + dz * uz));
            side = dx * uz - dz * ux >= 0 ? 1 : -1;
        }
        if (after > SHUTS && !cells.isEmpty() && Double.isNaN(cells.get(0).shuts)) {
            for (int i = 0; i < cells.size(); i++) {
                Cell cell = cells.get(i);
                double far = Math.min(1, Math.hypot(cell.x + 0.5 - lastX, cell.z + 0.5 - lastZ) / 34);
                cell.shuts = NineWaves.NINTH + SHUTS + (SHUT - SHUTS - 0.5) * Math.pow(1 - far, 0.8) + 0.4 * unit(i, 5) * Math.min(1, 4 * far);
            }
        }
    }

    private static void begin() {
        cells.clear();
        pieces.clear();
        lights.clear();
        MESHES.clear();
        lit = 0;
        placed = false;
        lastX = Double.NaN;
        clock = Double.NaN;
        wayX = Double.NaN;
        covered = 0;
        if (!scene.below()) {
            // It comes together while the waves run, unseen, and its heart strikes as it is before the player's eyes; the
            // seed: as it was shown to the owner first.
            AngelRenderer.flight = new AngelRenderer.Flight();
            Angel.scene = new Angel.Scene(scene.x(), scene.y(), scene.z(), scene.from() + BODY_FROM, 7);
        }
        day = level.getDayTime();
        dayFrom = level.getGameTime();
        dayRuns = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
        double a = Math.toRadians(scene.yaw());
        ux = -Math.sin(a);
        uz = Math.cos(a);
        bottom = scene.y() + 1 - DEEP;
        white = mesh(Blocks.SMOOTH_QUARTZ.defaultBlockState());
        gold = mesh(Blocks.GOLD_BLOCK.defaultBlockState());
        raw = mesh(Blocks.QUARTZ_BRICKS.defaultBlockState());
        iris = mesh(TremorBlocks.LAIR_VEIN.get().defaultBlockState().setValue(LairVeinBlock.PULSE, 1));
        black = mesh(Blocks.BLACK_CONCRETE.defaultBlockState());
        RiftShape rift = NineMock.rift(scene);
        SplittableRandom random = new SplittableRandom(scene.seed() + 9);
        record Top(int x, int z, double along, double across) {
        }
        List<Top> tops = new ArrayList<>();
        Map<Integer, Top> middle = new HashMap<>();
        int reach = rift.reach();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                int deep = rift.depthAt(dx, dz);
                if (deep <= 0) {
                    continue;
                }
                Top top = new Top(scene.x() + dx, scene.z() + dz, dx * ux + dz * uz, dx * uz - dz * ux);
                tops.add(top);
                if (!scene.below()) {
                    continue;
                }
                BlockPos at = new BlockPos(top.x, (int) bottom, top.z);
                BlockState state = level.getBlockState(at);
                if (deep < DEEP + UNDER || state.isAir()) {
                    continue;
                }
                Cell cell = new Cell();
                cell.x = top.x;
                cell.z = top.z;
                cell.look = ClotRenderer.meshes(level, MESHES, state.isCollisionShapeFullBlock(level, at) ? state
                        : Blocks.STONE.defaultBlockState(), at);
                cells.add(cell);
                middle.merge((int) Math.floor(top.along / 6), top, (p, q) -> Math.abs(p.across) <= Math.abs(q.across) ? p : q);
            }
        }
        for (Top top : middle.values()) {
            for (int up : new int[]{1, 7, 12}) {
                lights.add(new BlockPos(top.x, (int) bottom + up, top.z));
            }
        }
        for (int i = 0; i < PIECES && !tops.isEmpty(); i++) {
            Top top = tops.get(random.nextInt(tops.size()));
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, top.x, top.z) - 1 - random.nextInt(3);
            BlockPos at = new BlockPos(top.x, y, top.z);
            BlockState state = level.getBlockState(at);
            if (!state.isCollisionShapeFullBlock(level, at)) {
                continue;
            }
            double out = (top.across >= 0 ? 1 : -1) * (1.5 + 6 * random.nextDouble()), on = 4 * (random.nextDouble() - 0.5);
            pieces.add(new Piece(top.x + 0.5, y + 0.5, top.z + 0.5, out * uz + on * ux, 9 + 11 * random.nextDouble() * random.nextDouble(),
                    -out * ux + on * uz, NineWaves.NINTH + 0.1 + Math.abs(top.along) / 45 + 0.35 * random.nextDouble(),
                    0.55 + 0.45 * random.nextDouble(), ClotRenderer.meshes(level, MESHES, state, at), new Tumble(i * 13 + 5, 0.6, 5)));
        }
    }

    /** Whatever the scene changed on this client goes back: its lights, its sun. */
    private static void end(boolean here) {
        if (here && level != null && scene != null) {
            for (BlockPos at : lights) {
                if (level.getBlockState(at).is(Blocks.LIGHT)) {
                    level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
            level.getLevelData().setDayTime(own());
        }
        if (scene != null && AngelRenderer.flight != null) {
            AngelRenderer.flight = null;
            Angel.scene = null;
        }
        scene = null;
        level = null;
        cells.clear();
        pieces.clear();
        lights.clear();
    }

    private static List<ClotRenderer.Mesh> mesh(BlockState state) {
        return ClotRenderer.meshes(level, MESHES, state, new BlockPos(scene.x(), scene.y(), scene.z()));
    }

    /** The light the sky at the bottom gives the walls: this client's own light blocks, brighter and dimmer by steps. */
    private static void light(double after) {
        double share = NineWaves.smooth((after - 1.4) / 1.4) * (1 - NineWaves.smooth((after - SHUTS) / (SHUT - SHUTS)));
        lit = (int) Math.round(share * 5) * 3;
        for (BlockPos at : lights) {
            BlockState now = level.getBlockState(at);
            int is = now.is(Blocks.LIGHT) ? now.getValue(LightBlock.LEVEL) : 0;
            if (is != lit && (now.isAir() || now.is(Blocks.LIGHT))) {
                level.setBlock(at, lit == 0 ? Blocks.AIR.defaultBlockState() : Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, lit),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    // ---- the sun, the shake ----

    /** What the day's time would be without the scene. */
    private static long own() {
        return day + (dayRuns ? level.getGameTime() - dayFrom : 0);
    }

    /** The sun is pulled down on the side of the sky it is on, a step with each beat, and comes back at the end. */
    public static void onRenderFrame(RenderFrameEvent.Pre event) {
        if (scene == null || level == null || level != Minecraft.getInstance().level) {
            return;
        }
        double t = time(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        if (!scene.below() && t > NineWaves.NINTH + FLASH && Minecraft.getInstance().player != null) {
            double after = t - NineWaves.NINTH;
            Vec3 eye = Minecraft.getInstance().player.getEyePosition(event.getPartialTick().getGameTimeDeltaPartialTick(false));
            double dt = Math.min(0.1, Math.max(0, after - was));
            was = after;
            fly(after - FLASH, dt, eye, event.getPartialTick().getGameTimeDeltaPartialTick(false));
            // Out of the dark up to the hour it is, or, at night, to noon until the light goes; darker while the creature hides the sky.
            long now = own(), hour = Math.floorMod(now, 24000L);
            double gone = NineWaves.smooth((after - FAILS) / LIGHT_GOES);
            covered += (AngelRenderer.covers(MIDDLE) - covered) * (1 - Math.exp(-dt / 0.1));
            boolean lightDay = hour < 12000 || hour > 24000 + ROSE;
            double risen = NineWaves.risen(after), to = lightDay ? hour : 6000;
            if (risen < 1) {
                double dark = !lightDay ? hour : hour < 6000 || hour > 18000 ? BEFORE : NIGHT, lead = NineWaves.smooth((after - FLASH) / 1.4);
                level.getLevelData().setDayTime(5 * 24000 + Math.round(dark + (dimmed(to, 1 - risen, 0.2) - dark) * lead));
                return;
            }
            level.getLevelData().setDayTime(covered > 0.02 ? 5 * 24000 + Math.round(dimmed(to, (covered - 0.02) / 0.98, SHADED))
                    : lightDay ? now : Math.round(5 * 24000 + 6000 + (hour - 6000) * gone));
            return;
        }
        double back = NineWaves.smooth((t - NineWaves.NINTH - DAY) / DAY_TAKES), down = NineWaves.pulled(t) * (1 - back);
        long own = own(), of = Math.floorMod(own, 24000L);
        if (down <= 0 || of > SETS && of < 24000 + ROSE) {
            return; // not begun, or it is night
        }
        boolean morning = of < 6000 || of > 18000;
        double from = of > 18000 ? of - 24000 : of, sets = morning ? ROSE : SETS, night = morning ? BEFORE : NIGHT;
        double now = down < 8 ? from + (sets - from) * down / 8 : sets + (night - sets) * (down - 8);
        // A day whose night has no moon.
        level.getLevelData().setDayTime(Math.round((morning ? 5 : 4) * 24000 + now));
    }

    /** The day's hour with the sun as much lower, on its own side of the sky, as leaves the land {@code least} of its light at {@code k} = 1. */
    private static double dimmed(double hour, double k, double least) {
        boolean morning = hour < 6000 || hour > 18000;
        double own = morning ? 12000 - (hour > 18000 ? hour - 24000 : hour) : hour, dims = Math.max(own, dusk(0.99)), to = Math.max(own, dusk(least));
        double now = k < 0.25 ? own + (dims - own) * k / 0.25 : dims + (to - dims) * (k - 0.25) / 0.75;
        return morning ? 12000 - now : now;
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
        AngelRenderer.Flight f = AngelRenderer.flight;
        if (f == null) {
            return;
        }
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

    private static double brightNow(double partialTick) {
        return scene == null || scene.below() || level == null || level != Minecraft.getInstance().level ? 0
                : bright(time(partialTick) - NineWaves.NINTH);
    }

    /** In that light the land lies in a pale haze, as in the creature's own place. */
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        double b = brightNow(event.getPartialTick());
        if (b <= 0 || event.getMode() != net.minecraft.client.renderer.FogRenderer.FogMode.FOG_TERRAIN
                || event.getCamera().getFluidInCamera() != net.minecraft.world.level.material.FogType.NONE) {
            return;
        }
        event.setNearPlaneDistance((float) (event.getNearPlaneDistance() + (HAZE_NEAR - event.getNearPlaneDistance()) * b));
        event.setFarPlaneDistance((float) (event.getFarPlaneDistance() + (Math.min(HAZE_FAR, event.getFarPlaneDistance()) - event.getFarPlaneDistance()) * b));
        event.setCanceled(true);
    }

    public static void onFogColour(ViewportEvent.ComputeFogColor event) {
        double b = brightNow(event.getPartialTick());
        if (b <= 0 || event.getCamera().getFluidInCamera() != net.minecraft.world.level.material.FogType.NONE) {
            return;
        }
        double[] to = tone(ABOVE, 80);
        event.setRed((float) (event.getRed() + (to[0] / 255 - event.getRed()) * b));
        event.setGreen((float) (event.getGreen() + (to[1] / 255 - event.getGreen()) * b));
        event.setBlue((float) (event.getBlue() + (to[2] / 255 - event.getBlue()) * b));
    }

    /**
     * The same light for shader packs, which give a triangle one colour or do not draw it at all: small square cells that
     * stay where they are in the sky, each lit a little sooner or later than its neighbours, so that the edge is ragged and
     * not even circles.
     */
    private static void cells(org.joml.Matrix4f view, double lit, com.mojang.blaze3d.vertex.BufferBuilder out) {
        int n = 56;
        if (lightCells == null) { // {how far from the light's middle (degrees), sooner or later, its four corners}
            lightCells = new float[6 * n * n][14];
            for (int k = 0; k < lightCells.length; k++) {
                int face = k / (n * n), i = k % n, j = k / n % n;
                lightCells[k][0] = (float) Math.toDegrees(Math.acos(cell(face, i + 0.5, j + 0.5, n)[1]));
                lightCells[k][1] = (float) (0.5 * (tremor.core.depth.DepthLook.unit(i, j, face, 3) - 0.5));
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
            double[] tone = alpha > 0 ? tone(ABOVE, m[0]) : null;
            for (int c = 2; c < 14 && alpha > 0; c += 3) {
                out.addVertex(view, m[c], m[c + 1], m[c + 2]).setColor((int) tone[0], (int) tone[1], (int) tone[2], alpha);
            }
        }
    }

    private static float[][] lightCells;

    /** The way to a place on one of a cube's sides laid out in n×n cells of one width to the eye. */
    private static double[] cell(int face, double i, double j, int n) {
        double a = Math.tan((2 * i / n - 1) * Math.PI / 4), b = Math.tan((2 * j / n - 1) * Math.PI / 4), s = face % 2 == 0 ? 1 : -1, l = 1 / Math.sqrt(1 + a * a + b * b);
        return face < 2 ? new double[]{a * l, s * l, b * l} : face < 4 ? new double[]{s * l, a * l, b * l} : new double[]{a * l, b * l, s * l};
    }

    /** The sky's colour (0..255) so many degrees from where the light comes. */
    private static double[] tone(double[][] tones, double angle) {
        int i = 0;
        while (i < tones.length - 2 && angle > tones[i + 1][0]) {
            i++;
        }
        double k = Math.max(0, Math.min(1, (angle - tones[i][0]) / (tones[i + 1][0] - tones[i][0])));
        double[] to = new double[3];
        for (int c = 0; c < 3; c++) {
            to[c] = tones[i][c + 1] + k * (tones[i + 1][c + 1] - tones[i][c + 1]);
        }
        return to;
    }

    /** The light that fills the sky, from its middle down: before the game's own sky, behind all else. */
    private static void dome(org.joml.Matrix4f view, double after) {
        double lit = lit(after);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);
        com.mojang.blaze3d.vertex.BufferBuilder out = com.mojang.blaze3d.vertex.Tesselator.getInstance().begin(
                com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_COLOR);
        if (ShaderPack.active()) {
            cells(view, lit, out);
        } else {
            int fine = 30, rings = 2 * fine, round = 48;
            double edge = Math.max(0, lit - NineWaves.EDGE), end = Math.min(180, lit);
            for (int i = 0; i < rings; i++) {
                double[] at = {i < fine ? edge * i / fine : edge + (end - edge) * (i - fine) / fine, i < fine ? edge * (i + 1) / fine : edge + (end - edge) * (i + 1 - fine) / fine};
                double[][] tone = {tone(ABOVE, at[0]), tone(ABOVE, at[1])};
                for (int j = 0; j < round && at[1] > at[0]; j++) {
                    for (int c = 0; c < 4; c++) {
                        int in = c == 0 || c == 3 ? 0 : 1;
                        double down = Math.toRadians(at[in]), a = 2 * Math.PI * (j + (c > 1 ? 1 : 0)) / round;
                        out.addVertex(view, (float) (SKY * Math.sin(down) * Math.cos(a)), (float) (SKY * Math.cos(down)), (float) (SKY * Math.sin(down) * Math.sin(a)))
                                .setColor((int) tone[in][0], (int) tone[in][1], (int) tone[in][2], (int) (255 * smooth((lit - at[in]) / NineWaves.EDGE)));
                    }
                }
            }
        }
        com.mojang.blaze3d.vertex.MeshData made = out.build();
        if (made != null) { // null: nothing of it is seen yet
            com.mojang.blaze3d.vertex.BufferUploader.drawWithShader(made);
        }
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (scene == null || level == null) {
            return;
        }
        double t = time(event.getPartialTick()), shake = 0;
        for (int k = 0; k < NineWaves.WAVES; k++) {
            double since = t - NineWaves.beat(k);
            if (since > 0) {
                shake += k == NineWaves.WAVES - 1 ? 1.5 * Math.exp(-since / 0.8) : (0.12 + 0.05 * k) * Math.exp(-since / 0.18);
            }
        }
        if (!scene.below()) { // the rings before their very eyes, the band drawn out
            double from = (t - NineWaves.NINTH - FLASH - Visit.LOW) / 0.35;
            shake += 0.5 * Math.exp(-from * from);
        }
        if (shake > 0.01) {
            event.setRoll(event.getRoll() + (float) (shake * Math.sin(t * 41)));
            event.setPitch(event.getPitch() + (float) (shake * 0.7 * Math.sin(t * 53 + 1)));
        }
    }

    private static double unit(int n, int salt) {
        return DepthLook.unit(n, salt, 0, 31);
    }

    // ---- drawing ----

    /** Moves what lies under the bottom toward the eye, each point along its line of sight, into the layer just over it. */
    private record Under(VertexConsumer to, double plane) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            double deep = Math.max(0, plane - y), k = (plane + LAYER / (1 + deep / HALF)) / y;
            to.addVertex((float) (x * k), (float) (y * k), (float) (z * k));
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(r, g, b, a);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY && scene != null && !scene.below() && level == Minecraft.getInstance().level) {
            double after = time(event.getPartialTick().getGameTimeDeltaPartialTick(false)) - NineWaves.NINTH;
            if (lit(after) > 0) {
                dome(event.getModelViewMatrix(), after);
            }
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            double b = scene == null || scene.below() || level == null || level != Minecraft.getInstance().level ? 0
                    : smooth(lit(time(event.getPartialTick().getGameTimeDeltaPartialTick(false)) - NineWaves.NINTH) / 110);
            if (b > 0) { // the clouds come next: they are lost in the light till it has gone from over them
                RenderSystem.setShaderColor(1, 1, 1, (float) (1 - b));
                faded = true;
            }
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER && faded) {
            RenderSystem.setShaderColor(1, 1, 1, 1);
            faded = false;
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || scene == null
                || level != Minecraft.getInstance().level) {
            return;
        }
        double t = time(event.getPartialTick().getGameTimeDeltaPartialTick(false)), after = t - NineWaves.NINTH;
        if (after < 0) {
            return;
        }
        double dt = Double.isNaN(clock) ? 0 : Math.max(0, Math.min(0.1, t - clock));
        clock = t;
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer solid = buffers.getBuffer(RenderType.solid()), cutout = buffers.getBuffer(RenderType.cutoutMipped());
        pieces(solid, cutout, cam, t, dt);
        double plane = bottom + 0.02 - cam.y;
        if (scene.below() && after < FALLS && plane < -LAYER - 0.6) {
            VertexConsumer flat = buffers.getBuffer(RenderType.debugQuads());
            sky(flat, cam, plane, t, after);
            buffers.endBatch(RenderType.debugQuads());
            if (after > COMES && placed) {
                VertexConsumer in = new Under(solid, plane);
                for (int w = 0; w < WHEELS.length; w++) {
                    wheel(in, cam, plane, w, after);
                }
            }
        }
        if (scene.below() && after > SHUTS) {
            covers(solid, cutout, cam, t, after);
        }
        buffers.endBatch(RenderType.solid());
        buffers.endBatch(RenderType.cutoutMipped());
    }

    /** What the tear throws up: blocks of its own ground, out and back down through the ground they fall on. */
    private static void pieces(VertexConsumer solid, VertexConsumer cutout, Vec3 cam, double t, double dt) {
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
            ClotRenderer.cube(solid, cutout, p.look, x - cam.x, y - cam.y, z - cam.z, p.size, m, 1, light >> 20 & 15, light >> 4 & 15, 0, 0, 1, 0);
        }
    }

    /** The sky under the ground: a pane in every open place, coloured by where the eye looks through it; the sun, clouds. */
    private static void sky(VertexConsumer out, Vec3 cam, double plane, double t, double after) {
        double[] sun = far(300, 90, 330, cam, plane);
        double sl = Math.sqrt(sun[0] * sun[0] + sun[1] * sun[1] + sun[2] * sun[2]);
        for (Cell cell : cells) {
            double grown = Double.isNaN(cell.opened) ? 0 : NineWaves.smooth((t - cell.opened) / 0.3);
            if (grown <= 0) {
                continue;
            }
            double x = cell.x + 0.5 - cam.x, z = cell.z + 0.5 - cam.z, r = 0.5 * grown;
            for (int c = 0; c < 4; c++) {
                double px = x + (c == 0 || c == 1 ? -r : r), pz = z + (c == 0 || c == 3 ? -r : r);
                double cos = (px * sun[0] + plane * sun[1] + pz * sun[2]) / (sl * Math.sqrt(px * px + plane * plane + pz * pz));
                paint(out, px, plane, pz, Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos)))));
            }
        }
        if (!placed) {
            return;
        }
        // The sun, a square as ever, and round it a paler one.
        VertexConsumer in = new Under(out, plane);
        for (double[] square : new double[][]{{44, 255, 249, 226}, {31, 255, 255, 250}}) {
            double lift = square[0] < 40 ? 3 : 0;
            for (int c = 0; c < 4; c++) {
                in.addVertex((float) (sun[0] + (c < 2 ? -square[0] : square[0])), (float) (sun[1] + lift),
                        (float) (sun[2] + (c == 0 || c == 3 ? -square[0] : square[0]))).setColor((int) square[1], (int) square[2], (int) square[3], 255);
            }
        }
        for (int i = 0; i < 15; i++) {
            // The game's own clouds, far below: patches of flat boxes, all drifting one way.
            double deep = 150 + 60 * unit(i, 11), across = (unit(i, 12) - 0.25) * 330, on = ((unit(i, 13) + after * 0.01) % 1 - 0.5) * 420;
            double[] at = far(across, on, deep, cam, plane);
            for (int c = 0; c < 24; c++) {
                int cx = c % 6 - 3, cz = c / 6 - 2;
                if (unit(i * 24 + c, 14) < 0.85 - 0.11 * (Math.abs(cx + 0.5) + 1.6 * Math.abs(cz + 0.5))) {
                    box(in, at[0] + 9 * cx, at[1] - 5, at[2] + 9 * cz, at[0] + 9 * cx + 9, at[1], at[2] + 9 * cz + 9);
                }
            }
        }
    }

    /** A cloud's box seen from above: its top and its sides, as bright as the game's. */
    private static void box(VertexConsumer out, double x0, double y0, double z0, double x1, double y1, double z1) {
        quad(out, 255, 255, 255, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
        double x = x0 > 0 ? x0 : x1, z = z0 > 0 ? z0 : z1;
        if (x0 > 0 || x1 < 0) {
            quad(out, 214, 220, 240, x, y0, z0, x, y0, z1, x, y1, z1, x, y1, z0);
        }
        if (z0 > 0 || z1 < 0) {
            quad(out, 196, 206, 234, x0, y0, z, x1, y0, z, x1, y1, z, x0, y1, z);
        }
    }

    private static void quad(VertexConsumer out, int r, int g, int b, double... p) {
        for (int c = 0; c < 12; c += 3) {
            out.addVertex((float) p[c], (float) p[c + 1], (float) p[c + 2]).setColor(r, g, b, 255);
        }
    }

    /** Cream round the sun, rose, then a pale blue: the big creature's place. */
    private static void paint(VertexConsumer out, double x, double y, double z, double angle) {
        double[] g = tone(TONES, angle);
        out.addVertex((float) x, (float) y, (float) z).setColor((int) g[0], (int) g[1], (int) g[2], 255);
    }

    /** A place under the bottom, from the camera: {@code across} the rift away from the viewer's side, {@code on} along it. */
    private static double[] far(double across, double on, double deep, Vec3 cam, double plane) {
        double a = -side * across, l = along + on;
        return new double[]{scene.x() + 0.5 + a * uz + l * ux - cam.x, plane - deep, scene.z() + 0.5 - a * ux + l * uz - cam.z};
    }

    /**
     * One of the wheels, lying under the rift: three courses of blocks, the middle one gold, set with eyes. It comes
     * rolling along under the rift, slows, and stands as its eyes, opened one after another, have all found the viewer.
     */
    private static void wheel(VertexConsumer out, Vec3 cam, double plane, int w, double after) {
        double[] it = WHEELS[w], m = new double[9];
        double r = it[0], size = it[1], come = NineWaves.smooth((after - COMES) / (FINDS - COMES - 0.4));
        double turn = it[6] + it[3] * (after < FINDS ? after : FINDS + 0.7 * (1 - Math.exp(-(after - FINDS) / 0.7))) + 1.6 * (w == 0 ? 1 : -1) * (1 - come);
        double[] c = far(24, -170 * (1 - come) * (1 - 0.25 * w), it[4] + 3 * Math.sin(0.8 * after + w), cam, plane);
        // Its axis, all but upright, wandering.
        double tilt = it[5], way = 0.35 * after + 2.1 * w, nx = tilt * Math.cos(way), ny = 1, nz = tilt * Math.sin(way), nl = Math.sqrt(nx * nx + 1 + nz * nz);
        nx /= nl;
        ny /= nl;
        nz /= nl;
        double al = Math.hypot(ny, nx), ax = ny / al, ay = -nx / al, bx = ny * 0 - nz * ay, by = nz * ax, bz = nx * ay - ny * ax;
        int eyes = (int) it[2], slots = (int) (2 * Math.PI * (r - 1.1 * size) / (1.12 * size) / eyes) * eyes;
        for (int i = 0; i < slots; i++) {
            double near = Math.IEEEremainder(2 * Math.PI * i / slots, 2 * Math.PI / eyes) * r;
            if (Math.abs(near) < 1.4 * size) {
                continue;
            }
            double a = turn + 2 * Math.PI * i / slots, cos = Math.cos(a), sin = Math.sin(a);
            double ox = cos * ax + sin * bx, oy = cos * ay + sin * by, oz = cos * 0 + sin * bz;
            m[0] = -sin * ax + cos * bx;
            m[3] = -sin * ay + cos * by;
            m[6] = cos * bz;
            m[1] = nx;
            m[4] = ny;
            m[7] = nz;
            m[2] = ox;
            m[5] = oy;
            m[8] = oz;
            for (int row = -1; row <= 1; row++) {
                double q = r + 1.13 * size * row;
                ClotRenderer.cube(out, out, row == 0 ? gold : unit(i * 3 + row, 21 + w) < 0.5 ? white : raw, c[0] + ox * q, c[1] + oy * q, c[2] + oz * q,
                        size * (row == 0 ? 1 : 0.9), m, 1, 15, 15, 0, 0, 1, 0, 0.7, 1);
            }
        }
        for (int i = 0; i < eyes; i++) {
            double a = turn + 2 * Math.PI * i / eyes, cos = Math.cos(a), sin = Math.sin(a);
            eye(out, cam, plane, i + 10 * w, eyes, after, c[0] + (cos * ax + sin * bx) * r, c[1] + (cos * ay + sin * by) * r, c[2] + sin * bz * r, 2 * size, m);
        }
    }

    /** An eye, its face toward the viewer: shut as it comes, then glancing about, then on them and wide. */
    private static void eye(VertexConsumer out, Vec3 cam, double plane, int n, int eyes, double after, double x, double y, double z, double size, double[] m) {
        double l = Math.sqrt(x * x + y * y + z * z), fx = -x / l, fy = -y / l, fz = -z / l, h = Math.hypot(fy, fz);
        // Local z toward the viewer, x level with the world's.
        double rx = h, ry = -fx * fy / h, rz = -fx * fz / h;
        m[0] = rx;
        m[3] = ry;
        m[6] = rz;
        m[2] = fx;
        m[5] = fy;
        m[8] = fz;
        m[1] = fy * rz - fz * ry;
        m[4] = fz * rx - fx * rz;
        m[7] = fx * ry - fy * rx;
        ClotRenderer.cube(out, out, white, x, y, z, size, m, 1, 15, 15, 0, 0, 1, 0, 0.7, 1);
        double open = NineWaves.smooth((after - WAKES - 1.3 * unit(n, 1)) / 0.35), found = NineWaves.smooth((after - FINDS - 0.35 * unit(n, 2)) / 0.16);
        double blink = (after - WAKES) / (1.3 + unit(n, 3)) + unit(n, 4);
        blink = found > 0 ? 1 : (blink - Math.floor(blink)) * 1.6;
        open *= 1 - NineWaves.smooth(blink / 0.07) * (1 - NineWaves.smooth((blink - 0.14) / 0.09));
        open *= 1 - NineWaves.smooth((after - SHUT + 0.75) / 0.2);
        double glance = after * 1.7 + 7 * unit(n, 5), k = NineWaves.smooth((glance - Math.floor(glance)) / 0.12);
        int g = (int) Math.floor(glance);
        double px = 0.17 * (1 - found) * (2 * (unit(n + 37 * (g - 1), 6) * (1 - k) + unit(n + 37 * g, 6) * k) - 1) * size;
        double py = 0.17 * (1 - found) * (2 * (unit(n + 37 * (g - 1), 7) * (1 - k) + unit(n + 37 * g, 7) * k) - 1) * size;
        set(out, iris, x, y, z, px, py, size, 0.62, 0.03, open, m);
        set(out, black, x, y, z, px, py, size, 0.28 + 0.1 * found, 0.055, open, m);
        if (after > FINDS && after < SHUTS && y < plane) {
            // Where on the bottom this eye is seen: the one nearest the viewer's feet is the last to be covered.
            double kx = plane / y, qx = x * kx, qz = z * kx;
            double was = Double.isNaN(lastX) ? Double.MAX_VALUE : Math.hypot(lastX - cam.x, lastZ - cam.z);
            if (Math.hypot(qx, qz) < was - 0.5 && over(cam.x + qx, cam.z + qz)) {
                lastX = cam.x + qx;
                lastZ = cam.z + qz;
            }
        }
    }

    /** Whether the bottom is open at the place and all round it. */
    private static boolean over(double x, double z) {
        int seen = 0;
        for (Cell cell : cells) {
            if (!Double.isNaN(cell.opened) && Math.abs(cell.x + 0.5 - x) < 1.6 && Math.abs(cell.z + 0.5 - z) < 1.6) {
                seen++;
            }
        }
        return seen >= 9;
    }

    /** A block set in the eye's face, standing a little out of it; shut, it is drawn wholly in. */
    private static void set(VertexConsumer out, List<ClotRenderer.Mesh> look, double x, double y, double z, double px, double py, double size,
                            double across, double stands, double open, double[] m) {
        if (open < 0.03) {
            return;
        }
        double in = size * (0.5 + stands - across * open / 2);
        ClotRenderer.cube(out, out, look, x + m[0] * px + m[1] * py + m[2] * in, y + m[3] * px + m[4] * py + m[5] * in,
                z + m[6] * px + m[7] * py + m[8] * in, size * across * open, m, 1, 15, 15, 0, 0, 1, 0, 0.4, 1);
    }

    /** The bottom growing over: a block of what stood there comes up in each place; once all is shut the crust falls in. */
    private static void covers(VertexConsumer solid, VertexConsumer cutout, Vec3 cam, double t, double after) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < cells.size(); i++) {
            Cell cell = cells.get(i);
            double up = Double.isNaN(cell.shuts) || Double.isNaN(cell.opened) ? 0 : NineWaves.smooth((t - cell.shuts) / 0.35);
            double falls = after - FALLS - 1.1 * unit(i, 9), down = falls > 0 ? GRAVITY / 2 * falls * falls : 0;
            if (up <= 0 || down > 40) {
                continue;
            }
            int light = LevelRenderer.getLightColor(level, at.set(cell.x, (int) bottom + 1, cell.z));
            ClotRenderer.cube(solid, cutout, cell.look, cell.x + 0.5 - cam.x, bottom - 0.55 + up - down - cam.y, cell.z + 0.5 - cam.z, 1, SQUARE,
                    1, light >> 20 & 15, light >> 4 & 15, 0, 0, 1, 0);
        }
    }
}
