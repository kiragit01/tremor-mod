package tremor.client.sound;

/**
 * How loud the trial's lasting sounds are by how near their things are, as plain functions of distance (no game
 * classes); {@link TrialSoundscape} plays by them. Each is 0 where the thing is out of hearing and 1 where it is at
 * its nearest, and goes between the two without a step, so a loudness that follows a moving thing never jumps.
 */
final class TrialTone {
    /** The wave is first heard this far behind (blocks ahead of its crest), and its far sound is whole from here in. */
    static final double WAVE_HEARD = 210, WAVE_FAR_FULL = 90;
    /** The wave's near sound comes in from here and is whole here: at the runner's back. */
    static final double WAVE_NEAR_FROM = 120, WAVE_NEAR_FULL = 26;
    /** Under the near sound the far one keeps this share of itself (its depth, under the roar). */
    static final double WAVE_FAR_UNDER = 0.5, WAVE_FAR_UNDER_AT = 30;
    /** The carpet of changing blocks the wave sends ahead of itself: heard under the feet from here, whole here. */
    static final double CARPET_FROM = 45, CARPET_FULL = 18;
    /** The run's bed keeps this share of itself under the wave at the runner's back. */
    static final double CALM_UNDER = 0.2;
    /** The light over the abyss: whole within this far, and this share of itself from where the wave begins. */
    static final double LIGHT_NEAR = 12, LIGHT_FAR = 170, LIGHT_FAR_SHARE = 0.12;
    /** The Depth's creature hunting: heard from this far, whole this near. */
    static final double CREATURE_HEARD = 80, CREATURE_FULL = 8;
    /** The Depth's creature hunting a swimmer: heard from this far, whole from the distance it keeps behind them. */
    static final double HUNT_HEARD = 160, HUNT_FULL = 22;
    /**
     * Under the chase the open water's bed draws back to this share (it shares the hunt's low register and drowned it),
     * and the chase's tension bed to this one while the swimmer breathes in a shelter's pocket.
     */
    static final double CHASE_UNDER = 0.5, SHELTER_TENSION = 0.35;
    /** The oil creature: heard from this far, whole this near. */
    static final double OIL_HEARD = 30, OIL_FULL = 4;
    /** Its bubbles break this often when it is first heard, and this often at its nearest (ticks). */
    static final int GULP_FAR = 200, GULP_NEAR = 70;
    /** A lair is heard this far beyond its black. */
    static final double LAIR_BEYOND = 40;
    /**
     * A lair in the world is heard this far out of the box its air fills, as far as the game's music is off by it
     * ({@link WorldSilence}), at this share of the home lair's loudness (the owner, 2026-11-24: "слегка").
     */
    static final double WORLD_LAIR_REACH = 24, WORLD_LAIR_SHARE = 0.5;
    /** The heart is heard from this share of the air left, beating this slow there and this fast with none (ticks). */
    static final double HEART_FROM = 0.3;
    static final int HEART_SLOW = 22, HEART_FAST = 11;
    /** The ink is at its loudest with this many blocks of rock being inked near. */
    static final int INK_FULL = 24;

    private TrialTone() {
    }

    /** 0 below 0, 1 above 1, eased between. */
    static double smooth(double v) {
        v = Math.max(0, Math.min(1, v));
        return v * v * (3 - 2 * v);
    }

    /** The wave's far sound, the listener {@code ahead} blocks ahead of its crest (or that far behind it). */
    static double waveFar(double ahead) {
        double a = Math.abs(ahead);
        return smooth((WAVE_HEARD - a) / (WAVE_HEARD - WAVE_FAR_FULL))
                * (1 - (1 - WAVE_FAR_UNDER) * smooth((WAVE_FAR_FULL - a) / (WAVE_FAR_FULL - WAVE_FAR_UNDER_AT)));
    }

    /** The wave's near sound. */
    static double waveNear(double ahead) {
        return smooth((WAVE_NEAR_FROM - Math.abs(ahead)) / (WAVE_NEAR_FROM - WAVE_NEAR_FULL));
    }

    /** The carpet's changing blocks under the feet. */
    static double carpet(double ahead) {
        return smooth((CARPET_FROM - Math.abs(ahead)) / (CARPET_FROM - CARPET_FULL));
    }

    /** What is left of the run's bed under the wave's near sound at {@code near} of its loudness. */
    static double calmUnder(double near) {
        return 1 - (1 - CALM_UNDER) * Math.max(0, Math.min(1, near));
    }

    /** The light over the abyss, {@code distance} blocks off across the plain. */
    static double light(double distance) {
        return LIGHT_FAR_SHARE + (1 - LIGHT_FAR_SHARE) * smooth((LIGHT_FAR - distance) / (LIGHT_FAR - LIGHT_NEAR));
    }

    /**
     * The creature's passing loop ({@code TrialCue.LEVIATHAN_PASS}) is one swell in a file of {@code PASS_FILE}
     * seconds, within 6 dB of its loudest from {@code PASS_LOUD_FROM} to {@code PASS_LOUD_TO} (measured on all three
     * variants); looped alone it died away while the long body still went by. More takes of it, each looping, begin
     * {@code PASS_TAKES} seconds after the first, so one of them is always that loud while the body is near.
     */
    static final double PASS_FILE = 14.5, PASS_LOUD_FROM = 3, PASS_LOUD_TO = 8.5;
    static final double[] PASS_TAKES = {4.7, 9.6};

    /** How many takes of the passing loop are at their loudest {@code s} seconds after the first began. */
    static int passLoud(double s) {
        int loud = 0;
        for (int n = -1; n < PASS_TAKES.length; n++) {
            double in = s - (n < 0 ? 0 : PASS_TAKES[n]);
            if (in >= 0 && in % PASS_FILE >= PASS_LOUD_FROM && in % PASS_FILE <= PASS_LOUD_TO) {
                loud++;
            }
        }
        return loud;
    }

    /**
     * The Depth's creature hunting, its head {@code distance} blocks off: quiet at the distance it keeps, and
     * swelling steeply as it closes, so the ear can tell the one from the other.
     */
    static double creature(double distance) {
        double near = smooth((CREATURE_HEARD - distance) / (CREATURE_HEARD - CREATURE_FULL));
        return near * near;
    }

    /**
     * The Depth's creature hunting a swimmer, its head {@code distance} blocks off: heard from the moment it sets off,
     * some seventy blocks behind, swelling as it closes, whole from the twenty or so it keeps. At {@link #creature}'s
     * law it was all but silent for the chase's first ten seconds and no louder than the open water's bed after (the
     * owner heard its call and then nothing).
     */
    static double hunt(double distance) {
        return smooth((HUNT_HEARD - distance) / (HUNT_HEARD - HUNT_FULL));
    }

    /**
     * The oil creature, its head {@code distance} blocks off: as the Depth's creature, well under its whole at the
     * ten blocks or so it keeps behind a swimmer, and swelling steeply inside that.
     */
    static double oil(double distance) {
        double near = smooth((OIL_HEARD - distance) / (OIL_HEARD - OIL_FULL));
        return near * near;
    }

    /** Ticks to its next bubble, at {@code near} of its loudness. */
    static int gulpTicks(double near) {
        return (int) Math.round(GULP_FAR + (GULP_NEAR - GULP_FAR) * Math.max(0, Math.min(1, near)));
    }

    /**
     * A lair, the listener {@code distance} blocks from its middle across the ground: whole on its black (of
     * {@code radius}), dying away over {@link #LAIR_BEYOND} blocks beyond it; louder the further it has grown; and
     * swelling and sinking with its stain's own breath ({@code breath} -1 drawn in to 1 let out).
     */
    static double lair(double distance, double radius, int stage, double breath) {
        double near = smooth(1 - (distance - radius) / LAIR_BEYOND);
        double grown = Math.min(1, 0.55 + 0.15 * stage);
        return near * grown * (0.7 + 0.3 * Math.max(-1, Math.min(1, breath)));
    }

    /**
     * A lair in the world, the listener {@code off} blocks out of the box its air fills (0 inside): whole inside it,
     * dying away over {@link #WORLD_LAIR_REACH} out of it; as the home lair by its heart's stage (0 asleep, up in its
     * raid) and breath, at {@link #WORLD_LAIR_SHARE} of it.
     */
    static double worldLair(double off, int stage, double breath) {
        return WORLD_LAIR_SHARE * smooth(1 - off / WORLD_LAIR_REACH) * lair(0, 0, stage, breath);
    }

    /** A lair's pitch: lower the further it has grown, a hair up and down with its breath. */
    static double lairPitch(int stage, double breath) {
        return 1.04 - 0.04 * Math.min(4, stage) + 0.03 * Math.max(-1, Math.min(1, breath));
    }

    /** Ticks from one heartbeat to the next with {@code air} of the breath left (a share, under {@link #HEART_FROM}). */
    static int heartTicks(double air) {
        double k = Math.max(0, Math.min(1, air / HEART_FROM));
        return (int) Math.round(HEART_FAST + (HEART_SLOW - HEART_FAST) * k);
    }

    /**
     * The breath as the heart hears it with decompression sickness at {@code sick} (0..1): whole until it is
     * {@link #HEART_SICK}, then as if running out, to none once whole; the heart pounds by the worse of the two.
     */
    static double sickAir(double sick) {
        return sick < HEART_SICK ? 1 : HEART_FROM * (1 - (sick - HEART_SICK) / (1 - HEART_SICK));
    }

    /** How loud the ears ring with decompression sickness at {@code sick}: from its first, whole by half of it. */
    static double ring(double sick) {
        double k = Math.max(0, Math.min(1, sick / 0.5));
        return k * k * (3 - 2 * k);
    }

    static final double HEART_SICK = 0.35;

    /** How loud a heartbeat is with {@code air} of the breath left: louder as it runs out. */
    static double heart(double air) {
        return 0.5 + 0.5 * (1 - Math.max(0, Math.min(1, air / HEART_FROM)));
    }

    /** The ink going over {@code blocks} blocks of rock near the listener. */
    static double ink(int blocks) {
        return Math.min(1, blocks / (double) INK_FULL);
    }
}
