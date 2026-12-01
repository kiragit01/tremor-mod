package tremor.client.render;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import tremor.Tremor;
import tremor.core.shape.PixelMound;
import tremor.network.TremorSleuthPayload;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SequencedMap;

/**
 * Draws the pixel sleuths ({@link TremorSleuthPayload}; the user's drawing and words, 2026-11-12): pieces of the ground 4
 * to 6 texels a side, anchored and never sliding, pushed out and sunk back as a small round bump passes beneath,
 * overlapping into one lump ({@link PixelMound}), each textured from the block it stands out of, lit as the air in front
 * of it and shaded as vanilla shades a block's faces, so it reads as the ground itself bulging. On a floor a piece's top
 * is the block's top at that spot and its sides the block's side (or, where the top differs from the sides, as on grass,
 * the top running on past the piece's edge); on a wall or a roof (the owner, 2026-11-28) all of it is that face of the
 * block, its sides the face running on past the piece's edge. The bump is round in the world: near an edge of the ground
 * the faces round the corner bulge too, as far as it reaches them, so one going from a floor up a wall or over the edge
 * of a step bends round it. A cell sits on its own block's face, so a sleuth crossing onto another block takes that
 * block's look; cells over anything but the face of a full block, open in front, are left out. It moves smoothly between
 * the server's snapshots, grows in and sinks away a texel at a time. Render thread only.
 */
public final class SleuthRenderer {
    /** Ticks a sleuth takes to grow in or sink away. */
    static final int GROW = 10;
    /** Drawn this many ticks behind the latest snapshot, so that there are two to move between (they come every 2). */
    static final double DELAY = 2;
    private static final float T = 1 / 16f;

    private static final class Sleuth {
        double px, py, pz, cx, cy, cz;
        long pt, ct, born;
        long goneAt = Long.MIN_VALUE;
    }

    /** The sprites and tints of a block's faces, by {@link Direction} ordinal. */
    private record Faces(TextureAtlasSprite[] sprite, int[] tint) {
    }

    /** Faces this near the middle of a bump (blocks) may bulge: past it its pieces stay under a texel ({@link PixelMound}). */
    private static final double NEAR = 0.55;
    /** By Direction ordinal: the world axis (0 x, 1 y, 2 z) of a face's normal, which way it points, and its two other axes. */
    private static final int[] N_AXIS = {1, 1, 2, 2, 0, 0}, SIGN = {-1, 1, -1, 1, -1, 1};
    private static final int[] U_AXIS = {0, 0, 0, 0, 2, 2}, V_AXIS = {2, 2, 1, 1, 1, 1};
    /** By Direction ordinal: the two axes along a face, the first crossed with the second its outward normal. */
    private static final int[] A_AXIS = {0, 2, 1, 0, 2, 1}, B_AXIS = {2, 0, 0, 1, 1, 2};
    private static final Direction[] DIRECTIONS = Direction.values();

    private static final Map<Integer, Sleuth> SLEUTHS = new HashMap<>();
    private static final Map<BlockState, Faces> FACES = new HashMap<>();
    /** The models were baked anew (a resource pack, the mipmap levels): the sprites of {@link #FACES} are old. */
    private static volatile boolean facesStale;
    private static ClientLevel owner;
    private static MultiBufferSource.BufferSource buffers;
    private static long costNanos, costFrames, costCuboids;

    private SleuthRenderer() {
    }

    public static void accept(TremorSleuthPayload p) {
        double[] at = p.points();
        for (int i = 0; i < p.ids().length; i++) {
            accept(p.ids()[i], p.gameTime(), at[3 * i], at[3 * i + 1], at[3 * i + 2]);
        }
        for (int id : p.gone()) {
            Sleuth s = SLEUTHS.get(id);
            if (s != null && s.goneAt == Long.MIN_VALUE) {
                s.goneAt = p.gameTime();
            }
        }
    }

    /** Sleuth {@code id} is at {@code x, y, z} at game time {@code time}. */
    private static void accept(int id, long time, double x, double y, double z) {
        Sleuth s = SLEUTHS.get(id);
        if (s == null) {
            s = new Sleuth();
            s.born = time;
            s.cx = x;
            s.cy = y;
            s.cz = z;
            s.ct = time - 2;
            SLEUTHS.put(id, s);
        }
        s.px = s.cx;
        s.py = s.cy;
        s.pz = s.cz;
        s.pt = s.ct;
        s.cx = x;
        s.cy = y;
        s.cz = z;
        s.ct = time;
    }

    /** Mod bus: after a resource reload the faces are looked up again, on the render thread at the next frame. */
    public static void onModelBakingCompleted(net.neoforged.neoforge.client.event.ModelEvent.BakingCompleted event) {
        facesStale = true;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != owner) {
            SLEUTHS.clear();
            FACES.clear();
            owner = level;
        }
        if (facesStale) {
            facesStale = false;
            FACES.clear();
        }
        if (level == null || SLEUTHS.isEmpty()) {
            return;
        }
        long start = System.nanoTime();
        double t = level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false) - DELAY;
        net.minecraft.world.phys.Vec3 cam = event.getCamera().getPosition();
        net.minecraft.client.renderer.culling.Frustum frustum = event.getFrustum();
        MultiBufferSource.BufferSource out = buffers();
        VertexConsumer vc = out.getBuffer(RenderType.solid());
        int cuboids = 0;
        for (Iterator<Sleuth> it = SLEUTHS.values().iterator(); it.hasNext(); ) {
            Sleuth s = it.next();
            double grow = Math.max(0, Math.min(1, (t - s.born) / GROW));
            double sink = s.goneAt == Long.MIN_VALUE ? 1 : 1 - Math.max(0, Math.min(1, (t - s.goneAt) / GROW));
            if (sink <= 0) {
                it.remove();
                continue;
            }
            double a = s.ct == s.pt ? 1 : Math.max(0, Math.min(1, (t - s.pt) / (s.ct - s.pt)));
            double x = s.px + (s.cx - s.px) * a, y = s.py + (s.cy - s.py) * a, z = s.pz + (s.cz - s.pz) * a;
            // Out of sight, nothing to draw (a crowd of them round the player: most are behind or aside).
            if (frustum.isVisible(new net.minecraft.world.phys.AABB(x - 1, y - 1, z - 1, x + 1, y + 1, z + 1))) {
                cuboids += draw(level, mc, vc, cam, x, y, z, Math.min(grow, sink));
            }
        }
        out.endBatch(RenderType.solid());
        costNanos += System.nanoTime() - start;
        costCuboids += cuboids;
        if (++costFrames == 600) {
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Pixel sleuths: %d drawn, %.0f pieces, %.3f ms a frame "
                    + "(average of %d frames)", SLEUTHS.size(), costCuboids / (double) costFrames,
                    costNanos / 1e6 / costFrames, costFrames));
            costNanos = costFrames = costCuboids = 0;
        }
    }

    /**
     * One sleuth's lump round its point {@code x, y, z} (blocks, on the face of the ground it is on): on every face plane
     * near enough, the pieces standing up off it ({@link PixelMound#pieces}, as high as the bump is round the point in
     * the world), on a floor as {@link #floorPiece}, elsewhere as {@link #facePiece}; returns how many it drew.
     */
    private static int draw(ClientLevel level, Minecraft mc, VertexConsumer vc, net.minecraft.world.phys.Vec3 cam,
                            double x, double y, double z, double scale) {
        int drawn = 0;
        double[] at = {x, y, z};
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int d = 0; d < DIRECTIONS.length; d++) {
            int na = N_AXIS[d];
            for (int k = (int) Math.ceil(at[na] - NEAR); k <= (int) Math.floor(at[na] + NEAR); k++) {
                double over = (at[na] - k) * 16 * SIGN[d]; // texels out of the plane, on its open side
                if (over < -0.5 || !anyExposed(level, d, k, at[U_AXIS[d]], at[V_AXIS[d]], pos)) {
                    continue;
                }
                // Every floor's pieces lie on one lattice, as they always did; the other planes each on one of their own.
                long salt = d == Direction.UP.ordinal() ? 0 : (d + 1) * 0x9E3779B97F4A7C15L ^ k * 0xD1B54A32D192ED03L;
                for (PixelMound.Piece p : PixelMound.pieces(at[U_AXIS[d]] * 16, at[V_AXIS[d]] * 16, Math.max(0, over),
                        scale, salt)) {
                    drawn += d == Direction.UP.ordinal() ? floorPiece(level, mc, vc, cam, p, k - 1, pos)
                            : facePiece(level, mc, vc, cam, p, d, k, pos);
                }
            }
        }
        return drawn;
    }

    /**
     * Whether any block face on plane {@code k} of face {@code d} near {@code u, v} (blocks along the plane's axes) is
     * open ground a piece may stand out of: most planes round a bump have none, and are passed by. As near as a piece
     * can lie: its height is of its uncut middle, within {@link #NEAR}, and it may be cut to a sliver of the block before.
     */
    private static boolean anyExposed(ClientLevel level, int d, int k, double u, double v,
                                      BlockPos.MutableBlockPos pos) {
        int na = N_AXIS[d], n = SIGN[d] > 0 ? k - 1 : k;
        int[] block = new int[3];
        block[na] = n;
        double near = NEAR + 0.2;
        for (int bu = (int) Math.floor(u - near); bu <= (int) Math.floor(u + near); bu++) {
            for (int bv = (int) Math.floor(v - near); bv <= (int) Math.floor(v + near); bv++) {
                block[U_AXIS[d]] = bu;
                block[V_AXIS[d]] = bv;
                pos.set(block[0], block[1], block[2]);
                if (level.getBlockState(pos).isCollisionShapeFullBlock(level, pos)) {
                    pos.move(DIRECTIONS[d]);
                    if (level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * A piece of a floor: a box from the top of the floor block at {@code y} in its column, textured from that block (its
     * top from the block's top over the piece's texels, its sides from the bottom rows of the block's side, below a grass
     * block's fringe); 0 where that is no full block with nothing over it.
     */
    private static int floorPiece(ClientLevel level, Minecraft mc, VertexConsumer vc, net.minecraft.world.phys.Vec3 cam,
                                  PixelMound.Piece p, int y, BlockPos.MutableBlockPos pos) {
        int bx = Math.floorDiv(p.x(), 16), bz = Math.floorDiv(p.z(), 16);
        if (floorOf(level, bx, bz, y) != y) {
            return 0;
        }
        pos.set(bx, y, bz);
        BlockState state = level.getBlockState(pos);
        Faces f = faces(mc, state);
        TextureAtlasSprite fTop = f.sprite[Direction.UP.ordinal()], fSide = f.sprite[Direction.NORTH.ordinal()];
        int topTint = f.tint[Direction.UP.ordinal()], sideTint = f.tint[Direction.NORTH.ordinal()];
        int light = LevelRenderer.getLightColor(level, pos.above());
        int ix = p.x() - bx * 16, iz = p.z() - bz * 16; // its texels in the block
        float x0 = (float) (p.x() * T - cam.x), x1 = x0 + p.w() * T;
        float z0 = (float) (p.z() * T - cam.z), z1 = z0 + p.l() * T;
        float base = (float) (y + 1 - cam.y);
        // A hair apart by its place, so that two pieces as high do not flicker where they overlap.
        float top = base + (float) (p.h() * T) + ((p.x() * 7 + p.z() * 13) & 7) * 0.0004f;
        TextureAtlasSprite s = fTop;
        quad(vc, x0, top, z0, x0, top, z1, x1, top, z1, x1, top, z0, colour(mc, level, state, pos, topTint, 1f),
                s.getU(ix * T), s.getV(iz * T), s.getU((ix + p.w()) * T), s.getV((iz + p.l()) * T), light, 0, 1, 0);
        if (s != fSide) {
            turfSides(vc, s, colour(mc, level, state, pos, topTint, 0.8f),
                    colour(mc, level, state, pos, topTint, 0.6f), x0, x1, z0, z1, base, top, ix, iz, p, light);
            return 1;
        }
        TextureAtlasSprite ss = fSide;
        float rows = (float) Math.min(1, p.h() * T);
        float sv0 = ss.getV(1 - rows), sv1 = ss.getV(1);
        int sideZ = colour(mc, level, state, pos, sideTint, 0.8f);
        int sideX = colour(mc, level, state, pos, sideTint, 0.6f);
        float nu0 = ss.getU((16 - ix - p.w()) * T), nu1 = ss.getU((16 - ix) * T);
        float su0 = ss.getU(ix * T), su1 = ss.getU((ix + p.w()) * T);
        float wu0 = ss.getU(iz * T), wu1 = ss.getU((iz + p.l()) * T);
        float eu0 = ss.getU((16 - iz - p.l()) * T), eu1 = ss.getU((16 - iz) * T);
        quad(vc, x1, top, z0, x1, base, z0, x0, base, z0, x0, top, z0, sideZ, nu0, sv0, nu1, sv1, light, 0, 0, -1);
        quad(vc, x0, top, z1, x0, base, z1, x1, base, z1, x1, top, z1, sideZ, su0, sv0, su1, sv1, light, 0, 0, 1);
        quad(vc, x0, top, z0, x0, base, z0, x0, base, z1, x0, top, z1, sideX, wu0, sv0, wu1, sv1, light, -1, 0, 0);
        quad(vc, x1, top, z1, x1, base, z1, x1, base, z0, x1, top, z0, sideX, eu0, sv0, eu1, sv1, light, 1, 0, 0);
        return 1;
    }

    /**
     * A piece of a wall or a roof: a box out of face {@code d} (Direction ordinal) of the block whose face lies on plane
     * {@code k} of that axis, all of it that face of the block: its front over the piece's texels, its sides the face's
     * texels running on past the piece's edge as if bent over it ({@link PixelMound#fold}); 0 where that is no full
     * block open in front.
     */
    private static int facePiece(ClientLevel level, Minecraft mc, VertexConsumer vc, net.minecraft.world.phys.Vec3 cam,
                                 PixelMound.Piece p, int d, int k, BlockPos.MutableBlockPos pos) {
        int ua = U_AXIS[d], va = V_AXIS[d], na = N_AXIS[d], sign = SIGN[d];
        int bu = Math.floorDiv(p.x(), 16), bv = Math.floorDiv(p.z(), 16);
        int[] block = new int[3];
        block[ua] = bu;
        block[va] = bv;
        block[na] = sign > 0 ? k - 1 : k;
        pos.set(block[0], block[1], block[2]);
        BlockState state = level.getBlockState(pos);
        Direction dir = DIRECTIONS[d];
        BlockPos front = pos.relative(dir);
        if (!state.isCollisionShapeFullBlock(level, pos)
                || !level.getBlockState(front).getCollisionShape(level, front).isEmpty()) {
            return 0;
        }
        Faces f = faces(mc, state);
        TextureAtlasSprite s = f.sprite[d];
        int tint = f.tint[d];
        int light = LevelRenderer.getLightColor(level, front);
        double[] c = {cam.x, cam.y, cam.z};
        // The box, camera-relative: [lo, hi] on each axis; out of the plane a hair apart by its place, as on a floor.
        float[] lo = new float[3], hi = new float[3];
        lo[ua] = (float) (p.x() * T - c[ua]);
        hi[ua] = lo[ua] + p.w() * T;
        lo[va] = (float) (p.z() * T - c[va]);
        hi[va] = lo[va] + p.l() * T;
        float plane = (float) (k - c[na]);
        float out = plane + sign * ((float) (p.h() * T) + ((p.x() * 7 + p.z() * 13) & 7) * 0.0004f);
        lo[na] = Math.min(plane, out);
        hi[na] = Math.max(plane, out);
        int iu = p.x() - bu * 16, iv = p.z() - bv * 16; // its texels on the block's face
        box(vc, d, lo, hi, d, iu, iv, p.w(), p.l(), s, colour(mc, level, state, pos, tint,
                level.getShade(dir, true)), light);
        for (int side : new int[]{ua, va}) {
            for (int way = -1; way <= 1; way += 2) {
                Direction sideDir = Direction.fromAxisAndDirection(Direction.Axis.VALUES[side],
                        way > 0 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
                box(vc, sideDir.ordinal(), lo, hi, d, iu, iv, p.w(), p.l(), s, colour(mc, level, state, pos,
                        tint, level.getShade(sideDir, true)), light);
            }
        }
        return 1;
    }

    /**
     * The face {@code side} (Direction ordinal) of a piece's box {@code lo..hi} standing out of face {@code d} of its
     * block: the front ({@code side == d}) textured from that face over the piece's texels {@code iu, iv} (its size
     * {@code w, l}); a side from the texels of the front's edge on that side running on past it as far as the side
     * reaches down (folded back inside the block where they would leave it), so the face reads as bent over the edge.
     */
    private static void box(VertexConsumer vc, int side, float[] lo, float[] hi, int d, int iu, int iv, int w, int l,
                            TextureAtlasSprite s, int colour, int light) {
        int sa = A_AXIS[side], sb = B_AXIS[side], sn = N_AXIS[side];
        int ua = U_AXIS[d], va = V_AXIS[d];
        float[] p = new float[3];
        p[sn] = SIGN[side] > 0 ? hi[sn] : lo[sn];
        float[] nrm = {0, 0, 0};
        nrm[sn] = SIGN[side];
        float[][] corner = {{lo[sa], lo[sb]}, {hi[sa], lo[sb]}, {hi[sa], hi[sb]}, {lo[sa], hi[sb]}};
        for (float[] ab : corner) {
            p[sa] = ab[0];
            p[sb] = ab[1];
            // Its texel on the block's face: by where it lies along the face; on a side, folded over the edge by how far
            // down from the front it lies.
            float tu = iu + (p[ua] - lo[ua]) / T, tv = iv + (p[va] - lo[va]) / T;
            if (side != d) {
                int na = N_AXIS[d];
                float run = (SIGN[d] > 0 ? hi[na] - p[na] : p[na] - lo[na]) / T; // texels down from the front
                if (sn == ua) {
                    tu = PixelMound.fold(SIGN[side] > 0 ? iu + w : iu, run, SIGN[side]);
                } else {
                    tv = PixelMound.fold(SIGN[side] > 0 ? iv + l : iv, run, SIGN[side]);
                }
            }
            float[] uv = sprite(d, tu, tv);
            vc.addVertex(p[0], p[1], p[2], colour, s.getU(uv[0] * T), s.getV(uv[1] * T), OverlayTexture.NO_OVERLAY,
                    light, nrm[0], nrm[1], nrm[2]);
        }
    }

    /**
     * Where on its sprite (texels) vanilla draws the point {@code u, v} texels into a block's face {@code d} along that
     * face's axes ({@link #U_AXIS}, {@link #V_AXIS}): a cube's own uv by face.
     */
    private static float[] sprite(int d, float u, float v) {
        return switch (DIRECTIONS[d]) {
            case UP -> new float[]{u, v};
            case DOWN, SOUTH, WEST -> new float[]{u, 16 - v};
            case NORTH, EAST -> new float[]{16 - u, 16 - v};
        };
    }

    /**
     * The sides of a piece on a block whose top differs from its sides (grass, podzol, mycelium, the nyliums...): each
     * side takes the top's texels running on from that edge of the piece's top ({@link PixelMound#fold}), tinted as
     * the top, so the low mound reads as turf heaving rather than clods of dirt (the user, 2026-11-13).
     */
    private static void turfSides(VertexConsumer vc, TextureAtlasSprite s, int sideZ, int sideX, float x0, float x1,
                                  float z0, float z1, float base, float top, int ix, int iz, PixelMound.Piece p,
                                  int light) {
        float d = (float) p.h();
        float w0 = ix, w1 = ix + p.w(), n0 = iz, n1 = iz + p.l(); // the top's edges, texels in the block
        float north = PixelMound.fold(n0, d, -1), south = PixelMound.fold(n1, d, 1);
        float west = PixelMound.fold(w0, d, -1), east = PixelMound.fold(w1, d, 1);
        quad4(vc, s, sideZ, light, 0, 0, -1, x1, top, z0, w1, n0, x1, base, z0, w1, north, x0, base, z0, w0, north,
                x0, top, z0, w0, n0);
        quad4(vc, s, sideZ, light, 0, 0, 1, x0, top, z1, w0, n1, x0, base, z1, w0, south, x1, base, z1, w1, south,
                x1, top, z1, w1, n1);
        quad4(vc, s, sideX, light, -1, 0, 0, x0, top, z0, w0, n0, x0, base, z0, west, n0, x0, base, z1, west, n1,
                x0, top, z1, w0, n1);
        quad4(vc, s, sideX, light, 1, 0, 0, x1, top, z1, w1, n1, x1, base, z1, east, n1, x1, base, z0, east, n0,
                x1, top, z0, w1, n0);
    }

    /** A quad of four corners, each with its own texel (u, v in the sprite, 0..16). */
    private static void quad4(VertexConsumer vc, TextureAtlasSprite s, int colour, int light, float nx, float ny,
                              float nz, float ax, float ay, float az, float au, float av, float bx, float by, float bz,
                              float bu, float bv, float cx, float cy, float cz, float cu, float cv, float dx, float dy,
                              float dz, float du, float dv) {
        vc.addVertex(ax, ay, az, colour, s.getU(au * T), s.getV(av * T), OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        vc.addVertex(bx, by, bz, colour, s.getU(bu * T), s.getV(bv * T), OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        vc.addVertex(cx, cy, cz, colour, s.getU(cu * T), s.getV(cv * T), OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        vc.addVertex(dx, dy, dz, colour, s.getU(du * T), s.getV(dv * T), OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
    }

    /** A quad in vanilla's order: its first corner at {@code u0 v0}, then {@code u0 v1}, {@code u1 v1}, {@code u1 v0}. */
    private static void quad(VertexConsumer vc, float ax, float ay, float az, float bx, float by, float bz, float cx,
                             float cy, float cz, float dx, float dy, float dz, int colour, float u0, float v0, float u1,
                             float v1, int light, float nx, float ny, float nz) {
        vc.addVertex(ax, ay, az, colour, u0, v0, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        vc.addVertex(bx, by, bz, colour, u0, v1, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        vc.addVertex(cx, cy, cz, colour, u1, v1, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
        vc.addVertex(dx, dy, dz, colour, u1, v0, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
    }

    /** The floor of column {@code bx, bz} at {@code y} or a block up or down: a full block with nothing over it. */
    private static int floorOf(ClientLevel level, int bx, int bz, int y) {
        for (int dy : new int[]{0, 1, -1}) {
            BlockPos p = new BlockPos(bx, y + dy, bz);
            if (level.getBlockState(p).isCollisionShapeFullBlock(level, p)
                    && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) {
                return y + dy;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static Faces faces(Minecraft mc, BlockState state) {
        return FACES.computeIfAbsent(state, s -> {
            BakedModel model = mc.getBlockRenderer().getBlockModel(s);
            TextureAtlasSprite particle = model.getParticleIcon(ModelData.EMPTY);
            TextureAtlasSprite[] sprites = new TextureAtlasSprite[DIRECTIONS.length];
            int[] tints = new int[DIRECTIONS.length];
            for (Direction d : DIRECTIONS) {
                BakedQuad quad = first(model.getQuads(s, d, RandomSource.create(42), ModelData.EMPTY, null));
                sprites[d.ordinal()] = quad == null ? particle : quad.getSprite();
                tints[d.ordinal()] = quad == null ? -1 : quad.getTintIndex();
            }
            return new Faces(sprites, tints);
        });
    }

    private static BakedQuad first(List<BakedQuad> quads) {
        return quads.isEmpty() ? null : quads.get(0);
    }

    /** The face's colour: the block's tint (grass by its biome) if the face is tinted, darkened by {@code shade}. */
    private static int colour(Minecraft mc, ClientLevel level, BlockState state, BlockPos pos, int tint, float shade) {
        int rgb = tint < 0 ? 0xFFFFFF : mc.getBlockColors().getColor(state, level, pos, tint);
        if (rgb == -1) {
            rgb = 0xFFFFFF;
        }
        int r = (int) (((rgb >> 16) & 0xFF) * shade), g = (int) (((rgb >> 8) & 0xFF) * shade);
        int b = (int) ((rgb & 0xFF) * shade);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static MultiBufferSource.BufferSource buffers() {
        if (buffers == null) {
            SequencedMap<RenderType, ByteBufferBuilder> fixed = new LinkedHashMap<>();
            fixed.put(RenderType.solid(), new ByteBufferBuilder(RenderType.solid().bufferSize()));
            buffers = new MultiBufferSource.BufferSource(new ByteBufferBuilder(256), fixed) { // not ImmediatelyFast's (DeformationRenderer#buffers)
            };
        }
        return buffers;
    }
}
