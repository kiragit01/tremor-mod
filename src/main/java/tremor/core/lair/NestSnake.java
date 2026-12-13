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
    /**
     * A stroke at its lit head while it rears back (its tell, and {@link #PARRY_LATE} ticks on: a stroke told a moment
     * late) parries it: its strike is broken, it reels back over {@link #REEL_OVER} ticks and cannot dodge for
     * {@link #REELS} (2 s). Cut through, it grows back in {@link #REGROW} ticks (20 s) while the cup stays open, out of
     * the cup from its root after its pieces have fallen ({@link #REGROW_FROM} ticks on). The owner, 2026-12-05: «из-за
     * того что светиться есть некоторое желание либо парировать удар либо ударить по светящему участку»; «они могут
     * восстанавливаться со временем? надо бы можно просто сделать им удары сильнее но с возможностью парировать грубо
     * говоря»; on the lead's answer: «про змей мне в целом понравилось».
     */
    public static final int PARRY_LATE = 2, REEL_OVER = 24, REELS = 40, REGROW = 400, REGROW_FROM = 30;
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

    /** Whether a stroke at its head at {@code now} parries a strike begun at {@code at}: in its tell, its head lit. */
    public static boolean parries(long at, long now) {
        return at != Long.MIN_VALUE && now - at < TELL + PARRY_LATE;
    }

    /** Whether it may dodge at {@code now}, last parried at {@code reel} (Long.MIN_VALUE: never): not while it reels. */
    public static boolean steady(long reel, long now) {
        return reel == Long.MIN_VALUE || now - reel >= REELS;
    }

    /** How far a snake cut through at {@code cut} has grown back at {@code now} (0 .. 1: whole), from its root, eased. */
    public static double grown(long cut, double now) {
        if (cut == Long.MIN_VALUE) {
            return 0;
        }
        double k = Math.max(0, Math.min(1, (now - cut - REGROW_FROM) / (REGROW - REGROW_FROM)));
        return k * k * (3 - 2 * k);
    }

    /**
     * How much its strike takes (half hearts) at the game's difficulty (0 peaceful .. 3 hard) and its nest's
     * {@code anger} (0..1): as much as a tick's bite (3 on Normal), half as much again at full anger («чем больше агришь
     * гнездо, тем оно чуть сильнее бьёт»).
     */
    public static float damage(int difficulty, double anger) {
        return (float) (RaidRules.bite(difficulty) * (1 + 0.5 * Math.max(0, Math.min(1, anger))));
    }
}
