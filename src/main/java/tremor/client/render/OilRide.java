package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import tremor.core.shape.StainRun;
import tremor.core.shape.SwallowBlots;

/**
 * One rule for any of the creature's oil lying on a block that a copy rides (a tremor's hill, the Awakening's, the
 * wave, a lair's breath, the ritual's huge one; the owner, 2026-12-10: «надо пройтись по всем местам где тремор
 * наезжает на мазут и закрыть их этим красивым визуалом ... чтоб было правило на любой вид мазута о том как он
 * отображается на фейк блоках»), as the shards' ritual's bog first drew it: the oil's texels lie on the copy, moved and
 * grown as the copy is ({@link #copy}, {@link #grown}), and down every side the copy bares past the block beside it a
 * run of one to a few texels hangs from each inked texel on that edge, ragged ({@link StainRun}), never longer than the
 * side stands out: it grows out as the ground rises and draws back as it sinks, and no straight cut of the copy's edge
 * shows. Every painter of the oil on the ground draws through here. Render thread.
 */
public final class OilRide {
    /** Dev switches for stills (probe ride-off / runoff-off): the oil left on the still ground; no runs. */
    public static boolean ride = true, runOff = true;
    /** The oil's texture is taken this far inside its sprite's edges (a sixteenth of a texel). */
    private static final float INSET = 1 / 256f;
    /**
     * A point {@code d} blocks off is drawn {@code d / PULL} of the way nearer to the camera: twelve steps of the depth
     * buffer (24 bits, the game's near plane), well over the bias the copies are drawn with ({@link DeformationRenderer}:
     * four units, how many steps a unit is being the video card's own affair; at four steps the oil on a copy some 12
     * blocks off was lost). On the line to the eye it stays on the same pixel.
     */
    private static final double PULL = 69905;
    private static final int[] LENGTHS = new int[16];

    private OilRide() {
    }

    /**
     * The copy the block at (x, y, z) rides this frame ({@link DeformationRenderer#copy}: valid from its
     * {@code AFTER_BLOCK_ENTITIES} on), or null: the oil lies on the block.
     */
    public static DeformationRenderer.Copy copy(int x, int y, int z) {
        return ride ? DeformationRenderer.copy(x, y, z) : null;
    }

    /** How much a copy's mesh is grown about its block's middle (1: no copy). */
    public static float grown(DeformationRenderer.Copy copy) {
        return copy == null ? 1 : 1 + 2 * copy.grow();
    }

    /**
     * Where the point (lx, ly, lz) of a block (from its least corner), {@code lift} out along (nx, ny, nz), is drawn on
     * the block's {@code copy}: moved and grown as the copy is, over its depth bias. (ox, oy, oz) is the block's least
     * corner from the camera; into {@code at}, from the camera.
     */
    public static void place(DeformationRenderer.Copy copy, double ox, double oy, double oz, double lx, double ly,
                             double lz, double nx, double ny, double nz, double lift, double[] at) {
        double grown = grown(copy);
        at[0] = ox + copy.dx() + 0.5 + (lx - 0.5) * grown + nx * lift;
        at[1] = oy + copy.dy() + 0.5 + (ly - 0.5) * grown + ny * lift;
        at[2] = oz + copy.dz() + 0.5 + (lz - 0.5) * grown + nz * lift;
        double near = 1 - Math.sqrt(at[0] * at[0] + at[1] * at[1] + at[2] * at[2]) / PULL;
        at[0] *= near;
        at[1] *= near;
        at[2] *= near;
    }

    /**
     * The runs down the sides of face {@code f} (a Direction ordinal) of the block at (x, y, z) on its {@code copy}, from
     * the face's ink {@code rows[at..at+15]} (row v along {@link SwallowBlots#AXIS_V}, bit u along
     * {@link SwallowBlots#AXIS_U}; left as it is): (ox, oy, oz) is the block's least corner from the camera, the copy's
     * move left out; {@code lift} off the sides; in {@code sprite} at the edge's texels, the colour {@code alpha} over the
     * side's own shade; drawn through {@code m} (null: as given). Only a face the copy carries out along its own normal
     * bares sides. Quads drawn.
     */
    public static int runs(VertexConsumer out, Matrix4f m, int[] rows, int at, int x, int y, int z, int f,
                           DeformationRenderer.Copy copy, double ox, double oy, double oz, float lift, int alpha,
                           TextureAtlasSprite sprite, int light) {
        if (!runOff || copy == null) {
            return 0;
        }
        Direction face = Direction.from3DDataValue(f);
        if (copy.dx() * face.getStepX() + copy.dy() * face.getStepY() + copy.dz() * face.getStepZ() < 0.002) {
            return 0;
        }
        float[] proud = DeformationRenderer.proud(x, y, z, f, copy);
        ClientLevel level = Minecraft.getInstance().level;
        double grown = grown(copy);
        int[] o = SwallowBlots.ORIGIN[f];
        double bx = ox + copy.dx(), by = oy + copy.dy(), bz = oz + copy.dz();
        double near = 1 - Math.sqrt(bx * bx + by * by + bz * bz) / PULL;
        // Into the block from the face's plane, and out past the plane by twice the lift of the oil on it: begun at the
        // plane itself, a hair of the copy's bare edge showed as a light line between the two.
        double ix = -face.getStepX(), iy = -face.getStepY(), iz = -face.getStepZ(), up = -2 * lift;
        int quads = 0;
        for (int e = 0; e < 4; e++) {
            if (proud[e] < 0.002f || StainRun.edge(rows, at, f, e, x, y, z, proud[e], LENGTHS) == 0) {
                continue;
            }
            int[] axis = e < 2 ? SwallowBlots.AXIS_U[f] : SwallowBlots.AXIS_V[f];
            int[] a = e < 2 ? SwallowBlots.AXIS_V[f] : SwallowBlots.AXIS_U[f]; // along the edge
            int sign = e % 2 == 0 ? -1 : 1, high = e % 2, nx = sign * axis[0], ny = sign * axis[1], nz = sign * axis[2];
            int g = Math.min(255, Math.round(255 * level.getShade(Direction.getNearest(nx, ny, nz), true)));
            int colour = alpha << 24 | g << 16 | g << 8 | g;
            // The edge's start on the copy, grown about the block's middle as its mesh is, and off the side by the lift.
            double sx = bx + 0.5 + (o[0] + high * axis[0] - 0.5) * grown + nx * lift;
            double sy = by + 0.5 + (o[1] + high * axis[1] - 0.5) * grown + ny * lift;
            double sz = bz + 0.5 + (o[2] + high * axis[2] - 0.5) * grown + nz * lift;
            // Counter-clockwise seen from outside: along the edge first, or back first.
            boolean along = (a[1] * iz - a[2] * iy) * nx + (a[2] * ix - a[0] * iz) * ny + (a[0] * iy - a[1] * ix) * nz > 0;
            float across = (high * 15 + 0.5f) / 16; // the edge's own texel, down its run
            for (int t = 0; t < 16; ) {
                int length = LENGTHS[t], end = t + 1;
                while (end < 16 && LENGTHS[end] == length) {
                    end++; // texels side by side running as far: one strip
                }
                for (int j = 0; j < 4 && length > 0; j++) {
                    int c = along ? j : 3 - j;
                    int texel = c == 1 || c == 2 ? end : t; // past the side's corners by the lift
                    double l = (texel / 16.0 + (texel == 0 ? -lift : texel == 16 ? lift : 0)) * grown;
                    double back = c >= 2 ? length / 16.0 * grown : up;
                    float px = (float) ((sx + a[0] * l + ix * back) * near), py = (float) ((sy + a[1] * l + iy * back) * near);
                    float pz = (float) ((sz + a[2] * l + iz * back) * near);
                    float w = Mth.clamp(texel / 16f, INSET, 1 - INSET);
                    // 1.20.1: a sprite's coordinates in texels.
                    float u = sprite.getU((e < 2 ? across : w) * 16), v = sprite.getV((1 - (e < 2 ? w : across)) * 16);
                    if (m == null) {
                        out.vertex(px, py, pz, (colour >> 16 & 0xFF) / 255f, (colour >> 8 & 0xFF) / 255f,
                                (colour & 0xFF) / 255f, (colour >>> 24) / 255f, u, v, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
                    } else {
                        out.vertex(m, px, py, pz).color(colour).uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY)
                                .uv2(light).normal(nx, ny, nz).endVertex();
                    }
                }
                quads += length > 0 ? 1 : 0;
                t = end;
            }
        }
        return quads;
    }

    /** The texels of {@code count} rectangles {u0, v0, u1, v1} from {@code rects[from]} added to {@code rows[at..at+15]}. */
    public static void rows(int[] rects, int from, int count, int[] rows, int at) {
        for (int n = 0; n < count; n++) {
            int i = from + 4 * n, bits = (int) ((1L << rects[i + 2]) - (1L << rects[i]));
            for (int v = rects[i + 1]; v < rects[i + 3]; v++) {
                rows[at + v] |= bits;
            }
        }
    }
}
