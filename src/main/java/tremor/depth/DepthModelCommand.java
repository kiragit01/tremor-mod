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
 * {@code /tremor depth model [scale] [skin] | form <name> | maw teeth|plates|whirl|open|close | swim <speed> | off}: the Depth's creature made small to be looked at whole
 * ({@link DepthModel}; 1:8, slick and the teardrop until told otherwise, each kept for the next), in one of its shapes
 * ({@link DepthForm#NAMES}), drawn by the asking player's client in the level they are in: its middle nine tenths of
 * its length ahead of their eyes along the way they look (snapped to one of the four), raised so that its underside
 * clears their feet by three blocks or more, lying across their view with its eye toward them and its head to their
 * left. Its maw is a funnel with teeth, or the head's own plates ({@link tremor.core.depth.DepthMaw}), shut until
 * told to open and shut again.
 */
public final class DepthModelCommand {
    private static double scale = 8;
    private static int skin = TremorDepthPayload.SLICK, form, maw;
    /** The model last shown, for the maw to open and shut in place. */
    private static TremorDepthModelPayload shown;

    private DepthModelCommand() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        ArgumentBuilder<CommandSourceStack, ?> scaleArg = Commands.argument("scale", DoubleArgumentType.doubleArg(1, 32))
                .executes(ctx -> show(ctx, DoubleArgumentType.getDouble(ctx, "scale"), skin, form));
        for (int s = 0; s < TremorDepthPayload.SKIN_NAMES.length; s++) {
            int family = s;
            scaleArg.then(Commands.literal(TremorDepthPayload.SKIN_NAMES[s])
                    .executes(ctx -> show(ctx, DoubleArgumentType.getDouble(ctx, "scale"), family, form)));
        }
        LiteralArgumentBuilder<CommandSourceStack> forms = Commands.literal("form");
        for (int f = 0; f < DepthForm.NAMES.length; f++) {
            // The owner chose the moray: these two are no longer offered (their classes stay).
            if (DepthForm.NAMES[f].equals("formless") || DepthForm.NAMES[f].equals("world")) {
                continue;
            }
            int index = f;
            forms.then(Commands.literal(DepthForm.NAMES[f]).executes(ctx -> show(ctx, scale, skin, index)));
        }
        LiteralArgumentBuilder<CommandSourceStack> maws = Commands.literal("maw");
        // The maw's kind in its upper bits (0 teeth, 1 plates, 2 plates and the whirl), open or shut in its lowest.
        String[] mawNames = {"teeth", "plates", "whirl", "close", "open"};
        for (int m = 0; m < mawNames.length; m++) {
            int which = m;
            maws.then(Commands.literal(mawNames[which]).executes(ctx -> {
                maw = which < 3 ? which << 1 : which == 3 ? maw & ~1 : Math.max(2, maw) | 1;
                if (shown == null) {
                    return show(ctx, scale, skin, form);
                }
                // Where it is: opening or shutting the maw must not move the model.
                shown = new TremorDepthModelPayload(true, shown.scale(), shown.skin(), shown.form(), shown.x(),
                        shown.y(), shown.z(), shown.facing(), maw, shown.swim());
                PacketDistributor.sendToPlayer(ctx.getSource().getPlayerOrException(), shown);
                return 1;
            }));
        }
        // Gliding past head first as the chase's creature does, from where it lies now (0 stops it where it was put).
        LiteralArgumentBuilder<CommandSourceStack> swim = Commands.literal("swim").then(
                Commands.argument("speed", DoubleArgumentType.doubleArg(0, 200)).executes(ctx -> {
                    if (shown == null) {
                        return 0;
                    }
                    shown = new TremorDepthModelPayload(true, shown.scale(), shown.skin(), shown.form(), shown.x(),
                            shown.y(), shown.z(), shown.facing(), maw, DoubleArgumentType.getDouble(ctx, "speed"));
                    PacketDistributor.sendToPlayer(ctx.getSource().getPlayerOrException(), shown);
                    return 1;
                }));
        return Commands.literal("model")
                .executes(ctx -> show(ctx, scale, skin, form))
                .then(Commands.literal("off").executes(ctx -> {
                    shown = null;
                    PacketDistributor.sendToPlayer(ctx.getSource().getPlayerOrException(),
                            new TremorDepthModelPayload(false, scale, skin, form, 0, 0, 0, 0, maw, 0));
                    return 1;
                }))
                .then(forms)
                .then(maws)
                .then(swim)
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
        // Small, its underside clears the feet; at full size or half (the box far below the body's belly) its axis at
        // the eyes, so it lies in the Depth's water from a camera at mid depth.
        double y = scale <= 2 ? from.y : Math.max(from.y, player.getY() + 3 - b[2] / scale);
        shown = new TremorDepthModelPayload(true, scale, skin, form, x, y, z, eye.get2DDataValue(), maw, 0);
        PacketDistributor.sendToPlayer(player, shown);
        String ratio = scale % 1 == 0 ? String.valueOf((long) scale) : String.valueOf(scale);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "The Depth's creature, %s, at 1:%s, %s, %.0f blocks long: its middle at %.1f %.1f %.1f, its head to the"
                        + " %s, its eye looking %s", DepthForm.NAMES[form], ratio, TremorDepthPayload.SKIN_NAMES[skin],
                length, x, y, z, eye.getClockWise().getName(), eye.getName())), false);
        return 1;
    }
}
