package tremor.core.lair;

/**
 * When a world lair's small one can be killed (the owner, 2026-11-21): its body is stone and its heart is open only
 * while it strikes, from its wind-up through its bite, and all the while it clings to the grip mending a crack or
 * feeding a finger back. A blow at full strength landing then kills it at once; any other glances off its stone, as
 * does a hasty one even then. Ticks of its rise, as {@link RaidRules} counts them. Seeing the heart open (the cue) takes
 * the resonant helmet; without it a player strikes blind, with a chance to hit the moment anyway.
 */
public final class HeartRules {
    /** Its heart is open from this tick of its rise to this one, both in: 9 ticks (0.45 s), its bite in the middle. */
    public static final int OPEN_FROM = RaidRules.BITE_AT - 4, OPEN_UNTIL = RaidRules.BITE_AT + 4;
    /** A blow struck at this share of the attacker's attack strength or more is full (the game's own strong blow). */
    public static final double FULL = 0.9;

    private HeartRules() {
    }

    /** Whether a small one up out of the ground has its heart open at tick {@code age} of its rise. */
    public static boolean open(double age) {
        return age >= OPEN_FROM && age <= OPEN_UNTIL;
    }

    /**
     * Whether a hand blow that took {@code amount} was struck at full strength, the attacker's blow at full strength
     * taking {@code full}: the game scales a blow by 0.2 + 0.8 s² of the strength s it was struck at (an enchantment's
     * share is scaled less, so an enchanted weapon passes a little earlier).
     */
    public static boolean fullStrength(double amount, double full) {
        return full <= 0 || amount >= full * (0.2 + 0.8 * FULL * FULL) - 1e-4;
    }

    /** How far open its heart is drawn at tick {@code age} of its rise, 0..1: open by OPEN_FROM, shut 2 ticks past OPEN_UNTIL. */
    public static double drawnOpen(double age) {
        return smooth((age - OPEN_FROM + 2) / 2) * (1 - smooth((age - OPEN_UNTIL) / 2));
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }
}
