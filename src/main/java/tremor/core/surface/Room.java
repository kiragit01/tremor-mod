package tremor.core.surface;

import tremor.core.VoxelView;

/**
 * Whether there is room in front of a surface voxel for a huge tremor (a prototype; {@code Mass.HUGE}): it does not go
 * where the open space is much narrower than its hill. In front of one of the voxel's open faces the open space must
 * be at least {@code min} deep, straight out from the face, and at least {@code min} across both ways along the face, in
 * the layer of open voxels that touches it; one such face is enough (a floor beside a wall has its room upward). A
 * tunnel lower or narrower than {@code min} has no node with room, a room or a wide tunnel has. Cheap: at most
 * {@code 3·min} voxels read per open face. Plain Java.
 */
public final class Room {
    /** The room a huge tremor needs (blocks): passages narrower or lower than this are closed to it. Provisional. */
    public static final int HUGE = 3;

    /** Face directions -x, +x, -y, +y, -z, +z. */
    private static final int[] DX = {-1, 1, 0, 0, 0, 0}, DY = {0, 0, -1, 1, 0, 0}, DZ = {0, 0, 0, 0, -1, 1};

    private Room() {
    }

    /** Whether the surface voxel {@code (x, y, z)} has at least {@code min} blocks of room in front of a face. */
    public static boolean roomy(VoxelView view, int x, int y, int z, int min) {
        for (int t = 0; t < 6; t++) {
            int cx = x + DX[t], cy = y + DY[t], cz = z + DZ[t];
            if (!view.isOpen(cx, cy, cz) || run(view, cx, cy, cz, DX[t], DY[t], DZ[t], min) < min) {
                continue;
            }
            boolean wide = true;
            for (int a = 0; a < 3 && wide; a++) {
                int ax = a == 0 ? 1 : 0, ay = a == 1 ? 1 : 0, az = a == 2 ? 1 : 0;
                if (ax * DX[t] + ay * DY[t] + az * DZ[t] != 0) {
                    continue; // the axis straight out of the face: that is the depth
                }
                int across = 1 + run(view, cx + ax, cy + ay, cz + az, ax, ay, az, min - 1)
                        + run(view, cx - ax, cy - ay, cz - az, -ax, -ay, -az, min - 1);
                wide = across >= min;
            }
            if (wide) {
                return true;
            }
        }
        return false;
    }

    /** How many open voxels in a row from {@code (x, y, z)} along {@code (dx, dy, dz)}, counted up to {@code max}. */
    private static int run(VoxelView view, int x, int y, int z, int dx, int dy, int dz, int max) {
        int n = 0;
        while (n < max && view.isOpen(x + n * dx, y + n * dy, z + n * dz)) {
            n++;
        }
        return n;
    }
}
