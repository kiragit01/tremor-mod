package tremor.client.lair;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4f;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.block.VineCarpetBlockEntity;
import tremor.core.shape.SwallowBlots;
import tremor.core.shape.WebTexels;

/**
 * Draws the carpets of the lair's vine ({@code tremor.block.VineCarpetBlock}), set down anywhere (the owner,
 * 2026-11-26: «просто рендер для игрока будет особый получается»): on each face a carpet lies on, the lair's own web
 * ({@link WebTexels}, as {@link LairVeins} lays it: ragged cords in the creases, strands crossing over the face, laid by
 * noise in the world's own coordinates, so carpets side by side make one web and a strand runs on round a corner),
 * hard pixels of the flesh just off the face, its bright texels and its dark ones, lit by the light in the carpet's
 * cell. Laid, it grows in texel by texel over {@link #GROW_IN} ticks: nothing pops in. Its strands are worked out once
 * a carpet, again only when the server says blocks near it changed ({@link VineCarpetBlockEntity#version}) or its own
 * faces did. Render thread.
 */
public final class VineCarpets implements BlockEntityRenderer<VineCarpetBlockEntity> {
    private static final ResourceLocation FLESH = new ResourceLocation(Tremor.MODID, "block/lair_vein");
    /**
     * How thick the web lies on a carpet's own faces: as by a lair's heart ({@link WebTexels#heart}), its strands
     * {@link #DENSE} times as close together as a lair's (there, a block of floor was crossed by a strand or none).
     */
    static final double OWN = 1, DENSE = 2;
    /** A carpet laid grows its web in over this many ticks. */
    static final int GROW_IN = 30;
    /** As the lair's web: a strand's dark texels keep this much of the flesh's colour; how far off its face it lies. */
    private static final float RIM = 0.55f, LIFT = 0.003f, LIFT_DISTANCE = 16;
    /** Drawn this far off at most (blocks), as a lair's web at rest. */
    private static final int VIEW = 48;
    /** The carpets this client has, for the ways along them (every one loaded). */
    static final Set<VineCarpetBlockEntity> LAID = Collections.newSetFromMap(new IdentityHashMap<>());

    private final float[] shade = new float[6];
    private final int[] rows = new int[16], rects = new int[4 * 256];
    private final org.joml.Vector3f p = new org.joml.Vector3f(), n = new org.joml.Vector3f();

    public VineCarpets(BlockEntityRendererProvider.Context context) {
    }

    /** Mod bus. */
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(TremorBlocks.LAIR_VINE_ENTITY.get(), VineCarpets::new);
    }

    public static void laid(VineCarpetBlockEntity carpet) {
        LAID.add(carpet);
    }

    public static void gone(VineCarpetBlockEntity carpet) {
        LAID.remove(carpet);
    }

    /** A carpet's strands as worked out: for which of the server's words and faces, and on each face. */
    static final class Look {
        final int version;
        final BlockState state;
        final List<Face> faces = new ArrayList<>();

        Look(int version, BlockState state) {
            this.version = version;
            this.state = state;
        }
    }

    /** A face the web lies on: the block's (from the carpet's), which of its sides, its texels, its rectangles grown. */
    static final class Face {
        final int x, y, z, side;
        final int[] texels;
        int[] bright, dark;

        Face(int x, int y, int z, int side, int[] texels) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            this.texels = texels;
        }
    }

    /** The strands of {@code carpet} worked out anew: its web on each face of the blocks round its cell it lies on. */
    static Look look(Level level, VineCarpetBlockEntity carpet) {
        BlockState state = carpet.getBlockState();
        Look look = new Look(carpet.version(), state);
        BlockPos at = carpet.getBlockPos();
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        tremor.core.path.PathMap.Cells open = (x, y, z) -> !level.getBlockState(probe.set(x, y, z)).isSolidRender(level, probe);
        for (Direction d : Direction.values()) {
            if (!MultifaceBlock.hasFace(state, d)) {
                continue;
            }
            // The face of the block it lies on, looking back into its cell.
            int side = d.getOpposite().ordinal();
            int[] texels = WebTexels.texels(open, at.getX() + d.getStepX(), at.getY() + d.getStepY(),
                    at.getZ() + d.getStepZ(), side, OWN, DENSE);
            if (texels.length > 0) {
                look.faces.add(new Face(d.getStepX(), d.getStepY(), d.getStepZ(), side, texels));
            }
        }
        return look;
    }

    @Override
    public void render(VineCarpetBlockEntity carpet, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        Level level = carpet.getLevel();
        if (level == null) {
            return;
        }
        Look look = carpet.look instanceof Look l && l.version == carpet.version() && l.state == carpet.getBlockState()
                ? l : null;
        if (look == null) {
            look = look(level, carpet);
            carpet.look = look;
        }
        double now = level.getGameTime() + partialTick;
        float grown = (float) Math.min(1, Math.max(0, (now - carpet.placedAt()) / GROW_IN));
        TextureAtlasSprite flesh = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS)
                .getSprite(FLESH);
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
        Matrix4f m = pose.last().pose();
        float[] t = fromCamera(carpet.getBlockPos());
        float tx = t[0], ty = t[1], tz = t[2]; // the carpet's block from the camera
        VertexConsumer out = buffers.getBuffer(RenderType.solid());
        for (Face face : look.faces) {
            int s = face.side;
            float cx = tx + face.x + 0.5f + 0.5f * WebTexels.DX[s], cy = ty + face.y + 0.5f + 0.5f * WebTexels.DY[s];
            float cz = tz + face.z + 0.5f + 0.5f * WebTexels.DZ[s];
            if (cx * WebTexels.DX[s] + cy * WebTexels.DY[s] + cz * WebTexels.DZ[s] > 0.01f) {
                continue; // facing away
            }
            if (face.bright == null || grown < 1) {
                face.bright = rects(face.texels, true, grown);
                face.dark = rects(face.texels, false, grown);
            }
            float off = LIFT * Math.max(1f, (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / LIFT_DISTANCE);
            for (int i = 0; i < face.bright.length; i += 4) {
                quad(out, pose.last(), face, face.bright, i, off, light, 1, flesh);
            }
            for (int i = 0; i < face.dark.length; i += 4) {
                quad(out, pose.last(), face, face.dark, i, off, light, RIM, flesh);
            }
        }
    }

    /** The texels of the bright or the dark shades grown in by {@code grown} (by their own numbers), as rectangles. */
    private int[] rects(int[] texels, boolean bright, float grown) {
        java.util.Arrays.fill(rows, 0);
        for (int t : texels) {
            if (VeinMesh.bright(t) == bright && WebTexels.n(t) < grown) {
                rows[WebTexels.v(t)] |= 1 << WebTexels.u(t);
            }
        }
        return java.util.Arrays.copyOf(rects, 4 * SwallowBlots.rects(rows, 0, rects));
    }

    /**
     * The texels {@code r[i]..r[i + 3]} ({u0, v0, u1, v1} on the face's grid as {@link SwallowBlots} lays it) of the
     * face, {@code off} off it, in the flesh's own pixels there, its colour times {@code tone}; as {@link LairVeins} lays
     * a lair's, a rectangle on the face's edge drawn out past it by the lift and a hair.
     */
    private void quad(VertexConsumer out, PoseStack.Pose pose, Face face, int[] r, int i, float off, int light,
                      float tone, TextureAtlasSprite sprite) {
        int side = face.side;
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        float nx = WebTexels.DX[side], ny = WebTexels.DY[side], nz = WebTexels.DZ[side];
        int g = Math.min(255, Math.round(255 * shade[side] * tone));
        int colour = 0xFF000000 | g << 16 | g << 8 | g;
        float over = off + 0.001f;
        org.joml.Vector3f p = this.p, n = pose.normal().transform(nx, ny, nz, this.n);
        for (int j = 0; j < 4; j++) {
            int ru = j == 1 || j == 2 ? r[i + 2] : r[i], rv = j >= 2 ? r[i + 3] : r[i + 1];
            float u = ru / 16f, v = rv / 16f;
            float pu = u + (ru == 0 ? -over : ru == 16 ? over : 0), pv = v + (rv == 0 ? -over : rv == 16 ? over : 0);
            pose.pose().transformPosition(face.x + o[0] + a[0] * pu + b[0] * pv + nx * off,
                    face.y + o[1] + a[1] * pu + b[1] * pv + ny * off, face.z + o[2] + a[2] * pu + b[2] * pv + nz * off, p);
            put(out, p.x, p.y, p.z, colour, sprite.getU(u * 16), sprite.getV(v * 16), OverlayTexture.NO_OVERLAY, light, n.x,
                    n.y, n.z);
        }
    }

    @Override
    public int getViewDistance() {
        return VIEW;
    }

    /** The box its strands may lie in (1.20.1: the block entity's own render box asks it). */
    public static AABB box(VineCarpetBlockEntity carpet) {
        return new AABB(carpet.getBlockPos()).inflate(1);
    }

    /** One whole vertex through the bulk call of 1.20.1 (the fast path of a {@code BufferBuilder} in the block format). */
    private static void put(VertexConsumer out, float x, float y, float z, int argb, float u, float v, int overlay,
                            int light, float nx, float ny, float nz) {
        out.vertex(x, y, z, (argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f,
                (argb >>> 24) / 255f, u, v, overlay, light, nx, ny, nz);
    }

    /** Where the block at {@code at} is from the camera (blocks, unturned). */
    private static float[] fromCamera(BlockPos at) {
        net.minecraft.world.phys.Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        return new float[]{(float) (at.getX() - cam.x), (float) (at.getY() - cam.y), (float) (at.getZ() - cam.z)};
    }
}
