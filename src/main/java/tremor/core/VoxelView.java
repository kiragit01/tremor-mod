package tremor.core;

/**
 * Read-only access to the voxel world, as seen by the entity logic.
 * <p>
 * This is the only bridge between {@code tremor.core} and the game: the core never touches Minecraft classes,
 * so all of its math (shape, normals, surface graph, path finding, hearing) can be unit-tested on synthetic grids.
 * Implementations must be cheap to query and must never trigger chunk loading.
 */
public interface VoxelView {
    /** Solid voxels form the "skin" the entity crawls along. Everything else is open space. */
    boolean isSolid(int x, int y, int z);

    /** Vibration conductivity of the voxel, {@code 1.0} = baseline (dirt-like). Used by hearing (stage 2). */
    float conductivity(int x, int y, int z);

    /** Protected voxels must never be modified by world-changing events (block entities, {@code #tremor:protected}). */
    boolean isProtected(int x, int y, int z);

    /**
     * Whether something stands in this open voxel across the way of one walking along x ({@code alongX}) or along z,
     * as a walking player is stopped (the QA's B1): a closed door, gate or trapdoor in a gap, a fence, wall, pane or
     * bars in a line, a chest or other block nearly filling it higher than a step. The surface graph cuts its floor
     * edges through it; lines of sight and the gnawing count it as solid ({@link #barriersSolid}). Never for a solid
     * voxel; slabs, stairs, carpets, snow layers and open doors are none.
     */
    default boolean isBarrier(int x, int y, int z, boolean alongX) {
        return false;
    }

    /** This view with barriers read as solid: for lines of sight and the gnawing, never for the surface. */
    default VoxelView barriersSolid() {
        VoxelView view = this;
        return new VoxelView() {
            @Override
            public boolean isSolid(int x, int y, int z) {
                return view.isSolid(x, y, z) || view.isBarrier(x, y, z, true) || view.isBarrier(x, y, z, false);
            }

            @Override
            public float conductivity(int x, int y, int z) {
                return view.conductivity(x, y, z);
            }

            @Override
            public boolean isProtected(int x, int y, int z) {
                return view.isProtected(x, y, z);
            }

            @Override
            public boolean isKnown(int x, int y, int z) {
                return view.isKnown(x, y, z);
            }

            @Override
            public boolean isSkyLit(int x, int y, int z) {
                return view.isSkyLit(x, y, z);
            }
        };
    }

    default boolean isOpen(int x, int y, int z) {
        return !isSolid(x, y, z);
    }

    /** Whether the light of the sky reaches the voxel; never for a view without light. */
    default boolean isSkyLit(int x, int y, int z) {
        return false;
    }

    /**
     * {@code false} for voxels the view has no data for (unloaded chunks, outside the world). Such voxels read as
     * solid, so nothing can pass through them, but they are never part of the surface either: the entity must not
     * walk on the edge of the loaded world or on the floor of the void.
     */
    default boolean isKnown(int x, int y, int z) {
        return true;
    }
}
