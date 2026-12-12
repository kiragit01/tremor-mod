package tremor.sound;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.LongFunction;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.core.depth.DepthBar;
import tremor.core.depth.DepthOil;
import tremor.fluid.TremorFluids;
import tremor.network.TremorCuePayload;

/**
 * What the trial's server side says of its sounds: one entry point for each event that is heard ({@link TrialCue}),
 * so that the trial's code holds one line for it and nothing of how it sounds. A cue goes to the players who can hear
 * it ({@link TremorCuePayload}); their clients choose the variant, place it, fade it with the black of a move, and
 * play it ({@code tremor.client.sound.TrialSounds}). In the trial's own places there is one player, so "near" is that
 * player; in the ordinary world (the ritual, a lair, the homecoming) it is whoever stands near.
 * <p>
 * What only goes on while something lasts (the beds, the wave by its nearness, the creatures near, the lamp) is not
 * here: the client runs it from what it already knows ({@code tremor.client.sound.TrialSoundscape}).
 */
public final class TrialCues {
    /**
     * The oil bed's step, for its block's sound type ({@code tremor.fluid.OilEffects}): the game plays it as it plays
     * any block's step, the client swaps in the variant picked.
     */
    public static final SoundEvent OIL_STEP = SoundEvent.createVariableRangeEvent(
            ResourceLocation.fromNamespaceAndPath(Tremor.MODID, TrialCue.OIL_STEP.event(TrialCue.OIL_STEP.pick)));
    /** A player is moved out of the level this many ticks after the trial takes them ({@code Wasteland.FADE_IN_TICKS}). */
    private static final int TAKEN_TICKS = 18;
    /** Shards the ground took within this long of each other count as one giving (ticks). */
    private static final int SHARD_TICKS = 300;
    /** A barring oil that has not moved out for this long wells out anew (ticks). */
    private static final int WELL_TICKS = 20;

    /**
     * By giving (its thrower, or the level for shards a death dropped): the tick the ground last took one of its shards,
     * and how many it has taken in it. Two players giving at once near each other each hear their own.
     */
    private static final Map<Object, long[]> SHARDS = new HashMap<>();
    /** By barring oil: its front a tick ago, and for how many ticks it has not moved out. */
    private static final Map<DepthBar, double[]> BARS = new WeakHashMap<>();

    private TrialCues() {
    }

    // ---- how a cue goes out

    /** From a place, to every player near enough to hear it, but {@code not} that one. */
    public static void near(ServerLevel level, TrialCue cue, double x, double y, double z, float volume, float pitch,
                            ServerPlayer not) {
        PacketDistributor.sendToPlayersNear(level, not, x, y, z, cue.range + 8,
                new TremorCuePayload(TremorCuePayload.AT, cue.ordinal(), x, y, z, volume, pitch, 0));
    }

    public static void near(ServerLevel level, TrialCue cue, double x, double y, double z) {
        near(level, cue, x, y, z, 1, 1, null);
    }

    /** All round one player, let go after {@code life} ticks (0: played out). */
    public static void own(ServerPlayer player, TrialCue cue, int life) {
        PacketDistributor.sendToPlayer(player, new TremorCuePayload(TremorCuePayload.OWN, cue.ordinal(), 0, 0, 0, 1, 1, life));
    }

    // ---- the ritual (only the shard is hooked: the ritual is being built anew, the rest wait for it)

    /**
     * The ground took {@code count} shards {@code giver} gave at once (null: a death dropped them): its answer from
     * below, deeper and nearer the more they have given in this giving (the crack of the taking itself is the mod's
     * own, played with it).
     */
    public static void shardTaken(ServerLevel level, java.util.UUID giver, double x, double y, double z, int count) {
        long now = level.getGameTime();
        // A giving over counts as none (below), so it goes: one per thrower kept them all, and one of an earlier world
        // opened in the same game (its time ahead of this one's) went on counting.
        SHARDS.values().removeIf(g -> now - g[0] > SHARD_TICKS || now < g[0]);
        long[] given = SHARDS.computeIfAbsent(giver != null ? giver : level.dimension(), k -> new long[2]);
        given[1] = now - given[0] <= SHARD_TICKS ? given[1] + count : count;
        given[0] = now;
        float k = Math.min(1, (given[1] - 1) / 7f);
        near(level, TrialCue.RITUAL_SHARD, x, y, z, 0.6f + 0.4f * k, 1 - 0.2f * k, null);
    }

    /** The stillness falls on the ritual's player. */
    public static void ritualHush(ServerPlayer player) {
        own(player, TrialCue.RITUAL_HUSH, 0);
    }

    /** The multitude rises far round the place. */
    public static void ritualCall(ServerLevel level, double x, double y, double z) {
        near(level, TrialCue.RITUAL_CALL, x, y, z);
    }

    /** Two of the multitude join into one of {@code mass}: the heavier, the deeper. */
    public static void ritualJoin(ServerLevel level, double x, double y, double z, int mass) {
        near(level, TrialCue.RITUAL_JOIN, x, y, z, Math.min(1, 0.6f + 0.05f * mass), Math.max(0.7f, 1.15f - 0.05f * mass), null);
    }

    /** The huge one that is left comes for its player. */
    public static void ritualRoar(ServerLevel level, double x, double y, double z) {
        near(level, TrialCue.RITUAL_ROAR, x, y, z);
    }

    /** The oil takes hold of someone's feet: the ritual's bog, the deep of a lair. */
    public static void grip(ServerLevel level, double x, double y, double z) {
        near(level, TrialCue.OIL_GRIP, x, y, z);
    }

    // ---- the taking

    /**
     * The trial takes {@code player} from where they stand ({@code Wasteland.enter}, the one way in): the ground
     * swallows them. Whoever stands near hears the whole of it; the one taken, its first second, let go before they
     * are moved. Through a lair's oil nothing more is said: the oil closing over them has said it.
     */
    public static void taken(ServerPlayer player) {
        if (player.isEyeInFluidType(TremorFluids.OIL_TYPE.get())) {
            return;
        }
        own(player, TrialCue.BELLY_KEEP, TAKEN_TICKS);
        near(player.serverLevel(), TrialCue.BELLY_KEEP, player.getX(), player.getY(), player.getZ(), 1, 1, player);
    }

    // ---- the Depth

    /** The creature eats a shelter. */
    public static void shelterEaten(ServerLevel level, double x, double y, double z) {
        near(level, TrialCue.SHELTER_EATEN, x, y, z);
    }

    /**
     * A run of the Depth ends ({@code Depth.finish}). Caught by the creature in the chase: its maw shuts behind them;
     * by the oil or an oil barring a crossing: the oil closes over them. A win has the cave's fall and nothing more;
     * the lunge from below has its maw timed by the client, with its picture.
     */
    public static void depthEnd(ServerPlayer player, boolean won, boolean tunnels, boolean lunge) {
        if (!won && !lunge) {
            own(player, tunnels ? TrialCue.OIL_TAKE : TrialCue.MAW_SHUT, 0);
        }
    }

    /** The creature rams the wall behind the swimmer, at the hole's mouth. */
    public static void wallBlow(ServerLevel level, Vec3 mouth) {
        near(level, TrialCue.WALL_BLOW, mouth.x, mouth.y, mouth.z);
    }

    /** A block of the wall falls into the hole's mouth behind the swimmer. */
    public static void holeShut(ServerLevel level, BlockPos pos) {
        near(level, TrialCue.HOLE_SHUT, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /**
     * The barring oils, every tick of the tunnels: one that begins to well out of its side way is heard from where
     * its front is ({@code place}: the world's middle of a tunnel cell), once for each welling.
     */
    public static void bars(ServerLevel level, List<DepthBar> bars, LongFunction<Vec3> place) {
        for (DepthBar bar : bars) {
            double[] was = BARS.computeIfAbsent(bar, b -> new double[]{b.front(), WELL_TICKS});
            if (bar.front() > was[0] + 1e-9) {
                long front = bar.frontCell();
                if (was[1] >= WELL_TICKS && front != DepthOil.NONE) {
                    Vec3 at = place.apply(front);
                    near(level, TrialCue.BAR_WELL, at.x, at.y, at.z);
                    was[1] = 0;
                }
            } else {
                was[1]++;
            }
            was[0] = bar.front();
        }
    }

    /** The cave's roof begins to fall. */
    public static void collapse(ServerLevel level, Vec3 at) {
        near(level, TrialCue.CAVE_COLLAPSE, at.x, at.y, at.z);
    }

    // ---- the belly's ending, home, the lair

    /** Something comes up out of the oil: a creature of the belly, a lair's oil welling. */
    public static void rises(ServerLevel level, double x, double y, double z) {
        near(level, TrialCue.OIL_RISE, x, y, z);
    }

    /** The oil takes a creature chosen to come home. */
    public static void swallows(ServerLevel level, double x, double y, double z) {
        near(level, TrialCue.OIL_SWALLOW, x, y, z);
    }

    /** A rubble cache is broken open and spills. */
    public static void cacheOpened(ServerLevel level, BlockPos pos) {
        near(level, TrialCue.CACHE_OPEN, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /** The player walks into the light over the abyss. */
    public static void intoLight(ServerPlayer player) {
        own(player, TrialCue.LIGHT_ENTER, 0);
    }

    /** The oil spreads over the ground from a middle, or ({@code back}) draws back into it. */
    public static void stain(ServerLevel level, double x, double y, double z, boolean back) {
        near(level, back ? TrialCue.STAIN_RECEDE : TrialCue.STAIN_SPREAD, x, y, z);
    }

    /** A lair grows to {@code stage}: each stage a little deeper. */
    public static void lairGrows(ServerLevel level, double x, double y, double z, int stage) {
        near(level, TrialCue.LAIR_GROW, x, y, z, 1, Math.max(0.8f, 1.08f - 0.04f * stage), null);
    }

    /**
     * A pool or a lair ends. A lair's black is heard drawing back; a win lets the ground go, in the mod's own sound
     * for it ({@link TremorSounds#RELEASE}).
     */
    public static void lairEnds(ServerLevel level, double x, double y, double z, int stage, boolean cleansed) {
        if (stage >= 1) {
            stain(level, x, y, z, true);
        }
        if (cleansed) {
            level.playSound(null, x, y, z, TremorSounds.RELEASE.get(), SoundSource.HOSTILE, stage >= 1 ? 2 : 1, 0.85f);
        }
    }

    // ---- /tremor sound

    /**
     * {@code /tremor sound play <cue> [variant] | variant <cue> <variant> | volume <cue> <percent> | stop | list}: for
     * choosing among a cue's variants by ear. All of it is the asking player's own: their client plays the cue on the
     * spot in place of the one tried before (a loop until the next or until {@code stop}), or keeps the pick and the
     * loudness, also over a restart.
     */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("sound")
                .then(Commands.literal("play").then(cue().executes(ctx -> ask(ctx, TremorCuePayload.TRY, -1, 1))
                        .then(variant().executes(ctx -> ask(ctx, TremorCuePayload.TRY, variant(ctx), 1)))))
                .then(Commands.literal("variant").then(cue().then(variant()
                        .executes(ctx -> ask(ctx, TremorCuePayload.PICK, variant(ctx), 1)))))
                .then(Commands.literal("volume").then(cue().then(Commands.argument("percent", IntegerArgumentType.integer(0, 200))
                        .executes(ctx -> ask(ctx, TremorCuePayload.TRIM, 0, IntegerArgumentType.getInteger(ctx, "percent") / 100f)))))
                .then(Commands.literal("stop").executes(ctx -> tell(ctx, TremorCuePayload.HUSH)))
                .then(Commands.literal("list").executes(ctx -> tell(ctx, TremorCuePayload.LIST)));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> cue() {
        return Commands.argument("cue", StringArgumentType.word()).suggests((ctx, builder) ->
                SharedSuggestionProvider.suggest(Arrays.stream(TrialCue.values()).map(c -> c.id), builder));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> variant() {
        return Commands.argument("variant", StringArgumentType.word()).suggests((ctx, builder) -> {
            TrialCue cue = TrialCue.byId(StringArgumentType.getString(ctx, "cue"));
            return SharedSuggestionProvider.suggest(cue == null ? new String[0] : cue.variants.split(""), builder);
        });
    }

    /** The asked variant's place among the cue's, or -2 if it has none such. */
    private static int variant(CommandContext<CommandSourceStack> ctx) {
        TrialCue cue = TrialCue.byId(StringArgumentType.getString(ctx, "cue"));
        String variant = StringArgumentType.getString(ctx, "variant");
        int at = cue == null || variant.length() != 1 ? -1 : cue.variants.indexOf(variant.charAt(0));
        return at < 0 ? -2 : at;
    }

    private static int ask(CommandContext<CommandSourceStack> ctx, int op, int arg, float volume) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        TrialCue cue = TrialCue.byId(StringArgumentType.getString(ctx, "cue"));
        if (cue == null || arg == -2) {
            ctx.getSource().sendFailure(Component.literal(cue == null ? "No such cue (see the suggestions)"
                    : cue.id + " has the variants " + String.join(", ", cue.variants.split(""))));
            return 0;
        }
        PacketDistributor.sendToPlayer(player, new TremorCuePayload(op, cue.ordinal(), 0, 0, 0, volume, 1, arg));
        return 1;
    }

    private static int tell(CommandContext<CommandSourceStack> ctx, int op) throws CommandSyntaxException {
        PacketDistributor.sendToPlayer(ctx.getSource().getPlayerOrException(), new TremorCuePayload(op, 0, 0, 0, 0, 1, 1, 0));
        return 1;
    }
}
