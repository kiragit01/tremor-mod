package tremor.wasteland;

import java.util.Set;
import java.util.UUID;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import tremor.Tremor;
import tremor.block.TremorBlocks;
import tremor.core.shape.FrontField;
import tremor.network.TremorBlackoutPayload;
import tremor.network.TremorWastelandPayload;

/**
 * The wasteland, a prototype of the opening act of 1.5.0, for one player at a time, entered by a debug command and
 * kept only in memory: a silent pink plain under a soft blue sky, a lit hole far ahead, a wave of the creature's hills
 * coming out of the haze behind and driving the player to it, and around the hole a wide shallow pool of black oil
 * whose inner part gives way under the player, who sinks into the deep black water under it. The screen goes dark and
 * the player is brought back where they came from (the next act will begin there). Caught by the wave first, the
 * player is brought back too.
 * <p>
 * The phases run on the server tick; the client hears of every change ({@link TremorWastelandPayload}), draws the wave
 * from it the same way the server measures it ({@link FrontField}) and pulls its own player down while sinking (the
 * player's motion is the client's: pushed from here, it jerks).
 */
public final class Wasteland {
    public static final ResourceKey<Level> KEY =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(Tremor.MODID, "wasteland"));

    /** The scene's centre: the hole. */
    static final int CX = 0, CZ = 0;
    static final int START_DISTANCE = 140;
    static final int FADE_IN_TICKS = 20;
    /** Dark after the move, for the chunks around to arrive. */
    static final int ARRIVE_TICKS = 30;
    static final int FADE_OUT_TICKS = 20;
    static final double CALM_WALK = 24;
    static final int CALM_TICKS = 30 * 20;
    static final double WAVE_BEHIND = 260;
    static final double WAVE_SPEED = 14;
    static final double CATCH_HEIGHT = 1.5;
    static final double DROP_MIN = 20, DROP_MAX = 29;
    static final int LID_TICKS = 40;
    static final double LID_RADIUS = 2.5;
    static final int SINK_TICKS = 80;
    static final int SINK_DARK_AT = 20;
    static final int SINK_DARK_TICKS = 40;
    static final int CAUGHT_DARK_TICKS = 10;

    enum Phase { ENTERING, CALM, WAVE, SINKING, CAUGHT }

    /** The one event; null when there is none. */
    private static Event event;
    /** True while this class moves its player across dimensions, so that the move does not end the event. */
    private static boolean moving;

    private static final class Event {
        final UUID player;
        final ResourceKey<Level> fromLevel;
        final Vec3 fromPos;
        final float fromYaw, fromPitch;
        final long seed;
        final double dropAt;
        Phase phase = Phase.ENTERING;
        int ticks;
        Set<Long> lid = Set.of();
        double startX, startZ;
        long waveStart = -1;
        double originX, originZ, dirX, dirZ;

        Event(ServerPlayer p, long seed) {
            player = p.getUUID();
            fromLevel = p.level().dimension();
            fromPos = p.position();
            fromYaw = p.getYRot();
            fromPitch = p.getXRot();
            this.seed = seed;
            dropAt = DROP_MIN + new java.util.Random(seed).nextDouble() * (DROP_MAX - DROP_MIN);
        }

        /** The wave now, as the player's client draws it around the player. */
        FrontField field(long gameTime, ServerPlayer p) {
            tremor.core.math.Vec3 at = new tremor.core.math.Vec3(p.getX(), WastelandScene.TOP + 1, p.getZ());
            return new FrontField(originX, originZ, dirX, dirZ, WAVE_SPEED, seed, (gameTime - waveStart) / 20.0, at,
                    at, FrontField.MAX_SCAN_RADIUS);
        }
    }

    private Wasteland() {
    }

    /** Whether {@code level} is the wasteland (either side). */
    public static boolean is(Level level) {
        return level.dimension() == KEY;
    }

    // ---- commands ----

    /** {@code /tremor wasteland <enter|leave|status>} */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("wasteland")
                .then(Commands.literal("enter").executes(Wasteland::enterCommand))
                .then(Commands.literal("leave").executes(Wasteland::leaveCommand))
                .then(Commands.literal("status").executes(Wasteland::statusCommand));
    }

    private static int enterCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (event != null) {
            ctx.getSource().sendFailure(Component.literal("The wasteland is already in use"));
            return 0;
        }
        if (player.server.getLevel(KEY) == null) {
            ctx.getSource().sendFailure(Component.literal("The wasteland dimension is missing"));
            return 0;
        }
        event = new Event(player, player.getRandom().nextLong());
        blackout(player, true, FADE_IN_TICKS);
        ctx.getSource().sendSuccess(() -> Component.literal("Into the wasteland"), false);
        return 1;
    }

    private static int leaveCommand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (event == null || !event.player.equals(player.getUUID())) {
            ctx.getSource().sendFailure(Component.literal("Not in the wasteland"));
            return 0;
        }
        bringBack(player);
        blackout(player, false, FADE_OUT_TICKS);
        return 1;
    }

    private static int statusCommand(CommandContext<CommandSourceStack> ctx) {
        Event e = event;
        String text = e == null ? "Wasteland: no event" : String.format(java.util.Locale.ROOT,
                "Wasteland: %s, tick %d, dropAt %.1f, lid %d cells, pool edge on the way in %.1f", e.phase, e.ticks,
                e.dropAt, e.lid.size(), WastelandScene.poolEdgeOnTheWayIn());
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    // ---- the timeline ----

    public static void onServerTick(ServerTickEvent.Post tick) {
        Event e = event;
        if (e == null) {
            return;
        }
        MinecraftServer server = tick.getServer();
        ServerPlayer player = server.getPlayerList().getPlayer(e.player);
        ServerLevel level = server.getLevel(KEY);
        if (player == null || level == null) {
            event = null;
            return;
        }
        e.ticks++;
        switch (e.phase) {
            case ENTERING -> entering(e, player, level);
            case CALM, WAVE -> running(e, player, level);
            case SINKING -> sinking(e, player, level);
            case CAUGHT -> {
                if (e.ticks == CAUGHT_DARK_TICKS + 2) {
                    bringBack(player);
                    player.sendSystemMessage(Component.literal("The wave caught you"));
                    blackout(player, false, FADE_OUT_TICKS);
                }
            }
        }
    }

    private static void entering(Event e, ServerPlayer player, ServerLevel level) {
        if (e.ticks == FADE_IN_TICKS) {
            e.lid = WastelandScene.build(level, CX, CZ);
            e.startX = CX + 0.5;
            e.startZ = CZ + 0.5 + START_DISTANCE;
            // Where the wave will come from is known from the arrival, so the client scans its ground before it comes.
            double len = Math.hypot(CX + 0.5 - e.startX, CZ + 0.5 - e.startZ);
            e.dirX = (CX + 0.5 - e.startX) / len;
            e.dirZ = (CZ + 0.5 - e.startZ) / len;
            e.originX = e.startX - e.dirX * WAVE_BEHIND;
            e.originZ = e.startZ - e.dirZ * WAVE_BEHIND;
            moving = true;
            try {
                // Facing the hole: yaw 180 looks toward -z.
                player.teleportTo(level, e.startX,
                        WastelandScene.surface((int) Math.floor(e.startX), (int) Math.floor(e.startZ)), e.startZ, Set.of(),
                        180, 0);
            } finally {
                moving = false;
            }
            player.setDeltaMovement(Vec3.ZERO);
            player.resetFallDistance();
        } else if (e.ticks == FADE_IN_TICKS + ARRIVE_TICKS) {
            blackout(player, false, FADE_OUT_TICKS);
            change(e, player, Phase.CALM);
        }
    }

    private static void running(Event e, ServerPlayer player, ServerLevel level) {
        double hx = CX + 0.5, hz = CZ + 0.5;
        if (e.phase == Phase.CALM) {
            double walked = Math.hypot(e.startX - hx, e.startZ - hz) - Math.hypot(player.getX() - hx, player.getZ() - hz);
            if (walked >= CALM_WALK || e.ticks >= CALM_TICKS) {
                e.waveStart = level.getGameTime();
                change(e, player, Phase.WAVE);
            }
        } else if (e.field(level.getGameTime(), player).at(player.getX(), player.getY(), player.getZ()) >= CATCH_HEIGHT) {
            blackout(player, true, CAUGHT_DARK_TICKS);
            change(e, player, Phase.CAUGHT);
            return;
        }
        if (Math.hypot(player.getX() - hx, player.getZ() - hz) <= e.dropAt
                && level.getBlockState(player.blockPosition()).is(TremorBlocks.OIL_BED.get())) {
            change(e, player, Phase.SINKING);
        }
    }

    private static void sinking(Event e, ServerPlayer player, ServerLevel level) {
        if (e.ticks <= LID_TICKS) {
            // The bottom goes under the player wherever the player is: the oil's bed turns to the oil itself, and
            // the shallow oil becomes the deep oil under it.
            int r = (int) Math.ceil(LID_RADIUS);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    int x = player.getBlockX() + dx, z = player.getBlockZ() + dz;
                    if (Math.hypot(x + 0.5 - player.getX(), z + 0.5 - player.getZ()) > LID_RADIUS
                            || !e.lid.contains(BlockPos.asLong(x, WastelandScene.TOP, z))) {
                        continue;
                    }
                    pos.set(x, WastelandScene.TOP, z);
                    if (!level.getBlockState(pos).is(TremorBlocks.OIL.get())) {
                        level.setBlock(pos, TremorBlocks.OIL.get().defaultBlockState(), Block.UPDATE_ALL);
                    }
                }
            }
        }
        if (e.ticks == SINK_DARK_AT) {
            blackout(player, true, SINK_DARK_TICKS);
        } else if (e.ticks >= SINK_TICKS) {
            bringBack(player);
            blackout(player, false, FADE_OUT_TICKS);
        }
    }

    private static void change(Event e, ServerPlayer player, Phase phase) {
        e.phase = phase;
        e.ticks = 0;
        // For the autotest's waitfor; hidden on a film shot with the HUD off.
        player.displayClientMessage(Component.literal("wasteland: " + phase), true);
        int code = switch (phase) {
            case ENTERING -> TremorWastelandPayload.NONE;
            case CALM -> TremorWastelandPayload.CALM;
            case WAVE -> TremorWastelandPayload.WAVE;
            case SINKING -> TremorWastelandPayload.SINKING;
            case CAUGHT -> TremorWastelandPayload.CAUGHT;
        };
        PacketDistributor.sendToPlayer(player, new TremorWastelandPayload(code, e.waveStart, e.originX, e.originZ,
                e.dirX, e.dirZ, WAVE_SPEED, e.seed, CX + 0.5, WastelandScene.TOP + 1, CZ + 0.5));
    }

    // ---- the end ----

    /** Ends the event and moves its player back where they came from, the screen left as it is. */
    private static void bringBack(ServerPlayer player) {
        Event e = event;
        event = null;
        PacketDistributor.sendToPlayer(player, TremorWastelandPayload.INACTIVE);
        if (e == null) {
            return;
        }
        ServerLevel back = player.server.getLevel(e.fromLevel);
        if (back == null) {
            back = player.server.overworld();
        }
        moving = true;
        try {
            player.teleportTo(back, e.fromPos.x, e.fromPos.y, e.fromPos.z, Set.of(), e.fromYaw, e.fromPitch);
        } finally {
            moving = false;
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.hurtMarked = true;
        player.resetFallDistance();
        player.setAirSupply(player.getMaxAirSupply());
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent logout) {
        if (event != null && event.player.equals(logout.getEntity().getUUID())
                && logout.getEntity() instanceof ServerPlayer player) {
            bringBack(player);
        }
    }

    public static void onLivingDeath(LivingDeathEvent death) {
        if (event != null && event.player.equals(death.getEntity().getUUID())) {
            event = null;
            if (death.getEntity() instanceof ServerPlayer player) {
                PacketDistributor.sendToPlayer(player, TremorWastelandPayload.INACTIVE);
                blackout(player, false, 0);
            }
        }
    }

    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent change) {
        if (!moving && event != null && event.player.equals(change.getEntity().getUUID())
                && change.getFrom() == KEY && change.getEntity() instanceof ServerPlayer player) {
            event = null;
            PacketDistributor.sendToPlayer(player, TremorWastelandPayload.INACTIVE);
            blackout(player, false, 0);
        }
    }

    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent stopped) {
        event = null;
    }

    private static void blackout(ServerPlayer player, boolean dark, int fadeTicks) {
        PacketDistributor.sendToPlayer(player, new TremorBlackoutPayload(dark, fadeTicks));
    }
}
