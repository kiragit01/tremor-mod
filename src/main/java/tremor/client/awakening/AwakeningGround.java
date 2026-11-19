package tremor.client.awakening;

import net.minecraft.SharedConstants;
import tremor.core.shape.AwakeningField;
import tremor.core.shape.GroundField;
import tremor.core.shape.AwakeningParams;
import tremor.core.shape.AwakeningShape;
import tremor.core.shape.Ripple;
import tremor.core.shape.RippleParams;
import tremor.network.TremorAwakeningPayload;
import tremor.network.TremorAwakeningPayload.Phase;

import java.util.ArrayList;
import java.util.List;

/**
 * How the ground of the current Awakening moves this frame (SPEC 9, phase 1 in the real world), from what
 * {@link ClientAwakening} knows, for the deformation renderer:
 * <ul>
 *     <li>BUILDUP: the zone breathes ({@link AwakeningShape#breath}), each breath higher than the last as the build-up
 *     runs ({@link AwakeningShape#breathAmplitude}); every step sends a ring ({@link AwakeningShape#stepRipple});</li>
 *     <li>SWALLOWING: the breathing stays at its full height and the rings go on, and the hill rises at the focus
 *     ({@link AwakeningShape#hillPeak}); an ambush has none of it, its quicksand is real mud
 *     ({@code tremor.awakening.Quicksand});</li>
 *     <li>HOLLOW: for everyone left behind the hill that took the player and the ground settle back to smooth over
 *     {@link AwakeningParams#releaseSeconds}, as after an escape, and then nothing is left, as if nobody had been
 *     there;</li>
 *     <li>EMERGING and SETTLING (after a victory in the hollow, SPEC 9 "Победа"): the hill rises at the focus once
 *     more, quickly, with a ring bursting out from under it ({@link AwakeningShape#emergeRise}), to the height and the
 *     shape of the hill of the last frame of the swallowing, stands while the player is put into it, then settles
 *     slowly ({@link AwakeningShape#emergeSettle}), shaking dust off its flanks: the player comes out of it. It runs on
 *     this client's clock ({@link ClientEmerge}): for the victor it stands at its full height from the moment their
 *     client learns of it, in the dark after the move out of the hollow, and settles once their screen is clear; it
 *     runs to its end also after the server has ended the phase;</li>
 *     <li>over in the real world in the build-up or the swallowing (escape, or cancelled): the ground of the last
 *     frame settles over {@link AwakeningParams#releaseSeconds} ({@link AwakeningShape#release}) as the entity goes
 *     deep, instead of snapping flat. An emerging hill settles by itself.</li>
 * </ul>
 * The breathing keeps its rhythm across the phases: its clock runs from the start of the first phase this client saw
 * of the event (the build-up, unless it came near or joined later). Everything runs on the level's game time, like
 * the server's phases. Render thread only.
 */
public final class AwakeningGround {
    /** The shape of the ground, the same as the server's ({@code tremor.awakening.Awakening}). */
    static final AwakeningParams PARAMS = AwakeningParams.defaults();
    private static final double TICKS_PER_SECOND = SharedConstants.TICKS_PER_SECOND;
    /** Strength of the ring that bursts out from under the emerging hill: a heavy landing's. */
    static final double EMERGE_RING_STRENGTH = 3;
    /** Ticks the ring bursting out from under the emerging hill runs ({@link Ripple#active}), rounded up. */
    static final int EMERGE_RING_TICKS = (int) Math.ceil(AwakeningShape.stepRipple(PARAMS, EMERGE_RING_STRENGTH)
            .duration() * TICKS_PER_SECOND) + 1;

    /** Event whose breathing clock runs, and the game time it started at. */
    private static int clockEvent;
    private static boolean clocked;
    private static double breathStart;
    /** The Awakening as of the last frame it was known, kept to let its ground settle; null if none. */
    private static TremorAwakeningPayload last;
    private static List<ClientAwakening.StepRipple> lastRipples = List.of();
    /** Game time the settling started at; NaN while the Awakening is known. */
    private static double releaseStart = Double.NaN;
    /**
     * The field of the last frame whose hill swallows a player (or settles after taking one), or lets a victor out;
     * null if none.
     */
    private static AwakeningField swallowing;

    private AwakeningGround() {
    }

    /** {@code ground} if it is the field of a hill swallowing a player ({@link #frame}), else null. */
    public static AwakeningField swallowing(GroundField ground) {
        return ground != null && ground == swallowing ? swallowing : null;
    }

    /**
     * What the swallowed player sees inside the hill of the last frame ({@link tremor.core.shape.SwallowInside}), how
     * far into its swallowing (seconds since the hill began to rise; held once it settles) and the share of it shown:
     * 1, going down to 0 as the hill settles after the player was taken (or got away), so the paint heals as it
     * sinks. PLAIN when no hill swallows anybody (also its look).
     */
    private static int inside, look, blots, insideEvent;
    private static double insideSeconds, insideShare, insideProgress;

    /** The share of the swallowing that has passed (0..1; held once the hill settles, as the seconds are). */
    public static double insideProgress() {
        return insideProgress;
    }

    /** The id of the Awakening whose swallowing that is. */
    public static int insideEvent() {
        return insideEvent;
    }

    public static int inside() {
        return inside;
    }

    /** How that inside's paint comes ({@link tremor.core.shape.SwallowBlots}). */
    public static int blots() {
        return blots;
    }

    /** The look of that hill ({@link tremor.core.shape.SwallowShape}), as long as {@link #inside} is known. */
    public static int look() {
        return look;
    }

    public static double insideSeconds() {
        return insideSeconds;
    }

    public static double insideShare() {
        return insideShare;
    }

    /** Where that hill rises: the swallowed player's feet as the swallowing started. */
    public static tremor.core.math.Vec3 insideFocus() {
        return insideFocus;
    }

    private static tremor.core.math.Vec3 insideFocus = tremor.core.math.Vec3.ZERO;

    /**
     * The ground of the current Awakening at {@code gameTime} (the level's game time plus the partial tick), or null
     * if it does not move.
     */
    public static AwakeningField frame(double gameTime) {
        TremorAwakeningPayload emerging = ClientEmerge.state();
        if (emerging != null && tremor.core.shape.SwallowShape.isBog(emerging.look())) {
            puddle = emerging;
        } else if (emerging == null && puddle != null && puddle.phase() == Phase.SETTLING) {
            // The settling's clock is over on this client, the puddle drawing back still: it runs to its end.
            emerging = puddle;
        } else {
            puddle = null;
        }
        if (emerging != null) {
            // On this client's clock, to its end; it settles by itself, so nothing is kept to settle after it.
            last = null;
            lastRipples = List.of();
            releaseStart = Double.NaN;
            // The victor's screen comes back inside this hill: it is drawn whole as the one that took them was (the
            // review: its copies left their covered faces out again, the hollow blocks seen on the way in).
            inside = tremor.core.shape.SwallowInside.PLAIN;
            look = tremor.core.shape.SwallowShape.PLAIN;
            if (tremor.core.shape.SwallowShape.isBog(emerging.look())) {
                // Taken by the bog, the victor comes back out of a puddle of it (ClientRise), no hill: the puddle
                // spreads as the hill would rise (already spread for the victor, who learns of it in the dark),
                // holds while they rise, then draws back.
                look = emerging.look();
                insideFocus = emerging.focus();
                double from = ClientEmerge.riseStart();
                insideSeconds = Double.isNaN(from) ? 60 : (gameTime - from) / TICKS_PER_SECOND;
                double out = emerging.phase() == Phase.SETTLING ? (gameTime - emerging.phaseStart())
                        / TICKS_PER_SECOND - PUDDLE_HOLDS : 0;
                insideShare = Math.max(0, Math.min(1, 1 - out / PUDDLE_DRAWS_BACK));
                if (insideShare <= 0) {
                    puddle = null;
                }
                swallowing = null;
                return null;
            }
            swallowing = emerging(emerging, gameTime);
            return swallowing;
        }
        TremorAwakeningPayload state = ClientAwakening.state();
        if (state != null && state.phase() == Phase.HOLLOW && last != null && last.id() == state.id()) {
            // The player was taken: for everyone left behind the hill and the ground settle back to smooth.
            state = null;
        }
        double release = 1;
        List<ClientAwakening.StepRipple> ripples;
        if (state != null) {
            if (!clocked || clockEvent != state.id()) {
                clocked = true;
                clockEvent = state.id();
                breathStart = state.phaseStart();
            }
            if (state.phase() != Phase.BUILDUP && state.phase() != Phase.SWALLOWING) {
                // In the hollow: smooth at once, nothing settles. An emerging over on this client: it has settled.
                last = null;
                insideShare = 0;
                lastRipples = List.of();
                return null;
            }
            last = state;
            releaseStart = Double.NaN;
            ripples = ClientAwakening.ripples((long) Math.floor(gameTime));
            lastRipples = ripples;
        } else {
            if (last == null) {
                insideShare = 0; // nothing swallows anybody, no puddle: no bog to draw
                return null;
            }
            if (Double.isNaN(releaseStart)) {
                releaseStart = gameTime;
            }
            release = AwakeningShape.release(PARAMS, (gameTime - releaseStart) / TICKS_PER_SECOND);
            if (release <= 0) {
                reset();
                return null;
            }
            state = last;
            ripples = lastRipples;
        }
        swallowing = field(state, ripples, gameTime, release);
        return swallowing;
    }

    /** Game tick of the last heartbeat of the breathing mock. */
    private static long beat = Long.MIN_VALUE;

    /** A heartbeat under the swallowed player every 18 ticks (the warden's heart, quieter and lower). */
    private static void heartbeat(TremorAwakeningPayload state, double gameTime) {
        long tick = (long) Math.floor(gameTime);
        net.minecraft.client.multiplayer.ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null || tick - beat < 18 && tick >= beat) {
            return;
        }
        beat = tick;
        level.playLocalSound(state.focus().x(), state.focus().y(), state.focus().z(),
                net.minecraft.sounds.SoundEvents.WARDEN_HEARTBEAT, net.minecraft.sounds.SoundSource.HOSTILE, 1.0f,
                0.8f, false);
    }

    /**
     * A victor's puddle ({@link tremor.core.shape.SwallowShape#isBog}) holds this long (seconds) into the settling, while
     * they rise out of it, then draws back over this long.
     */
    private static final double PUDDLE_HOLDS = 3.5, PUDDLE_DRAWS_BACK = 2.5;
    /** The state of the puddle a victor rises out of, kept to let it draw back to its end; null if none. */
    private static TremorAwakeningPayload puddle;

    /** The look bog: the breathing of the ground dies away over this long (seconds) as the swallowing starts. */
    private static final double BOG_FADE = 0.6;

    /** Forgets everything, e.g. when the level changes. */
    public static void reset() {
        insideShare = 0;
        clocked = false;
        last = null;
        lastRipples = List.of();
        releaseStart = Double.NaN;
    }

    private static AwakeningField field(TremorAwakeningPayload state, List<ClientAwakening.StepRipple> ripples,
                                        double gameTime, double release) {
        inside = tremor.core.shape.SwallowInside.PLAIN;
        look = tremor.core.shape.SwallowShape.PLAIN;
        if (state.ambush()) {
            return null;
        }
        boolean swallowing = state.phase() == Phase.SWALLOWING;
        if (swallowing) {
            inside = state.inside();
            look = state.look();
            blots = state.blots();
            insideFocus = state.focus();
            insideEvent = state.id();
            // Held where it was once the hill settles, so that only the share takes the paint away.
            insideSeconds = ((release < 1 ? releaseStart : gameTime) - state.phaseStart()) / TICKS_PER_SECOND;
            insideProgress = phaseProgress(state, release < 1 ? releaseStart : gameTime);
            insideShare = release;
        }
        if (swallowing && tremor.core.shape.SwallowShape.isBog(state.look())) {
            // No hill: the ground stays as it lies (the player sinks into it, Quicksand) and its breathing dies away.
            release *= Math.max(0, 1 - (gameTime - state.phaseStart()) / TICKS_PER_SECOND / BOG_FADE);
            if (release <= 0) {
                return null;
            }
        }
        double progress = phaseProgress(state, gameTime);
        double amplitude = swallowing ? PARAMS.breathEnd() : AwakeningShape.breathAmplitude(PARAMS, progress);
        double breath = AwakeningShape.breath(amplitude, PARAMS.breathPeriod(),
                (gameTime - breathStart) / TICKS_PER_SECOND);
        double hill = swallowing && !tremor.core.shape.SwallowShape.isBog(state.look())
                ? AwakeningShape.hillPeak(PARAMS, progress) : 0;
        List<AwakeningField.Ring> rings = new ArrayList<>(ripples.size());
        for (ClientAwakening.StepRipple ripple : ripples) {
            RippleParams params = AwakeningShape.stepRipple(PARAMS, ripple.strength());
            double age = (gameTime - ripple.gameTime()) / TICKS_PER_SECOND;
            if (Ripple.active(params, age) && params.amplitude() > 0) {
                rings.add(new AwakeningField.Ring(ripple.position(), age,
                        params.withAmplitude(params.amplitude() * release)));
            }
        }
        if ((state.look() == tremor.core.shape.SwallowShape.FLESH
                || state.inside() == tremor.core.shape.SwallowInside.FLESH) && swallowing) {
            // The breathing mock: the hill swells and squeezes in pulses, a heartbeat under the player (the flesh
            // inside breathes as well).
            double seconds = (gameTime - state.phaseStart()) / TICKS_PER_SECOND;
            hill *= 1 + 0.18 * Math.sin(seconds * 2 * Math.PI * 1.1);
            heartbeat(state, gameTime);
        }
        return new AwakeningField(PARAMS, state.center(), state.radius(), breath * release,
                PARAMS.breathEnd() * release, state.focus(), hill * release, 0, rings, AwakeningGround::swell,
                state.look());
    }

    /**
     * The swells of the breathing at a voxel ({@link AwakeningShape#swell}), worked out once and remembered (the noise
     * was a fifth of the renderer's time in a zone); by the voxel the point lies in, they change little within one.
     * Forgotten once more than {@value #MAX_SWELLS} are remembered.
     */
    private static double swell(double x, double y, double z) {
        long key = tremor.core.math.VoxelPos.pack((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        double s = SWELLS.get(key);
        if (Double.isNaN(s)) {
            if (SWELLS.size() >= MAX_SWELLS) {
                SWELLS.clear();
            }
            s = AwakeningShape.swell(x, y, z);
            SWELLS.put(key, s);
        }
        return s;
    }

    private static final int MAX_SWELLS = 1 << 18;
    private static final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap SWELLS =
            new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();

    static {
        SWELLS.defaultReturnValue(Double.NaN);
    }

    /**
     * The hill a victor comes out of at the focus, as high as {@link ClientEmerge#peak} says this frame, with a ring of
     * strength {@link #EMERGE_RING_STRENGTH} bursting out from under it as it starts to rise (none on the victor's
     * client, which never sees it rise). Only the ground around the focus moves, so only that is scanned: a zone of
     * radius 0 there, which the ring's reach widens ({@link AwakeningField#reach}). No breathing. Also while it stands
     * (on the victor's client from the moment it is learnt, in the dark), so that its ground is scanned and baked
     * before the screen comes back.
     */
    private static AwakeningField emerging(TremorAwakeningPayload state, double gameTime) {
        double hill = ClientEmerge.peak(gameTime);
        double speed = ClientEmerge.speed(gameTime);
        double riseStart = ClientEmerge.riseStart();
        RippleParams burst = AwakeningShape.stepRipple(PARAMS, EMERGE_RING_STRENGTH);
        double age = (gameTime - riseStart) / TICKS_PER_SECOND;
        List<AwakeningField.Ring> rings = Ripple.active(burst, age)
                ? List.of(new AwakeningField.Ring(state.focus(), age, burst))
                : List.of();
        return new AwakeningField(PARAMS, state.focus(), 0, 0, 0, state.focus(), hill, speed, rings);
    }

    /**
     * Share of the phase that has passed at {@code gameTime}, 0..1 (0 for an open-ended phase); the same as
     * {@link ClientAwakening#progress}, but also for the settling state, which {@link ClientAwakening} has dropped.
     */
    private static double phaseProgress(TremorAwakeningPayload state, double gameTime) {
        if (state.phaseTicks() <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(1, (gameTime - state.phaseStart()) / state.phaseTicks()));
    }
}
