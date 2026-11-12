package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import tremor.Tremor;
import tremor.client.awakening.AwakeningGround;
import tremor.core.math.Vec3;
import tremor.core.shape.AwakeningField;
import tremor.core.shape.SwallowInside;

import java.util.List;

/**
 * The inside of a hill swallowing a player ({@link SwallowInside}): the faces of its copies near the player are painted
 * over in dabs, with black ({@link SwallowInside#EATEN}) or with the creature's hide ({@link SwallowInside#FLESH}, the
 * texture {@code tremor:block/swallow_hide}), until each face is wholly painted and drawn as the paint alone; seen
 * from inside a copy (the player's eyes under the hill) the same, turned inside out as the copy is
 * ({@link VertexList#emitInside}). Only whole opaque blocks get dabs; another block (a path, a slab) only darkens when
 * eaten, and the plants on the ground darken with the face they stand on. The paint heals the way it came as the hill
 * settles ({@link AwakeningGround#insideShare}). For {@link DeformationRenderer#draw}; render thread only.
 */
final class SwallowPaint {
    /** What a face is painted with: black, the creature's hide. */
    private static final int BLACK = 0, HIDE = 1;
    private static final ResourceLocation[] SPRITES = {
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/swallow_hide"),
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "block/swallow_hide")};
    /** The layers a column's paint goes into: the first of these its block has. */
    private static final List<RenderType> LAYERS = List.of(RenderType.solid(), RenderType.cutoutMipped(),
            RenderType.cutout(), RenderType.translucent(), RenderType.tripwire());
    /**
     * A column the hill raises less than this (blocks) is painted no further than its share of it, so ground the hill
     * is only reaching gets a few specks and no more, and the paint grows and heals with the hill.
     */
    private static final double FULL_HILL = 0.4;
    /** How far a dab lies out of its face (blocks), and how much farther in than the face a dab seen from inside. */
    private static final float DAB_LIFT = 0.0015f, DAB_INSET = 0.006f;
    /** A face's corner and its two axes, the first crossed with the second its outward normal, by Direction ordinal. */
    private static final float[][] ORIGIN = {{0, 0, 0}, {0, 1, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, 0}, {1, 0, 1}};
    private static final float[][] AXIS_A = {{1, 0, 0}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final float[][] AXIS_B = {{0, 0, 1}, {1, 0, 0}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0}};

    private static int inside = SwallowInside.PLAIN;
    private static double seconds, share, focusX, focusZ;
    /** Each paint's sprite corners: u0, v0, u1, v1. */
    private static final float[][] uv = new float[SPRITES.length][4];
    /** The level's shade of each face, by Direction ordinal. */
    private static final float[] shade = new float[6];
    /** This copy's paint over its base on each face, how far it is, and each face's key. */
    private static final int[] over = new int[6];
    private static final double[] progress = new double[6];
    private static final long[] keys = new long[6];
    private static final int[] dabs = new int[4 * SwallowInside.MAX_DABS];

    private SwallowPaint() {
    }

    /** Sets the frame up for the hill {@code field} swallowing a player (null if none); whether anything is painted. */
    static boolean frame(AwakeningField field, ClientLevel level) {
        inside = field == null ? SwallowInside.PLAIN : AwakeningGround.inside();
        if (inside == SwallowInside.PLAIN || !(AwakeningGround.insideShare() > 0)) {
            inside = SwallowInside.PLAIN;
            return false;
        }
        seconds = AwakeningGround.insideSeconds();
        share = AwakeningGround.insideShare();
        Vec3 focus = field.swellCenter();
        focusX = focus.x();
        focusZ = focus.z();
        TextureAtlas atlas = Minecraft.getInstance().getModelManager().getAtlas(TextureAtlas.LOCATION_BLOCKS);
        for (int i = 0; i < SPRITES.length; i++) {
            TextureAtlasSprite sprite = atlas.getSprite(SPRITES[i]);
            uv[i][0] = sprite.getU0();
            uv[i][1] = sprite.getV0();
            uv[i][2] = sprite.getU1();
            uv[i][3] = sprite.getV1();
        }
        for (Direction d : Direction.values()) {
            shade[d.ordinal()] = level.getShade(d, true);
        }
        return true;
    }

    /** Whether the copies of {@code col}, a column of the swallowing hill, are painted this frame. */
    static boolean paints(Column col) {
        return inside != SwallowInside.PLAIN && !col.fill
                && Math.hypot(col.cx - focusX, col.cz - focusZ) <= SwallowInside.REACH;
    }

    /**
     * Emits copy {@code k} of the stack of {@code col} at {@code (x, y, z)} from the camera, grown by {@code grow}, its
     * {@code layer}'s mesh painted as far as it is now, and inside out as well if the camera is in it
     * ({@code cameraIn}, with the shading of {@link VertexList#emitInside}); {@code hill} is how high the hill alone
     * raises the column. Returns the vertices emitted.
     */
    static int emit(VertexConsumer out, RenderType layer, VertexList mesh, Column col, int k, float x, float y, float z,
                    float grow, float[] insideShade, boolean cameraIn, double hill) {
        double distance = Math.hypot(col.cx - focusX, col.cz - focusZ);
        double cap = Math.min(1, hill / FULL_HILL) * share;
        peak(col, hill);
        int paint = inside == SwallowInside.FLESH ? HIDE : BLACK;
        int full = 0;
        double most = 0;
        for (int f = 0; f < 6; f++) {
            long key = SwallowInside.key(col.x, col.y, col.z, k, f);
            keys[f] = key;
            double p = Math.min(cap, painted(col, distance, SwallowInside.chance(key)));
            over[f] = paint;
            progress[f] = p;
            most = Math.max(most, p);
            if (p >= 1) {
                full |= 1 << f;
            }
        }
        if (!col.cube) {
            // Not a whole block: its faces are not the voxel's, so no dabs; eaten, it darkens as a whole.
            float dim = inside == SwallowInside.EATEN ? (float) (1 - most) : 1;
            mesh.emit(out, x, y, z, grow, dim);
            int n = mesh.size();
            if (cameraIn) {
                n += mesh.emitInside(out, x, y, z, insideShade, 0);
            }
            return n;
        }
        int n = mesh.emitCulled(out, x, y, z, full, grow);
        if (cameraIn) {
            n += mesh.emitInside(out, x, y, z, insideShade, full);
        }
        if (layer != layer(col)) {
            return n; // the paint goes once, with the first layer of the block
        }
        float s = 1 + 2 * grow, c = 0.5f - 0.5f * s;
        int light = mesh.light();
        float lift = DAB_LIFT * Math.max(1f, (float) Math.sqrt(x * x + y * y + z * z)
                / DeformationRenderer.GROW_DISTANCE);
        float pull = 2 * VertexList.INSET_HALF;
        int grid = SwallowInside.GRID;
        for (int f = 0; f < 6; f++) {
            double p = progress[f];
            if (p >= 1) {
                n += quad(out, over[f], f, 0, 0, grid, grid, x, y, z, s, c, 0, light, false, 0, insideShade, keys[f]);
                if (cameraIn) {
                    n += quad(out, over[f], f, 0, 0, grid, grid, x, y, z, s, c, 0, light, true, pull, insideShade,
                            keys[f]);
                }
            }
            if (p > 0 && p < 1) {
                int count = SwallowInside.dabs(keys[f], p, f >= 2, dabs);
                for (int i = 0; i < count; i++) {
                    int o = 4 * i;
                    n += quad(out, over[f], f, dabs[o], dabs[o + 1], dabs[o + 2], dabs[o + 3], x, y, z, s, c, lift,
                            light, false, 0, insideShade, keys[f]);
                    if (cameraIn) {
                        n += quad(out, over[f], f, dabs[o], dabs[o + 1], dabs[o + 2], dabs[o + 3], x, y, z, s, c, 0,
                                light, true, pull + DAB_INSET, insideShade, keys[f]);
                    }
                }
            }
        }
        return n;
    }

    /**
     * How bright the plants on top of {@code col} are drawn (riding on its highest copy): eaten, they go black with the
     * face they stand on; on the hide, dark.
     */
    static float decoShade(Column col, double hill) {
        long key = SwallowInside.key(col.x, col.y, col.z, 0, Direction.UP.ordinal());
        peak(col, hill);
        double p = Math.min(Math.min(1, hill / FULL_HILL) * share,
                painted(col, Math.hypot(col.cx - focusX, col.cz - focusZ), SwallowInside.chance(key)));
        return (float) (1 - p * (inside == SwallowInside.EATEN ? 1 : 0.65));
    }

    /** Notes the highest the hill has raised {@code col} in this swallowing ({@link Column#paintPeak}). */
    private static void peak(Column col, double hill) {
        int event = AwakeningGround.insideEvent();
        if (col.paintEvent != event) {
            col.paintEvent = event;
            col.paintPeak = 0;
        }
        col.paintPeak = Math.max(col.paintPeak, hill);
    }

    /**
     * How far a face of {@code col} ({@code distance} from the player across, {@code chance} its own) is painted by the
     * inside: by the time, or by how high the hill has raised its column, whichever is further.
     */
    private static double painted(Column col, double distance, double chance) {
        return Math.max(SwallowInside.progress(inside, seconds, distance, chance),
                SwallowInside.raised(inside, col.paintPeak, distance, chance));
    }

    /** The layer {@code col}'s paint goes into: the first of {@link #LAYERS} its block is drawn in. */
    private static RenderType layer(Column col) {
        for (RenderType type : LAYERS) {
            if (col.meshes.containsKey(type)) {
                return type;
            }
        }
        return null;
    }

    /**
     * One rectangle of {@code paint}, {@code [a0, a1] x [b0, b1]} in texels on face {@code f} of the voxel at
     * {@code (x, y, z)} from the camera: grown as the copy is ({@code s}, {@code c}) and lifted {@code lift} out of the
     * face, or seen from inside ({@code in}: turned the other way, pulled {@code pull} toward the middle as
     * {@link VertexList#emitInside} pulls a face, shaded as it shades one). Black; or the hide's texels there, shaded
     * as a face of a block that way is, turned and mirrored by the face's {@code key} (it wraps round), so the faces
     * side by side do not repeat one picture.
     */
    private static int quad(VertexConsumer out, int paint, int f, int a0, int b0, int a1, int b1, float x, float y,
                            float z, float s, float c, float lift, int light, boolean in, float pull,
                            float[] insideShade, long key) {
        float[] o = ORIGIN[f], a = AXIS_A[f], b = AXIS_B[f];
        Direction dir = Direction.from3DDataValue(f);
        float nx = dir.getStepX(), ny = dir.getStepY(), nz = dir.getStepZ();
        int colour;
        if (paint == BLACK) {
            colour = 0xFF000000;
        } else {
            int g = Math.min(255, Math.round(255 * shade[f] * (in ? insideShade[f] : 1)));
            colour = 0xFF000000 | g << 16 | g << 8 | g;
        }
        int turn = (int) (key >>> 20 & 7);
        float[] t = uv[paint];
        for (int j = 0; j < 4; j++) {
            // Counter-clockwise seen from outside; the other way round from inside.
            int corner = in ? 3 - j : j;
            float ca = (corner == 1 || corner == 2 ? a1 : a0) / (float) SwallowInside.GRID;
            float cb = (corner >= 2 ? b1 : b0) / (float) SwallowInside.GRID;
            float px = o[0] + a[0] * ca + b[0] * cb, py = o[1] + a[1] * ca + b[1] * cb;
            float pz = o[2] + a[2] * ca + b[2] * cb;
            if (in) {
                px += (0.5f - px) * pull;
                py += (0.5f - py) * pull;
                pz += (0.5f - pz) * pull;
            } else {
                px = px * s + c + nx * lift;
                py = py * s + c + ny * lift;
                pz = pz * s + c + nz * lift;
            }
            float tu = (turn & 1) == 0 ? ca : 1 - cb, tv = (turn & 1) == 0 ? 1 - cb : ca;
            tu = (turn & 2) == 0 ? tu : 1 - tu;
            tv = (turn & 4) == 0 ? tv : 1 - tv;
            out.addVertex(px + x, py + y, pz + z, colour, t[0] + (t[2] - t[0]) * tu, t[1] + (t[3] - t[1]) * tv,
                    OverlayTexture.NO_OVERLAY, light, in ? -nx : nx, in ? -ny : ny, in ? -nz : nz);
        }
        return 4;
    }
}
