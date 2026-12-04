package tremor.core.lair;

import tremor.core.math.SeedMix;

/**
 * The far beat of a living lair (the owner, 2026-12-04, on «стук из-под земли: ночью и в пещерах, если логово ближе
 * примерно 300 блоков, изредка слышен далёкий удар сердца с его стороны»: «хорошая идея»): who hears it, how often,
 * how loud and from where. Pure numbers; {@code tremor.lair.FarBeat} plays it.
 */
public final class FarBeatRules {
    /** Within this many blocks of a lair's heart the beats come most often and are clearest. */
    public static final double NEAR = 100;
    /** Seconds between beats, on average, at {@link #NEAR} and at the reach. */
    public static final double NEAR_GAP = 45, FAR_GAP = 120;
    /** Never two beats closer than this (seconds). */
    public static final double MIN_GAP = 30;
    /** The beat is heard this many blocks from the head, along the straight line to the heart. */
    public static final double LEAD = 12;
    /** Its volume at {@link #NEAR} and at the reach (a variable-range sound 12 blocks off: some 0.53 and 0.11 of full). */
    public static final float NEAR_VOLUME = 1.6F, FAR_VOLUME = 0.45F;

    private FarBeatRules() {
    }

    /** Whether a player hears it at all: in the overworld, not a spectator, under the ground at any hour or out at night. */
    public static boolean hears(boolean overworld, boolean spectator, boolean underground, boolean night) {
        return overworld && !spectator && (underground || night);
    }

    /** Within this many blocks of its heart a lair beats no more for the player: near, it speaks for itself. */
    public static final double QUIET_NEAR = 48;

    /** Whether a lair leads the player from {@code distance} blocks off its heart: not inside it, not within 48 of the heart. */
    public static boolean leads(double distance, boolean insideIt) {
        return !insideIt && distance > QUIET_NEAR;
    }

    /** Whether it is held back: a creature awake near, or a raid on in a lair within the beat's reach (their own sounds). */
    public static boolean silenced(boolean creatureNear, boolean raidNear) {
        return creatureNear || raidNear;
    }

    /** Whether a heart {@code distance} blocks off is within {@code reach} (0: the beat is off). */
    public static boolean within(double distance, int reach) {
        return reach > 0 && distance <= reach;
    }

    /** 0 at {@link #NEAR} and closer, 1 at the reach. */
    private static double far(double distance, int reach) {
        return Math.max(0, Math.min(1, (distance - NEAR) / Math.max(1, reach - NEAR)));
    }

    /** The average gap (seconds) at {@code distance}. */
    public static double meanGap(double distance, int reach) {
        return NEAR_GAP + (FAR_GAP - NEAR_GAP) * far(distance, reach);
    }

    /** The gap (ticks) before the next beat, uneven by {@code seed}: 0.6 to 1.4 of the average, never under 30 s. */
    public static long gapTicks(double distance, int reach, long seed) {
        double u = (SeedMix.of(seed, 0xBEA7) >>> 11) * 0x1.0p-53;
        return Math.round(Math.max(MIN_GAP, meanGap(distance, reach) * (0.6 + 0.8 * u)) * 20);
    }

    /** Its volume: barely there at the reach, clear but far within {@link #NEAR}. */
    public static float volume(double distance, int reach) {
        return (float) (NEAR_VOLUME + (FAR_VOLUME - NEAR_VOLUME) * far(distance, reach));
    }

    /** Where it sounds: {@link #LEAD} blocks from the eye toward the heart (down into the ground as the line goes). */
    public static double[] source(double ex, double ey, double ez, double hx, double hy, double hz) {
        double dx = hx - ex, dy = hy - ey, dz = hz - ez, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double k = d < 1e-6 ? 0 : Math.min(LEAD, d) / d;
        return new double[]{ex + dx * k, ey + dy * k, ez + dz * k};
    }

    /** The compass side of {@code dx, dz} (Minecraft's: north is -z): one of the eight. */
    public static String compass(double dx, double dz) {
        String[] sides = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};
        double yaw = Math.toDegrees(Math.atan2(-dx, dz)); // as Minecraft's yaw: 0 south, 90 west
        return sides[(int) Math.floorMod(Math.round(yaw / 45), 8)];
    }

    /** Which way {@code dx, dz} is to one looking along {@code yawDegrees}: ahead, right, behind or left. */
    public static String relative(double dx, double dz, float yawDegrees) {
        double yaw = Math.toDegrees(Math.atan2(-dx, dz));
        double turn = ((yaw - yawDegrees) % 360 + 540) % 360 - 180; // -180..180, positive to the right
        return Math.abs(turn) <= 45 ? "ahead" : Math.abs(turn) >= 135 ? "behind" : turn > 0 ? "right" : "left";
    }
}
