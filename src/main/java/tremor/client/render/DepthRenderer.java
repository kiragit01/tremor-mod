package tremor.client.render;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector3f;
import tremor.client.depth.DepthClient;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthMotion;
import tremor.core.depth.DepthRoute;
import tremor.core.depth.DepthShelter;
import tremor.network.TremorDepthPayload;

/**
 * Draws the Depth's creature ({@link DepthBody}, moving by {@link DepthMotion}): every skin cell within sight of the
 * camera is one block model emitted where the cell is now, at any fraction of a block, so its blocks glide; each
 * takes the world's light where it stands (the block light eased across a block along the way it slides), so the body
 * is black in the dark and shows only where the lantern's light falls on it, with no shader of its own. Within a few
 * blocks of the camera the layer under the skin is drawn as well, so the hollow inside never shows.
 * <p>
 * Two skins: {@code eaten}, every cell a block of the wasteland's chaos pool fixed to its place on the body, each
 * changing to another now and then at its own time; and {@code flesh}, the mod's own flesh blocks in patches with scars
 * and seams along the body. The eye ({@link #eye}) is drawn over the skin near the head.
 */
public final class DepthRenderer {
    /** Within this far of the camera (blocks) every face of the skin is drawn, and the layer under it too. */
    private static final double THICK = 6;
    /** Each block of the eaten skin keeps its block for about this long (ticks), between half and one and a half times. */
    private static final double EATEN_TICKS = 100;
    /** Under this block light a copy is drawn darker than the game would, down to nearly black at none. */
    private static final double DARK_BELOW = 5;
    /** Copies outside a cone this wide round the view (cosine of its half angle) are not drawn. */
    private static final double VIEW_COS = Math.cos(Math.toRadians(68));

    private static CompletableFuture<int[][][]> building;
    private static int[][][] slices;
    private static List<VertexList> flesh;
    private static ClientLevel bakedFor;
    /** The iris's place on the eye (eased), how far its pupil is drawn to a slit and how much glint shows, 0..1. */
    private static double irisA, irisB, slit, glint;
    private static long irisAt = -1;
    private static double eyeWidth = DepthBody.EYE_WIDTH;
    private static final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    // This frame's.
    private static ClientLevel level;
    private static double camX, camY, camZ, cu, cv, cw;
    private static int copies, vertices;
    private static List<VertexList> pool;
    private static boolean fleshSkin;
    private static long tick;

    private DepthRenderer() {
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double t = DepthClient.time(partialTick);
        if (!(t >= 0)) {
            irisAt = -1;
            return;
        }
        if (slices == null) {
            // The body's skin is worked out once, away from the render thread (a second or so); until then the
            // body lies beyond sight anyway.
            if (building == null) {
                building = CompletableFuture.supplyAsync(DepthBody::build);
            }
            if (!building.isDone()) {
                return;
            }
            slices = building.join();
        }
        long start = System.nanoTime();
        level = Minecraft.getInstance().level;
        bake(level);
        TremorDepthPayload s = DepthClient.state();
        double vis = s.visibility();
        double hx = DepthMotion.headX(t, s.x()), ay = DepthMotion.axisY(t, s.y()), az = DepthMotion.axisZ(t, s.z(), vis);
        Vec3 cam = event.getCamera().getPosition();
        camX = cam.x;
        camY = cam.y;
        camZ = cam.z;
        cu = hx - camX;
        cv = camY - ay;
        cw = camZ - az;
        Vector3f look = event.getCamera().getLookVector();
        fleshSkin = s.skin() == TremorDepthPayload.FLESH;
        pool = fleshSkin ? flesh : DeformationRenderer.chaosPool(level);
        tick = level.getGameTime();
        copies = 0;
        vertices = 0;
        double lid = DepthMotion.eyeLid(t);
        eyeWidth = s.eye();
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        double vis2 = vis * vis, thick2 = THICK * THICK;
        int from = Math.max(0, (int) Math.floor(cu - vis)), to = Math.min(DepthBody.LENGTH - 1, (int) Math.ceil(cu + vis));
        for (int i = from; i <= to; i++) {
            double x = cu - i - 0.5; // the cell's middle from the camera, across the world's x
            int[][] slice = slices[i];
            for (int layer = 0; layer < 2; layer++) {
                for (int p : slice[layer]) {
                    int j = DepthBody.j(p), k = DepthBody.k(p);
                    double y = j + 0.5 - cv, z = k + 0.5 - cw;
                    double d2 = x * x + y * y + z * z;
                    if (d2 > (layer == 0 ? vis2 : thick2)) {
                        continue;
                    }
                    double d = Math.sqrt(d2), ahead = x * look.x() + y * look.y() + z * look.z();
                    if (ahead < d * VIEW_COS - 2) {
                        continue;
                    }
                    boolean window = (k == DepthBody.EYE_K || k == DepthBody.EYE_K + 1) && inEye(i, j, 0);
                    if (window) {
                        continue; // the lids are drawn with the eye, and nothing stands behind them but the eye
                    }
                    // Round the window the skin is a socket: its sides toward the eye show once the lids part.
                    boolean rim = lid > 0.02 && k == DepthBody.EYE_K && inEye(i, j, 1.5);
                    int hidden = d2 < thick2 || rim ? 0 : ~DepthBody.open(p) & 63;
                    emit(out, skin(i, j, k), x - 0.5, y - 0.5, z - 0.5, hidden, 0);
                }
            }
        }
        double ex = cu - DepthBody.EYE_U, ey = -cv, ez = DepthBody.EYE_K - cw;
        boolean eyeInSight = ex * ex + ey * ey + ez * ez < (vis + 10) * (vis + 10);
        if (eyeInSight) {
            lids(out, lid);
        }
        buffers.endBatch(RenderType.solid());
        if (eyeInSight) {
            eye();
        } else {
            irisAt = -1;
        }
        route(event.getCamera(), t);
        RenderStats.record(System.nanoTime() - start, copies, vertices);
    }

    private static final ResourceLocation GLOW = tex("glow");
    /** The shelters' light: warm, faint. */
    private static final float WARM_R = 1.0f, WARM_G = 0.68f, WARM_B = 0.36f;
    /** How long the route takes to come out of the dark once the first frame is over (seconds). */
    private static final double ROUTE_FADE = 3;

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /**
     * The route as the client draws it, after the first frame: each shelter's faint warm light, a small bright core in
     * its pocket and soft glows round it, the widest twice as wide as the shell, so the dark shell stands against it
     * from any side; seen as far as the fog lets it.
     */
    private static void route(net.minecraft.client.Camera camera, double t) {
        DepthRoute r = DepthClient.route();
        if (r == null || t < DepthMotion.END) {
            return;
        }
        double show = smooth((t - DepthMotion.END) / ROUTE_FADE);
        Vector3f left = camera.getLeftVector(), up = camera.getUpVector();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer out = buffers.getBuffer(RenderType.entityTranslucentEmissive(GLOW));
        for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
            double alive = show;
            if (alive <= 0.003) {
                continue;
            }
            double x = Math.floor(r.x(i)) + DepthShelter.POCKET_X - camX, y = Math.floor(r.y(i)) + DepthShelter.POCKET_Y
                    + 0.3 - camY, z = Math.floor(r.z(i)) + DepthShelter.POCKET_Z - camZ;
            // A slow uneven breathing of the light, each its own.
            double breath = 0.9 + 0.1 * Math.sin(t * 1.3 + i * 2.1) * Math.sin(t * 0.47 + i);
            billboard(out, left, up, x, y, z, 1.1, WARM_R, WARM_G, WARM_B, (float) (0.9 * alive * breath));
            billboard(out, left, up, x, y, z, 7, WARM_R, WARM_G * 0.9f, WARM_B * 0.8f, (float) (0.5 * alive * breath));
            billboard(out, left, up, x, y, z, 17, WARM_R, WARM_G * 0.85f, WARM_B * 0.7f, (float) (0.5 * alive * breath));
        }
        buffers.endBatch();
        line(r, t, show, buffers, left, up);
        buffers.endBatch();
    }

    /** The line: how far apart its small lights are (blocks), how much it sags in a leg's middle (of the leg's length). */
    private static final double LINE_LIGHTS = 4, SAG = 0.035;

    /**
     * Where the line runs {@code f} of the way along leg {@code leg} (from point {@code leg} of the route, the start or
     * a shelter's mouth, to the next shelter's mouth or the hole): sagging in the middle, swaying slowly across and a
     * little up and down, a wave running along it, fixed at both ends. Into {@code into}, world coordinates.
     */
    private static void linePoint(DepthRoute r, int leg, double f, double t, double[] into) {
        double[] a = lineEnd(r, leg), b = lineEnd(r, leg + 1);
        double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2], len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double hold = 4 * f * (1 - f);
        double sway = hold * (0.55 * Math.sin(2 * Math.PI * t / 9.0 + leg * 1.7 - f * 3)
                + 0.25 * Math.sin(2 * Math.PI * t / 5.3 + leg - f * 7));
        double bob = hold * 0.25 * Math.sin(2 * Math.PI * t / 7.1 + leg * 0.9 - f * 4);
        double flat = Math.max(1e-6, Math.hypot(dx, dz)), sx = -dz / flat, sz = dx / flat;
        into[0] = a[0] + dx * f + sx * sway;
        into[1] = a[1] + dy * f - SAG * len * hold + bob;
        into[2] = a[2] + dz * f + sz * sway;
    }

    /** Where the line is tied at point {@code i} of the route: the start, under a shelter's mouth, the hole. */
    private static double[] lineEnd(DepthRoute r, int i) {
        if (i == 0 || i == r.hole()) {
            return new double[]{r.x(i), r.y(i), r.z(i)};
        }
        return new double[]{Math.floor(r.x(i)) + DepthShelter.MOUTH_X, Math.floor(r.y(i)) + DepthShelter.MOUTH_Y - 1.5,
                Math.floor(r.z(i)) + DepthShelter.MOUTH_Z};
    }

    /**
     * The line from the start through every shelter to the hole, drawn by the client alone: a thin faint rope (the
     * game's line, a couple of pixels wide whatever the distance) with a small dim light every {@link #LINE_LIGHTS}
     * blocks, only within sight. Behind the creature's head nothing of it is left.
     */
    private static void line(DepthRoute r, double t, double show, MultiBufferSource.BufferSource buffers,
                             Vector3f left, Vector3f up) {
        double reach = DepthClient.state().visibility() + 4, reach2 = reach * reach;
        double eaten = DepthClient.eatenTo(t);
        VertexConsumer rope = buffers.getBuffer(RenderType.lines());
        int ropeColour = net.minecraft.util.FastColor.ARGB32.colorFromFloat((float) (0.5 * show), 0.5f, 0.47f, 0.4f);
        double[] p = new double[3], q = new double[3];
        for (int leg = 0; leg + 1 < r.count(); leg++) {
            double len = r.s(leg + 1) - r.s(leg);
            int steps = (int) Math.ceil(len);
            linePoint(r, leg, 0, t, p);
            for (int n = 1; n <= steps; n++) {
                double f = (double) n / steps;
                linePoint(r, leg, f, t, q);
                double along = r.s(leg) + len * f;
                double px = p[0] - camX, py = p[1] - camY, pz = p[2] - camZ;
                if (along - len / steps >= eaten && px * px + py * py + pz * pz < reach2) {
                    float nx = (float) (q[0] - p[0]), ny = (float) (q[1] - p[1]), nz = (float) (q[2] - p[2]);
                    float nl = (float) Math.max(1e-6, Math.sqrt(nx * nx + ny * ny + nz * nz));
                    rope.addVertex((float) px, (float) py, (float) pz).setColor(ropeColour).setNormal(nx / nl, ny / nl, nz / nl);
                    rope.addVertex((float) (q[0] - camX), (float) (q[1] - camY), (float) (q[2] - camZ)).setColor(ropeColour)
                            .setNormal(nx / nl, ny / nl, nz / nl);
                }
                double[] swap = p;
                p = q;
                q = swap;
            }
        }
        buffers.endBatch(RenderType.lines());
        VertexConsumer glows = buffers.getBuffer(RenderType.entityTranslucentEmissive(GLOW));
        for (int leg = 0; leg + 1 < r.count(); leg++) {
            double len = r.s(leg + 1) - r.s(leg);
            for (double d = LINE_LIGHTS / 2; d < len - 1; d += LINE_LIGHTS) {
                if (r.s(leg) + d < eaten) {
                    continue;
                }
                linePoint(r, leg, d / len, t, p);
                double x = p[0] - camX, y = p[1] - camY, z = p[2] - camZ;
                if (x * x + y * y + z * z > reach2) {
                    continue;
                }
                // Each light flickers a little at its own pace, never out.
                double flicker = 0.85 + 0.15 * Math.sin(t * 2.3 + d * 1.7 + leg);
                billboard(glows, left, up, x, y, z, 0.16, 1.0f, 0.86f, 0.62f, (float) (0.95 * show * flicker));
                billboard(glows, left, up, x, y, z, 0.8, 1.0f, 0.8f, 0.55f, (float) (0.2 * show * flicker));
            }
        }
    }

    /** A square facing the camera, {@code size} wide, its middle at {@code (x, y, z)} from the camera. */
    private static void billboard(VertexConsumer out, Vector3f left, Vector3f up, double x, double y, double z,
                                  double size, float r, float g, float b, float a) {
        float h = (float) size / 2;
        float lx = left.x() * h, ly = left.y() * h, lz = left.z() * h, ux = up.x() * h, uy = up.y() * h, uz = up.z() * h;
        int colour = net.minecraft.util.FastColor.ARGB32.colorFromFloat(a, r, g, b);
        float cx = (float) x, cy = (float) y, cz = (float) z;
        glowVertex(out, cx + lx + ux, cy + ly + uy, cz + lz + uz, colour, 0, 0);
        glowVertex(out, cx + lx - ux, cy + ly - uy, cz + lz - uz, colour, 0, 1);
        glowVertex(out, cx - lx - ux, cy - ly - uy, cz - lz - uz, colour, 1, 1);
        glowVertex(out, cx - lx + ux, cy - ly + uy, cz - lz + uz, colour, 1, 0);
    }

    private static void glowVertex(VertexConsumer out, float x, float y, float z, int colour, float u, float v) {
        out.addVertex(x, y, z, colour, u, v, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, 0xF000F0,
                0, 1, 0);
    }

    /** One copy, its middle at {@code (x, y, z) + 0.5} from the camera, at the light there (at least {@code minBlock}). */
    private static void emit(VertexConsumer out, VertexList mesh, double x, double y, double z, int hidden, int minBlock) {
        int light = light(x + 0.5, y + 0.5, z + 0.5, minBlock);
        // The game's darkest light still shows a block faintly; the creature is to be black where nothing lights it,
        // so a copy's colour fades toward black as the block light at it goes below DARK_BELOW.
        float shade = (float) Math.min(1, 0.1 + 0.9 * (light & 0xFFFF) / (DARK_BELOW * 16.0));
        vertices += mesh.emitLit(out, (float) x, (float) y, (float) z, hidden, light, shade);
        copies++;
    }

    /**
     * The world's light at a copy's middle (from the camera): the block light eased between the two blocks it lies
     * across along x (the way the body slides), so a sliding copy's light glides with it instead of stepping.
     */
    private static int light(double x, double y, double z, int minBlock) {
        double wx = camX + x - 0.5;
        int bx = (int) Math.floor(wx), by = (int) Math.floor(camY + y), bz = (int) Math.floor(camZ + z);
        double f = wx - bx;
        pos.set(bx, by, bz);
        int b0 = level.getBrightness(LightLayer.BLOCK, pos), sky = level.getBrightness(LightLayer.SKY, pos);
        pos.set(bx + 1, by, bz);
        int b1 = level.getBrightness(LightLayer.BLOCK, pos);
        int block = (int) Math.round((b0 + (b1 - b0) * f) * 16);
        return Math.max(block, minBlock * 16) | sky << 20;
    }

    /** The mesh of skin cell {@code (i, j, k)} in the look in use. */
    private static VertexList skin(int i, int j, int k) {
        if (fleshSkin) {
            return flesh.get(fleshKind(i, j, k));
        }
        double period = EATEN_TICKS * (0.5 + unit(i, j, k, 1));
        long slot = (long) Math.floor((tick + period * unit(i, j, k, 2)) / period);
        return pool.get((int) (unit(i * 31 + (int) slot, j, k, 3 + (int) (slot >>> 16)) * pool.size()));
    }

    /**
     * Which flesh a cell is of: four kinds in broad patches over the body, and the scar (the last) along a few seams
     * running down it and a few rings round it, each a cell or so wide.
     */
    private static int fleshKind(int i, int j, int k) {
        double u = i + 0.5, theta = Math.atan2(j + 0.5, k + 0.5), s = theta * DepthBody.RADIUS;
        double seam = Math.sin(5 * theta + u / 80 + 0.3 * Math.sin(u / 13));
        double ring = Math.sin(Math.PI * u / 53 + 0.5 * Math.sin(2 * theta));
        if (Math.abs(seam) < 0.02 || Math.abs(ring) < 0.03 && unit(i / 9, (int) Math.floor(s / 9), 0, 4) < 0.6) {
            return 4;
        }
        double n = Math.sin(u / 23 + 1.3 * Math.sin(s / 31)) + Math.sin(s / 19 + 0.7 * Math.sin(u / 17))
                + 0.5 * Math.sin((u + s) / 9.0);
        int kind = (int) Math.floor((n + 2.5) / 5 * 4 + (unit(i, j, k, 5) - 0.5) * 0.6);
        return Math.max(0, Math.min(3, kind));
    }

    /** Whether cell {@code (i, j)} lies within the eye's almond window grown by {@code grow} blocks. */
    private static boolean inEye(int i, int j, double grow) {
        double a = Math.abs(i + 0.5 - DepthBody.EYE_U), b = Math.abs(j + 0.5);
        return b < DepthBody.eyeHalf(Math.max(0, a - grow), eyeWidth) + grow;
    }

    /**
     * The lids: the skin cells over the eye's almond window, the upper lid above its middle line and the lower below.
     * Each slides away from the middle along the body's surface by {@code lid} in the eye's middle and less toward its
     * corners, so the window opens as an almond from the middle outward; sliding over the skin round it, each is lifted
     * a little off it. Shut, the two rows along the middle line are sunk a little: a faint crease.
     */
    private static void lids(VertexConsumer out, double lid) {
        double half = eyeWidth / 2, h = eyeWidth * 7 / 24;
        for (int i = (int) Math.floor(DepthBody.EYE_U - half); i < DepthBody.EYE_U + half; i++) {
            double a = i + 0.5 - DepthBody.EYE_U;
            double away = lid * Math.max(0, DepthBody.eyeHalf(a, eyeWidth)) / h;
            for (int j = (int) Math.floor(-h); j < h; j++) {
                if (!inEye(i, j, 0)) {
                    continue;
                }
                boolean upper = j >= 0;
                double crease = (j == 0 || j == -1) ? 0.06 * Math.max(0, 1 - lid / 0.3) : 0;
                double lift = Math.min(0.08, 0.04 * away) + 0.003 * Math.abs(j + 0.5);
                emit(out, skin(i, j, DepthBody.EYE_K), cu - i - 1, j + (upper ? away : -away) - cv,
                        DepthBody.EYE_K - cw + crease - lift, lid > 0.02 ? DepthBody.SOUTH : ~DepthBody.NORTH & 63, 0);
            }
        }
    }

    private static final ResourceLocation SCLERA = tex("eye_sclera"), WIDE = tex("eye_iris_wide"),
            SLIT = tex("eye_iris_slit"), GLINT = tex("eye_glint");
    /** The eye's own faint glow: never darker than this block light, about a third of full. */
    private static final int EYE_GLOW = 5;
    /** The block light on the eye that counts as the lantern's beam on it. */
    private static final int BEAM_ON = 9;

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "textures/entity/depth/" + name + ".png");
    }

    /**
     * The eye behind the lids: flat textured quads set into the body's side at 16 pixels a block, fixed in the body's
     * space. The sclera ({@code eyeWidth} by 7/12 of it) lies a block in, at the back of the skin, so the skin's edge
     * stands round it like a socket; the iris (half as wide, square) just in front of it slides toward the camera, eased,
     * up to 2 blocks sideways and 0.8 up or down; its pupil is wide in the dark and draws to a slit when the lantern's
     * beam falls on the eye (over 0.4 s; it widens again over 1.5 s), the two iris pictures blended; a glint on the iris
     * shows while the beam is on it. Lit by the world's light where the eye is, never darker than {@link #EYE_GLOW}.
     */
    private static void eye() {
        double scale = eyeWidth / DepthBody.EYE_WIDTH;
        double w = eyeWidth, h = eyeWidth * 7 / 12, plane = DepthBody.EYE_K + 1;
        // The light just in front of the eye.
        pos.set((int) Math.floor(camX + cu - DepthBody.EYE_U), (int) Math.floor(camY - cv),
                (int) Math.floor(camZ + DepthBody.EYE_K - 1 - cw));
        int block = level.getBrightness(LightLayer.BLOCK, pos), sky = level.getBrightness(LightLayer.SKY, pos);
        int light = Math.max(block, EYE_GLOW) << 4 | sky << 20;
        boolean beam = block >= BEAM_ON;
        long now = System.nanoTime();
        double dt = irisAt < 0 ? 0 : Math.min(0.5, (now - irisAt) / 1e9);
        slit = Math.max(0, Math.min(1, slit + (beam ? dt / 0.4 : -dt / 1.5)));
        glint = Math.max(0, Math.min(1, glint + (beam ? dt / 0.15 : -dt / 0.3)));
        // Toward the camera: along the body (+u runs against the world's x) and up.
        double tx = -(cu - DepthBody.EYE_U), ty = cv, tz = DepthBody.EYE_K - cw;
        double len = Math.max(1e-6, Math.sqrt(tx * tx + ty * ty + tz * tz));
        double toA = Math.max(-2, Math.min(2, tx / len * 4)) * scale, toB = Math.max(-0.8, Math.min(0.8, ty / len * 3)) * scale;
        if (irisAt < 0) {
            irisA = toA;
            irisB = toB;
        } else {
            double k = 1 - Math.exp(-dt / 0.3);
            irisA += (toA - irisA) * k;
            irisB += (toB - irisB) * k;
        }
        irisAt = now;
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        quad(buffers.getBuffer(RenderType.entityCutoutNoCull(SCLERA)), DepthBody.EYE_U, 0, w, h, plane, light, 1);
        double iw = w / 2;
        quad(buffers.getBuffer(RenderType.entityCutoutNoCull(WIDE)), DepthBody.EYE_U + irisA, irisB, iw, iw,
                plane - 0.02, light, 1);
        buffers.endBatch();
        if (slit > 0.01) {
            quad(buffers.getBuffer(RenderType.entityTranslucent(SLIT)), DepthBody.EYE_U + irisA, irisB, iw, iw,
                    plane - 0.03, light, (float) slit);
        }
        if (glint > 0.01) {
            double g = 0.5 * scale;
            quad(buffers.getBuffer(RenderType.entityTranslucent(GLINT)), DepthBody.EYE_U + irisA + 1.0 * scale
                    - 0.5 * tx / len * scale, irisB + 1.25 * scale, g, g, plane - 0.04, 0xF000F0, (float) glint);
        }
        buffers.endBatch();
    }

    /**
     * A textured quad in the body's space, its middle at {@code (u, v)} on the plane {@code w}, {@code width} along the
     * body and {@code height} up, facing the player's side: seen from there (looking toward +z) the body's low u, the
     * world's +x, is on the left, where the picture's left edge goes.
     */
    private static void quad(VertexConsumer out, double u, double v, double width, double height, double w, int light,
                             float alpha) {
        float z = (float) (w - cw);
        float xl = (float) (cu - (u - width / 2)), xr = (float) (cu - (u + width / 2));
        float yb = (float) (v - height / 2 - cv), yt = (float) (v + height / 2 - cv);
        vertex(out, xl, yt, z, 0, 0, light, alpha);
        vertex(out, xl, yb, z, 0, 1, light, alpha);
        vertex(out, xr, yb, z, 1, 1, light, alpha);
        vertex(out, xr, yt, z, 1, 0, light, alpha);
    }

    private static void vertex(VertexConsumer out, float x, float y, float z, float tu, float tv, int light, float alpha) {
        out.addVertex(x, y, z, net.minecraft.util.FastColor.ARGB32.colorFromFloat(alpha, 1, 1, 1), tu, tv,
                net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, light, 0, 0, -1);
    }

    /** The meshes of the flesh, baked once per level. */
    private static void bake(ClientLevel level) {
        if (bakedFor == level && flesh != null) {
            return;
        }
        bakedFor = level;
        flesh = new ArrayList<>();
        for (var block : tremor.block.TremorBlocks.DEPTH_FLESH) {
            flesh.add(DeformationRenderer.bakeSolid(level, block.get().defaultBlockState()));
        }
    }

    /** A hash of a cell and a number, 0..1. */
    private static double unit(int i, int j, int k, int n) {
        long h = i * 0x9E3779B97F4A7C15L ^ j * 0xC2B2AE3D27D4EB4FL ^ k * 0x165667B19E3779F9L ^ n * 0xD6E8FEB86659FD93L;
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h >>> 11) * 0x1.0p-53;
    }
}
