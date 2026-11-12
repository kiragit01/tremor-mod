package tremor.core.behavior;

/**
 * The pure rules of the police prototype (the user, 2026-11-12): a huge tremor ({@link Mass#HUGE}) that cannot get into
 * narrow places emits small tremors, its police, that comb the ground near it. Plain Java; every number in it is
 * provisional.
 */
public final class PoliceRules {
    /** At most this many police of one huge tremor are out at a time... */
    public static final int MAX_OUT = 3;
    /** ...coming out one at a time, this many game ticks apart (0.75 s). */
    public static final int INTERVAL_TICKS = 15;
    /** A police combs the ground around a point this far from the huge one at the least (blocks)... */
    static final double COMB_MIN = 6;
    /** ...and at the most. */
    static final double COMB_MAX = 12;
    /** The golden angle (radians): each next police heads off this far round from the last, never twice the same way. */
    static final double TURN = Math.PI * (3 - Math.sqrt(5));
    /** ...give or take this much by chance (radians), so that no two squads go out alike. */
    static final double TURN_JITTER = Math.toRadians(20);

    /** A sleuth crawls about this fast (blocks a second), each at a pace of its own that wanders... */
    public static final double CRAWL_SPEED = 1;
    /** ...between these shares of it. */
    static final double PACE_MIN = 0.6, PACE_MAX = 1.4;
    /** How fast its pace drifts (shares a second, at random) and its turning drifts (radians a second, each second). */
    static final double PACE_DRIFT = 0.5, TURN_DRIFT = 2.5;
    /** It turns at most this fast (radians a second) while it wanders. */
    static final double MAX_TURN = 1.6;
    /** A sleuth keeps within this far of where it was put (blocks, horizontally): that is its area. */
    public static final double CRAWL_AREA = 6;
    /** A sleuth is under a player's feet when its point is this near their middle (blocks, horizontally)... */
    static final double UNDER_FEET = 0.5;
    /** ...and their feet at most this far over the top of its floor block (standing, or a little up in a step). */
    static final double FEET_OVER = 0.6;

    private PoliceRules() {
    }

    /**
     * Up to {@code count} floor voxels for sleuths around {@code (x, y, z)}: each drawn at random by area from the
     * horizontal disk of {@code radius} (no rings, no grids), the floor of its column nearest to {@code y} within half
     * the radius, two blocks at least (solid, two open voxels over it, where a player can stand), none nearer than
     * {@code spacing} to
     * another; {@code tries} draws at most. Each is {@code {x, y, z}}.
     */
    public static java.util.List<int[]> scatter(tremor.core.VoxelView view, double x, double y, double z,
                                                double radius, int count, double spacing,
                                                java.util.random.RandomGenerator random, int tries) {
        java.util.List<int[]> placed = new java.util.ArrayList<>();
        int y0 = (int) Math.floor(y), range = Math.max(2, (int) Math.ceil(radius / 2));
        for (int t = 0; t < tries && placed.size() < count; t++) {
            double angle = random.nextDouble() * Math.PI * 2, distance = radius * Math.sqrt(random.nextDouble());
            int cx = (int) Math.floor(x + Math.cos(angle) * distance), cz = (int) Math.floor(z + Math.sin(angle) * distance);
            int floor = floor(view, cx, y0, cz, range, 2);
            if (floor == Integer.MIN_VALUE) {
                continue;
            }
            boolean apart = true;
            for (int[] p : placed) {
                double dx = p[0] - cx, dy = p[1] - floor, dz = p[2] - cz;
                apart &= dx * dx + dy * dy + dz * dz >= spacing * spacing;
            }
            if (apart) {
                placed.add(new int[]{cx, floor, cz});
            }
        }
        return placed;
    }

    /**
     * The floor of column {@code (x, z)} nearest to {@code y} within {@code range} (above first on a tie): a solid voxel
     * with {@code open} open voxels over it; MIN_VALUE if none.
     */
    public static int floor(tremor.core.VoxelView view, int x, int y, int z, int range, int open) {
        for (int k = 0; k <= range; k++) {
            for (int sign = 1; sign >= -1; sign -= 2) {
                int fy = y + sign * k;
                if (floorAt(view, x, fy, z, open)) {
                    return fy;
                }
                if (k == 0) {
                    break;
                }
            }
        }
        return Integer.MIN_VALUE;
    }

    private static boolean floorAt(tremor.core.VoxelView view, int x, int y, int z, int open) {
        if (!view.isSolid(x, y, z) || !view.isKnown(x, y, z)) {
            return false;
        }
        for (int i = 1; i <= open; i++) {
            if (!view.isOpen(x, y + i, z)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether a sleuth at {@code x, z} on the floor block at {@code floor} is under the feet of a player at
     * {@code feetX, feetY, feetZ}: its point near their middle ({@link #UNDER_FEET}) and their feet on its floor, or a
     * little over it ({@link #FEET_OVER}). Standing still or crouching, it makes no difference.
     */
    public static boolean underFeet(double x, int floor, double z, double feetX, double feetY, double feetZ) {
        double over = feetY - (floor + 1);
        return over >= -0.05 && over <= FEET_OVER && Math.hypot(feetX - x, feetZ - z) <= UNDER_FEET;
    }

    /**
     * A sleuth (the user, 2026-11-12): a point of dust crawling over the ground of its area on ragged, random paths, at
     * about {@link #CRAWL_SPEED}: its turning and its pace drift at random, it climbs or drops a block at a time along
     * the ground, and at a wall, a drop or the edge of its area ({@link #CRAWL_AREA} from where it was put) it turns
     * aside, by chance how far. Its point is on top of its floor block.
     */
    public static final class Dust {
        private double x, z, heading, turn, pace;
        private int floor;
        private final double homeX, homeZ;

        /** Put at the middle of floor voxel {@code (x, floor, z)}, heading {@code heading} (radians). */
        public Dust(int x, int floor, int z, double heading, double pace) {
            this.x = x + 0.5;
            this.z = z + 0.5;
            this.floor = floor;
            this.homeX = this.x;
            this.homeZ = this.z;
            this.heading = heading;
            this.pace = Math.max(PACE_MIN, Math.min(PACE_MAX, pace));
        }

        public double x() {
            return x;
        }

        public double z() {
            return z;
        }

        /** The floor block it is on (its y). */
        public int floor() {
            return floor;
        }

        /** The way it heads (radians, from +x toward +z). */
        public double heading() {
            return heading;
        }

        /** How far it is from where it was put, horizontally. */
        public double fromHome() {
            return Math.hypot(x - homeX, z - homeZ);
        }

        /**
         * Crawls on for {@code dt} seconds over {@code view}. Returns whether it moved: false where it found no ground
         * ahead (it turned aside instead) and when it stands on no floor at all (its ground was dug away: it stays).
         */
        public boolean step(tremor.core.VoxelView view, double dt, java.util.random.RandomGenerator random) {
            turn += (random.nextDouble() * 2 - 1) * TURN_DRIFT * dt;
            turn = Math.max(-MAX_TURN, Math.min(MAX_TURN, turn));
            pace = Math.max(PACE_MIN, Math.min(PACE_MAX, pace + (random.nextDouble() * 2 - 1) * PACE_DRIFT * dt));
            heading += turn * dt;
            double step = CRAWL_SPEED * pace * dt;
            double nx = x + Math.cos(heading) * step, nz = z + Math.sin(heading) * step;
            int next = Math.hypot(nx - homeX, nz - homeZ) > CRAWL_AREA ? Integer.MIN_VALUE
                    : PoliceRules.floor(view, (int) Math.floor(nx), floor, (int) Math.floor(nz), 1, 1);
            if (next == Integer.MIN_VALUE) {
                // A wall, a drop or the edge of its area: it turns aside, toward its area's middle if it is out there.
                double home = Math.atan2(homeZ - z, homeX - x);
                heading = fromHome() > CRAWL_AREA * 0.8 ? home + (random.nextDouble() * 2 - 1) * Math.PI / 3
                        : heading + Math.PI / 2 + random.nextDouble() * Math.PI;
                turn = 0;
                return false;
            }
            x = nx;
            z = nz;
            floor = next;
            return true;
        }
    }

    /**
     * Where the police number {@code index} (0 for the first out) of a huge tremor at {@code x, z} combs the ground: in
     * a direction of its own, round from {@code base} (radians) by the golden angle per police and a little by chance
     * ({@code turn}, 0..1), {@link #COMB_MIN} to {@link #COMB_MAX} blocks out ({@code far}, 0..1). Returns
     * {@code {x, z}}.
     */
    public static double[] combPoint(double x, double z, int index, double base, double turn, double far) {
        double angle = base + index * TURN + (turn * 2 - 1) * TURN_JITTER;
        double distance = COMB_MIN + (COMB_MAX - COMB_MIN) * Math.max(0, Math.min(1, far));
        return new double[]{x + Math.cos(angle) * distance, z + Math.sin(angle) * distance};
    }
}
