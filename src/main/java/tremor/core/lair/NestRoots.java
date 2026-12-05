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
    /**
     * Held use with an empty hand on a loose root while it is slack (the out-breath) draws its {@link #LUMPS} lumps out of
     * the floor one by one toward the player, the whole of it over this many ticks of pulling (two out-breaths, each let go
     * of some 8 ticks before it drinks again); a pull
     * while it drinks (the in-breath) jerks it back into the rock, its lumps out lost, and angers the nest as a stroke at
     * its heart; {@link #WRONG} such pulls in a row send its strands hurrying home. A pull told this many ticks into the
     * in-breath at most counts as made on the slack, late on its way ({@link #LATE}): neither drawn nor jerked. A root
     * pulled out lies limp and dries; with the tulip shut and alive, those pulled out grow back into the rock one in
     * {@link #REGROW} ticks (a minute). A player works at a root within {@link #REACH} blocks of its middle lump.
     */
    public static final double PULL = 80, REACH = 5.5;
    public static final int WRONG = 2, LATE = 3, REGROW = 1200;
    /**
     * Held use with the lair's vine (what a cut strand gives) on a loose root for this many ticks (2 s) winds it round the
     * root where it goes into the floor: the root tied, one vine used up; let go before, it unwinds. All its roots tied
     * (or pulled out), the tulip dies {@link #STRANGLE} ticks (10 s) later, deaf and taking nobody meanwhile. Its roots
     * drawn back first (the tulip shut, angry or holding someone), it tears the ties one a breath, the vine lost.
     */
    public static final int TIE = 40, STRANGLE = 200;

    private NestRoots() {
    }

    /** How many roots the tulip {@code shape} has. */
    public static int count(TulipShape shape) {
        return shape.roots.size() / LUMPS;
    }

    /** Where root {@code i} of {@code shape} lies: its middle lump {x, up, z} from the nest's middle (y from its floor). */
    public static double[] at(TulipShape shape, int i) {
        TulipShape.Lump l = shape.roots.get(i * LUMPS + LUMPS / 2);
        return new double[]{l.x(), l.y(), l.z()};
    }

    /** How far the tulip seeded {@code seed} is into its in-breath at {@code now} (ticks: it drinks), or -1 on the out-breath. */
    public static double drinking(long seed, double now) {
        double b = breath(seed, now);
        return b < 0.5 ? b * BREATH : -1;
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
