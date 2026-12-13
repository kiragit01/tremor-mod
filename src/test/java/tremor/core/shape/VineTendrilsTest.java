package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;

class VineTendrilsTest {
    /** A floor at y 100 and a wall two high across x = 5 from z -3 to 3; the carpet on the floor at 3 100 0 (4 100 0, by the wall). */
    private static final PathMap.Cells YARD = (x, y, z) -> y >= 100 && !(x == 5 && y <= 101 && Math.abs(z) <= 3);
    private static final int[] FLOOR = {0};

    @Test
    void itsStrandsLieOnRealFacesWithinItsReachUpTheWallAndNeverThroughIt() {
        VineTendrils.Strands strands = VineTendrils.grow(YARD, 4, 100, 0, FLOOR, 4, java.util.List.of());
        boolean wall = false;
        for (VineTendrils.Face f : strands.faces()) {
            assertFalse(YARD.open(f.x, f.y, f.z), "on air: " + f.x + " " + f.y + " " + f.z);
            assertTrue(YARD.open(f.x + WebTexels.DX[f.side], f.y + WebTexels.DY[f.side], f.z + WebTexels.DZ[f.side]),
                    "facing into a block: " + f.x + " " + f.y + " " + f.z + " " + f.side);
            assertFalse(f.x >= 6 && Math.abs(f.z) <= 2, "behind the wall: " + f.x + " " + f.y + " " + f.z);
            wall |= f.x == 5 && f.side == 4;
            for (float a : f.arc) {
                assertTrue(a <= 4 + VineTendrils.STEP, "past its reach: " + a);
            }
        }
        assertTrue(wall, "up the wall beside it");
        for (VineTendrils.Point p : strands.points()) {
            assertTrue(p.arc() <= 4 + VineTendrils.STEP);
        }
    }

    @Test
    void aStrandClimbsTheWallItMeetsAndGoesDownOverAnEdge() {
        VineTendrils.Walker w = VineTendrils.Walker.source(3, 99, 0, 1, 0, 0);
        w.turn(Math.atan2(1, 0) - Math.atan2(w.hx, w.hz)); // heading +x
        for (int i = 0; i < 64; i++) {
            w.move(YARD, VineTendrils.STEP);
        }
        assertTrue(w.bx == 5 && w.by == 100 && w.side == 4 && Math.abs(w.py - 100.5) < 0.05,
                "up the wall: " + w.bx + " " + w.by + " " + w.bz + " " + w.side + " at " + w.px + " " + w.py + " " + w.pz);
        // A block standing alone on the floor at 0 100 10: from its top over its west edge, down its side, onto the floor.
        PathMap.Cells box = (x, y, z) -> y >= 100 && !(x == 0 && y == 100 && z == 10);
        VineTendrils.Walker d = VineTendrils.Walker.source(0, 100, 10, 1, 0, 0);
        d.turn(Math.atan2(-1, 0) - Math.atan2(d.hx, d.hz)); // heading -x
        for (int i = 0; i < 64; i++) {
            d.move(box, VineTendrils.STEP);
        }
        assertTrue(d.bx == -1 && d.by == 99 && d.side == 1 && Math.abs(d.px + 0.5) < 0.05,
                "down its side onto the floor: " + d.bx + " " + d.by + " " + d.bz + " " + d.side + " at " + d.px);
    }

    @Test
    void thinAsTheLairsVineManyAndNoKnotAtTheSource() {
        VineTendrils.Strands strands = VineTendrils.grow(YARD, 3, 100, 0, FLOOR, 4, java.util.List.of());
        java.util.Set<Integer> roots = new java.util.HashSet<>(), nearRoots = new java.util.HashSet<>();
        java.util.Set<Integer> farRoots = new java.util.HashSet<>();
        int near = 0, far = 0, own = 0;
        for (VineTendrils.Face f : strands.faces()) {
            for (int i = 0; i < f.arc.length; i++) {
                roots.add((int) f.root[i]);
                own += f.x == 3 && f.y == 99 && f.z == 0 && f.side == 1 ? 1 : 0;
                if (f.base[i] != f.arc[i]) {
                    continue; // a branch's
                }
                if (f.arc[i] >= 0.5 && f.arc[i] < 1) {
                    near++;
                    nearRoots.add((int) f.root[i]);
                } else if (f.arc[i] >= 2.5 && f.arc[i] < 3) {
                    far++;
                    farRoots.add((int) f.root[i]);
                }
            }
        }
        assertTrue(roots.size() >= 8, "many strands: " + roots.size());
        double nearWidth = near / (double) nearRoots.size() / 8, farWidth = far / (double) farRoots.size() / 8;
        assertTrue(nearWidth < 3, "thin: " + nearWidth + " texels across by the source");
        assertTrue(far > 0 && nearWidth > 1.1 * farWidth, "thinning out: " + nearWidth + " by the source, " + farWidth + " out");
        // Its middle filled with thin strands meeting (the owner, 2026-12-10: «да»), not bare, and not a mass: round
        // the middle, gaps between them (2026-12-01: «не было такое очень плотное в цетре»).
        double[] source = VineTendrils.source(3, 100, 0, FLOOR);
        boolean[] inked = new boolean[256];
        for (VineTendrils.Face f : strands.faces()) {
            if (f.x == 3 && f.y == 99 && f.z == 0 && f.side == 1) {
                for (int t : f.texels) {
                    inked[16 * WebTexels.v(t) + WebTexels.u(t)] = true;
                }
            }
        }
        int middle = 0, ring = 0, ringInked = 0;
        for (int i = 0; i < 256; i++) {
            // On a floor's face u runs along z, v along x.
            double du = i % 16 + 0.5 - 16 * source[2], dv = i / 16 + 0.5 - 16 * (source[0] - 3);
            double d = Math.sqrt(du * du + dv * dv);
            middle += d <= 1.5 && inked[i] ? 1 : 0;
            if (d >= 3 && d <= 6) {
                ring++;
                ringInked += inked[i] ? 1 : 0;
            }
        }
        assertTrue(middle > 0, "its middle filled, not a bare patch");
        assertTrue(ringInked < 0.9 * ring, "no mass round its middle: " + ringInked + " of " + ring + " texels");
        assertTrue(own < 0.7 * 256, "no mass on its own face: " + own + " texels of 256");
    }

    @Test
    void reachNoughtKeepsItOnItsOwnFace() {
        VineTendrils.Strands strands = VineTendrils.grow(YARD, 3, 100, 0, FLOOR, 0, java.util.List.of());
        assertFalse(strands.faces().isEmpty());
        for (VineTendrils.Face f : strands.faces()) {
            assertTrue(f.x == 3 && f.y == 99 && f.z == 0 && f.side == 1, "off its own face: " + f.x + " " + f.y + " " + f.z);
        }
    }

    @Test
    void carpetsNearEachOtherBraidSideBySideNotEachWithEvery() {
        java.util.List<double[]> sources = java.util.List.of(new double[]{0.5, 100, 0.5}, new double[]{2.5, 100, 0.5},
                new double[]{4.5, 100, 1.5}, new double[]{6.5, 100, 0.5}, new double[]{3.5, 100, 2}, new double[]{20, 100, 0});
        java.util.List<int[]> braids = VineTendrils.braids(sources, 4);
        assertTrue(braids.size() == 4, "the four in a row and the one beside them, tied once each: " + braids.size());
        for (int[] b : braids) {
            assertTrue(b[0] < b[1] && b[1] != 5, "the one far off braids with none");
        }
        assertTrue(VineTendrils.braids(sources, 0).isEmpty(), "reach 0: none");
    }

    @Test
    void aBraidGoesOverTheFacesToTheOtherCarpetUpTheWall() {
        double[] wall = VineTendrils.source(4, 101, 0, new int[]{5}); // on the wall's west face, a block up
        VineTendrils.Strands strands = VineTendrils.grow(YARD, 2, 100, 0, FLOOR, 1, java.util.List.of(wall));
        boolean there = false;
        for (VineTendrils.Point p : strands.points()) {
            double dx = p.x() - wall[0], dy = p.y() - wall[1], dz = p.z() - wall[2];
            there |= dx * dx + dy * dy + dz * dz < 0.3 * 0.3;
        }
        assertTrue(there, "it reaches the carpet on the wall (its strands a block long could not)");
        for (VineTendrils.Face f : strands.faces()) {
            assertFalse(YARD.open(f.x, f.y, f.z), "on air: " + f.x + " " + f.y + " " + f.z);
        }
    }

    @Test
    void itsStrandsLieOnACarpetsTopNotUnderItAndNoneOnAFencesSidesInTheAir() {
        // The floor at y 100 (rock below); white carpet over x 1..3 (full only below, 1/16 high); a fence post at x -2
        // (not open, no side full); the vine on the floor at 0 100 0.
        PathMap.Cells yard = new PathMap.Cells() {
            @Override
            public boolean open(int x, int y, int z) {
                return y >= 100 && !(y == 100 && (x >= 1 && x <= 3 || x == -2) && Math.abs(z) <= 3);
            }

            @Override
            public int shape(int x, int y, int z) {
                return y == 100 && x >= 1 && x <= 3 && Math.abs(z) <= 3 ? 1 | 1 << PathMap.LOW
                        : y == 100 && x == -2 && Math.abs(z) <= 3 ? 0 : open(x, y, z) ? 0 : PathMap.FULL;
            }
        };
        VineTendrils.Strands strands = VineTendrils.grow(yard, 0, 100, 0, FLOOR, 4, java.util.List.of());
        boolean onCarpet = false, carpetSide = false;
        for (VineTendrils.Face f : strands.faces()) {
            boolean carpet = f.y == 100 && f.x >= 1 && f.x <= 3 && Math.abs(f.z) <= 3;
            assertFalse(f.y == 100 && f.x == -2, "on the fence: " + f.x);
            assertFalse(f.y == 99 && f.side == 1 && f.x >= 1 && f.x <= 3 && Math.abs(f.z) <= 3, "under the carpet");
            if (carpet && f.side == 1) {
                assertTrue(f.inset == 15 / 16f, "on the carpet's top: " + f.inset);
                onCarpet = true;
            } else if (carpet) {
                for (int t : f.texels) {
                    assertTrue(WebTexels.v(t) == 0, "up the carpet's side no higher than it is: " + WebTexels.v(t));
                }
                carpetSide = true;
            } else if (f.side == 1) {
                assertTrue(f.inset == 0, "the bare floor not lifted");
            }
        }
        assertTrue(onCarpet && carpetSide, "some strands over the carpet (" + onCarpet + "), up its side (" + carpetSide + ")");
    }

    /** A stair's shape for {@link PathMap.Cells#shape}: full on these sides, its step's quarters (x + 2 z), upside down. */
    private static int stair(int sides, int quarters, boolean top) {
        return sides | quarters << PathMap.STAIR | (top ? PathMap.HANG : 8 << PathMap.LOW);
    }

    /**
     * A grass floor at y 99 and on it at y 100, two apart along x: a bottom slab, snow of 2 and of 14, a pressure plate
     * with its rim, bottom stairs facing north, east, an inner and an outer corner, upside-down stairs facing south and
     * an outer corner, a top slab.
     */
    private static final PathMap.Cells LOWS = new PathMap.Cells() {
        @Override
        public boolean open(int x, int y, int z) {
            return (shape(x, y, z) & PathMap.FULL) != PathMap.FULL;
        }

        @Override
        public int shape(int x, int y, int z) {
            if (y < 100) {
                return PathMap.FULL;
            }
            if (y > 100 || z != 0) {
                return 0;
            }
            return switch (x) {
                case 0 -> 1 | 8 << PathMap.LOW;
                case 2 -> 1 | 2 << PathMap.LOW;
                case 4 -> 1 | 14 << PathMap.LOW;
                case 6 -> 1 << PathMap.LOW | PathMap.RIM;
                case 8 -> stair(1 | 1 << 2, 0b0011, false);          // facing north: its step on the north half
                case 10 -> stair(1 | 1 << 5, 0b1010, false);         // facing east
                case 12 -> stair(1, 0b0111, false);                  // an inner corner: three quarters
                case 14 -> stair(1, 0b0001, false);                  // an outer corner: one quarter
                case 16 -> stair(2 | 1 << 3, 0b1100, true);          // upside down facing south
                case 18 -> stair(2, 0b1000, true);                   // upside down, an outer corner
                case 20 -> 2 | PathMap.HANG;                         // a top slab
                default -> 0;
            };
        }
    };

    @Test
    void overLowBlocksAndStairsNoTexelLiesOffAFace() {
        int faces = 0, inside = 0;
        for (int x = -1; x <= 21; x += 2) {
            for (int z = -1; z <= 1; z += 2) {
                VineTendrils.Strands strands = VineTendrils.grow(LOWS, x, 100, z, FLOOR, 4, java.util.List.of());
                for (VineTendrils.Face f : strands.faces()) {
                    int depth = Math.round(16 * f.inset), behind = LOWS.shape(f.x, f.y, f.z);
                    int front = depth != 0 ? behind
                            : LOWS.shape(f.x + WebTexels.DX[f.side], f.y + WebTexels.DY[f.side], f.z + WebTexels.DZ[f.side]);
                    for (int t : f.texels) {
                        assertTrue(VineTendrils.on(behind, front, f.side, depth, WebTexels.u(t), WebTexels.v(t)),
                                "off a face: " + f.x + " " + f.y + " " + f.z + " side " + f.side + " depth " + depth
                                        + " texel " + WebTexels.u(t) + " " + WebTexels.v(t));
                    }
                    faces++;
                    inside += depth > 0 ? 1 : 0;
                }
            }
        }
        assertTrue(faces > 100 && inside > 10, faces + " faces, " + inside + " within their blocks");
    }

    @Test
    void aStrandGoesUpAStairsLowerStepItsRiserAndItsUpperStep() {
        // From the floor south of the stair facing north at 8 100 0, heading north (-z).
        VineTendrils.Walker w = VineTendrils.Walker.source(8, 99, 2, 1, 0, 0);
        w.turn(Math.atan2(0, -1) - Math.atan2(w.hx, w.hz));
        java.util.List<String> way = new java.util.ArrayList<>();
        for (int i = 0; i < 160 && !w.dead; i++) {
            w.move(LOWS, VineTendrils.STEP);
            String at = w.bx + " " + w.by + " " + w.bz + " " + w.side + " " + w.inset();
            if (way.isEmpty() || !way.get(way.size() - 1).equals(at)) {
                way.add(at);
            }
        }
        int front = way.indexOf("8 100 0 3 0"), lower = way.indexOf("8 100 0 1 8"), riser = way.indexOf("8 100 0 3 8");
        int upper = way.indexOf("8 100 0 1 0");
        assertTrue(front >= 0 && front < lower && lower < riser && riser < upper,
                "its front, its lower step, its riser, its upper step in turn: " + way);
    }

    @Test
    void upALowBlocksSideNoHigherThanItIs() {
        for (int x = -1; x <= 7; x += 2) {
            for (VineTendrils.Face f : VineTendrils.grow(LOWS, x, 100, -1, FLOOR, 4, java.util.List.of()).faces()) {
                int h = LOWS.shape(f.x, f.y, f.z) >> PathMap.LOW & 15;
                if (f.y == 100 && f.side >= 2 && h > 0 && (LOWS.shape(f.x, f.y, f.z) >> PathMap.STAIR & 15) == 0) {
                    for (int t : f.texels) {
                        assertTrue(WebTexels.v(t) < h, "on " + f.x + "'s side " + WebTexels.v(t) + " up, it is " + h);
                    }
                }
            }
        }
    }

    /** Fence posts at 0 100 0 and 1 100 0, a door's two halves at 5 100 0 and 5 101 0: air to the carpet's strands. */
    private static final PathMap.Cells THINS = new PathMap.Cells() {
        @Override
        public boolean open(int x, int y, int z) {
            return y >= 100;
        }

        @Override
        public int shape(int x, int y, int z) {
            boolean post = y == 100 && z == 0 && (x == 0 || x == 1), door = x == 5 && z == 0 && (y == 100 || y == 101);
            return post || door ? PathMap.THIN : open(x, y, z) ? 0 : PathMap.FULL;
        }
    };

    @Test
    void aStrandOnAPostGoesRoundItsEdgesAsBigAsItsPixelsNotOnToTheNextPost() {
        double[] post = {6 / 16.0, 0, 6 / 16.0, 10 / 16.0, 1, 10 / 16.0};
        // From the post's north side by its east edge, heading east: round onto its east side, the side facing the next.
        java.util.List<VineTendrils.Face> faces = VineTendrils.climb(THINS, 0, 100, 0, 2, 9.5 / 16, 100.5, 6 / 16.0, 1,
                0, 0, 1, 1.5, 0, 0, 7, post);
        boolean east = false;
        for (VineTendrils.Face f : faces) {
            assertTrue(f.x == 0 && f.y == 100 && f.z == 0, "on its own post only: " + f.x + " " + f.y + " " + f.z);
            assertTrue(Math.abs(f.inset - 6 / 16f) < 1e-6 || f.side < 2, "on the post's own side: " + f.inset);
            for (int t : f.texels) {
                int across = f.side < 2 ? WebTexels.v(t) : WebTexels.u(t);
                assertTrue(across >= 6 && across <= 9, "within the post's four pixels: " + across + " on " + f.side);
            }
            east |= f.side == 5;
        }
        assertTrue(east, "round its edge onto its side");
    }

    @Test
    void aStrandOnADoorGoesUpBothItsHalvesAndOverItsThinEdgeOntoItsBack() {
        double[] panel = {0, 0, 13 / 16.0, 1, 1, 1};
        java.util.List<VineTendrils.Face> up = VineTendrils.climb(THINS, 5, 100, 0, 3, 5.5, 100.8, 1, 0, 1, 0, 1, 1.5,
                0, 0, 3, panel);
        assertTrue(up.stream().anyMatch(f -> f.y == 101 && f.side == 3), "on up its upper half");
        java.util.List<VineTendrils.Face> over = VineTendrils.climb(THINS, 5, 100, 0, 3, 5.9, 100.5, 1, 1, 0, 0, 1,
                1.5, 0, 0, 5, panel);
        boolean edge = false, back = false;
        for (VineTendrils.Face f : over) {
            assertTrue(f.x == 5, "on the door only: " + f.x);
            if (f.side == 5) {
                edge = true;
                for (int t : f.texels) {
                    assertTrue(WebTexels.u(t) < 3, "within the edge's three pixels: " + WebTexels.u(t));
                }
            }
            back |= f.side == 2 && Math.abs(f.inset - 13 / 16f) < 1e-6;
        }
        assertTrue(edge && back, "over its thin edge (" + edge + ") onto its back (" + back + ")");
    }
}
