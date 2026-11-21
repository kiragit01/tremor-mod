package tremor.client.lair;
import tremor.core.lair.LairShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tremor.client.hollow.PathMap;
import tremor.client.hollow.VeinWeb;
import tremor.core.shape.SwallowBlots;

/**
 * The veins of a lair in the world: the creature's web ({@link VeinWeb}, the hollow's) over every face of rock its air
 * touches, the descent, the passages, the caves, the domes and the dead ends alike: cords weaving in the creases,
 * strands over floors, walls, steps and domes with no regard for the relief, denser round the heart by way, nothing
 * laid along a way or to a sleeper. With how far along the ways from the heart each texel lies, by which the client
 * lights each beat as it runs out ({@code tremor.client.lair.LairVeins}). Worked out once a lair, off the render thread;
 * in the lair's own blocks (relative to its mouth). Plain Java (the web's code is plain Java too, kept by the hollow).
 */
public final class VeinMesh {
    /** A face of a block with the web on it. */
    public static final class Face {
        /** The block and which of its faces (0 down, 1 up, 2 north, 3 south, 4 west, 5 east). */
        public final int x, y, z, side;
        /** The texels, packed as the web packs them (u, v on the face's grid as {@link SwallowBlots} lays it, ...). */
        public final int[] texels;
        /** How far along the ways from the heart each texel lies (blocks), its strand's lag in it. */
        public final float[] arcs;
        public final float least, most;
        /** The same at rest as few rectangles, {u0, v0, u1, v1} each: the strands' bright texels and their dark ones. */
        public final int[] middle, rim;
        /** The painter's: the light on it, the frame it was last looked at, whether its block is there and open. */
        public int light, looked = -100000;
        public boolean shown;

        Face(int x, int y, int z, int side, VeinWeb.Face web) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            texels = web.texels;
            arcs = new float[texels.length];
            float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
            for (int i = 0; i < texels.length; i++) {
                arcs[i] = (float) VeinWeb.way(web, 0, texels[i]);
                lo = Math.min(lo, arcs[i]);
                hi = Math.max(hi, arcs[i]);
            }
            least = lo;
            most = hi;
            middle = rects(texels, true);
            rim = rects(texels, false);
        }
    }

    /** The faces by the 16-block cell of the lair they are in ({@link LairShape#key} of the cell). */
    public final Map<Long, List<Face>> cells = new HashMap<>();
    public int faces, texels;

    private VeinMesh() {
    }

    /** Whether a texel at rest is one of a strand's bright ones (the two brighter of the web's four shades). */
    public static boolean bright(int texel) {
        return VeinWeb.shade(texel) >= 2;
    }

    private static int[] rects(int[] texels, boolean bright) {
        int[] rows = new int[16], out = new int[4 * 256];
        for (int t : texels) {
            if (bright(t) == bright) {
                rows[VeinWeb.v(t)] |= 1 << VeinWeb.u(t);
            }
        }
        return java.util.Arrays.copyOf(out, 4 * SwallowBlots.rects(rows, 0, out));
    }

    /**
     * The web over every face of rock that looks into the air of {@code shape} a way from its heart reaches, by face. In
     * the lair's own blocks (relative to its mouth): the painter adds where the lair lies. Its seed is the shape's.
     */
    public static VeinMesh build(LairShape shape, long seed) {
        VeinMesh mesh = new VeinMesh();
        PathMap.Cells air = shape::air;
        int[] at = shape.heartAt;
        PathMap heart = PathMap.walk(air, shape.min[0] - 1, shape.min[1] - 1, shape.min[2] - 1, shape.max[0] + 1,
                shape.max[1] + 1, shape.max[2] + 1, at[0], at[1], at[2]);
        List<PathMap> maps = List.of(heart);
        for (long cell : shape.air.keySet()) {
            int[] c = LairShape.cell(cell);
            if (Double.isNaN(heart.at(c[0] + 0.5, c[1] + 0.5, c[2] + 0.5))) {
                continue; // no way from the heart comes here
            }
            for (int k = 0; k < 6; k++) {
                int x = c[0] + VeinWeb.DX[k], y = c[1] + VeinWeb.DY[k], z = c[2] + VeinWeb.DZ[k];
                if (shape.air(x, y, z)) {
                    continue;
                }
                // Half the hollow's thickening round the heart: the heart's whole cave lies within it.
                VeinWeb.Face web = VeinWeb.face(air, VeinWeb.key(x, y, z, k ^ 1), maps, 0.5);
                if (web.texels.length == 0) {
                    continue;
                }
                web.ways = VeinWeb.ways(air, maps, c[0], c[1], c[2]);
                mesh.cells.computeIfAbsent(LairShape.key(x >> 4, y >> 4, z >> 4), key -> new ArrayList<>())
                        .add(new Face(x, y, z, k ^ 1, web));
                mesh.faces++;
                mesh.texels += web.texels.length;
            }
        }
        return mesh;
    }
}
