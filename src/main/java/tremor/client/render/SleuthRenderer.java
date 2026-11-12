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
 * Draws the pixel sleuths ({@link TremorSleuthPayload}; the user's drawing and words, 2026-11-12): a small bump travelling
 * over a fixed grid of mini columns on the floor ({@link PixelMound}), pushed out and sinking back as the tremor's block
 * copies do, only small, each textured from the floor block it stands on,
 * its top from the block's top at that spot and its sides from the block's side, lit as the air over the floor and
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
    /** A mini column shows from this height on (units): lower it is still the floor. */
    static final double SHOWN = 0.05;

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
            double dh = Math.IEEEremainder(s.ch - s.ph, Math.PI * 2);
            cuboids += draw(level, mc, vc, cam, s.px + (s.cx - s.px) * a, s.pz + (s.cz - s.pz) * a, s.floor,
                    s.ph + dh * a, s.unit, Math.min(grow, sink));
        }
        out.endBatch(RenderType.solid());
        costNanos += System.nanoTime() - start;
        costCuboids += cuboids;
        if (++costFrames == 600) {
            Tremor.LOGGER.info(String.format(Locale.ROOT, "Pixel sleuths: %d drawn, %.0f mini blocks, %.3f ms a frame "
                    + "(average of %d frames)", SLEUTHS.size(), costCuboids / (double) costFrames,
                    costNanos / 1e6 / costFrames, costFrames));
            costNanos = costFrames = costCuboids = 0;
        }
    }

    /**
     * One sleuth's bump at {@code x, z} (blocks) on its floor, over the fixed grid of mini columns {@code unit} texels
     * across: each column under it pushed up out of its floor block, stacked from mini blocks as the tremor's copies
     * are; returns how many mini blocks it drew.
     */
    private static int draw(ClientLevel level, Minecraft mc, VertexConsumer vc, net.minecraft.world.phys.Vec3 cam,
                            double x, double z, int floor, double heading, int unit, double scale) {
        double size = unit * T; // a mini block's width in blocks
        int reach = (int) Math.ceil(PixelMound.REACH), n = 2 * reach + 1;
        double mx = x / size, mz = z / size;
        int c0x = (int) Math.floor(mx) - reach, c0z = (int) Math.floor(mz) - reach;
        double[] h = new double[n * n];
        int[] fy = new int[n * n];
        Map<Long, Integer> floors = new HashMap<>(8);
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                int cx = c0x + i, cz = c0z + j;
                int bx = Math.floorDiv(cx * unit, 16), bz = Math.floorDiv(cz * unit, 16);
                int y = floors.computeIfAbsent(BlockPos.asLong(bx, 0, bz), k -> floorOf(level, bx, bz, floor));
                fy[i * n + j] = y;
                h[i * n + j] = y == Integer.MIN_VALUE ? 0 : PixelMound.height(cx + 0.5 - mx, cz + 0.5 - mz, heading,
                        PixelMound.cell(cx, cz), scale);
            }
        }
        int drawn = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                double hc = h[i * n + j];
                if (hc < SHOWN) {
                    continue;
                }
                int cx = c0x + i, cz = c0z + j, y = fy[i * n + j];
                pos.set(Math.floorDiv(cx * unit, 16), y, Math.floorDiv(cz * unit, 16));
                BlockState state = level.getBlockState(pos);
                Faces f = faces(mc, state);
                int light = LevelRenderer.getLightColor(level, pos.above());
                int topColour = colour(mc, level, state, pos, f.topTint, 1f);
                int ix = Math.floorMod(cx * unit, 16), iz = Math.floorMod(cz * unit, 16); // its texels in the block
                float x0 = (float) (cx * size - cam.x), x1 = (float) (x0 + size);
                float z0 = (float) (cz * size - cam.z), z1 = (float) (z0 + size);
                float base = (float) (y + 1 - cam.y);
                TextureAtlasSprite s = f.top;
                float u0 = s.getU(ix * T), u1 = s.getU((ix + unit) * T);
                float v0 = s.getV(iz * T), v1 = s.getV((iz + unit) * T);
                // Mini blocks at h, h - 1, ... down to the floor's top, as the tremor's copies fill their gap.
                int stack = (int) Math.ceil(hc - 1e-6);
                for (int k = 0; k < stack; k++) {
                    float top = (float) (base + (hc - k) * size), bottom = (float) Math.max(base, top - size);
                    if (k == 0) {
                        quad(vc, x0, top, z0, x0, top, z1, x1, top, z1, x1, top, z0, topColour, u0, v0, u1, v1, light,
                                0, 1, 0);
                    }
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        int ni = i + d.getStepX(), nj = j + d.getStepZ();
                        double hn = ni < 0 || nj < 0 || ni >= n || nj >= n || fy[ni * n + nj] != y ? 0
                                : h[ni * n + nj];
                        float lo = (float) Math.max(bottom, base + (hn < SHOWN ? 0 : hn) * size);
                        if (lo >= top) {
                            continue; // the neighbour stands as high: this side is hidden
                        }
                        float shade = d.getAxis() == Direction.Axis.Z ? 0.8f : 0.6f;
                        int sideColour = colour(mc, level, state, pos, f.sideTint, shade);
                        TextureAtlasSprite ss = f.side;
                        int col = switch (d) {
                            case NORTH -> 16 - unit - ix;
                            case SOUTH -> ix;
                            case WEST -> iz;
                            default -> 16 - unit - iz;
                        };
                        float su0 = ss.getU(col * T), su1 = ss.getU((col + unit) * T);
                        // The side shows the top rows of the block's side over this mini block's band.
                        float sv0 = ss.getV(0), sv1 = ss.getV((float) ((top - lo) / size * unit * T));
                        switch (d) {
                            case NORTH -> quad(vc, x1, top, z0, x1, lo, z0, x0, lo, z0, x0, top, z0, sideColour, su0,
                                    sv0, su1, sv1, light, 0, 0, -1);
                            case SOUTH -> quad(vc, x0, top, z1, x0, lo, z1, x1, lo, z1, x1, top, z1, sideColour, su0,
                                    sv0, su1, sv1, light, 0, 0, 1);
                            case WEST -> quad(vc, x0, top, z0, x0, lo, z0, x0, lo, z1, x0, top, z1, sideColour, su0,
                                    sv0, su1, sv1, light, -1, 0, 0);
                            default -> quad(vc, x1, top, z1, x1, lo, z1, x1, lo, z0, x1, top, z0, sideColour, su0,
                                    sv0, su1, sv1, light, 1, 0, 0);
                        }
                    }
                    drawn++;
                }
            }
        }
        return drawn;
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
