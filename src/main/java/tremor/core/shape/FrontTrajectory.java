package tremor.core.shape;

import tremor.core.chase.ChasePace;

/**
 * How far the wasteland's wave has travelled along its line, and how fast it goes: the one thing the server decides
 * about it and tells the client, which draws the {@link FrontField} from it. From afar it comes at
 * {@value #FAR_SPEED} blocks a second. Once its ground is within its wanted gap behind the player (and what it needs to ease down) it paces itself
 * by {@link ChasePace} with a sprint-jump's pace ({@value #PACE}) and the world's difficulty, as every chase of the mod
 * does: a breath behind whoever runs, the fastest and the slowest alike, never slower than the difficulty's floor (so
 * whoever stops is run down within seconds). Once the player is in the oil it comes on at full pace again, to close
 * round the pool. Its speed changes smoothly (at most {@value #ACCEL} blocks a second each second) and it never moves
 * backward. Pure math, mutable, the server's.
 */
public final class FrontTrajectory {
    /**
     * Its pace from afar (blocks a second): 20, up from 14 when it was tuned to a plain sprint, so that it still closes
     * on a sprint-jumper from where it starts in time to be a breath behind them well before the oil.
     */
    public static final double FAR_SPEED = 20;
    /**
     * The pace it is tuned to: a sprint-jump, forward with sprint and jump held, the fastest one goes on the wasteland's
     * ground (measured there: 6.6 to 7.3 blocks a second from hop to hop, 7.0 on average; a plain sprint is 5.6, a walk
     * 4.3). The owner wants the player to have to get away by sprint-jumping, not by an ordinary sprint.
     */
    public static final double PACE = 7.0;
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
    /** How far it travels, relative to the runner, while easing from its full pace down to {@link #PACE}. */
    static final double EASE_DOWN = (FAR_SPEED - PACE) * (FAR_SPEED - PACE) / (2 * ACCEL);
    /** The player's speed is smoothed over about this long (seconds), so that a hop or a stumble does not count. */
    static final double PLAYER_EASE = 1;

    /**
     * The wasteland's own numbers for {@link ChasePace} by the world's difficulty (vanilla's id), not the shared ones: on
     * open ground the wave must bite (the owner, having played it: it slowed so much near him that he could walk
     * backwards facing it; then: the player should have to get away by sprint-jumping, not by an ordinary sprint).
     * Shares of {@link #PACE}: its floor is over a plain sprint on normal and hard (6.3 and 6.65 blocks a second against
     * 5.6), so only a sprint-jump keeps ahead there and a sprinter is run down before the oil; on easy it is a hair
     * over a sprint (5.6), which may scrape through; a walk is hopeless everywhere. It sits a breath behind a
     * sprint-jumper: about a second (7 blocks) on normal, 0.75 s on hard, 1.4 s on easy. Provisional.
     */
    public static final ChasePace.Tuning EASY = new ChasePace.Tuning(1.4, 0.80, 1.05, 1.5, 8.0),
            NORMAL = new ChasePace.Tuning(1.0, 0.90, 1.12, 1.6, 6.0), HARD = new ChasePace.Tuning(0.75, 0.95, 1.20, 1.8, 4.0);

    /** {@link #EASY}, {@link #NORMAL} or {@link #HARD} by the world's difficulty id (peaceful as easy). */
    public static ChasePace.Tuning tuning(int difficulty) {
        return difficulty >= 3 ? HARD : difficulty == 2 ? NORMAL : EASY;
    }

    private double travelled, speed = FAR_SPEED, playerSpeed = PACE;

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
        if (toOil <= 0 || gap > ChasePace.wanted(tuning, PACE) + EASE_DOWN) {
            return FAR_SPEED;
        }
        return ChasePace.speed(tuning, PACE, gap, playerSpeed);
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
