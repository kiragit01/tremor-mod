package tremor.hollow.events;

import tremor.core.lair.NestDrag;

/**
 * The feelers of the hollow's ear cut (the owner, 2026-12-04: «чтоб усики можно было как-то обрезать или чет такое в
 * изнанке»; «или 3 клика мечом условно. типа с этапам рубки»): each of its {@value #FEELERS} feelers is cut through by
 * blows' damage ({@link NestDrag#strike}, a feeler {@link #LIFE}: three full swings of an iron sword; point 9 of
 * briefs/fixes-nests.md), eight bits each in one int (as the ear's part tells its clients), and shows whole (0),
 * notched (1, struck), hanging by a thread (2, two thirds through) or off (3). Shears snip one off at once. An ear with
 * none left is deaf. Plain Java.
 */
public final class FeelerRules {
    public static final int FEELERS = 4, WHOLE = 0, NOTCHED = 1, THREAD = 2, OFF = 3;
    /**
     * A feeler's life by a weapon's damage, as a snake's; a bare hand's and shears' own blows a feeler (the owner,
     * 2026-12-06: «усик уха (10 рукой, ножницами вроде по одному на каждый усик удару надо)»).
     */
    public static final double LIFE = NestDrag.STRAND_LIFE;
    public static final int HAND = 10, SHEARS = 1;

    private FeelerRules() {
    }

    /** How far through feeler {@code f} of {@code cut} is ({@link NestDrag#THROUGH}: off). */
    public static int hits(int cut, int f) {
        return cut >>> (8 * f) & 0xFF;
    }

    /** Feeler {@code f}'s stage in {@code cut}. */
    public static int stage(int cut, int f) {
        int hits = hits(cut, f);
        return hits >= NestDrag.THROUGH ? OFF : 3 * hits >= 2 * NestDrag.THROUGH ? THREAD : hits > 0 ? NOTCHED : WHOLE;
    }

    /** Whether no feeler is left: it hears nothing. */
    public static boolean deaf(int cut) {
        for (int f = 0; f < FEELERS; f++) {
            if (stage(cut, f) != OFF) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether an ear hears at all: alive, with a feeler left. Its door of flesh hears only through it: with none left
     * it shuts no more, not even for a step at itself (the owner, 2026-12-04: «та думаю может не закрываться больше,
     * ведь не слышит»).
     */
    public static boolean hears(boolean alive, int cut) {
        return alive && !deaf(cut);
    }

    /**
     * The feeler a blow takes, struck from {@code toward} (radians from +x toward +z, from the ear to the striker): one
     * already being cut first, else the whole one standing out nearest that way (feeler {@code f} stands out at about
     * {@code 2 pi f / 4}); -1 if none is left.
     */
    public static int pick(int cut, double toward) {
        int best = -1;
        double nearest = Double.MAX_VALUE;
        for (int f = 0; f < FEELERS; f++) {
            int s = stage(cut, f);
            if (s == OFF) {
                continue;
            }
            double off = Math.abs(Math.IEEEremainder(toward - 2 * Math.PI * f / FEELERS, 2 * Math.PI)) - (s > WHOLE ? 10 : 0);
            if (off < nearest) {
                nearest = off;
                best = f;
            }
        }
        return best;
    }

    /** {@code cut} after a blow of {@code damage} at feeler {@code f}. */
    public static int strike(int cut, int f, double damage) {
        return with(cut, f, NestDrag.strike(hits(cut, f), damage, LIFE));
    }

    /** {@code cut} with feeler {@code f} snipped off by shears. */
    public static int snip(int cut, int f) {
        return with(cut, f, NestDrag.THROUGH);
    }

    private static int with(int cut, int f, int hits) {
        return cut & ~(0xFF << (8 * f)) | (hits & 0xFF) << (8 * f);
    }
}
