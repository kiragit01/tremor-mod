package tremor.core.shape;

import tremor.core.chase.ChasePace;

/**
 * How far the wasteland's wave has travelled along its line, and how fast it goes: the one thing the server decides
 * about it and tells the client, which draws the {@link FrontField} from it. From afar it comes at
 * {@value #FAR_SPEED} blocks a second. It wants to be a breath behind the runner when they reach the oil (by the
 * world's difficulty, {@link ChasePace#wanted} at a sprint-jump's pace, {@value #PACE}), {@value #MARGIN} blocks more
 * for the swerves round the sleeping hills ({@code WaveHills}), and {@value #CLOSING} blocks more for every block they
 * still have to go: so it keeps behind one who flees by a sprint-jump all the way, gaining on them all the while at
 * {@value #CLOSING} of their speed, never once slowing where they can see it; all its easing from its far pace is done
 * while it is still far off. Nearer than it wants (the runner lost a second to a hill), it keeps its pace and does not
 * ease back: the owner, 2026-11-26, the avalanche must never look like a brake; and a lost second or two must not doom
 * a runner who keeps going ("если +2 секунды уже будут догонять игрока постфактум как бы он не бежал то не круто"),
 * so it is slow enough behind them that the margin covers it; the danger is the hills ahead. One no faster than a
 * plain sprint ({@value #SPRINT}) gets no such lead: it wants to be a breath behind them all the way, and never goes
 * slower than the difficulty's floor, so whoever walks, sprints or stops is run down (the owner: get away by
 * sprint-jumping). Once the player is in the oil it comes on at full pace again, to close round the pool. Its speed
 * changes smoothly (at most {@value #ACCEL} blocks a second each second) and it never moves backward. Pure math,
 * mutable, the server's.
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
    /**
     * The gap it wants grows by this many blocks for every block the runner still has to go to the oil (the owner,
     * 2026-11-17: it caught runners or came too soon, and halfway the blocks changed round a fast runner and it plainly
     * slowed itself; it should keep its distance most of the way and close in only by the shore, its slowing never
     * seen). Behind a sprint-jumper it eases from its far pace to {@value #PACE} times 1.35 (9.45 blocks a second;
     * 12.6 before the sleeping hills, when it was 0.8: the owner, 2026-11-26, "можно наверное сделать холмы сзади
     * медленнее") while its crest is some 110 to 57 blocks behind them, then holds that.
     */
    static final double CLOSING = 0.35;
    /**
     * Blocks more it wants behind a sprint-jumper at the oil's edge, for the swerves round the sleeping hills and a
     * lost second or two: one who runs clean has its crest some 48 blocks back there (the carpet just short of their
     * heels); one who lost 2.5 seconds on normal, 2 on hard or 3 on easy still gets into the oil.
     */
    static final double MARGIN = 18;
    /**
     * Seconds the runner's best pace of late is held after they slow (a swerve round a hill, a dodge of one, a
     * stumble) before it counts for less: a short loss of speed must not shrink the lead it gives them, which made it
     * surge after a swerve and then ease back in plain sight.
     */
    static final double HOLD = 4;
    /**
     * A plain sprint (blocks a second, 5.6 measured on the wasteland's ground): one going no faster has the wave
     * wanting a breath behind them all the way, a sprint-jumper ({@value #PACE}) the whole lead of {@link #CLOSING}.
     */
    static final double SPRINT = 5.6;
    /** Seconds over which a gap a little off is put right. */
    static final double SETTLE = 2;
    /** The player's speed is smoothed over about this long (seconds), so that a hop or a stumble does not count. */
    static final double PLAYER_EASE = 1;
    /**
     * A sleeping hill's touch takes this share of the {@link #MARGIN} it gives a sprint-jumper ({@link #touched}): it
     * comes on, gaining on them some ten blocks, yet leaves them the oil from anywhere on the way; a second touch takes
     * all of their lead, and it runs them down as it runs down a plain sprinter (the owner, 2026-11-27, took "a touch
     * does not eat at once, the wave behind gains; a second mistake is fatal"). The whole lead at once was fatal at the
     * first touch: from its far pace it could not ease down in time.
     */
    static final double TOUCH_SHARE = 0.6;

    /**
     * The wasteland's own numbers for {@link ChasePace} by the world's difficulty (vanilla's id), not the shared ones: on
     * open ground the wave must bite (the owner, having played it: it slowed so much near him that he could walk
     * backwards facing it; then: the player should have to get away by sprint-jumping, not by an ordinary sprint).
     * Shares of {@link #PACE}: its floor is over a plain sprint on normal and hard (6.3 and 6.65 blocks a second against
     * 5.6), so only a sprint-jump keeps ahead there and a sprinter is run down before the oil; on easy it is a hair
     * over a sprint (5.6), which may scrape through; a walk is hopeless everywhere. It is a breath behind a
     * sprint-jumper by the oil's edge: about a second (7 blocks) on normal, 0.75 s on hard, 1.4 s on easy. Provisional.
     */
    public static final ChasePace.Tuning EASY = new ChasePace.Tuning(1.4, 0.80, 1.05, 1.5, 8.0),
            NORMAL = new ChasePace.Tuning(1.0, 0.90, 1.12, 1.6, 6.0), HARD = new ChasePace.Tuning(0.75, 0.95, 1.20, 1.8, 4.0);

    /** {@link #EASY}, {@link #NORMAL} or {@link #HARD} by the world's difficulty id (peaceful as easy). */
    public static ChasePace.Tuning tuning(int difficulty) {
        return difficulty >= 3 ? HARD : difficulty == 2 ? NORMAL : EASY;
    }

    /**
     * The runner's smoothed speed; their best of late ({@link #HOLD}), and for how long they have been slower: from
     * the start as long as the hold, so one who never runs at a sprint-jump's pace has no best to keep. A runner is
     * taken for a plain sprinter until they run faster: the lead is earned.
     */
    private double travelled, speed = FAR_SPEED, playerSpeed = SPRINT, best = SPRINT, held = HOLD;
    /** How many times a sleeping hill has touched the runner. */
    private int touches;

    public double travelled() {
        return travelled;
    }

    public double speed() {
        return speed;
    }

    /** A sleeping hill touched the runner: the first time it takes {@link #TOUCH_SHARE} of their margin, then all. */
    public void touched() {
        touches++;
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
        // Back at their best as soon as they run at it again (within a hop's unevenness), not once the smoothed speed
        // has caught up: that took seconds more after a stop and let the hold run out.
        if (playerSpeed >= best - 0.3) {
            best = Math.max(best, this.playerSpeed);
            held = 0;
        } else if ((held += dt) > HOLD) {
            best = this.playerSpeed;
        }
        double target = target(ahead - LEAD, toOil, tuning);
        double next = speed + Math.max(-ACCEL * dt, Math.min(ACCEL * dt, target - speed));
        travelled += (speed + next) / 2 * dt;
        speed = next;
    }

    /**
     * The gap it wants now (blocks past where its ground catches), {@code toOil} from the oil's edge, by the runner's
     * best pace of late: a breath at the oil, and for a sprint-jumper {@link #MARGIN} more and {@link #CLOSING} more
     * for every block out.
     */
    public double wanted(double toOil, ChasePace.Tuning tuning) {
        double margin = touches == 0 ? MARGIN : touches == 1 ? MARGIN * (1 - TOUCH_SHARE) : 0;
        return ChasePace.wanted(tuning, PACE) + (margin + (touches < 2 ? CLOSING * Math.max(0, toOil) : 0)) * lead(best);
    }

    /** How much of a sprint-jumper's lead a runner at this speed is given: none at a plain sprint, all at a sprint-jump. */
    private static double lead(double speed) {
        double v = Math.max(0, Math.min(1, (speed - SPRINT) / (PACE - SPRINT)));
        return v * v * (3 - 2 * v);
    }

    private double target(double gap, double toOil, ChasePace.Tuning tuning) {
        if (toOil <= 0) {
            return FAR_SPEED; // in the oil it closes round the pool (the wave guards its edges)
        }
        double off = gap - wanted(toOil, tuning);
        // Further back than it wants it comes on no faster than it could still ease down from by then (ACCEL), so all
        // its easing is done far off. Nearer, it keeps its pace: what the runner lost stays lost, it is never given
        // back by a wave seen slowing. It gains on the runner at CLOSING of their speed as the gap it wants shrinks
        // with every block they come nearer the oil.
        double come = off > 0 ? Math.min(Math.sqrt(2 * ACCEL * off), off / SETTLE) : 0;
        return Math.max(tuning.floor() * PACE, Math.min(FAR_SPEED, best * (1 + CLOSING * lead(best)) + come));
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
