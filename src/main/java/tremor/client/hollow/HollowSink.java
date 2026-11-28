package tremor.client.hollow;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraftforge.event.TickEvent;
import tremor.network.TremorHollowStatePayload;

/**
 * How deep the soft ground of the hollow (or the quicksand of an ambush, {@link #quicksand}) has the local player
 * (SPEC 9 phase 2: "Затягивание"), as the effects show it:
 * the {@link TremorHollowStatePayload#sink} the server sends a few times a second, eased once per client tick
 * ({@link SinkCurve#approach}) and interpolated between ticks, so that the darkness ({@link SinkOverlay}) and the
 * muffling and the pull's sound ({@code tremor.client.sound.HollowSounds}) neither step nor jump. It eases back to 0
 * when the player is out of the hollow or dead, and is 0 at once in a new client level. Main thread only.
 */
public final class HollowSink {
    private static final double TICK_SECONDS = 1.0 / 20;

    private static ClientLevel owner;
    private static double previous;
    private static double current;

    private HollowSink() {
    }

    /** Moves the shown sink toward the server's (toward 0 out of the hollow), unless the game is paused. */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != owner) {
            owner = mc.level;
            previous = 0;
            current = 0;
        }
        if (mc.isPaused()) {
            return;
        }
        LocalPlayer player = mc.player;
        TremorHollowStatePayload state = mc.level == null || player == null || player.isDeadOrDying() ? null
                : ClientHollow.state();
        previous = current;
        surface = Double.NaN;
        double sink = state != null ? state.sink() : mc.level == null || player == null || player.isDeadOrDying() ? 0
                : quicksand(player);
        current = SinkCurve.approach(current, sink, TICK_SECONDS);
    }

    /**
     * How deep the quicksand of an ambush (or of the swallow's look bog) has the local player
     * ({@code tremor.awakening.Quicksand}): while the ambush
     * they are the target of pulls them in, from the ground's top where they stepped in (its focus) down to the feet,
     * against the eye height of a standing player; 0 otherwise.
     */
    private static double quicksand(LocalPlayer player) {
        tremor.network.TremorAwakeningPayload ambush = tremor.client.awakening.ClientAwakening.state();
        tremor.network.TremorAwakeningPayload rise = tremor.client.awakening.ClientEmerge.state();
        double eye = player.getEyeHeight(net.minecraft.world.entity.Pose.STANDING);
        if (rise != null && tremor.core.shape.SwallowShape.isBog(rise.look())
                && player.getUUID().equals(rise.target())) {
            // Rising out of the bog: dark until the eyes are well out of it.
            return bog(rise.focus().y(), player, eye);
        }
        tremor.network.TremorPuddlePayload puddle = tremor.client.awakening.ClientPuddles.mine();
        if (puddle != null) {
            return bog(puddle.y(), player, eye);
        }
        if (ambush == null || !ambush.ambush() && !tremor.core.shape.SwallowShape.isBog(ambush.look())
                || ambush.phase() != tremor.network.TremorAwakeningPayload.Phase.SWALLOWING
                || !player.getUUID().equals(ambush.target())) {
            return 0;
        }
        // The bog: wholly dark a little before the eyes go under, so the block they go into is never seen lit.
        if (ambush.ambush()) {
            return tremor.hollow.level.SinkTracker.sink(ambush.focus().y(), player.getY(), eye);
        }
        return bog(ambush.focus().y(), player, eye);
    }

    /** A bog's sink, its surface {@code top} noted for {@link #black}. */
    private static double bog(double top, LocalPlayer player, double eye) {
        surface = top;
        return tremor.hollow.level.SinkTracker.sink(top + BOG_MARGIN, player.getY(), eye);
    }

    /** The surface of the bog the local player is going into or coming out of, NaN if none. */
    private static double surface = Double.NaN;

    /**
     * How black the screen is over everything (0..1) for eyes at {@code eyeY} (this frame's, so it never lags them):
     * wholly black once they are {@link #BLACK_FROM} over the bog's surface or lower, so the block they go into is
     * never seen lit from inside, none from {@link #BLACK_FROM} + {@link #BLACK_RAMP} up: about a quarter of a second
     * at the speed they sink or rise there. 0 without a bog.
     */
    public static double black(double eyeY) {
        if (Double.isNaN(surface)) {
            return 0;
        }
        return Math.max(0, Math.min(1, (surface + BLACK_FROM + BLACK_RAMP - eyeY) / BLACK_RAMP));
    }

    /** {@link #black}: wholly black this far over the surface (blocks), clear this much higher. */
    private static final double BLACK_FROM = 0.05, BLACK_RAMP = 0.22;

    /** How far over the bog's surface (blocks) the eyes are as the dark closes wholly. */
    private static final double BOG_MARGIN = 0.45;

    /** The shown sink as of the last client tick, 0..1. */
    public static double now() {
        return current;
    }

    /** The shown sink between the last two client ticks, 0..1. */
    public static double at(float partialTick) {
        return Mth.lerp(partialTick, previous, current);
    }
}
