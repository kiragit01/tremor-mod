package tremor.client.sound;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import tremor.Tremor;
import tremor.sound.TrialCue;

/**
 * One playing sound of the trial ({@link TrialCue}), in the variant the client has picked. Whatever it is, it never
 * starts or stops at once unless its own file does:
 * <ul>
 *   <li>a loop comes in from nothing and goes out to nothing over the cue's fade, and follows the loudness and pitch
 *   it is aimed at ({@link #aim}) at no more than that pace a tick (its player sets them every tick, by how near its
 *   thing is);</li>
 *   <li>every sound but a taking goes down with the screen as it goes black and comes back with it
 *   ({@link TrialSounds#place}): a move between the trial's places is made in the dark, and stops every sound;</li>
 *   <li>one let go before its end ({@link #end}, or after its {@code life}) fades over {@link TrialSounds#FADE}
 *   ticks;</li>
 *   <li>one heard from a place a set way off fades evenly to nothing at the cue's range (the engine's own falloff is
 *   off: the range is the cue's, in one place).</li>
 * </ul>
 * Main thread only.
 */
final class TrialSound extends AbstractTickableSoundInstance {
    /** The most a loop's pitch moves a tick. */
    private static final float PITCH_TURN = 0.02f;

    final TrialCue cue;
    final char variant;
    /** This playing's own share of the cue's loudness. */
    private final float loudness;
    /** Let go after this many ticks; 0: played out. */
    private final int life;
    /** The loudness aimed at and had (0..1), and the most it moves a tick; the pitch aimed at. */
    private float aim, gain, tone, turn;
    private int age;
    private boolean ending;
    /** Whether it is heard in the dark: the cue's own word, or its player's for now ({@link #dark}). */
    private boolean dark;

    /**
     * @param looping whether it loops (a loop starts silent and is aimed by its player)
     * @param at      where it is heard from, or null: all round the listener
     */
    TrialSound(TrialCue cue, char variant, boolean looping, Vec3 at, float loudness, float pitch, int life) {
        super(SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(Tremor.MODID, cue.event(variant))),
                SoundSource.valueOf(cue.mix.name()), SoundInstance.createUnseededRandom());
        this.cue = cue;
        this.variant = variant;
        this.loudness = loudness;
        this.life = life;
        this.looping = looping;
        this.delay = 0;
        this.relative = at == null;
        this.attenuation = Attenuation.NONE;
        if (at != null) {
            move(at);
        }
        this.tone = this.pitch = Mth.clamp(pitch, 0.5f, 2);
        this.aim = this.gain = looping ? 0 : 1;
        this.turn = 1f / Math.max(1, looping ? cue.fade : TrialSounds.FADE);
        this.dark = cue.dark;
        this.volume = level();
    }

    /** Where it is heard from now (a thing that moves while it sounds). */
    void move(Vec3 at) {
        x = at.x;
        y = at.y;
        z = at.z;
    }

    /** The loudness (0..1) and pitch it goes toward from now on. */
    void aim(double loudness, double pitch) {
        aim = (float) Mth.clamp(loudness, 0, 1);
        tone = (float) Mth.clamp(pitch, 0.5, 2);
    }

    /** Let go: it fades out over {@link TrialSounds#FADE} ticks (a loop no slower than that) and stops. */
    void end() {
        aim = 0;
        ending = true;
        turn = Math.max(turn, 1f / TrialSounds.FADE);
    }

    /**
     * Whether the screen's black leaves it be from now on. For a thing that is itself what darkens the screen (the
     * wave closing over the runner): it is at its loudest as the black falls, and its player lets it go.
     */
    void dark(boolean heard) {
        dark = heard;
    }

    /** How loud it is aimed to be (for the log). */
    float aimed() {
        return aim;
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        age++;
        gain += Mth.clamp(aim - gain, -turn, turn);
        pitch += Mth.clamp(tone - pitch, -PITCH_TURN, PITCH_TURN);
        if (gain <= 0 && (ending || looping && aim <= 0) || life > 0 && age >= life) {
            stop();
            return;
        }
        volume = level();
    }

    private float level() {
        float v = cue.volume * loudness * gain * TrialSounds.trim(cue);
        if (!dark) {
            v *= TrialSounds.place();
        }
        if (life > 0) {
            v *= Mth.clamp((life - age) / (float) TrialSounds.FADE, 0, 1);
        }
        if (cue.range > 0 && !relative) {
            Vec3 ear = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            v *= Mth.clamp(1 - (float) Math.sqrt(ear.distanceToSqr(x, y, z)) / cue.range, 0, 1);
        }
        return v;
    }
}
