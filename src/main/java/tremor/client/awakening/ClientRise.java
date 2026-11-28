package tremor.client.awakening;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.event.TickEvent;
import tremor.core.shape.SwallowShape;
import tremor.network.TremorAwakeningPayload;
import tremor.network.TremorAwakeningPayload.Phase;

/**
 * A victor taken by the bog rises out of it (the owner: as if pulled out of a puddle): the server put them into a pit
 * of quicksand under the swallow point as they came out of the hollow (the screen black), and once the hill's
 * settling starts (the screen back) their own client lifts them out, smoothly, at {@link #RATE}, up to the ground's
 * top; they may look round meanwhile. The server only lets them go once out. Nothing here moves anyone else, and the
 * server moves nobody: every player near sees the real body come up. Main thread only.
 */
public final class ClientRise {
    /** Blocks a tick: out of the pit's 2.4 blocks in about three seconds. */
    private static final double RATE = 0.04;

    /** The height the rise has reached, NaN when none runs. */
    private static double reached = Double.NaN;

    private ClientRise() {
    }

    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        TremorAwakeningPayload state = mc.level == null || player == null ? null : ClientEmerge.state();
        double top;
        if (state != null && SwallowShape.isBog(state.look()) && state.phase() == Phase.SETTLING
                && player.getUUID().equals(state.target()) && mc.level.getGameTime() >= state.phaseStart()) {
            top = state.focus().y();
        } else if (player != null && ClientPuddles.mine() != null && !tremor.client.ClientBlackout.dark()) {
            // Back after another outcome: out of the puddle once the screen is clear.
            top = ClientPuddles.mine().y();
        } else {
            reached = Double.NaN;
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        if (Double.isNaN(reached)) {
            reached = player.getY();
        }
        if (reached >= top) {
            // Out: held on the top until the pit under the feet is ground again (the server closes it once it sees
            // them out), so they never drop back into it.
            if (mc.level.getBlockState(net.minecraft.core.BlockPos.containing(player.getX(), top - 0.5,
                    player.getZ())).is(tremor.block.TremorBlocks.QUICKSAND.get()) && player.getY() < top) {
                player.setPos(player.getX(), top, player.getZ());
                player.setDeltaMovement(0, 0, 0);
            }
            return;
        }
        reached = Math.min(top, reached + RATE);
        // Set after this tick's own move (gravity pulls it back onto the pit's floor, which this lifts off again), so
        // the frames between ticks run from one height to the next.
        player.setPos(player.getX(), Math.max(player.getY(), reached), player.getZ());
        player.setDeltaMovement(0, 0, 0);
        player.resetFallDistance();
    }

    /** Whether the local player is rising out of the bog now. */
    public static boolean rising() {
        return !Double.isNaN(reached);
    }
}
