package tremor.client.wasteland;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.event.TickEvent;
import tremor.core.shape.FrontField;
import tremor.core.shape.FrontTrajectory;
import tremor.network.TremorWastelandPayload;
import tremor.wasteland.Wasteland;

/**
 * The wasteland's event as the client knows it ({@link TremorWastelandPayload}): the wave for the deformation renderer
 * ({@link #frame}, a {@link FrontField} built the same way the server measures it), and the pull into the black water
 * while sinking ({@link #onPlayerTickPre}), done here because the player's motion is the client's.
 */
public final class WastelandGround {
    /** The scan stays this far inside the terrain the client has loaded (blocks). */
    private static final double SCAN_MARGIN = 24;
    /** Pulled down toward this speed (blocks a tick), eased in over {@value #PULL_EASE_TICKS} ticks. */
    private static final double PULL_SPEED = 0.25;
    private static final int PULL_EASE_TICKS = 10;

    private static TremorWastelandPayload state = TremorWastelandPayload.INACTIVE;
    private static tremor.core.math.Vec3 anchor;
    private static int sinkTicks;
    /**
     * The calm's petals drifting in the air, as a share of their full rate: 1 while calm, thinning out to nothing over
     * {@value #PETALS_FADE_TICKS} ticks once the wave begins.
     */
    private static double calmLeft;
    private static final int PETALS_FADE_TICKS = 100;
    /** Petals a tick at the full rate (a handful a second), within this far around the player and this high. */
    private static final double PETALS_PER_TICK = 0.25, PETALS_REACH = 24, PETALS_HIGH = 10;
    /** The wave's own clock (game ticks), see {@link #clock}; NaN until the first frame of a wave. */
    private static double clock = Double.NaN;
    private static long clockNanos;
    /**
     * How much faster than real time the wave's clock may run to catch up: barely, since the steepest face already
     * rises nearly as fast as the pop check allows.
     */
    private static final double CATCH_UP = 1.04;
    /**
     * The wave as far as it is drawn whole where the terrain the client has loaded ends nearer (a short render
     * distance): the part past {@link #farFrom} is drawn by {@code tremor.client.render.WaveFar}; null otherwise.
     */
    private static FrontField far;
    private static double farFrom;
    /** Where the wave is drawn, eased after the server's reports. */
    private static final FrontTrajectory.Follower follower = new FrontTrajectory.Follower();
    /** The sleeping hills of the scene, and the scene they were placed for (its seed and hole). */
    private static tremor.core.shape.WaveHills hills;
    /** The last frame's hills, for the script's runner ({@link WastelandPilot}); null without them. */
    private static tremor.core.shape.WaveHills.Frame hillsNow;
    private static long hillsSeed;
    private static double hillsX = Double.NaN, hillsZ;
    /**
     * A sleeping hill's touch (the server's: it hurts and slows, {@code Wasteland}): the client throws its own player
     * off the hill, {@value #SHOVE} blocks a tick outward and {@value #HOP} up (the server never moves the player's body:
     * it jerks with lag), and holds its jumps for {@value #STUNNED_TICKS} ticks, the slowness's own time.
     */
    private static final double SHOVE = 0.45, HOP = 0.3;
    private static final int STUNNED_TICKS = 20;
    /** The last touch answered (game time), whether the throw is still to come, and until when jumps are held. */
    private static long touchSeen = -1, stunnedUntil = Long.MIN_VALUE;
    private static boolean shove;

    private WastelandGround() {
    }

    /** The wave past {@link #farFrom()} where the terrain loaded ends nearer than it is drawn, or null. */
    public static FrontField far() {
        return far;
    }

    /** From how far round the player {@link #far()} is drawn (blocks): nearer, the ground's copies show it. */
    public static double farFrom() {
        return farFrom;
    }

    /** The sleeping hills as last drawn (the wave swallowing them told), or null. */
    static tremor.core.shape.WaveHills.Frame hillsNow() {
        return state.waving() ? hillsNow : null;
    }

    /** The sleeping hills as placed for this run (where they stand asleep, how far they reach), or null. */
    static tremor.core.shape.WaveHills placed() {
        return state.waving() && hillsNow != null ? hills : null;
    }

    /** The event as the client last heard of it. */
    public static TremorWastelandPayload state() {
        return state;
    }

    public static void accept(TremorWastelandPayload payload) {
        boolean same = payload.phase() == state.phase();
        if (payload.touched() >= 0 && payload.touched() != touchSeen) {
            touchSeen = payload.touched();
            shove = true;
        }
        state = payload;
        follower.report(payload.travelled(), payload.speed(), payload.reportTime() / 20.0);
        if (!same) {
            // Reports of where the wave is come every few ticks in the same phase; only a new phase starts things.
            sinkTicks = 0;
            calmLeft = payload.phase() == TremorWastelandPayload.CALM ? 1 : Math.min(calmLeft, 1);
        }
    }

    /** The wave around the local player at {@code gameTime} (plus the partial tick), or null if there is none. */
    public static FrontField frame(double gameTime, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        TremorWastelandPayload s = state;
        far = null;
        if (!s.waving() || mc.player == null || mc.level == null || mc.level.dimension() != Wasteland.KEY) {
            anchor = null;
            clock = Double.NaN;
            follower.reset();
            return null;
        }
        Vec3 p = mc.player.getPosition(partialTick);
        // On the plain whatever the player does: falling into the pond does not move the scan down.
        tremor.core.math.Vec3 here = new tremor.core.math.Vec3(p.x, s.holeY(), p.z);
        if (anchor == null || anchor.distanceSquared(here) > FrontField.FOLLOW * FrontField.FOLLOW) {
            anchor = here;
        }
        // Nearer on a lower quality (the client config), never so near that the field's fading has no room.
        double reach = tremor.config.TremorConfig.CLIENT.wastelandReach(FrontField.MAX_SCAN_RADIUS);
        double radius = Math.max(FrontField.FOLLOW + FrontField.VIEW_BAND + 4, Math.min(reach,
                mc.options.getEffectiveRenderDistance() * 16 - SCAN_MARGIN));
        // The terrain loaded ends nearer than the wave is drawn (a short render distance): the ground's copies stand
        // whole up to their edge and the rest is drawn beyond it, so the wave is seen coming from as far as with the
        // terrain loaded (the owner, 2026-12-19: «я попробовал поиграть с меньшей прорисовкой чанков, и понял что в
        // пустоши эта лавина вообще нормально не рисуется и не понятно от чего убегать пока она совсем близко не
        // подойдет»: it rose out of the plain only some 80 blocks off at 8 chunks).
        boolean beyond = radius < reach - 1;
        // Before the wave starts the field is there with nothing raised, so its region is scanned by the time it comes.
        double time = clock(gameTime);
        double age = s.waveStart() < 0 ? -1 : (time - s.waveStart()) / 20.0;
        double travelled = s.waveStart() < 0 ? 0 : follower.at(time / 20.0);
        double holeX = s.waveStart() < 0 ? Double.NaN : s.holeX(), holeZ = s.waveStart() < 0 ? Double.NaN : s.holeZ();
        tremor.core.shape.WaveHills.Frame hillsFrame = hills(s, age);
        FrontField field = new FrontField(s.originX(), s.originZ(), s.dirX(), s.dirZ(), travelled, s.seed(), age, holeX,
                holeZ, s.look() == TremorWastelandPayload.LOOK_CHAOS, anchor, here, radius, true, hillsFrame, beyond);
        hillsNow = field.hills();
        if (beyond && s.waveStart() >= 0) {
            far = new FrontField(s.originX(), s.originZ(), s.dirX(), s.dirZ(), travelled, s.seed(), age, holeX, holeZ,
                    s.look() == TremorWastelandPayload.LOOK_CHAOS, anchor, here, reach, true, hillsFrame);
            farFrom = field.viewFar();
        }
        if (s.waveStart() >= 0) {
            WaveDread.frame(field, p.x, p.z, travelled);
        }
        return field;
    }

    /**
     * The sleeping hills this frame ({@link tremor.core.shape.WaveHills}), placed as the server placed them, from where
     * the player was when the wave came; null before the wave.
     */
    private static tremor.core.shape.WaveHills.Frame hills(TremorWastelandPayload s, double age) {
        if (s.waveStart() < 0 || s.hillWoke().length == 0) {
            return null;
        }
        if (hills == null || hillsSeed != s.seed() || hillsX != s.holeX() || hillsZ != s.holeZ()) {
            hills = new tremor.core.shape.WaveHills(s.seed(), s.originX() + s.dirX() * Wasteland.WAVE_BEHIND,
                    s.originZ() + s.dirZ() * Wasteland.WAVE_BEHIND, s.holeX(), s.holeZ());
            hillsSeed = s.seed();
            hillsX = s.holeX();
            hillsZ = s.holeZ();
        }
        return hills.frame(age, s.waveStart(), s.hillWoke(), s.hillAims());
    }

    /**
     * The level's game time made smooth for the wave: the client's game time is set from the server's now and then
     * and may step back or forward a tick, which would move a steep face a quarter of a block at once; this clock
     * never goes back and runs at most a little faster than real time to catch up, snapping only when far off.
     */
    private static double clock(double gameTime) {
        long now = System.nanoTime();
        double elapsed = clockNanos == 0 ? 0 : (now - clockNanos) / 5e7; // ticks of real time
        clockNanos = now;
        if (Double.isNaN(clock) || Math.abs(gameTime - clock) > 40) {
            clock = gameTime;
        } else {
            clock += Math.max(0, Math.min(gameTime - clock, elapsed * CATCH_UP));
        }
        return clock;
    }

    /** While sinking, nothing lifts the player: no jumping or swimming up; nor a moment after a hill's touch. */
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (event.getEntity() instanceof LocalPlayer p && (state.phase() == TremorWastelandPayload.SINKING
                || p.level().getGameTime() < stunnedUntil)) {
            Input input = event.getInput();
            input.jumping = false;
        }
    }

    /**
     * Before the wave a sparse drift of cherry petals in the still air around the player, at all heights up to
     * {@value #PETALS_HIGH} blocks, never thick enough to look like snowfall; it stops spawning as the wave begins and
     * the petals in the air live out their time. While sinking, the player is pulled down, the pull eased in so that
     * nothing jerks.
     */
    public static void onPlayerTickPre(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        if (!(event.player instanceof LocalPlayer player) || player.level().dimension() != Wasteland.KEY) {
            return;
        }
        if (state.phase() != TremorWastelandPayload.CALM && calmLeft > 0) {
            calmLeft = Math.max(0, calmLeft - 1.0 / PETALS_FADE_TICKS);
        }
        var random = player.getRandom();
        if (calmLeft > 0 && random.nextDouble() < PETALS_PER_TICK * calmLeft) {
            double a = random.nextDouble() * Math.PI * 2, r = Math.sqrt(random.nextDouble()) * PETALS_REACH;
            player.level().addParticle(net.minecraft.core.particles.ParticleTypes.CHERRY_LEAVES,
                    player.getX() + Math.cos(a) * r, player.getY() + 1 + random.nextDouble() * (PETALS_HIGH - 1),
                    player.getZ() + Math.sin(a) * r, 0, 0, 0);
        }
        if (shove) {
            throwOff(player);
        }
        if (state.phase() != TremorWastelandPayload.SINKING) {
            return;
        }
        sinkTicks++;
        double ease = Math.min(1, sinkTicks / (double) PULL_EASE_TICKS);
        ease = ease * ease * (3 - 2 * ease) * 0.5;
        Vec3 v = player.getDeltaMovement();
        double y = v.y + (-PULL_SPEED - v.y) * ease;
        player.setDeltaMovement(v.x * (1 - ease * 0.3), Math.min(v.y, y), v.z * (1 - ease * 0.3));
    }

    /**
     * Throws the player off the hill that touched them: outward from its middle (back along the run where none is
     * found under them), keeping a little of their own speed, with a hop; their jumps held a moment.
     */
    private static void throwOff(LocalPlayer player) {
        shove = false;
        stunnedUntil = player.level().getGameTime() + STUNNED_TICKS;
        tremor.core.shape.WaveHills.Frame f = hillsNow();
        int i = f == null ? -1 : f.touching(player.getX(), player.getZ());
        double ax = i >= 0 ? player.getX() - f.x(i) : -state.dirX(), az = i >= 0 ? player.getZ() - f.z(i) : -state.dirZ();
        double far = Math.hypot(ax, az);
        if (far < 1e-3) {
            ax = -state.dirX();
            az = -state.dirZ();
            far = Math.hypot(ax, az);
        }
        Vec3 v = player.getDeltaMovement();
        player.setDeltaMovement(v.x * 0.3 + ax / far * SHOVE, Math.max(v.y, HOP), v.z * 0.3 + az / far * SHOVE);
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        state = TremorWastelandPayload.INACTIVE;
        anchor = null;
        calmLeft = 0;
        // A game time of this world: kept, it held the jumps in a younger world until its clock passed it.
        stunnedUntil = Long.MIN_VALUE;
        touchSeen = -1;
        shove = false;
    }
}
