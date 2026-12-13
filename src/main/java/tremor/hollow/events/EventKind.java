package tremor.hollow.events;

import java.util.Locale;

/**
 * The events of the hollow's pool (the draft the owner liked, 2026-11-27): each a visible thing on the way and one
 * action, its cause and its answer tied by a thick web cord, its time laid into the clock. How hard it is (a nightmare
 * takes the hardest first), the seconds it adds to the clock, whether it needs a thing out of the player's pockets
 * (the owner: no things, no such event), whether it is laid at a heart. Plain Java.
 */
public enum EventKind {
    /** 1: a plug of flesh shuts the way; a web cord runs back along the wall to a boil; three blows burst it. */
    OVERGROWN(1, 6, false, false),
    /** 7: a membrane of flesh in a short way through the rock; a blade cuts it open. */
    SEAM(1, 2, false, false),
    /**
     * 7b: a membrane of flesh across the way itself, shutting it (the owner, 2026-12-06: «тогда швом можно было бы путь
     * перекрывать»); anything tears it. Its seconds are its own, a fist's by its width ({@link SeamRules#seconds});
     * this is a seam two wide.
     */
    SEAM_ACROSS(2, SeamRules.seconds(2), false, false),
    /** 2: a plug across the way tied by a cord to a trap before it ({@link Trap#tied}); the trap sprung, it opens. */
    PLATE(2, 8, false, false),
    /** 3: an ear on the floor; a step not sneaked shuts a throat of flesh ahead, which opens after a quiet while. */
    THROAT(3, 5, false, false),
    /** 4: an ear on the floor; heard, a knot on the wall bursts and lets out a tick, which bites for a while. */
    KNOT(3, 5, false, false),
    /** 5: the vault's teeth: a stalactite crawler on the roof of a hall over the way; light drives it off. */
    TEETH(2, 4, false, false),
    /** 6: tentacles hold a heart; the boils round it, burst, let it go. */
    GRIP(4, 9, false, true),
    /** 8: a twin heart beside a heart, a cord between them: both broken within a while, or the first grows back. */
    TWINS(5, 8, false, true),
    /** 9: a mouth lying in the floor of the way bites one who steps on it; a thing thrown onto it springs it for good. */
    TRAP(2, 2, false, false),
    /**
     * 10: tentacles stand across the way; enough of them struck through ({@link Tentacles}: shears, a sword or an axe in
     * three strikes each, anything else in eight), a player fits through the gap.
     */
    TENTACLES(3, 8, false, false);

    /** How hard it is, 1 to 5. */
    public final int hardness;
    /** The seconds it adds to the hollow's clock: what doing it takes, so that only a mistake costs time. */
    public final double seconds;
    /**
     * Whether it never comes up for one who carries nothing. None does now: the plate did until the owner's word of
     * 2026-11-28 («пусть сможет спавниться в целом всегда независимо от отсутствия предметов игрока»: one who comes
     * with nothing gets a thing there, the hollow can be dug).
     */
    public final boolean needsItems;
    /** Whether it is laid at a heart (one such to a heart), not along the way to it. */
    public final boolean atHeart;

    EventKind(int hardness, double seconds, boolean needsItems, boolean atHeart) {
        this.hardness = hardness;
        this.seconds = seconds;
        this.needsItems = needsItems;
        this.atHeart = atHeart;
    }

    /** Its name in commands. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
