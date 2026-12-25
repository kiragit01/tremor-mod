package tremor.core.lair;

/**
 * The heart of a main nest's tulip (the owner, 2026-12-04: «гнездо раскрывается, у него есть сердце которое с
 * определенным количеством хп (а когда закрыто оно восстанавливается если не умерло)»; «ну я думаю ему прям хп дать
 * типа будет зависеть от того чем бьют и как»): a lit lump of flesh in the open cup, seen at once, struck while the
 * tulip holds someone open. Its life ({@link #most}) grows a little with the nest's anger; shut, it heals back to full
 * in about a minute ({@link #heals}), a little faster angry («чем больше агришь гнездо, тем оно чуть сильнее бьёт, чуть
 * более больше хп, чуть быстрее ловит и восстанавливается»). A strike takes the weapon's own attack, as much of it as
 * the player's swing has come back (vanilla's attack strength), half as much again for a critical strike
 * ({@link #damage}). Plain Java: the server keeps it, the clients draw its wounds ({@link #cracks}).
 */
public final class NestHeart {
    /** Its life calm (a hit point each: a strike's damage) and how much more at full anger (a share). */
    public static final double LIFE = 40, LIFE_ANGRY = 0.25;
    /** Shut, it heals from nothing to full in this many ticks calm (a minute), and this share faster at full anger. */
    public static final double HEAL = 1200, HEAL_ANGRY = 0.33;
    /** A critical strike (falling, not sprinting, the swing come back) does this many times as much. */
    public static final double CRIT = 1.5;
    /** It can be struck once its tulip has stood open this long after the drag (ticks: open enough to see it). */
    public static final int OPEN = 20;
    /**
     * Its tulip held open by a flinch, the one it held just cut free ({@code tremor.lair.MainNests#flinch}): for this long
     * (ticks, 1.5 s), not again within {@link #STUN_AGAIN} (10 s) of the last.
     */
    public static final int STUN = 30, STUN_AGAIN = 200;
    /**
     * Angered this much (0..1) or more, its mouth does not open on its out-breath at all ({@code NestTulip}: less the
     * angrier, wide again as it calms); one heard sneaking step (0.04) costs a breath or two of waiting, a walk in the
     * wait till it is calm. The lead's, the owner's word on it (2026-12-10): «Да, так».
     */
    public static final double NARROW = 0.06;

    /** How wide its mouth may open at {@code anger} (1 calm .. 0 from {@link #NARROW} up), smoothly. */
    public static double calm(double anger) {
        double k = Math.max(0, Math.min(1, anger / NARROW));
        return 1 - k * k * (3 - 2 * k);
    }

    /**
     * Whether a hand can go down its mouth for its heart ({@link NestHand}): its tulip shut, the heart lies at the bottom of
     * the cup (the owner, 2026-12-10: «сейчас давай сердце на дне сделай»), seen only down the mouth its out-breath opens
     * ({@code breath} from a half, {@link NestBreath#breath}) while it is calm (its {@code anger} under {@link #NARROW}); its
     * clients tell of the hand only along a clear line from the eye. At a nest holding nobody ({@code holds}). Sneaking or
     * not: one stands up at the rim to see down into it. No blow reaches it there: tearing it out took the place of the one
     * that killed at once (the owner, 2026-12-25: «вместо дефолт убийства вот сделать эту крутую анимацию»).
     */
    public static boolean bare(double breath, double anger, boolean holds) {
        return breath >= 0.5 && anger < NARROW && !holds;
    }

    /** How a nest died: its heart struck to nothing in the open cup, or torn out down its mouth. */
    public static final int STRUCK = 0, THRUST = 2;
    /**
     * Killed, its nest grows back this long after it died while its lair lives (ticks: a game day, 20 minutes), its dry
     * petals filling out and reddening and its heart swelling back over the last {@link #REGROW_OVER} of it (a minute):
     * then it hears, hunts and gives vine as before. The owner, 2026-12-05: «ну вообще можно им дать кулдаун
     * восстановления, если логово живое. но просто не супер быстрое»; on a game day: «отлично».
     */
    public static final long REGROWS = 24000, REGROW_OVER = 1200;

    /** How far a nest killed at game time {@code died} has grown back at {@code now} (0 dead .. 1 whole again), eased. */
    public static double back(long died, double now) {
        double k = Math.max(0, Math.min(1, (now - died - (REGROWS - REGROW_OVER)) / REGROW_OVER));
        return k * k * (3 - 2 * k);
    }

    private NestHeart() {
    }

    private static double clamp(double anger) {
        return Math.max(0, Math.min(1, anger));
    }

    /** Its whole life at the nest's {@code anger} (0..1). */
    public static double most(double anger) {
        return LIFE * (1 + LIFE_ANGRY * clamp(anger));
    }

    /**
     * The share of its whole life a heart has {@code since} ticks after it was told {@code life}, healing {@code heals} a
     * tick, its whole life {@code most} now (worked out from its anger as that falls): as its clients draw it, and as its
     * server reckons they do.
     */
    public static double share(double life, double heals, double since, double most) {
        return Math.max(0, Math.min(most, life + heals * Math.max(0, since))) / Math.max(1, most);
    }

    /** How much it heals a tick while shut at {@code anger}: from nothing to full in {@link #HEAL} ticks calm. */
    public static double heals(double anger) {
        return most(anger) / HEAL * (1 + HEAL_ANGRY * clamp(anger));
    }

    /**
     * What a strike takes from it: the weapon's {@code attack} (the player's attack damage with it in hand: a bare hand
     * 1, an iron sword 6, an iron axe 9), times as much of it as their swing has come back ({@code charge} 0..1, as
     * vanilla weighs a hit: a fifth at once, all of it once the swing is back), half as much again if {@code critical}.
     */
    public static double damage(double attack, double charge, boolean critical) {
        double c = Math.max(0, Math.min(1, charge));
        return attack * (0.2 + 0.8 * c * c) * (critical ? CRIT : 1);
    }

    /** Its wounds drawn as the game's own cracks of a block breaking at {@code life} of {@code most}: 0..9, -1 none (whole). */
    public static int cracks(double life, double most) {
        if (!(life < most - 0.01)) {
            return -1;
        }
        return Math.max(0, Math.min(9, (int) Math.floor(10 * (1 - Math.max(0, life) / most))));
    }
}
