package tremor.client.wasteland;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import tremor.network.TremorBellyPayload;
import tremor.network.TremorWastelandPayload;
import tremor.wasteland.Wasteland;

/**
 * The belly's ending on the client ({@link TremorBellyPayload}): the light over the abyss on the calm shore (drawn by
 * {@link AbyssLight}, as in the wasteland's event), and at home the player lifted smoothly out of the oil, eased in and
 * slowing to a stop at the surface, done here because the player's motion is the client's.
 */
public final class BellyEndingClient {
    /** Risen at this speed (blocks a tick) at most, eased in over LIFT_EASE ticks, slowing over the last block. */
    private static final double LIFT_SPEED = 0.075;
    private static final int LIFT_EASE = 15;

    private static TremorBellyPayload state = TremorBellyPayload.INACTIVE;
    private static TremorWastelandPayload light;
    private static int liftTicks;

    private BellyEndingClient() {
    }

    public static void accept(TremorBellyPayload payload) {
        state = payload;
        liftTicks = 0;
        light = payload.phase() == TremorBellyPayload.SHORE ? new TremorWastelandPayload(TremorWastelandPayload.CALM,
                payload.time(), 0, 0, 0, 1, 0, 0, 0, 0, payload.x(), payload.y(), payload.z(),
                TremorWastelandPayload.LOOK_CHAOS, 8, 0.5, 0.5, TremorWastelandPayload.GROUND_PETALS) : null;
    }

    /** The light over the abyss as the wasteland's event would give it, or null when the ending has none. */
    public static TremorWastelandPayload light() {
        Minecraft mc = Minecraft.getInstance();
        return light != null && mc.level != null && mc.level.dimension() == Wasteland.KEY ? light : null;
    }

    public static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (state.phase() != TremorBellyPayload.RISE || !(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }
        liftTicks++;
        double ease = Math.min(1, liftTicks / (double) LIFT_EASE);
        ease = ease * ease * (3 - 2 * ease);
        double left = state.y() - player.getY();
        // Slowing over the last block to a stop at the surface, held there until the ground under is whole.
        double speed = Math.max(0, Math.min(LIFT_SPEED, left * 0.12)) * ease;
        Vec3 v = player.getDeltaMovement();
        player.setDeltaMovement(v.x * 0.5, speed, v.z * 0.5);
        player.resetFallDistance();
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        state = TremorBellyPayload.INACTIVE;
        light = null;
    }
}
