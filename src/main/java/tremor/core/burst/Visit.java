package tremor.core.burst;

/**
 * The end of a node's burst (the owner, 2026-12-22: «вот прям с центра неба он опускается относительно быстро, потом плавно будто резинка
 * натянулась впритык игрока и потом обратно в небо ушло ... без ожидания на одной точке долго»; «именно кольца с глазами
 * будут в упор подлетать а не сердце архангела»): how the big creature ({@link Angel}) falls out of the middle of the sky
 * and stays high in it, while its rings ({@link Rings}) come on down as if on a rubber band, fast, then ever softer, to a
 * player's very eyes, and are snapped back up to it. Plain Java; blocks, and seconds from the moment the sky begins to light up.
 */
public final class Visit {
    /** It comes out of the light; its rings are nearest; the band pulls them away; it is gone. */
    public static final double DROPS = 0.9, LOW = 3.5, SNAPS = 3.8, GONE = 5.7;
    /** So near the eyes the rings' middle comes: the rim of the least of them is then right before the face. */
    static final double NEAR = 7.4;
    /** Down and up: near by it goes with the square of the time (blocks), and far off with its fourth power. */
    private static final double SOFT = 15, FALLS = 9, PULLS = 20, FLIES = 15;
    /** So many times as far off as its rings its body is, high up, and so lies within them to the eye; and where it stays. */
    private static final double ROUND = 3.8, STAYS = 90, PARTS = 20;

    private Visit() {
    }

    /** How far from the player's eyes the rings' middle is. */
    public static double rings(double s) {
        double t = (s - LOW) * (s - LOW);
        return NEAR + (s < LOW ? SOFT + FALLS * t : PULLS + FLIES * t) * t;
    }

    /** How high over the player's eyes its body is. */
    public static double body(double s) {
        double far = rings(s);
        return ROUND * far + (STAYS - ROUND * NEAR) * Math.exp((NEAR - far) / PARTS);
    }

    /** How much of its size it has, 0 to 1: up there it comes out of nothing and is gone into it. */
    public static double size(double s) {
        return NineWaves.smooth((s - DROPS) / 0.4) * NineWaves.smooth((GONE - s) / 0.4);
    }
}
