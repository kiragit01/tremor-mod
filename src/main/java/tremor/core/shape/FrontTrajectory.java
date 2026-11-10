package tremor.core.shape;

/**
 * How far the wasteland's wave has travelled along its line, and how fast it goes: the one thing the server decides
 * about it and tells the client, which draws the {@link FrontField} from it. From afar it comes at
 * {@value #FAR_SPEED} blocks a second. Once its ground is within {@value #HEEL_START} blocks behind the player it
 * keeps to their heels: never slower than {@value #HEEL_MIN} (a plain sprint is {@value #SPRINT}), aiming to have
 * closed to {@value #HEEL_GAP} blocks by the time a player who keeps sprinting reaches the oil, and faster still the
 * slower the player goes, so whoever walks or stops is run down within seconds. Once the player is in the oil it
 * comes on at full pace again, to close round the pool. Its speed changes smoothly (at most {@value #ACCEL} blocks a
 * second each second) and it never moves backward. Pure math, mutable, the server's.
 */
public final class FrontTrajectory {
    public static final double FAR_SPEED = 14, HEEL_MIN = 5.9, SPRINT = 5.6;
    public static final double HEEL_START = 25, HEEL_GAP = 8;
    /**
     * How far ahead of the crest the wave's ground can reach the height that catches a player (the swarm's farthest
     * hills): the gaps above are measured from there, since the crest itself at 8 blocks would already have caught
     * them.
     */
    public static final double LEAD = 28;
    public static final double ACCEL = 4;
    /** Extra speed for every block a second the player is slower than a sprint. */
    static final double CHASE = 3;
    /** The player's speed is smoothed over about this long (seconds), so that a hop or a stumble does not count. */
    static final double PLAYER_EASE = 1;
    /** Below this distance to the oil the aim stops sharpening (blocks), so it does not lurch at the very edge. */
    static final double AIM_FLOOR = 4;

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
     */
    public void step(double dt, double ahead, double toOil, double playerSpeed) {
        this.playerSpeed += (playerSpeed - this.playerSpeed) * Math.min(1, dt / PLAYER_EASE);
        double target = target(ahead - LEAD, toOil);
        double next = speed + Math.max(-ACCEL * dt, Math.min(ACCEL * dt, target - speed));
        travelled += (speed + next) / 2 * dt;
        speed = next;
    }

    private double target(double gap, double toOil) {
        if (toOil <= 0 || gap > HEEL_START) {
            return FAR_SPEED;
        }
        double aim = SPRINT + (gap - HEEL_GAP) * SPRINT / Math.max(toOil, AIM_FLOOR)
                + CHASE * Math.max(0, SPRINT - playerSpeed);
        return Math.max(HEEL_MIN, Math.min(FAR_SPEED, aim));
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
