package tremor.core.lair;

/**
 * When a world lair's small one can be killed (the owner, 2026-11-21): its body is stone and its heart is open only
 * while it strikes, from its wind-up through its bite, and all the while it clings to the grip mending a crack or
 * feeding a finger back. A blow landing then kills it at once if it takes at least {@value #KILLING} (the game's own
 * damage, already scaled by the weapon's recharge and its enchantments; the owner, 2026-11-22: by the blow's weight,
 * not its quickness, or a bare hand that recharges fastest would kill most easily); any other glances off its stone. Ticks of its rise, as {@link RaidRules} counts them. Seeing the heart open (the cue) takes
 * the resonant helmet; without it a player strikes blind, with a chance to hit the moment anyway.
 */
public final class HeartRules {
    /** Its heart is open from this tick of its rise to this one, both in: 9 ticks (0.45 s), its bite in the middle. */
    public static final int OPEN_FROM = RaidRules.BITE_AT - 4, OPEN_UNTIL = RaidRules.BITE_AT + 4;
    /**
     * A blow taking this much or more kills (half hearts): never a bare hand (1), a wooden sword only at full charge (4),
     * a diamond sword from some two thirds charged (7), an axe nearly always but slowly.
     */
    public static final double KILLING = 4;

    private HeartRules() {
    }

    /** Whether a small one up out of the ground has its heart open at tick {@code age} of its rise. */
    public static boolean open(double age) {
        return age >= OPEN_FROM && age <= OPEN_UNTIL;
    }

    /** Whether a blow that took {@code amount} (as the game passes it on, by any weapon or an arrow) is heavy enough to kill. */
    public static boolean kills(double amount) {
        return amount >= KILLING - 1e-4;
    }

    /** How far open its heart is drawn at tick {@code age} of its rise, 0..1: open by OPEN_FROM, shut 2 ticks past OPEN_UNTIL. */
    public static double drawnOpen(double age) {
        return smooth((age - OPEN_FROM + 2) / 2) * (1 - smooth((age - OPEN_UNTIL) / 2));
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /**
     * How much a blow at a small one wears what struck it, as vanilla wears it on a mob (the owner, 2026-12-04:
     * «прочность чтоб тратилась при ударе о клещей»): a weapon (a sword, a mace, a trident) 1, a digging tool (an axe,
     * a pickaxe, a shovel, a hoe) 2, anything else nothing. Whether the blow kills it or glances off.
     */
    public static int wear(boolean weapon, boolean digger) {
        return digger ? 2 : weapon ? 1 : 0;
    }
}
