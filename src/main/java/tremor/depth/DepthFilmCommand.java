package tremor.depth;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import tremor.core.depth.DepthFilm;
import tremor.core.depth.DepthMotion;
import tremor.core.depth.DepthQuiet;

/**
 * {@code /tremor depth film camera <right> <up> <back> | camera off | light <level> | pops on|off | phase <name> |
 * event <name>}: a script's tools for filming the Depth ({@link DepthFilm}), single player only. A phase plays the
 * scene from a little before that part of it, as {@code /tremor depth at} does; an event of the quiet stretches
 * ({@link DepthQuiet}) is played at once, in front of the swimmer, whatever the stretch; with {@code natural} after its
 * name, as the clock would play it now (from where the stretch has it come).
 */
final class DepthFilmCommand {
    private static final String USAGE = "/tremor depth film camera <right> <up> <back> | camera off | light <level>"
            + " | pops on|off | phase approach|eye|pass|chase | event call|falter|debris|hidden|flee|visitor|current [natural] (and, off: mass|bubbles|eye|silhouette)";

    private DepthFilmCommand() {
    }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        LiteralArgumentBuilder<CommandSourceStack> event = Commands.literal("event");
        for (DepthQuiet.Kind kind : DepthQuiet.Kind.values()) {
            event.then(Commands.literal(kind.name().toLowerCase(java.util.Locale.ROOT)).executes(ctx -> {
                DepthQuiet.forcedNatural = false;
                DepthQuiet.forced = kind.ordinal();
                return 1;
            }).then(Commands.literal("natural").executes(ctx -> {
                DepthQuiet.forcedNatural = true;
                DepthQuiet.forced = kind.ordinal();
                return 1;
            })));
        }
        return Commands.literal("film")
                .then(event)
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(USAGE), false);
                    return 1;
                })
                .then(Commands.literal("camera")
                        .then(Commands.literal("off").executes(ctx -> {
                            DepthFilm.camera = null;
                            return 1;
                        }))
                        .then(Commands.argument("right", DoubleArgumentType.doubleArg(-200, 200))
                                .then(Commands.argument("up", DoubleArgumentType.doubleArg(-200, 200))
                                        .then(Commands.argument("back", DoubleArgumentType.doubleArg(-200, 200))
                                                .executes(ctx -> {
                                                    DepthFilm.camera = new double[]{
                                                            DoubleArgumentType.getDouble(ctx, "right"),
                                                            DoubleArgumentType.getDouble(ctx, "up"),
                                                            DoubleArgumentType.getDouble(ctx, "back")};
                                                    return 1;
                                                })))))
                .then(Commands.literal("light").then(Commands.argument("level", IntegerArgumentType.integer(0, 15))
                        .executes(ctx -> {
                            DepthFilm.light = IntegerArgumentType.getInteger(ctx, "level");
                            return 1;
                        })))
                .then(Commands.literal("clock")
                        .then(Commands.literal("off").executes(ctx -> {
                            DepthFilm.clock = -1;
                            return 1;
                        }))
                        .then(Commands.argument("tick", com.mojang.brigadier.arguments.LongArgumentType.longArg(0))
                                .executes(ctx -> {
                                    DepthFilm.clock = com.mojang.brigadier.arguments.LongArgumentType.getLong(ctx, "tick");
                                    return 1;
                                })))
                .then(Commands.literal("snow")
                        .then(Commands.literal("on").executes(ctx -> {
                            DepthFilm.snow = true;
                            return 1;
                        }))
                        .then(Commands.literal("off").executes(ctx -> {
                            DepthFilm.snow = false;
                            return 1;
                        })))
                .then(Commands.literal("pops")
                        .then(Commands.literal("on").executes(ctx -> {
                            DepthFilm.pops = true;
                            return 1;
                        }))
                        .then(Commands.literal("off").executes(ctx -> {
                            DepthFilm.pops = false;
                            return 1;
                        })))
                .then(Commands.literal("phase")
                        // It comes out of the dark toward the player.
                        .then(Commands.literal("approach").executes(ctx -> Depth.at(ctx, DepthMotion.APPROACH_START)))
                        // It has slid into place; its eye opens a second later.
                        .then(Commands.literal("eye").executes(ctx -> Depth.at(ctx, DepthMotion.SLIDE_END)))
                        // It leaves, its body going by.
                        .then(Commands.literal("pass").executes(ctx -> Depth.at(ctx, DepthMotion.LEAVE_AT)))
                        // On the route, three seconds before it sets off after the player whatever they do.
                        .then(Commands.literal("chase").executes(ctx ->
                                Depth.at(ctx, DepthMotion.END + Depth.SETS_OFF_ANYWAY - 3))));
    }
}
