package tremor.hollow.parts;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import tremor.hollow.WallSleeper;
import tremor.hollow.events.StrandRope;

/**
 * Where the hollow's parts stand as every client draws them ({@code tremor.client.hollow.parts.PartsRenderer}): no
 * block is put there (the owner, 2026-12-13: «и также препятствий в изнанке. а то условные факелы везде можно
 * ставить»), right beside them it may. Asked by the server when a block is placed ({@code HollowRules#onBlockPlace})
 * and by the client, which holds the block back ({@code tremor.client.lair.FleshHold}): both have the same parts.
 * Nothing of it runs but on a placing. Both sides.
 */
public final class PartFlesh {
    /** Parts are looked for this far round a cell (blocks): a cord runs about this far from its part at the most. */
    private static final double FAR = 40;

    private PartFlesh() {
    }

    /** Whether a part's flesh, or a sleeper's swell out of the wall, stands in cell {@code pos}. */
    public static boolean standsIn(Level level, BlockPos pos) {
        for (HollowPart part : level.getEntitiesOfClass(HollowPart.class, new AABB(pos).inflate(FAR))) {
            if (standsIn(part, pos)) {
                return true;
            }
        }
        for (WallSleeper sleeper : level.getEntitiesOfClass(WallSleeper.class, new AABB(pos).inflate(2))) {
            if (sleeper.getBoundingBox().contains(pos.getCenter())) {
                return true; // the wall's rock swells out over the cell's middle
            }
        }
        return false;
    }

    /**
     * Whether {@code part} stands in cell {@code pos}: a plug or a throat in the cells of the way it shuts (its rim
     * stays round them open); a boil, a knot or a trap in the cell over the face it lies on (a boil till it bursts); an
     * ear in its own cell, dead or alive; a strand across the way, whole, in the cells it hangs through at rest; a
     * tentacle on a heart and a thick cord to a door in the cells over the faces it runs along (till its boil or ear
     * dies: it withers then; a trap's stays). Flat things (the plain cords, the twins' skin, stains) lie like a carpet.
     */
    static boolean standsIn(HollowPart part, BlockPos pos) {
        CompoundTag geom = part.geom();
        int kind = part.kind();
        if (kind == HollowPart.PLUG) {
            int[] cells = geom.getIntArray("cells");
            for (int i = 0; i + 2 < cells.length; i += 3) {
                if (cells[i] == pos.getX() && cells[i + 1] == pos.getY() && cells[i + 2] == pos.getZ()) {
                    return true;
                }
            }
            return false;
        }
        if (kind == HollowPart.TENTACLE) {
            if (part.gone() || !part.getBoundingBox().inflate(0.3).intersects(new AABB(pos))) {
                return false; // torn, its halves swing from their ends as each client's own rope does
            }
            StrandRope rope = new StrandRope(new double[]{geom.getDouble("ax"), geom.getDouble("ay"), geom.getDouble("az")},
                    new double[]{geom.getDouble("bx"), geom.getDouble("by"), geom.getDouble("bz")}, geom.getDouble("length"));
            return rope.passes(pos.getX(), pos.getY(), pos.getZ());
        }
        if (kind == HollowPart.EAR && part.blockPosition().equals(pos)) {
            return true;
        }
        boolean self = geom.getBoolean("self");
        if (geom.contains("face") && (kind == HollowPart.PLATE || kind == HollowPart.BUD && (self || !part.gone()))
                && air(geom.getLong("face")).equals(pos)) {
            return true;
        }
        long[] cord = geom.getLongArray("cord");
        // A cord drawn in blocks too (PartsRenderer's chain): a heart's tentacle, or one to what it sets off.
        if (kind == HollowPart.HOLD || !geom.contains("face") || cord.length == 0
                || !geom.getBoolean("tentacle") && !geom.contains("target") || part.gone() && kind != HollowPart.PLATE) {
            return false;
        }
        for (long face : cord) {
            if (air(face).equals(pos)) {
                return true;
            }
        }
        // A heart's tentacle reaches on over its edge onto the next side of it.
        int front = SurfacePath.side(cord[cord.length - 1]), over = geom.getInt("over");
        return geom.getBoolean("tentacle") && geom.contains("heart") && over >> 1 != front >> 1
                && BlockPos.of(geom.getLong("heart")).relative(net.minecraft.core.Direction.from3DDataValue(over)).equals(pos);
    }

    /** The cell of the air over face {@code face} ({@link SurfacePath#face}). */
    private static BlockPos air(long face) {
        int side = SurfacePath.side(face);
        return new BlockPos(SurfacePath.x(face) + SurfacePath.DX[side], SurfacePath.y(face) + SurfacePath.DY[side],
                SurfacePath.z(face) + SurfacePath.DZ[side]);
    }
}
