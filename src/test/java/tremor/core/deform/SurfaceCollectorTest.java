package tremor.core.deform;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.junit.jupiter.api.Test;
import tremor.core.VoxelView;
import tremor.core.math.Vec3;
import tremor.core.shape.BumpFrame;
import tremor.core.shape.BumpParams;
import tremor.core.shape.BumpShape;
import tremor.core.surface.NormalField;
import tremor.core.surface.SurfaceNormals;
import tremor.core.testing.ArrayVoxelGrid;

class SurfaceCollectorTest {
    private static final double EPS = 1e-12;
    private static final SurfaceCollector.Options DEFAULT_OPTIONS =
            SurfaceCollector.Options.forParams(BumpParams.defaults());
    private static final Comparator<SurfacePoint> YZX = Comparator.comparingInt(SurfacePoint::y)
            .thenComparingInt(SurfacePoint::z).thenComparingInt(SurfacePoint::x);

    /** Bump on top of the floor voxel (0, 0, 0), moving along +x. */
    private static final BumpFrame FLOOR_BUMP = BumpFrame.of(new Vec3(0.5, 1.0, 0.5), Vec3.UNIT_Y, Vec3.UNIT_X);

    private static void assertVec(Vec3 expected, Vec3 actual) {
        assertEquals(0, expected.distance(actual), EPS, () -> "expected " + expected + " but was " + actual);
    }

    private static boolean containsVoxel(List<SurfacePoint> points, int x, int y, int z) {
        return points.stream().anyMatch(p -> p.x() == x && p.y() == y && p.z() == z);
    }

    private static int discCount(double radius, double offsetAlongNormal) {
        // Voxel centres of one layer at distance offsetAlongNormal from the bump centre's tangent plane.
        int count = 0;
        int r = (int) Math.ceil(radius) + 1;
        for (int u = -r; u <= r; u++) {
            for (int v = -r; v <= r; v++) {
                if (u * u + v * v + offsetAlongNormal * offsetAlongNormal <= radius * radius) {
                    count++;
                }
            }
        }
        return count;
    }

    @Test
    void optionsForParams() {
        SurfaceCollector.Options options = SurfaceCollector.Options.forParams(BumpParams.defaults());
        assertEquals(BumpParams.defaults().influenceRadius(), options.radius());
        assertEquals(BumpShape.BAND, options.normalBand());
        assertEquals(-0.2, options.minNormalDot());
        assertThrows(IllegalArgumentException.class, () -> new SurfaceCollector.Options(-1, 2, 0));
        assertThrows(IllegalArgumentException.class, () -> new SurfaceCollector.Options(Double.NaN, 2, 0));
        assertThrows(IllegalArgumentException.class, () -> new SurfaceCollector.Options(5, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new SurfaceCollector.Options(5, 2, Double.NaN));
    }

    @Test
    void flatFloorCollectsTheTopLayerDisc() {
        ArrayVoxelGrid g = ArrayVoxelGrid.flatFloor(0);
        List<SurfacePoint> points = SurfaceCollector.collect(g, FLOOR_BUMP, DEFAULT_OPTIONS);
        double radius = DEFAULT_OPTIONS.radius();
        // Voxel centres of the top layer are 0.5 below the bump centre; one per integer (x, z) offset.
        assertEquals(discCount(radius, 0.5), points.size());
        for (SurfacePoint p : points) {
            assertEquals(0, p.y(), "only the top layer: " + p);
            assertVec(Vec3.UNIT_Y, p.normal());
            assertTrue(p.center().distance(FLOOR_BUMP.center()) <= radius + EPS);
        }
        assertTrue(containsVoxel(points, 0, 0, 0));
        assertTrue(containsVoxel(points, 12, 0, 0));
        assertFalse(containsVoxel(points, 13, 0, 0));
    }

    @Test
    void caveCeilingAboveAFloorBumpIsNotCollected() {
        // Floor top at y = 0, four blocks of air (y = 1..4), ceiling from y = 5.
        ArrayVoxelGrid g = ArrayVoxelGrid.cave(0, 5);
        List<SurfacePoint> points = SurfaceCollector.collect(g, FLOOR_BUMP, DEFAULT_OPTIONS);
        assertFalse(points.isEmpty());
        for (SurfacePoint p : points) {
            assertEquals(0, p.y(), "only floor voxels: " + p);
            assertVec(Vec3.UNIT_Y, p.normal());
        }
        assertEquals(discCount(DEFAULT_OPTIONS.radius(), 0.5), points.size());
    }

    @Test
    void bandAndNormalFiltersEachExcludeTheCeiling() {
        // Low cave: ceiling centres are exactly 2.5 above the bump centre, i.e. inside the band.
        ArrayVoxelGrid low = ArrayVoxelGrid.cave(0, 3);
        assertTrue(SurfaceCollector.collect(low, FLOOR_BUMP, DEFAULT_OPTIONS).stream().allMatch(p -> p.y() == 0),
                "the normal filter alone removes the ceiling");

        ArrayVoxelGrid high = ArrayVoxelGrid.cave(0, 5);
        SurfaceCollector.Options noNormalFilter = new SurfaceCollector.Options(13, 2.5, -2);
        assertTrue(SurfaceCollector.collect(high, FLOOR_BUMP, noNormalFilter).stream().allMatch(p -> p.y() == 0),
                "the band alone removes the ceiling");

        SurfaceCollector.Options noFilters = new SurfaceCollector.Options(13, 100, -2);
        assertTrue(SurfaceCollector.collect(high, FLOOR_BUMP, noFilters).stream().anyMatch(p -> p.y() == 5),
                "without the filters the ceiling would bulge too");
    }

    @Test
    void wallBumpCollectsWallVoxels() {
        ArrayVoxelGrid g = ArrayVoxelGrid.wallFacingPlusX(0);
        BumpFrame frame = BumpFrame.of(new Vec3(1.0, 3.5, -2.5), Vec3.UNIT_X, new Vec3(0, 1, 0));
        List<SurfacePoint> points = SurfaceCollector.collect(g, frame, DEFAULT_OPTIONS);
        assertEquals(discCount(DEFAULT_OPTIONS.radius(), 0.5), points.size());
        for (SurfacePoint p : points) {
            assertEquals(0, p.x(), "only the wall face: " + p);
            assertVec(Vec3.UNIT_X, p.normal());
        }
    }

    @Test
    void cornerBumpCollectsFloorAndWall() {
        ArrayVoxelGrid g = ArrayVoxelGrid.floorWallCorner(0, 0);
        BumpFrame frame = BumpFrame.of(new Vec3(2.0, 1.0, 0.5), Vec3.UNIT_Y, Vec3.UNIT_X.negate());
        List<SurfacePoint> points = SurfaceCollector.collect(g, frame, DEFAULT_OPTIONS);
        assertTrue(points.stream().anyMatch(p -> p.x() == 0 && p.y() >= 1), "wall voxels near the floor");
        assertTrue(points.stream().anyMatch(p -> p.y() == 0 && p.x() >= 1), "floor voxels");
        for (SurfacePoint p : points) {
            assertEquals(SurfaceNormals.smoothNormal(g, p.x(), p.y(), p.z()), p.normal());
            assertEquals(1, p.normal().length(), EPS);
            assertTrue(Math.abs(p.center().sub(frame.center()).dot(frame.normal())) <= DEFAULT_OPTIONS.normalBand() + EPS,
                    "band: " + p);
            assertTrue(p.normal().dot(frame.normal()) >= -0.2, "normal filter: " + p);
        }
    }

    @Test
    void deterministicAndSorted() {
        ArrayVoxelGrid g = ArrayVoxelGrid.room(-5, 1, -5, 5, 4, 5);
        BumpFrame frame = BumpFrame.of(new Vec3(-5.0, 2.3, 0.2), Vec3.UNIT_X, new Vec3(0, -1, 1));
        List<SurfacePoint> first = SurfaceCollector.collect(g, frame, DEFAULT_OPTIONS);
        List<SurfacePoint> second = SurfaceCollector.collect(g, frame, DEFAULT_OPTIONS);
        assertEquals(first, second);
        assertTrue(first.stream().map(SurfacePoint::y).distinct().count() > 1, "spans several layers");
        List<SurfacePoint> sorted = new ArrayList<>(first);
        sorted.sort(YZX);
        assertEquals(sorted, first);
        assertEquals(first.size(), first.stream().distinct().count(), "no duplicates");
    }

    @Test
    void matchesABruteForceScan() {
        ArrayVoxelGrid g = ArrayVoxelGrid.room(-4, 1, -6, 6, 5, 3);
        BumpFrame frame = BumpFrame.of(new Vec3(1.3, 1.0, -0.4), new Vec3(0.2, 1, -0.1), new Vec3(1, 0, 1));
        SurfaceCollector.Options options = new SurfaceCollector.Options(7.5, 2.0, 0.1);
        List<SurfacePoint> expected = new ArrayList<>();
        for (int y = -12; y <= 12; y++) {
            for (int z = -12; z <= 12; z++) {
                for (int x = -12; x <= 12; x++) {
                    Vec3 d = Vec3.voxelCenter(x, y, z).sub(frame.center());
                    Vec3 n = SurfaceNormals.smoothNormal(g, x, y, z);
                    if (d.length() <= options.radius() && Math.abs(d.dot(frame.normal())) <= options.normalBand()
                            && !n.isNearZero() && n.dot(frame.normal()) >= options.minNormalDot()) {
                        expected.add(new SurfacePoint(x, y, z, n));
                    }
                }
            }
        }
        assertFalse(expected.isEmpty());
        assertEquals(expected, SurfaceCollector.collect(g, frame, options));
    }

    @Test
    void centreBuriedDeepInRockCollectsNothing() {
        ArrayVoxelGrid floor = ArrayVoxelGrid.flatFloor(0);
        BumpFrame deep = BumpFrame.of(new Vec3(0.5, -30, 0.5), Vec3.UNIT_Y, Vec3.UNIT_X);
        assertTrue(SurfaceCollector.collect(floor, deep, DEFAULT_OPTIONS).isEmpty());

        ArrayVoxelGrid solid = new ArrayVoxelGrid(-4, -4, -4, 4, 4, 4, true).fill(-4, -4, -4, 4, 4, 4, true);
        BumpFrame inside = BumpFrame.of(new Vec3(0.5, 0.5, 0.5), Vec3.UNIT_Y, Vec3.UNIT_Z);
        assertTrue(SurfaceCollector.collect(solid, inside, DEFAULT_OPTIONS).isEmpty());
    }

    @Test
    void radiusZeroCollectsAtMostTheVoxelAtTheCentre() {
        ArrayVoxelGrid g = ArrayVoxelGrid.flatFloor(0);
        BumpFrame atVoxelCentre = BumpFrame.of(new Vec3(0.5, 0.5, 0.5), Vec3.UNIT_Y, Vec3.UNIT_X);
        List<SurfacePoint> points = SurfaceCollector.collect(g, atVoxelCentre, new SurfaceCollector.Options(0, 1, 0));
        assertEquals(1, points.size());
        assertTrue(containsVoxel(points, 0, 0, 0));
        assertVec(Vec3.UNIT_Y, points.get(0).normal());
    }

    /**
     * A box walled in on the ground right beside the bump, a roof six thick (the owner: the hill reached into the box
     * before the creature got there): nothing of it rises into the box, its floor or the inner faces of its walls,
     * until a block of its wall is gone; then the floor inside rises through the breach.
     */
    @Test
    void aSealedBoxBesideTheBumpIsLeftStillUntilItsWallIsBreached() {
        ArrayVoxelGrid g = ArrayVoxelGrid.flatFloor(0);
        g.fill(3, 1, -2, 7, 9, 2, true); // walls x 3..7, z -2..2, roof y 4..9
        g.fill(4, 1, -1, 6, 3, 1, false); // inside x 4..6, y 1..3, z -1..1
        BumpFrame frame = BumpFrame.of(new Vec3(1.5, 1.0, 0.5), Vec3.UNIT_Y, Vec3.UNIT_X); // at the west wall
        SurfaceCollector.Options options = new SurfaceCollector.Options(7.5, 2.5, -0.2);
        List<SurfacePoint> sealed = SurfaceCollector.collect(g, frame, options);
        assertTrue(containsVoxel(sealed, 0, 0, 0) && containsVoxel(sealed, 2, 0, -3), "the ground outside rises");
        for (SurfacePoint p : sealed) {
            Vec3 push = SurfaceCollector.pushNormal(g, p.x(), p.y(), p.z(), p.normal());
            int[] a = ThinSwell.axisStep(push == null ? p.normal() : push);
            int wx = p.x() + a[0], wy = p.y() + a[1], wz = p.z() + a[2];
            assertFalse(wx >= 4 && wx <= 6 && wy >= 1 && wy <= 3 && wz >= -1 && wz <= 1, "into the box: " + p);
        }
        g.set(3, 1, 0, false); // the breach at the foot of the west wall
        List<SurfacePoint> breached = SurfaceCollector.collect(g, frame, options);
        assertTrue(containsVoxel(breached, 5, 0, 0) && containsVoxel(breached, 6, 0, 1), "the floor inside rises");
    }

    /** The same box with a closed door in the breach: the floor inside stays still, as the creature stops at it. */
    @Test
    void aClosedDoorInTheWallKeepsTheBoxStill() {
        ArrayVoxelGrid g = ArrayVoxelGrid.flatFloor(0);
        g.fill(3, 1, -2, 7, 9, 2, true);
        g.fill(4, 1, -1, 6, 3, 1, false);
        g.fill(3, 1, 0, 3, 2, 0, false); // the doorway, two high
        VoxelView door = new VoxelView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return g.isSolid(x, y, z);
            }

            @Override
            public float conductivity(int x, int y, int z) {
                return 1;
            }

            @Override
            public boolean isProtected(int x, int y, int z) {
                return false;
            }

            @Override
            public boolean isBarrier(int x, int y, int z, boolean alongX) {
                return alongX && x == 3 && (y == 1 || y == 2) && z == 0;
            }
        };
        BumpFrame frame = BumpFrame.of(new Vec3(1.5, 1.0, 0.5), Vec3.UNIT_Y, Vec3.UNIT_X);
        SurfaceCollector.Options options = new SurfaceCollector.Options(7.5, 2.5, -0.2);
        List<SurfacePoint> shut = SurfaceCollector.collect(door, frame, options);
        assertTrue(containsVoxel(shut, 0, 0, 0), "the ground outside rises");
        assertFalse(containsVoxel(shut, 5, 0, 0) || containsVoxel(shut, 4, 0, 0), "the floor inside stays still");
        assertTrue(containsVoxel(SurfaceCollector.collect(g, frame, options), 5, 0, 0), "an open doorway lets it in");
    }

    /** The collection as it was before its rows were cut: every voxel of the box through the same tests. */
    private static List<SurfacePoint> wholeBox(VoxelView view, BumpFrame frame, SurfaceCollector.Options options) {
        Vec3 c = frame.center(), n = frame.normal();
        double r = options.radius();
        NormalField field = new NormalField(view);
        List<SurfacePoint> points = new ArrayList<>();
        for (int y = (int) Math.ceil(c.y() - r - 0.5); y <= (int) Math.floor(c.y() + r - 0.5); y++) {
            double dy = y + 0.5 - c.y();
            for (int z = (int) Math.ceil(c.z() - r - 0.5); z <= (int) Math.floor(c.z() + r - 0.5); z++) {
                double dz = z + 0.5 - c.z();
                for (int x = (int) Math.ceil(c.x() - r - 0.5); x <= (int) Math.floor(c.x() + r - 0.5); x++) {
                    double dx = x + 0.5 - c.x();
                    if (dx * dx + dy * dy + dz * dz > r * r
                            || Math.abs(dx * n.x() + dy * n.y() + dz * n.z()) > options.normalBand()
                            || !field.isSurface(x, y, z)) {
                        continue;
                    }
                    Vec3 normal = field.smooth(x, y, z);
                    if (normal.isNearZero() || SurfaceCollector.pushNormal(view, x, y, z, normal) == null) {
                        normal = SurfaceCollector.openWay(view, x, y, z);
                    }
                    if (normal != null && normal.dot(n) >= options.minNormalDot()) {
                        points.add(new SurfacePoint(x, y, z, normal));
                    }
                }
            }
        }
        return points;
    }

    @Test
    void cutRowsFindWhatTheWholeBoxDoes() {
        List<ArrayVoxelGrid> scenes = List.of(ArrayVoxelGrid.flatFloor(0), ArrayVoxelGrid.cave(-3, 3),
                ArrayVoxelGrid.step(1, 2), ArrayVoxelGrid.floorWallCorner(0, -3),
                ArrayVoxelGrid.room(-4, 1, -6, 6, 5, 3), ArrayVoxelGrid.wallFacingPlusX(0));
        // Straight up (the row cut by y alone), slanted, a wall, up but for a hair of x, down, nearly sideways.
        List<Vec3> normals = List.of(Vec3.UNIT_Y, new Vec3(0.2, 1, -0.1), Vec3.UNIT_X, new Vec3(1e-12, 1, 0),
                new Vec3(-0.7, 0.7, 0.1), new Vec3(0, -1, 0), new Vec3(-1, 0.05, 0.3));
        List<Vec3> centres = List.of(new Vec3(0.37, 1.0, -0.61), new Vec3(2.0, 0.5, 1.5));
        double[] radii = {0, 0.5, 3.7, 9, 14.25};
        double[] bands = {0, 2.5, 40};
        int compared = 0, found = 0;
        for (ArrayVoxelGrid g : scenes) {
            for (Vec3 n : normals) {
                for (Vec3 c : centres) {
                    BumpFrame frame = BumpFrame.of(c, n, Vec3.UNIT_Z);
                    for (double r : radii) {
                        for (double band : bands) {
                            SurfaceCollector.Options options = new SurfaceCollector.Options(r, band, -0.2);
                            List<SurfacePoint> expected = wholeBox(g, frame, options);
                            assertEquals(expected, SurfaceCollector.collect(g, frame, options),
                                    () -> "normal " + n + ", centre " + c + ", radius " + r + ", band " + band);
                            compared++;
                            found += expected.size();
                        }
                    }
                }
            }
        }
        assertTrue(compared > 1000 && found > 10_000, "the cases find plenty");
    }

    @Test
    void aScanInStepsFindsTheSameInTheSameOrder() {
        ArrayVoxelGrid g = ArrayVoxelGrid.room(-4, 1, -6, 6, 5, 3);
        BumpFrame frame = BumpFrame.of(new Vec3(1.3, 1.0, -0.4), new Vec3(0.2, 1, -0.1), new Vec3(1, 0, 1));
        SurfaceCollector.Options options = new SurfaceCollector.Options(9, 2.5, -0.2);
        List<SurfacePoint> all = SurfaceCollector.collect(g, frame, options);
        assertFalse(all.isEmpty());
        for (int step : new int[]{1, 7, 64}) {
            SurfaceCollector.Scan scan = new SurfaceCollector.Scan(g, frame, options);
            int calls = 1;
            while (!scan.advance(step)) {
                assertEquals(all.subList(0, scan.points().size()), scan.points(), "what it has found is final");
                calls++;
            }
            assertTrue(scan.done());
            assertEquals(all, scan.points());
            assertTrue(step > 1 || calls > all.size(), "one voxel a step");
        }
        assertTrue(new SurfaceCollector.Scan(g, BumpFrame.of(new Vec3(0.37, 1, 0.5), Vec3.UNIT_Y, Vec3.UNIT_X),
                new SurfaceCollector.Options(0, 1, 0)).advance(1), "an empty box is complete at once");
    }

    /**
     * The ground a bump's plane runs through ({@link SurfaceCollector#seesPlane}): the top of a ledge seen from its
     * foot and the floor seen from its top, but not what lies over or under other ground.
     */
    @Test
    void groundOffThePlaneIsOwnWhereThePlaneRunsThroughIt() {
        // a floor (y <= 0) with a ledge four blocks high for x <= -1
        ArrayVoxelGrid ledge = ArrayVoxelGrid.flatFloor(0);
        ledge.fill(ledge.minX, 1, ledge.minZ, -1, 4, ledge.maxZ, true);
        Vec3 foot = new Vec3(0.5, 1, 0.5), top = new Vec3(-0.5, 5, 0.5);
        assertTrue(SurfaceCollector.seesPlane(ledge, -3, 4, 0, 0, 1, 0, foot, Vec3.UNIT_Y), "the ledge's top, from its foot");
        assertTrue(SurfaceCollector.seesPlane(ledge, 3, 0, 0, 0, 1, 0, top, Vec3.UNIT_Y), "the floor, from its top");
        assertTrue(SurfaceCollector.seesPlane(ledge, 3, 0, 0, 0, 1, 0, foot, Vec3.UNIT_Y), "the floor it stands on");
        // leaning as the ground does at its scale, it is the same
        Vec3 lean = new Vec3(0.34, 0.94, 0).normalize();
        assertTrue(SurfaceCollector.seesPlane(ledge, -3, 4, 0, 0, 1, 0, foot, lean));
        assertTrue(SurfaceCollector.seesPlane(ledge, 3, 0, 0, 0, 1, 0, top, lean));
        // the side of the ledge under the plane of a bump on its top: seen through the air before it, however the
        // bump leans, not through the wall over it
        assertTrue(SurfaceCollector.seesPlane(ledge, -1, 1, 0, 1, 0, 0, top, Vec3.UNIT_Y));
        assertTrue(SurfaceCollector.seesPlane(ledge, -1, 1, 0, 1, 0, 0, top, lean));

        // a cave five blocks under the ground: its floor is not ground of a bump on the surface
        ArrayVoxelGrid cave = ArrayVoxelGrid.flatFloor(0);
        cave.fill(-6, -6, -6, 6, -3, 6, false);
        assertFalse(SurfaceCollector.seesPlane(cave, 0, -7, 0, 0, 1, 0, new Vec3(0.5, 1, 0.5), Vec3.UNIT_Y));
        // a slab floating four blocks over the ground (the crown of a tree) is not raised ground
        ArrayVoxelGrid crown = ArrayVoxelGrid.flatFloor(0);
        crown.fill(-2, 5, -2, 2, 5, 2, true);
        assertFalse(SurfaceCollector.seesPlane(crown, 0, 5, 0, 0, 1, 0, new Vec3(0.5, 1, 0.5), Vec3.UNIT_Y));
    }

    /** The step a wall voxel is the side of ({@link SurfaceCollector#step}): its top and its foot, if both are near. */
    @Test
    void theSideOfALedgeIsTheSideOfAStep() {
        ArrayVoxelGrid ledge = ArrayVoxelGrid.flatFloor(0);
        ledge.fill(ledge.minX, 1, ledge.minZ, -1, 4, ledge.maxZ, true);
        // the second row of its side, open toward +x, for a bump standing upright
        assertArrayEquals(new double[]{-0.5, 4.5, 0.5, 0.5, 0.5, 0.5},
                SurfaceCollector.step(ledge, -1, 2, 0, 1, 0, 0, 0, 1, 0, 8), 0);
        assertArrayEquals(new double[]{-0.5, 4.5, 0.5, 0.5, 0.5, 0.5},
                SurfaceCollector.step(ledge, -1, 4, 0, 1, 0, 0, 0, 1, 0, 8), 0, "its top row: the top is itself");
        assertNull(SurfaceCollector.step(ledge, -1, 2, 0, 1, 0, 0, 0, 1, 0, 1), "its top is farther than that");
        // a wall with no end is no step
        ArrayVoxelGrid wall = ArrayVoxelGrid.floorWallCorner(0, -1);
        assertNull(SurfaceCollector.step(wall, -1, 2, 0, 1, 0, 0, 0, 1, 0, 8));
        // nor is the side of a pit with no floor near
        ArrayVoxelGrid pit = ArrayVoxelGrid.flatFloor(0);
        pit.fill(0, -14, 0, 0, 0, 0, false);
        assertNull(SurfaceCollector.step(pit, -1, -2, 0, 1, 0, 0, 0, 1, 0, 8));
    }
}
