package tremor.client.sound;

import java.lang.reflect.Field;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.client.event.sound.PlaySoundSourceEvent;
import net.minecraftforge.client.event.sound.PlayStreamingSourceEvent;
import net.minecraftforge.client.event.sound.SoundEngineLoadEvent;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;
import tremor.Tremor;
import tremor.network.TremorMimicPayload;

/**
 * The mimic's sounds ({@code tremor.entity.Mimic}): a sound it heard, played back from under the ground, lower (the
 * server's pitch) and muffled: through a low-pass filter (OpenAL EFX) on its own source, as if through the earth.
 * The source is let go of the filter when another sound starts on it. Without EFX it is only lower. Main thread for
 * {@link #accept}, the sound thread for the rest.
 */
public final class MimicSounds {
    /** The muffle: the share kept of its loudness, and of its high tones. */
    static final float GAIN = 0.9f, GAIN_HF = 0.06f;

    /** A sound played back: told from the rest as its source starts. */
    private static final class Played extends SimpleSoundInstance {
        Played(SoundEvent sound, float volume, float pitch, double x, double y, double z) {
            super(sound, SoundSource.HOSTILE, volume, pitch, SoundInstance.createUnseededRandom(), x, y, z);
        }
    }

    /** The sources that carry the muffle now. */
    private static final Set<Integer> MUFFLED = ConcurrentHashMap.newKeySet();
    private static int filter;
    private static long context;
    private static boolean noEfx;
    private static Field source;

    private MimicSounds() {
    }

    public static void accept(TremorMimicPayload p) {
        Minecraft.getInstance().getSoundManager().play(new Played(SoundEvent.createVariableRangeEvent(p.sound()),
                p.volume(), p.pitch(), p.x(), p.y(), p.z()));
    }

    /** Sound thread: a sound played back takes the muffle; any other sound starting on a muffled source lets it go. */
    public static void onSoundStarted(PlaySoundSourceEvent event) {
        started(event.getSound(), event.getChannel());
    }

    public static void onStreamStarted(PlayStreamingSourceEvent event) {
        started(event.getSound(), event.getChannel());
    }

    /** The engine was loaded anew: the filter is made again. */
    public static void onEngineLoaded(SoundEngineLoadEvent event) {
        context = 0;
        noEfx = false;
        MUFFLED.clear();
    }

    private static synchronized void started(SoundInstance sound, Channel channel) {
        boolean played = sound instanceof Played;
        if (channel == null || !played && MUFFLED.isEmpty()) {
            return;
        }
        int id = source(channel);
        if (id == 0) {
            return;
        }
        if (played && ready()) {
            AL10.alSourcei(id, EXTEfx.AL_DIRECT_FILTER, filter);
            MUFFLED.add(id);
        } else if (!played && MUFFLED.remove(id) && !noEfx) {
            AL10.alSourcei(id, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
        }
        AL10.alGetError(); // not to be taken for the engine's own
    }

    /** The OpenAL source of {@code channel}, or 0 if it is out of reach. */
    private static int source(Channel channel) {
        try {
            if (source == null) {
                try {
                    source = Channel.class.getDeclaredField("source");
                } catch (NoSuchFieldException e) {
                    source = Channel.class.getDeclaredField("f_83642_"); // a release's SRG name
                }
                source.setAccessible(true);
            }
            return source.getInt(channel);
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!noEfx) {
                Tremor.LOGGER.warn("Mimic: a sound's source is out of reach ({}), its sounds are only lower",
                        e.toString());
            }
            noEfx = true;
            return 0;
        }
    }

    /** Whether the filter is there for the current OpenAL context, made if not; false without EFX. */
    private static boolean ready() {
        if (noEfx) {
            return false;
        }
        long current = ALC10.alcGetCurrentContext();
        if (current == 0) {
            return false;
        }
        if (current == context) {
            return true;
        }
        if (!ALC10.alcIsExtensionPresent(ALC10.alcGetContextsDevice(current), "ALC_EXT_EFX")) {
            noEfx = true;
            return false;
        }
        AL10.alGetError();
        filter = EXTEfx.alGenFilters();
        EXTEfx.alFilteri(filter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
        EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, GAIN);
        EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, GAIN_HF);
        if (AL10.alGetError() != AL10.AL_NO_ERROR) {
            noEfx = true;
            Tremor.LOGGER.warn("Mimic: OpenAL EFX failed, its sounds are only lower");
            return false;
        }
        context = current;
        MUFFLED.clear();
        return true;
    }
}
