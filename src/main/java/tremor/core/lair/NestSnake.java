package tremor.core.lair;

/**
 * The tentacles that stand up out of a main nest's tulip while it holds someone open, like snakes (the owner,
 * 2026-12-04: «щупальца из гнезда могут бить игрока которого держат и игроков которые рядом пытаются бить её сердце.
 * наверное поведение щупалец будет как у каких-то змей, которые торчат, могут наверное уклоняться от ударов и типа бросок
 * кобры делают»): {@link #SNAKES} of them, of the grab's lumps, rising out of the cup round its heart, swaying; each
 * strikes now and then at whoever its nest hangs or whoever struck its heart or one of them lately and is near: it
 * rears back with its head lit and swollen ({@link #TELL}: the tell), lunges ({@link #LUNGE}) at where they stood as it
 * lunged and draws back ({@link #RECOIL}); one who got away from there by then is missed, and a shield raised toward it
 * blocks it as it blocks a tick's bite. Idle, it dodges a stroke at it now and then ({@link #DODGE}); else it is cut as
 * the hanging tentacles are, shears, a sword or an axe in three strikes. Plain Java: the server rules them, every
 * client draws them from the same numbers.
 */
public final class NestSnake {
    public static final int SNAKES = 3;
    /** Its strike: the tell, the lunge, the recoil back (ticks); it rises out of the cup over this long once it opens. */
    public static final int TELL = 12, LUNGE = 4, RECOIL = 12, RISE = 16;
    /** It rests this long between strikes, and up to this much more by chance (ticks). */
    public static final int REST = 50, REST_MORE = 40;
    /**
     * It strikes at whoever is this near its root (blocks, to the chest); a lunge misses one who has got this far from
     * where it aimed by the time it is there (blocks).
     */
    public static final double REACH = 4.2, DODGED = 1.1;
    /** Whoever struck its nest's heart or one of the snakes is struck at for this long after (ticks). */
    public static final int PROVOKED = 200;
    /** Idle, it dodges a stroke at it this often (a share), no sooner again than so many ticks; its dodge lasts so long. */
    public static final double DODGE = 0.5;
    public static final int DODGE_AGAIN = 20, DODGE_OVER = 12;
    /** Its root in the cup: this far out from the middle and this high; it stands this high, its head this far forward (blocks). */
    public static final double ROOT_OUT = 0.5, ROOT_UP = 0.55, STAND = 1.65, HOOD = 0.5;

    private NestSnake() {
    }

    /** Which way round from +x (radians) snake {@code i} of the nest of seed {@code seed} stands in its cup. */
    public static double bearing(long seed, int i) {
        java.util.Random r = new java.util.Random(seed * 0x5EED + 31L * i);
        double turn = new java.util.Random(seed * 0x5EED).nextDouble() * 2 * Math.PI;
        return turn + 2 * Math.PI * (i + 0.5 + 0.25 * (r.nextDouble() - 0.5)) / SNAKES;
    }

    /** Whether a snake whose strike began at {@code at} (Long.MIN_VALUE: none) is rearing or lunging at {@code now}: it cannot dodge. */
    public static boolean striking(long at, long now) {
        return at != Long.MIN_VALUE && now - at < TELL + LUNGE;
    }

    /** Whether it is between strikes at {@code now}. */
    public static boolean idle(long at, long now) {
        return at == Long.MIN_VALUE || now - at >= TELL + LUNGE + RECOIL;
    }

    /**
     * How much its strike takes (half hearts) at the game's difficulty (0 peaceful .. 3 hard) and its nest's
     * {@code anger} (0..1): two thirds of a tick's bite, half as much again at full anger («чем больше агришь гнездо, тем
     * оно чуть сильнее бьёт»).
     */
    public static float damage(int difficulty, double anger) {
        return (float) (RaidRules.bite(difficulty) * 2 / 3.0 * (1 + 0.5 * Math.max(0, Math.min(1, anger))));
    }
}
