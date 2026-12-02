package tremor.client.lair;
import tremor.core.lair.LairShape;
import tremor.core.lair.LairWeb;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tremor.core.path.PathMap;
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
        /** How strong a beat's light is at each texel ({@link VeinWeb#strength} of its arc), worked out once. */
        public final double[] strengths;
        public final float least, most;
        /** The same at rest as few rectangles, {u0, v0, u1, v1} each: the strands' bright texels and their dark ones. */
        public final int[] middle, rim;
        /** The painter's: the light on it, the frame it was last looked at, whether its block is there and open. */
        public int light, looked = -100000;
        public boolean shown;
        /**
         * The painter's too: which of its edges lead onto no web where the rock goes on (bits: the low and the high u,
         * the low and the high v; the lair meets a natural cave or a structure there, or that face is gone), and its
         * rectangles at rest with the strands thinned out toward them.
         */
        public int cut;
        public int[] restMiddle, restRim;
        /**
         * The painter's too, once its lair is won (the owner, 2026-11-26: the web stays round a won lair's mouth for
         * good): how far along the ways from the heart the web has dried back to (blocks; infinite: not at all), and
         * how many of its texels that has taken.
         */
        public float dry = Float.POSITIVE_INFINITY;
        public int dried;
        /**
         * The painter's too: how much of it the shears have taken off, 0 (none) to 1 (all of it), its texels going by
         * their own numbers (the owner, 2026-11-26: the vine of a won lair gathered off its walls; {@code VineScrape}).
         */
        public float scraped;
        /** How far its air lies from the mouth by the lair's ways (blocks; NaN: no way): the way out runs down it. */
        public float out = Float.NaN;
        /**
         * The painter's too, while it stirs ({@link VineStir}): texels laid besides its own (packed as they are), and
         * which of its own are not drawn meanwhile (their indices).
         */
        int[] extra = NONE, hidden = NONE;
        /**
         * For each of {@link #extra}, its own texel nearest it: a beat's light runs over it as over that one (the owner,
         * 2026-11-27: the grown texels lit too, if cheap); found once a stir's frame, never a beat's.
         */
        int[] extraOf = NONE;

        Face(int x, int y, int z, int side, VeinWeb.Face web) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            texels = web.texels;
            arcs = new float[texels.length];
            strengths = new double[texels.length];
            float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
            for (int i = 0; i < texels.length; i++) {
                arcs[i] = (float) VeinWeb.way(web, 0, texels[i]);
                strengths[i] = VeinWeb.strength(arcs[i]);
                lo = Math.min(lo, arcs[i]);
                hi = Math.max(hi, arcs[i]);
            }
            least = lo;
            most = hi;
            middle = rects(texels, true, null);
            rim = rects(texels, false, null);
            restMiddle = middle;
            restRim = rim;
        }

        /** Its strands thinned out toward the edges in {@code cut} (none: as they are). */
        public void cut(int cut) {
            this.cut = cut;
            rest();
        }

        /** Its web dried back to {@code dry} ({@link #dried(float)}). */
        public void dry(float dry) {
            this.dry = dry;
            dried = dried(dry);
            rest();
        }

        /** Its web taken off by the shears as far as {@code share} ({@link #scraped}). */
        public void scrape(float share) {
            scraped = share;
            rest();
        }

        /** It stirs: {@code extra} texels laid besides its own, its own {@code hidden} not drawn (none: still again). */
        void stir(int[] extra, int[] hidden) {
            this.extra = extra;
            this.hidden = hidden;
            extraOf = extra.length == 0 ? NONE : new int[extra.length];
            for (int k = 0; k < extra.length; k++) {
                int best = Integer.MAX_VALUE;
                for (int i = 0; i < texels.length; i++) {
                    int du = VeinWeb.u(texels[i]) - VeinWeb.u(extra[k]), dv = VeinWeb.v(texels[i]) - VeinWeb.v(extra[k]);
                    if (du * du + dv * dv < best) {
                        best = du * du + dv * dv;
                        extraOf[k] = i;
                    }
                }
            }
            rest();
        }

        private void rest() {
            boolean whole = cut == 0 && dried == 0 && scraped == 0 && extra.length == 0 && hidden.length == 0;
            restMiddle = whole ? middle : rects(texels, true, this);
            restRim = whole ? rim : rects(texels, false, this);
        }

        /** How many of its texels are gone with the web dried back to {@code dry} (as many: the same ones). */
        public int dried(float dry) {
            int n = 0;
            for (int i = 0; i < texels.length; i++) {
                n += gone(i, dry) ? 1 : 0;
            }
            return n;
        }

        /**
         * Whether its texel {@code i} has dried away with the web dried back to {@code dry}: within {@link #DRYING}
         * blocks of way past it fewer the farther, the dark ones first (as at a cut edge), so each strand thins and
         * breaks up from its far end in, never cut off square.
         */
        private boolean gone(int i, float dry) {
            return VeinWeb.n(texels[i]) <= (arcs[i] - dry) / DRYING; // never while dry is infinite
        }

        /** Whether its texel {@code i} is drawn: not dried away, nor thinned out at a cut edge ({@link #kept}). */
        public boolean shows(int i) {
            for (int h : hidden) {
                if (h == i) {
                    return false;
                }
            }
            return !gone(i, dry) && kept(texels[i]) && VeinWeb.n(texels[i]) >= scraped;
        }

        /**
         * Whether texel {@code t} is kept, its edges cut as they are: within {@link #TAPER} texels of a cut edge fewer
         * the nearer it, the dark ones going first, so a strand thins out to nothing at the edge and never ends square.
         */
        public boolean kept(int t) {
            if (cut == 0) {
                return true;
            }
            int u = VeinWeb.u(t), v = VeinWeb.v(t), d = TAPER;
            d = (cut & 1) != 0 ? Math.min(d, u) : d;
            d = (cut & 2) != 0 ? Math.min(d, 15 - u) : d;
            d = (cut & 4) != 0 ? Math.min(d, v) : d;
            d = (cut & 8) != 0 ? Math.min(d, 15 - v) : d;
            return 1 - VeinWeb.n(t) < (d + 0.5) / TAPER; // a texel's own chance, the bright ones the highest
        }
    }

    private static final int[] NONE = {};
    /** A strand that leads onto no web thins out over this many texels. */
    static final int TAPER = 4;
    /** A won lair's web dries away over this many blocks of way behind its drying's front ({@link Face#dry}). */
    static final float DRYING = LairWeb.DRYING;

    /** The faces by the 16-block cell of the lair they are in ({@link LairShape#key} of the cell), and by their key. */
    public final Map<Long, List<Face>> cells = new HashMap<>();
    private final Map<Long, Face> byKey = new HashMap<>();
    public int faces, texels;
    /** How far along the ways from the heart its farthest texel lies (blocks): a won lair's web dries back from there. */
    public float far;
    /** The ways from the mouth through the lair's air ({@link Face#out}): where a player stands on the way out. */
    public PathMap mouth;

    private VeinMesh() {
    }

    /** Whether a texel at rest is one of a strand's bright ones (the two brighter of the web's four shades). */
    public static boolean bright(int texel) {
        return VeinWeb.shade(texel) >= 2;
    }

    /** The face of the block at (x, y, z) looking along {@code side} with the web on it, or null (lair's blocks). */
    public Face at(int x, int y, int z, int side) {
        return byKey.get(VeinWeb.key(x, y, z, side));
    }

    private static int[] rects(int[] texels, boolean bright, Face cut) {
        int[] rows = new int[16], out = new int[4 * 256];
        for (int i = 0; i < texels.length; i++) {
            int t = texels[i];
            if (bright(t) == bright && (cut == null || cut.shows(i))) {
                rows[VeinWeb.v(t)] |= 1 << VeinWeb.u(t);
            }
        }
        for (int t : cut == null ? NONE : cut.extra) {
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
        for (int i = shape.route.size() - 1; i >= 0 && mesh.mouth == null; i--) { // the way's last point in the air
            double[] p = shape.route.get(i);
            int x = (int) Math.round(p[0]), y = (int) Math.round(p[1]), z = (int) Math.round(p[2]);
            if (shape.air(x, y, z)) {
                mesh.mouth = PathMap.walk(air, shape.min[0] - 1, shape.min[1] - 1, shape.min[2] - 1, shape.max[0] + 1,
                        shape.max[1] + 1, shape.max[2] + 1, x, y, z);
            }
        }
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
                // Half the hollow's thickening round the heart: the heart's whole cave lies within it. Its floors, flat
                // and open with hardly a crease, thickened more (LairWeb.floor); the server lays the floor under a
                // player's feet by the same (LairWeb).
                boolean top = (k ^ 1) == 1;
                VeinWeb.Face web = VeinWeb.face(air, VeinWeb.key(x, y, z, k ^ 1), maps,
                        top ? LairWeb.floorShare() : LairWeb.SHARE, top ? LairWeb.floorLeast() : LairWeb.wallLeast);
                if (web.texels.length == 0) {
                    continue;
                }
                web.ways = VeinWeb.ways(air, maps, c[0], c[1], c[2]);
                Face face = new Face(x, y, z, k ^ 1, web);
                face.out = mesh.mouth == null ? Float.NaN : (float) mesh.mouth.at(c[0] + 0.5, c[1] + 0.5, c[2] + 0.5);
                mesh.cells.computeIfAbsent(LairShape.key(x >> 4, y >> 4, z >> 4), key -> new ArrayList<>()).add(face);
                mesh.byKey.put(VeinWeb.key(x, y, z, k ^ 1), face);
                mesh.faces++;
                mesh.texels += web.texels.length;
                mesh.far = Math.max(mesh.far, face.most);
            }
        }
        return mesh;
    }
}
