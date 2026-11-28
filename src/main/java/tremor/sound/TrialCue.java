package tremor.sound;

import java.util.Locale;

/**
 * Every sound of the trial (the shards' ritual, the wasteland, the Depth and its tunnels, the belly's ending, the way
 * home, the lair), each with what does not change from one playing to the next: whose mixer slider it is under, how
 * loud it is at its loudest, whether it is a loop, where it is heard from, and its variants.
 * <p>
 * A cue's sounds are {@code assets/tremor/sounds/trial/<name>_<variant>[take].ogg}, its events in sounds.json
 * {@code trial.<name>.<variant>}; both are made by {@code tools/sounds/synth_trial.py}, whose table of cues is this
 * one (the test checks sounds.json against it). The variants are different ideas of the same sound for the owner to
 * choose among by ear: {@link #pick} is the one played until a client picks another ({@code /tremor sound}).
 * <p>
 * The server starts a cue through {@link TrialCues} (one entry point for each event of the trial); the client's
 * {@code tremor.client.sound.TrialSoundscape} runs the loops and whatever follows from what the client already
 * knows, and {@code tremor.client.sound.TrialSounds} plays them all. No game classes here: the table is tested
 * against sounds.json without the game.
 */
public enum TrialCue {
    // ---- beds: the sound of a place, all round the listener
    /** The calm plain of the wasteland, and the belly's shore. */
    PLAIN_CALM("abcdef", 'd', loop(20), Mix.AMBIENT, 1.0f, At.OWN),
    /** The Depth's open water. */
    DEPTH_BED("abc", 'b', loop(20), Mix.AMBIENT, 0.8f, At.OWN),
    /** The water of the tunnels, shut in rock. */
    TUNNEL_BED("a", 'a', loop(20), Mix.AMBIENT, 0.9f, At.OWN),
    /** Air under rock: a shelter's pocket, the lamp room, the cave. */
    AIR_BED("a", 'a', loop(12), Mix.AMBIENT, 1.0f, At.OWN),

    // ---- the wasteland
    /**
     * The wave still far: from where its crest is, by how near it is. The wave's loops turn fast: their loudness is
     * a smooth law of its nearness already, and under the oil they are to be gone as the head goes under.
     */
    WAVE_FAR("abc", 'b', loop(6), Mix.HOSTILE, 1.0f, At.FREE),
    /** The wave at the runner's back. */
    WAVE_NEAR("abc", 'a', loop(6), Mix.HOSTILE, 1.0f, At.FREE),
    /** The ground under the feet turning into other blocks, in the carpet the wave sends ahead of itself. */
    CHAOS_FLOOR("abc", 'c', loop(6), Mix.HOSTILE, 0.65f, At.OWN),
    /** The light over the abyss, from the light. */
    ABYSS_LIGHT("abc", 'b', loop(12), Mix.AMBIENT, 1.0f, At.FREE),
    /** A step in the shallow oil: the oil bed's step sound, played by the game as any block's is. */
    OIL_STEP("abcdef", 'e', shot(4), Mix.PLAYERS, 1.0f, 16),
    /** The head going under the oil. */
    OIL_PLUNGE("abcdef", 'f', shot(1), Mix.PLAYERS, 0.75f, At.OWN),
    /** Drawn down through the oil into the dark, to silence. */
    OIL_SINK("abc", 'b', shot(1), Mix.PLAYERS, 0.8f, At.OWN, At.DARK),
    /** The head coming up out of the oil. */
    OIL_SURFACE("adef", 'd', shot(1), Mix.PLAYERS, 0.9f, At.OWN),
    /** Caught by the wave: the ground shut over the head. */
    WAVE_TAKE("adef", 'f', shot(1), Mix.HOSTILE, 1.0f, At.OWN, At.DARK),

    // ---- the ritual and the taking
    /** A shard given to the ground is answered from below. */
    RITUAL_SHARD("a", 'a', shot(1), Mix.HOSTILE, 1.0f, 32),
    /** The stillness falls. */
    RITUAL_HUSH("adef", 'e', shot(1), Mix.HOSTILE, 0.9f, At.OWN),
    /** The multitude rises far round the player. */
    RITUAL_CALL("a", 'a', shot(1), Mix.HOSTILE, 1.0f, 96),
    /** Two of the multitude become one. */
    RITUAL_JOIN("a", 'a', shot(1), Mix.HOSTILE, 1.0f, 64),
    /** The huge one that is left comes for its player. */
    RITUAL_ROAR("a", 'a', shot(1), Mix.HOSTILE, 1.0f, 96),
    /** The oil takes hold of the feet: the ritual's bog, the deep of a lair. */
    OIL_GRIP("a", 'a', shot(1), Mix.HOSTILE, 0.8f, 24),
    /** The ground swallows the one it will keep (the drafts' name: it was made for a mob kept in the belly). */
    BELLY_KEEP("abc", 'a', shot(1), Mix.HOSTILE, 1.0f, 32, At.DARK),

    // ---- the player's own
    /** A lamp taken up. */
    LAMP_TAKE("a", 'a', shot(1), Mix.PLAYERS, 0.9f, At.OWN),
    /** A lamp's switch: the plain lamp lit as it comes to hand and dark as it leaves it, the ultraviolet let go. */
    LAMP_CLICK("a", 'a', shot(1), Mix.PLAYERS, 0.9f, At.OWN),
    /** The ultraviolet struck. */
    UV_ON("adef", 'e', shot(1), Mix.PLAYERS, 0.9f, At.OWN),
    /** The ultraviolet shining. */
    UV_BEAM("abdef", 'd', loop(3), Mix.PLAYERS, 0.9f, At.OWN),
    /** Its charge gone while it shone. */
    UV_DEAD("a", 'a', shot(1), Mix.PLAYERS, 1.0f, At.OWN),
    /** Its key pressed with no charge left. */
    UV_EMPTY("a", 'a', shot(1), Mix.PLAYERS, 0.9f, At.OWN),
    /** Wound full. */
    UV_FULL("a", 'a', shot(1), Mix.PLAYERS, 0.8f, At.OWN),
    /** The crank wound. */
    CRANK("adefghi", 'h', loop(5), Mix.PLAYERS, 0.8f, At.OWN),
    /**
     * A breath drawn as the head comes out into a pocket's air: not played (the owner: the game's own sound of coming
     * up out of water is enough). Kept in its place: a cue's place is its number on the wire and its seed.
     */
    BREATH("a", 'a', shot(3), Mix.PLAYERS, 1.0f, At.OWN),
    /** The player's own heart, the air running out. */
    HEART("a", 'a', shot(1), Mix.PLAYERS, 1.0f, At.OWN),

    // ---- the Depth's creature
    /** Its call. */
    LEVIATHAN_MOAN("abcd", 'd', shot(1), Mix.HOSTILE, 1.0f, At.FREE),
    /** Its body going by, the whole of its length: looped, from the nearest part of its hide, by how near that is. */
    LEVIATHAN_PASS("abc", 'a', loop(10), Mix.HOSTILE, 1.0f, At.FREE),
    /** Its eye opening. */
    EYE_OPEN("abcdef", 'd', shot(1), Mix.HOSTILE, 1.0f, At.FREE),
    /** It hunting behind the swimmer, by how near it is. */
    LEVIATHAN_NEAR("a", 'a', loop(20), Mix.HOSTILE, 1.0f, At.FREE),
    /** A shelter eaten. */
    SHELTER_EATEN("a", 'a', shot(1), Mix.HOSTILE, 1.0f, 96),
    /** The warning as it comes up from below. */
    LUNGE_WARN("a", 'a', shot(1), Mix.HOSTILE, 1.0f, At.FREE),
    /** Its maw shut behind the swallowed. */
    MAW_SHUT("a", 'a', shot(1), Mix.HOSTILE, 1.0f, At.OWN, At.DARK),

    // ---- the tunnels
    /** The creature rams the wall behind the swimmer. */
    WALL_BLOW("ab", 'a', shot(1), Mix.HOSTILE, 1.0f, 64),
    /** The hole's mouth falls shut. */
    HOLE_SHUT("a", 'a', shot(1), Mix.BLOCKS, 1.0f, 32),
    /** The ink going over rock, from where it goes. */
    INK_CREEP("adef", 'd', loop(16), Mix.HOSTILE, 0.7f, At.FREE),
    /** The oil creature, by how near it is. */
    OIL_NEAR("abcdef", 'd', loop(16), Mix.HOSTILE, 1.0f, At.FREE),
    /** A great bubble breaking in it, now and then. */
    OIL_GULP("a", 'a', shot(3), Mix.HOSTILE, 0.9f, 40),
    /** It seared by the ultraviolet, from the seared place. */
    OIL_SEAR("a", 'a', loop(4), Mix.HOSTILE, 1.0f, At.FREE),
    /** It flinching as the light first finds it. */
    OIL_RECOIL("adefghjklm", 'm', shot(1), Mix.HOSTILE, 1.0f, 40),
    /** It let loose into the hole after the swimmer. */
    OIL_POUR("a", 'a', shot(1), Mix.HOSTILE, 1.0f, 64),
    /** An oil welling out to bar a crossing. */
    BAR_WELL("a", 'a', shot(1), Mix.HOSTILE, 1.0f, 48),
    /** The oil has the swimmer. */
    OIL_TAKE("a", 'a', shot(1), Mix.HOSTILE, 1.0f, At.OWN, At.DARK),
    /** The cave's roof comes down. */
    CAVE_COLLAPSE("a", 'a', shot(1), Mix.BLOCKS, 0.7f, 64),

    // ---- the belly's ending, home, the lair
    /** Something comes up out of the oil. */
    OIL_RISE("a", 'a', shot(1), Mix.BLOCKS, 0.9f, 24),
    /** The oil takes what was chosen. */
    OIL_SWALLOW("adef", 'e', shot(1), Mix.BLOCKS, 0.9f, 24),
    /** A rubble cache broken open. */
    CACHE_OPEN("a", 'a', shot(1), Mix.BLOCKS, 1.0f, 24),
    /** Into the light. */
    LIGHT_ENTER("a", 'a', shot(1), Mix.AMBIENT, 1.0f, At.OWN, At.DARK),
    /** The oil spreading over the ground from a middle. */
    STAIN_SPREAD("adef", 'f', shot(1), Mix.BLOCKS, 0.9f, 32),
    /** The oil drawing back into the ground. */
    STAIN_RECEDE("adef", 'd', shot(1), Mix.BLOCKS, 0.9f, 32),
    /** A lair, from its middle: swelled and sunk by the game with the stain's own breath. */
    LAIR_BREATH("ab", 'b', loop(20), Mix.HOSTILE, 1.0f, At.FREE),
    /** A lair grows a stage. */
    LAIR_GROW("a", 'a', shot(1), Mix.HOSTILE, 1.0f, 80),

    // ---- added later, at the end: a cue's place is its number on the wire
    /**
     * The run before the wave, all round the runner, under the wave's own loops: from the moment it sets off (the
     * petals flying ahead) until the oil has them. The owner's pick for it: the sound first made for the calm plain
     * (its variant c), not calm enough there.
     */
    CHASE_BED("a", 'a', loop(40), Mix.AMBIENT, 1.0f, At.OWN),
    /**
     * The plain lamp faltering as the oil closes in behind in the tunnels, fighting to stay lit: its buzz dropping out
     * and catching, sputters of crackle; as loud as its beam is dimmed this tick ({@code DepthLampFalter}).
     */
    LAMP_FALTER("a", 'a', loop(4), Mix.PLAYERS, 0.9f, At.OWN),
    /**
     * The Depth's chase, all round the swimmer under the creature's own loop: swelling in as it sets off, lower while
     * they breathe in a shelter's pocket, gone in the tunnels or once it has them (the owner heard its call and then
     * nothing). His own draft of a hunt's tension (the sound lab's hunt_1: two low notes a semitone apart beating, a
     * tritone under them, deep thumps in the ground).
     */
    HUNT_BED("a", 'a', loop(60), Mix.AMBIENT, 0.8f, At.OWN),
    /** The ears ringing, a swimmer in the Depth sick with decompression: as loud as how sick (the heart is HEART). */
    EAR_RING("a", 'a', loop(10), Mix.PLAYERS, 0.5f, At.OWN);

    /**
     * Variants that are no sound of their own but a mix of others, by {@code <cue>.<variant>}: each playing, the game
     * picks one of the listed variants' files at random ({@code tools/sounds/synth_trial.py} MIX writes their events).
     * The oil's flinch alternates a, e and h, the three the owner found nearest (2026-11-14: "может, их чередовать"),
     * each without the wet slap he heard behind them (j, k, l).
     */
    public static final java.util.Map<String, String> MIXES = java.util.Map.of("oil_recoil.m", "jkl");

    /** Where a cue is heard from ({@link #range}), and that it is heard in the dark. */
    private static final class At {
        /** All round the listener, wherever they are; and from a place, as loud as its player says. */
        static final int OWN = 0, FREE = -1;
        /** Heard in the dark too: a taking. Every other sound goes with the screen as it goes black. */
        static final boolean DARK = true;
    }

    /** Whose mixer slider a cue is under: the game's sound categories of these names. */
    public enum Mix { AMBIENT, HOSTILE, PLAYERS, BLOCKS }

    /** The lowercase name: of its files, its events, and in {@code /tremor sound}. */
    public final String id;
    /** Its variants' letters, and the one played by default. */
    public final String variants;
    public final char pick;
    /** How many takes each variant has (the game picks one at random each time). */
    public final int takes;
    public final boolean loop;
    /** A loop's fade in from nothing, and out to it (client ticks). */
    public final int fade;
    public final Mix mix;
    public final float volume;
    /**
     * Where it is heard from: 0 all round the listener; above 0 from its place, fading evenly to nothing that many
     * blocks away; below 0 from its place, as loud as whoever plays it says (the nearness is its own law).
     */
    public final int range;
    /** Whether it is heard in the dark (a taking). */
    public final boolean dark;

    TrialCue(String variants, char pick, int[] kind, Mix mix, float volume, int range) {
        this(variants, pick, kind, mix, volume, range, false);
    }

    TrialCue(String variants, char pick, int[] kind, Mix mix, float volume, int range, boolean dark) {
        this.id = name().toLowerCase(Locale.ROOT);
        this.variants = variants;
        this.pick = pick;
        this.loop = kind[0] == 1;
        this.takes = loop ? 1 : kind[1];
        this.fade = loop ? kind[1] : 0;
        this.mix = mix;
        this.volume = volume;
        this.range = range;
        this.dark = dark;
    }

    private static int[] loop(int fade) {
        return new int[]{1, fade};
    }

    private static int[] shot(int takes) {
        return new int[]{0, takes};
    }

    /**
     * The sound event of a variant, as its path in the mod's namespace ({@code trial.<name>.<variant>}); the picked
     * one's for a letter the cue does not have.
     */
    public String event(char variant) {
        return "trial." + id + "." + (variants.indexOf(variant) >= 0 ? variant : pick);
    }

    /** The cue of that name, or null. */
    public static TrialCue byId(String id) {
        for (TrialCue cue : values()) {
            if (cue.id.equals(id)) {
                return cue;
            }
        }
        return null;
    }
}
