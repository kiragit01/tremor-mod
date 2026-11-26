package tremor.core.behavior;

/**
 * The smooth start of the entity's development ({@code spawn.smoothStart}), with all its numbers here for the owner to
 * tune. The owner, 2026-11-25, answering a player who asked for the tension to grow slowly instead of the creature
 * coming at once on the surface: "чтоб тварь в первое время могла спавниться только у самого дна мира, и типа
 * постепенно повышать свою y высоту для спавна. Типа она по тихоньку развивается"; and 2026-11-26, to the lead's
 * "first only signs (a hum, a tremble underfoot, sounds from below), it attacks once it has risen": "может может.
 * наверное эту настройку тоже бы вынес в конфиг типа как плавное начало развития твари".
 * <p>
 * By the world's day (its day time over 24000, as F3 shows it): on day 0 the entity comes up by itself only within
 * {@value #START_HEIGHT} blocks of the bottom of the world, and that height rises {@value #RISE_PER_DAY} blocks a day,
 * smoothly through the day, until on day {@value #GROWN_DAYS} it is grown and no height holds it any more. By then it
 * has risen 16 + 16 x 7 = 128 blocks: to y 64 in the overworld (about the sea) and to the roof of the Nether. A player
 * above the height it has risen to gets only signs of it ({@link #signDepth}, {@link #trembles}). No game classes.
 */
public final class SmoothStart {
    /** On day 0 it comes up only this far above the bottom of the world (blocks)... */
    public static final double START_HEIGHT = 16;
    /** ...that height rises this many blocks a day... */
    public static final double RISE_PER_DAY = 16;
    /** ...and from this day on it is grown: it comes up at any height. */
    public static final double GROWN_DAYS = 7;

    /**
     * A sign's low rumble comes from straight below the player, from the height the entity has risen to, but at least
     * {@value #SIGN_NEAREST} and at most {@value #SIGN_DEEPEST} blocks below the feet...
     */
    public static final double SIGN_NEAREST = 8, SIGN_DEEPEST = 40;
    /**
     * ...at this volume: heard up to 16 blocks times it away, so from the deepest it is a little over a third as loud
     * as it can be, from the nearest nearly fully...
     */
    public static final float SIGN_VOLUME = 4;
    /** ...and at this pitch: lower than its own, the rock groaning far down. */
    public static final float SIGN_PITCH = 0.6F;

    /**
     * One that came up young is reluctant to climb above the height the entity has risen to, but no barrier holds it
     * (the owner, 2026-11-27: it must not look like a creature behind a barrier that a player teases from just above;
     * "я думал просто может нежелание лезть выше добавить, но если прям сильно и намеренно бесить то она может и
     * добраться"): what it hears from above that height reaches it this much as loud. The quiet up there goes
     * unnoticed, somebody making a lot of noise draws it, and once it comes it strikes and takes as anywhere.
     */
    public static final double RELUCTANCE = 1.0 / 3;

    private SmoothStart() {
    }

    /**
     * The highest y the entity comes up at by itself on day {@code days} (the world's day time over 24000, with its
     * fraction) in a world whose bottom is {@code bottom}; +infinity once it is grown.
     */
    public static double ceiling(double days, int bottom) {
        if (!(days < GROWN_DAYS)) {
            return Double.POSITIVE_INFINITY;
        }
        return bottom + START_HEIGHT + RISE_PER_DAY * Math.max(0, days);
    }

    /** How far below the feet at {@code feetY} a sign's rumble comes from, the entity having risen to {@code ceiling}. */
    public static double signDepth(double feetY, double ceiling) {
        return Math.max(SIGN_NEAREST, Math.min(SIGN_DEEPEST, feetY - ceiling));
    }

    /**
     * Whether with a sign the ground trembles under the feet at {@code feetY} too: the entity has risen to within
     * {@value #SIGN_DEEPEST} blocks below them. From farther down only its rumble reaches the player.
     */
    public static boolean trembles(double feetY, double ceiling) {
        return feetY - ceiling <= SIGN_DEEPEST;
    }
}
