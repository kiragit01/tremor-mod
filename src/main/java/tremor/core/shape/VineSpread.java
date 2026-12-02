package tremor.core.shape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import tremor.core.path.PathMap;

/**
 * How a carpet of the lair's vine set down anywhere grows its web out past its own block (the owner, 2026-11-25: «будет
 * вот красивое разростание визуальное, типа вот будет выходить за рамки своей сетки и адаптироваться к окружению»):
 * along the open cells from its own, so round corners, up and down steps and over edges, never through a wall, out to
 * {@code reach} blocks of way; on every face of rock round each such cell, but those a carpet lies on and those nearer
 * another carpet; thinner the farther ({@link #thick}), thinning out to nothing over the last {@link #FADE} blocks; and
 * in time, a block of way every {@code SPREAD} ticks, each texel near the front by its own number ({@link #grown}).
 * Plain Java ({@code tremor.client.lair.VineCarpets} draws it).
 */
public final class VineSpread {
    /** The web's strands thinning out to nothing over this many blocks of way short of the reach. */
    public static final double FADE = 1.5;
    /** Each texel comes within this many blocks of way behind the growing front, by its own number. */
    public static final double RAGGED = 1.5;

    /** A face the web grows onto: its block, the side looking into the open cell, how far that cell is, its texels. */
    public record Face(int x, int y, int z, int side, double way, int[] texels) {
    }

    /** Whether a carpet lies on face {@code side} (Direction ordinal) of the cell at {@code x, y, z}. */
    public interface Laid {
        boolean on(int x, int y, int z, int side);
    }

    private VineSpread() {
    }

    /**
     * The faces the web of the carpet in the open cell {@code x, y, z} grows onto within {@code reach}: their texels as
     * thick as {@code own} by it ({@link #thick}), its strands {@code dense} times as close as a lair's; {@code others}
     * the cells of the carpets near ({x, y, z} each).
     */
    public static List<Face> faces(PathMap.Cells open, Laid laid, int x, int y, int z, int reach, List<int[]> others,
                                   double own, double dense) {
        List<Face> faces = new ArrayList<>();
        PathMap ways = PathMap.walk(open, x - reach, y - reach, z - reach, x + reach, y + reach, z + reach, x, y, z);
        for (int dy = -reach; dy <= reach; dy++) {
            for (int dz = -reach; dz <= reach; dz++) {
                for (int dx = -reach; dx <= reach; dx++) {
                    int cx = x + dx, cy = y + dy, cz = z + dz;
                    double way = ways.at(cx + 0.5, cy + 0.5, cz + 0.5);
                    if (!(way <= reach) || !open.open(cx, cy, cz)
                            || nearer(others, dx * dx + dy * dy + dz * dz, cx, cy, cz, x, y, z)) {
                        continue;
                    }
                    for (int k = 0; k < 6; k++) {
                        int nx = cx + WebTexels.DX[k], ny = cy + WebTexels.DY[k], nz = cz + WebTexels.DZ[k];
                        if (open.open(nx, ny, nz) || laid.on(cx, cy, cz, k)) {
                            continue; // no face at all, or a carpet's own
                        }
                        int[] texels = WebTexels.texels(open, nx, ny, nz, k ^ 1, thick(own, way, reach), dense);
                        int kept = 0;
                        for (int t : texels) {
                            if (WebTexels.n(t) >= (way + WebTexels.lag(t) - (reach - FADE)) / FADE) {
                                texels[kept++] = t; // fewer toward its reach, none past it
                            }
                        }
                        if (kept > 0) {
                            faces.add(new Face(nx, ny, nz, k ^ 1, way, Arrays.copyOf(texels, kept)));
                        }
                    }
                }
            }
        }
        return faces;
    }

    /** How thick the web lies {@code way} blocks of way out from a carpet's cell: {@code own} by it, less and less on. */
    public static double thick(double own, double way, int reach) {
        return own * Math.pow(1 - way / (reach + 1), 2);
    }

    /** Whether texel {@code t} of a face {@code way} blocks out has grown in with the web's front {@code front} out. */
    public static boolean grown(int t, double way, double front) {
        return way + WebTexels.lag(t) < front + RAGGED * (WebTexels.n(t) - 1);
    }

    /** Whether one of {@code others} is nearer the cell (straight; a tie: the lower) than {@code x, y, z} is. */
    private static boolean nearer(List<int[]> others, int own, int cx, int cy, int cz, int x, int y, int z) {
        for (int[] p : others) {
            int dx = cx - p[0], dy = cy - p[1], dz = cz - p[2], d = dx * dx + dy * dy + dz * dz;
            if (d < own || d == own && (p[1] != y ? p[1] < y : p[0] != x ? p[0] < x : p[2] < z)) {
                return true;
            }
        }
        return false;
    }
}
