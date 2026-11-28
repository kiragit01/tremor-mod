package tremor.client.hollow;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.event.TickEvent;

/**
 * Stillness opens the eyes in the hollow: while the local player sneaks, or once they have stood still for
 * {@value #STILL_TICKS} ticks (within a quarter of a block, as the mire counts it), the black fog eases out to
 * {@link FogCurve#OPEN_FAR}, and back within half a second of walking on ({@link HollowFog#far}). The price is the
 * game's own: sneaking is slow against the clock, standing sinks. Eased both ways, never a jump. Render thread.
 */
public final class HollowSight {
    /** Standing this long (ticks) within {@value #STILL_DISTANCE} blocks opens the eyes. */
    static final int STILL_TICKS = 14;
    static final double STILL_DISTANCE = 0.25;
    /** How fast the view opens and closes again (time constants, seconds): closed again within about 0.5 s. */
    private static final double OPEN_SECONDS = 0.4, CLOSE_SECONDS = 0.15;

    private static double anchorX, anchorZ;
    private static int stillTicks;
    private static boolean wanted;
    private static double shown;
    private static long nanos;

    private HollowSight() {
    }

    /** Counts how long the player has stood still, and whether they sneak. */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || ClientHollow.state() == null || mc.isPaused()) {
            wanted = wanted && player != null && mc.isPaused();
            stillTicks = 0;
            return;
        }
        double dx = player.getX() - anchorX, dz = player.getZ() - anchorZ;
        if (dx * dx + dz * dz > STILL_DISTANCE * STILL_DISTANCE) {
            anchorX = player.getX();
            anchorZ = player.getZ();
            stillTicks = 0;
        } else {
            stillTicks++;
        }
        wanted = player.isShiftKeyDown() || stillTicks >= STILL_TICKS;
    }

    /** How open the eyes are this frame, 0..1, eased toward whether they should be. */
    static double open() {
        long now = System.nanoTime();
        double seconds = nanos == 0 ? 1 : Math.min(1, (now - nanos) / 1e9);
        nanos = now;
        double goal = wanted ? 1 : 0;
        shown += (goal - shown) * (1 - Math.exp(-seconds / (goal > shown ? OPEN_SECONDS : CLOSE_SECONDS)));
        return shown;
    }
}
