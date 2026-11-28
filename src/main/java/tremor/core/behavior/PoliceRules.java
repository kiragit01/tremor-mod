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
    /** A sleuth keeps within this far of where it was put (blocks): that is its area. */
    public static final double CRAWL_AREA = 6;
    /** A sleuth is under a player's feet when its point is this near their middle (blocks, horizontally)... */
    static final double UNDER_FEET = 0.5;
    /** ...and their feet at most this far over the top of its floor block (standing, or a little up in a step). */
    static final double FEET_OVER = 0.6;
    /** One on a wall or the roof goes off once a player's body comes this near its point (blocks, past the body's box). */
    static final double TOUCH = 0.25;

    /** The faces a sleuth may be on, by the game's Direction ordinals: a roof, a floor, the four walls. */
    public static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
    /** Each face's outward normal. */
    public static final int[][] NORMAL = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    /**
     * The world axes (0 x, 1 y, 2 z) a sleuth's heading runs along on each face, its cosine then its sine: on a floor
     * from +x toward +z, as it always was.
     */
    public static final int[] AXIS_A = {0, 0, 0, 0, 2, 2}, AXIS_B = {2, 2, 1, 1, 1, 1};

    private PoliceRules() {
    }

    /**
     * Up to {@code count} faces for sleuths around {@code (x, y, z)}: each column drawn at random by area from the
     * horizontal disk of {@code radius} (no rings, no grids), the face of the column nearest to {@code y} within half
     * the radius, two blocks at least, that one may be put on ({@link #surface}), none nearer than {@code spacing} to
     * another; {@code tries} draws at most. Each is {@code {x, y, z, face}}: the solid voxel and which of its faces.
     */
    public static java.util.List<int[]> scatter(tremor.core.VoxelView view, double x, double y, double z,
                                                double radius, int count, double spacing,
                                                java.util.random.RandomGenerator random, int tries) {
        java.util.List<int[]> placed = new java.util.ArrayList<>();
        scatter(view, x, y, z, radius, count, spacing, random, tries, placed);
        return placed;
    }

    /**
     * {@link #scatter} on into {@code placed}, {@code tries} draws more: the server draws them a few at a time over
     * several ticks (the owner, 2026-11-28: they need not all come in one tick), as many in all as in one go.
     */
    public static void scatter(tremor.core.VoxelView view, double x, double y, double z, double radius, int count,
                               double spacing, java.util.random.RandomGenerator random, int tries,
                               java.util.List<int[]> placed) {
        int y0 = (int) Math.floor(y), range = Math.max(2, (int) Math.ceil(radius / 2));
        for (int t = 0; t < tries && placed.size() < count; t++) {
            double angle = random.nextDouble() * Math.PI * 2, distance = radius * Math.sqrt(random.nextDouble());
            int cx = (int) Math.floor(x + Math.cos(angle) * distance), cz = (int) Math.floor(z + Math.sin(angle) * distance);
            int[] at = surface(view, cx, y0, cz, range, random);
            if (at == null) {
                continue;
            }
            boolean apart = true;
            for (int[] p : placed) {
                double dx = p[0] - at[0], dy = p[1] - at[1], dz = p[2] - at[2];
                apart &= dx * dx + dy * dy + dz * dz >= spacing * spacing;
            }
            if (apart) {
                placed.add(at);
            }
        }
    }

    /** Where a column is rock at {@code y}, its walls are looked for this far down and up of it (blocks): a cave's height. */
    static final int WALL_BELOW = 2, WALL_ABOVE = 4;
    /** Where a column is open, its floor is taken this many times as often as its roof. */
    static final int FLOOR_ODDS = 3;

    /**
     * A face of column {@code (x, z)} near {@code y}, within {@code range}, that a sleuth may be put on ({@link #faces}):
     * where the column is open at {@code y}, the floor under it or the roof over it, at random, the floor
     * {@value #FLOOR_ODDS} times as often (a roof only out of the light of the sky: a cave's, not a tree's crown; the
     * owner, 2026-11-28: the floor nearly clear for the player); where it is rock, one of its walls at random from
     * {@value #WALL_BELOW} under {@code y} to {@value #WALL_ABOVE} over it (a cave's side), else whatever face lies
     * nearest {@code y} (above first on a tie). Null if none. {x, y, z, face}.
     */
    static int[] surface(tremor.core.VoxelView view, int x, int y, int z, int range,
                         java.util.random.RandomGenerator random) {
        if (!view.isKnown(x, y, z)) {
            return null;
        }
        if (view.isOpen(x, y, z)) {
            int floor = Integer.MIN_VALUE, roof = Integer.MIN_VALUE;
            for (int k = 1; k <= range && floor == Integer.MIN_VALUE; k++) {
                if (!open(view, x, y - k, z)) {
                    floor = (faces(view, x, y - k, z) >> UP & 1) != 0 ? y - k : Integer.MAX_VALUE;
                }
            }
            for (int k = 1; k <= range && roof == Integer.MIN_VALUE; k++) {
                if (!open(view, x, y + k, z)) {
                    roof = solid(view, x, y + k, z) && !view.isSkyLit(x, y + k - 1, z) ? y + k : Integer.MAX_VALUE;
                }
            }
            boolean hasFloor = floor != Integer.MIN_VALUE && floor != Integer.MAX_VALUE;
            boolean hasRoof = roof != Integer.MIN_VALUE && roof != Integer.MAX_VALUE;
            if (hasFloor && (!hasRoof || random.nextInt(FLOOR_ODDS + 1) != 0)) {
                return new int[]{x, floor, z, UP};
            }
            return hasRoof ? new int[]{x, roof, z, DOWN} : null;
        }
        int walls = 0;
        int[] wall = null;
        for (int vy = y - WALL_BELOW; vy <= y + WALL_ABOVE; vy++) {
            int sides = faces(view, x, vy, z) & ~(1 << UP | 1 << DOWN);
            for (int f = 0; f < 6; f++) {
                if ((sides >> f & 1) != 0 && random.nextInt(++walls) == 0) {
                    wall = new int[]{x, vy, z, f}; // each wall face as likely as another
                }
            }
        }
        if (wall != null) {
            return wall;
        }
        for (int k = 0; k <= range; k++) {
            for (int sign = 1; sign >= -1; sign -= 2) {
                int vy = y + sign * k;
                int faces = faces(view, x, vy, z);
                if (faces != 0) {
                    int pick = random.nextInt(Integer.bitCount(faces));
                    for (int f = 0; f < 6; f++) {
                        if ((faces >> f & 1) != 0 && pick-- == 0) {
                            return new int[]{x, vy, z, f};
                        }
                    }
                }
                if (k == 0) {
                    break;
                }
            }
        }
        return null;
    }

    /**
     * The faces of voxel {@code (x, y, z)} a sleuth may be put on, one bit each by {@link #DOWN}..{@link #EAST}: of a
     * solid voxel, a floor with two open voxels over it (where a player can stand), a roof with one open under it, a
     * wall with one open beside it; none the view does not know.
     */
    static int faces(tremor.core.VoxelView view, int x, int y, int z) {
        if (!solid(view, x, y, z)) {
            return 0;
        }
        int faces = 0;
        for (int f = 0; f < 6; f++) {
            int[] n = NORMAL[f];
            if (open(view, x + n[0], y + n[1], z + n[2]) && (f != UP || open(view, x, y + 2, z))) {
                faces |= 1 << f;
            }
        }
        return faces;
    }

    private static boolean solid(tremor.core.VoxelView view, int x, int y, int z) {
        return view.isKnown(x, y, z) && view.isSolid(x, y, z);
    }

    private static boolean open(tremor.core.VoxelView view, int x, int y, int z) {
        return view.isKnown(x, y, z) && view.isOpen(x, y, z);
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
     * Whether a sleuth on a wall or the roof at {@code x, y, z} touches the body of a player standing at
     * {@code feetX, feetY, feetZ}, {@code width} across and {@code height} tall: its point within the body's box grown
     * by {@link #TOUCH}. One brushes past it along a wall, or comes up into it.
     */
    public static boolean touches(double x, double y, double z, double feetX, double feetY, double feetZ, double width,
                                  double height) {
        double side = width / 2 + TOUCH;
        return Math.abs(x - feetX) <= side && Math.abs(z - feetZ) <= side && y >= feetY - TOUCH
                && y <= feetY + height + TOUCH;
    }

    /**
     * A sleuth (the user, 2026-11-12): a point crawling over the ground of its area on ragged, random paths, at about
     * {@link #CRAWL_SPEED}: its turning and its pace drift at random. It crawls on any face of the ground (the owner,
     * 2026-11-28: on the walls and the roof too, "in a cave it would be scarier"): off the edge of a face it goes on
     * onto the next one there, up the wall that rises from a floor, down the side of a step, along the floor beside;
     * where nothing goes on (ground the view does not know) and at the edge of its area ({@link #CRAWL_AREA} from where
     * it was put) it turns aside, by chance how far. Its point lies on the face it is on.
     */
    public static final class Dust {
        private double x, y, z, heading, turn, pace;
        private int bx, by, bz, face;
        private final double homeX, homeY, homeZ;

        /**
         * Put at the middle of face {@code face} of the solid voxel {@code (bx, by, bz)}, heading {@code heading}
         * (radians, along its face's axes).
         */
        public Dust(int bx, int by, int bz, int face, double heading, double pace) {
            this.bx = bx;
            this.by = by;
            this.bz = bz;
            this.face = face;
            int[] n = NORMAL[face];
            this.x = bx + 0.5 + n[0] * 0.5;
            this.y = by + 0.5 + n[1] * 0.5;
            this.z = bz + 0.5 + n[2] * 0.5;
            this.homeX = x;
            this.homeY = y;
            this.homeZ = z;
            this.heading = heading;
            this.pace = Math.max(PACE_MIN, Math.min(PACE_MAX, pace));
        }

        /** Put at the middle of the top of floor voxel {@code (x, floor, z)}. */
        public Dust(int x, int floor, int z, double heading, double pace) {
            this(x, floor, z, UP, heading, pace);
        }

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        public double z() {
            return z;
        }

        /** The face it is on ({@link #DOWN}..{@link #EAST}); the solid voxel whose face that is ({@link #bx}...). */
        public int face() {
            return face;
        }

        public int bx() {
            return bx;
        }

        public int by() {
            return by;
        }

        public int bz() {
            return bz;
        }

        /** The way it heads (radians, along its face's axes: on a floor from +x toward +z). */
        public double heading() {
            return heading;
        }

        /** How far it is from where it was put. */
        public double fromHome() {
            double dx = x - homeX, dy = y - homeY, dz = z - homeZ;
            return Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        /**
         * Crawls on for {@code dt} seconds over {@code view}. Returns whether it moved: false where it turned aside
         * instead (the edge of its area, nothing to go on onto).
         */
        public boolean step(tremor.core.VoxelView view, double dt, java.util.random.RandomGenerator random) {
            turn += (random.nextDouble() * 2 - 1) * TURN_DRIFT * dt;
            turn = Math.max(-MAX_TURN, Math.min(MAX_TURN, turn));
            pace = Math.max(PACE_MIN, Math.min(PACE_MAX, pace + (random.nextDouble() * 2 - 1) * PACE_DRIFT * dt));
            heading += turn * dt;
            double step = CRAWL_SPEED * pace * dt;
            int a = AXIS_A[face], b = AXIS_B[face];
            double[] p = {x, y, z}, home = {homeX, homeY, homeZ};
            p[a] += Math.cos(heading) * step;
            p[b] += Math.sin(heading) * step;
            double hx = p[0] - homeX, hy = p[1] - homeY, hz = p[2] - homeZ;
            if (hx * hx + hy * hy + hz * hz > CRAWL_AREA * CRAWL_AREA) {
                // The edge of its area: it turns aside, toward the middle of its area as its face sees it.
                double towardHome = Math.atan2(home[b] - (b == 0 ? x : b == 1 ? y : z),
                        home[a] - (a == 0 ? x : a == 1 ? y : z));
                heading = towardHome + (random.nextDouble() * 2 - 1) * Math.PI / 3;
                turn = 0;
                return false;
            }
            int[] block = {bx, by, bz};
            double outA = past(p[a], block[a]), outB = past(p[b], block[b]);
            if (outA == 0 && outB == 0) {
                x = p[0];
                y = p[1];
                z = p[2];
                return true;
            }
            // Off an edge of its face, the one it is farther past: onto that edge's line.
            int axis = Math.abs(outA) >= Math.abs(outB) ? a : b, other = axis == a ? b : a;
            int[] e = new int[3];
            e[axis] = (axis == a ? outA : outB) > 0 ? 1 : -1;
            p[axis] = block[axis] + (e[axis] > 0 ? 1 : 0);
            p[other] = Math.max(block[other], Math.min(block[other] + 1, p[other]));
            int[] n = NORMAL[face];
            int ex = bx + e[0], ey = by + e[1], ez = bz + e[2];
            int next;
            int fold; // its way turns up the next face (1), down it (-1), or runs on along the same plane (0)
            if (solid(view, ex + n[0], ey + n[1], ez + n[2])) {
                next = direction(-e[0], -e[1], -e[2]); // up the wall that rises from its face
                bx = ex + n[0];
                by = ey + n[1];
                bz = ez + n[2];
                fold = 1;
            } else if (solid(view, ex, ey, ez) && open(view, ex + n[0], ey + n[1], ez + n[2])) {
                next = face; // along the face beside
                bx = ex;
                by = ey;
                bz = ez;
                fold = 0;
            } else if (open(view, ex, ey, ez) && open(view, ex + n[0], ey + n[1], ez + n[2])) {
                next = direction(e[0], e[1], e[2]); // down over the edge, onto the side of its own voxel
                fold = -1;
            } else {
                heading += Math.PI / 2 + random.nextDouble() * Math.PI; // nothing to go on onto: it turns aside
                turn = 0;
                return false;
            }
            if (next != face) {
                // Its way in the world folded over the edge onto the next face, then along that face's axes.
                double[] way = new double[3];
                way[a] = Math.cos(heading);
                way[b] = Math.sin(heading);
                double off = way[axis] * e[axis];
                way[axis] -= off * e[axis];
                for (int i = 0; i < 3; i++) {
                    way[i] += fold * off * n[i];
                }
                face = next;
                heading = Math.atan2(way[AXIS_B[face]], way[AXIS_A[face]]);
            }
            x = p[0];
            y = p[1];
            z = p[2];
            return true;
        }

        /** How far {@code v} lies past the voxel {@code [cell, cell + 1]} along an axis: above 0 past its far side. */
        private static double past(double v, int cell) {
            return v > cell + 1 ? v - cell - 1 : v < cell ? v - cell : 0;
        }

        /** The face whose normal is {@code (x, y, z)}. */
        private static int direction(int x, int y, int z) {
            for (int f = 0; f < 6; f++) {
                if (NORMAL[f][0] == x && NORMAL[f][1] == y && NORMAL[f][2] == z) {
                    return f;
                }
            }
            throw new IllegalArgumentException(x + " " + y + " " + z);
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
