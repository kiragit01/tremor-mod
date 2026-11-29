package tremor.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import tremor.config.TremorConfig;

import java.util.HashSet;
import java.util.Set;

/**
 * Hints over the hotbar for a player who has read nothing about the mod (the owner, 2026-11-24/26: the hotbar hint
 * through the settings), each at most once a game: the client setting {@code effects.hints}, off by default. The words
 * are his own from the beta's changelog.
 */
public final class Hints {
    /** The hints shown this game already. */
    private static final Set<String> SHOWN = new HashSet<>();

    private Hints() {
    }

    /** Shows {@code tremor.hint.<what>} over the hotbar, once a game, with the setting on. */
    public static void show(String what) {
        if (!TremorConfig.CLIENT.hints.get() || !SHOWN.add(what)) {
            return;
        }
        Minecraft.getInstance().gui.setOverlayMessage(Component.translatable("tremor.hint." + what), false);
    }
}
