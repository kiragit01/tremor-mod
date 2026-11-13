package tremor.core.shape;

import tremor.core.chase.ChasePace;

/**
 * How far the wasteland's wave has travelled along its line, and how fast it goes: the one thing the server decides
 * about it and tells the client, which draws the {@link FrontField} from it. From afar it comes at
 * {@value #FAR_SPEED} blocks a second. Once its ground is within its wanted gap behind the player (and what it needs to ease down) it paces itself
 * by {@link ChasePace} with a sprint's pace ({@value #SPRINT}) and the world's difficulty, as every chase of the mod
 * does: a breath behind whoever runs, the fastest and the slowest alike, never slower than the difficulty's floor (so
 * whoever stops is run down within seconds). Once the player is in the oil it comes on at full pace again, to close
 * round the pool. Its speed changes smoothly (at most {@value #ACCEL} blocks a second each second) and it never moves
 * backward. Pure math, mutable, the server's.
 */
public final class FrontTrajectory {
    public static final double FAR_SPEED = 14, SPRINT = 5.6;
    /**
     * How far ahead of the crest the wave's ground comes near the height that catches a player: the gaps above are
     * measured from there. (31, its farthest hills, put the wave far behind: in the game walkers 9 to 13 blocks inside
     * that line were still not caught.)
     */
    public static final double LEAD = 24;
    /**
     * How fast its speed may change (blocks a second, each second): gently, so that easing from its far pace begins
     * far off and from the player's eyes it only ever seems to come on.
     */
    public static final double ACCEL = 1.5;
    /** How far it travels, relative to a sprinter, while easing from its full pace down to a sprint. */
    static final double EASE_DOWN = (FAR_SPEED - SPRINT) * (FAR_SPEED - SPRINT) / (2 * ACCEL);
    /** The player's speed is smoothed over about this long (seconds), so that a hop or a stumble does not count. */
    static final double PLAYER_EASE = 1;

    /**
     * The wasteland's own numbers for {@link ChasePace} by the world's difficulty (vanilla's id), not the shared ones: on
     * open ground the wave must bite (the owner, having played it: it slowed so much near him that he could walk
     * backwards facing it). Its floor is over a walk (4.3 blocks a second, 77% of a sprint) on every difficulty, so
     * only a sprint keeps ahead and a walker, forwards or backwards, loses ground: run down well before the oil on
     * normal and hard, scraping through at most on easy; and it sits a breath behind a sprinter, about a second (5.6
     * blocks) on normal, 0.75 s on hard, 1.4 s on easy. Provisional.
     */
    public static final ChasePace.Tuning EASY = new ChasePace.Tuning(1.4, 0.80, 1.05, 1.5, 8.0),
            NORMAL = new ChasePace.Tuning(1.0, 0.90, 1.12, 1.6, 6.0), HARD = new ChasePace.Tuning(0.75, 0.95, 1.20, 1.8, 4.0);

    /** {@link #EASY}, {@link #NORMAL} or {@link #HARD} by the world's difficulty id (peaceful as easy). */
    public static ChasePace.Tuning tuning(int difficulty) {
        return difficulty >= 3 ? HARD : difficulty == 2 ? NORMAL : EASY;
    }

    private double travelled, speed = FAR_SPEED, playerSpeed = SPRINT;

    public double travelled() {
        return travelled;
    }

    public double speed() {
        return speed;
    }

    /**
     * Moves the wave on.
     *
     * @param dt          seconds
     * @param ahead       how far the player is ahead of the crest along the line (blocks)
     * @param toOil       how far the player is from the oil's edge (0 or less: in the oil)
     * @param playerSpeed the player's horizontal speed now (blocks a second)
     * @param tuning      the world's difficulty's numbers ({@link #tuning})
     */
    public void step(double dt, double ahead, double toOil, double playerSpeed, ChasePace.Tuning tuning) {
        this.playerSpeed += (playerSpeed - this.playerSpeed) * Math.min(1, dt / PLAYER_EASE);
        double target = target(ahead - LEAD, toOil, tuning);
        double next = speed + Math.max(-ACCEL * dt, Math.min(ACCEL * dt, target - speed));
        travelled += (speed + next) / 2 * dt;
        speed = next;
    }

    private double target(double gap, double toOil, ChasePace.Tuning tuning) {
        // In the oil it closes round the pool (the wave guards its edges); from afar it comes at full pace.
        // It keeps its full pace until it is just as far out as it needs to ease down to a sprint by its wanted gap.
        if (toOil <= 0 || gap > ChasePace.wanted(tuning, SPRINT) + EASE_DOWN) {
            return FAR_SPEED;
        }
        return ChasePace.speed(tuning, SPRINT, gap, playerSpeed);
    }

    /**
     * The client's copy of the wave's travel, from the server's reports (every few ticks: travelled, speed, game
     * time): it runs on at the reported speed and eases toward where the newest report says the wave is now, never
     * backward, so the drawn front moves without visible steps.
     */
    public static final class Follower {
        /** Seconds over which a difference from the reports is made up. */
        static final double EASE = 0.5;
        /** Further off than this (blocks), it jumps: a first report, or one after a long gap. */
        static final double SNAP = 40;

        private double travelled = Double.NaN, lastTime;
        private double reported, reportedSpeed, reportedTime;

        public void report(double travelled, double speed, double time) {
            reported = travelled;
            reportedSpeed = speed;
            reportedTime = time;
        }

        /** Where the wave is drawn at {@code time} (seconds, never less than the last call's). */
        public double at(double time) {
            double target = reported + reportedSpeed * (time - reportedTime);
            if (Double.isNaN(travelled) || Math.abs(target - travelled) > SNAP) {
                travelled = Math.max(Double.isNaN(travelled) ? target : travelled, target);
            } else {
                double dt = Math.max(0, time - lastTime);
                double run = travelled + reportedSpeed * dt;
                travelled += Math.max(0, run - travelled + (target - run) * Math.min(1, dt / EASE));
            }
            lastTime = time;
            return travelled;
        }

        public void reset() {
            travelled = Double.NaN;
        }
    }
}
