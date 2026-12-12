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
import tremor.core.depth.DepthChase;
import tremor.core.depth.DepthFilm;
import tremor.core.depth.DepthLook;
import tremor.core.depth.DepthMotion;
import tremor.core.depth.DepthRoute;
import tremor.core.depth.DepthShelter;
import tremor.core.depth.DepthUnseen;
import tremor.core.depth.DepthWall;
import tremor.network.TremorDepthPayload;

/**
 * Draws the Depth's creature ({@link DepthBody}, moving by {@link DepthMotion}): every skin cell within sight of the
 * camera is one block model emitted where the cell is now, at any fraction of a block, so its blocks glide; each
 * takes the world's light where it stands (the block light eased across a block along the way it slides), so the body
 * is black in the dark and shows only where the lantern's light falls on it, with no shader of its own. Within a few
 * blocks of the camera the layer under the skin is drawn as well, so the hollow inside never shows, and farther its
 * faces toward the skin, so no crack where the skin turns from one axis to another lets the water show through it.
 * <p>
 * Its skin is the eaten one: every cell a block of the wasteland's chaos pool fixed to its place on the body, each
 * changing to another now and then at its own time, lying smooth, lit smoothly corner by corner and breathing. The eye
 * is the hide itself caving into a funnel that follows the player ({@link #funnel}), the staring eye in it
 * ({@link DepthEyes}); the maw, a ring of teeth with the whirl turning inside them.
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
    private static ClientLevel bakedFor;
    private static final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    // This frame's.
    private static ClientLevel level;
    static double camX, camY, camZ, cu, cv, cw;
    /** The eyes of the player the scene is played round (Subject), in the world and in the body's axes. */
    static double eyeX, eyeY, eyeZ, su, sv, sw;
    /** This frame's copies and vertices; the eye's, teeth's and whirl's cubes add theirs too ({@link DepthEyes#cube}). */
    static int copies, vertices;
    private static List<VertexList> pool;
    /** Each face's unit step in the body's (u, v, w), by the open bits' order (as {@link DepthBody}'s). */
    private static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};
    /** Where the body lies this frame, and the world's axis it moves along most (0 x, 1 y, 2 z). */
    private static DepthChase.Pose pose;
    private static int slideAxis;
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
            funnelAt = Double.NaN;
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
        if (s.tunnels() >= 0 && !DepthClient.hunt().on()) {
            // In the tunnels, the hole's mouth shut behind: the huge creature is gone (the server took it away), and
            // nothing of the first act's route is drawn in there (route).
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        camX = cam.x;
        camY = cam.y;
        camZ = cam.z;
        // Everything of the body is worked out in its own axes round the camera and turned into the world as it is
        // emitted ({@link Turned}): x along it toward the head (-u), y its up, z its side.
        pose = DepthClient.pose(t, partialTick);
        // The body bends through the head's past path and swims (DepthSpine): each slice slides across by its offset.
        DepthClient.bend(pose, t);
        double[] bendV = DepthClient.bendV(), bendW = DepthClient.bendW();
        double[] camera = pose.body(camX, camY, camZ);
        cu = camera[0];
        cv = camera[1];
        cw = camera[2];
        double vis = reach(t), fadeFrom = DepthRenderer.fadeFrom;
        Vector3f lookWorld = event.getCamera().getLookVector();
        Vector3f look = new Vector3f((float) dot(lookWorld, pose.f()), (float) dot(lookWorld, pose.up()),
                (float) dot(lookWorld, pose.side()));
        // The player the scene is played round (Subject): the camera while it is their own eyes, else their eyes and
        // look wherever the view hangs (the third person, a film's camera, a replay's), so the eye opens toward them
        // and their lantern's beam is theirs.
        Minecraft mc = Minecraft.getInstance();
        net.minecraft.world.entity.player.Player who = tremor.client.Subject.of(mc);
        boolean own = who == null || who == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()
                && DepthFilm.camera == null;
        Vec3 eyes = own ? cam : who.getEyePosition(partialTick);
        Vector3f seeLook = own ? lookWorld : who.getViewVector(partialTick).toVector3f();
        eyeX = eyes.x;
        eyeY = eyes.y;
        eyeZ = eyes.z;
        double[] seer = pose.body(eyeX, eyeY, eyeZ);
        su = seer[0];
        sv = seer[1];
        sw = seer[2];
        double[] f = pose.f();
        slideAxis = Math.abs(f[0]) >= Math.abs(f[1]) && Math.abs(f[0]) >= Math.abs(f[2]) ? 0
                : Math.abs(f[2]) >= Math.abs(f[1]) ? 2 : 1;
        view(event.getProjectionMatrix(), event.getModelViewMatrix());
        pool = DeformationRenderer.chaosPool(level);
        tick = tremor.core.depth.DepthFilm.clock >= 0 ? tremor.core.depth.DepthFilm.clock : level.getGameTime();
        copies = 0;
        vertices = 0;
        now = t;
        // A cut in the film (a jump of the scene's time or of the camera, a teleport eased over a tick) is no pop:
        // start the count afresh.
        if (Math.abs(t - popT) > 0.5 || Math.abs(camX - popX) + Math.abs(camY - popY) + Math.abs(camZ - popZ) > 0.4
                || lookWorld.x() * popLookX + lookWorld.y() * popLookY + lookWorld.z() * popLookZ < Math.cos(Math.toRadians(14))) {
            lastAll.clear();
            lastSeen.clear();
        }
        if (countPops && !tremor.core.depth.DepthFilm.pops) {
            lastAll.clear(); // switched off: switched on again, it counts afresh
            lastSeen.clear();
        }
        countPops = tremor.core.depth.DepthFilm.pops;
        popT = t;
        popLookX = lookWorld.x();
        popLookY = lookWorld.y();
        popLookZ = lookWorld.z();
        popX = camX;
        popY = camY;
        popZ = camZ;
        dents.clear();
        boxLight();
        funnel(t, seeLook);
        long mark = part("prepare", start);
        mark = draw(t, partialTick, cam, look, lookWorld, vis, fadeFrom, bendV, bendW, mark);
        countPops();
        mark = part("pop counter", mark);
        route(event.getCamera(), t, partialTick);
        part("route", mark);
        RenderStats.record(System.nanoTime() - start, copies, vertices);
        rehearse(t, partialTick, cam, look, lookWorld, vis, fadeFrom, bendV, bendW);
    }

    /**
     * The eye's first frame froze the game (the owner, 2026-12-04: «фризит когда тварь глаз открывает в глубине с
     * шейдерами... чтоб глаз рендерился чуть преждевременно»): its code had never run, so the JVM's compiled drawing
     * of the body, made without it, was thrown out on the spot and the rest of that frame ran in the interpreter (a
     * frame of 30 ms among ones of 17 under the pack). So while the eye is still shut and the creature comes up in the
     * dark, the body is drawn now and then a second time with the eye open, into nothing: nothing of it is seen and no
     * state of the scene is moved, and the compiled code that draws the opening is ready when it opens.
     */
    private static void rehearse(double t, float partialTick, Vec3 cam, Vector3f look, Vector3f lookWorld, double vis,
                                 double fadeFrom, double[] bendV, double[] bendW) {
        if (funnelOpen > 0 || Double.isNaN(funnelU) || t < DepthMotion.OPEN_AT - REHEARSE_FROM
                || t > DepthMotion.OPEN_AT - REHEARSE_UNTIL || Math.abs(t - rehearsedAt) < REHEARSE_EVERY) {
            return;
        }
        rehearsedAt = t;
        long start = System.nanoTime();
        rehearsing = true;
        try {
            // As half open and as wide open, in turn: every way of its drawing is gone through.
            funnelOpen = ++rehearsals % 2 == 0 ? 1 : 0.35;
            dents.clear();
            draw(t, partialTick, cam, look, lookWorld, vis, fadeFrom, bendV, bendW, start);
            DepthEyes.rehearseGaze(t);
        } finally {
            funnelOpen = 0;
            dents.clear();
            rehearsing = false;
        }
        RenderStats.part("eye rehearsal", System.nanoTime() - start);
    }

    /** Rehearsals of the eye: from this long before it opens until this long before, once every this often (s). */
    private static final double REHEARSE_FROM = 20, REHEARSE_UNTIL = 1.5, REHEARSE_EVERY = 1;
    private static final int REHEARSE_SLICES = 3;
    private static double rehearsedAt = Double.NaN;
    private static int rehearsals;
    /** A rehearsal is drawing ({@link #rehearse}): into nothing, moving no state. */
    static boolean rehearsing;

    /** Takes every vertex and keeps none (a rehearsal's). */
    static final VertexConsumer NOWHERE = new VertexConsumer() {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    };

    /** The body, its eye, maw and tail, as this frame has them; a rehearsal's into nothing ({@link #rehearse}). */
    private static long draw(double t, float partialTick, Vec3 cam, Vector3f look, Vector3f lookWorld, double vis,
                             double fadeFrom, double[] bendV, double[] bendW, long mark) {
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        Turned out = turned(rehearsing ? NOWHERE : buffers.getBuffer(RenderType.solid()));
        boolean shrinking = false;
        big = DepthFilm.maw > 0 ? Math.min(3, DepthFilm.maw) : MAW_SIZE;
        mawRadius = MAW_RADIUS * big;
        mawRings = (int) Math.round(MAW_DEEP * big);
        double mawOpen = maw(partialTick);
        // While it shuts over a caught player the throat and its whirl keep the widest the maw has been (a narrowing
        // throat closed its walls on the player inside it), and the hide closes in behind the teeth as they draw in
        // (below: cut as wide as the throat, the teeth drew in alone and hung in an open hole, the owner, 2026-12-06:
        // «кольцо зубов смыкалось без кожи рядом и будто зубы просто парили»).
        if (!rehearsing) {
            mawWidest = DepthClient.lungeMaw(partialTick) >= 0 || !Double.isNaN(snapAt) ? Math.max(mawWidest, mawOpen) : mawOpen;
        }
        double hole = rehearsing ? 0 : mawWidest;
        double vis2 = vis * vis, thick2 = THICK * THICK;
        deepen(vis);
        double[] f = pose.f(), up = pose.up(), side = pose.side();
        double reach = DepthEyes.reach();
        int from = Math.max(0, (int) Math.floor(cu - vis)), to = Math.min(DepthBody.LENGTH - 1, (int) Math.ceil(cu + vis));
        if (rehearsing) {
            // Only the slices through the eye's middle: its ways of drawing are all there, and a rehearsal costs a few.
            from = Math.max(from, (int) Math.floor(funnelU) - REHEARSE_SLICES);
            to = Math.min(to, (int) Math.floor(funnelU) + REHEARSE_SLICES);
        }
        for (int i = from; i <= to; i++) {
            double x = cu - i - 0.5; // the cell's middle from the camera, across the world's x
            double sy = bendV[i], sz = bendW[i];
            // How far the slices on either side stand across from this one (+u, the west face's way, then -u).
            double westV = i + 1 < DepthBody.LENGTH ? bendV[i + 1] - sy : 0, westW = i + 1 < DepthBody.LENGTH ? bendW[i + 1] - sz : 0;
            double eastV = i > 0 ? bendV[i - 1] - sy : 0, eastW = i > 0 ? bendW[i - 1] - sz : 0;
            double shearMost = Math.max(Math.max(Math.abs(westV), Math.abs(westW)), Math.max(Math.abs(eastV), Math.abs(eastW)));
            boolean sheared = shearMost > 0.02;
            int[][] slice = slices[i];
            boolean nearFunnel = funnelOpen > 0 && Math.abs(i + 0.5 - funnelU) < reach;
            // The slice's cells lie row by row: only the rows within sight of the camera are gone through (those
            // beyond fail the distance below anyway).
            double rows = Math.sqrt(Math.max(0, Math.max(vis2, thick2) - x * x)) + 0.01, row = cv - sy - 0.5;
            int firstRow = asBefore ? Integer.MIN_VALUE : (int) Math.ceil(row - rows),
                    lastRow = asBefore ? Integer.MAX_VALUE : (int) Math.floor(row + rows);
            for (int layer = 0; layer < 2; layer++) {
                int[] cells = slice[layer];
                for (int n = DepthBody.firstRow(cells, firstRow); n < cells.length; n++) {
                    int p = cells[n];
                    int j = DepthBody.j(p), k = DepthBody.k(p);
                    if (j > lastRow) {
                        break;
                    }
                    double y = j + 0.5 - cv + sy, z = k + 0.5 - cw + sz;
                    double d2 = x * x + y * y + z * z;
                    if (d2 > vis2) {
                        continue;
                    }
                    double d = Math.sqrt(d2), ahead = x * look.x() + y * look.y() + z * look.z();
                    if (ahead < d * VIEW_COS - 2) {
                        continue;
                    }
                    if (d > fadeFrom) {
                        // Toward the edge of what is drawn the cell goes into the fog: drawn farther off and as much
                        // larger, about the camera (its copies too), it looks the same but lies deeper in the fog, past
                        // it at the edge. Shrunk to nothing there instead, the far cells came in as an even lattice
                        // of small cubes, seen as the creature loading (the owner, 2026-12-05: «было видно как тварь
                        // прогружается»), most of all head on.
                        out.shrink(0, 0, 0, deeper(d, x * f[1] + y * up[1] + z * side[1], 0));
                        shrinking = true;
                    } else if (shrinking) {
                        out.shrink(0, 0, 0, 1);
                        shrinking = false;
                    }
                    // A cell of the smooth hide whose every copy lies out of view is not worked out at all: its block
                    // is moved by its shift and the breath at most, its column reaches its drop, a bend's sink and a
                    // copy more in. Not near the funnel (a dent reaches deeper) nor where the pop counter counts (a
                    // film's check: it notes every copy within its reach, seen or not).
                    if (layer == 0 && !nearFunnel && (d >= POP_KEPT || !countPops) && !asBefore) {
                        int sm = slice[2][n];
                        if (DepthUnseen.outside(sides, x, y, z, DepthUnseen.OUT + Math.abs(DepthBody.shift(sm))
                                + DepthLook.BREATH_MOST + DepthBody.drop(sm) + shearMost + 1.15)) {
                            continue;
                        }
                    }
                    if (hole > 0 && i < MAW_DEEP) {
                        double mv = j + 0.5, mw = k + 0.5, rho = Math.hypot(mv, mw), lip = rim(Math.atan2(mv, mw), mawOpen) - 0.3;
                        if (rho < lip) {
                            continue;
                        }
                        if (mawOpen < hole && rho < rim(Math.atan2(mv, mw), hole) - 0.3) {
                            // Shutting: the hide closes in behind the teeth, each block of it swelling back from nothing
                            // as the lip passes it, so none pops in.
                            out.shrink(x, y, z, Math.min(1, (rho - lip) / SWELL));
                            shrinking = true;
                        }
                    }
                    double dim = 1;
                    if (layer == 1) {
                        // The layer under the skin, none where the hide caves in: whole near the camera, so the hollow
                        // inside never shows; farther only its faces toward the skin, the only ones a crack in the
                        // shifted skin can bare, flat-lit and darker, a crack's floor, so the water never shows through.
                        if (!nearFunnel || dentOf(i, j, k) < 0.3) {
                            if (d2 < thick2) {
                                emitSmooth(out, skin(i, j, k), x - 0.5, y - 0.5, z - 0.5, 0, 1);
                            } else {
                                emitFlat(out, skin(i, j, k), x - 0.5, y - 0.5, z - 0.5, ~DepthBody.open(p) & 63, dim * UNDER_DIM);
                            }
                        }
                        continue;
                    }
                    double sArc = arc(j, k) * DepthBody.RADIUS;
                    dim *= DepthLook.mottle(i + 0.5, sArc);
                    double dent = nearFunnel ? dentOf(i, j, k) : 0;
                    int sm = slice[2][n], face = DepthBody.face(sm);
                    int[] e = STEP[face];
                    // Each block moves along its own outward axis: onto the smooth surface, with the breath, and in
                    // where the funnel is.
                    double move = DepthBody.shift(sm) + DepthLook.breath(i + 0.5, sArc, t) - dent;
                    if (!DepthBody.drawn(sm)) {
                        // A cell covered along its own axis keeps its place under the others (moved with them), its
                        // open faces only: where the shifted blocks round it part, it fills the gap.
                        move -= DepthBody.shift(sm);
                        int hidden = d2 < thick2 ? 0 : ~DepthBody.open(p) & 63;
                        emitSmooth(out, skin(i, j, k), x - 0.5 - e[0] * move, y - 0.5 + e[1] * move,
                                z - 0.5 + e[2] * move, hidden, dim);
                        continue;
                    }
                    // The deepest the hide sinks beside it (a cell at the rim of a dent, not dented itself, must still
                    // reach down to its sunk neighbour, or the water shows between them).
                    double deepest = dent;
                    if (nearFunnel) {
                        for (int[] a : STEP) {
                            if (a == e || a[0] == -e[0] && a[1] == -e[1] && a[2] == -e[2]) {
                                continue;
                            }
                            deepest = Math.max(deepest, dentOf(i + a[0], j + a[1], k + a[2]));
                        }
                    }
                    boolean dented = Math.abs(dent) > 0.02 || deepest > dent + 0.02;
                    int hidden = d2 < thick2 || dented ? 1 << (face ^ 1) : DepthBody.hidden(sm);
                    // Where the bend sets a neighbouring slice lower along this block's outward axis, the block's side
                    // toward it shows and its column reaches down past it, so the bend opens no slit.
                    int shear = 0;
                    double sink = 0;
                    if (sheared && face < 4) {
                        double west = face < 2 ? e[1] * westV : e[2] * westW, east = face < 2 ? e[1] * eastV : e[2] * eastW;
                        if (west < -0.02) {
                            shear |= DepthBody.WEST;
                            sink = -west;
                        }
                        if (east < -0.02) {
                            shear |= DepthBody.EAST;
                            sink = Math.max(sink, -east);
                        }
                        hidden &= ~shear;
                    }
                    double ox = x - 0.5 - e[0] * move, oy = y - 0.5 + e[1] * move, oz = z - 0.5 + e[2] * move;
                    emitSmooth(out, skin(i, j, k), ox, oy, oz, hidden, dim * fade(dent));
                    boolean counted = d < POP_KEPT, seen = d < POP_SEEN && ahead >= d * POP_COS;
                    if (counted) {
                        note(i, j, k, 0, seen);
                    }
                    // The column: copies inward from the outer block down below the lowest neighbour's outer face
                    // (and one more), however many a steep wall takes, so no gap shows from any side. A copy that
                    // comes or goes does so below that neighbour's face, hidden by it: nothing pops.
                    int sides = DepthBody.lowerSides(sm) | shear;
                    double drop = DepthBody.drop(sm) + sink + 0.15;
                    if (dented) {
                        drop += deepest - dent;
                        sides = 63 & ~(3 << (face & ~1));
                    }
                    if (sides != 0) {
                        int below = 63 & ~sides, steps = (int) Math.ceil(drop);
                        // Lit corner by corner only on the funnel's walls, where the column sides are seen; elsewhere
                        // the copies lie behind their neighbours and a flat light is enough.
                        boolean near = dented;
                        for (int m = 1; m <= steps; m++) {
                            VertexList mesh = skin(i, j, k + 31 * m);
                            // Inward: against the outward step (the emitted x runs against u).
                            double cx = ox + e[0] * m, cy = oy - e[1] * m, cz = oz - e[2] * m;
                            if (counted) {
                                // Seen only while its top stands above the lowest neighbour's outer face.
                                note(i, j, k, m, seen && m < drop - 0.15);
                            }
                            if (near) {
                                emitSmooth(out, mesh, cx, cy, cz, below, dim * fade(dent + m));
                            } else {
                                emit(out, mesh, cx, cy, cz, below, 0, dim);
                            }
                        }
                    }
                }
            }
        }
        out.shrink(0, 0, 0, 1);
        mark = part("skin", mark);
        DepthEyes.solid(out, t);
        mark = part("eye blocks", mark);
        double tip = Math.sqrt(cu * cu + cv * cv + cw * cw);
        int mawVertices = vertices;
        if (hole > 0 && tip < vis + 8 + mawRadius && DepthFilm.maw != 0 && mawSeen()) {
            // The maw goes into the fog with the hide round it, as far off as its tip is: drawn as it was out to 20
            // blocks past the edge, it came at once before its head did (and on LOW hung in the water without it).
            double deep = deeper(tip, cu * f[1] - cv * up[1] - cw * side[1], mawRadius);
            out.shrink(0, 0, 0, deep);
            // Black within a few blocks: a lit funnel of blocks one could name read as cheap.
            mawInside(out, hole, true);
            mark = part("maw throat", mark); // the maw's time by its pieces, for a bench
            // Inside the teeth the whirl turns in the throat as wide as the hole, so it goes on while the teeth alone
            // draw in behind a caught player.
            maelstrom(out, hole, DepthClient.chaseTime(partialTick));
            mark = part("maw whirl", mark);
            if (DepthClient.lungeMaw(partialTick) >= 0) {
                // Rising from below: the teeth alone drawn with the fog held back, so the ring is seen coming.
                buffers.endBatch(RenderType.solid());
                out = turned(buffers.getBuffer(RenderType.solid()));
                out.shrink(0, 0, 0, deep);
                teeth(out, mawOpen, hole, t);
                risingTeeth(buffers, DepthClient.fog());
            } else {
                teeth(out, mawOpen, hole, t);
            }
            out.shrink(0, 0, 0, 1);
        }
        mark = part("maw teeth", mark);
        if (!rehearsing) {
            // The maw's quads in a frame, as a "part" of a bench's breakdown (it prints thousands of them).
            RenderStats.part("maw quads (thousands)", (vertices - mawVertices) / 4 * 1000L);
        }
        if (rehearsing) {
            DepthEyes.texels(t);
            return mark;
        }
        DepthTailRenderer.draw(buffers, t, cam, lookWorld, pose);
        mark = part("tail", mark);
        buffers.endBatch(RenderType.solid());
        mark = part("upload and draw", mark);
        DepthEyes.texels(t);
        mark = part("eye texels", mark);
        return mark;
    }

    /** Notes the time since {@code since} as the part {@code name} of this frame (a bench's breakdown); returns now. */
    private static long part(String name, long since) {
        long now = System.nanoTime();
        if (!rehearsing) {
            RenderStats.part(name, now - since);
        }
        return now;
    }

    static final ResourceLocation GLOW = tex("glow");

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath(tremor.Tremor.MODID, "textures/entity/depth/" + name + ".png");
    }
    /** The shelters' light: warm, faint. */
    private static final float WARM_R = 1.0f, WARM_G = 0.68f, WARM_B = 0.36f;
    /** How long the route takes to come out of the dark once the first frame is over (seconds). */
    private static final double ROUTE_FADE = 3;

    static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /** How near the water's surface and the bottom of the world what is drawn farther off may be put (blocks). */
    private static final double WATER_MARGIN = 6;
    /**
     * How much of the view distance what is drawn farther off may be put out to: past it a shader pack's own fog of the
     * world's edge begins (Complementary's from seven tenths of it), and with it the pack's sky and clouds, which drew
     * cells put out there bright through the water.
     */
    private static final double VIEW_SHARE = 0.68;
    /** This frame's: how many times its distance farther a cell at the edge of what is drawn is put, and the room. */
    private static double farther, over, under, room;

    /**
     * Sets this frame's {@link #deeper}: a cell at the edge of {@code vis} put out to twice the sight past it in a shader
     * pack's own thin fog, to the sight in ours (nothing is seen past it: farther, the far cells were gone well short of
     * the edge, the creature coming out of the dark later than it did on LOW and MEDIUM), but within
     * {@link #VIEW_SHARE} of the view distance, under the water's surface and over the bottom of the world.
     */
    private static void deepen(double vis) {
        room = VIEW_SHARE * Minecraft.getInstance().options.getEffectiveRenderDistance() * 16;
        double sight = DepthClient.fog(), out = DepthClient.packFog() ? vis + 2 * sight : sight;
        farther = Math.max(0, Math.min(out, room) / Math.max(1, vis) - 1);
        over = tremor.depth.Depth.SURFACE_Y - WATER_MARGIN - camY;
        under = camY - WATER_MARGIN;
    }

    /**
     * How many times farther off (and as much larger, about the camera) what lies {@code d} blocks off is drawn: as it
     * is short of where the far cells begin to fade, ever farther toward the edge of what is drawn, and from there on
     * {@code 1 + farther}; but never so far that, lying {@code rise} blocks over the camera in the world and reaching
     * {@code size} blocks round that, it would leave the water or the {@link #room}.
     */
    private static double deeper(double d, double rise, double size) {
        double edge = Math.max(0, Math.min(1, (d - fadeFrom) / Math.max(1e-6, reach - fadeFrom)));
        double most = Math.min(room / Math.max(1, d), rise > 1e-6 ? (over - size) / rise
                : rise < -1e-6 ? (under - size) / -rise : Double.POSITIVE_INFINITY);
        return Math.max(1, Math.min(most, 1 + farther * edge * edge));
    }

    /**
     * This frame's reach of the creature (blocks), and where its far cells begin to go into the fog toward it (the
     * tail's loose blocks to shrink).
     */
    static double reach, fadeFrom = Double.POSITIVE_INFINITY;
    /** Over how far inside the reach a cell comes out of the fog (blocks), at most. */
    private static final double FADE = 16;
    /** How long the reach takes to be let out again after it was pulled in (seconds of the scene). */
    private static final double REACH_EASE = 3;
    /** How far the camera may move in the body's axes in a frame before it counts as a jump (blocks). */
    private static final double JUMP = 20;
    private static double reachEase, reachT = Double.NaN, reachU, reachV, reachW;

    /**
     * How far the creature is drawn this frame. In a shader pack's own fog ({@link DepthClient#packFog}), thinner than
     * ours, twice the visibility, the cells going into the fog over the last {@link #FADE} blocks of it (drawn farther
     * off, to twice the sight past the edge, as large as they look there), so it comes out of the pack's fog with no
     * edge cut. Pulled in to the visibility before the first frame's way is chosen and wherever its course jumps (to
     * the route, a cut of a film), all beyond the old sight as the scene has it, and let out again over
     * {@link #REACH_EASE} seconds, the fading edge going out with it: so no jump is seen either. The fading never
     * reaches into the old sight. Without a pack (or with our fog over it) as before.
     */
    private static double reach(double t) {
        double far = DepthClient.creatureReach(), sight = DepthClient.fog();
        boolean cut = Double.isNaN(reachT) || Math.abs(t - reachT) > 0.5
                || Math.abs(cu - reachU) + Math.abs(cv - reachV) + Math.abs(cw - reachW) > JUMP;
        reachEase = cut || t < tremor.core.depth.DepthMotion.WAY_AT ? 0 : Math.min(1, reachEase + (t - reachT) / REACH_EASE);
        reachT = t;
        reachU = cu;
        reachV = cv;
        reachW = cw;
        if (far < sight) { // the client's cap nearer than one sees: its far cells fade into fog inside it, no cut
            fadeFrom = Math.max(0, far - FADE);
            return reach = far;
        }
        if (!DepthClient.packFog()) {
            fadeFrom = Double.POSITIVE_INFINITY;
            return reach = far;
        }
        reach = sight + (far - sight) * smooth(reachEase);
        fadeFrom = Math.max(sight, reach - FADE);
        return reach;
    }

    /**
     * The route as the client draws it, after the first frame: under each shelter its lantern on a link of chain, where
     * the line is tied, drawn with the fog held back to the edge of sight (so the first shelter's, laid there, is the
     * one thing seen far off, and it comes out of the fog rather than appearing); and the line with its lanterns.
     */
    private static void route(net.minecraft.client.Camera camera, double t, float partialTick) {
        DepthRoute r = DepthClient.route();
        // None once the player has swum into the hole: nothing of it is to be seen from the tunnels (the line's last
        // lantern is fixed to the wall outside). Drawn there against the camera's place as it was in the open water,
        // the rope and a lantern hung in the lamp room by the swimmer wherever they went (the owner).
        if (r == null || t < DepthMotion.END || !DepthClient.routeShown() || DepthClient.state().tunnels() >= 0) {
            if (r == null && firstFor != null) { // the run over: its first shelter's blocks let go
                firstFor = null;
                firstAt.clear();
                firstMeshes.clear();
            }
            return;
        }
        double show = smooth((t - DepthMotion.END) / ROUTE_FADE);
        Vector3f left = camera.getLeftVector(), up = camera.getUpVector();
        // The mod's own buffers: under Iris the game's are drawn later, under the camera's matrix (seen tied to the view).
        MultiBufferSource.BufferSource buffers = DeformationRenderer.buffers();
        buffers.endBatch();
        double vis = DepthClient.fog();
        for (int i = 1; i <= DepthRoute.SHELTERS; i++) {
            double left1 = DepthClient.shelterLeft(i, partialTick);
            if (left1 <= 0) {
                continue;
            }
            double[] lamp = lineEnd(r, i);
            // Once the shelter is eaten its lantern falls away into the maw that took it.
            double fall = 6 * (1 - left1) * (1 - left1);
            lantern(lamp[0], lamp[1] - fall, lamp[2], buffers);
            if (i == 1) {
                firstShelter(r, fall, vis, buffers);
            }
        }
        float fogStart = com.mojang.blaze3d.systems.RenderSystem.getShaderFogStart(),
                fogEnd = com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd();
        // As the route comes out of the dark the held-back fog widens from nothing, so no lantern appears at once.
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart((float) ((vis - LAMP_FADE) * show));
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd((float) ((vis + LAMP_FADE) * show + 0.5));
        buffers.endBatch();
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart(fogStart);
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd(fogEnd);
        // No soft glow in the cave (its lights are the second act's lanterns), and none in the hole: the line's last lantern, fixed to the wall beside it, shows where it is.
        buffers.endBatch();
        line(r, t, show, buffers, left, up, DepthClient.eatenTo(partialTick));
        // The line's lanterns come out of the dark with it too: the fog drawn in close at first.
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart((float) (fogStart * show));
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd((float) (fogEnd * show + 0.5));
        buffers.endBatch();
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart(fogStart);
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd(fogEnd);
    }

    /** The line: how far apart the lanterns hung from it are (blocks), how much it sags in a leg's middle (of its length). */
    private static final double LINE_LIGHTS = 14, SAG = 0.035;
    /** Over how far round the visibility a shelter's lantern comes out of the fog (blocks either way). */
    private static final double LAMP_FADE = 6;
    private static final net.minecraft.world.level.block.state.BlockState LANTERN = net.minecraft.world.level.block.Blocks.LANTERN
            .defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true);
    /** How far across the wall from the hole's mouth the line's last lantern is fixed (blocks). */
    private static final double WALL_LANTERN = 2;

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

    /**
     * What of a route never changes while it lasts, worked out once for it and not for every point of the line every
     * frame (a shelter's chain is found by building the whole shelter again): where the line is tied at each of its
     * points, and the first shelter's lanterns and long chain.
     */
    private static DepthRoute fixedFor;
    private static long fixedSeed;
    private static double[][] ties;
    private static List<int[]> firstCluster;
    private static int[] firstRope;

    private static void fixed(DepthRoute r) {
        long seed = DepthClient.state().seed();
        if (fixedFor == r && fixedSeed == seed) {
            return;
        }
        double[][] to = new double[r.count()][];
        for (int i = 0; i < to.length; i++) {
            to[i] = tie(r, i);
        }
        ties = to;
        double ax = r.x(2) - r.x(0), az = r.z(2) - r.z(0);
        firstCluster = DepthShelter.cluster(seed, 1, ax, az);
        firstRope = DepthShelter.rope(seed, 1, ax, az);
        fixedFor = r;
        fixedSeed = seed;
    }

    /** Where the line is tied at point {@code i} of the route: the start, under a shelter's mouth, the hole. */
    private static double[] lineEnd(DepthRoute r, int i) {
        fixed(r);
        return ties[i];
    }

    private static double[] tie(DepthRoute r, int i) {
        if (i == 0) {
            return new double[]{r.x(i), r.y(i), r.z(i)};
        }
        if (i == r.hole()) {
            // On the wall's face beside the hole's mouth, two blocks across: the last lantern is fixed there.
            int[] n = DepthWall.facing(r);
            return new double[]{Math.floor(r.x(i)) + 0.5 - n[0] * 0.62 - n[1] * WALL_LANTERN,
                    Math.floor(r.y(i)) + 0.5, Math.floor(r.z(i)) + 0.5 - n[1] * 0.62 + n[0] * WALL_LANTERN};
        }
        // Tied where the shelter's lantern hangs from its link of chain under the shell.
        int[] c = DepthShelter.chain(DepthClient.state().seed(), i, r.x(i + 1) - r.x(i - 1), r.z(i + 1) - r.z(i - 1));
        return new double[]{Math.floor(r.x(i)) + c[0] + 0.5, Math.floor(r.y(i)) + c[1], Math.floor(r.z(i)) + c[2] + 0.5};
    }

    /**
     * The line from the start through every shelter to the hole, drawn by the client alone: a thin faint rope (the
     * game's line, a couple of pixels wide whatever the distance) with a small dim light every {@link #LINE_LIGHTS}
     * blocks, only within sight. Behind the creature's head nothing of it is left.
     */
    private static void line(DepthRoute r, double t, double show, MultiBufferSource.BufferSource buffers,
                             Vector3f left, Vector3f up, double eaten) {
        double reach = DepthClient.ropeReach(), reach2 = reach * reach;
        VertexConsumer rope = buffers.getBuffer(RenderType.lines());
        int ropeColour = net.minecraft.util.FastColor.ARGB32.colorFromFloat((float) (0.5 * show), 0.5f, 0.47f, 0.4f);
        double[] p = new double[3], q = new double[3];
        // From the first shelter on: the player is shown only its light far off, and the line begins there.
        for (int leg = 1; leg + 1 < r.count(); leg++) {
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
        for (int leg = 1; leg + 1 < r.count(); leg++) {
            double len = r.s(leg + 1) - r.s(leg);
            boolean last = leg + 2 == r.count();
            for (double d = LINE_LIGHTS / 2; d < len - 1 || last && d < len + LINE_LIGHTS; d += LINE_LIGHTS) {
                if (d >= len - 1) {
                    d = len; // the last lantern, on the wall beside the hole
                }
                if (r.s(leg) + d < eaten) {
                    continue;
                }
                linePoint(r, leg, d / len, t, p);
                double x = p[0] - camX, y = p[1] - camY, z = p[2] - camZ;
                if (x * x + y * y + z * z > reach2) {
                    continue;
                }
                lantern(p[0], p[1], p[2], buffers);
            }
        }
    }

    /** Over how far past the visibility the rising maw's teeth come out of the dark (blocks). */
    private static final double TEETH_FADE = 18;

    /**
     * The teeth of the maw rising from below, drawn with the fog held back to the edge of sight: coming up from beyond
     * it, the pale ring comes out of the dark over {@link #TEETH_FADE} blocks and is then seen whole for the rise,
     * growing, instead of being eaten by the fog until the maw fills the view. Their light is still the faint light
     * they always have; the black body round them stays to the fog.
     */
    private static void risingTeeth(MultiBufferSource.BufferSource buffers, double vis) {
        float fogStart = com.mojang.blaze3d.systems.RenderSystem.getShaderFogStart(),
                fogEnd = com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd();
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart((float) vis);
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd((float) (vis + TEETH_FADE));
        buffers.endBatch(RenderType.solid());
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogStart(fogStart);
        com.mojang.blaze3d.systems.RenderSystem.setShaderFogEnd(fogEnd);
    }

    /** How far round the first shelter's origin its blocks are looked for to be drawn clear of the fog (blocks). */
    private static final int FIRST_REACH = 9;
    private static final net.minecraft.util.RandomSource FIRST_RANDOM = net.minecraft.util.RandomSource.create();

    /**
     * The first shelter as a warm patch in the dark: the lanterns hung under it on their chains ({@link
     * DepthShelter#cluster}), and the shell, its chains and everything of it the world has there drawn again a hair
     * outside the world's own blocks, at the world's light (the lanterns' real light, smooth as the game's), into the
     * batch the caller draws with the fog held back to the edge of sight; so the lit shell stands clear where it is, the
     * thing the eye goes to. The long chain into the dark is left to the fog below the shell.
     */
    private static void firstShelter(DepthRoute r, double fall, double vis, MultiBufferSource buffers) {
        int ox = (int) Math.floor(r.x(1)), oy = (int) Math.floor(r.y(1)), oz = (int) Math.floor(r.z(1));
        double dx = ox + 1 - camX, dy = oy + 1 - camY, dz = oz + 1 - camZ;
        if (dx * dx + dy * dy + dz * dz > (vis + LAMP_FADE + FIRST_REACH) * (vis + LAMP_FADE + FIRST_REACH)) {
            return;
        }
        fixed(r);
        for (int[] c : firstCluster) {
            lantern(ox + c[0] + 0.5, oy + c[1] - c[3] + 1 - fall, oz + c[2] + 0.5, buffers);
        }
        VertexConsumer out = buffers.getBuffer(RenderType.cutout());
        com.mojang.blaze3d.vertex.PoseStack pose = new com.mojang.blaze3d.vertex.PoseStack();
        if (asBefore) { // as before its frame-time pass (DepthFilm.whole): made out of the world anew, straight into the frame
            firstFor = null;
            bakeFirst(ox, oy, oz, firstRope, out, pose);
            return;
        }
        if (firstStale(r, ox, oy, oz, fall)) {
            bakeFirst(ox, oy, oz, firstRope, null, null);
        }
        for (int b = 0; b < firstAt.size(); b++) {
            BlockPos at = firstAt.get(b);
            pose.pushPose();
            // A hair larger round its middle, so it lies over the world's own copy instead of fighting it.
            pose.translate(at.getX() + 0.5 - camX, at.getY() + 0.5 - camY, at.getZ() + 0.5 - camZ);
            pose.scale(1.004f, 1.004f, 1.004f);
            pose.translate(-0.5, -0.5, -0.5);
            firstMeshes.get(b).emit(out, pose.last().pose());
            pose.popPose();
        }
    }

    /**
     * The first shelter's blocks as last made out of the world ({@link #bakeFirst}): where each lies, and its vertices
     * as the game's tesselator gave them at the world's light, its own place unmoved; drawn again every frame through
     * the same sums the tesselator does them by, so the very same vertices. What they rest on: the route and level,
     * the game tick, and the light data of every section round them. Looking 19³ of the world's blocks over and
     * tesselating the shell at the world's light every frame was a sixth of the chase's frame (the 2.5.0 review).
     */
    private static final List<BlockPos> firstAt = new ArrayList<>();
    private static final List<VertexList> firstMeshes = new ArrayList<>();
    private static DepthRoute firstFor;
    private static ClientLevel firstLevel;
    private static long firstSeed, firstTick = Long.MIN_VALUE;
    private static final List<Object> firstLight = new ArrayList<>(), lightNow = new ArrayList<>();

    /**
     * Whether the first shelter must be made out of the world again: another route or level; a new game tick (a block
     * of it may have changed: the server's changes come with its ticks, none is drawn more than a tick late); while it
     * is being eaten, every frame; and whenever the light round it changed (the game makes a section's light data anew
     * whenever its light changes, so it is told by the data being another), every frame it does.
     */
    private static boolean firstStale(DepthRoute r, int ox, int oy, int oz, double fall) {
        lightNow.clear();
        var engine = level.getLightEngine();
        for (int sx = ox - FIRST_REACH - 1 >> 4; sx <= ox + FIRST_REACH + 1 >> 4; sx++) {
            for (int sy = oy - FIRST_REACH - 1 >> 4; sy <= oy + FIRST_REACH + 1 >> 4; sy++) {
                for (int sz = oz - FIRST_REACH - 1 >> 4; sz <= oz + FIRST_REACH + 1 >> 4; sz++) {
                    net.minecraft.core.SectionPos s = net.minecraft.core.SectionPos.of(sx, sy, sz);
                    lightNow.add(engine.getLayerListener(LightLayer.BLOCK).getDataLayerData(s));
                    lightNow.add(engine.getLayerListener(LightLayer.SKY).getDataLayerData(s));
                }
            }
        }
        boolean lit = lightNow.size() == firstLight.size();
        for (int i = 0; lit && i < lightNow.size(); i++) {
            lit = lightNow.get(i) == firstLight.get(i);
        }
        long seed = DepthClient.state().seed(), tick = level.getGameTime();
        if (lit && fall <= 0 && firstFor == r && firstLevel == level && firstSeed == seed && firstTick == tick) {
            return false;
        }
        firstFor = r;
        firstLevel = level;
        firstSeed = seed;
        firstTick = tick;
        firstLight.clear();
        firstLight.addAll(lightNow);
        return true;
    }

    /**
     * Makes the first shelter out of the world as it is: every block round its origin with a model (but the long chain
     * below the shell), each tesselated at its place with the world round it, its vertices kept unmoved; or, given
     * {@code out}, each drawn straight into it at its place from the camera, a hair larger, as it was every frame.
     */
    private static void bakeFirst(int ox, int oy, int oz, int[] rope, VertexConsumer out,
                                  com.mojang.blaze3d.vertex.PoseStack pose) {
        firstAt.clear();
        firstMeshes.clear();
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        com.mojang.blaze3d.vertex.PoseStack still = new com.mojang.blaze3d.vertex.PoseStack();
        for (int x = -FIRST_REACH; x <= FIRST_REACH; x++) {
            for (int z = -FIRST_REACH; z <= FIRST_REACH; z++) {
                for (int y = -FIRST_REACH; y <= FIRST_REACH; y++) {
                    if (x == rope[0] && z == rope[2] && y < rope[1]) {
                        continue;
                    }
                    pos.set(ox + x, oy + y, oz + z);
                    net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
                    if (state.getRenderShape() != net.minecraft.world.level.block.RenderShape.MODEL) {
                        continue;
                    }
                    if (out != null) {
                        pose.pushPose();
                        pose.translate(pos.getX() + 0.5 - camX, pos.getY() + 0.5 - camY, pos.getZ() + 0.5 - camZ);
                        pose.scale(1.004f, 1.004f, 1.004f);
                        pose.translate(-0.5, -0.5, -0.5);
                        dispatcher.renderBatched(state, pos, level, pose, out, true, FIRST_RANDOM);
                        pose.popPose();
                        continue;
                    }
                    VertexList mesh = new VertexList();
                    dispatcher.renderBatched(state, pos, level, still, mesh, true, FIRST_RANDOM);
                    firstAt.add(pos.immutable());
                    firstMeshes.add(mesh);
                }
            }
        }
    }

    /**
     * The game's own lantern hung from {@code (x, y, z)} (world; the top of its bail), drawn as the block it is at full
     * brightness: a light with the thing that gives it.
     */
    private static void lantern(double x, double y, double z, MultiBufferSource buffers) {
        com.mojang.blaze3d.vertex.PoseStack pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.translate(x - camX - 0.5, y - camY - 0.95, z - camZ - 0.5);
        // Full, unless it falters in a quiet stretch (DepthQuietRenderer).
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(LANTERN, pose, buffers, DepthQuietRenderer.lantern(x, y, z),
                net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
    }

    /**
     * A square of soft light facing the camera, {@code size} wide, its middle at {@code (x, y, z)} from the camera:
     * added to what is behind it (the game's glowing eyes' way), so it lights the dark and the fog fades it to nothing.
     */
    static void billboard(VertexConsumer out, Vector3f left, Vector3f up, double x, double y, double z,
                                  double size, float r, float g, float b, float a) {
        float h = (float) size / 2;
        float lx = left.x() * h, ly = left.y() * h, lz = left.z() * h, ux = up.x() * h, uy = up.y() * h, uz = up.z() * h;
        // Added, not blended: the strength goes into the colour.
        int colour = net.minecraft.util.FastColor.ARGB32.colorFromFloat(1, r * a, g * a, b * a);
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

    private static double dot(Vector3f a, double[] b) {
        return a.x() * b[0] + a.y() * b[1] + a.z() * b[2];
    }

    /** A consumer that turns what it is given from the body's axes into the world's. */
    static Turned turned(VertexConsumer to) {
        return new Turned().set(to, pose.f(), pose.up(), pose.side());
    }

    /** A place for {@link #world} where it runs for every copy drawn: no array made each time (the weak machine's
     *  garbage collections). */
    private static final double[] WORLD = new double[3];

    /** {@link #world} into {@code into}. */
    private static double[] world(double x, double y, double z, double[] into) {
        double[] f = pose.f(), up = pose.up(), side = pose.side();
        into[0] = camX + x * f[0] + y * up[0] + z * side[0];
        into[1] = camY + x * f[1] + y * up[1] + z * side[1];
        into[2] = camZ + x * f[2] + y * up[2] + z * side[2];
        return into;
    }

    /** The world position of a point given from the camera in the body's axes. */
    private static double[] world(double x, double y, double z) {
        double[] f = pose.f(), up = pose.up(), side = pose.side();
        return new double[]{camX + x * f[0] + y * up[0] + z * side[0], camY + x * f[1] + y * up[1] + z * side[1],
                camZ + x * f[2] + y * up[2] + z * side[2]};
    }

    // ---- what the camera cannot see is not worked out ----

    /** This frame's view: its left, right, lower and upper sides, planes in the body's axes round the camera. */
    private static final double[] sides = new double[16];
    private static final org.joml.Matrix4f clip = new org.joml.Matrix4f();
    private static final org.joml.Vector4f plane = new org.joml.Vector4f();

    /** Works out {@link #sides} from the frame's projection (the view's bobbing in it) and its camera's turn. */
    private static void view(org.joml.Matrix4f projection, org.joml.Matrix4f modelView) {
        clip.set(projection).mul(modelView);
        double[] world = new double[16];
        for (int n = 0; n < 4; n++) {
            clip.frustumPlane(n, plane);
            double length = Math.sqrt(plane.x * plane.x + plane.y * plane.y + plane.z * plane.z);
            world[n * 4] = plane.x / length;
            world[n * 4 + 1] = plane.y / length;
            world[n * 4 + 2] = plane.z / length;
            world[n * 4 + 3] = plane.w / length;
        }
        DepthUnseen.turned(world, pose.f(), pose.up(), pose.side(), sides);
    }

    /**
     * The faces to leave out of the copy whose corner is at {@code (x, y, z)}: those in {@code hidden} and those turned
     * away from the camera, which the game would throw away itself once drawn (the solid layer culls them); -1 if the
     * whole copy lies out of view, where nothing of it is drawn either. So nothing seen changes.
     */
    private static int unseen(double x, double y, double z, int hidden) {
        if (asBefore) {
            return hidden;
        }
        if (DepthUnseen.outside(sides, x + 0.5, y + 0.5, z + 0.5, DepthUnseen.OUT)) {
            return -1;
        }
        return hidden | DepthUnseen.away(x, y, z);
    }

    /** The faces of a cube by its own axes x, y and z, by the directions' bits ({@link DepthUnseen#away}): + and -. */
    private static final int[] PLUS = {32, 2, 8}, MINUS = {16, 1, 4};

    /**
     * For a cube {@code size} of a block across, its middle at {@code (x, y, z)} from the camera (as copies are given)
     * and turned by {@code spin} (rows; null: square): -1 if it lies wholly out of view, else its faces turned away
     * from the camera (by its own axes, turned as it is), which the game would throw away itself once drawn. So
     * nothing seen changes: the maw's teeth and whirl, thousands of cubes, were drawn whole wherever they were.
     */
    static int cubeHidden(double x, double y, double z, double size, double[][] spin) {
        if (asBefore) {
            return 0;
        }
        double half = size / 2;
        if (DepthUnseen.outside(sides, x, y, z, half * 1.733 + 0.5)) {
            return -1;
        }
        int hidden = 0;
        for (int a = 0; a < 3; a++) {
            // The middle's reach from the camera along the cube's own axis a (a column of its turning).
            double along = spin == null ? (a == 0 ? x : a == 1 ? y : z) : spin[0][a] * x + spin[1][a] * y + spin[2][a] * z;
            if (along + half > DepthUnseen.BEHIND) {
                hidden |= PLUS[a];
            }
            if (half - along > DepthUnseen.BEHIND) {
                hidden |= MINUS[a];
            }
        }
        return hidden;
    }

    /** One copy, its middle at {@code (x, y, z) + 0.5} from the camera, at the light there (at least {@code minBlock}). */
    private static void emit(VertexConsumer out, VertexList mesh, double x, double y, double z, int hidden, int minBlock) {
        emit(out, mesh, x, y, z, hidden, minBlock, 1);
    }

    /** {@link #emit}, its colour times {@code dim} besides. */
    private static void emit(VertexConsumer out, VertexList mesh, double x, double y, double z, int hidden, int minBlock,
                             double dim) {
        hidden = unseen(x, y, z, hidden);
        if (hidden < 0) {
            return;
        }
        int light = light(x + 0.5, y + 0.5, z + 0.5, minBlock);
        // The game's darkest light still shows a block faintly; the creature is to be black where nothing lights it,
        // so a copy's colour fades toward black as the block light at it goes below DARK_BELOW.
        float shade = (float) (dim * Math.min(1, 0.1 + 0.9 * (light & 0xFFFF) / (DARK_BELOW * 16.0)));
        vertices += mesh.emitLit(out, (float) x, (float) y, (float) z, hidden, light, shade);
        if (holds(x, y, z)) {
            vertices += mesh.emitInsideLit(out, (float) x, (float) y, (float) z, light, shade);
        }
        copies++;
    }

    /** Within this far of a copy's cube (blocks) the camera counts as in it: the near plane cuts its faces there. */
    private static final double INSIDE_MARGIN = 0.15;

    /**
     * Whether the camera (the origin) is in the copy whose corner is {@code (x, y, z)} from it, or so near that the near
     * plane cuts its faces. Its own faces, wound outward, then all fall away and the water shows through the hide (a
     * spectator, or a creative flier whom the push cannot hold, gets in), so it is drawn turned inside out as well, as
     * the hills' copies are ({@code DeformationRenderer.emitInsideIfIn}).
     */
    private static boolean holds(double x, double y, double z) {
        return x <= INSIDE_MARGIN && x >= -1 - INSIDE_MARGIN && y <= INSIDE_MARGIN && y >= -1 - INSIDE_MARGIN
                && z <= INSIDE_MARGIN && z >= -1 - INSIDE_MARGIN;
    }

    /**
     * The world's light at a copy's middle (from the camera, in the body's axes): the block light eased between the two
     * blocks it lies across along the way the body slides, so a sliding copy's light glides with it instead of
     * stepping.
     */
    private static int light(double x, double y, double z, int minBlock) {
        double[] w = world(x, y, z, WORLD);
        // Eased along the world's axis the body slides along most.
        w[slideAxis] -= 0.5;
        int bx = (int) Math.floor(w[0]), by = (int) Math.floor(w[1]), bz = (int) Math.floor(w[2]);
        double fr = w[slideAxis] - Math.floor(w[slideAxis]);
        int b0 = rawLight(false, bx, by, bz), sky = rawLight(true, bx, by, bz);
        int b1 = rawLight(false, bx + (slideAxis == 0 ? 1 : 0), by + (slideAxis == 1 ? 1 : 0),
                bz + (slideAxis == 2 ? 1 : 0));
        int block = (int) Math.round((b0 + (b1 - b0) * fr) * 16);
        // A film may light the take (DepthFilm, off in play).
        return Math.max(block, Math.max(minBlock, tremor.core.depth.DepthFilm.light) * 16) | sky << 20;
    }

    /** The mesh of skin cell {@code (i, j, k)} in the look in use. */
    static VertexList skin(int i, int j, int k) {
        double period = EATEN_TICKS * (0.5 + unit(i, j, k, 1));
        long slot = (long) Math.floor((tick + period * unit(i, j, k, 2)) / period);
        return pool.get((int) (unit(i * 31 + (int) slot, j, k, 3 + (int) (slot >>> 16)) * pool.size()));
    }

    // ---- the maw ----

    /** The maw: its radius when wide open, how deep its throat goes (blocks), and the pale blocks of its teeth. */
    private static final double MAW_RADIUS = 12;
    /**
     * The creature's maw is twice as wide as it was first made (the owner, 2026-12-06, from proto/bigmaw's pictures:
     * «давай x2 ты ведь сделаешь это пастью твари по стандарту?»), in the trial and wherever it opens.
     */
    private static final double MAW_SIZE = 2;
    private static final int MAW_DEEP = 12;
    /**
     * This frame's maw, {@link #MAW_SIZE} times the old one ({@code big}; a bench's {@link DepthFilm#maw}): its radius,
     * and as many more rings in its throat, so they still overlap as they did (no water between them); the throat as
     * deep as it was (made as much deeper, its far end lay past the fog with the player near, and the hole showed the
     * water). The teeth's rows, fangs and working and the whirl's count grow with it; every piece stays a whole block
     * (proto/bigmaw's mock).
     */
    private static double big = 1, mawRadius = MAW_RADIUS;
    private static int mawRings = MAW_DEEP;
    /** The teeth are never darker than this block light: pale, they ring the hole even beyond the beam. */
    private static final int TEETH_LIGHT = 8;
    private static List<VertexList> teethMeshes;
    /** Seconds after it set off when its head first came within {@link DepthChase#MAW_NEAR} of the player; NaN: not yet. */
    private static double mawSince = Double.NaN;
    /**
     * When its maw began to snap shut on a player caught in the chase (the chase's seconds), or NaN; it shuts over SNAP
     * seconds, within the screen's fade to black, its hide closing in behind its teeth over SWELL blocks.
     */
    private static double snapAt = Double.NaN;
    private static final double SNAP = 0.6, SWELL = 1.5;
    /** The widest the maw has been in this catch from below (as open as it is, otherwise). */
    private static double mawWidest;

    /** How far open the maw is now, 0..1: shut while the head is far, opening over two seconds once it is near. */
    private static double maw(float partialTick) {
        double rising = DepthClient.lungeMaw(partialTick);
        if (rising >= 0) {
            return rising;
        }
        double c = DepthClient.chaseTime(partialTick);
        if (!(c >= 0) || c < mawSince) {
            mawSince = Double.NaN;
            snapAt = Double.NaN;
            return 0;
        }
        // The camera is -cu ahead of the head's tip.
        if (Double.isNaN(mawSince) && -cu < DepthChase.MAW_NEAR) {
            mawSince = c;
        }
        double open = Double.isNaN(mawSince) ? 0 : DepthChase.maw(c - mawSince);
        // Caught (the run's end darkening the screen with the camera in its maw, past its teeth): it snaps shut on them
        // (the owner, 2026-12-06: «пусть прям пасть схлопывается с игроком»).
        if (Double.isNaN(snapAt) && open > 0 && tremor.client.ClientBlackout.opacity() > 0
                && Math.hypot(cv, cw) < DepthChase.MAW_RIM && cu > DepthChase.front(DepthChase.MAW_RIM)) {
            snapAt = c;
        }
        return Double.isNaN(snapAt) ? open : open * (1 - smooth(Math.min(1, (c - snapAt) / SNAP)));
    }

    /**
     * Whether anything of the maw can be seen this frame: not when all of it (its teeth, throat and whirl, within a
     * ball round its middle) lies out of view, as it does behind a swimmer fleeing it, nor when the camera is beside
     * the head behind its brow, which hides the maw from there (the head's blunt front is convex: what is behind the
     * brow's slope at the maw's widest, toward the camera, is behind all of it). Everything of the maw was worked out
     * and drawn wherever the camera looked.
     */
    private static boolean mawSeen() {
        if (asBefore) {
            return true;
        }
        // Across: the whirl's blocks are torn from the throat's wall up to a quarter past the rim's widest (1.19 of
        // the radius), and the teeth's rows reach out some way past it; along: the fangs' tips to the throat's back.
        double across = 1.5 * mawRadius + 3, mid = 5.5, along = 7 + 4 * big;
        if (DepthUnseen.outside(sides, cu - mid, -cv, -cw, Math.sqrt(across * across + along * along))) {
            return false;
        }
        double off = Math.hypot(cv, cw);
        if (off <= across) {
            return true;
        }
        // The brow's slope at the maw's widest, and how far the camera is behind its line there (its teeth stand out
        // in front of the brow by at most this much).
        double a = Math.min(0.99, across / DepthBody.RADIUS);
        double slope = DepthBody.HEAD * a / DepthBody.RADIUS / Math.sqrt(1 - a * a);
        double behind = cu - (front(across) + slope * (off - across));
        return behind < (3 * big + 2) * Math.sqrt(1 + slope * slope);
    }

    /** The maw's rim's radius round the head's axis at the angle {@code theta}: uneven, never a circle. */
    private static double rim(double theta, double open) {
        return mawRadius * open * (1 + 0.12 * Math.sin(3 * theta + 1) + 0.07 * Math.sin(7 * theta + 2.3));
    }

    /** How far back from the tip the head's blunt front lies at {@code r} from its axis. */
    private static double front(double r) {
        double a = Math.min(1, r / DepthBody.RADIUS);
        return DepthBody.HEAD * (1 - Math.sqrt(1 - a * a));
    }

    /**
     * Inside the maw: a throat narrowing like a funnel to a quarter of the rim as it goes {@link #MAW_DEEP} blocks in,
     * closed at the back, so from in front its walls stand in the middle of the view where the lantern's beam reaches
     * them; its copies drawn darker the deeper they are (from most of the light at them at the rim to a tenth at the
     * back), so the hole is darker than the skin round it and black in its depth.
     */
    private static void mawInside(VertexConsumer out, double open, boolean black) {
        for (int d = 0; d <= mawRings; d++) {
            double deep = (double) d * MAW_DEEP / mawRings, narrow = 1 - 0.75 * d / mawRings;
            double most = mawRadius * open * 1.2 * narrow + 0.5;
            int n = Math.max(8, (int) Math.ceil(2 * Math.PI * most));
            for (int a = 0; a < n; a++) {
                double theta = 2 * Math.PI * a / n, r = rim(theta, open) * narrow + 0.5;
                double u = front(r) + deep, v = r * Math.sin(theta), w = r * Math.cos(theta);
                if (!asBefore && DepthUnseen.outside(sides, cu - u, v - cv, w - cw, DepthUnseen.OUT)) {
                    continue; // as emit would find, before its block is chosen
                }
                // The maelstrom's funnel goes black within a few blocks: everything drawn down it is lost in the dark.
                double dim = black ? 0.6 * Math.max(0, 1 - deep / 3.0) : 0.85 - 0.7 * deep / MAW_DEEP;
                emit(out, skin(d, a, 900), cu - u - 0.5, v - cv - 0.5, w - cw - 0.5, 0, 0, dim);
            }
        }
        double back = mawRadius * open * (1 - 0.75) + 0.5;
        for (int a = (int) -Math.ceil(back); a <= back; a++) {
            for (int b = (int) -Math.ceil(back); b <= back; b++) {
                double v = a + 0.5, w = b + 0.5;
                if (Math.hypot(v, w) < rim(Math.atan2(v, w), open) * 0.25 + 0.5) {
                    double u = front(Math.hypot(v, w)) + MAW_DEEP + 1;
                    emit(out, skin(MAW_DEEP + 1, a, b + 900), cu - u - 0.5, v - cv - 0.5, w - cw - 0.5, 0, 0, black ? 0 : 0.1);
                }
            }
        }
    }

    /**
     * The teeth: three uneven rows of pale blocks round the rim (two on the lower qualities), each tooth a run of copies
     * pointing in toward the axis and a little forward, the inner row's fangs two to six long, the outer ones one or two
     * (times the maw's size); the rows work slowly, turning a little one way and the
     * other and drawing in and out, and sink back into the head as the maw shuts. Never darker than a faint light, so
     * they ring the black hole even beyond the beam.
     */
    private static void teeth(VertexConsumer out, double open, double widest, double t) {
        // On the lower qualities a simpler maw, as large and of the same shape from afar (the owner, 2026-12-06: «для
        // присетов поставишь там на низких более простые рты»): its middle row left out, the long fangs within and the
        // outer row's edge kept, and on LOW a third fewer teeth round each row.
        tremor.config.TremorConfig.Quality quality = tremor.config.TremorConfig.CLIENT.quality.get();
        double apart = quality == tremor.config.TremorConfig.Quality.LOW ? 1.7 * 1.5 : 1.7;
        for (int row = 0; row < 3; row++) {
            if (row == 1 && quality != tremor.config.TremorConfig.Quality.HIGH) {
                continue;
            }
            double turn = (row % 2 == 0 ? 1 : -1) * 0.025 * t + 0.12 * Math.sin(t * 0.31 + row * 1.9);
            double work = big * (row == 0 ? 0.4 : 0.25) * Math.sin(t * 0.9 + row * 2.1);
            // As many teeth as round the widest it has been: drawing in, none comes or goes. A bigger maw: the rows as
            // much farther apart, the fangs as much longer (more blocks each) and as many more round, the blocks whole.
            double ring = mawRadius * widest + 0.4 + row * 1.3 * big;
            int n = Math.max(6, (int) (2 * Math.PI * ring / apart));
            for (int k = 0; k < n; k++) {
                double theta = 2 * Math.PI * (k + 0.6 * (unit(row, k, 0, 7) - 0.5)) / n + turn;
                double base = rim(theta, open) + 0.4 + row * 1.3 * big, root = front(base);
                double sin = Math.sin(theta), cos = Math.cos(theta);
                // The inner row's fangs reach far in, so the maw shows as teeth even from within the beam's reach.
                int length = (int) Math.round(big * (row == 0 ? 2 + (int) (unit(row, k, 0, 8) * 5)
                        : 1 + (int) (unit(row, k, 0, 8) * (3 - row))));
                for (int m = 0; m < length; m++) {
                    double r = Math.max(0, base - m * 0.9 - work);
                    double u = root - 0.6 - m * 0.35 + (1 - open) * 3 * big;
                    // A tooth wholly out of view is not worked out (its set off the line is a quarter block at most).
                    if (!asBefore && DepthUnseen.outside(sides, cu - u, r * sin - cv, r * cos - cw, 1.8)) {
                        continue;
                    }
                    VertexList mesh = teethMeshes.get((int) (unit(row, k, m, 9) * teethMeshes.size()));
                    // Ragged in size (whole texels, 12 to 16 of a block's 16) and in set (a little off the line,
                    // each tilted its own way), so no ring of even cubes.
                    double size = (12 + (int) (unit(row, k, m, 10) * 5)) / 16.0;
                    double jr = 0.5 * (unit(row, k, m, 11) - 0.5), ju = 0.5 * (unit(row, k, m, 12) - 0.5);
                    DepthEyes.cube(out, mesh, u + ju, (r + jr) * sin, (r + jr) * cos, size, 1,
                            tilt(row * 4099 + k * 31 + m), TEETH_LIGHT);
                }
            }
        }
    }

    /** The tilt {@link #tilt} hands out: worked out anew for each tooth in turn, made once. */
    private static final double[][] TILT = new double[3][3];

    /** A tooth's own fixed tilt: up to 18 degrees about an axis hashed from {@code n} (into {@link #TILT}). */
    private static double[][] tilt(int n) {
        double ax = unit(n, 1, 0, 13) - 0.5, ay = unit(n, 2, 0, 13) - 0.5, az = unit(n, 3, 0, 13) - 0.5;
        double l = Math.max(1e-6, Math.sqrt(ax * ax + ay * ay + az * az)), a = Math.toRadians(18) * unit(n, 4, 0, 13);
        ax /= l;
        ay /= l;
        az /= l;
        double c = Math.cos(a), s = Math.sin(a), t = 1 - c;
        double[][] m = TILT;
        m[0][0] = t * ax * ax + c;
        m[0][1] = t * ax * ay - s * az;
        m[0][2] = t * ax * az + s * ay;
        m[1][0] = t * ax * ay + s * az;
        m[1][1] = t * ay * ay + c;
        m[1][2] = t * ay * az - s * ax;
        m[2][0] = t * ax * az - s * ay;
        m[2][1] = t * ay * az + s * ax;
        m[2][2] = t * az * az + c;
        return m;
    }

    /** The maw as a maelstrom ({@code /tremor depth maw maelstrom}) instead of teeth, and how many blocks it draws in. */
    private static final int WHIRL = 260;
    /** The maelstrom's own time (slow while the head is far, quicker as it nears) and when it was last moved. */
    private static double whirlClock, whirlAt = Double.NaN;
    private static tremor.core.depth.Tumble[] whirlTumbles;

    /**
     * The maw as a maelstrom: blocks of the head's own hide and of the eaten world among them come off the rim and
     * spiral inward down the black funnel, quicker round and quicker in toward the middle, shrinking and darkening
     * until they are lost in the black there. Each block's every pass is hashed anew (where round the rim it comes
     * off, how far out, how many times it goes round, its size, which block it is), and each tumbles on its own
     * wandering axes, so nothing of it repeats. It turns slowly while the head is far, and quicker as it nears;
     * {@code chase} is the chase's time (seconds).
     */
    private static void maelstrom(VertexConsumer out, double open, double chase) {
        double dt = Double.isNaN(whirlAt) ? 0 : Math.max(0, Math.min(0.5, chase - whirlAt));
        whirlAt = chase;
        // The camera is -cu ahead of the head's tip: from the maw's first opening at MAW_NEAR to full pace at 8.
        double near = Math.max(0, Math.min(1, (DepthChase.MAW_NEAR + cu) / (DepthChase.MAW_NEAR - 8)));
        double pace = 0.25 + 1.25 * near * near;
        whirlClock += dt * pace;
        if (whirlTumbles == null) {
            // As many as the biggest maw takes (3 times as wide: 9 times the blocks, as thick as at 1).
            whirlTumbles = new tremor.core.depth.Tumble[WHIRL * 9];
            for (int n = 0; n < whirlTumbles.length; n++) {
                whirlTumbles[n] = new tremor.core.depth.Tumble(n * 11 + 2003, 0.3, 3.5);
            }
        }
        List<VertexList> world = DeformationRenderer.chaosPool(level);
        // Fewer blocks in the whirl on the lower qualities, each going its own way as on HIGH.
        for (int n = 0, whirl = tremor.config.TremorConfig.CLIENT.pieces((int) Math.round(WHIRL * big * big)); n < whirl; n++) {
            whirlTumbles[n].advance(chase, dt * (0.4 + near));
            double f = whirlClock * (0.08 + 0.07 * unit(n, 0, 0, 40)) + unit(n, 0, 0, 41);
            int pass = (int) Math.floor(f), h = n * 1009 + pass;
            double life = f - pass;
            double theta0 = 2 * Math.PI * unit(h, 1, 0, 42), r0 = rim(theta0, open) * (0.9 + 0.3 * unit(h, 1, 0, 43)) + 0.3;
            // Behind plates the throat is always whole: each piece starts buried in its wall at the rim, and is torn
            // out of it whole as it is drawn in, so none grows out of the water.
            // The wall being the throat's as wide as the hole.
            r0 = rim(theta0, open) * (1.05 + 0.2 * unit(h, 1, 0, 43)) + 1.2;
            double buried = 1.6;
            // Round faster the nearer the middle it is drawn: the angle grows most at the end of its way.
            double turns = (0.9 + 1.3 * unit(h, 1, 0, 44)) * 2 * Math.PI;
            double theta = theta0 + turns * (0.3 * life + 0.7 * life * life * life);
            double r = r0 * (1 - Math.pow(life, 1.3)) + 0.2 * open
                    + 0.8 * (DepthLook.noise3(whirlClock * 0.7, h, 3, 45) - 0.5) * (1 - life);
            double u = front(Math.min(r, DepthBody.RADIUS)) - 0.4 + buried + MAW_DEEP * Math.pow(life, 1.7);
            // Out of the hide at the rim, and nothing left by the time it reaches the black.
            double size = (0.55 + 0.9 * unit(h, 1, 0, 46))
                    * smooth((1 - life) / 0.3);
            VertexList mesh = unit(h, 1, 0, 47) < 0.55 || world.isEmpty() ? skin(n, pass, 950)
                    : world.get((int) (unit(h, 1, 0, 48) * world.size()));
            // Never darker than the teeth's faint light, as they are: the whirl shows from afar beyond the beam, and
            // its own darkening toward the middle takes it into the black.
            DepthEyes.cube(out, mesh, u, r * Math.sin(theta), r * Math.cos(theta), size, Math.pow(1 - life, 1.4),
                    whirlTumbles[n].matrix(), TEETH_LIGHT);
        }
    }

    // ---- smooth light ----

    /** This frame's scene time. */
    private static double now;

    /**
     * The block and sky light round the camera, each block's looked up once a frame and read straight from there:
     * every corner of the smooth skin eases eight blocks' light, a million times a frame. Kept by chunk section in a
     * box of {@link #SECTIONS} sections a side round the camera (256 blocks), a section's bytes laid out when first
     * asked for and emptied when first asked for in a later frame (-1: not looked up yet this frame). The box was 112
     * blocks wide, the plain sight and a little over: under a shader pack's own fog the creature is drawn to twice the
     * sight, and the light of its far half went through a map, a sixth of its whole time there (the owner, 2026-12-04,
     * on the hide costing seven times more under Iris: «ого, можешь разобраться да»). Beyond the box the sky's light is
     * looked up as it always was. The blocks' light is read straight from each section's light data, found once a
     * frame ({@link #darkSection}; beyond the box, {@link #farBlockLight}): the very numbers the game's light engine
     * reads there, which it was asked for again for every block every frame, a seventh to a quarter of the render
     * thread with the creature's eye open (flight recordings, the 2.5.0 reviews).
     */
    private static final int SECTIONS = 16;
    private static final byte[][] skyLit = new byte[SECTIONS * SECTIONS * SECTIONS][];
    /** The frame each section's sky bytes were last emptied in, and in which its block light was last found. */
    private static final int[] skyAt = new int[SECTIONS * SECTIONS * SECTIONS], darkAt = new int[SECTIONS * SECTIONS * SECTIONS];
    private static final boolean[] darkSection = new boolean[SECTIONS * SECTIONS * SECTIONS];
    /** Each section's block light data this frame ({@link #darkSection}); null where it holds none. */
    private static final net.minecraft.world.level.chunk.DataLayer[] blockData =
            new net.minecraft.world.level.chunk.DataLayer[SECTIONS * SECTIONS * SECTIONS];
    private static int lightFrame, boxX, boxY, boxZ, filmLight;
    private static ClientLevel lightLevel;
    /**
     * The creature drawn as before its frame-time passes ({@link DepthFilm#whole}), this frame: its light looked up block
     * by block, its angles worked out anew and its dark copies lit corner by corner, as before this one too.
     */
    private static boolean asBefore;

    /** Sets the light box round the camera for this frame: what it holds from the last frame is stale. */
    private static void boxLight() {
        lightFrame++;
        if (lightLevel != level) {
            java.util.Arrays.fill(blockData, null); // none of the last level's light kept
            lightLevel = level;
        }
        boxX = ((int) Math.floor(camX) >> 4) - SECTIONS / 2;
        boxY = ((int) Math.floor(camY) >> 4) - SECTIONS / 2;
        boxZ = ((int) Math.floor(camZ) >> 4) - SECTIONS / 2;
        filmLight = DepthFilm.light;
        asBefore = DepthFilm.whole;
    }

    /** Where the section of block {@code (x, y, z)} lies in the light box, or -1 beyond it. */
    private static int boxed(int x, int y, int z) {
        int sx = (x >> 4) - boxX, sy = (y >> 4) - boxY, sz = (z >> 4) - boxZ;
        return (sx | sy | sz) < 0 || sx >= SECTIONS || sy >= SECTIONS || sz >= SECTIONS ? -1
                : (sx * SECTIONS + sy) * SECTIONS + sz;
    }

    /** The sky's light ({@code sky}) or the blocks' at block {@code (x, y, z)} as the game has it this frame. */
    private static int rawLight(boolean sky, int x, int y, int z) {
        LightLayer layer = sky ? LightLayer.SKY : LightLayer.BLOCK;
        int s = asBefore ? -1 : boxed(x, y, z);
        if (s < 0) {
            if (!sky && !asBefore) {
                return farBlockLight(x, y, z);
            }
            pos.set(x, y, z);
            return level.getBrightness(layer, pos);
        }
        if (!sky) {
            // A section with no block light: nothing to look up block by block; else its light data, read straight.
            return darkSection(x >> 4, y >> 4, z >> 4) ? 0 : blockData[s].get(x & 15, y & 15, z & 15);
        }
        byte[] bytes = skyLit[s];
        if (bytes == null) {
            bytes = skyLit[s] = new byte[16 * 16 * 16];
            skyAt[s] = lightFrame - 1;
        }
        if (skyAt[s] != lightFrame) {
            java.util.Arrays.fill(bytes, (byte) -1);
            skyAt[s] = lightFrame;
        }
        int i = (y & 15) << 8 | (z & 15) << 4 | x & 15;
        int v = bytes[i];
        if (v < 0) {
            pos.set(x, y, z);
            v = level.getBrightness(layer, pos);
            bytes[i] = (byte) v;
        }
        return v;
    }

    private static int blockLight(int x, int y, int z) {
        return Math.max(rawLight(false, x, y, z), filmLight);
    }

    /**
     * The blocks' light beyond the light box, read from the light data of the section last asked there (copies come
     * in runs through one section), found again for another section or frame: the very numbers the game reads there.
     * Asked of the game block by block, it was the most of {@link #rawLight}'s time left with the eye open (the far
     * half of the creature lies beyond the box; a flight recording, the 2.5.0 review).
     */
    private static int farBlockLight(int x, int y, int z) {
        long key = net.minecraft.core.SectionPos.asLong(x >> 4, y >> 4, z >> 4);
        if (key != farKey || farFrame != lightFrame || farLevel != level) {
            farKey = key;
            farFrame = lightFrame;
            farLevel = level;
            net.minecraft.world.level.chunk.DataLayer data = level.getLightEngine().getLayerListener(LightLayer.BLOCK)
                    .getDataLayerData(net.minecraft.core.SectionPos.of(key));
            farData = data == null || data.isEmpty() ? null : data;
        }
        return farData == null ? 0 : farData.get(x & 15, y & 15, z & 15);
    }

    private static long farKey;
    private static int farFrame = -1;
    private static ClientLevel farLevel;
    private static net.minecraft.world.level.chunk.DataLayer farData;

    /** Whether section {@code (sx, sy, sz)} holds no block light this frame (one the game keeps no light for holds none). */
    private static boolean darkSection(int sx, int sy, int sz) {
        int s = boxed(sx << 4, sy << 4, sz << 4);
        if (s >= 0 && darkAt[s] == lightFrame) {
            return darkSection[s];
        }
        net.minecraft.world.level.chunk.DataLayer data = level.getLightEngine().getLayerListener(LightLayer.BLOCK)
                .getDataLayerData(net.minecraft.core.SectionPos.of(sx, sy, sz));
        boolean dark = data == null || data.isEmpty();
        if (s >= 0) {
            darkAt[s] = lightFrame;
            darkSection[s] = dark;
            blockData[s] = dark ? null : data;
        }
        return dark;
    }

    /**
     * How far from a copy's middle the points its corners are lit from may lie (blocks): a corner of its cube lies
     * within the half diagonal (0.87) of the middle and is lit from half a block out along its face, all within the
     * half diagonal of a cube of two (1.73), and a little over for a model's corner off the cube.
     */
    private static final double DARK_REACH = 2.1;
    /** The shade {@link #CORNERS} gives a corner no light reaches. */
    private static final float DARK_SHADE = (float) Math.min(1, 0.1 + 0.9 * 0.0 / DARK_BELOW);

    /**
     * Whether no block light reaches any block whose light the corners of the copy with its corner at {@code (x, y,
     * z)} from the camera (in the body's axes) are eased from ({@link #blockAt}: the block under each point and the
     * next along every axis): every section they lie in holds none. Then every corner is lit as {@link #CORNERS} lights
     * one in the dark, and the copy is drawn so with no corner looked at: most of the hide lies beyond any light.
     */
    private static boolean dark(double x, double y, double z) {
        if (filmLight > 0 || asBefore) {
            return false;
        }
        double[] f = pose.f(), up = pose.up(), side = pose.side();
        double mx = x + 0.5, my = y + 0.5, mz = z + 0.5;
        double wx = camX + mx * f[0] + my * up[0] + mz * side[0] - 0.5,
                wy = camY + mx * f[1] + my * up[1] + mz * side[1] - 0.5,
                wz = camZ + mx * f[2] + my * up[2] + mz * side[2] - 0.5;
        int x0 = (int) Math.floor(wx - DARK_REACH) >> 4, x1 = (int) Math.floor(wx + DARK_REACH) + 1 >> 4;
        int y0 = (int) Math.floor(wy - DARK_REACH) >> 4, y1 = (int) Math.floor(wy + DARK_REACH) + 1 >> 4;
        int z0 = (int) Math.floor(wz - DARK_REACH) >> 4, z1 = (int) Math.floor(wz + DARK_REACH) + 1 >> 4;
        for (int sx = x0; sx <= x1; sx++) {
            for (int sy = y0; sy <= y1; sy++) {
                for (int sz = z0; sz <= z1; sz++) {
                    if (!darkSection(sx, sy, sz)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * Each corner of the smooth skin takes the block light eased between the eight blocks round it (as vanilla's
     * smooth lighting does), so no block is lit as a square of its own; and its colour fades toward black under
     * {@link #DARK_BELOW}. (The slow darkening over the body, {@link DepthLook#mottle}, is taken once a block: it
     * changes too slowly to step, and per corner it cost a third of the frame.)
     */
    private static final VertexList.Corners CORNERS = new VertexList.Corners() {
        private float lx = Float.NaN, ly, lz;
        private double last;

        /** The light at a corner, kept for the shade asked next at the same place. */
        private double at(float x, float y, float z) {
            if (x != lx || y != ly || z != lz) {
                lx = x;
                ly = y;
                lz = z;
                // The creature's skin is lifted a little over the game's light where any falls on it, so the patch
                // the lantern finds reads in the frame; where none falls it stays black.
                last = Math.min(15, blockAt(x, y, z) * LIFT_LIGHT);
            }
            return last;
        }

        @Override
        public int light(float x, float y, float z) {
            return (int) Math.round(at(x, y, z) * 16);
        }

        @Override
        public float shade(float x, float y, float z) {
            double light = at(x, y, z);
            double u = cu - x, v = y + cv, w = z + cw;
            return (float) Math.min(1, 0.1 + 0.9 * light / DARK_BELOW);
        }
    };

    private static final double LIFT_LIGHT = 1.3;

    /** The block light at a point given from the camera in the body's axes, eased across blocks. */
    static double blockAt(double x, double y, double z) {
        // world(x, y, z) less half a block, worked out in place: this runs for every corner drawn.
        double[] f = pose.f(), up = pose.up(), side = pose.side();
        double fx = camX + x * f[0] + y * up[0] + z * side[0] - 0.5, fy = camY + x * f[1] + y * up[1] + z * side[1] - 0.5,
                fz = camZ + x * f[2] + y * up[2] + z * side[2] - 0.5;
        int bx = (int) Math.floor(fx), by = (int) Math.floor(fy), bz = (int) Math.floor(fz);
        double tx = fx - bx, ty = fy - by, tz = fz - bz, sum = 0;
        for (int c = 0; c < 8; c++) {
            int ax = c & 1, ay = c >> 1 & 1, az = c >> 2 & 1;
            double weight = (ax == 1 ? tx : 1 - tx) * (ay == 1 ? ty : 1 - ty) * (az == 1 ? tz : 1 - tz);
            if (weight > 0) {
                sum += weight * blockLight(bx + ax, by + ay, bz + az);
            }
        }
        return sum;
    }

    /** The funnel's walls going black with depth, past what the light reaches (a shade factor for {@code dent} in). */
    private static double fade(double dent) {
        return dent < 4 ? 1 : Math.max(0, 1 - (dent - 4) / 14);
    }

    /** How much darker the layer under the skin is drawn than the skin over it. */
    private static final double UNDER_DIM = 0.6;

    /** One copy lit flat by the light of the block at its middle: cheap, for what is seen only through cracks. */
    private static void emitFlat(VertexConsumer out, VertexList mesh, double x, double y, double z, int hidden,
                                 double dim) {
        hidden = unseen(x, y, z, hidden);
        if (hidden < 0) {
            return;
        }
        double[] w = world(x + 0.5, y + 0.5, z + 0.5, WORLD);
        double light = Math.min(15, blockLight((int) Math.floor(w[0]), (int) Math.floor(w[1]), (int) Math.floor(w[2]))
                * LIFT_LIGHT);
        float shade = (float) (dim * Math.min(1, 0.1 + 0.9 * light / DARK_BELOW));
        int lit = (int) Math.round(light * 16);
        vertices += mesh.emitLit(out, (float) x, (float) y, (float) z, hidden, lit, shade);
        if (holds(x, y, z)) {
            vertices += mesh.emitInsideLit(out, (float) x, (float) y, (float) z, lit, shade);
        }
        copies++;
    }

    /** One copy of the smooth skin, its corners lit smoothly ({@link #CORNERS}). */
    private static void emitSmooth(VertexConsumer out, VertexList mesh, double x, double y, double z, int hidden,
                                   double dim) {
        hidden = unseen(x, y, z, hidden);
        if (hidden < 0) {
            return;
        }
        if (dark(x, y, z)) {
            // No light near it: each corner as CORNERS lights one in the dark, none of them looked at.
            float shade = (float) dim * DARK_SHADE;
            vertices += mesh.emitLit(out, (float) x, (float) y, (float) z, hidden, 0, shade);
            if (holds(x, y, z)) {
                vertices += mesh.emitInsideLit(out, (float) x, (float) y, (float) z, 0, shade);
            }
            copies++;
            return;
        }
        vertices += mesh.emitCorners(out, (float) x, (float) y, (float) z, hidden, CORNERS, (float) dim);
        if (holds(x, y, z)) {
            float mx = (float) x + 0.5f, my = (float) y + 0.5f, mz = (float) z + 0.5f;
            vertices += mesh.emitInsideLit(out, (float) x, (float) y, (float) z, CORNERS.light(mx, my, mz),
                    (float) dim * CORNERS.shade(mx, my, mz));
        }
        copies++;
    }

    // ---- the eye: the hide caving into a funnel that follows the player, a black lens in it, a white pupil on it ----

    /** The most the funnel opens or fills back in one frame: under a block of its depth. */
    private static final double OPEN_STEP = 0.8 / DepthLook.FUNNEL_DEEP;
    /** The most the funnel travels over the flank in one frame (blocks): its steepest wall then sinks under a block. */
    private static final double TRAVEL_STEP = 0.12;
    /** The funnel: where it is on the flank, how open, its throat. */
    static double funnelU = Double.NaN, funnelTheta, funnelOpen, throat = DepthLook.THROAT_WIDE;
    private static double funnelAt = Double.NaN;
    /** The lantern's beam on the eye now, and eased (0..1). */
    static boolean beamOn;
    static double lit;
    /** The lantern's beam counts as falling on the pupil within this angle of the look and this far (blocks). */
    private static final double BEAM_COS = Math.cos(Math.toRadians(9)), BEAM_REACH = 22;
    /** The oil's block, the eye's black is made of. */
    static VertexList oilMesh;

    /**
     * Moves the funnel for this frame: toward the point of the flank nearest the camera, eased and a touch late, with
     * small quick corrections now and then; its throat tightening while the lantern's beam falls into it; the lens in
     * it sliding toward the player; the pupil on the lens to the point nearest the player, eased and a touch late; and
     * the pupil shrinking over four ticks of the scene's time while the beam is on it.
     */
    private static void funnel(double t, Vector3f lookWorld) {
        double wide = DepthClient.chaseTime(0) >= 0 ? 0 : DepthEyes.open(t);
        // Never more than a step a frame, so no column of the funnel sinks more than a block between two frames however
        // late a frame comes (three ticks' opening popped copies at the throat); a cut of the scene takes it at once.
        boolean cut = Double.isNaN(funnelAt) || Math.abs(t - funnelAt) > 0.5;
        funnelOpen = cut ? wide : funnelOpen + Math.max(-OPEN_STEP, Math.min(OPEN_STEP, wide - funnelOpen));
        // Moved by the scene's own time, so a slowed film sees it move as slowly as everything else.
        double dt = Double.isNaN(funnelAt) ? 0 : Math.max(0, Math.min(0.5, t - funnelAt));
        funnelAt = t;
        // It keeps itself where the player looks at the flank (DepthEyes.place).
        double[] target = DepthEyes.place(DepthLook.funnelTarget(su, sv, sw), funnelOpen <= 0,
                -dot(lookWorld, pose.f()), dot(lookWorld, pose.up()), dot(lookWorld, pose.side()));
        if (Double.isNaN(funnelU) || funnelOpen <= 0) {
            funnelU = target[0];
            funnelTheta = target[1];
        } else {
            // It crawls and does not twitch: its pupils do the following.
            double k = 1 - Math.exp(-dt / DepthEyes.travel(t));
            // Its travel, too, never more than a step a frame (a late frame took it far enough to pop copies).
            funnelU += Math.max(-TRAVEL_STEP, Math.min(TRAVEL_STEP, (target[0] - funnelU) * k));
            funnelTheta += Math.max(-TRAVEL_STEP, Math.min(TRAVEL_STEP, DepthBody.RADIUS * (Math.IEEEremainder(
                    target[1] - funnelTheta, 2 * Math.PI) * k))) / DepthBody.RADIUS;
        }
        boolean beam = false;
        if (funnelOpen > 0) {
            // The beam counts as on the eye when it falls on the eye's middle on the skin.
            double[] middle = DepthLook.under(funnelU, funnelTheta, 0);
            double[] on2 = world(cu - middle[0], middle[1] - cv, middle[2] - cw);
            double px = on2[0] - eyeX, py = on2[1] - eyeY, pz = on2[2] - eyeZ, pd = Math.sqrt(px * px + py * py + pz * pz);
            double along = (px * lookWorld.x() + py * lookWorld.y() + pz * lookWorld.z()) / Math.max(1e-6, pd);
            beam = pd < BEAM_REACH && along > BEAM_COS;
        }
        double want = beam ? DepthLook.THROAT_TIGHT : DepthLook.THROAT_WIDE;
        throat += (want - throat) * (1 - Math.exp(-dt / (beam ? 0.2 : 1.2)));
        beamOn = beam;
        lit += ((beam ? 1 : 0) - lit) * (1 - Math.exp(-dt / (beam ? 0.12 : 0.3)));
        DepthEyes.update(t, dt);
    }

    /**
     * This frame's dents by cell: a drawn cell near the eye asks for its own and its four neighbours' (to reach down to
     * the deepest of them), so each was worked out up to five times a frame. NaN: not yet this frame.
     */
    private static final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap dents =
            new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();

    static {
        dents.defaultReturnValue(Double.NaN);
    }

    /** {@link #dent} at the middle of cell {@code (i, j, k)}, worked out once a frame. */
    private static double dentOf(int i, int j, int k) {
        if (asBefore) {
            return dent(i, j, k);
        }
        long key = (long) i << 20 | (long) (j + 512) << 10 | (k + 512);
        double v = dents.get(key);
        if (Double.isNaN(v)) {
            v = dent(i, j, k);
            dents.put(key, v);
        }
        return v;
    }

    /** How far the hide at the middle of cell {@code (i, j, k)} is pushed in by the funnel (blocks; negative at its lip). */
    private static double dent(int i, int j, int k) {
        double u = i + 0.5;
        double turn = Math.IEEEremainder(arc(j, k) - funnelTheta, 2 * Math.PI) * DepthBody.RADIUS;
        double r = Math.hypot(u - funnelU, turn);
        // Never a neat ring: its distance from the middle wavers with the way round it, slowly over time (the pit's
        // rings stay still: a step of them crossing a cell would jump).
        double round = Math.atan2(turn, u - funnelU);
        r *= 1 + 0.5 * (DepthLook.noise(1.6 * Math.cos(round) + now * 0.05, 1.6 * Math.sin(round) + 11) - 0.5);
        return DepthEyes.dent(r, funnelOpen, throat);
    }

    /** Cells across the body within this of its axis either way keep their angle round it ({@link #arc}). */
    private static final int ARC = 160;
    private static final double[] arcs = new double[4 * ARC * ARC];

    static {
        java.util.Arrays.fill(arcs, Double.NaN);
    }

    /**
     * The angle round the body's axis of the middle of cell {@code (j, k)} across it, {@code atan2(j + 0.5, k + 0.5)},
     * worked out once a cell and kept (NaN: not yet): asked for every cell drawn every frame, it was a tenth of the
     * hide's time under a shader pack.
     */
    private static double arc(int j, int k) {
        int a = j + ARC, b = k + ARC;
        if (asBefore || (a | b) < 0 || a >= 2 * ARC || b >= 2 * ARC) {
            return Math.atan2(j + 0.5, k + 0.5);
        }
        double v = arcs[a * 2 * ARC + b];
        if (Double.isNaN(v)) {
            v = arcs[a * 2 * ARC + b] = Math.atan2(j + 0.5, k + 0.5);
        }
        return v;
    }

    /** The light (packed) at a point of the body's space, as a copy there would take it. */
    static int lightAt(double[] p) {
        return (int) Math.round(Math.min(15, blockAt(cu - p[0], p[1] - cv, p[2] - cw) * LIFT_LIGHT) * 16);
    }



    // ---- the pop counter ----

    /** Every copy of the skin near the camera last frame, and those of them that could be seen; and the count so far. */
    private static it.unimi.dsi.fastutil.longs.LongOpenHashSet lastAll = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(),
            lastSeen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(), nowAll = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(),
            nowSeen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    private static long popsTotal, popsLogged;
    private static double popT = Double.NaN, popX, popY, popZ;
    /** Copies within this far of the camera are counted; the set reaches a little farther so none counts for entering it. */
    private static final double POP_SEEN = 24, POP_KEPT = 27;
    /** Copies are counted only well inside the drawn cone, so a turn of the view brings none in or out of the count. */
    private static final double POP_COS = Math.cos(Math.toRadians(52));
    private static float popLookX, popLookY, popLookZ;

    /** Whether this frame counts the pops ({@link tremor.core.depth.DepthFilm#pops}: a film's check, never in play). */
    private static boolean countPops;

    /** Notes a copy of the skin this frame: cell {@code (i, j, k)}, its {@code m}th copy in from its outer block. */
    static void note(int i, int j, int k, int m, boolean seen) {
        if (!countPops || rehearsing) {
            return;
        }
        long key = ((long) i << 30 | (long) (j + 512) << 20 | (long) (k + 512) << 10) * 16 + Math.min(15, m);
        nowAll.add(key);
        if (seen) {
            nowSeen.add(key);
        }
    }

    /**
     * Counts the copies that came or went since last frame while any part of them could be seen (not wholly behind
     * their neighbours' faces), and logs the running total whenever it grows: it must stay where it is while the
     * funnel opens, travels and closes, and while the body glides.
     */
    private static void countPops() {
        if (!countPops) {
            return;
        }
        long pops = 0;
        var it = nowSeen.iterator();
        while (it.hasNext()) {
            if (!lastAll.contains(it.nextLong())) {
                pops++;
            }
        }
        it = lastSeen.iterator();
        while (it.hasNext()) {
            if (!nowAll.contains(it.nextLong())) {
                pops++;
            }
        }
        // A jump of the scene or the camera (a film's cut) is no pop: only count when the last frame was moments ago.
        if (lastAll.isEmpty()) {
            pops = 0;
        }
        popsTotal += pops;
        if (popsTotal != popsLogged) {
            tremor.Tremor.LOGGER.info("depth pops: +{} (total {}) at {} s", popsTotal - popsLogged, popsTotal,
                    String.format(java.util.Locale.ROOT, "%.2f", now));
            popsLogged = popsTotal;
        }
        var swap = lastAll;
        lastAll = nowAll;
        nowAll = swap;
        nowAll.clear();
        swap = lastSeen;
        lastSeen = nowSeen;
        nowSeen = swap;
        nowSeen.clear();
    }

    /** The models' bake the meshes were made after ({@link DepthClient#bakes}). */
    private static int bakedAt;

    /** The oil's and the teeth's meshes, baked once per level and again after the game's models are baked anew. */
    private static void bake(ClientLevel level) {
        if (bakedFor == level && oilMesh != null && bakedAt == DepthClient.bakes()) {
            return;
        }
        bakedFor = level;
        bakedAt = DepthClient.bakes();
        oilMesh = DeformationRenderer.bakeSolid(level, tremor.block.TremorBlocks.OIL_MASS.get().defaultBlockState());
        teethMeshes = new ArrayList<>();
        for (var block : tremor.block.TremorBlocks.DEPTH_TEETH) {
            teethMeshes.add(DeformationRenderer.bakeSolid(level, block.get().defaultBlockState()));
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
