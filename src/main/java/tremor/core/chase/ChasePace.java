package tremor.core.chase;

/**
 * How fast a pursuer goes so that it stays a breath behind whoever it hunts. One rule for every chase of the mod (the
 * wasteland's wave, the Depth's creature, the oil in the tunnels), so that a fast player still feels it at their heels
 * and a slow one is not let off: the owner's "вот-вот догонит" for the quickest and the slowest alike.
 * <p>
 * The pursuer wants to be {@link Tuning#gap} seconds behind, counted at the fastest the hunted can go in that place.
 * Farther back than that it gains, nearer it eases; but it never goes slower than {@link Tuning#floor} of that pace
 * (so whoever stands still is caught) and never faster than {@link Tuning#ceiling} of it (so whoever never falters
 * keeps ahead), except that far out of reach it may surge, since nobody watches it come then.
 * <p>
 * Every number here is provisional.
 */
public final class ChasePace {
    /** Seconds over which a wrong distance is put right: short enough to be felt, long enough not to jerk. */
    private static final double SETTLE = 2.0;
    /** Beyond this many times the wanted distance the pursuer is out of reach and may surge. */
    private static final double FAR = 2.0;

    /**
     * The numbers of one difficulty.
     *
     * @param gap     seconds behind the hunted that the pursuer aims for
     * @param floor   the least it goes, as a share of the hunted's fastest pace
     * @param ceiling the most it goes while within reach, as a share of that pace
     * @param surge   the most it goes when far out of reach, as a share of that pace
     * @param grace   seconds it lurks, keeping off, while the hunted is in a shelter, before it comes on regardless
     */
    public record Tuning(double gap, double floor, double ceiling, double surge, double grace) {
        public Tuning {
            if (gap <= 0 || floor <= 0 || ceiling < floor || surge < ceiling || grace < 0) {
                throw new IllegalArgumentException("chase tuning out of order");
            }
        }
    }

    public static final Tuning EASY = new Tuning(4.0, 0.55, 1.05, 1.5, 8.0);
    public static final Tuning NORMAL = new Tuning(2.5, 0.70, 1.12, 1.6, 6.0);
    public static final Tuning HARD = new Tuning(1.6, 0.85, 1.20, 1.8, 4.0);

    private ChasePace() {
    }

    /** The numbers for one of vanilla's difficulties by its id: 0 peaceful and 1 easy, 2 normal, 3 hard. */
    public static Tuning of(int difficulty) {
        return difficulty >= 3 ? HARD : difficulty == 2 ? NORMAL : EASY;
    }

    /** The distance, in blocks, that is "a breath behind" where the hunted's fastest pace is {@code pace}. */
    public static double wanted(Tuning tuning, double pace) {
        return tuning.gap() * pace;
    }

    /**
     * The pursuer's speed, blocks a second.
     *
     * @param tuning  the difficulty's numbers
     * @param pace    the fastest the hunted can go in this place, blocks a second (a sprint, a sprint-swim)
     * @param behind  how far behind the hunted the pursuer is, blocks along the way between them
     * @param fleeing how fast the hunted is getting away along that way just now, blocks a second; nothing when it
     *                stands or turns back
     */
    public static double speed(Tuning tuning, double pace, double behind, double fleeing) {
        double wanted = wanted(tuning, pace);
        double speed = Math.max(0, fleeing) + (behind - wanted) / SETTLE;
        double most = (behind > FAR * wanted ? tuning.surge() : tuning.ceiling()) * pace;
        return Math.max(tuning.floor() * pace, Math.min(most, speed));
    }

    /** Whether the pursuer still keeps off a hunted that has been in a shelter for {@code sheltered} seconds. */
    public static boolean lurks(Tuning tuning, double sheltered) {
        return sheltered < tuning.grace();
    }
}
