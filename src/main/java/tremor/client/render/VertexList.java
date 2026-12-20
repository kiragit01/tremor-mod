package tremor.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;

import java.util.Arrays;

/**
 * Recorded block-model vertices (block-local positions), replayed every frame at a new offset. Doubles as the
 * {@link VertexConsumer} that records them, so the vanilla model tesselator can bake straight into it.
 */
final class VertexList implements VertexConsumer {
    /**
     * x, y, z, u, v, nx, ny, nz as floats + color, light as raw int bits, then the colour and light of the plain look a
     * risen copy takes ({@link #plain}).
     */
    static final int STRIDE = 12;
    /** How far (blocks) a face turned inside out ({@link #emitInside}) lies inside the face of the voxel. */
    static final float INSET_HALF = 0.008f; // over the most a neighbour grows near the camera (Column#stackGrow)

    /** How far (blocks) a corner may lie off the face of the voxel and the quad still count as on that face. */
    static final float ON_FACE = 1e-4f;

    private float[] data = new float[STRIDE * 24];
    private int size; // in vertices
    /** Per quad, the {@link Direction} ordinal of the face of the voxel it lies on, or -1; worked out for {@link #faced}. */
    private byte[] faces;
    private int faced = -1;

    int size() {
        return size;
    }

    float x(int i) {
        return data[i * STRIDE];
    }

    float y(int i) {
        return data[i * STRIDE + 1];
    }

    float z(int i) {
        return data[i * STRIDE + 2];
    }

    /**
     * Tests only (the autotest's {@code tint}): the copies are drawn tinted, told from the real blocks on shots, and
     * from each other by {@link #kind}: a stack's copies red, a seam's green, a swelling's cells yellow, and faces
     * turned inside out ({@link #emitInside}) blue.
     */
    static boolean tinted;
    static final int STACK = 0, SEAM = 1, FILL = 2, INSIDE = 3;
    /** What is being emitted, for the tint; the renderer sets it back to {@link #STACK}. */
    static int kind = STACK;

    /**
     * How far (0..256) the copies emitted now are drawn in their plain look instead of the shade they were baked with at
     * rest: the renderer sets it for each copy by how high it stands over its place ({@code DeformationRenderer.shade})
     * and sets it back to 0. Each vertex's colour and light are mixed between the two.
     */
    static int plain;

    /**
     * While a copy is baked: the light (packed) of its plain look, the light of the open space nearest its block,
     * recorded beside each vertex's own with its colour lit evenly, each face by its side, no soft shade
     * ({@link #putBulkData}); -1: the plain look is the baked one (a face seen only risen, other meshes).
     */
    static int plainLight = -1;
    /** While a copy is baked: its axis; the plain look of a face across it (a risen side) is darkened as a buried one. */
    static Direction.Axis plainAxis;

    /** The colour at {@code o} mixed {@code t} (0..256) of the way to its plain look. */
    private static int colour(float[] d, int o, int t) {
        int c = Float.floatToRawIntBits(d[o + 8]);
        return t == 0 ? c : t == 256 ? Float.floatToRawIntBits(d[o + 10]) : mix(c, Float.floatToRawIntBits(d[o + 10]), t);
    }

    /** The packed light at {@code o} mixed {@code t} (0..256) of the way to its plain look. */
    private static int light(float[] d, int o, int t) {
        int l = Float.floatToRawIntBits(d[o + 9]);
        return t == 0 ? l : t == 256 ? Float.floatToRawIntBits(d[o + 11]) : mix(l, Float.floatToRawIntBits(d[o + 11]), t);
    }

    /**
     * {@code a} and {@code b} mixed byte by byte, {@code t} (0..256) of the way to {@code b}: an ARGB colour, or a
     * packed light (block light in the low half, sky in the high, each at most 240).
     */
    static int mix(int a, int b, int t) {
        int u = 256 - t;
        int even = ((a & 0xFF00FF) * u + (b & 0xFF00FF) * t) >>> 8 & 0xFF00FF;
        int odd = ((a >>> 8 & 0xFF00FF) * u + (b >>> 8 & 0xFF00FF) * t) & 0xFF00FF00;
        return odd | even;
    }

    /** The colour {@code argb}, tinted by {@link #kind} if {@link #tinted}. */
    private static int tint(int argb) {
        return tinted ? tint(argb, kind) : argb;
    }

    /** The highest y of any vertex (block-local), worked out again if vertices were recorded since. */
    float top() {
        if (topped != size) {
            top = 0;
            for (int i = 0; i < size; i++) {
                top = Math.max(top, data[i * STRIDE + 1]);
            }
            topped = size;
        }
        return top;
    }

    private float top;
    private int topped = -1;

    /**
     * {@link #emit}, stretched upward by {@code sy} from the bottom of the voxel: a copy of a thin layer drawn as a whole
     * block, under the top copy of a stack that would otherwise be a ladder of thin slabs with gaps between them.
     */
    void emitStretched(VertexConsumer out, float dx, float dy, float dz, float grow, float sy) {
        float[] d = data;
        float s = 1 + 2 * grow, c = 0.5f - 0.5f * s;
        dx += c;
        dy += c;
        dz += c;
        int t = plain;
        for (int i = 0, o = 0; i < size; i++, o += STRIDE) {
            out.addVertex(d[o] * s + dx, d[o + 1] * sy * s + dy, d[o + 2] * s + dz, tint(colour(d, o, t)), d[o + 3],
                    d[o + 4], OverlayTexture.NO_OVERLAY, light(d, o, t), d[o + 5], d[o + 6], d[o + 7]);
        }
    }

    private static int tint(int argb, int kind) {
        int r = argb >> 16 & 0xFF, g = argb >> 8 & 0xFF, b = argb & 0xFF;
        switch (kind) {
            case SEAM -> {
                r = r * 2 / 5;
                b = b * 2 / 5;
            }
            case FILL -> b = b * 2 / 5;
            case INSIDE -> {
                r = r * 2 / 5;
                g = g * 2 / 5;
            }
            default -> {
                g = g * 2 / 5;
                b = b * 2 / 5;
            }
        }
        return argb & 0xFF000000 | r << 16 | g << 8 | b;
    }

    /** Emits every vertex translated by {@code (dx, dy, dz)}. */
    void emit(VertexConsumer out, float dx, float dy, float dz) {
        emit(out, dx, dy, dz, 0);
    }

    /**
     * Emits every vertex, recorded with the game's tesselator unmoved, moved by {@code pose} as the tesselator moves a
     * block's by a pose whose normals it leaves as they are (translations, a scale alike on every axis): the same
     * sums, so the very vertices it gives. Untinted (not a copy).
     */
    void emit(VertexConsumer out, org.joml.Matrix4f pose) {
        float[] d = data;
        org.joml.Vector3f at = new org.joml.Vector3f();
        for (int i = 0, o = 0; i < size; i++, o += STRIDE) {
            pose.transformPosition(d[o], d[o + 1], d[o + 2], at);
            out.addVertex(at.x(), at.y(), at.z(), Float.floatToRawIntBits(d[o + 8]), d[o + 3], d[o + 4],
                    OverlayTexture.NO_OVERLAY, Float.floatToRawIntBits(d[o + 9]), d[o + 5], d[o + 6], d[o + 7]);
        }
    }

    /**
     * {@link #emit}, the copy grown by {@code grow} on every side about its middle: two copies (or a copy and the block
     * it is laid over) whose faces would lie in one plane, each grown by a little of its own, show the same one in
     * front frame after frame instead of flickering between them (the user).
     */
    void emit(VertexConsumer out, float dx, float dy, float dz, float grow) {
        emit(out, dx, dy, dz, grow, 1);
    }

    /** {@link #emit(VertexConsumer, float, float, float, float)} with every colour darkened to {@code factor}. */
    void emit(VertexConsumer out, float dx, float dy, float dz, float grow, float factor) {
        float[] d = data;
        float s = 1 + 2 * grow, c = 0.5f - 0.5f * s;
        dx += c;
        dy += c;
        dz += c;
        int t = plain;
        for (int i = 0, o = 0; i < size; i++, o += STRIDE) {
            int colour = colour(d, o, t);
            out.addVertex(d[o] * s + dx, d[o + 1] * s + dy, d[o + 2] * s + dz,
                    tint(factor < 1 ? scale(colour, factor) : colour), d[o + 3], d[o + 4], OverlayTexture.NO_OVERLAY,
                    light(d, o, t), d[o + 5], d[o + 6], d[o + 7]);
        }
    }

    /**
     * Emits every quad but those on a face of the voxel whose bit is set in {@code hidden} (by {@link Direction}
     * ordinal), translated by {@code (dx, dy, dz)}; returns how many vertices it emitted. Quads only.
     */
    int emitCulled(VertexConsumer out, float dx, float dy, float dz, int hidden, float grow) {
        if (hidden == 0) {
            emit(out, dx, dy, dz, grow);
            return size;
        }
        byte[] face = faces();
        float[] d = data;
        float s = 1 + 2 * grow, c = 0.5f - 0.5f * s;
        dx += c;
        dy += c;
        dz += c;
        int emitted = 0, t = plain;
        for (int q = 0; q + 4 <= size; q += 4) {
            int f = face[q >> 2];
            if (f >= 0 && (hidden >> f & 1) != 0) {
                continue;
            }
            for (int i = q, o = q * STRIDE; i < q + 4; i++, o += STRIDE) {
                out.addVertex(d[o] * s + dx, d[o + 1] * s + dy, d[o + 2] * s + dz, tint(colour(d, o, t)), d[o + 3],
                        d[o + 4], OverlayTexture.NO_OVERLAY, light(d, o, t), d[o + 5], d[o + 6], d[o + 7]);
            }
            emitted += 4;
        }
        return emitted;
    }

    /**
     * {@link #emitCulled} at the light {@code light} (packed) instead of the light it was baked with: a copy that takes
     * the light of the place it is drawn at (the Depth's creature, black in the dark, lit where the lantern falls),
     * its colour times {@code shade}.
     */
    int emitLit(VertexConsumer out, float dx, float dy, float dz, int hidden, int light, float shade) {
        byte[] face = hidden == 0 ? null : faces();
        float[] d = data;
        int emitted = 0;
        for (int q = 0; q + 4 <= size; q += 4) {
            if (face != null) {
                int f = face[q >> 2];
                if (f >= 0 && (hidden >> f & 1) != 0) {
                    continue;
                }
            }
            for (int i = q, o = q * STRIDE; i < q + 4; i++, o += STRIDE) {
                int colour = Float.floatToRawIntBits(d[o + 8]);
                out.addVertex(d[o] + dx, d[o + 1] + dy, d[o + 2] + dz, tint(shade < 1 ? scale(colour, shade) : colour),
                        d[o + 3], d[o + 4], OverlayTexture.NO_OVERLAY, light, d[o + 5], d[o + 6], d[o + 7]);
            }
            emitted += 4;
        }
        return emitted;
    }

    /** The light and shade at a corner of a copy, given where it is drawn (from the camera). */
    interface Corners {
        /** Packed light at {@code (x, y, z)}. */
        int light(float x, float y, float z);

        /** The colour's factor at {@code (x, y, z)}. */
        float shade(float x, float y, float z);
    }

    /**
     * {@link #emitLit}, each corner taking its own light and shade from {@code corners} where it is drawn: smooth light
     * eased across blocks, and darkening that runs over many blocks without steps.
     */
    int emitCorners(VertexConsumer out, float dx, float dy, float dz, int hidden, Corners corners, float shade) {
        byte[] face = hidden == 0 ? null : faces();
        float[] d = data;
        int emitted = 0;
        for (int q = 0; q + 4 <= size; q += 4) {
            if (face != null) {
                int f = face[q >> 2];
                if (f >= 0 && (hidden >> f & 1) != 0) {
                    continue;
                }
            }
            for (int i = q, o = q * STRIDE; i < q + 4; i++, o += STRIDE) {
                float x = d[o] + dx, y = d[o + 1] + dy, z = d[o + 2] + dz;
                // Taken a little out along the face, so a corner's light is the water's in front of it.
                float lx = x + d[o + 5] * 0.5f, ly = y + d[o + 6] * 0.5f, lz = z + d[o + 7] * 0.5f;
                int colour = scale(Float.floatToRawIntBits(d[o + 8]), shade * corners.shade(lx, ly, lz));
                out.addVertex(x, y, z, tint(colour), d[o + 3], d[o + 4], OverlayTexture.NO_OVERLAY,
                        corners.light(lx, ly, lz), d[o + 5], d[o + 6], d[o + 7]);
            }
            emitted += 4;
        }
        return emitted;
    }

    /** {@link #faces}, worked out again if vertices were recorded since. */
    private byte[] faces() {
        if (faced == size) {
            return faces;
        }
        int quads = size / 4;
        faces = new byte[quads];
        float[] d = data;
        for (int q = 0; q < quads; q++) {
            int first = q * 4 * STRIDE;
            Direction dir = Direction.getNearest(d[first + 5], d[first + 6], d[first + 7]);
            int axis = dir.getAxis().ordinal(); // x 0, y 1, z 2: the offset of the coordinate in a vertex
            float plane = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
            boolean on = true;
            for (int j = 0; j < 4 && on; j++) {
                on = Math.abs(d[first + j * STRIDE + axis] - plane) <= ON_FACE;
            }
            faces[q] = (byte) (on ? dir.ordinal() : -1);
        }
        faced = size;
        return faces;
    }

    /**
     * Emits every quad turned inside out, translated by {@code (dx, dy, dz)}: its corners in the opposite order and
     * its normal reversed, so that it faces into the voxel and is seen from inside it (a camera inside a raised copy);
     * pulled {@value #INSET_HALF} towards the middle of the voxel, so that it lies in front of the faces of whatever
     * touches the voxel there, and lit as a face turned the other way would be: its colour (which carries the
     * shading of its own direction) times {@code shade[direction]}, by the {@link Direction} ordinal of the face's
     * outward normal. Quads only (4 vertices each, as the chunk layers are).
     */
    void emitInside(VertexConsumer out, float dx, float dy, float dz, float[] shade) {
        emitInside(out, dx, dy, dz, shade, 1f, 0);
    }

    /** {@link #emitInside}, stretched upward by {@code sy} as {@link #emitStretched} does. */
    void emitInside(VertexConsumer out, float dx, float dy, float dz, float[] shade, float sy) {
        emitInside(out, dx, dy, dz, shade, sy, 0);
    }

    /**
     * {@link #emitInside(VertexConsumer, float, float, float, float[])} but for the quads on a face of the voxel whose
     * bit is set in {@code hidden} (by {@link Direction} ordinal); returns how many vertices it emitted.
     */
    int emitInside(VertexConsumer out, float dx, float dy, float dz, float[] shade, int hidden) {
        return emitInside(out, dx, dy, dz, shade, 1f, hidden);
    }

    /** Both: stretched upward by {@code sy}, without the quads on the faces {@code hidden}; the vertices emitted. */
    private int emitInside(VertexConsumer out, float dx, float dy, float dz, float[] shade, float sy, int hidden) {
        float[] d = data;
        float pull = 2 * INSET_HALF;
        byte[] face = hidden == 0 ? null : faces();
        int emitted = 0, t = plain;
        for (int q = 0; q + 4 <= size; q += 4) {
            if (face != null && face[q >> 2] >= 0 && (hidden >> face[q >> 2] & 1) != 0) {
                continue;
            }
            emitted += 4;
            int first = q * STRIDE;
            float factor = shade[Direction.getNearest(d[first + 5], d[first + 6], d[first + 7]).ordinal()];
            for (int j = 3; j >= 0; j--) {
                int o = (q + j) * STRIDE;
                float x = d[o] + (0.5f - d[o]) * pull;
                float y = d[o + 1] * sy + (0.5f - d[o + 1] * sy) * pull;
                float z = d[o + 2] + (0.5f - d[o + 2]) * pull;
                int colour = scale(colour(d, o, t), factor);
                out.addVertex(x + dx, y + dy, z + dz, tinted ? tint(colour, INSIDE) : colour, d[o + 3],
                        d[o + 4], OverlayTexture.NO_OVERLAY, light(d, o, t), -d[o + 5], -d[o + 6], -d[o + 7]);
            }
        }
        return emitted;
    }

    /**
     * {@link #emitInside} lit as {@link #emitLit} is, at {@code light} and every face's colour times {@code shade}: for
     * copies that take the light where they are, not the light they were baked with (the Depth's creature).
     */
    int emitInsideLit(VertexConsumer out, float dx, float dy, float dz, int light, float shade) {
        float[] d = data;
        float pull = 2 * INSET_HALF;
        for (int q = 0; q + 4 <= size; q += 4) {
            for (int j = 3; j >= 0; j--) {
                int o = (q + j) * STRIDE;
                int colour = Float.floatToRawIntBits(d[o + 8]);
                out.addVertex(d[o] + (0.5f - d[o]) * pull + dx, d[o + 1] + (0.5f - d[o + 1]) * pull + dy,
                        d[o + 2] + (0.5f - d[o + 2]) * pull + dz, tint(shade < 1 ? scale(colour, shade) : colour),
                        d[o + 3], d[o + 4], OverlayTexture.NO_OVERLAY, light, -d[o + 5], -d[o + 6], -d[o + 7]);
            }
        }
        return size;
    }

    /**
     * {@link #emit(VertexConsumer, float, float, float, float)}, its colour times {@code shade} (0: black, whatever the
     * light: the Depth's oil creature, which reflects none).
     */
    void emitShaded(VertexConsumer out, float dx, float dy, float dz, float grow, float shade) {
        float[] d = data;
        float s = 1 + 2 * grow, c = 0.5f - 0.5f * s;
        dx += c;
        dy += c;
        dz += c;
        for (int i = 0, o = 0; i < size; i++, o += STRIDE) {
            out.addVertex(d[o] * s + dx, d[o + 1] * s + dy, d[o + 2] * s + dz,
                    tint(scale(Float.floatToRawIntBits(d[o + 8]), shade)), d[o + 3], d[o + 4], OverlayTexture.NO_OVERLAY,
                    Float.floatToRawIntBits(d[o + 9]), d[o + 5], d[o + 6], d[o + 7]);
        }
    }

    /** {@link #emitShaded} at the light {@code light} (packed) instead of the light it was baked with. */
    int emitLitGrown(VertexConsumer out, float dx, float dy, float dz, float grow, int light, float shade) {
        return emitLitGrown(out, dx, dy, dz, grow, 0, light, shade);
    }

    /**
     * {@link #emitLitGrown(VertexConsumer, float, float, float, float, int, float)} but for the quads on a face of the
     * voxel whose bit is set in {@code hidden} (by {@link Direction} ordinal); returns how many vertices it emitted.
     */
    int emitLitGrown(VertexConsumer out, float dx, float dy, float dz, float grow, int hidden, int light, float shade) {
        byte[] face = hidden == 0 ? null : faces();
        float[] d = data;
        float s = 1 + 2 * grow, c = 0.5f - 0.5f * s;
        dx += c;
        dy += c;
        dz += c;
        int emitted = 0;
        for (int q = 0; q + 4 <= size; q += 4) {
            if (face != null) {
                int f = face[q >> 2];
                if (f >= 0 && (hidden >> f & 1) != 0) {
                    continue;
                }
            }
            for (int i = q, o = q * STRIDE; i < q + 4; i++, o += STRIDE) {
                out.addVertex(d[o] * s + dx, d[o + 1] * s + dy, d[o + 2] * s + dz,
                        tint(scale(Float.floatToRawIntBits(d[o + 8]), shade)), d[o + 3], d[o + 4], OverlayTexture.NO_OVERLAY,
                        light, d[o + 5], d[o + 6], d[o + 7]);
            }
            emitted += 4;
        }
        return emitted;
    }

    /** An ARGB colour with red, green and blue times {@code factor} (clamped), alpha kept. */
    private static int scale(int argb, float factor) {
        int r = Math.min(255, Math.round((argb >> 16 & 0xFF) * factor));
        int g = Math.min(255, Math.round((argb >> 8 & 0xFF) * factor));
        int b = Math.min(255, Math.round((argb & 0xFF) * factor));
        return argb & 0xFF000000 | r << 16 | g << 8 | b;
    }

    /** Emits vertex {@code i} at an explicit position (used by the warp style). */
    void emitAt(VertexConsumer out, int i, float x, float y, float z) {
        int o = i * STRIDE;
        float[] d = data;
        out.addVertex(x, y, z, colour(d, o, plain), d[o + 3], d[o + 4], OverlayTexture.NO_OVERLAY, light(d, o, plain),
                d[o + 5], d[o + 6], d[o + 7]);
    }

    // ---- recording ----

    /**
     * A quad as the game's tesselator hands it over, recorded as usual; while a copy is baked ({@link #plainLight}),
     * with its plain look beside it: the same quad lit at that light, by the game's shading of its side alone, a side
     * across the copy's axis darker as a buried one is ({@code DeformationRenderer.BURIED_SHADE}).
     */
    @Override
    public void putBulkData(PoseStack.Pose pose, BakedQuad quad, float[] brightness, float red, float green, float blue,
                            float alpha, int[] lightmap, int packedOverlay, boolean readAlpha) {
        int first = size;
        VertexConsumer.super.putBulkData(pose, quad, brightness, red, green, blue, alpha, lightmap, packedOverlay, readAlpha);
        int light = plainLight;
        if (light < 0 || size != first + 4) {
            return;
        }
        var level = Minecraft.getInstance().level;
        float shade = level == null ? 1 : level.getShade(quad.getDirection(), quad.isShade());
        if (quad.isShade() && plainAxis != null && quad.getDirection().getAxis() != plainAxis) {
            shade *= DeformationRenderer.BURIED_SHADE;
        }
        VertexConsumer.super.putBulkData(pose, quad, new float[]{shade, shade, shade, shade}, red, green, blue, alpha,
                new int[]{light, light, light, light}, packedOverlay, readAlpha);
        for (int k = 0; k < 4; k++) {
            int o = (first + k) * STRIDE, p = (first + 4 + k) * STRIDE;
            data[o + 10] = data[p + 8];
            data[o + 11] = data[p + 9];
        }
        size -= 4;
    }

    @Override
    public void addVertex(float x, float y, float z, int color, float u, float v, int packedOverlay, int packedLight,
                          float normalX, float normalY, float normalZ) {
        int o = grow();
        data[o] = x;
        data[o + 1] = y;
        data[o + 2] = z;
        data[o + 3] = u;
        data[o + 4] = v;
        data[o + 5] = normalX;
        data[o + 6] = normalY;
        data[o + 7] = normalZ;
        data[o + 8] = data[o + 10] = Float.intBitsToFloat(color);
        data[o + 9] = data[o + 11] = Float.intBitsToFloat(packedLight);
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        int o = grow();
        data[o] = x;
        data[o + 1] = y;
        data[o + 2] = z;
        data[o + 8] = data[o + 10] = Float.intBitsToFloat(-1);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        data[last() + 8] = data[last() + 10] = Float.intBitsToFloat(alpha << 24 | red << 16 | green << 8 | blue);
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        int o = last();
        data[o + 3] = u;
        data[o + 4] = v;
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        return this; // overlay is not part of terrain vertices
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        data[last() + 9] = data[last() + 11] = Float.intBitsToFloat(u & 0xFFFF | v << 16);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float normalX, float normalY, float normalZ) {
        int o = last();
        data[o + 5] = normalX;
        data[o + 6] = normalY;
        data[o + 7] = normalZ;
        return this;
    }

    private int grow() {
        int o = size * STRIDE;
        if (o + STRIDE > data.length) {
            data = Arrays.copyOf(data, data.length * 2);
        }
        size++;
        return o;
    }

    private int last() {
        return (size - 1) * STRIDE;
    }
}
