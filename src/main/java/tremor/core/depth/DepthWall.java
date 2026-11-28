package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The wall at the end of the Depth's route: a huge face of rough dark stone across the way, with a hole one block wide
 * through it, lit faintly from within. Built only where the player can see it, a disc as wide as the visibility round
 * the hole (the fog hides the rest), and on out to twice that, where even a shader pack's own water fog, thinner than
 * the game's, hides its rim (seen against the bright surface, the disc's round edge showed from the route), two blocks thick with a face that bulges and sinks in broad lumps and here and
 * there a block standing out; round the hole the wall is whole and deep, the hole a tunnel {@value #TUNNEL} long,
 * closed at its end (what lies beyond is a later act), its light at the far end.
 * <p>
 * In cells round the hole's mouth: {@code a} across the wall (level), {@code b} up, {@code k} into it (the way the
 * player swims); the mouth is {@code (0, 0, 0)}.
 */
public final class DepthWall {
    /** Kinds of cell: three dark stones, the open water of the tunnel's light. */
    public static final int LIGHT = 3;
    public static final int TUNNEL = 4;

    private DepthWall() {
    }

    /**
     * Which way the wall faces, the way into the hole: the level world axis nearest the route's last leg, as
     * {@code {x, z}} (one of them 1 or -1), so its face stands square in the world's blocks.
     */
    public static int[] facing(DepthRoute r) {
        int h = r.hole();
        double dx = r.x(h) - r.x(h - 1), dz = r.z(h) - r.z(h - 1);
        return Math.abs(dx) > Math.abs(dz) ? new int[]{(int) Math.signum(dx), 0} : new int[]{0, (int) Math.signum(dz)};
    }

    /** Every cell of the wall for {@code seed} seen at {@code visibility}: {@code {a, b, k, kind}}. */
    public static List<int[]> cells(long seed, int visibility) {
        Random random = new Random(tremor.core.math.SeedMix.of(seed, 0x3A11L));
        double p1 = random.nextDouble() * 6.3, p2 = random.nextDouble() * 6.3, p3 = random.nextDouble() * 6.3;
        int reach = visibility + 10, far = 2 * visibility + 10;
        List<int[]> out = new ArrayList<>();
        // The disc within sight first, the ring out to twice it after, so the face within sight is as it always was.
        for (int pass = 0; pass < 2; pass++) {
            int to = pass == 0 ? reach : far;
            for (int a = -to; a <= to; a++) {
                for (int b = -to; b <= to; b++) {
                    double d = Math.hypot(a, b);
                    if (d > to || pass == 1 && d <= reach) {
                        continue;
                    }
                    cell(a, b, d, random, p1, p2, p3, out);
                }
            }
        }
        return out;
    }

    /** The cells of the wall's column {@code (a, b)}, {@code d} from the hole, into {@code out}. */
    private static void cell(int a, int b, double d, Random random, double p1, double p2, double p3, List<int[]> out) {
        boolean near = Math.abs(a) <= 2 && Math.abs(b) <= 2;
        int front, back;
        if (near) {
            front = 0;
            back = TUNNEL;
        } else {
            double lump = 1.3 * Math.sin(a / 5.3 + p1) * Math.sin(b / 4.1 + p2) + 0.8 * Math.sin((a + b) / 2.7 + p3)
                    + 0.6 * Math.sin((a - 2 * b) / 7.9 + p1);
            front = (int) Math.round(Math.max(-3, Math.min(1, lump + (random.nextDouble() - 0.5) * 0.8)));
            // Close to the hole the face draws back to it, so the mouth is not hidden in a pit.
            if (d < 6) {
                front = Math.max(front, -1);
            }
            if (random.nextDouble() < 0.02) {
                front -= 1; // a block standing out of the face
            }
            back = front + 1;
        }
        for (int k = front; k <= back; k++) {
            boolean tunnel = a == 0 && b == 0 && k < TUNNEL;
            if (tunnel) {
                if (k == TUNNEL - 1) {
                    out.add(new int[]{a, b, k, LIGHT});
                }
                continue;
            }
            out.add(new int[]{a, b, k, random.nextInt(3)});
        }
    }
}
