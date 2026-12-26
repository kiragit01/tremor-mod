package tremor.client.hollow;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import tremor.core.hearing.StepEcho;
import tremor.network.TremorHollowStatePayload;

import java.util.concurrent.ThreadLocalRandom;

/**
 * The echo in the hollow ({@link StepEcho}): the player's own steps again, behind them. In the silence there their own
 * are hardly heard ({@link tremor.client.sound.WorldSilence}), these are as loud as another player's would be. Only a
 * sound, only on this client: nothing hears it. Main thread only.
 */
public final class HollowEcho {
    private static final float VOLUME = 0.55f, LOWER = 0.92f;

    /** One of its steps: the silence leaves it alone. */
    public static final class Heard extends SimpleSoundInstance {
        Heard(StepEcho.Step<ResourceLocation> step) {
            super(SoundEvent.createVariableRangeEvent(step.sound()), SoundSource.PLAYERS, VOLUME, LOWER,
                    RandomSource.create(), step.x(), step.y(), step.z());
        }
    }

    private static StepEcho<ResourceLocation> echo;
    private static int event;
    private static long now;

    private HollowEcho() {
    }

    /** The player's own steps, as they sound. */
    public static void onPlaySound(PlaySoundEvent e) {
        SoundInstance sound = e.getOriginalSound();
        LocalPlayer player = Minecraft.getInstance().player;
        if (echo != null && player != null && sound.getSource() == SoundSource.PLAYERS && !(sound instanceof Heard)
                && sound.getLocation().getPath().endsWith("step")
                && player.distanceToSqr(sound.getX(), sound.getY(), sound.getZ()) < 1) {
            echo.took(sound.getLocation(), sound.getX(), sound.getY(), sound.getZ(), now);
        }
    }

    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        TremorHollowStatePayload state = ClientHollow.state();
        if (state == null || mc.player == null || mc.player.isDeadOrDying()) {
            echo = null;
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        now++;
        if (echo == null || event != state.event()) {
            event = state.event();
            echo = new StepEcho<>(ThreadLocalRandom.current(), now);
        }
        StepEcho.Step<ResourceLocation> step = echo.tick(now);
        if (step != null) {
            mc.getSoundManager().play(new Heard(step));
        }
    }
}
