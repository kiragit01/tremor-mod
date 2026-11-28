package tremor.client.sound;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.loading.FMLPaths;
import tremor.Tremor;
import tremor.network.TremorCuePayload;
import tremor.sound.TrialCue;

/**
 * Plays the trial's sounds on this client ({@link TrialCue}, each a {@link TrialSound}): the cues the server sends
 * ({@link TremorCuePayload}) and those {@link TrialSoundscape} starts from what the client knows. Here too is what
 * the listener has chosen for themselves with {@code /tremor sound}: which variant of each cue plays and how loud
 * (kept in {@code config/tremor-trial-sounds.properties}, so a choice made by ear holds over a restart).
 * <p>
 * With the environment variable {@code TREMOR_CUE_LOG} naming a file, every cue played is written there with the game
 * time: the proof of a run's sound that needs no ears ({@code tools/sounds/cue_log.py} reads it).
 * Main thread only.
 */
public final class TrialSounds {
    /** A sound let go before its end fades over this many ticks. */
    static final int FADE = 8;

    private static final Map<TrialCue, Character> PICKS = new EnumMap<>(TrialCue.class);
    private static final Map<TrialCue, Float> TRIMS = new EnumMap<>(TrialCue.class);
    private static boolean loaded;
    /** What {@code /tremor sound play} started, to be let go by {@code stop}. */
    private static final List<TrialSound> TRIED = new ArrayList<>();
    /** How much of the place's sound is left by the screen's black, 0..1 ({@link TrialSoundscape} sets it). */
    private static float place = 1;
    private static PrintWriter log;
    private static boolean logAsked;
    private static long logStart;

    private TrialSounds() {
    }

    /** A word from the server: a cue to play, or what {@code /tremor sound} asks. */
    public static void accept(TremorCuePayload p) {
        TrialCue cue = TrialCue.values()[Mth.clamp(p.cue(), 0, TrialCue.values().length - 1)];
        switch (p.op()) {
            case TremorCuePayload.AT -> at(cue, new Vec3(p.x(), p.y(), p.z()), p.volume(), p.pitch());
            case TremorCuePayload.OWN -> own(cue, p.volume(), p.pitch(), p.arg());
            case TremorCuePayload.PICK -> {
                PICKS.put(cue, cue.variants.charAt(Mth.clamp(p.arg(), 0, cue.variants.length() - 1)));
                save();
                say(cue.id + ": variant " + pick(cue) + " of " + cue.variants);
            }
            case TremorCuePayload.TRIM -> {
                TRIMS.put(cue, Mth.clamp(p.volume(), 0, 2));
                save();
                say(cue.id + ": " + Math.round(trim(cue) * 100) + "% of its loudness");
            }
            case TremorCuePayload.TRY -> {
                // On the spot: all round the listener wherever its thing would be, in place of whatever was tried
                // before (so two variants are heard one after the other); a loop goes on, join after join, until
                // the next or until stop.
                char variant = p.arg() < 0 ? pick(cue) : cue.variants.charAt(Mth.clamp(p.arg(), 0, cue.variants.length() - 1));
                TRIED.forEach(TrialSound::end);
                TRIED.clear();
                TrialSound tried = start(new TrialSound(cue, variant, cue.loop, null, 1, 1, 0), "try", 1, 1);
                tried.aim(1, 1);
                TRIED.add(tried);
                say(cue.id + " " + variant + (cue.loop ? " (a loop: /tremor sound stop ends it)" : ""));
            }
            case TremorCuePayload.HUSH -> {
                TRIED.forEach(TrialSound::end);
                TRIED.clear();
            }
            case TremorCuePayload.LIST -> list();
            default -> {
            }
        }
    }

    /** A cue from a place, once; null if the place is out of its hearing. */
    public static TrialSound at(TrialCue cue, Vec3 at, float volume, float pitch) {
        if (cue.range > 0 && Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceTo(at) >= cue.range) {
            log("skip", cue.id + "." + pick(cue) + " out of hearing");
            return null;
        }
        return start(new TrialSound(cue, pick(cue), false, at, volume, pitch, 0), "play", volume, pitch);
    }

    /** A cue all round the listener, once. */
    public static TrialSound own(TrialCue cue, float volume, float pitch) {
        return own(cue, volume, pitch, 0);
    }

    /** {@link #own}, let go after {@code life} ticks (0: played out). */
    static TrialSound own(TrialCue cue, float volume, float pitch, int life) {
        return start(new TrialSound(cue, pick(cue), false, null, volume, pitch, life), "play", volume, pitch);
    }

    /** A cue's loop, begun silent: {@link TrialSoundscape} aims it. */
    static TrialSound loop(TrialCue cue, Vec3 at) {
        TrialSound sound = new TrialSound(cue, pick(cue), true, at, 1, 1, 0);
        Minecraft.getInstance().getSoundManager().play(sound);
        return sound;
    }

    private static TrialSound start(TrialSound sound, String how, float volume, float pitch) {
        log(how, String.format(Locale.ROOT, "%s.%c %s vol %.2f pitch %.2f", sound.cue.id, sound.variant, sound.isRelative()
                ? "own" : String.format(Locale.ROOT, "at %.1f %.1f %.1f", sound.getX(), sound.getY(), sound.getZ()),
                sound.cue.volume * volume * trim(sound.cue), pitch));
        Minecraft.getInstance().getSoundManager().play(sound);
        return sound;
    }

    /** The variant of a cue this listener plays. */
    static char pick(TrialCue cue) {
        load();
        Character picked = PICKS.get(cue);
        return picked != null && cue.variants.indexOf(picked) >= 0 ? picked : cue.pick;
    }

    /** How loud this listener has a cue, as a share of its own loudness. */
    static float trim(TrialCue cue) {
        load();
        return TRIMS.getOrDefault(cue, 1f);
    }

    static float place() {
        return place;
    }

    static void place(float left) {
        place = left;
    }

    // ---- the listener's choices, kept

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("tremor-trial-sounds.properties");
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Properties kept = new Properties();
        if (Files.isReadable(file())) {
            try (Reader in = Files.newBufferedReader(file())) {
                kept.load(in);
            } catch (IOException | IllegalArgumentException e) {
                Tremor.LOGGER.warn("Trial sounds: cannot read {} ({}); the cues play as they come", file(), e.toString());
            }
        }
        for (TrialCue cue : TrialCue.values()) {
            String variant = kept.getProperty(cue.id + ".variant", "");
            if (variant.length() == 1 && cue.variants.indexOf(variant.charAt(0)) >= 0) {
                PICKS.put(cue, variant.charAt(0));
            }
            try {
                TRIMS.put(cue, Mth.clamp(Float.parseFloat(kept.getProperty(cue.id + ".volume", "1")), 0, 2));
            } catch (NumberFormatException e) {
                // a line edited by hand into nonsense: the cue's own loudness
            }
        }
    }

    private static void save() {
        Properties kept = new Properties();
        for (TrialCue cue : TrialCue.values()) {
            if (pick(cue) != cue.pick) {
                kept.setProperty(cue.id + ".variant", String.valueOf(pick(cue)));
            }
            if (trim(cue) != 1) {
                kept.setProperty(cue.id + ".volume", String.valueOf(trim(cue)));
            }
        }
        try (Writer out = Files.newBufferedWriter(file())) {
            kept.store(out, "Tremor: the trial's sounds as this player chose them (/tremor sound variant|volume)");
        } catch (IOException e) {
            Tremor.LOGGER.warn("Trial sounds: cannot write {} ({})", file(), e.toString());
        }
    }

    private static void list() {
        int plain = 0;
        for (TrialCue cue : TrialCue.values()) {
            if (cue.variants.length() == 1 && trim(cue) == 1) {
                plain++;
                continue;
            }
            say(cue.id + ": " + pick(cue) + (cue.variants.length() > 1 ? " of " + cue.variants : "")
                    + (pick(cue) != cue.pick ? " (as built: " + cue.pick + ")" : "")
                    + (trim(cue) != 1 ? ", " + Math.round(trim(cue) * 100) + "%" : ""));
        }
        say(plain + " more cues have one variant and their own loudness");
    }

    private static void say(String text) {
        Minecraft.getInstance().gui.getChat().addMessage(Component.literal(text));
    }

    // ---- the log

    /** One line of the cue log, if one is kept: the game time, seconds since the log began, what, and of which cue. */
    static void log(String what, String text) {
        if (logging()) {
            Minecraft mc = Minecraft.getInstance();
            log.println(String.format(Locale.ROOT, "%d\t%.2f\t%s\t%s", mc.level == null ? -1 : mc.level.getGameTime(),
                    (System.nanoTime() - logStart) / 1e9, what, text));
        }
    }

    /** Whether a cue log is kept (opened when first asked). */
    static boolean logging() {
        if (!logAsked) {
            logAsked = true;
            String path = System.getenv("TREMOR_CUE_LOG");
            if (path != null && !path.isBlank()) {
                try {
                    log = new PrintWriter(Files.newBufferedWriter(Path.of(path)), true);
                    logStart = System.nanoTime();
                } catch (IOException | RuntimeException e) {
                    Tremor.LOGGER.warn("Trial sounds: cannot write the cue log {} ({})", path, e.toString());
                }
            }
        }
        return log != null;
    }
}
