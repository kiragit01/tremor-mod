package tremor.hollow.events;

/**
 * The feelers of the hollow's ear cut (the owner, 2026-12-04: «чтоб усики можно было как-то обрезать или чет такое в
 * изнанке»; «или 3 клика мечом условно. типа с этапам рубки»): each of its {@value #FEELERS} feelers is whole (0),
 * notched (1), hanging by a thread (2) or off (3), two bits each in one int (as the ear's part tells its clients).
 * Shears snip one off at once; a sword or an axe takes it one stage a strike. An ear with none left is deaf. Plain Java.
 */
public final class FeelerRules {
    public static final int FEELERS = 4, WHOLE = 0, NOTCHED = 1, THREAD = 2, OFF = 3;

    private FeelerRules() {
    }

    /** Feeler {@code f}'s stage in {@code cut}. */
    public static int stage(int cut, int f) {
        return cut >> (2 * f) & 3;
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

    /** {@code cut} after a blow at feeler {@code f}: shears take it off, a blade one stage. */
    public static int cut(int cut, int f, boolean shears) {
        int next = shears ? OFF : Math.min(OFF, stage(cut, f) + 1);
        return cut & ~(3 << (2 * f)) | next << (2 * f);
    }
}
