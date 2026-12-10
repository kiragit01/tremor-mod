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
        boolean onCarpet = false;
        for (VineTendrils.Face f : strands.faces()) {
            assertFalse(f.y == 100 && (f.x == -2 || f.x >= 1 && f.x <= 3), "on the fence or the carpet's sides: " + f.x);
            if (f.y == 99 && f.side == 1 && f.x >= 1 && f.x <= 3 && Math.abs(f.z) <= 3) {
                assertTrue(f.raise == 1 / 16f, "lifted onto the carpet");
                onCarpet = true;
            } else if (f.side == 1) {
                assertTrue(f.raise == 0, "the bare floor not lifted");
            }
        }
        assertTrue(onCarpet, "some strands over the carpet");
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
