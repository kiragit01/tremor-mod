package tremor.client.sound;

import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.sound.PlaySoundSourceEvent;
import net.minecraftforge.client.event.sound.PlayStreamingSourceEvent;
import net.minecraftforge.event.TickEvent;

/**
 * The first meeting's stop of time in the Depth heard ({@code tremor.client.depth.DepthStop}): every sound but the
 * menu's and the music slows and hushes with the run's time, as time eases (the server's), down to {@value #SLOW} of
 * its pitch and {@value #HUSH} of its loudness once time stands, and comes back with it. Through the engine's channels
 * as {@link WorldSilence} reaches them: a ticking sound, which the engine sets every tick from itself, is set again
 * after it every tick; one that does not tick is set while it plays and put back as time runs again; one starting
 * meanwhile starts so. (The world's own silence, {@link WorldSilence}, is never on in the Depth.) Main thread, but for
 * {@link #onSoundStarted} and {@link #onStreamStarted}.
 */
public final class StillSounds {
    /** How high and how loud the sounds are once time stands, shares of their own. */
    static final float SLOW = 0.5f, HUSH = 0.15f;
    /** The share of their pitch and loudness now (1 as ever); also read on the sound thread. */
    private static volatile float high = 1, loud = 1;

    private StillSounds() {
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        double pace = tremor.client.depth.DepthStop.pace();
        boolean was = loud < 1;
        high = (float) (SLOW + (1 - SLOW) * pace);
        loud = (float) (HUSH + (1 - HUSH) * pace);
        Map<SoundInstance, ChannelAccess.ChannelHandle> channels = loud < 1 || was ? WorldSilence.channels() : null;
        if (channels == null) {
            return;
        }
        int n = 0;
        for (Map.Entry<SoundInstance, ChannelAccess.ChannelHandle> entry : channels.entrySet()) {
            SoundInstance sound = entry.getKey();
            if (stilled(sound)) { // as time runs again, put back as the engine had it
                float volume = volume(sound), pitch = pitch(sound);
                entry.getValue().execute(channel -> {
                    channel.setVolume(volume);
                    channel.setPitch(pitch);
                });
                n++;
            }
        }
        if (loud <= HUSH + 1e-3 != stood || loud >= 1) { // for the report: as time stands, and as it runs again
            stood = loud <= HUSH + 1e-3;
            tremor.Tremor.LOGGER.info("Still sounds: {} sound(s) at {} of their pitch and {} of their loudness", n,
                    String.format(java.util.Locale.ROOT, "%.2f", high), String.format(java.util.Locale.ROOT, "%.2f", loud));
        }
    }

    private static boolean stood;

    /** Sound thread: a sound starting while time stands starts slowed and hushed. */
    public static void onSoundStarted(PlaySoundSourceEvent event) {
        start(event.getSound(), event.getChannel());
    }

    public static void onStreamStarted(PlayStreamingSourceEvent event) {
        start(event.getSound(), event.getChannel());
    }

    private static void start(SoundInstance sound, com.mojang.blaze3d.audio.Channel channel) {
        if (loud < 1 && sound != null && channel != null && stilled(sound)) {
            channel.setVolume(volume(sound));
            channel.setPitch(pitch(sound));
        }
    }

    private static boolean stilled(SoundInstance sound) {
        return sound.getSource() != SoundSource.MASTER && sound.getSource() != SoundSource.MUSIC;
    }

    /** The loudness the engine gives the sound ({@code SoundEngine.calculateVolume}), as time has it now. */
    private static float volume(SoundInstance sound) {
        float category = Minecraft.getInstance().options.getSoundSourceVolume(sound.getSource());
        return Mth.clamp(sound.getVolume() * category, 0, 1) * loud;
    }

    /** The pitch the engine gives the sound ({@code SoundEngine.calculatePitch}), as time has it now. */
    private static float pitch(SoundInstance sound) {
        return Mth.clamp(sound.getPitch(), 0.5f, 2) * high;
    }
}
