package tremor.client.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleFunction;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import tremor.client.depth.DepthClient;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthChase;
import tremor.core.depth.DepthRoute;
import tremor.core.depth.DepthTail;
import tremor.network.TremorDepthPayload;

/**
 * Draws the Depth creature's tail of lagging blocks ({@link DepthTail}), from {@link DepthRenderer}'s frame: each
 * loose block a copy of a block of what it ate, turned as it tumbles, taking the world's light at its middle (eased
 * across blocks), so it is black in the dark and seen only where the lantern finds it, as the body's copies are. Each
 * is counted by the body's pop counter: once wholly out of the hide it must never come or go where it can be seen.
 */
final class DepthTailRenderer {
    /** What it ate and how often: mostly rock and earth, some wood and ore, now and then something someone made. */
    private static final Block[] EATEN = {Blocks.STONE, Blocks.DEEPSLATE, Blocks.COBBLED_DEEPSLATE, Blocks.COBBLESTONE,
            Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.GRAVEL, Blocks.ANDESITE, Blocks.GRANITE, Blocks.DIORITE, Blocks.TUFF,
            Blocks.MUD, Blocks.CLAY, Blocks.MOSSY_COBBLESTONE, Blocks.COAL_ORE, Blocks.IRON_ORE, Blocks.COPPER_ORE,
            Blocks.DEEPSLATE_IRON_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.DEEPSLATE_REDSTONE_ORE,
            Blocks.DEEPSLATE_DIAMOND_ORE, Blocks.OAK_LOG, Blocks.SPRUCE_LOG, Blocks.BIRCH_LOG, Blocks.DARK_OAK_LOG,
            Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.BRICKS, Blocks.BOOKSHELF, Blocks.BARREL,
            Blocks.CRAFTING_TABLE, Blocks.HAY_BLOCK};
    private static final double[] WEIGHTS = {7, 6, 2, 2, 4, 1, 2, 1, 1, 1, 2, 1, 0.5, 1, 1, 1, 0.5, 0.7, 0.3, 0.4,
            0.15, 1.5, 1.5, 0.5, 0.5, 1.2, 0.8, 0.3, 0.2, 0.3, 0.15, 0.2};
    /** As the body's copies: under this block light a block is drawn darker, down to nearly black at none. */
    private static final double DARK_BELOW = 5;
    /** As the body's pop counter: blocks within this far and well inside the view count. */
    private static final double POP_SEEN = 24, POP_COS = Math.cos(Math.toRadians(52));

    private static List<VertexList> meshes;
    private static double[] sums;
    private static ClientLevel bakedFor;
    /** The models' bake the meshes were made after ({@link DepthClient#bakes}). */
    private static int bakedAt;
    private static final Turned turned = new Turned();
    private static final double[] block = new double[12];
    private static final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    private DepthTailRenderer() {
    }

    /** Lets go of the level its blocks were baked for (a level left, a logout: {@link DeformationRenderer#reset}). */
    static void reset() {
        bakedFor = null;
    }

    /**
     * Draws every loose block within sight into {@code buffers}' solid layer, at the scene's time {@code t}, the camera
     * at {@code cam} looking along {@code look}, the body drawn in pose {@code drawn} this frame.
     */
    static void draw(MultiBufferSource.BufferSource buffers, double t, Vec3 cam, Vector3f look, DepthChase.Pose drawn) {
        TremorDepthPayload s = DepthClient.state();
        if ((s.tail() & TremorDepthPayload.TAIL_OFF) != 0) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        bake(level);
        int asked = TremorDepthPayload.tailRate(s.tail());
        double rate = asked > 0 ? asked : DepthTail.RATE, vis = s.visibility();
        // The two courses the body has been on: the first frame's, and the route from when it set off after the
        // player (it jumps there beyond sight); each block follows the one it came loose on.
        DoubleFunction<DepthChase.Pose> scene = DepthClient::scene;
        DepthRoute route = DepthClient.route();
        double setOff = route != null && s.chase() >= 0 ? (s.chase() - s.start()) / 20.0 : Double.POSITIVE_INFINITY;
        DoubleFunction<DepthChase.Pose> chase = at -> DepthChase.pose(route, at - setOff);
        VertexConsumer solid = buffers.getBuffer(RenderType.solid());
        var player = tremor.client.Subject.of(Minecraft.getInstance());
        Vec3 me = player == null ? null : player.getBoundingBox().getCenter();
        // As far as the body is drawn this frame, shrinking toward that edge (the body's cells go into the fog there).
        double far = DepthRenderer.reach, from = DepthRenderer.fadeFrom;
        for (long n = DepthTail.first(t, rate); n <= DepthTail.last(t, rate); n++) {
            // Sunk beyond the fog by the end of its life.
            if (!DepthTail.at(n, rate, t, DepthTail.born(n, rate) >= setOff ? chase : scene, vis + 10, block)) {
                continue;
            }
            if (me != null) {
                // Round the player, never through them.
                DepthTail.aside(block, me.x, me.y, me.z);
            }
            double x = block[0] - cam.x, y = block[1] - cam.y, z = block[2] - cam.z, d2 = x * x + y * y + z * z;
            if (d2 > far * far) {
                continue;
            }
            int light = light(level);
            float shade = (float) Math.min(1, 0.1 + 0.9 * (light & 0xFFFF) / (DARK_BELOW * 16));
            // Turned about its middle: the mesh's corner given in the block's own axes, half a block from its middle.
            float ox = (float) (x * block[3] + y * block[4] + z * block[5] - 0.5),
                    oy = (float) (x * block[6] + y * block[7] + z * block[8] - 0.5),
                    oz = (float) (x * block[9] + y * block[10] + z * block[11] - 0.5);
            double d = Math.sqrt(d2), ahead = x * look.x() + y * look.y() + z * look.z();
            turned.set(solid, new double[]{block[3], block[4], block[5]}, new double[]{block[6], block[7], block[8]},
                    new double[]{block[9], block[10], block[11]}).shrink(ox + 0.5, oy + 0.5, oz + 0.5,
                    d > from ? DepthRenderer.smooth((far - d) / Math.max(1e-6, far - from)) : 1);
            mesh(n).emitLit(turned, ox, oy, oz, 0, light, shade);
            double[] b = drawn.body(block[0], block[1], block[2]);
            boolean seen = d < POP_SEEN && d < vis - 1 && ahead >= d * POP_COS && DepthBody.outside(b[0], b[1], b[2]) > 0.9;
            DepthRenderer.note(-1 - (int) Math.floorMod(n, 1 << 20), 0, 0, 0, seen);
        }
    }

    /** The block light at the block's middle, eased between the eight blocks round it, and the sky's there, packed. */
    private static int light(ClientLevel level) {
        double fx = block[0] - 0.5, fy = block[1] - 0.5, fz = block[2] - 0.5;
        int bx = (int) Math.floor(fx), by = (int) Math.floor(fy), bz = (int) Math.floor(fz);
        double tx = fx - bx, ty = fy - by, tz = fz - bz, sum = 0;
        for (int c = 0; c < 8; c++) {
            int ax = c & 1, ay = c >> 1 & 1, az = c >> 2 & 1;
            pos.set(bx + ax, by + ay, bz + az);
            sum += (ax == 1 ? tx : 1 - tx) * (ay == 1 ? ty : 1 - ty) * (az == 1 ? tz : 1 - tz)
                    * level.getBrightness(LightLayer.BLOCK, pos);
        }
        pos.set((int) Math.floor(block[0]), (int) Math.floor(block[1]), (int) Math.floor(block[2]));
        return (int) Math.round(sum * 16) | level.getBrightness(LightLayer.SKY, pos) << 20;
    }

    /** The mesh of block {@code n}: picked by weight from what it ate. */
    private static VertexList mesh(long n) {
        double pick = DepthTail.kind(n) * sums[sums.length - 1];
        int i = 0;
        while (i < sums.length - 1 && sums[i] <= pick) {
            i++;
        }
        return meshes.get(i);
    }

    private static void bake(ClientLevel level) {
        if (bakedFor == level && meshes != null && bakedAt == DepthClient.bakes()) {
            return;
        }
        bakedFor = level;
        bakedAt = DepthClient.bakes();
        meshes = new ArrayList<>();
        double[] running = new double[EATEN.length];
        double total = 0;
        for (int i = 0; i < EATEN.length; i++) {
            VertexList mesh = DeformationRenderer.bakeSolid(level, EATEN[i].defaultBlockState());
            if (mesh.size() == 0) {
                continue; // not drawn in the solid layer: left out
            }
            total += WEIGHTS[i];
            running[meshes.size()] = total;
            meshes.add(mesh);
        }
        sums = Arrays.copyOf(running, meshes.size());
    }
}
