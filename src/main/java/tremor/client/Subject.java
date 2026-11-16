package tremor.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Whom the Depth's scene is played round on this client: the local player, never the camera (a free camera or the
 * film's moves the view, not them); and while another mod plays a replay back, where the local player is that mod's
 * camera, the player recorded.
 */
public final class Subject {
    private Subject() {
    }

    /**
     * Whether {@code entity} is another mod's replay camera standing in for the local player: Replay Mod's camera is a
     * subclass of the game's LocalPlayer, the game's own player a LocalPlayer itself. Nothing meant for the swimmer is
     * done to it.
     */
    public static boolean replayCamera(Entity entity) {
        return entity instanceof LocalPlayer && entity.getClass() != LocalPlayer.class;
    }

    /** The player the scene follows now: the local player, or in a replay the one recorded; null if there is none. */
    public static Player of(Minecraft mc) {
        LocalPlayer me = mc.player;
        if (replayCamera(me) && mc.level != null) {
            for (Player other : mc.level.players()) {
                if (other != me) {
                    // shortcut: the first other player; in a single-player recording that is the recorder, in a
                    // recording of several players it may be someone else.
                    return other;
                }
            }
        }
        return me;
    }
}
