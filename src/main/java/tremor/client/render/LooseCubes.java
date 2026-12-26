package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Whole blocks drawn loose in the air, turned any way, each face lit as the game would light it ({@link BurstRenderer}). */
final class LooseCubes {
    /** A block's faces: for each {@link Direction} (then those of none) its quads, {x, y, z, u, v} a corner. */
    record Mesh(float[][][] faces, boolean cutout, int tint) {
    }

    private LooseCubes() {
    }

    /** The turning (w, x, y, z) by columns: where a block's own x, y and z axes point. */
    static void matrix(double w, double x, double y, double z, double[] m) {
        m[0] = 1 - 2 * (y * y + z * z);
        m[1] = 2 * (x * y - w * z);
        m[2] = 2 * (x * z + w * y);
        m[3] = 2 * (x * y + w * z);
        m[4] = 1 - 2 * (x * x + z * z);
        m[5] = 2 * (y * z - w * x);
        m[6] = 2 * (x * z - w * y);
        m[7] = 2 * (y * z + w * x);
        m[8] = 1 - 2 * (x * x + y * y);
    }

    /**
     * A block, its middle at (x, y, z) from the camera, turned by {@code m}: its faces toward the camera, each shaded by
     * the way it looks as the game shades a block's sides (the same on one lying square, so nothing changes as it leaves
     * the ground), {@code contrast} times as deep (less in a place full of light); all but the red of its colour is dimmed
     * to {@code pale} (1: its own colour; less: flushed with blood).
     */
    static void cube(VertexConsumer solid, VertexConsumer cutout, List<Mesh> looks, double x, double y, double z, double size,
                     double[] m, int sky, int block, double contrast, double pale) {
        int light = block << 4 | sky << 20;
        for (int f = 0; f < 7; f++) {
            double nx = 0, ny = 1, nz = 0;
            if (f < 6) {
                Direction d = Direction.from3DDataValue(f);
                nx = m[0] * d.getStepX() + m[1] * d.getStepY() + m[2] * d.getStepZ();
                ny = m[3] * d.getStepX() + m[4] * d.getStepY() + m[5] * d.getStepZ();
                nz = m[6] * d.getStepX() + m[7] * d.getStepY() + m[8] * d.getStepZ();
                if ((x + nx * size / 2) * nx + (y + ny * size / 2) * ny + (z + nz * size / 2) * nz >= 0) {
                    continue;
                }
            }
            double shade = 1 - (1 - Math.min(1, nx * nx * 0.6 + ny * ny * (3 + ny) / 4 + nz * nz * 0.8)) * contrast;
            for (Mesh mesh : looks) {
                VertexConsumer out = mesh.cutout ? cutout : solid;
                for (float[] q : mesh.faces[f]) {
                    int tint = q[20] > 0 ? mesh.tint : 0xffffff;
                    float red = (int) ((tint >> 16 & 255) * shade) / 255f, green = (int) ((tint >> 8 & 255) * shade * pale) / 255f,
                            blue = (int) ((tint & 255) * shade * pale) / 255f;
                    for (int c = 0; c < 20; c += 5) {
                        double a = (q[c] - 0.5) * size, b = (q[c + 1] - 0.5) * size, e = (q[c + 2] - 0.5) * size;
                        out.vertex((float) (x + m[0] * a + m[1] * b + m[2] * e), (float) (y + m[3] * a + m[4] * b + m[5] * e),
                                (float) (z + m[6] * a + m[7] * b + m[8] * e), red, green, blue, 1, q[c + 3], q[c + 4],
                                OverlayTexture.NO_OVERLAY, light, (float) nx, (float) ny, (float) nz);
                    }
                }
            }
        }
    }

    /** The quads of a block as it looks at {@code at} (its biome's colour), a mesh for each layer it is drawn in. */
    static List<Mesh> meshes(ClientLevel level, Map<Long, List<Mesh>> kept, BlockState state, BlockPos at) {
        Minecraft mc = Minecraft.getInstance();
        int tint = mc.getBlockColors().getColor(state, level, at, 0) & 0xffffff;
        return kept.computeIfAbsent((long) Block.getId(state) << 32 | tint, k -> meshes(state, tint, 42));
    }

    /** The very block that stands at {@code at}, turned as that one is of the ways its model has. */
    static List<Mesh> there(ClientLevel level, BlockState state, BlockPos at) {
        return meshes(state, Minecraft.getInstance().getBlockColors().getColor(state, level, at, 0) & 0xffffff, state.getSeed(at));
    }

    private static List<Mesh> meshes(BlockState state, int tint, long seed) {
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        RandomSource random = RandomSource.create(seed);
        List<Mesh> made = new ArrayList<>();
        for (RenderType type : model.getRenderTypes(state, random, ModelData.EMPTY)) {
            float[][][] faces = new float[7][][];
            for (int f = 0; f < 7; f++) {
                random.setSeed(seed);
                List<BakedQuad> quads = model.getQuads(state, f < 6 ? Direction.from3DDataValue(f) : null, random,
                        ModelData.EMPTY, type);
                faces[f] = new float[quads.size()][21];
                for (int n = 0; n < quads.size(); n++) {
                    int[] v = quads.get(n).getVertices();
                    for (int c = 0; c < 4; c++) {
                        int o = c * v.length / 4;
                        for (int i = 0; i < 3; i++) {
                            faces[f][n][c * 5 + i] = Float.intBitsToFloat(v[o + i]);
                        }
                        faces[f][n][c * 5 + 3] = Float.intBitsToFloat(v[o + 4]);
                        faces[f][n][c * 5 + 4] = Float.intBitsToFloat(v[o + 5]);
                    }
                    faces[f][n][20] = quads.get(n).isTinted() ? 1 : 0;
                }
            }
            made.add(new Mesh(faces, type != RenderType.solid(), tint));
        }
        return made;
    }
}
