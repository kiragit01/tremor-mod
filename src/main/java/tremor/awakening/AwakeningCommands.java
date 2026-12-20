package tremor.awakening;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import tremor.config.Difficulty;
import tremor.config.TremorConfig;
import tremor.core.math.Vec3;
import tremor.hollow.HollowEvent;
import tremor.hollow.HollowManager;
import tremor.hollow.HollowOutcome;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The Awakening's debug commands under {@code /tremor} (SPEC 14.1), added by {@link tremor.command.TremorCommands}:
 * <ul>
 *   <li>{@code awaken [player]}: starts an Awakening for the player (default: the executing one) where the player
 *   stands, with or without an entity in the dimension ({@link AwakeningManager#start(ServerPlayer)}); also for a
 *   player in adventure mode, whom a natural one never takes (the feedback says the node cannot be broken then);</li>
 *   <li>{@code awaken stop [targets]}: calls off the Awakenings of the targets ({@code @a}: all), else the one the
 *   executing player is the target of, else the one nearest to them; a swallowed target comes back out of the hollow
 *   ({@link AwakeningManager#stop}); {@code awaken swallow [targets]} ends the build-up of the same ones now;</li>
 *   <li>{@code hollow outcome <victory|edge|defeat>}: ends the level inside the hollow for the executing player, who
 *   must be alive in the copy, as the level would ({@link Outcomes}); {@code edge} gets out where the player stands
 *   (at a safe spot near the matching place of the real world, else at the swallow point).
 *   It joins the {@code hollow} branch of {@link tremor.hollow.HollowCommands} (brigadier merges the two).</li>
 *   <li>{@code crater [pos]}: digs a crater of the configured size at the position (default: where the executing
 *   one stands; the block its feet are in is the swallow point), without an event and without any items
 *   ({@link Craters}).</li>
 *   <li>{@code crater rift [length]}: opens the rift of a huge tremor where the executing one stands, along the way it
 *   faces, {@code length} blocks long (default: 40 to 60 by its seed; {@link RiftShape}), without an event and
 *   without any items.</li>
 * </ul>
 * {@code /tremor info} shows the running Awakenings, and the craters being dug ({@link Craters#describe}).
 */
public final class AwakeningCommands {
    private AwakeningCommands() {
    }

    /** {@code /tremor awaken [player | stop [targets] | swallow [targets]]} */
    public static LiteralArgumentBuilder<CommandSourceStack> awaken() {
        return Commands.literal("awaken")
                .executes(ctx -> start(ctx, ctx.getSource().getPlayerOrException()))
                .then(Commands.literal("stop").executes(ctx -> stop(ctx, null))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> stop(ctx, EntityArgument.getPlayers(ctx, "targets")))))
                .then(Commands.literal("swallow").executes(ctx -> swallow(ctx, null))
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> swallow(ctx, EntityArgument.getPlayers(ctx, "targets")))))
                .then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> start(ctx, EntityArgument.getPlayer(ctx, "player"))));
    }

    /** {@code /tremor hollow outcome <victory|edge|defeat>} */
    public static LiteralArgumentBuilder<CommandSourceStack> hollowOutcome() {
        return Commands.literal("hollow").then(Commands.literal("outcome")
                .then(Commands.literal("victory").executes(ctx -> outcome(ctx, HollowOutcome.VICTORY)))
                .then(Commands.literal("edge").executes(ctx -> outcome(ctx, HollowOutcome.EDGE_ESCAPE)))
                .then(Commands.literal("defeat").executes(ctx -> outcome(ctx, HollowOutcome.DEFEAT))));
    }

    /**
     * {@code /tremor maw}: a MOCK of a second kill, the ground's maw closing over whoever runs it (the owner,
     * 2026-12-20: «пасть из земли звучит интересно, и я думаю её можно попробовать»), shown to everybody within 96
     * blocks ({@code tremor.client.awakening.MawMock}). Only the look: nobody is held or hurt, no setting leads to it.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> maw() {
        return Commands.literal("maw").executes(ctx -> {
            net.minecraft.world.phys.Vec3 at = ctx.getSource().getPosition();
            ServerLevel level = ctx.getSource().getLevel();
            tremor.network.TremorMawPayload payload = new tremor.network.TremorMawPayload(at.x, at.y, at.z,
                    level.getGameTime() + 3);
            for (net.minecraft.server.level.ServerPlayer player : level.players()) {
                if (player.distanceToSqr(at) <= 96 * 96) {
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, payload);
                }
            }
            ctx.getSource().sendSuccess(() -> Component.literal("The ground's maw (a mock)"), false);
            return 1;
        });
    }

    /** {@code /tremor crater [pos]} */
    public static LiteralArgumentBuilder<CommandSourceStack> crater() {
        return Commands.literal("crater")
                .executes(ctx -> crater(ctx, BlockPos.containing(ctx.getSource().getPosition())))
                .then(Commands.literal("rift").executes(ctx -> rift(ctx, 0))
                        .then(Commands.argument("length", IntegerArgumentType.integer(RiftShape.SHORTEST, 120))
                                .executes(ctx -> rift(ctx, IntegerArgumentType.getInteger(ctx, "length")))))
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                        .executes(ctx -> crater(ctx, BlockPosArgument.getBlockPos(ctx, "pos"))));
    }

    private static int crater(CommandContext<CommandSourceStack> ctx, BlockPos at) {
        TremorConfig.Awakening config = TremorConfig.COMMON.awakening;
        if (config.craterRadius.get() == 0) {
            ctx.getSource().sendFailure(Component.literal("No crater: awakening.craterRadius is 0"));
            return 0;
        }
        ServerLevel level = ctx.getSource().getLevel();
        if (!level.isInWorldBounds(at)) {
            ctx.getSource().sendFailure(Component.literal(at.toShortString() + " is outside the world"));
            return 0;
        }
        int id = Craters.dig(level, at, "command", () -> true, crater -> {
        });
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "Crater #%d opens at %s: radius %d, depth %d, %d blocks per tick (/tremor info shows it)", id,
                at.toShortString(), config.craterRadius.get(), config.craterDepth.get(),
                config.craterBlocksPerTick.get())), false);
        return id;
    }

    /** {@code /tremor crater rift [length]} ({@code length} 0: by the seed). */
    private static int rift(CommandContext<CommandSourceStack> ctx, int length) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!level.isInWorldBounds(at)) {
            ctx.getSource().sendFailure(Component.literal(at.toShortString() + " is outside the world"));
            return 0;
        }
        float yaw = ctx.getSource().getRotation().y;
        RiftShape shape = length == 0 ? Craters.riftShape(level, at, yaw)
                : new RiftShape(length, yaw, at.asLong() ^ level.getSeed());
        int id = Craters.rift(level, at, shape, "command", () -> true, crater -> {
        });
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "Crater #%d opens at %s, a %s, along yaw %.0f (/tremor info shows it)", id, at.toShortString(), shape,
                yaw)), false);
        return id;
    }

    private static int outcome(CommandContext<CommandSourceStack> ctx, HollowOutcome outcome)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String name = player.getGameProfile().getName();
        String message;
        try {
            message = switch (outcome) {
                case VICTORY -> {
                    HollowEvent event = Outcomes.win(player);
                    yield "Victory: " + name + " comes out of the ground at " + text(event.origin().position());
                }
                case EDGE_ESCAPE -> {
                    net.minecraft.world.phys.Vec3 reached = Outcomes.escape(player, new Vec3(player.getX(),
                            player.getY(), player.getZ()));
                    yield "Escape through the edge: " + name + " comes out at a safe spot near " + text(reached)
                            + " outside the crater that opens then (else at the swallow point, without a crater)";
                }
                case DEFEAT -> {
                    HollowEvent event = Outcomes.lose(player);
                    TremorConfig.Awakening config = TremorConfig.COMMON.awakening;
                    yield "Defeat: " + (config.craterRadius.get() == 0 ? "no crater (awakening.craterRadius 0)"
                            : "a crater opens at " + text(event.origin().position())) + "; then " + name
                            + (Difficulty.current().lethal(config.lethal.get())
                            ? " dies (unless a totem or creative mode saves them), the things "
                            + "hidden in caches on its bottom" : " comes out on its bottom, weakened");
                }
            };
        } catch (HollowManager.Refusal refusal) {
            ctx.getSource().sendFailure(Component.literal(refusal.getMessage()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private static int start(CommandContext<CommandSourceStack> ctx, ServerPlayer target) {
        Awakening awakening;
        try {
            awakening = AwakeningManager.start(target);
        } catch (AwakeningManager.Refusal refusal) {
            ctx.getSource().sendFailure(Component.literal(refusal.getMessage()));
            return 0;
        }
        boolean adventure = target.gameMode.getGameModeForPlayer() == GameType.ADVENTURE;
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "Awakening #%d for %s: a zone of %.0f blocks around %.1f %.1f %.1f, %.0f s to get out%s",
                awakening.id, awakening.targetName, awakening.radius, awakening.center.x(), awakening.center.y(),
                awakening.center.z(), awakening.phaseSeconds(), adventure ? ". Note: " + awakening.targetName
                        + " is in adventure mode, so in the hollow the node cannot be broken nor the ground dug: only "
                        + "the edge is a way out (a natural Awakening never takes such a player)" : "")), false);
        return awakening.id;
    }

    /** {@code /tremor awaken swallow [targets]}: the build-up ends now and the ground swallows the target. */
    private static int swallow(CommandContext<CommandSourceStack> ctx, Collection<ServerPlayer> targets) {
        List<Awakening> hurried = AwakeningManager.hurry(ctx.getSource().getLevel(), ctx.getSource().getPlayer(),
                targets);
        return tell(ctx, hurried, "No Awakening building up here", a -> "Awakening #" + a.id
                + ": the ground swallows " + a.targetName + " now");
    }

    /** {@code /tremor awaken stop [targets]} */
    private static int stop(CommandContext<CommandSourceStack> ctx, Collection<ServerPlayer> targets) {
        List<Awakening> stopped = AwakeningManager.stop(ctx.getSource().getLevel(), ctx.getSource().getPlayer(),
                targets);
        return tell(ctx, stopped, "No Awakening here", a -> "Awakening #" + a.id + " for " + a.targetName
                + " stopped");
    }

    /** Tells what a command did to each of the {@code awakenings} ({@code none} if there are none); their number. */
    private static int tell(CommandContext<CommandSourceStack> ctx, List<Awakening> awakenings, String none,
                            Function<Awakening, String> line) {
        if (awakenings.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal(none));
            return 0;
        }
        String text = awakenings.stream().map(line).collect(Collectors.joining("; "));
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return awakenings.size();
    }

    private static String text(net.minecraft.world.phys.Vec3 v) {
        return String.format(Locale.ROOT, "%.1f %.1f %.1f", v.x, v.y, v.z);
    }
}
