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
    private static final int[] LENGTHS = new int[16];
    private static final float[] AT = new float[24], UV = new float[16];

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
        float grown = grown(copy);
        double bx = ox + copy.dx(), by = oy + copy.dy(), bz = oz + copy.dz();
        int quads = 0;
        for (int e = 0; e < 4; e++) {
            if (proud[e] < 0.002f || StainRun.edge(rows, at, f, e, x, y, z, proud[e], LENGTHS) == 0) {
                continue;
            }
            int[] axis = e < 2 ? SwallowBlots.AXIS_U[f] : SwallowBlots.AXIS_V[f];
            int sign = e % 2 == 0 ? -1 : 1, nx = sign * axis[0], ny = sign * axis[1], nz = sign * axis[2];
            int g = Math.min(255, Math.round(255 * level.getShade(Direction.getNearest(nx, ny, nz), true)));
            int colour = alpha << 24 | g << 16 | g << 8 | g;
            for (int t = 0; t < 16; ) {
                int length = LENGTHS[t], end = t + 1;
                while (end < 16 && LENGTHS[end] == length) {
                    end++; // texels side by side running as far: one strip
                }
                if (length > 0) {
                    DeformationRenderer.skirt(f, e, t / 16f, end / 16f, length / 16f, grown, lift, AT, UV);
                    for (int k = 0; k < 8; k++) {
                        float px = (float) (bx + AT[3 * k]), py = (float) (by + AT[3 * k + 1]), pz = (float) (bz + AT[3 * k + 2]);
                        float u = sprite.getU(Mth.clamp(UV[2 * k], INSET, 1 - INSET));
                        float v = sprite.getV(1 - Mth.clamp(UV[2 * k + 1], INSET, 1 - INSET));
                        if (m == null) {
                            out.addVertex(px, py, pz, colour, u, v, OverlayTexture.NO_OVERLAY, light, nx, ny, nz);
                        } else {
                            out.addVertex(m, px, py, pz).setColor(colour).setUv(u, v)
                                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
                        }
                    }
                    quads += 2;
                }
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
