package tremor.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * A vertex consumer that turns every position and normal it is given by a rotation before passing it on: the Depth's
 * creature is worked out in its own axes round the camera and turned into the world's here, whole, so its blocks stay
 * cubes that fit together however it faces.
 */
final class Turned implements VertexConsumer, VertexList.Whole {
    private VertexConsumer to;
    /** The columns: where the body's x, y and z axes point in the world. */
    private float ax, ay, az, bx, by, bz, cx, cy, cz;
    /** What follows is shrunk by {@code s} about {@code (mx, my, mz)}, given as positions are, before the turn. */
    private float mx, my, mz, s = 1;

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

    /**
     * Shrinks what follows by {@code s} about {@code (x, y, z)}, given as positions are (1 leaves it whole; above 1 it
     * grows, and about the camera it is drawn farther off and as much larger, looking the same).
     */
    Turned shrink(double x, double y, double z, double s) {
        mx = (float) x;
        my = (float) y;
        mz = (float) z;
        this.s = (float) s;
        return this;
    }

    @Override
    public void vertex(float x, float y, float z, float red, float green, float blue, float alpha, float u, float v,
                       int packedOverlay, int packedLight, float nx, float ny, float nz) {
        if (s != 1) {
            x = mx + (x - mx) * s;
            y = my + (y - my) * s;
            z = mz + (z - mz) * s;
        }
        // Into the game's builder straight, if it builds the block format (VertexList.vertex).
        VertexList.vertex(to, x * ax + y * bx + z * cx, x * ay + y * by + z * cy, x * az + y * bz + z * cz, red, green,
                blue, alpha, u, v, packedOverlay, packedLight, nx * ax + ny * bx + nz * cx, nx * ay + ny * by + nz * cy,
                nx * az + ny * bz + nz * cz);
    }

    /** {@link #vertex} with its colour whole (VertexList.put): turned the same way. */
    @Override
    public void put(float x, float y, float z, int argb, float u, float v, int light, float nx, float ny, float nz) {
        if (s != 1) {
            x = mx + (x - mx) * s;
            y = my + (y - my) * s;
            z = mz + (z - mz) * s;
        }
        VertexList.put(to, x * ax + y * bx + z * cx, x * ay + y * by + z * cy, x * az + y * bz + z * cz, argb, u, v,
                light, nx * ax + ny * bx + nz * cx, nx * ay + ny * by + nz * cy, nx * az + ny * bz + nz * cz);
    }

    @Override
    public VertexConsumer vertex(double dx, double dy, double dz) {
        float x = (float) dx, y = (float) dy, z = (float) dz;
        if (s != 1) {
            x = mx + (x - mx) * s;
            y = my + (y - my) * s;
            z = mz + (z - mz) * s;
        }
        to.vertex(x * ax + y * bx + z * cx, x * ay + y * by + z * cy, x * az + y * bz + z * cz);
        return this;
    }

    @Override
    public VertexConsumer color(int red, int green, int blue, int alpha) {
        to.color(red, green, blue, alpha);
        return this;
    }

    @Override
    public VertexConsumer uv(float u, float v) {
        to.uv(u, v);
        return this;
    }

    @Override
    public VertexConsumer overlayCoords(int u, int v) {
        to.overlayCoords(u, v);
        return this;
    }

    @Override
    public VertexConsumer uv2(int u, int v) {
        to.uv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer normal(float nx, float ny, float nz) {
        to.normal(nx * ax + ny * bx + nz * cx, nx * ay + ny * by + nz * cy, nx * az + ny * bz + nz * cz);
        return this;
    }

    @Override
    public void endVertex() {
        to.endVertex();
    }

    @Override
    public void defaultColor(int red, int green, int blue, int alpha) {
        to.defaultColor(red, green, blue, alpha);
    }

    @Override
    public void unsetDefaultColor() {
        to.unsetDefaultColor();
    }
}
