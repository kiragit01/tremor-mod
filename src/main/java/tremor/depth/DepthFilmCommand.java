package tremor.depth;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import tremor.core.depth.DepthFilm;

/**
 * {@code /tremor depth film camera <right> <up> <back> | camera off | light <level>}: a script's tools for filming the
 * Depth ({@link DepthFilm}), single player only.
 */
final class DepthFilmCommand {
    private DepthFilmCommand() {
    }

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("film")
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
                        })));
    }
}
