package tremor.core.lair;

/**
 * The roots of a main nest's tulip ({@link TulipShape#roots}): 4 or 5, each of {@link #LUMPS} lumps from its foot out and
 * down into the floor 1.5 to 2 blocks from its middle, the same on the server and every client. They loosen only while the
 * tulip stands ajar, its nest calm (anger under {@link #CALM}) and holding nobody: then they rise a little out of the rock
 * and breathe with it; otherwise they lie drawn back into it and nothing can be done to them. The owner, 2026-12-05:
 * «думал может механику может удушения корня или аккуратное его вырывание, типа чтоб это было только пока никто особо не
 * шумел и гнездо пока только интересуется небольшими источниками звука грубо говоря, а не схватила кого-то, ну вот
 * приоткрыто когда типа». A root is in the rock ({@link #IN}), pulled out ({@link #OUT}) or tied ({@link #TIED}).
 * Plain Java: the server rules them ({@code tremor.lair.MainNests}), the clients draw them ({@code tremor.client.lair.NestTulip}).
 */
public final class NestRoots {
    /** Lumps a root, and roots a tulip at most. */
    public static final int LUMPS = 5, MOST = 5;
    /** A root is in the rock, pulled out, tied. */
    public static final int IN = 0, OUT = 1, TIED = 2;
    /** They loosen only while their nest's anger is under this (Fable's rule: up to some seven small sounds running). */
    public static final double CALM = 0.3;
    /** The tulip breathes once in this many ticks (4.8 s), its in-breath the first half ({@link #breath}). */
    public static final double BREATH = 96;

    private NestRoots() {
    }

    /** How many roots the tulip {@code shape} has. */
    public static int count(TulipShape shape) {
        return shape.roots.size() / LUMPS;
    }

    /**
     * Where the breath of the tulip seeded {@code seed} is at game time {@code now} (0..1): its in-breath from 0 to a
     * half (it swells, its petals drawn up), its out-breath from there (they sink), as its petals breathe on the clients.
     */
    public static double breath(long seed, double now) {
        double b = now / BREATH + (seed & 1023) / 1023.0 + 0.25;
        return b - Math.floor(b);
    }
}
