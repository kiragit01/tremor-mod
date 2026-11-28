package tremor.client.awakening;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import tremor.network.TremorPuddlePayload;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The puddles of the bog that players taken by it come back out of ({@link TremorPuddlePayload}), as this client
 * knows them: drawn by the renderer as the bog's stain, spreading from their start, holding while the player is in
 * it, drawing back over {@link #DRAWS_BACK} once they are out. Forgotten when drawn back, or {@link #FORGET} after
 * it started if never told its end.
 * Main thread only.
 */
public final class ClientPuddles {
    /** Seconds a puddle takes to draw back. */
    private static final double DRAWS_BACK = 2.5;
    private static final Map<Integer, TremorPuddlePayload> PUDDLES = new LinkedHashMap<>();
    /** Ticks a puddle never told its end is kept (the server lets a player go after half a minute). */
    private static final long FORGET = 1200;

    private ClientPuddles() {
    }

    public static void accept(TremorPuddlePayload payload) {
        PUDDLES.put(payload.id(), payload);
    }

    /**
     * Forgets them all: one its player left the game in, never told its end, went on lifting them toward its height
     * and darkening their eyes below it in the next world they joined, as long as that world's time was short of its
     * start and {@link #FORGET}.
     */
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        PUDDLES.clear();
    }

    /** The puddles known in this level, dropping those drawn back. */
    public static List<TremorPuddlePayload> all() {
        ClientLevel level = Minecraft.getInstance().level;
        // Not cleared with the level: the puddle is sent as the player arrives, before this client has the new level.
        if (level != null) {
            long now = level.getGameTime();
            PUDDLES.values().removeIf(p -> p.end() != Long.MAX_VALUE ? share(p, now) <= 0 : now - p.start() > FORGET);
        }
        return new ArrayList<>(PUDDLES.values());
    }

    /** How much of {@code puddle} is left at {@code gameTime}: 1 until the player is out, then down to 0. */
    public static double share(TremorPuddlePayload puddle, double gameTime) {
        if (puddle.end() == Long.MAX_VALUE) {
            return 1;
        }
        return Math.max(0, Math.min(1, 1 - (gameTime - puddle.end()) / 20 / DRAWS_BACK));
    }

    /** The puddle the local player is in now (not yet out of it), or null. */
    public static TremorPuddlePayload mine() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return null;
        }
        for (TremorPuddlePayload p : all()) {
            if (p.end() == Long.MAX_VALUE && mc.player.getUUID().equals(p.target())) {
                return p;
            }
        }
        return null;
    }
}
