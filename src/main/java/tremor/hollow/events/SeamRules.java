package tremor.hollow.events;

import java.util.List;

import tremor.hollow.cut.Membrane;

/**
 * Where a seam across the way may lie and what time it gives (event 7b, {@link EventKind#SEAM_ACROSS}; the owner,
 * 2026-12-06: «может дать возможность шов рвать чем угодно просто очень слабо, потому что механика шва одна из
 * крутейших, а она редкая так-то, тогда швом можно было бы путь перекрывать»). It shuts the way the player must go, so
 * it lies only where the way's section is a tunnel no wider than {@value #MOST_WIDE} and no higher than
 * {@value #MOST_HIGH} (the membrane fills it all), and where the way past it can be walked for {@value #PAST} steps
 * (his first seam led where «сразу начинался спуск вниз и игрок в один блок бы не пролез»). Anything tears it, a fist
 * too; its seconds are a fist's. Plain Java.
 */
final class SeamRules {
    /** The widest and highest section a seam across the way fills (blocks); under 2 high nobody walks the way. */
    static final int MOST_WIDE = 3, MOST_HIGH = 4, LEAST_HIGH = 2;
    /** How many steps past it (and the one before it, where it is cut from) must be walkable. */
    static final int PAST = 4;
    /**
     * The seconds it gives: to come up to it and go through ({@value #BY}), and a fist's full blows across it at one
     * in {@value #FIST_BLOW} s (a fist's swing comes back in a quarter, a hand at the strip's end is slower).
     */
    static final double BY = 2, FIST_BLOW = 0.5;

    private SeamRules() {
    }

    /** A fist's full blows across a membrane {@code wide} blocks wide (MembraneTest: 7, 13, 20 for 1, 2, 3 and more). */
    static int fistBlows(int wide) {
        return wide <= 1 ? 7 : wide == 2 ? 13 : 20;
    }

    /** The seconds a seam across the way {@code wide} blocks wide adds to the hollow's clock. */
    static double seconds(int wide) {
        return BY + FIST_BLOW * fistBlows(wide);
    }

    /** How wide and high a section is ({@code {wide, high}}), across a way along z ({@code alongX}: it spans x) or x. */
    static int[] size(List<int[]> section, boolean alongX) {
        int minA = Integer.MAX_VALUE, maxA = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (int[] c : section) {
            int a = alongX ? c[0] : c[2];
            minA = Math.min(minA, a);
            maxA = Math.max(maxA, a);
            minY = Math.min(minY, c[1]);
            maxY = Math.max(maxY, c[1]);
        }
        return new int[]{maxA - minA + 1, maxY - minY + 1};
    }

    /** Whether a section of {@code size} ({@link #size}) is one a seam across the way fills: a tunnel, not a hall. */
    static boolean fits(int[] size) {
        return size[0] <= MOST_WIDE && size[1] >= LEAST_HIGH && size[1] <= MOST_HIGH;
    }

    /**
     * Whether steps {@code from}..{@code to} of the way {@code path} (each the cell the feet are in, {@code {x, y, z}})
     * can be walked: each next to the one before (a block up or down at most), two cells free over each, three where a
     * step beside it is higher (the jump up, the head stepping down); and the way goes on that far (no dead end).
     */
    static boolean passable(List<int[]> path, int from, int to, Membrane.Free free) {
        if (from < 0 || to >= path.size()) {
            return false;
        }
        for (int i = from; i <= to; i++) {
            int[] c = path.get(i);
            int high = 2;
            for (int j = Math.max(0, i - 1); j <= Math.min(path.size() - 1, i + 1); j++) {
                int[] n = path.get(j);
                if (j != i && (Math.abs(n[0] - c[0]) + Math.abs(n[2] - c[2]) > 1 || Math.abs(n[1] - c[1]) > 1)) {
                    return false;
                }
                if (n[1] > c[1]) {
                    high = 3;
                }
            }
            for (int up = 0; up < high; up++) {
                if (!free.at(c[0], c[1] + up, c[2])) {
                    return false;
                }
            }
        }
        return true;
    }
}
