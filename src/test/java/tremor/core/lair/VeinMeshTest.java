package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class VeinMeshTest {
    @Test
    void theVeinsRunUnbrokenFromTheHeartOverFloorsStepsWallsAndDomes() {
        for (long seed = 1; seed <= 12; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            VeinMesh mesh = VeinMesh.build(shape, seed);
            int roots = (int) shape.veins.stream().filter(v -> v.parent < 0).count();
            int[] pieces = pieces(mesh);
            // Everything that grows out of the trunk is one piece with it: the way through every cave to every sleeper.
            assertTrue(pieces[0] > mesh.texels / 2, "seed " + seed + ": the trunk and its branches one piece");
            int whole = 0, crumbs = 0;
            for (int size : pieces) {
                whole += size >= 300 ? 1 : 0;
                crumbs += size < 300 ? size : 0;
            }
            // No more pieces than strands that start at the socket; a thread's end may lie apart, hardly anything.
            assertTrue(whole <= roots, "seed " + seed + ": " + whole + " pieces of " + roots + " strands from the socket");
            assertTrue(crumbs <= mesh.texels / 50, "seed " + seed + ": " + crumbs + " texels apart");
        }
    }

    @Test
    void everyTexelLiesOnAFaceOfTheLairAndOnceOnly() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        VeinMesh mesh = VeinMesh.build(shape, 21);
        int texels = 0, steps = 0, domes = 0;
        for (List<VeinMesh.Face> faces : mesh.cells.values()) {
            for (VeinMesh.Face face : faces) {
                assertTrue(!shape.air(face.x, face.y, face.z), "a face of a block, not of air");
                int ox = face.side == 5 ? 1 : face.side == 4 ? -1 : 0, oy = face.side == 1 ? 1 : face.side == 0 ? -1 : 0,
                        oz = face.side == 3 ? 1 : face.side == 2 ? -1 : 0;
                assertTrue(shape.air(face.x + ox, face.y + oy, face.z + oz), "open to the lair's air");
                boolean[] seen = new boolean[256];
                for (int i = 0; i < face.count; i++) {
                    int cell = face.cells[i] & 255;
                    assertTrue(!seen[cell], "a texel once");
                    seen[cell] = true;
                    assertTrue(face.arcs[i] >= face.least && face.arcs[i] <= face.most && face.arcs[i] > 0);
                }
                texels += face.count;
                steps += face.side >= 2 ? 1 : 0;
                domes += face.side == 0 ? 1 : 0;
            }
        }
        assertEquals(mesh.texels, texels);
        assertTrue(steps > 50 && domes > 10, "over steps and walls and up over the dome");
        // The same lair, the same veins.
        assertEquals(mesh.texels, VeinMesh.build(new LairShape(21, 5, 5, 2, 3), 21).texels);
    }

    /** The sizes of the pieces the texels fall into (touching by a side or a corner, round an edge too), largest first. */
    private static int[] pieces(VeinMesh mesh) {
        List<int[]> at = new ArrayList<>(); // each texel's middle on its face's plane, in half texels
        Map<Long, List<Integer>> grid = new HashMap<>();
        for (List<VeinMesh.Face> faces : mesh.cells.values()) {
            for (VeinMesh.Face f : faces) {
                for (int i = 0; i < f.count; i++) {
                    int u = 2 * (f.cells[i] & 15) + 1, v = 2 * (f.cells[i] >> 4 & 15) + 1;
                    int[] p = switch (f.side) {
                        case 0 -> new int[]{32 * f.x + u, 32 * f.y, 32 * f.z + v};
                        case 1 -> new int[]{32 * f.x + u, 32 * f.y + 32, 32 * f.z + v};
                        case 2 -> new int[]{32 * f.x + u, 32 * f.y + v, 32 * f.z};
                        case 3 -> new int[]{32 * f.x + u, 32 * f.y + v, 32 * f.z + 32};
                        case 4 -> new int[]{32 * f.x, 32 * f.y + v, 32 * f.z + u};
                        default -> new int[]{32 * f.x + 32, 32 * f.y + v, 32 * f.z + u};
                    };
                    grid.computeIfAbsent(LairShape.key(p[0] >> 2, p[1] >> 2, p[2] >> 2), k -> new ArrayList<>()).add(at.size());
                    at.add(p);
                }
            }
        }
        boolean[] seen = new boolean[at.size()];
        List<Integer> sizes = new ArrayList<>();
        for (int start = 0; start < at.size(); start++) {
            if (seen[start]) {
                continue;
            }
            int n = 0;
            ArrayDeque<Integer> open = new ArrayDeque<>();
            open.add(start);
            seen[start] = true;
            while (!open.isEmpty()) {
                int[] p = at.get(open.poll());
                n++;
                for (int d = 0; d < 27; d++) {
                    List<Integer> near = grid.get(LairShape.key((p[0] >> 2) + d % 3 - 1, (p[1] >> 2) + d / 3 % 3 - 1,
                            (p[2] >> 2) + d / 9 - 1));
                    if (near == null) {
                        continue;
                    }
                    for (int j : near) {
                        int[] q = at.get(j);
                        if (!seen[j] && (p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1])
                                + (p[2] - q[2]) * (p[2] - q[2]) <= 9) {
                            seen[j] = true;
                            open.add(j);
                        }
                    }
                }
            }
            sizes.add(n);
        }
        sizes.sort((a, b) -> b - a);
        return sizes.stream().mapToInt(Integer::intValue).toArray();
    }
}
