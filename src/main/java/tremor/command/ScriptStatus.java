package tremor.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * The scenes' status words ("wasteland: WAVE", "depth: CHASE", "belly: HOME", "ritual: TAKING") and their end lines in
 * the chat ("The wave caught you", "You got out" and the like): for the autotest's waitfor, never for a player. Off
 * until a script or an operator asks ({@code /tremor status on}); the scenes log their steps anyway.
 */
public final class ScriptStatus {
    private static boolean on;

    private ScriptStatus() {
    }

    /** A status word in the action bar, if the words are on. */
    public static void bar(ServerPlayer player, String text) {
        if (on) {
            player.displayClientMessage(Component.literal(text), true);
        }
    }

    /** An end line in the chat, if the words are on. */
    public static void chat(ServerPlayer player, String text) {
        if (on) {
            player.sendSystemMessage(Component.literal(text));
        }
    }

    public static void set(boolean value) {
        on = value;
    }

    /** {@code /tremor status on|off}. */
    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("status")
                .then(Commands.literal("on").executes(ctx -> {
                    on = true;
                    return 1;
                }))
                .then(Commands.literal("off").executes(ctx -> {
                    on = false;
                    return 1;
                }));
    }
}
