package tremor.core.depth;

/**
 * The second act's own numbers by difficulty (the tunnels, the oil, the lamp), in one place; the pursuer's pace itself
 * is the mod's shared rule ({@link tremor.core.chase.ChasePace}). A full charge is meant to buy a crossing or a few
 * blocks of ground, never safety; cranking it back is slow and slows the player.
 *
 * @param charge  seconds of ultraviolet in a full charge
 * @param crank   seconds of cranking for one second of ultraviolet
 * @param retreat how fast the oil draws back while it is lit, blocks a second
 * @param barred  how many crossings an oil bars ({@link DepthTunnels#crossings}), at the most
 * @param straight whether those lie only on straight stretches of the way, never at a turn
 *                ({@link DepthTunnels#onStraight})
 * @param room    seconds from coming into the lamp room until the dark has spread over it to the far tunnel's mouth:
 *                set by a first visit (a brisk player who knows the room needs 4.9 to 5.5 in the game): on easy and
 *                normal there is time to look round once (the lantern on the barrel and the glow of the way out show
 *                what matters) and then go for the barrel; on hard only for going straight for it. The time is
 *                the room's only: the pursuer sets off the moment the player leaves it ({@link DepthOilHunt#setsOff})
 */
public record DepthAct(double charge, double crank, double retreat, int barred, double room, boolean straight) {
    // The owner, 2026-11-22 (players found the tunnels far too hard): normal plays as easy did; hard as it was.
    // Normal was 4.0, 1.2, 2.2, 2, 10.0 before. The owner, 2026-12-05 («нужно наверное чуть чуть больше аспектов когда
    // мазут спереди»): two oils barring crossings on easy and normal, one before.
    public static final DepthAct EASY = new DepthAct(5.0, 1.0, 2.6, 2, 11.0, true);
    public static final DepthAct NORMAL = new DepthAct(5.0, 1.0, 2.6, 2, 11.0, true);
    public static final DepthAct HARD = new DepthAct(3.2, 1.0, 2.0, 3, 6.0, false);
    /** The tunnels' real sprint-swim, corners and all, blocks a second: the hunted's fastest pace there. */
    public static final double SWIM = 3.3;

    /** The numbers for one of vanilla's difficulties by its id: 0 peaceful and 1 easy, 2 normal, 3 hard. */
    public static DepthAct of(int difficulty) {
        return difficulty >= 3 ? HARD : difficulty == 2 ? NORMAL : EASY;
    }

    /** The tunnels' chase by vanilla's difficulty id: on normal as on easy (the owner, 2026-11-22), hard as it was. */
    public static tremor.core.chase.ChasePace.Tuning pace(int difficulty) {
        return difficulty >= 3 ? tremor.core.chase.ChasePace.HARD : tremor.core.chase.ChasePace.EASY;
    }
}
