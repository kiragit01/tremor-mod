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
 * Draws the pixel sleuths ({@link TremorSleuthPayload}; the user's drawing and words, 2026-11-12): pieces of the floor 4 to
 * 6 texels a side, anchored and never sliding, pushed out and sunk back as a small round bump passes beneath, overlapping
 * into one lump ({@link PixelMound}), each textured from the floor block it stands on,
 * its top from the block's top at that spot and its sides from the block's side (or, where the top differs from the
 * sides, as on grass, from the top running on past the piece's edge), lit as the air over the floor and
 * shaded as vanilla shades a block's faces, so it reads as the ground itself bulging. A cell sits on its own block's top,
 * so a sleuth crossing onto another block takes that block's look, and one crossing a step is split over it; cells over
 * anything but the top of a full block are left out. It moves smoothly between the server's snapshots, grows in and
 * sinks away a texel at a time. Render thread only.
 */
public final class SleuthRenderer {
    /** Ticks a sleuth takes to grow in or sink away. */
    static final int GROW = 10;
    /** Drawn this many ticks behind the latest snapshot, so that there are two to move between (they come every 2). */
    static final double DELAY = 2;
    private static final float T = 1 / 16f;

    private static final class Sleuth {
        long seed;
        int floor, unit;
        double px, pz, ph, cx, cz, ch;
        long pt, ct, born;
        long goneAt = Long.MIN_VALUE;
    }

    /** The sprites and tints of a floor block's top and side. */
    private record Faces(TextureAtlasSprite top, int topTint, TextureAtlasSprite side, int sideTint) {
    }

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
        Sleuth s = SLEUTHS.get(p.id());
        if (!p.present()) {
            if (s != null && s.goneAt == Long.MIN_VALUE) {
                s.goneAt = p.gameTime();
            }
            return;
        }
        if (s == null) {
            s = new Sleuth();
            s.born = p.gameTime();
            s.cx = p.x();
            s.cz = p.z();
            s.ch = p.heading();
            s.ct = p.gameTime() - 2;
            SLEUTHS.put(p.id(), s);
        }
        s.px = s.cx;
        s.pz = s.cz;
        s.ph = s.ch;
        s.pt = s.ct;
        s.cx = p.x();
        s.cz = p.z();
        s.ch = p.heading();
        s.ct = p.gameTime();
        s.floor = p.floor();
        s.seed = p.seed();
        s.unit = p.unit();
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
            cuboids += draw(level, mc, vc, cam, s.px + (s.cx - s.px) * a, s.pz + (s.cz - s.pz) * a, s.floor,
                    Math.min(grow, sink));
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
     * One sleuth's lump at {@code x, z} (blocks) on its floor: the pieces of the floor standing up around it
     * ({@link PixelMound#pieces}), each a box from its floor block's top, textured from that block (its top from the
     * block's top over the piece's texels, its sides from the bottom rows of the block's side, below a grass block's
     * fringe); returns how many it drew.
     */
    private static int draw(ClientLevel level, Minecraft mc, VertexConsumer vc, net.minecraft.world.phys.Vec3 cam,
                            double x, double z, int floor, double scale) {
        int drawn = 0;
        Map<Long, Integer> floors = new HashMap<>(8);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (PixelMound.Piece p : PixelMound.pieces(x * 16, z * 16, scale)) {
            int bx = Math.floorDiv(p.x(), 16), bz = Math.floorDiv(p.z(), 16);
            int y = floors.computeIfAbsent(BlockPos.asLong(bx, 0, bz), k -> floorOf(level, bx, bz, floor));
            if (y == Integer.MIN_VALUE) {
                continue;
            }
            pos.set(bx, y, bz);
            BlockState state = level.getBlockState(pos);
            Faces f = faces(mc, state);
            int light = LevelRenderer.getLightColor(level, pos.above());
            int ix = p.x() - bx * 16, iz = p.z() - bz * 16; // its texels in the block
            float x0 = (float) (p.x() * T - cam.x), x1 = x0 + p.w() * T;
            float z0 = (float) (p.z() * T - cam.z), z1 = z0 + p.l() * T;
            float base = (float) (y + 1 - cam.y);
            // A hair apart by its place, so that two pieces as high do not flicker where they overlap.
            float top = base + (float) (p.h() * T) + ((p.x() * 7 + p.z() * 13) & 7) * 0.0004f;
            TextureAtlasSprite s = f.top;
            quad(vc, x0, top, z0, x0, top, z1, x1, top, z1, x1, top, z0, colour(mc, level, state, pos, f.topTint, 1f),
                    s.getU(ix * T), s.getV(iz * T), s.getU((ix + p.w()) * T), s.getV((iz + p.l()) * T), light, 0, 1, 0);
            if (s != f.side) {
                turfSides(vc, s, colour(mc, level, state, pos, f.topTint, 0.8f),
                        colour(mc, level, state, pos, f.topTint, 0.6f), x0, x1, z0, z1, base, top, ix, iz, p, light);
                drawn++;
                continue;
            }
            TextureAtlasSprite ss = f.side;
            float rows = (float) Math.min(1, p.h() * T);
            float sv0 = ss.getV(1 - rows), sv1 = ss.getV(1);
            int sideZ = colour(mc, level, state, pos, f.sideTint, 0.8f);
            int sideX = colour(mc, level, state, pos, f.sideTint, 0.6f);
            float nu0 = ss.getU((16 - ix - p.w()) * T), nu1 = ss.getU((16 - ix) * T);
            float su0 = ss.getU(ix * T), su1 = ss.getU((ix + p.w()) * T);
            float wu0 = ss.getU(iz * T), wu1 = ss.getU((iz + p.l()) * T);
            float eu0 = ss.getU((16 - iz - p.l()) * T), eu1 = ss.getU((16 - iz) * T);
            quad(vc, x1, top, z0, x1, base, z0, x0, base, z0, x0, top, z0, sideZ, nu0, sv0, nu1, sv1, light, 0, 0, -1);
            quad(vc, x0, top, z1, x0, base, z1, x1, base, z1, x1, top, z1, sideZ, su0, sv0, su1, sv1, light, 0, 0, 1);
            quad(vc, x0, top, z0, x0, base, z0, x0, base, z1, x0, top, z1, sideX, wu0, sv0, wu1, sv1, light, -1, 0, 0);
            quad(vc, x1, top, z1, x1, base, z1, x1, base, z0, x1, top, z0, sideX, eu0, sv0, eu1, sv1, light, 1, 0, 0);
            drawn++;
        }
        return drawn;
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
            BakedQuad up = first(model.getQuads(s, Direction.UP, RandomSource.create(42), ModelData.EMPTY, null));
            BakedQuad side = first(model.getQuads(s, Direction.NORTH, RandomSource.create(42), ModelData.EMPTY, null));
            TextureAtlasSprite particle = model.getParticleIcon(ModelData.EMPTY);
            return new Faces(up == null ? particle : up.getSprite(), up == null ? -1 : up.getTintIndex(),
                    side == null ? particle : side.getSprite(), side == null ? -1 : side.getTintIndex());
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
            buffers = MultiBufferSource.immediateWithBuffers(fixed, new ByteBufferBuilder(256));
        }
        return buffers;
    }
}
