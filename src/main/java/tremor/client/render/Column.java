package tremor.client.render;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import tremor.core.deform.ThinSwell;
import tremor.core.math.Vec3;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.function.IntUnaryOperator;

/**
 * One deformed surface voxel of {@link DeformationRenderer}: where it is and, once baked, its geometry per render
 * layer. The same column serves the bump and the Awakening zone when both cover it ({@link ZoneColumns}). Or an open
 * cell a thin structure swells into around the entity ({@link ThinSwell}): one whole copy of the structure's voxel
 * nearest to it ({@link #source}), slid out along the ray from that voxel ({@link #normal}) as far as {@link #h} (0..1)
 * of the way into the cell.
 */
final class Column {
    final int x, y, z;
    final BlockPos pos;
    /** The voxel whose block the copies are of: the voxel itself, or the one a {@link #fill} cell looks like. */
    final BlockPos source;
    /** Whether this is a cell a thin structure swells into ({@link ThinSwell.Fill}) rather than a surface voxel. */
    final boolean fill;
    /** For a fill cell: the distance to its source (blocks), and the centre of the source. */
    final double fillDistance;
    final double sx, sy, sz;
    /**
     * For a fill cell: which way it is nudged across its ray while it slides (+1 or -1 along each axis), so that its
     * faces never lie in the plane of those of the copy it slides out of.
     */
    final int nudgeX, nudgeY, nudgeZ;
    /** Where a plant/snow layer riding on the voxel sits. */
    final BlockPos decoPos;
    final double cx, cy, cz;
    final Direction axis;
    /** Smoothed surface normal, refreshed by every collection. */
    Vec3 normal;
    /**
     * This frame: the way the column also fills, at a seam where the column behind it goes that way while it goes
     * along its own axis (a ledge under a hill: the top up, the face sideways); null if none.
     */
    Direction cross;
    /** While {@link #cross}: how far out that way the seam goes at the column's foot this frame (blocks). */
    double crossReach;
    BlockState state;
    BlockState decoState;
    BlockPos lightPos;
    int skyLight;
    int blockLight;
    /** Block-local model of the voxel itself and of a plant/snow layer sitting on it (offset by {@link #axis}). */
    final Map<RenderType, VertexList> meshes = new IdentityHashMap<>(2);
    final Map<RenderType, VertexList> decoMeshes = new IdentityHashMap<>(2);
    /**
     * The layers {@link #meshes} and {@link #decoMeshes} hold, as bits of {@link #layerBit} (set as they are baked):
     * a layer's pass over the drawn columns skips the others without looking into their maps.
     */
    int layers;

    /** A chunk layer's bit for {@link #layers}; 0 for any other render type (then nothing is skipped by it). */
    static int layerBit(RenderType layer) {
        int i = RenderType.chunkBufferLayers().indexOf(layer);
        return i < 0 ? 0 : 1 << i;
    }

    /** {@link #layers} worked out again from the maps. */
    void layersBaked() {
        int bits = 0;
        for (RenderType type : meshes.keySet()) {
            bits |= layerBit(type);
        }
        for (RenderType type : decoMeshes.keySet()) {
            bits |= layerBit(type);
        }
        layers = bits;
    }
    /** A block under a column's own: as it was read, its open sides ({@link #open}) and what a copy of it looks like. */
    record Layer(BlockState state, int open, Map<RenderType, VertexList> meshes) {
    }

    /**
     * The blocks that lie under its own in the ground, against its axis, the nearest first: its copies under the top one
     * show them, not its own block over again (the owner, 2026-12-25: a hill under a workbench in a field drew a pillar
     * of workbenches, «там ведь один верстак а не куча»). Read as far down as copies are seen
     * ({@code DeformationRenderer.dig}), and anew after every bake.
     */
    final List<Layer> under = new ArrayList<>(0);
    /** No whole block lies under the last of {@link #under} (a cave, water): the copies farther down repeat that one. */
    boolean bottom;
    /** The sides of its own block across its axis that are open to the air, as bits of {@link Direction#ordinal()}. */
    int open;
    /**
     * This frame: how many copies of it are drawn, from the top one down, and the faces each leaves out (as those bits):
     * the stack, then those that cover the open sides of the blocks it rises out of ({@link #wraps}).
     */
    int copies;
    byte[] left = new byte[4];

    /** What copy {@code k} of the stack shows: the block that far under its own, or the lowest one it has. */
    Map<RenderType, VertexList> look(int k) {
        int i = Math.min(k, under.size());
        return i == 0 ? meshes : under.get(i - 1).meshes();
    }

    /** The most copies more than its stack a column draws ({@link #wraps}). */
    static final int WRAP = 4;

    /**
     * How many copies more than its stack a column draws. The stack fills the ground from the block up; on a step or a
     * lone block the still block under it was seen from the side, and a copy sliding up out of it (the owner,
     * 2026-12-25: «видно как блок статичный и сверху из него выезжает фантом»; «чтоб … сам этот блок выехал на самом
     * деле»). So the stack goes on down over the open sides, a hair wider than the blocks, and all that is seen of them
     * moves: over its own block, and over the ones under it while their sides are open as well ({@code open}: of the
     * block that far under its own) and they do not go a way of their own ({@code moves}). A copy reaches into the block
     * under the one it covers, so that must be a whole one: {@code solid} of them lie under its own.
     */
    static int wraps(int solid, IntUnaryOperator open, IntPredicate moves) {
        int n = 0;
        while (n < WRAP && n < solid && open.applyAsInt(n) != 0 && (n == 0 || !moves.test(n))) {
            n++;
        }
        return n;
    }

    /** Whether the meshes were baked; columns start unbaked and are baked once they rise above the threshold. */
    boolean baked;
    /** Its block is a whole opaque block: its copies hide what lies behind their faces ({@code DeformationRenderer}). */
    boolean cube;
    /** The frame it was last drawn in (a frame's {@code stamp}). */
    int drawnStamp;
    /**
     * The wasteland's wall: the frame this column was last marked as one of its columns, and how many copies of it
     * can be seen (from the lowest of its neighbours up; the rest are inside the wall), or -1 to draw them all.
     */
    int wallStamp;
    int wallStack = -1;
    /**
     * The wasteland's wall: the columns beside this one as it was last marked, null where none stands that could
     * cover its side.
     */
    Column wallNorth, wallSouth, wallWest, wallEast;
    /** In the wasteland: the copy of the creature's oil the wall's body is drawn in under its crust, by layer. */
    final Map<RenderType, VertexList> oilMeshes = new IdentityHashMap<>(2);
    /** Tells the columns of two collections of a bump apart, within {@code DeformationRenderer.collect} only. */
    int mark;
    /** A bump raised it before it was baked: how it comes up is settled in the frame it is first drawn. */
    boolean awaited;
    /** Tests only ({@code DeformationRenderer.watchPops}): the frame it was last seen drawn in, and as what. */
    int shownStamp;
    double shownH;
    boolean shownBump;
    /**
     * For a fill cell of a bump: how far its swelling is up (0 to 1) as of game time {@code swellAt}, and whether it
     * grows (in the structure the entity is on) or goes down (no longer): it neither pops in nor out (the user).
     */
    double swell;
    double swellAt = Double.NaN;
    boolean swelling;
    long lastUsed;
    /** Frame number {@link #h}, {@link #inBump} and {@link #inZone} were last set for. */
    int stamp;
    /** Whether the height of the bump and that of the Awakening zone count for the column in that frame. */
    boolean inBump, inZone;
    /** Which of this frame's bumps cover it (while {@link #inBump}), by their place in the frame: bit 0 the first. */
    long bumps;
    double h;
    /**
     * The share of its height the column takes, from how near the creature's oil lies on the ground there (set at its
     * bake, {@link #dry(double)}): under a pool nothing rises, toward it the hill falls away.
     */
    float dry = 1;
    /** h at the 8 corners of the voxel, for the warp style. Index: x + 2y + 4z. */
    final double[] corners = new double[8];
    double distanceSq;
    /**
     * How much its copies grow on every side (blocks): a little of its own, from its place, so that faces of copies (or
     * of a copy and a block) in one plane do not flicker ({@link VertexList#emit(com.mojang.blaze3d.vertex.VertexConsumer,
     * float, float, float, float)}).
     */
    final float grow;

    Column(int x, int y, int z, Direction axis, Vec3 normal) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.pos = new BlockPos(x, y, z);
        this.decoPos = pos.relative(axis);
        this.cx = x + 0.5;
        this.cy = y + 0.5;
        this.cz = z + 0.5;
        this.axis = axis;
        this.normal = normal;
        this.source = pos;
        this.fill = false;
        this.fillDistance = 0;
        this.sx = cx;
        this.sy = cy;
        this.sz = cz;
        this.nudgeX = this.nudgeY = this.nudgeZ = 0;
        this.grow = grow(x, y, z);
    }

    Column(ThinSwell.Fill f) {
        this.x = f.x();
        this.y = f.y();
        this.z = f.z();
        this.pos = new BlockPos(x, y, z);
        this.cx = x + 0.5;
        this.cy = y + 0.5;
        this.cz = z + 0.5;
        this.normal = new Vec3(x - f.sourceX(), y - f.sourceY(), z - f.sourceZ()).normalize();
        this.axis = Direction.getNearest(normal.x(), normal.y(), normal.z());
        this.decoPos = pos.relative(axis);
        this.source = new BlockPos(f.lookX(), f.lookY(), f.lookZ());
        this.fill = true;
        this.fillDistance = f.distance();
        this.sx = f.sourceX() + 0.5;
        this.sy = f.sourceY() + 0.5;
        this.sz = f.sourceZ() + 0.5;
        this.grow = grow(x, y, z);
        long hash = (x * 73856093L) ^ (y * 19349663L) ^ (z * 83492791L);
        this.nudgeX = axis.getAxis() == Direction.Axis.X ? 0 : ((hash & 1) == 0 ? 1 : -1);
        this.nudgeY = axis.getAxis() == Direction.Axis.Y ? 0 : ((hash & 2) == 0 ? 1 : -1);
        this.nudgeZ = axis.getAxis() == Direction.Axis.Z ? 0 : ((hash & 4) == 0 ? 1 : -1);
    }

    /** Whether it is the fill cell {@code f} as it is (same source, same look, same distance). */
    boolean is(ThinSwell.Fill f) {
        return fill && sx == f.sourceX() + 0.5 && sy == f.sourceY() + 0.5 && sz == f.sourceZ() + 0.5
                && source.getX() == f.lookX() && source.getY() == f.lookY() && source.getZ() == f.lookZ()
                && fillDistance == f.distance();
    }

    boolean hasGeometry() {
        return !meshes.isEmpty() || !decoMeshes.isEmpty();
    }

    /**
     * {@link #grow} of the column at a voxel, from its place: one cell in two (a checkerboard) grows about twice as
     * much as the cells beside it, never alike, so that copies side by side never share a face plane; a little hash on
     * top. {@link #stackGrow} puts every other copy of a stack out a half again.
     */
    static float grow(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        return GROW_MIN * (1 + ((x + y + z) & 1) + ((h >>> 8) & 3) / 16f);
    }

    /**
     * The growth of copy {@code k} of a stack (or of a seam) of a column growing {@code grow}: every other copy a half
     * again, so that two copies one on the other, overlapping by their growth, never have their side faces in one
     * plane there (a line flickered between each two, the review); still apart from those of the cells beside it.
     */
    static float stackGrow(float grow, int k) {
        return (k & 1) == 0 ? grow : grow * 1.5f;
    }

    static final float GROW_MIN = 0.002f;

    /** The ground this far (blocks, across) from oil lying on it or more rises whole ({@link #dry}). */
    static final double DRY_REACH = 3;

    /**
     * {@link #dry} of a column whose nearest oil lies {@code distance} blocks away across (0: under it; NaN: none
     * near): oil lies level, so the ground under a pool stays where it is and the hill eases down to it, smoothly.
     */
    static float dry(double distance) {
        if (Double.isNaN(distance)) {
            return 1;
        }
        double t = Math.max(0, Math.min(1, (distance - 0.5) / (DRY_REACH - 0.5)));
        return (float) (t * t * (3 - 2 * t));
    }

    /** A copy of a seam is drawn once it stands this far out of the one it slides out of (blocks): as good as flush. */
    static final double SEAM_MIN = 0.004;

    /**
     * Where along the axis row {@code k} of the seam of a column {@code h} high lies (blocks; {@code k} from 1 up to
     * the number of copies in its stack): with the copy of the stack under the top one, the one under that, and so on,
     * the last row down into the block under its own, whose look it has ({@link #look}: at the block's own place it
     * covered the grass of an edge that had barely risen with the earth under it); where no whole one lies there
     * ({@code bare}), at the block itself.
     */
    static double seamOff(double h, int k, boolean bare) {
        return bare ? Math.max(0, h - k) : h - k;
    }

    /**
     * How long the row of a seam at {@code off} along the axis is (blocks; {@link #crossReach} of a column {@code h}
     * high): the reach at the column's foot, nothing at its top, and straight between the two, the corner cut across
     * as a lump under the ground would leave it (a quarter of a round was tried first and blew a big tremor's corner
     * up: the user). It was a stair of whole blocks that came and went at once; now its copies stand at
     * {@code length}, {@code length - 1}, ... out: as the row grows each slides out from under the one before it, and
     * the innermost from inside the stack.
     */
    static double seamLength(double reach, double h, double off) {
        double t = h > 0 ? Math.max(0, Math.min(1, off / h)) : 1;
        return reach * (1 - t);
    }

    /**
     * A copy kept out of the view stays this far (blocks) short of the eye ({@link #eyeRoom}); farther across than
     * {@code EYE_FREE} from it, it may stand this much higher a block.
     */
    static final double EYE_CLEAR = 0.2, EYE_FREE = 0.75, EYE_SLOPE = 1.5;

    /**
     * How high (blocks) the copies of a column going along axis {@code i} (0 x, 1 y, 2 z) the way of {@code step} (1 or
     * -1) may stand and keep out of the view, the eye at (ex, ey, ez) from its block's corner: their far face, or the
     * top of the layer riding on them ({@code deco}), {@link #EYE_CLEAR} short of the eye where it is over the column and
     * for a block round, more the farther across it lies past {@link #EYE_FREE}; infinite where they never come before
     * the eye (it is behind the block's face). Negative: none may stand at all.
     */
    static double eyeRoom(int i, int step, double ex, double ey, double ez, boolean deco) {
        double along = i == 0 ? ex : i == 1 ? ey : ez;
        double up = step > 0 ? along - 1 : -along; // the eye over the block's face
        if (up < 0) {
            return Double.POSITIVE_INFINITY;
        }
        return up - (deco ? 1 : 0) - EYE_CLEAR + EYE_SLOPE * Math.max(0, across(i, ex, ey, ez) - EYE_FREE);
    }

    /** How far across axis {@code i} (blocks) the eye at (ex, ey, ez) from its block's corner is from the column: 0 over it. */
    static double across(int i, double ex, double ey, double ez) {
        double a = i == 0 ? ey : ex, b = i == 2 ? ey : ez;
        double da = Math.max(0, Math.max(-a, a - 1)), db = Math.max(0, Math.max(-b, b - 1));
        return Math.sqrt(da * da + db * db);
    }

    /**
     * Copies drawn: the stack filling the gap down to the original (one for a fill cell), one over its open sides
     * ({@link #wraps}), and the decoration.
     */
    int cost() {
        int stack = wallStack >= 0 ? Math.min(wallStack, (int) Math.ceil(h)) : (int) Math.ceil(h);
        return (meshes.isEmpty() ? 0 : fill ? 1 : stack + (open == 0 ? 0 : 1)) + (decoMeshes.isEmpty() ? 0 : 1);
    }
}
