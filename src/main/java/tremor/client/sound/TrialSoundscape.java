package tremor.client.sound;

import java.util.Locale;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import tremor.Tremor;
import tremor.client.ClientBlackout;
import tremor.client.OilClient;
import tremor.client.depth.DepthClient;
import tremor.client.wasteland.BellyEndingClient;
import tremor.client.wasteland.WastelandGround;
import tremor.core.depth.DepthBody;
import tremor.core.depth.DepthChase;
import tremor.core.depth.DepthLunge;
import tremor.core.depth.DepthMotion;
import tremor.depth.Depth;
import tremor.item.TremorItems;
import tremor.network.TremorDepthPayload;
import tremor.network.TremorHuntPayload;
import tremor.network.TremorLairPayload;
import tremor.network.TremorOilPayload;
import tremor.network.TremorWastelandPayload;
import tremor.sound.TrialCue;
import tremor.wasteland.Wasteland;

/**
 * The trial as this client hears it, every client tick, from what the client already knows of it: the bed of each
 * place, the things that come by how near they are (the wave, the Depth's creature, the oil creature, a lair), the
 * player's own (the lamps, the crank, the heart), and the moments the client can time better than the
 * server because it draws them (the first frame's calls, the eye, the body going by, the lunge and its maw).
 * <p>
 * The loops are {@link Loop}s: each is aimed every tick at the loudness its thing has now ({@link TrialTone}) and
 * never jumps there ({@link TrialSound}); at most one of each plays. What happens once is started once: on an edge of
 * the client's state (a phase, a flag of a payload), or at its second of a scene, never again for the same one.
 * Everything of a place goes down with the screen as it goes black ({@link ClientBlackout}) and comes back with it, so
 * a move from place to place, made in the dark, cuts nothing.
 * <p>
 * Some things are told from the code that knows them, a line each: {@link #wave}, {@link #mass}, {@link #sear},
 * {@link #lair}, {@link #worldLair}.
 * Main thread only; registered by {@link #register}.
 */
public final class TrialSoundscape {
    /** A cue of a scene's timeline that the client learnt of this late is let pass (seconds). */
    private static final double LATE = 1.0;
    /** The oil's sinking is let go this many ticks after it began: before the move on into the Depth at 80. */
    // shortcut: Wasteland.SINK_TICKS (80) is not public; read it from the payload if that number is ever tuned.
    private static final int SINK_LIFE = 74;
    /** The sinking's own sound begins this many ticks after the head went under. */
    private static final int SINK_AFTER = 8;
    /** Under the oil the plain above is all but gone. */
    private static final double UNDER_OIL = 0.2;
    /** In air the water round the pocket is heard this much. */
    private static final double WATER_FROM_AIR = 0.25;
    /** The first frame's calls: when (seconds into the scene), and its bed's share while the eye stares. */
    private static final double FAR_CALL = 14, NEAR_CALL = 38.5, PASS_AFTER = 0.5, PASS_SWELL = 1.5, STARE_BED = 0.45;
    /**
     * The body going by is heard from much farther than the hunting head (its distance counted at this share): the
     * moray's flank passes tens of blocks off, and at the hunt's own law the pass was heard only for a moment (the
     * owner: too short, not stretched over the whole pass).
     */
    private static final double PASS_REACH = 0.35;
    /** The oil is unheard this many ticks after the cave's roof began to fall (the shaft is sealed at three seconds). */
    private static final double SEALED = 50;
    /** The oil's flinches are at least this far apart (ticks). */
    private static final int FLINCH_APART = 40;
    private static final String[] PHASES = {"none", "CALM", "WAVE", "SINKING", "CAUGHT"};

    /** A cue's loop on this client: started when it is first wanted, aimed every tick, left to fade when not. */
    private static final class Loop {
        final TrialCue cue;
        /** Its name in the cue log: the cue's, or a further take of it ({@link #TAKES}). */
        final String name;
        TrialSound sound;
        /** Ticks before a loop the engine would not play is tried again; whether it is logged as on. */
        int wait;
        boolean on;
        /** Whether the screen's black leaves it be for now (see {@link TrialSound#dark}). */
        boolean dark;

        Loop(TrialCue cue) {
            this(cue, cue.id);
        }

        Loop(TrialCue cue, String name) {
            this.cue = cue;
            this.name = name;
        }

        /** {@code loudness} 0..1 of the cue's own, {@code at} where it is heard from (null: all round). */
        void run(Minecraft mc, double loudness, double pitch, Vec3 at) {
            boolean wanted = loudness > 0.004 && (at != null || cue.range == 0);
            if (wanted != on) {
                on = wanted;
                TrialSounds.log(wanted ? "loop+" : "loop-", name + "." + TrialSounds.pick(cue));
            }
            if (wait > 0) {
                wait--;
            }
            if (sound != null && (sound.isStopped() || sound.variant != TrialSounds.pick(cue))) {
                if (!sound.isStopped()) {
                    sound.aim(0, pitch); // another variant picked: this one fades out under the new
                }
                sound = null;
            }
            if (wanted && sound == null && wait == 0) {
                sound = TrialSounds.loop(cue, at);
                if (!mc.getSoundManager().isActive(sound)) {
                    sound = null; // muted, or no channel free: not tried again every tick
                    wait = 40;
                } else {
                    TrialSounds.log("begin", name + "." + sound.variant);
                }
            }
            if (sound != null) {
                sound.aim(wanted ? loudness : 0, pitch);
                sound.dark(dark || cue.dark);
                if (at != null) {
                    sound.move(at);
                }
            }
        }

        /** Let go at once (a short fade), whatever it was aimed at: its thing is over. */
        void cut() {
            if (sound != null) {
                sound.end();
                sound = null;
            }
        }

        float aimed() {
            return sound == null ? 0 : sound.aimed();
        }
    }

    private static final Loop CALM = new Loop(TrialCue.PLAIN_CALM), WAVE_FAR = new Loop(TrialCue.WAVE_FAR),
            WAVE_NEAR = new Loop(TrialCue.WAVE_NEAR), CARPET = new Loop(TrialCue.CHAOS_FLOOR),
            LIGHT = new Loop(TrialCue.ABYSS_LIGHT), DEPTH_BED = new Loop(TrialCue.DEPTH_BED),
            TUNNEL_BED = new Loop(TrialCue.TUNNEL_BED), AIR_BED = new Loop(TrialCue.AIR_BED),
            CREATURE = new Loop(TrialCue.LEVIATHAN_NEAR), BEAM = new Loop(TrialCue.UV_BEAM),
            CRANK = new Loop(TrialCue.CRANK), INK = new Loop(TrialCue.INK_CREEP), OIL = new Loop(TrialCue.OIL_NEAR),
            SEAR = new Loop(TrialCue.OIL_SEAR), LAIR = new Loop(TrialCue.LAIR_BREATH), CHASE = new Loop(TrialCue.CHASE_BED),
            PASSING = new Loop(TrialCue.LEVIATHAN_PASS), FALTER = new Loop(TrialCue.LAMP_FALTER),
            HUNT = new Loop(TrialCue.HUNT_BED), RING = new Loop(TrialCue.EAR_RING),
            WORLD_LAIR = new Loop(TrialCue.LAIR_BREATH, "lair_breath+world");
    /** More takes of the body's passing loop, begun after the first ({@link TrialTone#PASS_TAKES}). */
    private static final Loop[] TAKES = {new Loop(TrialCue.LEVIATHAN_PASS, "leviathan_pass+1"),
            new Loop(TrialCue.LEVIATHAN_PASS, "leviathan_pass+2")};
    private static final Loop[] LOOPS = {CALM, WAVE_FAR, WAVE_NEAR, CARPET, LIGHT, DEPTH_BED, TUNNEL_BED, AIR_BED,
            CREATURE, BEAM, CRANK, INK, OIL, SEAR, LAIR, CHASE, PASSING, TAKES[0], TAKES[1], FALTER, HUNT, RING,
            WORLD_LAIR};
    /** A lair in the world sinks away no faster than this a tick (its share of the loudness) as it is won or left. */
    private static final double WORLD_LAIR_SINK = 0.01;

    /** Client ticks since the game began; the level the state below is of, and ticks in it. */
    private static int tick, inLevel;
    private static ClientLevel level;
    private static float place = 1;
    private static String part = "";
    // what is told from elsewhere, and the tick it was told at
    private static double waveAhead, waveRidge, lairRadius, lairBreath, lairFar;
    private static int waveTick = -100, searTick = -100, lairTick = -100;
    private static Vec3 searAt;
    private static float searLoud;
    private static TremorLairPayload lair;
    // a lair in the world: where it is heard from, the ear's way out of it, its stage, its breath; how loud it is now
    private static Vec3 worldLairAt;
    private static double worldLairOff, worldLairBreath, worldLairLoud;
    private static int worldLairStage, worldLairTick = -100;
    // the wasteland and the oil
    private static int phase, phaseAge, oilTicks;
    private static boolean inOil, sunk;
    // the Depth
    private static long scene = Long.MIN_VALUE, lunge = -1;
    private static int sceneDone, gulpIn, heartIn, flinched = -1000;
    private static boolean chasing, lungeWarned, mawShut, oilOn, held, shining, hadPlain, hadUv, plainLit, full, attack,
            lairNear;
    private static float spin;
    private static TrialSound warn;

    private TrialSoundscape() {
    }

    public static void register(IEventBus game) {
        game.addListener(TrialSoundscape::onClientTick);
        game.addListener(TrialSoundscape::onLoggingOut);
        game.addListener(TrialSoundscape::onPlaySound);
    }

    // ---- told from the code that knows

    /** The wave this frame: how far the listener is ahead of its crest, and how much of its ridge is left (0..1). */
    public static void wave(double ahead, double ridge) {
        waveAhead = ahead;
        waveRidge = ridge;
        waveTick = tick;
    }

    /**
     * Something vast going by unseen in the Depth's quiet (the events of {@code DepthQuietRenderer}: what hides the far
     * lights, what the small things flee, what makes the current), told every tick it is heard: the body's own
     * passing loop, lower ({@code pitch} under 1), from {@code at}. The loop's own sound swells and dies (it is all but
     * silent for its first two seconds, at its loudest from four to six and a half, and gone by ten, each divided by
     * the pitch), so whoever plays it begins it that long before its moment.
     */
    public static void mass(Vec3 at, double loud, double pitch) {
        massAt = at;
        massLoud = loud;
        massPitch = pitch;
        massTick = tick;
    }

    private static Vec3 massAt;
    private static double massLoud, massPitch = 0.72;
    private static int massTick = -100;

    /** The ultraviolet sears oil at {@code at} this tick, {@code loud} 0..1 by how much of it lies in the beam. */
    public static void sear(Vec3 at, float loud) {
        searAt = at;
        searLoud = loud;
        searTick = tick;
    }

    /**
     * A lair this client knows of, this tick: its stain's {@code radius} now and its breath (-1 drawn in to 1 let out).
     * The nearest one told is the one heard.
     */
    public static void lair(TremorLairPayload p, double radius, double breath) {
        Minecraft mc = Minecraft.getInstance();
        if (p.stage() < 1 || mc.player == null) {
            return; // a pool is silent
        }
        double far = Math.hypot(mc.player.getX() - p.x(), mc.player.getZ() - p.z()) - radius;
        if (lairTick != tick || far < lairFar) {
            lair = p;
            lairRadius = radius;
            lairBreath = breath;
            lairFar = far;
            lairTick = tick;
        }
    }

    /**
     * A lair in the world this client knows, alive (its heart in its socket, not spent), this tick: the {@code box} its
     * air fills, its heart's stage (0 asleep, up in its raid) and its stain's breath (-1 drawn in to 1 let out). Heard
     * from the point of the box nearest the ear: from below on the ground over it, all round inside it. The nearest one
     * told is the one heard.
     */
    public static void worldLair(AABB box, int stage, double breath) {
        Vec3 ear = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 at = new Vec3(Mth.clamp(ear.x, box.minX, box.maxX), Mth.clamp(ear.y, box.minY, box.maxY),
                Mth.clamp(ear.z, box.minZ, box.maxZ));
        // Out of it the most of the three ways, as the game's music is off by a lair (WorldLairClient.nearLair).
        double off = Math.max(Math.abs(ear.x - at.x), Math.max(Math.abs(ear.y - at.y), Math.abs(ear.z - at.z)));
        if (worldLairTick != tick || off < worldLairOff) {
            worldLairAt = at;
            worldLairOff = off;
            worldLairStage = stage;
            worldLairBreath = breath;
            worldLairTick = tick;
        }
    }

    // ---- the tick

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        tick++;
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) {
            reset(null);
            return;
        }
        if (mc.level != level) {
            reset(mc.level); // a move: the engine has stopped every sound; nothing of the old place is owed
        }
        Camera camera = mc.gameRenderer.getMainCamera();
        if (mc.isPaused() || !camera.isInitialized() || camera.getEntity() == null) {
            return; // nothing is heard from nowhere: the view is not set up in a level's first ticks
        }
        inLevel++;
        // The place's sound goes with the screen as it goes black and comes back with it, at most a tenth a tick: the
        // black is cleared at once when the player dies, the sound never.
        float left = player.isDeadOrDying() ? 0 : 1 - (float) ClientBlackout.opacity();
        place += Mth.clamp(left - place, -0.1f, 0.1f);
        TrialSounds.place(place);
        Vec3 ear = camera.getPosition();
        boolean wasteland = mc.level.dimension() == Wasteland.KEY, depth = DepthClient.here();
        boolean oil = OilClient.cameraInOil(camera);
        oil(player, oil, depth);
        wasteland(mc, ear, wasteland, oil);
        depth(mc, player, camera, ear, depth, oil);
        lairs(mc, ear, !wasteland && !depth);
        if (tick % 20 == 0 && TrialSounds.logging()) {
            state();
        }
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        reset(null);
    }

    /** A new level (or none): every loop is the engine's no more, every edge starts over. */
    private static void reset(ClientLevel to) {
        if (level != null) {
            mark(to == null ? "left" : "moved");
        }
        level = to;
        inLevel = 0;
        for (Loop loop : LOOPS) {
            if (loop.on) {
                TrialSounds.log("loop-", loop.name + "." + TrialSounds.pick(loop.cue) + " (the move)");
            }
            loop.sound = null;
            loop.on = false;
            loop.wait = 0;
        }
        phase = TremorWastelandPayload.NONE;
        inOil = sunk = chasing = oilOn = held = shining = hadPlain = hadUv = plainLit = full = attack = false;
        lairNear = false;
        worldLairLoud = 0; // nothing of the old place's lair is owed in the new one
        scene = Long.MIN_VALUE;
        lunge = -1;
        gulpIn = heartIn = 0;
        spin = 0;
        warn = null;
        part = "";
    }

    // ---- the oil, wherever it lies

    /** The head going under the oil and coming up out of it (not the tunnels' oil: that one takes). */
    private static void oil(LocalPlayer player, boolean in, boolean depth) {
        if (in == inOil) {
            oilTicks++;
            return;
        }
        if (inLevel > 5 && !depth && player.isAlive()) {
            if (in) {
                TrialSounds.own(TrialCue.OIL_PLUNGE, 1, 1);
            } else if (oilTicks >= 10 && place > 0.5f) {
                TrialSounds.own(TrialCue.OIL_SURFACE, 1, 1);
            }
        }
        inOil = in;
        oilTicks = 0;
    }

    // ---- the wasteland, and the belly's shore

    private static void wasteland(Minecraft mc, Vec3 ear, boolean here, boolean underOil) {
        TremorWastelandPayload shore = BellyEndingClient.light();
        TremorWastelandPayload s = shore != null ? shore : WastelandGround.state();
        int now = here && s.waving() ? s.phase() : TremorWastelandPayload.NONE;
        if (now != phase) {
            if (here || phase != TremorWastelandPayload.NONE) {
                mark("wasteland: " + PHASES[now] + (shore != null ? " (the belly's shore)" : ""));
            }
            if (now == TremorWastelandPayload.CAUGHT) {
                // The wall shuts over the head: its slam, and its roar gone under it.
                TrialSounds.own(TrialCue.WAVE_TAKE, 1, 1);
                WAVE_FAR.cut();
                WAVE_NEAR.cut();
                CARPET.cut();
            } else if (now == TremorWastelandPayload.SINKING) {
                TrialSounds.at(TrialCue.OIL_GRIP, mc.player.position(), 1, 1); // the bed gives way: the oil has them
            }
            phase = now;
            phaseAge = 0;
            sunk = false;
        } else {
            phaseAge++;
        }
        boolean on = now != TremorWastelandPayload.NONE;
        // Told every frame: a frame that takes up to half a second (the field scanned anew as the runner moves on)
        // must not let the wave's loops drop out and come back.
        boolean waving = on && shore == null && s.waveStart() >= 0 && tick - waveTick <= 10;
        double ahead = waving ? waveAhead : Double.POSITIVE_INFINITY, ridge = waving ? waveRidge : 0;
        if (now == TremorWastelandPayload.CAUGHT) {
            ridge = 0; // taken: nothing of it is heard after its slam
        }
        double near = TrialTone.waveNear(ahead) * ridge, under = underOil ? UNDER_OIL : 1;
        // The wave is what darkens the screen as it closes over the runner: it is loudest then, not dimmed with it.
        WAVE_FAR.dark = WAVE_NEAR.dark = CARPET.dark = now == TremorWastelandPayload.WAVE || now == TremorWastelandPayload.CAUGHT;
        // The wave is heard from where its crest is: behind the runner, through them as it passes, then ahead.
        Vec3 crest = null;
        if (waving) {
            double back = Mth.clamp(waveAhead, -16, 16) / Math.max(1e-9, Math.hypot(s.dirX(), s.dirZ()));
            crest = new Vec3(ear.x - s.dirX() * back, ear.y, ear.z - s.dirZ() * back);
        }
        // The calm's bed while it is calm (and on the belly's shore); the run's own from the moment the wave sets off
        // until the oil has them, sinking under the wave as it closes in.
        CALM.run(mc, now == TremorWastelandPayload.CALM ? under : 0, 1, null);
        CHASE.run(mc, now == TremorWastelandPayload.WAVE ? TrialTone.calmUnder(near) : 0, 1, null);
        WAVE_FAR.run(mc, TrialTone.waveFar(ahead) * ridge * under, 1, crest);
        WAVE_NEAR.run(mc, near * under, 1, crest);
        CARPET.run(mc, now == TremorWastelandPayload.WAVE ? TrialTone.carpet(ahead) * ridge : 0, 1, null);
        boolean lit = on && s.waveStart() >= 0;
        double grown = lit ? Mth.clamp((mc.level.getGameTime() - s.waveStart()) / 40.0, 0, 1) : 0;
        Vec3 light = lit ? new Vec3(s.holeX(), s.holeY() + 14, s.holeZ()) : null;
        LIGHT.run(mc, lit ? TrialTone.light(Math.hypot(ear.x - s.holeX(), ear.z - s.holeZ())) * grown * under : 0, 1, light);
        if (now == TremorWastelandPayload.SINKING && !sunk && (underOil && oilTicks >= SINK_AFTER || phaseAge >= 40)
                && phaseAge < SINK_LIFE - 24) {
            // Drawn down, a moment after the head went under (the plunge has its say first): its own sound to
            // silence, heard in the dark, let go before the move on.
            sunk = true;
            TrialSounds.own(TrialCue.OIL_SINK, 1, 1, SINK_LIFE - phaseAge);
        }
    }

    // ---- the Depth

    private static void depth(Minecraft mc, LocalPlayer player, Camera camera, Vec3 ear, boolean here, boolean underOil) {
        TremorDepthPayload state = DepthClient.state();
        TremorHuntPayload hunt = DepthClient.hunt();
        TremorOilPayload oil = DepthClient.oil();
        boolean on = here && state.active(), tunnels = on && state.tunnels() >= 0;
        boolean water = here && camera.getFluidInCamera() == FogType.WATER;
        double t = on ? DepthClient.time(0) : Double.NaN;
        boolean first = on && !tunnels && t < DepthMotion.END;
        if (here || !part.isEmpty()) {
            mark(!here ? "" : !on ? "depth: dark" : tunnels ? oil.collapse() >= 0 ? "depth: collapse" : "depth: tunnels"
                    : hunt.on() && hunt.lunge() >= 0 ? "depth: lunge" : state.chase() >= 0 ? "depth: chase"
                    : first ? "depth: first frame" : "depth: route");
        }

        // The chase: from its call as it sets off until the hole, or until it has them.
        boolean chase = on && !tunnels && state.chase() >= 0 && hunt.on() && hunt.lunge() < 0;

        // The beds: open water, the tunnels' water, and air wherever the head is out of it.
        double wet = water ? 1 : WATER_FROM_AIR;
        double stare = first && t >= DepthMotion.OPEN_AT && t < DepthMotion.LEAVE_AT ? STARE_BED : 1;
        double under = chase ? TrialTone.CHASE_UNDER : 1; // the hunt and its tension carry over the open water's bed
        // Not begun anew in the black that ends a run (the Depth's state is over then, before the move).
        DEPTH_BED.run(mc, here && !tunnels && (on || place > 0.5f) ? wet * stare * under : 0, 1, null);
        TUNNEL_BED.run(mc, tunnels ? wet : 0, 1, null);
        AIR_BED.run(mc, on && !water && !underOil ? 1 : 0, 1, null); // not in the dark of arrival, before there is water

        // The first frame: a call from the dark, a nearer one as it comes into sight, the eye, the body going by.
        // Placed by the player the scene is played round, not the camera (in a replay the one recorded, Subject).
        net.minecraft.world.entity.player.Player who = tremor.client.Subject.of(mc);
        if (first) {
            if (state.start() != scene) {
                scene = state.start();
                sceneDone = 0;
            }
            Vec3 hide = hide(DepthClient.pose(t, 0), who);
            if (due(0, t, FAR_CALL)) {
                Vec3 look = who.getLookAngle();
                double flat = Math.max(1e-6, Math.hypot(look.x, look.z));
                TrialSounds.at(TrialCue.LEVIATHAN_MOAN, ear.add(look.x / flat * 70, -12, look.z / flat * 70), 0.3f, 0.94f);
            }
            if (due(1, t, NEAR_CALL)) {
                TrialSounds.at(TrialCue.LEVIATHAN_MOAN, hide, 0.75f, 1);
            }
            if (due(2, t, DepthMotion.OPEN_AT)) {
                TrialSounds.at(TrialCue.EYE_OPEN, hide, 1, 1);
            }
        }
        // The body going by, for as long as its length passes: from the part of the hide nearest the player, as loud as
        // that is near, swelling in as it sets off and dying away as the tail's end draws off (and with the scene).
        Vec3 nearest = first ? hide(DepthClient.pose(t, 0), who) : null;
        double going = t - DepthMotion.LEAVE_AT - PASS_AFTER;
        double passing = nearest == null ? 0 : TrialTone.smooth(going / PASS_SWELL)
                * TrialTone.creature(ear.distanceTo(nearest) * PASS_REACH);
        // A vast mass passing far below in a quiet stretch (never while this body goes by): the same loop, lower.
        boolean mass = passing <= 0 && tick - massTick <= 1;
        PASSING.run(mc, mass ? massLoud : passing, mass ? massPitch : 1, mass ? massAt : passing > 0 ? nearest : null);
        for (int n = 0; n < TAKES.length; n++) {
            double take = going >= TrialTone.PASS_TAKES[n] ? passing : 0; // the owner, 2026-11-21: still short
            TAKES[n].run(mc, take, 1, take > 0 ? nearest : null);
        }
        if (passing > 0 && tick % 10 == 0) {
            TrialSounds.log("pass", String.format(Locale.ROOT, "t %.1f dist %.1f loud %.2f", t, ear.distanceTo(nearest), passing));
        }

        // The chase: its call as it sets off, itself by how near its head is, and the chase's tension all round.
        Vec3 head = new Vec3(hunt.x(), hunt.y(), hunt.z());
        if (chase && !chasing) {
            TrialSounds.at(TrialCue.LEVIATHAN_MOAN, head, 0.9f, 1.06f);
        }
        chasing = chase;
        CREATURE.run(mc, chase ? TrialTone.hunt(ear.distanceTo(head)) : 0, 1, chase ? head : null);
        HUNT.run(mc, chase ? water ? 1 : TrialTone.SHELTER_TENSION : 0, 1, null);

        // Out of bounds, it comes up from below: the warning from under the swimmer, its maw shutting behind them.
        long rising = on && hunt.on() ? hunt.lunge() : -1;
        if (rising != lunge) {
            lunge = rising;
            lungeWarned = mawShut = false;
            warn = null;
        }
        if (lunge >= 0) {
            double since = DepthClient.lungeTime(0);
            Vec3 below = who.getEyePosition().add(0, -24, 0);
            if (!lungeWarned) {
                lungeWarned = true;
                warn = since < LATE ? TrialSounds.at(TrialCue.LUNGE_WARN, below, 1, 1) : null;
            }
            if (warn != null && !warn.isStopped()) {
                warn.move(below);
            }
            if (!mawShut && since >= DepthLunge.WARN + DepthLunge.RISE && -DepthLunge.below(since) >= DepthLunge.SHUT_FROM) {
                mawShut = true;
                TrialSounds.own(TrialCue.MAW_SHUT, 1, 1);
            }
        }

        own(mc, player, here, on, water, oil);

        // The tunnels: the oil let loose, itself by how near, its bubbles, its flinch and its searing, the ink.
        boolean loose = tunnels && oil.on();
        Vec3 front = new Vec3(oil.x(), oil.y(), oil.z());
        if (loose && !oilOn) {
            TrialSounds.at(TrialCue.OIL_POUR, front, 1, 1);
        }
        oilOn = loose;
        // As the cave's roof comes down on the shaft the oil is shut under it: gone by the time it is sealed.
        double shut = oil.collapse() < 0 ? 1 : Mth.clamp(1 - (mc.level.getGameTime() - oil.collapse()) / SEALED, 0, 1);
        double near = loose ? TrialTone.oil(ear.distanceTo(front)) * shut : 0;
        // Through rock it is duller and lower.
        OIL.run(mc, near * (oil.inRock() ? 0.55 : 1), oil.inRock() ? 0.85 : 1, loose ? front : null);
        if (near > 0.05 && shut >= 1) {
            if (--gulpIn <= 0) {
                TrialSounds.at(TrialCue.OIL_GULP, front, (float) (0.5 + 0.5 * near), 0.9f + 0.2f * player.getRandom().nextFloat());
                gulpIn = TrialTone.gulpTicks(near) + player.getRandom().nextInt(60);
            }
        } else {
            gulpIn = 30;
        }
        boolean lit = loose && oil.held();
        if (lit && !held && tick - flinched > FLINCH_APART) {
            // Its flinch as the light finds it; not again for a light that wavers on and off its edge.
            flinched = tick;
            TrialSounds.at(TrialCue.OIL_RECOIL, front, 1, 1);
        }
        held = lit;
        boolean seared = here && tick - searTick <= 1 && searAt != null;
        SEAR.run(mc, seared ? searLoud : 0, 1, seared ? searAt : null);
        int inked = 0;
        double x = 0, y = 0, z = 0;
        long[] stains = tunnels ? oil.stains() : new long[0];
        for (int i = 0; i + 1 < stains.length; i += 2) {
            if (stains[i + 1] > mc.level.getGameTime()) {
                BlockPos rock = BlockPos.of(stains[i]);
                x += rock.getX() + 0.5;
                y += rock.getY() + 0.5;
                z += rock.getZ() + 0.5;
                inked++;
            }
        }
        Vec3 ink = inked == 0 ? null : new Vec3(x / inked, y / inked, z / inked);
        INK.run(mc, ink == null ? 0 : TrialTone.ink(inked) * Mth.clamp(1 - ear.distanceTo(ink) / 28, 0, 1), 1, ink);
    }

    /**
     * The player's own in the Depth: the lamps, the crank, the heart as the air runs out. No breath at a pocket: the
     * game's own sound of the head coming out of water says it (the owner).
     */
    private static void own(Minecraft mc, LocalPlayer player, boolean here, boolean on, boolean water,
                            TremorOilPayload oil) {
        boolean heard = here && inLevel > 20 && place > 0.5f && player.isAlive();
        boolean plain = here && player.getInventory().hasAnyMatching(s -> s.is(TremorItems.LAMP.get()));
        boolean uvLamp = here && player.getInventory().hasAnyMatching(s -> s.is(TremorItems.UV_LAMP.get()));
        if (heard && (plain && !hadPlain || uvLamp && !hadUv)) {
            TrialSounds.own(TrialCue.LAMP_TAKE, 1, 1);
        }
        hadPlain = plain;
        hadUv = uvLamp;
        // The plain lamp lights only in a hand: its switch as it comes to hand and as it leaves it.
        boolean lit = here && (player.getMainHandItem().is(TremorItems.LAMP.get()) || player.getOffhandItem().is(TremorItems.LAMP.get()));
        if (heard && lit != plainLit) {
            TrialSounds.own(TrialCue.LAMP_CLICK, lit ? 1 : 0.7f, lit ? 1 : 0.78f);
        }
        plainLit = lit;
        // Lit in the hand as the oil closes in behind, it sputters as loud as its beam is dimmed (DepthLampFalter).
        FALTER.run(mc, lit && heard ? Math.min(1, oil.falter() / 0.45) : 0, 1, null);

        float charge = oil.charge();
        boolean uv = on && oil.uv();
        if (uv != shining && heard) {
            if (uv) {
                TrialSounds.own(TrialCue.UV_ON, 1, 1);
            } else if (charge <= 0.001f) {
                TrialSounds.own(TrialCue.UV_DEAD, 1, 1);
            } else {
                TrialSounds.own(TrialCue.LAMP_CLICK, 0.6f, 0.85f);
            }
        }
        shining = uv;
        // Its note sags a little with the charge and falters in the last of it.
        BEAM.run(mc, uv ? charge < 0.2f && tick % 5 == 0 ? 0.6 : 1 : 0, 0.9 + 0.1 * charge, null);
        boolean cranking = here && Depth.cranking(player);
        boolean key = here && mc.screen == null && Depth.lampInHand(player) && mc.options.keyAttack.isDown();
        if (key && !attack && heard && on && !uv && charge < 0.05f && !cranking) {
            TrialSounds.own(TrialCue.UV_EMPTY, 1, 1);
        }
        attack = key;
        spin = Mth.clamp(spin + (cranking ? 0.08f : -0.12f), 0, 1);
        CRANK.run(mc, spin, 0.8 + 0.3 * spin, null);
        boolean wound = cranking && charge >= 0.999f;
        if (wound && !full && heard) {
            TrialSounds.own(TrialCue.UV_FULL, 1, 1);
        }
        full = wound;

        // Decompression sickness rings in the ears and pounds in the heart as the air running out does.
        double sick = here ? tremor.client.depth.DepthClient.bends() : 0;
        RING.run(mc, heard ? TrialTone.ring(sick) : 0, 1, null);
        double air = Math.min(player.getAirSupply() / (double) Math.max(1, player.getMaxAirSupply()), TrialTone.sickAir(sick));
        if (heard && water && air < TrialTone.HEART_FROM && !player.isCreative() && !player.isSpectator()) {
            if (--heartIn <= 0) {
                TrialSounds.own(TrialCue.HEART, (float) TrialTone.heart(air), 1);
                heartIn = TrialTone.heartTicks(air);
            }
        } else {
            heartIn = 0;
        }
    }

    /** Whether the first frame's cue {@code n}, due at {@code at} seconds, is to be played now: once, and not late. */
    private static boolean due(int n, double t, double at) {
        if (t < at || (sceneDone & 1 << n) != 0) {
            return false;
        }
        sceneDone |= 1 << n;
        return t < at + LATE;
    }

    /**
     * The point of the creature's hide nearest the player: its head's tip off its front, its tail's end once that has
     * gone by.
     */
    private static Vec3 hide(DepthChase.Pose pose, net.minecraft.world.entity.Entity player) {
        Vec3 p = player.position().add(0, player.getBbHeight() / 2, 0);
        double[] b = pose.body(p.x, p.y, p.z);
        if (b[0] < 0) {
            return new Vec3(pose.x(), pose.y(), pose.z());
        }
        // Along the body to its last whole slice short of the torn end, if the player is past it.
        double u = Math.min(b[0], DepthBody.LENGTH - 26), du = u - b[0];
        // Against the body as it is bent this frame; then across it, in from the player to its skin, out from its line.
        double v = b[1] - DepthClient.bendV()[(int) u], w = b[2] - DepthClient.bendW()[(int) u];
        double dw = w - DepthBody.centerW(u), r = Math.max(1e-6, Math.hypot(v, dw));
        double out = Math.max(0, DepthBody.outside(u, v, w)), py = v / r * out, pz = dw / r * out;
        double[] f = pose.f(), up = pose.up(), side = pose.side();
        return p.subtract(f[0] * du + up[0] * py + side[0] * pz, f[1] * du + up[1] * py + side[1] * pz,
                f[2] * du + up[2] * py + side[2] * pz);
    }

    // ---- a lair, in the ordinary world

    private static void lairs(Minecraft mc, Vec3 ear, boolean world) {
        boolean near = world && lair != null && tick - lairTick <= 2;
        double loud = near ? TrialTone.lair(Math.hypot(ear.x - lair.x(), ear.z - lair.z()), lairRadius, lair.stage(), lairBreath) : 0;
        if (near != lairNear) {
            lairNear = near;
            if (near) {
                mark("lair: stage " + lair.stage());
            }
        }
        LAIR.run(mc, loud, near ? TrialTone.lairPitch(lair.stage(), lairBreath) : 1, near ? new Vec3(lair.x(), lair.y(), lair.z()) : null);
        // A lair in the world breathes as this one does, quieter, over all its reach: inside it and as far out round
        // its mouth as the game's music is off by it (the owner, 2026-11-24: "может сделать слегка свои звуки на всей
        // дистанции логова"). Won, left or forgotten, it sinks away slowly from where it was last heard, not cut.
        double heard = world && tick - worldLairTick <= 2
                ? TrialTone.worldLair(worldLairOff, worldLairStage, worldLairBreath) : 0;
        worldLairLoud = Math.max(heard, worldLairLoud - WORLD_LAIR_SINK);
        WORLD_LAIR.run(mc, worldLairLoud, TrialTone.lairPitch(worldLairStage, worldLairBreath),
                worldLairLoud > 0 ? worldLairAt : null);
    }

    // ---- the game's own sounds: the oil bed's step, the cry at a taking

    /**
     * The oil bed's step comes from its block's sound type ({@link tremor.sound.TrialCues#OIL_STEP}) as the event of
     * the variant the cue was built with: the variant this listener picked plays in its place, as loud as they have
     * the cue. Written to the cue log like the rest. The player's own cry at the blow of a taking is not heard
     * ({@link #cry}).
     */
    private static void onPlaySound(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        if (sound != null && cry(sound)) {
            TrialSounds.log("skip", sound.getLocation().getPath() + " in the black of a taking");
            event.setSound(null);
            return;
        }
        TrialCue cue = TrialCue.OIL_STEP;
        if (sound == null || sound instanceof Step || !sound.getLocation().getNamespace().equals(Tremor.MODID)
                || !sound.getLocation().getPath().equals(cue.event(cue.pick))) {
            return;
        }
        char pick = TrialSounds.pick(cue);
        TrialSounds.log("step", cue.id + "." + pick);
        if (sound.resolve(Minecraft.getInstance().getSoundManager()) != null) {
            // What the game asked for, without what the event's own entry in sounds.json laid on it: the new one's
            // entry lays its own on again.
            var random = SoundInstance.createUnseededRandom();
            event.setSound(new Step(new net.minecraft.resources.ResourceLocation(Tremor.MODID, cue.event(pick)),
                    sound, sound.getVolume() / sound.getSound().getVolume().sample(random)
                    * TrialSounds.trim(cue), sound.getPitch() / sound.getSound().getPitch().sample(random)));
        }
    }

    /**
     * The game's own cry of the player at the blow that takes them, dealt under the black ({@code TrialRules.take}):
     * the taking's cue has said it, and nothing else is heard in that black. A death in the light (drowning) keeps
     * its cry.
     */
    private static boolean cry(SoundInstance sound) {
        String path = sound.getLocation().getPath();
        Minecraft mc = Minecraft.getInstance();
        return (path.startsWith("entity.player.hurt") || path.equals("entity.player.death"))
                && sound.getLocation().getNamespace().equals("minecraft") && TrialSounds.place() < 0.5f
                && mc.level != null && (mc.level.dimension() == Wasteland.KEY || DepthClient.here());
    }

    /** A step in the oil as this listener has it. */
    private static final class Step extends SimpleSoundInstance {
        Step(net.minecraft.resources.ResourceLocation event, SoundInstance asked, float volume, float pitch) {
            super(event, asked.getSource(), volume, pitch, SoundInstance.createUnseededRandom(), false, 0,
                    asked.getAttenuation(), asked.getX(), asked.getY(), asked.getZ(), asked.isRelative());
        }
    }

    // ---- the log

    /** The part of the trial the client is in, written to the cue log when it changes. */
    private static void mark(String now) {
        if (!now.equals(part) && !now.isEmpty()) {
            TrialSounds.log("mark", now);
        }
        part = now.startsWith("depth") || now.isEmpty() ? now : part;
    }

    /** Once a second, how loud each loop is aimed, and how much of the place's sound the black leaves. */
    private static void state() {
        StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "place %.2f", place));
        boolean any = false;
        for (Loop loop : LOOPS) {
            if (loop.on) {
                line.append(String.format(Locale.ROOT, " %s %.2f", loop.name, loop.aimed()));
                any = true;
            }
        }
        if (any) {
            TrialSounds.log("state", line.toString());
        }
    }
}
