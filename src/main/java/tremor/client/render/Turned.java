package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * A vertex consumer that turns every position and normal it is given by a rotation before passing it on: the Depth's
 * creature is worked out in its own axes round the camera and turned into the world's here, whole, so its blocks stay
 * cubes that fit together however it faces.
 */
final class Turned implements VertexConsumer {
    private VertexConsumer to;
    /** The columns: where the body's x, y and z axes point in the world. */
    private float ax, ay, az, bx, by, bz, cx, cy, cz;

    Turned set(VertexConsumer to, double[] x, double[] y, double[] z) {
        this.to = to;
        ax = (float) x[0];
        ay = (float) x[1];
        az = (float) x[2];
        bx = (float) y[0];
        by = (float) y[1];
        bz = (float) y[2];
        cx = (float) z[0];
        cy = (float) z[1];
        cz = (float) z[2];
        return this;
    }

    @Override
    public void addVertex(float x, float y, float z, int color, float u, float v, int packedOverlay, int packedLight,
                          float nx, float ny, float nz) {
        to.addVertex(x * ax + y * bx + z * cx, x * ay + y * by + z * cy, x * az + y * bz + z * cz, color, u, v,
                packedOverlay, packedLight, nx * ax + ny * bx + nz * cx, nx * ay + ny * by + nz * cy,
                nx * az + ny * bz + nz * cz);
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        to.addVertex(x * ax + y * bx + z * cx, x * ay + y * by + z * cy, x * az + y * bz + z * cz);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        to.setColor(red, green, blue, alpha);
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        to.setUv(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        to.setUv1(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        to.setUv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float nx, float ny, float nz) {
        to.setNormal(nx * ax + ny * bx + nz * cx, nx * ay + ny * by + nz * cy, nx * az + ny * bz + nz * cz);
        return this;
    }
}
