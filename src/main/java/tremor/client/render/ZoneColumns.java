package tremor.client.render;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.Direction;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import tremor.core.deform.SurfacePoint;
import tremor.core.deform.ZoneScan;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;
import tremor.core.shape.BumpShape;
import tremor.core.shape.GroundField;
import tremor.core.voxel.VoxelCache;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The ground of an Awakening zone (SPEC 9: "вся поверхность в зоне") or of the hollow around the player for
 * {@link DeformationRenderer}: every surface voxel of the cylinder the {@link GroundField} names (for an Awakening the
 * zone and as far around it as a step ring runs), found by a {@link ZoneScan} spread over frames and kept, so a frame
 * only evaluates the heights. The columns are grouped in cells of 8³ blocks that are culled against the view frustum
 * together (the zone is all around the camera, most of it out of view) and visited nearest to the camera first.
 * <p>
 * A cylinder that follows the player ({@link GroundField#scanFollows}, the hollow) is scanned again around its new
 * centre when that moves (once a running scan is complete), and the ground of the old one is drawn until the new scan
 * is complete; any other new cylinder is new ground, of which nothing is drawn until its first scan is complete.
 * <p>
 * The client gets no block change events. A zone is scanned again when the renderer sees the surface of its drawn
 * ground change ({@link #requestRescan}), when chunks of its terrain arrive that the client did not have before (a scan
 * reads terrain that is not loaded as unknown ground: someone who joins, respawns or teleports next to a running
 * Awakening gets its chunks a batch at a time; {@link ChunkCoverage}, looked at every {@link #COVERAGE_INTERVAL}
 * ticks), and every {@link #RESCAN_INTERVAL} ticks for changes elsewhere; the terrain of the zone is read afresh for
 * each scan, and the old ground is drawn until the new scan is complete. Render thread only.
 */
final class ZoneColumns {
    /** Gives the renderer's column for a scanned surface voxel (shared with the bump), marked as used at {@code tick}. */
    @FunctionalInterface
    interface Factory {
        Column column(SurfacePoint point, long tick);
    }

    /** Cells are {@code 1 << CELL_SHIFT} blocks wide. */
    private static final int CELL_SHIFT = 3;
    /** Scan steps (visited open voxels) between two looks at the clock. */
    private static final int SCAN_STEP = 64;
    /** Time a frame spends on the scan at most, give or take one step. */
    private static final long SCAN_NANOS = 1_000_000;
    /** Ticks between scans of a zone in which no change was seen. */
    private static final int RESCAN_INTERVAL = 200;
    /**
     * A change seen in the drawn ground, or terrain that arrived, scans the zone again, but not sooner than this many
     * ticks after the last.
     */
    private static final int MIN_RESCAN_INTERVAL = 20;
    /** Ticks between looks at which chunks of the zone's terrain the client has. */
    private static final int COVERAGE_INTERVAL = 10;
    /** The scan reads this far beyond its cylinder (normal estimation). */
    private static final int READ_MARGIN = 2;
    private static final Comparator<Cell> NEAREST_FIRST = Comparator.comparingDouble(c -> c.distanceSq);

    /** Columns within one 8³ cell, with the bounds of their voxels. */
    private static final class Cell {
        final List<Column> columns = new ArrayList<>();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        double distanceSq;
        /** Whether every column the ground is going to raise has been baked ({@link #prebake}). */
        boolean baked;
        /** The ways its columns' copies go ({@link Column#axis}), as bits of the directions' ordinals. */
        int axes;

        void add(Column col) {
            columns.add(col);
            axes |= 1 << col.axis.ordinal();
            minX = Math.min(minX, col.x);
            minY = Math.min(minY, col.y);
            minZ = Math.min(minZ, col.z);
            maxX = Math.max(maxX, col.x);
            maxY = Math.max(maxY, col.y);
            maxZ = Math.max(maxZ, col.z);
        }

        /**
         * The voxels' box grown by {@code margin} on each side its columns' copies go out to, and by a block on the
         * others: the copies of the wasteland's plain go only up, and a box grown all round took in cells far beside
         * and below the view, whose heights were worked out for nothing.
         */
        AABB bounds(double margin) {
            return new AABB(minX - out(Direction.WEST, margin), minY - out(Direction.DOWN, margin),
                    minZ - out(Direction.NORTH, margin), maxX + 1 + out(Direction.EAST, margin),
                    maxY + 1 + out(Direction.UP, margin), maxZ + 1 + out(Direction.SOUTH, margin));
        }

        private double out(Direction side, double margin) {
            return (axes & 1 << side.ordinal()) != 0 ? margin : Math.min(1, margin);
        }

        /** Squared distance from the point to the nearest voxel centre the box of this cell could hold. */
        double nearSq(double px, double py, double pz) {
            double dx = Math.max(0, Math.max(minX + 0.5 - px, px - maxX - 0.5));
            double dy = Math.max(0, Math.max(minY + 0.5 - py, py - maxY - 0.5));
            double dz = Math.max(0, Math.max(minZ + 0.5 - pz, pz - maxZ - 0.5));
            return dx * dx + dy * dy + dz * dz;
        }

        /** Squared distance from the point to the farthest voxel centre the box of this cell could hold. */
        double farSq(double px, double py, double pz) {
            double dx = Math.max(Math.abs(minX + 0.5 - px), Math.abs(maxX + 0.5 - px));
            double dy = Math.max(Math.abs(minY + 0.5 - py), Math.abs(maxY + 0.5 - py));
            double dz = Math.max(Math.abs(minZ + 0.5 - pz), Math.abs(maxZ + 0.5 - pz));
            return dx * dx + dy * dy + dz * dz;
        }
    }

    private final VoxelCache voxels;
    private final Factory factory;
    private final ChunkCoverage.Loaded chunks;
    /** Cells of the last complete scan, nearest to the camera first after {@link #update}. */
    private final List<Cell> cells = new ArrayList<>();
    /** The cylinder the cells and the scan belong to; null if none. */
    private Vec3 zoneCenter;
    private double zoneReach;
    private int zoneHeight;
    /** Whether that cylinder follows the player ({@link GroundField#scanFollows}). */
    private boolean zoneFollows;
    /** Scan in progress, null if none. */
    private ZoneScan scan;
    /**
     * The cells of a complete scan being put together a slice a frame, within the scan's time ({@link #SCAN_NANOS}):
     * a hundred thousand columns at once held the frame some 50 to 80 ms, and the wave jumped on in the hitch. The old
     * cells are drawn until the new ones are whole. Null when none is being put together.
     */
    private List<SurfacePoint> building;
    private int buildAt;
    private Map<Long, Cell> buildCells;
    /** The voxels of the cells now drawn, and of those being put together, to tell the columns a scan found anew. */
    private LongOpenHashSet known = new LongOpenHashSet(), buildKnown;
    /** Terrain box the scans of this zone read, for dropping it from the cache. */
    private int boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ;
    private long scanTick;
    private boolean rescanRequested;
    /** Chunks of the box the client had at the last look (or when the last scan started); null if none yet. */
    private ChunkCoverage coverage;
    private long coverageTick;
    /**
     * Columns a scan of the zone found that the one before had not (the block under one just broken): the share of
     * their height each is drawn at, rising from nothing over {@link DeformationRenderer#COLUMN_FADE_TICKS} ticks, as
     * the columns new to a bump do. Nothing of the ground comes at once.
     */
    private final Map<Column, double[]> rising = new HashMap<>();
    /** Columns whose height the last {@link #evaluate} worked out (frame statistics). */
    int evaluated;
    /** The game time of the last {@link #evaluate}, for the rise; NaN before the first. */
    private double fadeAt = Double.NaN;

    /**
     * @param chunks whether the client has a chunk of the level loaded now (the level the voxel cache's source is bound
     *               to when {@link #update} runs)
     */
    ZoneColumns(VoxelCache voxels, Factory factory, ChunkCoverage.Loaded chunks) {
        this.voxels = voxels;
        this.factory = factory;
        this.chunks = chunks;
    }

    /**
     * Brings the ground up to date for this frame of {@code ground}: a new zone is scanned from scratch (nothing of it
     * is drawn until its scan is complete), one that followed the player to a new centre is scanned around it (the old
     * ground is drawn meanwhile), a known one again when due; a running scan advances within the frame's time. The
     * voxel cache's source must be bound to the level for this frame.
     *
     * @return whether there is ground to draw (a complete scan)
     */
    boolean update(GroundField ground, long tick, double camX, double camY, double camZ) {
        boolean moved = !ground.scanCenter().equals(zoneCenter) || ground.scanRadius() != zoneReach
                || ground.scanHeight() != zoneHeight || ground.scanFollows() != zoneFollows;
        if (moved && zoneCenter != null && zoneFollows && ground.scanFollows()) {
            // Followed the player: once a running scan is complete (so that one always completes, however fast the
            // player goes), drop the terrain of the old cylinder and scan the new one; its ground is drawn meanwhile.
            if (scan == null) {
                voxels.invalidateBox(boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ);
                adopt(ground);
                startScan(tick);
            }
        } else if (moved) {
            release();
            adopt(ground);
            startScan(tick);
        } else {
            if (tick < coverageTick || tick - coverageTick >= COVERAGE_INTERVAL) {
                lookAtCoverage(tick);
            }
            if (scan == null && (tick < scanTick || tick - scanTick >= RESCAN_INTERVAL
                    || rescanRequested && tick - scanTick >= MIN_RESCAN_INTERVAL)) {
                startScan(tick);
            }
        }
        if (scan != null) {
            advanceScan(tick);
        }
        if (cells.isEmpty()) {
            return false;
        }
        for (int i = 0, n = cells.size(); i < n; i++) {
            Cell cell = cells.get(i);
            double dx = 0.5 * (cell.minX + cell.maxX + 1) - camX;
            double dy = 0.5 * (cell.minY + cell.maxY + 1) - camY;
            double dz = 0.5 * (cell.minZ + cell.maxZ + 1) - camZ;
            cell.distanceSq = dx * dx + dy * dy + dz * dz;
        }
        cells.sort(NEAREST_FIRST);
        return true;
    }

    /** The surface of the drawn ground changed: scan the zone again soon. */
    void requestRescan() {
        rescanRequested = true;
    }

    /**
     * The ground sank from under {@code old} since the scan (the wasteland's way out, still settling): {@code now}, the
     * voxel the floor is at now in the same column, takes its place in the drawn ground at once instead of when the
     * next scan is complete, and goes on as what stood there did, a little lower (no rise from nothing). False, and
     * {@code old} only taken out, if the drawn ground has a column at that voxel already, or none of {@code old}.
     */
    boolean resettle(Column old, Column now) {
        for (int c = 0, nc = cells.size(); c < nc; c++) {
            Cell cell = cells.get(c);
            int i = old.x < cell.minX || old.x > cell.maxX || old.y < cell.minY || old.y > cell.maxY
                    || old.z < cell.minZ || old.z > cell.maxZ ? -1 : cell.columns.indexOf(old);
            if (i < 0) {
                continue;
            }
            rising.remove(old);
            known.remove(VoxelPos.pack(old.x, old.y, old.z));
            if (!known.add(VoxelPos.pack(now.x, now.y, now.z))) {
                cell.columns.remove(i);
                return false;
            }
            cell.columns.set(i, now);
            cell.minY = Math.min(cell.minY, now.y);
            return true;
        }
        return false;
    }

    /**
     * Adds this frame's heights of {@code ground} to the columns of the cells in view, nearest cells first: a column
     * {@code frame} already holds for this {@code stamp} (the bump's) gets the height added, others are set and
     * appended. {@code now} is the game time of the frame; the camera at {@code camX, camY, camZ}.
     */
    void evaluate(GroundField ground, Frustum frustum, int stamp, List<Column> frame, double now, double camX,
                  double camY, double camZ) {
        // By the game time passed, never backwards (the server sets the client's clock back) nor more than all of it.
        double step = Double.isNaN(fadeAt) ? 0 : Math.max(0, Math.min(DeformationRenderer.COLUMN_FADE_TICKS,
                now - fadeAt)) / DeformationRenderer.COLUMN_FADE_TICKS;
        fadeAt = now;
        if (!rising.isEmpty()) {
            rising.values().removeIf(share -> (share[0] += step) >= 1);
        }
        evaluated = 0;
        double margin = ground.maxHeight() + 1; // the copies move up to maxHeight; a plant rides one block out
        boolean awakening = ground instanceof tremor.core.shape.AwakeningField;
        for (int c = 0, nc = cells.size(); c < nc; c++) {
            Cell cell = cells.get(c);
            if (!frustum.isVisible(cell.bounds(margin))
                    || !ground.mayRaise(cell.minX + 0.5, cell.minZ + 0.5, cell.maxX + 0.5, cell.maxZ + 0.5)) {
                continue; // out of view, or the field lifts nothing into sight there (column centres are half a block in)
            }
            List<Column> columns = cell.columns;
            evaluated += columns.size();
            for (int i = 0, n = columns.size(); i < n; i++) {
                Column col = columns.get(i);
                double h = ground.at(col.cx, col.cy, col.cz);
                if (awakening) {
                    h *= nearHead(col.cx - camX, col.cy - camY, col.cz - camZ);
                }
                if (!rising.isEmpty()) {
                    double[] share = rising.get(col);
                    h *= share == null ? 1 : share[0];
                }
                if (col.stamp == stamp) {
                    col.h += h;
                } else {
                    col.stamp = stamp;
                    col.h = h;
                    col.inBump = false;
                    frame.add(col);
                }
                col.inZone = true;
            }
        }
    }

    /** An Awakening's block within this of the camera (blocks to its middle) quivers only; whole from the far one. */
    private static final double HEAD_NEAR = 1.0, HEAD_FAR = 2.5, HEAD_LEAST = 0.12;

    /**
     * The share of its swell an Awakening's block {@code dx, dy, dz} off the camera breathes: the roof and walls right
     * at the head barely quiver and keep out of the view (the owner, 2026-11-24: in a tunnel a block wide and two high
     * they breathed into the camera), the whole swell from {@link #HEAD_FAR} out, eased between.
     */
    static double nearHead(double dx, double dy, double dz) {
        double t = Math.max(0, Math.min(1, (Math.sqrt(dx * dx + dy * dy + dz * dz) - HEAD_NEAR) / (HEAD_FAR - HEAD_NEAR)));
        return HEAD_LEAST + (1 - HEAD_LEAST) * t * t * (3 - 2 * t);
    }

    /**
     * Picks up to {@code slots} unbaked columns the ground is going to raise ({@link GroundField#ahead}), nearest cells
     * first, whether in view or not, into {@code out}, for baking right away: the zone gets baked ahead in the frames
     * before it first rises, and the ground behind the camera is ready when it turns, instead of rising patch by
     * patch as it is baked. The cells the ground may lift into sight now ({@link GroundField#mayRaise}) come first: the
     * wasteland's whole plain is going to rise, and baked nearest first it left the wave's foot and the carpet ahead of
     * it unbaked behind a player looking away, so that they came up patch by patch when the player turned back.
     * {@code stamp}: the frame's number; its later calls go on from where the one before stopped.
     */
    void prebake(GroundField ground, int slots, List<Column> out, int stamp) {
        if (stamp != prebakeStamp) {
            prebakeStamp = stamp;
            prebakePass = 0;
            prebakeAt = 0;
        }
        // Each call of a frame goes on where the one before stopped: begun again from the nearest cell every time,
        // a frame's slices looked again and again at every cell not baked yet.
        while (prebakePass < 2 && slots > 0) {
            if (prebakeAt >= cells.size()) {
                prebakePass++;
                prebakeAt = 0;
                continue;
            }
            Cell cell = cells.get(prebakeAt);
            if (cell.baked || prebakePass == 0
                    && !ground.mayRaise(cell.minX + 0.5, cell.minZ + 0.5, cell.maxX + 0.5, cell.maxZ + 0.5)) {
                prebakeAt++;
                continue;
            }
            boolean all = true;
            for (int i = 0, n = cell.columns.size(); i < n; i++) {
                Column col = cell.columns.get(i);
                if (col.baked || ground.ahead(col.cx, col.cy, col.cz) < BumpShape.RENDER_THRESHOLD) {
                    continue;
                }
                if (slots == 0) {
                    all = false;
                    break;
                }
                out.add(col);
                slots--;
            }
            cell.baked = all;
            if (all) {
                prebakeAt++;
            }
        }
    }

    /** Where {@link #prebake} stopped in the frame {@code prebakeStamp}: its pass and the cell. */
    private int prebakeStamp, prebakePass, prebakeAt;

    /**
     * Collects into {@code out} the columns on the front of a ring (a step's, the node's): centres within
     * {@link RippleDust#HALF_WIDTH} of the sphere of radius {@code front} around {@code origin} (the rings run in 3D,
     * {@link GroundField#rings}).
     */
    void front(Vec3 origin, double front, List<Column> out) {
        double ox = origin.x(), oy = origin.y(), oz = origin.z();
        double near = Math.max(0, front - RippleDust.HALF_WIDTH), far = front + RippleDust.HALF_WIDTH;
        for (int c = 0, nc = cells.size(); c < nc; c++) {
            Cell cell = cells.get(c);
            if (cell.nearSq(ox, oy, oz) > far * far || cell.farSq(ox, oy, oz) < near * near) {
                continue;
            }
            List<Column> columns = cell.columns;
            for (int i = 0, n = columns.size(); i < n; i++) {
                Column col = columns.get(i);
                double dx = col.cx - ox, dy = col.cy - oy, dz = col.cz - oz;
                if (RippleDust.onFront(Math.sqrt(dx * dx + dy * dy + dz * dz), front)) {
                    out.add(col);
                }
            }
        }
    }

    /**
     * Collects into {@code out} the columns whose centres lie within {@code radius} of {@code origin} (a mound rising
     * or settling there, {@link GroundField#heaves}).
     */
    void within(Vec3 origin, double radius, List<Column> out) {
        double ox = origin.x(), oy = origin.y(), oz = origin.z(), radiusSq = radius * radius;
        for (int c = 0, nc = cells.size(); c < nc; c++) {
            Cell cell = cells.get(c);
            if (cell.nearSq(ox, oy, oz) > radiusSq) {
                continue;
            }
            List<Column> columns = cell.columns;
            for (int i = 0, n = columns.size(); i < n; i++) {
                Column col = columns.get(i);
                double dx = col.cx - ox, dy = col.cy - oy, dz = col.cz - oz;
                if (dx * dx + dy * dy + dz * dz <= radiusSq) {
                    out.add(col);
                }
            }
        }
    }

    /** Marks every column of the zone as used, so the renderer keeps them while the zone lasts. */
    void touch(long tick) {
        for (int c = 0, nc = cells.size(); c < nc; c++) {
            List<Column> columns = cells.get(c).columns;
            for (int i = 0, n = columns.size(); i < n; i++) {
                columns.get(i).lastUsed = tick;
            }
        }
        if (buildCells != null) {
            // Being put together over frames: kept as well, or a slow frame rate would drop them before they are drawn.
            for (Cell cell : buildCells.values()) {
                for (Column col : cell.columns) {
                    col.lastUsed = tick;
                }
            }
        }
    }

    /** Forgets the zone and drops its terrain from the cache: the Awakening is over, or far from the camera. */
    void release() {
        if (zoneCenter != null) {
            voxels.invalidateBox(boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ);
        }
        clear();
    }

    /** Forgets the zone (its columns are gone, or the level is): the next {@link #update} scans it from scratch. */
    void clear() {
        cells.clear();
        scan = null;
        building = null;
        buildCells = null;
        buildKnown = null;
        known = new LongOpenHashSet();
        zoneCenter = null;
        rescanRequested = false;
        coverage = null;
        rising.clear();
    }

    /** Takes the cylinder of {@code ground} as the one the next scan covers. */
    private void adopt(GroundField ground) {
        zoneCenter = ground.scanCenter();
        zoneReach = ground.scanRadius();
        zoneHeight = ground.scanHeight();
        zoneFollows = ground.scanFollows();
    }

    private void startScan(long tick) {
        scan = new ZoneScan(voxels, zoneCenter, zoneReach, zoneHeight, zoneHeight);
        boxMinX = scan.minX() - READ_MARGIN;
        boxMinY = scan.minY() - READ_MARGIN;
        boxMinZ = scan.minZ() - READ_MARGIN;
        boxMaxX = scan.maxX() + READ_MARGIN;
        boxMaxY = scan.maxY() + READ_MARGIN;
        boxMaxZ = scan.maxZ() + READ_MARGIN;
        voxels.invalidateBox(boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ); // read the terrain afresh
        scanTick = tick;
        rescanRequested = false;
        coverage = ChunkCoverage.of(boxMinX, boxMinZ, boxMaxX, boxMaxZ, chunks);
        coverageTick = tick;
    }

    /**
     * Asks for a scan once chunks of the zone's terrain arrived that the client did not have at the last look: the
     * running or last scan read them as unknown ground (also chunks that went away and came back). Only arrivals
     * count: the part of a zone beyond the client's view distance, which never arrives, does not keep it scanning.
     */
    private void lookAtCoverage(long tick) {
        ChunkCoverage now = ChunkCoverage.of(boxMinX, boxMinZ, boxMaxX, boxMaxZ, chunks);
        if (now.gainedSince(coverage)) {
            requestRescan();
        }
        coverage = now;
        coverageTick = tick;
    }

    private void advanceScan(long tick) {
        voxels.setTime(tick);
        long start = System.nanoTime();
        if (building == null) {
            while (!scan.advance(SCAN_STEP)) {
                if (System.nanoTime() - start >= SCAN_NANOS) {
                    return;
                }
            }
            building = scan.points();
            buildAt = 0;
            buildCells = new HashMap<>();
            buildKnown = new LongOpenHashSet(building.size());
        }
        for (int n = building.size(); buildAt < n; buildAt++) {
            if ((buildAt & (SCAN_STEP - 1)) == 0 && System.nanoTime() - start >= SCAN_NANOS) {
                return;
            }
            SurfacePoint p = building.get(buildAt);
            Column col = factory.column(p, tick);
            long voxel = VoxelPos.pack(p.x(), p.y(), p.z());
            buildKnown.add(voxel);
            if (!known.isEmpty() && !known.contains(voxel)) {
                rising.put(col, new double[]{0}); // found by a scan again: comes up, as a column new to a bump
            }
            long key = VoxelPos.pack(p.x() >> CELL_SHIFT, p.y() >> CELL_SHIFT, p.z() >> CELL_SHIFT);
            buildCells.computeIfAbsent(key, k -> new Cell()).add(col);
        }
        cells.clear();
        cells.addAll(buildCells.values());
        known = buildKnown;
        building = null;
        buildCells = null;
        buildKnown = null;
        scan = null;
    }
}
