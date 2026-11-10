package tremor.client.wasteland;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import tremor.core.shape.FrontField;
import tremor.network.TremorWastelandPayload;
import tremor.wasteland.Wasteland;

/**
 * The wasteland's event as the client knows it ({@link TremorWastelandPayload}): the wave for the deformation renderer
 * ({@link #frame}, a {@link FrontField} built the same way the server measures it), and the pull into the black water
 * while sinking ({@link #onPlayerTickPre}), done here because the player's motion is the client's.
 */
public final class WastelandGround {
    /** The scanned region follows the player once the player is this far from its centre. */
    private static final double FOLLOW = FrontField.SCAN_RADIUS - FrontField.VIEW_FAR;
    /** Pulled down toward this speed (blocks a tick), eased in over {@value #PULL_EASE_TICKS} ticks. */
    private static final double PULL_SPEED = 0.25;
    private static final int PULL_EASE_TICKS = 10;

    private static TremorWastelandPayload state = TremorWastelandPayload.INACTIVE;
    private static tremor.core.math.Vec3 anchor;
    private static int sinkTicks;
    /** The wave's own clock (game ticks), see {@link #clock}; NaN until the first frame of a wave. */
    private static double clock = Double.NaN;
    private static long clockNanos;
    /**
     * How much faster than real time the wave's clock may run to catch up: barely, since the steepest face already
     * rises nearly as fast as the pop check allows.
     */
    private static final double CATCH_UP = 1.04;

    private WastelandGround() {
    }

    public static void accept(TremorWastelandPayload payload) {
        state = payload;
        sinkTicks = 0;
    }

    /** The wave around the local player at {@code gameTime} (plus the partial tick), or null if there is none. */
    public static FrontField frame(double gameTime, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        TremorWastelandPayload s = state;
        if (!s.waving() || mc.player == null || mc.level == null || mc.level.dimension() != Wasteland.KEY) {
            anchor = null;
            clock = Double.NaN;
            return null;
        }
        Vec3 p = mc.player.getPosition(partialTick);
        // On the plain whatever the player does: falling into the pond does not move the scan down.
        tremor.core.math.Vec3 here = new tremor.core.math.Vec3(p.x, s.holeY(), p.z);
        if (anchor == null || anchor.distanceSquared(here) > FOLLOW * FOLLOW) {
            anchor = here;
        }
        return new FrontField(s.originX(), s.originZ(), s.dirX(), s.dirZ(), s.speed(), s.seed(),
                (clock(gameTime) - s.waveStart()) / 20.0, anchor, here);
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

    /** While sinking, nothing lifts the player: no jumping or swimming up. */
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (state.phase() == TremorWastelandPayload.SINKING && event.getEntity() instanceof LocalPlayer) {
            Input input = event.getInput();
            input.jumping = false;
        }
    }

    /** While sinking, the player is pulled down, the pull eased in so that nothing jerks. */
    public static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (state.phase() != TremorWastelandPayload.SINKING || !(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }
        sinkTicks++;
        double ease = Math.min(1, sinkTicks / (double) PULL_EASE_TICKS);
        ease = ease * ease * (3 - 2 * ease) * 0.5;
        Vec3 v = player.getDeltaMovement();
        double y = v.y + (-PULL_SPEED - v.y) * ease;
        player.setDeltaMovement(v.x * (1 - ease * 0.3), Math.min(v.y, y), v.z * (1 - ease * 0.3));
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        state = TremorWastelandPayload.INACTIVE;
        anchor = null;
    }
}
