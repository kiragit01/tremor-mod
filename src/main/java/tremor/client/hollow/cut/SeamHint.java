package tremor.client.hollow.cut;

/**
 * The hint at the hollow's seam for one who meets it the first time (the owner, 2026-11-28: «если чел подошел к стене и
 * за 5 сек не понял что с ней делать то отображается у одного из края типа тултип в воздухе с подсказкой»): stood
 * {@link #WAIT} ticks at a membrane not yet open, its middle in sight, without a blade's blow at it, the hint comes; it
 * goes for good at a blade's blow or once they walk away. A blade's blow before it came: they know, it never comes. It
 * fades in and out; while the membrane is out of sight it fades out and back. No game classes.
 */
final class SeamHint {
    /** Stood this long (ticks) within {@link #NEAR} of a membrane's middle (blocks), it comes; beyond {@link #AWAY} it goes. */
    static final int WAIT = 100;
    static final double NEAR = 4, AWAY = 6;
    /** It fades in or out over this many ticks. */
    static final int FADE = 10;

    private int stood, lit, wasLit;
    private boolean showing;

    /**
     * A tick. {@code armed}: it may come (the setting, which the caller turns off when this returns true);
     * {@code distance}: from the eyes to the middle of the nearest membrane not yet open (blocks; infinite: none);
     * {@code seen}: that middle in sight; {@code blade}: a blade struck a membrane this tick. True on the tick it is
     * spent: it came, or a blade struck before it did.
     */
    boolean tick(boolean armed, double distance, boolean seen, boolean blade) {
        boolean spent = false;
        if (showing) {
            showing = !blade && distance <= AWAY;
        } else if (!armed || blade) {
            spent = armed;
            stood = 0;
        } else {
            stood = distance <= NEAR && seen ? stood + 1 : 0;
            showing = spent = stood >= WAIT;
        }
        wasLit = lit;
        lit = Math.max(0, Math.min(FADE, lit + (showing && seen ? 1 : -1)));
        return spent;
    }

    boolean showing() {
        return showing;
    }

    /** How much of it shows (0..1), {@code partial} of a tick on from the last one. */
    float alpha(float partial) {
        return (wasLit + (lit - wasLit) * partial) / FADE;
    }
}
