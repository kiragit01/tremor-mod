package tremor.core.behavior;

/**
 * When and where a procession goes ({@code tremor.entity.Processions}; the owner, 2026-12-10: «и шествие неплохо», of
 * «Раз в несколько игровых дней на закате три-пять холмов идут цепочкой через равнину к логову. Пойдёшь следом —
 * найдёшь логово, встанешь на пути — плохо»), as plain rules. Every number provisional.
 */
public final class Procession {
    /** Three to five hills. */
    public static final int FEWEST = 3, MOST = 5;
    /** Each this far (blocks) behind the one before it. */
    public static final double SPACING = 7;
    /** A living lair this far from the player at least and at most (blocks, across). */
    public static final double LAIR_LEAST = 40, LAIR_MOST = 160;
    /** The chain rises this far from the player (blocks): beyond the rustle's hearing (40), within sight. */
    public static final double START_LEAST = 64, START_MOST = 96;
    /**
     * Its way to the lair passes the player this near at the nearest (blocks): seen coming, near enough to follow (at
     * 38 to 46 blocks, seen at dusk in game, the hills were specks on the horizon).
     */
    public static final double PASS_LEAST = 16, PASS_MOST = 32;
    /** Its way is this long at least (blocks). */
    public static final double ROUTE_LEAST = 64;
    /** Dusk: these ticks of the day (sunset is 12000, night 13000). */
    public static final int DUSK_FROM = 12000, DUSK_TO = 12700;
    /** Not two within this many days; after that, at each dusk this likely (about once in three or four days). */
    public static final int DAYS_APART = 2;
    public static final double CHANCE = 0.4;
    /** A hill this near the lair's mouth (blocks, across) goes under. */
    public static final double UNDER = 3;

    private Procession() {
    }

    /** Whether {@code timeOfDay} (ticks into the day, 0..23999) is dusk. */
    public static boolean dusk(long timeOfDay) {
        return timeOfDay >= DUSK_FROM && timeOfDay < DUSK_TO;
    }

    /**
     * Whether one goes this dusk: {@code daysSince} days since the last (a large number: never), {@code r} drawn in
     * [0, 1).
     */
    public static boolean due(long daysSince, double r) {
        return daysSince >= DAYS_APART && r < CHANCE;
    }

    /** How near the way from {@code s} to {@code m} (straight, across) comes to {@code p} (blocks). */
    public static double passes(double px, double pz, double sx, double sz, double mx, double mz) {
        double dx = mx - sx, dz = mz - sz, len2 = dx * dx + dz * dz;
        double t = len2 < 1e-9 ? 0 : Math.max(0, Math.min(1, ((px - sx) * dx + (pz - sz) * dz) / len2));
        return Math.hypot(px - (sx + t * dx), pz - (sz + t * dz));
    }

    /**
     * Whether a chain rising at {@code s} for the lair whose mouth is at {@code m} suits the player at {@code p}: far
     * enough to rise unheard, its way long enough and passing the player within sight but not over them.
     */
    public static boolean suits(double px, double pz, double sx, double sz, double mx, double mz) {
        double from = Math.hypot(sx - px, sz - pz), route = Math.hypot(mx - sx, mz - sz);
        double pass = passes(px, pz, sx, sz, mx, mz);
        return from >= START_LEAST && from <= START_MOST && route >= ROUTE_LEAST && pass >= PASS_LEAST
                && pass <= PASS_MOST;
    }
}
