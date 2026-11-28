package tremor.client.hollow;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import tremor.Tremor;
import tremor.config.TremorConfig;
import tremor.core.shape.HollowShape;
import tremor.hollow.HollowDimension;
import tremor.network.TremorHollowDrawnPayload;
import tremor.network.TremorHollowStatePayload;
import tremor.network.TremorNetwork;

/**
 * Client view of the hollow the local player is in (SPEC 9, phase 2): the last {@link TremorHollowStatePayload}.
 * Read by the effects inside the hollow (the node's pulse, the moving walls, the heartbeat, the pull of the ground).
 * Main thread only; dropped on logout, when the client level changes and when the server says the player left.
 */
public final class ClientHollow {
    private static ClientLevel owner;
    private static TremorHollowStatePayload state;
    /** Whether a hollow has been heard of in this level: the server sends the first state once its level plays. */
    private static boolean heardOf;
    /** Event of {@link #widest}, kept after the state is dropped (its ground settles on). */
    private static int widestEvent;
    /** Widest closing radius sent for {@link #widestEvent}: where its closing started; NaN if none. */
    private static double widest = Double.NaN;
    /** Whether the server was told that this level of the hollow is drawn ({@link #onClientTick}). */
    private static boolean toldDrawn;
    /** Client ticks the hollow has looked drawn in a row; the server is told after {@value #DRAWN_TICKS}. */
    private static int drawnTicks;
    /**
     * The look must hold this long: a section meshed before its chunk came is meshed empty, and the chunk's own mesh
     * is queued a frame after it comes.
     */
    private static final int DRAWN_TICKS = 10;
    /** Client ticks in this level of the hollow before the server was told it is drawn: a warning says what is missing. */
    private static int waitedTicks;

    private ClientHollow() {
    }

    public static void accept(TremorHollowStatePayload payload) {
        adopt(Minecraft.getInstance().level);
        if (!payload.active()) {
            if (state != null && state.event() == payload.event()) {
                state = null;
            }
            return;
        }
        if (Double.isNaN(widest) || widestEvent != payload.event()) {
            widestEvent = payload.event();
            widest = payload.closeRadius();
        } else {
            widest = Math.max(widest, payload.closeRadius());
        }
        heardOf = true;
        state = payload;
    }

    /**
     * Tells the server, once per arrival in the hollow, that the hollow is drawn around the player: for
     * {@value #DRAWN_TICKS} ticks in a row the loading screen of the dimension change is gone, the chunks round the
     * player are in, the player's own section is meshed and the mesher has nothing more queued (only the sections in
     * view get meshed, so the ones behind the player are not waited for). The level's clock starts then.
     */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        adopt(mc.level);
        if (toldDrawn || mc.level == null || mc.player == null || !HollowDimension.is(mc.level)) {
            return;
        }
        BlockPos feet = mc.player.blockPosition();
        boolean loading = mc.screen instanceof ReceivingLevelScreen;
        boolean own = mc.level.isOutsideBuildHeight(feet) || mc.levelRenderer.isChunkCompiled(feet);
        boolean idle = mc.levelRenderer.hasRenderedAllChunks();
        int round = 0;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                round += mc.level.getChunkSource().hasChunk((feet.getX() >> 4) + dx, (feet.getZ() >> 4) + dz) ? 1 : 0;
            }
        }
        if (++waitedTicks % 200 == 100) { // 5 s in, then every 10 s: the server waits 30 s at most
            Tremor.LOGGER.warn("Hollow: not drawn {} s after the move in: loading screen {}, screen {}, own section at "
                            + "{} {} (light {}), mesher {}, {} of 9 chunks round, {} visible sections meshed",
                    waitedTicks / 20, loading ? "UP" : "gone", mc.screen == null ? "none"
                            : mc.screen.getClass().getSimpleName(), feet.toShortString(), own ? "meshed" : "NOT MESHED",
                    mc.level.getLightEngine().lightOnInSection(net.minecraft.core.SectionPos.of(feet)) ? "on" : "OFF",
                    idle ? "idle" : "BUSY", round, mc.levelRenderer.countRenderedChunks());
        }
        drawnTicks = HollowArrival.drawn(waitedTicks, loading, own, idle, round) ? drawnTicks + 1 : 0;
        if (drawnTicks < DRAWN_TICKS) {
            return;
        }
        toldDrawn = true;
        if (loading || !own || !idle) {
            Tremor.LOGGER.warn("Hollow: told the server the hollow is drawn {} s in, though the loading screen is {}, "
                    + "own section {}, mesher {}", waitedTicks / 20, loading ? "up (closed now)" : "gone",
                    own ? "meshed" : "not meshed", idle ? "idle" : "busy");
        }
        if (loading) {
            mc.screen.onClose(); // as vanilla does once it gives up waiting, after 30 s
        }
        TremorNetwork.sendToServer(TremorHollowDrawnPayload.INSTANCE);
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        owner = null;
        forget();
        tremor.client.hollow.parts.PartsRenderer.forget();
        WallSleepers.forget();
    }

    /** Whether the server was told that the hollow is drawn round the player, this arrival ({@link #onClientTick}). */
    static boolean toldDrawn() {
        adopt(Minecraft.getInstance().level);
        return toldDrawn;
    }

    /** The hollow the local player is in, or null. */
    public static TremorHollowStatePayload state() {
        adopt(Minecraft.getInstance().level);
        return state;
    }

    /**
     * Whether the client has had a state of a hollow since it came into the current level. False while the player is
     * being moved in: the server keeps the screen dark until the client has the terrain, and sends the first state
     * only once the level of the hollow plays.
     */
    public static boolean heardOf() {
        adopt(Minecraft.getInstance().level);
        return heardOf;
    }

    /**
     * How far {@code state}'s hollow has closed, 0..1 ({@link HollowShape#closeness}): from where its closing started
     * down to where it stops. The closing starts at the edge, a block inside the copy's radius (as the server starts
     * it), or at the widest closing radius the client was sent for the hollow if that is wider; it stops at
     * {@code hollow.level.minRadius} of the COMMON config. That is the server's: the client reads its own copy, the same
     * in single player and wherever the config is shared; a server set to another minimum makes the effects reach their
     * closed values a little early or not quite.
     */
    public static double closeness(TremorHollowStatePayload state) {
        double start = state.boxRadius() - 1;
        if (state.event() == widestEvent && widest > start) {
            start = widest;
        }
        return HollowShape.closeness(start, TremorConfig.COMMON.hollow.level.minRadius.get(), state.closeRadius());
    }

    private static void adopt(ClientLevel level) {
        if (level != owner) {
            owner = level;
            forget();
        }
    }

    private static void forget() {
        state = null;
        heardOf = false;
        toldDrawn = false;
        drawnTicks = 0;
        waitedTicks = 0;
        widest = Double.NaN;
    }
}
