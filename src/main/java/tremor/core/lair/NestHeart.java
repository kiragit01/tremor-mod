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
    /**
     * Its middle stands this high over the floor in the open cup (blocks), risen on its stalk to the cup's rim so that a
     * body hung outside it sees it over the petals; shut, it sinks to {@link #UP_SHUT} inside the bud.
     */
    public static final double UP = 1.0, UP_SHUT = 0.55;
    /** It can be struck once its tulip has stood open this long after the drag (ticks: open enough to see it). */
    public static final int OPEN = 20;
    /**
     * While a strand of its nest is out the tulip stands ajar and its heart, risen this far of the way from shut to open
     * into the gap between the parted petals, can be struck through it. The first stroke of a sneaking player at a calm
     * nest (its anger under {@link #QUIET_CALM}) that has not noticed them (no sound of theirs heard, no stroke of theirs,
     * in {@link #UNNOTICED} ticks) does {@link #QUIET} times as much; then the nest is angered and its strands hurry back
     * ({@code MainNest#HURRY}). The owner, 2026-12-05: «чтобы игрок мог типа по стелсу зачистить логово надо способ,
     * типа теми же выброшенными блоками или стрелами чтоб можно было отвлечь и что-то сделать для убийства гнезда».
     */
    public static final double AJAR_RISE = 0.75, QUIET = 3, QUIET_CALM = 0.3;
    public static final int UNNOTICED = 200;
    /**
     * A resonance arrow that strikes its heart through the gap of the ajar tulip (coming in within {@link #GAP} radians
     * of where a strand of it goes out, the parted petals' side; within {@link #ARROW} blocks of its middle) stuns the
     * nest {@link #STUN} ticks (1.5 s): its strands stop where they are and it hears nothing; then it goes on, angered as
     * by a stroke. For {@link #STUN_AGAIN} ticks (10 s) from a stun no arrow stuns it again: one bursts on its heart and
     * does nothing more, so it can neither be stunned over and over nor struck to death from afar. The owner,
     * 2026-12-05: «в приоткрытое сердце если вот игрок попадет стрелой этой, то можно наверное оглушение короткое. а то
     * получаетя так стелами его бесконечно застанить можно на изи»; on 1.5 s and 10 s: «ну стрелу окей можешь сделать да».
     */
    public static final int STUN = 30, STUN_AGAIN = 200;
    public static final double ARROW = 0.4;

    /** Whether a nest last stunned at {@code stunAt} (Long.MIN_VALUE: never) can be stunned again at {@code now}: {@link #STUN_AGAIN} on. */
    public static boolean stuns(long stunAt, long now) {
        return stunAt == Long.MIN_VALUE || now - stunAt >= STUN_AGAIN;
    }

    /**
     * A goat horn blown or a bell rung within {@link #LOUD} blocks of its middle stuns it louder than an arrow: it
     * convulses, its strands out go limp and draw back, its tulip flares open for {@link #FLARE} ticks (3 s) with its
     * heart struck by ordinary blows ({@link #damage}), and the whole cave wakes; not again within {@link #STUN_AGAIN}
     * of its last stun (an arrow's too). The lead to the owner, taken: «Очень громкий звук вплотную: рог, колокол ...
     * Гнездо сводит судорогой, тюльпан распахивается на 3 секунды, бьёшь сердце обычным уроном. Плата: просыпается вся
     * пещера. Не чаще раза в 10 секунд, чтобы его нельзя было держать оглушённым.»
     */
    public static final int FLARE = 60;
    public static final double LOUD = 5;

    /**
     * Whether a stroke at its heart kills it at once, whatever its life: on the out-breath ({@code breath} from a half,
     * {@link NestRoots#breath}), by a {@code sneaking} player with something in hand ({@code armed}: the lead's choice,
     * a bare hand does not), at a nest holding nobody and not flared open by a horn or a bell ({@code holds}). The lead
     * to the owner, taken: «Подкрался, дождался выдоха, шаг и удар: гнездо мертво». Any other stroke does what it did.
     */
    public static boolean kills(double breath, boolean sneaking, boolean armed, boolean holds) {
        return breath >= 0.5 && sneaking && armed && !holds;
    }

    /** How a nest died: its heart struck to nothing, by its roots (pulled out or tied), by a stroke on its out-breath. */
    public static final int STRUCK = 0, ROOTED = 1, THRUST = 2;
    /**
     * The gap of the ajar tulip: its petals part over each strand out, so a stroke (or an arrow) reaches its heart only
     * coming in within this much (radians, some 29 degrees) of where a strand leaves it; a stroke counts on its clients
     * only along a line that passes between the parted petals as they are drawn (from some 2 blocks, about 20 degrees
     * either way of the gap's middle: {@code tremor.client.lair.NestTulip.State#clear}). It was 0.75 (43 degrees), and a
     * stroke 40 degrees round went through a petal to the heart. The owner, 2026-12-05: «я надеюсь удар не проходит
     * сквозь щупальца а игроку рил в щели надо бить?».
     */
    public static final double GAP = 0.5;

    /** How high its heart's middle stands over the floor in the ajar tulip (blocks): risen {@link #AJAR_RISE} of the way. */
    public static double ajarUp() {
        return UP_SHUT + (UP - UP_SHUT) * AJAR_RISE;
    }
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
