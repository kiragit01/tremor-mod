package tremor.core.surface;

import java.util.Arrays;

import tremor.core.VoxelView;
import tremor.core.math.Vec3;
import tremor.core.math.VoxelPos;

/**
 * Memoizing front-end to {@link Surface} and {@link SurfaceNormals} for one sampling pass: each voxel's surface flag,
 * raw normal and smoothed normal is computed at most once (while it is among the last {@link #MOST} cached). Results
 * are identical to the static methods.
 * <p>
 * Not thread-safe. The view is assumed not to change during the pass; call {@link #clear()} if it does.
 * Keys are packed like Minecraft block positions, so x/z must lie in [-2^25, 2^25) and y in [-2048, 2048).
 */
public final class NormalField {
    private final VoxelView view;
    private final Cache<Boolean> surface = new Cache<>();
    private final Cache<Vec3> raw = new Cache<>();
    private final Cache<Vec3> smooth = new Cache<>();
    private final SurfaceNormals.Lookup lookup = new SurfaceNormals.Lookup() {
        @Override
        public boolean isSurface(int x, int y, int z) {
            return NormalField.this.isSurface(x, y, z);
        }

        @Override
        public Vec3 raw(int x, int y, int z) {
            return NormalField.this.raw(x, y, z);
        }
    };

    public NormalField(VoxelView view) {
        this.view = view;
    }

    public VoxelView view() {
        return view;
    }

    /** Cached {@link Surface#isSurface}. */
    public boolean isSurface(int x, int y, int z) {
        long key = pack(x, y, z);
        Boolean cached = surface.get(key);
        if (cached == null) {
            cached = Surface.isSurface(view, x, y, z);
            surface.put(key, cached);
        }
        return cached;
    }

    /** Cached {@link SurfaceNormals#rawNormal}. */
    public Vec3 raw(int x, int y, int z) {
        long key = pack(x, y, z);
        Vec3 cached = raw.get(key);
        if (cached == null) {
            cached = SurfaceNormals.rawNormal(view, x, y, z);
            raw.put(key, cached);
        }
        return cached;
    }

    /** Cached {@link SurfaceNormals#smoothNormal}. */
    public Vec3 smooth(int x, int y, int z) {
        long key = pack(x, y, z);
        Vec3 cached = smooth.get(key);
        if (cached == null) {
            cached = isSurface(x, y, z) ? SurfaceNormals.smooth(lookup, x, y, z) : Vec3.ZERO;
            smooth.put(key, cached);
        }
        return cached;
    }

    /**
     * A cache holds this many voxels at most, then starts over: a pass over a large zone (the wasteland's, a hundred
     * thousand surface voxels) needs only what lies near its flood's front, which never comes back to what it left
     * behind, and the whole of it, boxed, was tens of megabytes held for seconds, for every young collection to copy.
     */
    static final int MOST = 1 << 15;

    /** Forgets everything cached, e.g. after the world changed or before the next pass. */
    public void clear() {
        surface.clear();
        raw.clear();
        smooth.clear();
    }

    /** Packs a voxel position into a long: 26 bits x, 26 bits z, 12 bits y (the Minecraft {@code BlockPos} layout). */
    static long pack(int x, int y, int z) {
        return VoxelPos.pack(x, y, z);
    }

    /**
     * Up to {@link #MOST} values by packed voxel, open addressing in plain arrays, emptied when full. The boxed
     * {@code HashMap<Long, V>} it replaces made a Long for every look and was an eighth of the render thread's time in
     * the wasteland, whose zone is scanned anew as the player runs (a flight recording, the 2.5.0 review).
     */
    static final class Cache<V> {
        /** The table's size as a power of two: small at first (a hill's collection is a few hundred voxels), doubled
         * while it is half full, up to twice {@link #MOST}. */
        private int bits = 8;
        private long[] keys = new long[1 << bits];
        private Object[] values = new Object[1 << bits];
        private int size;

        @SuppressWarnings("unchecked")
        V get(long key) {
            int mask = values.length - 1;
            for (int i = slot(key, bits); ; i = i + 1 & mask) {
                Object v = values[i];
                if (v == null) {
                    return null;
                }
                if (keys[i] == key) {
                    return (V) v;
                }
            }
        }

        /** Stores {@code value} (not null) for a key not held yet. */
        void put(long key, V value) {
            if (size >= MOST) {
                clear();
            } else if (2 * size >= values.length) {
                grow();
            }
            place(key, value);
            size++;
        }

        void clear() {
            if (size > 0) {
                Arrays.fill(values, null);
                size = 0;
            }
        }

        int size() {
            return size;
        }

        /** The table's length (for the test). */
        int capacity() {
            return values.length;
        }

        private void grow() {
            long[] oldKeys = keys;
            Object[] oldValues = values;
            bits++;
            keys = new long[1 << bits];
            values = new Object[1 << bits];
            for (int j = 0; j < oldValues.length; j++) {
                if (oldValues[j] != null) {
                    place(oldKeys[j], oldValues[j]);
                }
            }
        }

        private void place(long key, Object value) {
            int mask = values.length - 1;
            int i = slot(key, bits);
            while (values[i] != null) {
                i = i + 1 & mask;
            }
            keys[i] = key;
            values[i] = value;
        }

        private static int slot(long key, int bits) {
            return (int) ((key * 0x9E3779B97F4A7C15L) >>> (64 - bits));
        }
    }
}
