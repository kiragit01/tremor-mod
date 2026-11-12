package tremor.depth;

import java.util.Locale;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.core.depth.DepthForm;
import tremor.core.depth.DepthModel;
import tremor.network.TremorDepthModelPayload;
import tremor.network.TremorDepthPayload;

/**
 * {@code /tremor depth model [scale] [skin] | form <name> | off}: the Depth's creature made small to be looked at whole
 * ({@link DepthModel}; 1:8, slick and the teardrop until told otherwise, each kept for the next), in one of its shapes
 * ({@link DepthForm#NAMES}), drawn by the asking player's client in the level they are in: its middle nine tenths of
 * its length ahead of their eyes along the way they look (snapped to one of the four), raised so that its underside
 * clears their feet by three blocks or more, lying across their view with its eye toward them and its head to their
 * left.
 */
public final class DepthModelCommand {
    private static double scale = 8;
    private static int skin = TremorDepthPayload.SLICK, form;

    private DepthModelCommand() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        ArgumentBuilder<CommandSourceStack, ?> scaleArg = Commands.argument("scale", DoubleArgumentType.doubleArg(2, 32))
                .executes(ctx -> show(ctx, DoubleArgumentType.getDouble(ctx, "scale"), skin, form));
        for (int s = 0; s < TremorDepthPayload.SKIN_NAMES.length; s++) {
            int family = s;
            scaleArg.then(Commands.literal(TremorDepthPayload.SKIN_NAMES[s])
                    .executes(ctx -> show(ctx, DoubleArgumentType.getDouble(ctx, "scale"), family, form)));
        }
        LiteralArgumentBuilder<CommandSourceStack> forms = Commands.literal("form");
        for (int f = 0; f < DepthForm.NAMES.length; f++) {
            int index = f;
            forms.then(Commands.literal(DepthForm.NAMES[f]).executes(ctx -> show(ctx, scale, skin, index)));
        }
        return Commands.literal("model")
                .executes(ctx -> show(ctx, scale, skin, form))
                .then(Commands.literal("off").executes(ctx -> {
                    PacketDistributor.sendToPlayer(ctx.getSource().getPlayerOrException(),
                            new TremorDepthModelPayload(false, scale, skin, form, 0, 0, 0, 0));
                    return 1;
                }))
                .then(forms)
                .then(scaleArg);
    }

    private static int show(CommandContext<CommandSourceStack> ctx, double scaleTo, int skinTo, int formTo)
            throws CommandSyntaxException {
        scale = scaleTo;
        skin = skinTo;
        form = formTo;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Direction look = Direction.fromYRot(player.getYRot()), eye = look.getOpposite();
        double[] b = DepthForm.of(form).bounds();
        double length = (b[1] - b[0]) / scale;
        Vec3 from = player.getEyePosition();
        double x = from.x + look.getStepX() * 0.9 * length, z = from.z + look.getStepZ() * 0.9 * length;
        double y = Math.max(from.y, player.getY() + 3 - b[2] / scale);
        PacketDistributor.sendToPlayer(player, new TremorDepthModelPayload(true, scale, skin, form, x, y, z,
                eye.get2DDataValue()));
        String ratio = scale % 1 == 0 ? String.valueOf((long) scale) : String.valueOf(scale);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "The Depth's creature, %s, at 1:%s, %s, %.0f blocks long: its middle at %.1f %.1f %.1f, its head to the"
                        + " %s, its eye looking %s", DepthForm.NAMES[form], ratio, TremorDepthPayload.SKIN_NAMES[skin],
                length, x, y, z, eye.getClockWise().getName(), eye.getName())), false);
        return 1;
    }
}
