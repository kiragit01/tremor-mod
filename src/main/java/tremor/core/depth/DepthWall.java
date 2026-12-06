package tremor.core.depth;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The wall at the end of the Depth's route: a huge face of rough dark stone across the way, with a hole one block wide
 * through it, lit faintly from within. Built only where the player can see it, a disc as wide as the visibility round
 * the hole (the fog hides the rest), and on out to twice that, where even a shader pack's own water fog, thinner than
 * the game's, hides its rim (seen against the bright surface, the disc's round edge showed from the route), two blocks thick with a face that bulges and sinks in broad lumps and here and
 * there a block standing out; round the hole the wall is whole and deep, the hole a tunnel {@value #TUNNEL} long,
 * closed at its end (what lies beyond is a later act), its light at the far end. Its mouth is a broken opening in the
 * wall ({@link #mouth}).
 * <p>
 * In cells round the hole's mouth: {@code a} across the wall (level), {@code b} up, {@code k} into it (the way the
 * player swims); the mouth is {@code (0, 0, 0)}.
 */
public final class DepthWall {
    /** Kinds of cell: three dark stones, the open water of the tunnel's light. */
    public static final int LIGHT = 3;
    public static final int TUNNEL = 4;
    /**
     * Kinds of cell of the broken opening round the hole's mouth ({@link #mouth}), with their data (the cell's fifth
     * number): the wall's stone broken (data 1: cracked tiles of it, else cobbled), a slab of it (data bit 0: the upper
     * half, bit 1: blackstone), a stair of it (bits 0-2 the way its high side faces, bit 3: upside down, bit 4:
     * blackstone), glow lichen and the lair's vine laid on faces (bits 0-5: the faces, by {@link #WAYS}); all of them
     * in the water (waterlogged). {@link #OPEN}: the wall's stone broken out, water.
     */
    public static final int COBBLE = 4, SLAB = 5, STAIR = 6, LICHEN = 7, VINE = 8, OPEN = -1;
    /** The ways in the cells round the mouth, by number: -a, +a, -b, +b, -k (out of the wall), +k (into it). */
    public static final int[][] WAYS = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};
    /**
     * How far across ({@code a}) from the mouth the line's last lantern is fixed on the face (the client's
     * {@code DepthRenderer}), at the hole's height: the stone there stays whole, nothing stands out before it.
     */
    public static final int LANTERN = 2;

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
        Map<Long, int[]> mouth = mouth(seed);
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
                    cell(a, b, d, random, p1, p2, p3, mouth, out);
                }
            }
        }
        return out;
    }

    /** The cells of the wall's column {@code (a, b)}, {@code d} from the hole, into {@code out}: {@code {a, b, k, kind, data}}. */
    private static void cell(int a, int b, double d, Random random, double p1, double p2, double p3,
                             Map<Long, int[]> mouth, List<int[]> out) {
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
        if (near) {
            int[] before = mouth.get(DepthTunnels.key(a, b, -1)); // broken stone standing out of the face, lichen on it
            if (before != null) {
                out.add(new int[]{a, b, -1, before[0], before[1]});
            }
        }
        for (int k = front; k <= back; k++) {
            boolean tunnel = a == 0 && b == 0 && k < TUNNEL;
            if (tunnel) {
                if (k == TUNNEL - 1) {
                    out.add(new int[]{a, b, k, LIGHT, 0});
                }
                continue;
            }
            int stone = random.nextInt(3); // drawn as ever, so the rest of the wall is as it was
            int[] broken = near ? mouth.get(DepthTunnels.key(a, b, k)) : null;
            if (broken == null) {
                out.add(new int[]{a, b, k, stone, 0});
            } else if (broken[0] != OPEN) {
                out.add(new int[]{a, b, k, broken[0], broken[1]});
            }
        }
    }

    /**
     * The hole's mouth broken open (the owner, 2026-12-06: «дыру (как минимум вход в неё) сделать чуть больше как
     * разбитые проем в стене оформленный красиво, чтоб любой понимал что происходит», and «можно стелизовать его
     * лозой/лешайником/ступеньками/полублоками и тд. ну типа разбитый визуал такой»), ragged and its own for every
     * {@code seed} (the creature's work is never neat): at the face an opening three across and two or three up from
     * the hole's floor, a bite or three more out of its rim, never lower than the hole (its bottom is the hole's, as it
     * was) and never on the lantern's side past the opening; some cells of its edge a broken slab or stair of the
     * wall's stone instead of water; a cell in narrowing it to the hole, a broken piece or two beside the hole; the
     * stone round it broken, cobbled or cracked; a few broken pieces standing out of the face round it; glow lichen and
     * the lair's vine on the faces in it and round it. Cells by {@link DepthTunnels#key}: {@code {kind, data}}.
     */
    public static Map<Long, int[]> mouth(long seed) {
        Random r = new Random(tremor.core.math.SeedMix.of(seed, 0x40C7L));
        Map<Long, int[]> out = new HashMap<>();
        boolean[][] open = new boolean[5][5]; // the face's cells, a and b from -2 to 2
        for (int a = -1; a <= 1; a++) {
            open[a + 2][2] = open[a + 2][3] = true;
        }
        List<int[]> bites = new ArrayList<>(List.of(new int[]{-1, 2}, new int[]{0, 2}, new int[]{1, 2},
                new int[]{-2, 0}, new int[]{-2, 1}));
        Collections.shuffle(bites, r);
        for (int n = 1 + r.nextInt(3); n > 0; n--) {
            int[] bite = bites.remove(0);
            open[bite[0] + 2][bite[1] + 2] = true;
        }
        // Its edge: here and there a broken piece of the wall's stone left standing in the opening.
        for (int a = -2; a <= 2; a++) {
            for (int b = 0; b <= 2; b++) {
                if (!open[a + 2][b + 2]) {
                    continue;
                }
                boolean top = !opened(open, a, b + 1), floor = !opened(open, a, b - 1);
                int side = !opened(open, a - 1, b) ? 0 : !opened(open, a + 1, b) ? 1 : -1;
                int[] piece = new int[]{OPEN, 0};
                double p = r.nextDouble();
                if (a == 0 && b == 0) {
                    piece = new int[]{OPEN, 0}; // the hole's own way in stays clear
                } else if (top && p < 0.4) {
                    piece = r.nextBoolean() ? new int[]{SLAB, 1 | stone(r) << 1}
                            : new int[]{STAIR, (side >= 0 ? side : 5) | 8 | stone(r) << 4};
                } else if (floor && p < 0.35) {
                    piece = r.nextBoolean() || side < 0 ? new int[]{SLAB, stone(r) << 1} : new int[]{STAIR, side | stone(r) << 4};
                } else if (side >= 0 && p < 0.55) {
                    piece = new int[]{STAIR, side | (r.nextBoolean() ? 8 : 0) | stone(r) << 4};
                }
                out.put(DepthTunnels.key(a, b, 0), piece);
            }
        }
        // Narrowing to the hole: a broken piece or two beside its first cell past the face.
        int[][] inner = {{-1, 0}, {1, 0}, {0, 1}};
        for (int[] c : inner) {
            if (r.nextDouble() < 0.45) {
                int side = c[0] < 0 ? 0 : c[0] > 0 ? 1 : 5;
                out.put(DepthTunnels.key(c[0], c[1], 1), c[1] > 0
                        ? r.nextBoolean() ? new int[]{SLAB, 1 | stone(r) << 1} : new int[]{STAIR, 5 | 8 | stone(r) << 4}
                        : r.nextBoolean() ? new int[]{SLAB, stone(r) << 1} : new int[]{STAIR, side | stone(r) << 4});
            }
        }
        // The stone round it broken: cobbled, now and then cracked.
        for (int a = -2; a <= 2; a++) {
            for (int b = -2; b <= 2; b++) {
                if (open[a + 2][b + 2] || !besideOpen(open, a, b) || r.nextDouble() >= 0.75) {
                    continue;
                }
                out.put(DepthTunnels.key(a, b, 0), new int[]{COBBLE, r.nextDouble() < 0.25 ? 1 : 0});
            }
        }
        // Broken pieces standing out of the face round it (never before the opening, nor where the lantern hangs).
        List<int[]> rim = new ArrayList<>();
        for (int a = -2; a <= 2; a++) {
            for (int b = -2; b <= 2; b++) {
                if (!open[a + 2][b + 2] && besideOpen(open, a, b) && !(a == LANTERN && Math.abs(b) <= 1)
                        && !(b < 0 && Math.abs(a) <= 1)) { // nothing under the hole that reads as a step to it
                    rim.add(new int[]{a, b});
                }
            }
        }
        Collections.shuffle(rim, r);
        for (int n = 2 + r.nextInt(3); n > 0 && !rim.isEmpty(); n--) {
            int[] c = rim.remove(0);
            double p = r.nextDouble();
            out.put(DepthTunnels.key(c[0], c[1], -1), p < 0.3 ? new int[]{COBBLE, 0}
                    : p < 0.65 ? new int[]{SLAB, (r.nextBoolean() ? 1 : 0) | stone(r) << 1}
                    : new int[]{STAIR, 5 | (r.nextBoolean() ? 8 : 0) | stone(r) << 4});
        }
        // Lichen and the lair's vine: on the stone in the opening, and creeping over the face round it.
        for (int a = -2; a <= 2; a++) {
            for (int b = -2; b <= 3; b++) {
                for (int k = -1; k <= 1; k++) {
                    long key = DepthTunnels.key(a, b, k);
                    int[] here = out.get(key);
                    boolean water = k == -1 ? here == null && Math.abs(b) <= 2 && besideOpen(open, a, b)
                            && !(a == LANTERN && Math.abs(b) <= 1)
                            : here != null && here[0] == OPEN;
                    if (!water || a == 0 && b == 0 || r.nextDouble() >= (k == -1 ? 0.4 : 0.8)) {
                        continue;
                    }
                    int faces = 0;
                    for (int w = 0; w < WAYS.length; w++) {
                        if ((k == -1 ? w == 5 : r.nextDouble() < 0.6) && whole(out, a + WAYS[w][0], b + WAYS[w][1], k + WAYS[w][2])) {
                            faces |= 1 << w;
                        }
                    }
                    if (faces != 0) {
                        // In the opening mostly lichen, its faint light the first thing seen of it in the dark.
                        out.put(key, new int[]{r.nextDouble() < (k == -1 ? 0.5 : 0.75) ? LICHEN : VINE, faces});
                    }
                }
            }
        }
        return out;
    }

    /** The cells of the opening ({@link #mouth}) that are not the wall's whole stone: the tunnels' rock leaves them be. */
    public static java.util.Set<Long> opened(long seed) {
        java.util.Set<Long> out = new java.util.HashSet<>();
        mouth(seed).forEach((key, cell) -> {
            if (cell[0] != COBBLE) {
                out.add(key);
            }
        });
        return out;
    }

    private static int stone(Random r) {
        return r.nextDouble() < 0.3 ? 1 : 0;
    }

    private static boolean opened(boolean[][] open, int a, int b) {
        return a >= -2 && a <= 2 && b >= -2 && b <= 2 && open[a + 2][b + 2];
    }

    /** Whether the face's cell {@code (a, b)} touches the opening, side or corner. */
    private static boolean besideOpen(boolean[][] open, int a, int b) {
        for (int da = -1; da <= 1; da++) {
            for (int db = -1; db <= 1; db++) {
                if (opened(open, a + da, b + db)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether the cell {@code (a, b, k)} near the mouth is whole stone (a face for lichen to lie on): the wall's (5 thick
     * from the face round the hole), cobbled or cracked, not a piece, not open, not the hole.
     */
    private static boolean whole(Map<Long, int[]> mouth, int a, int b, int k) {
        int[] c = mouth.get(DepthTunnels.key(a, b, k));
        if (c != null) {
            return c[0] == COBBLE;
        }
        return k >= 0 && k <= TUNNEL && Math.abs(a) <= 2 && Math.abs(b) <= 2 && !(a == 0 && b == 0 && k < TUNNEL);
    }
}
